package com.mytv.hyundai.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.os.Handler
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.mytv.hyundai.BuildConfig
import com.mytv.hyundai.R
import com.mytv.hyundai.data.EpgManager
import com.mytv.hyundai.data.LogoLoader
import com.mytv.hyundai.data.UpdateManager
import com.mytv.hyundai.model.AppUpdateInfo
import com.mytv.hyundai.model.Channel
import com.mytv.hyundai.remote.QrCodeGenerator
import com.mytv.hyundai.remote.WebRemoteServer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService

object MenuDialogs {

    data class MenuOption(
        val title: String,
        val value: String? = null,
        val toggleState: Boolean? = null,
        val swatchColor: Int? = null,
        val iconRes: Int = 0,
        val isHeader: Boolean = false,
        val isSelected: Boolean = false,
        val isDestructive: Boolean = false,
        val dismissOnClick: Boolean = true,
        val onClick: () -> Unit = {}
    )

    private fun computeClampedWidthPx(
        activity: Activity,
        targetWidthDp: Int,
        maxFraction: Float = 0.88f
    ): Int {
        val dm = activity.resources.displayMetrics
        val overscanPx = (48 * dm.density).toInt()
        val desired = (targetWidthDp * dm.density).toInt()
        val maxAllowed = minOf((dm.widthPixels * maxFraction).toInt(), dm.widthPixels - overscanPx)
        return desired.coerceAtMost(maxAllowed.coerceAtLeast(320))
    }

    private fun computeMaxHeightPx(activity: Activity, maxFraction: Float = 0.86f): Int {
        val dm = activity.resources.displayMetrics
        val overscanPx = (48 * dm.density).toInt()
        return minOf((dm.heightPixels * maxFraction).toInt(), dm.heightPixels - overscanPx)
            .coerceAtLeast(280)
    }

    private class MenuOptionAdapter(
        private val activity: Activity,
        private val options: List<MenuOption>,
        private val accentColor: Int,
        private val onOptionActivated: (MenuOption) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        override fun getItemViewType(position: Int): Int {
            return if (position in options.indices && options[position].isHeader) {
                VIEW_TYPE_HEADER
            } else {
                VIEW_TYPE_OPTION
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == VIEW_TYPE_HEADER) {
                val density = parent.resources.displayMetrics.density
                val header = TextView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    textSize = 12f
                    includeFontPadding = true
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(parent.context, R.color.text_muted))
                    isFocusable = false
                    setPadding(
                        (14 * density).toInt(),
                        (12 * density).toInt(),
                        (14 * density).toInt(),
                        (5 * density).toInt()
                    )
                }
                HeaderViewHolder(header)
            } else {
                val row = LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_menu_option, parent, false)
                OptionViewHolder(row)
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (position !in options.indices) return
            val opt = options[position]
            when (holder) {
                is HeaderViewHolder -> holder.bind(opt)
                is OptionViewHolder -> holder.bind(opt)
            }
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            super.onViewRecycled(holder)
            if (holder is OptionViewHolder) {
                TvFocusAnimator.resetImmediate(holder.itemView)
            }
        }

        override fun getItemCount(): Int = options.size

        inner class HeaderViewHolder(private val tv: TextView) : RecyclerView.ViewHolder(tv) {
            fun bind(opt: MenuOption) {
                tv.text = opt.title
            }
        }

        inner class OptionViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivIcon: ImageView = itemView.findViewById(R.id.ivOptionIcon)
            private val tvOptTitle: TextView = itemView.findViewById(R.id.tvOptionTitle)
            private val tvOptValue: TextView = itemView.findViewById(R.id.tvOptionValue)
            private val toggleTrack: FrameLayout = itemView.findViewById(R.id.togglePillTrack)
            private val toggleThumb: View = itemView.findViewById(R.id.togglePillThumb)

            init {
                itemView.background = AccentTheme.createFocusItemDrawable(
                    activity,
                    accentColor,
                    14f,
                    isChip = false
                )
                TvFocusAnimator.attach(itemView, scale = 1.015f)
                itemView.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION || pos !in options.indices) return@setOnClickListener
                    onOptionActivated(options[pos])
                }
            }

            fun bind(opt: MenuOption) {
                if (!itemView.hasFocus()) {
                    TvFocusAnimator.resetImmediate(itemView)
                }

                if (opt.swatchColor != null) {
                    ivIcon.setImageDrawable(AccentTheme.createColorDotDrawable(activity, opt.swatchColor))
                    ivIcon.visibility = View.VISIBLE
                    ivIcon.alpha = 1.0f
                } else if (opt.iconRes != 0) {
                    ivIcon.setImageResource(opt.iconRes)
                    ivIcon.visibility = View.VISIBLE
                    ivIcon.alpha = if (opt.isSelected) 1.0f else 0.85f
                } else {
                    ivIcon.setImageDrawable(null)
                    ivIcon.visibility = View.GONE
                }

                tvOptTitle.text = opt.title
                when {
                    opt.isDestructive -> {
                        tvOptTitle.setTextColor(ContextCompat.getColor(activity, R.color.error_red))
                        tvOptTitle.setTypeface(null, Typeface.NORMAL)
                    }
                    opt.isSelected -> {
                        tvOptTitle.setTextColor(accentColor)
                        tvOptTitle.setTypeface(null, Typeface.BOLD)
                    }
                    else -> {
                        tvOptTitle.setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                        tvOptTitle.setTypeface(null, Typeface.NORMAL)
                    }
                }

                val toggleVal = opt.toggleState
                if (toggleVal != null) {
                    tvOptValue.visibility = View.GONE
                    toggleTrack.visibility = View.VISIBLE
                    toggleTrack.background = AccentTheme.createToggleTrackDrawable(activity, accentColor, toggleVal)
                    toggleThumb.setBackgroundResource(
                        if (toggleVal) R.drawable.bg_toggle_thumb_on else R.drawable.bg_toggle_thumb_off
                    )
                    val lp = toggleThumb.layoutParams as FrameLayout.LayoutParams
                    lp.gravity = (if (toggleVal) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
                    toggleThumb.layoutParams = lp
                } else if (!opt.value.isNullOrEmpty()) {
                    toggleTrack.visibility = View.GONE
                    tvOptValue.text = opt.value
                    tvOptValue.visibility = View.VISIBLE
                } else {
                    toggleTrack.visibility = View.GONE
                    tvOptValue.visibility = View.GONE
                }

                itemView.isSelected = opt.isSelected
            }
        }

        companion object {
            private const val VIEW_TYPE_HEADER = 0
            private const val VIEW_TYPE_OPTION = 1
        }
    }

    fun showListMenu(
        activity: Activity,
        title: String,
        options: List<MenuOption>,
        initialFocusIndex: Int = -1,
        titleIconRes: Int = 0,
        footerText: String? = null,
        accentColor: Int = 0xFFFFFFFF.toInt()
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_list_menu, null)
        val ivTitleIcon: ImageView = root.findViewById(R.id.ivDialogTitleIcon)
        val tvTitle: TextView = root.findViewById(R.id.tvDialogTitle)
        val rvOptions: RecyclerView = root.findViewById(R.id.rvMenuOptions)
        val tvFooter: TextView = root.findViewById(R.id.tvDialogFooter)

        tvTitle.text = title
        if (titleIconRes != 0) {
            ivTitleIcon.setImageResource(titleIconRes)
            ivTitleIcon.visibility = View.VISIBLE
        }
        if (!footerText.isNullOrBlank()) {
            tvFooter.text = footerText
            tvFooter.visibility = View.VISIBLE
        }

        val adapter = MenuOptionAdapter(
            activity = activity,
            options = options,
            accentColor = accentColor,
            onOptionActivated = { opt ->
                if (opt.dismissOnClick) {
                    dialog.dismiss()
                }
                opt.onClick()
            }
        )
        rvOptions.layoutManager = SafeLinearLayoutManager(activity)
        rvOptions.adapter = adapter
        rvOptions.itemAnimator = null

        val dm = activity.resources.displayMetrics
        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 540, maxFraction = 0.86f)
        val maxHeightPx = computeMaxHeightPx(activity, maxFraction = 0.86f)
        val headerAndFooterDp = if (footerText.isNullOrBlank()) 112 else 160
        val estimatedPx = ((headerAndFooterDp + options.size * 58) * dm.density).toInt()
        val needsBoundedScroll = estimatedPx >= maxHeightPx

        if (needsBoundedScroll) {
            rvOptions.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        } else {
            rvOptions.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        dialog.setContentView(root)
        dialog.window?.setLayout(
            widthPx,
            if (needsBoundedScroll) maxHeightPx else ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)

        val focusTarget = when {
            initialFocusIndex in options.indices && !options[initialFocusIndex].isHeader -> initialFocusIndex
            else -> {
                val selectedIdx = options.indexOfFirst { !it.isHeader && it.isSelected }
                if (selectedIdx >= 0) selectedIdx else options.indexOfFirst { !it.isHeader }
            }
        }
        if (focusTarget in options.indices) {
            rvOptions.scrollToPosition(focusTarget)
            rvOptions.post {
                val holder = rvOptions.findViewHolderForAdapterPosition(focusTarget)
                if (holder != null) {
                    holder.itemView.requestFocus()
                } else {
                    rvOptions.scrollToPosition(focusTarget)
                    rvOptions.post {
                        rvOptions.findViewHolderForAdapterPosition(focusTarget)?.itemView?.requestFocus()
                    }
                }
            }
        }
        return dialog
    }

    fun showEpgGridDialog(
        activity: Activity,
        categories: List<Pair<String, List<Channel>>>,
        initialCategoryIndex: Int,
        logoLoader: LogoLoader,
        epgManager: EpgManager,
        playingUrl: String?,
        accentColor: Int,
        largeText: Boolean,
        onChannelSelected: (Channel) -> Unit,
        onChannelArchive: (Channel) -> Unit
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_epg_grid, null)
        val tvClock: TextView = root.findViewById(R.id.tvEpgGridClock)
        val tabsScroll: HorizontalScrollView = root.findViewById(R.id.epgTabsScroll)
        val tabsContainer: LinearLayout = root.findViewById(R.id.epgTabsContainer)
        val rvGrid: RecyclerView = root.findViewById(R.id.rvEpgGrid)
        val tvEmpty: TextView = root.findViewById(R.id.tvEpgGridEmpty)

        tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

        val safeCats = categories.ifEmpty { listOf(activity.getString(R.string.category_all) to emptyList()) }
        var activeTabIdx = initialCategoryIndex.coerceIn(0, safeCats.lastIndex)
        var focusedChannel: Channel? = null
        val tabViews = ArrayList<TextView>(safeCats.size)
        var pendingTabIdx = -1

        val adapter = EpgGridAdapter(
            logoLoader = logoLoader,
            epgManager = epgManager,
            onChannelClick = { ch ->
                dialog.dismiss()
                onChannelSelected(ch)
            },
            onChannelArchive = { ch ->
                onChannelArchive(ch)
            },
            onRowFocused = { ch, pos ->
                focusedChannel = ch
                rvGrid.post {
                    if (rvGrid.isComputingLayout || rvGrid.height <= 0) return@post
                    val holder = rvGrid.findViewHolderForAdapterPosition(pos) ?: return@post
                    val child = holder.itemView
                    val dy = (child.top + child.bottom) / 2 - rvGrid.height / 2
                    val thresh = (32 * activity.resources.displayMetrics.density).toInt()
                    if (kotlin.math.abs(dy) > thresh) {
                        rvGrid.smoothScrollBy(0, dy)
                    }
                }
            }
        )

        rvGrid.layoutManager = SafeLinearLayoutManager(activity)
        rvGrid.adapter = adapter
        rvGrid.itemAnimator = null

        fun selectTab(index: Int, focusRows: Boolean) {
            activeTabIdx = index.coerceIn(0, safeCats.lastIndex)
            for (i in tabViews.indices) {
                val tv = tabViews[i]
                val sel = i == activeTabIdx
                tv.isSelected = sel
                tv.setTextColor(
                    if (sel || tv.hasFocus()) ContextCompat.getColor(activity, R.color.text_primary)
                    else ContextCompat.getColor(activity, R.color.text_secondary)
                )
                tv.setTypeface(null, if (sel || tv.hasFocus()) Typeface.BOLD else Typeface.NORMAL)
            }
            val list = safeCats[activeTabIdx].second
            adapter.submitList(list, playingUrl, accentColor, largeText)
            tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            if (focusRows && list.isNotEmpty()) {
                val targetIdx = adapter.indexOfUrl(playingUrl).coerceAtLeast(0)
                rvGrid.scrollToPosition(targetIdx)
                rvGrid.post {
                    rvGrid.findViewHolderForAdapterPosition(targetIdx)?.itemView?.requestFocus()
                }
            }
        }

        val tabSwitchRunnable = Runnable {
            if (pendingTabIdx in safeCats.indices && pendingTabIdx != activeTabIdx && dialog.isShowing) {
                selectTab(pendingTabIdx, focusRows = false)
            }
        }

        val density = activity.resources.displayMetrics.density
        safeCats.forEachIndexed { idx, (catName, chList) ->
            val tab = TextView(activity).apply {
                text = "$catName (${chList.size})"
                textSize = if (largeText) 14f else 13f
                includeFontPadding = true
                isFocusable = true
                isClickable = true
                background = AccentTheme.createTabPillDrawable(activity, accentColor)
                setPadding(
                    (14 * density).toInt(),
                    (8 * density).toInt(),
                    (14 * density).toInt(),
                    (8 * density).toInt()
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (8 * density).toInt()
                }
            }
            TvFocusAnimator.attach(tab, scale = 1.015f) { hasFocus ->
                if (hasFocus) {
                    if (activeTabIdx != idx) {
                        pendingTabIdx = idx
                        root.removeCallbacks(tabSwitchRunnable)
                        root.postDelayed(tabSwitchRunnable, 120L)
                    }
                    tabsScroll.post {
                        val scrollX = (tab.left - (tabsScroll.width / 2) + (tab.width / 2)).coerceAtLeast(0)
                        tabsScroll.smoothScrollTo(scrollX, 0)
                    }
                }
                tab.setTextColor(
                    if (hasFocus || activeTabIdx == idx) ContextCompat.getColor(activity, R.color.text_primary)
                    else ContextCompat.getColor(activity, R.color.text_secondary)
                )
            }
            tab.setOnClickListener {
                root.removeCallbacks(tabSwitchRunnable)
                pendingTabIdx = -1
                selectTab(idx, focusRows = true)
            }
            tabViews.add(tab)
            tabsContainer.addView(tab)
        }

        dialog.setOnDismissListener {
            root.removeCallbacks(tabSwitchRunnable)
        }

        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_MENU -> {
                        val ch = focusedChannel
                        if (ch != null) {
                            onChannelArchive(ch)
                            return@setOnKeyListener true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        val focusedChild = rvGrid.focusedChild
                        if (focusedChild != null && rvGrid.getChildAdapterPosition(focusedChild) == 0) {
                            tabViews.getOrNull(activeTabIdx)?.requestFocus()
                            return@setOnKeyListener true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (tabViews.any { it.hasFocus() }) {
                            root.removeCallbacks(tabSwitchRunnable)
                            if (pendingTabIdx in safeCats.indices && pendingTabIdx != activeTabIdx) {
                                selectTab(pendingTabIdx, focusRows = false)
                                pendingTabIdx = -1
                            }
                            if (adapter.itemCount > 0) {
                                rvGrid.scrollToPosition(0)
                                rvGrid.post {
                                    rvGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                                }
                                return@setOnKeyListener true
                            }
                        }
                    }
                }
            }
            false
        }

        val dm = activity.resources.displayMetrics
        val overscanPx = (48 * dm.density).toInt()
        val dialogW = minOf((dm.widthPixels * 0.92f).toInt(), dm.widthPixels - overscanPx)
        val dialogH = minOf((dm.heightPixels * 0.88f).toInt(), dm.heightPixels - overscanPx)

        dialog.setContentView(root)
        dialog.window?.setLayout(dialogW, dialogH)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)

        selectTab(activeTabIdx, focusRows = true)
        if (safeCats[activeTabIdx].second.isEmpty()) {
            tabViews.getOrNull(activeTabIdx)?.post { tabViews.getOrNull(activeTabIdx)?.requestFocus() }
        }
        return dialog
    }

    fun showCreditsDialog(
        activity: Activity,
        accentColor: Int = 0xFFFFFFFF.toInt()
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_credits, null)
        val tvVersion: TextView = root.findViewById(R.id.tvCreditsVersion)
        val btnClose: TextView = root.findViewById(R.id.btnCreditsClose)

        tvVersion.text = "v${BuildConfig.VERSION_NAME}"
        btnClose.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnClose, scale = 1.015f)
        btnClose.setOnClickListener { dialog.dismiss() }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 500, maxFraction = 0.75f)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnClose.post { btnClose.requestFocus() }
        return dialog
    }

    fun showSearchDialog(
        activity: Activity,
        channels: List<Channel>,
        logoLoader: LogoLoader,
        epgManager: EpgManager? = null,
        playingUrl: String?,
        favoriteUrls: Set<String>,
        pinnedUrls: Set<String> = emptySet(),
        largeText: Boolean = false,
        accentColor: Int = 0xFFFFFFFF.toInt(),
        onChannelSelected: (Channel) -> Unit
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_search, null)
        val etQuery: EditText = root.findViewById(R.id.etSearchQuery)
        val rvResults: RecyclerView = root.findViewById(R.id.rvSearchResults)
        val tvEmpty: TextView = root.findViewById(R.id.tvSearchEmpty)

        val adapter = ChannelAdapter(
            logoLoader = logoLoader,
            epgManager = epgManager,
            onChannelClick = { channel, _ ->
                dialog.dismiss()
                onChannelSelected(channel)
            },
            onChannelLongClick = { _, _ -> }
        )
        adapter.setLargeText(largeText)
        adapter.setAccentColor(accentColor)

        rvResults.layoutManager = SafeLinearLayoutManager(activity)
        rvResults.adapter = adapter
        rvResults.itemAnimator = null

        fun applyFilter(rawQuery: String) {
            val q = rawQuery.trim().lowercase(Locale.ROOT)
            val filtered = if (q.isEmpty()) {
                channels
            } else {
                channels.filter {
                    it.name.lowercase(Locale.ROOT).contains(q) ||
                        it.category.lowercase(Locale.ROOT).contains(q)
                }
            }
            adapter.submitList(filtered, playingUrl, favoriteUrls, pinnedUrls)
            tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        }

        applyFilter("")

        etQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val dm = activity.resources.displayMetrics
        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 560, maxFraction = 0.86f)
        val heightPx = minOf((460 * dm.density).toInt(), computeMaxHeightPx(activity, maxFraction = 0.86f))

        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, heightPx)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        etQuery.post { etQuery.requestFocus() }
        return dialog
    }

    fun showM3uInputDialog(
        activity: Activity,
        accentColor: Int = 0xFFFFFFFF.toInt(),
        onAddUrl: (String) -> Unit
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_input_url, null)
        val etUrl: EditText = root.findViewById(R.id.etM3uUrl)
        val btnCancel: TextView = root.findViewById(R.id.btnM3uCancel)
        val btnAdd: TextView = root.findViewById(R.id.btnM3uAdd)

        btnCancel.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnAdd.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnCancel, scale = 1.015f)
        TvFocusAnimator.attach(btnAdd, scale = 1.015f)

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnAdd.setOnClickListener {
            val url = etUrl.text?.toString()?.trim().orEmpty()
            dialog.dismiss()
            onAddUrl(url)
        }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 520, maxFraction = 0.84f)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        etUrl.post { etUrl.requestFocus() }
        return dialog
    }

    fun showUpdateDialog(
        activity: Activity,
        updateInfo: AppUpdateInfo,
        updateManager: UpdateManager,
        executor: ExecutorService,
        mainHandler: Handler,
        accentColor: Int = 0xFFFFFFFF.toInt(),
        onSaveToDownloadsRequested: (File, (String, Boolean) -> Unit) -> Unit,
        onMessage: (String, Boolean) -> Unit
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_update, null)
        val tvTitle: TextView = root.findViewById(R.id.tvUpdateTitle)
        val tvNotes: TextView = root.findViewById(R.id.tvUpdateNotes)
        val pbDownload: ProgressBar = root.findViewById(R.id.pbUpdateDownload)
        val tvStatus: TextView = root.findViewById(R.id.tvUpdateStatus)
        val btnLater: TextView = root.findViewById(R.id.btnUpdateLater)
        val btnNow: TextView = root.findViewById(R.id.btnUpdateNow)
        val helperRow: LinearLayout = root.findViewById(R.id.updateHelperButtonsRow)
        val btnOpenSettings: TextView = root.findViewById(R.id.btnUpdateOpenSettings)
        val btnSaveDownloads: TextView = root.findViewById(R.id.btnUpdateSaveDownloads)

        tvTitle.text = activity.getString(R.string.update_title, updateInfo.versionName)
        tvNotes.text = updateInfo.notes.ifEmpty { updateInfo.versionName }
        pbDownload.progressDrawable = AccentTheme.createProgressDrawable(activity, accentColor)
        btnLater.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnNow.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnOpenSettings.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnSaveDownloads.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)

        TvFocusAnimator.attach(btnLater, scale = 1.015f)
        TvFocusAnimator.attach(btnNow, scale = 1.015f)
        TvFocusAnimator.attach(btnOpenSettings, scale = 1.015f)
        TvFocusAnimator.attach(btnSaveDownloads, scale = 1.015f)

        var isDownloading = false
        var verifiedApkFile: File? = null

        fun setButtonsEnabled(enabled: Boolean) {
            btnNow.isEnabled = enabled
            btnLater.isEnabled = enabled
            btnOpenSettings.isEnabled = enabled
            btnSaveDownloads.isEnabled = enabled
            val alpha = if (enabled) 1f else 0.5f
            btnNow.alpha = alpha
            btnLater.alpha = alpha
            btnOpenSettings.alpha = alpha
            btnSaveDownloads.alpha = alpha
        }

        fun showStatus(message: String, isError: Boolean) {
            tvStatus.visibility = View.VISIBLE
            tvStatus.text = message
            tvStatus.setTextColor(
                if (isError) ContextCompat.getColor(activity, R.color.error_red)
                else ContextCompat.getColor(activity, R.color.text_primary)
            )
        }

        fun launchVerifiedInstaller(apkFile: File) {
            verifiedApkFile = apkFile
            setButtonsEnabled(true)
            helperRow.visibility = View.VISIBLE
            when (updateManager.installApk(activity, apkFile)) {
                UpdateManager.InstallResult.LAUNCHED -> {
                    showStatus(activity.getString(R.string.update_installer_launched), isError = false)
                    btnSaveDownloads.post { btnSaveDownloads.requestFocus() }
                }
                UpdateManager.InstallResult.FAILED -> {
                    val msg = activity.getString(R.string.update_install_blocked)
                    showStatus(msg, isError = true)
                    onMessage(msg, true)
                    btnSaveDownloads.post { btnSaveDownloads.requestFocus() }
                }
            }
        }

        btnLater.setOnClickListener {
            if (!isDownloading) dialog.dismiss()
        }

        btnOpenSettings.setOnClickListener {
            if (isDownloading) return@setOnClickListener
            val opened = updateManager.openHiddenInstallSettings(activity)
            if (opened) {
                showStatus(activity.getString(R.string.update_settings_opened), isError = false)
            } else {
                val msg = activity.getString(R.string.update_settings_unavailable)
                showStatus(msg, isError = true)
                onMessage(msg, true)
            }
        }

        btnSaveDownloads.setOnClickListener {
            if (isDownloading) return@setOnClickListener
            val apk = verifiedApkFile ?: return@setOnClickListener
            onSaveToDownloadsRequested(apk) { msg, isErr ->
                if (!activity.isFinishing && !activity.isDestroyed) {
                    showStatus(msg, isError = isErr)
                }
                onMessage(msg, isErr)
            }
        }

        btnNow.setOnClickListener {
            if (isDownloading) return@setOnClickListener
            val alreadyVerified = verifiedApkFile
            if (alreadyVerified != null && alreadyVerified.exists()) {
                launchVerifiedInstaller(alreadyVerified)
                return@setOnClickListener
            }

            isDownloading = true
            setButtonsEnabled(false)
            pbDownload.visibility = View.VISIBLE
            pbDownload.progress = 0
            tvStatus.visibility = View.VISIBLE
            tvStatus.setTextColor(accentColor)
            tvStatus.text = activity.getString(R.string.update_downloading, 0)

            executor.execute {
                val result = updateManager.downloadApk(updateInfo.apkUrl, updateInfo.sha256) { pct ->
                    mainHandler.post {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            pbDownload.progress = pct
                            tvStatus.text = activity.getString(R.string.update_downloading, pct)
                        }
                    }
                }
                mainHandler.post {
                    if (activity.isFinishing || activity.isDestroyed) return@post
                    isDownloading = false
                    when (result.status) {
                        UpdateManager.DownloadStatus.SUCCESS -> {
                            val apkFile = result.file
                            if (apkFile == null) {
                                setButtonsEnabled(true)
                                showStatus(activity.getString(R.string.update_download_failed), isError = true)
                                btnNow.requestFocus()
                                return@post
                            }
                            launchVerifiedInstaller(apkFile)
                        }
                        UpdateManager.DownloadStatus.CHECKSUM_MISMATCH -> {
                            val msg = activity.getString(R.string.update_checksum_mismatch)
                            setButtonsEnabled(true)
                            showStatus(msg, isError = true)
                            onMessage(msg, true)
                            btnNow.requestFocus()
                        }
                        UpdateManager.DownloadStatus.INVALID_URL -> {
                            val msg = activity.getString(R.string.update_invalid_url)
                            setButtonsEnabled(true)
                            showStatus(msg, isError = true)
                            onMessage(msg, true)
                            btnNow.requestFocus()
                        }
                        UpdateManager.DownloadStatus.INVALID_APK -> {
                            setButtonsEnabled(true)
                            showStatus(activity.getString(R.string.update_invalid_apk), isError = true)
                            btnNow.requestFocus()
                        }
                        UpdateManager.DownloadStatus.NETWORK_ERROR -> {
                            setButtonsEnabled(true)
                            showStatus(activity.getString(R.string.update_download_failed), isError = true)
                            btnNow.requestFocus()
                        }
                    }
                }
            }
        }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 520, maxFraction = 0.86f)
        dialog.setCancelable(true)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnNow.post { btnNow.requestFocus() }
        return dialog
    }

    fun showQrRemoteDialog(
        activity: Activity,
        isEnabled: Boolean,
        sessionToken: String?,
        sessionPin: String?,
        accentColor: Int = 0xFFFFFFFF.toInt(),
        onToggleEnabled: (Boolean) -> Unit
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_qr_remote, null)
        val ivQr: ImageView = root.findViewById(R.id.ivQrCode)
        val tvUrl: TextView = root.findViewById(R.id.tvQrUrl)
        val tvPin: TextView = root.findViewById(R.id.tvQrPin)
        val btnToggle: TextView = root.findViewById(R.id.btnQrToggle)
        val btnClose: TextView = root.findViewById(R.id.btnQrClose)

        btnToggle.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnClose.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnToggle, scale = 1.015f)
        TvFocusAnimator.attach(btnClose, scale = 1.015f)

        var enabled = isEnabled

        fun renderState() {
            val ip = WebRemoteServer.getLocalIpAddress()
            if (!enabled) {
                ivQr.visibility = View.GONE
                tvPin.visibility = View.GONE
                tvUrl.text = activity.getString(R.string.qr_server_off)
                tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.text_muted))
                btnToggle.text = activity.getString(R.string.qr_toggle_on)
            } else if (ip == null) {
                ivQr.visibility = View.GONE
                tvPin.visibility = View.GONE
                tvUrl.text = activity.getString(R.string.qr_no_network)
                tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.error_red))
                btnToggle.text = activity.getString(R.string.qr_toggle_off)
            } else {
                val displayUrl = "http://$ip:${WebRemoteServer.DEFAULT_PORT}"
                val qrPayload = if (!sessionToken.isNullOrBlank()) {
                    "$displayUrl/?token=$sessionToken"
                } else {
                    displayUrl
                }
                val bmp = QrCodeGenerator.generate(qrPayload, 280)
                if (bmp != null) {
                    ivQr.setImageBitmap(bmp)
                    ivQr.visibility = View.VISIBLE
                } else {
                    ivQr.visibility = View.GONE
                }
                tvUrl.text = displayUrl
                tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                if (!sessionPin.isNullOrBlank()) {
                    tvPin.text = activity.getString(R.string.qr_pin_label, sessionPin)
                    tvPin.visibility = View.VISIBLE
                } else {
                    tvPin.visibility = View.GONE
                }
                btnToggle.text = activity.getString(R.string.qr_toggle_off)
            }
        }

        renderState()

        btnToggle.setOnClickListener {
            enabled = !enabled
            onToggleEnabled(enabled)
            renderState()
        }
        btnClose.setOnClickListener { dialog.dismiss() }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 500, maxFraction = 0.84f)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnClose.post { btnClose.requestFocus() }
        return dialog
    }
}
