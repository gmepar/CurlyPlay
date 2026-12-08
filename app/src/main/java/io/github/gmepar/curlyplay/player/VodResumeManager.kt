package io.github.gmepar.curlyplay.player

import androidx.media3.common.C
import io.github.gmepar.curlyplay.data.PreferencesManager
import io.github.gmepar.curlyplay.model.VodProgressItem
import java.util.Locale

/**
 * Lightweight VOD / Continue Watching detector and progress manager.
 * Persists up to 30 partially watched non-live VOD streams (between 15s and 92% completion)
 * and automatically clears items once watched past 92%.
 */
class VodResumeManager(
    private val preferencesManager: PreferencesManager
) {

    fun isLikelyVodUrl(url: String?): Boolean {
        val raw = url?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (raw.isEmpty()) return false
        val path = raw.substringBefore('?').substringBefore('#')
        if (VOD_EXTENSIONS.any { path.endsWith(it) }) return true
        return path.contains("/movie/") || path.contains("/series/") || path.contains("/vod/")
    }

    fun isVodPlayback(
        url: String?,
        isCurrentMediaItemLive: Boolean,
        durationMs: Long,
        isArchiveMode: Boolean
    ): Boolean {
        if (isArchiveMode || url.isNullOrBlank()) return false
        if (isLikelyVodUrl(url)) return true
        return !isCurrentMediaItemLive && durationMs != C.TIME_UNSET && durationMs > MIN_VOD_DURATION_MS
    }

    fun getResumePositionMs(url: String?): Long? {
        val trimmed = url?.trim()
        if (trimmed.isNullOrEmpty()) return null
        val item = preferencesManager.getVodProgressList().firstOrNull { it.url == trimmed } ?: return null
        if (item.positionMs < MIN_SAVE_POSITION_MS || item.durationMs <= 0L) return null
        val ratio = item.positionMs.toDouble() / item.durationMs.toDouble()
        if (ratio >= COMPLETION_THRESHOLD) return null
        return item.positionMs
    }

    fun saveProgress(url: String?, title: String?, positionMs: Long, durationMs: Long): Boolean {
        val cleanUrl = url?.trim() ?: return false
        if (cleanUrl.isEmpty() || durationMs == C.TIME_UNSET || durationMs < MIN_VOD_DURATION_MS) {
            return false
        }
        val clampedPos = positionMs.coerceIn(0L, durationMs)
        val ratio = clampedPos.toDouble() / durationMs.toDouble()
        if (ratio >= COMPLETION_THRESHOLD) {
            preferencesManager.removeVodProgress(cleanUrl)
            return true
        }
        if (clampedPos < MIN_SAVE_POSITION_MS) {
            return false
        }
        val safeTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: "VOD"
        preferencesManager.upsertVodProgress(
            VodProgressItem(
                url = cleanUrl,
                title = safeTitle,
                positionMs = clampedPos,
                durationMs = durationMs,
                lastWatchedEpochMs = System.currentTimeMillis()
            )
        )
        return true
    }

    fun getAllItems(): List<VodProgressItem> = preferencesManager.getVodProgressList()

    fun hasItems(): Boolean = preferencesManager.getVodProgressList().isNotEmpty()

    fun removeItem(url: String) {
        preferencesManager.removeVodProgress(url)
    }

    fun formatTimestamp(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    companion object {
        private const val MIN_VOD_DURATION_MS = 120_000L
        private const val MIN_SAVE_POSITION_MS = 15_000L
        private const val COMPLETION_THRESHOLD = 0.92
        private val VOD_EXTENSIONS = listOf(".mp4", ".mkv", ".avi", ".mov", ".webm")
    }
}
