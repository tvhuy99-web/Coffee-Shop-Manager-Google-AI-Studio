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
    }

    fun release() {
        stop()
    }
}
