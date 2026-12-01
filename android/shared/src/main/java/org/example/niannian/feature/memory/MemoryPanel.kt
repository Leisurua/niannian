package org.example.niannian.feature.memory

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
    offline: Boolean, allowWrites: Boolean = true, showCreateButton: Boolean = true) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    var target by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Pair<String, Uri>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MemoryItem?>(null) }
    var confirmation by remember { mutableStateOf("") }
    var photoOpen by remember { mutableStateOf<String?>(null) }
    var deletePhoto by remember { mutableStateOf<String?>(null) }
    val current = available && state.familyId == family && state.userId == user
    val editable = current && allowWrites && !state.busy && !state.pending
    DisposableEffect(model, family, user, subject) {
        onDispose { model.dismissDetail() }
    }
    val selected = state.selected?.takeIf { it.subject == subject && current }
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
        picked = null
    }

    if (!current) {
        LaunchedEffect(Unit) {
            if (!available) creating = false
            editing = null
            photoOpen = null
            confirmation = ""
            deletePhoto = null
        }
        if (offline) NianNianEmptyState("离线时不展示家庭记忆", "重新联网后可查看您的家庭记忆与私有照片。", orb = true)
        else NianNianEmptyState("家庭记忆暂不可用", "请确认连接、家庭成员身份及长辈的分项授权。", orb = true)
        return
    }
    val items = state.items.filter { it.subject == subject && (it.status == "CONFIRMED" || it.status == "PENDING") }
    if (showCreateButton && allowWrites && subject.isNotBlank()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SoftButton("＋ 录入", enabled = editable) { creating = true }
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
    items.sortedBy { it.status == "PENDING" }.forEach { item ->
        val pending = item.status == "PENDING"
        NianNianCard(onClick = {
            if (!state.busy && !state.pending) { model.detail(item.id) }
        }) {
            if (item.attachments.isNotEmpty()) MemoryPhotoTile("${item.attachments.size} 张私有照片")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                if (pending) StatusTag("✦ 待核对", Persimmon50, Persimmon700)
                else StatusTag("✓ 家人已确认")
                Caption("详情 ›")
            }
            Text(item.title, style = MaterialTheme.typography.titleLarge)
            Text(item.content, maxLines = 3)
            if (pending && allowWrites) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NianNianSageButton("已核对，确认", Modifier.weight(1f), editable) { model.transition(item.id, "confirm") }
                SoftButton("拒绝", enabled = editable, ink = Danger) { model.transition(item.id, "reject") }
            }
        }
    }
    if (creating || editing != null) {
        MemoryEditor(model, family, user, subject, allowWrites, editing) {
            creating = false
            editing = null
        }
    }
    if (selected != null && !creating && editing == null) NianNianBottomSheet(selected.title, {
        photoOpen = null; deletePhoto = null; model.dismissDetail()
    }) {
        if (selected.status == "CONFIRMED") StatusTag("✓ 已确认事实") else StatusTag("✦ 待核对", Persimmon50, Persimmon700)
        Text(selected.content)
        if (state.message.isNotBlank()) Caption(state.message)
        selected.attachments.forEachIndexed { index, id ->
            MemoryPhotoTile("私有照片 ${index + 1} · 全屏预览",
                if (!state.busy) ({ photoOpen = id; model.photo(id) }) else null)
            if (allowWrites) TextButton(enabled = editable, onClick = { deletePhoto = id }) {
                Text("删除照片 ${index + 1}", color = Danger)
            }
        }
        if (allowWrites) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("上传照片", Modifier.weight(1f), editable) { target = selected.id; choosePhoto.launch("image/*") }
                SoftButton("内容有误", Modifier.weight(1f), editable) { model.feedback(selected.id) }
            }
            NianNianCard(padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), spacing = 0.dp) {
                SettingsRow("编辑记忆", "修改后需重新核对", editable, onClick = { editing = selected })
                if (selected.status == "CONFIRMED") {
                    SettingsDivider()
                    SettingsRow("撤回记忆", "停止在交流中引用", editable, onClick = { confirmation = "revoke" })
                }
                SettingsDivider()
                SettingsRow("删除记忆", "停止展示这条记忆和关联照片", editable, onClick = { confirmation = "delete" })
            }
        }
    }
    if (selected != null && confirmation.isNotBlank()) {
        val delete = confirmation == "delete"
        Confirm(if (delete) "删除这条记忆？" else "撤回这条记忆？",
            if (delete) "记忆和关联照片将停止显示，文件由服务端后台清理。" else "撤回后，小念将停止引用这条记忆。",
            { confirmation = "" }, enabled = editable) {
            if (delete) model.delete(selected.id) else model.transition(selected.id, "revoke")
            model.dismissDetail()
        }
    }
    deletePhoto?.takeIf { selected != null && it in selected.attachments }?.let { id ->
        Confirm("删除这张照片？", "照片将停止显示，关联记忆会保留。", { deletePhoto = null },
            label = "确认删除", enabled = editable) { model.deletePhoto(requireNotNull(selected).id, id) }
    }
    if (photoOpen != null && selected != null && photoOpen in selected.attachments) {
        val photo = state.photo
        var bitmap by remember(photo) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(photo) {
            if (photo != null) {
                bitmap = withContext(Dispatchers.Default) {
                    BitmapFactory.decodeByteArray(photo, 0, photo.size)?.asImageBitmap()
                }
            }
        }
        Dialog(onDismissRequest = { photoOpen = null }, properties = DialogProperties(usePlatformDefaultWidth = false,
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn)) {
            Surface(Modifier.fillMaxSize(), color = Ink) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (bitmap != null) Image(requireNotNull(bitmap), "家庭记忆私有照片", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        else if (state.busy) CircularProgressIndicator(color = Persimmon100)
                        else Text("照片暂不可预览", color = PaperCard)
                    }
                    SoftButton("返回详情") { photoOpen = null }
                }
            }
        }
    }
}

@Composable
internal fun MemoryEditor(model: MemoryModel, family: String, user: String, subject: String, enabled: Boolean,
    item: MemoryItem? = null, close: () -> Unit) {
    val state by model.state.collectAsState()
    val current = family.isNotBlank() && state.familyId == family && state.userId == user && subject.isNotBlank()
    NianNianBottomSheet(if (item == null) "录入家庭记忆" else "编辑家庭记忆", close) {
        var title by remember(item?.id) { mutableStateOf(item?.title.orEmpty()) }
        var content by remember(item?.id) { mutableStateOf(item?.content.orEmpty()) }
        Field(title, { title = it.take(240) }, "标题")
        Field(content, { content = it.take(4000) }, "记忆内容", single = false)
        Caption("保存后需经人工核对，之后才能作为家庭事实使用。")
        if (current && state.error.isNotBlank()) Text(state.error, color = Danger)
        val save = {
            if (item == null) model.create(subject, title.trim(), content.trim())
            else model.edit(item.id, item.version, title.trim(), content.trim())
            close()
        }
        val ready = enabled && current && !state.busy && !state.pending && title.isNotBlank() && content.isNotBlank()
        if (MaterialTheme.colorScheme.primary == Sage700) NianNianSageButton("保存记忆", enabled = ready, onClick = save)
        else NianNianPrimaryButton("保存记忆", enabled = ready, onClick = save)
    }
}

@Composable
private fun MemoryPhotoTile(label: String, onClick: (() -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.linearGradient(listOf(Color(0xFFEED3B8), Color(0xFFD59B76))))
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(10.dp), contentAlignment = Alignment.BottomStart) {
        StatusTag(label, Ink.copy(alpha = .75f), PaperCard)
    }
}
