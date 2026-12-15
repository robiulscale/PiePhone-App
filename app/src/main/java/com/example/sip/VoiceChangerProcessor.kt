package com.example.sip

import com.example.core.model.VoiceChangerPreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Low-latency 8kHz mono real-time voice changer using dual-pointer Hann-windowed
 * overlap-add pitch shifting, tone shaping, and vocoder modulation for SIP RTP TX.
 */
class VoiceChangerProcessor {
    private val ring = FloatArray(RING_SIZE)
    private var writeIdx = 0
    private var delay1 = 0f

    private var lpState = 0f
    private var hpPrevIn = 0f
    private var hpPrevOut = 0f

    private var robotPhase = 0.0
    private val combBuf = FloatArray(ROBOT_COMB_SAMPLES)
    private var combIdx = 0

    private var lastPreset: VoiceChangerPreset = VoiceChangerPreset.NORMAL

    fun reset() {
        ring.fill(0f)
        combBuf.fill(0f)
        writeIdx = 0
        delay1 = 0f
        lpState = 0f
        hpPrevIn = 0f
        hpPrevOut = 0f
        robotPhase = 0.0
        combIdx = 0
    }

    fun processFrame(pcm: ShortArray, sampleCount: Int, preset: VoiceChangerPreset) {
        if (preset != lastPreset) {
            reset()
            lastPreset = preset
        }
        if (preset == VoiceChangerPreset.NORMAL || sampleCount <= 0) return

        when (preset) {
            VoiceChangerPreset.ROBOT -> processRobotFrame(pcm, sampleCount)
            else -> processPitchShiftedFrame(pcm, sampleCount, preset)
        }
    }

    private fun processPitchShiftedFrame(
        pcm: ShortArray,
        sampleCount: Int,
        preset: VoiceChangerPreset
    ) {
        val alpha = preset.pitchFactor
        val delayDelta = 1f - alpha
        val isBright = preset == VoiceChangerPreset.GIRL ||
            preset == VoiceChangerPreset.FEMALE ||
            preset == VoiceChangerPreset.CHILD
        val isWarm = preset == VoiceChangerPreset.DEEP || preset == VoiceChangerPreset.GIANT
        val hpCoeff = when (preset) {
            VoiceChangerPreset.GIRL, VoiceChangerPreset.CHILD -> 0.82f
            else -> 0.85f
        }
        val baseMix = when (preset) {
            VoiceChangerPreset.GIRL -> 0.60f
            VoiceChangerPreset.CHILD -> 0.58f
            else -> 0.68f
        }
        val hpMix = when (preset) {
            VoiceChangerPreset.GIRL -> 0.46f
            VoiceChangerPreset.CHILD -> 0.48f
            else -> 0.38f
        }

        for (i in 0 until sampleCount) {
            ring[writeIdx] = pcm[i].toFloat()

            val pos1 = writeIdx - MIN_DELAY - delay1
            val s1 = readInterpolated(pos1)

            var delay2 = delay1 + HALF_WINDOW_F
            if (delay2 >= WINDOW_SIZE_F) delay2 -= WINDOW_SIZE_F
            val pos2 = writeIdx - MIN_DELAY - delay2
            val s2 = readInterpolated(pos2)

            val w1 = hannWeight(delay1)
            val w2 = 1f - w1
            var out = s1 * w1 + s2 * w2

            if (isBright) {
                val hp = hpCoeff * (hpPrevOut + out - hpPrevIn)
                hpPrevIn = out
                hpPrevOut = hp
                out = baseMix * out + hpMix * hp
            } else if (isWarm) {
                val cutoffMix = if (preset == VoiceChangerPreset.GIANT) 0.50f else 0.64f
                lpState += cutoffMix * (out - lpState)
                out = (0.45f * lpState + 0.55f * out) * 1.12f
            }

            writeIdx = (writeIdx + 1) and RING_MASK
            delay1 += delayDelta
            while (delay1 < 0f) delay1 += WINDOW_SIZE_F
            while (delay1 >= WINDOW_SIZE_F) delay1 -= WINDOW_SIZE_F

            pcm[i] = out.roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    private fun processRobotFrame(pcm: ShortArray, sampleCount: Int) {
        for (i in 0 until sampleCount) {
            val x = pcm[i].toFloat()
            val mod = sin(robotPhase).toFloat()
            robotPhase += ROBOT_PHASE_STEP
            if (robotPhase >= TWO_PI) robotPhase -= TWO_PI

            val delayed = combBuf[combIdx]
            val combOut = x * 0.68f + delayed * 0.40f
            combBuf[combIdx] = combOut.coerceIn(-32000f, 32000f)
            combIdx = (combIdx + 1) % ROBOT_COMB_SAMPLES

            val modulated = combOut * mod
            val out = (0.76f * modulated + 0.24f * combOut) * 1.15f
            pcm[i] = out.roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    private fun readInterpolated(pos: Float): Float {
        var wrapped = pos % RING_SIZE_F
        if (wrapped < 0f) wrapped += RING_SIZE_F
        if (wrapped >= RING_SIZE_F) wrapped -= RING_SIZE_F
        val i0 = wrapped.toInt() and RING_MASK
        val i1 = (i0 + 1) and RING_MASK
        val frac = wrapped - i0
        return ring[i0] * (1f - frac) + ring[i1] * frac
    }

    private fun hannWeight(delay: Float): Float {
        val idx = ((delay / WINDOW_SIZE_F) * WINDOW_SIZE)
            .toInt()
            .coerceIn(0, WINDOW_SIZE - 1)
        return HANN_TABLE[idx]
    }

    private companion object {
        const val SAMPLE_RATE = 8000
        const val RING_SIZE = 1024
        const val RING_MASK = RING_SIZE - 1
        const val RING_SIZE_F = RING_SIZE.toFloat()
        const val WINDOW_SIZE = 320 // 40ms at 8kHz
        const val WINDOW_SIZE_F = WINDOW_SIZE.toFloat()
        const val HALF_WINDOW_F = WINDOW_SIZE_F * 0.5f
        const val MIN_DELAY = 4f

        const val ROBOT_COMB_SAMPLES = 44 // 5.5ms metallic resonance
        const val TWO_PI = 2.0 * PI
        const val ROBOT_PHASE_STEP = TWO_PI * 56.0 / SAMPLE_RATE

        val HANN_TABLE = FloatArray(WINDOW_SIZE) { k ->
            (0.5 * (1.0 - cos(TWO_PI * k / WINDOW_SIZE))).toFloat()
        }
    }
}
