package io.github.gmepar.curlyplay.ui

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class SafeLinearLayoutManager @JvmOverloads constructor(
    context: Context,
    orientation: Int = RecyclerView.VERTICAL,
    reverseLayout: Boolean = false
) : LinearLayoutManager(context, orientation, reverseLayout) {

    override fun supportsPredictiveItemAnimations(): Boolean = false

    override fun onLayoutChildren(recycler: RecyclerView.Recycler?, state: RecyclerView.State?) {
        try {
            super.onLayoutChildren(recycler, state)
        } catch (_: IndexOutOfBoundsException) {
            // Prevent RecyclerView fast-scroll adapter inconsistency crash on Android TV
        } catch (_: IllegalStateException) {
            // Guard against nested layout mutations during D-pad key repeat
        }
    }

    override fun scrollVerticallyBy(
        dy: Int,
        recycler: RecyclerView.Recycler?,
        state: RecyclerView.State?
    ): Int {
        return try {
            super.scrollVerticallyBy(dy, recycler, state)
        } catch (_: IndexOutOfBoundsException) {
            0
        } catch (_: IllegalStateException) {
            0
        }
    }

    override fun onFocusSearchFailed(
        focused: View,
        focusDirection: Int,
        recycler: RecyclerView.Recycler,
        state: RecyclerView.State
    ): View? {
        return try {
            val found = super.onFocusSearchFailed(focused, focusDirection, recycler, state)
            if (found != null) return found
            if (orientation != RecyclerView.VERTICAL) return null
            val count = state.itemCount
            if (count <= 0) return null
            val focusedItem = findContainingItemView(focused) ?: focused
            val pos = getPosition(focusedItem)
            if (pos == RecyclerView.NO_POSITION) return null
            when (focusDirection) {
                View.FOCUS_DOWN -> {
                    if (pos < count - 1) {
                        val nextPos = pos + 1
                        scrollToPosition(nextPos)
                        findViewByPosition(nextPos) ?: focusedItem
                    } else {
                        focusedItem
                    }
                }
                View.FOCUS_UP -> {
                    if (pos > 0) {
                        val prevPos = pos - 1
                        scrollToPosition(prevPos)
                        findViewByPosition(prevPos) ?: focusedItem
                    } else {
                        null
                    }
                }
                else -> null
            }
        } catch (_: IndexOutOfBoundsException) {
            focused
        } catch (_: IllegalStateException) {
            focused
        }
    }
}
