package ru.dsh.byediautostart

import android.content.Context
import android.os.Handler
import android.os.Looper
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
        if (opened == PACKAGE) {
            seenAt = SystemClock.elapsedRealtime()
            startIfFree(context) // сразу: реклама запрашивается вместе с роликом
        }
        if (opened == PACKAGE || VkAdFilterService.running) schedule(300L)
    }

    fun onScreenOff(context: Context) {
        main.removeCallbacks(check)
        VkAdFilterService.stop(context)
    }

    /** Переключатель изменили. */
    fun reload(context: Context) {
        if (Prefs(context).vkNoAds) schedule(0L) else onScreenOff(context)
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
        if (AutomationController.isTargetActive() || VpnMonitor(context).isVpnUp()) return
        VkAdFilterService.start(context)
    }
}
