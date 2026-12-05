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

class UpdateManager(private val context: Context) {

    enum class DownloadStatus {
        SUCCESS,
        NETWORK_ERROR,
        INVALID_APK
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
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("$VERSION_URL?t=${System.currentTimeMillis()}")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "CurlyPlay/2.2 (Android TV)")
            }
            if (connection.responseCode !in 200..299) return null

            val body = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use {
                it.readText()
            }
            val json = JSONObject(body)
            val versionCode = json.optInt("versionCode", 0)
            val versionName = json.optString("versionName", "").trim()
            val apkUrl = json.optString("apkUrl", "").trim()
            val notes = json.optString("notes", "").trim()

            if (versionCode > BuildConfig.VERSION_CODE && apkUrl.isNotEmpty()) {
                AppUpdateInfo(
                    versionCode = versionCode,
                    versionName = versionName.ifEmpty { versionCode.toString() },
                    apkUrl = apkUrl,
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

    fun downloadApk(apkUrl: String, onProgress: (Int) -> Unit): DownloadResult {
        var connection: HttpURLConnection? = null
        return try {
            val updatesDir = File(context.cacheDir, "updates")
            if (!updatesDir.exists()) updatesDir.mkdirs()
            val targetFile = File(updatesDir, "CurlyPlay-update.apk")
            if (targetFile.exists()) targetFile.delete()

            connection = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CurlyPlay/2.2 (Android TV)")
            }

            if (connection.responseCode !in 200..299) {
                return DownloadResult(DownloadStatus.NETWORK_ERROR)
            }

            val totalLength = connection.contentLengthLong
            var downloaded = 0L
            var lastPercent = -1

            connection.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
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

            onProgress(100)
            DownloadResult(DownloadStatus.SUCCESS, targetFile)
        } catch (_: Exception) {
            DownloadResult(DownloadStatus.NETWORK_ERROR)
        } finally {
            connection?.disconnect()
        }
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
        const val VERSION_URL =
            "https://raw.githubusercontent.com/gmepar/my_personal_tv/main/version.json"
        private const val MIN_APK_BYTES = 1024L
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
    }
}
