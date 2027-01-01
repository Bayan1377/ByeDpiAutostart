package ru.dsh.byediautostart

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast

/**
 * Берёт обычную стратегию с главного экрана ByeByeDPI: отдать её другой программе он не умеет.
 * Читаем только поле стратегии и только пока этот экран открыт.
 */
object StrategyReader {
    private const val TAG = "StrategyReader"
    private const val FIELD = ":id/strategy_button_text"
    /** Экран уже открыт, но подпись на нём обновляется чуть позже; второй раз — для медленного телефона. */
    private val DELAYS_MS = longArrayOf(400L, 1_500L)
    /** Наша же команда обновляет этот экран: одну и ту же надпись не разбираем по кругу. */
    private const val SAME_MS = 10_000L

    private val handler = Handler(Looper.getMainLooper())
    private var lastText = ""
    private var lastAt = 0L

    /** [opened] — чей экран открылся; null — изменились окна, например закрылся выбор стратегии. */
    fun onWindows(watcher: AppWatcherService, opened: String?) {
        val pkg = opened ?: watcher.foregroundPackage ?: return
        if ("byedpi" !in pkg.lowercase()) return
        handler.removeCallbacksAndMessages(null)
        DELAYS_MS.forEach { handler.postDelayed({ read(watcher, pkg) }, it) }
    }

    private fun read(watcher: AppWatcherService, pkg: String) {
        val text = try {
            watcher.roots(pkg).firstNotNullOfOrNull { root ->
                root.findAccessibilityNodeInfosByViewId(pkg + FIELD).firstOrNull { it.isVisibleToUser }?.text
            }?.toString()?.trim()
        } catch (e: Exception) {
            null
        } ?: return
        val base = VideoRoute.base(text)
        if (!VideoRoute.isStrategy(base) || pkg != ByeDpiClient.findPackage(watcher)) return

        val prefs = Prefs(watcher)
        val changed = base != prefs.videoStrategy
        // Выключено и адреса нашего там нет: похожую добавку вписал сам пользователь, её не трогаем.
        val inPlace = !prefs.videoFix && !prefs.videoRouted || text == VideoRoute.strategy(base, if (prefs.videoFix) prefs.videoIp else "")
        if (!changed && inPlace) return
        val now = SystemClock.elapsedRealtime()
        if (text == lastText && now - lastAt < SAME_MS) return
        lastText = text
        lastAt = now

        Log.i(TAG, if (changed) "Новая обычная стратегия" else "В ByeByeDPI нет нашего адреса, возвращаю")
        prefs.videoStrategy = base
        if (inPlace) VideoServers.forget() else VideoServers.reload(watcher, force = true)
        if (!changed) return
        HistoryStore.record(watcher, watcher.getString(R.string.video_strategy), watcher.getString(R.string.video_strategy_taken))
        Toast.makeText(watcher, R.string.video_strategy_taken, Toast.LENGTH_SHORT).show()
    }
}
