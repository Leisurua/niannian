package org.example.niannian.elder

import android.os.Bundle
import org.example.niannian.data.*
import org.example.niannian.feature.reminder.*
import org.example.niannian.feature.message.MessageModel
import org.example.niannian.feature.memory.MemoryModel
import org.example.niannian.feature.notification.NotificationModel
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import java.util.UUID
import org.example.niannian.core.telemetry.AppExecutionBoundary
import org.example.niannian.core.telemetry.TelemetryLogger
import org.example.niannian.feature.family.CompanionModel
import org.example.niannian.feature.family.CompanionScreen
import org.example.niannian.feature.conversation.ConversationToolsModel
import org.example.niannian.feature.conversation.ConversationGateway
import org.example.niannian.feature.conversation.ConversationModel
import org.example.niannian.feature.conversation.ConversationPanel
import org.example.niannian.feature.conversation.ConversationTransport
import org.example.niannian.feature.conversation.LocalConversationVoiceFactory
import org.example.niannian.feature.conversation.AvatarModel
import org.example.niannian.feature.conversation.AvatarStorage
import org.example.niannian.feature.conversation.AvatarGenerationModel

class MainActivity : ComponentActivity() {
    private val tabletMode by lazy { TabletMode(this) }
    private val helpButton by lazy { BleHelpButton(applicationContext) }

    override fun onResume() {
        super.onResume()
        tabletMode.resume()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppExecutionBoundary().run {
            super.onCreate(savedInstanceState)
            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!tabletMode.locked) {
                        isEnabled = false
                        try { onBackPressedDispatcher.onBackPressed() } finally { isEnabled = true }
                    }
                }
            })
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            )
            if (!BuildConfig.DEBUG) {
                window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
            }
            TelemetryLogger().info("APP_STARTED", mapOf("provider" to BuildConfig.PROVIDER_MODE))
            val preferences = getSharedPreferences("device-config", MODE_PRIVATE)
            val deviceId = preferences.getString("device-id", null) ?: UUID.randomUUID().toString().also {
                preferences.edit().putString("device-id", it).apply()
            }
            val reminderStore = ReminderStorage.get(applicationContext)
            val avatarStore = AvatarStorage.get(applicationContext)
            val repository = FamilyRepository(SecureSession(applicationContext) {
                reminderStore.revokeEncryptionKey(); ReminderScheduler.cancel(applicationContext); avatarStore.invalidate()
                helpButton.forgetOnSessionInvalidated()
            }, BuildConfig.DEBUG, onCacheInvalidated = {
                reminderStore.revokeEncryptionKey(); ReminderScheduler.cancel(applicationContext); avatarStore.invalidate()
                helpButton.forgetOnSessionInvalidated()
            })
            val transport = ConversationTransport()
            val toolsGateway = repository.toolsGateway()
            val conversationGateway = object : ConversationGateway {
                override suspend fun create(family: String) = repository.call("/v1/conversations", "POST",
                    JSONObject().put("family_id", family).put("input_mode", "TEXT")).getString("id")
                override suspend fun status(id: String) = repository.call("/v1/conversations/$id").getString("status")
                override suspend fun end(id: String) { repository.call("/v1/conversations/$id/end", "POST", JSONObject().put("reason", "USER")) }
                override suspend fun connect(id: String, message: (String) -> Unit, closed: (Int) -> Unit) =
                    repository.withConversationConnection(id) { url, token -> transport.connect(url, token, message, closed) }
            }
            val messageGateway = repository.messageGateway(deviceId, true)
            val memoryGateway = repository.memoryGateway()
            val reminderGateway = repository.reminderGateway()
            lateinit var appearance: AvatarModel
            val factory = object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T = modelClass.cast(
                    when (modelClass) {
                        ReminderModel::class.java -> ReminderModel(reminderGateway, reminderStore, true, onCacheChanged = { ReminderScheduler.arm(applicationContext) })
                        MemoryModel::class.java -> MemoryModel(memoryGateway)
                        MessageModel::class.java -> MessageModel(messageGateway, true)
                        ConversationModel::class.java -> ConversationModel(conversationGateway)
                        ConversationToolsModel::class.java -> ConversationToolsModel(toolsGateway)
                        NotificationModel::class.java -> NotificationModel(repository.notificationGateway())
                        AvatarModel::class.java -> AvatarModel(repository.portraitGateway(), avatarStore)
                        AvatarGenerationModel::class.java -> AvatarGenerationModel(repository.avatarGenerationGateway(),
                            { job, bytes -> appearance.activateGenerated(job, bytes) },
                            { checksum -> if (appearance.state.value.packChecksum == checksum) appearance.remove() })
                        else -> CompanionModel(repository, true, deviceId)
                    }
                )!!
            }
            val model = ViewModelProvider(this, factory)[CompanionModel::class.java]
            val reminderModel = ViewModelProvider(this, factory)[ReminderModel::class.java]
            val memoryModel = ViewModelProvider(this, factory)[MemoryModel::class.java]
            val messageModel = ViewModelProvider(this, factory)[MessageModel::class.java]
            val conversationModel = ViewModelProvider(this, factory)[ConversationModel::class.java]
            val toolsModel = ViewModelProvider(this, factory)[ConversationToolsModel::class.java]
            val notificationModel = ViewModelProvider(this, factory)[NotificationModel::class.java]
            val avatarModel = ViewModelProvider(this, factory)[AvatarModel::class.java]
            appearance = avatarModel
            val avatarGeneration = ViewModelProvider(this, factory)[AvatarGenerationModel::class.java]
            setContent {
                val state by model.state.collectAsState()
                val target = state.selected?.takeIf { state.loggedIn && state.userId.isNotBlank() && it.status == "ACTIVE" && it.role == "ELDER" }
                    ?.let { HelpButtonTarget(state.userId, it.id) }
                CompositionLocalProvider(LocalConversationVoiceFactory provides ::elderConversationVoice) {
                    CompanionScreen(model, reminderModel, memoryModel, toolsModel,
                        messages = messageModel,
                        notifications = notificationModel,
                        avatar = avatarModel,
                        avatarGeneration = avatarGeneration,
                        conversation = conversationModel,
                        elderDeviceSettings = { state ->
                            tabletMode.Settings()
                            val family = state.selected?.takeIf { it.status == "ACTIVE" }?.id
                            var handsFree by remember(family, state.userId) { mutableStateOf(false) }
                            val available = family != null && state.loggedIn && !state.offline && state.error.isBlank()
                            StandbySettings(reminderStore, repository::savedUserId, family ?: if (state.offline) null else "",
                                if (available) ({ handsFree = true }) else null)
                            if (handsFree && available && family != null) {
                                Dialog(onDismissRequest = { handsFree = false },
                                    properties = DialogProperties(usePlatformDefaultWidth = false)) {
                                    ConversationPanel(conversationModel, family,
                                        state.userId, unavailable = false, handsFree = true,
                                        onClose = { handsFree = false })
                                }
                            }
                            BleHelpSettings(helpButton, target != null)
                        },
                        onNotifications = { ReminderScheduler.arm(applicationContext) },
                        offlineContent = { CachedReminderEntry(reminderModel, reminderStore, repository.savedUserId()) { ReminderScheduler.arm(applicationContext) } })
                }
                BleHelpHost(helpButton, target, repository)
            }
        }
    }
}
