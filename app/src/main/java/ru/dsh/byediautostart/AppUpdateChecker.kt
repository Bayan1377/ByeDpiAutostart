package ru.dsh.byediautostart

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.IOException

/** Проверка обновлений самого ByeDpiAutostart по GitHub-релизам. */
object AppUpdateChecker {

    private const val TAG = "AppUpdateChecker"
    private const val REPO = "Bayan1377/ByeDpiAutostart"
    private const val INTERVAL_MS = 12 * 60 * 60_000L
    private const val RETRY_MS = 10 * 60_000L
    /** Программа неделями живёт в памяти, поэтому одной проверки за запуск мало. */
    @Volatile private var nextCheckAt = 0L

    fun checkIfDue(activity: Activity) {
        val now = SystemClock.elapsedRealtime()
        if (now < nextCheckAt) return
        nextCheckAt = now + INTERVAL_MS
        AppUpdateDownloader.deleteOld(activity)
        check(activity, manual = false)
    }

    fun checkNow(activity: Activity) {
        check(activity, manual = true)
    }

    private fun check(activity: Activity, manual: Boolean) {
        val context = activity.applicationContext
        val current = installedVersion(context)
        Thread {
            try {
                val release = fetchLatest()
                val newer = VersionComparator.isNewer(release.version, current)
                if (!newer) {
                    if (manual) {
                        activity.runOnUiThread {
                            if (!(activity.isFinishing || activity.isDestroyed)) {
                                Toast.makeText(activity, R.string.app_update_latest, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    return@Thread
                }
                activity.runOnUiThread {
                    if ((activity.isFinishing || activity.isDestroyed)) {
                        nextCheckAt = 0L // экран пересоздан — предложим на новом
                        return@runOnUiThread
                    }
                    showDialog(activity, release)
                }
            } catch (e: Exception) {
                Log.w(TAG, "check failed", e)
                if (!manual) nextCheckAt = SystemClock.elapsedRealtime() + RETRY_MS
                if (manual) {
                    activity.runOnUiThread {
                        if (!(activity.isFinishing || activity.isDestroyed)) {
                            Toast.makeText(activity, R.string.app_update_error, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }.start()
    }

    private fun showDialog(activity: Activity, release: Release) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.app_update_title)
            .setMessage("${activity.getString(R.string.app_update_text, release.version)}\n\n${release.notes}".trim())
            .setPositiveButton(R.string.app_update_download) { _, _ ->
                AppUpdateDownloader.download(activity, release.apkUrl, release.version, release.sha256)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun fetchLatest(): Release {
        val latest = GitHubReleases.latest(REPO)
        if (latest.version.isBlank()) throw IOException("Нет версии")
        val name = "ByeDpiAutostart.apk"
        val digest = Checksum.normalizeExpected(latest.digestFor(name))
            ?: throw IOException("В релизе нет SHA-256 для $name")
        return Release(latest.version, latest.apkNamed(name), digest, latest.notes)
    }

    private fun installedVersion(context: android.content.Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        ""
    }

    private data class Release(val version: String, val apkUrl: String, val sha256: String, val notes: String)
}
