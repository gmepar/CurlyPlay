package com.mytv.hyundai.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import com.mytv.hyundai.remote.WebRemoteServer
import com.mytv.hyundai.ui.MonogramDrawable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class LogoLoader(context: Context) {

    private val cacheDir = File(context.applicationContext.cacheDir, "logos").apply {
        if (!exists()) mkdirs()
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    // Bounded low-RAM pool: drops oldest queued off-screen logo requests on rapid TV scrolling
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

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun load(
        url: String?,
        imageView: ImageView,
        fallbackView: View,
        channelName: String? = null,
        accentColor: Int = 0xFFFFFFFF.toInt()
    ) {
        val trimmed = url?.trim()
        imageView.tag = trimmed

        if (trimmed.isNullOrEmpty() || !WebRemoteServer.isSafeExternalStreamUrl(trimmed)) {
            applyFallback(imageView, fallbackView, channelName, accentColor)
            return
        }

        val cached = memoryCache.get(trimmed)
        if (cached != null && !cached.isRecycled) {
            imageView.setImageBitmap(cached)
            imageView.visibility = View.VISIBLE
            fallbackView.visibility = View.GONE
            return
        }

        applyFallback(imageView, fallbackView, channelName, accentColor)

        if (executor.isShutdown) return
        try {
            executor.execute {
                val bitmap = loadFromDiskOrNetwork(trimmed)
                if (bitmap != null && !bitmap.isRecycled) {
                    memoryCache.put(trimmed, bitmap)
                    mainHandler.post {
                        if (imageView.tag == trimmed &&
                            imageView.isAttachedToWindow &&
                            !bitmap.isRecycled
                        ) {
                            imageView.setImageBitmap(bitmap)
                            imageView.visibility = View.VISIBLE
                            fallbackView.visibility = View.GONE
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
        executor.shutdownNow()
        memoryCache.evictAll()
    }

    private fun loadFromDiskOrNetwork(url: String): Bitmap? {
        val diskFile = File(cacheDir, hashUrl(url))
        if (diskFile.exists() && diskFile.length() > 0) {
            decodeSampledFile(diskFile)?.let { return it }
        }

        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CurlyPlay/3.2 (Android TV)")
            }
            if (connection.responseCode !in 200..299) return null

            val bytes = connection.inputStream.use { input ->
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

            val bitmap = decodeSampledBytes(bytes) ?: return null
            try {
                if (!cacheDir.exists()) cacheDir.mkdirs()
                FileOutputStream(diskFile).use { fos ->
                    fos.write(bytes)
                }
            } catch (_: Throwable) {
                // Disk write is best-effort
            }
            bitmap
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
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
        while ((width / sampleSize) > MAX_LOGO_PX || (height / sampleSize) > MAX_LOGO_PX) {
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
        private const val MAX_MEMORY_BYTES = 3 * 1024 * 1024
        private const val MAX_QUEUED_REQUESTS = 24
        private const val MAX_DOWNLOAD_BYTES = 512 * 1024
        private const val MAX_LOGO_PX = 128
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 6_000
    }
}
