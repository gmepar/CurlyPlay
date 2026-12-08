package io.github.gmepar.curlyplay.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.data.EpgManager
import io.github.gmepar.curlyplay.model.EpgProgram
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChannelScheduleAdapter(
    private val onProgramClick: (EpgProgram, Boolean) -> Unit,
    private val onProgramFocused: ((Int) -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var attachedRecyclerView: RecyclerView? = null
    private var items: List<EpgManager.ScheduleEntry> = emptyList()
    private var accentColor: Int = 0xFFFFFFFF.toInt()
    private var largeText: Boolean = false
    private var catchUpEnabled: Boolean = false
    private var referenceNowMs: Long = 0L
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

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
                    // Ignore late notify on detached RecyclerView
                }
            }
        } else {
            action()
        }
    }

    fun submitList(
        entries: List<EpgManager.ScheduleEntry>,
        accent: Int,
        large: Boolean,
        hasCatchUp: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ) {
        items = entries.toList()
        accentColor = accent
        largeText = large
        catchUpEnabled = hasCatchUp
        referenceNowMs = nowMs
        safeNotify { notifyDataSetChanged() }
    }

    fun findInitialFocusPosition(nowMs: Long = System.currentTimeMillis()): Int {
        val liveIdx = items.indexOfFirst { !it.isHeader && it.isLive }
        if (liveIdx >= 0) return liveIdx
        val nextIdx = items.indexOfFirst { !it.isHeader && (it.program?.startMs ?: 0L) >= nowMs }
        if (nextIdx >= 0) return nextIdx
        return items.indexOfFirst { !it.isHeader }.coerceAtLeast(0)
    }

    fun findNearestFocusablePosition(targetPos: Int, preferDown: Boolean): Int {
        if (items.isEmpty()) return 0
        val clamped = targetPos.coerceIn(0, items.lastIndex)
        if (!items[clamped].isHeader) return clamped
        val step = if (preferDown) 1 else -1
        var idx = clamped + step
        while (idx in items.indices) {
            if (!items[idx].isHeader) return idx
            idx += step
        }
        idx = clamped - step
        while (idx in items.indices) {
            if (!items[idx].isHeader) return idx
            idx -= step
        }
        return clamped
    }

    override fun getItemViewType(position: Int): Int =
        if (position in items.indices && items[position].isHeader) VIEW_TYPE_HEADER else VIEW_TYPE_PROGRAM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_HEADER) {
            HeaderViewHolder(inflater.inflate(R.layout.item_schedule_header, parent, false))
        } else {
            ProgramViewHolder(inflater.inflate(R.layout.item_channel_schedule, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (position !in items.indices) return
        val entry = items[position]
        when (holder) {
            is HeaderViewHolder -> holder.bind(entry.headerTitle)
            is ProgramViewHolder -> entry.program?.let { holder.bind(it, entry.isLive) }
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        if (holder is ProgramViewHolder) {
            TvFocusAnimator.resetImmediate(holder.itemView)
        }
    }

    override fun getItemCount(): Int = items.size

    inner class HeaderViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvHeader: TextView = itemView.findViewById(R.id.tvScheduleSectionHeader)

        fun bind(title: String) {
            tvHeader.text = title
            tvHeader.setTextColor(accentColor)
        }
    }

    inner class ProgramViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvTime: TextView = itemView.findViewById(R.id.tvScheduleTime)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvScheduleProgTitle)
        private val tvDesc: TextView = itemView.findViewById(R.id.tvScheduleProgDesc)
        private val tvCatchupBadge: TextView = itemView.findViewById(R.id.tvScheduleCatchupBadge)
        private val pillLive: LinearLayout = itemView.findViewById(R.id.pillScheduleLive)
        private var appliedAccent: Int = 0

        init {
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in items.indices) return@setOnClickListener
                val entry = items[pos]
                val prog = entry.program ?: return@setOnClickListener
                TvFocusAnimator.onSelectSound?.invoke()
                onProgramClick(prog, entry.isLive)
            }
            TvFocusAnimator.attach(itemView, scale = 1.0f) { hasFocus ->
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in items.indices) return@attach
                val entry = items[pos]
                applyColors(entry.isLive, hasFocus)
                if (hasFocus) {
                    onProgramFocused?.invoke(pos)
                }
            }
        }

        fun bind(program: EpgProgram, isLive: Boolean) {
            if (!itemView.hasFocus()) {
                TvFocusAnimator.resetImmediate(itemView)
            }
            val ctx = itemView.context
            if (appliedAccent != accentColor) {
                appliedAccent = accentColor
                itemView.background = AccentTheme.createFocusItemDrawable(ctx, accentColor, 14f, isChip = false)
            }

            itemView.isSelected = isLive
            tvTime.text = "${timeFormat.format(Date(program.startMs))}–${timeFormat.format(Date(program.endMs))}"
            tvTitle.text = program.title
            tvTitle.textSize = if (largeText) 16.5f else 15f
            if (program.description.isNotBlank()) {
                tvDesc.text = program.description
                tvDesc.visibility = View.VISIBLE
            } else {
                tvDesc.visibility = View.GONE
            }
            val showCatchup = catchUpEnabled && !isLive && program.endMs <= referenceNowMs
            tvCatchupBadge.visibility = if (showCatchup) View.VISIBLE else View.GONE
            pillLive.visibility = if (isLive) View.VISIBLE else View.GONE
            applyColors(isLive, itemView.hasFocus())
        }

        private fun applyColors(isLive: Boolean, hasFocus: Boolean) {
            val ctx = itemView.context
            val titleColor = when {
                hasFocus -> ContextCompat.getColor(ctx, R.color.text_primary)
                isLive -> accentColor
                else -> ContextCompat.getColor(ctx, R.color.text_primary)
            }
            val timeColor = when {
                isLive -> accentColor
                hasFocus -> ContextCompat.getColor(ctx, R.color.text_primary)
                else -> ContextCompat.getColor(ctx, R.color.text_secondary)
            }
            tvTitle.setTextColor(titleColor)
            tvTitle.setTypeface(null, if (isLive || hasFocus) Typeface.BOLD else Typeface.NORMAL)
            tvTime.setTextColor(timeColor)
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_PROGRAM = 1
    }
}
