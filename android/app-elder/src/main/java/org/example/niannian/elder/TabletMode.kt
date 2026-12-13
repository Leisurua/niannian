package org.example.niannian.elder

import android.app.Activity
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import org.example.niannian.ui.InkSoft
import org.example.niannian.ui.NianNianPrimaryButton
import org.example.niannian.ui.Paper
import org.example.niannian.ui.PaperCard

class TabletAdminReceiver : DeviceAdminReceiver()

class TabletRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "org.example.niannian.elder.EXIT_TABLET_MODE") return
        val released = TabletPolicy(context).release()
        setResultCode(if (released) Activity.RESULT_OK else Activity.RESULT_CANCELED)
        setResultData(if (released) "Tablet mode released" else "Tablet policy could not be released")
    }
}

private class TabletPolicy(private val context: Context) {
    private val manager = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(context, TabletAdminReceiver::class.java)
    private val home = ComponentName(context.packageName, "org.example.niannian.elder.TabletHome")
    private val packages = context.packageManager
    val owner: Boolean get() = manager.isDeviceOwnerApp(context.packageName)
    val configured: Boolean get() = owner && manager.isLockTaskPermitted(context.packageName) &&
        packages.getComponentEnabledSetting(home) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun configure() {
        check(owner)
        setHomeEnabled(true)
        manager.addPersistentPreferredActivity(admin, IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addCategory(Intent.CATEGORY_DEFAULT)
        }, home)
        manager.setLockTaskPackages(admin, arrayOf(context.packageName))
        check(configured)
    }

    fun release(): Boolean {
        if (!owner) return false
        val homeReleased = runCatching { manager.clearPackagePersistentPreferredActivities(admin, context.packageName) }
        val taskReleased = runCatching { manager.setLockTaskPackages(admin, emptyArray()) }
        val aliasReleased = runCatching { setHomeEnabled(false) }
        return homeReleased.isSuccess && taskReleased.isSuccess && aliasReleased.isSuccess
    }

    private fun setHomeEnabled(enabled: Boolean) {
        packages.setComponentEnabledSetting(home,
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
    }
}

internal class TabletMode(private val activity: Activity) {
    private val policy = TabletPolicy(activity)
    private val activities = activity.getSystemService(ActivityManager::class.java)
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private val status = MutableStateFlow("")
    val locked: Boolean get() = policy.configured && activities.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_LOCKED

    fun resume() {
        status.value = when {
            !policy.owner -> "这台平板现在可以正常使用其他应用。若想只打开念念，请先请管理平板的人帮您设置。"
            !policy.configured -> "现在可以开启专用模式，让这台平板只打开念念。"
            keyguard.isKeyguardLocked -> "解锁后，平板会自动打开念念。"
            else -> runCatching {
                if (!locked) activity.startLockTask()
                if (locked) "专用模式已开启。重启并解锁后，平板会自动打开念念。"
                else "专用模式暂未开启，请让管理这台平板的人检查一下。"
            }.getOrElse {
                if (policy.release()) "没能开启专用模式，平板已恢复正常使用。"
                else "没能开启专用模式，请让管理这台平板的人帮您恢复。"
            }
        }
    }

    private fun activate() {
        if (!policy.owner) return
        try {
            policy.configure()
            resume()
        } catch (_: Exception) {
            status.value = if (policy.release()) "没能开启专用模式，平板已恢复正常使用。"
                else "没能开启专用模式，请让管理这台平板的人帮您恢复。"
        }
    }

    @Composable
    fun Settings() {
        val current by status.collectAsState()
        var confirming by remember { mutableStateOf(false) }
        Text("专用平板模式", fontSize = 22.sp)
        Text(current, fontSize = 18.sp)
        if (policy.owner && !locked) {
            Button(onClick = { confirming = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text("启用平板模式", fontSize = 18.sp)
            }
        }
        if (confirming) {
            AlertDialog(onDismissRequest = { confirming = false }, containerColor = PaperCard,
                shape = RoundedCornerShape(28.dp), title = { Text("启用专用平板模式？") },
                text = { Text("开启后，解锁平板就会进入念念。使用期间无法返回桌面，需要请管理这台平板的人帮您退出。") },
                confirmButton = { NianNianPrimaryButton("启用", Modifier) { confirming = false; activate() } },
                dismissButton = { FilledTonalButton(onClick = { confirming = false },
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Paper, contentColor = InkSoft)) { Text("取消") } })
        }
    }
}
