package io.github.gmepar.curlyplay.player

import android.content.Context
import java.io.File
import java.util.Locale

/**
 * Pure-Kotlin .srt subtitle timestamp shifter (±0.5s steps, -10.0s to +10.0s).
 * Writes shifted cues strictly into cacheDir/subtitles/synced_sub.srt (ignoring any
 * untrusted client filename) so ExoPlayer reloads aligned subtitles cleanly.
 */
object SubtitleSyncHelper {

    const val STEP_MS = 500
    const val MIN_OFFSET_MS = -10_000
    const val MAX_OFFSET_MS = 10_000
    private const val MAX_SRT_BYTES = 512 * 1024

    private val TIME_LINE_REGEX = Regex(
        """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})(.*)"""
    )

    fun clampOffsetMs(offsetMs: Int): Int = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

    fun formatOffsetSeconds(offsetMs: Int): String {
        val sec = offsetMs / 1000.0
        return when {
            offsetMs > 0 -> String.format(Locale.US, "+%.1f წმ", sec)
            offsetMs < 0 -> String.format(Locale.US, "%.1f წმ", sec)
            else -> "0.0 წმ"
        }
    }

    /**
     * Produces a timestamp-shifted copy of [sourceFile] inside cacheDir/subtitles/.
     * When [offsetMs] == 0, returns [sourceFile] directly without copying.
     */
    fun buildShiftedSubtitleFile(context: Context, sourceFile: File, offsetMs: Int): File? {
        if (!sourceFile.exists() || !sourceFile.isFile) return null
        val clamped = clampOffsetMs(offsetMs)
        if (clamped == 0) return sourceFile
        if (sourceFile.length() > MAX_SRT_BYTES) return null

        return try {
            val raw = sourceFile.readText(Charsets.UTF_8)
            val shifted = shiftSrtContent(raw, clamped.toLong())
            val subDir = File(context.cacheDir, "subtitles")
            if (!subDir.exists()) subDir.mkdirs()
            val target = File(subDir, "synced_sub_${System.currentTimeMillis()}.srt")
            if (!target.canonicalPath.startsWith(subDir.canonicalPath)) return null
            // Clean up older synced temp files to keep cacheDir tidy
            subDir.listFiles()?.forEach { f ->
                if (f.name.startsWith("synced_sub_") && f.name.endsWith(".srt") && f != target) {
                    try {
                        f.delete()
                    } catch (_: Exception) {
                        // Ignore
                    }
                }
            }
            target.writeText(shifted, Charsets.UTF_8)
            target
        } catch (_: Exception) {
            null
        }
    }

    fun shiftSrtContent(raw: String, offsetMs: Long): String {
        val sb = StringBuilder(raw.length + 64)
        for (line in raw.lineSequence()) {
            val m = TIME_LINE_REGEX.matchEntire(line.trim())
            if (m != null) {
                val startMs = toMillis(
                    m.groupValues[1].toLong(),
                    m.groupValues[2].toLong(),
                    m.groupValues[3].toLong(),
                    m.groupValues[4].toLong()
                )
                val endMs = toMillis(
                    m.groupValues[5].toLong(),
                    m.groupValues[6].toLong(),
                    m.groupValues[7].toLong(),
                    m.groupValues[8].toLong()
                )
                val newStart = (startMs + offsetMs).coerceAtLeast(0L)
                val newEnd = (endMs + offsetMs).coerceAtLeast(newStart + 100L)
                val trailing = m.groupValues[9]
                sb.append(formatSrtTime(newStart))
                    .append(" --> ")
                    .append(formatSrtTime(newEnd))
                    .append(trailing)
                    .append('\n')
            } else {
                sb.append(line).append('\n')
            }
        }
        return sb.toString()
    }

    private fun toMillis(h: Long, m: Long, s: Long, ms: Long): Long {
        return (((h * 60L + m) * 60L) + s) * 1000L + ms
    }

    private fun formatSrtTime(totalMs: Long): String {
        val safe = totalMs.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val mins = (safe % 3_600_000L) / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val ms = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, ms)
    }
}
