package org.example.niannian.feature.game

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.example.niannian.feature.conversation.AndroidConversationVoice
import org.example.niannian.ui.*
import org.example.niannian.shared.R
import kotlin.coroutines.resume

private const val INSTRUCTION = "看看上面的图，点下面和它一样的那张。"

@Composable
internal fun MatchGamePanel(scale: Float, voiceAllowed: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var round by remember { mutableStateOf(MatchRound.start()) }
    var speechJob by remember { mutableStateOf<Job?>(null) }
    var speaking by remember { mutableStateOf(false) }
    var speechError by remember { mutableStateOf(false) }

    fun stopSpeech() { speechJob?.cancel() }
    fun speak() {
        if (!voiceAllowed || speaking || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        speaking = true
        speechError = false
        speechJob = scope.launch {
            try {
                val voice = AndroidConversationVoice(context)
                try {
                    val completed = withTimeoutOrNull(12_000) {
                        suspendCancellableCoroutine { waiting ->
                            voice.speak(INSTRUCTION, slow = true, started = {},
                                finished = { if (waiting.isActive) waiting.resume(true) },
                                failed = { if (waiting.isActive) waiting.resume(false) })
                        }
                    }
                    speechError = completed != true
                } finally {
                    voice.close()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                speechError = true
            } finally {
                speaking = false
            }
        }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) stopSpeech()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stopSpeech()
        }
    }
    LaunchedEffect(voiceAllowed) {
        if (!voiceAllowed) stopSpeech()
    }

    NianNianBottomSheet("看图找一样", onClose) {
        StatusTag("轻松一刻", Persimmon50, Persimmon700)
        val question = round.question
        if (question == null) {
            Text("找完啦", style = MaterialTheme.typography.titleLarge)
            Text("完成 ${round.questions.size} 题，共点选 ${round.attempts} 次",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            NianNianPrimaryButton("再玩一局") {
                round = MatchRound.start()
                speechError = false
            }
        } else {
            Text(INSTRUCTION, style = MaterialTheme.typography.titleLarge)
            Caption("第 ${round.index + 1} / ${round.questions.size} 题")
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), color = Persimmon50) {
                    Column(Modifier.padding(horizontal = 38.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) { ItemPicture(question.target, scale) }
                }
            }
            ChoiceButtons(question, scale, enabled = !round.solved) { item ->
                if (round.question == question) round = round.choose(item)
            }
            Text(when (round.feedback) {
                MatchFeedback.FOUND -> "找对啦！"
                MatchFeedback.TRY_AGAIN -> "再看看上面的图，慢慢找。"
                null -> "请选择一张图"
            }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Sage700)
            if (round.solved) {
                NianNianPrimaryButton(if (round.index == round.questions.lastIndex) "看结果" else "下一题") {
                    stopSpeech()
                    speechError = false
                    round = round.advance()
                }
            } else if (voiceAllowed) {
                SoftButton(if (speaking) "正在朗读" else "听一下怎么玩", enabled = !speaking, onClick = ::speak)
            }
            if (speechError) Caption("暂时无法朗读，可以继续看文字。")
        }
    }
}

@Composable
private fun ChoiceButtons(question: MatchQuestion, scale: Float, enabled: Boolean, onChoose: (MatchItem) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val showRow = maxWidth >= 270.dp && LocalDensity.current.fontScale * scale <= 1.3f
        if (showRow) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                question.choices.forEach { item -> ChoiceButton(item, scale, enabled, Modifier.weight(1f), onChoose) }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                question.choices.forEach { item -> ChoiceButton(item, scale, enabled, Modifier.fillMaxWidth(), onChoose) }
            }
        }
    }
}

@Composable
private fun ChoiceButton(item: MatchItem, scale: Float, enabled: Boolean, modifier: Modifier, onChoose: (MatchItem) -> Unit) {
    Surface(onClick = { onChoose(item) }, enabled = enabled, modifier = modifier.heightIn(min = 96.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), color = Paper,
        border = androidx.compose.foundation.BorderStroke(1.dp, LineColor)) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) { ItemPicture(item, scale) }
    }
}

@Composable
private fun ItemPicture(item: MatchItem, scale: Float) {
    val icon = when (item) {
        MatchItem.APPLE -> R.drawable.match_apple
        MatchItem.BANANA -> R.drawable.match_banana
        MatchItem.CUP -> R.drawable.match_cup
        MatchItem.UMBRELLA -> R.drawable.match_umbrella
        MatchItem.FISH -> R.drawable.match_fish
        MatchItem.KEY -> R.drawable.match_key
        MatchItem.LEAF -> R.drawable.match_leaf
        MatchItem.CLOCK -> R.drawable.match_clock
    }
    // The adjacent item label is also the spoken name for the image and its button.
    Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(62.dp))
    Text(item.label, textAlign = TextAlign.Center, fontSize = (18 * scale).sp)
}
