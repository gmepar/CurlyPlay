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
import io.github.gmepar.curlyplay.data.LogoLoader
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.EpgProgram
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OnNowAdapter(
    private val logoLoader: LogoLoader,
    private val onItemClick: (Channel, EpgProgram) -> Unit,
    private val onItemDetail: (Channel, EpgProgram) -> Unit,
    private val onRowFocused: ((Channel, EpgProgram, Int) -> Unit)? = null
) : RecyclerView.Adapter<OnNowAdapter.ViewHolder>() {

    data class Entry(
        val channel: Channel,
        val program: EpgProgram
    )

    private var attachedRecyclerView: RecyclerView? = null
    private var entries: List<Entry> = emptyList()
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
        newEntries: List<Entry>,
        currentPlayingUrl: String?,
        accent: Int,
        isLargeText: Boolean
    ) {
        entries = newEntries.toList()
        playingUrl = currentPlayingUrl
        accentColor = accent
        largeText = isLargeText
        safeNotify { notifyDataSetChanged() }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_on_now_row, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        if (position !in entries.indices) return
        holder.bind(entries[position], position)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.onRecycled()
    }

    override fun getItemCount(): Int = entries.size

    private fun formatTime(ms: Long): String = clockFmt.format(Date(ms))

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivOnNowLogo)
        private val tvFallback: TextView = itemView.findViewById(R.id.tvOnNowFallback)
        private val tvChannel: TextView = itemView.findViewById(R.id.tvOnNowChannel)
        private val tvChannelCat: TextView = itemView.findViewById(R.id.tvOnNowChannelCat)
        private val eqPlaying: EqualizerIndicatorView = itemView.findViewById(R.id.eqOnNowPlaying)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvOnNowTitle)
        private val tvDesc: TextView = itemView.findViewById(R.id.tvOnNowDesc)
        private val pbProgress: ProgressBar = itemView.findViewById(R.id.pbOnNowProgress)
        private val tvTime: TextView = itemView.findViewById(R.id.tvOnNowTime)
        private val tvRemaining: TextView = itemView.findViewById(R.id.tvOnNowRemaining)

        private var appliedAccent: Int = 0

        init {
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in entries.indices) return@setOnClickListener
                val e = entries[pos]
                TvFocusAnimator.onSelectSound?.invoke()
                onItemClick(e.channel, e.program)
            }
            itemView.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in entries.indices) {
                    false
                } else {
                    val e = entries[pos]
                    onItemDetail(e.channel, e.program)
                    true
                }
            }
            TvFocusAnimator.attach(itemView, scale = 1.0f) { hasFocus ->
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in entries.indices) return@attach
                val e = entries[pos]
                applyFocusColors(e.channel, hasFocus)
                if (hasFocus) {
                    onRowFocused?.invoke(e.channel, e.program, pos)
                }
            }
        }

        fun bind(entry: Entry, position: Int) {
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

            val ch = entry.channel
            val prog = entry.program
            val num = if (ch.number > 0) ch.number else position + 1
            tvFallback.text = num.toString()
            tvChannel.text = ch.name
            val catLabel = prog.category.ifEmpty { ch.category }
            tvChannelCat.text = if (catLabel.isNotBlank()) "#$num · $catLabel" else "#$num"
            tvChannel.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (largeText) 17f else 15f)
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (largeText) 17f else 15f)
            tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (largeText) 13.5f else 12f)

            logoLoader.load(ch.logo, ivLogo, tvFallback, ch.name, accentColor)

            val isPlaying = ch.url == playingUrl
            itemView.isSelected = isPlaying
            if (isPlaying) {
                eqPlaying.visibility = View.VISIBLE
            } else {
                eqPlaying.stop()
                eqPlaying.visibility = View.GONE
            }

            tvTitle.text = prog.title
            if (prog.description.isNotBlank()) {
                tvDesc.text = prog.description
                tvDesc.visibility = View.VISIBLE
            } else {
                tvDesc.visibility = View.GONE
            }

            val nowMs = System.currentTimeMillis()
            val duration = (prog.endMs - prog.startMs).coerceAtLeast(1L)
            val elapsed = (nowMs - prog.startMs).coerceIn(0L, duration)
            pbProgress.progress = ((elapsed * 100L) / duration).toInt()

            tvTime.text = "${formatTime(prog.startMs)}–${formatTime(prog.endMs)}"
            val remMin = (((prog.endMs - nowMs).coerceAtLeast(0L) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            tvRemaining.text = ctx.getString(R.string.on_now_remaining_min, remMin)

            applyFocusColors(ch, itemView.hasFocus())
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
                if (isPlaying && !hasFocus) accentColor else ContextCompat.getColor(ctx, R.color.text_primary)
            )
            tvChannel.setTypeface(null, if (hasFocus || isPlaying) Typeface.BOLD else Typeface.NORMAL)
        }
    }
}
