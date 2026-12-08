package io.github.gmepar.curlyplay.data

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import java.util.Locale

/**
 * Dynamic hardware capability & memory-tier detector for universal Android TV,
 * Google TV, Fire TV, and AOSP devices (API 24-34).
 *
 * - Low-RAM tier (<= 1.5 GB RAM or ActivityManager.isLowRamDevice): preserves tight
 *   1 GB budgets (3 MB logo cache, 128 px decode cap, 8-item RecyclerView cache, compact buffers).
 * - Standard tier (> 1.5 GB and < 3 GB RAM): scales to 8 MB logo cache, 14-item view cache,
 *   and comfortable ExoPlayer buffer headroom.
 * - High-RAM tier (>= 3 GB RAM): scales to 12 MB logo cache, 16-item view cache,
 *   and generous time-prioritized ExoPlayer headroom.
 */
data class DeviceProfile(
    val tier: Tier,
    val isLowRamDeviceFlag: Boolean,
    val totalRamMb: Int,
    val isTelevision: Boolean,
    val hasTouchscreen: Boolean,
    val density: Float,
    val densityDpi: Int
) {
    enum class Tier {
        LOW_RAM,
        STANDARD,
        HIGH_RAM
    }

    val isLowRamTier: Boolean
        get() = tier == Tier.LOW_RAM

    val supportsTouchBrightnessVolumeGestures: Boolean
        get() = hasTouchscreen && !isTelevision

    val logoCacheBytes: Int
        get() = when (tier) {
            Tier.LOW_RAM -> 3 * 1024 * 1024
            Tier.STANDARD -> 8 * 1024 * 1024
            Tier.HIGH_RAM -> 12 * 1024 * 1024
        }

    val logoDecodeMaxPx: Int
        get() = when (tier) {
            Tier.LOW_RAM -> 128
            Tier.STANDARD -> 160
            Tier.HIGH_RAM -> 192
        }

    val recyclerViewCacheSize: Int
        get() = when (tier) {
            Tier.LOW_RAM -> 8
            Tier.STANDARD -> 14
            Tier.HIGH_RAM -> 16
        }

    val targetBufferBytesUltraFast: Int
        get() = when (tier) {
            Tier.LOW_RAM -> 20 * 1024 * 1024
            Tier.STANDARD -> 28 * 1024 * 1024
            Tier.HIGH_RAM -> 32 * 1024 * 1024
        }

    val targetBufferBytesBalanced: Int
        get() = when (tier) {
            Tier.LOW_RAM -> 28 * 1024 * 1024
            Tier.STANDARD -> 38 * 1024 * 1024
            Tier.HIGH_RAM -> 44 * 1024 * 1024
        }

    val targetBufferBytesStable: Int
        get() = when (tier) {
            Tier.LOW_RAM -> 32 * 1024 * 1024
            Tier.STANDARD -> 44 * 1024 * 1024
            Tier.HIGH_RAM -> 52 * 1024 * 1024
        }

    val backBufferExtraMs: Int
        get() = when (tier) {
            Tier.LOW_RAM -> 0
            Tier.STANDARD -> 1_500
            Tier.HIGH_RAM -> 3_000
        }

    fun formattedTotalRamGb(): String {
        if (totalRamMb <= 0) return ""
        val gb = totalRamMb / 1024.0
        return String.format(Locale.US, "%.1f GB", gb)
    }

    companion object {
        private const val LOW_RAM_THRESHOLD_MB = 1536
        private const val HIGH_RAM_THRESHOLD_MB = 3072

        fun detect(context: Context): DeviceProfile {
            val appCtx = context.applicationContext
            var isLowRamFlag = false
            var totalRamMb = 0

            try {
                val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    isLowRamFlag = am.isLowRamDevice
                    val memInfo = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(memInfo)
                    if (memInfo.totalMem > 0L) {
                        totalRamMb = (memInfo.totalMem / (1024L * 1024L)).toInt()
                    }
                }
            } catch (_: Throwable) {
                // Keep safe defaults if OEM restricts ActivityManager queries
            }

            val isTv = detectTelevisionMode(appCtx)
            val hasTouch = detectTouchscreen(appCtx)
            val dm = appCtx.resources.displayMetrics
            val tier = when {
                isLowRamFlag -> Tier.LOW_RAM
                totalRamMb in 1..LOW_RAM_THRESHOLD_MB -> Tier.LOW_RAM
                totalRamMb >= HIGH_RAM_THRESHOLD_MB -> Tier.HIGH_RAM
                totalRamMb > LOW_RAM_THRESHOLD_MB -> Tier.STANDARD
                else -> Tier.LOW_RAM
            }

            return DeviceProfile(
                tier = tier,
                isLowRamDeviceFlag = isLowRamFlag,
                totalRamMb = totalRamMb,
                isTelevision = isTv,
                hasTouchscreen = hasTouch,
                density = dm.density,
                densityDpi = dm.densityDpi
            )
        }

        private fun detectTouchscreen(context: Context): Boolean {
            return try {
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
            } catch (_: Throwable) {
                false
            }
        }

        private fun detectTelevisionMode(context: Context): Boolean {
            return try {
                val uiModeMgr = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
                if (uiModeMgr?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
                    return true
                }
                val cfgMode = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
                if (cfgMode == Configuration.UI_MODE_TYPE_TELEVISION) {
                    return true
                }
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
            } catch (_: Throwable) {
                true
            }
        }
    }
}
