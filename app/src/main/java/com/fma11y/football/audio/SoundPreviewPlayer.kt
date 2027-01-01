package com.fma11y.football.audio

import android.content.Context
import android.media.AudioAttributes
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
    private val store: SettingsStore
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var playingId: String? = null
    private var pendingTimeout: Runnable? = null
    private val lastVariantByGroup = mutableMapOf<String, String>()

    private var ambientPlayer: MediaPlayer? = null
    private var ambientVolumePercent: Int = 75
    private var ambientDucked: Boolean = false
    private var ambientSourceLabel: String = ""

    private val activeSfxPlayers = mutableListOf<MediaPlayer>()
    private val sfxTimeouts = mutableMapOf<MediaPlayer, Runnable>()

    companion object {
        private const val MAX_CONCURRENT_SFX = 3
        private const val AMBIENT_GROUP_ID = "murmur"
        private const val AMBIENT_NORMAL_GAIN = 0.42f
        private const val AMBIENT_DUCKED_GAIN = 0.24f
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
            AppLogger.event("AUDIO", "ambient_start", "src" to ambientSourceLabel, "vol" to ambientVolumePercent)
            true
        } catch (t: Exception) {
            AppLogger.e("AUDIO", "startAmbientBed failed src=$ambientSourceLabel", t)
            stopAmbientBed()
            false
        }
    }

    fun setAmbientDucked(ducked: Boolean) {
        if (ambientDucked == ducked) return
        ambientDucked = ducked
        ambientPlayer?.let { applyAmbientGain(it) }
    }

    fun updateAmbientVolume(volumePercent: Int) {
        ambientVolumePercent = volumePercent.coerceIn(0, 100)
        ambientPlayer?.let { applyAmbientGain(it) }
    }

    fun isAmbientRunning(): Boolean {
        return runCatching { ambientPlayer?.isPlaying == true }.getOrDefault(false)
    }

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
        val gain = (base * if (ambientDucked) AMBIENT_DUCKED_GAIN else AMBIENT_NORMAL_GAIN).coerceIn(0f, 1f)
        runCatching { mp.setVolume(gain, gain) }
    }

    fun playEventSfx(
        soundId: String,
        volumePercent: Int,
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
        val volume = (volumePercent.coerceIn(0, 100)) / 100f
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
                val delayMs = mp.duration.coerceIn(350, 4500).toLong() + 300L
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
        return try {
            var completed = false
            val finishOnce = {
                if (!completed) {
                    completed = true
                    clearTimeout()
                    playingId = null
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
                setVolume(volume, volume)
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
        return try {
            var completed = false
            val finishOnce = {
                if (!completed) {
                    completed = true
                    clearTimeout()
                    playingId = null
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
                setVolume(volume, volume)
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
        } catch (_: Exception) {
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
    }

    fun release() {
        stop()
        stopAmbientBed()
    }
}
