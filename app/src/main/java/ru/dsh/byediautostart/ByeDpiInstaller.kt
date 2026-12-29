package ru.dsh.byediautostart

import android.app.Activity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Предлагает установить ByeByeDPI на новом телефоне/планшете и скачивает APK с GitHub.
 * Молча установить нельзя: Android всегда показывает системный установщик.
 */
object ByeDpiInstaller {

    private const val DAY_MS = 24 * 60 * 60 * 1000L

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
            .setPositiveButton(R.string.byedpi_install_download) { _, _ -> AppUpdateDownloader.downloadByeDpi(activity) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
