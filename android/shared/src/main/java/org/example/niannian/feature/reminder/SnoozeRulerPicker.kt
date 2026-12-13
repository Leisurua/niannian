package org.example.niannian.feature.reminder

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.ui.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

@Composable
internal fun SnoozeRulerPicker(enabled: Boolean, submit: (Instant) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        TextButton({ expanded = !expanded }, enabled = enabled) { Text(if (expanded) "收起" else "稍后") }
        AnimatedVisibility(expanded && enabled) {
            SnoozeRulerCard(
                reminderTitle = "",
                enabled = enabled,
                onCancel = { expanded = false },
                onConfirm = {
                    submit(it)
                    expanded = false
                },
            )
        }
    }
}

@Composable
internal fun SnoozeRulerCard(
    reminderTitle: String,
    enabled: Boolean,
    onCancel: () -> Unit,
    onConfirm: (Instant) -> Unit,
) {
    val p = LocalSlatePalette.current
    val now = remember { ZonedDateTime.now() }
    val evening = now.withHour(18).withMinute(0).withSecond(0).withNano(0)
        .let { if (it > now) it else it.plusDays(1) }
    val morning = now.plusDays(1).withHour(8).withMinute(0).withSecond(0).withNano(0)
    val stops = remember(now) {
        listOf(
            "15分" to now.plusMinutes(15),
            "30分" to now.plusMinutes(30),
            "1小时" to now.plusHours(1),
            (if (evening.dayOfYear == now.dayOfYear) "18:00" else "明晚") to evening,
            "明早" to morning,
        ).filter { it.second > now && it.second <= now.plusDays(1) }
    }

    fun position(t: ZonedDateTime): Float =
        sqrt((Duration.between(now, t).seconds.coerceAtLeast(300L)) / 86400f).coerceIn(0.04f, 0.97f)

    fun at(x: Float): ZonedDateTime =
        now.plusMinutes((x.coerceIn(0.04f, 0.97f).let { it * it } * 1440).roundToInt().coerceIn(5, 1440).toLong())

    var chosen by remember(now) { mutableStateOf(now.plusMinutes(30)) }
    val rawPos = position(chosen)
    val animPos by animateFloatAsState(rawPos, SlateSprings.Snappy, label = "snooze pos")
    val night = chosen.hour !in 6..22
    val readout = if (night) {
        "夜间休息时段"
    } else {
        (if (chosen.dayOfYear == now.dayOfYear) "今天 " else "明天 ") +
            chosen.format(DateTimeFormatter.ofPattern("HH:mm"))
    }

    fun pickFromX(xPx: Float, widthPx: Float) {
        if (widthPx <= 0f || !enabled) return
        val x = (xPx / widthPx).coerceIn(0.04f, 0.97f)
        val snap = stops.minByOrNull { abs(position(it.second) - x) }
        chosen = if (snap != null && abs(position(snap.second) - x) < 0.045f) snap.second else at(x)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(p.subSurface)
            .border(1.dp, p.line, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(NianNianIcons.Bell, null, Modifier.size(14.dp), tint = p.accent)
                Text(
                    if (reminderTitle.isNotBlank()) "稍后提醒 · $reminderTitle" else "选择延后时间",
                    color = p.ink,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                readout,
                Modifier
                    .clip(CircleShape)
                    .background(if (night) Color(0xFFFEF3C7) else p.buttonBg)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                color = if (night) Color(0xFFB45309) else p.buttonText,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }

        // Non-linear ruler track with clipped night hatching and crisp ruler ticks
        var trackWidthPx by remember { mutableFloatStateOf(0f) }
        Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { trackWidthPx = it.width.toFloat() }
                .pointerInput(enabled, stops) {
                    detectTapGestures { offset -> pickFromX(offset.x, trackWidthPx) }
                }
                .pointerInput(enabled, stops) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        pickFromX(change.position.x, trackWidthPx)
                    }
                },
        ) {
            Box(Modifier.fillMaxWidth().height(34.dp), contentAlignment = Alignment.CenterStart) {
                Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                    val corner = CornerRadius(size.height / 2f)
                    val trackPath = Path().apply {
                        addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, corner))
                    }
                    clipPath(trackPath) {
                        drawRect(Color.Black.copy(alpha = 0.09f))
                        drawRect(
                            color = if (night) Color(0xFFD97706) else p.buttonBg,
                            size = Size(size.width * animPos, size.height),
                        )
                        // Diagonal hatching strictly inside the night band of the track
                        val samples = 72
                        for (i in 0 until samples) {
                            val frac = i / samples.toFloat()
                            if (at(frac).hour !in 6..22) {
                                val x = size.width * frac
                                drawLine(
                                    color = Color(0xAAEA580C),
                                    start = Offset(x, 0f),
                                    end = Offset(x - size.height, size.height),
                                    strokeWidth = 1.6.dp.toPx(),
                                )
                            }
                        }
                    }
                }

                // Thumb
                val thumbSize = 22.dp
                Box(
                    Modifier
                        .offset {
                            val usable = (trackWidthPx - thumbSize.toPx()).coerceAtLeast(0f)
                            IntOffset((usable * animPos).roundToInt(), 0)
                        }
                        .size(thumbSize)
                        .shadow(4.dp, CircleShape)
                        .clip(CircleShape)
                        .background(p.buttonBg)
                        .border(2.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(5.dp).background(Color.White, CircleShape))
                }
            }

            // Ruler scale ticks right below track
            Canvas(Modifier.fillMaxWidth().height(7.dp).padding(horizontal = 4.dp)) {
                val ticks = 40
                for (i in 0..ticks) {
                    val x = size.width * i / ticks
                    val major = i % 5 == 0
                    drawLine(
                        color = p.inkMute.copy(alpha = if (major) 0.55f else 0.25f),
                        start = Offset(x, 0f),
                        end = Offset(x, if (major) 6.dp.toPx() else 3.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
        }

        // Quick magnetic stop pills
        val nearestStop = stops.minByOrNull { abs(position(it.second) - rawPos) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            stops.forEach { (name, time) ->
                val active = nearestStop?.first == name && abs(position(time) - rawPos) < 0.045f
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) Color.White else Color.Transparent)
                        .clickable(enabled = enabled, role = Role.Button) { chosen = time }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Text(
                        name,
                        color = if (active) p.ink else p.inkMute,
                        fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (night) "夜间休息时段（建议避开）" else "斜纹为夜间休息时段",
                color = if (night) Color(0xFFB45309) else p.inkMute,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "取消",
                    Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onCancel)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    color = p.inkSoft,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (!night && enabled && chosen.isAfter(ZonedDateTime.now())) p.buttonBg else p.buttonBg.copy(alpha = 0.35f))
                        .clickable(enabled = !night && enabled && chosen.isAfter(ZonedDateTime.now()), role = Role.Button) {
                            onConfirm(chosen.toInstant())
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text("确认延后", color = p.buttonText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

