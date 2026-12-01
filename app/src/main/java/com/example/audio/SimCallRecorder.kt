package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Local WAV recorder for cellular SIM calls.
 * Captures near-end voice (and speakerphone output when speaker is active) to a WAV file
 * without requiring privileged system CAPTURE_AUDIO_OUTPUT permissions.
 */
class SimCallRecorder {

    private val running = AtomicBoolean(false)
    private var audioRecord: AudioRecord? = null
    private var outputFile: File? = null
    private var writerThread: Thread? = null

    val isRecording: Boolean
        get() = running.get()

    val currentFile: File?
        get() = outputFile

    @SuppressLint("MissingPermission")
    fun start(destFile: File): Result<Unit> = runCatching {
        if (running.get()) return@runCatching
        destFile.parentFile?.mkdirs()

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(BUFFER_SAMPLES * 4)

        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.DEFAULT
        )

        var initialized: AudioRecord? = null
        for (src in sources) {
            val candidate = runCatching {
                AudioRecord(
                    src,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                val started = runCatching {
                    candidate.startRecording()
                    candidate.recordingState == AudioRecord.RECORDSTATE_RECORDING
                }.getOrDefault(false)
                if (started) {
                    initialized = candidate
                    break
                }
            }
            runCatching { candidate?.release() }
        }

        val rec = initialized ?: error("Microphone AudioRecord unavailable for SIM call recording")
        val raf = RandomAccessFile(destFile, "rw").apply {
            setLength(0L)
            write(ByteArray(44))
        }

        outputFile = destFile
        audioRecord = rec
        running.set(true)

        writerThread = thread(name = "PIPhone-SimRec", isDaemon = true) {
            var writtenBytes = 0L
            val pcmBuf = ShortArray(BUFFER_SAMPLES)
            val byteBuf = ByteArray(BUFFER_SAMPLES * 2)
            try {
                while (running.get()) {
                    val read = rec.read(pcmBuf, 0, BUFFER_SAMPLES)
                    if (read > 0) {
                        val bb = ByteBuffer.wrap(byteBuf).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until read) {
                            bb.putShort(pcmBuf[i])
                        }
                        raf.write(byteBuf, 0, read * 2)
                        writtenBytes += read * 2L
                    }
                }
            } catch (_: Exception) {
                // Recording stopped
            } finally {
                runCatching {
                    writeWavHeader(raf, writtenBytes)
                    raf.close()
                }
            }
        }
    }

    fun stop(): File? {
        if (!running.getAndSet(false)) return outputFile
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        runCatching { writerThread?.join(500) }
        writerThread = null
        val done = outputFile
        outputFile = null
        return done
    }

    private fun writeWavHeader(raf: RandomAccessFile, dataLen: Long) {
        val byteRate = SAMPLE_RATE * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((36 + dataLen).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(SAMPLE_RATE)
            putInt(byteRate)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLen.toInt())
        }.array()
        raf.seek(0L)
        raf.write(header)
    }

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val BUFFER_SAMPLES = 320
    }
}
