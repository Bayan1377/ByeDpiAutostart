package ru.dsh.byediautostart

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** Скачивает APK (своё обновление или VPN) внутри приложения, сверяет SHA-256 и по кнопке открывает установщик. */
object AppUpdateDownloader {
    private const val TAG = "AppUpdateDownloader"
    private val busy = AtomicBoolean(false)

    private class Source(val url: String, val sha256: String)

    private class Texts(val downloading: String, val readyTitle: String, val ready: String, val button: Int)

    fun download(activity: Activity, url: String, version: String, expectedSha256: String) = start(
        activity,
        Texts(
            activity.getString(R.string.app_update_downloading, version),
            activity.getString(R.string.update_ready_title),
            activity.getString(R.string.app_update_ready, version),
            R.string.app_update_install,
        ),
    ) { Source(url, expectedSha256) }

    /** VPN-приложение с GitHub: последний релиз под процессор этого телефона. */
    fun downloadApp(activity: Activity, label: String, repo: String) = start(
        activity,
        Texts(
            activity.getString(R.string.app_download_title, label),
            label,
            activity.getString(R.string.app_download_ready),
            R.string.app_download_install,
        ),
    ) {
        val release = GitHubReleases.latest(repo)
        val name = release.apkNameFor(Build.SUPPORTED_ABIS.first())
        val digest = Checksum.normalizeExpected(release.digestFor(name))
            ?: throw IOException("В релизе нет SHA-256 для $name")
        Source(release.apkNamed(name), digest)
    }

    /** Установленный APK больше не нужен, а VPN весит до 100 МБ. */
    fun deleteOld(context: Context) {
        val apk = apkFile(context)
        if (apk.lastModified() < System.currentTimeMillis() - 24 * 60 * 60 * 1000L) apk.delete()
    }

    // Внутренний кэш: туда не может подложить файл другое приложение.
    private fun apkFile(context: Context) = File(context.cacheDir, "byedpi/autostart-update.apk")

    private fun start(activity: Activity, texts: Texts, source: () -> Source) {
        if (!busy.compareAndSet(false, true)) {
            Toast.makeText(activity, R.string.byedpi_install_busy, Toast.LENGTH_SHORT).show()
            return
        }
        val cancelled = AtomicBoolean(false)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(texts.downloading)
            .setMessage(activity.getString(R.string.byedpi_install_progress, 0))
            .setPositiveButton(texts.button, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { cancelled.set(true) }
            .create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = false

        val apk = apkFile(activity)
        Thread {
            try {
                val from = source()
                // Уже скачан: выдали разрешение на установку и вернулись — второй раз не качаем.
                if (!isValid(apk, from.sha256)) {
                    GitHubReleases.download(from.url, apk) { percent ->
                        if (cancelled.get()) throw IOException("отменено")
                        onUi(activity, dialog) {
                            dialog.setMessage(activity.getString(R.string.byedpi_install_progress, percent))
                        }
                    }
                    if (!isValid(apk, from.sha256)) {
                        apk.delete()
                        throw IOException("контрольная сумма не совпала")
                    }
                }
                onUi(activity, dialog) { showReady(activity, dialog, apk, texts) }
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                onUi(activity, dialog) {
                    dialog.dismiss()
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.app_update_failed, e.message ?: ""),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            } finally {
                busy.set(false)
            }
        }.start()
    }

    private fun isValid(apk: File, sha256: String): Boolean =
        apk.exists() && Checksum.matches(sha256, Checksum.sha256Hex(apk))

    private fun showReady(activity: Activity, dialog: AlertDialog, apk: File, texts: Texts) {
        dialog.setTitle(texts.readyTitle)
        dialog.setMessage(texts.ready)
        // Свой обработчик не закрывает окно: после выдачи разрешения кнопку нажимают ещё раз.
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).apply {
            isEnabled = true
            setOnClickListener { install(activity, apk) }
        }
    }

    /** Экран могли закрыть, пока шло скачивание: тогда диалог трогать нельзя — упадёт. */
    private fun onUi(activity: Activity, dialog: AlertDialog, block: () -> Unit) {
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed && dialog.isShowing) block()
        }
    }

    private fun install(activity: Activity, apk: File) {
        val allowed = activity.packageManager.canRequestPackageInstalls()
        val intent = if (allowed) {
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(
                    FileProvider.getUriForFile(activity, "${activity.packageName}.files", apk),
                    "application/vnd.android.package-archive",
                )
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            Toast.makeText(activity, R.string.app_update_permission, Toast.LENGTH_LONG).show()
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
        }
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "install", e)
            Toast.makeText(activity, R.string.app_update_no_installer, Toast.LENGTH_LONG).show()
        }
    }
}
