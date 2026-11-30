package com.example.sip

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import java.io.File
import java.io.RandomAccessFile
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Real RFC 3550/3551 RTP audio engine supporting G.711 PCMU (PT 0), PCMA (PT 8),
 * RFC 2833 DTMF telephone-event (PT 101), hardware AEC/NS, and local WAV recording.
 */
class RtpAudioSession(
    private val payloadType: Int = 0,
    private val enableAec: Boolean = true,
    private val enableNs: Boolean = true
) {
    private val socket = DatagramSocket(0)
    val localPort: Int get() = socket.localPort

    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val onHold = AtomicBoolean(false)

    private var remoteAddress: InetAddress? = null
    private var remotePort: Int = 0
    private val ssrc: Int = SecureRandom().nextInt()
    private var seqNum: Int = SecureRandom().nextInt(0xFFFF)
    private var rtpTimestamp: Long = 0L

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null

    private var recordingFile: RandomAccessFile? = null
    private var recordedBytes: Long = 0L
    private val recordLock = Any()

    @Volatile
    private var lastRxPcm: ShortArray = ShortArray(FRAME_SAMPLES)

    fun start(remoteIp: String, remotePort: Int) {
        if (running.getAndSet(true)) {
            this.remoteAddress = runCatching { InetAddress.getByName(remoteIp) }.getOrNull()
            this.remotePort = remotePort
            return
        }
        this.remoteAddress = runCatching { InetAddress.getByName(remoteIp) }.getOrNull()
        this.remotePort = remotePort
        socket.soTimeout = 400

        startAudioTrack()
        startAudioRecord()

        thread(name = "MySoftphone-RtpTx", isDaemon = true) { runTxLoop() }
        thread(name = "MySoftphone-RtpRx", isDaemon = true) { runRxLoop() }
    }

    fun updateRemote(remoteIp: String, remotePort: Int) {
        this.remoteAddress = runCatching { InetAddress.getByName(remoteIp) }.getOrNull()
        this.remotePort = remotePort
    }

    fun setMuted(isMuted: Boolean) {
        muted.set(isMuted)
    }

    fun setHold(hold: Boolean) {
        onHold.set(hold)
    }

    fun sendDtmfEvent(digit: Char) {
        val code = when (digit) {
            in '0'..'9' -> digit - '0'
            '*' -> 10
            '#' -> 11
            'A', 'a' -> 12
            'B', 'b' -> 13
            'C', 'c' -> 14
            'D', 'd' -> 15
            else -> return
        }
        val addr = remoteAddress ?: return
        val port = remotePort
        if (port <= 0) return

        thread(name = "MySoftphone-RtpDtmf", isDaemon = true) {
            val eventTs = rtpTimestamp
            repeat(3) { idx ->
                val isEnd = idx == 2
                val pkt = ByteBuffer.allocate(16).apply {
                    put((0x80).toByte())
                    put((if (idx == 0) 0x80 or 101 else 101).toByte())
                    putShort((seqNum++ and 0xFFFF).toShort())
                    putInt(eventTs.toInt())
                    putInt(ssrc)
                    put(code.toByte())
                    put(((if (isEnd) 0x80 else 0x00) or 10).toByte()) // E-bit + volume 10
                    putShort(((idx + 1) * 160).toShort())
                }.array()
                runCatching { socket.send(DatagramPacket(pkt, pkt.size, addr, port)) }
                Thread.sleep(20)
            }
        }
    }

    fun startRecording(outputFile: File) {
        synchronized(recordLock) {
            if (recordingFile != null) return
            outputFile.parentFile?.mkdirs()
            val raf = RandomAccessFile(outputFile, "rw")
            raf.setLength(0L)
            raf.write(ByteArray(44)) // reserve WAV header
            recordingFile = raf
            recordedBytes = 0L
        }
    }

    fun stopRecording() {
        synchronized(recordLock) {
            val raf = recordingFile ?: return
            recordingFile = null
            runCatching {
                writeWavHeader(raf, recordedBytes)
                raf.close()
            }
        }
    }

    fun stop() {
        running.set(false)
        stopRecording()
        runCatching { socket.close() }
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        runCatching {
            audioTrack?.stop()
            audioTrack?.release()
        }
        aec = null
        ns = null
        audioRecord = null
        audioTrack = null
    }

    @SuppressLint("MissingPermission")
    private fun startAudioRecord() {
        runCatching {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_SAMPLES * 4)

            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                if (enableAec && AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
                }
                if (enableNs && NoiseSuppressor.isAvailable()) {
                    ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
                }
                rec.startRecording()
                audioRecord = rec
            } else {
                rec.release()
            }
        }
    }

    private fun startAudioTrack() {
        runCatching {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_SAMPLES * 4)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf)
                .build()
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track.play()
                audioTrack = track
            } else {
                track.release()
            }
        }
    }

    private fun runTxLoop() {
        val pcmBuf = ShortArray(FRAME_SAMPLES)
        val encoded = ByteArray(FRAME_SAMPLES)
        val packetBuf = ByteArray(12 + FRAME_SAMPLES)
        while (running.get()) {
            val rec = audioRecord
            val readCount = if (rec != null) {
                rec.read(pcmBuf, 0, FRAME_SAMPLES)
            } else {
                Thread.sleep(20)
                FRAME_SAMPLES.also { pcmBuf.fill(0) }
            }
            if (readCount <= 0) continue

            if (onHold.get()) {
                Thread.sleep(20)
                continue
            }

            if (muted.get()) {
                pcmBuf.fill(0)
            }

            recordMixedFrame(pcmBuf, lastRxPcm)

            for (i in 0 until FRAME_SAMPLES) {
                encoded[i] = if (payloadType == 8) linearToAlaw(pcmBuf[i]) else linearToUlaw(pcmBuf[i])
            }

            val seq = seqNum++ and 0xFFFF
            val ts = rtpTimestamp
            rtpTimestamp += FRAME_SAMPLES

            packetBuf[0] = 0x80.toByte()
            packetBuf[1] = (payloadType and 0x7F).toByte()
            packetBuf[2] = ((seq ushr 8) and 0xFF).toByte()
            packetBuf[3] = (seq and 0xFF).toByte()
            packetBuf[4] = ((ts ushr 24) and 0xFF).toByte()
            packetBuf[5] = ((ts ushr 16) and 0xFF).toByte()
            packetBuf[6] = ((ts ushr 8) and 0xFF).toByte()
            packetBuf[7] = (ts and 0xFF).toByte()
            packetBuf[8] = ((ssrc ushr 24) and 0xFF).toByte()
            packetBuf[9] = ((ssrc ushr 16) and 0xFF).toByte()
            packetBuf[10] = ((ssrc ushr 8) and 0xFF).toByte()
            packetBuf[11] = (ssrc and 0xFF).toByte()
            System.arraycopy(encoded, 0, packetBuf, 12, FRAME_SAMPLES)

            val addr = remoteAddress
            val port = remotePort
            if (addr != null && port > 0) {
                runCatching {
                    socket.send(DatagramPacket(packetBuf, packetBuf.size, addr, port))
                }
            }
        }
    }

    private fun runRxLoop() {
        val rxBuf = ByteArray(1500)
        val rxPacket = DatagramPacket(rxBuf, rxBuf.size)
        while (running.get()) {
            try {
                socket.receive(rxPacket)
                val len = rxPacket.length
                if (len <= 12) continue
                val pt = rxBuf[1].toInt() and 0x7F
                if (pt != 0 && pt != 8) continue
                val payloadLen = len - 12
                val pcmOut = ShortArray(payloadLen)
                for (i in 0 until payloadLen) {
                    val sampleByte = rxBuf[12 + i]
                    pcmOut[i] = if (pt == 8) alawToLinear(sampleByte) else ulawToLinear(sampleByte)
                }
                if (!onHold.get()) {
                    if (pcmOut.size >= FRAME_SAMPLES) {
                        lastRxPcm = pcmOut.copyOfRange(0, FRAME_SAMPLES)
                    }
                    audioTrack?.write(pcmOut, 0, pcmOut.size)
                }
            } catch (_: Exception) {
                // Socket timeout or stopped
            }
        }
    }

    private fun recordMixedFrame(tx: ShortArray, rx: ShortArray) {
        synchronized(recordLock) {
            val raf = recordingFile ?: return
            val bytes = ByteArray(FRAME_SAMPLES * 2)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until FRAME_SAMPLES) {
                val mixed = ((tx[i].toInt() + rx.getOrElse(i) { 0 }.toInt()) / 2)
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
                bb.putShort(mixed)
            }
            runCatching {
                raf.write(bytes)
                recordedBytes += bytes.size
            }
        }
    }

    private fun writeWavHeader(raf: RandomAccessFile, dataLen: Long) {
        val byteRate = SAMPLE_RATE * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((36 + dataLen).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(SAMPLE_RATE)
            putInt(byteRate)
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLen.toInt())
        }.array()
        raf.seek(0L)
        raf.write(header)
    }

    companion object {
        private const val SAMPLE_RATE = 8000
        private const val FRAME_SAMPLES = 160 // 20ms at 8kHz

        private fun linearToUlaw(sample: Short): Byte {
            var s = sample.toInt()
            val sign = (s ushr 8) and 0x80
            if (sign != 0) s = -s
            if (s > 32635) s = 32635
            s += 0x84
            var exponent = 7
            var expMask = 0x4000
            while ((s and expMask) == 0 && exponent > 0) {
                exponent--
                expMask = expMask ushr 1
            }
            val mantissa = (s shr (exponent + 3)) and 0x0F
            return ((sign or (exponent shl 4) or mantissa).inv() and 0xFF).toByte()
        }

        private fun ulawToLinear(ulawByte: Byte): Short {
            val u = ulawByte.toInt().inv() and 0xFF
            val sign = u and 0x80
            val exponent = (u ushr 4) and 0x07
            val mantissa = u and 0x0F
            var sample = ((mantissa shl 3) + 0x84) shl exponent
            sample -= 0x84
            return (if (sign != 0) -sample else sample).toShort()
        }

        private fun linearToAlaw(sample: Short): Byte {
            var s = sample.toInt()
            val sign = if (s >= 0) 0xD5 else 0x55
            if (s < 0) s = -s - 1
            if (s > 32767) s = 32767
            val pcm = s shr 3
            val comp = when {
                pcm < 32 -> pcm shr 1
                pcm < 64 -> (pcm shr 1) or 0x10
                pcm < 128 -> ((pcm - 64) shr 2) or 0x20
                pcm < 256 -> ((pcm - 128) shr 3) or 0x30
                pcm < 512 -> ((pcm - 256) shr 4) or 0x40
                pcm < 1024 -> ((pcm - 512) shr 5) or 0x50
                pcm < 2048 -> ((pcm - 1024) shr 6) or 0x60
                else -> ((pcm - 2048) shr 7) or 0x70
            }
            return (comp xor sign).toByte()
        }

        private fun alawToLinear(alawByte: Byte): Short {
            val a = alawByte.toInt() xor 0x55
            var t = (a and 0x0F) shl 4
            val seg = (a and 0x70) ushr 4
            when (seg) {
                0 -> t += 8
                1 -> t += 0x108
                else -> {
                    t += 0x108
                    t = t shl (seg - 1)
                }
            }
            return (if ((a and 0x80) != 0) t else -t).toShort()
        }
    }
}
