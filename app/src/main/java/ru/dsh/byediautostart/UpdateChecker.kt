package ru.dsh.byediautostart

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Раз в сутки проверяет GitHub-релизы ByeByeDPI и сразу скачивает APK.
 * Установку подтверждает пользователь: Android не разрешает ставить APK молча.
 */
@SuppressLint("StaticFieldLeak")
object UpdateChecker {

    private const val TAG = "UpdateChecker"
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val RETRY_MS = 10 * 60_000L
    const val REPO = "romanvht/ByeByeDPI"
    private const val APK_MIME = "application/vnd.android.package-archive"

    enum class Status { IDLE, CHECKING, DOWNLOADING, READY, NEED_PERMISSION, ERROR }

    data class UiState(
        val status: Status = Status.IDLE,
        val version: String = "",
        val progress: Int = 0,
        val message: String = "",
    )

    @Volatile
    var state: UiState = UiState()
        private set

    private val executor = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    /** Сеть подвела: на каждом возврате на экран не повторяем. */
    @Volatile private var retryAt = 0L
    private var app: Context? = null
    private var prefs: Prefs? = null

    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        prefs = Prefs(app!!)
        restoreReady()
    }

    fun maybeCheck(context: Context) {
        init(context)
        val p = prefs ?: return
        if (!p.enabled) return
        if (state.status != Status.IDLE) return
        if (System.currentTimeMillis() - p.lastUpdateCheck < DAY_MS || SystemClock.elapsedRealtime() < retryAt) return
        if (ByeDpiClient.findPackage(app!!) == null) return
        check(manual = false)
    }

    fun retry(context: Context) {
        init(context)
        if (state.status == Status.ERROR) check(manual = true)
    }

    /** После установки APK убирает устаревшую карточку и скачанный файл. */
    fun refreshAfterInstall(context: Context) {
        init(context)
        val p = prefs ?: return
        val version = p.downloadedVersion ?: return
        val pkg = ByeDpiClient.findPackage(context) ?: return
        if (!VersionComparator.isNewer(version, installedVersion(context, pkg))) {
            deleteOld(null)
            p.downloadedVersion = null
            p.downloadedPath = null
            if (state.status == Status.READY || state.status == Status.NEED_PERMISSION) {
                state = UiState(Status.IDLE)
            }
        }
    }

    fun install(context: Context) {
        init(context)
        val appContext = app ?: return
        val p = prefs ?: return
        val path = p.downloadedPath ?: run {
            state = UiState(Status.ERROR, message = "Файл обновления не найден")
            return
        }
        val file = File(path)
        if (!file.exists()) {
            state = UiState(Status.ERROR, message = "Файл обновления удалён")
            return
        }

        if (!appContext.packageManager.canRequestPackageInstalls()) {
            state = UiState(Status.NEED_PERMISSION, version = p.downloadedVersion.orEmpty())
            openInstallPermission(appContext)
            return
        }

        try {
            val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
        } catch (e: Exception) {
            state = UiState(Status.ERROR, message = "Не удалось открыть установщик")
            Log.e(TAG, "install", e)
        }
    }

    private fun check(manual: Boolean) {
        if (!busy.compareAndSet(false, true)) return
        val appContext = app ?: return
        val p = prefs ?: return
        state = UiState(Status.CHECKING)

        executor.execute {
            try {
                val pkg = ByeDpiClient.findPackage(appContext)
                if (pkg == null) {
                    state = UiState(Status.IDLE)
                    return@execute
                }
                val release = fetchLatest()
                p.lastUpdateCheck = System.currentTimeMillis()

                val installed = installedVersion(appContext, pkg)
                if (!VersionComparator.isNewer(release.version, installed)) {
                    state = UiState(Status.IDLE)
                    return@execute
                }

                val file = fileFor(release.version)
                if (file.exists() && validate(file, pkg)) {
                    markReady(file, release.version)
                    return@execute
                }
                download(release, file, pkg)
            } catch (e: Exception) {
                Log.w(TAG, "check failed", e)
                retryAt = SystemClock.elapsedRealtime() + RETRY_MS
                state = if (manual) {
                    UiState(Status.ERROR, message = e.message ?: "Нет связи с GitHub")
                } else {
                    // Ежедневная фоновая проверка не должна пугать карточкой из-за плохой сети.
                    UiState(Status.IDLE)
                }
            } finally {
                busy.set(false)
            }
        }
    }

    private fun fetchLatest(): Release {
        val latest = GitHubReleases.latest(REPO)
        if (latest.version.isBlank()) throw IOException("Не удалось разобрать версию")
        return Release(latest.version, latest.preferredApk())
    }

    private fun download(release: Release, target: File, pkg: String) {
        deleteOld(target)
        state = UiState(Status.DOWNLOADING, version = release.version, progress = 0)
        GitHubReleases.download(release.url, target) { percent ->
            state = UiState(Status.DOWNLOADING, release.version, percent)
        }
        if (!validate(target, pkg)) {
            target.delete()
            throw IOException("Подпись APK не совпадает с установленным ByeByeDPI")
        }
        markReady(target, release.version)
    }

    private fun markReady(file: File, version: String) {
        val p = prefs ?: return
        p.downloadedVersion = version
        p.downloadedPath = file.absolutePath
        state = UiState(Status.READY, version)
    }

    private fun restoreReady() {
        val p = prefs ?: return
        val path = p.downloadedPath ?: return
        val version = p.downloadedVersion ?: return
        val context = app ?: return
        val pkg = ByeDpiClient.findPackage(context)
        val stillNeeded = pkg != null && VersionComparator.isNewer(version, installedVersion(context, pkg))
        if (stillNeeded && File(path).exists()) {
            state = UiState(Status.READY, version)
        } else {
            deleteOld(null)
            p.downloadedPath = null
            p.downloadedVersion = null
        }
    }

    /** Скачанные APK прошлых версий больше не нужны. */
    private fun deleteOld(keep: File?) {
        updatesDir().listFiles()?.forEach { if (it != keep) it.delete() }
    }

    private fun updatesDir() = File(app!!.getExternalFilesDir(null), "updates")

    private fun fileFor(version: String): File {
        val safe = version.filter { it.isLetterOrDigit() || it == '.' || it == '-' }
        return File(updatesDir(), "byedpi-$safe.apk")
    }

    private fun installedVersion(context: Context, pkg: String): String = try {
        context.packageManager.getPackageInfo(pkg, 0).versionName.orEmpty()
    } catch (e: PackageManager.NameNotFoundException) {
        ""
    }

    @Suppress("DEPRECATION")
    private fun validate(file: File, pkg: String): Boolean {
        val context = app ?: return false
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES) ?: return false
        if (archive.packageName != pkg) return false
        val installed = try {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        } catch (e: PackageManager.NameNotFoundException) {
            return false
        }
        val downloaded = archive.signatures?.firstOrNull()?.toByteArray() ?: return false
        val current = installed.signatures?.firstOrNull()?.toByteArray() ?: return false
        return downloaded.contentEquals(current)
    }

    private fun openInstallPermission(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Нет экрана разрешения установки", e)
        }
    }

    private data class Release(val version: String, val url: String)
}
