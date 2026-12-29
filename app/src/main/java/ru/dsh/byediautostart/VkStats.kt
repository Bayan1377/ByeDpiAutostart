package ru.dsh.byediautostart

import android.content.Context
import android.os.SystemClock

/** Счётчик на вкладке «ВблоК». Хранятся только два числа. */
object VkStats {
    private const val BLOCKED = "blocked"
    private const val SKIPPED = "skipped"
    private val repeats = Repeats()

    private fun store(context: Context) = context.getSharedPreferences("vk_stats", Context.MODE_PRIVATE)

    fun blocked(context: Context) = store(context).getInt(BLOCKED, 0)
    fun skipped(context: Context) = store(context).getInt(SKIPPED, 0)

    /** Закрыт запрос к [server]. */
    fun onBlocked(context: Context, server: String) {
        if (repeats.isNew(server, SystemClock.elapsedRealtime())) add(context, BLOCKED)
    }

    fun onSkipped(context: Context) = add(context, SKIPPED)

    @Synchronized
    private fun add(context: Context, key: String) {
        val sp = store(context)
        sp.edit().putInt(key, sp.getInt(key, 0) + 1).apply()
    }
}

/** Один запрос телефон повторяет несколько раз подряд: считаем его за один. */
class Repeats(private val windowMs: Long = 5_000L) {
    private val seen = HashMap<String, Long>()

    @Synchronized
    fun isNew(key: String, now: Long): Boolean {
        seen.values.removeAll { now - it >= windowMs }
        return seen.putIfAbsent(key, now) == null
    }
}
