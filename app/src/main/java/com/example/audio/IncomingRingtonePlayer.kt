package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Plays looping system ringtone and vibration for incoming VoIP/SIP calls while respecting
 * the device's ringer mode (Normal, Vibrate, Silent) and supporting volume-key silencing.
 */
class IncomingRingtonePlayer(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val lock = Any()
    private var activeCallId: String? = null
    private var mediaPlayer: MediaPlayer? = null
    private var fallbackRingtone: Ringtone? = null
    private var silencedForCurrentCall = false

    fun start(callId: String) {
        synchronized(lock) {
            if (activeCallId == callId) {
                return
            }
            stopLocked()
            activeCallId = callId
            silencedForCurrentCall = false

            val ringerMode = runCatching { audioManager.ringerMode }.getOrDefault(AudioManager.RINGER_MODE_NORMAL)
            if (ringerMode == AudioManager.RINGER_MODE_SILENT) {
                return
            }

            startVibrationLocked()
            if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                startSoundLocked()
            }
        }
    }

    fun silence() {
        synchronized(lock) {
            silencedForCurrentCall = true
            stopPlaybackOnlyLocked()
        }
    }

    fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun startSoundLocked() {
        val ringtoneUri = runCatching {
            RingtoneManager.getActualDefaultRingtoneUri(appContext, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        }.getOrNull() ?: return

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val startedMediaPlayer = runCatching {
            val mp = MediaPlayer()
            mp.setAudioAttributes(attrs)
            mp.setDataSource(appContext, ringtoneUri)
            mp.isLooping = true
            mp.prepare()
            mp.start()
            mediaPlayer = mp
            true
        }.getOrDefault(false)

        if (!startedMediaPlayer) {
            runCatching {
                val r = RingtoneManager.getRingtone(appContext, ringtoneUri)
                if (r != null) {
                    r.audioAttributes = attrs
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        r.isLooping = true
                    }
                    r.play()
                    fallbackRingtone = r
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startVibrationLocked() {
        val vib = vibrator ?: return
        if (!runCatching { vib.hasVibrator() }.getOrDefault(false)) return
        val pattern = longArrayOf(0L, 800L, 1200L)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val attrs = android.os.VibrationAttributes.Builder()
                        .setUsage(android.os.VibrationAttributes.USAGE_RINGTONE)
                        .build()
                    vib.vibrate(effect, attrs)
                } else {
                    @Suppress("DEPRECATION")
                    val audioAttrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .build()
                    @Suppress("DEPRECATION")
                    vib.vibrate(effect, audioAttrs)
                }
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 0)
            }
        }
    }

    private fun stopPlaybackOnlyLocked() {
        runCatching {
            mediaPlayer?.stop()
        }
        runCatching {
            mediaPlayer?.release()
        }
        mediaPlayer = null

        runCatching {
            fallbackRingtone?.stop()
        }
        fallbackRingtone = null

        runCatching {
            vibrator?.cancel()
        }
    }

    private fun stopLocked() {
        activeCallId = null
        silencedForCurrentCall = false
        stopPlaybackOnlyLocked()
    }
}
