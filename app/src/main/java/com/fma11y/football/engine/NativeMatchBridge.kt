package com.fma11y.football.engine

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

object NativeMatchBridge {
    private var loadError: String? = null

    private val loaded: Boolean = try {
        System.loadLibrary("football_match_engine")
        true
    } catch (t: Throwable) {
        loadError = "${t.javaClass.simpleName}: ${t.message}"
        false
    }

    fun isAvailable(): Boolean = loaded

    fun lastLoadError(): String? = loadError

    fun safeProtocolVersion(): Int {
        if (!loaded) return -1
        return runCatching { nativeEngineProtocolVersion() }.getOrDefault(-1)
    }

    fun safeBridgeVersion(): Int {
        if (!loaded) return -1
        return runCatching { nativeBridgeVersion() }.getOrDefault(-1)
    }

    external fun nativeBridgeVersion(): Int
    external fun nativeEngineProtocolVersion(): Int
    external fun nativeGetVersionManifestJson(): String?
    external fun nativeSimulateMatchJson(inputJson: String): String?
    external fun nativeSimulateBatchJson(inputsJson: String): String?
    external fun nativeCreateSession(inputJson: String): Long
    external fun nativeSubmitCommandJson(handle: Long, commandJson: String): String?
    external fun nativeAdvanceSession(handle: Long, maxSteps: Int): String?
    external fun nativeAdvanceSessionUntilMs(handle: Long, targetSimTimeMs: Long, maxStepsGuard: Int): String?
    external fun nativeStartNextPeriod(handle: Long): String?
    external fun nativeExportCheckpoint(handle: Long): String?
    external fun nativeImportCheckpoint(checkpointJson: String): Long
    external fun nativeReplayMatchJson(inputJson: String, commandTimelineJson: String): String?
    external fun nativeFinishSession(handle: Long): String?
    external fun nativeDestroySession(handle: Long)
    external fun nativeConvertCm0102AttributesJson(cmJson: String): String?
    external fun nativeConvertCm0102TacticsJson(tacticJson: String): String?
}

/**
 * RAII / [Closeable] wrapper around an interactive native Rust match session handle.
 * Guarantees idempotent teardown via [NativeMatchBridge.nativeDestroySession] so
 * native heap entries cannot leak on exceptions or early exits.
 */
class NativeMatchSession private constructor(
    val handle: Long
) : Closeable {
    private val closed = AtomicBoolean(false)

    val isOpen: Boolean
        get() = !closed.get() && handle > 0L

    fun submitCommandJson(commandJson: String): String? {
        if (!isOpen) return null
        return runCatching { NativeMatchBridge.nativeSubmitCommandJson(handle, commandJson) }.getOrNull()
    }

    fun advance(maxSteps: Int): String? {
        if (!isOpen) return null
        return runCatching { NativeMatchBridge.nativeAdvanceSession(handle, maxSteps) }.getOrNull()
    }

    fun advanceUntilMs(targetSimTimeMs: Long, maxStepsGuard: Int): String? {
        if (!isOpen) return null
        return runCatching {
            NativeMatchBridge.nativeAdvanceSessionUntilMs(handle, targetSimTimeMs, maxStepsGuard)
        }.getOrNull()
    }

    fun startNextPeriod(): String? {
        if (!isOpen) return null
        return runCatching { NativeMatchBridge.nativeStartNextPeriod(handle) }.getOrNull()
    }

    fun exportCheckpoint(): String? {
        if (!isOpen) return null
        return runCatching { NativeMatchBridge.nativeExportCheckpoint(handle) }.getOrNull()
    }

    fun finish(): String? {
        if (!isOpen) return null
        return runCatching { NativeMatchBridge.nativeFinishSession(handle) }.getOrNull()
    }

    override fun close() {
        if (closed.compareAndSet(false, true) && handle > 0L && NativeMatchBridge.isAvailable()) {
            runCatching { NativeMatchBridge.nativeDestroySession(handle) }
        }
    }

    companion object {
        fun create(inputJson: String): NativeMatchSession? {
            if (!NativeMatchBridge.isAvailable()) return null
            val handle = runCatching { NativeMatchBridge.nativeCreateSession(inputJson) }.getOrDefault(0L)
            return if (handle > 0L) NativeMatchSession(handle) else null
        }

        fun fromCheckpoint(checkpointJson: String): NativeMatchSession? {
            if (!NativeMatchBridge.isAvailable()) return null
            val handle = runCatching { NativeMatchBridge.nativeImportCheckpoint(checkpointJson) }.getOrDefault(0L)
            return if (handle > 0L) NativeMatchSession(handle) else null
        }
    }
}
