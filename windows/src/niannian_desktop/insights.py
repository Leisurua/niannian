import tkinter as tk
from datetime import datetime, timedelta, timezone
from tkinter import ttk

from niannian_desktop.api import ClientError

WEEKDAYS = ('周一', '周二', '周三', '周四', '周五', '周六', '周日')
SLOT_COLORS = ('#F59E0B', '#FB7185', '#6366F1', '#334155')
EMOTION_COLORS = {
    '开心': '#10B981',
    '思念家人': '#F59E0B',
    '担忧': '#F97316',
    '孤独': '#8B5CF6',
    '难过': '#64748B',
}
REMINDER_SEGMENTS = (
    ('DONE', '完成', '#10B981'),
    ('LATER', '稍后', '#F59E0B'),
    ('SKIPPED', '跳过', '#94A3B8'),
    ('PENDING', '待反馈', '#CBD5E1'),
    ('NO_RESPONSE', '未响应', '#FCA5A5'),
)


def summarize_weekly_payload(payload: dict) -> dict:
    """Normalize weekly report payload for card & chart rendering (works with legacy payloads too)."""
    current = payload.get('current') or {}
    interaction = current.get('interaction') or {}
    comparison = payload.get('comparison') or {}
    highlights = payload.get('highlights') or {}
    days = interaction.get('days') or []
    hours = interaction.get('hourly_turns') or [0] * 24

    time_slots = highlights.get('time_slots') or [
        {'key': 'morning', 'label': '上午', 'range': '06-12', 'turns': sum(hours[6:12])},
        {'key': 'afternoon', 'label': '下午', 'range': '12-18', 'turns': sum(hours[12:18])},
        {'key': 'evening', 'label': '晚间', 'range': '18-22', 'turns': sum(hours[18:22])},
        {'key': 'night', 'label': '夜间', 'range': '22-06', 'turns': sum(hours[22:]) + sum(hours[:6])},
    ]

    period = current.get('period') or {}
    start_str = period.get('start', '')
    end_excl = period.get('end_exclusive', '')
    end_str = end_excl
    if end_excl:
        try:
            end_str = (datetime.fromisoformat(end_excl).date() - timedelta(days=1)).isoformat()
        except ValueError:
            end_str = end_excl

    peak_day = highlights.get('peak_day')
    if peak_day is None and days:
        active = [d for d in days if d.get('turns', 0) > 0]
        if active:
            top = max(active, key=lambda d: (d.get('turns', 0), d.get('active_seconds', 0)))
            peak_day = {'date': top['date'], 'turns': top['turns']}

    return {
        'period_label': f'{start_str} ~ {end_str}' if start_str else '',
        'headline': highlights.get('headline') or payload.get('text', '').splitlines()[0] if payload.get('text') else '',
        'badges': highlights.get('badges') or [],
        'sessions': interaction.get('sessions', 0),
        'turns': interaction.get('turns', 0),
        'active_minutes': round(interaction.get('active_seconds', 0) / 60, 1),
        'night_turns': interaction.get('night_turns', 0),
        'simulated_turns': interaction.get('simulated_turns', 0),
        'sessions_delta': comparison.get('sessions_delta'),
        'turns_delta': comparison.get('turns_delta'),
        'active_minutes_delta': (
            round(comparison['active_seconds_delta'] / 60, 1)
            if comparison.get('active_seconds_delta') is not None
            else None
        ),
        'days': days,
        'peak_date': peak_day.get('date') if peak_day else None,
        'time_slots': time_slots,
        'emotions': interaction.get('emotions') or {},
        'repeated_topics': interaction.get('repeated_topics') or [],
        'reminders': current.get('reminders'),
        'attention': current.get('attention'),
        'notice': current.get('notice', ''),
        'missing_data': current.get('missing_data') or [],
        'methodology': current.get('methodology', ''),
        'raw_text': payload.get('text', ''),
    }


def _format_delta(value, unit='', is_float=False):
    if value is None:
        return '暂无上周对比'
    if value == 0:
        return f'与上周持平'
    arrow = '▲' if value > 0 else '▼'
    text = f'{abs(value):.1f}' if is_float else f'{abs(int(value))}'
    return f'{arrow} 较上周 {text}{unit}'


class InsightsPanel(ttk.Frame):
    def __init__(self, parent, app):
        super().__init__(parent, padding=16)
        self.app = app
        self.cities, self.subjects = [], []
        self.context = None
        self.generation = 0
        self.expiry = None
        self.weather_expiry = None
        self.watch = None
        self._notes_expanded = False
        self._last_report = None

        weather = ttk.LabelFrame(self, text='城市天气 · Open-Meteo', padding=10)
        weather.pack(fill='x')
        ttk.Label(weather, text='手动选择关注城市；城市名发送至 Open-Meteo，不读取设备位置。').pack(anchor='w')
        row = ttk.Frame(weather)
        row.pack(fill='x', pady=6)
        self.city_query = tk.StringVar()
        ttk.Entry(row, textvariable=self.city_query, width=18).pack(side='left')
        ttk.Button(row, text='搜索城市', command=self.search_city).pack(side='left', padx=6)
        self.city_choice = ttk.Combobox(row, state='readonly', width=25)
        self.city_choice.pack(side='left')
        ttk.Button(row, text='查询 / 刷新天气', command=self.weather).pack(side='left', padx=6)
        self.weather_text = tk.StringVar(value='请选择城市。')
        ttk.Label(weather, textvariable=self.weather_text, wraplength=750).pack(anchor='w')

        report = ttk.LabelFrame(self, text='陪伴周报 · 交流观察线索', padding=10)
        report.pack(fill='both', expand=True, pady=(12, 0))
        row = ttk.Frame(report)
        row.pack(fill='x')
        ttk.Button(row, text='读取长辈列表', command=self.load_subjects).pack(side='left')
        self.subject_choice = ttk.Combobox(row, state='readonly', width=14)
        self.subject_choice.pack(side='left', padx=6)
        self.subject_choice.bind('<<ComboboxSelected>>', lambda _: self.clear_report())
        monday = datetime.now(timezone(timedelta(hours=8))).date()
        monday -= timedelta(days=monday.weekday())
        self.week = ttk.Combobox(row, state='readonly', width=11, values=[str(monday - timedelta(weeks=i)) for i in range(4)])
        self.week.current(0)
        self.week.pack(side='left')
        self.week.bind('<<ComboboxSelected>>', lambda _: self.clear_report())
        self.reason = ttk.Combobox(row, state='readonly', width=10, values=['关心近况', '跟进交流'])
        self.reason.pack(side='left', padx=6)
        ttk.Button(row, text='生成周报', command=self.report).pack(side='left')
        ttk.Label(
            report,
            text='需长辈开启本人统计并向家属授权；页面离开或 30 秒后清除报告，请刷新复验权限。',
            wraplength=780,
        ).pack(anchor='w', pady=(6, 8))

        viewer = ttk.Frame(report)
        viewer.pack(fill='both', expand=True)
        self.report_canvas = tk.Canvas(viewer, bg='#F8FAFC', highlightthickness=0, bd=0)
        scrollbar = ttk.Scrollbar(viewer, orient='vertical', command=self.report_canvas.yview)
        self.report_body = tk.Frame(self.report_canvas, bg='#F8FAFC')
        self._body_window = self.report_canvas.create_window((0, 0), window=self.report_body, anchor='nw')
        self.report_canvas.configure(yscrollcommand=scrollbar.set)
        self.report_canvas.pack(side='left', fill='both', expand=True)
        scrollbar.pack(side='right', fill='y')
        self.report_body.bind('<Configure>', lambda _: self.report_canvas.configure(scrollregion=self.report_canvas.bbox('all')))
        self.report_canvas.bind('<Configure>', self._on_canvas_resize)
        self.report_canvas.bind('<MouseWheel>', self._on_mousewheel)

        self.set_report('点击「生成周报」，查看本周的趣味陪伴卡片与互动图表。')

        self.bind('<Unmap>', lambda _: self.clear())
        self.bind('<Destroy>', self.dispose)
        self.observe()

    def _on_canvas_resize(self, event):
        self.report_canvas.itemconfigure(self._body_window, width=max(event.width - 4, 320))

    def _on_mousewheel(self, event):
        if self.report_canvas.winfo_exists():
            self.report_canvas.yview_scroll(int(-1 * (event.delta / 120)), 'units')

    def dispose(self, event):
        if event.widget == self:
            for handle in (self.watch, self.expiry, self.weather_expiry):
                if handle:
                    self.after_cancel(handle)
            self.generation += 1

    def observe(self):
        context = (
            id(self.app.client),
            self.app.selected_family_id,
            bool(self.app.client and self.app.client.access_token),
            self.app._exit_requested,
        )
        if context != self.context:
            self.clear()
            self.context = context
            self.subjects = []
            self.subject_choice.set('')
            self.subject_choice['values'] = []
            self.cities = []
            self.city_choice.set('')
            self.city_choice['values'] = []
            self.city_query.set('')
            self.reason.set('')
        if self.winfo_ismapped() and self.app.focus_displayof() is None:
            self.clear()
        self.watch = self.after(1000, self.observe)

    def clear_report(self):
        self.generation += 1
        self._last_report = None
        self._notes_expanded = False
        self.set_report('')
        if self.expiry:
            self.after_cancel(self.expiry)
            self.expiry = None

    def clear(self):
        self.clear_report()
        if self.weather_expiry:
            self.after_cancel(self.weather_expiry)
            self.weather_expiry = None
        self.weather_text.set('请选择城市并刷新天气。')

    def _clear_body(self):
        for child in self.report_body.winfo_children():
            child.destroy()

    def set_report(self, value):
        self._clear_body()
        if not value:
            return
        card = tk.Frame(self.report_body, bg='#FFFFFF', bd=1, relief='solid', padx=16, pady=14)
        card.pack(fill='x', padx=8, pady=8)
        tk.Label(
            card,
            text=value,
            bg='#FFFFFF',
            fg='#334155',
            font=('Microsoft YaHei UI', 10),
            justify='left',
            wraplength=700,
        ).pack(anchor='w')
        self.report_canvas.yview_moveto(0)

    def render_weekly_report(self, payload: dict):
        if not isinstance(payload, dict) or 'current' not in payload:
            self.set_report(payload.get('text', '') if isinstance(payload, dict) else str(payload))
            return
        self._last_report = payload
        self._notes_expanded = False
        self._clear_body()
        data = summarize_weekly_payload(payload)

        hero = tk.Frame(self.report_body, bg='#FFF7ED', highlightbackground='#FDBA74', highlightthickness=1, padx=16, pady=12)
        hero.pack(fill='x', padx=8, pady=(8, 8))
        header_row = tk.Frame(hero, bg='#FFF7ED')
        header_row.pack(fill='x')
        tk.Label(
            header_row,
            text='✨ 本周陪伴小结',
            bg='#FFF7ED',
            fg='#C2410C',
            font=('Microsoft YaHei UI', 11, 'bold'),
        ).pack(side='left')
        if data['period_label']:
            tk.Label(
                header_row,
                text=data['period_label'],
                bg='#FFF7ED',
                fg='#9A3412',
                font=('Microsoft YaHei UI', 9),
            ).pack(side='right')
        tk.Label(
            hero,
            text=data['headline'],
            bg='#FFF7ED',
            fg='#1E293B',
            font=('Microsoft YaHei UI', 12, 'bold'),
            justify='left',
            wraplength=700,
        ).pack(anchor='w', pady=(6, 6))

        if data['badges']:
            badge_container = tk.Frame(hero, bg='#FFF7ED')
            badge_container.pack(fill='x', pady=(2, 0))
            row_frame = tk.Frame(badge_container, bg='#FFF7ED')
            row_frame.pack(fill='x')
            row_chars = 0
            for item in data['badges']:
                text = f" {item.get('icon', '✨')} {item.get('label', '')} "
                if row_chars > 0 and row_chars + len(text) > 36:
                    row_frame = tk.Frame(badge_container, bg='#FFF7ED')
                    row_frame.pack(fill='x', pady=(4, 0))
                    row_chars = 0
                pill = tk.Label(
                    row_frame,
                    text=text,
                    bg='#FFEDD5',
                    fg='#9A3412',
                    font=('Microsoft YaHei UI', 9, 'bold'),
                    padx=6,
                    pady=3,
                )
                pill.pack(side='left', padx=(0, 6), pady=1)
                row_chars += len(text)

        kpi_row = tk.Frame(self.report_body, bg='#F8FAFC')
        kpi_row.pack(fill='x', padx=8, pady=(0, 8))
        reminders = data['reminders']
        if reminders is not None and reminders.get('total', 0) > 0:
            done = reminders['feedback'].get('DONE', 0)
            total = reminders['total']
            reminder_val = f'{round(done / total * 100)}%'
            reminder_sub = f'完成 {done}/{total} 次'
        else:
            reminder_val = '—'
            reminder_sub = '暂无提醒记录'

        kpis = [
            ('交流次数', f"{data['sessions']} 次", _format_delta(data['sessions_delta'], ' 次'), '#EA580C'),
            ('互动轮数', f"{data['turns']} 轮", _format_delta(data['turns_delta'], ' 轮'), '#2563EB'),
            ('活跃时长', f"{data['active_minutes']:.1f} 分钟", _format_delta(data['active_minutes_delta'], ' 分钟', True), '#059669'),
            ('提醒完成率', reminder_val, reminder_sub, '#7C3AED'),
        ]
        for idx, (title, value, sub, accent) in enumerate(kpis):
            card = tk.Frame(kpi_row, bg='#FFFFFF', highlightbackground='#E2E8F0', highlightthickness=1, padx=12, pady=10)
            card.grid(row=0, column=idx, sticky='nsew', padx=(0 if idx == 0 else 4, 0 if idx == 3 else 4))
            kpi_row.grid_columnconfigure(idx, weight=1)
            tk.Label(card, text=title, bg='#FFFFFF', fg='#64748B', font=('Microsoft YaHei UI', 9)).pack(anchor='w')
            tk.Label(card, text=value, bg='#FFFFFF', fg=accent, font=('Microsoft YaHei UI', 15, 'bold')).pack(anchor='w', pady=(2, 2))
            tk.Label(card, text=sub, bg='#FFFFFF', fg='#64748B', font=('Microsoft YaHei UI', 8)).pack(anchor='w')

        tags = []
        if data['repeated_topics']:
            topics_str = '、'.join(f"{t['topic']}({t['sessions']}次)" for t in data['repeated_topics'])
            tags.append(f'💬 常聊主题：{topics_str}')
        if data['simulated_turns']:
            tags.append(f"🧪 含 {data['simulated_turns']} 轮 Mock 对话（不作为真实陪伴效果证据）")
        if data['attention'] and data['attention'].get('total', 0) > 0:
            tags.append(f"🔔 关注提示：{data['attention']['total']} 条")
        if tags:
            tag_card = tk.Frame(self.report_body, bg='#FFFFFF', highlightbackground='#E2E8F0', highlightthickness=1, padx=12, pady=8)
            tag_card.pack(fill='x', padx=8, pady=(0, 8))
            tk.Label(
                tag_card,
                text='   |   '.join(tags),
                bg='#FFFFFF',
                fg='#334155',
                font=('Microsoft YaHei UI', 9),
                justify='left',
                wraplength=700,
            ).pack(anchor='w')

        self._draw_daily_chart(data)

        self._draw_breakdown_charts(data)

        footer = tk.Frame(self.report_body, bg='#F8FAFC')
        footer.pack(fill='x', padx=8, pady=(4, 10))
        notes_frame = tk.Frame(footer, bg='#FFFFFF', highlightbackground='#E2E8F0', highlightthickness=1, padx=12, pady=8)

        def toggle_notes():
            self._notes_expanded = not self._notes_expanded
            if self._notes_expanded:
                toggle_btn.configure(text='▾ 收起数据说明与统计口径')
                notes_frame.pack(fill='x', pady=(6, 0))
            else:
                toggle_btn.configure(text='▸ 查看数据说明与统计口径')
                notes_frame.pack_forget()

        toggle_btn = ttk.Button(footer, text='▸ 查看数据说明与统计口径', command=toggle_notes)
        toggle_btn.pack(anchor='w')
        note_lines = [line for line in [data['notice'], *data['missing_data'], data['methodology']] if line]
        tk.Label(
            notes_frame,
            text='\n'.join(note_lines),
            bg='#FFFFFF',
            fg='#64748B',
            font=('Microsoft YaHei UI', 8),
            justify='left',
            wraplength=700,
        ).pack(anchor='w')
        self.report_canvas.yview_moveto(0)

    def _draw_daily_chart(self, data: dict):
        card = tk.Frame(self.report_body, bg='#FFFFFF', highlightbackground='#E2E8F0', highlightthickness=1, padx=12, pady=10)
        card.pack(fill='x', padx=8, pady=(0, 8))
        tk.Label(card, text='📊 本周每日陪伴节奏（互动轮数）', bg='#FFFFFF', fg='#1E293B', font=('Microsoft YaHei UI', 10, 'bold')).pack(anchor='w', pady=(0, 6))

        canvas = tk.Canvas(card, width=700, height=175, bg='#FFFFFF', highlightthickness=0)
        canvas.pack(fill='x')
        days = data['days']
        if not days:
            canvas.create_text(350, 85, text='暂无每日互动数据', fill='#94A3B8', font=('Microsoft YaHei UI', 10))
            return

        max_turns = max((d.get('turns', 0) for d in days), default=0)
        left, right, top, bottom = 36, 680, 24, 134
        chart_h = bottom - top

        for frac in (0.0, 0.5, 1.0):
            y = bottom - chart_h * frac
            canvas.create_line(left, y, right, y, fill='#E2E8F0', dash=(3, 3))
            if max_turns > 0:
                val = int(round(max_turns * frac))
                canvas.create_text(left - 8, y, text=str(val), anchor='e', fill='#94A3B8', font=('Microsoft YaHei UI', 8))

        if max_turns == 0:
            canvas.create_text((left + right) / 2, (top + bottom) / 2, text='本周还没有互动记录，期待下一次聊天 ☕', fill='#94A3B8', font=('Microsoft YaHei UI', 10))

        count = len(days)
        slot_w = (right - left) / max(count, 1)
        bar_w = min(44, slot_w * 0.52)
        for i, day in enumerate(days):
            cx = left + slot_w * (i + 0.5)
            turns = day.get('turns', 0)
            is_peak = data['peak_date'] == day.get('date') and turns > 0
            bar_h = (turns / max_turns * (chart_h - 10)) if max_turns > 0 and turns > 0 else 0
            if bar_h > 0:
                bar_h = max(bar_h, 8)
                color = '#F59E0B' if is_peak else '#FB923C'
                canvas.create_rectangle(cx - bar_w / 2, bottom - bar_h, cx + bar_w / 2, bottom, fill=color, outline='')
                label = f'★ {turns}' if is_peak else str(turns)
                canvas.create_text(cx, bottom - bar_h - 10, text=label, fill='#B45309' if is_peak else '#475569', font=('Microsoft YaHei UI', 9, 'bold' if is_peak else 'normal'))
            else:
                canvas.create_line(cx - bar_w / 3, bottom, cx + bar_w / 3, bottom, fill='#CBD5E1', width=2)

            iso = day.get('date', '')
            try:
                dt = datetime.fromisoformat(iso)
                wk = WEEKDAYS[dt.weekday()]
                md = dt.strftime('%m-%d')
            except ValueError:
                wk, md = f'D{i + 1}', iso[-5:]
            canvas.create_text(cx, bottom + 14, text=wk, fill='#334155', font=('Microsoft YaHei UI', 9, 'bold' if is_peak else 'normal'))
            canvas.create_text(cx, bottom + 30, text=md, fill='#94A3B8', font=('Microsoft YaHei UI', 8))

    def _draw_breakdown_charts(self, data: dict):
        row = tk.Frame(self.report_body, bg='#F8FAFC')
        row.pack(fill='x', padx=8, pady=(0, 8))
        row.grid_columnconfigure(0, weight=1)
        row.grid_columnconfigure(1, weight=1)

        left_card = tk.Frame(row, bg='#FFFFFF', highlightbackground='#E2E8F0', highlightthickness=1, padx=12, pady=10)
        left_card.grid(row=0, column=0, sticky='nsew', padx=(0, 4))
        tk.Label(left_card, text='🕐 互动时段分布', bg='#FFFFFF', fg='#1E293B', font=('Microsoft YaHei UI', 10, 'bold')).pack(anchor='w', pady=(0, 6))
        c1 = tk.Canvas(left_card, width=325, height=136, bg='#FFFFFF', highlightthickness=0)
        c1.pack(fill='x')
        slots = data['time_slots']
        max_slot = max((s.get('turns', 0) for s in slots), default=0)
        for idx, slot in enumerate(slots):
            y = 14 + idx * 31
            turns = slot.get('turns', 0)
            c1.create_text(4, y + 7, text=f"{slot['label']} {slot['range']}", anchor='w', fill='#475569', font=('Microsoft YaHei UI', 9))
            bar_x0, bar_max = 114, 152
            c1.create_rectangle(bar_x0, y, bar_x0 + bar_max, y + 14, fill='#F1F5F9', outline='')
            if max_slot > 0 and turns > 0:
                w = max(8, turns / max_slot * bar_max)
                c1.create_rectangle(bar_x0, y, bar_x0 + w, y + 14, fill=SLOT_COLORS[idx % len(SLOT_COLORS)], outline='')
            c1.create_text(bar_x0 + bar_max + 8, y + 7, text=f'{turns} 轮', anchor='w', fill='#334155', font=('Microsoft YaHei UI', 9))

        right_card = tk.Frame(row, bg='#FFFFFF', highlightbackground='#E2E8F0', highlightthickness=1, padx=12, pady=10)
        right_card.grid(row=0, column=1, sticky='nsew', padx=(4, 0))
        tk.Label(right_card, text='💛 情绪表达与提醒反馈', bg='#FFFFFF', fg='#1E293B', font=('Microsoft YaHei UI', 10, 'bold')).pack(anchor='w', pady=(0, 6))
        c2 = tk.Canvas(right_card, width=325, height=136, bg='#FFFFFF', highlightthickness=0)
        c2.pack(fill='x')

        emotions = sorted(((k, v) for k, v in data['emotions'].items() if v > 0), key=lambda item: -item[1])
        y_cursor = 10
        if emotions:
            max_e = max(v for _, v in emotions)
            for label, val in emotions[:3]:
                c2.create_text(4, y_cursor + 6, text=label, anchor='w', fill='#475569', font=('Microsoft YaHei UI', 9))
                bar_x0, bar_max = 88, 172
                c2.create_rectangle(bar_x0, y_cursor, bar_x0 + bar_max, y_cursor + 13, fill='#F1F5F9', outline='')
                w = max(8, val / max_e * bar_max)
                c2.create_rectangle(bar_x0, y_cursor, bar_x0 + w, y_cursor + 13, fill=EMOTION_COLORS.get(label, '#6366F1'), outline='')
                c2.create_text(bar_x0 + bar_max + 8, y_cursor + 6, text=f'{val} 次', anchor='w', fill='#334155', font=('Microsoft YaHei UI', 9))
                y_cursor += 24
        else:
            c2.create_text(4, y_cursor + 6, text='本周暂无明确情绪词记录', anchor='w', fill='#94A3B8', font=('Microsoft YaHei UI', 9))
            y_cursor += 28

        reminders = data['reminders']
        y_bar = max(y_cursor + 8, 94)
        c2.create_text(4, y_bar - 10, text='提醒反馈构成', anchor='w', fill='#64748B', font=('Microsoft YaHei UI', 8, 'bold'))
        if reminders and reminders.get('total', 0) > 0:
            total = reminders['total']
            fb = reminders.get('feedback') or {}
            x_cur, full_w = 4, 310
            legend = []
            for key, title, color in REMINDER_SEGMENTS:
                cnt = fb.get(key, 0)
                if cnt > 0:
                    seg_w = cnt / total * full_w
                    c2.create_rectangle(x_cur, y_bar, x_cur + seg_w, y_bar + 14, fill=color, outline='')
                    x_cur += seg_w
                    legend.append(f'{title}{cnt}')
            c2.create_text(4, y_bar + 24, text=' · '.join(legend), anchor='w', fill='#475569', font=('Microsoft YaHei UI', 8))
        else:
            c2.create_rectangle(4, y_bar, 314, y_bar + 14, fill='#F1F5F9', outline='')
            c2.create_text(4, y_bar + 24, text='本期暂无可用提醒执行记录', anchor='w', fill='#94A3B8', font=('Microsoft YaHei UI', 8))

    def run(self, label, operation, success):
        if self.app.busy:
            return
        try:
            client = self.app._require_client()
        except ClientError as error:
            self.app._show_error(error)
            return
        generation = self.generation
        family = self.app.selected_family_id

        def accept(value):
            if (
                self.winfo_exists()
                and self.winfo_ismapped()
                and generation == self.generation
                and family == self.app.selected_family_id
                and client is self.app.client
            ):
                success(value)

        self.app._run(label, lambda: operation(client), accept)

    def search_city(self):
        query = self.city_query.get().strip()
        if not 2 <= len(query) <= 80:
            self.weather_text.set('请输入 2—80 个字符的城市名。')
            return
        self.clear()
        self.cities = []
        self.city_choice['values'] = []
        self.city_choice.set('')

        def show(items):
            self.cities = items
            self.city_choice['values'] = [city['label'] for city in items]
            self.weather_text.set('请选择搜索结果，再查询天气。' if items else '未找到城市，请尝试拼音。')

        self.run('搜索城市', lambda client: client.weather_cities(query), show)

    def weather(self):
        index = self.city_choice.current()
        self.clear()
        if not 0 <= index < len(self.cities):
            return
        city = self.cities[index]

        def show(value):
            stamp = datetime.fromisoformat(value['observed_at']).astimezone(timezone(timedelta(seconds=value['utc_offset_seconds'])))
            self.weather_text.set(
                f"{city['label']} · {value['temperature_c']}°C · {value['description']}\n"
                f"数据时间：{stamp:%m-%d %H:%M %z}；来源：Open-Meteo（https://open-meteo.com/）"
            )
            remaining = max(0, (stamp + timedelta(hours=3) - datetime.now(timezone.utc)).total_seconds())
            self.weather_expiry = self.after(
                int(min(900, remaining) * 1000),
                lambda: self.weather_text.set('天气需要更新，请点击刷新。'),
            )

        self.run('读取天气', lambda client: client.weather_current(city['id']), show)

    def load_subjects(self):
        family = self.app.selected_family_id
        self.clear_report()
        if not family:
            self.set_report('请先登录并选择家庭。')
            return
        self.subjects = []
        self.subject_choice.set('')
        self.subject_choice['values'] = []

        def show(items):
            self.subjects = items
            self.subject_choice['values'] = [item.get('display_name', '长辈') for item in items]
            if items:
                self.subject_choice.current(0)
            else:
                self.set_report('当前家庭暂无可选长辈。')

        self.run('读取长辈', lambda client: client.report_subjects(family), show)

    def report(self):
        self.clear_report()
        index = self.subject_choice.current()
        if not 0 <= index < len(self.subjects):
            self.set_report('请先读取并选择长辈。')
            return
        elder = self.app.client and self.app.client.login_kind == 'elder'
        reasons = {'关心近况': 'FAMILY_CHECK_IN', '跟进交流': 'FOLLOW_UP'}
        reason = None if elder else reasons.get(self.reason.get())
        if not elder and reason is None:
            self.set_report('请选择本次查看理由。')
            return
        family, owner, week = self.app.selected_family_id, self.subjects[index]['id'], self.week.get()

        def show(value):
            self.render_weekly_report(value)
            self.expiry = self.after(30_000, self.clear_report)

        self.run('生成周报', lambda client: client.weekly_report(family, owner, week, reason), show)
