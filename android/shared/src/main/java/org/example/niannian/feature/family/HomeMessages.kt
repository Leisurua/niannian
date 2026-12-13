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
            .background(Color(0xFFF43F5E))
            .border(1.5.dp, Color(0xFFFFFDF9), CircleShape)
    )
}

internal fun homeReceiptLabel(item: FamilyLetter): String =
    if (item.outgoing) outgoingReceipt(item) else if (item.isRead) "已读" else "未读"

@Composable
internal fun HomeMessagesSection(account: CompanionState, model: MessageModel?, onOpen: () -> Unit) {
    val messages = model?.state?.collectAsState()?.value ?: MessageState()
    val latest = homeMessageItems(account, messages).lastOrNull { !it.outgoing }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text("家人的留言", style = MaterialTheme.typography.headlineSmall)
        SoftButton("全部", enabled = model != null, onClick = onOpen)
    }
    if (latest != null && model != null) {
        HomeLetterCard(latest, onOpen) {
            Caption(if (latest.isRead) "已读" else "未读")
        }
    } else if (messages.error.isNotBlank()) NianNianEmptyState("留言暂未同步", "稍后再来看看。")
    else NianNianEmptyState(if (messages.loaded) "还没有新留言" else "家人留言", if (messages.loaded)
        "家人发来的留言会出现在这里。" else "正在查看家人留言…")
}

@Composable
private fun HomeLetterCard(letter: FamilyLetter, onOpen: () -> Unit, actions: @Composable ColumnScope.() -> Unit) {
    val time = runCatching { parseApiInstant(letter.time).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("M月d日 HH:mm")) }.getOrDefault("")
    NianNianCard(color = LocalSlatePalette.current.subSurface, cornerRadius = 24.dp, spacing = 12.dp, onClick = onOpen) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.size(36.dp), shape = CircleShape, color = Sage50, contentColor = Sage700) {
                Box(contentAlignment = Alignment.Center) {
                    Text(if (letter.outgoing) "我" else "家", style = MaterialTheme.typography.titleSmall)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatusTag(if (letter.outgoing) "我发出的留言" else "真人留言")
                if (time.isNotBlank()) Caption(time)
            }
        }
        Text(letter.text, style = MaterialTheme.typography.bodyLarge)
        actions()
    }
}
