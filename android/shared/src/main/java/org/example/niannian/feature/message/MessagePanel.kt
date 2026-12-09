package org.example.niannian.feature.message

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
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

private val ChatPaper = Color(0xFFF6F1EA)
private val ChatPaperDeep = Color(0xFFEFE7DC)
private val ChatPaperCard = Color(0xFFFFFDF9)
private val ChatInk = Color(0xFF2A2420)
private val ChatInkSoft = Color(0xFF5C524A)
private val ChatInkMute = Color(0xFF857A70)
private val ChatLine = Color(0xFFE6DDD1)
private val ChatPersimmon50 = Color(0xFFFBEDE5)
private val ChatPersimmon100 = Color(0xFFF6D9C8)
private val ChatPersimmon600 = Color(0xFFB0532D)
private val ChatPersimmon700 = Color(0xFF8F4224)
private val ChatSage50 = Color(0xFFEEF1EA)
private val ChatSage700 = Color(0xFF4C5A42)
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
    memberNames: Map<String, String> = emptyMap()
) {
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

    // Auto-mark unread incoming messages as read when the chat page is opened or receives new messages
    LaunchedEffect(family, user, state.unreadCount, unavailable) {
        if (!unavailable && state.family == family && state.user == user && state.unreadCount > 0) {
            model.markAllRead()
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
                .background(ChatPaper),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (unavailable) "当前连接暂不可用，恢复后将自动同步家人留言。" else "正在连接家人留言…",
                color = ChatInkSoft,
                fontSize = if (elder) 17.sp else 15.sp,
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
            containerColor = ChatPaperCard,
            title = {
                Text(
                    text = "删除这条留言？",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = ChatInk
                )
            },
            text = {
                Text(
                    text = "删除后，自己和家人的聊天记录中都将不再显示这条留言。",
                    color = ChatInkSoft,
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
                    Text("取消", color = ChatInkSoft)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChatPaper)
            .imePadding()
    ) {
        // Error banner (non-blocking)
        if (state.error.isNotBlank()) {
            Surface(
                color = ChatErrorBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = state.error,
                        color = ChatErrorText,
                        fontSize = 13.5.sp,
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
                    // Initial Loading State
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = ChatPersimmon600,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "正在加载家人留言…",
                            color = ChatInkSoft,
                            fontSize = if (elder) 17.sp else 15.sp
                        )
                    }
                }

                state.loaded && allMessages.isEmpty() && state.error.isBlank() -> {
                    // Warm Empty State
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(ChatPersimmon50),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = NianNianIcons.MessageCircle,
                                contentDescription = null,
                                tint = ChatPersimmon600,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "还没有家人留言",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (elder) 22.sp else 19.sp,
                            color = ChatInk
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (elder) "想念家人时，随时在这里给他们留一句话吧，\n家人打开就能看到您的消息。"
                            else "给长辈发一句温暖的问候吧，\n无论远近，这份牵挂都能及时送达。",
                            color = ChatInkSoft,
                            fontSize = if (elder) 16.sp else 14.5.sp,
                            lineHeight = if (elder) 24.sp else 22.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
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
        Surface(
            color = ChatPaperCard,
            shadowElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = ChatLine, thickness = 1.dp)

                // Elder quick-reply chips
                if (elder) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("我很好，不用担心。", "方便时请给我打个电话。", "记得按时吃饭。").forEach { quick ->
                            Surface(
                                shape = CircleShape,
                                color = ChatPersimmon50,
                                border = BorderStroke(1.dp, ChatPersimmon100),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = !state.busy) { draft = quick }
                            ) {
                                Text(
                                    text = quick,
                                    color = ChatPersimmon700,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(2000) },
                        modifier = Modifier
                            .weight(1f)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                    !event.isShiftPressed
                                ) {
                                    submitDraft()
                                    true
                                } else false
                            },
                        placeholder = {
                            Text(
                                text = if (elder) "给家人留句话…" else "给长辈写句贴心话…",
                                color = ChatInkMute,
                                fontSize = if (elder) 17.sp else 15.sp
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = ChatPaper,
                            unfocusedContainerColor = ChatPaper,
                            focusedBorderColor = ChatPersimmon600,
                            unfocusedBorderColor = ChatLine,
                            focusedTextColor = ChatInk,
                            unfocusedTextColor = ChatInk
                        ),
                        textStyle = LocalTextStyle.current.copy(
                            fontSize = if (elder) 18.sp else 15.5.sp,
                            lineHeight = if (elder) 24.sp else 21.sp
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitDraft() })
                    )

                    Button(
                        onClick = { submitDraft() },
                        enabled = canSend,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ChatPersimmon600,
                            contentColor = Color.White,
                            disabledContainerColor = ChatPaperDeep,
                            disabledContentColor = ChatInkMute
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                        modifier = Modifier.height(if (elder) 52.dp else 48.dp)
                    ) {
                        if (state.busy && state.pendingItems.any { it.sendStatus == SendStatus.SENDING }) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Text(
                                text = "发送",
                                fontSize = if (elder) 17.sp else 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatTimeHeader(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = ChatPaperDeep.copy(alpha = 0.85f)
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                color = ChatInkMute,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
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
    val avatarChar = displayName.trim().firstOrNull()?.toString() ?: if (item.outgoing) "我" else "家"
    val timeText = remember(item.time) { formatBubbleTime(item.time) }
    val textSize = if (elder) 18.sp else 15.5.sp
    val lineHeight = if (elder) 26.sp else 22.sp

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (item.outgoing) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!item.outgoing) {
            ChatAvatar(label = avatarChar, isSelf = false)
            Spacer(Modifier.width(10.dp))
        }

        Column(
            modifier = Modifier.weight(1f, fill = false),
            horizontalAlignment = if (item.outgoing) Alignment.End else Alignment.Start
        ) {
            // Sender name + short time
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 4.dp, start = 2.dp, end = 2.dp)
            ) {
                if (!item.outgoing) {
                    Text(
                        text = displayName,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = ChatInkSoft
                    )
                }
                Text(
                    text = timeText,
                    fontSize = 11.5.sp,
                    color = ChatInkMute
                )
            }

            // Bubble + Retry badge row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (item.outgoing && item.sendStatus == SendStatus.FAILED) {
                    Surface(
                        shape = CircleShape,
                        color = ChatErrorBg,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !busy) { onRetry() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "!",
                                color = ChatErrorText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }
                } else if (item.outgoing && item.sendStatus == SendStatus.SENDING) {
                    CircularProgressIndicator(
                        color = ChatPersimmon600,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                }

                val bubbleShape = if (item.outgoing) {
                    RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
                } else {
                    RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
                }

                Surface(
                    shape = bubbleShape,
                    color = if (item.outgoing) ChatPersimmon600 else ChatPaperCard,
                    border = if (item.outgoing) null else BorderStroke(1.dp, ChatLine),
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .widthIn(max = 268.dp)
                        .clip(bubbleShape)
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
                ) {
                    Text(
                        text = item.text,
                        color = if (item.outgoing) Color.White else ChatInk,
                        fontSize = textSize,
                        lineHeight = lineHeight,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            // Status & Action row below bubble
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp)
            ) {
                when {
                    item.sendStatus == SendStatus.SENDING -> {
                        Text(text = "发送中…", fontSize = 11.5.sp, color = ChatInkMute)
                    }
                    item.sendStatus == SendStatus.FAILED -> {
                        Text(
                            text = "发送失败，点击重新发送",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = ChatErrorText,
                            modifier = Modifier.clickable(enabled = !busy) { onRetry() }
                        )
                        Text(
                            text = "删除",
                            fontSize = 12.sp,
                            color = ChatInkMute,
                            modifier = Modifier.clickable(enabled = !busy) { onRequestDelete() }
                        )
                    }
                    else -> {
                        val readLabel = if (item.isRead) "已读" else "未读"
                        val readColor = when {
                            item.isRead -> ChatSage700
                            item.outgoing -> ChatInkMute
                            else -> ChatPersimmon600
                        }
                        Text(
                            text = readLabel,
                            fontSize = 11.5.sp,
                            fontWeight = if (item.isRead) FontWeight.Medium else FontWeight.Normal,
                            color = readColor
                        )
                        if (item.outgoing) {
                            Text(
                                text = "删除",
                                fontSize = 11.5.sp,
                                color = ChatInkMute,
                                modifier = Modifier.clickable(enabled = !busy) { onRequestDelete() }
                            )
                        }
                    }
                }
            }
        }

        if (item.outgoing) {
            Spacer(Modifier.width(10.dp))
            ChatAvatar(label = avatarChar, isSelf = true)
        }
    }
}

@Composable
private fun ChatAvatar(label: String, isSelf: Boolean) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (isSelf) ChatPersimmon600 else ChatSage700),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            color = Color.White
        )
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
