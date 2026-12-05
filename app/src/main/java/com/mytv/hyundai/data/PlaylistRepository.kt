package com.mytv.hyundai.data

import com.mytv.hyundai.model.Channel
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class PlaylistRepository {

    data class FetchResult(
        val channels: List<Channel>,
        val fromNetwork: Boolean
    )

    fun fetchPlaylist(requestUrl: String): FetchResult {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(requestUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("Cache-Control", "no-cache, no-store")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "CurlyPlay/1.0 (Android TV)")
            }

            if (connection.responseCode !in 200..299) {
                return FetchResult(emptyList(), fromNetwork = false)
            }

            val body = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                reader.readText()
            }

            val parsed = parseChannelsJson(body)
            if (parsed.isNotEmpty()) {
                FetchResult(parsed, fromNetwork = true)
            } else {
                FetchResult(emptyList(), fromNetwork = false)
            }
        } catch (_: Exception) {
            FetchResult(emptyList(), fromNetwork = false)
        } finally {
            connection?.disconnect()
        }
    }

    fun parseChannelsJson(rawJson: String): List<Channel> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()

        val array = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val root = JSONObject(trimmed)
            root.optJSONArray("channels") ?: return emptyList()
        }

        val result = ArrayList<Channel>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim()
            val url = obj.optString("url", "").trim()
            if (name.isEmpty() || url.isEmpty()) continue

            val category = obj.optString("category", "").trim().ifEmpty { DEFAULT_CATEGORY }
            val userAgent = obj.optNullableString("userAgent")
            val referer = obj.optNullableString("referer")

            result.add(
                Channel(
                    name = name,
                    category = category,
                    url = url,
                    userAgent = userAgent,
                    referer = referer
                )
            )
        }
        return result
    }

    fun getFallbackChannels(): List<Channel> = listOf(
        Channel(
            name = "Big Buck Bunny (Fallback)",
            category = DEFAULT_CATEGORY,
            url = FALLBACK_STREAM_URL
        )
    )

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        return value.ifEmpty { null }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val DEFAULT_CATEGORY = "ქართული"
        const val FALLBACK_STREAM_URL = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
    }
}
