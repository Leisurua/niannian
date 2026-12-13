package org.example.niannian.feature.conversation

import org.example.niannian.ui.*

import android.content.ActivityNotFoundException
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val LocalAvatarModel = staticCompositionLocalOf<AvatarModel?> { null }
private val LocalAvatarImport = staticCompositionLocalOf<(() -> Unit)?> { null }
private val LocalAvatarPhotoActions = staticCompositionLocalOf<AvatarPhotoActions?> { null }
private val LocalAvatarGeneration = staticCompositionLocalOf<AvatarGenerationModel?> { null }

@Composable
fun AvatarHost(model: AvatarModel?, family: String, user: String, usable: Boolean, busy: Boolean,
    consentKey: String, generationModel: AvatarGenerationModel? = null, content: @Composable () -> Unit) {
    if (model == null) { content(); return }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var checkedKey by remember(family, user) { mutableStateOf<String?>(null) }
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val photoActions = if (usable && generationModel != null) key(family, user, generationModel) {
        rememberAvatarPhotoActions(generationModel, family, user, foreground)
    } else null
    var foregroundPackBinding by remember(family, user) { mutableStateOf<Pair<String, Int>?>(null) }
    var pendingForegroundPackUri by remember(family, user) { mutableStateOf<Uri?>(null) }
    val packPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingForegroundPackUri = uri
        if (uri == null) foregroundPackBinding = null
    }
    LaunchedEffect(pendingForegroundPackUri, state.family, state.user, state.grantId, state.allowed, foreground) {
        val uri = pendingForegroundPackUri
        val binding = foregroundPackBinding
        if (uri != null && foreground && state.allowed) {
            pendingForegroundPackUri = null; foregroundPackBinding = null
            if (binding != ("${state.family}:${state.user}:${state.grantId}" to model.storageRevision.value)) return@LaunchedEffect
            model.importPack {
                context.contentResolver.openInputStream(uri)?.use { AvatarPack.readLimited(it) }
                    ?: throw IllegalArgumentException("Cannot read avatar pack")
            }
        }
    }
    DisposableEffect(lifecycle, model, family, user) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { foreground = false; model.hide(); generationModel?.hide() }
            if (event == Lifecycle.Event.ON_START) { foreground = true; checkedKey = null }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); model.hide(); generationModel?.hide() }
    }
    LaunchedEffect(foreground, usable, busy, family, user, consentKey) {
        if (!foreground || !usable) { model.hide(); generationModel?.hide() }
        else if (!busy) {
            if (checkedKey != consentKey) { checkedKey = consentKey; model.recheck(family, user) }
            else model.bind(family, user)
            generationModel?.bind(family, user)
        }
    }
    CompositionLocalProvider(LocalAvatarModel provides model, LocalAvatarImport provides {
        val snapshot = model.state.value
        if (snapshot.allowed && !snapshot.busy) {
            foregroundPackBinding = "${snapshot.family}:${snapshot.user}:${snapshot.grantId}" to model.storageRevision.value
            try {
                // Some file providers label ZIPs as generic files. AvatarPack validates the contents.
                packPicker.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                foregroundPackBinding = null
                model.packPickerUnavailable()
            }
        }
    }, LocalAvatarGeneration provides generationModel, LocalAvatarPhotoActions provides photoActions, content = content)
}

@Composable
fun CompanionAvatar(size: Dp = 148.dp, phase: CompanionPhase = CompanionPhase.IDLE, modifier: Modifier = Modifier,
    previewPack: AvatarPack? = null) {
    val model = LocalAvatarModel.current
    val state = model?.state?.collectAsState()?.value
    val revision = model?.storageRevision?.collectAsState()?.value
    val pack = previewPack ?: state?.pack?.takeIf { state.allowed && revision == state.storageRevision }
    var decoded by remember(pack) { mutableStateOf<Map<CompanionPhase, ImageBitmap>?>(null) }
    LaunchedEffect(pack) {
        decoded = if (pack == null) null else withContext(Dispatchers.IO) {
            runCatching { pack.clips.mapValues { (_, clip) ->
                val bitmap = checkNotNull(BitmapFactory.decodeByteArray(clip.png, 0, clip.png.size))
                check(bitmap.width == clip.width && bitmap.height == clip.height)
                bitmap.asImageBitmap()
            } }.getOrNull()
        }
    }
    val image = decoded?.get(phase)
    if (pack == null || image == null) {
        PersimmonCompanionOrb(size, phase, modifier)
        return
    }
    val clip = pack.clips.getValue(phase)
    var frame by remember(pack, phase) { mutableIntStateOf(0) }
    LaunchedEffect(pack, phase) {
        val started = System.nanoTime()
        while (true) { delay(1000L / clip.fps); frame = clip.frameAt((System.nanoTime() - started) / 1_000_000) }
    }
    Canvas(modifier.size(size)) {
        drawImage(image, srcOffset = IntOffset((frame % 4) * 256, (frame / 4) * 256), srcSize = IntSize(256, 256),
            dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()))
    }
}

@Composable
internal fun AvatarStudio(canChange: Boolean, authorized: Boolean, onRevoke: () -> Unit) {
    val palette = LocalSlatePalette.current
    val appearance = LocalAvatarModel.current?.state?.collectAsState()?.value
    var phase by remember { mutableStateOf(CompanionPhase.IDLE) }
    var revoke by remember(authorized) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).slateHeader(palette).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("看看小念的表情", color = Color.White.copy(alpha = .72f))
            CompanionAvatar(148.dp, phase)
            PhaseChoices(phase, dark = true) { phase = it }
        }
        NianNianCard(color = palette.subSurface, cornerRadius = 22.dp, spacing = 0.dp, padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            SettingsRow("经典柿子小念", if (appearance?.pack == null) "当前使用" else "随时可以换回来",
                icon = org.example.niannian.feature.family.NianNianIcons.HeartOutline)
            if (appearance?.pack != null) {
                SettingsDivider()
                SettingsRow("照片定制或本机形象", "当前使用")
            }
        }
        NianNianCard(color = palette.subSurface, cornerRadius = 22.dp, spacing = 12.dp, padding = PaddingValues(18.dp)) {
            AvatarControls()
        }
        if (authorized) {
            TextButton(onClick = { revoke = true }, enabled = canChange, modifier = Modifier.fillMaxWidth()) {
                Text("撤回照片肖像授权", color = Danger)
            }
        }
    }
    if (revoke) Confirm("撤回照片肖像授权？", "小念会换回经典柿子形象，已上传的照片和制作的形象会进入清理。",
        close = { revoke = false }, label = "撤回授权", enabled = canChange) { onRevoke() }
}

@Composable
private fun PhaseChoices(phase: CompanionPhase, dark: Boolean = false, select: (CompanionPhase) -> Unit) {
    val palette = LocalSlatePalette.current
    val labels = listOf("微笑待机", "专注倾听", "思考中", "轻声播报")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CompanionPhase.entries.chunked(2).forEach { options ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { option ->
                    SoftButton(labels[option.ordinal], Modifier.weight(1f).semantics { selected = phase == option },
                        color = if (phase == option) (if (dark) Color.White else palette.buttonBg)
                            else if (dark) Color.White.copy(alpha = .12f) else palette.subSurface,
                        ink = if (phase == option && !dark) palette.buttonText else if (dark && phase != option) Color.White
                            else palette.ink) { select(option) }
                }
            }
        }
    }
}

@Composable
fun AvatarControls() {
    val model = LocalAvatarModel.current ?: return
    val state by model.state.collectAsState()
    val importAvatar = LocalAvatarImport.current
    Text("自定义陪伴形象", fontSize = 20.sp)
    if (state.message.isNotBlank()) Text(state.message, fontSize = 18.sp)
    Button(onClick = { importAvatar?.invoke() }, enabled = importAvatar != null && state.allowed && !state.busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(if (state.busy) "正在导入…" else "选择形象文件", fontSize = 20.sp)
    }
    if (state.pack != null) TextButton(onClick = { model.remove() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text("删除这台设备上的形象，换回小柿子", fontSize = 18.sp)
    }

    PhotoAvatarControls()
}

@Composable
private fun PhotoAvatarControls() {
    val model = LocalAvatarGeneration.current ?: return
    val state by model.state.collectAsState()
    val appearance = LocalAvatarModel.current?.state?.collectAsState()?.value
    val photoActions = LocalAvatarPhotoActions.current
    var showPhotoSources by remember(state.family, state.user) { mutableStateOf(false) }
    var phase by remember(state.job?.id) { mutableStateOf(CompanionPhase.IDLE) }
    val running = state.job?.status in listOf("UPLOADING", "QUEUED", "STYLIZING", "PREPARING", "RENDERING")
    val canSelectPhoto = photoActions != null && state.available && !state.busy && !running
    if (state.available) {
        OutlinedButton(onClick = { showPhotoSources = true }, enabled = canSelectPhoto,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("用照片制作形象", fontSize = 20.sp) }
    } else if (state.message.isBlank()) Caption("现在还不能用照片制作形象，可以先用经典柿子小念。")
    if (showPhotoSources && canSelectPhoto) {
        AlertDialog(
            onDismissRequest = { showPhotoSources = false },
            containerColor = PaperCard,
            shape = RoundedCornerShape(28.dp),
            title = { Text("选择照片来源") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NianNianPrimaryButton("拍摄") { showPhotoSources = false; photoActions.takePhoto() }
                    SoftButton("从相册里选取", Modifier.fillMaxWidth()) { showPhotoSources = false; photoActions.pickPhoto() }
                }
            },
            confirmButton = { SoftButton("取消") { showPhotoSources = false } }
        )
    }
    photoActions?.error?.let { Text(it, fontSize = 18.sp) }
    if (state.message.isNotBlank()) Text(state.message, fontSize = 18.sp)
    state.job?.let { job ->
        Text(job.label, fontSize = 20.sp)
        if (running) {
            val step = listOf("UPLOADING", "QUEUED", "STYLIZING", "PREPARING", "RENDERING").indexOf(job.status)
            val progress by androidx.compose.animation.core.animateFloatAsState((step + 1) / 6f,
                SlateSprings.Card, label = "制作进度")
            androidx.compose.material3.LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),
                color = LocalSlatePalette.current.positive, trackColor = LocalSlatePalette.current.subSurface)
        }
        if (job.error.isNotBlank()) Text("可以取消这次制作，再选一张照片试试。")
        state.preview?.takeIf { appearance?.allowed == true && appearance.grantId == job.grantId }?.let { preview ->
            CompanionAvatar(size = 240.dp, phase = phase, previewPack = preview)
            PhaseChoices(phase) { phase = it }
            Text("看看这个形象是否合意。启用后，形象会跟随小念的声音开口说话。")
            Button(onClick = model::confirm, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("确认并启用这个形象", fontSize = 20.sp) }
        }
        if (job.status == "ACTIVE") {
            var remove by remember(job.id) { mutableStateOf(false) }
            TextButton(onClick = { remove = true }, enabled = !state.busy) { Text("删除照片形象") }
            if (remove) Confirm("删除照片形象？", "小念会换回经典柿子，上传的照片和制作的形象会进入清理。",
                close = { remove = false }, label = "确认删除", enabled = !state.busy, action = model::cancel)
        } else OutlinedButton(onClick = model::cancel, enabled = !state.busy) {
            Text("取消制作并删除照片和形象")
        }
    }
    state.photo?.let { bytes ->
        val image = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        AlertDialog(onDismissRequest = model::dismissPhoto,
            containerColor = PaperCard, shape = RoundedCornerShape(28.dp),
            title = { Text("照片肖像授权") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                image?.let { Image(it, contentDescription = "待制作的人物照片", modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp)) }
                val service = state.providerLabel.substringBefore(" · ").takeIf { it in setOf("千问", "豆包") }
                Text(if (service == null) "照片会上传到念念的私有空间，再交给图像服务制作。"
                    else "照片会上传到念念的私有空间，再交给" + service + "制作。")
                Text("做好后由您先看，确认后才会启用。小念仍然是 AI，您可以随时撤回授权。")
                Text("请使用本人或已获本人同意的照片。上传不会自动启用形象。")
            } },
            confirmButton = { NianNianPrimaryButton("同意并开始制作", Modifier,
                enabled = state.available && !state.busy && !running, onClick = model::create) },
            dismissButton = { SoftButton("取消", onClick = model::dismissPhoto) })
    }
}
