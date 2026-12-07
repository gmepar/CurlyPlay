package com.mytv.hyundai

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytv.hyundai.data.CrashGuard
import com.mytv.hyundai.data.EpgManager
import com.mytv.hyundai.data.LogoLoader
import com.mytv.hyundai.data.PlaylistRepository
import com.mytv.hyundai.data.PreferencesManager
import com.mytv.hyundai.data.UpdateManager
import com.mytv.hyundai.model.CategoryItem
import com.mytv.hyundai.model.CategoryType
import com.mytv.hyundai.model.Channel
import com.mytv.hyundai.model.VodProgressItem
import com.mytv.hyundai.player.AvSyncAudioProcessor
import com.mytv.hyundai.player.FailoverManager
import com.mytv.hyundai.player.NetworkWatchdog
import com.mytv.hyundai.player.NightAudioController
import com.mytv.hyundai.player.RecallManager
import com.mytv.hyundai.player.VodResumeManager
import com.mytv.hyundai.remote.WebRemoteServer
import com.mytv.hyundai.ui.AccentTheme
import com.mytv.hyundai.ui.CategoryAdapter
import com.mytv.hyundai.ui.ChannelAdapter
import com.mytv.hyundai.ui.CurlyPlayIntroView
import com.mytv.hyundai.ui.EqualizerIndicatorView
import com.mytv.hyundai.ui.MenuDialogs
import com.mytv.hyundai.ui.SafeLinearLayoutManager
import com.mytv.hyundai.ui.TvFocusAnimator
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {

    private lateinit var playerView: PlayerView
    private lateinit var nightDimmerOverlay: View
    private lateinit var warmFilterOverlay: View
    private lateinit var drawerScrim: View
    private lateinit var bottomScrim: View
    private lateinit var bufferingProgress: ProgressBar
    private lateinit var ambientOverlay: FrameLayout
    private lateinit var ambientContent: LinearLayout
    private lateinit var tvAmbientClock: TextView
    private lateinit var tvAmbientChannel: TextView
    private lateinit var tvAmbientEpg: TextView
    private lateinit var eqAmbientWave: EqualizerIndicatorView
    private lateinit var tvStatsOverlay: TextView
    private lateinit var pillBackupSource: LinearLayout
    private lateinit var pillNetworkOffline: LinearLayout
    private lateinit var pillVodResume: LinearLayout
    private lateinit var tvVodResumePill: TextView

    private lateinit var drawerContainer: LinearLayout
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

    private lateinit var btnQuickRecall: LinearLayout
    private lateinit var btnQuickOnNow: LinearLayout
    private lateinit var btnQuickEpg: LinearLayout
    private lateinit var btnQuickAspect: LinearLayout
    private lateinit var tvQuickAspectValue: TextView
    private lateinit var btnQuickQuality: LinearLayout
    private lateinit var tvQuickQualityValue: TextView
    private lateinit var btnQuickLowInternet: LinearLayout
    private lateinit var tvQuickLowInternetValue: TextView
    private lateinit var btnQuickVolume: LinearLayout
    private lateinit var tvQuickVolumeValue: TextView
    private lateinit var btnQuickNightAudio: LinearLayout
    private lateinit var tvQuickNightAudioValue: TextView
    private lateinit var btnQuickAvSync: LinearLayout
    private lateinit var tvQuickAvSyncValue: TextView
    private lateinit var btnQuickNight: LinearLayout
    private lateinit var tvQuickNightValue: TextView
    private lateinit var btnQuickWarmFilter: LinearLayout
    private lateinit var tvQuickWarmFilterValue: TextView
    private lateinit var btnQuickAudioOnly: LinearLayout
    private lateinit var btnQuickTracks: LinearLayout
    private lateinit var btnQuickRemote: LinearLayout

    private lateinit var avSyncOverlay: LinearLayout
    private lateinit var tvAvSyncChannel: TextView
    private lateinit var btnAvSyncMinus: TextView
    private lateinit var tvAvSyncValue: TextView
    private lateinit var btnAvSyncPlus: TextView
    private lateinit var btnAvSyncReset: TextView

    private lateinit var tvNumberEntry: TextView
    private lateinit var introOverlay: CurlyPlayIntroView

    private lateinit var preferencesManager: PreferencesManager
    private lateinit var logoLoader: LogoLoader
    private lateinit var updateManager: UpdateManager
    private lateinit var audioManager: AudioManager
    private lateinit var failoverManager: FailoverManager
    private lateinit var networkWatchdog: NetworkWatchdog
    private lateinit var vodResumeManager: VodResumeManager
    private val recallManager = RecallManager()
    private val avSyncAudioProcessor = AvSyncAudioProcessor()
    private val nightAudioController = NightAudioController()
    private val playlistRepository = PlaylistRepository()
    private val epgManager = EpgManager()
    private var webRemoteServer: WebRemoteServer? = null
    private var introMediaPlayer: MediaPlayer? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val backgroundExecutor: ExecutorService = Executors.newFixedThreadPool(2)

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var exoPlayer: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    @Volatile
    private var rawAllChannels: List<Channel> = emptyList()
    @Volatile
    private var visibleChannels: List<Channel> = emptyList()
    private var categories: List<CategoryItem> = emptyList()
    private var activeCategoryKey: String = KEY_ALL
    private var browsingCategoryKey: String = KEY_ALL
    private var pendingCategoryFocusKey: String? = null
    private var currentPlaybackList: List<Channel> = emptyList()
    private var browsingChannels: List<Channel> = emptyList()

    @Volatile
    private var currentChannel: Channel? = null
    private var pendingZapChannel: Channel? = null
    private var reorderingChannelUrl: String? = null
    private var currentAccentColor: Int = 0xFFFFFFFF.toInt()
    private var activeStreamUrl: String = ""
    private var isArchiveMode: Boolean = false
    @Volatile
    private var isCastMode: Boolean = false
    @Volatile
    private var isPlayerPlayingSnapshot: Boolean = false
    private var isCurrentPlaybackVod: Boolean = false
    private var pendingVodResumeUrl: String? = null
    private var pendingVodResumePositionMs: Long = 0L
    private var vodResumeAppliedForUrl: String? = null
    private var archiveTitle: String? = null

    private var currentResolutionBadge: String? = null
    private var currentAudioBadge: String? = null
    private var lastNaturalAspectRatio: Float = 16f / 9f

    private var retryCount: Int = 0
    private var isRetryPending: Boolean = false
    private var stallReconnectAttempted: Boolean = false
    private var hasTerminalPlaybackError: Boolean = false
    private var isUserSeeking: Boolean = false
    private var isIntroVisible: Boolean = false
    private var isIntroDismissing: Boolean = false
    private var introCoreFinished: Boolean = false
    private var introContentReady: Boolean = false
    private var isDrawerOpen: Boolean = false
    private var isDvrVisible: Boolean = false
    private var isAvSyncVisible: Boolean = false
    @Volatile
    private var isAmbientMode: Boolean = false
    private var ambientShiftStep: Int = 0
    private var isLoadingPlaylist: Boolean = false
    private var wasPausedByLifecycle: Boolean = false
    private var lastBackPressTime: Long = 0L
    private var suppressNextKeyUpCode: Int = KeyEvent.KEYCODE_UNKNOWN
    private var pendingStoragePermissionAction: (() -> Unit)? = null

    private val numberBuffer = StringBuilder()

    private val hideBannerRunnable = Runnable {
        TvFocusAnimator.animateGlideDownOut(
            view = channelBanner,
            scrim = bottomScrim,
            keepScrimVisible = isDvrVisible || isAvSyncVisible
        )
    }

    private val hideDvrRunnable = Runnable {
        if (exoPlayer?.isPlaying == true) {
            hideDvrOverlay()
        }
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

    private val categoryFocusSwitchRunnable = Runnable {
        val targetKey = pendingCategoryFocusKey ?: return@Runnable
        pendingCategoryFocusKey = null
        if (isDrawerOpen && !isFinishing && !isDestroyed && browsingCategoryKey != targetKey) {
            selectBrowsingCategory(targetKey)
        }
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

    private val commitNumberRunnable = Runnable {
        commitNumberEntry()
    }

    private val retryPlaybackRunnable = Runnable {
        isRetryPending = false
        val channel = currentChannel ?: return@Runnable
        if (!isFinishing && !isDestroyed && !wasPausedByLifecycle && !networkWatchdog.isOffline()) {
            prepareAndPlay(channel, failoverManager.streamUrlIndex)
        }
    }

    private val stallWatchdogRunnable = Runnable {
        if (isFinishing || isDestroyed || wasPausedByLifecycle || networkWatchdog.isOffline()) return@Runnable
        val player = exoPlayer ?: return@Runnable
        val channel = currentChannel ?: return@Runnable
        if (player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady) return@Runnable

        if (isArchiveMode) {
            isArchiveMode = false
            archiveTitle = null
            prepareAndPlay(channel, 0)
            return@Runnable
        }

        if (!isCastMode && failoverManager.tryImmediateFailover()) {
            return@Runnable
        }

        if (!stallReconnectAttempted) {
            stallReconnectAttempted = true
            prepareAndPlay(channel, failoverManager.streamUrlIndex)
        } else {
            stallReconnectAttempted = false
            handlePlaybackFailure()
        }
    }

    private val introHardCapRunnable = Runnable {
        dismissIntroOverlay(force = true)
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (!isIntroVisible) {
                        bufferingProgress.visibility = View.VISIBLE
                    }
                    updateKeepScreenOn(true)
                    failoverManager.onBufferingStarted(
                        isPlayWhenReady = exoPlayer?.playWhenReady == true && !wasPausedByLifecycle && !networkWatchdog.isOffline(),
                        isArchiveOrCast = isArchiveMode || isCastMode,
                        isUserSeeking = isUserSeeking
                    )
                    scheduleStallWatchdog()
                }
                Player.STATE_READY -> {
                    failoverManager.cancelBufferingMonitor()
                    cancelStallWatchdog()
                    bufferingProgress.visibility = View.GONE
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
                        if (isCurrentPlaybackVod &&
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
                    }
                    isPlayerPlayingSnapshot = exoPlayer?.isPlaying == true
                    updateKeepScreenOn(exoPlayer?.playWhenReady == true)
                    updateBackupSourcePill()
                    markIntroContentReady()
                    if (isDvrVisible) updateDvrUi()
                }
                Player.STATE_ENDED -> {
                    isPlayerPlayingSnapshot = false
                    failoverManager.cancelBufferingMonitor()
                    cancelStallWatchdog()
                    saveActiveVodProgressIfNeeded(forceCompletedCheck = true)
                    bufferingProgress.visibility = View.GONE
                    updateKeepScreenOn(false)
                    if (isArchiveMode) {
                        returnToLive()
                    }
                }
                Player.STATE_IDLE -> {
                    isPlayerPlayingSnapshot = false
                    failoverManager.cancelBufferingMonitor()
                    cancelStallWatchdog()
                    if (!isRetryPending) {
                        bufferingProgress.visibility = View.GONE
                    }
                    updateKeepScreenOn(false)
                }
            }
        }

        override fun onRenderedFirstFrame() {
            markIntroContentReady()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            isPlayerPlayingSnapshot = isPlaying
            val buffering = exoPlayer?.playbackState == Player.STATE_BUFFERING
            updateKeepScreenOn(isPlaying || buffering)
            if (isDvrVisible) {
                updateDvrUi()
                if (isPlaying) {
                    scheduleDvrAutoHide()
                } else {
                    mainHandler.removeCallbacks(hideDvrRunnable)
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
                applyAspectRatioMode(preferencesManager.getAspectRatioMode())

                currentResolutionBadge = when {
                    videoSize.height >= 2160 -> "4K UHD"
                    videoSize.height >= 1080 -> "1080p HD"
                    videoSize.height >= 720 -> "720p HD"
                    videoSize.height >= 480 -> "480p SD"
                    else -> "SD"
                }
                refreshLiveBannerMetadata()
                if (isDvrVisible) updateDvrUi()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            var audioLabel: String? = null
            for (group in tracks.groups) {
                if (group.type == C.TRACK_TYPE_AUDIO) {
                    for (i in 0 until group.length) {
                        if (group.isTrackSelected(i)) {
                            val chCount = group.getTrackFormat(i).channelCount
                            audioLabel = when {
                                chCount >= 6 -> "5.1"
                                chCount == 2 -> "Stereo"
                                chCount == 1 -> "Mono"
                                chCount > 2 -> "${chCount}ch"
                                else -> null
                            }
                            break
                        }
                    }
                }
                if (audioLabel != null) break
            }
            currentAudioBadge = audioLabel
            refreshLiveBannerMetadata()
            if (isDvrVisible) updateDvrUi()
        }

        override fun onPlayerError(error: PlaybackException) {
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
                )
            }
            root.put("categories", catArray)
            root.put("channels", chArray)

            val allCatArray = JSONArray()
            val seenAllCats = LinkedHashSet<String>()
            val allChArray = JSONArray()
            val orderedAll = preferencesManager.applyChannelOrdering(rawAllChannels)
            for (ch in orderedAll) {
                if (ch.category.isNotBlank() && seenAllCats.add(ch.category)) {
                    allCatArray.put(ch.category)
                }
                allChArray.put(
                    JSONObject()
                        .put("name", ch.name)
                        .put("category", ch.category)
                        .put("url", ch.url)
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
                }
            }
        }

        override fun onPlayChannelByUrl(url: String): Boolean {
            val target = visibleChannels.firstOrNull { it.url == url }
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

        override fun onCastStreamUrl(url: String, title: String?): Boolean {
            if (!WebRemoteServer.isSafeExternalStreamUrl(url)) return false
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                exitAmbientModeIfActive()
                closeDrawer()
                hideDvrOverlay()
                cancelPendingZap()
                playCastStream(url, title)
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
                        autoHideMs = BANNER_HIDE_DELAY_MS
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
                applyTextSizeScale(preferencesManager.isLargeTextEnabled())
                applyNightDimmer(preferencesManager.getNightDimmerPercent())
                applyWarmFilter(preferencesManager.getWarmFilterMode())
                applySubtitleStyle()
                applyStatsVisibility(preferencesManager.isStatsEnabled())
                applyAspectRatioMode(preferencesManager.getAspectRatioMode())
                applyVideoQualityConstraint(preferencesManager.getMaxVideoHeight())
                applyChannelAudioSettings(currentChannel?.url)
                if (preferencesManager.getBufferMode() != prevBufferMode) {
                    initializePlayer()
                    currentChannel?.let { prepareAndPlay(it, failoverManager.streamUrlIndex) }
                }
                loadPlaylist(isManualRefresh = true)
                showBannerMessage(
                    message = getString(R.string.msg_backup_restored),
                    isError = false,
                    autoHideMs = BANNER_HIDE_DELAY_MS
                )
            }
            return true
        }

        override fun onVoiceQuery(query: String, lang: String): JSONObject {
            return handleVoiceQuery(query, lang)
        }

        override fun getLastCrashReport(): String? {
            return CrashGuard.getLastCrash(this@MainActivity)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.install(this)
        setContentView(R.layout.activity_main)

        preferencesManager = PreferencesManager(this)
        vodResumeManager = VodResumeManager(preferencesManager)
        logoLoader = LogoLoader(this)
        updateManager = UpdateManager(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        failoverManager = FailoverManager(
            mainHandler = mainHandler,
            onSwitchToBackupUrl = { channel, _, url ->
                if (!isFinishing && !isDestroyed && !wasPausedByLifecycle && currentChannel?.url == channel.url) {
                    retryCount = 0
                    isRetryPending = false
                    stallReconnectAttempted = false
                    updateBackupSourcePill()
                    prepareUrl(channel, url)
                }
            },
            onNoBackupAvailable = {}
        )

        networkWatchdog = NetworkWatchdog(
            context = this,
            mainHandler = mainHandler,
            onNetworkLost = {
                if (!isFinishing && !isDestroyed) {
                    failoverManager.cancelBufferingMonitor()
                    cancelStallWatchdog()
                    mainHandler.removeCallbacks(retryPlaybackRunnable)
                    isRetryPending = false
                    if (!isIntroVisible) {
                        pillNetworkOffline.visibility = View.VISIBLE
                    }
                }
            },
            onNetworkRecovered = {
                if (isFinishing || isDestroyed) return@NetworkWatchdog
                pillNetworkOffline.visibility = View.GONE
                if (wasPausedByLifecycle) return@NetworkWatchdog
                if (!isIntroVisible && !isAmbientMode) {
                    showBannerMessage(
                        message = getString(R.string.msg_network_restored),
                        isError = false,
                        autoHideMs = 3_000L
                    )
                }
                if (rawAllChannels.size <= 1) {
                    loadPlaylist(isManualRefresh = false)
                } else {
                    currentChannel?.let { ch ->
                        retryCount = 0
                        stallReconnectAttempted = false
                        hasTerminalPlaybackError = false
                        prepareAndPlay(ch, failoverManager.streamUrlIndex)
                    }
                }
            }
        )

        bindViews()
        setupDrawerLists()
        setupDvrControls()
        setupBackHandling()
        hideSystemBars()
        applyAccentTheme()
        applyTextSizeScale(preferencesManager.isLargeTextEnabled())
        applyNightDimmer(preferencesManager.getNightDimmerPercent())
        applyWarmFilter(preferencesManager.getWarmFilterMode())
        applyStatsVisibility(preferencesManager.isStatsEnabled())
        initializePlayer()
        networkWatchdog.start()
        syncWebRemoteServer()
        startIntroIfEnabled()

        loadPlaylist(isManualRefresh = false)
        checkAppUpdate(manual = false)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        if (wasPausedByLifecycle) {
            wasPausedByLifecycle = false
            val channel = currentChannel
            val player = exoPlayer
            if (channel != null && player != null && !hasTerminalPlaybackError && !networkWatchdog.isOffline()) {
                if (player.playbackState == Player.STATE_IDLE) {
                    prepareAndPlay(channel, failoverManager.streamUrlIndex)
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
        if (preferencesManager.isStatsEnabled()) {
            mainHandler.removeCallbacks(statsTickRunnable)
            mainHandler.post(statsTickRunnable)
        }
    }

    override fun onPause() {
        super.onPause()
        wasPausedByLifecycle = true
        saveActiveVodProgressIfNeeded()
        cancelPendingZap()
        cancelPendingCategoryFocusSwitch()
        failoverManager.cancelBufferingMonitor()
        mainHandler.removeCallbacks(clearUserSeekingRunnable)
        isUserSeeking = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        mainHandler.removeCallbacks(stallWatchdogRunnable)
        mainHandler.removeCallbacks(statsTickRunnable)
        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        mainHandler.removeCallbacks(ambientShiftRunnable)
        ambientContent.animate().cancel()
        eqAmbientWave.stop()
        releaseIntroSound()
        isRetryPending = false
        isPlayerPlayingSnapshot = false
        exoPlayer?.let { player ->
            player.playWhenReady = false
            player.pause()
        }
        updateKeepScreenOn(false)
    }

    override fun onDestroy() {
        saveActiveVodProgressIfNeeded()
        mainHandler.removeCallbacksAndMessages(null)
        networkWatchdog.stop()
        failoverManager.clear()
        releaseIntroSound()
        introOverlay.stopAnimations()
        eqAmbientWave.stop()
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        nightDimmerOverlay = findViewById(R.id.nightDimmerOverlay)
        warmFilterOverlay = findViewById(R.id.warmFilterOverlay)
        drawerScrim = findViewById(R.id.drawerScrim)
        bottomScrim = findViewById(R.id.bottomScrim)
        bufferingProgress = findViewById(R.id.bufferingProgress)
        ambientOverlay = findViewById(R.id.ambientOverlay)
        ambientContent = findViewById(R.id.ambientContent)
        tvAmbientClock = findViewById(R.id.tvAmbientClock)
        tvAmbientChannel = findViewById(R.id.tvAmbientChannel)
        tvAmbientEpg = findViewById(R.id.tvAmbientEpg)
        eqAmbientWave = findViewById(R.id.eqAmbientWave)
        tvStatsOverlay = findViewById(R.id.tvStatsOverlay)
        pillBackupSource = findViewById(R.id.pillBackupSource)
        pillNetworkOffline = findViewById(R.id.pillNetworkOffline)
        pillVodResume = findViewById(R.id.pillVodResume)
        tvVodResumePill = findViewById(R.id.tvVodResumePill)

        drawerContainer = findViewById(R.id.drawerContainer)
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

        btnQuickRecall = findViewById(R.id.btnQuickRecall)
        btnQuickOnNow = findViewById(R.id.btnQuickOnNow)
        btnQuickEpg = findViewById(R.id.btnQuickEpg)
        btnQuickAspect = findViewById(R.id.btnQuickAspect)
        tvQuickAspectValue = findViewById(R.id.tvQuickAspectValue)
        btnQuickQuality = findViewById(R.id.btnQuickQuality)
        tvQuickQualityValue = findViewById(R.id.tvQuickQualityValue)
        btnQuickLowInternet = findViewById(R.id.btnQuickLowInternet)
        tvQuickLowInternetValue = findViewById(R.id.tvQuickLowInternetValue)
        btnQuickVolume = findViewById(R.id.btnQuickVolume)
        tvQuickVolumeValue = findViewById(R.id.tvQuickVolumeValue)
        btnQuickNightAudio = findViewById(R.id.btnQuickNightAudio)
        tvQuickNightAudioValue = findViewById(R.id.tvQuickNightAudioValue)
        btnQuickAvSync = findViewById(R.id.btnQuickAvSync)
        tvQuickAvSyncValue = findViewById(R.id.tvQuickAvSyncValue)
        btnQuickNight = findViewById(R.id.btnQuickNight)
        tvQuickNightValue = findViewById(R.id.tvQuickNightValue)
        btnQuickWarmFilter = findViewById(R.id.btnQuickWarmFilter)
        tvQuickWarmFilterValue = findViewById(R.id.tvQuickWarmFilterValue)
        btnQuickAudioOnly = findViewById(R.id.btnQuickAudioOnly)
        btnQuickTracks = findViewById(R.id.btnQuickTracks)
        btnQuickRemote = findViewById(R.id.btnQuickRemote)

        avSyncOverlay = findViewById(R.id.avSyncOverlay)
        tvAvSyncChannel = findViewById(R.id.tvAvSyncChannel)
        btnAvSyncMinus = findViewById(R.id.btnAvSyncMinus)
        tvAvSyncValue = findViewById(R.id.tvAvSyncValue)
        btnAvSyncPlus = findViewById(R.id.btnAvSyncPlus)
        btnAvSyncReset = findViewById(R.id.btnAvSyncReset)

        tvNumberEntry = findViewById(R.id.tvNumberEntry)
        introOverlay = findViewById(R.id.introOverlay)
    }

    private fun setupDrawerLists() {
        categoryAdapter = CategoryAdapter(
            onCategoryFocused = { item, pos ->
                smoothCenterRecyclerViewChild(rvCategories, pos)
                if (!isActionCategory(item.type) && browsingCategoryKey != item.key) {
                    scheduleDebouncedCategoryFocus(item.key)
                }
            },
            onCategoryClicked = { item ->
                cancelPendingCategoryFocusSwitch()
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
                        if (browsingCategoryKey != item.key) {
                            selectBrowsingCategory(item.key)
                        }
                        moveFocusToChannelsColumn()
                    }
                }
            }
        )

        channelAdapter = ChannelAdapter(
            logoLoader = logoLoader,
            epgManager = epgManager,
            onChannelClick = { channel, _ ->
                if (reorderingChannelUrl != null) {
                    exitReorderMode(showSavedMsg = true)
                } else if (browsingCategoryKey == KEY_CONTINUE_WATCHING) {
                    closeDrawer()
                    val matched = visibleChannels.firstOrNull { it.url == channel.url }
                        ?: rawAllChannels.firstOrNull { it.url == channel.url }
                    if (matched != null) {
                        playChannel(matched, recordPrevious = true, showBanner = true)
                    } else {
                        playCastStream(channel.url, channel.name)
                    }
                } else {
                    activeCategoryKey = browsingCategoryKey
                    currentPlaybackList = getChannelsForCategory(activeCategoryKey)
                        .ifEmpty { visibleChannels }
                    closeDrawer()
                    playChannel(channel, recordPrevious = true, showBanner = true)
                }
            },
            onChannelLongClick = { channel, position ->
                if (reorderingChannelUrl != null) {
                    exitReorderMode(showSavedMsg = true)
                } else if (browsingCategoryKey == KEY_CONTINUE_WATCHING) {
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
            onChannelFocused = { _, pos ->
                smoothCenterRecyclerViewChild(rvChannels, pos)
            }
        )

        rvCategories.apply {
            layoutManager = SafeLinearLayoutManager(this@MainActivity)
            adapter = categoryAdapter
            itemAnimator = null
            setHasFixedSize(false)
        }

        rvChannels.apply {
            layoutManager = SafeLinearLayoutManager(this@MainActivity)
            adapter = channelAdapter
            itemAnimator = null
            setHasFixedSize(false)
        }

        TvFocusAnimator.attach(btnDrawerRefresh)
        TvFocusAnimator.attach(btnDrawerSettings)
        btnDrawerRefresh.setOnClickListener { loadPlaylist(isManualRefresh = true) }
        btnDrawerSettings.setOnClickListener { openSettingsDialog() }
    }

    private fun setupDvrControls() {
        val dvrControls = listOf(
            btnQuickRestartVod, btnDvrRew60, btnDvrRew10, btnDvrPlayPause, btnDvrFwd10, btnDvrLive,
            btnQuickRecall, btnQuickOnNow, btnQuickEpg, btnQuickAspect, btnQuickQuality, btnQuickLowInternet,
            btnQuickTracks, btnQuickVolume, btnQuickNightAudio, btnQuickAvSync,
            btnQuickNight, btnQuickWarmFilter, btnQuickAudioOnly, btnQuickRemote
        )
        for (btn in dvrControls) {
            TvFocusAnimator.attach(btn) { hasFocus ->
                if (hasFocus && isDvrVisible) {
                    scheduleDvrAutoHide()
                }
            }
        }

        TvFocusAnimator.attach(btnAvSyncMinus)
        TvFocusAnimator.attach(btnAvSyncPlus)
        TvFocusAnimator.attach(btnAvSyncReset)

        btnAvSyncMinus.setOnClickListener {
            TvFocusAnimator.pulse(btnAvSyncMinus)
            adjustCurrentChannelAvSync(-AvSyncAudioProcessor.STEP_MS)
        }
        btnAvSyncPlus.setOnClickListener {
            TvFocusAnimator.pulse(btnAvSyncPlus)
            adjustCurrentChannelAvSync(AvSyncAudioProcessor.STEP_MS)
        }
        btnAvSyncReset.setOnClickListener {
            TvFocusAnimator.pulse(btnAvSyncReset)
            adjustCurrentChannelAvSync(0, reset = true)
        }

        btnQuickRecall.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickRecall)
            hideDvrOverlay()
            recallPreviousChannel()
        }

        btnQuickOnNow.setOnClickListener {
            hideDvrOverlay()
            openOnNowDialog()
        }

        btnQuickRestartVod.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickRestartVod)
            restartCurrentVodFromBeginning()
            scheduleDvrAutoHide()
        }

        btnQuickEpg.setOnClickListener {
            hideDvrOverlay()
            openEpgGridDialog()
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

        btnQuickAspect.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickAspect)
            cycleAspectRatioQuick(showToastBanner = false)
            updateQuickChipsUi()
            scheduleDvrAutoHide()
        }
        btnQuickQuality.setOnClickListener {
            hideDvrOverlay()
            openVideoQualityDialog()
        }
        btnQuickLowInternet.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickLowInternet)
            toggleLowInternetModeQuick(showToastBanner = false)
            updateQuickChipsUi()
            scheduleDvrAutoHide()
        }
        btnQuickVolume.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickVolume)
            cycleChannelVolumeBoostQuick()
            updateQuickChipsUi()
            scheduleDvrAutoHide()
        }
        btnQuickNightAudio.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickNightAudio)
            toggleNightAudioQuick(showToastBanner = false)
            updateQuickChipsUi()
            scheduleDvrAutoHide()
        }
        btnQuickAvSync.setOnClickListener {
            hideDvrOverlay()
            showAvSyncOverlay()
        }
        btnQuickNight.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickNight)
            cycleNightDimmerQuick(showToastBanner = false)
            updateQuickChipsUi()
            scheduleDvrAutoHide()
        }
        btnQuickWarmFilter.setOnClickListener {
            TvFocusAnimator.pulse(btnQuickWarmFilter)
            cycleWarmFilterQuick(showToastBanner = false)
            updateQuickChipsUi()
            scheduleDvrAutoHide()
        }
        btnQuickAudioOnly.setOnClickListener {
            enterAmbientMode()
        }
        btnQuickTracks.setOnClickListener {
            hideDvrOverlay()
            openTracksDialog()
        }
        btnQuickRemote.setOnClickListener {
            hideDvrOverlay()
            openQrRemoteDialog()
        }
    }

    private fun cycleAspectRatioQuick(showToastBanner: Boolean) {
        val current = preferencesManager.getAspectRatioMode()
        val next = when (current) {
            PreferencesManager.ASPECT_FIT -> PreferencesManager.ASPECT_FILL
            PreferencesManager.ASPECT_FILL -> PreferencesManager.ASPECT_ZOOM
            PreferencesManager.ASPECT_ZOOM -> PreferencesManager.ASPECT_16_9
            else -> PreferencesManager.ASPECT_FIT
        }
        preferencesManager.setAspectRatioMode(next)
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
        applyVideoQualityConstraint(preferencesManager.getMaxVideoHeight())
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

        val aspectMode = preferencesManager.getAspectRatioMode()
        tvQuickAspectValue.text = aspectRatioLabel(aspectMode)
        btnQuickAspect.isSelected = aspectMode != PreferencesManager.ASPECT_FIT

        val maxH = preferencesManager.getMaxVideoHeight()
        tvQuickQualityValue.text = videoQualityLabel(maxH)
        btnQuickQuality.isSelected = maxH > 0

        val lowNet = preferencesManager.isLowInternetModeEnabled()
        tvQuickLowInternetValue.text = getString(if (lowNet) R.string.state_on else R.string.state_off)
        btnQuickLowInternet.isSelected = lowNet

        val url = currentChannel?.url
        val boostDb = preferencesManager.getEffectiveAudioBoostDb(url)
        val trimPct = preferencesManager.getChannelVolumeTrimPercent(url)
        tvQuickVolumeValue.text = when {
            boostDb > 0 && trimPct < 100 -> "+$boostDb dB · $trimPct%"
            boostDb > 0 -> "+$boostDb dB"
            trimPct < 100 -> "$trimPct%"
            else -> getString(R.string.boost_off)
        }
        btnQuickVolume.isSelected = boostDb > 0 || trimPct < 100

        val nightAudio = preferencesManager.isNightAudioEnabled()
        tvQuickNightAudioValue.text = getString(if (nightAudio) R.string.state_on else R.string.state_off)
        btnQuickNightAudio.isSelected = nightAudio

        val avSyncMs = preferencesManager.getChannelAvSyncOffsetMs(url)
        tvQuickAvSyncValue.text = formatAvSyncMs(avSyncMs)
        btnQuickAvSync.isSelected = avSyncMs != 0

        val dimmer = preferencesManager.getNightDimmerPercent()
        tvQuickNightValue.text = if (dimmer > 0) "$dimmer%" else getString(R.string.dimmer_off)
        btnQuickNight.isSelected = dimmer > 0

        val warmMode = preferencesManager.getWarmFilterMode()
        tvQuickWarmFilterValue.text = warmFilterLabel(warmMode)
        btnQuickWarmFilter.isSelected = warmMode != PreferencesManager.WARM_FILTER_OFF
    }

    private fun applyAccentTheme() {
        val accent = AccentTheme.colorFor(preferencesManager.getAccentColorId())
        currentAccentColor = accent

        categoryAdapter.setAccentColor(accent)
        channelAdapter.setAccentColor(accent)
        eqAmbientWave.setBarColor(accent)

        btnDrawerRefresh.background = AccentTheme.createFocusItemDrawable(this, accent, 14f, isChip = false)
        btnDrawerSettings.background = AccentTheme.createFocusItemDrawable(this, accent, 14f, isChip = false)

        pbEpgProgress.progressDrawable = AccentTheme.createProgressDrawable(this, accent)
        pbDvrSeek.progressDrawable = AccentTheme.createProgressDrawable(this, accent)

        tvReorderBanner.background = AccentTheme.createReorderBannerDrawable(this, accent)
        tvReorderBanner.setTextColor(accent)

        val chipButtons = listOf(
            btnQuickRestartVod, btnDvrRew60, btnDvrRew10, btnDvrPlayPause, btnDvrFwd10, btnDvrLive,
            btnQuickRecall, btnQuickOnNow, btnQuickEpg, btnQuickAspect, btnQuickQuality, btnQuickLowInternet,
            btnQuickTracks, btnQuickVolume, btnQuickNightAudio, btnQuickAvSync,
            btnQuickNight, btnQuickWarmFilter, btnQuickAudioOnly, btnQuickRemote,
            btnAvSyncMinus, btnAvSyncPlus, btnAvSyncReset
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
        } else {
            webRemoteServer?.stop()
        }
    }

    private fun initializePlayer() {
        releasePlayer()

        val adaptiveFactory = AdaptiveTrackSelection.Factory(15_000, 5_000, 15_000, 0.70f)
        val selector = DefaultTrackSelector(this, adaptiveFactory)
        trackSelector = selector
        applyVideoQualityConstraint(preferencesManager.getMaxVideoHeight())

        val loadControl = buildLoadControl(preferencesManager.getBufferMode())
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setAudioProcessors(arrayOf(avSyncAudioProcessor))
                    .build()
            }
        }.setEnableDecoderFallback(true)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .build()

        player.addListener(playerListener)
        playerView.player = player
        exoPlayer = player

        val sessionId = player.audioSessionId
        if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId != 0) {
            currentAudioSessionId = sessionId
        }
        applyChannelAudioSettings(currentChannel?.url)
        applyAspectRatioMode(preferencesManager.getAspectRatioMode())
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
        bufferingProgress.visibility = View.GONE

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
                    pillNetworkOffline.visibility = if (networkWatchdog.isOffline()) View.VISIBLE else View.GONE
                    updateBackupSourcePill()
                    if (currentChannel != null && !isDrawerOpen && !isAmbientMode) {
                        showChannelInfoBanner(errorMessage = null, autoHideMs = BANNER_HIDE_DELAY_MS)
                    }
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

    private fun releasePlayer() {
        isPlayerPlayingSnapshot = false
        releaseAudioBoost()
        nightAudioController.release()
        exoPlayer?.removeListener(playerListener)
        playerView.player = null
        exoPlayer?.release()
        exoPlayer = null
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
        val subView = playerView.subtitleView ?: return
        val sizeScale = when (preferencesManager.getSubtitleSizeMode()) {
            PreferencesManager.SUB_SIZE_SMALL -> 0.85f
            PreferencesManager.SUB_SIZE_LARGE -> 1.25f
            else -> 1.0f
        }
        val fgColor = when (preferencesManager.getSubtitleColorMode()) {
            PreferencesManager.SUB_COLOR_YELLOW -> 0xFFFFD54F.toInt()
            else -> Color.WHITE
        }
        val bgMode = preferencesManager.getSubtitleBgMode()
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

    private fun updateBackupSourcePill() {
        val show = failoverManager.isUsingBackup &&
            !isIntroVisible &&
            !isAmbientMode &&
            !isCastMode &&
            !isArchiveMode
        pillBackupSource.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun showAvSyncOverlay() {
        val ch = currentChannel ?: return
        closeDrawer()
        hideDvrOverlay()
        hideBannerImmediate()
        isAvSyncVisible = true
        tvAvSyncChannel.text = ch.name
        updateAvSyncOverlayUi()
        TvFocusAnimator.animateGlideUpIn(avSyncOverlay, bottomScrim)
        btnAvSyncPlus.post { btnAvSyncPlus.requestFocus() }
    }

    private fun hideAvSyncOverlay() {
        if (!isAvSyncVisible) return
        isAvSyncVisible = false
        currentFocus?.clearFocus()
        TvFocusAnimator.animateGlideDownOut(
            view = avSyncOverlay,
            scrim = bottomScrim,
            keepScrimVisible = isDvrVisible || channelBanner.visibility == View.VISIBLE
        )
    }

    private fun adjustCurrentChannelAvSync(deltaMs: Int, reset: Boolean = false) {
        val chUrl = currentChannel?.url ?: return
        val next = if (reset) {
            0
        } else {
            (preferencesManager.getChannelAvSyncOffsetMs(chUrl) + deltaMs)
                .coerceIn(AvSyncAudioProcessor.MIN_OFFSET_MS, AvSyncAudioProcessor.MAX_OFFSET_MS)
        }
        preferencesManager.setChannelAvSyncOffsetMs(chUrl, next)
        avSyncAudioProcessor.setOffsetMs(next)
        updateAvSyncOverlayUi()
        if (isDvrVisible) {
            updateQuickChipsUi()
        }
    }

    private fun updateAvSyncOverlayUi() {
        val ch = currentChannel
        tvAvSyncChannel.text = ch?.name.orEmpty()
        val ms = preferencesManager.getChannelAvSyncOffsetMs(ch?.url)
        tvAvSyncValue.text = formatAvSyncMs(ms)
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
        cancelPendingZap()
        closeDrawer()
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
        showChannelInfoBanner(errorMessage = null, autoHideMs = BANNER_HIDE_DELAY_MS)
        return true
    }

    private fun updateAmbientMetadata() {
        tvAmbientClock.text = formatClock(System.currentTimeMillis())
        val ch = currentChannel
        tvAmbientChannel.text = ch?.name ?: getString(R.string.app_name)
        val currentProg = if (ch != null) {
            epgManager.getCurrentAndNext(ch.epgId, System.currentTimeMillis()).first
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

    private fun showDvrOverlay(focusPlayPause: Boolean = true, focusQuickChips: Boolean = false) {
        if (currentChannel == null) return
        closeDrawer()
        hideAvSyncOverlay()
        hideBannerImmediate()
        isDvrVisible = true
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
        mainHandler.removeCallbacks(hideDvrRunnable)
        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        currentFocus?.clearFocus()
        TvFocusAnimator.animateGlideDownOut(
            view = dvrOverlay,
            scrim = bottomScrim,
            keepScrimVisible = isAvSyncVisible || channelBanner.visibility == View.VISIBLE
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
                currentChannel?.let { prepareAndPlay(it, failoverManager.streamUrlIndex) }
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
                if (isDrawerOpen && browsingCategoryKey == KEY_CONTINUE_WATCHING) {
                    updateBrowsingChannels(KEY_CONTINUE_WATCHING)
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

    private fun buildLoadControl(bufferMode: Int): DefaultLoadControl {
        return if (bufferMode == PreferencesManager.BUFFER_STABLE) {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 30_000, 2_500, 4_500)
                .setTargetBufferBytes(28 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(8_000, 16_000, 1_200, 2_500)
                .setTargetBufferBytes(16 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        }
    }

    private fun applyAspectRatioMode(mode: Int) {
        val contentFrame = playerView.findViewById<AspectRatioFrameLayout>(
            androidx.media3.ui.R.id.exo_content_frame
        )
        when (mode) {
            PreferencesManager.ASPECT_FILL -> {
                contentFrame?.setAspectRatio(lastNaturalAspectRatio)
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
            }
            PreferencesManager.ASPECT_ZOOM -> {
                contentFrame?.setAspectRatio(lastNaturalAspectRatio)
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
            PreferencesManager.ASPECT_16_9 -> {
                contentFrame?.setAspectRatio(16f / 9f)
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            else -> {
                contentFrame?.setAspectRatio(lastNaturalAspectRatio)
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        }
    }

    private fun applyVideoQualityConstraint(maxHeight: Int) {
        val selector = trackSelector ?: return
        val lowInternet = preferencesManager.isLowInternetModeEnabled()
        val builder = selector.buildUponParameters()
        if (lowInternet) {
            val effectiveHeight = if (maxHeight in 1..720) maxHeight else 720
            val effectiveWidth = if (effectiveHeight == 720) 1280 else Int.MAX_VALUE
            builder.setMaxVideoSize(effectiveWidth, effectiveHeight)
            builder.setMaxVideoBitrate(LOW_INTERNET_MAX_BITRATE_BPS)
        } else {
            builder.setMaxVideoBitrate(Int.MAX_VALUE)
            if (maxHeight > 0) {
                builder.setMaxVideoSize(Int.MAX_VALUE, maxHeight)
            } else {
                builder.clearVideoSizeConstraints()
            }
        }
        selector.setParameters(builder.build())
    }

    private fun loadPlaylist(isManualRefresh: Boolean) {
        if (isLoadingPlaylist) return
        isLoadingPlaylist = true

        if (isManualRefresh) {
            showBannerMessage(
                message = getString(R.string.msg_refreshing),
                isError = false,
                autoHideMs = BANNER_HIDE_DELAY_MS
            )
        } else if (!isIntroVisible) {
            bufferingProgress.visibility = View.VISIBLE
        }

        val requestUrl = "$PLAYLIST_URL?t=${System.currentTimeMillis()}"
        val customM3uUrls = preferencesManager.getCustomM3uUrls()
        val customChannels = preferencesManager.getCustomChannels()

        networkExecutor.execute {
            val result = playlistRepository.fetchPlaylistBundle(
                primaryJsonUrl = requestUrl,
                userM3uUrls = customM3uUrls,
                customChannels = customChannels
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
        val wasFocusInCategories = isDrawerOpen && isFocusInside(rvCategories)
        val wasFocusOnRefresh = isDrawerOpen && currentFocus === btnDrawerRefresh

        if (result.fromNetwork && result.channels.isNotEmpty()) {
            rawAllChannels = result.channels
            rebuildVisibleChannelsAndCategories()
            refreshActiveAndBrowsingLists(wasFocusInCategories, wasFocusOnRefresh)
            loadEpgInBackground(result.epgUrls)

            if (isManualRefresh) {
                currentChannel?.let { playing ->
                    val updated = visibleChannels.firstOrNull { it.url == playing.url }
                    if (updated != null) {
                        currentChannel = updated
                    }
                }
                showBannerMessage(
                    message = getString(R.string.msg_refresh_success, visibleChannels.size),
                    isError = false,
                    autoHideMs = BANNER_HIDE_DELAY_MS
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
                    autoHideMs = BANNER_HIDE_DELAY_MS
                )
            } else {
                startInitialPlayback()
            }
        }
    }

    private fun loadEpgInBackground(epgUrls: List<String>) {
        if (epgUrls.isEmpty()) return
        val allowedIds = HashSet<String>()
        var maxCatchupDays = 0
        for (ch in rawAllChannels) {
            if (!ch.epgId.isNullOrBlank()) {
                allowedIds.add(ch.epgId)
            }
            if (ch.catchupDays > maxCatchupDays) {
                maxCatchupDays = ch.catchupDays
            }
        }
        if (allowedIds.isEmpty()) return

        val pastHours = if (maxCatchupDays > 0) (maxCatchupDays * 24).coerceAtMost(72) else 1
        backgroundExecutor.execute {
            epgManager.loadEpg(epgUrls, allowedIds, maxPastHours = pastHours)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (channelBanner.visibility == View.VISIBLE) {
                    refreshLiveBannerMetadata()
                }
                if (isDrawerOpen) {
                    channelAdapter.refreshEpg()
                }
                if (isAmbientMode) {
                    updateAmbientMetadata()
                }
            }
        }
    }

    private fun startInitialPlayback() {
        val list = visibleChannels.ifEmpty { rawAllChannels }
        if (list.isEmpty()) {
            bufferingProgress.visibility = View.GONE
            markIntroContentReady()
            return
        }
        val lastUrl = preferencesManager.getLastChannelUrl()
        val initialChannel = list.firstOrNull { it.url == lastUrl } ?: list.first()
        activeCategoryKey = KEY_ALL
        currentPlaybackList = list
        playChannel(initialChannel, recordPrevious = false, showBanner = true)
    }

    private fun rebuildVisibleChannelsAndCategories() {
        val hiddenUrls = preferencesManager.getHiddenChannelUrls()
        val hiddenCats = preferencesManager.getHiddenCategories()
        val filtered = rawAllChannels.filter { ch ->
            !hiddenUrls.contains(ch.url) && !hiddenCats.contains(ch.category)
        }
        visibleChannels = preferencesManager.applyChannelOrdering(filtered)

        val favSet = preferencesManager.getFavoriteUrls()
        val favCount = visibleChannels.count { favSet.contains(it.url) }
        val visibleUrlSet = visibleChannels.mapTo(HashSet(visibleChannels.size)) { it.url }
        val recentCount = preferencesManager.getRecentChannelUrls().count { visibleUrlSet.contains(it) }

        val countsByCat = LinkedHashMap<String, Int>()
        for (channel in visibleChannels) {
            if (channel.category.isNotBlank()) {
                countsByCat[channel.category] = (countsByCat[channel.category] ?: 0) + 1
            }
        }

        val list = ArrayList<CategoryItem>()
        // Top quick section: Search, On Now Hub, EPG Guide, Favorites, Recent, dynamic Continue Watching, All
        list.add(CategoryItem(KEY_SEARCH, getString(R.string.action_search), CategoryType.SEARCH, null))
        list.add(CategoryItem(KEY_ON_NOW, getString(R.string.action_on_now), CategoryType.ON_NOW, null))
        list.add(CategoryItem(KEY_GUIDE, getString(R.string.action_epg_guide), CategoryType.GUIDE, null))
        list.add(CategoryItem(KEY_FAVORITES, getString(R.string.category_favorites), CategoryType.FAVORITES, favCount))
        list.add(CategoryItem(KEY_RECENT, getString(R.string.category_recent), CategoryType.RECENT, recentCount))
        val vodItems = vodResumeManager.getAllItems()
        if (vodItems.isNotEmpty()) {
            list.add(
                CategoryItem(
                    KEY_CONTINUE_WATCHING,
                    getString(R.string.category_continue_watching),
                    CategoryType.CONTINUE_WATCHING,
                    vodItems.size
                )
            )
        }
        list.add(CategoryItem(KEY_ALL, getString(R.string.category_all), CategoryType.ALL, visibleChannels.size))

        // Middle scrollable categories with right-aligned channel count pills
        for ((catName, count) in countsByCat) {
            list.add(
                CategoryItem(
                    key = "$KEY_CATEGORY_PREFIX$catName",
                    title = catName,
                    type = CategoryType.CATEGORY,
                    count = count
                )
            )
        }

        categories = list
        tvDrawerTotalCount.text = visibleChannels.size.toString()

        if (categories.none { it.key == activeCategoryKey && !isActionCategory(it.type) }) {
            activeCategoryKey = KEY_ALL
        }
        if (categories.none { it.key == browsingCategoryKey && !isActionCategory(it.type) }) {
            browsingCategoryKey = KEY_ALL
        }

        categoryAdapter.submitList(categories, browsingCategoryKey)
    }

    private fun isActionCategory(type: CategoryType): Boolean =
        type == CategoryType.SEARCH ||
            type == CategoryType.ON_NOW ||
            type == CategoryType.GUIDE ||
            type == CategoryType.REFRESH ||
            type == CategoryType.SETTINGS

    private fun refreshActiveAndBrowsingLists(
        wasFocusInCategories: Boolean = false,
        wasFocusOnRefresh: Boolean = false
    ) {
        currentPlaybackList = getChannelsForCategory(activeCategoryKey).ifEmpty {
            activeCategoryKey = KEY_ALL
            visibleChannels
        }
        updateBrowsingChannels(browsingCategoryKey)

        if (isDrawerOpen) {
            if (wasFocusOnRefresh) {
                btnDrawerRefresh.post { btnDrawerRefresh.requestFocus() }
            } else if (wasFocusInCategories || browsingChannels.isEmpty()) {
                val catIdx = categoryAdapter.indexOfKey(browsingCategoryKey).coerceAtLeast(0)
                focusRecyclerViewPosition(rvCategories, catIdx)
            } else {
                val targetIdx = channelAdapter.indexOfUrl(currentChannel?.url).coerceAtLeast(0)
                focusRecyclerViewPosition(rvChannels, targetIdx)
            }
        }
    }

    private fun getChannelsForCategory(categoryKey: String): List<Channel> {
        return when {
            categoryKey == KEY_ALL -> visibleChannels
            categoryKey == KEY_FAVORITES -> {
                val favs = preferencesManager.getFavoriteUrls()
                preferencesManager.applyFavoritesOrdering(
                    visibleChannels.filter { favs.contains(it.url) }
                )
            }
            categoryKey == KEY_RECENT -> {
                val recentUrls = preferencesManager.getRecentChannelUrls()
                val byUrl = visibleChannels.associateBy { it.url }
                val ordered = ArrayList<Channel>(recentUrls.size)
                for (u in recentUrls) {
                    byUrl[u]?.let { ordered.add(it) }
                }
                ordered
            }
            categoryKey == KEY_CONTINUE_WATCHING -> {
                val vodItems = vodResumeManager.getAllItems()
                val byUrl = rawAllChannels.associateBy { it.url }
                val continueLabel = getString(R.string.category_continue_watching)
                vodItems.map { vod ->
                    val existing = byUrl[vod.url]
                    existing ?: Channel(
                        name = vod.title,
                        category = continueLabel,
                        url = vod.url
                    )
                }
            }
            categoryKey.startsWith(KEY_CATEGORY_PREFIX) -> {
                val catName = categoryKey.removePrefix(KEY_CATEGORY_PREFIX)
                visibleChannels.filter { it.category == catName }
            }
            else -> visibleChannels
        }
    }

    private fun scheduleDebouncedCategoryFocus(categoryKey: String) {
        pendingCategoryFocusKey = categoryKey
        mainHandler.removeCallbacks(categoryFocusSwitchRunnable)
        mainHandler.postDelayed(categoryFocusSwitchRunnable, CATEGORY_FOCUS_DEBOUNCE_MS)
    }

    private fun cancelPendingCategoryFocusSwitch() {
        mainHandler.removeCallbacks(categoryFocusSwitchRunnable)
        pendingCategoryFocusKey = null
    }

    private fun selectBrowsingCategory(categoryKey: String) {
        browsingCategoryKey = categoryKey
        categoryAdapter.setActiveCategoryKey(categoryKey)
        updateBrowsingChannels(categoryKey)
    }

    private fun updateBrowsingChannels(categoryKey: String) {
        browsingChannels = getChannelsForCategory(categoryKey)
        val catTitle = categories.firstOrNull { it.key == categoryKey }?.title
            ?: getString(R.string.category_all)
        tvCategoryHeader.text = catTitle
        tvCategoryCountPill.text = browsingChannels.size.toString()

        val vodMap = if (categoryKey == KEY_CONTINUE_WATCHING) {
            vodResumeManager.getAllItems().associateBy { it.url }
        } else {
            emptyMap()
        }
        channelAdapter.submitList(
            newChannels = browsingChannels,
            currentPlayingUrl = currentChannel?.url,
            favorites = preferencesManager.getFavoriteUrls(),
            pinned = preferencesManager.getPinnedChannelUrls().toSet(),
            vodProgress = vodMap
        )

        if (browsingChannels.isEmpty()) {
            tvEmptyChannels.text = when (categoryKey) {
                KEY_FAVORITES -> getString(R.string.empty_favorites)
                KEY_RECENT -> getString(R.string.empty_recent)
                KEY_CONTINUE_WATCHING -> getString(R.string.empty_continue)
                else -> getString(R.string.empty_channels)
            }
            tvEmptyChannels.visibility = View.VISIBLE
        } else {
            tvEmptyChannels.visibility = View.GONE
        }
    }

    private fun playChannel(
        channel: Channel,
        recordPrevious: Boolean = true,
        showBanner: Boolean = true
    ) {
        saveActiveVodProgressIfNeeded()
        cancelPendingZap()
        val wasCast = isCastMode
        recallManager.onChannelCommitted(channel, recordPrevious, wasCast)

        currentChannel = channel
        failoverManager.resetForChannel(channel)
        stallReconnectAttempted = false
        isArchiveMode = false
        isCastMode = false
        isCurrentPlaybackVod = vodResumeManager.isLikelyVodUrl(channel.url)
        archiveTitle = null
        currentResolutionBadge = null
        currentAudioBadge = null
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        updateBackupSourcePill()

        preferencesManager.saveLastChannelUrl(channel.url)
        preferencesManager.recordRecentChannel(channel.url)
        channelAdapter.setPlayingUrl(channel.url)
        applyChannelAudioSettings(channel.url)

        if (isAmbientMode) {
            updateAmbientMetadata()
        }

        prepareAndPlay(channel, 0)

        if (showBanner && !isAmbientMode && !isIntroVisible) {
            val isAudioCategory = channel.category == "რადიო" || channel.category == "მუსიკა"
            if (isAudioCategory) {
                showBannerMessage(
                    message = getString(R.string.msg_audio_hint),
                    isError = false,
                    autoHideMs = BANNER_HIDE_DELAY_MS
                )
            } else {
                showChannelInfoBanner(errorMessage = null, autoHideMs = BANNER_HIDE_DELAY_MS)
            }
        }
    }

    private fun playCastStream(url: String, title: String?) {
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

        currentChannel = tempChannel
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
        applyChannelAudioSettings(tempChannel.url)
        prepareUrl(tempChannel, url)

        showBannerMessage(
            message = getString(R.string.msg_cast_playing, displayTitle),
            isError = false,
            autoHideMs = BANNER_HIDE_DELAY_MS
        )
    }

    private fun playArchiveStream(channel: Channel, archiveUrl: String, programTitle: String) {
        saveActiveVodProgressIfNeeded()
        cancelPendingZap()
        currentChannel = channel
        failoverManager.clear()
        isArchiveMode = true
        isCastMode = false
        isCurrentPlaybackVod = false
        archiveTitle = programTitle
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        updateBackupSourcePill()

        applyChannelAudioSettings(channel.url)
        prepareUrl(channel, archiveUrl)
        showBannerMessage(
            message = getString(R.string.msg_archive_playing, programTitle),
            isError = false,
            autoHideMs = BANNER_HIDE_DELAY_MS
        )
    }

    private fun prepareAndPlay(channel: Channel, urlIndex: Int) {
        val urls = channel.allStreamUrls()
        if (urls.isEmpty()) {
            handlePlaybackFailure()
            return
        }
        val streamUrl = urls[urlIndex.coerceIn(0, urls.lastIndex)]
        prepareUrl(channel, streamUrl)
    }

    private fun prepareUrl(channel: Channel, streamUrl: String) {
        val player = exoPlayer ?: return
        activeStreamUrl = streamUrl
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
        if (!isIntroVisible) {
            bufferingProgress.visibility = View.VISIBLE
        }
        updateKeepScreenOn(true)

        try {
            val httpDataSourceFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(HTTP_CONNECT_TIMEOUT_MS)
                .setReadTimeoutMs(HTTP_READ_TIMEOUT_MS)
                .apply {
                    setUserAgent(
                        channel.userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT
                    )
                    if (!channel.referer.isNullOrBlank()) {
                        setDefaultRequestProperties(mapOf("Referer" to channel.referer))
                    }
                }

            val uri = Uri.parse(streamUrl)
            val pathLower = uri.path?.lowercase(Locale.ROOT).orEmpty()
            val isHls = pathLower.endsWith(".m3u8") ||
                streamUrl.contains(".m3u8", ignoreCase = true)

            val mediaItemBuilder = MediaItem.Builder().setUri(uri)
            if (isHls && !isArchiveMode && !isCastMode) {
                mediaItemBuilder.setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(4_500L)
                        .setMinOffsetMs(2_000L)
                        .setMaxOffsetMs(12_000L)
                        .setMinPlaybackSpeed(0.97f)
                        .setMaxPlaybackSpeed(1.04f)
                        .build()
                )
            }
            val mediaItem = mediaItemBuilder.build()

            val mediaSource = if (isHls) {
                HlsMediaSource.Factory(httpDataSourceFactory)
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(mediaItem)
            } else {
                DefaultMediaSourceFactory(httpDataSourceFactory)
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

    private fun handlePlaybackFailure() {
        if (isFinishing || isDestroyed || wasPausedByLifecycle) return
        val channel = currentChannel
        if (channel == null) {
            bufferingProgress.visibility = View.GONE
            return
        }

        mainHandler.removeCallbacks(retryPlaybackRunnable)
        failoverManager.cancelBufferingMonitor()

        if (networkWatchdog.isOffline()) {
            isRetryPending = false
            bufferingProgress.visibility = View.GONE
            return
        }

        if (isArchiveMode) {
            isArchiveMode = false
            archiveTitle = null
            failoverManager.resetForChannel(channel)
            updateBackupSourcePill()
            prepareAndPlay(channel, 0)
            showBannerMessage(
                message = getString(R.string.msg_playback_error),
                isError = true,
                autoHideMs = BANNER_HIDE_DELAY_MS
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
            bufferingProgress.visibility = View.VISIBLE
            mainHandler.postDelayed(retryPlaybackRunnable, RETRY_DELAY_MS)
            return
        }

        isRetryPending = false
        hasTerminalPlaybackError = true
        bufferingProgress.visibility = View.GONE
        updateKeepScreenOn(false)
        markIntroContentReady()
        showChannelInfoBanner(
            errorMessage = getString(R.string.msg_playback_error),
            autoHideMs = null
        )
    }

    private fun switchChannel(delta: Int, immediate: Boolean = false) {
        val list = currentPlaybackList.ifEmpty { visibleChannels }
        if (list.isEmpty()) return

        val baseChannel = pendingZapChannel ?: currentChannel
        val currentIdx = list.indexOfFirst { it.url == baseChannel?.url }
        val nextIdx = if (currentIdx < 0) {
            0
        } else {
            (currentIdx + delta + list.size) % list.size
        }
        val target = list[nextIdx]

        if (immediate) {
            cancelPendingZap()
            playChannel(target, recordPrevious = true, showBanner = true)
            return
        }

        // Instant Zapping Debounce (450ms): update floating OSD immediately, debounce ExoPlayer load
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

        MenuDialogs.showListMenu(
            activity = this,
            title = channel.name,
            titleIconRes = R.drawable.ic_tv,
            accentColor = currentAccentColor,
            options = listOf(
                MenuDialogs.MenuOption(
                    title = favLabel,
                    iconRes = if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                    onClick = { toggleChannelFavorite(channel, position) }
                ),
                MenuDialogs.MenuOption(
                    title = pinLabel,
                    iconRes = R.drawable.ic_pin,
                    isSelected = isPinned,
                    onClick = { toggleChannelPin(channel) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.ctx_reorder_channel),
                    iconRes = R.drawable.ic_reorder,
                    onClick = { enterReorderMode(channel) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.ctx_quick_controls),
                    iconRes = R.drawable.ic_play,
                    onClick = {
                        closeDrawer()
                        showDvrOverlay(focusPlayPause = false, focusQuickChips = true)
                    }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.ctx_epg_archive),
                    iconRes = R.drawable.ic_archive,
                    onClick = { openEpgArchiveDialog(channel) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.ctx_hide_channel),
                    iconRes = R.drawable.ic_eye_off,
                    isDestructive = true,
                    onClick = { hideChannelFromDrawer(channel, position) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.ctx_cancel),
                    iconRes = R.drawable.ic_close,
                    onClick = {}
                )
            )
        )
    }

    private fun toggleChannelPin(channel: Channel) {
        val nowPinned = preferencesManager.togglePinChannel(channel.url)
        rebuildVisibleChannelsAndCategories()
        refreshActiveAndBrowsingLists()
        val newPos = browsingChannels.indexOfFirst { it.url == channel.url }
        if (isDrawerOpen && newPos >= 0) {
            focusRecyclerViewPosition(rvChannels, newPos)
        }
        showBannerMessage(
            message = if (nowPinned) getString(R.string.msg_channel_pinned)
            else getString(R.string.msg_channel_unpinned),
            isError = false,
            autoHideMs = 2_200L
        )
    }

    private fun enterReorderMode(channel: Channel) {
        if (browsingCategoryKey == KEY_RECENT) {
            browsingCategoryKey = KEY_ALL
            updateBrowsingChannels(KEY_ALL)
        }
        reorderingChannelUrl = channel.url
        tvReorderBanner.visibility = View.VISIBLE
        channelAdapter.setReorderingUrl(channel.url)
        val idx = browsingChannels.indexOfFirst { it.url == channel.url }.coerceAtLeast(0)
        focusRecyclerViewPosition(rvChannels, idx)
    }

    private fun exitReorderMode(showSavedMsg: Boolean) {
        val url = reorderingChannelUrl ?: return
        reorderingChannelUrl = null
        tvReorderBanner.visibility = View.GONE
        channelAdapter.setReorderingUrl(null)
        if (isDrawerOpen) {
            val idx = browsingChannels.indexOfFirst { it.url == url }
            if (idx >= 0) {
                focusRecyclerViewPosition(rvChannels, idx)
            }
        }
        if (showSavedMsg) {
            showBannerMessage(
                message = getString(R.string.msg_order_saved),
                isError = false,
                autoHideMs = 2_000L
            )
        }
    }

    private fun moveReorderingChannel(delta: Int) {
        val url = reorderingChannelUrl ?: return
        val list = browsingChannels
        val curIdx = list.indexOfFirst { it.url == url }
        if (curIdx < 0) return
        val newIdx = (curIdx + delta).coerceIn(0, list.lastIndex)
        if (newIdx == curIdx) return

        val otherUrl = list[newIdx].url
        val pinned = preferencesManager.getPinnedChannelUrls().toMutableList()
        val movedPinned = pinned.contains(url)
        val otherPinned = pinned.contains(otherUrl)

        when {
            movedPinned && otherPinned -> {
                pinned.remove(url)
                val targetPinIdx = pinned.indexOf(otherUrl)
                if (targetPinIdx >= 0) {
                    val insertIdx = if (delta < 0) targetPinIdx else targetPinIdx + 1
                    pinned.add(insertIdx.coerceIn(0, pinned.size), url)
                } else {
                    pinned.add(url)
                }
                preferencesManager.setPinnedChannelUrls(pinned)
            }
            !movedPinned && otherPinned && delta < 0 -> {
                val targetPinIdx = pinned.indexOf(otherUrl).coerceAtLeast(0)
                pinned.add(targetPinIdx, url)
                preferencesManager.setPinnedChannelUrls(pinned)
            }
            movedPinned && !otherPinned && delta > 0 -> {
                pinned.remove(url)
                preferencesManager.setPinnedChannelUrls(pinned)
            }
        }

        if (browsingCategoryKey == KEY_FAVORITES) {
            val favUrls = list.map { it.url }.toMutableList()
            favUrls.remove(url)
            val otherPos = favUrls.indexOf(otherUrl)
            if (otherPos >= 0) {
                val insertAt = if (delta < 0) otherPos else otherPos + 1
                favUrls.add(insertAt.coerceIn(0, favUrls.size), url)
            } else {
                favUrls.add(newIdx.coerceIn(0, favUrls.size), url)
            }
            preferencesManager.setFavoriteOrder(favUrls)
        } else {
            val fullUrls = visibleChannels.map { it.url }.toMutableList()
            fullUrls.remove(url)
            val otherPos = fullUrls.indexOf(otherUrl)
            if (otherPos >= 0) {
                val insertAt = if (delta < 0) otherPos else otherPos + 1
                fullUrls.add(insertAt.coerceIn(0, fullUrls.size), url)
            } else {
                fullUrls.add(url)
            }
            preferencesManager.setCustomChannelOrder(fullUrls)
        }

        rebuildVisibleChannelsAndCategories()
        refreshActiveAndBrowsingLists()
        val updatedIdx = browsingChannels.indexOfFirst { it.url == url }.coerceAtLeast(0)
        focusRecyclerViewPosition(rvChannels, updatedIdx)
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
                activeCategoryKey = KEY_ALL
                currentPlaybackList = visibleChannels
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
        categoryKeys.add(KEY_ALL)

        val favChannels = getChannelsForCategory(KEY_FAVORITES)
        if (favChannels.isNotEmpty()) {
            guideCategories.add(getString(R.string.category_favorites) to favChannels)
            categoryKeys.add(KEY_FAVORITES)
        }

        for (item in categories) {
            if (item.type == CategoryType.CATEGORY) {
                val chs = getChannelsForCategory(item.key)
                if (chs.isNotEmpty()) {
                    guideCategories.add(item.title to chs)
                    categoryKeys.add(item.key)
                }
            }
        }

        val preferredKey = if (isDrawerOpen) browsingCategoryKey else activeCategoryKey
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
                activeCategoryKey = KEY_ALL
                currentPlaybackList = visibleChannels
                closeDrawer()
                hideDvrOverlay()
                playChannel(channel, recordPrevious = true, showBanner = true)
            },
            onChannelArchive = { channel ->
                openEpgArchiveDialog(channel)
            }
        )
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
        val programs = epgManager.getProgramsForChannel(channel.epgId)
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
                            val archiveUrl = channel.buildCatchupUrl(prog.startMs, prog.endMs)
                            if (archiveUrl != null) {
                                closeDrawer()
                                playArchiveStream(channel, archiveUrl, prog.title)
                            }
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

        if (browsingCategoryKey == KEY_FAVORITES) {
            updateBrowsingChannels(KEY_FAVORITES)
            if (activeCategoryKey == KEY_FAVORITES) {
                currentPlaybackList = browsingChannels.ifEmpty { visibleChannels }
            }
            if (browsingChannels.isNotEmpty()) {
                val targetPos = position.coerceAtMost(browsingChannels.lastIndex)
                focusRecyclerViewPosition(rvChannels, targetPos)
            } else {
                val favCatIndex = categoryAdapter.indexOfKey(KEY_FAVORITES).coerceAtLeast(0)
                focusRecyclerViewPosition(rvCategories, favCatIndex)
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
        currentPlaybackList = getChannelsForCategory(activeCategoryKey).ifEmpty {
            activeCategoryKey = KEY_ALL
            visibleChannels
        }
        updateBrowsingChannels(browsingCategoryKey)

        if (browsingChannels.isNotEmpty()) {
            val targetPos = position.coerceAtMost(browsingChannels.lastIndex)
            focusRecyclerViewPosition(rvChannels, targetPos)
        } else {
            val catIdx = categoryAdapter.indexOfKey(browsingCategoryKey).coerceAtLeast(0)
            focusRecyclerViewPosition(rvCategories, catIdx)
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
                activeCategoryKey = KEY_ALL
                currentPlaybackList = visibleChannels
                closeDrawer()
                playChannel(channel, recordPrevious = true, showBanner = true)
            }
        )
    }

    private fun openSettingsDialog(initialFocusIndex: Int = 0) {
        val aspectLabel = aspectRatioLabel(preferencesManager.getAspectRatioMode())
        val qualityLabel = videoQualityLabel(preferencesManager.getMaxVideoHeight())
        val lowInternetEnabled = preferencesManager.isLowInternetModeEnabled()
        val subtitleStyleLabel = subtitleStyleSummary()
        val curUrl = currentChannel?.url
        val effectiveBoost = preferencesManager.getEffectiveAudioBoostDb(curUrl)
        val trimPct = preferencesManager.getChannelVolumeTrimPercent(curUrl)
        val boostLabel = when {
            effectiveBoost > 0 && trimPct < 100 -> "+$effectiveBoost dB · $trimPct%"
            effectiveBoost > 0 -> "+$effectiveBoost dB"
            trimPct < 100 -> "$trimPct%"
            else -> getString(R.string.boost_off)
        }
        val nightAudioEnabled = preferencesManager.isNightAudioEnabled()
        val dimmerPct = preferencesManager.getNightDimmerPercent()
        val dimmerLabel = if (dimmerPct > 0) "$dimmerPct%" else getString(R.string.dimmer_off)
        val warmFilterLabelText = warmFilterLabel(preferencesManager.getWarmFilterMode())
        val accentLabel = accentColorLabel(preferencesManager.getAccentColorId())
        val textSizeLabel = if (preferencesManager.isLargeTextEnabled()) {
            getString(R.string.text_size_large)
        } else {
            getString(R.string.text_size_standard)
        }
        val bufferLabel = bufferModeLabel(preferencesManager.getBufferMode())
        val statsEnabled = preferencesManager.isStatsEnabled()
        val webRemoteLabel = if (preferencesManager.isWebRemoteEnabled()) {
            WebRemoteServer.getLocalIpAddress()?.let { "$it:${WebRemoteServer.DEFAULT_PORT}" }
                ?: getString(R.string.state_on)
        } else {
            getString(R.string.state_off)
        }
        val bootEnabled = preferencesManager.isLaunchOnBootEnabled()
        val introEnabled = preferencesManager.isIntroEnabled()
        val hiddenCatCount = preferencesManager.getHiddenCategories().size
        val m3uCount = preferencesManager.getCustomM3uUrls().size
        val hiddenCount = preferencesManager.getHiddenChannelUrls().size

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_title),
            titleIconRes = R.drawable.ic_settings,
            footerText = getString(R.string.settings_footer_credit, BuildConfig.VERSION_NAME),
            accentColor = currentAccentColor,
            options = listOf(
                // 0
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_epg_grid),
                    iconRes = R.drawable.ic_guide,
                    onClick = { openEpgGridDialog() }
                ),
                // 1
                MenuDialogs.MenuOption(
                    title = getString(R.string.on_now_title),
                    iconRes = R.drawable.ic_live_now,
                    onClick = { openOnNowDialog() }
                ),
                // 2
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_dvr_controls),
                    iconRes = R.drawable.ic_play,
                    onClick = { showDvrOverlay(focusPlayPause = false, focusQuickChips = true) }
                ),
                // 3
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_epg_archive),
                    iconRes = R.drawable.ic_archive,
                    onClick = { openEpgArchiveDialog(currentChannel) }
                ),
                // 4
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_audio_only),
                    iconRes = R.drawable.ic_moon,
                    onClick = { enterAmbientMode() }
                ),
                // 5
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_web_remote),
                    value = webRemoteLabel,
                    iconRes = R.drawable.ic_phone,
                    onClick = { openQrRemoteDialog() }
                ),
                // 6
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_aspect_ratio),
                    value = aspectLabel,
                    iconRes = R.drawable.ic_aspect,
                    onClick = { openAspectRatioDialog() }
                ),
                // 7
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_quality),
                    value = qualityLabel,
                    iconRes = R.drawable.ic_quality,
                    onClick = { openVideoQualityDialog() }
                ),
                // 8
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_low_internet),
                    toggleState = lowInternetEnabled,
                    iconRes = R.drawable.ic_bandwidth,
                    onClick = {
                        toggleLowInternetModeQuick(showToastBanner = false)
                        openSettingsDialog(initialFocusIndex = 8)
                    }
                ),
                // 9
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_audio_subtitles),
                    value = currentAudioBadge,
                    iconRes = R.drawable.ic_subtitles,
                    onClick = { openTracksDialog() }
                ),
                // 10
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_subtitle_style),
                    value = subtitleStyleLabel,
                    iconRes = R.drawable.ic_subtitles,
                    onClick = { openSubtitleStyleDialog() }
                ),
                // 11
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_audio_boost),
                    value = boostLabel,
                    iconRes = R.drawable.ic_volume,
                    onClick = { openAudioBoostDialog() }
                ),
                // 12
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_night_audio),
                    toggleState = nightAudioEnabled,
                    iconRes = R.drawable.ic_night_audio,
                    onClick = {
                        toggleNightAudioQuick(showToastBanner = false)
                        openSettingsDialog(initialFocusIndex = 12)
                    }
                ),
                // 13
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_night_dimmer),
                    value = dimmerLabel,
                    iconRes = R.drawable.ic_moon,
                    onClick = { openNightDimmerDialog() }
                ),
                // 14
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_warm_filter),
                    value = warmFilterLabelText,
                    iconRes = R.drawable.ic_warm,
                    onClick = { openWarmFilterDialog() }
                ),
                // 15
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_accent_color),
                    value = accentLabel,
                    iconRes = R.drawable.ic_palette,
                    onClick = { openAccentColorDialog() }
                ),
                // 16
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_text_size),
                    value = textSizeLabel,
                    iconRes = R.drawable.ic_text_size,
                    onClick = { openTextSizeDialog() }
                ),
                // 17
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_color_keys),
                    iconRes = R.drawable.ic_remote_keys,
                    onClick = { openColorKeysDialog() }
                ),
                // 18
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_buffer_mode),
                    value = bufferLabel,
                    iconRes = R.drawable.ic_buffer,
                    onClick = { openBufferModeDialog() }
                ),
                // 19
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_hide_categories),
                    value = if (hiddenCatCount > 0) hiddenCatCount.toString() else null,
                    iconRes = R.drawable.ic_eye_off,
                    onClick = { openHideCategoriesDialog() }
                ),
                // 20
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_stats),
                    toggleState = statsEnabled,
                    iconRes = R.drawable.ic_stats,
                    onClick = {
                        val next = !preferencesManager.isStatsEnabled()
                        preferencesManager.setStatsEnabled(next)
                        applyStatsVisibility(next)
                        openSettingsDialog(initialFocusIndex = 20)
                    }
                ),
                // 21
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_launch_on_boot),
                    toggleState = bootEnabled,
                    iconRes = R.drawable.ic_power,
                    onClick = {
                        val next = !preferencesManager.isLaunchOnBootEnabled()
                        preferencesManager.setLaunchOnBootEnabled(next)
                        openSettingsDialog(initialFocusIndex = 21)
                    }
                ),
                // 22
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_intro),
                    toggleState = introEnabled,
                    iconRes = R.drawable.ic_play,
                    onClick = {
                        val next = !preferencesManager.isIntroEnabled()
                        preferencesManager.setIntroEnabled(next)
                        openSettingsDialog(initialFocusIndex = 22)
                    }
                ),
                // 23
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_manage_m3u),
                    value = if (m3uCount > 0) m3uCount.toString() else null,
                    iconRes = R.drawable.ic_playlist,
                    onClick = { openM3uManagerDialog() }
                ),
                // 24
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_restore_hidden),
                    value = if (hiddenCount > 0) hiddenCount.toString() else null,
                    iconRes = R.drawable.ic_refresh,
                    onClick = {
                        val restored = preferencesManager.restoreAllHiddenChannels()
                        if (restored > 0) {
                            rebuildVisibleChannelsAndCategories()
                            refreshActiveAndBrowsingLists()
                            showBannerMessage(
                                message = getString(R.string.msg_hidden_restored, restored),
                                isError = false,
                                autoHideMs = BANNER_HIDE_DELAY_MS
                            )
                        } else {
                            showBannerMessage(
                                message = getString(R.string.msg_no_hidden_channels),
                                isError = false,
                                autoHideMs = 2_500L
                            )
                        }
                    }
                ),
                // 25
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_check_update),
                    value = "v${BuildConfig.VERSION_NAME}",
                    iconRes = R.drawable.ic_update,
                    onClick = { checkAppUpdate(manual = true) }
                ),
                // 26
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_system_permission),
                    iconRes = R.drawable.ic_settings,
                    onClick = { openHiddenSystemSettings() }
                ),
                // 27
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_credits),
                    iconRes = R.drawable.ic_info,
                    onClick = { MenuDialogs.showCreditsDialog(this, accentColor = currentAccentColor) }
                )
            ),
            initialFocusIndex = initialFocusIndex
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

    private fun executeColorKeyAction(action: String) {
        when (action) {
            PreferencesManager.ACTION_FAVORITES -> {
                hideDvrOverlay()
                hideAvSyncOverlay()
                openDrawer(preferredCategoryKey = KEY_FAVORITES)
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
        val current = preferencesManager.getAspectRatioMode()
        val modes = listOf(
            PreferencesManager.ASPECT_FIT to getString(R.string.aspect_fit),
            PreferencesManager.ASPECT_FILL to getString(R.string.aspect_fill),
            PreferencesManager.ASPECT_ZOOM to getString(R.string.aspect_zoom),
            PreferencesManager.ASPECT_16_9 to getString(R.string.aspect_16_9)
        )
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_aspect_ratio),
            titleIconRes = R.drawable.ic_aspect,
            accentColor = currentAccentColor,
            options = modes.map { (mode, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    iconRes = if (mode == current) R.drawable.ic_check else 0,
                    isSelected = mode == current,
                    onClick = {
                        preferencesManager.setAspectRatioMode(mode)
                        applyAspectRatioMode(mode)
                        showBannerMessage(
                            message = "${getString(R.string.settings_aspect_ratio)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            }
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
                        applyVideoQualityConstraint(height)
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
            PreferencesManager.BUFFER_FAST to getString(R.string.buffer_fast),
            PreferencesManager.BUFFER_STABLE to getString(R.string.buffer_stable)
        )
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
                        showBannerMessage(
                            message = "${getString(R.string.settings_buffer_mode)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            }
        )
    }

    private fun openTracksDialog() {
        val player = exoPlayer
        val selector = trackSelector
        if (player == null || selector == null) return

        val tracks = player.currentTracks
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
                            val updated = selector.buildUponParameters()
                                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                .addOverride(TrackSelectionOverride(trackGroup, trackIndex))
                                .build()
                            selector.setParameters(updated)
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
                            val updated = selector.buildUponParameters()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .addOverride(TrackSelectionOverride(trackGroup, trackIndex))
                                .build()
                            selector.setParameters(updated)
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
                    val updated = selector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                    selector.setParameters(updated)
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
                                    autoHideMs = BANNER_HIDE_DELAY_MS
                                )
                                loadPlaylist(isManualRefresh = true)
                            }
                        } else if (url.isNotEmpty()) {
                            showBannerMessage(
                                message = getString(R.string.m3u_invalid_url),
                                isError = true,
                                autoHideMs = BANNER_HIDE_DELAY_MS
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
                            autoHideMs = BANNER_HIDE_DELAY_MS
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

    private fun openHiddenSystemSettings() {
        val opened = updateManager.openHiddenInstallSettings(this)
        if (!opened) {
            showBannerMessage(
                message = getString(R.string.update_settings_unavailable),
                isError = true,
                autoHideMs = BANNER_HIDE_DELAY_MS
            )
        }
    }

    private fun requestStoragePermissionAndRun(onGranted: () -> Unit) {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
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
                    autoHideMs = BANNER_HIDE_DELAY_MS
                )
            }
        }
    }

    private fun checkAppUpdate(manual: Boolean) {
        if (manual) {
            showBannerMessage(
                message = getString(R.string.update_checking),
                isError = false,
                autoHideMs = BANNER_HIDE_DELAY_MS
            )
        }

        backgroundExecutor.execute {
            val updateInfo = updateManager.checkForUpdate()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (updateInfo != null) {
                    MenuDialogs.showUpdateDialog(
                        activity = this,
                        updateInfo = updateInfo,
                        updateManager = updateManager,
                        executor = backgroundExecutor,
                        mainHandler = mainHandler,
                        accentColor = currentAccentColor,
                        onSaveToDownloadsRequested = { cachedApk, callback ->
                            requestStoragePermissionAndRun {
                                backgroundExecutor.execute {
                                    val exported = updateManager.exportVerifiedApkToDownloads(
                                        this@MainActivity,
                                        cachedApk
                                    )
                                    mainHandler.post {
                                        if (isFinishing || isDestroyed) return@post
                                        if (exported != null) {
                                            callback(getString(R.string.update_saved_to_downloads), false)
                                            updateManager.openDownloadsViewer(this@MainActivity)
                                        } else {
                                            callback(getString(R.string.update_save_failed), true)
                                        }
                                    }
                                }
                            }
                        },
                        onMessage = { msg, isErr ->
                            showBannerMessage(msg, isErr, BANNER_HIDE_DELAY_MS)
                        }
                    )
                } else if (manual) {
                    showBannerMessage(
                        message = getString(R.string.update_up_to_date, "v${BuildConfig.VERSION_NAME}"),
                        isError = false,
                        autoHideMs = BANNER_HIDE_DELAY_MS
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

    private fun bufferModeLabel(mode: Int): String =
        if (mode == PreferencesManager.BUFFER_STABLE) getString(R.string.buffer_stable)
        else getString(R.string.buffer_fast)

    private fun openDrawer(preferredCategoryKey: String? = null) {
        if (isDrawerOpen) {
            if (preferredCategoryKey != null && browsingCategoryKey != preferredCategoryKey) {
                selectBrowsingCategory(preferredCategoryKey)
                val catIndex = categoryAdapter.indexOfKey(browsingCategoryKey).coerceAtLeast(0)
                if (browsingChannels.isNotEmpty()) {
                    focusRecyclerViewPosition(rvChannels, 0)
                } else {
                    focusRecyclerViewPosition(rvCategories, catIndex)
                }
            }
            return
        }
        cancelPendingZap()
        hideDvrOverlay()
        hideAvSyncOverlay()
        clearNumberEntry()
        hideBannerImmediate()
        lastBackPressTime = 0L

        val initialCatKey = when {
            preferredCategoryKey != null -> preferredCategoryKey
            currentChannel != null &&
                getChannelsForCategory(activeCategoryKey).any { it.url == currentChannel?.url } -> activeCategoryKey
            else -> KEY_ALL
        }

        browsingCategoryKey = initialCatKey
        rebuildVisibleChannelsAndCategories()
        updateBrowsingChannels(browsingCategoryKey)

        isDrawerOpen = true
        TvFocusAnimator.animateSlideInFromLeft(drawerContainer, drawerScrim)

        val catIndex = categoryAdapter.indexOfKey(browsingCategoryKey).coerceAtLeast(0)
        (rvCategories.layoutManager as? LinearLayoutManager)?.scrollToPosition(catIndex)

        if (browsingChannels.isNotEmpty()) {
            val playingIdx = channelAdapter.indexOfUrl(currentChannel?.url).coerceAtLeast(0)
            focusRecyclerViewPosition(rvChannels, playingIdx)
        } else {
            focusRecyclerViewPosition(rvCategories, catIndex)
        }
    }

    private fun closeDrawer() {
        if (!isDrawerOpen) return
        cancelPendingCategoryFocusSwitch()
        if (reorderingChannelUrl != null) {
            exitReorderMode(showSavedMsg = false)
        }
        isDrawerOpen = false
        lastBackPressTime = 0L
        currentFocus?.clearFocus()
        TvFocusAnimator.animateSlideOutToLeft(drawerContainer, drawerScrim)
    }

    private fun moveFocusToChannelsColumn() {
        val pendingKey = pendingCategoryFocusKey
        if (pendingKey != null) {
            cancelPendingCategoryFocusSwitch()
            if (browsingCategoryKey != pendingKey) {
                selectBrowsingCategory(pendingKey)
            }
        }
        if (browsingChannels.isEmpty()) return
        val targetIdx = channelAdapter.indexOfUrl(currentChannel?.url).let { idx ->
            if (idx >= 0) idx else 0
        }
        focusRecyclerViewPosition(rvChannels, targetIdx)
    }

    private fun moveFocusToCategoriesColumn() {
        val catIdx = categoryAdapter.indexOfKey(browsingCategoryKey).coerceAtLeast(0)
        focusRecyclerViewPosition(rvCategories, catIdx)
    }

    private fun focusRecyclerViewPosition(recyclerView: RecyclerView, position: Int) {
        val count = recyclerView.adapter?.itemCount ?: 0
        if (count == 0) return
        val targetPos = position.coerceIn(0, count - 1)

        if (!recyclerView.isComputingLayout) {
            val lm = recyclerView.layoutManager as? LinearLayoutManager
            val offset = (recyclerView.height / 3).coerceAtLeast(0)
            if (lm != null && offset > 0) {
                lm.scrollToPositionWithOffset(targetPos, offset)
            } else {
                recyclerView.scrollToPosition(targetPos)
            }
        }

        recyclerView.post {
            val liveCount = recyclerView.adapter?.itemCount ?: 0
            if (liveCount == 0) return@post
            val safePos = targetPos.coerceIn(0, liveCount - 1)
            val holder = recyclerView.findViewHolderForAdapterPosition(safePos)
            if (holder != null) {
                requestFocusOnHolder(holder)
            } else {
                recyclerView.scrollToPosition(safePos)
                recyclerView.post {
                    recyclerView.findViewHolderForAdapterPosition(safePos)?.let {
                        requestFocusOnHolder(it)
                    }
                }
            }
        }
    }

    private fun requestFocusOnHolder(holder: RecyclerView.ViewHolder) {
        val target = holder.itemView.findViewById<View>(R.id.categoryRowCard) ?: holder.itemView
        target.requestFocus()
    }

    private fun smoothCenterRecyclerViewChild(recyclerView: RecyclerView, position: Int) {
        recyclerView.post {
            if (recyclerView.isComputingLayout || recyclerView.height <= 0) return@post
            val holder = recyclerView.findViewHolderForAdapterPosition(position) ?: return@post
            val child = holder.itemView
            val childCenter = (child.top + child.bottom) / 2
            val targetCenter = recyclerView.height / 2
            val dy = childCenter - targetCenter
            val thresholdPx = (28 * resources.displayMetrics.density).toInt()
            if (kotlin.math.abs(dy) > thresholdPx) {
                recyclerView.smoothScrollBy(0, dy)
            }
        }
    }

    private fun isFocusInside(container: View): Boolean {
        var view = currentFocus ?: return false
        while (true) {
            if (view === container) return true
            val parent = view.parent
            if (parent is View) {
                view = parent
            } else {
                return false
            }
        }
    }

    private fun focusedAdapterPosition(recyclerView: RecyclerView): Int {
        val focused = recyclerView.focusedChild ?: return RecyclerView.NO_POSITION
        return recyclerView.getChildAdapterPosition(focused)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode

        if (event.action == KeyEvent.ACTION_UP && keyCode == suppressNextKeyUpCode) {
            suppressNextKeyUpCode = KeyEvent.KEYCODE_UNKNOWN
            return true
        }

        // Ambient / Audio-Only Mode: any D-pad, OK, or Back key wakes screen cleanly
        if (isAmbientMode) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
            ) {
                return super.dispatchKeyEvent(event)
            }
            if (event.action == KeyEvent.ACTION_DOWN) {
                suppressNextKeyUpCode = keyCode
                exitAmbientModeIfActive()
            }
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return super.dispatchKeyEvent(event)
        }

        // Global EPG Guide hotkey (Guide / TV Contents / Bookmark remote button)
        if (reorderingChannelUrl == null &&
            event.action == KeyEvent.ACTION_DOWN &&
            (keyCode == KeyEvent.KEYCODE_GUIDE ||
                keyCode == KeyEvent.KEYCODE_TV_CONTENTS_MENU ||
                keyCode == KeyEvent.KEYCODE_BOOKMARK)
        ) {
            if (event.repeatCount == 0) {
                hideDvrOverlay()
                hideAvSyncOverlay()
                openEpgGridDialog()
            }
            return true
        }

        // Global 1-Button Recall hotkeys (Last Channel / TV Input)
        if (reorderingChannelUrl == null &&
            event.action == KeyEvent.ACTION_DOWN &&
            (keyCode == KeyEvent.KEYCODE_LAST_CHANNEL || keyCode == KeyEvent.KEYCODE_TV_INPUT)
        ) {
            if (event.repeatCount == 0) {
                clearNumberEntry()
                closeDrawer()
                hideDvrOverlay()
                hideAvSyncOverlay()
                recallPreviousChannel()
            }
            return true
        }

        // Global Customizable Remote Color Keys (Red / Green / Yellow / Blue)
        if (reorderingChannelUrl == null && event.action == KeyEvent.ACTION_DOWN) {
            val colorKeyId = when (keyCode) {
                KeyEvent.KEYCODE_PROG_RED -> PreferencesManager.COLOR_KEY_RED
                KeyEvent.KEYCODE_PROG_GREEN -> PreferencesManager.COLOR_KEY_GREEN
                KeyEvent.KEYCODE_PROG_YELLOW -> PreferencesManager.COLOR_KEY_YELLOW
                KeyEvent.KEYCODE_PROG_BLUE -> PreferencesManager.COLOR_KEY_BLUE
                else -> -1
            }
            if (colorKeyId >= 0) {
                if (event.repeatCount == 0) {
                    clearNumberEntry()
                    executeColorKeyAction(preferencesManager.getColorKeyAction(colorKeyId))
                }
                return true
            }
        }

        // Compact A/V Sync Adjuster open: allow Left/Right/OK inside adjuster
        if (isAvSyncVisible) {
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO)
            ) {
                if (event.repeatCount == 0) hideAvSyncOverlay()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // Global media keys operate unified Quick Controls + Timeshift/DVR bar
        if (!isDrawerOpen && event.action == KeyEvent.ACTION_DOWN) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (event.repeatCount == 0) togglePlayPause(showBar = true)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (event.repeatCount == 0) {
                        exoPlayer?.let { p ->
                            p.playWhenReady = false
                            p.pause()
                        }
                        showDvrOverlay(focusPlayPause = true, focusQuickChips = false)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (event.repeatCount == 0) {
                        exoPlayer?.let { p ->
                            p.playWhenReady = true
                            p.play()
                        }
                        showDvrOverlay(focusPlayPause = true, focusQuickChips = false)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    seekRelativeMs(-10_000L)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    seekRelativeMs(10_000L)
                    return true
                }
            }
        }

        // Quick Controls + DVR Bar open: allow full Left/Right/Up/Down inside the bar
        if (isDvrVisible) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
                    if (event.repeatCount == 0) hideDvrOverlay()
                    return true
                }
                scheduleDvrAutoHide()
            }
            return super.dispatchKeyEvent(event)
        }

        // Floating 2-Pane Drawer open
        if (isDrawerOpen) {
            if (reorderingChannelUrl != null) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            moveReorderingChannel(-1)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            moveReorderingChannel(1)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (event.repeatCount == 0) {
                                suppressNextKeyUpCode = keyCode
                                exitReorderMode(showSavedMsg = true)
                            }
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.KEYCODE_MENU -> return true
                    }
                } else if (event.action == KeyEvent.ACTION_UP) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> return true
                    }
                }
                return super.dispatchKeyEvent(event)
            }

            if (event.action == KeyEvent.ACTION_DOWN) {
                val focus = currentFocus
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (isFocusInside(rvCategories) ||
                            focus === btnDrawerRefresh ||
                            focus === btnDrawerSettings
                        ) {
                            moveFocusToChannelsColumn()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (isFocusInside(rvChannels)) {
                            moveFocusToCategoriesColumn()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        when {
                            focus === btnDrawerSettings -> {
                                btnDrawerRefresh.requestFocus()
                                return true
                            }
                            focus === btnDrawerRefresh -> {
                                val lastCat = (categoryAdapter.itemCount - 1).coerceAtLeast(0)
                                focusRecyclerViewPosition(rvCategories, lastCat)
                                return true
                            }
                            isFocusInside(rvCategories) -> {
                                if (focusedAdapterPosition(rvCategories) == 0) return true
                            }
                            isFocusInside(rvChannels) -> {
                                if (focusedAdapterPosition(rvChannels) == 0) return true
                            }
                            else -> {
                                restoreDrawerFocus()
                                return true
                            }
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        when {
                            focus === btnDrawerSettings -> return true
                            focus === btnDrawerRefresh -> {
                                btnDrawerSettings.requestFocus()
                                return true
                            }
                            isFocusInside(rvCategories) -> {
                                val last = (categoryAdapter.itemCount - 1).coerceAtLeast(0)
                                if (focusedAdapterPosition(rvCategories) >= last) {
                                    btnDrawerRefresh.requestFocus()
                                    return true
                                }
                            }
                            isFocusInside(rvChannels) -> {
                                val last = (channelAdapter.itemCount - 1).coerceAtLeast(0)
                                if (focusedAdapterPosition(rvChannels) >= last) return true
                            }
                            else -> {
                                restoreDrawerFocus()
                                return true
                            }
                        }
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        if (event.repeatCount == 0) {
                            closeDrawer()
                            showDvrOverlay(focusPlayPause = false, focusQuickChips = true)
                        }
                        return true
                    }
                }
            }
            return super.dispatchKeyEvent(event)
        }

        // Drawer is CLOSED
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_CHANNEL_UP,
                KeyEvent.KEYCODE_PAGE_UP -> {
                    clearNumberEntry()
                    switchChannel(delta = 1, immediate = false)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_PAGE_DOWN -> {
                    clearNumberEntry()
                    switchChannel(delta = -1, immediate = false)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.repeatCount == 0) {
                        suppressNextKeyUpCode = keyCode
                        if (pendingZapChannel != null) {
                            commitPendingZap()
                        } else if (numberBuffer.isNotEmpty()) {
                            commitNumberEntry()
                        } else {
                            openDrawer()
                        }
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (event.repeatCount == 0) {
                        suppressNextKeyUpCode = keyCode
                        openDrawer()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (event.repeatCount == 0) {
                        clearNumberEntry()
                        recallPreviousChannel()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MENU -> {
                    if (event.repeatCount == 0) {
                        showDvrOverlay(focusPlayPause = false, focusQuickChips = true)
                    }
                    return true
                }
                KeyEvent.KEYCODE_INFO -> {
                    if (event.repeatCount == 0) {
                        showDvrOverlay(focusPlayPause = false, focusQuickChips = true)
                    }
                    return true
                }
                KeyEvent.KEYCODE_SETTINGS -> {
                    if (event.repeatCount == 0) {
                        openSettingsDialog()
                    }
                    return true
                }
                else -> {
                    val digit = keyCodeToDigit(keyCode)
                    if (digit != null) {
                        if (event.repeatCount == 0) {
                            handleDigitInput(digit)
                        }
                        return true
                    }
                }
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun restoreDrawerFocus() {
        if (browsingChannels.isNotEmpty()) {
            moveFocusToChannelsColumn()
        } else {
            moveFocusToCategoriesColumn()
        }
    }

    private fun handleBackAction() {
        if (exitAmbientModeIfActive()) return

        if (isAvSyncVisible) {
            hideAvSyncOverlay()
            return
        }

        if (isDvrVisible) {
            hideDvrOverlay()
            return
        }

        if (isDrawerOpen) {
            if (reorderingChannelUrl != null) {
                exitReorderMode(showSavedMsg = true)
                return
            }
            closeDrawer()
            return
        }

        if (numberBuffer.isNotEmpty()) {
            clearNumberEntry()
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressTime <= BACK_EXIT_WINDOW_MS) {
            finish()
        } else {
            lastBackPressTime = now
            showBannerMessage(
                message = getString(R.string.msg_press_back_again),
                isError = false,
                autoHideMs = BACK_EXIT_WINDOW_MS
            )
        }
    }

    private fun keyCodeToDigit(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> 0
        KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> 1
        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> 2
        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> 3
        KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> 4
        KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> 5
        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> 6
        KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> 7
        KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> 8
        KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> 9
        else -> null
    }

    private fun handleDigitInput(digit: Int) {
        cancelPendingZap()
        if (numberBuffer.length >= MAX_CHANNEL_DIGITS) {
            numberBuffer.clear()
        }
        numberBuffer.append(digit)
        tvNumberEntry.text = numberBuffer.toString()
        tvNumberEntry.visibility = View.VISIBLE

        mainHandler.removeCallbacks(commitNumberRunnable)
        val delayMs = if (numberBuffer.length == 1 && digit == 0) {
            SINGLE_ZERO_RECALL_MS
        } else {
            NUMBER_ENTRY_TIMEOUT_MS
        }
        mainHandler.postDelayed(commitNumberRunnable, delayMs)
    }

    private fun commitNumberEntry() {
        mainHandler.removeCallbacks(commitNumberRunnable)
        val raw = numberBuffer.toString()
        numberBuffer.clear()
        tvNumberEntry.visibility = View.GONE

        if (raw == "0") {
            recallPreviousChannel()
            return
        }

        val channelNumber = raw.toIntOrNull() ?: return
        if (channelNumber < 1) return

        val index = channelNumber - 1
        val activeList = currentPlaybackList.ifEmpty { visibleChannels }

        when {
            index in activeList.indices -> {
                playChannel(activeList[index], recordPrevious = true, showBanner = true)
            }
            index in visibleChannels.indices -> {
                activeCategoryKey = KEY_ALL
                currentPlaybackList = visibleChannels
                playChannel(visibleChannels[index], recordPrevious = true, showBanner = true)
            }
            else -> {
                showBannerMessage(
                    message = getString(R.string.msg_channel_not_found, channelNumber),
                    isError = false,
                    autoHideMs = BANNER_HIDE_DELAY_MS
                )
            }
        }
    }

    private fun clearNumberEntry() {
        mainHandler.removeCallbacks(commitNumberRunnable)
        numberBuffer.clear()
        tvNumberEntry.visibility = View.GONE
    }

    private fun showChannelPreviewBanner(channel: Channel) {
        populateBannerChannelHeader(channel, isPreview = true)
        tvBannerMessage.visibility = View.GONE
        displayBanner(BANNER_HIDE_DELAY_MS)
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
        if (channel != null && !isDrawerOpen && !isDvrVisible && !isAvSyncVisible) {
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
        val list = currentPlaybackList.ifEmpty { visibleChannels }
        val number = if (isCastMode && !isPreview) {
            0
        } else {
            (list.indexOfFirst { it.url == channel.url }.takeIf { it >= 0 }
                ?: visibleChannels.indexOfFirst { it.url == channel.url }.coerceAtLeast(0)) + 1
        }

        bannerChannelHeader.visibility = View.VISIBLE
        bannerMetaRow.visibility = View.VISIBLE
        tvBannerNumber.text = if (number > 0) number.toString() else "C"
        logoLoader.load(channel.logo, ivBannerLogo, tvBannerNumber)

        val hasLogo = !channel.logo.isNullOrBlank()
        if (number > 0 && hasLogo) {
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
        tvBannerClock.text = formatClock(System.currentTimeMillis())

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

        val nowMs = System.currentTimeMillis()
        val (currentProg, nextProg) = epgManager.getCurrentAndNext(channel.epgId, nowMs)
        if (currentProg != null || nextProg != null) {
            epgContainer.visibility = View.VISIBLE
            if (currentProg != null) {
                val timeStr = formatClock(currentProg.startMs)
                tvEpgNow.text = getString(R.string.epg_now_prefix, "$timeStr ${currentProg.title}")
                tvEpgNow.visibility = View.VISIBLE
                val duration = (currentProg.endMs - currentProg.startMs).coerceAtLeast(1L)
                val elapsed = (nowMs - currentProg.startMs).coerceIn(0L, duration)
                pbEpgProgress.progress = ((elapsed * 100L) / duration).toInt()
                pbEpgProgress.visibility = View.VISIBLE
            } else {
                tvEpgNow.visibility = View.GONE
                pbEpgProgress.visibility = View.GONE
            }
            if (nextProg != null) {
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
            keepScrimVisible = isDvrVisible || isAvSyncVisible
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
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    companion object {
        private const val PLAYLIST_URL =
            "https://raw.githubusercontent.com/gmepar/CurlyPlay/main/channels.json"
        private const val DEFAULT_USER_AGENT = "CurlyPlay/2.7 (Android TV; ExoPlayer)"
        private const val REQ_WRITE_EXTERNAL_STORAGE = 2001

        private const val HTTP_CONNECT_TIMEOUT_MS = 6_000
        private const val HTTP_READ_TIMEOUT_MS = 8_000

        private const val MAX_RETRIES = 3
        private const val RETRY_DELAY_MS = 3_000L
        private const val STALL_WATCHDOG_MS = 10_000L
        private const val INTRO_HARD_CAP_MS = 3_800L
        private const val ZAP_DEBOUNCE_MS = 450L
        private const val CATEGORY_FOCUS_DEBOUNCE_MS = 120L
        private const val BANNER_HIDE_DELAY_MS = 4_000L
        private const val DVR_HIDE_DELAY_MS = 5_000L
        private const val VOD_RESUME_PILL_MS = 4_500L
        private const val AMBIENT_SHIFT_INTERVAL_MS = 45_000L
        private const val SINGLE_ZERO_RECALL_MS = 600L
        private const val NUMBER_ENTRY_TIMEOUT_MS = 1_500L
        private const val BACK_EXIT_WINDOW_MS = 2_000L
        private const val MAX_CHANNEL_DIGITS = 3
        private const val LOW_INTERNET_MAX_BITRATE_BPS = 3_000_000

        private const val KEY_ALL = "__all__"
        private const val KEY_FAVORITES = "__favorites__"
        private const val KEY_RECENT = "__recent__"
        private const val KEY_CONTINUE_WATCHING = "__continue_watching__"
        private const val KEY_ON_NOW = "__on_now__"
        private const val KEY_GUIDE = "__guide__"
        private const val KEY_SEARCH = "__search__"
        private const val KEY_CATEGORY_PREFIX = "cat:"
    }
}
