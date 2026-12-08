package io.github.gmepar.curlyplay.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import java.util.Locale

/**
 * Zero-bitmap, low-RAM crisp rounded monogram badge (1-2 uppercase characters, supporting
 * Georgian, Latin, and Cyrillic scripts) tinted subtly with the active AccentTheme.
 * Used as a clean fallback whenever a channel logo URL is missing or fails to load.
 */
class MonogramDrawable(
    channelName: String,
    accentColor: Int,
    private val cornerRadiusPx: Float = 16f
) : Drawable() {

    private val initials: String = extractInitials(channelName)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = blendTint(BASE_DARK, accentColor, 0.24f)
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = blendTint(BASE_BORDER, accentColor, 0.55f)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return

        val inset = borderPaint.strokeWidth / 2f
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
        val radius = minOf(cornerRadiusPx, rect.height() * 0.26f)
        canvas.drawRoundRect(rect, radius, radius, bgPaint)
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        textPaint.textSize = rect.height() * (if (initials.length <= 1) 0.48f else 0.39f)
        val cx = rect.centerX()
        val cy = rect.centerY() - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(initials, cx, cy, textPaint)
    }

    override fun setAlpha(alpha: Int) {
        bgPaint.alpha = alpha
        borderPaint.alpha = alpha
        textPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bgPaint.colorFilter = colorFilter
        textPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private const val BASE_DARK = 0xFF171B26.toInt()
        private const val BASE_BORDER = 0xFF2B3242.toInt()
        private val WORD_SPLIT_REGEX = Regex("""[\s\-·/|]+""")

        fun extractInitials(name: String): String {
            val cleaned = name.trim()
            if (cleaned.isEmpty()) return "TV"
            val words = cleaned.split(WORD_SPLIT_REGEX)
                .map { w -> w.filter { it.isLetterOrDigit() } }
                .filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                val firstChar = cleaned.firstOrNull { !it.isWhitespace() } ?: 'T'
                return firstChar.toString().uppercase(Locale.ROOT)
            }
            return if (words.size >= 2) {
                (words[0].first().toString() + words[1].first().toString()).uppercase(Locale.ROOT)
            } else {
                val w = words[0]
                if (w.length >= 2) w.substring(0, 2).uppercase(Locale.ROOT)
                else w.uppercase(Locale.ROOT)
            }
        }

        private fun blendTint(base: Int, tint: Int, ratio: Float): Int {
            val r = ratio.coerceIn(0f, 1f)
            val inv = 1f - r
            val red = (Color.red(base) * inv + Color.red(tint) * r).toInt().coerceIn(0, 255)
            val green = (Color.green(base) * inv + Color.green(tint) * r).toInt().coerceIn(0, 255)
            val blue = (Color.blue(base) * inv + Color.blue(tint) * r).toInt().coerceIn(0, 255)
            return Color.argb(255, red, green, blue)
        }
    }
}
