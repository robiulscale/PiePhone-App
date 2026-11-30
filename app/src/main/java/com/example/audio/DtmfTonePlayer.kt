package com.example.audio

import android.media.AudioManager
import android.media.ToneGenerator

class DtmfTonePlayer {
    private var generator: ToneGenerator? = null

    fun playDigit(digit: Char) {
        val tone = when (digit) {
            '0' -> ToneGenerator.TONE_DTMF_0
            '1' -> ToneGenerator.TONE_DTMF_1
            '2' -> ToneGenerator.TONE_DTMF_2
            '3' -> ToneGenerator.TONE_DTMF_3
            '4' -> ToneGenerator.TONE_DTMF_4
            '5' -> ToneGenerator.TONE_DTMF_5
            '6' -> ToneGenerator.TONE_DTMF_6
            '7' -> ToneGenerator.TONE_DTMF_7
            '8' -> ToneGenerator.TONE_DTMF_8
            '9' -> ToneGenerator.TONE_DTMF_9
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> return
        }
        runCatching {
            if (generator == null) {
                generator = ToneGenerator(AudioManager.STREAM_DTMF, 65)
            }
            generator?.startTone(tone, 130)
        }
    }

    fun release() {
        runCatching { generator?.release() }
        generator = null
    }
}
