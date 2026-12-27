package ru.dsh.byediautostart

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process

/** Состояние системного VPN; [onChange] приходит на главном потоке, когда VPN появился или пропал. */
class VpnMonitor(context: Context, private val onChange: (() -> Unit)? = null) {

    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            onChange?.invoke()
        }

        override fun onLost(network: Network) {
            onChange?.invoke()
        }
    }

    init {
        val manager = cm
        if (manager != null && onChange != null) {
            try {
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    // Builder по умолчанию требует NOT_VPN — с ним события о VPN не приходят.
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                // Без этого не видно VPN, который работает только для выбранных приложений.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) request.setIncludeOtherUidNetworks(true)
                manager.registerNetworkCallback(request.build(), callback, Handler(Looper.getMainLooper()))
            } catch (e: Exception) {
                // На некоторых прошивках VPN-callback недоступен — остаётся опрос раз в 30 секунд.
            }
        }
    }

    /** Работает ли чужой VPN; свой фильтр рекламы VK Видео не считается. */
    fun isVpnUp(): Boolean = detect()

    /** UID приложения, которое сейчас держит VPN-сеть (Android 11+). */
    fun activeVpnUid(): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val manager = cm ?: return null
        return try {
            manager.allNetworks.firstOrNull { network ->
                manager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }?.let { network ->
                manager.getNetworkCapabilities(network)?.ownerUid
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun isOwn(caps: NetworkCapabilities): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) caps.ownerUid == Process.myUid() else VkAdFilterService.running

    private fun detect(): Boolean {
        val manager = cm ?: return false
        return try {
            manager.allNetworks.any { network ->
                val caps = manager.getNetworkCapabilities(network)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true && !isOwn(caps)
            }
        } catch (e: Exception) {
            false
        }
    }
}
