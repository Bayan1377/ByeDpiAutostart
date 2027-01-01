package ru.dsh.byediautostart

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.accessibilityservice.GestureDescription
import androidx.core.content.ContextCompat

/** Единственный без-root способ узнать, какое приложение сейчас на экране. */
class AppWatcherService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var cleanupDone = false
    private var screenReceiverRegistered = false
    private var pendingForegroundRunnable: Runnable? = null
    private var leaveCheck: LeaveCheck? = null

    @Volatile
    var foregroundPackage: String? = null
        private set

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    AutomationController.onScreenOff()
                    VkAdFilter.onScreenOff(this@AppWatcherService)
                }
                Intent.ACTION_SCREEN_ON -> AutomationController.onScreenOn()
                Intent.ACTION_USER_PRESENT -> {
                    AutomationController.onUserPresent()
                    if (AutomationController.hasAdopted()) handler.postDelayed({ lookAround(5) }, 1_000L)
                    VkAdFilter.reload(this@AppWatcherService)
                }
            }
        }
    }

    /**
     * Страховка на случай, если система не дала запустить foreground-сервис:
     * служба доступности живёт сама и вполне может тикать вместо него.
     */
    private val fallbackTicker = object : Runnable {
        override fun run() {
            if (AutomationState.watchdogRunning) return
            // В простое не тикаем: onTick ходит в ConnectivityManager и NotificationManager.
            if (AutomationController.needsTick()) {
                AutomationController.onTick()
            }
            if (!AutomationState.watchdogRunning && AutomationController.needsTick()) {
                handler.postDelayed(this, 30_000L)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        cleanupDone = false
        instance = this
        AutomationController.attach(this)
        // При повторной привязке в том же процессе attach() ничего не делает,
        // а onWatcherDisabled() сторожевую службу уже остановил.
        if (prefs.enabled) WatchdogService.start(this)
        HealthMonitor.onAccessibilityConnected(this)
        if (!screenReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                },
                ContextCompat.RECEIVER_EXPORTED,
            )
            screenReceiverRegistered = true
        }
        handler.removeCallbacks(fallbackTicker)
        startFallbackIfNeeded()
        VkAdFilter.reload(this)
        handler.postDelayed({ lookAround(5) }, 1_000L)
    }

    /** Что уже открыто: о приложении, запущенном раньше службы, события не будет. */
    fun lookAround(attempts: Int = 5) {
        if (instance !== this) return
        val pkg = visibleTargetWindowPackage() ?: activeWindowPackage()
        if (pkg == null) {
            if (attempts > 0) handler.postDelayed({ lookAround(attempts - 1) }, 1_000L)
            return
        }
        deliverForeground(pkg, allowVisibleTarget = false)
        AutomationController.releaseAdopted()
    }

    /** Автоматизацию включили: открытое приложение оцениваем заново, даже если оно не менялось. */
    fun recheck() {
        cancelPendingForeground()
        foregroundPackage = null
        lookAround()
    }

    fun startFallbackIfNeeded() {
        if (AutomationState.watchdogRunning || !AutomationController.needsTick()) return
        handler.removeCallbacks(fallbackTicker)
        handler.post(fallbackTicker)
    }

    fun stopFallback() {
        handler.removeCallbacks(fallbackTicker)
    }

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun tapAtFraction(xFraction: Float, yFraction: Float): Boolean {
        val dm = resources.displayMetrics
        val path = Path().apply {
            moveTo(dm.widthPixels * xFraction, dm.heightPixels * yFraction)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 80L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = e.packageName?.toString() ?: return
                if (pkg.isBlank()) return
                deliverForeground(pkg, allowVisibleTarget = true)
                VkAdFilter.onWindows(this, pkg)
                StrategyReader.onWindows(this, pkg)
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                // YouTube/другое целевое приложение может быть в плавающем или PiP-окне,
                // когда активным уже стал рабочий стол. Смотрим все видимые окна.
                val visibleTarget = visibleTargetWindowPackage()
                if (visibleTarget != null) {
                    deliverForeground(visibleTarget, allowVisibleTarget = false)
                } else {
                    val active = activeWindowPackage()
                        ?: e.packageName?.toString()?.takeIf { it.isNotBlank() }
                    if (active != null) {
                        deliverForeground(active, allowVisibleTarget = false)
                    }
                }
                VkAdFilter.onWindows(this, null)
                StrategyReader.onWindows(this, null)
            }
        }
    }

    private fun deliverForeground(pkg: String, allowVisibleTarget: Boolean) {
        val effective = if (isTarget(pkg)) {
            // Закрываемое приложение присылает событие и после перехода в другую цель.
            // Активна другая — не переключаемся, итог подведёт проверка ниже.
            foregroundPackage?.takeIf { it != pkg && it == activeWindowPackage() && isTarget(it) } ?: pkg
        } else if (allowVisibleTarget) {
            visibleTargetWindowPackage() ?: pkg
        } else {
            pkg
        }
        if (!isTarget(pkg)) leaveCheck?.doubt()
        // Во время анимации список окон отстаёт, а событие о её конце может не прийти.
        // Поэтому после каждого события сами дожидаемся, пока окна успокоятся.
        if (isTarget(effective) && pendingForegroundRunnable == null) scheduleLeaveConfirmation(pkg)
        if (effective == foregroundPackage) return
        if (!isTarget(effective) && foregroundPackage?.let { isTarget(it) } == true) {
            // Не выключаем VPN сразу: Honor может прислать событие рабочего стола
            // раньше, чем список окон успеет показать плавающее окно YouTube.
            if (pendingForegroundRunnable == null) scheduleLeaveConfirmation(effective)
            return
        }
        if (!isTarget(effective)) cancelPendingForeground()
        foregroundPackage = effective
        AutomationController.onForeground(effective)
    }

    private fun scheduleLeaveConfirmation(pkg: String) {
        cancelPendingForeground()
        val check = LeaveCheck()
        leaveCheck = check
        val runnable = object : Runnable {
            override fun run() {
                pendingForegroundRunnable = null
                val active = activeWindowPackage()
                when (check.next(visibleTargetWindowPackage() != null, active != null && isTarget(active))) {
                    LeaveCheck.Result.STAYED -> {
                        // Остались в цели, но, возможно, уже в другой: Telegram → YouTube.
                        if (active != null && active != foregroundPackage) {
                            foregroundPackage = active
                            AutomationController.onForeground(active)
                        }
                        return
                    }
                    LeaveCheck.Result.WAIT -> {
                        pendingForegroundRunnable = this
                        handler.postDelayed(this, check.delayMs)
                        return
                    }
                    LeaveCheck.Result.LEFT -> Unit
                }
                if (active == null && isTarget(pkg)) {
                    // Цель не видна, но что открыто, система не говорит: не гадаем, ждём.
                    pendingForegroundRunnable = this
                    handler.postDelayed(this, 2_000L)
                    return
                }
                val finalPkg = active ?: pkg
                if (finalPkg == foregroundPackage) return
                foregroundPackage = finalPkg
                AutomationController.onForeground(finalPkg)
            }
        }
        pendingForegroundRunnable = runnable
        handler.postDelayed(runnable, check.delayMs)
    }

    private fun cancelPendingForeground() {
        pendingForegroundRunnable?.let { handler.removeCallbacks(it) }
        pendingForegroundRunnable = null
    }

    private val prefs by lazy { Prefs(this) }

    private fun isTarget(pkg: String): Boolean = pkg in prefs.targetsForMode()

    /** Что сверху прямо сейчас: foregroundPackage при уходе из цели отстаёт почти на секунду. */
    fun topPackage(): String? = activeWindowPackage() ?: foregroundPackage

    /** Видимая цель. Текущая важнее: окно закрываемого приложения ещё видно, но это не возврат в него. */
    private fun visibleTargetWindowPackage(): String? {
        val targets = prefs.targetsForMode()
        if (targets.isEmpty()) return null
        return try {
            val visible = windows.orEmpty()
                .mapNotNull { w ->
                    try {
                        w.root?.packageName?.toString()
                    } catch (_: Exception) {
                        null
                    }
                }
                .filter { it in targets }
            foregroundPackage?.takeIf { it in visible } ?: visible.firstOrNull()
        } catch (e: Exception) {
            null
        }
    }

    /** Приложения на экране; пусто — идёт анимация и окон пока не видно. */
    fun visiblePackages(): List<String> = try {
        windows.orEmpty().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { it.root?.packageName?.toString() }
    } catch (e: Exception) {
        emptyList()
    }

    fun roots(pkg: String): List<AccessibilityNodeInfo> = try {
        windows.orEmpty().mapNotNull { it.root }.filter { it.packageName?.toString() == pkg }
    } catch (e: Exception) {
        emptyList()
    }

    /** Смахнуть вниз то, что занимает [area]. */
    fun swipeDown(area: Rect): Boolean {
        if (area.isEmpty) return false
        val x = area.exactCenterX()
        val path = Path().apply {
            moveTo(x, area.exactCenterY())
            lineTo(x, area.exactCenterY() + area.height() * 2)
        }
        return dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 150L)).build(), null, null,
        )
    }

    private fun activeWindowPackage(): String? = try {
        windows.orEmpty().firstOrNull { it.isActive }?.root?.packageName?.toString()
    } catch (e: Exception) {
        null
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        handler.removeCallbacks(fallbackTicker)
        cancelPendingForeground()
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        handler.removeCallbacks(fallbackTicker)
        cancelPendingForeground()
        if (instance === this) instance = null
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        if (cleanupDone) return
        cleanupDone = true
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (e: Exception) {
                // уже отвязан
            }
            screenReceiverRegistered = false
        }
        AutomationController.onWatcherDisabled()
        VkAdFilter.onScreenOff(this)
    }

    companion object {
        @Volatile
        var instance: AppWatcherService? = null

        fun isEnabled(context: Context): Boolean {
            val manager = context.getSystemService(AccessibilityManager::class.java)
            @Suppress("DEPRECATION")
            val listed = manager?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { it.resolveInfo?.serviceInfo?.packageName == context.packageName } == true
            if (listed) return true

            // Android 16/17 иногда отдаёт список без resolveInfo — сверяемся с secure settings.
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            return enabled.split(':').any { flat ->
                ComponentName.unflattenFromString(flat)?.packageName == context.packageName
            }
        }

        /** Служба действительно подключена, а не только записана в настройках. */
        fun isOperational(context: Context): Boolean = isEnabled(context) && instance != null
    }
}
