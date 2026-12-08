package io.github.gmepar.curlyplay.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

class EqualizerIndicatorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
    }

    private var phase: Float = 0f
    private var animator: ValueAnimator? = null

    fun setBarColor(color: Int) {
        if (barPaint.color != color) {
            barPaint.color = color
            invalidate()
        }
    }

    fun stop() {
        stopLoop()
    }

    private fun syncLoop() {
        if (isAttachedToWindow && isShown) {
            startLoop()
        } else {
            stopLoop()
        }
    }

    private fun startLoop() {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 1050L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                phase = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopLoop() {
        animator?.cancel()
        animator = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncLoop()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncLoop()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barWidth = (w * 0.22f).coerceAtLeast(2f)
        val gap = (w - barWidth * 3f) / 2f
        val corner = barWidth * 0.5f

        val h1 = h * (0.34f + 0.58f * (0.5f + 0.5f * sin(phase.toDouble()).toFloat()))
        val h2 = h * (0.42f + 0.54f * (0.5f + 0.5f * sin((phase + 2.1f).toDouble()).toFloat()))
        val h3 = h * (0.30f + 0.62f * (0.5f + 0.5f * sin((phase + 4.2f).toDouble()).toFloat()))

        var x = 0f
        canvas.drawRoundRect(x, h - h1, x + barWidth, h, corner, corner, barPaint)
        x += barWidth + gap
        canvas.drawRoundRect(x, h - h2, x + barWidth, h, corner, corner, barPaint)
        x += barWidth + gap
        canvas.drawRoundRect(x, h - h3, x + barWidth, h, corner, corner, barPaint)
    }
}
