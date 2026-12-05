package com.mytv.hyundai.data

import android.content.Context
import android.content.SharedPreferences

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

    companion object {
        private const val PREFS_NAME = "mytv_preferences"
        private const val KEY_LAST_CHANNEL_URL = "last_channel_url"
        private const val KEY_FAVORITE_URLS = "favorite_channel_urls"
    }
}
