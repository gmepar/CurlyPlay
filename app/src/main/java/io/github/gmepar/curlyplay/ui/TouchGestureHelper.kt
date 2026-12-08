package io.github.gmepar.curlyplay.ui

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Clean touchscreen gesture controller for Android phones and tablets.
 *
 * Attached solely to touch events on the live video surface so TV D-Pad navigation
 * is 100% untouched. Brightness & volume vertical swipes are strictly gated to
 * non-TV touchscreen devices (`hasTouchscreen && !isTelevision`).
 */
class TouchGestureHelper(
    context: Context,
    private val allowBrightnessVolumeSwipes: Boolean,
    private val callbacks: Callbacks
) : View.OnTouchListener {

    interface Callbacks {
        fun isAmbientMode(): Boolean
        fun exitAmbientModeIfActive(): Boolean
        fun isDrawerOpen(): Boolean
        fun isSeekablePlayback(): Boolean
        fun onSingleTapLiveVideo()
        fun onOpenDrawerFromEdgeSwipe()
        fun onDoubleTapSeek(direction: Int)
        fun getCurrentBrightnessFraction(): Float
        fun onApplyBrightnessFraction(fraction: Float)
        fun getCurrentVolumeFraction(): Float
        fun onApplyVolumeFraction(fraction: Float)
        fun onTouchAdjustmentFinished()
    }

    private enum class DragMode {
        NONE,
        EDGE_DRAWER,
        BRIGHTNESS,
        VOLUME
    }

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(16f)
    private val edgeZonePx = 48f * density
    private val edgeTriggerPx = 64f * density

    private var dragMode = DragMode.NONE
    private var downX = 0f
    private var downY = 0f
    private var viewWidth = 1
    private var viewHeight = 1
    private var startBrightness = 0.5f
    private var startVolume = 0.5f
    private var edgeDrawerTriggered = false

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (callbacks.isAmbientMode()) {
                    callbacks.exitAmbientModeIfActive()
                    return true
                }
                if (callbacks.isDrawerOpen()) {
                    return false
                }
                callbacks.onSingleTapLiveVideo()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (callbacks.isAmbientMode()) {
                    callbacks.exitAmbientModeIfActive()
                    return true
                }
                if (callbacks.isDrawerOpen() || !callbacks.isSeekablePlayback()) {
                    return false
                }
                val direction = if (e.x < viewWidth * 0.5f) -1 else 1
                callbacks.onDoubleTapSeek(direction)
                return true
            }
        }
    )

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        if (v.width > 0) viewWidth = v.width
        if (v.height > 0) viewHeight = v.height

        if (callbacks.isDrawerOpen()) {
            return false
        }

        if (callbacks.isAmbientMode()) {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                callbacks.exitAmbientModeIfActive()
            }
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragMode = DragMode.NONE
                downX = event.x
                downY = event.y
                edgeDrawerTriggered = false
                if (allowBrightnessVolumeSwipes) {
                    startBrightness = callbacks.getCurrentBrightnessFraction().coerceIn(0.05f, 1.0f)
                    startVolume = callbacks.getCurrentVolumeFraction().coerceIn(0.0f, 1.0f)
                }
                gestureDetector.onTouchEvent(event)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY

                if (dragMode == DragMode.NONE) {
                    val absDx = abs(dx)
                    val absDy = abs(dy)
                    if (downX <= edgeZonePx && dx > touchSlop && absDx > absDy * 1.4f) {
                        dragMode = DragMode.EDGE_DRAWER
                    } else if (allowBrightnessVolumeSwipes &&
                        absDy > touchSlop * 1.5f &&
                        absDy > absDx * 1.4f
                    ) {
                        dragMode = if (downX < viewWidth * 0.5f) {
                            DragMode.BRIGHTNESS
                        } else {
                            DragMode.VOLUME
                        }
                    }
                }

                when (dragMode) {
                    DragMode.EDGE_DRAWER -> {
                        if (!edgeDrawerTriggered && dx >= edgeTriggerPx) {
                            edgeDrawerTriggered = true
                            callbacks.onOpenDrawerFromEdgeSwipe()
                        }
                        return true
                    }
                    DragMode.BRIGHTNESS -> {
                        val travelPx = (viewHeight * 0.65f).coerceAtLeast(180f)
                        val deltaFraction = (-dy) / travelPx
                        val next = (startBrightness + deltaFraction).coerceIn(0.05f, 1.0f)
                        callbacks.onApplyBrightnessFraction(next)
                        return true
                    }
                    DragMode.VOLUME -> {
                        val travelPx = (viewHeight * 0.65f).coerceAtLeast(180f)
                        val deltaFraction = (-dy) / travelPx
                        val next = (startVolume + deltaFraction).coerceIn(0.0f, 1.0f)
                        callbacks.onApplyVolumeFraction(next)
                        return true
                    }
                    DragMode.NONE -> {
                        gestureDetector.onTouchEvent(event)
                        return true
                    }
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val wasAdjusting = dragMode == DragMode.BRIGHTNESS || dragMode == DragMode.VOLUME
                val wasEdge = dragMode == DragMode.EDGE_DRAWER
                dragMode = DragMode.NONE
                edgeDrawerTriggered = false
                if (wasAdjusting) {
                    callbacks.onTouchAdjustmentFinished()
                    return true
                }
                if (wasEdge) {
                    return true
                }
                gestureDetector.onTouchEvent(event)
                return true
            }
        }

        return gestureDetector.onTouchEvent(event)
    }
}
