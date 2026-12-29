package ru.dsh.byediautostart

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** Скачивает APK (своё обновление, ByeByeDPI или VPN) внутри приложения, проверяет его и по кнопке открывает установщик. */
object AppUpdateDownloader {
    private const val TAG = "AppUpdateDownloader"
    private val busy = AtomicBoolean(false)

    /** [isValid] — тот ли это файл; если нет, пишем [invalid]. */
    private class Source(val url: String, val invalid: String, val isValid: (File) -> Boolean)

    private fun bySha256(url: String, sha256: String) = Source(url, "контрольная сумма не совпала") {
        Checksum.matches(sha256, Checksum.sha256Hex(it))
    }

    private class Texts(val downloading: String, val readyTitle: String, val ready: String, val button: Int)

    fun download(activity: Activity, url: String, version: String, expectedSha256: String) = start(
        activity,
        Texts(
            activity.getString(R.string.app_update_downloading, version),
            activity.getString(R.string.update_ready_title),
            activity.getString(R.string.app_update_ready, version),
            R.string.app_update_install,
        ),
    ) { bySha256(url, expectedSha256) }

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
        bySha256(release.apkNamed(name), digest)
    }

    /** ByeByeDPI сверяем по подписи автора. */
    fun downloadByeDpi(activity: Activity) = start(
        activity,
        Texts(
            activity.getString(R.string.byedpi_install_downloading),
            "ByeByeDPI",
            activity.getString(R.string.app_download_ready),
            R.string.app_download_install,
        ),
    ) {
        Source(GitHubReleases.latest(UpdateChecker.REPO).preferredApk(), "файл не подписан автором ByeByeDPI") {
            ByeDpiClient.isGenuineApk(activity.applicationContext, it)
        }
    }

    /** Установленный APK больше не нужен, а VPN весит до 100 МБ. */
    fun deleteOld(context: Context) {
        if (DownloadWindow.isOpen) return
        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        apkFile(context).parentFile?.listFiles()?.forEach { if (it.lastModified() < dayAgo) it.delete() }
    }

    // Внутренний кэш: туда не может подложить файл другое приложение.
    private fun apkFile(context: Context) = File(context.cacheDir, "byedpi/autostart-update.apk")

    private fun start(activity: Activity, texts: Texts, source: () -> Source) {
        if (!busy.compareAndSet(false, true)) {
            Toast.makeText(activity, R.string.byedpi_install_busy, Toast.LENGTH_SHORT).show()
            return
        }
        val app = activity.applicationContext
        val cancelled = AtomicBoolean(false)
        val window = DownloadWindow(
            texts.downloading,
            app.getString(R.string.byedpi_install_progress, 0),
            app.getString(texts.button),
        ) { cancelled.set(true) }
        window.show(activity)

        val apk = apkFile(app)
        Thread {
            try {
                val from = source()
                // Уже скачан: выдали разрешение на установку и вернулись — второй раз не качаем.
                if (!apk.exists() || !from.isValid(apk)) {
                    GitHubReleases.download(from.url, apk) { percent ->
                        if (cancelled.get()) throw IOException("отменено")
                        window.progress(app.getString(R.string.byedpi_install_progress, percent))
                    }
                    if (!from.isValid(apk)) {
                        apk.delete()
                        throw IOException(from.invalid)
                    }
                }
                window.ready(texts.readyTitle, texts.ready) { install(it, apk) }
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                window.fail(app.getString(R.string.app_update_failed, e.message ?: ""))
            } finally {
                busy.set(false)
            }
        }.start()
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
