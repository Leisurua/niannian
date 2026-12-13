package org.example.niannian.feature.game

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import org.example.niannian.feature.family.NianNianIcons
import kotlinx.coroutines.delay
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
internal fun MatchGamePanel(scale: Float, voiceAllowed: Boolean, behind: (@Composable () -> Unit)? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var pairs by remember { mutableStateOf(true) }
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

    SlatePushPage("轻松配对游戏", "慢慢玩，每一局都不用计时", onClose, behind) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val palette = LocalSlatePalette.current
            Row(Modifier.fillMaxWidth().background(palette.subSurface, RoundedCornerShape(16.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(true to "翻牌配对", false to "看图找一样").forEach { (mode, label) ->
                    SoftButton(label, Modifier.weight(1f), color = if (pairs == mode) palette.buttonBg else palette.subSurface,
                        ink = if (pairs == mode) palette.buttonText else palette.inkSoft) {
                        stopSpeech()
                        pairs = mode
                    }
                }
            }
            if (pairs) {
                PairCards()
                return@Column
            }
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
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), color = palette.subSurface) {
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
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), color = LocalSlatePalette.current.subSurface) {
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

@Composable
private fun PairCards() {
    val palette = LocalSlatePalette.current
    val faces = listOf("🍊" to "柿子", "🌼" to "桂花", "🍵" to "清茶", "🪭" to "折扇")
    var round by remember { mutableIntStateOf(0) }
    val cards = remember(round) { (faces + faces).shuffled() }
    var opened by remember(round) { mutableStateOf(emptyList<Int>()) }
    var matched by remember(round) { mutableStateOf(emptySet<Int>()) }
    var moves by remember(round) { mutableIntStateOf(0) }
    LaunchedEffect(round, opened) {
        if (opened.size == 2) {
            if (cards[opened[0]] == cards[opened[1]]) matched = matched + opened
            else delay(700)
            opened = emptyList()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("已配对 " + matched.size / 2 + "/4 · 试了 " + moves + " 次",
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = palette.inkSoft,
                style = MaterialTheme.typography.bodySmall)
            SoftButton("重新洗牌", color = palette.subSurface, ink = palette.ink) { round++ }
        }
        for (row in 0..1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (column in 0..3) {
                    val index = row * 4 + column
                    val face = cards[index]
                    val paired = index in matched
                    val revealed = paired || index in opened
                    val degrees by animateFloatAsState(if (revealed) 180f else 0f, SlateSprings.Snappy, label = "翻牌")
                    val isFront = degrees >= 90f
                    Box(Modifier.weight(1f).aspectRatio(1f).graphicsLayer {
                        rotationY = degrees
                        cameraDistance = 18.dp.toPx()
                    }.clip(RoundedCornerShape(16.dp))
                        .background(when { paired -> palette.positiveBg; isFront -> palette.subSurface; else -> palette.buttonBg })
                        .clickable(enabled = !revealed && opened.size < 2, role = Role.Button) {
                            opened = opened + index
                            if (opened.size == 2) moves++
                        }.semantics { contentDescription = if (revealed) face.second + if (paired) "，已配对" else "" else "翻开第 " + (index + 1) + " 张牌" },
                        contentAlignment = Alignment.Center) {
                        if (isFront) Column(Modifier.graphicsLayer { rotationY = 180f }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(face.first, fontSize = 23.sp)
                            Text(face.second, color = palette.ink, style = MaterialTheme.typography.labelSmall)
                        } else Text("✦", fontSize = 22.sp, color = Color.White.copy(alpha = .55f))
                    }
                }
            }
        }
        if (matched.size == cards.size) NianNianCard(color = palette.positiveBg, cornerRadius = 20.dp) {
            Text("四组都配上啦！", style = MaterialTheme.typography.titleMedium, color = palette.positive)
            Text("想再玩一局，就点「重新洗牌」。", color = palette.inkSoft)
        } else Caption("一次翻开两张，找出一样的那一对。")
    }
}
