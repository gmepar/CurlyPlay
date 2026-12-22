package io.github.gmepar.curlyplay.ui

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import io.github.gmepar.curlyplay.BuildConfig
import io.github.gmepar.curlyplay.R
import io.github.gmepar.curlyplay.data.PreferencesManager
import io.github.gmepar.curlyplay.data.UpdateManager
import io.github.gmepar.curlyplay.model.AppUpdateInfo
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ExecutorService

/**
 * Owns the end-to-end in-app update lifecycle: manifest checking, post-splash deferred update
 * banner presentation & D-pad focus routing, verified APK download/install via [UpdateManager],
 * AOSP 9 installer bounce-back recovery in [handlePendingResumeIfNeeded], and Downloads export.
 */
class UpdateFlowController(
    private val appContext: Context,
    private val mainHandler: Handler,
    private val backgroundExecutor: ExecutorService,
    private val updateManager: UpdateManager,
    private val preferencesManager: PreferencesManager,
    private val layoutUpdateBanner: LinearLayout,
    private val tvUpdateBannerText: TextView,
    private val btnUpdateBannerNow: TextView,
    private val btnUpdateBannerLater: TextView,
    private val host: Host
) {

    interface Host {
        fun isActivityAlive(): Boolean
        fun getActivity(): Activity
        fun getCurrentAccentColor(): Int
        fun getCurrentFocusView(): View?
        fun isSplashOrIntroVisible(): Boolean
        fun isAmbientMode(): Boolean
        fun canFocusUpdateBanner(): Boolean
        fun isBlockedFromDeferredBanner(): Boolean
        fun getBannerAutoHideMs(): Long
        fun showBannerMessage(message: String, isError: Boolean, autoHideMs: Long?)
        fun refreshSettingsHubIfOpen()
        fun requestStoragePermissionAndRun(action: () -> Unit)
    }

    @Volatile
    var latestAvailableUpdate: AppUpdateInfo? = null
        private set

    private var pendingDeferredUpdateBanner: AppUpdateInfo? = null

    @Volatile
    var updateDownloadState: String = "idle"
        private set

    @Volatile
    var updateDownloadProgress: Int = 0
        private set

    private var pendingUpdateApkFile: File? = null
    private var pendingInstallLaunchedAtMs: Long = 0L
    private var awaitingInstallPermissionReturn: Boolean = false

    private val hideUpdateBannerRunnable = Runnable {
        if (host.isActivityAlive()) {
            hideUpdateBanner()
        }
    }

    fun bindBannerViews() {
        TvFocusAnimator.attach(btnUpdateBannerNow, scale = 1.0f)
        TvFocusAnimator.attach(btnUpdateBannerLater, scale = 1.0f)

        btnUpdateBannerNow.setOnClickListener {
            val info = latestAvailableUpdate ?: return@setOnClickListener
            hideUpdateBanner()
            openUpdateDialogFor(info, autoStartDownload = true)
        }

        btnUpdateBannerLater.setOnClickListener {
            latestAvailableUpdate?.let { info ->
                preferencesManager.setDismissedUpdateVersionCode(info.versionCode)
            }
            hideUpdateBanner()
        }
    }

    fun isBannerViewVisible(): Boolean = layoutUpdateBanner.visibility == View.VISIBLE

    fun isBannerVisible(): Boolean =
        layoutUpdateBanner.visibility == View.VISIBLE && !host.isSplashOrIntroVisible()

    fun showUpdateBanner(updateInfo: AppUpdateInfo) {
        if (!host.isActivityAlive() || host.isAmbientMode()) return
        if (host.isSplashOrIntroVisible()) {
            pendingDeferredUpdateBanner = updateInfo
            return
        }
        pendingDeferredUpdateBanner = null
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
        tvUpdateBannerText.text = appContext.getString(R.string.update_banner_text, updateInfo.versionName)
        layoutUpdateBanner.animate().cancel()
        val density = appContext.resources.displayMetrics.density
        layoutUpdateBanner.alpha = 0f
        layoutUpdateBanner.translationY = -14f * density
        layoutUpdateBanner.visibility = View.VISIBLE
        layoutUpdateBanner.bringToFront()
        layoutUpdateBanner.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(240L)
            .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
            .setListener(null)
            .start()
        btnUpdateBannerNow.post {
            if (host.isActivityAlive() &&
                layoutUpdateBanner.visibility == View.VISIBLE &&
                host.canFocusUpdateBanner()
            ) {
                btnUpdateBannerNow.requestFocus()
            }
        }
        mainHandler.postDelayed(hideUpdateBannerRunnable, BANNER_AUTO_HIDE_MS)
    }

    fun flushDeferredUpdateBannerIfReady() {
        val deferred = pendingDeferredUpdateBanner ?: return
        if (!host.isActivityAlive() || host.isSplashOrIntroVisible()) return
        pendingDeferredUpdateBanner = null
        mainHandler.postDelayed({
            if (host.isActivityAlive() &&
                !host.isBlockedFromDeferredBanner() &&
                preferencesManager.getDismissedUpdateVersionCode() != deferred.versionCode
            ) {
                showUpdateBanner(deferred)
            }
        }, DEFERRED_BANNER_DELAY_MS)
    }

    fun moveBannerFocus(delta: Int) {
        if (layoutUpdateBanner.visibility != View.VISIBLE) return
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
        mainHandler.postDelayed(hideUpdateBannerRunnable, BANNER_AUTO_HIDE_MS)
        val focused = host.getCurrentFocusView()
        val target = when {
            focused === btnUpdateBannerNow -> if (delta > 0) btnUpdateBannerLater else btnUpdateBannerNow
            focused === btnUpdateBannerLater -> if (delta < 0) btnUpdateBannerNow else btnUpdateBannerLater
            else -> btnUpdateBannerNow
        }
        target.requestFocus()
    }

    fun activateBannerFocused() {
        if (layoutUpdateBanner.visibility != View.VISIBLE) return
        val target = if (host.getCurrentFocusView() === btnUpdateBannerLater) btnUpdateBannerLater else btnUpdateBannerNow
        target.performClick()
    }

    fun hideUpdateBanner() {
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
        layoutUpdateBanner.animate().cancel()
        if (layoutUpdateBanner.visibility != View.VISIBLE) return
        layoutUpdateBanner.animate()
            .alpha(0f)
            .setDuration(180L)
            .setListener(null)
            .withEndAction {
                layoutUpdateBanner.visibility = View.GONE
                layoutUpdateBanner.alpha = 1f
                layoutUpdateBanner.translationY = 0f
            }
            .start()
    }

    fun handlePendingResumeIfNeeded() {
        val pendingApk = pendingUpdateApkFile ?: return
        if (!pendingApk.exists()) {
            pendingUpdateApkFile = null
            pendingInstallLaunchedAtMs = 0L
            awaitingInstallPermissionReturn = false
            return
        }
        if (awaitingInstallPermissionReturn) {
            awaitingInstallPermissionReturn = false
            if (updateManager.canRequestPackageInstallsSafe()) {
                pendingUpdateApkFile = null
                pendingInstallLaunchedAtMs = 0L
                updateManager.installApk(host.getActivity(), pendingApk)
            } else {
                pendingUpdateApkFile = null
                pendingInstallLaunchedAtMs = 0L
            }
            return
        }
        if (pendingInstallLaunchedAtMs > 0L) {
            val elapsed = SystemClock.elapsedRealtime() - pendingInstallLaunchedAtMs
            pendingInstallLaunchedAtMs = 0L
            if (elapsed in 100L..6_000L &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !updateManager.canRequestPackageInstallsSafe()
            ) {
                showInstallPermissionHelper(pendingApk)
            } else if (elapsed > 6_000L) {
                pendingUpdateApkFile = null
            }
        }
    }

    fun checkAppUpdate(manual: Boolean) {
        if (manual) {
            host.showBannerMessage(
                message = appContext.getString(R.string.update_checking),
                isError = false,
                autoHideMs = host.getBannerAutoHideMs()
            )
        }

        backgroundExecutor.execute {
            val updateInfo = updateManager.checkForUpdate()
            mainHandler.post {
                if (!host.isActivityAlive()) return@post
                latestAvailableUpdate = updateInfo
                host.refreshSettingsHubIfOpen()
                if (updateInfo != null) {
                    if (manual) {
                        hideUpdateBanner()
                        openUpdateDialogFor(updateInfo, autoStartDownload = false)
                    } else if (preferencesManager.getDismissedUpdateVersionCode() != updateInfo.versionCode) {
                        showUpdateBanner(updateInfo)
                    }
                } else if (manual) {
                    host.showBannerMessage(
                        message = appContext.getString(R.string.update_up_to_date, "v${BuildConfig.VERSION_NAME}"),
                        isError = false,
                        autoHideMs = host.getBannerAutoHideMs()
                    )
                }
            }
        }
    }

    fun openUpdateDialogFor(updateInfo: AppUpdateInfo, autoStartDownload: Boolean) {
        MenuDialogs.showUpdateDialog(
            activity = host.getActivity(),
            updateInfo = updateInfo,
            updateManager = updateManager,
            executor = backgroundExecutor,
            mainHandler = mainHandler,
            accentColor = host.getCurrentAccentColor(),
            autoStartDownload = autoStartDownload,
            onInstallAttempted = { apkFile, launched ->
                onApkInstallAttempted(apkFile, launched)
            },
            onSaveToDownloadsRequested = { cachedApk, callback ->
                exportVerifiedApkAndNotify(cachedApk, onResult = callback)
            },
            onMessage = { msg, isErr ->
                host.showBannerMessage(msg, isErr, host.getBannerAutoHideMs())
            }
        )
    }

    fun startDirectUpdateDownloadAndInstall(updateInfo: AppUpdateInfo) {
        updateDownloadState = "downloading"
        updateDownloadProgress = 0
        backgroundExecutor.execute {
            val result = updateManager.downloadApk(updateInfo.apkUrl, updateInfo.sha256) { pct ->
                updateDownloadProgress = pct
            }
            mainHandler.post {
                if (!host.isActivityAlive()) return@post
                if (result.status == UpdateManager.DownloadStatus.SUCCESS && result.file != null) {
                    val launched = updateManager.installApk(
                        host.getActivity(),
                        result.file
                    ) == UpdateManager.InstallResult.LAUNCHED
                    onApkInstallAttempted(result.file, launched)
                    host.showBannerMessage(
                        message = appContext.getString(
                            if (launched) R.string.update_installer_launched else R.string.update_install_blocked
                        ),
                        isError = !launched,
                        autoHideMs = host.getBannerAutoHideMs()
                    )
                } else {
                    updateDownloadState = "error"
                    val errRes = when (result.status) {
                        UpdateManager.DownloadStatus.CHECKSUM_MISMATCH -> R.string.update_checksum_mismatch
                        UpdateManager.DownloadStatus.SIGNATURE_MISMATCH -> R.string.update_signature_mismatch
                        UpdateManager.DownloadStatus.INVALID_URL -> R.string.update_invalid_url
                        UpdateManager.DownloadStatus.INVALID_APK -> R.string.update_invalid_apk
                        else -> R.string.update_download_failed
                    }
                    host.showBannerMessage(
                        message = appContext.getString(errRes),
                        isError = true,
                        autoHideMs = host.getBannerAutoHideMs()
                    )
                }
            }
        }
    }

    fun exportVerifiedApkAndNotify(
        cachedApk: File,
        onResult: ((String, Boolean) -> Unit)? = null
    ) {
        host.requestStoragePermissionAndRun {
            backgroundExecutor.execute {
                val exported = updateManager.exportVerifiedApkToDownloads(appContext, cachedApk)
                mainHandler.post {
                    if (!host.isActivityAlive()) return@post
                    val msg = if (exported != null) {
                        appContext.getString(R.string.update_saved_to_downloads)
                    } else {
                        appContext.getString(R.string.update_save_failed)
                    }
                    val isErr = exported == null
                    if (onResult != null) {
                        onResult(msg, isErr)
                    } else {
                        host.showBannerMessage(msg, isErr, host.getBannerAutoHideMs())
                    }
                    if (exported != null) {
                        updateManager.openDownloadsViewer(host.getActivity())
                    }
                }
            }
        }
    }

    fun buildUpdateStatusJson(): JSONObject {
        val latest = latestAvailableUpdate
        return JSONObject()
            .put("ok", true)
            .put("currentVersion", BuildConfig.VERSION_NAME)
            .put("currentVersionCode", BuildConfig.VERSION_CODE)
            .put("updateAvailable", latest != null)
            .put("latestVersion", latest?.versionName ?: BuildConfig.VERSION_NAME)
            .put("latestVersionCode", latest?.versionCode ?: BuildConfig.VERSION_CODE)
            .put("notes", latest?.notes.orEmpty())
            .put("downloadState", updateDownloadState)
            .put("progress", updateDownloadProgress)
    }

    fun onTriggerAppUpdateInstall(): JSONObject {
        val latest = latestAvailableUpdate ?: return JSONObject()
            .put("ok", false)
            .put("message", appContext.getString(R.string.update_up_to_date, "v${BuildConfig.VERSION_NAME}"))
        if (updateDownloadState == "downloading") {
            return JSONObject()
                .put("ok", true)
                .put("message", appContext.getString(R.string.update_downloading, updateDownloadProgress))
        }
        startDirectUpdateDownloadAndInstall(latest)
        return JSONObject()
            .put("ok", true)
            .put("message", appContext.getString(R.string.update_downloading, 0))
    }

    fun onPause() {
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
    }

    fun onDestroy() {
        mainHandler.removeCallbacks(hideUpdateBannerRunnable)
        layoutUpdateBanner.animate().cancel()
    }

    private fun onApkInstallAttempted(apkFile: File, launched: Boolean) {
        pendingUpdateApkFile = apkFile
        if (launched) {
            pendingInstallLaunchedAtMs = SystemClock.elapsedRealtime()
            awaitingInstallPermissionReturn = false
            updateDownloadState = "launched"
            updateDownloadProgress = 100
        } else {
            pendingInstallLaunchedAtMs = 0L
            updateDownloadState = "error"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !updateManager.canRequestPackageInstallsSafe()) {
                showInstallPermissionHelper(apkFile)
            }
        }
    }

    private fun showInstallPermissionHelper(apkFile: File) {
        MenuDialogs.showInstallPermissionHelperDialog(
            activity = host.getActivity(),
            accentColor = host.getCurrentAccentColor(),
            onOpenSettings = {
                awaitingInstallPermissionReturn = true
                val opened = updateManager.openHiddenInstallSettings(host.getActivity())
                if (!opened) {
                    awaitingInstallPermissionReturn = false
                    host.showBannerMessage(
                        message = appContext.getString(R.string.update_settings_unavailable),
                        isError = true,
                        autoHideMs = host.getBannerAutoHideMs()
                    )
                }
            },
            onSaveToDownloads = if (apkFile.exists()) {
                { exportVerifiedApkAndNotify(apkFile) }
            } else {
                null
            }
        )
    }

    companion object {
        private const val BANNER_AUTO_HIDE_MS = 14_000L
        private const val DEFERRED_BANNER_DELAY_MS = 350L
    }
}
