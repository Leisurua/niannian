package org.example.niannian.feature.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import org.example.niannian.ui.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.example.niannian.feature.conversation.AndroidConversationVoice

private const val IDENTITY = "您好，我是小念，是您的 AI 陪伴伙伴，不会冒充真实家人。"
private const val ABILITIES = "我可以陪您聊天、查看提醒，也可以帮您向家人发送求助。请勿在聊天中提供密码或验证码。"
private const val PRIVACY = "语音、家庭记忆、交流摘要、互动统计和分享给家人等功能需要分别授权。您可以随时在「我的」里打开「隐私与授权」，查看或撤回。不开启这些功能也可以打字聊天。"

@Composable
internal fun ElderWelcome(readOnOpen: Boolean = false, close: () -> Unit) {
    val context = LocalContext.current
    val voice = remember(context) { AndroidConversationVoice(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var reading by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    fun read() {
        reading = true
        unavailable = false
        voice.speak("$IDENTITY $ABILITIES $PRIVACY", slow = true, started = {},
            finished = { reading = false }, failed = { reading = false; unavailable = true })
    }
    LaunchedEffect(readOnOpen) { if (readOnOpen) read() }
    LaunchedEffect(reading) {
        if (reading) {
            delay(60_000)
            voice.stop()
            reading = false
            unavailable = true
        }
    }
    DisposableEffect(lifecycle, voice) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                voice.stop()
                reading = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            voice.close()
        }
    }
    AlertDialog(onDismissRequest = close, containerColor = PaperCard, shape = RoundedCornerShape(28.dp),
        title = { Text("认识念念", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(IDENTITY, style = MaterialTheme.typography.titleMedium, color = Ink)
                Text(ABILITIES, style = MaterialTheme.typography.bodyMedium, color = InkSoft)
                Caption(PRIVACY)
                SoftButton(if (reading) "正在朗读" else "朗读说明", Modifier.fillMaxWidth(),
                    enabled = !reading, onClick = ::read)
                if (unavailable) Text("设备朗读暂不可用，请查看文字说明。", style = MaterialTheme.typography.bodyMedium, color = InkSoft)
            }
        },
        confirmButton = { NianNianPrimaryButton("我知道了", onClick = close) })
}
