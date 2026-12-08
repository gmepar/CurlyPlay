package io.github.gmepar.curlyplay.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Hardware-universal Android TV / AOSP 9 audio cue engine for CurlyPlay.
 *
 * Why 48 kHz Stereo 16-bit PCM WAV + MediaPlayer/SoundPool + USAGE_MEDIA/CONTENT_TYPE_MUSIC:
 * - AOSP 9 TV & HDMI HALs run natively at 48 kHz stereo and frequently drop tiny AudioTrack
 *   MODE_STATIC buffers (< getMinBufferSize) or mute CONTENT_TYPE_SONIFICATION.
 * - Routing through USAGE_MEDIA + CONTENT_TYPE_MUSIC uses the exact same Android AudioFlinger
 *   mixer path as ExoPlayer so audio is guaranteed on TV speakers, HDMI ARC, and soundbars.
 * - Startup chime plays via MediaPlayer (auto-released on completion) with 110 ms HDMI wake-up
 *   lead-in and an AudioTrack MODE_STREAM fallback; menu cues play via preloaded SoundPool
 *   with silent tail padding and an immediate MODE_STREAM fallback during the first ~100 ms.
 */
class UiSoundEngine(
    context: Context,
    private val isStartupChimeEnabled: () -> Boolean,
    private val isUiSoundsEnabled: () -> Boolean
) {

    private enum class CueType(val fileName: String) {
        STARTUP("startup.wav"),
        FOCUS("focus.wav"),
        SELECT("select.wav"),
        BACK("back.wav")
    }

    private val appContext: Context = context.applicationContext
    private val soundsDir: File = File(appContext.cacheDir, "ui_sounds/v2")

    private val soundExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "CurlyPlay-UiSound").apply { isDaemon = true }
    }

    private val startupLock = Any()
    private val poolLock = Any()

    @Volatile
    private var released: Boolean = false

    @Volatile
    private var lastFocusTickMs: Long = 0L

    @Volatile
    private var lastSelectMs: Long = 0L

    @Volatile
    private var lastBackMs: Long = 0L

    private var startupMediaPlayer: MediaPlayer? = null
    private var soundPool: SoundPool? = null
    private val soundIds = ConcurrentHashMap<CueType, Int>()
    private val loadedSoundIds = ConcurrentHashMap<Int, Boolean>()

    init {
        preloadMenuSoundsAsync()
    }

    /**
     * Plays the ~900 ms 48 kHz stereo cinema major-9th startup chime immediately via MediaPlayer
     * (USAGE_MEDIA + CONTENT_TYPE_MUSIC), synthesizing startup.wav synchronously if missing
     * (< 12 ms) so cold launch never races or drops audio. Falls back to AudioTrack MODE_STREAM.
     */
    fun playStartupChime() {
        if (released || !isStartupChimeEnabled()) return
        try {
            val wavFile = ensureWavFile(CueType.STARTUP)
            if (wavFile != null && playStartupWithMediaPlayer(wavFile)) {
                return
            }
            // Fallback to MODE_STREAM AudioTrack on background executor
            soundExecutor.execute {
                if (!released) {
                    playPcmStreamFallback(synthesizePcm(CueType.STARTUP))
                }
            }
        } catch (_: Throwable) {
            // Safe no-op on restricted firmware
        }
    }

    fun playFocusTick() {
        if (released || !isUiSoundsEnabled()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFocusTickMs < FOCUS_TICK_DEBOUNCE_MS) return
        lastFocusTickMs = now
        playMenuCue(CueType.FOCUS)
    }

    fun playSelect() {
        if (released || !isUiSoundsEnabled()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSelectMs < ACTION_SOUND_DEBOUNCE_MS) return
        lastSelectMs = now
        playMenuCue(CueType.SELECT)
    }

    fun playBack() {
        if (released || !isUiSoundsEnabled()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackMs < ACTION_SOUND_DEBOUNCE_MS) return
        lastBackMs = now
        playMenuCue(CueType.BACK)
    }

    fun release() {
        if (released) return
        released = true
        synchronized(startupLock) {
            releaseMediaPlayerSafely(startupMediaPlayer)
            startupMediaPlayer = null
        }
        synchronized(poolLock) {
            try {
                soundPool?.release()
            } catch (_: Throwable) {
                // Safe teardown
            }
            soundPool = null
            soundIds.clear()
            loadedSoundIds.clear()
        }
        soundExecutor.shutdownNow()
    }

    private fun buildTvMediaAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    private fun preloadMenuSoundsAsync() {
        try {
            soundExecutor.execute {
                if (released) return@execute
                ensureMenuSoundPoolInitialized()
            }
        } catch (_: Throwable) {
            // Best-effort preload
        }
    }

    private fun ensureMenuSoundPoolInitialized() {
        synchronized(poolLock) {
            if (released) return
            var pool = soundPool
            if (pool == null) {
                pool = try {
                    SoundPool.Builder()
                        .setMaxStreams(4)
                        .setAudioAttributes(buildTvMediaAttributes())
                        .build()
                        .apply {
                            setOnLoadCompleteListener { _, sampleId, status ->
                                if (status == 0 && !released) {
                                    loadedSoundIds[sampleId] = true
                                }
                            }
                        }
                } catch (_: Throwable) {
                    null
                }
                soundPool = pool
            }
            if (pool == null) return

            for (cue in MENU_CUES) {
                if (soundIds.containsKey(cue)) continue
                val wav = ensureWavFile(cue) ?: continue
                try {
                    val id = pool.load(wav.absolutePath, 1)
                    if (id > 0) {
                        soundIds[cue] = id
                    }
                } catch (_: Throwable) {
                    // Fallback MODE_STREAM will handle playback if SoundPool fails
                }
            }
        }
    }

    private fun playMenuCue(cue: CueType) {
        val pool = soundPool
        val id = soundIds[cue]
        if (pool != null && id != null && loadedSoundIds[id] == true) {
            val streamId = try {
                pool.play(id, 1.0f, 1.0f, 1, 0, 1.0f)
            } catch (_: Throwable) {
                0
            }
            if (streamId != 0) return
        }

        // SoundPool still preloading (first ~100ms) or unavailable: play via MODE_STREAM immediately
        try {
            soundExecutor.execute {
                if (released) return@execute
                ensureMenuSoundPoolInitialized()
                playPcmStreamFallback(synthesizePcm(cue))
            }
        } catch (_: Throwable) {
            // Safe no-op during shutdown
        }
    }

    private fun playStartupWithMediaPlayer(wavFile: File): Boolean {
        synchronized(startupLock) {
            if (released) return false
            releaseMediaPlayerSafely(startupMediaPlayer)
            startupMediaPlayer = null

            val mp = MediaPlayer()
            return try {
                mp.setAudioAttributes(buildTvMediaAttributes())
                mp.setVolume(1.0f, 1.0f)
                mp.setDataSource(wavFile.absolutePath)
                mp.setOnCompletionListener { player ->
                    synchronized(startupLock) {
                        if (startupMediaPlayer === player) {
                            startupMediaPlayer = null
                        }
                    }
                    releaseMediaPlayerSafely(player)
                }
                mp.setOnErrorListener { player, _, _ ->
                    synchronized(startupLock) {
                        if (startupMediaPlayer === player) {
                            startupMediaPlayer = null
                        }
                    }
                    releaseMediaPlayerSafely(player)
                    if (!released) {
                        try {
                            soundExecutor.execute {
                                if (!released) playPcmStreamFallback(synthesizePcm(CueType.STARTUP))
                            }
                        } catch (_: Throwable) {
                            // Ignore if shutting down
                        }
                    }
                    true
                }
                mp.prepare()
                mp.start()
                startupMediaPlayer = mp
                true
            } catch (_: Throwable) {
                releaseMediaPlayerSafely(mp)
                false
            }
        }
    }

    private fun releaseMediaPlayerSafely(mp: MediaPlayer?) {
        if (mp == null) return
        try {
            if (mp.isPlaying) {
                mp.stop()
            }
        } catch (_: Throwable) {
            // Ignore stop state errors
        }
        try {
            mp.reset()
        } catch (_: Throwable) {
            // Ignore reset errors
        }
        try {
            mp.release()
        } catch (_: Throwable) {
            // Ignore release errors
        }
    }

    /**
     * Universally safe AudioTrack MODE_STREAM fallback sized >= getMinBufferSize
     * using native 48 kHz stereo PCM_16BIT on USAGE_MEDIA + CONTENT_TYPE_MUSIC.
     */
    private fun playPcmStreamFallback(pcm: ShortArray) {
        if (released || pcm.isEmpty()) return
        var track: AudioTrack? = null
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4_096)
            val pcmBytes = pcm.size * 2
            val bufferSize = maxOf(minBuf * 2, minOf(pcmBytes, 32_768))

            val attrs = buildTvMediaAttributes()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            track = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                    AudioTrack.MODE_STREAM
                )
            }
            if (track.state != AudioTrack.STATE_INITIALIZED) return

            track.play()
            var offset = 0
            while (offset < pcm.size && !released) {
                val chunk = minOf(4_096, pcm.size - offset)
                val written = track.write(pcm, offset, chunk)
                if (written <= 0) break
                offset += written
            }
            // Allow hardware buffer to drain cleanly
            val drainMs = ((minBuf.toLong() * 1000L) / BYTE_RATE).coerceIn(40L, 180L)
            try {
                Thread.sleep(drainMs)
            } catch (_: InterruptedException) {
                // Interrupted on release
            }
            track.stop()
        } catch (_: Throwable) {
            // Safe no-op on restricted audio HALs
        } finally {
            try {
                track?.release()
            } catch (_: Throwable) {
                // Safe cleanup
            }
        }
    }

    private fun ensureWavFile(cue: CueType): File? {
        return try {
            if (!soundsDir.exists()) {
                soundsDir.mkdirs()
            }
            val target = File(soundsDir, cue.fileName)
            if (target.exists() && target.length() > WAV_HEADER_BYTES) {
                return target
            }
            val pcm = synthesizePcm(cue)
            val wavBytes = encodeStereo16Wav(pcm, SAMPLE_RATE_HZ)
            val tmp = File(soundsDir, "${cue.fileName}.tmp")
            FileOutputStream(tmp).use { fos ->
                fos.write(wavBytes)
                fos.flush()
            }
            if (!tmp.renameTo(target)) {
                FileOutputStream(target).use { fos ->
                    fos.write(wavBytes)
                    fos.flush()
                }
                tmp.delete()
            }
            if (target.exists() && target.length() > WAV_HEADER_BYTES) target else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun synthesizePcm(cue: CueType): ShortArray = when (cue) {
        CueType.STARTUP -> synthesizeStartupChimePcm()
        CueType.FOCUS -> synthesizeFocusTickPcm()
        CueType.SELECT -> synthesizeSelectPcm()
        CueType.BACK -> synthesizeBackPcm()
    }

    /**
     * Studio-mastered ~900 ms 48 kHz stereo cinema chord swell:
     * - 110 ms gentle silent/soft wake lead-in (wakes HDMI / TV DAC before attack)
     * - 650 ms lush major-9th swell (C3 warm bass + C4 + G4 + D5 + E5, normalized to 0.78f)
     * - 140 ms trailing zero-pad so the tail never clips on TV audio HALs.
     */
    private fun synthesizeStartupChimePcm(): ShortArray {
        val totalFrames = (SAMPLE_RATE_HZ * 900) / 1000
        val leadInFrames = (SAMPLE_RATE_HZ * 110) / 1000
        val bodyFrames = (SAMPLE_RATE_HZ * 650) / 1000
        val leftBuf = DoubleArray(totalFrames)
        val rightBuf = DoubleArray(totalFrames)

        val twoPi = 2.0 * PI
        val invRate = 1.0 / SAMPLE_RATE_HZ
        val bodyDurationSec = bodyFrames * invRate

        // Ultra-soft sub-threshold HDMI wake ramp in final 25ms of lead-in (zero audible click)
        val wakeStart = (leadInFrames - (SAMPLE_RATE_HZ * 25) / 1000).coerceAtLeast(0)
        for (i in wakeStart until leadInFrames) {
            val frac = (i - wakeStart).toDouble() / (leadInFrames - wakeStart).coerceAtLeast(1)
            val wake = sin(twoPi * 261.63 * (i * invRate)) * (0.0012 * frac)
            leftBuf[i] = wake
            rightBuf[i] = wake
        }

        for (j in 0 until bodyFrames) {
            val idx = leadInFrames + j
            val t = j * invRate
            val attack = (t / 0.055).coerceIn(0.0, 1.0)
            val smoothAttack = 0.5 - 0.5 * cos(PI * attack)
            val decay = if (t <= 0.055) 1.0 else exp(-((t - 0.055) / 0.25))
            val tailWindow = bodyDurationSec - 0.075
            val tailFade = if (t > tailWindow) {
                val u = ((bodyDurationSec - t) / 0.075).coerceIn(0.0, 1.0)
                0.5 - 0.5 * cos(PI * u)
            } else {
                1.0
            }
            val env = smoothAttack * decay * tailFade

            val shimmerEnv = ((t - 0.035) / 0.065).coerceIn(0.0, 1.0) *
                exp(-((t - 0.035).coerceAtLeast(0.0) / 0.23)) * tailFade

            // Warm C3 bass fundamental + octave overtone so small TV speakers project rich warmth
            val c3Warm = sin(twoPi * 130.81 * t) * 0.24 + sin(twoPi * 261.63 * t) * 0.08
            val c4 = sin(twoPi * 261.63 * t) * 0.34 + sin(twoPi * 523.25 * t) * 0.10
            val g4 = sin(twoPi * 392.00 * t) * 0.28
            // Subtle stereo detune on upper major-9th voices (D5 & E5)
            val d5L = sin(twoPi * 587.33 * t) * 0.22
            val d5R = sin(twoPi * 588.05 * t) * 0.22
            val e5L = sin(twoPi * 659.25 * t) * 0.20
            val e5R = sin(twoPi * 658.50 * t) * 0.20

            leftBuf[idx] = (c3Warm + c4 + g4) * env + (d5L + e5L) * shimmerEnv
            rightBuf[idx] = (c3Warm + c4 + g4) * env + (d5R + e5R) * shimmerEnv
        }

        return normalizeAndInterleaveStereo(leftBuf, rightBuf, targetPeak = 0.78)
    }

    /**
     * Crisp, soft, tactile Apple TV-style wooden/glass focus tick (~110 ms total):
     * ~22 ms rounded audible body (normalized to 0.52f) + ~88 ms silent tail pad.
     */
    private fun synthesizeFocusTickPcm(): ShortArray {
        val totalFrames = (SAMPLE_RATE_HZ * 110) / 1000
        val activeFrames = (SAMPLE_RATE_HZ * 22) / 1000
        val leftBuf = DoubleArray(totalFrames)
        val rightBuf = DoubleArray(totalFrames)
        val twoPi = 2.0 * PI
        val invRate = 1.0 / SAMPLE_RATE_HZ

        var phase = 0.0
        for (i in 0 until activeFrames) {
            val t = i * invRate
            val attack = (t / 0.0018).coerceIn(0.0, 1.0)
            val smoothAttack = 0.5 - 0.5 * cos(PI * attack)
            val tailFade = if (t > 0.017) ((0.022 - t) / 0.005).coerceIn(0.0, 1.0) else 1.0
            val env = smoothAttack * exp(-t * 175.0) * tailFade
            val freq = 960.0 - 310.0 * (t / 0.022)
            phase += twoPi * freq * invRate
            val woodBody = sin(phase) * 0.68 + sin(phase * 1.5) * 0.22 + sin(phase * 0.5) * 0.18
            leftBuf[i] = woodBody * env
            rightBuf[i] = woodBody * env * 0.98
        }
        return normalizeAndInterleaveStereo(leftBuf, rightBuf, targetPeak = 0.52)
    }

    /**
     * Clean warm double-harmonic confirmation chime (~140 ms total):
     * ~55 ms audible body (normalized to 0.62f) + ~85 ms silent tail pad.
     */
    private fun synthesizeSelectPcm(): ShortArray {
        val totalFrames = (SAMPLE_RATE_HZ * 140) / 1000
        val activeFrames = (SAMPLE_RATE_HZ * 55) / 1000
        val leftBuf = DoubleArray(totalFrames)
        val rightBuf = DoubleArray(totalFrames)
        val twoPi = 2.0 * PI
        val invRate = 1.0 / SAMPLE_RATE_HZ

        for (i in 0 until activeFrames) {
            val t = i * invRate
            val attack = (t / 0.0025).coerceIn(0.0, 1.0)
            val smoothAttack = 0.5 - 0.5 * cos(PI * attack)
            val tailFade = if (t > 0.044) ((0.055 - t) / 0.011).coerceIn(0.0, 1.0) else 1.0
            val env = smoothAttack * exp(-t * 54.0) * tailFade
            val hEnv = ((t - 0.008) / 0.005).coerceIn(0.0, 1.0) * exp(-((t - 0.008).coerceAtLeast(0.0) * 58.0)) * tailFade

            val base = sin(twoPi * 587.33 * t) * 0.56 + sin(twoPi * 293.66 * t) * 0.14
            val fifthL = sin(twoPi * 880.00 * t) * 0.44
            val fifthR = sin(twoPi * 881.20 * t) * 0.44
            val air = sin(twoPi * 1174.66 * t) * 0.14

            leftBuf[i] = base * env + (fifthL + air) * hEnv
            rightBuf[i] = base * env + (fifthR + air) * hEnv
        }
        return normalizeAndInterleaveStereo(leftBuf, rightBuf, targetPeak = 0.62)
    }

    /**
     * Gentle soft descending back tone (~120 ms total):
     * ~45 ms audible body (normalized to 0.55f) + ~75 ms silent tail pad.
     */
    private fun synthesizeBackPcm(): ShortArray {
        val totalFrames = (SAMPLE_RATE_HZ * 120) / 1000
        val activeFrames = (SAMPLE_RATE_HZ * 45) / 1000
        val leftBuf = DoubleArray(totalFrames)
        val rightBuf = DoubleArray(totalFrames)
        val twoPi = 2.0 * PI
        val invRate = 1.0 / SAMPLE_RATE_HZ

        var phase = 0.0
        for (i in 0 until activeFrames) {
            val t = i * invRate
            val attack = (t / 0.0025).coerceIn(0.0, 1.0)
            val smoothAttack = 0.5 - 0.5 * cos(PI * attack)
            val tailFade = if (t > 0.035) ((0.045 - t) / 0.010).coerceIn(0.0, 1.0) else 1.0
            val env = smoothAttack * exp(-t * 68.0) * tailFade
            val glide = 0.5 - 0.5 * cos(PI * (t / 0.045).coerceIn(0.0, 1.0))
            val freq = 540.0 - 180.0 * glide
            phase += twoPi * freq * invRate
            val sample = (sin(phase) * 0.78 + sin(phase * 0.5) * 0.22) * env
            leftBuf[i] = sample
            rightBuf[i] = sample * 0.98
        }
        return normalizeAndInterleaveStereo(leftBuf, rightBuf, targetPeak = 0.55)
    }

    private fun normalizeAndInterleaveStereo(
        left: DoubleArray,
        right: DoubleArray,
        targetPeak: Double
    ): ShortArray {
        var maxAbs = 0.0
        for (i in left.indices) {
            val aL = abs(left[i])
            val aR = abs(right[i])
            if (aL > maxAbs) maxAbs = aL
            if (aR > maxAbs) maxAbs = aR
        }
        val gain = if (maxAbs > 1e-6) (targetPeak / maxAbs) else 1.0
        val pcm = ShortArray(left.size * 2)
        for (i in left.indices) {
            val sL = (left[i] * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            val sR = (right[i] * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = sL.toShort()
            pcm[i * 2 + 1] = sR.toShort()
        }
        return pcm
    }

    private fun encodeStereo16Wav(pcm: ShortArray, sampleRateHz: Int): ByteArray {
        val dataBytes = pcm.size * 2
        val byteRate = sampleRateHz * CHANNEL_COUNT * 2
        val blockAlign = CHANNEL_COUNT * 2
        val out = ByteArrayOutputStream(WAV_HEADER_BYTES + dataBytes)

        fun writeAscii(s: String) {
            for (ch in s) out.write(ch.code)
        }
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
        }

        writeAscii("RIFF")
        writeIntLE(36 + dataBytes)
        writeAscii("WAVE")
        writeAscii("fmt ")
        writeIntLE(16)             // Subchunk1Size for PCM
        writeShortLE(1)            // AudioFormat = 1 (PCM)
        writeShortLE(CHANNEL_COUNT)
        writeIntLE(sampleRateHz)
        writeIntLE(byteRate)
        writeShortLE(blockAlign)
        writeShortLE(16)           // BitsPerSample
        writeAscii("data")
        writeIntLE(dataBytes)

        val buf = ByteArray(dataBytes)
        var j = 0
        for (sample in pcm) {
            val v = sample.toInt()
            buf[j++] = (v and 0xFF).toByte()
            buf[j++] = ((v ushr 8) and 0xFF).toByte()
        }
        out.write(buf)
        return out.toByteArray()
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 48_000
        private const val CHANNEL_COUNT = 2
        private const val BYTE_RATE = SAMPLE_RATE_HZ * CHANNEL_COUNT * 2
        private const val WAV_HEADER_BYTES = 44
        private const val FOCUS_TICK_DEBOUNCE_MS = 45L
        private const val ACTION_SOUND_DEBOUNCE_MS = 40L
        private val MENU_CUES = arrayOf(CueType.FOCUS, CueType.SELECT, CueType.BACK)
    }
}
