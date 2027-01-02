package com.fma11y.football.data

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import com.fma11y.football.engine.NativeMatchBridge
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class LogStats(
    val enabled: Boolean,
    val lineCount: Int,
    val crashCount: Int,
    val errorCount: Int,
    val warnCount: Int,
    val metricCount: Int,
    val sizeBytes: Long
)

object AppLogger {
    private const val PREFS_NAME = "fm_a11y_logger_prefs"
    private const val KEY_ENABLED = "logging_enabled"
    private const val LOG_DIR = "logs"
    private const val LOG_FILE = "fm_a11y.log"
    private const val MAX_FILE_BYTES = 2L * 1024L * 1024L
    private const val TRIM_KEEP_BYTES = 1024L * 1024L

    private val lock = Any()
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var crashHandlerInstalled: Boolean = false

    @Volatile
    private var lastScreen: String = "unknown"

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        enabled = prefs.getBoolean(KEY_ENABLED, false)
        installCrashHandler()
        if (enabled) {
            writeRawLine("INFO", "APP", "SESSION_START | ${buildCompactHeader(app)}", syncDisk = false)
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
        writeRawLine("INFO", "LOGGER", "LOGGING_ENABLED | ${buildCompactHeader(app)}", syncDisk = false)
    }

    fun screen(lifecycle: String, screenName: String, detail: String = "") {
        if (!enabled) return
        if (lifecycle == "RESUME" || lifecycle == "CREATE") {
            lastScreen = screenName
        }
        val msg = if (detail.isBlank()) "$lifecycle | screen=$screenName" else "$lifecycle | screen=$screenName | $detail"
        writeRawLine("INFO", "UI", msg, syncDisk = false)
    }

    fun i(tag: String, message: String) {
        if (!enabled) return
        writeRawLine("INFO", tag, message, syncDisk = false)
    }

    fun w(tag: String, message: String) {
        if (!enabled) return
        writeRawLine("WARN", tag, message, syncDisk = false)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (!enabled) return
        val full = if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            "$message | thread=${Thread.currentThread().name} | screen=$lastScreen\n${sw.toString().trimEnd()}"
        } else {
            "$message | thread=${Thread.currentThread().name} | screen=$lastScreen"
        }
        writeRawLine("ERROR", tag, full, syncDisk = true)
    }

    fun metric(tag: String, name: String, value: String) {
        if (!enabled) return
        writeRawLine("METRIC", tag, "$name=$value", syncDisk = false)
    }

    fun event(tag: String, name: String, vararg fields: Pair<String, Any?>) {
        if (!enabled) return
        val body = if (fields.isEmpty()) {
            name
        } else {
            "$name | " + fields.joinToString(" ") { (k, v) -> "$k=${v ?: "null"}" }
        }
        writeRawLine("INFO", tag, body, syncDisk = false)
    }

    inline fun <T> measure(tag: String, opName: String, warnMainThreadMs: Long = 250L, block: () -> T): T {
        if (!isEnabled()) return block()
        val start = SystemClock.elapsedRealtime()
        return try {
            val result = block()
            val elapsed = SystemClock.elapsedRealtime() - start
            val isMain = Looper.myLooper() == Looper.getMainLooper()
            if (isMain && elapsed >= warnMainThreadMs) {
                w(tag, "SLOW_MAIN_OP | op=$opName elapsedMs=$elapsed")
            } else {
                metric(tag, opName, "${elapsed}ms main=$isMain")
            }
            result
        } catch (t: Throwable) {
            val elapsed = SystemClock.elapsedRealtime() - start
            e(tag, "OP_FAILED | op=$opName elapsedMs=$elapsed", t)
            throw t
        }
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

    fun readTailLines(context: Context, maxLines: Int = 40): String {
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
                return LogStats(enabled, 0, 0, 0, 0, 0, 0L)
            }
            val size = f.length()
            var lines = 0
            var crashes = 0
            var errors = 0
            var warns = 0
            var metrics = 0
            runCatching {
                f.useLines { seq ->
                    seq.forEach { line ->
                        lines++
                        when {
                            line.contains(" | CRASH | ") -> crashes++
                            line.contains(" | ERROR | ") -> errors++
                            line.contains(" | WARN | ") -> warns++
                            line.contains(" | METRIC | ") -> metrics++
                        }
                    }
                }
            }
            return LogStats(enabled, lines, crashes, errors, warns, metrics, size)
        }
    }

    fun buildFullDiagnosticReport(context: Context): String {
        val app = context.applicationContext
        appContext = app
        val st = stats(app)
        val ts = synchronized(dateFmt) { dateFmt.format(Date()) }
        val pkgInfo = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
        val versionName = pkgInfo?.versionName ?: "unknown"
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo?.longVersionCode ?: -1L
        } else {
            @Suppress("DEPRECATION")
            pkgInfo?.versionCode?.toLong() ?: -1L
        }

        val am = app.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val a11yEnabled = am?.isEnabled ?: false
        val touchExplore = am?.isTouchExplorationEnabled ?: false

        val rt = Runtime.getRuntime()
        val heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
        val heapMaxMb = rt.maxMemory() / (1024.0 * 1024.0)
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0)
        val freeStorageMb = runCatching {
            val sf = StatFs(app.filesDir.absolutePath)
            sf.availableBytes / (1024.0 * 1024.0)
        }.getOrDefault(-1.0)

        val rustReady = NativeMatchBridge.isAvailable()
        val rustProto = NativeMatchBridge.safeProtocolVersion()
        val rustErr = NativeMatchBridge.lastLoadError() ?: "none"
        val rustManifest = if (rustReady) {
            runCatching { NativeMatchBridge.nativeGetVersionManifestJson() ?: "null" }.getOrElse { "error: ${it.message}" }
        } else {
            "unavailable"
        }

        val dbFile = app.getDatabasePath("fm2026.db")
        val dbInfo = if (dbFile.exists()) {
            String.format(Locale.US, "exists (%.2f MB)", dbFile.length() / (1024.0 * 1024.0))
        } else {
            "not_extracted_yet"
        }

        val settingsStore = SettingsStore(app)
        val ttsCfg = settingsStore.loadTts()
        val audioCfg = settingsStore.loadAudio()
        val dataCfg = settingsStore.loadData()
        val matchCfg = settingsStore.loadMatch()
        val gameCfg = settingsStore.loadGameplay()
        val customSoundCount = runCatching { settingsStore.totalCustomSoundCount() }.getOrDefault(0)
        val careersCount = runCatching { CareerStore(app).loadAll().size }.getOrDefault(0)
        val commRepo = MatchCommentaryRepository(app)
        val commKeys = runCatching { commRepo.eventKeyCount() }.getOrDefault(0)
        val commVariants = runCatching { commRepo.templateCount() }.getOrDefault(0)
        val tacticsCount = runCatching { TacticsRepository.count(app) }.getOrDefault(0)

        val rawLogs = readAll(app)

        return buildString {
            append("=== BÁO CÁO CHẨN ĐOÁN TOÀN HỆ THỐNG — QUẢN LÝ BÓNG ĐÁ A11Y ===\n")
            append("Thời điểm xuất báo cáo: $ts (${TimeZone.getDefault().id})\n\n")

            append("[1. ỨNG DỤNG & THIẾT BỊ]\n")
            append("Package: ${app.packageName}\n")
            append("Version: $versionName (code=$versionCode)\n")
            append("Device: ${Build.MANUFACTURER} ${Build.MODEL} (brand=${Build.BRAND}, board=${Build.BOARD})\n")
            append("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
            append("Supported ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}\n")
            append("Locale: ${Locale.getDefault().toLanguageTag()}\n")
            append("Accessibility: enabled=$a11yEnabled, touchExploration(TalkBack)=$touchExplore\n")
            append("LastActiveScreen: $lastScreen\n\n")

            append("[2. BỘ NHỚ & LƯU TRỮ]\n")
            append(String.format(Locale.US, "JVM Heap: %.1f MB / %.1f MB\n", heapUsedMb, heapMaxMb))
            append(String.format(Locale.US, "Native Heap: %.1f MB\n", nativeHeapMb))
            append(String.format(Locale.US, "Internal Storage Free: %.1f MB\n\n", freeStorageMb))

            append("[3. LÕI MÔ PHỎNG RUST V4]\n")
            append("Native Library Loaded: $rustReady\n")
            append("Protocol Version: $rustProto\n")
            append("Load Error: $rustErr\n")
            append("Version Manifest: $rustManifest\n\n")

            append("[4. DỮ LIỆU & TÀI NGUYÊN]\n")
            append("WorldCatalog: nations=${WorldCatalog.nations.size}, playable=${WorldCatalog.playableNations.size}, divisions=${WorldCatalog.divisions.size}, clubs=${WorldCatalog.clubs.size}\n")
            append("SQLite fm2026.db: $dbInfo\n")
            append("Tactics Presets: $tacticsCount\n")
            append("Commentary Templates: keys=$commKeys, variants=$commVariants\n")
            append("Custom Sound Files: $customSoundCount\n")
            append("Saved Careers: $careersCount\n\n")

            append("[5. CẤU HÌNH HIỆN TẠI]\n")
            append("TTS: engine=${ttsCfg.enginePackage.ifBlank { "default" }}, lang=${ttsCfg.languageTag}, voice=${ttsCfg.voiceName.ifBlank { "default" }}, vol=${ttsCfg.volumePercent}%, rate=${ttsCfg.rateFloat}, pitch=${ttsCfg.pitchFloat}\n")
            append("Audio: enabled=${audioCfg.enabled}, earcons=${audioCfg.uiEarconsEnabled}, muteBg=${audioCfg.muteInBackground}, vol=${audioCfg.effectsVolumePercent}%, mutedCount=${audioCfg.mutedSoundIds.size}\n")
            append("Data: season=${dataCfg.defaultSeason}, dbSize=${dataCfg.databaseSize.key}, autoSave=${dataCfg.autoSave.key}, keep3Backups=${dataCfg.keepThreeBackups}, baseUriSet=${dataCfg.baseDataUri.isNotBlank()}\n")
            append("Match: commentary=${matchCfg.commentaryLevel.key}, waitOnSound=${matchCfg.waitOnSound}, pauseMinorInjury=${matchCfg.pauseMinorInjury}, keepScreenOn=${matchCfg.keepScreenOn}, fasterDays=${matchCfg.fasterEmptyDays}\n")
            append("Gameplay: currency=${gameCfg.currency.key}, wage=${gameCfg.wagePeriod.key}, profile=${gameCfg.profileReadMode.key}, mask=${gameCfg.attributeMasking}, ratingDecimals=${gameCfg.ratingDecimals}\n\n")

            append("[6. THỐNG KÊ NHẬT KÝ]\n")
            append("Logging Enabled: ${st.enabled}\n")
            append(String.format(Locale.US, "Lines: %d | CRASH: %d | ERROR: %d | WARN: %d | METRIC: %d | Size: %.1f KB\n\n", st.lineCount, st.crashCount, st.errorCount, st.warnCount, st.metricCount, st.sizeBytes / 1024.0))

            append("[7. NHẬT KÝ CHI TIẾT THEO THỜI GIAN]\n")
            if (rawLogs.isBlank()) {
                append("(Chưa có dòng nhật ký nào được ghi.)\n")
            } else {
                append(rawLogs)
                if (!rawLogs.endsWith("\n")) append("\n")
            }
        }
    }

    private fun installCrashHandler() {
        if (crashHandlerInstalled) return
        synchronized(lock) {
            if (crashHandlerInstalled) return
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                if (enabled) {
                    val rt = Runtime.getRuntime()
                    val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
                    val maxMb = rt.maxMemory() / (1024L * 1024L)
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    writeRawLine(
                        "CRASH",
                        "UNCAUGHT",
                        "thread=${thread.name} screen=$lastScreen heap=${usedMb}/${maxMb}MB\n${sw.toString().trimEnd()}",
                        syncDisk = true
                    )
                }
                prev?.uncaughtException(thread, throwable)
            }
            crashHandlerInstalled = true
        }
    }

    private fun buildCompactHeader(app: Context): String {
        val ver = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "unknown"
        }.getOrDefault("unknown")
        val abis = Build.SUPPORTED_ABIS.joinToString(",")
        val rustReady = NativeMatchBridge.isAvailable()
        val proto = NativeMatchBridge.safeProtocolVersion()
        return "app=$ver device=${Build.MANUFACTURER} ${Build.MODEL} android=${Build.VERSION.RELEASE}(SDK${Build.VERSION.SDK_INT}) abi=$abis rust=$rustReady(v$proto)"
    }

    private fun writeRawLine(level: String, tag: String, message: String, syncDisk: Boolean) {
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
                    if (syncDisk) {
                        out.flush()
                        runCatching { out.fd.sync() }
                    }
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
