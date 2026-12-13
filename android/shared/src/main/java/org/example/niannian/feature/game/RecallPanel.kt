package org.example.niannian.feature.game

import android.content.Intent
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.example.niannian.feature.memory.MemoryModel
import org.example.niannian.ui.*

private val generalPrompts = listOf(
    "小时候的游戏" to "小时候，您最喜欢玩什么？常和谁一起玩？",
    "家的味道" to "有没有一道菜，让您想起一次开心的团聚？",
    "熟悉的老地方" to "过去常去的地方里，哪一个最让您怀念？",
    "光阴留声" to "哪首歌会让您想起一段好时光？",
)

@Composable
internal fun RecallPanel(model: MemoryModel, familyId: String, allowed: Boolean, scale: Float,
    onChat: ((String) -> Unit)? = null, behind: (@Composable () -> Unit)? = null, close: () -> Unit) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var useFamily by remember(familyId, allowed) { mutableStateOf(false) }
    var turn by remember { mutableIntStateOf(0) }
    val personal = allowed && useFamily && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    var titles by remember(familyId, personal, turn) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(familyId, personal, turn) {
        if (!personal) return@LaunchedEffect
        while (true) {
            titles = try {
                model.recallTitles(familyId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            delay(15_000)
        }
    }
    val available = if (personal) titles.orEmpty() else emptyList()
    val publicTopic = generalPrompts[turn % generalPrompts.size]
    val privateTitle = available.getOrNull(turn % available.size.coerceAtLeast(1))
    val title = privateTitle ?: publicTopic.first
    val prompt = if (privateTitle == null) publicTopic.second else "想想「" + privateTitle + "」。当时有哪件小事最难忘？"
    val context = LocalContext.current
    val palette = LocalSlatePalette.current

    SlatePushPage("温暖回忆引导", "从一件熟悉的小事说起", close, behind) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            androidx.compose.runtime.key(personal) { Crossfade(title to prompt, label = "回忆话题") { (topic, question) ->
                NianNianCard(color = palette.subSurface, cornerRadius = 26.dp, spacing = 12.dp) {
                    Text(topic, style = MaterialTheme.typography.titleLarge, color = palette.ink)
                    Text(question, fontSize = (20 * scale).sp, color = palette.ink,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Caption(if (topic == publicTopic.first) "想起多少，就聊多少。" else "来自您同意使用的家庭记忆。")
                }
            }
            }
            if (personal && titles == null) Caption("正在找您愿意一起回顾的记忆。")
            if (personal && titles?.isEmpty() == true) Caption("还没有可用的家庭记忆，先聊聊这个话题吧。")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("换一段回忆", Modifier.weight(1f), color = palette.subSurface, ink = palette.ink) { turn++ }
                if (onChat != null && !personal) SoftButton("跟小念聊聊", Modifier.weight(1f),
                    color = palette.buttonBg, ink = palette.buttonText) { onChat(prompt) }
                if (onChat == null && !palette.elder) SoftButton("分享话题", Modifier.weight(1f),
                    color = palette.buttonBg, ink = palette.buttonText) {
                    val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, publicTopic.first + "\n" + publicTopic.second)
                    context.startActivity(Intent.createChooser(share, "分享回忆话题"))
                }
            }
            if (allowed) TextButton(onClick = { useFamily = !useFamily }) {
                Text(if (useFamily) "看看其他话题" else "从我的家庭记忆里找")
            }
        }
    }
}
