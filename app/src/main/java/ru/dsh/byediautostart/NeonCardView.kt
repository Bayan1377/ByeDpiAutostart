package ru.dsh.byediautostart

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.google.android.material.card.MaterialCardView

/**
 * Стеклянная карточка неоновой темы: полупрозрачная тёмная заливка,
 * крупное скругление и переливающаяся градиентная обводка циан → синий → фиолет → маджента,
 * как у неоновой ленты.
 */
class NeonCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialCardViewStyle,
) : MaterialCardView(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val path = Path()
    private val matrix = Matrix()
    private var shader: SweepGradient? = null
    private var phase = 0f
    private var animator: ValueAnimator? = null

    init {
        radius = 26f * density
        cardElevation = 0f
        strokeWidth = 0
        setCardBackgroundColor(CardStyler.cardColor(context))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            shader = SweepGradient(
                w / 2f, h / 2f,
                intArrayOf(
                    0xFF19DCEB.toInt(),
                    0xFF6AA5FF.toInt(),
                    0xFFA24BF0.toInt(),
                    0xFFD36BFF.toInt(),
                    0xFF19DCEB.toInt(),
                    0xFF6AA5FF.toInt(),
                    0xFFA24BF0.toInt(),
                    0xFF19DCEB.toInt(),
                ),
                floatArrayOf(0f, 0.14f, 0.29f, 0.43f, 0.56f, 0.70f, 0.85f, 1f),
            )
            applyRotation()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncAnimator()
    }

    override fun onDetachedFromWindow() {
        stopAnimator()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncAnimator()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncAnimator()
    }

    private fun syncAnimator() {
        val visible = isAttachedToWindow && windowVisibility == VISIBLE && visibility == VISIBLE && isShown
        if (visible && animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 7000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { a ->
                    phase = a.animatedValue as Float
                    applyRotation()
                    invalidate()
                }
                start()
            }
        } else if (!visible) {
            stopAnimator()
        }
    }

    private fun stopAnimator() {
        animator?.cancel()
        animator = null
    }

    private fun applyRotation() {
        val s = shader ?: return
        matrix.reset()
        matrix.setRotate(phase * 360f, width / 2f, height / 2f)
        s.setLocalMatrix(matrix)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = 26f * density
        val inset = 1.1f * density
        rect.set(inset, inset, w - inset, h - inset)
        path.reset()
        path.addRoundRect(rect, r - inset, r - inset, Path.Direction.CW)
        stroke.shader = shader

        // Мягкое свечение обводки слоями.
        for ((widthDp, alpha) in listOf(7f to 9, 4.5f to 16, 2.8f to 32)) {
            stroke.strokeWidth = widthDp * density
            stroke.alpha = alpha
            canvas.drawPath(path, stroke)
        }
        stroke.strokeWidth = 1.35f * density
        stroke.alpha = 240
        canvas.drawPath(path, stroke)
        stroke.alpha = 255
        stroke.shader = null
    }
}
