package com.mytv.hyundai.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.mytv.hyundai.R
import com.mytv.hyundai.data.LogoLoader
import com.mytv.hyundai.model.Channel

class ChannelAdapter(
    private val logoLoader: LogoLoader,
    private val onChannelClick: (Channel, Int) -> Unit,
    private val onChannelLongClick: (Channel, Int) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ViewHolder>() {

    private var channels: List<Channel> = emptyList()
    private var playingUrl: String? = null
    private var favoriteUrls: Set<String> = emptySet()

    fun submitList(newChannels: List<Channel>, currentPlayingUrl: String?, favorites: Set<String>) {
        channels = newChannels
        playingUrl = currentPlayingUrl
        favoriteUrls = favorites
        notifyDataSetChanged()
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
            holder.updateState(channels[position])
        } else {
            holder.bind(channels[position], position)
        }
    }

    override fun getItemCount(): Int = channels.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivChannelLogo)
        private val tvNumber: TextView = itemView.findViewById(R.id.tvChannelNumber)
        private val tvName: TextView = itemView.findViewById(R.id.tvChannelName)
        private val ivFavorite: ImageView = itemView.findViewById(R.id.ivChannelFavorite)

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
            itemView.setOnFocusChangeListener { _, hasFocus ->
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    applyTextStyle(channels[pos], hasFocus)
                }
            }
        }

        fun bind(channel: Channel, position: Int) {
            tvNumber.text = (position + 1).toString()
            tvName.text = channel.name
            logoLoader.load(channel.logo, ivLogo, tvNumber)
            updateState(channel)
        }

        fun updateState(channel: Channel) {
            val isPlaying = channel.url == playingUrl
            val isFav = favoriteUrls.contains(channel.url)
            itemView.isSelected = isPlaying
            ivFavorite.visibility = if (isFav) View.VISIBLE else View.GONE
            applyTextStyle(channel, itemView.hasFocus())
        }

        private fun applyTextStyle(channel: Channel, hasFocus: Boolean) {
            val ctx = itemView.context
            val isPlaying = channel.url == playingUrl

            val numberColor = when {
                isPlaying || hasFocus -> R.color.text_primary
                else -> R.color.text_muted
            }
            val nameColor = when {
                hasFocus || isPlaying -> R.color.text_primary
                else -> R.color.text_secondary
            }

            tvNumber.setTextColor(ContextCompat.getColor(ctx, numberColor))
            tvName.setTextColor(ContextCompat.getColor(ctx, nameColor))
            tvName.setTypeface(null, if (hasFocus || isPlaying) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    companion object {
        private const val PAYLOAD_STATE = "state"
    }
}
