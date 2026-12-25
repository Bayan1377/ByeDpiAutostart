package ru.dsh.byediautostart

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.accessibilityservice.GestureDescription
import androidx.core.content.ContextCompat

/** Единственный без-root способ узнать, какое приложение сейчас на экране. */
class AppWatcherService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var cleanupDone = false
    private var screenReceiverRegistered = false
    private var pendingForegroundRunnable: Runnable? = null

    @Volatile
    var foregroundPackage: String? = null
        private set

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> AutomationController.onScreenOff()
                Intent.ACTION_SCREEN_ON -> AutomationController.onScreenOn()
                Intent.ACTION_USER_PRESENT -> AutomationController.onUserPresent()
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
            }
        }
    }

    private fun deliverForeground(pkg: String, allowVisibleTarget: Boolean) {
        val effective = if (isTarget(pkg)) {
            pkg
        } else if (allowVisibleTarget) {
            visibleTargetWindowPackage() ?: pkg
        } else {
            pkg
        }
        if (isTarget(effective)) cancelPendingForeground()
        if (effective == foregroundPackage) return
        if (!isTarget(effective) && foregroundPackage?.let { isTarget(it) } == true) {
            // Не выключаем VPN сразу: Honor может прислать событие рабочего стола
            // раньше, чем список окон успеет показать плавающее окно YouTube.
            if (pendingForegroundRunnable == null) scheduleLeaveConfirmation(effective)
            return
        }
        cancelPendingForeground()
        foregroundPackage = effective
        AutomationController.onForeground(effective)
    }

    private fun scheduleLeaveConfirmation(pkg: String) {
        cancelPendingForeground()
        var attempts = 0
        val runnable = object : Runnable {
            override fun run() {
                pendingForegroundRunnable = null
                if (visibleTargetWindowPackage() != null) return
                attempts++
                if (attempts < WINDOW_CONFIRM_ATTEMPTS) {
                    pendingForegroundRunnable = this
                    handler.postDelayed(this, WINDOW_CONFIRM_DELAY_MS)
                    return
                }
                val finalPkg = activeWindowPackage() ?: pkg
                if (finalPkg == foregroundPackage) return
                foregroundPackage = finalPkg
                AutomationController.onForeground(finalPkg)
            }
        }
        pendingForegroundRunnable = runnable
        handler.postDelayed(runnable, WINDOW_CONFIRM_DELAY_MS)
    }

    private fun cancelPendingForeground() {
        pendingForegroundRunnable?.let { handler.removeCallbacks(it) }
        pendingForegroundRunnable = null
    }

    private val prefs by lazy { Prefs(this) }

    private fun isTarget(pkg: String): Boolean = pkg in prefs.targetsForMode()

    /** Что сверху прямо сейчас: foregroundPackage при уходе из цели отстаёт почти на секунду. */
    fun topPackage(): String? = activeWindowPackage() ?: foregroundPackage

    private fun visibleTargetWindowPackage(): String? {
        val targets = prefs.targetsForMode()
        if (targets.isEmpty()) return null
        return try {
            windows.orEmpty().asSequence()
                .mapNotNull { w ->
                    try {
                        w.root?.packageName?.toString()
                    } catch (_: Exception) {
                        null
                    }
                }
                .firstOrNull { it in targets }
        } catch (e: Exception) {
            null
        }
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

        private const val WINDOW_CONFIRM_DELAY_MS = 300L
        private const val WINDOW_CONFIRM_ATTEMPTS = 3
    }
}
