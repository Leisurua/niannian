package org.example.niannian.feature.notification

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.example.niannian.feature.family.NianNianIcons
import org.example.niannian.ui.*

@Composable
internal fun NotificationPage(model: NotificationModel, state: NotificationState, available: Boolean) {
    var settings by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { PageTitle("关注通知") }
        IconButton(enabled = available && state.loaded && !state.busy, onClick = { settings = true }) {
            Icon(NianNianIcons.Settings, "通知偏好与夜间免打扰")
        }
    }
    if (!available) {
        NianNianEmptyState("通知暂不可用", "联网并选择一位长辈后可重新核对授权。")
        return
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.message.isNotBlank()) Caption(state.message.replace("Mock ", ""))
    if (state.items.isEmpty() && !state.busy) NianNianEmptyState("暂无关注通知", "获得长辈授权后，可查看已送达的应用内提示。")
    state.items.forEach { item ->
        NianNianCard(color = if (item.status == "READ") PaperCard else Sage50, onClick = {
            if (!state.busy) { detail = true; model.read(item) }
        }) {
            Caption(when (item.status) { "READ" -> "已读"; "FAILED" -> "未送达"; else -> "未读" })
            Text(item.summary, style = MaterialTheme.typography.titleMedium)
        }
    }
    if (!state.busy && !state.loaded) TextButton(onClick = model::refresh) { Text("重新读取") }
    if (detail) NianNianBottomSheet("通知详情", { detail = false; model.dismissDetail() }) {
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.detail.isNotBlank()) Text(state.detail)
        if (state.message.isNotBlank()) Caption(state.message)
    }
    if (settings && state.loaded) {
        var inApp by remember { mutableStateOf(state.inApp) }
        var quiet by remember { mutableStateOf(state.quietStart.isNotBlank() && state.quietEnd.isNotBlank()) }
        var start by remember { mutableStateOf(state.quietStart.ifBlank { "22:00" }) }
        var end by remember { mutableStateOf(state.quietEnd.ifBlank { "08:00" }) }
        NianNianBottomSheet("通知偏好与夜间免打扰", { settings = false }) {
            NianNianSwitchRow("应用内通知", inApp) { inApp = it }
            NianNianSwitchRow("夜间免打扰", quiet) { quiet = it }
            if (quiet) {
                TimeChoice("开始", start) { start = it }
                TimeChoice("结束", end) { end = it }
            }
            Caption("关注提示需长辈单独授权。当前可在应用内查看。")
            NianNianSageButton("保存偏好", enabled = !state.busy && (!quiet || start != end)) {
                model.save(inApp, state.push, state.timezone, if (quiet) start else "", if (quiet) end else "")
                settings = false
            }
        }
    }
}
