package ru.dsh.byediautostart

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Космический фон неоновой темы: глубокий синий градиент, многослойные
 * туманности-облака, звёздная пыль, блики и тонкие линии созвездий. Без картинок.
 */
class CosmicBackgroundDrawable : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val stars = ArrayList<FloatArray>()
    private val nodes = listOf(
        // Левая нижняя «созвездие» под карточкой автоматизации.
        floatArrayOf(0.02f, 0.70f), floatArrayOf(0.08f, 0.82f),
        floatArrayOf(0.15f, 0.76f), floatArrayOf(0.10f, 0.95f),
        floatArrayOf(0.21f, 0.90f), floatArrayOf(0.05f, 0.56f),
        floatArrayOf(0.23f, 0.66f), floatArrayOf(0.29f, 0.93f),
        floatArrayOf(0.17f, 0.58f), floatArrayOf(0.35f, 0.83f),
        // Правая верхняя.
        floatArrayOf(0.68f, 0.05f), floatArrayOf(0.79f, 0.03f),
        floatArrayOf(0.90f, 0.07f), floatArrayOf(0.74f, 0.15f),
        floatArrayOf(0.84f, 0.18f), floatArrayOf(0.95f, 0.16f),
        floatArrayOf(0.99f, 0.27f), floatArrayOf(0.69f, 0.24f),
    )
    private val edges = listOf(
        0 to 1, 1 to 2, 2 to 4, 1 to 3, 3 to 4, 0 to 5, 5 to 6, 6 to 2, 7 to 4, 6 to 8, 6 to 9, 9 to 4,
        10 to 11, 11 to 12, 12 to 13, 13 to 14, 14 to 15, 15 to 16, 16 to 17, 17 to 10, 11 to 14, 13 to 10,
    )

    init {
        var seed = 987654321L
        fun rnd(): Float {
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            return seed.toFloat() / 0x7fffffffL.toFloat()
        }
        for (i in 0 until 230) {
            val big = i % 17 == 0
            stars.add(
                floatArrayOf(
                    rnd(), rnd(),
                    if (big) 1.8f + rnd() * 0.8f else 0.35f + rnd() * 0.95f,
                    0.25f + rnd() * 0.75f,
                ),
            )
        }
    }

    /** Вытянутое повёрнутое облако-туманность из радиального градиента. */
    private fun drawCloud(
        canvas: Canvas, x: Float, y: Float, rx: Float, ry: Float, angle: Float,
        color: Int, alpha: Int,
    ) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angle)
        canvas.scale(1f, ry / rx)
        fill.shader = RadialGradient(
            0f, 0f, rx,
            intArrayOf(
                Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(alpha * 55 / 100, Color.red(color), Color.green(color), Color.blue(color)),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(0f, 0f, rx, fill)
        canvas.restore()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val bx = b.left.toFloat()
        val by = b.top.toFloat()

        // Глубокий градиент неба.
        fill.shader = LinearGradient(
            bx, by, bx, by + h,
            intArrayOf(
                Color.parseColor("#060C1A"),
                Color.parseColor("#08101E"),
                Color.parseColor("#0A1122"),
                Color.parseColor("#0B1426"),
            ),
            floatArrayOf(0f, 0.35f, 0.68f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(b, fill)

        val cyan = Color.parseColor("#19DCEB")
        val teal = Color.parseColor("#1AB8D8")
        val blue = Color.parseColor("#4F8CFF")
        val violet = Color.parseColor("#A24BF0")
        val magenta = Color.parseColor("#C96BFF")

        // Верхнее-правое бирюзовое сияние и вытянутая аврора-полоса.
        drawCloud(canvas, bx + w * 0.84f, by + h * 0.10f, w * 0.52f, h * 0.30f, 32f, teal, 92)
        drawCloud(canvas, bx + w * 0.92f, by + h * 0.02f, w * 0.36f, h * 0.18f, -20f, cyan, 72)
        drawCloud(canvas, bx + w * 0.70f, by + h * 0.33f, w * 0.38f, h * 0.12f, -18f, blue, 42)

        // Левая нижняя фиолетово-бирюзовая туманность.
        drawCloud(canvas, bx + w * 0.08f, by + h * 0.86f, w * 0.58f, h * 0.42f, 28f, violet, 112)
        drawCloud(canvas, bx + w * 0.11f, by + h * 0.72f, w * 0.32f, h * 0.22f, -30f, magenta, 58)
        drawCloud(canvas, bx + w * 0.26f, by + h * 0.80f, w * 0.39f, h * 0.22f, 18f, cyan, 63)
        drawCloud(canvas, bx + w * 0.01f, by + h * 1.00f, w * 0.46f, h * 0.28f, 0f, teal, 76)
        drawCloud(canvas, bx + w * 0.44f, by + h * 0.93f, w * 0.33f, h * 0.18f, -10f, blue, 45)

        // Центральная глубокая синева, чтобы карточки читались.
        drawCloud(canvas, bx + w * 0.55f, by + h * 0.45f, w * 0.42f, h * 0.30f, 0f, Color.parseColor("#1B3560"), 46)

        // Тонкий тёмный вигнет по краям.
        fill.shader = RadialGradient(
            bx + w * 0.5f, by + h * 0.45f, maxOf(w, h) * 0.78f,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(95, 4, 8, 18)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(b, fill)

        // Тонкие линии созвездий.
        line.strokeWidth = (1.1f * density).coerceAtLeast(1f)
        for ((a, c) in edges) {
            val p1 = nodes[a]
            val p2 = nodes[c]
            val cx = (p1[0] + p2[0]) / 2f
            val cy = (p1[1] + p2[1]) / 2f
            if (cx in 0.33f..0.67f && cy in 0.28f..0.93f) continue
            line.color = Color.argb(58, 128, 178, 255)
            canvas.drawLine(bx + w * p1[0], by + h * p1[1], bx + w * p2[0], by + h * p2[1], line)
        }
        for ((i, p) in nodes.withIndex()) {
            val x = bx + w * p[0]
            val y = by + h * p[1]
            val color = if (i % 2 == 0) Color.parseColor("#B8F4FF") else Color.parseColor("#D2A8FF")
            dot.color = Color.argb(42, Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawCircle(x, y, 8f * density, dot)
            dot.color = Color.argb(90, Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawCircle(x, y, 3.5f * density, dot)
            dot.color = Color.argb(240, Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawCircle(x, y, 1.4f * density, dot)
        }

        // Звёздная пыль.
        for ((i, s) in stars.withIndex()) {
            val x = bx + w * s[0]
            val y = by + h * s[1]
            val radius = s[2] * density
            val alpha = (s[3] * 200).toInt().coerceIn(20, 235)
            val color = when (i % 5) {
                0 -> Color.parseColor("#C9F8FF")
                1 -> Color.parseColor("#D6B5FF")
                2 -> Color.parseColor("#9CC2FF")
                else -> Color.parseColor("#E8F7FF")
            }
            dot.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawCircle(x, y, radius, dot)
            if (i % 17 == 0) {
                line.strokeWidth = 1f * density
                line.color = Color.argb((alpha * 0.42f).toInt(), 220, 247, 255)
                val len = radius * 5.5f
                canvas.drawLine(x - len, y, x + len, y, line)
                canvas.drawLine(x, y - len, x, y + len, line)
            }
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE

    private val density: Float
        get() = android.content.res.Resources.getSystem().displayMetrics.density
}
