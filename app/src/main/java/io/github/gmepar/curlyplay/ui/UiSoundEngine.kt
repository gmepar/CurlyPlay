package io.github.gmepar.curlyplay.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin PCM audio cue synthesizer for CurlyPlay (< 100 KB total memory footprint).
 * - Synthesizes subtle TV-native startup chime and UI navigation sounds directly into
 *   compact 16-bit mono PCM arrays (22,050 Hz) with zero external libraries or media files.
 * - Uses USAGE_ASSISTANCE_SONIFICATION so cues NEVER request/steal ExoPlayer audio focus.
 * - Debounces rapid D-Pad focus ticks (>= 45ms) and wraps all AudioTrack operations in
 *   try/catch(Throwable) so stripped AOSP Android 9 TV HALs never crash or stall UI frames.
 */
class UiSoundEngine(
    private val isStartupChimeEnabled: () -> Boolean,
    private val isUiSoundsEnabled: () -> Boolean
) {

    private val soundExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "CurlyPlay-UiSound").apply { isDaemon = true }
    }

    @Volatile
    private var released: Boolean = false

    @Volatile
    private var lastFocusTickMs: Long = 0L

    private var trackFocusTick: AudioTrack? = null
    private var trackSelect: AudioTrack? = null
    private var trackBack: AudioTrack? = null
    private var trackStartup: AudioTrack? = null

    fun playStartupChime() {
        if (released || !isStartupChimeEnabled()) return
        try {
            soundExecutor.execute {
                if (released) return@execute
                try {
                    val track = trackStartup ?: buildStaticTrack(synthesizeStartupChimePcm()).also {
                        trackStartup = it
                    }
                    replayTrack(track)
                } catch (_: Throwable) {
                    // Safe no-op on restricted audio HALs
                }
            }
        } catch (_: Throwable) {
            // Safe no-op if executor is shutting down
        }
    }

    fun playFocusTick() {
        if (released || !isUiSoundsEnabled()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFocusTickMs < FOCUS_TICK_DEBOUNCE_MS) return
        lastFocusTickMs = now
        try {
            soundExecutor.execute {
                if (released) return@execute
                try {
                    val track = trackFocusTick ?: buildStaticTrack(synthesizeFocusTickPcm()).also {
                        trackFocusTick = it
                    }
                    replayTrack(track)
                } catch (_: Throwable) {
                    // Safe no-op
                }
            }
        } catch (_: Throwable) {
            // Safe no-op if executor is shutting down
        }
    }

    fun playSelect() {
        if (released || !isUiSoundsEnabled()) return
        try {
            soundExecutor.execute {
                if (released) return@execute
                try {
                    val track = trackSelect ?: buildStaticTrack(synthesizeSelectPcm()).also {
                        trackSelect = it
                    }
                    replayTrack(track)
                } catch (_: Throwable) {
                    // Safe no-op
                }
            }
        } catch (_: Throwable) {
            // Safe no-op if executor is shutting down
        }
    }

    fun playBack() {
        if (released || !isUiSoundsEnabled()) return
        try {
            soundExecutor.execute {
                if (released) return@execute
                try {
                    val track = trackBack ?: buildStaticTrack(synthesizeBackPcm()).also {
                        trackBack = it
                    }
                    replayTrack(track)
                } catch (_: Throwable) {
                    // Safe no-op
                }
            }
        } catch (_: Throwable) {
            // Safe no-op if executor is shutting down
        }
    }

    fun release() {
        if (released) return
        released = true
        try {
            soundExecutor.execute {
                releaseTrackSafely(trackStartup)
                releaseTrackSafely(trackFocusTick)
                releaseTrackSafely(trackSelect)
                releaseTrackSafely(trackBack)
                trackStartup = null
                trackFocusTick = null
                trackSelect = null
                trackBack = null
            }
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
        soundExecutor.shutdown()
    }

    private fun replayTrack(track: AudioTrack?) {
        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) return
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
            track.setPlaybackHeadPosition(0)
            track.play()
        } catch (_: Throwable) {
            // Safe recovery if AudioTrack was invalidated by firmware
        }
    }

    private fun buildStaticTrack(pcm: ShortArray): AudioTrack? {
        return try {
            val byteSize = pcm.size * 2
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val track = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(byteSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    android.media.AudioManager.STREAM_SYSTEM,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    byteSize,
                    AudioTrack.MODE_STATIC
                )
            }
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                return null
            }
            track.write(pcm, 0, pcm.size)
            track
        } catch (_: Throwable) {
            null
        }
    }

    private fun releaseTrackSafely(track: AudioTrack?) {
        if (track == null) return
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.stop()
            }
            track.release()
        } catch (_: Throwable) {
            // Safe cleanup
        }
    }

    /** Warm futuristic ~600ms triad swell (C5 + E5 + G5 + C6 shimmer, ~26 KB PCM). */
    private fun synthesizeStartupChimePcm(): ShortArray {
        val count = (SAMPLE_RATE_HZ * 600) / 1000
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val attack = (t / 0.045).coerceIn(0.0, 1.0)
            val env1 = attack * exp(-t * 4.6)
            val env2 = ((t - 0.075) / 0.04).coerceIn(0.0, 1.0) * exp(-(t - 0.075).coerceAtLeast(0.0) * 5.2)
            val env3 = ((t - 0.14) / 0.045).coerceIn(0.0, 1.0) * exp(-(t - 0.14).coerceAtLeast(0.0) * 5.8)

            val noteC5 = sin(twoPi * 523.25 * t) * 0.44 * env1
            val noteE5 = sin(twoPi * 659.25 * t) * 0.34 * env2
            val noteG5 = sin(twoPi * 783.99 * t) * 0.28 * env3
            val shimmerC6 = sin(twoPi * 1046.50 * t) * 0.14 * env3
            val sample = (noteC5 + noteE5 + noteG5 + shimmerC6) * 0.55
            pcm[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    /** Ultra-soft ~16ms woody/glassy focus tick (~700 B PCM). */
    private fun synthesizeFocusTickPcm(): ShortArray {
        val count = (SAMPLE_RATE_HZ * 16) / 1000
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val attack = (t / 0.002).coerceIn(0.0, 1.0)
            val env = attack * exp(-t * 240.0)
            val freq = 920.0 - 240.0 * (t / 0.016)
            val sample = (sin(twoPi * freq * t) * 0.72 + sin(twoPi * (freq * 1.5) * t) * 0.28) * env * 0.24
            pcm[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    /** Subtle ~45ms crisp double-harmonic confirmation tone (~2 KB PCM). */
    private fun synthesizeSelectPcm(): ShortArray {
        val count = (SAMPLE_RATE_HZ * 45) / 1000
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val attack = (t / 0.003).coerceIn(0.0, 1.0)
            val env = attack * exp(-t * 72.0)
            val base = sin(twoPi * 660.0 * t) * 0.55
            val harmonic = sin(twoPi * 990.0 * t) * 0.45 * ((t - 0.008) / 0.006).coerceIn(0.0, 1.0)
            val sample = (base + harmonic) * env * 0.30
            pcm[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    /** Subtle ~35ms soft descending muted tone (~1.5 KB PCM). */
    private fun synthesizeBackPcm(): ShortArray {
        val count = (SAMPLE_RATE_HZ * 35) / 1000
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val attack = (t / 0.003).coerceIn(0.0, 1.0)
            val env = attack * exp(-t * 88.0)
            val freq = 520.0 - 160.0 * (t / 0.035)
            val sample = sin(twoPi * freq * t) * env * 0.24
            pcm[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 22_050
        private const val FOCUS_TICK_DEBOUNCE_MS = 45L
    }
}
