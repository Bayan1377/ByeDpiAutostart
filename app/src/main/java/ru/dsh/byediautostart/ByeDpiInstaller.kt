package ru.dsh.byediautostart

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Предлагает установить ByeByeDPI на новом телефоне/планшете и скачивает APK с GitHub.
 * Молча установить нельзя: Android всегда показывает системный установщик.
 */
object ByeDpiInstaller {

    private const val TAG = "ByeDpiInstaller"
    private const val REPO = "romanvht/ByeByeDPI"
    private const val APK_MIME = "application/vnd.android.package-archive"
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val NOT_GENUINE = "файл не подписан автором ByeByeDPI"

    private val executor = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)

    fun maybeOffer(activity: Activity) {
        if (ByeDpiClient.findPackage(activity) != null) return
        val p = Prefs(activity)
        val now = System.currentTimeMillis()
        if (now - p.lastByeDpiPrompt < DAY_MS) return
        p.lastByeDpiPrompt = now
        offer(activity)
    }

    fun offer(activity: Activity) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.byedpi_install_title)
            .setMessage(R.string.byedpi_install_text)
            .setPositiveButton(R.string.byedpi_install_download) { _, _ -> downloadAndInstall(activity) }
            .setNeutralButton(R.string.byedpi_install_site) { _, _ -> ByeDpiClient.openDownloadPage(activity) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun downloadAndInstall(activity: Activity) {
        if (!busy.compareAndSet(false, true)) {
            Toast.makeText(activity, R.string.byedpi_install_busy, Toast.LENGTH_SHORT).show()
            return
        }

        val progress = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.byedpi_install_downloading)
            .setMessage(activity.getString(R.string.byedpi_install_progress, 0))
            .setCancelable(false)
            .create()
        progress.show()

        executor.execute {
            try {
                // Каждый раз качаем заново во внутренний кэш: туда не может подложить файл другое приложение.
                val file = File(activity.cacheDir, "byedpi/byedpi-install.apk")
                GitHubReleases.download(GitHubReleases.latest(REPO).preferredApk(), file) { percent ->
                    onUi(activity) {
                        progress.setMessage(activity.getString(R.string.byedpi_install_progress, percent))
                    }
                }
                if (!ByeDpiClient.isGenuineApk(activity, file)) {
                    file.delete()
                    throw IOException(NOT_GENUINE)
                }
                busy.set(false)
                onUi(activity) {
                    progress.dismiss()
                    install(activity, file)
                }
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                busy.set(false)
                onUi(activity) {
                    progress.dismiss()
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.byedpi_install_failed, e.message ?: ""),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    /** Экран могли закрыть, пока шло скачивание: тогда диалог трогать нельзя — упадёт. */
    private fun onUi(activity: Activity, block: () -> Unit) {
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed) block()
        }
    }

    private fun install(activity: Activity, file: File) {
        if (!ByeDpiClient.isGenuineApk(activity, file)) {
            file.delete()
            Toast.makeText(
                activity,
                activity.getString(R.string.byedpi_install_failed, NOT_GENUINE),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (!activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, R.string.byedpi_install_permission, Toast.LENGTH_LONG).show()
            try {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}"),
                    ),
                )
            } catch (e: Exception) {
                Log.w(TAG, "no unknown sources screen", e)
            }
            return
        }

        try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                activity,
                activity.getString(R.string.byedpi_install_failed, e.message ?: ""),
                Toast.LENGTH_LONG,
            ).show()
            Log.e(TAG, "install failed", e)
        }
    }

}
