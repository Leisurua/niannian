package org.example.niannian.feature.voice

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.example.niannian.data.FamilyRepository
import org.example.niannian.data.ApiFailure
import org.json.JSONObject

data class FamilyVoice(val id: String, val owner: String, val creator: String, val name: String, val status: String,
    val sampleAvailable: Boolean, val previewAvailable: Boolean, val errorCode: String)
data class VoiceProfilesState(val family: String = "", val user: String = "", val busy: Boolean = false,
    val voices: List<FamilyVoice> = emptyList(), val selected: String? = null,
    val cloudAllowed: Boolean = false, val message: String = "", val available: Boolean? = null,
    val maxActiveProfiles: Int? = null)
val LocalVoiceProfiles = staticCompositionLocalOf<VoiceProfilesModel?> { null }

class VoiceProfilesModel(private val repository: FamilyRepository, private val scope: CoroutineScope) {
    private val current = MutableStateFlow(VoiceProfilesState())
    val state = current.asStateFlow()
    private var generation = 0
    private var task: Job? = null
    private var playable = false
    fun bind(family: String, user: String, elder: Boolean) {
        if (current.value.family != family || current.value.user != user || playable != elder) {
            generation++; task?.cancel()
            playable = elder
            current.value = VoiceProfilesState(family = family, user = user)
        }
        if (family.isNotBlank()) refresh(elder)
    }
    private fun action(work: suspend (Int) -> Unit) {
        if (current.value.busy || current.value.family.isBlank()) return
        val stamp = generation
        current.value = current.value.copy(busy = true, message = "")
        task = scope.launch {
            try { work(stamp) }
            catch (e: CancellationException) { throw e }
            catch (e: ApiFailure) { if (stamp == generation) current.value = current.value.copy(message = e.message.orEmpty()) }
            catch (_: Exception) { if (stamp == generation) current.value = current.value.copy(message = "声音操作未完成，请刷新并检查连接、授权与服务配置。") }
            finally { if (stamp == generation) current.value = current.value.copy(busy = false) }
        }
    }
    private suspend fun load(elder: Boolean, stamp: Int) {
        val family = current.value.family
        val result = repository.call("/v1/voice-profiles?family_id=$family&available=$elder")
        val items = result.getJSONArray("items")
        val rows = (0 until items.length()).map { items.getJSONObject(it) }.map {
            FamilyVoice(it.getString("id"), it.getString("owner_user_id"), it.getString("creator_user_id"),
                it.getString("display_name"), it.getString("status"), it.optBoolean("sample_available"),
                it.optBoolean("preview_available"), it.optString("error_code"))
        }
        val preference = if (elder) repository.call("/v1/voice-preferences?family_id=$family") else JSONObject()
        if (stamp == generation) current.value = current.value.copy(voices = rows,
            selected = preference.optString("voice_profile_id").takeUnless { it.isBlank() || it == "null" },
            cloudAllowed = preference.optBoolean("cloud_tts_allowed"), available = result.opt("available") as? Boolean,
            maxActiveProfiles = result.optInt("max_active_profiles").takeIf { it > 0 })
    }
    fun refresh(elder: Boolean) = action { load(elder, it) }
    fun upload(owner: String, name: String, audio: ByteArray, uploaded: () -> Unit) = action { stamp ->
        val created = repository.call("/v1/voice-profiles", "POST", JSONObject()
            .put("family_id", current.value.family).put("owner_user_id", owner).put("display_name", name))
        repository.uploadVoice(created.getString("id"), audio)
        if (stamp == generation) uploaded()
        load(false, stamp)
    }
    fun command(row: FamilyVoice, command: String) = action { stamp ->
        require(command in listOf("approve", "activate", "delete"))
        repository.call("/v1/voice-profiles/${row.id}" + if (command == "delete") "" else "/$command",
            if (command == "delete") "DELETE" else "POST", if (command == "delete") null else JSONObject())
        load(false, stamp)
    }
    suspend fun audio(row: FamilyVoice, original: Boolean) = repository.voiceAudio(row.id, if (original) "sample" else "preview")
    fun select(id: String?, allowed: Boolean, selected: () -> Unit = {}) = action { stamp ->
        repository.call("/v1/voice-preferences", "PUT", JSONObject().put("family_id", current.value.family)
            .put("voice_profile_id", id ?: JSONObject.NULL).put("cloud_tts_allowed", allowed))
        if (stamp == generation) { current.value = current.value.copy(selected = id, cloudAllowed = allowed); selected() }
    }
}
