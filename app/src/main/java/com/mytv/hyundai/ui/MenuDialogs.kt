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
import androidx.recyclerview.widget.LinearLayoutManager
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
        val container: LinearLayout = root.findViewById(R.id.menuItemsContainer)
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

        val inflater = LayoutInflater.from(activity)
        var firstFocusable: View? = null
        var preferredFocus: View? = null

        options.forEachIndexed { index, opt ->
            if (opt.isHeader) {
                val header = TextView(activity).apply {
                    text = opt.title
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(activity, R.color.text_muted))
                    isFocusable = false
                    val density = resources.displayMetrics.density
                    setPadding(
                        (12 * density).toInt(),
                        (12 * density).toInt(),
                        (12 * density).toInt(),
                        (4 * density).toInt()
                    )
                }
                container.addView(header)
            } else {
                val row = inflater.inflate(R.layout.item_menu_option, container, false)
                val ivIcon: ImageView = row.findViewById(R.id.ivOptionIcon)
                val tvOptTitle: TextView = row.findViewById(R.id.tvOptionTitle)
                val tvOptValue: TextView = row.findViewById(R.id.tvOptionValue)
                val toggleTrack: FrameLayout = row.findViewById(R.id.togglePillTrack)
                val toggleThumb: View = row.findViewById(R.id.togglePillThumb)

                row.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = false)

                if (opt.swatchColor != null) {
                    ivIcon.setImageDrawable(AccentTheme.createColorDotDrawable(activity, opt.swatchColor))
                    ivIcon.visibility = View.VISIBLE
                    ivIcon.alpha = 1.0f
                } else if (opt.iconRes != 0) {
                    ivIcon.setImageResource(opt.iconRes)
                    ivIcon.visibility = View.VISIBLE
                    ivIcon.alpha = if (opt.isSelected) 1.0f else 0.85f
                }

                tvOptTitle.text = opt.title
                if (opt.isDestructive) {
                    tvOptTitle.setTextColor(ContextCompat.getColor(activity, R.color.error_red))
                } else if (opt.isSelected) {
                    tvOptTitle.setTextColor(accentColor)
                    tvOptTitle.setTypeface(null, Typeface.BOLD)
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
                }

                row.isSelected = opt.isSelected
                TvFocusAnimator.attach(row, scale = 1.028f)
                row.setOnClickListener {
                    if (opt.dismissOnClick) {
                        dialog.dismiss()
                    }
                    opt.onClick()
                }

                container.addView(row)
                if (firstFocusable == null) firstFocusable = row
                if (index == initialFocusIndex) {
                    preferredFocus = row
                } else if (initialFocusIndex < 0 && preferredFocus == null && opt.isSelected) {
                    preferredFocus = row
                }
            }
        }

        dialog.setContentView(root)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        (preferredFocus ?: firstFocusable)?.post {
            (preferredFocus ?: firstFocusable)?.requestFocus()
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
                val holder = rvGrid.findViewHolderForAdapterPosition(pos)
                if (holder != null && rvGrid.height > 0) {
                    val child = holder.itemView
                    val dy = (child.top + child.bottom) / 2 - rvGrid.height / 2
                    val thresh = (32 * activity.resources.displayMetrics.density).toInt()
                    if (kotlin.math.abs(dy) > thresh) {
                        rvGrid.smoothScrollBy(0, dy)
                    }
                }
            }
        )

        rvGrid.layoutManager = LinearLayoutManager(activity)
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

        val density = activity.resources.displayMetrics.density
        safeCats.forEachIndexed { idx, (catName, chList) ->
            val tab = TextView(activity).apply {
                text = "$catName (${chList.size})"
                textSize = if (largeText) 14f else 13f
                isFocusable = true
                isClickable = true
                background = AccentTheme.createTabPillDrawable(activity, accentColor)
                setPadding(
                    (14 * density).toInt(),
                    (7 * density).toInt(),
                    (14 * density).toInt(),
                    (7 * density).toInt()
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (8 * density).toInt()
                }
            }
            TvFocusAnimator.attach(tab, scale = 1.04f) { hasFocus ->
                if (hasFocus) {
                    if (activeTabIdx != idx) {
                        selectTab(idx, focusRows = false)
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
                selectTab(idx, focusRows = true)
            }
            tabViews.add(tab)
            tabsContainer.addView(tab)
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
                        if (tabViews.any { it.hasFocus() } && adapter.itemCount > 0) {
                            rvGrid.scrollToPosition(0)
                            rvGrid.post {
                                rvGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                            }
                            return@setOnKeyListener true
                        }
                    }
                }
            }
            false
        }

        val dm = activity.resources.displayMetrics
        val dialogW = (dm.widthPixels * 0.94f).toInt()
        val dialogH = (dm.heightPixels * 0.90f).toInt()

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
        TvFocusAnimator.attach(btnClose)
        btnClose.setOnClickListener { dialog.dismiss() }

        dialog.setContentView(root)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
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

        rvResults.layoutManager = LinearLayoutManager(activity)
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

        dialog.setContentView(root)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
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
        TvFocusAnimator.attach(btnCancel)
        TvFocusAnimator.attach(btnAdd)

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnAdd.setOnClickListener {
            val url = etUrl.text?.toString()?.trim().orEmpty()
            dialog.dismiss()
            onAddUrl(url)
        }

        dialog.setContentView(root)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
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

        tvTitle.text = activity.getString(R.string.update_title, updateInfo.versionName)
        tvNotes.text = updateInfo.notes.ifEmpty { updateInfo.versionName }
        pbDownload.progressDrawable = AccentTheme.createProgressDrawable(activity, accentColor)
        btnLater.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)
        btnNow.background = AccentTheme.createFocusItemDrawable(activity, accentColor, 14f, isChip = true)

        TvFocusAnimator.attach(btnLater)
        TvFocusAnimator.attach(btnNow)

        var isDownloading = false

        fun resetButtons(errorText: String) {
            btnNow.isEnabled = true
            btnLater.isEnabled = true
            btnNow.alpha = 1f
            btnLater.alpha = 1f
            tvStatus.visibility = View.VISIBLE
            tvStatus.text = errorText
            tvStatus.setTextColor(ContextCompat.getColor(activity, R.color.error_red))
            btnNow.requestFocus()
        }

        btnLater.setOnClickListener {
            if (!isDownloading) dialog.dismiss()
        }

        btnNow.setOnClickListener {
            if (isDownloading) return@setOnClickListener
            isDownloading = true
            btnNow.isEnabled = false
            btnLater.isEnabled = false
            btnNow.alpha = 0.5f
            btnLater.alpha = 0.5f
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
                                resetButtons(activity.getString(R.string.update_download_failed))
                                return@post
                            }
                            when (updateManager.installApk(activity, apkFile)) {
                                UpdateManager.InstallResult.LAUNCHED -> {
                                    dialog.dismiss()
                                }
                                UpdateManager.InstallResult.NEEDS_PERMISSION -> {
                                    val msg = activity.getString(R.string.update_allow_install)
                                    resetButtons(msg)
                                    onMessage(msg, false)
                                }
                                UpdateManager.InstallResult.FAILED -> {
                                    val msg = activity.getString(R.string.update_install_blocked)
                                    resetButtons(msg)
                                    onMessage(msg, true)
                                }
                            }
                        }
                        UpdateManager.DownloadStatus.CHECKSUM_MISMATCH -> {
                            val msg = activity.getString(R.string.update_checksum_mismatch)
                            resetButtons(msg)
                            onMessage(msg, true)
                        }
                        UpdateManager.DownloadStatus.INVALID_URL -> {
                            val msg = activity.getString(R.string.update_invalid_url)
                            resetButtons(msg)
                            onMessage(msg, true)
                        }
                        UpdateManager.DownloadStatus.INVALID_APK -> {
                            resetButtons(activity.getString(R.string.update_invalid_apk))
                        }
                        UpdateManager.DownloadStatus.NETWORK_ERROR -> {
                            resetButtons(activity.getString(R.string.update_download_failed))
                        }
                    }
                }
            }
        }

        dialog.setCancelable(true)
        dialog.setContentView(root)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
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
        TvFocusAnimator.attach(btnToggle)
        TvFocusAnimator.attach(btnClose)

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

        dialog.setContentView(root)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        btnClose.post { btnClose.requestFocus() }
        return dialog
    }
}
