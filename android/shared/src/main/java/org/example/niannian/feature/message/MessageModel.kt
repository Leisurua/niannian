package org.example.niannian.feature.message

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.example.niannian.data.ApiFailure
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

interface MessageGateway {
    suspend fun register(family: String)
    suspend fun list(family: String, box: String): List<JSONObject>
    suspend fun acknowledge(id: String, read: Boolean): JSONObject
    suspend fun send(family: String, role: String, text: String): JSONObject
    suspend fun send(family: String, role: String, text: String, idempotencyKey: String): JSONObject =
        send(family, role, text)
    suspend fun delete(id: String) {}
}

enum class SendStatus { SENT, SENDING, FAILED }

data class FamilyLetter(
    val id: String,
    val text: String,
    val time: String,
    val outgoing: Boolean,
    val receipts: List<Pair<String, String>>,
    val senderId: String = "",
    val senderName: String = "",
    val sendStatus: SendStatus = SendStatus.SENT,
    val idempotencyKey: String = "",
    val readAt: Instant? = null
) {
    val isRead: Boolean
        get() = if (outgoing) receipts.any { it.second == "READ" }
        else receipts.isNotEmpty() && receipts.all { it.second == "READ" }

    val isUnreadIncoming: Boolean
        get() = !outgoing && sendStatus == SendStatus.SENT && receipts.any { it.second != "READ" }
}

data class MessageState(
    val family: String = "",
    val user: String = "",
    val busy: Boolean = false,
    val loading: Boolean = false,
    val items: List<FamilyLetter> = emptyList(),
    val pendingItems: List<FamilyLetter> = emptyList(),
    val notice: String = "",
    val sentVersion: Int = 0,
    val error: String = "",
    val loaded: Boolean = false
) {
    val unreadCount: Int
        get() = items.count { it.isUnreadIncoming }
}

class MessageModel(private val gateway: MessageGateway, private val elder: Boolean,
    private val scope: CoroutineScope? = null) : ViewModel() {
    private val current = MutableStateFlow(MessageState())
    val state = current.asStateFlow()
    private val tasks get() = scope ?: viewModelScope
    private var generation = 0
    private var registered = false
    private var operation: Job? = null
    private var refreshJob: Job? = null
    private var readJob: Job? = null
    private var polling: Job? = null

    fun clear() {
        generation++; operation?.cancel(); refreshJob?.cancel(); readJob?.cancel(); polling?.cancel()
        registered = false; current.value = MessageState()
    }

    fun bind(family: String, user: String) {
        if (current.value.family == family && current.value.user == user && polling?.isActive == true) return
        clear(); current.value = MessageState(family = family, user = user, loading = true)
        polling = tasks.launch { while (isActive) { refresh(); delay(3000) } }
    }

    private fun action(work: suspend (Int, String) -> Unit) {
        if (current.value.busy || current.value.family.isBlank()) return
        val stamp = generation; val family = current.value.family
        current.value = current.value.copy(busy = true)
        operation = tasks.launch {
            try {
                refreshJob?.join()
                readJob?.join()
                runAction(stamp, family) { work(stamp, family) }
            } finally { if (stamp == generation) current.value = current.value.copy(busy = false) }
        }
    }

    private suspend fun runAction(stamp: Int, family: String, clearOnError: Boolean = true, work: suspend () -> Unit): Boolean {
        if (stamp != generation) return false
        return try {
            if (!registered) {
                gateway.register(family)
                if (stamp != generation) return false
                registered = true
            }
            work()
            true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            if (stamp != generation) return false
            registered = false
            val unauthorized = error is ApiFailure && error.status == 401
            if (unauthorized) {
                polling?.cancel()
                operation?.cancel()
            }
            val message = when ((error as? ApiFailure)?.status ?: 0) {
                401 -> "登录已失效，请重新登录后查看留言。"
                403 -> "暂时无法访问留言，请检查家庭成员资格和权限。"
                408, 429 -> "留言暂未同步，请稍后刷新。"
                in 400..499 -> "留言操作未完成，请检查家庭和收件人。"
                else -> "留言暂未同步，连接恢复后会自动补收。"
            }
            current.value = if (clearOnError || unauthorized) {
                current.value.copy(items = emptyList(), loaded = false, loading = false, error = message)
            } else {
                current.value.copy(loading = false, error = message)
            }
            false
        }
    }

    private suspend fun load(stamp: Int, family: String) {
        val items = mutableListOf<FamilyLetter>()
        for (box in listOf("INBOX", "OUTBOX")) {
            for (row in gateway.list(family, box)) {
                if (stamp != generation) return
                require(row.getString("family_id") == family)
                val receipts = row.getJSONArray("deliveries")
                val statuses = (0 until receipts.length()).map { index ->
                    var receipt = receipts.getJSONObject(index)
                    if (box == "INBOX" && receipt.getString("status") == "QUEUED") {
                        receipt = gateway.acknowledge(receipt.getString("id"), false)
                    }
                    receipt.getString("id") to receipt.getString("status")
                }
                items.add(FamilyLetter(
                    id = row.getString("id"),
                    text = row.getJSONObject("payload").getString("text"),
                    time = row.getString("created_at"),
                    outgoing = box == "OUTBOX",
                    receipts = statuses,
                    readAt = (0 until receipts.length()).mapNotNull { i ->
                        val timestamp = receipts.getJSONObject(i).optString("read_at")
                        runCatching { org.example.niannian.core.common.parseApiInstant(timestamp) }.getOrNull()
                    }.maxOrNull(),
                    senderId = row.optString("sender_user_id", ""),
                    senderName = row.optString("sender_name", "")
                ))
            }
        }
        if (stamp == generation) current.value = current.value.copy(
            items = items.sortedBy { it.time },
            loaded = true,
            loading = false,
            error = ""
        )
    }

    fun refresh() {
        val state = current.value
        if (state.busy || state.family.isBlank() || refreshJob?.isActive == true || readJob?.isActive == true) return
        val stamp = generation
        if (!state.loaded) current.value = state.copy(loading = true)
        refreshJob = tasks.launch { runAction(stamp, state.family) { load(stamp, state.family) } }
    }

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || clean.length > 2000) return
        if (current.value.busy || current.value.family.isBlank()) return
        val key = UUID.randomUUID().toString()
        val local = FamilyLetter(
            id = "local-$key",
            text = clean,
            time = Instant.now().toString(),
            outgoing = true,
            receipts = emptyList(),
            senderId = current.value.user,
            sendStatus = SendStatus.SENDING,
            idempotencyKey = key
        )
        val stamp = generation; val family = current.value.family
        current.value = current.value.copy(
            busy = true,
            error = "",
            notice = "",
            pendingItems = current.value.pendingItems + local,
            sentVersion = current.value.sentVersion + 1
        )
        operation = tasks.launch {
            try {
                refreshJob?.join()
                readJob?.join()
                val ok = runAction(stamp, family, clearOnError = false) {
                    gateway.send(family, if (elder) "CHILD" else "ELDER", clean, key)
                    if (stamp != generation) return@runAction
                    current.value = current.value.copy(
                        pendingItems = current.value.pendingItems.filterNot { it.id == local.id },
                        notice = ""
                    )
                    load(stamp, family)
                }
                if (!ok && stamp == generation) {
                    current.value = current.value.copy(
                        pendingItems = current.value.pendingItems.map {
                            if (it.id == local.id) it.copy(sendStatus = SendStatus.FAILED) else it
                        }
                    )
                }
            } finally {
                if (stamp == generation) current.value = current.value.copy(busy = false)
            }
        }
    }

    fun retry(item: FamilyLetter) {
        val state = current.value
        if (state.busy || state.family.isBlank() || item.sendStatus != SendStatus.FAILED) return
        // Switching accounts or families invalidates callbacks from the previous chat.
        if (item !in state.pendingItems) return
        val stamp = generation
        val family = state.family
        val key = item.idempotencyKey.ifBlank { UUID.randomUUID().toString() }
        current.value = current.value.copy(
            busy = true,
            error = "",
            pendingItems = current.value.pendingItems.map {
                if (it.id == item.id) it.copy(sendStatus = SendStatus.SENDING, idempotencyKey = key) else it
            }
        )
        operation = tasks.launch {
            try {
                refreshJob?.join()
                readJob?.join()
                val ok = runAction(stamp, family, clearOnError = false) {
                    gateway.send(family, if (elder) "CHILD" else "ELDER", item.text, key)
                    if (stamp != generation) return@runAction
                    current.value = current.value.copy(
                        pendingItems = current.value.pendingItems.filterNot { it.id == item.id },
                        notice = ""
                    )
                    load(stamp, family)
                }
                if (!ok && stamp == generation) {
                    current.value = current.value.copy(
                        pendingItems = current.value.pendingItems.map {
                            if (it.id == item.id) it.copy(sendStatus = SendStatus.FAILED) else it
                        }
                    )
                }
            } finally {
                if (stamp == generation) current.value = current.value.copy(busy = false)
            }
        }
    }

    fun delete(item: FamilyLetter) {
        if (!item.outgoing) return
        if (item.sendStatus != SendStatus.SENT) {
            current.value = current.value.copy(
                pendingItems = current.value.pendingItems.filterNot { it.id == item.id }
            )
            return
        }
        if (current.value.busy || current.value.family.isBlank()) return
        val stamp = generation; val family = current.value.family
        current.value = current.value.copy(busy = true, error = "")
        operation = tasks.launch {
            try {
                refreshJob?.join()
                readJob?.join()
                runAction(stamp, family, clearOnError = false) {
                    require(current.value.items.any { it.id == item.id })
                    gateway.delete(item.id)
                    if (stamp != generation) return@runAction
                    current.value = current.value.copy(
                        items = current.value.items.filterNot { it.id == item.id },
                        notice = "已删除该条留言。"
                    )
                }
            } finally {
                if (stamp == generation) current.value = current.value.copy(busy = false)
            }
        }
    }

    fun read(item: FamilyLetter) = action { stamp, family ->
        require(!item.outgoing && current.value.items.any { it.id == item.id })
        for ((id, status) in item.receipts) if (status != "READ") gateway.acknowledge(id, true)
        if (stamp == generation) {
            current.value = current.value.copy(notice = "已告诉家人：这条留言您已读过。")
            load(stamp, family)
        }
    }

    fun markVisibleRead(visibleLetters: Set<String>) {
        val state = current.value
        if (state.family.isBlank() || state.busy || readJob?.isActive == true) return
        val unreadIds = state.items.filter { it.isUnreadIncoming && it.id in visibleLetters }
            .flatMap { it.receipts }
            .filter { it.second != "READ" }
            .map { it.first }
        if (unreadIds.isEmpty()) return
        val stamp = generation
        val family = state.family
        readJob = tasks.launch {
            refreshJob?.join()
            runAction(stamp, family, clearOnError = false) {
                for (receiptId in unreadIds) {
                    if (stamp != generation) return@runAction
                    gateway.acknowledge(receiptId, true)
                }
                if (stamp == generation) load(stamp, family)
            }
        }
    }

    override fun onCleared() { clear(); super.onCleared() }
}

internal fun outgoingReceipt(item: FamilyLetter): String {
    val time = item.readAt?.atZone(java.time.ZoneId.systemDefault())
        ?.format(java.time.format.DateTimeFormatter.ofPattern(" HH:mm")).orEmpty()
    val count = item.receipts.count { it.second == "READ" }
    return when {
        count > 0 && count == item.receipts.size -> "✓✓ 已读$time"
        count > 0 -> "✓✓ " + count + "/" + item.receipts.size + " 已读$time"
        item.receipts.any { it.second == "RECEIVED" } -> "✓ 已送达"
        else -> "○ 未读"
    }
}
