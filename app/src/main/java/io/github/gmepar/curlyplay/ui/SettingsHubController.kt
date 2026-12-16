package io.github.gmepar.curlyplay.ui

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.gmepar.curlyplay.R

/**
 * Clean 2-Pane Categorized Floating TV Settings Hub (Left Category Rail ~34% |
 * Right Options Pane ~66%) with live in-place refresh and zero focus loss.
 */
class SettingsHubController(
    private val activity: Activity,
    private val categories: List<SettingsCategory>,
    private val footerText: String,
    private val getAccentColor: () -> Int,
    private val getSurfaceThemeId: () -> Int,
    private val isLargeText: () -> Boolean,
    private val buildOptionsForCategory: (categoryId: Int) -> List<SettingsOption>,
    private val systemCategoryId: Int = -1,
    private val getSystemHealthSummary: (() -> SystemHealthSnapshot?)? = null
) {

    data class SystemHealthSnapshot(
        val ramText: String,
        val epgText: String,
        val remoteText: String,
        val crashText: String,
        val deviceTierText: String = ""
    )

    data class SettingsCategory(
        val id: Int,
        val title: String,
        val iconRes: Int
    )

    data class SettingsOption(
        val title: String,
        val iconRes: Int,
        val value: String? = null,
        val toggleState: Boolean? = null,
        val isToggle: Boolean = toggleState != null,
        val isChecked: Boolean = toggleState == true,
        val swatchColor: Int? = null,
        val highlightValue: Boolean = false,
        val dismissHubOnClick: Boolean = false,
        val onClick: () -> Unit
    )

    private var activeDialog: Dialog? = null
    private var rootView: LinearLayout? = null
    private var leftRailView: LinearLayout? = null
    private var tvActiveCategory: TextView? = null
    private var healthCardView: LinearLayout? = null
    private var tvHealthDeviceTier: TextView? = null
    private var tvHealthRam: TextView? = null
    private var tvHealthEpg: TextView? = null
    private var tvHealthRemote: TextView? = null
    private var tvHealthCrash: TextView? = null
    private var rvCategories: RecyclerView? = null
    private var rvOptions: RecyclerView? = null

    private var activeCategoryIndex: Int = 0
    private var lastFocusedOptionIndex: Int = 0
    private var appliedSurfaceThemeId: Int = -1
    private var categoryAdapter: SettingsCategoryAdapter? = null
    private var optionAdapter: SettingsOptionAdapter? = null

    fun isShowing(): Boolean = activeDialog?.isShowing == true

    fun dismiss() {
        try {
            activeDialog?.dismiss()
        } catch (_: Exception) {
            // Safe dismiss
        }
        activeDialog = null
        rootView = null
        leftRailView = null
        tvActiveCategory = null
        healthCardView = null
        tvHealthDeviceTier = null
        tvHealthRam = null
        tvHealthEpg = null
        tvHealthRemote = null
        tvHealthCrash = null
        rvCategories = null
        rvOptions = null
        appliedSurfaceThemeId = -1
    }

    fun show(initialCategoryIndex: Int = 0) {
        dismiss()
        if (categories.isEmpty()) return

        activeCategoryIndex = initialCategoryIndex.coerceIn(0, categories.lastIndex)
        lastFocusedOptionIndex = 0

        val dialog = Dialog(activity, R.style.Theme_CurlyPlay_Dialog)
        dialog.setCanceledOnTouchOutside(true)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_settings_hub, null) as LinearLayout
        val leftRail: LinearLayout = root.findViewById(R.id.settingsLeftRail)
        val tvActiveCat: TextView = root.findViewById(R.id.tvSettingsActiveCategory)
        val healthCard: LinearLayout = root.findViewById(R.id.settingsHealthCard)
        val healthDeviceTier: TextView = root.findViewById(R.id.tvHealthDeviceTier)
        val healthRam: TextView = root.findViewById(R.id.tvHealthRam)
        val healthEpg: TextView = root.findViewById(R.id.tvHealthEpg)
        val healthRemote: TextView = root.findViewById(R.id.tvHealthRemote)
        val healthCrash: TextView = root.findViewById(R.id.tvHealthCrash)
        val rvCats: RecyclerView = root.findViewById(R.id.rvSettingsCategories)
        val rvOpts: RecyclerView = root.findViewById(R.id.rvSettingsOptions)
        val tvFooter: TextView = root.findViewById(R.id.tvSettingsHubFooter)

        activeDialog = dialog
        rootView = root
        leftRailView = leftRail
        tvActiveCategory = tvActiveCat
        healthCardView = healthCard
        tvHealthDeviceTier = healthDeviceTier
        tvHealthRam = healthRam
        tvHealthEpg = healthEpg
        tvHealthRemote = healthRemote
        tvHealthCrash = healthCrash
        rvCategories = rvCats
        rvOptions = rvOpts
        tvFooter.text = footerText

        applySurfaceTheme(force = true)

        val optAdapter = SettingsOptionAdapter(
            accentColor = getAccentColor(),
            largeText = isLargeText(),
            onFocused = { pos -> lastFocusedOptionIndex = pos },
            onClicked = { opt, pos ->
                lastFocusedOptionIndex = pos
                if (opt.dismissHubOnClick) {
                    dialog.dismiss()
                }
                opt.onClick()
            }
        )
        optionAdapter = optAdapter

        val catAdapter = SettingsCategoryAdapter(
            items = categories,
            accentColor = getAccentColor(),
            largeText = isLargeText(),
            selectedIndex = activeCategoryIndex,
            onFocused = { idx ->
                if (idx != activeCategoryIndex && idx in categories.indices) {
                    activeCategoryIndex = idx
                    lastFocusedOptionIndex = 0
                    reloadOptionsForActiveCategory()
                }
            },
            onClicked = { idx ->
                if (idx in categories.indices) {
                    activeCategoryIndex = idx
                    reloadOptionsForActiveCategory()
                    focusOptionRow(0)
                }
            }
        )
        categoryAdapter = catAdapter

        val cacheSize = MenuDialogs.recommendedViewCacheSize()
        rvCats.layoutManager = SafeLinearLayoutManager(activity)
        rvCats.adapter = catAdapter
        rvCats.itemAnimator = null
        rvCats.setHasFixedSize(true)
        rvCats.setItemViewCacheSize(cacheSize)

        rvOpts.layoutManager = SafeLinearLayoutManager(activity)
        rvOpts.adapter = optAdapter
        rvOpts.itemAnimator = null
        rvOpts.setHasFixedSize(true)
        rvOpts.setItemViewCacheSize(cacheSize)

        reloadOptionsForActiveCategory()

        MenuDialogs.attachShortcutKeyListener(
            dialog = dialog,
            surface = MenuDialogs.ActiveToggleSurface.SETTINGS_HUB,
            delegate = DialogInterface.OnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@OnKeyListener false
                val focusView = dialog.currentFocus
                val inCats = isDescendantOf(focusView, rvCats)
                val inOpts = isDescendantOf(focusView, rvOpts)
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (inCats) {
                            focusOptionRow(0)
                            return@OnKeyListener true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (inOpts) {
                            focusCategoryRow(activeCategoryIndex)
                            return@OnKeyListener true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (inCats && focusedAdapterPos(rvCats) == 0) return@OnKeyListener true
                        if (inOpts && focusedAdapterPos(rvOpts) == 0) return@OnKeyListener true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (inCats && focusedAdapterPos(rvCats) >= catAdapter.itemCount - 1) return@OnKeyListener true
                        if (inOpts && focusedAdapterPos(rvOpts) >= optAdapter.itemCount - 1) return@OnKeyListener true
                    }
                }
                false
            }
        )

        dialog.setOnDismissListener {
            if (activeDialog === dialog) {
                activeDialog = null
                rootView = null
                leftRailView = null
                tvActiveCategory = null
                healthCardView = null
                tvHealthDeviceTier = null
                tvHealthRam = null
                tvHealthEpg = null
                tvHealthRemote = null
                tvHealthCrash = null
                rvCategories = null
                rvOptions = null
            }
        }

        val dm = activity.resources.displayMetrics
        val overscanPx = (48 * dm.density).toInt()
        val dialogW = minOf((dm.widthPixels * 0.84f).toInt(), (920 * dm.density).toInt(), dm.widthPixels - overscanPx)
        val dialogH = minOf((dm.heightPixels * 0.82f).toInt(), dm.heightPixels - overscanPx)

        root.outlineProvider = ViewOutlineProvider.BACKGROUND
        root.clipToOutline = true
        dialog.setContentView(root)
        dialog.window?.setLayout(dialogW, dialogH)
        MenuDialogs.registerActiveDialog(dialog, MenuDialogs.ActiveToggleSurface.SETTINGS_HUB)
        dialog.show()
        TvFocusAnimator.animateDialogEnter(root)
        focusCategoryRow(activeCategoryIndex)
    }

    /**
     * Refreshes option pills, toggle states, SurfaceTheme, AccentTheme, and text size
     * live inside the currently open Settings Hub using targeted payload updates
     * (ZERO notifyDataSetChanged() calls on option toggles -> zero neighboring row flicker).
     */
    fun refreshLive(restoreOptionFocus: Boolean = true) {
        val dialog = activeDialog
        if (dialog == null || !dialog.isShowing) return
        val accent = getAccentColor()
        val large = isLargeText()
        applySurfaceTheme(force = false)
        categoryAdapter?.updateTheme(accent, large, activeCategoryIndex)
        optionAdapter?.updateTheme(accent, large)
        reloadOptionsForActiveCategory(inPlaceUpdate = true)
        if (restoreOptionFocus) {
            val rv = rvOptions
            val alreadyFocused = rv != null && isDescendantOf(dialog.currentFocus, rv)
            if (!alreadyFocused) {
                val count = optionAdapter?.itemCount ?: 0
                if (count > 0) {
                    focusOptionRow(lastFocusedOptionIndex.coerceIn(0, count - 1))
                }
            }
        }
    }

    private fun applySurfaceTheme(force: Boolean = false) {
        val themeId = getSurfaceThemeId()
        if (!force && appliedSurfaceThemeId == themeId) return
        appliedSurfaceThemeId = themeId
        rootView?.background = SurfaceTheme.createDialogDrawable(activity, themeId, cornerRadiusDp = 22f)
        leftRailView?.setBackgroundColor(SurfaceTheme.specFor(themeId).sidebar)
    }

    private fun reloadOptionsForActiveCategory(inPlaceUpdate: Boolean = false) {
        val cat = categories.getOrNull(activeCategoryIndex) ?: return
        tvActiveCategory?.text = cat.title
        categoryAdapter?.setSelectedIndex(activeCategoryIndex)
        val healthSnap = if (cat.id == systemCategoryId) getSystemHealthSummary?.invoke() else null
        if (healthSnap != null) {
            tvHealthDeviceTier?.apply {
                text = healthSnap.deviceTierText
                visibility = if (healthSnap.deviceTierText.isNotBlank()) View.VISIBLE else View.GONE
            }
            tvHealthRam?.text = healthSnap.ramText
            tvHealthEpg?.text = healthSnap.epgText
            tvHealthRemote?.text = healthSnap.remoteText
            tvHealthCrash?.text = healthSnap.crashText
            healthCardView?.visibility = View.VISIBLE
        } else {
            healthCardView?.visibility = View.GONE
        }
        val options = buildOptionsForCategory(cat.id)
        if (inPlaceUpdate) {
            optionAdapter?.updateOptionsInPlace(options)
        } else {
            optionAdapter?.submitList(options)
        }
    }

    private fun focusCategoryRow(index: Int) {
        val rv = rvCategories ?: return
        val safeIdx = index.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
        rv.scrollToPosition(safeIdx)
        rv.post {
            rv.findViewHolderForAdapterPosition(safeIdx)?.itemView?.requestFocus()
        }
    }

    private fun focusOptionRow(index: Int) {
        val rv = rvOptions ?: return
        val count = optionAdapter?.itemCount ?: 0
        if (count <= 0) return
        val safeIdx = index.coerceIn(0, count - 1)
        rv.scrollToPosition(safeIdx)
        rv.post {
            rv.findViewHolderForAdapterPosition(safeIdx)?.itemView?.requestFocus()
        }
    }

    private fun isDescendantOf(view: View?, container: View): Boolean {
        var cur = view
        while (cur != null) {
            if (cur === container) return true
            cur = cur.parent as? View
        }
        return false
    }

    private fun focusedAdapterPos(rv: RecyclerView): Int {
        val child = rv.focusedChild ?: return RecyclerView.NO_POSITION
        return rv.getChildAdapterPosition(child)
    }

    private class SettingsCategoryAdapter(
        private val items: List<SettingsCategory>,
        private var accentColor: Int,
        private var largeText: Boolean,
        private var selectedIndex: Int,
        private val onFocused: (Int) -> Unit,
        private val onClicked: (Int) -> Unit
    ) : RecyclerView.Adapter<SettingsCategoryAdapter.ViewHolder>() {

        private var attachedRv: RecyclerView? = null

        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long {
            return if (position in items.indices) items[position].id.toLong() else RecyclerView.NO_ID
        }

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

        fun setSelectedIndex(newIndex: Int) {
            if (selectedIndex == newIndex) return
            val old = selectedIndex
            selectedIndex = newIndex
            safeNotify {
                if (old in items.indices) notifyItemChanged(old, PAYLOAD_SELECTION_ONLY)
                if (newIndex in items.indices) notifyItemChanged(newIndex, PAYLOAD_SELECTION_ONLY)
            }
        }

        fun updateTheme(accent: Int, large: Boolean, activeIdx: Int) {
            val themeChanged = accentColor != accent || largeText != large
            if (!themeChanged) {
                setSelectedIndex(activeIdx)
                return
            }
            accentColor = accent
            largeText = large
            selectedIndex = activeIdx
            safeNotify {
                if (items.isNotEmpty()) notifyItemRangeChanged(0, items.size)
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_settings_category, parent, false)
            return ViewHolder(v)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            if (position !in items.indices) return
            holder.bind(items[position], position == selectedIndex)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
            if (position !in items.indices) return
            if (payloads.contains(PAYLOAD_SELECTION_ONLY)) {
                holder.bindSelectionOnly(position == selectedIndex)
            } else {
                holder.bind(items[position], position == selectedIndex)
            }
        }

        override fun onViewRecycled(holder: ViewHolder) {
            super.onViewRecycled(holder)
            TvFocusAnimator.resetImmediate(holder.itemView)
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivIcon: ImageView = itemView.findViewById(R.id.ivSettingsCatIcon)
            private val tvTitle: TextView = itemView.findViewById(R.id.tvSettingsCatTitle)
            private var appliedAccent: Int = 0

            init {
                itemView.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION && pos in items.indices) {
                        TvFocusAnimator.onSelectSound?.invoke()
                        onClicked(pos)
                    }
                }
                TvFocusAnimator.attach(itemView, scale = 1.0f) { hasFocus ->
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION || pos !in items.indices) return@attach
                    applyColors(pos == selectedIndex, hasFocus)
                    if (hasFocus) onFocused(pos)
                }
            }

            fun bind(cat: SettingsCategory, isSelected: Boolean) {
                if (!itemView.hasFocus()) TvFocusAnimator.resetImmediate(itemView)
                if (appliedAccent != accentColor) {
                    appliedAccent = accentColor
                    itemView.background = AccentTheme.createFocusItemDrawable(itemView.context, accentColor, 14f, isChip = false)
                }
                itemView.isSelected = isSelected
                ivIcon.setImageResource(cat.iconRes)
                tvTitle.text = cat.title
                tvTitle.textSize = if (largeText) 16f else 14.5f
                applyColors(isSelected, itemView.hasFocus())
            }

            fun bindSelectionOnly(isSelected: Boolean) {
                itemView.isSelected = isSelected
                applyColors(isSelected, itemView.hasFocus())
            }

            private fun applyColors(isSelected: Boolean, hasFocus: Boolean) {
                val ctx = itemView.context
                val color = when {
                    hasFocus -> ContextCompat.getColor(ctx, R.color.text_primary)
                    isSelected -> accentColor
                    else -> ContextCompat.getColor(ctx, R.color.text_secondary)
                }
                tvTitle.setTextColor(color)
                tvTitle.setTypeface(null, if (hasFocus || isSelected) Typeface.BOLD else Typeface.NORMAL)
                ivIcon.alpha = if (hasFocus || isSelected) 1.0f else 0.65f
            }
        }
    }

    private class SettingsOptionAdapter(
        private var accentColor: Int,
        private var largeText: Boolean,
        private val onFocused: (Int) -> Unit,
        private val onClicked: (SettingsOption, Int) -> Unit
    ) : RecyclerView.Adapter<SettingsOptionAdapter.ViewHolder>() {

        private var attachedRv: RecyclerView? = null
        private var items: List<SettingsOption> = emptyList()

        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long {
            if (position !in items.indices) return RecyclerView.NO_ID
            val titleHash = items[position].title.hashCode().toLong() and 0xFFFFFFFFL
            return (titleHash shl 8) or (position.toLong() and 0xFFL)
        }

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

        fun submitList(newItems: List<SettingsOption>) {
            val oldSize = items.size
            val next = newItems.toList()
            items = next
            safeNotify {
                val minSize = minOf(oldSize, next.size)
                if (minSize > 0) notifyItemRangeChanged(0, minSize)
                if (next.size > oldSize) {
                    notifyItemRangeInserted(oldSize, next.size - oldSize)
                } else if (oldSize > next.size) {
                    notifyItemRangeRemoved(next.size, oldSize - next.size)
                }
            }
        }

        /**
         * Diffs the current option list in-place and notifies ONLY changed rows via
         * PAYLOAD_VALUE_UPDATE so untouched neighboring rows never re-bind or flicker.
         */
        fun updateOptionsInPlace(newItems: List<SettingsOption>) {
            val oldItems = items
            val next = newItems.toList()
            val sameStructure = oldItems.size == next.size &&
                oldItems.indices.all { i ->
                    oldItems[i].title == next[i].title && oldItems[i].iconRes == next[i].iconRes
                }
            if (!sameStructure) {
                submitList(next)
                return
            }
            val changedIndices = ArrayList<Int>(4)
            for (i in next.indices) {
                val a = oldItems[i]
                val b = next[i]
                if (a.value != b.value ||
                    a.isToggle != b.isToggle ||
                    a.isChecked != b.isChecked ||
                    a.swatchColor != b.swatchColor ||
                    a.highlightValue != b.highlightValue
                ) {
                    changedIndices.add(i)
                }
            }
            items = next
            if (changedIndices.isNotEmpty()) {
                safeNotify {
                    for (idx in changedIndices) {
                        notifyItemChanged(idx, PAYLOAD_VALUE_UPDATE)
                    }
                }
            }
        }

        fun updateTheme(accent: Int, large: Boolean) {
            if (accentColor == accent && largeText == large) return
            accentColor = accent
            largeText = large
            safeNotify {
                if (items.isNotEmpty()) {
                    notifyItemRangeChanged(0, items.size, PAYLOAD_THEME_UPDATE)
                }
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_settings_option, parent, false)
            return ViewHolder(v)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            if (position !in items.indices) return
            holder.bind(items[position])
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
            if (position !in items.indices) return
            val hasTheme = payloads.contains(PAYLOAD_THEME_UPDATE)
            val hasValue = payloads.contains(PAYLOAD_VALUE_UPDATE)
            if (hasTheme || hasValue) {
                if (hasTheme) holder.bindThemeOnly(items[position])
                if (hasValue) holder.bindValueOnly(items[position], animate = true)
            } else {
                holder.bind(items[position])
            }
        }

        override fun onViewRecycled(holder: ViewHolder) {
            super.onViewRecycled(holder)
            holder.onRecycled()
            TvFocusAnimator.resetImmediate(holder.itemView)
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivIcon: ImageView = itemView.findViewById(R.id.ivSettingsOptIcon)
            private val tvTitle: TextView = itemView.findViewById(R.id.tvSettingsOptTitle)
            private val vSwatch: View = itemView.findViewById(R.id.vSettingsOptSwatch)
            private val tvValue: TextView = itemView.findViewById(R.id.tvSettingsOptValue)
            private val toggleSwitch: SmoothToggleSwitch = itemView.findViewById(R.id.settingsOptToggleSwitch)
            private var appliedAccent: Int = 0

            init {
                itemView.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION && pos in items.indices) {
                        TvFocusAnimator.onSelectSound?.invoke()
                        onClicked(items[pos], pos)
                    }
                }
                TvFocusAnimator.attach(itemView, scale = 1.0f) { hasFocus ->
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION || pos !in items.indices) return@attach
                    val ctx = itemView.context
                    tvTitle.setTypeface(null, if (hasFocus) Typeface.BOLD else Typeface.NORMAL)
                    val opt = items[pos]
                    tvValue.setTextColor(
                        when {
                            opt.highlightValue -> accentColor
                            hasFocus -> ContextCompat.getColor(ctx, R.color.text_primary)
                            else -> ContextCompat.getColor(ctx, R.color.text_secondary)
                        }
                    )
                    if (hasFocus) onFocused(pos)
                }
            }

            fun onRecycled() {
                tvValue.animate().cancel()
                tvValue.alpha = 1f
                tvValue.translationX = 0f
            }

            fun bind(opt: SettingsOption) {
                if (!itemView.hasFocus()) TvFocusAnimator.resetImmediate(itemView)
                tvValue.animate().cancel()
                tvValue.alpha = 1f
                tvValue.translationX = 0f
                val ctx = itemView.context
                if (appliedAccent != accentColor) {
                    appliedAccent = accentColor
                    itemView.background = AccentTheme.createFocusItemDrawable(ctx, accentColor, 14f, isChip = false)
                }

                ivIcon.setImageResource(opt.iconRes)
                tvTitle.text = opt.title
                tvTitle.textSize = if (largeText) 16.5f else 15f
                tvTitle.setTypeface(null, if (itemView.hasFocus()) Typeface.BOLD else Typeface.NORMAL)

                bindValueOnly(opt, animate = false)
            }

            fun bindThemeOnly(opt: SettingsOption) {
                val ctx = itemView.context
                if (appliedAccent != accentColor) {
                    appliedAccent = accentColor
                    itemView.background = AccentTheme.createFocusItemDrawable(ctx, accentColor, 14f, isChip = false)
                }
                tvTitle.textSize = if (largeText) 16.5f else 15f
                if (opt.isToggle) {
                    toggleSwitch.setAccentColor(accentColor)
                }
            }

            fun bindValueOnly(opt: SettingsOption, animate: Boolean) {
                val ctx = itemView.context
                if (opt.swatchColor != null) {
                    vSwatch.visibility = View.VISIBLE
                    vSwatch.background = AccentTheme.createColorDotDrawable(ctx, opt.swatchColor)
                } else {
                    vSwatch.visibility = View.GONE
                }

                when {
                    opt.isToggle -> {
                        tvValue.animate().cancel()
                        tvValue.visibility = View.GONE
                        toggleSwitch.visibility = View.VISIBLE
                        toggleSwitch.setAccentColor(accentColor)
                        toggleSwitch.setChecked(opt.isChecked, animate = animate)
                    }
                    !opt.value.isNullOrBlank() -> {
                        toggleSwitch.visibility = View.GONE
                        val changed = tvValue.visibility != View.VISIBLE || tvValue.text?.toString() != opt.value
                        tvValue.visibility = View.VISIBLE
                        tvValue.text = opt.value
                        tvValue.setTextColor(
                            when {
                                opt.highlightValue -> accentColor
                                itemView.hasFocus() -> ContextCompat.getColor(ctx, R.color.text_primary)
                                else -> ContextCompat.getColor(ctx, R.color.text_secondary)
                            }
                        )
                        tvValue.setTypeface(null, if (opt.highlightValue) Typeface.BOLD else Typeface.NORMAL)
                        if (animate && changed) {
                            val density = ctx.resources.displayMetrics.density
                            tvValue.animate().cancel()
                            tvValue.alpha = 0.35f
                            tvValue.translationX = 6f * density
                            tvValue.animate()
                                .alpha(1f)
                                .translationX(0f)
                                .setDuration(VALUE_CHANGE_ANIM_MS)
                                .setInterpolator(VALUE_EASE)
                                .setListener(null)
                                .start()
                        } else {
                            tvValue.animate().cancel()
                            tvValue.alpha = 1f
                            tvValue.translationX = 0f
                        }
                    }
                    else -> {
                        toggleSwitch.visibility = View.GONE
                        tvValue.animate().cancel()
                        tvValue.visibility = View.GONE
                    }
                }
            }
        }
    }

    companion object {
        const val PAYLOAD_VALUE_UPDATE = "value_only"
        private const val PAYLOAD_THEME_UPDATE = "theme_only"
        private const val PAYLOAD_SELECTION_ONLY = "selection_only"
        private const val VALUE_CHANGE_ANIM_MS = 140L
        private val VALUE_EASE = PathInterpolator(0.22f, 1f, 0.36f, 1f)

        const val CAT_CHANNELS_EPG = 0
        const val CAT_DISPLAY_AUDIO = 1
        const val CAT_REMOTE_UPDATE = 2
        const val CAT_ADVANCED = 3

        // Legacy aliases kept for internal compatibility
        const val CAT_DISPLAY = CAT_DISPLAY_AUDIO
        const val CAT_AUDIO = CAT_DISPLAY_AUDIO
        const val CAT_PLAYER = CAT_CHANNELS_EPG
        const val CAT_REMOTE = CAT_REMOTE_UPDATE
        const val CAT_SYSTEM = CAT_ADVANCED
    }
}
