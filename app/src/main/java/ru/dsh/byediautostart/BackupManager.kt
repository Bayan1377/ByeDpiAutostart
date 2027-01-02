package ru.dsh.byediautostart

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONException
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
            // Служебное (скачанные файлы, время проверок) на другом телефоне не нужно.
            val known = try {
                convert(key, if (value is Set<*>) value.toList() else value) != null
            } catch (e: IllegalArgumentException) {
                false
            }
            if (!known) return@forEach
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
        // Сначала проверяем всё целиком: испорченная копия не должна стереть нынешние настройки.
        val values = LinkedHashMap<String, Any>()
        prefs.keys().forEach { key ->
            val raw = prefs.get(key)
            val plain = if (raw is JSONArray) List(raw.length()) { raw.opt(it) } else raw
            convert(key, plain)?.let { values[key] = it }
            try {
                when (key) {
                    "profiles_json", "schedule_rules_json", HistoryStore.KEY -> JSONArray(raw as String)
                    "per_app_delays" -> JSONObject(raw as String)
                }
            } catch (e: JSONException) {
                throw IllegalArgumentException("Копия повреждена: настройка «$key»")
            }
        }
        if (values.isEmpty()) throw IllegalArgumentException("В файле нет настроек")
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Стратегия в ByeByeDPI от копии не меняется: помним здешнюю и то, что её нужно вернуть.
        val old = Prefs(context)
        val routed = old.videoRouted
        val strategy = old.videoStrategy
        val edit = sp.edit().clear()
        values.forEach { (key, value) ->
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Long -> edit.putLong(key, value)
                is String -> edit.putString(key, value)
                is Set<*> -> edit.putStringSet(key, value.map { it.toString() }.toSet())
            }
        }
        if (strategy.isNotEmpty()) edit.putString("video_strategy", strategy)
        edit.putBoolean("video_routed", routed)
        edit.apply()
        val p = Prefs(context)
        ThemeManager.apply(p)
        ProfileStore.moveBrowserToList(context, p)
        ProfileStore.load(context, p)
        AutomationController.reloadMode()
        QuietVideoService.reload()
        VkAdFilter.reload(context)
        VideoServers.reload(context)
        if (p.enabled) WatchdogService.start(context) else WatchdogService.stop(context)
        ScheduleManager.reschedule(context)
        RebootReminder.check(context)
        AutomationWidgetProvider.updateAll(context)
        TileHelper.requestUpdate(context)
        return values.size
    }

    private val BOOLEANS = setOf(
        "enabled", "dark_theme", "ring_animation", "quiet_video", "vk_no_ads", "vk_skip_ads", "vk_close_note", "video_fix",
        // browser_vpn и browser_package бывают только в копиях версии 3.10.
        "browsers_in_list", "browser_vpn", "defaults_initialized",
        "screen_off_keep_vpn", "schedule_enabled", "wallpaper_background",
    )
    private val LONGS = setOf("shutdown_delay_ms", "reboot_limit_gb")
    private val SETS = setOf("targets", "vpn_targets")
    private val STRINGS = setOf(
        "theme_style", "video_strategy", "browser_package", "vpn_mode", "custom_vpn_package", "per_app_delays", "active_profile_id",
        "profiles_json", "schedule_rules_json", HistoryStore.KEY,
    )

    /**
     * Значение настройки в нужном типе; null — такую не переносим (служебная или незнакомая).
     * Не тот тип — ошибка: иначе приложение падало бы при каждом запуске.
     */
    internal fun convert(key: String, value: Any?): Any? {
        val result: Any? = when (key) {
            in BOOLEANS -> value as? Boolean
            in LONGS -> (value as? Number)?.toLong()
            in SETS -> (value as? List<*>)?.takeIf { list -> list.all { it is String } }?.map { it as String }?.toSet()
            in STRINGS -> value as? String
            else -> return if (key.startsWith("widget_cfg_")) value as? String else null
        }
        return result ?: throw IllegalArgumentException("Копия повреждена: настройка «$key»")
    }
}
