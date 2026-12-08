package io.github.gmepar.curlyplay.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable

/**
 * Curated dark TV surface palettes designed to harmonize with all AccentTheme
 * colors and render at 60fps via lightweight vector GradientDrawables (0 bitmaps).
 */
object SurfaceTheme {

    const val THEME_SLATE = 0
    const val THEME_OLED = 1
    const val THEME_GRAPHITE = 2

    data class SurfaceSpec(
        val id: Int,
        val panelPrimary: Int,
        val panelElevated: Int,
        val sidebar: Int,
        val headerOpaque: Int,
        val headerElevatedOpaque: Int,
        val borderColor: Int,
        val previewSwatchColor: Int
    )

    val ALL = listOf(
        SurfaceSpec(
            id = THEME_SLATE,
            panelPrimary = 0xE614161D.toInt(),
            panelElevated = 0xF01B1E28.toInt(),
            sidebar = 0xEC101218.toInt(),
            headerOpaque = 0xF614161D.toInt(),
            headerElevatedOpaque = 0xF61B1E28.toInt(),
            borderColor = 0x20FFFFFF.toInt(),
            previewSwatchColor = 0xFF1B1E28.toInt()
        ),
        SurfaceSpec(
            id = THEME_OLED,
            panelPrimary = 0xEB000000.toInt(),
            panelElevated = 0xF50A0A0D.toInt(),
            sidebar = 0xF2000000.toInt(),
            headerOpaque = 0xFA030305.toInt(),
            headerElevatedOpaque = 0xFA0A0A0D.toInt(),
            borderColor = 0x26FFFFFF.toInt(),
            previewSwatchColor = 0xFF000000.toInt()
        ),
        SurfaceSpec(
            id = THEME_GRAPHITE,
            panelPrimary = 0xE8191614.toInt(),
            panelElevated = 0xF2221E1B.toInt(),
            sidebar = 0xEE14110F.toInt(),
            headerOpaque = 0xF6191614.toInt(),
            headerElevatedOpaque = 0xF6221E1B.toInt(),
            borderColor = 0x22F5EDE6.toInt(),
            previewSwatchColor = 0xFF221E1B.toInt()
        )
    )

    fun specFor(themeId: Int): SurfaceSpec {
        return ALL.firstOrNull { it.id == themeId } ?: ALL[0]
    }

    fun createPanelDrawable(
        context: Context,
        themeId: Int,
        cornerRadiusDp: Float = 20f,
        elevated: Boolean = false
    ): GradientDrawable {
        val spec = specFor(themeId)
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusDp * density
            setColor(if (elevated) spec.panelElevated else spec.panelPrimary)
            setStroke((1f * density).toInt().coerceAtLeast(1), spec.borderColor)
        }
    }

    fun createSidebarDrawable(
        context: Context,
        themeId: Int,
        cornerRadiusDp: Float = 20f
    ): GradientDrawable {
        val spec = specFor(themeId)
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusDp * density
            setColor(spec.sidebar)
            setStroke((1f * density).toInt().coerceAtLeast(1), spec.borderColor)
        }
    }

    fun createTopRoundedHeaderDrawable(
        context: Context,
        themeId: Int,
        elevated: Boolean = false,
        cornerRadiusDp: Float = 20f
    ): GradientDrawable {
        val spec = specFor(themeId)
        val r = cornerRadiusDp * context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(if (elevated) spec.headerElevatedOpaque else spec.headerOpaque)
        }
    }

    fun createDialogDrawable(
        context: Context,
        themeId: Int,
        cornerRadiusDp: Float = 22f
    ): GradientDrawable {
        val spec = specFor(themeId)
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusDp * density
            setColor(spec.panelElevated)
            setStroke((1f * density).toInt().coerceAtLeast(1), spec.borderColor)
        }
    }
}
