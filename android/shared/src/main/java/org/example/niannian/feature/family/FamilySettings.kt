package org.example.niannian.feature.family

import android.content.ClipData
import android.content.Intent
import org.example.niannian.data.ConnectionPolicy
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.example.niannian.ui.*

internal val familyRoles = listOf("ELDER", "CHILD", "CAREGIVER", "EMERGENCY_CONTACT")

internal val consentLabels = linkedMapOf(
    "VOICE" to "语音处理", "PORTRAIT" to "照片肖像授权", "FAMILY_MEMORY" to "家庭记忆",
    "HEALTH_MEDICATION" to "健康与用药信息", "CONVERSATION_SUMMARY" to "交流摘要",
    "CAMERA_PROXIMITY" to "摄像头存在检测", "NOTIFICATION_TO_FAMILY" to "向家人发送关注提示",
    "INTERACTION_STATS" to "互动统计与周报"
)

private val selfScopes = listOf("VOICE", "PORTRAIT", "FAMILY_MEMORY", "HEALTH_MEDICATION", "CONVERSATION_SUMMARY", "INTERACTION_STATS")

internal fun CompanionState.canChange(online: Boolean) = online && !busy && !pendingWrite

@Composable
internal fun ProfileDarkHeader(
    state: CompanionState,
    model: CompanionModel,
    elder: Boolean,
    linked: Boolean,
    elderName: String = "",
    onOpenJoinFamily: () -> Unit = {},
) {
    val context = LocalContext.current
    val palette = LocalSlatePalette.current
    var inviteStep by remember(state.selected?.id, state.userId) { mutableStateOf("") }
    val editableInvite = state.canChange(linked) && state.canManageMembers

    val displayName = state.userName.ifBlank { if (elder) "长辈账号" else "家人账号" }
    val avatarChar = if (elder) displayName.take(1) else displayName.takeLast(1)
    val subtitle = if (elder) {
        state.selected?.takeIf { it.status == "ACTIVE" }?.let { "${it.name} · 长辈陪伴端" } ?: "长辈陪伴端"
    } else {
        if (linked && elderName.isNotBlank()) "家属守护端 · 关联长辈：$elderName" else "家属守护端"
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(avatarChar, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(displayName, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Color.White.copy(alpha = 0.62f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        // Frosted glass Family Pairing Code / Connection card (ProfileSettingsTab.tsx lines 86-97)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (!elder && state.invite.isNotBlank()) {
                val code = ConnectionPolicy.displayPairingCode(state.invite)
                Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("家庭入家配对码", color = Color.White.copy(alpha = 0.58f), fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (code.length == 8) code.chunked(4).joinToString("-") else code,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.5.sp,
                        maxLines = 1,
                    )
                    Text(
                        "10 分钟内有效 · 可使用 1 次",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
                FrostedCopyDoneButton(
                    onCopy = {
                        val clip = ClipData.newPlainText("家庭邀请码", code)
                        if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply {
                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                        }
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                    },
                )
            } else if (!elder) {
                Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("家庭入家配对码", color = Color.White.copy(alpha = 0.58f), fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    Text(
                        when {
                            !linked -> "先创建或加入家庭后生成"
                            state.canManageMembers -> "邀请长辈或家人加入「${state.selected?.name ?: "家庭"}」"
                            else -> "已加入「${state.selected?.name ?: "家庭"}」"
                        },
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (state.canManageMembers && linked) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.16f))
                            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                            .clickable(enabled = editableInvite, role = Role.Button) { inviteStep = "role" }
                            .padding(horizontal = 13.dp, vertical = 8.dp),
                    ) {
                        Text(
                            if (state.busy) "生成中…" else "生成配对码",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else if (!linked) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.16f))
                            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                            .clickable(role = Role.Button, onClick = onOpenJoinFamily)
                            .padding(horizontal = 13.dp, vertical = 8.dp),
                    ) {
                        Text("连接家庭", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                // Elder frosted pairing / family connection card
                Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("家庭入家配对", color = Color.White.copy(alpha = 0.58f), fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (linked) "已连接「${state.selected?.name ?: "我的家庭"}」· 本人掌控授权"
                        else "输入家人给您的配对码加入家庭",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (linked) Color(0x3310B981) else Color.White.copy(alpha = 0.16f))
                        .border(1.dp, if (linked) Color(0x4534D399) else Color.White.copy(alpha = 0.20f), CircleShape)
                        .clickable(role = Role.Button, onClick = onOpenJoinFamily)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        if (linked) "管理家庭" else "输入配对码",
                        color = if (linked) Color(0xFF6EE7B7) else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    if (inviteStep == "role" && editableInvite) {
        NianNianBottomSheet("选择受邀成员的角色", { inviteStep = "" }) {
            Caption("生成后配对码会直接显示在顶部卡片，十分钟内可使用一次。")
            familyRoles.forEach { role ->
                SoftButton(roleLabel(role), Modifier.fillMaxWidth()) {
                    inviteStep = ""
                    model.inviteMember(role)
                }
            }
        }
    }
}

@Composable
internal fun ProfileOutlinedActionButton(
    label: String,
    icon: ImageVector,
    color: Color = LocalSlatePalette.current.ink,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalSlatePalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, palette.line, RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (enabled) color else palette.inkMute,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Icon(icon, null, Modifier.size(17.dp), tint = if (enabled) color.copy(alpha = 0.72f) else palette.inkMute)
    }
}

@Composable
internal fun ElderInlinePrivacySection(
    state: CompanionState,
    model: CompanionModel,
    available: Boolean,
) {
    val palette = LocalSlatePalette.current
    var change by remember(state.userId, state.selected?.id) { mutableStateOf<PrivacyChange?>(null) }
    val editable = state.canChange(available)
    val creatorReady = editable && state.creator.isNotBlank() && state.creator != state.userId

    val memoryEntry = state.permissions.find { it.scope == "FAMILY_MEMORY" }
    val summaryEntry = state.permissions.find { it.scope == "CONVERSATION_SUMMARY" }
    val voiceEntry = state.selfPermissions.find { it.scope == "VOICE" }
    val statsEntry = state.selfPermissions.find { it.scope == "INTERACTION_STATS" }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(NianNianIcons.Shield, null, Modifier.size(14.dp), tint = palette.inkMute)
            Text(
                "隐私与分项授权（随时可撤回）",
                color = palette.inkMute,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // 1. Guarded Switch: 家庭照片与记忆共享
        val memoryGranted = memoryEntry?.let(::homeConsentGranted) == true
        InlineConsentCard(
            title = "家庭照片与记忆共享",
            desc = "涉及家庭私密照片权限，轻点掀开防误触保护盖再切换",
        ) {
            key(state.userId, state.selected?.id, state.creator, "FAMILY_MEMORY") {
                CompactGuardedSwitch(memoryGranted, creatorReady, palette.positive) {
                    if (memoryGranted) model.revoke(requireNotNull(memoryEntry).id) else model.grant("FAMILY_MEMORY")
                }
            }
        }

        // 2. Guarded Switch: 向家人分享交流小结
        val summaryGranted = summaryEntry?.let(::homeConsentGranted) == true
        InlineConsentCard(
            title = "向家人分享交流小结",
            desc = "仅向已授权家属展示精简生活话题，不公开原始对话",
        ) {
            key(state.userId, state.selected?.id, state.creator, "CONVERSATION_SUMMARY") {
                CompactGuardedSwitch(summaryGranted, creatorReady, palette.positive) {
                    if (summaryGranted) model.revoke(requireNotNull(summaryEntry).id) else model.grant("CONVERSATION_SUMMARY")
                }
            }
        }

        // 3. Switch: 语音说话与朗读
        val voiceGranted = voiceEntry?.let(::homeConsentGranted) == true
        InlineConsentCard(
            title = "语音说话与朗读",
            desc = "使用语音输入和小念朗读，应用不保存录音",
        ) {
            CompactSwitch(voiceGranted, editable, palette.positive) {
                change = PrivacyChange("VOICE", true, voiceEntry)
            }
        }

        // 4. Switch: 互动统计与周报
        val statsGranted = statsEntry?.let(::homeConsentGranted) == true
        InlineConsentCard(
            title = "互动统计与周报",
            desc = "仅用于整理每周陪伴节奏，不保留聊天原文",
        ) {
            CompactSwitch(statsGranted, editable, palette.positive) {
                change = PrivacyChange("INTERACTION_STATS", true, statsEntry)
            }
        }
    }

    if (available) change?.let { request ->
        val label = consentLabels.getValue(request.scope)
        val revoke = request.existing?.let(::homeConsentGranted) == true
        val explanation = when {
            request.scope == "VOICE" && revoke -> "语音说话和朗读会停止，您仍可打字聊天。"
            request.scope == "VOICE" -> "允许通过语音说话并收听朗读，应用不保存录音。"
            request.scope == "INTERACTION_STATS" && revoke -> "关闭后将停止记录并清理已有周报统计，不影响正常聊天。"
            else -> "仅用于生成陪伴周报（保留 35 天），不留存聊天原文。分享给家人需单独开启。"
        }
        Confirm(if (revoke) "撤回$label？" else "允许$label？", explanation, { change = null },
            if (revoke) "确认撤回" else "确认允许", editable) {
            if (revoke) model.revoke(requireNotNull(request.existing).id)
            else if (request.self) model.grantSelf(request.scope)
            else model.grant(request.scope)
        }
    } else LaunchedEffect(Unit) { change = null }
}

@Composable
private fun InlineConsentCard(
    title: String,
    desc: String,
    control: @Composable () -> Unit,
) {
    val palette = LocalSlatePalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.subSurface)
            .padding(horizontal = 15.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = palette.ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, color = palette.inkSoft, fontSize = 11.5.sp, lineHeight = 16.sp)
        }
        control()
    }
}

@Composable
internal fun FamilyMembership(state: CompanionState, model: CompanionModel, online: Boolean, showHeading: Boolean = true) {
    var sheet by remember { mutableStateOf("") }
    val enabled = state.canChange(online)
    NianNianCard(spacing = 0.dp) {
        if (showHeading) {
            Text(state.selected?.name ?: "还没有选择家庭", style = MaterialTheme.typography.titleLarge)
            Caption(state.selected?.let { "${roleLabel(it.role)} · ${membershipLabel(it.status)}" } ?:
                if (model.elder) "使用家人提供的邀请码加入。" else "创建新家庭，或使用家人提供的邀请码加入。")
        }
        if (state.families.size > 1) {
            SettingsRow("切换家庭", "选择当前要查看的家庭", enabled, icon = NianNianIcons.User,
                iconBackground = Sage50, iconTint = Sage700, onClick = { sheet = "switch" })
            SettingsDivider()
        }
        if (!model.elder) SettingsRow("创建家庭", "开启一个新的家庭空间", enabled, icon = NianNianIcons.Home,
            iconBackground = Sage50, iconTint = Sage700, onClick = { sheet = "create" })
        SettingsRow("输入邀请码", "和家人核对后加入家庭", enabled, icon = NianNianIcons.HeartHandshake,
            iconBackground = Persimmon50, iconTint = Persimmon600, onClick = { sheet = "join" })
        if (state.selected?.status == "PENDING") {
            if (state.invitationInviter.isNotBlank()) Caption("邀请人 · ${state.invitationInviter}")
            Caption("请向提供邀请码的家人核对身份、家庭名称和角色。加入后可逐项决定授权。")
            NianNianPrimaryButton("我已核对，确认加入", enabled = enabled) { model.confirmInvitation() }
        }
    }
    if (online && sheet.isNotBlank()) {
        val close = { sheet = "" }
        when (sheet) {
            "switch" -> NianNianBottomSheet("切换家庭", close) {
                state.families.forEach { family ->
                    OutlinedButton(onClick = { model.choose(family.id); close() }, enabled = enabled,
                        modifier = Modifier.fillMaxWidth()) { Text("${family.name} · ${membershipLabel(family.status)}") }
                }
            }
            "create" -> NianNianBottomSheet("创建家庭", close) {
                var name by remember { mutableStateOf("") }
                Field(name, { name = it.take(80) }, "家庭称呼")
                NianNianSageButton("创建", enabled = enabled && name.isNotBlank()) { model.createFamily(name.trim()); close() }
            }
            "join" -> NianNianBottomSheet("核对邀请码", close) {
                var code by remember { mutableStateOf("") }
                Field(code, { code = it.take(240) }, "家人给您的邀请码")
                NianNianPrimaryButton("读取并核对家庭", enabled = enabled && code.isNotBlank()) {
                    model.inspectInvitation(code.trim()); close()
                }
            }
        }
    } else if (!online) LaunchedEffect(Unit) { sheet = "" }
}

@Composable
internal fun AccountMessages(state: CompanionState, model: CompanionModel, showNotice: Boolean = true) {
    if (state.error.isNotBlank()) {
        Text(state.error, color = Danger)
        SoftButton("重新连接", enabled = !state.busy, onClick = model::reload)
    }
    val notice = state.message.trim()
    if (showNotice && notice.isNotBlank() && notice != "已登录。") Caption(notice)
    if (state.pendingWrite) {
        Caption("上次的操作还没确认。可以再试一次，同一件事只会办一次。")
        SoftButton("重试上次操作", enabled = !state.busy, onClick = model::retry)
    }
}

@Composable
internal fun AccountExit(state: CompanionState, model: CompanionModel, version: String) {
    var all by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ProfileOutlinedActionButton(
            label = "退出登录",
            icon = NianNianIcons.LogOut,
            color = Color(0xFFE11D48),
            enabled = !state.busy,
            onClick = { model.logout() },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "退出所有设备",
                Modifier
                    .clip(CircleShape)
                    .clickable(enabled = !state.busy && !state.offline, role = Role.Button) { all = true }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                color = LocalSlatePalette.current.inkMute,
                fontSize = 12.sp,
            )
            Text("版本 $version", color = LocalSlatePalette.current.inkMute, fontSize = 11.5.sp)
        }
    }
    if (all) Confirm("退出所有设备？", "其他设备需要重新登录才能继续使用。", { all = false },
        label = "退出所有设备", enabled = !state.busy && !state.offline) { model.logout(true) }
}

private data class PrivacyChange(val scope: String, val self: Boolean, val existing: Permission?)

@Composable
internal fun ElderPrivacy(state: CompanionState, model: CompanionModel, available: Boolean) {
    var change by remember(state.userId, state.selected?.id) { mutableStateOf<PrivacyChange?>(null) }
    val editable = state.canChange(available)
    Caption("隐私与授权中心 · 仅本人可改")
    NianNianCard(spacing = 0.dp) {
        Text("我与小念的交流", style = MaterialTheme.typography.titleSmall)
        selfScopes.forEachIndexed { index, scope ->
            if (index > 0) SettingsDivider()
            val entry = state.selfPermissions.find { it.scope == scope }
            val label = when (scope) {
                "VOICE" -> "语音说话与朗读"
                "FAMILY_MEMORY" -> "交流中引用家庭记忆"
                "CONVERSATION_SUMMARY" -> "生成我的会话回顾"
                else -> consentLabels.getValue(scope)
            }
            val description = when (scope) {
                "VOICE" -> "使用语音输入和朗读，应用不保存录音"
                "FAMILY_MEMORY" -> "仅引用已确认的家庭记忆"
                "CONVERSATION_SUMMARY" -> "仅保留简要主题，24 小时后自动清理"
                else -> permissionLabel(entry)
            }
            NianNianSwitchRow(label, entry?.let(::homeConsentGranted) == true, description,
                editable) { change = PrivacyChange(scope, true, entry) }
        }
    }
    NianNianCard(spacing = 0.dp) {
        Text("分享给家人的权限", style = MaterialTheme.typography.titleSmall)
        Caption("分享对象是当前家庭的创建者。交流小结和关注提醒分别开启。")
        consentLabels.entries.forEachIndexed { index, (scope, label) ->
            if (index > 0) SettingsDivider()
            val entry = state.permissions.find { it.scope == scope }
            val title = if (scope == "CONVERSATION_SUMMARY") "向家人分享交流小结" else label
            if (scope in setOf("FAMILY_MEMORY", "CONVERSATION_SUMMARY")) {
                val granted = entry?.let(::homeConsentGranted) == true
                key(state.userId, state.selected?.id, state.creator, scope) {
                    GuardedSwitch(title, if (granted) "已分享 · 关闭后家人将不能查看" else "未分享 · 开启后家庭创建者可查看",
                        granted, editable && state.creator.isNotBlank() && state.creator != state.userId) {
                        if (granted) model.revoke(requireNotNull(entry).id) else model.grant(scope)
                    }
                }
            } else NianNianSwitchRow(title, entry?.let(::homeConsentGranted) == true, permissionLabel(entry),
                editable && state.creator.isNotBlank() && state.creator != state.userId) {
                change = PrivacyChange(scope, false, entry)
            }
        }
    }
    if (available) change?.let { request ->
        val label = consentLabels.getValue(request.scope)
        val revoke = request.existing?.let(::homeConsentGranted) == true
        val explanation = when {
            !request.self && revoke -> "关闭后，家庭创建者将不再可见此项内容。"
            !request.self -> "允许家庭创建者查看「$label」，您随时可以关闭。"
            request.scope == "VOICE" && revoke -> "语音说话和朗读会停止，您仍可打字聊天。"
            request.scope == "VOICE" -> "允许通过语音说话并收听朗读，应用不保存录音。"
            request.scope == "CONVERSATION_SUMMARY" && revoke -> "关闭后将停止生成并清理已有回顾，不影响正常聊天。"
            request.scope == "CONVERSATION_SUMMARY" -> "仅保存简要主题（最长 24 小时），不留存聊天原文。分享给家人需单独开启。"
            request.scope == "INTERACTION_STATS" && revoke -> "关闭后将停止记录并清理已有周报统计，不影响正常聊天。"
            request.scope == "INTERACTION_STATS" -> "仅用于生成陪伴周报（保留 35 天），不留存聊天原文。分享给家人需单独开启。"
            request.scope == "PORTRAIT" && revoke -> "停止使用并移除本机陪伴形象。"
            request.scope == "PORTRAIT" -> "允许在本机使用您选择的陪伴形象。照片或云端生成仍需另外确认。"
            revoke -> "小念将停止在交流中引用这项记忆。您仍可聊天。"
            else -> "允许小念在与您的交流中引用已确认的$label。分享给家人和关注提示需要另行授权。"
        }
        Confirm(if (revoke) "撤回$label？" else "允许$label？", explanation, { change = null },
            if (revoke) "确认撤回" else "确认允许", editable) {
            if (revoke) model.revoke(requireNotNull(request.existing).id)
            else if (request.self) model.grantSelf(request.scope)
            else model.grant(request.scope)
        }
    } else LaunchedEffect(Unit) { change = null }
}

@Composable
internal fun FamilyMembers(state: CompanionState, model: CompanionModel, showInviteButton: Boolean = true) {
    val context = LocalContext.current
    val palette = LocalSlatePalette.current
    var confirmation by remember { mutableStateOf<Member?>(null) }
    var selectedMember by remember { mutableStateOf<Member?>(null) }
    var inviteStep by remember(state.selected?.id, state.userId) { mutableStateOf("") }
    val editable = state.canChange(true) && state.canManageMembers
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.subSurface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(state.selected?.name ?: "家庭成员", color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("${state.members.size} 位可见成员", color = palette.inkMute, fontSize = 11.5.sp)
            }
            if (showInviteButton && state.canManageMembers) SoftButton("生成配对码", enabled = editable) { inviteStep = "role" }
        }
        if (state.members.isEmpty()) Text("暂无可查看的成员。", color = palette.inkSoft, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
        state.members.forEach { member ->
            SettingsDivider()
            val manageable = editable && member.userId != state.userId && member.userId != state.creator && member.status in listOf("PENDING", "ACTIVE")
            SettingsRow(member.name.ifBlank { roleLabel(member.role) }, "${roleLabel(member.role)} · ${membershipLabel(member.status)}",
                icon = NianNianIcons.User, iconBackground = Color.White, iconTint = palette.inkSoft,
                onClick = if (manageable) ({ selectedMember = member }) else null) {
                if (manageable) Icon(NianNianIcons.ChevronRight, "管理", Modifier.size(18.dp), tint = palette.inkMute)
                else if (member.userId == state.userId) StatusTag("本人", Color.White, palette.inkSoft)
                else if (member.role == "ELDER") StatusTag("本人掌控授权", palette.positiveBg, palette.positive)
            }
        }
    }
    selectedMember?.let { member ->
        NianNianBottomSheet("管理家庭成员", { selectedMember = null }) {
            Caption(member.name)
            if (member.status == "ACTIVE" && "MEMBER_READ" !in member.permissions)
                SoftButton("允许查看成员", Modifier.fillMaxWidth(), editable) { model.allowMemberRead(member); selectedMember = null }
            if (member.status == "ACTIVE" && member.role in setOf("CHILD", "CAREGIVER", "EMERGENCY_CONTACT") &&
                !member.permissions.containsAll(listOf("SIGNAL_READ", "SIGNAL_WRITE"))) {
                SoftButton("允许处理关注事件", Modifier.fillMaxWidth(), editable) { model.allowSignalHandling(member); selectedMember = null }
            }
            SoftButton("撤销成员资格", Modifier.fillMaxWidth(), editable, ink = Danger) {
                selectedMember = null
                confirmation = member
            }
        }
    }
    confirmation?.let { member ->
        Confirm("撤销成员资格？", "撤销 ${member.name} 在当前家庭的访问资格。授权历史会保留。",
            { confirmation = null }, label = "确认撤销", enabled = editable) { model.revokeMember(member) }
    }
    if (inviteStep == "role" && editable) NianNianBottomSheet("选择受邀成员的角色", { inviteStep = "" }) {
        familyRoles.forEach { role ->
            SoftButton(roleLabel(role), Modifier.fillMaxWidth()) {
                inviteStep = "code"
                model.inviteMember(role)
            }
        }
    }
    if (inviteStep == "code" && state.canManageMembers) NianNianBottomSheet("家庭配对码", { inviteStep = "" }) {
        if (state.busy) Caption("正在生成…")
        else if (state.invite.isNotBlank() && state.error.isBlank()) {
            val code = ConnectionPolicy.displayPairingCode(state.invite)
            Text(if (code.length == 8) code.chunked(4).joinToString(" ") else code, style = MaterialTheme.typography.headlineSmall)
            Caption("仅供受邀家人使用，十分钟内可使用一次。加入家庭后仍需分项授权。")
            CopyDoneButton {
                val clip = ClipData.newPlainText("家庭邀请码", code)
                if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            }
            TextButton(onClick = {
                val message = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code)
                context.startActivity(Intent.createChooser(message, "分享家庭配对码"))
            }) { Text("分享配对码") }
        } else Caption(state.error.ifBlank { "邀请码暂未生成，请重试。" })
    }
}

internal fun permissionLabel(permission: Permission?): String = when {
    permission == null -> "未授权"
    homeConsentGranted(permission) -> "已授权"
    permission.status == "REVOKED" -> "已撤回"
    permission.status in setOf("EXPIRED", "GRANTED") -> "已过期"
    else -> "未授权"
}

private fun roleLabel(role: String) = when (role) {
    "ELDER" -> "长辈"; "CHILD" -> "子女"; "CAREGIVER" -> "照护人"; "EMERGENCY_CONTACT" -> "紧急联系人"; else -> "家庭成员"
}

private fun membershipLabel(status: String) = when (status) {
    "ACTIVE" -> "已加入"; "PENDING" -> "待本人确认"; "LEFT" -> "已离开"; "REVOKED" -> "已撤销"; else -> "待核对"
}


