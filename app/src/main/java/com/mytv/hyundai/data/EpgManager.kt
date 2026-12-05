package com.mytv.hyundai.data

import android.util.Xml
import com.mytv.hyundai.model.EpgProgram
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

    fun loadEpg(epgUrls: List<String>, allowedEpgIds: Set<String>, maxPastHours: Int = 1) {
        if (epgUrls.isEmpty() || allowedEpgIds.isEmpty()) {
            programsByChannelLower = emptyMap()
            return
        }

        val allowedLower = HashSet<String>(allowedEpgIds.size)
        for (id in allowedEpgIds) {
            val trimmed = id.trim()
            if (trimmed.isNotEmpty()) {
                allowedLower.add(trimmed.lowercase(Locale.ROOT))
            }
        }
        if (allowedLower.isEmpty()) return

        val nowMs = System.currentTimeMillis()
        val pastHours = maxPastHours.coerceIn(1, 72)
        val windowStartMs = nowMs - pastHours * ONE_HOUR_MS
        val windowEndMs = nowMs + SIX_HOURS_MS

        val collected = HashMap<String, MutableList<EpgProgram>>()

        for (epgUrl in epgUrls) {
            if (epgUrl.isBlank()) continue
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
        return programsByChannelLower[key] ?: emptyList()
    }

    fun getCurrentAndNext(epgId: String?, nowMs: Long = System.currentTimeMillis()): Pair<EpgProgram?, EpgProgram?> {
        val key = epgId?.trim()?.lowercase(Locale.ROOT) ?: return Pair(null, null)
        val programs = programsByChannelLower[key] ?: return Pair(null, null)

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
                setRequestProperty("User-Agent", "CurlyPlay/2.0 (Android TV)")
            }

            if (connection.responseCode !in 200..299) return

            val buffered = BufferedInputStream(connection.inputStream, STREAM_BUFFER_BYTES)
            buffered.mark(2)
            val b1 = buffered.read()
            val b2 = buffered.read()
            buffered.reset()

            val isGzipMagic = (b1 == 0x1F && b2 == 0x8B)
            val isGzipHeader = connection.contentEncoding.equals("gzip", ignoreCase = true) ||
                epgUrl.lowercase(Locale.ROOT).contains(".gz")

            val inputStream: InputStream = if (isGzipMagic || isGzipHeader) {
                try {
                    GZIPInputStream(buffered, STREAM_BUFFER_BYTES)
                } catch (_: Exception) {
                    buffered
                }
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

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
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
                            } else {
                                inRelevantProgramme = false
                            }
                        } else {
                            inRelevantProgramme = false
                        }
                    } else if (inRelevantProgramme && tag == "title" && progTitle == null) {
                        val text = parser.nextText()?.trim()
                        if (!text.isNullOrEmpty()) {
                            progTitle = text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "programme" && inRelevantProgramme) {
                        val chKey = progChannelLower
                        val title = progTitle
                        if (chKey != null && title != null) {
                            val list = sink.getOrPut(chKey) { ArrayList() }
                            list.add(EpgProgram(chKey, title, progStartMs, progEndMs))
                        }
                        inRelevantProgramme = false
                        progChannelLower = null
                        progTitle = null
                    }
                }
            }
            eventType = parser.next()
        }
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
        private const val MAX_EPG_STREAM_BYTES = 25L * 1024L * 1024L
        private const val ONE_HOUR_MS = 60L * 60L * 1000L
        private const val SIX_HOURS_MS = 6L * 60L * 60L * 1000L
    }
}
