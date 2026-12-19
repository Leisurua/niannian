package org.example.niannian.feature.conversation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

interface ConversationToolsGateway {
    suspend fun call(path: String, method: String = "GET", body: JSONObject? = null, version: Long? = null, reason: String? = null): JSONObject
}

data class ConversationToolsState(val family: String = "", val owner: String = "", val busy: Boolean = false,
    val version: Long = 1, val timezone: String = "Asia/Shanghai", val start: String = "08:00", val end: String = "20:00",
    val quietStart: String = "", val quietEnd: String = "", val cap: Int = 0, val confirmed: Boolean = false,
    val paused: String = "", val loaded: Boolean = false, val message: String = "", val summary: String = "")

data class WeeklyBadge(val icon: String, val label: String)
data class WeeklyDayPoint(val date: String, val turns: Int, val sessions: Int, val activeSeconds: Int)
data class WeeklySlotPoint(val key: String, val label: String, val range: String, val turns: Int)
data class WeeklyTopicItem(val topic: String, val sessions: Int)
data class WeeklyReminderSummary(val total: Int, val done: Int, val later: Int, val skipped: Int, val pending: Int, val noResponse: Int)
data class WeeklyReportData(
    val periodLabel: String,
    val headline: String,
    val badges: List<WeeklyBadge>,
    val sessions: Int,
    val turns: Int,
    val activeSeconds: Int,
    val nightTurns: Int,
    val simulatedTurns: Int,
    val sessionsDelta: Int?,
    val turnsDelta: Int?,
    val activeSecondsDelta: Int?,
    val days: List<WeeklyDayPoint>,
    val peakDate: String?,
    val timeSlots: List<WeeklySlotPoint>,
    val emotions: List<Pair<String, Int>>,
    val repeatedTopics: List<WeeklyTopicItem>,
    val reminders: WeeklyReminderSummary?,
    val attentionTotal: Int,
    val notice: String,
    val missingData: List<String>,
    val methodology: String,
    val rawText: String,
)

fun parseWeeklyReport(json: JSONObject): WeeklyReportData {
    val current = json.optJSONObject("current") ?: JSONObject()
    val period = current.optJSONObject("period") ?: JSONObject()
    val interaction = current.optJSONObject("interaction") ?: JSONObject()
    val comparison = json.optJSONObject("comparison") ?: JSONObject()
    val highlights = json.optJSONObject("highlights") ?: JSONObject()
    val start = period.optString("start", "")
    val endExclusive = period.optString("end_exclusive", "")
    val endInclusive = runCatching {
        if (endExclusive.isNotBlank()) java.time.LocalDate.parse(endExclusive).minusDays(1).toString() else ""
    }.getOrDefault(endExclusive)
    val periodLabel = if (start.isNotBlank() && endInclusive.isNotBlank()) "$start ~ $endInclusive" else start

    val daysArray = interaction.optJSONArray("days")
    val days = buildList {
        if (daysArray != null) {
            for (i in 0 until daysArray.length()) {
                val item = daysArray.optJSONObject(i) ?: continue
                add(WeeklyDayPoint(
                    date = item.optString("date", ""),
                    turns = item.optInt("turns", 0),
                    sessions = item.optInt("sessions", 0),
                    activeSeconds = item.optInt("active_seconds", 0),
                ))
            }
        }
    }

    val badgesArray = highlights.optJSONArray("badges")
    val badges = buildList {
        if (badgesArray != null) {
            for (i in 0 until badgesArray.length()) {
                val item = badgesArray.optJSONObject(i) ?: continue
                add(WeeklyBadge(item.optString("icon", "✨"), item.optString("label", "")))
            }
        }
    }

    val slotsArray = highlights.optJSONArray("time_slots")
    val timeSlots = if (slotsArray != null && slotsArray.length() > 0) {
        buildList {
            for (i in 0 until slotsArray.length()) {
                val item = slotsArray.optJSONObject(i) ?: continue
                add(WeeklySlotPoint(
                    key = item.optString("key", ""),
                    label = item.optString("label", ""),
                    range = item.optString("range", ""),
                    turns = item.optInt("turns", 0),
                ))
            }
        }
    } else {
        val hoursArray = interaction.optJSONArray("hourly_turns")
        val hours = IntArray(24) { idx -> hoursArray?.optInt(idx, 0) ?: 0 }
        listOf(
            WeeklySlotPoint("morning", "上午", "06-12", (6..11).sumOf { hours[it] }),
            WeeklySlotPoint("afternoon", "下午", "12-18", (12..17).sumOf { hours[it] }),
            WeeklySlotPoint("evening", "晚间", "18-22", (18..21).sumOf { hours[it] }),
            WeeklySlotPoint("night", "夜间", "22-06", (22..23).sumOf { hours[it] } + (0..5).sumOf { hours[it] }),
        )
    }

    val emotionsObj = interaction.optJSONObject("emotions")
    val emotions = buildList {
        if (emotionsObj != null) {
            val keys = emotionsObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = emotionsObj.optInt(key, 0)
                if (value > 0) add(key to value)
            }
        }
    }.sortedByDescending { it.second }

    val topicsArray = interaction.optJSONArray("repeated_topics")
    val repeatedTopics = buildList {
        if (topicsArray != null) {
            for (i in 0 until topicsArray.length()) {
                val item = topicsArray.optJSONObject(i) ?: continue
                add(WeeklyTopicItem(item.optString("topic", ""), item.optInt("sessions", 0)))
            }
        }
    }

    val remObj = current.optJSONObject("reminders")
    val reminders = remObj?.let {
        val fb = it.optJSONObject("feedback") ?: JSONObject()
        WeeklyReminderSummary(
            total = it.optInt("total", 0),
            done = fb.optInt("DONE", 0),
            later = fb.optInt("LATER", 0),
            skipped = fb.optInt("SKIPPED", 0),
            pending = fb.optInt("PENDING", 0),
            noResponse = fb.optInt("NO_RESPONSE", 0),
        )
    }

    val missingArray = current.optJSONArray("missing_data")
    val missingData = buildList {
        if (missingArray != null) {
            for (i in 0 until missingArray.length()) {
                val line = missingArray.optString(i, "")
                if (line.isNotBlank()) add(line)
            }
        }
    }

    val peakDate = highlights.optJSONObject("peak_day")?.optString("date", "")?.ifBlank { null }
        ?: days.filter { it.turns > 0 }.maxByOrNull { it.turns }?.date
    val rawText = json.optString("text", "")
    val headline = highlights.optString("headline", "").ifBlank { rawText.lineSequence().firstOrNull().orEmpty() }

    return WeeklyReportData(
        periodLabel = periodLabel,
        headline = headline,
        badges = badges,
        sessions = interaction.optInt("sessions", 0),
        turns = interaction.optInt("turns", 0),
        activeSeconds = interaction.optInt("active_seconds", 0),
        nightTurns = interaction.optInt("night_turns", 0),
        simulatedTurns = interaction.optInt("simulated_turns", 0),
        sessionsDelta = if (comparison.has("sessions_delta") && !comparison.isNull("sessions_delta")) comparison.optInt("sessions_delta") else null,
        turnsDelta = if (comparison.has("turns_delta") && !comparison.isNull("turns_delta")) comparison.optInt("turns_delta") else null,
        activeSecondsDelta = if (comparison.has("active_seconds_delta") && !comparison.isNull("active_seconds_delta")) comparison.optInt("active_seconds_delta") else null,
        days = days,
        peakDate = peakDate,
        timeSlots = timeSlots,
        emotions = emotions,
        repeatedTopics = repeatedTopics,
        reminders = reminders,
        attentionTotal = current.optJSONObject("attention")?.optInt("total", 0) ?: 0,
        notice = current.optString("notice", ""),
        missingData = missingData,
        methodology = current.optString("methodology", ""),
        rawText = rawText,
    )
}

class ConversationToolsModel(private val gateway: ConversationToolsGateway, private val scope: CoroutineScope? = null) : ViewModel() {
    suspend fun weeklyReport(family: String, owner: String, week: String, reason: String?): String =
        gateway.call("/v1/reports/weekly?family_id=$family&owner_user_id=$owner&week_start=$week&timezone=Asia%2FShanghai",
            reason = reason).getString("text")
    suspend fun weeklyReportData(family: String, owner: String, week: String, reason: String?): WeeklyReportData =
        parseWeeklyReport(gateway.call("/v1/reports/weekly?family_id=$family&owner_user_id=$owner&week_start=$week&timezone=Asia%2FShanghai",
            reason = reason))
    suspend fun deleteStatistics(family: String) { gateway.call("/v1/reports/data?family_id=$family", "DELETE") }
    private val current = MutableStateFlow(ConversationToolsState())
    val state = current.asStateFlow()
    private var generation = 0
    private var summaryPending = false
    private var job: Job? = null
    private var expiry: Job? = null
    private val tasks get() = scope ?: viewModelScope
    fun clear() { generation++; summaryPending = false; job?.cancel(); expiry?.cancel(); current.value = ConversationToolsState() }
    fun bind(family: String, owner: String) {
        if (current.value.family == family && current.value.owner == owner) return
        clear(); current.value = ConversationToolsState(family = family, owner = owner)
    }
    private fun path() = "/v1/families/${current.value.family}/proactive-preferences/${current.value.owner}"
    private fun action(readSummary: Boolean = false, block: suspend () -> Unit) {
        if (current.value.busy || current.value.owner.isEmpty()) return
        expiry?.cancel()
        summaryPending = readSummary
        val stamp = generation
        current.value = current.value.copy(busy = true, summary = "", message = "")
        job = tasks.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (generation == stamp) current.value = current.value.copy(summary = "", loaded = false,
                message = "未完成。请检查网络、授权和设置版本后重新读取；离线不展示摘要或提交暂停。") }
            finally {
                if (generation == stamp) {
                    summaryPending = false
                    current.value = current.value.copy(busy = false)
                }
            }
        }
    }
    private fun apply(value: JSONObject) {
        current.value = current.value.copy(version = value.getLong("version"), timezone = value.getString("timezone"),
            start = value.getString("window_start").take(5), end = value.getString("window_end").take(5),
            quietStart = if (value.isNull("quiet_start")) "" else value.getString("quiet_start").take(5),
            quietEnd = if (value.isNull("quiet_end")) "" else value.getString("quiet_end").take(5),
            cap = value.getInt("daily_cap"), confirmed = value.getBoolean("confirmed"),
            paused = if (value.isNull("paused_on")) "" else value.getString("paused_on"), loaded = true)
    }
    fun refreshPreferences() { if (current.value.summary.isBlank()) refresh() }
    fun refresh() = action { val stamp = generation; val result = gateway.call(path()); if (stamp == generation) apply(result) }
    fun propose(zone: String, start: String, end: String, quietStart: String, quietEnd: String, cap: String) = action {
        val stamp = generation
        val body = JSONObject().put("timezone", zone).put("window_start", start).put("window_end", end)
            .put("quiet_start", quietStart.ifBlank { null } ?: JSONObject.NULL).put("quiet_end", quietEnd.ifBlank { null } ?: JSONObject.NULL)
            .put("daily_cap", cap.toInt())
        val result = gateway.call(path(), "PUT", body, current.value.version)
        if (stamp == generation) { apply(result); current.value = current.value.copy(message = "设置已提出，等待长辈本人确认。") }
    }
    fun confirm() = action {
        val stamp = generation
        val result = gateway.call(path() + "/confirm", "POST", JSONObject().put("version", current.value.version))
        if (stamp == generation) apply(result)
    }
    fun pause() = setPaused(true)

    fun setPaused(paused: Boolean) = action {
        val stamp = generation
        val result = gateway.call(path() + "/pause-today", "POST", JSONObject().apply {
            if (!paused) put("paused", false)
        })
        if (stamp == generation) {
            apply(result)
            val applied = current.value.paused.isNotBlank()
            current.value = current.value.copy(message = when {
                applied -> "今天已减少主动互动，必要提醒和紧急联系仍可用。"
                else -> "已恢复按已确认的时段主动陪伴。"
            })
        }
    }
    fun summary(id: String, reason: String?, request: Boolean = false) = action(readSummary = true) {
        require(UUID.fromString(id).toString() == id)
        require(reason == null || reason in listOf("FAMILY_CHECK_IN", "FOLLOW_UP"))
        val stamp = generation
        if (request) gateway.call("/v1/conversations/$id/summary", "POST", reason = reason)
        val result = gateway.call("/v1/conversations/$id", reason = reason)
        showSummary(stamp, result)
    }
    fun summary(reason: String) = action(readSummary = true) {
        require(reason in listOf("FAMILY_CHECK_IN", "FOLLOW_UP"))
        val stamp = generation
        val (family, owner) = current.value
        val result = gateway.call("/v1/families/$family/members/$owner/latest-conversation-summary", reason = reason)
        showSummary(stamp, result)
    }
    fun dismissSummary() {
        expiry?.cancel()
        if (summaryPending) {
            generation++
            summaryPending = false
            job?.cancel()
            current.value = current.value.copy(busy = false)
        }
        current.value = current.value.copy(summary = "")
    }

    private fun showSummary(stamp: Int, result: JSONObject) {
        if (stamp != generation) return
        require(result.getString("family_id") == current.value.family && result.getString("owner_user_id") == current.value.owner)
        val content = if (result.optString("summary_status") == "READY" && !result.isNull("summary")) result.optString("summary") else ""
        require(content.length <= 1000)
        current.value = current.value.copy(summary = content, message = if (content.isEmpty()) "这次还没有可回顾的摘要；可能正在生成、已过期或尚未授权。" else "这是脱敏的固定主题回顾。访问已记录；不会展示逐字稿。")
        expiry?.cancel()
        expiry = tasks.launch { delay(5000); if (stamp == generation) current.value = current.value.copy(summary = "",
            message = "摘要已隐藏。再次查看会重新检查当前授权并记录访问。") }
    }
    override fun onCleared() { clear(); super.onCleared() }
}
