package org.example.niannian.feature.notification

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import org.example.niannian.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

private enum class DialOutcome(val label: String) {
    CONNECTED("已接通"), NOT_CONNECTED("未接通"), NOT_DIALED("未拨打"), UNKNOWN("无法确认")
}

@Composable
fun NotificationPanel(model: NotificationModel, family: String, user: String, subjects: List<Pair<String, String>>,
    unavailable: Boolean, authorizationKey: String, elder: Boolean = false, initialNotificationId: String = "",
    manageLifecycle: Boolean = true) {
    var selected by remember(family, subjects) { mutableStateOf(subjects.firstOrNull()?.first.orEmpty()) }
    val state by model.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    var contactNotice by remember(family, selected, user) { mutableStateOf("") }
    val dialScope = "$user/$family/$selected"
    var dialRecord by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun dialEvent() = dialRecord.getOrNull(1)?.takeIf { dialRecord.firstOrNull() == dialScope }
    val dialer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val id = dialEvent()
        if (id != null && dialRecord.getOrNull(2) == "WAITING") dialRecord = arrayListOf(dialScope, id, "REPORT")
    }
    fun dial(eventId: String, phone: String) {
        model.dialContact(eventId, phone) { authorizedPhone ->
            val previous = dialRecord
            dialRecord = arrayListOf(dialScope, eventId, "WAITING")
            contactNotice = ""
            try {
                dialer.launch(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", authorizedPhone, null)))
            } catch (_: Exception) {
                dialRecord = previous
                contactNotice = "此设备无法打开系统拨号。"
            }
        }
    }
    var confirmation by remember(state.event, family, selected) { mutableStateOf<String?>(null) }
    DisposableEffect(lifecycle, family, selected, user, unavailable, authorizationKey, manageLifecycle) {
        fun activate() {
            model.clear()
            if (!unavailable && selected.isNotBlank()) {
                model.bind(family, selected, user)
                if (initialNotificationId.isNotBlank()) model.openNotification(initialNotificationId)
                model.startPolling(dialEvent())
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (manageLifecycle && event == Lifecycle.Event.ON_STOP) model.clear()
            if (manageLifecycle && event == Lifecycle.Event.ON_START) activate()
            if (event == Lifecycle.Event.ON_RESUME) {
                val id = dialEvent()
                if (id != null && dialRecord.getOrNull(2) == "WAITING") dialRecord = arrayListOf(dialScope, id, "REPORT")
            }
        }
        lifecycle.addObserver(observer)
        if (manageLifecycle && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.clear()
        onDispose {
            lifecycle.removeObserver(observer)
            if (manageLifecycle) model.clear()
        }
    }
    val canView = !unavailable && state.family == family && state.owner == selected && state.user == user
    val pendingDial = dialEvent()?.takeIf { dialRecord.getOrNull(2) in listOf("WAITING", "REPORT") }
    LaunchedEffect(manageLifecycle, canView, pendingDial, state.loaded, state.busy) {
        if (!manageLifecycle && canView && pendingDial != null && state.loaded && !state.busy)
            model.restoreDialedEvent(pendingDial)
    }
    if (!canView) {
        NianNianEmptyState("通知暂不可用", if (unavailable) "请先在账户页面核实上次操作。" else "正在核对家庭通知范围。")
        return
    }
    var preferencesOpen by remember(family, selected, authorizationKey) { mutableStateOf(false) }
    var inApp by remember(state.inApp) { mutableStateOf(state.inApp) }
    var push by remember(state.push) { mutableStateOf(state.push) }
    var sms by remember(state.sms) { mutableStateOf(state.sms) }
    var phone by remember(state.phone) { mutableStateOf(state.phone) }
    var zone by remember(state.timezone) { mutableStateOf(state.timezone) }
    var quietStart by remember(state.quietStart) { mutableStateOf(state.quietStart) }
    var quietEnd by remember(state.quietEnd) { mutableStateOf(state.quietEnd) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (elder) "我的求助" else "家人关注事件", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f))
                if (!elder) SoftButton("免打扰", enabled = state.loaded) { preferencesOpen = true }
            }
            Text(if (elder) "前台每 30 秒同步。这里显示求助是否发出，以及家人确认关注、联系或解决的进度。"
                else "前台每 30 秒同步。识别提示不代表事实，处理结果由家属核实。")
            if (!elder && subjects.size > 1) subjects.forEach { (id, name) -> OutlinedButton(onClick = { selected = id }, enabled = !state.busy) { Text(name) } }
            Text(state.message)
            if (elder) Button(onClick = { model.requestHelp() }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("向家人求助", fontSize = 24.sp) }
            Button(onClick = { model.refresh() }, enabled = !state.busy) { Text("刷新关注事件") }
            if (state.loaded && state.items.isEmpty() && state.detail.isEmpty()) Text("当前没有可查看的关注事件。")
            state.items.forEach { item ->
                Text(item.explanation, fontSize = 20.sp)
                Text("处理状态：${signalStatusLabel(item.eventStatus)}")
                if (item.failureCode.isNotBlank()) Text(helpFailureLabel(item.failureCode), color = MaterialTheme.colorScheme.error)
                if (!elder && item.deliveries.isEmpty()) Text("暂无已发布的通知，可直接处理事件")
                item.deliveries.forEach { Text(it) }
                Button(onClick = { model.read(item) }, enabled = !state.busy) { Text(if (item.id.isNotBlank() && item.status in setOf("SENT", "DELIVERED")) "标记已读并查看" else "查看事件") }
            }
            if (state.detail.isNotEmpty()) Text(state.detail, fontSize = 20.sp)
            state.event?.let { event ->
                if (event.helpMessage.isNotBlank()) {
                    Text(event.helpMessage, fontSize = 20.sp)
                    event.deliveries.forEach { Text(it) }
                    Text("电话回执见上方；是否联系到本人仍需核实，家属人工联系记录见下方。")
                    if (elder) event.contacts.forEach { contact ->
                        OutlinedButton(enabled = !state.busy, onClick = { dial(event.id, contact.phone) }) {
                            Text("打电话给 ${contact.name}", fontSize = 20.sp)
                        }
                    }
                }
                Text("处理状态：${signalStatusLabel(event.status)}", fontSize = 20.sp)
                if (event.actionedAt.isNotBlank()) Text("最近处理：${event.actionedAt}")
                if (event.resolvedAt.isNotBlank()) Text("解决时间：${event.resolvedAt}")
                if (event.failureCode.isNotBlank()) Text(helpFailureLabel(event.failureCode), color = MaterialTheme.colorScheme.error)
                event.history.forEach { Text(it) }
                if ("ACKNOWLEDGE" in event.actions) Button(onClick = { model.handle("ACKNOWLEDGE") }, enabled = !state.busy) { Text("确认关注") }
                if (event.canHandle && event.status in listOf("ACKNOWLEDGED", "CONTACTED")) {
                    if (event.contacts.isEmpty()) Text("尚无可用的共享联系人。请长辈或紧急联系人在家庭设置中登记本人号码并允许分享。")
                    event.contacts.forEach { contact ->
                        Text("${contact.name}${if (contact.emergency) " · 紧急联系人" else ""}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { dial(event.id, contact.phone) }, enabled = !state.busy) { Text("拨号") }
                            OutlinedButton(onClick = {
                                contactNotice = try {
                                    context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", contact.phone, null)))
                                    "已打开短信编辑器，请自行编辑并发送；返回后记录实际结果。"
                                } catch (_: Exception) { "此设备没有可用的短信应用。" }
                            }, enabled = !state.busy) { Text("发短信") }
                        }
                    }
                }
                if (dialEvent() == event.id) {
                    val outcome = DialOutcome.entries.firstOrNull { it.name == dialRecord.getOrNull(2) }
                    if (outcome != null) Text("最近一次拨号：${outcome.label}（本人确认）", fontSize = 18.sp)
                    else {
                        Text("已打开系统拨号")
                        OutlinedButton(onClick = { dialRecord = arrayListOf(dialScope, event.id, "REPORT") }) { Text("记录通话结果") }
                    }
                }
                if ("CONTACT" in event.actions) Button(onClick = { confirmation = "CONTACT" }, enabled = !state.busy) { Text("记录已联系") }
                if ("RESOLVE" in event.actions) Button(onClick = { confirmation = "RESOLVE" }, enabled = !state.busy) { Text("标记解决") }
                if ("FALSE_POSITIVE" in event.actions) OutlinedButton(onClick = { confirmation = "FALSE_POSITIVE" }, enabled = !state.busy) { Text("标记误报") }
                if (!elder && !event.canHandle) Text("当前仅可查看，处理需要家庭创建者或获授关注事件处理权限的家属。")
            }
            if (contactNotice.isNotBlank()) Text(contactNotice)
            if (state.loaded && !elder && preferencesOpen) NianNianBottomSheet("通知与免打扰偏好", { preferencesOpen = false }) {
                Text("选择渠道不会开启长辈授权。短信/电话使用本人登记号码；关闭所有渠道可停止新通知。外部服务可能计费。")
                NianNianSwitchRow("接收应用内通知", inApp, enabled = !state.busy) { inApp = it }
                SettingsDivider()
                NianNianSwitchRow("系统推送", push, when (state.pushMode) {
                    "MOCK" -> "暂未接入系统推送"
                    "AVAILABLE" -> "订阅自己的推送后可接收通知"
                    else -> "暂不可用"
                }, enabled = !state.busy && (push || state.pushMode == "AVAILABLE")) { push = it }
                SettingsDivider()
                NianNianSwitchRow("短信", sms, if (state.smsAvailable) "" else "暂不可用",
                    enabled = !state.busy && (sms || state.smsAvailable)) { sms = it }
                SettingsDivider()
                NianNianSwitchRow("自动语音电话", phone, if (state.phoneAvailable) "" else "暂不可用",
                    enabled = !state.busy && (phone || state.phoneAvailable)) { phone = it }
                OutlinedTextField(zone, { zone = it }, label = { Text("时区，例如 Asia/Shanghai") }, enabled = !state.busy)
                NianNianSwitchRow("夜间免打扰", quietStart.isNotBlank(), enabled = !state.busy) { value ->
                    quietStart = if (value) "22:00" else ""
                    quietEnd = if (value) "08:00" else ""
                }
                if (quietStart.isNotBlank()) {
                    TimeChoice("开始", quietStart) { quietStart = it }
                    TimeChoice("结束", quietEnd) { quietEnd = it }
                }
                NianNianSageButton("保存通知偏好", enabled = !state.busy) {
                    model.save(inApp, push, zone, quietStart, quietEnd, sms, phone)
                }
            }
        }
    }
    val dialedEvent = dialEvent()
    if (dialedEvent != null && state.event?.id == dialedEvent && dialRecord.getOrNull(2) == "REPORT") {
        val dismiss = { dialRecord = arrayListOf(dialScope, dialedEvent, DialOutcome.UNKNOWN.name) }
        AlertDialog(onDismissRequest = dismiss, title = { Text("这次电话接通了吗？") },
            text = {
                Column {
                    Text("请选择实际结果。此记录仅在本机显示，家属联系处理需另行确认。")
                    for (outcome in DialOutcome.entries) {
                        OutlinedButton(onClick = { dialRecord = arrayListOf(dialScope, dialedEvent, outcome.name) },
                            modifier = Modifier.fillMaxWidth()) { Text(outcome.label, fontSize = 18.sp) }
                    }
                }
            }, confirmButton = {})
    }
    confirmation?.let { action ->
        AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(signalActionLabel(action)) },
            text = { Text(if (action == "CONTACT") "请确认您已经通过电话、留言或当面等方式与长辈取得联系。这是您的人工记录，应用无法确认电话是否接通。"
                else if (action == "FALSE_POSITIVE") "请确认此提示属于误报。系统会保存处理历史并取消尚未发送的通知。"
                else "请在实际核实后标记解决；系统会保存您的确认及处理时间。") },
            confirmButton = { TextButton(onClick = { confirmation = null; model.handle(action) }) { Text("确认保存") } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } })
    }
}

private fun helpFailureLabel(code: String) = when (code) {
    "NO_AUTHORIZED_RECIPIENT" -> "暂时没有已获授权且可接收通知的家人。"
    "ALL_NOTIFICATION_CHANNELS_FAILED" -> "所有通知渠道均未成功，请改用电话或当面联系。"
    else -> "通知暂未成功，请改用电话或当面联系。"
}

fun signalStatusLabel(status: String) = when (status) {
    "ACKNOWLEDGED" -> "已确认关注"
    "CONTACTED" -> "已联系（人工记录）"
    "RESOLVED" -> "已解决（人工确认）"
    "FALSE_POSITIVE" -> "已标记误报"
    "VALIDATED" -> "已记录，通知等待发送"
    "NOTIFIED" -> "通知已发布，等待家人确认"
    "NOTIFICATION_FAILED" -> "通知异常，请查看发送结果并联系身边的人"
    else -> "待刷新核对"
}
