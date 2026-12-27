package ru.dsh.byediautostart

/**
 * Следит, что выключаемый VPN действительно погас. Пока он ещё поднимается, «стоп» теряется,
 * поэтому ждём его появления и посылаем «стоп» снова. Без Android API — проверяется автотестами.
 *
 * [risingMs] — сколько ждём VPN, который начал подниматься.
 * [repeatable] — можно ли повторять «стоп»: у Happ Plus одна кнопка, повтор включил бы VPN обратно.
 */
class StopGuard(now: Long, up: Boolean, private val repeatable: Boolean, risingMs: Long = 10_000L) {

    enum class Step { WAIT, STOP, DONE }

    private var seenUp = up
    private var stopSentAt = now
    private var until = now + if (up) STOPPING_MS else risingMs

    fun next(now: Long, up: Boolean): Step {
        if (!up) return if (seenUp || now >= until) Step.DONE else Step.WAIT
        if (!seenUp) {
            seenUp = true
            until = now + STOPPING_MS
            stopSentAt = now
            return Step.STOP
        }
        if (now >= until) return Step.DONE
        if (!repeatable || now - stopSentAt < REPEAT_MS) return Step.WAIT
        stopSentAt = now
        return Step.STOP
    }

    companion object {
        /** Сколько добиваемся выключения уже поднятого. */
        private const val STOPPING_MS = 10_000L
        private const val REPEAT_MS = 2_000L
    }
}
