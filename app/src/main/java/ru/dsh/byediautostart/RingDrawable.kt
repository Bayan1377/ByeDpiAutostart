package ru.dsh.byediautostart

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/** Кольцо состояния VPN: переход двух цветов и неподвижное свечение (glow = 0 — без него). */
class RingDrawable(
    private val from: Int,
    private val to: Int,
    private val stroke: Float,
    private val inset: Float,
    private val glow: Float,
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onBoundsChange(bounds: Rect) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val mid = ColorUtils.blendARGB(from, to, 0.5f)
        paint.shader = SweepGradient(cx, cy, intArrayOf(mid, to, mid, from, mid), null).apply {
            // Первый цвет — слева сверху, второй — справа снизу.
            setLocalMatrix(Matrix().apply { setRotate(-45f, cx, cy) })
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val radius = minOf(b.width(), b.height()) / 2f - inset - stroke / 2f
        if (radius <= 0f) return
        if (glow > 0f) {
            // Полупрозрачные обводки вместо размытия: одинаково на всех версиях Android и дёшево.
            paint.alpha = 16
            for (i in 1..GLOW_STEPS) {
                paint.strokeWidth = stroke + glow * 2f * i / GLOW_STEPS
                canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), radius, paint)
            }
        }
        paint.alpha = 255
        paint.strokeWidth = stroke
        canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), radius, paint)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val GLOW_STEPS = 10
    }
}
