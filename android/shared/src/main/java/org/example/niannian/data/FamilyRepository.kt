package org.example.niannian.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream

class ApiFailure(val status: Int, val code: String, message: String) : Exception(message)

internal const val MIN_ACCOUNT_PASSWORD_LENGTH = 8

data class RetriedWrite(val path: String, val response: JSONObject)

class FamilyRepository(
    private val store: SessionStore,
    private val debug: Boolean,
    private val onCacheInvalidated: () -> Unit = {},
    private val accountOrigin: String = org.example.niannian.shared.BuildConfig.API_ORIGIN.ifBlank {
        if (debug) "http://127.0.0.1:8000" else ""
    },
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {
    val developerConnectionAvailable get() = debug
    val defaultOrigin get() = accountOrigin
    private var activeOrigin = if (debug) store.developerOrigin() ?: accountOrigin else accountOrigin
    val accountLoginAvailable get() = activeOrigin.isNotEmpty()

    fun setDeveloperOrigin(value: String) {
        check(debug && !hasSession()) { "请退出登录后更改调试连接。" }
        val origin = ConnectionPolicy.origin(value, debug)
        store.setDeveloperOrigin(origin)
        activeOrigin = origin
    }
    private val requestMutex = Mutex()

    init {
        if (accountLoginAvailable) {
            val session = store.load()
            if (session.has("access_token") && (session.optString("origin") != activeOrigin ||
                    !debug && !session.optBoolean("personal_account"))) {
                store.clear()
                onCacheInvalidated()
            }
        }
    }

    fun isDemoSession(): Boolean {
        val session = store.load()
        return debug && session.has("access_token") && !session.optBoolean("personal_account")
    }

    fun hasSession() = store.load().has("access_token")
    fun savedUserId() = store.load().optString("user_id")
    fun savedFamilyId() = store.load().optString("active_family")
    fun invalidateLocalData() = onCacheInvalidated()
    suspend fun noteFamily(id: String?) = requestMutex.withLock {
        withContext(Dispatchers.IO) {
            val saved = store.load()
            if (saved.optString("active_family") != id.orEmpty()) {
                onCacheInvalidated()
                saved.put("active_family", id.orEmpty()); store.save(saved)
            }
        }
    }
    fun savedOrigin() = store.load().optString("origin", activeOrigin)
    fun clear() = store.clear()

    suspend fun exportAccount(userId: String, output: () -> java.io.OutputStream) {
        call("/v1/me") // Renew the login using the existing refresh policy.
        requestMutex.withLock { withContext(Dispatchers.IO) {
            val session = store.load()
            check(userId.isNotBlank() && session.getString("user_id") == userId)
            val origin = ConnectionPolicy.origin(session.getString("origin"), debug)
            val connection = connectionFactory(URL("$origin/v1/me/export"))
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = 120000
                connection.setRequestProperty("Accept", "application/zip")
                connection.setRequestProperty("Authorization", "Bearer " + session.getString("access_token"))
                val status = connection.responseCode
                if (status != 200) throw ApiFailure(status, "EXPORT_FAILED", "暂时无法生成您的数据文件，请稍后再试。")
                check(connection.contentType?.substringBefore(';') == "application/zip")
                val length = connection.contentLengthLong
                val maximum = 1025L * 1024 * 1024 // Includes the ZIP container overhead.
                check(length <= maximum)
                connection.inputStream.use { input ->
                    output().use { destination ->
                        val buffer = ByteArray(32768)
                        var received = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            check(received <= maximum)
                            destination.write(buffer, 0, count)
                        }
                        check(received > 0 && (length < 0 || length == received))
                    }
                }
            } finally { connection.disconnect() }
        } }
    }

    suspend fun deleteAccount(userId: String, server: String, token: String): JSONObject = requestMutex.withLock {
        val session = store.load()
        check(userId.isNotBlank() && session.optString("user_id") == userId && session.optString("origin") == server)
        try {
            executeCall("/v1/me/deletion", "POST", JSONObject().put("confirmation", "DELETE_MY_ACCOUNT")
                .put("receipt_token", token), false, null)
        } finally { store.clear() }
    }

    fun receiptOrigin(server: String): String = ConnectionPolicy.origin(server, debug)

    suspend fun deletionReceipt(server: String, token: String): JSONObject = withContext(Dispatchers.IO) {
        require(token.matches(Regex("[A-Za-z0-9_-]{43,128}")))
        exchange(ConnectionPolicy.origin(server, debug), "/v1/account-deletions/lookup", "POST",
            JSONObject().put("receipt_token", token), null, null)
    }
    fun hasPending() = store.load().optBoolean("pending", false)
    fun pendingInvitation() = store.load().optString("invitation", "")
    fun invitationFamily() = store.load().optString("invitation_family", "")
    fun invitationInviter() = store.load().optString("invitation_inviter", "")
    fun saveInvitation(value: String, familyId: String = "", inviter: String = "") {
        val session = store.load()
        session.put("invitation", value).put("invitation_family", familyId).put("invitation_inviter", inviter)
        store.save(session)
    }

    private fun clearPending() {
        val session = store.load()
        session.put("pending", false)
        listOf("pending_path", "pending_method", "pending_body", "pending_key", "pending_fingerprint")
            .forEach { session.remove(it) }
        store.save(session)
    }

    suspend fun retryPending(): RetriedWrite {
        val session = store.load()
        check(session.optBoolean("pending")) { "没有需要重试的请求。" }
        val path = session.getString("pending_path")
        return RetriedWrite(path, call(path, session.getString("pending_method"),
            JSONObject(session.getString("pending_body")), true))
    }

    suspend fun retryMemoryPending() {
        val path = store.load().optString("pending_path")
        require(path.startsWith("/v1/memories") || path.startsWith("/v1/files")) { "请先在家庭设置中重试上次请求。" }
        retryPending()
    }

    suspend fun readAll(path: String): List<JSONObject> {
        val rows = mutableListOf<JSONObject>()
        val seen = mutableSetOf<String>()
        var nextPath = path
        repeat(100) {
            val response = call(nextPath)
            val items = response.getJSONArray("items")
            for (index in 0 until items.length()) rows.add(items.getJSONObject(index))
            val page = response.getJSONObject("page")
            if (!page.getBoolean("has_more")) return rows
            val cursor = page.optString("next_cursor").takeUnless { it.isBlank() || it == "null" }
            if (cursor == null || !seen.add(cursor)) throw ApiFailure(502, "INVALID_PAGE", "列表未能完整读取，请重新加载。")
            nextPath = path + (if ('?' in path) "&" else "?") + "cursor=" + URLEncoder.encode(cursor, "UTF-8")
        }
        throw ApiFailure(502, "PAGE_LIMIT", "列表过长，暂未完整读取，请稍后重试。")
    }

    private fun exchange(origin: String, path: String, method: String, body: JSONObject?, access: String?, key: String?, ifMatch: String? = null, reason: String? = null): JSONObject {
        val connection = connectionFactory(URL(origin + path))
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            access?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            key?.let { connection.setRequestProperty("Idempotency-Key", it) }
            ifMatch?.let { connection.setRequestProperty("If-Match", it) }
            reason?.let { require(it in listOf("FAMILY_CHECK_IN", "FOLLOW_UP")); connection.setRequestProperty("X-Access-Reason", it) }
            body?.let {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { stream -> stream.write(it.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val content = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val result = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    require(result.length + count <= 1_048_576) { "服务响应过大，请稍后重试。" }
                    result.append(buffer, 0, count)
                }
                result.toString()
            }.orEmpty()
            val json = if (content.isBlank()) JSONObject() else try { JSONObject(content) } catch (_: Exception) {
                throw ApiFailure(status, "INVALID_RESPONSE", "无法读取念念服务的响应，请稍后重试。")
            }
            if (status !in 200..299) {
                val error = json.optJSONObject("error")
                throw ApiFailure(status, error?.optString("code").orEmpty(),
                    error?.optString("message")?.takeIf { it.isNotBlank() } ?: "服务暂不可用，请稍后重试。")
            }
            return json
        } finally { connection.disconnect() }
    }

    suspend fun loginAccount(elder: Boolean, deviceId: String, username: String, password: String,
                             displayName: String?) {
        val account = username.trim().lowercase()
        require(account.matches(Regex("[a-z0-9_]{4,32}"))) { "账号应为 4 至 32 个字母、数字或下划线。" }
        require(password.isNotEmpty()) { "请输入密码。" }
        val device = JSONObject().put("device_id", deviceId)
            .put("name", if (elder) "念念老人端" else "念念子女端").put("app_version", "0.1.0")
        if (displayName != null) {
            require(displayName.trim().isNotEmpty()) { "请输入家人认识的称呼。" }
            require(password.codePointCount(0, password.length) >= MIN_ACCOUNT_PASSWORD_LENGTH) {
                "密码至少需要 $MIN_ACCOUNT_PASSWORD_LENGTH 个字符。"
            }
            val body = JSONObject().put("username", account).put("password", password)
                .put("display_name", displayName.trim()).put("device", device)
            signIn("/v1/auth/register", body)
        } else {
            val credential = JSONObject().put("type", "PASSWORD").put("identifier", account).put("proof", password)
            val body = JSONObject().put("credential", credential).put("device", device)
            signIn("/v1/auth/login", body)
        }
    }

    suspend fun loginDemo(elder: Boolean, deviceId: String) {
        check(debug)
        val credential = JSONObject().put("type", "DEMO")
            .put("identifier", if (elder) "demo-elder" else "demo-child")
        val device = JSONObject().put("device_id", deviceId)
            .put("name", if (elder) "长辈手机" else "家人手机").put("app_version", "0.1.0")
        signIn("/v1/auth/login", JSONObject().put("credential", credential).put("device", device), false)
    }

    private suspend fun signIn(path: String, body: JSONObject, personalAccount: Boolean = true) =
        requestMutex.withLock {
            withContext(Dispatchers.IO) {
                require(accountLoginAvailable) { "当前安装包未配置念念服务。" }
                val origin = ConnectionPolicy.origin(activeOrigin, debug)
                val result = exchange(origin, path, "POST", body, null, null)
                currentCoroutineContext().ensureActive()
                onCacheInvalidated()
                store.save(JSONObject().put("origin", origin).put("access_token", result.getString("access_token"))
                    .put("refresh_token", result.getString("refresh_token"))
                    .put("user_id", result.getJSONObject("user").getString("id"))
                    .put("personal_account", personalAccount))
            }
        }

    private suspend fun refreshSessionOrRequireLogin(origin: String, session: JSONObject) {
        try {
            val pair = exchange(origin, "/v1/auth/refresh", "POST",
                JSONObject().put("refresh_token", session.getString("refresh_token")), null, null)
            currentCoroutineContext().ensureActive()
            session.put("access_token", pair.getString("access_token")).put("refresh_token", pair.getString("refresh_token"))
            store.save(session)
        } catch (cancelled: CancellationException) {
            store.clear()
            throw cancelled
        } catch (failure: Exception) {
            if (failure is ApiFailure && failure.status == 401) throw failure
            throw ApiFailure(401, "AUTH_REFRESH_UNCONFIRMED", "登录更新结果未确认，请重新登录。")
        }
    }

    suspend fun call(path: String, method: String = "GET", body: JSONObject? = null, idempotent: Boolean = false, expectedVersion: Long? = null, reason: String? = null): JSONObject = requestMutex.withLock {
        executeCall(path, method, body, idempotent, expectedVersion, reason = reason)
    }

    suspend fun <T> withConversationConnection(id: String, open: (String, String) -> T): T {
        require(UUID.fromString(id).toString() == id)
        call("/v1/me")
        return requestMutex.withLock {
            val session = store.load()
            val origin = ConnectionPolicy.origin(session.getString("origin"), debug)
            val socketOrigin = if (origin.startsWith("https://")) "wss://" + origin.removePrefix("https://")
                else "ws://" + origin.removePrefix("http://")
            open("$socketOrigin/v1/ws/conversations/$id", session.getString("access_token"))
        }
    }

    suspend fun submitOfflineFeedback(path: String, body: JSONObject, key: String): JSONObject = requestMutex.withLock {
        require(Regex("/v1/reminders/[0-9a-f-]{36}/offline-feedback").matches(path))
        require(UUID.fromString(key).toString() == key)
        executeCall(path, "POST", body, false, null, key)
    }

    suspend fun markNotificationRead(id: String, key: String): JSONObject = requestMutex.withLock {
        require(UUID.fromString(id).toString() == id && UUID.fromString(key).toString() == key)
        executeCall(path = "/v1/notifications/$id/read", method = "POST", body = JSONObject(), idempotent = false, expectedVersion = null, explicitKey = key)
    }

    suspend fun acknowledgeNotificationDelivery(id: String, key: String): JSONObject = requestMutex.withLock {
        require(UUID.fromString(id).toString() == id && UUID.fromString(key).toString() == key)
        executeCall(path = "/v1/notifications/$id/delivery-ack", method = "POST", body = JSONObject(),
            idempotent = false, expectedVersion = null, explicitKey = key)
    }

    suspend fun handleSignal(id: String, body: JSONObject, key: String): JSONObject = requestMutex.withLock {
        require(UUID.fromString(id).toString() == id && UUID.fromString(key).toString() == key)
        executeCall(path = "/v1/signal-events/$id/actions", method = "POST", body = body, idempotent = false,
            expectedVersion = null, explicitKey = key)
    }

    suspend fun requestBleHelp(family: String, owner: String, key: String): JSONObject = requestMutex.withLock {
        require(UUID.fromString(family).toString() == family && UUID.fromString(key).toString() == key)
        check(owner.isNotBlank() && owner == store.load().optString("user_id")) { "Help button account changed" }
        sendHelp(family, key, "BLE")
    }

    private suspend fun sendHelp(family: String, key: String, source: String): JSONObject =
        executeCall("/v1/signal-events/help-requests", "POST",
            JSONObject().put("family_id", family).put("source", source), false, null, key)

    suspend fun requestHelp(family: String, key: String): JSONObject = requestMutex.withLock {
        require(UUID.fromString(family).toString() == family && UUID.fromString(key).toString() == key)
        val session = store.load()
        val retryKey = if (session.optString("help_family") == family) session.optString("help_key").ifBlank { key } else key
        store.save(session.put("help_family", family).put("help_key", retryKey))
        fun forget() {
            val saved = store.load()
            saved.remove("help_family"); saved.remove("help_key"); store.save(saved)
        }
        try {
            val result = sendHelp(family, retryKey, "BUTTON")
            forget()
            result
        } catch (error: ApiFailure) {
            if (error.status in 400..499 && error.status !in listOf(401, 408, 429)) forget()
            throw error
        }
    }

    suspend fun avatarCall(path: String, method: String, body: JSONObject?, key: String?): JSONObject = requestMutex.withLock {
        require(path == "/v1/consents" || path.startsWith("/v1/avatar-"))
        key?.let { require(UUID.fromString(it).toString() == it) }
        executeCall(path, method, body, false, null, key)
    }

    suspend fun registerMessageDevice(body: JSONObject): JSONObject = requestMutex.withLock {
        val session = store.load()
        val request = if (session.optBoolean("personal_account")) {
            val key = "niannian:${session.getString("user_id")}:${body.getString("device_id")}"
            JSONObject(body.toString()).put("device_id", UUID.nameUUIDFromBytes(key.toByteArray(Charsets.UTF_8)).toString())
        } else body
        executeCall("/v1/devices/register", "POST", request, false, null, UUID.randomUUID().toString())
    }

    suspend fun acknowledgeMessage(id: String, read: Boolean): JSONObject = requestMutex.withLock {
        require(UUID.fromString(id).toString() == id)
        executeCall("/v1/message-deliveries/$id/${if (read) "read" else "received"}", "POST",
            JSONObject(), false, null, UUID.randomUUID().toString())
    }

    suspend fun sendMessage(family: String, role: String, text: String, idempotencyKey: String): JSONObject = requestMutex.withLock {
        require(UUID.fromString(idempotencyKey).toString() == idempotencyKey)
        executeCall("/v1/messages", "POST",
            JSONObject().put("family_id", family)
                .put("destination", JSONObject().put("type", "FAMILY_ROLE").put("role", role))
                .put("message_type", "TEXT").put("priority", "NORMAL")
                .put("payload", JSONObject().put("text", text)),
            false, null, idempotencyKey)
    }

    suspend fun deleteMessage(id: String): JSONObject = requestMutex.withLock {
        require(UUID.fromString(id).toString() == id)
        executeCall("/v1/messages/$id", "DELETE", null, false, null)
    }

    private suspend fun executeCall(path: String, method: String, body: JSONObject?, idempotent: Boolean, expectedVersion: Long?, explicitKey: String? = null, reason: String? = null): JSONObject = withContext(Dispatchers.IO) {
        var session = store.load()
        val origin = ConnectionPolicy.origin(session.getString("origin"), debug)
        var key: String? = explicitKey
        if (idempotent) {
            val fingerprint = MessageDigest.getInstance("SHA-256").digest((method + path + body.toString()).toByteArray())
                .joinToString("") { "%02x".format(it) }
            require(!session.optBoolean("pending") || session.optString("pending_fingerprint") == fingerprint) {
                "上次请求的结果尚未确认，请先重试或刷新状态。"
            }
            key = if (session.optString("pending_fingerprint") == fingerprint) session.getString("pending_key") else UUID.randomUUID().toString()
            session.put("pending_fingerprint", fingerprint).put("pending_key", key).put("pending", true)
                .put("pending_path", path).put("pending_method", method).put("pending_body", body.toString())
            currentCoroutineContext().ensureActive()
            store.save(session)
        }
        val result = try {
            try {
                exchange(origin, path, method, body, session.getString("access_token"), key, expectedVersion?.toString(), reason)
            } catch (error: ApiFailure) {
                if (error.status != 401 || error.code != "AUTH_TOKEN_EXPIRED") throw error
                refreshSessionOrRequireLogin(origin, session)
                exchange(origin, path, method, body, session.getString("access_token"), key, expectedVersion?.toString(), reason)
            }
        } catch (error: ApiFailure) {
            if (error.status == 401) store.clear()
            else if (idempotent && error.status in 400..499 && error.status !in listOf(408, 429)) clearPending()
            throw error
        }
        currentCoroutineContext().ensureActive()
        if (idempotent) {
            clearPending()
        }
        result
    }

    suspend fun uploadPhoto(url: String, headers: JSONObject, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val target = URL(url)
        require(target.protocol == "https" || debug && target.protocol == "http") { "照片上传需要安全地址。" }
        require(target.userInfo == null && bytes.size <= 5 * 1024 * 1024)
        val connection = connectionFactory(target)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 20000
            connection.requestMethod = "PUT"
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(bytes.size)
            val names = headers.keys()
            while (names.hasNext()) {
                val name = names.next()
                require(name.lowercase() in listOf("content-type", "content-length"))
                connection.setRequestProperty(name, headers.getString(name))
            }
            connection.outputStream.use { it.write(bytes) }
            if (connection.responseCode !in 200..299) throw ApiFailure(connection.responseCode, "UPLOAD_FAILED", "照片上传未完成，请重试。")
        } finally { connection.disconnect() }
    }

    suspend fun downloadPhoto(url: String): ByteArray {
        val supplied = URL(url)
        require(Regex("/v1/files/[0-9a-fA-F-]{36}/content").matches(supplied.path)) { "照片地址无效。" }
        require(supplied.query != null && supplied.query.length < 512)
        return downloadPrivate(supplied.path + "?" + supplied.query, 5 * 1024 * 1024)
    }

    suspend fun downloadAvatar(id: String): ByteArray {
        require(UUID.fromString(id).toString() == id)
        return downloadPrivate("/v1/avatar-jobs/$id/pack", 24 * 1024 * 1024)
    }

    suspend fun voiceAudio(id: String, kind: String): ByteArray {
        require(UUID.fromString(id).toString() == id && kind in listOf("sample", "preview"))
        return downloadPrivate("/v1/voice-profiles/$id/$kind", 4 * 1024 * 1024)
    }

    suspend fun uploadVoice(id: String, bytes: ByteArray) {
        require(UUID.fromString(id).toString() == id && bytes.size <= 3_000_000)
        call("/v1/me")
        requestMutex.withLock { withContext(Dispatchers.IO) {
            val session = store.load()
            val origin = ConnectionPolicy.origin(session.getString("origin"), debug)
            val connection = connectionFactory(URL("$origin/v1/voice-profiles/$id/sample"))
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000; connection.readTimeout = 30000
                connection.requestMethod = "PUT"; connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer " + session.getString("access_token"))
                connection.setRequestProperty("Content-Type", "audio/wav")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
                if (connection.responseCode !in 200..299) throw ApiFailure(connection.responseCode,
                    "VOICE_UPLOAD_FAILED", "录音上传未确认，请刷新状态后重试。")
            } finally { connection.disconnect() }
        } }
    }

    private suspend fun downloadPrivate(path: String, maximum: Int): ByteArray {
        call("/v1/me") // refresh an expired login before attempting the binary request
        return requestMutex.withLock { withContext(Dispatchers.IO) {
            val session = store.load()
            // Always send the Bearer to the configured API origin, never an
            // arbitrary host carried in a download response.
            val origin = ConnectionPolicy.origin(session.getString("origin"), debug)
            val connection = connectionFactory(URL(origin + path))
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = 20000
                connection.setRequestProperty("Authorization", "Bearer " + session.getString("access_token"))
                if (connection.responseCode != 200) throw ApiFailure(connection.responseCode, "PHOTO_UNAVAILABLE", "照片不可用，授权可能已撤回，请重新读取。")
                val output = ByteArrayOutputStream()
                connection.inputStream.use { stream ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= maximum) { "资源超出显示限制。" }
                        output.write(buffer, 0, count)
                    }
                }
                currentCoroutineContext().ensureActive()
                output.toByteArray()
            } finally { connection.disconnect() }
        } }
    }
}
