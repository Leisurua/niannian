package org.example.niannian.feature.family

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.example.niannian.core.common.parseApiInstant
import org.example.niannian.feature.conversation.*
import org.example.niannian.feature.memory.*
import org.example.niannian.feature.notification.*
import org.example.niannian.feature.message.*
import org.example.niannian.feature.reminder.*
import org.example.niannian.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.time.ZoneId
import java.time.ZonedDateTime

internal enum class HomeFeature(val title: String) {
    VOICES("家人声音"), REMINDERS("生活提醒"), NOTIFICATIONS("家人通知"),
    MESSAGES("家人留言"), COMPOSE_MESSAGE("发送真人留言"), REPORTS("本周陪伴周报")
}

internal class HomeModels(
    val reminders: ReminderModel,
    val memories: MemoryModel,
    val tools: ConversationToolsModel,
    val conversation: ConversationModel? = null,
    val notifications: NotificationModel? = null,
    val onNotifications: () -> Unit = {},
    val messages: MessageModel? = null,
    val notificationSettings: @Composable () -> Unit = {}
)

internal fun homeFamily(state: CompanionState): String =
    state.selected?.takeIf { state.loggedIn && it.status == "ACTIVE" }?.id.orEmpty()

internal fun homeConnectionLabel(state: CompanionState): String = when {
    !state.loggedIn -> "尚未登录"
    state.busy -> "正在核对连接…"
    state.offline -> "当前离线 · 等待重新连接"
    state.error.isNotBlank() -> "连接或权限需要重新确认"
    state.selected == null -> "尚未选择家庭"
    state.selected.status != "ACTIVE" -> "等待本人确认加入"
    else -> "已连接 · ${state.selected.name}"
}

internal fun homeConnectionStatus(state: CompanionState): String =
    if (state.loggedIn && !state.busy && !state.offline && state.error.isBlank() && homeFamily(state).isNotBlank())
        "🟢 已联机：${state.userName} · 家庭：${state.selected?.name}"
    else homeConnectionLabel(state)

private fun familyRules(state: CompanionState, reminders: ReminderState, subject: String): List<org.json.JSONObject> {
    val family = homeFamily(state)
    if (state.offline || state.error.isNotBlank() || reminders.offline || family.isBlank() ||
        reminders.family != family || reminders.user != state.userId || subject.isBlank()) return emptyList()
    return reminders.rules.filter { it.optBoolean("active", true) && it.optString("owner_user_id") == subject }
}

internal fun homeFamilyReminderRows(state: CompanionState, reminders: ReminderState, subject: String,
    now: Instant = Instant.now()): List<FamilyReminderRow> =
    familyRules(state, reminders, subject).mapNotNull { row ->
        val rule = parseRule(row)
        val zone = ZoneId.of(rule.timezone)
        val day = now.atZone(zone).toLocalDate()
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant()
        val scheduled = ReminderCalendar.occurrences(rule, start, end).firstOrNull()?.scheduledAt ?: return@mapNotNull null
        val execution = row.optJSONArray("executions")?.objects().orEmpty()
            .firstOrNull { parseApiInstant(it.getString("scheduled_at")) == scheduled }
        FamilyReminderRow(row.getString("id"), row.getString("schedule_time_local").take(5),
            row.getString("title"), row.getString("content"), execution?.optString("feedback_status") == "DONE")
    }.sortedBy { it.time }

internal fun homeNextFamilyReminder(state: CompanionState, reminders: ReminderState, subject: String,
    now: Instant = Instant.now()): String? {
    val next = familyRules(state, reminders, subject).mapNotNull { row ->
        val rule = parseRule(row)
        val zone = ZoneId.of(rule.timezone)
        val start = maxOf(now, rule.startDate.atStartOfDay(zone).toInstant())
        val executions = row.optJSONArray("executions")?.objects().orEmpty()
        val completed = executions.filter { it.optString("feedback_status") in setOf("DONE", "SKIPPED", "LATER") }
            .map { parseApiInstant(it.getString("scheduled_at")) }.toSet()
        val scheduled = ReminderCalendar.occurrences(rule, start, start.plus(Duration.ofDays(366)))
            .firstOrNull { !it.quiet && it.scheduledAt !in completed }?.scheduledAt
        val snoozed = executions.asSequence().filter { it.optString("feedback_status") == "LATER" && !it.isNull("next_due_at") }
            .map { parseApiInstant(it.getString("next_due_at")) }.filter { it >= now }.minOrNull()
        listOfNotNull(scheduled, snoozed).minOrNull()?.atZone(zone)?.let { it to row.getString("title") }
    }.minByOrNull { it.first.toInstant() } ?: return null
    return next.first.format(DateTimeFormatter.ofPattern("M月d日 HH:mm")) + "  " + next.second
}

internal fun homeCurrentReminderCards(state: CompanionState, reminders: ReminderState,
    now: Instant = Instant.now()): List<ReminderCard> = homeReminderCards(state, reminders)
    .groupBy { it.reminderId }.values.map { cards ->
        val today = cards.filter {
            val time = ZonedDateTime.parse(it.time)
            time.toLocalDate() == now.atZone(time.zone).toLocalDate()
        }
        today.firstOrNull() ?: cards.filter { ZonedDateTime.parse(it.time).toInstant() > now }
            .minByOrNull { ZonedDateTime.parse(it.time).toInstant() }
            ?: cards.maxBy { ZonedDateTime.parse(it.time).toInstant() }
    }.sortedBy { ZonedDateTime.parse(it.time).toInstant() }

internal fun homeConsentGranted(value: Permission, now: Instant = Instant.now()): Boolean =
    value.status == "GRANTED" && (value.expiry.isBlank() ||
        runCatching { parseApiInstant(value.expiry).isAfter(now) }.getOrDefault(false))

internal fun homeReminderCards(state: CompanionState, reminders: ReminderState): List<ReminderCard> =
    if (homeFamily(state).isNotBlank() && reminders.family == homeFamily(state) && reminders.user == state.userId)
        reminders.cards else emptyList()

internal fun homeMemoryItems(state: CompanionState, memories: MemoryState): List<MemoryItem> =
    if (!state.offline && state.error.isBlank() && memories.error.isBlank() && homeFamily(state).isNotBlank() &&
        memories.familyId == homeFamily(state) && memories.userId == state.userId) memories.items else emptyList()

internal fun homeSubjects(state: CompanionState, elder: Boolean): List<Pair<String, String>> =
    if (homeFamily(state).isBlank()) emptyList() else if (elder) listOf(state.userId to state.userName)
    else state.members.filter { it.role == "ELDER" && it.status == "ACTIVE" }.map { it.userId to it.name }

// The home and its feature sheets share the Activity's existing models. Stopping the
// Activity hides private content; an account/family change cannot render old scopes.
@Composable
internal fun BindHomeModels(state: CompanionState, account: CompanionModel, models: HomeModels,
    subject: String, feature: HomeFeature?) {
    val owner = LocalLifecycleOwner.current
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var checkedAuthorization by remember(models) { mutableStateOf<String?>(null) }
    fun clear() {
        models.reminders.hide(); models.memories.clear(); models.conversation?.clear()
        models.tools.clear(); models.notifications?.clear(); models.messages?.clear()
    }
    DisposableEffect(owner, models) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { foreground = false; clear() }
            if (event == Lifecycle.Event.ON_START) { foreground = true; account.reload() }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); clear() }
    }
    val family = homeFamily(state)
    val chat = models.conversation?.state?.collectAsState()?.value
    LaunchedEffect(foreground, family, state.userId, chat?.reminderRevision) {
        if (foreground && family.isNotBlank() && chat?.family == family && chat.user == state.userId &&
            chat.reminderRevision > 0 && !state.offline && state.error.isBlank()) models.reminders.refresh()
    }
    val authorization = family + ":" + state.userId + state.permissions + state.selfPermissions + state.members
    LaunchedEffect(foreground, family, state.userId, state.busy, state.offline, state.error, subject, feature, authorization) {
        if (!foreground || family.isBlank()) { clear(); return@LaunchedEffect }
        if (state.busy) return@LaunchedEffect
        models.reminders.bind(family, state.userId, cachedFirst = state.offline)
        if (state.offline || state.error.isNotBlank()) {
            if (!account.elder) models.reminders.hide()
            models.memories.clear(); models.conversation?.clear(); models.tools.clear(); models.notifications?.clear(); models.messages?.clear()
            return@LaunchedEffect
        }
        if (checkedAuthorization != authorization) {
            models.memories.clear(); models.conversation?.clear(); models.tools.clear(); models.notifications?.clear(); models.messages?.clear()
            checkedAuthorization = authorization
        }
        models.memories.bind(family, state.userId, includeCandidates = true)
        models.messages?.bind(family, state.userId)
        if (subject.isNotBlank()) {
            models.tools.bind(family, subject)
            models.notifications?.let { it.bind(family, subject, state.userId); it.startPolling() }
        } else { models.tools.clear(); models.notifications?.clear() }
    }
    LaunchedEffect(foreground, family, state.userId, feature) {
        if (!foreground || family.isBlank() || feature != null) return@LaunchedEffect
        var ticks = 0
        while (true) {
            delay(15000)
            models.reminders.tick()
            if (++ticks % 2 == 0) {
                account.reload()
                models.reminders.refresh()
                models.memories.refreshList()
            }
        }
    }
}

@Composable
internal fun HomeFeatureSheet(feature: HomeFeature, state: CompanionState, models: HomeModels,
    subjects: List<Pair<String, String>>, elder: Boolean, onClose: () -> Unit) {
    val family = homeFamily(state)
    if (family.isBlank() || state.offline || state.error.isNotBlank()) return
    val unavailable = state.pendingWrite
    val authorization = state.permissions.toString() + state.selfPermissions.toString() + state.members.toString()
    val title = if (elder && feature == HomeFeature.VOICES) "管理我的声音" else feature.title
    if (feature == HomeFeature.MESSAGES || feature == HomeFeature.COMPOSE_MESSAGE) {
        Dialog(
            onDismissRequest = onClose,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            BackHandler(onBack = onClose)
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("家人留言", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("返回") }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    models.messages?.let {
                        MessagePanel(
                            model = it,
                            family = family,
                            user = state.userId,
                            elder = elder,
                            unavailable = unavailable,
                            manageLifecycle = false,
                            selfName = state.userName,
                            memberNames = state.members.associate { member -> member.userId to member.name }
                        )
                    } ?: NianNianEmptyState("留言暂不可用", "当前安装包未提供留言服务。")
                }
            }
        }
        return
    }
    NianNianBottomSheet(title, onClose) {
        when (feature) {
            HomeFeature.VOICES -> org.example.niannian.feature.voice.LocalVoiceProfiles.current?.let {
                val members = if (elder) state.members.filter { member -> member.userId == state.userId } else state.members
                org.example.niannian.feature.voice.FamilyVoicesPanel(it, family, state.userId, members)
            }
            HomeFeature.REPORTS -> WeeklyReportPanel(models.tools, family, subjects, elder, unavailable, authorization)
            HomeFeature.REMINDERS -> ReminderManagementPage(models.reminders, family, state.userId, state.userId,
                enabled = !unavailable && !state.busy)
            HomeFeature.MESSAGES, HomeFeature.COMPOSE_MESSAGE -> Unit
            HomeFeature.NOTIFICATIONS -> models.notifications?.let {
                NotificationPanel(it, family, state.userId, subjects, unavailable, authorization, elder, manageLifecycle = false)
            }
        }
    }
}
