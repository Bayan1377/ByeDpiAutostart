package ru.dsh.byediautostart

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.PowerManager
import android.util.AttributeSet
import android.view.View
import android.view.animation.AnimationUtils
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class NeonRibbonView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** Цвет фона (#0A1122). */
    var backgroundColorInt: Int = Color.parseColor("#0A1122")
        set(value) {
            field = value
            invalidate()
        }

    /** Основной циановый цвет (#19DCEB). */
    var cyanColor: Int = Color.parseColor("#19DCEB")
        set(value) {
            field = value
            rebuildShaders()
            invalidate()
        }

    /** Основной фиолетовый цвет (#A24BF0). */
    var purpleColor: Int = Color.parseColor("#A24BF0")
        set(value) {
            field = value
            rebuildShaders()
            invalidate()
        }

    /** Приглушённый синий цвет (#6AA5FF). */
    var blueColor: Int = Color.parseColor("#6AA5FF")
        set(value) {
            field = value
            rebuildShaders()
            invalidate()
        }

    /** Количество основных энергетических лент (рекомендуется 3..6). */
    var ribbonCount: Int = 4
        set(value) {
            field = value.coerceIn(2, 8)
            rebuildSceneData()
            invalidate()
        }

    /** Множитель толщины лент и их неонового ореола (1.0f — базовый). */
    var ribbonThicknessScale: Float = 1.0f
        set(value) {
            field = value.coerceIn(0.3f, 2.5f)
            dropMasks()
            invalidate()
        }

    /** Общая яркость свечения (0.2f..1.5f). */
    var glowBrightness: Float = 1.0f
        set(value) {
            field = value.coerceIn(0.1f, 1.5f)
            dropMasks()
            invalidate()
        }

    /** Длительность одного цикла переливания в мс (меньше = быстрее). */
    var cycleDurationMs: Long = 11000L
        set(value) {
            field = value.coerceAtLeast(2000L)
            phaseAnimator.duration = field
        }

    /** Количество микрочастиц звёздной пыли вдоль потоков. */
    var stardustCount: Int = 260
        set(value) {
            field = value.coerceIn(0, 500)
            rebuildSceneData()
            invalidate()
        }

    /**
     * Активное состояние индикатора:
     * true — неоновое кольцо и потоки частиц ярко переливаются;
     * false — неоновое кольцо плавно гаснет, остальной неон мрачнеет, аниматор останавливается.
     */
    var isActive: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            animateActiveTransition(value)
            updatePhaseAnimatorState()
        }

    private data class RibbonSpec(
        val radiusFactor: Float,
        val amp1: Float,
        val freq1: Int,
        val amp2: Float,
        val freq2: Int,
        val phaseOffset: Float,
        val flowDirection: Float,
        val strokeFactor: Float,
        val isCyanPrimary: Boolean,
        val shaderAngleOffset: Float
    )

    private data class StardustParticle(
        val ribbonIndex: Int,
        val baseTheta: Float,
        val radialOffset: Float,
        val sizeFactor: Float,
        val driftSpeed: Float,
        val twinklePhase: Float,
        val colorKind: Int
    )

    private data class StarFlare(
        val baseTheta: Float,
        val radiusFactor: Float,
        val sizeFactor: Float,
        val twinklePhase: Float,
        val isCyan: Boolean
    )


    private var cx: Float = 0f
    private var cy: Float = 0f
    private var baseRadius: Float = 0f

    private var animPhase: Float = 0f
    private var activeProgress: Float = 1f

    private val ribbons = ArrayList<RibbonSpec>()
    private val stardust = ArrayList<StardustParticle>()
    private val flares = ArrayList<StarFlare>()

    private val ribbonPath = Path()
    private val shaderMatrix = Matrix()

    // Кривые рисуются процессором один раз в маски, дальше их только вращает видеочип.
    private var ribbonMasks: List<Bitmap> = emptyList()
    private var waveMasks: List<Bitmap> = emptyList()
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private var cyanBlobShader: RadialGradient? = null
    private var purpleBlobShader: RadialGradient? = null
    private var centerMaskShader: RadialGradient? = null
    private var cyanRibbonShader: SweepGradient? = null
    private var purpleRibbonShader: SweepGradient? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val nebulaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val geoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val flarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val phaseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = cycleDurationMs
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.RESTART
        interpolator = LinearInterpolator()
        addUpdateListener { animator ->
            // Не чаще ~30 кадров/с: на экране 120 Гц полная частота вчетверо дороже.
            // Время берём настоящее: часы аниматора ускоряет настройка «Для разработчиков».
            val now = AnimationUtils.currentAnimationTimeMillis()
            if (now - lastFrameAt >= FRAME_MS) {
                lastFrameAt = now
                // Фаза копится, а не начинается с нуля: иначе на стыке циклов рисунок дёргается.
                val value = animator.animatedValue as Float
                val step = value - lastValue
                animPhase += if (step < 0f) step + 1f else step
                lastValue = value
                invalidate()
            }
        }
    }

    private var lastFrameAt = 0L
    private var lastValue = 0f
    private var stateAnimator: ValueAnimator? = null

    init {
        rebuildSceneData()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w * 0.5f
        cy = h * 0.5f
        baseRadius = min(w, h) * 0.5f
        dropMasks()
        rebuildShaders()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updatePhaseAnimatorState()
    }

    override fun onDetachedFromWindow() {
        stopAllAnimators()
        dropMasks()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updatePhaseAnimatorState()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updatePhaseAnimatorState()
    }

    private fun isEffectivelyVisible(): Boolean {
        return isAttachedToWindow && visibility == VISIBLE && windowVisibility == VISIBLE && isShown
    }

    private fun updatePhaseAnimatorState() {
        // shortcut: энергосбережение и настройка проверяются при показе экрана, а не в момент переключения.
        val powerSave = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        if (isEffectivelyVisible() && isActive && !powerSave && Prefs(context).ringAnimation) {
            if (!phaseAnimator.isRunning) {
                lastValue = 0f
                phaseAnimator.start()
            }
        } else {
            if (phaseAnimator.isRunning) {
                phaseAnimator.cancel()
            }
            if (!isEffectivelyVisible()) {
                stateAnimator?.cancel()
                stateAnimator = null
                activeProgress = if (isActive) 1f else 0f
            }
        }
    }

    private fun stopAllAnimators() {
        if (phaseAnimator.isRunning) {
            phaseAnimator.cancel()
        }
        stateAnimator?.cancel()
        stateAnimator = null
    }

    private fun animateActiveTransition(targetActive: Boolean) {
        val target = if (targetActive) 1f else 0f
        stateAnimator?.cancel()
        if (!isEffectivelyVisible()) {
            activeProgress = target
            invalidate()
            return
        }
        stateAnimator = ValueAnimator.ofFloat(activeProgress, target).apply {
            duration = 460L
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                activeProgress = animator.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun rebuildShaders() {
        if (baseRadius <= 0f) return

        val coolWhite = Color.parseColor("#EAFBFF")
        val softViolet = Color.parseColor("#C784FF")
        // Центр всегда остаётся тёмным, даже если фон View прозрачный (фон приложения просвечивает).
        val centerColor = Color.parseColor("#0A1122")

        cyanBlobShader = RadialGradient(
            0f,
            0f,
            baseRadius * 0.42f,
            intArrayOf(
                withAlpha(cyanColor, 72),
                withAlpha(blueColor, 26),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )

        purpleBlobShader = RadialGradient(
            0f,
            0f,
            baseRadius * 0.44f,
            intArrayOf(
                withAlpha(purpleColor, 78),
                withAlpha(blueColor, 22),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )

        centerMaskShader = RadialGradient(
            cx,
            cy,
            baseRadius * 0.62f,
            intArrayOf(
                centerColor,
                withAlpha(centerColor, 235),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        // Переливающиеся градиенты с полупрозрачными участками для эффекта живого потока
        cyanRibbonShader = SweepGradient(
            cx,
            cy,
            intArrayOf(
                withAlpha(cyanColor, 40),
                cyanColor,
                coolWhite,
                blueColor,
                withAlpha(purpleColor, 180),
                withAlpha(cyanColor, 30),
                cyanColor,
                withAlpha(cyanColor, 40)
            ),
            floatArrayOf(0f, 0.14f, 0.24f, 0.38f, 0.56f, 0.74f, 0.88f, 1f)
        )

        purpleRibbonShader = SweepGradient(
            cx,
            cy,
            intArrayOf(
                withAlpha(purpleColor, 35),
                purpleColor,
                softViolet,
                withAlpha(blueColor, 190),
                cyanColor,
                withAlpha(purpleColor, 30),
                purpleColor,
                withAlpha(purpleColor, 35)
            ),
            floatArrayOf(0f, 0.16f, 0.28f, 0.44f, 0.62f, 0.78f, 0.90f, 1f)
        )
    }

    private fun rebuildSceneData() {
        dropMasks()
        ribbons.clear()
        val count = ribbonCount.coerceAtLeast(2)
        for (i in 0 until count) {
            val isCyan = (i % 2 == 0)
            val t = i.toFloat() / count.toFloat()
            ribbons.add(
                RibbonSpec(
                    radiusFactor = 0.68f + (i % 3) * 0.035f,
                    amp1 = 0.055f + (i % 2) * 0.020f,
                    freq1 = if (i % 2 == 0) 2 else 3,
                    amp2 = 0.022f + (i % 3) * 0.008f,
                    freq2 = if (i % 2 == 0) 3 else 2,
                    phaseOffset = t * (2f * PI.toFloat()),
                    flowDirection = if (isCyan) 1f else -1f,
                    strokeFactor = if (i < 2) 0.013f else 0.0075f,
                    isCyanPrimary = isCyan,
                    shaderAngleOffset = i * (360f / count)
                )
            )
        }

        var seed = 424242L
        fun nextRand(): Float {
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            return seed.toFloat() / 0x7fffffffL.toFloat()
        }

        // Гауссово распределение для плотного скопления звёздной пыли вдоль самих лент
        fun nextGaussianApprox(): Float {
            return (nextRand() + nextRand() + nextRand() - 1.5f) / 1.5f
        }

        stardust.clear()
        for (i in 0 until stardustCount) {
            stardust.add(
                StardustParticle(
                    ribbonIndex = i % count,
                    baseTheta = nextRand() * 2f * PI.toFloat(),
                    radialOffset = nextGaussianApprox() * 0.058f,
                    sizeFactor = 0.0018f + nextRand() * nextRand() * 0.0052f,
                    driftSpeed = (if (i % 2 == 0) 1f else -1f) * (0.25f + nextRand() * 0.55f),
                    twinklePhase = nextRand() * 2f * PI.toFloat(),
                    colorKind = i % 3
                )
            )
        }

        flares.clear()
        for (i in 0 until 7) {
            flares.add(
                StarFlare(
                    baseTheta = i * (2f * PI.toFloat() / 7f) + (nextRand() - 0.5f) * 0.3f,
                    radiusFactor = 0.67f + nextRand() * 0.14f,
                    sizeFactor = 0.014f + nextRand() * 0.012f,
                    twinklePhase = nextRand() * 2f * PI.toFloat(),
                    isCyan = (i % 2 == 0)
                )
            )
        }
    }

    private fun evalRibbonRadius(spec: RibbonSpec, theta: Float, angleRad: Float): Float {
        val drift = angleRad * spec.flowDirection + spec.phaseOffset
        val w1 = sin(theta * spec.freq1 + drift) * spec.amp1
        val w2 = cos(theta * spec.freq2 - drift * 0.75f + spec.phaseOffset) * spec.amp2
        return baseRadius * (spec.radiusFactor + w1 + w2)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (baseRadius <= 0f) return

        // 1. Базовый фон (в MainActivity backgroundColorInt = TRANSPARENT, чтобы не было квадрата)
        if (Color.alpha(backgroundColorInt) > 0) {
            bgPaint.color = backgroundColorInt
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        }

        val twoPi = (2.0 * PI).toFloat()
        val angleRad = animPhase * twoPi
        val brightness = glowBrightness

        // При выключении (activeProgress -> 0):
        // - неоновые ленты и яркие блики гаснут полностью (ringIntensity -> 0)
        // - фоновая геометрия, орбиты и дымка мрачнеют до ~22%
        val ambientIntensity = (0.22f + 0.78f * activeProgress) * brightness
        val ringIntensity = activeProgress * brightness

        // 2. Объёмная космическая дымка вдоль кольца
        drawNebulaClouds(canvas, angleRad, ambientIntensity)

        // 3. Тонкие геометрические орбиты и линии созвездий
        drawGeometricBackground(canvas, angleRad, ambientIntensity)

        // 4. Основные шелковистые неоновые ленты и тонкие энергетические нити (гаснут при выключении)
        if (ringIntensity > 0.01f) {
            drawAuroraRibbons(canvas, angleRad, activeProgress)
        }

        // 5. Плотные потоки звёздной пыли вдоль лент
        drawStardustStreams(canvas, angleRad, ambientIntensity, ringIntensity)

        // 6. Редкие звёздные блики на пересечениях (гаснут при выключении)
        if (ringIntensity > 0.02f) {
            drawStarFlares(canvas, angleRad, ringIntensity)
        }

        // 7. Спокойная тёмная центральная зона под иконку щита и текст
        centerMaskShader?.let { shader ->
            nebulaPaint.shader = shader
            nebulaPaint.alpha = 255
            canvas.drawCircle(cx, cy, baseRadius * 0.62f, nebulaPaint)
        }

        // 8. Сетка волн поверх тёмной середины, до надписи не доходит
        if (ringIntensity > 0.01f) drawInnerWaves(canvas, angleRad, activeProgress)
    }

    private fun drawNebulaClouds(canvas: Canvas, angleRad: Float, intensity: Float) {
        val cShader = cyanBlobShader ?: return
        val pShader = purpleBlobShader ?: return
        val blobAlpha = (210f * intensity).toInt().coerceIn(0, 255)
        if (blobAlpha <= 2) return

        val blobCount = 6
        for (i in 0 until blobCount) {
            val isCyan = (i % 2 == 0)
            val dir = if (isCyan) 1f else -1f
            val theta = i * (2f * PI.toFloat() / blobCount) + angleRad * 0.35f * dir
            val r = baseRadius * 0.72f
            val bx = cx + cos(theta) * r
            val by = cy + sin(theta) * r

            val shader = if (isCyan) cShader else pShader
            shaderMatrix.reset()
            shaderMatrix.setTranslate(bx, by)
            shader.setLocalMatrix(shaderMatrix)

            nebulaPaint.shader = shader
            nebulaPaint.alpha = blobAlpha
            canvas.drawCircle(bx, by, baseRadius * 0.44f, nebulaPaint)
        }
    }

    private fun drawGeometricBackground(canvas: Canvas, angleRad: Float, intensity: Float) {
        val lineAlpha = (54f * intensity).toInt().coerceIn(0, 255)
        if (lineAlpha <= 1) return

        // Перекрывающиеся тонкие орбитальные круги (как на рендере)
        geoPaint.strokeWidth = (baseRadius * 0.0026f).coerceAtLeast(1f)
        val orbitDefs = arrayOf(
            floatArrayOf(0.66f, 0.035f, 0.0f, 1f),
            floatArrayOf(0.74f, 0.045f, 1.5f, -1f),
            floatArrayOf(0.81f, 0.032f, 3.1f, 0.7f),
            floatArrayOf(0.87f, 0.025f, 4.7f, -0.5f)
        )
        for (i in orbitDefs.indices) {
            val d = orbitDefs[i]
            val r = baseRadius * d[0]
            val offset = baseRadius * d[1]
            val a = d[2] + angleRad * 0.15f * d[3]
            val ox = cx + cos(a) * offset
            val oy = cy + sin(a) * offset
            geoPaint.color = withAlpha(if (i % 2 == 0) blueColor else purpleColor, lineAlpha)
            canvas.drawCircle(ox, oy, r, geoPaint)
        }

        // Чёткий внешний круг
        geoPaint.color = withAlpha(blueColor, (120f * intensity).toInt().coerceIn(0, 255))
        geoPaint.strokeWidth = baseRadius * 0.007f
        canvas.drawCircle(cx, cy, baseRadius * 0.95f, geoPaint)
    }

    private fun dropMasks() {
        ribbonMasks = emptyList()
        waveMasks = emptyList()
    }

    private fun mask(draw: (Canvas) -> Unit): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8).also { draw(Canvas(it)) }

    /** Пучки тонких волн с внутренней стороны кольца: сходятся на нём и расходятся к центру. */
    private fun waveMask(purple: Boolean): Bitmap = mask { canvas ->
        val lines = 9
        val steps = 180
        geoPaint.strokeWidth = (baseRadius * 0.003f).coerceAtLeast(1f)
        for (n in 0 until lines) {
            if ((n % 3 == 2) != purple) continue
            val k = n / (lines - 1f)
            ribbonPath.reset()
            for (s in 0..steps) {
                val theta = s * 2f * PI.toFloat() / steps
                val fan = 0.5f + 0.5f * sin(theta * 5f)
                val r = baseRadius * (0.665f - k * 0.1f * fan * fan + 0.018f * sin(theta * 11f + k * 2.2f) * fan)
                val x = cx + cos(theta) * r
                val y = cy + sin(theta) * r
                if (s == 0) ribbonPath.moveTo(x, y) else ribbonPath.lineTo(x, y)
            }
            ribbonPath.close()
            geoPaint.color = withAlpha(Color.BLACK, ((175f - 90f * k) * glowBrightness).toInt())
            canvas.drawPath(ribbonPath, geoPaint)
        }
    }

    private fun drawInnerWaves(canvas: Canvas, angleRad: Float, progress: Float) {
        if (waveMasks.isEmpty()) waveMasks = listOf(waveMask(false), waveMask(true))
        canvas.save()
        canvas.rotate(Math.toDegrees(-angleRad / 5.0).toFloat(), cx, cy)
        maskPaint.shader = null
        waveMasks.forEachIndexed { i, bitmap ->
            maskPaint.color = withAlpha(if (i == 1) purpleColor else cyanColor, (255f * progress).toInt())
            canvas.drawBitmap(bitmap, 0f, 0f, maskPaint)
        }
        canvas.restore()
    }

    /** На сколько повернулась лента: её главная волна бежит навстречу переливу цвета. */
    private fun ribbonTurn(spec: RibbonSpec, angleRad: Float): Float =
        -angleRad * spec.flowDirection / spec.freq1

    private fun ribbonMask(spec: RibbonSpec): Bitmap = mask { canvas ->
        val steps = 140
        ribbonPath.reset()
        for (s in 0..steps) {
            val theta = s * 2f * PI.toFloat() / steps
            val r = evalRibbonRadius(spec, theta, 0f)
            val x = cx + cos(theta) * r
            val y = cy + sin(theta) * r
            if (s == 0) ribbonPath.moveTo(x, y) else ribbonPath.lineTo(x, y)
        }
        ribbonPath.close()

        val baseStroke = baseRadius * spec.strokeFactor * ribbonThicknessScale
        // Широкая мягкая вуаль, неоновый ореол, яркое тело и тонкое светящееся ядро.
        stroke(canvas, baseStroke * 5.6f, 26f)
        stroke(canvas, baseStroke * 2.8f, 64f)
        stroke(canvas, baseStroke * 1.15f, 145f)
        stroke(canvas, (baseStroke * 0.36f).coerceAtLeast(1.2f), 230f)
    }

    private fun stroke(canvas: Canvas, width: Float, alpha: Float) {
        ribbonPaint.strokeWidth = width
        ribbonPaint.alpha = (alpha * glowBrightness).toInt().coerceIn(0, 255)
        canvas.drawPath(ribbonPath, ribbonPaint)
    }

    private fun drawAuroraRibbons(canvas: Canvas, angleRad: Float, progress: Float) {
        val cShader = cyanRibbonShader ?: return
        val pShader = purpleRibbonShader ?: return
        if (ribbonMasks.isEmpty()) ribbonMasks = ribbons.map { ribbonMask(it) }

        val degBase = Math.toDegrees(angleRad.toDouble()).toFloat()
        maskPaint.color = withAlpha(Color.BLACK, (255f * progress).toInt())
        ribbons.forEachIndexed { i, spec ->
            val turn = Math.toDegrees(ribbonTurn(spec, angleRad).toDouble()).toFloat()
            val shader = if (spec.isCyanPrimary) cShader else pShader
            // Цвет течёт по ленте сам по себе, поэтому поворот холста из него вычитаем.
            shaderMatrix.setRotate(degBase * spec.flowDirection + spec.shaderAngleOffset - turn, cx, cy)
            shader.setLocalMatrix(shaderMatrix)
            maskPaint.shader = shader
            canvas.save()
            canvas.rotate(turn, cx, cy)
            canvas.drawBitmap(ribbonMasks[i], 0f, 0f, maskPaint)
            canvas.restore()
        }
    }

    private fun drawStardustStreams(
        canvas: Canvas,
        angleRad: Float,
        ambientIntensity: Float,
        ringIntensity: Float
    ) {
        if (ribbons.isEmpty()) return
        val coolWhite = Color.parseColor("#EDF9FF")
        val combined = (ambientIntensity * 0.18f + ringIntensity * 0.82f).coerceIn(0f, 1.5f)
        if (combined <= 0.02f) return

        for (p in stardust) {
            val spec = ribbons[p.ribbonIndex % ribbons.size]
            val theta = p.baseTheta + angleRad * p.driftSpeed
            // Лента повёрнута целиком — радиус берём в её собственных координатах.
            val ribbonR = evalRibbonRadius(spec, theta - ribbonTurn(spec, angleRad), 0f)
            val r = ribbonR + baseRadius * p.radialOffset
            val x = cx + cos(theta) * r
            val y = cy + sin(theta) * r

            val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin(angleRad * 3f + p.twinklePhase))
            val alpha = (235f * twinkle * combined).toInt().coerceIn(0, 255)
            val color = when (p.colorKind) {
                0 -> cyanColor
                1 -> purpleColor
                else -> coolWhite
            }

            particlePaint.color = withAlpha(color, alpha)
            val dotRadius = (baseRadius * p.sizeFactor).coerceAtLeast(1.0f)
            canvas.drawCircle(x, y, dotRadius, particlePaint)
        }
    }

    private fun drawStarFlares(canvas: Canvas, angleRad: Float, intensity: Float) {
        val coolWhite = Color.parseColor("#F0FCFF")
        for (f in flares) {
            val theta = f.baseTheta + angleRad * (if (f.isCyan) 0.35f else -0.35f)
            val r = baseRadius * f.radiusFactor
            val x = cx + cos(theta) * r
            val y = cy + sin(theta) * r

            val pulse = 0.5f + 0.5f * sin(angleRad * 2f + f.twinklePhase)
            val flareLen = baseRadius * f.sizeFactor * (0.75f + 0.45f * pulse)
            val tint = if (f.isCyan) cyanColor else purpleColor

            // Мягкая точка свечения
            particlePaint.color = withAlpha(tint, (95f * intensity * (0.5f + 0.5f * pulse)).toInt().coerceIn(0, 255))
            canvas.drawCircle(x, y, flareLen * 0.65f, particlePaint)

            // Четырёхлучевой звёздный блик
            flarePaint.strokeWidth = (baseRadius * 0.0028f).coerceAtLeast(1.1f)
            flarePaint.color = withAlpha(coolWhite, (215f * intensity * (0.45f + 0.55f * pulse)).toInt().coerceIn(0, 255))
            canvas.drawLine(x - flareLen, y, x + flareLen, y, flarePaint)
            canvas.drawLine(x, y - flareLen, x, y + flareLen, flarePaint)
        }
    }

    private companion object {
        const val FRAME_MS = 30L
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(
            alpha.coerceIn(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )
    }
}
