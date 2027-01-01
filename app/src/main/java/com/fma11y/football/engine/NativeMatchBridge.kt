package com.fma11y.football.engine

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

    external fun nativeEngineProtocolVersion(): Int
    external fun nativeGetVersionManifestJson(): String
    external fun nativeSimulateMatchJson(inputJson: String): String
    external fun nativeSimulateBatchJson(inputsJson: String): String
    external fun nativeCreateSession(inputJson: String): Long
    external fun nativeSubmitCommandJson(handle: Long, commandJson: String): String
    external fun nativeAdvanceSession(handle: Long, maxSteps: Int): String
    external fun nativeAdvanceSessionUntilMs(handle: Long, targetSimTimeMs: Long, maxStepsGuard: Int): String
    external fun nativeStartNextPeriod(handle: Long): String
    external fun nativeFinishSession(handle: Long): String
    external fun nativeDestroySession(handle: Long)
    external fun nativeConvertCm0102AttributesJson(cmJson: String): String
    external fun nativeConvertCm0102TacticsJson(tacticJson: String): String
}
