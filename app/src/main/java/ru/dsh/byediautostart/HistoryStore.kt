package ru.dsh.byediautostart

import android.content.Context
import android.content.SharedPreferences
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
    const val KEY = "history_json"
    private const val MAX = 500
    private const val PREFS = "history"
    private const val SETTINGS_PREFS = "byedpi_autostart"
    private val lock = Any()

    /**
     * История лежит отдельно, чтобы не переписывать её при каждой смене настройки.
     * Из файла настроек её переносим: там она у версий до 2.9 и после импорта копии.
     */
    private fun sp(context: Context): SharedPreferences = synchronized(lock) {
        val own = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val settings = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
        settings.getString(KEY, null)?.let { old ->
            if (own.edit().putString(KEY, old).commit()) settings.edit().remove(KEY).apply()
        }
        own
    }

    fun raw(context: Context): String? = sp(context).getString(KEY, null)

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
            val raw = raw(app)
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
        sp(context).edit().putString(KEY, arr.toString()).apply()
    }

    fun clear(context: Context) {
        synchronized(lock) {
            sp(context).edit().remove(KEY).apply()
        }
    }
}
