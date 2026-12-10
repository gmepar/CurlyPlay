package io.github.gmepar.curlyplay.ui

import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.data.EpgManager
import io.github.gmepar.curlyplay.data.LogoLoader
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.VodProgressItem
import java.util.Locale

class ChannelAdapter(
    private val logoLoader: LogoLoader,
    private val epgManager: EpgManager? = null,
    private val onChannelClick: (Channel, Int) -> Unit,
    private val onChannelLongClick: (Channel, Int) -> Unit,
    private val onChannelFocused: ((Channel, Int) -> Unit)? = null
) : RecyclerView.Adapter<ChannelAdapter.ViewHolder>() {

    private var attachedRecyclerView: RecyclerView? = null
    private var channels: List<Channel> = emptyList()
    private var playingUrl: String? = null
    private var favoriteUrls: Set<String> = emptySet()
    private var pinnedUrls: Set<String> = emptySet()
    private var vodProgressByUrl: Map<String, VodProgressItem> = emptyMap()
    private var offlineUrls: Set<String> = emptySet()
    private var reorderingUrl: String? = null
    private var largeText: Boolean = false
    private var accentColor: Int = 0xFFFFFFFF.toInt()

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        attachedRecyclerView = recyclerView
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (attachedRecyclerView === recyclerView) {
            attachedRecyclerView = null
        }
        super.onDetachedFromRecyclerView(recyclerView)
    }

    private fun safeNotify(action: () -> Unit) {
        val rv = attachedRecyclerView
        if (rv != null && rv.isComputingLayout) {
            rv.post {
                try {
                    action()
                } catch (_: Exception) {
                    // Ignore late updates if detached
                }
            }
        } else {
            action()
        }
    }

    fun submitList(
        newChannels: List<Channel>,
        currentPlayingUrl: String?,
        favorites: Set<String>,
        pinned: Set<String> = pinnedUrls,
        vodProgress: Map<String, VodProgressItem> = emptyMap(),
        offline: Set<String> = offlineUrls
    ) {
        channels = newChannels.toList()
        playingUrl = currentPlayingUrl
        favoriteUrls = favorites
        pinnedUrls = pinned
        vodProgressByUrl = vodProgress
        offlineUrls = offline
        safeNotify { notifyDataSetChanged() }
    }

    fun setOfflineUrls(offline: Set<String>) {
        if (offlineUrls == offline) return
        offlineUrls = offline
        safeNotify {
            if (channels.isNotEmpty()) {
                notifyItemRangeChanged(0, channels.size, PAYLOAD_STATE)
            }
        }
    }

    fun setLargeText(enabled: Boolean) {
        if (largeText == enabled) return
        largeText = enabled
        safeNotify { notifyDataSetChanged() }
    }

    fun setAccentColor(color: Int) {
        if (accentColor == color) return
        accentColor = color
        safeNotify { notifyDataSetChanged() }
    }

    fun setReorderingUrl(url: String?) {
        if (reorderingUrl == url) return
        val oldUrl = reorderingUrl
        reorderingUrl = url
        safeNotify {
            val oldIdx = channels.indexOfFirst { it.url == oldUrl }
            val newIdx = channels.indexOfFirst { it.url == url }
            if (oldIdx in channels.indices) notifyItemChanged(oldIdx, PAYLOAD_STATE)
            if (newIdx in channels.indices) notifyItemChanged(newIdx, PAYLOAD_STATE)
        }
    }

    fun setPlayingUrl(newPlayingUrl: String?) {
        if (playingUrl == newPlayingUrl) return
        val oldUrl = playingUrl
        playingUrl = newPlayingUrl
        safeNotify {
            val oldIndex = channels.indexOfFirst { it.url == oldUrl }
            val newIndex = channels.indexOfFirst { it.url == newPlayingUrl }
            if (oldIndex in channels.indices) notifyItemChanged(oldIndex, PAYLOAD_STATE)
            if (newIndex in channels.indices) notifyItemChanged(newIndex, PAYLOAD_STATE)
        }
    }

    fun updateFavorites(position: Int, favorites: Set<String>) {
        favoriteUrls = favorites
        safeNotify {
            if (position in channels.indices) {
                notifyItemChanged(position, PAYLOAD_STATE)
            }
        }
    }

    fun refreshEpg() {
        safeNotify {
            if (channels.isNotEmpty()) {
                notifyItemRangeChanged(0, channels.size, PAYLOAD_STATE)
            }
        }
    }

    fun indexOfUrl(url: String?): Int {
        if (url == null) return -1
        return channels.indexOfFirst { it.url == url }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_channel, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        if (position !in channels.indices) return
        holder.bind(channels[position], position)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (position !in channels.indices) return
        if (payloads.isNotEmpty()) {
            holder.updateState(channels[position], position)
        } else {
            holder.bind(channels[position], position)
        }
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.onRecycled()
    }

    override fun getItemCount(): Int = channels.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivChannelLogo)
        private val tvNumber: TextView = itemView.findViewById(R.id.tvChannelNumber)
        private val tvName: TextView = itemView.findViewById(R.id.tvChannelName)
        private val tvEpg: TextView = itemView.findViewById(R.id.tvChannelEpg)
        private val pbEpg: ProgressBar = itemView.findViewById(R.id.pbChannelEpg)
        private val ivOfflineDot: ImageView = itemView.findViewById(R.id.ivChannelOfflineDot)
        private val ivReorder: ImageView = itemView.findViewById(R.id.ivChannelReorder)
        private val ivPin: ImageView = itemView.findViewById(R.id.ivChannelPin)
        private val ivFavorite: ImageView = itemView.findViewById(R.id.ivChannelFavorite)
        private val eqPlaying: EqualizerIndicatorView = itemView.findViewById(R.id.eqChannelPlaying)

        private var appliedAccent: Int = 0

        init {
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in channels.indices) return@setOnClickListener
                TvFocusAnimator.onSelectSound?.invoke()
                onChannelClick(channels[pos], pos)
            }
            itemView.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in channels.indices) {
                    false
                } else {
                    onChannelLongClick(channels[pos], pos)
                    true
                }
            }
            TvFocusAnimator.attach(itemView, scale = 1.0f) { hasFocus ->
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in channels.indices) return@attach
                val ch = channels[pos]
                applyTextStyle(ch, hasFocus)
                if (hasFocus) {
                    onChannelFocused?.invoke(ch, pos)
                }
            }
        }

        fun bind(channel: Channel, position: Int) {
            if (!itemView.hasFocus()) {
                TvFocusAnimator.resetImmediate(itemView)
            }
            val ctx = itemView.context
            if (appliedAccent != accentColor) {
                appliedAccent = accentColor
                itemView.background = AccentTheme.createFocusItemDrawable(ctx, accentColor, 14f, isChip = false)
                pbEpg.progressDrawable = AccentTheme.createProgressDrawable(ctx, accentColor)
                eqPlaying.setBarColor(accentColor)
                ivReorder.setColorFilter(accentColor)
            }

            val displayNum = if (channel.number > 0) channel.number else position + 1
            tvNumber.text = displayNum.toString()
            tvName.text = channel.name
            tvName.setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                itemView.resources.getDimension(
                    if (largeText) R.dimen.text_channel_title_lg else R.dimen.text_channel_title_std
                )
            )
            tvEpg.setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                itemView.resources.getDimension(
                    if (largeText) R.dimen.text_channel_epg_lg else R.dimen.text_channel_epg_std
                )
            )
            logoLoader.load(channel.logo, ivLogo, tvNumber, channel.name, accentColor)
            updateState(channel, position)
        }

        fun updateState(channel: Channel, position: Int) {
            val displayNum = if (channel.number > 0) channel.number else position + 1
            tvNumber.text = displayNum.toString()
            val isPlaying = channel.url == playingUrl
            val isFav = favoriteUrls.contains(channel.url)
            val isPinned = pinnedUrls.contains(channel.url)
            val isReordering = channel.url == reorderingUrl
            val isOffline = offlineUrls.contains(channel.url)

            itemView.isSelected = isPlaying || isReordering
            ivOfflineDot.visibility = if (isOffline && !isReordering && !isPlaying) View.VISIBLE else View.GONE
            ivReorder.visibility = if (isReordering) View.VISIBLE else View.GONE
            ivPin.visibility = if (isPinned && !isReordering) View.VISIBLE else View.GONE
            ivFavorite.visibility = if (isFav && !isReordering) View.VISIBLE else View.GONE
            if (isPlaying && !isReordering) {
                eqPlaying.visibility = View.VISIBLE
            } else {
                eqPlaying.stop()
                eqPlaying.visibility = View.GONE
            }

            val vodItem = vodProgressByUrl[channel.url]
            if (vodItem != null) {
                val posFmt = formatVodTimestamp(vodItem.positionMs)
                tvEpg.text = itemView.context.getString(
                    R.string.vod_progress_meta,
                    posFmt,
                    vodItem.remainingMinutes()
                )
                tvEpg.visibility = View.VISIBLE
                pbEpg.progress = vodItem.progressPercent()
                pbEpg.visibility = View.VISIBLE
            } else {
                val nowMs = System.currentTimeMillis()
                val currentProg = epgManager?.getCurrentAndNext(channel.epgId, nowMs, channel.name)?.first
                if (currentProg != null) {
                    tvEpg.text = currentProg.title
                    tvEpg.visibility = View.VISIBLE
                    val duration = (currentProg.endMs - currentProg.startMs).coerceAtLeast(1L)
                    val elapsed = (nowMs - currentProg.startMs).coerceIn(0L, duration)
                    pbEpg.progress = ((elapsed * 100L) / duration).toInt()
                    pbEpg.visibility = View.VISIBLE
                } else {
                    tvEpg.visibility = View.GONE
                    pbEpg.visibility = View.GONE
                }
            }

            applyTextStyle(channel, itemView.hasFocus())
        }

        fun onRecycled() {
            TvFocusAnimator.resetImmediate(itemView)
            eqPlaying.stop()
            logoLoader.cancel(ivLogo)
        }

        private fun applyTextStyle(channel: Channel, hasFocus: Boolean) {
            val ctx = itemView.context
            val isPlaying = channel.url == playingUrl
            val isReordering = channel.url == reorderingUrl
            val isOffline = offlineUrls.contains(channel.url)

            val numberColor = when {
                isReordering || (isPlaying && !hasFocus) -> accentColor
                hasFocus || isPlaying -> ContextCompat.getColor(ctx, R.color.text_primary)
                else -> ContextCompat.getColor(ctx, R.color.text_secondary)
            }
            val nameColor = when {
                isReordering -> accentColor
                hasFocus -> ContextCompat.getColor(ctx, R.color.text_primary)
                isPlaying -> accentColor
                else -> ContextCompat.getColor(ctx, R.color.text_secondary)
            }

            tvNumber.setTextColor(numberColor)
            tvName.setTextColor(nameColor)
            tvName.setTypeface(null, if (hasFocus || isPlaying || isReordering) Typeface.BOLD else Typeface.NORMAL)
            val dimmedAlpha = if (isOffline && !hasFocus && !isPlaying && !isReordering) 0.58f else 1.0f
            tvName.alpha = dimmedAlpha
            ivLogo.alpha = if (isOffline && !hasFocus && !isPlaying && !isReordering) 0.62f else 1.0f
        }
    }

    private fun formatVodTimestamp(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    companion object {
        private const val PAYLOAD_STATE = "state"
    }
}
