package org.example.niannian.feature.reminder

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.example.niannian.feature.family.NianNianIcons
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
internal fun ElderReminderTimeline(
    model: ReminderModel,
    family: String,
    user: String,
    now: Instant = Instant.now(),
    initialSnoozingFirst: Boolean = false,
) {
    val palette = LocalSlatePalette.current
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
    var snoozingKey by remember(family, user) { mutableStateOf<String?>(null) }

    LaunchedEffect(initialSnoozingFirst, items.size) {
        if (initialSnoozingFirst && snoozingKey == null) {
            snoozingKey = items.firstOrNull { it.due && !it.pending && it.status !in setOf("DONE", "SKIPPED") }?.key
        }
    }

    fun complete(item: ReminderCard) {
        if (item.medication) choice = item to "DONE"
        else {
            model.feedback(item.key, "DONE")
            detail = null
            if (snoozingKey == item.key) snoozingKey = null
        }
    }

    if (bound && state.error.isNotBlank()) Caption(state.error)

    if (items.isEmpty()) {
        NianNianEmptyState("今天还没有安排提醒", "点右上角「+」就能添加一个每日生活提醒。")
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { item ->
                val done = item.status == "DONE"
                val skipped = item.status == "SKIPPED"
                val finished = done || skipped
                val canComplete = item.due && !finished && (!item.pending || item.status == "LATER") && !state.busy
                val canSnooze = item.due && !finished && !item.pending
                val isSnoozing = snoozingKey == item.key && canSnooze

                val circleColor by animateColorAsState(
                    when {
                        done -> palette.positive
                        else -> palette.subSurface
                    },
                    tween(180),
                    label = "reminder check",
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(role = Role.Button) { detail = item.key }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(circleColor)
                                .clickable(enabled = canComplete || finished, role = Role.Button) {
                                    if (canComplete) complete(item) else detail = item.key
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                when {
                                    done -> NianNianIcons.Check
                                    item.medication -> NianNianIcons.Pill
                                    else -> NianNianIcons.Clock
                                },
                                contentDescription = if (done) "已完成" else "提醒图标",
                                modifier = Modifier.size(18.dp),
                                tint = if (done) Color.White else palette.inkSoft,
                            )
                        }

                        Column(
                            Modifier
                                .weight(1f)
                                .alpha(if (finished) 0.55f else 1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                item.title,
                                color = palette.ink,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = when {
                                item.status == "LATER" -> "已延后，稍后再提醒"
                                skipped -> "已跳过"
                                item.content.isNotBlank() -> item.content
                                !item.due && !finished -> "未到提醒时间"
                                else -> "点左侧圆圈即可打卡"
                            }
                            Text(sub, color = palette.inkMute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (canSnooze) {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (isSnoozing) palette.buttonBg else palette.subSurface)
                                        .clickable(role = Role.Button) {
                                            snoozingKey = if (isSnoozing) null else item.key
                                        }
                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        if (isSnoozing) "收起" else "稍后",
                                        color = if (isSnoozing) palette.buttonText else palette.inkSoft,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Text(
                                when {
                                    done -> "已完成"
                                    skipped -> "已跳过"
                                    else -> reminderTime(item)
                                },
                                color = if (done) palette.positive else palette.ink,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = isSnoozing,
                        enter = fadeIn(tween(180)) + expandVertically(expandFrom = Alignment.Top),
                        exit = fadeOut(tween(140)) + shrinkVertically(shrinkTowards = Alignment.Top),
                    ) {
                        key(item.key) {
                            SnoozeRulerCard(
                                reminderTitle = item.title,
                                enabled = !state.busy,
                                onCancel = { snoozingKey = null },
                                onConfirm = { laterAt ->
                                    model.feedback(item.key, "LATER", laterAt = laterAt)
                                    snoozingKey = null
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    items.firstOrNull { it.key == detail }?.let { item ->
        NianNianBottomSheet(item.title, { detail = null }) {
            StatusTag(reminderTime(item) + " · " + feedbackLabel(item.status))
            if (item.content.isNotBlank()) Text(item.content)
            if (item.pending) Caption("已为您记下。")
            if (item.failed) SoftButton("联网核对并重试", Modifier.fillMaxWidth(), !state.busy && !state.offline) { model.retry(item.key) }
            if (item.due && item.status !in setOf("DONE", "SKIPPED") && (!item.pending || item.status == "LATER")) {
                NianNianSageButton("做好了", enabled = !state.busy, icon = NianNianIcons.Check) { complete(item) }
                if (!item.pending) {
                    SnoozeRulerCard(
                        reminderTitle = item.title,
                        enabled = !state.busy,
                        onCancel = { detail = null },
                        onConfirm = {
                            model.feedback(item.key, "LATER", laterAt = it)
                            detail = null
                        },
                    )
                }
                SoftButton("跳过这次", Modifier.fillMaxWidth(), !state.busy) { choice = item to "SKIPPED" }
            } else if (!item.due && item.status !in setOf("DONE", "SKIPPED")) Caption("到提醒时间后，就能点「做好了」。")
        }
    }

    choice?.let { (item, action) ->
        var reason by remember(item.key) { mutableStateOf("") }
        val skipping = action == "SKIPPED"
        val currentItem = items.firstOrNull { it.key == item.key }
        val canConfirm = !state.busy && currentItem?.due == true &&
            currentItem.status !in setOf("DONE", "SKIPPED") &&
            (!currentItem.pending || currentItem.status == "LATER") &&
            (!item.medication || !skipping || reason.isNotBlank())
        AlertDialog(
            onDismissRequest = { choice = null },
            containerColor = PaperCard,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(if (skipping) "确认跳过这次提醒？" else "请核对用药提醒",
                    style = MaterialTheme.typography.headlineSmall)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                    if (item.medication) Text("反馈仅记录您的确认。请按原医嘱核对。", color = InkSoft)
                    if (item.medication && skipping) Field(reason, { reason = it.take(500) }, "跳过原因", single = false)
                }
            },
            confirmButton = {
                NianNianPrimaryButton("我已核对，确认", modifier = Modifier, enabled = canConfirm) {
                    model.feedback(item.key, action, reason.takeIf { it.isNotBlank() })
                    choice = null
                    detail = null
                }
            },
            dismissButton = { SoftButton("取消") { choice = null } }
        )
    }
}

private fun reminderTime(item: ReminderCard): String =
    ZonedDateTime.parse(item.time).format(DateTimeFormatter.ofPattern("HH:mm"))

