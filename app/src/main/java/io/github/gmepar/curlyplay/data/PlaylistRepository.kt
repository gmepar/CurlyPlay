package io.github.gmepar.curlyplay.data

import io.github.gmepar.curlyplay.model.Channel
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class PlaylistRepository {

    data class FetchResult(
        val channels: List<Channel>,
        val epgUrls: List<String>,
        val fromNetwork: Boolean
    )

    private data class ParsedJsonPlaylist(
        val channels: List<Channel>,
        val epgUrls: List<String>,
        val m3uUrls: List<String>
    )

    fun fetchPlaylistBundle(
        primaryJsonUrl: String,
        userM3uUrls: List<String>,
        customChannels: List<Channel> = emptyList(),
        extraProfiles: List<PlaylistProfileManager.PlaylistProfile> = emptyList(),
        activeProfileId: String = PlaylistProfileManager.ACTIVE_ALL
    ): FetchResult {
        val mergedChannels = ArrayList<Channel>()
        val seenUrls = HashSet<String>()
        val epgUrls = LinkedHashSet<String>()
        val allM3uUrls = LinkedHashSet<String>()
        var anyNetworkSuccess = false

        val includePrimary = activeProfileId == PlaylistProfileManager.ACTIVE_ALL ||
            activeProfileId == PlaylistProfileManager.ACTIVE_PRIMARY

        val primaryBody = fetchPrimaryChannelsWithMirrors(primaryJsonUrl)
        if (primaryBody != null) {
            try {
                val parsed = parseChannelsJson(primaryBody)
                epgUrls.addAll(parsed.epgUrls)
                if (includePrimary) {
                    if (parsed.channels.isNotEmpty() || parsed.m3uUrls.isNotEmpty()) {
                        anyNetworkSuccess = true
                    }
                    for (ch in parsed.channels) {
                        if (seenUrls.add(ch.url)) {
                            mergedChannels.add(ch)
                        }
                    }
                    allM3uUrls.addAll(parsed.m3uUrls)
                }
            } catch (_: Exception) {
                // Fall through cleanly
            }
        }

        if (activeProfileId == PlaylistProfileManager.ACTIVE_ALL) {
            for (userUrl in userM3uUrls) {
                val trimmed = userUrl.trim()
                if (trimmed.isNotEmpty()) {
                    allM3uUrls.add(trimmed)
                }
            }
        }

        val profilesToFetch = when (activeProfileId) {
            PlaylistProfileManager.ACTIVE_PRIMARY -> emptyList()
            PlaylistProfileManager.ACTIVE_ALL -> extraProfiles.filter { it.enabled }
            else -> extraProfiles.filter { it.id == activeProfileId }
        }

        val xtreamClient = XtreamClient()
        for (profile in profilesToFetch) {
            when (profile.type) {
                PlaylistProfileManager.TYPE_M3U -> {
                    val m3uBody = fetchText(profile.url, MAX_M3U_CHARS) ?: continue
                    val m3uChannels = parseM3u(m3uBody)
                    if (m3uChannels.isNotEmpty()) {
                        anyNetworkSuccess = true
                        for (ch in m3uChannels) {
                            if (seenUrls.add(ch.url)) {
                                mergedChannels.add(
                                    ch.copy(category = "${profile.name} · ${ch.category}")
                                )
                            }
                        }
                    }
                }
                PlaylistProfileManager.TYPE_XTREAM -> {
                    val xtChannels = xtreamClient.fetchProfileChannels(profile)
                    if (xtChannels.isNotEmpty()) {
                        anyNetworkSuccess = true
                        for (ch in xtChannels) {
                            if (seenUrls.add(ch.url)) {
                                mergedChannels.add(ch)
                            }
                        }
                    }
                }
            }
        }

        for (m3uUrl in allM3uUrls) {
            val m3uBody = fetchText(m3uUrl, MAX_M3U_CHARS) ?: continue
            val m3uChannels = parseM3u(m3uBody)
            if (m3uChannels.isNotEmpty()) {
                anyNetworkSuccess = true
                for (ch in m3uChannels) {
                    if (seenUrls.add(ch.url)) {
                        mergedChannels.add(ch)
                    }
                }
            }
        }

        if (includePrimary) {
            for (custom in customChannels) {
                if (seenUrls.add(custom.url)) {
                    mergedChannels.add(custom)
                }
            }
        }

        return FetchResult(
            channels = mergedChannels,
            epgUrls = epgUrls.toList(),
            fromNetwork = anyNetworkSuccess && mergedChannels.isNotEmpty()
        )
    }

    private fun fetchPrimaryChannelsWithMirrors(primaryJsonUrl: String): String? {
        val ts = System.currentTimeMillis()
        val urls = LinkedHashSet<String>()
        if (primaryJsonUrl.isNotBlank()) urls.add(primaryJsonUrl)
        for (mirror in CHANNELS_JSON_MIRRORS) {
            urls.add("$mirror?t=$ts")
        }
        for (candidate in urls) {
            val body = fetchText(candidate, MAX_CHANNELS_JSON_CHARS)
            if (!body.isNullOrBlank()) return body
        }
        return null
    }

    private fun fetchText(requestUrl: String, maxChars: Int): String? {
        var currentUrl = requestUrl.trim()
        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (!UrlSecurityValidator.isSafeExternalPlaylistUrl(currentUrl)) return null
            var connection: HttpURLConnection? = null
            try {
                val url = URL(currentUrl)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = false
                    instanceFollowRedirects = false
                    setRequestProperty("Cache-Control", "no-cache, no-store")
                    setRequestProperty("Pragma", "no-cache")
                    setRequestProperty("User-Agent", USER_AGENT)
                }

                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 ||
                    code == 308
                ) {
                    val location = connection.getHeaderField("Location")?.trim()
                    if (location.isNullOrEmpty() || hop == MAX_REDIRECT_HOPS) return null
                    currentUrl = URL(url, location).toString()
                    continue
                }

                if (code !in 200..299) {
                    return null
                }

                return BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(4096)
                    var total = 0
                    while (true) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > maxChars) return null
                        sb.append(buf, 0, n)
                    }
                    sb.toString()
                }
            } catch (_: Exception) {
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun parseChannelsJson(rawJson: String): ParsedJsonPlaylist {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return ParsedJsonPlaylist(emptyList(), emptyList(), emptyList())
        }

        val epgUrls = ArrayList<String>()
        val m3uUrls = ArrayList<String>()
        val channelsArray: JSONArray

        if (trimmed.startsWith("[")) {
            channelsArray = JSONArray(trimmed)
        } else {
            val root = JSONObject(trimmed)
            root.optJSONArray("epgUrls")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i, "").trim()
                    if (u.isNotEmpty()) epgUrls.add(u)
                }
            }
            root.optJSONArray("m3uUrls")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i, "").trim()
                    if (u.isNotEmpty()) m3uUrls.add(u)
                }
            }
            channelsArray = root.optJSONArray("channels") ?: JSONArray()
        }

        val channels = ArrayList<Channel>(channelsArray.length())
        for (i in 0 until channelsArray.length()) {
            val obj = channelsArray.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim()
            val url = obj.optString("url", "").trim()
            if (name.isEmpty() || url.isEmpty()) continue

            val category = obj.optString("category", "").trim().ifEmpty { DEFAULT_CATEGORY }
            val userAgent = obj.optNullableString("userAgent")
            val referer = obj.optNullableString("referer")
            val logo = obj.optNullableString("logo")
            val epgId = obj.optNullableString("epgId")
            val catchupType = obj.optNullableString("catchupType") ?: obj.optNullableString("catchup")
            val catchupSource = obj.optNullableString("catchupSource")
            val catchupDays = obj.optInt("catchupDays", 0).coerceAtLeast(0)

            val backupUrls = ArrayList<String>()
            obj.optJSONArray("backupUrls")?.let { backups ->
                for (j in 0 until backups.length()) {
                    val b = backups.optString(j, "").trim()
                    if (b.isNotEmpty()) backupUrls.add(b)
                }
            }

            channels.add(
                Channel(
                    name = name,
                    category = category,
                    url = url,
                    userAgent = userAgent,
                    referer = referer,
                    logo = logo,
                    epgId = epgId,
                    backupUrls = backupUrls,
                    catchupType = catchupType,
                    catchupSource = catchupSource,
                    catchupDays = catchupDays
                )
            )
        }

        return ParsedJsonPlaylist(channels, epgUrls, m3uUrls)
    }

    fun parseM3u(rawM3u: String): List<Channel> {
        val channels = ArrayList<Channel>()
        var pendingName: String? = null
        var pendingCategory: String? = null
        var pendingLogo: String? = null
        var pendingEpgId: String? = null
        var pendingUserAgent: String? = null
        var pendingReferer: String? = null
        var pendingCatchupType: String? = null
        var pendingCatchupSource: String? = null
        var pendingCatchupDays = 0

        val lines = rawM3u.lineSequence()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingCategory = extractM3uAttribute(line, "group-title")
                    pendingLogo = extractM3uAttribute(line, "tvg-logo")
                    pendingEpgId = extractM3uAttribute(line, "tvg-id")
                    pendingCatchupType = extractM3uAttribute(line, "catchup")
                    pendingCatchupSource = extractM3uAttribute(line, "catchup-source")
                    pendingCatchupDays = extractM3uAttribute(line, "catchup-days")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                    val commaIdx = line.lastIndexOf(',')
                    pendingName = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        null
                    }
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(":", "").trim()
                    val eqIdx = opt.indexOf('=')
                    if (eqIdx > 0) {
                        val key = opt.substring(0, eqIdx).trim().lowercase()
                        val value = opt.substring(eqIdx + 1).trim()
                        if (value.isNotEmpty()) {
                            when (key) {
                                "http-user-agent" -> pendingUserAgent = value
                                "http-referrer", "http-referer" -> pendingReferer = value
                            }
                        }
                    }
                }
                line.startsWith("#") -> {
                    // Other directive/comment
                }
                else -> {
                    var streamUrl = line
                    var ua = pendingUserAgent
                    var ref = pendingReferer

                    val pipeIdx = line.indexOf('|')
                    if (pipeIdx > 0) {
                        streamUrl = line.substring(0, pipeIdx).trim()
                        val params = line.substring(pipeIdx + 1).split('&')
                        for (param in params) {
                            val eq = param.indexOf('=')
                            if (eq > 0) {
                                val k = param.substring(0, eq).trim().lowercase()
                                val v = param.substring(eq + 1).trim()
                                if (v.isNotEmpty()) {
                                    when (k) {
                                        "user-agent" -> ua = v
                                        "referer", "referrer" -> ref = v
                                    }
                                }
                            }
                        }
                    }

                    if (UrlSecurityValidator.isSafeExternalPlaylistUrl(streamUrl)) {
                        val name = pendingName?.takeIf { it.isNotBlank() } ?: streamUrl
                        val category = pendingCategory?.takeIf { it.isNotBlank() } ?: DEFAULT_M3U_CATEGORY
                        val safeLogo = pendingLogo?.takeIf {
                            it.isNotBlank() && UrlSecurityValidator.isSafeExternalPlaylistUrl(it)
                        }
                        val safeReferer = ref?.takeIf { UrlSecurityValidator.isSafeExternalPlaylistUrl(it) }
                        channels.add(
                            Channel(
                                name = name,
                                category = category,
                                url = streamUrl,
                                userAgent = ua,
                                referer = safeReferer,
                                logo = safeLogo,
                                epgId = pendingEpgId?.takeIf { it.isNotBlank() },
                                catchupType = pendingCatchupType,
                                catchupSource = pendingCatchupSource,
                                catchupDays = pendingCatchupDays
                            )
                        )
                    }

                    pendingName = null
                    pendingCategory = null
                    pendingLogo = null
                    pendingEpgId = null
                    pendingUserAgent = null
                    pendingReferer = null
                    pendingCatchupType = null
                    pendingCatchupSource = null
                    pendingCatchupDays = 0
                }
            }
        }
        return channels
    }

    private fun extractM3uAttribute(extinfLine: String, attrName: String): String? {
        val pattern = M3U_ATTR_REGEX_CACHE[attrName] ?: Regex("""(?i)\b${Regex.escape(attrName)}\s*=\s*"([^"]*)"""")
        val match = pattern.find(extinfLine) ?: return null
        return match.groupValues[1].trim().ifEmpty { null }
    }

    fun getFallbackChannels(): List<Channel> = listOf(
        Channel(
            name = "პირველი არხი (Fallback)",
            category = DEFAULT_CATEGORY,
            url = FALLBACK_PRIMARY_URL,
            backupUrls = listOf(FALLBACK_TEST_URL)
        )
    )

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        return value.ifEmpty { null }
    }

    companion object {
        private const val USER_AGENT = "CurlyPlay/1.7.0 (Android TV)"
        private const val MAX_REDIRECT_HOPS = 4
        const val PRIMARY_CHANNELS_URL =
            "https://raw.githubusercontent.com/gmepar/CurlyPlay/main/channels.json"
        const val MIRROR_CHANNELS_JSDELIVR_URL =
            "https://cdn.jsdelivr.net/gh/gmepar/CurlyPlay@main/channels.json"
        const val MIRROR_CHANNELS_PAGES_URL =
            "https://gmepar.github.io/CurlyPlay/channels.json"
        val CHANNELS_JSON_MIRRORS: List<String> = listOf(
            PRIMARY_CHANNELS_URL,
            MIRROR_CHANNELS_JSDELIVR_URL,
            MIRROR_CHANNELS_PAGES_URL
        )
        const val PERIODIC_PLAYLIST_SYNC_INTERVAL_MS = 3L * 60L * 60L * 1000L

        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val MAX_CHANNELS_JSON_CHARS = 2 * 1024 * 1024
        private const val MAX_M3U_CHARS = 5 * 1024 * 1024
        private val M3U_ATTR_REGEX_CACHE: Map<String, Regex> = listOf(
            "group-title", "tvg-logo", "tvg-id", "catchup", "catchup-source", "catchup-days"
        ).associateWith { attr -> Regex("""(?i)\b${Regex.escape(attr)}\s*=\s*"([^"]*)"""") }
        private const val DEFAULT_CATEGORY = "ქართული"
        private const val DEFAULT_M3U_CATEGORY = "M3U"
        const val FALLBACK_PRIMARY_URL = "https://tv.cdn.xsg.ge/gpb-1tv/index.m3u8"
        const val FALLBACK_TEST_URL = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
    }
}
