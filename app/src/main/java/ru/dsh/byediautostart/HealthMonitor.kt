package ru.dsh.byediautostart

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Следит, что «что-то не работает», и присылает важные уведомления:
 * нет интернета, VPN не поднялся, стратегия не пропускает YouTube, служба доступности выключена.
 *
 * Проверка стратегии — лёгкий GET к youtube.com/generate_204 именно через VPN-сеть. Если ByeByeDPI
 * пропускает только выбранные приложения и нас среди них нет — через его локальный прокси.
 * После неудачи повторяем через 5 секунд; три подряд — уведомление, успех снимает его.
 */
object HealthMonitor {

    private const val TAG = "HealthMonitor"
    private const val PROBE_URL = "https://www.youtube.com/generate_204"
    /** Стандартный адрес прокси ByeByeDPI; если он закрыт, проверка молчит, а не тревожит зря. */
    private val BYEDPI_PROXY = InetSocketAddress("127.0.0.1", 1080)
    private const val PROBE_INTERVAL_MS = 30_000L
    private const val CONNECTIVITY_INTERVAL_MS = 15_000L
    private const val ALERT_COOLDOWN_MS = 10 * 60_000L
    private const val FAILURES_TO_ALERT = 3
    private const val RETRY_MS = 5_000L
    const val STARTUP_MS = 15_000L
    private val STARTUP_CHECK = Any()

    private val executor = Executors.newSingleThreadExecutor()
    private val probing = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val retryProbe = Runnable {
        lastProbeAt = 0L
        if (AutomationController.needsTick()) AutomationController.onTick()
    }

    @Volatile private var internetUp = true
    private var lastConnectivityAt = 0L
    private var lastProbeAt = 0L
    @Volatile private var strategyFailures = 0
    @Volatile private var strategyAlerted = false
    private var lastNoInternetAlertAt = 0L
    private var lastStrategyAlertAt = 0L
    private var lastAccessibilityAlertAt = 0L

    fun onTick(context: Context, targetActive: Boolean, vpnUp: Boolean) {
        val app = context.applicationContext

        val power = app.getSystemService(PowerManager::class.java)
        if (power?.isInteractive == false) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastConnectivityAt >= CONNECTIVITY_INTERVAL_MS) {
            lastConnectivityAt = now
            updateInternet(app)
        }

        if (!targetActive) {
            // Следующее открытие проверяем сразу, не дожидаясь остатка 30 секунд.
            lastProbeAt = 0L
            resetStrategy(app)
            VideoServers.onLeft(app)
            return
        }
        if (!internetUp) return

        if (!vpnUp) {
            resetStrategy(app)
            return
        }
        probeIfDue(app, now)
        VideoServers.onTick(app)
    }

    fun hasInternet(context: Context): Boolean = isInternetAvailable(context)

    /** Вызывается из startVpn, чтобы не долбить ByeByeDPI при выключенной сети. */
    fun reportNoInternet(context: Context) {
        internetUp = false
        alertNoInternet(context.applicationContext)
    }

    /** Программа только запустилась, и система ещё подключает включённую службу: тревога была бы ложной. */
    fun isServiceConnecting(context: Context): Boolean =
        SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime() < STARTUP_MS && AppWatcherService.isEnabled(context)

    fun onPermissions(context: Context, accessibilityEnabled: Boolean, automationEnabled: Boolean) {
        val app = context.applicationContext
        if (accessibilityEnabled) {
            lastAccessibilityAlertAt = 0L
            Notifications.cancel(app, Notifications.ID_ACCESSIBILITY)
            return
        }
        if (!automationEnabled) return
        val now = SystemClock.elapsedRealtime()
        if (isServiceConnecting(app)) {
            mainHandler.removeCallbacksAndMessages(STARTUP_CHECK)
            mainHandler.postAtTime({
                onPermissions(app, AppWatcherService.isOperational(app), Prefs(app).enabled)
            }, STARTUP_CHECK, SystemClock.uptimeMillis() + STARTUP_MS)
            return
        }
        if (lastAccessibilityAlertAt != 0L && now - lastAccessibilityAlertAt < ALERT_COOLDOWN_MS) return
        lastAccessibilityAlertAt = now
        Notifications.alertAccessibility(app)
    }

    /** Служба подключилась — снимаем старое уведомление и сбрасываем паузу. */
    fun onAccessibilityConnected(context: Context) {
        lastAccessibilityAlertAt = 0L
        Notifications.cancel(context.applicationContext, Notifications.ID_ACCESSIBILITY)
    }

    private fun probeIfDue(context: Context, now: Long) {
        if (lastProbeAt != 0L && now - lastProbeAt < PROBE_INTERVAL_MS) return
        lastProbeAt = now
        if (!probing.compareAndSet(false, true)) return

        executor.execute {
            try {
                when (probeThroughVpn(context)) {
                    Probe.OK -> resetStrategy(context)

                    Probe.FAIL -> {
                        strategyFailures++
                        if (strategyFailures < FAILURES_TO_ALERT) {
                            mainHandler.removeCallbacks(retryProbe)
                            mainHandler.postDelayed(retryProbe, RETRY_MS)
                        }
                        if (strategyFailures >= FAILURES_TO_ALERT &&
                            (lastStrategyAlertAt == 0L ||
                                SystemClock.elapsedRealtime() - lastStrategyAlertAt >= ALERT_COOLDOWN_MS)
                        ) {
                            lastStrategyAlertAt = SystemClock.elapsedRealtime()
                            strategyAlerted = true
                            Notifications.alertStrategy(context, AutomationController.workingProvider())
                        }
                    }

                    Probe.NO_VPN -> Unit
                }
            } catch (e: Exception) {
                Log.w(TAG, "probe failed", e)
            } finally {
                probing.set(false)
            }
        }
    }

    private fun probeThroughVpn(context: Context): Probe {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return Probe.NO_VPN
        val active = cm.activeNetwork ?: return Probe.NO_VPN
        val caps = cm.getNetworkCapabilities(active) ?: return Probe.NO_VPN
        val proxy = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Proxy.NO_PROXY
            AutomationController.workingProvider() == AutomationController.Provider.BYEDPI && proxyListens() ->
                Proxy(Proxy.Type.SOCKS, BYEDPI_PROXY)
            else -> return Probe.NO_VPN
        }

        var connection: HttpURLConnection? = null
        return try {
            // Обычный запрос идёт через активную VPN-сеть. Привязка сокета к сети
            // на Honor/Android 17 даёт EPERM, поэтому не привязываемся.
            connection = URL(PROBE_URL).openConnection(proxy) as HttpURLConnection
            connection.connectTimeout = 6_000
            connection.readTimeout = 6_000
            connection.instanceFollowRedirects = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "ByeDpiAutostart")
            val code = connection.responseCode
            Log.d(TAG, "probe: $code, через прокси=${proxy != Proxy.NO_PROXY}")
            if (code in 200..399) Probe.OK else Probe.FAIL
        } catch (e: Exception) {
            Log.d(TAG, "probe error: ${e.message}")
            // Через прокси виноват может быть и сам интернет: тревожим, только если система считает его рабочим.
            val online = cm.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            if (proxy == Proxy.NO_PROXY || online) Probe.FAIL else Probe.NO_VPN
        } finally {
            connection?.disconnect()
        }
    }

    private fun proxyListens(): Boolean = try {
        Socket().use { it.connect(BYEDPI_PROXY, 1_000) }
        true
    } catch (e: IOException) {
        false
    }

    private fun updateInternet(context: Context) {
        val up = isInternetAvailable(context)
        if (up && !internetUp) {
            internetUp = true
            Notifications.cancel(context, Notifications.ID_NO_INTERNET)
            return
        }
        if (!up) {
            internetUp = false
            alertNoInternet(context)
        }
    }

    private fun alertNoInternet(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (lastNoInternetAlertAt != 0L && now - lastNoInternetAlertAt < ALERT_COOLDOWN_MS) return
        lastNoInternetAlertAt = now
        Notifications.alertNoInternet(context)
    }

    /** Снимает уведомление о стратегии, только если оно показывалось — без лишнего IPC на каждом тике. */
    private fun resetStrategy(context: Context) {
        strategyFailures = 0
        if (!strategyAlerted) return
        strategyAlerted = false
        Notifications.cancel(context, Notifications.ID_STRATEGY)
    }

    private fun isInternetAvailable(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        // VALIDATED не требуем: при блокировке проверочного сервера Google его нет,
        // а VPN нужен как раз тогда.
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private enum class Probe { OK, FAIL, NO_VPN }
}
