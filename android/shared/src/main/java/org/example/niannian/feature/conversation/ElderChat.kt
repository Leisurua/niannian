package org.example.niannian.feature.conversation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.feature.family.SlateDockClearance
import org.example.niannian.feature.family.SlateHomePill
import org.example.niannian.feature.voice.LocalVoiceProfiles
import org.example.niannian.feature.voice.SyncConversationVoice
import org.example.niannian.ui.*

private val chatStarters = listOf(
    "今天有什么安排？",
    "上次聊了什么？",
    "陌生电话要验证码怎么办",
    "帮我查查天气",
)

@Composable
internal fun ElderChatScreen(
    model: ConversationModel?,
    tools: ConversationToolsModel,
    family: String,
    user: String,
    linked: Boolean,
    active: Boolean,
    canRecap: Boolean,
    topic: MutableState<String>,
    startWithVoice: Boolean,
    startWithSettings: Boolean,
    unreadMessages: Int,
    letters: Boolean,
    onLettersChange: (Boolean) -> Unit,
    tablet: Boolean,
    openVoiceLibrary: () -> Unit,
    voiceOpened: () -> Unit,
    lettersContent: @Composable () -> Unit,
    unlinkedContent: @Composable () -> Unit,
) {
    val palette = LocalSlatePalette.current
    val aiActive = linked && model != null && !letters && active
    val state = model?.state?.collectAsState()?.value ?: ConversationState()
    val recap by tools.state.collectAsState()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val foreground = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val matching = model != null && state.family == family && state.user == user
    val ready = matching && state.connected && state.startAcknowledged
    val working = state.busy || state.recognizing || state.speaking || state.speechPending
    val warning = matching && state.state == "WARNING"
    val canChooseVoice = ready && state.voiceAllowed && !state.legacyProtocol
    val canSend = ready && !working && !state.recording
    val canRepeat = ready && state.voiceAllowed && !working && !state.recording && state.reply.isNotBlank()

    var prompt by remember { mutableStateOf(topic.value) }
    var draft by remember { mutableStateOf("") }
    var settingsOpen by rememberSaveable(family, user) { mutableStateOf(startWithSettings) }
    var usage by remember { mutableStateOf(false) }
    var recapOpen by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()

    LaunchedEffect(topic.value) {
        if (topic.value.isNotBlank()) {
            prompt = topic.value
            topic.value = ""
        }
    }

    var voiceInvoker by remember { mutableStateOf<(() -> Unit)?>(null) }
    if (aiActive) {
        val voice = rememberConversationVoiceInput(model, family, user, endOnDispose = true)
        DisposableEffect(voice) {
            voiceInvoker = voice
            onDispose { voiceInvoker = null }
        }
        LocalVoiceProfiles.current?.let { profiles -> SyncConversationVoice(profiles, model, family, user) }

        LaunchedEffect(family, user, matching, foreground) {
            if (!foreground) return@LaunchedEffect
            if (model.state.value.ending) model.awaitIdle()
            model.bind(family, user)
            model.start()
        }
        LaunchedEffect(canSend, foreground, prompt) {
            val text = prompt
            if (foreground && canSend && text.isNotBlank() && model.input(text)) prompt = ""
        }
        LaunchedEffect(ready, state.voiceAllowed, startWithVoice) {
            if (ready && startWithVoice) {
                if (state.voiceAllowed) voice()
                voiceOpened()
            }
        }
    }

    val chatMessages = if (matching) state.messages else emptyList()
    LaunchedEffect(chatMessages.size, warning) {
        val last = chatMessages.lastIndex + if (warning) 1 else 0
        if (last >= 0) list.scrollToItem(if (chatMessages.size <= 1) 0 else last)
    }

    fun handleOrbOrMicTap() {
        val activeModel = model ?: return
        focus.clearFocus()
        when {
            !ready -> activeModel.start()
            state.recording -> activeModel.finishListening()
            working -> activeModel.interrupt()
            else -> voiceInvoker?.invoke()
        }
    }

    fun submitDraft() {
        val activeModel = model ?: return
        val text = draft.trim()
        if (text.isEmpty()) return
        if (canSend && activeModel.input(text)) {
            draft = ""
        } else if (!ready && !state.busy) {
            prompt = text
            draft = ""
            activeModel.start()
        }
    }

    SlateHeaderScaffold(
        tablet = tablet,
        header = {
            if (linked && model != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SlateHeaderSegmentedControl(
                        options = listOf(false to "柿子小念 (AI)", true to "家人留言"),
                        selected = letters,
                        modifier = Modifier.widthIn(max = 268.dp),
                        badges = mapOf(true to unreadMessages),
                        onSelect = onLettersChange,
                    )

                    if (!letters) {
                        Spacer(Modifier.height(10.dp))
                        // Identity badge centered + compact Mute & Settings buttons on right
                        Box(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier
                                    .align(Alignment.Center)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(NianNianIcons.Sparkles, null, Modifier.size(12.dp), tint = Color(0xFFFCD34D))
                                Text(
                                    "AI 陪伴助手 · 非真实家人",
                                    color = Color.White.copy(alpha = 0.90f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                            Row(
                                Modifier.align(Alignment.CenterEnd),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val speakingOn = matching && state.voiceEnabled
                                SlateHeaderIconButton(
                                    icon = if (speakingOn) NianNianIcons.Volume else NianNianIcons.VolumeOff,
                                    contentDescription = if (speakingOn) "静音朗读" else "开启朗读",
                                    tint = if (speakingOn) Color(0xFF6EE7B7) else Color.White.copy(alpha = 0.72f),
                                    backgroundColor = if (speakingOn) Color(0x2E10B981) else Color.White.copy(alpha = 0.10f),
                                    borderColor = if (speakingOn) Color(0x4534D399) else Color.White.copy(alpha = 0.16f),
                                    size = 34.dp,
                                    onClick = { if (ready && state.voiceAllowed) model.toggleSpeech() else settingsOpen = true },
                                )
                                SlateHeaderIconButton(
                                    icon = NianNianIcons.Settings,
                                    contentDescription = "声音与对话设置",
                                    size = 34.dp,
                                    onClick = { focus.clearFocus(); settingsOpen = true },
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = ::handleOrbOrMicTap)
                                .semantics { contentDescription = "轻点与柿子小念说话" },
                            contentAlignment = Alignment.Center,
                        ) {
                            CompanionAvatar(
                                size = if (tablet) 112.dp else 94.dp,
                                phase = if (matching) state.companionPhase else CompanionPhase.IDLE,
                            )
                        }
                        Spacer(Modifier.height(4.dp))

                        val statusText = when {
                            !ready && state.busy -> "正在连接小念…"
                            !ready -> "轻点柿子开始对话"
                            warning -> "请先核实提示内容"
                            state.recording -> "正在听您说话，再点结束…"
                            state.recognizing -> "正在识别您说的话…"
                            state.speaking -> "柿子小念正在轻声回复您…"
                            state.busy -> "柿子小念正在想回复…"
                            !state.voiceAllowed -> "轻点上方可开启语音，或直接打字"
                            else -> "轻点柿子直接说话"
                        }
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                .clickable(role = Role.Button, onClick = ::handleOrbOrMicTap)
                                .padding(horizontal = 13.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            when {
                                state.recording -> Icon(NianNianIcons.StopSquare, null, Modifier.size(12.dp), tint = Color(0xFFFCD34D))
                                !state.busy && !state.speaking && !state.recognizing ->
                                    Icon(NianNianIcons.Mic, null, Modifier.size(13.dp), tint = Color(0xFFFCD34D))
                            }
                            Text(
                                statusText,
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    } else {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    "家人留言",
                                    color = Color.White,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "查看留言自动同步已读回执",
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 12.sp,
                                )
                            }
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Color(0x3310B981))
                                    .border(1.dp, Color(0x4534D399), CircleShape)
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(NianNianIcons.CheckCheck, null, Modifier.size(13.dp), tint = Color(0xFF6EE7B7))
                                Text("已同步", color = Color(0xFF6EE7B7), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("小念在这里陪您说说话", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                    Text("对话", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        content = {
            if (!linked || model == null) {
                Box(Modifier.fillMaxSize().padding(bottom = if (tablet) 16.dp else SlateDockClearance)) {
                    unlinkedContent()
                }
            } else if (letters) {
                lettersContent()
            } else {
                val density = LocalDensity.current
                val imeOpen = WindowInsets.ime.getBottom(density) > 0
                Column(Modifier.fillMaxSize().background(palette.sheetBg)) {
                    LazyColumn(
                        state = list,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = if (chatMessages.isEmpty() && !warning)
                            Arrangement.spacedBy(10.dp, Alignment.CenterVertically) else Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                    ) {
                        if (chatMessages.isEmpty() && !warning) {
                            item {
                                Text(
                                    "您可以点上面小柿子直接说话，或点下面话题和我聊聊",
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    color = palette.inkMute,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        items(chatMessages) { ElderAiBubble(it) }
                        if (state.busy && ready) {
                            item { TypingBubble("柿子小念正在想回复") }
                        }
                        if (warning) {
                            item {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(DangerBackground)
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text("请先核实", color = Danger, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        state.message.ifBlank { "涉及钱款或账户信息时，请先通过可信渠道向家人核实。" },
                                        color = palette.ink,
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                    )
                                }
                            }
                        }
                        if (matching && state.partialTranscript.isNotBlank()) {
                            item {
                                Text(
                                    state.partialTranscript,
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(palette.positiveBg)
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                        .padding(12.dp),
                                    color = palette.positive,
                                    fontSize = 15.sp,
                                )
                            }
                        }
                        if (ready && state.proactiveInvitationId.isNotBlank()) {
                            item {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(palette.positiveBg)
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(state.proactiveInvitationText, color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SlateHomePill("聊一会儿", enabled = canSend, background = palette.positive, ink = Color.White) {
                                            model.respondToInvitation("ACCEPT")
                                        }
                                        SlateHomePill("暂时不聊", enabled = canSend) { model.respondToInvitation("DECLINE") }
                                        SlateHomePill("少打扰", enabled = canSend) { model.respondToInvitation("PAUSE_TODAY") }
                                    }
                                }
                            }
                        }
                        if (matching && state.message.isNotBlank() && !warning &&
                            (!state.message.startsWith("聊天记录只在这次聊天中显示") || chatMessages.isEmpty())) {
                            item {
                                Text(
                                    state.message,
                                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                    color = palette.inkMute,
                                    fontSize = 12.sp,
                                    textAlign = if (chatMessages.isEmpty()) TextAlign.Center else TextAlign.Start,
                                )
                            }
                        }
                        if (matching && state.retryText.isNotBlank()) {
                            item {
                                SlateHomePill("继续编辑未发送的话") { draft = state.retryText }
                            }
                        }
                        if (matching && canRecap && state.recapId.isNotBlank() && !ready) {
                            item {
                                SlateHomePill("回顾这次交流") { recapOpen = true; tools.summary(state.recapId, null, request = true) }
                            }
                        }
                    }

                    // Suggestion chips above compact composer
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val starters = if (state.llmMode == "real") chatStarters + "给我讲个小故事" else chatStarters
                        starters.forEach { chip ->
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(palette.subSurface)
                                    .clickable(enabled = canSend || (!ready && !state.busy)) {
                                        if (canSend) model.input(chip)
                                        else {
                                            prompt = chip
                                            model.start()
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(chip, color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            }
                        }
                    }

                    // Clean compact capsule composer row (replaces old bulky 1/3-screen 3-button dock)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                            .padding(
                                start = 20.dp,
                                end = 20.dp,
                                top = 4.dp,
                                bottom = if (imeOpen) 8.dp else if (tablet) 16.dp else 104.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(palette.subSurface)
                                .border(1.dp, palette.line, CircleShape)
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (draft.isEmpty()) {
                                Text("也可以打字和小念说…", color = palette.inkMute, fontSize = 15.sp, maxLines = 1)
                            }
                            BasicTextField(
                                value = draft,
                                onValueChange = { draft = it.take(2000) },
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = 3,
                                cursorBrush = SolidColor(palette.ink),
                                textStyle = TextStyle(color = palette.ink, fontSize = 16.sp, lineHeight = 22.sp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { submitDraft() }),
                            )
                        }

                        // Compact circular "再听一遍" icon button
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(palette.subSurface)
                                .border(1.dp, palette.line, CircleShape)
                                .clickable(enabled = canRepeat, role = Role.Button, onClick = model::repeat)
                                .semantics { contentDescription = "再听一遍" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                NianNianIcons.Play,
                                null,
                                Modifier.size(18.dp),
                                tint = if (canRepeat) palette.ink else palette.inkMute.copy(alpha = 0.45f),
                            )
                        }

                        // Primary circular Send / Mic action button
                        // Keep stop/finish reachable even if the user has started typing.
                        val sendDraft = draft.isNotBlank() && !state.recording && !working
                        val actionTint by animateColorAsState(
                            when {
                                state.recording -> palette.accent
                                else -> palette.buttonBg
                            },
                            tween(160),
                            label = "chat action tint",
                        )
                        Box(
                            Modifier
                                .size(46.dp)
                                .shadow(6.dp, CircleShape)
                                .clip(CircleShape)
                                .background(actionTint)
                                .clickable(role = Role.Button) {
                                    if (sendDraft) submitDraft() else handleOrbOrMicTap()
                                }
                                .semantics {
                                    contentDescription = when {
                                        sendDraft -> "发送"
                                        !ready -> "重新连接"
                                        state.recording -> "说完了"
                                        working -> "停止"
                                        else -> "说话"
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                when {
                                    sendDraft -> NianNianIcons.Send
                                    state.recording -> NianNianIcons.StopSquare
                                    working -> NianNianIcons.Close
                                    else -> NianNianIcons.Mic
                                },
                                null,
                                Modifier.size(19.dp),
                                tint = palette.buttonText,
                            )
                        }
                    }
                }
            }
        },
    )

    if (settingsOpen && model != null) {
        NianNianBottomSheet("声音与对话设置", { settingsOpen = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("说话速度", Modifier.weight(1f), color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Box(Modifier.width(180.dp)) {
                    SlateSegmentedControl(
                        options = listOf(false to "正常", true to "慢一点"),
                        selected = matching && state.slowSpeech,
                        enabled = ready && state.voiceAllowed,
                    ) { slow ->
                        if (ready && state.voiceAllowed && slow != state.slowSpeech) model.toggleSpeechRate()
                    }
                }
            }
            SettingsRow(
                "朗读小念的回复",
                if (state.voiceAllowed) (if (matching && state.voiceEnabled) "当前开启朗读" else "当前已静音")
                else "需先在「我的 → 隐私授权」开启语音处理",
                enabled = ready && state.voiceAllowed,
            ) {
                CompactSwitch(matching && state.voiceEnabled, ready && state.voiceAllowed, palette.positive, onToggle = model::toggleSpeech)
            }
            SettingsDivider()
            SettingsRow(
                "陪伴声音",
                if (matching) state.voiceName else "念念普通声音",
                enabled = canChooseVoice,
                onClick = { settingsOpen = false; openVoiceLibrary() },
            )
            SettingsDivider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton("使用说明", Modifier.weight(1f)) { settingsOpen = false; usage = true }
                SoftButton("结束本次对话", Modifier.weight(1f), enabled = ready && !state.busy, ink = Danger) {
                    settingsOpen = false
                    model.end()
                }
            }
        }
    }

    if (usage) ConversationUsageDialog(false, state.llmMode) { usage = false }

    if (recapOpen && canRecap && recap.family == family && recap.owner == user) {
        NianNianBottomSheet("本次交流回顾", { recapOpen = false; tools.dismissSummary() }) {
            if (recap.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (recap.summary.isNotBlank()) Text(recap.summary)
            if (recap.message.isNotBlank()) Caption(recap.message)
        }
    }
}

@Composable
private fun ElderAiBubble(message: ChatMessage) {
    val palette = LocalSlatePalette.current
    val isMe = message.fromUser
    val cleanText = if (isMe) message.text
    else message.text.replace("试聊使用预设回复，日期、天气和提醒仍可照常查询。", "现在只能简单回答，也能帮您查日期、天气和提醒。")

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
    ) {
        Box(
            Modifier
                .widthIn(max = 296.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(if (isMe) palette.buttonBg else palette.subSurface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                cleanText,
                color = if (isMe) palette.buttonText else palette.ink,
                fontSize = 16.sp,
                lineHeight = 23.sp,
            )
        }
        val label = buildString {
            append(if (isMe) "我" else "柿子小念 (AI)")
            if (!isMe && message.sourceLabels.isNotEmpty()) {
                append(" · ")
                append(message.sourceLabels.joinToString("、"))
            }
        }
        Text(
            label,
            Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
            color = palette.inkMute,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

