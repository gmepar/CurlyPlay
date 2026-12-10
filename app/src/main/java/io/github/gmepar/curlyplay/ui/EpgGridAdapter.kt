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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EpgGridAdapter(
    private val logoLoader: LogoLoader,
    private val epgManager: EpgManager,
    private val onChannelClick: (Channel) -> Unit,
    private val onChannelArchive: (Channel) -> Unit,
    private val onRowFocused: ((Channel, Int) -> Unit)? = null
) : RecyclerView.Adapter<EpgGridAdapter.ViewHolder>() {

    private var attachedRecyclerView: RecyclerView? = null
    private var channels: List<Channel> = emptyList()
    private var playingUrl: String? = null
    private var accentColor: Int = 0xFFFFFFFF.toInt()
    private var largeText: Boolean = false
    private val clockFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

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
        accent: Int,
        isLargeText: Boolean
    ) {
        channels = newChannels.toList()
        playingUrl = currentPlayingUrl
        accentColor = accent
        largeText = isLargeText
        safeNotify { notifyDataSetChanged() }
    }

    fun indexOfUrl(url: String?): Int {
        if (url == null) return -1
        return channels.indexOfFirst { it.url == url }
    }

    fun channelAt(position: Int): Channel? = channels.getOrNull(position)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_epg_grid_row, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        if (position !in channels.indices) return
        holder.bind(channels[position], position)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.onRecycled()
    }

    override fun getItemCount(): Int = channels.size

    private fun formatTime(ms: Long): String = clockFmt.format(Date(ms))

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivEpgRowLogo)
        private val tvNumber: TextView = itemView.findViewById(R.id.tvEpgRowNumber)
        private val tvChannel: TextView = itemView.findViewById(R.id.tvEpgRowChannel)
        private val tvNumberSub: TextView = itemView.findViewById(R.id.tvEpgRowNumberSub)
        private val eqPlaying: EqualizerIndicatorView = itemView.findViewById(R.id.eqEpgRowPlaying)
        private val tvCurrTitle: TextView = itemView.findViewById(R.id.tvEpgRowCurrTitle)
        private val tvCurrTime: TextView = itemView.findViewById(R.id.tvEpgRowCurrTime)
        private val pbProgress: ProgressBar = itemView.findViewById(R.id.pbEpgRowProgress)
        private val tvNextTime: TextView = itemView.findViewById(R.id.tvEpgRowNextTime)
        private val tvNextTitle: TextView = itemView.findViewById(R.id.tvEpgRowNextTitle)
        private val tv48hHint: TextView = itemView.findViewById(R.id.tvEpgRow48h)
        private val ivChevron: ImageView = itemView.findViewById(R.id.ivEpgRowChevron)

        private var appliedAccent: Int = 0

        init {
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in channels.indices) return@setOnClickListener
                TvFocusAnimator.onSelectSound?.invoke()
                onChannelClick(channels[pos])
            }
            itemView.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in channels.indices) {
                    false
                } else {
                    onChannelArchive(channels[pos])
                    true
                }
            }
            TvFocusAnimator.attach(itemView, scale = 1.0f) { hasFocus ->
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in channels.indices) return@attach
                val ch = channels[pos]
                applyFocusColors(ch, hasFocus)
                if (hasFocus) {
                    onRowFocused?.invoke(ch, pos)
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
                pbProgress.progressDrawable = AccentTheme.createProgressDrawable(ctx, accentColor)
                eqPlaying.setBarColor(accentColor)
            }

            val num = if (channel.number > 0) channel.number else position + 1
            tvNumber.text = num.toString()
            tvNumberSub.text = "#$num · ${channel.category}"
            tvChannel.text = channel.name
            tvChannel.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (largeText) 17.5f else 15f)
            tvCurrTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (largeText) 16f else 14f)
            tvNextTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (largeText) 14.5f else 13f)

            logoLoader.load(channel.logo, ivLogo, tvNumber, channel.name, accentColor)

            val isPlaying = channel.url == playingUrl
            itemView.isSelected = isPlaying
            if (isPlaying) {
                eqPlaying.visibility = View.VISIBLE
            } else {
                eqPlaying.stop()
                eqPlaying.visibility = View.GONE
            }

            val nowMs = System.currentTimeMillis()
            val (curr, next) = epgManager.getCurrentAndNext(channel.epgId, nowMs, channel.name)

            if (curr != null) {
                tvCurrTitle.text = curr.title
                tvCurrTitle.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                tvCurrTime.text = "${formatTime(curr.startMs)}–${formatTime(curr.endMs)}"
                tvCurrTime.visibility = View.VISIBLE

                val duration = (curr.endMs - curr.startMs).coerceAtLeast(1L)
                val elapsed = (nowMs - curr.startMs).coerceIn(0L, duration)
                pbProgress.progress = ((elapsed * 100L) / duration).toInt()
                pbProgress.visibility = View.VISIBLE
            } else {
                tvCurrTitle.text = ctx.getString(R.string.epg_grid_unavailable)
                tvCurrTitle.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                tvCurrTime.visibility = View.GONE
                pbProgress.visibility = View.GONE
            }

            if (next != null) {
                tvNextTime.text = ctx.getString(R.string.epg_next_prefix, formatTime(next.startMs))
                tvNextTitle.text = next.title
                tvNextTime.visibility = View.VISIBLE
                tvNextTitle.visibility = View.VISIBLE
            } else {
                tvNextTime.visibility = View.GONE
                tvNextTitle.visibility = View.GONE
            }

            applyFocusColors(channel, itemView.hasFocus())
        }

        fun onRecycled() {
            TvFocusAnimator.resetImmediate(itemView)
            eqPlaying.stop()
            logoLoader.cancel(ivLogo)
        }

        private fun applyFocusColors(channel: Channel, hasFocus: Boolean) {
            val ctx = itemView.context
            val isPlaying = channel.url == playingUrl
            tvChannel.setTextColor(
                when {
                    isPlaying && !hasFocus -> accentColor
                    else -> ContextCompat.getColor(ctx, R.color.text_primary)
                }
            )
            tvChannel.setTypeface(null, if (hasFocus || isPlaying) Typeface.BOLD else Typeface.NORMAL)
            if (hasFocus) {
                tv48hHint.setTextColor(accentColor)
                tv48hHint.alpha = 1.0f
                ivChevron.setColorFilter(accentColor)
                ivChevron.alpha = 1.0f
            } else {
                tv48hHint.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                tv48hHint.alpha = 0.72f
                ivChevron.clearColorFilter()
                ivChevron.alpha = 0.48f
            }
        }
    }
}
