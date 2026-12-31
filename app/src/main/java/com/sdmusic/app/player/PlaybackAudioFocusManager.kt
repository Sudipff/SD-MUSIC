package com.sdmusic.app.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/**
 * Manages explicit [AudioManager] audio focus for background media playback.
 * Handles transient loss (pause + auto-resume on gain), ducking (lower volume + restore on gain),
 * delayed focus gain, and permanent focus loss without conflicting with ExoPlayer's internal handler.
 */
internal class PlaybackAudioFocusManager(
    context: Context,
    private val shouldPauseOnTransientLoss: () -> Boolean,
    private val onFocusLost: (permanent: Boolean) -> Unit,
    private val onDuckChanged: (ducked: Boolean) -> Unit,
    private val onFocusGained: (shouldResume: Boolean) -> Unit
) {
    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        handleAudioFocusChange(focusChange)
    }

    private val focusRequest: AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(audioAttributes)
                .setAcceptsDelayedFocusGain(true)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
        } else {
            null
        }

    @Volatile
    var hasFocus: Boolean = false
        private set

    @Volatile
    var isDucked: Boolean = false
        private set

    @Volatile
    var pausedByTransientLoss: Boolean = false
        private set

    @Volatile
    var delayedFocusPending: Boolean = false
        private set

    @Volatile
    var requestCount: Int = 0
        private set

    @Volatile
    var abandonCount: Int = 0
        private set

    fun requestFocus(): Int {
        val manager = audioManager ?: return AudioManager.AUDIOFOCUS_REQUEST_GRANTED.also {
            hasFocus = true
            delayedFocusPending = false
        }
        if (hasFocus) {
            return AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        requestCount += 1
        val req = focusRequest
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && req != null) {
            runCatching { manager.requestAudioFocus(req) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                manager.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        }
        when (result) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                hasFocus = true
                delayedFocusPending = false
                isDucked = false
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                hasFocus = false
                delayedFocusPending = true
                pausedByTransientLoss = true
            }
            else -> {
                hasFocus = false
                delayedFocusPending = false
            }
        }
        return result
    }

    fun abandonFocus(clearTransientState: Boolean = true) {
        val shouldAbandon = hasFocus || delayedFocusPending
        hasFocus = false
        delayedFocusPending = false
        if (clearTransientState) {
            pausedByTransientLoss = false
        }
        if (isDucked) {
            isDucked = false
            onDuckChanged(false)
        }
        if (!shouldAbandon) return
        val manager = audioManager ?: return
        abandonCount += 1
        val req = focusRequest
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && req != null) {
            runCatching { manager.abandonAudioFocusRequest(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { manager.abandonAudioFocus(focusChangeListener) }
        }
    }

    fun effectiveVolume(targetVolume: Float): Float {
        return if (isDucked) {
            (targetVolume * DUCK_VOLUME_FACTOR).coerceIn(0f, targetVolume)
        } else {
            targetVolume
        }
    }

    fun handleAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                delayedFocusPending = false
                if (isDucked) {
                    isDucked = false
                    onDuckChanged(false)
                }
                val shouldResume = pausedByTransientLoss
                pausedByTransientLoss = false
                onFocusGained(shouldResume)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasFocus = false
                if (shouldPauseOnTransientLoss()) {
                    pausedByTransientLoss = true
                    onFocusLost(false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                isDucked = true
                onDuckChanged(true)
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                abandonFocus(clearTransientState = true)
                onFocusLost(true)
            }
        }
    }

    companion object {
        internal const val DUCK_VOLUME_FACTOR = 0.2f
    }
}
