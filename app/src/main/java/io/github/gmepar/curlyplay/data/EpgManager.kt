package io.github.gmepar.curlyplay.data

import android.util.Xml
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.EpgProgram
import io.github.gmepar.curlyplay.remote.WebRemoteServer
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

class EpgManager {

    @Volatile
    private var programsByChannelLower: Map<String, List<EpgProgram>> = emptyMap()

    fun getLoadedChannelCount(): Int = programsByChannelLower.size

    fun loadEpg(epgUrls: List<String>, allowedEpgIds: Set<String>, maxPastHours: Int = 2) {
        if (epgUrls.isEmpty() || allowedEpgIds.isEmpty()) {
            programsByChannelLower = emptyMap()
            return
        }

        val allowedLower = HashSet<String>(allowedEpgIds.size * 2)
        for (id in allowedEpgIds) {
            val trimmed = id.trim().lowercase(Locale.ROOT)
            if (trimmed.isNotEmpty()) {
                allowedLower.add(trimmed)
                val base = trimmed.substringBefore('@')
                if (base.isNotEmpty()) allowedLower.add(base)
            }
        }
        if (allowedLower.isEmpty()) return

        val nowMs = System.currentTimeMillis()
        val pastHours = maxPastHours.coerceIn(2, 72)
        val windowStartMs = nowMs - pastHours * ONE_HOUR_MS
        val windowEndMs = nowMs + FIFTY_HOURS_MS

        val collected = HashMap<String, MutableList<EpgProgram>>()

        for (epgUrl in epgUrls) {
            if (epgUrl.isBlank() || !WebRemoteServer.isSafeExternalStreamUrl(epgUrl)) continue
            try {
                fetchAndStreamXmltv(
                    epgUrl = epgUrl,
                    allowedLower = allowedLower,
                    windowStartMs = windowStartMs,
                    windowEndMs = windowEndMs,
                    sink = collected
                )
            } catch (_: Exception) {
                // Fail silently on unreachable/malformed EPG source
            }
        }

        if (collected.isNotEmpty()) {
            val sorted = HashMap<String, List<EpgProgram>>(collected.size)
            for ((k, list) in collected) {
                list.sortBy { it.startMs }
                sorted[k] = list
            }
            programsByChannelLower = sorted
        }
    }

    fun getProgramsForChannel(epgId: String?): List<EpgProgram> {
        val key = epgId?.trim()?.lowercase(Locale.ROOT) ?: return emptyList()
        return programsByChannelLower[key]
            ?: programsByChannelLower[key.substringBefore('@')]
            ?: emptyList()
    }

    fun getCurrentAndNext(epgId: String?, nowMs: Long = System.currentTimeMillis()): Pair<EpgProgram?, EpgProgram?> {
        val programs = getProgramsForChannel(epgId)
        if (programs.isEmpty()) return Pair(null, null)

        var current: EpgProgram? = null
        var next: EpgProgram? = null

        for (p in programs) {
            if (p.startMs <= nowMs && p.endMs > nowMs) {
                current = p
            } else if (p.startMs > nowMs) {
                if (next == null || p.startMs < next.startMs) {
                    next = p
                }
            }
        }
        return Pair(current, next)
    }

    data class ProgramMatch(
        val channel: Channel,
        val program: EpgProgram,
        val isLive: Boolean
    )

    data class ScheduleEntry(
        val isHeader: Boolean,
        val headerTitle: String = "",
        val program: EpgProgram? = null,
        val isLive: Boolean = false
    )

    fun getChannelSchedule48h(
        epgId: String?,
        todayLabel: String = "დღეს",
        tomorrowLabel: String = "ხვალ",
        nowMs: Long = System.currentTimeMillis()
    ): List<ScheduleEntry> {
        val programs = getProgramsForChannel(epgId)
        if (programs.isEmpty()) return emptyList()

        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startOfToday = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val startOfTomorrow = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val endOfTomorrow = cal.timeInMillis

        val todayList = ArrayList<EpgProgram>()
        val tomorrowList = ArrayList<EpgProgram>()
        for (p in programs) {
            if (p.endMs <= startOfToday || p.startMs >= endOfTomorrow) continue
            if (p.startMs < startOfTomorrow) {
                todayList.add(p)
            } else {
                tomorrowList.add(p)
            }
        }

        val entries = ArrayList<ScheduleEntry>(todayList.size + tomorrowList.size + 2)
        if (todayList.isNotEmpty()) {
            entries.add(ScheduleEntry(isHeader = true, headerTitle = todayLabel))
            for (p in todayList) {
                entries.add(
                    ScheduleEntry(
                        isHeader = false,
                        program = p,
                        isLive = p.startMs <= nowMs && p.endMs > nowMs
                    )
                )
            }
        }
        if (tomorrowList.isNotEmpty()) {
            entries.add(ScheduleEntry(isHeader = true, headerTitle = tomorrowLabel))
            for (p in tomorrowList) {
                entries.add(
                    ScheduleEntry(
                        isHeader = false,
                        program = p,
                        isLive = p.startMs <= nowMs && p.endMs > nowMs
                    )
                )
            }
        }
        return entries
    }

    fun getLivePrograms(
        channels: List<Channel>,
        nowMs: Long = System.currentTimeMillis()
    ): List<Pair<Channel, EpgProgram>> {
        if (channels.isEmpty() || programsByChannelLower.isEmpty()) return emptyList()
        val result = ArrayList<Pair<Channel, EpgProgram>>()
        for (ch in channels) {
            val current = getCurrentAndNext(ch.epgId, nowMs).first
            if (current != null) {
                result.add(ch to current)
            }
        }
        return result
    }

    fun searchPrograms(
        channels: List<Channel>,
        query: String,
        nowMs: Long = System.currentTimeMillis(),
        maxResults: Int = 60
    ): List<ProgramMatch> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.length < 2 || channels.isEmpty() || programsByChannelLower.isEmpty()) {
            return emptyList()
        }
        val matches = ArrayList<ProgramMatch>()
        for (ch in channels) {
            val programs = getProgramsForChannel(ch.epgId)
            if (programs.isEmpty()) continue
            for (p in programs) {
                if (p.endMs <= nowMs) continue
                val titleMatch = p.title.lowercase(Locale.ROOT).contains(q)
                val descMatch = !titleMatch && p.description.isNotEmpty() &&
                    p.description.lowercase(Locale.ROOT).contains(q)
                val catMatch = !titleMatch && !descMatch && p.category.isNotEmpty() &&
                    p.category.lowercase(Locale.ROOT).contains(q)
                if (titleMatch || descMatch || catMatch) {
                    val isLive = p.startMs <= nowMs && p.endMs > nowMs
                    matches.add(ProgramMatch(ch, p, isLive))
                }
            }
        }
        matches.sortWith(
            compareByDescending<ProgramMatch> { it.isLive }
                .thenBy { it.program.startMs }
        )
        return if (matches.size > maxResults) matches.subList(0, maxResults) else matches
    }

    private fun fetchAndStreamXmltv(
        epgUrl: String,
        allowedLower: Set<String>,
        windowStartMs: Long,
        windowEndMs: Long,
        sink: MutableMap<String, MutableList<EpgProgram>>
    ) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(epgUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CurlyPlay/3.2 (Android TV)")
            }

            if (connection.responseCode !in 200..299) return

            val boundedRaw = LimitedInputStream(connection.inputStream, MAX_EPG_COMPRESSED_BYTES)
            val buffered = BufferedInputStream(boundedRaw, STREAM_BUFFER_BYTES)
            buffered.mark(2)
            val b1 = buffered.read()
            val b2 = buffered.read()
            buffered.reset()

            val isGzipMagic = (b1 == 0x1F && b2 == 0x8B)
            val inputStream: InputStream = if (isGzipMagic) {
                GZIPInputStream(buffered, STREAM_BUFFER_BYTES)
            } else {
                buffered
            }

            val boundedStream = LimitedInputStream(inputStream, MAX_EPG_STREAM_BYTES)
            boundedStream.use { stream ->
                parseXmltvStream(stream, allowedLower, windowStartMs, windowEndMs, sink)
            }
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseXmltvStream(
        inputStream: InputStream,
        allowedLower: Set<String>,
        windowStartMs: Long,
        windowEndMs: Long,
        sink: MutableMap<String, MutableList<EpgProgram>>
    ) {
        val parser = Xml.newPullParser()
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        } catch (_: Exception) { }
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        } catch (_: Exception) { }
        try {
            parser.setFeature("http://xml.org/sax/features/external-general-entities", false)
        } catch (_: Exception) { }
        try {
            parser.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (_: Exception) { }
        try {
            parser.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Exception) { }
        parser.setInput(inputStream, "UTF-8")

        var inRelevantProgramme = false
        var progChannelLower: String? = null
        var progStartMs = 0L
        var progEndMs = 0L
        var progTitle: String? = null
        var progDesc: String? = null
        var progCategory: String? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.DOCDECL) {
                throw IOException("DOCTYPE declarations are forbidden in XMLTV")
            }
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name
                    if (tag == "programme") {
                        val channelAttr = parser.getAttributeValue(null, "channel")?.trim()
                        val chLower = channelAttr?.lowercase(Locale.ROOT)
                        if (chLower != null && allowedLower.contains(chLower)) {
                            val start = parseXmltvTime(parser.getAttributeValue(null, "start"))
                            val stop = parseXmltvTime(parser.getAttributeValue(null, "stop"))
                            if (start > 0L && stop > start &&
                                stop > windowStartMs && start < windowEndMs
                            ) {
                                inRelevantProgramme = true
                                progChannelLower = chLower
                                progStartMs = start
                                progEndMs = stop
                                progTitle = null
                                progDesc = null
                                progCategory = null
                            } else {
                                inRelevantProgramme = false
                            }
                        } else {
                            inRelevantProgramme = false
                        }
                    } else if (inRelevantProgramme && tag == "title" && progTitle == null) {
                        val text = normalizeSpaces(parser.nextText())
                        if (text.isNotEmpty()) {
                            progTitle = text
                        }
                    } else if (inRelevantProgramme && tag == "desc" && progDesc == null) {
                        val text = normalizeSpaces(parser.nextText())
                        if (text.isNotEmpty()) {
                            progDesc = trimToMaxChars(text, MAX_DESC_CHARS)
                        }
                    } else if (inRelevantProgramme && tag == "category" && progCategory == null) {
                        val text = normalizeSpaces(parser.nextText())
                        if (text.isNotEmpty()) {
                            progCategory = trimToMaxChars(text, MAX_CATEGORY_CHARS)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "programme" && inRelevantProgramme) {
                        val chKey = progChannelLower
                        val title = progTitle
                        if (chKey != null && title != null) {
                            val list = sink.getOrPut(chKey) { ArrayList() }
                            list.add(
                                EpgProgram(
                                    channelId = chKey,
                                    title = title,
                                    startMs = progStartMs,
                                    endMs = progEndMs,
                                    description = progDesc.orEmpty(),
                                    category = progCategory.orEmpty()
                                )
                            )
                        }
                        inRelevantProgramme = false
                        progChannelLower = null
                        progTitle = null
                        progDesc = null
                        progCategory = null
                    }
                }
            }
            eventType = parser.next()
        }
    }

    private fun normalizeSpaces(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val sb = StringBuilder(raw.length.coerceAtMost(MAX_DESC_CHARS + 32))
        var prevSpace = true
        for (ch in raw) {
            if (ch.isWhitespace()) {
                if (!prevSpace) {
                    sb.append(' ')
                    prevSpace = true
                }
            } else {
                sb.append(ch)
                prevSpace = false
            }
        }
        return sb.toString().trim()
    }

    private fun trimToMaxChars(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val cut = text.substring(0, (maxChars - 1).coerceAtLeast(1)).trimEnd()
        return "$cut…"
    }

    private fun parseXmltvTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val s = raw.trim()
        if (s.length < 14) return 0L
        return try {
            val year = s.substring(0, 4).toInt()
            val month = s.substring(4, 6).toInt() - 1
            val day = s.substring(6, 8).toInt()
            val hour = s.substring(8, 10).toInt()
            val minute = s.substring(10, 12).toInt()
            val second = s.substring(12, 14).toInt()

            var tzOffsetMs = 0L
            val tzPart = s.substring(14).trim()
            if (tzPart.length >= 5 && (tzPart[0] == '+' || tzPart[0] == '-')) {
                val sign = if (tzPart[0] == '-') -1 else 1
                val tzHours = tzPart.substring(1, 3).toInt()
                val tzMinutes = tzPart.substring(3, 5).toInt()
                tzOffsetMs = sign * ((tzHours * 60L + tzMinutes) * 60_000L)
            }

            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            cal.clear()
            cal.set(year, month, day, hour, minute, second)
            cal.timeInMillis - tzOffsetMs
        } catch (_: Exception) {
            0L
        }
    }

    private class LimitedInputStream(
        input: InputStream,
        private val maxBytes: Long
    ) : FilterInputStream(input) {
        private var bytesRead: Long = 0L

        override fun read(): Int {
            val b = super.read()
            if (b != -1) {
                bytesRead++
                if (bytesRead > maxBytes) throw IOException("EPG stream size limit exceeded")
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                bytesRead += n
                if (bytesRead > maxBytes) throw IOException("EPG stream size limit exceeded")
            }
            return n
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private const val MAX_EPG_COMPRESSED_BYTES = 3L * 1024L * 1024L
        private const val MAX_EPG_STREAM_BYTES = 25L * 1024L * 1024L
        private const val ONE_HOUR_MS = 60L * 60L * 1000L
        private const val FIFTY_HOURS_MS = 50L * 60L * 60L * 1000L
        private const val MAX_DESC_CHARS = 260
        private const val MAX_CATEGORY_CHARS = 48
    }
}
