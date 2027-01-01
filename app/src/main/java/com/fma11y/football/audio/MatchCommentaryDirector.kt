package com.fma11y.football.audio

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.fma11y.football.data.AppLogger
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.model.RenderedCommentary
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class MatchCommentaryDirector(
    private val context: Context,
    private val store: SettingsStore,
    private val listener: Listener? = null
) {
    interface Listener {
        fun onItemStarted(item: RenderedCommentary)
        fun onMinorInjuryPause(item: RenderedCommentary)
        fun onQueueIdle()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val soundPlayer = SoundPreviewPlayer(context, store)
    private val queue = ArrayDeque<RenderedCommentary>()
    private val utteranceCounter = AtomicInteger(1)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isProcessing = false
    private var isPaused = false
    private var isBackgrounded = false
    private var isReleased = false
    private var currentUtteranceId: String? = null
    private var pendingAdvance: Runnable? = null

    init {
        initTts()
    }

    private fun initTts() {
        val ttsSettings = store.loadTts()
        val initListener = TextToSpeech.OnInitListener { status ->
            if (isReleased) return@OnInitListener
            ttsReady = status == TextToSpeech.SUCCESS
            AppLogger.event("TTS", "init", "success" to ttsReady, "status" to status, "engine" to ttsSettings.enginePackage.ifBlank { "default" })
            if (ttsReady) {
                applyTtsSettings()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == currentUtteranceId) {
                            mainHandler.post { scheduleNextAfterSpeech() }
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == currentUtteranceId) {
                            mainHandler.post { scheduleNextAfterSpeech() }
                        }
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        AppLogger.w("TTS", "utterance_error id=$utteranceId code=$errorCode")
                        if (utteranceId == currentUtteranceId) {
                            mainHandler.post { scheduleNextAfterSpeech() }
                        }
                    }
                })
                if (!isPaused && !isProcessing && queue.isNotEmpty()) {
                    mainHandler.post { pumpNext() }
                }
            }
        }
        tts = if (ttsSettings.enginePackage.isNotBlank()) {
            TextToSpeech(context, initListener, ttsSettings.enginePackage)
        } else {
            TextToSpeech(context, initListener)
        }
    }

    fun applyTtsSettings() {
        val engine = tts ?: return
        val cfg = store.loadTts()
        val locale = Locale.forLanguageTag(cfg.languageTag.ifBlank { "vi-VN" })
        engine.language = locale
        if (cfg.voiceName.isNotBlank()) {
            val match = runCatching { engine.voices }.getOrNull()?.firstOrNull { it.name == cfg.voiceName }
            if (match != null) engine.voice = match
        }
        engine.setSpeechRate(cfg.rateFloat.coerceIn(0.5f, 2.5f))
        engine.setPitch(cfg.pitchFloat.coerceIn(0.5f, 2.0f))
    }

    fun enqueue(items: List<RenderedCommentary>) {
        if (isReleased || items.isEmpty()) return
        items.forEach { queue.addLast(it) }
        if (!isPaused && !isProcessing) {
            pumpNext()
        }
    }

    fun enqueueSingle(item: RenderedCommentary) {
        enqueue(listOf(item))
    }

    fun pause() {
        isPaused = true
        cancelPendingAdvance()
        soundPlayer.stop()
        tts?.stop()
        isProcessing = false
        currentUtteranceId = null
    }

    fun resume() {
        if (isReleased) return
        isPaused = false
        if (!isProcessing && queue.isNotEmpty()) {
            pumpNext()
        }
    }

    fun skipCurrent() {
        if (isReleased) return
        cancelPendingAdvance()
        soundPlayer.stop()
        tts?.stop()
        currentUtteranceId = null
        isProcessing = false
        if (!isPaused) pumpNext()
    }

    fun clearQueue() {
        cancelPendingAdvance()
        queue.clear()
        soundPlayer.stop()
        tts?.stop()
        currentUtteranceId = null
        isProcessing = false
    }

    fun onAppBackgrounded() {
        isBackgrounded = true
        AppLogger.i("AUDIO", "App backgrounded muteInBg=${store.loadAudio().muteInBackground}")
        if (store.loadAudio().muteInBackground) {
            soundPlayer.stop()
        }
    }

    fun onAppForegrounded() {
        isBackgrounded = false
    }

    fun pendingCount(): Int = queue.size

    private fun pumpNext() {
        if (isReleased || isPaused) {
            isProcessing = false
            return
        }
        val item = queue.pollFirst()
        if (item == null) {
            isProcessing = false
            listener?.onQueueIdle()
            return
        }
        isProcessing = true
        listener?.onItemStarted(item)

        val matchCfg = store.loadMatch()
        if (item.isMinorInjury && matchCfg.pauseMinorInjury) {
            isPaused = true
            listener?.onMinorInjuryPause(item)
        }

        val audioCfg = store.loadAudio()
        val canPlaySound = audioCfg.enabled &&
            !(isBackgrounded && audioCfg.muteInBackground) &&
            item.soundGroup.isNotBlank() &&
            item.soundGroup !in audioCfg.mutedSoundIds

        val shouldWait = canPlaySound && matchCfg.waitOnSound && item.waitOnSound

        if (shouldWait) {
            soundPlayer.playGroup(item.soundGroup, audioCfg.effectsVolumePercent) {
                if (!isReleased) {
                    mainHandler.post { speakItem(item) }
                }
            }
        } else {
            if (canPlaySound) {
                soundPlayer.playGroup(item.soundGroup, audioCfg.effectsVolumePercent, null)
            }
            speakItem(item)
        }
    }

    private fun speakItem(item: RenderedCommentary) {
        if (isReleased) return
        val engine = tts
        val ttsCfg = store.loadTts()
        if (!ttsReady || engine == null || ttsCfg.volumePercent <= 0) {
            scheduleNextAfterSpeech(450L)
            return
        }
        applyTtsSettings()
        val uid = "fm_comm_${utteranceCounter.getAndIncrement()}"
        currentUtteranceId = uid
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (ttsCfg.volumePercent.coerceIn(0, 100)) / 100f)
        }
        val res = engine.speak(item.text, TextToSpeech.QUEUE_FLUSH, params, uid)
        if (res != TextToSpeech.SUCCESS) {
            scheduleNextAfterSpeech(450L)
        }
    }

    private fun scheduleNextAfterSpeech(overrideDelayMs: Long? = null) {
        if (isReleased) return
        cancelPendingAdvance()
        val rate = store.loadTts().rateFloat.coerceIn(0.5f, 2.5f)
        val delayMs = overrideDelayMs ?: (140f / rate).toLong().coerceIn(60L, 260L)
        val r = Runnable {
            isProcessing = false
            if (!isPaused) {
                pumpNext()
            }
        }
        pendingAdvance = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun cancelPendingAdvance() {
        pendingAdvance?.let { mainHandler.removeCallbacks(it) }
        pendingAdvance = null
    }

    fun release() {
        isReleased = true
        clearQueue()
        soundPlayer.release()
        tts?.shutdown()
        tts = null
    }
}
