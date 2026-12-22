package io.github.gmepar.curlyplay.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.os.Handler
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.model.Channel

/**
 * Coordinates live-TV overlay surfaces so conflicting overlays close cleanly and all animators
 * and delayed runnables are cancelled predictably in [onPause] / [onDestroy]:
 * - Quick Controls / DVR Bar (`dvrOverlay`)
 * - Unavailable-Channel Overlay (`layoutUnavailableOverlay`)
 * - Animated Offline / Reconnecting Overlay (`layoutOfflineOverlay` + `signalPulseView`)
 * - Unified open-overlay queries ([isAnyOverlayOpen], [isAnyInteractiveOverlayOpen])
 */
class OverlayCoordinator(
    private val appContext: Context,
    private val mainHandler: Handler,
    private val hasTouchscreen: Boolean,
    private val layoutOfflineOverlay: LinearLayout,
    private val signalPulseView: SignalPulseView,
    private val tvOfflineTitle: TextView,
    private val tvOfflineSubtitle: TextView,
    private val offlineShimmerTrack: View,
    private val vOfflineShimmerBeam: View,
    private val btnOfflineRetry: TextView,
    private val layoutUnavailableOverlay: LinearLayout,
    private val tvUnavailableTitle: TextView,
    private val tvUnavailableChannel: TextView,
    private val btnUnavailableNext: TextView,
    private val btnUnavailableRetry: TextView,
    private val dvrOverlay: View,
    private val bottomScrim: View,
    private val btnQuickTouchMenu: View,
    private val btnQuickRecall: View,
    private val btnDvrPlayPause: View,
    private val host: Host
) {

    interface Host {
        fun isActivityAlive(): Boolean
        fun isNetworkOffline(): Boolean
        fun checkNetworkNowAndRecoverIfOnline(): Boolean
        fun isAmbientMode(): Boolean
        fun isDrawerOpen(): Boolean
        fun isRecentStripVisible(): Boolean
        fun isTimeshiftVisible(): Boolean
        fun isAvSyncVisible(): Boolean
        fun isUpdateBannerViewVisible(): Boolean
        fun isChannelBannerVisible(): Boolean
        fun hasCurrentChannel(): Boolean
        fun isPlayerPlaying(): Boolean
        fun clearActivityFocus()
        fun closeDrawer()
        fun hideRecentStrip()
        fun hideTimeshiftOverlay()
        fun hideAvSyncOverlay()
        fun hideBannerImmediate()
        fun updateDvrUi()
        fun updateQuickChipsUi()
        fun onUnavailableNextClicked()
        fun onUnavailableRetryClicked()
    }

    var isOfflineOverlayShown: Boolean = false
        private set

    var isDvrVisible: Boolean = false
        private set

    private var isDvrOpenedByTouch: Boolean = false
    private var offlineShimmerAnimator: ObjectAnimator? = null

    private val hideOfflineRecoveredRunnable = Runnable {
        if (host.isActivityAlive()) {
            hideOfflineOverlay(immediate = false)
        }
    }

    private val resetOfflineSubtitleRunnable = Runnable {
        if (host.isActivityAlive() && isOfflineOverlayShown && host.isNetworkOffline()) {
            tvOfflineSubtitle.text = appContext.getString(R.string.offline_subtitle_reconnecting)
        }
    }

    private val hideDvrRunnable = Runnable {
        if (host.isPlayerPlaying()) {
            hideQuickControlsBar()
        }
    }

    private val dvrProgressTickRunnable = object : Runnable {
        override fun run() {
            if (isDvrVisible) {
                host.updateDvrUi()
                mainHandler.postDelayed(this, DVR_PROGRESS_TICK_MS)
            }
        }
    }

    fun bindOverlayButtons() {
        TvFocusAnimator.attach(btnOfflineRetry, scale = 1.0f)
        TvFocusAnimator.attach(btnUnavailableNext, scale = 1.0f)
        TvFocusAnimator.attach(btnUnavailableRetry, scale = 1.0f)

        btnOfflineRetry.setOnClickListener {
            mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
            val recovered = host.checkNetworkNowAndRecoverIfOnline()
            if (!recovered && isOfflineOverlayShown) {
                tvOfflineSubtitle.text = appContext.getString(R.string.offline_still_offline)
                mainHandler.postDelayed(resetOfflineSubtitleRunnable, OFFLINE_SUBTITLE_RESET_MS)
            }
        }

        btnUnavailableNext.setOnClickListener {
            hideUnavailableOverlay(immediate = true)
            host.onUnavailableNextClicked()
        }

        btnUnavailableRetry.setOnClickListener {
            hideUnavailableOverlay(immediate = true)
            host.onUnavailableRetryClicked()
        }
    }

    fun isUnavailableOverlayVisible(): Boolean = layoutUnavailableOverlay.visibility == View.VISIBLE

    /** True when any TV overlay, banner, or modal surface is visible over live video. */
    fun isAnyOverlayOpen(): Boolean =
        isAnyInteractiveOverlayOpen() || isOfflineOverlayShown || isUnavailableOverlayVisible()

    /** True when any interactive remote-navigable overlay is open (used for UI navigation audio). */
    fun isAnyInteractiveOverlayOpen(): Boolean =
        host.isDrawerOpen() ||
            isDvrVisible ||
            host.isRecentStripVisible() ||
            host.isTimeshiftVisible() ||
            host.isAvSyncVisible() ||
            host.isUpdateBannerViewVisible()

    fun closeConflictingOverlaysForQuickBar() {
        host.closeDrawer()
        host.hideRecentStrip()
        host.hideTimeshiftOverlay()
        host.hideAvSyncOverlay()
        host.hideBannerImmediate()
    }

    fun showQuickControlsBar(
        focusPlayPause: Boolean = true,
        focusQuickChips: Boolean = false,
        fromTouch: Boolean = false
    ) {
        if (!host.hasCurrentChannel()) return
        closeConflictingOverlaysForQuickBar()
        isDvrVisible = true
        isDvrOpenedByTouch = fromTouch && hasTouchscreen
        btnQuickTouchMenu.visibility = if (isDvrOpenedByTouch) View.VISIBLE else View.GONE
        btnQuickRecall.nextFocusLeftId = if (isDvrOpenedByTouch) R.id.btnQuickTouchMenu else R.id.btnQuickRecall
        TvFocusAnimator.animateGlideUpIn(dvrOverlay, bottomScrim)
        host.updateDvrUi()
        host.updateQuickChipsUi()

        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        mainHandler.postDelayed(dvrProgressTickRunnable, DVR_PROGRESS_TICK_MS)

        if (host.isPlayerPlaying()) {
            scheduleQuickControlsAutoHide()
        } else {
            cancelQuickControlsAutoHide()
        }

        if (focusQuickChips) {
            btnQuickRecall.post { btnQuickRecall.requestFocus() }
        } else if (focusPlayPause) {
            btnDvrPlayPause.post { btnDvrPlayPause.requestFocus() }
        }
    }

    fun hideQuickControlsBar() {
        if (!isDvrVisible) return
        isDvrVisible = false
        isDvrOpenedByTouch = false
        btnQuickTouchMenu.visibility = View.GONE
        btnQuickRecall.nextFocusLeftId = R.id.btnQuickRecall
        mainHandler.removeCallbacks(hideDvrRunnable)
        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        host.clearActivityFocus()
        TvFocusAnimator.animateGlideDownOut(
            view = dvrOverlay,
            scrim = bottomScrim,
            keepScrimVisible = host.isAvSyncVisible() ||
                host.isRecentStripVisible() ||
                host.isTimeshiftVisible() ||
                host.isChannelBannerVisible()
        )
    }

    fun scheduleQuickControlsAutoHide() {
        mainHandler.removeCallbacks(hideDvrRunnable)
        if (host.isPlayerPlaying()) {
            mainHandler.postDelayed(hideDvrRunnable, DVR_HIDE_DELAY_MS)
        }
    }

    fun cancelQuickControlsAutoHide() {
        mainHandler.removeCallbacks(hideDvrRunnable)
    }

    fun showOfflineOverlay() {
        if (!host.isActivityAlive()) return
        hideUnavailableOverlay(immediate = true)
        mainHandler.removeCallbacks(hideOfflineRecoveredRunnable)
        mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
        isOfflineOverlayShown = true
        tvOfflineTitle.text = appContext.getString(R.string.offline_title)
        tvOfflineTitle.setTextColor(ContextCompat.getColor(appContext, R.color.text_primary))
        tvOfflineSubtitle.text = appContext.getString(R.string.offline_subtitle_reconnecting)
        tvOfflineSubtitle.visibility = View.VISIBLE
        offlineShimmerTrack.visibility = View.VISIBLE
        btnOfflineRetry.visibility = View.VISIBLE
        signalPulseView.startOfflinePulse()

        val density = appContext.resources.displayMetrics.density
        offlineShimmerAnimator?.cancel()
        val beamW = 52f * density
        val trackW = 168f * density
        vOfflineShimmerBeam.translationX = -beamW
        offlineShimmerAnimator = ObjectAnimator.ofFloat(vOfflineShimmerBeam, View.TRANSLATION_X, -beamW, trackW).apply {
            duration = 1_300L
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            start()
        }

        layoutOfflineOverlay.animate().cancel()
        if (layoutOfflineOverlay.visibility != View.VISIBLE) {
            layoutOfflineOverlay.alpha = 0f
            layoutOfflineOverlay.translationY = 18f * density
            layoutOfflineOverlay.visibility = View.VISIBLE
            layoutOfflineOverlay.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
                .setListener(null)
                .start()
        } else {
            layoutOfflineOverlay.alpha = 1f
            layoutOfflineOverlay.translationY = 0f
        }
        if (!host.isDrawerOpen() && !MenuDialogs.hasOpenSurface(MenuDialogs.ActiveToggleSurface.SETTINGS_HUB)) {
            btnOfflineRetry.post {
                if (layoutOfflineOverlay.visibility == View.VISIBLE) {
                    btnOfflineRetry.requestFocus()
                }
            }
        }
    }

    fun showOfflineRecoveredAndHide() {
        if (!host.isActivityAlive()) return
        mainHandler.removeCallbacks(hideOfflineRecoveredRunnable)
        mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
        offlineShimmerAnimator?.cancel()
        offlineShimmerAnimator = null
        offlineShimmerTrack.visibility = View.GONE
        btnOfflineRetry.visibility = View.GONE
        tvOfflineTitle.text = appContext.getString(R.string.offline_reconnected)
        tvOfflineTitle.setTextColor(0xFF34D399.toInt())
        tvOfflineSubtitle.visibility = View.GONE
        signalPulseView.showReconnected()
        mainHandler.postDelayed(hideOfflineRecoveredRunnable, OFFLINE_RECOVERED_HIDE_MS)
    }

    fun hideOfflineOverlay(immediate: Boolean) {
        mainHandler.removeCallbacks(hideOfflineRecoveredRunnable)
        mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
        isOfflineOverlayShown = false
        offlineShimmerAnimator?.cancel()
        offlineShimmerAnimator = null
        signalPulseView.stopPulse()
        layoutOfflineOverlay.animate().cancel()
        if (immediate || layoutOfflineOverlay.visibility != View.VISIBLE) {
            layoutOfflineOverlay.visibility = View.GONE
            layoutOfflineOverlay.alpha = 1f
            layoutOfflineOverlay.translationY = 0f
            return
        }
        val density = appContext.resources.displayMetrics.density
        layoutOfflineOverlay.animate()
            .alpha(0f)
            .translationY(14f * density)
            .setDuration(220L)
            .setListener(null)
            .withEndAction {
                layoutOfflineOverlay.visibility = View.GONE
                layoutOfflineOverlay.alpha = 1f
                layoutOfflineOverlay.translationY = 0f
            }
            .start()
    }

    fun showUnavailableOverlay(channel: Channel) {
        if (!host.isActivityAlive() || isOfflineOverlayShown || host.isAmbientMode()) return
        tvUnavailableTitle.text = appContext.getString(R.string.channel_unavailable_title)
        tvUnavailableChannel.text = if (channel.number > 0) {
            "#${channel.number}  ${channel.name}"
        } else {
            channel.name
        }
        val density = appContext.resources.displayMetrics.density
        layoutUnavailableOverlay.animate().cancel()
        if (layoutUnavailableOverlay.visibility != View.VISIBLE) {
            layoutUnavailableOverlay.alpha = 0f
            layoutUnavailableOverlay.translationY = 14f * density
            layoutUnavailableOverlay.visibility = View.VISIBLE
            layoutUnavailableOverlay.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
                .setListener(null)
                .start()
        } else {
            layoutUnavailableOverlay.alpha = 1f
            layoutUnavailableOverlay.translationY = 0f
        }
        // Never steal remote focus so CH+/CH-, DPAD_UP/DOWN, OK (Drawer), and 0-9 stay 100% instant
    }

    fun hideUnavailableOverlay(immediate: Boolean) {
        layoutUnavailableOverlay.animate().cancel()
        if (immediate || layoutUnavailableOverlay.visibility != View.VISIBLE) {
            layoutUnavailableOverlay.visibility = View.GONE
            layoutUnavailableOverlay.alpha = 1f
            layoutUnavailableOverlay.translationY = 0f
            return
        }
        layoutUnavailableOverlay.animate()
            .alpha(0f)
            .setDuration(180L)
            .setListener(null)
            .withEndAction {
                layoutUnavailableOverlay.visibility = View.GONE
                layoutUnavailableOverlay.alpha = 1f
                layoutUnavailableOverlay.translationY = 0f
            }
            .start()
    }

    fun onPause() {
        mainHandler.removeCallbacks(dvrProgressTickRunnable)
        mainHandler.removeCallbacks(hideDvrRunnable)
        mainHandler.removeCallbacks(hideOfflineRecoveredRunnable)
        mainHandler.removeCallbacks(resetOfflineSubtitleRunnable)
        offlineShimmerAnimator?.cancel()
        offlineShimmerAnimator = null
        signalPulseView.stopPulse()
    }

    fun onDestroy() {
        onPause()
        layoutOfflineOverlay.animate().cancel()
        layoutUnavailableOverlay.animate().cancel()
        dvrOverlay.animate().cancel()
    }

    companion object {
        private const val DVR_HIDE_DELAY_MS = 5_000L
        private const val DVR_PROGRESS_TICK_MS = 500L
        private const val OFFLINE_RECOVERED_HIDE_MS = 1_200L
        private const val OFFLINE_SUBTITLE_RESET_MS = 1_800L
    }
}
