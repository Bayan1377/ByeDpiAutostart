package ru.dsh.byediautostart

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

data class ScheduleRule(
    val id: String,
    val daysMask: Int,
    val startMinute: Int,
    val endMinute: Int,
    val profileId: String,
)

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
        if (prefs.activeProfileId != p.id) {
            ProfileStore.applyProfile(prefs, p)
            AutomationController.reloadMode()
            AutomationWidgetProvider.updateAll(app)
        }
        scheduleNextAlarm(app)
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

    fun nextBoundary(rules: List<ScheduleRule>, now: Long): Long? {
        if (rules.isEmpty()) return null
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        var best: Long? = null
        for (rule in rules) {
            if (rule.daysMask == 0) continue
            for (offset in 0..8) {
                val day = Calendar.getInstance().apply {
                    timeInMillis = now
                    add(Calendar.DAY_OF_YEAR, offset)
                }
                val dow = day.get(Calendar.DAY_OF_WEEK).let { if (it == Calendar.SUNDAY) 7 else it - 1 }
                val bit = 1 shl (dow - 1)
                if ((rule.daysMask and bit) != 0) {
                    val start = Calendar.getInstance().apply {
                        timeInMillis = day.timeInMillis
                        set(Calendar.HOUR_OF_DAY, rule.startMinute / 60)
                        set(Calendar.MINUTE, rule.startMinute % 60)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    if (start > now + 1000 && (best == null || start < best!!)) best = start
                    if (rule.endMinute != rule.startMinute) {
                        val endDay = Calendar.getInstance().apply {
                            timeInMillis = day.timeInMillis
                            if (rule.endMinute <= rule.startMinute) add(Calendar.DAY_OF_YEAR, 1)
                            set(Calendar.HOUR_OF_DAY, rule.endMinute / 60)
                            set(Calendar.MINUTE, rule.endMinute % 60)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        val end = endDay.timeInMillis
                        if (end > now + 1000 && (best == null || end < best!!)) best = end
                    }
                }
            }
        }
        return best
    }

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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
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
        ScheduleManager.scheduleNextAlarm(context)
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
