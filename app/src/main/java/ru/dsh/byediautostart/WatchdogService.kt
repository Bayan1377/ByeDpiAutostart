package ru.dsh.byediautostart

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Работает, пока включена автоматизация, чтобы система не выгрузила программу.
 * Тикает только во время сценария: включить VPN, следить за обрывом, выключить после ухода.
 */
class WatchdogService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastNotifiedVpn: Boolean? = null

    private val ticker = object : Runnable {
        override fun run() {
            AutomationController.checkScreenState()
            val needsTick = AutomationController.needsTick()
            checkAccessibilityBinding()
            if (needsTick) {
                AutomationController.onTick()
            }
            // Сценарий мог завершиться по событию VPN между тиками — уведомление обновляем всегда.
            updateNotification()
            // В простое не просыпаемся. Активный сценарий проверяем раз в 30 секунд;
            // блокировка экрана обрабатывается событиями сразу.
            if (needsTick) handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForegroundCompat()
        } catch (e: Exception) {
            // Android 12+ запрещает это при перезапуске из фона; тикать будет служба доступности.
            Log.w("WatchdogService", "foreground-режим не разрешён", e)
            stopSelf()
            return START_NOT_STICKY
        }
        instance = this
        AutomationState.watchdogRunning = true
        AppWatcherService.instance?.stopFallback()
        checkAccessibilityBinding()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        instance = null
        AutomationState.watchdogRunning = false
        if (Prefs(this).enabled) AppWatcherService.instance?.startFallbackIfNeeded()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat() {
        val notification = Notifications.running(this, AutomationState.vpnUp)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, Notifications.ID_RUN, notification, type)
        lastNotifiedVpn = AutomationState.vpnUp
    }

    private fun checkAccessibilityBinding() {
        val p = Prefs(this)
        if (!p.enabled) return
        HealthMonitor.onPermissions(this, AppWatcherService.isOperational(this), true)
    }

    private fun updateNotification() {
        if (lastNotifiedVpn == AutomationState.vpnUp) return
        lastNotifiedVpn = AutomationState.vpnUp
        val notification = Notifications.running(this, AutomationState.vpnUp)
        val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.notify(Notifications.ID_RUN, notification)
    }

    companion object {
        private const val TICK_MS = 30_000L
        private var instance: WatchdogService? = null

        /** VPN включился или погас — в уведомлении меняются надпись и кнопка «Остановить VPN». */
        fun refreshNotification() {
            instance?.updateNotification()
        }

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, WatchdogService::class.java))
            } catch (e: Exception) {
                // Без FGS автоматизацию тикает запасной таймер службы доступности.
                Log.w("WatchdogService", "foreground-сервис не запущен", e)
                AppWatcherService.instance?.startFallbackIfNeeded()
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WatchdogService::class.java))
        }
    }
}
