package io.github.gmepar.curlyplay.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.PI
import kotlin.math.sin

/**
 * Lightweight pure-Canvas animated sliding toggle switch (48dp x 26dp) for Settings Hub.
 * - Non-focusable / non-clickable so the parent Settings row retains crisp D-Pad focus.
 * - animate = false snaps immediately (initial bind & RecyclerView recycling -> zero phantom slides).
 * - animate = true glides smoothly over 220ms with PathInterpolator(0.22f, 1f, 0.36f, 1f),
 *   ArgbEvaluator track color blending, and a subtle mid-slide tactile capsule thumb stretch.
 */
class SmoothToggleSwitch @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val argbEvaluator = ArgbEvaluator()
    private val trackRect = RectF()
    private val thumbRect = RectF()
    private val shadowRect = RectF()
    private val glowRect = RectF()

    private val trackFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val trackBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val thumbGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val thumbShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x48000000
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private var checked: Boolean = false
    private var progress: Float = 0f
    private var accentColor: Int = 0xFFFFFFFF.toInt()
    private var slideAnimator: ValueAnimator? = null

    init {
        isFocusable = false
        isClickable = false
    }

    fun setAccentColor(color: Int) {
        if (accentColor == color) return
        accentColor = color
        invalidate()
    }

    fun setChecked(isChecked: Boolean, animate: Boolean) {
        val target = if (isChecked) 1f else 0f
        if (!animate) {
            checked = isChecked
            slideAnimator?.cancel()
            slideAnimator = null
            if (progress != target) {
                progress = target
                invalidate()
            } else {
                invalidate()
            }
            return
        }

        val changed = checked != isChecked || progress != target
        checked = isChecked
        if (!changed) return

        slideAnimator?.cancel()
        slideAnimator = ValueAnimator.ofFloat(progress, target).apply {
            duration = SLIDE_DURATION_MS
            interpolator = EASE_OUT_QUINT
            addUpdateListener { anim ->
                progress = (anim.animatedValue as Float).coerceIn(0f, 1f)
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        slideAnimator?.cancel()
        slideAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = (DEFAULT_WIDTH_DP * density).toInt()
        val desiredH = (DEFAULT_HEIGHT_DP * density).toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val p = progress.coerceIn(0f, 1f)
        val halfStroke = trackBorderPaint.strokeWidth * 0.5f
        val trackRadius = h * 0.5f

        // Smoothly blend track fill & subtle inner hairline border
        val onTrackColor = resolveLegibleOnTrackColor(accentColor)
        trackFillPaint.color = argbEvaluator.evaluate(p, OFF_TRACK_COLOR, onTrackColor) as Int
        trackBorderPaint.color = argbEvaluator.evaluate(p, OFF_BORDER_COLOR, ON_BORDER_COLOR) as Int

        trackRect.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke)
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackFillPaint)
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackBorderPaint)

        // Tactile circular thumb (20dp) with gentle mid-slide capsule stretch (+3dp at progress=0.5)
        val inset = 3f * density
        val thumbDia = minOf(THUMB_DIAMETER_DP * density, (h - inset * 2f).coerceAtLeast(4f))
        val stretch = sin(p * PI).toFloat() * (THUMB_STRETCH_DP * density)
        val thumbW = thumbDia + stretch
        val thumbH = thumbDia
        val thumbR = thumbH * 0.5f
        val travel = (w - inset * 2f - thumbW).coerceAtLeast(0f)
        val left = inset + travel * p
        val top = (h - thumbH) * 0.5f

        if (p > 0.02f) {
            val glowAlpha = (p * 56f).toInt().coerceIn(0, 56)
            thumbGlowPaint.color = Color.argb(
                glowAlpha,
                Color.red(accentColor),
                Color.green(accentColor),
                Color.blue(accentColor)
            )
            val pad = 1.5f * density
            glowRect.set(left - pad, top - pad, left + thumbW + pad, top + thumbH + pad)
            canvas.drawRoundRect(glowRect, thumbR + pad, thumbR + pad, thumbGlowPaint)
        }

        val shadowOffset = 1f * density
        shadowRect.set(left, top + shadowOffset, left + thumbW, top + thumbH + shadowOffset)
        canvas.drawRoundRect(shadowRect, thumbR, thumbR, thumbShadowPaint)

        thumbRect.set(left, top, left + thumbW, top + thumbH)
        canvas.drawRoundRect(thumbRect, thumbR, thumbR, thumbPaint)
    }

    private fun resolveLegibleOnTrackColor(color: Int): Int {
        val luminance = (0.299f * Color.red(color) +
            0.587f * Color.green(color) +
            0.114f * Color.blue(color)) / 255f
        // Preserve crisp contrast between white thumb and Classic White (#FFFFFF) accent track
        return if (luminance > 0.85f) PEARL_WHITE_ON_TRACK else color
    }

    companion object {
        private const val DEFAULT_WIDTH_DP = 48f
        private const val DEFAULT_HEIGHT_DP = 26f
        private const val THUMB_DIAMETER_DP = 20f
        private const val THUMB_STRETCH_DP = 3f
        private const val SLIDE_DURATION_MS = 220L
        private const val OFF_TRACK_COLOR = 0xFF2B3040.toInt()
        private const val PEARL_WHITE_ON_TRACK = 0xFFAEB8CC.toInt()
        private const val OFF_BORDER_COLOR = 0x2AFFFFFF
        private const val ON_BORDER_COLOR = 0x4DFFFFFF
        private val EASE_OUT_QUINT = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    }
}
