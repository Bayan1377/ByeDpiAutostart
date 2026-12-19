package ru.dsh.byediautostart

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEvent(
    val time: Long,
    val action: String,
    val reason: String,
    val packageName: String?,
    val profileName: String?,
)

/** Локальная история вкл/выкл VPN, последние 500 событий. */
object HistoryStore {
    private const val KEY = "history_json"
    private const val MAX = 500
    private const val PREFS = "byedpi_autostart"
    private val lock = Any()

    fun record(
        context: Context,
        action: String,
        reason: String,
        packageName: String? = null,
        profileName: String? = null,
    ) {
        val app = context.applicationContext
        synchronized(lock) {
            val list = all(app).toMutableList()
            list.add(
                0,
                HistoryEvent(
                    time = System.currentTimeMillis(),
                    action = action,
                    reason = reason,
                    packageName = packageName,
                    profileName = profileName,
                ),
            )
            while (list.size > MAX) list.removeAt(list.size - 1)
            save(app, list)
        }
    }

    fun all(context: Context): List<HistoryEvent> {
        val app = context.applicationContext
        return try {
            val raw = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            if (raw.isNullOrBlank()) return emptyList()
            val arr = JSONArray(raw)
            val list = mutableListOf<HistoryEvent>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += HistoryEvent(
                    time = o.optLong("time", 0L),
                    action = o.optString("action", ""),
                    reason = o.optString("reason", ""),
                    packageName = o.optString("packageName").takeIf { it.isNotBlank() && it != "null" },
                    profileName = o.optString("profileName").takeIf { it.isNotBlank() && it != "null" },
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(context: Context, list: List<HistoryEvent>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject()
                    .put("time", e.time)
                    .put("action", e.action)
                    .put("reason", e.reason)
                    .put("packageName", e.packageName ?: JSONObject.NULL)
                    .put("profileName", e.profileName ?: JSONObject.NULL),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    fun clear(context: Context) {
        synchronized(lock) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY).apply()
        }
    }
}
