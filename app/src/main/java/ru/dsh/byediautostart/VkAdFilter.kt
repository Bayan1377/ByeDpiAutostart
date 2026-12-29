package ru.dsh.byediautostart

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

/**
 * Включает фильтр рекламы, пока VK Видео на экране. VPN в Android один, поэтому ByeByeDPI и другие VPN важнее:
 * при них фильтр ждёт. Всё на главном потоке.
 */
object VkAdFilter {
    const val PACKAGE = "com.vk.vkvideo"
    private const val LEAVE_MS = 3_000L
    private const val POLL_MS = 1_500L
    /** Пока идёт реклама, ждём кнопку «Пропустить». */
    private const val AD_POLL_MS = 300L

    private val main = Handler(Looper.getMainLooper())
    private val check = Runnable { check() }
    private var seenAt = 0L
    private var pending = false

    /** До этого времени VK Видео ещё может показаться: окна только что менялись. */
    private var lookUntil = 0L

    /** Приложение, открытое после VK Видео: как только оно видно, а VK Видео нет, VPN больше не нужен. */
    private var next: String? = null

    /** Событие об окнах: [opened] — приложение, которое только что открылось. */
    fun onWindows(watcher: AppWatcherService, opened: String?) {
        if (!VkAdFilterService.running && !Prefs(watcher).vkNoAds) return
        if (opened != null) next = opened.takeIf { it != PACKAGE }
        if (opened == PACKAGE) {
            seenAt = SystemClock.elapsedRealtime()
            startIfFree(watcher) // сразу: реклама запрашивается вместе с роликом
        } else if (opened != null && VkAdFilterService.running) {
            // Уже видно другое приложение: освобождаем VPN сразу, его может ждать YouTube через ByeByeDPI.
            if (left(watcher.visiblePackages())) {
                cancel()
                VkAdFilterService.stop(watcher)
                return
            }
        }
        // VK Видео могли развернуть из маленького окна: события «открыто приложение» тогда нет, смотрим сами.
        if (!VkAdFilterService.running) lookUntil = SystemClock.elapsedRealtime() + LEAVE_MS
        if (opened == PACKAGE || VkAdFilterService.running || !pending) schedule(300L)
    }

    /** Что сейчас с фильтром — строка для вкладки «ВблоК». */
    fun status(context: Context, otherVpn: Boolean): Int = when {
        !AppWatcherService.isOperational(context) -> R.string.vk_ads_state_no_watcher
        VkAdFilterService.noConsent -> R.string.vk_ads_no_access
        VkAdFilterService.running -> R.string.vk_ads_state_on
        Prefs(context).let { it.enabled && PACKAGE in it.targetsForMode() } -> R.string.vk_ads_state_target
        otherVpn -> R.string.vk_ads_state_other_vpn
        else -> R.string.vk_ads_state_ready
    }

    fun onScreenOff(context: Context) {
        cancel()
        VkAdFilterService.stop(context)
    }

    /** Переключатель изменили или экран разблокировали. */
    fun reload(context: Context) {
        if (!Prefs(context).vkNoAds) {
            onScreenOff(context)
            return
        }
        AdServers.prepare(context)
        seenAt = SystemClock.elapsedRealtime() // сразу после разблокировки окон ещё не видно
        schedule(0L)
    }

    private fun left(apps: List<String>) = next in apps && PACKAGE !in apps

    private fun cancel() {
        main.removeCallbacks(check)
        pending = false
    }

    private fun schedule(delay: Long) {
        cancel()
        pending = true
        main.postDelayed(check, delay)
    }

    private fun check() {
        pending = false
        val watcher = AppWatcherService.instance
        if (watcher != null && !(Prefs(watcher).vkNoAds && isScreenOn(watcher))) {
            VkAdFilterService.stop(watcher)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val apps = watcher?.visiblePackages().orEmpty()
        val visible = PACKAGE in apps
        var ad = false
        if (visible) seenAt = now
        when {
            visible -> {
                startIfFree(watcher!!)
                ad = VkScreen.scan(watcher)
            }
            // Во время анимации окон не видно, поэтому выключаем не сразу.
            left(apps) || now - seenAt >= LEAVE_MS -> {
                watcher?.let { VkAdFilterService.stop(it) }
                if (now < lookUntil) schedule(1_000L)
                return
            }
        }
        schedule(if (ad) AD_POLL_MS else POLL_MS)
    }

    private fun isScreenOn(context: Context) = context.getSystemService(PowerManager::class.java).isInteractive

    private fun startIfFree(context: Context) {
        if (VkAdFilterService.running || VkAdFilterService.noConsent || !Prefs(context).vkNoAds) return
        if (SystemClock.elapsedRealtime() - VkAdFilterService.revokedAt < VkAdFilterService.REVOKE_PAUSE_MS) return
        if (!isScreenOn(context)) return
        if (AutomationController.isTargetActive() || VpnMonitor(context).isVpnUp()) return
        VkAdFilterService.start(context)
    }
}
