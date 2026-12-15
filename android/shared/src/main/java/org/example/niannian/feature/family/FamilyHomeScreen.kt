package org.example.niannian.feature.family

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import org.example.niannian.feature.conversation.*
import org.example.niannian.feature.memory.MemoryPage
import org.example.niannian.feature.memory.MemoryEditor
import org.example.niannian.feature.notification.NotificationPanel
import org.example.niannian.feature.reminder.ReminderManagementPage
import org.example.niannian.feature.reminder.ReminderCreationSheet
import org.example.niannian.ui.*
import java.time.LocalTime

private val familyTabs = listOf("守护", "提醒", "记忆消息", "家庭")
private val familyIcons = listOf(NianNianIcons.Home, NianNianIcons.Bell, NianNianIcons.HeartOutline, NianNianIcons.User)

internal data class FamilyReminderRow(val id: String, val time: String, val title: String, val detail: String, val done: Boolean)

@Composable
internal fun FamilyDesignHome(state: CompanionState, model: CompanionModel, models: HomeModels,
    version: String, accountData: () -> Unit) {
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
    var segment by rememberSaveable(family, owner) { mutableIntStateOf(0) }
    var sheet by remember(family, state.userId, owner, linked) { mutableStateOf("") }
    var feature by remember(family, state.userId, owner, linked) { mutableStateOf<HomeFeature?>(null) }
    val reminders by models.reminders.state.collectAsState()
    val memory by models.memories.state.collectAsState()
    val tools by models.tools.state.collectAsState()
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
    val names = listOf("守护", "提醒", "记忆与消息", "家庭与定制")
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
    if (feature == HomeFeature.MESSAGES) {
        HomeFeatureSheet(HomeFeature.MESSAGES, state, models, listOfNotNull(subject), false) { feature = null }
        return
    }
    Scaffold(containerColor = Paper, bottomBar = {
        HomeNavigation(familyTabs, familyIcons, tab, mapOf(2 to (unread + unreadMessages))) { next ->
            tab = next
        }
    }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
            key(tab, family, state.userId, owner) {
                HomePage(Modifier.fillMaxSize()) {
                    if (!online) {
                        PageTitle(names[tab])
                        NianNianEmptyState("当前网络已断开", "为保护长辈隐私，连接恢复后再显示提醒、记忆、留言和摘要。", orb = true)
                        if (!state.pendingWrite) NianNianSageButton("重新连接", enabled = !state.busy, onClick = model::reload)
                        AccountMessages(state, model)
                        if (tab == 3) FamilyAccountActions(state, model, version, accountData)
                    } else if (!linked) {
                        PageTitle(names[tab])
                        NianNianEmptyState("还没有连接家庭", "可以创建家庭，也可以输入家人发来的邀请码。", orb = true)
                        FamilyMembership(state, model, true)
                        AccountMessages(state, model)
                        if (tab == 3) FamilyAccountActions(state, model, version, accountData)
                    } else {
                        if (tab == 0) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(Modifier.size(30.dp), CircleShape, color = Sage700, contentColor = Color.White) {
                                Box(contentAlignment = Alignment.Center) { Text("念", style = MaterialTheme.typography.titleLarge) }
                            }
                            Text("念念", style = MaterialTheme.typography.titleLarge)
                            StatusTag("家人")
                            Spacer(Modifier.weight(1f))
                            state.selected?.name?.let { StatusTag(it) }
                        }
                        if (subjects.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            subjects.forEach { (id, name) ->
                                val active = id == owner
                                SoftButton(name.ifBlank { "长辈" }, color = if (active) Sage100 else PaperCard,
                                    ink = if (active) Sage700 else InkSoft, outline = if (active) Sage500 else LineColor) {
                                    if (!active) selected = id
                                }
                            }
                        }
                        when (tab) {
                            0 -> {
                                PageTitle(timeGreeting(LocalTime.now().hour) +
                                    state.userName.takeIf { it.isNotBlank() }?.let { "，$it" }.orEmpty(),
                                    "以下是长辈已授权同步的今日守护信息。")
                                AccountMessages(state, model)
                                if (owner.isBlank()) {
                                    NianNianEmptyState("等待长辈加入", "在「家庭」生成邀请码，或核对查看长辈的权限。", orb = true)
                                } else {
                                    val rows = homeFamilyReminderRows(state, reminders, owner)
                                    val pending = homeMemoryItems(state, memory).count { it.subject == owner && it.status == "PENDING" }
                                    val next = homeNextFamilyReminder(state, reminders, owner)
                                    NianNianHeroCard {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                StatusTag("● 今日守护", Sage700, Color.White)
                                                Text(elderName, style = MaterialTheme.typography.headlineSmall)
                                                Caption(if (reminders.offline) "提醒暂时无法同步" else "查看已授权的提醒与家庭记忆")
                                            }
                                            CompanionAvatar(72.dp)
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            CareMetric("今日提醒", if (reminders.offline) "—" else "${rows.count { it.done }} / ${rows.size}",
                                                "以反馈为准", Modifier.weight(1f))
                                            CareMetric("下次提醒", next?.substringBefore("  ")?.substringAfterLast(' ') ?: "—",
                                                next?.substringAfter("  ").orEmpty().ifBlank { "暂无记录" }, Modifier.weight(1f))
                                            CareMetric("待确认记忆", "$pending 条", "待家人确认", Modifier.weight(1f))
                                        }
                                        Surface(shape = RoundedCornerShape(18.dp), color = PaperCard.copy(alpha = .94f)) {
                                            Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    verticalAlignment = Alignment.CenterVertically) {
                                                    Text("✦ 今日交流小结", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Persimmon700)
                                                    StatusTag(if (summaryAllowed) "已授权" else "未授权")
                                                }
                                                if (summaryAllowed) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text("仅展示简要主题，不展示聊天原文", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = InkSoft)
                                                    SoftButton("查看小结", enabled = canWrite && preferences?.busy == false,
                                                        color = Persimmon50, ink = Persimmon700, outline = Persimmon300) { sheet = "reason" }
                                                } else Caption("长辈暂未开启交流小结共享。")
                                            }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        CareAction(if (subjects.size == 1) "给长辈留言" else "给家中长辈留言",
                                            "真人留言 · 带已读回执", NianNianIcons.Mail, true, Modifier.weight(1f),
                                            hasUnreadDot = unreadMessages > 0) {
                                            feature = HomeFeature.MESSAGES
                                        }
                                        CareAction("本周陪伴周报", "陪伴小结与关心建议", NianNianIcons.Chart, false, Modifier.weight(1f)) {
                                            feature = HomeFeature.REPORTS
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        CareAction("添加生活提醒", "同步到${elderName}的提醒", NianNianIcons.Bell, false, Modifier.weight(1f)) {
                                            sheet = "new-reminder"
                                        }
                                        CareAction("录入家庭记忆", "记录往事与私有照片", NianNianIcons.Camera, true, Modifier.weight(1f)) {
                                            sheet = "new-memory"
                                        }
                                    }
                                }
                            }
                            1 -> {
                                PageTitle("${elderName}的提醒", "点开单条提醒可查看反馈记录。")
                                ReminderManagementPage(models.reminders, family, state.userId, owner, canWrite)
                            }
                            2 -> {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1f)) { PageTitle("记忆与消息") }
                                    when (segment) {
                                        0 -> SoftButton("＋ 录入", enabled = canWrite && owner.isNotBlank(),
                                            color = Sage700, ink = Color.White) { sheet = "new-memory" }
                                        1 -> SoftButton("打开聊天", enabled = canWrite && models.messages != null,
                                            color = Sage700, ink = Color.White) { feature = HomeFeature.MESSAGES }
                                    }
                                }
                                Choices(listOf(0 to "家庭记忆", 1 to "家庭留言", 2 to "通知"), segment,
                                    mapOf(1 to unreadMessages, 2 to unread)) { segment = it }
                                when (segment) {
                                    0 -> MemoryPage(models.memories, family, state.userId, owner, owner.isNotBlank(), offline = false,
                                        allowWrites = !state.pendingWrite, showCreateButton = false)
                                    1 -> NianNianCard(onClick = { feature = HomeFeature.MESSAGES }) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Box {
                                                Surface(Modifier.size(44.dp), RoundedCornerShape(14.dp),
                                                    color = Sage50, contentColor = Sage700) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(NianNianIcons.Mail, null, Modifier.size(22.dp))
                                                    }
                                                }
                                                UnreadRedDot(
                                                    visible = unreadMessages > 0,
                                                    modifier = Modifier.align(Alignment.TopEnd)
                                                )
                                            }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text("家人留言聊天", style = MaterialTheme.typography.titleMedium)
                                                Caption(if (unreadMessages > 0) "有 $unreadMessages 条未读消息，点击进入查看"
                                                    else "进入聊天框查看与发送真人留言")
                                            }
                                            Text("›", color = InkMute)
                                        }
                                    }
                                    2 -> if (owner.isNotBlank() && models.notifications != null) {
                                        NotificationPanel(models.notifications, family, state.userId, listOfNotNull(subject),
                                            unavailable = state.pendingWrite, authorizationKey = authorization, manageLifecycle = false)
                                    } else NianNianEmptyState("暂无通知", "长辈加入后可接收关注通知并设置免打扰。")
                                }
                            }
                            else -> {
                                PageTitle("家庭与定制")
                                AccountMessages(state, model)
                                Caption("陪伴定制与守护设置")
                                NianNianCard(spacing = 0.dp) {
                                    SettingsRow("主动陪伴时段", preferences?.takeIf { it.loaded }?.let { "${it.start}–${it.end} · 每日上限 ${it.cap} 次" }
                                        ?: "提议问候时间与每日次数", onClick = { sheet = "proactive" }) {
                                        preferences?.takeIf { it.loaded }?.let { StatusTag(if (it.confirmed) "已确认" else "待确认") }
                                            ?: Text("›", color = InkMute)
                                    }
                                    SettingsDivider()
                                    SettingsRow("家人声音与陪伴形象", "管理声线、了解长辈形象授权", onClick = { sheet = "appearance" })
                                    SettingsDivider()
                                    SettingsRow("紧急联系人", "登记联系方式及接收权限", onClick = { sheet = "contacts" })
                                    SettingsDivider()
                                    SettingsRow("后台通知设置", "查看本机通知与系统权限", onClick = { sheet = "background" })
                                }
                                FamilyMembership(state, model, true, showHeading = false)
                                FamilyMembers(state, model)
                                Caption("长辈授权边界（只读）")
                                NianNianCard(spacing = 0.dp) {
                                    if (owner.isBlank()) Caption("长辈加入后可查看其共享授权。")
                                    else consentLabels.entries.forEachIndexed { index, (scope, label) ->
                                        if (index > 0) SettingsDivider()
                                        val grant = state.permissions.find { it.subject == owner && it.scope == scope }
                                        SettingsRow(label, "由长辈本人决定") {
                                            val active = grant?.let(::homeConsentGranted) == true
                                            StatusTag(permissionLabel(grant), if (active) Sage50 else PaperDeep, if (active) Sage700 else InkSoft)
                                        }
                                    }
                                }
                                FamilyAccountActions(state, model, version, accountData)
                            }
                        }
                    }
                }
            }
        }
    }
    when (sheet) {
        "new-reminder" -> ReminderCreationSheet(models.reminders, family, state.userId, owner, canWrite) { sheet = "" }
        "new-memory" -> MemoryEditor(models.memories, family, state.userId, owner, canWrite) { sheet = "" }
        "reason" -> if (summaryAllowed) NianNianBottomSheet("请选择本次查阅理由", { sheet = "" }) {
            Caption("为尊重长辈隐私，仅展示简要主题，不展示聊天原文。")
            listOf("FAMILY_CHECK_IN" to "关心近况", "FOLLOW_UP" to "跟进交流").forEach { (reason, label) ->
                NianNianSageButton(label, enabled = canWrite && preferences?.busy == false) {
                    models.tools.summary(reason)
                    sheet = "summary"
                }
            }
        }
        "summary" -> if (preferences != null && summaryAllowed) NianNianBottomSheet("最新交流摘要", {
            models.tools.dismissSummary()
            sheet = ""
        }) {
            if (preferences.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (preferences.summary.isNotBlank()) Text(preferences.summary)
            if (preferences.message.isNotBlank()) Caption(preferences.message)
        }
        "proactive" -> NianNianBottomSheet("主动陪伴时段", { sheet = "" }) {
            if (preferences != null) ProactiveSettings(models.tools, preferences, elder = false, enabled = canWrite)
            else Caption("长辈加入家庭后可提议陪伴时间。")
        }
        "contacts" -> NianNianBottomSheet("紧急联系人", { sheet = "" }) { ContactSettingsPanel(model, family, state.pendingWrite) }
        "background" -> NianNianBottomSheet("后台通知设置", { sheet = "" }) { models.notificationSettings() }
        "appearance" -> NianNianBottomSheet("家人声音与陪伴形象", { sheet = "" }) {
            Caption("长辈可在自己的「我的 → 陪伴形象与声音」授权并选择形象。")
            SettingsRow("家人声音", "录入、试听及管理授权声线", onClick = { sheet = ""; feature = HomeFeature.VOICES })
            SettingsDivider()
            SettingsRow("家庭记忆照片", "通过家庭记忆管理私有照片", enabled = owner.isNotBlank(),
                onClick = { sheet = ""; segment = 0; tab = 2 })
        }
    }
    feature?.let { HomeFeatureSheet(it, state, models, listOfNotNull(subject), false) { feature = null } }
}

@Composable
private fun CareMetric(label: String, value: String, detail: String, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = PaperCard.copy(alpha = .92f)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Caption(label)
            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            Text(detail, color = Sage700, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CareAction(title: String, subtitle: String, icon: ImageVector, sage: Boolean,
    modifier: Modifier, hasUnreadDot: Boolean = false, onClick: () -> Unit) {
    NianNianCard(modifier, onClick = onClick) {
        Box {
            Surface(Modifier.size(34.dp), RoundedCornerShape(11.dp),
                color = if (sage) Sage50 else Persimmon50, contentColor = if (sage) Sage700 else Persimmon600) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(18.dp)) }
            }
            UnreadRedDot(
                visible = hasUnreadDot,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = InkMute)
        }
    }
}

@Composable
private fun FamilyAccountActions(state: CompanionState, model: CompanionModel, version: String, accountData: () -> Unit) {
    NianNianCard(spacing = 0.dp) {
        SettingsRow("数据与注销", "导出本人数据，或查看删除进度", onClick = accountData)
    }
    AccountExit(state, model, version)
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
