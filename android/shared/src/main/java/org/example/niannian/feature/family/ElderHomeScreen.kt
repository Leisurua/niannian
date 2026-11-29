package org.example.niannian.feature.family

import android.Manifest
import android.icu.util.ChineseCalendar
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.example.niannian.feature.conversation.ElderChat
import org.example.niannian.feature.conversation.ConversationToolsState
import org.example.niannian.feature.memory.MemoryPage
import org.example.niannian.feature.reminder.ElderReminderTimeline
import org.example.niannian.ui.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val sizes = listOf(0 to "标准", 1 to "大", 2 to "特大")

@Composable
internal fun ElderHome(tab: Int, state: CompanionState, account: CompanionModel, models: HomeModels,
    version: String, size: Int, resize: (Int) -> Unit, available: Boolean, foreground: Boolean, offline: Boolean,
    select: (Int) -> Unit, cachedReminders: @Composable () -> Unit) {
    val tools by models.tools.state.collectAsState()
    val currentTools = tools.takeIf { available && it.family == homeFamily(state) && it.owner == state.userId }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { models.onNotifications() }
    when (tab) {
        0 -> HomePage {
            if (offline) NianNianOfflineBanner("当前离线 · 可以查看有效期内的本人提醒", account::reload)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val now = LocalDateTime.now()
                Column(Modifier.weight(1f)) {
                    val greeting = when (now.hour) { in 5..10 -> "早上好"; in 11..13 -> "中午好"; in 14..17 -> "下午好"; else -> "晚上好" }
                    PageTitle(if (state.userName.isBlank()) greeting else "$greeting，${state.userName}",
                        now.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)) + lunarDate())
                }
                OutlinedButton(onClick = { resize((size + 1) % sizes.size) }) { Text("字号 · ${sizes[size].second}") }
            }
            if (currentTools != null && currentTools.loaded && !currentTools.confirmed && currentTools.version > 1) {
                NianNianCard(color = Sage50) {
                    Text("家人提议的陪伴时段", style = MaterialTheme.typography.titleLarge)
                    Caption("${currentTools.start}–${currentTools.end} · 每日最多 ${currentTools.cap} 次")
                    Caption("主动陪伴目前仅在在线对话中发出试用文字邀请。")
                    NianNianSageButton("同意这个时段", enabled = !currentTools.busy) { models.tools.confirm() }
                    TextButton(enabled = !currentTools.busy && !pausedToday(currentTools), onClick = models.tools::pause) { Text("今天少打扰") }
                }
            }
            NianNianHeroCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("小念陪着您", style = MaterialTheme.typography.headlineSmall)
                        Caption("日常小事，想说就说。")
                    }
                    PersimmonCompanionOrb(104.dp)
                }
                NianNianPrimaryButton("和小念聊聊") { select(1) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { models.chatTopic.value = "今天想聊聊我的日常"; select(1) }, label = { Text("聊日常") })
                    AssistChip(onClick = { models.chatTopic.value = "我想和你聊聊过去的事"; select(1) }, label = { Text("说往事") })
                }
                Caption("小念是 AI 陪伴助手。")
                ElderPause(currentTools, models)
            }
            Text("今日提醒", style = MaterialTheme.typography.titleLarge)
            if (homeFamily(state).isNotBlank()) ElderReminderTimeline(models.reminders, homeFamily(state), state.userId, foreground, offline,
                allowManage = available, pendingWrite = state.pendingWrite, retryWrite = account::retry)
            else if (offline && foreground) cachedReminders()
            else NianNianEmptyState("还没有提醒", "加入家庭后，提醒会显示在这里。")
        }
        1 -> {
            val conversation = models.conversation
            if (available && conversation != null) ElderChat(conversation, models.tools, homeFamily(state), state.userId,
                state.selfPermissions.any { it.scope == "CONVERSATION_SUMMARY" && homeConsentGranted(it) }, models.chatTopic)
            else HomePage {
                PageTitle("和小念聊聊")
                NianNianEmptyState("暂时无法开始对话", "请联网并确认已加入家庭。", orb = true)
                if (offline) NianNianOfflineBanner("连接恢复后可以继续交流。", account::reload)
            }
        }
        2 -> HomePage {
            PageTitle("家庭记忆", "把想留住的往事收在这里")
            MemoryPage(models.memories, homeFamily(state), state.userId, state.userId, available, offline, familyApp = false, allowWrites = !state.pendingWrite)
        }
        3 -> HomePage {
            PageTitle("我的", state.userName)
            if (offline) NianNianOfflineBanner("当前离线 · 联网后可修改家庭和授权设置", account::reload)
            FamilyMembership(state, account, foreground && !offline)
            AccountMessages(state, account)
            NianNianCard {
                Text("文字大小", style = MaterialTheme.typography.titleLarge)
                Choices(sizes, size, onSelect = resize)
            }
            NianNianCard {
                ElderPause(currentTools, models)
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else models.onNotifications()
                }) { Text("开启本机提醒通知") }
                Caption("到点请留意系统通知。系统可能延后后台提醒。")
            }
            if (available) ElderPrivacy(state, account, available)
            else NianNianEmptyState("隐私与授权", "联网并核对家庭后即可查看和修改分项授权。")
            AccountExit(state, account, version)
        }
    }
}

@Composable
private fun ElderPause(state: ConversationToolsState?, models: HomeModels) {
    val paused = state?.let(::pausedToday) == true
    NianNianSwitchRow("今天少打扰我", paused,
        if (paused) "今天已减少主动陪伴，生活提醒仍会保留。" else "暂停今天的主动陪伴，生活提醒仍会保留。",
        state?.loaded == true && state.version > 1 && !state.busy && !paused) { if (it) models.tools.pause() }
    if (state?.message?.isNotBlank() == true && state.summary.isBlank()) Caption(state.message)
}

private fun pausedToday(state: ConversationToolsState): Boolean =
    runCatching { LocalDate.now(java.time.ZoneId.of(state.timezone)).toString() == state.paused }.getOrDefault(false)

private fun lunarDate(): String = runCatching {
    val months = listOf("正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊")
    val days = listOf("初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十")
    val calendar = ChineseCalendar()
    val leap = if (calendar.get(ChineseCalendar.IS_LEAP_MONTH) == 1) "闰" else ""
    " · 农历$leap${months[calendar.get(ChineseCalendar.MONTH)]}月${days[calendar.get(ChineseCalendar.DAY_OF_MONTH) - 1]}"
}.getOrDefault("")
