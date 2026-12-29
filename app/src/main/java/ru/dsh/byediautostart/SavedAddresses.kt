package ru.dsh.byediautostart

/**
 * Адреса с временем последней встречи: «1.2.3.4|время». Давно не встречавшиеся забываем —
 * их могли отдать другому сайту. Без Android API.
 */
object SavedAddresses {
    private const val KEEP_MS = 7 * 24 * 3_600_000L
    private const val MAX = 64

    /** Записи версий до 3.8.0 — без времени: считаем, что видели их сейчас. Как и записи из будущего. */
    private fun read(saved: Set<String>, now: Long): Map<String, Long> = saved.associate {
        it.substringBefore('|') to (it.substringAfter('|', "").toLongOrNull() ?: now).coerceAtMost(now)
    }.filterValues { now - it < KEEP_MS }

    fun addresses(saved: Set<String>, now: Long): Set<String> = read(saved, now).keys

    fun merge(saved: Set<String>, fresh: Set<String>, now: Long): Set<String> =
        (read(saved, now) + fresh.associateWith { now }).entries
            .sortedByDescending { it.value }.take(MAX).map { "${it.key}|${it.value}" }.toSet()
}
