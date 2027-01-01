package com.example.core

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CrashReport(
    val source: String,
    val errorType: String,
    val message: String,
    val stackTrace: String,
    val threadName: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isFatal: Boolean = false
)

/**
 * Global runtime safety net & crash report recorder.
 * Captures uncaught exceptions and sync/render failures, sanitizes sensitive tokens,
 * persists the latest fatal crash across process restarts, and exposes it to the
 * in-app ErrorFallbackScreen so the user can retry or copy diagnostics instead of
 * losing access to the app.
 */
object CrashReporter {
    private const val TAG = "MyMangaCrash"
    private const val PREFS_NAME = "my_manga_crash_log"
    private const val KEY_SOURCE = "source"
    private const val KEY_TYPE = "type"
    private const val KEY_MESSAGE = "message"
    private const val KEY_STACK = "stack"
    private const val KEY_THREAD = "thread"
    private const val KEY_TIMESTAMP = "timestamp"
    private const val KEY_LAST_RESTART_MS = "last_restart_ms"
    private const val MAX_STACK_CHARS = 3500
    private const val RESTART_COOLDOWN_MS = 4_000L

    private val _activeReport = MutableStateFlow<CrashReport?>(null)
    val activeReport: StateFlow<CrashReport?> = _activeReport.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        // Load any persisted fatal crash from the immediately preceding launch
        loadPersistedReport(ctx)?.let { report ->
            _activeReport.value = report
        }
    }

    fun shouldAutoRelaunch(): Boolean {
        val ctx = appContext ?: return false
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastRestart = prefs.getLong(KEY_LAST_RESTART_MS, 0L)
        val now = System.currentTimeMillis()
        if (now - lastRestart < RESTART_COOLDOWN_MS) {
            return false
        }
        prefs.edit().putLong(KEY_LAST_RESTART_MS, now).commit()
        return true
    }

    fun record(
        throwable: Throwable,
        source: String = "runtime",
        threadName: String = Thread.currentThread().name,
        isFatal: Boolean = false,
        persist: Boolean = isFatal
    ): CrashReport {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val cleanMessage = sanitize(throwable.message.orEmpty().ifBlank { throwable.javaClass.simpleName })
        val cleanStack = sanitize(sw.toString()).take(MAX_STACK_CHARS)
        val report = CrashReport(
            source = source,
            errorType = throwable.javaClass.simpleName.ifBlank { "Error" },
            message = cleanMessage,
            stackTrace = cleanStack,
            threadName = threadName,
            timestampMs = System.currentTimeMillis(),
            isFatal = isFatal
        )
        Log.e(TAG, "Captured [$source] (${report.errorType}): ${report.message}", throwable)
        if (persist) {
            persistReport(report)
        }
        _activeReport.value = report
        return report
    }

    fun clear() {
        _activeReport.value = null
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.remove(KEY_SOURCE)
            ?.remove(KEY_TYPE)
            ?.remove(KEY_MESSAGE)
            ?.remove(KEY_STACK)
            ?.remove(KEY_THREAD)
            ?.remove(KEY_TIMESTAMP)
            ?.apply()
    }

    fun formatForClipboard(report: CrashReport, appVersion: String = "1.0"): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val whenStr = fmt.format(Date(report.timestampMs))
        return buildString {
            appendLine("MY MANGA · Crash Diagnostics")
            appendLine("Time: $whenStr")
            appendLine("App Version: $appVersion")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
            appendLine("Source: ${report.source} (thread: ${report.threadName})")
            appendLine("Type: ${report.errorType}")
            appendLine("Message: ${report.message}")
            appendLine("--- Stack Trace ---")
            appendLine(report.stackTrace)
        }
    }

    /**
     * Removes any accidental Bearer tokens, API keys, or query secrets from diagnostic logs.
     */
    fun sanitize(raw: String): String {
        return raw
            .replace(Regex("(?i)bearer\\s+[a-zA-Z0-9._-]+"), "Bearer [REDACTED]")
            .replace(Regex("sb_(publishable|secret)_[a-zA-Z0-9_-]+"), "sb_$1_[REDACTED]")
            .replace(Regex("eyJ[a-zA-Z0-9_-]{10,}\\.[a-zA-Z0-9_-]{10,}\\.[a-zA-Z0-9_-]{5,}"), "[JWT_REDACTED]")
            .replace(Regex("(?i)(apikey|access_token|refresh_token|password)=([^&\\s]+)"), "$1=[REDACTED]")
    }

    private fun persistReport(report: CrashReport) {
        val ctx = appContext ?: return
        runCatching {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SOURCE, report.source)
                .putString(KEY_TYPE, report.errorType)
                .putString(KEY_MESSAGE, report.message)
                .putString(KEY_STACK, report.stackTrace)
                .putString(KEY_THREAD, report.threadName)
                .putLong(KEY_TIMESTAMP, report.timestampMs)
                .commit()
        }
    }

    private fun loadPersistedReport(ctx: Context): CrashReport? {
        return runCatching {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val stack = prefs.getString(KEY_STACK, null).orEmpty()
            if (stack.isBlank()) return null
            CrashReport(
                source = prefs.getString(KEY_SOURCE, "previous_launch").orEmpty(),
                errorType = prefs.getString(KEY_TYPE, "Error").orEmpty(),
                message = prefs.getString(KEY_MESSAGE, "").orEmpty(),
                stackTrace = stack,
                threadName = prefs.getString(KEY_THREAD, "main").orEmpty(),
                timestampMs = prefs.getLong(KEY_TIMESTAMP, System.currentTimeMillis()),
                isFatal = true
            )
        }.getOrNull()
    }
}
