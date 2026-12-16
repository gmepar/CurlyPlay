package io.github.gmepar.curlyplay.ui

import android.os.Handler
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import io.github.gmepar.curlyplay.data.PreferencesManager

class KeyInputHandler(
    private val mainHandler: Handler,
    private val tvNumberEntry: TextView,
    private val callbacks: Callbacks
) {

    interface Callbacks {
        fun isAmbientMode(): Boolean
        fun exitAmbientModeIfActive(): Boolean
        fun isAvSyncVisible(): Boolean
        fun hideAvSyncOverlay()
        fun isRecentStripVisible(): Boolean
        fun showRecentStrip(): Boolean
        fun hideRecentStrip()
        fun scheduleRecentStripAutoHide()
        fun isTimeshiftVisible(): Boolean
        fun hideTimeshiftOverlay()
        fun scheduleTimeshiftAutoHide()
        fun isSeekablePlayback(): Boolean
        fun isUpdateBannerVisible(): Boolean
        fun onUpdateBannerMoveFocus(delta: Int)
        fun onUpdateBannerActivateFocused()
        fun hideUpdateBanner()
        fun onVolumeStep(delta: Int)
        fun isDvrVisible(): Boolean
        fun isDvrBottomRowFocused(): Boolean
        fun hideDvrOverlay()
        fun scheduleDvrAutoHide()
        fun toggleInfoBanner()
        fun isDrawerOpen(): Boolean
        fun isReordering(): Boolean
        fun hasPendingZap(): Boolean
        fun cancelPendingZap()
        fun commitPendingZap()
        fun openDrawer()
        fun closeDrawer()
        fun openFavoritesDrawerOrToggle()
        fun openEpgGrid()
        fun openOnNow()
        fun openSearch()
        fun openSettings()
        fun showQuickControlsBar()
        fun onRecallPreviousChannel()
        fun onColorKeyPressed(colorKeyId: Int)
        fun onMediaPlayPause()
        fun onMediaPause()
        fun onMediaPlay()
        fun onProgressiveSeek(direction: Int, repeatCount: Int)
        fun onMoveReorderingChannel(delta: Int)
        fun onExitReorderMode(showSavedMsg: Boolean)
        fun onDrawerDpadRight(): Boolean
        fun onDrawerDpadLeft(): Boolean
        fun onDrawerDpadUp(repeatCount: Int): Boolean
        fun onDrawerDpadDown(repeatCount: Int): Boolean
        fun onDrawerPageJump(delta: Int): Boolean
        fun onSwitchChannel(delta: Int)
        fun onTuneChannelNumber(channelNumber: Int)
        fun onPromptBackExitAgain(windowMs: Long)
        fun onFinishActivity()
    }

    private val numberBuffer = StringBuilder()
    private var suppressNextKeyUpCode: Int = KeyEvent.KEYCODE_UNKNOWN
    private var lastBackPressTime: Long = 0L
    private var liveOkPressedDown: Boolean = false
    private var liveOkLongPressed: Boolean = false

    private val commitNumberRunnable = Runnable {
        commitNumberEntry()
    }

    private val liveOkLongPressRunnable = Runnable {
        if (liveOkPressedDown && !callbacks.isDrawerOpen() && !callbacks.isDvrVisible()) {
            liveOkLongPressed = true
            clearNumberEntry()
            callbacks.showQuickControlsBar()
        }
    }

    fun resetBackPressTimer() {
        lastBackPressTime = 0L
    }

    fun clearNumberEntry() {
        mainHandler.removeCallbacks(commitNumberRunnable)
        numberBuffer.clear()
        tvNumberEntry.visibility = View.GONE
    }

    fun release() {
        mainHandler.removeCallbacks(commitNumberRunnable)
        mainHandler.removeCallbacks(liveOkLongPressRunnable)
        liveOkPressedDown = false
        liveOkLongPressed = false
        numberBuffer.clear()
    }

    /**
     * Returns true if the event was consumed; false to delegate to super.dispatchKeyEvent(event).
     */
    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode

        if (event.action == KeyEvent.ACTION_UP && keyCode == suppressNextKeyUpCode) {
            suppressNextKeyUpCode = KeyEvent.KEYCODE_UNKNOWN
            return true
        }

        // Ambient / Audio-Only Mode: any D-pad, OK, or Back key wakes screen cleanly
        if (callbacks.isAmbientMode()) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
            ) {
                return false
            }
            if (event.action == KeyEvent.ACTION_DOWN) {
                suppressNextKeyUpCode = keyCode
                callbacks.exitAmbientModeIfActive()
            }
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return false
        }

        if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                handleBackAction()
            }
            return true
        }

        // Global Dedicated TV Remote Hotkeys (Guide / Settings / Search / Bookmark / DVR)
        if (!callbacks.isReordering() && event.action == KeyEvent.ACTION_DOWN) {
            when (keyCode) {
                KeyEvent.KEYCODE_GUIDE,
                KeyEvent.KEYCODE_TV_CONTENTS_MENU,
                KeyEvent.KEYCODE_TV_DATA_SERVICE -> {
                    if (event.repeatCount == 0) {
                        clearNumberEntry()
                        callbacks.closeDrawer()
                        callbacks.hideRecentStrip()
                        callbacks.hideTimeshiftOverlay()
                        callbacks.hideDvrOverlay()
                        callbacks.hideAvSyncOverlay()
                        callbacks.openEpgGrid()
                    }
                    return true
                }
                KeyEvent.KEYCODE_SETTINGS -> {
                    if (event.repeatCount == 0) {
                        clearNumberEntry()
                        callbacks.closeDrawer()
                        callbacks.hideRecentStrip()
                        callbacks.hideTimeshiftOverlay()
                        callbacks.hideDvrOverlay()
                        callbacks.hideAvSyncOverlay()
                        callbacks.openSettings()
                    }
                    return true
                }
                KeyEvent.KEYCODE_SEARCH -> {
                    if (event.repeatCount == 0) {
                        clearNumberEntry()
                        callbacks.closeDrawer()
                        callbacks.hideRecentStrip()
                        callbacks.hideTimeshiftOverlay()
                        callbacks.hideDvrOverlay()
                        callbacks.hideAvSyncOverlay()
                        callbacks.openSearch()
                    }
                    return true
                }
                KeyEvent.KEYCODE_BOOKMARK -> {
                    if (event.repeatCount == 0) {
                        clearNumberEntry()
                        callbacks.hideRecentStrip()
                        callbacks.hideTimeshiftOverlay()
                        callbacks.hideDvrOverlay()
                        callbacks.hideAvSyncOverlay()
                        callbacks.openFavoritesDrawerOrToggle()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DVR -> {
                    if (event.repeatCount == 0) {
                        clearNumberEntry()
                        callbacks.closeDrawer()
                        callbacks.hideRecentStrip()
                        callbacks.hideTimeshiftOverlay()
                        callbacks.hideDvrOverlay()
                        callbacks.hideAvSyncOverlay()
                        callbacks.openOnNow()
                    }
                    return true
                }
            }
        }

        // Global 1-Button Recall hotkeys (Last Channel / TV Input)
        if (!callbacks.isReordering() &&
            event.action == KeyEvent.ACTION_DOWN &&
            (keyCode == KeyEvent.KEYCODE_LAST_CHANNEL || keyCode == KeyEvent.KEYCODE_TV_INPUT)
        ) {
            if (event.repeatCount == 0) {
                clearNumberEntry()
                callbacks.closeDrawer()
                callbacks.hideRecentStrip()
                callbacks.hideTimeshiftOverlay()
                callbacks.hideDvrOverlay()
                callbacks.hideAvSyncOverlay()
                callbacks.onRecallPreviousChannel()
            }
            return true
        }

        // Global Customizable Remote Color Keys (Red / Green / Yellow / Blue)
        if (!callbacks.isReordering() && event.action == KeyEvent.ACTION_DOWN) {
            val colorKeyId = when (keyCode) {
                KeyEvent.KEYCODE_PROG_RED -> PreferencesManager.COLOR_KEY_RED
                KeyEvent.KEYCODE_PROG_GREEN -> PreferencesManager.COLOR_KEY_GREEN
                KeyEvent.KEYCODE_PROG_YELLOW -> PreferencesManager.COLOR_KEY_YELLOW
                KeyEvent.KEYCODE_PROG_BLUE -> PreferencesManager.COLOR_KEY_BLUE
                else -> -1
            }
            if (colorKeyId >= 0) {
                if (event.repeatCount == 0) {
                    clearNumberEntry()
                    callbacks.onColorKeyPressed(colorKeyId)
                }
                return true
            }
        }

        // Compact A/V Sync Adjuster open
        if (callbacks.isAvSyncVisible()) {
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO)
            ) {
                if (event.repeatCount == 0) {
                    TvFocusAnimator.onBackSound?.invoke()
                    callbacks.hideAvSyncOverlay()
                }
                return true
            }
            return false
        }

        // Recent Channels Quick Strip open (pressing UP again closes it cleanly)
        if (callbacks.isRecentStripVisible()) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_INFO -> {
                        if (event.repeatCount == 0) {
                            TvFocusAnimator.onBackSound?.invoke()
                            callbacks.hideRecentStrip()
                        }
                        return true
                    }
                    else -> callbacks.scheduleRecentStripAutoHide()
                }
            }
            return false
        }

        // Precision Timeshift / Catch-Up Seek OSD open
        if (callbacks.isTimeshiftVisible()) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_INFO -> {
                        if (event.repeatCount == 0) {
                            TvFocusAnimator.onBackSound?.invoke()
                            callbacks.hideTimeshiftOverlay()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        callbacks.scheduleTimeshiftAutoHide()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        callbacks.onProgressiveSeek(-1, event.repeatCount)
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        callbacks.onProgressiveSeek(1, event.repeatCount)
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (event.repeatCount == 0) callbacks.onMediaPlayPause()
                        return true
                    }
                    else -> callbacks.scheduleTimeshiftAutoHide()
                }
            }
            return false
        }

        // Global media keys operate Quick Controls + Precision Timeshift OSD
        if (!callbacks.isDrawerOpen() && event.action == KeyEvent.ACTION_DOWN) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (event.repeatCount == 0) callbacks.onMediaPlayPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (event.repeatCount == 0) callbacks.onMediaPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (event.repeatCount == 0) callbacks.onMediaPlay()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    callbacks.onProgressiveSeek(-1, event.repeatCount)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    callbacks.onProgressiveSeek(1, event.repeatCount)
                    return true
                }
            }
        }

        // Quick Controls + DVR Bar open (same-key MENU / INFO or DPAD_DOWN on bottom row closes it)
        if (callbacks.isDvrVisible()) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_INFO -> {
                        if (event.repeatCount == 0) {
                            TvFocusAnimator.onBackSound?.invoke()
                            callbacks.hideDvrOverlay()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (callbacks.isDvrBottomRowFocused()) {
                            if (event.repeatCount == 0) {
                                TvFocusAnimator.onBackSound?.invoke()
                                callbacks.hideDvrOverlay()
                            }
                            return true
                        }
                    }
                }
                callbacks.scheduleDvrAutoHide()
            }
            return false
        }

        // Floating 2-Pane Drawer open
        if (callbacks.isDrawerOpen()) {
            if (callbacks.isReordering()) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            callbacks.onMoveReorderingChannel(-1)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            callbacks.onMoveReorderingChannel(1)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (event.repeatCount == 0) {
                                suppressNextKeyUpCode = keyCode
                                callbacks.onExitReorderMode(showSavedMsg = true)
                            }
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.KEYCODE_MENU -> return true
                    }
                } else if (event.action == KeyEvent.ACTION_UP) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> return true
                    }
                }
                return false
            }

            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> return callbacks.onDrawerDpadRight()
                    KeyEvent.KEYCODE_DPAD_LEFT -> return callbacks.onDrawerDpadLeft()
                    KeyEvent.KEYCODE_DPAD_UP -> if (callbacks.onDrawerDpadUp(event.repeatCount)) return true
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (callbacks.onDrawerDpadDown(event.repeatCount)) return true
                    KeyEvent.KEYCODE_PAGE_UP,
                    KeyEvent.KEYCODE_CHANNEL_UP,
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        if (callbacks.onDrawerPageJump(-10)) return true
                    }
                    KeyEvent.KEYCODE_PAGE_DOWN,
                    KeyEvent.KEYCODE_CHANNEL_DOWN,
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        if (callbacks.onDrawerPageJump(10)) return true
                    }
                    KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_INFO -> {
                        if (event.repeatCount == 0) {
                            TvFocusAnimator.onBackSound?.invoke()
                            callbacks.closeDrawer()
                        }
                        return true
                    }
                }
            }
            return false
        }

        // High-Priority Startup Update Banner Routing (D-Pad reachable, NEVER leaks OK to Drawer)
        if (callbacks.isUpdateBannerVisible() &&
            !callbacks.isDrawerOpen() &&
            !callbacks.isDvrVisible() &&
            !callbacks.isRecentStripVisible() &&
            !callbacks.isTimeshiftVisible() &&
            !callbacks.isAvSyncVisible()
        ) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (resolveLiveKeyAction(keyCode, isSeekable = false, isUpdateBannerVisible = true)) {
                    LiveKeyAction.UPDATE_BANNER_LEFT -> {
                        if (event.repeatCount == 0) {
                            callbacks.onUpdateBannerMoveFocus(-1)
                        }
                        return true
                    }
                    LiveKeyAction.UPDATE_BANNER_RIGHT -> {
                        if (event.repeatCount == 0) {
                            callbacks.onUpdateBannerMoveFocus(1)
                        }
                        return true
                    }
                    LiveKeyAction.UPDATE_BANNER_ACTIVATE -> {
                        if (event.repeatCount == 0) {
                            suppressNextKeyUpCode = keyCode
                            callbacks.onUpdateBannerActivateFocused()
                        }
                        return true
                    }
                    LiveKeyAction.CHANNEL_UP -> {
                        callbacks.hideUpdateBanner()
                        clearNumberEntry()
                        callbacks.onSwitchChannel(1)
                        return true
                    }
                    LiveKeyAction.CHANNEL_DOWN -> {
                        callbacks.hideUpdateBanner()
                        clearNumberEntry()
                        callbacks.onSwitchChannel(-1)
                        return true
                    }
                    else -> {
                        // Allow digits / hotkeys / volume keys through cleanly
                    }
                }
            } else if (event.action == KeyEvent.ACTION_UP) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER -> return true
                }
            }
        }

        // Drawer is CLOSED — Classic TV Remote Controls (UP/DOWN = Channels, LEFT/RIGHT = Volume, OK = Drawer, Long OK/MENU = Quick Bar)
        if (event.action == KeyEvent.ACTION_UP && liveOkPressedDown &&
            (keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == KeyEvent.KEYCODE_ENTER ||
                keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
        ) {
            mainHandler.removeCallbacks(liveOkLongPressRunnable)
            val wasLong = liveOkLongPressed
            liveOkPressedDown = false
            liveOkLongPressed = false
            if (!wasLong) {
                when {
                    callbacks.hasPendingZap() -> callbacks.commitPendingZap()
                    numberBuffer.isNotEmpty() -> commitNumberEntry()
                    else -> callbacks.openDrawer()
                }
            }
            return true
        }

        if (event.action == KeyEvent.ACTION_DOWN) {
            when (resolveLiveKeyAction(keyCode, callbacks.isSeekablePlayback(), isUpdateBannerVisible = false)) {
                LiveKeyAction.CHANNEL_UP -> {
                    clearNumberEntry()
                    callbacks.onSwitchChannel(1)
                    return true
                }
                LiveKeyAction.CHANNEL_DOWN -> {
                    clearNumberEntry()
                    callbacks.onSwitchChannel(-1)
                    return true
                }
                LiveKeyAction.VOLUME_UP -> {
                    callbacks.onVolumeStep(1)
                    return true
                }
                LiveKeyAction.VOLUME_DOWN -> {
                    callbacks.onVolumeStep(-1)
                    return true
                }
                LiveKeyAction.SEEK_FORWARD -> {
                    clearNumberEntry()
                    callbacks.onProgressiveSeek(1, event.repeatCount)
                    return true
                }
                LiveKeyAction.SEEK_BACKWARD -> {
                    clearNumberEntry()
                    callbacks.onProgressiveSeek(-1, event.repeatCount)
                    return true
                }
                LiveKeyAction.OK_LIVE -> {
                    if (event.repeatCount == 0) {
                        liveOkPressedDown = true
                        liveOkLongPressed = false
                        mainHandler.removeCallbacks(liveOkLongPressRunnable)
                        mainHandler.postDelayed(liveOkLongPressRunnable, OK_LONG_PRESS_MS)
                    }
                    return true
                }
                LiveKeyAction.QUICK_BAR -> {
                    if (event.repeatCount == 0) {
                        callbacks.showQuickControlsBar()
                    }
                    return true
                }
                LiveKeyAction.INFO_BANNER -> {
                    if (event.repeatCount == 0) {
                        callbacks.toggleInfoBanner()
                    }
                    return true
                }
                else -> {
                    val digit = keyCodeToDigit(keyCode)
                    if (digit != null) {
                        if (event.repeatCount == 0) {
                            handleDigitInput(digit)
                        }
                        return true
                    }
                }
            }
        }

        return false
    }

    fun handleBackAction() {
        if (callbacks.exitAmbientModeIfActive()) return

        if (callbacks.isUpdateBannerVisible()) {
            callbacks.hideUpdateBanner()
            return
        }

        if (callbacks.isRecentStripVisible()) {
            callbacks.hideRecentStrip()
            return
        }

        if (callbacks.isTimeshiftVisible()) {
            callbacks.hideTimeshiftOverlay()
            return
        }

        if (callbacks.isAvSyncVisible()) {
            callbacks.hideAvSyncOverlay()
            return
        }

        if (callbacks.isDvrVisible()) {
            callbacks.hideDvrOverlay()
            return
        }

        if (callbacks.isDrawerOpen()) {
            if (callbacks.isReordering()) {
                callbacks.onExitReorderMode(showSavedMsg = true)
                return
            }
            callbacks.closeDrawer()
            return
        }

        if (numberBuffer.isNotEmpty()) {
            clearNumberEntry()
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressTime <= BACK_EXIT_WINDOW_MS) {
            callbacks.onFinishActivity()
        } else {
            lastBackPressTime = now
            callbacks.onPromptBackExitAgain(BACK_EXIT_WINDOW_MS)
        }
    }

    private fun keyCodeToDigit(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> 0
        KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> 1
        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> 2
        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> 3
        KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> 4
        KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> 5
        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> 6
        KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> 7
        KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> 8
        KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> 9
        else -> null
    }

    private fun handleDigitInput(digit: Int) {
        callbacks.cancelPendingZap()
        if (numberBuffer.length >= MAX_CHANNEL_DIGITS) {
            numberBuffer.clear()
        }
        numberBuffer.append(digit)
        tvNumberEntry.text = numberBuffer.toString()
        tvNumberEntry.visibility = View.VISIBLE

        mainHandler.removeCallbacks(commitNumberRunnable)
        val delayMs = if (numberBuffer.length == 1 && digit == 0) {
            SINGLE_ZERO_RECALL_MS
        } else {
            NUMBER_ENTRY_TIMEOUT_MS
        }
        mainHandler.postDelayed(commitNumberRunnable, delayMs)
    }

    private fun commitNumberEntry() {
        mainHandler.removeCallbacks(commitNumberRunnable)
        val raw = numberBuffer.toString()
        numberBuffer.clear()
        tvNumberEntry.visibility = View.GONE

        if (raw == "0") {
            callbacks.onRecallPreviousChannel()
            return
        }

        val channelNumber = raw.toIntOrNull() ?: return
        if (channelNumber < 1) return
        callbacks.onTuneChannelNumber(channelNumber)
    }

    enum class LiveKeyAction {
        NONE,
        CHANNEL_UP,
        CHANNEL_DOWN,
        VOLUME_UP,
        VOLUME_DOWN,
        SEEK_FORWARD,
        SEEK_BACKWARD,
        OK_LIVE,
        QUICK_BAR,
        INFO_BANNER,
        UPDATE_BANNER_LEFT,
        UPDATE_BANNER_RIGHT,
        UPDATE_BANNER_ACTIVATE
    }

    companion object {
        private const val BACK_EXIT_WINDOW_MS = 2_000L
        private const val NUMBER_ENTRY_TIMEOUT_MS = 1_600L
        private const val SINGLE_ZERO_RECALL_MS = 600L
        private const val OK_LONG_PRESS_MS = 500L
        private const val MAX_CHANNEL_DIGITS = 3

        internal fun resolveLiveKeyAction(
            keyCode: Int,
            isSeekable: Boolean,
            isUpdateBannerVisible: Boolean
        ): LiveKeyAction {
            if (isUpdateBannerVisible) {
                return when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> LiveKeyAction.UPDATE_BANNER_LEFT
                    KeyEvent.KEYCODE_DPAD_RIGHT -> LiveKeyAction.UPDATE_BANNER_RIGHT
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER -> LiveKeyAction.UPDATE_BANNER_ACTIVATE
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_CHANNEL_UP,
                    KeyEvent.KEYCODE_PAGE_UP -> LiveKeyAction.CHANNEL_UP
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_CHANNEL_DOWN,
                    KeyEvent.KEYCODE_PAGE_DOWN -> LiveKeyAction.CHANNEL_DOWN
                    else -> LiveKeyAction.NONE
                }
            }
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_CHANNEL_UP,
                KeyEvent.KEYCODE_PAGE_UP -> LiveKeyAction.CHANNEL_UP
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_PAGE_DOWN -> LiveKeyAction.CHANNEL_DOWN
                KeyEvent.KEYCODE_DPAD_RIGHT ->
                    if (isSeekable) LiveKeyAction.SEEK_FORWARD else LiveKeyAction.VOLUME_UP
                KeyEvent.KEYCODE_DPAD_LEFT ->
                    if (isSeekable) LiveKeyAction.SEEK_BACKWARD else LiveKeyAction.VOLUME_DOWN
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> LiveKeyAction.OK_LIVE
                KeyEvent.KEYCODE_MENU -> LiveKeyAction.QUICK_BAR
                KeyEvent.KEYCODE_INFO -> LiveKeyAction.INFO_BANNER
                else -> LiveKeyAction.NONE
            }
        }
    }
}
