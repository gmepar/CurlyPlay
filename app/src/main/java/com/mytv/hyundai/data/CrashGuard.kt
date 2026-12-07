package com.mytv.hyundai.data

import android.content.Context
import com.mytv.hyundai.BuildConfig
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

object CrashGuard {

    private const val PREFS_NAME = "curlyplay_crash_guard"
    private const val KEY_LAST_CRASH = "last_crash_report"
    private const val MAX_STACK_LINES = 30
    private const val MAX_REPORT_CHARS = 4096

    private val installed = AtomicBoolean(false)

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                saveReport(appCtx, thread.name, throwable)
            } catch (_: Throwable) {
                // Never interfere with default crash handoff
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun getLastCrash(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LAST_CRASH, null)?.takeIf { it.isNotBlank() }
    }

    private fun saveReport(context: Context, threadName: String, throwable: Throwable) {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val ts = fmt.format(Date())

        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val lines = sw.toString().lineSequence().take(MAX_STACK_LINES).joinToString("\n")

        val report = buildString {
            append("Timestamp (UTC): ").append(ts).append('\n')
            append("App: CurlyPlay v").append(BuildConfig.VERSION_NAME)
                .append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
            append("Thread: ").append(threadName).append("\n\n")
            append(lines).append('\n')
        }.take(MAX_REPORT_CHARS)

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_CRASH, report).commit()
    }
}
