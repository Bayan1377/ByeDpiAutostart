package ru.dsh.byediautostart

import android.app.Activity
import android.graphics.Color
import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updateLayoutParams

/** Фон экрана идёт под системные панели, содержимое отступает от них и от выреза камеры. */
object SystemBars {

    fun apply(activity: Activity, root: View, toolbar: View, onInsets: ((Insets) -> Unit)? = null) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        activity.window.statusBarColor = Color.TRANSPARENT
        activity.window.navigationBarColor = Color.TRANSPARENT
        val light = !Prefs(activity).darkTheme && !ThemeManager.isNeon(activity)
        WindowInsetsControllerCompat(activity.window, root).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }

        val toolbarHeight = toolbar.layoutParams.height
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            toolbar.updateLayoutParams { height = toolbarHeight + bars.top }
            toolbar.setPadding(toolbar.paddingLeft, bars.top, toolbar.paddingRight, 0)
            if (onInsets != null) onInsets(bars) else view.setPadding(bars.left, 0, bars.right, bars.bottom)
            // Отступ уже учтён: меню Material не должно добавлять его второй раз.
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
    }
}
