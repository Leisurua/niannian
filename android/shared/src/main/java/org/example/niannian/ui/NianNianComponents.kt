package org.example.niannian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.example.niannian.feature.family.NianNianIcons
import java.time.LocalTime

@Composable
fun NianNianCard(
    modifier: Modifier = Modifier,
    color: Color = PaperCard,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
    spacing: Dp = 10.dp,
    cornerRadius: Dp = 28.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val shadowModifier = modifier
        .fillMaxWidth()
        .shadow(
            elevation = 8.dp,
            shape = shape,
            ambientColor = Color(0x141C1C1E),
            spotColor = Color(0x121C1C1E)
        )
    val body: @Composable () -> Unit = {
        Column(
            Modifier.padding(padding),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content
        )
    }
    if (onClick == null) {
        Surface(shadowModifier, shape = shape, color = color, content = body)
    } else {
        Surface(onClick = onClick, modifier = shadowModifier, shape = shape, color = color, content = body)
    }
}

@Composable
fun NianNianHeroCard(
    modifier: Modifier = Modifier,
    sage: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(32.dp)
    val shadowColor = if (sage) Color(0x1F267A4B) else Color(0x1FD95520)
    Column(
        modifier
            .fillMaxWidth()
            .shadow(12.dp, shape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .background(PaperCard)
            .drawWithCache {
                val wash = if (sage) {
                    Brush.radialGradient(
                        listOf(Sage100.copy(alpha = .75f), Color.Transparent),
                        center = Offset(size.width * .88f, size.height * .08f),
                        radius = size.width * .78f
                    )
                } else {
                    Brush.radialGradient(
                        listOf(Persimmon100.copy(alpha = .55f), Color.Transparent),
                        center = Offset(size.width * .88f, size.height * .08f),
                        radius = size.width * .78f
                    )
                }
                val bottomWash = if (sage) {
                    Brush.radialGradient(
                        listOf(Sage50.copy(alpha = .9f), Color.Transparent),
                        center = Offset(size.width * .12f, size.height * .95f),
                        radius = size.width * .65f
                    )
                } else {
                    Brush.radialGradient(
                        listOf(Color(0xFFFFF5E8).copy(alpha = .8f), Color.Transparent),
                        center = Offset(size.width * .12f, size.height * .95f),
                        radius = size.width * .65f
                    )
                }
                onDrawBehind {
                    drawRect(wash)
                    drawRect(bottomWash)
                }
            }
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

@Composable
fun NianNianPrimaryButton(
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 58.dp),
        enabled = enabled,
        shape = CircleShape,
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 1.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Persimmon500,
            contentColor = Color.White,
            disabledContainerColor = PaperDeep,
            disabledContentColor = InkMute
        )
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun NianNianSageButton(
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled,
        shape = CircleShape,
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp, pressedElevation = 1.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Sage700,
            contentColor = Color.White,
            disabledContainerColor = PaperDeep,
            disabledContentColor = InkMute
        )
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SoftButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Paper,
    ink: Color = Ink,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 46.dp),
        enabled = enabled,
        shape = CircleShape,
        color = if (enabled) color else PaperDeep.copy(alpha = .7f),
        contentColor = if (enabled) ink else InkMute
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Icon(icon, null, Modifier.size(18.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun StatusTag(label: String, color: Color = Sage50, ink: Color = Sage700, icon: ImageVector? = null) {
    Surface(shape = CircleShape, color = color, contentColor = ink) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, null, Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun SettingsDivider() = HorizontalDivider(thickness = 0.7.dp, color = LineColor.copy(alpha = .75f))

@Composable
internal fun SettingsRow(
    title: String,
    subtitle: String = "",
    enabled: Boolean = true,
    icon: ImageVector? = null,
    iconBackground: Color = Paper,
    iconTint: Color = InkSoft,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {
        if (onClick != null) Icon(NianNianIcons.ChevronRight, null, Modifier.size(20.dp), tint = InkMute)
    }
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 58.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (icon != null) {
            Surface(
                Modifier.size(42.dp),
                shape = RoundedCornerShape(14.dp),
                color = iconBackground,
                contentColor = iconTint
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(20.dp))
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) Ink else InkMute)
            if (subtitle.isNotBlank()) Caption(subtitle)
        }
        trailing()
    }
}

@Composable
fun NianNianSwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String = "",
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) Ink else InkMute)
            if (subtitle.isNotBlank()) Caption(subtitle)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Sage500,
                checkedThumbColor = Color.White,
                uncheckedTrackColor = PaperDeep,
                uncheckedThumbColor = Color.White,
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NianNianBottomSheet(
    title: String,
    close: () -> Unit,
    dismissEnabled: Boolean = true,
    showCloseButton: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val canDismiss by rememberUpdatedState(dismissEnabled)
    ModalBottomSheet(
        onDismissRequest = { if (canDismiss) close() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || canDismiss }
        ),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = dismissEnabled),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = PaperCard,
        scrimColor = Color(0x521C1C1E),
        dragHandle = {
            BottomSheetDefaults.DragHandle(width = 40.dp, height = 5.dp, color = PaperDeep)
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                if (dismissEnabled) {
                    Surface(
                        onClick = close,
                        modifier = Modifier.size(36.dp),
                        shape = CircleShape,
                        color = Paper
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(NianNianIcons.Close, "关闭", Modifier.size(18.dp), tint = InkSoft)
                        }
                    }
                }
            }
            content()
            if (showCloseButton) {
                SoftButton("关闭", Modifier.fillMaxWidth(), enabled = dismissEnabled, onClick = close)
            }
        }
    }
}

@Composable
fun NianNianEmptyState(title: String, message: String, orb: Boolean = false) {
    NianNianCard {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (orb) PersimmonCompanionOrb(72.dp, animated = false)
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = InkSoft, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun NianNianOfflineBanner(message: String, retry: (() -> Unit)? = null) {
    NianNianCard(color = WarningBackground, cornerRadius = 24.dp) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(message, Modifier.weight(1f), color = WarningInk, style = MaterialTheme.typography.bodyMedium)
            if (retry != null) {
                SoftButton("重连", color = PaperCard, ink = WarningInk, onClick = retry)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NianNianTimePickerDialog(initial: LocalTime, close: () -> Unit, select: (LocalTime) -> Unit) {
    val picker = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = close,
        containerColor = PaperCard,
        shape = RoundedCornerShape(28.dp),
        title = { Text("选择时间", style = MaterialTheme.typography.headlineSmall) },
        text = { TimePicker(state = picker, layoutType = TimePickerLayoutType.Vertical) },
        confirmButton = {
            SoftButton("确定", color = MaterialTheme.colorScheme.primary, ink = Color.White) {
                select(LocalTime.of(picker.hour, picker.minute))
                close()
            }
        },
        dismissButton = { SoftButton("取消", onClick = close) }
    )
}

@Composable
internal fun TimeChoice(label: String, value: String, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SoftButton("$label · $value", Modifier.fillMaxWidth(), color = Paper, ink = Ink) { open = true }
    if (open) {
        NianNianTimePickerDialog(
            runCatching { LocalTime.parse(value) }.getOrDefault(LocalTime.of(8, 0)),
            { open = false }
        ) { change(it.toString()) }
    }
}

@Composable
internal fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = InkSoft)
}

@Composable
internal fun PageTitle(title: String, subtitle: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.displaySmall, color = Ink)
        if (subtitle.isNotBlank()) Caption(subtitle)
    }
}

@Composable
internal fun <T> Choices(
    values: List<Pair<T, String>>,
    selected: T,
    badges: Map<T, Int> = emptyMap(),
    onSelect: (T) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectableGroup()
            .background(Paper, CircleShape)
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        values.forEach { (value, label) ->
            val active = selected == value
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .selectable(active, role = Role.Tab) { onSelect(value) },
                shape = CircleShape,
                color = if (active) PaperCard else Color.Transparent,
                shadowElevation = if (active) 2.dp else 0.dp
            ) {
                Box(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    val badge = badges[value]?.takeIf { it > 0 }?.let { " (${if (it > 99) "99+" else it})" }.orEmpty()
                    Text(
                        label + badge,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) Ink else InkSoft
                    )
                }
            }
        }
    }
}

@Composable
internal fun Field(value: String, change: (String) -> Unit, label: String, single: Boolean = true) {
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = single,
        minLines = if (single) 1 else 3,
        maxLines = if (single) 1 else 6,
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = Paper,
            focusedContainerColor = PaperCard,
            unfocusedBorderColor = Color.Transparent,
            focusedBorderColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
internal fun Confirm(
    title: String,
    explanation: String,
    close: () -> Unit,
    label: String = "确认",
    enabled: Boolean = true,
    action: () -> Unit
) {
    AlertDialog(
        onDismissRequest = close,
        containerColor = PaperCard,
        shape = RoundedCornerShape(28.dp),
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Box(Modifier.verticalScroll(rememberScrollState())) {
                Text(explanation, style = MaterialTheme.typography.bodyMedium, color = InkSoft)
            }
        },
        confirmButton = {
            val color = if (label.contains("撤回") || label.contains("删除")) Danger else MaterialTheme.colorScheme.primary
            SoftButton(label, enabled = enabled, color = color, ink = Color.White) { action(); close() }
        },
        dismissButton = { SoftButton("取消", onClick = close) }
    )
}
