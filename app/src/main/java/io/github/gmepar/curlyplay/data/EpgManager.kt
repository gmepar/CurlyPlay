package io.github.gmepar.curlyplay.data

import android.util.Xml
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.EpgProgram
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

class EpgManager(private val cacheDir: File? = null) {

    enum class Status {
        IDLE,
        LOADING,
        READY,
        NETWORK_ERROR,
        PARSE_ERROR,
        EMPTY
    }

    data class LoadResult(
        val success: Boolean,
        val loadedChannels: Int,
        val activePrograms: Int,
        val fromCache: Boolean,
        val status: Status
    )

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

    private data class ParsedFeed(
        val programsByChannelLower: Map<String, List<EpgProgram>>,
        val displayNameToChannelLower: Map<String, String>,
        val normalizedIdToChannelLower: Map<String, String>,
        val activeProgramCount: Int
    )

    @Volatile
    private var programsByChannelLower: Map<String, List<EpgProgram>> = emptyMap()

    @Volatile
    private var displayNameToChannelLower: Map<String, String> = emptyMap()

    @Volatile
    private var normalizedIdToChannelLower: Map<String, String> = emptyMap()

    @Volatile
    var status: Status = Status.IDLE
        private set

    @Volatile
    var lastUpdatedMs: Long = 0L
        private set

    private val cacheFile: File?
        get() = cacheDir?.let { File(it, CACHE_FILE_NAME) }

    fun getLoadedChannelCount(): Int = programsByChannelLower.size

    fun hasActiveOrFuturePrograms(nowMs: Long = System.currentTimeMillis()): Boolean {
        return countActiveOrFuturePrograms(programsByChannelLower, nowMs) > 0
    }

    fun isStale(
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = CACHE_MAX_AGE_MS
    ): Boolean {
        val active = countActiveOrFuturePrograms(programsByChannelLower, nowMs)
        return isCacheStale(lastUpdatedMs, active, nowMs, maxAgeMs)
    }

    /**
     * Prunes expired programmes from in-memory EPG maps during long viewing sessions
     * or low-memory trims so heap usage stays flat on 1 GB RAM TVs.
     */
    fun pruneExpiredPrograms(
        nowMs: Long = System.currentTimeMillis(),
        maxPastMs: Long = TWO_HOURS_MS
    ): Int {
        val current = programsByChannelLower
        if (current.isEmpty()) return 0
        val cutoff = nowMs - maxPastMs
        var removed = 0
        val pruned = HashMap<String, List<EpgProgram>>(current.size)
        for ((chId, list) in current) {
            var hasExpired = false
            for (p in list) {
                if (p.endMs < cutoff) {
                    hasExpired = true
                    break
                }
            }
            if (!hasExpired) {
                pruned[chId] = list
            } else {
                val kept = list.filter { it.endMs >= cutoff }
                removed += (list.size - kept.size)
                if (kept.isNotEmpty()) {
                    pruned[chId] = kept
                }
            }
        }
        if (removed > 0) {
            programsByChannelLower = pruned
        }
        return removed
    }

    /**
     * Immediately loads cached epg_cache.xml.gz from disk if present and containing at least
     * one active/future programme. Returns LoadResult so callers can refresh UI in <50ms
     * before deciding whether a background network refresh is needed.
     */
    fun loadFromCacheIfAvailable(
        allowedEpgIds: Set<String>,
        channelNames: Collection<String> = emptyList(),
        maxPastHours: Int = 2,
        nowMs: Long = System.currentTimeMillis()
    ): LoadResult {
        val file = cacheFile
        if (file == null || !file.exists() || file.length() <= 0L || file.length() > MAX_EPG_COMPRESSED_BYTES) {
            return LoadResult(
                success = false,
                loadedChannels = programsByChannelLower.size,
                activePrograms = countActiveOrFuturePrograms(programsByChannelLower, nowMs),
                fromCache = true,
                status = status
            )
        }

        val allowedLower = buildAllowedIds(allowedEpgIds)
        val allowedNames = buildAllowedNames(channelNames)
        if (allowedLower.isEmpty() && allowedNames.isEmpty()) {
            return LoadResult(false, programsByChannelLower.size, 0, true, status)
        }

        val pastHours = maxPastHours.coerceIn(2, 72)
        val windowStartMs = nowMs - pastHours * ONE_HOUR_MS
        val windowEndMs = nowMs + SEVENTY_TWO_HOURS_MS

        return try {
            val parsed = FileInputStream(file).use { fis ->
                parseXmltvInput(
                    rawInput = fis,
                    allowedLower = allowedLower,
                    allowedNames = allowedNames,
                    windowStartMs = windowStartMs,
                    windowEndMs = windowEndMs,
                    nowMs = nowMs
                )
            }
            if (parsed.activeProgramCount > 0 && parsed.programsByChannelLower.isNotEmpty()) {
                publishParsedFeed(parsed, updatedAtMs = file.lastModified().takeIf { it > 0L } ?: nowMs)
                LoadResult(
                    success = true,
                    loadedChannels = parsed.programsByChannelLower.size,
                    activePrograms = parsed.activeProgramCount,
                    fromCache = true,
                    status = Status.READY
                )
            } else {
                LoadResult(false, programsByChannelLower.size, 0, true, status)
            }
        } catch (_: Throwable) {
            LoadResult(false, programsByChannelLower.size, 0, true, status)
        }
    }

    /**
     * Fetches fresh XMLTV EPG across configured URLs + CurlyPlay HTTPS mirrors, never
     * overwriting a valid local cache unless the newly downloaded payload parses cleanly
     * with >0 active/future programmes.
     */
    fun loadEpg(
        epgUrls: List<String>,
        allowedEpgIds: Set<String>,
        maxPastHours: Int = 2,
        channelNames: Collection<String> = emptyList(),
        forceNetwork: Boolean = false
    ): LoadResult {
        val nowMs = System.currentTimeMillis()
        val allowedLower = buildAllowedIds(allowedEpgIds)
        val allowedNames = buildAllowedNames(channelNames)
        if (allowedLower.isEmpty() && allowedNames.isEmpty()) {
            return LoadResult(false, programsByChannelLower.size, 0, false, status)
        }

        if (!forceNetwork && programsByChannelLower.isEmpty()) {
            val cached = loadFromCacheIfAvailable(allowedEpgIds, channelNames, maxPastHours, nowMs)
            if (cached.success && !isStale(nowMs)) {
                return cached
            }
        } else if (!forceNetwork && !isStale(nowMs)) {
            return LoadResult(
                success = true,
                loadedChannels = programsByChannelLower.size,
                activePrograms = countActiveOrFuturePrograms(programsByChannelLower, nowMs),
                fromCache = true,
                status = Status.READY
            )
        }

        val resolvedUrls = buildMirrorUrlList(epgUrls)
        if (resolvedUrls.isEmpty()) {
            return LoadResult(false, programsByChannelLower.size, 0, false, Status.EMPTY)
        }

        if (programsByChannelLower.isEmpty()) {
            status = Status.LOADING
        }

        val pastHours = maxPastHours.coerceIn(2, 72)
        val windowStartMs = nowMs - pastHours * ONE_HOUR_MS
        val windowEndMs = nowMs + SEVENTY_TWO_HOURS_MS

        var sawParseError = false
        var sawNetworkError = false

        for (epgUrl in resolvedUrls) {
            if (epgUrl.isBlank() || !UrlSecurityValidator.isSafeExternalPlaylistUrl(epgUrl)) continue
            val tempFile = cacheDir?.let { dir ->
                if (!dir.exists()) dir.mkdirs()
                File(dir, "$CACHE_FILE_NAME.tmp")
            }
            try {
                val downloadedBytes: ByteArray? = if (tempFile != null) {
                    if (tempFile.exists()) tempFile.delete()
                    val ok = downloadToFile(epgUrl, tempFile)
                    if (!ok) {
                        tempFile.delete()
                        sawNetworkError = true
                        continue
                    }
                    null
                } else {
                    val bytes = downloadToBytes(epgUrl)
                    if (bytes == null || bytes.isEmpty()) {
                        sawNetworkError = true
                        continue
                    }
                    bytes
                }

                val parsed = try {
                    if (tempFile != null) {
                        FileInputStream(tempFile).use { fis ->
                            parseXmltvInput(
                                rawInput = fis,
                                allowedLower = allowedLower,
                                allowedNames = allowedNames,
                                windowStartMs = windowStartMs,
                                windowEndMs = windowEndMs,
                                nowMs = nowMs
                            )
                        }
                    } else {
                        ByteArrayInputStream(downloadedBytes!!).use { bis ->
                            parseXmltvInput(
                                rawInput = bis,
                                allowedLower = allowedLower,
                                allowedNames = allowedNames,
                                windowStartMs = windowStartMs,
                                windowEndMs = windowEndMs,
                                nowMs = nowMs
                            )
                        }
                    }
                } catch (_: Throwable) {
                    tempFile?.delete()
                    sawParseError = true
                    continue
                }

                if (parsed.activeProgramCount > 0 && parsed.programsByChannelLower.isNotEmpty()) {
                    val updatedAt = System.currentTimeMillis()
                    if (tempFile != null) {
                        persistTempCacheAtomically(tempFile, updatedAt)
                    }
                    publishParsedFeed(parsed, updatedAtMs = updatedAt)
                    return LoadResult(
                        success = true,
                        loadedChannels = parsed.programsByChannelLower.size,
                        activePrograms = parsed.activeProgramCount,
                        fromCache = false,
                        status = Status.READY
                    )
                } else {
                    tempFile?.delete()
                }
            } catch (_: Throwable) {
                tempFile?.delete()
                sawNetworkError = true
            }
        }

        val currentActive = countActiveOrFuturePrograms(programsByChannelLower, nowMs)
        val finalStatus = when {
            programsByChannelLower.isNotEmpty() && currentActive > 0 -> Status.READY
            sawParseError && !sawNetworkError -> Status.PARSE_ERROR
            sawNetworkError -> Status.NETWORK_ERROR
            else -> Status.EMPTY
        }
        status = finalStatus
        return LoadResult(
            success = false,
            loadedChannels = programsByChannelLower.size,
            activePrograms = currentActive,
            fromCache = false,
            status = finalStatus
        )
    }

    fun getProgramsForChannel(epgId: String?, channelName: String? = null): List<EpgProgram> {
        val key = epgId?.trim()?.lowercase(Locale.ROOT)
        if (!key.isNullOrEmpty()) {
            programsByChannelLower[key]?.let { return it }
            val base = key.substringBefore('@')
            if (base.isNotEmpty()) {
                programsByChannelLower[base]?.let { return it }
            }
            val normId = normalizeLookupKey(key)
            if (normId.isNotEmpty()) {
                normalizedIdToChannelLower[normId]?.let { mapped ->
                    programsByChannelLower[mapped]?.let { return it }
                }
            }
        }

        val normName = normalizeLookupKey(channelName)
        if (normName.isNotEmpty()) {
            displayNameToChannelLower[normName]?.let { mapped ->
                programsByChannelLower[mapped]?.let { return it }
            }
            normalizedIdToChannelLower[normName]?.let { mapped ->
                programsByChannelLower[mapped]?.let { return it }
            }
        }
        return emptyList()
    }

    fun getCurrentAndNext(
        epgId: String?,
        nowMs: Long = System.currentTimeMillis(),
        channelName: String? = null
    ): Pair<EpgProgram?, EpgProgram?> {
        val programs = getProgramsForChannel(epgId, channelName)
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

    fun getChannelSchedule48h(
        epgId: String?,
        todayLabel: String = "დღეს",
        tomorrowLabel: String = "ხვალ",
        nowMs: Long = System.currentTimeMillis(),
        channelName: String? = null
    ): List<ScheduleEntry> {
        val programs = getProgramsForChannel(epgId, channelName)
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
            val current = getCurrentAndNext(ch.epgId, nowMs, ch.name).first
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
            val programs = getProgramsForChannel(ch.epgId, ch.name)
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

    /**
     * Pure stream-based loader used by unit tests and offline/cache inspection.
     * Supports both GZIP-compressed and uncompressed XMLTV payloads seamlessly.
     */
    internal fun loadFromStreamForTest(
        inputStream: InputStream,
        allowedEpgIds: Set<String>,
        channelNames: Collection<String> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        maxPastHours: Int = 2
    ): Int {
        val allowedLower = buildAllowedIds(allowedEpgIds)
        val allowedNames = buildAllowedNames(channelNames)
        val pastHours = maxPastHours.coerceIn(2, 72)
        val parsed = parseXmltvInput(
            rawInput = inputStream,
            allowedLower = allowedLower,
            allowedNames = allowedNames,
            windowStartMs = nowMs - pastHours * ONE_HOUR_MS,
            windowEndMs = nowMs + SEVENTY_TWO_HOURS_MS,
            nowMs = nowMs
        )
        if (parsed.programsByChannelLower.isNotEmpty()) {
            publishParsedFeed(parsed, updatedAtMs = nowMs)
        }
        return parsed.activeProgramCount
    }

    private fun publishParsedFeed(parsed: ParsedFeed, updatedAtMs: Long) {
        programsByChannelLower = parsed.programsByChannelLower
        displayNameToChannelLower = parsed.displayNameToChannelLower
        normalizedIdToChannelLower = parsed.normalizedIdToChannelLower
        lastUpdatedMs = updatedAtMs
        status = Status.READY
    }

    private fun persistTempCacheAtomically(tempFile: File, timestampMs: Long) {
        val target = cacheFile ?: return
        try {
            tempFile.setLastModified(timestampMs)
            if (target.exists()) target.delete()
            if (!tempFile.renameTo(target)) {
                FileInputStream(tempFile).use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output, STREAM_BUFFER_BYTES)
                        output.flush()
                    }
                }
                target.setLastModified(timestampMs)
                tempFile.delete()
            }
        } catch (_: Throwable) {
            tempFile.delete()
        }
    }

    private fun openConnectionWithRedirects(startUrl: String): HttpURLConnection? {
        var currentUrl = startUrl
        for (hop in 0 until MAX_REDIRECT_HOPS) {
            if (!UrlSecurityValidator.isSafeExternalPlaylistUrl(currentUrl)) return null
            val parsed = URL(currentUrl)
            val conn = (parsed.openConnection() as? HttpURLConnection) ?: return null
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept-Encoding", "identity")

            val code = conn.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (location.isNullOrBlank()) return null
                val resolved = try {
                    URL(parsed, location).toString()
                } catch (_: Throwable) {
                    return null
                }
                if (!UrlSecurityValidator.isSafeExternalPlaylistUrl(resolved)) return null
                currentUrl = resolved
            } else {
                return conn
            }
        }
        return null
    }

    private fun downloadToFile(epgUrl: String, targetFile: File): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            val conn = openConnectionWithRedirects(epgUrl) ?: return false
            connection = conn
            if (conn.responseCode !in 200..299) return false
            val declaredLen = conn.contentLengthLong
            if (declaredLen > MAX_EPG_COMPRESSED_BYTES) return false

            val boundedRaw = LimitedInputStream(conn.inputStream, MAX_EPG_COMPRESSED_BYTES)
            var total = 0L
            boundedRaw.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buf = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            }
            total > 0L
        } finally {
            connection?.disconnect()
        }
    }

    private fun downloadToBytes(epgUrl: String): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            val conn = openConnectionWithRedirects(epgUrl) ?: return null
            connection = conn
            if (conn.responseCode !in 200..299) return null
            val declaredLen = conn.contentLengthLong
            if (declaredLen > MAX_EPG_COMPRESSED_BYTES) return null

            val boundedRaw = LimitedInputStream(conn.inputStream, MAX_EPG_COMPRESSED_BYTES)
            val baos = ByteArrayOutputStream(64 * 1024)
            boundedRaw.use { input ->
                val buf = ByteArray(STREAM_BUFFER_BYTES)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    baos.write(buf, 0, n)
                }
            }
            baos.toByteArray()
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseXmltvInput(
        rawInput: InputStream,
        allowedLower: Set<String>,
        allowedNames: Set<String>,
        windowStartMs: Long,
        windowEndMs: Long,
        nowMs: Long
    ): ParsedFeed {
        val boundedCompressed = LimitedInputStream(rawInput, MAX_EPG_COMPRESSED_BYTES)
        val decompressed = openAutoDecompressStream(boundedCompressed)
        val boundedXml = LimitedInputStream(decompressed, MAX_EPG_STREAM_BYTES)
        val safeXml = inspectAndRejectDoctype(boundedXml)

        val sink = HashMap<String, MutableList<EpgProgram>>()
        val displayNames = HashMap<String, String>()
        val matchedChannelIds = HashSet<String>()

        val pullParser = try {
            Xml.newPullParser()
        } catch (_: Throwable) {
            null
        }

        safeXml.use { stream ->
            if (pullParser != null) {
                parseWithXmlPullParser(
                    parser = pullParser,
                    inputStream = stream,
                    allowedLower = allowedLower,
                    allowedNames = allowedNames,
                    windowStartMs = windowStartMs,
                    windowEndMs = windowEndMs,
                    sink = sink,
                    displayNames = displayNames,
                    matchedChannelIds = matchedChannelIds
                )
            } else {
                parseWithSaxFallback(
                    inputStream = stream,
                    allowedLower = allowedLower,
                    allowedNames = allowedNames,
                    windowStartMs = windowStartMs,
                    windowEndMs = windowEndMs,
                    sink = sink,
                    displayNames = displayNames,
                    matchedChannelIds = matchedChannelIds
                )
            }
        }

        val sorted = HashMap<String, List<EpgProgram>>(sink.size)
        val normalizedIndex = HashMap<String, String>(sink.size * 2)
        var activeCount = 0
        for ((k, list) in sink) {
            list.sortBy { it.startMs }
            sorted[k] = list
            val normK = normalizeLookupKey(k)
            if (normK.isNotEmpty() && !normalizedIndex.containsKey(normK)) {
                normalizedIndex[normK] = k
            }
            val baseNorm = normalizeLookupKey(k.substringBefore('@'))
            if (baseNorm.isNotEmpty() && !normalizedIndex.containsKey(baseNorm)) {
                normalizedIndex[baseNorm] = k
            }
            for (p in list) {
                if (p.endMs > nowMs) activeCount++
            }
        }

        return ParsedFeed(
            programsByChannelLower = sorted,
            displayNameToChannelLower = displayNames,
            normalizedIdToChannelLower = normalizedIndex,
            activeProgramCount = activeCount
        )
    }

    private fun parseWithXmlPullParser(
        parser: XmlPullParser,
        inputStream: InputStream,
        allowedLower: Set<String>,
        allowedNames: Set<String>,
        windowStartMs: Long,
        windowEndMs: Long,
        sink: MutableMap<String, MutableList<EpgProgram>>,
        displayNames: MutableMap<String, String>,
        matchedChannelIds: MutableSet<String>
    ) {
        // Wrap EVERY setFeature individually in catch (Throwable) so Android 9 KXmlParser
        // never aborts when an unsupported SAX/Apache feature flag is requested.
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        } catch (_: Throwable) { }
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        } catch (_: Throwable) { }
        try {
            parser.setFeature("http://xml.org/sax/features/external-general-entities", false)
        } catch (_: Throwable) { }
        try {
            parser.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (_: Throwable) { }
        try {
            parser.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Throwable) { }

        parser.setInput(inputStream, "UTF-8")

        var currentChannelDefLower: String? = null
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
                    when {
                        tag == "channel" -> {
                            currentChannelDefLower = parser.getAttributeValue(null, "id")
                                ?.trim()
                                ?.lowercase(Locale.ROOT)
                                ?.takeIf { it.isNotEmpty() }
                        }
                        currentChannelDefLower != null && tag == "display-name" -> {
                            val dn = normalizeSpaces(parser.nextText())
                            val normDn = normalizeLookupKey(dn)
                            if (normDn.isNotEmpty()) {
                                val chId = currentChannelDefLower!!
                                if (!displayNames.containsKey(normDn)) {
                                    displayNames[normDn] = chId
                                }
                                if (allowedNames.contains(normDn)) {
                                    matchedChannelIds.add(chId)
                                }
                            }
                        }
                        tag == "programme" -> {
                            val channelAttr = parser.getAttributeValue(null, "channel")?.trim()
                            val chLower = channelAttr?.lowercase(Locale.ROOT)
                            val allowed = chLower != null && (
                                allowedLower.contains(chLower) ||
                                    allowedLower.contains(chLower.substringBefore('@')) ||
                                    matchedChannelIds.contains(chLower)
                                )
                            if (allowed && chLower != null) {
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
                        }
                        inRelevantProgramme && tag == "title" && progTitle == null -> {
                            val text = normalizeSpaces(parser.nextText())
                            if (text.isNotEmpty()) progTitle = text
                        }
                        inRelevantProgramme && tag == "desc" && progDesc == null -> {
                            val text = normalizeSpaces(parser.nextText())
                            if (text.isNotEmpty()) progDesc = trimToMaxChars(text, MAX_DESC_CHARS)
                        }
                        inRelevantProgramme && tag == "category" && progCategory == null -> {
                            val text = normalizeSpaces(parser.nextText())
                            if (text.isNotEmpty()) progCategory = trimToMaxChars(text, MAX_CATEGORY_CHARS)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name
                    if (tag == "channel") {
                        currentChannelDefLower = null
                    } else if (tag == "programme" && inRelevantProgramme) {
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

    /**
     * Standard JDK/Android SAX streaming fallback used when Xml.newPullParser() is unavailable
     * (e.g., pure JVM JUnit4 tests or stripped OEM frameworks). Enforces the same XXE features.
     */
    private fun parseWithSaxFallback(
        inputStream: InputStream,
        allowedLower: Set<String>,
        allowedNames: Set<String>,
        windowStartMs: Long,
        windowEndMs: Long,
        sink: MutableMap<String, MutableList<EpgProgram>>,
        displayNames: MutableMap<String, String>,
        matchedChannelIds: MutableSet<String>
    ) {
        val factory = SAXParserFactory.newInstance()
        try {
            factory.isNamespaceAware = false
        } catch (_: Throwable) { }
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Throwable) { }
        try {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        } catch (_: Throwable) { }
        try {
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (_: Throwable) { }

        val saxParser = factory.newSAXParser()
        val handler = object : DefaultHandler() {
            var currentChannelDefLower: String? = null
            var inRelevantProgramme = false
            var progChannelLower: String? = null
            var progStartMs = 0L
            var progEndMs = 0L
            var progTitle: String? = null
            var progDesc: String? = null
            var progCategory: String? = null
            var captureTag: String? = null
            val textBuf = StringBuilder(256)

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = qName ?: localName ?: return
                captureTag = null
                textBuf.setLength(0)
                when {
                    tag == "channel" -> {
                        currentChannelDefLower = attributes?.getValue("id")
                            ?.trim()
                            ?.lowercase(Locale.ROOT)
                            ?.takeIf { it.isNotEmpty() }
                    }
                    currentChannelDefLower != null && tag == "display-name" -> {
                        captureTag = "display-name"
                    }
                    tag == "programme" -> {
                        val chLower = attributes?.getValue("channel")?.trim()?.lowercase(Locale.ROOT)
                        val allowed = chLower != null && (
                            allowedLower.contains(chLower) ||
                                allowedLower.contains(chLower.substringBefore('@')) ||
                                matchedChannelIds.contains(chLower)
                            )
                        if (allowed && chLower != null) {
                            val start = parseXmltvTime(attributes.getValue("start"))
                            val stop = parseXmltvTime(attributes.getValue("stop"))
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
                    }
                    inRelevantProgramme && (tag == "title" || tag == "desc" || tag == "category") -> {
                        captureTag = tag
                    }
                }
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (captureTag != null && ch != null && length > 0 && textBuf.length < MAX_DESC_CHARS * 2) {
                    textBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = qName ?: localName ?: return
                when (tag) {
                    "display-name" -> {
                        if (captureTag == "display-name" && currentChannelDefLower != null) {
                            val dn = normalizeSpaces(textBuf.toString())
                            val normDn = normalizeLookupKey(dn)
                            if (normDn.isNotEmpty()) {
                                val chId = currentChannelDefLower!!
                                if (!displayNames.containsKey(normDn)) {
                                    displayNames[normDn] = chId
                                }
                                if (allowedNames.contains(normDn)) {
                                    matchedChannelIds.add(chId)
                                }
                            }
                        }
                        captureTag = null
                    }
                    "channel" -> {
                        currentChannelDefLower = null
                        captureTag = null
                    }
                    "title" -> {
                        if (inRelevantProgramme && progTitle == null) {
                            val text = normalizeSpaces(textBuf.toString())
                            if (text.isNotEmpty()) progTitle = text
                        }
                        captureTag = null
                    }
                    "desc" -> {
                        if (inRelevantProgramme && progDesc == null) {
                            val text = normalizeSpaces(textBuf.toString())
                            if (text.isNotEmpty()) progDesc = trimToMaxChars(text, MAX_DESC_CHARS)
                        }
                        captureTag = null
                    }
                    "category" -> {
                        if (inRelevantProgramme && progCategory == null) {
                            val text = normalizeSpaces(textBuf.toString())
                            if (text.isNotEmpty()) progCategory = trimToMaxChars(text, MAX_CATEGORY_CHARS)
                        }
                        captureTag = null
                    }
                    "programme" -> {
                        if (inRelevantProgramme) {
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
                        captureTag = null
                    }
                }
            }
        }
        saxParser.parse(inputStream, handler)
    }

    private fun buildAllowedIds(allowedEpgIds: Set<String>): Set<String> {
        val allowedLower = HashSet<String>(allowedEpgIds.size * 2)
        for (id in allowedEpgIds) {
            val trimmed = id.trim().lowercase(Locale.ROOT)
            if (trimmed.isNotEmpty()) {
                allowedLower.add(trimmed)
                val base = trimmed.substringBefore('@')
                if (base.isNotEmpty()) allowedLower.add(base)
            }
        }
        return allowedLower
    }

    private fun buildAllowedNames(channelNames: Collection<String>): Set<String> {
        if (channelNames.isEmpty()) return emptySet()
        val out = HashSet<String>(channelNames.size)
        for (name in channelNames) {
            val norm = normalizeLookupKey(name)
            if (norm.length >= 2) out.add(norm)
        }
        return out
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
        const val PRIMARY_EPG_URL = "https://raw.githubusercontent.com/gmepar/CurlyPlay/main/epg.xml.gz"
        const val MIRROR_JSDELIVR_URL = "https://cdn.jsdelivr.net/gh/gmepar/CurlyPlay@main/epg.xml.gz"
        const val MIRROR_PAGES_URL = "https://gmepar.github.io/CurlyPlay/epg.xml.gz"

        val DEFAULT_EPG_MIRRORS: List<String> = listOf(
            PRIMARY_EPG_URL,
            MIRROR_JSDELIVR_URL,
            MIRROR_PAGES_URL
        )

        const val CACHE_FILE_NAME = "epg_cache.xml.gz"
        const val CACHE_MAX_AGE_MS = 4L * 60L * 60L * 1000L
        const val PERIODIC_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1000L

        private const val USER_AGENT = "CurlyPlay/1.7.0 (Android TV)"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 25_000
        private const val MAX_REDIRECT_HOPS = 4
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private const val HEADER_SCAN_BYTES = 4096
        private const val MAX_EPG_COMPRESSED_BYTES = 4L * 1024L * 1024L
        private const val MAX_EPG_STREAM_BYTES = 25L * 1024L * 1024L
        private const val ONE_HOUR_MS = 60L * 60L * 1000L
        private const val TWO_HOURS_MS = 2L * ONE_HOUR_MS
        private const val SEVENTY_TWO_HOURS_MS = 72L * 60L * 60L * 1000L
        private const val MAX_DESC_CHARS = 260
        private const val MAX_CATEGORY_CHARS = 48

        internal fun buildMirrorUrlList(configuredUrls: List<String>): List<String> {
            val ordered = LinkedHashSet<String>()
            for (u in configuredUrls) {
                val trimmed = u.trim()
                if (trimmed.isNotEmpty()) ordered.add(trimmed)
            }
            for (mirror in DEFAULT_EPG_MIRRORS) {
                ordered.add(mirror)
            }
            return ordered.toList()
        }

        internal fun isGzipMagic(b1: Int, b2: Int): Boolean = (b1 == 0x1F && b2 == 0x8B)

        internal fun openAutoDecompressStream(raw: InputStream): InputStream {
            val buffered = if (raw is BufferedInputStream) raw else BufferedInputStream(raw, STREAM_BUFFER_BYTES)
            buffered.mark(2)
            val b1 = buffered.read()
            val b2 = buffered.read()
            buffered.reset()
            return if (isGzipMagic(b1, b2)) {
                GZIPInputStream(buffered, STREAM_BUFFER_BYTES)
            } else {
                buffered
            }
        }

        internal fun inspectAndRejectDoctype(input: InputStream): InputStream {
            val buffered = BufferedInputStream(input, STREAM_BUFFER_BYTES)
            buffered.mark(HEADER_SCAN_BYTES)
            val header = ByteArray(HEADER_SCAN_BYTES)
            var total = 0
            while (total < header.size) {
                val n = buffered.read(header, total, header.size - total)
                if (n <= 0) break
                total += n
            }
            buffered.reset()
            if (total > 0) {
                val probe = String(header, 0, total, Charsets.UTF_8).uppercase(Locale.US)
                if (probe.contains("<!DOCTYPE") || probe.contains("<!ENTITY")) {
                    throw IOException("DOCTYPE/ENTITY declarations are forbidden in XMLTV")
                }
            }
            return buffered
        }

        internal fun isCacheStale(
            lastUpdatedMs: Long,
            activeProgramCount: Int,
            nowMs: Long = System.currentTimeMillis(),
            maxAgeMs: Long = CACHE_MAX_AGE_MS
        ): Boolean {
            if (activeProgramCount <= 0) return true
            if (lastUpdatedMs <= 0L) return true
            val age = nowMs - lastUpdatedMs
            return age < 0L || age > maxAgeMs
        }

        internal fun countActiveOrFuturePrograms(
            map: Map<String, List<EpgProgram>>,
            nowMs: Long
        ): Int {
            var count = 0
            for (list in map.values) {
                for (p in list) {
                    if (p.endMs > nowMs) count++
                }
            }
            return count
        }

        internal fun normalizeLookupKey(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            val sb = StringBuilder(raw.length)
            for (ch in raw.lowercase(Locale.ROOT)) {
                if (ch.isLetterOrDigit()) sb.append(ch)
            }
            return sb.toString()
        }

        /**
         * Parses XMLTV timestamps cleanly across all standard offset formats using Locale.US:
         * - yyyyMMddHHmmss +0400 / -0500 / +0000
         * - yyyyMMddHHmmss +04:00
         * - yyyyMMddHHmmss Z / yyyyMMddHHmmssZ
         * - yyyyMMddHHmmss (UTC assumed)
         * - yyyyMMddHHmm (+offset or Z, seconds = 0)
         */
        internal fun parseXmltvTime(raw: String?): Long {
            if (raw.isNullOrBlank()) return 0L
            val s = raw.trim()
            val digitsLen = s.takeWhile { it in '0'..'9' }.length
            if (digitsLen != 14 && digitsLen != 12) return 0L
            return try {
                val year = s.substring(0, 4).toInt()
                val month = s.substring(4, 6).toInt() - 1
                val day = s.substring(6, 8).toInt()
                val hour = s.substring(8, 10).toInt()
                val minute = s.substring(10, 12).toInt()
                val second = if (digitsLen == 14) s.substring(12, 14).toInt() else 0

                if (month !in 0..11 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
                    return 0L
                }

                var tzOffsetMs = 0L
                val tzPart = s.substring(digitsLen).trim()
                if (tzPart.isNotEmpty()) {
                    when {
                        tzPart.equals("Z", ignoreCase = true) || tzPart.equals("UTC", ignoreCase = true) -> {
                            tzOffsetMs = 0L
                        }
                        tzPart[0] == '+' || tzPart[0] == '-' -> {
                            val sign = if (tzPart[0] == '-') -1 else 1
                            val cleanTz = tzPart.substring(1).replace(":", "")
                            if (cleanTz.length < 4) return 0L
                            val tzHours = cleanTz.substring(0, 2).toInt()
                            val tzMinutes = cleanTz.substring(2, 4).toInt()
                            if (tzHours !in 0..14 || tzMinutes !in 0..59) return 0L
                            tzOffsetMs = sign * ((tzHours * 60L + tzMinutes) * 60_000L)
                        }
                        else -> return 0L
                    }
                }

                val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US)
                cal.isLenient = false
                cal.clear()
                cal.set(year, month, day, hour, minute, second)
                cal.timeInMillis - tzOffsetMs
            } catch (_: Throwable) {
                0L
            }
        }
    }
}
