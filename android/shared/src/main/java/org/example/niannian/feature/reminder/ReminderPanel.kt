package org.example.niannian.feature.reminder

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.ui.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@Composable
fun CachedReminderEntry(model: ReminderModel, store: ReminderStore, savedUser: String) {
    var binding by remember(savedUser) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(savedUser) {
        if (savedUser.isNotBlank()) runCatching { ReminderLedger(store).snapshot() }.getOrNull()?.let {
            if (it.optString("owner") == savedUser && it.optString("family").isNotBlank()
                && (it.optJSONArray("rules")?.length() ?: 0) > 0) {
                val family = it.getString("family")
                binding = family to savedUser
                model.bind(family, savedUser, cachedFirst = true)
            }
        }
    }
    val bound = binding
    if (bound == null) NianNianEmptyState("没有可用的离线提醒", "连接恢复后可重新读取。")
    else ElderReminderTimeline(model, bound.first, bound.second, true, offline = true)
}

@Composable
internal fun ElderReminderTimeline(model: ReminderModel, family: String, user: String, visible: Boolean, offline: Boolean = false,
    allowManage: Boolean = false, pendingWrite: Boolean = false, retryWrite: () -> Unit = {}) {
    val state by model.state.collectAsState()
    var selected by remember { mutableStateOf("") }
    var skip by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    if (!visible || state.family != family || state.user != user) return
    val today = state.cards.filter {
        val time = ZonedDateTime.parse(it.time)
        time.toLocalDate() == LocalDate.now(time.zone)
    }
    if (state.busy && today.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (today.isEmpty() && !state.busy) NianNianEmptyState("今天暂无提醒", "有新的提醒时会列在这里。")
    today.forEach { card ->
        val time = ZonedDateTime.parse(card.time).toLocalTime().toString().take(5)
        val actionable = card.canRespond() && !state.busy
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(14.dp).fillMaxHeight()) {
                Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(LineColor))
                Box(Modifier.align(Alignment.TopCenter).padding(top = 26.dp).size(10.dp)
                    .background(if (card.status == "DONE") Sage700 else Persimmon500, CircleShape))
            }
            NianNianCard(Modifier.weight(1f), onClick = { selected = card.key }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (card.medication) NianNianIcons.Pill else NianNianIcons.Sun, null, tint = Persimmon600)
                    Text(time, color = Persimmon700, style = MaterialTheme.typography.titleMedium)
                    Text(card.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                }
                Caption(feedbackLabel(card.status) + if (card.pending) " · 待同步" else "")
                if (actionable) TextButton(onClick = { model.feedback(card.key, "DONE") }) { Text("已完成") }
            }
        }
    }
    if (state.error.isNotBlank() || offline || state.offline)
        TextButton(enabled = !state.busy, onClick = { model.refresh() }) { Text("更新提醒并同步反馈") }
    if (state.message.isNotBlank()) Caption(state.message)
    if (state.error.isNotBlank()) Caption(state.error)
    if (allowManage && !offline && !state.offline) {
        TextButton(onClick = { manage = true }) { Text("管理我的提醒") }
        if (manage) NianNianBottomSheet("管理我的提醒", { manage = false }) {
            ReminderManagement(model, family, user, user to "本人", true, pendingWrite, retryWrite)
        }
    } else LaunchedEffect(Unit) { manage = false }
    today.find { it.key == selected }?.let { card ->
        val close = { selected = ""; skip = false }
        val enabled = card.canRespond() && !state.busy
        NianNianBottomSheet(card.title, close) {
            if (card.content.isNotBlank()) Text(card.content)
            Caption(feedbackLabel(card.status))
            if (card.medication) Caption("反馈只记录您的选择，服药情况需由本人核实。")
            if (card.failed) {
                Caption("同步已暂停。联网后可核对并重试原记录。")
                NianNianSageButton("联网核对并重试", enabled = !offline && !state.offline && !state.busy) { model.retry(card.key) }
            }
            if (card.canRespond()) {
                NianNianPrimaryButton("我已完成", enabled = enabled) { model.feedback(card.key, "DONE"); close() }
                NianNianSageButton("十分钟后再提醒", enabled = enabled && !card.pending) { model.feedback(card.key, "LATER"); close() }
                OutlinedButton(enabled = enabled, onClick = {
                    if (card.medication) skip = true else { model.feedback(card.key, "SKIPPED"); close() }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("跳过这次") }
            }
        }
        if (skip) Confirm("跳过这次用药提醒？", "请再次核对。记录跳过仅表示您跳过本次提醒，无法判断是否服药。",
            { skip = false }, label = "确认跳过", enabled = enabled) { model.feedback(card.key, "SKIPPED", true); close() }
    }
}

private fun ReminderCard.canRespond() = due && status !in setOf("DONE", "SKIPPED") && (!pending || status == "LATER")

@Composable
internal fun ReminderManagement(model: ReminderModel, family: String, user: String, subject: Pair<String, String>?, available: Boolean,
    pendingWrite: Boolean, retryWrite: () -> Unit, addFirst: Boolean = false) {
    val state by model.state.collectAsState()
    val bound = available && state.family == family && state.user == user && !state.offline
    val enabled = bound && !state.busy && !pendingWrite && subject != null
    val rules = if (bound) state.rules.filter { it.optString("owner_user_id") == subject?.first } else emptyList()
    var detail by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var editor by remember { mutableStateOf(addFirst) }
    var confirmDelete by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    if (!bound) {
        LaunchedEffect(available) { if (!available) { detail = ""; edit = null; editor = false; confirmDelete = false; history = false } }
        NianNianEmptyState("提醒暂不可用", "连接恢复后可读取经授权的提醒。")
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { PageTitle(if (model.elder) "提醒计划" else "提醒", subject?.second.orEmpty()) }
        TextButton(enabled = enabled, onClick = { edit = null; editor = true }) { Text("+ 添加") }
    }
    if (pendingWrite) TextButton(enabled = !state.busy, onClick = retryWrite) { Text("重试上次操作") }
    if (state.error.isNotBlank()) {
        Text(state.error, color = Danger)
        TextButton(onClick = { model.refresh() }, enabled = !state.busy) { Text("重新读取") }
    }
    if (state.message.isNotBlank() && !history) Caption(state.message)
    if (state.busy && rules.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (rules.isEmpty() && !state.busy && state.error.isBlank())
        NianNianEmptyState("暂无可查看的提醒", if (subject == null) "加入家庭并选择一位长辈后即可开始。" else "经授权的提醒会显示在这里。")
    rules.forEach { rule ->
        NianNianCard(onClick = { detail = rule.getString("id"); history = false }) {
            Caption("${rule.optString("schedule_time_local").take(5)} · ${reminderType(rule.optString("type"))}")
            Text(rule.getString("title"), style = MaterialTheme.typography.titleLarge)
            if (rule.optString("content").isNotBlank()) Caption(rule.optString("content"))
        }
    }
    val rule = rules.find { it.optString("id") == detail }
    if (rule != null && !editor) NianNianBottomSheet(rule.getString("title"), { detail = ""; history = false }) {
        Text(rule.optString("content"))
        if (rule.optString("type") == "MEDICATION") Caption("反馈记录仅显示操作结果，服药情况需向长辈核实。")
        Caption("${rule.optString("start_date")} · ${rule.optString("schedule_time_local").take(5)} · ${rule.optString("timezone")}")
        TextButton(onClick = { history = true; model.executions(detail) }, enabled = !state.busy) { Text("查看反馈记录") }
        if (history) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Caption(state.error.ifBlank { state.message })
        }
        val editableRule = rule.optString("recurrence_kind") in setOf("ONCE", "DAILY") &&
            rule.isNull("quiet_hours") && rule.isNull("end_date") && rule.optInt("recurrence_interval") == 1 &&
            (!model.elder || rule.optString("type") != "MEDICATION")
        if (editableRule) NianNianSageButton("编辑提醒", enabled = enabled) { edit = rule; editor = true }
        TextButton(enabled = enabled, onClick = { confirmDelete = true }) { Text("删除提醒", color = Danger) }
    }
    if (rule != null && confirmDelete) Confirm("删除这条提醒？", "删除后将停止这条提醒。", { confirmDelete = false },
        label = "确认删除", enabled = enabled) { model.delete(detail); detail = ""; history = false }
    if (editor && subject != null) ReminderEditor(model, subject, edit, bound && !pendingWrite) {
        editor = false
        edit = null
    }
}

@Composable
private fun ReminderEditor(model: ReminderModel, subject: Pair<String, String>, rule: JSONObject?, enabled: Boolean, close: () -> Unit) {
    val state by model.state.collectAsState()
    val zone = rule?.getString("timezone") ?: ZoneId.systemDefault().id
    var date by remember { mutableStateOf(rule?.let { LocalDate.parse(it.getString("start_date")) } ?: LocalDate.now(ZoneId.of(zone))) }
    var time by remember { mutableStateOf(rule?.getString("schedule_time_local")?.take(5) ?: "08:30") }
    var type by remember { mutableStateOf(rule?.getString("type") ?: "WATER") }
    var daily by remember { mutableStateOf(rule?.optString("recurrence_kind") != "ONCE") }
    var title by remember { mutableStateOf(rule?.getString("title").orEmpty()) }
    var content by remember { mutableStateOf(rule?.getString("content").orEmpty()) }
    var confirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val canSave = enabled && !state.busy && title.isNotBlank()
    fun save(confirmed: Boolean) {
        model.save(subject.first, title.trim(), content.trim(), date.toString(), time, zone, type, daily, confirmed, rule, close)
    }
    NianNianBottomSheet(if (rule == null) "添加生活提醒" else "编辑提醒", close) {
        Caption("提醒对象 · ${subject.second}")
        Choices(listOf("WATER", "CALENDAR", "MEDICATION").filter { !model.elder || it != "MEDICATION" }
            .map { it to reminderType(it) }, type) { type = it }
        Field(title, { title = it.take(240) }, "提醒名称")
        Field(content, { content = it.take(2000) }, "提醒内容", single = false)
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
            DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) }, date.year, date.monthValue - 1, date.dayOfMonth).show()
        }) { Text("开始日期 · $date") }
        TimeChoice("提醒时间", time) { time = it }
        Choices(listOf(true to "每天", false to "仅一次"), daily) { daily = it }
        if (type == "MEDICATION") Caption("请按原始医嘱录入。念念仅提醒与记录反馈。")
        if (state.error.isNotBlank()) Text(state.error, color = Danger)
        NianNianSageButton(if (state.busy) "正在保存…" else "保存提醒", enabled = canSave) {
            if (type == "MEDICATION") confirm = true else save(false)
        }
    }
    if (confirm) Confirm("请再次核对用药提醒", "长辈：${subject.second}\n提醒：$title\n内容：$content\n时间：$date $time（$zone）\n请确认已按原始医嘱录入。念念无法核验医嘱或调整剂量。",
        { confirm = false }, label = "我已核对，保存", enabled = canSave) { save(true) }
}

private fun reminderType(type: String): String = when (type) {
    "WATER" -> "喝水"
    "MEDICATION" -> "用药"
    else -> "日程"
}
