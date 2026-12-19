package com.localmusic.player.diagnostics

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small opt-in diagnostic journal. It deliberately records event names, not media URLs,
 * station metadata, device names, or other user content.
 */
object DiagnosticsLog {
    private const val PREFS = "local-music-diagnostics"
    private const val KEY_ENABLED = "logging_enabled"
    private const val FILE_NAME = "diagnostics.log"
    private const val MAX_BYTES = 512 * 1024
    private val lock = Any()
    @Volatile private var appContext: Context? = null
    @Volatile private var previousHandler: Thread.UncaughtExceptionHandler? = null
    private val timestamp = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)
    }

    fun initialize(context: Context) {
        val application = context.applicationContext
        val firstInitialization = appContext == null
        appContext = application
        synchronized(this) {
            if (Thread.getDefaultUncaughtExceptionHandler() !== crashHandler) {
                previousHandler = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler(crashHandler)
            }
        }
        if (firstInitialization) record("app.process_started")
    }

    fun isEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) record(context, "diagnostics.enabled")
    }

    fun hasLog(context: Context): Boolean = logFile(context).let { it.exists() && it.length() > 0L }

    fun fileInfo(context: Context): String {
        val file = logFile(context)
        return if (file.exists() && file.length() > 0L) {
            "Saved log · ${file.length() / 1024L} KB"
        } else {
            "No saved diagnostic log"
        }
    }

    fun clear(context: Context): Boolean = synchronized(lock) {
        runCatching { logFile(context).delete() || !logFile(context).exists() }.getOrDefault(false)
    }

    fun openInEditor(context: Context) {
        val file = logFile(context)
        check(file.exists() && file.length() > 0L) { "No diagnostic log is available." }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.diagnostics",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/plain")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open diagnostic log"))
    }

    fun record(event: String) {
        appContext?.let { record(it, event) }
    }

    fun record(context: Context, event: String) {
        val application = context.applicationContext
        if (!isEnabled(application)) return
        val safeEvent = event.replace(Regex("[\\r\\n\\t]"), " ").take(240)
        append(application, "${timestamp.get().format(Date())}  $safeEvent\n")
    }

    private fun append(context: Context, content: String) = synchronized(lock) {
        runCatching {
            val file = logFile(context)
            file.parentFile?.mkdirs()
            file.appendText(content, Charsets.UTF_8)
            if (file.length() > MAX_BYTES) {
                val text = file.readText(Charsets.UTF_8)
                val keepFrom = (text.length - MAX_BYTES).coerceAtLeast(0)
                val newline = text.indexOf('\n', keepFrom)
                file.writeText(text.substring(if (newline >= 0) newline + 1 else keepFrom), Charsets.UTF_8)
            }
        }
    }

    private fun appendCrash(context: Context, thread: Thread, error: Throwable) {
        synchronized(lock) {
            if (!isEnabled(context)) return@synchronized
            runCatching {
                val stack = error.stackTraceToString()
                    .replace(Regex("https?://[^\\s)]+")) { match ->
                        match.value.substringBefore('?').substringBefore('#')
                    }
                    .take(64 * 1024)
                append(context, "${timestamp.get().format(Date())}  FATAL thread=${thread.name}\n$stack\n")
            }
        }
    }

    private fun logFile(context: Context): File = File(context.filesDir, "diagnostics/$FILE_NAME")

    private val crashHandler = Thread.UncaughtExceptionHandler { thread, error ->
        appContext?.let { appendCrash(it, thread, error) }
        previousHandler?.uncaughtException(thread, error)
    }
}
