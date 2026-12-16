package io.github.gmepar.curlyplay.player

import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import io.github.gmepar.curlyplay.data.DeviceProfile
import io.github.gmepar.curlyplay.data.PreferencesManager
import java.util.Locale

@OptIn(UnstableApi::class)
class PlayerConfigHelper {

    private var appliedAudioOverrideChannelUrl: String? = null
    private val sharedAllocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
    var sessionStereoFallbackActive: Boolean = false
        private set

    fun resetChannelTrackState() {
        appliedAudioOverrideChannelUrl = null
        sessionStereoFallbackActive = false
    }

    fun enableSessionStereoFallback() {
        sessionStereoFallbackActive = true
    }

    /**
     * Standard movie/media AudioAttributes for consistent OEM audio focus and routing across
     * Android TV, Google TV, Fire TV, and AOSP boxes.
     */
    fun buildMediaAudioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
    }

    /**
     * OEM Android 7-9 and Low-RAM boxes often exhibit AudioTrack crackling or silence when
     * hardware PlaybackParams speed scaling is enabled; fall back to software Sonic on those tiers.
     */
    fun shouldEnableAudioTrackPlaybackParams(
        deviceProfile: DeviceProfile,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        return !deviceProfile.isLowRamTier && sdkInt >= Build.VERSION_CODES.Q
    }

    /**
     * Detects audio-sink / audio-codec playback errors (e.g. broken OEM EAC3/AC3 5.1 passthrough)
     * eligible for automatic single-shot stereo downmix fallback (`maxAudioChannelCount = 2`).
     */
    fun isAudioCodecOrSinkError(error: PlaybackException, currentTracks: Tracks?): Boolean {
        when (error.errorCode) {
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> return true
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> {
                val msg = buildString {
                    append(error.message.orEmpty())
                    append(' ')
                    append(error.cause?.message.orEmpty())
                }.lowercase(Locale.ROOT)
                val mentionsAudio = msg.contains("audio") ||
                    msg.contains("ac3") ||
                    msg.contains("eac3") ||
                    msg.contains("ec-3") ||
                    msg.contains("dts") ||
                    msg.contains("opus")
                if (mentionsAudio) return true

                if (currentTracks != null) {
                    for (group in currentTracks.groups) {
                        if (group.type != C.TRACK_TYPE_AUDIO) continue
                        for (i in 0 until group.length) {
                            if (group.isTrackSelected(i)) {
                                val fmt = group.getTrackFormat(i)
                                if (fmt.channelCount > 2) return true
                            }
                        }
                    }
                }
                return false
            }
            else -> return false
        }
    }

    /**
     * Resilient anti-stutter ExoPlayer LoadControl tuned for jittery public IPTV streams
     * on 1 GB RAM Android TV hardware:
     * - Generous 15s min / 22-30s max cushion survives 3-5s CDN hiccups without freezing.
     * - 5.0s rebuffer recovery prevents repeated micro-stuttering every 2s after a hiccup.
     * - Zero wasted back-buffer RAM (0 ms) on live TV + prioritizeTimeOverSizeThresholds(true).
     */
    fun buildLoadControl(
        bufferMode: Int,
        deviceProfile: DeviceProfile? = null
    ): DefaultLoadControl {
        val isLowRam = deviceProfile?.isLowRamTier == true
        return when (bufferMode) {
            PreferencesManager.BUFFER_ULTRA_FAST -> {
                val targetBytes = deviceProfile?.targetBufferBytesUltraFast ?: (18 * 1024 * 1024)
                DefaultLoadControl.Builder()
                    .setAllocator(sharedAllocator)
                    .setBufferDurationsMs(10_000, 20_000, 1_800, 4_000)
                    .setBackBuffer(0, false)
                    .setTargetBufferBytes(targetBytes)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            }
            PreferencesManager.BUFFER_STABLE -> {
                val maxMs = if (isLowRam) 26_000 else 45_000
                val targetBytes = deviceProfile?.targetBufferBytesStable ?: (30 * 1024 * 1024)
                DefaultLoadControl.Builder()
                    .setAllocator(sharedAllocator)
                    .setBufferDurationsMs(20_000, maxMs, 3_500, 6_000)
                    .setBackBuffer(0, false)
                    .setTargetBufferBytes(targetBytes)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            }
            else -> {
                val maxMs = if (isLowRam) 22_000 else 30_000
                val targetBytes = deviceProfile?.targetBufferBytesBalanced ?: (24 * 1024 * 1024)
                DefaultLoadControl.Builder()
                    .setAllocator(sharedAllocator)
                    .setBufferDurationsMs(15_000, maxMs, 2_500, 5_000)
                    .setBackBuffer(0, false)
                    .setTargetBufferBytes(targetBytes)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            }
        }
    }

    /**
     * Smooth exponential retry backoff (800ms -> 1600ms -> 2800ms -> 2800ms, max 4 retries)
     * for transient HLS CDN hiccups (HTTP 502/503/504, socket/read timeouts), while failing fast
     * on permanent 4xx errors so Zero-Touch Failover switches backup streams immediately.
     */
    fun buildLoadErrorHandlingPolicy(): LoadErrorHandlingPolicy {
        return object : DefaultLoadErrorHandlingPolicy(TRANSIENT_MAX_RETRIES) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val ex = loadErrorInfo.exception
                val statusCode = (ex as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                return computeTransientRetryDelayMs(loadErrorInfo.errorCount, statusCode)
            }
        }
    }

    /**
     * Gentle live HLS drift-smoothing with a 6s safety cushion (fitting safely inside
     * 4-segment / 20s regional Flussonic windows like GDS & Setanta so playback never
     * drifts off the back edge into BehindLiveWindowException).
     */
    fun buildLiveConfiguration(bufferMode: Int): MediaItem.LiveConfiguration {
        val targetOffsetMs = if (bufferMode == PreferencesManager.BUFFER_ULTRA_FAST) {
            5_000L
        } else {
            6_000L
        }
        return MediaItem.LiveConfiguration.Builder()
            .setTargetOffsetMs(targetOffsetMs)
            .setMinOffsetMs(3_000L)
            .setMaxOffsetMs(15_000L)
            .setMinPlaybackSpeed(0.97f)
            .setMaxPlaybackSpeed(1.03f)
            .build()
    }

    /**
     * Resilient MPEG-TS extractor factory allowing non-IDR keyframes and explicit access-unit
     * detection so extensionless Georgian/IPTV MPEG-TS streams (e.g. itdc.ge/.../mpegts) lock
     * video immediately instead of hanging black waiting for a clean IDR frame.
     */
    fun buildExtractorsFactory(): DefaultExtractorsFactory {
        return DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setTsExtractorTimestampSearchBytes(TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES)
    }

    fun buildHlsExtractorFactory(): DefaultHlsExtractorFactory {
        return DefaultHlsExtractorFactory(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
            true
        )
    }

    fun buildHttpDataSourceFactory(
        userAgent: String,
        referer: String?
    ): DefaultHttpDataSource.Factory {
        val effectiveUa = userAgent.takeIf { it.isNotBlank() } ?: IPTV_USER_AGENT
        val defaultHeaders = LinkedHashMap<String, String>(3)
        defaultHeaders["Accept"] = "*/*"
        defaultHeaders["Connection"] = "keep-alive"
        if (!referer.isNullOrBlank()) {
            defaultHeaders["Referer"] = referer
        }
        return DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(HTTP_CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(HTTP_READ_TIMEOUT_MS)
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)
            .setUserAgent(effectiveUa)
            .setDefaultRequestProperties(defaultHeaders)
    }

    fun preferredLanguagesForPreset(preset: Int): Array<String> = when (preset) {
        PreferencesManager.LANG_PRESET_KA_RU_EN -> arrayOf("ka", "kat", "geo", "ru", "rus", "en", "eng")
        PreferencesManager.LANG_PRESET_RU_KA_EN -> arrayOf("ru", "rus", "ka", "kat", "geo", "en", "eng")
        PreferencesManager.LANG_PRESET_EN_KA_RU -> arrayOf("en", "eng", "ka", "kat", "geo", "ru", "rus")
        else -> emptyArray()
    }

    fun applyTrackSelectionParameters(
        selector: DefaultTrackSelector?,
        maxHeight: Int,
        lowInternet: Boolean,
        preferredLangPreset: Int,
        clearAudioOverride: Boolean = false,
        sessionStallCap720p: Boolean = false,
        forceStereoFallback: Boolean = sessionStereoFallbackActive,
        isLowRamDevice: Boolean = false,
        autoQualityTier: AutoQualityController.Tier = AutoQualityController.Tier.NORMAL
    ) {
        if (selector == null) return
        val builder = selector.buildUponParameters()
            .setAllowVideoMixedMimeTypeAdaptiveness(true)
            .setAllowVideoNonSeamlessAdaptiveness(true)
            .setExceedRendererCapabilitiesIfNecessary(false)
        if (autoQualityTier != AutoQualityController.Tier.NORMAL) {
            // 100% Automatic Slow-Internet Adaptation (540p/1.8Mbps or 480p/1.0Mbps)
            // Always keeps exceedVideoConstraintsIfNecessary=true so single-bitrate streams NEVER go black
            val cappedHeight = if (maxHeight in 1 until autoQualityTier.maxHeight) {
                maxHeight
            } else {
                autoQualityTier.maxHeight
            }
            val cappedWidth = if (cappedHeight == autoQualityTier.maxHeight) {
                autoQualityTier.maxWidth
            } else {
                Int.MAX_VALUE
            }
            builder.setMaxVideoSize(cappedWidth, cappedHeight)
            builder.setMaxVideoBitrate(autoQualityTier.maxBitrateBps)
            builder.setMaxVideoFrameRate(autoQualityTier.maxFrameRate)
            builder.setExceedVideoConstraintsIfNecessary(true)
        } else if (lowInternet || sessionStallCap720p) {
            val effectiveHeight = if (maxHeight in 1..720) maxHeight else 720
            val effectiveWidth = if (effectiveHeight == 720) 1280 else Int.MAX_VALUE
            val effectiveBitrate = if (sessionStallCap720p) {
                AutoStallGuard.AUTO_STALL_MAX_BITRATE_BPS
            } else {
                LOW_INTERNET_MAX_BITRATE_BPS
            }
            builder.setMaxVideoSize(effectiveWidth, effectiveHeight)
            builder.setMaxVideoBitrate(effectiveBitrate)
            builder.setMaxVideoFrameRate(30)
            builder.setExceedVideoConstraintsIfNecessary(true)
        } else if (isLowRamDevice && maxHeight == PreferencesManager.QUALITY_AUTO) {
            // Smart 1 GB RAM Auto ABR guard: prefers silky 720p30 <= 3.8 Mbps on multi-variant HLS
            // while still allowing single-bitrate 1080p streams cleanly via exceedVideoConstraints.
            builder.setMaxVideoSize(1280, 720)
            builder.setMaxVideoBitrate(LOW_RAM_MAX_VIDEO_BITRATE_BPS)
            builder.setMaxVideoFrameRate(30)
            builder.setExceedVideoConstraintsIfNecessary(true)
        } else {
            builder.setMaxVideoBitrate(Int.MAX_VALUE)
            builder.setMaxVideoFrameRate(Int.MAX_VALUE)
            builder.setExceedVideoConstraintsIfNecessary(true)
            if (maxHeight > 0) {
                builder.setMaxVideoSize(Int.MAX_VALUE, maxHeight)
            } else {
                builder.clearVideoSizeConstraints()
            }
        }

        if (forceStereoFallback) {
            builder.setMaxAudioChannelCount(2)
            builder.setExceedAudioConstraintsIfNecessary(true)
        } else {
            builder.setMaxAudioChannelCount(Int.MAX_VALUE)
        }

        val langs = preferredLanguagesForPreset(preferredLangPreset)
        if (langs.isEmpty()) {
            builder.setPreferredAudioLanguages()
            builder.setPreferredTextLanguages()
        } else {
            builder.setPreferredAudioLanguages(*langs)
            builder.setPreferredTextLanguages(*langs)
        }

        if (clearAudioOverride) {
            builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        }
        selector.setParameters(builder.build())
    }

    fun buildAudioTrackKey(format: Format): String {
        val lang = format.language?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() && it != "und" }
            .orEmpty()
        val label = format.label?.trim()?.lowercase(Locale.ROOT)
            ?.replace("|", " ")
            .orEmpty()
        val ch = format.channelCount.coerceAtLeast(0)
        return "lang=$lang|label=$label|ch=$ch"
    }

    /**
     * Restores an explicit per-channel audio track override once tracks arrive on a tune.
     * Explicit per-channel overrides always take precedence over global preferred language presets.
     */
    fun applySavedAudioTrackIfAvailable(
        selector: DefaultTrackSelector?,
        tracks: Tracks,
        channelUrl: String?,
        savedTrackKey: String?
    ): Boolean {
        if (selector == null || channelUrl.isNullOrBlank() || savedTrackKey.isNullOrBlank()) {
            return false
        }
        if (appliedAudioOverrideChannelUrl == channelUrl) {
            return false
        }

        val savedParts = parseAudioTrackKey(savedTrackKey)
        var exactMatch: Pair<Tracks.Group, Int>? = null
        var langLabelMatch: Pair<Tracks.Group, Int>? = null
        var fallbackMatch: Pair<Tracks.Group, Int>? = null
        var audioTrackCount = 0

        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                audioTrackCount++
                val fmt = group.getTrackFormat(i)
                val key = buildAudioTrackKey(fmt)
                if (key == savedTrackKey) {
                    exactMatch = group to i
                    break
                }
                val candParts = parseAudioTrackKey(key)
                if (langLabelMatch == null &&
                    savedParts.lang.isNotEmpty() &&
                    savedParts.lang == candParts.lang &&
                    savedParts.label == candParts.label
                ) {
                    langLabelMatch = group to i
                }
                if (fallbackMatch == null) {
                    val matchesLang = savedParts.lang.isNotEmpty() && savedParts.lang == candParts.lang
                    val matchesLabel = savedParts.label.isNotEmpty() && savedParts.label == candParts.label
                    if (matchesLang || matchesLabel) {
                        fallbackMatch = group to i
                    }
                }
            }
            if (exactMatch != null) break
        }

        if (audioTrackCount == 0) return false
        val target = exactMatch ?: langLabelMatch ?: fallbackMatch ?: return false

        appliedAudioOverrideChannelUrl = channelUrl
        val (targetGroup, targetIdx) = target
        if (!targetGroup.isTrackSelected(targetIdx)) {
            val updated = selector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .addOverride(TrackSelectionOverride(targetGroup.mediaTrackGroup, targetIdx))
                .build()
            selector.setParameters(updated)
        }
        return true
    }

    fun selectAudioTrackOverride(
        selector: DefaultTrackSelector?,
        group: TrackGroup,
        trackIndex: Int,
        format: Format,
        channelUrl: String?,
        onPersistTrackKey: (String, String) -> Unit
    ) {
        if (selector == null) return
        appliedAudioOverrideChannelUrl = channelUrl
        val updated = selector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(group, trackIndex))
            .build()
        selector.setParameters(updated)

        if (!channelUrl.isNullOrBlank()) {
            onPersistTrackKey(channelUrl, buildAudioTrackKey(format))
        }
    }

    fun selectSubtitleTrackOverride(
        selector: DefaultTrackSelector?,
        group: TrackGroup?,
        trackIndex: Int
    ) {
        if (selector == null) return
        val builder = selector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (group == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.addOverride(TrackSelectionOverride(group, trackIndex))
        }
        selector.setParameters(builder.build())
    }

    fun applyAspectRatioMode(
        playerView: PlayerView,
        mode: Int,
        naturalAspectRatio: Float
    ) {
        val contentFrame = playerView.findViewById<AspectRatioFrameLayout>(
            androidx.media3.ui.R.id.exo_content_frame
        )
        when (mode) {
            PreferencesManager.ASPECT_FILL -> {
                contentFrame?.setAspectRatio(naturalAspectRatio)
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
            }
            PreferencesManager.ASPECT_ZOOM -> {
                contentFrame?.setAspectRatio(naturalAspectRatio)
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
            PreferencesManager.ASPECT_16_9 -> {
                contentFrame?.setAspectRatio(16f / 9f)
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            else -> {
                contentFrame?.setAspectRatio(naturalAspectRatio)
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        }
    }

    fun applySubtitleStyle(
        playerView: PlayerView,
        sizeMode: Int,
        colorMode: Int,
        bgMode: Int
    ) {
        val subView = playerView.subtitleView ?: return
        val sizeScale = when (sizeMode) {
            PreferencesManager.SUB_SIZE_SMALL -> 0.85f
            PreferencesManager.SUB_SIZE_LARGE -> 1.25f
            else -> 1.0f
        }
        val fgColor = when (colorMode) {
            PreferencesManager.SUB_COLOR_YELLOW -> 0xFFFFD54F.toInt()
            else -> Color.WHITE
        }
        val bgColor = when (bgMode) {
            PreferencesManager.SUB_BG_SOLID -> 0xE6000000.toInt()
            PreferencesManager.SUB_BG_NONE -> Color.TRANSPARENT
            else -> 0x99000000.toInt()
        }
        val edgeType = if (bgMode == PreferencesManager.SUB_BG_NONE) {
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        } else {
            CaptionStyleCompat.EDGE_TYPE_NONE
        }
        val style = CaptionStyleCompat(
            fgColor,
            bgColor,
            Color.TRANSPARENT,
            edgeType,
            0xE6000000.toInt(),
            Typeface.SANS_SERIF
        )
        subView.setStyle(style)
        subView.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * sizeScale)
        subView.setApplyEmbeddedStyles(false)
        subView.setApplyEmbeddedFontSizes(false)
    }

    fun extractSelectedAudioBadge(tracks: Tracks): String? {
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    if (group.isTrackSelected(i)) {
                        val chCount = group.getTrackFormat(i).channelCount
                        return when {
                            chCount >= 6 -> "5.1"
                            chCount == 2 -> "Stereo"
                            chCount == 1 -> "Mono"
                            chCount > 2 -> "${chCount}ch"
                            else -> null
                        }
                    }
                }
            }
        }
        return null
    }

    fun computeResolutionBadge(videoSize: VideoSize): String = when {
        videoSize.height >= 2160 -> "4K UHD"
        videoSize.height >= 1080 -> "1080p HD"
        videoSize.height >= 720 -> "720p HD"
        videoSize.height >= 480 -> "480p SD"
        else -> "SD"
    }

    private data class TrackKeyParts(val lang: String, val label: String, val ch: Int)

    private fun parseAudioTrackKey(raw: String): TrackKeyParts {
        var lang = ""
        var label = ""
        var ch = 0
        for (part in raw.split('|')) {
            when {
                part.startsWith("lang=") -> lang = part.removePrefix("lang=").trim().lowercase(Locale.ROOT)
                part.startsWith("label=") -> label = part.removePrefix("label=").trim().lowercase(Locale.ROOT)
                part.startsWith("ch=") -> ch = part.removePrefix("ch=").trim().toIntOrNull() ?: 0
            }
        }
        return TrackKeyParts(lang, label, ch)
    }

    companion object {
        const val IPTV_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 9; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        const val LOW_INTERNET_MAX_BITRATE_BPS = 3_000_000
        const val LOW_RAM_MAX_VIDEO_BITRATE_BPS = 3_800_000
        const val TRANSIENT_MAX_RETRIES = 4
        const val HTTP_CONNECT_TIMEOUT_MS = 8_000
        const val HTTP_READ_TIMEOUT_MS = 12_000

        /**
         * Resolves explicit Media3 MIME type hints for HLS and extensionless MPEG-TS streams
         * (e.g., Georgian itdc.ge/.../mpegts) so ExoPlayer locks containers instantaneously
         * instead of hanging on black screens waiting for container sniffing.
         */
        internal fun resolveExplicitMimeType(streamUrl: String): String? {
            val trimmed = streamUrl.trim()
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase(Locale.ROOT)
            val pathOnly = lower.substringBefore('?').substringBefore('#')

            if (pathOnly.endsWith(".m3u8") || lower.contains(".m3u8")) {
                return MimeTypes.APPLICATION_M3U8
            }
            if (pathOnly.endsWith(".mpd") || lower.contains(".mpd")) {
                return MimeTypes.APPLICATION_MPD
            }
            if (pathOnly.endsWith(".mp4") || pathOnly.endsWith(".mkv") || pathOnly.endsWith(".webm") ||
                pathOnly.endsWith(".mp3") || pathOnly.endsWith(".aac") || pathOnly.endsWith(".ogg") ||
                pathOnly.endsWith(".flac") || pathOnly.endsWith(".m4a")
            ) {
                return null
            }
            if (pathOnly.endsWith("/mpegts") ||
                pathOnly.contains("/mpegts/") ||
                pathOnly.endsWith(".ts") ||
                lower.contains(".ts?") ||
                pathOnly.endsWith("/ts") ||
                lower.contains("format=mpegts") ||
                lower.contains("type=mpegts")
            ) {
                return MimeTypes.VIDEO_MP2T
            }
            return null
        }

        internal fun computeTransientRetryDelayMs(errorCount: Int, httpStatusCode: Int?): Long {
            if (httpStatusCode != null && httpStatusCode in setOf(401, 403, 404, 410, 451)) {
                return C.TIME_UNSET
            }
            if (errorCount <= 0 || errorCount > TRANSIENT_MAX_RETRIES) {
                return C.TIME_UNSET
            }
            return when (errorCount) {
                1 -> 800L
                2 -> 1_600L
                else -> 2_800L
            }
        }
    }
}
