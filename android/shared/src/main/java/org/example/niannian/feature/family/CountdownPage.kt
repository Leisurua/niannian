package org.example.niannian.feature.family

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.example.niannian.ui.*
import java.time.LocalDate
import kotlin.math.abs

@Composable
internal fun CountdownPage(store: CountdownStore, today: LocalDate, onBack: () -> Unit,
    behind: @Composable () -> Unit) {
    val palette = LocalSlatePalette.current
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var texture by rememberSaveable { mutableIntStateOf(0) }
    var deleting by rememberSaveable(selected) { mutableStateOf(false) }
    val selectedEvent = store.items.firstOrNull { it.id == selected }

    SlatePushPage("家庭倒数日", "把值得惦记的日子记下来", onBack, behind) {
        BackHandler(selectedEvent != null) { selected = null }
        AnimatedContent(
            targetState = selectedEvent?.id,
            transitionSpec = {
                (fadeIn(SlateSprings.Snappy) + scaleIn(SlateSprings.Snappy, initialScale = .94f))
                    .togetherWith(fadeOut(SlateSprings.Snappy))
            },
            label = "倒数日海报",
        ) { id ->
            val event = store.items.firstOrNull { it.id == id }
            if (event != null) CountdownPoster(event, today, texture, { selected = null },
                { store.pin(event.id) }, { texture = (texture + 1) % 3 }, { deleting = true })
            else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                store.featured?.let { event ->
                    val days = event.daysFrom(today)
                    Row(
                        Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(24.dp))
                            .clip(RoundedCornerShape(24.dp)).slateHeader(palette)
                            .clickable(role = Role.Button) { selected = event.id }.padding(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("置顶倒数日", Modifier.background(Color.White.copy(alpha = .12f), CircleShape)
                                .padding(horizontal = 10.dp, vertical = 3.dp), color = Color.White, fontSize = 10.sp)
                            Text("${event.title} ${dayDirection(days)}", color = Color.White, fontSize = 18.sp,
                                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("目标日 ${event.targetDate}", color = Color.White.copy(alpha = .65f), fontSize = 11.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(abs(days).toString(), color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Black)
                            Text("天", Modifier.background(if (days < 0) Color(0xFFE57A35) else Color(0xFFEF4444),
                                RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
                                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("家里的重要日子", Modifier.weight(1f), color = palette.inkSoft, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold)
                    SlateHomePill(if (adding) "收起" else "新增倒数日", onClick = { adding = !adding })
                }
                AnimatedVisibility(adding) {
                    CountdownForm(today) { title, date -> store.add(title, date); adding = false }
                }
                if (store.items.isEmpty() && !adding) {
                    Text("团聚、生日、纪念日，都可以记在这里。", color = palette.inkSoft, fontSize = 14.sp)
                }
                store.items.forEach { event ->
                    CountdownStrip(event, today, compact = false) { selected = event.id }
                }
            }
        }
    }
    if (deleting && selectedEvent != null) {
        AlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除这个倒数日？") },
            text = { Text("「${selectedEvent.title}」会从这台设备移除。") },
            confirmButton = { TextButton(onClick = {
                store.delete(selectedEvent.id); deleting = false; selected = null
            }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } })
    }
}

private fun dayDirection(days: Long) = when {
    days < 0 -> "已经"
    days > 0 -> "还有"
    else -> "就在今天"
}

@Composable
internal fun CountdownStrip(event: CountdownEvent?, today: LocalDate, compact: Boolean = true, onClick: () -> Unit) {
    val palette = LocalSlatePalette.current
    val shape = RoundedCornerShape(16.dp)
    val days = event?.daysFrom(today) ?: 0L
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(Color.White)
            .border(1.dp, palette.line, shape).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (compact) Icon(NianNianIcons.HeartOutline, null, Modifier.size(16.dp), tint = palette.accent)
            Column(Modifier.weight(1f)) {
                Text(event?.let { "${it.title} ${dayDirection(days)}" } ?: "记一个家里的重要日子",
                    color = palette.ink, fontSize = if (compact) 13.sp else 14.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (event == null) "家庭倒数日" else if (compact) "家庭倒数日 · ${event.targetDate}" else "${event.targetDate}",
                    color = palette.inkSoft, fontSize = 11.sp)
            }
            if (event == null) Icon(NianNianIcons.ChevronRight, null, Modifier.size(16.dp), tint = palette.inkSoft)
        }
        if (event != null) {
            Box(Modifier.fillMaxHeight().widthIn(min = if (compact) 52.dp else 68.dp)
                .background(if (days < 0) Color(0xFFF08C3A) else Color(0xFF3B82F6)).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(abs(days).toString(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.fillMaxHeight().width(if (compact) 32.dp else 40.dp)
                .background(if (days < 0) Color(0xFFDD7420) else Color(0xFF2563EB)), contentAlignment = Alignment.Center) {
                Text("天", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CountdownForm(today: LocalDate, onSave: (String, LocalDate) -> Unit) {
    val palette = LocalSlatePalette.current
    var title by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableStateOf("15") }
    var future by rememberSaveable { mutableStateOf(true) }
    val distance = days.toLongOrNull()
    val date = distance?.let { today.plusDays(if (future) it else -it) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.subSurface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        CountdownField(title, { title = it.take(48) }, "给这个日子起个名字", Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("周末团聚", "长辈生日", "医院复查").forEach { label ->
                SlateHomePill(label, background = Color.White, onClick = { title = label })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CountdownField(days, { days = it.filter { ch -> ch in '0'..'9' }.take(4) }, "天数", Modifier.width(70.dp), true)
            SlateHomePill("还有", background = if (future) palette.buttonBg else Color.White,
                ink = if (future) palette.buttonText else palette.ink, onClick = { future = true })
            SlateHomePill("已经", background = if (!future) palette.buttonBg else Color.White,
                ink = if (!future) palette.buttonText else palette.ink, onClick = { future = false })
            SlateHomePill("保存", enabled = title.isNotBlank() && date != null, background = palette.positive,
                ink = Color.White, onClick = { date?.let { onSave(title, it) } })
        }
        Text(date?.let { "目标日 $it" } ?: "填一下相隔多少天", color = palette.inkSoft, fontSize = 11.sp)
    }
}

@Composable
private fun CountdownField(value: String, change: (String) -> Unit, hint: String, modifier: Modifier, numeric: Boolean = false) {
    val palette = LocalSlatePalette.current
    BasicTextField(value, change, modifier, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        textStyle = TextStyle(color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium),
        decorationBox = { field ->
            Box(Modifier.background(Color.White, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (value.isEmpty()) Text(hint, color = palette.inkSoft, fontSize = 13.sp)
                field()
            }
        })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CountdownPoster(event: CountdownEvent, today: LocalDate, texture: Int, back: () -> Unit, pin: () -> Unit,
    changeTexture: () -> Unit, delete: () -> Unit) {
    val width = with(LocalDensity.current) { 36.dp.toPx() }
    val brush = when (texture) {
        0 -> Brush.horizontalGradient(0f to Color(0xFFE8C794), .5f to Color(0xFFE3BE87),
            .53f to Color(0xFFDFB77E), 1f to Color(0xFFE9C998), endX = width, tileMode = TileMode.Repeated)
        1 -> Brush.verticalGradient(listOf(Color(0xFF27272A), Color(0xFF09090B)))
        else -> Brush.linearGradient(listOf(Color(0xFFF6F1E9), Color(0xFFEAE1D5)))
    }
    val days = event.daysFrom(today)
    val header = when (texture) {
        0 -> if (days < 0) Color(0xFFE57A35) else Color(0xFF2F7CF6)
        1 -> if (days < 0) Color(0xFFC95A2B) else Color(0xFF18181B)
        else -> if (days < 0) Color(0xFFC95A2B) else Color(0xFF1F8A5B)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(brush).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SlateHomePill("返回列表", background = Color.Black.copy(alpha = .55f), ink = Color.White, onClick = back)
            Text(listOf("温润原木", "极简黑曜", "柔和宣纸")[texture],
                Modifier.background(Color.Black.copy(alpha = .55f), CircleShape).padding(horizontal = 9.dp, vertical = 5.dp),
                color = Color.White, fontSize = 11.sp)
        }
        val shape = RoundedCornerShape(22.dp)
        val flip = remember(event.id, texture) { Animatable(-82f) }
        LaunchedEffect(flip) { flip.animateTo(0f, SlateSprings.Gentle) }
        Column(Modifier.fillMaxWidth().graphicsLayer {
            rotationX = flip.value
            cameraDistance = 24 * density
        }.shadow(12.dp, shape).clip(shape).background(Color.White),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().background(header).padding(12.dp), contentAlignment = Alignment.Center) {
                Text("${event.title} ${dayDirection(days)}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 154.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    drawLine(Color.Black.copy(alpha = .05f), Offset(16.dp.toPx(), center.y),
                        Offset(size.width - 16.dp.toPx(), center.y), 1.dp.toPx())
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    RollingMetric(abs(days).toString(), if (abs(days) > 9999) 44.sp else 68.sp, Color(0xFF18181B))
                    Text("天", color = Color(0xFF71717A), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Box(Modifier.fillMaxWidth().background(Color(0xFFFAFAFA)).padding(11.dp), contentAlignment = Alignment.Center) {
                Text("目标日 ${event.targetDate}", color = Color(0xFF71717A), fontSize = 11.sp)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf((if (event.pinned) "已置顶首页" else "置顶首页") to pin, "换底纹" to changeTexture, "删除" to delete)
                .forEach { (label, action) ->
                    SlateHomePill(label, background = Color.Black.copy(alpha = .64f), ink = Color.White, onClick = action)
                }
        }
    }
}
