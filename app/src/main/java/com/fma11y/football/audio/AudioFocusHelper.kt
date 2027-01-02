package com.fma11y.football.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import com.fma11y.football.data.AppLogger

/**
 * Wraps Android AudioManager / AudioFocusRequest (API 24–35) so stadium ambience, SFX, and
 * TTS match commentary yield cleanly to incoming calls, alarms, and navigation prompts.
 */
class AudioFocusHelper(
    context: Context,
    private val usage: Int = AudioAttributes.USAGE_GAME,
    private val contentType: Int = AudioAttributes.CONTENT_TYPE_SPEECH,
    private val focusGain: Int = AudioManager.AUDIOFOCUS_GAIN,
    private val onFocusLost: (permanent: Boolean) -> Unit = {},
    private val onDuckChanged: (ducking: Boolean) -> Unit = {},
    private val onFocusGained: () -> Unit = {}
) {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null
    @Volatile
    private var hasFocus: Boolean = false

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                AppLogger.i("AUDIO", "AudioFocus lost permanently")
                onFocusLost(true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasFocus = false
                AppLogger.i("AUDIO", "AudioFocus lost transiently")
                onFocusLost(false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                AppLogger.i("AUDIO", "AudioFocus ducking requested")
                onDuckChanged(true)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                onDuckChanged(false)
                onFocusGained()
            }
        }
    }

    fun requestFocus(): Boolean {
        if (hasFocus) return true
        val am = audioManager ?: return true
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(contentType)
                .build()
            val req = AudioFocusRequest.Builder(focusGain)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusChangeListener, AudioManager.STREAM_MUSIC, focusGain)
        }
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!hasFocus) {
            AppLogger.w("AUDIO", "AudioFocus request denied result=$result")
        }
        return hasFocus
    }

    fun abandonFocus() {
        val am = audioManager ?: return
        if (!hasFocus && focusRequest == null) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(focusChangeListener)
            }
        }.onFailure {
            AppLogger.e("AUDIO", "abandonAudioFocus failed", it)
        }
        hasFocus = false
    }
}
