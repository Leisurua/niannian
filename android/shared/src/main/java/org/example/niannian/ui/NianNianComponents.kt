package org.example.niannian.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime

@Composable
fun NianNianCard(modifier: Modifier = Modifier, color: Color = PaperCard, onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
    spacing: androidx.compose.ui.unit.Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
    if (onClick == null) Surface(modifier.fillMaxWidth(), shape, color, shadowElevation = 2.dp,
        border = BorderStroke(1.dp, LineColor), content = body)
    else Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = color,
        shadowElevation = 2.dp, border = BorderStroke(1.dp, LineColor), content = body)
}

@Composable
fun NianNianHeroCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(Modifier.fillMaxWidth().shadow(5.dp, shape, ambientColor = Persimmon300, spotColor = Persimmon600).clip(shape)
        .drawWithCache {
            val gradient = Brush.linearGradient(0f to Color(0xFFFBE7D8), .65f to Color(0xFFF7DCC9),
                1f to Color(0xFFF4D2BC), end = Offset(size.width * .42f, size.height))
            val glow = Brush.radialGradient(listOf(Color.White.copy(alpha = .55f), Color.Transparent),
                center = Offset(size.width - 48.dp.toPx(), 48.dp.toPx()), radius = 88.dp.toPx())
            onDrawBehind { drawRect(gradient); drawRect(glow) }
        }
        .padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun NianNianPrimaryButton(label: String, modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 52.dp), enabled, shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Persimmon600, contentColor = Color.White)) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp).padding(end = 2.dp))
        Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
fun NianNianSageButton(label: String, modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 46.dp), enabled, shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Sage700, contentColor = Color.White)) { Text(label, textAlign = TextAlign.Center) }
}

@Composable
internal fun SoftButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    color: Color = PaperCard, ink: Color = Ink, outline: Color = LineColor, onClick: () -> Unit) {
    Surface(onClick, modifier.heightIn(min = 40.dp), enabled = enabled, shape = CircleShape,
        color = color, contentColor = if (enabled) ink else InkMute, border = BorderStroke(1.dp, outline)) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun StatusTag(label: String, color: Color = Sage50, ink: Color = Sage700) {
    Surface(shape = CircleShape, color = color, contentColor = ink) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun SettingsDivider() = HorizontalDivider(thickness = .7.dp, color = LineColor.copy(alpha = .7f))

@Composable
internal fun SettingsRow(title: String, subtitle: String = "", enabled: Boolean = true,
    onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {
        if (onClick != null) Text("›", fontSize = 23.sp, color = InkMute)
    }) {
    Row(Modifier.fillMaxWidth()
        .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 50.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) Ink else InkMute)
            if (subtitle.isNotBlank()) Caption(subtitle)
        }
        trailing()
    }
}

@Composable
fun NianNianSwitchRow(title: String, checked: Boolean, subtitle: String = "", enabled: Boolean = true,
    onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp)
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle.isNotBlank()) Caption(subtitle)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled, colors = SwitchDefaults.colors(
            checkedTrackColor = Sage700, checkedThumbColor = Color.White,
            uncheckedTrackColor = PaperDeep, uncheckedThumbColor = Color.White, uncheckedBorderColor = LineColor))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NianNianBottomSheet(title: String, close: () -> Unit, dismissEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit) {
    val canDismiss by rememberUpdatedState(dismissEnabled)
    ModalBottomSheet(onDismissRequest = { if (canDismiss) close() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || canDismiss }),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = dismissEnabled),
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), containerColor = PaperCard,
        scrimColor = Ink.copy(alpha = .44f), dragHandle = {
            BottomSheetDefaults.DragHandle(width = 38.dp, height = 5.dp, color = LineColor)
        }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            content()
            SoftButton("关闭", Modifier.fillMaxWidth(), enabled = dismissEnabled, onClick = close)
        }
    }
}

@Composable
fun NianNianEmptyState(title: String, message: String, orb: Boolean = false) {
    NianNianCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (orb) PersimmonCompanionOrb(66.dp, animated = false)
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(message, color = InkSoft, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun NianNianOfflineBanner(message: String, retry: (() -> Unit)? = null) {
    NianNianCard(color = WarningBackground) {
        Text(message, color = WarningInk, style = MaterialTheme.typography.bodyMedium)
        if (retry != null) TextButton(onClick = retry) { Text("重新连接") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NianNianTimePickerDialog(initial: LocalTime, close: () -> Unit, select: (LocalTime) -> Unit) {
    val picker = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    AlertDialog(onDismissRequest = close, title = { Text("选择时间") },
        text = { TimePicker(state = picker, layoutType = TimePickerLayoutType.Vertical) },
        confirmButton = { TextButton(onClick = { select(LocalTime.of(picker.hour, picker.minute)); close() }) { Text("确定") } },
        dismissButton = { TextButton(onClick = close) { Text("取消") } })
}

@Composable
internal fun TimeChoice(label: String, value: String, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("$label · $value") }
    if (open) NianNianTimePickerDialog(runCatching { LocalTime.parse(value) }.getOrDefault(LocalTime.of(8, 0)),
        { open = false }) { change(it.toString()) }
}

@Composable
internal fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = InkSoft)
}

@Composable
internal fun PageTitle(title: String, subtitle: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        if (subtitle.isNotBlank()) Caption(subtitle)
    }
}

@Composable
internal fun <T> Choices(values: List<Pair<T, String>>, selected: T, badges: Map<T, Int> = emptyMap(), onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup().background(PaperDeep, CircleShape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        values.forEach { (value, label) ->
            val active = selected == value
            Box(Modifier.weight(1f).clip(CircleShape).background(if (active) PaperCard else Color.Transparent)
                .selectable(active, role = Role.Tab) { onSelect(value) }.heightIn(min = 42.dp)
                .padding(horizontal = 4.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                val badge = badges[value]?.takeIf { it > 0 }?.let { " (${if (it > 99) "99+" else it})" }.orEmpty()
                Text(label + badge, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                    color = if (active) Ink else InkSoft)
            }
        }
    }
}

@Composable
internal fun Field(value: String, change: (String) -> Unit, label: String, single: Boolean = true) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = single,
        minLines = if (single) 1 else 3, maxLines = if (single) 1 else 6, shape = RoundedCornerShape(15.dp),
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Paper, focusedContainerColor = PaperCard,
            unfocusedBorderColor = LineColor))
}

@Composable
internal fun Confirm(title: String, explanation: String, close: () -> Unit, label: String = "确认",
    enabled: Boolean = true, action: () -> Unit) {
    AlertDialog(onDismissRequest = close, containerColor = PaperCard, shape = RoundedCornerShape(26.dp),
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) }, text = {
        Box(Modifier.verticalScroll(rememberScrollState())) { Text(explanation) }
    }, confirmButton = {
        val color = if (label.contains("撤回") || label.contains("删除")) Danger else MaterialTheme.colorScheme.primary
        SoftButton(label, enabled = enabled, color = color, ink = Color.White, outline = color) { action(); close() }
    }, dismissButton = { SoftButton("取消", onClick = close) })
}

