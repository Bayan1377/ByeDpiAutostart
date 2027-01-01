package ru.dsh.byediautostart

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Чинит зависание роликов YouTube. Провайдер закрывает часть адресов видеосерверов, и узнать, какие
 * из них выдаст YouTube, нельзя. Поэтому через стратегию ByeByeDPI ведём все видеосерверы на один рабочий
 * адрес, следим за ним и меняем, если он замолчал.
 */
object VideoServers {
    private const val TAG = "VideoServers"
    private const val VIDEO_HOST = "redirector.googlevideo.com"
    /** Под этим именем запрос к серверу не попадает под наше перенаправление. */
    private const val PLAIN_HOST = "www.google.com"
    private val PROXY = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", 1080))
    private const val INTERVAL_MS = 60_000L
    private const val NOTHING_WORKS_MS = 10 * 60_000L
    /** Адреса отвечали, но с этой стратегией не заработали: чаще пробовать незачем, каждая замена прерывает ролик. */
    private const val EXHAUSTED_MS = 60 * 60_000L
    private const val RETRY_MS = 1_000L
    /** ByeByeDPI перезапускается 1–2 с. */
    private const val SETTLE_MS = 5_000L
    private const val TIMEOUT_MS = 3_000
    /** Две команды подряд система склеивает, и вторая теряется. */
    private const val GAP_MS = 500L
    private const val RESTART_TRIES = 8
    private const val FAILURES = 3
    /** Столько замен подряд без удачной проверки: дальше виноват не адрес, а стратегия. */
    private const val MAX_TRIES = 3

    enum class Result { OK, CHANGED, NOTHING_WORKS, NOT_RUNNING }

    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    /** Отдельно от поиска адреса: он бывает долгим, а перезапуск ждать не должен. */
    private val commands = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    /** Растёт с каждой сменой адреса, стратегии или переключателя: начатое раньше уже не действует. */
    @Volatile private var generation = 0
    private var sendAt = 0L
    @Volatile private var nextAt = 0L
    @Volatile private var failures = 0
    @Volatile private var tries = 0
    /** Адреса, которые не заработали за этот просмотр. */
    private val bad: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Идёт просмотр, VPN включён. */
    fun onTick(context: Context) {
        if (SystemClock.elapsedRealtime() < nextAt || !Prefs(context).videoFix) return
        if (AutomationController.workingProvider() != AutomationController.Provider.BYEDPI) return
        check(context.applicationContext, null)
    }

    /** Из приложения вышли: следующее открытие проверим сразу. Паузу «ничего не работает» не сбрасываем. */
    fun onLeft(context: Context) {
        if (nextAt != 0L && Prefs(context).videoIp.isNotEmpty()) nextAt = 0L
        failures = 0
        if (!busy.get()) bad.clear()
    }

    /** Кнопка «Проверить сейчас»; ответ приходит в главный поток. */
    fun checkNow(context: Context, done: (Result) -> Unit) {
        nextAt = 0L
        check(context.applicationContext, done)
    }

    /**
     * Переключатель, автоматизацию или обычную стратегию изменили. В ByeByeDPI пишем, только если там стоит
     * наш адрес: стратегию там могли сменить, а мы об этом ещё не знаем. [force] — стратегию только что прочитали
     * с экрана ByeByeDPI: он сам включается при открытии, поэтому перезапускаем, даже если включили его не мы.
     */
    fun reload(context: Context, force: Boolean = false, delayMs: Long = 0L) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        synchronized(this) {
            forget()
            val routed = prefs.videoRouted
            if (!prefs.videoFix || !prefs.enabled) prefs.videoIp = ""
            if (VideoRoute.isStrategy(prefs.videoStrategy) && (force || routed)) apply(app, prefs, force, delayMs)
        }
        Notifications.cancel(app, Notifications.ID_VIDEO)
    }

    /** Стратегия другая: прежние неудачи и пауза к ней не относятся. */
    @Synchronized
    fun forget() {
        generation++
        nextAt = 0L
        failures = 0
        tries = 0
    }

    private fun check(app: Context, done: ((Result) -> Unit)?) {
        if (!busy.compareAndSet(false, true)) {
            done?.let { main.postDelayed({ check(app, it) }, 1_000L) }
            return
        }
        executor.execute {
            var again = 0L
            var result: Result? = null
            val started = generation
            try {
                val prefs = Prefs(app)
                when {
                    !prefs.videoFix || !prefs.enabled || !VideoRoute.isStrategy(prefs.videoStrategy) ||
                        AutomationController.workingProvider() != AutomationController.Provider.BYEDPI || !proxyListens() ->
                        result = Result.NOT_RUNNING
                    prefs.videoIp.isNotEmpty() && works(VIDEO_HOST, null) -> {
                        failures = 0
                        tries = 0
                        if (works(PLAIN_HOST, prefs.videoIp, video = true)) {
                            remember(app, prefs, prefs.videoIp)
                        } else {
                            // Через общий адрес Google ролики иногда не начинаются: нашёлся видеосервер — берём его.
                            val better = videoServer(app, prefs)
                            if (better != null && replace(app, prefs, started, better) == Result.CHANGED) again = SETTLE_MS
                        }
                        if (again == 0L) nextAt = SystemClock.elapsedRealtime() + INTERVAL_MS
                        result = Result.OK
                    }
                    prefs.videoIp.isNotEmpty() && ++failures < FAILURES -> again = RETRY_MS
                    // Пропал сам интернет: адрес не виноват.
                    !online(app) -> result = Result.NOT_RUNNING
                    else -> {
                        failures = 0
                        result = replace(app, prefs, started)
                        if (result == Result.CHANGED) again = SETTLE_MS
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Проверка не удалась", e)
                result = Result.NOT_RUNNING
            } finally {
                busy.set(false)
            }
            // Повтор отвечает вместо нас; после замены ответ уже есть, а проверка нового адреса идёт молча.
            val answer = result
            if (answer != null && done != null) main.post { done(answer) }
            if (again > 0L) main.postDelayed({ check(app, if (answer == null) done else null) }, again)
        }
    }

    /** [better] — найденный видеосервер взамен работающего общего адреса: тот остаётся запасным. */
    private fun replace(app: Context, prefs: Prefs, started: Int, better: String? = null): Result {
        val old = prefs.videoIp
        if (old.isNotEmpty() && better == null) bad += old
        val exhausted = better == null && ++tries > MAX_TRIES
        val ip = better ?: if (exhausted) null else videoServer(app, prefs)
            ?: resolve(VIDEO_HOST).firstOrNull { it !in bad && works(PLAIN_HOST, it) && works(PLAIN_HOST, it) }
        synchronized(this) {
            // Пока искали, функцию выключили или сменили стратегию: найденное уже не нужно.
            if (started != generation) return Result.NOT_RUNNING
            Log.i(TAG, if (ip == null) "Рабочих адресов нет" else "Меняю адрес видеосервера")
            prefs.videoIp = ip.orEmpty()
            if (ip != null || old.isNotEmpty()) apply(app, prefs)
            nextAt = SystemClock.elapsedRealtime() +
                if (ip != null) SETTLE_MS else if (exhausted) EXHAUSTED_MS else NOTHING_WORKS_MS
        }
        if (ip == null) {
            bad.clear()
            tries = 0
            Notifications.alertVideo(app)
            return Result.NOTHING_WORKS
        }
        Notifications.cancel(app, Notifications.ID_VIDEO)
        val reason = if (old.isEmpty()) R.string.video_history_first else R.string.video_history_changed
        HistoryStore.record(app, app.getString(R.string.video_history), app.getString(reason))
        return Result.CHANGED
    }

    private fun videoServer(app: Context, prefs: Prefs): String? = candidates(app, prefs).firstOrNull {
        it !in bad && works(PLAIN_HOST, it, video = true) && works(PLAIN_HOST, it, video = true)
    }

    /** Сначала уже работавшие в этой сети, затем площадка, которую Google назначил телефону. */
    private fun candidates(app: Context, prefs: Prefs): Sequence<String> = sequence {
        val saved = SavedAddresses.addresses(prefs.videoSaved, System.currentTimeMillis())
        val net = network(app)
        yieldAll(saved.filter { it.startsWith(net) }.map { it.substringAfter(' ') })
        resolve(VIDEO_HOST).firstOrNull()?.let { front ->
            val hosts = VideoRoute.hosts(mapping(front))
            val site = hosts.flatMap(::resolve)
            Log.d(TAG, "Площадка: имён ${hosts.size}, адресов ${site.size}")
            yieldAll(site)
        }
        yieldAll(saved.map { it.substringAfter(' ') })
    }.filter(VideoRoute::isIp).distinct()

    private fun remember(app: Context, prefs: Prefs, ip: String) {
        prefs.videoSaved = SavedAddresses.merge(prefs.videoSaved, setOf("${network(app)} $ip"), System.currentTimeMillis())
    }

    /** Вызывать под замком. Прежние команды, которые ещё ждут очереди, отменяются. */
    private fun apply(app: Context, prefs: Prefs, anyOwner: Boolean = false, delayMs: Long = 0L) {
        val number = ++generation
        val strategy = VideoRoute.strategy(prefs.videoStrategy, prefs.videoIp)
        if (prefs.videoIp.isNotEmpty()) prefs.videoRouted = true
        send(number, delayMs) {
            val pkg = ByeDpiClient.findPackage(app) ?: return@send
            // Перезапуск требует отличия от сохранённой стратегии, поэтому сначала пишем её с лишним пробелом.
            ByeDpiClient.setStrategy(app, pkg, "$strategy ")
            send(number) { restart(app, pkg, strategy, anyOwner, number, RESTART_TRIES) }
        }
    }

    /** В главном потоке и не вплотную к прошлой команде. */
    private fun send(number: Int, delayMs: Long = 0L, command: () -> Unit) = synchronized(this) {
        val now = SystemClock.elapsedRealtime()
        sendAt = maxOf(now + delayMs, sendAt + GAP_MS)
        main.postDelayed({ if (number == generation) command() }, sendAt - now)
        Unit
    }

    /** ByeByeDPI мог сам перезапускаться: ждём, пока VPN поднимется. */
    private fun restart(app: Context, pkg: String, strategy: String, anyOwner: Boolean, number: Int, tries: Int) {
        // Пока ждали, VPN могли выключить: тогда новая стратегия подействует при следующем включении.
        fun allowed() = anyOwner || AutomationController.workingProvider() == AutomationController.Provider.BYEDPI
        if (!allowed()) return saveOnly(app, pkg, strategy)
        commands.execute {
            // Чужой VPN не трогаем: команда включила бы ByeByeDPI вместо него. Свой порт ByeByeDPI открывает, только когда работает.
            val up = VpnMonitor(app).isVpnUp() && proxyListens()
            when {
                up -> main.post {
                    if (number != generation) return@post
                    if (!allowed()) return@post saveOnly(app, pkg, strategy)
                    ByeDpiClient.restart(app, pkg, strategy)
                    done(app)
                }
                tries > 1 -> send(number) { restart(app, pkg, strategy, anyOwner, number, tries - 1) }
                else -> main.post { if (number == generation) saveOnly(app, pkg, strategy) }
            }
        }
    }

    /** Перезапускать нечего: оставляем стратегию без лишнего пробела, ByeByeDPI возьмёт её при включении. */
    private fun saveOnly(app: Context, pkg: String, strategy: String) {
        ByeDpiClient.setStrategy(app, pkg, strategy)
        done(app)
    }

    /** Команды дошли: стоит ли теперь в ByeByeDPI наш адрес. */
    private fun done(app: Context) {
        val prefs = Prefs(app)
        prefs.videoRouted = prefs.videoIp.isNotEmpty()
    }

    private fun resolve(host: String): List<String> = try {
        InetAddress.getAllByName(host).filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
    } catch (e: IOException) {
        emptyList()
    }

    /** Отвечает ли настоящий видеосервер Google. [ip] — конкретный адрес, null — куда ведёт нынешняя стратегия. */
    private fun works(host: String, ip: String?, video: Boolean = false): Boolean = try {
        // Сертификат googlevideo.com показывают только видеосерверы, общий адрес Google — другой.
        connect(host, ip).use { !video || isFor(VIDEO_HOST, it) }
    } catch (e: IOException) {
        Log.d(TAG, "Нет ответа: ${e.message}")
        false
    }

    private fun mapping(ip: String): String = try {
        connect(PLAIN_HOST, ip).use { socket ->
            socket.outputStream.write(
                "GET /report_mapping HTTP/1.1\r\nHost: $VIDEO_HOST\r\nConnection: close\r\n\r\n".toByteArray(),
            )
            socket.inputStream.bufferedReader().lineSequence().take(40).firstOrNull { "=>" in it }.orEmpty()
        }
    } catch (e: IOException) {
        Log.d(TAG, "Площадка неизвестна: ${e.message}")
        ""
    }

    private fun connect(host: String, ip: String?): SSLSocket {
        val raw = Socket(PROXY)
        try {
            raw.soTimeout = TIMEOUT_MS
            // Имя без адреса: его определит сам ByeByeDPI.
            val to = if (ip == null) InetSocketAddress.createUnresolved(host, 443) else InetSocketAddress(ip, 443)
            raw.connect(to, TIMEOUT_MS)
            val socket = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, 443, true) as SSLSocket
            socket.startHandshake()
            // Подменный сервер не примем: видеосервер показывает сертификат googlevideo.com, общий адрес Google — свой.
            if (!isFor(VIDEO_HOST, socket) && !isFor(host, socket)) {
                throw IOException("Сертификат не Google")
            }
            return socket
        } catch (e: Exception) {
            raw.close()
            throw e as? IOException ?: IOException(e)
        }
    }

    private fun isFor(host: String, socket: SSLSocket) =
        HttpsURLConnection.getDefaultHostnameVerifier().verify(host, socket.session)

    private fun proxyListens(): Boolean = try {
        Socket().use { it.connect(PROXY.address(), 1_000) }
        true
    } catch (e: IOException) {
        false
    }

    private fun capabilities(context: Context): NetworkCapabilities? =
        context.getSystemService(ConnectivityManager::class.java)?.let { it.getNetworkCapabilities(it.activeNetwork) }

    private fun online(context: Context) =
        capabilities(context)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    private fun network(context: Context) =
        if (capabilities(context)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) "cell" else "wifi"
}
