package io.github.gmepar.curlyplay.ui

import android.content.Context
import android.os.Handler
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.data.EpgManager
import io.github.gmepar.curlyplay.data.HealthStatusManager
import io.github.gmepar.curlyplay.data.PreferencesManager
import io.github.gmepar.curlyplay.data.WatchStatsManager
import io.github.gmepar.curlyplay.model.CategoryItem
import io.github.gmepar.curlyplay.model.CategoryType
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.ChannelNumbering
import io.github.gmepar.curlyplay.player.VodResumeManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class DrawerController(
    private val context: Context,
    private val mainHandler: Handler,
    private val preferencesManager: PreferencesManager,
    private val vodResumeManager: VodResumeManager,
    private val healthStatusManager: HealthStatusManager,
    private val epgManager: EpgManager,
    private val watchStatsManager: WatchStatsManager,
    private val drawerContainer: LinearLayout,
    private val drawerScrim: View,
    private val rvCategories: RecyclerView,
    private val rvChannels: RecyclerView,
    private val tvDrawerTotalCount: TextView,
    private val tvCategoryHeader: TextView,
    private val tvCategoryCountPill: TextView,
    private val tvEmptyChannels: TextView,
    private val tvReorderBanner: TextView,
    private val btnDrawerRefresh: View,
    private val btnDrawerSettings: View,
    private val drawerEpgPreviewCard: LinearLayout,
    private val tvPreviewEpgTime: TextView,
    private val tvPreviewEpgChannel: TextView,
    private val tvPreviewEpgTitle: TextView,
    private val pbPreviewEpgProgress: ProgressBar,
    private val tvPreviewEpgDesc: TextView,
    private val tvPreviewEpgNext: TextView,
    private val categoryAdapter: CategoryAdapter,
    private val channelAdapter: ChannelAdapter,
    private val callbacks: Callbacks
) {

    interface Callbacks {
        fun getRawAllChannels(): List<Channel>
        fun getCurrentChannel(): Channel?
        fun getCurrentFocusView(): View?
        fun isActivityAlive(): Boolean
        fun onBeforeOpenDrawer()
        fun onResetBackPressTimer()
        fun onShowOrderSavedMessage()
        fun onOpenChannelSchedule(channel: Channel, position: Int)
    }

    @Volatile
    var masterNumberedChannels: List<Channel> = emptyList()
        private set

    @Volatile
    var visibleChannels: List<Channel> = emptyList()
        private set

    @Volatile
    private var baseVisibleChannels: List<Channel> = emptyList()

    var categories: List<CategoryItem> = emptyList()
        private set

    var activeCategoryKey: String = KEY_ALL
    var browsingCategoryKey: String = KEY_ALL
        private set

    var currentPlaybackList: List<Channel> = emptyList()
    var browsingChannels: List<Channel> = emptyList()
        private set

    var isDrawerOpen: Boolean = false
        private set

    var reorderingChannelUrl: String? = null
        private set

    private var pendingCategoryFocusKey: String? = null
    private var pendingPreviewChannel: Channel? = null
    private val previewTimeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val categoriesStepper = VerticalFocusStepper(
        recyclerView = rvCategories,
        focusChildResolver = { holder ->
            holder.itemView.findViewById<View>(R.id.categoryRowCard) ?: holder.itemView
        }
    )
    private val channelsStepper = VerticalFocusStepper(recyclerView = rvChannels)

    fun onCategoryItemFocused(position: Int) {
        categoriesStepper.onItemFocused(position)
    }

    fun onChannelItemFocused(position: Int) {
        channelsStepper.onItemFocused(position)
    }

    private val categoryFocusSwitchRunnable = Runnable {
        val targetKey = pendingCategoryFocusKey ?: return@Runnable
        pendingCategoryFocusKey = null
        if (isDrawerOpen && callbacks.isActivityAlive() && browsingCategoryKey != targetKey) {
            selectBrowsingCategory(targetKey)
        }
    }

    private val epgPreviewRunnable = Runnable {
        val ch = pendingPreviewChannel
        if (!isDrawerOpen || !callbacks.isActivityAlive() || ch == null) {
            hideEpgPreview(immediate = true)
            return@Runnable
        }
        renderEpgPreview(ch)
    }

    fun setAccentColor(accentColor: Int) {
        pbPreviewEpgProgress.progressDrawable = AccentTheme.createProgressDrawable(context, accentColor)
    }

    fun setSurfaceTheme(themeId: Int) {
        drawerEpgPreviewCard.background = SurfaceTheme.createPanelDrawable(
            context = context,
            themeId = themeId,
            cornerRadiusDp = 18f,
            elevated = true
        )
        drawerEpgPreviewCard.outlineProvider = ViewOutlineProvider.BACKGROUND
        drawerEpgPreviewCard.clipToOutline = true
    }

    fun scheduleEpgPreview(channel: Channel?) {
        mainHandler.removeCallbacks(epgPreviewRunnable)
        pendingPreviewChannel = channel
        if (!isDrawerOpen || channel == null || !canShowEpgPreview()) {
            hideEpgPreview(immediate = !isDrawerOpen)
            return
        }
        mainHandler.postDelayed(epgPreviewRunnable, EPG_PREVIEW_DEBOUNCE_MS)
    }

    fun hideEpgPreview(immediate: Boolean = false) {
        mainHandler.removeCallbacks(epgPreviewRunnable)
        pendingPreviewChannel = null
        drawerEpgPreviewCard.animate().cancel()
        if (drawerEpgPreviewCard.visibility != View.VISIBLE) return
        if (immediate) {
            drawerEpgPreviewCard.alpha = 0f
            drawerEpgPreviewCard.visibility = View.GONE
        } else {
            drawerEpgPreviewCard.animate()
                .alpha(0f)
                .setDuration(120L)
                .setListener(null)
                .withEndAction { drawerEpgPreviewCard.visibility = View.GONE }
                .start()
        }
    }

    fun refreshEpgPreview() {
        val ch = pendingPreviewChannel
        if (isDrawerOpen && ch != null) {
            renderEpgPreview(ch)
        }
    }

    private fun canShowEpgPreview(): Boolean {
        val screenWidthDp = context.resources.configuration.screenWidthDp
        return screenWidthDp >= MIN_PREVIEW_VIEWPORT_DP
    }

    private fun renderEpgPreview(channel: Channel) {
        if (!canShowEpgPreview()) {
            hideEpgPreview(immediate = true)
            return
        }
        val nowMs = System.currentTimeMillis()
        val (currentProg, nextProg) = epgManager.getCurrentAndNext(channel.epgId, nowMs, channel.name)
        if (currentProg == null) {
            hideEpgPreview(immediate = false)
            return
        }

        val startStr = previewTimeFormat.format(Date(currentProg.startMs))
        val endStr = previewTimeFormat.format(Date(currentProg.endMs))
        tvPreviewEpgTime.text = "$startStr–$endStr"
        tvPreviewEpgChannel.text = if (channel.number > 0) "#${channel.number} · ${channel.name}" else channel.name
        tvPreviewEpgTitle.text = currentProg.title

        val duration = (currentProg.endMs - currentProg.startMs).coerceAtLeast(1L)
        val elapsed = (nowMs - currentProg.startMs).coerceIn(0L, duration)
        pbPreviewEpgProgress.progress = ((elapsed * 100L) / duration).toInt()

        if (currentProg.description.isNotBlank()) {
            tvPreviewEpgDesc.text = currentProg.description
            tvPreviewEpgDesc.visibility = View.VISIBLE
        } else {
            tvPreviewEpgDesc.visibility = View.GONE
        }

        if (nextProg != null) {
            tvPreviewEpgNext.text = context.getString(R.string.epg_next_prefix, nextProg.title)
            tvPreviewEpgNext.visibility = View.VISIBLE
        } else {
            tvPreviewEpgNext.visibility = View.GONE
        }

        drawerEpgPreviewCard.animate().cancel()
        if (drawerEpgPreviewCard.visibility != View.VISIBLE) {
            drawerEpgPreviewCard.alpha = 0f
            drawerEpgPreviewCard.visibility = View.VISIBLE
            drawerEpgPreviewCard.animate()
                .alpha(1f)
                .setDuration(140L)
                .setListener(null)
                .start()
        } else {
            drawerEpgPreviewCard.alpha = 1f
        }
    }

    fun isActionCategory(type: CategoryType): Boolean =
        type == CategoryType.SEARCH ||
            type == CategoryType.ON_NOW ||
            type == CategoryType.GUIDE ||
            type == CategoryType.REFRESH ||
            type == CategoryType.SETTINGS

    fun findChannelByGlobalNumber(channelNumber: Int): Channel? {
        return ChannelNumbering.findByGlobalNumber(masterNumberedChannels, channelNumber)
    }

    fun resolveNumberedChannel(channel: Channel): Channel {
        return ChannelNumbering.resolveNumberedChannel(masterNumberedChannels, channel)
    }

    fun rebuildVisibleChannelsAndCategories() {
        val rawAll = callbacks.getRawAllChannels()
        val orderedMaster = preferencesManager.applyChannelOrdering(rawAll)
        val numberedMaster = ChannelNumbering.assignGlobalNumbers(orderedMaster)
        masterNumberedChannels = numberedMaster

        val hiddenUrls = preferencesManager.getHiddenChannelUrls()
        val hiddenCats = preferencesManager.getHiddenCategories()
        val orderedBase = ChannelNumbering.filterVisiblePreservingNumbers(
            numberedMaster = numberedMaster,
            hiddenUrls = hiddenUrls,
            hiddenCategories = hiddenCats
        )
        baseVisibleChannels = orderedBase

        val workingFilterActive =
            preferencesManager.isWorkingChannelsOnlyEnabled() && healthStatusManager.hasLoaded()
        val healthFiltered = if (workingFilterActive) {
            val onlineOnly = orderedBase.filter { !healthStatusManager.isChannelOffline(it) }
            onlineOnly.ifEmpty { orderedBase }
        } else {
            orderedBase
        }
        visibleChannels = healthFiltered

        val favSet = preferencesManager.getFavoriteUrls()
        // Keep favorites accessible even when "Working Channels Only" hides offline category items
        val favCount = orderedBase.count { favSet.contains(it.url) }
        val visibleUrlSet = visibleChannels.mapTo(HashSet(visibleChannels.size)) { it.url }
        val recentCount = preferencesManager.getRecentChannelUrls().count { visibleUrlSet.contains(it) }

        val countsByCat = LinkedHashMap<String, Int>()
        for (channel in visibleChannels) {
            if (channel.category.isNotBlank()) {
                countsByCat[channel.category] = (countsByCat[channel.category] ?: 0) + 1
            }
        }
        // Guarantee "ქართული" always appears strictly first among channel categories
        val orderedCats = LinkedHashMap<String, Int>(countsByCat.size)
        countsByCat[CATEGORY_GEORGIAN]?.let { geCount ->
            if (geCount > 0) orderedCats[CATEGORY_GEORGIAN] = geCount
        }
        for ((catName, count) in countsByCat) {
            if (catName != CATEGORY_GEORGIAN && count > 0) {
                orderedCats[catName] = count
            }
        }

        val list = ArrayList<CategoryItem>()
        // Streamlined Left Rail: 2 crisp top utilities (EPG Grid, Search) + 1 footer utility (Settings)
        list.add(CategoryItem(KEY_GUIDE, context.getString(R.string.action_epg_guide), CategoryType.GUIDE, null))
        list.add(CategoryItem(KEY_SEARCH, context.getString(R.string.action_search), CategoryType.SEARCH, null))
        if (favCount > 0) {
            list.add(CategoryItem(KEY_FAVORITES, context.getString(R.string.category_favorites), CategoryType.FAVORITES, favCount))
        }
        val topWatched = watchStatsManager.getTopWatchedChannels(visibleChannels)
        if (topWatched.size >= WatchStatsManager.MIN_CHANNELS_TO_SHOW) {
            list.add(
                CategoryItem(
                    KEY_TOP_WATCHED,
                    context.getString(R.string.category_top_watched),
                    CategoryType.TOP_WATCHED,
                    topWatched.size
                )
            )
        }
        if (recentCount > 0) {
            list.add(CategoryItem(KEY_RECENT, context.getString(R.string.category_recent), CategoryType.RECENT, recentCount))
        }
        val vodItems = vodResumeManager.getAllItems()
        if (vodItems.isNotEmpty()) {
            list.add(
                CategoryItem(
                    KEY_CONTINUE_WATCHING,
                    context.getString(R.string.category_continue_watching),
                    CategoryType.CONTINUE_WATCHING,
                    vodItems.size
                )
            )
        }
        list.add(CategoryItem(KEY_ALL, context.getString(R.string.category_all), CategoryType.ALL, visibleChannels.size))

        for ((catName, count) in orderedCats) {
            if (count <= 0) continue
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

    fun refreshActiveAndBrowsingLists(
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
                val targetIdx = channelAdapter.indexOfUrl(callbacks.getCurrentChannel()?.url).coerceAtLeast(0)
                focusRecyclerViewPosition(rvChannels, targetIdx)
            }
        }
    }

    fun getChannelsForCategory(categoryKey: String): List<Channel> {
        return when {
            categoryKey == KEY_ALL -> visibleChannels
            categoryKey == KEY_FAVORITES -> {
                val favs = preferencesManager.getFavoriteUrls()
                preferencesManager.applyFavoritesOrdering(
                    baseVisibleChannels.filter { favs.contains(it.url) }
                )
            }
            categoryKey == KEY_TOP_WATCHED -> {
                watchStatsManager.getTopWatchedChannels(visibleChannels)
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
                val byUrl = masterNumberedChannels.associateBy { it.url }
                val continueLabel = context.getString(R.string.category_continue_watching)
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

    fun scheduleDebouncedCategoryFocus(categoryKey: String) {
        pendingCategoryFocusKey = categoryKey
        mainHandler.removeCallbacks(categoryFocusSwitchRunnable)
        mainHandler.postDelayed(categoryFocusSwitchRunnable, CATEGORY_FOCUS_DEBOUNCE_MS)
    }

    fun cancelPendingCategoryFocusSwitch() {
        mainHandler.removeCallbacks(categoryFocusSwitchRunnable)
        pendingCategoryFocusKey = null
    }

    fun selectBrowsingCategory(categoryKey: String) {
        channelsStepper.reset()
        browsingCategoryKey = categoryKey
        categoryAdapter.setActiveCategoryKey(categoryKey)
        updateBrowsingChannels(categoryKey)
    }

    fun updateBrowsingChannels(categoryKey: String) {
        browsingChannels = getChannelsForCategory(categoryKey)
        val catTitle = categories.firstOrNull { it.key == categoryKey }?.title
            ?: context.getString(R.string.category_all)
        tvCategoryHeader.text = catTitle
        tvCategoryCountPill.text = browsingChannels.size.toString()

        val vodMap = if (categoryKey == KEY_CONTINUE_WATCHING) {
            vodResumeManager.getAllItems().associateBy { it.url }
        } else {
            emptyMap()
        }
        val offlineUrls = healthStatusManager.getOfflineUrlsFor(browsingChannels)
        channelAdapter.submitList(
            newChannels = browsingChannels,
            currentPlayingUrl = callbacks.getCurrentChannel()?.url,
            favorites = preferencesManager.getFavoriteUrls(),
            pinned = preferencesManager.getPinnedChannelUrls().toSet(),
            vodProgress = vodMap,
            offline = offlineUrls
        )

        if (browsingChannels.isEmpty()) {
            hideEpgPreview(immediate = true)
            tvEmptyChannels.text = when (categoryKey) {
                KEY_FAVORITES -> context.getString(R.string.empty_favorites)
                KEY_RECENT -> context.getString(R.string.empty_recent)
                KEY_CONTINUE_WATCHING -> context.getString(R.string.empty_continue)
                else -> context.getString(R.string.empty_channels)
            }
            tvEmptyChannels.visibility = View.VISIBLE
        } else {
            tvEmptyChannels.visibility = View.GONE
        }
    }

    fun openDrawer(preferredCategoryKey: String? = null) {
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

        callbacks.onBeforeOpenDrawer()
        callbacks.onResetBackPressTimer()

        val curChannel = callbacks.getCurrentChannel()
        val initialCatKey = when {
            preferredCategoryKey != null -> preferredCategoryKey
            curChannel != null &&
                getChannelsForCategory(activeCategoryKey).any { it.url == curChannel.url } -> activeCategoryKey
            else -> KEY_ALL
        }

        browsingCategoryKey = initialCatKey
        rebuildVisibleChannelsAndCategories()
        updateBrowsingChannels(browsingCategoryKey)

        isDrawerOpen = true
        TvFocusAnimator.animateSlideInFromLeft(drawerContainer, drawerScrim)

        val catIndex = categoryAdapter.indexOfKey(browsingCategoryKey).coerceAtLeast(0)
        (rvCategories.layoutManager as? SafeLinearLayoutManager)?.scrollToPosition(catIndex)

        if (browsingChannels.isNotEmpty()) {
            val playingIdx = channelAdapter.indexOfUrl(curChannel?.url).coerceAtLeast(0)
            focusRecyclerViewPosition(rvChannels, playingIdx)
        } else {
            focusRecyclerViewPosition(rvCategories, catIndex)
        }
    }

    fun closeDrawer() {
        if (!isDrawerOpen) return
        categoriesStepper.reset()
        channelsStepper.reset()
        cancelPendingCategoryFocusSwitch()
        hideEpgPreview(immediate = true)
        if (reorderingChannelUrl != null) {
            exitReorderMode(showSavedMsg = false)
        }
        isDrawerOpen = false
        callbacks.onResetBackPressTimer()
        callbacks.getCurrentFocusView()?.clearFocus()
        TvFocusAnimator.animateSlideOutToLeft(drawerContainer, drawerScrim)
    }

    fun enterReorderMode(channel: Channel) {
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

    fun exitReorderMode(showSavedMsg: Boolean) {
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
            callbacks.onShowOrderSavedMessage()
        }
    }

    fun moveReorderingChannel(delta: Int) {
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
            val fullUrls = masterNumberedChannels.map { it.url }.toMutableList()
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

    fun handleDrawerDpadRight(): Boolean {
        val focus = callbacks.getCurrentFocusView()
        if (isFocusInside(rvCategories) ||
            focus === btnDrawerRefresh ||
            focus === btnDrawerSettings
        ) {
            moveFocusToChannelsColumn()
        } else if (isFocusInside(rvChannels)) {
            val pos = focusedAdapterPosition(rvChannels)
            val ch = browsingChannels.getOrNull(pos)
            if (ch != null) {
                callbacks.onOpenChannelSchedule(ch, pos)
            }
        }
        return true
    }

    fun handleDrawerDpadLeft(): Boolean {
        if (isFocusInside(rvChannels)) {
            hideEpgPreview(immediate = false)
            moveFocusToCategoriesColumn()
        }
        return true
    }

    fun pageJumpChannels(delta: Int): Boolean {
        if (!isDrawerOpen || reorderingChannelUrl != null) return false
        if ((!isFocusInside(rvChannels) && !channelsStepper.hasPendingFocus()) || browsingChannels.isEmpty()) return false
        val handled = channelsStepper.step(delta, isRepeating = false)
        if (handled) {
            val pos = focusedAdapterPosition(rvChannels)
            if (pos in browsingChannels.indices) {
                scheduleEpgPreview(browsingChannels[pos])
            }
        }
        return handled
    }

    fun handleDrawerDpadUp(repeatCount: Int = 0): Boolean {
        val focus = callbacks.getCurrentFocusView()
        val isRepeating = repeatCount > 0
        return when {
            focus === btnDrawerSettings -> {
                categoriesStepper.reset()
                if (btnDrawerRefresh.visibility == View.VISIBLE) {
                    btnDrawerRefresh.requestFocus()
                } else {
                    val lastCat = (categoryAdapter.itemCount - 1).coerceAtLeast(0)
                    focusRecyclerViewPosition(rvCategories, lastCat)
                }
                true
            }
            focus === btnDrawerRefresh -> {
                categoriesStepper.reset()
                val lastCat = (categoryAdapter.itemCount - 1).coerceAtLeast(0)
                focusRecyclerViewPosition(rvCategories, lastCat)
                true
            }
            isFocusInside(rvCategories) || categoriesStepper.hasPendingFocus() -> {
                categoriesStepper.step(-1, isRepeating = isRepeating)
            }
            isFocusInside(rvChannels) || channelsStepper.hasPendingFocus() -> {
                channelsStepper.step(-1, isRepeating = isRepeating)
            }
            else -> {
                restoreDrawerFocus()
                true
            }
        }
    }

    fun handleDrawerDpadDown(repeatCount: Int = 0): Boolean {
        val focus = callbacks.getCurrentFocusView()
        val isRepeating = repeatCount > 0
        return when {
            focus === btnDrawerSettings -> true
            focus === btnDrawerRefresh -> {
                categoriesStepper.reset()
                btnDrawerSettings.requestFocus()
                true
            }
            isFocusInside(rvCategories) || categoriesStepper.hasPendingFocus() -> {
                categoriesStepper.step(
                    delta = 1,
                    isRepeating = isRepeating,
                    onEscapeBottom = {
                        if (btnDrawerRefresh.visibility == View.VISIBLE) {
                            btnDrawerRefresh.requestFocus()
                        } else {
                            btnDrawerSettings.requestFocus()
                        }
                        true
                    }
                )
            }
            isFocusInside(rvChannels) || channelsStepper.hasPendingFocus() -> {
                channelsStepper.step(1, isRepeating = isRepeating)
            }
            else -> {
                restoreDrawerFocus()
                true
            }
        }
    }

    fun moveFocusToChannelsColumn() {
        categoriesStepper.reset()
        channelsStepper.reset()
        val pendingKey = pendingCategoryFocusKey
        if (pendingKey != null) {
            cancelPendingCategoryFocusSwitch()
            if (browsingCategoryKey != pendingKey) {
                selectBrowsingCategory(pendingKey)
            }
        }
        if (browsingChannels.isEmpty()) return
        val targetIdx = channelAdapter.indexOfUrl(callbacks.getCurrentChannel()?.url).let { idx ->
            if (idx >= 0) idx else 0
        }
        focusRecyclerViewPosition(rvChannels, targetIdx)
    }

    fun moveFocusToCategoriesColumn() {
        channelsStepper.reset()
        categoriesStepper.reset()
        val catIdx = categoryAdapter.indexOfKey(browsingCategoryKey).coerceAtLeast(0)
        focusRecyclerViewPosition(rvCategories, catIdx)
    }

    fun restoreDrawerFocus() {
        if (browsingChannels.isNotEmpty()) {
            moveFocusToChannelsColumn()
        } else {
            moveFocusToCategoriesColumn()
        }
    }

    fun focusChannelPosition(position: Int) {
        focusRecyclerViewPosition(rvChannels, position)
    }

    fun focusRecyclerViewPosition(recyclerView: RecyclerView, position: Int) {
        val count = recyclerView.adapter?.itemCount ?: 0
        if (count == 0) return
        val targetPos = position.coerceIn(0, count - 1)

        if (!recyclerView.isComputingLayout) {
            val lm = recyclerView.layoutManager as? SafeLinearLayoutManager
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

    fun smoothCenterRecyclerViewChild(recyclerView: RecyclerView, position: Int) {
        recyclerView.post {
            if (recyclerView.isComputingLayout || recyclerView.height <= 0) return@post
            val holder = recyclerView.findViewHolderForAdapterPosition(position) ?: return@post
            val child = holder.itemView
            val childCenter = (child.top + child.bottom) / 2
            val targetCenter = recyclerView.height / 2
            val dy = childCenter - targetCenter
            val thresholdPx = (28 * context.resources.displayMetrics.density).toInt()
            if (abs(dy) > thresholdPx) {
                recyclerView.smoothScrollBy(0, dy)
            }
        }
    }

    fun isFocusInside(container: View): Boolean {
        var view = callbacks.getCurrentFocusView() ?: return false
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

    fun focusedAdapterPosition(recyclerView: RecyclerView): Int {
        val focused = recyclerView.focusedChild ?: return RecyclerView.NO_POSITION
        return recyclerView.getChildAdapterPosition(focused)
    }

    fun release() {
        categoriesStepper.reset()
        channelsStepper.reset()
        cancelPendingCategoryFocusSwitch()
        hideEpgPreview(immediate = true)
    }

    private fun requestFocusOnHolder(holder: RecyclerView.ViewHolder) {
        val target = holder.itemView.findViewById<View>(R.id.categoryRowCard) ?: holder.itemView
        target.requestFocus()
    }

    companion object {
        const val KEY_SEARCH = "__search__"
        const val KEY_ON_NOW = "__on_now__"
        const val KEY_GUIDE = "__guide__"
        const val KEY_FAVORITES = "__favorites__"
        const val KEY_TOP_WATCHED = "__top_watched__"
        const val KEY_RECENT = "__recent__"
        const val KEY_CONTINUE_WATCHING = "__continue__"
        const val KEY_ALL = "__all__"
        const val KEY_CATEGORY_PREFIX = "cat:"
        const val CATEGORY_GEORGIAN = "ქართული"
        private const val CATEGORY_FOCUS_DEBOUNCE_MS = 120L
        private const val EPG_PREVIEW_DEBOUNCE_MS = 180L
        private const val MIN_PREVIEW_VIEWPORT_DP = 900
    }
}
