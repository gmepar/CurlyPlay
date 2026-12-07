package com.mytv.hyundai.ui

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
            super.onFocusSearchFailed(focused, focusDirection, recycler, state)
        } catch (_: IndexOutOfBoundsException) {
            focused
        } catch (_: IllegalStateException) {
            focused
        }
    }
}
