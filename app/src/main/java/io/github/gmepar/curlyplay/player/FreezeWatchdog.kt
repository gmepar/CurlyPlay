package io.github.gmepar.curlyplay.player

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * Silent Video Freeze Watchdog for AOSP Android 9 MediaCodec / IPTV streams.
 * Checks ExoPlayer's rendered video frame counter every 2 seconds ONLY while actively
 * playing a video channel (isPlaying && STATE_READY && !audioOnly && video track active).
 * If the rendered frame count stays completely frozen for 10 consecutive seconds (5 ticks),
 * triggers a soft recovery callback WITHOUT black-screen reload loops (capped at 2 attempts
 * per channel session).
 */
@OptIn(UnstableApi::class)
class FreezeWatchdog(
    private val mainHandler: Handler,
    private val getPlayer: () -> ExoPlayer?,
    private val isEligibleForCheck: () -> Boolean,
    private val onVideoFrozen: (attemptNumber: Int) -> Unit
) {

    private var running: Boolean = false
    private var lastRenderedFrames: Int = -1
    private var stagnantTicks: Int = 0
    private var recoveryAttempts: Int = 0

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            evaluateTick()
            if (running) {
                mainHandler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        lastRenderedFrames = -1
        stagnantTicks = 0
        mainHandler.removeCallbacks(pollRunnable)
        mainHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
    }

    fun stop() {
        running = false
        stagnantTicks = 0
        lastRenderedFrames = -1
        mainHandler.removeCallbacks(pollRunnable)
    }

    fun resetForChannel() {
        lastRenderedFrames = -1
        stagnantTicks = 0
        recoveryAttempts = 0
    }

    fun resetCounterOnly() {
        lastRenderedFrames = -1
        stagnantTicks = 0
    }

    private fun evaluateTick() {
        if (!isEligibleForCheck()) {
            stagnantTicks = 0
            lastRenderedFrames = -1
            return
        }
        val player = getPlayer() ?: return
        if (!player.isPlaying || player.playbackState != Player.STATE_READY) {
            stagnantTicks = 0
            lastRenderedFrames = -1
            return
        }
        // Never treat radio / audio-only streams as frozen video
        if (!player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
            stagnantTicks = 0
            lastRenderedFrames = -1
            return
        }

        val counters = player.videoDecoderCounters
        val rendered = counters?.renderedOutputBufferCount ?: return
        if (rendered <= 0) {
            // Still waiting for first frame; handled by initial startup / failover
            stagnantTicks = 0
            lastRenderedFrames = rendered
            return
        }

        if (lastRenderedFrames < 0 || rendered != lastRenderedFrames) {
            lastRenderedFrames = rendered
            stagnantTicks = 0
            return
        }

        stagnantTicks++
        if (stagnantTicks >= STAGNANT_TICKS_THRESHOLD) {
            stagnantTicks = 0
            lastRenderedFrames = -1
            if (recoveryAttempts < MAX_ATTEMPTS_PER_CHANNEL) {
                recoveryAttempts++
                onVideoFrozen(recoveryAttempts)
            }
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 2_000L
        private const val STAGNANT_TICKS_THRESHOLD = 5 // 5 * 2s = 10 consecutive seconds frozen
        const val MAX_ATTEMPTS_PER_CHANNEL = 2
    }
}
