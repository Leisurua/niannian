package org.example.niannian.feature.family

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.example.niannian.ui.*
import java.time.DayOfWeek
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private val PopularWeatherCities = listOf("上海", "北京", "杭州", "成都", "广州", "深圳")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeatherDetailPage(
    city: WeatherCity?,
    weather: HomeWeather?,
    detail: WeatherDetail?,
    sceneOverride: WeatherCondition?,
    online: Boolean,
    busy: Boolean,
    error: String,
    matches: List<WeatherCity>,
    onSearch: (String) -> Unit,
    onQuickPick: (String) -> Unit,
    onSelectCity: (WeatherCity) -> Unit,
    onRefresh: () -> Unit,
    onClearCity: () -> Unit,
    onSceneOverride: (WeatherCondition?) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val entered = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    var dragPx by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    var citySheetOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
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
    BackHandler {
        if (citySheetOpen) citySheetOpen = false else close()
    }
    SlateSystemBars(darkStatusIcons = false, darkNavigationIcons = false)

    val activeCondition = sceneOverride ?: weather?.condition ?: WeatherCondition.CLOUDY
    val glassFill = Color.White.copy(alpha = 0.14f)
    val glassBorder = Color.White.copy(alpha = 0.22f)

    Box(
        Modifier
            .fillMaxSize()
            .zIndex(20f)
            .graphicsLayer {
                translationX = size.width * (1f - entered.value) + dragPx * entered.value
            }
            .pointerInput(citySheetOpen) {
                if (citySheetOpen) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (closing || down.position.x > 48.dp.toPx()) return@awaitEachGesture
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
        WeatherSkyBackdrop(activeCondition, Modifier.fillMaxSize())

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            // Top bar: Back circle + Refresh + City selector capsule
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(glassFill)
                        .border(1.dp, glassBorder, CircleShape)
                        .clickable(role = Role.Button, onClick = close)
                        .semantics { contentDescription = "返回" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(NianNianIcons.ChevronLeft, null, Modifier.size(20.dp), tint = Color.White)
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (city != null && online) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(glassFill)
                                .border(1.dp, glassBorder, CircleShape)
                                .clickable(enabled = !busy, role = Role.Button, onClick = onRefresh)
                                .semantics { contentDescription = "刷新天气" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                NianNianIcons.RefreshCw,
                                null,
                                Modifier.size(16.dp),
                                tint = Color.White.copy(alpha = if (busy) 0.5f else 0.95f),
                            )
                        }
                    }

                    Row(
                        Modifier
                            .heightIn(min = 38.dp)
                            .clip(CircleShape)
                            .background(glassFill)
                            .border(1.dp, glassBorder, CircleShape)
                            .clickable(role = Role.Button) { citySheetOpen = true }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(NianNianIcons.MapPin, null, Modifier.size(14.dp), tint = Color.White)
                        Text(
                            if (city == null) "选择城市" else "切换城市",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Scrollable Apple Weather body
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (city == null) {
                    EmptyCityHero(
                        online = online,
                        busy = busy,
                        onOpenSearch = { citySheetOpen = true },
                        onQuickPick = onQuickPick,
                    )
                } else if (weather == null) {
                    LoadingOrErrorWeatherHero(
                        city = city,
                        online = online,
                        busy = busy,
                        error = error,
                        onRefresh = onRefresh,
                        onSwitchCity = { citySheetOpen = true },
                    )
                } else {
                    val todayDaily = detail?.daily?.firstOrNull()
                    val cityShort = city.label.substringBefore(" · ")
                    val cityRegion = city.label.substringAfter(" · ", "").takeIf { it.isNotBlank() }
                    val offset = ZoneOffset.ofTotalSeconds(weather.offset)
                    val updatedTime = weather.time.atOffset(offset).format(DateTimeFormatter.ofPattern("HH:mm"))

                    // Apple Weather Hero Header
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            cityShort,
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.3.sp,
                        )
                        if (cityRegion != null) {
                            Text(
                                "$cityRegion · 更新于 $updatedTime",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        RollingMetric(
                            text = "${weather.temperature.roundToInt()}°",
                            size = 84.sp,
                            color = Color.White,
                            weight = FontWeight.Light,
                            letterSpacing = (-2.5).sp,
                        )
                        Text(
                            weatherDescription(weather.code),
                            color = Color.White.copy(alpha = 0.94f),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (todayDaily != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "最高 ${todayDaily.tempMax.roundToInt()}°   最低 ${todayDaily.tempMin.roundToInt()}°",
                                color = Color.White.copy(alpha = 0.86f),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        val tip = weatherComfortTip(weather.code, weather.temperature, detail?.windSpeedKmh)
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(glassFill)
                                .border(1.dp, glassBorder, CircleShape)
                                .padding(horizontal = 15.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WeatherGlyph(weather.code, 18.dp)
                            Text(
                                tip,
                                color = Color.White.copy(alpha = 0.95f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                            )
                        }
                    }

                    // Hourly 24h Card
                    val hourly = detail?.hourly.orEmpty()
                    if (hourly.isNotEmpty()) {
                        WeatherGlassCard {
                            WeatherCardHeader(NianNianIcons.Clock, "24 小时逐小时预报")
                            HorizontalDivider(color = Color.White.copy(alpha = 0.14f), thickness = 0.8.dp)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                hourly.forEachIndexed { idx, point ->
                                    val label = if (idx == 0) "现在"
                                    else point.time.atOffset(offset).format(DateTimeFormatter.ofPattern("H时"))
                                    Column(
                                        Modifier.widthIn(min = 42.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            label,
                                            color = Color.White.copy(alpha = if (idx == 0) 1f else 0.82f),
                                            fontSize = 13.sp,
                                            fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                        )
                                        WeatherGlyph(point.code, 24.dp)
                                        Text(
                                            text = if (point.precipitationProbability >= 15) "${point.precipitationProbability}%" else " ",
                                            color = Color(0xFF7DD3FC),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                        Text(
                                            "${point.temperature.roundToInt()}°",
                                            color = Color.White,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 7-Day Daily Forecast Card with Apple Weather Gradient Temperature Bars
                    val daily = detail?.daily.orEmpty()
                    if (daily.isNotEmpty()) {
                        val weekMin = daily.minOf { it.tempMin }
                        val weekMax = daily.maxOf { it.tempMax }
                        WeatherGlassCard {
                            WeatherCardHeader(NianNianIcons.Calendar, "未来 7 日预报")
                            daily.forEachIndexed { idx, day ->
                                HorizontalDivider(color = Color.White.copy(alpha = 0.13f), thickness = 0.7.dp)
                                val dayLabel = if (idx == 0) "今天" else chineseWeekday(day.date.dayOfWeek)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        dayLabel,
                                        Modifier.width(44.dp),
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                    WeatherGlyph(day.code, 22.dp)
                                    Text(
                                        "${day.tempMin.roundToInt()}°",
                                        Modifier.width(34.dp),
                                        color = Color.White.copy(alpha = 0.70f),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        textAlign = TextAlign.End,
                                        maxLines = 1,
                                    )
                                    AppleTemperatureRangeBar(
                                        dayMin = day.tempMin,
                                        dayMax = day.tempMax,
                                        weekMin = weekMin,
                                        weekMax = weekMax,
                                        currentTemp = if (idx == 0) weather.temperature else null,
                                        modifier = Modifier.weight(1f).height(8.dp),
                                    )
                                    Text(
                                        "${day.tempMax.roundToInt()}°",
                                        Modifier.width(34.dp),
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.End,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    // 2x2 Comfort Detail Grid
                    val feelsLike = detail?.apparentTemperature ?: weather.temperature
                    val humidity = detail?.humidity
                    val wind = detail?.windSpeedKmh
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        WeatherMetricTile(
                            icon = NianNianIcons.Thermometer,
                            title = "体感温度",
                            value = "${feelsLike.roundToInt()}°",
                            detail = when {
                                feelsLike < weather.temperature - 1.5 -> "风吹略感偏凉，注意护颈保暖"
                                feelsLike > weather.temperature + 1.5 -> "体感偏暖，出门注意适当减衣"
                                else -> "体感与室温接近，舒适宜人"
                            },
                            modifier = Modifier.weight(1f),
                        )
                        WeatherMetricTile(
                            icon = NianNianIcons.Droplet,
                            title = "空气湿度",
                            value = humidity?.let { "$it%" } ?: "—",
                            detail = when {
                                humidity == null -> "暂未读取当前湿度"
                                humidity >= 75 -> "空气较湿润，注意地面防滑"
                                humidity <= 35 -> "空气偏干燥，多喝温水润燥"
                                else -> "湿度适中，居家体感舒爽"
                            },
                            progress = humidity?.let { it / 100f },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        WeatherMetricTile(
                            icon = NianNianIcons.Wind,
                            title = "当前风力",
                            value = wind?.let { "${it.roundToInt()} km/h" } ?: "—",
                            detail = wind?.let { beaufortDescription(it) } ?: "暂未读取当前风速",
                            modifier = Modifier.weight(1f),
                        )
                        WeatherMetricTile(
                            icon = NianNianIcons.Sun,
                            title = "穿衣与出行",
                            value = clothingHeadline(weather.code, weather.temperature),
                            detail = clothingDetail(weather.code, weather.temperature),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // Frosted City Switcher & Scene Overlay
        AnimatedVisibility(
            visible = citySheetOpen,
            enter = fadeIn(tween(180)) + slideInVertically(
                spring(dampingRatio = SlateSprings.Sheet.dampingRatio, stiffness = SlateSprings.Sheet.stiffness),
            ) { it / 5 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 5 },
            modifier = Modifier.fillMaxSize().zIndex(30f),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = { citySheetOpen = false }),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                        .background(Color(0xF2151E2B))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                        .clickable(enabled = false) {}
                        .navigationBarsPadding()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("选择天气城市", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text("城市信息仅保存在当前设备", color = Color.White.copy(alpha = 0.62f), fontSize = 12.sp)
                        }
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable { citySheetOpen = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(NianNianIcons.Close, "关闭", Modifier.size(16.dp), tint = Color.White)
                        }
                    }

                    // Search box
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                            .padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it.take(80) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                if (online && query.trim().length >= 2 && !busy) onSearch(query)
                            }),
                            decorationBox = { inner ->
                                Box(Modifier.padding(vertical = 6.dp)) {
                                    if (query.isEmpty()) Text("输入城市名或拼音，如 杭州", color = Color.White.copy(alpha = 0.45f), fontSize = 14.sp)
                                    inner()
                                }
                            },
                        )
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(if (online && query.trim().length >= 2 && !busy) Color.White else Color.White.copy(alpha = 0.25f))
                                .clickable(enabled = online && query.trim().length >= 2 && !busy) { onSearch(query) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                if (busy) "查询中" else "搜索",
                                color = if (online && query.trim().length >= 2 && !busy) Color(0xFF0F172A) else Color.White.copy(alpha = 0.6f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (error.isNotBlank()) {
                        Text(error, color = Color(0xFFFCA5A5), fontSize = 12.5.sp)
                    }

                    // Search matches
                    if (matches.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("搜索结果", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            matches.forEach { match ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable(enabled = online) {
                                            onSelectCity(match)
                                            citySheetOpen = false
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(match.label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Icon(NianNianIcons.ChevronRight, null, Modifier.size(16.dp), tint = Color.White.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }

                    // Quick pick popular cities
                    Text("常用城市", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PopularWeatherCities.forEach { cityName ->
                            val isSelected = city?.label?.startsWith(cityName) == true
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (isSelected) Color.White else Color.White.copy(alpha = 0.12f))
                                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                    .clickable(enabled = online && !busy) {
                                        onQuickPick(cityName)
                                        citySheetOpen = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    cityName,
                                    color = if (isSelected) Color(0xFF0F172A) else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    // Subtle atmospheric preview toggle (keeps existing homepage scene feature)
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                    Text("首页氛围画面（不影响实际天气读数）", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val scenes = listOf(null to "跟随天气", WeatherCondition.SUNNY to "晴光", WeatherCondition.RAIN to "细雨",
                            WeatherCondition.FOG to "薄雾", WeatherCondition.SNOW to "轻雪", WeatherCondition.THUNDER to "雷雨", WeatherCondition.CLOUDY to "多云")
                        scenes.forEach { (cond, label) ->
                            val selected = sceneOverride == cond
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) Color.White else Color.White.copy(alpha = 0.10f))
                                    .clickable { onSceneOverride(cond) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    label,
                                    color = if (selected) Color(0xFF0F172A) else Color.White.copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }

                    if (city != null) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                                .clickable {
                                    onClearCity()
                                    citySheetOpen = false
                                }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("清除当前城市", color = Color(0xFFFCA5A5), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyCityHero(
    online: Boolean,
    busy: Boolean,
    onOpenSearch: () -> Unit,
    onQuickPick: (String) -> Unit,
) {
    WeatherGlassCard(modifier = Modifier.padding(top = 28.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WeatherGlyph(1, 56.dp)
            Text("选一个关心天气的城市", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                if (online) "选好后就能看到逐小时变化、未来 7 日气温和穿衣建议。"
                else "连接网络后即可查询城市天气。",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
            if (online) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PopularWeatherCities.forEach { name ->
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.18f))
                                .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .clickable(enabled = !busy) { onQuickPick(name) }
                                .padding(horizontal = 15.dp, vertical = 9.dp),
                        ) {
                            Text(name, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(enabled = !busy, onClick = onOpenSearch)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(if (busy) "正在查询…" else "搜索其他城市", color = Color(0xFF0F172A), fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LoadingOrErrorWeatherHero(
    city: WeatherCity,
    online: Boolean,
    busy: Boolean,
    error: String,
    onRefresh: () -> Unit,
    onSwitchCity: () -> Unit,
) {
    WeatherGlassCard(modifier = Modifier.padding(top = 28.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(city.label.substringBefore(" · "), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (busy) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(32.dp))
                Text("正在获取实时天气与未来预报…", color = Color.White.copy(alpha = 0.80f), fontSize = 14.sp)
            } else {
                Text(
                    when {
                        !online -> "当前网络已断开，连上网络后即可更新天气。"
                        error.isNotBlank() -> error
                        else -> "天气数据暂时不可用。"
                    },
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (online) Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(onClick = onRefresh)
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    ) {
                        Text("重新加载", color = Color(0xFF0F172A), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.16f))
                            .clickable(onClick = onSwitchCity)
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    ) {
                        Text("切换城市", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherGlassCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.13f))
            .border(1.dp, Color.White.copy(alpha = 0.20f), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun WeatherCardHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(13.dp), tint = Color.White.copy(alpha = 0.72f))
        Text(
            title,
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
        )
    }
}

@Composable
private fun WeatherMetricTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    detail: String,
    modifier: Modifier = Modifier,
    progress: Float? = null,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .heightIn(min = 136.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.13f))
            .border(1.dp, Color.White.copy(alpha = 0.20f), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WeatherCardHeader(icon, title)
            val valueSize = when {
                value.length >= 7 -> 18.sp
                value.length >= 5 -> 20.sp
                else -> 25.sp
            }
            Text(
                value,
                color = Color.White,
                fontSize = valueSize,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (progress != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(listOf(Color(0xFF7DD3FC), Color(0xFF38BDF8))),
                                CircleShape,
                            ),
                    )
                }
            }
        }
        Text(
            detail,
            color = Color.White.copy(alpha = 0.78f),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AppleTemperatureRangeBar(
    dayMin: Double,
    dayMax: Double,
    weekMin: Double,
    weekMax: Double,
    currentTemp: Double?,
    modifier: Modifier = Modifier,
) {
    val span = (weekMax - weekMin).coerceAtLeast(1.0)
    val startFrac = ((dayMin - weekMin) / span).toFloat().coerceIn(0f, 0.94f)
    val endFrac = ((dayMax - weekMin) / span).toFloat().coerceIn((startFrac + 0.08f).coerceAtMost(1f), 1f)
    val dotFrac = currentTemp?.let { ((it - weekMin) / span).toFloat().coerceIn(startFrac, endFrac) }

    Canvas(modifier) {
        val barH = 5.dp.toPx()
        val cy = size.height / 2f
        val top = cy - barH / 2f
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.22f),
            topLeft = Offset(0f, top),
            size = Size(size.width, barH),
            cornerRadius = CornerRadius(barH / 2f),
        )
        val xStart = size.width * startFrac
        val xEnd = size.width * endFrac
        val segWidth = (xEnd - xStart).coerceAtLeast(barH)
        val spectrum = Brush.horizontalGradient(
            0f to Color(0xFF38BDF8),
            0.35f to Color(0xFF34D399),
            0.70f to Color(0xFFFBBF24),
            1f to Color(0xFFF97316),
            startX = 0f,
            endX = size.width.coerceAtLeast(1f),
        )
        drawRoundRect(
            brush = spectrum,
            topLeft = Offset(xStart, top),
            size = Size(segWidth, barH),
            cornerRadius = CornerRadius(barH / 2f),
        )
        if (dotFrac != null) {
            val dotX = (size.width * dotFrac).coerceIn(4.dp.toPx(), size.width - 4.dp.toPx())
            drawCircle(Color.Black.copy(alpha = 0.30f), radius = 5.2.dp.toPx(), center = Offset(dotX, cy))
            drawCircle(Color.White, radius = 3.8.dp.toPx(), center = Offset(dotX, cy))
        }
    }
}

@Composable
private fun WeatherGlyph(code: Int, size: Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sunny = Color(0xFFFDE047)
        val amber = Color(0xFFFBBF24)
        val cloudLight = Color.White
        val cloudSoft = Color(0xFFE2E8F0)
        val rainBlue = Color(0xFF7DD3FC)

        fun drawSun(cx: Float, cy: Float, r: Float) {
            drawCircle(sunny.copy(alpha = 0.25f), r * 1.45f, Offset(cx, cy))
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFEF08A), amber), Offset(cx, cy), r), r, Offset(cx, cy))
        }

        fun drawCloud(cx: Float, cy: Float, scale: Float, tint: Color = cloudLight) {
            val rw = 11f * scale
            val rh = 5.5f * scale
            drawCircle(tint, 4.4f * scale, Offset(cx - 2.6f * scale, cy - 1.2f * scale))
            drawCircle(tint, 5.2f * scale, Offset(cx + 1.8f * scale, cy - 2.2f * scale))
            drawRoundRect(
                color = tint,
                topLeft = Offset(cx - rw * 0.65f, cy - rh * 0.35f),
                size = Size(rw * 1.3f, rh * 0.9f),
                cornerRadius = CornerRadius(rh * 0.45f),
            )
        }

        val unit = w / 24f
        when (code) {
            0 -> drawSun(w * 0.5f, h * 0.5f, 6.2f * unit)
            1, 2 -> {
                drawSun(w * 0.62f, h * 0.36f, 4.4f * unit)
                drawCloud(w * 0.46f, h * 0.60f, unit * 0.92f, cloudLight)
            }
            3 -> {
                drawCloud(w * 0.55f, h * 0.46f, unit * 0.85f, cloudSoft.copy(alpha = 0.85f))
                drawCloud(w * 0.45f, h * 0.58f, unit * 0.95f, cloudLight)
            }
            45, 48 -> {
                drawCloud(w * 0.5f, h * 0.44f, unit * 0.9f, cloudSoft)
                repeat(2) { i ->
                    val y = h * (0.68f + i * 0.14f)
                    drawLine(
                        Color.White.copy(alpha = 0.78f),
                        Offset(w * 0.24f, y),
                        Offset(w * 0.76f, y),
                        strokeWidth = 1.8f * unit,
                        cap = StrokeCap.Round,
                    )
                }
            }
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> {
                drawCloud(w * 0.5f, h * 0.40f, unit * 0.92f, cloudLight)
                listOf(-3.5f, 0f, 3.5f).forEachIndexed { idx, dx ->
                    val x = w * 0.5f + dx * unit
                    val yTop = h * 0.63f + (idx % 2) * 1.6f * unit
                    drawLine(
                        rainBlue,
                        Offset(x, yTop),
                        Offset(x - 1.5f * unit, yTop + 4.0f * unit),
                        strokeWidth = 1.7f * unit,
                        cap = StrokeCap.Round,
                    )
                }
            }
            71, 73, 75, 77, 85, 86 -> {
                drawCloud(w * 0.5f, h * 0.40f, unit * 0.92f, cloudLight)
                listOf(-3.6f, 0f, 3.6f).forEachIndexed { idx, dx ->
                    drawCircle(
                        Color.White,
                        1.4f * unit,
                        Offset(w * 0.5f + dx * unit, h * 0.70f + (idx % 2) * 2.2f * unit),
                    )
                }
            }
            95, 96, 99 -> {
                drawCloud(w * 0.5f, h * 0.38f, unit * 0.92f, cloudSoft)
                val bolt = Path().apply {
                    moveTo(w * 0.54f, h * 0.54f)
                    lineTo(w * 0.42f, h * 0.72f)
                    lineTo(w * 0.52f, h * 0.72f)
                    lineTo(w * 0.45f, h * 0.90f)
                    lineTo(w * 0.62f, h * 0.68f)
                    lineTo(w * 0.51f, h * 0.68f)
                    close()
                }
                drawPath(bolt, amber)
            }
            else -> drawCloud(w * 0.5f, h * 0.52f, unit * 0.95f, cloudLight)
        }
    }
}

@Composable
private fun WeatherSkyBackdrop(condition: WeatherCondition, modifier: Modifier = Modifier) {
    val time = remember(condition) { mutableFloatStateOf(0f) }
    LaunchedEffect(condition) {
        val durationScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (durationScale == 0f) return@LaunchedEffect
        val started = withFrameNanos { it }
        while (true) withFrameNanos { time.floatValue = (it - started) / 1_000_000_000f / durationScale }
    }

    val skyColors = when (condition) {
        WeatherCondition.SUNNY -> listOf(Color(0xFF1565C0), Color(0xFF2E8AE6), Color(0xFF6AB8F7))
        WeatherCondition.RAIN -> listOf(Color(0xFF1A2A3B), Color(0xFF283E56), Color(0xFF3A5570))
        WeatherCondition.FOG -> listOf(Color(0xFF425164), Color(0xFF5D6E82), Color(0xFF7D8E9F))
        WeatherCondition.SNOW -> listOf(Color(0xFF253C5B), Color(0xFF406087), Color(0xFF6486AC))
        WeatherCondition.THUNDER -> listOf(Color(0xFF121633), Color(0xFF21284F), Color(0xFF333C68))
        WeatherCondition.CLOUDY -> listOf(Color(0xFF2E4563), Color(0xFF476386), Color(0xFF6885A8))
    }
    val rainSet = remember {
        List(32) { i ->
            floatArrayOf((((i * 29 + 11) % 94) + 3) / 100f, 18f + (i * 9) % 22, (i * 0.17f) % 1.3f, 0.85f + (i % 5) * 0.13f, 0.18f + (i % 4) * 0.07f)
        }
    }
    val snowSet = remember {
        List(28) { i ->
            floatArrayOf((((i * 23 + 7) % 94) + 3) / 100f, 2.5f + (i % 4) * 1.1f, (i * 0.39f) % 4.2f, 4.4f + (i % 5) * 1.0f, 0.30f + (i % 4) * 0.14f)
        }
    }

    Box(modifier.clipToBounds().drawWithCache {
        val sky = Brush.verticalGradient(skyColors)
        val solar = Brush.radialGradient(
            listOf(Color(0x88FEF08A), Color(0x33FBBF24), Color.Transparent),
            center = Offset(size.width * 0.85f, size.height * 0.08f),
            radius = size.width * 0.85f,
        )
        val sunlight = Brush.verticalGradient(
            listOf(Color(0x44FEF3C7), Color(0x14FDE68A), Color.Transparent),
            endY = size.height * 0.5f,
        )
        val frost = Brush.radialGradient(listOf(Color.White, Color.Transparent), radius = 1f, center = Offset.Zero)
        val streak = Brush.verticalGradient(
            listOf(Color.Transparent, Color(0xBBE0F2FE), Color.White.copy(alpha = 0.85f)),
            endY = 38.dp.toPx(),
        )
        val flash = Brush.verticalGradient(listOf(Color(0x70C7D2FE), Color(0x20BFDBFE), Color.Transparent))

        onDrawBehind {
            drawRect(sky)
            val s = time.floatValue
            fun cycle(period: Float): Float {
                val p = (s % period) / period
                return SlateEaseInOut.transform(1f - abs(p * 2f - 1f))
            }
            fun haze(cx: Float, cy: Float, rx: Float, ry: Float, alpha: Float) {
                withTransform({ translate(cx, cy); scale(rx, ry, Offset.Zero) }) {
                    drawCircle(frost, radius = 1f, center = Offset.Zero, alpha = alpha)
                }
            }

            when (condition) {
                WeatherCondition.SUNNY -> {
                    val glow = cycle(7.5f)
                    drawCircle(solar, size.width * (0.72f + 0.08f * glow), Offset(size.width * 0.85f, size.height * 0.08f))
                    val beamX = size.width * 0.62f
                    val beamY = -40.dp.toPx()
                    val beamPivot = Offset(60.dp.toPx(), 160.dp.toPx())
                    val beamWidth = 130.dp.toPx()
                    withTransform({ translate(beamX, beamY); rotate(26f, beamPivot) }) {
                        drawOval(sunlight, size = Size(beamWidth, size.height * 0.55f), alpha = 0.14f + 0.10f * glow)
                    }
                }
                WeatherCondition.RAIN, WeatherCondition.THUNDER -> {
                    val thunder = condition == WeatherCondition.THUNDER
                    if (thunder) {
                        val phase = (s % 6.2f) / 6.2f
                        val b = when (phase) {
                            in 0.72f..0.74f -> 0.20f * ((phase - 0.72f) / 0.02f)
                            in 0.74f..0.77f -> 0.20f - 0.16f * ((phase - 0.74f) / 0.03f)
                            in 0.77f..0.81f -> 0.12f * ((0.81f - phase) / 0.04f)
                            else -> 0f
                        }
                        if (b > 0f) drawRect(flash, alpha = b)
                    }
                    rainSet.forEach { d ->
                        if (s < d[2]) return@forEach
                        val p = ((s - d[2]) / (d[3] * if (thunder) 0.75f else 1f)) % 1f
                        val yPos = -40.dp.toPx() + (size.height + 80.dp.toPx()) * p
                        val xPos = size.width * d[0] - yPos * 0.19f
                        withTransform({ translate(xPos, yPos); rotate(11f, Offset.Zero) }) {
                            drawRect(streak, size = Size(1.1.dp.toPx(), d[1].dp.toPx()),
                                alpha = d[4] * minOf(p * 3f, (1f - p) * 3f, 1f))
                        }
                    }
                }
                WeatherCondition.SNOW -> {
                    snowSet.forEach { f ->
                        if (s < f[2]) return@forEach
                        val p = ((s - f[2]) / f[3]) % 1f
                        val xPos = size.width * f[0] + (14f * (1f - abs(p * 2f - 1f))).dp.toPx()
                        val yPos = -20.dp.toPx() + (size.height + 40.dp.toPx()) * p
                        val alpha = f[4] * minOf(p * 3f, (1f - p) * 3f, 1f)
                        val r = f[1].dp.toPx()
                        haze(xPos, yPos, r * 2.4f, r * 2.4f, alpha * 0.5f)
                        drawCircle(Color.White, r, Offset(xPos, yPos), alpha = alpha)
                    }
                }
                WeatherCondition.FOG -> {
                    val rx = size.width * 0.72f
                    haze(size.width * 0.5f + (-45 + 90 * cycle(14f)).dp.toPx(), size.height * 0.18f, rx, 56.dp.toPx(), 0.22f)
                    haze(size.width * 0.5f + (40 - 80 * cycle(18f)).dp.toPx(), size.height * 0.34f, rx, 64.dp.toPx(), 0.18f)
                    haze(size.width * 0.5f + (-30 + 60 * cycle(21f)).dp.toPx(), size.height * 0.55f, rx, 68.dp.toPx(), 0.15f)
                }
                WeatherCondition.CLOUDY -> {
                    haze(size.width * 0.78f - (48 * cycle(16f)).dp.toPx(), size.height * 0.14f, 160.dp.toPx(), 74.dp.toPx(), 0.14f)
                    haze(size.width * 0.24f + (44 * cycle(20f)).dp.toPx(), size.height * 0.24f, 140.dp.toPx(), 64.dp.toPx(), 0.11f)
                }
            }
        }
    })
}

private fun chineseWeekday(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

private fun weatherComfortTip(code: Int, temp: Double, windKmh: Double?): String = when {
    code in listOf(95, 96, 99) -> "有雷阵雨，尽量减少外出，注意关好门窗"
    code in listOf(51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82) && temp < 15.0 ->
        "小雨微凉，出门记得带伞添件薄外套"
    code in listOf(51, 53, 55, 61, 63, 65, 80, 81, 82) -> "今日有雨，路面湿滑，出门请慢步带伞"
    code in listOf(71, 73, 75, 77, 85, 86) -> "雨雪天路滑，外出注意穿防滑鞋并保暖"
    code in listOf(45, 48) -> "能见度偏低，清晨外出散步请注意来车"
    (windKmh ?: 0.0) >= 28.0 -> "今日风力较大，出门注意挡风保暖"
    temp <= 8.0 -> "气温偏凉，早晚出门记得穿上保暖外套"
    temp >= 29.0 -> "天气偏热，午后尽量阴凉休息并多喝温水"
    else -> "天气平稳舒适，很适合出门散步晒晒太阳"
}

private fun beaufortDescription(windKmh: Double): String = when {
    windKmh < 6.0 -> "1级 软风 · 微拂舒适"
    windKmh < 12.0 -> "2级 轻风 · 体感温和"
    windKmh < 20.0 -> "3级 微风 · 枝叶轻摇"
    windKmh < 29.0 -> "4级 和风 · 出门注意防风"
    else -> "5级以上 · 室外风力较明显"
}

private fun clothingHeadline(code: Int, temp: Double): String = when {
    temp <= 8.0 -> "厚外套"
    temp <= 16.0 -> "薄外套"
    temp <= 24.0 -> "长袖舒适"
    else -> "透气短袖"
}.let { base ->
    if (code in listOf(51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82, 95, 96, 99)) "$base · 备伞" else base
}

private fun clothingDetail(code: Int, temp: Double): String = when {
    code in listOf(51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82, 95, 96, 99) ->
        "带把晴雨两用伞，鞋底防滑更安心"
    temp <= 10.0 -> "早晚温差大，内搭保暖外穿防风衣"
    temp <= 18.0 -> "搭一件针织衫或风衣，方便随时增减"
    temp <= 25.0 -> "早晚加薄衫，午间阳光下暖意正好"
    else -> "选棉麻透气的浅色衣物，随身带温水"
}
