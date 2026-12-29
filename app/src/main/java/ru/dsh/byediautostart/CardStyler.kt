package ru.dsh.byediautostart

import android.content.Context
import android.graphics.Color
import androidx.core.content.ContextCompat

/** Цвет карточек: классический непрозрачный или неоновое «стекло». */
object CardStyler {

    fun cardColor(context: Context): Int {
        if (ThemeManager.isNeon(context)) {
            // Полупрозрачное тёмное стекло, сквозь которое виден космический фон.
            return Color.argb(214, 13, 23, 40)
        }
        return ContextCompat.getColor(context, R.color.card_bg)
    }
}
