package io.github.gmepar.curlyplay.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.data.EpgManager
import io.github.gmepar.curlyplay.data.LogoLoader
import io.github.gmepar.curlyplay.model.Channel

class RecentStripAdapter(
    private val logoLoader: LogoLoader,
    private val epgManager: EpgManager,
    private val onChannelClick: (Channel) -> Unit,
    private val onCardFocused: () -> Unit
) : RecyclerView.Adapter<RecentStripAdapter.ViewHolder>() {

    data class RecentItem(
        val channel: Channel,
        val displayNumber: Int
    )

    private var attachedRv: RecyclerView? = null
    private var items: List<RecentItem> = emptyList()
    private var playingUrl: String? = null
    private var accentColor: Int = 0xFFFFFFFF.toInt()

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        attachedRv = recyclerView
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (attachedRv === recyclerView) attachedRv = null
        super.onDetachedFromRecyclerView(recyclerView)
    }

    private fun safeNotify(action: () -> Unit) {
        val rv = attachedRv
        if (rv != null && rv.isComputingLayout) {
            rv.post { try { action() } catch (_: Exception) { } }
        } else {
            action()
        }
    }

    fun submitList(newItems: List<RecentItem>, currentPlayingUrl: String?, accent: Int) {
        items = newItems.toList()
        playingUrl = currentPlayingUrl
        accentColor = accent
        safeNotify { notifyDataSetChanged() }
    }

    fun setAccentColor(accent: Int) {
        if (accentColor == accent) return
        accentColor = accent
        safeNotify { notifyDataSetChanged() }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_recent_card, parent, false)
        return ViewHolder(v)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        if (position !in items.indices) return
        holder.bind(items[position])
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        TvFocusAnimator.resetImmediate(holder.itemView)
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivRecentLogo)
        private val tvFallback: TextView = itemView.findViewById(R.id.tvRecentLogoFallback)
        private val tvNumber: TextView = itemView.findViewById(R.id.tvRecentNumber)
        private val ivPlayingDot: ImageView = itemView.findViewById(R.id.ivRecentPlayingDot)
        private val tvName: TextView = itemView.findViewById(R.id.tvRecentName)
        private val tvEpg: TextView = itemView.findViewById(R.id.tvRecentEpg)
        private var appliedAccent: Int = 0

        init {
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in items.indices) {
                    TvFocusAnimator.onSelectSound?.invoke()
                    onChannelClick(items[pos].channel)
                }
            }
            TvFocusAnimator.attach(itemView, scale = 1.0f) { hasFocus ->
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in items.indices) return@attach
                val isPlaying = items[pos].channel.url == playingUrl
                applyStyle(isPlaying, hasFocus)
                if (hasFocus) onCardFocused()
            }
        }

        fun bind(entry: RecentItem) {
            if (!itemView.hasFocus()) TvFocusAnimator.resetImmediate(itemView)
            val ctx = itemView.context
            if (appliedAccent != accentColor) {
                appliedAccent = accentColor
                itemView.background = AccentTheme.createFocusItemDrawable(ctx, accentColor, 14f, isChip = true)
            }

            val ch = entry.channel
            val isPlaying = ch.url == playingUrl
            itemView.isSelected = isPlaying

            tvFallback.text = entry.displayNumber.toString()
            tvNumber.text = "#${entry.displayNumber}"
            logoLoader.load(ch.logo, ivLogo, tvFallback, ch.name, accentColor)
            ivPlayingDot.visibility = if (isPlaying) View.VISIBLE else View.GONE
            tvName.text = ch.name

            val liveProg = epgManager.getCurrentAndNext(ch.epgId, channelName = ch.name).first
            tvEpg.text = liveProg?.title?.takeIf { it.isNotBlank() } ?: ch.category
            applyStyle(isPlaying, itemView.hasFocus())
        }

        private fun applyStyle(isPlaying: Boolean, hasFocus: Boolean) {
            val ctx = itemView.context
            tvName.setTextColor(
                when {
                    hasFocus -> ContextCompat.getColor(ctx, R.color.text_primary)
                    isPlaying -> accentColor
                    else -> ContextCompat.getColor(ctx, R.color.text_primary)
                }
            )
            tvName.setTypeface(null, if (hasFocus || isPlaying) Typeface.BOLD else Typeface.NORMAL)
        }
    }
}
