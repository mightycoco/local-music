package com.localmusic.player.diagnostics

import android.content.Context
import android.content.Intent
import android.os.Process
import android.system.Os
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.system.exitProcess

/**
 * Opt-in diagnostic journal. Exception messages are bounded and common URI forms are redacted.
 * Event names and values must not include media metadata or user content.
 */
object DiagnosticsLog {
    private const val PREFS = "local-music-diagnostics"
    private const val KEY_ENABLED = "logging_enabled"
    private const val FILE_NAME = "diagnostics.log"
    private const val MAX_BYTES = 512 * 1024

    private val lock = Any()
    private val initializationLock = Any()
    private val generation = AtomicLong()
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "LocalMusic-Diagnostics").apply { isDaemon = true }
    }
    @Volatile private var appContext: Context? = null
    @Volatile private var previousHandler: Thread.UncaughtExceptionHandler? = null
    @Volatile private var writeFailed: Boolean = false
    private val timestamp = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)
    }

    fun initialize(context: Context) {
        synchronized(initializationLock) {
            if (appContext != null) return
            appContext = context.applicationContext
            previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler(crashHandler)
        }
        record("app.process_started")
    }

    fun isEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        val application = context.applicationContext
        synchronized(lock) {
            application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, enabled).apply()
        }
        if (enabled) record("diagnostics.enabled")
    }

    fun hasLog(context: Context): Boolean =
        logFile(context).let { it.exists() && it.length() > 0L }

    fun fileInfo(context: Context): String {
        if (writeFailed) return "Could not save diagnostic log"
        val file = logFile(context)
        return if (file.exists() && file.length() > 0L) {
            "Saved log · ${file.length() / 1024L} KB"
        } else {
            "No saved diagnostic log"
        }
    }

    fun clear(context: Context): Boolean = synchronized(lock) {
        generation.incrementAndGet()
        runCatching {
            val file = logFile(context)
            !file.exists() || file.delete()
        }.getOrDefault(false)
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

    /** Record a bounded failure summary without persisting stream URLs or content URIs. */
    fun recordFailure(event: String, error: Throwable) {
        val causeType = error.cause?.javaClass?.simpleName?.take(80) ?: "none"
        record("$event type=${error.javaClass.simpleName.take(80)} cause=$causeType message=${safeExceptionMessage(error)}")
    }

    private fun safeExceptionMessage(error: Throwable): String =
        error.message.orEmpty()
            .replace(Regex("(?i)\\b(?:https?|content|file)://[^\\s)]+"), "<redacted-uri>")
            .replace(Regex("[\\r\\n\\t]"), " ")
            .take(180)
            .ifBlank { "<no-message>" }

    fun record(event: String) {
        val application = appContext ?: return
        val safeEvent = event.replace(Regex("[\\r\\n\\t]"), " ").take(240)
        val acceptedGeneration = generation.get()
        writer.execute {
            synchronized(lock) {
                if (generation.get() != acceptedGeneration || !isEnabled(application)) return@synchronized
                runCatching {
                    appendLocked(application, "${timestamp.get().format(Date())}  $safeEvent\n")
                }.onSuccess {
                    writeFailed = false
                }.onFailure {
                    writeFailed = true
                }
            }
        }
    }

    private fun appendCrash(context: Context, thread: Thread, error: Throwable) {
        synchronized(lock) {
            if (!isEnabled(context)) return
            runCatching {
                val frames = buildString {
                    append("FATAL type=").append(error.javaClass.name)
                    append(" message=").append(safeExceptionMessage(error))
                    error.cause?.let { cause ->
                        append(" cause=").append(cause.javaClass.name)
                        append(" cause_message=").append(safeExceptionMessage(cause))
                    }
                    append(" threadId=").append(thread.id).append('\n')
                    error.stackTrace.take(160).forEach { frame ->
                        append(" at ").append(frame.className).append('.')
                            .append(frame.methodName).append('(')
                            .append(frame.fileName ?: "Unknown Source")
                            .append(':').append(frame.lineNumber).append(")\n")
                    }
                }
                appendLocked(context, "${timestamp.get().format(Date())}  $frames")
            }
        }
    }

    /** Caller holds [lock]. All truncation is byte-based and replacement is atomic. */
    private fun appendLocked(context: Context, content: String) {
        val file = logFile(context)
        file.parentFile?.mkdirs()
        FileOutputStream(file, true).use { output ->
            output.write(content.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        if (file.length() <= MAX_BYTES) return

        val bytes = file.readBytes()
        var start = (bytes.size - MAX_BYTES).coerceAtLeast(0)
        while (start < bytes.size && bytes[start] != '\n'.code.toByte()) start++
        if (start < bytes.size) start++
        val retained = bytes.copyOfRange(start, bytes.size)
        val temporary = File(file.parentFile, "$FILE_NAME.tmp")
        try {
            FileOutputStream(temporary, false).use { output ->
                output.write(retained)
                output.fd.sync()
            }
            Os.rename(temporary.absolutePath, file.absolutePath)
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun logFile(context: Context): File =
        File(context.applicationContext.filesDir, "diagnostics/$FILE_NAME")

    private val crashHandler = Thread.UncaughtExceptionHandler { thread, error ->
        appContext?.let { appendCrash(it, thread, error) }
        val delegate = previousHandler
        if (delegate != null) {
            delegate.uncaughtException(thread, error)
        } else {
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
    }
}
