package ru.dsh.byediautostart

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ScheduleRule(
    val id: String,
    val daysMask: Int,
    val startMinute: Int,
    val endMinute: Int,
    val profileId: String,
) {
    /** Одной строкой — чтобы незаконченное правило пережило пересоздание экрана. */
    fun toDraft(): String = "$daysMask|$startMinute|$endMinute|$id|$profileId"

    companion object {
        fun fromDraft(text: String): ScheduleRule? {
            val parts = text.split('|', limit = 5)
            if (parts.size != 5) return null
            return ScheduleRule(
                id = parts[3],
                daysMask = parts[0].toIntOrNull() ?: return null,
                startMinute = parts[1].toIntOrNull() ?: return null,
                endMinute = parts[2].toIntOrNull() ?: return null,
                profileId = parts[4],
            )
        }
    }
}

object ScheduleManager {
    private const val KEY_RULES = "schedule_rules_json"
    private const val ACTION_ALARM = "ru.dsh.byediautostart.SCHEDULE_ALARM"
    private const val REQUEST_ALARM = 42001

    fun load(context: Context): MutableList<ScheduleRule> {
        val list = mutableListOf<ScheduleRule>()
        try {
            val raw = context.getSharedPreferences("byedpi_autostart", Context.MODE_PRIVATE)
                .getString(KEY_RULES, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list += ScheduleRule(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        daysMask = o.optInt("daysMask", 0),
                        startMinute = o.optInt("startMinute", 0),
                        endMinute = o.optInt("endMinute", 0),
                        profileId = o.optString("profileId", ProfileStore.DEFAULT_ID),
                    )
                }
            }
        } catch (e: Exception) {
            list.clear()
        }
        return list
    }

    fun save(context: Context, rules: List<ScheduleRule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("daysMask", r.daysMask)
                    .put("startMinute", r.startMinute)
                    .put("endMinute", r.endMinute)
                    .put("profileId", r.profileId),
            )
        }
        context.getSharedPreferences("byedpi_autostart", Context.MODE_PRIVATE)
            .edit().putString(KEY_RULES, arr.toString()).apply()
    }

    fun isActive(rule: ScheduleRule, dayOfWeek: Int, minute: Int): Boolean {
        val today = 1 shl (dayOfWeek - 1)
        val yesterday = 1 shl (((dayOfWeek + 5) % 7))
        return when {
            rule.daysMask == 0 -> false
            rule.startMinute == rule.endMinute -> (rule.daysMask and today) != 0
            rule.startMinute < rule.endMinute ->
                (rule.daysMask and today) != 0 && minute >= rule.startMinute && minute < rule.endMinute
            else -> ((rule.daysMask and today) != 0 && minute >= rule.startMinute) ||
                ((rule.daysMask and yesterday) != 0 && minute < rule.endMinute)
        }
    }

    fun matchingProfile(rules: List<ScheduleRule>, dayOfWeek: Int, minute: Int): String? =
        rules.firstOrNull { isActive(it, dayOfWeek, minute) }?.profileId

    /** Применяет правило на текущий момент; вне правил возвращает «Основной». */
    fun applyDue(context: Context) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        val rules = load(app)
        if (!prefs.scheduleEnabled || rules.isEmpty()) {
            cancelAlarm(app)
            return
        }
        val now = Calendar.getInstance()
        val day = now.get(Calendar.DAY_OF_WEEK).let { if (it == Calendar.SUNDAY) 7 else it - 1 }
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val wanted = matchingProfile(rules, day, minute) ?: ProfileStore.DEFAULT_ID
        val p = ProfileStore.get(app, prefs, wanted)
            ?: ProfileStore.get(app, prefs, ProfileStore.DEFAULT_ID)
        if (p == null) {
            scheduleNextAlarm(app)
            return
        }
        if (prefs.activeProfileId != p.id && !isManual(app, prefs, rules)) {
            // Правки, сделанные на открытом сейчас экране, остаются в прежнем профиле.
            ProfileStore.syncCurrent(app, prefs)
            ProfileStore.applyProfile(prefs, p)
            AutomationController.reloadMode(bySchedule = true)
            AutomationWidgetProvider.updateAll(app)
        }
        scheduleNextAlarm(app)
    }

    /** Действует ли ещё профиль, выбранный вручную. */
    fun isManual(context: Context, prefs: Prefs, rules: List<ScheduleRule> = load(context)): Boolean =
        prefs.scheduleEnabled && holdsManual(prefs.manualProfileUntil, rules, System.currentTimeMillis())

    /** Ручной выбор действует, пока ближайшее переключение — то же, что при выборе. Перевод часов его не продлит. */
    internal fun holdsManual(until: Long, rules: List<ScheduleRule>, now: Long): Boolean =
        until != 0L && nextBoundary(rules, now) == until

    /** Профиль выбрали вручную; возвращает, когда расписание снова переключит его, или null. */
    fun holdManual(context: Context, prefs: Prefs): Long? {
        val next = if (prefs.scheduleEnabled) nextBoundary(load(context), System.currentTimeMillis()) else null
        prefs.manualProfileUntil = next ?: 0L
        return next
    }

    fun label(millis: Long): String {
        val target = Calendar.getInstance().apply { timeInMillis = millis }
        val now = Calendar.getInstance()
        val sameDay = target.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            target.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        val time = SimpleDateFormat(if (sameDay) "HH:mm" else "dd.MM HH:mm", Locale.getDefault()).format(Date(millis))
        return if (sameDay) "сегодня $time" else time
    }

    fun reschedule(context: Context) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (prefs.scheduleEnabled) {
            applyDue(app)
        } else {
            cancelAlarm(app)
        }
    }

    /** Ближайшее начало или конец правила. Вчерашний день тоже важен: ночное правило кончается сегодня. */
    fun nextBoundary(rules: List<ScheduleRule>, now: Long): Long? = rules.flatMap { rule ->
        // Равное время — весь день, от полуночи до полуночи.
        val allDay = rule.startMinute == rule.endMinute
        val start = if (allDay) 0 else rule.startMinute
        val end = if (allDay) 0 else rule.endMinute
        (-1..8).flatMap { offset ->
            val day = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, offset)
            }
            val dow = day.get(Calendar.DAY_OF_WEEK).let { if (it == Calendar.SUNDAY) 7 else it - 1 }
            if ((rule.daysMask and (1 shl (dow - 1))) == 0) emptyList()
            else listOf(at(day, 0, start), at(day, if (end <= start) 1 else 0, end))
        }
    }.filter { it > now }.minOrNull()

    private fun at(day: Calendar, plusDays: Int, minute: Int): Long = (day.clone() as Calendar).apply {
        add(Calendar.DAY_OF_YEAR, plusDays)
        set(Calendar.HOUR_OF_DAY, minute / 60)
        set(Calendar.MINUTE, minute % 60)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun scheduleNextAlarm(context: Context) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        val rules = load(app)
        val am = app.getSystemService(AlarmManager::class.java)
        if (!prefs.scheduleEnabled || rules.isEmpty()) {
            cancelAlarm(app)
            return
        }
        val next = nextBoundary(rules, System.currentTimeMillis())
        if (next == null) {
            cancelAlarm(app)
            return
        }
        val pi = alarmIntent(app)
        try {
            if (am == null) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            }
        } catch (e: Exception) {
            // Будильник — оптимизация; при ошибке расписание всё равно применяется при запуске.
        }
    }

    private fun alarmIntent(context: Context): PendingIntent {
        val intent = Intent(context, ScheduleReceiver::class.java).setAction(ACTION_ALARM)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun cancelAlarm(context: Context) {
        val am = context.getApplicationContext().getSystemService(AlarmManager::class.java)
        am?.cancel(alarmIntent(context))
    }
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null) return
        ScheduleManager.applyDue(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null) return
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            ScheduleManager.reschedule(context)
            // Процесс мог запуститься раньше, чем система обновила номер загрузки.
            RebootReminder.check(context)
            // Кнопки уже стоящих виджетов должны вести в новую версию.
            AutomationWidgetProvider.updateAll(context)
            val prefs = Prefs(context)
            if (prefs.enabled) {
                WatchdogService.start(context)
                if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                    HealthMonitor.onPermissions(context, AppWatcherService.isOperational(context), true)
                }
            }
        }
    }
}
