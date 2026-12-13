package org.example.niannian.feature.reminder

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.example.niannian.core.common.parseApiInstant
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.ui.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun QuickAddReminderCard(
    model: ReminderModel,
    family: String,
    user: String,
    subject: String,
    enabled: Boolean,
    onOpenFullEditor: () -> Unit,
    onClose: () -> Unit,
) {
    val palette = LocalSlatePalette.current
    val state by model.state.collectAsState()
    val bound = state.family == family && state.user == user
    val editable = enabled && bound && !state.busy && !state.offline && subject.isNotBlank()
    var time by remember { mutableStateOf("15:00") }
    var title by remember { mutableStateOf("") }
    var pickingTime by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.subSurface)
            .border(1.dp, palette.line, RoundedCornerShape(22.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("添加每日生活提醒", color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(
                "更多选项",
                Modifier
                    .clip(CircleShape)
                    .clickable(enabled = editable, role = Role.Button) {
                        onClose()
                        onOpenFullEditor()
                    }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                color = palette.inkSoft,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .clickable(enabled = editable, role = Role.Button) { pickingTime = true }
                    .padding(horizontal = 11.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(time, color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (title.isEmpty()) Text("例如：测量血压 / 午休", color = palette.inkMute, fontSize = 13.sp, maxLines = 1)
                BasicTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    singleLine = true,
                    enabled = editable,
                    modifier = Modifier.fillMaxWidth(),
                    cursorBrush = SolidColor(palette.ink),
                    textStyle = TextStyle(color = palette.ink, fontSize = 13.5.sp),
                )
            }
            val ready = editable && title.isNotBlank()
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (ready) palette.buttonBg else palette.buttonBg.copy(alpha = 0.32f))
                    .clickable(enabled = ready, role = Role.Button) {
                        model.save(
                            owner = subject,
                            title = title.trim(),
                            content = "",
                            date = LocalDate.now().toString(),
                            time = time,
                            zone = ZoneId.systemDefault().id,
                            type = "WATER",
                            daily = true,
                            confirmed = false,
                            onSaved = {
                                title = ""
                                onClose()
                            },
                        )
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text("确定", color = palette.buttonText, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (pickingTime) {
        NianNianTimePickerDialog(
            initial = runCatching { LocalTime.parse(time) }.getOrDefault(LocalTime.of(15, 0)),
            close = { pickingTime = false },
            select = { time = it.format(DateTimeFormatter.ofPattern("HH:mm")) },
        )
    }
}

@Composable
internal fun ReminderManagementPage(
    model: ReminderModel,
    family: String,
    user: String,
    subject: String,
    enabled: Boolean,
    showCreateButton: Boolean = true,
    doneRuleIds: Set<String> = emptySet(),
) {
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
    val palette = LocalSlatePalette.current
    if (showCreateButton) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SoftButton("加个提醒", enabled = editable, icon = NianNianIcons.Plus, color = palette.buttonBg, ink = palette.buttonText) { create = true }
        }
    }
    if (rules.isEmpty() && !state.busy && !state.offline) NianNianEmptyState("暂无提醒", "点右上角「+」为长辈安排一件日常小事。")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rules.forEach { rule ->
            val id = rule.getString("id")
            val doneToday = id in doneRuleIds
            val isMed = rule.optString("type") == "MEDICATION"
            val timeText = rule.getString("schedule_time_local").take(5)
            val contentText = rule.optString("content")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button) { detail = id }
                    .padding(horizontal = 6.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (doneToday) palette.positive else palette.subSurface),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when {
                            doneToday -> NianNianIcons.Check
                            isMed -> NianNianIcons.Pill
                            else -> NianNianIcons.Clock
                        },
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                        tint = if (doneToday) Color.White else palette.inkSoft,
                    )
                }
                Column(
                    Modifier
                        .weight(1f)
                        .alpha(if (doneToday) 0.55f else 1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            rule.getString("title"),
                            color = palette.ink,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = if (doneToday) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isMed) {
                            Text(
                                "用药",
                                Modifier
                                    .clip(CircleShape)
                                    .background(Persimmon50)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                color = Persimmon700,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    val sub = contentText.ifBlank {
                        if (rule.optString("recurrence_kind") == "DAILY") "每日定时提醒" else "单次提醒"
                    }
                    Text(sub, color = palette.inkMute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    if (doneToday) "已完成" else timeText,
                    color = if (doneToday) palette.positive else palette.ink,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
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
