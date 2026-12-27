package ru.dsh.byediautostart

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * «VK Видео без рекламы»: локальный VPN только для VK Видео. В туннель попадают его DNS-запросы и обращения
 * к рекламным серверам — им отвечаем отказом. Само видео идёт напрямую, наружу ничего не отправляется.
 * Когда включаться, решает [VkAdFilter].
 */
class VkAdFilterService : VpnService() {

    @Volatile private var tun: ParcelFileDescriptor? = null
    /** Очередь ограничена: при плохой связи старые запросы не должны держать новые, приложение их повторит. */
    private val pool = ThreadPoolExecutor(
        8, 8, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(64), ThreadPoolExecutor.DiscardOldestPolicy(),
    )
    private val store by lazy { getSharedPreferences("vk_ad_filter", Context.MODE_PRIVATE) }
    private lateinit var learner: AdLearner

    override fun onCreate() {
        super.onCreate()
        learner = AdLearner(
            store.getStringSet("usual", emptySet()).orEmpty().toSet(),
            store.getStringSet("found", emptySet()).orEmpty().toSet(),
            store.getStringSet("unproven", emptySet()).orEmpty().toSet(),
            store.getLong("proven_ms", 0L),
            SystemClock.elapsedRealtime(),
        )
        VkScreen.reset()
        learning = Learning()
    }

    /** Последний настоящий DNS не ответил: видео стоит из-за связи. */
    @Volatile private var dnsFailed = false
    @Volatile private var dnsAnsweredAt = 0L

    /** Подсказки с экрана от [VkScreen]: по ним находим новые рекламные адреса. */
    inner class Learning {
        fun ad(started: Boolean, now: Long) {
            if (started) {
                val found = learner.onAd(now)
                if (found.isNotEmpty()) Log.i(TAG, "Новые рекламные адреса: $found")
                save()
            }
            learner.onAdGoesOn(now)
        }

        fun online() = !dnsFailed && realNetwork() != null

        fun quiet(now: Long) {
            if (learner.settle(now)) save()
        }

        fun broken(now: Long) {
            val undone = learner.onBroken(now)
            if (undone.isEmpty()) return
            Log.i(TAG, "Видео не играет, адреса снова открыты: $undone")
            save()
        }

        fun save() =
            store.edit().putLong("proven_ms", learner.provenMs(SystemClock.elapsedRealtime()))
                .putStringSet("usual", learner.clean).putStringSet("found", learner.learned)
                .putStringSet("unproven", learner.unproven).apply()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            close()
            stopSelf()
        } else if (tun == null) {
            // prepare() заодно забирает VPN себе, поэтому зовём её только перед самым включением.
            noConsent = prepare(this) != null
            if (noConsent) stopSelf() else open()
        }
        return START_NOT_STICKY
    }

    /** Сначала туннель с прошлыми адресами — VK Видео ждать не станет, затем уточняем их. */
    private fun open() {
        val known = store.getStringSet("servers", emptySet()).orEmpty()
        if (!establish(known)) {
            close()
            stopSelf()
            return
        }
        pool.execute {
            val fresh = adAddresses()
            if (fresh.isEmpty()) return@execute
            store.edit().putStringSet("servers", fresh).apply()
            if (!known.containsAll(fresh)) synchronized(this) { if (tun != null) establish(fresh) }
        }
    }

    @Synchronized
    private fun establish(servers: Set<String>): Boolean {
        val fd = try {
            val builder = Builder().setSession(getString(R.string.vk_ads_title))
                .addAddress("10.111.0.1", 32)
                .addDnsServer(DNS)
                .addRoute(DNS, 32)
                .allowFamily(OsConstants.AF_INET6)
                .addAllowedApplication(VkAdFilter.PACKAGE)
            (servers + BYPASS_DNS).forEach { builder.addRoute(it, 32) }
            if (android.os.Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
            builder.establish()
        } catch (e: Exception) {
            Log.w(TAG, "Фильтр не включился", e)
            null
        } ?: return false
        tun = fd // прежний туннель закроет его собственный поток
        running = true
        Log.i(TAG, "Фильтр включён, адресов: ${servers.size}")
        Thread({ loop(fd) }, "vk-ad-filter").start()
        return true
    }

    /** Ждём пакеты через poll: блокирующее чтение не давало бы туннелю закрыться. */
    private fun loop(fd: ParcelFileDescriptor) {
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buf = ByteArray(32_767)
        val poll = arrayOf(StructPollfd().apply {
            this.fd = fd.fileDescriptor
            events = OsConstants.POLLIN.toShort()
        })
        try {
            while (tun === fd) {
                if (Os.poll(poll, 500) <= 0) continue
                val n = input.read(buf)
                if (n <= 0) continue
                handle(buf.copyOf(n), output)
            }
        } catch (e: Exception) {
            Log.i(TAG, "Туннель закрыт: ${e.message}")
        } finally {
            // Сбой, а не выключение: сбрасываем состояние, чтобы [VkAdFilter] включил фильтр снова.
            synchronized(this) { if (tun === fd) close() }
            fd.close()
        }
    }

    /** Отказ отвечаем сразу, в очередь идут только запросы к настоящему DNS. */
    private fun handle(p: ByteArray, output: FileOutputStream) {
        try {
            if (!AdPackets.isIpv4(p)) return
            if (AdPackets.isTcp(p)) {
                write(output, AdPackets.refuse(p))
                return
            }
            val query = AdPackets.dnsQuery(p) ?: return
            val name = AdPackets.name(query) ?: return
            if (AdPackets.isBlocked(name) || learner.isBlocked(name)) {
                Log.i(TAG, "Закрыт $name")
                write(output, AdPackets.udpReply(p, AdPackets.missing(query)))
                return
            }
            learner.onAsked(name, SystemClock.elapsedRealtime())
            pool.execute {
                try {
                    forward(query)?.let { write(output, AdPackets.udpReply(p, it)) }
                } catch (e: Exception) {
                    Log.w(TAG, "DNS не спрошен: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Запрос не обработан: ${e.message}")
        }
    }

    private fun write(output: FileOutputStream, packet: ByteArray?) {
        if (packet == null) return
        try {
            synchronized(output) { output.write(packet) }
        } catch (e: Exception) {
            Log.w(TAG, "Ответ не записан: ${e.message}")
        }
    }

    private fun adAddresses(): Set<String> {
        val network = realNetwork() ?: return emptySet()
        return AdPackets.AD_SERVERS.flatMap { host ->
            try {
                network.getAllByName(host).filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
            } catch (e: Exception) {
                emptyList()
            }
        }.filterNot { it.startsWith("0.") || it.startsWith("127.") }.toSet()
    }

    /** Обычный запрос — обычному DNS той сети, через которую работает телефон. */
    private fun forward(query: ByteArray): ByteArray? {
        val askedAt = SystemClock.elapsedRealtime()
        val network = realNetwork() ?: return null.also { dnsFailed = true }
        val servers = getSystemService(ConnectivityManager::class.java).getLinkProperties(network)?.dnsServers.orEmpty()
        val answer = servers.take(2).firstNotNullOfOrNull { ask(network, it, query) }
        if (answer != null) {
            dnsAnsweredAt = SystemClock.elapsedRealtime()
            dnsFailed = false
        } else if (dnsAnsweredAt < askedAt) { // пока этот запрос ждал, другие могли пройти
            dnsFailed = true
        }
        if (answer == null) Log.w(TAG, "DNS не ответил, серверов: ${servers.size}")
        return answer
    }

    /**
     * Сеть, через которую телефон работает сейчас. Само приложение в туннель не входит, поэтому активная для него —
     * настоящая. Перебирать все нельзя: у мобильной связи есть вторая, служебная, и её DNS обычные имена не знает.
     */
    private fun realNetwork(): Network? {
        val cm = getSystemService(ConnectivityManager::class.java)
        val active = cm.activeNetwork ?: return null
        val real = cm.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        return active.takeIf { real == true }
    }

    private fun ask(network: Network, server: InetAddress, query: ByteArray): ByteArray? = try {
        DatagramSocket().use { s ->
            protect(s)
            network.bindSocket(s)
            s.soTimeout = 3_000
            s.send(DatagramPacket(query, query.size, server, 53))
            val r = DatagramPacket(ByteArray(4_096), 4_096)
            s.receive(r)
            r.data.copyOf(r.length)
        }
    } catch (e: Exception) {
        null
    }

    private fun close() {
        synchronized(this) {
            tun = null
            running = false
        }
    }

    /** Включился другой VPN. */
    override fun onRevoke() {
        revokedAt = SystemClock.elapsedRealtime()
        close()
        stopSelf()
    }

    override fun onDestroy() {
        close()
        learning?.save()
        learning = null
        pool.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VkAdFilter"
        const val REVOKE_PAUSE_MS = 5_000L
        private const val ACTION_STOP = "stop"
        private const val DNS = "10.111.0.2"
        private val BYPASS_DNS = setOf("1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "77.88.8.8", "77.88.8.1")

        /** Есть, пока служба работает. */
        @Volatile var learning: Learning? = null
            private set

        @Volatile var running = false
            private set

        /** Когда VPN забрал кто-то другой: его туннель виден не сразу, и мы не должны отобрать VPN обратно. */
        @Volatile var revokedAt = -REVOKE_PAUSE_MS
            private set

        /** Android не разрешил приложению VPN — карточка на главном экране попросит ещё раз. */
        @Volatile var noConsent = false

        fun start(context: Context) = send(context, null)

        fun stop(context: Context) {
            if (learning != null) send(context, ACTION_STOP)
        }

        private fun send(context: Context, action: String?) {
            try {
                context.startService(Intent(context, VkAdFilterService::class.java).setAction(action))
            } catch (e: Exception) {
                Log.w(TAG, "Служба не запустилась", e)
            }
        }
    }
}
