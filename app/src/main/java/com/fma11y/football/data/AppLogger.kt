package com.fma11y.football.data

import android.content.Context
import android.os.Build
import com.fma11y.football.engine.NativeMatchBridge
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogStats(
    val enabled: Boolean,
    val lineCount: Int,
    val sizeBytes: Long
)

object AppLogger {
    private const val PREFS_NAME = "fm_a11y_logger_prefs"
    private const val KEY_ENABLED = "logging_enabled"
    private const val LOG_DIR = "logs"
    private const val LOG_FILE = "fm_a11y.log"
    private const val MAX_FILE_BYTES = 1024L * 1024L
    private const val TRIM_KEEP_BYTES = 512L * 1024L

    private val lock = Any()
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var crashHandlerInstalled: Boolean = false

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        enabled = prefs.getBoolean(KEY_ENABLED, false)
        installCrashHandler()
        if (enabled) {
            writeRawLine("INFO", "APP", buildSessionHeader(app))
        }
    }

    fun isEnabled(): Boolean = enabled

    fun setEnabled(context: Context, value: Boolean) {
        val app = context.applicationContext
        appContext = app
        synchronized(lock) {
            if (!value) {
                enabled = false
                app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_ENABLED, false)
                    .apply()
                return
            }
            enabled = true
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, true)
                .apply()
        }
        writeRawLine("INFO", "LOGGER", "Bật ghi nhật ký | ${buildSessionHeader(app)}")
    }

    fun i(tag: String, message: String) {
        if (!enabled) return
        writeRawLine("INFO", tag, message)
    }

    fun w(tag: String, message: String) {
        if (!enabled) return
        writeRawLine("WARN", tag, message)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (!enabled) return
        val full = if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            "$message\n${sw.toString().trimEnd()}"
        } else {
            message
        }
        writeRawLine("ERROR", tag, full)
    }

    fun metric(tag: String, name: String, value: String) {
        if (!enabled) return
        writeRawLine("METRIC", tag, "$name=$value")
    }

    fun clear(context: Context) {
        val app = context.applicationContext
        appContext = app
        synchronized(lock) {
            val f = logFile(app)
            if (f.exists()) {
                f.delete()
            }
        }
    }

    fun readAll(context: Context): String {
        val app = context.applicationContext
        appContext = app
        synchronized(lock) {
            val f = logFile(app)
            if (!f.exists()) return ""
            return runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
        }
    }

    fun readTailLines(context: Context, maxLines: Int = 35): String {
        val text = readAll(context)
        if (text.isBlank()) return ""
        val lines = text.lines().filter { it.isNotEmpty() }
        if (lines.size <= maxLines) return lines.joinToString("\n")
        return lines.takeLast(maxLines).joinToString("\n")
    }

    fun stats(context: Context): LogStats {
        val app = context.applicationContext
        appContext = app
        synchronized(lock) {
            val f = logFile(app)
            if (!f.exists()) {
                return LogStats(enabled = enabled, lineCount = 0, sizeBytes = 0L)
            }
            val size = f.length()
            val lines = runCatching { f.useLines { seq -> seq.count() } }.getOrDefault(0)
            return LogStats(enabled = enabled, lineCount = lines, sizeBytes = size)
        }
    }

    private fun installCrashHandler() {
        if (crashHandlerInstalled) return
        synchronized(lock) {
            if (crashHandlerInstalled) return
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                if (enabled) {
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    writeRawLine("CRASH", "UNCAUGHT", "Thread=${thread.name}\n${sw.toString().trimEnd()}")
                }
                prev?.uncaughtException(thread, throwable)
            }
            crashHandlerInstalled = true
        }
    }

    private fun buildSessionHeader(app: Context): String {
        val ver = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "unknown"
        }.getOrDefault("unknown")
        val abis = Build.SUPPORTED_ABIS.joinToString(",")
        val rustReady = NativeMatchBridge.isAvailable()
        val proto = NativeMatchBridge.safeProtocolVersion()
        return "App=$ver | Device=${Build.MANUFACTURER} ${Build.MODEL} | Android=${Build.VERSION.RELEASE}(SDK ${Build.VERSION.SDK_INT}) | ABI=$abis | Rust=$rustReady(v$proto)"
    }

    private fun writeRawLine(level: String, tag: String, message: String) {
        if (!enabled) return
        val app = appContext ?: return
        synchronized(lock) {
            if (!enabled) return
            runCatching {
                val f = logFile(app)
                f.parentFile?.mkdirs()
                if (f.exists() && f.length() > MAX_FILE_BYTES) {
                    trimLogFile(f)
                }
                val ts = synchronized(dateFmt) { dateFmt.format(Date()) }
                val line = "$ts | $level | $tag | $message\n"
                FileOutputStream(f, true).use { out ->
                    out.write(line.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    private fun trimLogFile(file: File) {
        val bytes = file.readBytes()
        if (bytes.size <= TRIM_KEEP_BYTES) return
        val start = (bytes.size - TRIM_KEEP_BYTES.toInt()).coerceAtLeast(0)
        var newlineIdx = start
        while (newlineIdx < bytes.size && bytes[newlineIdx] != '\n'.code.toByte()) {
            newlineIdx++
        }
        val sliceStart = if (newlineIdx + 1 < bytes.size) newlineIdx + 1 else start
        file.writeBytes(bytes.copyOfRange(sliceStart, bytes.size))
    }

    private fun logFile(app: Context): File = File(File(app.filesDir, LOG_DIR), LOG_FILE)
}
