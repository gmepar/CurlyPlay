package io.github.gmepar.curlyplay.player

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.PlayerView
import io.github.gmepar.curlyplay.data.DeviceProfile
import io.github.gmepar.curlyplay.data.PreferencesManager
import io.github.gmepar.curlyplay.model.Channel
import java.io.File

/**
 * Owns Media3 ExoPlayer lifecycle, [MediaSource] construction via [PlayerConfigHelper],
 * [BandwidthMeter] + [AutoQualityController] adaptation, [FailoverManager] rollover hooks,
 * and silent live self-healing reconnects without holding any [android.app.Activity] reference.
 */
@OptIn(UnstableApi::class)
class PlaybackController(
    private val appContext: Context,
    private val mainHandler: Handler,
    private val deviceProfile: DeviceProfile,
    private val preferencesManager: PreferencesManager,
    private val playerConfigHelper: PlayerConfigHelper,
    private val avSyncAudioProcessor: AvSyncAudioProcessor,
    private val failoverManager: FailoverManager,
    private val host: Host
) {

    interface Host {
        fun isPlaybackActiveSession(): Boolean
        fun isNetworkOffline(): Boolean
        fun isCastMode(): Boolean
        fun isArchiveMode(): Boolean
        fun isCurrentPlaybackVod(): Boolean
        fun hasRenderedFrameForCurrentTune(): Boolean
        fun getCurrentChannel(): Channel?
        fun getActiveStreamUrl(): String
        fun applyTrackParameters(clearAudioOverride: Boolean)
        fun onPlayerInitialized(player: ExoPlayer)
        fun onBeforePlayerRelease()
        fun onSilentReconnectStarting()
        fun onRetryCountersResetForSustainedPlayback()
        fun onPrepareFallbackUrl(channel: Channel, url: String)
        fun onArchiveStallFallbackToLive(channel: Channel)
        fun onTerminalStallFailure(channel: Channel)
    }

    var exoPlayer: ExoPlayer? = null
        private set

    var trackSelector: DefaultTrackSelector? = null
        private set

    var bandwidthMeter: DefaultBandwidthMeter? = null
        private set

    val autoQualityController: AutoQualityController = AutoQualityController()

    private var silentReconnectAttempts: Int = 0

    private val stallWatchdogRunnable = Runnable {
        if (!host.isPlaybackActiveSession() || host.isNetworkOffline()) return@Runnable
        val player = exoPlayer ?: return@Runnable
        val channel = host.getCurrentChannel() ?: return@Runnable
        if (!player.playWhenReady) return@Runnable
        val isStuckBuffering = player.playbackState == Player.STATE_BUFFERING
        val isBlackScreenReady = player.playbackState == Player.STATE_READY &&
            !host.hasRenderedFrameForCurrentTune() &&
            channel.category != "რადიო"
        if (!isStuckBuffering && !isBlackScreenReady) return@Runnable

        if (host.isArchiveMode()) {
            host.onArchiveStallFallbackToLive(channel)
            return@Runnable
        }

        // First try silent live reconnect or backupUrl failover
        if (!host.isCastMode() && trySilentLiveSelfHeal()) {
            return@Runnable
        }

        // No working URL produced a frame -> stop endless spinner and notify host
        player.stop()
        if (!host.isCastMode()) {
            failoverManager.markActiveChannelFailed()
        }
        host.onTerminalStallFailure(channel)
    }

    private val silentReconnectRunnable = Runnable {
        if (!host.isPlaybackActiveSession() || host.isNetworkOffline()) return@Runnable
        val player = exoPlayer ?: return@Runnable
        val channel = host.getCurrentChannel() ?: return@Runnable
        try {
            if (player.currentMediaItem != null) {
                player.seekToDefaultPosition()
                player.prepare()
                player.playWhenReady = true
                player.play()
                scheduleStallWatchdog()
            } else {
                val targetUrl = host.getActiveStreamUrl().ifEmpty { failoverManager.currentStreamUrl ?: channel.url }
                host.onPrepareFallbackUrl(channel, targetUrl)
            }
        } catch (_: Throwable) {
            val targetUrl = host.getActiveStreamUrl().ifEmpty { failoverManager.currentStreamUrl ?: channel.url }
            host.onPrepareFallbackUrl(channel, targetUrl)
        }
    }

    private val midPlaybackStallRunnable = Runnable {
        if (!host.isPlaybackActiveSession() || host.isNetworkOffline()) return@Runnable
        val player = exoPlayer ?: return@Runnable
        if (!host.hasRenderedFrameForCurrentTune() ||
            player.playbackState != Player.STATE_BUFFERING ||
            !player.playWhenReady
        ) {
            return@Runnable
        }
        if (!host.isCastMode() && !host.isArchiveMode() && !host.isCurrentPlaybackVod()) {
            trySilentLiveSelfHeal()
        }
    }

    private val sustainedPlaybackResetRunnable = Runnable {
        if (!host.isPlaybackActiveSession()) return@Runnable
        val player = exoPlayer ?: return@Runnable
        if (player.isPlaying && player.playbackState == Player.STATE_READY) {
            silentReconnectAttempts = 0
            failoverManager.resetFailoverHistoryForSustainedPlayback()
            host.onRetryCountersResetForSustainedPlayback()
        }
    }

    private val autoQualityRecoveryRunnable = object : Runnable {
        override fun run() {
            if (!host.isPlaybackActiveSession()) return
            val player = exoPlayer ?: return
            if (player.isPlaying && player.playbackState == Player.STATE_READY &&
                autoQualityController.currentTier != AutoQualityController.Tier.NORMAL
            ) {
                if (autoQualityController.evaluateRecovery(SystemClock.elapsedRealtime())) {
                    host.applyTrackParameters(clearAudioOverride = false)
                } else {
                    mainHandler.postDelayed(this, AUTO_QUALITY_RECOVERY_POLL_MS)
                }
            }
        }
    }

    private val bandwidthListener = BandwidthMeter.EventListener { _, _, bitrateEstimate ->
        if (!host.isPlaybackActiveSession() || host.isCastMode() || host.isArchiveMode()) return@EventListener
        if (bitrateEstimate <= 0L) return@EventListener
        if (autoQualityController.onBandwidthEstimate(bitrateEstimate, SystemClock.elapsedRealtime())) {
            host.applyTrackParameters(clearAudioOverride = false)
            if (autoQualityController.currentTier != AutoQualityController.Tier.NORMAL) {
                mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
                mainHandler.postDelayed(autoQualityRecoveryRunnable, AUTO_QUALITY_RECOVERY_POLL_MS)
            }
        }
    }

    fun initializePlayer(playerView: PlayerView, playerListener: Player.Listener) {
        releasePlayer(playerView, playerListener)

        val adaptiveFactory = AdaptiveTrackSelection.Factory(15_000, 5_000, 15_000, 0.70f)
        val selector = DefaultTrackSelector(appContext, adaptiveFactory)
        trackSelector = selector
        val bm = DefaultBandwidthMeter.Builder(appContext).build()
        bm.addEventListener(mainHandler, bandwidthListener)
        bandwidthMeter = bm
        playerConfigHelper.resetChannelTrackState()
        host.applyTrackParameters(clearAudioOverride = false)

        val loadControl = playerConfigHelper.buildLoadControl(
            bufferMode = preferencesManager.getBufferMode(),
            deviceProfile = deviceProfile
        )
        val renderersFactory = object : DefaultRenderersFactory(appContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val allowTrackParams = enableAudioTrackPlaybackParams &&
                    playerConfigHelper.shouldEnableAudioTrackPlaybackParams(deviceProfile, Build.VERSION.SDK_INT)
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(allowTrackParams)
                    .setAudioProcessors(arrayOf(avSyncAudioProcessor))
                    .build()
            }
        }.setEnableDecoderFallback(true)

        val player = ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bm)
            .setAudioAttributes(playerConfigHelper.buildMediaAudioAttributes(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)

        player.addListener(playerListener)
        playerView.player = player
        exoPlayer = player
        host.onPlayerInitialized(player)
    }

    fun releasePlayer(playerView: PlayerView, playerListener: Player.Listener) {
        host.onBeforePlayerRelease()
        exoPlayer?.removeListener(playerListener)
        playerView.player = null
        exoPlayer?.release()
        exoPlayer = null
        bandwidthMeter?.removeEventListener(bandwidthListener)
        bandwidthMeter = null
        trackSelector = null
    }

    fun buildMediaSource(
        streamUrl: String,
        userAgent: String?,
        referer: String?,
        isLiveTv: Boolean,
        bufferMode: Int,
        customSubFile: File?,
        customSubLabel: String?
    ): MediaSource {
        val ua = userAgent?.takeIf { it.isNotBlank() } ?: PlayerConfigHelper.IPTV_USER_AGENT
        val httpDataSourceFactory = playerConfigHelper.buildHttpDataSourceFactory(ua, referer)
        val loadErrorPolicy = playerConfigHelper.buildLoadErrorHandlingPolicy()

        val uri = Uri.parse(streamUrl)
        val explicitMime = PlayerConfigHelper.resolveExplicitMimeType(streamUrl)
        val isHls = explicitMime == MimeTypes.APPLICATION_M3U8

        val mediaItemBuilder = MediaItem.Builder().setUri(uri)
        if (explicitMime != null) {
            mediaItemBuilder.setMimeType(explicitMime)
        }
        if (isLiveTv) {
            mediaItemBuilder.setLiveConfiguration(playerConfigHelper.buildLiveConfiguration(bufferMode))
        }
        val validSubFile = customSubFile?.takeIf { it.exists() && it.isFile }
        if (validSubFile != null) {
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(validSubFile))
                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                .setLanguage("ka")
                .setLabel(customSubLabel ?: validSubFile.name)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            mediaItemBuilder.setSubtitleConfigurations(listOf(subConfig))
        }
        val mediaItem = mediaItemBuilder.build()

        return if (validSubFile != null) {
            val mixedDataSourceFactory = DefaultDataSource.Factory(appContext, httpDataSourceFactory)
            DefaultMediaSourceFactory(mixedDataSourceFactory, playerConfigHelper.buildExtractorsFactory())
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(mediaItem)
        } else if (isHls) {
            HlsMediaSource.Factory(httpDataSourceFactory)
                .setExtractorFactory(playerConfigHelper.buildHlsExtractorFactory())
                .setAllowChunklessPreparation(false)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(mediaItem)
        } else {
            DefaultMediaSourceFactory(httpDataSourceFactory, playerConfigHelper.buildExtractorsFactory())
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(mediaItem)
        }
    }

    fun startMediaSource(mediaSource: MediaSource) {
        val player = exoPlayer ?: return
        player.stop()
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
        scheduleStallWatchdog()
    }

    fun isRecoverableLiveError(error: PlaybackException, hasRenderedFrameForCurrentTune: Boolean): Boolean {
        when (error.errorCode) {
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> return true
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
                // Recover from transient 5xx or expired live-window 404 after playback had started
                return hasRenderedFrameForCurrentTune
            }
        }
        var cause: Throwable? = error.cause
        var depth = 0
        while (cause != null && depth < 5) {
            val clsName = cause.javaClass.simpleName
            if (clsName.contains("BehindLiveWindow", ignoreCase = true)) return true
            cause = cause.cause
            depth++
        }
        return false
    }

    /**
     * Silently recovers live TV streams from BehindLiveWindow, transient TCP/IO drops,
     * unexpected STATE_ENDED, or >= 6s mid-playback stalls without showing any error popup
     * or black fade veil. Performs up to 2 silent in-place reconnects (600ms backoff), then
     * silently rolls over to the next backupUrl in [FailoverManager].
     */
    fun trySilentLiveSelfHeal(): Boolean {
        if (!host.isPlaybackActiveSession() || host.isNetworkOffline()) return false
        if (host.isCastMode() || host.isArchiveMode() || host.isCurrentPlaybackVod()) return false
        if (host.getCurrentChannel() == null || exoPlayer == null) return false

        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)

        if (silentReconnectAttempts < MAX_SILENT_RECONNECTS) {
            silentReconnectAttempts++
            host.onSilentReconnectStarting()
            mainHandler.removeCallbacks(silentReconnectRunnable)
            mainHandler.postDelayed(silentReconnectRunnable, SILENT_RECONNECT_BACKOFF_MS)
            return true
        }

        if (failoverManager.tryImmediateFailover()) {
            silentReconnectAttempts = 0
            return true
        }
        return false
    }

    fun resetSilentReconnectAttempts() {
        silentReconnectAttempts = 0
    }

    fun resetForNewChannel(channelUrl: String?) {
        autoQualityController.resetForChannel(channelUrl, SystemClock.elapsedRealtime())
        silentReconnectAttempts = 0
        mainHandler.removeCallbacks(silentReconnectRunnable)
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
    }

    fun cancelTimersForPrepare() {
        cancelStallWatchdog()
        mainHandler.removeCallbacks(silentReconnectRunnable)
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
    }

    fun scheduleStallWatchdog() {
        mainHandler.removeCallbacks(stallWatchdogRunnable)
        if (exoPlayer?.playWhenReady == true && host.isPlaybackActiveSession() && !host.isNetworkOffline()) {
            mainHandler.postDelayed(stallWatchdogRunnable, STALL_WATCHDOG_MS)
        }
    }

    fun cancelStallWatchdog() {
        mainHandler.removeCallbacks(stallWatchdogRunnable)
    }

    fun onBufferingTimersReset() {
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
    }

    fun onMidPlaybackRebufferDetected() {
        if (autoQualityController.onRebufferDetected(SystemClock.elapsedRealtime())) {
            host.applyTrackParameters(clearAudioOverride = false)
        }
    }

    fun scheduleMidPlaybackStallCheck() {
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.postDelayed(midPlaybackStallRunnable, MID_PLAYBACK_STALL_MS)
    }

    fun cancelMidPlaybackStallCheck() {
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
    }

    fun onSmoothLivePlayback() {
        failoverManager.markActiveUrlWorking()
        if (autoQualityController.onPlaybackSmooth(SystemClock.elapsedRealtime())) {
            host.applyTrackParameters(clearAudioOverride = false)
        }
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.postDelayed(sustainedPlaybackResetRunnable, SUSTAINED_PLAYBACK_RESET_MS)
        if (autoQualityController.currentTier != AutoQualityController.Tier.NORMAL) {
            mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
            mainHandler.postDelayed(autoQualityRecoveryRunnable, AUTO_QUALITY_RECOVERY_POLL_MS)
        }
    }

    fun onPlaybackEndedCleanup() {
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
        cancelStallWatchdog()
    }

    fun onPauseOrOffline() {
        cancelStallWatchdog()
        mainHandler.removeCallbacks(silentReconnectRunnable)
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
    }

    companion object {
        private const val MAX_SILENT_RECONNECTS = 2
        private const val SILENT_RECONNECT_BACKOFF_MS = 600L
        private const val MID_PLAYBACK_STALL_MS = 6_000L
        private const val SUSTAINED_PLAYBACK_RESET_MS = 20_000L
        private const val AUTO_QUALITY_RECOVERY_POLL_MS = 15_000L
        private const val STALL_WATCHDOG_MS = FailoverManager.BUFFERING_STALL_THRESHOLD_MS
    }
}
