package com.mytv.hyundai.ui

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
import com.mytv.hyundai.R
import com.mytv.hyundai.data.EpgManager
import com.mytv.hyundai.data.LogoLoader
import com.mytv.hyundai.model.Channel

class ChannelAdapter(
    private val logoLoader: LogoLoader,
    private val epgManager: EpgManager? = null,
    private val onChannelClick: (Channel, Int) -> Unit,
    private val onChannelLongClick: (Channel, Int) -> Unit,
    private val onChannelFocused: ((Channel, Int) -> Unit)? = null
) : RecyclerView.Adapter<ChannelAdapter.ViewHolder>() {

    private var channels: List<Channel> = emptyList()
    private var playingUrl: String? = null
    private var favoriteUrls: Set<String> = emptySet()
    private var pinnedUrls: Set<String> = emptySet()
    private var reorderingUrl: String? = null
    private var largeText: Boolean = false
    private var accentColor: Int = 0xFFFFFFFF.toInt()

    fun submitList(
        newChannels: List<Channel>,
        currentPlayingUrl: String?,
        favorites: Set<String>,
        pinned: Set<String> = pinnedUrls
    ) {
        channels = newChannels
        playingUrl = currentPlayingUrl
        favoriteUrls = favorites
        pinnedUrls = pinned
        notifyDataSetChanged()
    }

    fun setLargeText(enabled: Boolean) {
        if (largeText == enabled) return
        largeText = enabled
        notifyDataSetChanged()
    }

    fun setAccentColor(color: Int) {
        if (accentColor == color) return
        accentColor = color
        notifyDataSetChanged()
    }

    fun setReorderingUrl(url: String?) {
        if (reorderingUrl == url) return
        val oldIdx = channels.indexOfFirst { it.url == reorderingUrl }
        val newIdx = channels.indexOfFirst { it.url == url }
        reorderingUrl = url
        if (oldIdx >= 0) notifyItemChanged(oldIdx, PAYLOAD_STATE)
        if (newIdx >= 0) notifyItemChanged(newIdx, PAYLOAD_STATE)
    }

    fun setPlayingUrl(newPlayingUrl: String?) {
        if (playingUrl == newPlayingUrl) return
        val oldIndex = channels.indexOfFirst { it.url == playingUrl }
        val newIndex = channels.indexOfFirst { it.url == newPlayingUrl }
        playingUrl = newPlayingUrl
        if (oldIndex >= 0) notifyItemChanged(oldIndex, PAYLOAD_STATE)
        if (newIndex >= 0) notifyItemChanged(newIndex, PAYLOAD_STATE)
    }

    fun updateFavorites(position: Int, favorites: Set<String>) {
        favoriteUrls = favorites
        if (position in channels.indices) {
            notifyItemChanged(position, PAYLOAD_STATE)
        }
    }

    fun refreshEpg() {
        if (channels.isNotEmpty()) {
            notifyItemRangeChanged(0, channels.size, PAYLOAD_STATE)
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
        holder.bind(channels[position], position)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) {
            holder.updateState(channels[position], position)
        } else {
            holder.bind(channels[position], position)
        }
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.resetScale()
    }

    override fun getItemCount(): Int = channels.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivChannelLogo)
        private val tvNumber: TextView = itemView.findViewById(R.id.tvChannelNumber)
        private val tvName: TextView = itemView.findViewById(R.id.tvChannelName)
        private val tvEpg: TextView = itemView.findViewById(R.id.tvChannelEpg)
        private val pbEpg: ProgressBar = itemView.findViewById(R.id.pbChannelEpg)
        private val ivReorder: ImageView = itemView.findViewById(R.id.ivChannelReorder)
        private val ivPin: ImageView = itemView.findViewById(R.id.ivChannelPin)
        private val ivFavorite: ImageView = itemView.findViewById(R.id.ivChannelFavorite)
        private val eqPlaying: EqualizerIndicatorView = itemView.findViewById(R.id.eqChannelPlaying)

        private var appliedAccent: Int = 0

        init {
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onChannelClick(channels[pos], pos)
                }
            }
            itemView.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onChannelLongClick(channels[pos], pos)
                    true
                } else {
                    false
                }
            }
            TvFocusAnimator.attach(itemView, scale = 1.035f) { hasFocus ->
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    val ch = channels[pos]
                    applyTextStyle(ch, hasFocus)
                    if (hasFocus) {
                        onChannelFocused?.invoke(ch, pos)
                    }
                }
            }
        }

        fun bind(channel: Channel, position: Int) {
            val ctx = itemView.context
            if (appliedAccent != accentColor) {
                appliedAccent = accentColor
                itemView.background = AccentTheme.createFocusItemDrawable(ctx, accentColor, 14f, isChip = false)
                pbEpg.progressDrawable = AccentTheme.createProgressDrawable(ctx, accentColor)
                eqPlaying.setBarColor(accentColor)
                ivReorder.setColorFilter(accentColor)
            }

            tvNumber.text = (position + 1).toString()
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
            logoLoader.load(channel.logo, ivLogo, tvNumber)
            if (!itemView.hasFocus()) {
                TvFocusAnimator.resetImmediate(itemView)
            }
            updateState(channel, position)
        }

        fun updateState(channel: Channel, position: Int) {
            tvNumber.text = (position + 1).toString()
            val isPlaying = channel.url == playingUrl
            val isFav = favoriteUrls.contains(channel.url)
            val isPinned = pinnedUrls.contains(channel.url)
            val isReordering = channel.url == reorderingUrl

            itemView.isSelected = isPlaying || isReordering
            ivReorder.visibility = if (isReordering) View.VISIBLE else View.GONE
            ivPin.visibility = if (isPinned && !isReordering) View.VISIBLE else View.GONE
            ivFavorite.visibility = if (isFav && !isReordering) View.VISIBLE else View.GONE
            eqPlaying.visibility = if (isPlaying && !isReordering) View.VISIBLE else View.GONE

            val nowMs = System.currentTimeMillis()
            val currentProg = epgManager?.getCurrentAndNext(channel.epgId, nowMs)?.first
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

            applyTextStyle(channel, itemView.hasFocus())
        }

        fun resetScale() {
            TvFocusAnimator.resetImmediate(itemView)
        }

        private fun applyTextStyle(channel: Channel, hasFocus: Boolean) {
            val ctx = itemView.context
            val isPlaying = channel.url == playingUrl
            val isReordering = channel.url == reorderingUrl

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
        }
    }

    companion object {
        private const val PAYLOAD_STATE = "state"
    }
}
