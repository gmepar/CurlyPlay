package io.github.gmepar.curlyplay.player

/**
 * 100% Automatic Bandwidth & Rebuffer Quality Adaptation Controller (Zero-UI, Zero-Toast).
 *
 * Continuously observes ExoPlayer's `DefaultBandwidthMeter` estimate and real-time rebuffer
 * events on the active channel, stepping down silently on slow/unstable internet and stepping
 * back up automatically once the connection stabilizes:
 *
 * - [TIER_NORMAL]: Low-RAM caps Auto ABR at 3.8 Mbps / 720p30; Standard/High-RAM allows full
 *   1080p Auto ABR (always with `exceedVideoConstraintsIfNecessary = true`).
 * - [TIER_SLOW_540P]: Triggered silently when estimated bandwidth drops below 2.2 Mbps OR
 *   the channel hits >= 2 genuine rebuffers within 35 seconds (caps ABR to 1.8 Mbps / 540p).
 * - [TIER_ULTRA_SLOW_480P]: Triggered silently if already on [TIER_SLOW_540P] and the channel
 *   hits >= 2 additional genuine rebuffers within 35 seconds (caps ABR to 1.0 Mbps / 480p).
 * - Auto Recovery: After >= 90 seconds of smooth playback with bandwidth >= 4.5 Mbps, silently
 *   restores [TIER_NORMAL].
 */
class AutoQualityController {

    enum class Tier(
        val maxWidth: Int,
        val maxHeight: Int,
        val maxBitrateBps: Int,
        val maxFrameRate: Int
    ) {
        NORMAL(
            maxWidth = Int.MAX_VALUE,
            maxHeight = Int.MAX_VALUE,
            maxBitrateBps = Int.MAX_VALUE,
            maxFrameRate = Int.MAX_VALUE
        ),
        SLOW_540P(
            maxWidth = 960,
            maxHeight = 540,
            maxBitrateBps = 1_800_000,
            maxFrameRate = 30
        ),
        ULTRA_SLOW_480P(
            maxWidth = 854,
            maxHeight = 480,
            maxBitrateBps = 1_000_000,
            maxFrameRate = 30
        )
    }

    var currentTier: Tier = Tier.NORMAL
        private set

    var lastBandwidthBps: Long = -1L
        private set

    private var activeChannelUrl: String? = null
    private var hasRenderedFirstFrame: Boolean = false
    private var smoothPlaybackSinceMs: Long = 0L
    private var tierChangedAtMs: Long = 0L
    private val rebufferTimestampsMs = ArrayDeque<Long>()

    fun resetForChannel(channelUrl: String?, nowMs: Long = 0L) {
        activeChannelUrl = channelUrl
        currentTier = Tier.NORMAL
        hasRenderedFirstFrame = false
        smoothPlaybackSinceMs = 0L
        tierChangedAtMs = nowMs
        rebufferTimestampsMs.clear()
    }

    fun onPlaybackSmooth(nowMs: Long): Boolean {
        hasRenderedFirstFrame = true
        if (smoothPlaybackSinceMs == 0L) {
            smoothPlaybackSinceMs = nowMs
        }
        return evaluateRecovery(nowMs)
    }

    /**
     * Records a genuine mid-playback rebuffer event (only counted after first video frame
     * rendered so initial channel tune never false-triggers a downgrade).
     * Returns true if [currentTier] changed and TrackSelectionParameters should be re-applied.
     */
    fun onRebufferDetected(nowMs: Long): Boolean {
        if (!hasRenderedFirstFrame || activeChannelUrl.isNullOrBlank()) return false
        smoothPlaybackSinceMs = 0L
        rebufferTimestampsMs.addLast(nowMs)
        pruneOldRebuffers(nowMs)

        if (rebufferTimestampsMs.size < REBUFFER_STEP_THRESHOLD) {
            return false
        }

        val nextTier = when (currentTier) {
            Tier.NORMAL -> Tier.SLOW_540P
            Tier.SLOW_540P -> Tier.ULTRA_SLOW_480P
            Tier.ULTRA_SLOW_480P -> Tier.ULTRA_SLOW_480P
        }
        if (nextTier == currentTier) return false

        currentTier = nextTier
        tierChangedAtMs = nowMs
        rebufferTimestampsMs.clear()
        return true
    }

    /**
     * Feeds a fresh bandwidth estimate (in bits/sec) from ExoPlayer's DefaultBandwidthMeter.
     * Returns true if [currentTier] changed and TrackSelectionParameters should be re-applied.
     */
    fun onBandwidthEstimate(bitrateBps: Long, nowMs: Long): Boolean {
        if (bitrateBps <= 0L) return false
        lastBandwidthBps = bitrateBps

        if (currentTier == Tier.NORMAL && bitrateBps < SLOW_BANDWIDTH_THRESHOLD_BPS) {
            currentTier = Tier.SLOW_540P
            tierChangedAtMs = nowMs
            smoothPlaybackSinceMs = 0L
            rebufferTimestampsMs.clear()
            return true
        }

        return evaluateRecovery(nowMs)
    }

    /**
     * Checks whether sustained smooth playback (>= 90s) AND healthy bandwidth (>= 4.5 Mbps)
     * allow silently stepping back up to [Tier.NORMAL].
     */
    fun evaluateRecovery(nowMs: Long): Boolean {
        if (currentTier == Tier.NORMAL) return false
        if (smoothPlaybackSinceMs <= 0L) return false
        if (nowMs - smoothPlaybackSinceMs < RECOVERY_SMOOTH_WINDOW_MS) return false
        if (nowMs - tierChangedAtMs < RECOVERY_SMOOTH_WINDOW_MS) return false
        if (lastBandwidthBps < RECOVERY_BANDWIDTH_THRESHOLD_BPS) return false

        currentTier = Tier.NORMAL
        tierChangedAtMs = nowMs
        rebufferTimestampsMs.clear()
        return true
    }

    private fun pruneOldRebuffers(nowMs: Long) {
        while (rebufferTimestampsMs.isNotEmpty() && nowMs - rebufferTimestampsMs.first() > REBUFFER_WINDOW_MS) {
            rebufferTimestampsMs.removeFirst()
        }
    }

    companion object {
        const val SLOW_BANDWIDTH_THRESHOLD_BPS = 2_200_000L
        const val RECOVERY_BANDWIDTH_THRESHOLD_BPS = 4_500_000L
        const val REBUFFER_WINDOW_MS = 35_000L
        const val REBUFFER_STEP_THRESHOLD = 2
        const val RECOVERY_SMOOTH_WINDOW_MS = 90_000L
    }
}
