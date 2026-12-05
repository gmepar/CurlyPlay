package com.mytv.hyundai

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
import com.mytv.hyundai.ui.CategoryAdapter
import com.mytv.hyundai.ui.ChannelAdapter
import com.mytv.hyundai.ui.MenuDialogs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {

    private lateinit var playerView: PlayerView
    private lateinit var bufferingProgress: ProgressBar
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
    private lateinit var tvBannerFavorite: TextView
    private lateinit var tvBannerClock: TextView
    private lateinit var tvBannerCategory: TextView
    private lateinit var tvBannerResolution: TextView
    private lateinit var tvBannerAudio: TextView
    private lateinit var epgContainer: LinearLayout
    private lateinit var tvEpgNow: TextView
    private lateinit var pbEpgProgress: ProgressBar
    private lateinit var tvEpgNext: TextView
    private lateinit var tvBannerMessage: TextView
    private lateinit var tvNumberEntry: TextView

    private lateinit var preferencesManager: PreferencesManager
    private lateinit var logoLoader: LogoLoader
    private lateinit var updateManager: UpdateManager
    private val playlistRepository = PlaylistRepository()
    private val epgManager = EpgManager()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val backgroundExecutor: ExecutorService = Executors.newFixedThreadPool(2)

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var exoPlayer: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null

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

    private var currentResolutionBadge: String? = null
    private var currentAudioBadge: String? = null
    private var lastNaturalAspectRatio: Float = 16f / 9f

    private var retryCount: Int = 0
    private var isRetryPending: Boolean = false
    private var hasTerminalPlaybackError: Boolean = false
    private var isDrawerOpen: Boolean = false
    private var isLoadingPlaylist: Boolean = false
    private var wasPausedByLifecycle: Boolean = false
    private var lastBackPressTime: Long = 0L
    private var suppressNextKeyUpCode: Int = KeyEvent.KEYCODE_UNKNOWN

    private val numberBuffer = StringBuilder()

    private val hideBannerRunnable = Runnable {
        channelBanner.visibility = View.GONE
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

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    bufferingProgress.visibility = View.VISIBLE
                    updateKeepScreenOn(true)
                }
                Player.STATE_READY -> {
                    bufferingProgress.visibility = View.GONE
                    retryCount = 0
                    isRetryPending = false
                    hasTerminalPlaybackError = false
                    updateKeepScreenOn(exoPlayer?.playWhenReady == true)
                }
                Player.STATE_ENDED -> {
                    bufferingProgress.visibility = View.GONE
                    updateKeepScreenOn(false)
                }
                Player.STATE_IDLE -> {
                    if (!isRetryPending) {
                        bufferingProgress.visibility = View.GONE
                    }
                    updateKeepScreenOn(false)
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val buffering = exoPlayer?.playbackState == Player.STATE_BUFFERING
            updateKeepScreenOn(isPlaying || buffering)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        preferencesManager = PreferencesManager(this)
        logoLoader = LogoLoader(this)
        updateManager = UpdateManager(this)

        bindViews()
        setupDrawerLists()
        setupBackHandling()
        hideSystemBars()
        initializePlayer()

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
    }

    override fun onPause() {
        super.onPause()
        wasPausedByLifecycle = true
        mainHandler.removeCallbacks(retryPlaybackRunnable)
        isRetryPending = false
        exoPlayer?.let { player ->
            player.playWhenReady = false
            player.pause()
        }
        updateKeepScreenOn(false)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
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
        bufferingProgress = findViewById(R.id.bufferingProgress)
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
        tvBannerFavorite = findViewById(R.id.tvBannerFavorite)
        tvBannerClock = findViewById(R.id.tvBannerClock)
        tvBannerCategory = findViewById(R.id.tvBannerCategory)
        tvBannerResolution = findViewById(R.id.tvBannerResolution)
        tvBannerAudio = findViewById(R.id.tvBannerAudio)
        epgContainer = findViewById(R.id.epgContainer)
        tvEpgNow = findViewById(R.id.tvEpgNow)
        pbEpgProgress = findViewById(R.id.pbEpgProgress)
        tvEpgNext = findViewById(R.id.tvEpgNext)
        tvBannerMessage = findViewById(R.id.tvBannerMessage)
        tvNumberEntry = findViewById(R.id.tvNumberEntry)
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

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackAction()
            }
        })
    }

    private fun initializePlayer() {
        releasePlayer()

        val selector = DefaultTrackSelector(this)
        trackSelector = selector
        applyVideoQualityConstraint(preferencesManager.getMaxVideoHeight())

        val loadControl = buildLoadControl(preferencesManager.getBufferMode())
        val player = ExoPlayer.Builder(this)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .build()

        player.addListener(playerListener)
        playerView.player = player
        exoPlayer = player

        applyAspectRatioMode(preferencesManager.getAspectRatioMode())
    }

    private fun releasePlayer() {
        exoPlayer?.removeListener(playerListener)
        playerView.player = null
        exoPlayer?.release()
        exoPlayer = null
        trackSelector = null
    }

    private fun buildLoadControl(bufferMode: Int): DefaultLoadControl {
        return if (bufferMode == PreferencesManager.BUFFER_STABLE) {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 30_000, 2_500, 4_500)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(8_000, 16_000, 1_200, 2_500)
                .setPrioritizeTimeOverSizeThresholds(true)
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
        } else {
            bufferingProgress.visibility = View.VISIBLE
        }

        val requestUrl = "$PLAYLIST_URL?t=${System.currentTimeMillis()}"
        val customM3uUrls = preferencesManager.getCustomM3uUrls()

        networkExecutor.execute {
            val result = playlistRepository.fetchPlaylistBundle(requestUrl, customM3uUrls)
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
                rawAllChannels = playlistRepository.getFallbackChannels()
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
        for (ch in rawAllChannels) {
            if (!ch.epgId.isNullOrBlank()) {
                allowedIds.add(ch.epgId)
            }
        }
        if (allowedIds.isEmpty()) return

        backgroundExecutor.execute {
            epgManager.loadEpg(epgUrls, allowedIds)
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
            return
        }
        val lastUrl = preferencesManager.getLastChannelUrl()
        val initialChannel = list.firstOrNull { it.url == lastUrl } ?: list.first()
        activeCategoryKey = KEY_ALL
        currentPlaybackList = list
        playChannel(initialChannel, recordPrevious = false, showBanner = true)
    }

    private fun rebuildVisibleChannelsAndCategories() {
        val hidden = preferencesManager.getHiddenChannelUrls()
        visibleChannels = rawAllChannels.filter { !hidden.contains(it.url) }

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
        currentResolutionBadge = null
        currentAudioBadge = null
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)

        preferencesManager.saveLastChannelUrl(channel.url)
        preferencesManager.recordRecentChannel(channel.url)
        channelAdapter.setPlayingUrl(channel.url)

        prepareAndPlay(channel, 0)

        if (showBanner) {
            showChannelInfoBanner(errorMessage = null, autoHideMs = BANNER_HIDE_DELAY_MS)
        }
    }

    private fun prepareAndPlay(channel: Channel, urlIndex: Int) {
        val player = exoPlayer ?: return
        val urls = channel.allStreamUrls()
        if (urls.isEmpty()) {
            handlePlaybackFailure()
            return
        }
        val streamUrl = urls[urlIndex.coerceIn(0, urls.lastIndex)]
        bufferingProgress.visibility = View.VISIBLE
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
            val mediaItem = MediaItem.fromUri(uri)
            val pathLower = uri.path?.lowercase(Locale.ROOT).orEmpty()
            val isHls = pathLower.endsWith(".m3u8") ||
                streamUrl.contains(".m3u8", ignoreCase = true)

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

        if (retryCount < MAX_RETRIES) {
            retryCount++
            isRetryPending = true
            bufferingProgress.visibility = View.VISIBLE
            mainHandler.postDelayed(retryPlaybackRunnable, RETRY_DELAY_MS)
            return
        }

        // Seamless failover to backup URLs if configured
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
                    onClick = { toggleChannelFavorite(channel, position) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.ctx_hide_channel),
                    isDestructive = true,
                    onClick = { hideChannelFromDrawer(channel, position) }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.ctx_cancel),
                    onClick = {}
                )
            )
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
            tvBannerFavorite.visibility = if (nowFavorite) View.VISIBLE else View.GONE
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
        val bufferLabel = bufferModeLabel(preferencesManager.getBufferMode())
        val bootLabel = if (preferencesManager.isLaunchOnBootEnabled()) {
            getString(R.string.state_on)
        } else {
            getString(R.string.state_off)
        }
        val m3uCount = preferencesManager.getCustomM3uUrls().size
        val hiddenCount = preferencesManager.getHiddenChannelUrls().size

        MenuDialogs.showListMenu(
            activity = this,
            title = getString(R.string.settings_title),
            options = listOf(
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_aspect_ratio),
                    value = aspectLabel,
                    onClick = { openAspectRatioDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_quality),
                    value = qualityLabel,
                    onClick = { openVideoQualityDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_audio_subtitles),
                    value = currentAudioBadge,
                    onClick = { openTracksDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_buffer_mode),
                    value = bufferLabel,
                    onClick = { openBufferModeDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_launch_on_boot),
                    value = bootLabel,
                    onClick = {
                        val next = !preferencesManager.isLaunchOnBootEnabled()
                        preferencesManager.setLaunchOnBootEnabled(next)
                        openSettingsDialog(initialFocusIndex = 4)
                    }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_manage_m3u),
                    value = if (m3uCount > 0) m3uCount.toString() else null,
                    onClick = { openM3uManagerDialog() }
                ),
                MenuDialogs.MenuOption(
                    title = getString(R.string.settings_restore_hidden),
                    value = if (hiddenCount > 0) hiddenCount.toString() else null,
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
                    onClick = { checkAppUpdate(manual = true) }
                )
            ),
            initialFocusIndex = initialFocusIndex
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

        // Audio tracks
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

        // Subtitle tracks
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
                isSelected = true,
                onClick = {
                    MenuDialogs.showM3uInputDialog(this) { url ->
                        if (url.startsWith("http://", ignoreCase = true) ||
                            url.startsWith("https://", ignoreCase = true)
                        ) {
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
                    title = "✕ $url",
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

        if (keyCode == KeyEvent.KEYCODE_BACK) {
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
        if (channel != null && !isDrawerOpen) {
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
        tvBannerFavorite.visibility =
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
        private const val DEFAULT_USER_AGENT = "CurlyPlay/2.0 (Android TV; ExoPlayer)"

        private const val HTTP_CONNECT_TIMEOUT_MS = 10_000
        private const val HTTP_READ_TIMEOUT_MS = 15_000

        private const val MAX_RETRIES = 3
        private const val RETRY_DELAY_MS = 3_000L
        private const val BANNER_HIDE_DELAY_MS = 4_000L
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
