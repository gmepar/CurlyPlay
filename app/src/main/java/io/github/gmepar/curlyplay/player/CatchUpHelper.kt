package io.github.gmepar.curlyplay.player

import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.EpgProgram
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Strict Catch-Up / Archive helper supporting Flussonic, Shift, Append, and
 * Xtream archive templates. Strictly gates archive UI to channels that declare
 * catch-up metadata so plain live-only channels never display dead archive actions.
 */
object CatchUpHelper {

    private const val DEFAULT_RETENTION_DAYS = 7L
    private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L

    fun supportsCatchUp(channel: Channel?): Boolean {
        return channel != null && channel.hasCatchup()
    }

    fun canPlayProgramCatchUp(
        channel: Channel?,
        program: EpgProgram?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (channel == null || program == null || !supportsCatchUp(channel)) return false
        if (program.endMs > nowMs) return false
        val maxDays = if (channel.catchupDays > 0) channel.catchupDays.toLong() else DEFAULT_RETENTION_DAYS
        val oldestAllowedMs = nowMs - maxDays * ONE_DAY_MS
        return program.startMs >= oldestAllowedMs
    }

    fun buildProgramCatchUpUrl(
        channel: Channel,
        program: EpgProgram,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        if (!canPlayProgramCatchUp(channel, program, nowMs)) return null

        val type = channel.catchupType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val rawUrl = if (type == "xc" || type == "xtream") {
            buildXtreamCatchupUrl(channel, program)
        } else {
            channel.buildCatchupUrl(program.startMs, program.endMs)
        } ?: return null

        val expanded = expandDateTokens(rawUrl, program.startMs, program.endMs, nowMs)
        val trimmed = expanded.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            null
        }
    }

    private fun buildXtreamCatchupUrl(channel: Channel, program: EpgProgram): String? {
        val src = channel.catchupSource?.trim().orEmpty()
        if (src.isNotEmpty()) {
            return channel.buildCatchupUrl(program.startMs, program.endMs)
        }
        val durationMin = (((program.endMs - program.startMs).coerceAtLeast(60_000L) + 30_000L) / 60_000L).coerceAtLeast(1L)
        val fmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startStr = fmt.format(Date(program.startMs))
        val sep = if (channel.url.contains("?")) "&" else "?"
        return "${channel.url}${sep}start=$startStr&duration=$durationMin"
    }

    private fun expandDateTokens(template: String, startMs: Long, endMs: Long, nowMs: Long): String {
        if (!template.contains("{") && !template.contains("\${")) return template
        val offsetSec = ((nowMs - startMs) / 1000L).coerceAtLeast(0L)
        val startDate = Date(startMs)
        fun utc(pattern: String): String = SimpleDateFormat(pattern, Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(startDate)

        var out = template
            .replace("\${offset}", offsetSec.toString())
            .replace("{offset}", offsetSec.toString())
        if (out.contains("{Y}") || out.contains("\${Y}")) {
            val y = utc("yyyy")
            out = out.replace("\${Y}", y).replace("{Y}", y)
        }
        if (out.contains("{m}") || out.contains("\${m}")) {
            val m = utc("MM")
            out = out.replace("\${m}", m).replace("{m}", m)
        }
        if (out.contains("{d}") || out.contains("\${d}")) {
            val d = utc("dd")
            out = out.replace("\${d}", d).replace("{d}", d)
        }
        if (out.contains("{H}") || out.contains("\${H}")) {
            val h = utc("HH")
            out = out.replace("\${H}", h).replace("{H}", h)
        }
        if (out.contains("{M}") || out.contains("\${M}")) {
            val mi = utc("mm")
            out = out.replace("\${M}", mi).replace("{M}", mi)
        }
        if (out.contains("{S}") || out.contains("\${S}")) {
            val s = utc("ss")
            out = out.replace("\${S}", s).replace("{S}", s)
        }
        val durationMin = (((endMs - startMs).coerceAtLeast(60_000L) + 30_000L) / 60_000L).coerceAtLeast(1L)
        return out
            .replace("\${duration_min}", durationMin.toString())
            .replace("{duration_min}", durationMin.toString())
    }
}
