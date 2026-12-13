package org.example.niannian.feature.notification

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.example.niannian.data.FamilyRepository
import org.example.niannian.ui.NianNianCard

@Composable
fun BackgroundNotificationSettings(repository: FamilyRepository, user: String) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var enabled by remember { mutableStateOf(BackgroundNotifications.enabled(context)) }
    var permitted by remember { mutableStateOf(BackgroundNotifications.permitted(context)) }
    var message by remember { mutableStateOf("") }
    fun enable() {
        enabled = runCatching { BackgroundNotifications.enable(context) }.getOrDefault(false)
        message = if (enabled) "已开启，退出页面后也会定期查看新消息。" else "暂时无法开启通知，请再试一次。"
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permitted = granted && BackgroundNotifications.permitted(context)
        if (permitted) enable() else message = "系统通知权限未开启，可进入通知设置允许。"
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                foreground = true; enabled = BackgroundNotifications.enabled(context)
                permitted = BackgroundNotifications.permitted(context)
            }
            if (event == Lifecycle.Event.ON_STOP) foreground = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(foreground, enabled, permitted, user) {
        if (!foreground || !enabled || !permitted || user.isBlank()) return@LaunchedEffect
        BackgroundNotifications.schedule(context)
        while (true) {
            val success = BackgroundNotifications.sync(context, repository)
            enabled = BackgroundNotifications.enabled(context)
            if (!success) message = "暂时没收到新消息，请检查网络。稍后会再试。"
            if (!enabled) break
            delay(30000)
        }
    }
    NianNianCard {
        Text(if (enabled && permitted) "本机通知已开启" else "本机通知未开启",
            style = MaterialTheme.typography.titleMedium)
        Text("离开念念后，这台设备也会定期查看新消息，通常每 15 分钟一次。省电时可能晚一点。")
        Text("想更快收到通知，可以在家庭设置里订阅通知，再打开对应长辈的推送。")
        Column {
            if (enabled) TextButton(onClick = {
                BackgroundNotifications.stop(context)
                enabled = false
                message = "本机通知已关闭。"
            }) { Text("关闭本机通知") }
            else Button(onClick = {
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else if (BackgroundNotifications.permitted(context)) enable()
                else message = "请在系统通知设置中允许念念发送通知。"
            }) { Text("开启本机通知") }
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("系统通知设置") }
        }
        if (message.isNotBlank()) Text(message)
    }
}
