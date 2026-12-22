package io.github.gmepar.curlyplay.data

import io.github.gmepar.curlyplay.model.Channel
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Pure-Kotlin Xtream Codes API client (HttpURLConnection + org.json, zero third-party deps).
 * Fetches Live TV streams (with Catch-Up archive metadata when available) and VOD movies
 * (which integrate automatically with VodResumeManager Continue Watching).
 */
class XtreamClient {

    fun fetchProfileChannels(profile: PlaylistProfileManager.PlaylistProfile): List<Channel> {
        val base = profile.url.trim().trimEnd('/')
        if (!UrlSecurityValidator.isSafeExternalPlaylistUrl(base)) return emptyList()
        if (profile.username.isBlank() || profile.password.isBlank()) return emptyList()

        val encUser = encodeParam(profile.username)
        val encPass = encodeParam(profile.password)
        val apiBase = "$base/player_api.php?username=$encUser&password=$encPass"

        val results = ArrayList<Channel>()
        val seenUrls = HashSet<String>()

        // 1. Live categories + live streams
        val liveCatNames = fetchCategoryMap("$apiBase&action=get_live_categories")
        val liveArr = fetchJsonArray("$apiBase&action=get_live_streams")
        if (liveArr != null) {
            val maxLive = liveArr.length().coerceAtMost(MAX_LIVE_STREAMS)
            for (i in 0 until maxLive) {
                val obj = liveArr.optJSONObject(i) ?: continue
                val streamId = obj.optString("stream_id", "").trim()
                    .ifEmpty { obj.optInt("stream_id", 0).takeIf { it > 0 }?.toString().orEmpty() }
                val name = obj.optString("name", "").trim()
                if (streamId.isEmpty() || name.isEmpty()) continue

                val catId = obj.optString("category_id", "").trim()
                val rawCat = liveCatNames[catId]?.takeIf { it.isNotBlank() } ?: "Live"
                val category = "${profile.name} · $rawCat"
                val hlsUrl = "$base/live/$encUser/$encPass/$streamId.m3u8"
                val tsUrl = "$base/live/$encUser/$encPass/$streamId.ts"
                if (!seenUrls.add(hlsUrl)) continue

                val logo = obj.optString("stream_icon", "").trim().takeIf {
                    UrlSecurityValidator.isSafeExternalPlaylistUrl(it)
                }
                val epgId = obj.optString("epg_channel_id", "").trim().ifEmpty { null }
                val hasArchive = obj.optInt("tv_archive", 0) == 1
                val archiveDays = obj.optInt("tv_archive_duration", 0).coerceAtLeast(0)

                results.add(
                    Channel(
                        name = name,
                        category = category,
                        url = hlsUrl,
                        logo = logo,
                        epgId = epgId,
                        backupUrls = listOf(tsUrl),
                        catchupType = if (hasArchive) "xc" else null,
                        catchupDays = if (hasArchive) archiveDays.coerceAtLeast(1) else 0
                    )
                )
            }
        }

        // 2. VOD categories + VOD movies (seamlessly integrates with VodResumeManager)
        val vodCatNames = fetchCategoryMap("$apiBase&action=get_vod_categories")
        val vodArr = fetchJsonArray("$apiBase&action=get_vod_streams")
        if (vodArr != null) {
            val maxVod = vodArr.length().coerceAtMost(MAX_VOD_STREAMS)
            for (i in 0 until maxVod) {
                val obj = vodArr.optJSONObject(i) ?: continue
                val streamId = obj.optString("stream_id", "").trim()
                    .ifEmpty { obj.optInt("stream_id", 0).takeIf { it > 0 }?.toString().orEmpty() }
                val name = obj.optString("name", "").trim()
                if (streamId.isEmpty() || name.isEmpty()) continue

                val ext = obj.optString("container_extension", "mp4").trim()
                    .lowercase()
                    .filter { it.isLetterOrDigit() }
                    .ifEmpty { "mp4" }
                val catId = obj.optString("category_id", "").trim()
                val rawCat = vodCatNames[catId]?.takeIf { it.isNotBlank() } ?: "VOD"
                val category = "${profile.name} · $rawCat"
                val movieUrl = "$base/movie/$encUser/$encPass/$streamId.$ext"
                if (!seenUrls.add(movieUrl)) continue

                val logo = obj.optString("stream_icon", "").trim().takeIf {
                    UrlSecurityValidator.isSafeExternalPlaylistUrl(it)
                }

                results.add(
                    Channel(
                        name = name,
                        category = category,
                        url = movieUrl,
                        logo = logo
                    )
                )
            }
        }

        return results
    }

    private fun fetchCategoryMap(requestUrl: String): Map<String, String> {
        val arr = fetchJsonArray(requestUrl) ?: return emptyMap()
        val map = HashMap<String, String>(arr.length().coerceAtMost(200))
        for (i in 0 until arr.length().coerceAtMost(200)) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("category_id", "").trim()
            val name = obj.optString("category_name", "").trim()
            if (id.isNotEmpty() && name.isNotEmpty()) {
                map[id] = name
            }
        }
        return map
    }

    private fun fetchJsonArray(requestUrl: String): JSONArray? {
        var currentUrl = requestUrl
        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (!UrlSecurityValidator.isSafeExternalPlaylistUrl(currentUrl)) return null
            var conn: HttpURLConnection? = null
            try {
                val parsed = URL(currentUrl)
                conn = (parsed.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = false
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 ||
                    code == 308
                ) {
                    val location = conn.getHeaderField("Location")?.trim()
                    if (location.isNullOrEmpty() || hop == MAX_REDIRECT_HOPS) return null
                    currentUrl = URL(parsed, location).toString()
                    continue
                }
                if (code !in 200..299) return null
                val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(4096)
                    var total = 0
                    while (true) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_RESPONSE_CHARS) return null
                        sb.append(buf, 0, n)
                    }
                    sb.toString().trim()
                }
                return if (text.startsWith("[")) JSONArray(text) else null
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun encodeParam(raw: String): String {
        return try {
            URLEncoder.encode(raw, "UTF-8")
        } catch (_: Exception) {
            raw
        }
    }

    companion object {
        private const val USER_AGENT = "CurlyPlay/1.7.0 (Android TV)"
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val MAX_REDIRECT_HOPS = 4
        private const val MAX_RESPONSE_CHARS = 5 * 1024 * 1024
        private const val MAX_LIVE_STREAMS = 400
        private const val MAX_VOD_STREAMS = 200
    }
}
