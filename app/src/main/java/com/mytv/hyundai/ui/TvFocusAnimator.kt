package com.mytv.hyundai.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

object TvFocusAnimator {

    private val DECEL_INTERPOLATOR = DecelerateInterpolator(2.2f)
    private val FOCUS_IN_INTERPOLATOR = OvershootInterpolator(1.15f)

    private const val FOCUS_DURATION_MS = 120L
    private const val DRAWER_IN_MS = 220L
    private const val DRAWER_OUT_MS = 180L
    private const val PILL_IN_MS = 220L
    private const val PILL_OUT_MS = 280L
    private const val DIALOG_IN_MS = 170L

    fun applyFocusScale(view: View, hasFocus: Boolean, scale: Float = 1.035f) {
        val targetScale = if (hasFocus) scale else 1.0f
        val targetZ = if (hasFocus) 6f else 0f
        view.animate().cancel()
        view.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .translationZ(targetZ)
            .setDuration(FOCUS_DURATION_MS)
            .setInterpolator(if (hasFocus) FOCUS_IN_INTERPOLATOR else DECEL_INTERPOLATOR)
            .setListener(null)
            .start()
    }

    fun attach(
        view: View,
        scale: Float = 1.035f,
        onFocusChanged: ((Boolean) -> Unit)? = null
    ) {
        view.setOnFocusChangeListener { v, hasFocus ->
            applyFocusScale(v, hasFocus, scale)
            onFocusChanged?.invoke(hasFocus)
        }
    }

    fun resetImmediate(view: View) {
        view.animate().setListener(null).cancel()
        view.scaleX = 1.0f
        view.scaleY = 1.0f
        view.translationZ = 0f
    }

    fun pulse(view: View, peakScale: Float = 1.07f) {
        val restScale = if (view.hasFocus()) 1.035f else 1.0f
        view.animate().setListener(null).cancel()
        view.animate()
            .scaleX(peakScale)
            .scaleY(peakScale)
            .setDuration(75L)
            .setInterpolator(DECEL_INTERPOLATOR)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.animate()
                        .scaleX(restScale)
                        .scaleY(restScale)
                        .setDuration(110L)
                        .setInterpolator(DECEL_INTERPOLATOR)
                        .setListener(null)
                        .start()
                }
            })
            .start()
    }

    fun animateDialogEnter(contentView: View) {
        contentView.animate().setListener(null).cancel()
        contentView.alpha = 0f
        contentView.scaleX = 0.95f
        contentView.scaleY = 0.95f
        contentView.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(DIALOG_IN_MS)
            .setInterpolator(DECEL_INTERPOLATOR)
            .setListener(null)
            .start()
    }

    fun animateSlideInFromLeft(view: View, scrim: View?) {
        val density = view.resources.displayMetrics.density
        val startOffset = -56f * density

        view.animate().setListener(null).cancel()
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.translationX = startOffset
        view.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(DRAWER_IN_MS)
            .setInterpolator(DECEL_INTERPOLATOR)
            .setListener(null)
            .start()

        if (scrim != null) {
            scrim.animate().setListener(null).cancel()
            scrim.visibility = View.VISIBLE
            scrim.alpha = 0f
            scrim.animate()
                .alpha(1f)
                .setDuration(DRAWER_IN_MS)
                .setInterpolator(DECEL_INTERPOLATOR)
                .setListener(null)
                .start()
        }
    }

    fun animateSlideOutToLeft(view: View, scrim: View?, onEnd: (() -> Unit)? = null) {
        val density = view.resources.displayMetrics.density
        val endOffset = -44f * density

        view.animate().setListener(null).cancel()
        view.animate()
            .alpha(0f)
            .translationX(endOffset)
            .setDuration(DRAWER_OUT_MS)
            .setInterpolator(DECEL_INTERPOLATOR)
            .setListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        view.visibility = View.GONE
                        view.alpha = 1f
                        view.translationX = 0f
                        onEnd?.invoke()
                    }
                }
            })
            .start()

        if (scrim != null) {
            scrim.animate().setListener(null).cancel()
            scrim.animate()
                .alpha(0f)
                .setDuration(DRAWER_OUT_MS)
                .setInterpolator(DECEL_INTERPOLATOR)
                .setListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }
                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled) {
                            scrim.visibility = View.GONE
                            scrim.alpha = 1f
                        }
                    }
                })
                .start()
        }
    }

    fun animateGlideUpIn(view: View, scrim: View?) {
        val density = view.resources.displayMetrics.density
        val startOffset = 24f * density

        val alreadyVisible = view.visibility == View.VISIBLE && view.alpha > 0.92f && view.translationY == 0f
        view.animate().setListener(null).cancel()
        view.visibility = View.VISIBLE
        if (!alreadyVisible) {
            view.alpha = 0f
            view.translationY = startOffset
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(PILL_IN_MS)
                .setInterpolator(DECEL_INTERPOLATOR)
                .setListener(null)
                .start()
        } else {
            view.alpha = 1f
            view.translationY = 0f
        }

        if (scrim != null) {
            val scrimReady = scrim.visibility == View.VISIBLE && scrim.alpha > 0.92f
            scrim.animate().setListener(null).cancel()
            scrim.visibility = View.VISIBLE
            if (!scrimReady) {
                scrim.alpha = 0f
                scrim.animate()
                    .alpha(1f)
                    .setDuration(PILL_IN_MS)
                    .setInterpolator(DECEL_INTERPOLATOR)
                    .setListener(null)
                    .start()
            } else {
                scrim.alpha = 1f
            }
        }
    }

    fun animateGlideDownOut(view: View, scrim: View?, keepScrimVisible: Boolean = false, onEnd: (() -> Unit)? = null) {
        if (view.visibility != View.VISIBLE) {
            onEnd?.invoke()
            return
        }
        val density = view.resources.displayMetrics.density
        val endOffset = 16f * density

        view.animate().setListener(null).cancel()
        view.animate()
            .alpha(0f)
            .translationY(endOffset)
            .setDuration(PILL_OUT_MS)
            .setInterpolator(DECEL_INTERPOLATOR)
            .setListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        view.visibility = View.GONE
                        view.alpha = 1f
                        view.translationY = 0f
                        onEnd?.invoke()
                    }
                }
            })
            .start()

        if (scrim != null && !keepScrimVisible) {
            scrim.animate().setListener(null).cancel()
            scrim.animate()
                .alpha(0f)
                .setDuration(PILL_OUT_MS)
                .setInterpolator(DECEL_INTERPOLATOR)
                .setListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }
                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled) {
                            scrim.visibility = View.GONE
                            scrim.alpha = 1f
                        }
                    }
                })
                .start()
        }
    }

    fun hideImmediate(view: View, scrim: View? = null, keepScrimVisible: Boolean = false) {
        view.animate().setListener(null).cancel()
        view.visibility = View.GONE
        view.alpha = 1f
        view.translationX = 0f
        view.translationY = 0f
        if (scrim != null && !keepScrimVisible) {
            scrim.animate().setListener(null).cancel()
            scrim.visibility = View.GONE
            scrim.alpha = 1f
        }
    }
}
