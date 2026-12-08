package io.github.gmepar.curlyplay.player

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.media3.common.C

/**
 * Night Audio Compressor / Clear Dialogue controller.
 * - On Android 9+ (API 28+, including Android TV / Google TV / Fire TV / AOSP): attaches DynamicsProcessing with
 *   gentle Pre-EQ vocal presence, 3-band MBC compression to tame loud explosions/commercials,
 *   and a soft peak limiter.
 * - Wrapped defensively in try/catch (Throwable): if the device audio HAL rejects
 *   DynamicsProcessing or on API 24-27, degrades smoothly to gentle LoudnessEnhancer leveling.
 */
class NightAudioController {

    private var dynamicsProcessing: Any? = null
    private var fallbackEnhancer: LoudnessEnhancer? = null
    private var attachedSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var isEnabled: Boolean = false

    fun apply(audioSessionId: Int, enabled: Boolean) {
        isEnabled = enabled
        if (!enabled) {
            release()
            return
        }
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) {
            return
        }
        if (attachedSessionId == audioSessionId &&
            (dynamicsProcessing != null || fallbackEnhancer != null)
        ) {
            return
        }

        release()
        attachedSessionId = audioSessionId

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (attachDynamicsProcessingApi28(audioSessionId)) {
                return
            }
        }
        attachFallbackLeveler(audioSessionId)
    }

    fun release() {
        if (dynamicsProcessing == null && fallbackEnhancer == null && attachedSessionId == C.AUDIO_SESSION_ID_UNSET) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            releaseDynamicsProcessingApi28()
        }
        dynamicsProcessing = null
        try {
            fallbackEnhancer?.enabled = false
            fallbackEnhancer?.release()
        } catch (_: Throwable) {
            // Safe cleanup
        }
        fallbackEnhancer = null
        attachedSessionId = C.AUDIO_SESSION_ID_UNSET
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun attachDynamicsProcessingApi28(sessionId: Int): Boolean {
        return try {
            val preEq = DynamicsProcessing.Eq(true, true, 3).apply {
                setBand(0, DynamicsProcessing.EqBand(true, 120f, -2.5f))
                setBand(1, DynamicsProcessing.EqBand(true, 3000f, 3.0f))
                setBand(2, DynamicsProcessing.EqBand(true, 16000f, -1.0f))
            }

            val mbc = DynamicsProcessing.Mbc(true, true, 3).apply {
                // Low bass / explosions: stronger compression to keep late-night thumps gentle
                setBand(
                    0,
                    DynamicsProcessing.MbcBand(
                        true, 160f, 8f, 120f, 3.0f, -24f, 6f, -70f, 1.0f, 0f, -1.0f
                    )
                )
                // Vocal mid-range: clear, even dialogue lift
                setBand(
                    1,
                    DynamicsProcessing.MbcBand(
                        true, 3500f, 5f, 90f, 2.2f, -22f, 6f, -70f, 1.0f, 1.5f, 2.0f
                    )
                )
                // High frequencies: smooth peaks
                setBand(
                    2,
                    DynamicsProcessing.MbcBand(
                        true, 16000f, 4f, 80f, 2.6f, -24f, 6f, -70f, 1.0f, 0f, 0f
                    )
                )
            }

            val limiter = DynamicsProcessing.Limiter(
                true, true, 0, 2f, 60f, 6.0f, -3.5f, 1.5f
            )

            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true,
                3,
                true,
                3,
                false,
                0,
                true
            )
                .setPreEqAllChannelsTo(preEq)
                .setMbcAllChannelsTo(mbc)
                .setLimiterAllChannelsTo(limiter)
                .build()

            val dp = DynamicsProcessing(0, sessionId, config)
            dp.enabled = true
            dynamicsProcessing = dp
            true
        } catch (_: Throwable) {
            releaseDynamicsProcessingApi28()
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun releaseDynamicsProcessingApi28() {
        try {
            (dynamicsProcessing as? DynamicsProcessing)?.let { dp ->
                dp.enabled = false
                dp.release()
            }
        } catch (_: Throwable) {
            // Safe cleanup on stripped AOSP HALs
        }
    }

    private fun attachFallbackLeveler(sessionId: Int) {
        try {
            val enhancer = LoudnessEnhancer(sessionId)
            enhancer.setTargetGain(250) // Gentle +2.5 dB dialogue lift fallback
            enhancer.enabled = true
            fallbackEnhancer = enhancer
        } catch (_: Throwable) {
            fallbackEnhancer = null
        }
    }
}
