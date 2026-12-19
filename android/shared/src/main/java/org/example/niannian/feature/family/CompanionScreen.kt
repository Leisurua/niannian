package org.example.niannian.feature.family

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.ImeAction
import org.example.niannian.data.MIN_ACCOUNT_PASSWORD_LENGTH
import org.example.niannian.feature.conversation.*
import org.example.niannian.feature.memory.MemoryModel
import org.example.niannian.feature.message.MessageModel
import org.example.niannian.feature.notification.NotificationModel
import org.example.niannian.feature.reminder.ReminderModel
import org.example.niannian.feature.voice.LocalVoiceProfiles
import org.example.niannian.ui.*

@Composable
fun CompanionScreen(model: CompanionModel,
    reminders: ReminderModel, memories: MemoryModel, tools: ConversationToolsModel,
    conversation: ConversationModel? = null, notifications: NotificationModel? = null,
    messages: MessageModel? = null, onNotifications: () -> Unit = {}, offlineContent: @Composable () -> Unit = {},
    avatar: AvatarModel? = null, avatarGeneration: AvatarGenerationModel? = null,
    notificationSettings: @Composable () -> Unit = {}, elderDeviceSettings: @Composable (CompanionState) -> Unit = {}) {
    val account by model.state.collectAsState()
    val context = LocalContext.current
    val connected = rememberNetworkLink(context)
    val localTunnel = account.loggedIn && model.accountRepository.developerConnectionAvailable &&
        runCatching { java.net.URI(model.accountRepository.savedOrigin()).host in setOf("127.0.0.1", "localhost") }.getOrDefault(false)
    val state = if (!connected && !localTunnel) account.copy(offline = true) else account
    val preferences = remember(context) { context.getSharedPreferences("niannian-display", Context.MODE_PRIVATE) }
    var scale by remember { mutableFloatStateOf(preferences.getFloat("scale", 1f)) }
    val setScale: (Float) -> Unit = { value ->
        scale = value
        preferences.edit().putFloat("scale", value).apply()
    }
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().substringBefore('-') }
    var splashSeen by rememberSaveable { mutableStateOf(account.loggedIn) }
    var authSubmitted by remember { mutableStateOf(false) }
    LaunchedEffect(account.loggedIn, authSubmitted) {
        if (account.loggedIn) splashSeen = true
        if (authSubmitted && account.loggedIn) {
            if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f) delay(420)
            authSubmitted = false
        }
    }
    LaunchedEffect(account.busy, account.error) {
        if (!account.busy && !account.loggedIn) authSubmitted = false
    }
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    val elderNavigation = rememberSaveable(saver = ElderNavigationState.Saver) { ElderNavigationState() }
    val onNotificationsCurrent by rememberUpdatedState(onNotifications)
    val settingsCurrent by rememberUpdatedState(notificationSettings)
    val models = remember(reminders, memories, tools, conversation, notifications, messages) {
        HomeModels(reminders, memories, tools, conversation, notifications, { onNotificationsCurrent() }, messages, { settingsCurrent() })
    }
    NianNianTheme(model.elder, scale) {
        Surface(color = Paper, modifier = Modifier.fillMaxSize()) {
            AvatarHost(avatar, homeFamily(state), state.userId,
                state.loggedIn && !state.offline && state.error.isBlank(), state.busy,
                state.selfPermissions.filter { it.scope == "PORTRAIT" }.toString(), avatarGeneration) {
                CompositionLocalProvider(LocalVoiceProfiles provides model.voiceProfiles) {
                    if (!state.loggedIn || authSubmitted) {
                        if (!state.busy && !model.accountRepository.hasSession()) {
                            LaunchedEffect(Unit) { elderNavigation.select(ElderTab.TODAY) }
                        }
                        if (!authSubmitted && state.busy && model.accountRepository.hasSession()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        } else WelcomePage(model, state, splashSeen,
                            finishSplash = { splashSeen = true }, onSubmit = { authSubmitted = true },
                            accountData = { accountOpen = true })
                    } else {
                        if (model.elder) ElderDesignHome(state, model, models, elderNavigation, scale, setScale, version,
                            offlineContent, elderDeviceSettings) { accountOpen = true }
                        else FamilyDesignHome(state, model, models, version, scale, setScale) { accountOpen = true }
                    }
                    if (accountOpen) AccountPanel(model, reminders::clearAccountCache) { accountOpen = false }
                }
            }
        }
        DeletionCompletionNotice(model.accountRepository)
    }
}

@Composable
private fun rememberNetworkLink(context: Context): Boolean {
    val connectivity = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    fun connected() = connectivity?.let { manager ->
        val current = manager.getNetworkCapabilities(manager.activeNetwork)
        current?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } ?: true
    var available by remember(connectivity) { mutableStateOf(connected()) }
    DisposableEffect(connectivity) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { available = true }
            override fun onLost(network: Network) { available = connected() }
        }
        connectivity?.registerDefaultNetworkCallback(callback)
        onDispose { connectivity?.unregisterNetworkCallback(callback) }
    }
    return available
}

@Composable
internal fun HomePage(modifier: Modifier = Modifier, sidePadding: Dp = 20.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start = sidePadding, end = sidePadding, top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@Composable
private fun WelcomePage(
    model: CompanionModel,
    state: CompanionState,
    splashSeen: Boolean,
    finishSplash: () -> Unit,
    onSubmit: () -> Unit,
    accountData: () -> Unit,
) {
    var settings by remember { mutableStateOf(false) }
    var introOpen by remember { mutableStateOf(false) }
    var registering by rememberSaveable { mutableStateOf(false) }
    var username by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val palette = LocalSlatePalette.current
    val formOffset = with(LocalDensity.current) { 16.dp.roundToPx() }
    val formSpring = remember {
        spring<IntOffset>(dampingRatio = SlateSprings.Snappy.dampingRatio, stiffness = SlateSprings.Snappy.stiffness)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val panel = remember { Animatable(if (splashSeen) 1f else 0f) }
    val start = remember { Animatable(if (splashSeen) 1f else 0f) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                password = ""
                showPassword = false
                settings = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(splashSeen) {
        if (splashSeen) panel.animateTo(1f, SlateSprings.Sheet)
        else {
            launch { start.animateTo(1f, tween(950, easing = SlateEaseInOut)) }
            if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f) delay(950)
            finishSplash()
        }
    }
    SlateSystemBars(darkStatusIcons = false, darkNavigationIcons = splashSeen)

    var pairing by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    val canSubmit = (!pairing || runCatching { org.example.niannian.data.ConnectionPolicy.invitation(code) }.isSuccess) && !state.busy && !state.loggedIn && model.accountLoginAvailable &&
        username.isNotBlank() && password.isNotEmpty() && (!registering || displayName.isNotBlank())
    val submit: () -> Unit = {
        if (canSubmit) {
            onSubmit()
            model.loginAccount(username, password, displayName.takeIf { registering }, code.takeIf { pairing })
            password = ""
            showPassword = false
            focus.clearFocus()
            keyboard?.hide()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().slateHeader(palette)) {
        WelcomeSpotlight(palette.elder)
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val compact = maxHeight < 500.dp
        val headerHeight = topInset + if (compact) 76.dp else 132.dp
        val brandPadding = if (compact) 20.dp else 28.dp
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter) {
            WelcomeBrand(panel.asState(), start.asState(), splashSeen, state.busy && !state.loggedIn,
                headerHeight, topInset, brandPadding, compact, palette.elder)
        }
        if (!splashSeen) {
            Box(Modifier.matchParentSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClickLabel = "跳过开场", onClick = finishSplash))
        } else {
            val shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)
            BoxWithConstraints(
                Modifier.fillMaxSize().padding(top = headerHeight)
                    .graphicsLayer { translationY = size.height * (1f - panel.value) }
                    .shadow(20.dp, shape).clip(shape).background(palette.sheetBg)
                    .navigationBarsPadding().imePadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.widthIn(max = 496.dp).fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                        .padding(start = 28.dp, end = 28.dp, top = 28.dp, bottom = 24.dp),
                ) {
                    Column(Modifier.welcomeReveal(80, 14f)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (registering) "欢迎来到念念" else "欢迎回来", Modifier.semantics { heading() },
                            color = palette.ink, fontSize = if (model.elder) 26.sp else 24.sp,
                            lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
                        Spacer(Modifier.weight(1f))
                        if (model.accountRepository.developerConnectionAvailable && !state.loggedIn) {
                            IconButton(onClick = { focus.clearFocus(); keyboard?.hide(); settings = true }) {
                                Icon(NianNianIcons.Settings, "连接设置", Modifier.size(18.dp), tint = palette.inkSoft)
                            }
                        }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(if (registering) "建一个自己的账号，和家人常联系" else if (model.elder)
                            "登录后，看看提醒，和家人聊聊天" else "登录后，就能看到家人的提醒与回忆",
                            color = palette.inkSoft, fontSize = 12.sp, lineHeight = 18.sp)
                        Spacer(Modifier.height(16.dp))
                        WelcomeModeSwitch(registering, enabled = !state.busy && !state.loggedIn) { mode ->
                            focus.clearFocus()
                            registering = mode
                            password = ""
                            showPassword = false
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    AnimatedContent(
                        registering, transitionSpec = {
                            val direction = if (targetState) 1 else -1
                            (fadeIn(SlateSprings.Snappy) + slideInHorizontally(formSpring) { direction * formOffset })
                                .togetherWith(fadeOut(SlateSprings.Snappy) + slideOutHorizontally(formSpring) {
                                    -direction * formOffset
                                })
                        },
                        label = "account form",
                    ) { isRegistration ->
                        val enabled = !state.busy && !state.loggedIn
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (isRegistration) {
                                LoginField(displayName, { displayName = it }, "怎么称呼您", "请输入您的称呼", enabled)
                            }
                            LoginField(username, { username = it }, "账号", "请输入账号", enabled,
                                hint = if (isRegistration) "4–32 个字母、数字或下划线" else null)
                            LoginField(password, { password = it }, "密码", "请输入密码", enabled,
                                hint = if (isRegistration) "至少 $MIN_ACCOUNT_PASSWORD_LENGTH 个字符" else null,
                                password = true, visible = showPassword, toggle = { showPassword = !showPassword },
                                onDone = submit)
                        }
                    }
                    if (!state.loggedIn && state.error.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(welcomeError(state.error, registering), color = Danger, fontSize = 13.sp, lineHeight = 19.sp,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    if (state.message in listOf("已退出登录。", "这台设备已退出，其他设备是否退出还未确认。")) {
                        Spacer(Modifier.height(10.dp))
                        Text(state.message, color = palette.inkSoft, fontSize = 13.sp, lineHeight = 19.sp)
                    }
                    if (!model.accountLoginAvailable) {
                        Spacer(Modifier.height(10.dp))
                        Text("念念暂时连不上，请稍后再试。", color = Danger, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(28.dp))
                    Box(Modifier.welcomeReveal(180, 12f)) {
                        SlateMorphButton(
                            label = if (registering) "注册并进入念念" else "登录念念",
                            loading = state.busy && !state.loggedIn, success = state.loggedIn,
                            enabled = canSubmit, onClick = submit,
                        )
                    }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        WelcomeLink(if (pairing) "只用账号登录" else "有家人的配对码？") { pairing = !pairing }
                    }
                    if (pairing) {
                        BasicTextField(code, { code = it.take(512) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "家庭配对码" },
                            decorationBox = { field ->
                                Box {
                                    if (code.length <= 8) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            repeat(8) { i ->
                                                if (i == 4) Spacer(Modifier.width(6.dp))
                                                Box(Modifier.weight(1f).height(52.dp).background(palette.subSurface,
                                                    RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                                                    Text(code.getOrNull(i)?.uppercase() ?: "·", color = palette.ink, fontSize = 20.sp)
                                                }
                                            }
                                        }
                                    }
                                    Box(if (code.length <= 8) Modifier.graphicsLayer { alpha = 0f } else Modifier.padding(12.dp)) { field() }
                                }
                            })
                        Caption("登录后核对家庭信息，确认后才会加入。")
                    }
                    Spacer(Modifier.weight(1f))
                    Column(Modifier.fillMaxWidth().padding(top = 24.dp).welcomeReveal(260, 0f),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(NianNianIcons.ShieldCheck, null, Modifier.size(14.dp), tint = palette.inkMute)
                            Text("AI 陪伴助手 · 非真实家人",
                                color = palette.inkMute, fontSize = 11.sp, lineHeight = 16.sp, textAlign = TextAlign.Center)
                        }
                        if (model.elder) WelcomeLink("听一听认识念念", onClick = { introOpen = true })
                        WelcomeLink("查询账户删除进度", onClick = accountData)

                    }
                }
            }
        }
    }
    if (introOpen) ElderWelcome(readOnOpen = true) { introOpen = false }
    if (settings && model.accountRepository.developerConnectionAvailable) {
        NianNianBottomSheet("连接设置", { settings = false }) {
            var address by remember { mutableStateOf(model.accountRepository.savedOrigin()) }
            var error by remember { mutableStateOf("") }
            Field(address, { address = it; error = "" }, "服务地址")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("本机连接", Modifier.weight(1f)) {
                    address = org.example.niannian.data.ConnectionPolicy.usbOrigin(model.accountRepository.defaultOrigin)
                    error = ""
                }
                SoftButton("局域网地址", Modifier.weight(1f)) {
                    address = address.takeIf { it.startsWith("http://192.168.") || it.startsWith("http://10.") }
                        ?: "http://192.168.1.20:8000"
                    error = ""
                }
            }
            Caption("连接同一个无线网络时，请填写运行念念服务的电脑地址。")
            if (error.isNotBlank()) Text(error, color = Danger)
            NianNianPrimaryButton("保存连接设置", enabled = !state.busy && address.isNotBlank()) {
                runCatching { model.accountRepository.setDeveloperOrigin(address) }
                    .onSuccess { settings = false }
                    .onFailure { error = "无法保存连接设置，请检查地址后再试。" }
            }
        }
    }
}

@Composable
private fun WelcomeSpotlight(elder: Boolean) {
    val breathing = rememberInfiniteTransition(label = "welcome spotlight").animateFloat(
        0f, 1f, infiniteRepeatable(tween(7500, easing = SlateEaseInOut), RepeatMode.Restart), label = "spotlight",
    )
    Canvas(Modifier.fillMaxSize()) {
        val progress = breathing.value
        val pulse = 1f - kotlin.math.abs(2f * progress - 1f)
        val drift = when {
            progress < 1f / 3f -> 42f * progress
            progress < 2f / 3f -> 14f - 66f * (progress - 1f / 3f)
            else -> -8f + 24f * (progress - 2f / 3f)
        }
        val center = Offset(size.width - (104f - drift).dp.toPx(), 64.dp.toPx())
        val radius = (144f * (1f + .16f * pulse)).dp.toPx()
        val light = if (elder) Color(0x57F39C6B) else Color(0x38FFFFFF)
        drawCircle(Brush.radialGradient(0f to light, .70f to light.copy(alpha = 0f), center = center, radius = radius),
            radius, center, alpha = .22f + .14f * pulse)
    }
}

@Composable
private fun WelcomeBrand(
    panel: State<Float>,
    start: State<Float>,
    splashSeen: Boolean,
    busy: Boolean,
    headerHeight: Dp,
    topInset: Dp,
    side: Dp,
    compact: Boolean,
    elder: Boolean,
) {
    val orbIn = remember { Animatable(if (splashSeen) 1f else 0f) }
    LaunchedEffect(Unit) { orbIn.animateTo(1f, SlateSprings.Morph) }
    val insetPx = with(LocalDensity.current) { topInset.toPx() }
    val contentHeightPx = with(LocalDensity.current) { (headerHeight - topInset).toPx() }
    val sidePx = with(LocalDensity.current) { side.toPx() }
    val halfOrbPx = with(LocalDensity.current) { 30.dp.toPx() }
    val subtitle = if (elder) "柿子小念随时陪您" else "陪您记住家人的每一件小事"
    Box(
        Modifier.widthIn(max = 600.dp).fillMaxSize(),
    ) {
        val mascotAlignment = Alignment { child, space, direction ->
            val progress = panel.value
            val splashX = (space.width - child.width) / 2f
            val loginX = if (direction == LayoutDirection.Ltr) {
                space.width - sidePx - halfOrbPx - child.width / 2f
            } else {
                sidePx + halfOrbPx - child.width / 2f
            }
            val splashY = space.height / 2f - child.height - child.height * .10f
            val loginY = insetPx + contentHeightPx - child.height * (if (compact) .86f else 1.03f)
            IntOffset((splashX + (loginX - splashX) * progress).roundToInt(),
                (splashY + (loginY - splashY) * progress).roundToInt())
        }
        PersimmonCompanionOrb(size = 104.dp,
            phase = if (busy) CompanionPhase.THINKING else CompanionPhase.IDLE,
            animated = !splashSeen || busy, showRipples = !splashSeen,
            modifier = Modifier.align(mascotAlignment).graphicsLayer {
                val loginScale = 60f / 104f
                scaleX = (1f - panel.value * (1f - loginScale)) * (.45f + .55f * orbIn.value)
                scaleY = scaleX
                alpha = orbIn.value
                rotationZ = -10f * (1f - orbIn.value)
            })

        val brandAlignment = Alignment { child, space, direction ->
            val progress = panel.value
            val splashX = (space.width - child.width) / 2f
            val loginX = if (direction == LayoutDirection.Ltr) sidePx else space.width - child.width - sidePx
            val splashY = space.height / 2f
            val loginY = insetPx + contentHeightPx * if (compact) .10f else .35f
            IntOffset((splashX + (loginX - splashX) * progress).roundToInt(),
                (splashY + (loginY - splashY) * progress).roundToInt())
        }
        Column(
            Modifier.align(brandAlignment),
            horizontalAlignment = if (splashSeen) Alignment.Start else Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.clearAndSetSemantics { contentDescription = "念念"; heading() },
                    horizontalArrangement = Arrangement.spacedBy(4.2.dp)) {
                    repeat(2) { index ->
                        Text("念", Modifier.welcomeReveal(140 + index * 90, 14f, !splashSeen, SlateSprings.Gentle),
                            color = Color.White, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text("NIANNIAN", Modifier.welcomeReveal(340, 0f, !splashSeen)
                    .background(Color.White.copy(alpha = .08f), CircleShape)
                    .border(1.dp, Color.White.copy(alpha = .20f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 2.dp), color = Color.White.copy(alpha = .80f),
                    fontSize = 10.sp, lineHeight = 15.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            Text(if (splashSeen) subtitle else "每一句牵挂，都在身边",
                Modifier.welcomeReveal(380, 8f, !splashSeen, SlateSprings.Gentle),
                color = Color.White.copy(alpha = .75f), fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = .3.sp)
            if (!splashSeen) {
                Spacer(Modifier.height(32.dp))
                Canvas(Modifier.size(96.dp, 2.dp).clip(CircleShape).background(Color.White.copy(alpha = .15f))) {
                    val x = size.width * (2f * start.value - 1f)
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White, Color.Transparent),
                        startX = x, endX = x + size.width), topLeft = Offset(x, 0f), size = size)
                }
            }
        }
    }
}

@Composable
private fun Modifier.welcomeReveal(
    delayMillis: Int, shift: Float, animateIn: Boolean = true, spring: SpringSpec<Float> = SlateSprings.Snappy,
): Modifier {
    val entrance = remember { Animatable(if (animateIn) 0f else 1f) }
    LaunchedEffect(animateIn) {
        if (animateIn && (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f) delay(delayMillis.toLong())
        entrance.animateTo(1f, spring)
    }
    return graphicsLayer { alpha = entrance.value; translationY = (1f - entrance.value) * shift.dp.toPx() }
}

@Composable
private fun WelcomeModeSwitch(registering: Boolean, enabled: Boolean, onMode: (Boolean) -> Unit) {
    val palette = LocalSlatePalette.current
    val slide = animateFloatAsState(if (registering) 1f else 0f, SlateSprings.Snappy, label = "account mode")
    val pill = RoundedCornerShape(12.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().background(palette.subSurface, RoundedCornerShape(16.dp))
        .padding(4.dp).selectableGroup()) {
        val half = maxWidth / 2
        Box(Modifier.matchParentSize()) {
            Box(Modifier.width(half).fillMaxHeight().graphicsLayer { translationX = size.width * slide.value }
                .shadow(1.dp, pill).background(palette.buttonBg, pill))
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("登录账号", "新用户注册").forEachIndexed { index, title ->
                val active = (index == 1) == registering
                Box(Modifier.weight(1f).heightIn(min = 42.dp).clip(pill)
                    .selectable(selected = active, enabled = enabled, role = Role.Tab) { onMode(index == 1) }
                    .padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(title, color = if (active) palette.buttonText else palette.inkSoft,
                        fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun LoginField(
    value: String, change: (String) -> Unit, label: String, placeholder: String,
    enabled: Boolean, hint: String? = null, password: Boolean = false, visible: Boolean = false,
    toggle: () -> Unit = {}, onDone: () -> Unit = {},
) {
    val palette = LocalSlatePalette.current
    var focused by remember { mutableStateOf(false) }
    val outline by animateColorAsState(if (focused) palette.ink else palette.line, tween(150), label = "field border")
    val fill by animateColorAsState(if (focused) palette.sheetBg else palette.subSurface, tween(150), label = "field surface")
    val shape = RoundedCornerShape(16.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = palette.inkSoft, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
        BasicTextField(
            value = value, onValueChange = change, enabled = enabled, singleLine = true,
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.ink, fontSize = 14.sp,
                lineHeight = 20.sp, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(palette.ink),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false,
                keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
                imeAction = if (password) ImeAction.Done else ImeAction.Next),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
            decorationBox = { inner ->
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).background(fill, shape).border(1.dp, outline, shape)
                    .padding(start = 16.dp, end = if (password) 4.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                        if (value.isEmpty()) Text(placeholder, color = palette.inkMute, fontSize = 14.sp, lineHeight = 20.sp)
                        inner()
                    }
                    if (password) IconButton(onClick = toggle, enabled = enabled) {
                        Icon(if (visible) NianNianIcons.EyeOff else NianNianIcons.Eye,
                            if (visible) "隐藏密码" else "显示密码", Modifier.size(16.dp), tint = palette.inkMute)
                    }
                }
            },
        )
        hint?.let { Text(it, color = palette.inkSoft, fontSize = 11.sp, lineHeight = 16.sp) }
    }
}

@Composable
private fun WelcomeLink(label: String, subtle: Boolean = false, onClick: () -> Unit) {
    val palette = LocalSlatePalette.current
    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (subtle) palette.inkMute else palette.inkSoft,
            fontSize = if (subtle) 11.sp else 13.sp, lineHeight = 18.sp)
    }
}

private fun welcomeError(message: String, registering: Boolean): String {
    // The service can return arbitrary text. Present known account errors and use local copy for everything else.
    return when (message) {
        "账号应为 4 至 32 个字母、数字或下划线。", "请输入密码。", "请输入家人认识的称呼。",
        "密码至少需要 $MIN_ACCOUNT_PASSWORD_LENGTH 个字符。", "账号或密码不正确。", "账号已存在。",
        "登录已失效，请重新登录。" -> message
        else -> if (registering) "还没能建好账号，请检查填写的内容和网络后再试。"
        else "还没能登录，请检查账号、密码和网络后再试。"
    }
}
