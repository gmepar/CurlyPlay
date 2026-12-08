package io.github.gmepar.curlyplay.ui

import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.model.CategoryItem
import io.github.gmepar.curlyplay.model.CategoryType

class CategoryAdapter(
    private val onCategoryFocused: (CategoryItem, Int) -> Unit,
    private val onCategoryClicked: (CategoryItem) -> Unit
) : RecyclerView.Adapter<CategoryAdapter.ViewHolder>() {

    private var attachedRecyclerView: RecyclerView? = null
    private var items: List<CategoryItem> = emptyList()
    private var activeCategoryKey: String = ""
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

    fun submitList(newItems: List<CategoryItem>, activeKey: String) {
        items = newItems.toList()
        activeCategoryKey = activeKey
        safeNotify { notifyDataSetChanged() }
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

    fun setActiveCategoryKey(newKey: String) {
        if (activeCategoryKey == newKey) return
        val oldKey = activeCategoryKey
        activeCategoryKey = newKey
        safeNotify {
            val oldIndex = items.indexOfFirst { it.key == oldKey }
            val newIndex = items.indexOfFirst { it.key == newKey }
            if (oldIndex in items.indices) notifyItemChanged(oldIndex, PAYLOAD_SELECTION)
            if (newIndex in items.indices) notifyItemChanged(newIndex, PAYLOAD_SELECTION)
        }
    }

    fun indexOfKey(key: String): Int = items.indexOfFirst { it.key == key }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_category, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        if (position !in items.indices) return
        holder.bind(items[position], position)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (position !in items.indices) return
        if (payloads.isNotEmpty()) {
            holder.updateVisualState(items[position])
        } else {
            holder.bind(items[position], position)
        }
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.resetScale()
    }

    override fun getItemCount(): Int = items.size

    private fun isAction(type: CategoryType): Boolean =
        type == CategoryType.SEARCH ||
            type == CategoryType.ON_NOW ||
            type == CategoryType.GUIDE ||
            type == CategoryType.REFRESH ||
            type == CategoryType.SETTINGS

    private fun iconForItem(item: CategoryItem): Int = when (item.type) {
        CategoryType.ALL -> R.drawable.ic_tv
        CategoryType.FAVORITES -> R.drawable.ic_star_outline
        CategoryType.TOP_WATCHED -> R.drawable.ic_top_watched
        CategoryType.RECENT -> R.drawable.ic_clock
        CategoryType.CONTINUE_WATCHING -> R.drawable.ic_continue
        CategoryType.SEARCH -> R.drawable.ic_search
        CategoryType.ON_NOW -> R.drawable.ic_live_now
        CategoryType.GUIDE -> R.drawable.ic_guide
        CategoryType.REFRESH -> R.drawable.ic_refresh
        CategoryType.SETTINGS -> R.drawable.ic_settings
        CategoryType.CATEGORY -> when (item.title) {
            "რადიო", "მუსიკა" -> R.drawable.ic_music
            else -> R.drawable.ic_tv
        }
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val dividerTop: View = itemView.findViewById(R.id.viewCategoryDivider)
        val rowCard: View = itemView.findViewById(R.id.categoryRowCard)
        private val ivIcon: ImageView = itemView.findViewById(R.id.ivCategoryIcon)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvCategoryTitle)
        private val tvCount: TextView = itemView.findViewById(R.id.tvCategoryCount)

        private var appliedAccent: Int = 0

        init {
            rowCard.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in items.indices) return@setOnClickListener
                TvFocusAnimator.onSelectSound?.invoke()
                onCategoryClicked(items[pos])
            }
            TvFocusAnimator.attach(rowCard, scale = 1.0f) { hasFocus ->
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos !in items.indices) return@attach
                val item = items[pos]
                applyTextStyle(item, hasFocus)
                if (hasFocus) {
                    onCategoryFocused(item, pos)
                }
            }
        }

        fun bind(item: CategoryItem, position: Int) {
            if (!rowCard.hasFocus()) {
                TvFocusAnimator.resetImmediate(rowCard)
            }
            if (appliedAccent != accentColor) {
                appliedAccent = accentColor
                rowCard.background = AccentTheme.createFocusItemDrawable(itemView.context, accentColor, 14f, isChip = false)
            }

            ivIcon.setImageResource(iconForItem(item))
            tvTitle.text = item.title
            tvTitle.setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                itemView.resources.getDimension(
                    if (largeText) R.dimen.text_category_title_lg else R.dimen.text_category_title_std
                )
            )

            val showDivider = item.type == CategoryType.CATEGORY &&
                position > 0 && position - 1 in items.indices &&
                items[position - 1].type != CategoryType.CATEGORY
            dividerTop.visibility = if (showDivider) View.VISIBLE else View.GONE

            val countVal = item.count
            if (countVal != null && !isAction(item.type)) {
                tvCount.text = countVal.toString()
                tvCount.visibility = View.VISIBLE
            } else {
                tvCount.visibility = View.GONE
            }

            updateVisualState(item)
        }

        fun updateVisualState(item: CategoryItem) {
            rowCard.isSelected = !isAction(item.type) && item.key == activeCategoryKey
            applyTextStyle(item, rowCard.hasFocus())
        }

        fun resetScale() {
            TvFocusAnimator.resetImmediate(rowCard)
        }

        private fun applyTextStyle(item: CategoryItem, hasFocus: Boolean) {
            val ctx = itemView.context
            val action = isAction(item.type)
            val isActive = !action && item.key == activeCategoryKey
            val textColor = when {
                hasFocus -> ContextCompat.getColor(ctx, R.color.text_primary)
                isActive -> accentColor
                action -> ContextCompat.getColor(ctx, R.color.text_primary)
                else -> ContextCompat.getColor(ctx, R.color.text_secondary)
            }
            tvTitle.setTextColor(textColor)
            tvTitle.setTypeface(
                null,
                if (hasFocus || isActive) Typeface.BOLD else Typeface.NORMAL
            )
            ivIcon.alpha = if (hasFocus || isActive || action) 1.0f else 0.62f
            tvCount.setTextColor(
                if (hasFocus || isActive) accentColor else ContextCompat.getColor(ctx, R.color.text_secondary)
            )
        }
    }

    companion object {
        private const val PAYLOAD_SELECTION = "selection"
    }
}
