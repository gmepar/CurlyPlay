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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytv.hyundai.data.PlaylistRepository
import com.mytv.hyundai.data.PreferencesManager
import com.mytv.hyundai.model.CategoryItem
import com.mytv.hyundai.model.CategoryType
import com.mytv.hyundai.model.Channel
import com.mytv.hyundai.ui.CategoryAdapter
import com.mytv.hyundai.ui.ChannelAdapter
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
    private lateinit var tvBannerNumber: TextView
    private lateinit var tvBannerName: TextView
    private lateinit var tvBannerFavorite: TextView
    private lateinit var tvBannerCategory: TextView
    private lateinit var tvBannerMessage: TextView
    private lateinit var tvNumberEntry: TextView

    private lateinit var preferencesManager: PreferencesManager
    private val playlistRepository = PlaylistRepository()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var exoPlayer: ExoPlayer? = null

    private var allChannels: List<Channel> = emptyList()
    private var categories: List<CategoryItem> = emptyList()
    private var activeCategoryKey: String = KEY_ALL
    private var browsingCategoryKey: String = KEY_ALL
    private var currentPlaybackList: List<Channel> = emptyList()
    private var browsingChannels: List<Channel> = emptyList()

    private var currentChannel: Channel? = null
    private var previousChannel: Channel? = null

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
            prepareAndPlay(channel)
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

        override fun onPlayerError(error: PlaybackException) {
            handlePlaybackFailure()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        preferencesManager = PreferencesManager(this)
        bindViews()
        setupDrawerLists()
        setupBackHandling()
        hideSystemBars()
        initializePlayer()

        loadPlaylist(isManualRefresh = false)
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
                    prepareAndPlay(channel)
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
        exoPlayer?.removeListener(playerListener)
        playerView.player = null
        exoPlayer?.release()
        exoPlayer = null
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
        tvBannerNumber = findViewById(R.id.tvBannerNumber)
        tvBannerName = findViewById(R.id.tvBannerName)
        tvBannerFavorite = findViewById(R.id.tvBannerFavorite)
        tvBannerCategory = findViewById(R.id.tvBannerCategory)
        tvBannerMessage = findViewById(R.id.tvBannerMessage)
        tvNumberEntry = findViewById(R.id.tvNumberEntry)
    }

    private fun setupDrawerLists() {
        categoryAdapter = CategoryAdapter(
            onCategoryFocused = { item ->
                if (item.type != CategoryType.REFRESH && browsingCategoryKey != item.key) {
                    selectBrowsingCategory(item.key)
                }
            },
            onCategoryClicked = { item ->
                if (item.type == CategoryType.REFRESH) {
                    loadPlaylist(isManualRefresh = true)
                } else {
                    if (browsingCategoryKey != item.key) {
                        selectBrowsingCategory(item.key)
                    }
                    moveFocusToChannelsColumn()
                }
            }
        )

        channelAdapter = ChannelAdapter(
            onChannelClick = { channel, _ ->
                activeCategoryKey = browsingCategoryKey
                currentPlaybackList = getChannelsForCategory(activeCategoryKey)
                    .ifEmpty { allChannels }
                closeDrawer()
                playChannel(channel, recordPrevious = true, showBanner = true)
            },
            onChannelLongClick = { channel, position ->
                toggleChannelFavorite(channel, position)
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
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .build()

        player.addListener(playerListener)
        playerView.player = player
        exoPlayer = player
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

        networkExecutor.execute {
            val result = playlistRepository.fetchPlaylist(requestUrl)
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
            allChannels = result.channels
            rebuildCategories()
            refreshActiveAndBrowsingLists(wasFocusInCategories, wasFocusOnRefresh)

            if (isManualRefresh) {
                currentChannel?.let { playing ->
                    val updated = allChannels.firstOrNull { it.url == playing.url }
                    if (updated != null) {
                        currentChannel = updated
                    }
                }
                showBannerMessage(
                    message = getString(R.string.msg_refresh_success, allChannels.size),
                    isError = false,
                    autoHideMs = BANNER_HIDE_DELAY_MS
                )
            } else {
                startInitialPlayback()
            }
        } else {
            if (allChannels.isEmpty()) {
                allChannels = playlistRepository.getFallbackChannels()
                rebuildCategories()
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

    private fun startInitialPlayback() {
        if (allChannels.isEmpty()) {
            bufferingProgress.visibility = View.GONE
            return
        }
        val lastUrl = preferencesManager.getLastChannelUrl()
        val initialChannel = allChannels.firstOrNull { it.url == lastUrl } ?: allChannels.first()
        activeCategoryKey = KEY_ALL
        currentPlaybackList = allChannels
        playChannel(initialChannel, recordPrevious = false, showBanner = true)
    }

    private fun rebuildCategories() {
        val list = ArrayList<CategoryItem>()
        list.add(CategoryItem(KEY_ALL, getString(R.string.category_all), CategoryType.ALL))
        list.add(CategoryItem(KEY_FAVORITES, getString(R.string.category_favorites), CategoryType.FAVORITES))

        val seenCategories = LinkedHashSet<String>()
        for (channel in allChannels) {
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

        list.add(CategoryItem(KEY_REFRESH, getString(R.string.action_refresh), CategoryType.REFRESH))
        categories = list

        if (categories.none { it.key == activeCategoryKey && it.type != CategoryType.REFRESH }) {
            activeCategoryKey = KEY_ALL
        }
        if (categories.none { it.key == browsingCategoryKey && it.type != CategoryType.REFRESH }) {
            browsingCategoryKey = KEY_ALL
        }

        categoryAdapter.submitList(categories, browsingCategoryKey)
    }

    private fun refreshActiveAndBrowsingLists(
        wasFocusInCategories: Boolean = false,
        wasFocusOnRefresh: Boolean = false
    ) {
        currentPlaybackList = getChannelsForCategory(activeCategoryKey).ifEmpty {
            activeCategoryKey = KEY_ALL
            allChannels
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
            categoryKey == KEY_ALL -> allChannels
            categoryKey == KEY_FAVORITES -> {
                val favs = preferencesManager.getFavoriteUrls()
                allChannels.filter { favs.contains(it.url) }
            }
            categoryKey.startsWith(KEY_CATEGORY_PREFIX) -> {
                val catName = categoryKey.removePrefix(KEY_CATEGORY_PREFIX)
                allChannels.filter { it.category == catName }
            }
            else -> allChannels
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
            tvEmptyChannels.text = if (categoryKey == KEY_FAVORITES) {
                getString(R.string.empty_favorites)
            } else {
                getString(R.string.empty_channels)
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
        retryCount = 0
        isRetryPending = false
        hasTerminalPlaybackError = false
        mainHandler.removeCallbacks(retryPlaybackRunnable)

        preferencesManager.saveLastChannelUrl(channel.url)
        channelAdapter.setPlayingUrl(channel.url)

        prepareAndPlay(channel)

        if (showBanner) {
            showChannelInfoBanner(errorMessage = null, autoHideMs = BANNER_HIDE_DELAY_MS)
        }
    }

    private fun prepareAndPlay(channel: Channel) {
        val player = exoPlayer ?: return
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

            val uri = Uri.parse(channel.url)
            val mediaItem = MediaItem.fromUri(uri)
            val pathLower = uri.path?.lowercase(Locale.ROOT).orEmpty()
            val isHls = pathLower.endsWith(".m3u8") ||
                channel.url.contains(".m3u8", ignoreCase = true)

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
        if (currentChannel == null) {
            bufferingProgress.visibility = View.GONE
            return
        }

        mainHandler.removeCallbacks(retryPlaybackRunnable)

        if (retryCount < MAX_RETRIES) {
            retryCount++
            isRetryPending = true
            bufferingProgress.visibility = View.VISIBLE
            mainHandler.postDelayed(retryPlaybackRunnable, RETRY_DELAY_MS)
        } else {
            isRetryPending = false
            hasTerminalPlaybackError = true
            bufferingProgress.visibility = View.GONE
            updateKeepScreenOn(false)
            showChannelInfoBanner(
                errorMessage = getString(R.string.msg_playback_error),
                autoHideMs = null
            )
        }
    }

    private fun switchChannel(delta: Int) {
        val list = currentPlaybackList.ifEmpty { allChannels }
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

    private fun toggleChannelFavorite(channel: Channel, position: Int) {
        val nowFavorite = preferencesManager.toggleFavorite(channel.url)
        val updatedFavorites = preferencesManager.getFavoriteUrls()

        if (browsingCategoryKey == KEY_FAVORITES) {
            updateBrowsingChannels(KEY_FAVORITES)
            if (activeCategoryKey == KEY_FAVORITES) {
                currentPlaybackList = browsingChannels.ifEmpty { allChannels }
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
    }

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
        val activeList = currentPlaybackList.ifEmpty { allChannels }

        when {
            index in activeList.indices -> {
                playChannel(activeList[index], recordPrevious = true, showBanner = true)
            }
            index in allChannels.indices -> {
                activeCategoryKey = KEY_ALL
                currentPlaybackList = allChannels
                playChannel(allChannels[index], recordPrevious = true, showBanner = true)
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
        val list = currentPlaybackList.ifEmpty { allChannels }
        val number = (list.indexOfFirst { it.url == channel.url }.takeIf { it >= 0 }
            ?: allChannels.indexOfFirst { it.url == channel.url }.coerceAtLeast(0)) + 1

        bannerChannelHeader.visibility = View.VISIBLE
        tvBannerCategory.visibility = View.VISIBLE
        tvBannerNumber.text = number.toString()
        tvBannerName.text = channel.name
        tvBannerCategory.text = channel.category
        tvBannerFavorite.visibility =
            if (preferencesManager.isFavorite(channel.url)) View.VISIBLE else View.GONE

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
            val list = currentPlaybackList.ifEmpty { allChannels }
            val number = (list.indexOfFirst { it.url == channel.url }.takeIf { it >= 0 }
                ?: allChannels.indexOfFirst { it.url == channel.url }.coerceAtLeast(0)) + 1

            bannerChannelHeader.visibility = View.VISIBLE
            tvBannerCategory.visibility = View.VISIBLE
            tvBannerNumber.text = number.toString()
            tvBannerName.text = channel.name
            tvBannerCategory.text = channel.category
            tvBannerFavorite.visibility =
                if (preferencesManager.isFavorite(channel.url)) View.VISIBLE else View.GONE
        } else {
            bannerChannelHeader.visibility = View.GONE
            tvBannerCategory.visibility = View.GONE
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
        private const val DEFAULT_USER_AGENT = "CurlyPlay/1.0 (Android TV; ExoPlayer)"

        private const val MIN_BUFFER_MS = 10_000
        private const val MAX_BUFFER_MS = 20_000
        private const val BUFFER_FOR_PLAYBACK_MS = 1_500
        private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000

        private const val HTTP_CONNECT_TIMEOUT_MS = 10_000
        private const val HTTP_READ_TIMEOUT_MS = 15_000

        private const val MAX_RETRIES = 3
        private const val RETRY_DELAY_MS = 3_000L
        private const val BANNER_HIDE_DELAY_MS = 3_500L
        private const val NUMBER_ENTRY_TIMEOUT_MS = 1_500L
        private const val BACK_EXIT_WINDOW_MS = 2_000L
        private const val MAX_CHANNEL_DIGITS = 3

        private const val KEY_ALL = "__all__"
        private const val KEY_FAVORITES = "__favorites__"
        private const val KEY_REFRESH = "__refresh__"
        private const val KEY_CATEGORY_PREFIX = "cat:"
    }
}
