package com.example.sip

import com.example.core.model.VoiceChangerPreset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class VoiceChangerProcessorTest {

    private fun generateSpeechToneFrame(frameIndex: Int, samples: Int = 160): ShortArray {
        val out = ShortArray(samples)
        val freqHz = 180.0
        for (i in 0 until samples) {
            val n = frameIndex * samples + i
            val sample = (12000.0 * sin(2.0 * PI * freqHz * n / 8000.0)).roundToInt()
            out[i] = sample.toShort()
        }
        return out
    }

    @Test
    fun normalPresetIsBitExactPassthrough() {
        val processor = VoiceChangerProcessor()
        val input = generateSpeechToneFrame(0)
        val expected = input.copyOf()
        processor.processFrame(input, input.size, VoiceChangerPreset.NORMAL)
        assertArrayEquals(expected, input)
    }

    @Test
    fun allPresetsProduceHealthyNonSilentAudio() {
        VoiceChangerPreset.entries
            .filter { it != VoiceChangerPreset.NORMAL }
            .forEach { preset ->
                val processor = VoiceChangerProcessor()
                var maxAbs = 0
                var sumSquares = 0.0
                var totalSamples = 0
                // Process 10 frames (200ms) so ring buffer & filters settle
                for (frameIdx in 0 until 10) {
                    val frame = generateSpeechToneFrame(frameIdx)
                    processor.processFrame(frame, frame.size, preset)
                    if (frameIdx >= 3) {
                        for (s in frame) {
                            val a = abs(s.toInt())
                            if (a > maxAbs) maxAbs = a
                            sumSquares += s.toDouble() * s.toDouble()
                            totalSamples++
                        }
                    }
                }
                val rms = sqrt(sumSquares / totalSamples)
                assertTrue("Preset $preset RMS too low: $rms", rms > 1500.0)
                assertTrue("Preset $preset peak too low: $maxAbs", maxAbs > 3000)
            }
    }
}
