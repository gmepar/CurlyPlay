package io.github.gmepar.curlyplay.data

import android.content.ComponentCallbacks2
import android.content.Context
import java.io.File
import java.util.Locale

class MemoryHygieneManager(
    context: Context,
    private val logoLoader: LogoLoader,
    private val epgManager: EpgManager? = null
) {
    private val appContext: Context = context.applicationContext

    data class ClearCacheResult(
        val freedBytes: Long,
        val formattedSize: String
    )

    fun handleTrimMemory(level: Int) {
        val shouldEvictLogos = when (level) {
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> true
            else -> level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        }
        if (shouldEvictLogos) {
            logoLoader.evictMemoryCache()
            epgManager?.pruneExpiredPrograms()
        }
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        ) {
            trimStaleDirectoryFiles("updates", minAgeMs = STALE_UPDATE_AGE_MS)
            trimStaleDirectoryFiles("subtitles", minAgeMs = STALE_SUBTITLE_AGE_MS)
        }
    }

    fun handleLowMemory() {
        handleTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    /**
     * Safely clears in-memory logo LruCache, disk logo cache, and stale temporary files
     * inside cacheDir. Never touches SharedPreferences, favorites, backups, filesDir,
     * active playback, or any playlist/EPG fallback files.
     */
    fun clearAllCaches(): ClearCacheResult {
        val memFreed = logoLoader.evictMemoryCache()
        val cacheRoot = appContext.cacheDir
        val diskBefore = computeCleanableBytes(cacheRoot)

        logoLoader.clearDiskCache()
        cleanCacheDirectory(cacheRoot)

        val diskAfter = computeCleanableBytes(cacheRoot)
        val diskFreed = (diskBefore - diskAfter).coerceAtLeast(0L)
        val totalFreed = (diskFreed + memFreed).coerceAtLeast(0L)
        return ClearCacheResult(
            freedBytes = totalFreed,
            formattedSize = formatByteSize(totalFreed)
        )
    }

    private fun trimStaleDirectoryFiles(dirName: String, minAgeMs: Long) {
        try {
            val targetDir = File(appContext.cacheDir, dirName)
            if (!targetDir.exists() || !targetDir.isDirectory) return
            val cutoff = System.currentTimeMillis() - minAgeMs
            val files = targetDir.listFiles() ?: return
            for (f in files) {
                if (f.isFile && f.lastModified() < cutoff) {
                    f.delete()
                }
            }
        } catch (_: Throwable) {
            // Best-effort trim
        }
    }

    private fun isProtectedEntry(file: File): Boolean {
        val nameLower = file.name.lowercase(Locale.ROOT)
        return nameLower.contains("playlist") ||
            nameLower.contains("channels") ||
            nameLower.contains("epg") ||
            nameLower.contains("shared_prefs") ||
            nameLower.contains("backup") ||
            nameLower.contains("ui_sounds")
    }

    private fun computeCleanableBytes(dir: File?): Long {
        if (dir == null || !dir.exists() || !dir.isDirectory) return 0L
        var total = 0L
        try {
            val children = dir.listFiles() ?: return 0L
            for (child in children) {
                if (isProtectedEntry(child)) continue
                total += if (child.isDirectory) {
                    computeCleanableBytes(child)
                } else {
                    child.length().coerceAtLeast(0L)
                }
            }
        } catch (_: Throwable) {
            // Ignore unreadable cache entries
        }
        return total
    }

    private fun cleanCacheDirectory(dir: File?) {
        if (dir == null || !dir.exists() || !dir.isDirectory) return
        try {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (isProtectedEntry(child)) continue
                if (child.isDirectory) {
                    cleanCacheDirectory(child)
                    // Keep top-level logos directory ready for future writes
                    if (child.name != "logos" && child.listFiles().isNullOrEmpty()) {
                        child.delete()
                    }
                } else {
                    child.delete()
                }
            }
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
    }

    companion object {
        private const val STALE_UPDATE_AGE_MS = 5 * 60 * 1000L
        private const val STALE_SUBTITLE_AGE_MS = 30 * 60 * 1000L

        fun formatByteSize(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe >= 1024L * 1024L -> {
                    val mb = safe / (1024.0 * 1024.0)
                    String.format(Locale.US, "%.1f MB", mb)
                }
                safe >= 1024L -> {
                    val kb = (safe + 512L) / 1024L
                    "$kb KB"
                }
                else -> "0 KB"
            }
        }
    }
}
