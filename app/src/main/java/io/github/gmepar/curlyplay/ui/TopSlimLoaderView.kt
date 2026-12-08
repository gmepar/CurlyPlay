package io.github.gmepar.curlyplay.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout

/**
 * Ultra-slim 2.5dp accent-tinted top progress loader driven purely by hardware
 * translationX animation (0 allocations per frame, 60fps on 1 GB RAM TVs).
 */
class TopSlimLoaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val barView = View(context)
    private var accentColor: Int = Color.WHITE
    private var sweepAnimator: ObjectAnimator? = null
    private var isActive: Boolean = false

    init {
        clipChildren = true
        clipToPadding = true
        isFocusable = false
        isClickable = false
        setBackgroundColor(0x28FFFFFF)

        val barHeightPx = (2.5f * resources.displayMetrics.density).toInt().coerceAtLeast(2)
        barView.layoutParams = LayoutParams(0, barHeightPx)
        barView.isFocusable = false
        barView.isClickable = false
        applyBarDrawable()
        addView(barView)
        visibility = View.GONE
    }

    fun setAccentColor(color: Int) {
        if (accentColor == color) return
        accentColor = color
        applyBarDrawable()
    }

    fun startLoading() {
        isActive = true
        visibility = View.VISIBLE
        if (width > 0) {
            startSweepAnimator()
        }
    }

    fun stopLoading() {
        isActive = false
        cancelAnimator()
        visibility = View.GONE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0) {
            val barWidth = (w * 0.34f).toInt().coerceAtLeast(120)
            val lp = barView.layoutParams
            if (lp.width != barWidth) {
                lp.width = barWidth
                barView.layoutParams = lp
            }
            if (isActive) {
                startSweepAnimator()
            }
        }
    }

    override fun onDetachedFromWindow() {
        cancelAnimator()
        super.onDetachedFromWindow()
    }

    private fun startSweepAnimator() {
        val totalW = width.toFloat()
        if (totalW <= 0f) return
        val barW = (totalW * 0.34f).coerceAtLeast(120f)
        val lp = barView.layoutParams
        if (lp.width != barW.toInt()) {
            lp.width = barW.toInt()
            barView.layoutParams = lp
        }
        cancelAnimator()
        barView.translationX = -barW
        sweepAnimator = ObjectAnimator.ofFloat(barView, View.TRANSLATION_X, -barW, totalW).apply {
            duration = SWEEP_DURATION_MS
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun cancelAnimator() {
        sweepAnimator?.cancel()
        sweepAnimator = null
    }

    private fun applyBarDrawable() {
        val edgeColor = (accentColor and 0x00FFFFFF) or 0x1A000000
        barView.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(edgeColor, accentColor, accentColor, edgeColor)
        )
    }

    companion object {
        private const val SWEEP_DURATION_MS = 1_100L
    }
}
