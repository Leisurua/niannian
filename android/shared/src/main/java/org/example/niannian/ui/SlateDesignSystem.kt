package org.example.niannian.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Immutable
data class SlatePalette(
    val elder: Boolean,
    val headerBg: Color,
    val headerLight: Color,
    val sheetBg: Color,
    val subSurface: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkMute: Color,
    val line: Color,
    val accent: Color,
    val accentSoft: Color,
    val positive: Color,
    val positiveBg: Color,
    val dockBg: Color,
    val dockActiveBg: Color,
    val dockActiveInk: Color,
    val heroCardColors: List<Color>,
    val heroCardMidpoint: Float,
    val heroCardInk: Color,
    val buttonBg: Color,
    val buttonText: Color,
) {
    val heroCardBrush: Brush
        get() = Brush.linearGradient(
            0f to heroCardColors[0], heroCardMidpoint to heroCardColors[1], 1f to heroCardColors[2],
        )
}

val FamilySlatePalette = SlatePalette(
    elder = false, headerBg = Color(0xFF09090B), headerLight = Color(0xFF18181B),
    sheetBg = Color.White, subSurface = Color(0xFFF4F4F5), ink = Color(0xFF09090B),
    inkSoft = Color(0xFF52525B), inkMute = Color(0xFFA1A1AA), line = Color(0xFFE4E4E7),
    accent = Color(0xFF09090B), accentSoft = Color(0xFFF4F4F5),
    positive = Color(0xFF10B981), positiveBg = Color(0xFFECFDF5),
    dockBg = Color(0xF00C0C0E), dockActiveBg = Color(0x29FFFFFF), dockActiveInk = Color.White,
    heroCardColors = listOf(Color(0xFFE4E4E7), Color(0xFFD4D4D8), Color(0xFFA1A1AA)),
    heroCardMidpoint = .36f, heroCardInk = Color(0xFF18181B),
    buttonBg = Color(0xFF09090B), buttonText = Color.White,
)

val ElderSlatePalette = SlatePalette(
    elder = true, headerBg = Color(0xFF1C1512), headerLight = Color(0xFF2C211C),
    sheetBg = Color(0xFFFCFBF8), subSurface = Color(0xFFF3ECE3), ink = Color(0xFF1C1512),
    inkSoft = Color(0xFF5D4E46), inkMute = Color(0xFF96877E), line = Color(0xFFE8E2DA),
    accent = Color(0xFFC95A2B), accentSoft = Color(0xFFFDF1EB),
    positive = Color(0xFF1F8A5B), positiveBg = Color(0xFFEDF8F2),
    dockBg = Color(0xF21C1512), dockActiveBg = Color(0x2EFFF5EE), dockActiveInk = Color(0xFFFFF8F3),
    heroCardColors = listOf(Color(0xFFEDE3D8), Color(0xFFDFCFC0), Color(0xFFC7B29E)),
    heroCardMidpoint = .42f, heroCardInk = Color(0xFF231A15),
    buttonBg = Color(0xFF1C1512), buttonText = Color(0xFFFCFBF8),
)

val LocalSlatePalette = staticCompositionLocalOf { FamilySlatePalette }

object SlateSprings {
    val Snappy: SpringSpec<Float> = spring(dampingRatio = .84f, stiffness = 460f)
    val Sheet: SpringSpec<Float> = spring(dampingRatio = .88f, stiffness = 340f)
    val Card: SpringSpec<Float> = spring(dampingRatio = .85f, stiffness = 360f)
    val Gentle: SpringSpec<Float> = spring(dampingRatio = 28f / (2f * kotlin.math.sqrt(240f)), stiffness = 240f)
    internal val Morph: SpringSpec<Float> = spring(
        dampingRatio = 30f / (2f * kotlin.math.sqrt(400f * .85f)), stiffness = 400f / .85f,
    )
}

internal val SlateEaseInOut = CubicBezierEasing(.42f, 0f, .58f, 1f)

private tailrec fun Context.slateActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.slateActivity()
    else -> null
}

internal val LocalSlatePageVisible = staticCompositionLocalOf { true }
internal val LocalSlatePageBehind = staticCompositionLocalOf { false }

@Composable
fun SlateSystemBars(darkStatusIcons: Boolean, darkNavigationIcons: Boolean = true) {
    if (LocalSlatePageBehind.current) return
    val view = LocalView.current
    val window = view.context.slateActivity()?.window ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    SideEffect {
        controller.isAppearanceLightStatusBars = darkStatusIcons
        controller.isAppearanceLightNavigationBars = darkNavigationIcons
    }
}

internal fun Modifier.slateHeader(palette: SlatePalette) = drawWithCache {
    val centerX = if (palette.elder) .82f else .85f
    val stop = if (palette.elder) .64f else .62f
    val radius = size.width * 1.2f
    val brush = Brush.radialGradient(
        0f to palette.headerLight, stop to palette.headerBg,
        center = Offset(size.width * centerX, 0f), radius = radius.coerceAtLeast(1f),
    )
    onDrawBehind {
        drawRect(palette.headerBg)
        scale(1f, (size.height * .8f / radius.coerceAtLeast(1f)).coerceAtLeast(.01f), Offset.Zero) {
            drawRect(brush, size = Size(size.width, radius * 1.25f))
        }
    }
}

@Composable
fun SlateFloatingDock(
    labels: List<String>,
    icons: List<ImageVector>,
    selected: Int,
    badges: Map<Int, Int> = emptyMap(),
    onSelect: (Int) -> Unit,
) {
    require(labels.isNotEmpty() && labels.size == icons.size && selected in labels.indices)
    val palette = LocalSlatePalette.current
    val position = animateFloatAsState(selected.toFloat(), SlateSprings.Snappy, label = "dock selection")
    val entry = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entry.animateTo(1f, SlateSprings.Sheet) }
    Box(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, palette.sheetBg.copy(alpha = .94f))))
            .padding(top = 16.dp).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier.widthIn(max = (16 + 56 * labels.size + 6 * (labels.size - 1)).dp)
                .fillMaxWidth().height(56.dp)
                .graphicsLayer { translationY = (1f - entry.value) * 36.dp.toPx(); alpha = entry.value }
                .shadow(18.dp, CircleShape).clip(CircleShape).background(palette.dockBg)
                .border(1.dp, Color(0x1FFFFFFF), CircleShape).padding(horizontal = 8.dp)
                .selectableGroup(),
            contentAlignment = Alignment.CenterStart,
        ) {
            val gap = 6.dp
            val cellWidth = (maxWidth - gap * (labels.size - 1)) / labels.size
            Box(Modifier.size(cellWidth, 44.dp).graphicsLayer {
                translationX = (cellWidth + gap).toPx() * position.value
            }.background(palette.dockActiveBg, CircleShape))
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                labels.forEachIndexed { index, label ->
                    val active = index == selected
                    val count = badges[index]?.takeIf { it > 0 }
                    val tint by animateColorAsState(
                        if (active) palette.dockActiveInk else Color.White.copy(alpha = .48f),
                        tween(150), label = "dock icon",
                    )
                    Box(
                        Modifier.size(cellWidth, 48.dp).clip(CircleShape)
                            .selectable(active, role = Role.Tab) { onSelect(index) }
                            .semantics {
                                contentDescription = label
                                if (count != null) stateDescription = "${count}条未读消息"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icons[index], null, Modifier.size(19.dp), tint = tint)
                        if (count != null) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 9.dp)
                                    .border(2.dp, Color.Black.copy(alpha = .6f), CircleShape)
                                    .padding(2.dp).height(16.dp).widthIn(min = 16.dp)
                                    .background(Color(0xFFF43F5E), CircleShape).padding(horizontal = 3.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(if (count > 99) "99+" else count.toString(),
                                    color = Color.White, fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clearAndSetSemantics { })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SlatePushPage(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    behind: (@Composable () -> Unit)? = null,
    scrollBody: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalSlatePalette.current
    val scope = rememberCoroutineScope()
    val entered = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    var dragPx by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    val currentBack by rememberUpdatedState(onBack)
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            settling?.cancel()
            scope.launch {
                entered.animateTo(0f, SlateSprings.Sheet)
                currentBack()
            }
        }
    }
    val closeLatest by rememberUpdatedState(close)
    LaunchedEffect(Unit) { entered.animateTo(1f, SlateSprings.Sheet) }
    BackHandler { close() }
    SlateSystemBars(darkStatusIcons = false)

    Box(Modifier.fillMaxSize().clipToBounds()) {
        if (behind != null) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                val progress = entered.value * (1f - dragPx / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                translationX = -44.dp.toPx() * progress
                scaleX = 1f - .04f * progress
                scaleY = scaleX
            }.clearAndSetSemantics { }) {
                CompositionLocalProvider(LocalSlatePageBehind provides true) { behind() }
            }
        }
        Column(
            Modifier.fillMaxSize().graphicsLayer {
                translationX = size.width * (1f - entered.value) + dragPx * entered.value
            }.shadow(16.dp).slateHeader(palette)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (closing || (down.position.x > 48.dp.toPx() && down.position.y > 104.dp.toPx())) return@awaitEachGesture
                        val velocity = VelocityTracker()
                        velocity.addPosition(down.uptimeMillis, down.position)
                        var distance = 0f
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                            if (over > 0f) {
                                change.consume()
                                settling?.cancel()
                                distance = dragPx / .42f + over
                                dragPx = distance * .42f
                            }
                        } ?: return@awaitEachGesture
                        velocity.addPosition(start.uptimeMillis, start.position)
                        val released = horizontalDrag(start.id) { change ->
                            distance = (distance + change.position.x - change.previousPosition.x).coerceAtLeast(0f)
                            velocity.addPosition(change.uptimeMillis, change.position)
                            dragPx = distance * .42f
                            change.consume()
                        }
                        if (released && (distance > 88.dp.toPx() ||
                                (distance > 12.dp.toPx() && velocity.calculateVelocity().x > 360.dp.toPx()))) {
                            closeLatest()
                        } else {
                            settling = scope.launch {
                                animate(dragPx, 0f, animationSpec = SlateSprings.Sheet) { value, _ -> dragPx = value }
                            }
                        }
                    }
                },
        ) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = close)
                        .semantics { contentDescription = "返回" },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(36.dp).background(Color.White.copy(alpha = .10f), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = .15f), CircleShape)) {
                        val x = center.x
                        val y = center.y
                        val left = Offset(x - 3.dp.toPx(), y)
                        drawLine(Color.White, Offset(x + 2.dp.toPx(), y - 5.dp.toPx()), left, 2.dp.toPx(), StrokeCap.Round)
                        drawLine(Color.White, left, Offset(x + 2.dp.toPx(), y + 5.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(title, Modifier.semantics { heading() }, color = Color.White,
                        fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) Text(subtitle, color = Color.White.copy(alpha = .65f),
                        fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
            Column(
                Modifier.weight(1f).fillMaxWidth().shadow(12.dp, shape).clip(shape).background(palette.sheetBg)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .navigationBarsPadding()
                    .then(if (scrollBody) Modifier.verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 48.dp)
                    else Modifier.imePadding()),
            ) {
                val visible by remember { derivedStateOf { entered.value >= .99f && !closing && dragPx == 0f } }
                CompositionLocalProvider(LocalSlatePageVisible provides visible) { SlatePanelTheme { content() } }
            }
        }
    }
}

private enum class SlateSubmitPhase { IDLE, LOADING, SUCCESS }

@Composable
fun SlateMorphButton(label: String, loading: Boolean, success: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalSlatePalette.current
    val phase = when {
        success -> SlateSubmitPhase.SUCCESS
        loading -> SlateSubmitPhase.LOADING
        else -> SlateSubmitPhase.IDLE
    }
    val clickable = phase == SlateSubmitPhase.IDLE && enabled
    val widthProgress by animateFloatAsState(
        if (phase == SlateSubmitPhase.IDLE) 1f else 0f, SlateSprings.Morph, label = "button width",
    )
    val background by animateColorAsState(
        if (success) palette.positive else if (clickable || loading) palette.buttonBg
        else palette.buttonBg.copy(alpha = .42f),
        tween(150), label = "button color",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = animateFloatAsState(if (pressed) .97f else 1f, SlateSprings.Snappy, label = "button press")
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val collapsed = 54.dp.coerceAtMost(maxWidth)
        Box(
            Modifier.size(collapsed + (maxWidth - collapsed) * widthProgress.coerceIn(0f, 1f), 54.dp)
                .graphicsLayer { scaleX = press.value; scaleY = press.value }
                .shadow(if (clickable || phase != SlateSubmitPhase.IDLE) 14.dp else 0.dp, CircleShape)
                .clip(CircleShape).background(background)
                .clickable(interactionSource = interaction, indication = null, enabled = clickable, role = Role.Button, onClick = onClick)
                .semantics {
                    when (phase) {
                        SlateSubmitPhase.LOADING -> stateDescription = "正在连接"
                        SlateSubmitPhase.SUCCESS -> stateDescription = "已登录"
                        SlateSubmitPhase.IDLE -> Unit
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (clickable) {
                val sweep = rememberInfiniteTransition(label = "button light").animateFloat(
                    -1.2f, 2.2f, infiniteRepeatable(tween(2800, delayMillis = 2200, easing = SlateEaseInOut)),
                    label = "light sweep",
                )
                Canvas(Modifier.matchParentSize()) {
                    val w = size.width / 3f
                    val x = sweep.value * (size.width + w) / 2.2f
                    drawRect(Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = .18f), Color.Transparent),
                        start = Offset(x, size.height), end = Offset(x + w, 0f),
                    ))
                }
            }
            AnimatedContent(
                phase, transitionSpec = {
                    val enter = if (targetState == SlateSubmitPhase.LOADING) {
                        fadeIn(tween(150)) + scaleIn(tween(150), initialScale = .5f)
                    } else fadeIn(tween(120))
                    val exit = if (initialState == SlateSubmitPhase.LOADING) {
                        fadeOut(tween(150)) + scaleOut(tween(150), targetScale = .5f)
                    } else fadeOut(tween(120))
                    enter togetherWith exit
                },
                label = "submit feedback",
            ) { shown ->
                when (shown) {
                    SlateSubmitPhase.IDLE -> Text(label, color = palette.buttonText,
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .35.sp,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                    SlateSubmitPhase.LOADING -> {
                        val rotation = rememberInfiniteTransition(label = "button loading").animateFloat(
                            0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "spinner rotation",
                        )
                        Canvas(Modifier.size(20.dp)) {
                            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            val inset = stroke.width / 2
                            drawCircle(Color.White.copy(alpha = .30f), radius = center.x - inset, style = stroke)
                            drawArc(Color.White, rotation.value - 90f, 84f, false, Offset(inset, inset),
                                Size(size.width - stroke.width, size.height - stroke.width), style = stroke)
                        }
                    }
                    SlateSubmitPhase.SUCCESS -> {
                        val pop = remember { Animatable(.4f) }
                        LaunchedEffect(Unit) { pop.animateTo(1.1f, SlateSprings.Snappy) }
                        Canvas(Modifier.size(24.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
                            val joint = Offset(size.width * .40f, size.height * .69f)
                            drawLine(Color.White, Offset(size.width * .21f, size.height * .50f),
                                joint, 2.8.dp.toPx(), StrokeCap.Round)
                            drawLine(Color.White, joint, Offset(size.width * .79f, size.height * .31f),
                                2.8.dp.toPx(), StrokeCap.Round)
                        }
                    }
                }
            }
        }
    }
}

enum class WeatherCondition {
    SUNNY, RAIN, FOG, SNOW, THUNDER, CLOUDY;

    companion object {
        fun fromWmoCode(weathercode: Int): WeatherCondition = when (weathercode) {
            0, 1 -> SUNNY
            45, 48 -> FOG
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> RAIN
            71, 73, 75, 77, 85, 86 -> SNOW
            95, 96, 99 -> THUNDER
            else -> CLOUDY
        }
    }
}

private data class WeatherTint(
    val familyLight: Color, val familyMid: Color, val elderLight: Color, val elderMid: Color,
    val x: Float, val y: Float, val width: Float, val height: Float, val middle: Float, val end: Float,
)

private val weatherTints = mapOf(
    WeatherCondition.SUNNY to WeatherTint(Color(0x30FBBF24), Color(0x0FF59E0B), Color(0x42FDBA74), Color(0x14D97706),
        .88f, .08f, .95f, .75f, .42f, .76f),
    WeatherCondition.RAIN to WeatherTint(Color(0x2960A5FA), Color(0x1A1E3A8A), Color(0x2693C5FD), Color(0x24334155),
        .70f, 0f, 1.10f, .85f, .45f, .80f),
    WeatherCondition.FOG to WeatherTint(Color(0x29E4E4E7), Color(0x14A1A1AA), Color(0x2EF5EEE6), Color(0x17B4A69A),
        .50f, .10f, 1.20f, .90f, .48f, .82f),
    WeatherCondition.SNOW to WeatherTint(Color(0x2EBAE6FD), Color(0x1794A3B8), Color(0x2EE0F2FE), Color(0x1AA8A29E),
        .65f, 0f, 1.15f, .85f, .48f, .80f),
    WeatherCondition.THUNDER to WeatherTint(Color(0x33818CF8), Color(0x2E1E1B4B), Color(0x2B818CF8), Color(0x29312E81),
        .78f, 0f, 1.15f, .85f, .46f, .82f),
    WeatherCondition.CLOUDY to WeatherTint(Color(0x26D4D4D8), Color(0x1271717A), Color(0x2BE7DCD2), Color(0x14948276),
        .75f, .05f, 1.10f, .80f, .48f, .80f),
)

private data class WeatherParticle(
    val x: Float, val size: Float, val delay: Float, val duration: Float, val opacity: Float, val drift: Float = 0f,
)

private val rainDrops = List(20) { i ->
    WeatherParticle((((i * 19 + 7) % 96) + 2) / 100f, 16f + (i * 7) % 18,
        (i * .19f) % 1.4f, .95f + i % 5 * .14f, .14f + i % 4 * .05f)
}
private val snowFlakes = List(22) { i ->
    WeatherParticle((((i * 23 + 5) % 94) + 3) / 100f, 2.2f + i % 4 * .9f,
        (i * .42f) % 4.5f, 4.8f + i % 5 * 1.1f, .22f + i % 4 * .1f,
        (if (i % 2 == 0) 1 else -1) * (8f + i % 3 * 6f))
}

@Composable
fun WeatherAmbientBackdrop(condition: WeatherCondition, elder: Boolean, modifier: Modifier = Modifier) {
    val palette = if (elder) ElderSlatePalette else FamilySlatePalette
    val tint = weatherTints.getValue(condition)
    val tintIn = remember(condition, elder) { Animatable(0f) }
    val time = remember(condition) { mutableFloatStateOf(0f) }
    LaunchedEffect(condition, elder) { tintIn.animateTo(1f, tween(700)) }
    LaunchedEffect(condition) {
        val durationScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (durationScale == 0f) return@LaunchedEffect
        val started = withFrameNanos { it }
        while (true) withFrameNanos { time.floatValue = (it - started) / 1_000_000_000f / durationScale }
    }
    Box(modifier.fillMaxWidth().height(440.dp).clipToBounds().drawWithCache {
        val x = tint.x * size.width
        val y = tint.y * size.height
        val radius = (size.width * tint.width).coerceAtLeast(1f)
        val verticalScale = (size.height * tint.height / radius).coerceAtLeast(.01f)
        val mid = if (elder && condition == WeatherCondition.SUNNY) .44f else tint.middle
        val end = if (elder && condition == WeatherCondition.SUNNY) .78f else tint.end
        val atmosphere = Brush.radialGradient(
            0f to if (elder) tint.elderLight else tint.familyLight,
            mid to if (elder) tint.elderMid else tint.familyMid,
            end to palette.headerBg.copy(alpha = 0f), center = Offset(x, y), radius = radius,
        )
        val veil = Brush.verticalGradient(
            0f to Color.White.copy(alpha = .065f), .48f to Color.White.copy(alpha = .02f), 1f to Color.Transparent,
        )
        val vignette = Brush.verticalGradient(
            listOf(palette.headerBg.copy(alpha = 0f), palette.headerBg.copy(alpha = .92f)),
            startY = (size.height - 112.dp.toPx()).coerceAtLeast(0f), endY = size.height.coerceAtLeast(1f),
        )
        val streak = Brush.verticalGradient(
            0f to Color.Transparent, .52f to Color(0xCCE0F2FE), 1f to Color.White.copy(alpha = .9f),
            endY = 34.dp.toPx(),
        )
        val frost = Brush.radialGradient(listOf(Color.White, Color.Transparent), radius = 1f, center = Offset.Zero)
        val solar = Brush.radialGradient(
            0f to Color(0x73FDE047), .52f to Color(0x24FB923C), .72f to Color.Transparent,
            radius = 1f, center = Offset.Zero,
        )
        val sunlight = Brush.verticalGradient(
            0f to Color(0x59FEF3C7), .5f to Color(0x1AFDE68A), 1f to Color.Transparent, endY = 288.dp.toPx(),
        )
        val flash = Brush.verticalGradient(0f to Color(0x80C7D2FE), .5f to Color(0x26BFDBFE), 1f to Color.Transparent)
        onDrawBehind {
            val seconds = time.floatValue
            val strength = tintIn.value
            fun cycle(period: Float): Float {
                val phase = (seconds % period) / period
                return SlateEaseInOut.transform(1f - kotlin.math.abs(phase * 2f - 1f))
            }
            fun haze(cx: Float, cy: Float, rx: Float, ry: Float, opacity: Float, brush: Brush = frost) {
                withTransform({ translate(cx, cy); scale(rx, ry, Offset.Zero) }) {
                    drawCircle(brush, radius = 1f, center = Offset.Zero, alpha = opacity * strength)
                }
            }
            scale(1f, verticalScale, Offset(x, y)) {
                drawRect(atmosphere, topLeft = Offset(0f, y - y / verticalScale),
                    size = Size(size.width, size.height / verticalScale), alpha = strength)
            }
            drawRect(veil)
            when (condition) {
                WeatherCondition.SUNNY -> {
                    val glow = cycle(7f)
                    val radiusPx = (112.dp.toPx() * (1f + .14f * glow))
                    haze(size.width - 72.dp.toPx(), 56.dp.toPx(), radiusPx, radiusPx, .34f + .16f * glow, solar)
                    val beam = cycle(8.5f)
                    val beamX = size.width - (144.dp.toPx() - 8.dp.toPx() * beam)
                    val beamY = -32.dp.toPx()
                    val pivot = Offset(48.dp.toPx(), 144.dp.toPx())
                    withTransform({ translate(beamX, beamY); rotate(28f, pivot) }) {
                        drawOval(sunlight, size = Size(96.dp.toPx(), 288.dp.toPx()), alpha = (.06f + .07f * beam) * strength)
                    }
                }
                WeatherCondition.RAIN, WeatherCondition.THUNDER -> {
                    val thunder = condition == WeatherCondition.THUNDER
                    if (thunder) {
                        val phase = (seconds % 6.4f) / 6.4f
                        val brightness = when (phase) {
                            in 0.72f..0.74f -> .16f * ((phase - .72f) / .02f)
                            in 0.74f..0.76f -> .16f - .13f * ((phase - .74f) / .02f)
                            in 0.76f..0.78f -> .03f + .08f * ((phase - .76f) / .02f)
                            in 0.78f..0.82f -> .11f * ((.82f - phase) / .04f)
                            else -> 0f
                        }
                        drawRect(flash, alpha = brightness * strength)
                    }
                    rainDrops.forEach { drop ->
                        if (seconds < drop.delay) return@forEach
                        val p = ((seconds - drop.delay) / (drop.duration * if (thunder) .74f else 1f)) % 1f
                        val yPos = (-36 + 456 * p).dp.toPx()
                        val xPos = size.width * drop.x - yPos * .194f
                        withTransform({ translate(xPos, yPos); rotate(11f, Offset.Zero) }) {
                            drawRect(streak, size = Size(1.dp.toPx(), drop.size.dp.toPx()),
                                alpha = drop.opacity * minOf(p * 3f, (1f - p) * 3f, 1f) * strength)
                        }
                    }
                }
                WeatherCondition.SNOW -> snowFlakes.forEach { flake ->
                    if (seconds < flake.delay) return@forEach
                    val p = ((seconds - flake.delay) / flake.duration) % 1f
                    val xPos = size.width * flake.x + (flake.drift * (1f - kotlin.math.abs(p * 2f - 1f))).dp.toPx()
                    val yPos = (-16 + 426 * p).dp.toPx()
                    val opacity = flake.opacity * minOf(p * 3f, (1f - p) * 3f, 1f)
                    val radiusPx = flake.size.dp.toPx() / 2f
                    haze(xPos, yPos, radiusPx + 3.dp.toPx(), radiusPx + 3.dp.toPx(), opacity * .65f)
                    drawCircle(Color.White, radiusPx, Offset(xPos, yPos), alpha = opacity * strength)
                }
                WeatherCondition.FOG -> {
                    val radiusX = size.width / 2 + 64.dp.toPx()
                    haze(size.width / 2 + (-40 + 76 * cycle(15f)).dp.toPx(), 81.dp.toPx(), radiusX, 43.dp.toPx(), .18f)
                    haze(size.width / 2 + (32 - 74 * cycle(19f)).dp.toPx(), 171.dp.toPx(), radiusX, 49.dp.toPx(), .15f)
                    haze(size.width / 2 + (-28 + 56 * cycle(22f)).dp.toPx(), 269.dp.toPx(), radiusX, 45.dp.toPx(), .12f)
                }
                WeatherCondition.CLOUDY -> {
                    haze(size.width - (132 - 50 * cycle(16f)).dp.toPx(), 88.dp.toPx(), 128.dp.toPx(), 64.dp.toPx(), .10f)
                    haze((110 - 44 * cycle(20f)).dp.toPx(), 152.dp.toPx(), 112.dp.toPx(), 56.dp.toPx(), .08f)
                }
            }
            drawRect(vignette)
        }
    })
}

@Composable
internal fun SlatePanelTheme(content: @Composable () -> Unit) {
    val palette = LocalSlatePalette.current
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = palette.buttonBg,
            onPrimary = palette.buttonText,
            secondary = palette.inkSoft,
            secondaryContainer = palette.subSurface,
            onSecondaryContainer = palette.ink,
            surface = palette.sheetBg,
            surfaceVariant = palette.subSurface,
            onSurface = palette.ink,
            onSurfaceVariant = palette.inkSoft,
            outline = palette.inkMute,
            outlineVariant = palette.line,
        ),
        content = content,
    )
}

@Composable
internal fun SlateHeaderScaffold(
    tablet: Boolean = false,
    header: @Composable ColumnScope.() -> Unit,
    content: @Composable () -> Unit,
) {
    val palette = LocalSlatePalette.current
    SlateSystemBars(darkStatusIcons = false)
    Column(
        Modifier
            .fillMaxSize()
            .slateHeader(palette)
            .then(if (tablet) Modifier else Modifier.statusBarsPadding()),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            content = header,
        )
        val sheetShape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            shape = sheetShape,
            color = palette.sheetBg,
            shadowElevation = 14.dp,
        ) {
            SlatePanelTheme(content)
        }
    }
}

@Composable
internal fun SlateHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    backgroundColor: Color = Color.White.copy(alpha = 0.12f),
    borderColor: Color = Color.White.copy(alpha = 0.18f),
    size: androidx.compose.ui.unit.Dp = 40.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(1.dp, borderColor, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
    }
}

@Composable
internal fun <T> SlateHeaderSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    modifier: Modifier = Modifier,
    badges: Map<T, Int> = emptyMap(),
    onSelect: (T) -> Unit,
) {
    val palette = LocalSlatePalette.current
    val selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val slide by animateFloatAsState(selectedIndex.toFloat(), SlateSprings.Snappy, label = "header segment")
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .padding(4.dp)
            .selectableGroup(),
    ) {
        val count = options.size.coerceAtLeast(1)
        val cellWidth = maxWidth / count
        Box(
            Modifier
                .width(cellWidth)
                .height(36.dp)
                .graphicsLayer { translationX = cellWidth.toPx() * slide }
                .shadow(2.dp, CircleShape)
                .background(Color.White, CircleShape)
        )
        Row(Modifier.fillMaxWidth()) {
            options.forEach { (value, label) ->
                val active = value == selected
                val badge = badges[value]?.takeIf { it > 0 }
                val textColor by animateColorAsState(
                    if (active) palette.headerBg else Color.White.copy(alpha = 0.74f),
                    tween(150),
                    label = "header seg ink",
                )
                Row(
                    Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(CircleShape)
                        .selectable(active, role = Role.Tab) { onSelect(value) }
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        color = textColor,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (badge != null) {
                        Box(
                            Modifier
                                .height(16.dp)
                                .widthIn(min = 16.dp)
                                .background(Color(0xFFF43F5E), CircleShape)
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (badge > 99) "99+" else badge.toString(),
                                color = Color.White,
                                fontSize = 9.5.sp,
                                lineHeight = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun <T> SlateSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    modifier: Modifier = Modifier,
    cornerRadius: androidx.compose.ui.unit.Dp = 14.dp,
    trackColor: Color = LocalSlatePalette.current.subSurface,
    activeColor: Color = LocalSlatePalette.current.buttonBg,
    activeInk: Color = LocalSlatePalette.current.buttonText,
    inactiveInk: Color = LocalSlatePalette.current.inkSoft,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val slide by animateFloatAsState(selectedIndex.toFloat(), SlateSprings.Snappy, label = "light segment")
    val outerShape = RoundedCornerShape(cornerRadius + 4.dp)
    val pillShape = RoundedCornerShape(cornerRadius)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(trackColor)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        val count = options.size.coerceAtLeast(1)
        val cellWidth = maxWidth / count
        Box(
            Modifier
                .width(cellWidth)
                .height(38.dp)
                .graphicsLayer { translationX = cellWidth.toPx() * slide }
                .shadow(2.dp, pillShape)
                .background(activeColor, pillShape)
        )
        Row(Modifier.fillMaxWidth()) {
            options.forEach { (value, label) ->
                val active = value == selected
                val textColor by animateColorAsState(
                    if (active) activeInk else inactiveInk,
                    tween(150),
                    label = "seg ink",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(pillShape)
                        .selectable(active, enabled = enabled, role = Role.Tab) { onSelect(value) }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = textColor,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
