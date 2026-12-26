package ru.dsh.byediautostart

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Экспорт/импорт всех настроек, профилей, расписания и истории в JSON. */
object BackupManager {
    private const val PREFS = "byedpi_autostart"
    private const val FORMAT = "byedpi-autostart-backup"
    private const val VERSION = 1

    fun exportTo(context: Context, uri: Uri): Int {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prefs = JSONObject()
        sp.all.forEach { (key, value) ->
            when (value) {
                is Set<*> -> prefs.put(key, JSONArray(value.map { it.toString() }))
                is Boolean, is Int, is Long, is Float, is Double, is String -> prefs.put(key, value)
            }
        }
        HistoryStore.raw(context)?.let { prefs.put(HistoryStore.KEY, it) }
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("createdAt", System.currentTimeMillis())
            .put("prefs", prefs)
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Не удалось открыть файл для записи")
        out.use { it.write(root.toString(2).toByteArray(Charsets.UTF_8)) }
        return prefs.length()
    }

    fun importFrom(context: Context, uri: Uri): Int {
        val text = context.contentResolver.openInputStream(uri)
            ?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalStateException("Не удалось открыть файл")
        val root = JSONObject(text)
        if (root.optString("format") != FORMAT) throw IllegalArgumentException("Это не резервная копия ByeDPI Автозапуск")
        if (root.optInt("version", 0) != VERSION) throw IllegalArgumentException("Неподдерживаемая версия резервной копии")
        val prefs = root.optJSONObject("prefs") ?: throw IllegalArgumentException("В файле нет настроек")
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val edit = sp.edit().clear()
        val keys = prefs.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val value = prefs.opt(key)) {
                is JSONArray -> {
                    val set = mutableSetOf<String>()
                    for (i in 0 until value.length()) set += value.optString(i, "")
                    edit.putStringSet(key, set)
                }
                is Boolean -> edit.putBoolean(key, value)
                // JSON не различает Int и Long, а getLong() на сохранённом Int роняет приложение.
                is Number ->
                    if (key == Prefs.KEY_CARD_TRANSPARENCY) edit.putInt(key, value.toInt())
                    else edit.putLong(key, value.toLong())
                is String -> edit.putString(key, value)
            }
        }
        edit.apply()
        val p = Prefs(context)
        ProfileStore.load(context, p)
        AutomationController.reloadMode()
        QuietVideoService.reload()
        VkAdFilter.reload(context)
        if (p.enabled) WatchdogService.start(context) else WatchdogService.stop(context)
        ScheduleManager.reschedule(context)
        AutomationWidgetProvider.updateAll(context)
        TileHelper.requestUpdate(context)
        return prefs.length()
    }
}
