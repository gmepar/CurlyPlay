package io.github.gmepar.curlyplay.data

import io.github.gmepar.curlyplay.model.Channel
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService

class HealthStatusManager {

    private data class Snapshot(
        val loaded: Boolean = false,
        val offlineUrls: Set<String> = emptySet(),
        val offlineKeys: Set<String> = emptySet(),
        val totalChannels: Int = 0,
        val offlineCount: Int = 0,
        val lastRunUtc: String? = null
    )

    @Volatile
    private var snapshot: Snapshot = Snapshot()

    fun hasLoaded(): Boolean = snapshot.loaded

    fun getOfflineCount(): Int = snapshot.offlineCount

    fun isChannelOffline(channel: Channel): Boolean {
        val snap = snapshot
        if (!snap.loaded) return false
        val url = channel.url.trim()
        if (url.isNotEmpty() && snap.offlineUrls.contains(url)) return true
        val key = buildChannelKey(channel.name, channel.category)
        return snap.offlineKeys.contains(key)
    }

    fun getOfflineUrlsFor(channels: List<Channel>): Set<String> {
        val snap = snapshot
        if (!snap.loaded || (snap.offlineUrls.isEmpty() && snap.offlineKeys.isEmpty())) {
            return emptySet()
        }
        val result = HashSet<String>()
        for (ch in channels) {
            if (isChannelOffline(ch)) {
                result.add(ch.url)
            }
        }
        return result
    }

    /**
     * Fetches health-status.json asynchronously over HTTPS.
     * Fails silently on 404, offline, or malformed JSON so UI is never blocked.
     */
    fun fetchAsync(
        executor: ExecutorService,
        onLoaded: () -> Unit
    ) {
        if (executor.isShutdown) return
        try {
            executor.execute {
                val parsed = fetchBlocking()
                if (parsed != null) {
                    snapshot = parsed
                    onLoaded()
                }
            }
        } catch (_: Throwable) {
            // Silently ignore rejected background task
        }
    }

    private fun fetchBlocking(): Snapshot? {
        val ts = System.currentTimeMillis()
        for (baseUrl in HEALTH_STATUS_MIRRORS) {
            var connection: HttpURLConnection? = null
            try {
                val requestUrl = "$baseUrl?t=$ts"
                connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = false
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "application/json")
                }
                if (connection.responseCode != HttpURLConnection.HTTP_OK) continue

                val bodyBytes = connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_RESPONSE_BYTES) return@use null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                } ?: continue
                val parsed = parseHealthJson(String(bodyBytes, Charsets.UTF_8))
                if (parsed != null) return parsed
            } catch (_: Throwable) {
                // Fail over silently to next mirror
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun parseHealthJson(rawJson: String): Snapshot? {
        if (rawJson.isBlank()) return null
        val root = JSONObject(rawJson)
        val channelsObj = root.optJSONObject("channels") ?: return null
        val offlineUrls = HashSet<String>()
        val offlineKeys = HashSet<String>()
        var total = 0

        val keys = channelsObj.keys()
        while (keys.hasNext()) {
            val mapKey = keys.next()
            val entry = channelsObj.optJSONObject(mapKey) ?: continue
            total++
            val online = entry.optBoolean("online", true)
            val consecutiveFailures = entry.optInt("consecutiveFailures", 0)
            if (!online || consecutiveFailures >= 1) {
                val cleanMapKey = mapKey.trim()
                if (cleanMapKey.isNotEmpty()) {
                    offlineKeys.add(cleanMapKey)
                }
                val name = entry.optString("name", "").trim()
                val category = entry.optString("category", "").trim()
                if (name.isNotEmpty() || category.isNotEmpty()) {
                    offlineKeys.add(buildChannelKey(name, category))
                }
                val url = entry.optString("url", "").trim()
                if (url.isNotEmpty()) {
                    offlineUrls.add(url)
                }
            }
        }

        if (total == 0) return null
        val summary = root.optJSONObject("summary")
        val offlineCount = summary?.optInt("offlineChannels", offlineUrls.size.coerceAtLeast(offlineKeys.size))
            ?: offlineUrls.size.coerceAtLeast(offlineKeys.size)

        return Snapshot(
            loaded = true,
            offlineUrls = offlineUrls,
            offlineKeys = offlineKeys,
            totalChannels = total,
            offlineCount = offlineCount,
            lastRunUtc = root.optString("lastRunUtc", "").trim().ifEmpty { null }
        )
    }

    companion object {
        const val HEALTH_STATUS_URL =
            "https://raw.githubusercontent.com/gmepar/CurlyPlay/main/health-status.json"
        const val HEALTH_MIRROR_JSDELIVR_URL =
            "https://cdn.jsdelivr.net/gh/gmepar/CurlyPlay@main/health-status.json"
        const val HEALTH_MIRROR_PAGES_URL =
            "https://gmepar.github.io/CurlyPlay/health-status.json"

        val HEALTH_STATUS_MIRRORS: List<String> = listOf(
            HEALTH_STATUS_URL,
            HEALTH_MIRROR_JSDELIVR_URL,
            HEALTH_MIRROR_PAGES_URL
        )

        private const val USER_AGENT = "CurlyPlay/1.6.0 (Android TV)"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val MAX_RESPONSE_BYTES = 512 * 1024

        fun buildChannelKey(name: String, category: String): String =
            "${name.trim()}|${category.trim()}"
    }
}
