package org.example.niannian.feature.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import org.example.niannian.feature.conversation.AndroidConversationVoice
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import org.example.niannian.feature.family.Member
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.feature.conversation.ConversationModel
import org.example.niannian.ui.*

private val statuses = mapOf("UPLOADING" to "等待录音上传", "PENDING" to "等待本人授权", "QUEUED" to "等待制作",
    "GENERATING" to "正在制作", "READY" to "等待本人试听确认", "ACTIVE" to "已启用", "FAILED" to "制作失败",
    "REVOKED" to "已撤回", "DELETED" to "已删除")
private val voiceErrors = mapOf("VOICE_SAMPLE_REJECTED" to "云端未通过录音审核，请重新录制清晰的单人语音。",
    "VOICE_SAMPLE_CHANGED" to "录音与本人授权的样本不一致，请重新录制和授权。",
    "VOICE_PROVIDER_UNAVAILABLE" to "云端声音服务暂不可用，请稍后重新制作。",
    "VOICE_NOT_CONFIGURED" to "云端声音服务尚未配置，请联系管理员。",
    "VOICE_GENERATION_FAILED" to "未完成制作，请重新录音或联系管理员。",
    "VOICE_CLEANUP_PENDING" to "声音已停用，清理尚未完成。")

@Composable
fun FamilyVoicesPanel(model: VoiceProfilesModel, family: String, user: String, members: List<Member>) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val recorder = remember(context) { VoiceRecorder(context.applicationContext) }
    val player = remember { PcmPlayer() }
    var recording by remember { mutableStateOf(false) }
    var bytes by remember(family, user) { mutableStateOf<ByteArray?>(null) }
    var owner by remember(family, user) { mutableStateOf(user) }
    var name by remember(family, user) { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf<Pair<FamilyVoice, String>?>(null) }
    var audioTask by remember { mutableStateOf<Job?>(null) }
    var finishing by remember { mutableStateOf<Job?>(null) }
    fun startRecording() {
        runCatching { audioTask?.cancel(); player.stop(); bytes = null; recorder.start(); recording = true; message = "请自然朗读约15–20秒，最长60秒。" }
            .onFailure { message = "麦克风不可用，请检查权限或重试。" }
    }
    fun stopRecording() {
        recording = false
        finishing = scope.launch {
            try {
                bytes = withContext(Dispatchers.IO) { recorder.finish() }
                message = "这段录音还在这台设备上，请先试听。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "请至少录制10秒清晰语音。" }
            finally { finishing = null }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startRecording()
        else message = "请先允许使用麦克风，再开始录音。"
    }
    fun preview(load: suspend () -> ByteArray) {
        audioTask?.cancel(); player.stop()
        audioTask = scope.launch {
            try {
                val pcm = VoiceRecorder.pcm(load())
                player.playPreview(pcm, { message = "试听结束。" }, { message = it })
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { player.stop(); message = "试听不可用，请刷新声音状态。" }
        }
    }
    LaunchedEffect(family, user) { model.bind(family, user, false) }
    val processing = state.voices.any { it.status in setOf("QUEUED", "GENERATING") }
    LaunchedEffect(lifecycle, family, user, processing) {
        if (processing) lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) { delay(3000); model.refresh(false) }
        }
    }
    LaunchedEffect(recording) { if (recording) { delay(60000); if (recording) stopRecording() } }
    DisposableEffect(lifecycle, family, user) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) {
            finishing?.cancel(); recorder.cancel(); recording = false; bytes = null; player.stop(); audioTask?.cancel(); confirmation = null
        } }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {
            lifecycle.lifecycle.removeObserver(observer)
            finishing?.cancel(); recorder.cancel(); recording = false; player.stop(); audioTask?.cancel(); bytes = null; confirmation = null
        }
    }
    confirmation?.let { (row, action) ->
        Confirm(when (action) {
            "approve" -> "本人授权声音制作"; "activate" -> "确认试听效果并发布"; else -> "撤回并删除声音"
        }, when (action) {
            "approve" -> "请确认录音确实是您本人，并已试听。允许将这段录音发送至阿里云百炼制作音色，供本家庭当前及以后加入的老人使用。小念会继续以 AI 陪伴伙伴的身份与长辈交流，不会冒充您。成功后删除念念侧原录音；供应商可能留存调用数据，可随时撤回。"
            "activate" -> "请确认已经试听，声音清楚且能体现您的音色。" +
                (state.maxActiveProfiles?.let { "发布后供本家庭老人选择，每个家庭可启用 ${it} 个音色。" }
                    ?: "发布后替换您的旧音色，供本家庭老人选择。")
            else -> "立即停止使用该声音，并清理录音、试听与供应商音色。供应商副本的删除进度以服务记录为准。"
        }, close = { confirmation = null }, label = if (action == "delete") "确认撤回并删除" else "本人确认") {
            model.command(row, action)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("录制和管理音色", style = MaterialTheme.typography.titleLarge)
        if (state.available == false) Text("现在还不能制作家人的声音。")
        Text("允许协助家人录音，声音本人必须登录授权并试听确认。只录本人单独说话，不含背景音乐；请勿朗读隐私信息。")
        Text("朗读参考：你好，我是你的家人。今天过得怎么样？记得按时吃饭，也要喝些温水。有空的时候，我们一起聊聊最近的生活。")
        members.filter { it.status == "ACTIVE" }.forEach { member ->
            TextButton(enabled = !recording && !state.busy, onClick = { owner = member.userId; name = member.name }) {
                if (owner == member.userId) {
                    Icon(NianNianIcons.Check, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(member.name + if (member.userId == user) "（本人）" else "（帮忙录音）")
            }
        }
        OutlinedTextField(name, { name = it.take(50) }, label = { Text("音色显示名称") }, enabled = !state.busy && !recording)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !state.busy && finishing == null, onClick = {
                if (recording) stopRecording()
                else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
                else permission.launch(Manifest.permission.RECORD_AUDIO)
            }) { Text(if (recording) "录完了" else "开始／重新录音") }
            TextButton(onClick = { audioTask?.cancel(); player.stop() }) { Text("停止试听") }
        }
        bytes?.let { sample ->
            Button(enabled = !recording, onClick = { preview { sample } }) { Text("试听刚录的声音") }
            Button(enabled = !state.busy && !recording && name.isNotBlank(), onClick = {
                audioTask?.cancel(); player.stop()
                model.upload(owner, name, sample) { bytes = null; message = "录音已上传，等待声音本人确认。" }
            }) { Text("私密上传，等待声音本人确认") }
        }
        Button(enabled = !state.busy, onClick = { model.refresh(false) }) { Text(if (state.busy) "正在处理…" else "刷新制作状态") }
        if (message.isNotBlank()) Text(message)
        if (state.message.isNotBlank()) Text("声音操作暂未完成，请稍后再试。")
        state.voices.forEach { row ->
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = LocalSlatePalette.current.subSurface)) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(row.name + " · " + (statuses[row.status] ?: "等待查看"))
                voiceErrors[row.errorCode]?.let { Text(it) }
                if (row.status == "PENDING" && row.sampleAvailable) Button(enabled = !recording, onClick = { preview { model.audio(row, true) } }) { Text("试听原录音") }
                if (row.previewAvailable) Button(enabled = !recording, onClick = { preview { model.audio(row, false) } }) { Text("试听合成声音") }
                if (row.owner == user) {
                    if (row.status == "PENDING" && row.sampleAvailable) Button(enabled = !state.busy && state.available == true, onClick = { confirmation = row to "approve" }) { Text("本人授权云端制作") }
                    if (row.status == "READY" && row.previewAvailable) Button(enabled = !state.busy, onClick = { confirmation = row to "activate" }) { Text("满意，允许家人使用") }
                    if (row.status !in listOf("DELETED", "REVOKED")) TextButton(enabled = !state.busy, onClick = { confirmation = row to "delete" }) { Text("撤回／删除") }
                } else if (row.creator == user && row.status in listOf("UPLOADING", "PENDING")) {
                    TextButton(enabled = !state.busy, onClick = { confirmation = row to "delete" }) { Text("删除代录") }
                }
            } }
        }
    }
}

@Composable
internal fun SyncConversationVoice(model: VoiceProfilesModel, conversation: ConversationModel, family: String, user: String) {
    val state by model.state.collectAsState()
    val chat by conversation.state.collectAsState()
    val matching = chat.family == family && chat.user == user && !chat.legacyProtocol
    LaunchedEffect(family, user) { model.bind(family, user, true) }
    LaunchedEffect(family, user, state, matching) {
        val voices = model.state.value
        if (matching && voices.family == family && voices.user == user && voices.available != null && !voices.busy) {
            val chosen = voices.voices.firstOrNull { voices.cloudAllowed && it.id == voices.selected }
            if (conversation.state.value.voiceProfileId != chosen?.id) {
                conversation.selectVoice(chosen?.id, chosen?.name ?: "念念普通声音")
            }
        }
    }
}

@Composable
fun VoicePicker(model: VoiceProfilesModel, conversation: ConversationModel, family: String, user: String) {
    VoiceLibrary(model, family, user, emptyList(), true, conversation)
}

@Composable
internal fun VoiceLibrary(model: VoiceProfilesModel, family: String, user: String, members: List<Member>,
    elder: Boolean, conversation: ConversationModel?) {
    val palette = LocalSlatePalette.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { PcmPlayer() }
    var device by remember { mutableStateOf<AndroidConversationVoice?>(null) }
    var previewJob by remember { mutableStateOf<Job?>(null) }
    var playing by remember { mutableStateOf<String?>(null) }
    var approval by remember { mutableStateOf<FamilyVoice?>(null) }
    var message by remember { mutableStateOf("") }
    val chatRate = conversation?.readingRate?.collectAsState()?.value
    var localRate by remember { mutableFloatStateOf(1f) }
    val rate = chatRate ?: localRate
    var managing by remember { mutableStateOf(false) }
    val matching = state.family == family && state.user == user

    var sample by remember(family, user) { mutableStateOf<ByteArray?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    fun stop() {
        sample = null
        offset = 0f
        previewJob?.cancel()
        player.stop()
        device?.close()
        device = null
        playing = null
    }

    fun preview(row: FamilyVoice?) {
        val id = row?.id.orEmpty()
        val wasPlaying = playing == id
        stop()
        if (wasPlaying) return
        conversation?.takeIf { it.state.value.connected }?.interrupt()
        message = ""
        playing = id
        val failed: (String) -> Unit = { playing = null; message = "现在听不到声音，请稍后再试。" }
        if (row == null) {
            val voice = AndroidConversationVoice(context)
            device = voice
            voice.speakAtRate("您好，我是小念。今天也很高兴陪您说说话。", rate, {},
                { playing = null }, failed)
        } else previewJob = scope.launch {
            try {
                val pcm = VoiceRecorder.pcm(model.audio(row, false))
                sample = pcm
                player.playPreview(pcm, { playing = null; sample = null }, failed, rate)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { failed("") }
        }
    }

    LaunchedEffect(family, user, elder, managing) {
        if (!managing) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.bind(family, user, elder)
            while (isActive) {
                delay(10_000)
                model.refresh(elder)
            }
        }
    }
    DisposableEffect(lifecycle, family, user) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { stop(); approval = null }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); stop() }
    }
    approval?.let { row ->
        Confirm("允许使用这个音色？",
            "小念会把要朗读的文字发给阿里云百炼，用家人同意的音色读出来。服务方可能保留调用记录，您可以随时关闭。",
            close = { approval = null }, label = "允许并使用") {
            model.select(row.id, true) { conversation?.selectVoice(row.id, row.name) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NianNianCard(color = palette.positiveBg, cornerRadius = 20.dp) {
            Text("您听到的是 AI 朗读，小念会一直用自己的身份陪您。", color = palette.ink)
        }
        if (!managing && matching) {
            val published = state.voices.filter { it.status == "ACTIVE" }
            (listOf<FamilyVoice?>(null) + published).forEach { row ->
                val active = elder && state.selected == row?.id && (row == null || state.cloudAllowed)
                val previewing = playing == row?.id.orEmpty()
                NianNianCard(color = palette.subSurface, cornerRadius = 22.dp, spacing = 8.dp) {
                    SettingsRow(row?.name ?: "经典小念", when {
                        active -> "正在使用"
                        row == null -> "小念的默认声音"
                        else -> "家人本人已同意使用"
                    }, icon = NianNianIcons.Volume) {
                        TextButton(enabled = row == null || row.previewAvailable, onClick = { preview(row) }) {
                            Text(if (previewing) "停止" else "试听", color = palette.ink)
                        }
                    }
                    if (previewing && row == null) VoicePreviewWave()
                    if (previewing && row != null) sample?.let { pcm ->
                        ScrubWavePlayer(pcm, rate, offset) { fraction ->
                            player.stop()
                            offset = fraction
                            val start = (fraction * (pcm.size / 2 - 1)).toInt() * 2
                            player.playPreview(pcm.copyOfRange(start, pcm.size),
                                { playing = null; sample = null }, { stop(); message = "请重新试听。" }, rate)
                        }
                    }
                    if (elder && !active) SoftButton("选这个声音", enabled = !state.busy && (row == null || state.available == true),
                        color = palette.buttonBg, ink = palette.buttonText) {
                        stop()
                        if (row == null || state.cloudAllowed) model.select(row?.id, state.cloudAllowed) {
                            conversation?.selectVoice(row?.id, row?.name ?: "念念普通声音")
                        } else approval = row
                    }
                }
            }
            if (published.isEmpty() && !state.busy) Caption("家人同意并发布的音色会出现在这里。")
            if (state.message.isNotBlank()) Caption("声音没有更新成功，可以稍后再试。")
            if (message.isNotBlank()) Caption(message)
            Text("朗读语速", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth().background(palette.subSurface, RoundedCornerShape(16.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(.8f to "慢速", 1f to "自然", 1.05f to "轻快").forEach { (value, label) ->
                    val selected = rate == value
                    SoftButton(label, Modifier.weight(1f), color = if (selected) palette.buttonBg else palette.subSurface,
                        ink = if (selected) palette.buttonText else palette.inkSoft) {
                        stop()
                        if (conversation == null) localRate = value else conversation.changeReadingRate(value)
                    }
                }
            }
            if (elder && state.cloudAllowed) TextButton(enabled = !state.busy, onClick = {
                stop()
                model.select(null, false) { conversation?.selectVoice(null, "念念普通声音") }
            }) { Text("关闭家人音色朗读") }
        }
        if (members.isNotEmpty()) SoftButton(if (managing) "返回音色列表" else "录制和管理音色",
            Modifier.fillMaxWidth(), color = palette.buttonBg, ink = palette.buttonText) {
            stop()
            managing = !managing
        }
        if (managing) FamilyVoicesPanel(model, family, user, members)
    }
}

@Composable
private fun VoicePreviewWave() {
    val palette = LocalSlatePalette.current
    val wave = rememberInfiniteTransition(label = "试听波形")
    val phase by wave.animateFloat(0f, 6.283f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "波形")
    Row(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(16) { index ->
            val height = 5 + 17 * kotlin.math.abs(kotlin.math.sin(phase + index * .58f))
            Box(Modifier.weight(1f).height(height.dp).clip(CircleShape).background(palette.positive))
        }
        Text("正在试听", color = palette.inkSoft, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ScrubWavePlayer(pcm: ByteArray, rate: Float, offset: Float, seek: (Float) -> Unit) {
    val palette = org.example.niannian.ui.LocalSlatePalette.current
    val levels = remember(pcm) {
        List(56) { index ->
            val first = index * (pcm.size / 2) / 56
            val end = (index + 1) * (pcm.size / 2) / 56
            (first until end step 8).maxOfOrNull { kotlin.math.abs(pcm[it * 2 + 1].toInt()) } ?: 0
        }
    }
    val progress = remember(pcm) { androidx.compose.animation.core.Animatable(offset) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(pcm, offset, rate) {
        progress.snapTo(offset)
        progress.animateTo(1f, tween(((1f - offset) * pcm.size / 48 / rate).toInt(), easing = LinearEasing))
    }
    val position = dragging ?: progress.value
    Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            levels.forEachIndexed { i, amplitude ->
                Box(Modifier.weight(1f).height((4 + 38f * amplitude / 128).dp).clip(CircleShape)
                    .background(if (i < position * levels.size) palette.positive else palette.inkMute))
            }
        }
        androidx.compose.material3.Slider(position, { dragging = it },
            onValueChangeFinished = { dragging?.let(seek); dragging = null },
            colors = androidx.compose.material3.SliderDefaults.colors(activeTrackColor = androidx.compose.ui.graphics.Color.Transparent,
                inactiveTrackColor = androidx.compose.ui.graphics.Color.Transparent, thumbColor = palette.ink))
    }
}
