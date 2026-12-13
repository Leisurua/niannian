package org.example.niannian.feature.family

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

internal data class CountdownEvent(
    val id: String,
    val title: String,
    val targetDate: LocalDate,
    val pinned: Boolean,
) {
    fun daysFrom(today: LocalDate): Long = ChronoUnit.DAYS.between(today, targetDate)
}

internal class CountdownStore(context: Context, userId: String, familyId: String) {
    private val preferences = context.getSharedPreferences("family-countdowns", Context.MODE_PRIVATE)
    private val key = "${userId.length}:$userId:$familyId"

    var items by mutableStateOf(read())
        private set

    val featured get() = items.firstOrNull { it.pinned } ?: items.firstOrNull()

    fun add(title: String, date: LocalDate) {
        if (title.isBlank()) return
        save(items + CountdownEvent(UUID.randomUUID().toString(), title.trim(), date, items.isEmpty()))
    }

    fun pin(id: String) = save(items.map { it.copy(pinned = it.id == id) })

    fun delete(id: String) {
        val remaining = items.filterNot { it.id == id }
        save(if (remaining.none { it.pinned }) remaining.mapIndexed { index, event ->
            event.copy(pinned = index == 0)
        } else remaining)
    }

    private fun read(): List<CountdownEvent> {
        val rows = runCatching { JSONArray(preferences.getString(key, "[]")) }.getOrNull() ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            runCatching {
                val row = rows.getJSONObject(index)
                CountdownEvent(row.getString("id"), row.getString("title"),
                    LocalDate.parse(row.getString("targetDate")), row.getBoolean("pinned"))
            }.getOrNull()
        }
    }

    private fun save(events: List<CountdownEvent>) {
        val rows = JSONArray()
        events.forEach { event ->
            rows.put(JSONObject().put("id", event.id).put("title", event.title)
                .put("targetDate", event.targetDate.toString()).put("pinned", event.pinned))
        }
        preferences.edit().putString(key, rows.toString()).apply()
        items = events
    }
}
