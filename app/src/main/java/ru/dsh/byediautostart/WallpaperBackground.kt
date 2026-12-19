package ru.dsh.byediautostart

import android.app.Activity
import android.app.WallpaperManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Environment
import android.view.View

/** Обои рабочего стола как фон приложения (под полупрозрачными карточками). */
object WallpaperBackground {

    /**
     * Обои доступны только с Android 11 и только с разрешением «Доступ ко всем файлам»:
     * на более старых системах метода нет вовсе, а без разрешения WallpaperManager
     * не отдаёт картинку.
     */
    fun isAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    fun apply(activity: Activity, root: View) {
        val prefs = Prefs(activity)
        if (!prefs.wallpaperBackground || !isAvailable()) {
            root.setBackgroundResource(R.drawable.bg_screen)
            return
        }
        try {
            val wallpaper = WallpaperManager.getInstance(activity).drawable
            if (wallpaper == null) {
                root.setBackgroundResource(R.drawable.bg_screen)
                return
            }
            // Чем прозрачнее карточки, тем плотнее подложка — текст остаётся читаемым.
            val extra = (prefs.cardTransparency * 1.4).toInt()
            val scrim = ColorDrawable(
                if (prefs.darkTheme) Color.argb((80 + extra).coerceAtMost(190), 0, 0, 0)
                else Color.argb((50 + extra).coerceAtMost(170), 255, 255, 255),
            )
            root.background = LayerDrawable(arrayOf(wallpaper, scrim))
        } catch (e: Exception) {
            root.setBackgroundResource(R.drawable.bg_screen)
        }
    }
}
