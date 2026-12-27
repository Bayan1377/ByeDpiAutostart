package ru.dsh.byediautostart

/**
 * Подтверждение ухода из целевого приложения. Окно цели может быть видно и после ухода:
 * идёт анимация закрытия или приложение свёрнуто в PiP. Пока оно видно, проверку не бросаем.
 * Активное окно тоже отстаёт, поэтому «остались» — только если цель активна несколько раз подряд.
 */
class LeaveCheck {

    enum class Result { WAIT, STAYED, LEFT }

    private var hidden = 0
    private var visible = 0
    private var active = 0

    /** Сначала проверяем часто, а долгий PiP — реже, чтобы не тратить батарею. */
    val delayMs: Long
        get() = if (visible < FAST_CHECKS) 300L else 2_000L

    fun next(targetVisible: Boolean, targetActive: Boolean): Result {
        if (targetActive) {
            hidden = 0
            visible = 0
            return if (++active >= ACTIVE_CHECKS) Result.STAYED else Result.WAIT
        }
        active = 0
        if (targetVisible) {
            hidden = 0
            visible++
            return Result.WAIT
        }
        visible = 0
        return if (++hidden >= HIDDEN_CHECKS) Result.LEFT else Result.WAIT
    }

    /** Открылось что-то другое: прежние «цель активна» больше ничего не доказывают. */
    fun doubt() {
        active = 0
    }

    private companion object {
        const val FAST_CHECKS = 10
        const val ACTIVE_CHECKS = 5
        const val HIDDEN_CHECKS = 3
    }
}
