package io.github.gmepar.curlyplay.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity

object AccentTheme {

    const val ACCENT_WHITE = 0
    const val ACCENT_BLUE = 1
    const val ACCENT_EMERALD = 2
    const val ACCENT_AMBER = 3
    const val ACCENT_VIOLET = 4

    data class AccentSpec(
        val id: Int,
        val color: Int
    )

    val ALL = listOf(
        AccentSpec(ACCENT_WHITE, 0xFFFFFFFF.toInt()),
        AccentSpec(ACCENT_BLUE, 0xFF4DA3FF.toInt()),
        AccentSpec(ACCENT_EMERALD, 0xFF34D399.toInt()),
        AccentSpec(ACCENT_AMBER, 0xFFF59E0B.toInt()),
        AccentSpec(ACCENT_VIOLET, 0xFFA78BFA.toInt())
    )

    fun colorFor(accentId: Int): Int {
        return ALL.firstOrNull { it.id == accentId }?.color ?: 0xFFFFFFFF.toInt()
    }

    fun withAlpha(color: Int, fraction: Float): Int {
        val alpha = (fraction.coerceIn(0f, 1f) * 255f).toInt()
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    fun createFocusItemDrawable(
        context: Context,
        accentColor: Int,
        cornerRadiusDp: Float = 14f,
        isChip: Boolean = false
    ): StateListDrawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val strokeFocused = (2f * density).toInt().coerceAtLeast(2)
        val strokeThin = (1f * density).toInt().coerceAtLeast(1)

        val focused = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(withAlpha(accentColor, if (isChip) 0.24f else 0.20f))
            setStroke(strokeFocused, accentColor)
        }

        val selected = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(withAlpha(accentColor, if (isChip) 0.16f else 0.12f))
            setStroke(strokeThin, withAlpha(accentColor, 0.45f))
        }

        val idle = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            if (isChip) {
                setColor(0x16FFFFFF)
                setStroke(strokeThin, 0x22FFFFFF)
            } else {
                setColor(Color.TRANSPARENT)
            }
        }

        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_selected), selected)
            addState(IntArray(0), idle)
        }
    }

    fun createTabPillDrawable(context: Context, accentColor: Int): StateListDrawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = 999f * density
        val strokeFocused = (2f * density).toInt().coerceAtLeast(2)
        val strokeThin = (1f * density).toInt().coerceAtLeast(1)

        val focused = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(withAlpha(accentColor, 0.26f))
            setStroke(strokeFocused, accentColor)
        }

        val selected = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(withAlpha(accentColor, 0.20f))
            setStroke(strokeThin, withAlpha(accentColor, 0.65f))
        }

        val idle = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(0x14FFFFFF)
            setStroke(strokeThin, 0x22FFFFFF)
        }

        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_selected), selected)
            addState(IntArray(0), idle)
        }
    }

    fun createProgressDrawable(context: Context, accentColor: Int): Drawable {
        val radiusPx = 999f * context.resources.displayMetrics.density
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(0x26FFFFFF)
        }
        val fg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(accentColor)
        }
        val clip = ClipDrawable(fg, Gravity.START, ClipDrawable.HORIZONTAL)
        return LayerDrawable(arrayOf(bg, clip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    fun createToggleTrackDrawable(context: Context, accentColor: Int, isOn: Boolean): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * density
            if (isOn) {
                setColor(accentColor)
            } else {
                setColor(0x26FFFFFF)
                setStroke((1f * density).toInt().coerceAtLeast(1), 0x22FFFFFF)
            }
        }
    }

    fun createColorDotDrawable(context: Context, swatchColor: Int): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(swatchColor)
            setStroke((1f * density).toInt().coerceAtLeast(1), 0x55FFFFFF)
            val sizePx = (16f * density).toInt()
            setSize(sizePx, sizePx)
        }
    }

    fun createReorderBannerDrawable(context: Context, accentColor: Int): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * density
            setColor(withAlpha(accentColor, 0.16f))
            setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(accentColor, 0.60f))
        }
    }
}
