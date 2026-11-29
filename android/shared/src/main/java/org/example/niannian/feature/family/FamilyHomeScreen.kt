package org.example.niannian.feature.family

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.example.niannian.feature.conversation.ConversationToolsModel
import org.example.niannian.feature.conversation.ConversationToolsState
import org.example.niannian.feature.memory.MemoryPage
import org.example.niannian.feature.notification.NotificationPage
import org.example.niannian.feature.notification.NotificationState
import org.example.niannian.feature.reminder.ReminderManagement
import org.example.niannian.ui.*

@Composable
internal fun FamilyHome(tab: Int, state: CompanionState, account: CompanionModel, models: HomeModels,
    version: String, subject: Pair<String, String>?, available: Boolean, foreground: Boolean, offline: Boolean, select: (Int) -> Unit) {
    val family = homeFamily(state)
    val subjectId = subject?.first.orEmpty()
    val tools by models.tools.state.collectAsState()
    val reminders by models.reminders.state.collectAsState()
    val memories by models.memories.state.collectAsState()
    val notifications = models.notifications?.state?.collectAsState()?.value ?: NotificationState()
    val toolsMatch = available && subjectId.isNotBlank() && tools.family == family && tools.owner == subjectId
    val prefsMatch = available && subjectId.isNotBlank() && notifications.family == family &&
        notifications.owner == subjectId && notifications.user == state.userId
    val share = state.permissions.filter { it.subject == subjectId && it.grantee == state.userId }
    val privateViews = available && !reminders.offline
    if (!foreground && tab != 2) return
    if ((offline || state.error.isNotBlank() || reminders.offline) && tab != 3) {
        HomePage {
            PageTitle("暂时无法查看长辈资料")
            NianNianEmptyState("家人资料已保护", "连接恢复并核对授权后，可以查看提醒、记忆、摘要和通知。", orb = true)
            NianNianOfflineBanner("请重新连接服务", retry = {
                account.reload()
                models.reminders.refresh()
            })
        }
        return
    }

    HomePage {
        when (tab) {
            0 -> {
                PageTitle(if (state.userName.isBlank()) "守护" else "您好，${state.userName}",
                    state.selected?.name ?: "家庭守护")
                if (!available || subject == null) {
                    NianNianEmptyState("还没有可守护的长辈", "在「家庭」中创建或加入家庭，并邀请长辈完成确认。")
                    NianNianSageButton("前往家庭") { select(3) }
                } else {
                    val rows = homeFamilyReminderRows(state, reminders, subjectId)
                    val pending = homeMemoryItems(state, memories).count { it.subject == subjectId && it.status == "PENDING" }
                    val next = nextFamilyReminder(state, reminders, subjectId)
                    NianNianHeroCard(sage = true) {
                        Text(subject.second, style = MaterialTheme.typography.headlineSmall)
                        Caption("今日提醒")
                        Text(if (reminders.family == family && !reminders.busy && reminders.error.isBlank())
                            "已反馈完成 ${rows.count { it.done }} 项" else "正在核对提醒",
                            style = MaterialTheme.typography.titleMedium)
                        Caption(next?.let { "下次提醒 · ${it.first} ${it.second}" } ?: "暂无可显示的下次提醒")
                        Caption(if (memories.busy) "正在核对家庭记忆" else if (memories.error.isNotBlank()) "家庭记忆暂不可用" else "待核对记忆 $pending 条")
                    }
                    SummaryCard(share.any { it.scope == "CONVERSATION_SUMMARY" && homeConsentGranted(it) },
                        toolsMatch, tools, models.tools)
                    Text("一起照顾日常", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NianNianCard(Modifier.weight(1f), color = Sage50, onClick = {
                            models.quickAdd.intValue = 1
                            select(1)
                        }) {
                            Icon(NianNianIcons.Check, null, tint = Sage700)
                            Text("添加生活提醒", style = MaterialTheme.typography.titleSmall)
                        }
                        NianNianCard(Modifier.weight(1f), color = Persimmon50, onClick = {
                            models.quickAdd.intValue = 2
                            select(2)
                        }) {
                            Icon(NianNianIcons.HeartOutline, null, tint = Persimmon700)
                            Text("录入家庭记忆", style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
            1 -> {
                val add = remember { models.quickAdd.intValue == 1 }
                LaunchedEffect(Unit) { models.quickAdd.intValue = 0 }
                ReminderManagement(models.reminders, family, state.userId, subject, privateViews, state.pendingWrite, account::retry, add)
            }
            2 -> {
                val add = remember { models.quickAdd.intValue == 2 }
                LaunchedEffect(Unit) { models.quickAdd.intValue = 0 }
                var inbox by remember { mutableStateOf(false) }
                val unread = if (prefsMatch) notifications.items.count { it.status in setOf("SENT", "DELIVERED") } else 0
                Choices(listOf(false to "家庭记忆", true to "关注通知"), inbox, mapOf(true to unread)) { inbox = it }
                if (inbox) models.notifications?.let { NotificationPage(it, notifications, prefsMatch) }
                else MemoryPage(models.memories, family, state.userId, subjectId, privateViews, offline,
                    familyApp = true, allowWrites = !state.pendingWrite, addFirst = add)
                if (state.pendingWrite) AccountMessages(state, account)
            }
            3 -> {
                PageTitle("家庭", state.userName)
                if (offline || reminders.offline) NianNianOfflineBanner("当前离线 · 长辈的私有信息已隐藏", retry = {
                    account.reload()
                    models.reminders.refresh()
                })
                FamilyMembership(state, account, !offline)
                AccountMessages(state, account)
                if (privateViews) {
                    if (toolsMatch) ProactivePreferences(models.tools, tools, !state.pendingWrite)
                    FamilyMembers(state, account)
                    if (subject != null) NianNianCard {
                        Text("长辈的授权边界", style = MaterialTheme.typography.titleLarge)
                        Caption("${subject.second}可以逐项授权或撤回。")
                        consentLabels.forEach { (scope, label) ->
                            Text("$label · ${permissionLabel(share.find { it.scope == scope })}")
                        }
                    }
                }
                AccountExit(state, account, version)
            }
        }
    }
}

@Composable
private fun SummaryCard(granted: Boolean, matching: Boolean, state: ConversationToolsState, model: ConversationToolsModel) {
    var chooseReason by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }
    NianNianCard {
        Text("交流摘要", style = MaterialTheme.typography.titleLarge)
        Caption(if (granted) "长辈已授权 · 每次查阅都需选择理由" else "等待长辈授权分享")
        Caption("仅提供脱敏主题，最长保留 24 小时。")
        NianNianSageButton("查看摘要", enabled = granted && matching && !state.busy) { chooseReason = true }
    }
    if (!granted || !matching) {
        LaunchedEffect(Unit) { chooseReason = false; showSummary = false; model.dismissSummary() }
        return
    }
    if (chooseReason) NianNianBottomSheet("请选择查阅理由", { chooseReason = false }) {
        Caption("查看理由将随访问记录保存。")
        listOf("关心近况" to "FAMILY_CHECK_IN", "跟进交流" to "FOLLOW_UP").forEach { (label, reason) ->
            NianNianSageButton(label, enabled = !state.busy) {
                model.summary(reason)
                chooseReason = false
                showSummary = true
            }
        }
    }
    if (showSummary) NianNianBottomSheet("脱敏交流摘要", { showSummary = false; model.dismissSummary() }) {
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.summary.isNotBlank()) Text(state.summary)
        if (state.message.isNotBlank()) Caption(state.message)
    }
}

@Composable
private fun ProactivePreferences(model: ConversationToolsModel, state: ConversationToolsState, editable: Boolean) {
    var open by remember { mutableStateOf(false) }
    NianNianCard(onClick = { if (state.loaded && editable) open = true }) {
        Text("主动陪伴时段", style = MaterialTheme.typography.titleLarge)
        if (state.loaded) {
            Caption("${state.start}–${state.end} · 每日最多 ${state.cap} 次")
            Caption(when { state.version == 1L -> "可以向长辈提议一个时段"; state.confirmed -> "长辈已确认"; else -> "等待长辈确认" })
        } else Caption("暂未读取到陪伴时段。")
        if (state.message.isNotBlank() && state.summary.isBlank()) Caption(state.message)
        if (!state.loaded) TextButton(enabled = !state.busy, onClick = model::refresh) { Text("读取设置") }
    }
    if (open && state.loaded) {
        var start by remember { mutableStateOf(state.start) }
        var end by remember { mutableStateOf(state.end) }
        var cap by remember { mutableIntStateOf(state.cap) }
        var quiet by remember { mutableStateOf(state.quietStart.isNotBlank() && state.quietEnd.isNotBlank()) }
        var quietStart by remember { mutableStateOf(state.quietStart.ifBlank { "22:00" }) }
        var quietEnd by remember { mutableStateOf(state.quietEnd.ifBlank { "08:00" }) }
        NianNianBottomSheet("设置主动陪伴时段", { open = false }) {
            Caption("长辈确认后，在线对话中才会出现试用文字邀请。")
            TimeChoice("开始", start) { start = it }
            TimeChoice("结束", end) { end = it }
            if (start > end) Caption("结束时间在第二天。")
            Text("每天最多几次？")
            Choices((0..3).map { it to it.toString() }, cap) { cap = it }
            NianNianSwitchRow("另设免打扰时段", quiet) { quiet = it }
            if (quiet) {
                TimeChoice("免打扰开始", quietStart) { quietStart = it }
                TimeChoice("免打扰结束", quietEnd) { quietEnd = it }
            }
            NianNianSageButton("提交给长辈确认", enabled = editable && !state.busy && (cap == 0 || start != end) && (!quiet || quietStart != quietEnd)) {
                model.propose(state.timezone, start, end, if (quiet) quietStart else "", if (quiet) quietEnd else "", cap.toString())
                open = false
            }
        }
    }
}
