package ru.dsh.byediautostart

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Рисует полупрозрачную карточку под системным статус-баром (время, батарея, значки)
 * и включает edge-to-edge, чтобы она была видна за иконками.
 */
object StatusBarCard {

    fun apply(activity: Activity, root: ViewGroup) {
        if (root is LinearLayout && root.getTag(R.id.status_bar_card_tag) == true) return

        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        activity.window.statusBarColor = Color.TRANSPARENT
        activity.window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(activity.window, root).isAppearanceLightStatusBars =
            !Prefs(activity).darkTheme
        WindowInsetsControllerCompat(activity.window, root).isAppearanceLightNavigationBars =
            !Prefs(activity).darkTheme

        val prefs = Prefs(activity)
        val transparency = prefs.cardTransparency
        val alpha = ((100 - transparency) * 255 / 100).coerceIn(0, 255)
        val base = ContextCompat.getColor(activity, R.color.card_bg)
        val stroke = ContextCompat.getColor(activity, R.color.card_stroke)
        val density = activity.resources.displayMetrics.density
        val card = View(activity).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 28 * density
                setColor(Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base)))
                setStroke((1 * density).toInt(), stroke)
            }
        }

        val initialHeight = (24 * density).toInt()
        if (root is LinearLayout) {
            root.addView(
                card,
                0,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    initialHeight,
                ).apply { setMargins((12 * density).toInt(), 0, (12 * density).toInt(), 0) },
            )
            root.setTag(R.id.status_bar_card_tag, true)
            val baseBottom = root.paddingBottom
            ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
                val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
                if (top > 0) {
                    val params = card.layoutParams
                    if (params.height != top) {
                        params.height = top
                        card.layoutParams = params
                    }
                }
                val bottom = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
                ).bottom
                val targetBottom = baseBottom + bottom
                if (root.paddingBottom != targetBottom) {
                    root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, targetBottom)
                }
                insets
            }
            ViewCompat.requestApplyInsets(root)
        }
    }
}
