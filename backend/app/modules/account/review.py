from datetime import datetime, timezone
from hashlib import sha256
from uuid import UUID

from sqlalchemy import and_, case, select, tuple_
from sqlalchemy.orm import load_only

from app.modules.account.models import AccountDeletion, ProviderCopy
from app.modules.account.service import deletion_view
from app.modules.audit.models import AuditLog
from app.modules.auth.models import User
from app.modules.auth.service import codec
from app.modules.family.models import Family, FamilyMember
from app.platform.errors import AppError
from app.platform.identifiers import utcnow
from app.platform.pagination import cursor_key, page_result, page_rows


LIST = 'ACCOUNT_REVIEW_LIST'
DETAIL = 'ACCOUNT_REVIEW_DETAIL'
DELETION = 'ACCOUNT_REVIEW_DELETION'
QUEUE = 'ACCOUNT_REVIEW_QUEUE'
ACTIVITY = 'ACCOUNT_REVIEW_ACTIVITY'
ACTIONS = (LIST, DETAIL, DELETION, QUEUE, ACTIVITY)
ACCOUNT_COLUMNS = (User.id, User.username, User.global_status, User.created_at)


def account_view(row):
    erased = row.global_status == 'DELETED'
    return dict(id=str(row.id), username=None if erased else row.username,
                status=row.global_status, created_at=None if erased else row.created_at)


async def account_page(db, actor, settings, body):
    search = body.search.strip().lower()
    query = select(User).options(load_only(*ACCOUNT_COLUMNS))
    if body.status:
        query = query.where(User.global_status == body.status)
    if search:
        try:
            identifier = UUID(search)
        except ValueError:
            query = query.where(User.global_status != 'DELETED', User.username.contains(search, autoescape=True))
        else:
            # A username may also be a 32-character hexadecimal string.
            query = query.where((User.id == identifier) |
                ((User.global_status != 'DELETED') & (User.username == search)))
    fingerprint = sha256(search.encode()).hexdigest()
    scope = f'account-review:{actor.user_id}:{body.status}:{fingerprint}'
    rows, page = await page_rows(db, query, User, codec(settings), scope, body.limit, body.cursor)
    return dict(items=[account_view(row) for row in rows], page=page)


async def account_detail(db, user_id):
    # One statement gives the account and memberships the same MVCC snapshot.
    rows = (await db.execute(select(User, Family.id, Family.name, FamilyMember.role, FamilyMember.status)
        .options(load_only(*ACCOUNT_COLUMNS))
        .outerjoin(FamilyMember, and_(FamilyMember.user_id == User.id, User.global_status != 'DELETED'))
        .outerjoin(Family, and_(FamilyMember.family_id == Family.id, Family.deleted_at.is_(None)))
        .where(User.id == user_id)
        .order_by(FamilyMember.created_at.desc(), FamilyMember.id.desc()))).all()
    if not rows:
        raise AppError('ACCOUNT_REVIEW_NOT_FOUND', '未找到该账号。', 404)
    memberships = [dict(family_id=str(fid), family_name=name, role=role, status=status)
                   for _, fid, name, role, status in rows if fid]
    return dict(account=account_view(rows[0][0]), memberships=memberships)


COPY_TYPES = {
    'LLM': '对话模型', 'IMAGE': '形象生成', 'NOTIFICATION': '外部通知',
    'COSYVOICE': '家人音色', 'DEVICE_SPEECH_UNVERIFIED': '设备语音',
    'LEGACY_UNVERIFIED': '历史副本',
}


async def deletion_progress(db, user_id):
    if not await db.scalar(select(User.id).where(User.id == user_id)):
        raise AppError('ACCOUNT_REVIEW_NOT_FOUND', '未找到该账号。', 404)
    row = await db.scalar(select(AccountDeletion).where(AccountDeletion.user_id == user_id))
    if row is None:
        return None
    status = await deletion_view(db, row)
    copies = {}
    for copy in status['providers']:
        category = COPY_TYPES.get(copy['provider'].partition(':')[0], '其他第三方副本')
        counts = copies.setdefault(category, dict(category=category, tracked=0, confirmed=0))
        counts['tracked'] += 1
        counts['confirmed'] += copy['status'] == 'CONFIRMED'
    return {key: status[key] for key in ('id', 'status', 'local_status', 'requested_at', 'local_erased_at', 'backup')} | {
        'providers': list(copies.values())}


async def deletion_queue(db, actor, settings, stage, limit, cursor):
    receipt = AccountDeletion
    local = receipt.local_status != 'ERASED'
    backup = receipt.backup_confirmed_at.is_(None)
    providers = select(ProviderCopy.id).where(ProviderCopy.user_id == receipt.user_id,
        ProviderCopy.confirmed_at.is_(None)).exists()
    stages = {'LOCAL': local, 'BACKUP': backup, 'PROVIDERS': providers}
    # Earliest unverified backup deadline first. Rows with verified backups
    # sort last without a time-dependent cursor changing at the deadline.
    priority = case((backup, receipt.backup_due_at), else_=datetime(9999, 1, 1, tzinfo=timezone.utc))
    scope = f'account-review-queue:{actor.user_id}:{stage}'
    signer = codec(settings)
    query = select(receipt.id, receipt.user_id, receipt.requested_at, receipt.local_status,
        receipt.backup_due_at, backup.label('backup_pending'), providers.label('providers_pending'),
        priority.label('priority')).where(stages[stage] if stage else local | backup | providers)
    if cursor:
        query = query.where(tuple_(priority, receipt.id) > tuple_(*cursor_key(signer, scope, cursor)))
    rows = (await db.execute(query.order_by(priority, receipt.id).limit(limit + 1))).all()
    rows, page = page_result(rows, signer, scope, limit, lambda row: (row.priority, row.id))
    now = utcnow()
    return dict(items=[dict(id=str(row.id), user_id=str(row.user_id), requested_at=row.requested_at,
                           local_status=row.local_status, backup_due_at=row.backup_due_at,
                           backup_pending=row.backup_pending, providers_pending=row.providers_pending,
                           backup_overdue=row.backup_pending and row.backup_due_at < now) for row in rows], page=page)


async def activity_page(db, actor, settings, filters):
    columns = (AuditLog.actor_user_id, AuditLog.action, AuditLog.target_type, AuditLog.target_id,
               AuditLog.created_at, AuditLog.result)
    query = select(AuditLog).options(load_only(*columns)).where(AuditLog.action.in_(ACTIONS))
    if filters.actor_id:
        query = query.where(AuditLog.actor_user_id == filters.actor_id)
    if filters.user_id:
        receipts = select(AccountDeletion.id).where(AccountDeletion.user_id == filters.user_id)
        query = query.where(((AuditLog.target_type == 'USER') & (AuditLog.target_id == filters.user_id)) |
                            ((AuditLog.target_type == 'ACCOUNT_DELETION') & AuditLog.target_id.in_(receipts)))
    if filters.deletion_id:
        query = query.where(AuditLog.target_type == 'ACCOUNT_DELETION', AuditLog.target_id == filters.deletion_id)
    if filters.result:
        query = query.where(AuditLog.result == filters.result)
    if filters.since:
        query = query.where(AuditLog.created_at >= filters.since)
    if filters.until:
        query = query.where(AuditLog.created_at < filters.until)
    fingerprint = sha256(filters.model_dump_json(exclude={'limit', 'cursor'}).encode()).hexdigest()
    rows, page = await page_rows(db, query, AuditLog, codec(settings),
        f'account-review-audit:{actor.user_id}:{fingerprint}', filters.limit, filters.cursor)
    return dict(items=[dict(actor_id=str(row.actor_user_id) if row.actor_user_id else None,
                           action=row.action, target_type=row.target_type,
                           target_id=str(row.target_id) if row.target_id else None,
                           created_at=row.created_at, result=row.result) for row in rows], page=page)
