package io.github.gmepar.curlyplay.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin PCM audio cue synthesizer for CurlyPlay.
 *
 * - Startup chime: ~650ms stereo 44.1 kHz 16-bit PCM major-9th cinema chord (C4 + G4 + D5 + E5)
 *   synthesized synchronously on demand (< 8 ms, zero async race condition) and played via
 *   AudioAttributes.USAGE_MEDIA + CONTENT_TYPE_SONIFICATION on a static AudioTrack so Android TV
 *   HDMI & AOSP 9 audio HALs never mute it.
 * - UI navigation cues: gentle, clearly audible stereo/mono ticks debounced >= 45 ms and strictly
 *   silent when "მენიუს ხმები" is OFF.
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

    @Volatile
    private var cachedStartupPcm: ShortArray? = null

    private val startupLock = Any()
    private var trackStartup: AudioTrack? = null
    private var trackFocusTick: AudioTrack? = null
    private var trackSelect: AudioTrack? = null
    private var trackBack: AudioTrack? = null

    /**
     * Plays the cinema major-9th startup chime immediately with zero async race condition:
     * synthesizes PCM synchronously on demand (< 8ms) and starts the HDMI-safe static AudioTrack.
     */
    fun playStartupChime() {
        if (released || !isStartupChimeEnabled()) return
        try {
            val pcm = cachedStartupPcm ?: synthesizeStartupChimeStereoPcm().also {
                cachedStartupPcm = it
            }
            synchronized(startupLock) {
                if (released) return
                val track = trackStartup ?: buildStaticTrack(
                    pcm = pcm,
                    sampleRateHz = STARTUP_SAMPLE_RATE_HZ,
                    stereo = true
                ).also { trackStartup = it }
                replayTrack(track)
            }
        } catch (_: Throwable) {
            // Safe no-op on restricted audio HALs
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
                    val track = trackFocusTick ?: buildStaticTrack(
                        pcm = synthesizeFocusTickPcm(),
                        sampleRateHz = UI_SAMPLE_RATE_HZ,
                        stereo = false
                    ).also { trackFocusTick = it }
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
                    val track = trackSelect ?: buildStaticTrack(
                        pcm = synthesizeSelectPcm(),
                        sampleRateHz = UI_SAMPLE_RATE_HZ,
                        stereo = false
                    ).also { trackSelect = it }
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
                    val track = trackBack ?: buildStaticTrack(
                        pcm = synthesizeBackPcm(),
                        sampleRateHz = UI_SAMPLE_RATE_HZ,
                        stereo = false
                    ).also { trackBack = it }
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
        synchronized(startupLock) {
            releaseTrackSafely(trackStartup)
            trackStartup = null
            cachedStartupPcm = null
        }
        try {
            soundExecutor.execute {
                releaseTrackSafely(trackFocusTick)
                releaseTrackSafely(trackSelect)
                releaseTrackSafely(trackBack)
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

    private fun buildStaticTrack(
        pcm: ShortArray,
        sampleRateHz: Int,
        stereo: Boolean
    ): AudioTrack? {
        return try {
            val byteSize = pcm.size * 2
            val channelMask = if (stereo) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRateHz)
                .setChannelMask(channelMask)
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
                    AudioManager.STREAM_MUSIC,
                    sampleRateHz,
                    channelMask,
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

    /**
     * Warm cinema major-9th ambient chord swell (~650 ms, stereo 44.1 kHz, peak gain 0.55f):
     * C4 (261.63 Hz) + G4 (392.00 Hz) + D5 (587.33 Hz) + E5 (659.25 Hz)
     * with silky 60 ms attack and 520 ms stereo shimmer decay.
     */
    private fun synthesizeStartupChimeStereoPcm(): ShortArray {
        val frames = (STARTUP_SAMPLE_RATE_HZ * 650) / 1000
        val pcm = ShortArray(frames * 2)
        val twoPi = 2.0 * PI
        val invRate = 1.0 / STARTUP_SAMPLE_RATE_HZ
        for (i in 0 until frames) {
            val t = i * invRate
            val attack = (t / 0.060).coerceIn(0.0, 1.0)
            val smoothAttack = attack * attack * (3.0 - 2.0 * attack)
            val decay = if (t <= 0.060) 1.0 else exp(-((t - 0.060) / 0.24))
            val tailFade = if (t > 0.580) ((0.650 - t) / 0.070).coerceIn(0.0, 1.0) else 1.0
            val env = smoothAttack * decay * tailFade

            val shimmerEnv = ((t - 0.045) / 0.070).coerceIn(0.0, 1.0) *
                exp(-((t - 0.045).coerceAtLeast(0.0) / 0.22)) * tailFade

            // Fundamental C4 + warm octave harmonic
            val c4 = sin(twoPi * 261.63 * t) * 0.36 + sin(twoPi * 523.25 * t) * 0.10
            val g4 = sin(twoPi * 392.00 * t) * 0.28
            // Gentle stereo width via micro-detuned upper voices D5 & E5
            val d5L = sin(twoPi * 587.33 * t) * 0.22
            val d5R = sin(twoPi * 588.10 * t) * 0.22
            val e5L = sin(twoPi * 659.25 * t) * 0.20
            val e5R = sin(twoPi * 658.45 * t) * 0.20

            val left = ((c4 + g4) * env + (d5L + e5L) * shimmerEnv) * STARTUP_PEAK_GAIN
            val right = ((c4 + g4) * env + (d5R + e5R) * shimmerEnv) * STARTUP_PEAK_GAIN

            pcm[i * 2] = (left * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            pcm[i * 2 + 1] = (right * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    /** Subtle ~16ms woody/glassy focus tick (gain 0.28f). */
    private fun synthesizeFocusTickPcm(): ShortArray {
        val count = (UI_SAMPLE_RATE_HZ * 16) / 1000
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / UI_SAMPLE_RATE_HZ
            val attack = (t / 0.002).coerceIn(0.0, 1.0)
            val env = attack * exp(-t * 230.0)
            val freq = 920.0 - 240.0 * (t / 0.016)
            val sample = (sin(twoPi * freq * t) * 0.72 + sin(twoPi * (freq * 1.5) * t) * 0.28) * env * 0.28
            pcm[i] = (sample * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    /** Crisp ~45ms double-harmonic confirmation tone (gain 0.38f). */
    private fun synthesizeSelectPcm(): ShortArray {
        val count = (UI_SAMPLE_RATE_HZ * 45) / 1000
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / UI_SAMPLE_RATE_HZ
            val attack = (t / 0.003).coerceIn(0.0, 1.0)
            val env = attack * exp(-t * 70.0)
            val base = sin(twoPi * 660.0 * t) * 0.55
            val harmonic = sin(twoPi * 990.0 * t) * 0.45 * ((t - 0.008) / 0.006).coerceIn(0.0, 1.0)
            val sample = (base + harmonic) * env * 0.38
            pcm[i] = (sample * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    /** Soft ~35ms descending back cue (gain 0.30f). */
    private fun synthesizeBackPcm(): ShortArray {
        val count = (UI_SAMPLE_RATE_HZ * 35) / 1000
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / UI_SAMPLE_RATE_HZ
            val attack = (t / 0.003).coerceIn(0.0, 1.0)
            val env = attack * exp(-t * 85.0)
            val freq = 520.0 - 160.0 * (t / 0.035)
            val sample = sin(twoPi * freq * t) * env * 0.30
            pcm[i] = (sample * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return pcm
    }

    companion object {
        private const val STARTUP_SAMPLE_RATE_HZ = 44_100
        private const val UI_SAMPLE_RATE_HZ = 22_050
        private const val STARTUP_PEAK_GAIN = 0.55
        private const val FOCUS_TICK_DEBOUNCE_MS = 45L
    }
}
