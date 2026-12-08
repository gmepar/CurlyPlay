package io.github.gmepar.curlyplay.ui

import android.os.SystemClock
import android.view.View
import androidx.recyclerview.widget.RecyclerView

/**
 * Deterministic D-pad vertical focus and scroll stepper for Android TV RecyclerViews.
 *
 * Prevents visible-row focus looping on AOSP Android 9 during sustained DPAD_DOWN / DPAD_UP
 * key repeats by advancing adapter positions explicitly, canceling competing smooth scrolls,
 * keeping the focused row centered with lookahead rows, and tracking in-flight post-layout
 * focus transfers.
 */
class VerticalFocusStepper(
    private val recyclerView: RecyclerView,
    private val resolveTarget: ((rawTarget: Int, preferDown: Boolean) -> Int)? = null,
    private val focusChildResolver: ((RecyclerView.ViewHolder) -> View)? = null
) {
    private var pendingPos: Int = RecyclerView.NO_POSITION
    private var pendingSetAtMs: Long = 0L
    private var pendingRunnable: Runnable? = null

    fun reset() {
        pendingRunnable?.let { recyclerView.removeCallbacks(it) }
        pendingRunnable = null
        pendingPos = RecyclerView.NO_POSITION
        pendingSetAtMs = 0L
    }

    fun hasPendingFocus(): Boolean {
        val count = recyclerView.adapter?.itemCount ?: 0
        return pendingPos in 0 until count &&
            (SystemClock.uptimeMillis() - pendingSetAtMs) <= PENDING_TTL_MS
    }

    fun onItemFocused(position: Int) {
        if (position == pendingPos) {
            pendingPos = RecyclerView.NO_POSITION
            pendingSetAtMs = 0L
        }
    }

    /**
     * Steps focus vertically by [delta] (+1/-1 for DPAD, +10/-10 for PAGE/CH).
     * Returns true if the event was handled and consumed.
     */
    fun step(
        delta: Int,
        isRepeating: Boolean = false,
        onEscapeTop: (() -> Boolean)? = null,
        onEscapeBottom: (() -> Boolean)? = null
    ): Boolean {
        val count = recyclerView.adapter?.itemCount ?: 0
        if (count <= 0 || delta == 0) return false

        val now = SystemClock.uptimeMillis()
        val focusedChild = recyclerView.focusedChild
        val focusedAdapterPos = if (focusedChild != null) {
            recyclerView.getChildAdapterPosition(focusedChild)
        } else {
            RecyclerView.NO_POSITION
        }

        val hasRecentPending = pendingPos in 0 until count && (now - pendingSetAtMs) <= PENDING_TTL_MS
        val basePos = when {
            hasRecentPending -> pendingPos
            focusedAdapterPos in 0 until count -> focusedAdapterPos
            else -> return false
        }

        if (delta < 0 && basePos <= 0) {
            if (isRepeating) return true
            reset()
            return onEscapeTop?.invoke() ?: true
        }
        if (delta > 0 && basePos >= count - 1) {
            if (isRepeating) return true
            reset()
            return onEscapeBottom?.invoke() ?: true
        }

        val rawTarget = (basePos + delta).coerceIn(0, count - 1)
        val targetPos = (resolveTarget?.invoke(rawTarget, delta > 0) ?: rawTarget)
            .coerceIn(0, count - 1)

        if (targetPos == basePos) {
            if (delta < 0 && !isRepeating && onEscapeTop != null) {
                reset()
                return onEscapeTop()
            }
            if (delta > 0 && !isRepeating && onEscapeBottom != null) {
                reset()
                return onEscapeBottom()
            }
            return true
        }

        recyclerView.stopScroll()
        pendingRunnable?.let { recyclerView.removeCallbacks(it) }
        pendingPos = targetPos
        pendingSetAtMs = now

        val lm = recyclerView.layoutManager as? SafeLinearLayoutManager
        val rvHeight = recyclerView.height
        val padTop = recyclerView.paddingTop
        val padBottom = recyclerView.paddingBottom
        val existingHolder = recyclerView.findViewHolderForAdapterPosition(targetPos)

        if (existingHolder != null && rvHeight > 0) {
            val rowView = existingHolder.itemView
            val rowH = rowView.height.coerceAtLeast(1)
            val safeTop = padTop + (rowH / 2)
            val safeBottom = rvHeight - padBottom - (rowH / 2)
            val needsScroll = rowView.top < safeTop || rowView.bottom > safeBottom

            if (needsScroll) {
                if (lm != null) {
                    val centerOffset = ((rvHeight - rowH) / 2).coerceAtLeast(padTop)
                    lm.scrollToPositionWithOffset(targetPos, centerOffset)
                } else {
                    recyclerView.scrollToPosition(targetPos)
                }
            }

            if (!needsScroll) {
                val holderNow = recyclerView.findViewHolderForAdapterPosition(targetPos)
                if (holderNow != null) {
                    requestFocusOn(holderNow)
                    pendingPos = RecyclerView.NO_POSITION
                    pendingSetAtMs = 0L
                    return true
                }
            }
        } else {
            if (lm != null && rvHeight > 0) {
                val approxRowH = (focusedChild?.height ?: 0).coerceAtLeast(1)
                val centerOffset = ((rvHeight - approxRowH) / 2).coerceAtLeast(padTop)
                lm.scrollToPositionWithOffset(targetPos, centerOffset)
            } else {
                recyclerView.scrollToPosition(targetPos)
            }
        }

        val focusTask = Runnable {
            val liveCount = recyclerView.adapter?.itemCount ?: 0
            if (targetPos !in 0 until liveCount) return@Runnable
            val holder = recyclerView.findViewHolderForAdapterPosition(targetPos)
            if (holder != null) {
                requestFocusOn(holder)
            } else {
                recyclerView.scrollToPosition(targetPos)
                recyclerView.post {
                    val retryCount = recyclerView.adapter?.itemCount ?: 0
                    if (targetPos in 0 until retryCount) {
                        recyclerView.findViewHolderForAdapterPosition(targetPos)?.let {
                            requestFocusOn(it)
                        }
                    }
                }
            }
        }
        pendingRunnable = focusTask
        recyclerView.post(focusTask)
        return true
    }

    private fun requestFocusOn(holder: RecyclerView.ViewHolder) {
        val target = focusChildResolver?.invoke(holder) ?: holder.itemView
        target.requestFocus()
    }

    companion object {
        private const val PENDING_TTL_MS = 220L
    }
}
