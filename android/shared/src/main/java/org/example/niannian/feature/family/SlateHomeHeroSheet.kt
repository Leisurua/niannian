package org.example.niannian.feature.family

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import org.example.niannian.feature.conversation.CompanionAvatar
import org.example.niannian.feature.memory.MemoryItem
import org.example.niannian.feature.memory.MemoryPhotoTile
import org.example.niannian.feature.memory.MemoryState
import org.example.niannian.feature.message.MessageState
import org.example.niannian.feature.reminder.ReminderState
import org.example.niannian.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal data class SlateHomeAction(val title: String, val detail: String, val icon: ImageVector,
    val enabled: Boolean = true, val open: () -> Unit)

private val LocalDockProgress = staticCompositionLocalOf { mutableStateOf<() -> Float>({ 0f }) }
internal val SlateDockClearance = 116.dp
internal typealias SlateHomeBehind = @Composable () -> Unit
internal typealias SlateHomePush = @Composable (SlateHomeBehind) -> Unit

@Composable
internal fun SlateHomeContainer(state: CompanionState, labels: List<String>, icons: List<ImageVector>,
    selected: Int, badges: Map<Int, Int>, onSelect: (Int) -> Unit, tablet: Boolean = false,
    hideDock: Boolean = false,
    push: SlateHomePush? = null,
    content: @Composable (CountdownStore?, LocalDate, () -> Unit) -> Unit) {
    val family = homeFamily(state)
    val context = LocalContext.current
    val store = remember(context, state.userId, family) {
        if (state.userId.isNotBlank() && family.isNotBlank()) CountdownStore(context, state.userId, family) else null
    }
    val available = store != null && !state.offline && state.error.isBlank()
    var open by rememberSaveable(state.userId, family, available) { mutableStateOf(false) }
    val today by produceState(LocalDate.now()) {
        while (true) {
            value = LocalDate.now()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val dockProgress = remember { mutableStateOf<() -> Float>({ 0f }) }
    val latest by rememberUpdatedState<@Composable () -> Unit>({
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalDockProgress provides dockProgress) {
                content(store.takeIf { available }, today) { if (available) open = true }
            }
            if (!tablet) {
                AnimatedVisibility(
                    visible = !hideDock,
                    modifier = Modifier.align(Alignment.BottomCenter).zIndex(4f).graphicsLayer {
                        val progress = dockProgress.value()
                        translationY = size.height * progress
                        alpha = 1f - progress
                    },
                    enter = fadeIn(tween(180)) + slideInVertically(
                        spring(dampingRatio = SlateSprings.Sheet.dampingRatio, stiffness = SlateSprings.Sheet.stiffness)
                    ) { it },
                    exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it },
                ) {
                    SlateFloatingDock(labels, icons, selected, badges, onSelect)
                }
            }
        }
    })
    val home = remember { movableContentOf { latest() } }
    when {
        open && available -> CompositionLocalProvider(LocalTextStyle provides TextStyle()) { CountdownPage(store, today, { open = false }, home) }
        push != null -> push(home)
        else -> home()
    }
}

@Composable
internal fun SlateHomeHeroSheet(
    state: CompanionState,
    models: HomeModels,
    owner: String,
    elderName: String,
    store: CountdownStore?,
    today: LocalDate,
    tablet: Boolean = false,
    actions: List<SlateHomeAction>,
    primary: () -> Unit,
    openAppearance: () -> Unit,
    openCountdown: () -> Unit,
    openMessages: () -> Unit,
    openPhotos: () -> Unit,
    addReminder: (() -> Unit)?,
    onExpandedChange: (Boolean) -> Unit = {},
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    val palette = LocalSlatePalette.current
    val elder = palette.elder
    val online = !state.offline && state.error.isBlank()
    val linked = online && homeFamily(state).isNotBlank()
    val reminders by models.reminders.state.collectAsState()
    val memory by models.memories.state.collectAsState()
    val messages = models.messages?.state?.collectAsState()?.value ?: MessageState()
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            kotlinx.coroutines.delay(15_000)
        }
    }
    val elderCards = if (elder) homeReminderCards(state, reminders) else emptyList()
    val todayCards = elderCards.filter {
        val time = ZonedDateTime.parse(it.time)
        time.toLocalDate() == now.atZone(time.zone).toLocalDate()
    }.sortedBy { ZonedDateTime.parse(it.time).toInstant() }
    val elderByRule = todayCards.associateBy { it.reminderId }
    val scheduledRows = homeFamilyReminderRows(state, reminders, owner)
    val localRows = todayCards.map { card ->
        FamilyReminderRow(card.reminderId, ZonedDateTime.parse(card.time).format(DateTimeFormatter.ofPattern("HH:mm")),
            card.title, card.content, card.status == "DONE")
    }
    val rows = if (elder) (scheduledRows + localRows).associateBy { it.id }.values.sortedBy { it.time }
        else scheduledRows
    val done = rows.count { it.done }
    val ratio = if (rows.isEmpty()) 0f else done.toFloat() / rows.size
    val percent = (ratio * 100).roundToInt()
    val next = if (elder) todayCards.firstOrNull { it.status !in setOf("DONE", "SKIPPED") }?.let { card ->
        val time = ZonedDateTime.parse(card.time).format(DateTimeFormatter.ofPattern("HH:mm"))
        "$time ${card.title}"
    } else homeNextFamilyReminder(state, reminders, owner)
    val nextLabel = when {
        next != null -> "下一项 · $next"
        rows.isNotEmpty() && done == rows.size -> "今天的提醒都完成啦"
        else -> "暂时没有下一项提醒"
    }
    val maySeePhotos = elder && owner == state.userId || state.permissions.any {
        it.scope == "FAMILY_MEMORY" && it.subject == owner && it.grantee == state.userId && homeConsentGranted(it)
    }
    val photos = homeMemoryItems(state, memory).filter {
        maySeePhotos && it.status == "CONFIRMED" && it.attachments.isNotEmpty() && owner.isNotBlank() && it.subject == owner
    }
    var selectedPhoto by remember(owner, state.userId, homeFamily(state)) { mutableStateOf<String?>(null) }
    val visiblePhoto = photos.firstOrNull { it.attachments.firstOrNull() == selectedPhoto }
    LaunchedEffect(visiblePhoto) { if (visiblePhoto == null) selectedPhoto = null }
    val letters = homeMessageItems(state, messages).take(4)
    val pager = rememberPagerState { 3 }
    val page = pager.currentPage
    val settledPage = pager.settledPage
    val pagerFling = PagerDefaults.flingBehavior(
        state = pager,
        snapPositionalThreshold = 0.24f,
        snapAnimationSpec = spring(dampingRatio = 0.88f, stiffness = 420f),
    )
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val statusInset = if (tablet) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val flingThreshold = with(density) { 260.dp.toPx() }
    var dockedPx by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(Float.NaN) }
    var animation by remember { mutableStateOf<Job?>(null) }
    val scrollState = rememberScrollState()

    DisposableEffect(Unit) { onDispose { onExpandedChange(false) } }

    fun settle(toExpanded: Boolean, velocity: Float = 0f) {
        val start = if (dragY.isNaN()) if (expanded) 0f else dockedPx.toFloat() else dragY
        animation?.cancel()
        expanded = toExpanded
        val end = if (toExpanded) 0f else dockedPx.toFloat()
        if (start == end) {
            dragY = Float.NaN
        } else {
            dragY = start
            animation = scope.launch {
                animate(start, end, initialVelocity = velocity, animationSpec = SlateSprings.Sheet) { y, _ ->
                    dragY = y.coerceIn(0f, dockedPx.toFloat())
                }
                dragY = Float.NaN
            }
        }
    }
    val drag = rememberDraggableState { delta ->
        val start = if (dragY.isNaN()) if (expanded) 0f else dockedPx.toFloat() else dragY
        dragY = (start + delta).coerceIn(0f, dockedPx.toFloat())
    }
    val y = { if (dragY.isNaN()) if (expanded) 0f else dockedPx.toFloat() else dragY }
    val fraction = { if (dockedPx == 0) 0f else (1f - y() / dockedPx).coerceIn(0f, 1f) }
    var weatherDetailOpen by remember { mutableStateOf(false) }
    val fullyOpen = dockedPx > 0 && y() <= .5f
    LaunchedEffect(fullyOpen, visiblePhoto, weatherDetailOpen) {
        onExpandedChange(fullyOpen || visiblePhoto != null || weatherDetailOpen)
    }
    val dock = LocalDockProgress.current
    DisposableEffect(dock) {
        dock.value = fraction
        onDispose { dock.value = { 0f } }
    }
    val sheetNestedScroll = remember(dockedPx, flingThreshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                val current = y()
                // Pulling UP while not yet fully expanded -> expand sheet first
                if (dy < 0f && current > 0f && dockedPx > 0) {
                    animation?.cancel()
                    val next = (current + dy).coerceIn(0f, dockedPx.toFloat())
                    val consumed = next - current
                    dragY = next
                    return Offset(0f, consumed)
                }
                // Pulling DOWN while list is at top -> collapse sheet smoothly
                if (dy > 0f && scrollState.value == 0 && current < dockedPx.toFloat() && dockedPx > 0) {
                    animation?.cancel()
                    val next = (current + dy).coerceIn(0f, dockedPx.toFloat())
                    val consumed = next - current
                    dragY = next
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!dragY.isNaN() && dockedPx > 0) {
                    val vy = available.y
                    val expandNow = when {
                        vy < -flingThreshold -> true
                        vy > flingThreshold -> false
                        else -> dragY < dockedPx * 0.56f
                    }
                    settle(expandNow, vy)
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    BackHandler(expanded && !LocalSlatePageBehind.current && !weatherDetailOpen) { settle(false) }
    if (!tablet && visiblePhoto == null && !weatherDetailOpen) SlateSystemBars(darkStatusIcons = dockedPx > 0 && y() <= .5f)

    if (visiblePhoto != null) {
        val id = visiblePhoto.attachments.first()
        LaunchedEffect(id) { models.memories.ensurePhotoPreview(id) }
        SlatePushPage("照片回忆", "", { selectedPhoto = null }) {
            MemoryPhotoTile(memory.photoPreviews[id], id in memory.loadingPhotoIds, id in memory.failedPhotoIds,
                visiblePhoto.title, height = 360.dp, modifier = Modifier.fillMaxWidth(), showLabel = false,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(visiblePhoto.title, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                HeartBurstButton()
            }
            Text(visiblePhoto.content, color = palette.inkSoft)
            SlateHomePill("查看相册") { selectedPhoto = null; openPhotos() }
        }
        return
    }
    CompositionLocalProvider(LocalTextStyle provides TextStyle()) {
        HomeWeatherContent(
            profile = "${state.userId}:${homeFamily(state)}:$owner",
            online = online,
            onDetailVisibleChange = { weatherDetailOpen = it },
        ) { city, weather, scene, loading, openWeather ->
            BoxWithConstraints(Modifier.fillMaxSize().slateHeader(palette)) {
                val maxDockPx = with(density) { (maxHeight - 148.dp).coerceAtLeast(0.dp).roundToPx() }
                scene?.let { WeatherAmbientBackdrop(it, elder, Modifier.zIndex(0f)) }
                Column(Modifier.fillMaxWidth().zIndex(1f).onSizeChanged { dockedPx = minOf(it.height, maxDockPx) }
                    .graphicsLayer {
                        val progress = fraction()
                        transformOrigin = TransformOrigin(.5f, 0f)
                        scaleX = 1f - .11f * progress
                        scaleY = scaleX
                        translationY = -28.dp.toPx() * progress
                        alpha = if (progress <= .28f) 1f - progress else .72f - (progress - .28f) * (.58f / .72f)
                    }.padding(top = statusInset + 12.dp, bottom = 8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val greeting = timeGreeting(now.hour) + state.userName.takeIf { it.isNotBlank() }?.let { "，$it" }.orEmpty()
                        Text(greeting, Modifier.weight(1f), color = Color.White.copy(alpha = .80f), fontSize = 14.sp,
                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val weatherLabel = when {
                            weather != null -> "${weatherDescription(weather.code)} ${weather.temperature.roundToInt()}°C"
                            city == null -> "选个城市"
                            loading -> "看看天气"
                            else -> "天气暂不可用"
                        }
                        SlateHomePill(weatherLabel, background = Color.White.copy(alpha = .12f),
                            ink = Color.White, icon = when (weather?.condition) {
                                WeatherCondition.SUNNY -> NianNianIcons.Sun
                                WeatherCondition.RAIN, WeatherCondition.THUNDER, WeatherCondition.SNOW -> NianNianIcons.Droplet
                                else -> NianNianIcons.Cloud
                            }, outline = Color.White.copy(alpha = .20f), onClick = openWeather)
                    }
                    val metrics = when (settledPage) {
                        1 -> "今日生活提醒完成率" to if (reminders.busy && rows.isEmpty()) "同步中…" else "$percent%"
                        2 -> "家庭照片与记忆" to "${photos.size} 份照片记忆"
                        else -> if (elder) {
                            (city?.label?.substringBefore(" · ") ?: "今天的天气") to
                                (weather?.let { "${it.temperature.roundToInt()}°C ${weatherDescription(it.code)}" } ?: "选个城市看天气")
                        } else "$elderName · 今日守护进度" to when {
                            !linked || reminders.offline || owner.isBlank() -> "今天的守护"
                            reminders.busy && rows.isEmpty() -> "同步中…"
                            else -> "$done / ${rows.size} 已完成"
                        }
                    }
                    AnimatedContent(settledPage to metrics, contentKey = { it.first }, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(60.dp),
                        transitionSpec = {
                            (fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 4 })
                                .togetherWith(fadeOut(tween(140)) + slideOutVertically(tween(160)) { -it / 4 })
                        }, label = "首页指标") { (_, data) ->
                        Column {
                            Text(data.first, color = Color.White.copy(alpha = .55f), fontSize = 11.sp, maxLines = 1)
                            RollingMetric(data.second, 28.sp, Color.White)
                        }
                    }
                    val cardShape = remember { RoundedCornerShape(26.dp) }
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxWidth().height(184.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        pageSpacing = 12.dp,
                        beyondViewportPageCount = 2,
                        flingBehavior = pagerFling,
                        userScrollEnabled = !expanded,
                    ) { index ->
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            val offset = pager.currentPage - index + pager.currentPageOffsetFraction
                            val distance = abs(offset).coerceAtMost(1f)
                            scaleX = 1f - .06f * distance
                            scaleY = scaleX
                            alpha = 1f - .30f * distance
                            rotationY = offset.coerceIn(-1f, 1f) * 4.5f
                            cameraDistance = 18f * density.density
                            shape = cardShape
                            clip = true
                        }) {
                            when (index) {
                                0 -> HomePrimaryCard(elderName, nextLabel, linked, primary, openAppearance)
                                1 -> HomeProgressCard(done, rows.size, ratio, percent, nextLabel)
                                2 -> HomePhotoCard(photos.firstOrNull(), memory, models, linked) {
                                    if (photos.isEmpty()) openPhotos() else selectedPhoto = photos.first().attachments.first()
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
                        listOf("今日守护", "今日提醒", "家庭记忆").forEachIndexed { index, name ->
                            Box(Modifier.height(38.dp).clip(CircleShape).clickable(role = Role.Button,
                                onClickLabel = name) { scope.launch { pager.animateScrollToPage(index) } }
                                .padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                                Row(Modifier.background(Color.White.copy(alpha = if (page == index) .16f else 0f), CircleShape)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val width by animateDpAsState(if (page == index) 14.dp else 6.dp, label = "首页卡片指示点")
                                    Box(Modifier.size(width, 6.dp).background(Color.White.copy(alpha = if (page == index) 1f else .35f), CircleShape))
                                    if (page == index) Text(name, color = Color.White, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
                if (dockedPx > 0 || expanded) {
                    val progress = fraction()
                    val anchorRatio = 1f - progress
                    val corner = 34f * anchorRatio
                    val sheetShape = if (corner > 0.6f) RoundedCornerShape(topStart = corner.dp, topEnd = corner.dp) else RectangleShape
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(2f)
                            .graphicsLayer { translationY = y() }
                            .nestedScroll(sheetNestedScroll),
                        shape = sheetShape,
                        color = palette.sheetBg,
                        shadowElevation = if (progress < 0.96f) 14.dp else 0.dp,
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxWidth()
                                .draggable(drag, Orientation.Vertical, startDragImmediately = animation?.isActive == true,
                                    onDragStarted = { animation?.cancel() },
                                    onDragStopped = { velocity ->
                                        settle(when {
                                            velocity < -flingThreshold -> true
                                            velocity > flingThreshold -> false
                                            else -> y() < dockedPx * .56f
                                        }, velocity)
                                    })
                                .padding(start = 24.dp, end = 24.dp, top = 12.dp + statusInset * progress, bottom = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(44.dp, 5.dp).background(palette.line, CircleShape))
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(when (settledPage) {
                                        1 -> "今日提醒清单"
                                        2 -> "家庭照片与记忆"
                                        else -> if (elder) "今天想做什么？" else "家庭守护"
                                    }, Modifier.weight(1f), color = palette.ink, fontSize = if (elder) 18.sp else 16.sp,
                                        fontWeight = FontWeight.Bold)
                                    SlateHomePill(if (expanded) "收起" else "上推全屏", onClick = { settle(!expanded) })
                                }
                            }
                            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scrollState)
                                .navigationBarsPadding()
                                .padding(start = 24.dp, end = 24.dp, bottom = if (tablet || expanded) 36.dp else SlateDockClearance),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (store != null) CountdownStrip(store.featured, today, onClick = openCountdown)
                                actions.chunked(2).forEach { pair ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        pair.forEach { action -> HomeMicroCard(action, Modifier.weight(1f)) }
                                        
                                    }
                                }
                                AnimatedContent(settledPage, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                                    label = "首页内容") { current ->
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    when (current) {
                                        0 -> {
                                            HomeSectionHeading("最近家人留言", "看全部", openMessages.takeIf { linked && models.messages != null })
                                            if (letters.isEmpty()) HomeEmptyLine(if (linked) "还没有留言。想家人了，就留句话吧。" else "连上家庭后，就能在这里看到家人的留言。")
                                            letters.forEach { letter ->
                                                val name = if (letter.outgoing) "我" else
                                                    state.members.firstOrNull { it.userId == letter.senderId }?.name?.ifBlank { "家人" } ?: "家人"
                                                HomeListLine(name, letter.text, when {
                                                    letter.outgoing -> homeReceiptLabel(letter)
                                                    letter.isUnreadIncoming -> "未读"
                                                    else -> "已读"
                                                }, openMessages)
                                            }
                                        }
                                        1 -> {
                                            HomeSectionHeading("今天的提醒", "加提醒", addReminder)
                                            if (rows.isEmpty()) HomeEmptyLine("今天还没有提醒。")
                                            rows.forEach { row ->
                                                val card = elderByRule[row.id]
                                                val canCheck = card != null && card.due && !card.pending &&
                                                    !reminders.busy && card.status !in setOf("DONE", "SKIPPED")
                                                HomeListLine("${row.time}  ${row.title}", row.detail, when {
                                                    row.done -> "已完成"
                                                    canCheck -> "打卡"
                                                    card?.status == "SKIPPED" -> "已跳过"
                                                    else -> "等反馈"
                                                }, if (canCheck) ({ models.reminders.feedback(card.key, "DONE") }) else null) {
                                                    if (elder) RadioButton(row.done, onClick = null, enabled = canCheck || row.done)
                                                }
                                                if (canCheck) key(card.key) {
                                                    org.example.niannian.feature.reminder.SnoozeRulerPicker(true) {
                                                        models.reminders.feedback(card.key, "LATER", laterAt = it)
                                                    }
                                                }
                                            }
                                        }
                                        else -> {
                                            HomeSectionHeading("家庭照片", "看相册", openPhotos.takeIf { linked })
                                            if (photos.isEmpty()) HomeEmptyLine("还没有家庭照片。把喜欢的那一刻留在这里吧。")
                                            photos.take(4).forEach { photo ->
                                                HomeListLine(photo.title, photo.content, "看照片", { selectedPhoto = photo.attachments.first() }) {
                                                val id = photo.attachments.first()
                                                LaunchedEffect(id, models.memories) { models.memories.ensurePhotoPreview(id) }
                                                MemoryPhotoTile(memory.photoPreviews[id], id in memory.loadingPhotoIds,
                                                    id in memory.failedPhotoIds, photo.title, height = 52.dp,
                                                    modifier = Modifier.width(52.dp), showLabel = false)
                                            }
                                            }
                                        }
                                    }
                                }
                            }
                                extra()
                            }
                        }
                    }
                }
            }
        }
    }

}

@Composable
internal fun SlateHomePill(label: String, enabled: Boolean = true,
    background: Color = LocalSlatePalette.current.subSurface, ink: Color = LocalSlatePalette.current.inkSoft,
    icon: ImageVector? = null, outline: Color? = null, onClick: () -> Unit) {
    Row(Modifier.heightIn(min = if (LocalSlatePalette.current.elder) 48.dp else 36.dp).clip(CircleShape).background(background.copy(alpha = if (enabled) background.alpha else .35f))
        .then(if (outline != null) Modifier.border(1.dp, outline, CircleShape) else Modifier)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 11.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(14.dp), tint = ink) }
        Text(label, color = ink.copy(alpha = if (enabled) ink.alpha else .62f), fontSize = 12.sp,
            maxLines = 1, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HomePrimaryCard(elderName: String, next: String, linked: Boolean, primary: () -> Unit, appearance: () -> Unit) {
    val palette = LocalSlatePalette.current
    Column(Modifier.fillMaxSize().background(palette.heroCardBrush).padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(if (palette.elder) "AI 陪伴助手" else "念念守护",
                    Modifier.background(Color.Black.copy(alpha = .10f), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
                    color = palette.heroCardInk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(if (palette.elder) "小念在身边" else "$elderName · 今日守护", color = palette.heroCardInk,
                    fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (palette.elder) "非真实家人 · 点按就能聊" else if (linked) "看看家里今天的安排" else "和家人连起来，互相照应",
                    color = palette.heroCardInk.copy(alpha = .72f), fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.clip(CircleShape).clickable(enabled = linked, role = Role.Button, onClick = appearance)) {
                CompanionAvatar(62.dp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(next, Modifier.weight(1f), color = palette.heroCardInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            SlateHomePill(if (palette.elder) "跟小念说" else "发留言", enabled = linked,
                background = Color.Black, ink = Color.White,
                icon = if (palette.elder) NianNianIcons.Mic else NianNianIcons.Mail, onClick = primary)
        }
    }
}

@Composable
private fun HomeProgressCard(done: Int, total: Int, ratio: Float, percent: Int, next: String) {
    val elder = LocalSlatePalette.current.elder
    val colors = if (elder) listOf(0xFF3C2B23, 0xFF261B16, 0xFF19120F)
        else listOf(0xFF27272A, 0xFF18181B, 0xFF09090B)
    val progress by animateFloatAsState(ratio, SlateSprings.Snappy, label = "提醒进度")
    Column(Modifier.fillMaxSize().background(Brush.linearGradient(colors.map { Color(it) })).padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("今日生活提醒", Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("$done/$total", Modifier.background(Color.White.copy(alpha = .12f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 4.dp), color = Color.White, fontSize = 12.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(next, Modifier.weight(1f), color = Color.White.copy(alpha = .75f), fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$percent%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.fillMaxWidth().height(8.dp).background(Color.White.copy(alpha = .15f), CircleShape)) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight()
                    .background(if (elder) Color(0xFFF39C6B) else Color(0xFF34D399), CircleShape))
            }
        }
    }
}

@Composable
private fun HomePhotoCard(photo: MemoryItem?, memory: MemoryState, models: HomeModels, enabled: Boolean, open: () -> Unit) {
    val palette = LocalSlatePalette.current
    Box(Modifier.fillMaxSize().slateHeader(palette).clickable(enabled = enabled, role = Role.Button, onClick = open)) {
        photo?.attachments?.firstOrNull()?.let { id ->
            LaunchedEffect(id, models.memories) { models.memories.ensurePhotoPreview(id) }
            MemoryPhotoTile(memory.photoPreviews[id], id in memory.loadingPhotoIds, id in memory.failedPhotoIds,
                photo.title, height = 184.dp, modifier = Modifier.fillMaxWidth(), showLabel = false)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = .2f), Color.Black.copy(alpha = .25f), Color.Black.copy(alpha = .82f)))))
        }
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.background(Color.Black.copy(alpha = .45f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(NianNianIcons.Camera, null, Modifier.size(13.dp), tint = Color.White)
                Text(if (photo == null) "家庭相册" else "最新家庭照片", color = Color.White, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(photo?.title ?: "留住家里的小瞬间", color = Color.White, fontSize = 18.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(photo?.content ?: "家人分享的照片会放在这里。", color = Color.White.copy(alpha = .8f),
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun HomeMicroCard(action: SlateHomeAction, modifier: Modifier) {
    val palette = LocalSlatePalette.current
    Row(modifier.heightIn(min = if (palette.elder) 76.dp else 68.dp).clip(RoundedCornerShape(16.dp)).background(palette.subSurface)
        .clickable(enabled = action.enabled, role = Role.Button, onClick = action.open)
        .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(action.icon, null, Modifier.size(14.dp), tint = palette.accent)
                Text(action.title, color = palette.ink, fontSize = if (palette.elder) 15.sp else 14.sp, fontWeight = FontWeight.Bold)
            }
            Text(action.detail, color = palette.inkSoft, fontSize = if (palette.elder) 13.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(NianNianIcons.ChevronRight, null, Modifier.size(12.dp), tint = palette.inkMute)
    }
}

@Composable
private fun HomeSectionHeading(title: String, action: String, open: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = LocalSlatePalette.current.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (open != null) SlateHomePill(action, onClick = open)
    }
}

@Composable
private fun HomeEmptyLine(text: String) {
    Text(text, Modifier.fillMaxWidth().background(LocalSlatePalette.current.subSurface, RoundedCornerShape(16.dp))
        .padding(13.dp), color = LocalSlatePalette.current.inkSoft, fontSize = 13.sp)
}

@Composable
private fun HomeListLine(title: String, detail: String, status: String, open: (() -> Unit)?,
    leading: (@Composable () -> Unit)? = null) {
    val palette = LocalSlatePalette.current
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().clip(shape).border(1.dp, palette.line, shape)
        .then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open))
        .padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            if (detail.isNotBlank()) Text(detail, color = palette.inkSoft, fontSize = 13.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        UnreadRedDot(status == "未读")
        Text(status, color = if ("已读" in status) palette.positive else palette.inkSoft, fontSize = 11.sp)
    }
}
