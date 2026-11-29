package org.example.niannian.feature.conversation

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
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.ui.*

@Composable
internal fun ElderChat(model: ConversationModel, tools: ConversationToolsModel, family: String, user: String,
    canRecap: Boolean, topic: MutableState<String>) {
    val state by model.state.collectAsState()
    val recap by tools.state.collectAsState()
    val voice = rememberConversationVoiceInput(model, family, user)
    var draft by remember { mutableStateOf(topic.value) }
    var typing by remember { mutableStateOf(draft.isNotBlank()) }
    var recapOpen by remember { mutableStateOf(false) }
    val matching = state.family == family && state.user == user
    val ready = matching && state.connected
    val working = state.busy || state.recognizing || state.speaking
    val warning = state.state == "WARNING"
    val status = when {
        !ready -> if (state.busy) "正在连接" else "等待连接"
        warning -> "请先核实"
        state.recording -> "正在听"
        state.recognizing -> "正在识别"
        state.speaking -> "正在说话"
        state.busy -> "正在想"
        else -> "准备好了"
    }
    LaunchedEffect(family, user) {
        topic.value = ""
        model.bind(family, user)
        model.start()
    }
    val list = rememberLazyListState()
    LaunchedEffect(state.messages.size, warning) {
        val last = state.messages.size + (if (warning) 1 else 0) - 1
        if (last >= 0) list.scrollToItem(last)
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("小念 · AI", style = MaterialTheme.typography.titleLarge)
                Caption(status)
            }
            AssistChip(onClick = model::toggleSpeech, enabled = ready && state.voiceAllowed,
                label = { Text(if (state.voiceEnabled) "朗读开" else "朗读关") })
            Spacer(Modifier.width(6.dp))
            AssistChip(onClick = model::toggleSpeechRate, enabled = ready && state.voiceAllowed,
                label = { Text(if (state.slowSpeech) "慢速" else "语速") })
        }
        if (ready && state.llmMode == "mock") Caption("当前对话使用试用回复。")
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (matching && (state.messages.isNotEmpty() || warning)) {
                LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(state.messages) { message ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = if (message.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
                            Surface(Modifier.widthIn(max = 380.dp).fillMaxWidth(0.88f), RoundedCornerShape(20.dp),
                                if (message.fromUser) Persimmon100 else PaperCard) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Caption(if (message.fromUser) "您" else "小念 · AI")
                                    Text(message.text, style = MaterialTheme.typography.bodyLarge)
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
                    PersimmonCompanionOrb(if (typing) 64.dp else 122.dp, state.recording)
                    Caption(if (ready) "想聊些什么？" else "连接后就可以和小念聊聊。")
                }
            }
        }
        if (matching && state.message.isNotBlank() && !warning) Caption(state.message)
        if (matching && state.partialTranscript.isNotBlank()) Surface(color = Persimmon50, shape = RoundedCornerShape(16.dp)) {
            Text(state.partialTranscript, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.padding(12.dp),
                style = MaterialTheme.typography.titleLarge)
        }
        if (ready && !state.voiceAllowed) Caption("语音需在「我的」中逐项授权。您可以打字聊天。")
        if (ready && state.voiceAllowed) Caption("语音使用设备服务，可能联网处理。应用不保存录音。")
        if (typing && ready) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(draft, { draft = it.take(2000) }, Modifier.weight(1f),
                    placeholder = { Text("想对小念说的话") }, maxLines = 3, shape = RoundedCornerShape(18.dp))
                TextButton(enabled = draft.isNotBlank() && !working && !state.recording, onClick = {
                    if (model.input(draft)) draft = ""
                }) { Text("发送") }
            }
        }
        if (!ready) NianNianPrimaryButton("开始对话", enabled = matching && !state.busy, onClick = model::start)
        if (ready) {
            val micLabel = when { state.recording -> "说完了"; working -> "打断"; else -> "点击说话" }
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
                IconButton(enabled = !working && !state.recording && state.reply.isNotBlank(), onClick = model::repeat) {
                    Icon(NianNianIcons.Play, "再说一遍")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = model::end, enabled = !state.busy) { Text("结束对话") }
            }
        }
        if (matching && state.retryText.isNotBlank()) TextButton(onClick = { draft = state.retryText; typing = true }) { Text("继续编辑未发送的消息") }
        if (matching && canRecap && state.recapId.isNotBlank() && !ready) {
            TextButton(onClick = { recapOpen = true; tools.summary(state.recapId, null, request = true) }) { Text("回顾这次交流") }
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
