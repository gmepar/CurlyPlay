package io.github.gmepar.curlyplay.player

import android.os.Handler
import io.github.gmepar.curlyplay.model.Channel

/**
 * Smart Live Failover controller: monitors playback errors and unexpected > 12s buffering stalls
 * on channels that define distinct backupUrls, automatically switching to the next backup URL
 * (at most 1 failover pass per channel session, never reloading the same URL into a loop) and
 * resetting cleanly on explicit channel changes.
 */
class FailoverManager(
    private val mainHandler: Handler,
    private val onSwitchToBackupUrl: (channel: Channel, urlIndex: Int, url: String) -> Unit,
    private val onNoBackupAvailable: () -> Unit
) {

    private var activeChannel: Channel? = null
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

    val isUsingBackup: Boolean
        get() = backupActive

    fun resetForChannel(channel: Channel) {
        cancelBufferingMonitor()
        activeChannel = channel
        currentUrlIndex = 0
        failoverAttempts = 0
        backupActive = false
    }

    fun clear() {
        cancelBufferingMonitor()
        activeChannel = null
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
     * Attempts immediate silent failover to the next backupUrl on playback error.
     * Returns true if a backup URL switch was initiated, false if no more backups remain.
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
        val urls = ch.allStreamUrls().distinct()
        if (urls.size <= 1) return false
        val maxAttempts = (urls.size - 1).coerceAtMost(MAX_ATTEMPTS_PER_SESSION)
        if (failoverAttempts >= maxAttempts) return false
        val nextIndex = currentUrlIndex + 1
        if (nextIndex >= urls.size) return false
        val nextUrl = urls[nextIndex]
        if (nextUrl == urls[currentUrlIndex]) return false

        currentUrlIndex = nextIndex
        failoverAttempts++
        backupActive = currentUrlIndex > 0
        onSwitchToBackupUrl(ch, currentUrlIndex, nextUrl)
        return true
    }

    private fun hasMoreBackups(channel: Channel): Boolean {
        val urls = channel.allStreamUrls().distinct()
        val maxAttempts = (urls.size - 1).coerceAtMost(MAX_ATTEMPTS_PER_SESSION)
        return urls.size > 1 &&
            failoverAttempts < maxAttempts &&
            currentUrlIndex + 1 < urls.size
    }

    companion object {
        private const val BUFFERING_STALL_THRESHOLD_MS = 12_000L
        private const val MAX_ATTEMPTS_PER_SESSION = 3
    }
}
