package io.github.gmepar.curlyplay.data

import io.github.gmepar.curlyplay.model.Channel

/**
 * Tracks the last 8 distinct watched channels persisted in PreferencesManager,
 * updated only after a tune commits past zap debounce.
 */
class RecentChannelsManager(
    private val preferencesManager: PreferencesManager
) {

    fun recordWatched(channelUrl: String?) {
        val clean = channelUrl?.trim().orEmpty()
        if (clean.isEmpty()) return
        preferencesManager.recordRecentChannel(clean)
    }

    fun getRecentChannels(visibleChannels: List<Channel>, limit: Int = MAX_STRIP_ITEMS): List<Channel> {
        if (visibleChannels.isEmpty()) return emptyList()
        val recentUrls = preferencesManager.getRecentChannelUrls()
        if (recentUrls.isEmpty()) return emptyList()

        val byUrl = HashMap<String, Channel>(visibleChannels.size)
        for (ch in visibleChannels) {
            byUrl[ch.url] = ch
        }

        val result = ArrayList<Channel>(limit.coerceAtMost(recentUrls.size))
        for (u in recentUrls) {
            val ch = byUrl[u] ?: continue
            result.add(ch)
            if (result.size >= limit) break
        }
        return result
    }

    companion object {
        const val MAX_STRIP_ITEMS = PreferencesManager.MAX_RECENT_CHANNELS
    }
}
