package ru.dsh.byediautostart

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * «Напоминать о перезагрузке»: по сроку смотрит занятую подкачку и сообщает, сколько занято, а с порога предлагает
 * перезагрузить телефон. Свободная ОЗУ за недели почти не меняется, а подкачка растёт. От автоматизации не зависит.
 */
object RebootReminder {
    val LIMITS = listOf(0, 4, 6, 8)
    private const val DAY_MS = 24 * 60 * 60_000L
    private const val FIRST_DAYS = 7
    private const val TAG = "RebootReminder"

    /** Проверяет, если срок подошёл, и ставит таймер на следующий раз. */
    fun check(context: Context) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        val limit = prefs.rebootLimitGb
        if (limit == 0) {
            app.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(app))
            return
        }
        val now = SystemClock.elapsedRealtime() // время с загрузки телефона, сон тоже считается
        val boot = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0).toLong()
        if (prefs.rebootBoot != boot) prefs.startReboot(boot, FIRST_DAYS * DAY_MS)
        if (now >= prefs.rebootDue) {
            val used = usedGb()
            val reached = prefs.rebootReached || (used != null && used >= limit)
            val days = if (used == null) 1 else nextDays(used, reached)
            prefs.saveReboot(now + days * DAY_MS, reached)
            if (used != null) {
                Notifications.memory(app, title(used, reached), message(used, limit, reached, date(prefs.rebootDue)))
            }
        }
        schedule(app, prefs.rebootDue)
    }

    /** Порог выбрали заново: отсчёт от включения телефона, прежнее «пора» забываем. */
    fun setLimit(context: Context, gb: Int) {
        val prefs = Prefs(context)
        prefs.rebootLimitGb = gb
        prefs.startReboot(-1, 0)
        Notifications.cancel(context, Notifications.ID_MEMORY)
        check(context)
    }

    /** Телефон ради этого не будим: проверка дождётся, пока он проснётся сам. */
    private fun schedule(context: Context, due: Long) {
        try {
            context.getSystemService(AlarmManager::class.java)
                ?.setWindow(AlarmManager.ELAPSED_REALTIME, due, DAY_MS / 24, alarmIntent(context))
        } catch (e: Exception) {
            // Проверка всё равно пройдёт при следующем запуске программы.
            Log.w(TAG, "таймер не поставлен", e)
        }
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        -41, // положительные номера заняты кнопками виджетов
        Intent(context, RebootReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** null — телефон не показывает подкачку. */
    fun usedGb(): Double? = try {
        parseUsedGb(File("/proc/meminfo").readText())
    } catch (e: Exception) {
        Log.w(TAG, "подкачку не узнать", e)
        null
    }

    /** Сразу до десятых: с порогом сравниваем то же число, которое показываем. */
    internal fun parseUsedGb(meminfo: String): Double? {
        fun kb(name: String) = Regex("$name:\\s+(\\d+)").find(meminfo)?.groupValues?.get(1)?.toLong()
        val total = kb("SwapTotal") ?: return null
        val free = kb("SwapFree") ?: return null
        return if (total == 0L) null else Math.round((total - free) / 1024.0 / 1024 * 10) / 10.0
    }

    /** Подкачка заполняется примерно за две недели: чем её больше, тем чаще смотрим. С порога — каждый день до перезагрузки. */
    internal fun nextDays(usedGb: Double, reached: Boolean): Int = if (reached) 1 else if (usedGb > 3) 5 else FIRST_DAYS

    internal fun title(usedGb: Double, reached: Boolean): String =
        if (reached) "Пора перезагрузить телефон" else usedTitle(usedGb)

    /** Строка на главном экране. */
    internal fun usedTitle(usedGb: Double?): String =
        if (usedGb == null) "Память: нет данных" else "Память: занято ${gb(usedGb)}"

    /** Подпись под ней. Порог могли пройти и между проверками. */
    internal fun summary(usedGb: Double?, limitGb: Int, reached: Boolean, next: String): String = when {
        limitGb == 0 -> "Напоминание о перезагрузке выключено"
        usedGb != null && usedGb >= limitGb -> "Порог $limitGb ГБ достигнут · пора перезагрузить телефон"
        reached -> "Порог $limitGb ГБ уже был достигнут · пора перезагрузить телефон"
        usedGb == null -> "Телефон не показывает, сколько занято"
        else -> "Порог $limitGb ГБ · проверка ${next.replace(' ', '\u00A0')}" // дату по строкам не рвём
    }

    internal fun message(usedGb: Double, limitGb: Int, reached: Boolean, next: String): String = when {
        !reached -> "Порог $limitGb ГБ не достигнут, перезагрузка не нужна. Следующая проверка $next."
        // Память освободилась, но телефон не перезагружали.
        usedGb < limitGb -> "Порог $limitGb ГБ уже был достигнут, сейчас занято ${gb(usedGb)}. Перезагрузите телефон, когда будет удобно."
        else -> "Занято ${gb(usedGb)}, порог $limitGb ГБ. Перезагрузите телефон, когда будет удобно."
    }

    fun gb(value: Double): String = "%.1f ГБ".format(Locale.forLanguageTag("ru"), value)

    /** Срок хранится как время с загрузки телефона; здесь — обычная дата. */
    fun date(due: Long): String = SimpleDateFormat("d MMMM", Locale.forLanguageTag("ru"))
        .format(Date(System.currentTimeMillis() - SystemClock.elapsedRealtime() + due))
}

class RebootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context != null) RebootReminder.check(context)
    }
}
