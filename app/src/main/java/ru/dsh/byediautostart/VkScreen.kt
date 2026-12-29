package ru.dsh.byediautostart

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Что сейчас на экране VK Видео: реклама в ролике, надпись «Лучше без VPN», ошибка видео.
 * Смотрит только окна VK Видео и только при включённом «VK Видео без рекламы»; ничего не хранит.
 */
object VkScreen {
    private const val ERROR_MS = 4_500L
    private const val TAG = "VkAdFilter"
    private const val ID = "${VkAdFilter.PACKAGE}:id/"
    private val AD = listOf("video_ad_title", "video_ad_skip", "video_ad_progress_bar", "video_ad_pip_title")
    private val ERROR = listOf("error_button", "error_retry")

    /** В самом VK Видео перед «VPN» стоит неразрывный пробел. */
    private val NOTE = Regex("(без|without)[\\s\\u00A0]+VPN", RegexOption.IGNORE_CASE)

    fun isVpnNote(text: CharSequence?) = text != null && NOTE.containsMatchIn(text)

    private var adOn = false
    /** С какого времени на экране ошибка; 0 — её нет. */
    private var errorAt = 0L
    private var offline = false
    private var skippedAt = 0L
    private var skipCounted = false
    /** Когда последний раз видели готовую кнопку «Пропустить». */
    private var skipSeenAt = 0L
    private var closedAt = 0L

    fun reset() {
        adOn = false
        errorAt = 0L
        offline = false
    }

    /** Возвращает, идёт ли реклама: тогда смотреть нужно чаще, чтобы сразу нажать «Пропустить». */
    fun scan(watcher: AppWatcherService): Boolean {
        val now = SystemClock.elapsedRealtime()
        var ad = false
        var error = false
        val prefs = Prefs(watcher)
        try {
            for (root in watcher.roots(VkAdFilter.PACKAGE)) {
                if (AD.any { root.shown(it) != null }) ad = true
                if (prefs.vkSkipAds) skipAd(watcher, root, now)
                if (prefs.vkCloseNote) closeVpnNote(watcher, root, now)
                if (ERROR.any { root.shown(it) != null }) error = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Экран не прочитан: ${e.message}")
        }
        // Ошибка мелькает и при обычной загрузке, поэтому верим ей не сразу.
        val learning = VkAdFilterService.learning
        errorAt = if (!error) 0L else if (errorAt == 0L) now else errorAt
        // Связь пропадала — адреса ни при чём, пока эта ошибка не исчезнет с экрана.
        offline = error && (offline || learning?.online() != true)
        if (error && now - errorAt >= ERROR_MS && !offline) learning?.broken(now)
        if (ad) learning?.ad(!adOn, now) else if (!error) learning?.quiet(now)
        if (ad && !adOn) Log.i(TAG, "На экране реклама")
        adOn = ad
        return ad
    }

    private fun skipAd(watcher: AppWatcherService, root: AccessibilityNodeInfo, now: Long) {
        // Первое нажатие VK Видео часто не принимает, поэтому жмём, пока кнопка не исчезнет.
        if (now - skippedAt < 250L) return
        val button = root.shown("video_ad_skip")?.takeIf { AdLearner.canSkip(texts(it)) } ?: return
        // Кнопка пропала дольше чем на секунду — это уже другая реклама.
        if (now - skipSeenAt >= 1_000L) skipCounted = false
        skipSeenAt = now
        val target = generateSequence(button) { it.parent }.take(3).firstOrNull { it.isClickable && it.isEnabled } ?: return
        if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            skippedAt = now
            if (!skipCounted) VkStats.onSkipped(watcher)
            skipCounted = true
            Log.i(TAG, "Нажато «Пропустить»")
        }
    }

    /** Кнопка в надписи ведёт в настройки, поэтому её не нажимаем, а смахиваем саму надпись. */
    private fun closeVpnNote(watcher: AppWatcherService, root: AccessibilityNodeInfo, now: Long) {
        if (now - closedAt < 1_200L) return
        // Ролик с такими же словами в названии не трогаем: нужна именно всплывающая надпись.
        val note = root.findAccessibilityNodeInfosByText("VPN").asSequence()
            .filter { it.isVisibleToUser && isVpnNote(it.text) }
            .mapNotNull { text -> generateSequence(text) { it.parent }.take(6).firstOrNull(::isNote) }
            .firstOrNull() ?: return
        closedAt = now
        val dismissed = note.actionList.any { it.id == AccessibilityNodeInfo.ACTION_DISMISS } &&
            note.performAction(AccessibilityNodeInfo.ACTION_DISMISS)
        if (!dismissed) watcher.swipeDown(Rect().also(note::getBoundsInScreen))
        Log.i(TAG, "Закрыта надпись про VPN")
    }

    /** Всплывающая надпись целиком: в ней же кнопка «Открыть настройки». */
    private fun isNote(node: AccessibilityNodeInfo) = texts(node).let { all ->
        all.size <= 8 && all.any { it.equals("Открыть настройки", true) || it.equals("Open settings", true) }
    }

    private fun AccessibilityNodeInfo.shown(id: String) =
        findAccessibilityNodeInfosByViewId(ID + id).firstOrNull { it.isVisibleToUser }

    private fun texts(node: AccessibilityNodeInfo, depth: Int = 0): List<String> {
        val own = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
        if (depth > 6) return own
        return own + (0 until node.childCount).flatMap { i -> node.getChild(i)?.let { texts(it, depth + 1) }.orEmpty() }
    }
}
