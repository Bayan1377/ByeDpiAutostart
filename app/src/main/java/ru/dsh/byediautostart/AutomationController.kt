package ru.dsh.byediautostart

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat

/**
 * Связывает события AccessibilityService, настройки и watchdog.
 *
 * Все методы вызываются на главном потоке (события доступности, тик сервиса, UI),
 * поэтому достаточно @Synchronized вместо отдельных блокировок.
 */
object AutomationController {

    private const val TAG = "AutomationController"
    /** Сколько VPN может подниматься после «старт». */
    private const val RISING_MS = 20_000L
    /** Через сколько снова выключать VPN, который не погас с первого раза. */
    private const val RETRY_STOP_MS = 30_000L
    private const val MAX_STOP_RETRIES = 5

    /** [title] — как назвать VPN в уведомлении; NONE — включён вручную, чей он, неизвестно. */
    enum class Provider(
        val title: String,
        /** Одна команда на включение и выключение: лишний «стоп» включил бы VPN обратно. */
        val oneButton: Boolean = false,
        val extra: ExtraVpnClient? = null,
    ) {
        NONE("VPN"),
        BYEDPI("ByeByeDPI"),
        PRIZRAK("Призрак Box"),
        INCY("INCY"),
        HAPP("Happ"),
        HAPP_PLUS("Happ Plus", oneButton = true),
        KARING("Karing", extra = ExtraVpnClient.KARING),
        HIDDIFY("Hiddify", oneButton = true, extra = ExtraVpnClient.HIDDIFY),
        V2RAYNG("v2rayNG", extra = ExtraVpnClient.V2RAYNG),
        FLCLASH("FlClash", extra = ExtraVpnClient.FLCLASH),
    }

    private var appContext: Context? = null
    private var prefs: Prefs? = null
    private var core: AutomationCore? = null
    private var vpn: VpnMonitor? = null
    private var neutral: Set<String> = emptySet()

    private var lastStartAt = 0L
    private var lastMissingAlertAt = 0L
    private var startAttempts = 0
    /** Открытое приложение, для которого VPN запускаем: в историю пишем, когда он действительно поднялся. */
    private var startingFor: String? = null
    /** О том, что VPN не выключается, уже сообщили. */
    private var stopFailed = false
    private var stopRetries = 0
    private val journal = VpnJournal<Provider>()
    private val stopPress = StopPress()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeProvider = Provider.NONE
        set(value) {
            if (field == value) return
            field = value
            rememberOwn()
        }
    private var desiredProvider = Provider.NONE
    private var pendingStart = false
    private var switchDeadline = 0L
    private var switchFromUp = false
    /** Наш прежний VPN, который ещё не погас. Пока он подключается, «стоп» теряется — повторяем. */
    private var abandonedProvider = Provider.NONE
    private var abandonedStopAt = 0L
    /** Когда последний раз просили VPN подняться: до 20 с он ещё может появиться. */
    private var startSentAt = 0L
    private var stopGuard: StopGuard? = null
    private var guardedProvider = Provider.NONE
    /** Вернулись в цель, пока её же VPN гаснет: если он не погаснет, он по-прежнему наш. */
    private var returningProvider = Provider.NONE
    /** Наш VPN пережил перезапуск программы, но цель ещё не определена. */
    private var adopted = false
    /** Здесь нажали «Остановить VPN»: пока отсюда не вышли, сами не включаем. */
    private var stoppedFor: String? = null
    private var lastForegroundPackage: String? = null
    private var prizrakBackAttempts = 0
    private var screenOff = false
    private var vpnAlerted = false

    private val stopDeadlineRunnable = Runnable {
        if (needsTick()) onTick()
    }

    /** VPN появился или пропал — не ждём 30-секундного тика. */
    private val vpnChangedRunnable = Runnable {
        if (needsTick()) onTick() else if (vpn?.isVpnUp() != true && !pendingStart && !isRising()) activeProvider = Provider.NONE
        showVpnState()
    }

    /** До Android 12 событие о чужом VPN может не прийти: смотрим сами. */
    private fun checkVpnSoon() {
        mainHandler.removeCallbacks(vpnChangedRunnable)
        mainHandler.postDelayed(vpnChangedRunnable, 4_000L)
    }

    /** Виджет, плитка и уведомление показывают то, что есть на самом деле. */
    private fun showVpnState() {
        val app = appContext ?: return
        AutomationState.vpnUp = vpn?.isVpnUp() == true
        if (AutomationState.vpnUp) {
            recordStarted()
        } else {
            stopPress.reset()
            clearStopFailed(app)
        }
        AutomationWidgetProvider.updateAll(app)
        TileHelper.requestUpdate(app)
        WatchdogService.refreshNotification()
    }

    private fun clearStopFailed(app: Context) {
        if (!stopFailed) return
        stopFailed = false
        Notifications.cancel(app, Notifications.ID_STOP)
    }

    private val guardRunnable = object : Runnable {
        override fun run() {
            val guard = stopGuard ?: return
            when (guard.next(SystemClock.uptimeMillis(), vpn?.isVpnUp() == true)) {
                StopGuard.Step.DONE -> {
                    if (vpn?.isVpnUp() == true) keepUnstopped() else mainHandler.removeCallbacks(stopOthersRunnable)
                    cancelGuard()
                    return
                }
                StopGuard.Step.STOP -> {
                    Log.i(TAG, "VPN $guardedProvider ещё работает — «стоп» снова")
                    stopProvider(guardedProvider)
                }
                StopGuard.Step.WAIT -> Unit
            }
            mainHandler.postDelayed(this, 500L)
        }
    }

    private fun cancelGuard() {
        mainHandler.removeCallbacks(guardRunnable)
        stopGuard = null
        guardedProvider = Provider.NONE
        rememberOwn()
    }

    /** VPN так и не погас. Он по-прежнему наш: выключим после разблокировки или следующего выхода. */
    private fun keepUnstopped() {
        val app = appContext ?: return
        activeProvider = guardedProvider
        if (core?.targetActive == true) return
        adopted = true
        if (isLocked(app)) return
        if (!stopFailed) {
            Notifications.alertStopProblem(app, guardedProvider)
            stopRetries = 0
        }
        stopFailed = true
        if (prefs?.enabled != true || guardedProvider.oneButton || stopRetries >= MAX_STOP_RETRIES) return
        stopRetries++
        mainHandler.removeCallbacks(retryStop)
        mainHandler.postDelayed(retryStop, RETRY_STOP_MS)
    }

    private val retryStop = Runnable { releaseAdopted() }

    /** VPN поднялся после нашего запуска — теперь это событие для истории. */
    private fun recordStarted() {
        val app = appContext ?: return
        val pkg = startingFor ?: return
        startingFor = null
        val own = ownProvider()
        if (own == Provider.NONE) return
        val started = journal.started(own, pkg) ?: return
        if (started.replaced) record(app, "stop", "Переключение на ${own.title}", started.previousTarget)
        record(app, "start", "Открыто целевое приложение", pkg)
    }

    /** Прежний VPN не погас и снова нужен: если «выключен» уже записан, открываем новую пару. */
    private fun keepOld() {
        if (!journal.isOpen) startingFor = core?.lastTargetPackage
        recordStarted()
    }

    /** Наш VPN работает или работал. Тот, что так и не поднялся, не в счёт. */
    private fun ownWorking() = journal.isOpen || vpn?.isVpnUp() == true && ownProvider() != Provider.NONE

    /** То же, но считая и VPN, включённый вручную. */
    private fun wasWorking() = journal.isOpen || vpn?.isVpnUp() == true

    private fun recordStop(app: Context, reason: String, pkg: String? = null) {
        journal.close()
        if (stopFailed) return // повторная попытка: выход уже записан
        record(app, "stop", reason, pkg)
    }

    private fun record(app: Context, action: String, reason: String, pkg: String?) {
        HistoryStore.record(app, action, reason, pkg, prefs?.let { ProfileStore.activeName(app, it) })
    }

    private fun isRising() = startSentAt != 0L && SystemClock.elapsedRealtime() - startSentAt < RISING_MS

    /** Наш VPN: работающий, поднимающийся или ещё не погасший после переключения. */
    private fun ownProvider() =
        listOf(activeProvider, abandonedProvider, returningProvider).firstOrNull { it != Provider.NONE } ?: Provider.NONE

    /** Чей VPN сейчас работает: наш или включённый вручную, если система назвала владельца. */
    @Synchronized
    fun workingProvider(): Provider {
        val app = appContext ?: return Provider.NONE
        return ownProvider().takeIf { it != Provider.NONE } ?: providerForPackage(app, ownerPackage(app))
    }

    /** Выключает наш VPN и следит, что он погас, даже если он ещё только поднимался. */
    private fun stopOwn() {
        val own = ownProvider()
        if (vpn?.isVpnUp() == true) recordStarted()
        startingFor = null
        activeProvider = Provider.NONE
        abandonedProvider = Provider.NONE
        returningProvider = Provider.NONE
        adopted = false
        pendingStart = false
        mainHandler.removeCallbacks(providerStarter)
        mainHandler.removeCallbacks(dismissPrizrak)
        if (own == Provider.NONE) return
        val up = vpn?.isVpnUp() == true
        stopProvider(own)
        checkVpnSoon()
        if (!up && !isRising()) return
        cancelGuard()
        guardedProvider = own
        rememberOwn(own) // перезапуск в эти секунды не должен оставить VPN без хозяина
        val left = RISING_MS - (SystemClock.elapsedRealtime() - startSentAt)
        stopGuard = StopGuard(SystemClock.uptimeMillis(), up, !own.oneButton, left.coerceAtLeast(10_000L))
        mainHandler.postDelayed(guardRunnable, 500L)
    }

    /** Чей VPN мы включили — на случай, если система выгрузит программу и запустит заново. */
    private fun rememberOwn(own: Provider = activeProvider) {
        prefs?.ownVpn = if (own == Provider.NONE) null
        else "${own.name}|${bootCount()}|${core?.lastTargetPackage.orEmpty()}"
    }

    private fun bootCount(): Int =
        Settings.Global.getInt(appContext?.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** После перезапуска программы свой VPN снова считаем своим, иначе его никто не выключит. */
    private fun adoptOwn(app: Context, attempts: Int = 3) {
        if (activeProvider != Provider.NONE || guardedProvider != Provider.NONE) return
        val saved = prefs?.ownVpn?.split('|') ?: return
        val provider = Provider.entries.firstOrNull { it.name == saved[0] } ?: Provider.NONE
        val sameBoot = saved.getOrNull(1) == bootCount().toString()
        val up = vpn?.isVpnUp() == true
        if (!up && sameBoot && attempts > 0) {
            // Мог ещё подниматься, когда программа перезапустилась.
            mainHandler.postDelayed({ adoptOwn(app, attempts - 1) }, 5_000L)
            return
        }
        val owner = ownerPackage(app)?.let { providerForPackage(app, it) }
        if (provider == Provider.NONE || !sameBoot || prefs?.enabled != true ||
            !up || owner != null && owner != provider
        ) {
            prefs?.ownVpn = null
            return
        }
        val target = saved.getOrNull(2)?.takeIf { it.isNotBlank() }
        if (core?.hasState() != true) core?.restore(false, target, null)
        activeProvider = provider
        adopted = true
        journal.started(provider, target) // «включён» записан до перезапуска
        AppWatcherService.instance?.lookAround()
        Log.i(TAG, "После перезапуска VPN $provider снова наш")
    }

    fun hasAdopted(): Boolean = adopted

    /** Служба доступности посмотрела, что открыто. Цели на экране нет — выключаем VPN по обычной задержке. */
    @Synchronized
    fun releaseAdopted() {
        val app = appContext ?: return
        val p = prefs ?: return
        val c = core ?: return
        if (!adopted || !p.enabled) return
        // За экраном блокировки цель не видна — решим после разблокировки.
        if (isLocked(app)) return
        adopted = false
        if (c.hasState() || activeProvider == Provider.NONE) return
        val delay = c.delayAfterLeave(p.perAppDelays, p.shutdownDelayMs)
        if (delay == Prefs.DELAY_NEVER) return
        c.setStopAt(SystemClock.elapsedRealtime() + delay)
        scheduleStopDeadline()
        WatchdogService.start(app)
    }

    private fun isLocked(app: Context) = app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    @Synchronized
    fun reloadSettings() {
        rebuild()
        val c = core ?: return
        if (c.targetActive) applyProvider(c.lastTargetPackage)
        scheduleStopDeadline()
    }

    @Synchronized
    fun onScreenOff() {
        if (screenOff) return
        screenOff = true
        val app = appContext ?: return
        val p = prefs ?: return
        // Автоматизация выключена — VPN включён вручную, он не наш.
        if (!p.enabled || p.screenOffKeepVpn) return
        stopVpnForScreenOff(app)
    }

    @Synchronized
    fun onScreenOn() {
        // Always-on Display может присылать «экран включён» при заблокированном устройстве.
        // Таймер выключения не отменяем: это делает только реальная разблокировка.
        if (!screenOff) return
        // Посмотрели время, не разблокируя: VPN не нужен, дальше придёт onUserPresent().
        if (appContext?.let { isLocked(it) } == true) return
        screenOff = false
        mainHandler.removeCallbacks(stopOthersRunnable)
        val c = core ?: return
        if (!c.targetActive) return
        if (activeProvider == Provider.NONE) applyProvider(c.lastTargetPackage)
    }

    @Synchronized
    fun onUserPresent() {
        screenOff = false
        mainHandler.removeCallbacks(stopOthersRunnable)
        val c = core ?: return
        if (!c.targetActive) return
        if (activeProvider == Provider.NONE) applyProvider(c.lastTargetPackage)
    }

    /** Надёжная проверка экрана/блокировки из foreground-сервиса. */
    @Synchronized
    fun checkScreenState() {
        val app = appContext ?: return
        val power = app.getSystemService(PowerManager::class.java)
        val keyguard = app.getSystemService(KeyguardManager::class.java)
        if (power?.isInteractive == false || keyguard?.isKeyguardLocked == true) {
            onScreenOff()
        } else {
            onScreenOn()
        }
    }

    /** При блокировке/сне выключаем сразу, не дожидаясь пользовательской задержки. */
    private fun stopVpnForScreenOff(app: Context, reason: String = "Блокировка экрана") {
        val wasUp = wasWorking()
        // Свой выключаем первым, остальных трогаем, только если VPN после этого не погас.
        val own = ownProvider().takeIf { it != Provider.NONE } ?: guardedProvider
        stopOwn()
        stopExternalVpn(app, own)
        if (wasUp) {
            recordStop(app, reason)
            AutomationWidgetProvider.updateAll(app)
            TileHelper.requestUpdate(app)
        }
    }

    /** Ручное «Стоп» из виджета или плитки. */
    @Synchronized
    fun stopVpnNow(reason: String = "Кнопка «Стоп»") {
        val app = appContext ?: return
        prefs ?: return
        stopVpnForScreenOff(app, reason)
        // Второе нажатие подряд запрет не снимает.
        core?.takeIf { it.targetActive }?.lastTargetPackage?.let { stoppedFor = it }
        core?.reset()
        desiredProvider = Provider.NONE
        mainHandler.removeCallbacks(stopDeadlineRunnable)
        AutomationWidgetProvider.updateAll(app)
        TileHelper.requestUpdate(app)
    }

    fun attach(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        prefs = Prefs(app)
        vpn = VpnMonitor(app) {
            // Пауза: при смене сети VPN-приложение само переподнимает туннель.
            mainHandler.removeCallbacks(vpnChangedRunnable)
            mainHandler.postDelayed(vpnChangedRunnable, 2_000L)
        }
        neutral = buildNeutralPackages(app)
        if (AppWatcherService.isEnabled(app)) {
            HealthMonitor.onAccessibilityConnected(app)
        }
        if (Prefs(app).enabled) {
            WatchdogService.start(app)
        }
        rebuild()
        adoptOwn(app)
        watchPackages(app)
        // Пока программа не работала, VPN мог погаснуть, а виджет об этом не знает.
        mainHandler.post { showVpnState() }
    }

    /** VPN или клавиатуру поставили во время работы: их окна тоже не считаются уходом из приложения. */
    private fun watchPackages(app: Context) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.getBooleanExtra(Intent.EXTRA_REPLACING, false) == true) return // обычное обновление
                neutral = buildNeutralPackages(app)
                rebuild()
            }
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    @Synchronized
    fun setEnabled(value: Boolean) {
        val app = appContext ?: return
        val p = prefs ?: return
        p.enabled = value
        stoppedFor = null
        // Без автоматизации за адресом видеосервера никто не следит: возвращаем обычную стратегию после команды «выключить».
        if (!value) VideoServers.reload(app, delayMs = 1_500L)
        if (!value) {
            val wasUp = ownWorking()
            stopOwn()
            if (wasUp) recordStop(app, "Автоматизация выключена")
            mainHandler.removeCallbacks(retryStop)
            desiredProvider = Provider.NONE
            mainHandler.removeCallbacks(stopDeadlineRunnable)
            WatchdogService.stop(app)
            core?.reset()
            AutomationState.watchdogRunning = false
        } else {
            // Держим foreground-сервис живым постоянно, чтобы система не убила
            // автоматизацию после выгрузки приложения из недавних.
            WatchdogService.start(app)
            // Включили плиткой поверх уже открытого приложения: события о нём не будет.
            AppWatcherService.instance?.recheck()
        }
        AutomationWidgetProvider.updateAll(app)
        TileHelper.requestUpdate(app)
    }

    @Synchronized
    fun reloadTargets() {
        if (appContext == null) return
        rebuild()
        // Приложение могло переехать между списками ByeByeDPI/VPN — пересчитываем провайдера.
        val c = core ?: return
        if (c.targetActive) applyProvider(c.lastTargetPackage)
    }

    /** Сменился режим/список целей: пересобираем core и заново оцениваем открытое приложение. */
    @Synchronized
    fun reloadMode(bySchedule: Boolean = false) {
        val app = appContext ?: return
        val wasUp = ownWorking()
        val target = core?.lastTargetPackage
        stopOwn()
        if (wasUp) recordStop(app, if (bySchedule) "Профиль сменился по расписанию" else "Изменены настройки", target)
        if (!bySchedule) stoppedFor = null
        desiredProvider = Provider.NONE
        core?.reset()
        rebuild()
        lastForegroundPackage?.let { onForeground(it) }
    }

    @Synchronized
    fun onForeground(pkg: String) {
        val app = appContext ?: return
        val p = prefs ?: return
        if (!p.enabled) return
        val c = core ?: return
        lastForegroundPackage = pkg
        if (pkg == stoppedFor) return
        if (pkg !in neutral) stoppedFor = null

        val previousTarget = c.lastTargetPackage
        val now = SystemClock.elapsedRealtime()
        val result = c.onForeground(pkg, now)
        val target = c.lastTargetPackage

        when (result) {
            AutomationCore.Foreground.ENTERED_TARGET -> {
                startAttempts = 0
                val notStopped = stopFailed
                clearStopFailed(app)
                lastStartAt = 0
                WatchdogService.start(app)
                applyProvider(target)
                // «Выключен» уже записан, а VPN так и не погас и снова нужен.
                if (notStopped && activeProvider != Provider.NONE && vpn?.isVpnUp() == true) keepOld()
            }

            AutomationCore.Foreground.LEFT_TARGET -> {
                val delay = c.delayAfterLeave(p.perAppDelays, p.shutdownDelayMs)
                if (delay == Prefs.DELAY_NEVER) {
                    c.markStopped()
                    mainHandler.removeCallbacks(stopDeadlineRunnable)
                    journal.close()
                    record(app, "keep", "Выход из приложения: VPN оставлен включённым", target)
                } else if (delay == 0L && activeProvider != Provider.NONE) {
                    leaveNow(app, c)
                } else {
                    if (delay != p.shutdownDelayMs) c.setStopAt(now + delay)
                    WatchdogService.start(app)
                }
            }

            AutomationCore.Foreground.NONE -> {
                if (adopted && !c.targetActive) releaseAdopted()
                if (c.targetActive && target != null && target != previousTarget) {
                    // Переключение Telegram → YouTube/Instagram и обратно.
                    applyProvider(target)
                }
            }

            AutomationCore.Foreground.NEUTRAL -> Unit
        }
        scheduleStopDeadline()
    }

    /** Одноразовый таймер на точный момент выключения после выхода из цели. */
    private fun scheduleStopDeadline() {
        mainHandler.removeCallbacks(stopDeadlineRunnable)
        val deadline = core?.pendingStopAt() ?: return
        val delay = deadline - SystemClock.elapsedRealtime()
        if (delay <= 0L) {
            mainHandler.post(stopDeadlineRunnable)
        } else {
            mainHandler.postDelayed(stopDeadlineRunnable, delay)
        }
    }

    /**
     * Выбирает VPN-приложение для текущей цели и переключает его.
     * Два VPN одновременно работать не могут, поэтому старый сначала выключается,
     * новый запускается, как только старый погас. Если гасить нечего, запуск сразу.
     */
    private fun applyProvider(target: String?) {
        val wanted = resolveProvider(target)
        desiredProvider = wanted
        adopted = false
        mainHandler.removeCallbacks(stopOthersRunnable)
        if (wanted == activeProvider) {
            rememberOwn()
            return
        }
        // Прежний VPN ещё гасим: другой — дождёмся его, как при переключении; тот же — включим, как погаснет.
        val stopping = if (guardedProvider != Provider.NONE) guardedProvider else returningProvider
        cancelGuard()
        if (vpn?.isVpnUp() == true) recordStarted()
        startingFor = null
        startAttempts = 0
        returningProvider = Provider.NONE
        if (stopping == wanted) returningProvider = stopping
        else if (ownProvider() == Provider.NONE) abandonedProvider = stopping

        switchFromUp = vpn?.isVpnUp() == true
        val wait = when {
            switchFromUp -> 8_000L
            // Старый VPN ещё только поднимался: признака «погас» не будет. INCY встаёт около 2 с.
            activeProvider != Provider.NONE || abandonedProvider != Provider.NONE -> 3_000L
            else -> 0L
        }
        switchDeadline = SystemClock.elapsedRealtime() + wait
        val previous = if (activeProvider != Provider.NONE) activeProvider else abandonedProvider
        if (!previous.oneButton || previous != stopping) stopProvider(previous)
        abandonedProvider = previous
        abandonedStopAt = SystemClock.elapsedRealtime()
        activeProvider = Provider.NONE
        pendingStart = true
        mainHandler.removeCallbacks(providerStarter)
        mainHandler.removeCallbacks(dismissPrizrak)
        mainHandler.post(providerStarter)
        lastStartAt = 0
    }

    private val providerStarter = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val up = vpn?.isVpnUp() == true
            if (up && abandonedProvider != Provider.NONE && abandonedProvider == desiredProvider) {
                // Передумали обратно: нужный VPN уже работает. Если погаснет от прежнего «стоп», onTick поднимет.
                activeProvider = abandonedProvider
                abandonedProvider = Provider.NONE
                pendingStart = false
                keepOld()
                return
            }
            if (up && abandonedProvider != Provider.NONE) {
                if (!switchFromUp) {
                    switchFromUp = true
                    switchDeadline = now + 8_000L
                    abandonedStopAt = 0L
                }
                val repeatable = !abandonedProvider.oneButton || abandonedStopAt == 0L
                if (repeatable && now - abandonedStopAt >= 1_000L) {
                    abandonedStopAt = now
                    stopProvider(abandonedProvider)
                }
            }
            if (AutomationCore.mustWaitForSwitch(now, switchDeadline, switchFromUp, up)) {
                mainHandler.postDelayed(this, 100L)
                return
            }
            // Так и не погас: он по-прежнему наш, иначе после выхода его никто не выключит.
            if (up) activeProvider = if (abandonedProvider != Provider.NONE) abandonedProvider else returningProvider
            if (up) keepOld()
            returningProvider = Provider.NONE
            pendingStart = false
            abandonedProvider = Provider.NONE
            if (core?.targetActive == true) startActiveIfDue()
        }
    }

    private fun startActiveIfDue() {
        val app = appContext ?: return
        val p = prefs ?: return
        val c = core ?: return

        if (!c.targetActive) return
        if (screenOff && !p.screenOffKeepVpn) return
        if (vpn?.isVpnUp() == true) {
            // VPN уже поднят вручную — не присваиваем его автоматизации.
            // Автосценарий ждёт, пока ручной VPN выключат или погаснет экран.
            startAttempts = 0
            return
        }
        if (pendingStart || desiredProvider == Provider.NONE) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastStartAt < p.reconnectMs) return
        lastStartAt = now

        if (!HealthMonitor.hasInternet(app)) {
            HealthMonitor.reportNoInternet(app)
            return
        }

        if (desiredProvider == Provider.BYEDPI && resolveByeDpiPackage(app) == null) {
            if (lastMissingAlertAt == 0L || now - lastMissingAlertAt >= 10 * 60_000L) {
                lastMissingAlertAt = now
                Notifications.alertMissing(app)
            }
            return
        }

        activeProvider = desiredProvider
        stopPress.reset()
        if (startAttempts == 0) startingFor = c.lastTargetPackage
        startAttempts++
        startSentAt = now
        checkVpnSoon()
        when (activeProvider) {
            Provider.BYEDPI -> startByeDpi(app)
            Provider.PRIZRAK -> if (PrizrakClient.start(app)) schedulePrizrakDismiss()
            Provider.INCY -> IncyClient.start(app)
            Provider.HAPP -> HappClient.start(app)
            Provider.HAPP_PLUS -> HappPlusClient.start(app)
            else -> activeProvider.extra?.start(app)
        }
        if (startAttempts == 3) {
            vpnAlerted = true
            Notifications.alertVpn(app, activeProvider)
        }
    }

    private fun startByeDpi(app: Context) {
        val pkg = resolveByeDpiPackage(app) ?: return
        val sent = ByeDpiClient.start(app, pkg)
        Log.i(TAG, "ByeByeDPI start -> $pkg, попытка $startAttempts, отправлено=$sent")
    }

    private fun stopProvider(provider: Provider) {
        val app = appContext ?: return
        if (provider.oneButton && (vpn?.isVpnUp() != true || !stopPress.allow(SystemClock.elapsedRealtime()))) return
        when (provider) {
            Provider.BYEDPI -> {
                val pkg = resolveByeDpiPackage(app) ?: return
                if (vpn?.isVpnUp() == true) {
                    ByeDpiClient.stop(app, pkg)
                    ByeDpiClient.killProcess(app, pkg)
                }
            }

            Provider.PRIZRAK -> PrizrakClient.stop(app)
            Provider.INCY -> IncyClient.stop(app)
            Provider.HAPP -> HappClient.stop(app)
            Provider.HAPP_PLUS -> HappPlusClient.stop(app)
            else -> provider.extra?.stop(app)
        }
    }

    /** Останавливает VPN, запущенный вручную (например, перед сессией браузера). */
    private fun stopExternalVpn(app: Context, own: Provider) {
        if (vpn?.isVpnUp() != true) return
        val owner = providerForPackage(app, ownerPackage(app))
        if (owner != Provider.NONE && owner != own) stopProvider(owner)
        mainHandler.removeCallbacks(stopOthersRunnable)
        if (owner == Provider.NONE && own == Provider.NONE) stopOthers(app)
        // «Стоп» выполняется не мгновенно: остальных трогаем, только если VPN так и не погас.
        else mainHandler.postDelayed(stopOthersRunnable, 3_000L)
    }

    private val stopOthersRunnable = Runnable {
        val app = appContext ?: return@Runnable
        if (vpn?.isVpnUp() == true) stopOthers(app)
    }

    private fun ownerPackage(app: Context): String? = vpn?.activeVpnUid()?.let { owner ->
        try {
            app.packageManager.getPackagesForUid(owner)?.firstOrNull()
        } catch (e: Exception) {
            null
        }
    }

    /** Страховка: владелец сети мог не определиться на прошивке Honor. */
    private fun stopOthers(app: Context) {
        // Останавливаем известные VPN, кроме тех, где та же команда может и включить.
        if (IncyClient.isInstalled(app)) IncyClient.stop(app)
        if (PrizrakClient.isInstalled(app)) PrizrakClient.stop(app)
        if (HappClient.isInstalled(app)) HappClient.stop(app)
        Provider.entries.filterNot { it.oneButton }.mapNotNull { it.extra }
            .forEach { if (it.isInstalled(app)) it.stop(app) }
        val byeDpi = resolveByeDpiPackage(app) ?: return
        ByeDpiClient.stop(app, byeDpi)
        ByeDpiClient.killProcess(app, byeDpi)
    }

    private fun providerForPackage(app: Context, packageName: String?): Provider {
        if (packageName == null) return Provider.NONE
        if (packageName == resolveByeDpiPackage(app)) return Provider.BYEDPI
        if (packageName == PrizrakClient.PACKAGE) return Provider.PRIZRAK
        if (packageName == IncyClient.PACKAGE) return Provider.INCY
        if (packageName == HappClient.findPackage(app)) return Provider.HAPP
        if (packageName == HappPlusClient.PACKAGE) return Provider.HAPP_PLUS
        return Provider.entries.firstOrNull { it.extra?.packageName == packageName } ?: Provider.NONE
    }

    /**
     * «Призрак Box» после START показывает свой экран поверх Telegram.
     * Возвращаем пользователя назад, как только убедимся, что сверху именно Призрак.
     */
    private val dismissPrizrak = object : Runnable {
        override fun run() {
            if (activeProvider != Provider.PRIZRAK || core?.targetActive != true) return
            // Экран Призрака может появиться не сразу, поэтому проверяем несколько раз.
            val watcher = AppWatcherService.instance
            if (watcher?.topPackage() == PrizrakClient.PACKAGE) watcher.performBack()
            if (prizrakBackAttempts++ < 2) {
                mainHandler.postDelayed(this, 900L)
            }
        }
    }

    private fun schedulePrizrakDismiss() {
        prizrakBackAttempts = 0
        mainHandler.removeCallbacks(dismissPrizrak)
        mainHandler.postDelayed(dismissPrizrak, 1_200L)
    }

    @Synchronized
    fun onTick() {
        val app = appContext ?: return
        val p = prefs ?: return
        val c = core ?: return

        if (!p.enabled) {
            WatchdogService.stop(app)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val up = vpn?.isVpnUp() == true
        AutomationState.vpnUp = up

        HealthMonitor.onTick(app, c.targetActive, up)

        if (c.targetActive) {
            if (screenOff && !p.screenOffKeepVpn) return
            // Провайдер пересчитывается при входе в приложение и смене настроек (reload*),
            // а не на каждом тике: resolveProvider ходит в PackageManager.
            if (desiredProvider == Provider.NONE) {
                applyProvider(c.lastTargetPackage)
                return
            }
            if (up) {
                recordStarted()
                startAttempts = 0
                if (vpnAlerted) {
                    vpnAlerted = false
                    Notifications.cancel(app, Notifications.ID_VPN)
                }
            } else {
                startActiveIfDue()
            }
            return
        }

        if (!c.hasState()) {
            // Сервис остаётся foreground, чтобы автоматизация пережила выгрузку.
            return
        }

        if (!c.shouldStop(now)) {
            return
        }

        if (ownProvider() == Provider.NONE) {
            // VPN поднят не нами — не трогаем его. Наш, если был, уже погас.
            if (journal.isOpen) recordStop(app, "VPN уже был выключен", c.lastTargetPackage)
            finishCycle(c)
            return
        }

        leaveNow(app, c)
    }

    /** Вышли из приложения: выключаем свой VPN. Что он погас, проследит [stopGuard]. */
    private fun leaveNow(app: Context, c: AutomationCore) {
        val up = vpn?.isVpnUp() == true
        val wasUp = ownWorking()
        val target = c.lastTargetPackage
        stopOwn()
        if (wasUp) recordStop(app, if (up) "Выход из приложения" else "VPN уже был выключен", target)
        finishCycle(c)
    }

    fun isTargetActive(): Boolean = core?.targetActive == true

    /** Есть ли сценарий, ради которого стоит тикать: цель на экране или пауза перед выключением. */
    fun needsTick(): Boolean = core?.hasState() == true

    /**
     * Службу доступности выключили или система её отвязала. Без неё мы больше не узнаем,
     * когда приложение закроется, поэтому лучше погасить VPN, чем оставить его навсегда.
     */
    @Synchronized
    fun onWatcherDisabled() {
        val app = appContext ?: return
        val p = prefs ?: return
        val wasUp = ownWorking()
        val target = core?.lastTargetPackage
        core?.reset()
        AutomationState.watchdogRunning = false
        if (p.enabled) {
            stopOwn()
            if (wasUp) recordStop(app, "Служба доступности отключилась", target)
        }
        desiredProvider = Provider.NONE
        // Сторожа сейчас остановим, поэтому предупредить некому, кроме нас. Пауза — на случай перепривязки.
        mainHandler.postDelayed({
            HealthMonitor.onPermissions(app, AppWatcherService.isOperational(app), p.enabled)
        }, 4_000L)
        WatchdogService.stop(app)
        Notifications.cancel(app, Notifications.ID_VPN)
        Notifications.cancel(app, Notifications.ID_STRATEGY)
        Notifications.cancel(app, Notifications.ID_NO_INTERNET)
    }

    private fun finishCycle(core: AutomationCore) {
        val app = appContext ?: return
        mainHandler.removeCallbacks(stopDeadlineRunnable)
        core.markStopped()
        activeProvider = Provider.NONE
        abandonedProvider = Provider.NONE
        returningProvider = Provider.NONE
        desiredProvider = Provider.NONE
        pendingStart = false
        mainHandler.removeCallbacks(providerStarter)
        mainHandler.removeCallbacks(dismissPrizrak)
        Notifications.cancel(app, Notifications.ID_VPN)
        Notifications.cancel(app, Notifications.ID_STRATEGY)
        Notifications.cancel(app, Notifications.ID_NO_INTERNET)
    }

    private fun resolveProvider(target: String?): Provider {
        val app = appContext ?: return Provider.BYEDPI
        val p = prefs ?: return Provider.BYEDPI
        val prizrakInstalled = PrizrakClient.isInstalled(app)

        return when (p.vpnMode) {
            Prefs.VPN_MODE_BYEDPI -> Provider.BYEDPI
            Prefs.VPN_MODE_CUSTOM -> VpnAppRegistry.find(app, p.customVpnPackage)?.provider ?: Provider.BYEDPI

            else -> {
                val custom = VpnAppRegistry.find(app, p.customVpnPackage)
                if (custom != null && target != null && target in p.vpnTargets) {
                    custom.provider
                } else if (target != null && TargetPackages.isTelegram(target) && prizrakInstalled) {
                    Provider.PRIZRAK
                } else {
                    Provider.BYEDPI
                }
            }
        }
    }

    private fun resolveByeDpiPackage(app: Context): String? {
        val p = prefs ?: return null
        // Запомненный пакет могли удалить.
        p.byeDpiPackage?.takeIf { TargetPackages.isInstalled(app, it) }?.let { return it }
        return ByeDpiClient.findPackage(app)?.also { p.byeDpiPackage = it }
    }

    private fun rebuild() {
        val p = prefs ?: return
        val old = core
        val fresh = AutomationCore(p.targetsForMode(), neutral, p.graceMs)
        old?.let { fresh.restore(it.targetActive, it.lastTargetPackage, it.pendingStopAt()) }
        core = fresh
        scheduleStopDeadline()
    }

    private fun buildNeutralPackages(app: Context): Set<String> {
        val set = mutableSetOf(
            app.packageName,
            "android",
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )
        ByeDpiClient.findPackage(app)?.let { set += it }
        set += PrizrakClient.PACKAGE
        set += IncyClient.PACKAGE
        HappClient.findPackage(app)?.let { set += it }
        if (HappPlusClient.isInstalled(app)) set += HappPlusClient.PACKAGE
        ExtraVpnClient.entries.forEach { set += it.packageName }
        try {
            val imm = app.getSystemService(InputMethodManager::class.java)
            imm?.enabledInputMethodList?.forEach { set += it.packageName }
        } catch (e: Exception) {
            Log.w(TAG, "Не удалось получить список клавиатур", e)
        }
        return set
    }
}
