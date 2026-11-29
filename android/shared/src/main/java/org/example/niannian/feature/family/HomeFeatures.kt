package org.example.niannian.feature.family

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.example.niannian.core.common.parseApiInstant
import org.example.niannian.feature.conversation.*
import org.example.niannian.feature.memory.*
import org.example.niannian.feature.notification.*
import org.example.niannian.feature.reminder.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal class HomeModels(
    val reminders: ReminderModel,
    val memories: MemoryModel,
    val tools: ConversationToolsModel,
    val conversation: ConversationModel? = null,
    val notifications: NotificationModel? = null,
    val onNotifications: () -> Unit = {}
) {
    val chatTopic = mutableStateOf("")
    val quickAdd = mutableIntStateOf(0)
}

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

internal fun homeFamilyReminderRows(state: CompanionState, reminders: ReminderState, subject: String,
    now: Instant = Instant.now()): List<FamilyReminderRow> {
    if (state.offline || state.error.isNotBlank() || reminders.offline || homeFamily(state).isBlank() ||
        reminders.family != homeFamily(state) || reminders.user != state.userId || subject.isBlank()) return emptyList()
    return reminders.rules.filter { it.optBoolean("active", true) && it.optString("owner_user_id") == subject }.mapNotNull { rule ->
        val plan = runCatching { parseRule(rule) }.getOrNull() ?: return@mapNotNull null
        val zone = ZoneId.of(plan.timezone)
        val day = now.atZone(zone).toLocalDate()
        val scheduled = ReminderCalendar.occurrences(plan, day.atStartOfDay(zone).toInstant(),
            day.plusDays(1).atStartOfDay(zone).toInstant()).firstOrNull()?.scheduledAt
        val executions = rule.optJSONArray("executions")
        val execution = (0 until (executions?.length() ?: 0)).map { executions!!.getJSONObject(it) }
            .firstOrNull { parseApiInstant(it.getString("scheduled_at")) == scheduled }
        FamilyReminderRow(rule.getString("id"), rule.getString("schedule_time_local").take(5),
            rule.getString("title"), rule.getString("content"), execution?.optString("feedback_status") == "DONE",
            isMedication = rule.getString("type") == "MEDICATION")
    }.sortedBy { it.time }.let { rows ->
        val next = rows.firstOrNull { !it.done }?.id
        rows.map { it.copy(isNext = it.id == next) }
    }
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

internal fun nextFamilyReminder(state: CompanionState, reminders: ReminderState, subject: String,
    now: Instant = Instant.now()): Pair<String, String>? {
    val visible = homeFamilyReminderRows(state, reminders, subject, now).map { it.id }.toSet()
    val next = reminders.rules.filter { it.optString("id") in visible }.mapNotNull { raw ->
        val rule = runCatching { parseRule(raw) }.getOrNull() ?: return@mapNotNull null
        val zone = ZoneId.of(rule.timezone)
        val start = maxOf(now, rule.startDate.atStartOfDay(zone).toInstant())
        val horizon = start.plusSeconds(366 * 86400L)
        val end = rule.endDate?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.let { minOf(it, horizon) } ?: horizon
        var from = start
        var occurrence: ReminderOccurrence? = null
        while (from < end && occurrence == null) {
            val through = minOf(from.plusSeconds(7 * 86400L), end)
            occurrence = ReminderCalendar.occurrences(rule, from, through).firstOrNull()
            from = through
        }
        if (occurrence == null) return@mapNotNull null
        occurrence.scheduledAt.atZone(zone) to raw.optString("title")
    }.minByOrNull { it.first.toInstant() } ?: return null
    return next.first.format(DateTimeFormatter.ofPattern("M月d日 HH:mm")) to next.second
}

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

private data class HomeBinding(
    val origin: String, val user: String, val family: String, val shares: List<Permission>,
    val personal: List<Permission>, val members: List<Member>
)

@Composable
internal fun BindHomeModels(state: CompanionState, account: CompanionModel, models: HomeModels,
    subject: String, foreground: Boolean, network: Boolean): Boolean {
    val family = homeFamily(state)
    val binding = HomeBinding(state.address, state.userId, family, state.permissions, state.selfPermissions, state.members)
    var checkedAuthorization by remember(models) { mutableStateOf<HomeBinding?>(null) }
    fun clearPrivate() {
        models.memories.clear()
        models.conversation?.clear()
        models.tools.clear()
        models.notifications?.clear()
    }
    fun clear() { models.reminders.hide(); clearPrivate() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, models) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) clear()
            if (event == Lifecycle.Event.ON_START && account.state.value.loggedIn) account.reload()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); clear() }
    }
    LaunchedEffect(network, foreground) {
        if (network && foreground && account.state.value.loggedIn) account.reload()
    }
    LaunchedEffect(foreground, family, state.userId, state.offline, state.error, subject, network, binding) {
        if (!foreground || family.isBlank()) {
            checkedAuthorization = null
            clear()
            return@LaunchedEffect
        }
        if (!network || state.offline || state.error.isNotBlank()) {
            checkedAuthorization = null
            if (account.elder) {
                models.reminders.bind(family, state.userId, cachedFirst = !network || state.offline)
                clearPrivate()
            } else clear()
            return@LaunchedEffect
        }
        if (checkedAuthorization != binding) {
            if (!account.elder) models.reminders.hide()
            clearPrivate()
        }
        val reminderBind = models.reminders.bind(family, state.userId)
        if (reminderBind == null && models.reminders.state.value.offline) models.reminders.refresh()
        models.memories.bind(family, state.userId, includeCandidates = !account.elder)
        if (subject.isNotBlank()) {
            models.tools.bind(family, subject)
            if (!models.tools.state.value.loaded) models.tools.refresh()
            models.notifications?.let { it.bind(family, subject, state.userId); it.startPolling() }
        } else { models.tools.clear(); models.notifications?.clear() }
        checkedAuthorization = binding
    }
    LaunchedEffect(foreground, family, state.userId, network, subject) {
        if (!foreground || family.isBlank()) return@LaunchedEffect
        var ticks = 0
        while (true) {
            delay(15000)
            models.reminders.tick()
            if (++ticks % 2 == 0 && network) {
                account.reload()
                models.reminders.refresh()
                models.memories.refreshList()
                if (subject.isNotBlank() && !account.state.value.offline) models.tools.refreshPreferences()
            }
        }
    }
    return checkedAuthorization == binding
}

internal data class FamilyReminderRow(
    val id: String, val time: String, val title: String, val detail: String, val done: Boolean,
    val isNext: Boolean = false, val isMedication: Boolean = false
)
