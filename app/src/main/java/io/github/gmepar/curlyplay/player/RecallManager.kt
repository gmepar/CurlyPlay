package io.github.gmepar.curlyplay.player

import io.github.gmepar.curlyplay.model.Channel

/**
 * Tracks the currently committed live channel and the immediately previous committed channel
 * so rapid D-pad zapping intermediates never clobber 1-button Recall / Last Channel.
 */
class RecallManager {

    private var committedCurrent: Channel? = null
    private var previousCommitted: Channel? = null

    fun onChannelCommitted(channel: Channel, recordPrevious: Boolean, wasCastMode: Boolean) {
        val current = committedCurrent
        if (recordPrevious && !wasCastMode && current != null && current.url != channel.url) {
            previousCommitted = current
        }
        committedCurrent = channel
    }

    fun recordPreviousExplicit(channel: Channel) {
        previousCommitted = channel
    }

    fun getRecallTarget(activeUrl: String?, isCastMode: Boolean): Channel? {
        val prev = previousCommitted ?: return null
        if (!isCastMode && prev.url == activeUrl) return null
        return prev
    }

    fun hasRecallTarget(activeUrl: String?, isCastMode: Boolean): Boolean {
        return getRecallTarget(activeUrl, isCastMode) != null
    }
}
