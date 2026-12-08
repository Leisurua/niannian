package org.example.niannian.feature.conversation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.roundToInt

private val WeekdayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val SlotPalette = listOf(Color(0xFFF59E0B), Color(0xFFFB7185), Color(0xFF6366F1), Color(0xFF475569))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeeklyReportPanel(
    model: ConversationToolsModel,
    family: String,
    subjects: List<Pair<String, String>>,
    elder: Boolean,
    unavailable: Boolean,
    permissions: String,
) {
    var selected by remember(family, subjects) { mutableStateOf(subjects.firstOrNull()?.first.orEmpty()) }
    val monday = LocalDate.now(ZoneId.of("Asia/Shanghai")).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    var week by remember(family, selected) { mutableStateOf(monday) }
    var reason by remember(family, selected, week) { mutableStateOf<String?>(null) }
    var requested by remember(family, selected, week) { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var report by remember(family, selected, week) { mutableStateOf<WeeklyReportData?>(null) }
    var error by remember(family, selected, week) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var notesExpanded by remember(family, selected, week) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                foreground = false; report = null; requested = false; reason = null; confirmDelete = false; notesExpanded = false
            }
            if (event == Lifecycle.Event.ON_START) foreground = true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(family, selected, week, requested, refresh, foreground, unavailable, permissions, deleting) {
        report = null; busy = false
        if (!requested || !foreground || unavailable || deleting || selected.isBlank()) return@LaunchedEffect
        error = ""
        while (true) {
            busy = true
            try {
                report = model.weeklyReportData(family, selected, week.toString(), if (elder) null else reason)
                error = ""
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                report = null
                error = "周报读取失败，请检查网络、家庭权限及长辈的互动统计授权后重试。"
            } finally {
                busy = false
            }
            delay(30_000)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("每周陪伴周报", style = MaterialTheme.typography.headlineSmall)
        Text(
            "按北京时间统计，仅使用已授权记录。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!elder) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                subjects.forEach { (id, name) ->
                    OutlinedButton(onClick = { selected = id }, enabled = !deleting) {
                        Text(if (selected == id) "✓ $name" else name)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { week = week.minusWeeks(1) }, enabled = week > monday.minusWeeks(3) && !deleting) { Text("上一周") }
            Text(week.toString(), style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = { week = week.plusWeeks(1) }, enabled = week < monday && !deleting) { Text("下一周") }
        }
        if (!elder) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { reason = "FAMILY_CHECK_IN" }) { Text(if (reason == "FAMILY_CHECK_IN") "✓ 关心近况" else "关心近况") }
                OutlinedButton(onClick = { reason = "FOLLOW_UP" }) { Text(if (reason == "FOLLOW_UP") "✓ 跟进交流" else "跟进交流") }
            }
        }
        Button(
            onClick = { requested = true; refresh++ },
            enabled = !unavailable && !busy && !deleting && selected.isNotBlank() && (elder || reason != null),
        ) {
            Text(if (busy) "正在生成…" else "生成 / 刷新周报")
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)

        val data = report
        if (foreground && !unavailable && data != null) {
            WeeklyReportVisualBody(data = data, notesExpanded = notesExpanded, onToggleNotes = { notesExpanded = !notesExpanded })
        }

        if (elder) {
            OutlinedButton(onClick = { confirmDelete = true }, enabled = !unavailable && !deleting) {
                Text("删除我的互动统计记录")
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除互动统计") },
            text = { Text("删除本家庭中您已保存的互动时间与分类统计，周报随即重新计算。若继续开启本人统计，之后的新交流仍会记录。") },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false; requested = false; report = null; deleting = true
                    scope.launch {
                        try {
                            model.deleteStatistics(family)
                            error = "统计记录已删除。"
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "删除未完成，请联网后重试。"
                        } finally {
                            deleting = false
                        }
                    }
                }) { Text("确认删除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeeklyReportVisualBody(data: WeeklyReportData, notesExpanded: Boolean, onToggleNotes: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF7ED)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("✨ 本周陪伴小结", style = MaterialTheme.typography.titleSmall, color = Color(0xFFC2410C), fontWeight = FontWeight.Bold)
                if (data.periodLabel.isNotBlank()) {
                    Text(data.periodLabel, style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A3412))
                }
            }
            Text(data.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color(0xFF1E293B))
            if (data.badges.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.badges.forEach { badge ->
                        Surface(color = Color(0xFFFFEDD5), shape = RoundedCornerShape(999.dp)) {
                            Text(
                                "${badge.icon} ${badge.label}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF9A3412),
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }

    val activeMinutes = (data.activeSeconds / 6.0).roundToInt() / 10.0
    val activeDelta = data.activeSecondsDelta?.let { (it / 6.0).roundToInt() / 10.0 }
    val reminderValue = data.reminders?.takeIf { it.total > 0 }?.let { "${(it.done * 100.0 / it.total).roundToInt()}%" } ?: "—"
    val reminderSub = data.reminders?.takeIf { it.total > 0 }?.let { "完成 ${it.done}/${it.total} 次" } ?: "暂无提醒记录"

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KpiCard("交流次数", "${data.sessions} 次", formatDelta(data.sessionsDelta, " 次"), Color(0xFFEA580C), Modifier.weight(1f))
        KpiCard("互动轮数", "${data.turns} 轮", formatDelta(data.turnsDelta, " 轮"), Color(0xFF2563EB), Modifier.weight(1f))
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KpiCard("活跃时长", "${activeMinutes} 分钟", formatFloatDelta(activeDelta, " 分钟"), Color(0xFF059669), Modifier.weight(1f))
        KpiCard("提醒完成率", reminderValue, reminderSub, Color(0xFF7C3AED), Modifier.weight(1f))
    }

    val highlightsLine = buildList {
        if (data.repeatedTopics.isNotEmpty()) {
            add("💬 常聊主题：" + data.repeatedTopics.joinToString("、") { "${it.topic}(${it.sessions}次)" })
        }
        if (data.simulatedTurns > 0) {
            add("🧪 含 ${data.simulatedTurns} 轮 Mock 对话（不作为真实陪伴效果证据）")
        }
        if (data.attentionTotal > 0) {
            add("🔔 关注提示：${data.attentionTotal} 条")
        }
    }
    if (highlightsLine.isNotEmpty()) {
        OutlinedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                highlightsLine.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    DailyBarChartCard(days = data.days, peakDate = data.peakDate)

    TimeSlotChartCard(slots = data.timeSlots)

    if (data.emotions.isNotEmpty() || (data.reminders != null && data.reminders.total > 0)) {
        EmotionsAndRemindersCard(emotions = data.emotions, reminders = data.reminders)
    }

    TextButton(onClick = onToggleNotes) {
        Text(if (notesExpanded) "▾ 收起数据说明与统计口径" else "▸ 查看数据说明与统计口径")
    }
    if (notesExpanded) {
        OutlinedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (data.notice.isNotBlank()) Text(data.notice, style = MaterialTheme.typography.bodySmall)
                data.missingData.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (data.methodology.isNotBlank()) Text(data.methodology, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun KpiCard(title: String, value: String, subtitle: String, accent: Color, modifier: Modifier = Modifier) {
    ElevatedCard(modifier = modifier, shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = accent)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DailyBarChartCard(days: List<WeeklyDayPoint>, peakDate: String?) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("📊 本周每日陪伴节奏（互动轮数）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            val maxTurns = days.maxOfOrNull { it.turns } ?: 0
            if (days.isEmpty() || maxTurns == 0) {
                Text(
                    "本周还没有互动记录，期待下一次聊天 ☕",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp).fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().height(166.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    days.forEachIndexed { idx, day ->
                        val isPeak = peakDate == day.date && day.turns > 0
                        val fraction = (day.turns.toFloat() / maxTurns.toFloat()).coerceIn(0f, 1f)
                        val parsedDate = runCatching { LocalDate.parse(day.date) }.getOrNull()
                        val weekday = parsedDate?.let { WeekdayLabels[it.dayOfWeek.value - 1] }
                            ?: WeekdayLabels.getOrElse(idx) { "D${idx + 1}" }
                        val monthDay = parsedDate?.let { "%02d-%02d".format(it.monthValue, it.dayOfMonth) }
                            ?: day.date.takeLast(5)
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Text(
                                text = if (day.turns > 0) (if (isPeak) "★${day.turns}" else "${day.turns}") else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isPeak) Color(0xFFB45309) else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(4.dp))
                            Canvas(modifier = Modifier.width(24.dp).height(94.dp)) {
                                val barHeight = if (day.turns > 0) (size.height * fraction).coerceAtLeast(10f) else 4f
                                val color = when {
                                    day.turns == 0 -> Color(0xFFE2E8F0)
                                    isPeak -> Color(0xFFF59E0B)
                                    else -> Color(0xFFFB923C)
                                }
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(0f, size.height - barHeight),
                                    size = Size(size.width, barHeight),
                                    cornerRadius = CornerRadius(10f, 10f),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                weekday,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                            )
                            Text(
                                monthDay,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeSlotChartCard(slots: List<WeeklySlotPoint>) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🕐 互动时段分布", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            val maxTurns = slots.maxOfOrNull { it.turns } ?: 0
            slots.forEachIndexed { idx, slot ->
                val ratio = if (maxTurns > 0) slot.turns.toFloat() / maxTurns.toFloat() else 0f
                val color = SlotPalette[idx % SlotPalette.size]
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${slot.label} ${slot.range}", modifier = Modifier.width(92.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    Box(modifier = Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFFF1F5F9))) {
                        if (slot.turns > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(ratio.coerceAtLeast(0.06f))
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(color),
                            )
                        }
                    }
                    Text("${slot.turns} 轮", modifier = Modifier.width(48.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun EmotionsAndRemindersCard(emotions: List<Pair<String, Int>>, reminders: WeeklyReminderSummary?) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("💛 情绪表达与提醒反馈", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (emotions.isNotEmpty()) {
                val sortedEmotions = emotions.sortedByDescending { it.second }
                val maxEmotion = sortedEmotions.maxOf { it.second }
                sortedEmotions.forEach { (label, count) ->
                    val color = when (label) {
                        "开心" -> Color(0xFF10B981)
                        "思念家人" -> Color(0xFFF59E0B)
                        "担忧" -> Color(0xFFF97316)
                        "孤独" -> Color(0xFF8B5CF6)
                        else -> Color(0xFF64748B)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(label, modifier = Modifier.width(76.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        Box(modifier = Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFF1F5F9))) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth((count.toFloat() / maxEmotion.toFloat()).coerceAtLeast(0.08f))
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(color),
                            )
                        }
                        Text("$count 次", modifier = Modifier.width(48.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
            if (reminders != null && reminders.total > 0) {
                Text("提醒反馈构成（共 ${reminders.total} 次）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val segments = listOf(
                    Triple("完成", reminders.done, Color(0xFF10B981)),
                    Triple("稍后", reminders.later, Color(0xFFF59E0B)),
                    Triple("跳过", reminders.skipped, Color(0xFF94A3B8)),
                    Triple("待反馈", reminders.pending + reminders.noResponse, Color(0xFFFCA5A5)),
                ).filter { it.second > 0 }
                Row(modifier = Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                    segments.forEach { (_, count, color) ->
                        Box(modifier = Modifier.weight(count.toFloat()).fillMaxHeight().background(color))
                    }
                }
                Text(
                    segments.joinToString(" · ") { "${it.first} ${it.second}" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatDelta(delta: Int?, unit: String): String = when {
    delta == null -> "暂无上周对比"
    delta == 0 -> "与上周持平"
    delta > 0 -> "▲ 较上周 +$delta$unit"
    else -> "▼ 较上周 ${abs(delta)}$unit"
}

private fun formatFloatDelta(delta: Double?, unit: String): String = when {
    delta == null -> "暂无上周对比"
    delta == 0.0 -> "与上周持平"
    delta > 0.0 -> "▲ 较上周 +${delta}$unit"
    else -> "▼ 较上周 ${abs(delta)}$unit"
}
