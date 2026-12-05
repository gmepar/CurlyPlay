package com.mytv.hyundai

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytv.hyundai.data.EpgManager
import com.mytv.hyundai.data.LogoLoader
import com.mytv.hyundai.data.PlaylistRepository
import com.mytv.hyundai.data.PreferencesManager
import com.mytv.hyundai.data.UpdateManager
import com.mytv.hyundai.model.CategoryItem
import com.mytv.hyundai.model.CategoryType
import com.mytv.hyundai.model.Channel
import com.mytv.hyundai.remote.WebRemoteServer
import com.mytv.hyundai.ui.CategoryAdapter
import com.mytv.hyundai.ui.ChannelAdapter
import com.mytv.hyundai.ui.CurlyPlayIntroView
import com.mytv.hyundai.ui.MenuDialogs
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
    private lateinit var bufferingProgress: ProgressBar
    private lateinit var ambientOverlay: FrameLayout
    private lateinit var ambientContent: LinearLayout
    private lateinit var tvAmbientClock: TextView
    private lateinit var tvAmbientChannel: TextView
    private lateinit var tvStatsOverlay: TextView

    private lateinit var drawerContainer: LinearLayout
    private lateinit var rvCategories: RecyclerView
    private lateinit var rvChannels: RecyclerView
    private lateinit var tvCategoryHeader: TextView
    private lateinit var tvEmptyChannels: TextView

    private lateinit var channelBanner: LinearLayout
    private lateinit var bannerChannelHeader: LinearLayout
    private lateinit var bannerMetaRow: LinearLayout
    private lateinit var tvBannerNumber: TextView
    private lateinit var tvBannerName: TextView
    private lateinit var ivBannerFavorite: ImageView
    private lateinit var tvBannerClock: TextView
    private lateinit var tvBannerCategory: TextView
    private lateinit var tvBannerResolution: TextView
    private lateinit var tvBannerAudio: TextView
    private lateinit var epgContainer: LinearLayout
    private lateinit var tvEpgNow: TextView
    private lateinit var pbEpgProgress: ProgressBar
    private lateinit var tvEpgNext: TextView
    private lateinit var tvBannerMessage: TextView

    private lateinit var dvrOverlay: LinearLayout
    private lateinit var tvDvrChannel: TextView
    private lateinit var tvDvrStatus: TextView
    private lateinit var dvrSeekRow: LinearLayout
    private lateinit var pbDvrSeek: ProgressBar
    private lateinit var tvDvrTime: TextView
    private lateinit var btnDvrRew60: LinearLayout
    private lateinit var btnDvrRew10: LinearLayout
    private lateinit var btnDvrPlayPause: LinearLayout
    private lateinit var ivDvrPlayPause: ImageView
    private lateinit var tvDvrPlayPause: TextView
    private lateinit var btnDvrFwd10: LinearLayout
    private lateinit var btnDvrLive: LinearLayout

    private lateinit var tvNumberEntry: TextView
    private lateinit var introOverlay: CurlyPlayIntroView

    private lateinit var preferencesManager: PreferencesManager
    private lateinit var logoLoader: LogoLoader
    private lateinit var updateManager: UpdateManager
    private lateinit var audioManager: AudioManager
    private lateinit var connectivityManager: ConnectivityManager
    private val playlistRepository = PlaylistRepository()
    private val epgManager = EpgManager()
    private var webRemoteServer: WebRemoteServer? = null
    private var introMediaPlayer: MediaPlayer? = null
    private var networkCallbackRegistered: Boolean = false
    private var isNetworkLost: Boolean = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val backgroundExecutor: ExecutorService = Executors.newFixedThreadPool(2)

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var exoPlayer: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    private var rawAllChannels: List<Channel> = emptyList()
    private var visibleChannels: List<Channel> = emptyList()
    private var categories: List<CategoryItem> = emptyList()
    private var activeCategoryKey: String = KEY_ALL
    private var browsingCategoryKey: String = KEY_ALL
    private var currentPlaybackList: List<Channel> = emptyList()
    private var browsingChannels: List<Channel> = emptyList()

    private var currentChannel: Channel? = null
    private var previousChannel: Channel? = null
    private var currentStreamUrlIndex: Int = 0
    private var activeStreamUrl: String = ""
    private var isArchiveMode: Boolean = false
    private var archiveTitle: String? = null

    private var currentResolutionBadge: String? = null
    private var currentAudioBadge: String? = null
    private var lastNaturalAspectRatio: Float = 16f / 9f

    private var retryCount: Int = 0
    private var isRetryPending: Boolean = false
    private var stallReconnectAttempted: Boolean = false
    private var hasTerminalPlaybackError: Boolean = false
    private var isIntroVisible: Boolean = false
    private var isIntroDismissing: Boolean = false
    private var introCoreFinished: Boolean = false
    private var introContentReady: Boolean = false
    private var isDrawerOpen: Boolean = false
    private var isDvrVisible: Boolean = false
    private var isAmbientMode: Boolean = false
    private var ambientShiftStep: Int = 0
    private var isLoadingPlaylist: Boolean = false
    private var wasPausedByLifecycle: Boolean = false
    private var lastBackPressTime: Long = 0L
    private var suppressNextKeyUpCode: Int = KeyEvent.KEYCODE_UNKNOWN

    private val numberBuffer = StringBuilder()

    private val hideBannerRunnable = Runnable {
        channelBanner.visibility = View.GONE
    }

    private val hideDvrRunnable = Runnable {
        if (exoPlayer?.isPlaying == true) {
            hideDvrOverlay()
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
                updateAmbientClockAndShift()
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
        if (!isFinishing && !isDestroyed && !wasPausedByLifecycle) {
            prepareAndPlay(channel, currentStreamUrlIndex)
        }
    }

    private val stallWatchdogRunnable = Runnable {
        if (isFinishing || isDestroyed || wasPausedByLifecycle) return@Runnable
        val player = exoPlayer ?: return@Runnable
        val channel = currentChannel ?: return@Runnable
        if (player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady) return@Runnable

        if (isArchiveMode) {
            isArchiveMode = false
            archiveTitle = null
            prepareAndPlay(channel, 0)
            return@Runnable
        }

        if (!stallReconnectAttempted) {
            stallReconnectAttempted = true
            prepareAndPlay(channel, currentStreamUrlIndex)
        } else {
            stallReconnectAttempted = false
            val urls = channel.allStreamUrls()
            if (currentStreamUrlIndex + 1 < urls.size) {
                currentStreamUrlIndex++
                retryCount = 0
                prepareAndPlay(channel, currentStreamUrlIndex)
            } else {
                handlePlaybackFailure()
            }
        }
    }

    private val introHardCapRunnable = Runnable {
        dismissIntroOverlay(force = true)
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            isNetworkLost = true
            mainHandler.post {
                if (!isFinishing && !isDestroyed && !isIntroVisible) {
                    showBannerMessage(
                        message = getString(R.string.msg_network_lost),
                        isError = true,
                        autoHideMs = 3_500L
                    )
                }
            }
        }

        override fun onAvailable(network: Network) {
            if (!isNetworkLost) return
            isNetworkLost = false
            mainHandler.post {
                if (isFinishing || isDestroyed || wasPausedByLifecycle) return@post
                if (!isIntroVisible) {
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
                        prepareAndPlay(ch, currentStreamUrlIndex)
                    }
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (!isIntroVisible) {
                        bufferingProgress.visibility = View.VISIBLE
                    }
                    updateKeepScreenOn(true)
                    scheduleStallWatchdog()
                }
                Player.STATE_READY -> {
                    cancelStallWatchdog()
                    bufferingProgress.visibility = View.GONE
                    retryCount = 0
                    isRetryPending = false
                    stallReconnectAttempted = false
                    hasTerminalPlaybackError = false
                    updateKeepScreenOn(exoPlayer?.playWhenReady == true)
                    markIntroContentReady()
                    if (isDvrVisible) updateDvrUi()
                }
                Player.STATE_ENDED -> {
                    cancelStallWatchdog()
                    bufferingProgress.visibility = View.GONE
                    updateKeepScreenOn(false)
                    if (isArchiveMode) {
                        returnToLive()
                    }
                }
                Player.STATE_IDLE -> {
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
            attachAudioBoost(audioSessionId)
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
            root.put("isPlaying", exoPlayer?.isPlaying == true)
            root.put("audioOnly", isAmbientMode)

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
            return root
        }

        override fun onRemoteCommand(action: String) {
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                when (action) {
                    "ch_up" -> {
                        exitAmbientModeIfActive()
                        switchChannel(delta = 1)
                    }
                    "ch_down" -> {
                        exitAmbientModeIfActive()
                        switchChannel(delta = -1)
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
                playChannel(target, recordPrevious = true, showBanner = true)
            }
            return true
        }

        override fun onAddCustomChannel(
            name: String,
            category: String,
            url: String,
            referer: String?
        ): Boolean {
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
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
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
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
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        preferencesManager = PreferencesManager(this)
        logoLoader = LogoLoader(this)
        updateManager = UpdateManager(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        bindViews()
        setupDrawerLists()
        setupDvrControls()
        setupBackHandling()
        hideSystemBars()
        applyNightDimmer(preferencesManager.getNightDimmerPercent())
        applyStatsVisibility(preferencesManager.isStatsEnabled())
        initializePlayer()
        registerNetworkRecoveryCallback()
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
            if (channel != null && player != null && !hasTerminalPlaybackError) {
                if (player.playbackState == Player.STATE_IDLE) {
                    prepareAndPlay(channel, currentStreamUrlIndex)
                } else {
                    player.playWhenReady = true
                    player.play()
                }
                updateKeepScreenOn(true)
            }
        }
        if (preferencesManager.isStatsEnabled()) {
            mainHandler.removeCallbacks(statsTickRunnable)
            mainHandler.post(statsTickRunnable)
        }
    }

    override fun onPause() {
        super.onPause()
        wasPausedByLifecycle = true
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        mainHandler.removeCallbacks(stallWatchdogRunnable)
        mainHandler.removeCallbacks(statsTickRunnable)
        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        releaseIntroSound()
        isRetryPending = false
        exoPlayer?.let { player ->
            player.playWhenReady = false
            player.pause()
        }
        updateKeepScreenOn(false)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        unregisterNetworkRecoveryCallback()
        releaseIntroSound()
        introOverlay.stopAnimations()
        webRemoteServer?.stop()
        webRemoteServer = null
        releaseAudioBoost()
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
        bufferingProgress = findViewById(R.id.bufferingProgress)
        ambientOverlay = findViewById(R.id.ambientOverlay)
        ambientContent = findViewById(R.id.ambientContent)
        tvAmbientClock = findViewById(R.id.tvAmbientClock)
        tvAmbientChannel = findViewById(R.id.tvAmbientChannel)
        tvStatsOverlay = findViewById(R.id.tvStatsOverlay)

        drawerContainer = findViewById(R.id.drawerContainer)
        rvCategories = findViewById(R.id.rvCategories)
        rvChannels = findViewById(R.id.rvChannels)
        tvCategoryHeader = findViewById(R.id.tvCategoryHeader)
        tvEmptyChannels = findViewById(R.id.tvEmptyChannels)

        channelBanner = findViewById(R.id.channelBanner)
        bannerChannelHeader = findViewById(R.id.bannerChannelHeader)
        bannerMetaRow = findViewById(R.id.bannerMetaRow)
        tvBannerNumber = findViewById(R.id.tvBannerNumber)
        tvBannerName = findViewById(R.id.tvBannerName)
        ivBannerFavorite = findViewById(R.id.ivBannerFavorite)
        tvBannerClock = findViewById(R.id.tvBannerClock)
        tvBannerCategory = findViewById(R.id.tvBannerCategory)
        tvBannerResolution = findViewById(R.id.tvBannerResolution)
        tvBannerAudio = findViewById(R.id.tvBannerAudio)
        epgContainer = findViewById(R.id.epgContainer)
        tvEpgNow = findViewById(R.id.tvEpgNow)
        pbEpgProgress = findViewById(R.id.pbEpgProgress)
        tvEpgNext = findViewById(R.id.tvEpgNext)
        tvBannerMessage = findViewById(R.id.tvBannerMessage)

        dvrOverlay = findViewById(R.id.dvrOverlay)
        tvDvrChannel = findViewById(R.id.tvDvrChannel)
        tvDvrStatus = findViewById(R.id.tvDvrStatus)
        dvrSeekRow = findViewById(R.id.dvrSeekRow)
        pbDvrSeek = findViewById(R.id.pbDvrSeek)
        tvDvrTime = findViewById(R.id.tvDvrTime)
        btnDvrRew60 = findViewById(R.id.btnDvrRew60)
        btnDvrRew10 = findViewById(R.id.btnDvrRew10)
        btnDvrPlayPause = findViewById(R.id.btnDvrPlayPause)
        ivDvrPlayPause = findViewById(R.id.ivDvrPlayPause)
        tvDvrPlayPause = findViewById(R.id.tvDvrPlayPause)
        btnDvrFwd10 = findViewById(R.id.btnDvrFwd10)
        btnDvrLive = findViewById(R.id.btnDvrLive)

        tvNumberEntry = findViewById(R.id.tvNumberEntry)
        introOverlay = findViewById(R.id.introOverlay)
    }

    private fun setupDrawerLists() {
        categoryAdapter = CategoryAdapter(
            onCategoryFocused = { item ->
                if (!isActionCategory(item.type) && browsingCategoryKey != item.key) {
                    selectBrowsingCategory(item.key)
                }
            },
            onCategoryClicked = { item ->
                when (item.type) {
                    CategoryType.SEARCH -> openSearchDialog()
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
            onChannelClick = { channel, _ ->
                activeCategoryKey = browsingCategoryKey
                currentPlaybackList = getChannelsForCategory(activeCategoryKey)
                    .ifEmpty { visibleChannels }
                closeDrawer()
                playChannel(channel, recordPrevious = true, showBanner = true)
            },
            onChannelLongClick = { channel, position ->
                showChannelContextMenu(channel, position)
            }
        )

        rvCategories.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = categoryAdapter
            itemAnimator = null
            setHasFixedSize(true)
        }

        rvChannels.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = channelAdapter
            itemAnimator = null
            setHasFixedSize(true)
        }
    }

    private fun setupDvrControls() {
        btnDvrRew60.setOnClickListener {
            seekRelativeMs(-60_000L)
            scheduleDvrAutoHide()
        }
        btnDvrRew10.setOnClickListener {
            seekRelativeMs(-10_000L)
            scheduleDvrAutoHide()
        }
        btnDvrPlayPause.setOnClickListener {
            togglePlayPause(showBar = true)
        }
        btnDvrFwd10.setOnClickListener {
            seekRelativeMs(10_000L)
            scheduleDvrAutoHide()
        }
        btnDvrLive.setOnClickListener {
            returnToLive()
            scheduleDvrAutoHide()
        }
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
        val renderersFactory = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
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
            attachAudioBoost(sessionId)
        }

        applyAspectRatioMode(preferencesManager.getAspectRatioMode())
    }

    private fun scheduleStallWatchdog() {
        mainHandler.removeCallbacks(stallWatchdogRunnable)
        if (exoPlayer?.playWhenReady == true && !wasPausedByLifecycle) {
            mainHandler.postDelayed(stallWatchdogRunnable, STALL_WATCHDOG_MS)
        }
    }

    private fun cancelStallWatchdog() {
        mainHandler.removeCallbacks(stallWatchdogRunnable)
    }

    private fun registerNetworkRecoveryCallback() {
        if (networkCallbackRegistered) return
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
            networkCallbackRegistered = true
        } catch (_: Exception) {
            networkCallbackRegistered = false
        }
    }

    private fun unregisterNetworkRecoveryCallback() {
        if (!networkCallbackRegistered) return
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
            // Ignore if already unregistered
        }
        networkCallbackRegistered = false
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
        releaseAudioBoost()
        exoPlayer?.removeListener(playerListener)
        playerView.player = null
        exoPlayer?.release()
        exoPlayer = null
        trackSelector = null
    }

    private fun attachAudioBoost(audioSessionId: Int) {
        releaseAudioBoost()
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == 0) return
        val boostDb = preferencesManager.getAudioBoostDb()
        if (boostDb <= 0) return
        try {
            val enhancer = LoudnessEnhancer(audioSessionId)
            enhancer.setTargetGain(boostDb * 100)
            enhancer.enabled = true
            loudnessEnhancer = enhancer
        } catch (_: Exception) {
            releaseAudioBoost()
        }
    }

    private fun applyAudioBoostDb(db: Int) {
        preferencesManager.setAudioBoostDb(db)
        if (db <= 0) {
            releaseAudioBoost()
            return
        }
        val existing = loudnessEnhancer
        if (existing != null) {
            try {
                existing.setTargetGain(db * 100)
                existing.enabled = true
                return
            } catch (_: Exception) {
                releaseAudioBoost()
            }
        }
        val sessionId = exoPlayer?.audioSessionId ?: currentAudioSessionId
        if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId != 0) {
            attachAudioBoost(sessionId)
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
        closeDrawer()
        hideDvrOverlay()
        hideBannerImmediate()
        isAmbientMode = true
        ambientShiftStep = 0
        ambientOverlay.visibility = View.VISIBLE
        tvAmbientChannel.text = currentChannel?.name ?: getString(R.string.app_name)
        updateAmbientClockAndShift()
        mainHandler.removeCallbacks(ambientShiftRunnable)
        mainHandler.postDelayed(ambientShiftRunnable, AMBIENT_SHIFT_INTERVAL_MS)
    }

    private fun exitAmbientModeIfActive(): Boolean {
        if (!isAmbientMode) return false
        isAmbientMode = false
        mainHandler.removeCallbacks(ambientShiftRunnable)
        ambientOverlay.visibility = View.GONE
        ambientContent.translationX = 0f
        ambientContent.translationY = 0f
        showChannelInfoBanner(errorMessage = null, autoHideMs = BANNER_HIDE_DELAY_MS)
        return true
    }

    private fun updateAmbientClockAndShift() {
        tvAmbientClock.text = formatClock(System.currentTimeMillis())
        tvAmbientChannel.text = currentChannel?.name ?: getString(R.string.app_name)

        // Gently shift position every 60s to prevent screen retention
        val offsets = arrayOf(
            0f to 0f,
            -70f to -45f,
            75f to -35f,
            60f to 45f,
            -65f to 40f
        )
        val (dx, dy) = offsets[ambientShiftStep % offsets.size]
        ambientShiftStep++
        val density = resources.displayMetrics.density
        ambientContent.translationX = dx * density
        ambientContent.translationY = dy * density
    }

    private fun showDvrOverlay(focusPlayPause: Boolean = true) {
        if (currentChannel == null) return
        closeDrawer()
        hideBannerImmediate()
        isDvrVisible = true
        dvrOverlay.visibility = View.VISIBLE
        updateDvrUi()

        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        mainHandler.postDelayed(dvrProgressTickRunnable, 500L)

        if (exoPlayer?.isPlaying == true) {
            scheduleDvrAutoHide()
        } else {
            mainHandler.removeCallbacks(hideDvrRunnable)
        }

        if (focusPlayPause) {
            btnDvrPlayPause.post { btnDvrPlayPause.requestFocus() }
        }
    }

    private fun hideDvrOverlay() {
        if (!isDvrVisible) return
        isDvrVisible = false
        mainHandler.removeCallbacks(hideDvrRunnable)
        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        dvrOverlay.visibility = View.GONE
        currentFocus?.clearFocus()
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

        val isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        tvDvrPlayPause.text = if (isPlaying) getString(R.string.dvr_pause) else getString(R.string.dvr_play)
        ivDvrPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)

        val seekable = player.isCurrentMediaItemSeekable
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val position = player.currentPosition.coerceAtLeast(0L)

        if (seekable && duration > 0L) {
            dvrSeekRow.visibility = View.VISIBLE
            val progress = ((position * 1000L) / duration).toInt().coerceIn(0, 1000)
            pbDvrSeek.progress = progress

            if (isArchiveMode) {
                tvDvrStatus.text = getString(R.string.dvr_archive_badge)
                tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_blue))
                tvDvrTime.text = "${formatDurationMs(position)} / ${formatDurationMs(duration)}"
            } else {
                val behindMs = (duration - position).coerceAtLeast(0L)
                if (behindMs <= 5_000L) {
                    tvDvrStatus.text = getString(R.string.dvr_live)
                    tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.live_red))
                    tvDvrTime.text = "LIVE"
                } else {
                    tvDvrStatus.text = "-${formatDurationMs(behindMs)}"
                    tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                    tvDvrTime.text = "-${formatDurationMs(behindMs)} / LIVE"
                }
            }
        } else {
            dvrSeekRow.visibility = View.GONE
            tvDvrStatus.text = if (isArchiveMode) {
                getString(R.string.dvr_archive_badge)
            } else {
                getString(R.string.dvr_live_only)
            }
            tvDvrStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        }
    }

    private fun togglePlayPause(showBar: Boolean) {
        val player = exoPlayer ?: return
        if (player.isPlaying || player.playWhenReady) {
            player.playWhenReady = false
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                currentChannel?.let { prepareAndPlay(it, currentStreamUrlIndex) }
            } else {
                player.playWhenReady = true
                player.play()
            }
        }
        if (showBar) {
            showDvrOverlay(focusPlayPause = !isDvrVisible)
        }
    }

    private fun seekRelativeMs(deltaMs: Long) {
        val player = exoPlayer ?: return
        if (!player.isCurrentMediaItemSeekable) {
            showDvrOverlay(focusPlayPause = false)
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
        player.seekTo(target)
        showDvrOverlay(focusPlayPause = false)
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
        val builder = selector.buildUponParameters()
        if (maxHeight > 0) {
            builder.setMaxVideoSize(Int.MAX_VALUE, maxHeight)
        } else {
            builder.clearVideoSizeConstraints()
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
        val wasFocusOnRefresh = wasFocusInCategories &&
            focusedAdapterPosition(rvCategories) == categoryAdapter.indexOfKey(KEY_REFRESH)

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
                if (!isFinishing && !isDestroyed && channelBanner.visibility == View.VISIBLE) {
                    refreshLiveBannerMetadata()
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
        visibleChannels = rawAllChannels.filter { ch ->
            !hiddenUrls.contains(ch.url) && !hiddenCats.contains(ch.category)
        }

        val list = ArrayList<CategoryItem>()
        list.add(CategoryItem(KEY_ALL, getString(R.string.category_all), CategoryType.ALL))
        list.add(CategoryItem(KEY_FAVORITES, getString(R.string.category_favorites), CategoryType.FAVORITES))
        list.add(CategoryItem(KEY_RECENT, getString(R.string.category_recent), CategoryType.RECENT))

        val seenCategories = LinkedHashSet<String>()
        for (channel in visibleChannels) {
            if (channel.category.isNotBlank() && seenCategories.add(channel.category)) {
                list.add(
                    CategoryItem(
                        key = "$KEY_CATEGORY_PREFIX${channel.category}",
                        title = channel.category,
                        type = CategoryType.CATEGORY
                    )
                )
            }
        }

        list.add(CategoryItem(KEY_SEARCH, getString(R.string.action_search), CategoryType.SEARCH))
        list.add(CategoryItem(KEY_REFRESH, getString(R.string.action_refresh), CategoryType.REFRESH))
        list.add(CategoryItem(KEY_SETTINGS, getString(R.string.action_settings), CategoryType.SETTINGS))

        categories = list

        if (categories.none { it.key == activeCategoryKey && !isActionCategory(it.type) }) {
            activeCategoryKey = KEY_ALL
        }
        if (categories.none { it.key == browsingCategoryKey && !isActionCategory(it.type) }) {
            browsingCategoryKey = KEY_ALL
        }

        categoryAdapter.submitList(categories, browsingCategoryKey)
    }

    private fun isActionCategory(type: CategoryType): Boolean =
        type == CategoryType.SEARCH || type == CategoryType.REFRESH || type == CategoryType.SETTINGS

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
                val refreshIdx = categoryAdapter.indexOfKey(KEY_REFRESH).coerceAtLeast(0)
                focusRecyclerViewPosition(rvCategories, refreshIdx)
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
                visibleChannels.filter { favs.contains(it.url) }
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
            categoryKey.startsWith(KEY_CATEGORY_PREFIX) -> {
                val catName = categoryKey.removePrefix(KEY_CATEGORY_PREFIX)
                visibleChannels.filter { it.category == catName }
            }
            else -> visibleChannels
        }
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
        tvCategoryHeader.text = "$catTitle · ${browsingChannels.size}"

        channelAdapter.submitList(
            newChannels = browsingChannels,
            currentPlayingUrl = currentChannel?.url,
            favorites = preferencesManager.getFavoriteUrls()
        )

        if (browsingChannels.isEmpty()) {
            tvEmptyChannels.text = when (categoryKey) {
                KEY_FAVORITES -> getString(R.string.empty_favorites)
                KEY_RECENT -> getString(R.string.empty_recent)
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
        if (recordPrevious) {
            val previous = currentChannel
            if (previous != null && previous.url != channel.url) {
                previousChannel = previous
            }
        }

        currentChannel = channel
        currentStreamUrlIndex = 0
        stallReconnectAttempted = false
        isArchiveMode = false
        archiveTitle = null
        currentResolutionBadge = null
        currentAudioBadge = null
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)

        preferencesManager.saveLastChannelUrl(channel.url)
        preferencesManager.recordRecentChannel(channel.url)
        channelAdapter.setPlayingUrl(channel.url)

        if (isAmbientMode) {
            tvAmbientChannel.text = channel.name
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

    private fun playArchiveStream(channel: Channel, archiveUrl: String, programTitle: String) {
        currentChannel = channel
        isArchiveMode = true
        archiveTitle = programTitle
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)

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
            if (isHls && !isArchiveMode) {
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

        if (isArchiveMode) {
            isArchiveMode = false
            archiveTitle = null
            prepareAndPlay(channel, 0)
            showBannerMessage(
                message = getString(R.string.msg_playback_error),
                isError = true,
                autoHideMs = BANNER_HIDE_DELAY_MS
            )
            return
        }

        if (retryCount < MAX_RETRIES) {
            retryCount++
            isRetryPending = true
            bufferingProgress.visibility = View.VISIBLE
            mainHandler.postDelayed(retryPlaybackRunnable, RETRY_DELAY_MS)
            return
        }

        val allUrls = channel.allStreamUrls()
        if (currentStreamUrlIndex + 1 < allUrls.size) {
            currentStreamUrlIndex++
            retryCount = 0
            isRetryPending = false
            prepareAndPlay(channel, currentStreamUrlIndex)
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

    private fun switchChannel(delta: Int) {
        val list = currentPlaybackList.ifEmpty { visibleChannels }
        if (list.isEmpty()) return

        val currentIdx = list.indexOfFirst { it.url == currentChannel?.url }
        val nextIdx = if (currentIdx < 0) {
            0
        } else {
            (currentIdx + delta + list.size) % list.size
        }

        playChannel(list[nextIdx], recordPrevious = true, showBanner = true)
    }

    private fun recallPreviousChannel() {
        val target = previousChannel ?: return
        if (target.url == currentChannel?.url) return
        playChannel(target, recordPrevious = true, showBanner = true)
    }

    private fun showChannelContextMenu(channel: Channel, position: Int) {
        val isFav = preferencesManager.isFavorite(channel.url)
        val favLabel = if (isFav) {
            getString(R.string.ctx_remove_favorite)
        } else {
            getString(R.string.ctx_add_favorite)
        }

        MenuDialogs.showListMenu(
            activity = this,
            title = channel.name,
            options = listOf(
                MenuDialogs.MenuOption(
                    title = favLabel,
                    iconRes = if (isFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                    onClick = { toggleChannelFavorite(channel, position) }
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
                            if (currentChannel?.url == channel.url) {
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
            options = options,
            initialFocusIndex = currentIndex
        )
    }

    private fun toggleChannelFavorite(channel: Channel, position: Int) {
        val nowFavorite = preferencesManager.toggleFavorite(channel.url)
        val updatedFavorites = preferencesManager.getFavoriteUrls()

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
            playingUrl = currentChannel?.url,
            favoriteUrls = preferencesManager.getFavoriteUrls(),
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
        val boostDb = preferencesManager.getAudioBoostDb()
        val boostLabel = if (boostDb > 0) "+$boostDb dB" else getString(R.string.boost_off)
        val dimmerPct = preferencesManager.getNightDimmerPercent()
        val dimmerLabel = if (dimmerPct > 0) "$dimmerPct%" else getString(R.string.dimmer_off)
        val bufferLabel = bufferModeLabel(preferencesManager.getBufferMode())
        val statsLabel = if (preferencesManager.isStatsEnabled()) {
            getString(R.string.state_on)
        } else {
            getString(R.string.state_off)
        }
        val webRemoteLabel = if (preferencesManager.isWebRemoteEnabled()) {
            WebRemoteServer.getLocalIpAddress()?.let { "$it:${WebRemoteServer.DEFAULT_PORT}" }
                ?: getString(R.string.state_on)
        } else {
            getString(R.string.state_off)
        }
        val bootLabel = if (preferencesManager.isLaunchOnBootEnabled()) {
            getString(R.string.state_on)
        } else {
            getString(R.string.state_off)
        }
        val introLabel = if (preferencesManager.isIntroEnabled()) {
            getString(R.string.state_on)
        } else {
            getString(R.string.state_off)
        }
        val hiddenCatCount = preferencesManager.getHiddenCategories().size
        val m3uCount = preferencesManager.getCustomM3uUrls().size
        val hiddenCount = preferencesManager.getHiddenChannelUrls().size

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_title),
            titleIconRes = R.drawable.ic_settings,
            footerText = getString(R.string.settings_footer_credit, BuildConfig.VERSION_NAME),
            options = listOf(
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_dvr_controls),
                    iconRes = R.drawable.ic_play,
                    onClick = { showDvrOverlay(focusPlayPause = true) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_epg_archive),
                    iconRes = R.drawable.ic_archive,
                    onClick = { openEpgArchiveDialog(currentChannel) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_audio_only),
                    iconRes = R.drawable.ic_moon,
                    onClick = { enterAmbientMode() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_web_remote),
                    value = webRemoteLabel,
                    iconRes = R.drawable.ic_phone,
                    onClick = { openQrRemoteDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_aspect_ratio),
                    value = aspectLabel,
                    iconRes = R.drawable.ic_aspect,
                    onClick = { openAspectRatioDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_quality),
                    value = qualityLabel,
                    iconRes = R.drawable.ic_quality,
                    onClick = { openVideoQualityDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_audio_subtitles),
                    value = currentAudioBadge,
                    iconRes = R.drawable.ic_subtitles,
                    onClick = { openTracksDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_audio_boost),
                    value = boostLabel,
                    iconRes = R.drawable.ic_volume,
                    onClick = { openAudioBoostDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_night_dimmer),
                    value = dimmerLabel,
                    iconRes = R.drawable.ic_moon,
                    onClick = { openNightDimmerDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_buffer_mode),
                    value = bufferLabel,
                    iconRes = R.drawable.ic_buffer,
                    onClick = { openBufferModeDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_hide_categories),
                    value = if (hiddenCatCount > 0) hiddenCatCount.toString() else null,
                    iconRes = R.drawable.ic_eye_off,
                    onClick = { openHideCategoriesDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_stats),
                    value = statsLabel,
                    iconRes = R.drawable.ic_stats,
                    onClick = {
                        val next = !preferencesManager.isStatsEnabled()
                        preferencesManager.setStatsEnabled(next)
                        applyStatsVisibility(next)
                        openSettingsDialog(initialFocusIndex = 11)
                    }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_launch_on_boot),
                    value = bootLabel,
                    iconRes = R.drawable.ic_power,
                    onClick = {
                        val next = !preferencesManager.isLaunchOnBootEnabled()
                        preferencesManager.setLaunchOnBootEnabled(next)
                        openSettingsDialog(initialFocusIndex = 12)
                    }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_intro),
                    value = introLabel,
                    iconRes = R.drawable.ic_play,
                    onClick = {
                        val next = !preferencesManager.isIntroEnabled()
                        preferencesManager.setIntroEnabled(next)
                        openSettingsDialog(initialFocusIndex = 13)
                    }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_manage_m3u),
                    value = if (m3uCount > 0) m3uCount.toString() else null,
                    iconRes = R.drawable.ic_playlist,
                    onClick = { openM3uManagerDialog() }
                ),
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
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_check_update),
                    value = "v${BuildConfig.VERSION_NAME}",
                    iconRes = R.drawable.ic_update,
                    onClick = { checkAppUpdate(manual = true) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_credits),
                    iconRes = R.drawable.ic_info,
                    onClick = { MenuDialogs.showCreditsDialog(this) }
                )
            ),
            initialFocusIndex = initialFocusIndex
        )
    }

    private fun openQrRemoteDialog() {
        MenuDialogs.showQrRemoteDialog(
            activity = this,
            isEnabled = preferencesManager.isWebRemoteEnabled(),
            sessionToken = webRemoteServer?.sessionToken,
            sessionPin = webRemoteServer?.sessionPin,
            onToggleEnabled = { enabled ->
                preferencesManager.setWebRemoteEnabled(enabled)
                syncWebRemoteServer()
            }
        )
    }

    private fun openAudioBoostDialog() {
        val current = preferencesManager.getAudioBoostDb()
        val choices = listOf(
            0 to getString(R.string.boost_off),
            3 to "+3 dB",
            6 to "+6 dB",
            9 to "+9 dB"
        )
        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_audio_boost),
            options = choices.map { (db, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    isSelected = db == current,
                    onClick = {
                        applyAudioBoostDb(db)
                        showBannerMessage(
                            message = "${getString(R.string.settings_audio_boost)}: $label",
                            isError = false,
                            autoHideMs = 2_500L
                        )
                    }
                )
            }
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
            options = choices.map { (pct, label) ->
                MenuDialogs.MenuOption(
                    title = label,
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
            val isHidden = hidden.contains(catName)
            MenuDialogs.MenuOption(
                title = catName,
                value = if (isHidden) getString(R.string.state_off) else getString(R.string.state_on),
                iconRes = if (isHidden) R.drawable.ic_eye_off else R.drawable.ic_check,
                isSelected = !isHidden,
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
            options = modes.map { (mode, label) ->
                MenuDialogs.MenuOption(
                    title = label,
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
            options = qualities.map { (height, label) ->
                MenuDialogs.MenuOption(
                    title = label,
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
            options = modes.map { (mode, label) ->
                MenuDialogs.MenuOption(
                    title = label,
                    isSelected = mode == current,
                    onClick = {
                        if (mode != current) {
                            preferencesManager.setBufferMode(mode)
                            initializePlayer()
                            currentChannel?.let { prepareAndPlay(it, currentStreamUrlIndex) }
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
                options.add(
                    MenuDialogs.MenuOption(
                        title = title,
                        isSelected = group.isTrackSelected(i),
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

        options.add(
            MenuDialogs.MenuOption(
                title = getString(R.string.subtitles_off),
                isSelected = textDisabled || !anyTextSelected,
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
                    MenuDialogs.showM3uInputDialog(this) { url ->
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
            options = options
        )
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

    private fun openDrawer() {
        if (isDrawerOpen) return
        hideDvrOverlay()
        clearNumberEntry()
        hideBannerImmediate()
        lastBackPressTime = 0L

        val initialCatKey = if (
            currentChannel != null &&
            getChannelsForCategory(activeCategoryKey).any { it.url == currentChannel?.url }
        ) {
            activeCategoryKey
        } else {
            KEY_ALL
        }

        browsingCategoryKey = initialCatKey
        categoryAdapter.submitList(categories, browsingCategoryKey)
        updateBrowsingChannels(browsingCategoryKey)

        drawerContainer.visibility = View.VISIBLE
        isDrawerOpen = true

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
        isDrawerOpen = false
        lastBackPressTime = 0L
        drawerContainer.visibility = View.GONE
        currentFocus?.clearFocus()
    }

    private fun moveFocusToChannelsColumn() {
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

        val lm = recyclerView.layoutManager as? LinearLayoutManager
        val offset = (recyclerView.height / 3).coerceAtLeast(0)
        if (lm != null && offset > 0) {
            lm.scrollToPositionWithOffset(targetPos, offset)
        } else {
            recyclerView.scrollToPosition(targetPos)
        }

        recyclerView.post {
            val holder = recyclerView.findViewHolderForAdapterPosition(targetPos)
            if (holder != null) {
                holder.itemView.requestFocus()
            } else {
                recyclerView.scrollToPosition(targetPos)
                recyclerView.post {
                    recyclerView.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                }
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

        // Global media keys toggle/operate the Timeshift/DVR overlay bar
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
                        showDvrOverlay(focusPlayPause = true)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (event.repeatCount == 0) {
                        exoPlayer?.let { p ->
                            p.playWhenReady = true
                            p.play()
                        }
                        showDvrOverlay(focusPlayPause = true)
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

        // DVR bar open: allow D-pad Left/Right/OK inside DVR buttons, reset auto-hide timer
        if (isDvrVisible) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                scheduleDvrAutoHide()
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    return true
                }
            }
            return super.dispatchKeyEvent(event)
        }

        if (isDrawerOpen) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (isFocusInside(rvCategories)) {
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
                        if (isFocusInside(rvCategories)) {
                            if (focusedAdapterPosition(rvCategories) == 0) return true
                        } else if (isFocusInside(rvChannels)) {
                            if (focusedAdapterPosition(rvChannels) == 0) return true
                        } else {
                            restoreDrawerFocus()
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (isFocusInside(rvCategories)) {
                            val last = (categoryAdapter.itemCount - 1).coerceAtLeast(0)
                            if (focusedAdapterPosition(rvCategories) >= last) return true
                        } else if (isFocusInside(rvChannels)) {
                            val last = (channelAdapter.itemCount - 1).coerceAtLeast(0)
                            if (focusedAdapterPosition(rvChannels) >= last) return true
                        } else {
                            restoreDrawerFocus()
                            return true
                        }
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
                    switchChannel(delta = 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_PAGE_DOWN -> {
                    clearNumberEntry()
                    switchChannel(delta = -1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.repeatCount == 0) {
                        suppressNextKeyUpCode = keyCode
                        if (numberBuffer.isNotEmpty()) {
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
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_SETTINGS -> {
                    if (event.repeatCount == 0) {
                        openSettingsDialog()
                    }
                    return true
                }
                KeyEvent.KEYCODE_INFO -> {
                    if (event.repeatCount == 0) {
                        showChannelInfoBanner(errorMessage = null, autoHideMs = BANNER_HIDE_DELAY_MS)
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

        if (isDvrVisible) {
            hideDvrOverlay()
            return
        }

        if (isDrawerOpen) {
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
        if (numberBuffer.length >= MAX_CHANNEL_DIGITS) {
            numberBuffer.clear()
        }
        numberBuffer.append(digit)
        tvNumberEntry.text = numberBuffer.toString()
        tvNumberEntry.visibility = View.VISIBLE

        mainHandler.removeCallbacks(commitNumberRunnable)
        mainHandler.postDelayed(commitNumberRunnable, NUMBER_ENTRY_TIMEOUT_MS)
    }

    private fun commitNumberEntry() {
        mainHandler.removeCallbacks(commitNumberRunnable)
        val raw = numberBuffer.toString()
        numberBuffer.clear()
        tvNumberEntry.visibility = View.GONE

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

    private fun showChannelInfoBanner(errorMessage: String?, autoHideMs: Long?) {
        val channel = currentChannel ?: return
        populateBannerChannelHeader(channel)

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
        if (channel != null && !isDrawerOpen && !isDvrVisible) {
            populateBannerChannelHeader(channel)
        } else {
            bannerChannelHeader.visibility = View.GONE
            bannerMetaRow.visibility = View.GONE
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

    private fun populateBannerChannelHeader(channel: Channel) {
        val list = currentPlaybackList.ifEmpty { visibleChannels }
        val number = (list.indexOfFirst { it.url == channel.url }.takeIf { it >= 0 }
            ?: visibleChannels.indexOfFirst { it.url == channel.url }.coerceAtLeast(0)) + 1

        bannerChannelHeader.visibility = View.VISIBLE
        bannerMetaRow.visibility = View.VISIBLE
        tvBannerNumber.text = number.toString()
        tvBannerName.text = channel.name
        tvBannerCategory.text = channel.category
        ivBannerFavorite.visibility =
            if (preferencesManager.isFavorite(channel.url)) View.VISIBLE else View.GONE

        refreshLiveBannerMetadata()
    }

    private fun refreshLiveBannerMetadata() {
        val channel = currentChannel ?: return
        tvBannerClock.text = formatClock(System.currentTimeMillis())

        if (!currentResolutionBadge.isNullOrEmpty()) {
            tvBannerResolution.text = currentResolutionBadge
            tvBannerResolution.visibility = View.VISIBLE
        } else {
            tvBannerResolution.visibility = View.GONE
        }

        if (!currentAudioBadge.isNullOrEmpty()) {
            tvBannerAudio.text = currentAudioBadge
            tvBannerAudio.visibility = View.VISIBLE
        } else {
            tvBannerAudio.visibility = View.GONE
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
        channelBanner.visibility = View.VISIBLE
        if (autoHideMs != null) {
            mainHandler.postDelayed(hideBannerRunnable, autoHideMs)
        }
    }

    private fun hideBannerImmediate() {
        mainHandler.removeCallbacks(hideBannerRunnable)
        channelBanner.visibility = View.GONE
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
            "https://raw.githubusercontent.com/gmepar/my_personal_tv/main/channels.json"
        private const val DEFAULT_USER_AGENT = "CurlyPlay/2.3 (Android TV; ExoPlayer)"

        private const val HTTP_CONNECT_TIMEOUT_MS = 6_000
        private const val HTTP_READ_TIMEOUT_MS = 8_000

        private const val MAX_RETRIES = 3
        private const val RETRY_DELAY_MS = 3_000L
        private const val STALL_WATCHDOG_MS = 10_000L
        private const val INTRO_HARD_CAP_MS = 3_800L
        private const val BANNER_HIDE_DELAY_MS = 4_000L
        private const val DVR_HIDE_DELAY_MS = 5_000L
        private const val AMBIENT_SHIFT_INTERVAL_MS = 60_000L
        private const val NUMBER_ENTRY_TIMEOUT_MS = 1_500L
        private const val BACK_EXIT_WINDOW_MS = 2_000L
        private const val MAX_CHANNEL_DIGITS = 3

        private const val KEY_ALL = "__all__"
        private const val KEY_FAVORITES = "__favorites__"
        private const val KEY_RECENT = "__recent__"
        private const val KEY_SEARCH = "__search__"
        private const val KEY_REFRESH = "__refresh__"
        private const val KEY_SETTINGS = "__settings__"
        private const val KEY_CATEGORY_PREFIX = "cat:"
    }
}
