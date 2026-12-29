package com.swifttorrent.app.engine

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.swifttorrent.app.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashLogger {

    private const val LOG_FILE_NAME = "swift_torrent_debug_logs.txt"
    private const val PREF_NAME = "swift_crash_meta"
    private const val KEY_LAST_EXIT_TS = "last_exit_ts"
    private const val MAX_LOG_BYTES = 64 * 1024 // 64 KB rolling cap
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Volatile
    private var appContext: Context? = null

    fun install(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val header = buildString {
                    append("=== UNCAUGHT CRASH ===\n")
                    append("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})\n")
                    append("App: Swift Torrent v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
                    append("Thread: ${thread.name}\n")
                    append(sw.toString())
                    append("======================\n")
                }
                appendRaw(header)
            } catch (_: Exception) {
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        recordPreviousNativeExitIfAny(ctx)
        log("App", "Swift Torrent v${BuildConfig.VERSION_NAME} started on ${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
    }

    private fun recordPreviousNativeExitIfAny(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val am = ctx.getSystemService(ActivityManager::class.java) ?: return
            val reasons = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 1)
            val last = reasons.firstOrNull() ?: return
            val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val prevTs = prefs.getLong(KEY_LAST_EXIT_TS, 0L)
            if (last.timestamp <= prevTs) return
            prefs.edit().putLong(KEY_LAST_EXIT_TS, last.timestamp).apply()

            val reasonName = when (last.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE_CRASH (C++)"
                ApplicationExitInfo.REASON_CRASH -> "JAVA_CRASH"
                ApplicationExitInfo.REASON_ANR -> "ANR"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                else -> null
            }
            if (reasonName != null) {
                val desc = last.description?.take(240) ?: "none"
                log("PrevExit", "Previous process exit: $reasonName (status=${last.status}, desc=$desc)")
            }
        } catch (_: Exception) {
        }
    }

    fun log(tag: String, message: String) {
        val ts = synchronized(lock) { timeFormat.format(Date()) }
        appendRaw("[$ts] [$tag] $message\n")
    }

    fun logError(tag: String, message: String, error: Throwable? = null) {
        val ts = synchronized(lock) { timeFormat.format(Date()) }
        val details = if (error != null) {
            val sw = StringWriter()
            error.printStackTrace(PrintWriter(sw))
            "\n${sw.toString().take(1500)}"
        } else {
            ""
        }
        appendRaw("[$ts] [ERROR/$tag] $message$details\n")
    }

    fun readLogs(context: Context): String {
        val ctx = appContext ?: context.applicationContext
        return synchronized(lock) {
            try {
                val f = File(ctx.filesDir, LOG_FILE_NAME)
                if (!f.exists()) "No logs recorded yet."
                else f.readText(Charsets.UTF_8).ifBlank { "No logs recorded yet." }
            } catch (e: Exception) {
                "Unable to read logs: ${e.message}"
            }
        }
    }

    fun clearLogs(context: Context) {
        val ctx = appContext ?: context.applicationContext
        synchronized(lock) {
            try {
                val f = File(ctx.filesDir, LOG_FILE_NAME)
                if (f.exists()) f.writeText("")
            } catch (_: Exception) {
            }
        }
        log("App", "Logs cleared by user")
    }

    private fun appendRaw(text: String) {
        val ctx = appContext ?: return
        synchronized(lock) {
            try {
                val f = File(ctx.filesDir, LOG_FILE_NAME)
                if (f.exists() && f.length() > MAX_LOG_BYTES) {
                    val existing = f.readText(Charsets.UTF_8)
                    val trimmed = existing.takeLast(MAX_LOG_BYTES / 2)
                    f.writeText("... (older logs trimmed) ...\n$trimmed")
                }
                f.appendText(text, Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
    }
}
