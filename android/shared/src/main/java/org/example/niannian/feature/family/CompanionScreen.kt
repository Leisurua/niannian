package org.example.niannian.feature.family

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
                    if (!state.loggedIn) {
                        if (!state.busy && !model.accountRepository.hasSession()) {
                            LaunchedEffect(Unit) { elderNavigation.select(ElderTab.TODAY) }
                        }
                        if (state.busy && model.accountRepository.hasSession()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        } else WelcomePage(model, state, version) { accountOpen = true }
                    } else {
                        if (model.elder) ElderDesignHome(state, model, models, elderNavigation, scale, setScale, version,
                            offlineContent, elderDeviceSettings) { accountOpen = true }
                        else FamilyDesignHome(state, model, models, version) { accountOpen = true }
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
internal fun HomeNavigation(labels: List<String>, icons: List<ImageVector>, selected: Int,
    badges: Map<Int, Int> = emptyMap(), select: (Int) -> Unit) {
    val family = MaterialTheme.colorScheme.primary == Sage700
    Surface(color = PaperCard) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(color = LineColor)
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .selectableGroup().padding(horizontal = 8.dp, vertical = 5.dp)) {
                labels.forEachIndexed { index, label ->
                    val active = selected == index
                    Column(Modifier.weight(1f).clip(CircleShape).selectable(active, role = Role.Tab) { select(index) }
                        .padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(56.dp, 32.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.matchParentSize().background(
                                if (!active) Color.Transparent else if (family) Sage100 else Persimmon100, CircleShape))
                            Icon(icons[index], null, Modifier.size(21.dp), tint =
                                if (!active) InkSoft else if (family) Sage700 else Persimmon700)
                            badges[index]?.takeIf { it > 0 }?.let { count ->
                                Badge(Modifier.align(Alignment.TopEnd), containerColor = Persimmon600, contentColor = Color.White) {
                                    Text(if (count > 99) "99+" else count.toString())
                                }
                            }
                        }
                        Text(label, color = if (active) Ink else InkSoft, fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomePage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@Composable
private fun WelcomePage(model: CompanionModel, state: CompanionState, version: String, accountData: () -> Unit) {
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    var settings by remember { mutableStateOf(false) }
    var introOpen by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.radialGradient(
        listOf(Color(0xFFFCE8D8), Paper), center = Offset.Unspecified))
        .safeDrawingPadding().imePadding()) {
      Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
          .padding(horizontal = 24.dp, vertical = 22.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PersimmonCompanionOrb(106.dp, animated = false)
            Text(if (model.elder) "念念" else "念念 · 家人", style = MaterialTheme.typography.displaySmall, letterSpacing = 4.sp)
            Text(if (model.elder) "每日一声暖心问候，陪您安心过好每一天" else "轻柔守护家中长辈，尊重隐私与边界",
                style = MaterialTheme.typography.bodyMedium, color = InkSoft, textAlign = TextAlign.Center)
        }
        NianNianCard(Modifier.padding(vertical = 16.dp)) { AccountLoginForm(model, state) }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(NianNianIcons.ShieldCheck, null, Modifier.size(16.dp), tint = Sage700)
                Caption("小念是 AI 陪伴助手，不会冒充真实家人")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (model.elder) TextButton(onClick = { introOpen = true }) { Text("认识念念") }
                TextButton(onClick = accountData) { Text("查询账户删除进度") }
            }
            TextButton(onClick = {
                if (model.accountRepository.developerConnectionAvailable) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    taps = if (now - lastTap > 1500) 1 else taps + 1
                    lastTap = now
                    if (taps == 5) { taps = 0; settings = true }
                }
            }) { Caption("版本 $version · 念念不忘 必有回响") }
        }
      }
    }
    if (introOpen) ElderWelcome { introOpen = false }
    if (settings) NianNianBottomSheet("开发者连接设置", { settings = false }) {
        if (model.accountRepository.developerConnectionAvailable) {
            var address by remember { mutableStateOf(model.accountRepository.savedOrigin()) }
            var error by remember { mutableStateOf("") }
            Field(address, { address = it; error = "" }, "服务地址")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("USB · 127.0.0.1", Modifier.weight(1f)) { address = "http://127.0.0.1:8000" }
                SoftButton("局域网地址", Modifier.weight(1f)) {
                    address = address.takeIf { it.startsWith("http://192.168.") || it.startsWith("http://10.") }
                        ?: "http://192.168.1.20:8000"
                    error = ""
                }
            }
            Caption("局域网连接请将地址改成运行服务的电脑 IP。")
            if (error.isNotBlank()) Text(error, color = Danger)
            NianNianPrimaryButton("保存连接设置", enabled = !state.busy && address.isNotBlank()) {
                runCatching { model.accountRepository.setDeveloperOrigin(address) }
                    .onSuccess { settings = false }
                    .onFailure { error = it.message ?: "无法保存连接设置。" }
            }
            SoftButton("先体验一下", Modifier.fillMaxWidth(), enabled = !state.busy, onClick = {
                settings = false
                model.loginDemo()
            })
            Caption("体验账号不会显示您自己的家庭资料")
        }
    }
}

@Composable
private fun AccountLoginForm(model: CompanionModel, state: CompanionState) {
    var registering by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val field = Modifier.fillMaxWidth()
    val shape = RoundedCornerShape(16.dp)
    Choices(listOf(false to "账号登录", true to "新账号注册"), registering) {
        if (!state.busy) { registering = it; password = ""; showPassword = false }
    }
    if (registering) OutlinedTextField(displayName, { displayName = it }, label = { Text("您的称呼") },
        modifier = field, shape = shape, singleLine = true, enabled = !state.busy)
    OutlinedTextField(username, { username = it }, label = { Text("登录账号") }, shape = shape,
        supportingText = if (registering) ({ Text("4–32 个字母、数字或下划线") }) else null,
        modifier = field, singleLine = true, enabled = !state.busy,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
    OutlinedTextField(password, { password = it }, label = { Text("密码") }, shape = shape,
        supportingText = if (registering) ({ Text("至少 $MIN_ACCOUNT_PASSWORD_LENGTH 个字符") }) else null,
        modifier = field, singleLine = true, enabled = !state.busy,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "隐藏" else "显示") } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    if (state.error.isNotBlank()) Text(state.error, color = Danger)
    if (state.message.isNotBlank()) Caption(state.message)
    if (!model.accountLoginAvailable) Text("念念服务暂不可用，请稍后再试。", color = Danger)
    val submitLabel = when {
        state.busy -> "正在连接…"
        registering -> "注册并登录"
        else -> "登录"
    }
    val canSubmit = !state.busy && model.accountLoginAvailable && username.isNotBlank() && password.isNotEmpty() &&
        (!registering || displayName.isNotBlank())
    val submit = {
        model.loginAccount(username, password, displayName.takeIf { registering })
        password = ""
        showPassword = false
    }
    if (model.elder) NianNianPrimaryButton(submitLabel, enabled = canSubmit, onClick = submit)
    else NianNianSageButton(submitLabel, enabled = canSubmit, onClick = submit)
}
