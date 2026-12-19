package org.example.niannian.feature.conversation

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import org.example.niannian.ui.NianNianPrimaryButton
import org.example.niannian.ui.PaperCard
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import org.json.JSONObject

val LocalConversationVoiceFactory = staticCompositionLocalOf<(Context) -> ConversationVoice> {
    { AndroidConversationVoice(it) }
}

@Composable
fun ConversationPanel(model: ConversationModel, familyId: String, userId: String, unavailable: Boolean,
    startWithVoice: Boolean = false, handsFree: Boolean = false, onClose: (() -> Unit)? = null) {
    val state by model.state.collectAsState()
    val owner = LocalLifecycleOwner.current
    val lifecycleState by owner.lifecycle.currentStateFlow.collectAsState()
    val context = LocalContext.current
    val weatherPrefs = remember(context) { context.getSharedPreferences("home-weather", Context.MODE_PRIVATE) }
    val weatherProfile = "$userId:$familyId:$userId"
    fun updateWeatherCity() {
        model.setWeatherCity(runCatching {
            JSONObject(weatherPrefs.getString(weatherProfile, null) ?: "").optInt("id").takeIf { it > 0 }
        }.getOrNull())
    }
    val voiceFactory = LocalConversationVoiceFactory.current
    val voice = remember(context, voiceFactory) { voiceFactory(context) }
    var draft by remember(familyId, userId) { mutableStateOf("") }
    var showUsage by remember(familyId, userId) { mutableStateOf(false) }
    var permissionSession by remember(familyId, userId) { mutableStateOf<String?>(null) }
    var pendingVoiceEntry by remember(familyId, userId, startWithVoice, handsFree) { mutableStateOf(startWithVoice || handsFree) }
    fun beginVoice() {
        if (model.state.value.voiceRecovery == VoiceRecovery.CONFIRM_IDENTITY) model.confirmVoiceIdentity(handsFree)
        else model.voiceEntry(announceIdentity = true, handsFree = handsFree)
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requestedSession = permissionSession
        permissionSession = null
        if (requestedSession != null && model.state.value.id == requestedSession && model.state.value.family == familyId
            && model.state.value.user == userId && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (granted) beginVoice() else model.voicePermissionDenied()
        }
    }
    val chatScroll = rememberScrollState()
    val contentScroll = rememberScrollState()
    val screenScope = rememberCoroutineScope()
    fun requestVoice() {
        val chat = model.state.value
        if (!chat.connected || chat.family != familyId || chat.user != userId || unavailable || permissionSession != null
            || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (!chat.voiceAllowed || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            beginVoice()
        } else {
            model.interrupt()
            if (!model.state.value.connected) return
            permissionSession = chat.id
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    LaunchedEffect(state.messages) { chatScroll.animateScrollTo(chatScroll.maxValue) }
    LaunchedEffect(familyId, userId) {
        model.bind(familyId, userId)
        updateWeatherCity()
    }
    LaunchedEffect(state.family, state.user, state.connected, state.busy, state.message, unavailable, lifecycleState, pendingVoiceEntry) {
        if (!pendingVoiceEntry || unavailable || !lifecycleState.isAtLeast(Lifecycle.State.STARTED)
            || state.family != familyId || state.user != userId) return@LaunchedEffect
        val chat = model.state.value
        when {
            chat.connected -> {
                pendingVoiceEntry = false
                requestVoice()
            }
            !chat.busy -> {
                if (chat.message.isEmpty()) model.start()
                else pendingVoiceEntry = false
            }
        }
    }
    LaunchedEffect(state.recapId) { if (handsFree && state.recapId.isNotEmpty()) onClose?.invoke() }
    DisposableEffect(weatherPrefs, weatherProfile, model) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == weatherProfile) updateWeatherCity()
        }
        weatherPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { weatherPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    DisposableEffect(model, voice) {
        model.attachVoice(voice)
        onDispose { model.detachVoice(voice) }
    }
    DisposableEffect(owner, familyId, userId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { pendingVoiceEntry = false; permissionSession = null; draft = ""; model.clear() }
            if (event == Lifecycle.Event.ON_START) { model.bind(familyId, userId); updateWeatherCity() }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); permissionSession = null; draft = ""; model.clear() }
    }
    if (state.family != familyId || state.user != userId) return
    if (showUsage) ConversationUsageDialog(handsFree, state.llmMode) { showUsage = false }
    Card(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("念念 AI 陪伴", modifier = Modifier.weight(1f), fontSize = 26.sp)
                TextButton(onClick = { showUsage = true },
                    enabled = !state.busy && !state.voiceActive && permissionSession == null && !pendingVoiceEntry) {
                    Text("使用与隐私说明", fontSize = 16.sp)
                }
            }
            if (onClose != null) Control("返回", true, onClose)
            val phase = state.companionPhase
            val canSpeak = !unavailable && permissionSession == null && (state.connected || !state.busy)
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompanionAvatar(size = 136.dp, phase = phase, modifier = Modifier
                    .semantics { contentDescription = "念念 AI 陪伴形象"; stateDescription = phase.label }
                    .clickable(enabled = canSpeak && state.connected, role = Role.Button, onClickLabel = "开始说话") {
                        if (!state.recording) requestVoice()
                    })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(phase.label, fontSize = 24.sp,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Text(when {
                        state.voiceRecovery == VoiceRecovery.CONFIRM_IDENTITY -> CONVERSATION_IDENTITY + "\n" + state.message
                        state.state == "WARNING" -> state.message
                        state.recording -> "您说，我在听。"
                        state.recognizing -> state.message
                        state.speechPending -> "正在准备朗读"
                        state.speaking -> if (state.canStopByVoice) "可以说“停一下”，也可以点停止。" else "可以随时点停止。"
                        state.busy && state.connected -> state.message.ifEmpty { "正在等回复" }
                        state.busy -> "正在连接…"
                        state.message.isNotEmpty() -> state.message
                        !state.connected -> "请先连接聊天"
                        else -> "点我的形象说话"
                    }, fontSize = 18.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    when {
                        !state.connected -> model.start()
                        state.recording -> model.finishListening()
                        else -> requestVoice()
                    }
                },
                    enabled = canSpeak, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Text(when {
                        !state.connected -> if (state.id.isEmpty()) "开始聊天" else "重新连接"
                        state.recording -> "说完了"
                        state.voiceRecovery == VoiceRecovery.CONFIRM_IDENTITY -> "继续说话"
                        state.voiceRecovery == VoiceRecovery.RETRY -> "重说"
                        state.busy || state.voiceActive -> "打断并说话"
                        else -> "点击说话"
                    }, fontSize = 20.sp)
                }
                Button(onClick = { pendingVoiceEntry = false; permissionSession = null; model.interrupt() },
                    enabled = pendingVoiceEntry || permissionSession != null ||
                        (state.connected && (state.busy || state.voiceActive || state.voiceRecovery == VoiceRecovery.CONFIRM_IDENTITY)),
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("停止", fontSize = 20.sp) }
            }
            if (!state.busy && !state.voiceActive && state.message.isNotEmpty() && state.retryText.isNotEmpty() && draft.isBlank())
                Control("编辑上一条", !unavailable) {
                    draft = state.retryText
                    screenScope.launch { contentScroll.scrollTo(0) }
                }
            Column(Modifier.weight(1f).verticalScroll(contentScroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.partialTranscript.isNotEmpty()) Text("听到：${state.partialTranscript}", fontSize = 22.sp)
                OutlinedTextField(draft, { draft = it.take(2000) }, label = { Text("想和念念聊些什么？") },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 22.sp),
                    modifier = Modifier.fillMaxWidth(), enabled = !state.busy && !state.recording && !state.recognizing && !unavailable)
                Control("发送", state.connected && !state.busy && !state.recording && !state.recognizing && !unavailable && draft.isNotBlank()) {
                    if (model.input(draft)) draft = ""
                }
                Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(chatScroll),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.messages.forEach { item ->
                        Text("${if (item.fromUser) "您" else "念念 AI"}：${item.text}",
                            fontSize = if (state.slow) 28.sp else 22.sp,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        if (item.sourceLabels.isNotEmpty()) Text("来源：${item.sourceLabels.joinToString("、")}", fontSize = 16.sp)
                    }
                }
                org.example.niannian.feature.voice.LocalVoiceProfiles.current?.let {
                    org.example.niannian.feature.voice.SyncConversationVoice(it, model, familyId, userId)
                    org.example.niannian.feature.voice.VoicePicker(it, model, familyId, userId)
                }
                if (state.proactiveInvitationId.isNotBlank()) {
                    Text(state.proactiveInvitationText, fontSize = 22.sp,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Text("选择聊一会儿后才生成回答；邀请不会自动收音或朗读。", fontSize = 18.sp)
                    Control("聊一会儿", !unavailable && !state.busy) { model.respondToInvitation("ACCEPT") }
                    Control("暂时不聊", !unavailable && !state.busy) { model.respondToInvitation("DECLINE") }
                    Control("今天少打扰我", !unavailable && !state.busy) { model.respondToInvitation("PAUSE_TODAY") }
                }
                if (state.llmMode == "mock") Text("闲聊时，小念只能简单回答。", color = MaterialTheme.colorScheme.primary)
                if (state.connected && !state.voiceAllowed)
                    Text("您可以打字聊天，也可以在「我的」的「隐私与授权」里打开语音。", fontSize = 18.sp)
                if (state.connected) {
                    Control(if (state.voiceEnabled) "关闭朗读" else "开启朗读", !unavailable && state.voiceAllowed) { model.toggleSpeech() }
                    Control("再说一遍", !unavailable && !state.busy && !state.recording && !state.recognizing && state.reply.isNotEmpty()) { model.repeat() }
                    Control(if (state.slowSpeech) "恢复语速" else "说慢一点", !unavailable) { model.toggleSpeechRate() }
                }
                Control(if (state.slow) "恢复字号" else "放大文字", !state.busy) { model.slowDown() }
                Control("结束聊天", state.id.isNotEmpty() && !unavailable) { draft = ""; model.end() }
                AvatarControls()
            }
        }
    }
}

@Composable
internal fun ConversationUsageDialog(handsFree: Boolean, llmMode: String, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = PaperCard,
        shape = RoundedCornerShape(28.dp),
        title = { Text("使用说明", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("小念是您的 AI 陪伴伙伴，不会冒充真实家人。只有您同意后才能回顾会话。小念不会自动联系家人。", fontSize = 18.sp)
                Text("需要家人帮助时，点说话并说“我要向家人求助”。发送和处理结果以实际记录为准。", fontSize = 18.sp)
                Text("可以问“今天几号”“今天会下雨吗”“今天有什么安排”，再说“第一项完成了”或“第一项稍后处理”。天气使用首页选择的城市。", fontSize = 18.sp)
                Text(if (handsFree) "回答结束后可继续说话，也可以说“结束聊天”。"
                    else "点击说话后可说“再说一遍”“慢一点”“恢复语速”“停一下”或“结束聊天”。播放时可点“打断并说话”或停止。", fontSize = 18.sp)
                Text("朗读音量可用手机音量键调整。", fontSize = 18.sp)
                if (llmMode == "real") Text("想请家人核对往事或喜好，可以说“我喜欢听戏，交给家人确认”。只说“帮我记住”不会保存或分享。", fontSize = 18.sp)
                if (llmMode == "mock") Text("闲聊时，小念只能简单回答。日期、天气和提醒仍可照常查询。", fontSize = 18.sp)
                Text("已内置中文模型时，声音在本机识别。系统识别和朗读服务可能联网。应用不保存录音；控制口令直接执行，其他文字用于查询或 AI 对话。请勿说出密码或验证码。", fontSize = 18.sp)
            }
        },
        confirmButton = { NianNianPrimaryButton("我知道了", onClick = onClose) },
    )
}

@Composable private fun Control(label: String, enabled: Boolean, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        Text(label, fontSize = 20.sp)
    }
}

@Composable
fun rememberConversationVoiceInput(model: ConversationModel, familyId: String, userId: String,
    endOnDispose: Boolean = false): () -> Unit {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val currentIdentity = model.state.collectAsState().value
    val weatherPrefs = remember(context) { context.getSharedPreferences("home-weather", Context.MODE_PRIVATE) }
    val weatherProfile = "$userId:$familyId:$userId"
    fun beginVoice() {
        if (model.state.value.voiceRecovery == VoiceRecovery.CONFIRM_IDENTITY) model.confirmVoiceIdentity(false)
        else model.voiceEntry()
    }
    DisposableEffect(weatherPrefs, weatherProfile, model) {
        fun refreshWeather() {
            model.setWeatherCity(runCatching {
                JSONObject(weatherPrefs.getString(weatherProfile, null).orEmpty()).optInt("id").takeIf { it > 0 }
            }.getOrNull())
        }
        refreshWeather()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == weatherProfile) refreshWeather()
        }
        weatherPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { weatherPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val voiceFactory = LocalConversationVoiceFactory.current
    val voice = remember(context, voiceFactory) { voiceFactory(context) }
    var permissionSession by remember(familyId, userId) { mutableStateOf<String?>(null) }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requestedSession = permissionSession
        permissionSession = null
        if (requestedSession != null && model.state.value.id == requestedSession && model.state.value.family == familyId
            && model.state.value.user == userId && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (granted) beginVoice() else model.voicePermissionDenied()
        }
    }
    LaunchedEffect(model, familyId, userId, currentIdentity.family, currentIdentity.user) {
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.bind(familyId, userId)
    }
    DisposableEffect(model, voice) {
        model.attachVoice(voice)
        onDispose { model.detachVoice(voice) }
    }
    DisposableEffect(owner, model, familyId, userId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { permissionSession = null; model.clear() }
            if (event == Lifecycle.Event.ON_START) model.bind(familyId, userId)
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            permissionSession = null
            if (endOnDispose) model.leaveChat(familyId, userId) else model.clear()
        }
    }
    return {
        val current = model.state.value
        if (current.connected && current.family == familyId && current.user == userId && current.voiceAllowed &&
            permissionSession == null && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                beginVoice()
            } else {
                model.interrupt()
                permissionSession = current.id
                microphone.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}
