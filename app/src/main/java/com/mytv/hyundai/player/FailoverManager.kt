package com.mytv.hyundai.player

import android.os.Handler
import com.mytv.hyundai.model.Channel

/**
 * Smart Live Failover controller: monitors playback errors and unexpected > 5s buffering stalls
 * on channels that define backupUrls, automatically switching to the next backup URL (capped per
 * channel session to prevent infinite loops) and resetting cleanly on explicit channel changes.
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

    private fun attemptNextBackup(): Boolean {
        val ch = activeChannel ?: return false
        val urls = ch.allStreamUrls()
        if (urls.size <= 1) return false
        if (failoverAttempts >= MAX_ATTEMPTS_PER_SESSION) return false
        val nextIndex = currentUrlIndex + 1
        if (nextIndex >= urls.size) return false

        currentUrlIndex = nextIndex
        failoverAttempts++
        backupActive = currentUrlIndex > 0
        onSwitchToBackupUrl(ch, currentUrlIndex, urls[currentUrlIndex])
        return true
    }

    private fun hasMoreBackups(channel: Channel): Boolean {
        val urls = channel.allStreamUrls()
        return urls.size > 1 &&
            failoverAttempts < MAX_ATTEMPTS_PER_SESSION &&
            currentUrlIndex + 1 < urls.size
    }

    companion object {
        private const val BUFFERING_STALL_THRESHOLD_MS = 5_000L
        private const val MAX_ATTEMPTS_PER_SESSION = 6
    }
}
