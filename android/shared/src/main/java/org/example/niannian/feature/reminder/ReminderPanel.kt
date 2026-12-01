package org.example.niannian.feature.reminder

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.example.niannian.ui.*
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@Composable
fun CachedReminderEntry(model: ReminderModel, store: ReminderStore, savedUser: String, onNotifications: () -> Unit = {}) {
    var family by remember(savedUser) { mutableStateOf("") }
    LaunchedEffect(savedUser) {
        if (savedUser.isNotBlank()) runCatching { ReminderLedger(store).snapshot() }.getOrNull()?.let {
            if (it.optString("owner") == savedUser && (it.optJSONArray("rules")?.length() ?: 0) > 0)
                family = it.optString("family")
        }
    }
    if (family.isBlank()) {
        NianNianEmptyState("暂无可用的离线提醒", "联网后可同步本人的提醒。")
        return
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, family, savedUser) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) model.hide()
            if (event == Lifecycle.Event.ON_START) model.bind(family, savedUser, cachedFirst = true)
        }
        lifecycle.addObserver(listener)
        onDispose { lifecycle.removeObserver(listener); model.hide() }
    }
    LaunchedEffect(family, savedUser) {
        while (true) {
            delay(15_000)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.tick()
        }
    }
    ReminderNotificationControl(onNotifications)
    ElderReminderTimeline(model, family, savedUser)
}

@Composable
internal fun ReminderNotificationControl(onNotifications: () -> Unit) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onNotifications() }
    NianNianPrimaryButton("开启本机提醒通知") {
        if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else onNotifications()
    }
    TextButton(onClick = {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }) { Text("管理系统通知") }
}

@Composable
internal fun ElderReminderTimeline(model: ReminderModel, family: String, user: String, now: Instant = Instant.now()) {
    val state by model.state.collectAsState()
    val bound = family.isNotBlank() && state.family == family && state.user == user
    val items = state.cards.filter {
        if (!bound) return@filter false
        val time = ZonedDateTime.parse(it.time)
        time.toLocalDate() == now.atZone(time.zone).toLocalDate() ||
            it.due && it.status !in setOf("DONE", "SKIPPED")
    }.sortedBy { ZonedDateTime.parse(it.time).toInstant() }
    var detail by remember(family, user) { mutableStateOf<String?>(null) }
    var choice by remember(family, user) { mutableStateOf<Pair<ReminderCard, String>?>(null) }
    val next = items.firstOrNull { it.status !in setOf("DONE", "SKIPPED") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("今日提醒", style = MaterialTheme.typography.headlineSmall)
        Caption("已完成 ${items.count { it.status == "DONE" }} / ${items.size}")
    }
    if (items.isEmpty()) NianNianEmptyState("今天暂无提醒", "已有的有效提醒会出现在这里。")
    if (bound && state.message.isNotBlank()) Caption(state.message)
    if (bound && state.error.isNotBlank()) Caption(state.error)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        items.forEachIndexed { index, item ->
            val done = item.status == "DONE"
            val finished = done || item.status == "SKIPPED"
            val highlighted = item.key == next?.key
            val time = ZonedDateTime.parse(item.time).format(DateTimeFormatter.ofPattern("HH:mm"))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(time, style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize),
                    color = if (finished) InkMute else Ink)
                Canvas(Modifier.width(14.dp).fillMaxHeight()) {
                    val x = center.x
                    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                    val radius = 5.dp.toPx()
                    if (index > 0) drawLine(LineColor, Offset(x, 0f), Offset(x, center.y), 1.5.dp.toPx(), pathEffect = dash)
                    if (index < items.lastIndex) drawLine(LineColor, Offset(x, center.y), Offset(x, size.height), 1.5.dp.toPx(), pathEffect = dash)
                    if (highlighted) drawCircle(Persimmon300.copy(alpha = .25f), 8.dp.toPx())
                    drawCircle(if (done) Sage500 else if (highlighted) Persimmon500 else LineColor, radius)
                    if (!done) drawCircle(Paper, radius - 1.5.dp.toPx())
                }
                NianNianCard(Modifier.weight(1f), onClick = { detail = item.key },
                    padding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall,
                                color = if (finished) InkSoft else Ink,
                                textDecoration = if (finished) TextDecoration.LineThrough else null)
                            val subtitle = when {
                                item.pending -> "已记在本机，等待同步"
                                item.status == "LATER" -> "10 分钟后再提醒"
                                finished -> feedbackLabel(item.status)
                                else -> item.content
                            }
                            if (subtitle.isNotBlank()) Caption(subtitle)
                        }
                        if (done) StatusTag("✓ 已做")
                        else if (highlighted) StatusTag(if (item.status == "LATER") "稍后" else "查看", Persimmon50, Persimmon700)
                    }
                }
            }
        }
    }
    items.firstOrNull { it.key == detail }?.let { item ->
        NianNianBottomSheet(item.title, { detail = null }) {
            StatusTag(ZonedDateTime.parse(item.time).format(DateTimeFormatter.ofPattern("HH:mm")) + " · " + feedbackLabel(item.status))
            if (item.content.isNotBlank()) Text(item.content)
            if (item.pending) Caption("已记在本机，等待同步。")
            if (item.failed) SoftButton("联网核对并重试", Modifier.fillMaxWidth(), !state.busy && !state.offline) { model.retry(item.key) }
            if (item.due && item.status !in setOf("DONE", "SKIPPED") && (!item.pending || item.status == "LATER")) {
                NianNianPrimaryButton("✓ 我已完成", enabled = !state.busy) {
                    if (item.medication) choice = item to "DONE"
                    else { model.feedback(item.key, "DONE"); detail = null }
                }
                SoftButton("10 分钟后再提醒", Modifier.fillMaxWidth(), !state.busy && !item.pending) {
                    model.feedback(item.key, "LATER"); detail = null
                }
                SoftButton("跳过这次", Modifier.fillMaxWidth(), !state.busy) { choice = item to "SKIPPED" }
            } else if (!item.due && item.status !in setOf("DONE", "SKIPPED")) Caption("到提醒时间后即可反馈。")
        }
    }
    choice?.let { (item, action) ->
        var reason by remember(item.key) { mutableStateOf("") }
        val skipping = action == "SKIPPED"
        AlertDialog(onDismissRequest = { choice = null }, title = { Text(if (skipping) "确认跳过这次提醒？" else "请核对用药提醒") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(item.title)
                if (item.medication) Text("反馈仅记录您的确认。请按原医嘱核对。")
                if (item.medication && skipping) Field(reason, { reason = it.take(500) }, "跳过原因", single = false)
            } }, confirmButton = { TextButton(enabled = !state.busy && items.any { it.key == item.key } &&
                (!item.medication || !skipping || reason.isNotBlank()), onClick = {
                model.feedback(item.key, action, reason.takeIf { it.isNotBlank() })
                choice = null
                detail = null
            }) { Text("我已核对，确认") } },
            dismissButton = { TextButton(onClick = { choice = null }) { Text("取消") } })
    }
}
