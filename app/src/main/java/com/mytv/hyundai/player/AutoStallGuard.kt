package com.mytv.hyundai.player

import android.os.SystemClock

/**
 * Monitors unexpected mid-playback rebuffer stalls for the active channel.
 * If 2+ stalls occur within a rolling 2-minute window (strictly excluding initial
 * tune, user seeks, pauses, and offline network drops), triggers a session-only
 * 720p/2.5 Mbps cap without mutating the user's permanent Settings preference.
 * Automatically resets the moment the user switches to a different channel.
 */
class AutoStallGuard {

    private var activeChannelUrl: String? = null
    private var hasReachedReady: Boolean = false
    private val stallTimestampsMs = ArrayDeque<Long>()

    var isSessionCapped: Boolean = false
        private set

    fun resetForChannel(channelUrl: String?) {
        activeChannelUrl = channelUrl
        hasReachedReady = false
        stallTimestampsMs.clear()
        isSessionCapped = false
    }

    fun onPlaybackReady() {
        hasReachedReady = true
    }

    /**
     * Records a mid-playback STATE_BUFFERING event.
     * Returns true ONCE when the session crosses the threshold (2+ stalls in 2 min)
     * so the caller can apply the session-only 720p cap and notify the user calmly.
     */
    fun onBufferingStarted(
        enabled: Boolean,
        isPlayWhenReady: Boolean,
        isUserSeeking: Boolean,
        isOffline: Boolean,
        isPausedByLifecycle: Boolean
    ): Boolean {
        if (!enabled || isSessionCapped) return false
        if (!hasReachedReady || !isPlayWhenReady || isUserSeeking || isOffline || isPausedByLifecycle) {
            return false
        }
        if (activeChannelUrl.isNullOrBlank()) return false

        val now = SystemClock.elapsedRealtime()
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

    companion object {
        private const val WINDOW_MS = 2L * 60_000L
        private const val STALL_THRESHOLD = 2
        const val AUTO_STALL_MAX_BITRATE_BPS = 2_500_000
    }
}
