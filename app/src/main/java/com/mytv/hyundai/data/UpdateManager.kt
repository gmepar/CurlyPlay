package com.mytv.hyundai.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.mytv.hyundai.BuildConfig
import com.mytv.hyundai.model.AppUpdateInfo
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

class UpdateManager(private val context: Context) {

    enum class DownloadStatus {
        SUCCESS,
        NETWORK_ERROR,
        INVALID_URL,
        INVALID_APK,
        CHECKSUM_MISMATCH
    }

    data class DownloadResult(
        val status: DownloadStatus,
        val file: File? = null
    )

    enum class InstallResult {
        LAUNCHED,
        NEEDS_PERMISSION,
        FAILED
    }

    fun checkForUpdate(): AppUpdateInfo? {
        var connection: HttpsURLConnection? = null
        return try {
            val manifestUrl = "$MANIFEST_URL?t=${System.currentTimeMillis()}"
            if (!manifestUrl.startsWith(ALLOWED_PREFIX)) return null

            val conn = URL(manifestUrl).openConnection()
            if (conn !is HttpsURLConnection) return null
            connection = conn.apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "CurlyPlay/2.3 (Android TV)")
            }
            if (connection.responseCode !in 200..299) return null

            val body = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(2048)
                var total = 0
                while (true) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_MANIFEST_CHARS) return null
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }

            val json = JSONObject(body)
            val versionCode = json.optInt("versionCode", 0)
            val versionName = json.optString("versionName", "").trim()
            val apkUrl = json.optString("apkUrl", "").trim()
            val sha256 = json.optString("sha256", "").trim().lowercase(Locale.ROOT)
            val notes = json.optString("notes", "").trim()

            val validUrl = apkUrl.startsWith(ALLOWED_PREFIX)
            val validSha = sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' }

            if (versionCode > BuildConfig.VERSION_CODE && validUrl && validSha) {
                AppUpdateInfo(
                    versionCode = versionCode,
                    versionName = versionName.ifEmpty { versionCode.toString() },
                    apkUrl = apkUrl,
                    sha256 = sha256,
                    notes = notes
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    fun downloadApk(
        apkUrl: String,
        expectedSha256: String,
        onProgress: (Int) -> Unit
    ): DownloadResult {
        if (!apkUrl.startsWith(ALLOWED_PREFIX)) {
            return DownloadResult(DownloadStatus.INVALID_URL)
        }
        val expectedBytes = hexToBytes(expectedSha256) ?: return DownloadResult(DownloadStatus.CHECKSUM_MISMATCH)

        var connection: HttpURLConnection? = null
        return try {
            val updatesDir = File(context.cacheDir, "updates")
            if (!updatesDir.exists()) updatesDir.mkdirs()
            val targetFile = File(updatesDir, "CurlyPlay-update.apk")
            if (targetFile.exists()) targetFile.delete()

            val conn = openHttpsWithRedirects(apkUrl) ?: return DownloadResult(DownloadStatus.NETWORK_ERROR)
            connection = conn

            if (conn.responseCode !in 200..299) {
                return DownloadResult(DownloadStatus.NETWORK_ERROR)
            }

            val totalLength = conn.contentLengthLong
            if (totalLength > MAX_APK_BYTES) {
                return DownloadResult(DownloadStatus.INVALID_APK)
            }

            var downloaded = 0L
            var lastPercent = -1
            val digest = MessageDigest.getInstance("SHA-256")

            conn.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        downloaded += read
                        if (downloaded > MAX_APK_BYTES) {
                            targetFile.delete()
                            return DownloadResult(DownloadStatus.INVALID_APK)
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        if (totalLength > 0) {
                            val percent = ((downloaded * 100L) / totalLength).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (!targetFile.exists() || targetFile.length() < MIN_APK_BYTES || !isValidZipMagic(targetFile)) {
                targetFile.delete()
                return DownloadResult(DownloadStatus.INVALID_APK)
            }

            val actualBytes = digest.digest()
            if (!MessageDigest.isEqual(actualBytes, expectedBytes)) {
                targetFile.delete()
                return DownloadResult(DownloadStatus.CHECKSUM_MISMATCH)
            }

            onProgress(100)
            DownloadResult(DownloadStatus.SUCCESS, targetFile)
        } catch (_: Exception) {
            DownloadResult(DownloadStatus.NETWORK_ERROR)
        } finally {
            connection?.disconnect()
        }
    }

    private fun openHttpsWithRedirects(startUrl: String): HttpsURLConnection? {
        var currentUrl = startUrl
        for (hop in 0 until 5) {
            if (!currentUrl.startsWith("https://", ignoreCase = true)) return null
            val conn = URL(currentUrl).openConnection() as? HttpsURLConnection ?: return null
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = DOWNLOAD_READ_TIMEOUT_MS
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "CurlyPlay/2.3 (Android TV)")

            val code = conn.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank() || !location.startsWith("https://", ignoreCase = true)) {
                    return null
                }
                currentUrl = location
            } else {
                return conn
            }
        }
        return null
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.trim().lowercase(Locale.ROOT)
        if (clean.length != 64) return null
        val out = ByteArray(32)
        for (i in 0 until 32) {
            val hi = Character.digit(clean[i * 2], 16)
            val lo = Character.digit(clean[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun isValidZipMagic(file: File): Boolean {
        return try {
            FileInputStream(file).use { fis ->
                val header = ByteArray(2)
                val read = fis.read(header)
                read == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    fun installApk(activity: Activity, apkFile: File): InstallResult {
        if (!apkFile.exists() || !isValidZipMagic(apkFile)) {
            return InstallResult.FAILED
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                activity.startActivity(settingsIntent)
            } catch (_: Exception) {
                return InstallResult.FAILED
            }
            return InstallResult.NEEDS_PERMISSION
        }

        return try {
            val uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(installIntent)
            InstallResult.LAUNCHED
        } catch (_: Exception) {
            InstallResult.FAILED
        }
    }

    companion object {
        private const val ALLOWED_PREFIX = "https://github.com/gmepar/my_personal_tv/"
        const val MANIFEST_URL =
            "https://github.com/gmepar/my_personal_tv/releases/download/latest/update-manifest.json"
        private const val MIN_APK_BYTES = 1024L
        private const val MAX_APK_BYTES = 64L * 1024L * 1024L
        private const val MAX_MANIFEST_CHARS = 32 * 1024
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
    }
}
