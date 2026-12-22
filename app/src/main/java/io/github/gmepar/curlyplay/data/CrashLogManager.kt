package io.github.gmepar.curlyplay.data

import android.content.Context
import android.os.Build
import io.github.gmepar.curlyplay.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privacy-first local crash log recorder (zero analytics, zero telemetry).
 *
 * Installs a chaining UncaughtExceptionHandler and writes ONLY the single most recent
 * crash report to `filesDir/last_crash.txt` (hard-capped at 32 KB), after sanitizing
 * embedded URL credentials, query strings, Xtream credential paths, auth headers, and PINs.
 */
object CrashLogManager {

    const val CRASH_LOG_FILE_NAME = "last_crash.txt"
    internal const val MAX_LOG_BYTES = 32 * 1024

    private val URL_USERINFO_REGEX = Regex("""(?i)(https?://)([^/\s@'"<>]+)@""")
    private val URL_QUERY_REGEX = Regex("""(?i)(https?://[^\s'"<>?#]+)\?([^\s'"<>#]+)""")
    private val XTREAM_CRED_PATH_REGEX = Regex("""(?i)(/(?:live|movie|series)/)([^/\s]+)/([^/\s]+)(/)""")
    private val SENSITIVE_KV_REGEX = Regex(
        """(?i)\b(password|passwd|pass|token|auth|secret|api_?key|session_?token|pin)\s*([=:])\s*(?!\[REDACTED\])("[^"]*"|'[^']*'|[^\s,&;)}\]]+)"""
    )
    private val JSON_SENSITIVE_REGEX = Regex(
        "(?i)\"(password|passwd|pass|token|auth|secret|pin)\"\\s*:\\s*\"([^\"]*)\""
    )
    private val SENSITIVE_HEADER_REGEX = Regex("""(?i)(Authorization|X-Auth-Token)\s*:\s*([^\r\n]+)""")
    private val STANDALONE_PIN_REGEX = Regex("""(?i)\b(pin)\s+(\d{4,8})\b""")

    private val installed = AtomicBoolean(false)

    /**
     * Pure-Kotlin sanitizer removing credentials, query strings, tokens, and 4-digit PIN patterns
     * while preserving stack trace class names, methods, filenames, and line numbers intact.
     */
    fun sanitize(raw: String): String {
        if (raw.isEmpty()) return ""
        var cleaned = URL_USERINFO_REGEX.replace(raw, "$1[REDACTED]@")
        cleaned = URL_QUERY_REGEX.replace(cleaned, "$1?[REDACTED]")
        cleaned = XTREAM_CRED_PATH_REGEX.replace(cleaned, "$1[REDACTED]/[REDACTED]$4")
        cleaned = JSON_SENSITIVE_REGEX.replace(cleaned, "\"$1\":\"[REDACTED]\"")
        cleaned = SENSITIVE_HEADER_REGEX.replace(cleaned, "$1: [REDACTED]")
        cleaned = SENSITIVE_KV_REGEX.replace(cleaned, "$1$2[REDACTED]")
        cleaned = STANDALONE_PIN_REGEX.replace(cleaned, "$1 [REDACTED]")
        return cleaned
    }

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrashLog(appCtx, thread.name, throwable)
            } catch (_: Throwable) {
                // Never interfere with default Android crash handling
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun getCrashLogFile(context: Context): File = File(context.applicationContext.filesDir, CRASH_LOG_FILE_NAME)

    fun hasCrashLog(context: Context): Boolean {
        val file = getCrashLogFile(context)
        return try {
            file.exists() && file.isFile && file.length() > 0L
        } catch (_: Throwable) {
            false
        }
    }

    fun readLastCrash(context: Context): String? {
        val file = getCrashLogFile(context)
        return try {
            if (!file.exists() || !file.isFile || file.length() <= 0L) return null
            val bytes = file.inputStream().use { input ->
                val maxLen = file.length().coerceAtMost(MAX_LOG_BYTES.toLong()).toInt()
                val buf = ByteArray(maxLen)
                var total = 0
                while (total < maxLen) {
                    val n = input.read(buf, total, maxLen - total)
                    if (n <= 0) break
                    total += n
                }
                if (total == maxLen) buf else buf.copyOf(total)
            }
            String(bytes, Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeCrashLog(context: Context, threadName: String, throwable: Throwable) {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val ts = fmt.format(Date())
        val runtime = Runtime.getRuntime()
        val totalMb = runtime.totalMemory() / (1024L * 1024L)
        val freeMb = runtime.freeMemory() / (1024L * 1024L)
        val usedMb = (totalMb - freeMb).coerceAtLeast(0L)
        val maxMb = runtime.maxMemory() / (1024L * 1024L)

        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val sanitizedTrace = sanitize(sw.toString())

        val manufacturer = (Build.MANUFACTURER ?: "").trim()
        val model = (Build.MODEL ?: "").trim()
        val deviceLabel = if (manufacturer.isNotEmpty() && !model.startsWith(manufacturer, ignoreCase = true)) {
            "$manufacturer $model"
        } else {
            model.ifEmpty { "Unknown" }
        }

        val fullReport = buildString {
            append("CurlyPlay Crash Log\n")
            append("Timestamp (UTC): ").append(ts).append('\n')
            append("App: v").append(BuildConfig.VERSION_NAME)
                .append(" (versionCode=").append(BuildConfig.VERSION_CODE).append(")\n")
            append("Android: API ").append(Build.VERSION.SDK_INT)
                .append(" (").append(Build.VERSION.RELEASE ?: "?").append(")\n")
            append("Device: ").append(deviceLabel).append('\n')
            append("JVM Heap: used=").append(usedMb).append("MB, free=").append(freeMb)
                .append("MB, total=").append(totalMb).append("MB, max=").append(maxMb).append("MB\n")
            append("Thread: ").append(threadName).append("\n\n")
            append(sanitizedTrace)
            if (!sanitizedTrace.endsWith('\n')) append('\n')
        }

        val rawBytes = fullReport.toByteArray(Charsets.UTF_8)
        val boundedBytes = if (rawBytes.size <= MAX_LOG_BYTES) {
            rawBytes
        } else {
            truncateUtf8(fullReport, MAX_LOG_BYTES)
        }

        val outFile = getCrashLogFile(context)
        val tmpFile = File(outFile.parentFile, "$CRASH_LOG_FILE_NAME.tmp")
        FileOutputStream(tmpFile).use { fos ->
            fos.write(boundedBytes)
            fos.flush()
        }
        if (outFile.exists()) outFile.delete()
        if (!tmpFile.renameTo(outFile)) {
            FileOutputStream(outFile).use { fos ->
                fos.write(boundedBytes)
                fos.flush()
            }
            tmpFile.delete()
        }
    }

    private fun truncateUtf8(text: String, maxBytes: Int): ByteArray {
        val suffix = "\n[truncated at 32 KB]\n".toByteArray(Charsets.UTF_8)
        val budget = (maxBytes - suffix.size).coerceAtLeast(64)
        val bytes = text.toByteArray(Charsets.UTF_8)
        var cut = budget.coerceAtMost(bytes.size)
        // Avoid splitting a multi-byte UTF-8 character sequence
        while (cut > 0 && (bytes[cut - 1].toInt() and 0xC0) == 0x80) {
            cut--
        }
        if (cut > 0 && (bytes[cut - 1].toInt() and 0x80) != 0) {
            cut--
        }
        val out = ByteArray(cut + suffix.size)
        System.arraycopy(bytes, 0, out, 0, cut)
        System.arraycopy(suffix, 0, out, cut, suffix.size)
        return out
    }
}
