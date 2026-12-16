package io.github.gmepar.curlyplay.player

import android.os.Handler
import io.github.gmepar.curlyplay.model.Channel
import java.util.concurrent.ConcurrentHashMap

/**
 * 100% Automatic Zero-Touch Source Failover controller.
 *
 * - Maintains an in-memory Session Working-URL Cache (keyed by primary channel.url ->
 *   last known working stream URL for this session) so re-tuning a channel whose primary
 *   URL was down immediately starts on the working backup without waiting for a timeout.
 * - Tracks every distinct URL already tried during the current tune attempt (`triedUrls`)
 *   so each distinct URL is tried at most once per tune — a dead channel NEVER loops.
 * - Triggers silent failover on fatal playback errors or >= 10s unrecovered buffering stalls
 *   with zero manual source switcher UI.
 */
class FailoverManager(
    private val mainHandler: Handler,
    private val onSwitchToBackupUrl: (channel: Channel, urlIndex: Int, url: String) -> Unit,
    private val onNoBackupAvailable: () -> Unit
) {

    private val sessionWorkingUrlCache = ConcurrentHashMap<String, String>()
    private val sessionFailedChannels = ConcurrentHashMap.newKeySet<String>()
    private val triedUrls = LinkedHashSet<String>()

    private var activeChannel: Channel? = null
    private var activeStreamUrl: String? = null
    private var currentUrlIndex: Int = 0
    private var failoverAttempts: Int = 0
    private var backupActive: Boolean = false
    private var stallTimerArmed: Boolean = false

    private val bufferingStallRunnable = Runnable {
        stallTimerArmed = false
        triggerBackupSwitch()
    }

    val streamUrlIndex: Int
        get() = currentUrlIndex

    val currentStreamUrl: String?
        get() = activeStreamUrl

    val isUsingBackup: Boolean
        get() = backupActive

    /**
     * Resets per-tune state and resolves the best initial stream URL for [channel],
     * immediately preferring the session-cached working URL if one succeeded earlier.
     */
    fun resetForChannel(channel: Channel): String {
        cancelBufferingMonitor()
        triedUrls.clear()
        activeChannel = channel
        failoverAttempts = 0

        val distinctUrls = channel.allStreamUrls().distinct()
        val cachedWorking = sessionWorkingUrlCache[channel.url]
        val initialUrl = if (cachedWorking != null && distinctUrls.contains(cachedWorking)) {
            cachedWorking
        } else {
            distinctUrls.firstOrNull() ?: channel.url
        }

        currentUrlIndex = distinctUrls.indexOf(initialUrl).coerceAtLeast(0)
        activeStreamUrl = initialUrl
        triedUrls.add(initialUrl)
        backupActive = initialUrl != channel.url
        return initialUrl
    }

    /**
     * Records the currently playing stream URL as healthy for the rest of this app session.
     * Should be called once playback reaches STATE_READY or renders its first frame.
     */
    fun markActiveUrlWorking() {
        val ch = activeChannel ?: return
        val url = activeStreamUrl?.takeIf { it.isNotBlank() } ?: return
        sessionFailedChannels.remove(ch.url)
        if (url == ch.url) {
            sessionWorkingUrlCache.remove(ch.url)
        } else {
            sessionWorkingUrlCache[ch.url] = url
        }
    }

    /**
     * Called after >= 20s of uninterrupted smooth playback so long viewing sessions can
     * transparently recover from occasional future CDN hiccups via backup rollover again.
     */
    fun resetFailoverHistoryForSustainedPlayback() {
        val url = activeStreamUrl?.takeIf { it.isNotBlank() } ?: return
        failoverAttempts = 0
        triedUrls.clear()
        triedUrls.add(url)
    }

    fun markActiveChannelFailed() {
        val ch = activeChannel ?: return
        sessionFailedChannels.add(ch.url)
    }

    fun isChannelTemporarilyFailed(primaryUrl: String): Boolean {
        return sessionFailedChannels.contains(primaryUrl)
    }

    fun clearSessionCache() {
        sessionWorkingUrlCache.clear()
        sessionFailedChannels.clear()
    }

    fun clear() {
        cancelBufferingMonitor()
        triedUrls.clear()
        activeChannel = null
        activeStreamUrl = null
        currentUrlIndex = 0
        failoverAttempts = 0
        backupActive = false
    }

    fun onBufferingStarted(isPlayWhenReady: Boolean, isArchiveOrCast: Boolean, isUserSeeking: Boolean) {
        cancelBufferingMonitor()
        val ch = activeChannel ?: return
        if (!isPlayWhenReady || isArchiveOrCast || isUserSeeking) return
        if (!hasMoreBackups(ch)) return
        stallTimerArmed = true
        mainHandler.postDelayed(bufferingStallRunnable, BUFFERING_STALL_THRESHOLD_MS)
    }

    fun cancelBufferingMonitor() {
        if (stallTimerArmed) {
            mainHandler.removeCallbacks(bufferingStallRunnable)
            stallTimerArmed = false
        }
    }

    /**
     * Attempts immediate silent failover to the next untried distinct stream URL on playback error.
     * Returns true if a failover switch was initiated, false if every distinct URL has been tried.
     */
    fun tryImmediateFailover(): Boolean {
        cancelBufferingMonitor()
        return attemptNextBackup()
    }

    private fun triggerBackupSwitch() {
        if (!attemptNextBackup()) {
            onNoBackupAvailable()
        }
    }

    fun hasAlternateBackup(): Boolean {
        val ch = activeChannel ?: return false
        return hasMoreBackups(ch)
    }

    private fun attemptNextBackup(): Boolean {
        val ch = activeChannel ?: return false
        val failedUrl = activeStreamUrl
        if (failedUrl != null && sessionWorkingUrlCache[ch.url] == failedUrl) {
            sessionWorkingUrlCache.remove(ch.url)
        }

        val urls = ch.allStreamUrls().distinct()
        if (urls.size <= 1) return false
        val maxAttempts = (urls.size - 1).coerceAtMost(MAX_ATTEMPTS_PER_SESSION)
        if (failoverAttempts >= maxAttempts) return false

        val nextUrl = urls.firstOrNull { !triedUrls.contains(it) } ?: return false
        val nextIndex = urls.indexOf(nextUrl).coerceAtLeast(0)

        currentUrlIndex = nextIndex
        activeStreamUrl = nextUrl
        triedUrls.add(nextUrl)
        failoverAttempts++
        backupActive = nextUrl != ch.url
        onSwitchToBackupUrl(ch, currentUrlIndex, nextUrl)
        return true
    }

    private fun hasMoreBackups(channel: Channel): Boolean {
        val urls = channel.allStreamUrls().distinct()
        if (urls.size <= 1) return false
        val maxAttempts = (urls.size - 1).coerceAtMost(MAX_ATTEMPTS_PER_SESSION)
        if (failoverAttempts >= maxAttempts) return false
        return urls.any { !triedUrls.contains(it) }
    }

    companion object {
        const val BUFFERING_STALL_THRESHOLD_MS = 7_500L
        private const val MAX_ATTEMPTS_PER_SESSION = 4
    }
}
