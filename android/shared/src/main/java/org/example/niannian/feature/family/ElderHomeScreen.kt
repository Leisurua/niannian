package org.example.niannian.feature.family

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.example.niannian.feature.conversation.*
import org.example.niannian.feature.game.MatchGamePanel
import org.example.niannian.feature.game.RecallPanel
import org.example.niannian.feature.memory.MemoryPage
import org.example.niannian.feature.notification.ElderHelpCard
import org.example.niannian.feature.notification.ElderSignalProgress
import org.example.niannian.feature.reminder.*
import org.example.niannian.ui.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

private val elderIcons = listOf(NianNianIcons.Home, NianNianIcons.MessageCircle, NianNianIcons.Bell, NianNianIcons.User)
internal val fontSizes = listOf(1f to "标准", 1.12f to "大字", 1.24f to "特大")

internal fun timeGreeting(hour: Int): String = when (hour) {
    in 5..10 -> "早上好"
    in 11..12 -> "中午好"
    in 13..17 -> "下午好"
    in 18..23 -> "晚上好"
    else -> "夜深了"
}

@Composable
internal fun ElderDesignHome(state: CompanionState, model: CompanionModel, models: HomeModels,
    navigation: ElderNavigationState, scale: Float, setScale: (Float) -> Unit, version: String,
    offlineContent: @Composable () -> Unit, elderDeviceSettings: @Composable (CompanionState) -> Unit,
    accountData: () -> Unit) {
    val palette = LocalSlatePalette.current
    val tab = navigation.tab
    val tablet = LocalConfiguration.current.screenWidthDp >= 840
    val family = homeFamily(state)
    val online = !state.offline && state.error.isBlank()
    val linked = online && family.isNotBlank()
    val subjects = homeSubjects(state, true)
    var sheet by remember(family, state.userId, linked) { mutableStateOf("") }
    var feature by remember(family, state.userId, linked) { mutableStateOf<HomeFeature?>(null) }
    val topic = remember(family, state.userId) { mutableStateOf("") }
    var voiceEntry by remember(family, state.userId) { mutableStateOf(false) }
    var voiceSettingsEntry by remember(family, state.userId) { mutableStateOf(false) }
    var letters by remember(family, state.userId) { mutableStateOf(false) }
    val tools by models.tools.state.collectAsState()
    val reminderState by models.reminders.state.collectAsState()
    val messagesState = models.messages?.state?.collectAsState()?.value ?: org.example.niannian.feature.message.MessageState()
    val unreadMessages = homeUnreadMessageCount(state, messagesState)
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
        if (next != ElderTab.CHAT) {
            topic.value = ""
            voiceEntry = false
            voiceSettingsEntry = false
        }
    }
    fun openChat(prompt: String = "", listen: Boolean = false, settings: Boolean = false) {
        letters = false
        topic.value = prompt
        voiceSettingsEntry = settings
        voiceEntry = listen && linked && canVoice
        select(ElderTab.CHAT)
    }
    var schedule by rememberSaveable(family, state.userId) { mutableIntStateOf(0) }
    val tabs = ElderTab.entries
    androidx.activity.compose.BackHandler(enabled = tab != ElderTab.TODAY) { select(ElderTab.TODAY) }
    val toggleFont = { setScale(if (scale > 1f) 1f else 1.12f) }
    val showEmergency = { sheet = "emergency" }

    val mineLeft: @Composable () -> Unit = {
        AccountMessages(state, model)
        // Font scale selector (ProfileSettingsTab.tsx lines 106-145)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(NianNianIcons.Type, null, Modifier.size(14.dp), tint = palette.inkMute)
                Text("显示字号（实时生效）", color = palette.inkMute, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            SlateSegmentedControl(fontSizes, scale, onSelect = setScale)
        }

        // Compact Emergency Contact bar
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(DangerBackground)
                .clickable(role = Role.Button, onClick = showEmergency)
                .padding(horizontal = 15.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(Danger),
                contentAlignment = Alignment.Center,
            ) {
                Icon(NianNianIcons.Phone, null, Modifier.size(16.dp), tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text("紧急联系家人", color = Danger, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("有急事时快速通知或拨打家人电话", color = Danger.copy(alpha = 0.78f), fontSize = 11.5.sp)
            }
            Icon(NianNianIcons.ChevronRight, null, Modifier.size(18.dp), tint = Danger)
        }

        // Inline Core Privacy & Guarded Consent Toggles (ProfileSettingsTab.tsx lines 147-207)
        if (linked) {
            ElderInlinePrivacySection(state, model, linked)
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.subSurface)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("隐私与分项授权", color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (online) "加入家庭后，可在此逐项控制照片、语音和周报授权。" else "连上网络后可查看并调整家庭授权。",
                    color = palette.inkSoft,
                    fontSize = 13.sp,
                )
            }
        }

        if (canPause || paused) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.subSurface)
                    .padding(horizontal = 15.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("今天少打扰我", color = palette.ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("今天减少主动问候，重要提醒照常", color = palette.inkSoft, fontSize = 11.5.sp)
                }
                CompactSwitch(paused, canPause, palette.positive) { models.tools.setPaused(!paused) }
            }
        }
    }

    val mineRight: @Composable () -> Unit = {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(palette.subSurface)
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            SettingsRow("全部隐私与授权设置", "查看并管理全部 8 项详细权限", icon = NianNianIcons.ShieldCheck,
                iconBackground = Color.White, iconTint = palette.positive, onClick = { sheet = "privacy" })
            SettingsDivider()
            SettingsRow("小念的声音与形象", "挑喜欢的声音，把语速调慢一点", icon = NianNianIcons.Volume,
                iconBackground = Color.White, iconTint = palette.accent, onClick = { sheet = "appearance" })
            SettingsDivider()
            SettingsRow("平板与求助设备设置", "设置待机画面、免手持与求助按钮", icon = NianNianIcons.Settings,
                iconBackground = Color.White, iconTint = palette.inkSoft, onClick = { sheet = "device" })
            SettingsDivider()
            SettingsRow("数据与注销", "导出本人数据，或查看删除进度", icon = NianNianIcons.Shield,
                iconBackground = Color.White, iconTint = palette.inkSoft, onClick = accountData)
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ProfileOutlinedActionButton("切换或管理家庭 · 更多设置", NianNianIcons.RotateCcw) {
                sheet = "more"
            }
            AccountExit(state, model, version)
        }
    }

    val push: SlateHomePush? = when (sheet) {
        "privacy" -> { behind ->
            SlatePushPage("隐私与授权", "", { sheet = "" }, behind) {
                NianNianCard(color = Sage50, cornerRadius = 26.dp) {
                    Text("哪些内容给家人看，全由您说了算", style = MaterialTheme.typography.titleMedium, color = Sage700)
                    Text("随时可以关掉任何一项。您和小念聊天的原文不会直接给家人看。",
                        style = MaterialTheme.typography.bodyMedium, color = InkSoft)
                }
                AccountMessages(state, model)
                if (linked) ElderPrivacy(state, model, true)
                else NianNianEmptyState(if (online) "还没有加入家庭" else "暂时没有连上网络",
                    if (online) "加入家庭后，就能逐项选择愿意分享的内容。" else "连上网络后，就能查看和修改授权。")
            }
        }
        "more" -> { behind ->
            SlatePushPage("家庭与更多设置", "", { sheet = "" }, behind) {
                if (online) FamilyMembership(state, model, true)
                AccountMessages(state, model)
                NianNianCard(spacing = 0.dp, padding = PaddingValues(horizontal = 20.dp)) {
                    SettingsRow("紧急联系人", "查看家人的紧急联系电话", icon = NianNianIcons.Phone,
                        iconBackground = DangerBackground, iconTint = Danger, onClick = { sheet = "contacts" })
                    SettingsDivider()
                    SettingsRow("本机提醒与通知", "选择这台设备怎么提醒您", icon = NianNianIcons.Bell,
                        iconBackground = Sage50, iconTint = Sage700, onClick = { sheet = "notifications" })
                    SettingsDivider()
                    SettingsRow("主动陪伴", "和家人商量什么时候问候您", icon = NianNianIcons.Sun,
                        iconBackground = Persimmon50, iconTint = Persimmon600, onClick = { sheet = "proactive" })
                    SettingsDivider()
                    SettingsRow("设备与免手持设置", "设置待机和免手持使用", icon = NianNianIcons.Settings,
                        onClick = { sheet = "device" })
                    SettingsDivider()
                    SettingsRow("陪伴周报", "看看这一周的陪伴小结", icon = NianNianIcons.Chart,
                        iconBackground = Sage50, iconTint = Sage700, enabled = linked, onClick = { sheet = ""; feature = HomeFeature.REPORTS })
                }
            }
        }
        "contacts" -> { behind ->
            SlatePushPage("紧急联系人", "", { sheet = "" }, behind) {
                if (linked) ContactSettingsPanel(model, family, state.pendingWrite)
                else Caption("连接家庭后可查看获准使用的紧急联系方式，紧急情况请使用系统电话。")
            }
        }
        "notifications" -> { behind ->
            SlatePushPage("本机提醒与通知", "", { sheet = "" }, behind) {
                models.notificationSettings()
                ReminderNotificationControl(models.onNotifications)
                if (linked) SoftButton("管理我的提醒", Modifier.fillMaxWidth()) { sheet = ""; feature = HomeFeature.REMINDERS }
            }
        }
        "device" -> { behind ->
            SlatePushPage("设备与免手持设置", "", { sheet = "" }, behind) { elderDeviceSettings(state) }
        }
        "match" -> { behind -> MatchGamePanel(1f, linked && canVoice, behind) { sheet = "" } }
        "recall" -> { behind ->
            RecallPanel(models.memories, family, linked &&
                state.selfPermissions.any { it.scope == "FAMILY_MEMORY" && homeConsentGranted(it) }, 1f,
                onChat = if (linked) ({ prompt -> sheet = ""; openChat(prompt) }) else null, behind = behind) { sheet = "" }
        }
        "avatar" -> { behind ->
            SlatePushPage("数字人形象工坊", "给小念挑个喜欢的样子", { sheet = "" }, behind) {
                val portrait = state.selfPermissions.firstOrNull { it.scope == "PORTRAIT" && homeConsentGranted(it) }
                AvatarStudio(canWrite, portrait != null) { portrait?.let { model.revoke(it.id) } }
            }
        }
        "appearance" -> { behind ->
            SlatePushPage("小念的声音与形象", "选个喜欢的样子", { sheet = "" }, behind) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Caption("小念始终以 AI 身份陪伴。您可随时撤回对形象或声音的授权。")
                    if (linked) {
                        SettingsRow("数字人形象工坊", "看看小念的四种表情", onClick = { sheet = "avatar" })
                        SettingsDivider()
                        SettingsRow("家人音色库", "试听喜欢的声音，也能调语速",
                            onClick = { sheet = ""; feature = HomeFeature.VOICES })
                    } else Caption("加入家庭后，就能挑选小念的声音和形象。")
                }
            }
        }
        else -> when {
            linked && feature != null -> { behind ->
                feature?.let { HomeFeaturePage(it, state, models, subjects, true, behind) { feature = null } }
            }
            else -> null
        }
    }

    val content: @Composable (Modifier) -> Unit = { modifier ->
        var homeExpanded by rememberSaveable { mutableStateOf(false) }
        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        Box(modifier) {
            SlateHomeContainer(
                state, tabs.map { it.label }, elderIcons, tab.ordinal,
                mapOf(ElderTab.CHAT.ordinal to unreadMessages), { select(tabs[it]); homeExpanded = false }, tablet,
                hideDock = (tab == ElderTab.TODAY && homeExpanded) || imeOpen,
                push = push,
            ) { countdown, today, openCountdown ->
                key(family, state.userId) {
                    if (tab == ElderTab.TODAY) {
                        SlateHomeHeroSheet(
                            state, models, state.userId, state.userName, countdown, today,
                            tablet = tablet,
                            actions = listOf(
                                SlateHomeAction("轻松配对游戏", "活动眼力，轻松配对", NianNianIcons.Sun) { sheet = "match" },
                                SlateHomeAction("温暖回忆引导", "聊聊从前的事", NianNianIcons.HeartOutline) { sheet = "recall" },
                                SlateHomeAction("数字人形象", "挑个喜欢的小念", NianNianIcons.User, linked) { sheet = "avatar" },
                                SlateHomeAction("家人音色", "选熟悉的声音朗读", NianNianIcons.Volume, linked) { feature = HomeFeature.VOICES },
                                SlateHomeAction("快速联系家人", "有急事时点这里", NianNianIcons.Phone, open = showEmergency),
                            ),
                            primary = { openChat(listen = true) }, openAppearance = { sheet = "avatar" },
                            openCountdown = openCountdown, openMessages = { feature = HomeFeature.MESSAGES },
                            openPhotos = { schedule = 2; select(ElderTab.MEMORY) },
                            addReminder = ({ sheet = "new-reminder" }).takeIf { canWrite },
                            onExpandedChange = { homeExpanded = it },
                        ) {
                            if (!online || reminderState.offline) NianNianOfflineBanner(
                                "暂时没有连上网络。您仍可查看已保存的提醒。", model::reload)
                            if (state.offline && family.isBlank()) offlineContent()
                            AccountMessages(state, model, showNotice = false)
                            if (online && !linked) FamilyMembership(state, model, true)
                            if (linked) {
                                Text("和柿子小念聊聊", style = MaterialTheme.typography.titleMedium)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    SlateHomePill("今天的安排") { openChat("今天有什么安排？") }
                                    SlateHomePill("听个故事") { openChat("给我讲个轻松的小故事") }
                                    SlateHomePill("防骗提醒") { openChat("陌生电话要验证码怎么办？") }
                                }
                            }
                            if (ownTools?.loaded == true && !ownTools.confirmed && ownTools.cap > 0) {
                                Caption("家人提议每天 ${ownTools.start}–${ownTools.end} 问候您，最多 ${ownTools.cap} 次。")
                                SlateHomePill("查看并确认", enabled = canWrite && !ownTools.busy) { sheet = "proactive" }
                            }
                            if (canPause) SlateHomePill(if (paused) "恢复问候" else "今天少打扰") { models.tools.setPaused(!paused) }
                        }
                    } else {
                        var showQuickAddReminder by remember(family, state.userId) { mutableStateOf(false) }
                        var weeklyHeader by remember(family, state.userId) { mutableStateOf<WeeklyHeaderSummary?>(null) }
                        val todayCards = remember(state, reminderState) {
                            homeReminderCards(state, reminderState).filter {
                                val time = ZonedDateTime.parse(it.time)
                                time.toLocalDate() == LocalDate.now(time.zone) || it.due && it.status !in setOf("DONE", "SKIPPED")
                            }
                        }
                        val doneToday = todayCards.count { it.status == "DONE" }

                        Crossfade(tab, Modifier.fillMaxSize(), animationSpec = tween(180), label = "Elder navigation") { page ->
                            when (page) {
                                ElderTab.TODAY -> Unit
                                ElderTab.CHAT -> {
                                    ElderChatScreen(
                                        model = models.conversation,
                                        tools = models.tools,
                                        family = family,
                                        user = state.userId,
                                        linked = linked,
                                        active = tab == ElderTab.CHAT,
                                        canRecap = canRecap,
                                        topic = topic,
                                        startWithVoice = voiceEntry,
                                        startWithSettings = voiceSettingsEntry,
                                        unreadMessages = unreadMessages,
                                        letters = letters,
                                        onLettersChange = { letters = it },
                                        tablet = tablet,
                                        openVoiceLibrary = { feature = HomeFeature.VOICES },
                                        voiceOpened = { voiceEntry = false },
                                        lettersContent = {
                                            Letters(
                                                state, models, true,
                                                bottomDockPadding = if (tablet) 16.dp else 104.dp,
                                                recipientHint = "给家人回一句留言…",
                                            )
                                        },
                                        unlinkedContent = {
                                            Column(
                                                Modifier
                                                    .fillMaxSize()
                                                    .verticalScroll(rememberScrollState())
                                                    .navigationBarsPadding()
                                                    .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = if (tablet) 24.dp else SlateDockClearance),
                                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                            ) {
                                                NianNianEmptyState(
                                                    if (online) "连接家庭后和小念聊聊" else "暂时没有连上网络",
                                                    if (online) "请先用家人给您的配对码加入家庭。" else "离线时仍可查看和记录本机的提醒。",
                                                    orb = true,
                                                )
                                                if (online && family.isBlank()) FamilyMembership(state, model, true)
                                                else if (!online) NianNianPrimaryButton("重新连接", enabled = !state.busy, onClick = model::reload)
                                            }
                                        },
                                    )
                                }
                                ElderTab.MEMORY -> {
                                    SlateHeaderScaffold(
                                        tablet = tablet,
                                        header = {
                                            Column(
                                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text(
                                                            when (schedule) {
                                                                1 -> weeklyHeader?.let { "${it.weekLabel}获准关怀周报 · ${it.rangeText}" } ?: "获准关怀周报"
                                                                2 -> "家庭照片与温暖回忆"
                                                                else -> "今日生活节奏"
                                                            },
                                                            color = Color.White.copy(alpha = 0.55f),
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            maxLines = 1,
                                                        )
                                                        RollingMetric(
                                                            text = when (schedule) {
                                                                1 -> weeklyHeader?.metricText ?: "获准关怀周报"
                                                                2 -> "家庭相册"
                                                                else -> "$doneToday / ${todayCards.size} 已完成"
                                                            },
                                                            size = 26.sp,
                                                            color = Color.White,
                                                        )
                                                    }
                                                    if (linked && canWrite) {
                                                        SlateHeaderIconButton(
                                                            icon = if (showQuickAddReminder && schedule == 0) NianNianIcons.Close else NianNianIcons.Plus,
                                                            contentDescription = "新增提醒",
                                                        ) {
                                                            schedule = 0
                                                            showQuickAddReminder = !showQuickAddReminder
                                                        }
                                                    }
                                                }
                                                SlateHeaderSegmentedControl(
                                                    options = listOf(0 to "今日提醒", 1 to "独立周报", 2 to "相册"),
                                                    selected = schedule,
                                                ) { schedule = it }
                                            }
                                        },
                                        content = {
                                            Column(
                                                Modifier
                                                    .fillMaxSize()
                                                    .verticalScroll(rememberScrollState())
                                                    .navigationBarsPadding()
                                                    .padding(
                                                        start = if (tablet) 28.dp else 24.dp,
                                                        end = if (tablet) 28.dp else 24.dp,
                                                        top = 20.dp,
                                                        bottom = if (tablet) 24.dp else SlateDockClearance,
                                                    ),
                                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                            ) {
                                                when (schedule) {
                                                    0 -> {
                                                        AnimatedVisibility(showQuickAddReminder && linked && canWrite) {
                                                            QuickAddReminderCard(
                                                                models.reminders, family, state.userId, state.userId, canWrite,
                                                                onOpenFullEditor = { sheet = "new-reminder" },
                                                                onClose = { showQuickAddReminder = false },
                                                            )
                                                        }
                                                        ElderReminderTimeline(models.reminders, family, state.userId)
                                                    }
                                                    1 -> {
                                                        if (linked) {
                                                            WeeklyReportPanel(
                                                                models.tools, family, subjects, true,
                                                                state.pendingWrite, state.permissions.toString() + state.selfPermissions.toString(),
                                                                onSummaryChanged = { weeklyHeader = it },
                                                            )
                                                        } else {
                                                            NianNianEmptyState("连接家庭后查看周报", "加入家庭并开启周报后，就能看到每周互动与提醒汇总。", orb = true)
                                                        }
                                                    }
                                                    else -> MemoryPage(models.memories, family, state.userId, state.userId, linked, !online, !state.pendingWrite)
                                                }
                                                if (online && !linked) FamilyMembership(state, model, true)
                                            }
                                        },
                                    )
                                }
                                ElderTab.MINE -> {
                                    SlateHeaderScaffold(
                                        tablet = tablet,
                                        header = {
                                            ProfileDarkHeader(
                                                state = state,
                                                model = model,
                                                elder = true,
                                                linked = linked,
                                                onOpenJoinFamily = { sheet = "more" },
                                            )
                                        },
                                        content = {
                                            Column(
                                                Modifier
                                                    .fillMaxSize()
                                                    .verticalScroll(rememberScrollState())
                                                    .navigationBarsPadding()
                                                    .padding(
                                                        start = if (tablet) 28.dp else 24.dp,
                                                        end = if (tablet) 28.dp else 24.dp,
                                                        top = 20.dp,
                                                        bottom = if (tablet) 24.dp else SlateDockClearance,
                                                    ),
                                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                            ) {
                                                ElderHomeColumns(tablet, mineLeft, mineRight)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (tablet) {
        SlateSystemBars(darkStatusIcons = true)
        Row(Modifier.fillMaxSize().safeDrawingPadding()) {
            ElderNavigationRail(tab, scale > 1f, unreadMessages, { select(it) }, toggleFont, showEmergency)
            content(Modifier.weight(1f).fillMaxHeight())
        }
    } else content(Modifier.fillMaxSize())
    when (sheet) {
        "new-reminder" -> ReminderCreationSheet(models.reminders, family, state.userId, state.userId, canWrite) { sheet = "" }
        "emergency" -> NianNianBottomSheet("紧急联系与求助", { sheet = "" }) {
            if (linked && models.notifications != null) {
                ElderHelpCard(models.notifications, family, state.userId, !canWrite,
                    onVoice = { sheet = ""; openChat(listen = true) }, onProgress = { sheet = ""; feature = HomeFeature.NOTIFICATIONS })
                ElderSignalProgress(models.notifications) { sheet = ""; feature = HomeFeature.NOTIFICATIONS }
                SoftButton("紧急联系人设置", Modifier.fillMaxWidth()) { sheet = "contacts" }
            } else Caption("家庭联系信息当前不可用。需要立即帮助时请直接使用系统电话。")
        }
        "proactive" -> NianNianBottomSheet("主动陪伴", { sheet = "" }) {
            if (ownTools != null) ProactiveSettings(models.tools, ownTools, elder = true, enabled = canWrite)
            else Caption("连接家庭后可查看陪伴时段。")
        }
    }
}

@Composable
private fun ElderNavigationRail(selected: ElderTab, large: Boolean, unreadMessages: Int, select: (ElderTab) -> Unit,
    toggleFont: () -> Unit, emergency: () -> Unit) {
    Surface(Modifier.width(96.dp).fillMaxHeight(), color = PaperCard, shadowElevation = 2.dp) {
        BoxWithConstraints {
            val railHeight = maxHeight
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = railHeight)
                .padding(horizontal = 8.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.fillMaxWidth().selectableGroup(),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(Modifier.size(44.dp), RoundedCornerShape(16.dp), color = Persimmon500,
                        contentColor = Color.White, shadowElevation = 3.dp) {
                        Box(contentAlignment = Alignment.Center) { Text("念", style = MaterialTheme.typography.titleLarge) }
                    }
                    Spacer(Modifier.height(6.dp))
                    ElderTab.entries.forEachIndexed { index, tab ->
                        val active = selected == tab
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .background(if (active) Persimmon50 else Color.Transparent)
                            .selectable(active, role = Role.Tab) { select(tab) }.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val tint = if (active) Persimmon600 else InkSoft
                            Box {
                                Icon(elderIcons[index], null, Modifier.size(22.dp), tint = tint)
                                UnreadRedDot(tab == ElderTab.CHAT && unreadMessages > 0, Modifier.align(Alignment.TopEnd))
                            }
                            Text(tab.label, color = tint, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RailAction(if (large) "大字中" else "调大字", NianNianIcons.Type,
                        if (large) Persimmon50 else Paper, if (large) Persimmon700 else InkSoft, toggleFont)
                    RailAction("急事呼叫", NianNianIcons.Phone, DangerBackground, Danger, emergency)
                }
            }
        }
    }
}

@Composable
private fun RailAction(label: String, icon: ImageVector, color: Color, tint: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        color = color, contentColor = tint) {
        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ElderHomeColumns(tablet: Boolean, left: @Composable () -> Unit, right: @Composable () -> Unit) {
    if (tablet) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(0.45f), verticalArrangement = Arrangement.spacedBy(14.dp)) { left() }
            Column(Modifier.weight(0.55f), verticalArrangement = Arrangement.spacedBy(14.dp)) { right() }
        }
    } else {
        left()
        right()
    }
}

