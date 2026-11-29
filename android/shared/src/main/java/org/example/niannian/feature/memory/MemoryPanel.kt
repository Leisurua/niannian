package org.example.niannian.feature.memory

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.example.niannian.ui.*
import java.io.ByteArrayOutputStream

@Composable
internal fun MemoryPage(model: MemoryModel, family: String, user: String, subject: String, available: Boolean,
    offline: Boolean, familyApp: Boolean, allowWrites: Boolean = true, addFirst: Boolean = false) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    var target by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Pair<String, Uri>?>(null) }
    var detail by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(addFirst) }
    var editing by remember { mutableStateOf<MemoryItem?>(null) }
    var confirmation by remember { mutableStateOf("") }
    var photoOpen by remember { mutableStateOf(false) }
    val current = available && state.familyId == family && state.userId == user
    val editable = current && allowWrites && !state.busy && !state.pending
    val selected = state.selected?.takeIf { it.subject == subject && it.id == detail && current }
    val choosePhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = target
        target = null
        if (id != null && uri != null) picked = id to uri
    }
    LaunchedEffect(available, offline, picked, allowWrites) {
        if (offline || !allowWrites) { picked = null; return@LaunchedEffect }
        val (id, uri) = picked?.takeIf { available } ?: return@LaunchedEffect
        // GetContent can stop the Activity. Wait for the current scope and re-read the item before upload.
        model.resumePhotoSelection(family, user, id, context.contentResolver.getType(uri).orEmpty()) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(bytes.size() + count <= 5 * 1024 * 1024) { "照片需小于 5 MB。" }
                    bytes.write(buffer, 0, count)
                }
                bytes.toByteArray()
            } ?: error("无法读取所选照片。")
        }
        if (model.state.value.selected?.id == id) detail = id
        picked = null
    }

    if (!current) {
        LaunchedEffect(Unit) {
            detail = null; if (!available) creating = false; editing = null; photoOpen = false; confirmation = ""
        }
        if (offline) NianNianOfflineBanner("当前离线 · 私有家庭记忆和照片已隐藏")
        else NianNianEmptyState("家庭记忆暂不可用", "请确认连接、家庭成员身份及长辈的分项授权。")
        return
    }
    val items = state.items.filter { it.subject == subject && (it.status == "CONFIRMED" || familyApp && it.status == "PENDING") }
    if (allowWrites && subject.isNotBlank()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(enabled = editable, onClick = { creating = true }) { Text("+ 录入") }
        }
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.error.isNotBlank()) {
        Text(state.error, color = Danger)
        TextButton(enabled = !state.busy, onClick = { model.refreshList() }) { Text("重新读取") }
    }
    if (state.pending && allowWrites) TextButton(enabled = !state.busy, onClick = { model.retry() }) { Text("重试上次操作") }
    if (state.message.isNotBlank()) Caption(state.message)
    if (items.isEmpty() && !state.busy && state.error.isBlank())
        NianNianEmptyState("还没有可查看的记忆", "经本人授权并核对的家庭往事会显示在这里。", orb = true)
    items.sortedBy { it.status != "PENDING" }.forEach { item ->
        val pending = item.status == "PENDING"
        NianNianCard(color = if (pending) WarningBackground else PaperCard, onClick = {
            if (!state.busy && !state.pending) { detail = item.id; model.detail(item.id) }
        }) {
            Caption(if (pending) "待核对候选" else "已确认的家庭记忆")
            Text(item.title, style = MaterialTheme.typography.titleLarge)
            Text(item.content, maxLines = 3)
            if (pending && allowWrites) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = editable, onClick = { model.transition(item.id, "confirm") }) { Text("已核对，确认") }
                TextButton(enabled = editable, onClick = { model.transition(item.id, "reject") }) { Text("拒绝") }
            }
        }
    }
    if (creating || editing != null) {
        val item = editing
        val close = { creating = false; editing = null }
        NianNianBottomSheet(if (item == null) "录入家庭记忆" else "编辑家庭记忆", close) {
            var title by remember { mutableStateOf(item?.title.orEmpty()) }
            var content by remember { mutableStateOf(item?.content.orEmpty()) }
            Field(title, { title = it.take(240) }, "标题")
            Field(content, { content = it.take(4000) }, "记忆内容", single = false)
            Caption("保存后需经人工核对，之后才能作为家庭事实使用。")
            NianNianSageButton("保存为待核对记忆", enabled = editable && title.isNotBlank() && content.isNotBlank()) {
                if (item == null) model.create(subject, title.trim(), content.trim())
                else model.edit(item.id, item.version, title.trim(), content.trim())
                close()
            }
        }
    }
    if (selected != null && !creating && editing == null) NianNianBottomSheet(selected.title, {
        detail = null; photoOpen = false; model.dismissDetail()
    }) {
        Text(selected.content)
        if (state.message.isNotBlank()) Caption(state.message)
        selected.attachments.forEachIndexed { index, id ->
            OutlinedButton(enabled = !state.busy, onClick = { photoOpen = true; model.photo(id) },
                modifier = Modifier.fillMaxWidth()) { Text("预览私有照片 ${index + 1}") }
        }
        if (allowWrites) {
            NianNianSageButton("上传照片", enabled = editable) { target = selected.id; choosePhoto.launch("image/*") }
            TextButton(enabled = editable, onClick = { model.feedback(selected.id) }) { Text("报告内容有误") }
            TextButton(enabled = editable, onClick = { editing = selected }) { Text("编辑这条记忆") }
            if (selected.status == "CONFIRMED") {
                TextButton(enabled = editable, onClick = { confirmation = "revoke" }) { Text("撤回这条记忆") }
            }
            TextButton(enabled = editable, onClick = { confirmation = "delete" }) { Text("删除记忆", color = Danger) }
        }
    }
    if (selected != null && confirmation.isNotBlank()) {
        val delete = confirmation == "delete"
        Confirm(if (delete) "删除这条记忆？" else "撤回这条记忆？",
            if (delete) "记忆和关联照片将停止显示，文件由服务端后台清理。" else "撤回后，小念将停止引用这条记忆。",
            { confirmation = "" }, enabled = editable) {
            if (delete) model.delete(selected.id) else model.transition(selected.id, "revoke")
            detail = null
        }
    }
    val photo = state.photo?.takeIf { photoOpen && selected != null }
    if (photo != null) {
        val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, photo) {
            value = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(photo, 0, photo.size)?.asImageBitmap() }
        }
        Dialog(onDismissRequest = { photoOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false,
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn)) {
            Surface(Modifier.fillMaxSize(), color = Ink) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    TextButton(onClick = { photoOpen = false }) { Text("关闭照片", color = PaperCard) }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        bitmap?.let { Image(it, "家庭记忆私有照片", Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }
}
