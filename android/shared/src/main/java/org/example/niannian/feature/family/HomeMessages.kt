package org.example.niannian.feature.family

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.example.niannian.core.common.parseApiInstant
import org.example.niannian.feature.message.*
import org.example.niannian.ui.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun homeMessageItems(account: CompanionState, messages: MessageState): List<FamilyLetter> =
    if (homeFamily(account).isNotBlank() && !account.offline && account.error.isBlank() &&
        messages.family == homeFamily(account) && messages.user == account.userId && messages.error.isBlank())
        messages.items else emptyList()

internal fun homeUnreadMessageCount(account: CompanionState, messages: MessageState): Int =
    homeMessageItems(account, messages).count { it.isUnreadIncoming }

@Composable
internal fun UnreadRedDot(
    visible: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 9.dp
) {
    if (!visible) return
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xFFE53935))
            .border(1.5.dp, Color(0xFFFFFDF9), CircleShape)
    )
}

internal fun homeReceiptLabel(item: FamilyLetter): String {
    if (item.receipts.isEmpty()) return "暂无回执"
    val read = item.receipts.count { it.second == "READ" }
    val received = item.receipts.count { it.second == "RECEIVED" }
    return if (item.outgoing) "已读 $read · 已接收未读 $received · 等待接收 ${item.receipts.size - read - received}"
        else if (read == item.receipts.size) "已确认读过" else "已收到 · 等待您确认已读"
}

@Composable
internal fun HomeMessagesSection(account: CompanionState, model: MessageModel?, onOpen: () -> Unit) {
    val messages = model?.state?.collectAsState()?.value ?: MessageState()
    val latest = homeMessageItems(account, messages).firstOrNull { !it.outgoing }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text("家人留言", style = MaterialTheme.typography.headlineSmall)
        SoftButton("全部", enabled = model != null, onClick = onOpen)
    }
    if (latest != null && model != null) {
        HomeLetterCard(latest) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val unread = latest.receipts.any { it.second != "READ" }
                NianNianSageButton(if (unread) "告诉家人我看到了" else "✓ 已告知家人", Modifier.weight(1f),
                    enabled = unread && !account.pendingWrite && !messages.busy) { model.read(latest) }
                SoftButton("回一句", enabled = !account.pendingWrite, onClick = onOpen)
            }
        }
    } else if (messages.error.isNotBlank()) NianNianEmptyState("留言暂未同步", messages.error)
    else NianNianEmptyState(if (messages.loaded) "还没有新留言" else "家人留言", if (messages.loaded)
        "家人发来的真人留言会出现在这里。" else "正在同步家庭收发箱。")
}

@Composable
internal fun HomeLetterList(account: CompanionState, model: MessageModel?) {
    val messages = model?.state?.collectAsState()?.value ?: MessageState()
    val letters = homeMessageItems(account, messages)
    when {
        model == null -> NianNianEmptyState("留言暂不可用", "当前安装包未提供留言服务。")
        messages.error.isNotBlank() -> NianNianEmptyState("留言暂未同步", messages.error)
        letters.isEmpty() -> NianNianEmptyState("还没有家人留言", if (messages.loaded)
            "发送留言后可在这里查看已读回执。" else "正在同步家庭收发箱。")
    }
    if (model != null) letters.forEach { letter ->
        HomeLetterCard(letter) {
            Caption(homeReceiptLabel(letter))
            if (!letter.outgoing && letter.receipts.any { it.second != "READ" }) {
                SoftButton("我已读完这条", enabled = !account.pendingWrite && !messages.busy) { model.read(letter) }
            }
        }
    }
}

@Composable
private fun HomeLetterCard(letter: FamilyLetter, actions: @Composable ColumnScope.() -> Unit) {
    val time = runCatching { parseApiInstant(letter.time).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("M月d日 HH:mm")) }.getOrDefault("")
    NianNianCard(padding = PaddingValues(0.dp)) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(Sage500))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    StatusTag(if (letter.outgoing) "我发出的留言" else "家人真人留言")
                    Caption(time)
                }
                Text(letter.text)
                actions()
            }
        }
    }
}

@Composable
internal fun HomeLetterComposer(account: CompanionState, model: MessageModel?, elder: Boolean) {
    val messages = model?.state?.collectAsState()?.value ?: MessageState()
    var draft by remember(homeFamily(account), account.userId) { mutableStateOf("") }
    val bound = model != null && messages.family == homeFamily(account) && messages.user == account.userId
    var lastSent by remember { mutableIntStateOf(messages.sentVersion) }
    LaunchedEffect(messages.sentVersion) {
        if (messages.sentVersion > lastSent) draft = ""
        lastSent = messages.sentVersion
    }
    Caption(if (elder) "发送给同一家庭的子女成员。" else "发送给同一家庭中的长辈，真人留言会显示在长辈首页。")
    Field(draft, { draft = it.take(2000) }, if (elder) "想对家人说的话" else "想对长辈说的话", single = false)
    val enabled = bound && !account.pendingWrite && !messages.busy && draft.isNotBlank()
    if (elder) NianNianPrimaryButton("发送留言", enabled = enabled) { model?.send(draft) }
    else NianNianSageButton("立即发送", enabled = enabled) { model?.send(draft) }
    if (!bound) Caption("等待家庭留言服务完成连接。")
    if (messages.error.isNotBlank()) Text(messages.error, color = Danger)
    if (messages.notice.isNotBlank()) Caption(messages.notice)
}
