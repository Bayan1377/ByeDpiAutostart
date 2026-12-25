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

    /** Экраны из готовой разметки в неоновой теме получают тот же космос, прозрачную шапку и шрифт. */
    fun neonScreen(activity: Activity, root: View, toolbar: View) {
        if (!ThemeManager.isNeon(activity)) return
        apply(activity, root)
        toolbar.background = null
        root.viewTreeObserver.addOnGlobalLayoutListener { Face.apply(root) }
    }

    fun apply(activity: Activity, root: View) {
        val prefs = Prefs(activity)
        if (prefs.themeStyle == "neon") {
            // Новая неоновая тема: космический фон рисуется кодом, обои не используются.
            root.background = CosmicBackgroundDrawable()
            return
        }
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
            val scrim = ColorDrawable(
                if (prefs.darkTheme) Color.argb(110, 0, 0, 0)
                else Color.argb(70, 255, 255, 255),
            )
            root.background = LayerDrawable(arrayOf(wallpaper, scrim))
        } catch (e: Exception) {
            root.setBackgroundResource(R.drawable.bg_screen)
        }
    }
}
