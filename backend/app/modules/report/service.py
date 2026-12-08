from datetime import datetime, time, timedelta, timezone
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from sqlalchemy import select

from app.modules.audit import service as audit
from app.modules.auth.service import active_user
from app.modules.consent import service as consent
from app.modules.conversation.models import Conversation
from app.modules.family import service as family
from app.modules.reminder.models import Reminder, ReminderExecution
from app.modules.report import metrics
from app.modules.report.models import InteractionMetric
from app.modules.signal.models import SignalEvent
from app.modules.signal.service import accessible
from app.platform.errors import AppError
from app.platform.identifiers import utcnow
from app.platform.resource_access import authorize

NOTICE = '交流观察线索：仅反映系统中可用的交流与反馈记录，不用于判断疾病、心理状态、睡眠质量或认知能力。'
METHOD = ('互动次数为有成功文字交互的不同会话数，轮次按服务端完成时间归属。活跃交流时长为回复耗时与同会话内不超过五分钟的相邻轮次间隔之和，'
          '每轮最多计五分钟，不是录音时长。夜间为所选时区 22:00—06:00。情绪只识别有限的第一人称明确表达，未识别不代表没有相关感受。'
          '主题先过滤否定、引用、转述和假设；使用本地规则及已启用的本地语义模型对齐七类预定义主题，低分或歧义不强行归类。'
          '重复主题计算不同会话数，同一会话多次提及只计一次；不生成任意新主题，不能据此判断记忆力。分类来源分别列出，旧记录不补录。')


def period(start, end, timezone_name, *, now=None):
    try:
        zone = ZoneInfo(timezone_name)
    except (ValueError, ZoneInfoNotFoundError):
        raise AppError('VALIDATION_ERROR', '请使用有效的 IANA 时区。', 422) from None
    today = (now or utcnow()).astimezone(zone).date()
    if not 1 <= (end - start).days <= 31 or start > today or start < today - timedelta(days=35):
        raise AppError('VALIDATION_ERROR', '统计范围需为最近 35 天内开始、长度 1—31 天的日期范围。', 422)
    if end > today + timedelta(days=7):
        raise AppError('VALIDATION_ERROR', '结束日期超出允许范围。', 422)
    return zone, datetime.combine(start, time.min, zone).astimezone(timezone.utc), datetime.combine(end, time.min, zone).astimezone(timezone.utc)


async def access(db, actor, fid, owner, reason):
    await active_user(db, owner, lock=False)
    await authorize(db, actor, fid, owner, 'REPORT_READ', 'INTERACTION_STATS')
    member = await family.require_member(db, fid, owner)
    if member.role != 'ELDER':
        raise AppError('VALIDATION_ERROR', '请选择当前家庭中的长辈。', 422)
    if reason not in (None, 'FAMILY_CHECK_IN', 'FOLLOW_UP') or actor.user_id != owner and reason is None:
        raise AppError('VALIDATION_ERROR', '查看家人统计需要选择关心近况或跟进交流。', 422)


async def allowed(db, actor, fid, owner, permission, scope=None):
    try:
        await authorize(db, actor, fid, owner, permission, scope)
        return True
    except AppError as error:
        if error.status_code in (403, 404):
            return False
        raise


async def build(db, actor, fid, owner, start, end, timezone_name):
    now = utcnow()
    zone, since, until = period(start, end, timezone_name, now=now)
    until = min(until, now)
    missing = []
    grant = await consent.latest(db, fid, owner, owner, 'INTERACTION_STATS')
    collecting = bool(grant and grant.status == 'GRANTED' and (grant.expires_at is None or grant.expires_at > now))
    rows = []
    if collecting:
        rows = (await db.scalars(select(InteractionMetric).join(Conversation).where(
            InteractionMetric.family_id == fid, InteractionMetric.owner_user_id == owner,
            InteractionMetric.consent_id == grant.id, InteractionMetric.retention_until > now,
            InteractionMetric.occurred_at >= since, InteractionMetric.occurred_at < until,
            Conversation.deleted_at.is_(None), Conversation.status != 'DELETED',
        ))).all()
        if grant.granted_at > since:
            missing.append('本期统计授权未覆盖完整时间范围；开启前的交流不会补录。')
    else:
        missing.append('长辈尚未开启或已撤回本人互动统计，交流指标没有可用数据。')
    interaction = metrics.aggregate(rows, start, end, zone)
    if interaction['topic_classification']['RULE_FALLBACK']:
        missing.append('部分主题语义推理不可用，已明确按本地规则分类；未分类不代表没有相关内容。')
    if not rows:
        missing.append('本期没有可用互动记录；不能据此判断是否进行过交流。')
    if interaction['simulated_turns']:
        missing.append(f"包含 {interaction['simulated_turns']} 轮 Mock 对话，不能作为真实陪伴效果证据。")
    reminder_stats = None
    if await allowed(db, actor, fid, owner, 'REMINDER_READ'):
        health = await allowed(db, actor, fid, owner, 'REMINDER_READ', 'HEALTH_MEDICATION')
        query = select(ReminderExecution).join(Reminder).where(
            Reminder.family_id == fid, Reminder.owner_user_id == owner, Reminder.deleted_at.is_(None),
            ReminderExecution.owner_user_id == owner, ReminderExecution.scheduled_at >= since,
            ReminderExecution.scheduled_at < until)
        if not health:
            query = query.where(Reminder.type != 'MEDICATION')
            missing.append('未获健康与用药授权，用药提醒未计入。')
        executions = (await db.scalars(query)).all()
        feedback = {key: sum(row.feedback_status == key for row in executions) for key in ('DONE', 'LATER', 'SKIPPED', 'PENDING', 'NO_RESPONSE')}
        response_seconds = [max(0, (row.feedback_at - (row.triggered_at or row.scheduled_at)).total_seconds())
            for row in executions if row.feedback_at and row.feedback_status in ('DONE', 'LATER', 'SKIPPED')]
        reminder_stats = dict(total=len(executions), feedback=feedback,
            average_response_seconds=round(sum(response_seconds) / len(response_seconds)) if response_seconds else None)
        if not executions:
            missing.append('本期无可用提醒执行记录；未调度、已删除或未授权的数据不在统计中。')
    else:
        missing.append('当前成员无提醒读取权限，提醒反馈不可用。')
    signals = None
    if await allowed(db, actor, fid, owner, 'SIGNAL_READ', 'NOTIFICATION_TO_FAMILY',):
        candidates = (await db.scalars(select(SignalEvent).where(SignalEvent.family_id == fid,
            SignalEvent.owner_user_id == owner, SignalEvent.detected_at >= since, SignalEvent.detected_at < until,
            SignalEvent.retention_until > now, SignalEvent.deleted_at.is_(None),
            SignalEvent.status.not_in(('DETECTED', 'WITHHELD', 'FALSE_POSITIVE'))))).all()
        visible = [row for row in candidates if await accessible(db, row, actor, owner_status=actor.user_id == owner)]
        signals = dict(total=len(visible), by_type={kind: sum(row.type == kind for row in visible) for kind in sorted({row.type for row in visible})},
            simulated=sum(row.policy_version.startswith('w7-mock') for row in visible))
        missing.append('关注提示仅计当前仍可访问的事件（现有事件保留七天），不是完整健康记录。')
    else:
        missing.append('未获关注提示权限或授权，关注提示不可用。')
    if end > now.astimezone(zone).date():
        missing.append('本期尚未结束，统计截至生成时间，后续数据会随刷新更新。')
    return dict(period=dict(start=start.isoformat(), end_exclusive=end.isoformat(), timezone=timezone_name),
        interaction=interaction, reminders=reminder_stats, attention=signals, missing_data=missing,
        collection_enabled=collecting, generated_at=now.isoformat(), notice=NOTICE, methodology=METHOD)


WEEKDAYS = ('周一', '周二', '周三', '周四', '周五', '周六', '周日')


def _weekday_label(iso_date: str) -> str:
    return WEEKDAYS[datetime.fromisoformat(iso_date).weekday()]


def build_highlights(report):
    data = report['current']
    count = data['interaction']
    comparison = report['comparison']
    hours = count['hourly_turns']
    time_slots = [
        dict(key='morning', label='上午', range='06-12', turns=sum(hours[6:12])),
        dict(key='afternoon', label='下午', range='12-18', turns=sum(hours[12:18])),
        dict(key='evening', label='晚间', range='18-22', turns=sum(hours[18:22])),
        dict(key='night', label='夜间', range='22-06', turns=sum(hours[22:]) + sum(hours[:6])),
    ]
    active_days_list = [day for day in count['days'] if day['turns'] > 0]
    active_days = len(active_days_list)
    peak_day = None
    if active_days_list:
        top_day = max(active_days_list, key=lambda day: (day['turns'], day['active_seconds']))
        peak_day = dict(date=top_day['date'], weekday=_weekday_label(top_day['date']), turns=top_day['turns'])
    peak_slot = max(time_slots, key=lambda item: item['turns']) if count['turns'] else None

    badges = []
    if peak_slot and peak_slot['turns'] > 0:
        slot_badges = {
            'morning': ('🌅', '晨光好时光'),
            'afternoon': ('☀️', '午后茶话会'),
            'evening': ('🌆', '傍晚闲话家常'),
            'night': ('🌙', '夜话微光'),
        }
        icon, label = slot_badges[peak_slot['key']]
        badges.append(dict(icon=icon, label=label))
    if active_days >= 5:
        badges.append(dict(icon='🌟', label=f'打卡 {active_days} 天'))
    elif active_days >= 3:
        badges.append(dict(icon='💬', label=f'相伴 {active_days} 天'))
    if count['turns'] >= 15:
        badges.append(dict(icon='🔥', label='话匣子达人'))
    if comparison['turns_delta'] is not None and comparison['turns_delta'] > 0:
        badges.append(dict(icon='📈', label=f"比上周多聊 {comparison['turns_delta']} 轮"))
    if count['repeated_topics']:
        top_topic = max(count['repeated_topics'], key=lambda item: item['sessions'])
        badges.append(dict(icon='🏷️', label=f"常聊·{top_topic['topic']}"))
    happy_count = count['emotions'].get('开心', 0)
    if happy_count > 0:
        badges.append(dict(icon='😊', label=f'开心表达 {happy_count} 次'))
    reminders = data['reminders']
    if reminders and reminders['total'] > 0:
        done = reminders['feedback']['DONE']
        if done == reminders['total']:
            badges.append(dict(icon='✅', label='提醒全完成'))
        elif reminders['total'] >= 2 and done / reminders['total'] >= 0.8:
            badges.append(dict(icon='✅', label='提醒配合度高'))
    if count['simulated_turns']:
        badges.append(dict(icon='🧪', label=f"含 {count['simulated_turns']} 轮 Mock"))

    if count['turns'] == 0:
        if not data['collection_enabled']:
            headline = '互动统计暂未开启，开启后这里会记录每周陪伴小脚印。'
        else:
            headline = '本周暂时还没有文字互动记录，有空随时来和念念聊聊天。'
    else:
        headline = f"本周和念念相伴 {active_days} 天、聊了 {count['sessions']} 次（共 {count['turns']} 轮）"
        if peak_day:
            headline += f"，{peak_day['weekday']}聊得最起劲"
        if count['repeated_topics']:
            top_topic = max(count['repeated_topics'], key=lambda item: item['sessions'])
            headline += f"，常聊「{top_topic['topic']}」"
        headline += '。'

    return dict(
        headline=headline,
        active_days=active_days,
        badges=badges[:5],
        peak_day=peak_day,
        peak_slot=peak_slot['label'] if peak_slot else None,
        time_slots=time_slots,
    )


def narrative(report):
    data = report['current']
    count = data['interaction']
    highlights = report.get('highlights') or build_highlights(report)
    end_inclusive = (datetime.fromisoformat(data['period']['end_exclusive']).date() - timedelta(days=1)).isoformat()
    lines = [
        f"✨ 念念陪伴周报 · {data['period']['start']} ~ {end_inclusive}",
        highlights['headline'],
    ]
    if highlights['badges']:
        lines.append(' '.join(f"{item['icon']} {item['label']}" for item in highlights['badges']))

    delta = report['comparison']['turns_delta']
    trend = f"（较上周 {delta:+d} 轮）" if delta is not None else ''
    lines.append(
        f"📊 核心一览：{count['sessions']} 次交流 · {count['turns']} 轮互动{trend} · 活跃约 {count['active_seconds'] / 60:.1f} 分钟 · 夜间 {count['night_turns']} 轮"
    )
    if count['simulated_turns']:
        lines.append(f"🧪 注：包含 {count['simulated_turns']} 轮 Mock 对话，不作为真实陪伴效果证据。")

    max_turns = max((day['turns'] for day in count['days']), default=0)
    if max_turns > 0:
        lines.append('📅 本周每日节奏：')
        for day in count['days']:
            bar_len = max(1, round(day['turns'] / max_turns * 8)) if day['turns'] else 0
            bar = '█' * bar_len if bar_len else '·'
            star = ' ★' if highlights['peak_day'] and day['date'] == highlights['peak_day']['date'] else ''
            lines.append(f"  {_weekday_label(day['date'])} {bar:<8} {day['turns']} 轮{star}")

    emotions_active = [f'{key} {value}' for key, value in count['emotions'].items() if value]
    if emotions_active:
        lines.append('💛 情绪表达：' + ' · '.join(emotions_active))
    if count['repeated_topics']:
        lines.append('💬 常聊主题：' + ' · '.join(f"{item['topic']}({item['sessions']}次)" for item in count['repeated_topics']))
    reminders = data['reminders']
    if reminders is not None and reminders['total'] > 0:
        feedback = reminders['feedback']
        rate = round(feedback['DONE'] / reminders['total'] * 100)
        lines.append(
            f"⏰ 提醒反馈：共 {reminders['total']} 次，完成 {feedback['DONE']} 次（{rate}%），稍后 {feedback['LATER']}、跳过 {feedback['SKIPPED']}、待反馈 {feedback['PENDING'] + feedback['NO_RESPONSE']}"
        )
    if data['attention'] is not None and data['attention']['total'] > 0:
        lines.append(f"🔔 关注提示：{data['attention']['total']} 条（Mock {data['attention']['simulated']} 条）")
    lines.append(f"ℹ️ {NOTICE}")
    return '\n'.join(lines)


async def statistics(db, actor, fid, owner, start, end, timezone_name, reason, request_id):
    await access(db, actor, fid, owner, reason)
    result = await build(db, actor, fid, owner, start, end, timezone_name)
    event = await audit.record(db, actor.user_id, 'STATISTICS_READ', 'REPORT', owner, fid, request_id)
    event.reason = reason
    return result


async def weekly(db, actor, fid, owner, week, timezone_name, reason, request_id):
    await access(db, actor, fid, owner, reason)
    try:
        today = utcnow().astimezone(ZoneInfo(timezone_name)).date()
    except (ValueError, ZoneInfoNotFoundError):
        raise AppError('VALIDATION_ERROR', '请使用有效的 IANA 时区。', 422) from None
    week = week or today - timedelta(days=today.weekday())
    if week.weekday() != 0 or week > today or week < today - timedelta(days=28):
        raise AppError('VALIDATION_ERROR', '周报开始日期须为最近 28 天内的星期一。', 422)
    current = await build(db, actor, fid, owner, week, week + timedelta(days=7), timezone_name)
    previous = await build(db, actor, fid, owner, week - timedelta(days=7), week, timezone_name)
    a, b = current['interaction'], previous['interaction']
    comparison = {key + '_delta': a[key] - b[key] if a['turns'] and b['turns'] else None
        for key in ('sessions', 'turns', 'active_seconds', 'night_turns')}
    result = dict(family_id=str(fid), owner_user_id=str(owner), current=current, previous=previous, comparison=comparison)
    result['highlights'] = build_highlights(result)
    result['text'] = narrative(result)
    event = await audit.record(db, actor.user_id, 'WEEKLY_REPORT_READ', 'REPORT', owner, fid, request_id)
    event.reason = reason
    return result
