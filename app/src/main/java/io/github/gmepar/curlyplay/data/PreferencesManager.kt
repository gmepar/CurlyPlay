package io.github.gmepar.curlyplay.data

import android.content.Context
import android.content.SharedPreferences
import io.github.gmepar.curlyplay.BuildConfig
import io.github.gmepar.curlyplay.model.Channel
import io.github.gmepar.curlyplay.model.VodProgressItem
import io.github.gmepar.curlyplay.remote.WebRemoteServer
import io.github.gmepar.curlyplay.ui.AccentTheme
import io.github.gmepar.curlyplay.ui.SurfaceTheme
import org.json.JSONArray
import org.json.JSONObject

class PreferencesManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLastChannelUrl(): String? = prefs.getString(KEY_LAST_CHANNEL_URL, null)

    fun saveLastChannelUrl(url: String) {
        prefs.edit().putString(KEY_LAST_CHANNEL_URL, url).apply()
    }

    // Favorites (set + custom ordering)
    fun getFavoriteUrls(): Set<String> {
        val stored = prefs.getStringSet(KEY_FAVORITE_URLS, null)
        return if (stored == null) emptySet() else HashSet(stored)
    }

    fun getFavoriteOrder(): List<String> = readOrderedStringList(KEY_FAVORITES_ORDER)

    fun setFavoriteOrder(urls: List<String>) {
        writeOrderedStringList(KEY_FAVORITES_ORDER, urls.distinct().take(MAX_ORDER_ENTRIES))
    }

    fun isFavorite(url: String): Boolean {
        val stored = prefs.getStringSet(KEY_FAVORITE_URLS, null)
        return stored != null && stored.contains(url)
    }

    fun toggleFavorite(url: String): Boolean {
        val updated = HashSet(prefs.getStringSet(KEY_FAVORITE_URLS, emptySet()) ?: emptySet())
        val order = readOrderedStringList(KEY_FAVORITES_ORDER).toMutableList()
        val nowFavorite = if (updated.contains(url)) {
            updated.remove(url)
            order.remove(url)
            false
        } else {
            updated.add(url)
            if (!order.contains(url)) order.add(url)
            true
        }
        prefs.edit().putStringSet(KEY_FAVORITE_URLS, updated).apply()
        writeOrderedStringList(KEY_FAVORITES_ORDER, order)
        return nowFavorite
    }

    // Channel Pinning (1-9 Quick Slots) & Custom Order
    fun getPinnedChannelUrls(): List<String> = readOrderedStringList(KEY_PINNED_URLS)

    fun setPinnedChannelUrls(urls: List<String>) {
        writeOrderedStringList(KEY_PINNED_URLS, urls.distinct().take(MAX_ORDER_ENTRIES))
    }

    fun isPinned(url: String): Boolean = getPinnedChannelUrls().contains(url)

    fun togglePinChannel(url: String): Boolean {
        val pinned = readOrderedStringList(KEY_PINNED_URLS).toMutableList()
        val nowPinned = if (pinned.contains(url)) {
            pinned.remove(url)
            false
        } else {
            pinned.add(0, url)
            true
        }
        writeOrderedStringList(KEY_PINNED_URLS, pinned.take(MAX_ORDER_ENTRIES))
        return nowPinned
    }

    fun getCustomChannelOrder(): List<String> = readOrderedStringList(KEY_CUSTOM_CHANNEL_ORDER)

    fun setCustomChannelOrder(urls: List<String>) {
        writeOrderedStringList(KEY_CUSTOM_CHANNEL_ORDER, urls.distinct().take(MAX_ORDER_ENTRIES))
    }

    fun applyChannelOrdering(channels: List<Channel>): List<Channel> {
        if (channels.size <= 1) return channels
        val pinned = getPinnedChannelUrls()
        val customOrder = getCustomChannelOrder()
        if (pinned.isEmpty() && customOrder.isEmpty()) return channels

        val byUrl = LinkedHashMap<String, Channel>(channels.size)
        for (ch in channels) {
            byUrl[ch.url] = ch
        }
        val result = ArrayList<Channel>(channels.size)
        val added = HashSet<String>(channels.size)

        for (u in pinned) {
            val ch = byUrl[u]
            if (ch != null && added.add(u)) result.add(ch)
        }
        for (u in customOrder) {
            val ch = byUrl[u]
            if (ch != null && added.add(u)) result.add(ch)
        }
        for (ch in channels) {
            if (added.add(ch.url)) result.add(ch)
        }
        return result
    }

    fun applyFavoritesOrdering(favorites: List<Channel>): List<Channel> {
        if (favorites.size <= 1) return favorites
        val favOrder = getFavoriteOrder()
        val pinned = getPinnedChannelUrls()
        if (favOrder.isEmpty() && pinned.isEmpty()) return favorites

        val byUrl = LinkedHashMap<String, Channel>(favorites.size)
        for (ch in favorites) byUrl[ch.url] = ch
        val result = ArrayList<Channel>(favorites.size)
        val added = HashSet<String>(favorites.size)

        for (u in pinned) {
            val ch = byUrl[u]
            if (ch != null && added.add(u)) result.add(ch)
        }
        for (u in favOrder) {
            val ch = byUrl[u]
            if (ch != null && added.add(u)) result.add(ch)
        }
        for (ch in favorites) {
            if (added.add(ch.url)) result.add(ch)
        }
        return result
    }

    fun getRecentChannelUrls(): List<String> = readOrderedStringList(KEY_RECENT_URLS)

    fun setRecentChannelUrls(urls: List<String>) {
        writeOrderedStringList(KEY_RECENT_URLS, urls.distinct().take(MAX_RECENT_CHANNELS))
    }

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

    // Cumulative watch time per channel URL in seconds (capped to top 60 entries)
    fun getWatchTimeSecondsMap(): LinkedHashMap<String, Long> {
        val result = LinkedHashMap<String, Long>()
        val raw = prefs.getString(KEY_WATCH_TIME_MAP, null) ?: return result
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val sec = obj.optLong(k, 0L)
                if (k.isNotEmpty() && sec > 0L) {
                    result[k] = sec
                }
            }
        } catch (_: Exception) {
            // Return empty on corrupt prefs
        }
        return result
    }

    fun addChannelWatchSeconds(url: String, deltaSeconds: Long) {
        val key = url.trim()
        if (key.isEmpty() || deltaSeconds <= 0L) return
        val map = getWatchTimeSecondsMap()
        val updated = (map[key] ?: 0L) + deltaSeconds
        map[key] = updated
        val capped = map.entries
            .sortedByDescending { it.value }
            .take(MAX_WATCH_TIME_ENTRIES)
        val obj = JSONObject()
        for ((k, v) in capped) {
            obj.put(k, v)
        }
        prefs.edit().putString(KEY_WATCH_TIME_MAP, obj.toString()).apply()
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

    fun setChannelHidden(url: String, hidden: Boolean) {
        val updated = HashSet(prefs.getStringSet(KEY_HIDDEN_URLS, emptySet()) ?: emptySet())
        if (hidden) updated.add(url) else updated.remove(url)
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

    fun setCategoryHidden(categoryName: String, hidden: Boolean) {
        val updated = HashSet(prefs.getStringSet(KEY_HIDDEN_CATEGORIES, emptySet()) ?: emptySet())
        if (hidden) updated.add(categoryName) else updated.remove(categoryName)
        prefs.edit().putStringSet(KEY_HIDDEN_CATEGORIES, updated).apply()
    }

    fun getAccentColorId(): Int = prefs.getInt(KEY_ACCENT_COLOR_ID, AccentTheme.ACCENT_WHITE)

    fun setAccentColorId(id: Int) {
        val valid = if (AccentTheme.ALL.any { it.id == id }) id else AccentTheme.ACCENT_WHITE
        prefs.edit().putInt(KEY_ACCENT_COLOR_ID, valid).apply()
    }

    // Curated Dark TV Surface Theme (Slate / OLED Black / Warm Graphite)
    fun getSurfaceThemeId(): Int {
        val raw = prefs.getInt(KEY_SURFACE_THEME_ID, SurfaceTheme.THEME_SLATE)
        return if (SurfaceTheme.ALL.any { it.id == raw }) raw else SurfaceTheme.THEME_SLATE
    }

    fun setSurfaceThemeId(id: Int) {
        val valid = if (SurfaceTheme.ALL.any { it.id == id }) id else SurfaceTheme.THEME_SLATE
        prefs.edit().putInt(KEY_SURFACE_THEME_ID, valid).apply()
    }

    // Auto-Stall Guard (ON by default — smart session-only 720p stability adaptation)
    fun isAutoStallGuardEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_STALL_GUARD, true)

    fun setAutoStallGuardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_STALL_GUARD, enabled).apply()
    }

    fun getAspectRatioMode(): Int = prefs.getInt(KEY_ASPECT_RATIO_MODE, ASPECT_FIT)

    fun setAspectRatioMode(mode: Int) {
        prefs.edit().putInt(KEY_ASPECT_RATIO_MODE, mode.coerceIn(ASPECT_FIT, ASPECT_16_9)).apply()
    }

    // Per-channel aspect ratio override keyed by channel URL (null = use global default)
    fun getChannelAspectRatioOverride(url: String?): Int? {
        val key = url?.trim()
        if (key.isNullOrEmpty()) return null
        val map = readIntMap(KEY_CHANNEL_ASPECT_RATIO_MAP)
        return map[key]?.coerceIn(ASPECT_FIT, ASPECT_16_9)
    }

    fun setChannelAspectRatioOverride(url: String, mode: Int?) {
        val key = url.trim()
        if (key.isEmpty()) return
        val map = readIntMap(KEY_CHANNEL_ASPECT_RATIO_MAP)
        if (mode == null) {
            map.remove(key)
        } else {
            map[key] = mode.coerceIn(ASPECT_FIT, ASPECT_16_9)
        }
        writeIntMap(KEY_CHANNEL_ASPECT_RATIO_MAP, map)
    }

    fun getEffectiveAspectRatioMode(url: String?): Int {
        return getChannelAspectRatioOverride(url) ?: getAspectRatioMode()
    }

    // Per-channel audio track language/label override keyed by channel URL
    fun getChannelAudioTrackKey(url: String?): String? {
        val key = url?.trim()
        if (key.isNullOrEmpty()) return null
        val map = readStringMap(KEY_CHANNEL_AUDIO_TRACK_MAP)
        return map[key]?.takeIf { it.isNotBlank() }
    }

    fun setChannelAudioTrackKey(url: String, trackKey: String?) {
        val key = url.trim()
        if (key.isEmpty()) return
        val map = readStringMap(KEY_CHANNEL_AUDIO_TRACK_MAP)
        val cleanTrack = trackKey?.trim().orEmpty()
        if (cleanTrack.isEmpty()) {
            map.remove(key)
        } else {
            map[key] = cleanTrack.take(120)
        }
        writeStringMap(KEY_CHANNEL_AUDIO_TRACK_MAP, map)
    }

    // Global preferred audio & subtitle language priority preset
    fun getPreferredLanguagePreset(): Int {
        val raw = prefs.getInt(KEY_PREFERRED_LANG_PRESET, LANG_PRESET_AUTO)
        return raw.coerceIn(LANG_PRESET_AUTO, LANG_PRESET_EN_KA_RU)
    }

    fun setPreferredLanguagePreset(preset: Int) {
        prefs.edit().putInt(
            KEY_PREFERRED_LANG_PRESET,
            preset.coerceIn(LANG_PRESET_AUTO, LANG_PRESET_EN_KA_RU)
        ).apply()
    }

    // Live health-status filter ("Working Channels Only", OFF by default)
    fun isWorkingChannelsOnlyEnabled(): Boolean =
        prefs.getBoolean(KEY_WORKING_CHANNELS_ONLY, DEFAULT_WORKING_CHANNELS_ONLY)

    fun setWorkingChannelsOnlyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WORKING_CHANNELS_ONLY, enabled).apply()
    }

    // TV Overscan / Safe Area Calibration (0%, 2%, 4%)
    fun getOverscanPercent(): Int {
        val raw = prefs.getInt(KEY_OVERSCAN_PERCENT, OVERSCAN_0)
        return when (raw) {
            OVERSCAN_2, OVERSCAN_4 -> raw
            else -> OVERSCAN_0
        }
    }

    fun setOverscanPercent(percent: Int) {
        val safe = when (percent) {
            OVERSCAN_2, OVERSCAN_4 -> percent
            else -> OVERSCAN_0
        }
        prefs.edit().putInt(KEY_OVERSCAN_PERCENT, safe).apply()
    }

    // OSD Banner Auto-Hide Duration (2s / 4s / 6s, default 4s)
    fun getOsdDurationSec(): Int {
        val raw = prefs.getInt(KEY_OSD_DURATION_SEC, OSD_DURATION_4S)
        return when (raw) {
            OSD_DURATION_2S, OSD_DURATION_6S -> raw
            else -> OSD_DURATION_4S
        }
    }

    fun getOsdDurationMs(): Long = getOsdDurationSec() * 1_000L

    fun setOsdDurationSec(seconds: Int) {
        val safe = when (seconds) {
            OSD_DURATION_2S, OSD_DURATION_6S -> seconds
            else -> OSD_DURATION_4S
        }
        prefs.edit().putInt(KEY_OSD_DURATION_SEC, safe).apply()
    }

    // Ultra-Minimal Banner Mode (hides technical pills: resolution, audio, LIVE badge)
    fun isUltraMinimalBannerEnabled(): Boolean =
        prefs.getBoolean(KEY_ULTRA_MINIMAL_BANNER, false)

    fun setUltraMinimalBannerEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ULTRA_MINIMAL_BANNER, enabled).apply()
    }

    fun getMaxVideoHeight(): Int = prefs.getInt(KEY_MAX_VIDEO_HEIGHT, QUALITY_AUTO)

    fun setMaxVideoHeight(maxHeight: Int) {
        val safe = when (maxHeight) {
            0, 360, 480, 720, 1080 -> maxHeight
            else -> QUALITY_AUTO
        }
        prefs.edit().putInt(KEY_MAX_VIDEO_HEIGHT, safe).apply()
    }

    fun getBufferMode(): Int {
        val raw = prefs.getInt(KEY_BUFFER_MODE, BUFFER_BALANCED)
        return when (raw) {
            BUFFER_ULTRA_FAST, BUFFER_BALANCED, BUFFER_STABLE -> raw
            else -> BUFFER_BALANCED
        }
    }

    fun setBufferMode(mode: Int) {
        val safe = when (mode) {
            BUFFER_ULTRA_FAST, BUFFER_BALANCED, BUFFER_STABLE -> mode
            else -> BUFFER_BALANCED
        }
        prefs.edit().putInt(KEY_BUFFER_MODE, safe).apply()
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

    // Per-channel A/V sync offset (-500ms to +500ms in 50ms steps, default 0)
    fun getChannelAvSyncOffsetMs(url: String?): Int {
        val key = url?.trim()
        if (key.isNullOrEmpty()) return 0
        val map = readIntMap(KEY_CHANNEL_AV_SYNC_MAP)
        val raw = map[key] ?: return 0
        return normalizeAvSyncOffset(raw)
    }

    fun setChannelAvSyncOffsetMs(url: String, offsetMs: Int) {
        val key = url.trim()
        if (key.isEmpty()) return
        val normalized = normalizeAvSyncOffset(offsetMs)
        val map = readIntMap(KEY_CHANNEL_AV_SYNC_MAP)
        if (normalized == 0) {
            map.remove(key)
        } else {
            map[key] = normalized
        }
        writeIntMap(KEY_CHANNEL_AV_SYNC_MAP, map)
    }

    private fun normalizeAvSyncOffset(raw: Int): Int {
        val clamped = raw.coerceIn(-500, 500)
        return (clamped / 50) * 50
    }

    // Night Audio Compressor / Clear Dialogue
    fun isNightAudioEnabled(): Boolean = prefs.getBoolean(KEY_NIGHT_AUDIO_ENABLED, false)

    fun setNightAudioEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NIGHT_AUDIO_ENABLED, enabled).apply()
    }

    // Warm Eye-Care Filter (0 = Off, 1 = Soft, 2 = Warm)
    fun getWarmFilterMode(): Int = prefs.getInt(KEY_WARM_FILTER_MODE, WARM_FILTER_OFF)

    fun setWarmFilterMode(mode: Int) {
        prefs.edit().putInt(KEY_WARM_FILTER_MODE, mode.coerceIn(WARM_FILTER_OFF, WARM_FILTER_WARM)).apply()
    }

    // Low Internet Mode — Auto-Cap 720p / 3 Mbps
    fun isLowInternetModeEnabled(): Boolean = prefs.getBoolean(KEY_LOW_INTERNET_MODE, false)

    fun setLowInternetModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOW_INTERNET_MODE, enabled).apply()
    }

    // Subtitle Style Customization
    fun getSubtitleSizeMode(): Int = prefs.getInt(KEY_SUB_SIZE_MODE, SUB_SIZE_MEDIUM)

    fun setSubtitleSizeMode(mode: Int) {
        prefs.edit().putInt(KEY_SUB_SIZE_MODE, mode.coerceIn(SUB_SIZE_SMALL, SUB_SIZE_LARGE)).apply()
    }

    fun getSubtitleColorMode(): Int = prefs.getInt(KEY_SUB_COLOR_MODE, SUB_COLOR_WHITE)

    fun setSubtitleColorMode(mode: Int) {
        prefs.edit().putInt(KEY_SUB_COLOR_MODE, mode.coerceIn(SUB_COLOR_WHITE, SUB_COLOR_YELLOW)).apply()
    }

    fun getSubtitleBgMode(): Int = prefs.getInt(KEY_SUB_BG_MODE, SUB_BG_SEMI)

    fun setSubtitleBgMode(mode: Int) {
        prefs.edit().putInt(KEY_SUB_BG_MODE, mode.coerceIn(SUB_BG_SEMI, SUB_BG_NONE)).apply()
    }

    // Remote Color Keys Remapping (Red, Green, Yellow, Blue)
    fun getColorKeyAction(colorKeyId: Int): String {
        val key = colorKeyPrefKey(colorKeyId)
        val defaultAction = defaultColorKeyAction(colorKeyId)
        val saved = prefs.getString(key, defaultAction) ?: defaultAction
        return if (ALL_COLOR_KEY_ACTIONS.contains(saved)) saved else defaultAction
    }

    fun setColorKeyAction(colorKeyId: Int, action: String) {
        val safe = if (ALL_COLOR_KEY_ACTIONS.contains(action)) action else defaultColorKeyAction(colorKeyId)
        prefs.edit().putString(colorKeyPrefKey(colorKeyId), safe).apply()
    }

    private fun colorKeyPrefKey(colorKeyId: Int): String = when (colorKeyId) {
        COLOR_KEY_RED -> KEY_COLOR_KEY_RED
        COLOR_KEY_GREEN -> KEY_COLOR_KEY_GREEN
        COLOR_KEY_YELLOW -> KEY_COLOR_KEY_YELLOW
        else -> KEY_COLOR_KEY_BLUE
    }

    private fun defaultColorKeyAction(colorKeyId: Int): String = when (colorKeyId) {
        COLOR_KEY_RED -> ACTION_FAVORITES
        COLOR_KEY_GREEN -> ACTION_EPG_GRID
        COLOR_KEY_YELLOW -> ACTION_RECALL
        else -> ACTION_NIGHT_DIMMER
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

    fun isStartupChimeEnabled(): Boolean = prefs.getBoolean(KEY_STARTUP_CHIME_ENABLED, true)

    fun setStartupChimeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STARTUP_CHIME_ENABLED, enabled).apply()
    }

    fun isUiSoundsEnabled(): Boolean = prefs.getBoolean(KEY_UI_SOUNDS_ENABLED, true)

    fun setUiSoundsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_UI_SOUNDS_ENABLED, enabled).apply()
    }

    fun isSkipOfflineZappingEnabled(): Boolean = prefs.getBoolean(KEY_SKIP_OFFLINE_ZAPPING, true)

    fun setSkipOfflineZappingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SKIP_OFFLINE_ZAPPING, enabled).apply()
    }

    fun isMiniRemoteDpadZapEnabled(): Boolean = prefs.getBoolean(KEY_MINI_REMOTE_DPAD_ZAP, false)

    fun setMiniRemoteDpadZapEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MINI_REMOTE_DPAD_ZAP, enabled).apply()
    }

    fun getDismissedUpdateVersionCode(): Int = prefs.getInt(KEY_DISMISSED_UPDATE_VERSION_CODE, 0)

    fun setDismissedUpdateVersionCode(versionCode: Int) {
        prefs.edit().putInt(KEY_DISMISSED_UPDATE_VERSION_CODE, versionCode.coerceAtLeast(0)).apply()
    }

    fun getStartupChannelUrl(): String? =
        prefs.getString(KEY_STARTUP_CHANNEL_URL, null)?.trim()?.ifEmpty { null }

    fun setStartupChannelUrl(url: String?) {
        val clean = url?.trim()?.ifEmpty { null }
        prefs.edit().putString(KEY_STARTUP_CHANNEL_URL, clean).apply()
    }

    fun getIdleScreensaverMinutes(): Int {
        val v = prefs.getInt(KEY_IDLE_SCREENSAVER_MIN, SCREENSAVER_10M)
        return when (v) {
            SCREENSAVER_OFF, SCREENSAVER_5M, SCREENSAVER_10M, SCREENSAVER_15M -> v
            else -> SCREENSAVER_10M
        }
    }

    fun setIdleScreensaverMinutes(minutes: Int) {
        val safe = when (minutes) {
            SCREENSAVER_OFF, SCREENSAVER_5M, SCREENSAVER_10M, SCREENSAVER_15M -> minutes
            else -> SCREENSAVER_10M
        }
        prefs.edit().putInt(KEY_IDLE_SCREENSAVER_MIN, safe).apply()
    }

    fun restoreAllHidden() {
        prefs.edit()
            .putStringSet(KEY_HIDDEN_URLS, emptySet())
            .putStringSet(KEY_HIDDEN_CATEGORIES, emptySet())
            .apply()
    }

    fun getCustomM3uUrls(): List<String> = readOrderedStringList(KEY_CUSTOM_M3U_URLS)

    fun getPlaylistProfilesJson(): String? = prefs.getString(KEY_PLAYLIST_PROFILES, null)

    fun setPlaylistProfilesJson(rawJson: String) {
        prefs.edit().putString(KEY_PLAYLIST_PROFILES, rawJson).apply()
    }

    fun getActivePlaylistProfileId(): String =
        prefs.getString(KEY_ACTIVE_PLAYLIST_PROFILE_ID, "") ?: ""

    fun setActivePlaylistProfileId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_PLAYLIST_PROFILE_ID, id).apply()
    }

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
        saveCustomChannelsList(list)
        return true
    }

    private fun saveCustomChannelsList(list: List<Channel>) {
        val arr = JSONArray()
        for (ch in list.take(MAX_ORDER_ENTRIES)) {
            val obj = JSONObject()
            obj.put("name", ch.name)
            obj.put("category", ch.category)
            obj.put("url", ch.url)
            if (!ch.referer.isNullOrBlank()) obj.put("referer", ch.referer)
            if (!ch.userAgent.isNullOrBlank()) obj.put("userAgent", ch.userAgent)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_CUSTOM_CHANNELS, arr.toString()).apply()
    }

    // VOD Continue Watching progress (newest first, capped at 30 items)
    fun getVodProgressList(): List<VodProgressItem> {
        val raw = prefs.getString(KEY_VOD_PROGRESS_LIST, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = ArrayList<VodProgressItem>(arr.length().coerceAtMost(MAX_VOD_PROGRESS_ITEMS))
            for (i in 0 until arr.length().coerceAtMost(MAX_VOD_PROGRESS_ITEMS)) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url", "").trim()
                val title = obj.optString("title", "").trim()
                val pos = obj.optLong("positionMs", 0L)
                val dur = obj.optLong("durationMs", 0L)
                val ts = obj.optLong("lastWatchedEpochMs", 0L)
                if (url.isNotEmpty() && title.isNotEmpty() && pos > 0L && dur > 0L) {
                    result.add(VodProgressItem(url, title, pos, dur, ts))
                }
            }
            result.sortByDescending { it.lastWatchedEpochMs }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun upsertVodProgress(item: VodProgressItem) {
        val list = getVodProgressList().toMutableList()
        list.removeAll { it.url == item.url }
        list.add(0, item)
        while (list.size > MAX_VOD_PROGRESS_ITEMS) {
            list.removeAt(list.lastIndex)
        }
        setVodProgressList(list)
    }

    fun removeVodProgress(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        val list = getVodProgressList().toMutableList()
        if (list.removeAll { it.url == clean }) {
            setVodProgressList(list)
        }
    }

    fun setVodProgressList(items: List<VodProgressItem>) {
        val capped = items
            .sortedByDescending { it.lastWatchedEpochMs }
            .distinctBy { it.url }
            .take(MAX_VOD_PROGRESS_ITEMS)
        val arr = JSONArray()
        for (it in capped) {
            arr.put(
                JSONObject()
                    .put("url", it.url)
                    .put("title", it.title)
                    .put("positionMs", it.positionMs)
                    .put("durationMs", it.durationMs)
                    .put("lastWatchedEpochMs", it.lastWatchedEpochMs)
            )
        }
        prefs.edit().putString(KEY_VOD_PROGRESS_LIST, arr.toString()).apply()
    }

    // Full Settings & Favorites Backup v2 (NEVER includes session tokens or PINs)
    fun exportBackupJson(): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", BACKUP_SCHEMA_VERSION)
        root.put("app", "CurlyPlay")
        root.put("appVersion", BuildConfig.VERSION_NAME)

        root.put("favorites", JSONArray(getFavoriteUrls().toList()))
        root.put("favoritesOrder", JSONArray(getFavoriteOrder()))
        root.put("pinnedUrls", JSONArray(getPinnedChannelUrls()))
        root.put("customOrder", JSONArray(getCustomChannelOrder()))
        root.put("hiddenChannels", JSONArray(getHiddenChannelUrls().toList()))
        root.put("hiddenCategories", JSONArray(getHiddenCategories().toList()))
        root.put("recentChannels", JSONArray(getRecentChannelUrls().take(MAX_RECENT_CHANNELS)))
        root.put("customM3uUrls", JSONArray(getCustomM3uUrls()))

        val customChArr = JSONArray()
        for (ch in getCustomChannels()) {
            val obj = JSONObject()
                .put("name", ch.name)
                .put("category", ch.category)
                .put("url", ch.url)
            if (!ch.referer.isNullOrBlank()) obj.put("referer", ch.referer)
            if (!ch.userAgent.isNullOrBlank()) obj.put("userAgent", ch.userAgent)
            customChArr.put(obj)
        }
        root.put("customChannels", customChArr)

        val boostMapObj = JSONObject()
        for ((k, v) in readIntMap(KEY_CHANNEL_AUDIO_BOOST_MAP)) {
            boostMapObj.put(k, v)
        }
        root.put("channelBoostOverrides", boostMapObj)

        val trimMapObj = JSONObject()
        for ((k, v) in readIntMap(KEY_CHANNEL_VOLUME_TRIM_MAP)) {
            trimMapObj.put(k, v)
        }
        root.put("channelVolumeTrims", trimMapObj)

        val avSyncMapObj = JSONObject()
        for ((k, v) in readIntMap(KEY_CHANNEL_AV_SYNC_MAP)) {
            avSyncMapObj.put(k, v)
        }
        root.put("channelAvSyncOffsets", avSyncMapObj)

        val aspectMapObj = JSONObject()
        for ((k, v) in readIntMap(KEY_CHANNEL_ASPECT_RATIO_MAP)) {
            aspectMapObj.put(k, v)
        }
        root.put("channelAspectRatioOverrides", aspectMapObj)

        val audioTrackMapObj = JSONObject()
        for ((k, v) in readStringMap(KEY_CHANNEL_AUDIO_TRACK_MAP)) {
            audioTrackMapObj.put(k, v)
        }
        root.put("channelAudioTrackOverrides", audioTrackMapObj)

        val vodArr = JSONArray()
        for (vod in getVodProgressList()) {
            vodArr.put(
                JSONObject()
                    .put("url", vod.url)
                    .put("title", vod.title)
                    .put("positionMs", vod.positionMs)
                    .put("durationMs", vod.durationMs)
                    .put("lastWatchedEpochMs", vod.lastWatchedEpochMs)
            )
        }
        root.put("vodProgress", vodArr)

        val prefsObj = JSONObject()
            .put("aspectRatioMode", getAspectRatioMode())
            .put("maxVideoHeight", getMaxVideoHeight())
            .put("bufferMode", getBufferMode())
            .put("preferredLanguagePreset", getPreferredLanguagePreset())
            .put("workingChannelsOnly", isWorkingChannelsOnlyEnabled())
            .put("overscanPercent", getOverscanPercent())
            .put("osdDurationSec", getOsdDurationSec())
            .put("ultraMinimalBanner", isUltraMinimalBannerEnabled())
            .put("surfaceThemeId", getSurfaceThemeId())
            .put("autoStallGuardEnabled", isAutoStallGuardEnabled())
            .put("audioBoostDb", getAudioBoostDb())
            .put("nightDimmerPercent", getNightDimmerPercent())
            .put("nightAudioEnabled", isNightAudioEnabled())
            .put("warmFilterMode", getWarmFilterMode())
            .put("lowInternetMode", isLowInternetModeEnabled())
            .put("subtitleSizeMode", getSubtitleSizeMode())
            .put("subtitleColorMode", getSubtitleColorMode())
            .put("subtitleBgMode", getSubtitleBgMode())
            .put("colorKeyRed", getColorKeyAction(COLOR_KEY_RED))
            .put("colorKeyGreen", getColorKeyAction(COLOR_KEY_GREEN))
            .put("colorKeyYellow", getColorKeyAction(COLOR_KEY_YELLOW))
            .put("colorKeyBlue", getColorKeyAction(COLOR_KEY_BLUE))
            .put("largeTextEnabled", isLargeTextEnabled())
            .put("accentColorId", getAccentColorId())
            .put("statsEnabled", isStatsEnabled())
            .put("introEnabled", isIntroEnabled())
            .put("launchOnBootEnabled", isLaunchOnBootEnabled())
            .put("startupChimeEnabled", isStartupChimeEnabled())
            .put("uiSoundsEnabled", isUiSoundsEnabled())
            .put("skipOfflineZapping", isSkipOfflineZappingEnabled())
            .put("miniRemoteDpadZap", isMiniRemoteDpadZapEnabled())
            .put("startupChannelUrl", getStartupChannelUrl().orEmpty())
            .put("idleScreensaverMinutes", getIdleScreensaverMinutes())
        root.put("preferences", prefsObj)
        return root
    }

    // Strict Size, Schema, Allow-Listed Keys & SSRF-Validated Restore (supports v1 & v2 backups)
    fun importBackupJsonString(rawJson: String): Boolean {
        if (!isBackupPayloadSizeValid(rawJson)) return false
        return try {
            importBackupJson(JSONObject(rawJson))
        } catch (_: Exception) {
            false
        }
    }

    fun importBackupJson(root: JSONObject): Boolean {
        if (!isBackupPayloadSizeValid(root.toString())) return false
        val topKeys = ArrayList<String>()
        val topIter = root.keys()
        while (topIter.hasNext()) {
            topKeys.add(topIter.next())
        }
        val prefKeys = ArrayList<String>()
        root.optJSONObject("preferences")?.let { p ->
            val pIter = p.keys()
            while (pIter.hasNext()) {
                prefKeys.add(pIter.next())
            }
        }
        if (!areBackupKeysAllowed(topKeys, prefKeys)) return false

        val schema = root.optInt("schemaVersion", -1)
        if (schema !in 1..BACKUP_SCHEMA_VERSION) return false
        if (root.optString("app", "") != "CurlyPlay") return false

        val favs = HashSet<String>()
        root.optJSONArray("favorites")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(MAX_ORDER_ENTRIES)) {
                val u = arr.optString(i, "").trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(u)) favs.add(u)
            }
        }

        val favOrder = ArrayList<String>()
        root.optJSONArray("favoritesOrder")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(MAX_ORDER_ENTRIES)) {
                val u = arr.optString(i, "").trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(u) && !favOrder.contains(u)) favOrder.add(u)
            }
        }

        val pinned = ArrayList<String>()
        root.optJSONArray("pinnedUrls")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(MAX_ORDER_ENTRIES)) {
                val u = arr.optString(i, "").trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(u) && !pinned.contains(u)) pinned.add(u)
            }
        }

        val customOrder = ArrayList<String>()
        root.optJSONArray("customOrder")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(MAX_ORDER_ENTRIES)) {
                val u = arr.optString(i, "").trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(u) && !customOrder.contains(u)) customOrder.add(u)
            }
        }

        val hiddenCh = HashSet<String>()
        root.optJSONArray("hiddenChannels")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(MAX_ORDER_ENTRIES)) {
                val u = arr.optString(i, "").trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(u)) hiddenCh.add(u)
            }
        }

        val hiddenCats = HashSet<String>()
        root.optJSONArray("hiddenCategories")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(64)) {
                val c = WebRemoteServer.sanitizeText(arr.optString(i, ""), 60)
                if (c.isNotEmpty()) hiddenCats.add(c)
            }
        }

        val recentChannels = ArrayList<String>()
        val hasRecentField = root.has("recentChannels")
        root.optJSONArray("recentChannels")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(MAX_RECENT_CHANNELS)) {
                val u = arr.optString(i, "").trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(u) && !recentChannels.contains(u)) {
                    recentChannels.add(u)
                }
            }
        }

        val m3uUrls = ArrayList<String>()
        root.optJSONArray("customM3uUrls")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(20)) {
                val u = arr.optString(i, "").trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(u) && !m3uUrls.contains(u)) m3uUrls.add(u)
            }
        }

        val customChannels = ArrayList<Channel>()
        root.optJSONArray("customChannels")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(MAX_ORDER_ENTRIES)) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = WebRemoteServer.sanitizeText(obj.optString("name", ""), 80)
                val cat = WebRemoteServer.sanitizeText(obj.optString("category", ""), 40).ifEmpty { "ქართული" }
                val url = obj.optString("url", "").trim()
                if (name.isEmpty() || !WebRemoteServer.isSafeExternalStreamUrl(url)) continue
                val refRaw = obj.optString("referer", "").trim()
                val ref = if (refRaw.isNotEmpty() && WebRemoteServer.isSafeExternalStreamUrl(refRaw)) refRaw else null
                val uaRaw = WebRemoteServer.sanitizeText(obj.optString("userAgent", ""), 180).ifEmpty { null }
                customChannels.add(Channel(name = name, category = cat, url = url, userAgent = uaRaw, referer = ref))
            }
        }

        val boostMap = LinkedHashMap<String, Int>()
        root.optJSONObject("channelBoostOverrides")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext() && boostMap.size < MAX_PER_CHANNEL_AUDIO_ENTRIES) {
                val k = keys.next().trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(k)) {
                    boostMap[k] = obj.optInt(k, 0).coerceIn(0, 9)
                }
            }
        }

        val trimMap = LinkedHashMap<String, Int>()
        root.optJSONObject("channelVolumeTrims")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext() && trimMap.size < MAX_PER_CHANNEL_AUDIO_ENTRIES) {
                val k = keys.next().trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(k)) {
                    val v = obj.optInt(k, TRIM_DEFAULT_PERCENT)
                    val norm = when {
                        v <= 70 -> 70
                        v <= 85 -> 85
                        else -> TRIM_DEFAULT_PERCENT
                    }
                    if (norm < TRIM_DEFAULT_PERCENT) trimMap[k] = norm
                }
            }
        }

        val avSyncMap = LinkedHashMap<String, Int>()
        root.optJSONObject("channelAvSyncOffsets")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext() && avSyncMap.size < MAX_PER_CHANNEL_AUDIO_ENTRIES) {
                val k = keys.next().trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(k)) {
                    val v = normalizeAvSyncOffset(obj.optInt(k, 0))
                    if (v != 0) avSyncMap[k] = v
                }
            }
        }

        val aspectMap = LinkedHashMap<String, Int>()
        val hasAspectMap = root.has("channelAspectRatioOverrides")
        root.optJSONObject("channelAspectRatioOverrides")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext() && aspectMap.size < MAX_PER_CHANNEL_AUDIO_ENTRIES) {
                val k = keys.next().trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(k)) {
                    aspectMap[k] = obj.optInt(k, ASPECT_FIT).coerceIn(ASPECT_FIT, ASPECT_16_9)
                }
            }
        }

        val audioTrackMap = LinkedHashMap<String, String>()
        val hasAudioTrackMap = root.has("channelAudioTrackOverrides")
        root.optJSONObject("channelAudioTrackOverrides")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext() && audioTrackMap.size < MAX_PER_CHANNEL_AUDIO_ENTRIES) {
                val k = keys.next().trim()
                if (WebRemoteServer.isSafeExternalStreamUrl(k)) {
                    val v = WebRemoteServer.sanitizeText(obj.optString(k, ""), 120)
                    if (v.isNotEmpty()) audioTrackMap[k] = v
                }
            }
        }

        val vodList = ArrayList<VodProgressItem>()
        val hasVodField = root.has("vodProgress")
        root.optJSONArray("vodProgress")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(MAX_VOD_PROGRESS_ITEMS)) {
                val obj = arr.optJSONObject(i) ?: continue
                val u = obj.optString("url", "").trim()
                val t = WebRemoteServer.sanitizeText(obj.optString("title", ""), 90)
                val pos = obj.optLong("positionMs", 0L)
                val dur = obj.optLong("durationMs", 0L)
                val ts = obj.optLong("lastWatchedEpochMs", System.currentTimeMillis())
                if (t.isNotEmpty() && WebRemoteServer.isSafeExternalStreamUrl(u) &&
                    pos > 0L && dur > 0L && pos < dur
                ) {
                    vodList.add(VodProgressItem(u, t, pos, dur, ts))
                }
            }
        }

        prefs.edit()
            .putStringSet(KEY_FAVORITE_URLS, favs)
            .putStringSet(KEY_HIDDEN_URLS, hiddenCh)
            .putStringSet(KEY_HIDDEN_CATEGORIES, hiddenCats)
            .apply()
        writeOrderedStringList(KEY_FAVORITES_ORDER, favOrder)
        writeOrderedStringList(KEY_PINNED_URLS, pinned)
        writeOrderedStringList(KEY_CUSTOM_CHANNEL_ORDER, customOrder)
        writeOrderedStringList(KEY_CUSTOM_M3U_URLS, m3uUrls)
        saveCustomChannelsList(customChannels)
        writeIntMap(KEY_CHANNEL_AUDIO_BOOST_MAP, boostMap)
        writeIntMap(KEY_CHANNEL_VOLUME_TRIM_MAP, trimMap)
        writeIntMap(KEY_CHANNEL_AV_SYNC_MAP, avSyncMap)
        if (hasAspectMap) {
            writeIntMap(KEY_CHANNEL_ASPECT_RATIO_MAP, aspectMap)
        }
        if (hasAudioTrackMap) {
            writeStringMap(KEY_CHANNEL_AUDIO_TRACK_MAP, audioTrackMap)
        }
        if (hasVodField) {
            setVodProgressList(vodList)
        }
        if (hasRecentField) {
            setRecentChannelUrls(recentChannels)
        }

        root.optJSONObject("preferences")?.let { p ->
            if (p.has("aspectRatioMode")) setAspectRatioMode(p.optInt("aspectRatioMode", ASPECT_FIT))
            if (p.has("maxVideoHeight")) setMaxVideoHeight(p.optInt("maxVideoHeight", QUALITY_AUTO))
            if (p.has("bufferMode")) setBufferMode(p.optInt("bufferMode", BUFFER_BALANCED))
            if (p.has("preferredLanguagePreset")) {
                setPreferredLanguagePreset(p.optInt("preferredLanguagePreset", LANG_PRESET_AUTO))
            }
            if (p.has("workingChannelsOnly")) {
                setWorkingChannelsOnlyEnabled(p.optBoolean("workingChannelsOnly", DEFAULT_WORKING_CHANNELS_ONLY))
            }
            if (p.has("overscanPercent")) {
                setOverscanPercent(p.optInt("overscanPercent", OVERSCAN_0))
            }
            if (p.has("osdDurationSec")) {
                setOsdDurationSec(p.optInt("osdDurationSec", OSD_DURATION_4S))
            }
            if (p.has("ultraMinimalBanner")) {
                setUltraMinimalBannerEnabled(p.optBoolean("ultraMinimalBanner", false))
            }
            if (p.has("surfaceThemeId")) {
                setSurfaceThemeId(p.optInt("surfaceThemeId", SurfaceTheme.THEME_SLATE))
            }
            if (p.has("autoStallGuardEnabled")) {
                setAutoStallGuardEnabled(p.optBoolean("autoStallGuardEnabled", true))
            }
            if (p.has("audioBoostDb")) setAudioBoostDb(p.optInt("audioBoostDb", 0))
            if (p.has("nightDimmerPercent")) setNightDimmerPercent(p.optInt("nightDimmerPercent", 0))
            if (p.has("nightAudioEnabled")) setNightAudioEnabled(p.optBoolean("nightAudioEnabled", false))
            if (p.has("warmFilterMode")) setWarmFilterMode(p.optInt("warmFilterMode", WARM_FILTER_OFF))
            if (p.has("lowInternetMode")) setLowInternetModeEnabled(p.optBoolean("lowInternetMode", false))
            if (p.has("subtitleSizeMode")) setSubtitleSizeMode(p.optInt("subtitleSizeMode", SUB_SIZE_MEDIUM))
            if (p.has("subtitleColorMode")) setSubtitleColorMode(p.optInt("subtitleColorMode", SUB_COLOR_WHITE))
            if (p.has("subtitleBgMode")) setSubtitleBgMode(p.optInt("subtitleBgMode", SUB_BG_SEMI))
            if (p.has("colorKeyRed")) setColorKeyAction(COLOR_KEY_RED, p.optString("colorKeyRed", ACTION_FAVORITES))
            if (p.has("colorKeyGreen")) setColorKeyAction(COLOR_KEY_GREEN, p.optString("colorKeyGreen", ACTION_EPG_GRID))
            if (p.has("colorKeyYellow")) setColorKeyAction(COLOR_KEY_YELLOW, p.optString("colorKeyYellow", ACTION_RECALL))
            if (p.has("colorKeyBlue")) setColorKeyAction(COLOR_KEY_BLUE, p.optString("colorKeyBlue", ACTION_NIGHT_DIMMER))
            if (p.has("largeTextEnabled")) setLargeTextEnabled(p.optBoolean("largeTextEnabled", false))
            if (p.has("accentColorId")) setAccentColorId(p.optInt("accentColorId", AccentTheme.ACCENT_WHITE))
            if (p.has("statsEnabled")) setStatsEnabled(p.optBoolean("statsEnabled", false))
            if (p.has("introEnabled")) setIntroEnabled(p.optBoolean("introEnabled", true))
            if (p.has("launchOnBootEnabled")) setLaunchOnBootEnabled(p.optBoolean("launchOnBootEnabled", false))
            if (p.has("startupChimeEnabled")) setStartupChimeEnabled(p.optBoolean("startupChimeEnabled", true))
            if (p.has("uiSoundsEnabled")) setUiSoundsEnabled(p.optBoolean("uiSoundsEnabled", true))
            if (p.has("skipOfflineZapping")) setSkipOfflineZappingEnabled(p.optBoolean("skipOfflineZapping", true))
            if (p.has("miniRemoteDpadZap")) setMiniRemoteDpadZapEnabled(p.optBoolean("miniRemoteDpadZap", false))
            if (p.has("startupChannelUrl")) {
                val u = p.optString("startupChannelUrl", "").trim()
                if (u.isEmpty()) {
                    setStartupChannelUrl(null)
                } else if (WebRemoteServer.isSafeExternalStreamUrl(u)) {
                    setStartupChannelUrl(u)
                }
            }
            if (p.has("idleScreensaverMinutes")) {
                setIdleScreensaverMinutes(p.optInt("idleScreensaverMinutes", SCREENSAVER_10M))
            }
        }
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

    private fun readStringMap(key: String): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        val raw = prefs.getString(key, null) ?: return result
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "").trim()
                if (v.isNotEmpty()) result[k] = v
            }
        } catch (_: Exception) {
            // Return empty on corrupt prefs
        }
        return result
    }

    private fun writeStringMap(key: String, map: LinkedHashMap<String, String>) {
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
        private const val BACKUP_SCHEMA_VERSION = 2

        private const val KEY_LAST_CHANNEL_URL = "last_channel_url"
        private const val KEY_FAVORITE_URLS = "favorite_channel_urls"
        private const val KEY_FAVORITES_ORDER = "favorites_order"
        private const val KEY_PINNED_URLS = "pinned_channel_urls"
        private const val KEY_CUSTOM_CHANNEL_ORDER = "custom_channel_order"
        private const val KEY_RECENT_URLS = "recent_channel_urls"
        private const val KEY_HIDDEN_URLS = "hidden_channel_urls"
        private const val KEY_HIDDEN_CATEGORIES = "hidden_categories"
        private const val KEY_ACCENT_COLOR_ID = "accent_color_id"
        private const val KEY_SURFACE_THEME_ID = "surface_theme_id"
        private const val KEY_AUTO_STALL_GUARD = "auto_stall_guard_enabled"
        private const val KEY_WATCH_TIME_MAP = "channel_watch_time_sec_map"
        private const val KEY_ASPECT_RATIO_MODE = "aspect_ratio_mode"
        private const val KEY_MAX_VIDEO_HEIGHT = "max_video_height"
        private const val KEY_BUFFER_MODE = "buffer_mode"
        private const val KEY_AUDIO_BOOST_DB = "audio_boost_db"
        private const val KEY_CHANNEL_AUDIO_BOOST_MAP = "channel_audio_boost_map"
        private const val KEY_CHANNEL_VOLUME_TRIM_MAP = "channel_volume_trim_map"
        private const val KEY_CHANNEL_AV_SYNC_MAP = "channel_av_sync_map"
        private const val KEY_CHANNEL_ASPECT_RATIO_MAP = "channel_aspect_ratio_map"
        private const val KEY_CHANNEL_AUDIO_TRACK_MAP = "channel_audio_track_map"
        private const val KEY_PREFERRED_LANG_PRESET = "preferred_lang_preset"
        const val DEFAULT_WORKING_CHANNELS_ONLY = true
        private const val KEY_WORKING_CHANNELS_ONLY = "working_channels_only"
        private const val KEY_OVERSCAN_PERCENT = "overscan_percent"
        private const val KEY_OSD_DURATION_SEC = "osd_duration_sec"
        private const val KEY_ULTRA_MINIMAL_BANNER = "ultra_minimal_banner"
        private const val KEY_NIGHT_DIMMER_PERCENT = "night_dimmer_percent"
        private const val KEY_NIGHT_AUDIO_ENABLED = "night_audio_enabled"
        private const val KEY_WARM_FILTER_MODE = "warm_filter_mode"
        private const val KEY_LOW_INTERNET_MODE = "low_internet_mode"
        private const val KEY_SUB_SIZE_MODE = "subtitle_size_mode"
        private const val KEY_SUB_COLOR_MODE = "subtitle_color_mode"
        private const val KEY_SUB_BG_MODE = "subtitle_bg_mode"
        private const val KEY_COLOR_KEY_RED = "color_key_red"
        private const val KEY_COLOR_KEY_GREEN = "color_key_green"
        private const val KEY_COLOR_KEY_YELLOW = "color_key_yellow"
        private const val KEY_COLOR_KEY_BLUE = "color_key_blue"
        private const val KEY_LARGE_TEXT_ENABLED = "large_text_enabled"
        private const val KEY_STATS_ENABLED = "stats_enabled"
        private const val KEY_WEB_REMOTE_ENABLED = "web_remote_enabled"
        private const val KEY_INTRO_ENABLED = "intro_enabled"
        private const val KEY_LAUNCH_ON_BOOT = "launch_on_boot"
        private const val KEY_STARTUP_CHIME_ENABLED = "startup_chime_enabled"
        private const val KEY_UI_SOUNDS_ENABLED = "ui_sounds_enabled"
        private const val KEY_SKIP_OFFLINE_ZAPPING = "skip_offline_zapping"
        private const val KEY_MINI_REMOTE_DPAD_ZAP = "mini_remote_dpad_zap"
        private const val KEY_DISMISSED_UPDATE_VERSION_CODE = "dismissed_update_version_code"
        private const val KEY_STARTUP_CHANNEL_URL = "startup_channel_url"
        private const val KEY_IDLE_SCREENSAVER_MIN = "idle_screensaver_minutes"
        private const val KEY_CUSTOM_M3U_URLS = "custom_m3u_urls"
        private const val KEY_PLAYLIST_PROFILES = "playlist_profiles_json"
        private const val KEY_ACTIVE_PLAYLIST_PROFILE_ID = "active_playlist_profile_id"
        private const val KEY_CUSTOM_CHANNELS = "custom_channels"
        private const val KEY_VOD_PROGRESS_LIST = "vod_progress_list"

        const val MAX_RECENT_CHANNELS = 8
        const val MAX_WATCH_TIME_ENTRIES = 60
        const val MAX_VOD_PROGRESS_ITEMS = 30
        private const val MAX_ORDER_ENTRIES = 500
        private const val MAX_PER_CHANNEL_AUDIO_ENTRIES = 200
        const val TRIM_DEFAULT_PERCENT = 100

        const val ASPECT_FIT = 0
        const val ASPECT_FILL = 1
        const val ASPECT_ZOOM = 2
        const val ASPECT_16_9 = 3

        const val QUALITY_AUTO = 0

        const val BUFFER_BALANCED = 0
        const val BUFFER_FAST = 0
        const val BUFFER_STABLE = 1
        const val BUFFER_ULTRA_FAST = 2

        const val LANG_PRESET_AUTO = 0
        const val LANG_PRESET_KA_RU_EN = 1
        const val LANG_PRESET_RU_KA_EN = 2
        const val LANG_PRESET_EN_KA_RU = 3

        const val OVERSCAN_0 = 0
        const val OVERSCAN_2 = 2
        const val OVERSCAN_4 = 4

        const val OSD_DURATION_2S = 2
        const val OSD_DURATION_4S = 4
        const val OSD_DURATION_6S = 6

        const val SCREENSAVER_OFF = 0
        const val SCREENSAVER_5M = 5
        const val SCREENSAVER_10M = 10
        const val SCREENSAVER_15M = 15

        const val WARM_FILTER_OFF = 0
        const val WARM_FILTER_SOFT = 1
        const val WARM_FILTER_WARM = 2

        const val SUB_SIZE_SMALL = 0
        const val SUB_SIZE_MEDIUM = 1
        const val SUB_SIZE_LARGE = 2

        const val SUB_COLOR_WHITE = 0
        const val SUB_COLOR_YELLOW = 1

        const val SUB_BG_SEMI = 0
        const val SUB_BG_SOLID = 1
        const val SUB_BG_NONE = 2

        const val COLOR_KEY_RED = 0
        const val COLOR_KEY_GREEN = 1
        const val COLOR_KEY_YELLOW = 2
        const val COLOR_KEY_BLUE = 3

        const val ACTION_FAVORITES = "favorites"
        const val ACTION_EPG_GRID = "epg_grid"
        const val ACTION_ON_NOW = "on_now"
        const val ACTION_RECALL = "recall"
        const val ACTION_NIGHT_DIMMER = "night_dimmer"
        const val ACTION_WARM_FILTER = "warm_filter"
        const val ACTION_NIGHT_AUDIO = "night_audio"
        const val ACTION_LOW_INTERNET = "low_internet"
        const val ACTION_AUDIO_ONLY = "audio_only"
        const val ACTION_ASPECT_RATIO = "aspect_ratio"
        const val ACTION_WEB_REMOTE = "web_remote"
        const val ACTION_DISABLED = "disabled"

        const val MAX_BACKUP_JSON_BYTES = 256 * 1024

        internal val ALLOWED_BACKUP_TOP_KEYS = setOf(
            "schemaVersion",
            "app",
            "appVersion",
            "exportedAt",
            "favorites",
            "favoritesOrder",
            "pinnedUrls",
            "customOrder",
            "hiddenChannels",
            "hiddenCategories",
            "recentChannels",
            "customM3uUrls",
            "customChannels",
            "channelBoostOverrides",
            "channelVolumeTrims",
            "channelAvSyncOffsets",
            "channelAspectRatioOverrides",
            "channelAudioTrackOverrides",
            "vodProgress",
            "preferences"
        )

        internal val ALLOWED_BACKUP_PREF_KEYS = setOf(
            "aspectRatioMode",
            "maxVideoHeight",
            "bufferMode",
            "preferredLanguagePreset",
            "workingChannelsOnly",
            "overscanPercent",
            "osdDurationSec",
            "ultraMinimalBanner",
            "surfaceThemeId",
            "autoStallGuardEnabled",
            "audioBoostDb",
            "nightDimmerPercent",
            "nightAudioEnabled",
            "warmFilterMode",
            "lowInternetMode",
            "subtitleSizeMode",
            "subtitleColorMode",
            "subtitleBgMode",
            "colorKeyRed",
            "colorKeyGreen",
            "colorKeyYellow",
            "colorKeyBlue",
            "largeTextEnabled",
            "accentColorId",
            "statsEnabled",
            "introEnabled",
            "launchOnBootEnabled",
            "startupChimeEnabled",
            "uiSoundsEnabled",
            "skipOfflineZapping",
            "miniRemoteDpadZap",
            "startupChannelUrl",
            "idleScreensaverMinutes",
            "sleepTimerMinutes"
        )

        internal fun isBackupPayloadSizeValid(rawJson: String): Boolean {
            val size = rawJson.toByteArray(Charsets.UTF_8).size
            return size in 2..MAX_BACKUP_JSON_BYTES
        }

        internal fun areBackupKeysAllowed(
            topKeys: Collection<String>,
            prefKeys: Collection<String> = emptyList()
        ): Boolean {
            if (topKeys.isEmpty()) return false
            if (topKeys.size > ALLOWED_BACKUP_TOP_KEYS.size) return false
            if (prefKeys.size > ALLOWED_BACKUP_PREF_KEYS.size) return false
            return topKeys.all { it in ALLOWED_BACKUP_TOP_KEYS } &&
                prefKeys.all { it in ALLOWED_BACKUP_PREF_KEYS }
        }

        val ALL_COLOR_KEY_ACTIONS = listOf(
            ACTION_FAVORITES,
            ACTION_EPG_GRID,
            ACTION_ON_NOW,
            ACTION_RECALL,
            ACTION_NIGHT_DIMMER,
            ACTION_WARM_FILTER,
            ACTION_NIGHT_AUDIO,
            ACTION_LOW_INTERNET,
            ACTION_AUDIO_ONLY,
            ACTION_ASPECT_RATIO,
            ACTION_WEB_REMOTE,
            ACTION_DISABLED
        )
    }
}
