package org.example.niannian.feature.message

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MessageModelTest {
    private class Gateway : MessageGateway {
        var status = "QUEUED"; var fail = false; var sendFail = false; var registered = ""
        var sent = ""; val sentKeys = mutableListOf<String>(); val deleted = mutableListOf<String>()
        val receipts = mutableListOf<Boolean>()
        var outbox = mutableListOf<JSONObject>()
        var wait: CompletableDeferred<Unit>? = null
        override suspend fun register(family: String) { registered = family }
        override suspend fun list(family: String, box: String): List<JSONObject> {
            wait?.await(); if (fail) error("offline")
            if (box == "OUTBOX") return outbox.toList()
            return listOf(JSONObject().put("id", "letter").put("family_id", family).put("created_at", "2026-10-21T00:00:00Z")
                .put("sender_user_id", "other").put("sender_name", "家人")
                .put("payload", JSONObject().put("text", "虚构留言"))
                .put("deliveries", JSONArray().put(JSONObject().put("id", "receipt").put("status", status))))
        }
        override suspend fun acknowledge(id: String, read: Boolean): JSONObject {
            receipts.add(read); status = if (read) "READ" else "RECEIVED"
            return JSONObject().put("id", id).put("status", status)
        }
        override suspend fun send(family: String, role: String, text: String): JSONObject {
            if (sendFail) error("send failed")
            sent = "$family:$role:$text"; return JSONObject()
        }
        override suspend fun send(family: String, role: String, text: String, idempotencyKey: String): JSONObject {
            sentKeys.add(idempotencyKey)
            return send(family, role, text)
        }
        override suspend fun delete(id: String) {
            deleted.add(id)
            outbox.removeAll { it.getString("id") == id }
        }
    }

    @Test fun receptionAndExplicitReadAreSeparateAndReplyUsesCurrentFamily() = runBlocking {
        val gateway = Gateway(); val model = MessageModel(gateway, true, this)
        model.bind("family", "elder"); yield(); yield()
        assertEquals("family", gateway.registered)
        assertEquals(listOf(false), gateway.receipts)
        model.read(model.state.value.items.single()); yield()
        assertEquals(listOf(false, true), gateway.receipts)
        model.send("虚构回复"); yield()
        assertEquals("family:CHILD:虚构回复", gateway.sent)
        assertEquals(1, model.state.value.sentVersion)
        model.clear()
    }

    @Test fun disconnectClearsOldContentAndReconnectPullsAgain() = runBlocking {
        val gateway = Gateway(); val model = MessageModel(gateway, false, this)
        model.bind("family", "child"); yield(); yield()
        assertEquals(1, model.state.value.items.size)
        gateway.fail = true; model.refresh(); yield()
        assertTrue(model.state.value.items.isEmpty())
        assertFalse(model.state.value.loaded)
        assertTrue(model.state.value.error.isNotBlank())
        gateway.fail = false; model.refresh(); yield()
        assertEquals(1, model.state.value.items.size)
        assertTrue(model.state.value.loaded)
        assertEquals("", model.state.value.error)
        model.clear()
    }

    @Test fun sendWaitsForVisibleReadToFinishLoading() = runBlocking {
        val gateway = Gateway(); val model = MessageModel(gateway, true, this)
        model.bind("family", "elder"); yield(); yield()
        val waiting = CompletableDeferred<Unit>()
        gateway.wait = waiting
        model.markVisibleRead(setOf("letter")); yield()
        model.send("新留言"); yield()
        assertTrue(gateway.sentKeys.isEmpty())
        waiting.complete(Unit)
        withTimeout(3000) { while (model.state.value.busy) yield() }
        assertEquals("family:CHILD:新留言", gateway.sent)
        model.clear()
    }

    @Test fun backgroundSyncKeepsChildComposerEnabledAndDoesNotDropSend() =
        verifyBackgroundSync(elder = false, user = "child", recipientRole = "ELDER")

    @Test fun backgroundSyncKeepsElderComposerEnabledAndDoesNotDropReply() =
        verifyBackgroundSync(elder = true, user = "elder", recipientRole = "CHILD")

    private fun verifyBackgroundSync(elder: Boolean, user: String, recipientRole: String) = runBlocking {
        val gateway = Gateway()
        val model = MessageModel(gateway, elder, this)
        val releaseSync = CompletableDeferred<Unit>()
        try {
            gateway.wait = releaseSync
            model.bind("family", user)
            yield(); yield()
            assertEquals("family", gateway.registered)
            assertFalse(model.state.value.busy)

            model.send("同步期间发送")
            yield()
            assertTrue(model.state.value.busy)
            assertEquals("", gateway.sent)

            releaseSync.complete(Unit)
            yield(); yield()
            assertEquals("family:$recipientRole:同步期间发送", gateway.sent)
            assertEquals(1, model.state.value.sentVersion)
            assertFalse(model.state.value.busy)
        } finally {
            model.clear()
        }
    }

    @Test fun homeAndComposerShareOneBindingWithoutResettingDeliveryOrSendState() = runBlocking {
        val gateway = Gateway(); val model = MessageModel(gateway, false, this)
        model.bind("family", "child"); yield(); yield()
        model.send("真实发送测试"); yield()
        val loaded = model.state.value
        model.bind("family", "child"); yield()
        assertEquals(loaded, model.state.value)
        assertEquals(listOf(false), gateway.receipts)
        model.clear()
    }

    @Test fun switchingFamilyOrLeavingForegroundDiscardsLateResponses() = runBlocking {
        val gateway = Gateway(); gateway.wait = CompletableDeferred()
        val model = MessageModel(gateway, false, this)
        model.bind("old-family", "child"); yield(); yield()
        model.bind("new-family", "child")
        gateway.wait!!.complete(Unit); yield(); yield()
        assertEquals("new-family", model.state.value.family)
        assertEquals("new-family", gateway.registered)
        model.clear(); yield()
        assertTrue(model.state.value.items.isEmpty()); assertEquals("", model.state.value.user)
    }

    @Test fun onlyVisibleIncomingMessagesAreMarkedRead() = runBlocking {
        val gateway = Gateway(); val model = MessageModel(gateway, false, this)
        model.bind("family", "child"); yield(); yield()
        assertEquals(1, model.state.value.unreadCount)
        model.markVisibleRead(setOf("a-letter-outside-this-conversation")); yield()
        assertEquals(1, model.state.value.unreadCount)
        model.markVisibleRead(setOf(model.state.value.items.single().id)); yield(); yield()
        assertEquals(0, model.state.value.unreadCount)
        assertTrue(model.state.value.items.single().isRead)
        assertEquals(listOf(false, true), gateway.receipts)
        model.clear()
    }

    @Test fun failedSendRetainsFailedBubbleAndRetryReusesIdempotencyKey() = runBlocking {
        val gateway = Gateway(); val model = MessageModel(gateway, false, this)
        model.bind("family", "child"); yield(); yield()
        gateway.sendFail = true
        model.send("重试消息"); yield(); yield()
        assertEquals(1, model.state.value.items.size)
        val failed = model.state.value.pendingItems.single()
        assertEquals(SendStatus.FAILED, failed.sendStatus)
        assertEquals("重试消息", failed.text)

        gateway.sendFail = false
        model.retry(failed); yield(); yield()
        assertTrue(model.state.value.pendingItems.isEmpty())
        assertEquals(2, gateway.sentKeys.size)
        assertEquals(gateway.sentKeys[0], gateway.sentKeys[1])
        assertEquals("family:ELDER:重试消息", gateway.sent)
        model.clear()
    }

    @Test fun staleRetryCannotSendIntoAnotherFamilyOrAccount() = runBlocking {
        val gateway = Gateway()
        val model = MessageModel(gateway, false, this)
        try {
            model.bind("family", "child")
            yield()
            gateway.sendFail = true
            model.send("原家庭留言")
            yield()
            val failed = model.state.value.pendingItems.single()
            gateway.sendFail = false
            model.bind("other", "child")
            model.retry(failed)
            yield()
            model.bind("family", "other-child")
            model.retry(failed)
            yield()
            assertEquals(1, gateway.sentKeys.size)
            assertEquals("", gateway.sent)
        } finally {
            model.clear()
        }
    }

    @Test fun deleteRemovesOwnSentMessageAndIgnoresIncomingMessage() = runBlocking {
        val gateway = Gateway()
        gateway.outbox.add(JSONObject().put("id", "own-1").put("family_id", "family").put("created_at", "2026-10-21T01:00:00Z")
            .put("payload", JSONObject().put("text", "我的留言"))
            .put("deliveries", JSONArray().put(JSONObject().put("id", "d1").put("status", "RECEIVED"))))
        val model = MessageModel(gateway, false, this)
        model.bind("family", "child"); yield(); yield()
        assertEquals(2, model.state.value.items.size)
        val incoming = model.state.value.items.first { !it.outgoing }
        val outgoing = model.state.value.items.first { it.outgoing }
        model.delete(incoming); yield()
        assertTrue(gateway.deleted.isEmpty())
        model.delete(outgoing); yield(); yield()
        assertEquals(listOf("own-1"), gateway.deleted)
        assertEquals(1, model.state.value.items.size)
        assertFalse(model.state.value.items.single().outgoing)
        model.clear()
    }
}
