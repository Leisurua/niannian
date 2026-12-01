package org.example.niannian.feature.family

import android.content.ClipData
import android.content.Intent
import org.example.niannian.data.ConnectionPolicy
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.example.niannian.ui.*

internal val familyRoles = listOf("ELDER", "CHILD", "CAREGIVER", "EMERGENCY_CONTACT")

internal val consentLabels = linkedMapOf(
    "VOICE" to "语音处理", "PORTRAIT" to "数字人形象", "FAMILY_MEMORY" to "家庭记忆",
    "HEALTH_MEDICATION" to "健康与用药信息", "CONVERSATION_SUMMARY" to "交流摘要",
    "CAMERA_PROXIMITY" to "摄像头存在检测", "NOTIFICATION_TO_FAMILY" to "向家人发送关注提示",
    "INTERACTION_STATS" to "互动统计与周报"
)

private val selfScopes = listOf("VOICE", "PORTRAIT", "FAMILY_MEMORY", "HEALTH_MEDICATION", "CONVERSATION_SUMMARY", "INTERACTION_STATS")

internal fun CompanionState.canChange(online: Boolean) = online && !busy && !pendingWrite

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
            SettingsRow("切换家庭", "选择当前要查看的家庭", enabled, onClick = { sheet = "switch" })
            SettingsDivider()
        }
        if (!model.elder) SettingsRow("创建家庭", "开启一个新的家庭空间", enabled, onClick = { sheet = "create" })
        SettingsRow("输入邀请码", "和家人核对后加入家庭", enabled, onClick = { sheet = "join" })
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
internal fun AccountMessages(state: CompanionState, model: CompanionModel) {
    if (state.error.isNotBlank()) {
        Text(state.error, color = Danger)
        TextButton(enabled = !state.busy, onClick = model::reload) { Text("重新核对连接") }
    }
    if (state.message.isNotBlank()) Caption(state.message)
    if (state.pendingWrite) {
        Caption("上次操作的结果还未确认。重试时会核对原请求，避免重复提交。")
        TextButton(enabled = !state.busy, onClick = model::retry) { Text("重试上次操作") }
    }
}

@Composable
internal fun AccountExit(state: CompanionState, model: CompanionModel, version: String) {
    var all by remember { mutableStateOf(false) }
    NianNianCard(spacing = 0.dp) {
        SettingsRow("退出登录", "退出当前设备", !state.busy, onClick = { model.logout() })
        SettingsDivider()
        SettingsRow("退出所有设备", "所有设备都需要重新登录", !state.busy && !state.offline, onClick = { all = true })
    }
    Caption("版本 $version")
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
            NianNianSwitchRow(title, entry?.let(::homeConsentGranted) == true, permissionLabel(entry),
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
internal fun FamilyMembers(state: CompanionState, model: CompanionModel) {
    val context = LocalContext.current
    var confirmation by remember { mutableStateOf<Member?>(null) }
    var selectedMember by remember { mutableStateOf<Member?>(null) }
    var inviteStep by remember(state.selected?.id, state.userId) { mutableStateOf("") }
    val editable = state.canChange(true) && state.canManageMembers
    NianNianCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(state.selected?.name ?: "家庭成员", style = MaterialTheme.typography.titleLarge)
                Caption("${state.members.size} 位可见成员")
            }
            if (state.canManageMembers) SoftButton("邀请家庭成员", enabled = editable) { inviteStep = "role" }
        }
        if (state.members.isEmpty()) Caption("暂无可查看的成员。")
        state.members.forEach { member ->
            SettingsDivider()
            val manageable = editable && member.userId != state.userId && member.userId != state.creator && member.status in listOf("PENDING", "ACTIVE")
            SettingsRow(member.name.ifBlank { roleLabel(member.role) }, "${roleLabel(member.role)} · ${membershipLabel(member.status)}",
                onClick = if (manageable) ({ selectedMember = member }) else null) {
                if (manageable) Text("管理 ›", color = InkSoft, style = MaterialTheme.typography.labelMedium)
                else if (member.userId == state.userId) StatusTag("本人")
                else if (member.role == "ELDER") StatusTag("本人掌控授权")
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
    if (inviteStep == "code" && state.canManageMembers) NianNianBottomSheet("家庭邀请码", { inviteStep = "" }) {
        if (state.busy) Caption("正在生成…")
        else if (state.invite.isNotBlank() && state.error.isBlank()) {
            val code = ConnectionPolicy.displayPairingCode(state.invite)
            Text(code, style = MaterialTheme.typography.headlineSmall)
            Caption("仅供受邀家人使用，十分钟内可使用一次。加入家庭后仍需分项授权。")
            NianNianSageButton("复制邀请码") {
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

