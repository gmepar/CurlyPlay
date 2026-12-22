package io.github.gmepar.curlyplay

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.data.CrashGuard
import io.github.gmepar.curlyplay.data.CrashLogManager
import io.github.gmepar.curlyplay.data.DeviceProfile
import io.github.gmepar.curlyplay.data.EpgManager
import io.github.gmepar.curlyplay.data.HealthStatusManager
import io.github.gmepar.curlyplay.data.LogoLoader
import io.github.gmepar.curlyplay.data.MemoryHygieneManager
import io.github.gmepar.curlyplay.data.PlaylistProfileManager
import io.github.gmepar.curlyplay.data.PlaylistRepository
import io.github.gmepar.curlyplay.data.PreferencesManager
import io.github.gmepar.curlyplay.data.RecentChannelsManager
import io.github.gmepar.curlyplay.data.UpdateManager
import io.github.gmepar.curlyplay.data.WatchStatsManager
import io.github.gmepar.curlyplay.model.AppUpdateInfo
import io.github.gmepar.curlyplay.model.CategoryType
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.EpgProgram
import io.github.gmepar.curlyplay.player.AutoQualityController
import io.github.gmepar.curlyplay.player.AutoStallGuard
import io.github.gmepar.curlyplay.player.AvSyncAudioProcessor
import io.github.gmepar.curlyplay.player.CatchUpHelper
import io.github.gmepar.curlyplay.player.FailoverManager
import io.github.gmepar.curlyplay.player.FreezeWatchdog
import io.github.gmepar.curlyplay.player.NetworkWatchdog
import io.github.gmepar.curlyplay.player.NightAudioController
import io.github.gmepar.curlyplay.player.PlayerConfigHelper
import io.github.gmepar.curlyplay.player.RecallManager
import io.github.gmepar.curlyplay.player.SubtitleSyncHelper
import io.github.gmepar.curlyplay.player.VodQueueManager
import io.github.gmepar.curlyplay.player.VodResumeManager
import io.github.gmepar.curlyplay.remote.MdnsAdvertiser
import io.github.gmepar.curlyplay.remote.WebRemoteServer
import io.github.gmepar.curlyplay.ui.AccentTheme
import io.github.gmepar.curlyplay.ui.CategoryAdapter
import io.github.gmepar.curlyplay.ui.ChannelAdapter
import io.github.gmepar.curlyplay.ui.CurlyPlayIntroView
import io.github.gmepar.curlyplay.ui.DrawerController
import io.github.gmepar.curlyplay.ui.EqualizerIndicatorView
import io.github.gmepar.curlyplay.ui.KeyInputHandler
import io.github.gmepar.curlyplay.ui.MenuDialogs
import io.github.gmepar.curlyplay.ui.RecentStripAdapter
import io.github.gmepar.curlyplay.ui.SafeLinearLayoutManager
import io.github.gmepar.curlyplay.ui.SettingsHubController
import io.github.gmepar.curlyplay.ui.SignalPulseView
import io.github.gmepar.curlyplay.ui.SurfaceTheme
import io.github.gmepar.curlyplay.ui.TopSlimLoaderView
import io.github.gmepar.curlyplay.ui.TouchGestureHelper
import io.github.gmepar.curlyplay.ui.TvFocusAnimator
import io.github.gmepar.curlyplay.ui.UiSoundEngine
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {

    private lateinit var playerView: PlayerView
    private lateinit var vSwitchFadeVeil: View
    private lateinit var nightDimmerOverlay: View
    private lateinit var warmFilterOverlay: View
    private lateinit var drawerScrim: View
    private lateinit var bottomScrim: View
    private lateinit var topSlimLoader: TopSlimLoaderView
    private lateinit var hudOverscanContainer: FrameLayout
    private lateinit var ambientOverlay: FrameLayout
    private lateinit var ambientContent: LinearLayout
    private lateinit var tvAmbientClock: TextView
    private lateinit var tvAmbientChannel: TextView
    private lateinit var tvAmbientEpg: TextView
    private lateinit var eqAmbientWave: EqualizerIndicatorView
    private lateinit var tvStatsOverlay: TextView
    private lateinit var pillBackupSource: LinearLayout
    private lateinit var layoutUpdateBanner: LinearLayout
    private lateinit var tvUpdateBannerText: TextView
    private lateinit var btnUpdateBannerNow: TextView
    private lateinit var btnUpdateBannerLater: TextView
    private lateinit var layoutOfflineOverlay: LinearLayout
    private lateinit var signalPulseView: SignalPulseView
    private lateinit var tvOfflineTitle: TextView
    private lateinit var tvOfflineSubtitle: TextView
    private lateinit var offlineShimmerTrack: FrameLayout
    private lateinit var vOfflineShimmerBeam: View
    private lateinit var btnOfflineRetry: TextView
    private lateinit var layoutUnavailableOverlay: LinearLayout
    private lateinit var tvUnavailableTitle: TextView
    private lateinit var tvUnavailableChannel: TextView
    private lateinit var btnUnavailableNext: TextView
    private lateinit var btnUnavailableRetry: TextView
    private lateinit var pillVodResume: LinearLayout
    private lateinit var tvVodResumePill: TextView
    private lateinit var pillTouchAdjust: TextView

    private lateinit var drawerContainer: LinearLayout
    private lateinit var drawerLeftPane: LinearLayout
    private lateinit var drawerRightPane: LinearLayout
    private lateinit var drawerHeaderLeft: LinearLayout
    private lateinit var drawerHeaderRight: LinearLayout
    private lateinit var tvDrawerTotalCount: TextView
    private lateinit var rvCategories: RecyclerView
    private lateinit var btnDrawerRefresh: LinearLayout
    private lateinit var btnDrawerSettings: LinearLayout
    private lateinit var tvDrawerRefreshLabel: TextView
    private lateinit var tvDrawerSettingsLabel: TextView
    private lateinit var rvChannels: RecyclerView
    private lateinit var tvCategoryHeader: TextView
    private lateinit var tvCategoryCountPill: TextView
    private lateinit var tvReorderBanner: TextView
    private lateinit var tvEmptyChannels: TextView
    private lateinit var drawerEpgPreviewCard: LinearLayout
    private lateinit var tvPreviewEpgTime: TextView
    private lateinit var tvPreviewEpgChannel: TextView
    private lateinit var tvPreviewEpgTitle: TextView
    private lateinit var pbPreviewEpgProgress: ProgressBar
    private lateinit var tvPreviewEpgDesc: TextView
    private lateinit var tvPreviewEpgNext: TextView

    private lateinit var channelBanner: LinearLayout
    private lateinit var bannerChannelHeader: LinearLayout
    private lateinit var bannerMetaRow: LinearLayout
    private lateinit var ivBannerLogo: ImageView
    private lateinit var tvBannerNumber: TextView
    private lateinit var tvBannerNumberPill: TextView
    private lateinit var tvBannerName: TextView
    private lateinit var ivBannerFavorite: ImageView
    private lateinit var tvBannerClock: TextView
    private lateinit var pillBannerLive: LinearLayout
    private lateinit var ivBannerLiveDot: ImageView
    private lateinit var tvBannerLiveText: TextView
    private lateinit var tvBannerCategory: TextView
    private lateinit var tvBannerResolution: TextView
    private lateinit var tvBannerAudio: TextView
    private lateinit var tvBannerBoost: TextView
    private lateinit var epgContainer: LinearLayout
    private lateinit var tvEpgNow: TextView
    private lateinit var pbEpgProgress: ProgressBar
    private lateinit var tvEpgNext: TextView
    private lateinit var tvBannerMessage: TextView

    private lateinit var dvrOverlay: LinearLayout
    private lateinit var tvDvrChannel: TextView
    private lateinit var tvDvrMeta: TextView
    private lateinit var tvDvrStatus: TextView
    private lateinit var dvrSeekRow: LinearLayout
    private lateinit var pbDvrSeek: ProgressBar
    private lateinit var tvDvrTime: TextView
    private lateinit var btnQuickRestartVod: LinearLayout
    private lateinit var btnDvrRew60: LinearLayout
    private lateinit var btnDvrRew10: LinearLayout
    private lateinit var btnDvrPlayPause: LinearLayout
    private lateinit var ivDvrPlayPause: ImageView
    private lateinit var tvDvrPlayPause: TextView
    private lateinit var btnDvrFwd10: LinearLayout
    private lateinit var btnDvrLive: LinearLayout

    private lateinit var btnQuickTouchMenu: LinearLayout
    private lateinit var btnQuickRecall: LinearLayout
    private lateinit var btnQuickEpg: LinearLayout
    private lateinit var btnQuickQualityAudio: LinearLayout
    private lateinit var tvQuickQualityAudioValue: TextView
    private lateinit var btnQuickAspect: LinearLayout
    private lateinit var tvQuickAspectValue: TextView
    private lateinit var btnQuickSubSync: LinearLayout
    private lateinit var tvQuickSubSyncValue: TextView
    private lateinit var btnQuickSettings: LinearLayout

    private lateinit var recentStripOverlay: LinearLayout
    private lateinit var rvRecentStrip: RecyclerView

    private lateinit var timeshiftOverlay: LinearLayout
    private lateinit var tvTimeshiftTitle: TextView
    private lateinit var tvTimeshiftStepBadge: TextView
    private lateinit var tvTimeshiftTime: TextView
    private lateinit var pbTimeshiftSeek: ProgressBar
    private lateinit var btnSeekBack5m: TextView
    private lateinit var btnSeekBack1m: TextView
    private lateinit var btnSeekBack10s: TextView
    private lateinit var btnSeekPlayPause: LinearLayout
    private lateinit var ivSeekPlayPause: ImageView
    private lateinit var tvSeekPlayPause: TextView
    private lateinit var btnSeekFwd10s: TextView
    private lateinit var btnSeekFwd1m: TextView
    private lateinit var btnSeekFwd5m: TextView
    private lateinit var btnSeekReturnLive: LinearLayout

    private lateinit var avSyncOverlay: LinearLayout
    private lateinit var tvAvSyncTitle: TextView
    private lateinit var tvAvSyncChannel: TextView
    private lateinit var btnAvSyncMinus: TextView
    private lateinit var tvAvSyncValue: TextView
    private lateinit var btnAvSyncPlus: TextView
    private lateinit var btnAvSyncReset: TextView

    private lateinit var tvNumberEntry: TextView
    private lateinit var fastSplashOverlay: FrameLayout
    private lateinit var fastSplashContent: FrameLayout
    private lateinit var ivSplashLogo: ImageView
    private lateinit var splashWordmarkGroup: LinearLayout
    private lateinit var tvSplashWordmark: TextView
    private lateinit var splashBeamTrack: FrameLayout
    private lateinit var vSplashBeam: View
    private lateinit var introOverlay: CurlyPlayIntroView

    private lateinit var deviceProfile: DeviceProfile
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var playlistProfileManager: PlaylistProfileManager
    private lateinit var vodQueueManager: VodQueueManager
    private lateinit var recentChannelsManager: RecentChannelsManager
    private lateinit var watchStatsManager: WatchStatsManager
    private lateinit var logoLoader: LogoLoader
    private lateinit var memoryHygieneManager: MemoryHygieneManager
    private lateinit var updateManager: UpdateManager
    private lateinit var audioManager: AudioManager
    private lateinit var failoverManager: FailoverManager
    private lateinit var freezeWatchdog: FreezeWatchdog
    private lateinit var uiSoundEngine: UiSoundEngine
    private lateinit var networkWatchdog: NetworkWatchdog
    private lateinit var vodResumeManager: VodResumeManager
    private lateinit var drawerController: DrawerController
    private lateinit var keyInputHandler: KeyInputHandler
    private lateinit var recentStripAdapter: RecentStripAdapter
    private var settingsHubController: SettingsHubController? = null
    private val autoQualityController = AutoQualityController()
    private val autoStallGuard = AutoStallGuard()
    private val healthStatusManager = HealthStatusManager()
    private val playerConfigHelper = PlayerConfigHelper()
    private val recallManager = RecallManager()
    private val avSyncAudioProcessor = AvSyncAudioProcessor()
    private val nightAudioController = NightAudioController()
    private val playlistRepository = PlaylistRepository()
    private lateinit var epgManager: EpgManager
    private var webRemoteServer: WebRemoteServer? = null
    private var mdnsAdvertiser: MdnsAdvertiser? = null
    private var introMediaPlayer: MediaPlayer? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val backgroundExecutor: ExecutorService = Executors.newFixedThreadPool(2)

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var exoPlayer: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var bandwidthMeter: DefaultBandwidthMeter? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    @Volatile
    private var rawAllChannels: List<Channel> = emptyList()

    private val masterNumberedChannels: List<Channel>
        get() = if (::drawerController.isInitialized) drawerController.masterNumberedChannels else rawAllChannels

    private val visibleChannels: List<Channel>
        get() = if (::drawerController.isInitialized) drawerController.visibleChannels else emptyList()

    private val isDrawerOpen: Boolean
        get() = ::drawerController.isInitialized && drawerController.isDrawerOpen

    @Volatile
    private var currentChannel: Channel? = null
    private var pendingZapChannel: Channel? = null
    private var currentAccentColor: Int = 0xFFFFFFFF.toInt()
    private var activeStreamUrl: String = ""
    private var isArchiveMode: Boolean = false
    @Volatile
    private var isCastMode: Boolean = false
    @Volatile
    private var isPlayerPlayingSnapshot: Boolean = false
    @Volatile
    private var playbackStateSnapshot: String = "paused"
    @Volatile
    private var isUsingBackupSnapshot: Boolean = false
    private var isCurrentPlaybackVod: Boolean = false
    private var pendingVodResumeUrl: String? = null
    private var pendingVodResumePositionMs: Long = 0L
    private var vodResumeAppliedForUrl: String? = null
    private var archiveTitle: String? = null
    @Volatile
    private var activeRawSubtitleFile: File? = null
    @Volatile
    private var activeCustomSubtitleFile: File? = null
    @Volatile
    private var activeCustomSubtitleLabel: String? = null
    @Volatile
    private var activeSubtitleOffsetMs: Int = 0
    private var pendingSubtitleResumePosMs: Long = 0L
    private var isSubtitleSyncMode: Boolean = false
    private var hasRenderedFrameForCurrentTune: Boolean = false
    private var stage3Initialized: Boolean = false
    private var pendingDeferredEpgUrls: List<String> = emptyList()
    private var activeEpgUrls: List<String> = emptyList()
    private var epgRetryAttempt: Int = 0
    @Volatile
    private var isEpgRefreshInFlight: Boolean = false
    private val epgRetryRunnable = Runnable {
        if (!isFinishing && !isDestroyed && !networkWatchdog.isOffline()) {
            loadEpgInBackground(
                epgUrls = activeEpgUrls.ifEmpty { EpgManager.DEFAULT_EPG_MIRRORS },
                forceNetwork = false,
                notifyUser = false
            )
        }
    }
    private val epgPeriodicRefreshRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            if (!networkWatchdog.isOffline()) {
                loadEpgInBackground(
                    epgUrls = activeEpgUrls.ifEmpty { EpgManager.DEFAULT_EPG_MIRRORS },
                    forceNetwork = true,
                    notifyUser = false
                )
            } else {
                schedulePeriodicEpgRefresh()
            }
        }
    }
    private val periodicPlaylistHealthSyncRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            if (!networkWatchdog.isOffline()) {
                refreshPlaylistAndHealthSilently()
            }
            schedulePeriodicPlaylistHealthSync()
        }
    }
    private var splashBeamAnimator: ObjectAnimator? = null
    private var offlineShimmerAnimator: ObjectAnimator? = null
    private var isOfflineOverlayShown: Boolean = false
    @Volatile
    private var latestAvailableUpdate: AppUpdateInfo? = null
    private var pendingDeferredUpdateBanner: AppUpdateInfo? = null
    @Volatile
    private var updateDownloadState: String = "idle"
    @Volatile
    private var updateDownloadProgress: Int = 0
    private var pendingUpdateApkFile: File? = null
    private var pendingInstallLaunchedAtMs: Long = 0L
    private var awaitingInstallPermissionReturn: Boolean = false

    private val hideOfflineRecoveredRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            hideOfflineOverlay(immediate = false)
        }
    }

    private val resetOfflineSubtitleRunnable = Runnable {
        if (!isFinishing && !isDestroyed && isOfflineOverlayShown && networkWatchdog.isOffline()) {
            tvOfflineSubtitle.text = getString(R.string.offline_subtitle_reconnecting)
        }
    }

    private val hideUpdateBannerRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            hideUpdateBanner()
        }
    }

    private var currentResolutionBadge: String? = null
    private var currentAudioBadge: String? = null
    private var lastNaturalAspectRatio: Float = 16f / 9f

    private var retryCount: Int = 0
    private var silentReconnectAttempts: Int = 0
    private var midPlaybackBufferingRebufferCounted: Boolean = false
    private var isRetryPending: Boolean = false
    private var stallReconnectAttempted: Boolean = false
    private var hasTerminalPlaybackError: Boolean = false
    private var isUserSeeking: Boolean = false
    private var isIntroVisible: Boolean = false
    private var isFastSplashVisible: Boolean = false
    private var isIntroDismissing: Boolean = false
    private var introCoreFinished: Boolean = false
    private var introContentReady: Boolean = false
    private var isDvrVisible: Boolean = false
    private var isRecentStripVisible: Boolean = false
    private var isTimeshiftVisible: Boolean = false
    private var isAvSyncVisible: Boolean = false
    private var lastProgressiveSeekMs: Long = 0L
    private var progressiveSeekDirection: Int = 0
    private var progressiveSeekStreak: Int = 0
    @Volatile
    private var isAmbientMode: Boolean = false
    private var ambientShiftStep: Int = 0
    private var isLoadingPlaylist: Boolean = false
    private var wasPausedByLifecycle: Boolean = false
    private var pendingStoragePermissionAction: (() -> Unit)? = null

    private val hideBannerRunnable = Runnable {
        TvFocusAnimator.animateGlideDownOut(
            view = channelBanner,
            scrim = bottomScrim,
            keepScrimVisible = isDvrVisible || isAvSyncVisible || isRecentStripVisible || isTimeshiftVisible
        )
    }

    private val hideDvrRunnable = Runnable {
        if (exoPlayer?.isPlaying == true) {
            hideDvrOverlay()
        }
    }

    private val hideRecentStripRunnable = Runnable {
        hideRecentStrip()
    }

    private val hideTimeshiftRunnable = Runnable {
        if (exoPlayer?.isPlaying == true) {
            hideTimeshiftOverlay()
        }
    }

    private val timeshiftProgressTickRunnable = object : Runnable {
        override fun run() {
            if (isTimeshiftVisible) {
                updateTimeshiftUi()
                mainHandler.postDelayed(this, 500L)
            }
        }
    }

    private val fastSplashDismissRunnable = Runnable {
        dismissFastSplashOverlay()
    }

    private val clearUserSeekingRunnable = Runnable {
        isUserSeeking = false
    }

    private val hideVodResumePillRunnable = Runnable {
        pillVodResume.visibility = View.GONE
    }

    private val zapCommitRunnable = Runnable {
        commitPendingZap()
    }

    private val dvrProgressTickRunnable = object : Runnable {
        override fun run() {
            if (isDvrVisible) {
                updateDvrUi()
                mainHandler.postDelayed(this, 500L)
            }
        }
    }

    private val statsTickRunnable = object : Runnable {
        override fun run() {
            if (preferencesManager.isStatsEnabled() && !isFinishing && !isDestroyed) {
                updateStatsOverlay()
                mainHandler.postDelayed(this, 1_000L)
            }
        }
    }

    private val ambientShiftRunnable = object : Runnable {
        override fun run() {
            if (isAmbientMode && !isFinishing && !isDestroyed) {
                updateAmbientClockAndShift(animateDrift = true)
                mainHandler.postDelayed(this, AMBIENT_SHIFT_INTERVAL_MS)
            }
        }
    }

    private val retryPlaybackRunnable = Runnable {
        isRetryPending = false
        val channel = currentChannel ?: return@Runnable
        if (!isFinishing && !isDestroyed && !wasPausedByLifecycle && !networkWatchdog.isOffline()) {
            val targetUrl = failoverManager.currentStreamUrl ?: channel.url
            prepareUrl(channel, targetUrl, isRecovery = true)
        }
    }

    private var isDvrOpenedByTouch: Boolean = false

    private val hideTouchAdjustPillRunnable = Runnable {
        if (::pillTouchAdjust.isInitialized) {
            pillTouchAdjust.visibility = View.GONE
        }
    }

    private val stallWatchdogRunnable = Runnable {
        if (isFinishing || isDestroyed || wasPausedByLifecycle || networkWatchdog.isOffline()) return@Runnable
        val player = exoPlayer ?: return@Runnable
        val channel = currentChannel ?: return@Runnable
        if (!player.playWhenReady) return@Runnable
        val isStuckBuffering = player.playbackState == Player.STATE_BUFFERING
        val isBlackScreenReady = player.playbackState == Player.STATE_READY &&
            !hasRenderedFrameForCurrentTune &&
            channel.category != "რადიო"
        if (!isStuckBuffering && !isBlackScreenReady) return@Runnable

        if (isArchiveMode) {
            isArchiveMode = false
            archiveTitle = null
            prepareAndPlay(channel, 0)
            return@Runnable
        }

        // First try silent live reconnect or backupUrl failover
        if (!isCastMode && trySilentLiveSelfHeal()) {
            return@Runnable
        }

        // No working URL produced a frame -> stop endless spinner and show minimal non-blocking notice
        player.stop()
        if (!isCastMode) {
            failoverManager.markActiveChannelFailed()
        }
        isRetryPending = false
        hasTerminalPlaybackError = true
        playbackStateSnapshot = "paused"
        setTopLoaderActive(false)
        dissolveSwitchFadeVeil()
        dismissFastSplashOverlay()
        markIntroContentReady()
        updateKeepScreenOn(false)
        showUnavailableOverlay(channel)
    }

    private val silentReconnectRunnable = Runnable {
        if (isFinishing || isDestroyed || wasPausedByLifecycle || networkWatchdog.isOffline()) return@Runnable
        val player = exoPlayer ?: return@Runnable
        val channel = currentChannel ?: return@Runnable
        try {
            if (player.currentMediaItem != null) {
                player.seekToDefaultPosition()
                player.prepare()
                player.playWhenReady = true
                player.play()
                scheduleStallWatchdog()
            } else {
                val targetUrl = activeStreamUrl.ifEmpty { failoverManager.currentStreamUrl ?: channel.url }
                prepareUrl(channel, targetUrl, isRecovery = true)
            }
        } catch (_: Throwable) {
            val targetUrl = activeStreamUrl.ifEmpty { failoverManager.currentStreamUrl ?: channel.url }
            prepareUrl(channel, targetUrl, isRecovery = true)
        }
    }

    private val midPlaybackStallRunnable = Runnable {
        if (isFinishing || isDestroyed || wasPausedByLifecycle || networkWatchdog.isOffline()) return@Runnable
        val player = exoPlayer ?: return@Runnable
        if (!hasRenderedFrameForCurrentTune || player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady) {
            return@Runnable
        }
        if (!isCastMode && !isArchiveMode && !isCurrentPlaybackVod) {
            trySilentLiveSelfHeal()
        }
    }

    private val sustainedPlaybackResetRunnable = Runnable {
        if (isFinishing || isDestroyed || wasPausedByLifecycle) return@Runnable
        val player = exoPlayer ?: return@Runnable
        if (player.isPlaying && player.playbackState == Player.STATE_READY) {
            silentReconnectAttempts = 0
            retryCount = 0
            failoverManager.resetFailoverHistoryForSustainedPlayback()
        }
    }

    private val autoQualityRecoveryRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed || wasPausedByLifecycle) return
            val player = exoPlayer ?: return
            if (player.isPlaying && player.playbackState == Player.STATE_READY &&
                autoQualityController.currentTier != AutoQualityController.Tier.NORMAL
            ) {
                if (autoQualityController.evaluateRecovery(SystemClock.elapsedRealtime())) {
                    applyTrackParameters(clearAudioOverride = false)
                } else {
                    mainHandler.postDelayed(this, AUTO_QUALITY_RECOVERY_POLL_MS)
                }
            }
        }
    }

    private val bandwidthListener = BandwidthMeter.EventListener { _, _, bitrateEstimate ->
        if (isFinishing || isDestroyed || wasPausedByLifecycle || isCastMode || isArchiveMode) return@EventListener
        if (bitrateEstimate <= 0L) return@EventListener
        if (autoQualityController.onBandwidthEstimate(bitrateEstimate, SystemClock.elapsedRealtime())) {
            applyTrackParameters(clearAudioOverride = false)
            if (autoQualityController.currentTier != AutoQualityController.Tier.NORMAL) {
                mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
                mainHandler.postDelayed(autoQualityRecoveryRunnable, AUTO_QUALITY_RECOVERY_POLL_MS)
            }
        }
    }

    private val introHardCapRunnable = Runnable {
        dismissIntroOverlay(force = true)
    }

    private val switchFadeFallbackRunnable = Runnable {
        dissolveSwitchFadeVeil()
    }

    private val showTopLoaderDelayedRunnable = Runnable {
        if (!isFinishing && !isDestroyed && !isIntroVisible && !isFastSplashVisible && !isAmbientMode) {
            if (exoPlayer?.playbackState == Player.STATE_BUFFERING || isRetryPending) {
                topSlimLoader.startLoading()
            }
        }
    }

    private val sustainedStallCheckRunnable = Runnable {
        if (isFinishing || isDestroyed || wasPausedByLifecycle || networkWatchdog.isOffline()) return@Runnable
        if (exoPlayer?.playbackState != Player.STATE_BUFFERING || exoPlayer?.playWhenReady != true) return@Runnable
        if (!isCastMode && !isArchiveMode &&
            autoStallGuard.checkSustainedStall(preferencesManager.isAutoStallGuardEnabled())
        ) {
            // Silently apply ABR TrackSelectionParameters cap IN-PLACE (zero toast, zero black screen)
            applyTrackParameters(clearAudioOverride = false)
        }
    }

    private val idleScreensaverRunnable = Runnable {
        if (isFinishing || isDestroyed || wasPausedByLifecycle || isAmbientMode) return@Runnable
        if (exoPlayer?.isPlaying == true || exoPlayer?.playbackState == Player.STATE_BUFFERING) return@Runnable
        if (preferencesManager.getIdleScreensaverMinutes() > 0) {
            enterAmbientMode()
        }
    }

    private val deferredStage3Runnable = Runnable {
        runDeferredStage3Init()
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    playbackStateSnapshot = "buffering"
                    if (::logoLoader.isInitialized) logoLoader.setVideoBuffering(true)
                    cancelIdleScreensaverTimer()
                    setTopLoaderActive(true)
                    updateKeepScreenOn(true)
                    val isActivePlay = exoPlayer?.playWhenReady == true &&
                        !wasPausedByLifecycle &&
                        !networkWatchdog.isOffline()
                    mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
                    mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
                    if (!isCastMode && !isArchiveMode) {
                        autoStallGuard.onBufferingStarted(
                            enabled = preferencesManager.isAutoStallGuardEnabled(),
                            isPlayWhenReady = isActivePlay,
                            isUserSeeking = isUserSeeking,
                            isOffline = networkWatchdog.isOffline(),
                            isPausedByLifecycle = wasPausedByLifecycle
                        )
                        mainHandler.removeCallbacks(sustainedStallCheckRunnable)
                        if (isActivePlay && !isUserSeeking && preferencesManager.isAutoStallGuardEnabled()) {
                            mainHandler.postDelayed(sustainedStallCheckRunnable, AutoStallGuard.MIN_STALL_DURATION_MS)
                        }
                        if (isActivePlay && !isUserSeeking && hasRenderedFrameForCurrentTune) {
                            if (!midPlaybackBufferingRebufferCounted) {
                                midPlaybackBufferingRebufferCounted = true
                                if (autoQualityController.onRebufferDetected(SystemClock.elapsedRealtime())) {
                                    applyTrackParameters(clearAudioOverride = false)
                                }
                            }
                            if (!isCurrentPlaybackVod) {
                                mainHandler.removeCallbacks(midPlaybackStallRunnable)
                                mainHandler.postDelayed(midPlaybackStallRunnable, MID_PLAYBACK_STALL_MS)
                            }
                        }
                    }
                    failoverManager.onBufferingStarted(
                        isPlayWhenReady = isActivePlay,
                        isArchiveOrCast = isArchiveMode || isCastMode,
                        isUserSeeking = isUserSeeking
                    )
                    scheduleStallWatchdog()
                }
                Player.STATE_READY -> {
                    if (::logoLoader.isInitialized) logoLoader.setVideoBuffering(false)
                    mainHandler.removeCallbacks(sustainedStallCheckRunnable)
                    mainHandler.removeCallbacks(midPlaybackStallRunnable)
                    midPlaybackBufferingRebufferCounted = false
                    if (!isCastMode && !isArchiveMode &&
                        autoStallGuard.onPlaybackReady(preferencesManager.isAutoStallGuardEnabled())
                    ) {
                        applyTrackParameters(clearAudioOverride = false)
                    } else {
                        autoStallGuard.onPlaybackReady(false)
                    }
                    val hasSelectedVideo = exoPlayer?.currentTracks?.isTypeSelected(C.TRACK_TYPE_VIDEO) == true
                    val isAudioOnlyReady = !hasSelectedVideo && currentChannel?.category == "რადიო"
                    if (hasRenderedFrameForCurrentTune || isAudioOnlyReady) {
                        failoverManager.cancelBufferingMonitor()
                        if (!isCastMode && !isArchiveMode) {
                            failoverManager.markActiveUrlWorking()
                            if (autoQualityController.onPlaybackSmooth(SystemClock.elapsedRealtime())) {
                                applyTrackParameters(clearAudioOverride = false)
                            }
                            mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
                            mainHandler.postDelayed(sustainedPlaybackResetRunnable, SUSTAINED_PLAYBACK_RESET_MS)
                            if (autoQualityController.currentTier != AutoQualityController.Tier.NORMAL) {
                                mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
                                mainHandler.postDelayed(autoQualityRecoveryRunnable, AUTO_QUALITY_RECOVERY_POLL_MS)
                            }
                        }
                        cancelStallWatchdog()
                        setTopLoaderActive(false)
                        dissolveSwitchFadeVeil()
                        hideUnavailableOverlay(immediate = true)
                    } else {
                        // Video track selected but first frame has not rendered yet -> keep 7.5s black-screen guard active
                        scheduleStallWatchdog()
                    }
                    retryCount = 0
                    isRetryPending = false
                    stallReconnectAttempted = false
                    hasTerminalPlaybackError = false
                    exoPlayer?.let { p ->
                        isCurrentPlaybackVod = vodResumeManager.isVodPlayback(
                            url = activeStreamUrl,
                            isCurrentMediaItemLive = p.isCurrentMediaItemLive,
                            durationMs = p.duration,
                            isArchiveMode = isArchiveMode
                        )
                        if (pendingSubtitleResumePosMs > 0L) {
                            val subPos = pendingSubtitleResumePosMs
                            pendingSubtitleResumePosMs = 0L
                            pendingVodResumeUrl = null
                            pendingVodResumePositionMs = 0L
                            if (p.isCurrentMediaItemSeekable) {
                                p.seekTo(subPos)
                            }
                        } else if (isCurrentPlaybackVod &&
                            pendingVodResumeUrl == activeStreamUrl &&
                            pendingVodResumePositionMs > 0L &&
                            vodResumeAppliedForUrl != activeStreamUrl
                        ) {
                            vodResumeAppliedForUrl = activeStreamUrl
                            val seekTarget = pendingVodResumePositionMs
                            pendingVodResumeUrl = null
                            pendingVodResumePositionMs = 0L
                            if (p.isCurrentMediaItemSeekable) {
                                p.seekTo(seekTarget)
                                showVodResumePill(seekTarget)
                            }
                        }
                        // Dismiss splash on STATE_READY for audio-only / radio channels (no video track)
                        if (!p.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                            hasRenderedFrameForCurrentTune = true
                            cancelStallWatchdog()
                            setTopLoaderActive(false)
                            dissolveSwitchFadeVeil()
                            hideUnavailableOverlay(immediate = true)
                            dismissFastSplashOverlay()
                            scheduleDeferredStage3PostFrame()
                        }
                    }
                    val playingNow = exoPlayer?.isPlaying == true
                    isPlayerPlayingSnapshot = playingNow
                    playbackStateSnapshot = if (playingNow) "playing" else "paused"
                    if (playingNow) {
                        cancelIdleScreensaverTimer()
                        watchStatsManager.onChannelPlaying(
                            channelUrl = currentChannel?.url,
                            eligible = !isCastMode && !isArchiveMode
                        )
                    } else {
                        scheduleIdleScreensaverIfPaused()
                    }
                    updateKeepScreenOn(exoPlayer?.playWhenReady == true)
                    updateBackupSourcePill()
                    markIntroContentReady()
                    if (isDvrVisible) updateDvrUi()
                    if (isTimeshiftVisible) updateTimeshiftUi()
                }
                Player.STATE_ENDED -> {
                    if (::logoLoader.isInitialized) logoLoader.setVideoBuffering(false)
                    mainHandler.removeCallbacks(sustainedStallCheckRunnable)
                    mainHandler.removeCallbacks(midPlaybackStallRunnable)
                    mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
                    mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
                    midPlaybackBufferingRebufferCounted = false
                    autoStallGuard.cancelActiveBuffering()
                    isPlayerPlayingSnapshot = false
                    playbackStateSnapshot = "paused"
                    watchStatsManager.onPlaybackPausedOrStopped()
                    failoverManager.cancelBufferingMonitor()
                    cancelStallWatchdog()
                    saveActiveVodProgressIfNeeded(forceCompletedCheck = true)
                    setTopLoaderActive(false)
                    dissolveSwitchFadeVeil()
                    updateKeepScreenOn(false)
                    if (isArchiveMode) {
                        returnToLive()
                    } else if (isCastMode || isCurrentPlaybackVod) {
                        val nextQueued = vodQueueManager.popNext()
                        if (nextQueued != null) {
                            playCastStream(
                                url = nextQueued.url,
                                title = nextQueued.title,
                                subtitleFileName = nextQueued.subtitleFileName,
                                subtitleDisplayName = nextQueued.subtitleDisplayName,
                                bannerOverride = getString(R.string.msg_vod_queue_next, nextQueued.title)
                            )
                        }
                    } else if (!wasPausedByLifecycle && !networkWatchdog.isOffline() && currentChannel != null) {
                        // Unexpected STATE_ENDED on a live stream -> silently reconnect in-place
                        if (!trySilentLiveSelfHeal()) {
                            currentChannel?.let { showUnavailableOverlay(it) }
                        }
                    }
                }
                Player.STATE_IDLE -> {
                    if (::logoLoader.isInitialized) logoLoader.setVideoBuffering(false)
                    mainHandler.removeCallbacks(sustainedStallCheckRunnable)
                    autoStallGuard.cancelActiveBuffering()
                    isPlayerPlayingSnapshot = false
                    playbackStateSnapshot = "paused"
                    watchStatsManager.onPlaybackPausedOrStopped()
                    failoverManager.cancelBufferingMonitor()
                    cancelStallWatchdog()
                    if (!isRetryPending) {
                        setTopLoaderActive(false)
                    }
                    dissolveSwitchFadeVeil()
                    updateKeepScreenOn(false)
                }
            }
        }

        override fun onRenderedFirstFrame() {
            hasRenderedFrameForCurrentTune = true
            midPlaybackBufferingRebufferCounted = false
            mainHandler.removeCallbacks(midPlaybackStallRunnable)
            failoverManager.cancelBufferingMonitor()
            cancelStallWatchdog()
            if (!isCastMode && !isArchiveMode) {
                failoverManager.markActiveUrlWorking()
                if (autoQualityController.onPlaybackSmooth(SystemClock.elapsedRealtime())) {
                    applyTrackParameters(clearAudioOverride = false)
                }
                mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
                mainHandler.postDelayed(sustainedPlaybackResetRunnable, SUSTAINED_PLAYBACK_RESET_MS)
                if (autoQualityController.currentTier != AutoQualityController.Tier.NORMAL) {
                    mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
                    mainHandler.postDelayed(autoQualityRecoveryRunnable, AUTO_QUALITY_RECOVERY_POLL_MS)
                }
            }
            hideUnavailableOverlay(immediate = false)
            setTopLoaderActive(false)
            dissolveSwitchFadeVeil()
            dismissFastSplashOverlay()
            scheduleDeferredStage3PostFrame()
            markIntroContentReady()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            isPlayerPlayingSnapshot = isPlaying
            val buffering = exoPlayer?.playbackState == Player.STATE_BUFFERING
            playbackStateSnapshot = when {
                isPlaying -> "playing"
                buffering -> "buffering"
                else -> "paused"
            }
            if (isPlaying) {
                setTopLoaderActive(false)
                cancelIdleScreensaverTimer()
                watchStatsManager.onChannelPlaying(
                    channelUrl = currentChannel?.url,
                    eligible = !isCastMode && !isArchiveMode
                )
            } else {
                watchStatsManager.onPlaybackPausedOrStopped()
                if (::freezeWatchdog.isInitialized) freezeWatchdog.resetCounterOnly()
                if (!buffering) {
                    scheduleIdleScreensaverIfPaused()
                }
            }
            updateKeepScreenOn(isPlaying || buffering)
            if (isDvrVisible) {
                updateDvrUi()
                if (isPlaying) {
                    scheduleDvrAutoHide()
                } else {
                    mainHandler.removeCallbacks(hideDvrRunnable)
                }
            }
            if (isTimeshiftVisible) {
                updateTimeshiftUi()
                if (isPlaying) {
                    scheduleTimeshiftAutoHide()
                } else {
                    mainHandler.removeCallbacks(hideTimeshiftRunnable)
                }
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            currentAudioSessionId = audioSessionId
            applyChannelAudioSettings(currentChannel?.url)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                lastNaturalAspectRatio =
                    (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                applyAspectRatioMode(preferencesManager.getEffectiveAspectRatioMode(currentChannel?.url))

                currentResolutionBadge = playerConfigHelper.computeResolutionBadge(videoSize)
                refreshLiveBannerMetadata()
                if (isDvrVisible) updateDvrUi()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val chUrl = currentChannel?.url
            val savedTrackKey = preferencesManager.getChannelAudioTrackKey(chUrl)
            playerConfigHelper.applySavedAudioTrackIfAvailable(
                selector = trackSelector,
                tracks = tracks,
                channelUrl = chUrl,
                savedTrackKey = savedTrackKey
            )
            currentAudioBadge = playerConfigHelper.extractSelectedAudioBadge(tracks)
            refreshLiveBannerMetadata()
            if (isDvrVisible) updateDvrUi()
        }

        override fun onPlayerError(error: PlaybackException) {
            val ch = currentChannel
            if (ch != null &&
                !isFinishing &&
                !isDestroyed &&
                !wasPausedByLifecycle &&
                !networkWatchdog.isOffline() &&
                !playerConfigHelper.sessionStereoFallbackActive &&
                playerConfigHelper.isAudioCodecOrSinkError(error, exoPlayer?.currentTracks)
            ) {
                playerConfigHelper.enableSessionStereoFallback()
                applyTrackParameters(clearAudioOverride = true)
                val recoveryUrl = activeStreamUrl.ifEmpty { failoverManager.currentStreamUrl ?: ch.url }
                prepareUrl(ch, recoveryUrl, isRecovery = true)
                return
            }
            if (ch != null &&
                !isFinishing &&
                !isDestroyed &&
                !wasPausedByLifecycle &&
                !networkWatchdog.isOffline() &&
                !isCastMode &&
                !isArchiveMode &&
                !isCurrentPlaybackVod &&
                isRecoverableLiveError(error) &&
                trySilentLiveSelfHeal()
            ) {
                return
            }
            handlePlaybackFailure()
        }
    }

    private val webRemoteController = object : WebRemoteServer.Controller {
        override fun buildStateJson(): JSONObject {
            val root = JSONObject()
            val cur = currentChannel
            root.put("currentName", cur?.name.orEmpty())
            root.put("currentCategory", cur?.category.orEmpty())
            root.put("currentUrl", cur?.url.orEmpty())
            root.put("isPlaying", isPlayerPlayingSnapshot)
            root.put("audioOnly", isAmbientMode)
            root.put("isCast", isCastMode)

            val catArray = JSONArray()
            val seenCats = LinkedHashSet<String>()
            val chArray = JSONArray()
            val snapshot = visibleChannels
            for (ch in snapshot) {
                if (ch.category.isNotBlank() && seenCats.add(ch.category)) {
                    catArray.put(ch.category)
                }
                chArray.put(
                    JSONObject()
                        .put("name", ch.name)
                        .put("category", ch.category)
                        .put("url", ch.url)
                        .put("number", ch.number)
                )
            }
            root.put("categories", catArray)
            root.put("channels", chArray)

            val allCatArray = JSONArray()
            val seenAllCats = LinkedHashSet<String>()
            val allChArray = JSONArray()
            val orderedAll = masterNumberedChannels.ifEmpty { preferencesManager.applyChannelOrdering(rawAllChannels) }
            for (ch in orderedAll) {
                if (ch.category.isNotBlank() && seenAllCats.add(ch.category)) {
                    allCatArray.put(ch.category)
                }
                allChArray.put(
                    JSONObject()
                        .put("name", ch.name)
                        .put("category", ch.category)
                        .put("url", ch.url)
                        .put("number", ch.number)
                )
            }
            root.put("allCategories", allCatArray)
            root.put("allChannels", allChArray)
            root.put("favorites", JSONArray(preferencesManager.getFavoriteUrls().toList()))
            root.put("pinnedUrls", JSONArray(preferencesManager.getPinnedChannelUrls()))
            root.put("hiddenChannels", JSONArray(preferencesManager.getHiddenChannelUrls().toList()))
            root.put("hiddenCategories", JSONArray(preferencesManager.getHiddenCategories().toList()))
            return root
        }

        override fun buildNowPlayingJson(): JSONObject {
            val root = JSONObject()
            val cur = currentChannel
            val channelNum = if (cur != null && !isCastMode) {
                if (cur.number > 0) {
                    cur.number
                } else {
                    masterNumberedChannels.firstOrNull { it.url == cur.url }?.number ?: 0
                }
            } else {
                0
            }

            root.put("channelName", cur?.name.orEmpty())
            root.put("channelUrl", cur?.url.orEmpty())
            root.put("channelNumber", channelNum)
            root.put("category", cur?.category.orEmpty())
            root.put("playbackState", playbackStateSnapshot)
            root.put("isCast", isCastMode)
            root.put("audioOnly", isAmbientMode)
            root.put("source", if (isUsingBackupSnapshot) "backup" else "primary")
            root.put("audioBoostDb", preferencesManager.getEffectiveAudioBoostDb(cur?.url))
            root.put("subtitleActive", activeCustomSubtitleLabel.orEmpty())
            root.put("subtitleOffsetMs", activeSubtitleOffsetMs)
            root.put("subtitleOffsetLabel", SubtitleSyncHelper.formatOffsetSeconds(activeSubtitleOffsetMs))

            val isMuted = try {
                audioManager.isStreamMute(AudioManager.STREAM_MUSIC) ||
                    audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
            } catch (_: Exception) {
                false
            }
            root.put("muted", isMuted)

            val nowMs = System.currentTimeMillis()
            val currentProg = epgManager.getCurrentAndNext(cur?.epgId, nowMs, cur?.name).first
            if (currentProg != null) {
                val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                val dur = (currentProg.endMs - currentProg.startMs).coerceAtLeast(1L)
                val elapsed = (nowMs - currentProg.startMs).coerceIn(0L, dur)
                val progressPct = ((elapsed * 100L) / dur).toInt()
                root.put("epgTitle", currentProg.title)
                root.put("epgStart", fmt.format(Date(currentProg.startMs)))
                root.put("epgEnd", fmt.format(Date(currentProg.endMs)))
                root.put("epgProgress", progressPct)
            } else {
                root.put("epgTitle", "")
                root.put("epgStart", "")
                root.put("epgEnd", "")
                root.put("epgProgress", 0)
            }
            return root
        }

        override fun getAppIconPngBytes(): ByteArray? {
            return try {
                val drawable = ContextCompat.getDrawable(this@MainActivity, R.mipmap.ic_launcher) ?: return null
                val size = 192
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, size, size)
                drawable.draw(canvas)
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                bmp.recycle()
                out.toByteArray()
            } catch (_: Throwable) {
                null
            }
        }

        override fun onRemoteCommand(action: String) {
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                when (action) {
                    "ch_up" -> {
                        exitAmbientModeIfActive()
                        switchChannel(delta = 1, immediate = true)
                    }
                    "ch_down" -> {
                        exitAmbientModeIfActive()
                        switchChannel(delta = -1, immediate = true)
                    }
                    "play_pause" -> togglePlayPause(showBar = !isAmbientMode)
                    "live" -> {
                        exitAmbientModeIfActive()
                        returnToLive()
                    }
                    "recall" -> {
                        exitAmbientModeIfActive()
                        recallPreviousChannel()
                    }
                    "audio_only" -> toggleAmbientMode()
                    "vol_up" -> adjustVolume(AudioManager.ADJUST_RAISE)
                    "vol_down" -> adjustVolume(AudioManager.ADJUST_LOWER)
                    "mute" -> adjustVolume(AudioManager.ADJUST_TOGGLE_MUTE)
                    "aspect" -> {
                        exitAmbientModeIfActive()
                        cycleAspectRatioQuick(showToastBanner = !isDvrVisible)
                    }
                    "night" -> {
                        exitAmbientModeIfActive()
                        cycleNightDimmerQuick(showToastBanner = !isDvrVisible)
                        if (isDvrVisible) updateQuickChipsUi()
                    }
                    "warm_filter" -> {
                        exitAmbientModeIfActive()
                        cycleWarmFilterQuick(showToastBanner = !isDvrVisible)
                        if (isDvrVisible) updateQuickChipsUi()
                    }
                    "night_audio" -> {
                        exitAmbientModeIfActive()
                        toggleNightAudioQuick(showToastBanner = !isDvrVisible)
                        if (isDvrVisible) updateQuickChipsUi()
                    }
                    "low_internet" -> {
                        exitAmbientModeIfActive()
                        toggleLowInternetModeQuick(showToastBanner = !isDvrVisible)
                        if (isDvrVisible) updateQuickChipsUi()
                    }
                    "quick_bar" -> {
                        exitAmbientModeIfActive()
                        if (isDvrVisible) {
                            hideDvrOverlay()
                        } else {
                            showDvrOverlay(focusQuickChips = true)
                        }
                    }
                    "epg_grid" -> {
                        exitAmbientModeIfActive()
                        openEpgGridDialog()
                    }
                    "on_now" -> {
                        exitAmbientModeIfActive()
                        openOnNowDialog()
                    }
                    "dpad_up" -> dispatchRemoteNavKey(KeyEvent.KEYCODE_DPAD_UP)
                    "dpad_down" -> dispatchRemoteNavKey(KeyEvent.KEYCODE_DPAD_DOWN)
                    "dpad_left" -> dispatchRemoteNavKey(KeyEvent.KEYCODE_DPAD_LEFT)
                    "dpad_right" -> dispatchRemoteNavKey(KeyEvent.KEYCODE_DPAD_RIGHT)
                    "dpad_ok" -> dispatchRemoteNavKey(KeyEvent.KEYCODE_DPAD_CENTER)
                    "dpad_back" -> dispatchRemoteNavKey(KeyEvent.KEYCODE_BACK)
                    "dpad_menu", "dpad_long_ok" -> dispatchRemoteNavKey(KeyEvent.KEYCODE_MENU)
                }
            }
        }

        override fun onPlayChannelByUrl(url: String): Boolean {
            val target = visibleChannels.firstOrNull { it.url == url }
                ?: masterNumberedChannels.firstOrNull { it.url == url }
                ?: rawAllChannels.firstOrNull { it.url == url }
                ?: return false
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                exitAmbientModeIfActive()
                closeDrawer()
                hideDvrOverlay()
                cancelPendingZap()
                playChannel(target, recordPrevious = true, showBanner = true)
            }
            return true
        }

        override fun onCastStreamUrl(
            url: String,
            title: String?,
            subtitleFileName: String?,
            subtitleDisplayName: String?
        ): Boolean {
            if (!WebRemoteServer.isSafeExternalStreamUrl(url)) return false
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                exitAmbientModeIfActive()
                closeDrawer()
                hideDvrOverlay()
                cancelPendingZap()
                playCastStream(url, title, subtitleFileName, subtitleDisplayName)
            }
            return true
        }

        override fun onAddCustomChannel(
            name: String,
            category: String,
            url: String,
            referer: String?
        ): Boolean {
            if (!WebRemoteServer.isSafeExternalStreamUrl(url)) {
                return false
            }
            val channel = Channel(
                name = name,
                category = category,
                url = url,
                referer = referer
            )
            val saved = preferencesManager.addCustomChannel(channel)
            if (saved) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    val updated = rawAllChannels.toMutableList()
                    if (updated.none { it.url == channel.url }) {
                        updated.add(channel)
                        rawAllChannels = updated
                    }
                    rebuildVisibleChannelsAndCategories()
                    refreshActiveAndBrowsingLists()
                    showBannerMessage(
                        message = "+ ${channel.name}",
                        isError = false,
                        autoHideMs = bannerAutoHideMs()
                    )
                }
            }
            return saved
        }

        override fun onAddCustomM3u(url: String): Boolean {
            if (!WebRemoteServer.isSafeExternalStreamUrl(url)) {
                return false
            }
            val added = preferencesManager.addCustomM3uUrl(url)
            if (added) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    loadPlaylist(isManualRefresh = true)
                }
            }
            return added
        }

        override fun onToggleFavoriteByUrl(url: String): Boolean {
            preferencesManager.toggleFavorite(url)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                rebuildVisibleChannelsAndCategories()
                refreshActiveAndBrowsingLists()
            }
            return true
        }

        override fun onUpdateChannelOrder(
            pinnedUrls: List<String>?,
            customOrder: List<String>?,
            favoritesOrder: List<String>?
        ): Boolean {
            if (pinnedUrls != null) preferencesManager.setPinnedChannelUrls(pinnedUrls)
            if (customOrder != null) preferencesManager.setCustomChannelOrder(customOrder)
            if (favoritesOrder != null) preferencesManager.setFavoriteOrder(favoritesOrder)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                rebuildVisibleChannelsAndCategories()
                refreshActiveAndBrowsingLists()
            }
            return true
        }

        override fun onSetVisibility(type: String, target: String, hidden: Boolean): Boolean {
            when (type) {
                "channel" -> preferencesManager.setChannelHidden(target, hidden)
                "category" -> preferencesManager.setCategoryHidden(target, hidden)
                else -> return false
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                rebuildVisibleChannelsAndCategories()
                refreshActiveAndBrowsingLists()
            }
            return true
        }

        override fun onExportBackupJson(): JSONObject {
            return preferencesManager.exportBackupJson()
        }

        override fun onImportBackupJson(backup: JSONObject): Boolean {
            val prevBufferMode = preferencesManager.getBufferMode()
            val ok = preferencesManager.importBackupJson(backup)
            if (!ok) return false
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                applyAccentTheme()
                applySurfaceTheme()
                applyOverscanMargins()
                applyTextSizeScale(preferencesManager.isLargeTextEnabled())
                applyNightDimmer(preferencesManager.getNightDimmerPercent())
                applyWarmFilter(preferencesManager.getWarmFilterMode())
                applySubtitleStyle()
                applyStatsVisibility(false)
                applyAspectRatioMode(preferencesManager.getEffectiveAspectRatioMode(currentChannel?.url))
                applyTrackParameters(clearAudioOverride = false)
                applyChannelAudioSettings(currentChannel?.url)
                if (preferencesManager.getBufferMode() != prevBufferMode) {
                    initializePlayer()
                    currentChannel?.let { prepareAndPlay(it, failoverManager.streamUrlIndex) }
                }
                loadPlaylist(isManualRefresh = true)
                showBannerMessage(
                    message = getString(R.string.msg_backup_restored),
                    isError = false,
                    autoHideMs = bannerAutoHideMs()
                )
            }
            return true
        }

        override fun onVoiceQuery(query: String, lang: String): JSONObject {
            return handleVoiceQuery(query, lang)
        }

        override fun onKeyboardInput(text: String, submit: Boolean): JSONObject {
            val hasOpenInput = MenuDialogs.getActiveInputEditText() != null
            if (hasOpenInput) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    MenuDialogs.applyRemoteKeyboardInput(text, submit)
                }
                return JSONObject()
                    .put("ok", true)
                    .put("mode", "input")
                    .put("message", if (submit) "ტექსტი გაიგზავნა TV-ის ველში" else "იწერება TV-ის ველში...")
            }
            if (!submit) {
                return JSONObject()
                    .put("ok", true)
                    .put("mode", "standby")
                    .put("message", "დააჭირეთ „გაგზავნა“ არხის ან გადაცემის მოსაძებნად")
            }
            if (text.isBlank()) {
                return JSONObject()
                    .put("ok", false)
                    .put("mode", "empty")
                    .put("message", "ტექსტი ცარიელია")
            }
            val result = handleVoiceQuery(text, "ka-GE")
            return result.put("mode", "search")
        }

        override fun buildEpgNowJson(categoryFilter: String): JSONObject {
            val nowMs = System.currentTimeMillis()
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            val snapshot = visibleChannels
            val livePairs = epgManager.getLivePrograms(snapshot, nowMs)
            val targetBucket = when (categoryFilter) {
                "movies" -> MenuDialogs.ON_NOW_MOVIES
                "docs" -> MenuDialogs.ON_NOW_DOCS
                "sports" -> MenuDialogs.ON_NOW_SPORTS
                else -> 0
            }
            val items = JSONArray()
            for ((ch, prog) in livePairs) {
                if (targetBucket != 0 && MenuDialogs.classifyOnNowBucket(ch, prog) != targetBucket) {
                    continue
                }
                val dur = (prog.endMs - prog.startMs).coerceAtLeast(1L)
                val elapsed = (nowMs - prog.startMs).coerceIn(0L, dur)
                val progress = ((elapsed * 100L) / dur).toInt()
                items.put(
                    JSONObject()
                        .put("channelName", ch.name)
                        .put("channelNumber", ch.number)
                        .put("category", ch.category)
                        .put("url", ch.url)
                        .put("epgId", ch.epgId.orEmpty())
                        .put("title", prog.title)
                        .put("desc", prog.description)
                        .put("start", fmt.format(Date(prog.startMs)))
                        .put("end", fmt.format(Date(prog.endMs)))
                        .put("startMs", prog.startMs)
                        .put("endMs", prog.endMs)
                        .put("progress", progress)
                )
            }
            return JSONObject()
                .put("ok", true)
                .put("category", categoryFilter)
                .put("count", items.length())
                .put("items", items)
        }

        override fun buildEpgChannelJson(channelIdOrUrl: String): JSONObject {
            val nowMs = System.currentTimeMillis()
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            val snapshot = visibleChannels
            val channel = snapshot.firstOrNull {
                it.url == channelIdOrUrl ||
                    it.epgId.equals(channelIdOrUrl, ignoreCase = true) ||
                    it.name.equals(channelIdOrUrl, ignoreCase = true)
            } ?: masterNumberedChannels.firstOrNull {
                it.url == channelIdOrUrl ||
                    it.epgId.equals(channelIdOrUrl, ignoreCase = true) ||
                    it.name.equals(channelIdOrUrl, ignoreCase = true)
            }
            val epgKey = channel?.epgId ?: channelIdOrUrl
            val entries = epgManager.getChannelSchedule48h(
                epgId = epgKey,
                todayLabel = "დღეს",
                tomorrowLabel = "ხვალ",
                nowMs = nowMs,
                channelName = channel?.name
            )
            val programsArr = JSONArray()
            var currentDayLabel = "დღეს"
            for (entry in entries) {
                if (entry.isHeader) {
                    currentDayLabel = entry.headerTitle
                    continue
                }
                val prog = entry.program ?: continue
                val dur = (prog.endMs - prog.startMs).coerceAtLeast(1L)
                val elapsed = (nowMs - prog.startMs).coerceIn(0L, dur)
                val progress = if (entry.isLive) ((elapsed * 100L) / dur).toInt() else 0
                programsArr.put(
                    JSONObject()
                        .put("title", prog.title)
                        .put("desc", prog.description)
                        .put("start", fmt.format(Date(prog.startMs)))
                        .put("end", fmt.format(Date(prog.endMs)))
                        .put("startMs", prog.startMs)
                        .put("endMs", prog.endMs)
                        .put("dateLabel", currentDayLabel)
                        .put("isLive", entry.isLive)
                        .put("progress", progress)
                )
            }
            return JSONObject()
                .put("ok", true)
                .put("channelName", channel?.name.orEmpty())
                .put("channelUrl", channel?.url.orEmpty())
                .put("category", channel?.category.orEmpty())
                .put("programs", programsArr)
        }

        override fun buildPlaylistsJson(): JSONObject {
            return playlistProfileManager.toSafeJsonObject()
        }

        override fun onAddPlaylistProfile(
            name: String,
            type: String,
            url: String,
            username: String,
            password: String
        ): JSONObject {
            val added = when (type) {
                PlaylistProfileManager.TYPE_XTREAM ->
                    playlistProfileManager.addXtreamProfile(name, url, username, password)
                else ->
                    playlistProfileManager.addM3uProfile(name, url)
            } ?: return JSONObject()
                .put("ok", false)
                .put("message", "პროფილის დამატება ვერ მოხერხდა — შეამოწმეთ მონაცემები")

            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                loadPlaylist(isManualRefresh = true)
            }
            return playlistProfileManager.toSafeJsonObject()
                .put("message", "დაემატა: ${added.name} — სია ახლდება")
        }

        override fun onPlaylistAction(id: String, action: String): JSONObject {
            when (action) {
                "activate" -> {
                    val target = if (id == "all") PlaylistProfileManager.ACTIVE_ALL else id
                    playlistProfileManager.setActiveProfileId(target)
                }
                "toggle" -> {
                    if (!playlistProfileManager.toggleProfileEnabled(id)) {
                        return JSONObject().put("ok", false).put("message", "პროფილი ვერ მოიძებნა")
                    }
                }
                "delete" -> {
                    if (!playlistProfileManager.deleteProfile(id)) {
                        return JSONObject().put("ok", false).put("message", "პროფილი ვერ მოიძებნა")
                    }
                }
                else -> return JSONObject().put("ok", false).put("message", "უცნობი მოქმედება")
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                loadPlaylist(isManualRefresh = true)
            }
            return playlistProfileManager.toSafeJsonObject()
                .put("message", "პლეილისტი განახლდა")
        }

        override fun buildVodQueueJson(): JSONObject {
            return vodQueueManager.toJsonObject()
        }

        override fun onAddVodQueueItem(
            url: String,
            title: String?,
            subtitleFileName: String?,
            subtitleDisplayName: String?,
            playNow: Boolean
        ): JSONObject {
            if (!WebRemoteServer.isSafeExternalStreamUrl(url)) {
                return JSONObject().put("ok", false).put("message", "არასწორი ან დაბლოკილი URL")
            }
            if (playNow) {
                onCastStreamUrl(url, title, subtitleFileName, subtitleDisplayName)
                return vodQueueManager.toJsonObject().put("message", "გაეშვა TV-ზე")
            }
            val added = vodQueueManager.addItem(url, title, subtitleFileName, subtitleDisplayName)
                ?: return JSONObject()
                    .put("ok", false)
                    .put("message", "VOD რიგი სავსეა (მაქს. 20) ან URL არასწორია")
            return vodQueueManager.toJsonObject().put("message", "დაემატა რიგში: ${added.title}")
        }

        override fun onDeleteVodQueueItem(id: String?): JSONObject {
            if (id.isNullOrBlank() || id == "all") {
                vodQueueManager.clear()
            } else {
                vodQueueManager.removeItem(id)
            }
            return vodQueueManager.toJsonObject()
        }

        override fun onUploadSubtitleSrt(
            fileName: String,
            contentBytes: ByteArray,
            attachCurrent: Boolean
        ): JSONObject {
            val saved = vodQueueManager.saveUploadedSubtitleSrt(fileName, contentBytes)
                ?: return JSONObject()
                    .put("ok", false)
                    .put("message", "არასწორი .srt ფაილი (მხოლოდ UTF-8 .srt, მაქს. 512 KB)")
            val (safeFileName, displayName) = saved
            val resolvedFile = vodQueueManager.resolveSubtitleFile(safeFileName)
            if (attachCurrent && resolvedFile != null) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    attachSubtitleToCurrentPlayback(resolvedFile, displayName)
                }
            }
            return JSONObject()
                .put("ok", true)
                .put("fileName", safeFileName)
                .put("displayName", displayName)
                .put("attached", attachCurrent && resolvedFile != null)
                .put(
                    "message",
                    if (attachCurrent) getString(R.string.msg_subtitle_attached, displayName)
                    else "სუბტიტრი აიტვირთა: $displayName"
                )
        }

        override fun onAdjustSubtitleOffset(deltaMs: Int?, offsetMs: Int?, reset: Boolean): JSONObject {
            val rawFile = activeRawSubtitleFile
            if (rawFile == null || !rawFile.exists()) {
                return JSONObject()
                    .put("ok", false)
                    .put("offsetMs", 0)
                    .put("label", SubtitleSyncHelper.formatOffsetSeconds(0))
                    .put("message", "აქტიური .srt სუბტიტრი არ არის")
            }
            val next = when {
                reset -> 0
                offsetMs != null -> SubtitleSyncHelper.clampOffsetMs(offsetMs)
                deltaMs != null -> SubtitleSyncHelper.clampOffsetMs(activeSubtitleOffsetMs + deltaMs)
                else -> activeSubtitleOffsetMs
            }
            val label = SubtitleSyncHelper.formatOffsetSeconds(next)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                applySubtitleSyncOffset(next, showBanner = false)
            }
            return JSONObject()
                .put("ok", true)
                .put("offsetMs", next)
                .put("label", label)
                .put("message", "${getString(R.string.sub_sync_title)}: $label")
        }

        override fun getLastCrashReport(): String? {
            return CrashLogManager.readLastCrash(this@MainActivity)
                ?: CrashGuard.getLastCrash(this@MainActivity)
        }

        override fun buildUpdateStatusJson(): JSONObject {
            val latest = latestAvailableUpdate
            return JSONObject()
                .put("ok", true)
                .put("currentVersion", BuildConfig.VERSION_NAME)
                .put("currentVersionCode", BuildConfig.VERSION_CODE)
                .put("updateAvailable", latest != null)
                .put("latestVersion", latest?.versionName ?: BuildConfig.VERSION_NAME)
                .put("latestVersionCode", latest?.versionCode ?: BuildConfig.VERSION_CODE)
                .put("notes", latest?.notes.orEmpty())
                .put("downloadState", updateDownloadState)
                .put("progress", updateDownloadProgress)
        }

        override fun onTriggerAppUpdateInstall(): JSONObject {
            val latest = latestAvailableUpdate ?: return JSONObject()
                .put("ok", false)
                .put("message", getString(R.string.update_up_to_date, "v${BuildConfig.VERSION_NAME}"))
            if (updateDownloadState == "downloading") {
                return JSONObject()
                    .put("ok", true)
                    .put("message", getString(R.string.update_downloading, updateDownloadProgress))
            }
            startDirectUpdateDownloadAndInstall(latest)
            return JSONObject()
                .put("ok", true)
                .put("message", getString(R.string.update_downloading, 0))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Stage 1: Switch from Theme.CurlyPlay.Splash to main theme right before super.onCreate
        setTheme(R.style.Theme_CurlyPlay)
        super.onCreate(savedInstanceState)
        CrashGuard.install(this)
        CrashLogManager.install(this)
        setContentView(R.layout.activity_main)

        deviceProfile = DeviceProfile.detect(this)
        MenuDialogs.setDeviceProfile(deviceProfile)
        preferencesManager = PreferencesManager(this)
        epgManager = EpgManager(cacheDir)
        uiSoundEngine = UiSoundEngine(
            context = this,
            isStartupChimeEnabled = { preferencesManager.isStartupChimeEnabled() },
            isUiSoundsEnabled = { preferencesManager.isUiSoundsEnabled() }
        )
        TvFocusAnimator.onFocusTick = { uiSoundEngine.playFocusTick() }
        TvFocusAnimator.onSelectSound = { uiSoundEngine.playSelect() }
        TvFocusAnimator.onBackSound = { uiSoundEngine.playBack() }

        playlistProfileManager = PlaylistProfileManager(preferencesManager)
        vodQueueManager = VodQueueManager(this)
        recentChannelsManager = RecentChannelsManager(preferencesManager)
        watchStatsManager = WatchStatsManager(preferencesManager)
        vodResumeManager = VodResumeManager(preferencesManager)
        logoLoader = LogoLoader(this, deviceProfile)
        memoryHygieneManager = MemoryHygieneManager(this, logoLoader, epgManager)
        updateManager = UpdateManager(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        failoverManager = FailoverManager(
            mainHandler = mainHandler,
            onSwitchToBackupUrl = { channel, _, url ->
                if (!isFinishing && !isDestroyed && !wasPausedByLifecycle && currentChannel?.url == channel.url) {
                    retryCount = 0
                    silentReconnectAttempts = 0
                    isRetryPending = false
                    stallReconnectAttempted = false
                    updateBackupSourcePill()
                    // Silent failover without black-screen fade veil
                    prepareUrl(channel, url, isRecovery = true)
                }
            },
            onNoBackupAvailable = {}
        )

        freezeWatchdog = FreezeWatchdog(
            mainHandler = mainHandler,
            getPlayer = { exoPlayer },
            isEligibleForCheck = {
                !isFinishing && !isDestroyed && !wasPausedByLifecycle &&
                    !networkWatchdog.isOffline() && !isAmbientMode && !isUserSeeking &&
                    currentChannel != null
            },
            onVideoFrozen = { attempt ->
                if (!isFinishing && !isDestroyed && !wasPausedByLifecycle) {
                    handleVideoFreezeRecovery(attempt)
                }
            }
        )

        networkWatchdog = NetworkWatchdog(
            context = this,
            mainHandler = mainHandler,
            onNetworkLost = {
                if (!isFinishing && !isDestroyed) {
                    failoverManager.cancelBufferingMonitor()
                    cancelStallWatchdog()
                    mainHandler.removeCallbacks(silentReconnectRunnable)
                    mainHandler.removeCallbacks(midPlaybackStallRunnable)
                    mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
                    mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
                    mainHandler.removeCallbacks(sustainedStallCheckRunnable)
                    autoStallGuard.cancelActiveBuffering()
                    mainHandler.removeCallbacks(retryPlaybackRunnable)
                    isRetryPending = false
                    if (!isIntroVisible && !isFastSplashVisible) {
                        showOfflineOverlay()
                    }
                }
            },
            onNetworkRecovered = {
                if (isFinishing || isDestroyed) return@NetworkWatchdog
                if (isOfflineOverlayShown) {
                    showOfflineRecoveredAndHide()
                } else {
                    hideOfflineOverlay(immediate = true)
                }
                if (wasPausedByLifecycle) return@NetworkWatchdog
                if (rawAllChannels.size <= 1) {
                    loadPlaylist(isManualRefresh = false)
                } else {
                    currentChannel?.let { ch ->
                        retryCount = 0
                        silentReconnectAttempts = 0
                        stallReconnectAttempted = false
                        hasTerminalPlaybackError = false
                        prepareAndPlay(ch, failoverManager.streamUrlIndex, isRecovery = true)
                    }
                    if (::epgManager.isInitialized && epgManager.isStale()) {
                        epgRetryAttempt = 0
                        loadEpgInBackground(
                            epgUrls = activeEpgUrls.ifEmpty { EpgManager.DEFAULT_EPG_MIRRORS },
                            forceNetwork = false,
                            notifyUser = false
                        )
                    }
                }
            }
        )

        bindViews()
        listOf(
            drawerLeftPane,
            drawerRightPane,
            drawerEpgPreviewCard,
            recentStripOverlay,
            dvrOverlay,
            timeshiftOverlay,
            avSyncOverlay,
            channelBanner,
            layoutOfflineOverlay,
            layoutUnavailableOverlay,
            layoutUpdateBanner
        ).forEach { panel ->
            panel.outlineProvider = ViewOutlineProvider.BACKGROUND
            panel.clipToOutline = true
        }
        setupOfflineAndUpdateOverlays()
        MenuDialogs.onDialogShortcutKey = { surface, dialog, keyCode, event ->
            handleDialogShortcutKey(surface, dialog, keyCode, event)
        }
        setupDrawerLists()
        setupRecentStrip()
        setupKeyInputHandler()
        setupDvrControls()
        setupTouchControls()
        setupTimeshiftControls()
        setupBackHandling()
        hideSystemBars()
        applyOverscanMargins()
        applySurfaceTheme()
        applyAccentTheme()
        applyTextSizeScale(preferencesManager.isLargeTextEnabled())
        applyNightDimmer(preferencesManager.getNightDimmerPercent())
        applyWarmFilter(preferencesManager.getWarmFilterMode())
        applyStatsVisibility(false)

        // Stage 1 finish: pixel-aligned animated splash + synthesized startup chime
        startFastSplashIfColdStart(savedInstanceState)

        // Stage 2: Priority ExoPlayer init + playlist load & startup channel tune
        initializePlayer()
        freezeWatchdog.start()
        networkWatchdog.start()
        loadPlaylist(isManualRefresh = false)

        // Stage 3 fallback ceiling: guarantees EPG, WebRemote/mDNS, health-status & updater
        // start even if initial channel is offline or slow, while never stalling cold start.
        mainHandler.postDelayed(deferredStage3Runnable, STAGE3_FALLBACK_DELAY_MS)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        if (::freezeWatchdog.isInitialized) {
            freezeWatchdog.start()
        }
        if (wasPausedByLifecycle) {
            wasPausedByLifecycle = false
            val channel = currentChannel
            val player = exoPlayer
            if (channel != null && player != null && !hasTerminalPlaybackError && !networkWatchdog.isOffline()) {
                if (player.playbackState == Player.STATE_IDLE) {
                    val resumeUrl = failoverManager.currentStreamUrl ?: channel.url
                    prepareUrl(channel, resumeUrl, isRecovery = true)
                } else {
                    player.playWhenReady = true
                    player.play()
                }
                updateKeepScreenOn(true)
            }
        }
        if (isAmbientMode) {
            updateAmbientMetadata()
            mainHandler.removeCallbacks(ambientShiftRunnable)
            mainHandler.postDelayed(ambientShiftRunnable, AMBIENT_SHIFT_INTERVAL_MS)
        }
        if (stage3Initialized) {
            schedulePeriodicEpgRefresh()
            schedulePeriodicPlaylistHealthSync()
        } else {
            mainHandler.removeCallbacks(deferredStage3Runnable)
            mainHandler.postDelayed(deferredStage3Runnable, STAGE3_POST_FRAME_DELAY_MS)
        }
        handlePendingUpdateResumeIfNeeded()
    }

    override fun onPause() {
        super.onPause()
        wasPausedByLifecycle = true
        if (::watchStatsManager.isInitialized) watchStatsManager.onPlaybackPausedOrStopped()
        if (::freezeWatchdog.isInitialized) freezeWatchdog.stop()
        cancelIdleScreensaverTimer()
        saveActiveVodProgressIfNeeded()
        hideRecentStrip()
        hideTimeshiftOverlay()
        cancelPendingZap()
        if (::drawerController.isInitialized) drawerController.cancelPendingCategoryFocusSwitch()
        if (::keyInputHandler.isInitialized) keyInputHandler.clearNumberEntry()
        failoverManager.cancelBufferingMonitor()
        mainHandler.removeCallbacks(clearUserSeekingRunnable)
        isUserSeeking = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        mainHandler.removeCallbacks(stallWatchdogRunnable)
        mainHandler.removeCallbacks(silentReconnectRunnable)
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
        mainHandler.removeCallbacks(periodicPlaylistHealthSyncRunnable)
        mainHandler.removeCallbacks(epgRetryRunnable)
        mainHandler.removeCallbacks(epgPeriodicRefreshRunnable)
        mainHandler.removeCallbacks(deferredStage3Runnable)
        mainHandler.removeCallbacks(hideVodResumePillRunnable)
        mainHandler.removeCallbacks(switchFadeFallbackRunnable)
        mainHandler.removeCallbacks(sustainedStallCheckRunnable)
        mainHandler.removeCallbacks(showTopLoaderDelayedRunnable)
        mainHandler.removeCallbacks(statsTickRunnable)
        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        mainHandler.removeCallbacks(timeshiftProgressTickRunnable)
        mainHandler.removeCallbacks(ambientShiftRunnable)
        mainHandler.removeCallbacks(fastSplashDismissRunnable)
        mainHandler.removeCallbacks(hideTouchAdjustPillRunnable)
        mainHandler.removeCallbacks(hideOfflineRecoveredRunnable)
        mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
        if (::pillTouchAdjust.isInitialized) pillTouchAdjust.visibility = View.GONE
        splashBeamAnimator?.cancel()
        splashBeamAnimator = null
        offlineShimmerAnimator?.cancel()
        offlineShimmerAnimator = null
        if (::signalPulseView.isInitialized) signalPulseView.stopPulse()
        fastSplashOverlay.animate().cancel()
        fastSplashOverlay.visibility = View.GONE
        fastSplashOverlay.scaleX = 1f
        fastSplashOverlay.scaleY = 1f
        isFastSplashVisible = false
        ambientContent.animate().cancel()
        eqAmbientWave.stop()
        releaseIntroSound()
        isRetryPending = false
        isPlayerPlayingSnapshot = false
        playbackStateSnapshot = "paused"
        setTopLoaderActive(false)
        dissolveSwitchFadeVeil(immediate = true)
        exoPlayer?.let { player ->
            player.playWhenReady = false
            player.pause()
        }
        updateKeepScreenOn(false)
    }

    override fun onDestroy() {
        if (::watchStatsManager.isInitialized) watchStatsManager.onPlaybackPausedOrStopped()
        if (::freezeWatchdog.isInitialized) freezeWatchdog.stop()
        TvFocusAnimator.onFocusTick = null
        TvFocusAnimator.onSelectSound = null
        TvFocusAnimator.onBackSound = null
        if (::uiSoundEngine.isInitialized) uiSoundEngine.release()
        splashBeamAnimator?.cancel()
        splashBeamAnimator = null
        offlineShimmerAnimator?.cancel()
        offlineShimmerAnimator = null
        if (::signalPulseView.isInitialized) signalPulseView.stopPulse()
        if (::layoutUpdateBanner.isInitialized) layoutUpdateBanner.animate().cancel()
        if (::layoutOfflineOverlay.isInitialized) layoutOfflineOverlay.animate().cancel()
        if (::layoutUnavailableOverlay.isInitialized) layoutUnavailableOverlay.animate().cancel()
        MenuDialogs.onDialogShortcutKey = null
        MenuDialogs.dismissAllDialogs()
        settingsHubController?.dismiss()
        settingsHubController = null
        saveActiveVodProgressIfNeeded()
        mainHandler.removeCallbacksAndMessages(null)
        if (::keyInputHandler.isInitialized) keyInputHandler.release()
        if (::drawerController.isInitialized) drawerController.release()
        networkWatchdog.stop()
        failoverManager.clear()
        releaseIntroSound()
        introOverlay.stopAnimations()
        eqAmbientWave.stop()
        mdnsAdvertiser?.stop()
        mdnsAdvertiser = null
        webRemoteServer?.stop()
        webRemoteServer = null
        releaseAudioBoost()
        nightAudioController.release()
        networkExecutor.shutdownNow()
        backgroundExecutor.shutdownNow()
        logoLoader.shutdown()
        releasePlayer()
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::memoryHygieneManager.isInitialized) {
            memoryHygieneManager.handleTrimMemory(level)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        if (::memoryHygieneManager.isInitialized) {
            memoryHygieneManager.handleLowMemory()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        vSwitchFadeVeil = findViewById(R.id.vSwitchFadeVeil)
        nightDimmerOverlay = findViewById(R.id.nightDimmerOverlay)
        warmFilterOverlay = findViewById(R.id.warmFilterOverlay)
        drawerScrim = findViewById(R.id.drawerScrim)
        bottomScrim = findViewById(R.id.bottomScrim)
        topSlimLoader = findViewById(R.id.topSlimLoader)
        hudOverscanContainer = findViewById(R.id.hudOverscanContainer)
        ambientOverlay = findViewById(R.id.ambientOverlay)
        ambientContent = findViewById(R.id.ambientContent)
        tvAmbientClock = findViewById(R.id.tvAmbientClock)
        tvAmbientChannel = findViewById(R.id.tvAmbientChannel)
        tvAmbientEpg = findViewById(R.id.tvAmbientEpg)
        eqAmbientWave = findViewById(R.id.eqAmbientWave)
        tvStatsOverlay = findViewById(R.id.tvStatsOverlay)
        pillBackupSource = findViewById(R.id.pillBackupSource)
        layoutUpdateBanner = findViewById(R.id.layoutUpdateBanner)
        tvUpdateBannerText = findViewById(R.id.tvUpdateBannerText)
        btnUpdateBannerNow = findViewById(R.id.btnUpdateBannerNow)
        btnUpdateBannerLater = findViewById(R.id.btnUpdateBannerLater)
        layoutOfflineOverlay = findViewById(R.id.layoutOfflineOverlay)
        signalPulseView = findViewById(R.id.signalPulseView)
        tvOfflineTitle = findViewById(R.id.tvOfflineTitle)
        tvOfflineSubtitle = findViewById(R.id.tvOfflineSubtitle)
        offlineShimmerTrack = findViewById(R.id.offlineShimmerTrack)
        vOfflineShimmerBeam = findViewById(R.id.vOfflineShimmerBeam)
        btnOfflineRetry = findViewById(R.id.btnOfflineRetry)
        layoutUnavailableOverlay = findViewById(R.id.layoutUnavailableOverlay)
        tvUnavailableTitle = findViewById(R.id.tvUnavailableTitle)
        tvUnavailableChannel = findViewById(R.id.tvUnavailableChannel)
        btnUnavailableNext = findViewById(R.id.btnUnavailableNext)
        btnUnavailableRetry = findViewById(R.id.btnUnavailableRetry)
        pillVodResume = findViewById(R.id.pillVodResume)
        tvVodResumePill = findViewById(R.id.tvVodResumePill)
        pillTouchAdjust = findViewById(R.id.pillTouchAdjust)

        drawerContainer = findViewById(R.id.drawerContainer)
        drawerLeftPane = findViewById(R.id.drawerLeftPane)
        drawerRightPane = findViewById(R.id.drawerRightPane)
        drawerHeaderLeft = findViewById(R.id.drawerHeaderLeft)
        drawerHeaderRight = findViewById(R.id.drawerHeaderRight)
        tvDrawerTotalCount = findViewById(R.id.tvDrawerTotalCount)
        rvCategories = findViewById(R.id.rvCategories)
        btnDrawerRefresh = findViewById(R.id.btnDrawerRefresh)
        btnDrawerSettings = findViewById(R.id.btnDrawerSettings)
        tvDrawerRefreshLabel = findViewById(R.id.tvDrawerRefreshLabel)
        tvDrawerSettingsLabel = findViewById(R.id.tvDrawerSettingsLabel)
        rvChannels = findViewById(R.id.rvChannels)
        tvCategoryHeader = findViewById(R.id.tvCategoryHeader)
        tvCategoryCountPill = findViewById(R.id.tvCategoryCountPill)
        tvReorderBanner = findViewById(R.id.tvReorderBanner)
        tvEmptyChannels = findViewById(R.id.tvEmptyChannels)
        drawerEpgPreviewCard = findViewById(R.id.drawerEpgPreviewCard)
        tvPreviewEpgTime = findViewById(R.id.tvPreviewEpgTime)
        tvPreviewEpgChannel = findViewById(R.id.tvPreviewEpgChannel)
        tvPreviewEpgTitle = findViewById(R.id.tvPreviewEpgTitle)
        pbPreviewEpgProgress = findViewById(R.id.pbPreviewEpgProgress)
        tvPreviewEpgDesc = findViewById(R.id.tvPreviewEpgDesc)
        tvPreviewEpgNext = findViewById(R.id.tvPreviewEpgNext)

        channelBanner = findViewById(R.id.channelBanner)
        bannerChannelHeader = findViewById(R.id.bannerChannelHeader)
        bannerMetaRow = findViewById(R.id.bannerMetaRow)
        ivBannerLogo = findViewById(R.id.ivBannerLogo)
        tvBannerNumber = findViewById(R.id.tvBannerNumber)
        tvBannerNumberPill = findViewById(R.id.tvBannerNumberPill)
        tvBannerName = findViewById(R.id.tvBannerName)
        ivBannerFavorite = findViewById(R.id.ivBannerFavorite)
        tvBannerClock = findViewById(R.id.tvBannerClock)
        pillBannerLive = findViewById(R.id.pillBannerLive)
        ivBannerLiveDot = findViewById(R.id.ivBannerLiveDot)
        tvBannerLiveText = findViewById(R.id.tvBannerLiveText)
        tvBannerCategory = findViewById(R.id.tvBannerCategory)
        tvBannerResolution = findViewById(R.id.tvBannerResolution)
        tvBannerAudio = findViewById(R.id.tvBannerAudio)
        tvBannerBoost = findViewById(R.id.tvBannerBoost)
        epgContainer = findViewById(R.id.epgContainer)
        tvEpgNow = findViewById(R.id.tvEpgNow)
        pbEpgProgress = findViewById(R.id.pbEpgProgress)
        tvEpgNext = findViewById(R.id.tvEpgNext)
        tvBannerMessage = findViewById(R.id.tvBannerMessage)

        dvrOverlay = findViewById(R.id.dvrOverlay)
        tvDvrChannel = findViewById(R.id.tvDvrChannel)
        tvDvrMeta = findViewById(R.id.tvDvrMeta)
        tvDvrStatus = findViewById(R.id.tvDvrStatus)
        dvrSeekRow = findViewById(R.id.dvrSeekRow)
        pbDvrSeek = findViewById(R.id.pbDvrSeek)
        tvDvrTime = findViewById(R.id.tvDvrTime)
        btnQuickRestartVod = findViewById(R.id.btnQuickRestartVod)
        btnDvrRew60 = findViewById(R.id.btnDvrRew60)
        btnDvrRew10 = findViewById(R.id.btnDvrRew10)
        btnDvrPlayPause = findViewById(R.id.btnDvrPlayPause)
        ivDvrPlayPause = findViewById(R.id.ivDvrPlayPause)
        tvDvrPlayPause = findViewById(R.id.tvDvrPlayPause)
        btnDvrFwd10 = findViewById(R.id.btnDvrFwd10)
        btnDvrLive = findViewById(R.id.btnDvrLive)

        btnQuickTouchMenu = findViewById(R.id.btnQuickTouchMenu)
        btnQuickRecall = findViewById(R.id.btnQuickRecall)
        btnQuickEpg = findViewById(R.id.btnQuickEpg)
        btnQuickQualityAudio = findViewById(R.id.btnQuickQualityAudio)
        tvQuickQualityAudioValue = findViewById(R.id.tvQuickQualityAudioValue)
        btnQuickAspect = findViewById(R.id.btnQuickAspect)
        tvQuickAspectValue = findViewById(R.id.tvQuickAspectValue)
        btnQuickSubSync = findViewById(R.id.btnQuickSubSync)
        tvQuickSubSyncValue = findViewById(R.id.tvQuickSubSyncValue)
        btnQuickSettings = findViewById(R.id.btnQuickSettings)

        recentStripOverlay = findViewById(R.id.recentStripOverlay)
        rvRecentStrip = findViewById(R.id.rvRecentStrip)

        timeshiftOverlay = findViewById(R.id.timeshiftOverlay)
        tvTimeshiftTitle = findViewById(R.id.tvTimeshiftTitle)
        tvTimeshiftStepBadge = findViewById(R.id.tvTimeshiftStepBadge)
        tvTimeshiftTime = findViewById(R.id.tvTimeshiftTime)
        pbTimeshiftSeek = findViewById(R.id.pbTimeshiftSeek)
        btnSeekBack5m = findViewById(R.id.btnSeekBack5m)
        btnSeekBack1m = findViewById(R.id.btnSeekBack1m)
        btnSeekBack10s = findViewById(R.id.btnSeekBack10s)
        btnSeekPlayPause = findViewById(R.id.btnSeekPlayPause)
        ivSeekPlayPause = findViewById(R.id.ivSeekPlayPause)
        tvSeekPlayPause = findViewById(R.id.tvSeekPlayPause)
        btnSeekFwd10s = findViewById(R.id.btnSeekFwd10s)
        btnSeekFwd1m = findViewById(R.id.btnSeekFwd1m)
        btnSeekFwd5m = findViewById(R.id.btnSeekFwd5m)
        btnSeekReturnLive = findViewById(R.id.btnSeekReturnLive)

        avSyncOverlay = findViewById(R.id.avSyncOverlay)
        tvAvSyncTitle = findViewById(R.id.tvAvSyncTitle)
        tvAvSyncChannel = findViewById(R.id.tvAvSyncChannel)
        btnAvSyncMinus = findViewById(R.id.btnAvSyncMinus)
        tvAvSyncValue = findViewById(R.id.tvAvSyncValue)
        btnAvSyncPlus = findViewById(R.id.btnAvSyncPlus)
        btnAvSyncReset = findViewById(R.id.btnAvSyncReset)

        tvNumberEntry = findViewById(R.id.tvNumberEntry)
        fastSplashOverlay = findViewById(R.id.fastSplashOverlay)
        fastSplashContent = findViewById(R.id.fastSplashContent)
        ivSplashLogo = findViewById(R.id.ivSplashLogo)
        splashWordmarkGroup = findViewById(R.id.splashWordmarkGroup)
        tvSplashWordmark = findViewById(R.id.tvSplashWordmark)
        splashBeamTrack = findViewById(R.id.splashBeamTrack)
        vSplashBeam = findViewById(R.id.vSplashBeam)
        introOverlay = findViewById(R.id.introOverlay)
    }

    private fun setupDrawerLists() {
        categoryAdapter = CategoryAdapter(
            onCategoryFocused = { item, pos ->
                drawerController.onCategoryItemFocused(pos)
                if (!drawerController.isActionCategory(item.type) &&
                    drawerController.browsingCategoryKey != item.key
                ) {
                    drawerController.scheduleDebouncedCategoryFocus(item.key)
                }
            },
            onCategoryClicked = { item ->
                drawerController.cancelPendingCategoryFocusSwitch()
                when (item.type) {
                    CategoryType.SEARCH -> openSearchDialog()
                    CategoryType.ON_NOW -> {
                        closeDrawer()
                        openOnNowDialog()
                    }
                    CategoryType.GUIDE -> openEpgGridDialog()
                    CategoryType.REFRESH -> loadPlaylist(isManualRefresh = true)
                    CategoryType.SETTINGS -> openSettingsDialog()
                    else -> {
                        if (drawerController.browsingCategoryKey != item.key) {
                            drawerController.selectBrowsingCategory(item.key)
                        }
                        drawerController.moveFocusToChannelsColumn()
                    }
                }
            }
        )

        channelAdapter = ChannelAdapter(
            logoLoader = logoLoader,
            epgManager = epgManager,
            onChannelClick = { channel, _ ->
                if (drawerController.reorderingChannelUrl != null) {
                    drawerController.exitReorderMode(showSavedMsg = true)
                } else if (drawerController.browsingCategoryKey == DrawerController.KEY_CONTINUE_WATCHING) {
                    closeDrawer()
                    val matched = visibleChannels.firstOrNull { it.url == channel.url }
                        ?: rawAllChannels.firstOrNull { it.url == channel.url }
                    if (matched != null) {
                        playChannel(matched, recordPrevious = true, showBanner = true)
                    } else {
                        playCastStream(channel.url, channel.name)
                    }
                } else {
                    drawerController.activeCategoryKey = drawerController.browsingCategoryKey
                    drawerController.currentPlaybackList =
                        drawerController.getChannelsForCategory(drawerController.activeCategoryKey)
                            .ifEmpty { visibleChannels }
                    closeDrawer()
                    playChannel(channel, recordPrevious = true, showBanner = true)
                }
            },
            onChannelLongClick = { channel, position ->
                if (drawerController.reorderingChannelUrl != null) {
                    drawerController.exitReorderMode(showSavedMsg = true)
                } else if (drawerController.browsingCategoryKey == DrawerController.KEY_CONTINUE_WATCHING) {
                    vodResumeManager.removeItem(channel.url)
                    rebuildVisibleChannelsAndCategories()
                    refreshActiveAndBrowsingLists(wasFocusInCategories = !vodResumeManager.hasItems())
                    showBannerMessage(
                        message = getString(R.string.msg_vod_removed),
                        isError = false,
                        autoHideMs = 2_000L
                    )
                } else {
                    showChannelContextMenu(channel, position)
                }
            },
            onChannelFocused = { ch, pos ->
                drawerController.onChannelItemFocused(pos)
                drawerController.scheduleEpgPreview(ch)
            }
        )

        rvCategories.apply {
            layoutManager = SafeLinearLayoutManager(this@MainActivity)
            adapter = categoryAdapter
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(deviceProfile.recyclerViewCacheSize)
        }

        rvChannels.apply {
            layoutManager = SafeLinearLayoutManager(this@MainActivity)
            adapter = channelAdapter
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(deviceProfile.recyclerViewCacheSize.coerceAtLeast(10))
        }

        drawerController = DrawerController(
            context = this,
            mainHandler = mainHandler,
            preferencesManager = preferencesManager,
            vodResumeManager = vodResumeManager,
            healthStatusManager = healthStatusManager,
            epgManager = epgManager,
            watchStatsManager = watchStatsManager,
            drawerContainer = drawerContainer,
            drawerScrim = drawerScrim,
            rvCategories = rvCategories,
            rvChannels = rvChannels,
            tvDrawerTotalCount = tvDrawerTotalCount,
            tvCategoryHeader = tvCategoryHeader,
            tvCategoryCountPill = tvCategoryCountPill,
            tvEmptyChannels = tvEmptyChannels,
            tvReorderBanner = tvReorderBanner,
            btnDrawerRefresh = btnDrawerRefresh,
            btnDrawerSettings = btnDrawerSettings,
            drawerEpgPreviewCard = drawerEpgPreviewCard,
            tvPreviewEpgTime = tvPreviewEpgTime,
            tvPreviewEpgChannel = tvPreviewEpgChannel,
            tvPreviewEpgTitle = tvPreviewEpgTitle,
            pbPreviewEpgProgress = pbPreviewEpgProgress,
            tvPreviewEpgDesc = tvPreviewEpgDesc,
            tvPreviewEpgNext = tvPreviewEpgNext,
            categoryAdapter = categoryAdapter,
            channelAdapter = channelAdapter,
            callbacks = object : DrawerController.Callbacks {
                override fun getRawAllChannels(): List<Channel> = rawAllChannels
                override fun getCurrentChannel(): Channel? = currentChannel
                override fun getCurrentFocusView(): View? = currentFocus
                override fun isActivityAlive(): Boolean = !isFinishing && !isDestroyed
                override fun onBeforeOpenDrawer() {
                    if (watchStatsManager.flushActiveSession()) {
                        rebuildVisibleChannelsAndCategories()
                    }
                    cancelPendingZap()
                    hideRecentStrip()
                    hideTimeshiftOverlay()
                    hideDvrOverlay()
                    hideAvSyncOverlay()
                    if (::keyInputHandler.isInitialized) keyInputHandler.clearNumberEntry()
                    hideBannerImmediate()
                }
                override fun onResetBackPressTimer() {
                    if (::keyInputHandler.isInitialized) keyInputHandler.resetBackPressTimer()
                }
                override fun onShowOrderSavedMessage() {
                    showBannerMessage(
                        message = getString(R.string.msg_order_saved),
                        isError = false,
                        autoHideMs = 2_000L
                    )
                }
                override fun onOpenChannelSchedule(channel: Channel, position: Int) {
                    openChannelScheduleDialog(channel) {
                        if (isDrawerOpen && !isFinishing && !isDestroyed) {
                            drawerController.focusChannelPosition(position)
                        }
                    }
                }
            }
        )

        TvFocusAnimator.attach(btnDrawerRefresh)
        TvFocusAnimator.attach(btnDrawerSettings)
        btnDrawerRefresh.setOnClickListener { loadPlaylist(isManualRefresh = true) }
        btnDrawerSettings.setOnClickListener { openSettingsDialog() }
    }

    private fun setupKeyInputHandler() {
        keyInputHandler = KeyInputHandler(
            mainHandler = mainHandler,
            tvNumberEntry = tvNumberEntry,
            callbacks = object : KeyInputHandler.Callbacks {
                override fun isAmbientMode(): Boolean = isAmbientMode
                override fun exitAmbientModeIfActive(): Boolean = this@MainActivity.exitAmbientModeIfActive()
                override fun isAvSyncVisible(): Boolean = isAvSyncVisible
                override fun hideAvSyncOverlay() = this@MainActivity.hideAvSyncOverlay()
                override fun isRecentStripVisible(): Boolean = isRecentStripVisible
                override fun showRecentStrip(): Boolean = this@MainActivity.showRecentStrip()
                override fun hideRecentStrip() = this@MainActivity.hideRecentStrip()
                override fun scheduleRecentStripAutoHide() = this@MainActivity.scheduleRecentStripAutoHide()
                override fun isTimeshiftVisible(): Boolean = isTimeshiftVisible
                override fun hideTimeshiftOverlay() = this@MainActivity.hideTimeshiftOverlay()
                override fun scheduleTimeshiftAutoHide() = this@MainActivity.scheduleTimeshiftAutoHide()
                override fun isSeekablePlayback(): Boolean = this@MainActivity.isSeekablePlaybackActive()
                override fun isUpdateBannerVisible(): Boolean =
                    ::layoutUpdateBanner.isInitialized &&
                        layoutUpdateBanner.visibility == View.VISIBLE &&
                        !isOfflineOverlayShown &&
                        !MenuDialogs.hasAnyDialogShowing()
                override fun onUpdateBannerMoveFocus(delta: Int) = moveUpdateBannerFocus(delta)
                override fun onUpdateBannerActivateFocused() = activateUpdateBannerFocused()
                override fun hideUpdateBanner() = this@MainActivity.hideUpdateBanner()
                override fun onVolumeStep(delta: Int) =
                    adjustVolume(if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER)
                override fun isDvrVisible(): Boolean = isDvrVisible
                override fun isDvrBottomRowFocused(): Boolean {
                    val f = currentFocus
                    return f === btnQuickTouchMenu ||
                        f === btnQuickRecall ||
                        f === btnQuickEpg ||
                        f === btnQuickQualityAudio ||
                        f === btnQuickAspect ||
                        f === btnQuickSubSync ||
                        f === btnQuickSettings
                }
                override fun hideDvrOverlay() = this@MainActivity.hideDvrOverlay()
                override fun scheduleDvrAutoHide() = this@MainActivity.scheduleDvrAutoHide()
                override fun toggleInfoBanner() = this@MainActivity.toggleInfoBanner()
                override fun isDrawerOpen(): Boolean = this@MainActivity.isDrawerOpen
                override fun isReordering(): Boolean = drawerController.reorderingChannelUrl != null
                override fun hasPendingZap(): Boolean = pendingZapChannel != null
                override fun cancelPendingZap() = this@MainActivity.cancelPendingZap()
                override fun commitPendingZap() = this@MainActivity.commitPendingZap()
                override fun openDrawer() = this@MainActivity.openDrawer()
                override fun closeDrawer() = this@MainActivity.closeDrawer()
                override fun openFavoritesDrawerOrToggle() = this@MainActivity.openFavoritesDrawerOrToggle()
                override fun openEpgGrid() = openEpgGridDialog()
                override fun openOnNow() = openOnNowDialog()
                override fun openSearch() = openSearchDialog()
                override fun openSettings() = openSettingsDialog()
                override fun showQuickControlsBar() =
                    showDvrOverlay(focusPlayPause = false, focusQuickChips = true, fromTouch = false)
                override fun onRecallPreviousChannel() = recallPreviousChannel()
                override fun onColorKeyPressed(colorKeyId: Int) =
                    executeColorKeyAction(preferencesManager.getColorKeyAction(colorKeyId))
                override fun onMediaPlayPause() = togglePlayPause(showBar = !isTimeshiftVisible)
                override fun onMediaPause() {
                    exoPlayer?.let { p ->
                        p.playWhenReady = false
                        p.pause()
                    }
                    showDvrOverlay(focusPlayPause = true, focusQuickChips = false)
                }
                override fun onMediaPlay() {
                    exoPlayer?.let { p ->
                        p.playWhenReady = true
                        p.play()
                    }
                    showDvrOverlay(focusPlayPause = true, focusQuickChips = false)
                }
                override fun onProgressiveSeek(direction: Int, repeatCount: Int) =
                    handleProgressiveSeek(direction, repeatCount)
                override fun onMoveReorderingChannel(delta: Int) = drawerController.moveReorderingChannel(delta)
                override fun onExitReorderMode(showSavedMsg: Boolean) = drawerController.exitReorderMode(showSavedMsg)
                override fun onDrawerDpadRight(): Boolean = drawerController.handleDrawerDpadRight()
                override fun onDrawerDpadLeft(): Boolean = drawerController.handleDrawerDpadLeft()
                override fun onDrawerDpadUp(repeatCount: Int): Boolean =
                    drawerController.handleDrawerDpadUp(repeatCount)
                override fun onDrawerDpadDown(repeatCount: Int): Boolean =
                    drawerController.handleDrawerDpadDown(repeatCount)
                override fun onDrawerPageJump(delta: Int): Boolean = drawerController.pageJumpChannels(delta)
                override fun onSwitchChannel(delta: Int) = switchChannel(delta = delta, immediate = false)
                override fun onTuneChannelNumber(channelNumber: Int) = tuneToChannelNumber(channelNumber)
                override fun onPromptBackExitAgain(windowMs: Long) {
                    showBannerMessage(
                        message = getString(R.string.msg_press_back_again),
                        isError = false,
                        autoHideMs = windowMs
                    )
                }
                override fun onFinishActivity() = finish()
            }
        )
    }

    private fun setupDvrControls() {
        val dvrControls = listOf(
            btnQuickRestartVod, btnDvrRew60, btnDvrRew10, btnDvrPlayPause, btnDvrFwd10, btnDvrLive,
            btnQuickTouchMenu, btnQuickRecall, btnQuickEpg, btnQuickQualityAudio, btnQuickAspect,
            btnQuickSubSync, btnQuickSettings
        )
        for (btn in dvrControls) {
            TvFocusAnimator.attach(btn) { hasFocus ->
                if (hasFocus && isDvrVisible) {
                    scheduleDvrAutoHide()
                }
            }
        }

        btnQuickTouchMenu.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickTouchMenu)
            hideDvrOverlay()
            openDrawer()
        }

        TvFocusAnimator.attach(btnAvSyncMinus)
        TvFocusAnimator.attach(btnAvSyncPlus)
        TvFocusAnimator.attach(btnAvSyncReset)

        btnAvSyncMinus.setOnClickListener {
            TvFocusAnimator.pulse(btnAvSyncMinus)
            if (isSubtitleSyncMode) {
                applySubtitleSyncOffset(activeSubtitleOffsetMs - SubtitleSyncHelper.STEP_MS)
            } else {
                adjustCurrentChannelAvSync(-AvSyncAudioProcessor.STEP_MS)
            }
        }
        btnAvSyncPlus.setOnClickListener {
            TvFocusAnimator.pulse(btnAvSyncPlus)
            if (isSubtitleSyncMode) {
                applySubtitleSyncOffset(activeSubtitleOffsetMs + SubtitleSyncHelper.STEP_MS)
            } else {
                adjustCurrentChannelAvSync(AvSyncAudioProcessor.STEP_MS)
            }
        }
        btnAvSyncReset.setOnClickListener {
            TvFocusAnimator.pulse(btnAvSyncReset)
            if (isSubtitleSyncMode) {
                applySubtitleSyncOffset(0)
            } else {
                adjustCurrentChannelAvSync(0, reset = true)
            }
        }

        btnQuickRecall.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickRecall)
            hideDvrOverlay()
            recallPreviousChannel()
        }

        btnQuickEpg.setOnClickListener {
            hideDvrOverlay()
            openEpgGridDialog()
        }

        btnQuickRestartVod.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickRestartVod)
            restartCurrentVodFromBeginning()
            scheduleDvrAutoHide()
        }

        btnDvrRew60.setOnClickListener {
            TvFocusAnimator.pulse(btnDvrRew60)
            seekRelativeMs(-60_000L)
            scheduleDvrAutoHide()
        }
        btnDvrRew10.setOnClickListener {
            TvFocusAnimator.pulse(btnDvrRew10)
            seekRelativeMs(-10_000L)
            scheduleDvrAutoHide()
        }
        btnDvrPlayPause.setOnClickListener {
            TvFocusAnimator.pulse(btnDvrPlayPause)
            togglePlayPause(showBar = true)
        }
        btnDvrFwd10.setOnClickListener {
            TvFocusAnimator.pulse(btnDvrFwd10)
            seekRelativeMs(10_000L)
            scheduleDvrAutoHide()
        }
        btnDvrLive.setOnClickListener {
            TvFocusAnimator.pulse(btnDvrLive)
            returnToLive()
            scheduleDvrAutoHide()
        }

        btnQuickQualityAudio.setOnClickListener {
            hideDvrOverlay()
            openQualityAndAudioDialog()
        }
        btnQuickAspect.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickAspect)
            cycleAspectRatioQuick(showToastBanner = false)
            updateQuickChipsUi()
            scheduleDvrAutoHide()
        }
        btnQuickSubSync.setOnClickListener {
            hideDvrOverlay()
            showSubtitleSyncOverlay()
        }
        btnQuickSettings.setOnClickListener {
            hideDvrOverlay()
            openSettingsDialog()
        }
    }

    private fun setupRecentStrip() {
        recentStripAdapter = RecentStripAdapter(
            logoLoader = logoLoader,
            epgManager = epgManager,
            onChannelClick = { channel ->
                hideRecentStrip()
                drawerController.activeCategoryKey = DrawerController.KEY_ALL
                drawerController.currentPlaybackList = visibleChannels
                playChannel(channel, recordPrevious = true, showBanner = true)
            },
            onCardFocused = {
                if (isRecentStripVisible) {
                    scheduleRecentStripAutoHide()
                }
            }
        )
        rvRecentStrip.apply {
            layoutManager = SafeLinearLayoutManager(this@MainActivity, RecyclerView.HORIZONTAL, false)
            adapter = recentStripAdapter
            itemAnimator = null
            setHasFixedSize(true)
            setItemViewCacheSize(deviceProfile.recyclerViewCacheSize)
        }
    }

    private fun setupTimeshiftControls() {
        val seekBtns = listOf(
            btnSeekBack5m, btnSeekBack1m, btnSeekBack10s, btnSeekPlayPause,
            btnSeekFwd10s, btnSeekFwd1m, btnSeekFwd5m, btnSeekReturnLive
        )
        for (btn in seekBtns) {
            TvFocusAnimator.attach(btn) { hasFocus ->
                if (hasFocus && isTimeshiftVisible) {
                    scheduleTimeshiftAutoHide()
                }
            }
        }
        btnSeekBack5m.setOnClickListener {
            TvFocusAnimator.pulse(btnSeekBack5m)
            performTimeshiftSeek(-300_000L, getString(R.string.seek_step_back_5m), focusPlayPause = false)
        }
        btnSeekBack1m.setOnClickListener {
            TvFocusAnimator.pulse(btnSeekBack1m)
            performTimeshiftSeek(-60_000L, getString(R.string.seek_step_back_1m), focusPlayPause = false)
        }
        btnSeekBack10s.setOnClickListener {
            TvFocusAnimator.pulse(btnSeekBack10s)
            performTimeshiftSeek(-10_000L, getString(R.string.seek_step_back_10s), focusPlayPause = false)
        }
        btnSeekPlayPause.setOnClickListener {
            TvFocusAnimator.pulse(btnSeekPlayPause)
            togglePlayPause(showBar = false)
            updateTimeshiftUi()
            if (exoPlayer?.isPlaying == true) scheduleTimeshiftAutoHide() else mainHandler.removeCallbacks(hideTimeshiftRunnable)
        }
        btnSeekFwd10s.setOnClickListener {
            TvFocusAnimator.pulse(btnSeekFwd10s)
            performTimeshiftSeek(10_000L, getString(R.string.seek_step_fwd_10s), focusPlayPause = false)
        }
        btnSeekFwd1m.setOnClickListener {
            TvFocusAnimator.pulse(btnSeekFwd1m)
            performTimeshiftSeek(60_000L, getString(R.string.seek_step_fwd_1m), focusPlayPause = false)
        }
        btnSeekFwd5m.setOnClickListener {
            TvFocusAnimator.pulse(btnSeekFwd5m)
            performTimeshiftSeek(300_000L, getString(R.string.seek_step_fwd_5m), focusPlayPause = false)
        }
        btnSeekReturnLive.setOnClickListener {
            TvFocusAnimator.pulse(btnSeekReturnLive)
            hideTimeshiftOverlay()
            returnToLive()
        }
    }

    private fun cycleAspectRatioQuick(showToastBanner: Boolean) {
        val chUrl = currentChannel?.url
        val current = preferencesManager.getEffectiveAspectRatioMode(chUrl)
        val next = when (current) {
            PreferencesManager.ASPECT_FIT -> PreferencesManager.ASPECT_FILL
            PreferencesManager.ASPECT_FILL -> PreferencesManager.ASPECT_ZOOM
            PreferencesManager.ASPECT_ZOOM -> PreferencesManager.ASPECT_16_9
            else -> PreferencesManager.ASPECT_FIT
        }
        if (!chUrl.isNullOrBlank()) {
            preferencesManager.setChannelAspectRatioOverride(chUrl, next)
        } else {
            preferencesManager.setAspectRatioMode(next)
        }
        applyAspectRatioMode(next)
        if (showToastBanner) {
            showBannerMessage(
                message = "${getString(R.string.settings_aspect_ratio)}: ${aspectRatioLabel(next)}",
                isError = false,
                autoHideMs = 2_000L
            )
        }
    }

    private fun cycleChannelVolumeBoostQuick() {
        val channelUrl = currentChannel?.url
        val currentBoost = preferencesManager.getEffectiveAudioBoostDb(channelUrl)
        val nextBoost = when {
            currentBoost < 3 -> 3
            currentBoost < 6 -> 6
            currentBoost < 9 -> 9
            else -> 0
        }
        if (!channelUrl.isNullOrBlank()) {
            preferencesManager.setChannelAudioBoostOverride(channelUrl, nextBoost)
        } else {
            preferencesManager.setAudioBoostDb(nextBoost)
        }
        applyChannelAudioSettings(channelUrl)
    }

    private fun cycleNightDimmerQuick(showToastBanner: Boolean) {
        val current = preferencesManager.getNightDimmerPercent()
        val next = when {
            current < 20 -> 20
            current < 40 -> 40
            current < 60 -> 60
            else -> 0
        }
        preferencesManager.setNightDimmerPercent(next)
        applyNightDimmer(next)
        if (showToastBanner) {
            val label = if (next > 0) "$next%" else getString(R.string.dimmer_off)
            showBannerMessage(
                message = "${getString(R.string.settings_night_dimmer)}: $label",
                isError = false,
                autoHideMs = 2_000L
            )
        }
    }

    private fun toggleNightAudioQuick(showToastBanner: Boolean) {
        val next = !preferencesManager.isNightAudioEnabled()
        preferencesManager.setNightAudioEnabled(next)
        applyChannelAudioSettings(currentChannel?.url)
        if (showToastBanner) {
            val stateLabel = getString(if (next) R.string.state_on else R.string.state_off)
            showBannerMessage(
                message = "${getString(R.string.settings_night_audio)}: $stateLabel",
                isError = false,
                autoHideMs = 2_000L
            )
        }
    }

    private fun cycleWarmFilterQuick(showToastBanner: Boolean) {
        val current = preferencesManager.getWarmFilterMode()
        val next = when (current) {
            PreferencesManager.WARM_FILTER_OFF -> PreferencesManager.WARM_FILTER_SOFT
            PreferencesManager.WARM_FILTER_SOFT -> PreferencesManager.WARM_FILTER_WARM
            else -> PreferencesManager.WARM_FILTER_OFF
        }
        preferencesManager.setWarmFilterMode(next)
        applyWarmFilter(next)
        if (showToastBanner) {
            showBannerMessage(
                message = "${getString(R.string.settings_warm_filter)}: ${warmFilterLabel(next)}",
                isError = false,
                autoHideMs = 2_000L
            )
        }
    }

    private fun toggleLowInternetModeQuick(showToastBanner: Boolean) {
        val next = !preferencesManager.isLowInternetModeEnabled()
        preferencesManager.setLowInternetModeEnabled(next)
        applyTrackParameters(clearAudioOverride = false)
        if (showToastBanner) {
            val stateLabel = getString(if (next) R.string.state_on else R.string.state_off)
            showBannerMessage(
                message = "${getString(R.string.settings_low_internet)}: $stateLabel",
                isError = false,
                autoHideMs = 2_200L
            )
        }
    }

    private fun updateQuickChipsUi() {
        btnQuickRecall.alpha = if (recallManager.hasRecallTarget(currentChannel?.url, isCastMode)) 1.0f else 0.55f

        val url = currentChannel?.url
        val maxH = preferencesManager.getMaxVideoHeight()
        val qualShort = when {
            preferencesManager.isLowInternetModeEnabled() || autoStallGuard.isSessionCapped -> "720p"
            maxH > 0 -> "${maxH}p"
            else -> getString(R.string.quality_auto)
        }
        val audioShort = currentAudioBadge?.takeIf { it.isNotBlank() }
        tvQuickQualityAudioValue.text = if (audioShort != null) "$qualShort · $audioShort" else qualShort
        btnQuickQualityAudio.isSelected = maxH > 0 || preferencesManager.isLowInternetModeEnabled() || autoStallGuard.isSessionCapped

        val aspectMode = preferencesManager.getEffectiveAspectRatioMode(url)
        tvQuickAspectValue.text = aspectRatioLabel(aspectMode)
        btnQuickAspect.isSelected = aspectMode != PreferencesManager.ASPECT_FIT

        val hasCustomSub = activeRawSubtitleFile != null
        btnQuickSubSync.visibility = if (hasCustomSub) View.VISIBLE else View.GONE
        btnQuickAspect.nextFocusRightId = if (hasCustomSub) R.id.btnQuickSubSync else R.id.btnQuickSettings
        btnQuickSettings.nextFocusLeftId = if (hasCustomSub) R.id.btnQuickSubSync else R.id.btnQuickAspect
        if (hasCustomSub) {
            tvQuickSubSyncValue.text = SubtitleSyncHelper.formatOffsetSeconds(activeSubtitleOffsetMs)
            btnQuickSubSync.isSelected = activeSubtitleOffsetMs != 0
        }
    }

    private fun applySurfaceTheme() {
        val themeId = preferencesManager.getSurfaceThemeId()
        MenuDialogs.activeSurfaceThemeId = themeId

        drawerLeftPane.background = SurfaceTheme.createSidebarDrawable(this, themeId, cornerRadiusDp = 20f)
        drawerRightPane.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 20f, elevated = true)
        drawerHeaderLeft.background = SurfaceTheme.createTopRoundedHeaderDrawable(this, themeId, elevated = false, cornerRadiusDp = 20f)
        drawerHeaderRight.background = SurfaceTheme.createTopRoundedHeaderDrawable(this, themeId, elevated = true, cornerRadiusDp = 20f)
        if (::drawerController.isInitialized) {
            drawerController.setSurfaceTheme(themeId)
        }

        channelBanner.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 20f, elevated = false)
        dvrOverlay.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 20f, elevated = false)
        avSyncOverlay.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 18f, elevated = false)
        recentStripOverlay.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 20f, elevated = false)
        timeshiftOverlay.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 20f, elevated = false)
        tvNumberEntry.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 16f, elevated = true)
        pillBackupSource.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 16f, elevated = true)
        layoutUpdateBanner.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 18f, elevated = true)
        layoutOfflineOverlay.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 22f, elevated = true)
        layoutUnavailableOverlay.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 20f, elevated = true)
        pillVodResume.background = SurfaceTheme.createPanelDrawable(this, themeId, cornerRadiusDp = 16f, elevated = true)
    }

    private fun applyAccentTheme() {
        val accent = AccentTheme.colorFor(preferencesManager.getAccentColorId())
        currentAccentColor = accent

        categoryAdapter.setAccentColor(accent)
        channelAdapter.setAccentColor(accent)
        if (::recentStripAdapter.isInitialized) {
            recentStripAdapter.setAccentColor(accent)
        }
        eqAmbientWave.setBarColor(accent)
        topSlimLoader.setAccentColor(accent)
        signalPulseView.setAccentColor(accent)
        if (::drawerController.isInitialized) {
            drawerController.setAccentColor(accent)
        }

        btnDrawerRefresh.background = AccentTheme.createFocusItemDrawable(this, accent, 14f, isChip = false)
        btnDrawerSettings.background = AccentTheme.createFocusItemDrawable(this, accent, 14f, isChip = false)

        pbEpgProgress.progressDrawable = AccentTheme.createProgressDrawable(this, accent)
        pbDvrSeek.progressDrawable = AccentTheme.createProgressDrawable(this, accent)
        pbTimeshiftSeek.progressDrawable = AccentTheme.createProgressDrawable(this, accent)

        tvReorderBanner.background = AccentTheme.createReorderBannerDrawable(this, accent)
        tvReorderBanner.setTextColor(accent)

        val chipButtons = listOf(
            btnQuickRestartVod, btnDvrRew60, btnDvrRew10, btnDvrPlayPause, btnDvrFwd10, btnDvrLive,
            btnQuickTouchMenu, btnQuickRecall, btnQuickEpg, btnQuickQualityAudio, btnQuickAspect,
            btnQuickSubSync, btnQuickSettings,
            btnSeekBack5m, btnSeekBack1m, btnSeekBack10s, btnSeekPlayPause,
            btnSeekFwd10s, btnSeekFwd1m, btnSeekFwd5m, btnSeekReturnLive,
            btnAvSyncMinus, btnAvSyncPlus, btnAvSyncReset,
            btnOfflineRetry, btnUnavailableNext, btnUnavailableRetry, btnUpdateBannerNow, btnUpdateBannerLater
        )
        for (btn in chipButtons) {
            btn.background = AccentTheme.createFocusItemDrawable(this, accent, 14f, isChip = true)
        }
    }

    private fun applyTextSizeScale(large: Boolean) {
        categoryAdapter.setLargeText(large)
        channelAdapter.setLargeText(large)

        val bannerTitlePx = resources.getDimension(
            if (large) R.dimen.text_banner_title_lg else R.dimen.text_banner_title_std
        )
        val bannerSubPx = resources.getDimension(
            if (large) R.dimen.text_banner_sub_lg else R.dimen.text_banner_sub_std
        )
        val actionLabelSp = if (large) 16f else 14f

        tvBannerName.setTextSize(TypedValue.COMPLEX_UNIT_PX, bannerTitlePx)
        tvBannerCategory.setTextSize(TypedValue.COMPLEX_UNIT_PX, bannerSubPx)
        tvEpgNow.setTextSize(TypedValue.COMPLEX_UNIT_PX, bannerSubPx)
        tvEpgNext.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (large) 13.5f else 12f)
        tvBannerMessage.setTextSize(TypedValue.COMPLEX_UNIT_PX, bannerSubPx)
        tvDvrChannel.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (large) 19f else 17f)
        tvCategoryHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (large) 19f else 17f)
        tvDrawerRefreshLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, actionLabelSp)
        tvDrawerSettingsLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, actionLabelSp)
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackAction()
            }
        })
    }

    private fun syncWebRemoteServer() {
        if (preferencesManager.isWebRemoteEnabled()) {
            if (webRemoteServer == null) {
                webRemoteServer = WebRemoteServer(webRemoteController)
            }
            webRemoteServer?.start()
            if (mdnsAdvertiser == null) {
                mdnsAdvertiser = MdnsAdvertiser(this, WebRemoteServer.DEFAULT_PORT)
            }
            mdnsAdvertiser?.start()
        } else {
            webRemoteServer?.stop()
            mdnsAdvertiser?.stop()
        }
    }

    private fun initializePlayer() {
        releasePlayer()

        val adaptiveFactory = AdaptiveTrackSelection.Factory(15_000, 5_000, 15_000, 0.70f)
        val selector = DefaultTrackSelector(this, adaptiveFactory)
        trackSelector = selector
        val bm = DefaultBandwidthMeter.Builder(this).build()
        bm.addEventListener(mainHandler, bandwidthListener)
        bandwidthMeter = bm
        playerConfigHelper.resetChannelTrackState()
        applyTrackParameters(clearAudioOverride = false)

        val loadControl = playerConfigHelper.buildLoadControl(
            bufferMode = preferencesManager.getBufferMode(),
            deviceProfile = deviceProfile
        )
        val renderersFactory = object : DefaultRenderersFactory(this) {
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

        val player = ExoPlayer.Builder(this, renderersFactory)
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

        val sessionId = player.audioSessionId
        if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId != 0) {
            currentAudioSessionId = sessionId
        }
        applyChannelAudioSettings(currentChannel?.url)
        applyAspectRatioMode(preferencesManager.getEffectiveAspectRatioMode(currentChannel?.url))
        applySubtitleStyle()
    }

    private fun scheduleStallWatchdog() {
        mainHandler.removeCallbacks(stallWatchdogRunnable)
        if (exoPlayer?.playWhenReady == true && !wasPausedByLifecycle && !networkWatchdog.isOffline()) {
            mainHandler.postDelayed(stallWatchdogRunnable, STALL_WATCHDOG_MS)
        }
    }

    private fun cancelStallWatchdog() {
        mainHandler.removeCallbacks(stallWatchdogRunnable)
    }

    private fun startFastSplashIfColdStart(savedInstanceState: Bundle?) {
        isIntroVisible = false
        introOverlay.visibility = View.GONE
        if (savedInstanceState != null) {
            isFastSplashVisible = false
            fastSplashOverlay.visibility = View.GONE
            return
        }
        isFastSplashVisible = true
        fastSplashOverlay.alpha = 1f
        fastSplashOverlay.scaleX = 1f
        fastSplashOverlay.scaleY = 1f
        fastSplashOverlay.visibility = View.VISIBLE
        setTopLoaderActive(false)

        val cinemaEase = PathInterpolator(0.22f, 1f, 0.36f, 1f)
        val density = resources.displayMetrics.density

        // Clean unobstructed 104dp logo entrance (zero ring/circle)
        ivSplashLogo.animate().cancel()
        ivSplashLogo.alpha = 0f
        ivSplashLogo.scaleX = 0.88f
        ivSplashLogo.scaleY = 0.88f
        ivSplashLogo.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(520L)
            .setInterpolator(cinemaEase)
            .start()

        // Staggered typography entrance (120ms delay)
        tvSplashWordmark.animate().cancel()
        tvSplashWordmark.alpha = 0f
        tvSplashWordmark.translationY = 8f * density
        tvSplashWordmark.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(120L)
            .setDuration(420L)
            .setInterpolator(cinemaEase)
            .start()

        // Subtle gliding light beam across 136dp track (1150ms smooth sweep)
        splashBeamAnimator?.cancel()
        val beamW = 44f * density
        val trackW = 136f * density
        vSplashBeam.translationX = -beamW
        splashBeamAnimator = ObjectAnimator.ofFloat(vSplashBeam, View.TRANSLATION_X, -beamW, trackW).apply {
            duration = 1_150L
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            start()
        }

        // Play synthesized cinema major-9th startup chime BEFORE ExoPlayer claims audio focus
        if (::uiSoundEngine.isInitialized) {
            uiSoundEngine.playStartupChime()
        }

        mainHandler.removeCallbacks(fastSplashDismissRunnable)
        mainHandler.postDelayed(fastSplashDismissRunnable, FAST_SPLASH_MAX_MS)
    }

    private fun dismissFastSplashOverlay() {
        if (!isFastSplashVisible) return
        isFastSplashVisible = false
        mainHandler.removeCallbacks(fastSplashDismissRunnable)
        splashBeamAnimator?.cancel()
        splashBeamAnimator = null
        ivSplashLogo.animate().cancel()
        tvSplashWordmark.animate().cancel()
        fastSplashOverlay.animate().cancel()
        fastSplashOverlay.animate()
            .alpha(0f)
            .scaleX(1.03f)
            .scaleY(1.03f)
            .setDuration(SPLASH_CROSSFADE_MS)
            .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
            .setListener(null)
            .withEndAction {
                fastSplashOverlay.visibility = View.GONE
                fastSplashOverlay.alpha = 1f
                fastSplashOverlay.scaleX = 1f
                fastSplashOverlay.scaleY = 1f
                if (networkWatchdog.isOffline()) {
                    showOfflineOverlay()
                }
                updateBackupSourcePill()
                flushDeferredUpdateBannerIfReady()
            }
            .start()
    }

    private fun setupOfflineAndUpdateOverlays() {
        TvFocusAnimator.attach(btnOfflineRetry, scale = 1.0f)
        TvFocusAnimator.attach(btnUnavailableNext, scale = 1.0f)
        TvFocusAnimator.attach(btnUnavailableRetry, scale = 1.0f)
        TvFocusAnimator.attach(btnUpdateBannerNow, scale = 1.0f)
        TvFocusAnimator.attach(btnUpdateBannerLater, scale = 1.0f)

        btnOfflineRetry.setOnClickListener {
            mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
            val recovered = networkWatchdog.checkNowAndRecoverIfOnline()
            if (!recovered && isOfflineOverlayShown) {
                tvOfflineSubtitle.text = getString(R.string.offline_still_offline)
                mainHandler.postDelayed(resetOfflineSubtitleRunnable, 1_800L)
            }
        }

        btnUnavailableNext.setOnClickListener {
            hideUnavailableOverlay(immediate = true)
            switchChannel(delta = 1, immediate = true)
        }

        btnUnavailableRetry.setOnClickListener {
            hideUnavailableOverlay(immediate = true)
            val ch = currentChannel ?: return@setOnClickListener
            playChannel(ch, recordPrevious = false, showBanner = true)
        }

        btnUpdateBannerNow.setOnClickListener {
            val info = latestAvailableUpdate ?: return@setOnClickListener
            hideUpdateBanner()
            openUpdateDialogFor(info, autoStartDownload = true)
        }

        btnUpdateBannerLater.setOnClickListener {
            latestAvailableUpdate?.let { info ->
                preferencesManager.setDismissedUpdateVersionCode(info.versionCode)
            }
            hideUpdateBanner()
        }
    }

    private fun showOfflineOverlay() {
        if (isFinishing || isDestroyed) return
        hideUnavailableOverlay(immediate = true)
        mainHandler.removeCallbacks(hideOfflineRecoveredRunnable)
        mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
        isOfflineOverlayShown = true
        tvOfflineTitle.text = getString(R.string.offline_title)
        tvOfflineTitle.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        tvOfflineSubtitle.text = getString(R.string.offline_subtitle_reconnecting)
        tvOfflineSubtitle.visibility = View.VISIBLE
        offlineShimmerTrack.visibility = View.VISIBLE
        btnOfflineRetry.visibility = View.VISIBLE
        signalPulseView.startOfflinePulse()

        val density = resources.displayMetrics.density
        offlineShimmerAnimator?.cancel()
        val beamW = 52f * density
        val trackW = 168f * density
        vOfflineShimmerBeam.translationX = -beamW
        offlineShimmerAnimator = ObjectAnimator.ofFloat(vOfflineShimmerBeam, View.TRANSLATION_X, -beamW, trackW).apply {
            duration = 1_300L
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            start()
        }

        layoutOfflineOverlay.animate().cancel()
        if (layoutOfflineOverlay.visibility != View.VISIBLE) {
            layoutOfflineOverlay.alpha = 0f
            layoutOfflineOverlay.translationY = 18f * density
            layoutOfflineOverlay.visibility = View.VISIBLE
            layoutOfflineOverlay.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
                .setListener(null)
                .start()
        } else {
            layoutOfflineOverlay.alpha = 1f
            layoutOfflineOverlay.translationY = 0f
        }
        if (!isDrawerOpen && !MenuDialogs.hasOpenSurface(MenuDialogs.ActiveToggleSurface.SETTINGS_HUB)) {
            btnOfflineRetry.post {
                if (layoutOfflineOverlay.visibility == View.VISIBLE) {
                    btnOfflineRetry.requestFocus()
                }
            }
        }
    }

    private fun showOfflineRecoveredAndHide() {
        if (isFinishing || isDestroyed) return
        mainHandler.removeCallbacks(hideOfflineRecoveredRunnable)
        mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
        offlineShimmerAnimator?.cancel()
        offlineShimmerAnimator = null
        offlineShimmerTrack.visibility = View.GONE
        btnOfflineRetry.visibility = View.GONE
        tvOfflineTitle.text = getString(R.string.offline_reconnected)
        tvOfflineTitle.setTextColor(0xFF34D399.toInt())
        tvOfflineSubtitle.visibility = View.GONE
        signalPulseView.showReconnected()
        mainHandler.postDelayed(hideOfflineRecoveredRunnable, 1_200L)
    }

    private fun hideOfflineOverlay(immediate: Boolean) {
        mainHandler.removeCallbacks(hideOfflineRecoveredRunnable)
        mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
        isOfflineOverlayShown = false
        offlineShimmerAnimator?.cancel()
        offlineShimmerAnimator = null
        signalPulseView.stopPulse()
        layoutOfflineOverlay.animate().cancel()
        if (immediate || layoutOfflineOverlay.visibility != View.VISIBLE) {
            layoutOfflineOverlay.visibility = View.GONE
            layoutOfflineOverlay.alpha = 1f
            layoutOfflineOverlay.translationY = 0f
            return
        }
        val density = resources.displayMetrics.density
        layoutOfflineOverlay.animate()
            .alpha(0f)
            .translationY(14f * density)
            .setDuration(220L)
            .setListener(null)
            .withEndAction {
                layoutOfflineOverlay.visibility = View.GONE
                layoutOfflineOverlay.alpha = 1f
                layoutOfflineOverlay.translationY = 0f
            }
            .start()
    }

    private fun showUnavailableOverlay(channel: Channel) {
        if (isFinishing || isDestroyed || isOfflineOverlayShown || isAmbientMode) return
        tvUnavailableTitle.text = getString(R.string.channel_unavailable_title)
        tvUnavailableChannel.text = if (channel.number > 0) {
            "#${channel.number}  ${channel.name}"
        } else {
            channel.name
        }
        val density = resources.displayMetrics.density
        layoutUnavailableOverlay.animate().cancel()
        if (layoutUnavailableOverlay.visibility != View.VISIBLE) {
            layoutUnavailableOverlay.alpha = 0f
            layoutUnavailableOverlay.translationY = 14f * density
            layoutUnavailableOverlay.visibility = View.VISIBLE
            layoutUnavailableOverlay.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
                .setListener(null)
                .start()
        } else {
            layoutUnavailableOverlay.alpha = 1f
            layoutUnavailableOverlay.translationY = 0f
        }
        // Never steal remote focus so CH+/CH-, DPAD_UP/DOWN, OK (Drawer), and 0-9 stay 100% instant
    }

    private fun hideUnavailableOverlay(immediate: Boolean) {
        if (!::layoutUnavailableOverlay.isInitialized) return
        layoutUnavailableOverlay.animate().cancel()
        if (immediate || layoutUnavailableOverlay.visibility != View.VISIBLE) {
            layoutUnavailableOverlay.visibility = View.GONE
            layoutUnavailableOverlay.alpha = 1f
            layoutUnavailableOverlay.translationY = 0f
            return
        }
        layoutUnavailableOverlay.animate()
            .alpha(0f)
            .setDuration(180L)
            .setListener(null)
            .withEndAction {
                layoutUnavailableOverlay.visibility = View.GONE
                layoutUnavailableOverlay.alpha = 1f
                layoutUnavailableOverlay.translationY = 0f
            }
            .start()
    }

    private fun showUpdateBanner(updateInfo: AppUpdateInfo) {
        if (isFinishing || isDestroyed || isAmbientMode) return
        if (isIntroVisible || isFastSplashVisible) {
            pendingDeferredUpdateBanner = updateInfo
            return
        }
        pendingDeferredUpdateBanner = null
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
        tvUpdateBannerText.text = getString(R.string.update_banner_text, updateInfo.versionName)
        layoutUpdateBanner.animate().cancel()
        val density = resources.displayMetrics.density
        layoutUpdateBanner.alpha = 0f
        layoutUpdateBanner.translationY = -14f * density
        layoutUpdateBanner.visibility = View.VISIBLE
        layoutUpdateBanner.bringToFront()
        layoutUpdateBanner.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(240L)
            .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
            .setListener(null)
            .start()
        btnUpdateBannerNow.post {
            if (!isFinishing && !isDestroyed &&
                layoutUpdateBanner.visibility == View.VISIBLE &&
                !isDrawerOpen && !MenuDialogs.hasAnyDialogShowing() &&
                !isDvrVisible && !isRecentStripVisible && !isTimeshiftVisible &&
                !isAvSyncVisible && !isOfflineOverlayShown
            ) {
                btnUpdateBannerNow.requestFocus()
            }
        }
        mainHandler.postDelayed(hideUpdateBannerRunnable, 14_000L)
    }

    private fun flushDeferredUpdateBannerIfReady() {
        val deferred = pendingDeferredUpdateBanner ?: return
        if (isFinishing || isDestroyed || isFastSplashVisible || isIntroVisible) return
        pendingDeferredUpdateBanner = null
        mainHandler.postDelayed({
            if (!isFinishing && !isDestroyed &&
                !isDrawerOpen && !MenuDialogs.hasAnyDialogShowing() &&
                !isOfflineOverlayShown &&
                preferencesManager.getDismissedUpdateVersionCode() != deferred.versionCode
            ) {
                showUpdateBanner(deferred)
            }
        }, 350L)
    }

    private fun moveUpdateBannerFocus(delta: Int) {
        if (!::layoutUpdateBanner.isInitialized || layoutUpdateBanner.visibility != View.VISIBLE) return
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
        mainHandler.postDelayed(hideUpdateBannerRunnable, 14_000L)
        val focused = currentFocus
        val target = when {
            focused === btnUpdateBannerNow -> if (delta > 0) btnUpdateBannerLater else btnUpdateBannerNow
            focused === btnUpdateBannerLater -> if (delta < 0) btnUpdateBannerNow else btnUpdateBannerLater
            else -> btnUpdateBannerNow
        }
        target.requestFocus()
    }

    private fun activateUpdateBannerFocused() {
        if (!::layoutUpdateBanner.isInitialized || layoutUpdateBanner.visibility != View.VISIBLE) return
        val target = if (currentFocus === btnUpdateBannerLater) btnUpdateBannerLater else btnUpdateBannerNow
        target.performClick()
    }

    private fun hideUpdateBanner() {
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
        layoutUpdateBanner.animate().cancel()
        if (layoutUpdateBanner.visibility != View.VISIBLE) return
        layoutUpdateBanner.animate()
            .alpha(0f)
            .setDuration(180L)
            .setListener(null)
            .withEndAction {
                layoutUpdateBanner.visibility = View.GONE
                layoutUpdateBanner.alpha = 1f
                layoutUpdateBanner.translationY = 0f
            }
            .start()
    }

    private fun scheduleDeferredStage3PostFrame() {
        if (stage3Initialized) return
        mainHandler.removeCallbacks(deferredStage3Runnable)
        mainHandler.postDelayed(deferredStage3Runnable, STAGE3_POST_FRAME_DELAY_MS)
    }

    private fun runDeferredStage3Init() {
        if (stage3Initialized || isFinishing || isDestroyed) return
        stage3Initialized = true
        mainHandler.removeCallbacks(deferredStage3Runnable)

        val epgUrls = pendingDeferredEpgUrls.ifEmpty { activeEpgUrls }.ifEmpty { EpgManager.DEFAULT_EPG_MIRRORS }
        pendingDeferredEpgUrls = emptyList()
        loadEpgInBackground(epgUrls, forceNetwork = false, notifyUser = false)
        schedulePeriodicEpgRefresh()
        syncWebRemoteServer()
        refreshHealthStatusInBackground()
        schedulePeriodicPlaylistHealthSync()
        backgroundExecutor.execute {
            updateManager.cleanupStaleApks()
            logoLoader.trimDiskCacheIfNeeded()
        }
        checkAppUpdate(manual = false)
    }

    private fun scheduleIdleScreensaverIfPaused() {
        mainHandler.removeCallbacks(idleScreensaverRunnable)
        if (isFinishing || isDestroyed || wasPausedByLifecycle || isAmbientMode) return
        val mins = preferencesManager.getIdleScreensaverMinutes()
        if (mins <= 0) return
        val player = exoPlayer ?: return
        if (player.isPlaying || player.playbackState == Player.STATE_BUFFERING) return
        mainHandler.postDelayed(idleScreensaverRunnable, mins * 60_000L)
    }

    private fun cancelIdleScreensaverTimer() {
        mainHandler.removeCallbacks(idleScreensaverRunnable)
    }

    private fun handleVideoFreezeRecovery(attemptNumber: Int) {
        val channel = currentChannel ?: return
        // Silently recover without nagging banners or black-screen fade veil
        if (attemptNumber >= 2 && !isCastMode && !isArchiveMode && failoverManager.hasAlternateBackup()) {
            if (failoverManager.tryImmediateFailover()) {
                return
            }
        }
        val targetUrl = activeStreamUrl.ifEmpty { channel.url }
        prepareUrl(channel, targetUrl, isRecovery = true)
    }

    private fun startIntroIfEnabled() {
        if (!preferencesManager.isIntroEnabled()) {
            isIntroVisible = false
            introOverlay.visibility = View.GONE
            return
        }
        isIntroVisible = true
        isIntroDismissing = false
        introCoreFinished = false
        introContentReady = false
        introOverlay.alpha = 1f
        introOverlay.scaleX = 1f
        introOverlay.scaleY = 1f
        introOverlay.visibility = View.VISIBLE
        setTopLoaderActive(false)

        introOverlay.startAnimation {
            introCoreFinished = true
            maybeDismissIntro()
        }

        try {
            releaseIntroSound()
            val mp = MediaPlayer.create(this, R.raw.curlyplay_intro)
            if (mp != null) {
                introMediaPlayer = mp
                mp.setOnCompletionListener { releaseIntroSound() }
                mp.setOnErrorListener { _, _, _ ->
                    releaseIntroSound()
                    true
                }
                mp.start()
            }
        } catch (_: Exception) {
            releaseIntroSound()
        }

        mainHandler.removeCallbacks(introHardCapRunnable)
        mainHandler.postDelayed(introHardCapRunnable, INTRO_HARD_CAP_MS)
    }

    private fun markIntroContentReady() {
        if (!isIntroVisible) return
        introContentReady = true
        maybeDismissIntro()
    }

    private fun maybeDismissIntro() {
        if (!isIntroVisible || isIntroDismissing) return
        if (introCoreFinished && introContentReady) {
            dismissIntroOverlay(force = false)
        }
    }

    private fun dismissIntroOverlay(force: Boolean) {
        if (!isIntroVisible || isIntroDismissing) return
        if (!force && (!introCoreFinished || !introContentReady)) return
        isIntroDismissing = true
        mainHandler.removeCallbacks(introHardCapRunnable)
        introOverlay.animate()
            .alpha(0f)
            .scaleX(1.06f)
            .scaleY(1.06f)
            .setDuration(350L)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    introOverlay.stopAnimations()
                    introOverlay.visibility = View.GONE
                    introOverlay.alpha = 1f
                    introOverlay.scaleX = 1f
                    introOverlay.scaleY = 1f
                    isIntroVisible = false
                    isIntroDismissing = false
                    if (networkWatchdog.isOffline()) {
                        showOfflineOverlay()
                    }
                    updateBackupSourcePill()
                    if (currentChannel != null && !isDrawerOpen && !isAmbientMode) {
                        showChannelInfoBanner(errorMessage = null, autoHideMs = bannerAutoHideMs())
                    }
                    flushDeferredUpdateBannerIfReady()
                }
            })
            .start()
    }

    private fun releaseIntroSound() {
        try {
            introMediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        } catch (_: Exception) {
            // Safe cleanup
        }
        introMediaPlayer = null
    }

    private fun applyOverscanMargins() {
        val pct = preferencesManager.getOverscanPercent()
        val dm = resources.displayMetrics
        val padX = (dm.widthPixels * pct / 100f).toInt()
        val padY = (dm.heightPixels * pct / 100f).toInt()
        hudOverscanContainer.setPadding(padX, padY, padX, padY)

        // Clamp floating overlay widths dynamically so nothing ever overflows rounded card bounds at 720p/1080p/overscan
        val availWidth = (dm.widthPixels - padX * 2).coerceAtLeast((360f * dm.density).toInt())
        val targetBannerW = minOf((560f * dm.density).toInt(), (availWidth - (64f * dm.density).toInt()).coerceAtLeast((320f * dm.density).toInt()))
        val bannerLp = channelBanner.layoutParams
        if (bannerLp != null && bannerLp.width != targetBannerW) {
            bannerLp.width = targetBannerW
            channelBanner.layoutParams = bannerLp
        }

        val targetOfflineW = minOf((376f * dm.density).toInt(), (availWidth - (48f * dm.density).toInt()).coerceAtLeast((280f * dm.density).toInt()))
        val offlineLp = layoutOfflineOverlay.layoutParams
        if (offlineLp != null && offlineLp.width != targetOfflineW) {
            offlineLp.width = targetOfflineW
            layoutOfflineOverlay.layoutParams = offlineLp
        }
        val unavailLp = layoutUnavailableOverlay.layoutParams
        if (unavailLp != null && unavailLp.width != targetOfflineW) {
            unavailLp.width = targetOfflineW
            layoutUnavailableOverlay.layoutParams = unavailLp
        }
    }

    private fun bannerAutoHideMs(): Long = preferencesManager.getOsdDurationMs()

    private fun setTopLoaderActive(active: Boolean) {
        mainHandler.removeCallbacks(showTopLoaderDelayedRunnable)
        if (active && !isIntroVisible && !isFastSplashVisible && !isAmbientMode) {
            if (hasRenderedFrameForCurrentTune) {
                // Debounce mid-playback micro-blips by 750ms so the white bar never flashes constantly
                mainHandler.postDelayed(showTopLoaderDelayedRunnable, TOP_LOADER_DEBOUNCE_MS)
            } else {
                topSlimLoader.startLoading()
            }
        } else {
            topSlimLoader.stopLoading()
        }
    }

    private fun showSwitchFadeVeil() {
        if (isIntroVisible || isFastSplashVisible || isAmbientMode) return
        mainHandler.removeCallbacks(switchFadeFallbackRunnable)
        vSwitchFadeVeil.animate().cancel()
        if (vSwitchFadeVeil.visibility != View.VISIBLE) {
            vSwitchFadeVeil.alpha = 0f
            vSwitchFadeVeil.visibility = View.VISIBLE
        }
        vSwitchFadeVeil.animate()
            .alpha(SWITCH_VEIL_ALPHA)
            .setDuration(SWITCH_VEIL_FADE_IN_MS)
            .setListener(null)
            .start()
        mainHandler.postDelayed(switchFadeFallbackRunnable, SWITCH_VEIL_FALLBACK_MS)
    }

    private fun dissolveSwitchFadeVeil(immediate: Boolean = false) {
        mainHandler.removeCallbacks(switchFadeFallbackRunnable)
        vSwitchFadeVeil.animate().cancel()
        if (vSwitchFadeVeil.visibility != View.VISIBLE) return
        if (immediate) {
            vSwitchFadeVeil.alpha = 0f
            vSwitchFadeVeil.visibility = View.GONE
            return
        }
        vSwitchFadeVeil.animate()
            .alpha(0f)
            .setDuration(SWITCH_VEIL_FADE_OUT_MS)
            .setListener(null)
            .withEndAction { vSwitchFadeVeil.visibility = View.GONE }
            .start()
    }

    private fun releasePlayer() {
        isPlayerPlayingSnapshot = false
        playbackStateSnapshot = "paused"
        setTopLoaderActive(false)
        dissolveSwitchFadeVeil(immediate = true)
        releaseAudioBoost()
        nightAudioController.release()
        exoPlayer?.removeListener(playerListener)
        playerView.player = null
        exoPlayer?.release()
        exoPlayer = null
        bandwidthMeter?.removeEventListener(bandwidthListener)
        bandwidthMeter = null
        trackSelector = null
    }

    private fun applyChannelAudioSettings(channelUrl: String?) {
        val trimPct = preferencesManager.getChannelVolumeTrimPercent(channelUrl)
        exoPlayer?.volume = (trimPct / 100f).coerceIn(0.1f, 1.0f)

        val avSyncMs = preferencesManager.getChannelAvSyncOffsetMs(channelUrl)
        avSyncAudioProcessor.setOffsetMs(avSyncMs)

        val boostDb = preferencesManager.getEffectiveAudioBoostDb(channelUrl)
        if (boostDb <= 0) {
            releaseAudioBoost()
        } else {
            val existing = loudnessEnhancer
            if (existing != null) {
                try {
                    existing.setTargetGain(boostDb * 100)
                    existing.enabled = true
                } catch (_: Exception) {
                    releaseAudioBoost()
                    attachAudioBoostInternal(boostDb)
                }
            } else {
                attachAudioBoostInternal(boostDb)
            }
        }

        val sessionId = exoPlayer?.audioSessionId?.takeIf { it != C.AUDIO_SESSION_ID_UNSET && it != 0 }
            ?: currentAudioSessionId
        nightAudioController.apply(sessionId, preferencesManager.isNightAudioEnabled())

        if (channelBanner.visibility == View.VISIBLE) {
            refreshLiveBannerMetadata()
        }
        if (isDvrVisible) {
            updateQuickChipsUi()
        }
        if (isAvSyncVisible) {
            updateAvSyncOverlayUi()
        }
    }

    private fun attachAudioBoostInternal(boostDb: Int) {
        val sessionId = exoPlayer?.audioSessionId?.takeIf { it != C.AUDIO_SESSION_ID_UNSET && it != 0 }
            ?: currentAudioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        try {
            val enhancer = LoudnessEnhancer(sessionId)
            enhancer.setTargetGain(boostDb * 100)
            enhancer.enabled = true
            loudnessEnhancer = enhancer
        } catch (_: Exception) {
            releaseAudioBoost()
        }
    }

    private fun releaseAudioBoost() {
        try {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        } catch (_: Exception) {
            // Safe cleanup on AOSP Android 9
        }
        loudnessEnhancer = null
    }

    private fun applyNightDimmer(percent: Int) {
        val clamped = percent.coerceIn(0, 60)
        if (clamped <= 0) {
            nightDimmerOverlay.alpha = 0f
            nightDimmerOverlay.visibility = View.GONE
        } else {
            nightDimmerOverlay.alpha = clamped / 100f
            nightDimmerOverlay.visibility = View.VISIBLE
        }
    }

    private fun applyWarmFilter(mode: Int) {
        when (mode) {
            PreferencesManager.WARM_FILTER_SOFT -> {
                warmFilterOverlay.setBackgroundColor(0x1EFF9E44)
                warmFilterOverlay.visibility = View.VISIBLE
            }
            PreferencesManager.WARM_FILTER_WARM -> {
                warmFilterOverlay.setBackgroundColor(0x33FF8C2A)
                warmFilterOverlay.visibility = View.VISIBLE
            }
            else -> {
                warmFilterOverlay.setBackgroundColor(Color.TRANSPARENT)
                warmFilterOverlay.visibility = View.GONE
            }
        }
    }

    private fun applySubtitleStyle() {
        playerConfigHelper.applySubtitleStyle(
            playerView = playerView,
            sizeMode = preferencesManager.getSubtitleSizeMode(),
            colorMode = preferencesManager.getSubtitleColorMode(),
            bgMode = preferencesManager.getSubtitleBgMode()
        )
        settingsHubController?.refreshLive(restoreOptionFocus = false)
    }

    private fun updateBackupSourcePill() {
        isUsingBackupSnapshot = failoverManager.isUsingBackup && !isCastMode && !isArchiveMode
        // Zero-nagging HUD: source failover is 100% invisible during live viewing
        pillBackupSource.visibility = View.GONE
    }

    private fun showAvSyncOverlay() {
        val ch = currentChannel ?: return
        closeDrawer()
        hideRecentStrip()
        hideTimeshiftOverlay()
        hideDvrOverlay()
        hideBannerImmediate()
        isSubtitleSyncMode = false
        isAvSyncVisible = true
        tvAvSyncTitle.text = getString(R.string.av_sync_title)
        btnAvSyncMinus.text = getString(R.string.av_sync_minus)
        btnAvSyncPlus.text = getString(R.string.av_sync_plus)
        btnAvSyncReset.text = getString(R.string.av_sync_reset)
        tvAvSyncChannel.text = ch.name
        updateAvSyncOverlayUi()
        TvFocusAnimator.animateGlideUpIn(avSyncOverlay, bottomScrim)
        btnAvSyncPlus.post { btnAvSyncPlus.requestFocus() }
    }

    private fun showSubtitleSyncOverlay() {
        if (activeRawSubtitleFile == null) return
        closeDrawer()
        hideRecentStrip()
        hideTimeshiftOverlay()
        hideDvrOverlay()
        hideBannerImmediate()
        isSubtitleSyncMode = true
        isAvSyncVisible = true
        tvAvSyncTitle.text = getString(R.string.sub_sync_title)
        btnAvSyncMinus.text = getString(R.string.sub_sync_minus)
        btnAvSyncPlus.text = getString(R.string.sub_sync_plus)
        btnAvSyncReset.text = getString(R.string.sub_sync_reset)
        tvAvSyncChannel.text = activeCustomSubtitleLabel ?: currentChannel?.name.orEmpty()
        updateAvSyncOverlayUi()
        TvFocusAnimator.animateGlideUpIn(avSyncOverlay, bottomScrim)
        btnAvSyncPlus.post { btnAvSyncPlus.requestFocus() }
    }

    private fun hideAvSyncOverlay() {
        if (!isAvSyncVisible) return
        isAvSyncVisible = false
        isSubtitleSyncMode = false
        currentFocus?.clearFocus()
        TvFocusAnimator.animateGlideDownOut(
            view = avSyncOverlay,
            scrim = bottomScrim,
            keepScrimVisible = isDvrVisible || isRecentStripVisible || isTimeshiftVisible || channelBanner.visibility == View.VISIBLE
        )
    }

    private fun showRecentStrip(): Boolean {
        val recents = recentChannelsManager.getRecentChannels(visibleChannels)
        if (recents.isEmpty()) return false
        closeDrawer()
        hideTimeshiftOverlay()
        hideDvrOverlay()
        hideAvSyncOverlay()
        hideBannerImmediate()

        val items = recents.map { ch ->
            val globalNum = if (ch.number > 0) {
                ch.number
            } else {
                masterNumberedChannels.firstOrNull { it.url == ch.url }?.number ?: 0
            }
            RecentStripAdapter.RecentItem(
                channel = ch,
                displayNumber = globalNum
            )
        }
        recentStripAdapter.submitList(items, currentChannel?.url, currentAccentColor)
        isRecentStripVisible = true
        TvFocusAnimator.animateGlideUpIn(recentStripOverlay, bottomScrim)
        scheduleRecentStripAutoHide()

        val focusIdx = items.indexOfFirst { it.channel.url != currentChannel?.url }.let { idx ->
            if (idx >= 0) idx else 0
        }
        rvRecentStrip.scrollToPosition(focusIdx)
        rvRecentStrip.post {
            rvRecentStrip.findViewHolderForAdapterPosition(focusIdx)?.itemView?.requestFocus()
        }
        return true
    }

    private fun hideRecentStrip() {
        if (!isRecentStripVisible) return
        isRecentStripVisible = false
        mainHandler.removeCallbacks(hideRecentStripRunnable)
        currentFocus?.clearFocus()
        TvFocusAnimator.animateGlideDownOut(
            view = recentStripOverlay,
            scrim = bottomScrim,
            keepScrimVisible = isDvrVisible || isAvSyncVisible || isTimeshiftVisible || channelBanner.visibility == View.VISIBLE
        )
    }

    private fun scheduleRecentStripAutoHide() {
        mainHandler.removeCallbacks(hideRecentStripRunnable)
        mainHandler.postDelayed(hideRecentStripRunnable, RECENT_STRIP_HIDE_DELAY_MS)
    }

    private fun isSeekablePlaybackActive(): Boolean {
        val player = exoPlayer ?: return false
        if (!player.isCurrentMediaItemSeekable) return false
        val duration = player.duration
        if (isArchiveMode || isCurrentPlaybackVod) return true
        return duration != C.TIME_UNSET && duration > 15_000L
    }

    private fun handleProgressiveSeek(direction: Int, repeatCount: Int) {
        if (!isSeekablePlaybackActive()) {
            showDvrOverlay(focusPlayPause = false, focusQuickChips = false)
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (direction == progressiveSeekDirection && now - lastProgressiveSeekMs <= 900L) {
            progressiveSeekStreak++
        } else {
            progressiveSeekDirection = direction
            progressiveSeekStreak = 1
        }
        lastProgressiveSeekMs = now

        val tier = maxOf(progressiveSeekStreak, repeatCount + 1)
        val (stepMs, stepLabel) = when {
            tier >= 6 -> 300_000L to getString(if (direction < 0) R.string.seek_step_back_5m else R.string.seek_step_fwd_5m)
            tier >= 3 -> 60_000L to getString(if (direction < 0) R.string.seek_step_back_1m else R.string.seek_step_fwd_1m)
            else -> 10_000L to getString(if (direction < 0) R.string.seek_step_back_10s else R.string.seek_step_fwd_10s)
        }
        performTimeshiftSeek(direction * stepMs, stepLabel, focusPlayPause = !isTimeshiftVisible)
    }

    private fun performTimeshiftSeek(deltaMs: Long, stepLabel: String, focusPlayPause: Boolean) {
        val player = exoPlayer ?: return
        if (!player.isCurrentMediaItemSeekable) {
            showDvrOverlay(focusPlayPause = false, focusQuickChips = false)
            return
        }
        val duration = player.duration
        val target = (player.currentPosition + deltaMs).let { pos ->
            if (duration != C.TIME_UNSET && duration > 0L) pos.coerceIn(0L, duration) else pos.coerceAtLeast(0L)
        }
        isUserSeeking = true
        mainHandler.removeCallbacks(clearUserSeekingRunnable)
        mainHandler.postDelayed(clearUserSeekingRunnable, 3_500L)
        failoverManager.cancelBufferingMonitor()
        player.seekTo(target)
        showTimeshiftOverlay(stepLabel = stepLabel, focusPlayPause = focusPlayPause)
    }

    private fun showTimeshiftOverlay(stepLabel: String? = null, focusPlayPause: Boolean = true) {
        if (currentChannel == null) return
        closeDrawer()
        hideRecentStrip()
        hideDvrOverlay()
        hideAvSyncOverlay()
        hideBannerImmediate()
        isTimeshiftVisible = true
        TvFocusAnimator.animateGlideUpIn(timeshiftOverlay, bottomScrim)
        if (!stepLabel.isNullOrBlank()) {
            tvTimeshiftStepBadge.text = stepLabel
            tvTimeshiftStepBadge.visibility = View.VISIBLE
        } else {
            tvTimeshiftStepBadge.visibility = View.GONE
        }
        updateTimeshiftUi()

        mainHandler.removeCallbacks(timeshiftProgressTickRunnable)
        mainHandler.postDelayed(timeshiftProgressTickRunnable, 500L)

        if (exoPlayer?.isPlaying == true) {
            scheduleTimeshiftAutoHide()
        } else {
            mainHandler.removeCallbacks(hideTimeshiftRunnable)
        }

        if (focusPlayPause) {
            btnSeekPlayPause.post { btnSeekPlayPause.requestFocus() }
        }
    }

    private fun hideTimeshiftOverlay() {
        if (!isTimeshiftVisible) return
        isTimeshiftVisible = false
        mainHandler.removeCallbacks(hideTimeshiftRunnable)
        mainHandler.removeCallbacks(timeshiftProgressTickRunnable)
        progressiveSeekStreak = 0
        currentFocus?.clearFocus()
        TvFocusAnimator.animateGlideDownOut(
            view = timeshiftOverlay,
            scrim = bottomScrim,
            keepScrimVisible = isDvrVisible || isAvSyncVisible || isRecentStripVisible || channelBanner.visibility == View.VISIBLE
        )
    }

    private fun scheduleTimeshiftAutoHide() {
        mainHandler.removeCallbacks(hideTimeshiftRunnable)
        if (exoPlayer?.isPlaying == true) {
            mainHandler.postDelayed(hideTimeshiftRunnable, TIMESHIFT_HIDE_DELAY_MS)
        }
    }

    private fun updateTimeshiftUi() {
        val player = exoPlayer ?: return
        val channel = currentChannel ?: return
        tvTimeshiftTitle.text = if (isArchiveMode && !archiveTitle.isNullOrBlank()) {
            "${channel.name} — $archiveTitle"
        } else {
            channel.name
        }

        val isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        tvSeekPlayPause.text = if (isPlaying) getString(R.string.dvr_pause) else getString(R.string.dvr_play)
        ivSeekPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)

        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val position = player.currentPosition.coerceAtLeast(0L)
        if (duration > 0L) {
            pbTimeshiftSeek.progress = ((position * 1000L) / duration).toInt().coerceIn(0, 1000)
        } else {
            pbTimeshiftSeek.progress = 1000
        }

        val behindMs = if (!isArchiveMode && !isCurrentPlaybackVod && !isCastMode && duration > 0L) {
            (duration - position).coerceAtLeast(0L)
        } else {
            0L
        }
        val showReturnLive = isArchiveMode || (!isCurrentPlaybackVod && !isCastMode && behindMs > 5_000L)
        btnSeekReturnLive.visibility = if (showReturnLive) View.VISIBLE else View.GONE
        btnSeekFwd5m.nextFocusRightId = if (showReturnLive) R.id.btnSeekReturnLive else R.id.btnSeekFwd5m

        tvTimeshiftTime.text = when {
            isArchiveMode || isCurrentPlaybackVod || isCastMode -> {
                if (duration > 0L) "${formatDurationMs(position)} / ${formatDurationMs(duration)}"
                else formatDurationMs(position)
            }
            behindMs > 5_000L -> "-${formatDurationMs(behindMs)} / LIVE"
            else -> "LIVE"
        }
    }

    private fun adjustCurrentChannelAvSync(deltaMs: Int, reset: Boolean = false) {
        val ch = currentChannel ?: return
        val chUrl = ch.url
        val next = if (reset) {
            0
        } else {
            (preferencesManager.getChannelAvSyncOffsetMs(chUrl) + deltaMs)
                .coerceIn(AvSyncAudioProcessor.MIN_OFFSET_MS, AvSyncAudioProcessor.MAX_OFFSET_MS)
        }
        preferencesManager.setChannelAvSyncOffsetMs(chUrl, next)
        val bypassStateChanged = avSyncAudioProcessor.setOffsetMs(next)
        if (bypassStateChanged && activeStreamUrl.isNotEmpty()) {
            // Re-run audio pipeline configure() cleanly without fade veil when entering/leaving 0ms bypass
            val resumePos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
            if (isCurrentPlaybackVod || isCastMode) {
                pendingSubtitleResumePosMs = resumePos
            }
            prepareUrl(ch, activeStreamUrl, isRecovery = true)
        }
        updateAvSyncOverlayUi()
        if (isDvrVisible) {
            updateQuickChipsUi()
        }
    }

    private fun applySubtitleSyncOffset(newOffsetMs: Int, showBanner: Boolean = false) {
        val rawFile = activeRawSubtitleFile ?: return
        val ch = currentChannel ?: return
        val url = activeStreamUrl.ifEmpty { ch.url }
        if (url.isEmpty()) return

        val clamped = SubtitleSyncHelper.clampOffsetMs(newOffsetMs)
        activeSubtitleOffsetMs = clamped
        val shiftedFile = SubtitleSyncHelper.buildShiftedSubtitleFile(this, rawFile, clamped) ?: rawFile
        activeCustomSubtitleFile = shiftedFile

        val resumePos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        pendingSubtitleResumePosMs = if (isCurrentPlaybackVod || isCastMode) resumePos else 0L
        trackSelector?.let { sel ->
            sel.parameters = sel.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
        }
        prepareUrl(ch, url, isRecovery = true)
        updateAvSyncOverlayUi()
        if (isDvrVisible) {
            updateQuickChipsUi()
        }
        if (showBanner) {
            showBannerMessage(
                message = "${getString(R.string.sub_sync_title)}: ${SubtitleSyncHelper.formatOffsetSeconds(clamped)}",
                isError = false,
                autoHideMs = 2_200L
            )
        }
    }

    private fun updateAvSyncOverlayUi() {
        val ch = currentChannel
        if (isSubtitleSyncMode) {
            tvAvSyncChannel.text = activeCustomSubtitleLabel ?: ch?.name.orEmpty()
            tvAvSyncValue.text = SubtitleSyncHelper.formatOffsetSeconds(activeSubtitleOffsetMs)
        } else {
            tvAvSyncChannel.text = ch?.name.orEmpty()
            val ms = preferencesManager.getChannelAvSyncOffsetMs(ch?.url)
            tvAvSyncValue.text = formatAvSyncMs(ms)
        }
    }

    private fun formatAvSyncMs(ms: Int): String = if (ms > 0) "+$ms ms" else "$ms ms"

    private fun applyStatsVisibility(enabled: Boolean) {
        mainHandler.removeCallbacks(statsTickRunnable)
        if (enabled) {
            tvStatsOverlay.visibility = View.VISIBLE
            mainHandler.post(statsTickRunnable)
        } else {
            tvStatsOverlay.visibility = View.GONE
        }
    }

    private fun updateStatsOverlay() {
        val player = exoPlayer ?: return
        val vf = player.videoFormat
        val af = player.audioFormat

        val resLine = if (vf != null && vf.width > 0 && vf.height > 0) {
            val fps = if (vf.frameRate > 0f) String.format(Locale.US, " @ %.1f fps", vf.frameRate) else ""
            "Video: ${vf.width}x${vf.height}$fps"
        } else {
            "Video: — (Audio / Loading)"
        }

        val vCodec = vf?.codecs ?: vf?.sampleMimeType?.substringAfter("/") ?: "—"
        val vBitrate = if (vf != null && vf.bitrate > 0) {
            String.format(Locale.US, "%.2f Mbps", vf.bitrate / 1_000_000f)
        } else {
            "—"
        }

        val aCodec = af?.codecs ?: af?.sampleMimeType?.substringAfter("/") ?: "—"
        val aBitrate = if (af != null && af.bitrate > 0) "${af.bitrate / 1000} kbps" else "—"
        val aCh = currentAudioBadge ?: (af?.channelCount?.takeIf { it > 0 }?.let { "${it}ch" } ?: "—")

        val bufAheadSec = ((player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)) / 1000.0
        val uri = try {
            Uri.parse(activeStreamUrl)
        } catch (_: Exception) {
            null
        }
        val scheme = uri?.scheme?.uppercase(Locale.ROOT) ?: "—"
        val host = uri?.host ?: "—"
        val proto = when {
            activeStreamUrl.contains(".m3u8", ignoreCase = true) -> "$scheme HLS"
            activeStreamUrl.contains("mpegts", ignoreCase = true) -> "$scheme TS"
            else -> "$scheme Stream"
        }

        tvStatsOverlay.text = buildString {
            append(resLine).append('\n')
            append("VCodec: ").append(vCodec).append(" · ").append(vBitrate).append('\n')
            append("Audio:  ").append(aCodec).append(" · ").append(aCh).append(" · ").append(aBitrate).append('\n')
            append(String.format(Locale.US, "Buffer: %.1f s  |  %s", bufAheadSec, proto)).append('\n')
            append("Host:   ").append(host)
        }
    }

    private fun toggleAmbientMode() {
        if (isAmbientMode) {
            exitAmbientModeIfActive()
        } else {
            enterAmbientMode()
        }
    }

    private fun enterAmbientMode() {
        cancelIdleScreensaverTimer()
        cancelPendingZap()
        closeDrawer()
        hideRecentStrip()
        hideTimeshiftOverlay()
        hideDvrOverlay()
        hideAvSyncOverlay()
        hideBannerImmediate()
        isAmbientMode = true
        ambientShiftStep = 0
        pillBackupSource.visibility = View.GONE
        ambientContent.animate().cancel()
        ambientContent.alpha = 1f
        ambientContent.translationX = 0f
        ambientContent.translationY = 0f
        ambientOverlay.visibility = View.VISIBLE
        updateAmbientClockAndShift(animateDrift = false)
        mainHandler.removeCallbacks(ambientShiftRunnable)
        mainHandler.postDelayed(ambientShiftRunnable, AMBIENT_SHIFT_INTERVAL_MS)
    }

    private fun exitAmbientModeIfActive(): Boolean {
        if (!isAmbientMode) return false
        isAmbientMode = false
        mainHandler.removeCallbacks(ambientShiftRunnable)
        ambientContent.animate().cancel()
        eqAmbientWave.stop()
        ambientOverlay.visibility = View.GONE
        ambientContent.alpha = 1f
        ambientContent.translationX = 0f
        ambientContent.translationY = 0f
        updateBackupSourcePill()
        showChannelInfoBanner(errorMessage = null, autoHideMs = bannerAutoHideMs())
        return true
    }

    private fun updateAmbientMetadata() {
        tvAmbientClock.text = formatClock(System.currentTimeMillis())
        val ch = currentChannel
        tvAmbientChannel.text = when {
            ch == null -> getString(R.string.app_name)
            !isCastMode && ch.number > 0 -> "#${ch.number} · ${ch.name}"
            else -> ch.name
        }
        val currentProg = if (ch != null) {
            epgManager.getCurrentAndNext(ch.epgId, System.currentTimeMillis(), ch.name).first
        } else {
            null
        }
        if (currentProg != null && currentProg.title.isNotBlank()) {
            tvAmbientEpg.text = currentProg.title
            tvAmbientEpg.visibility = View.VISIBLE
        } else {
            tvAmbientEpg.visibility = View.GONE
        }
    }

    private fun updateAmbientClockAndShift(animateDrift: Boolean) {
        updateAmbientMetadata()

        val offsets = arrayOf(
            0f to 0f,
            -76f to -48f,
            82f to -36f,
            64f to 48f,
            -70f to 42f
        )
        val (dx, dy) = offsets[ambientShiftStep % offsets.size]
        ambientShiftStep++
        val density = resources.displayMetrics.density
        val targetX = dx * density
        val targetY = dy * density

        ambientContent.animate().cancel()
        if (!animateDrift) {
            ambientContent.alpha = 1f
            ambientContent.translationX = targetX
            ambientContent.translationY = targetY
            return
        }

        ambientContent.animate()
            .alpha(0f)
            .setDuration(300L)
            .withEndAction {
                if (!isAmbientMode || isFinishing || isDestroyed) return@withEndAction
                ambientContent.translationX = targetX
                ambientContent.translationY = targetY
                ambientContent.animate()
                    .alpha(1f)
                    .setDuration(420L)
                    .start()
            }
            .start()
    }

    private fun setupTouchControls() {
        drawerLeftPane.isClickable = true
        drawerRightPane.isClickable = true
        drawerScrim.setOnClickListener {
            if (isDrawerOpen) {
                closeDrawer()
            }
        }
        val touchHelper = TouchGestureHelper(
            context = this,
            allowBrightnessVolumeSwipes = deviceProfile.supportsTouchBrightnessVolumeGestures,
            callbacks = object : TouchGestureHelper.Callbacks {
                override fun isAmbientMode(): Boolean = isAmbientMode
                override fun exitAmbientModeIfActive(): Boolean = this@MainActivity.exitAmbientModeIfActive()
                override fun isDrawerOpen(): Boolean = this@MainActivity.isDrawerOpen
                override fun isSeekablePlayback(): Boolean = this@MainActivity.isSeekablePlaybackActive()

                override fun onSingleTapLiveVideo() {
                    cancelIdleScreensaverTimer()
                    if (isRecentStripVisible) {
                        hideRecentStrip()
                        return
                    }
                    if (isTimeshiftVisible) {
                        hideTimeshiftOverlay()
                        return
                    }
                    if (isAvSyncVisible) {
                        hideAvSyncOverlay()
                        return
                    }
                    if (isDvrVisible) {
                        hideDvrOverlay()
                    } else {
                        showDvrOverlay(focusPlayPause = false, focusQuickChips = false, fromTouch = true)
                    }
                }

                override fun onOpenDrawerFromEdgeSwipe() {
                    cancelIdleScreensaverTimer()
                    if (!isDrawerOpen) {
                        openDrawer()
                    }
                }

                override fun onDoubleTapSeek(direction: Int) {
                    cancelIdleScreensaverTimer()
                    seekRelativeMs(direction * 10_000L)
                    val label = if (direction < 0) {
                        getString(R.string.touch_seek_back_10)
                    } else {
                        getString(R.string.touch_seek_fwd_10)
                    }
                    showTouchAdjustPill(label, autoHideMs = 900L)
                }

                override fun getCurrentBrightnessFraction(): Float {
                    val winBrightness = window.attributes.screenBrightness
                    if (winBrightness in 0.0f..1.0f) return winBrightness
                    return try {
                        val sys = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                        (sys / 255f).coerceIn(0.05f, 1.0f)
                    } catch (_: Throwable) {
                        0.5f
                    }
                }

                override fun onApplyBrightnessFraction(fraction: Float) {
                    val clamped = fraction.coerceIn(0.05f, 1.0f)
                    val lp = window.attributes
                    lp.screenBrightness = clamped
                    window.attributes = lp
                    val pct = (clamped * 100f).toInt().coerceIn(5, 100)
                    showTouchAdjustPill(getString(R.string.touch_brightness_label, pct), autoHideMs = null)
                }

                override fun getCurrentVolumeFraction(): Float {
                    return try {
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
                        curVol.toFloat() / maxVol.toFloat()
                    } catch (_: Throwable) {
                        0.5f
                    }
                }

                override fun onApplyVolumeFraction(fraction: Float) {
                    val clamped = fraction.coerceIn(0.0f, 1.0f)
                    try {
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val targetVol = (clamped * maxVol + 0.5f).toInt().coerceIn(0, maxVol)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                        val pct = ((targetVol * 100f) / maxVol).toInt().coerceIn(0, 100)
                        showTouchAdjustPill(getString(R.string.touch_volume_label, pct), autoHideMs = null)
                    } catch (_: Throwable) {
                        // Ignore OEM restricted AudioManager
                    }
                }

                override fun onTouchAdjustmentFinished() {
                    scheduleTouchAdjustPillHide(900L)
                }
            }
        )
        playerView.setOnTouchListener(touchHelper)
    }

    private fun showTouchAdjustPill(text: String, autoHideMs: Long?) {
        if (!::pillTouchAdjust.isInitialized) return
        mainHandler.removeCallbacks(hideTouchAdjustPillRunnable)
        pillTouchAdjust.text = text
        pillTouchAdjust.visibility = View.VISIBLE
        if (autoHideMs != null) {
            scheduleTouchAdjustPillHide(autoHideMs)
        }
    }

    private fun scheduleTouchAdjustPillHide(delayMs: Long) {
        mainHandler.removeCallbacks(hideTouchAdjustPillRunnable)
        mainHandler.postDelayed(hideTouchAdjustPillRunnable, delayMs)
    }

    private fun showDvrOverlay(
        focusPlayPause: Boolean = true,
        focusQuickChips: Boolean = false,
        fromTouch: Boolean = false
    ) {
        if (currentChannel == null) return
        closeDrawer()
        hideRecentStrip()
        hideTimeshiftOverlay()
        hideAvSyncOverlay()
        hideBannerImmediate()
        isDvrVisible = true
        isDvrOpenedByTouch = fromTouch && deviceProfile.hasTouchscreen
        btnQuickTouchMenu.visibility = if (isDvrOpenedByTouch) View.VISIBLE else View.GONE
        btnQuickRecall.nextFocusLeftId = if (isDvrOpenedByTouch) R.id.btnQuickTouchMenu else R.id.btnQuickRecall
        TvFocusAnimator.animateGlideUpIn(dvrOverlay, bottomScrim)
        updateDvrUi()
        updateQuickChipsUi()

        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        mainHandler.postDelayed(dvrProgressTickRunnable, 500L)

        if (exoPlayer?.isPlaying == true) {
            scheduleDvrAutoHide()
        } else {
            mainHandler.removeCallbacks(hideDvrRunnable)
        }

        if (focusQuickChips) {
            btnQuickRecall.post { btnQuickRecall.requestFocus() }
        } else if (focusPlayPause) {
            btnDvrPlayPause.post { btnDvrPlayPause.requestFocus() }
        }
    }

    private fun hideDvrOverlay() {
        if (!isDvrVisible) return
        isDvrVisible = false
        isDvrOpenedByTouch = false
        btnQuickTouchMenu.visibility = View.GONE
        btnQuickRecall.nextFocusLeftId = R.id.btnQuickRecall
        mainHandler.removeCallbacks(hideDvrRunnable)
        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        currentFocus?.clearFocus()
        TvFocusAnimator.animateGlideDownOut(
            view = dvrOverlay,
            scrim = bottomScrim,
            keepScrimVisible = isAvSyncVisible || isRecentStripVisible || isTimeshiftVisible || channelBanner.visibility == View.VISIBLE
        )
    }

    private fun scheduleDvrAutoHide() {
        mainHandler.removeCallbacks(hideDvrRunnable)
        if (exoPlayer?.isPlaying == true) {
            mainHandler.postDelayed(hideDvrRunnable, DVR_HIDE_DELAY_MS)
        }
    }

    private fun updateDvrUi() {
        val player = exoPlayer ?: return
        val channel = currentChannel ?: return

        tvDvrChannel.text = if (isArchiveMode && !archiveTitle.isNullOrBlank()) {
            "${channel.name} — $archiveTitle"
        } else {
            channel.name
        }

        val metaParts = listOfNotNull(currentResolutionBadge, currentAudioBadge)
        if (metaParts.isNotEmpty()) {
            tvDvrMeta.text = metaParts.joinToString(" · ")
            tvDvrMeta.visibility = View.VISIBLE
        } else {
            tvDvrMeta.visibility = View.GONE
        }

        val isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        tvDvrPlayPause.text = if (isPlaying) getString(R.string.dvr_pause) else getString(R.string.dvr_play)
        ivDvrPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)

        btnQuickRestartVod.visibility = if (isCurrentPlaybackVod) View.VISIBLE else View.GONE
        btnDvrRew60.nextFocusLeftId = if (isCurrentPlaybackVod) R.id.btnQuickRestartVod else R.id.btnDvrRew60

        val seekable = player.isCurrentMediaItemSeekable
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val position = player.currentPosition.coerceAtLeast(0L)

        if (seekable && duration > 0L) {
            dvrSeekRow.visibility = View.VISIBLE
            val progress = ((position * 1000L) / duration).toInt().coerceIn(0, 1000)
            pbDvrSeek.progress = progress

            if (isCastMode) {
                tvDvrStatus.text = getString(R.string.epg_tag_cast)
                tvDvrStatus.setBackgroundResource(R.drawable.bg_meta_badge)
                tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                tvDvrTime.text = "${formatDurationMs(position)} / ${formatDurationMs(duration)}"
            } else if (isArchiveMode) {
                tvDvrStatus.text = getString(R.string.dvr_archive_badge)
                tvDvrStatus.setBackgroundResource(R.drawable.bg_meta_badge)
                tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                tvDvrTime.text = "${formatDurationMs(position)} / ${formatDurationMs(duration)}"
            } else {
                val behindMs = (duration - position).coerceAtLeast(0L)
                if (behindMs <= 5_000L) {
                    tvDvrStatus.text = getString(R.string.dvr_live)
                    tvDvrStatus.setBackgroundResource(R.drawable.bg_pill_live)
                    tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.live_red))
                    tvDvrTime.text = "LIVE"
                } else {
                    tvDvrStatus.text = "-${formatDurationMs(behindMs)}"
                    tvDvrStatus.setBackgroundResource(R.drawable.bg_meta_badge)
                    tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                    tvDvrTime.text = "-${formatDurationMs(behindMs)} / LIVE"
                }
            }
        } else {
            dvrSeekRow.visibility = View.GONE
            if (isCastMode) {
                tvDvrStatus.text = getString(R.string.epg_tag_cast)
                tvDvrStatus.setBackgroundResource(R.drawable.bg_meta_badge)
                tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            } else if (isArchiveMode) {
                tvDvrStatus.text = getString(R.string.dvr_archive_badge)
                tvDvrStatus.setBackgroundResource(R.drawable.bg_meta_badge)
                tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            } else {
                tvDvrStatus.text = getString(R.string.dvr_live_only)
                tvDvrStatus.setBackgroundResource(R.drawable.bg_meta_badge)
                tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            }
        }
    }

    private fun togglePlayPause(showBar: Boolean) {
        val player = exoPlayer ?: return
        if (player.isPlaying || player.playWhenReady) {
            saveActiveVodProgressIfNeeded()
            player.playWhenReady = false
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                currentChannel?.let {
                    prepareUrl(it, failoverManager.currentStreamUrl ?: it.url)
                }
            } else {
                player.playWhenReady = true
                player.play()
            }
        }
        if (showBar) {
            showDvrOverlay(focusPlayPause = !isDvrVisible, focusQuickChips = false)
        }
    }

    private fun saveActiveVodProgressIfNeeded(forceCompletedCheck: Boolean = false) {
        val player = exoPlayer ?: return
        val url = activeStreamUrl.takeIf { it.isNotBlank() } ?: return
        val dur = player.duration
        val isVod = isCurrentPlaybackVod || vodResumeManager.isVodPlayback(
            url = url,
            isCurrentMediaItemLive = player.isCurrentMediaItemLive,
            durationMs = dur,
            isArchiveMode = isArchiveMode
        )
        if (!isVod || dur == C.TIME_UNSET || dur <= 0L) return
        val pos = if (forceCompletedCheck) dur else player.currentPosition.coerceAtLeast(0L)
        if (vodResumeManager.saveProgress(url, currentChannel?.name, pos, dur)) {
            if (!isFinishing && !isDestroyed) {
                rebuildVisibleChannelsAndCategories()
                if (isDrawerOpen && drawerController.browsingCategoryKey == DrawerController.KEY_CONTINUE_WATCHING) {
                    drawerController.updateBrowsingChannels(DrawerController.KEY_CONTINUE_WATCHING)
                }
            }
        }
    }

    private fun showVodResumePill(positionMs: Long) {
        if (isIntroVisible || isAmbientMode) return
        tvVodResumePill.text = getString(
            R.string.msg_vod_resumed,
            vodResumeManager.formatTimestamp(positionMs)
        )
        pillVodResume.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideVodResumePillRunnable)
        mainHandler.postDelayed(hideVodResumePillRunnable, VOD_RESUME_PILL_MS)
    }

    private fun restartCurrentVodFromBeginning() {
        val player = exoPlayer ?: return
        val url = activeStreamUrl
        pendingVodResumeUrl = null
        pendingVodResumePositionMs = 0L
        vodResumeAppliedForUrl = url
        mainHandler.removeCallbacks(hideVodResumePillRunnable)
        pillVodResume.visibility = View.GONE
        if (url.isNotBlank()) {
            vodResumeManager.removeItem(url)
            rebuildVisibleChannelsAndCategories()
        }
        player.seekTo(0L)
        player.playWhenReady = true
        player.play()
        showBannerMessage(
            message = getString(R.string.msg_vod_restarted),
            isError = false,
            autoHideMs = 2_000L
        )
    }

    private fun handleVoiceQuery(rawQuery: String, lang: String): JSONObject {
        val q = rawQuery.trim()
        val lower = q.lowercase(Locale.ROOT)
        val resp = JSONObject().put("ok", true).put("lang", lang)

        // 1. Direct voice commands (Georgian, Russian, English)
        val cmdAction: Pair<String, String>? = when {
            lower.contains("წინა არხ") || lower == "წინა" || lower.contains("recall") ||
                lower.contains("предыдущ") || lower.contains("previous") -> "recall" to "წინა არხი"
            lower.contains("გააჩერ") || lower.contains("პაუზ") || lower.contains("пауз") ||
                lower == "pause" || lower == "stop" || lower == "стоп" -> "pause" to "პაუზა"
            lower.contains("გააგრძელ") || lower.contains("продолж") ||
                lower == "play" || lower == "resume" -> "play" to "გაგრძელება"
            lower.contains("ხმამაღლ") || lower.contains("აუწიე") || lower.contains("громч") ||
                lower.contains("volume up") || lower.contains("louder") -> "vol_up" to "ხმა +"
            lower.contains("ჩუმად") || lower.contains("დაუწიე") || lower.contains("тиш") ||
                lower.contains("volume down") || lower.contains("quieter") -> "vol_down" to "ხმა -"
            lower.contains("გათიშე ხმა") || lower.contains("без звук") || lower == "mute" -> "mute" to "Mute"
            lower.contains("ღამის ფილტრ") || lower.contains("ღამის რეჟიმ") ||
                lower.contains("ночной фильтр") || lower.contains("night dimmer") -> "night" to "ღამის ფილტრი"
            lower.contains("თბილი ფილტრ") || lower.contains("тёпл") || lower.contains("тепл") ||
                lower.contains("warm filter") -> "warm_filter" to "თბილი ფილტრი"
            lower.contains("ღამის ხმა") || lower.contains("ночной звук") ||
                lower.contains("night audio") -> "night_audio" to "ღამის ხმა"
            lower.contains("720p") || lower == "720" || lower.contains("დაბალი ინტერნეტ") ||
                lower.contains("низкий интернет") || lower.contains("low internet") -> "low_internet" to "720p რეჟიმი"
            lower.contains("ახლა გადის") || lower.contains("რა გადის") ||
                lower.contains("что идет") || lower.contains("что идёт") || lower.contains("on now") -> "on_now" to "რა გადის ახლა?"
            else -> null
        }

        if (cmdAction != null) {
            val (action, label) = cmdAction
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                when (action) {
                    "pause" -> {
                        saveActiveVodProgressIfNeeded()
                        exoPlayer?.let { p ->
                            p.playWhenReady = false
                            p.pause()
                        }
                    }
                    "play" -> {
                        exoPlayer?.let { p ->
                            p.playWhenReady = true
                            p.play()
                        }
                    }
                    "vol_up" -> {
                        adjustVolume(AudioManager.ADJUST_RAISE)
                        adjustVolume(AudioManager.ADJUST_RAISE)
                    }
                    "vol_down" -> {
                        adjustVolume(AudioManager.ADJUST_LOWER)
                        adjustVolume(AudioManager.ADJUST_LOWER)
                    }
                    else -> webRemoteController.onRemoteCommand(action)
                }
            }
            return resp.put("type", "command").put("message", label).put("results", JSONArray())
        }

        // Strip common Georgian/Russian/English trigger verbs before channel/EPG lookup
        val stripped = lower
            .replace(Regex("^(ჩართე|გადართე|გახსენი|მაჩვენე|включи|переключи на|открой|покажи|switch to|turn on|play|watch)\\s+"), "")
            .trim()
            .ifEmpty { lower }

        // 1b. Direct global channel number match (e.g. "12", "#12", "არხი 12", "channel 12")
        val numberMatch = Regex("^(?:(?:არხი|канал|channel)\\s*)?#?(\\d{1,4})$").matchEntire(stripped)
        if (numberMatch != null) {
            val targetNum = numberMatch.groupValues[1].toIntOrNull()
            if (targetNum != null && targetNum > 0) {
                val byNum = masterNumberedChannels.firstOrNull { it.number == targetNum }
                if (byNum != null) {
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        exitAmbientModeIfActive()
                        closeDrawer()
                        hideDvrOverlay()
                        hideAvSyncOverlay()
                        cancelPendingZap()
                        tuneToChannelNumber(targetNum)
                    }
                    return resp
                        .put("type", "channel")
                        .put("message", "ჩართულია: #$targetNum ${byNum.name}")
                        .put("results", JSONArray())
                } else {
                    return resp
                        .put("ok", false)
                        .put("type", "none")
                        .put("message", getString(R.string.msg_channel_not_found, targetNum))
                        .put("results", JSONArray())
                }
            }
        }

        val snapshot = visibleChannels
        val tokens = stripped.split(Regex("\\s+")).filter { it.length >= 2 }

        // 2. Exact & fuzzy channel match
        val matchedChannel = snapshot.firstOrNull { it.name.lowercase(Locale.ROOT) == stripped }
            ?: snapshot.firstOrNull { it.name.lowercase(Locale.ROOT).startsWith(stripped) }
            ?: snapshot.firstOrNull { it.name.lowercase(Locale.ROOT).contains(stripped) }
            ?: if (tokens.isNotEmpty()) {
                snapshot.maxByOrNull { ch ->
                    val cname = ch.name.lowercase(Locale.ROOT)
                    tokens.count { tok -> cname.contains(tok) }
                }?.takeIf { ch ->
                    val cname = ch.name.lowercase(Locale.ROOT)
                    tokens.count { tok -> cname.contains(tok) } > 0
                }
            } else {
                null
            }

        if (matchedChannel != null) {
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                exitAmbientModeIfActive()
                closeDrawer()
                hideDvrOverlay()
                hideAvSyncOverlay()
                cancelPendingZap()
                playChannel(matchedChannel, recordPrevious = true, showBanner = true)
            }
            return resp
                .put("type", "channel")
                .put("message", "ჩართულია: ${matchedChannel.name}")
                .put("results", JSONArray())
        }

        // 3. Live & upcoming EPG program search across all channels
        val epgMatches = epgManager.searchPrograms(snapshot, stripped, maxResults = 10)
        if (epgMatches.isNotEmpty()) {
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            val arr = JSONArray()
            for (m in epgMatches) {
                arr.put(
                    JSONObject()
                        .put("title", m.program.title)
                        .put("channelName", m.channel.name)
                        .put("url", m.channel.url)
                        .put("time", fmt.format(Date(m.program.startMs)))
                        .put("isLive", m.isLive)
                )
            }
            val top = epgMatches.first()
            if (top.isLive) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    exitAmbientModeIfActive()
                    closeDrawer()
                    hideDvrOverlay()
                    hideAvSyncOverlay()
                    cancelPendingZap()
                    playChannel(top.channel, recordPrevious = true, showBanner = true)
                }
                return resp
                    .put("type", "epg_live")
                    .put("message", "LIVE: ${top.program.title} (${top.channel.name})")
                    .put("results", arr)
            }
            return resp
                .put("type", "epg_results")
                .put("message", "მოიძებნა ${epgMatches.size} გადაცემა (აირჩიეთ სიიდან)")
                .put("results", arr)
        }

        return resp
            .put("type", "not_found")
            .put("message", "„$q“ — არხი ან გადაცემა ვერ მოიძებნა")
            .put("results", JSONArray())
    }

    private fun seekRelativeMs(deltaMs: Long) {
        val player = exoPlayer ?: return
        if (!player.isCurrentMediaItemSeekable) {
            showDvrOverlay(focusPlayPause = false, focusQuickChips = false)
            return
        }
        val duration = player.duration
        val target = (player.currentPosition + deltaMs).let { pos ->
            if (duration != C.TIME_UNSET && duration > 0L) {
                pos.coerceIn(0L, duration)
            } else {
                pos.coerceAtLeast(0L)
            }
        }
        isUserSeeking = true
        mainHandler.removeCallbacks(clearUserSeekingRunnable)
        mainHandler.postDelayed(clearUserSeekingRunnable, 3_500L)
        failoverManager.cancelBufferingMonitor()
        player.seekTo(target)
        showDvrOverlay(focusPlayPause = false, focusQuickChips = false)
    }

    private fun returnToLive() {
        val player = exoPlayer ?: return
        val channel = currentChannel ?: return
        if (isArchiveMode) {
            isArchiveMode = false
            archiveTitle = null
            prepareAndPlay(channel, 0)
        } else {
            player.seekToDefaultPosition()
            player.playWhenReady = true
            player.play()
        }
        if (isDvrVisible) {
            updateDvrUi()
        } else {
            showBannerMessage(
                message = getString(R.string.msg_live_returned),
                isError = false,
                autoHideMs = 2_000L
            )
        }
    }

    private fun formatDurationMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    private fun adjustVolume(direction: Int) {
        try {
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                direction,
                AudioManager.FLAG_SHOW_UI
            )
        } catch (_: Exception) {
            // Ignore on restricted firmware
        }
    }

    private fun applyAspectRatioMode(mode: Int) {
        playerConfigHelper.applyAspectRatioMode(playerView, mode, lastNaturalAspectRatio)
    }

    private fun applyTrackParameters(clearAudioOverride: Boolean = false) {
        playerConfigHelper.applyTrackSelectionParameters(
            selector = trackSelector,
            maxHeight = preferencesManager.getMaxVideoHeight(),
            lowInternet = preferencesManager.isLowInternetModeEnabled(),
            preferredLangPreset = preferencesManager.getPreferredLanguagePreset(),
            clearAudioOverride = clearAudioOverride,
            sessionStallCap720p = autoStallGuard.isSessionCapped,
            isLowRamDevice = deviceProfile.isLowRamTier,
            autoQualityTier = autoQualityController.currentTier
        )
    }

    private fun refreshHealthStatusInBackground() {
        healthStatusManager.fetchAsync(backgroundExecutor) {
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (rawAllChannels.isNotEmpty()) {
                    val wasFocusInCategories = isDrawerOpen && drawerController.isFocusInside(rvCategories)
                    val wasFocusOnRefresh = isDrawerOpen && currentFocus === btnDrawerRefresh
                    rebuildVisibleChannelsAndCategories()
                    refreshActiveAndBrowsingLists(wasFocusInCategories, wasFocusOnRefresh)
                }
            }
        }
    }

    private fun schedulePeriodicPlaylistHealthSync() {
        mainHandler.removeCallbacks(periodicPlaylistHealthSyncRunnable)
        if (isFinishing || isDestroyed) return
        mainHandler.postDelayed(
            periodicPlaylistHealthSyncRunnable,
            PlaylistRepository.PERIODIC_PLAYLIST_SYNC_INTERVAL_MS
        )
    }

    private fun refreshPlaylistAndHealthSilently() {
        if (isLoadingPlaylist || isFinishing || isDestroyed || networkWatchdog.isOffline()) return
        refreshHealthStatusInBackground()
        val requestUrl = "$PLAYLIST_URL?t=${System.currentTimeMillis()}"
        val customM3uUrls = preferencesManager.getCustomM3uUrls()
        val customChannels = preferencesManager.getCustomChannels()
        val extraProfiles = playlistProfileManager.getProfiles()
        val activeProfileId = playlistProfileManager.getActiveProfileId()
        backgroundExecutor.execute {
            val result = playlistRepository.fetchPlaylistBundle(
                primaryJsonUrl = requestUrl,
                userM3uUrls = customM3uUrls,
                customChannels = customChannels,
                extraProfiles = extraProfiles,
                activeProfileId = activeProfileId
            )
            if (!result.fromNetwork || result.channels.isEmpty()) return@execute
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                val wasFocusInCategories = isDrawerOpen && drawerController.isFocusInside(rvCategories)
                val wasFocusOnRefresh = isDrawerOpen && currentFocus === btnDrawerRefresh
                rawAllChannels = result.channels
                rebuildVisibleChannelsAndCategories()
                refreshActiveAndBrowsingLists(wasFocusInCategories, wasFocusOnRefresh)
            }
        }
    }

    private fun loadPlaylist(isManualRefresh: Boolean) {
        if (isLoadingPlaylist) return
        isLoadingPlaylist = true

        if (isManualRefresh) {
            refreshHealthStatusInBackground()
            showBannerMessage(
                message = getString(R.string.msg_refreshing),
                isError = false,
                autoHideMs = bannerAutoHideMs()
            )
        } else if (!isIntroVisible) {
            setTopLoaderActive(true)
        }

        val requestUrl = "$PLAYLIST_URL?t=${System.currentTimeMillis()}"
        val customM3uUrls = preferencesManager.getCustomM3uUrls()
        val customChannels = preferencesManager.getCustomChannels()
        val extraProfiles = playlistProfileManager.getProfiles()
        val activeProfileId = playlistProfileManager.getActiveProfileId()

        networkExecutor.execute {
            val result = playlistRepository.fetchPlaylistBundle(
                primaryJsonUrl = requestUrl,
                userM3uUrls = customM3uUrls,
                customChannels = customChannels,
                extraProfiles = extraProfiles,
                activeProfileId = activeProfileId
            )
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                isLoadingPlaylist = false
                applyLoadedPlaylist(result, isManualRefresh)
            }
        }
    }

    private fun applyLoadedPlaylist(
        result: PlaylistRepository.FetchResult,
        isManualRefresh: Boolean
    ) {
        val wasFocusInCategories = isDrawerOpen && drawerController.isFocusInside(rvCategories)
        val wasFocusOnRefresh = isDrawerOpen && currentFocus === btnDrawerRefresh

        if (result.fromNetwork && result.channels.isNotEmpty()) {
            rawAllChannels = result.channels
            rebuildVisibleChannelsAndCategories()
            refreshActiveAndBrowsingLists(wasFocusInCategories, wasFocusOnRefresh)
            if (isManualRefresh || stage3Initialized) {
                loadEpgInBackground(
                    epgUrls = result.epgUrls.ifEmpty { EpgManager.DEFAULT_EPG_MIRRORS },
                    forceNetwork = isManualRefresh,
                    notifyUser = isManualRefresh
                )
            } else {
                // Stage 3 defers EPG parsing until after the first video frame renders
                pendingDeferredEpgUrls = result.epgUrls.ifEmpty { EpgManager.DEFAULT_EPG_MIRRORS }
                activeEpgUrls = pendingDeferredEpgUrls
            }

            if (isManualRefresh) {
                currentChannel?.let { playing ->
                    val updated = masterNumberedChannels.firstOrNull { it.url == playing.url }
                    if (updated != null) {
                        currentChannel = updated
                    }
                }
                showBannerMessage(
                    message = getString(R.string.msg_refresh_success, visibleChannels.size),
                    isError = false,
                    autoHideMs = bannerAutoHideMs()
                )
            } else {
                startInitialPlayback()
            }
        } else {
            if (rawAllChannels.isEmpty()) {
                val fallback = playlistRepository.getFallbackChannels()
                val custom = preferencesManager.getCustomChannels()
                rawAllChannels = (fallback + custom).distinctBy { it.url }
                rebuildVisibleChannelsAndCategories()
                refreshActiveAndBrowsingLists(wasFocusInCategories, wasFocusOnRefresh)
            }

            if (isManualRefresh) {
                showBannerMessage(
                    message = getString(R.string.msg_refresh_failed),
                    isError = true,
                    autoHideMs = bannerAutoHideMs()
                )
            } else {
                startInitialPlayback()
            }
        }
    }

    private fun schedulePeriodicEpgRefresh() {
        mainHandler.removeCallbacks(epgPeriodicRefreshRunnable)
        if (isFinishing || isDestroyed) return
        mainHandler.postDelayed(epgPeriodicRefreshRunnable, EpgManager.PERIODIC_REFRESH_INTERVAL_MS)
    }

    private fun notifyEpgUiUpdated() {
        if (isFinishing || isDestroyed) return
        if (channelBanner.visibility == View.VISIBLE) {
            refreshLiveBannerMetadata()
        }
        if (isDrawerOpen) {
            channelAdapter.refreshEpg()
            drawerController.refreshEpgPreview()
        }
        if (isAmbientMode) {
            updateAmbientMetadata()
        }
        MenuDialogs.notifyEpgRefreshed()
        if (settingsHubController?.isShowing() == true) {
            settingsHubController?.refreshLive(restoreOptionFocus = false)
        }
    }

    private fun loadEpgInBackground(
        epgUrls: List<String>,
        forceNetwork: Boolean = false,
        notifyUser: Boolean = false
    ) {
        val resolvedUrls = epgUrls.ifEmpty { activeEpgUrls }.ifEmpty { EpgManager.DEFAULT_EPG_MIRRORS }
        activeEpgUrls = resolvedUrls
        if (isEpgRefreshInFlight && !forceNetwork) return

        val allowedIds = HashSet<String>()
        val channelNames = ArrayList<String>(rawAllChannels.size)
        var maxCatchupDays = 0
        for (ch in rawAllChannels) {
            if (!ch.epgId.isNullOrBlank()) {
                allowedIds.add(ch.epgId)
            }
            if (ch.name.isNotBlank()) {
                channelNames.add(ch.name)
            }
            if (ch.catchupDays > maxCatchupDays) {
                maxCatchupDays = ch.catchupDays
            }
        }
        if (allowedIds.isEmpty() && channelNames.isEmpty()) return

        val pastHours = if (maxCatchupDays > 0) (maxCatchupDays * 24).coerceAtMost(72) else 2
        isEpgRefreshInFlight = true
        mainHandler.removeCallbacks(epgRetryRunnable)

        backgroundExecutor.execute {
            try {
                // Phase 1: Instant disk cache restore so EPG shows immediately if valid
                if (!forceNetwork && epgManager.getLoadedChannelCount() == 0) {
                    val cached = epgManager.loadFromCacheIfAvailable(
                        allowedEpgIds = allowedIds,
                        channelNames = channelNames,
                        maxPastHours = pastHours
                    )
                    if (cached.success) {
                        mainHandler.post { notifyEpgUiUpdated() }
                    }
                }

                // Phase 2: Refresh from HTTPS mirrors when forced, empty, or older than 4 hours
                val result = if (forceNetwork || epgManager.isStale()) {
                    epgManager.loadEpg(
                        epgUrls = resolvedUrls,
                        allowedEpgIds = allowedIds,
                        maxPastHours = pastHours,
                        channelNames = channelNames,
                        forceNetwork = forceNetwork
                    )
                } else {
                    EpgManager.LoadResult(
                        success = true,
                        loadedChannels = epgManager.getLoadedChannelCount(),
                        activePrograms = 1,
                        fromCache = true,
                        status = EpgManager.Status.READY
                    )
                }

                mainHandler.post {
                    isEpgRefreshInFlight = false
                    if (isFinishing || isDestroyed) return@post
                    notifyEpgUiUpdated()
                    schedulePeriodicEpgRefresh()

                    if (result.success) {
                        epgRetryAttempt = 0
                        if (notifyUser) {
                            showBannerMessage(
                                message = getString(R.string.msg_epg_refresh_success, result.loadedChannels),
                                isError = false,
                                autoHideMs = bannerAutoHideMs()
                            )
                        }
                    } else {
                        if (epgRetryAttempt < EPG_RETRY_DELAYS_MS.size) {
                            val delay = EPG_RETRY_DELAYS_MS[epgRetryAttempt++]
                            mainHandler.postDelayed(epgRetryRunnable, delay)
                        }
                        if (notifyUser) {
                            showBannerMessage(
                                message = getString(R.string.msg_epg_refresh_failed),
                                isError = false,
                                autoHideMs = bannerAutoHideMs()
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                mainHandler.post {
                    isEpgRefreshInFlight = false
                    if (isFinishing || isDestroyed) return@post
                    if (epgRetryAttempt < EPG_RETRY_DELAYS_MS.size) {
                        val delay = EPG_RETRY_DELAYS_MS[epgRetryAttempt++]
                        mainHandler.postDelayed(epgRetryRunnable, delay)
                    }
                    schedulePeriodicEpgRefresh()
                }
            }
        }
    }

    private fun startInitialPlayback() {
        val list = visibleChannels.ifEmpty { masterNumberedChannels }
        if (list.isEmpty()) {
            setTopLoaderActive(false)
            dismissFastSplashOverlay()
            markIntroContentReady()
            return
        }
        val configuredStartupUrl = preferencesManager.getStartupChannelUrl()
        val lastUrl = preferencesManager.getLastChannelUrl()
        val initialChannel = list.firstOrNull { !configuredStartupUrl.isNullOrBlank() && it.url == configuredStartupUrl }
            ?: list.firstOrNull { it.url == lastUrl }
            ?: list.first()
        drawerController.activeCategoryKey = DrawerController.KEY_ALL
        drawerController.currentPlaybackList = list
        playChannel(initialChannel, recordPrevious = false, showBanner = true)
    }

    private fun rebuildVisibleChannelsAndCategories() {
        drawerController.rebuildVisibleChannelsAndCategories()
        if (!isCastMode) {
            currentChannel?.let { playing ->
                val synced = drawerController.masterNumberedChannels.firstOrNull { it.url == playing.url }
                if (synced != null) {
                    currentChannel = synced
                }
            }
        }
    }

    private fun refreshActiveAndBrowsingLists(
        wasFocusInCategories: Boolean = false,
        wasFocusOnRefresh: Boolean = false
    ) {
        drawerController.refreshActiveAndBrowsingLists(wasFocusInCategories, wasFocusOnRefresh)
    }

    private fun playChannel(
        channel: Channel,
        recordPrevious: Boolean = true,
        showBanner: Boolean = true
    ) {
        val resolvedChannel = if (channel.number > 0) {
            channel
        } else if (::drawerController.isInitialized) {
            drawerController.resolveNumberedChannel(channel)
        } else {
            channel
        }
        saveActiveVodProgressIfNeeded()
        cancelPendingZap()
        val wasCast = isCastMode
        recallManager.onChannelCommitted(resolvedChannel, recordPrevious, wasCast)

        currentChannel = resolvedChannel
        autoQualityController.resetForChannel(resolvedChannel.url, SystemClock.elapsedRealtime())
        autoStallGuard.resetForChannel(resolvedChannel.url)
        if (::freezeWatchdog.isInitialized) freezeWatchdog.resetForChannel()
        hasRenderedFrameForCurrentTune = false
        silentReconnectAttempts = 0
        midPlaybackBufferingRebufferCounted = false
        mainHandler.removeCallbacks(silentReconnectRunnable)
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
        watchStatsManager.onPlaybackPausedOrStopped()
        val initialStreamUrl = failoverManager.resetForChannel(resolvedChannel)
        stallReconnectAttempted = false
        isArchiveMode = false
        isCastMode = false
        isCurrentPlaybackVod = vodResumeManager.isLikelyVodUrl(channel.url)
        archiveTitle = null
        activeRawSubtitleFile = null
        activeCustomSubtitleFile = null
        activeCustomSubtitleLabel = null
        activeSubtitleOffsetMs = 0
        pendingSubtitleResumePosMs = 0L
        currentResolutionBadge = null
        currentAudioBadge = null
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        updateBackupSourcePill()

        preferencesManager.saveLastChannelUrl(channel.url)
        recentChannelsManager.recordWatched(channel.url)
        channelAdapter.setPlayingUrl(channel.url)
        playerConfigHelper.resetChannelTrackState()
        applyTrackParameters(clearAudioOverride = true)
        applyAspectRatioMode(preferencesManager.getEffectiveAspectRatioMode(channel.url))
        applyChannelAudioSettings(channel.url)

        if (isAmbientMode) {
            updateAmbientMetadata()
        }

        showSwitchFadeVeil()
        prepareUrl(resolvedChannel, initialStreamUrl, isRecovery = false)

        if (showBanner && !isAmbientMode && !isIntroVisible) {
            val isAudioCategory = channel.category == "რადიო" || channel.category == "მუსიკა"
            if (isAudioCategory) {
                showBannerMessage(
                    message = getString(R.string.msg_audio_hint),
                    isError = false,
                    autoHideMs = bannerAutoHideMs()
                )
            } else {
                showChannelInfoBanner(errorMessage = null, autoHideMs = bannerAutoHideMs())
            }
        }
    }

    private fun playCastStream(
        url: String,
        title: String?,
        subtitleFileName: String? = null,
        subtitleDisplayName: String? = null,
        bannerOverride: String? = null
    ) {
        saveActiveVodProgressIfNeeded()
        val prev = currentChannel
        if (prev != null && !isCastMode) {
            recallManager.recordPreviousExplicit(prev)
        }

        val displayTitle = title?.takeIf { it.isNotBlank() } ?: "Cast სტრიმი"
        val tempChannel = Channel(
            name = displayTitle,
            category = getString(R.string.epg_tag_cast),
            url = url
        )

        val resolvedSub = vodQueueManager.resolveSubtitleFile(subtitleFileName)
        activeRawSubtitleFile = resolvedSub
        activeCustomSubtitleFile = resolvedSub
        activeSubtitleOffsetMs = 0
        activeCustomSubtitleLabel = if (resolvedSub != null) {
            subtitleDisplayName?.takeIf { it.isNotBlank() } ?: resolvedSub.name
        } else {
            null
        }
        pendingSubtitleResumePosMs = 0L

        currentChannel = tempChannel
        autoQualityController.resetForChannel(null, SystemClock.elapsedRealtime())
        autoStallGuard.resetForChannel(null)
        if (::freezeWatchdog.isInitialized) freezeWatchdog.resetForChannel()
        hasRenderedFrameForCurrentTune = false
        silentReconnectAttempts = 0
        midPlaybackBufferingRebufferCounted = false
        mainHandler.removeCallbacks(silentReconnectRunnable)
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
        watchStatsManager.onPlaybackPausedOrStopped()
        failoverManager.clear()
        stallReconnectAttempted = false
        isArchiveMode = false
        isCastMode = true
        isCurrentPlaybackVod = vodResumeManager.isLikelyVodUrl(url)
        archiveTitle = null
        currentResolutionBadge = null
        currentAudioBadge = null
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        updateBackupSourcePill()

        channelAdapter.setPlayingUrl(null)
        playerConfigHelper.resetChannelTrackState()
        applyTrackParameters(clearAudioOverride = true)
        if (resolvedSub != null) {
            trackSelector?.let { sel ->
                sel.parameters = sel.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
            }
        }
        applyAspectRatioMode(preferencesManager.getEffectiveAspectRatioMode(tempChannel.url))
        applyChannelAudioSettings(tempChannel.url)
        showSwitchFadeVeil()
        prepareUrl(tempChannel, url)

        showBannerMessage(
            message = bannerOverride ?: getString(R.string.msg_cast_playing, displayTitle),
            isError = false,
            autoHideMs = bannerAutoHideMs()
        )
    }

    private fun attachSubtitleToCurrentPlayback(subFile: File, displayName: String) {
        if (isFinishing || isDestroyed) return
        val channel = currentChannel ?: return
        val url = activeStreamUrl.ifEmpty { channel.url }
        if (url.isEmpty()) return
        val resumePos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        activeRawSubtitleFile = subFile
        activeCustomSubtitleFile = subFile
        activeSubtitleOffsetMs = 0
        activeCustomSubtitleLabel = displayName
        pendingSubtitleResumePosMs = if (isCurrentPlaybackVod || isCastMode) resumePos else 0L
        trackSelector?.let { sel ->
            sel.parameters = sel.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
        }
        prepareUrl(channel, url, isRecovery = true)
        showBannerMessage(
            message = getString(R.string.msg_subtitle_attached, displayName),
            isError = false,
            autoHideMs = bannerAutoHideMs()
        )
    }

    private fun dispatchRemoteNavKey(keyCode: Int) {
        exitAmbientModeIfActive()
        if (MenuDialogs.dispatchKeyToActiveDialog(keyCode)) {
            return
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            handleBackAction()
            return
        }
        val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
        dispatchKeyEvent(down)
        dispatchKeyEvent(up)
    }

    private fun playArchiveStream(channel: Channel, archiveUrl: String, programTitle: String) {
        saveActiveVodProgressIfNeeded()
        cancelPendingZap()
        currentChannel = channel
        autoQualityController.resetForChannel(null, SystemClock.elapsedRealtime())
        autoStallGuard.resetForChannel(null)
        if (::freezeWatchdog.isInitialized) freezeWatchdog.resetForChannel()
        hasRenderedFrameForCurrentTune = false
        silentReconnectAttempts = 0
        midPlaybackBufferingRebufferCounted = false
        mainHandler.removeCallbacks(silentReconnectRunnable)
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(autoQualityRecoveryRunnable)
        watchStatsManager.onPlaybackPausedOrStopped()
        failoverManager.clear()
        isArchiveMode = true
        isCastMode = false
        isCurrentPlaybackVod = false
        archiveTitle = programTitle
        activeRawSubtitleFile = null
        activeCustomSubtitleFile = null
        activeCustomSubtitleLabel = null
        activeSubtitleOffsetMs = 0
        pendingSubtitleResumePosMs = 0L
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        updateBackupSourcePill()

        playerConfigHelper.resetChannelTrackState()
        applyTrackParameters(clearAudioOverride = true)
        applyAspectRatioMode(preferencesManager.getEffectiveAspectRatioMode(channel.url))
        applyChannelAudioSettings(channel.url)
        showSwitchFadeVeil()
        prepareUrl(channel, archiveUrl)
        showBannerMessage(
            message = getString(R.string.msg_archive_playing, programTitle),
            isError = false,
            autoHideMs = bannerAutoHideMs()
        )
    }

    private fun prepareAndPlay(channel: Channel, urlIndex: Int, isRecovery: Boolean = false) {
        val urls = channel.allStreamUrls().distinct()
        if (urls.isEmpty()) {
            handlePlaybackFailure()
            return
        }
        val streamUrl = urls[urlIndex.coerceIn(0, urls.lastIndex)]
        prepareUrl(channel, streamUrl, isRecovery = isRecovery)
    }

    private fun prepareUrl(channel: Channel, streamUrl: String, isRecovery: Boolean = false) {
        val player = exoPlayer ?: return
        activeStreamUrl = streamUrl
        hideUnavailableOverlay(immediate = true)
        mainHandler.removeCallbacks(hideVodResumePillRunnable)
        pillVodResume.visibility = View.GONE
        val savedVodPos = if (!isArchiveMode) vodResumeManager.getResumePositionMs(streamUrl) else null
        if (savedVodPos != null && savedVodPos > 0L) {
            pendingVodResumeUrl = streamUrl
            pendingVodResumePositionMs = savedVodPos
            vodResumeAppliedForUrl = null
        } else {
            pendingVodResumeUrl = null
            pendingVodResumePositionMs = 0L
            vodResumeAppliedForUrl = null
        }
        cancelStallWatchdog()
        mainHandler.removeCallbacks(silentReconnectRunnable)
        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)
        mainHandler.removeCallbacks(sustainedStallCheckRunnable)
        autoStallGuard.cancelActiveBuffering()
        if (::freezeWatchdog.isInitialized) freezeWatchdog.resetCounterOnly()
        playbackStateSnapshot = "buffering"
        if (!isRecovery) {
            setTopLoaderActive(true)
        }
        updateKeepScreenOn(true)

        try {
            val ua = channel.userAgent?.takeIf { it.isNotBlank() } ?: PlayerConfigHelper.IPTV_USER_AGENT
            val httpDataSourceFactory = playerConfigHelper.buildHttpDataSourceFactory(ua, channel.referer)
            val loadErrorPolicy = playerConfigHelper.buildLoadErrorHandlingPolicy()

            val uri = Uri.parse(streamUrl)
            val explicitMime = PlayerConfigHelper.resolveExplicitMimeType(streamUrl)
            val isHls = explicitMime == MimeTypes.APPLICATION_M3U8

            val mediaItemBuilder = MediaItem.Builder().setUri(uri)
            if (explicitMime != null) {
                mediaItemBuilder.setMimeType(explicitMime)
            }
            if (!isArchiveMode && !isCastMode && !isCurrentPlaybackVod) {
                mediaItemBuilder.setLiveConfiguration(
                    playerConfigHelper.buildLiveConfiguration(preferencesManager.getBufferMode())
                )
            }
            val customSubFile = activeCustomSubtitleFile?.takeIf { it.exists() && it.isFile }
            if (customSubFile != null) {
                val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(customSubFile))
                    .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage("ka")
                    .setLabel(activeCustomSubtitleLabel ?: customSubFile.name)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                mediaItemBuilder.setSubtitleConfigurations(listOf(subConfig))
            }
            val mediaItem = mediaItemBuilder.build()

            val mediaSource = if (customSubFile != null) {
                val mixedDataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)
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

            player.stop()
            player.setMediaSource(mediaSource)
            player.prepare()
            player.playWhenReady = true
            scheduleStallWatchdog()
        } catch (_: Exception) {
            handlePlaybackFailure()
        }
    }

    private fun isRecoverableLiveError(error: PlaybackException): Boolean {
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
     * silently rolls over to the next backupUrl in FailoverManager.
     */
    private fun trySilentLiveSelfHeal(): Boolean {
        if (isFinishing || isDestroyed || wasPausedByLifecycle || networkWatchdog.isOffline()) return false
        if (isCastMode || isArchiveMode || isCurrentPlaybackVod) return false
        if (currentChannel == null || exoPlayer == null) return false

        mainHandler.removeCallbacks(midPlaybackStallRunnable)
        mainHandler.removeCallbacks(sustainedPlaybackResetRunnable)

        if (silentReconnectAttempts < MAX_SILENT_RECONNECTS) {
            silentReconnectAttempts++
            isRetryPending = true
            playbackStateSnapshot = "buffering"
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

    private fun handlePlaybackFailure() {
        if (isFinishing || isDestroyed || wasPausedByLifecycle) return
        val channel = currentChannel
        if (channel == null) {
            setTopLoaderActive(false)
            dissolveSwitchFadeVeil()
            return
        }

        mainHandler.removeCallbacks(retryPlaybackRunnable)
        failoverManager.cancelBufferingMonitor()

        if (networkWatchdog.isOffline()) {
            isRetryPending = false
            playbackStateSnapshot = "paused"
            setTopLoaderActive(false)
            dissolveSwitchFadeVeil()
            return
        }

        if (isArchiveMode) {
            isArchiveMode = false
            archiveTitle = null
            val fallbackUrl = failoverManager.resetForChannel(channel)
            updateBackupSourcePill()
            prepareUrl(channel, fallbackUrl)
            showBannerMessage(
                message = getString(R.string.msg_playback_error),
                isError = true,
                autoHideMs = bannerAutoHideMs()
            )
            return
        }

        // Smart Live Failover: immediately switch silently to next backupUrl when available
        if (!isCastMode && failoverManager.tryImmediateFailover()) {
            return
        }

        if (retryCount < MAX_RETRIES) {
            retryCount++
            isRetryPending = true
            playbackStateSnapshot = "buffering"
            setTopLoaderActive(true)
            mainHandler.postDelayed(retryPlaybackRunnable, RETRY_DELAY_MS)
            return
        }

        isRetryPending = false
        hasTerminalPlaybackError = true
        if (!isCastMode) {
            failoverManager.markActiveChannelFailed()
        }
        playbackStateSnapshot = "paused"
        setTopLoaderActive(false)
        dissolveSwitchFadeVeil()
        dismissFastSplashOverlay()
        updateKeepScreenOn(false)
        markIntroContentReady()
        showUnavailableOverlay(channel)
    }

    private fun switchChannel(delta: Int, immediate: Boolean = false) {
        val list = drawerController.currentPlaybackList.ifEmpty { visibleChannels }
        if (list.isEmpty()) return

        val baseChannel = pendingZapChannel ?: currentChannel
        val currentIdx = list.indexOfFirst { it.url == baseChannel?.url }
        val step = if (delta >= 0) 1 else -1
        val skipOffline = preferencesManager.isSkipOfflineZappingEnabled() && healthStatusManager.hasLoaded()

        var nextIdx = if (currentIdx < 0) {
            0
        } else {
            (currentIdx + delta + list.size) % list.size
        }
        if (skipOffline && list.size > 1) {
            val fallbackIdx = nextIdx
            var probed = 0
            while (probed < list.size && (
                    healthStatusManager.isChannelOffline(list[nextIdx]) ||
                        failoverManager.isChannelTemporarilyFailed(list[nextIdx].url)
                    )
            ) {
                nextIdx = (nextIdx + step + list.size) % list.size
                probed++
            }
            if (probed >= list.size) {
                nextIdx = fallbackIdx
            }
        }
        val target = list[nextIdx]

        if (immediate) {
            cancelPendingZap()
            playChannel(target, recordPrevious = true, showBanner = true)
            return
        }

        // Smart Zapping Debounce (350ms): update floating OSD immediately, debounce ExoPlayer load
        pendingZapChannel = target
        showChannelPreviewBanner(target)

        mainHandler.removeCallbacks(zapCommitRunnable)
        mainHandler.postDelayed(zapCommitRunnable, ZAP_DEBOUNCE_MS)
    }

    private fun commitPendingZap() {
        val target = pendingZapChannel ?: return
        pendingZapChannel = null
        mainHandler.removeCallbacks(zapCommitRunnable)

        if (target.url == currentChannel?.url && !isCastMode) {
            return
        }
        playChannel(target, recordPrevious = true, showBanner = true)
    }

    private fun cancelPendingZap() {
        mainHandler.removeCallbacks(zapCommitRunnable)
        pendingZapChannel = null
    }

    private fun recallPreviousChannel() {
        cancelPendingZap()
        val target = recallManager.getRecallTarget(currentChannel?.url, isCastMode)
        if (target == null) {
            showBannerMessage(
                message = getString(R.string.msg_no_previous_channel),
                isError = false,
                autoHideMs = 1_800L
            )
            return
        }
        playChannel(target, recordPrevious = true, showBanner = true)
    }

    private fun showChannelContextMenu(channel: Channel, position: Int) {
        val isFav = preferencesManager.isFavorite(channel.url)
        val favLabel = if (isFav) {
            getString(R.string.ctx_remove_favorite)
        } else {
            getString(R.string.ctx_add_favorite)
        }
        val isPinned = preferencesManager.isPinned(channel.url)
        val pinLabel = if (isPinned) {
            getString(R.string.ctx_unpin_channel)
        } else {
            getString(R.string.ctx_pin_channel)
        }

        val options = ArrayList<MenuDialogs.MenuOption>()
        options.add(
            MenuDialogs.MenuOption(
                title = favLabel,
                iconRes = if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                onClick = { toggleChannelFavorite(channel, position) }
            )
        )
        options.add(
            MenuDialogs.MenuOption(
                title = pinLabel,
                iconRes = R.drawable.ic_pin,
                isSelected = isPinned,
                onClick = { toggleChannelPin(channel) }
            )
        )
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.ctx_reorder_channel),
                iconRes = R.drawable.ic_reorder,
                onClick = { drawerController.enterReorderMode(channel) }
            )
        )
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.ctx_quick_controls),
                iconRes = R.drawable.ic_play,
                onClick = {
                    closeDrawer()
                    showDvrOverlay(focusPlayPause = false, focusQuickChips = true)
                }
            )
        )
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.ctx_schedule_48h),
                iconRes = R.drawable.ic_guide,
                onClick = { openChannelScheduleDialog(channel) }
            )
        )
        if (CatchUpHelper.supportsCatchUp(channel)) {
            options.add(
                MenuDialogs.MenuOption(
                    title = getString(R.string.ctx_epg_archive),
                    iconRes = R.drawable.ic_archive,
                    onClick = { openEpgArchiveDialog(channel) }
                )
            )
        }
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.ctx_hide_channel),
                iconRes = R.drawable.ic_eye_off,
                isDestructive = true,
                onClick = { hideChannelFromDrawer(channel, position) }
            )
        )
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.ctx_cancel),
                iconRes = R.drawable.ic_close,
                onClick = {}
            )
        )

        MenuDialogs.showListMenu(
            activity = this,
            title = channel.name,
            titleIconRes = R.drawable.ic_tv,
            accentColor = currentAccentColor,
            options = options
        )
    }

    private fun toggleChannelPin(channel: Channel) {
        val nowPinned = preferencesManager.togglePinChannel(channel.url)
        rebuildVisibleChannelsAndCategories()
        refreshActiveAndBrowsingLists()
        val newPos = drawerController.browsingChannels.indexOfFirst { it.url == channel.url }
        if (isDrawerOpen && newPos >= 0) {
            drawerController.focusChannelPosition(newPos)
        }
        showBannerMessage(
            message = if (nowPinned) getString(R.string.msg_channel_pinned)
            else getString(R.string.msg_channel_unpinned),
            isError = false,
            autoHideMs = 2_200L
        )
    }

    private fun openOnNowDialog() {
        MenuDialogs.showOnNowDialog(
            activity = this,
            channels = visibleChannels,
            logoLoader = logoLoader,
            epgManager = epgManager,
            playingUrl = currentChannel?.url,
            accentColor = currentAccentColor,
            largeText = preferencesManager.isLargeTextEnabled(),
            onChannelSelected = { channel ->
                drawerController.activeCategoryKey = DrawerController.KEY_ALL
                drawerController.currentPlaybackList = visibleChannels
                closeDrawer()
                hideDvrOverlay()
                hideAvSyncOverlay()
                playChannel(channel, recordPrevious = true, showBanner = true)
            }
        )
    }

    private fun openEpgGridDialog() {
        val guideCategories = ArrayList<Pair<String, List<Channel>>>()
        val categoryKeys = ArrayList<String>()

        guideCategories.add(getString(R.string.category_all) to visibleChannels)
        categoryKeys.add(DrawerController.KEY_ALL)

        val favChannels = drawerController.getChannelsForCategory(DrawerController.KEY_FAVORITES)
        if (favChannels.isNotEmpty()) {
            guideCategories.add(getString(R.string.category_favorites) to favChannels)
            categoryKeys.add(DrawerController.KEY_FAVORITES)
        }

        for (item in drawerController.categories) {
            if (item.type == CategoryType.CATEGORY) {
                val chs = drawerController.getChannelsForCategory(item.key)
                if (chs.isNotEmpty()) {
                    guideCategories.add(item.title to chs)
                    categoryKeys.add(item.key)
                }
            }
        }

        val preferredKey = if (isDrawerOpen) {
            drawerController.browsingCategoryKey
        } else {
            drawerController.activeCategoryKey
        }
        val initialIdx = categoryKeys.indexOf(preferredKey).let { if (it >= 0) it else 0 }

        MenuDialogs.showEpgGridDialog(
            activity = this,
            categories = guideCategories,
            initialCategoryIndex = initialIdx,
            logoLoader = logoLoader,
            epgManager = epgManager,
            playingUrl = currentChannel?.url,
            accentColor = currentAccentColor,
            largeText = preferencesManager.isLargeTextEnabled(),
            onChannelSelected = { channel ->
                drawerController.activeCategoryKey = DrawerController.KEY_ALL
                drawerController.currentPlaybackList = visibleChannels
                closeDrawer()
                hideDvrOverlay()
                playChannel(channel, recordPrevious = true, showBanner = true)
            },
            onChannelArchive = { channel ->
                openEpgArchiveDialog(channel)
            },
            onChannelSchedule = { channel, onDismiss ->
                openChannelScheduleDialog(channel, onDismiss)
            }
        )
    }

    private fun openChannelScheduleDialog(channel: Channel, onDismiss: (() -> Unit)? = null) {
        val supportsArchive = CatchUpHelper.supportsCatchUp(channel)
        MenuDialogs.showChannelScheduleDialog(
            activity = this,
            channel = channel,
            epgManager = epgManager,
            logoLoader = logoLoader,
            accentColor = currentAccentColor,
            largeText = preferencesManager.isLargeTextEnabled(),
            onTuneChannel = {
                drawerController.activeCategoryKey = DrawerController.KEY_ALL
                drawerController.currentPlaybackList = visibleChannels
                closeDrawer()
                hideRecentStrip()
                hideTimeshiftOverlay()
                hideDvrOverlay()
                hideAvSyncOverlay()
                playChannel(channel, recordPrevious = true, showBanner = true)
            },
            onOpenArchive = if (supportsArchive) {
                { openEpgArchiveDialog(channel) }
            } else {
                null
            },
            onPlayCatchUp = if (supportsArchive) {
                { prog -> playCatchUpProgram(channel, prog) }
            } else {
                null
            },
            onDismiss = onDismiss
        )
    }

    private fun playCatchUpProgram(channel: Channel, program: EpgProgram) {
        val archiveUrl = CatchUpHelper.buildProgramCatchUpUrl(channel, program)
        if (archiveUrl != null) {
            closeDrawer()
            hideRecentStrip()
            hideTimeshiftOverlay()
            hideDvrOverlay()
            hideAvSyncOverlay()
            playArchiveStream(channel, archiveUrl, program.title)
        } else {
            showBannerMessage(
                message = getString(R.string.epg_no_catchup),
                isError = false,
                autoHideMs = 2_500L
            )
        }
    }

    private fun openSurfaceThemeDialog() {
        val currentId = preferencesManager.getSurfaceThemeId()
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_surface_theme),
            titleIconRes = R.drawable.ic_theme,
            accentColor = currentAccentColor,
            options = SurfaceTheme.ALL.map { spec ->
                val label = surfaceThemeLabel(spec.id)
                val selected = spec.id == currentId
                MenuDialogs.MenuOption(
                    title = label,
                    swatchColor = spec.previewSwatchColor,
                    value = if (selected) getString(R.string.state_on) else null,
                    isSelected = selected,
                    onClick = {
                        preferencesManager.setSurfaceThemeId(spec.id)
                        applySurfaceTheme()
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_surface_theme)}: ${surfaceThemeShortLabel(spec.id)}",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            }
        )
    }

    private fun surfaceThemeLabel(id: Int): String = when (id) {
        SurfaceTheme.THEME_OLED -> getString(R.string.surface_theme_oled)
        SurfaceTheme.THEME_GRAPHITE -> getString(R.string.surface_theme_graphite)
        else -> getString(R.string.surface_theme_slate)
    }

    private fun surfaceThemeShortLabel(id: Int): String = when (id) {
        SurfaceTheme.THEME_OLED -> getString(R.string.surface_theme_oled)
        SurfaceTheme.THEME_GRAPHITE -> getString(R.string.surface_theme_graphite)
        else -> getString(R.string.surface_theme_slate_short)
    }

    private fun openAccentColorDialog() {
        val currentId = preferencesManager.getAccentColorId()
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_accent_color),
            titleIconRes = R.drawable.ic_palette,
            accentColor = currentAccentColor,
            options = AccentTheme.ALL.map { spec ->
                val label = accentColorLabel(spec.id)
                val selected = spec.id == currentId
                MenuDialogs.MenuOption(
                    title = label,
                    swatchColor = spec.color,
                    value = if (selected) getString(R.string.state_on) else null,
                    isSelected = selected,
                    onClick = {
                        preferencesManager.setAccentColorId(spec.id)
                        applyAccentTheme()
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_accent_color)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            }
        )
    }

    private fun accentColorLabel(id: Int): String = when (id) {
        AccentTheme.ACCENT_BLUE -> getString(R.string.accent_blue)
        AccentTheme.ACCENT_EMERALD -> getString(R.string.accent_emerald)
        AccentTheme.ACCENT_AMBER -> getString(R.string.accent_amber)
        AccentTheme.ACCENT_VIOLET -> getString(R.string.accent_violet)
        else -> getString(R.string.accent_white)
    }

    private fun openEpgArchiveDialog(channel: Channel?) {
        if (channel == null) return
        val programs = epgManager.getProgramsForChannel(channel.epgId, channel.name)
        if (programs.isEmpty()) {
            showBannerMessage(
                message = getString(R.string.epg_no_data),
                isError = false,
                autoHideMs = 3_000L
            )
            return
        }

        val nowMs = System.currentTimeMillis()
        val hasCatchup = channel.hasCatchup()
        var currentIndex = 0

        val options = programs.mapIndexed { idx, prog ->
            val timeLabel = "${formatClock(prog.startMs)}–${formatClock(prog.endMs)}"
            val isLive = prog.startMs <= nowMs && prog.endMs > nowMs
            val isPast = prog.endMs <= nowMs
            if (isLive) currentIndex = idx

            val tag = when {
                isLive -> getString(R.string.epg_tag_live)
                isPast && hasCatchup -> getString(R.string.epg_tag_archive)
                else -> null
            }

            MenuDialogs.MenuOption(
                title = "$timeLabel  ${prog.title}",
                value = tag,
                isSelected = isLive,
                onClick = {
                    when {
                        isLive -> {
                            closeDrawer()
                            if (currentChannel?.url == channel.url && !isCastMode) {
                                returnToLive()
                            } else {
                                playChannel(channel, recordPrevious = true, showBanner = true)
                            }
                        }
                        isPast && hasCatchup -> {
                            playCatchUpProgram(channel, prog)
                        }
                        isPast && !hasCatchup -> {
                            showBannerMessage(
                                message = getString(R.string.epg_no_catchup),
                                isError = false,
                                autoHideMs = 2_500L
                            )
                        }
                    }
                }
            )
        }

        MenuDialogs.showListMenu(
            activity = this,
            title = "${channel.name} — ${getString(R.string.epg_archive_title)}",
            titleIconRes = R.drawable.ic_archive,
            accentColor = currentAccentColor,
            options = options,
            initialFocusIndex = currentIndex
        )
    }

    private fun toggleChannelFavorite(channel: Channel, position: Int) {
        val nowFavorite = preferencesManager.toggleFavorite(channel.url)
        val updatedFavorites = preferencesManager.getFavoriteUrls()

        rebuildVisibleChannelsAndCategories()

        if (drawerController.browsingCategoryKey == DrawerController.KEY_FAVORITES) {
            drawerController.updateBrowsingChannels(DrawerController.KEY_FAVORITES)
            if (drawerController.activeCategoryKey == DrawerController.KEY_FAVORITES) {
                drawerController.currentPlaybackList =
                    drawerController.browsingChannels.ifEmpty { visibleChannels }
            }
            if (drawerController.browsingChannels.isNotEmpty()) {
                val targetPos = position.coerceAtMost(drawerController.browsingChannels.lastIndex)
                drawerController.focusChannelPosition(targetPos)
            } else {
                val favCatIndex = categoryAdapter.indexOfKey(DrawerController.KEY_FAVORITES).coerceAtLeast(0)
                drawerController.focusRecyclerViewPosition(rvCategories, favCatIndex)
            }
        } else {
            channelAdapter.updateFavorites(position, updatedFavorites)
        }

        if (currentChannel?.url == channel.url && channelBanner.visibility == View.VISIBLE) {
            ivBannerFavorite.visibility = if (nowFavorite) View.VISIBLE else View.GONE
        }

        showBannerMessage(
            message = if (nowFavorite) getString(R.string.msg_favorite_added)
            else getString(R.string.msg_favorite_removed),
            isError = false,
            autoHideMs = 2_000L
        )
    }

    private fun hideChannelFromDrawer(channel: Channel, position: Int) {
        preferencesManager.hideChannel(channel.url)
        rebuildVisibleChannelsAndCategories()
        drawerController.currentPlaybackList =
            drawerController.getChannelsForCategory(drawerController.activeCategoryKey).ifEmpty {
                drawerController.activeCategoryKey = DrawerController.KEY_ALL
                visibleChannels
            }
        drawerController.updateBrowsingChannels(drawerController.browsingCategoryKey)

        if (drawerController.browsingChannels.isNotEmpty()) {
            val targetPos = position.coerceAtMost(drawerController.browsingChannels.lastIndex)
            drawerController.focusChannelPosition(targetPos)
        } else {
            val catIdx = categoryAdapter.indexOfKey(drawerController.browsingCategoryKey).coerceAtLeast(0)
            drawerController.focusRecyclerViewPosition(rvCategories, catIdx)
        }

        showBannerMessage(
            message = getString(R.string.msg_channel_hidden),
            isError = false,
            autoHideMs = 2_500L
        )
    }

    private fun openSearchDialog() {
        MenuDialogs.showSearchDialog(
            activity = this,
            channels = visibleChannels,
            logoLoader = logoLoader,
            epgManager = epgManager,
            playingUrl = currentChannel?.url,
            favoriteUrls = preferencesManager.getFavoriteUrls(),
            pinnedUrls = preferencesManager.getPinnedChannelUrls().toSet(),
            largeText = preferencesManager.isLargeTextEnabled(),
            accentColor = currentAccentColor,
            onChannelSelected = { channel ->
                drawerController.activeCategoryKey = DrawerController.KEY_ALL
                drawerController.currentPlaybackList = visibleChannels
                closeDrawer()
                playChannel(channel, recordPrevious = true, showBanner = true)
            }
        )
    }

    private fun openSettingsDialog(initialCategoryIndex: Int = 0) {
        val categories = listOf(
            SettingsHubController.SettingsCategory(
                id = SettingsHubController.CAT_CHANNELS_EPG,
                title = getString(R.string.settings_cat_channels_epg),
                iconRes = R.drawable.ic_tv
            ),
            SettingsHubController.SettingsCategory(
                id = SettingsHubController.CAT_DISPLAY_AUDIO,
                title = getString(R.string.settings_cat_display_audio),
                iconRes = R.drawable.ic_palette
            ),
            SettingsHubController.SettingsCategory(
                id = SettingsHubController.CAT_REMOTE_UPDATE,
                title = getString(R.string.settings_cat_remote_update),
                iconRes = R.drawable.ic_remote_keys
            ),
            SettingsHubController.SettingsCategory(
                id = SettingsHubController.CAT_ADVANCED,
                title = getString(R.string.settings_cat_advanced),
                iconRes = R.drawable.ic_settings
            )
        )

        val hub = SettingsHubController(
            activity = this,
            categories = categories,
            footerText = "CurlyPlay v${BuildConfig.VERSION_NAME}  ·  ${getString(R.string.credits_author)}",
            getAccentColor = { currentAccentColor },
            getSurfaceThemeId = { preferencesManager.getSurfaceThemeId() },
            isLargeText = { preferencesManager.isLargeTextEnabled() },
            buildOptionsForCategory = { categoryId -> buildSettingsHubOptions(categoryId) },
            systemCategoryId = SettingsHubController.CAT_ADVANCED,
            getSystemHealthSummary = { buildSystemHealthSnapshot() }
        )
        settingsHubController = hub
        hub.show(initialCategoryIndex = initialCategoryIndex)
    }

    private fun buildSettingsHubOptions(categoryId: Int): List<SettingsHubController.SettingsOption> {
        val curUrl = currentChannel?.url
        return when (categoryId) {
            SettingsHubController.CAT_CHANNELS_EPG -> {
                listOf(
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_hide_offline_channels),
                        iconRes = R.drawable.ic_check,
                        toggleState = preferencesManager.isWorkingChannelsOnlyEnabled(),
                        onClick = {
                            val next = !preferencesManager.isWorkingChannelsOnlyEnabled()
                            preferencesManager.setWorkingChannelsOnlyEnabled(next)
                            rebuildVisibleChannelsAndCategories()
                            refreshActiveAndBrowsingLists()
                            if (next && !healthStatusManager.hasLoaded()) {
                                refreshHealthStatusInBackground()
                            }
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_skip_offline_zapping),
                        iconRes = R.drawable.ic_forward,
                        toggleState = preferencesManager.isSkipOfflineZappingEnabled(),
                        onClick = {
                            val next = !preferencesManager.isSkipOfflineZappingEnabled()
                            preferencesManager.setSkipOfflineZappingEnabled(next)
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_startup_channel),
                        iconRes = R.drawable.ic_tv,
                        value = startupChannelShortLabel(),
                        onClick = { openStartupChannelDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_hidden_manager),
                        iconRes = R.drawable.ic_eye_off,
                        value = hiddenItemsCountLabel(),
                        onClick = { openHiddenManagerDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_custom_playlists),
                        iconRes = R.drawable.ic_playlist,
                        value = activePlaylistShortLabel(),
                        onClick = { openPlaylistsManagerDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_refresh_playlist),
                        iconRes = R.drawable.ic_refresh,
                        dismissHubOnClick = true,
                        onClick = { loadPlaylist(isManualRefresh = true) }
                    )
                )
            }
            SettingsHubController.CAT_DISPLAY_AUDIO -> {
                val themeId = preferencesManager.getSurfaceThemeId()
                val accentId = preferencesManager.getAccentColorId()
                val textSizeLabel = if (preferencesManager.isLargeTextEnabled()) {
                    getString(R.string.text_size_large)
                } else {
                    getString(R.string.text_size_standard)
                }
                val dimmerPct = preferencesManager.getNightDimmerPercent()
                val dimmerLabel = if (dimmerPct > 0) "$dimmerPct%" else getString(R.string.dimmer_off)
                val effectiveBoost = preferencesManager.getEffectiveAudioBoostDb(curUrl)
                val trimPct = preferencesManager.getChannelVolumeTrimPercent(curUrl)
                val boostLabel = when {
                    effectiveBoost > 0 && trimPct < 100 -> "+$effectiveBoost dB · $trimPct%"
                    effectiveBoost > 0 -> "+$effectiveBoost dB"
                    trimPct < 100 -> "$trimPct%"
                    else -> getString(R.string.boost_off)
                }
                listOf(
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_surface_theme),
                        iconRes = R.drawable.ic_theme,
                        value = surfaceThemeShortLabel(themeId),
                        swatchColor = SurfaceTheme.specFor(themeId).previewSwatchColor,
                        onClick = { openSurfaceThemeDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_accent_color),
                        iconRes = R.drawable.ic_palette,
                        value = accentColorLabel(accentId),
                        swatchColor = AccentTheme.colorFor(accentId),
                        onClick = { openAccentColorDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_text_size),
                        iconRes = R.drawable.ic_text_size,
                        value = textSizeLabel,
                        onClick = { openTextSizeDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_night_dimmer),
                        iconRes = R.drawable.ic_moon,
                        value = dimmerLabel,
                        onClick = { openNightDimmerDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_warm_filter),
                        iconRes = R.drawable.ic_warm,
                        value = warmFilterLabel(preferencesManager.getWarmFilterMode()),
                        onClick = { openWarmFilterDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_audio_boost),
                        iconRes = R.drawable.ic_volume,
                        value = boostLabel,
                        onClick = { openAudioBoostDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_night_audio),
                        iconRes = R.drawable.ic_night_audio,
                        toggleState = preferencesManager.isNightAudioEnabled(),
                        onClick = {
                            toggleNightAudioQuick(showToastBanner = false)
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_ui_sounds),
                        iconRes = R.drawable.ic_volume,
                        toggleState = preferencesManager.isUiSoundsEnabled(),
                        onClick = {
                            val next = !preferencesManager.isUiSoundsEnabled()
                            preferencesManager.setUiSoundsEnabled(next)
                            if (next) uiSoundEngine.playSelect()
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_startup_chime),
                        iconRes = R.drawable.ic_volume,
                        toggleState = preferencesManager.isStartupChimeEnabled(),
                        onClick = {
                            val next = !preferencesManager.isStartupChimeEnabled()
                            preferencesManager.setStartupChimeEnabled(next)
                            if (next) uiSoundEngine.playStartupChime()
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_preferred_language),
                        iconRes = R.drawable.ic_subtitles,
                        value = preferredLanguageShortLabel(preferencesManager.getPreferredLanguagePreset()),
                        onClick = { openPreferredLanguageDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_subtitle_style),
                        iconRes = R.drawable.ic_subtitles,
                        value = subtitleStyleSummary(),
                        onClick = { openSubtitleStyleDialog() }
                    )
                )
            }
            SettingsHubController.CAT_REMOTE_UPDATE -> {
                val pendingUpdate = latestAvailableUpdate
                val updateBadge = if (pendingUpdate != null) {
                    getString(R.string.settings_update_available_badge, pendingUpdate.versionName)
                } else {
                    getString(R.string.settings_update_latest_badge, BuildConfig.VERSION_NAME)
                }
                val webRemoteLabel = if (preferencesManager.isWebRemoteEnabled()) {
                    if (mdnsAdvertiser?.isActive() == true) {
                        "${MdnsAdvertiser.LOCAL_HOSTNAME}:${WebRemoteServer.DEFAULT_PORT}"
                    } else {
                        WebRemoteServer.getLocalIpAddress()?.let { "$it:${WebRemoteServer.DEFAULT_PORT}" }
                            ?: getString(R.string.state_on)
                    }
                } else {
                    getString(R.string.state_off)
                }
                listOf(
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_app_update),
                        iconRes = R.drawable.ic_update,
                        value = updateBadge,
                        highlightValue = pendingUpdate != null,
                        dismissHubOnClick = true,
                        onClick = {
                            val latest = latestAvailableUpdate
                            if (latest != null) {
                                hideUpdateBanner()
                                openUpdateDialogFor(latest, autoStartDownload = false)
                            } else {
                                checkAppUpdate(manual = true)
                            }
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_web_remote),
                        iconRes = R.drawable.ic_phone,
                        value = webRemoteLabel,
                        onClick = { openQrRemoteDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_color_keys),
                        iconRes = R.drawable.ic_remote_keys,
                        onClick = { openColorKeysDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_remote_guide),
                        iconRes = R.drawable.ic_info,
                        onClick = { openRemoteGuideDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_share_app_qr),
                        iconRes = R.drawable.ic_phone,
                        onClick = { MenuDialogs.showShareAppQrDialog(this, accentColor = currentAccentColor) }
                    )
                )
            }
            else -> {
                val avSyncMs = preferencesManager.getChannelAvSyncOffsetMs(curUrl)
                listOf(
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_buffer_mode),
                        iconRes = R.drawable.ic_buffer,
                        value = bufferModeShortLabel(preferencesManager.getBufferMode()),
                        onClick = { openBufferModeDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_low_internet),
                        iconRes = R.drawable.ic_bandwidth,
                        toggleState = preferencesManager.isLowInternetModeEnabled(),
                        onClick = {
                            toggleLowInternetModeQuick(showToastBanner = false)
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_auto_stall_guard),
                        iconRes = R.drawable.ic_shield,
                        toggleState = preferencesManager.isAutoStallGuardEnabled(),
                        onClick = {
                            val next = !preferencesManager.isAutoStallGuardEnabled()
                            preferencesManager.setAutoStallGuardEnabled(next)
                            if (!next && autoStallGuard.isSessionCapped) {
                                autoStallGuard.resetForChannel(currentChannel?.url)
                                applyTrackParameters(clearAudioOverride = false)
                            }
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_av_sync),
                        iconRes = R.drawable.ic_sync,
                        value = formatAvSyncMs(avSyncMs),
                        dismissHubOnClick = true,
                        onClick = { showAvSyncOverlay() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_audio_only),
                        iconRes = R.drawable.ic_music,
                        dismissHubOnClick = true,
                        onClick = { enterAmbientMode() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_overscan),
                        iconRes = R.drawable.ic_aspect,
                        value = overscanLabel(preferencesManager.getOverscanPercent()),
                        onClick = { openOverscanDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_osd_duration),
                        iconRes = R.drawable.ic_clock,
                        value = osdDurationLabel(preferencesManager.getOsdDurationSec()),
                        onClick = { openOsdDurationDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_ultra_minimal_banner),
                        iconRes = R.drawable.ic_tv,
                        toggleState = preferencesManager.isUltraMinimalBannerEnabled(),
                        onClick = {
                            val next = !preferencesManager.isUltraMinimalBannerEnabled()
                            preferencesManager.setUltraMinimalBannerEnabled(next)
                            if (channelBanner.visibility == View.VISIBLE) {
                                refreshLiveBannerMetadata()
                            }
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_idle_screensaver),
                        iconRes = R.drawable.ic_clock,
                        value = idleScreensaverShortLabel(preferencesManager.getIdleScreensaverMinutes()),
                        onClick = { openIdleScreensaverDialog() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_launch_on_boot),
                        iconRes = R.drawable.ic_power,
                        toggleState = preferencesManager.isLaunchOnBootEnabled(),
                        onClick = {
                            val next = !preferencesManager.isLaunchOnBootEnabled()
                            preferencesManager.setLaunchOnBootEnabled(next)
                            settingsHubController?.refreshLive()
                        }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_revoke_remotes),
                        iconRes = R.drawable.ic_power,
                        onClick = { revokeAllRemoteSessions() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_system_permission),
                        iconRes = R.drawable.ic_settings,
                        dismissHubOnClick = true,
                        onClick = { openHiddenSystemSettings() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_clear_cache),
                        iconRes = R.drawable.ic_refresh,
                        dismissHubOnClick = true,
                        onClick = { clearAppCaches() }
                    ),
                    SettingsHubController.SettingsOption(
                        title = getString(R.string.settings_about_app),
                        iconRes = R.drawable.ic_info,
                        value = "v${BuildConfig.VERSION_NAME}",
                        onClick = { MenuDialogs.showCreditsDialog(this, accentColor = currentAccentColor) }
                    )
                )
            }
        }
    }

    private fun buildSystemHealthSnapshot(): SettingsHubController.SystemHealthSnapshot {
        val rt = Runtime.getRuntime()
        val usedMb = ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).coerceAtLeast(1L).toInt()
        val epgCount = epgManager.getLoadedChannelCount()
        val epgLastUpdated = epgManager.lastUpdatedMs
        val epgText = when {
            epgCount > 0 && epgLastUpdated > 0L ->
                getString(R.string.health_epg_updated, epgCount, formatClock(epgLastUpdated))
            epgCount > 0 ->
                getString(R.string.health_epg_label, epgCount)
            epgManager.status == EpgManager.Status.LOADING || isEpgRefreshInFlight ->
                getString(R.string.health_epg_loading)
            epgManager.status == EpgManager.Status.NETWORK_ERROR ->
                getString(R.string.health_epg_network_error)
            epgManager.status == EpgManager.Status.PARSE_ERROR ->
                getString(R.string.health_epg_parse_error)
            else ->
                getString(R.string.health_epg_empty)
        }
        val remoteText = if (preferencesManager.isWebRemoteEnabled()) {
            val host = if (mdnsAdvertiser?.isActive() == true) {
                "${MdnsAdvertiser.LOCAL_HOSTNAME}:${WebRemoteServer.DEFAULT_PORT}"
            } else {
                WebRemoteServer.getLocalIpAddress()?.let { "$it:${WebRemoteServer.DEFAULT_PORT}" }
                    ?: getString(R.string.state_on)
            }
            getString(R.string.health_remote_on, host)
        } else {
            getString(R.string.health_remote_off)
        }
        val crashText = if (!CrashLogManager.hasCrashLog(this) && CrashGuard.getLastCrash(this) == null) {
            getString(R.string.health_crash_ok)
        } else {
            getString(R.string.health_crash_logged)
        }
        val tierBase = when (deviceProfile.tier) {
            DeviceProfile.Tier.LOW_RAM -> getString(R.string.device_tier_low_ram)
            DeviceProfile.Tier.HIGH_RAM -> getString(R.string.device_tier_high_ram)
            DeviceProfile.Tier.STANDARD -> getString(R.string.device_tier_standard)
        }
        val totalRamStr = deviceProfile.formattedTotalRamGb()
        val deviceTierText = if (totalRamStr.isNotEmpty()) "$tierBase ($totalRamStr)" else tierBase
        return SettingsHubController.SystemHealthSnapshot(
            ramText = getString(R.string.health_ram_label, usedMb),
            epgText = epgText,
            remoteText = remoteText,
            crashText = crashText,
            deviceTierText = deviceTierText
        )
    }

    private fun idleScreensaverShortLabel(minutes: Int): String = when (minutes) {
        PreferencesManager.SCREENSAVER_OFF -> getString(R.string.screensaver_off)
        PreferencesManager.SCREENSAVER_5M -> getString(R.string.screensaver_5m)
        PreferencesManager.SCREENSAVER_15M -> getString(R.string.screensaver_15m)
        else -> getString(R.string.screensaver_10m_short)
    }

    private fun openIdleScreensaverDialog() {
        val current = preferencesManager.getIdleScreensaverMinutes()
        val choices = listOf(
            PreferencesManager.SCREENSAVER_OFF to getString(R.string.screensaver_off),
            PreferencesManager.SCREENSAVER_5M to getString(R.string.screensaver_5m),
            PreferencesManager.SCREENSAVER_10M to getString(R.string.screensaver_10m),
            PreferencesManager.SCREENSAVER_15M to getString(R.string.screensaver_15m)
        )
        val initialIdx = choices.indexOfFirst { it.first == current }.coerceAtLeast(0)
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_idle_screensaver),
            titleIconRes = R.drawable.ic_clock,
            accentColor = currentAccentColor,
            options = choices.map { (mins, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (mins == current) R.drawable.ic_check else 0,
                    isSelected = mins == current,
                    onClick = {
                        preferencesManager.setIdleScreensaverMinutes(mins)
                        if (mins <= 0) cancelIdleScreensaverTimer() else scheduleIdleScreensaverIfPaused()
                        settingsHubController?.refreshLive()
                    }
                )
            },
            initialFocusIndex = initialIdx
        )
    }

    private fun startupChannelShortLabel(): String {
        val url = preferencesManager.getStartupChannelUrl() ?: return getString(R.string.startup_channel_last_short)
        val match = rawAllChannels.firstOrNull { it.url == url }
        return match?.name?.take(18) ?: getString(R.string.startup_channel_last_short)
    }

    private fun openStartupChannelDialog() {
        val currentUrl = preferencesManager.getStartupChannelUrl()
        val favSet = preferencesManager.getFavoriteUrls()
        val ordered = visibleChannels.ifEmpty { rawAllChannels }
        val sortedForPicker = ordered.sortedWith(
            compareByDescending<Channel> { favSet.contains(it.url) }
        )
        val options = ArrayList<MenuDialogs.MenuOption>(sortedForPicker.size + 1)
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.startup_channel_last),
                iconRes = if (currentUrl == null) R.drawable.ic_check else 0,
                isSelected = currentUrl == null,
                onClick = {
                    preferencesManager.setStartupChannelUrl(null)
                    settingsHubController?.refreshLive()
                }
            )
        )
        var initialIdx = 0
        for ((i, ch) in sortedForPicker.withIndex()) {
            val selected = ch.url == currentUrl
            if (selected) initialIdx = i + 1
            val badge = if (favSet.contains(ch.url)) getString(R.string.category_favorites) else ch.category
            options.add(
                MenuDialogs.MenuOption(
                    title = ch.name,
                    iconRes = if (selected) R.drawable.ic_check else 0,
                    value = badge,
                    isSelected = selected,
                    onClick = {
                        preferencesManager.setStartupChannelUrl(ch.url)
                        settingsHubController?.refreshLive()
                    }
                )
            )
        }
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_startup_channel),
            titleIconRes = R.drawable.ic_tv,
            accentColor = currentAccentColor,
            options = options,
            initialFocusIndex = initialIdx
        )
    }

    private fun hiddenItemsCountLabel(): String {
        val count = preferencesManager.getHiddenChannelUrls().size + preferencesManager.getHiddenCategories().size
        return count.toString()
    }

    private fun openHiddenManagerDialog() {
        val hiddenCats = preferencesManager.getHiddenCategories().sorted()
        val hiddenUrls = preferencesManager.getHiddenChannelUrls()
        val channelByUrl = rawAllChannels.associateBy { it.url }

        if (hiddenCats.isEmpty() && hiddenUrls.isEmpty()) {
            MenuDialogs.showListMenu(
                activity = this,
                title = getString(R.string.settings_hidden_manager),
                titleIconRes = R.drawable.ic_eye_off,
                accentColor = currentAccentColor,
                options = listOf(
                    MenuDialogs.MenuOption(
                        title = getString(R.string.hidden_manager_empty),
                        iconRes = R.drawable.ic_check,
                        onClick = {}
                    )
                )
            )
            return
        }

        val options = ArrayList<MenuDialogs.MenuOption>()
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.hidden_manager_restore_all),
                iconRes = R.drawable.ic_refresh,
                onClick = {
                    preferencesManager.restoreAllHidden()
                    rebuildVisibleChannelsAndCategories()
                    refreshActiveAndBrowsingLists()
                    settingsHubController?.refreshLive()
                    showBannerMessage(
                        message = getString(R.string.hidden_manager_restored_all),
                        isError = false,
                        autoHideMs = 2_500L
                    )
                }
            )
        )
        for (cat in hiddenCats) {
            options.add(
                MenuDialogs.MenuOption(
                    title = getString(R.string.hidden_manager_category_prefix, cat),
                    iconRes = R.drawable.ic_eye_off,
                    onClick = {
                        preferencesManager.setCategoryHidden(cat, false)
                        rebuildVisibleChannelsAndCategories()
                        refreshActiveAndBrowsingLists()
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = getString(R.string.hidden_manager_restored_one, cat),
                            isError = false,
                            autoHideMs = 2_200L
                        )
                        openHiddenManagerDialog()
                    }
                )
            )
        }
        for (url in hiddenUrls) {
            val ch = channelByUrl[url]
            val title = ch?.name ?: url.substringAfterLast('/').take(32).ifEmpty { url.take(32) }
            options.add(
                MenuDialogs.MenuOption(
                    title = title,
                    iconRes = R.drawable.ic_tv,
                    value = ch?.category,
                    onClick = {
                        preferencesManager.setChannelHidden(url, false)
                        rebuildVisibleChannelsAndCategories()
                        refreshActiveAndBrowsingLists()
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = getString(R.string.hidden_manager_restored_one, title),
                            isError = false,
                            autoHideMs = 2_200L
                        )
                        openHiddenManagerDialog()
                    }
                )
            )
        }
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_hidden_manager),
            titleIconRes = R.drawable.ic_eye_off,
            accentColor = currentAccentColor,
            options = options
        )
    }

    private fun openQualityAndAudioDialog() {
        val currentHeight = preferencesManager.getMaxVideoHeight()
        val options = ArrayList<MenuDialogs.MenuOption>()
        options.add(MenuDialogs.MenuOption(title = getString(R.string.settings_quality), isHeader = true))
        val qualities = listOf(
            0 to getString(R.string.quality_auto),
            1080 to "1080p",
            720 to "720p",
            480 to "480p",
            360 to "360p"
        )
        for ((height, label) in qualities) {
            options.add(
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (height == currentHeight) R.drawable.ic_check else 0,
                    isSelected = height == currentHeight,
                    onClick = {
                        preferencesManager.setMaxVideoHeight(height)
                        applyTrackParameters(clearAudioOverride = false)
                        if (isDvrVisible) updateQuickChipsUi()
                        showBannerMessage(
                            message = "${getString(R.string.settings_quality)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            )
        }

        val player = exoPlayer
        val selector = trackSelector
        if (player != null && selector != null) {
            val tracks = player.currentTracks
            val channelUrl = currentChannel?.url

            options.add(MenuDialogs.MenuOption(title = getString(R.string.tracks_audio_header), isHeader = true))
            var audioFound = 0
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_AUDIO) continue
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    audioFound++
                    val fmt = group.getTrackFormat(i)
                    val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                        ?.let { Locale(it).displayLanguage }
                    val chLabel = when {
                        fmt.channelCount >= 6 -> "5.1"
                        fmt.channelCount == 2 -> "Stereo"
                        fmt.channelCount == 1 -> "Mono"
                        else -> null
                    }
                    val title = listOfNotNull(
                        fmt.label?.takeIf { it.isNotBlank() },
                        lang,
                        chLabel
                    ).distinct().joinToString(" · ").ifEmpty { "Audio #$audioFound" }

                    val trackGroup = group.mediaTrackGroup
                    val trackIndex = i
                    val isSel = group.isTrackSelected(i)
                    options.add(
                        MenuDialogs.MenuOption(
                            title = title,
                            iconRes = if (isSel) R.drawable.ic_check else 0,
                            isSelected = isSel,
                            onClick = {
                                playerConfigHelper.selectAudioTrackOverride(
                                    selector = selector,
                                    group = trackGroup,
                                    trackIndex = trackIndex,
                                    format = fmt,
                                    channelUrl = channelUrl,
                                    onPersistTrackKey = { url, key ->
                                        preferencesManager.setChannelAudioTrackKey(url, key)
                                    }
                                )
                            }
                        )
                    )
                }
            }
            if (audioFound == 0) {
                options.add(MenuDialogs.MenuOption(title = getString(R.string.tracks_none), isHeader = true))
            }

            options.add(MenuDialogs.MenuOption(title = getString(R.string.tracks_subtitle_header), isHeader = true))
            val textDisabled = selector.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            var anyTextSelected = false
            val textOptions = ArrayList<MenuDialogs.MenuOption>()
            var subFound = 0
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_TEXT) continue
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    subFound++
                    val fmt = group.getTrackFormat(i)
                    val selected = !textDisabled && group.isTrackSelected(i)
                    if (selected) anyTextSelected = true
                    val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                        ?.let { Locale(it).displayLanguage }
                    val title = listOfNotNull(
                        fmt.label?.takeIf { it.isNotBlank() },
                        lang
                    ).distinct().joinToString(" · ").ifEmpty { "Subtitle #$subFound" }
                    val trackGroup = group.mediaTrackGroup
                    val trackIndex = i
                    textOptions.add(
                        MenuDialogs.MenuOption(
                            title = title,
                            iconRes = if (selected) R.drawable.ic_check else 0,
                            isSelected = selected,
                            onClick = {
                                playerConfigHelper.selectSubtitleTrackOverride(
                                    selector = selector,
                                    group = trackGroup,
                                    trackIndex = trackIndex
                                )
                            }
                        )
                    )
                }
            }
            options.add(
                MenuDialogs.MenuOption(
                    title = getString(R.string.subtitles_off),
                    iconRes = if (textDisabled || !anyTextSelected) R.drawable.ic_check else 0,
                    isSelected = textDisabled || !anyTextSelected,
                    onClick = {
                        playerConfigHelper.selectSubtitleTrackOverride(
                            selector = selector,
                            group = null,
                            trackIndex = 0
                        )
                    }
                )
            )
            options.addAll(textOptions)
        }

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.quality_audio_dialog_title),
            titleIconRes = R.drawable.ic_quality,
            accentColor = currentAccentColor,
            options = options
        )
    }

    private fun clearAppCaches() {
        backgroundExecutor.execute {
            val result = memoryHygieneManager.clearAllCaches()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                showBannerMessage(
                    message = getString(R.string.msg_cache_cleared, result.formattedSize),
                    isError = false,
                    autoHideMs = 3_000L
                )
            }
        }
    }

    private fun openOverscanDialog() {
        val current = preferencesManager.getOverscanPercent()
        val choices = listOf(
            PreferencesManager.OVERSCAN_0 to getString(R.string.overscan_0),
            PreferencesManager.OVERSCAN_2 to getString(R.string.overscan_2),
            PreferencesManager.OVERSCAN_4 to getString(R.string.overscan_4)
        )
        val initialIdx = choices.indexOfFirst { it.first == current }.coerceAtLeast(0)
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_overscan),
            titleIconRes = R.drawable.ic_aspect,
            accentColor = currentAccentColor,
            options = choices.map { (pct, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (pct == current) R.drawable.ic_check else 0,
                    isSelected = pct == current,
                    onClick = {
                        preferencesManager.setOverscanPercent(pct)
                        applyOverscanMargins()
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_overscan)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            },
            initialFocusIndex = initialIdx
        )
    }

    private fun openOsdDurationDialog() {
        val current = preferencesManager.getOsdDurationSec()
        val choices = listOf(
            PreferencesManager.OSD_DURATION_2S to getString(R.string.osd_duration_2s),
            PreferencesManager.OSD_DURATION_4S to getString(R.string.osd_duration_4s),
            PreferencesManager.OSD_DURATION_6S to getString(R.string.osd_duration_6s)
        )
        val initialIdx = choices.indexOfFirst { it.first == current }.coerceAtLeast(0)
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_osd_duration),
            titleIconRes = R.drawable.ic_clock,
            accentColor = currentAccentColor,
            options = choices.map { (sec, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (sec == current) R.drawable.ic_check else 0,
                    isSelected = sec == current,
                    onClick = {
                        preferencesManager.setOsdDurationSec(sec)
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_osd_duration)}: $label",
                            isError = false,
                            autoHideMs = preferencesManager.getOsdDurationMs()
                        )
                    }
                )
            },
            initialFocusIndex = initialIdx
        )
    }

    private fun overscanLabel(percent: Int): String = when (percent) {
        PreferencesManager.OVERSCAN_2 -> getString(R.string.overscan_2)
        PreferencesManager.OVERSCAN_4 -> getString(R.string.overscan_4)
        else -> "0%"
    }

    private fun osdDurationLabel(sec: Int): String = when (sec) {
        PreferencesManager.OSD_DURATION_2S -> getString(R.string.osd_duration_2s)
        PreferencesManager.OSD_DURATION_6S -> getString(R.string.osd_duration_6s)
        else -> getString(R.string.osd_duration_4s)
    }

    private fun openPreferredLanguageDialog() {
        val current = preferencesManager.getPreferredLanguagePreset()
        val presets = listOf(
            PreferencesManager.LANG_PRESET_AUTO to getString(R.string.lang_preset_auto),
            PreferencesManager.LANG_PRESET_KA_RU_EN to getString(R.string.lang_preset_ka_ru_en),
            PreferencesManager.LANG_PRESET_RU_KA_EN to getString(R.string.lang_preset_ru_ka_en),
            PreferencesManager.LANG_PRESET_EN_KA_RU to getString(R.string.lang_preset_en_ka_ru)
        )
        val initialIdx = presets.indexOfFirst { it.first == current }.coerceAtLeast(0)
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_preferred_language),
            titleIconRes = R.drawable.ic_subtitles,
            accentColor = currentAccentColor,
            options = presets.map { (preset, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (preset == current) R.drawable.ic_check else 0,
                    isSelected = preset == current,
                    onClick = {
                        preferencesManager.setPreferredLanguagePreset(preset)
                        applyTrackParameters(clearAudioOverride = false)
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_preferred_language)}: ${preferredLanguageShortLabel(preset)}",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            },
            initialFocusIndex = initialIdx
        )
    }

    private fun openWarmFilterDialog() {
        val current = preferencesManager.getWarmFilterMode()
        val choices = listOf(
            PreferencesManager.WARM_FILTER_OFF to getString(R.string.warm_filter_off),
            PreferencesManager.WARM_FILTER_SOFT to getString(R.string.warm_filter_soft),
            PreferencesManager.WARM_FILTER_WARM to getString(R.string.warm_filter_warm)
        )
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_warm_filter),
            titleIconRes = R.drawable.ic_warm,
            accentColor = currentAccentColor,
            options = choices.map { (mode, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (mode == current) R.drawable.ic_check else 0,
                    isSelected = mode == current,
                    onClick = {
                        preferencesManager.setWarmFilterMode(mode)
                        applyWarmFilter(mode)
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_warm_filter)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            }
        )
    }

    private fun openSubtitleStyleDialog(focusIndex: Int = 1) {
        val sizeMode = preferencesManager.getSubtitleSizeMode()
        val colorMode = preferencesManager.getSubtitleColorMode()
        val bgMode = preferencesManager.getSubtitleBgMode()

        val options = listOf(
            // 0
            MenuDialogs.MenuOption(title = getString(R.string.sub_header_size), isHeader = true),
            // 1
            MenuDialogs.MenuOption(
                title = getString(R.string.sub_size_small),
                iconRes = if (sizeMode == PreferencesManager.SUB_SIZE_SMALL) R.drawable.ic_check else 0,
                isSelected = sizeMode == PreferencesManager.SUB_SIZE_SMALL,
                onClick = {
                    preferencesManager.setSubtitleSizeMode(PreferencesManager.SUB_SIZE_SMALL)
                    applySubtitleStyle()
                    openSubtitleStyleDialog(focusIndex = 1)
                }
            ),
            // 2
            MenuDialogs.MenuOption(
                title = getString(R.string.sub_size_medium),
                iconRes = if (sizeMode == PreferencesManager.SUB_SIZE_MEDIUM) R.drawable.ic_check else 0,
                isSelected = sizeMode == PreferencesManager.SUB_SIZE_MEDIUM,
                onClick = {
                    preferencesManager.setSubtitleSizeMode(PreferencesManager.SUB_SIZE_MEDIUM)
                    applySubtitleStyle()
                    openSubtitleStyleDialog(focusIndex = 2)
                }
            ),
            // 3
            MenuDialogs.MenuOption(
                title = getString(R.string.sub_size_large),
                iconRes = if (sizeMode == PreferencesManager.SUB_SIZE_LARGE) R.drawable.ic_check else 0,
                isSelected = sizeMode == PreferencesManager.SUB_SIZE_LARGE,
                onClick = {
                    preferencesManager.setSubtitleSizeMode(PreferencesManager.SUB_SIZE_LARGE)
                    applySubtitleStyle()
                    openSubtitleStyleDialog(focusIndex = 3)
                }
            ),
            // 4
            MenuDialogs.MenuOption(title = getString(R.string.sub_header_color), isHeader = true),
            // 5
            MenuDialogs.MenuOption(
                title = getString(R.string.sub_color_white),
                swatchColor = 0xFFFFFFFF.toInt(),
                value = if (colorMode == PreferencesManager.SUB_COLOR_WHITE) getString(R.string.state_on) else null,
                isSelected = colorMode == PreferencesManager.SUB_COLOR_WHITE,
                onClick = {
                    preferencesManager.setSubtitleColorMode(PreferencesManager.SUB_COLOR_WHITE)
                    applySubtitleStyle()
                    openSubtitleStyleDialog(focusIndex = 5)
                }
            ),
            // 6
            MenuDialogs.MenuOption(
                title = getString(R.string.sub_color_yellow),
                swatchColor = 0xFFFFD54F.toInt(),
                value = if (colorMode == PreferencesManager.SUB_COLOR_YELLOW) getString(R.string.state_on) else null,
                isSelected = colorMode == PreferencesManager.SUB_COLOR_YELLOW,
                onClick = {
                    preferencesManager.setSubtitleColorMode(PreferencesManager.SUB_COLOR_YELLOW)
                    applySubtitleStyle()
                    openSubtitleStyleDialog(focusIndex = 6)
                }
            ),
            // 7
            MenuDialogs.MenuOption(title = getString(R.string.sub_header_bg), isHeader = true),
            // 8
            MenuDialogs.MenuOption(
                title = getString(R.string.sub_bg_semi),
                iconRes = if (bgMode == PreferencesManager.SUB_BG_SEMI) R.drawable.ic_check else 0,
                isSelected = bgMode == PreferencesManager.SUB_BG_SEMI,
                onClick = {
                    preferencesManager.setSubtitleBgMode(PreferencesManager.SUB_BG_SEMI)
                    applySubtitleStyle()
                    openSubtitleStyleDialog(focusIndex = 8)
                }
            ),
            // 9
            MenuDialogs.MenuOption(
                title = getString(R.string.sub_bg_solid),
                iconRes = if (bgMode == PreferencesManager.SUB_BG_SOLID) R.drawable.ic_check else 0,
                isSelected = bgMode == PreferencesManager.SUB_BG_SOLID,
                onClick = {
                    preferencesManager.setSubtitleBgMode(PreferencesManager.SUB_BG_SOLID)
                    applySubtitleStyle()
                    openSubtitleStyleDialog(focusIndex = 9)
                }
            ),
            // 10
            MenuDialogs.MenuOption(
                title = getString(R.string.sub_bg_none),
                iconRes = if (bgMode == PreferencesManager.SUB_BG_NONE) R.drawable.ic_check else 0,
                isSelected = bgMode == PreferencesManager.SUB_BG_NONE,
                onClick = {
                    preferencesManager.setSubtitleBgMode(PreferencesManager.SUB_BG_NONE)
                    applySubtitleStyle()
                    openSubtitleStyleDialog(focusIndex = 10)
                }
            )
        )

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_subtitle_style),
            titleIconRes = R.drawable.ic_subtitles,
            accentColor = currentAccentColor,
            options = options,
            initialFocusIndex = focusIndex
        )
    }

    private fun openColorKeysDialog(focusIndex: Int = 0) {
        val keys = listOf(
            Triple(PreferencesManager.COLOR_KEY_RED, R.string.color_key_red, 0xFFE53935.toInt()),
            Triple(PreferencesManager.COLOR_KEY_GREEN, R.string.color_key_green, 0xFF43A047.toInt()),
            Triple(PreferencesManager.COLOR_KEY_YELLOW, R.string.color_key_yellow, 0xFFFDD835.toInt()),
            Triple(PreferencesManager.COLOR_KEY_BLUE, R.string.color_key_blue, 0xFF1E88E5.toInt())
        )
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_color_keys),
            titleIconRes = R.drawable.ic_remote_keys,
            accentColor = currentAccentColor,
            options = keys.mapIndexed { idx, (keyId, titleRes, swatch) ->
                val assigned = preferencesManager.getColorKeyAction(keyId)
                MenuDialogs.MenuOption(
                    title = getString(titleRes),
                    value = colorKeyActionLabel(assigned),
                    swatchColor = swatch,
                    onClick = { openColorKeyActionPicker(keyId, idx) }
                )
            },
            initialFocusIndex = focusIndex
        )
    }

    private fun openColorKeyActionPicker(colorKeyId: Int, parentFocusIndex: Int) {
        val currentAction = preferencesManager.getColorKeyAction(colorKeyId)
        val selectedIdx = PreferencesManager.ALL_COLOR_KEY_ACTIONS.indexOf(currentAction).coerceAtLeast(0)
        MenuDialogs.showListMenu(
            activity = this,
            title = colorKeyTitle(colorKeyId),
            titleIconRes = R.drawable.ic_remote_keys,
            accentColor = currentAccentColor,
            options = PreferencesManager.ALL_COLOR_KEY_ACTIONS.map { action ->
                val isSel = action == currentAction
                MenuDialogs.MenuOption(
                    title = colorKeyActionLabel(action),
                    iconRes = if (isSel) R.drawable.ic_check else 0,
                    isSelected = isSel,
                    onClick = {
                        preferencesManager.setColorKeyAction(colorKeyId, action)
                        openColorKeysDialog(focusIndex = parentFocusIndex)
                    }
                )
            },
            initialFocusIndex = selectedIdx
        )
    }

    private fun toggleInfoBanner() {
        if (channelBanner.visibility == View.VISIBLE) {
            hideBannerImmediate()
        } else {
            showChannelInfoBanner(errorMessage = null, autoHideMs = bannerAutoHideMs())
        }
    }

    private fun openFavoritesDrawerOrToggle() {
        if (isDrawerOpen && drawerController.browsingCategoryKey == DrawerController.KEY_FAVORITES) {
            closeDrawer()
            return
        }
        hideRecentStrip()
        hideTimeshiftOverlay()
        hideDvrOverlay()
        hideAvSyncOverlay()
        openDrawer(preferredCategoryKey = DrawerController.KEY_FAVORITES)
    }

    private fun handleDialogShortcutKey(
        surface: MenuDialogs.ActiveToggleSurface,
        dialog: Dialog,
        keyCode: Int,
        event: KeyEvent
    ): Boolean {
        if (isFinishing || isDestroyed) return false
        val colorKeyId = when (keyCode) {
            KeyEvent.KEYCODE_PROG_RED -> PreferencesManager.COLOR_KEY_RED
            KeyEvent.KEYCODE_PROG_GREEN -> PreferencesManager.COLOR_KEY_GREEN
            KeyEvent.KEYCODE_PROG_YELLOW -> PreferencesManager.COLOR_KEY_YELLOW
            KeyEvent.KEYCODE_PROG_BLUE -> PreferencesManager.COLOR_KEY_BLUE
            else -> -1
        }
        if (colorKeyId >= 0) {
            val action = preferencesManager.getColorKeyAction(colorKeyId)
            val targetSurface = when (action) {
                PreferencesManager.ACTION_EPG_GRID -> MenuDialogs.ActiveToggleSurface.EPG_GRID
                PreferencesManager.ACTION_ON_NOW -> MenuDialogs.ActiveToggleSurface.ON_NOW
                PreferencesManager.ACTION_WEB_REMOTE -> MenuDialogs.ActiveToggleSurface.QR_REMOTE
                else -> null
            }
            if (targetSurface != null) {
                val alreadyOpen = surface == targetSurface || MenuDialogs.hasOpenSurface(targetSurface)
                MenuDialogs.dismissAllDialogs()
                closeDrawer()
                if (alreadyOpen) {
                    uiSoundEngine.playBack()
                } else {
                    executeColorKeyAction(action)
                }
                return true
            }
            if (action == PreferencesManager.ACTION_FAVORITES) {
                val wasDrawerFav = isDrawerOpen &&
                    drawerController.browsingCategoryKey == DrawerController.KEY_FAVORITES
                MenuDialogs.dismissAllDialogs()
                if (wasDrawerFav) {
                    uiSoundEngine.playBack()
                    closeDrawer()
                } else {
                    openDrawer(preferredCategoryKey = DrawerController.KEY_FAVORITES)
                }
                return true
            }
            if (action == PreferencesManager.ACTION_RECALL || action == PreferencesManager.ACTION_AUDIO_ONLY) {
                MenuDialogs.dismissAllDialogs()
                closeDrawer()
                executeColorKeyAction(action)
                return true
            }
            if (action != PreferencesManager.ACTION_DISABLED) {
                executeColorKeyAction(action)
                if (surface == MenuDialogs.ActiveToggleSurface.SETTINGS_HUB) {
                    settingsHubController?.refreshLive()
                }
            }
            return true
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_GUIDE,
            KeyEvent.KEYCODE_TV_CONTENTS_MENU,
            KeyEvent.KEYCODE_TV_DATA_SERVICE -> {
                val alreadyOpen = surface == MenuDialogs.ActiveToggleSurface.EPG_GRID ||
                    MenuDialogs.hasOpenSurface(MenuDialogs.ActiveToggleSurface.EPG_GRID)
                MenuDialogs.dismissAllDialogs()
                closeDrawer()
                if (alreadyOpen) uiSoundEngine.playBack() else openEpgGridDialog()
                true
            }
            KeyEvent.KEYCODE_SETTINGS -> {
                val alreadyOpen = surface == MenuDialogs.ActiveToggleSurface.SETTINGS_HUB ||
                    MenuDialogs.hasOpenSurface(MenuDialogs.ActiveToggleSurface.SETTINGS_HUB)
                MenuDialogs.dismissAllDialogs()
                closeDrawer()
                if (alreadyOpen) uiSoundEngine.playBack() else openSettingsDialog()
                true
            }
            KeyEvent.KEYCODE_SEARCH -> {
                val alreadyOpen = surface == MenuDialogs.ActiveToggleSurface.SEARCH ||
                    MenuDialogs.hasOpenSurface(MenuDialogs.ActiveToggleSurface.SEARCH)
                MenuDialogs.dismissAllDialogs()
                closeDrawer()
                if (alreadyOpen) uiSoundEngine.playBack() else openSearchDialog()
                true
            }
            KeyEvent.KEYCODE_BOOKMARK -> {
                val wasDrawerFav = isDrawerOpen &&
                    drawerController.browsingCategoryKey == DrawerController.KEY_FAVORITES
                MenuDialogs.dismissAllDialogs()
                if (wasDrawerFav) {
                    uiSoundEngine.playBack()
                    closeDrawer()
                } else {
                    openDrawer(preferredCategoryKey = DrawerController.KEY_FAVORITES)
                }
                true
            }
            KeyEvent.KEYCODE_DVR -> {
                val alreadyOpen = surface == MenuDialogs.ActiveToggleSurface.ON_NOW ||
                    MenuDialogs.hasOpenSurface(MenuDialogs.ActiveToggleSurface.ON_NOW)
                MenuDialogs.dismissAllDialogs()
                closeDrawer()
                if (alreadyOpen) uiSoundEngine.playBack() else openOnNowDialog()
                true
            }
            KeyEvent.KEYCODE_LAST_CHANNEL,
            KeyEvent.KEYCODE_TV_INPUT -> {
                MenuDialogs.dismissAllDialogs()
                closeDrawer()
                recallPreviousChannel()
                true
            }
            KeyEvent.KEYCODE_MENU -> {
                when (surface) {
                    MenuDialogs.ActiveToggleSurface.SETTINGS_HUB,
                    MenuDialogs.ActiveToggleSurface.QR_REMOTE,
                    MenuDialogs.ActiveToggleSurface.LIST_MENU,
                    MenuDialogs.ActiveToggleSurface.PROGRAM_DETAIL,
                    MenuDialogs.ActiveToggleSurface.OTHER_DIALOG -> {
                        uiSoundEngine.playBack()
                        dialog.dismiss()
                        true
                    }
                    else -> false
                }
            }
            else -> false
        }
    }

    private fun executeColorKeyAction(action: String) {
        when (action) {
            PreferencesManager.ACTION_FAVORITES -> {
                openFavoritesDrawerOrToggle()
            }
            PreferencesManager.ACTION_EPG_GRID -> {
                closeDrawer()
                hideDvrOverlay()
                hideAvSyncOverlay()
                openEpgGridDialog()
            }
            PreferencesManager.ACTION_ON_NOW -> {
                closeDrawer()
                hideDvrOverlay()
                hideAvSyncOverlay()
                openOnNowDialog()
            }
            PreferencesManager.ACTION_RECALL -> {
                closeDrawer()
                hideDvrOverlay()
                hideAvSyncOverlay()
                recallPreviousChannel()
            }
            PreferencesManager.ACTION_NIGHT_DIMMER -> {
                cycleNightDimmerQuick(showToastBanner = !isDvrVisible)
                if (isDvrVisible) updateQuickChipsUi()
            }
            PreferencesManager.ACTION_WARM_FILTER -> {
                cycleWarmFilterQuick(showToastBanner = !isDvrVisible)
                if (isDvrVisible) updateQuickChipsUi()
            }
            PreferencesManager.ACTION_NIGHT_AUDIO -> {
                toggleNightAudioQuick(showToastBanner = !isDvrVisible)
                if (isDvrVisible) updateQuickChipsUi()
            }
            PreferencesManager.ACTION_LOW_INTERNET -> {
                toggleLowInternetModeQuick(showToastBanner = !isDvrVisible)
                if (isDvrVisible) updateQuickChipsUi()
            }
            PreferencesManager.ACTION_AUDIO_ONLY -> {
                enterAmbientMode()
            }
            PreferencesManager.ACTION_ASPECT_RATIO -> {
                cycleAspectRatioQuick(showToastBanner = !isDvrVisible)
                if (isDvrVisible) updateQuickChipsUi()
            }
            PreferencesManager.ACTION_WEB_REMOTE -> {
                hideDvrOverlay()
                hideAvSyncOverlay()
                openQrRemoteDialog()
            }
            PreferencesManager.ACTION_DISABLED -> {
                // Disabled intentionally
            }
        }
    }

    private fun warmFilterLabel(mode: Int): String = when (mode) {
        PreferencesManager.WARM_FILTER_SOFT -> getString(R.string.warm_filter_soft)
        PreferencesManager.WARM_FILTER_WARM -> getString(R.string.warm_filter_warm)
        else -> getString(R.string.warm_filter_off)
    }

    private fun subtitleStyleSummary(): String {
        val sizeStr = when (preferencesManager.getSubtitleSizeMode()) {
            PreferencesManager.SUB_SIZE_SMALL -> getString(R.string.sub_size_small)
            PreferencesManager.SUB_SIZE_LARGE -> getString(R.string.sub_size_large)
            else -> getString(R.string.sub_size_medium)
        }
        val colorStr = when (preferencesManager.getSubtitleColorMode()) {
            PreferencesManager.SUB_COLOR_YELLOW -> getString(R.string.sub_color_yellow)
            else -> getString(R.string.sub_color_white)
        }
        return "$sizeStr · $colorStr"
    }

    private fun colorKeyTitle(colorKeyId: Int): String = when (colorKeyId) {
        PreferencesManager.COLOR_KEY_RED -> getString(R.string.color_key_red)
        PreferencesManager.COLOR_KEY_GREEN -> getString(R.string.color_key_green)
        PreferencesManager.COLOR_KEY_YELLOW -> getString(R.string.color_key_yellow)
        else -> getString(R.string.color_key_blue)
    }

    private fun colorKeyActionLabel(action: String): String = when (action) {
        PreferencesManager.ACTION_FAVORITES -> getString(R.string.color_action_favorites)
        PreferencesManager.ACTION_EPG_GRID -> getString(R.string.color_action_epg_grid)
        PreferencesManager.ACTION_ON_NOW -> getString(R.string.color_action_on_now)
        PreferencesManager.ACTION_RECALL -> getString(R.string.color_action_recall)
        PreferencesManager.ACTION_NIGHT_DIMMER -> getString(R.string.color_action_night_dimmer)
        PreferencesManager.ACTION_WARM_FILTER -> getString(R.string.color_action_warm_filter)
        PreferencesManager.ACTION_NIGHT_AUDIO -> getString(R.string.color_action_night_audio)
        PreferencesManager.ACTION_LOW_INTERNET -> getString(R.string.color_action_low_internet)
        PreferencesManager.ACTION_AUDIO_ONLY -> getString(R.string.color_action_audio_only)
        PreferencesManager.ACTION_ASPECT_RATIO -> getString(R.string.color_action_aspect_ratio)
        PreferencesManager.ACTION_WEB_REMOTE -> getString(R.string.color_action_web_remote)
        else -> getString(R.string.color_action_disabled)
    }

    private fun openRemoteGuideDialog() {
        MenuDialogs.showRemoteGuideDialog(
            activity = this,
            colorRedLabel = colorKeyActionLabel(preferencesManager.getColorKeyAction(PreferencesManager.COLOR_KEY_RED)),
            colorGreenLabel = colorKeyActionLabel(preferencesManager.getColorKeyAction(PreferencesManager.COLOR_KEY_GREEN)),
            colorYellowLabel = colorKeyActionLabel(preferencesManager.getColorKeyAction(PreferencesManager.COLOR_KEY_YELLOW)),
            colorBlueLabel = colorKeyActionLabel(preferencesManager.getColorKeyAction(PreferencesManager.COLOR_KEY_BLUE)),
            webRemoteEnabled = preferencesManager.isWebRemoteEnabled(),
            accentColor = currentAccentColor
        )
    }

    private fun openTextSizeDialog() {
        val isLarge = preferencesManager.isLargeTextEnabled()
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_text_size),
            titleIconRes = R.drawable.ic_text_size,
            accentColor = currentAccentColor,
            options = listOf(
                MenuDialogs.MenuOption(
                    title = getString(R.string.text_size_standard),
                    iconRes = if (!isLarge) R.drawable.ic_check else 0,
                    isSelected = !isLarge,
                    onClick = {
                        preferencesManager.setLargeTextEnabled(false)
                        applyTextSizeScale(false)
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_text_size)}: ${getString(R.string.text_size_standard)}",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.text_size_large),
                    iconRes = if (isLarge) R.drawable.ic_check else 0,
                    isSelected = isLarge,
                    onClick = {
                        preferencesManager.setLargeTextEnabled(true)
                        applyTextSizeScale(true)
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_text_size)}: ${getString(R.string.text_size_large)}",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            )
        )
    }

    private fun openQrRemoteDialog() {
        if (preferencesManager.isWebRemoteEnabled()) {
            syncWebRemoteServer()
        }
        MenuDialogs.showQrRemoteDialog(
            activity = this,
            isEnabled = preferencesManager.isWebRemoteEnabled(),
            getSessionToken = { webRemoteServer?.sessionToken },
            getSessionPin = { webRemoteServer?.sessionPin },
            accentColor = currentAccentColor,
            onToggleEnabled = { enabled ->
                preferencesManager.setWebRemoteEnabled(enabled)
                syncWebRemoteServer()
                settingsHubController?.refreshLive()
            }
        )
    }

    private fun openAudioBoostDialog() {
        val ch = currentChannel
        val chUrl = ch?.url
        val globalDb = preferencesManager.getAudioBoostDb()
        val channelOverride = preferencesManager.getChannelAudioBoostOverride(chUrl)
        val trimPct = preferencesManager.getChannelVolumeTrimPercent(chUrl)

        val options = ArrayList<MenuDialogs.MenuOption>()
        val boostChoices = listOf(
            0 to getString(R.string.boost_off),
            3 to "+3 dB",
            6 to "+6 dB",
            9 to "+9 dB"
        )

        if (ch != null && chUrl != null) {
            options.add(
                MenuDialogs.MenuOption(
                    title = "${getString(R.string.audio_header_channel_boost)} (${ch.name})",
                    isHeader = true
                )
            )
            val globalLabel = if (globalDb > 0) "+$globalDb dB" else getString(R.string.boost_off)
            options.add(
                MenuDialogs.MenuOption(
                    title = getString(R.string.audio_use_global, globalLabel),
                    iconRes = if (channelOverride == null) R.drawable.ic_check else 0,
                    isSelected = channelOverride == null,
                    onClick = {
                        preferencesManager.setChannelAudioBoostOverride(chUrl, null)
                        applyChannelAudioSettings(chUrl)
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${ch.name}: $globalLabel",
                            isError = false,
                            autoHideMs = 2_200L
                        )
                    }
                )
            )
            for ((db, label) in boostChoices) {
                val selected = channelOverride == db
                options.add(
                    MenuDialogs.MenuOption(
                        title = label,
                        iconRes = if (selected) R.drawable.ic_check else 0,
                        isSelected = selected,
                        onClick = {
                            preferencesManager.setChannelAudioBoostOverride(chUrl, db)
                            applyChannelAudioSettings(chUrl)
                            settingsHubController?.refreshLive()
                            showBannerMessage(
                                message = "${ch.name}: $label",
                                isError = false,
                                autoHideMs = 2_200L
                            )
                        }
                    )
                )
            }

            options.add(
                MenuDialogs.MenuOption(
                    title = getString(R.string.audio_header_channel_trim),
                    isHeader = true
                )
            )
            val trimChoices = listOf(
                100 to getString(R.string.audio_trim_100),
                85 to getString(R.string.audio_trim_85),
                70 to getString(R.string.audio_trim_70)
            )
            for ((pct, label) in trimChoices) {
                val selected = trimPct == pct
                options.add(
                    MenuDialogs.MenuOption(
                        title = label,
                        iconRes = if (selected) R.drawable.ic_check else 0,
                        isSelected = selected,
                        onClick = {
                            preferencesManager.setChannelVolumeTrimPercent(chUrl, pct)
                            applyChannelAudioSettings(chUrl)
                            settingsHubController?.refreshLive()
                            showBannerMessage(
                                message = "${ch.name}: $pct%",
                                isError = false,
                                autoHideMs = 2_200L
                            )
                        }
                    )
                )
            }
        }

        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.audio_header_global_boost),
                isHeader = true
            )
        )
        for ((db, label) in boostChoices) {
            val selected = globalDb == db
            options.add(
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (selected) R.drawable.ic_check else 0,
                    isSelected = selected,
                    onClick = {
                        preferencesManager.setAudioBoostDb(db)
                        applyChannelAudioSettings(chUrl)
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_audio_boost)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            )
        }

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_audio_boost),
            titleIconRes = R.drawable.ic_volume,
            accentColor = currentAccentColor,
            options = options
        )
    }

    private fun openNightDimmerDialog() {
        val current = preferencesManager.getNightDimmerPercent()
        val choices = listOf(
            0 to getString(R.string.dimmer_off),
            20 to "20%",
            40 to "40%",
            60 to "60%"
        )
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_night_dimmer),
            titleIconRes = R.drawable.ic_moon,
            accentColor = currentAccentColor,
            options = choices.map { (pct, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (pct == current) R.drawable.ic_check else 0,
                    isSelected = pct == current,
                    onClick = {
                        preferencesManager.setNightDimmerPercent(pct)
                        applyNightDimmer(pct)
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_night_dimmer)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            }
        )
    }

    private fun openHideCategoriesDialog(focusIndex: Int = 0) {
        val allCats = LinkedHashSet<String>()
        for (ch in rawAllChannels) {
            if (ch.category.isNotBlank()) allCats.add(ch.category)
        }
        val catList = allCats.toList()
        if (catList.isEmpty()) return

        val hidden = preferencesManager.getHiddenCategories()
        val options = catList.mapIndexed { idx, catName ->
            val isVisible = !hidden.contains(catName)
            MenuDialogs.MenuOption(
                title = catName,
                toggleState = isVisible,
                iconRes = if (isVisible) R.drawable.ic_tv else R.drawable.ic_eye_off,
                isSelected = isVisible,
                onClick = {
                    preferencesManager.toggleHiddenCategory(catName)
                    rebuildVisibleChannelsAndCategories()
                    refreshActiveAndBrowsingLists()
                    openHideCategoriesDialog(focusIndex = idx)
                }
            )
        }

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_hide_categories),
            titleIconRes = R.drawable.ic_eye_off,
            accentColor = currentAccentColor,
            options = options,
            initialFocusIndex = focusIndex
        )
    }

    private fun openAspectRatioDialog() {
        val ch = currentChannel
        val chUrl = ch?.url
        val globalMode = preferencesManager.getAspectRatioMode()
        val channelOverride = preferencesManager.getChannelAspectRatioOverride(chUrl)
        val modes = listOf(
            PreferencesManager.ASPECT_FIT to getString(R.string.aspect_fit),
            PreferencesManager.ASPECT_FILL to getString(R.string.aspect_fill),
            PreferencesManager.ASPECT_ZOOM to getString(R.string.aspect_zoom),
            PreferencesManager.ASPECT_16_9 to getString(R.string.aspect_16_9)
        )

        val options = ArrayList<MenuDialogs.MenuOption>()
        if (!chUrl.isNullOrBlank()) {
            options.add(
                MenuDialogs.MenuOption(
                    title = "${getString(R.string.aspect_header_channel)} — ${ch.name}",
                    isHeader = true
                )
            )
            options.add(
                MenuDialogs.MenuOption(
                    title = getString(R.string.aspect_use_global, aspectRatioLabel(globalMode)),
                    iconRes = if (channelOverride == null) R.drawable.ic_check else 0,
                    isSelected = channelOverride == null,
                    onClick = {
                        preferencesManager.setChannelAspectRatioOverride(chUrl, null)
                        applyAspectRatioMode(globalMode)
                        if (isDvrVisible) updateQuickChipsUi()
                        showBannerMessage(
                            message = "${getString(R.string.settings_aspect_ratio)}: ${aspectRatioLabel(globalMode)}",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            )
            for ((mode, label) in modes) {
                val selected = channelOverride == mode
                options.add(
                    MenuDialogs.MenuOption(
                        title = label,
                        iconRes = if (selected) R.drawable.ic_check else 0,
                        isSelected = selected,
                        onClick = {
                            preferencesManager.setChannelAspectRatioOverride(chUrl, mode)
                            applyAspectRatioMode(mode)
                            if (isDvrVisible) updateQuickChipsUi()
                            showBannerMessage(
                                message = "${getString(R.string.settings_aspect_ratio)}: $label",
                                isError = false,
                                autoHideMs = 2_500L
                            )
                        }
                    )
                )
            }
            options.add(MenuDialogs.MenuOption(title = getString(R.string.aspect_header_global), isHeader = true))
        }

        for ((mode, label) in modes) {
            val selected = globalMode == mode
            options.add(
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (selected) R.drawable.ic_check else 0,
                    isSelected = selected,
                    onClick = {
                        preferencesManager.setAspectRatioMode(mode)
                        if (channelOverride == null) {
                            applyAspectRatioMode(mode)
                            if (isDvrVisible) updateQuickChipsUi()
                        }
                        showBannerMessage(
                            message = "${getString(R.string.settings_aspect_ratio)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            )
        }

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_aspect_ratio),
            titleIconRes = R.drawable.ic_aspect,
            accentColor = currentAccentColor,
            options = options
        )
    }

    private fun openVideoQualityDialog() {
        val current = preferencesManager.getMaxVideoHeight()
        val qualities = listOf(
            0 to getString(R.string.quality_auto),
            1080 to "1080p",
            720 to "720p",
            480 to "480p",
            360 to "360p"
        )
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_quality),
            titleIconRes = R.drawable.ic_quality,
            accentColor = currentAccentColor,
            options = qualities.map { (height, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (height == current) R.drawable.ic_check else 0,
                    isSelected = height == current,
                    onClick = {
                        preferencesManager.setMaxVideoHeight(height)
                        applyTrackParameters(clearAudioOverride = false)
                        showBannerMessage(
                            message = "${getString(R.string.settings_quality)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            }
        )
    }

    private fun openBufferModeDialog() {
        val current = preferencesManager.getBufferMode()
        val modes = listOf(
            PreferencesManager.BUFFER_ULTRA_FAST to getString(R.string.buffer_ultra_fast),
            PreferencesManager.BUFFER_BALANCED to getString(R.string.buffer_balanced),
            PreferencesManager.BUFFER_STABLE to getString(R.string.buffer_stable)
        )
        val initialIdx = modes.indexOfFirst { it.first == current }.coerceAtLeast(0)
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_buffer_mode),
            titleIconRes = R.drawable.ic_buffer,
            accentColor = currentAccentColor,
            options = modes.map { (mode, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (mode == current) R.drawable.ic_check else 0,
                    isSelected = mode == current,
                    onClick = {
                        if (mode != current) {
                            preferencesManager.setBufferMode(mode)
                            initializePlayer()
                            currentChannel?.let { prepareAndPlay(it, failoverManager.streamUrlIndex) }
                        }
                        settingsHubController?.refreshLive()
                        showBannerMessage(
                            message = "${getString(R.string.settings_buffer_mode)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            },
            initialFocusIndex = initialIdx
        )
    }

    private fun openTracksDialog() {
        val player = exoPlayer
        val selector = trackSelector
        if (player == null || selector == null) return

        val tracks = player.currentTracks
        val channelUrl = currentChannel?.url
        val options = ArrayList<MenuDialogs.MenuOption>()

        options.add(MenuDialogs.MenuOption(title = getString(R.string.tracks_audio_header), isHeader = true))
        var audioFound = 0
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                audioFound++
                val fmt = group.getTrackFormat(i)
                val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                    ?.let { Locale(it).displayLanguage }
                val chLabel = when {
                    fmt.channelCount >= 6 -> "5.1"
                    fmt.channelCount == 2 -> "Stereo"
                    fmt.channelCount == 1 -> "Mono"
                    else -> null
                }
                val title = listOfNotNull(
                    fmt.label?.takeIf { it.isNotBlank() },
                    lang,
                    chLabel
                ).distinct().joinToString(" · ").ifEmpty { "Audio #$audioFound" }

                val trackGroup = group.mediaTrackGroup
                val trackIndex = i
                val isSel = group.isTrackSelected(i)
                options.add(
                    MenuDialogs.MenuOption(
                        title = title,
                        iconRes = if (isSel) R.drawable.ic_check else 0,
                        isSelected = isSel,
                        onClick = {
                            playerConfigHelper.selectAudioTrackOverride(
                                selector = selector,
                                group = trackGroup,
                                trackIndex = trackIndex,
                                format = fmt,
                                channelUrl = channelUrl,
                                onPersistTrackKey = { url, key ->
                                    preferencesManager.setChannelAudioTrackKey(url, key)
                                }
                            )
                        }
                    )
                )
            }
        }
        if (audioFound == 0) {
            options.add(MenuDialogs.MenuOption(title = getString(R.string.tracks_none), isHeader = true))
        }

        options.add(MenuDialogs.MenuOption(title = getString(R.string.tracks_subtitle_header), isHeader = true))
        val textDisabled = selector.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        var anyTextSelected = false
        val textOptions = ArrayList<MenuDialogs.MenuOption>()

        var subFound = 0
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                subFound++
                val fmt = group.getTrackFormat(i)
                val selected = !textDisabled && group.isTrackSelected(i)
                if (selected) anyTextSelected = true
                val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                    ?.let { Locale(it).displayLanguage }
                val title = listOfNotNull(
                    fmt.label?.takeIf { it.isNotBlank() },
                    lang
                ).distinct().joinToString(" · ").ifEmpty { "Subtitle #$subFound" }

                val trackGroup = group.mediaTrackGroup
                val trackIndex = i
                textOptions.add(
                    MenuDialogs.MenuOption(
                        title = title,
                        iconRes = if (selected) R.drawable.ic_check else 0,
                        isSelected = selected,
                        onClick = {
                            playerConfigHelper.selectSubtitleTrackOverride(
                                selector = selector,
                                group = trackGroup,
                                trackIndex = trackIndex
                            )
                        }
                    )
                )
            }
        }

        val subsOffSelected = textDisabled || !anyTextSelected
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.subtitles_off),
                iconRes = if (subsOffSelected) R.drawable.ic_check else 0,
                isSelected = subsOffSelected,
                onClick = {
                    playerConfigHelper.selectSubtitleTrackOverride(
                        selector = selector,
                        group = null,
                        trackIndex = 0
                    )
                }
            )
        )
        options.addAll(textOptions)

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_audio_subtitles),
            titleIconRes = R.drawable.ic_subtitles,
            accentColor = currentAccentColor,
            options = options
        )
    }

    private fun openM3uManagerDialog() {
        val savedUrls = preferencesManager.getCustomM3uUrls()
        val options = ArrayList<MenuDialogs.MenuOption>()
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.m3u_add_button),
                iconRes = R.drawable.ic_playlist,
                isSelected = true,
                onClick = {
                    MenuDialogs.showM3uInputDialog(this, accentColor = currentAccentColor) { url ->
                        if (WebRemoteServer.isSafeExternalStreamUrl(url)) {
                            if (preferencesManager.addCustomM3uUrl(url)) {
                                showBannerMessage(
                                    message = getString(R.string.m3u_added_msg),
                                    isError = false,
                                    autoHideMs = bannerAutoHideMs()
                                )
                                loadPlaylist(isManualRefresh = true)
                            }
                        } else if (url.isNotEmpty()) {
                            showBannerMessage(
                                message = getString(R.string.m3u_invalid_url),
                                isError = true,
                                autoHideMs = bannerAutoHideMs()
                            )
                        }
                    }
                }
            )
        )

        for (url in savedUrls) {
            options.add(
                MenuDialogs.MenuOption(
                    title = url,
                    iconRes = R.drawable.ic_close,
                    isDestructive = true,
                    onClick = {
                        preferencesManager.removeCustomM3uUrl(url)
                        showBannerMessage(
                            message = getString(R.string.m3u_removed_msg),
                            isError = false,
                            autoHideMs = bannerAutoHideMs()
                        )
                        loadPlaylist(isManualRefresh = true)
                    }
                )
            )
        }

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.m3u_manager_title),
            titleIconRes = R.drawable.ic_playlist,
            accentColor = currentAccentColor,
            options = options
        )
    }

    private fun activePlaylistShortLabel(): String {
        val activeId = playlistProfileManager.getActiveProfileId()
        val profiles = playlistProfileManager.getProfiles()
        return when (activeId) {
            PlaylistProfileManager.ACTIVE_PRIMARY -> getString(R.string.playlists_mode_primary)
            PlaylistProfileManager.ACTIVE_ALL -> {
                val enabledCount = profiles.count { it.enabled }
                if (enabledCount > 0) "${getString(R.string.playlists_mode_all)} (+$enabledCount)"
                else getString(R.string.playlists_mode_primary)
            }
            else -> profiles.firstOrNull { it.id == activeId }?.name ?: getString(R.string.playlists_mode_all)
        }
    }

    private fun openPlaylistsManagerDialog() {
        val activeId = playlistProfileManager.getActiveProfileId()
        val profiles = playlistProfileManager.getProfiles()
        val options = ArrayList<MenuDialogs.MenuOption>()

        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.playlists_header_active),
                isHeader = true
            )
        )
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.playlists_mode_all),
                iconRes = if (activeId == PlaylistProfileManager.ACTIVE_ALL) R.drawable.ic_check else 0,
                isSelected = activeId == PlaylistProfileManager.ACTIVE_ALL,
                onClick = {
                    playlistProfileManager.setActiveProfileId(PlaylistProfileManager.ACTIVE_ALL)
                    settingsHubController?.refreshLive()
                    showBannerMessage(
                        message = getString(R.string.playlists_switched_msg, getString(R.string.playlists_mode_all)),
                        isError = false,
                        autoHideMs = bannerAutoHideMs()
                    )
                    loadPlaylist(isManualRefresh = true)
                }
            )
        )
        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.playlists_mode_primary),
                iconRes = if (activeId == PlaylistProfileManager.ACTIVE_PRIMARY) R.drawable.ic_check else 0,
                isSelected = activeId == PlaylistProfileManager.ACTIVE_PRIMARY,
                onClick = {
                    playlistProfileManager.setActiveProfileId(PlaylistProfileManager.ACTIVE_PRIMARY)
                    settingsHubController?.refreshLive()
                    showBannerMessage(
                        message = getString(R.string.playlists_switched_msg, getString(R.string.playlists_mode_primary)),
                        isError = false,
                        autoHideMs = bannerAutoHideMs()
                    )
                    loadPlaylist(isManualRefresh = true)
                }
            )
        )

        if (profiles.isNotEmpty()) {
            options.add(
                MenuDialogs.MenuOption(
                    title = getString(R.string.playlists_header_manage),
                    isHeader = true
                )
            )
            for (profile in profiles) {
                val typeTag = if (profile.type == PlaylistProfileManager.TYPE_XTREAM) "Xtream" else "M3U"
                val stateTag = when {
                    activeId == profile.id -> "$typeTag · ${getString(R.string.state_on)}"
                    profile.enabled -> typeTag
                    else -> "$typeTag · ${getString(R.string.state_off)}"
                }
                options.add(
                    MenuDialogs.MenuOption(
                        title = profile.name,
                        value = stateTag,
                        iconRes = if (activeId == profile.id) R.drawable.ic_check else R.drawable.ic_playlist,
                        isSelected = activeId == profile.id,
                        onClick = { openPlaylistProfileActionsDialog(profile) }
                    )
                )
            }
        }

        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.playlists_add_m3u),
                iconRes = R.drawable.ic_playlist,
                onClick = {
                    MenuDialogs.showM3uInputDialog(this, accentColor = currentAccentColor) { url ->
                        if (WebRemoteServer.isSafeExternalStreamUrl(url)) {
                            val label = Uri.parse(url).host?.take(28)?.ifEmpty { "M3U" } ?: "M3U"
                            val added = playlistProfileManager.addM3uProfile(label, url)
                            if (added != null) {
                                settingsHubController?.refreshLive()
                                showBannerMessage(
                                    message = getString(R.string.m3u_added_msg),
                                    isError = false,
                                    autoHideMs = bannerAutoHideMs()
                                )
                                loadPlaylist(isManualRefresh = true)
                            }
                        } else if (url.isNotEmpty()) {
                            showBannerMessage(
                                message = getString(R.string.m3u_invalid_url),
                                isError = true,
                                autoHideMs = bannerAutoHideMs()
                            )
                        }
                    }
                }
            )
        )

        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.playlists_add_hint_phone),
                isHeader = true
            )
        )

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.playlists_title),
            titleIconRes = R.drawable.ic_playlist,
            accentColor = currentAccentColor,
            options = options
        )
    }

    private fun openPlaylistProfileActionsDialog(profile: PlaylistProfileManager.PlaylistProfile) {
        val actions = listOf(
            MenuDialogs.MenuOption(
                title = getString(R.string.playlists_action_activate),
                iconRes = R.drawable.ic_check,
                isSelected = playlistProfileManager.getActiveProfileId() == profile.id,
                onClick = {
                    playlistProfileManager.setActiveProfileId(profile.id)
                    settingsHubController?.refreshLive()
                    showBannerMessage(
                        message = getString(R.string.playlists_switched_msg, profile.name),
                        isError = false,
                        autoHideMs = bannerAutoHideMs()
                    )
                    loadPlaylist(isManualRefresh = true)
                }
            ),
            MenuDialogs.MenuOption(
                title = if (profile.enabled) getString(R.string.playlists_action_toggle_off)
                else getString(R.string.playlists_action_toggle_on),
                iconRes = R.drawable.ic_playlist,
                onClick = {
                    playlistProfileManager.toggleProfileEnabled(profile.id)
                    settingsHubController?.refreshLive()
                    loadPlaylist(isManualRefresh = true)
                }
            ),
            MenuDialogs.MenuOption(
                title = getString(R.string.playlists_action_delete),
                iconRes = R.drawable.ic_close,
                isDestructive = true,
                onClick = {
                    playlistProfileManager.deleteProfile(profile.id)
                    settingsHubController?.refreshLive()
                    showBannerMessage(
                        message = getString(R.string.playlists_deleted_msg),
                        isError = false,
                        autoHideMs = bannerAutoHideMs()
                    )
                    loadPlaylist(isManualRefresh = true)
                }
            )
        )
        MenuDialogs.showListMenu(
            activity = this,
            title = profile.name,
            titleIconRes = R.drawable.ic_playlist,
            accentColor = currentAccentColor,
            options = actions
        )
    }

    private fun openHiddenSystemSettings() {
        val opened = updateManager.openHiddenInstallSettings(this)
        if (!opened) {
            showBannerMessage(
                message = getString(R.string.update_settings_unavailable),
                isError = true,
                autoHideMs = bannerAutoHideMs()
            )
        }
    }

    private fun requestStoragePermissionAndRun(onGranted: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            onGranted()
        } else {
            pendingStoragePermissionAction = onGranted
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_WRITE_EXTERNAL_STORAGE
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_WRITE_EXTERNAL_STORAGE) {
            val action = pendingStoragePermissionAction
            pendingStoragePermissionAction = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                action?.invoke()
            } else {
                showBannerMessage(
                    message = getString(R.string.update_storage_permission_needed),
                    isError = true,
                    autoHideMs = bannerAutoHideMs()
                )
            }
        }
    }

    private fun revokeAllRemoteSessions() {
        val server = webRemoteServer
        val newPin = if (server != null) {
            server.revokeAllSessionsAndRotatePin()
        } else {
            syncWebRemoteServer()
            webRemoteServer?.revokeAllSessionsAndRotatePin() ?: "----"
        }
        showBannerMessage(
            message = getString(R.string.msg_remotes_revoked, newPin),
            isError = false,
            autoHideMs = 4_500L
        )
        settingsHubController?.refreshLive()
    }

    private fun exportVerifiedApkAndNotify(
        cachedApk: File,
        onResult: ((String, Boolean) -> Unit)? = null
    ) {
        requestStoragePermissionAndRun {
            backgroundExecutor.execute {
                val exported = updateManager.exportVerifiedApkToDownloads(
                    this@MainActivity,
                    cachedApk
                )
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    val msg = if (exported != null) {
                        getString(R.string.update_saved_to_downloads)
                    } else {
                        getString(R.string.update_save_failed)
                    }
                    val isErr = exported == null
                    if (onResult != null) {
                        onResult(msg, isErr)
                    } else {
                        showBannerMessage(msg, isErr, bannerAutoHideMs())
                    }
                    if (exported != null) {
                        updateManager.openDownloadsViewer(this@MainActivity)
                    }
                }
            }
        }
    }

    private fun handlePendingUpdateResumeIfNeeded() {
        val pendingApk = pendingUpdateApkFile ?: return
        if (!pendingApk.exists()) {
            pendingUpdateApkFile = null
            pendingInstallLaunchedAtMs = 0L
            awaitingInstallPermissionReturn = false
            return
        }
        if (awaitingInstallPermissionReturn) {
            awaitingInstallPermissionReturn = false
            if (updateManager.canRequestPackageInstallsSafe()) {
                pendingUpdateApkFile = null
                pendingInstallLaunchedAtMs = 0L
                updateManager.installApk(this, pendingApk)
            } else {
                pendingUpdateApkFile = null
                pendingInstallLaunchedAtMs = 0L
            }
            return
        }
        if (pendingInstallLaunchedAtMs > 0L) {
            val elapsed = SystemClock.elapsedRealtime() - pendingInstallLaunchedAtMs
            pendingInstallLaunchedAtMs = 0L
            if (elapsed in 100L..6_000L &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !updateManager.canRequestPackageInstallsSafe()
            ) {
                MenuDialogs.showInstallPermissionHelperDialog(
                    activity = this,
                    accentColor = currentAccentColor,
                    onOpenSettings = {
                        awaitingInstallPermissionReturn = true
                        val opened = updateManager.openHiddenInstallSettings(this)
                        if (!opened) {
                            awaitingInstallPermissionReturn = false
                            showBannerMessage(
                                message = getString(R.string.update_settings_unavailable),
                                isError = true,
                                autoHideMs = bannerAutoHideMs()
                            )
                        }
                    },
                    onSaveToDownloads = if (pendingApk.exists()) {
                        { exportVerifiedApkAndNotify(pendingApk) }
                    } else {
                        null
                    }
                )
            } else if (elapsed > 6_000L) {
                pendingUpdateApkFile = null
            }
        }
    }

    private fun onApkInstallAttempted(apkFile: File, launched: Boolean) {
        pendingUpdateApkFile = apkFile
        if (launched) {
            pendingInstallLaunchedAtMs = SystemClock.elapsedRealtime()
            awaitingInstallPermissionReturn = false
            updateDownloadState = "launched"
            updateDownloadProgress = 100
        } else {
            pendingInstallLaunchedAtMs = 0L
            updateDownloadState = "error"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !updateManager.canRequestPackageInstallsSafe()) {
                MenuDialogs.showInstallPermissionHelperDialog(
                    activity = this,
                    accentColor = currentAccentColor,
                    onOpenSettings = {
                        awaitingInstallPermissionReturn = true
                        val opened = updateManager.openHiddenInstallSettings(this)
                        if (!opened) {
                            awaitingInstallPermissionReturn = false
                            showBannerMessage(
                                message = getString(R.string.update_settings_unavailable),
                                isError = true,
                                autoHideMs = bannerAutoHideMs()
                            )
                        }
                    },
                    onSaveToDownloads = if (apkFile.exists()) {
                        { exportVerifiedApkAndNotify(apkFile) }
                    } else {
                        null
                    }
                )
            }
        }
    }

    private fun startDirectUpdateDownloadAndInstall(updateInfo: AppUpdateInfo) {
        updateDownloadState = "downloading"
        updateDownloadProgress = 0
        backgroundExecutor.execute {
            val result = updateManager.downloadApk(updateInfo.apkUrl, updateInfo.sha256) { pct ->
                updateDownloadProgress = pct
            }
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (result.status == UpdateManager.DownloadStatus.SUCCESS && result.file != null) {
                    val launched = updateManager.installApk(this, result.file) == UpdateManager.InstallResult.LAUNCHED
                    onApkInstallAttempted(result.file, launched)
                    showBannerMessage(
                        message = getString(
                            if (launched) R.string.update_installer_launched else R.string.update_install_blocked
                        ),
                        isError = !launched,
                        autoHideMs = bannerAutoHideMs()
                    )
                } else {
                    updateDownloadState = "error"
                    val errRes = when (result.status) {
                        UpdateManager.DownloadStatus.CHECKSUM_MISMATCH -> R.string.update_checksum_mismatch
                        UpdateManager.DownloadStatus.SIGNATURE_MISMATCH -> R.string.update_signature_mismatch
                        UpdateManager.DownloadStatus.INVALID_URL -> R.string.update_invalid_url
                        UpdateManager.DownloadStatus.INVALID_APK -> R.string.update_invalid_apk
                        else -> R.string.update_download_failed
                    }
                    showBannerMessage(
                        message = getString(errRes),
                        isError = true,
                        autoHideMs = bannerAutoHideMs()
                    )
                }
            }
        }
    }

    private fun openUpdateDialogFor(updateInfo: AppUpdateInfo, autoStartDownload: Boolean) {
        MenuDialogs.showUpdateDialog(
            activity = this,
            updateInfo = updateInfo,
            updateManager = updateManager,
            executor = backgroundExecutor,
            mainHandler = mainHandler,
            accentColor = currentAccentColor,
            autoStartDownload = autoStartDownload,
            onInstallAttempted = { apkFile, launched ->
                onApkInstallAttempted(apkFile, launched)
            },
            onSaveToDownloadsRequested = { cachedApk, callback ->
                exportVerifiedApkAndNotify(cachedApk, onResult = callback)
            },
            onMessage = { msg, isErr ->
                showBannerMessage(msg, isErr, bannerAutoHideMs())
            }
        )
    }

    private fun checkAppUpdate(manual: Boolean) {
        if (manual) {
            showBannerMessage(
                message = getString(R.string.update_checking),
                isError = false,
                autoHideMs = bannerAutoHideMs()
            )
        }

        backgroundExecutor.execute {
            val updateInfo = updateManager.checkForUpdate()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                latestAvailableUpdate = updateInfo
                if (settingsHubController?.isShowing() == true) {
                    settingsHubController?.refreshLive(restoreOptionFocus = false)
                }
                if (updateInfo != null) {
                    if (manual) {
                        hideUpdateBanner()
                        openUpdateDialogFor(updateInfo, autoStartDownload = false)
                    } else if (preferencesManager.getDismissedUpdateVersionCode() != updateInfo.versionCode) {
                        showUpdateBanner(updateInfo)
                    }
                } else if (manual) {
                    showBannerMessage(
                        message = getString(R.string.update_up_to_date, "v${BuildConfig.VERSION_NAME}"),
                        isError = false,
                        autoHideMs = bannerAutoHideMs()
                    )
                }
            }
        }
    }

    private fun aspectRatioLabel(mode: Int): String = when (mode) {
        PreferencesManager.ASPECT_FILL -> getString(R.string.aspect_fill)
        PreferencesManager.ASPECT_ZOOM -> getString(R.string.aspect_zoom)
        PreferencesManager.ASPECT_16_9 -> getString(R.string.aspect_16_9)
        else -> getString(R.string.aspect_fit)
    }

    private fun videoQualityLabel(maxHeight: Int): String =
        if (maxHeight > 0) "${maxHeight}p" else getString(R.string.quality_auto)

    private fun bufferModeShortLabel(mode: Int): String = when (mode) {
        PreferencesManager.BUFFER_ULTRA_FAST -> getString(R.string.buffer_ultra_fast)
        PreferencesManager.BUFFER_STABLE -> getString(R.string.buffer_stable)
        else -> getString(R.string.buffer_balanced_short)
    }

    private fun preferredLanguageShortLabel(preset: Int): String = when (preset) {
        PreferencesManager.LANG_PRESET_KA_RU_EN -> getString(R.string.lang_preset_ka_short)
        PreferencesManager.LANG_PRESET_RU_KA_EN -> getString(R.string.lang_preset_ru_short)
        PreferencesManager.LANG_PRESET_EN_KA_RU -> getString(R.string.lang_preset_en_short)
        else -> getString(R.string.lang_preset_auto_short)
    }

    private fun openDrawer(preferredCategoryKey: String? = null) {
        hideUnavailableOverlay(immediate = true)
        hideUpdateBanner()
        drawerController.openDrawer(preferredCategoryKey)
    }

    private fun closeDrawer() {
        drawerController.closeDrawer()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            cancelIdleScreensaverTimer()
            if (event.repeatCount == 0 && ::uiSoundEngine.isInitialized) {
                val hasActiveOverlay = isDrawerOpen || isDvrVisible ||
                    isRecentStripVisible || isTimeshiftVisible || isAvSyncVisible ||
                    (::layoutUpdateBanner.isInitialized && layoutUpdateBanner.visibility == View.VISIBLE)
                if (hasActiveOverlay) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> uiSoundEngine.playSelect()
                        KeyEvent.KEYCODE_BACK,
                        KeyEvent.KEYCODE_ESCAPE -> uiSoundEngine.playBack()
                    }
                }
            }
        }
        if (::keyInputHandler.isInitialized && keyInputHandler.dispatchKeyEvent(event)) {
            scheduleIdleScreensaverIfPaused()
            return true
        }
        val handled = super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP) {
            scheduleIdleScreensaverIfPaused()
        }
        return handled
    }

    private fun handleBackAction() {
        if (::layoutUnavailableOverlay.isInitialized && layoutUnavailableOverlay.visibility == View.VISIBLE) {
            hideUnavailableOverlay(immediate = false)
            return
        }
        if (::layoutUpdateBanner.isInitialized && layoutUpdateBanner.visibility == View.VISIBLE) {
            hideUpdateBanner()
            return
        }
        if (::keyInputHandler.isInitialized) {
            keyInputHandler.handleBackAction()
        }
    }

    private fun tuneToChannelNumber(channelNumber: Int) {
        val masterList = masterNumberedChannels
        val target = masterList.firstOrNull { it.number == channelNumber }
        if (target != null) {
            val visibleMatch = visibleChannels.firstOrNull { it.url == target.url }
            if (visibleMatch != null) {
                val inActive = drawerController.currentPlaybackList.any { it.url == visibleMatch.url }
                if (!inActive) {
                    drawerController.activeCategoryKey = DrawerController.KEY_ALL
                    drawerController.currentPlaybackList = visibleChannels
                }
                playChannel(visibleMatch, recordPrevious = true, showBanner = true)
            } else {
                drawerController.activeCategoryKey = DrawerController.KEY_ALL
                drawerController.currentPlaybackList = visibleChannels.ifEmpty { masterList }
                playChannel(target, recordPrevious = true, showBanner = true)
            }
        } else {
            showBannerMessage(
                message = getString(R.string.msg_channel_not_found, channelNumber),
                isError = false,
                autoHideMs = bannerAutoHideMs()
            )
        }
    }

    private fun showChannelPreviewBanner(channel: Channel) {
        populateBannerChannelHeader(channel, isPreview = true)
        tvBannerMessage.visibility = View.GONE
        displayBanner(bannerAutoHideMs())
    }

    private fun showChannelInfoBanner(errorMessage: String?, autoHideMs: Long?) {
        val channel = currentChannel ?: return
        populateBannerChannelHeader(channel, isPreview = false)

        if (errorMessage != null) {
            tvBannerMessage.text = errorMessage
            tvBannerMessage.setTextColor(ContextCompat.getColor(this, R.color.error_red))
            tvBannerMessage.visibility = View.VISIBLE
        } else {
            tvBannerMessage.visibility = View.GONE
        }

        displayBanner(autoHideMs)
    }

    private fun showBannerMessage(message: String, isError: Boolean, autoHideMs: Long?) {
        val channel = currentChannel
        if (channel != null && !isDrawerOpen && !isDvrVisible && !isAvSyncVisible && !isRecentStripVisible && !isTimeshiftVisible) {
            populateBannerChannelHeader(channel, isPreview = false)
        } else {
            bannerChannelHeader.visibility = View.GONE
            epgContainer.visibility = View.GONE
        }

        tvBannerMessage.text = message
        tvBannerMessage.setTextColor(
            ContextCompat.getColor(
                this,
                if (isError) R.color.error_red else R.color.text_primary
            )
        )
        tvBannerMessage.visibility = View.VISIBLE

        displayBanner(autoHideMs)
    }

    private fun populateBannerChannelHeader(channel: Channel, isPreview: Boolean) {
        val number = if (isCastMode && !isPreview) {
            0
        } else if (channel.number > 0) {
            channel.number
        } else {
            masterNumberedChannels.firstOrNull { it.url == channel.url }?.number ?: 0
        }

        bannerChannelHeader.visibility = View.VISIBLE
        bannerMetaRow.visibility = View.VISIBLE
        tvBannerNumber.text = if (number > 0) number.toString() else "C"
        logoLoader.load(channel.logo, ivBannerLogo, tvBannerNumber, channel.name, currentAccentColor)

        if (number > 0) {
            tvBannerNumberPill.text = "#$number"
            tvBannerNumberPill.visibility = View.VISIBLE
        } else {
            tvBannerNumberPill.visibility = View.GONE
        }

        tvBannerName.text = channel.name
        tvBannerCategory.text = channel.category
        ivBannerFavorite.visibility =
            if (!isCastMode && preferencesManager.isFavorite(channel.url)) View.VISIBLE else View.GONE

        refreshLiveBannerMetadata(targetChannel = channel, isPreview = isPreview)
    }

    private fun refreshLiveBannerMetadata(
        targetChannel: Channel? = pendingZapChannel ?: currentChannel,
        isPreview: Boolean = pendingZapChannel != null
    ) {
        val channel = targetChannel ?: return
        val ultraMinimal = preferencesManager.isUltraMinimalBannerEnabled()
        tvBannerClock.text = formatClock(System.currentTimeMillis())
        tvBannerClock.visibility = if (ultraMinimal) View.GONE else View.VISIBLE

        if (ultraMinimal) {
            bannerMetaRow.visibility = View.GONE
        } else {
            bannerMetaRow.visibility = View.VISIBLE
            when {
                isCastMode && !isPreview -> {
                    pillBannerLive.setBackgroundResource(R.drawable.bg_meta_badge)
                    ivBannerLiveDot.visibility = View.GONE
                    tvBannerLiveText.text = getString(R.string.epg_tag_cast)
                    tvBannerLiveText.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
                isArchiveMode && !isPreview -> {
                    pillBannerLive.setBackgroundResource(R.drawable.bg_meta_badge)
                    ivBannerLiveDot.visibility = View.GONE
                    tvBannerLiveText.text = getString(R.string.epg_tag_archive)
                    tvBannerLiveText.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
                else -> {
                    pillBannerLive.setBackgroundResource(R.drawable.bg_pill_live)
                    ivBannerLiveDot.visibility = View.VISIBLE
                    tvBannerLiveText.text = getString(R.string.epg_tag_live)
                    tvBannerLiveText.setTextColor(ContextCompat.getColor(this, R.color.live_red))
                }
            }

            if (!isPreview && !currentResolutionBadge.isNullOrEmpty()) {
                tvBannerResolution.text = currentResolutionBadge
                tvBannerResolution.visibility = View.VISIBLE
            } else {
                tvBannerResolution.visibility = View.GONE
            }

            if (!isPreview && !currentAudioBadge.isNullOrEmpty()) {
                tvBannerAudio.text = currentAudioBadge
                tvBannerAudio.visibility = View.VISIBLE
            } else {
                tvBannerAudio.visibility = View.GONE
            }

            val boostDb = preferencesManager.getEffectiveAudioBoostDb(channel.url)
            val trimPct = preferencesManager.getChannelVolumeTrimPercent(channel.url)
            val boostText = when {
                boostDb > 0 && trimPct < 100 -> "+$boostDb dB · $trimPct%"
                boostDb > 0 -> "+$boostDb dB"
                trimPct < 100 -> "$trimPct%"
                else -> null
            }
            if (boostText != null) {
                tvBannerBoost.text = boostText
                tvBannerBoost.visibility = View.VISIBLE
            } else {
                tvBannerBoost.visibility = View.GONE
            }
        }

        val nowMs = System.currentTimeMillis()
        val (currentProg, nextProg) = epgManager.getCurrentAndNext(channel.epgId, nowMs, channel.name)
        if (currentProg != null || (!ultraMinimal && nextProg != null)) {
            epgContainer.visibility = View.VISIBLE
            if (currentProg != null) {
                val timeStr = formatClock(currentProg.startMs)
                tvEpgNow.text = if (ultraMinimal) {
                    currentProg.title
                } else {
                    getString(R.string.epg_now_prefix, "$timeStr ${currentProg.title}")
                }
                tvEpgNow.visibility = View.VISIBLE
                val duration = (currentProg.endMs - currentProg.startMs).coerceAtLeast(1L)
                val elapsed = (nowMs - currentProg.startMs).coerceIn(0L, duration)
                pbEpgProgress.progress = ((elapsed * 100L) / duration).toInt()
                pbEpgProgress.visibility = View.VISIBLE
            } else {
                tvEpgNow.visibility = View.GONE
                pbEpgProgress.visibility = View.GONE
            }
            if (!ultraMinimal && nextProg != null) {
                val nextTime = formatClock(nextProg.startMs)
                tvEpgNext.text = getString(R.string.epg_next_prefix, "$nextTime ${nextProg.title}")
                tvEpgNext.visibility = View.VISIBLE
            } else {
                tvEpgNext.visibility = View.GONE
            }
        } else {
            epgContainer.visibility = View.GONE
        }
    }

    private fun formatClock(timeMs: Long): String {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timeMs))
    }

    private fun displayBanner(autoHideMs: Long?) {
        mainHandler.removeCallbacks(hideBannerRunnable)
        TvFocusAnimator.animateGlideUpIn(channelBanner, bottomScrim)
        if (autoHideMs != null) {
            mainHandler.postDelayed(hideBannerRunnable, autoHideMs)
        }
    }

    private fun hideBannerImmediate() {
        mainHandler.removeCallbacks(hideBannerRunnable)
        TvFocusAnimator.hideImmediate(
            view = channelBanner,
            scrim = bottomScrim,
            keepScrimVisible = isDvrVisible || isAvSyncVisible || isRecentStripVisible || isTimeshiftVisible
        )
    }

    private fun updateKeepScreenOn(keepOn: Boolean) {
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun hideSystemBars() {
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let { controller ->
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                }
            } else {
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_FULLSCREEN
                    )
            }
        } catch (_: Throwable) {
            // Safe no-op on stripped OEM window managers (Android 7-14)
        }
    }

    companion object {
        private const val PLAYLIST_URL =
            "https://raw.githubusercontent.com/gmepar/CurlyPlay/main/channels.json"
        private const val DEFAULT_USER_AGENT = PlayerConfigHelper.IPTV_USER_AGENT
        private val EPG_RETRY_DELAYS_MS = longArrayOf(20_000L, 60_000L, 180_000L)
        private const val REQ_WRITE_EXTERNAL_STORAGE = 2001

        private const val MAX_RETRIES = 2
        private const val RETRY_DELAY_MS = 2_000L
        private const val MAX_SILENT_RECONNECTS = 2
        private const val SILENT_RECONNECT_BACKOFF_MS = 600L
        private const val MID_PLAYBACK_STALL_MS = 6_000L
        private const val SUSTAINED_PLAYBACK_RESET_MS = 20_000L
        private const val AUTO_QUALITY_RECOVERY_POLL_MS = 15_000L
        private const val STALL_WATCHDOG_MS = FailoverManager.BUFFERING_STALL_THRESHOLD_MS
        private const val FAST_SPLASH_MAX_MS = 4_500L
        private const val SPLASH_CROSSFADE_MS = 280L
        private const val TOP_LOADER_DEBOUNCE_MS = 750L
        private const val STAGE3_POST_FRAME_DELAY_MS = 4_000L
        private const val STAGE3_FALLBACK_DELAY_MS = 7_500L
        private const val INTRO_HARD_CAP_MS = 3_800L
        private const val SWITCH_VEIL_ALPHA = 0.88f
        private const val SWITCH_VEIL_FADE_IN_MS = 120L
        private const val SWITCH_VEIL_FADE_OUT_MS = 180L
        private const val SWITCH_VEIL_FALLBACK_MS = 1_500L
        private const val ZAP_DEBOUNCE_MS = 350L
        private const val DVR_HIDE_DELAY_MS = 5_000L
        private const val RECENT_STRIP_HIDE_DELAY_MS = 5_000L
        private const val TIMESHIFT_HIDE_DELAY_MS = 3_500L
        private const val VOD_RESUME_PILL_MS = 4_500L
        private const val AMBIENT_SHIFT_INTERVAL_MS = 45_000L
    }
}
