package ru.dsh.byediautostart

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.io.File
import java.security.MessageDigest

/**
 * Управление официальным ByeByeDPI через его собственную ToggleActivity.
 *
 * only_start / only_stop — штатные extras, которые используют плитка и ярлыки ByeByeDPI.
 * Интерфейс не открывается: активность объявлена NoDisplay и сразу завершается.
 */
object ByeDpiClient {

    private const val TAG = "ByeDpiClient"
    private const val TOGGLE_SUFFIX = ".activities.ToggleActivity"
    const val OFFICIAL_PACKAGE = "io.github.romanvht.byedpi"

    /** SHA-256 сертификата romanvht (CN=Roman Kostin); снят с установленного v1.8.2 через apksigner. */
    private const val CERT_SHA256 = "77451075acea406406475d74d459883a49a64051faf32e42f718f3f9777a8dfb"

    /**
     * Сертификаты установленного пакета берутся из `signingInfo` (API 28+), а из APK-файла на
     * Android 9–10 — только из `signatures`, поэтому запрашиваем оба флага.
     */
    @Suppress("DEPRECATION")
    private val SIGNATURE_FLAGS =
        if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }

    private val KNOWN_PACKAGES = listOf(
        "io.github.romanvht.byedpi",
        "io.github.romanvht.byedpi.debug",
        "com.byedpi.android",
        "byedpi.android",
    )

    fun findPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in KNOWN_PACKAGES) {
            if (hasToggleActivity(pm, pkg)) return pkg
        }
        for (info in pm.getInstalledPackages(0)) {
            val name = info.packageName.lowercase()
            // Чужой пакет с «byedpi» в имени принимаем только с подписью romanvht.
            if ("byedpi" in name && hasToggleActivity(pm, info.packageName) &&
                isGenuineInstalled(pm, info.packageName)
            ) {
                return info.packageName
            }
        }
        return null
    }

    /** Скачанный APK — ровно официальный ByeByeDPI, подписанный romanvht. */
    fun isGenuineApk(context: Context, file: File): Boolean {
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, SIGNATURE_FLAGS) ?: return false
        return info.packageName == OFFICIAL_PACKAGE && isGenuineCert(signerCerts(info))
    }

    private fun isGenuineInstalled(pm: PackageManager, pkg: String): Boolean = try {
        isGenuineCert(signerCerts(pm.getPackageInfo(pkg, SIGNATURE_FLAGS)))
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    internal fun isGenuineCert(certs: List<ByteArray>): Boolean = certs.any { sha256Hex(it) == CERT_SHA256 }

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Suppress("DEPRECATION")
    private fun signerCerts(info: PackageInfo): List<ByteArray> {
        if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo
            if (signing != null) {
                val certs = if (signing.hasMultipleSigners()) {
                    signing.apkContentsSigners
                } else {
                    signing.signingCertificateHistory
                }
                return certs?.map { it.toByteArray() } ?: emptyList()
            }
        }
        // APK-файл на Android 9–10: signingInfo не заполняется, сертификаты лежат в signatures.
        return info.signatures?.map { it.toByteArray() } ?: emptyList()
    }

    fun start(context: Context, pkg: String): Boolean = send(context, pkg) { putExtra("only_start", true) }

    fun stop(context: Context, pkg: String): Boolean = send(context, pkg) { putExtra("only_stop", true) }

    /** Меняет стратегию; работающий ByeByeDPI возьмёт её после перезапуска. */
    fun setStrategy(context: Context, pkg: String, strategy: String): Boolean =
        send(context, pkg) { putExtra("strategy", strategy).putExtra("only_update", true) }

    /** Перезапускает работающий ByeByeDPI, если стратегия отличается от сохранённой; с той же — выключает VPN. */
    fun restart(context: Context, pkg: String, strategy: String): Boolean =
        send(context, pkg) { putExtra("strategy", strategy) }

    fun openApp(context: Context, pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            Log.e(TAG, "Не удалось открыть $pkg", e)
            false
        }
    }

    /** После остановки VPN процесс ByeByeDPI остаётся в кэше; просим систему его убрать. */
    fun killProcess(context: Context, pkg: String) {
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.killBackgroundProcesses(pkg)
        } catch (e: Exception) {
            Log.w(TAG, "killBackgroundProcesses не сработал", e)
        }
    }

    /** Без NO_USER_ACTION играющее видео решит, что из него выходят, и свернётся в маленькое окно. */
    private fun send(context: Context, pkg: String, extras: Intent.() -> Intent): Boolean {
        val intent = Intent()
            .setComponent(ComponentName(pkg, pkg + TOGGLE_SUFFIX))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            .extras()
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Команда не отправлена", e)
            false
        }
    }

    private fun hasToggleActivity(pm: PackageManager, pkg: String): Boolean = try {
        pm.getActivityInfo(ComponentName(pkg, pkg + TOGGLE_SUFFIX), 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}
