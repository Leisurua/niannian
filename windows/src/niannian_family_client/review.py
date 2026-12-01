"""Read-only account review within the Windows family client."""

import tkinter as tk
from datetime import date, datetime, time, timedelta
from tkinter import ttk
from uuid import UUID

from .api import ClientError
from .members import ROLE_NAMES, STATUS_NAMES


ACCOUNT_STATES = {"ACTIVE": "正常", "SUSPENDED": "已停用", "DELETED": "已注销"}
FILTERS = {"全部状态": None, **{name: code for code, name in ACCOUNT_STATES.items()}}
ACTIONS = {"ACCOUNT_REVIEW_LIST": "查看用户列表", "ACCOUNT_REVIEW_DETAIL": "查看用户详情",
           "ACCOUNT_REVIEW_DELETION": "查看注销进度", "ACCOUNT_REVIEW_ACTIVITY": "查看操作审计",
           "ACCOUNT_REVIEW_QUEUE": "查看注销队列"}
TARGETS = {"USER": "账户", "ACCOUNT_DELETION": "注销单", "USER_DIRECTORY": "用户目录",
           "ACCOUNT_REVIEW_AUDIT": "操作记录", "ACCOUNT_DELETION_QUEUE": "注销队列"}
RESULTS = {"SUCCEEDED": "成功", "DENIED": "已拒绝", "FAILED": "失败"}
LOCAL_STATES = {"PENDING": "待处理", "RETRY": "待重试", "ERASED": "已清理"}
BACKUP_STATES = {"CONFIRMED": "已核验", "REQUIRES_OPERATOR": "待核验"}
QUEUE_FILTERS = {"全部未完成": None, "服务端待处理": "LOCAL", "备份待核验": "BACKUP", "第三方待核验": "PROVIDERS"}
AUDIT_RESULTS = {"全部结果": None, **{name: code for code, name in RESULTS.items()}}
AUDIT_FIELDS = (("actor_id", "操作者 ID"), ("user_id", "用户 ID"), ("deletion_id", "注销单 ID"),
                ("since", "开始日期 YYYY-MM-DD"), ("until", "结束日期 YYYY-MM-DD"))


def local_time(value):
    return datetime.fromisoformat(value).astimezone().strftime("%Y-%m-%d %H:%M:%S") if value else "—"


def table(parent, columns, height=8):
    frame = ttk.Frame(parent)
    frame.pack(fill="both", expand=True)
    keys = [key for key, _, _ in columns]
    tree = ttk.Treeview(frame, columns=keys, show="headings", selectmode="browse", height=height)
    for key, label, width in columns:
        tree.heading(key, text=label)
        tree.column(key, width=width, minwidth=width, stretch=False)
    vertical = ttk.Scrollbar(frame, orient="vertical", command=tree.yview)
    horizontal = ttk.Scrollbar(frame, orient="horizontal", command=tree.xview)
    tree.configure(yscrollcommand=vertical.set, xscrollcommand=horizontal.set)
    vertical.pack(side="right", fill="y")
    horizontal.pack(side="bottom", fill="x")
    tree.pack(fill="both", expand=True)
    return tree


class PagedTable:
    def __init__(self, parent, load, render):
        self.load = load
        self.render = render
        self.cursors = [None]
        self.index = 0
        self.next_cursor = None
        footer = ttk.Frame(parent)
        footer.pack(side="bottom", fill="x", pady=(8, 0))
        self.caption = ttk.Label(footer)
        self.caption.pack(side="left")
        self.next = ttk.Button(footer, text="下一页", command=lambda: self.load(self.index + 1, self.next_cursor))
        self.next.pack(side="right", padx=(8, 0))
        self.previous = ttk.Button(footer, text="上一页", command=self.back)
        self.previous.pack(side="right")
        self.reset()

    def back(self):
        if self.index:
            self.load(self.index - 1, self.cursors[self.index - 1])

    def reset(self):
        self.cursors = [None]
        self.index = 0
        self.next_cursor = None
        self.caption.configure(text="尚未加载")
        self.previous.state(["disabled"])
        self.next.state(["disabled"])
        self.render([])

    def receive(self, index, cursor, result):
        self.cursors = self.cursors[:index] + [cursor]
        self.index = index
        self.next_cursor = result["page"]["next_cursor"]
        items = result["items"]
        self.render(items)
        self.caption.configure(text=f"第 {index + 1} 页 · {len(items)} 条" if items else "暂无记录")
        self.previous.state(["!disabled"] if index else ["disabled"])
        self.next.state(["!disabled"] if self.next_cursor else ["disabled"])


class AccountReview(ttk.Frame):
    def __init__(self, parent, app):
        super().__init__(parent, padding=16)
        self.app = app
        self.notebook = parent
        self.available = False
        self.detail = None
        self.applied_search = ("", None)
        self.applied_stage = None
        self.audit_filters = {}
        self.queue_targets = {}
        self.tabs = ttk.Notebook(self)
        self.tabs.pack(fill="both", expand=True)
        self.accounts = ttk.Frame(self.tabs, padding=12)
        self.queue = ttk.Frame(self.tabs, padding=12)
        self.activity = ttk.Frame(self.tabs, padding=12)
        self.tabs.add(self.accounts, text=" 用户列表 ")
        self.tabs.add(self.queue, text=" 待核验注销 ")
        self.tabs.add(self.activity, text=" 操作审计 ")

        toolbar = ttk.Frame(self.accounts)
        toolbar.pack(fill="x", pady=(0, 8))
        self.query = ttk.Entry(toolbar, width=31)
        ttk.Label(toolbar, text="用户 ID 或用户名").pack(side="left")
        self.query.pack(side="left", fill="x", expand=True, padx=8)
        self.query.bind("<Return>", lambda _: self.search())
        self.status = ttk.Combobox(toolbar, values=list(FILTERS), state="readonly", width=10)
        self.status.set("全部状态")
        self.status.pack(side="left", padx=(0, 8))
        self.status.bind("<<ComboboxSelected>>", lambda _: self.search())
        ttk.Button(toolbar, text="搜索", command=self.search).pack(side="left")

        actions = ttk.Frame(self.accounts)
        actions.pack(fill="x", pady=(0, 8))
        self.open_detail = ttk.Button(actions, text="查看详情", command=self.show_detail, state="disabled")
        self.open_detail.pack(side="left")
        self.copy_id = ttk.Button(actions, text="复制用户 ID", command=self.copy_selected, state="disabled")
        self.copy_id.pack(side="left", padx=8)
        self.users = table(self.accounts, (("id", "用户 ID", 300), ("name", "用户名", 198),
                          ("status", "账号状态", 102), ("created", "注册时间", 188)))
        self.users.bind("<<TreeviewSelect>>", lambda _: self.selection_changed())
        self.users.bind("<Double-1>", lambda _: self.show_detail())
        self.users.bind("<Return>", lambda _: self.show_detail())
        self.user_pages = PagedTable(self.accounts, self.load_accounts, self.show_accounts)

        self.build_queue()
        self.build_audit_filters()
        self.events = table(self.activity, (("time", "操作时间", 150), ("actor", "操作者 ID", 260),
                            ("action", "操作", 112), ("target", "目标", 312), ("result", "结果", 72)))
        self.audit_pages = PagedTable(self.activity, self.load_audit, self.show_audit)
        self.tabs.bind("<<NotebookTabChanged>>", self.tab_changed)
        self.bind("<Map>", self.tab_changed)

    def build_queue(self):
        toolbar = ttk.Frame(self.queue)
        toolbar.pack(fill="x", pady=(0, 8))
        self.queue_stage = ttk.Combobox(toolbar, values=list(QUEUE_FILTERS), state="readonly", width=16)
        self.queue_stage.set("全部未完成")
        self.queue_stage.pack(side="left")
        self.queue_stage.bind("<<ComboboxSelected>>", lambda _: self.search_queue())
        ttk.Button(toolbar, text="刷新队列", command=self.search_queue).pack(side="left", padx=8)
        self.queue_open = ttk.Button(toolbar, text="查看注销进度", command=self.open_queue_progress, state="disabled")
        self.queue_open.pack(side="right")
        self.requests = table(self.queue, (("receipt", "注销单 ID", 285),
                             ("local", "服务端", 90), ("backup", "备份", 96), ("providers", "第三方", 88),
                             ("due", "备份核验期限", 164), ("account", "用户 ID", 285), ("time", "受理时间", 168)))
        self.requests.tag_configure("overdue", foreground="#963C22")
        self.requests.bind("<<TreeviewSelect>>", lambda _: self.queue_open.state(
            ["!disabled"] if self.requests.selection() else ["disabled"]))
        self.requests.bind("<Double-1>", lambda _: self.open_queue_progress())
        self.requests.bind("<Return>", lambda _: self.open_queue_progress())
        self.queue_pages = PagedTable(self.queue, self.load_queue, self.show_queue)

    def build_audit_filters(self):
        form = ttk.Frame(self.activity)
        form.pack(fill="x", pady=(0, 8))
        self.audit_entries = {}
        for index, (key, label) in enumerate(AUDIT_FIELDS):
            field = ttk.Frame(form)
            field.grid(row=index // 3, column=index % 3, sticky="ew", padx=(0, 10), pady=(0, 4))
            ttk.Label(field, text=label).pack(anchor="w")
            entry = ttk.Entry(field, width=23)
            entry.pack(fill="x")
            entry.bind("<Return>", lambda _: self.search_audit())
            self.audit_entries[key] = entry
        result = ttk.Frame(form)
        result.grid(row=1, column=2, sticky="ew", padx=(0, 10), pady=(0, 4))
        ttk.Label(result, text="操作结果").pack(anchor="w")
        self.audit_result = ttk.Combobox(result, values=list(AUDIT_RESULTS), state="readonly", width=21)
        self.audit_result.set("全部结果")
        self.audit_result.pack(fill="x")
        for column in range(3):
            form.columnconfigure(column, weight=1)
        actions = ttk.Frame(self.activity)
        actions.pack(fill="x", pady=(0, 8))
        ttk.Button(actions, text="筛选审计", command=self.search_audit).pack(side="left")
        ttk.Button(actions, text="清除筛选", command=self.clear_audit).pack(side="left", padx=8)

    def set_available(self, available):
        if available == self.available:
            return
        self.available = available
        if available:
            self.notebook.add(self, text=" 账户运维 ")
        else:
            self.close_detail()
            self.user_pages.reset()
            self.queue_pages.reset()
            self.audit_pages.reset()
            self.query.delete(0, "end")
            self.status.set("全部状态")
            self.applied_search = ("", None)
            self.queue_stage.set("全部未完成")
            self.applied_stage = None
            self.reset_audit_fields()
            self.audit_filters = {}
            self.notebook.forget(self)

    def search(self):
        if self.app.busy or not self.available:
            return
        self.applied_search = (self.query.get().strip(), FILTERS[self.status.get()])
        self.user_pages.reset()
        self.load_accounts(0, None)

    def tab_changed(self, _event):
        selected = self.tabs.select()
        if not self.available:
            return
        if selected == str(self.activity) and not self.events.get_children():
            self.search_audit()
        elif selected == str(self.accounts) and not self.users.get_children():
            self.search()
        elif selected == str(self.queue) and not self.requests.get_children():
            self.search_queue()

    def run(self, label, operation, success):
        client = self.app.client
        if not self.available or self.app.busy or not client or not client.access_token:
            return
        def received(result):
            if self.available and self.app.client is client and client.access_token:
                success(result)
        self.app._run(label, lambda: operation(client), received)

    def load_accounts(self, index, cursor):
        search, status = self.applied_search
        self.run("读取用户列表", lambda client: client.review_accounts(search, status, cursor),
                 lambda result: self.user_pages.receive(index, cursor, result))

    def search_queue(self):
        if self.app.busy or not self.available:
            return
        self.applied_stage = QUEUE_FILTERS[self.queue_stage.get()]
        self.queue_pages.reset()
        self.load_queue(0, None)

    def load_queue(self, index, cursor):
        stage = self.applied_stage
        self.run("读取注销队列", lambda client: client.review_deletion_queue(stage, cursor),
                 lambda result: self.queue_pages.receive(index, cursor, result))

    def show_queue(self, items):
        self.requests.delete(*self.requests.get_children())
        self.queue_targets = {item["id"]: item["user_id"] for item in items}
        self.queue_open.state(["disabled"])
        for item in items:
            backup = "已逾期" if item["backup_overdue"] else ("待核验" if item["backup_pending"] else "已核验")
            self.requests.insert("", "end", iid=item["id"], tags=("overdue",) if item["backup_overdue"] else (),
                values=(item["id"], LOCAL_STATES[item["local_status"]], backup,
                        "待核验" if item["providers_pending"] else "无待核验",
                        local_time(item["backup_due_at"]), item["user_id"], local_time(item["requested_at"])))

    def open_queue_progress(self):
        if selected := self.requests.selection():
            user_id = self.queue_targets[selected[0]]
            self.run("读取注销进度", lambda client: client.review_account(user_id, deletion=True),
                     lambda result: self.show_queue_progress(user_id, result["deletion"]))

    def show_queue_progress(self, user_id, progress):
        window, container = self.open_window("注销进度")
        ttk.Label(container, text="用户 ID · " + user_id).pack(anchor="w", pady=(0, 8))
        outcome = ttk.Frame(container)
        outcome.pack(fill="both", expand=True)
        self.display_progress(window, outcome, progress)

    def reset_audit_fields(self):
        for entry in self.audit_entries.values():
            entry.delete(0, "end")
        self.audit_result.set("全部结果")

    def clear_audit(self):
        if not self.app.busy:
            self.reset_audit_fields()
            self.search_audit()

    def search_audit(self):
        if self.app.busy or not self.available:
            return
        inputs = {key: entry.get().strip() for key, entry in self.audit_entries.items()}
        try:
            filters = {key: str(UUID(inputs[key])) for key in ("actor_id", "user_id", "deletion_id") if inputs[key]}
        except ValueError:
            self.app._show_error(ClientError("请输入完整的操作者、用户或注销单 ID。"))
            return
        try:
            days = {key: date.fromisoformat(inputs[key]) for key in ("since", "until") if inputs[key]}
            if len(days) == 2 and days["since"] > days["until"]:
                raise ValueError()
            for key, day in days.items():
                boundary = day + timedelta(days=1) if key == "until" else day
                filters[key] = datetime.combine(boundary, time.min).astimezone().isoformat()
        except (ValueError, OverflowError, OSError):
            self.app._show_error(ClientError("请输入有效的起止日期，格式为 YYYY-MM-DD。"))
            return
        if result := AUDIT_RESULTS[self.audit_result.get()]:
            filters["result"] = result
        self.audit_filters = filters
        self.audit_pages.reset()
        self.load_audit(0, None)

    def open_audit_for(self, key, identifier):
        if self.app.busy or not self.available:
            return
        self.close_detail()
        self.reset_audit_fields()
        self.audit_entries[key].insert(0, identifier)
        self.tabs.select(self.activity)
        self.search_audit()

    def load_audit(self, index, cursor):
        filters = self.audit_filters
        self.run("读取操作审计", lambda client: client.review_audit(cursor, filters),
                 lambda result: self.audit_pages.receive(index, cursor, result))

    def show_accounts(self, items):
        self.users.delete(*self.users.get_children())
        for item in items:
            self.users.insert("", "end", iid=item["id"], values=(item["id"],
                item["username"] or ("已注销账户" if item["status"] == "DELETED" else "—"),
                ACCOUNT_STATES[item["status"]], local_time(item["created_at"])))
        self.selection_changed()

    def show_audit(self, items):
        self.events.delete(*self.events.get_children())
        for item in items:
            target = TARGETS.get(item["target_type"], item["target_type"])
            if item["target_id"]:
                target += " · " + item["target_id"]
            self.events.insert("", "end", values=(local_time(item["created_at"]), item["actor_id"] or "—",
                ACTIONS.get(item["action"], item["action"]), target, RESULTS.get(item["result"], item["result"])))

    def selection_changed(self):
        state = ["!disabled"] if self.users.selection() else ["disabled"]
        self.open_detail.state(state)
        self.copy_id.state(state)

    def copy_selected(self):
        if selected := self.users.selection():
            self.clipboard_clear()
            self.clipboard_append(selected[0])

    def show_detail(self):
        if selected := self.users.selection():
            self.run("读取用户详情", lambda client: client.review_account(selected[0]), self.display_detail)

    def close_detail(self):
        if self.detail is not None:
            self.detail.destroy()
            self.detail = None

    def open_window(self, title):
        self.close_detail()
        window = tk.Toplevel(self)
        self.detail = window
        window.title(title)
        window.geometry("800x610")
        window.minsize(620, 440)
        window.transient(self.app)
        window.protocol("WM_DELETE_WINDOW", self.close_detail)
        container = ttk.Frame(window, padding=16)
        container.pack(fill="both", expand=True)
        return window, container

    def display_detail(self, payload):
        account = payload["account"]
        window, container = self.open_window("账户详情")
        ttk.Button(container, text="查看此账号的审计",
                   command=lambda: self.open_audit_for("user_id", account["id"])).pack(side="bottom", anchor="w")
        title = account["username"] or ("已注销账户" if account["status"] == "DELETED" else "未设置用户名")
        ttk.Label(container, text=title, font=("Microsoft YaHei UI", 15, "bold")).pack(anchor="w")
        ttk.Label(container, text=f'{ACCOUNT_STATES[account["status"]]} · {account["id"]}').pack(anchor="w", pady=(3, 4))
        if account["created_at"]:
            ttk.Label(container, text="注册于 " + local_time(account["created_at"])).pack(anchor="w")
        tabs = ttk.Notebook(container)
        tabs.pack(fill="both", expand=True, pady=(12, 0))
        family = ttk.Frame(tabs, padding=12)
        deletion = ttk.Frame(tabs, padding=12)
        tabs.add(family, text=" 所属家庭 ")
        tabs.add(deletion, text=" 注销进度 ")
        memberships = payload["memberships"]
        if memberships:
            ttk.Label(family, text="家庭权限变更请使用「家庭成员」页。").pack(anchor="w", pady=(0, 8))
            tree = table(family, (("family", "家庭", 220), ("id", "家庭 ID", 280),
                                  ("role", "角色", 94), ("state", "成员状态", 108)), height=6)
            for row in memberships:
                tree.insert("", "end", values=(row["family_name"], row["family_id"], ROLE_NAMES.get(row["role"], row["role"]),
                            STATUS_NAMES.get(row["status"], row["status"])))
        else:
            ttk.Label(family, text="暂无可显示的家庭记录").pack(anchor="w")
        outcome = ttk.Frame(deletion)
        outcome.pack(fill="both", expand=True)
        def load_progress():
            self.run("读取注销进度", lambda client: client.review_account(account["id"], deletion=True),
                     lambda data: self.display_progress(window, outcome, data["deletion"]))
        ttk.Button(deletion, text="查询注销进度", command=load_progress).pack(side="bottom", anchor="w")

    def display_progress(self, window, container, progress):
        if self.detail is not window or not window.winfo_exists():
            return
        for child in container.winfo_children():
            child.destroy()
        if progress is None:
            ttk.Label(container, text="暂无注销申请记录").pack(anchor="w")
            return
        status = "已完成" if progress["status"] == "COMPLETED" else "处理中"
        ttk.Label(container, text=f'{status} · 注销单 {progress["id"]}').pack(anchor="w")
        ttk.Button(container, text="查看此注销单的审计",
                   command=lambda: self.open_audit_for("deletion_id", progress["id"])).pack(side="bottom", anchor="w")
        ttk.Label(container, text="受理时间 " + local_time(progress["requested_at"])).pack(anchor="w", pady=4)
        ttk.Label(container, text="服务端清理 · " + LOCAL_STATES[progress["local_status"]]).pack(anchor="w")
        backup = progress["backup"]
        label = BACKUP_STATES[backup["status"]]
        if backup["overdue"]:
            label += "（已逾期）"
        ttk.Label(container, text="备份 · " + label).pack(anchor="w", pady=4)
        ttk.Label(container, text="第三方副本").pack(anchor="w", pady=(4, 3))
        providers = progress["providers"]
        if not providers:
            ttk.Label(container, text="暂无第三方副本记录").pack(anchor="w")
            return
        tree = table(container, (("category", "类别", 175), ("state", "核验状态", 150),
                                 ("confirmed", "已核验 / 记录数", 168)), height=4)
        for copy in providers:
            confirmed, tracked = copy["confirmed"], copy["tracked"]
            tree.insert("", "end", values=(copy["category"], "已核验" if confirmed == tracked else "待核验",
                                         f"{confirmed} / {tracked}"))
