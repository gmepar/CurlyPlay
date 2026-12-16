package io.github.gmepar.curlyplay.ui

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.graphics.Typeface
import android.os.Handler
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.BuildConfig
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.data.DeviceProfile
import io.github.gmepar.curlyplay.data.EpgManager
import io.github.gmepar.curlyplay.data.LogoLoader
import io.github.gmepar.curlyplay.data.UpdateManager
import io.github.gmepar.curlyplay.model.AppUpdateInfo
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.EpgProgram
import io.github.gmepar.curlyplay.player.CatchUpHelper
import io.github.gmepar.curlyplay.remote.QrCodeGenerator
import io.github.gmepar.curlyplay.remote.WebRemoteServer
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService

object MenuDialogs {

    enum class ActiveToggleSurface {
        NONE,
        DRAWER,
        DRAWER_FAVORITES,
        EPG_GRID,
        ON_NOW,
        SETTINGS_HUB,
        SEARCH,
        QR_REMOTE,
        QUICK_BAR,
        RECENT_STRIP,
        CHANNEL_SCHEDULE,
        PROGRAM_DETAIL,
        LIST_MENU,
        OTHER_DIALOG
    }

    @Volatile
    private var cachedDeviceProfile: DeviceProfile? = null

    fun setDeviceProfile(profile: DeviceProfile) {
        cachedDeviceProfile = profile
    }

    fun recommendedViewCacheSize(minSize: Int = 8): Int {
        return (cachedDeviceProfile?.recyclerViewCacheSize ?: 8).coerceAtLeast(minSize)
    }

    private data class DialogEntry(
        val ref: WeakReference<Dialog>,
        val surface: ActiveToggleSurface
    )

    var activeSurfaceThemeId: Int = SurfaceTheme.THEME_SLATE

    @Volatile
    var onDialogShortcutKey: ((surface: ActiveToggleSurface, dialog: Dialog, keyCode: Int, event: KeyEvent) -> Boolean)? = null

    @Volatile
    private var activeInputRef: WeakReference<EditText>? = null
    @Volatile
    private var activeInputSubmitAction: (() -> Unit)? = null
    @Volatile
    private var activeEpgRefreshAction: (() -> Unit)? = null
    private val activeDialogs = ArrayList<DialogEntry>()

    fun notifyEpgRefreshed() {
        try {
            activeEpgRefreshAction?.invoke()
        } catch (_: Throwable) {
            // Safe UI refresh callback
        }
    }

    fun registerActiveDialog(
        dialog: Dialog,
        surface: ActiveToggleSurface = ActiveToggleSurface.OTHER_DIALOG
    ) {
        activeDialogs.removeAll { entry ->
            val d = entry.ref.get()
            d == null || d === dialog || !d.isShowing
        }
        activeDialogs.add(DialogEntry(WeakReference(dialog), surface))
    }

    fun hasOpenSurface(surface: ActiveToggleSurface): Boolean {
        activeDialogs.removeAll { entry ->
            val d = entry.ref.get()
            d == null || !d.isShowing
        }
        return activeDialogs.any { it.surface == surface }
    }

    fun hasAnyDialogShowing(): Boolean {
        activeDialogs.removeAll { entry ->
            val d = entry.ref.get()
            d == null || !d.isShowing
        }
        return activeDialogs.isNotEmpty()
    }

    fun dismissAllDialogs() {
        val snapshot = activeDialogs.toList()
        activeDialogs.clear()
        for (entry in snapshot.asReversed()) {
            val d = entry.ref.get()
            if (d != null && d.isShowing) {
                try {
                    d.dismiss()
                } catch (_: Throwable) {
                    // Safe teardown
                }
            }
        }
    }

    fun attachShortcutKeyListener(
        dialog: Dialog,
        surface: ActiveToggleSurface,
        delegate: DialogInterface.OnKeyListener? = null
    ) {
        dialog.setOnKeyListener { d, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER -> TvFocusAnimator.onSelectSound?.invoke()
                    KeyEvent.KEYCODE_BACK,
                    KeyEvent.KEYCODE_ESCAPE -> TvFocusAnimator.onBackSound?.invoke()
                }
                if (onDialogShortcutKey?.invoke(surface, dialog, keyCode, event) == true) {
                    return@setOnKeyListener true
                }
            }
            val handled = delegate?.onKey(d, keyCode, event) ?: false
            if (!handled && keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    d.dismiss()
                }
                return@setOnKeyListener true
            }
            handled
        }
    }

    fun dispatchKeyToActiveDialog(keyCode: Int): Boolean {
        while (activeDialogs.isNotEmpty()) {
            val top = activeDialogs.last().ref.get()
            if (top == null || !top.isShowing) {
                activeDialogs.removeAt(activeDialogs.lastIndex)
                continue
            }
            return try {
                if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    top.dismiss()
                    true
                } else {
                    val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
                    val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
                    val handledDown = top.dispatchKeyEvent(down)
                    val handledUp = top.dispatchKeyEvent(up)
                    handledDown || handledUp || true
                }
            } catch (_: Throwable) {
                false
            }
        }
        return false
    }

    private fun createDialog(
        activity: Activity,
        surface: ActiveToggleSurface = ActiveToggleSurface.OTHER_DIALOG
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        dialog.setCanceledOnTouchOutside(true)
        registerActiveDialog(dialog, surface)
        attachShortcutKeyListener(dialog, surface, null)
        return dialog
    }

    fun getActiveInputEditText(): EditText? {
        val et = activeInputRef?.get() ?: return null
        return if (et.isAttachedToWindow) et else null
    }

    fun applyRemoteKeyboardInput(text: String, submit: Boolean): Boolean {
        val et = getActiveInputEditText() ?: return false
        et.setText(text)
        et.setSelection(et.text?.length ?: 0)
        if (submit) {
            activeInputSubmitAction?.invoke()
        }
        return true
    }

    private fun registerActiveInput(
        dialog: Dialog,
        editText: EditText,
        onSubmit: (() -> Unit)? = null
    ) {
        activeInputRef = WeakReference(editText)
        activeInputSubmitAction = onSubmit
        dialog.setOnDismissListener {
            if (activeInputRef?.get() === editText) {
                activeInputRef = null
                activeInputSubmitAction = null
            }
        }
    }

    private fun applySurface(activity: Activity, root: View) {
        root.background = SurfaceTheme.createDialogDrawable(activity, activeSurfaceThemeId)
        root.outlineProvider = ViewOutlineProvider.BACKGROUND
        root.clipToOutline = true
    }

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
                TvFocusAnimator.attach(itemView, scale = 1.0f)
                itemView.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION || pos !in options.indices) return@setOnClickListener
                    TvFocusAnimator.onSelectSound?.invoke()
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
        val dialog = createDialog(activity, ActiveToggleSurface.LIST_MENU)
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
        rvOptions.setHasFixedSize(true)
        rvOptions.setItemViewCacheSize(recommendedViewCacheSize())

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

        applySurface(activity, root)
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
        onChannelArchive: (Channel) -> Unit,
        onChannelSchedule: ((Channel, (() -> Unit)?) -> Unit)? = null
    ): Dialog {
        val dialog = createDialog(activity, ActiveToggleSurface.EPG_GRID)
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
        var focusedPosition: Int = 0
        val tabViews = ArrayList<TextView>(safeCats.size)
        var pendingTabIdx = -1
        val gridStepper = VerticalFocusStepper(rvGrid)

        fun openScheduleForChannel(ch: Channel, restorePos: Int) {
            if (onChannelSchedule == null) return
            onChannelSchedule.invoke(ch) {
                val count = rvGrid.adapter?.itemCount ?: 0
                if (dialog.isShowing && restorePos in 0 until count) {
                    rvGrid.post {
                        rvGrid.findViewHolderForAdapterPosition(restorePos)?.itemView?.requestFocus()
                    }
                }
            }
        }

        val adapter = EpgGridAdapter(
            logoLoader = logoLoader,
            epgManager = epgManager,
            onChannelClick = { ch ->
                dialog.dismiss()
                onChannelSelected(ch)
            },
            onChannelArchive = { ch ->
                val restorePos = focusedPosition
                val currentProg = epgManager.getCurrentAndNext(ch.epgId, channelName = ch.name).first
                if (currentProg != null) {
                    showProgramDetailDialog(
                        activity = activity,
                        channel = ch,
                        program = currentProg,
                        isLive = true,
                        logoLoader = logoLoader,
                        accentColor = accentColor,
                        onWatchNow = {
                            dialog.dismiss()
                            onChannelSelected(ch)
                        },
                        onOpenArchive = {
                            onChannelArchive(ch)
                        },
                        onOpenSchedule = onChannelSchedule?.let {
                            { openScheduleForChannel(ch, restorePos) }
                        }
                    )
                } else if (onChannelSchedule != null) {
                    openScheduleForChannel(ch, restorePos)
                } else {
                    onChannelArchive(ch)
                }
            },
            onRowFocused = { ch, pos ->
                focusedChannel = ch
                focusedPosition = pos
                gridStepper.onItemFocused(pos)
            }
        )

        rvGrid.layoutManager = SafeLinearLayoutManager(activity)
        rvGrid.adapter = adapter
        rvGrid.itemAnimator = null
        rvGrid.setHasFixedSize(true)
        rvGrid.setItemViewCacheSize(recommendedViewCacheSize(minSize = 10))

        fun selectTab(index: Int, focusRows: Boolean) {
            gridStepper.reset()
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
                val lm = rvGrid.layoutManager as? SafeLinearLayoutManager
                val offset = (rvGrid.height / 3).coerceAtLeast(0)
                if (lm != null && offset > 0) {
                    lm.scrollToPositionWithOffset(targetIdx, offset)
                } else {
                    rvGrid.scrollToPosition(targetIdx)
                }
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
            TvFocusAnimator.attach(tab, scale = 1.0f) { hasFocus ->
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
            gridStepper.reset()
        }

        attachShortcutKeyListener(
            dialog = dialog,
            surface = ActiveToggleSurface.EPG_GRID,
            delegate = DialogInterface.OnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            val inTabs = tabViews.any { it.hasFocus() }
                            val focusedChild = rvGrid.focusedChild
                            if (!inTabs && focusedChild != null && event.repeatCount == 0) {
                                val pos = rvGrid.getChildAdapterPosition(focusedChild).coerceAtLeast(0)
                                val ch = adapter.channelAt(pos) ?: focusedChannel
                                if (ch != null && onChannelSchedule != null) {
                                    openScheduleForChannel(ch, pos)
                                    return@OnKeyListener true
                                }
                            }
                        }
                        KeyEvent.KEYCODE_MENU,
                        KeyEvent.KEYCODE_INFO -> {
                            val ch = focusedChannel
                            if (ch != null) {
                                val restorePos = focusedPosition
                                val currentProg = epgManager.getCurrentAndNext(ch.epgId, channelName = ch.name).first
                                if (currentProg != null) {
                                    showProgramDetailDialog(
                                        activity = activity,
                                        channel = ch,
                                        program = currentProg,
                                        isLive = true,
                                        logoLoader = logoLoader,
                                        accentColor = accentColor,
                                        onWatchNow = {
                                            dialog.dismiss()
                                            onChannelSelected(ch)
                                        },
                                        onOpenArchive = {
                                            onChannelArchive(ch)
                                        },
                                        onOpenSchedule = onChannelSchedule?.let {
                                            { openScheduleForChannel(ch, restorePos) }
                                        }
                                    )
                                } else if (onChannelSchedule != null) {
                                    openScheduleForChannel(ch, restorePos)
                                } else {
                                    onChannelArchive(ch)
                                }
                                return@OnKeyListener true
                            }
                        }
                        KeyEvent.KEYCODE_PAGE_UP,
                        KeyEvent.KEYCODE_CHANNEL_UP,
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (rvGrid.focusedChild != null || gridStepper.hasPendingFocus()) {
                                return@OnKeyListener gridStepper.step(-10, isRepeating = event.repeatCount > 0)
                            }
                        }
                        KeyEvent.KEYCODE_PAGE_DOWN,
                        KeyEvent.KEYCODE_CHANNEL_DOWN,
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            if (rvGrid.focusedChild != null || gridStepper.hasPendingFocus()) {
                                return@OnKeyListener gridStepper.step(10, isRepeating = event.repeatCount > 0)
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (!tabViews.any { it.hasFocus() } &&
                                (rvGrid.focusedChild != null || gridStepper.hasPendingFocus())
                            ) {
                                return@OnKeyListener gridStepper.step(
                                    delta = -1,
                                    isRepeating = event.repeatCount > 0,
                                    onEscapeTop = {
                                        tabViews.getOrNull(activeTabIdx)?.requestFocus()
                                        true
                                    }
                                )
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
                                    gridStepper.reset()
                                    rvGrid.scrollToPosition(0)
                                    rvGrid.post {
                                        rvGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                                    }
                                    return@OnKeyListener true
                                }
                            } else if (rvGrid.focusedChild != null || gridStepper.hasPendingFocus()) {
                                return@OnKeyListener gridStepper.step(1, isRepeating = event.repeatCount > 0)
                            }
                        }
                    }
                }
                false
            }
        )

        val dm = activity.resources.displayMetrics
        val overscanPx = (48 * dm.density).toInt()
        val dialogW = minOf((dm.widthPixels * 0.92f).toInt(), dm.widthPixels - overscanPx)
        val dialogH = minOf((dm.heightPixels * 0.88f).toInt(), dm.heightPixels - overscanPx)

        val refreshGridAction: () -> Unit = {
            if (dialog.isShowing) {
                val nowRefresh = System.currentTimeMillis()
                tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowRefresh))
                if (adapter.itemCount > 0) {
                    adapter.notifyItemRangeChanged(0, adapter.itemCount)
                }
            }
        }
        activeEpgRefreshAction = refreshGridAction
        dialog.setOnDismissListener {
            if (activeEpgRefreshAction === refreshGridAction) activeEpgRefreshAction = null
        }

        applySurface(activity, root)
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

    fun showProgramDetailDialog(
        activity: Activity,
        channel: Channel,
        program: EpgProgram,
        isLive: Boolean,
        logoLoader: LogoLoader,
        accentColor: Int = 0xFFFFFFFF.toInt(),
        onWatchNow: () -> Unit,
        onOpenArchive: (() -> Unit)? = null,
        onOpenSchedule: (() -> Unit)? = null,
        onPlayCatchUp: (() -> Unit)? = null
    ): Dialog {
        val dialog = createDialog(activity, ActiveToggleSurface.PROGRAM_DETAIL)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_program_detail, null)
        val ivLogo: ImageView = root.findViewById(R.id.ivDetailLogo)
        val tvFallback: TextView = root.findViewById(R.id.tvDetailLogoFallback)
        val tvChannel: TextView = root.findViewById(R.id.tvDetailChannel)
        val pillLive: LinearLayout = root.findViewById(R.id.pillDetailLive)
        val tvTimeDuration: TextView = root.findViewById(R.id.tvDetailTimeDuration)
        val tvCategory: TextView = root.findViewById(R.id.tvDetailCategory)
        val tvTitle: TextView = root.findViewById(R.id.tvDetailTitle)
        val tvDesc: TextView = root.findViewById(R.id.tvDetailDescription)
        val btnClose: TextView = root.findViewById(R.id.btnDetailClose)
        val btnSchedule: TextView = root.findViewById(R.id.btnDetailSchedule)
        val btnArchive: TextView = root.findViewById(R.id.btnDetailArchive)
        val btnWatch: TextView = root.findViewById(R.id.btnDetailWatch)

        tvFallback.text = if (channel.number > 0) {
            channel.number.toString()
        } else {
            channel.name.take(2).uppercase(Locale.getDefault())
        }
        logoLoader.load(channel.logo, ivLogo, tvFallback, channel.name, accentColor)
        tvChannel.text = if (channel.number > 0) "#${channel.number} · ${channel.name}" else channel.name
        tvTitle.text = program.title

        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val durMin = (((program.endMs - program.startMs).coerceAtLeast(60_000L) + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
        val durText = activity.getString(R.string.program_duration_min, durMin)
        tvTimeDuration.text = "${fmt.format(Date(program.startMs))}–${fmt.format(Date(program.endMs))} · $durText"

        pillLive.visibility = if (isLive) View.VISIBLE else View.GONE
        val catLabel = program.category.ifBlank { channel.category }
        if (catLabel.isNotBlank()) {
            tvCategory.text = catLabel
            tvCategory.visibility = View.VISIBLE
        } else {
            tvCategory.visibility = View.GONE
        }

        tvDesc.text = program.description.ifBlank { activity.getString(R.string.program_no_description) }
        val isCatchUpPlayable = !isLive && onPlayCatchUp != null &&
            CatchUpHelper.canPlayProgramCatchUp(channel, program)
        btnWatch.text = activity.getString(
            when {
                isCatchUpPlayable -> R.string.program_watch_catchup
                isLive -> R.string.program_watch_now
                else -> R.string.program_go_to_channel
            }
        )

        btnClose.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnSchedule.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnArchive.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnWatch.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnClose, scale = 1.0f)
        TvFocusAnimator.attach(btnSchedule, scale = 1.0f)
        TvFocusAnimator.attach(btnArchive, scale = 1.0f)
        TvFocusAnimator.attach(btnWatch, scale = 1.0f)

        btnClose.setOnClickListener { dialog.dismiss() }
        btnWatch.setOnClickListener {
            dialog.dismiss()
            if (isCatchUpPlayable) {
                onPlayCatchUp?.invoke()
            } else {
                onWatchNow()
            }
        }
        if (onOpenSchedule != null) {
            btnSchedule.visibility = View.VISIBLE
            btnSchedule.setOnClickListener {
                dialog.dismiss()
                onOpenSchedule()
            }
        } else {
            btnSchedule.visibility = View.GONE
        }
        val showArchiveBtn = onOpenArchive != null && CatchUpHelper.supportsCatchUp(channel)
        if (showArchiveBtn) {
            btnArchive.visibility = View.VISIBLE
            btnArchive.setOnClickListener {
                dialog.dismiss()
                onOpenArchive?.invoke()
            }
        } else {
            btnArchive.visibility = View.GONE
        }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 620, maxFraction = 0.88f)
        val maxHeightPx = computeMaxHeightPx(activity, maxFraction = 0.86f)
        applySurface(activity, root)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        root.post {
            if (root.height > maxHeightPx) {
                dialog.window?.setLayout(widthPx, maxHeightPx)
            }
        }
        TvFocusAnimator.animateDialogEnter(root)
        btnWatch.post { btnWatch.requestFocus() }
        return dialog
    }

    fun showChannelScheduleDialog(
        activity: Activity,
        channel: Channel,
        epgManager: EpgManager,
        logoLoader: LogoLoader,
        accentColor: Int = 0xFFFFFFFF.toInt(),
        largeText: Boolean = false,
        onTuneChannel: () -> Unit,
        onOpenArchive: (() -> Unit)? = null,
        onPlayCatchUp: ((EpgProgram) -> Unit)? = null,
        onDismiss: (() -> Unit)? = null
    ): Dialog {
        val dialog = createDialog(activity, ActiveToggleSurface.CHANNEL_SCHEDULE)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_channel_schedule, null)
        val ivLogo: ImageView = root.findViewById(R.id.ivScheduleLogo)
        val tvFallback: TextView = root.findViewById(R.id.tvScheduleLogoFallback)
        val tvChannel: TextView = root.findViewById(R.id.tvScheduleChannel)
        val tvClock: TextView = root.findViewById(R.id.tvScheduleClock)
        val rvSchedule: RecyclerView = root.findViewById(R.id.rvChannelSchedule)
        val tvEmpty: TextView = root.findViewById(R.id.tvScheduleEmpty)

        val nowMs = System.currentTimeMillis()
        tvFallback.text = if (channel.number > 0) {
            channel.number.toString()
        } else {
            channel.name.take(2).uppercase(Locale.getDefault())
        }
        logoLoader.load(channel.logo, ivLogo, tvFallback, channel.name, accentColor)
        tvChannel.text = if (channel.number > 0) "#${channel.number} · ${channel.name}" else channel.name
        tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs))

        val entries = epgManager.getChannelSchedule48h(
            epgId = channel.epgId,
            todayLabel = activity.getString(R.string.schedule_today),
            tomorrowLabel = activity.getString(R.string.schedule_tomorrow),
            nowMs = nowMs,
            channelName = channel.name
        )

        val hasCatchUp = CatchUpHelper.supportsCatchUp(channel)
        var scheduleStepper: VerticalFocusStepper? = null
        val adapter = ChannelScheduleAdapter(
            onProgramClick = { prog, isLive ->
                val canCatchUp = !isLive && onPlayCatchUp != null &&
                    CatchUpHelper.canPlayProgramCatchUp(channel, prog, nowMs)
                showProgramDetailDialog(
                    activity = activity,
                    channel = channel,
                    program = prog,
                    isLive = isLive,
                    logoLoader = logoLoader,
                    accentColor = accentColor,
                    onWatchNow = {
                        dialog.dismiss()
                        onTuneChannel()
                    },
                    onOpenArchive = if (hasCatchUp) onOpenArchive else null,
                    onPlayCatchUp = if (canCatchUp) {
                        {
                            dialog.dismiss()
                            onPlayCatchUp?.invoke(prog)
                        }
                    } else {
                        null
                    }
                )
            },
            onProgramFocused = { pos ->
                scheduleStepper?.onItemFocused(pos)
            }
        )

        rvSchedule.layoutManager = SafeLinearLayoutManager(activity)
        rvSchedule.adapter = adapter
        rvSchedule.itemAnimator = null
        rvSchedule.setHasFixedSize(true)
        rvSchedule.setItemViewCacheSize(recommendedViewCacheSize(minSize = 10))
        scheduleStepper = VerticalFocusStepper(
            recyclerView = rvSchedule,
            resolveTarget = { raw, preferDown ->
                adapter.findNearestFocusablePosition(raw, preferDown = preferDown)
            }
        )
        adapter.submitList(entries, accentColor, largeText, hasCatchUp = hasCatchUp, nowMs = nowMs)
        tvEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE

        dialog.setOnDismissListener {
            scheduleStepper.reset()
            onDismiss?.invoke()
        }

        attachShortcutKeyListener(
            dialog = dialog,
            surface = ActiveToggleSurface.CHANNEL_SCHEDULE,
            delegate = DialogInterface.OnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.repeatCount == 0) {
                        dialog.dismiss()
                        return@OnKeyListener true
                    }
                    if (adapter.itemCount > 0) {
                        val delta = when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP -> -1
                            KeyEvent.KEYCODE_DPAD_DOWN -> 1
                            KeyEvent.KEYCODE_PAGE_UP,
                            KeyEvent.KEYCODE_CHANNEL_UP,
                            KeyEvent.KEYCODE_MEDIA_REWIND -> -10
                            KeyEvent.KEYCODE_PAGE_DOWN,
                            KeyEvent.KEYCODE_CHANNEL_DOWN,
                            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> 10
                            else -> 0
                        }
                        if (delta != 0 && (rvSchedule.focusedChild != null || scheduleStepper.hasPendingFocus())) {
                            return@OnKeyListener scheduleStepper.step(delta, isRepeating = event.repeatCount > 0)
                        }
                    }
                }
                false
            }
        )

        val dm = activity.resources.displayMetrics
        val overscanPx = (48 * dm.density).toInt()
        val dialogW = minOf((dm.widthPixels * 0.84f).toInt(), (760 * dm.density).toInt(), dm.widthPixels - overscanPx)
        val dialogH = minOf((dm.heightPixels * 0.86f).toInt(), dm.heightPixels - overscanPx)

        applySurface(activity, root)
        dialog.setContentView(root)
        dialog.window?.setLayout(dialogW, dialogH)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)

        if (entries.isNotEmpty()) {
            val startIdx = adapter.findInitialFocusPosition(nowMs)
            rvSchedule.post {
                val lm = rvSchedule.layoutManager as? SafeLinearLayoutManager
                val offset = (rvSchedule.height / 3).coerceAtLeast(0)
                if (lm != null && offset > 0) {
                    lm.scrollToPositionWithOffset(startIdx, offset)
                } else {
                    rvSchedule.scrollToPosition(startIdx)
                }
                rvSchedule.post {
                    rvSchedule.findViewHolderForAdapterPosition(startIdx)?.itemView?.requestFocus()
                }
            }
        }
        return dialog
    }

    fun showOnNowDialog(
        activity: Activity,
        channels: List<Channel>,
        logoLoader: LogoLoader,
        epgManager: EpgManager,
        playingUrl: String?,
        accentColor: Int,
        largeText: Boolean,
        onChannelSelected: (Channel) -> Unit
    ): Dialog {
        val dialog = createDialog(activity, ActiveToggleSurface.ON_NOW)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_on_now, null)
        val tvClock: TextView = root.findViewById(R.id.tvOnNowClock)
        val tabsScroll: HorizontalScrollView = root.findViewById(R.id.onNowTabsScroll)
        val tabsContainer: LinearLayout = root.findViewById(R.id.onNowTabsContainer)
        val rvOnNow: RecyclerView = root.findViewById(R.id.rvOnNow)
        val tvEmpty: TextView = root.findViewById(R.id.tvOnNowEmpty)

        val nowMs = System.currentTimeMillis()
        tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs))

        var tabs: List<Pair<String, List<OnNowAdapter.Entry>>> = emptyList()

        fun rebuildTabs(tsMs: Long) {
            val allLiveNow = epgManager.getLivePrograms(channels, tsMs).map { (ch, prog) ->
                OnNowAdapter.Entry(ch, prog)
            }
            val moviesNow = ArrayList<OnNowAdapter.Entry>()
            val docsNow = ArrayList<OnNowAdapter.Entry>()
            val sportsNow = ArrayList<OnNowAdapter.Entry>()
            val otherNow = ArrayList<OnNowAdapter.Entry>()

            for (entry in allLiveNow) {
                when (classifyOnNowBucket(entry.channel, entry.program)) {
                    ON_NOW_MOVIES -> moviesNow.add(entry)
                    ON_NOW_DOCS -> docsNow.add(entry)
                    ON_NOW_SPORTS -> sportsNow.add(entry)
                    else -> otherNow.add(entry)
                }
            }
            tabs = listOf(
                activity.getString(R.string.on_now_tab_all) to allLiveNow,
                activity.getString(R.string.on_now_tab_movies) to moviesNow,
                activity.getString(R.string.on_now_tab_docs) to docsNow,
                activity.getString(R.string.on_now_tab_sports) to sportsNow,
                activity.getString(R.string.on_now_tab_other) to otherNow
            )
        }
        rebuildTabs(nowMs)
        val allLive = tabs.first().second

        var activeTabIdx = 0
        var focusedEntry: OnNowAdapter.Entry? = null
        val tabViews = ArrayList<TextView>(tabs.size)
        var pendingTabIdx = -1
        val onNowStepper = VerticalFocusStepper(rvOnNow)

        val adapter = OnNowAdapter(
            logoLoader = logoLoader,
            onItemClick = { ch, _ ->
                dialog.dismiss()
                onChannelSelected(ch)
            },
            onItemDetail = { ch, prog ->
                showProgramDetailDialog(
                    activity = activity,
                    channel = ch,
                    program = prog,
                    isLive = true,
                    logoLoader = logoLoader,
                    accentColor = accentColor,
                    onWatchNow = {
                        dialog.dismiss()
                        onChannelSelected(ch)
                    },
                    onOpenSchedule = {
                        showChannelScheduleDialog(
                            activity = activity,
                            channel = ch,
                            epgManager = epgManager,
                            logoLoader = logoLoader,
                            accentColor = accentColor,
                            largeText = largeText,
                            onTuneChannel = {
                                dialog.dismiss()
                                onChannelSelected(ch)
                            }
                        )
                    }
                )
            },
            onRowFocused = { ch, prog, pos ->
                focusedEntry = OnNowAdapter.Entry(ch, prog)
                onNowStepper.onItemFocused(pos)
            }
        )

        rvOnNow.layoutManager = SafeLinearLayoutManager(activity)
        rvOnNow.adapter = adapter
        rvOnNow.itemAnimator = null
        rvOnNow.setHasFixedSize(true)
        rvOnNow.setItemViewCacheSize(recommendedViewCacheSize(minSize = 10))

        fun selectTab(index: Int, focusRows: Boolean) {
            onNowStepper.reset()
            activeTabIdx = index.coerceIn(0, tabs.lastIndex)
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
            val list = tabs[activeTabIdx].second
            adapter.submitList(list, playingUrl, accentColor, largeText)
            tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            if (focusRows && list.isNotEmpty()) {
                rvOnNow.scrollToPosition(0)
                rvOnNow.post {
                    rvOnNow.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            }
        }

        val tabSwitchRunnable = Runnable {
            if (pendingTabIdx in tabs.indices && pendingTabIdx != activeTabIdx && dialog.isShowing) {
                selectTab(pendingTabIdx, focusRows = false)
            }
        }

        val density = activity.resources.displayMetrics.density
        tabs.forEachIndexed { idx, (label, list) ->
            val tab = TextView(activity).apply {
                text = "$label (${list.size})"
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
            TvFocusAnimator.attach(tab, scale = 1.0f) { hasFocus ->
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
            onNowStepper.reset()
        }

        attachShortcutKeyListener(
            dialog = dialog,
            surface = ActiveToggleSurface.ON_NOW,
            delegate = DialogInterface.OnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_MENU,
                        KeyEvent.KEYCODE_INFO -> {
                            val item = focusedEntry
                            if (item != null) {
                                showProgramDetailDialog(
                                    activity = activity,
                                    channel = item.channel,
                                    program = item.program,
                                    isLive = true,
                                    logoLoader = logoLoader,
                                    accentColor = accentColor,
                                    onWatchNow = {
                                        dialog.dismiss()
                                        onChannelSelected(item.channel)
                                    },
                                    onOpenSchedule = {
                                        showChannelScheduleDialog(
                                            activity = activity,
                                            channel = item.channel,
                                            epgManager = epgManager,
                                            logoLoader = logoLoader,
                                            accentColor = accentColor,
                                            largeText = largeText,
                                            onTuneChannel = {
                                                dialog.dismiss()
                                                onChannelSelected(item.channel)
                                            }
                                        )
                                    }
                                )
                                return@OnKeyListener true
                            }
                        }
                        KeyEvent.KEYCODE_PAGE_UP,
                        KeyEvent.KEYCODE_CHANNEL_UP,
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (rvOnNow.focusedChild != null || onNowStepper.hasPendingFocus()) {
                                return@OnKeyListener onNowStepper.step(-10, isRepeating = event.repeatCount > 0)
                            }
                        }
                        KeyEvent.KEYCODE_PAGE_DOWN,
                        KeyEvent.KEYCODE_CHANNEL_DOWN,
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            if (rvOnNow.focusedChild != null || onNowStepper.hasPendingFocus()) {
                                return@OnKeyListener onNowStepper.step(10, isRepeating = event.repeatCount > 0)
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (!tabViews.any { it.hasFocus() } &&
                                (rvOnNow.focusedChild != null || onNowStepper.hasPendingFocus())
                            ) {
                                return@OnKeyListener onNowStepper.step(
                                    delta = -1,
                                    isRepeating = event.repeatCount > 0,
                                    onEscapeTop = {
                                        tabViews.getOrNull(activeTabIdx)?.requestFocus()
                                        true
                                    }
                                )
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (tabViews.any { it.hasFocus() }) {
                                root.removeCallbacks(tabSwitchRunnable)
                                if (pendingTabIdx in tabs.indices && pendingTabIdx != activeTabIdx) {
                                    selectTab(pendingTabIdx, focusRows = false)
                                    pendingTabIdx = -1
                                }
                                if (adapter.itemCount > 0) {
                                    onNowStepper.reset()
                                    rvOnNow.scrollToPosition(0)
                                    rvOnNow.post {
                                        rvOnNow.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                                    }
                                    return@OnKeyListener true
                                }
                            } else if (rvOnNow.focusedChild != null || onNowStepper.hasPendingFocus()) {
                                return@OnKeyListener onNowStepper.step(1, isRepeating = event.repeatCount > 0)
                            }
                        }
                    }
                }
                false
            }
        )

        val dm = activity.resources.displayMetrics
        val overscanPx = (48 * dm.density).toInt()
        val dialogW = minOf((dm.widthPixels * 0.92f).toInt(), dm.widthPixels - overscanPx)
        val dialogH = minOf((dm.heightPixels * 0.88f).toInt(), dm.heightPixels - overscanPx)

        val refreshOnNowAction: () -> Unit = {
            if (dialog.isShowing) {
                val ts = System.currentTimeMillis()
                tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
                rebuildTabs(ts)
                for (i in tabViews.indices) {
                    if (i in tabs.indices) {
                        tabViews[i].text = "${tabs[i].first} (${tabs[i].second.size})"
                    }
                }
                selectTab(activeTabIdx, focusRows = false)
            }
        }
        activeEpgRefreshAction = refreshOnNowAction
        dialog.setOnDismissListener {
            if (activeEpgRefreshAction === refreshOnNowAction) activeEpgRefreshAction = null
        }

        applySurface(activity, root)
        dialog.setContentView(root)
        dialog.window?.setLayout(dialogW, dialogH)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)

        selectTab(0, focusRows = allLive.isNotEmpty())
        if (allLive.isEmpty()) {
            tabViews.firstOrNull()?.post { tabViews.firstOrNull()?.requestFocus() }
        }
        return dialog
    }

    const val ON_NOW_MOVIES = 1
    const val ON_NOW_DOCS = 2
    const val ON_NOW_SPORTS = 3
    const val ON_NOW_OTHER = 4

    fun classifyOnNowBucket(channel: Channel, program: EpgProgram): Int {
        val chCat = channel.category.lowercase(Locale.ROOT)
        val progCat = program.category.lowercase(Locale.ROOT)
        val title = program.title.lowercase(Locale.ROOT)
        val combined = "$chCat $progCat $title"

        if (chCat.contains("სპორტ") || chCat.contains("sport") ||
            progCat.contains("sport") || progCat.contains("спорт") ||
            SPORTS_KEYWORDS.any { combined.contains(it) }
        ) {
            return ON_NOW_SPORTS
        }
        if (chCat.contains("დოკუმენტ") || chCat.contains("შემეცნებ") || chCat.contains("documentary") ||
            progCat.contains("doc") || progCat.contains("документ") || progCat.contains("nature") ||
            progCat.contains("science") || progCat.contains("history") ||
            DOCS_KEYWORDS.any { combined.contains(it) }
        ) {
            return ON_NOW_DOCS
        }
        if (chCat.contains("კინო") || chCat.contains("ფილმ") || chCat.contains("movie") ||
            chCat.contains("cinema") || chCat.contains("film") ||
            progCat.contains("movie") || progCat.contains("film") || progCat.contains("series") ||
            progCat.contains("drama") || progCat.contains("comedy") || progCat.contains("кино") ||
            progCat.contains("фильм") || progCat.contains("сериал") ||
            MOVIE_KEYWORDS.any { progCat.contains(it) || title.contains(it) }
        ) {
            return ON_NOW_MOVIES
        }
        return ON_NOW_OTHER
    }

    private val SPORTS_KEYWORDS = listOf(
        "football", "soccer", "basketball", "tennis", "hockey", "boxing", "ufc", "mma", "formula 1",
        "футбол", "хоккей", "баскетбол", "теннис", "бокс", "спорт",
        "ფეხბურთ", "კალათბურთ", "რაგბ", "ჩოგბურთ", "სპორტ"
    )

    private val DOCS_KEYWORDS = listOf(
        "documentary", "wildlife", "nature", "science", "history", "planet", "cosmos", "travel", "discovery",
        "документаль", "природ", "наук", "истор", "путешеств", "животн", "космос", "планет",
        "დოკუმენტ", "ბუნება", "ისტორია", "მეცნიერებ"
    )

    private val MOVIE_KEYWORDS = listOf(
        "х/ф", "т/с", "м/ф", "фильм", "кино", "сериал", "боевик", "комедия", "триллер", "мелодрама", "детектив",
        "movie", "cinema", "thriller", "action", "horror", "sci-fi", "animation",
        "მხატვრული ფილმი", "ფილმი", "სერიალი", "კინო"
    )

    fun showCreditsDialog(
        activity: Activity,
        accentColor: Int = 0xFFFFFFFF.toInt()
    ): Dialog {
        val dialog = createDialog(activity)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_credits, null)
        val tvVersion: TextView = root.findViewById(R.id.tvCreditsVersion)
        val btnClose: TextView = root.findViewById(R.id.btnCreditsClose)

        tvVersion.text = "v${BuildConfig.VERSION_NAME}"
        btnClose.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnClose, scale = 1.0f)
        btnClose.setOnClickListener { dialog.dismiss() }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 500, maxFraction = 0.75f)
        applySurface(activity, root)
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
        val dialog = createDialog(activity, ActiveToggleSurface.SEARCH)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_search, null)
        val etQuery: EditText = root.findViewById(R.id.etSearchQuery)
        val rvResults: RecyclerView = root.findViewById(R.id.rvSearchResults)
        val tvEmpty: TextView = root.findViewById(R.id.tvSearchEmpty)

        val numberByUrl = HashMap<String, Int>(channels.size)
        channels.forEachIndexed { idx, ch ->
            numberByUrl[ch.url] = if (ch.number > 0) ch.number else idx + 1
        }

        fun openDetail(ch: Channel, prog: EpgProgram, isLive: Boolean) {
            showProgramDetailDialog(
                activity = activity,
                channel = ch,
                program = prog,
                isLive = isLive,
                logoLoader = logoLoader,
                accentColor = accentColor,
                onWatchNow = {
                    dialog.dismiss()
                    onChannelSelected(ch)
                },
                onOpenSchedule = epgManager?.let { mgr ->
                    {
                        showChannelScheduleDialog(
                            activity = activity,
                            channel = ch,
                            epgManager = mgr,
                            logoLoader = logoLoader,
                            accentColor = accentColor,
                            largeText = largeText,
                            onTuneChannel = {
                                dialog.dismiss()
                                onChannelSelected(ch)
                            }
                        )
                    }
                }
            )
        }

        val adapter = GlobalSearchAdapter(
            logoLoader = logoLoader,
            epgManager = epgManager,
            playingUrl = playingUrl,
            favoriteUrls = favoriteUrls,
            pinnedUrls = pinnedUrls,
            largeText = largeText,
            accentColor = accentColor,
            onChannelClick = { channel ->
                dialog.dismiss()
                onChannelSelected(channel)
            },
            onProgramClick = { channel, program, isLive ->
                if (isLive) {
                    dialog.dismiss()
                    onChannelSelected(channel)
                } else {
                    openDetail(channel, program, isLive = false)
                }
            },
            onProgramLongClick = { channel, program, isLive ->
                openDetail(channel, program, isLive)
            }
        )

        rvResults.layoutManager = SafeLinearLayoutManager(activity)
        rvResults.adapter = adapter
        rvResults.itemAnimator = null
        rvResults.setHasFixedSize(true)
        rvResults.setItemViewCacheSize(recommendedViewCacheSize())

        fun applyFilter(rawQuery: String) {
            val q = rawQuery.trim().lowercase(Locale.ROOT)
            val rows = ArrayList<GlobalSearchAdapter.SearchRow>()
            if (q.isEmpty()) {
                for (ch in channels) {
                    rows.add(GlobalSearchAdapter.SearchRow.ChannelItem(ch, numberByUrl[ch.url] ?: 1))
                }
            } else {
                val qNum = q.removePrefix("#")
                val matchingChannels = channels.filter {
                    val chNum = numberByUrl[it.url] ?: it.number
                    it.name.lowercase(Locale.ROOT).contains(q) ||
                        it.category.lowercase(Locale.ROOT).contains(q) ||
                        (qNum.isNotEmpty() && qNum.all { c -> c.isDigit() } && chNum.toString() == qNum)
                }
                val matchingPrograms = epgManager?.searchPrograms(channels, q, maxResults = 50) ?: emptyList()

                if (matchingChannels.isNotEmpty()) {
                    rows.add(
                        GlobalSearchAdapter.SearchRow.Header(
                            activity.getString(R.string.search_section_channels, matchingChannels.size)
                        )
                    )
                    for (ch in matchingChannels) {
                        rows.add(GlobalSearchAdapter.SearchRow.ChannelItem(ch, numberByUrl[ch.url] ?: 1))
                    }
                }
                if (matchingPrograms.isNotEmpty()) {
                    rows.add(
                        GlobalSearchAdapter.SearchRow.Header(
                            activity.getString(R.string.search_section_programs, matchingPrograms.size)
                        )
                    )
                    for (m in matchingPrograms) {
                        rows.add(GlobalSearchAdapter.SearchRow.ProgramItem(m.channel, m.program, m.isLive))
                    }
                }
            }
            adapter.submitRows(rows)
            tvEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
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
        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 620, maxFraction = 0.88f)
        val heightPx = minOf((520 * dm.density).toInt(), computeMaxHeightPx(activity, maxFraction = 0.86f))

        registerActiveInput(dialog, etQuery) {
            rvResults.post { rvResults.requestFocus() }
        }
        applySurface(activity, root)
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
        val dialog = createDialog(activity)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_input_url, null)
        val etUrl: EditText = root.findViewById(R.id.etM3uUrl)
        val btnCancel: TextView = root.findViewById(R.id.btnM3uCancel)
        val btnAdd: TextView = root.findViewById(R.id.btnM3uAdd)

        btnCancel.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnAdd.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnCancel, scale = 1.0f)
        TvFocusAnimator.attach(btnAdd, scale = 1.0f)

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnAdd.setOnClickListener {
            val url = etUrl.text?.toString()?.trim().orEmpty()
            dialog.dismiss()
            onAddUrl(url)
        }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 520, maxFraction = 0.84f)
        registerActiveInput(dialog, etUrl) {
            btnAdd.performClick()
        }
        applySurface(activity, root)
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
        autoStartDownload: Boolean = false,
        onInstallAttempted: ((File, Boolean) -> Unit)? = null,
        onSaveToDownloadsRequested: (File, (String, Boolean) -> Unit) -> Unit,
        onMessage: (String, Boolean) -> Unit
    ): Dialog {
        val dialog = createDialog(activity)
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

        TvFocusAnimator.attach(btnLater, scale = 1.0f)
        TvFocusAnimator.attach(btnNow, scale = 1.0f)
        TvFocusAnimator.attach(btnOpenSettings, scale = 1.0f)
        TvFocusAnimator.attach(btnSaveDownloads, scale = 1.0f)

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
            when (updateManager.installApk(activity, apkFile)) {
                UpdateManager.InstallResult.LAUNCHED -> {
                    helperRow.visibility = View.GONE
                    onInstallAttempted?.invoke(apkFile, true)
                    showStatus(activity.getString(R.string.update_installer_launched), isError = false)
                    btnNow.post { btnNow.requestFocus() }
                }
                UpdateManager.InstallResult.FAILED -> {
                    helperRow.visibility = View.VISIBLE
                    onInstallAttempted?.invoke(apkFile, false)
                    val msg = activity.getString(R.string.update_install_blocked)
                    showStatus(msg, isError = true)
                    onMessage(msg, true)
                    btnOpenSettings.post { btnOpenSettings.requestFocus() }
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
                        UpdateManager.DownloadStatus.SIGNATURE_MISMATCH -> {
                            val msg = activity.getString(R.string.update_signature_mismatch)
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
        applySurface(activity, root)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnNow.post {
            btnNow.requestFocus()
            if (autoStartDownload) {
                btnNow.performClick()
            }
        }
        return dialog
    }

    fun showInstallPermissionHelperDialog(
        activity: Activity,
        accentColor: Int = 0xFFFFFFFF.toInt(),
        onOpenSettings: () -> Unit,
        onSaveToDownloads: (() -> Unit)? = null
    ): Dialog {
        val dialog = createDialog(activity)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_permission_helper, null)
        val btnLater: TextView = root.findViewById(R.id.btnPermLater)
        val btnSaveDownloads: TextView = root.findViewById(R.id.btnPermSaveDownloads)
        val btnOpen: TextView = root.findViewById(R.id.btnPermOpenSettings)

        btnLater.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnSaveDownloads.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnOpen.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnLater, scale = 1.0f)
        TvFocusAnimator.attach(btnSaveDownloads, scale = 1.0f)
        TvFocusAnimator.attach(btnOpen, scale = 1.0f)

        if (onSaveToDownloads != null) {
            btnSaveDownloads.visibility = View.VISIBLE
            btnLater.nextFocusRightId = R.id.btnPermSaveDownloads
            btnSaveDownloads.nextFocusLeftId = R.id.btnPermLater
            btnSaveDownloads.nextFocusRightId = R.id.btnPermOpenSettings
            btnOpen.nextFocusLeftId = R.id.btnPermSaveDownloads
            btnSaveDownloads.setOnClickListener {
                dialog.dismiss()
                onSaveToDownloads()
            }
        } else {
            btnSaveDownloads.visibility = View.GONE
            btnLater.nextFocusRightId = R.id.btnPermOpenSettings
            btnOpen.nextFocusLeftId = R.id.btnPermLater
        }

        btnLater.setOnClickListener { dialog.dismiss() }
        btnOpen.setOnClickListener {
            dialog.dismiss()
            onOpenSettings()
        }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 560, maxFraction = 0.88f)
        applySurface(activity, root)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnOpen.post { btnOpen.requestFocus() }
        return dialog
    }

    fun showShareAppQrDialog(
        activity: Activity,
        accentColor: Int = 0xFFFFFFFF.toInt()
    ): Dialog {
        val dialog = createDialog(activity)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_qr_remote, null)
        val tvTitle: TextView = root.findViewById(R.id.tvQrDialogTitle)
        val tvHint: TextView = root.findViewById(R.id.tvQrDialogHint)
        val ivQr: ImageView = root.findViewById(R.id.ivQrCode)
        val tvUrl: TextView = root.findViewById(R.id.tvQrUrl)
        val tvLocalHost: TextView = root.findViewById(R.id.tvQrLocalHost)
        val tvPin: TextView = root.findViewById(R.id.tvQrPin)
        val btnToggle: TextView = root.findViewById(R.id.btnQrToggle)
        val btnClose: TextView = root.findViewById(R.id.btnQrClose)

        tvTitle.text = activity.getString(R.string.share_qr_title)
        tvHint.text = activity.getString(R.string.share_qr_subtitle)
        tvLocalHost.visibility = View.GONE
        tvPin.visibility = View.GONE
        btnToggle.visibility = View.GONE

        val shareUrl = "https://gmepar.github.io/CurlyPlay/dl.html"
        val bmp = QrCodeGenerator.generate(shareUrl, 280)
        if (bmp != null) {
            ivQr.setImageBitmap(bmp)
            ivQr.visibility = View.VISIBLE
        } else {
            ivQr.visibility = View.GONE
        }
        tvUrl.text = "gmepar.github.io/CurlyPlay/dl.html"
        tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.text_primary))

        btnClose.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnClose, scale = 1.0f)
        btnClose.setOnClickListener { dialog.dismiss() }

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 480, maxFraction = 0.84f)
        applySurface(activity, root)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnClose.post { btnClose.requestFocus() }
        return dialog
    }

    fun showQrRemoteDialog(
        activity: Activity,
        isEnabled: Boolean,
        getSessionToken: () -> String?,
        getSessionPin: () -> String?,
        accentColor: Int = 0xFFFFFFFF.toInt(),
        onToggleEnabled: (Boolean) -> Unit
    ): Dialog {
        val dialog = createDialog(activity, ActiveToggleSurface.QR_REMOTE)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_qr_remote, null)
        val ivQr: ImageView = root.findViewById(R.id.ivQrCode)
        val tvUrl: TextView = root.findViewById(R.id.tvQrUrl)
        val tvLocalHost: TextView = root.findViewById(R.id.tvQrLocalHost)
        val tvPin: TextView = root.findViewById(R.id.tvQrPin)
        val btnToggle: TextView = root.findViewById(R.id.btnQrToggle)
        val btnClose: TextView = root.findViewById(R.id.btnQrClose)

        btnToggle.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnClose.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnToggle, scale = 1.0f)
        TvFocusAnimator.attach(btnClose, scale = 1.0f)

        var enabled = isEnabled

        fun renderState() {
            val ip = WebRemoteServer.getLocalIpAddress()
            val liveToken = getSessionToken()?.trim().orEmpty()
            val livePin = getSessionPin()?.trim().orEmpty()
            if (!enabled) {
                ivQr.visibility = View.GONE
                tvLocalHost.visibility = View.GONE
                tvPin.visibility = View.GONE
                tvUrl.text = activity.getString(R.string.qr_server_off)
                tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.text_muted))
                btnToggle.text = activity.getString(R.string.qr_toggle_on)
            } else if (ip == null) {
                ivQr.visibility = View.GONE
                tvLocalHost.visibility = View.GONE
                tvPin.visibility = View.GONE
                tvUrl.text = activity.getString(R.string.qr_no_network)
                tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.error_red))
                btnToggle.text = activity.getString(R.string.qr_toggle_off)
            } else {
                val displayUrl = "http://$ip:${WebRemoteServer.DEFAULT_PORT}"
                val localUrl = "http://${io.github.gmepar.curlyplay.remote.MdnsAdvertiser.LOCAL_HOSTNAME}:${WebRemoteServer.DEFAULT_PORT}"
                val qrPayload = if (liveToken.isNotEmpty()) {
                    "$displayUrl/?token=$liveToken"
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
                tvLocalHost.text = localUrl
                tvLocalHost.visibility = View.VISIBLE
                if (livePin.isNotEmpty()) {
                    tvPin.text = activity.getString(R.string.qr_pin_label, livePin)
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
        applySurface(activity, root)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnClose.post { btnClose.requestFocus() }
        return dialog
    }

    fun showRemoteGuideDialog(
        activity: Activity,
        colorRedLabel: String,
        colorGreenLabel: String,
        colorYellowLabel: String,
        colorBlueLabel: String,
        webRemoteEnabled: Boolean,
        accentColor: Int = 0xFFFFFFFF.toInt()
    ): Dialog {
        val dialog = createDialog(activity, ActiveToggleSurface.OTHER_DIALOG)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_remote_guide, null)
        val scrollView: ScrollView = root.findViewById(R.id.svRemoteGuide)
        val tvMiniZapNotice: TextView = root.findViewById(R.id.tvGuideMiniZapNotice)
        val tvRed: TextView = root.findViewById(R.id.tvGuideColorRed)
        val tvGreen: TextView = root.findViewById(R.id.tvGuideColorGreen)
        val tvYellow: TextView = root.findViewById(R.id.tvGuideColorYellow)
        val tvBlue: TextView = root.findViewById(R.id.tvGuideColorBlue)
        val tvPhoneDesc: TextView = root.findViewById(R.id.tvGuidePhoneDesc)
        val tvPhoneUrl: TextView = root.findViewById(R.id.tvGuidePhoneUrl)
        val btnClose: TextView = root.findViewById(R.id.btnRemoteGuideClose)

        tvRed.text = colorRedLabel
        tvGreen.text = colorGreenLabel
        tvYellow.text = colorYellowLabel
        tvBlue.text = colorBlueLabel
        tvMiniZapNotice.visibility = View.GONE

        val localHostUrl = "http://${io.github.gmepar.curlyplay.remote.MdnsAdvertiser.LOCAL_HOSTNAME}:${WebRemoteServer.DEFAULT_PORT}"
        if (webRemoteEnabled) {
            val ip = WebRemoteServer.getLocalIpAddress()
            tvPhoneDesc.text = activity.getString(R.string.remote_guide_phone_desc)
            tvPhoneUrl.text = if (!ip.isNullOrBlank()) {
                "$localHostUrl   ·   http://$ip:${WebRemoteServer.DEFAULT_PORT}"
            } else {
                localHostUrl
            }
            tvPhoneUrl.visibility = View.VISIBLE
        } else {
            tvPhoneDesc.text = activity.getString(R.string.remote_guide_phone_off)
            tvPhoneUrl.text = localHostUrl
            tvPhoneUrl.visibility = View.VISIBLE
        }

        btnClose.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        TvFocusAnimator.attach(btnClose, scale = 1.0f)
        btnClose.setOnClickListener { dialog.dismiss() }

        val scrollStepPx = (72f * activity.resources.displayMetrics.density).toInt().coerceAtLeast(48)
        attachShortcutKeyListener(
            dialog = dialog,
            surface = ActiveToggleSurface.OTHER_DIALOG,
            delegate = DialogInterface.OnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (scrollView.canScrollVertically(-1)) {
                                scrollView.smoothScrollBy(0, -scrollStepPx)
                                return@OnKeyListener true
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (scrollView.canScrollVertically(1)) {
                                scrollView.smoothScrollBy(0, scrollStepPx)
                                return@OnKeyListener true
                            }
                        }
                    }
                }
                false
            }
        )

        val widthPx = computeClampedWidthPx(activity, targetWidthDp = 640, maxFraction = 0.88f)
        applySurface(activity, root)
        dialog.setContentView(root)
        dialog.window?.setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnClose.post { btnClose.requestFocus() }
        return dialog
    }
}
