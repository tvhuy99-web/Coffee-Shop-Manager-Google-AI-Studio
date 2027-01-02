package com.fma11y.football.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.fma11y.football.data.AppLogger
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.model.AudioSettings
import com.fma11y.football.model.RenderedCommentary
import com.fma11y.football.model.TtsSettings
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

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
    private val soundPlayer = SoundPreviewPlayer(context, store, manageOwnAudioFocus = false)
    private var isDucked = false
    private var pausedByFocusLoss = false
    private val audioFocusHelper = AudioFocusHelper(
        context = context,
        usage = AudioAttributes.USAGE_GAME,
        contentType = AudioAttributes.CONTENT_TYPE_SPEECH,
        focusGain = AudioManager.AUDIOFOCUS_GAIN,
        onFocusLost = { permanent ->
            mainHandler.post {
                if (!isReleased && !isPaused) {
                    pausedByFocusLoss = !permanent
                    pauseInternal(abandonFocus = permanent)
                } else if (permanent) {
                    pausedByFocusLoss = false
                }
            }
        },
        onDuckChanged = { ducking ->
            mainHandler.post {
                isDucked = ducking
                soundPlayer.setDucking(ducking)
            }
        },
        onFocusGained = {
            mainHandler.post {
                isDucked = false
                soundPlayer.setDucking(false)
                if (!isReleased && pausedByFocusLoss && !isBackgrounded) {
                    pausedByFocusLoss = false
                    resume()
                }
            }
        }
    )
    private val queue = ArrayDeque<RenderedCommentary>()
    private val utteranceCounter = AtomicInteger(1)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isProcessing = false
    private var isPaused = false
    private var isBackgrounded = false
    private var isReleased = false
    private var matchActive = false
    private var currentUtteranceId: String? = null
    private var pendingAdvance: Runnable? = null
    private var atmosphereRunnable: Runnable? = null

    private var sfxPlayedCount = 0
    private var atmosphereBurstCount = 0
    private var peakConcurrentSfx = 0
    private var ttsSpokenCount = 0
    private var ttsErrorCount = 0

    companion object {
        private const val TTS_HEADROOM_PERCENT = 20
        private const val ATMOSPHERE_MIN_DELAY_MS = 7500L
        private const val ATMOSPHERE_MAX_DELAY_MS = 14500L
    }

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
                        ttsErrorCount++
                        if (utteranceId == currentUtteranceId) {
                            mainHandler.post { scheduleNextAfterSpeech() }
                        }
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        ttsErrorCount++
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
        engine.setSpeechRate(cfg.rateFloat.coerceIn(0.5f, 3.0f))
        engine.setPitch(cfg.pitchFloat.coerceIn(0.5f, 2.0f))
    }

    private fun effectiveSfxVolumePercent(audioCfg: AudioSettings, ttsCfg: TtsSettings): Int {
        val ttsVol = ttsCfg.volumePercent.coerceIn(0, 100)
        val maxSfx = (ttsVol - TTS_HEADROOM_PERCENT).coerceAtLeast(0)
        return minOf(audioCfg.effectsVolumePercent.coerceIn(0, 100), maxSfx)
    }

    fun setMatchActive(active: Boolean) {
        matchActive = active
        syncStadiumAtmosphere()
    }

    private fun syncStadiumAtmosphere() {
        val audioCfg = store.loadAudio()
        val ttsCfg = store.loadTts()
        val effSfx = effectiveSfxVolumePercent(audioCfg, ttsCfg)
        val wantAudio = !isReleased &&
            matchActive &&
            !isPaused &&
            !(isBackgrounded && audioCfg.muteInBackground) &&
            audioCfg.enabled &&
            effSfx > 0
        val canAudioRun = wantAudio && audioFocusHelper.requestFocus()

        if (canAudioRun && "murmur" !in audioCfg.mutedSoundIds) {
            soundPlayer.startAmbientBed(effSfx)
        } else {
            soundPlayer.stopAmbientBed()
        }

        if (canAudioRun) {
            if (atmosphereRunnable == null) {
                scheduleNextAtmosphereBurst(initialDelayMs = Random.nextLong(3500L, 6500L))
            }
        } else {
            cancelAtmosphereScheduler()
        }
    }

    private fun scheduleNextAtmosphereBurst(initialDelayMs: Long? = null) {
        cancelAtmosphereScheduler()
        if (isReleased || !matchActive || isPaused) return
        val delay = initialDelayMs ?: Random.nextLong(ATMOSPHERE_MIN_DELAY_MS, ATMOSPHERE_MAX_DELAY_MS)
        val r = Runnable {
            atmosphereRunnable = null
            fireOrganicAtmosphereLayer()
            scheduleNextAtmosphereBurst()
        }
        atmosphereRunnable = r
        mainHandler.postDelayed(r, delay)
    }

    private fun cancelAtmosphereScheduler() {
        atmosphereRunnable?.let { mainHandler.removeCallbacks(it) }
        atmosphereRunnable = null
    }

    private fun fireOrganicAtmosphereLayer() {
        if (isReleased || !matchActive || isPaused) return
        val audioCfg = store.loadAudio()
        val ttsCfg = store.loadTts()
        if (!audioCfg.enabled || (isBackgrounded && audioCfg.muteInBackground)) return
        val effSfx = effectiveSfxVolumePercent(audioCfg, ttsCfg)
        if (effSfx <= 0) return

        val candidates = mutableListOf<Pair<String, Float>>()
        if ("chant" !in audioCfg.mutedSoundIds) {
            candidates.add("chant" to 0.78f)
            candidates.add("chant" to 0.78f)
        }
        if ("drums" !in audioCfg.mutedSoundIds) {
            candidates.add("drums" to 0.74f)
        }
        if ("urge" !in audioCfg.mutedSoundIds) {
            candidates.add("urge" to 0.64f)
        }
        if (candidates.isEmpty()) return

        val (group, scale) = candidates[Random.nextInt(candidates.size)]
        if (soundPlayer.playEventSfx(group, effSfx, scale, null)) {
            atmosphereBurstCount++
            updatePeakSfx()
        }
        if (group == "chant" && "drums" !in audioCfg.mutedSoundIds && Random.nextInt(100) < 40) {
            soundPlayer.playLayeredSfx(
                listOf(SoundPreviewPlayer.SfxLayer("drums", delayMs = 350L, gainScale = 0.68f)),
                effSfx,
                null
            )
            atmosphereBurstCount++
        }
    }

    private fun buildEventSoundLayers(
        item: RenderedCommentary,
        muted: Set<String>
    ): List<SoundPreviewPlayer.SfxLayer> {
        val raw = when (item.soundGroup) {
            "roar" -> listOf(
                SoundPreviewPlayer.SfxLayer("kick", delayMs = 0L, gainScale = 0.88f),
                SoundPreviewPlayer.SfxLayer("roar", delayMs = 90L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("cheer", delayMs = 320L, gainScale = 0.86f),
                SoundPreviewPlayer.SfxLayer("drums", delayMs = 700L, gainScale = 0.76f),
                SoundPreviewPlayer.SfxLayer("chant", delayMs = 1150L, gainScale = 0.74f)
            )
            "post" -> listOf(
                SoundPreviewPlayer.SfxLayer("kick", delayMs = 0L, gainScale = 0.90f),
                SoundPreviewPlayer.SfxLayer("post", delayMs = 70L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("ooh", delayMs = 230L, gainScale = 0.92f),
                SoundPreviewPlayer.SfxLayer("urge", delayMs = 600L, gainScale = 0.68f)
            )
            "ooh" -> listOf(
                SoundPreviewPlayer.SfxLayer("kick", delayMs = 0L, gainScale = 0.85f),
                SoundPreviewPlayer.SfxLayer("ooh", delayMs = 110L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("applause", delayMs = 420L, gainScale = 0.76f)
            )
            "miss" -> listOf(
                SoundPreviewPlayer.SfxLayer("kick", delayMs = 0L, gainScale = 0.85f),
                SoundPreviewPlayer.SfxLayer("miss", delayMs = 110L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("jeers", delayMs = 440L, gainScale = 0.68f)
            )
            "whistle" -> if (item.isMajorEvent) {
                listOf(
                    SoundPreviewPlayer.SfxLayer("whistle", delayMs = 0L, gainScale = 1.0f, isLead = true),
                    SoundPreviewPlayer.SfxLayer("outcry", delayMs = 170L, gainScale = 0.84f),
                    SoundPreviewPlayer.SfxLayer("catcalls", delayMs = 480L, gainScale = 0.68f)
                )
            } else {
                listOf(
                    SoundPreviewPlayer.SfxLayer("whistle", delayMs = 0L, gainScale = 1.0f, isLead = true),
                    SoundPreviewPlayer.SfxLayer("urge", delayMs = 210L, gainScale = 0.62f)
                )
            }
            "longwhistle" -> listOf(
                SoundPreviewPlayer.SfxLayer("longwhistle", delayMs = 0L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("applause", delayMs = 220L, gainScale = 0.88f),
                SoundPreviewPlayer.SfxLayer("cheer", delayMs = 500L, gainScale = 0.82f),
                SoundPreviewPlayer.SfxLayer("chant", delayMs = 950L, gainScale = 0.72f)
            )
            "outcry" -> listOf(
                SoundPreviewPlayer.SfxLayer("whistle", delayMs = 0L, gainScale = 0.85f),
                SoundPreviewPlayer.SfxLayer("outcry", delayMs = 120L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("jeers", delayMs = 360L, gainScale = 0.76f)
            )
            "jeers" -> listOf(
                SoundPreviewPlayer.SfxLayer("jeers", delayMs = 0L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("catcalls", delayMs = 260L, gainScale = 0.78f)
            )
            "header" -> listOf(
                SoundPreviewPlayer.SfxLayer("header", delayMs = 0L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("urge", delayMs = 140L, gainScale = 0.72f)
            )
            "kick", "longkick" -> if (item.priority >= 1) {
                listOf(
                    SoundPreviewPlayer.SfxLayer(item.soundGroup, delayMs = 0L, gainScale = 1.0f, isLead = true),
                    SoundPreviewPlayer.SfxLayer("urge", delayMs = 160L, gainScale = 0.64f)
                )
            } else {
                listOf(SoundPreviewPlayer.SfxLayer(item.soundGroup, delayMs = 0L, gainScale = 0.92f, isLead = true))
            }
            "applause" -> listOf(
                SoundPreviewPlayer.SfxLayer("applause", delayMs = 0L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("cheer", delayMs = 240L, gainScale = 0.74f)
            )
            "cheer" -> listOf(
                SoundPreviewPlayer.SfxLayer("cheer", delayMs = 0L, gainScale = 1.0f, isLead = true),
                SoundPreviewPlayer.SfxLayer("drums", delayMs = 260L, gainScale = 0.72f)
            )
            "urge" -> if (Random.nextInt(100) < 40) {
                listOf(
                    SoundPreviewPlayer.SfxLayer("urge", delayMs = 0L, gainScale = 1.0f, isLead = true),
                    SoundPreviewPlayer.SfxLayer("drums", delayMs = 210L, gainScale = 0.66f)
                )
            } else {
                listOf(SoundPreviewPlayer.SfxLayer("urge", delayMs = 0L, gainScale = 1.0f, isLead = true))
            }
            else -> listOf(SoundPreviewPlayer.SfxLayer(item.soundGroup, delayMs = 0L, gainScale = 1.0f, isLead = true))
        }
        return raw.filter { it.soundId.isNotBlank() && it.soundId !in muted }
    }

    private fun updatePeakSfx() {
        val current = soundPlayer.activeSfxCount()
        if (current > peakConcurrentSfx) peakConcurrentSfx = current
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
        pausedByFocusLoss = false
        pauseInternal(abandonFocus = true)
    }

    private fun pauseInternal(abandonFocus: Boolean) {
        isPaused = true
        cancelPendingAdvance()
        cancelAtmosphereScheduler()
        soundPlayer.stopEventSfx()
        soundPlayer.stopAmbientBed()
        tts?.stop()
        isProcessing = false
        currentUtteranceId = null
        if (abandonFocus) {
            audioFocusHelper.abandonFocus()
        }
    }

    fun resume() {
        if (isReleased) return
        pausedByFocusLoss = false
        isPaused = false
        if (matchActive || queue.isNotEmpty()) {
            audioFocusHelper.requestFocus()
        }
        syncStadiumAtmosphere()
        if (!isProcessing && queue.isNotEmpty()) {
            pumpNext()
        }
    }

    fun skipCurrent() {
        if (isReleased) return
        cancelPendingAdvance()
        soundPlayer.stopEventSfx()
        tts?.stop()
        currentUtteranceId = null
        isProcessing = false
        if (!isPaused) pumpNext()
    }

    fun clearQueue() {
        cancelPendingAdvance()
        queue.clear()
        soundPlayer.stopEventSfx()
        tts?.stop()
        currentUtteranceId = null
        isProcessing = false
    }

    fun onAppBackgrounded() {
        isBackgrounded = true
        val muteInBg = store.loadAudio().muteInBackground
        AppLogger.i("AUDIO", "App backgrounded muteInBg=$muteInBg")
        if (muteInBg) {
            cancelPendingAdvance()
            cancelAtmosphereScheduler()
            soundPlayer.stopEventSfx()
            soundPlayer.stopAmbientBed()
            tts?.stop()
            currentUtteranceId = null
            isProcessing = false
            pausedByFocusLoss = false
            audioFocusHelper.abandonFocus()
        }
    }

    fun onAppForegrounded() {
        isBackgrounded = false
        syncStadiumAtmosphere()
        if (!isReleased && !isPaused && !isProcessing && queue.isNotEmpty()) {
            pumpNext()
        }
    }

    fun pendingCount(): Int = queue.size

    fun telemetrySummary(): String {
        return "ttsSpoken=$ttsSpokenCount ttsErr=$ttsErrorCount sfx=$sfxPlayedCount atmo=$atmosphereBurstCount peakSfx=$peakConcurrentSfx ambient=${soundPlayer.isAmbientRunning()} queue=${queue.size}"
    }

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
            syncStadiumAtmosphere()
            listener?.onMinorInjuryPause(item)
        }

        val audioCfg = store.loadAudio()
        val ttsCfg = store.loadTts()
        val effSfx = effectiveSfxVolumePercent(audioCfg, ttsCfg)
        if (matchActive && !isPaused) {
            syncStadiumAtmosphere()
        }

        val layers = if (
            audioCfg.enabled &&
            effSfx > 0 &&
            !(isBackgrounded && audioCfg.muteInBackground) &&
            item.soundGroup.isNotBlank() &&
            item.soundGroup !in audioCfg.mutedSoundIds
        ) {
            buildEventSoundLayers(item, audioCfg.mutedSoundIds)
        } else {
            emptyList()
        }

        val shouldWait = layers.isNotEmpty() && matchCfg.waitOnSound && item.waitOnSound

        if (shouldWait) {
            sfxPlayedCount += soundPlayer.playLayeredSfx(layers, effSfx) {
                if (!isReleased) {
                    mainHandler.post { speakItem(item) }
                }
            }
            updatePeakSfx()
        } else {
            if (layers.isNotEmpty()) {
                sfxPlayedCount += soundPlayer.playLayeredSfx(layers, effSfx, null)
                updatePeakSfx()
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
        audioFocusHelper.requestFocus()
        val ttsGain = ((ttsCfg.volumePercent.coerceIn(0, 100)) / 100f * if (isDucked) 0.35f else 1.0f).coerceIn(0f, 1f)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, ttsGain)
        }
        val res = engine.speak(item.text, TextToSpeech.QUEUE_FLUSH, params, uid)
        if (res == TextToSpeech.SUCCESS) {
            ttsSpokenCount++
        } else {
            ttsErrorCount++
            AppLogger.w("TTS", "speak_failed res=$res id=$uid")
            scheduleNextAfterSpeech(450L)
        }
    }

    private fun scheduleNextAfterSpeech(overrideDelayMs: Long? = null) {
        if (isReleased) return
        cancelPendingAdvance()
        val rate = store.loadTts().rateFloat.coerceIn(0.5f, 3.0f)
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
        matchActive = false
        pausedByFocusLoss = false
        cancelAtmosphereScheduler()
        clearQueue()
        soundPlayer.release()
        audioFocusHelper.abandonFocus()
        tts?.shutdown()
        tts = null
    }
}
