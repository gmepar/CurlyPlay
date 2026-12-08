package io.github.gmepar.curlyplay.model

import java.util.Locale

data class Channel(
    val name: String,
    val category: String,
    val url: String,
    val userAgent: String? = null,
    val referer: String? = null,
    val logo: String? = null,
    val epgId: String? = null,
    val backupUrls: List<String> = emptyList(),
    val catchupType: String? = null,
    val catchupSource: String? = null,
    val catchupDays: Int = 0,
    val number: Int = 0
) {
    fun allStreamUrls(): List<String> {
        if (backupUrls.isEmpty()) return listOf(url)
        val result = ArrayList<String>(1 + backupUrls.size)
        result.add(url)
        for (backup in backupUrls) {
            val trimmed = backup.trim()
            if (trimmed.isNotEmpty() && !result.contains(trimmed)) {
                result.add(trimmed)
            }
        }
        return result
    }

    fun hasCatchup(): Boolean =
        !catchupSource.isNullOrBlank() ||
            !catchupType.isNullOrBlank() ||
            catchupDays > 0

    fun buildCatchupUrl(startMs: Long, endMs: Long): String? {
        if (!hasCatchup()) return null
        val startSec = (startMs / 1000L).coerceAtLeast(0L)
        val endSec = (endMs / 1000L).coerceAtLeast(startSec + 60L)
        val durationSec = (endSec - startSec).coerceAtLeast(60L)
        val nowSec = System.currentTimeMillis() / 1000L

        val type = catchupType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val src = catchupSource?.trim().orEmpty()

        val template = when {
            type == "append" && src.isNotEmpty() -> {
                if (src.startsWith("?") || src.startsWith("&")) {
                    val sep = if (url.contains("?")) "&" else "?"
                    "$url$sep${src.removePrefix("?").removePrefix("&")}"
                } else {
                    "$url$src"
                }
            }
            type == "flussonic" && src.isEmpty() -> {
                val base = url.substringBeforeLast("/")
                "$base/archive-\${start}-\${duration}.m3u8"
            }
            type == "shift" && src.isEmpty() -> {
                val sep = if (url.contains("?")) "&" else "?"
                "$url${sep}utc=\${start}&lutc=\${timestamp}"
            }
            src.isNotEmpty() -> src
            else -> {
                val sep = if (url.contains("?")) "&" else "?"
                "$url${sep}utc=\${start}&lutc=\${timestamp}"
            }
        }

        return template
            .replace("\${start}", startSec.toString())
            .replace("\${end}", endSec.toString())
            .replace("\${duration}", durationSec.toString())
            .replace("\${timestamp}", nowSec.toString())
            .replace("{start}", startSec.toString())
            .replace("{utc}", startSec.toString())
            .replace("{end}", endSec.toString())
            .replace("{duration}", durationSec.toString())
            .replace("{lutc}", nowSec.toString())
            .replace("{timestamp}", nowSec.toString())
    }
}
