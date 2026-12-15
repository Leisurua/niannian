package org.example.niannian.feature.family

import android.icu.util.ChineseCalendar
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import org.example.niannian.feature.conversation.*
import org.example.niannian.feature.game.MatchGamePanel
import org.example.niannian.feature.game.RecallPanel
import org.example.niannian.feature.memory.MemoryPage
import org.example.niannian.feature.notification.ElderHelpCard
import org.example.niannian.feature.notification.ElderSignalProgress
import org.example.niannian.feature.reminder.*
import org.example.niannian.ui.*
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val elderIcons = listOf(NianNianIcons.Sun, NianNianIcons.MessageCircle, NianNianIcons.HeartOutline, NianNianIcons.User)
private val fontSizes = listOf(1f to "标准", 1.12f to "大", 1.24f to "特大")

internal fun timeGreeting(hour: Int): String = when (hour) {
    in 5..10 -> "早上好"
    in 11..12 -> "中午好"
    in 13..17 -> "下午好"
    in 18..23 -> "晚上好"
    else -> "夜深了"
}

private fun lunarDate(): String {
    val calendar = ChineseCalendar()
    val months = listOf("正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊")
    val digits = "一二三四五六七八九十"
    val day = calendar.get(ChineseCalendar.DAY_OF_MONTH).coerceIn(1, 30)
    val name = when (day) {
        in 1..10 -> "初${digits[day - 1]}"
        in 11..19 -> "十${digits[day - 11]}"
        20 -> "二十"
        in 21..29 -> "廿${digits[day - 21]}"
        else -> "三十"
    }
    val leap = if (calendar.get(ChineseCalendar.IS_LEAP_MONTH) == 1) "闰" else ""
    return "农历$leap${months[calendar.get(ChineseCalendar.MONTH)]}月$name"
}

@Composable
internal fun ElderDesignHome(state: CompanionState, model: CompanionModel, models: HomeModels,
    navigation: ElderNavigationState, scale: Float, setScale: (Float) -> Unit, version: String,
    offlineContent: @Composable () -> Unit, elderDeviceSettings: @Composable (CompanionState) -> Unit,
    accountData: () -> Unit) {
    val tab = navigation.tab
    val family = homeFamily(state)
    val online = !state.offline && state.error.isBlank()
    val linked = online && family.isNotBlank()
    val subjects = homeSubjects(state, true)
    var sheet by remember(family, state.userId, linked) { mutableStateOf("") }
    var feature by remember(family, state.userId, linked) { mutableStateOf<HomeFeature?>(null) }
    val topic = remember(family, state.userId) { mutableStateOf("") }
    var voiceEntry by remember(family, state.userId) { mutableStateOf(false) }
    val tools by models.tools.state.collectAsState()
    val reminderState by models.reminders.state.collectAsState()
    val messagesState = models.messages?.state?.collectAsState()?.value ?: org.example.niannian.feature.message.MessageState()
    val unreadMessages = homeUnreadMessageCount(state, messagesState)
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(15_000) } }
    BindHomeModels(state, model, models, state.userId, feature)
    val ownTools = tools.takeIf { linked && it.family == family && it.owner == state.userId }
    LaunchedEffect(ownTools?.family, ownTools?.owner, tab, sheet) {
        if (ownTools != null && tab != ElderTab.CHAT) {
            models.tools.refreshPreferences()
            while (sheet.isBlank()) {
                delay(30_000)
                models.tools.refreshPreferences()
            }
        }
    }
    val canWrite = state.canChange(linked)
    val paused = ownTools?.let {
        it.paused.isNotBlank() && runCatching { LocalDate.now(ZoneId.of(it.timezone)).toString() == it.paused }.getOrDefault(false)
    } == true
    val canPause = canWrite && ownTools?.loaded == true && !ownTools.busy && (ownTools.cap > 0 || paused)
    val canVoice = state.selfPermissions.any { it.scope == "VOICE" && homeConsentGranted(it) }
    val canRecap = state.selfPermissions.any { it.scope == "CONVERSATION_SUMMARY" && homeConsentGranted(it) }
    fun select(next: ElderTab) {
        if (next == tab) return
        navigation.select(next)
        if (next != ElderTab.CHAT) { topic.value = ""; voiceEntry = false }
    }
    fun openChat(prompt: String = "", listen: Boolean = false) {
        topic.value = prompt
        voiceEntry = listen && linked && canVoice
        select(ElderTab.CHAT)
    }
    val tabs = ElderTab.entries
    androidx.activity.compose.BackHandler(enabled = tab != ElderTab.TODAY) { select(ElderTab.TODAY) }
    if (feature == HomeFeature.MESSAGES) {
        HomeFeatureSheet(HomeFeature.MESSAGES, state, models, subjects, true) { feature = null }
        return
    }
    Scaffold(containerColor = Paper, bottomBar = {
        HomeNavigation(tabs.map { it.label }, elderIcons, tab.ordinal, mapOf(ElderTab.MINE.ordinal to unreadMessages)) { select(tabs[it]) }
    }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
            key(tab, family, state.userId) {
                val chat = models.conversation
                if (tab == ElderTab.CHAT && linked && chat != null) {
                    ElderChat(chat, models.tools, family, state.userId, canRecap, topic, voiceEntry) { voiceEntry = false }
                } else HomePage(Modifier.fillMaxSize()) {
                    when (tab) {
                        ElderTab.TODAY -> {
                            if (!online || reminderState.offline) NianNianOfflineBanner(
                                "连接暂不可用。有效的本人提醒仍可在这里查看。", model::reload)
                            var weatherDescription by remember { mutableStateOf("") }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    HomeWeatherCard("${state.userId}:$family:${state.userId}", online) {
                                        weatherDescription = it
                                    }
                                }
                                SoftButton("字号 ${fontSizes.firstOrNull { it.first == scale }?.second ?: "标准"}") { sheet = "font" }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Caption(listOf(now.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)),
                                    lunarDate(), weatherDescription).filter { it.isNotBlank() }.joinToString(" · "))
                                PageTitle(timeGreeting(now.hour) + state.userName.takeIf { it.isNotBlank() }?.let { "，$it" }.orEmpty())
                            }
                            if (ownTools?.loaded == true && !ownTools.confirmed && ownTools.cap > 0) NianNianCard(color = Sage50) {
                                Text("✦ 家人提议了主动陪伴时段", style = MaterialTheme.typography.titleSmall, color = Sage700)
                                Caption("每天 ${ownTools.start}–${ownTools.end}，最多问候 ${ownTools.cap} 次。")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    NianNianSageButton("查看并确认", Modifier.weight(1f), canWrite && !ownTools.busy) { sheet = "proactive" }
                                    SoftButton("今天少打扰", Modifier.weight(1f), canPause && !paused) { models.tools.pause() }
                                }
                            }
                            NianNianHeroCard {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (linked) StatusTag(if (paused) "今日已开启少打扰" else "小念在线 · 随时陪聊")
                                        else StatusTag(if (online) "等待连接家庭" else "离线中", Persimmon50, Persimmon700)
                                        Text("想聊点什么，\n我一直在这儿听着呢", style = MaterialTheme.typography.headlineSmall)
                                    }
                                    CompanionAvatar(88.dp)
                                }
                                NianNianPrimaryButton(
                                    if (!online) "联网后即可聊天" else if (canVoice) "点击和念念说话" else "和念念聊聊",
                                    icon = if (canVoice) NianNianIcons.Mic else NianNianIcons.MessageCircle
                                ) { openChat(listen = true) }
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("聊聊午饭" to "陪我聊聊今天的午饭吧",
                                        "听小故事" to "给我讲个轻松的小故事",
                                        "防骗提醒" to "有人打电话让我转账发验证码，我该怎么处理？").forEach { (label, prompt) ->
                                        Surface(onClick = { openChat(prompt) }, shape = CircleShape,
                                            color = PaperCard.copy(alpha = .88f),
                                            border = BorderStroke(1.dp, Persimmon300.copy(alpha = .25f))) {
                                            Text(label, Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(NianNianIcons.ShieldCheck, null, Modifier.size(15.dp), tint = Sage700)
                                    Text("小念是 AI 助手", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = InkSoft)
                                    SoftButton(if (paused) "恢复问候" else "今天少打扰", enabled = canPause) {
                                        models.tools.setPaused(!paused)
                                    }
                                }
                                ownTools?.message?.takeIf { it.isNotBlank() && ownTools.summary.isBlank() }?.let { Caption(it) }
                            }
                            AccountMessages(state, model)
                            if (state.offline && family.isBlank()) {
                                Text("今日提醒", style = MaterialTheme.typography.headlineSmall)
                                offlineContent()
                            } else ElderReminderTimeline(models.reminders, family, state.userId, now.atZone(ZoneId.systemDefault()).toInstant())
                            Text("轻松一刻", style = MaterialTheme.typography.headlineSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                GameCard("🍊", "看图找一样", "活动眼力，轻松配对", Modifier.weight(1f)) { sheet = "match" }
                                GameCard("🍵", "老时光问答", "聊聊往事，温润记忆", Modifier.weight(1f)) { sheet = "recall" }
                            }
                            if (online && family.isBlank()) FamilyMembership(state, model, true)
                        }
                        ElderTab.CHAT -> {
                            PageTitle("聊聊")
                            NianNianEmptyState(
                                if (online) "连接家庭后和小念聊聊" else "暂时没有连上网络",
                                if (online) "请先用家人给您的邀请码加入家庭。" else "离线时仍可查看和记录本机的提醒。",
                                orb = true)
                            if (online && family.isBlank()) FamilyMembership(state, model, true)
                            else if (!online) NianNianPrimaryButton("重新连接", enabled = !state.busy, onClick = model::reload)
                        }
                        ElderTab.MEMORY -> {
                            PageTitle("家庭记忆", "点开卡片查看照片、补充记忆或纠错。")
                            MemoryPage(models.memories, family, state.userId, state.userId, linked, !online, !state.pendingWrite)
                            if (online && !linked) FamilyMembership(state, model, true)
                        }
                        ElderTab.MINE -> {
                            PageTitle("我的")
                            NianNianCard {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Surface(Modifier.size(46.dp), shape = CircleShape, color = Persimmon100, contentColor = Persimmon700) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(state.userName.take(1).ifBlank { "念" }, style = MaterialTheme.typography.titleLarge)
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(state.userName.ifBlank { "我的账号" }, style = MaterialTheme.typography.titleLarge)
                                        Caption(homeConnectionLabel(state))
                                    }
                                    if (linked) StatusTag("● 已连接") else if (!online) StatusTag("离线", Persimmon50, Persimmon700)
                                }
                            }
                            Surface(onClick = { sheet = "emergency" }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                shape = RoundedCornerShape(20.dp), color = DangerBackground, contentColor = Danger,
                                border = BorderStroke(1.5.dp, Color(0xFFE5B4AC))) {
                                Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(NianNianIcons.Phone, null, Modifier.size(18.dp))
                                    Text("紧急联系", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Text("查看  ›", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            NianNianCard {
                                Text("文字大小", style = MaterialTheme.typography.titleSmall)
                                Choices(fontSizes, scale, onSelect = setScale)
                                SettingsDivider()
                                NianNianSwitchRow("今天少打扰我", paused, "暂停今日主动问候，必要提醒继续", canPause) {
                                    models.tools.setPaused(it)
                                }
                            }
                            Caption("陪伴与本机设置")
                            NianNianCard(spacing = 0.dp) {
                                if (linked) {
                                    SettingsRow("家人留言", if (unreadMessages > 0) "有 $unreadMessages 条未读留言" else "查看与回复家人真人留言",
                                        onClick = { feature = HomeFeature.MESSAGES }) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            UnreadRedDot(visible = unreadMessages > 0)
                                            Text("›", color = InkMute)
                                        }
                                    }
                                    SettingsDivider()
                                }
                                SettingsRow("陪伴形象与声音", "柿子形象、照片角色与 AI 声音", onClick = { sheet = "appearance" })
                                SettingsDivider()
                                SettingsRow("紧急联系人", "管理紧急联络方式", onClick = { sheet = "contacts" })
                                SettingsDivider()
                                SettingsRow("本机提醒与后台通知", "管理提醒声音与通知权限", onClick = { sheet = "notifications" })
                                SettingsDivider()
                                SettingsRow("主动陪伴", "查看和确认家人提议的问候时段", onClick = { sheet = "proactive" })
                                SettingsDivider()
                                SettingsRow("设备与免手持设置", "管理待机和免手持体验", onClick = { sheet = "device" })
                                SettingsDivider()
                                SettingsRow("陪伴周报", "查看近期的陪伴小结与趋势", onClick = { sheet = "reports" })
                            }
                            if (linked) ElderPrivacy(state, model, true)
                            else NianNianEmptyState("隐私与授权", if (online) "加入家庭后可逐项设置授权。" else "连接恢复后可查看和修改授权。")
                            if (online) FamilyMembership(state, model, true)
                            AccountMessages(state, model)
                            NianNianCard(spacing = 0.dp) {
                                SettingsRow("数据与注销", "导出本人数据，或查看删除进度", onClick = accountData)
                            }
                            AccountExit(state, model, version)
                        }
                    }
                }
            }
        }
    }
    when (sheet) {
        "font" -> NianNianBottomSheet("调整字号", { sheet = "" }) {
            Choices(fontSizes, scale) { setScale(it); sheet = "" }
        }
        "appearance" -> NianNianBottomSheet("陪伴形象与声音", { sheet = "" }) {
            Caption("小念始终以 AI 身份陪伴。您可随时撤回对形象或声音的授权。")
            if (linked) {
                AvatarControls()
                SoftButton("管理我的声音", Modifier.fillMaxWidth()) { sheet = ""; feature = HomeFeature.VOICES }
            } else Caption("连接家庭后可管理自定义形象和声音。")
        }
        "contacts" -> NianNianBottomSheet("紧急联系人", { sheet = "" }) {
            if (linked) ContactSettingsPanel(model, family, state.pendingWrite)
            else Caption("连接家庭后可查看获准使用的紧急联系方式，紧急情况请使用系统电话。")
        }
        "emergency" -> NianNianBottomSheet("紧急联系与求助", { sheet = "" }) {
            if (linked && models.notifications != null) {
                ElderHelpCard(models.notifications, family, state.userId, !canWrite,
                    onVoice = { sheet = ""; openChat(listen = true) }, onProgress = { sheet = ""; feature = HomeFeature.NOTIFICATIONS })
                ElderSignalProgress(models.notifications) { sheet = ""; feature = HomeFeature.NOTIFICATIONS }
                SoftButton("紧急联系人设置", Modifier.fillMaxWidth()) { sheet = "contacts" }
            } else Caption("家庭联系信息当前不可用。需要立即帮助时请直接使用系统电话。")
        }
        "notifications" -> NianNianBottomSheet("本机提醒与后台通知", { sheet = "" }) {
            models.notificationSettings()
            ReminderNotificationControl(models.onNotifications)
            if (linked) SoftButton("管理我的提醒", Modifier.fillMaxWidth()) { sheet = ""; feature = HomeFeature.REMINDERS }
        }
        "device" -> NianNianBottomSheet("设备与免手持设置", { sheet = "" }) { elderDeviceSettings(state) }
        "proactive" -> NianNianBottomSheet("主动陪伴", { sheet = "" }) {
            if (ownTools != null) ProactiveSettings(models.tools, ownTools, elder = true, enabled = canWrite)
            else Caption("连接家庭后可查看陪伴时段。")
        }
        "reports" -> if (linked) HomeFeatureSheet(HomeFeature.REPORTS, state, models, subjects, true) { sheet = "" }
            else NianNianBottomSheet("互动统计与周报", { sheet = "" }) { Caption("连接家庭后可查看。") }
        "match" -> MatchGamePanel(1f, linked && canVoice) { sheet = "" }
        "recall" -> RecallPanel(models.memories, family, linked &&
            state.selfPermissions.any { it.scope == "FAMILY_MEMORY" && homeConsentGranted(it) }, 1f,
            onChat = if (linked) ({ prompt -> sheet = ""; openChat(prompt) }) else null) { sheet = "" }
    }
    feature?.let { HomeFeatureSheet(it, state, models, subjects, true) { feature = null } }
}

@Composable
private fun GameCard(icon: String, title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    NianNianCard(modifier, onClick = onClick) {
        Text(icon, fontSize = 26.sp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, color = InkMute, style = MaterialTheme.typography.bodySmall)
        }
    }
}
