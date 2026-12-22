package io.github.gmepar.curlyplay.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import io.github.gmepar.curlyplay.ui.MonogramDrawable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LogoLoader(
    context: Context,
    deviceProfile: DeviceProfile? = null
) {

    private data class DeferredLogoRequest(
        val url: String,
        val cacheKey: String,
        val imageViewRef: WeakReference<ImageView>,
        val fallbackViewRef: WeakReference<View>
    )

    private val appContext = context.applicationContext
    private val maxLogoPx = deviceProfile?.logoDecodeMaxPx ?: MAX_LOGO_PX
    private val maxMemoryBytes = deviceProfile?.logoCacheBytes ?: MAX_MEMORY_BYTES
    private val cacheDir = File(appContext.cacheDir, "logos").apply {
        if (!exists()) mkdirs()
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var videoBuffering: Boolean = false
    private val deferredLock = Any()
    private val deferredRequests = ArrayDeque<DeferredLogoRequest>(MAX_DEFERRED_REQUESTS)
    private val diskTrimLock = Any()
    private val diskWriteCounter = AtomicInteger(0)

    // Bounded pool: drops oldest queued off-screen logo requests on rapid TV scrolling
    private val executor = ThreadPoolExecutor(
        2,
        3,
        15L,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(MAX_QUEUED_REQUESTS),
        ThreadPoolExecutor.DiscardOldestPolicy()
    ).apply {
        allowCoreThreadTimeOut(true)
    }

    private val memoryCache = object : LruCache<String, Bitmap>(maxMemoryBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun setVideoBuffering(buffering: Boolean) {
        val wasBuffering = videoBuffering
        videoBuffering = buffering
        if (wasBuffering && !buffering && !executor.isShutdown) {
            val toResume: List<DeferredLogoRequest> = synchronized(deferredLock) {
                if (deferredRequests.isEmpty()) {
                    emptyList()
                } else {
                    val copy = ArrayList(deferredRequests)
                    deferredRequests.clear()
                    copy
                }
            }
            for (req in toResume) {
                val iv = req.imageViewRef.get() ?: continue
                val fb = req.fallbackViewRef.get() ?: continue
                if (iv.tag != req.cacheKey || !iv.isAttachedToWindow) continue
                submitDiskOrNetworkLoad(req.url, req.cacheKey, iv, fb)
            }
        }
    }

    fun load(
        url: String?,
        imageView: ImageView,
        fallbackView: View,
        channelName: String? = null,
        accentColor: Int = 0xFFFFFFFF.toInt()
    ) {
        val trimmed = url?.trim().orEmpty()
        val explicitAsset = parseAssetLogoPath(trimmed)
        val bundledAsset = explicitAsset ?: resolveBundledGeorgianAsset(channelName)
        val hasSafeRemote = explicitAsset == null &&
            trimmed.isNotEmpty() &&
            UrlSecurityValidator.isSafeExternalPlaylistUrl(trimmed)

        val cacheKey = when {
            explicitAsset != null -> "asset://$explicitAsset"
            bundledAsset != null -> "asset://$bundledAsset"
            hasSafeRemote -> trimmed
            else -> ""
        }
        imageView.tag = cacheKey

        if (cacheKey.isEmpty()) {
            applyFallback(imageView, fallbackView, channelName, accentColor)
            return
        }

        val cached = memoryCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            imageView.setImageBitmap(cached)
            imageView.visibility = View.VISIBLE
            fallbackView.visibility = View.GONE
            return
        }

        // Bundled local asset fast-path (tiny <= 15 KB PNGs decode in ~0.5 ms offline)
        if (bundledAsset != null) {
            val assetBitmap = decodeSampledAsset(bundledAsset)
            if (assetBitmap != null && !assetBitmap.isRecycled) {
                memoryCache.put(cacheKey, assetBitmap)
                imageView.setImageBitmap(assetBitmap)
                imageView.visibility = View.VISIBLE
                fallbackView.visibility = View.GONE
                return
            }
        }

        applyFallback(imageView, fallbackView, channelName, accentColor)
        if (!hasSafeRemote || executor.isShutdown) return

        submitDiskOrNetworkLoad(trimmed, cacheKey, imageView, fallbackView)
    }

    private fun submitDiskOrNetworkLoad(
        url: String,
        cacheKey: String,
        imageView: ImageView,
        fallbackView: View
    ) {
        val ivRef = WeakReference(imageView)
        val fbRef = WeakReference(fallbackView)
        try {
            executor.execute {
                val diskBitmap = loadFromDiskOnly(url)
                val bitmap = if (diskBitmap != null) {
                    diskBitmap
                } else if (videoBuffering) {
                    // Defer remote HTTP logo fetches while ExoPlayer is buffering so video gets 100% bandwidth
                    synchronized(deferredLock) {
                        while (deferredRequests.size >= MAX_DEFERRED_REQUESTS) {
                            deferredRequests.pollFirst()
                        }
                        deferredRequests.addLast(DeferredLogoRequest(url, cacheKey, ivRef, fbRef))
                    }
                    null
                } else {
                    loadFromNetworkAndCache(url)
                }

                if (bitmap != null && !bitmap.isRecycled) {
                    memoryCache.put(cacheKey, bitmap)
                    mainHandler.post {
                        val targetIv = ivRef.get() ?: return@post
                        val targetFb = fbRef.get() ?: return@post
                        if (targetIv.tag == cacheKey &&
                            targetIv.isAttachedToWindow &&
                            !bitmap.isRecycled
                        ) {
                            targetIv.setImageBitmap(bitmap)
                            targetIv.visibility = View.VISIBLE
                            targetFb.visibility = View.GONE
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // Never throw RejectedExecutionException or OOM on rapid list scroll / teardown
        }
    }

    private fun applyFallback(
        imageView: ImageView,
        fallbackView: View,
        channelName: String?,
        accentColor: Int
    ) {
        if (!channelName.isNullOrBlank()) {
            imageView.setImageDrawable(MonogramDrawable(channelName, accentColor))
            imageView.visibility = View.VISIBLE
            fallbackView.visibility = View.GONE
        } else {
            imageView.setImageDrawable(null)
            imageView.visibility = View.GONE
            fallbackView.visibility = View.VISIBLE
        }
    }

    fun cancel(imageView: ImageView) {
        imageView.tag = null
        imageView.setImageDrawable(null)
    }

    fun evictMemoryCache(): Long {
        val beforeBytes = memoryCache.size().toLong().coerceAtLeast(0L)
        memoryCache.evictAll()
        return beforeBytes
    }

    fun clearDiskCache(): Long {
        var freed = 0L
        try {
            val files = cacheDir.listFiles() ?: return 0L
            for (file in files) {
                if (file.isFile) {
                    val len = file.length().coerceAtLeast(0L)
                    if (file.delete()) {
                        freed += len
                    }
                }
            }
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
        return freed
    }

    fun shutdown() {
        synchronized(deferredLock) {
            deferredRequests.clear()
        }
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        memoryCache.evictAll()
    }

    /**
     * Enforces a strict 25 MB LRU disk cache ceiling in `cacheDir/logos/` by deleting the
     * oldest files (ascending `lastModified`) down to 20 MB whenever the cap is exceeded.
     */
    fun trimDiskCacheIfNeeded(): Long {
        synchronized(diskTrimLock) {
            return try {
                val files = cacheDir.listFiles()?.filter { it.isFile } ?: return 0L
                var totalBytes = 0L
                for (f in files) {
                    totalBytes += f.length().coerceAtLeast(0L)
                }
                if (totalBytes <= MAX_DISK_CACHE_BYTES) return 0L

                val sortedOldestFirst = files.sortedBy { it.lastModified() }
                var freed = 0L
                for (f in sortedOldestFirst) {
                    if (totalBytes <= DISK_CACHE_TRIM_TARGET_BYTES) break
                    val len = f.length().coerceAtLeast(0L)
                    if (f.delete()) {
                        totalBytes -= len
                        freed += len
                    }
                }
                freed
            } catch (_: Throwable) {
                0L
            }
        }
    }

    private fun parseAssetLogoPath(url: String): String? {
        if (!url.startsWith(ASSET_URL_PREFIX, ignoreCase = true)) return null
        val rel = url.substring(ASSET_URL_PREFIX.length).trim().trimStart('/')
        if (rel.isEmpty() || rel.contains("..") || !rel.startsWith("logos/")) return null
        val lower = rel.lowercase(Locale.ROOT)
        if (!lower.endsWith(".png") && !lower.endsWith(".webp") && !lower.endsWith(".jpg") && !lower.endsWith(".jpeg")) {
            return null
        }
        return rel
    }

    private fun resolveBundledGeorgianAsset(channelName: String?): String? {
        if (channelName.isNullOrBlank()) return null
        val key = channelName.trim().lowercase(Locale.ROOT)
        return BUNDLED_GEORGIAN_LOGOS[key]
    }

    private fun decodeSampledAsset(assetPath: String): Bitmap? {
        return try {
            val bytes = appContext.assets.open(assetPath).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_DOWNLOAD_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
            if (!isRasterImageBytes(bytes)) return null
            decodeSampledBytes(bytes)
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadFromDiskOnly(url: String): Bitmap? {
        val diskFile = File(cacheDir, hashUrl(url))
        if (diskFile.exists() && diskFile.length() > 0) {
            decodeSampledFile(diskFile)?.let { bmp ->
                val now = System.currentTimeMillis()
                if (now - diskFile.lastModified() > DISK_TOUCH_INTERVAL_MS) {
                    try {
                        diskFile.setLastModified(now)
                    } catch (_: Throwable) {
                        // Best-effort LRU touch
                    }
                }
                return bmp
            }
            try {
                diskFile.delete()
            } catch (_: Throwable) {
                // Ignore stale corrupt cache delete failure
            }
        }
        return null
    }

    private fun loadFromNetworkAndCache(url: String): Bitmap? {
        val bytes = fetchRemoteImageBytes(url) ?: return null
        if (!isRasterImageBytes(bytes)) return null

        val bitmap = decodeSampledBytes(bytes) ?: return null
        val diskFile = File(cacheDir, hashUrl(url))
        try {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            FileOutputStream(diskFile).use { fos ->
                fos.write(bytes)
            }
            if (diskWriteCounter.incrementAndGet() % DISK_TRIM_CHECK_INTERVAL == 0) {
                trimDiskCacheIfNeeded()
            }
        } catch (_: Throwable) {
            // Disk write is best-effort
        }
        return bitmap
    }

    private fun fetchRemoteImageBytes(initialUrl: String): ByteArray? {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (!UrlSecurityValidator.isSafeExternalPlaylistUrl(currentUrl)) return null
            var connection: HttpURLConnection? = null
            try {
                val parsed = URL(currentUrl)
                connection = (parsed.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", LOGO_USER_AGENT)
                    setRequestProperty("Accept", "image/webp,image/png,image/jpeg,*/*")
                }

                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 ||
                    code == 308
                ) {
                    val location = connection.getHeaderField("Location")?.trim()
                    if (location.isNullOrEmpty() || hop == MAX_REDIRECT_HOPS) return null
                    currentUrl = URL(parsed, location).toString()
                    continue
                }

                if (code !in 200..299) return null

                val contentType = connection.contentType?.lowercase(Locale.ROOT).orEmpty()
                if (contentType.contains("svg") ||
                    contentType.contains("html") ||
                    contentType.contains("xml") ||
                    contentType.startsWith("text/")
                ) {
                    return null
                }

                val declaredLength = connection.contentLengthLong
                if (declaredLength > MAX_DOWNLOAD_BYTES) return null

                return connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_DOWNLOAD_BYTES) return null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            } catch (_: Throwable) {
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun isRasterImageBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
        ) {
            return true
        }
        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return true
        }
        // WebP: RIFF....WEBP
        if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) {
            return true
        }
        // GIF87a / GIF89a
        if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte()
        ) {
            return true
        }
        return false
    }

    private fun decodeSampledFile(file: File): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeSampledBytes(bytes: ByteArray): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int): Int {
        var sampleSize = 1
        while ((width / sampleSize) > maxLogoPx || (height / sampleSize) > maxLogoPx) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun hashUrl(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    companion object {
        private const val ASSET_URL_PREFIX = "asset://"
        private const val LOGO_USER_AGENT = "CurlyPlay/1.7.0 (Android TV)"
        private const val MAX_MEMORY_BYTES = 3 * 1024 * 1024
        private const val MAX_DISK_CACHE_BYTES = 25L * 1024L * 1024L
        private const val DISK_CACHE_TRIM_TARGET_BYTES = 20L * 1024L * 1024L
        private const val DISK_TRIM_CHECK_INTERVAL = 12
        private const val DISK_TOUCH_INTERVAL_MS = 60L * 60L * 1000L
        private const val MAX_QUEUED_REQUESTS = 24
        private const val MAX_DEFERRED_REQUESTS = 8
        private const val MAX_DOWNLOAD_BYTES = 512 * 1024
        private const val MAX_REDIRECT_HOPS = 4
        private const val MAX_LOGO_PX = 128
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 6_000

        private val BUNDLED_GEORGIAN_LOGOS: Map<String, String> = mapOf(
            "პირველი არხი" to "logos/1tv.png",
            "მეორე არხი" to "logos/2tv.png",
            "იმედი" to "logos/imedi.png",
            "რუსთავი 2" to "logos/rustavi2.png",
            "tv პირველი" to "logos/tv_pirveli.png",
            "ფორმულა" to "logos/formula.png",
            "პალიტრა news" to "logos/palitra_news.png",
            "ევრონიუს საქართველო" to "logos/euronews_georgia.png",
            "bmg tv" to "logos/bmg_tv.png",
            "ერთსულოვნება" to "logos/ertsulovneba.png",
            "რიონი tv" to "logos/rioni_tv.png",
            "რიონი tv 2" to "logos/rioni_tv.png",
            "gds" to "logos/gds.png",
            "ობიექტივი" to "logos/obieqtivi.png",
            "თრიალეთი tv" to "logos/trialeti_tv.png",
            "მაესტრო" to "logos/maestro.png",
            "მარაო" to "logos/marao.png",
            "pos tv" to "logos/postv.png",
            "tv 25" to "logos/tv25.png",
            "comedy tv" to "logos/comedy_tv.png",
            "სილქ უნივერსალი" to "logos/silk_universal.png",
            "silk universal" to "logos/silk_universal.png",
            "setanta sports 2 georgia" to "logos/setanta_sports_2.png",
            "setanta sports 3" to "logos/setanta_sports_3.png",
            "რადიო ფორტუნა" to "logos/radio_fortuna.png",
            "არ დაიდარდო" to "logos/ar_daidardo.png",
            "ავტორადიო" to "logos/avtoradio.png",
            "რადიო იმედი" to "logos/radio_imedi.png",
            "რადიო პოზიტივი" to "logos/radio_pozitivi.png",
            "ჰერეთი fm" to "logos/hereti_fm.png"
        )
    }
}
