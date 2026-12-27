package com.example.sip

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import com.example.core.model.VoiceChangerPreset
import java.io.File
import java.io.RandomAccessFile
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Real RFC 3550/3551 RTP audio engine supporting G.711 PCMU (PT 0), PCMA (PT 8),
 * RFC 2833 DTMF telephone-event (PT 101), thread-safe paced TX with NAT hole-punching,
 * low-latency RX adaptive jitter buffer with packet-loss concealment (PLC),
 * smooth anti-aliased 8k/16k resampling, symmetric RTP NAT latching,
 * self-healing AudioRecord / AudioTrack recovery, hardware AEC/NS, and WAV recording.
 */
class RtpAudioSession(
    initialPayloadType: Int = 0,
    private val enableAec: Boolean = true,
    private val enableNs: Boolean = true,
    private val onDiagnostic: ((summary: String, detail: String) -> Unit)? = null,
    private val onMicRecoveryNeeded: (() -> Unit)? = null
) {
    private val socket = DatagramSocket(0).apply {
        runCatching { receiveBufferSize = 65536 }
        runCatching { sendBufferSize = 65536 }
    }
    val rawSocket: DatagramSocket get() = socket
    val localPort: Int get() = socket.localPort

    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val onHold = AtomicBoolean(false)

    @Volatile
    private var txPayloadType: Int = if (initialPayloadType == 8) 8 else 0

    @Volatile
    private var remoteAddress: InetAddress? = null

    @Volatile
    private var remotePort: Int = 0

    private val ssrc: Int = SecureRandom().nextInt()
    private val txLock = Any()
    private var seqNum: Int = SecureRandom().nextInt(0xFFFF)
    private var rtpTimestamp: Long = (SecureRandom().nextInt() and 0x7FFFFFFF).toLong()
    private val sentFirstAudioPacket = AtomicBoolean(false)
    private val sentVoiceFrame = AtomicBoolean(false)
    private val loggedFirstTx = AtomicBoolean(false)
    private val loggedFirstRx = AtomicBoolean(false)
    private val loggedUnsupportedPt = AtomicBoolean(false)
    private val symmetricRtpLatched = AtomicBoolean(false)
    private val receivedFromSdpEndpoint = AtomicBoolean(false)

    // Low-latency RX jitter buffer guarded by jitterLock
    private val jitterLock = Any()
    private val jitterQueue = TreeMap<Int, ShortArray>() // keyed by normalized 32-bit extended seq
    private var jitterActiveSsrc: Int? = null
    private var jitterBaseSeq: Int? = null
    private var jitterNextSeq: Int? = null
    private var jitterStartedPlayback: Boolean = false
    private var lastRxSeqExt: Int? = null
    private var rxCycles: Int = 0
    private var lastPlcPcm: ShortArray = ShortArray(FRAME_SAMPLES)
    private var consecutiveMissingFrames: Int = 0

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var recordSampleRate: Int = SAMPLE_RATE

    @Volatile
    private var micStageIndex: Int = 0

    @Volatile
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var trackSampleRate: Int = SAMPLE_RATE

    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null

    private var recordingFile: RandomAccessFile? = null
    private var recordedBytes: Long = 0L
    private val recordLock = Any()

    @Volatile
    private var lastRxPcm: ShortArray = ShortArray(FRAME_SAMPLES)

    @Volatile
    private var lastTxErrorLogMs: Long = 0L

    @Volatile
    private var lastMicRecoveryMs: Long = 0L

    @Volatile
    private var preferredOutputDevice: AudioDeviceInfo? = null

    private val voiceChanger = VoiceChangerProcessor()

    @Volatile
    private var voicePreset: VoiceChangerPreset = VoiceChangerPreset.NORMAL

    // Resampling filter states
    private var prevDownsampleInput: Short = 0
    private var prevUpsampleSample: Short = 0

    fun start(remoteIp: String, remotePort: Int, negotiatedPayloadType: Int? = null) {
        if (negotiatedPayloadType == 0 || negotiatedPayloadType == 8) {
            txPayloadType = negotiatedPayloadType
        }
        val cleanIp = remoteIp.trim()
        val resolvedAddr = if (cleanIp.isNotEmpty() && cleanIp != "0.0.0.0") {
            runCatching { InetAddress.getByName(cleanIp) }.getOrNull()
        } else {
            null
        }
        val endpointChanged = if (resolvedAddr != null && remotePort > 0) {
            val changed = (this.remoteAddress != resolvedAddr || this.remotePort != remotePort)
            this.remoteAddress = resolvedAddr
            this.remotePort = remotePort
            if (changed) {
                // Allow symmetric RTP + jitter buffer to cleanly follow 183 ringback -> 200 OK media handoff
                symmetricRtpLatched.set(false)
                receivedFromSdpEndpoint.set(false)
                loggedFirstRx.set(false)
                resetJitterBuffer()
            }
            changed
        } else {
            false
        }

        if (running.getAndSet(true)) {
            val addr = this.remoteAddress
            val port = this.remotePort
            if (addr != null && port > 0 && endpointChanged) {
                sendNatHolePunchPackets(addr, port, allowDuringVoice = true)
            }
            return
        }

        runCatching { socket.soTimeout = 300 }
        val addr = this.remoteAddress
        val port = this.remotePort
        if (addr != null && port > 0) {
            // Open NAT pinhole immediately before hardware audio init finishes
            sendNatHolePunchPackets(addr, port, allowDuringVoice = false)
        }
        startAudioTrack()
        startAudioRecord(stage = 0)

        thread(name = "PIPhone-RtpTx", isDaemon = true) { runTxLoop() }
        thread(name = "PIPhone-RtpRx", isDaemon = true) { runRxLoop() }
        thread(name = "PIPhone-RtpPlay", isDaemon = true) { runPlaybackLoop() }
    }

    fun updateRemote(remoteIp: String, remotePort: Int, negotiatedPayloadType: Int? = null) {
        if (negotiatedPayloadType == 0 || negotiatedPayloadType == 8) {
            txPayloadType = negotiatedPayloadType
        }
        val cleanIp = remoteIp.trim()
        val resolvedAddr = if (cleanIp.isNotEmpty() && cleanIp != "0.0.0.0") {
            runCatching { InetAddress.getByName(cleanIp) }.getOrNull()
        } else {
            null
        }
        if (resolvedAddr != null && remotePort > 0) {
            val changed = (this.remoteAddress != resolvedAddr || this.remotePort != remotePort)
            this.remoteAddress = resolvedAddr
            this.remotePort = remotePort
            if (changed) {
                symmetricRtpLatched.set(false)
                receivedFromSdpEndpoint.set(false)
                loggedFirstRx.set(false)
                resetJitterBuffer()
            }
            sendNatHolePunchPackets(resolvedAddr, remotePort, allowDuringVoice = changed)
        }
    }

    private fun resetJitterBuffer() {
        synchronized(jitterLock) {
            jitterQueue.clear()
            jitterActiveSsrc = null
            jitterBaseSeq = null
            jitterNextSeq = null
            jitterStartedPlayback = false
            lastRxSeqExt = null
            rxCycles = 0
            consecutiveMissingFrames = 0
            lastPlcPcm = ShortArray(FRAME_SAMPLES)
            prevUpsampleSample = 0
        }
    }

    fun setMuted(isMuted: Boolean) {
        muted.set(isMuted)
    }

    fun setHold(hold: Boolean) {
        onHold.set(hold)
        if (hold) {
            resetJitterBuffer()
        }
    }

    fun setPreferredOutputDevice(device: AudioDeviceInfo?) {
        preferredOutputDevice = device
        runCatching {
            audioTrack?.setPreferredDevice(device)
        }
    }

    fun setVoicePreset(preset: VoiceChangerPreset) {
        voicePreset = preset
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

        thread(name = "PIPhone-RtpDtmf", isDaemon = true) {
            val eventTs = synchronized(txLock) { rtpTimestamp }
            repeat(3) { idx ->
                val isEnd = idx == 2
                val pkt: ByteArray
                synchronized(txLock) {
                    val seq = seqNum and 0xFFFF
                    seqNum = (seqNum + 1) and 0xFFFF
                    pkt = ByteBuffer.allocate(16).apply {
                        put(0x80.toByte())
                        put((if (idx == 0) 0x80 or 101 else 101).toByte())
                        putShort(seq.toShort())
                        putInt(eventTs.toInt())
                        putInt(ssrc)
                        put(code.toByte())
                        put(((if (isEnd) 0x80 else 0x00) or 10).toByte())
                        putShort(((idx + 1) * 160).toShort())
                    }.array()
                    runCatching { socket.send(DatagramPacket(pkt, pkt.size, addr, port)) }
                }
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
            raf.write(ByteArray(44))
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
        resetJitterBuffer()
        runCatching { socket.close() }
        releaseAudioRecord()
        releaseAudioTrack()
    }

    private fun releaseAudioRecord() {
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        aec = null
        ns = null
        audioRecord = null
    }

    private fun releaseAudioTrack() {
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null
    }

    private fun sendNatHolePunchPackets(addr: InetAddress, port: Int, allowDuringVoice: Boolean) {
        thread(name = "PIPhone-RtpPunch", isDaemon = true) {
            val pt = txPayloadType
            val silenceByte: Byte = if (pt == 8) 0xD5.toByte() else 0xFF.toByte()
            val pkt = ByteArray(12 + FRAME_SAMPLES)
            pkt[0] = 0x80.toByte()
            pkt[8] = ((ssrc ushr 24) and 0xFF).toByte()
            pkt[9] = ((ssrc ushr 16) and 0xFF).toByte()
            pkt[10] = ((ssrc ushr 8) and 0xFF).toByte()
            pkt[11] = (ssrc and 0xFF).toByte()
            for (i in 12 until pkt.size) {
                pkt[i] = silenceByte
            }
            repeat(3) { idx ->
                if (!running.get()) return@thread
                if (!allowDuringVoice && sentVoiceFrame.get()) return@thread
                sendRtpFrame(pkt, pt, addr, port, isVoice = false)
                if (idx < 2) Thread.sleep(20)
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    private fun startAudioRecord(stage: Int) {
        releaseAudioRecord()
        micStageIndex = stage
        val useEffects = (stage == 0)
        // Match native 8000 Hz G.711 rate first so AudioRecord/AudioTrack/AEC share the same clock
        val sampleRates = listOf(SAMPLE_RATE, 16000)
        val sources = when (stage % 4) {
            0 -> listOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.DEFAULT
            )
            1 -> listOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC
            )
            2 -> listOf(
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_COMMUNICATION
            )
            else -> listOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.DEFAULT
            )
        }

        for (rate in sampleRates) {
            val frameSamples = if (rate == 16000) FRAME_SAMPLES * 2 else FRAME_SAMPLES
            val minBufRaw = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBufRaw <= 0) continue
            val bufSize = minBufRaw.coerceAtLeast(frameSamples * 2 * 12)

            for (src in sources) {
                val rec = runCatching {
                    AudioRecord(
                        src,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufSize
                    )
                }.getOrNull() ?: continue

                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    val started = runCatching {
                        if (useEffects) {
                            if (enableAec && AcousticEchoCanceler.isAvailable()) {
                                aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
                            }
                            if (enableNs && NoiseSuppressor.isAvailable()) {
                                ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
                            }
                        }
                        rec.startRecording()
                        rec.recordingState == AudioRecord.RECORDSTATE_RECORDING
                    }.getOrDefault(false)

                    if (started) {
                        audioRecord = rec
                        recordSampleRate = rate
                        prevDownsampleInput = 0
                        onDiagnostic?.invoke(
                            "Mic capture active (stage=$stage, src=$src, ${rate}Hz)",
                            "AEC=${aec != null}, NS=${ns != null}"
                        )
                        return
                    }
                }
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                aec = null
                ns = null
                runCatching { rec.release() }
            }
        }
        onDiagnostic?.invoke("Mic capture failed to start (stage=$stage)", "Check RECORD_AUDIO permission or HAL")
    }

    @Synchronized
    private fun startAudioTrack() {
        releaseAudioTrack()
        for (rate in listOf(SAMPLE_RATE, 16000)) {
            val frameBytes = (if (rate == 16000) FRAME_SAMPLES * 2 else FRAME_SAMPLES) * 2
            val minBuf = AudioTrack.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) continue
            val bufSize = minBuf.coerceAtLeast(frameBytes * 6)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufSize)
                    .build()
            }.getOrNull() ?: continue

            if (track.state == AudioTrack.STATE_INITIALIZED) {
                runCatching { track.setVolume(AudioTrack.getMaxVolume()) }
                preferredOutputDevice?.let { dev ->
                    runCatching { track.setPreferredDevice(dev) }
                }
                runCatching { track.play() }
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    trackSampleRate = rate
                    audioTrack = track
                    prevUpsampleSample = 0
                    onDiagnostic?.invoke(
                        "Speaker/Earpiece AudioTrack started (${rate}Hz)",
                        "bufSize=$bufSize, preferredDevice=${preferredOutputDevice?.productName ?: "system"}"
                    )
                    return
                }
            }
            runCatching { track.release() }
        }
        onDiagnostic?.invoke("AudioTrack failed to start", "Both 8kHz and 16kHz playback failed")
    }

    private fun sendSilenceKeepAlive(packetBuf: ByteArray) {
        val addr = remoteAddress ?: return
        val port = remotePort
        if (port <= 0) return
        val pt = txPayloadType
        val silenceByte: Byte = if (pt == 8) 0xD5.toByte() else 0xFF.toByte()
        for (i in 12 until packetBuf.size) {
            packetBuf[i] = silenceByte
        }
        sendRtpFrame(packetBuf, pt, addr, port, isVoice = false)
    }

    private fun sendRtpFrame(
        packetBuf: ByteArray,
        pt: Int,
        addr: InetAddress,
        port: Int,
        isVoice: Boolean
    ) {
        synchronized(txLock) {
            val isFirst = sentFirstAudioPacket.compareAndSet(false, true)
            val seq = seqNum and 0xFFFF
            seqNum = (seqNum + 1) and 0xFFFF
            val ts = rtpTimestamp
            rtpTimestamp += FRAME_SAMPLES.toLong()
            if (isVoice) {
                sentVoiceFrame.set(true)
            }

            packetBuf[0] = 0x80.toByte()
            packetBuf[1] = ((if (isFirst) 0x80 else 0x00) or (pt and 0x7F)).toByte()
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

            runCatching {
                socket.send(DatagramPacket(packetBuf, packetBuf.size, addr, port))
                if (loggedFirstTx.compareAndSet(false, true)) {
                    onDiagnostic?.invoke(
                        "RTP TX flowing -> ${addr.hostAddress}:$port",
                        "PT=$pt seq=$seq"
                    )
                }
            }.onFailure { err ->
                val nowMs = System.currentTimeMillis()
                if (running.get() && nowMs - lastTxErrorLogMs >= 10_000L) {
                    lastTxErrorLogMs = nowMs
                    onDiagnostic?.invoke(
                        "RTP TX send error -> ${addr.hostAddress}:$port",
                        err.message ?: err.javaClass.simpleName
                    )
                }
            }
        }
    }

    private fun runTxLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
        val pcm8k = ShortArray(FRAME_SAMPLES)
        val pcmAccumulator = ShortArray(FRAME_SAMPLES * 8)
        var accSamples = 0
        val readChunk = ShortArray(FRAME_SAMPLES * 4)
        val encoded = ByteArray(FRAME_SAMPLES)
        val packetBuf = ByteArray(12 + FRAME_SAMPLES)
        var exactZeroFrames = 0
        var emptyReads = 0
        var errorReads = 0
        var lastTxMs = System.currentTimeMillis()
        var lastRate = recordSampleRate

        while (running.get()) {
            val nowMs = System.currentTimeMillis()
            val rec = audioRecord
            val isRecStopped = rec != null && (
                rec.state != AudioRecord.STATE_INITIALIZED ||
                    rec.recordingState != AudioRecord.RECORDSTATE_RECORDING
                )
            if (rec == null || isRecStopped) {
                if (!onHold.get() && nowMs - lastTxMs >= 80L) {
                    sendSilenceKeepAlive(packetBuf)
                    lastTxMs = nowMs
                }
                if (isRecStopped || errorReads >= 10) {
                    errorReads = 0
                    accSamples = 0
                    exactZeroFrames = 0
                    if (nowMs - lastMicRecoveryMs >= 1_500L) {
                        lastMicRecoveryMs = nowMs
                        onMicRecoveryNeeded?.invoke()
                        val nextStage = if (isRecStopped) 0 else (micStageIndex + 1) % 4
                        startAudioRecord(stage = nextStage)
                        lastRate = recordSampleRate
                    }
                } else {
                    errorReads++
                }
                Thread.sleep(20)
                continue
            }

            if (lastRate != recordSampleRate) {
                accSamples = 0
                lastRate = recordSampleRate
            }

            val is16k = (recordSampleRate == 16000)
            val neededSamples = if (is16k) FRAME_SAMPLES * 2 else FRAME_SAMPLES

            val readCount = runCatching {
                rec.read(
                    readChunk,
                    0,
                    minOf(neededSamples, pcmAccumulator.size - accSamples),
                    AudioRecord.READ_NON_BLOCKING
                )
            }.getOrDefault(-1)

            if (readCount < 0) {
                errorReads++
                if (!onHold.get() && nowMs - lastTxMs >= 100L) {
                    sendSilenceKeepAlive(packetBuf)
                    lastTxMs = nowMs
                }
                if (errorReads >= 10 && nowMs - lastMicRecoveryMs >= 1_500L) {
                    errorReads = 0
                    accSamples = 0
                    exactZeroFrames = 0
                    lastMicRecoveryMs = nowMs
                    onMicRecoveryNeeded?.invoke()
                    val nextStage = (micStageIndex + 1) % 4
                    startAudioRecord(stage = nextStage)
                    lastRate = recordSampleRate
                } else {
                    Thread.sleep(10)
                }
                continue
            }
            errorReads = 0

            if (readCount == 0) {
                emptyReads++
                if (!onHold.get() && nowMs - lastTxMs >= 100L) {
                    sendSilenceKeepAlive(packetBuf)
                    lastTxMs = nowMs
                }
                if (emptyReads >= 180 && nowMs - lastMicRecoveryMs >= 2_000L) {
                    emptyReads = 0
                    accSamples = 0
                    exactZeroFrames = 0
                    lastMicRecoveryMs = nowMs
                    onMicRecoveryNeeded?.invoke()
                    val nextStage = (micStageIndex + 1) % 4
                    startAudioRecord(stage = nextStage)
                    lastRate = recordSampleRate
                } else {
                    Thread.sleep(6)
                }
                continue
            }
            emptyReads = 0

            System.arraycopy(readChunk, 0, pcmAccumulator, accSamples, readCount)
            accSamples += readCount

            var sentFramesThisLoop = 0
            while (running.get() && accSamples >= neededSamples) {
                if (is16k) {
                    // 3-tap anti-aliasing low-pass filter for crisp 16kHz -> 8kHz voice downsampling
                    var prev = prevDownsampleInput.toInt()
                    for (i in 0 until FRAME_SAMPLES) {
                        val s0 = pcmAccumulator[i * 2].toInt()
                        val s1 = pcmAccumulator[i * 2 + 1].toInt()
                        val filtered = (prev + (s0 shl 1) + s1) shr 2
                        pcm8k[i] = filtered.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        prev = s1
                    }
                    prevDownsampleInput = prev.toShort()
                } else {
                    System.arraycopy(pcmAccumulator, 0, pcm8k, 0, FRAME_SAMPLES)
                }

                val remaining = accSamples - neededSamples
                if (remaining > 0) {
                    System.arraycopy(pcmAccumulator, neededSamples, pcmAccumulator, 0, remaining)
                }
                accSamples = remaining

                if (onHold.get()) {
                    exactZeroFrames = 0
                    continue
                }

                val isMutedNow = muted.get()
                if (!isMutedNow) {
                    var peak = 0
                    for (i in 0 until FRAME_SAMPLES) {
                        val a = abs(pcm8k[i].toInt())
                        if (a > peak) peak = a
                    }
                    if (peak == 0) {
                        exactZeroFrames++
                        val loopNowMs = System.currentTimeMillis()
                        if (exactZeroFrames >= 500 && loopNowMs - lastMicRecoveryMs >= 15_000L) {
                            exactZeroFrames = 0
                            accSamples = 0
                            lastMicRecoveryMs = loopNowMs
                            onMicRecoveryNeeded?.invoke()
                            val nextStage = (micStageIndex + 1) % 4
                            onDiagnostic?.invoke(
                                "Sustained silent mic capture (10s zero PCM) — recovering",
                                "Switching from stage=$micStageIndex to stage=$nextStage"
                            )
                            startAudioRecord(stage = nextStage)
                            lastRate = recordSampleRate
                            break
                        }
                    } else {
                        exactZeroFrames = 0
                    }
                } else {
                    exactZeroFrames = 0
                }

                if (isMutedNow) {
                    pcm8k.fill(0)
                } else {
                    val activePreset = voicePreset
                    if (activePreset != VoiceChangerPreset.NORMAL) {
                        voiceChanger.processFrame(pcm8k, FRAME_SAMPLES, activePreset)
                    }
                }

                recordMixedFrame(pcm8k, lastRxPcm)

                val pt = txPayloadType
                for (i in 0 until FRAME_SAMPLES) {
                    encoded[i] = if (pt == 8) linearToAlaw(pcm8k[i]) else linearToUlaw(pcm8k[i])
                }
                System.arraycopy(encoded, 0, packetBuf, 12, FRAME_SAMPLES)

                val addr = remoteAddress
                val port = remotePort
                if (addr != null && port > 0) {
                    // Gently space caught-up bursts so carrier jitter buffers receive smooth 20ms pacing
                    if (sentFramesThisLoop > 0) {
                        Thread.sleep(16)
                    }
                    sendRtpFrame(packetBuf, pt, addr, port, isVoice = true)
                    lastTxMs = System.currentTimeMillis()
                    sentFramesThisLoop++
                }
            }
        }
    }

    private fun runRxLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
        val rxBuf = ByteArray(1500)
        val rxPacket = DatagramPacket(rxBuf, rxBuf.size)

        while (running.get()) {
            try {
                rxPacket.length = rxBuf.size
                socket.receive(rxPacket)
                val len = rxPacket.length
                if (len <= 12) continue

                val vpxcc = rxBuf[0].toInt() and 0xFF
                val version = (vpxcc ushr 6) and 0x03
                if (version != 2) continue
                val csrcCount = vpxcc and 0x0F
                var headerBytes = 12 + csrcCount * 4
                val hasExtension = (vpxcc and 0x10) != 0
                if (hasExtension && len >= headerBytes + 4) {
                    val extLenWords = ((rxBuf[headerBytes + 2].toInt() and 0xFF) shl 8) or
                        (rxBuf[headerBytes + 3].toInt() and 0xFF)
                    headerBytes += 4 + extLenWords * 4
                }
                val hasPadding = (vpxcc and 0x20) != 0
                val padBytes = if (hasPadding && len > headerBytes) (rxBuf[len - 1].toInt() and 0xFF) else 0
                val payloadLen = len - headerBytes - padBytes
                if (payloadLen <= 0 || headerBytes >= len) continue

                val pt = rxBuf[1].toInt() and 0x7F
                if (pt != 0 && pt != 8) {
                    if (pt != 101 && loggedUnsupportedPt.compareAndSet(false, true)) {
                        onDiagnostic?.invoke(
                            "Unsupported incoming RTP payload PT=$pt",
                            "From ${rxPacket.address?.hostAddress}:${rxPacket.port}, expected 0 (PCMU) or 8 (PCMA)"
                        )
                    }
                    continue
                }

                // Extract 16-bit sequence number and 32-bit SSRC
                val pktSeq = ((rxBuf[2].toInt() and 0xFF) shl 8) or (rxBuf[3].toInt() and 0xFF)
                val pktSsrc = ((rxBuf[8].toInt() and 0xFF) shl 24) or
                    ((rxBuf[9].toInt() and 0xFF) shl 16) or
                    ((rxBuf[10].toInt() and 0xFF) shl 8) or
                    (rxBuf[11].toInt() and 0xFF)

                // Symmetric RTP NAT latching (only latch if we haven't already heard from the SDP endpoint)
                val rxAddr = rxPacket.address
                val rxPort = rxPacket.port
                if (rxAddr != null && !rxAddr.isLoopbackAddress && !rxAddr.isAnyLocalAddress && rxPort > 0) {
                    val curAddr = remoteAddress
                    val curPort = remotePort
                    if (curAddr == rxAddr && curPort == rxPort) {
                        receivedFromSdpEndpoint.set(true)
                    } else if (!receivedFromSdpEndpoint.get() && symmetricRtpLatched.compareAndSet(false, true)) {
                        remoteAddress = rxAddr
                        remotePort = rxPort
                        onDiagnostic?.invoke(
                            "Symmetric RTP latched -> ${rxAddr.hostAddress}:$rxPort",
                            "Replaced SDP endpoint ${curAddr?.hostAddress}:$curPort"
                        )
                    }
                }

                if (loggedFirstRx.compareAndSet(false, true)) {
                    onDiagnostic?.invoke(
                        "RTP RX flowing <- ${rxAddr?.hostAddress}:$rxPort",
                        "PT=$pt payloadBytes=$payloadLen ssrc=${pktSsrc.toUInt()}"
                    )
                }

                if (txPayloadType != pt) {
                    txPayloadType = pt
                }

                if (onHold.get()) continue

                val pcmOut = ShortArray(payloadLen)
                for (i in 0 until payloadLen) {
                    val sampleByte = rxBuf[headerBytes + i]
                    pcmOut[i] = if (pt == 8) alawToLinear(sampleByte) else ulawToLinear(sampleByte)
                }

                enqueueJitterFrame(pktSsrc, pktSeq, pcmOut)
            } catch (_: Exception) {
                // Socket timeout or stopped
            }
        }
    }

    private fun enqueueJitterFrame(pktSsrc: Int, rawSeq16: Int, pcm: ShortArray) {
        synchronized(jitterLock) {
            if (jitterActiveSsrc != null && jitterActiveSsrc != pktSsrc) {
                // Remote media source switched (e.g., 183 ringback -> 200 OK media gateway)
                jitterQueue.clear()
                jitterBaseSeq = null
                jitterNextSeq = null
                jitterStartedPlayback = false
                lastRxSeqExt = null
                rxCycles = 0
                consecutiveMissingFrames = 0
            }
            jitterActiveSsrc = pktSsrc

            val prevExt = lastRxSeqExt
            if (prevExt != null) {
                val prevLow = prevExt and 0xFFFF
                val delta = rawSeq16 - prevLow
                if (delta < -32768) {
                    rxCycles += 65536
                } else if (delta > 32768) {
                    // Reordered packet from before rollover
                    val extCandidate = (rxCycles - 65536).coerceAtLeast(0) + rawSeq16
                    insertFrameLocked(extCandidate, pcm)
                    return
                }
            }
            val extSeq = rxCycles + rawSeq16
            if (prevExt == null || extSeq > prevExt) {
                lastRxSeqExt = extSeq
            }
            insertFrameLocked(extSeq, pcm)
        }
    }

    private fun insertFrameLocked(extSeq: Int, pcm: ShortArray) {
        val next = jitterNextSeq
        if (next != null && extSeq < next - 2) {
            // Too late — already played past this frame
            return
        }
        if (jitterQueue.containsKey(extSeq)) {
            // Duplicate packet
            return
        }
        jitterQueue[extSeq] = pcm
        if (jitterBaseSeq == null) {
            jitterBaseSeq = extSeq
        }
        // Cap queue latency to ~320ms (16 frames)
        while (jitterQueue.size > MAX_JITTER_FRAMES) {
            val droppedKey = jitterQueue.firstKey()
            jitterQueue.remove(droppedKey)
            if (jitterNextSeq != null && droppedKey >= jitterNextSeq!!) {
                jitterNextSeq = droppedKey + 1
            }
        }
    }

    private fun runPlaybackLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        var trackWriteErrors = 0
        var nextTickNs = System.nanoTime()
        var frameDurationNs = 20_000_000L // default 20ms; adapts dynamically to carrier ptime

        while (running.get()) {
            val nowNs = System.nanoTime()
            val sleepNs = nextTickNs - nowNs
            if (sleepNs > 1_000_000L) {
                try {
                    Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt())
                } catch (_: InterruptedException) {
                    break
                }
            } else if (sleepNs < -100_000_000L) {
                // Re-sync clock if thread was stalled by OS scheduler
                nextTickNs = System.nanoTime()
            }

            if (onHold.get()) {
                nextTickNs += 20_000_000L
                continue
            }

            val pcmFrame: ShortArray? = popNextJitterFrame()
            if (pcmFrame == null) {
                nextTickNs += 20_000_000L
                continue
            }
            if (pcmFrame.size in 40..480) {
                frameDurationNs = (pcmFrame.size * 1_000_000_000L) / SAMPLE_RATE
            }
            nextTickNs += frameDurationNs

            if (pcmFrame.size >= FRAME_SAMPLES) {
                lastRxPcm = pcmFrame.copyOfRange(0, FRAME_SAMPLES)
            }

            var track = audioTrack
            if (track == null || track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                startAudioTrack()
                track = audioTrack
            }
            if (track != null) {
                val playbackSamples = if (trackSampleRate == 16000) {
                    // Smooth linear interpolation upsampling (8kHz -> 16kHz) — eliminates harsh ZOH hiss
                    ShortArray(pcmFrame.size * 2).also { up ->
                        var prev = prevUpsampleSample.toInt()
                        for (i in pcmFrame.indices) {
                            val cur = pcmFrame[i].toInt()
                            up[i * 2] = ((prev + cur) shr 1).toShort()
                            up[i * 2 + 1] = cur.toShort()
                            prev = cur
                        }
                        prevUpsampleSample = prev.toShort()
                    }
                } else {
                    pcmFrame
                }
                val written = runCatching {
                    track.write(playbackSamples, 0, playbackSamples.size, AudioTrack.WRITE_BLOCKING)
                }.getOrDefault(-1)
                if (written < 0) {
                    trackWriteErrors++
                    if (trackWriteErrors >= 3) {
                        trackWriteErrors = 0
                        startAudioTrack()
                    }
                } else {
                    trackWriteErrors = 0
                }
            }
        }
    }

    private fun popNextJitterFrame(): ShortArray? {
        synchronized(jitterLock) {
            if (!jitterStartedPlayback) {
                if (jitterQueue.size < JITTER_PREBUFFER_FRAMES) {
                    return null
                }
                jitterStartedPlayback = true
                jitterNextSeq = jitterQueue.firstKey()
            }

            val expected = jitterNextSeq ?: jitterQueue.firstKey().also { jitterNextSeq = it }
            val exact = jitterQueue.remove(expected)
            if (exact != null) {
                jitterNextSeq = expected + 1
                consecutiveMissingFrames = 0
                lastPlcPcm = if (exact.size == FRAME_SAMPLES) exact else exact.copyOf(FRAME_SAMPLES)
                return exact
            }

            // If buffered packets jumped ahead slightly, handle packet loss smoothly
            val firstAvail = jitterQueue.firstEntry()
            if (firstAvail != null && firstAvail.key < expected) {
                // Drain stale frame safely
                jitterQueue.remove(firstAvail.key)
                jitterNextSeq = firstAvail.key + 1
                consecutiveMissingFrames = 0
                lastPlcPcm = if (firstAvail.value.size == FRAME_SAMPLES) firstAvail.value else firstAvail.value.copyOf(FRAME_SAMPLES)
                return firstAvail.value
            }

            if (firstAvail != null && firstAvail.key - expected > 6) {
                // Large jump (e.g., DTX silence pause or network glitch): re-sync immediately
                jitterQueue.remove(firstAvail.key)
                jitterNextSeq = firstAvail.key + 1
                consecutiveMissingFrames = 0
                lastPlcPcm = if (firstAvail.value.size == FRAME_SAMPLES) firstAvail.value else firstAvail.value.copyOf(FRAME_SAMPLES)
                return firstAvail.value
            }

            // Gentle packet-loss concealment (PLC) for up to 3 missing 20ms frames
            consecutiveMissingFrames++
            return when {
                consecutiveMissingFrames <= 3 -> {
                    jitterNextSeq = expected + 1
                    val decay = when (consecutiveMissingFrames) {
                        1 -> 0.70f
                        2 -> 0.45f
                        else -> 0.20f
                    }
                    ShortArray(FRAME_SAMPLES) { i ->
                        (lastPlcPcm[i] * decay).toInt().toShort()
                    }
                }
                firstAvail != null -> {
                    // Re-buffer smoothly if stream dropped for a moment
                    jitterStartedPlayback = false
                    jitterNextSeq = firstAvail.key
                    null
                }
                else -> {
                    // No incoming packets yet (comfort silence pause)
                    jitterStartedPlayback = false
                    null
                }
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
        private const val SAMPLE_RATE = 8000
        private const val FRAME_SAMPLES = 160 // 20ms at 8kHz
        private const val JITTER_PREBUFFER_FRAMES = 3 // 60ms smooth low-latency pre-buffer
        private const val MAX_JITTER_FRAMES = 16 // 320ms max cap to keep latency tight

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
