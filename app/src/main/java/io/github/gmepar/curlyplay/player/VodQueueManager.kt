package io.github.gmepar.curlyplay.player

import android.content.Context
import io.github.gmepar.curlyplay.remote.WebRemoteServer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight session VOD Queue (up to 20 URLs + titles + optional safe local .srt files)
 * plus strict UTF-8 / 512 KB subtitle file upload & safe path resolution inside cacheDir/subtitles/.
 */
class VodQueueManager(context: Context) {

    data class QueueItem(
        val id: String,
        val url: String,
        val title: String,
        val subtitleFileName: String? = null,
        val subtitleDisplayName: String? = null
    )

    private val subtitlesDir: File = File(context.applicationContext.cacheDir, SUBTITLES_DIR_NAME)
    private val queue = ArrayList<QueueItem>()
    private val idCounter = AtomicInteger(1)

    @Synchronized
    fun addItem(
        url: String,
        title: String?,
        subtitleFileName: String? = null,
        subtitleDisplayName: String? = null
    ): QueueItem? {
        val cleanUrl = url.trim()
        if (!WebRemoteServer.isSafeExternalStreamUrl(cleanUrl)) return null
        if (queue.size >= MAX_QUEUE_ITEMS) return null

        val safeTitle = WebRemoteServer.sanitizeText(title.orEmpty(), 80).ifEmpty {
            cleanUrl.substringAfterLast('/').substringBefore('?').take(48).ifEmpty { "VOD სტრიმი" }
        }
        val safeSubFile = subtitleFileName?.trim()?.takeIf { isValidSubtitleFileName(it) && resolveSubtitleFile(it) != null }
        val safeSubLabel = if (safeSubFile != null) {
            WebRemoteServer.sanitizeText(subtitleDisplayName.orEmpty(), 60).ifEmpty { safeSubFile }
        } else {
            null
        }

        val item = QueueItem(
            id = "vq_${System.currentTimeMillis()}_${idCounter.getAndIncrement()}",
            url = cleanUrl,
            title = safeTitle,
            subtitleFileName = safeSubFile,
            subtitleDisplayName = safeSubLabel
        )
        queue.add(item)
        return item
    }

    @Synchronized
    fun removeItem(id: String): Boolean {
        return queue.removeAll { it.id == id }
    }

    @Synchronized
    fun clear() {
        queue.clear()
    }

    @Synchronized
    fun popNext(): QueueItem? {
        if (queue.isEmpty()) return null
        return queue.removeAt(0)
    }

    @Synchronized
    fun size(): Int = queue.size

    @Synchronized
    fun snapshot(): List<QueueItem> = queue.toList()

    @Synchronized
    fun toJsonObject(): JSONObject {
        val arr = JSONArray()
        for (item in queue) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("url", item.url)
                    .put("title", item.title)
                    .put("subtitleFileName", item.subtitleFileName ?: "")
                    .put("subtitleName", item.subtitleDisplayName ?: "")
                    .put("subtitleDisplayName", item.subtitleDisplayName ?: "")
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("count", queue.size)
            .put("max", MAX_QUEUE_ITEMS)
            .put("items", arr)
    }

    /**
     * Validates and writes an uploaded .srt subtitle file (<= 512 KB, UTF-8 text without NUL bytes)
     * strictly inside cacheDir/subtitles/custom_sub_<ts>.srt.
     * Returns (safeFileName, displayName) or null if rejected.
     */
    fun saveUploadedSubtitleSrt(originalName: String?, rawBytes: ByteArray): Pair<String, String>? {
        if (rawBytes.isEmpty() || rawBytes.size > MAX_SRT_BYTES) return null
        for (b in rawBytes) {
            if (b.toInt() == 0) return null
        }

        val text = try {
            String(rawBytes, Charsets.UTF_8)
        } catch (_: Exception) {
            return null
        }
        val cleanText = text.removePrefix("\uFEFF").trim()
        if (cleanText.isEmpty() || !cleanText.contains("-->")) {
            return null
        }

        return try {
            if (!subtitlesDir.exists()) subtitlesDir.mkdirs()
            pruneOldSubtitlesIfNeeded()
            val fileName = "custom_sub_${System.currentTimeMillis()}.srt"
            val target = File(subtitlesDir, fileName)
            target.writeBytes(cleanText.toByteArray(Charsets.UTF_8))
            val display = WebRemoteServer.sanitizeText(originalName.orEmpty(), 60)
                .ifEmpty { fileName }
            fileName to display
        } catch (_: Exception) {
            null
        }
    }

    fun resolveSubtitleFile(safeFileName: String?): File? {
        val clean = safeFileName?.trim() ?: return null
        if (!isValidSubtitleFileName(clean)) return null
        val candidate = File(subtitlesDir, clean)
        return try {
            val canonicalDir = subtitlesDir.canonicalPath
            val canonicalFile = candidate.canonicalPath
            if (canonicalFile.startsWith(canonicalDir + File.separator) && candidate.exists() && candidate.isFile) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isValidSubtitleFileName(name: String): Boolean {
        return name.length in 5..80 && SAFE_SRT_NAME_REGEX.matches(name)
    }

    private fun pruneOldSubtitlesIfNeeded() {
        try {
            val files = subtitlesDir.listFiles()?.filter { it.isFile } ?: return
            if (files.size <= MAX_CACHED_SUBTITLE_FILES) return
            val sorted = files.sortedBy { it.lastModified() }
            val toDelete = sorted.size - MAX_CACHED_SUBTITLE_FILES
            for (i in 0 until toDelete) {
                sorted[i].delete()
            }
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
    }

    companion object {
        const val SUBTITLES_DIR_NAME = "subtitles"
        const val MAX_QUEUE_ITEMS = 20
        const val MAX_SRT_BYTES = 512 * 1024
        private const val MAX_CACHED_SUBTITLE_FILES = 24
        private val SAFE_SRT_NAME_REGEX = Regex("^[A-Za-z0-9_.-]+\\.srt$")
    }
}
