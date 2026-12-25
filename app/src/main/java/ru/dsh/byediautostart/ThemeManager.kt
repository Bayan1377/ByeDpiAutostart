package ru.dsh.byediautostart

import android.content.Context
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat

/**
 * Два оформления: classic — прежний вид приложения, neon — новая космическая тема.
 * Выбор палитры и прозрачности убран; акцент всегда бирюзовый.
 */
object ThemeManager {

    fun isNeon(context: Context): Boolean = Prefs(context).themeStyle == "neon"

    fun apply(prefs: Prefs) {
        val dark = prefs.themeStyle == "neon" || prefs.darkTheme
        val mode = if (dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    fun toggle(activity: AppCompatActivity, prefs: Prefs) {
        prefs.darkTheme = !prefs.darkTheme
        apply(prefs)
        activity.recreate()
    }

    @StyleRes
    fun themeRes(context: Context): Int =
        if (isNeon(context)) R.style.Theme_ByeDpiAutostart_Neon else R.style.Theme_ByeDpiAutostart_Teal

    fun accentColor(context: Context): Int = 
        ContextCompat.getColor(context, if (isNeon(context)) R.color.neon_accent else R.color.palette_teal)

    /** Второй цвет неоновой ленты/обводки. */
    fun ringEndColor(context: Context): Int = ContextCompat.getColor(context, R.color.ring_end)

    /** Всё, от чего зависит вид экрана: если изменилось, экран пересоздаётся. */
    fun styleKey(context: Context): String = with(Prefs(context)) {
        val neon = themeStyle == "neon"
        "$themeStyle/$darkTheme/${if (neon) "cosmic" else "${wallpaperBackground}/${WallpaperBackground.isAvailable()}"}"
    }
}
