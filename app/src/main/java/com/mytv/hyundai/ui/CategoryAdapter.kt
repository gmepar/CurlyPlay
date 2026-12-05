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
        holder.bind(items[position])
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) {
            holder.updateVisualState(items[position])
        } else {
            holder.bind(items[position])
        }
    }

    override fun getItemCount(): Int = items.size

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
                    if (hasFocus && item.type != CategoryType.REFRESH) {
                        onCategoryFocused(item)
                    }
                }
            }
        }

        fun bind(item: CategoryItem) {
            tvTitle.text = item.title

            val lp = itemView.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null) {
                val density = itemView.resources.displayMetrics.density
                val topMarginDp = if (item.type == CategoryType.REFRESH) 14 else 2
                val targetTop = (topMarginDp * density).toInt()
                if (lp.topMargin != targetTop) {
                    lp.topMargin = targetTop
                    itemView.layoutParams = lp
                }
            }

            updateVisualState(item)
        }

        fun updateVisualState(item: CategoryItem) {
            itemView.isSelected = item.type != CategoryType.REFRESH && item.key == activeCategoryKey
            applyTextStyle(item, itemView.hasFocus())
        }

        private fun applyTextStyle(item: CategoryItem, hasFocus: Boolean) {
            val ctx = itemView.context
            val isActive = item.type != CategoryType.REFRESH && item.key == activeCategoryKey
            val colorRes = when {
                item.type == CategoryType.REFRESH -> R.color.accent_blue
                hasFocus || isActive -> R.color.text_primary
                else -> R.color.text_secondary
            }
            tvTitle.setTextColor(ContextCompat.getColor(ctx, colorRes))
            tvTitle.setTypeface(
                null,
                if (hasFocus || isActive || item.type == CategoryType.REFRESH) Typeface.BOLD else Typeface.NORMAL
            )
        }
    }

    companion object {
        private const val PAYLOAD_SELECTION = "selection"
    }
}
