package com.fma11y.football.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import com.fma11y.football.data.AppLogger
import com.fma11y.football.data.SettingsStore
import com.fma11y.football.model.SoundCatalog
import com.fma11y.football.model.SoundEntry
import java.io.File
import kotlin.random.Random

class SoundPreviewPlayer(
    private val context: Context,
    private val store: SettingsStore,
    private val manageOwnAudioFocus: Boolean = true
) {
    data class SfxLayer(
        val soundId: String,
        val delayMs: Long = 0L,
        val gainScale: Float = 1.0f,
        val isLead: Boolean = false
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var playingId: String? = null
    private var pendingTimeout: Runnable? = null
    private val lastVariantByGroup = mutableMapOf<String, String>()

    private var ambientPlayer: MediaPlayer? = null
    private var ambientVolumePercent: Int = 60
    private var ambientSourceLabel: String = ""

    private val activeSfxPlayers = mutableListOf<MediaPlayer>()
    private val sfxTimeouts = mutableMapOf<MediaPlayer, Runnable>()
    private val pendingLayerRunnables = mutableListOf<Runnable>()

    private var isDucked: Boolean = false
    private var previewBaseVolume: Float = 1.0f
    private val audioFocusHelper: AudioFocusHelper? = if (manageOwnAudioFocus) {
        AudioFocusHelper(
            context = context,
            usage = AudioAttributes.USAGE_GAME,
            contentType = AudioAttributes.CONTENT_TYPE_SONIFICATION,
            focusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            onFocusLost = { _ ->
                mainHandler.post {
                    stop()
                    stopAmbientBed()
                }
            },
            onDuckChanged = { ducking ->
                mainHandler.post { setDucking(ducking) }
            }
        )
    } else {
        null
    }

    companion object {
        private const val MAX_CONCURRENT_SFX = 8
        private const val AMBIENT_GROUP_ID = "murmur"
        private const val AMBIENT_STEADY_GAIN = 0.62f
        private const val DUCK_GAIN_SCALE = 0.25f
    }

    fun setDucking(ducking: Boolean) {
        if (isDucked == ducking) return
        isDucked = ducking
        ambientPlayer?.let { applyAmbientGain(it) }
        val scale = if (isDucked) DUCK_GAIN_SCALE else 1.0f
        val gain = (previewBaseVolume * scale).coerceIn(0f, 1f)
        mediaPlayer?.let { runCatching { it.setVolume(gain, gain) } }
    }

    fun togglePreview(entry: SoundEntry, volumePercent: Int): Boolean {
        if (playingId == entry.id) {
            stop()
            return true
        }
        return playGroup(entry.id, volumePercent, null)
    }

    fun togglePreviewVariant(
        uniqueKey: String,
        entry: SoundEntry,
        customFile: File?,
        volumePercent: Int
    ): Boolean {
        if (playingId == uniqueKey) {
            stop()
            return true
        }
        stop()
        val volume = (volumePercent.coerceIn(0, 100)) / 100f
        if (customFile != null && customFile.exists()) {
            return playWithMediaPlayerPath(uniqueKey, customFile.absolutePath, volume, null)
        }
        val ok = playFromAssets(entry, volume, null)
        if (ok) playingId = uniqueKey
        return ok
    }

    fun playGroup(
        soundId: String,
        volumePercent: Int,
        onComplete: (() -> Unit)? = null
    ): Boolean {
        stop()
        val entry = SoundCatalog.entryById[soundId]
        if (entry == null) {
            onComplete?.invoke()
            return false
        }
        val volume = (volumePercent.coerceIn(0, 100)) / 100f
        val customFiles = store.customSoundFiles(entry.id)
        if (customFiles.isNotEmpty()) {
            val chosen = pickVariant(entry.id, customFiles)
            return playWithMediaPlayerPath(entry.id, chosen.absolutePath, volume, onComplete)
        }
        return playFromAssets(entry, volume, onComplete)
    }

    fun startAmbientBed(volumePercent: Int): Boolean {
        ambientVolumePercent = volumePercent.coerceIn(0, 100)
        val existing = ambientPlayer
        if (existing != null) {
            applyAmbientGain(existing)
            if (!existing.isPlaying) {
                runCatching { existing.start() }
            }
            return true
        }
        val entry = SoundCatalog.entryById[AMBIENT_GROUP_ID] ?: return false
        val customFiles = store.customSoundFiles(entry.id)
        return try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                if (customFiles.isNotEmpty()) {
                    val chosen = pickVariant(entry.id, customFiles)
                    ambientSourceLabel = "custom:${chosen.name}"
                    setDataSource(chosen.absolutePath)
                } else {
                    ambientSourceLabel = "asset:${entry.fileName}"
                    val afd = context.assets.openFd("sounds/${entry.fileName}")
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                }
                isLooping = true
                setOnErrorListener { _, what, extra ->
                    AppLogger.w("AUDIO", "ambient_error what=$what extra=$extra src=$ambientSourceLabel")
                    stopAmbientBed()
                    true
                }
                prepare()
                applyAmbientGain(this)
                start()
            }
            ambientPlayer = mp
            AppLogger.event("AUDIO", "ambient_start", "src" to ambientSourceLabel, "sfxCap" to ambientVolumePercent)
            true
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "startAmbientBed failed src=$ambientSourceLabel", t)
            stopAmbientBed()
            false
        }
    }

    fun updateAmbientVolume(volumePercent: Int) {
        val clamped = volumePercent.coerceIn(0, 100)
        if (ambientVolumePercent == clamped) return
        ambientVolumePercent = clamped
        ambientPlayer?.let { applyAmbientGain(it) }
    }

    fun isAmbientRunning(): Boolean {
        return runCatching { ambientPlayer?.isPlaying == true }.getOrDefault(false)
    }

    fun activeSfxCount(): Int = activeSfxPlayers.size

    fun stopAmbientBed() {
        val mp = ambientPlayer ?: return
        ambientPlayer = null
        try {
            if (mp.isPlaying) mp.stop()
        } catch (_: Exception) {}
        try {
            mp.release()
        } catch (_: Exception) {}
        AppLogger.event("AUDIO", "ambient_stop", "src" to ambientSourceLabel)
    }

    private fun applyAmbientGain(mp: MediaPlayer) {
        val base = (ambientVolumePercent.coerceIn(0, 100)) / 100f
        val duckScale = if (isDucked) DUCK_GAIN_SCALE else 1.0f
        val gain = (base * AMBIENT_STEADY_GAIN * duckScale).coerceIn(0f, 1f)
        runCatching { mp.setVolume(gain, gain) }
    }

    fun playLayeredSfx(
        layers: List<SfxLayer>,
        baseVolumePercent: Int,
        onLeadComplete: (() -> Unit)? = null
    ): Int {
        if (layers.isEmpty()) {
            onLeadComplete?.invoke()
            return 0
        }
        var leadFired = false
        val finishLeadOnce = {
            if (!leadFired) {
                leadFired = true
                onLeadComplete?.invoke()
            }
        }
        val leadLayer = layers.firstOrNull { it.isLead } ?: layers.first()
        var startedCount = 0
        for (layer in layers) {
            val callback = if (layer === leadLayer && onLeadComplete != null) finishLeadOnce else null
            if (layer.delayMs <= 0L) {
                if (playEventSfx(layer.soundId, baseVolumePercent, layer.gainScale, callback)) {
                    startedCount++
                }
            } else {
                var ref: Runnable? = null
                val r = Runnable {
                    ref?.let { pendingLayerRunnables.remove(it) }
                    playEventSfx(layer.soundId, baseVolumePercent, layer.gainScale, callback)
                }
                ref = r
                pendingLayerRunnables.add(r)
                mainHandler.postDelayed(r, layer.delayMs)
                startedCount++
            }
        }
        return startedCount
    }

    fun playEventSfx(
        soundId: String,
        volumePercent: Int,
        gainScale: Float = 1.0f,
        onComplete: (() -> Unit)? = null
    ): Boolean {
        if (soundId == AMBIENT_GROUP_ID && isAmbientRunning()) {
            onComplete?.invoke()
            return true
        }
        val entry = SoundCatalog.entryById[soundId]
        if (entry == null) {
            onComplete?.invoke()
            return false
        }
        while (activeSfxPlayers.size >= MAX_CONCURRENT_SFX) {
            releaseSfxPlayer(activeSfxPlayers.first())
        }
        val duckScale = if (isDucked) DUCK_GAIN_SCALE else 1.0f
        val volume = ((volumePercent.coerceIn(0, 100)) / 100f * gainScale * duckScale).coerceIn(0f, 1f)
        if (volume <= 0.001f) {
            onComplete?.invoke()
            return false
        }
        val customFiles = store.customSoundFiles(entry.id)
        return try {
            var completed = false
            var holder: MediaPlayer? = null
            val finishOnce = {
                if (!completed) {
                    completed = true
                    holder?.let { clearSfxTimeout(it) }
                    onComplete?.invoke()
                }
            }
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                if (customFiles.isNotEmpty()) {
                    val chosen = pickVariant(entry.id, customFiles)
                    setDataSource(chosen.absolutePath)
                } else {
                    val afd = context.assets.openFd("sounds/${entry.fileName}")
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                }
                setVolume(volume, volume)
                setOnCompletionListener { player ->
                    releaseSfxPlayer(player)
                    finishOnce()
                }
                setOnErrorListener { player, what, extra ->
                    AppLogger.w("AUDIO", "sfx_error id=$soundId what=$what extra=$extra")
                    releaseSfxPlayer(player)
                    finishOnce()
                    true
                }
                prepare()
                start()
            }
            holder = mp
            activeSfxPlayers.add(mp)
            if (onComplete != null) {
                val delayMs = mp.duration.coerceIn(300, 2600).toLong() + 250L
                val r = Runnable { finishOnce() }
                sfxTimeouts[mp] = r
                mainHandler.postDelayed(r, delayMs)
            }
            true
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "playEventSfx failed id=$soundId", t)
            onComplete?.invoke()
            false
        }
    }

    private fun clearSfxTimeout(mp: MediaPlayer) {
        sfxTimeouts.remove(mp)?.let { mainHandler.removeCallbacks(it) }
    }

    private fun releaseSfxPlayer(mp: MediaPlayer) {
        clearSfxTimeout(mp)
        activeSfxPlayers.remove(mp)
        try {
            if (mp.isPlaying) mp.stop()
        } catch (_: Exception) {}
        try {
            mp.release()
        } catch (_: Exception) {}
    }

    fun stopEventSfx() {
        val pendingSnapshot = pendingLayerRunnables.toList()
        pendingSnapshot.forEach { mainHandler.removeCallbacks(it) }
        pendingLayerRunnables.clear()
        val snapshot = activeSfxPlayers.toList()
        snapshot.forEach { releaseSfxPlayer(it) }
        activeSfxPlayers.clear()
        sfxTimeouts.values.forEach { mainHandler.removeCallbacks(it) }
        sfxTimeouts.clear()
    }

    private fun pickVariant(groupId: String, files: List<File>): File {
        if (files.size == 1) return files.first()
        val last = lastVariantByGroup[groupId]
        val candidates = files.filter { it.name != last }.ifEmpty { files }
        val chosen = candidates[Random.nextInt(candidates.size)]
        lastVariantByGroup[groupId] = chosen.name
        return chosen
    }

    private fun playWithMediaPlayerPath(
        id: String,
        path: String,
        volume: Float,
        onComplete: (() -> Unit)?
    ): Boolean {
        if (audioFocusHelper != null && !audioFocusHelper.requestFocus()) {
            onComplete?.invoke()
            return false
        }
        previewBaseVolume = volume
        val effectiveVolume = (volume * if (isDucked) DUCK_GAIN_SCALE else 1.0f).coerceIn(0f, 1f)
        return try {
            var completed = false
            val finishOnce = {
                if (!completed) {
                    completed = true
                    clearTimeout()
                    playingId = null
                    if (ambientPlayer == null && activeSfxPlayers.isEmpty()) {
                        audioFocusHelper?.abandonFocus()
                    }
                    onComplete?.invoke()
                }
            }
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(path)
                setVolume(effectiveVolume, effectiveVolume)
                setOnCompletionListener {
                    release()
                    if (mediaPlayer === this) mediaPlayer = null
                    finishOnce()
                }
                setOnErrorListener { _, what, extra ->
                    AppLogger.w("AUDIO", "MediaPlayer error what=$what extra=$extra")
                    release()
                    if (mediaPlayer === this) mediaPlayer = null
                    finishOnce()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = mp
            playingId = id
            if (onComplete != null) {
                scheduleSafetyTimeout(mp.duration.coerceIn(400, 4500).toLong() + 350L, finishOnce)
            }
            true
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "playWithMediaPlayerPath failed id=$id path=$path", t)
            stop()
            onComplete?.invoke()
            false
        }
    }

    private fun playFromAssets(
        entry: SoundEntry,
        volume: Float,
        onComplete: (() -> Unit)?
    ): Boolean {
        if (audioFocusHelper != null && !audioFocusHelper.requestFocus()) {
            onComplete?.invoke()
            return false
        }
        previewBaseVolume = volume
        val effectiveVolume = (volume * if (isDucked) DUCK_GAIN_SCALE else 1.0f).coerceIn(0f, 1f)
        return try {
            var completed = false
            val finishOnce = {
                if (!completed) {
                    completed = true
                    clearTimeout()
                    playingId = null
                    if (ambientPlayer == null && activeSfxPlayers.isEmpty()) {
                        audioFocusHelper?.abandonFocus()
                    }
                    onComplete?.invoke()
                }
            }
            val afd = context.assets.openFd("sounds/${entry.fileName}")
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setVolume(effectiveVolume, effectiveVolume)
                setOnCompletionListener {
                    release()
                    if (mediaPlayer === this) mediaPlayer = null
                    finishOnce()
                }
                setOnErrorListener { _, what, extra ->
                    AppLogger.w("AUDIO", "MediaPlayer error what=$what extra=$extra")
                    release()
                    if (mediaPlayer === this) mediaPlayer = null
                    finishOnce()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = mp
            playingId = entry.id
            if (onComplete != null) {
                scheduleSafetyTimeout(mp.duration.coerceIn(400, 4500).toLong() + 350L, finishOnce)
            }
            true
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "playFromAssets failed id=${entry.id} file=${entry.fileName}", t)
            stop()
            onComplete?.invoke()
            false
        }
    }

    private fun scheduleSafetyTimeout(delayMs: Long, action: () -> Unit) {
        clearTimeout()
        val r = Runnable { action() }
        pendingTimeout = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun clearTimeout() {
        pendingTimeout?.let { mainHandler.removeCallbacks(it) }
        pendingTimeout = null
    }

    fun stop() {
        clearTimeout()
        mediaPlayer?.let {
            try {
                if (it.isPlaying) it.stop()
            } catch (_: Exception) {}
            try {
                it.release()
            } catch (_: Exception) {}
        }
        mediaPlayer = null
        playingId = null
        stopEventSfx()
        if (ambientPlayer == null) {
            audioFocusHelper?.abandonFocus()
        }
    }

    fun release() {
        stop()
        stopAmbientBed()
        audioFocusHelper?.abandonFocus()
    }
}
