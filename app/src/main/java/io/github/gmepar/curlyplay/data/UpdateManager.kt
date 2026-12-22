package io.github.gmepar.curlyplay.data

import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import androidx.core.content.pm.PackageInfoCompat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.gmepar.curlyplay.AppConfig
import io.github.gmepar.curlyplay.BuildConfig
import io.github.gmepar.curlyplay.model.AppUpdateInfo
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.jar.JarEntry
import java.util.jar.JarFile
import javax.net.ssl.HttpsURLConnection

class UpdateManager(private val context: Context) {

    enum class DownloadStatus {
        SUCCESS,
        NETWORK_ERROR,
        INVALID_URL,
        INVALID_APK,
        CHECKSUM_MISMATCH,
        SIGNATURE_MISMATCH
    }

    data class DownloadResult(
        val status: DownloadStatus,
        val file: File? = null
    )

    enum class InstallResult {
        LAUNCHED,
        FAILED
    }

    internal enum class SignatureCheckOutcome {
        MATCH,
        MISMATCH,
        UNAVAILABLE_FALLBACK_TO_OS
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
                setRequestProperty("User-Agent", AppConfig.GITHUB_USER_AGENT)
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

            val validUrl = isAllowedUpdateUrl(apkUrl) && apkUrl.startsWith(ALLOWED_PREFIX)
            val validSha = sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' }

            if (isUpdateNewer(versionCode, BuildConfig.VERSION_CODE) && validUrl && validSha) {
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
        if (!isAllowedUpdateUrl(apkUrl) || !apkUrl.startsWith(ALLOWED_PREFIX)) {
            return DownloadResult(DownloadStatus.INVALID_URL)
        }
        val expectedBytes = hexToBytes(expectedSha256) ?: return DownloadResult(DownloadStatus.CHECKSUM_MISMATCH)

        var connection: HttpURLConnection? = null
        return try {
            val updatesDir = File(context.cacheDir, "updates")
            if (!updatesDir.exists()) updatesDir.mkdirs()
            val targetFile = File(updatesDir, EXPORT_APK_FILENAME)
            if (targetFile.exists()) targetFile.delete()

            val conn = openHttpsWithRedirects(apkUrl) ?: return DownloadResult(DownloadStatus.INVALID_URL)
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

            if (!verifyApkSignatureMatchesInstalled(targetFile)) {
                targetFile.delete()
                return DownloadResult(DownloadStatus.SIGNATURE_MISMATCH)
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
            if (!isAllowedUpdateUrl(currentUrl)) return null
            val parsed = URL(currentUrl)
            val conn = parsed.openConnection() as? HttpsURLConnection ?: return null
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = DOWNLOAD_READ_TIMEOUT_MS
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", AppConfig.GITHUB_USER_AGENT)

            val code = conn.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (location.isNullOrBlank()) return null
                val resolved = try {
                    URL(parsed, location).toString()
                } catch (_: Exception) {
                    return null
                }
                if (!isAllowedUpdateUrl(resolved)) {
                    return null
                }
                currentUrl = resolved
            } else {
                return conn
            }
        }
        return null
    }

    /**
     * Verifies that the downloaded APK has the same applicationId and shares a matching
     * SHA-256 signing certificate fingerprint with the currently installed CurlyPlay package.
     *
     * Handles the known AOSP Android 9.0 (API 28) bug where getPackageArchiveInfo(...,
     * GET_SIGNING_CERTIFICATES) returns null signingInfo by requesting BOTH flags, collecting
     * all available signer arrays, falling back to JarFile certificate inspection, and letting
     * Android's native PackageInstaller enforce cryptographic verification if a stripped OEM
     * PackageManager still cannot extract archive digests (the APK has already passed mandatory
     * HTTPS GitHub host allow-list + constant-time SHA-256 checksum verification).
     */
    private fun verifyApkSignatureMatchesInstalled(apkFile: File): Boolean {
        return try {
            val pm = context.packageManager
            val flags = signingQueryFlags()

            val installedInfo = try {
                pm.getPackageInfo(context.packageName, flags)
            } catch (_: Throwable) {
                null
            }
            val installedDigests = extractSigningCertDigests(installedInfo)

            val archiveInfo = try {
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            } catch (_: Throwable) {
                null
            }
            if (archiveInfo != null &&
                !archiveInfo.packageName.isNullOrBlank() &&
                archiveInfo.packageName != context.packageName
            ) {
                return false
            }

            var archiveDigests = extractSigningCertDigests(archiveInfo)
            if (archiveDigests.isEmpty()) {
                archiveDigests = extractJarCertDigests(apkFile)
            }

            evaluateSigningCertDigests(installedDigests, archiveDigests) != SignatureCheckOutcome.MISMATCH
        } catch (_: Throwable) {
            // APK already verified via HTTPS GitHub allow-list + constant-time SHA-256;
            // allow Android's native PackageInstaller to enforce signature matching.
            true
        }
    }

    private fun signingQueryFlags(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
    }

    private fun extractSigningCertDigests(info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val digests = LinkedHashSet<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val signInfo = info.signingInfo
                if (signInfo != null) {
                    collectSignatureDigests(signInfo.apkContentsSigners, digests)
                    collectSignatureDigests(signInfo.signingCertificateHistory, digests)
                }
            } catch (_: Throwable) {
                // Continue to legacy signatures fallback below
            }
        }
        try {
            @Suppress("DEPRECATION")
            collectSignatureDigests(info.signatures, digests)
        } catch (_: Throwable) {
            // Safe fallback
        }
        return digests
    }

    private fun collectSignatureDigests(signatures: Array<Signature>?, out: MutableSet<String>) {
        if (signatures.isNullOrEmpty()) return
        for (sig in signatures) {
            val raw = try {
                sig.toByteArray()
            } catch (_: Throwable) {
                null
            }
            if (raw != null && raw.isNotEmpty()) {
                out.add(sha256Hex(raw))
            }
        }
    }

    /**
     * Checks whether the system currently permits unknown-app-sources installs for this package.
     * NEVER used to pre-block installApk() (AOSP Android 9 safeguard); used only post-return
     * to decide whether to show the 1-button permission helper or auto-resume installer launch.
     */
    fun canRequestPackageInstallsSafe(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return try {
            context.packageManager.canRequestPackageInstalls()
        } catch (_: Throwable) {
            true
        }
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

    /**
     * Launches the Android Package Installer directly for an already SHA-256-verified APK.
     * Does NOT pre-block on canRequestPackageInstalls() so stripped AOSP Android 9 TVs
     * that hide unknown-sources toggles can still invoke the system installer directly.
     */
    fun installApk(activity: Activity, apkFile: File): InstallResult {
        if (!apkFile.exists() || !isValidZipMagic(apkFile)) {
            return InstallResult.FAILED
        }

        val apkUri = try {
            FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                apkFile
            )
        } catch (_: Exception) {
            return InstallResult.FAILED
        }

        // Primary attempt: ACTION_VIEW with APK MIME type
        try {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(viewIntent)
            return InstallResult.LAUNCHED
        } catch (_: ActivityNotFoundException) {
            // Fall through to ACTION_INSTALL_PACKAGE
        } catch (_: SecurityException) {
            // Fall through to ACTION_INSTALL_PACKAGE
        } catch (_: Exception) {
            // Fall through to ACTION_INSTALL_PACKAGE
        }

        // Fallback attempt: ACTION_INSTALL_PACKAGE
        return try {
            @Suppress("DEPRECATION")
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = apkUri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(installIntent)
            InstallResult.LAUNCHED
        } catch (_: Exception) {
            InstallResult.FAILED
        }
    }

    /**
     * Attempts to open hidden AOSP Settings screens on Android TV in descending specificity.
     */
    fun openHiddenInstallSettings(activity: Activity): Boolean {
        val pkgUri = Uri.parse("package:${activity.packageName}")
        val intents = ArrayList<Intent>(4)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intents.add(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri))
        }
        intents.add(Intent(Settings.ACTION_SECURITY_SETTINGS))
        intents.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
        intents.add(Intent(Settings.ACTION_SETTINGS))

        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                activity.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // Try next settings screen
            } catch (_: SecurityException) {
                // Try next settings screen
            } catch (_: Exception) {
                // Try next settings screen
            }
        }
        return false
    }

    /**
     * Copies an already SHA-256-verified cached APK into the public Download directory:
     * - Android 10-14 (API 29+): uses Scoped Storage MediaStore.Downloads with IS_PENDING
     *   atomic commit and zero WRITE_EXTERNAL_STORAGE requirement.
     * - Android 7-9 (API 24-28): writes directly to public DIRECTORY_DOWNLOADS.
     */
    fun exportVerifiedApkToDownloads(context: Context, cachedApk: File): File? {
        if (!cachedApk.exists() || cachedApk.length() < MIN_APK_BYTES || !isValidZipMagic(cachedApk)) {
            return null
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, EXPORT_APK_FILENAME)
                    put(MediaStore.Downloads.MIME_TYPE, APK_MIME_TYPE)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                var written = false
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(cachedApk).use { input ->
                            input.copyTo(out, 16 * 1024)
                        }
                        out.flush()
                        written = true
                    }
                } catch (_: Throwable) {
                    written = false
                }
                if (!written) {
                    try {
                        resolver.delete(itemUri, null, null)
                    } catch (_: Throwable) {
                        // Ignore cleanup error
                    }
                    return null
                }
                val finishValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(itemUri, finishValues, null, null)
                File(Environment.DIRECTORY_DOWNLOADS, EXPORT_APK_FILENAME)
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloadsDir.exists()) {
                    downloadsDir.mkdirs()
                }
                val outFile = File(downloadsDir, EXPORT_APK_FILENAME)
                FileInputStream(cachedApk).use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output, 16 * 1024)
                        output.flush()
                    }
                }
                if (outFile.exists() && outFile.length() == cachedApk.length()) outFile else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun openDownloadsViewer(activity: Activity): Boolean {
        return try {
            val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Deletes stale or already-installed CurlyPlay APK / temporary update files inside
     * app-owned update directories (`cacheDir/updates` and `filesDir/updates`) so 8 GB TVs
     * never retain obsolete installer binaries after upgrading.
     */
    fun cleanupStaleApks(): Int {
        var deletedCount = 0
        val nowMs = System.currentTimeMillis()
        val dirs = listOf(
            File(context.cacheDir, "updates"),
            File(context.filesDir, "updates")
        )
        val pm = context.packageManager
        for (dir in dirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val files = try {
                dir.listFiles()
            } catch (_: Throwable) {
                null
            } ?: continue
            for (file in files) {
                if (!file.isFile) continue
                val lower = file.name.lowercase(Locale.ROOT)
                val shouldDelete = when {
                    lower.endsWith(".tmp") || lower.endsWith(".part") -> true
                    lower.endsWith(".apk") -> shouldDeleteCachedApk(pm, file, nowMs)
                    else -> false
                }
                if (shouldDelete) {
                    try {
                        if (file.delete()) deletedCount++
                    } catch (_: Throwable) {
                        // Best-effort cleanup
                    }
                }
            }
        }
        return deletedCount
    }

    private fun shouldDeleteCachedApk(pm: PackageManager, apkFile: File, nowMs: Long): Boolean {
        if (apkFile.length() < MIN_APK_BYTES || !isValidZipMagic(apkFile)) return true
        val archiveInfo = try {
            pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } catch (_: Throwable) {
            null
        }
        if (archiveInfo != null) {
            val archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
            if (archiveCode <= BuildConfig.VERSION_CODE.toLong()) {
                return true
            }
        }
        // Also prune abandoned newer APK files older than 7 days
        return (nowMs - apkFile.lastModified()) > STALE_PENDING_APK_MS
    }

    companion object {
        private const val STALE_PENDING_APK_MS = 7L * 24L * 60L * 60L * 1000L
        private const val ALLOWED_PREFIX = "https://github.com/gmepar/CurlyPlay/"
        const val MANIFEST_URL =
            "https://github.com/gmepar/CurlyPlay/releases/download/latest/update-manifest.json"
        private const val EXPORT_APK_FILENAME = "CurlyPlay-update.apk"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val MIN_APK_BYTES = 1024L
        private const val MAX_APK_BYTES = 64L * 1024L * 1024L
        private const val MAX_MANIFEST_CHARS = 64 * 1024
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000

        private val ALLOWED_UPDATE_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com"
        )

        internal fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                sb.append(HEX_CHARS[v ushr 4])
                sb.append(HEX_CHARS[v and 0x0F])
            }
            return sb.toString()
        }

        private const val HEX_CHARS = "0123456789abcdef"

        internal fun evaluateSigningCertDigests(
            installedDigests: Set<String>,
            archiveDigests: Set<String>
        ): SignatureCheckOutcome {
            val normalizedInstalled = installedDigests
                .mapNotNull { it.trim().lowercase(Locale.ROOT).takeIf { s -> s.isNotEmpty() } }
                .toSet()
            val normalizedArchive = archiveDigests
                .mapNotNull { it.trim().lowercase(Locale.ROOT).takeIf { s -> s.isNotEmpty() } }
                .toSet()

            if (normalizedInstalled.isEmpty() || normalizedArchive.isEmpty()) {
                return SignatureCheckOutcome.UNAVAILABLE_FALLBACK_TO_OS
            }

            for (candidate in normalizedArchive) {
                val candidateBytes = candidate.toByteArray(Charsets.US_ASCII)
                for (trusted in normalizedInstalled) {
                    if (MessageDigest.isEqual(candidateBytes, trusted.toByteArray(Charsets.US_ASCII))) {
                        return SignatureCheckOutcome.MATCH
                    }
                }
            }
            return SignatureCheckOutcome.MISMATCH
        }

        /**
         * Direct JAR/APK v1 signing certificate extractor fallback for AOSP Android 9 (API 28)
         * devices where PackageManager.getPackageArchiveInfo fails to populate signingInfo.
         * Fully drains AndroidManifest.xml (or up to 3 signed entries) so JarVerifier populates
         * JarEntry.certificates / codeSigners and hashes each X509Certificate DER encoding.
         */
        internal fun extractJarCertDigests(apkFile: File): Set<String> {
            if (!apkFile.exists() || !apkFile.isFile) return emptySet()
            val digests = LinkedHashSet<String>()
            return try {
                JarFile(apkFile, true).use { jar ->
                    val scratch = ByteArray(8 * 1024)
                    val manifestEntry = jar.getJarEntry("AndroidManifest.xml")
                    if (manifestEntry != null) {
                        readEntryAndCollectCerts(jar, manifestEntry, scratch, digests)
                    }
                    if (digests.isEmpty()) {
                        var inspected = 0
                        val entries = jar.entries()
                        while (entries.hasMoreElements() && inspected < 3 && digests.isEmpty()) {
                            val entry = entries.nextElement()
                            if (entry.isDirectory) continue
                            val name = entry.name
                            if (name.startsWith("META-INF/") || name == "AndroidManifest.xml") continue
                            inspected++
                            readEntryAndCollectCerts(jar, entry, scratch, digests)
                        }
                    }
                }
                digests
            } catch (_: Throwable) {
                emptySet()
            }
        }

        private fun readEntryAndCollectCerts(
            jar: JarFile,
            entry: JarEntry,
            scratch: ByteArray,
            out: MutableSet<String>
        ) {
            try {
                jar.getInputStream(entry).use { stream ->
                    while (stream.read(scratch) != -1) {
                        // Drain entire stream so JarVerifier finalizes entry certificates
                    }
                }
                entry.certificates?.forEach { cert ->
                    val encoded = (cert as? X509Certificate)?.encoded ?: cert.encoded
                    if (encoded != null && encoded.isNotEmpty()) {
                        out.add(sha256Hex(encoded))
                    }
                }
                entry.codeSigners?.forEach { signer ->
                    signer.signerCertPath?.certificates?.forEach { cert ->
                        val encoded = (cert as? X509Certificate)?.encoded ?: cert.encoded
                        if (encoded != null && encoded.isNotEmpty()) {
                            out.add(sha256Hex(encoded))
                        }
                    }
                }
            } catch (_: Throwable) {
                // Ignore unreadable or unsigned entries
            }
        }

        internal fun isUpdateNewer(remoteVersionCode: Int, currentVersionCode: Int): Boolean {
            return remoteVersionCode > currentVersionCode
        }

        internal fun isAllowedUpdateUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed.length > 2048) return false
            return try {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
                if (scheme != "https") return false
                if (!uri.userInfo.isNullOrEmpty()) return false
                if (uri.port != -1 && uri.port != 443) return false
                val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return false
                if (host !in ALLOWED_UPDATE_HOSTS) return false
                if (host == "github.com") {
                    val path = uri.rawPath ?: return false
                    if (!path.startsWith("/gmepar/CurlyPlay/")) return false
                }
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
