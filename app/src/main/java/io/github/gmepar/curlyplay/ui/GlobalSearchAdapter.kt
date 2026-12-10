package io.github.gmepar.curlyplay.ui

import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.data.EpgManager
import io.github.gmepar.curlyplay.data.LogoLoader
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.EpgProgram
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Combined Global Search adapter showing both matching Channels and Live/Upcoming EPG Programs.
 */
class GlobalSearchAdapter(
    private val logoLoader: LogoLoader,
    private val epgManager: EpgManager?,
    private val playingUrl: String?,
    private val favoriteUrls: Set<String>,
    private val pinnedUrls: Set<String>,
    private val largeText: Boolean,
    private val accentColor: Int,
    private val onChannelClick: (Channel) -> Unit,
    private val onProgramClick: (Channel, EpgProgram, Boolean) -> Unit,
    private val onProgramLongClick: (Channel, EpgProgram, Boolean) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class SearchRow {
        data class Header(val title: String) : SearchRow()
        data class ChannelItem(val channel: Channel, val number: Int) : SearchRow()
        data class ProgramItem(val channel: Channel, val program: EpgProgram, val isLive: Boolean) : SearchRow()
    }

    private var attachedRecyclerView: RecyclerView? = null
    private var rows: List<SearchRow> = emptyList()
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
                    // Safe cleanup if detached
                }
            }
        } else {
            action()
        }
    }

    fun submitRows(newRows: List<SearchRow>) {
        rows = newRows.toList()
        safeNotify { notifyDataSetChanged() }
    }

    override fun getItemViewType(position: Int): Int {
        return when (rows.getOrNull(position)) {
            is SearchRow.Header -> TYPE_HEADER
            is SearchRow.ProgramItem -> TYPE_PROGRAM
            else -> TYPE_CHANNEL
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            TYPE_HEADER -> {
                val density = parent.resources.displayMetrics.density
                val tv = TextView(parent.context).apply {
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
                        (12 * density).toInt(),
                        (12 * density).toInt(),
                        (12 * density).toInt(),
                        (5 * density).toInt()
                    )
                }
                HeaderViewHolder(tv)
            }
            TYPE_PROGRAM -> {
                val view = LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_search_program, parent, false)
                ProgramViewHolder(view)
            }
            else -> {
                val view = LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_channel, parent, false)
                ChannelViewHolder(view)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = rows.getOrNull(position) ?: return
        when {
            holder is HeaderViewHolder && row is SearchRow.Header -> holder.bind(row)
            holder is ChannelViewHolder && row is SearchRow.ChannelItem -> holder.bind(row)
            holder is ProgramViewHolder && row is SearchRow.ProgramItem -> holder.bind(row)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        when (holder) {
            is ChannelViewHolder -> holder.onRecycled()
            is ProgramViewHolder -> holder.onRecycled()
        }
    }

    override fun getItemCount(): Int = rows.size

    private class HeaderViewHolder(private val tv: TextView) : RecyclerView.ViewHolder(tv) {
        fun bind(item: SearchRow.Header) {
            tv.text = item.title
        }
    }

    inner class ChannelViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivChannelLogo)
        private val tvNumber: TextView = itemView.findViewById(R.id.tvChannelNumber)
        private val tvName: TextView = itemView.findViewById(R.id.tvChannelName)
        private val tvEpg: TextView = itemView.findViewById(R.id.tvChannelEpg)
        private val pbEpg: ProgressBar = itemView.findViewById(R.id.pbChannelEpg)
        private val ivReorder: ImageView = itemView.findViewById(R.id.ivChannelReorder)
        private val ivPin: ImageView = itemView.findViewById(R.id.ivChannelPin)
        private val ivFavorite: ImageView = itemView.findViewById(R.id.ivChannelFavorite)
        private val eqPlaying: EqualizerIndicatorView = itemView.findViewById(R.id.eqChannelPlaying)

        init {
            val ctx = itemView.context
            itemView.background = AccentTheme.createFocusItemDrawable(ctx, accentColor, 14f, isChip = false)
            pbEpg.progressDrawable = AccentTheme.createProgressDrawable(ctx, accentColor)
            eqPlaying.setBarColor(accentColor)
            ivReorder.visibility = View.GONE
            TvFocusAnimator.attach(itemView, scale = 1.0f)
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                val row = rows.getOrNull(pos) as? SearchRow.ChannelItem ?: return@setOnClickListener
                onChannelClick(row.channel)
            }
        }

        fun bind(row: SearchRow.ChannelItem) {
            if (!itemView.hasFocus()) {
                TvFocusAnimator.resetImmediate(itemView)
            }
            val ch = row.channel
            val displayNum = if (ch.number > 0) ch.number else row.number
            tvNumber.text = displayNum.toString()
            tvName.text = ch.name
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
            logoLoader.load(ch.logo, ivLogo, tvNumber, ch.name, accentColor)

            val isPlaying = ch.url == playingUrl
            itemView.isSelected = isPlaying
            ivPin.visibility = if (pinnedUrls.contains(ch.url)) View.VISIBLE else View.GONE
            ivFavorite.visibility = if (favoriteUrls.contains(ch.url)) View.VISIBLE else View.GONE
            if (isPlaying) {
                eqPlaying.visibility = View.VISIBLE
            } else {
                eqPlaying.stop()
                eqPlaying.visibility = View.GONE
            }

            val nowMs = System.currentTimeMillis()
            val curr = epgManager?.getCurrentAndNext(ch.epgId, nowMs, ch.name)?.first
            if (curr != null) {
                tvEpg.text = curr.title
                tvEpg.visibility = View.VISIBLE
                val dur = (curr.endMs - curr.startMs).coerceAtLeast(1L)
                val elap = (nowMs - curr.startMs).coerceIn(0L, dur)
                pbEpg.progress = ((elap * 100L) / dur).toInt()
                pbEpg.visibility = View.VISIBLE
            } else {
                tvEpg.text = ch.category
                tvEpg.visibility = View.VISIBLE
                pbEpg.visibility = View.GONE
            }
        }

        fun onRecycled() {
            TvFocusAnimator.resetImmediate(itemView)
            eqPlaying.stop()
            logoLoader.cancel(ivLogo)
        }
    }

    inner class ProgramViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivSearchProgLogo)
        private val tvFallback: TextView = itemView.findViewById(R.id.tvSearchProgFallback)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvSearchProgTitle)
        private val tvMeta: TextView = itemView.findViewById(R.id.tvSearchProgMeta)
        private val pillLive: LinearLayout = itemView.findViewById(R.id.pillSearchProgLive)
        private val tvTime: TextView = itemView.findViewById(R.id.tvSearchProgTime)

        init {
            val ctx = itemView.context
            itemView.background = AccentTheme.createFocusItemDrawable(ctx, accentColor, 14f, isChip = false)
            TvFocusAnimator.attach(itemView, scale = 1.0f)
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                val row = rows.getOrNull(pos) as? SearchRow.ProgramItem ?: return@setOnClickListener
                onProgramClick(row.channel, row.program, row.isLive)
            }
            itemView.setOnLongClickListener {
                val pos = bindingAdapterPosition
                val row = rows.getOrNull(pos) as? SearchRow.ProgramItem ?: return@setOnLongClickListener false
                onProgramLongClick(row.channel, row.program, row.isLive)
                true
            }
        }

        fun bind(row: SearchRow.ProgramItem) {
            if (!itemView.hasFocus()) {
                TvFocusAnimator.resetImmediate(itemView)
            }
            val ch = row.channel
            val prog = row.program
            tvFallback.text = if (ch.number > 0) {
                ch.number.toString()
            } else {
                ch.name.take(2).uppercase(Locale.getDefault())
            }
            logoLoader.load(ch.logo, ivLogo, tvFallback, ch.name, accentColor)

            tvTitle.text = prog.title
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (largeText) 16.5f else 15f)
            tvMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (largeText) 13.5f else 12f)
            val numPrefix = if (ch.number > 0) "#${ch.number} " else ""
            tvMeta.text = if (prog.description.isNotBlank()) {
                "$numPrefix${ch.name} · ${prog.description}"
            } else {
                "$numPrefix${ch.name} · ${ch.category}"
            }

            if (row.isLive) {
                pillLive.visibility = View.VISIBLE
                tvTime.visibility = View.GONE
            } else {
                pillLive.visibility = View.GONE
                tvTime.text = clockFmt.format(Date(prog.startMs))
                tvTime.visibility = View.VISIBLE
            }
        }

        fun onRecycled() {
            TvFocusAnimator.resetImmediate(itemView)
            logoLoader.cancel(ivLogo)
        }
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_CHANNEL = 1
        private const val TYPE_PROGRAM = 2
    }
}
