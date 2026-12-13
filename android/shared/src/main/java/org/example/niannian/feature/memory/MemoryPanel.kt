package org.example.niannian.feature.memory

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.example.niannian.feature.family.NianNianIcons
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
            confirmation = ""
            deletePhoto = null
        }
        if (offline) NianNianEmptyState("暂时看不到家庭记忆", "连上网络后，就能看家里的往事和私密照片。", orb = true)
        else NianNianEmptyState("家庭记忆暂不可用", "请确认已连上网络、已加入家庭，并得到查看许可。", orb = true)
        return
    }
    val items = state.items.filter { it.subject == subject && (it.status == "CONFIRMED" || it.status == "PENDING") }
    val visibleAttachmentIds = remember(items, selected) {
        buildList {
            items.forEach { addAll(it.attachments) }
            selected?.let { addAll(it.attachments) }
        }.distinct()
    }
    LaunchedEffect(current, family, user, visibleAttachmentIds) {
        if (current) visibleAttachmentIds.forEach { model.ensurePhotoPreview(it) }
    }
    if (showCreateButton && allowWrites && subject.isNotBlank()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SoftButton("记一件事", enabled = editable, icon = NianNianIcons.Plus) { creating = true }
        }
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.error.isNotBlank()) {
        Text(state.error, color = Danger)
        TextButton(enabled = !state.busy, onClick = { model.refreshList() }) { Text("再试一次") }
    }
    if (state.pending && allowWrites) TextButton(enabled = !state.busy, onClick = { model.retry() }) { Text("重试上次操作") }
    if (state.message.isNotBlank()) Caption(state.message)
    if (items.isEmpty() && !state.busy && state.error.isBlank())
        NianNianEmptyState("还没有可查看的记忆", "同意分享并核对过的家庭往事会出现在这里。", orb = true)
    items.sortedBy { it.status == "PENDING" }.forEach { item ->
        val pending = item.status == "PENDING"
        NianNianCard(onClick = {
            if (!state.busy && !state.pending) { model.detail(item.id) }
        }) {
            if (item.attachments.isNotEmpty()) {
                if (item.attachments.size == 1) {
                    val photoId = item.attachments.single()
                    MemoryPhotoTile(
                        bytes = state.photoPreviews[photoId],
                        loading = photoId in state.loadingPhotoIds,
                        failed = photoId in state.failedPhotoIds,
                        label = "1 张私有照片",
                        height = 200.dp,
                        onRetry = { model.ensurePhotoPreview(photoId, force = true) }
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item.attachments.forEachIndexed { index, photoId ->
                            MemoryPhotoTile(
                                bytes = state.photoPreviews[photoId],
                                loading = photoId in state.loadingPhotoIds,
                                failed = photoId in state.failedPhotoIds,
                                label = "${index + 1} / ${item.attachments.size} 张私有照片",
                                height = 184.dp,
                                modifier = Modifier.width(248.dp),
                                onRetry = { model.ensurePhotoPreview(photoId, force = true) }
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                if (pending) StatusTag("等您核对", Persimmon50, Persimmon700, icon = NianNianIcons.HeartOutline)
                else StatusTag("家人已确认", icon = NianNianIcons.Check)
                Icon(NianNianIcons.ChevronRight, "查看详情", Modifier.size(20.dp), tint = InkMute)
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
        deletePhoto = null; model.dismissDetail()
    }) {
        if (selected.status == "CONFIRMED") StatusTag("家人已确认", icon = NianNianIcons.Check)
        else StatusTag("等您核对", Persimmon50, Persimmon700, icon = NianNianIcons.HeartOutline)
        Text(selected.content)
        if (state.message.isNotBlank()) Caption(state.message)
        selected.attachments.forEachIndexed { index, id ->
            MemoryPhotoTile(
                bytes = state.photoPreviews[id],
                loading = id in state.loadingPhotoIds,
                failed = id in state.failedPhotoIds,
                label = "私有照片 ${index + 1}",
                height = 220.dp,
                contentScale = ContentScale.Fit,
                onRetry = { model.ensurePhotoPreview(id, force = true) }
            )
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
            if (delete) "这件往事和照片会从念念里隐藏，照片文件会随后清理。" else "撤回后，小念将停止引用这条记忆。",
            { confirmation = "" }, enabled = editable) {
            if (delete) model.delete(selected.id) else model.transition(selected.id, "revoke")
            model.dismissDetail()
        }
    }
    deletePhoto?.takeIf { selected != null && it in selected.attachments }?.let { id ->
        Confirm("删除这张照片？", "照片将停止显示，关联记忆会保留。", { deletePhoto = null },
            label = "确认删除", enabled = editable) { model.deletePhoto(requireNotNull(selected).id, id) }
    }
}

@Composable
internal fun MemoryEditor(model: MemoryModel, family: String, user: String, subject: String, enabled: Boolean,
    item: MemoryItem? = null, close: () -> Unit) {
    val state by model.state.collectAsState()
    val current = family.isNotBlank() && state.familyId == family && state.userId == user && subject.isNotBlank()
    NianNianBottomSheet(if (item == null) "记一件事" else "编辑家庭记忆", close) {
        var title by remember(item?.id) { mutableStateOf(item?.title.orEmpty()) }
        var content by remember(item?.id) { mutableStateOf(item?.content.orEmpty()) }
        Field(title, { title = it.take(240) }, "标题")
        Field(content, { content = it.take(4000) }, "记忆内容", single = false)
        Caption("先保存，等家人核对后，小念才会在聊天时提起这件事。")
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

private fun decodePreviewBitmap(bytes: ByteArray, maxDimension: Int = 1080): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sampleSize = 1
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        while (bounds.outWidth / (sampleSize * 2) >= maxDimension ||
            bounds.outHeight / (sampleSize * 2) >= maxDimension) {
            sampleSize *= 2
        }
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

@Composable
internal fun MemoryPhotoTile(
    bytes: ByteArray?,
    loading: Boolean,
    failed: Boolean,
    label: String,
    height: Dp = 200.dp,
    contentScale: ContentScale = ContentScale.Crop,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onRetry: (() -> Unit)? = null,
    showLabel: Boolean = true,
) {
    var bitmap by remember(bytes) { mutableStateOf<ImageBitmap?>(null) }
    var decodeFailed by remember(bytes) { mutableStateOf(false) }
    LaunchedEffect(bytes) {
        if (bytes == null) {
            bitmap = null
            decodeFailed = false
        } else {
            val decoded = withContext(Dispatchers.Default) { decodePreviewBitmap(bytes) }
            bitmap = decoded
            decodeFailed = decoded == null
        }
    }
    val canRetry = (failed || decodeFailed) && !loading && onRetry != null
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .then(
                when {
                    bitmap == null -> Modifier.background(Brush.linearGradient(listOf(Color(0xFFEED3B8), Color(0xFFD59B76))))
                    contentScale == ContentScale.Fit -> Modifier.background(Ink.copy(alpha = 0.08f))
                    else -> Modifier
                }
            )
            .then(if (canRetry) Modifier.clickable(onClick = onRetry!!) else Modifier)
    ) {
        bitmap?.let { image ->
            Image(
                bitmap = image,
                contentDescription = "家庭记忆私有照片",
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale
            )
        } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                loading -> CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    color = Ink.copy(alpha = 0.7f),
                    strokeWidth = 2.5.dp
                )
                failed || decodeFailed -> StatusTag(if (canRetry) "照片暂不可预览 · 点击重试" else "照片暂不可预览",
                    Ink.copy(alpha = .75f), PaperCard)
            }
        }
        if (showLabel) Box(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            StatusTag(label, Ink.copy(alpha = .75f), PaperCard)
        }
    }
}
