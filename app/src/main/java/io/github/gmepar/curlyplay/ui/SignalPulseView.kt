package io.github.gmepar.curlyplay.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.PI
import kotlin.math.sin

/**
 * Lightweight hardware-friendly broadcast signal emblem for the Offline / Reconnecting overlay.
 * - Offline mode: minimalist center dot + 3 crisp rounded arcs pulsing outward (1.6s cycle).
 * - Reconnected mode: calm emerald checkmark (#34D399) inside a soft ring.
 * - Strictly cancels its ValueAnimator when hidden or detached (0% CPU while online).
 */
class SignalPulseView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val arcRect = RectF()
    private val checkPath = Path()

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.6f * density
        color = 0xFFFFFFFF.toInt()
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }

    private val checkRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        color = 0x5534D399
    }

    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 3.0f * density
        color = EMERALD_COLOR
    }

    private var accentColor: Int = 0xFFFFFFFF.toInt()
    private var reconnected: Boolean = false
    private var phase: Float = 0f
    private var pulseAnimator: ValueAnimator? = null

    fun setAccentColor(color: Int) {
        accentColor = color
        if (!reconnected) {
            arcPaint.color = color
            dotPaint.color = color
            invalidate()
        }
    }

    fun startOfflinePulse() {
        reconnected = false
        arcPaint.color = accentColor
        dotPaint.color = accentColor
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = PULSE_DURATION_MS
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                phase = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun showReconnected() {
        reconnected = true
        stopPulse()
        invalidate()
    }

    fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
    }

    override fun onDetachedFromWindow() {
        stopPulse()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (reconnected) {
            val cx = w * 0.5f
            val cy = h * 0.5f
            val r = minOf(w, h) * 0.40f
            canvas.drawCircle(cx, cy, r, checkRingPaint)
            checkPath.reset()
            checkPath.moveTo(cx - r * 0.42f, cy + r * 0.02f)
            checkPath.lineTo(cx - r * 0.10f, cy + r * 0.34f)
            checkPath.lineTo(cx + r * 0.44f, cy - r * 0.28f)
            canvas.drawPath(checkPath, checkPaint)
            return
        }

        val cx = w * 0.5f
        val baseY = h * 0.78f
        val maxRadius = minOf(w * 0.46f, h * 0.64f)

        // Center dot + 3 staggered outward arcs
        val dotAlpha = computeWaveAlpha(0.0f)
        dotPaint.alpha = dotAlpha
        canvas.drawCircle(cx, baseY, 3.0f * density, dotPaint)

        val radii = floatArrayOf(maxRadius * 0.38f, maxRadius * 0.68f, maxRadius * 0.98f)
        val offsets = floatArrayOf(0.18f, 0.36f, 0.54f)
        for (i in radii.indices) {
            val r = radii[i]
            arcPaint.alpha = computeWaveAlpha(offsets[i])
            arcRect.set(cx - r, baseY - r, cx + r, baseY + r)
            canvas.drawArc(arcRect, -135f, 90f, false, arcPaint)
        }
    }

    private fun computeWaveAlpha(offset: Float): Int {
        val shifted = (phase - offset + 1f) % 1f
        val wave = (0.5f + 0.5f * sin((shifted * 2.0 * PI - PI * 0.5)).toFloat()).coerceIn(0f, 1f)
        val alphaFraction = 0.22f + 0.78f * wave
        return (alphaFraction * 255f).toInt().coerceIn(50, 255)
    }

    companion object {
        private const val PULSE_DURATION_MS = 1_600L
        private const val EMERALD_COLOR = 0xFF34D399.toInt()
    }
}
