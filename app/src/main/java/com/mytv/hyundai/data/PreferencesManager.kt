package com.mytv.hyundai.data

import android.content.Context
import android.content.SharedPreferences
import com.mytv.hyundai.model.Channel
import org.json.JSONArray
import org.json.JSONObject

class PreferencesManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLastChannelUrl(): String? = prefs.getString(KEY_LAST_CHANNEL_URL, null)

    fun saveLastChannelUrl(url: String) {
        prefs.edit().putString(KEY_LAST_CHANNEL_URL, url).apply()
    }

    fun getFavoriteUrls(): Set<String> {
        val stored = prefs.getStringSet(KEY_FAVORITE_URLS, null)
        return if (stored == null) emptySet() else HashSet(stored)
    }

    fun isFavorite(url: String): Boolean {
        val stored = prefs.getStringSet(KEY_FAVORITE_URLS, null)
        return stored != null && stored.contains(url)
    }

    fun toggleFavorite(url: String): Boolean {
        val updated = HashSet(prefs.getStringSet(KEY_FAVORITE_URLS, emptySet()) ?: emptySet())
        val nowFavorite = if (updated.contains(url)) {
            updated.remove(url)
            false
        } else {
            updated.add(url)
            true
        }
        prefs.edit().putStringSet(KEY_FAVORITE_URLS, updated).apply()
        return nowFavorite
    }

    fun getRecentChannelUrls(): List<String> = readOrderedStringList(KEY_RECENT_URLS)

    fun recordRecentChannel(url: String) {
        if (url.isBlank()) return
        val list = readOrderedStringList(KEY_RECENT_URLS).toMutableList()
        list.remove(url)
        list.add(0, url)
        while (list.size > MAX_RECENT_CHANNELS) {
            list.removeAt(list.lastIndex)
        }
        writeOrderedStringList(KEY_RECENT_URLS, list)
    }

    fun getHiddenChannelUrls(): Set<String> {
        val stored = prefs.getStringSet(KEY_HIDDEN_URLS, null)
        return if (stored == null) emptySet() else HashSet(stored)
    }

    fun hideChannel(url: String) {
        val updated = HashSet(prefs.getStringSet(KEY_HIDDEN_URLS, emptySet()) ?: emptySet())
        updated.add(url)
        prefs.edit().putStringSet(KEY_HIDDEN_URLS, updated).apply()
    }

    fun restoreAllHiddenChannels(): Int {
        val count = prefs.getStringSet(KEY_HIDDEN_URLS, null)?.size ?: 0
        prefs.edit().remove(KEY_HIDDEN_URLS).apply()
        return count
    }

    fun getHiddenCategories(): Set<String> {
        val stored = prefs.getStringSet(KEY_HIDDEN_CATEGORIES, null)
        return if (stored == null) emptySet() else HashSet(stored)
    }

    fun toggleHiddenCategory(categoryName: String): Boolean {
        val updated = HashSet(prefs.getStringSet(KEY_HIDDEN_CATEGORIES, emptySet()) ?: emptySet())
        val nowHidden = if (updated.contains(categoryName)) {
            updated.remove(categoryName)
            false
        } else {
            updated.add(categoryName)
            true
        }
        prefs.edit().putStringSet(KEY_HIDDEN_CATEGORIES, updated).apply()
        return nowHidden
    }

    fun getAspectRatioMode(): Int = prefs.getInt(KEY_ASPECT_RATIO_MODE, ASPECT_FIT)

    fun setAspectRatioMode(mode: Int) {
        prefs.edit().putInt(KEY_ASPECT_RATIO_MODE, mode).apply()
    }

    fun getMaxVideoHeight(): Int = prefs.getInt(KEY_MAX_VIDEO_HEIGHT, QUALITY_AUTO)

    fun setMaxVideoHeight(maxHeight: Int) {
        prefs.edit().putInt(KEY_MAX_VIDEO_HEIGHT, maxHeight).apply()
    }

    fun getBufferMode(): Int = prefs.getInt(KEY_BUFFER_MODE, BUFFER_FAST)

    fun setBufferMode(mode: Int) {
        prefs.edit().putInt(KEY_BUFFER_MODE, mode).apply()
    }

    // Global default audio boost (0 / 3 / 6 / 9 dB)
    fun getAudioBoostDb(): Int = prefs.getInt(KEY_AUDIO_BOOST_DB, 0)

    fun setAudioBoostDb(db: Int) {
        prefs.edit().putInt(KEY_AUDIO_BOOST_DB, db.coerceIn(0, 9)).apply()
    }

    // Per-channel audio boost override keyed by channel URL (null = use global default)
    fun getChannelAudioBoostOverride(url: String?): Int? {
        val key = url?.trim()
        if (key.isNullOrEmpty()) return null
        val map = readIntMap(KEY_CHANNEL_AUDIO_BOOST_MAP)
        return map[key]?.coerceIn(0, 9)
    }

    fun setChannelAudioBoostOverride(url: String, db: Int?) {
        val key = url.trim()
        if (key.isEmpty()) return
        val map = readIntMap(KEY_CHANNEL_AUDIO_BOOST_MAP)
        if (db == null) {
            map.remove(key)
        } else {
            map[key] = db.coerceIn(0, 9)
        }
        writeIntMap(KEY_CHANNEL_AUDIO_BOOST_MAP, map)
    }

    fun getEffectiveAudioBoostDb(url: String?): Int {
        return getChannelAudioBoostOverride(url) ?: getAudioBoostDb()
    }

    // Per-channel volume trim percent (70 / 85 / 100, default 100)
    fun getChannelVolumeTrimPercent(url: String?): Int {
        val key = url?.trim()
        if (key.isNullOrEmpty()) return TRIM_DEFAULT_PERCENT
        val map = readIntMap(KEY_CHANNEL_VOLUME_TRIM_MAP)
        val raw = map[key] ?: return TRIM_DEFAULT_PERCENT
        return when {
            raw <= 70 -> 70
            raw <= 85 -> 85
            else -> TRIM_DEFAULT_PERCENT
        }
    }

    fun setChannelVolumeTrimPercent(url: String, percent: Int) {
        val key = url.trim()
        if (key.isEmpty()) return
        val normalized = when {
            percent <= 70 -> 70
            percent <= 85 -> 85
            else -> TRIM_DEFAULT_PERCENT
        }
        val map = readIntMap(KEY_CHANNEL_VOLUME_TRIM_MAP)
        if (normalized == TRIM_DEFAULT_PERCENT) {
            map.remove(key)
        } else {
            map[key] = normalized
        }
        writeIntMap(KEY_CHANNEL_VOLUME_TRIM_MAP, map)
    }

    fun getNightDimmerPercent(): Int = prefs.getInt(KEY_NIGHT_DIMMER_PERCENT, 0)

    fun setNightDimmerPercent(percent: Int) {
        prefs.edit().putInt(KEY_NIGHT_DIMMER_PERCENT, percent.coerceIn(0, 60)).apply()
    }

    fun isLargeTextEnabled(): Boolean = prefs.getBoolean(KEY_LARGE_TEXT_ENABLED, false)

    fun setLargeTextEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LARGE_TEXT_ENABLED, enabled).apply()
    }

    fun isStatsEnabled(): Boolean = prefs.getBoolean(KEY_STATS_ENABLED, false)

    fun setStatsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STATS_ENABLED, enabled).apply()
    }

    fun isWebRemoteEnabled(): Boolean = prefs.getBoolean(KEY_WEB_REMOTE_ENABLED, true)

    fun setWebRemoteEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WEB_REMOTE_ENABLED, enabled).apply()
    }

    fun isIntroEnabled(): Boolean = prefs.getBoolean(KEY_INTRO_ENABLED, true)

    fun setIntroEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INTRO_ENABLED, enabled).apply()
    }

    fun isLaunchOnBootEnabled(): Boolean = prefs.getBoolean(KEY_LAUNCH_ON_BOOT, false)

    fun setLaunchOnBootEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LAUNCH_ON_BOOT, enabled).apply()
    }

    fun getCustomM3uUrls(): List<String> = readOrderedStringList(KEY_CUSTOM_M3U_URLS)

    fun addCustomM3uUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val list = readOrderedStringList(KEY_CUSTOM_M3U_URLS).toMutableList()
        if (list.contains(trimmed)) return false
        list.add(trimmed)
        writeOrderedStringList(KEY_CUSTOM_M3U_URLS, list)
        return true
    }

    fun removeCustomM3uUrl(url: String) {
        val list = readOrderedStringList(KEY_CUSTOM_M3U_URLS).toMutableList()
        if (list.remove(url)) {
            writeOrderedStringList(KEY_CUSTOM_M3U_URLS, list)
        }
    }

    fun getCustomChannels(): List<Channel> {
        val raw = prefs.getString(KEY_CUSTOM_CHANNELS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = ArrayList<Channel>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                val url = obj.optString("url", "").trim()
                if (name.isEmpty() || url.isEmpty()) continue
                val category = obj.optString("category", "").trim().ifEmpty { "ქართული" }
                val referer = obj.optString("referer", "").trim().ifEmpty { null }
                val userAgent = obj.optString("userAgent", "").trim().ifEmpty { null }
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
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addCustomChannel(channel: Channel): Boolean {
        val trimmedUrl = channel.url.trim()
        val trimmedName = channel.name.trim()
        if (trimmedUrl.isEmpty() || trimmedName.isEmpty()) return false
        val list = getCustomChannels().toMutableList()
        list.removeAll { it.url == trimmedUrl }
        list.add(
            channel.copy(
                name = trimmedName,
                category = channel.category.trim().ifEmpty { "ქართული" },
                url = trimmedUrl
            )
        )
        val arr = JSONArray()
        for (ch in list) {
            val obj = JSONObject()
            obj.put("name", ch.name)
            obj.put("category", ch.category)
            obj.put("url", ch.url)
            if (!ch.referer.isNullOrBlank()) obj.put("referer", ch.referer)
            if (!ch.userAgent.isNullOrBlank()) obj.put("userAgent", ch.userAgent)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_CUSTOM_CHANNELS, arr.toString()).apply()
        return true
    }

    private fun readOrderedStringList(key: String): List<String> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty()) result.add(item)
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeOrderedStringList(key: String, values: List<String>) {
        val arr = JSONArray()
        for (v in values) {
            arr.put(v)
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun readIntMap(key: String): LinkedHashMap<String, Int> {
        val result = LinkedHashMap<String, Int>()
        val raw = prefs.getString(key, null) ?: return result
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                result[k] = obj.optInt(k, 0)
            }
        } catch (_: Exception) {
            // Return empty on corrupt prefs
        }
        return result
    }

    private fun writeIntMap(key: String, map: LinkedHashMap<String, Int>) {
        while (map.size > MAX_PER_CHANNEL_AUDIO_ENTRIES) {
            val oldestKey = map.keys.firstOrNull() ?: break
            map.remove(oldestKey)
        }
        val obj = JSONObject()
        for ((k, v) in map) {
            obj.put(k, v)
        }
        prefs.edit().putString(key, obj.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "mytv_preferences"
        private const val KEY_LAST_CHANNEL_URL = "last_channel_url"
        private const val KEY_FAVORITE_URLS = "favorite_channel_urls"
        private const val KEY_RECENT_URLS = "recent_channel_urls"
        private const val KEY_HIDDEN_URLS = "hidden_channel_urls"
        private const val KEY_HIDDEN_CATEGORIES = "hidden_categories"
        private const val KEY_ASPECT_RATIO_MODE = "aspect_ratio_mode"
        private const val KEY_MAX_VIDEO_HEIGHT = "max_video_height"
        private const val KEY_BUFFER_MODE = "buffer_mode"
        private const val KEY_AUDIO_BOOST_DB = "audio_boost_db"
        private const val KEY_CHANNEL_AUDIO_BOOST_MAP = "channel_audio_boost_map"
        private const val KEY_CHANNEL_VOLUME_TRIM_MAP = "channel_volume_trim_map"
        private const val KEY_NIGHT_DIMMER_PERCENT = "night_dimmer_percent"
        private const val KEY_LARGE_TEXT_ENABLED = "large_text_enabled"
        private const val KEY_STATS_ENABLED = "stats_enabled"
        private const val KEY_WEB_REMOTE_ENABLED = "web_remote_enabled"
        private const val KEY_INTRO_ENABLED = "intro_enabled"
        private const val KEY_LAUNCH_ON_BOOT = "launch_on_boot"
        private const val KEY_CUSTOM_M3U_URLS = "custom_m3u_urls"
        private const val KEY_CUSTOM_CHANNELS = "custom_channels"

        const val MAX_RECENT_CHANNELS = 8
        private const val MAX_PER_CHANNEL_AUDIO_ENTRIES = 200
        const val TRIM_DEFAULT_PERCENT = 100

        const val ASPECT_FIT = 0
        const val ASPECT_FILL = 1
        const val ASPECT_ZOOM = 2
        const val ASPECT_16_9 = 3

        const val QUALITY_AUTO = 0

        const val BUFFER_FAST = 0
        const val BUFFER_STABLE = 1
    }
}
