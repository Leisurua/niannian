package org.example.niannian.feature.conversation

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
fun rememberConversationVoiceInput(model: ConversationModel, familyId: String, userId: String): () -> Unit {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val currentIdentity = model.state.collectAsState().value
    val voice = remember(context) { AndroidConversationVoice(context) }
    var permissionSession by remember(familyId, userId) { mutableStateOf<String?>(null) }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requestedSession = permissionSession
        permissionSession = null
        if (requestedSession != null && model.state.value.id == requestedSession && model.state.value.family == familyId
            && model.state.value.user == userId && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (granted) model.voiceEntry() else model.voicePermissionDenied()
        }
    }
    LaunchedEffect(model, familyId, userId, currentIdentity.family, currentIdentity.user) {
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.bind(familyId, userId)
    }
    DisposableEffect(model, voice) {
        model.attachVoice(voice)
        onDispose { model.detachVoice(voice) }
    }
    DisposableEffect(owner, model, familyId, userId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { permissionSession = null; model.clear() }
            if (event == Lifecycle.Event.ON_START) model.bind(familyId, userId)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); permissionSession = null; model.clear() }
    }
    return {
        val current = model.state.value
        if (current.connected && current.voiceAllowed) {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                model.voiceEntry()
            } else {
                model.interrupt()
                permissionSession = current.id
                microphone.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}
