package org.example.niannian.feature.conversation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.feature.family.SlateHomePill
import org.example.niannian.ui.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.roundToInt

private val WeekdayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val SlotPalette = listOf(Color(0xFFF59E0B), Color(0xFFFB7185), Color(0xFF6366F1), Color(0xFF475569))

data class WeeklyHeaderSummary(
    val weekLabel: String,
    val rangeText: String,
    val metricText: String,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeeklyReportPanel(
    model: ConversationToolsModel,
    family: String,
    subjects: List<Pair<String, String>>,
    elder: Boolean,
    unavailable: Boolean,
    permissions: String,
    onSummaryChanged: (WeeklyHeaderSummary?) -> Unit = {},
) {
    var selected by remember(family, subjects) { mutableStateOf(subjects.firstOrNull()?.first.orEmpty()) }
    val monday = LocalDate.now(ZoneId.of("Asia/Shanghai")).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    var week by remember(family, selected) { mutableStateOf(monday) }
    var reason by remember(family, selected) { mutableStateOf<String?>(null) }
    var requested by remember(family, selected) { mutableStateOf(elder) }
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
                foreground = false; report = null; requested = elder; reason = null; confirmDelete = false; notesExpanded = false
            }
            if (event == Lifecycle.Event.ON_START) foreground = true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(family, selected, week, requested, reason, refresh, foreground, unavailable, permissions, deleting) {
        report = null; busy = false
        if (!requested || !foreground || unavailable || deleting || selected.isBlank() || (!elder && reason == null)) return@LaunchedEffect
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
                error = "暂时看不到这份周报，请确认网络和长辈的周报分享设置。"
            } finally {
                busy = false
            }
            delay(30_000)
        }
    }

    val palette = LocalSlatePalette.current
    val weekFormat = remember { DateTimeFormatter.ofPattern("MM月dd日") }
    val weekIdx = when (week) {
        monday -> 0
        monday.minusWeeks(1) -> 1
        else -> 2
    }
    val weekLabel = listOf("本周", "上周", "前两周")[weekIdx]
    val rangeText = "${week.format(weekFormat)} - ${week.plusDays(6).format(weekFormat)}"

    val currentSummaryChange by rememberUpdatedState(onSummaryChanged)
    LaunchedEffect(weekLabel, rangeText, report, reason, elder) {
        val data = report
        val metric = when {
            data?.reminders != null && data.reminders.total > 0 ->
                "平均完成 ${(data.reminders.done * 100.0 / data.reminders.total).roundToInt()}%"
            data != null -> "交流 ${data.turns} 轮"
            !elder && reason == null -> "选择查阅理由"
            else -> "获准关怀周报"
        }
        currentSummaryChange(WeeklyHeaderSummary(weekLabel, rangeText, metric))
    }
    DisposableEffect(Unit) { onDispose { currentSummaryChange(null) } }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Week Selector Bar (mirrors ScheduleReportTab.tsx top bar cleanly inside sheet)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.subSurface)
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val prevEnabled = week > monday.minusWeeks(2) && !deleting
            Box(
                Modifier
                    .size(36.dp)
                    .shadow(if (prevEnabled) 1.dp else 0.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (prevEnabled) Color.White else Color.White.copy(alpha = 0.45f))
                    .clickable(enabled = prevEnabled, role = Role.Button) { week = week.minusWeeks(1) }
                    .semantics { contentDescription = "更早一周" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(NianNianIcons.ChevronLeft, null, Modifier.size(16.dp), tint = palette.ink.copy(alpha = if (prevEnabled) 1f else 0.35f))
            }

            Box(Modifier.weight(1f)) {
                SlateSegmentedControl(
                    options = listOf(0 to "本周", 1 to "上周", 2 to "前两周"),
                    selected = weekIdx,
                    cornerRadius = 11.dp,
                    trackColor = Color.Transparent,
                    enabled = !deleting,
                ) { idx -> week = monday.minusWeeks(idx.toLong()) }
            }

            val nextEnabled = week < monday && !deleting
            Box(
                Modifier
                    .size(36.dp)
                    .shadow(if (nextEnabled) 1.dp else 0.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (nextEnabled) Color.White else Color.White.copy(alpha = 0.45f))
                    .clickable(enabled = nextEnabled, role = Role.Button) { week = week.plusWeeks(1) }
                    .semantics { contentDescription = "更近一周" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(NianNianIcons.ChevronRight, null, Modifier.size(16.dp), tint = palette.ink.copy(alpha = if (nextEnabled) 1f else 0.35f))
            }
        }

        if (!elder && subjects.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                subjects.forEach { (id, name) ->
                    val active = selected == id
                    SlateHomePill(
                        name,
                        enabled = !deleting,
                        background = if (active) palette.buttonBg else palette.subSurface,
                        ink = if (active) palette.buttonText else palette.inkSoft,
                    ) { selected = id }
                }
            }
        }

        // Family reason selector (1-tap loads immediately while preserving access audit)
        if (!elder) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.subSurface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (reason == null) "查阅理由" else "已选理由",
                    color = palette.inkMute,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                listOf("FAMILY_CHECK_IN" to "关心近况", "FOLLOW_UP" to "跟进交流").forEach { (key, label) ->
                    val active = reason == key
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (active) palette.buttonBg else Color.White)
                            .clickable(enabled = !unavailable && !deleting) {
                                reason = key
                                requested = true
                                refresh++
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            label,
                            color = if (active) palette.buttonText else palette.ink,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (reason != null) {
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(enabled = !unavailable && !busy && !deleting) { requested = true; refresh++ }
                            .semantics { contentDescription = "刷新周报" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(NianNianIcons.RefreshCw, null, Modifier.size(14.dp), tint = palette.inkSoft)
                    }
                }
            }
        }

        if (busy && report == null) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(color = palette.buttonBg, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                Text("正在整理获准周报…", color = palette.inkSoft, fontSize = 13.5.sp)
            }
        }

        if (error.isNotBlank()) {
            Text(error, color = Danger, fontSize = 13.sp)
        }

        val data = report
        if (foreground && !unavailable && data != null) {
            WeeklyReportVisualBody(
                data = data,
                weekLabel = weekLabel,
                rangeText = rangeText,
                notesExpanded = notesExpanded,
                onToggleNotes = { notesExpanded = !notesExpanded },
            )
        }

        if (elder) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, palette.line, RoundedCornerShape(18.dp))
                    .clickable(enabled = !unavailable && !deleting, role = Role.Button) { confirmDelete = true }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("删除我的互动统计记录", color = palette.inkSoft, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (confirmDelete) Confirm(
        "删除互动统计",
        "删除本家庭中您已保存的互动时间与分类统计，周报随即重新计算。若继续开启本人统计，之后的新交流仍会记录。",
        close = { confirmDelete = false },
        label = "确认删除",
    ) {
        confirmDelete = false; requested = false; report = null; deleting = true
        scope.launch {
            try { model.deleteStatistics(family); error = "统计记录已删除。" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "删除未完成，请联网后重试。" }
            finally { deleting = false }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun WeeklyReportVisualBody(
    data: WeeklyReportData,
    weekLabel: String,
    rangeText: String,
    notesExpanded: Boolean,
    onToggleNotes: () -> Unit,
) {
    val palette = LocalSlatePalette.current
    val reminderPercent = data.reminders?.takeIf { it.total > 0 }?.let { (it.done * 100.0 / it.total).roundToInt() }
    val reminderValue = reminderPercent?.let { "$it%" } ?: "—"
    val reminderSub = data.reminders?.takeIf { it.total > 0 }?.let { "完成 ${it.done}/${it.total} 次" } ?: "暂无记录"
    var run = 0
    var longest = 0
    data.days.sortedBy { it.date }.forEach { day ->
        run = if (day.turns > 0) run + 1 else 0
        longest = maxOf(longest, run)
    }

    // 1. Combined 7-day Spring Bar Chart + Compact SegmentProgressRing + Streak Badge Card (ScheduleReportTab.tsx lines 344-420)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(palette.subSurface)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${weekLabel}提醒与交流节奏", color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(rangeText, color = palette.inkMute, fontSize = 11.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(
                        data.reminders?.takeIf { it.total > 0 }?.let { "按时完成 ${it.done}/${it.total}" } ?: "获准关怀周报",
                        Modifier
                            .clip(CircleShape)
                            .background(palette.positiveBg)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                        color = palette.positive,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (longest > 0) {
                        Text(
                            "🔥 连续 $longest 天平稳作息",
                            Modifier
                                .clip(CircleShape)
                                .background(Color(0x1FF59E0B))
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                            color = Color(0xFFB45309),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            CompactSegmentProgressRing(
                percent = reminderPercent,
                size = 58.dp,
                color = palette.positive,
                trackColor = Color.Black.copy(alpha = 0.08f),
                labelColor = palette.ink,
            )
        }

        // 7-day spring bars inside pill tracks
        val maxTurns = data.days.maxOfOrNull { it.turns } ?: 0
        if (data.days.isEmpty()) {
            Text(
                "这一周还没有互动记录。",
                color = palette.inkMute,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 16.dp).fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        } else {
            Row(
                Modifier.fillMaxWidth().height(142.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom,
            ) {
                data.days.forEachIndexed { idx, day ->
                    val isPeak = data.peakDate == day.date && day.turns > 0
                    val fraction = if (day.turns > 0) (day.turns.toFloat() / maxTurns.coerceAtLeast(1).toFloat()).coerceIn(0.14f, 1f) else 0f
                    var entered by remember(day.date) { mutableStateOf(false) }
                    LaunchedEffect(day.date) { entered = true }
                    val animatedFraction by animateFloatAsState(if (entered) fraction else 0f, SlateSprings.Card, label = "bar")
                    val parsedDate = runCatching { LocalDate.parse(day.date) }.getOrNull()
                    val weekday = parsedDate?.let { WeekdayLabels[it.dayOfWeek.value - 1] }
                        ?: WeekdayLabels.getOrElse(idx) { "D${idx + 1}" }

                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Text(
                            text = if (day.turns > 0) (if (isPeak) "★${day.turns}" else "${day.turns}") else "",
                            fontSize = 10.sp,
                            color = if (isPeak) Color(0xFFB45309) else palette.inkMute,
                            fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(4.dp))
                        Canvas(Modifier.width(24.dp).height(88.dp)) {
                            val trackRadius = CornerRadius(size.width / 2f)
                            drawRoundRect(Color.Black.copy(alpha = 0.06f), cornerRadius = trackRadius)
                            if (day.turns > 0) {
                                val barHeight = (size.height * animatedFraction).coerceAtLeast(12f)
                                drawRoundRect(
                                    color = if (isPeak) palette.positive else palette.buttonBg,
                                    topLeft = Offset(0f, size.height - barHeight),
                                    size = Size(size.width, barHeight),
                                    cornerRadius = trackRadius,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            weekday,
                            color = if (isPeak) palette.ink else palette.inkSoft,
                            fontSize = 11.sp,
                            fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    // 2. 3 Compact Weekly Metric Tiles
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KpiCard("小念陪伴", "${data.sessions} 次", formatDelta(data.sessionsDelta, " 次"), palette.ink, Modifier.weight(1f))
        KpiCard("交流来回", "${data.turns} 轮", formatDelta(data.turnsDelta, " 轮"), palette.ink, Modifier.weight(1f))
        KpiCard("提醒完成", reminderValue, reminderSub, palette.ink, Modifier.weight(1f))
    }

    // 3. Factual Approved Summary Card (non-medical)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .border(1.dp, palette.line, RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("获准记录摘要（非医疗结论）", color = palette.inkMute, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        if (data.headline.isNotBlank()) {
            Text(
                data.headline.replaceFirst("本周", "这一周"),
                color = palette.ink,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        if (data.repeatedTopics.isNotEmpty()) {
            Text(
                "常聊主题：" + data.repeatedTopics.joinToString("、") { "${it.topic} (${it.sessions}次)" },
                color = palette.inkSoft,
                fontSize = 12.sp,
            )
        }
        if (data.activeSeconds > 0) {
            val activeMinutes = (data.activeSeconds / 6.0).roundToInt() / 10.0
            val delta = formatFloatDelta(data.activeSecondsDelta?.let { (it / 6.0).roundToInt() / 10.0 }, " 分钟")
            Text("交流时长 $activeMinutes 分钟 · $delta", color = palette.inkSoft, fontSize = 12.sp)
        }
        if (data.attentionTotal > 0) {
            Text("关注提示：${data.attentionTotal} 条", color = palette.inkSoft, fontSize = 12.sp)
        }
        if (data.badges.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                data.badges.filterNot { it.icon == "🧪" }.forEach { badge ->
                    Text(
                        "${badge.icon} ${badge.label}",
                        Modifier
                            .clip(CircleShape)
                            .background(palette.subSurface)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        color = palette.inkSoft,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }

    // 4. Time slot & emotion details (expandable or clean compact cards)
    TimeSlotChartCard(slots = data.timeSlots)

    if (data.emotions.isNotEmpty() || (data.reminders != null && data.reminders.total > 0)) {
        EmotionsAndRemindersCard(emotions = data.emotions, reminders = data.reminders)
    }

    // 5. Soft Emerald Privacy Footer Pill (ScheduleReportTab.tsx lines 476-485)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.positiveBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(NianNianIcons.ShieldCheck, null, Modifier.size(16.dp), tint = palette.positive)
        Text(
            "长辈可随时在「我的 → 隐私授权」中撤回周报共享",
            color = palette.positive,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }

    Text(
        if (notesExpanded) "▾ 收起统计口径说明" else "▸ 查看统计口径说明",
        Modifier
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onToggleNotes)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        color = palette.inkMute,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
    )
    AnimatedVisibility(notesExpanded) {
        Text(
            "周报按北京时间整理，仅汇总已开启授权且未删除的交流与提醒记录；聊天原文不会出现在周报里。",
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, palette.line, RoundedCornerShape(16.dp))
                .padding(12.dp),
            color = palette.inkSoft,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun KpiCard(title: String, value: String, subtitle: String, accent: Color, modifier: Modifier = Modifier) {
    val palette = LocalSlatePalette.current
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(palette.subSurface)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(value, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(title, color = palette.inkSoft, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Text(subtitle, color = palette.inkMute, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TimeSlotChartCard(slots: List<WeeklySlotPoint>) {
    val palette = LocalSlatePalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.subSurface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("互动时段分布", color = palette.ink, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
        val maxTurns = slots.maxOfOrNull { it.turns } ?: 0
        slots.forEachIndexed { idx, slot ->
            val ratio = if (maxTurns > 0) slot.turns.toFloat() / maxTurns.coerceAtLeast(1).toFloat() else 0f
            val color = SlotPalette[idx % SlotPalette.size]
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${slot.label} ${slot.range}", Modifier.width(88.dp), color = palette.inkSoft, fontSize = 12.sp, maxLines = 1)
                Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.06f))) {
                    if (slot.turns > 0) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(ratio.coerceAtLeast(0.08f)).clip(CircleShape).background(color))
                    }
                }
                Text("${slot.turns} 轮", Modifier.width(44.dp), textAlign = TextAlign.End, color = palette.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun EmotionsAndRemindersCard(emotions: List<Pair<String, Int>>, reminders: WeeklyReminderSummary?) {
    val palette = LocalSlatePalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.subSurface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("情绪表达与提醒反馈", color = palette.ink, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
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
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(label, Modifier.width(74.dp), color = palette.inkSoft, fontSize = 12.sp, maxLines = 1)
                    Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.06f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((count.toFloat() / maxEmotion.toFloat()).coerceAtLeast(0.08f)).clip(CircleShape).background(color))
                    }
                    Text("$count 次", Modifier.width(44.dp), textAlign = TextAlign.End, color = palette.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        if (reminders != null && reminders.total > 0) {
            Text("提醒反馈构成（共 ${reminders.total} 次）", color = palette.inkMute, fontSize = 11.5.sp)
            val segments = listOf(
                Triple("完成", reminders.done, Color(0xFF10B981)),
                Triple("稍后", reminders.later, Color(0xFFF59E0B)),
                Triple("跳过", reminders.skipped, Color(0xFF94A3B8)),
                Triple("待反馈", reminders.pending + reminders.noResponse, Color(0xFFFCA5A5)),
            ).filter { it.second > 0 }
            Row(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)) {
                segments.forEach { (_, count, color) ->
                    Box(Modifier.weight(count.toFloat()).fillMaxHeight().background(color))
                }
            }
            Text(
                segments.joinToString(" · ") { "${it.first} ${it.second}" },
                color = palette.inkSoft,
                fontSize = 11.sp,
            )
        }
    }
}

private fun formatDelta(delta: Int?, unit: String): String = when {
    delta == null -> "较上周 —"
    delta == 0 -> "与上周持平"
    delta > 0 -> "▲ +$delta$unit"
    else -> "▼ ${abs(delta)}$unit"
}

private fun formatFloatDelta(delta: Double?, unit: String): String = when {
    delta == null -> "暂无上周对比"
    delta == 0.0 -> "与上周持平"
    delta > 0.0 -> "▲ 较上周 +$delta$unit"
    else -> "▼ 较上周 ${abs(delta)}$unit"
}

