package io.github.gmepar.curlyplay.player

import android.os.SystemClock

/**
 * Monitors genuine mid-playback rebuffer stalls (> 2.0 seconds) for the active channel.
 * Micro-blips (< 2s), initial tune, user seeks, pauses, and offline network drops are ignored.
 * If 3 genuine stalls occur within a rolling 2-minute window, triggers a session-only
 * 720p/2.5 Mbps TrackSelectionParameters cap IN-PLACE (zero player.prepare(), zero black screen)
 * without mutating the user's permanent Settings preference.
 * Automatically resets the moment the user switches to a different channel.
 */
class AutoStallGuard {

    private var activeChannelUrl: String? = null
    private var hasReachedReady: Boolean = false
    private var bufferingStartMs: Long = 0L
    private var currentStallCounted: Boolean = false
    private val stallTimestampsMs = ArrayDeque<Long>()

    var isSessionCapped: Boolean = false
        private set

    fun resetForChannel(channelUrl: String?) {
        activeChannelUrl = channelUrl
        hasReachedReady = false
        bufferingStartMs = 0L
        currentStallCounted = false
        stallTimestampsMs.clear()
        isSessionCapped = false
    }

    /**
     * Marks start of STATE_BUFFERING. Does NOT immediately count a stall —
     * caller checks [checkSustainedStall] after [MIN_STALL_DURATION_MS] and/or on [onPlaybackReady].
     */
    fun onBufferingStarted(
        enabled: Boolean,
        isPlayWhenReady: Boolean,
        isUserSeeking: Boolean,
        isOffline: Boolean,
        isPausedByLifecycle: Boolean
    ): Boolean {
        if (!enabled || isSessionCapped || !hasReachedReady ||
            !isPlayWhenReady || isUserSeeking || isOffline || isPausedByLifecycle ||
            activeChannelUrl.isNullOrBlank()
        ) {
            bufferingStartMs = 0L
            currentStallCounted = false
            return false
        }
        if (bufferingStartMs == 0L) {
            bufferingStartMs = SystemClock.elapsedRealtime()
            currentStallCounted = false
        }
        return false
    }

    /**
     * Called ~2s after buffering began (or when playback resumes) to commit a genuine stall
     * only if buffering lasted > 2.0 seconds. Returns true ONCE when the session crosses
     * 3 genuine stalls within 120 seconds.
     */
    fun checkSustainedStall(enabled: Boolean): Boolean {
        if (!enabled || isSessionCapped || bufferingStartMs == 0L || currentStallCounted) {
            return false
        }
        val now = SystemClock.elapsedRealtime()
        if (now - bufferingStartMs < MIN_STALL_DURATION_MS) {
            return false
        }
        currentStallCounted = true
        stallTimestampsMs.addLast(now)
        while (stallTimestampsMs.isNotEmpty() && now - stallTimestampsMs.first() > WINDOW_MS) {
            stallTimestampsMs.removeFirst()
        }
        if (stallTimestampsMs.size >= STALL_THRESHOLD) {
            isSessionCapped = true
            return true
        }
        return false
    }

    fun onPlaybackReady(enabled: Boolean = true): Boolean {
        val triggered = checkSustainedStall(enabled)
        hasReachedReady = true
        bufferingStartMs = 0L
        currentStallCounted = false
        return triggered
    }

    fun cancelActiveBuffering() {
        bufferingStartMs = 0L
        currentStallCounted = false
    }

    companion object {
        const val MIN_STALL_DURATION_MS = 2_000L
        private const val WINDOW_MS = 120_000L
        private const val STALL_THRESHOLD = 3
        const val AUTO_STALL_MAX_BITRATE_BPS = 2_500_000
    }
}
