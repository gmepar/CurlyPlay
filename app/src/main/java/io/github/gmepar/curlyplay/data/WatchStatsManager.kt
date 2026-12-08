package io.github.gmepar.curlyplay.data

import android.os.SystemClock
import io.github.gmepar.curlyplay.model.Channel

/**
 * Tracks cumulative local watch duration per channel URL ONLY when a continuous
 * viewing session reaches >= 5 minutes (filtering out rapid channel surfing),
 * exposing an automatic Top 15 list once at least 3 channels qualify.
 */
class WatchStatsManager(
    private val preferencesManager: PreferencesManager
) {

    private var activeUrl: String? = null
    private var sessionStartElapsedMs: Long = 0L
    private var committedInSessionSec: Long = 0L

    fun onChannelPlaying(channelUrl: String?, eligible: Boolean) {
        val clean = channelUrl?.trim()?.takeIf { it.isNotEmpty() && eligible }
        if (clean == null) {
            flushAndStop()
            return
        }
        if (clean == activeUrl && sessionStartElapsedMs > 0L) {
            flushIfQualified(keepRunning = true)
            return
        }
        flushAndStop()
        activeUrl = clean
        sessionStartElapsedMs = SystemClock.elapsedRealtime()
        committedInSessionSec = 0L
    }

    fun onPlaybackPausedOrStopped() {
        flushAndStop()
    }

    fun flushActiveSession(): Boolean {
        return flushIfQualified(keepRunning = true)
    }

    private fun flushAndStop(): Boolean {
        val changed = flushIfQualified(keepRunning = false)
        activeUrl = null
        sessionStartElapsedMs = 0L
        committedInSessionSec = 0L
        return changed
    }

    private fun flushIfQualified(keepRunning: Boolean): Boolean {
        val url = activeUrl ?: return false
        if (sessionStartElapsedMs <= 0L) return false
        val elapsedMs = (SystemClock.elapsedRealtime() - sessionStartElapsedMs).coerceAtLeast(0L)
        if (elapsedMs < MIN_QUALIFYING_SESSION_MS) {
            return false
        }
        val totalSessionSec = elapsedMs / 1_000L
        val deltaSec = totalSessionSec - committedInSessionSec
        if (deltaSec <= 0L) return false

        preferencesManager.addChannelWatchSeconds(url, deltaSec)
        committedInSessionSec = if (keepRunning) totalSessionSec else 0L
        return true
    }

    fun getTopWatchedChannels(visibleChannels: List<Channel>): List<Channel> {
        if (visibleChannels.isEmpty()) return emptyList()
        val stats = preferencesManager.getWatchTimeSecondsMap()
        if (stats.size < MIN_CHANNELS_TO_SHOW) return emptyList()

        val byUrl = HashMap<String, Channel>(visibleChannels.size)
        for (ch in visibleChannels) {
            byUrl[ch.url] = ch
        }

        val qualified = ArrayList<Pair<Channel, Long>>()
        for ((url, seconds) in stats) {
            if (seconds < MIN_QUALIFYING_SECONDS) continue
            val ch = byUrl[url] ?: continue
            qualified.add(ch to seconds)
        }
        if (qualified.size < MIN_CHANNELS_TO_SHOW) return emptyList()

        qualified.sortByDescending { it.second }
        return qualified.take(MAX_TOP_WATCHED).map { it.first }
    }

    fun shouldShowTopWatchedCategory(visibleChannels: List<Channel>): Boolean {
        return getTopWatchedChannels(visibleChannels).size >= MIN_CHANNELS_TO_SHOW
    }

    companion object {
        const val MIN_QUALIFYING_SECONDS = 5L * 60L
        private const val MIN_QUALIFYING_SESSION_MS = MIN_QUALIFYING_SECONDS * 1_000L
        const val MIN_CHANNELS_TO_SHOW = 3
        const val MAX_TOP_WATCHED = 15
    }
}
