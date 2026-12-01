package org.example.niannian.feature.family

import org.example.niannian.data.ApiFailure
import org.example.niannian.data.FamilyRepository
import org.example.niannian.data.SessionStore
import org.example.niannian.data.portraitGateway

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

private class MemorySession : SessionStore {
    private var data = JSONObject().put("origin", "https://example.com")
        .put("access_token", "fictional-access").put("refresh_token", "fictional-refresh")
    @Synchronized override fun load() = JSONObject(data.toString())
    @Synchronized override fun save(value: JSONObject) { data = JSONObject(value.toString()) }
    @Synchronized override fun clear() { data = JSONObject() }
}

private data class Reply(val status: Int = 200, val body: JSONObject = JSONObject(), val zip: ByteArray? = null)
private fun error(status: Int, code: String) = Reply(status, JSONObject().put("error",
    JSONObject().put("code", code).put("message", "演示错误")))
private fun page(items: List<JSONObject>, cursor: String? = null) = Reply(body = JSONObject()
    .put("items", JSONArray(items)).put("page", JSONObject().put("has_more", cursor != null)
        .put("next_cursor", cursor ?: JSONObject.NULL)))

private class Connection(url: URL, handler: (Connection) -> Reply) : HttpURLConnection(url) {
    val sentBody = ByteArrayOutputStream()
    private val reply by lazy { handler(this) }
    override fun connect() {}
    override fun disconnect() {}
    override fun usingProxy() = false
    override fun getResponseCode() = reply.status
    override fun getContentType() = if (reply.zip != null) "application/zip" else "application/json"
    override fun getContentLengthLong() = reply.zip?.size?.toLong() ?: -1L
    override fun getOutputStream() = sentBody
    override fun getInputStream() = ByteArrayInputStream(reply.zip ?: reply.body.toString().toByteArray(Charsets.UTF_8))
    override fun getErrorStream() = inputStream
}

private class FakeApi(origin: String = "") {
    val requests = CopyOnWriteArrayList<Connection>()
    val store = MemorySession()
    var admin = true
    var offline = false
    var failWrite = false
    var secondConsentPage = false
    var handler: ((Connection) -> Reply)? = null
    val repository = FamilyRepository(store, false, accountOrigin = origin) { url ->
        Connection(url) { request ->
            requests.add(request)
            if (offline) throw IOException("fictional offline")
            handler?.invoke(request) ?: respond(request)
        }
    }

    fun respond(request: Connection): Reply {
        val path = request.url.path
        if (request.requestMethod == "POST") {
            if (failWrite) { failWrite = false; throw IOException("fictional response lost") }
            return Reply(201, JSONObject().put("family_id", "family-a").put("token", "fictional-invitation"))
        }
        return when {
            path == "/v1/me" -> Reply(body = JSONObject().put("user", JSONObject().put("id", "self").put("display_name", "演示家人"))
                .put("family_memberships", JSONArray(listOf("family-a", "family-b").map {
                    JSONObject().put("family_id", it).put("status", "ACTIVE").put("permission_codes", JSONArray())
                })))
            path == "/v1/families" -> page(listOf("family-a", "family-b").map {
                JSONObject().put("id", it).put("name", it).put("role", "CHILD").put("member_status", "ACTIVE")
            })
            path.endsWith("/members") -> { check(admin) { "Ordinary members must not request the member list" }; page(emptyList()) }
            path.startsWith("/v1/families/") -> Reply(body = JSONObject().put("created_by_user_id", if (admin) "self" else "creator"))
            path == "/v1/consents" -> if (secondConsentPage && !request.url.query.contains("cursor=")) page(emptyList(), "page.2")
                else page(if (secondConsentPage) listOf(JSONObject().put("id", "consent-a").put("subject_user_id", "elder")
                    .put("grantee_user_id", "self").put("scope", "FAMILY_MEMORY").put("status", "GRANTED").put("version", 1)) else emptyList())
            else -> error(404, "NOT_FOUND")
        }
    }
}

private suspend fun CompanionModel.idle() = withTimeout(5000) {
    while (state.value.busy) delay(1)
}

class FamilyRecoveryTest {
    @Test fun personalAccountCanSignInAgainAfterReopeningTheApp() = runBlocking {
        val origin = "https://accounts.example.com"
        val api = FakeApi(origin)
        val password = "虚构pass42"
        api.store.clear()
        api.handler = { request ->
            assertEquals("accounts.example.com", request.url.host)
            when (request.url.path) {
                "/v1/auth/register", "/v1/auth/login" -> {
                    val body = JSONObject(request.sentBody.toString("UTF-8"))
                    if (request.url.path.endsWith("/register")) {
                        assertEquals("example_user", body.getString("username"))
                        assertEquals(password, body.getString("password"))
                    } else {
                        val credential = body.getJSONObject("credential")
                        assertEquals("PASSWORD", credential.getString("type"))
                        assertEquals("example_user", credential.getString("identifier"))
                        assertEquals(password, credential.getString("proof"))
                    }
                    Reply(201, JSONObject().put("user", JSONObject().put("id", "self"))
                        .put("access_token", "fictional-access").put("refresh_token", "fictional-refresh"))
                }
                "/v1/auth/logout" -> Reply(204)
                "/v1/families" -> page(emptyList())
                else -> api.respond(request)
            }
        }
        val original = CompanionModel(api.repository, true, "device", this)
        original.idle()
        original.loginAccount(" Example_User ", password, "虚构长辈")
        original.idle()
        assertTrue(original.state.value.loggedIn)
        original.logout()
        original.idle()
        assertFalse(api.repository.hasSession())
        assertEquals(0, api.store.load().length())

        val reopened = CompanionModel(api.repository, true, "device", this)
        reopened.idle()
        assertEquals(origin, api.repository.savedOrigin())
        reopened.loginAccount("example_user", password, null)
        reopened.idle()
        assertEquals("self", reopened.state.value.userId)

        api.handler = { error(401, "AUTH_SESSION_REVOKED") }
        reopened.reload()
        reopened.idle()
        assertFalse(reopened.state.value.loggedIn)
        assertEquals(origin, api.repository.savedOrigin())
        assertEquals(0, api.store.load().length())
    }

    @Test fun accountExportStreamsZipOnlyForCurrentUser() = runBlocking {
        val api = FakeApi()
        api.store.save(api.store.load().put("user_id", "self"))
        val archive = ByteArrayOutputStream().apply {
            java.util.zip.ZipOutputStream(this).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("account.json"))
                zip.write("{}".toByteArray())
            }
        }.toByteArray()
        api.handler = { request ->
            assertEquals("Bearer fictional-access", request.getRequestProperty("Authorization"))
            if (request.url.path == "/v1/me/export") Reply(zip = archive) else Reply()
        }
        val output = ByteArrayOutputStream()
        api.repository.exportAccount("self") { output }
        assertArrayEquals(archive, output.toByteArray())
        assertFalse(api.requests.last().instanceFollowRedirects)
        assertTrue(runCatching { api.repository.exportAccount("other") { error("Must not open destination") } }.isFailure)
        assertEquals(1, api.requests.count { it.url.path == "/v1/me/export" })
    }

    @Test fun lostDeletionResponseClearsSessionAndReceiptUsesNoBearer() = runBlocking {
        val api = FakeApi()
        api.store.save(api.store.load().put("user_id", "self"))
        val token = "x".repeat(43)
        api.handler = { request ->
            val body = JSONObject(request.sentBody.toString("UTF-8"))
            assertEquals(token, body.getString("receipt_token"))
            when (request.url.path) {
                "/v1/me/deletion" -> {
                    assertEquals("Bearer fictional-access", request.getRequestProperty("Authorization"))
                    assertEquals("DELETE_MY_ACCOUNT", body.getString("confirmation"))
                    throw IOException("fictional response lost")
                }
                "/v1/account-deletions/lookup" -> {
                    assertNull(request.getRequestProperty("Authorization"))
                    Reply(body = JSONObject().put("status", "PENDING").put("local_status", "ERASED")
                        .put("backup", JSONObject().put("status", "REQUIRES_OPERATOR"))
                        .put("providers", JSONArray().put(JSONObject().put("provider", "fictional")
                            .put("status", "REQUIRES_OPERATOR"))))
                }
                else -> error("Unexpected account request")
            }
        }
        assertTrue(runCatching { api.repository.deleteAccount("self", "https://example.com", token) }.exceptionOrNull() is IOException)
        assertFalse(api.repository.hasSession())
        assertFalse(api.store.load().has("origin"))
        val progress = deletionProgress(api.repository.deletionReceipt("https://example.com", token))
        assertTrue(progress.contains("删除尚未全部完成"))
        assertTrue(progress.contains("供应商 fictional：未核验"))
    }

    @Test fun deletionNoticeRequiresLocalBackupAndEveryProviderToBeVerified() {
        val backup = JSONObject().put("status", "CONFIRMED")
        val provider = JSONObject().put("status", "REQUIRES_OPERATOR")
        val value = JSONObject().put("status", "COMPLETED").put("local_status", "ERASED")
            .put("backup", backup).put("providers", JSONArray().put(provider))
        assertFalse(deletionIsComplete(value))
        provider.put("status", "CONFIRMED")
        backup.put("status", "REQUIRES_OPERATOR")
        assertFalse(deletionIsComplete(value))
        backup.put("status", "CONFIRMED")
        value.put("local_status", "RETRY")
        assertFalse(deletionIsComplete(value))
        value.put("local_status", "ERASED")
        assertTrue(deletionIsComplete(value))
        value.remove("providers")
        assertFalse(deletionIsComplete(value))
    }

    @Test fun helpRetrySurvivesRepositoryRecreationWithoutBlockingOtherWrites() = runBlocking {
        val api = FakeApi()
        val family = "0192f1e4-6ed8-7c21-a4c1-5d58db7c3001"
        val firstKey = java.util.UUID.randomUUID().toString()
        api.offline = true
        assertTrue(runCatching { api.repository.requestHelp(family, firstKey) }.isFailure)
        assertEquals(firstKey, api.store.load().getString("help_key"))
        assertFalse(api.repository.hasPending())
        val restored = FamilyRepository(api.store, false, accountOrigin = "") { url -> Connection(url) { request ->
            assertEquals(firstKey, request.getRequestProperty("Idempotency-Key"))
            assertEquals(family, JSONObject(request.sentBody.toString("UTF-8")).getString("family_id"))
            Reply(body = JSONObject().put("duplicate", true))
        } }
        assertTrue(restored.requestHelp(family, java.util.UUID.randomUUID().toString()).getBoolean("duplicate"))
        assertFalse(api.store.load().has("help_key"))
    }

    @Test fun portraitGatewayUsesLatestSelfGrantAndRejectsOtherOwners() = runBlocking {
        val api = FakeApi()
        fun grant(version: Int, status: String = "GRANTED", owner: String = "elder", expiry: String? = null) =
            JSONObject().put("id", "grant-$version").put("version", version).put("status", status)
                .put("family_id", "family-a").put("subject_user_id", owner).put("grantee_user_id", "elder")
                .put("scope", "PORTRAIT").put("expires_at", expiry ?: JSONObject.NULL)
        var rows = listOf(grant(2, "REVOKED"), grant(1))
        api.handler = { request ->
            assertEquals("/v1/consents", request.url.path)
            assertTrue(request.url.query.contains("scope=PORTRAIT"))
            page(rows)
        }
        val gateway = api.repository.portraitGateway()
        assertNull(gateway.grant("family-a", "elder"))
        rows = listOf(grant(1), grant(2, expiry = "2000-01-01T00:00:00Z"))
        assertNull(gateway.grant("family-a", "elder"))
        rows = listOf(grant(1), grant(3))
        assertEquals("grant-3", gateway.grant("family-a", "elder")!!.id)
        rows = listOf(grant(4, owner = "other-elder"))
        try { gateway.grant("family-a", "elder"); fail("Expected owner isolation") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun elderCanGrantVoiceAndPortraitForTheirOwnConversation() = runBlocking {
        for (scope in listOf("VOICE", "PORTRAIT")) {
        val api = FakeApi()
        api.handler = { request ->
            if (request.url.path == "/v1/consents" && request.requestMethod == "POST") Reply()
            else api.respond(request)
        }
        val model = CompanionModel(api.repository, true, "device", this)
        model.idle()
        model.grantSelf(scope); model.idle()
        val request = api.requests.single { it.url.path == "/v1/consents" && it.requestMethod == "POST" }
        val body = JSONObject(request.sentBody.toString("UTF-8"))
        assertEquals(scope, body.getString("scope"))
        assertEquals(body.getString("subject_user_id"), body.getString("grantee_user_id"))
        assertEquals("", model.state.value.error)
        }
    }

    @Test fun notificationReadUsesIdempotencyWithoutPersistingContentOrPendingAction() = runBlocking {
        val api = FakeApi()
        val id = "0192f1e4-6ed8-7c21-a4c1-5d58db7c3002"
        val key = java.util.UUID.randomUUID().toString()
        api.handler = { request ->
            assertEquals("/v1/notifications/$id/read", request.url.path)
            assertEquals(key, request.getRequestProperty("Idempotency-Key"))
            Reply(body = JSONObject().put("id", id).put("status", "READ").put("summary", "fictional-private-summary"))
        }
        val before = api.store.load().toString()
        assertEquals("READ", api.repository.markNotificationRead(id, key).getString("status"))
        assertEquals(before, api.store.load().toString())
        api.offline = true
        try { api.repository.markNotificationRead(id, key); fail("Expected offline failure") } catch (_: IOException) { }
        assertFalse(api.repository.hasPending())
        assertFalse(api.store.load().toString().contains("fictional-private-summary"))
    }

    @Test fun providerPushAcknowledgementUsesAuthenticatedIdempotentReceipt() = runBlocking {
        val api = FakeApi()
        val id = "0192f1e4-6ed8-7c21-a4c1-5d58db7c3002"
        val key = java.util.UUID.randomUUID().toString()
        api.handler = { request ->
            assertEquals("/v1/notifications/$id/delivery-ack", request.url.path)
            assertEquals("POST", request.requestMethod)
            assertEquals(key, request.getRequestProperty("Idempotency-Key"))
            Reply(body = JSONObject().put("id", id).put("status", "DELIVERED"))
        }
        assertEquals("DELIVERED", api.repository.acknowledgeNotificationDelivery(id, key).getString("status"))
        assertFalse(api.repository.hasPending())
    }

    @Test fun lostRefreshResponseRequiresLoginInsteadOfReusingARotatedToken() = runBlocking {
        val api = FakeApi()
        api.handler = { request ->
            if (request.url.path == "/v1/auth/refresh") throw IOException("fictional refresh response lost")
            error(401, "AUTH_TOKEN_EXPIRED")
        }
        try { api.repository.call("/v1/me"); fail("Expected login requirement") }
        catch (error: ApiFailure) { assertEquals("AUTH_REFRESH_UNCONFIRMED", error.code) }
        assertFalse(api.repository.hasSession())
        assertEquals(2, api.requests.size)
    }

    @Test fun terminalReplayRejectionAfterRefreshUsesTheSameCleanupRules() = runBlocking {
        for (status in listOf(401, 403, 409)) {
            val api = FakeApi()
            var calls = 0
            api.handler = { request ->
                when (calls++) {
                    0 -> error(401, "AUTH_TOKEN_EXPIRED")
                    1 -> { assertEquals("/v1/auth/refresh", request.url.path)
                        Reply(body = JSONObject().put("access_token", "refreshed-access").put("refresh_token", "refreshed-refresh")) }
                    else -> error(status, "REJECTED")
                }
            }
            try { api.repository.call("/v1/families", "POST", JSONObject().put("name", "演示家庭"), true); fail("Expected denial") }
            catch (error: ApiFailure) { assertEquals(status, error.status) }
            assertEquals(3, calls)
            assertFalse(api.repository.hasPending())
            assertEquals(status != 401, api.repository.hasSession())
            assertEquals(api.requests[0].getRequestProperty("Idempotency-Key"), api.requests[2].getRequestProperty("Idempotency-Key"))
        }
    }

    @Test fun temporaryReplayFailureKeepsTheOriginalKeyForAnExplicitRetry() = runBlocking {
        val api = FakeApi()
        var calls = 0
        api.handler = { _ -> when (calls++) {
            0 -> error(401, "AUTH_TOKEN_EXPIRED")
            1 -> Reply(body = JSONObject().put("access_token", "refreshed-access").put("refresh_token", "refreshed-refresh"))
            2 -> error(503, "UNAVAILABLE")
            else -> Reply(201, JSONObject().put("id", "family-a"))
        } }
        try { api.repository.call("/v1/families", "POST", JSONObject().put("name", "演示家庭"), true); fail("Expected temporary failure") }
        catch (error: ApiFailure) { assertEquals(503, error.status) }
        assertTrue(api.repository.hasPending())
        api.repository.retryPending()
        assertEquals(api.requests[0].getRequestProperty("Idempotency-Key"), api.requests[3].getRequestProperty("Idempotency-Key"))
        assertFalse(api.repository.hasPending())
    }

    @Test fun restoredAndReloadedPendingWriteRemainsRecoverableWithoutAnError() = runBlocking {
        val api = FakeApi()
        api.failWrite = true
        try { api.repository.call("/v1/families/family-a/invitations", "POST", JSONObject(), true) }
        catch (_: IOException) { }
        val model = CompanionModel(api.repository, false, "fictional-device", this)
        model.idle()
        assertTrue(model.state.value.pendingWrite)
        assertEquals("", model.state.value.error)
        model.reload(); model.idle()
        assertTrue(model.state.value.pendingWrite)
        model.retry(); model.idle()
        assertFalse(model.state.value.pendingWrite)
        assertEquals("fictional-invitation", model.state.value.invite)
    }

    @Test fun retryingAnInvitationAfterSwitchingFamilyReturnsToItsOwnFamily() = runBlocking {
        val api = FakeApi()
        api.failWrite = true
        try { api.repository.call("/v1/families/family-a/invitations", "POST", JSONObject(), true) }
        catch (_: IOException) { }
        val model = CompanionModel(api.repository, false, "fictional-device", this)
        model.idle(); model.choose("family-b"); model.idle()
        model.retry(); model.idle()
        assertEquals("family-a", model.state.value.selected?.id)
        assertEquals("fictional-invitation", model.state.value.invite)
        model.choose("family-b"); model.idle()
        assertEquals("", model.state.value.invite)
    }

    @Test fun ordinaryActiveMemberCanLoadTheirFamilyWithoutMemberReadPermission() = runBlocking {
        val api = FakeApi().apply { admin = false }
        val model = CompanionModel(api.repository, false, "fictional-device", this)
        model.idle()
        assertEquals("family-a", model.state.value.selected?.id)
        assertEquals("", model.state.value.error)
        assertFalse(model.state.value.canManageMembers)
        assertTrue(api.requests.none { it.url.path.endsWith("/members") })
    }

    @Test fun consentOnLaterPageIsNotShownAsMissing() = runBlocking {
        val api = FakeApi().apply { secondConsentPage = true }
        val model = CompanionModel(api.repository, false, "fictional-device", this)
        model.idle()
        assertEquals("GRANTED", model.state.value.permissions.single().status)
        assertTrue(api.requests.any { it.url.query?.contains("cursor=page.2") == true })
    }

    @Test fun repeatedPaginationCursorFailsInsteadOfLoopingOrShowingPartialData() = runBlocking {
        val api = FakeApi()
        api.handler = { page(emptyList(), "same-cursor") }
        try { api.repository.readAll("/v1/families?limit=100"); fail("Expected invalid page") }
        catch (error: ApiFailure) { assertEquals("INVALID_PAGE", error.code) }
        assertEquals(2, api.requests.size)
    }

    @Test fun offlineStartupPreservesTheExistingSessionAndPendingWrite() = runBlocking {
        val api = FakeApi()
        api.failWrite = true
        try { api.repository.call("/v1/families/family-a/invitations", "POST", JSONObject(), true) }
        catch (_: IOException) { }
        api.offline = true
        val model = CompanionModel(api.repository, false, "fictional-device", this)
        model.idle()
        assertTrue(model.state.value.loggedIn)
        assertTrue(model.state.value.offline)
        assertTrue(model.state.value.pendingWrite)
    }
}
