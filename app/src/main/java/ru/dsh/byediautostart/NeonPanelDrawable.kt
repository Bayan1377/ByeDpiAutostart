package ru.dsh.byediautostart

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.content.res.Resources

/** Плавающая стеклянная панель навигации с неоновой градиентной обводкой. */
class NeonPanelDrawable : Drawable() {
    private val density = Resources.getSystem().displayMetrics.density
    private val radius = 34f * density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        fill.color = android.graphics.Color.argb(222, 12, 22, 38)
        canvas.drawPath(path, fill)
        val inset = 1f * density
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
        path.reset()
        path.addRoundRect(rect, radius - inset, radius - inset, Path.Direction.CW)
        stroke.shader = LinearGradient(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            intArrayOf(0xFF19DCEB.toInt(), 0xFF6AA5FF.toInt(), 0xFFA24BF0.toInt(), 0xFFD36BFF.toInt()),
            floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP,
        )
        for ((widthDp, alpha) in listOf(6f to 8, 3.5f to 16, 2.2f to 30)) {
            stroke.strokeWidth = widthDp * density
            stroke.alpha = alpha
            canvas.drawPath(path, stroke)
        }
        stroke.strokeWidth = 1.3f * density
        stroke.alpha = 230
        canvas.drawPath(path, stroke)
        stroke.alpha = 255
        stroke.shader = null
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
