package ru.dsh.byediautostart

import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/** Скачивание APK обновления через DownloadManager и запуск системной установки. */
object AppUpdateDownloader {
    private const val FILE_NAME = "updates/ByeDpiAutostart.apk"
    private val handler = Handler(Looper.getMainLooper())

    fun download(activity: Activity, url: String, version: String, expectedSha256: String) {
        try {
            val expected = Checksum.normalizeExpected(expectedSha256)
                ?: throw IllegalArgumentException("Некорректная контрольная сумма")
            val dm = activity.getSystemService(DownloadManager::class.java)
                ?: throw IllegalStateException("DownloadManager недоступен")
            val dest = File(activity.getExternalFilesDir(null), FILE_NAME)
            dest.parentFile?.mkdirs()
            if (dest.exists()) dest.delete()
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("ByeDpiAutostart $version")
                .setDescription("Скачивание обновления")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setMimeType("application/vnd.android.package-archive")
                .setDestinationInExternalFilesDir(activity, null, FILE_NAME)
            val id = dm.enqueue(request)
            val progress = ProgressBar(activity).apply {
                isIndeterminate = false
                max = 100
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            val dialog = MaterialAlertDialogBuilder(activity)
                .setTitle("Скачивание обновления $version")
                .setView(progress)
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            dialog.show()
            val runnable = object : Runnable {
                override fun run() {
                    if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return
                    val cursor = dm.query(DownloadManager.Query().setFilterById(id))
                    try {
                        if (cursor.moveToFirst()) {
                            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                            val done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                            val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                            if (total > 0) progress.progress = ((done * 100) / total).toInt().coerceIn(0, 100)
                            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                progress.isIndeterminate = true
                                dialog.setTitle("Проверка SHA-256…")
                                val apk = File(activity.getExternalFilesDir(null), FILE_NAME)
                                Thread {
                                    val actual = try {
                                        Checksum.sha256Hex(apk)
                                    } catch (e: Exception) {
                                        ""
                                    }
                                    val ok = Checksum.matches(expected, actual)
                                    activity.runOnUiThread {
                                        if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@runOnUiThread
                                        dialog.dismiss()
                                        if (ok) {
                                            install(activity, apk)
                                        } else {
                                            apk.delete()
                                            Toast.makeText(
                                                activity,
                                                "Контрольная сумма APK не совпала — установка отменена",
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                }.start()
                                return
                            }
                            if (status == DownloadManager.STATUS_FAILED) {
                                dialog.dismiss()
                                Toast.makeText(activity, "Ошибка скачивания обновления", Toast.LENGTH_LONG).show()
                                return
                            }
                        }
                    } finally {
                        cursor.close()
                    }
                    handler.postDelayed(this, 400L)
                }
            }
            handler.postDelayed(runnable, 400L)
        } catch (e: Exception) {
            Toast.makeText(activity, "Не удалось скачать обновление", Toast.LENGTH_LONG).show()
        }
    }

    private fun install(activity: Activity, apk: File) {
        if (!apk.exists()) {
            Toast.makeText(activity, "APK не найден", Toast.LENGTH_LONG).show()
            return
        }
        if (!activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, "Разрешите установку приложений из этого источника и повторите обновление", Toast.LENGTH_LONG).show()
            try {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}"),
                    ),
                )
            } catch (_: Exception) {
            }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(activity, "Не удалось открыть установщик", Toast.LENGTH_LONG).show()
        }
    }
}
