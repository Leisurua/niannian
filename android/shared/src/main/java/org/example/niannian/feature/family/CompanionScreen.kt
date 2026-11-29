package org.example.niannian.feature.family

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.example.niannian.feature.conversation.ConversationModel
import org.example.niannian.feature.conversation.ConversationToolsModel
import org.example.niannian.feature.memory.MemoryModel
import org.example.niannian.feature.notification.NotificationModel
import org.example.niannian.feature.reminder.ReminderModel
import org.example.niannian.ui.*

@Composable
fun CompanionScreen(model: CompanionModel, version: String, reminders: ReminderModel, memories: MemoryModel,
    tools: ConversationToolsModel, conversation: ConversationModel? = null, notifications: NotificationModel? = null,
    onNotifications: () -> Unit = {}, offlineContent: @Composable () -> Unit = {}) {
    val state by model.state.collectAsState()
    val elder = model.elder
    val models = remember(reminders, memories, tools, conversation, notifications) {
        HomeModels(reminders, memories, tools, conversation, notifications, onNotifications)
    }
    val family = homeFamily(state)
    val subjects = homeSubjects(state, elder)
    var chosen by rememberSaveable(state.userId, family) { mutableStateOf("") }
    val subject = subjects.firstOrNull { it.first == chosen } ?: subjects.firstOrNull()
    var tab by rememberSaveable(state.userId) { mutableIntStateOf(0) }
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("appearance", 0) }
    var size by remember { mutableIntStateOf(preferences.getInt("elder-text-size", 0).coerceIn(0, 2)) }
    val network = rememberNetwork() || android.net.Uri.parse(state.address).host in setOf("127.0.0.1", "localhost")
    val foreground = rememberForeground()
    val bound = BindHomeModels(state, model, models, subject?.first.orEmpty(), foreground, network)
    val available = bound && foreground && network && state.loggedIn && !state.offline && state.error.isBlank() && family.isNotBlank()
    NianNianTheme(elder, if (elder) listOf(1f, 1.15f, 1.30f)[size] else 1f) {
        Surface(Modifier.fillMaxSize(), color = Paper) {
            if (!state.loggedIn) {
                Welcome(model, state, version)
            } else {
                Column(Modifier.fillMaxSize().windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    if (!elder && available && subjects.size > 1) {
                        androidx.compose.foundation.lazy.LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(subjects.size) { index ->
                                val (id, name) = subjects[index]
                                FilterChip(subject?.first == id, { chosen = id }, { Text(name) })
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        key(state.address, state.userId, family, subject?.first, tab) {
                            if (elder) ElderHome(tab, state, model, models, version, size, { selected ->
                                size = selected
                                preferences.edit().putInt("elder-text-size", selected).apply()
                            }, available, foreground, !network || state.offline, { tab = it }, offlineContent)
                            else FamilyHome(tab, state, model, models, version, subject, available, foreground,
                                !network || state.offline, { tab = it })
                        }
                    }
                    HomeNavigation(elder, tab) { tab = it }
                }
            }
        }
    }
}

@Composable
private fun rememberForeground(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var active by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            active = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return active
}

@Composable
private fun rememberNetwork(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    var reachable by remember(manager) { mutableStateOf(manager.activeNetwork != null) }
    DisposableEffect(manager) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { reachable = true }
            override fun onLost(network: Network) { reachable = manager.activeNetwork != null }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                reachable = manager.activeNetwork != null
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        onDispose { manager.unregisterNetworkCallback(callback) }
    }
    return reachable
}

@Composable
private fun Welcome(model: CompanionModel, state: CompanionState, version: String) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(26.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        PersimmonCompanionOrb(184.dp)
        Text(if (model.elder) "念念" else "念念家人", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(10.dp))
        Text(if (model.elder) "把平常的日子，慢慢说给我听" else "让关心，轻轻落在每一天", color = InkSoft,
            textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        val action = { model.login(state.address) }
        if (model.elder) NianNianPrimaryButton(if (state.busy) "正在连接…" else "进入念念", enabled = !state.busy && !state.pendingWrite, onClick = action)
        else NianNianSageButton(if (state.busy) "正在连接…" else "进入念念 · 家人", enabled = !state.busy && !state.pendingWrite, onClick = action)
        Spacer(Modifier.height(16.dp))
        Text("小念是 AI 陪伴助手。当前版本使用演示账号。", style = MaterialTheme.typography.bodySmall,
            color = InkSoft, textAlign = TextAlign.Center)
        if (state.error.isNotBlank()) Text(state.error, color = Danger)
        if (state.message.isNotBlank()) Caption(state.message)
        VersionEntry(version, model, state)
    }
}

@Composable
internal fun VersionEntry(version: String, model: CompanionModel, state: CompanionState) {
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    var open by remember { mutableStateOf(false) }
    Text("版本 $version", Modifier.clickable {
        val now = android.os.SystemClock.elapsedRealtime()
        taps = if (now - lastTap > 1500) 1 else taps + 1
        lastTap = now
        if (taps == 5) { open = true; taps = 0 }
    }.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = InkSoft)
    if (open) NianNianBottomSheet("开发者连接设置", { open = false }) {
        var address by remember(state.address) { mutableStateOf(state.address) }
        Caption("局域网连接需将手机和电脑接入同一网络，并填写电脑的服务地址。")
        Field(address, { address = it.take(240) }, "服务器地址")
        TextButton(onClick = { address = "http://127.0.0.1:8000" }) { Text("填入 USB 隧道地址") }
        TextButton(onClick = {
            val saved = state.address.takeIf {
                val host = android.net.Uri.parse(it).host.orEmpty()
                host.startsWith("192.168.") || host.startsWith("172.") || host.startsWith("10.") && host != "10.0.2.2"
            }
            address = saved ?: "http://192.168.1.20:8000"
        }) { Text("填入局域网地址或示例") }
        NianNianPrimaryButton("连接此服务器", enabled = !state.busy && !state.pendingWrite && address.isNotBlank()) {
            model.login(address.trim())
        }
        if (state.error.isNotBlank()) Text(state.error, color = Danger)
        if (state.pendingWrite) Caption("请先确认上次操作结果，再切换服务器。")
    }
}

@Composable
internal fun HomePage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
        .padding(top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@Composable
private fun HomeNavigation(elder: Boolean, tab: Int, select: (Int) -> Unit) {
    val items: List<Pair<String, ImageVector>> = if (elder) listOf(
        "今日" to NianNianIcons.Sun, "聊聊" to NianNianIcons.MessageCircle,
        "记忆" to NianNianIcons.HeartOutline, "我的" to NianNianIcons.Settings
    ) else listOf(
        "守护" to NianNianIcons.ShieldCheck, "提醒" to NianNianIcons.Check,
        "记忆通知" to NianNianIcons.MessageCircle, "家庭" to NianNianIcons.HeartHandshake
    )
    NavigationBar(containerColor = Paper, tonalElevation = 0.dp) {
        items.forEachIndexed { index, (label, icon) ->
            NavigationBarItem(selected = index == tab, onClick = { select(index) },
                icon = { Icon(icon, contentDescription = null) }, label = { Text(label, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = if (elder) Persimmon100 else Sage100,
                    selectedIconColor = if (elder) Persimmon700 else Sage700, selectedTextColor = Ink,
                    unselectedTextColor = InkSoft, unselectedIconColor = InkSoft))
        }
    }
}
