package ru.dsh.byediautostart

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.card.MaterialCardView

/** Цвет карточек: классический непрозрачный или неоновое «стекло». */
object CardStyler {

    fun cardColor(context: Context): Int {
        if (ThemeManager.isNeon(context)) {
            // Полупрозрачное тёмное стекло, сквозь которое виден космический фон.
            return Color.argb(214, 13, 23, 40)
        }
        return ContextCompat.getColor(context, R.color.card_bg)
    }

    /** Перекрашивает уже показанные карточки, пока двигают ползунок. */
    fun apply(root: View) {
        if (root is MaterialCardView) root.setCardBackgroundColor(cardColor(root.context))
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) apply(root.getChildAt(i))
        }
    }
}
