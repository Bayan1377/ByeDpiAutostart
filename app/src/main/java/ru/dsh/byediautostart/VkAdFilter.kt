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

    private val main = Handler(Looper.getMainLooper())
    private val check = Runnable { check() }
    private var seenAt = 0L

    /** Событие об окнах: [opened] — приложение, которое только что открылось. */
    fun onWindows(context: Context, opened: String?) {
        if (!VkAdFilterService.running && !Prefs(context).vkNoAds) return
        if (opened == PACKAGE) {
            seenAt = SystemClock.elapsedRealtime()
            startIfFree(context) // сразу: реклама запрашивается вместе с роликом
        }
        if (opened == PACKAGE || VkAdFilterService.running) schedule(300L)
    }

    /** Что сейчас с фильтром — строка для карточки на главном экране. */
    fun status(context: Context, otherVpn: Boolean): Int = when {
        !AppWatcherService.isOperational(context) -> R.string.vk_ads_state_no_watcher
        VkAdFilterService.noConsent -> R.string.vk_ads_no_access
        VkAdFilterService.running -> R.string.vk_ads_state_on
        Prefs(context).let { it.enabled && PACKAGE in it.targetsForMode() } -> R.string.vk_ads_state_target
        otherVpn -> R.string.vk_ads_state_other_vpn
        else -> R.string.vk_ads_state_ready
    }

    fun onScreenOff(context: Context) {
        main.removeCallbacks(check)
        VkAdFilterService.stop(context)
    }

    /** Переключатель изменили. */
    fun reload(context: Context) {
        if (!Prefs(context).vkNoAds) {
            onScreenOff(context)
            return
        }
        seenAt = SystemClock.elapsedRealtime() // сразу после разблокировки окон ещё не видно
        schedule(0L)
    }

    private fun schedule(delay: Long) {
        main.removeCallbacks(check)
        main.postDelayed(check, delay)
    }

    private fun check() {
        val watcher = AppWatcherService.instance
        val now = SystemClock.elapsedRealtime()
        val visible = watcher != null && PACKAGE in watcher.visiblePackages()
        if (visible) seenAt = now
        when {
            visible -> {
                startIfFree(watcher!!)
                if (Prefs(watcher).vkNoAds) VkScreen.scan(watcher)
            }
            // Во время анимации окон не видно, поэтому выключаем не сразу.
            now - seenAt >= LEAVE_MS -> {
                watcher?.let { VkAdFilterService.stop(it) }
                return
            }
        }
        schedule(POLL_MS)
    }

    private fun startIfFree(context: Context) {
        if (VkAdFilterService.running || VkAdFilterService.noConsent || !Prefs(context).vkNoAds) return
        if (SystemClock.elapsedRealtime() - VkAdFilterService.revokedAt < VkAdFilterService.REVOKE_PAUSE_MS) return
        if (!context.getSystemService(PowerManager::class.java).isInteractive) return
        if (AutomationController.isTargetActive() || VpnMonitor(context).isVpnUp()) return
        VkAdFilterService.start(context)
    }
}
