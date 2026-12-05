package com.mytv.hyundai.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.mytv.hyundai.R
import com.mytv.hyundai.model.CategoryItem
import com.mytv.hyundai.model.CategoryType

class CategoryAdapter(
    private val onCategoryFocused: (CategoryItem) -> Unit,
    private val onCategoryClicked: (CategoryItem) -> Unit
) : RecyclerView.Adapter<CategoryAdapter.ViewHolder>() {

    private var items: List<CategoryItem> = emptyList()
    private var activeCategoryKey: String = ""

    fun submitList(newItems: List<CategoryItem>, activeKey: String) {
        items = newItems
        activeCategoryKey = activeKey
        notifyDataSetChanged()
    }

    fun setActiveCategoryKey(newKey: String) {
        if (activeCategoryKey == newKey) return
        val oldIndex = items.indexOfFirst { it.key == activeCategoryKey }
        val newIndex = items.indexOfFirst { it.key == newKey }
        activeCategoryKey = newKey
        if (oldIndex >= 0) notifyItemChanged(oldIndex, PAYLOAD_SELECTION)
        if (newIndex >= 0) notifyItemChanged(newIndex, PAYLOAD_SELECTION)
    }

    fun indexOfKey(key: String): Int = items.indexOfFirst { it.key == key }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_category, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position], position)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) {
            holder.updateVisualState(items[position])
        } else {
            holder.bind(items[position], position)
        }
    }

    override fun getItemCount(): Int = items.size

    private fun isAction(type: CategoryType): Boolean =
        type == CategoryType.SEARCH || type == CategoryType.REFRESH || type == CategoryType.SETTINGS

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvTitle: TextView = itemView.findViewById(R.id.tvCategoryTitle)

        init {
            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onCategoryClicked(items[pos])
                }
            }
            itemView.setOnFocusChangeListener { _, hasFocus ->
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    val item = items[pos]
                    applyTextStyle(item, hasFocus)
                    if (hasFocus && !isAction(item.type)) {
                        onCategoryFocused(item)
                    }
                }
            }
        }

        fun bind(item: CategoryItem, position: Int) {
            tvTitle.text = item.title

            val isFirstAction = isAction(item.type) &&
                (position == 0 || !isAction(items[position - 1].type))

            val lp = itemView.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null) {
                val density = itemView.resources.displayMetrics.density
                val topMarginDp = if (isFirstAction) 14 else 2
                val targetTop = (topMarginDp * density).toInt()
                if (lp.topMargin != targetTop) {
                    lp.topMargin = targetTop
                    itemView.layoutParams = lp
                }
            }

            updateVisualState(item)
        }

        fun updateVisualState(item: CategoryItem) {
            itemView.isSelected = !isAction(item.type) && item.key == activeCategoryKey
            applyTextStyle(item, itemView.hasFocus())
        }

        private fun applyTextStyle(item: CategoryItem, hasFocus: Boolean) {
            val ctx = itemView.context
            val action = isAction(item.type)
            val isActive = !action && item.key == activeCategoryKey
            val colorRes = when {
                hasFocus -> R.color.text_primary
                action -> R.color.accent_blue
                isActive -> R.color.text_primary
                else -> R.color.text_secondary
            }
            tvTitle.setTextColor(ContextCompat.getColor(ctx, colorRes))
            tvTitle.setTypeface(
                null,
                if (hasFocus || isActive || action) Typeface.BOLD else Typeface.NORMAL
            )
        }
    }

    companion object {
        private const val PAYLOAD_SELECTION = "selection"
    }
}
