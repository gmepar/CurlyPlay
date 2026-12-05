package com.mytv.hyundai.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.os.Handler
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytv.hyundai.R
import com.mytv.hyundai.data.LogoLoader
import com.mytv.hyundai.data.UpdateManager
import com.mytv.hyundai.model.AppUpdateInfo
import com.mytv.hyundai.model.Channel
import com.mytv.hyundai.remote.QrCodeGenerator
import com.mytv.hyundai.remote.WebRemoteServer
import java.util.Locale
import java.util.concurrent.ExecutorService

object MenuDialogs {

    data class MenuOption(
        val title: String,
        val value: String? = null,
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
        initialFocusIndex: Int = -1
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_list_menu, null)
        val tvTitle: TextView = root.findViewById(R.id.tvDialogTitle)
        val container: LinearLayout = root.findViewById(R.id.menuItemsContainer)
        tvTitle.text = title

        val inflater = LayoutInflater.from(activity)
        var firstFocusable: View? = null
        var preferredFocus: View? = null

        options.forEachIndexed { index, opt ->
            if (opt.isHeader) {
                val header = TextView(activity).apply {
                    text = opt.title
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(activity, R.color.text_muted))
                    isFocusable = false
                    val density = resources.displayMetrics.density
                    setPadding(
                        (10 * density).toInt(),
                        (10 * density).toInt(),
                        (10 * density).toInt(),
                        (4 * density).toInt()
                    )
                }
                container.addView(header)
            } else {
                val row = inflater.inflate(R.layout.item_menu_option, container, false)
                val tvOptTitle: TextView = row.findViewById(R.id.tvOptionTitle)
                val tvOptValue: TextView = row.findViewById(R.id.tvOptionValue)

                tvOptTitle.text = opt.title
                if (opt.isDestructive) {
                    tvOptTitle.setTextColor(ContextCompat.getColor(activity, R.color.error_red))
                } else if (opt.isSelected) {
                    tvOptTitle.setTextColor(ContextCompat.getColor(activity, R.color.accent_blue))
                    tvOptTitle.setTypeface(null, Typeface.BOLD)
                }

                if (!opt.value.isNullOrEmpty()) {
                    tvOptValue.text = opt.value
                    tvOptValue.visibility = View.VISIBLE
                }

                row.isSelected = opt.isSelected
                row.setOnClickListener {
                    if (opt.dismissOnClick) {
                        dialog.dismiss()
                    }
                    opt.onClick()
                }

                container.addView(row)
                if (firstFocusable == null) firstFocusable = row
                if (index == initialFocusIndex || (preferredFocus == null && opt.isSelected)) {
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
        (preferredFocus ?: firstFocusable)?.post {
            (preferredFocus ?: firstFocusable)?.requestFocus()
        }
        return dialog
    }

    fun showSearchDialog(
        activity: Activity,
        channels: List<Channel>,
        logoLoader: LogoLoader,
        playingUrl: String?,
        favoriteUrls: Set<String>,
        onChannelSelected: (Channel) -> Unit
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_search, null)
        val etQuery: EditText = root.findViewById(R.id.etSearchQuery)
        val rvResults: RecyclerView = root.findViewById(R.id.rvSearchResults)
        val tvEmpty: TextView = root.findViewById(R.id.tvSearchEmpty)

        val adapter = ChannelAdapter(
            logoLoader = logoLoader,
            onChannelClick = { channel, _ ->
                dialog.dismiss()
                onChannelSelected(channel)
            },
            onChannelLongClick = { _, _ -> }
        )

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
            adapter.submitList(filtered, playingUrl, favoriteUrls)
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
        etQuery.post { etQuery.requestFocus() }
        return dialog
    }

    fun showM3uInputDialog(
        activity: Activity,
        onAddUrl: (String) -> Unit
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_input_url, null)
        val etUrl: EditText = root.findViewById(R.id.etM3uUrl)
        val btnCancel: TextView = root.findViewById(R.id.btnM3uCancel)
        val btnAdd: TextView = root.findViewById(R.id.btnM3uAdd)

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
        etUrl.post { etUrl.requestFocus() }
        return dialog
    }

    fun showUpdateDialog(
        activity: Activity,
        updateInfo: AppUpdateInfo,
        updateManager: UpdateManager,
        executor: ExecutorService,
        mainHandler: Handler,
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

        var isDownloading = false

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
            tvStatus.text = activity.getString(R.string.update_downloading, 0)

            executor.execute {
                val apkFile = updateManager.downloadApk(updateInfo.apkUrl) { pct ->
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
                    if (apkFile != null) {
                        dialog.dismiss()
                        val launched = updateManager.installApk(activity, apkFile)
                        if (!launched) {
                            onMessage(activity.getString(R.string.update_allow_install), false)
                        }
                    } else {
                        btnNow.isEnabled = true
                        btnLater.isEnabled = true
                        btnNow.alpha = 1f
                        btnLater.alpha = 1f
                        tvStatus.text = activity.getString(R.string.update_download_failed)
                        tvStatus.setTextColor(ContextCompat.getColor(activity, R.color.error_red))
                        btnNow.requestFocus()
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
        btnNow.post { btnNow.requestFocus() }
        return dialog
    }

    fun showQrRemoteDialog(
        activity: Activity,
        isEnabled: Boolean,
        onToggleEnabled: (Boolean) -> Unit
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_qr_remote, null)
        val ivQr: ImageView = root.findViewById(R.id.ivQrCode)
        val tvUrl: TextView = root.findViewById(R.id.tvQrUrl)
        val btnToggle: TextView = root.findViewById(R.id.btnQrToggle)
        val btnClose: TextView = root.findViewById(R.id.btnQrClose)

        var enabled = isEnabled

        fun renderState() {
            val ip = WebRemoteServer.getLocalIpAddress()
            if (!enabled) {
                ivQr.visibility = View.GONE
                tvUrl.text = activity.getString(R.string.qr_server_off)
                tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.text_muted))
                btnToggle.text = activity.getString(R.string.qr_toggle_on)
            } else if (ip == null) {
                ivQr.visibility = View.GONE
                tvUrl.text = activity.getString(R.string.qr_no_network)
                tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.error_red))
                btnToggle.text = activity.getString(R.string.qr_toggle_off)
            } else {
                val url = "http://$ip:${WebRemoteServer.DEFAULT_PORT}"
                val bmp = QrCodeGenerator.generate(url, 280)
                if (bmp != null) {
                    ivQr.setImageBitmap(bmp)
                    ivQr.visibility = View.VISIBLE
                } else {
                    ivQr.visibility = View.GONE
                }
                tvUrl.text = url
                tvUrl.setTextColor(ContextCompat.getColor(activity, R.color.accent_blue))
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
        btnClose.post { btnClose.requestFocus() }
        return dialog
    }
}
