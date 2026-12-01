from tkinter import messagebox, ttk


ROLES = {"长辈": "ELDER", "子女": "CHILD", "照护人": "CAREGIVER", "紧急联系人": "EMERGENCY_CONTACT"}
ROLE_NAMES = {code: label for label, code in ROLES.items()}
STATUS_NAMES = {"ACTIVE": "已加入", "PENDING": "待本人确认", "REVOKED": "资格已撤销", "LEFT": "已退出"}


class MembersPanel(ttk.Frame):
    def __init__(self, parent, app):
        super().__init__(parent, padding=18)
        self.app = app
        self.rows = {}
        self.admin = False
        self.owner = None
        bar = ttk.Frame(self)
        bar.pack(fill="x", pady=(0, 10))
        self.title = ttk.Label(bar, text="请先选择家庭")
        self.title.pack(side="left")
        ttk.Button(bar, text="刷新成员", command=self.refresh).pack(side="right")
        self.table = ttk.Treeview(self, columns=("name", "role", "status"), show="headings", selectmode="browse")
        for key, title in zip(self.table["columns"], ("成员姓名", "家庭角色", "成员状态")):
            self.table.heading(key, text=title)
        scroll = ttk.Scrollbar(self, orient="vertical", command=self.table.yview)
        self.table.configure(yscrollcommand=scroll.set)
        actions = ttk.Frame(self)
        actions.pack(side="bottom", fill="x", pady=(10, 0))
        scroll.pack(side="right", fill="y")
        self.table.pack(fill="both", expand=True)
        self.role = ttk.Combobox(actions, values=list(ROLES), state="readonly", width=14)
        self.role.pack(side="left")
        self.save = ttk.Button(actions, text="保存角色", command=lambda: self.update_member(False))
        self.save.pack(side="left", padx=8)
        self.remove = ttk.Button(actions, text="撤销成员资格", command=lambda: self.update_member(True))
        self.remove.pack(side="right")
        self.table.bind("<<TreeviewSelect>>", lambda _: self.select())
        self.bind("<Map>", lambda _: self.refresh())
        self.reset()

    def reset(self):
        self.rows.clear()
        self.admin = False
        self.owner = None
        self.table.delete(*self.table.get_children())
        self.title.configure(text="请选择家庭后刷新成员")
        self.select()

    def refresh(self):
        app = self.app
        if app.busy:
            return
        self.reset()
        client, fid = app.client, app.selected_family_id
        family = next((item for item in app.families if item["id"] == fid), None)
        if not client or not client.user or not family:
            return
        self.title.configure(text=family["name"])
        def display(rows):
            if app.client is not client or app.selected_family_id != fid or not client.user:
                return
            own = client.user["id"]
            self.owner = family["created_by_user_id"]
            self.admin = self.owner == own or any(r["user_id"] == own and r["status"] == "ACTIVE"
                                                  and "MEMBER_ADMIN" in r["permission_codes"] for r in rows)
            for row in rows:
                self.rows[row["id"]] = row
                name = row.get("display_name") or "未显示姓名"
                if row["user_id"] == own:
                    name += "（本人）"
                self.table.insert("", "end", iid=row["id"], values=(name, ROLE_NAMES.get(row["role"], row["role"]),
                                  STATUS_NAMES.get(row["status"], row["status"])))
            self.title.configure(text=f"{family['name']} · {len(rows)} 位可见成员")
        app._run("读取家庭成员", lambda: client.list_members(fid), display)

    def select(self):
        selected = self.table.selection()
        member = self.rows.get(selected[0]) if selected else None
        client = self.app.client
        editable = bool(self.admin and client and client.user and member and
                        member["user_id"] not in (client.user["id"], self.owner))
        active = editable and member["status"] == "ACTIVE"
        self.role.configure(state="readonly" if active else "disabled")
        self.role.set(ROLE_NAMES.get(member["role"], "") if member else "")
        self.save.configure(state="normal" if active else "disabled")
        self.remove.configure(state="normal" if editable and member["status"] in ("ACTIVE", "PENDING") else "disabled")

    def update_member(self, revoke):
        app = self.app
        button = self.remove if revoke else self.save
        selected = self.table.selection()
        if app.busy or not selected or button.instate(["disabled"]):
            return
        member = self.rows[selected[0]]
        client, fid = app.client, app.selected_family_id
        name = member.get("display_name") or "这位成员"
        if revoke:
            changes = {"status": "REVOKED"}
            prompt = f"撤销{name}在当前家庭的访问资格？"
        else:
            role = self.role.get()
            if ROLES[role] == member["role"]:
                return
            changes = {"role": ROLES[role]}
            prompt = f"将{name}的家庭角色改为「{role}」？"
        if messagebox.askyesno("确认家庭成员变更", prompt, parent=self):
            self.reset()
            app._run("更新家庭成员", lambda: client.update_member(fid, member, changes), lambda _: self.refresh())
