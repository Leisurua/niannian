package org.example.niannian.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalTime

@Composable
fun NianNianCard(modifier: Modifier = Modifier, color: Color = PaperCard, onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
    if (onClick == null) Surface(modifier.fillMaxWidth(), shape, color, border = BorderStroke(1.dp, LineColor), content = body)
    else Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = color,
        border = BorderStroke(1.dp, LineColor), content = body)
}

@Composable
fun NianNianHeroCard(sage: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = if (sage) listOf(Sage50, Sage100) else listOf(Persimmon50, Persimmon100)
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(colors), RoundedCornerShape(28.dp))
        .padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun NianNianPrimaryButton(label: String, modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 54.dp), enabled, shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Persimmon600)) { Text(label, textAlign = TextAlign.Center) }
}

@Composable
fun NianNianSageButton(label: String, modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 54.dp), enabled, shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Sage700)) { Text(label, textAlign = TextAlign.Center) }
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
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NianNianBottomSheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PaperCard) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .padding(start = 22.dp, end = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            content()
            TextButton(onClick = close, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("关闭") }
        }
    }
}

@Composable
fun NianNianEmptyState(title: String, message: String, orb: Boolean = false) {
    NianNianCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (orb) PersimmonCompanionOrb(66.dp, animated = false)
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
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
    Row(Modifier.fillMaxWidth().background(PaperDeep, RoundedCornerShape(22.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        values.forEach { (value, label) ->
            FilterChip(selected == value, { onSelect(value) }, {
                Text(label, textAlign = TextAlign.Center)
            }, trailingIcon = badges[value]?.takeIf { it > 0 }?.let { count ->
                { Badge { Text(if (count > 99) "99+" else count.toString()) } }
            },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp), border = null,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PaperCard,
                    selectedLabelColor = Ink, labelColor = InkSoft))
        }
    }
}

@Composable
internal fun Field(value: String, change: (String) -> Unit, label: String, single: Boolean = true) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = single,
        minLines = if (single) 1 else 3, maxLines = if (single) 1 else 6, shape = RoundedCornerShape(16.dp))
}

@Composable
internal fun Confirm(title: String, explanation: String, close: () -> Unit, label: String = "确认",
    enabled: Boolean = true, action: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Box(Modifier.verticalScroll(rememberScrollState())) { Text(explanation) }
    }, confirmButton = {
        TextButton(enabled = enabled, onClick = { action(); close() }) { Text(label) }
    }, dismissButton = { TextButton(onClick = close) { Text("取消") } })
}
