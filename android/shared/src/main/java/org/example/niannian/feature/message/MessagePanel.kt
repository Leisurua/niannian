package org.example.niannian.feature.message

import androidx.compose.animation.Crossfade
import kotlinx.coroutines.delay
import org.example.niannian.ui.LocalSlatePalette
import org.example.niannian.ui.LocalSlatePageVisible
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.example.niannian.core.common.parseApiInstant
import org.example.niannian.feature.family.NianNianIcons
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ChatErrorBg = Color(0xFFFDECEA)
private val ChatErrorText = Color(0xFFB3261E)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessagePanel(
    model: MessageModel,
    family: String,
    user: String,
    elder: Boolean,
    unavailable: Boolean,
    manageLifecycle: Boolean = true,
    selfName: String = "",
    memberNames: Map<String, String> = emptyMap(),
    showConnectionPulse: Boolean = true,
    bottomDockPadding: Dp = 12.dp,
    recipientHint: String = "",
) {
    val palette = LocalSlatePalette.current
    val state by model.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var draft by remember(family, user) { mutableStateOf("") }
    var pendingDelete by remember(family, user) { mutableStateOf<FamilyLetter?>(null) }
    val listState = rememberLazyListState()

    val allMessages = remember(state.items, state.pendingItems) {
        state.items + state.pendingItems
    }

    LaunchedEffect(state.sentVersion) {
        if (state.sentVersion > 0) draft = ""
    }

    // Auto-scroll to bottom when messages load or a new message is sent/received
    LaunchedEffect(allMessages.size, state.sentVersion) {
        if (allMessages.isNotEmpty()) {
            listState.animateScrollToItem(allMessages.lastIndex)
        }
    }

    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val pageVisible = LocalSlatePageVisible.current
    val visibleUnread by remember(listState, state.items) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val unread = state.items.filter(FamilyLetter::isUnreadIncoming).mapTo(hashSetOf()) { it.id }
            layout.visibleItemsInfo.filter { item ->
                item.key in unread && item.offset >= layout.viewportStartOffset &&
                    (item.offset + item.size <= layout.viewportEndOffset ||
                        item.size > layout.viewportEndOffset - layout.viewportStartOffset)
            }.mapTo(hashSetOf()) { it.key as String }
        }
    }
    LaunchedEffect(family, user, visibleUnread, pageVisible, unavailable, lifecycleState, state.family, state.user) {
        if (!unavailable && pageVisible && lifecycleState == Lifecycle.State.RESUMED &&
            state.family == family && state.user == user && visibleUnread.isNotEmpty()) {
            delay(320)
            while (true) {
                model.markVisibleRead(visibleUnread)
                delay(3000)
            }
        }
    }

    if (manageLifecycle) DisposableEffect(lifecycle, family, user, unavailable) {
        fun activate() { if (!unavailable) model.bind(family, user) else model.clear() }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) model.clear()
            if (event == Lifecycle.Event.ON_START) activate()
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) activate() else model.clear()
        onDispose { lifecycle.removeObserver(observer); model.clear() }
    }

    if (unavailable || state.family != family || state.user != user) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.sheetBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (unavailable) "当前连接暂不可用，恢复后将自动同步家人留言。" else "正在连接家人留言…",
                color = palette.inkSoft,
                fontSize = if (elder) 16.sp else 14.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }

    val canSend = draft.trim().isNotEmpty() && !state.busy
    fun submitDraft() {
        if (draft.trim().isNotEmpty() && !state.busy) {
            model.send(draft)
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = palette.sheetBg,
            title = {
                Text(
                    text = "删除这条留言？",
                    fontWeight = FontWeight.Bold,
                    color = palette.ink
                )
            },
            text = {
                Text(
                    text = "删除后，自己和家人的聊天记录中都将不再显示这条留言。",
                    color = palette.inkSoft,
                    fontSize = 15.sp,
                    lineHeight = 22.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        model.delete(target)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ChatErrorText,
                        contentColor = Color.White
                    ),
                    shape = CircleShape
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消", color = palette.inkSoft)
                }
            }
        )
    }

    val density = LocalDensity.current
    val imeOpen = WindowInsets.ime.getBottom(density) > 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.sheetBg)
    ) {
        if (showConnectionPulse && state.error.isBlank()) org.example.niannian.ui.ConnectionPulse()
        if (state.error.isNotBlank()) {
            Surface(
                color = ChatErrorBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "留言暂时没有同步，请稍后再试。",
                        color = ChatErrorText,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { model.refresh() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("重试", color = ChatErrorText, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Chat Message Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                !state.loaded && allMessages.isEmpty() && state.error.isBlank() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = palette.buttonBg,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "正在加载家人留言…",
                            color = palette.inkSoft,
                            fontSize = if (elder) 16.sp else 14.sp
                        )
                    }
                }

                state.loaded && allMessages.isEmpty() && state.error.isBlank() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(palette.subSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = NianNianIcons.MessageCircle,
                                contentDescription = null,
                                tint = palette.ink,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "还没有家人留言",
                            fontWeight = FontWeight.Bold,
                            fontSize = if (elder) 19.sp else 17.sp,
                            color = palette.ink
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (elder) "想念家人时，随时在这里留一句话，家人打开就能看到。"
                            else "给长辈发一句温暖的问候吧，消息会自动同步已读回执。",
                            color = palette.inkSoft,
                            fontSize = if (elder) 15.sp else 13.5.sp,
                            lineHeight = if (elder) 22.sp else 20.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = allMessages,
                            key = { _, item -> item.id }
                        ) { index, item ->
                            val previousTime = allMessages.getOrNull(index - 1)?.time
                            if (shouldShowTimeHeader(previousTime, item.time)) {
                                ChatTimeHeader(formatChatHeaderTime(item.time))
                            }
                            val resolvedName = if (item.outgoing) {
                                selfName.ifBlank { "我" }
                            } else {
                                item.senderName.ifBlank {
                                    memberNames[item.senderId].orEmpty().ifBlank { "家人" }
                                }
                            }
                            ChatMessageRow(
                                item = item,
                                displayName = resolvedName,
                                elder = elder,
                                busy = state.busy,
                                onRetry = { model.retry(item) },
                                onRequestDelete = { pendingDelete = item }
                            )
                        }
                    }
                }
            }
        }

        // Bottom Composer Area
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.sheetBg)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(bottom = if (imeOpen) 8.dp else bottomDockPadding)
        ) {
            // Elder quick-reply chips
            if (elder) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("我很好，不用担心。", "方便时请给我打个电话。", "记得按时吃饭。").forEach { quick ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.subSurface)
                                .clickable(enabled = !state.busy) { draft = quick }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = quick,
                                color = palette.ink,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            val hintText = recipientHint.takeIf { it.isNotBlank() }
                ?: if (elder) "给家人回一句留言…" else "给长辈写一句留言…"

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = if (elder) 48.dp else 44.dp)
                        .clip(CircleShape)
                        .background(palette.subSurface)
                        .border(1.dp, palette.line, CircleShape)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (draft.isEmpty()) {
                        Text(
                            text = hintText,
                            color = palette.inkMute,
                            fontSize = if (elder) 15.5.sp else 14.sp,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it.take(2000) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                    !event.isShiftPressed
                                ) {
                                    submitDraft()
                                    true
                                } else false
                            },
                        maxLines = 4,
                        cursorBrush = SolidColor(palette.ink),
                        textStyle = TextStyle(
                            color = palette.ink,
                            fontSize = if (elder) 16.sp else 14.5.sp,
                            lineHeight = if (elder) 22.sp else 20.sp,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitDraft() }),
                    )
                }

                val sendingNow = state.busy && state.pendingItems.any { it.sendStatus == SendStatus.SENDING }
                Box(
                    modifier = Modifier
                        .size(if (elder) 46.dp else 44.dp)
                        .shadow(if (canSend) 6.dp else 0.dp, CircleShape)
                        .clip(CircleShape)
                        .background(if (canSend || sendingNow) palette.buttonBg else palette.buttonBg.copy(alpha = 0.28f))
                        .clickable(enabled = canSend, role = Role.Button) { submitDraft() }
                        .semantics { contentDescription = "发送" },
                    contentAlignment = Alignment.Center,
                ) {
                    if (sendingNow) {
                        CircularProgressIndicator(
                            color = palette.buttonText,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = NianNianIcons.Send,
                            contentDescription = null,
                            tint = palette.buttonText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatTimeHeader(label: String) {
    val palette = LocalSlatePalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = palette.inkMute,
            modifier = Modifier
                .clip(CircleShape)
                .background(palette.subSurface.copy(alpha = 0.85f))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatMessageRow(
    item: FamilyLetter,
    displayName: String,
    elder: Boolean,
    busy: Boolean,
    onRetry: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val palette = LocalSlatePalette.current
    val timeText = remember(item.time) { formatBubbleTime(item.time) }
    val textSize = if (elder) 16.sp else 14.5.sp
    val lineHeight = if (elder) 23.sp else 21.sp

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (item.outgoing) Alignment.End else Alignment.Start
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (item.outgoing && item.sendStatus == SendStatus.FAILED) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(ChatErrorBg)
                        .clickable(enabled = !busy) { onRetry() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("!", color = ChatErrorText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            } else if (item.outgoing && item.sendStatus == SendStatus.SENDING) {
                CircularProgressIndicator(
                    color = palette.buttonBg,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp)
                )
            }

            val bubbleShape = RoundedCornerShape(22.dp)
            Box(
                modifier = Modifier
                    .widthIn(max = 286.dp)
                    .clip(bubbleShape)
                    .background(if (item.outgoing) palette.buttonBg else palette.subSurface)
                    .combinedClickable(
                        onClick = {
                            if (item.outgoing && item.sendStatus == SendStatus.FAILED && !busy) {
                                onRetry()
                            }
                        },
                        onLongClick = {
                            if (item.outgoing && !busy) {
                                onRequestDelete()
                            }
                        }
                    )
                    .padding(horizontal = 16.dp, vertical = 11.dp)
            ) {
                Text(
                    text = item.text,
                    color = if (item.outgoing) palette.buttonText else palette.ink,
                    fontSize = textSize,
                    lineHeight = lineHeight,
                )
            }
        }

        // Receipt & time row below bubble (matches ChatAndMessagesTab.tsx)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp)
        ) {
            if (!item.outgoing && displayName.isNotBlank()) {
                Text(text = displayName, fontSize = 10.5.sp, color = palette.inkMute, fontWeight = FontWeight.Medium)
                Text(text = "·", fontSize = 10.5.sp, color = palette.inkMute)
            }
            Text(text = timeText, fontSize = 10.5.sp, color = palette.inkMute)
            when {
                item.sendStatus == SendStatus.SENDING -> {
                    Text(text = "发送中…", fontSize = 10.5.sp, color = palette.inkMute)
                }
                item.sendStatus == SendStatus.FAILED -> {
                    Text(
                        text = "发送失败，点此重试",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = ChatErrorText,
                        modifier = Modifier.clickable(enabled = !busy) { onRetry() }
                    )
                    Text(
                        text = "删除",
                        fontSize = 11.sp,
                        color = palette.inkMute,
                        modifier = Modifier.clickable(enabled = !busy) { onRequestDelete() }
                    )
                }
                item.outgoing -> {
                    val receipt = outgoingReceipt(item)
                    Crossfade(receipt, label = "留言回执") { label ->
                        Text(
                            label,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (label.startsWith("✓✓")) palette.positive else palette.inkMute
                        )
                    }
                }
            }
        }
    }
}

private fun shouldShowTimeHeader(previousIso: String?, currentIso: String): Boolean {
    if (previousIso == null) return true
    return runCatching {
        val prev = parseApiInstant(previousIso)
        val curr = parseApiInstant(currentIso)
        Duration.between(prev, curr).abs().toMinutes() >= 5
    }.getOrDefault(false)
}

private fun formatChatHeaderTime(iso: String): String = runCatching {
    val zone = ZoneId.systemDefault()
    val zoned = parseApiInstant(iso).atZone(zone)
    val today = LocalDate.now(zone)
    val date = zoned.toLocalDate()
    val hm = zoned.format(DateTimeFormatter.ofPattern("HH:mm"))
    when (date) {
        today -> "今天 $hm"
        today.minusDays(1) -> "昨天 $hm"
        else -> zoned.format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
    }
}.getOrDefault("刚刚")

private fun formatBubbleTime(iso: String): String = runCatching {
    parseApiInstant(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault("")

