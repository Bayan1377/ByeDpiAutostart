package ru.dsh.byediautostart

/**
 * Чей «включён» в истории ещё без пары. Обрыв и новое подключение того же VPN — не новое включение,
 * а замена одного VPN другим закрывает прежнюю запись.
 */
class VpnJournal<P : Any> {
    private var provider: P? = null
    private var target: String? = null

    val isOpen: Boolean get() = provider != null

    /** Что записать, когда VPN поднялся: null — ничего, он уже записан. */
    fun started(vpn: P, pkg: String?): Started? {
        val previous = provider
        val previousTarget = target
        provider = vpn
        target = pkg
        return if (previous == vpn) null else Started(replaced = previous != null, previousTarget)
    }

    fun close() {
        provider = null
        target = null
    }

    /** [replaced] — сначала надо записать «выключен» для прежнего VPN и приложения [previousTarget]. */
    data class Started(val replaced: Boolean, val previousTarget: String?)
}

/** Кнопка-переключатель чужого VPN: второе нажатие, пока он гаснет, включило бы его обратно. */
class StopPress {
    private var pressedAt: Long? = null

    fun allow(now: Long): Boolean {
        if (pressedAt?.let { now - it < HOLD_MS } == true) return false
        pressedAt = now
        return true
    }

    /** VPN погас или его включают снова — следующий «стоп» опять нужен. */
    fun reset() {
        pressedAt = null
    }

    companion object {
        const val HOLD_MS = 10_000L
    }
}
