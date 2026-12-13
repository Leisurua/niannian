package org.example.niannian.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import org.example.niannian.feature.family.NianNianIcons
import kotlin.math.*

@Composable
internal fun RollingMetric(
    text: String,
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Bold,
    letterSpacing: TextUnit = TextUnit.Unspecified,
) {
    Row(Modifier.clearAndSetSemantics { contentDescription = text }, verticalAlignment = Alignment.CenterVertically) {
        Regex("[0-9]|[^0-9]+").findAll(text).forEach { match ->
            val part = match.value
            AnimatedContent(part, transitionSpec = {
                val direction = if (targetState >= initialState) 1 else -1
                (slideInVertically(spring(.86f, 460f)) { it * direction } + fadeIn())
                    .togetherWith(slideOutVertically { -it * direction } + fadeOut())
            }, label = "数字滚动") {
                Text(
                    it,
                    color = color,
                    fontSize = size,
                    lineHeight = size * 1.12f,
                    fontWeight = weight,
                    letterSpacing = letterSpacing,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun CompactSwitch(
    checked: Boolean,
    enabled: Boolean,
    positiveColor: Color,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    val trackColor by animateColorAsState(
        if (checked) positiveColor else Color(0xFFD4D4D8),
        tween(180),
        label = "switch track",
    )
    val thumbOffset by animateDpAsState(
        if (checked) 20.dp else 0.dp,
        spring(dampingRatio = SlateSprings.Snappy.dampingRatio, stiffness = SlateSprings.Snappy.stiffness),
        label = "switch thumb",
    )
    Box(
        modifier
            .size(48.dp, 28.dp)
            .clip(CircleShape)
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.55f))
            .clickable(enabled = enabled, role = Role.Switch, onClick = onToggle)
            .semantics { stateDescription = if (checked) "已开启" else "已关闭" }
            .padding(4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .shadow(2.dp, CircleShape)
                .background(Color.White, CircleShape)
        )
    }
}

@Composable
internal fun CompactGuardedSwitch(
    checked: Boolean,
    enabled: Boolean,
    positiveColor: Color,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    val palette = LocalSlatePalette.current
    var open by remember(checked, enabled) { mutableStateOf(false) }
    LaunchedEffect(open) { if (open) { delay(4000); open = false } }
    val angle by animateFloatAsState(if (open) -115f else 0f, SlateSprings.Snappy, label = "掀开保护盖")
    val coverAlpha by animateFloatAsState(if (open) 0f else 0.96f, tween(160), label = "保护盖透明度")
    Box(modifier.size(64.dp, 36.dp), contentAlignment = Alignment.Center) {
        CompactSwitch(
            checked = checked,
            enabled = enabled && open,
            positiveColor = positiveColor,
            onToggle = {
                open = false
                onToggle()
            },
        )
        if (angle > -95f) {
            Row(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(.5f, 0f)
                        rotationX = angle
                        alpha = coverAlpha
                        cameraDistance = 16 * density
                    }
                    .shadow(2.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.92f))
                    .border(1.dp, palette.line, RoundedCornerShape(12.dp))
                    .clickable(enabled && !open, role = Role.Button) { open = true },
                horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(NianNianIcons.ShieldAlert, null, Modifier.size(12.dp), tint = Color(0xFFD97706))
                Text("掀开", color = palette.ink, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun GuardedSwitch(label: String, detail: String, checked: Boolean, enabled: Boolean, change: () -> Unit) {
    val palette = LocalSlatePalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, fontWeight = FontWeight.SemiBold, color = palette.ink)
            Caption(detail)
        }
        CompactGuardedSwitch(checked, enabled, palette.positive, onToggle = change)
    }
}

@Composable
internal fun CopyDoneButton(copy: () -> Unit) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1800); copied = false } }
    val p = LocalSlatePalette.current
    val tint by animateColorAsState(if (copied) p.positive else p.buttonBg, label = "复制反馈")
    Button({ copy(); copied = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = tint)) {
        AnimatedContent(copied, label = "复制配对码") { Text(if (it) "✓  已复制" else "复制配对码") }
    }
}

@Composable
internal fun FrostedCopyDoneButton(onCopy: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalSlatePalette.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1800); copied = false } }
    val tint by animateColorAsState(
        if (copied) palette.positive else Color.White.copy(alpha = 0.18f),
        tween(180),
        label = "磨砂复制反馈",
    )
    Row(
        modifier
            .heightIn(min = 34.dp)
            .clip(CircleShape)
            .background(tint)
            .border(1.dp, Color.White.copy(alpha = if (copied) 0.25f else 0.18f), CircleShape)
            .clickable(role = Role.Button) {
                onCopy()
                copied = true
            }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(copied, transitionSpec = {
            (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.7f))
                .togetherWith(fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.7f))
        }, label = "复制配对码状态") { done ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (done) NianNianIcons.Check else NianNianIcons.Copy, null, Modifier.size(13.dp), tint = Color.White)
                Text(if (done) "已复制" else "复制", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun CompactSegmentProgressRing(
    percent: Int?,
    size: Dp = 58.dp,
    color: Color = LocalSlatePalette.current.positive,
    trackColor: Color = Color.Black.copy(alpha = 0.08f),
    labelColor: Color = LocalSlatePalette.current.ink,
) {
    val target = ((percent ?: 0).coerceIn(0, 100)) / 100f
    val animated by animateFloatAsState(target, SlateSprings.Gentle, label = "环形周报进度")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            val stroke = 5.dp.toPx()
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (percent != null && animated > 0.005f) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 360f * animated,
                    useCenter = false,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = if (percent == null) "—" else "$percent%",
            color = labelColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

@Composable
internal fun SegmentProgressRing(done: Int, total: Int, streak: Int) {
    val p = LocalSlatePalette.current
    val goal = if (total > 0) done.toFloat() / total else 0f
    val level = remember { Animatable(0f) }
    LaunchedEffect(goal) { level.animateTo(goal, SlateSprings.Gentle) }
    Row(Modifier.fillMaxWidth().background(p.subSurface, RoundedCornerShape(24.dp)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                repeat(40) { i ->
                    drawArc(if (i < (level.value * 40).roundToInt()) p.positive else p.line,
                        -90f + i * 9, 6f, false, style = Stroke(8.dp.toPx()))
                }
            }
            RollingMetric(if (total == 0) "—" else "${(goal * 100).roundToInt()}%", 21.sp, p.ink)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("提醒完成情况", color = p.ink, fontWeight = FontWeight.Bold)
            Caption(if (total > 0) "完成 $done 次，共 $total 次" else "这周还没有记录")
            if (streak > 0) Text("🔥 连续交流 $streak 天", color = Color(0xFFBA480F), fontSize = 14.sp)
        }
    }
}

@Composable
internal fun TypingBubble(label: String = "") {
    val pulse = rememberInfiniteTransition(label = "正在回复")
    val phase by pulse.animateFloat(0f, 6.283f, infiniteRepeatable(tween(950, easing = LinearEasing)), label = "跳动")
    val p = LocalSlatePalette.current
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(p.subSurface)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { contentDescription = label.ifBlank { "小念正在想" } },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(Modifier.size(34.dp, 16.dp)) {
            repeat(3) { i ->
                drawCircle(
                    p.inkSoft,
                    2.8.dp.toPx(),
                    Offset((5 + i * 11).dp.toPx(), center.y - max(0f, sin(phase - i * .8f)) * 4.dp.toPx()),
                )
            }
        }
        if (label.isNotBlank()) {
            Text(label, color = p.inkMute, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
internal fun PresenceDot(color: Color, active: Boolean = true, size: Dp = 8.dp) {
    val pulse = rememberInfiniteTransition(label = "在线脉搏")
    val progress by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing)),
        label = "pulse",
    )
    Box(Modifier.size(size * 1.6f), contentAlignment = Alignment.Center) {
        if (active) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    color = color.copy(alpha = (1f - progress) * 0.55f),
                    radius = (size.toPx() * 0.4f) + (size.toPx() * 0.45f * progress),
                )
            }
        }
        Box(Modifier.size(size * 0.78f).background(color, CircleShape))
    }
}

@Composable
internal fun HeartBurstButton() {
    var liked by remember { mutableStateOf(false) }
    val burst = remember { Animatable(1f) }
    LaunchedEffect(liked) {
        if (liked) { burst.snapTo(0f); burst.animateTo(1f, tween(560)) }
    }
    val tint = Color(0xFFE84660)
    Box(Modifier.size(60.dp).clickable(role = Role.Button) { liked = !liked }
        .semantics { contentDescription = if (liked) "取消喜欢" else "喜欢" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            repeat(12) { i ->
                val a = i * PI.toFloat() / 6
                drawCircle(tint.copy(alpha = 1 - burst.value), 2.dp.toPx(),
                    center + Offset(cos(a), sin(a)) * (10 + 24 * burst.value).dp.toPx())
            }
        }
        Text(if (liked) "♥" else "♡", color = tint, fontSize = 32.sp)
    }
}

@Composable
internal fun ConnectionPulse() {
    val pulse = rememberInfiniteTransition(label = "连接状态")
    val opacity by pulse.animateFloat(.4f, 1f, infiniteRepeatable(tween(1300), RepeatMode.Reverse), label = "呼吸")
    val p = LocalSlatePalette.current
    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(p.positive.copy(alpha = opacity), CircleShape))
        Text("留言已连接", color = p.inkSoft, fontSize = 12.sp)
    }
}
