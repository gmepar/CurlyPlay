package io.github.gmepar.curlyplay.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.max
import kotlin.math.min

class CurlyPlayIntroView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var elapsedMs: Float = 0f
    private var loaderPhase: Float = 0f
    private var coreAnimator: ValueAnimator? = null
    private var loaderAnimator: ValueAnimator? = null
    private var coreCompletedNotified: Boolean = false
    private var onCoreComplete: (() -> Unit)? = null

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#1E1E1E")
    }
    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#4A4A4A")
    }
    private val logoStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val sheenStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8C8C8C")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val barTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2A2A2A")
    }
    private val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val cardRect = RectF()
    private val barRect = RectF()
    private val pillRect = RectF()
    private val trimPath = Path()
    private val sheenMatrix = Matrix()
    private var sheenGradient: LinearGradient? = null

    private val decelerate = DecelerateInterpolator(1.6f)

    // Pre-built unit-space (0..108) logo strokes matching ic_launcher.xml exactly,
    // grouped into 6 sequential kinetic beats around the Play triangle perimeter.
    private data class AnimatedStroke(
        val path: Path,
        val startMs: Float,
        val durationMs: Float
    )

    private val unitStrokes: List<AnimatedStroke> = buildUnitStrokes()
    private val scaledPaths: ArrayList<Path> = ArrayList(unitStrokes.size)
    private val pathMeasures: ArrayList<PathMeasure> = ArrayList(unitStrokes.size)
    private val pathLengths: FloatArray = FloatArray(unitStrokes.size)
    private var cachedIconSize: Float = 0f

    init {
        setBackgroundColor(Color.parseColor("#0D0D0D"))
        isFocusable = false
        isClickable = false
    }

    fun startAnimation(onCoreAnimationFinished: () -> Unit) {
        stopAnimations()
        onCoreComplete = onCoreAnimationFinished
        coreCompletedNotified = false
        elapsedMs = 0f
        loaderPhase = 0f

        coreAnimator = ValueAnimator.ofFloat(0f, CORE_DURATION_MS).apply {
            duration = CORE_DURATION_MS.toLong()
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                elapsedMs = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (!coreCompletedNotified) {
                        coreCompletedNotified = true
                        onCoreComplete?.invoke()
                    }
                }
            })
            start()
        }

        loaderAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1_150L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                loaderPhase = anim.animatedValue as Float
                if (elapsedMs >= 1_200f) {
                    invalidate()
                }
            }
            start()
        }
    }

    fun stopAnimations() {
        coreAnimator?.cancel()
        coreAnimator = null
        loaderAnimator?.cancel()
        loaderAnimator = null
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val density = resources.displayMetrics.density
        val iconSize = min(w, h) * 0.28f
        rebuildScaledPaths(iconSize)

        titlePaint.textSize = 26f * density
        subtitlePaint.textSize = 13f * density

        val cx = w * 0.5f
        val cy = h * 0.43f
        glowPaint.shader = RadialGradient(
            cx,
            cy,
            iconSize * 1.45f,
            intArrayOf(Color.argb(46, 255, 255, 255), Color.argb(14, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )

        sheenGradient = LinearGradient(
            -iconSize * 0.35f,
            -iconSize * 0.35f,
            iconSize * 0.35f,
            iconSize * 0.35f,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(235, 255, 255, 255),
                Color.argb(255, 225, 238, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.42f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        sheenStrokePaint.shader = sheenGradient
    }

    private fun rebuildScaledPaths(iconSize: Float) {
        if (iconSize <= 0f || iconSize == cachedIconSize) return
        cachedIconSize = iconSize
        val scale = iconSize / 108f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(-iconSize * 0.5f, -iconSize * 0.5f)
        }
        scaledPaths.clear()
        pathMeasures.clear()
        for (i in unitStrokes.indices) {
            val p = Path()
            unitStrokes[i].path.transform(matrix, p)
            scaledPaths.add(p)
            val pm = PathMeasure(p, false)
            pathMeasures.add(pm)
            pathLengths[i] = pm.length
        }
        logoStrokePaint.strokeWidth = 3.8f * scale
        sheenStrokePaint.strokeWidth = 4.6f * scale
        cardBorderPaint.strokeWidth = max(1.5f, 2.2f * scale)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || cachedIconSize <= 0f) return

        val density = resources.displayMetrics.density
        val cx = w * 0.5f
        val cy = h * 0.42f
        val iconSize = cachedIconSize
        val t = elapsedMs

        // 1. Expanding subtle dark radial ambient glow (0..350ms)
        val glowProgress = decelerate.getInterpolation(clamp01(t / 350f))
        if (glowProgress > 0f) {
            val glowScale = 0.45f + 0.55f * glowProgress
            glowPaint.alpha = (255f * glowProgress).toInt()
            canvas.save()
            canvas.scale(glowScale, glowScale, cx, cy)
            canvas.drawCircle(cx, cy, iconSize * 1.45f, glowPaint)
            canvas.restore()
        }

        // Micro-overshoot snap scale (900..1350ms: 0.94 -> 1.04 -> 1.0)
        val logoScale = computeSnapScale(t)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(logoScale, logoScale)

        // 3a. Dark charcoal squircle frame reveal (900..1240ms)
        val cardAlpha = decelerate.getInterpolation(clamp01((t - 900f) / 340f))
        if (cardAlpha > 0f) {
            val pad = (6f / 108f) * iconSize
            val half = iconSize * 0.5f - pad
            val cornerRadius = (18f / 108f) * iconSize
            cardRect.set(-half, -half, half, half)
            cardFillPaint.alpha = (255f * cardAlpha).toInt()
            cardBorderPaint.alpha = (255f * cardAlpha).toInt()
            canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, cardFillPaint)
            canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, cardBorderPaint)
        }

        // 2. Sequential 6-beat PathMeasure trim draw of the dashed Play triangle (150..950ms)
        for (i in unitStrokes.indices) {
            val st = unitStrokes[i]
            val localP = clamp01((t - st.startMs) / st.durationMs)
            if (localP <= 0f) continue
            val eased = decelerate.getInterpolation(localP)
            trimPath.reset()
            pathMeasures[i].getSegment(0f, pathLengths[i] * eased, trimPath, true)
            canvas.drawPath(trimPath, logoStrokePaint)
        }

        // 3b. Sleek diagonal specular light sheen sweep across assembled white strokes (950..1380ms)
        if (t in 950f..1400f && sheenGradient != null) {
            val sheenP = (t - 950f) / 430f
            val sweep = (-1.15f + 2.30f * sheenP) * iconSize
            sheenMatrix.setTranslate(sweep, sweep * 0.45f)
            sheenGradient?.setLocalMatrix(sheenMatrix)
            val edgeFade = if (sheenP < 0.2f) sheenP / 0.2f else if (sheenP > 0.8f) (1f - sheenP) / 0.2f else 1f
            sheenStrokePaint.alpha = (210f * clamp01(edgeFade)).toInt()
            for (i in scaledPaths.indices) {
                canvas.drawPath(scaledPaths[i], sheenStrokePaint)
            }
        }

        canvas.restore()

        // 4. Crisp "CurlyPlay" typography glide-up & fade-in (1050..1500ms)
        val textP = decelerate.getInterpolation(clamp01((t - 1050f) / 450f))
        if (textP > 0f) {
            val slideY = (1f - textP) * 18f * density
            val titleY = cy + iconSize * 0.5f + 38f * density + slideY
            titlePaint.alpha = (255f * textP).toInt()
            canvas.drawText("CurlyPlay", cx, titleY, titlePaint)
        }

        // 5. Minimalist animated loading bar + subtle "იტვირთება..." (1250ms+)
        val barAlpha = decelerate.getInterpolation(clamp01((t - 1250f) / 350f))
        if (barAlpha > 0f) {
            val barWidth = 176f * density
            val barHeight = 3f * density
            val barTop = cy + iconSize * 0.5f + 58f * density
            val barRadius = barHeight * 0.5f
            barRect.set(cx - barWidth * 0.5f, barTop, cx + barWidth * 0.5f, barTop + barHeight)

            barTrackPaint.alpha = (255f * barAlpha).toInt()
            canvas.drawRoundRect(barRect, barRadius, barRadius, barTrackPaint)

            val pillWidth = barWidth * 0.34f
            val travel = barWidth + pillWidth
            val pillLeft = (cx - barWidth * 0.5f - pillWidth) + travel * loaderPhase
            val clampedLeft = max(barRect.left, pillLeft)
            val clampedRight = min(barRect.right, pillLeft + pillWidth)
            if (clampedRight > clampedLeft) {
                pillRect.set(clampedLeft, barTop, clampedRight, barTop + barHeight)
                barFillPaint.alpha = (240f * barAlpha).toInt()
                canvas.drawRoundRect(pillRect, barRadius, barRadius, barFillPaint)
            }

            subtitlePaint.alpha = (210f * barAlpha).toInt()
            canvas.drawText("იტვირთება...", cx, barTop + 22f * density, subtitlePaint)
        }
    }

    private fun computeSnapScale(t: Float): Float {
        return when {
            t < 900f -> 0.94f
            t < 1100f -> {
                val p = decelerate.getInterpolation((t - 900f) / 200f)
                0.94f + (1.04f - 0.94f) * p
            }
            t < 1350f -> {
                val p = decelerate.getInterpolation((t - 1100f) / 250f)
                1.04f - (1.04f - 1.00f) * p
            }
            else -> 1.00f
        }
    }

    private fun clamp01(v: Float): Float = max(0f, min(1f, v))

    private fun buildUnitStrokes(): List<AnimatedStroke> {
        fun quad(x0: Float, y0: Float, qx: Float, qy: Float, x2: Float, y2: Float): Path =
            Path().apply {
                moveTo(x0, y0)
                quadTo(qx, qy, x2, y2)
            }

        fun line(x0: Float, y0: Float, x1: Float, y1: Float): Path =
            Path().apply {
                moveTo(x0, y0)
                lineTo(x1, y1)
            }

        // Exact 108x108 CurlyPlay logo geometry drawn sequentially in 6 kinetic beats (150..950ms)
        return listOf(
            // Beat 1: Top-left rounded corner arc
            AnimatedStroke(quad(33.00f, 33.00f, 33.00f, 28.00f, 37.33f, 30.50f), 150f, 150f),
            // Beat 2: Left vertical edge (3 dashes sequentially)
            AnimatedStroke(line(33.00f, 39.00f, 33.00f, 45.00f), 260f, 110f),
            AnimatedStroke(line(33.00f, 51.00f, 33.00f, 57.00f), 315f, 110f),
            AnimatedStroke(line(33.00f, 63.00f, 33.00f, 69.00f), 370f, 110f),
            // Beat 3: Bottom-left rounded corner arc
            AnimatedStroke(quad(33.00f, 75.00f, 33.00f, 80.00f, 37.33f, 77.50f), 430f, 140f),
            // Beat 4: Bottom-right edge (3 dashes sequentially)
            AnimatedStroke(line(42.53f, 74.50f, 47.72f, 71.50f), 515f, 110f),
            AnimatedStroke(line(52.92f, 68.50f, 58.11f, 65.50f), 565f, 110f),
            AnimatedStroke(line(63.31f, 62.50f, 68.51f, 59.50f), 615f, 110f),
            // Beat 5: Right apex rounded corner arc
            AnimatedStroke(quad(73.70f, 56.50f, 78.03f, 54.00f, 73.70f, 51.50f), 675f, 140f),
            // Beat 6: Top-right edge returning to start (3 dashes sequentially)
            AnimatedStroke(line(68.51f, 48.50f, 63.31f, 45.50f), 745f, 105f),
            AnimatedStroke(line(58.11f, 42.50f, 52.92f, 39.50f), 795f, 105f),
            AnimatedStroke(line(47.72f, 36.50f, 42.53f, 33.50f), 845f, 105f)
        )
    }

    companion object {
        const val CORE_DURATION_MS = 1_900f
    }
}
