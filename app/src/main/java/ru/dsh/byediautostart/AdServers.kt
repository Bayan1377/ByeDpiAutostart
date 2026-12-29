package ru.dsh.byediautostart

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import java.net.Inet4Address
import java.util.concurrent.atomic.AtomicBoolean

/** Адреса рекламных серверов: узнаём заранее, чтобы фильтр включался сразу с ними. */
object AdServers {
    private const val FRESH_MS = 6 * 3_600_000L
    private val busy = AtomicBoolean()

    private fun store(context: Context) = context.getSharedPreferences("vk_ad_filter", Context.MODE_PRIVATE)

    fun known(context: Context): Set<String> = SavedAddresses.addresses(saved(context), System.currentTimeMillis())

    private fun saved(context: Context) = store(context).getStringSet("servers", emptySet()).orEmpty().toSet()

    /** Фильтр включили или телефон разблокировали: обновляем адреса, если они давно не проверялись. */
    fun prepare(context: Context) {
        val app = context.applicationContext
        val age = System.currentTimeMillis() - store(app).getLong("servers_at", 0L)
        if (age in 0 until FRESH_MS || !busy.compareAndSet(false, true)) return
        Thread({
            try {
                if (refresh(app).isNotEmpty()) Log.i("VkAdFilter", "Рекламные адреса готовы: ${known(app).size}")
            } catch (e: Exception) {
                Log.w("VkAdFilter", "Рекламные адреса не получены: ${e.message}")
            } finally {
                busy.set(false)
            }
        }, "vk-ad-servers").start()
    }

    /** Спрашивает адреса у сети и добавляет к прежним. Возвращает полученные сейчас. Не для главного потока. */
    fun refresh(context: Context): Set<String> {
        val network = realNetwork(context) ?: return emptySet()
        val fresh = AdPackets.AD_SERVERS.flatMap { host ->
            try {
                network.getAllByName(host).filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
            } catch (e: Exception) {
                emptyList()
            }
        }.filterNot { it.startsWith("0.") || it.startsWith("127.") }.toSet()
        if (fresh.isNotEmpty()) synchronized(this) {
            val now = System.currentTimeMillis()
            store(context).edit().putStringSet("servers", SavedAddresses.merge(saved(context), fresh, now))
                .putLong("servers_at", now).apply()
        }
        return fresh
    }

    /**
     * Сеть, через которую телефон работает сейчас. Само приложение в туннель не входит, поэтому активная для него —
     * настоящая. Перебирать все нельзя: у мобильной связи есть вторая, служебная, и её DNS обычные имена не знает.
     */
    fun realNetwork(context: Context): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val active = cm.activeNetwork ?: return null
        val real = cm.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        return active.takeIf { real == true }
    }
}
