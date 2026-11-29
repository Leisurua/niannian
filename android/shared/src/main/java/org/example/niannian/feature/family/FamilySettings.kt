package org.example.niannian.feature.family

import android.content.ClipData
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

internal val consentLabels = linkedMapOf(
    "VOICE" to "语音处理", "PORTRAIT" to "数字人形象", "FAMILY_MEMORY" to "家庭记忆",
    "HEALTH_MEDICATION" to "健康与用药信息", "CONVERSATION_SUMMARY" to "交流摘要",
    "CAMERA_PROXIMITY" to "摄像头存在检测", "NOTIFICATION_TO_FAMILY" to "向家人发送关注提示"
)

private val selfScopes = listOf("VOICE", "FAMILY_MEMORY", "HEALTH_MEDICATION", "CONVERSATION_SUMMARY")

internal fun CompanionState.canChange(online: Boolean) = online && !busy && !pendingWrite

@Composable
internal fun FamilyMembership(state: CompanionState, model: CompanionModel, online: Boolean) {
    var sheet by remember { mutableStateOf("") }
    val enabled = state.canChange(online)
    NianNianCard {
        Text(state.selected?.name ?: "还没有选择家庭", style = MaterialTheme.typography.titleLarge)
        Caption(state.selected?.let { "${roleLabel(it.role)} · ${membershipLabel(it.status)}" } ?: "可以用家人给您的邀请码加入。")
        if (state.families.size > 1) TextButton(enabled = enabled, onClick = { sheet = "switch" }) { Text("切换家庭") }
        if (!model.elder) TextButton(enabled = enabled, onClick = { sheet = "create" }) { Text("创建家庭") }
        TextButton(enabled = enabled, onClick = { sheet = "join" }) { Text("用邀请码加入") }
        if (state.selected?.status == "PENDING") {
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
    NianNianCard {
        TextButton(enabled = !state.busy, onClick = { model.logout() }) { Text("退出本机") }
        TextButton(enabled = !state.busy && !state.offline, onClick = { all = true }) { Text("退出所有设备") }
    }
    VersionEntry(version, model, state)
    if (all) Confirm("退出所有设备？", "其他设备需要重新登录才能继续使用。", { all = false },
        label = "退出所有设备", enabled = !state.busy && !state.offline) { model.logout(true) }
}

private data class ConsentChange(val scope: String, val self: Boolean, val existing: Permission?)

@Composable
internal fun ElderPrivacy(state: CompanionState, model: CompanionModel, available: Boolean) {
    var change by remember { mutableStateOf<ConsentChange?>(null) }
    val editable = state.canChange(available)
    Text("隐私与授权", style = MaterialTheme.typography.titleLarge)
    Caption("每项授权分别决定。您可以随时在这里撤回。")
    NianNianCard {
        Text("我与小念的交流", style = MaterialTheme.typography.titleMedium)
        selfScopes.forEach { scope ->
            val entry = state.selfPermissions.find { it.scope == scope }
            NianNianSwitchRow(consentLabels.getValue(scope), entry?.let(::homeConsentGranted) == true,
                permissionLabel(entry), editable) { change = ConsentChange(scope, true, entry) }
        }
    }
    NianNianCard {
        Text("分享给家人的权限", style = MaterialTheme.typography.titleMedium)
        Caption("分享对象是当前家庭的创建者。交流摘要和关注提示分别授权。")
        Caption("当前版本尚未启用数字人形象和摄像头检测。")
        consentLabels.forEach { (scope, label) ->
            val entry = state.permissions.find { it.scope == scope }
            NianNianSwitchRow(label, entry?.let(::homeConsentGranted) == true, permissionLabel(entry),
                editable && state.creator.isNotBlank() && state.creator != state.userId) {
                change = ConsentChange(scope, false, entry)
            }
        }
    }
    if (available) change?.let { request ->
        val label = consentLabels.getValue(request.scope)
        val revoke = request.existing?.let(::homeConsentGranted) == true
        val explanation = when {
            !request.self && revoke -> "当前家庭创建者将失去此项访问权限。授权历史会保留。"
            !request.self -> "允许当前家庭创建者使用「$label」。此项授权可随时撤回。"
            request.scope == "VOICE" && revoke -> "设备语音识别和朗读会停止。您仍可打字聊天。"
            request.scope == "VOICE" -> "设备语音服务可能联网处理声音和朗读内容。应用不保存录音。此项仅用于您和小念的交流。"
            request.scope == "CONVERSATION_SUMMARY" && revoke -> "小念会停止生成回顾，隐藏并清理已有回顾。您仍可聊天。"
            request.scope == "CONVERSATION_SUMMARY" -> "回顾仅保存脱敏主题，最长 24 小时，不保存逐字稿。向家人分享摘要及发送通知需要各自授权。"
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
    var invitation by remember { mutableStateOf(false) }
    val editable = state.canChange(true) && state.canManageMembers
    NianNianCard {
        Text("家庭成员", style = MaterialTheme.typography.titleLarge)
        if (state.members.isEmpty()) Caption("暂无可查看的成员。")
        state.members.forEach { member ->
            HorizontalDivider(color = LineColor)
            Text(member.name.ifBlank { roleLabel(member.role) }, style = MaterialTheme.typography.titleSmall)
            Caption("${roleLabel(member.role)} · ${membershipLabel(member.status)}")
            if (editable && member.userId != state.userId && member.status in listOf("PENDING", "ACTIVE")) {
                if (member.status == "ACTIVE" && "MEMBER_READ" !in member.permissions)
                    TextButton(onClick = { model.allowMemberRead(member) }) { Text("允许查看成员") }
                TextButton(onClick = { confirmation = member }) { Text("撤销成员资格", color = Danger) }
            }
        }
        if (state.canManageMembers) NianNianSageButton("生成长辈邀请码", enabled = editable) {
            invitation = true
            model.invite("ELDER")
        }
    }
    confirmation?.let { member ->
        Confirm("撤销成员资格？", "撤销 ${member.name} 在当前家庭的访问资格。授权历史会保留。",
            { confirmation = null }, label = "确认撤销", enabled = editable) { model.revokeMember(member) }
    }
    if (invitation) NianNianBottomSheet("长辈邀请码", { invitation = false }) {
        if (state.busy) Caption("正在生成…")
        else if (state.invite.isNotBlank() && state.error.isBlank()) {
            Text(state.invite, style = MaterialTheme.typography.headlineSmall)
            Caption("仅供指定长辈使用，十分钟内可使用一次。加入家庭后仍需分项授权。")
            NianNianSageButton("复制邀请码") {
                val clip = ClipData.newPlainText("长辈邀请码", state.invite)
                if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            }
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
