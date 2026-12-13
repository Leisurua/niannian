package org.example.niannian.feature.family

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.example.niannian.feature.conversation.*
import org.example.niannian.feature.memory.MemoryPage
import org.example.niannian.feature.memory.MemoryEditor
import org.example.niannian.feature.notification.NotificationPanel
import org.example.niannian.feature.reminder.QuickAddReminderCard
import org.example.niannian.feature.reminder.ReminderManagementPage
import org.example.niannian.feature.reminder.ReminderCreationSheet
import org.example.niannian.ui.*

private val familyTabs = listOf("首页", "对话", "日程", "我的")
private val familyIcons = listOf(NianNianIcons.Home, NianNianIcons.MessageCircle, NianNianIcons.Bell, NianNianIcons.User)

internal data class FamilyReminderRow(val id: String, val time: String, val title: String, val detail: String, val done: Boolean)

@Composable
internal fun FamilyDesignHome(state: CompanionState, model: CompanionModel, models: HomeModels,
    version: String, scale: Float, setScale: (Float) -> Unit, accountData: () -> Unit) {
    val palette = LocalSlatePalette.current
    val family = homeFamily(state)
    val online = !state.offline && state.error.isBlank()
    val linked = online && family.isNotBlank()
    val authorization = state.permissions.toString() + state.members.toString()
    val subjects = homeSubjects(state, false)
    var selected by rememberSaveable(family, state.userId) { mutableStateOf("") }
    val subject = subjects.find { it.first == selected } ?: subjects.firstOrNull()
    val owner = subject?.first.orEmpty()
    val canWrite = state.canChange(linked)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var segment by rememberSaveable(family, owner) { mutableIntStateOf(1) }
    var sheet by remember(family, state.userId, owner, linked) { mutableStateOf("") }
    var feature by remember(family, state.userId, owner, linked) { mutableStateOf<HomeFeature?>(null) }
    val tools by models.tools.state.collectAsState()
    val reminderState by models.reminders.state.collectAsState()
    val notices = models.notifications?.state?.collectAsState()?.value
    val unread = notices?.takeIf { linked && it.family == family && it.owner == owner && it.user == state.userId }
        ?.items?.count { it.id.isNotBlank() && it.status in setOf("SENT", "DELIVERED") } ?: 0
    val messagesState = models.messages?.state?.collectAsState()?.value ?: org.example.niannian.feature.message.MessageState()
    val unreadMessages = homeUnreadMessageCount(state, messagesState)
    BindHomeModels(state, model, models, owner, feature)
    val preferences = tools.takeIf { linked && owner.isNotBlank() && it.family == family && it.owner == owner }
    LaunchedEffect(preferences?.family, preferences?.owner) {
        if (preferences != null) models.tools.refreshPreferences()
    }
    androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }
    var report by rememberSaveable(family, owner) { mutableStateOf(false) }
    val elderName = subject?.second?.ifBlank { "长辈" } ?: "长辈"
    val summaryAllowed = state.permissions.any {
        it.scope == "CONVERSATION_SUMMARY" && it.subject == owner && homeConsentGranted(it)
    }
    LaunchedEffect(summaryAllowed) {
        if (!summaryAllowed && sheet in setOf("reason", "summary")) {
            models.tools.dismissSummary()
            sheet = ""
        }
    }
    val push: SlateHomePush? = when {
        sheet == "reason" && summaryAllowed -> { behind ->
            SlatePushPage("请选择本次查阅理由", "", { sheet = "" }, behind) {
                Caption("为尊重长辈隐私，仅展示简要主题，不展示聊天原文。")
                listOf("FAMILY_CHECK_IN" to "关心近况", "FOLLOW_UP" to "跟进交流").forEach { (reason, label) ->
                    NianNianSageButton(label, enabled = canWrite && preferences?.busy == false) {
                        models.tools.summary(reason)
                        sheet = "summary"
                    }
                }
            }
        }
        sheet == "summary" && preferences != null && summaryAllowed -> { behind ->
            SlatePushPage("最新交流摘要", "", {
                models.tools.dismissSummary()
                sheet = ""
            }, behind) {
                if (preferences.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (preferences.summary.isNotBlank()) Text(preferences.summary)
                if (preferences.message.isNotBlank()) Caption(preferences.message)
            }
        }
        sheet == "proactive" -> { behind ->
            SlatePushPage("主动陪伴时段", "选个适合问候的时间", { sheet = "" }, behind) {
                if (preferences != null) ProactiveSettings(models.tools, preferences, elder = false, enabled = canWrite)
                else Caption("长辈加入家庭后可提议陪伴时间。")
            }
        }
        sheet == "contacts" -> { behind ->
            SlatePushPage("紧急联系人", "", { sheet = "" }, behind) { ContactSettingsPanel(model, family, state.pendingWrite) }
        }
        sheet == "background" -> { behind ->
            SlatePushPage("本机通知设置", "", { sheet = "" }, behind) { models.notificationSettings() }
        }
        sheet == "recall" -> { behind ->
            org.example.niannian.feature.game.RecallPanel(models.memories, family, false, 1f,
                behind = behind, close = { sheet = "" })
        }
        sheet == "appearance" -> { behind ->
            SlatePushPage("家人声音与陪伴形象", "挑个熟悉的声音", { sheet = "" }, behind) {
                Caption("长辈可在「我的」里选择形象，也能随时收回授权。")
                SettingsRow("家人音色库", "录音、试听和管理已同意使用的声音",
                    onClick = { sheet = ""; feature = HomeFeature.VOICES })
                SettingsDivider()
                SettingsRow("温暖回忆引导", "挑个话题，和长辈聊聊从前", onClick = { sheet = "recall" })
                SettingsDivider()
                SettingsRow("家庭记忆照片", "查看家人愿意分享的照片", enabled = owner.isNotBlank(),
                    onClick = { sheet = ""; segment = 0; tab = 1 })
            }
        }
        linked && feature != null -> { behind ->
            feature?.let { HomeFeaturePage(it, state, models, listOfNotNull(subject), false, behind) { feature = null } }
        }
        else -> null
    }
    var homeExpanded by rememberSaveable { mutableStateOf(false) }
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    SlateHomeContainer(
        state, familyTabs, familyIcons, tab, mapOf(1 to unreadMessages),
        { if (it == 1) segment = 1; tab = it; homeExpanded = false },
        hideDock = (tab == 0 && homeExpanded) || imeOpen,
        push = push,
    ) { countdown, today, openCountdown ->
        if (tab == 0) {
            key(family, state.userId, owner) {
                SlateHomeHeroSheet(state, models, owner, elderName, countdown, today,
                    actions = listOf(
                        SlateHomeAction("关注事件", if (unread > 0) "$unread 条待查看" else "看看家人的消息",
                            NianNianIcons.Bell, linked && owner.isNotBlank()) { feature = HomeFeature.NOTIFICATIONS },
                        SlateHomeAction("关怀周报", "看看这一周", NianNianIcons.Chart, linked && owner.isNotBlank()) {
                            feature = HomeFeature.REPORTS
                        },
                        SlateHomeAction("家人音色", "录制与管理声音", NianNianIcons.Volume, linked) { feature = HomeFeature.VOICES },
                        SlateHomeAction("回忆引导", "挑个老照片话题", NianNianIcons.HeartOutline, linked) { sheet = "recall" },
                        SlateHomeAction("家庭成员", "看看家里都有谁", NianNianIcons.User, online) { sheet = "members" },
                    ),
                    primary = { feature = HomeFeature.MESSAGES }, openAppearance = { feature = HomeFeature.VOICES },
                    openCountdown = openCountdown, openMessages = { feature = HomeFeature.MESSAGES },
                    openPhotos = { segment = 0; tab = 1 },
                    addReminder = ({ sheet = "new-reminder" }).takeIf { canWrite && owner.isNotBlank() },
                    onExpandedChange = { homeExpanded = it },
                ) {
                    AccountMessages(state, model)
                    if (!online) SlateHomePill("重新连接", enabled = !state.busy && !state.pendingWrite, onClick = model::reload)
                    else if (!linked) FamilyMembership(state, model, true)
                    else if (owner.isBlank()) Caption("长辈加入家庭后，就能在这里看到愿意分享的内容。")
                    else {
                        if (subjects.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            subjects.forEach { (id, name) ->
                                SlateHomePill(name.ifBlank { "长辈" }, enabled = id != owner) { selected = id }
                            }
                        }
                        if (summaryAllowed) SlateHomePill("看今天的交流小结",
                            enabled = canWrite && preferences?.busy == false) { sheet = "reason" }
                    }
                }
            }
        } else key(family, state.userId, owner) {
            var showQuickAddReminder by remember(family, owner) { mutableStateOf(false) }
            var weeklyHeader by remember(family, owner) { mutableStateOf<WeeklyHeaderSummary?>(null) }
            val todayRows = remember(state, reminderState, owner) { homeFamilyReminderRows(state, reminderState, owner) }
            val doneCount = todayRows.count { it.done }
            val doneRuleIds = remember(todayRows) { todayRows.filter { it.done }.map { it.id }.toSet() }

            Crossfade(tab, Modifier.fillMaxSize(), animationSpec = tween(180), label = "Family navigation") { page ->
                SlateHeaderScaffold(
                    header = {
                        when (page) {
                            1 -> {
                                // Tab 2: 对话 (ChatAndMessagesTab.tsx)
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            "家庭加密留言 · 自动已读回执",
                                            color = Color.White.copy(alpha = 0.55f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                if (linked && owner.isNotBlank()) elderName else "家庭对话",
                                                Modifier.weight(1f),
                                                color = Color.White,
                                                fontSize = 24.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                val chatOnline = linked && messagesState.error.isBlank()
                                                Row(
                                                    Modifier
                                                        .clip(CircleShape)
                                                        .background(if (chatOnline) Color(0x3310B981) else Color.White.copy(alpha = 0.12f))
                                                        .border(1.dp, if (chatOnline) Color(0x4534D399) else Color.White.copy(alpha = 0.18f), CircleShape)
                                                        .padding(horizontal = 11.dp, vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    PresenceDot(if (chatOnline) Color(0xFF34D399) else Color.White.copy(alpha = 0.5f), active = chatOnline, size = 7.dp)
                                                    Text(
                                                        if (chatOnline) "设备在线" else if (!online) "未连网" else "待连接",
                                                        color = if (chatOnline) Color(0xFF6EE7B7) else Color.White.copy(alpha = 0.78f),
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                                if (segment == 0 && linked && canWrite && owner.isNotBlank()) {
                                                    SlateHeaderIconButton(NianNianIcons.Plus, "记一件事", size = 36.dp) { sheet = "new-memory" }
                                                }
                                            }
                                        }
                                    }
                                    if (linked) {
                                        SlateHeaderSegmentedControl(
                                            options = listOf(1 to "家人留言", 0 to "家庭记忆", 2 to "通知"),
                                            selected = segment,
                                            badges = mapOf(1 to unreadMessages, 2 to unread),
                                        ) { segment = it }
                                    }
                                }
                            }
                            2 -> {
                                // Tab 3: 日程 (ScheduleReportTab.tsx)
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                if (!report) "今日生活节奏"
                                                else weeklyHeader?.let { "${it.weekLabel}获准关怀周报 · ${it.rangeText}" } ?: "获准关怀周报",
                                                color = Color.White.copy(alpha = 0.55f),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            RollingMetric(
                                                text = if (!report) "$doneCount / ${todayRows.size} 已完成"
                                                else weeklyHeader?.metricText ?: "获准关怀周报",
                                                size = 26.sp,
                                                color = Color.White,
                                            )
                                        }
                                        if (linked && canWrite && owner.isNotBlank()) {
                                            SlateHeaderIconButton(
                                                icon = if (showQuickAddReminder && !report) NianNianIcons.Close else NianNianIcons.Plus,
                                                contentDescription = "新增提醒",
                                            ) {
                                                report = false
                                                showQuickAddReminder = !showQuickAddReminder
                                            }
                                        }
                                    }
                                    if (linked) {
                                        SlateHeaderSegmentedControl(
                                            options = listOf(false to "今日提醒", true to "独立周报"),
                                            selected = report,
                                        ) { report = it }
                                    }
                                }
                            }
                            else -> {
                                // Tab 4: 我的 (ProfileSettingsTab.tsx)
                                ProfileDarkHeader(
                                    state = state,
                                    model = model,
                                    elder = false,
                                    linked = linked,
                                    elderName = elderName,
                                    onOpenJoinFamily = { sheet = "family-membership" },
                                )
                            }
                        }
                    },
                    content = {
                        if (page == 1 && linked && segment == 1) {
                            if (page == tab) Letters(state, models, false, bottomDockPadding = 104.dp, recipientHint = "给${elderName}写一句留言…")
                        } else {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .navigationBarsPadding()
                                    .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = SlateDockClearance),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (!online) {
                                    NianNianEmptyState("当前网络已断开", "为保护长辈隐私，连接恢复后再显示提醒、记忆、留言和摘要。", orb = true)
                                    if (!state.pendingWrite) NianNianSageButton("重新连接", enabled = !state.busy, onClick = model::reload)
                                    AccountMessages(state, model)
                                    if (page == 3) FamilyAccountActions(state, model, version, accountData)
                                } else if (!linked) {
                                    NianNianEmptyState("还没有连接家庭", "可以创建家庭，也可以输入家人发来的邀请码。", orb = true)
                                    FamilyMembership(state, model, true)
                                    AccountMessages(state, model)
                                    if (page == 3) FamilyAccountActions(state, model, version, accountData)
                                } else {
                                    if (subjects.size > 1 && page != 3) {
                                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            subjects.forEach { (id, name) ->
                                                val active = id == owner
                                                SlateHomePill(
                                                    name.ifBlank { "长辈" },
                                                    background = if (active) palette.buttonBg else palette.subSurface,
                                                    ink = if (active) palette.buttonText else palette.inkSoft,
                                                ) { if (!active) selected = id }
                                            }
                                        }
                                    }
                                    when (page) {
                                        2 -> {
                                            if (report) {
                                                WeeklyReportPanel(
                                                    models.tools, family, listOfNotNull(subject), false,
                                                    state.pendingWrite, authorization,
                                                    onSummaryChanged = { weeklyHeader = it },
                                                )
                                            } else {
                                                AnimatedVisibility(showQuickAddReminder && canWrite && owner.isNotBlank()) {
                                                    QuickAddReminderCard(
                                                        models.reminders, family, state.userId, owner, canWrite,
                                                        onOpenFullEditor = { sheet = "new-reminder" },
                                                        onClose = { showQuickAddReminder = false },
                                                    )
                                                }
                                                ReminderManagementPage(
                                                    models.reminders, family, state.userId, owner, canWrite,
                                                    showCreateButton = false,
                                                    doneRuleIds = doneRuleIds,
                                                )
                                            }
                                        }
                                        1 -> {
                                            when (segment) {
                                                0 -> MemoryPage(models.memories, family, state.userId, owner, owner.isNotBlank(), offline = false,
                                                    allowWrites = !state.pendingWrite, showCreateButton = false)
                                                2 -> if (owner.isNotBlank() && models.notifications != null) {
                                                    NotificationPanel(models.notifications, family, state.userId, listOfNotNull(subject),
                                                        unavailable = state.pendingWrite, authorizationKey = authorization, manageLifecycle = false)
                                                } else NianNianEmptyState("暂无通知", "长辈加入后可接收关注通知并设置免打扰。")
                                            }
                                        }
                                        else -> {
                                            AccountMessages(state, model, showNotice = state.invite.isBlank())
                                            // Font scale control (ProfileSettingsTab.tsx lines 106-145)
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(NianNianIcons.Type, null, Modifier.size(14.dp), tint = palette.inkMute)
                                                    Text("显示字号（实时生效）", color = palette.inkMute, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                                SlateSegmentedControl(fontSizes, scale, onSelect = setScale)
                                            }

                                            FamilyMembers(state, model, showInviteButton = false)

                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text("陪伴与守护", color = palette.inkMute, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                Column(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(22.dp))
                                                        .background(palette.subSurface)
                                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                                ) {
                                                    SettingsRow("主动陪伴时段", preferences?.takeIf { it.loaded }?.let { "${it.start}–${it.end} · 每日 ${it.cap} 次" }
                                                        ?: "提议问候时间与每日次数", icon = NianNianIcons.Sun, iconBackground = Color.White,
                                                        iconTint = palette.inkSoft, onClick = { sheet = "proactive" }) {
                                                        preferences?.takeIf { it.loaded }?.let { StatusTag(if (it.confirmed) "已确认" else "待确认") }
                                                            ?: Icon(NianNianIcons.ChevronRight, null, Modifier.size(18.dp), tint = palette.inkMute)
                                                    }
                                                    SettingsDivider()
                                                    SettingsRow("家人声音与陪伴形象", "管理声线、了解长辈形象授权", icon = NianNianIcons.HeartOutline,
                                                        iconBackground = Color.White, iconTint = palette.inkSoft, onClick = { sheet = "appearance" })
                                                    SettingsDivider()
                                                    SettingsRow("紧急联系人", "登记联系方式及接收权限", icon = NianNianIcons.Phone,
                                                        iconBackground = Color.White, iconTint = palette.inkSoft, onClick = { sheet = "contacts" })
                                                    SettingsDivider()
                                                    SettingsRow("本机通知设置", "查看本机通知与系统权限", icon = NianNianIcons.Bell,
                                                        iconBackground = Color.White, iconTint = palette.inkSoft, onClick = { sheet = "background" })
                                                    SettingsDivider()
                                                    SettingsRow("数据与注销", "导出本人数据，或查看删除进度", icon = NianNianIcons.ShieldCheck,
                                                        iconBackground = Color.White, iconTint = palette.inkSoft, onClick = accountData)
                                                }
                                            }

                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text("长辈愿意分享的内容", color = palette.inkMute, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                Column(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(22.dp))
                                                        .background(palette.subSurface)
                                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                                ) {
                                                    if (owner.isBlank()) Caption("长辈加入后可查看其共享授权。")
                                                    else consentLabels.entries.forEachIndexed { index, (scope, label) ->
                                                        if (index > 0) SettingsDivider()
                                                        val grant = state.permissions.find { it.subject == owner && it.scope == scope }
                                                        SettingsRow(label, "由长辈本人决定", icon = NianNianIcons.ShieldCheck,
                                                            iconBackground = Color.White, iconTint = palette.positive) {
                                                            val active = grant?.let(::homeConsentGranted) == true
                                                            StatusTag(permissionLabel(grant), if (active) palette.positiveBg else Color.White,
                                                                if (active) palette.positive else palette.inkMute)
                                                        }
                                                    }
                                                }
                                            }

                                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                if (online) {
                                                    ProfileOutlinedActionButton("切换或创建家庭", NianNianIcons.RotateCcw) {
                                                        sheet = "family-membership"
                                                    }
                                                }
                                                AccountExit(state, model, version)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
    when (sheet) {
        "members" -> if (online) NianNianBottomSheet("家庭成员", { sheet = "" }) {
            FamilyMembership(state, model, true, showHeading = false)
            FamilyMembers(state, model)
        }
        "family-membership" -> if (online) NianNianBottomSheet("家庭管理与切换", { sheet = "" }) {
            FamilyMembership(state, model, true, showHeading = false)
        }
        "new-reminder" -> ReminderCreationSheet(models.reminders, family, state.userId, owner, canWrite) { sheet = "" }
        "new-memory" -> MemoryEditor(models.memories, family, state.userId, owner, canWrite) { sheet = "" }
    }
}

@Composable
private fun FamilyAccountActions(state: CompanionState, model: CompanionModel, version: String, accountData: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ProfileOutlinedActionButton("数据与注销", NianNianIcons.ShieldCheck, onClick = accountData)
        AccountExit(state, model, version)
    }
}

@Composable
internal fun ProactiveSettings(model: ConversationToolsModel, state: ConversationToolsState, elder: Boolean, enabled: Boolean) {
    val editable = enabled && !state.busy
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.message.isNotBlank() && state.summary.isBlank()) Caption(state.message)
    if (!state.loaded) {
        TextButton(enabled = editable, onClick = model::refresh) { Text("读取当前设置") }
        return
    }
    Caption("仅在已连接的聊天页面显示邀请，由长辈选择是否回应。")
    Caption("时区 · ${state.timezone} · " + if (state.confirmed) "长辈已确认" else "等待长辈确认")
    if (elder) {
        Text("${state.start}–${state.end} · 每天最多 ${state.cap} 次")
        if (state.quietStart.isNotBlank()) Caption("免打扰 · ${state.quietStart}–${state.quietEnd}")
        NianNianPrimaryButton("确认家人提议", enabled = editable && !state.confirmed && state.cap > 0, onClick = model::confirm)
    } else {
        var zone by remember(state.version) { mutableStateOf(state.timezone) }
        var start by remember(state.version) { mutableStateOf(state.start) }
        var end by remember(state.version) { mutableStateOf(state.end) }
        var quietStart by remember(state.version) { mutableStateOf(state.quietStart.ifBlank { "22:00" }) }
        var quietEnd by remember(state.version) { mutableStateOf(state.quietEnd.ifBlank { "08:00" }) }
        var quiet by remember(state.version) { mutableStateOf(state.quietStart.isNotBlank()) }
        var cap by remember(state.version) { mutableIntStateOf(state.cap) }
        TimeChoice("开始", start) { start = it }
        TimeChoice("结束", end) { end = it }
        Field(zone, { zone = it.take(80) }, "时区")
        NianNianSwitchRow("夜间免打扰", quiet) { quiet = it }
        if (quiet) {
            TimeChoice("免打扰开始", quietStart) { quietStart = it }
            TimeChoice("免打扰结束", quietEnd) { quietEnd = it }
        }
        Text("每日邀请次数")
        Choices(listOf(0 to "关闭", 1 to "1 次", 2 to "2 次", 3 to "3 次"), cap) { cap = it }
        NianNianSageButton("提交提议", enabled = editable && zone.isNotBlank()) {
            model.propose(zone, start, end, quietStart.takeIf { quiet }.orEmpty(), quietEnd.takeIf { quiet }.orEmpty(), cap.toString())
        }
    }
}

@Composable
internal fun Letters(
    state: CompanionState,
    models: HomeModels,
    elder: Boolean,
    bottomDockPadding: androidx.compose.ui.unit.Dp = 12.dp,
    recipientHint: String = "",
) {
    models.messages?.let {
        org.example.niannian.feature.message.MessagePanel(
            model = it,
            family = homeFamily(state),
            user = state.userId,
            elder = elder,
            unavailable = state.pendingWrite,
            manageLifecycle = false,
            selfName = state.userName,
            memberNames = state.members.associate { member -> member.userId to member.name },
            showConnectionPulse = false,
            bottomDockPadding = bottomDockPadding,
            recipientHint = recipientHint,
        )
    } ?: Caption("暂时无法查看留言，请稍后再试。")
}

