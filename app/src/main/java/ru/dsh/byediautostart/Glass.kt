package ru.dsh.byediautostart

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/** Стеклянная подложка: заливка и тонкая рамка с переливом. Большой [radius] даёт капсулу. */
class Glass(private val radius: Int, private val fill: IntArray, private val edge: IntArray) : Drawable() {
    private val dp = Resources.getSystem().displayMetrics.density
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * dp }
    private val rect = RectF()

    private fun corner(b: Rect) = minOf(radius * dp, b.height() / 2f, b.width() / 2f)

    override fun onBoundsChange(b: Rect) {
        fun shade(c: IntArray, right: Float) = LinearGradient(
            b.left.toFloat(), b.top.toFloat(), right, b.bottom.toFloat(), c, null, Shader.TileMode.CLAMP
        )
        body.shader = shade(fill, b.left + b.height() / 2f) // почти сверху вниз
        line.shader = shade(edge, b.right.toFloat())
    }

    override fun draw(canvas: Canvas) {
        val r = corner(bounds)
        rect.set(bounds)
        canvas.drawRoundRect(rect, r, r, body)
        val half = line.strokeWidth / 2
        rect.inset(half, half)
        canvas.drawRoundRect(rect, r - half, r - half, line)
    }

    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, corner(bounds))
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    /** Нужен меню Material: оно делает по копии подложки на каждый пункт. */
    override fun getConstantState() = object : ConstantState() {
        override fun newDrawable(): Drawable = Glass(radius, fill, edge)
        override fun getChangingConfigurations() = 0
    }

    companion object {
        private fun colors(vararg c: Long) = IntArray(c.size) { c[it].toInt() }
        private val EDGE = colors(0xFFA99BE0, 0xFF5F82A3, 0xFF4A6480, 0xFF6C7FB8, 0xFFA277D6)

        fun card() = Glass(16, colors(0xD02A3852, 0xD0182236), EDGE)
        /** Карточка, на которую нужно обратить внимание: рамка и лёгкий тон цвета [tint]. */
        fun card(tint: Int) = Glass(
            16,
            colors(0xFF2A3852, 0xFF182236).map { ColorUtils.setAlphaComponent(ColorUtils.blendARGB(it, tint, 0.10f), 216) }.toIntArray(),
            intArrayOf(tint, ColorUtils.setAlphaComponent(tint, 130), tint),
        )
        fun nav() = Glass(40, colors(0xD830435E, 0xD81F2C44), colors(0xFF5F7896, 0xFF3F5570, 0xFF5F7896))
        fun selected() = Glass(40, colors(0xFF4A6885, 0xFF2F4A6A), colors(0xFF8FB4CC, 0xFF4C7391, 0xFF7FA6C2))
        fun plain(radius: Int) = Glass(radius, colors(0xFF454F63, 0xFF303C50), colors(0xFF7C889C, 0xFF56637A, 0xFF6F7C92))
        private fun bright(radius: Int) = Glass(radius, colors(0xFF4AD9E0, 0xFF38BAD2, 0xFF35A0CE), colors(0xFF9BF1F3, 0xFF5CC6E0, 0xFF93BDF5))

        /** Главная кнопка: яркая, со свечением вокруг. */
        fun main(v: View, radius: Int) {
            v.background = bright(radius)
            v.elevation = 8 * v.resources.displayMetrics.density
            if (Build.VERSION.SDK_INT < 28) return // на старых системах тень осталась бы чёрной – она и так едва видна
            v.outlineAmbientShadowColor = 0xFF19DCEB.toInt()
            v.outlineSpotShadowColor = 0xFF19DCEB.toInt()
        }
    }
}

/** Обычный Roboto из системы: тема телефона подменяет шрифты рукописными. Нет файла – берём шрифт телефона. */
object Face {
    private fun roboto(weight: Int, spare: Typeface): Typeface =
        Typeface.Builder("/system/fonts/Roboto-Regular.ttf").setFontVariationSettings("'wght' $weight, 'wdth' 88").setWeight(weight).build() ?: spare

    val regular: Typeface = roboto(400, Typeface.DEFAULT)
    val bold: Typeface = roboto(600, Typeface.DEFAULT_BOLD)

    /** Меняет шрифт у всех надписей внутри [v]. Повторный вызов ничего не трогает. */
    fun apply(v: View) {
        if (v is TextView && v.typeface !== regular && v.typeface !== bold) {
            v.typeface = if (v.typeface?.isBold == true) bold else regular
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) apply(v.getChildAt(i))
    }
}
