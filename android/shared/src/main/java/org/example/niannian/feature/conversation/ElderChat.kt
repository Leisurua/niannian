package org.example.niannian.feature.conversation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.ui.*
import org.example.niannian.feature.voice.LocalVoiceProfiles
import org.example.niannian.feature.voice.SyncConversationVoice
import org.example.niannian.feature.voice.VoicePicker

@Composable
internal fun ElderChat(model: ConversationModel, tools: ConversationToolsModel, family: String, user: String,
    canRecap: Boolean, topic: MutableState<String>, startWithVoice: Boolean, voiceOpened: () -> Unit) {
    val state by model.state.collectAsState()
    val recap by tools.state.collectAsState()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val foreground = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val voice = rememberConversationVoiceInput(model, family, user, endOnDispose = true)
    var prompt by remember { mutableStateOf(topic.value) }
    var draft by remember { mutableStateOf("") }
    var typing by remember { mutableStateOf(false) }
    var voiceOptions by remember { mutableStateOf(false) }
    var usage by remember { mutableStateOf(false) }
    var recapOpen by remember { mutableStateOf(false) }
    val matching = state.family == family && state.user == user
    val ready = matching && state.connected && state.startAcknowledged
    val working = state.busy || state.recognizing || state.speaking || state.speechPending
    val warning = state.state == "WARNING"
    val status = when {
        !ready -> if (state.busy || state.connected) "正在连接" else "等待连接"
        warning -> "请先核实"
        state.recording -> "正在听"
        state.recognizing -> "正在识别"
        state.speaking -> "正在说话"
        state.busy -> "正在想"
        else -> "准备好了"
    }
    LaunchedEffect(family, user, matching, foreground) {
        if (!foreground) return@LaunchedEffect
        topic.value = ""
        if (model.state.value.ending) model.awaitIdle()
        model.bind(family, user)
        model.start()
    }
    LaunchedEffect(ready, working, prompt) {
        val text = prompt
        if (ready && !working && text.isNotBlank() && model.input(text)) prompt = ""
    }
    LaunchedEffect(ready, state.voiceAllowed, startWithVoice) {
        if (ready && startWithVoice) {
            if (state.voiceAllowed) voice()
            voiceOpened()
        }
    }
    if (usage) ConversationUsageDialog(false, state.llmMode) { usage = false }
    LocalVoiceProfiles.current?.let { profiles ->
        SyncConversationVoice(profiles, model, family, user)
        if (voiceOptions) NianNianBottomSheet("陪伴声音", { voiceOptions = false }) {
            VoicePicker(profiles, model, family, user)
        }
    }
    val list = rememberLazyListState()
    LaunchedEffect(matching, state.messages.size, warning) {
        val last = state.messages.size + (if (warning) 1 else 0) - 1
        if (matching && last >= 0) list.scrollToItem(last)
    }
    Column(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CompanionAvatar(48.dp, state.companionPhase)
            Column(Modifier.weight(1f)) {
                Text("小念 · AI", style = MaterialTheme.typography.titleLarge)
                Caption(status)
            }
            SoftButton(if (state.voiceEnabled) "朗读" else "静音", enabled = ready && state.voiceAllowed,
                color = if (state.voiceEnabled) Sage50 else Paper, onClick = model::toggleSpeech)
            Spacer(Modifier.width(6.dp))
            SoftButton(if (state.slowSpeech) "慢速" else "常速", enabled = ready && state.voiceAllowed,
                color = if (state.slowSpeech) Persimmon50 else Paper, onClick = model::toggleSpeechRate)
        }
        SettingsDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SoftButton(state.voiceName, Modifier.weight(1f, fill = false),
                enabled = ready && state.voiceAllowed && !state.legacyProtocol) { voiceOptions = true }
            TextButton(onClick = { usage = true }) { Text("使用说明") }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            StatusTag("小念是您的 AI 陪伴助手")
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp)) {
            if (matching && (state.messages.isNotEmpty() || warning)) {
                LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(state.messages) { message ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = if (message.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
                            val shape = if (message.fromUser) RoundedCornerShape(22.dp, 6.dp, 22.dp, 22.dp)
                                else RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp)
                            Surface(Modifier.widthIn(max = 380.dp).fillMaxWidth(.85f), shape,
                                color = if (message.fromUser) Persimmon600 else PaperCard,
                                contentColor = if (message.fromUser) Color.White else Ink,
                                border = if (message.fromUser) null else BorderStroke(1.dp, LineColor)) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(message.text, style = MaterialTheme.typography.bodyLarge)
                                    if (message.sourceLabels.isNotEmpty()) Caption("来源 · ${message.sourceLabels.joinToString("、")}")
                                }
                            }
                        }
                    }
                    if (warning) item {
                        NianNianCard(color = DangerBackground) {
                            Text("请先核实", color = Danger, style = MaterialTheme.typography.titleLarge)
                            Text(state.message.ifBlank { "涉及钱款或账户信息时，请先通过可信渠道向家人核实。" })
                        }
                    }
                }
            } else {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CompanionAvatar(if (typing) 64.dp else 122.dp, state.companionPhase)
                    Caption(if (ready) "想聊些什么？" else "连接后就可以和小念聊聊。")
                }
            }
        }
        if (matching && state.partialTranscript.isNotBlank()) Surface(Modifier.padding(horizontal = 18.dp),
            color = Persimmon50, shape = RoundedCornerShape(16.dp)) {
            Text("听到：${state.partialTranscript}", Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.padding(12.dp),
                style = MaterialTheme.typography.bodyLarge, color = Persimmon700)
        }
        Column(Modifier.fillMaxWidth().background(PaperCard)) {
          SettingsDivider()
          Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          if (matching && state.message.isNotBlank() && !warning) Caption(state.message)
          if (ready && state.proactiveInvitationId.isNotBlank()) NianNianCard(color = Sage50) {
            Text(state.proactiveInvitationText, style = MaterialTheme.typography.titleMedium)
            TextButton(enabled = !working, onClick = { model.respondToInvitation("ACCEPT") }) { Text("聊一会儿") }
            Row {
                TextButton(enabled = !working, onClick = { model.respondToInvitation("DECLINE") }) { Text("暂时不聊") }
                TextButton(enabled = !working, onClick = { model.respondToInvitation("PAUSE_TODAY") }) { Text("今天少打扰") }
            }
        }
        if (matching && state.voiceRecovery == VoiceRecovery.CONFIRM_IDENTITY) Caption(CONVERSATION_IDENTITY)
        if (ready && !state.voiceAllowed) Caption("语音需在「我的」中逐项授权。您可以打字聊天。")
        if (typing && ready) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { typing = false }) { Icon(NianNianIcons.Mic, "改用语音") }
                OutlinedTextField(draft, { draft = it.take(2000) }, Modifier.weight(1f),
                    placeholder = { Text("想对小念说的话") }, maxLines = 3, shape = RoundedCornerShape(18.dp))
                NianNianPrimaryButton("发送", Modifier.padding(start = 6.dp),
                    enabled = draft.isNotBlank() && !working && !state.recording) {
                    if (model.input(draft)) draft = ""
                }
            }
        }
        if (!ready) NianNianPrimaryButton(if (state.ending) "正在结束上次交流…" else "开始对话",
            enabled = matching && !state.busy && !state.connected, onClick = model::start)
        if (ready && !typing) {
            val micLabel = when { state.recording -> "说完了"; working -> "打断"; state.voiceRecovery == VoiceRecovery.CONFIRM_IDENTITY -> "继续说话"; else -> "点击说话" }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { typing = !typing }) {
                    Icon(NianNianIcons.Keyboard, if (typing) "收起键盘" else "改用打字")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledIconButton(onClick = {
                        when { state.recording -> model.finishListening(); working -> model.interrupt(); else -> voice() }
                    }, enabled = state.voiceAllowed || working, modifier = Modifier.size(68.dp), shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Persimmon600, contentColor = Color.White)) {
                        Icon(if (working && !state.recording) NianNianIcons.Close else NianNianIcons.Mic, micLabel, Modifier.size(28.dp))
                    }
                    Caption(micLabel)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(enabled = state.voiceAllowed && !working && !state.recording && state.reply.isNotBlank(), onClick = model::repeat) {
                        Icon(NianNianIcons.Play, "再说一遍")
                    }
                    Caption("再说一遍")
                }
            }
        }
        if (ready) TextButton(onClick = model::end, enabled = !state.busy,
            modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("结束对话") }
        if (matching && state.retryText.isNotBlank()) TextButton(onClick = { draft = state.retryText; typing = true }) { Text("继续编辑未发送的消息") }
        if (matching && canRecap && state.recapId.isNotBlank() && !ready) {
            TextButton(onClick = { recapOpen = true; tools.summary(state.recapId, null, request = true) }) { Text("回顾这次交流") }
        }
          }
        }
    }
    if (recapOpen && canRecap && recap.family == family && recap.owner == user) {
        NianNianBottomSheet("本次交流回顾", { recapOpen = false; tools.dismissSummary() }) {
            if (recap.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (recap.summary.isNotBlank()) Text(recap.summary)
            if (recap.message.isNotBlank()) Caption(recap.message)
        }
    }
}
