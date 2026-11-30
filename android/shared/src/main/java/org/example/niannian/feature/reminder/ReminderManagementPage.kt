package org.example.niannian.feature.reminder

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.example.niannian.core.common.parseApiInstant
import org.example.niannian.ui.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun ReminderManagementPage(model: ReminderModel, family: String, user: String, subject: String,
    enabled: Boolean) {
    val state by model.state.collectAsState()
    val bound = state.family == family && state.user == user
    val editable = enabled && bound && !state.busy && !state.offline && subject.isNotBlank()
    var create by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var detail by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<String?>(null) }
    val rules = state.rules.filter { bound && !state.offline && it.optString("owner_user_id") == subject && it.optBoolean("active", true) }
        .sortedBy { it.optString("schedule_time_local") }
    if (bound && state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (bound && state.error.isNotBlank()) Text(state.error, color = Danger)
    if (bound && state.message.isNotBlank()) Caption(state.message)
    if (bound && state.offline) NianNianOfflineBanner("暂时无法同步长辈提醒。") { model.refresh() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        SoftButton("＋ 添加", enabled = editable, color = Sage700, ink = androidx.compose.ui.graphics.Color.White) { create = true }
    }
    if (rules.isEmpty() && !state.busy && !state.offline) NianNianEmptyState("暂无提醒", "为长辈安排一件日常小事。")
    rules.forEach { rule ->
        val id = rule.getString("id")
        NianNianCard(onClick = { detail = id }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(rule.getString("schedule_time_local").take(5), color = Persimmon700, style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f)) {
                    Text(rule.getString("title"), style = MaterialTheme.typography.titleSmall)
                    rule.optString("content").takeIf { it.isNotBlank() }?.let { Caption(it) }
                }
                if (rule.optString("type") == "MEDICATION") StatusTag("用药", Persimmon50, Persimmon700)
                else Caption("详情 ›")
            }
        }
    }
    rules.find { it.optString("id") == detail }?.let { rule ->
        NianNianBottomSheet(rule.getString("title"), { detail = null }) {
            StatusTag(rule.getString("schedule_time_local").take(5) + " · " +
                if (rule.getString("recurrence_kind") == "DAILY") "每天" else rule.getString("start_date"),
                Persimmon50, Persimmon700)
            if (rule.getString("content").isNotBlank()) Text(rule.getString("content"))
            Text("反馈记录", style = MaterialTheme.typography.titleMedium)
            val executions = rule.optJSONArray("executions")
            if (executions == null || executions.length() == 0) Caption("尚无执行记录。")
            else (0 until executions.length()).map(executions::getJSONObject)
                .sortedByDescending { it.getString("scheduled_at") }.take(20).forEach { row ->
                    val whenLocal = parseApiInstant(row.getString("scheduled_at")).atZone(ZoneId.of(rule.getString("timezone")))
                        .format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
                    Caption("$whenLocal · ${feedbackLabel(row.getString("feedback_status"))}")
                    row.optString("feedback_note").takeIf { it.isNotBlank() && it != "null" }?.let { Text(it) }
                }
            TextButton(enabled = editable, onClick = { model.refresh() }) { Text("刷新反馈") }
            if (rule.getString("recurrence_kind") in setOf("ONCE", "DAILY") && rule.isNull("quiet_hours") &&
                rule.isNull("end_date") && rule.getInt("recurrence_interval") == 1) {
                TextButton(enabled = editable && !(model.elder && rule.optString("type") == "MEDICATION"), onClick = { detail = null; edit = rule }) { Text("编辑提醒") }
            }
            TextButton(enabled = editable, onClick = { remove = detail }) { Text("删除提醒", color = Danger) }
        }
    }
    remove?.let { id ->
        Confirm("删除这条提醒？", "长辈将停止收到这条提醒。", { remove = null }, label = "确认删除",
            enabled = editable && rules.any { it.optString("id") == id }) { model.delete(id); detail = null }
    }
    if (create) ReminderCreationSheet(model, family, user, subject, enabled) { create = false }
    edit?.let { ReminderEditor(model, subject, it, editable, state.error) { edit = null } }
}

@Composable
internal fun ReminderCreationSheet(model: ReminderModel, family: String, user: String, subject: String,
    enabled: Boolean, close: () -> Unit) {
    val state by model.state.collectAsState()
    val bound = state.family == family && state.user == user
    val editable = enabled && bound && !state.busy && !state.offline && subject.isNotBlank()
    ReminderEditor(model, subject, null, editable, state.error.takeIf { bound }.orEmpty(), close)
}

@Composable
private fun ReminderEditor(model: ReminderModel, subject: String, rule: JSONObject?, enabled: Boolean, error: String, close: () -> Unit) {
    val context = LocalContext.current
    var title by remember(rule) { mutableStateOf(rule?.optString("title").orEmpty()) }
    var content by remember(rule) { mutableStateOf(rule?.optString("content").orEmpty()) }
    var zone by remember(rule) { mutableStateOf(rule?.optString("timezone") ?: ZoneId.systemDefault().id) }
    var date by remember(rule) { mutableStateOf(rule?.optString("start_date") ?: LocalDate.now().toString()) }
    var time by remember(rule) { mutableStateOf(rule?.optString("schedule_time_local")?.take(5) ?: "08:30") }
    var type by remember(rule) { mutableStateOf(rule?.optString("type") ?: "WATER") }
    var daily by remember(rule) { mutableStateOf(rule == null || rule.optString("recurrence_kind") == "DAILY") }
    var verify by remember { mutableStateOf(false) }
    val ready = enabled && title.isNotBlank() && runCatching { ZoneId.of(zone) }.isSuccess
    fun save(confirmed: Boolean) {
        model.save(subject, title.trim(), content.trim(), date, time, zone, type, daily, confirmed, rule, onSaved = close)
    }
    NianNianBottomSheet(if (rule == null) "添加提醒" else "编辑提醒", close) {
        if (rule == null) {
            val types = listOf("WATER" to "喝水", "CALENDAR" to "日程") +
                if (model.elder) emptyList() else listOf("MEDICATION" to "用药")
            Choices(types, type) { type = it }
        } else {
            Caption(when (type) {
                "MEDICATION" -> "用药提醒"
                "WATER" -> "喝水提醒"
                "WEATHER" -> "天气提醒"
                "CLOTHING" -> "添衣提醒"
                "COMPANIONSHIP" -> "陪伴提醒"
                else -> "日程提醒"
            })
        }
        Field(title, { title = it.take(240) }, "提醒名称")
        Field(content, { content = it.take(2000) }, "提醒内容", single = false)
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
            val initial = LocalDate.parse(date)
            DatePickerDialog(context, { _, year, month, day -> date = LocalDate.of(year, month + 1, day).toString() },
                initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
        }) { Text("开始日期 · $date") }
        TimeChoice("提醒时间", time) { time = it }
        Field(zone, { zone = it.trim().take(80) }, "时区")
        NianNianSwitchRow("每天重复", daily, "关闭后仅在所选日期提醒") { daily = it }
        if (error.isNotBlank()) Text(error, color = Danger)
        NianNianSageButton("保存提醒", enabled = ready) {
            if (type == "MEDICATION") verify = true else save(false)
        }
    }
    if (verify) Confirm("再次核对用药提醒",
        "请核对长辈、时间和原始用药信息。念念不会核验或调整医嘱。\n$title\n$content\n$date $time · $zone",
        { verify = false }, "核对无误，保存", ready) { save(true) }
}
