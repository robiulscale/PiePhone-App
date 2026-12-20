package com.example.sip

import android.media.AudioDeviceInfo
import android.net.Network
import com.example.core.model.AccountRuntimeState
import com.example.core.model.ActiveCallSession
import com.example.core.model.CallDirection
import com.example.core.model.CallOutcome
import com.example.core.model.CallState
import com.example.core.model.RegistrationStatus
import com.example.core.model.SipAccount
import com.example.core.model.SipDiagnosticLog
import com.example.core.model.SipTransport
import com.example.core.model.SoftphoneSettings
import com.example.core.model.VoiceChangerPreset
import com.example.core.security.KeystoreSecretStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLSocketFactory

/**
 * Production-oriented Kotlin RFC 3261 SIP User Agent engine.
 * Performs real UDP, TCP, and TLS SIP signaling, STUN NAT discovery,
 * Digest authentication, SDP negotiation, RTP PCMU/PCMA voice streaming,
 * DTMF, Hold/Resume, and SIP REFER Blind/Attended call transfer.
 * Never fabricates or simulates SIP responses.
 */
class KotlinSipEngine(
    private val activeNetworkProvider: (() -> Network?)? = null
) : SipEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _accountStates = MutableStateFlow<Map<Long, AccountRuntimeState>>(emptyMap())
    override val accountStates: StateFlow<Map<Long, AccountRuntimeState>> = _accountStates.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallSession?>(null)
    override val activeCall: StateFlow<ActiveCallSession?> = _activeCall.asStateFlow()

    private val _heldCalls = MutableStateFlow<List<ActiveCallSession>>(emptyList())
    override val heldCalls: StateFlow<List<ActiveCallSession>> = _heldCalls.asStateFlow()

    private val _diagnosticLogs = MutableStateFlow<List<SipDiagnosticLog>>(emptyList())
    override val diagnosticLogs: StateFlow<List<SipDiagnosticLog>> = _diagnosticLogs.asStateFlow()

    private val _completedCalls = MutableSharedFlow<CompletedCallRecord>(extraBufferCapacity = 16)
    override val completedCalls: SharedFlow<CompletedCallRecord> = _completedCalls.asSharedFlow()

    private val _incomingMessages = MutableSharedFlow<IncomingSipMessage>(extraBufferCapacity = 16)
    override val incomingMessages: SharedFlow<IncomingSipMessage> = _incomingMessages.asSharedFlow()

    private val _micRecoveryRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    override val micRecoveryRequests: SharedFlow<Unit> = _micRecoveryRequests.asSharedFlow()

    private data class PendingSipMessage(
        val callId: String,
        val targetUri: String,
        val fromTag: String,
        val body: String,
        var authAttempts: Int = 0,
        val deferred: CompletableDeferred<Result<Unit>> = CompletableDeferred()
    )

    private val pendingSipMessages = ConcurrentHashMap<String, PendingSipMessage>()

    @Volatile
    private var settings = SoftphoneSettings()

    @Volatile
    private var currentPreferredDevice: AudioDeviceInfo? = null

    private val logSeq = AtomicLong(1L)

    private inner class AccountTransportContext(
        var account: SipAccount,
        var password: String,
        var localIp: String,
        var localPort: Int,
        var remoteHost: String,
        var remotePort: Int
    ) {
        val originalDomain: String = account.domain
        var regCallId: String = SipMessageCodec.newCallId(localIp)
        var regFromTag: String = SipMessageCodec.newTag()
        val cseq = AtomicInteger(1)
        var udpSocket: DatagramSocket? = null
        var tcpSocket: Socket? = null
        var tcpOutput: OutputStream? = null
        var readerJob: Job? = null
        var keepAliveJob: Job? = null
        var registerAuthAttempts = 0
        var sentAuthHeader = false
        var lastAuthRealm: String? = null
        var triedRealmAsDomain = false
        var triedUserAtRealmOrigDomain = false
        var triedUserAtRealmRealmDomain = false
        var bypassStun = false
        val receivedRegisterResponse = AtomicBoolean(false)

        var bypassedNatContact = false
        var contactSyncedForCurrentNat = false
        var lastSentContactIp: String = localIp
        var lastSentContactPort: Int = localPort
        @Volatile
        var closed = false

        fun sendRaw(
            rawSip: String,
            summary: String,
            targetAddress: InetAddress? = null,
            targetPort: Int? = null
        ) {
            if (closed) return
            if (rawSip.startsWith("REGISTER ", ignoreCase = true)) {
                lastSentContactIp = localIp
                lastSentContactPort = localPort
            }
            logSip("TX", account.accountName, summary, rawSip)
            val bytes = rawSip.toByteArray(Charsets.UTF_8)
            when (account.transport) {
                SipTransport.UDP -> {
                    val sock = udpSocket ?: return
                    val addr = targetAddress ?: StunClient.resolveIpv4HostAddress(remoteHost)
                    val port = targetPort?.takeIf { it > 0 } ?: remotePort
                    sock.send(DatagramPacket(bytes, bytes.size, addr, port))
                }
                SipTransport.TCP, SipTransport.TLS -> {
                    val out = tcpOutput ?: return
                    synchronized(out) {
                        out.write(bytes)
                        out.flush()
                    }
                }
            }
        }

        fun close() {
            closed = true
            readerJob?.cancel()
            keepAliveJob?.cancel()
            runCatching { udpSocket?.close() }
            runCatching { tcpSocket?.close() }
            udpSocket = null
            tcpSocket = null
            tcpOutput = null
        }
    }

    private data class CallContext(
        val callId: String,
        val sipCallId: String,
        val accountId: Long,
        val remoteUri: String,
        var remoteTargetUri: String = remoteUri,
        var routeSet: List<String> = emptyList(),
        val fromTag: String,
        var toTag: String? = null,
        var inviteCseq: Int = 1,
        var authRetried: Boolean = false,
        var rtpAdvertisedIp: String = "",
        var rtpAdvertisedPort: Int = 0,
        var pendingIncomingInvite: ParsedSipMessage.Request? = null,
        var rtpSession: RtpAudioSession? = null,
        var session: ActiveCallSession
    )

    private val accountContexts = ConcurrentHashMap<Long, AccountTransportContext>()
    private val registrationLocks = ConcurrentHashMap<Long, Mutex>()
    private val registerSupervisorJobs = ConcurrentHashMap<Long, Job>()
    private val activeCallContexts = ConcurrentHashMap<String, CallContext>()

    private fun lockForAccount(accountId: Long): Mutex =
        registrationLocks.getOrPut(accountId) { Mutex() }

    override fun updateSettings(settings: SoftphoneSettings) {
        this.settings = settings
    }

    override fun setPreferredOutputDevice(device: AudioDeviceInfo?) {
        currentPreferredDevice = device
        activeCallContexts.values.forEach { ctx ->
            ctx.rtpSession?.setPreferredOutputDevice(device)
        }
    }

    override suspend fun registerAccount(account: SipAccount, password: String) = withContext(Dispatchers.IO) {
        registerSupervisorJobs.remove(account.id)?.cancel()
        var createdCtx: AccountTransportContext? = null
        val proxyHostPort = account.outboundProxy.trim().ifBlank { "${account.domain}:${account.port}" }
        val remoteHost = proxyHostPort.substringBefore(":")
        val remotePort = proxyHostPort.substringAfter(":", account.port.toString()).toIntOrNull()
            ?: account.port
        val stunHost = account.stunServer.ifBlank { settings.defaultStunServer }
        val activeNet = runCatching { activeNetworkProvider?.invoke() }.getOrNull()

        lockForAccount(account.id).withLock {
            if (!account.isEnabled) {
                unregisterAccountLocked(account.id)
                return@withLock
            }
            if (account.domain.isBlank() || account.username.isBlank()) {
                updateAccountState(
                    account.id,
                    RegistrationStatus.FAILED,
                    "Missing SIP domain or username"
                )
                return@withLock
            }
            if (account.hasPassword && password.isBlank()) {
                updateAccountState(
                    account.id,
                    RegistrationStatus.FAILED,
                    "SIP password missing in Keystore — tap Edit & re-enter password"
                )
                return@withLock
            }

            accountContexts.remove(account.id)?.close()
            updateAccountState(account.id, RegistrationStatus.REGISTERING, "Resolving transport & NAT…")

            try {
                createdCtx = openAccountContextLocked(
                    account = account,
                    password = password,
                    remoteHost = remoteHost,
                    remotePort = remotePort,
                    stunHost = stunHost,
                    useStun = stunHost.isNotBlank(),
                    activeNet = activeNet
                )
            } catch (ex: Exception) {
                updateAccountState(
                    account.id,
                    RegistrationStatus.FAILED,
                    "Transport error: ${ex.message ?: ex.javaClass.simpleName}"
                )
                logSip(
                    "ERR",
                    account.accountName,
                    "Connect failed to $remoteHost:$remotePort",
                    ex.stackTraceToString().take(800)
                )
            }
        }

        val initialCtx = createdCtx ?: return@withContext
        val supervisorJob = scope.launch {
            superviseRegistration(
                initialCtx = initialCtx,
                remoteHost = remoteHost,
                remotePort = remotePort,
                activeNet = activeNet
            )
        }
        registerSupervisorJobs[account.id] = supervisorJob
    }

    private suspend fun openAccountContextLocked(
        account: SipAccount,
        password: String,
        remoteHost: String,
        remotePort: Int,
        stunHost: String,
        useStun: Boolean,
        activeNet: Network?
    ): AccountTransportContext {
        val outboundLocalIp = StunClient.resolveLocalIpv4ForTarget(remoteHost, remotePort, activeNet)
            ?: "127.0.0.1"
        val ctx = when (account.transport) {
            SipTransport.UDP -> {
                val sock = DatagramSocket()
                sock.soTimeout = 0
                if (activeNet != null) {
                    runCatching { activeNet.bindSocket(sock) }
                }
                val discoveredEndpoint = if (useStun && stunHost.isNotBlank()) {
                    StunClient.discoverMappedAddressOnSocket(
                        sock = sock,
                        stunServerSpec = stunHost,
                        timeoutMs = 1500,
                        fallbackLocalIp = outboundLocalIp
                    )
                } else {
                    StunClient.StunEndpoint(outboundLocalIp, sock.localPort, false)
                }
                val advertisedIp = if (discoveredEndpoint.isReflexive) {
                    discoveredEndpoint.ip
                } else {
                    outboundLocalIp
                }
                val advertisedPort = if (discoveredEndpoint.isReflexive && discoveredEndpoint.port > 0) {
                    discoveredEndpoint.port
                } else {
                    sock.localPort
                }
                AccountTransportContext(
                    account = account,
                    password = password,
                    localIp = advertisedIp,
                    localPort = advertisedPort,
                    remoteHost = remoteHost,
                    remotePort = remotePort
                ).apply {
                    udpSocket = sock
                    bypassStun = !useStun || !discoveredEndpoint.isReflexive
                }
            }
            SipTransport.TCP -> {
                val sock = Socket()
                if (activeNet != null) {
                    runCatching { activeNet.bindSocket(sock) }
                }
                sock.connect(InetSocketAddress(remoteHost, remotePort), 7000)
                val localIp = sock.localAddress?.hostAddress ?: outboundLocalIp
                AccountTransportContext(
                    account = account,
                    password = password,
                    localIp = localIp,
                    localPort = sock.localPort,
                    remoteHost = remoteHost,
                    remotePort = remotePort
                ).apply {
                    tcpSocket = sock
                    tcpOutput = sock.getOutputStream()
                }
            }
            SipTransport.TLS -> {
                val factory = SSLSocketFactory.getDefault()
                val sock = factory.createSocket()
                if (activeNet != null) {
                    runCatching { activeNet.bindSocket(sock) }
                }
                sock.connect(InetSocketAddress(remoteHost, remotePort), 8000)
                val localIp = sock.localAddress?.hostAddress ?: outboundLocalIp
                AccountTransportContext(
                    account = account,
                    password = password,
                    localIp = localIp,
                    localPort = sock.localPort,
                    remoteHost = remoteHost,
                    remotePort = remotePort
                ).apply {
                    tcpSocket = sock
                    tcpOutput = sock.getOutputStream()
                }
            }
        }

        accountContexts[account.id] = ctx
        val modeSuffix = if (account.transport == SipTransport.UDP && ctx.bypassStun) " • LAN/rport" else ""
        updateAccountState(
            account.id,
            RegistrationStatus.REGISTERING,
            "Sending REGISTER to $remoteHost:$remotePort (${account.transport.label}$modeSuffix)",
            publicEndpoint = "${ctx.localIp}:${ctx.localPort}"
        )

        startReaderLoop(ctx)
        startKeepAliveLoop(ctx)

        val regMsg = SipMessageCodec.buildRegister(
            account = account,
            localIp = ctx.localIp,
            localPort = ctx.localPort,
            callId = ctx.regCallId,
            cseq = ctx.cseq.getAndIncrement(),
            fromTag = ctx.regFromTag,
            expiresSec = account.registrationExpirySec
        )
        ctx.sendRaw(regMsg, "REGISTER ${account.aorUri}")
        return ctx
    }

    private suspend fun waitForRegisterReply(ctx: AccountTransportContext, waitMs: Long): Boolean {
        val stepMs = 100L
        var waited = 0L
        while (waited < waitMs) {
            if (ctx.closed || ctx.receivedRegisterResponse.get()) {
                return ctx.receivedRegisterResponse.get()
            }
            delay(stepMs)
            waited += stepMs
        }
        return ctx.receivedRegisterResponse.get()
    }

    private suspend fun superviseRegistration(
        initialCtx: AccountTransportContext,
        remoteHost: String,
        remotePort: Int,
        activeNet: Network?
    ) {
        val accountId = initialCtx.account.id
        if (initialCtx.account.transport != SipTransport.UDP) {
            if (!waitForRegisterReply(initialCtx, 8000L) &&
                !initialCtx.closed &&
                accountContexts[accountId] === initialCtx
            ) {
                updateAccountState(
                    accountId,
                    RegistrationStatus.FAILED,
                    "No response from $remoteHost:$remotePort (${initialCtx.account.transport.label} timeout)"
                )
            }
            return
        }

        // Attempt 1 already sent -> wait briefly, then retransmit once on the initial socket
        if (waitForRegisterReply(initialCtx, 900L)) return
        if (initialCtx.closed || accountContexts[accountId] !== initialCtx) return

        runCatching {
            val retryMsg = SipMessageCodec.buildRegister(
                account = initialCtx.account,
                localIp = initialCtx.localIp,
                localPort = initialCtx.localPort,
                callId = initialCtx.regCallId,
                cseq = initialCtx.cseq.getAndIncrement(),
                fromTag = initialCtx.regFromTag,
                expiresSec = initialCtx.account.registrationExpirySec
            )
            initialCtx.sendRaw(retryMsg, "REGISTER retry #1 (${initialCtx.account.aorUri})")
        }
        if (waitForRegisterReply(initialCtx, 1000L)) return
        if (initialCtx.closed || accountContexts[accountId] !== initialCtx) return

        // Phase 2: Open a fresh UDP socket WITHOUT STUN (local Wi-Fi/LAN IP + ;rport)
        // Fixes Wi-Fi routers with Symmetric NAT or SIP ALG that break when Via advertises STUN WAN IP/port.
        logSip(
            "TX",
            initialCtx.account.accountName,
            "No UDP reply with STUN/first socket; switching to clean local IP + rport fallback",
            "Target=$remoteHost:$remotePort"
        )
        var fallbackCtx: AccountTransportContext? = null
        lockForAccount(accountId).withLock {
            if (initialCtx.closed ||
                initialCtx.receivedRegisterResponse.get() ||
                accountContexts[accountId] !== initialCtx
            ) {
                return@withLock
            }
            val savedAccount = initialCtx.account.copy(domain = initialCtx.originalDomain)
            val savedPassword = initialCtx.password
            initialCtx.close()
            accountContexts.remove(accountId)

            runCatching {
                fallbackCtx = openAccountContextLocked(
                    account = savedAccount,
                    password = savedPassword,
                    remoteHost = remoteHost,
                    remotePort = remotePort,
                    stunHost = "",
                    useStun = false,
                    activeNet = activeNet
                )
            }.onFailure { err ->
                updateAccountState(
                    accountId,
                    RegistrationStatus.FAILED,
                    "UDP fallback error: ${err.message ?: err.javaClass.simpleName}"
                )
            }
        }

        val activeFallback = fallbackCtx ?: return
        val retryDelays = longArrayOf(1500L, 2000L, 2500L)
        for (idx in retryDelays.indices) {
            if (waitForRegisterReply(activeFallback, retryDelays[idx])) return
            if (activeFallback.closed || accountContexts[accountId] !== activeFallback) return
            if (idx < retryDelays.lastIndex) {
                runCatching {
                    val msg = SipMessageCodec.buildRegister(
                        account = activeFallback.account,
                        localIp = activeFallback.localIp,
                        localPort = activeFallback.localPort,
                        callId = activeFallback.regCallId,
                        cseq = activeFallback.cseq.getAndIncrement(),
                        fromTag = activeFallback.regFromTag,
                        expiresSec = activeFallback.account.registrationExpirySec
                    )
                    activeFallback.sendRaw(msg, "REGISTER LAN+rport retry #${idx + 1}")
                }
            }
        }

        if (!activeFallback.closed &&
            !activeFallback.receivedRegisterResponse.get() &&
            accountContexts[accountId] === activeFallback
        ) {
            updateAccountState(
                accountId,
                RegistrationStatus.FAILED,
                "No reply from $remoteHost:$remotePort (UDP). Wi-Fi router SIP ALG or ISP may block UDP — try clearing STUN or switching to TCP."
            )
            logSip(
                "ERR",
                activeFallback.account.accountName,
                "REGISTER timed out (UDP)",
                "No reply received from $remoteHost:$remotePort across STUN and LAN+rport modes."
            )
        }
    }

    override suspend fun unregisterAccount(accountId: Long) = withContext(Dispatchers.IO) {
        registerSupervisorJobs.remove(accountId)?.cancel()
        lockForAccount(accountId).withLock {
            unregisterAccountLocked(accountId)
        }
    }

    private fun unregisterAccountLocked(accountId: Long) {
        registerSupervisorJobs.remove(accountId)?.cancel()
        val ctx = accountContexts.remove(accountId)
        if (ctx != null) {
            runCatching {
                val msg = SipMessageCodec.buildRegister(
                    account = ctx.account,
                    localIp = ctx.localIp,
                    localPort = ctx.localPort,
                    callId = ctx.regCallId,
                    cseq = ctx.cseq.getAndIncrement(),
                    fromTag = ctx.regFromTag,
                    expiresSec = 0
                )
                ctx.sendRaw(msg, "UNREGISTER ${ctx.account.aorUri}")
            }
            ctx.close()
        }
        updateAccountState(accountId, RegistrationStatus.OFFLINE, "Offline")
    }

    override suspend fun sendSipMessage(
        account: SipAccount,
        password: String,
        target: String,
        text: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanTarget = target.trim()
        val cleanText = text.trim()
        if (cleanTarget.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a recipient phone number or SIP URI."))
        }
        if (cleanText.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Message text cannot be empty."))
        }
        val ctx = accountContexts[account.id]
            ?: return@withContext Result.failure(
                IllegalStateException("SIP account '${account.accountName}' is not connected.")
            )
        val regState = _accountStates.value[account.id]?.status
        if (regState != RegistrationStatus.REGISTERED) {
            return@withContext Result.failure(
                IllegalStateException("SIP account '${account.accountName}' is ${regState?.label ?: "Offline"}. Register first.")
            )
        }
        ctx.password = password
        val callId = SipMessageCodec.newCallId(ctx.localIp)
        val fromTag = SipMessageCodec.newTag()
        val targetUri = SipMessageCodec.normalizeTargetUri(cleanTarget, ctx.account.domain)
        val pending = PendingSipMessage(
            callId = callId,
            targetUri = targetUri,
            fromTag = fromTag,
            body = cleanText
        )
        pendingSipMessages[callId] = pending
        try {
            val raw = SipMessageCodec.buildMessage(
                account = ctx.account,
                targetUri = targetUri,
                localIp = ctx.localIp,
                localPort = ctx.localPort,
                callId = callId,
                cseq = ctx.cseq.getAndIncrement(),
                fromTag = fromTag,
                body = cleanText
            )
            ctx.sendRaw(raw, "MESSAGE -> $targetUri")
            withTimeoutOrNull(12_000L) {
                pending.deferred.await()
            } ?: Result.failure(IllegalStateException("Timed out waiting for SIP server reply."))
        } catch (ex: Exception) {
            Result.failure(ex)
        } finally {
            pendingSipMessages.remove(callId)
        }
    }

    override suspend fun placeCall(
        account: SipAccount,
        password: String,
        target: String,
        isVideo: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        val ctx = accountContexts[account.id]
            ?: return@withContext Result.failure(
                IllegalStateException("Account '${account.accountName}' is not connected. Enable & register the SIP account first.")
            )
        val regState = _accountStates.value[account.id]?.status
        if (regState != RegistrationStatus.REGISTERED) {
            return@withContext Result.failure(
                IllegalStateException("Account '${account.accountName}' is ${regState?.label ?: "Offline"}. Registration must succeed before calling.")
            )
        }
        if (target.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a phone number or SIP URI."))
        }

        // Put existing active call on hold if starting a second call (for attended transfer, etc.)
        _activeCall.value?.let { current ->
            if (current.state == CallState.CONNECTED) {
                setHold(current.callId, true)
            }
        }

        val effectiveAccount = if (ctx.triedRealmAsDomain || ctx.triedUserAtRealmOrigDomain || ctx.triedUserAtRealmRealmDomain) {
            ctx.account
        } else {
            account
        }
        ctx.password = password
        val callId = UUID.randomUUID().toString()
        val sipCallId = SipMessageCodec.newCallId(ctx.localIp)
        val fromTag = SipMessageCodec.newTag()
        val targetUri = SipMessageCodec.normalizeTargetUri(target, effectiveAccount.domain)
        val initialPt = if (effectiveAccount.audioCodecs.firstOrNull()?.equals("PCMA", true) == true) 8 else 0
        val rtp = RtpAudioSession(
            initialPayloadType = initialPt,
            enableAec = settings.echoCancellation,
            enableNs = settings.noiseSuppression,
            onDiagnostic = { summary, detail ->
                logSip("RTP", effectiveAccount.accountName, summary, detail)
            },
            onMicRecoveryNeeded = {
                _micRecoveryRequests.tryEmit(Unit)
            }
        ).apply {
            currentPreferredDevice?.let { setPreferredOutputDevice(it) }
        }
        runCatching { activeNetworkProvider?.invoke()?.bindSocket(rtp.rawSocket) }
        val stunHost = effectiveAccount.stunServer.ifBlank { settings.defaultStunServer }
        val rtpMapped = if (!ctx.bypassStun && effectiveAccount.transport == SipTransport.UDP && stunHost.isNotBlank()) {
            StunClient.discoverMappedAddressOnSocket(rtp.rawSocket, stunHost, timeoutMs = 750, fallbackLocalIp = ctx.localIp)
        } else {
            null
        }
        val rtpPublicIp = if (rtpMapped?.isReflexive == true) rtpMapped.ip else ctx.localIp
        val rtpPublicPort = if (rtpMapped?.isReflexive == true && rtpMapped.port > 0) rtpMapped.port else rtp.localPort
        val videoRtpPort = if (isVideo) rtpPublicPort + 2 else 0
        val sdp = SipMessageCodec.buildSdpOffer(
            localIp = rtpPublicIp,
            audioRtpPort = rtpPublicPort,
            audioCodecs = effectiveAccount.audioCodecs,
            includeVideo = isVideo,
            videoRtpPort = videoRtpPort,
            videoCodecs = effectiveAccount.videoCodecs
        )
        val inviteCseq = ctx.cseq.getAndIncrement()
        val inviteMsg = SipMessageCodec.buildInvite(
            account = effectiveAccount,
            targetUri = targetUri,
            localIp = ctx.localIp,
            localPort = ctx.localPort,
            callId = sipCallId,
            cseq = inviteCseq,
            fromTag = fromTag,
            sdpBody = sdp
        )

        val session = ActiveCallSession(
            callId = callId,
            sipCallId = sipCallId,
            accountId = effectiveAccount.id,
            accountName = effectiveAccount.accountName,
            remoteUri = targetUri,
            remoteDisplayName = SipMessageCodec.extractDisplayName(targetUri),
            isVideoCall = isVideo,
            direction = CallDirection.OUTGOING,
            state = CallState.DIALING,
            isSpeakerOn = isVideo && settings.defaultSpeakerForVideo,
            statusMessage = "Sending INVITE to ${effectiveAccount.domain}…"
        )
        val callCtx = CallContext(
            callId = callId,
            sipCallId = sipCallId,
            accountId = account.id,
            remoteUri = targetUri,
            fromTag = fromTag,
            inviteCseq = inviteCseq,
            rtpAdvertisedIp = rtpPublicIp,
            rtpAdvertisedPort = rtpPublicPort,
            rtpSession = rtp,
            session = session
        )
        activeCallContexts[callId] = callCtx
        _activeCall.value = session

        return@withContext runCatching {
            ctx.sendRaw(inviteMsg, "INVITE $targetUri")
            callId
        }.onFailure { err ->
            rtp.stop()
            activeCallContexts.remove(callId)
            _activeCall.value = null
            emitCompletedCall(session, CallOutcome.FAILED)
        }
    }

    override suspend fun answerCall(callId: String, isVideo: Boolean) = withContext(Dispatchers.IO) {
        val callCtx = activeCallContexts[callId] ?: return@withContext
        val accountCtx = accountContexts[callCtx.accountId] ?: return@withContext
        val inviteReq = callCtx.pendingIncomingInvite ?: return@withContext
        val remoteSdp = SipMessageCodec.parseSdp(inviteReq.body)

        val rtp = RtpAudioSession(
            initialPayloadType = remoteSdp?.codecPayloadType ?: 0,
            enableAec = settings.echoCancellation,
            enableNs = settings.noiseSuppression,
            onDiagnostic = { summary, detail ->
                logSip("RTP", accountCtx.account.accountName, summary, detail)
            },
            onMicRecoveryNeeded = {
                _micRecoveryRequests.tryEmit(Unit)
            }
        ).apply {
            currentPreferredDevice?.let { setPreferredOutputDevice(it) }
        }
        runCatching { activeNetworkProvider?.invoke()?.bindSocket(rtp.rawSocket) }
        val stunHost = accountCtx.account.stunServer.ifBlank { settings.defaultStunServer }
        val rtpMapped = if (!accountCtx.bypassStun && accountCtx.account.transport == SipTransport.UDP && stunHost.isNotBlank()) {
            StunClient.discoverMappedAddressOnSocket(rtp.rawSocket, stunHost, timeoutMs = 650, fallbackLocalIp = accountCtx.localIp)
        } else {
            null
        }
        val rtpPublicIp = if (rtpMapped?.isReflexive == true) rtpMapped.ip else accountCtx.localIp
        val rtpPublicPort = if (rtpMapped?.isReflexive == true && rtpMapped.port > 0) rtpMapped.port else rtp.localPort
        callCtx.rtpAdvertisedIp = rtpPublicIp
        callCtx.rtpAdvertisedPort = rtpPublicPort
        callCtx.rtpSession = rtp

        val toTag = callCtx.toTag ?: SipMessageCodec.newTag().also { callCtx.toTag = it }
        val offeredCodecs = if (remoteSdp != null) {
            listOf(if (remoteSdp.codecPayloadType == 8) "PCMA" else "PCMU")
        } else {
            accountCtx.account.audioCodecs
        }
        val sdp = SipMessageCodec.buildSdpOffer(
            localIp = rtpPublicIp,
            audioRtpPort = rtpPublicPort,
            audioCodecs = offeredCodecs,
            includeVideo = isVideo && remoteSdp?.videoPort != null,
            videoRtpPort = if (isVideo) rtpPublicPort + 2 else 0,
            videoCodecs = accountCtx.account.videoCodecs
        )
        val okResp = SipMessageCodec.buildResponse(
            request = inviteReq,
            statusCode = 200,
            reasonPhrase = "OK",
            localIp = accountCtx.localIp,
            localPort = accountCtx.localPort,
            transport = accountCtx.account.transport,
            toTag = toTag,
            contactUser = accountCtx.account.username,
            sdpBody = sdp
        )
        accountCtx.sendRaw(okResp, "200 OK (Answer ${callCtx.remoteUri})")

        if (remoteSdp != null && remoteSdp.remoteIp != "0.0.0.0" && remoteSdp.audioPort > 0) {
            rtp.start(remoteSdp.remoteIp, remoteSdp.audioPort, remoteSdp.codecPayloadType)
            logSip(
                "RTP",
                accountCtx.account.accountName,
                "Media active -> ${remoteSdp.remoteIp}:${remoteSdp.audioPort} (PT=${remoteSdp.codecPayloadType} ${remoteSdp.codecName})",
                "Local RTP port=${rtp.localPort}, Advertised=${rtpPublicIp}:${rtpPublicPort}"
            )
        }

        val updated = callCtx.session.copy(
            state = CallState.CONNECTED,
            isVideoCall = isVideo,
            connectedTimeMs = System.currentTimeMillis(),
            negotiatedCodec = remoteSdp?.codecName ?: "PCMU/8000",
            statusMessage = "Connected"
        )
        callCtx.session = updated
        _activeCall.value = updated
    }

    override suspend fun rejectCall(callId: String) = withContext(Dispatchers.IO) {
        val callCtx = activeCallContexts.remove(callId) ?: return@withContext
        val accountCtx = accountContexts[callCtx.accountId]
        val inviteReq = callCtx.pendingIncomingInvite
        if (accountCtx != null && inviteReq != null) {
            val decline = SipMessageCodec.buildResponse(
                request = inviteReq,
                statusCode = 603,
                reasonPhrase = "Decline",
                localIp = accountCtx.localIp,
                localPort = accountCtx.localPort,
                transport = accountCtx.account.transport,
                toTag = callCtx.toTag ?: SipMessageCodec.newTag()
            )
            accountCtx.sendRaw(decline, "603 Decline ${callCtx.remoteUri}")
        }
        callCtx.rtpSession?.stop()
        if (_activeCall.value?.callId == callId) _activeCall.value = null
        emitCompletedCall(callCtx.session, CallOutcome.DECLINED)
    }

    override suspend fun endCall(callId: String) = withContext(Dispatchers.IO) {
        val callCtx = activeCallContexts.remove(callId) ?: return@withContext
        val accountCtx = accountContexts[callCtx.accountId]
        if (accountCtx != null) {
            when (callCtx.session.state) {
                CallState.DIALING, CallState.RINGING_OUTGOING -> {
                    val cancel = SipMessageCodec.buildInDialogRequest(
                        method = "CANCEL",
                        account = accountCtx.account,
                        targetUri = callCtx.remoteUri,
                        localIp = accountCtx.localIp,
                        localPort = accountCtx.localPort,
                        callId = callCtx.sipCallId,
                        cseq = callCtx.inviteCseq,
                        fromTag = callCtx.fromTag,
                        toTag = null
                    )
                    accountCtx.sendRaw(cancel, "CANCEL ${callCtx.remoteUri}")
                }
                CallState.CONNECTED, CallState.ON_HOLD, CallState.TRANSFERRING -> {
                    val bye = SipMessageCodec.buildInDialogRequest(
                        method = "BYE",
                        account = accountCtx.account,
                        targetUri = callCtx.remoteTargetUri,
                        localIp = accountCtx.localIp,
                        localPort = accountCtx.localPort,
                        callId = callCtx.sipCallId,
                        cseq = accountCtx.cseq.getAndIncrement(),
                        fromTag = callCtx.fromTag,
                        toTag = callCtx.toTag,
                        routeHeaders = callCtx.routeSet,
                        toUri = callCtx.remoteUri
                    )
                    accountCtx.sendRaw(bye, "BYE ${callCtx.remoteTargetUri}")
                }
                else -> Unit
            }
        }
        callCtx.rtpSession?.stop()
        if (_activeCall.value?.callId == callId) {
            _activeCall.value = _heldCalls.value.firstOrNull()
        }
        refreshHeldCalls()
        val outcome = when {
            callCtx.session.connectedTimeMs != null -> CallOutcome.ANSWERED
            callCtx.session.direction == CallDirection.INCOMING -> CallOutcome.MISSED
            else -> CallOutcome.FAILED
        }
        emitCompletedCall(callCtx.session, outcome)
    }

    override suspend fun setHold(callId: String, hold: Boolean) = withContext(Dispatchers.IO) {
        val callCtx = activeCallContexts[callId] ?: return@withContext
        val accountCtx = accountContexts[callCtx.accountId] ?: return@withContext
        val rtp = callCtx.rtpSession ?: return@withContext
        rtp.setHold(hold)

        val rtpIp = callCtx.rtpAdvertisedIp.ifBlank { accountCtx.localIp }
        val rtpPort = if (callCtx.rtpAdvertisedPort > 0) callCtx.rtpAdvertisedPort else rtp.localPort
        val sdp = SipMessageCodec.buildSdpOffer(
            localIp = rtpIp,
            audioRtpPort = rtpPort,
            audioCodecs = accountCtx.account.audioCodecs,
            includeVideo = callCtx.session.isVideoCall,
            videoRtpPort = if (callCtx.session.isVideoCall) rtpPort + 2 else 0,
            videoCodecs = accountCtx.account.videoCodecs,
            onHold = hold
        )
        val reInvite = SipMessageCodec.buildReInvite(
            account = accountCtx.account,
            targetUri = callCtx.remoteTargetUri,
            localIp = accountCtx.localIp,
            localPort = accountCtx.localPort,
            callId = callCtx.sipCallId,
            cseq = accountCtx.cseq.getAndIncrement(),
            fromTag = callCtx.fromTag,
            toTag = callCtx.toTag,
            sdpBody = sdp,
            routeHeaders = callCtx.routeSet,
            toUri = callCtx.remoteUri
        )
        accountCtx.sendRaw(reInvite, if (hold) "re-INVITE (Hold)" else "re-INVITE (Resume)")

        val updated = callCtx.session.copy(
            state = if (hold) CallState.ON_HOLD else CallState.CONNECTED,
            statusMessage = if (hold) "Call on hold" else "Connected"
        )
        callCtx.session = updated
        if (_activeCall.value?.callId == callId) {
            _activeCall.value = updated
        }
        refreshHeldCalls()
    }

    override suspend fun sendDtmf(callId: String, digit: Char): Unit = withContext(Dispatchers.IO) {
        val callCtx = activeCallContexts[callId] ?: return@withContext
        callCtx.rtpSession?.sendDtmfEvent(digit)
        val accountCtx = accountContexts[callCtx.accountId] ?: return@withContext
        val infoMsg = SipMessageCodec.buildInDialogRequest(
            method = "INFO",
            account = accountCtx.account,
            targetUri = callCtx.remoteTargetUri,
            localIp = accountCtx.localIp,
            localPort = accountCtx.localPort,
            callId = callCtx.sipCallId,
            cseq = accountCtx.cseq.getAndIncrement(),
            fromTag = callCtx.fromTag,
            toTag = callCtx.toTag,
            contentType = "application/dtmf-relay",
            body = "Signal=$digit\r\nDuration=160\r\n",
            routeHeaders = callCtx.routeSet,
            toUri = callCtx.remoteUri
        )
        runCatching { accountCtx.sendRaw(infoMsg, "INFO DTMF '$digit'") }
        Unit
    }

    override suspend fun blindTransfer(callId: String, targetUri: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val callCtx = activeCallContexts[callId]
                ?: return@withContext Result.failure(IllegalStateException("Call is not active"))
            val accountCtx = accountContexts[callCtx.accountId]
                ?: return@withContext Result.failure(IllegalStateException("SIP transport offline"))
            val normalizedTarget = SipMessageCodec.normalizeTargetUri(targetUri, accountCtx.account.domain)
            val refer = SipMessageCodec.buildInDialogRequest(
                method = "REFER",
                account = accountCtx.account,
                targetUri = callCtx.remoteTargetUri,
                localIp = accountCtx.localIp,
                localPort = accountCtx.localPort,
                callId = callCtx.sipCallId,
                cseq = accountCtx.cseq.getAndIncrement(),
                fromTag = callCtx.fromTag,
                toTag = callCtx.toTag,
                extraHeaders = listOf(
                    "Refer-To: <$normalizedTarget>",
                    "Referred-By: <${accountCtx.account.aorUri}>"
                ),
                routeHeaders = callCtx.routeSet,
                toUri = callCtx.remoteUri
            )
            return@withContext runCatching {
                accountCtx.sendRaw(refer, "REFER (Blind Transfer -> $normalizedTarget)")
                val updated = callCtx.session.copy(
                    state = CallState.TRANSFERRING,
                    statusMessage = "Transferring to $normalizedTarget…"
                )
                callCtx.session = updated
                _activeCall.value = updated
            }
        }

    override suspend fun attendedTransfer(callId: String, targetCallId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val callA = activeCallContexts[callId]
                ?: return@withContext Result.failure(IllegalStateException("Primary call not found"))
            val callB = activeCallContexts[targetCallId]
                ?: return@withContext Result.failure(IllegalStateException("Consultation call not found"))
            val accountCtx = accountContexts[callA.accountId]
                ?: return@withContext Result.failure(IllegalStateException("SIP transport offline"))
            val replacesParam = "${callB.sipCallId};to-tag=${callB.toTag.orEmpty()};from-tag=${callB.fromTag}"
            val referTo = "<${callB.remoteUri}?Replaces=$replacesParam>"
            val refer = SipMessageCodec.buildInDialogRequest(
                method = "REFER",
                account = accountCtx.account,
                targetUri = callA.remoteUri,
                localIp = accountCtx.localIp,
                localPort = accountCtx.localPort,
                callId = callA.sipCallId,
                cseq = accountCtx.cseq.getAndIncrement(),
                fromTag = callA.fromTag,
                toTag = callA.toTag,
                extraHeaders = listOf(
                    "Refer-To: $referTo",
                    "Referred-By: <${accountCtx.account.aorUri}>"
                )
            )
            return@withContext runCatching {
                accountCtx.sendRaw(refer, "REFER (Attended Transfer)")
                val updated = callA.session.copy(
                    state = CallState.TRANSFERRING,
                    statusMessage = "Attended transfer initiated…"
                )
                callA.session = updated
                _activeCall.value = updated
            }
        }

    override fun toggleMute(callId: String, muted: Boolean) {
        val ctx = activeCallContexts[callId] ?: return
        ctx.rtpSession?.setMuted(muted)
        ctx.session = ctx.session.copy(isMuted = muted)
        if (_activeCall.value?.callId == callId) _activeCall.value = ctx.session
    }

    override fun setVoicePreset(callId: String, preset: VoiceChangerPreset) {
        val ctx = activeCallContexts[callId] ?: return
        ctx.rtpSession?.setVoicePreset(preset)
        ctx.session = ctx.session.copy(voicePreset = preset)
        if (_activeCall.value?.callId == callId) _activeCall.value = ctx.session
    }

    override fun toggleVideoMute(callId: String, muted: Boolean) {
        val ctx = activeCallContexts[callId] ?: return
        ctx.session = ctx.session.copy(isVideoMuted = muted)
        if (_activeCall.value?.callId == callId) _activeCall.value = ctx.session
    }

    override fun toggleCameraFacing(callId: String) {
        val ctx = activeCallContexts[callId] ?: return
        ctx.session = ctx.session.copy(isFrontCamera = !ctx.session.isFrontCamera)
        if (_activeCall.value?.callId == callId) _activeCall.value = ctx.session
    }

    override fun startRecording(callId: String, outputFile: File): Result<Unit> {
        val ctx = activeCallContexts[callId]
            ?: return Result.failure(IllegalStateException("No active call"))
        val rtp = ctx.rtpSession
            ?: return Result.failure(IllegalStateException("Audio media stream not started yet"))
        return runCatching {
            rtp.startRecording(outputFile)
            ctx.session = ctx.session.copy(
                isRecording = true,
                recordingPath = outputFile.absolutePath
            )
            if (_activeCall.value?.callId == callId) _activeCall.value = ctx.session
        }
    }

    override fun stopRecording(callId: String) {
        val ctx = activeCallContexts[callId] ?: return
        ctx.rtpSession?.stopRecording()
        ctx.session = ctx.session.copy(isRecording = false)
        if (_activeCall.value?.callId == callId) _activeCall.value = ctx.session
    }

    override fun updateAccountBalance(accountId: Long, balanceText: String) {
        _accountStates.update { current ->
            val prev = current[accountId] ?: AccountRuntimeState(accountId = accountId)
            current + (
                accountId to prev.copy(
                    accountBalance = balanceText,
                    balanceUpdatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    override fun clearDiagnostics() {
        _diagnosticLogs.value = emptyList()
    }

    override fun shutdown() {
        registerSupervisorJobs.values.forEach { it.cancel() }
        registerSupervisorJobs.clear()
        activeCallContexts.values.forEach { it.rtpSession?.stop() }
        activeCallContexts.clear()
        accountContexts.values.forEach { it.close() }
        accountContexts.clear()
        scope.cancel()
    }

    private fun startReaderLoop(ctx: AccountTransportContext) {
        ctx.readerJob = scope.launch {
            if (ctx.account.transport == SipTransport.UDP) {
                val buf = ByteArray(8192)
                val packet = DatagramPacket(buf, buf.size)
                while (isActive && !ctx.closed) {
                    try {
                        ctx.udpSocket?.receive(packet) ?: break
                        val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val srcAddr = packet.address
                        val srcPort = packet.port
                        if (raw.isNotBlank()) handleIncomingSip(ctx, raw, srcAddr, srcPort)
                    } catch (ex: Exception) {
                        if (!ctx.closed) {
                            updateAccountState(
                                ctx.account.id,
                                RegistrationStatus.FAILED,
                                "UDP receive error: ${ex.message}"
                            )
                            val acc = ctx.account
                            val pwd = ctx.password
                            scope.launch {
                                delay(3000L)
                                if (!ctx.closed && acc.isEnabled) {
                                    registerAccount(acc, pwd)
                                }
                            }
                        }
                        break
                    }
                }
            } else {
                val stream = ctx.tcpSocket?.getInputStream() ?: return@launch
                readTcpSipFrames(ctx, BufferedInputStream(stream))
            }
        }
    }

    private fun readTcpSipFrames(ctx: AccountTransportContext, input: InputStream) {
        val buffer = ByteArray(16384)
        val acc = StringBuilder()
        while (!ctx.closed) {
            try {
                val read = input.read(buffer)
                if (read <= 0) {
                    if (!ctx.closed) {
                        updateAccountState(ctx.account.id, RegistrationStatus.FAILED, "Server closed connection")
                    }
                    break
                }
                acc.append(String(buffer, 0, read, Charsets.UTF_8))
                while (true) {
                    val text = acc.toString().replace("\r\n", "\n")
                    val sep = text.indexOf("\n\n")
                    if (sep < 0) break
                    val headersBlock = text.substring(0, sep)
                    val contentLength = Regex("""(?im)^(?:Content-Length|l)\s*:\s*(\d+)""")
                        .find(headersBlock)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val totalBytesNeeded = sep + 2 + contentLength
                    if (text.length < totalBytesNeeded) break
                    val fullMsg = text.substring(0, totalBytesNeeded)
                    acc.clear()
                    acc.append(text.substring(totalBytesNeeded))
                    handleIncomingSip(ctx, fullMsg)
                }
            } catch (ex: Exception) {
                if (!ctx.closed) {
                    updateAccountState(ctx.account.id, RegistrationStatus.FAILED, "Stream error: ${ex.message}")
                }
                break
            }
        }
    }

    private fun startKeepAliveLoop(ctx: AccountTransportContext) {
        ctx.keepAliveJob = scope.launch {
            val intervalMs = if (ctx.account.transport == SipTransport.UDP) {
                settings.keepAliveIntervalSec.coerceIn(15, 25) * 1000L
            } else {
                settings.keepAliveIntervalSec.coerceIn(15, 120) * 1000L
            }
            var elapsed = 0L
            val refreshMs = (ctx.account.registrationExpirySec.coerceAtLeast(60) * 750L)
            while (isActive && !ctx.closed) {
                delay(intervalMs)
                elapsed += intervalMs
                val status = _accountStates.value[ctx.account.id]?.status
                if (status == RegistrationStatus.REGISTERED) {
                    if (elapsed >= refreshMs) {
                        elapsed = 0L
                        ctx.registerAuthAttempts = 0
                        val reg = SipMessageCodec.buildRegister(
                            account = ctx.account,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = ctx.regCallId,
                            cseq = ctx.cseq.getAndIncrement(),
                            fromTag = ctx.regFromTag,
                            expiresSec = ctx.account.registrationExpirySec
                        )
                        runCatching { ctx.sendRaw(reg, "REGISTER refresh") }
                    } else {
                        val opt = SipMessageCodec.buildOptions(
                            account = ctx.account,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = SipMessageCodec.newCallId(ctx.localIp),
                            cseq = ctx.cseq.getAndIncrement()
                        )
                        runCatching { ctx.sendRaw(opt, "OPTIONS keep-alive") }
                    }
                }
            }
        }
    }

    private fun handleIncomingSip(
        ctx: AccountTransportContext,
        raw: String,
        sourceAddress: InetAddress? = null,
        sourcePort: Int? = null
    ) {
        val msg = SipMessageCodec.parse(raw) ?: return
        when (msg) {
            is ParsedSipMessage.Response -> handleSipResponse(ctx, msg)
            is ParsedSipMessage.Request -> handleSipRequest(ctx, msg, sourceAddress, sourcePort)
        }
    }

    private fun handleSipResponse(ctx: AccountTransportContext, resp: ParsedSipMessage.Response) {
        val cseqHeader = resp.header("CSeq").orEmpty()
        val method = cseqHeader.substringAfter(" ", "").trim().uppercase()
        val sipCallId = resp.header("Call-ID").orEmpty()
        logSip("RX", ctx.account.accountName, "${resp.statusCode} ${resp.reasonPhrase} ($method)", resp.raw)

        if (method == "REGISTER") {
            ctx.receivedRegisterResponse.set(true)
            registerSupervisorJobs.remove(ctx.account.id)?.cancel()

            // Sync reflexive NAT IP/port from server Via received/rport when using UDP
            if (ctx.account.transport == SipTransport.UDP) {
                val via = resp.header("Via").orEmpty()
                val receivedIp = Regex("""received=([0-9a-fA-F.:]+)""").find(via)?.groupValues?.getOrNull(1)
                val rportVal = Regex("""rport=(\d+)""").find(via)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (!receivedIp.isNullOrBlank()) ctx.localIp = receivedIp
                if (rportVal != null && rportVal > 0) ctx.localPort = rportVal
            }

            extractBalanceFromMessage(resp, ctx.account.balanceCurrency)?.let { bal ->
                updateAccountBalance(ctx.account.id, bal)
            }
            when (resp.statusCode) {
                200 -> {
                    ctx.registerAuthAttempts = 0
                    val contactEndpointChanged = ctx.account.transport == SipTransport.UDP &&
                        (ctx.localIp != ctx.lastSentContactIp || ctx.localPort != ctx.lastSentContactPort)
                    if (contactEndpointChanged && !ctx.contactSyncedForCurrentNat) {
                        ctx.contactSyncedForCurrentNat = true
                        val natSyncReg = SipMessageCodec.buildRegister(
                            account = ctx.account,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = ctx.regCallId,
                            cseq = ctx.cseq.getAndIncrement(),
                            fromTag = ctx.regFromTag,
                            expiresSec = ctx.account.registrationExpirySec
                        )
                        runCatching {
                            ctx.sendRaw(natSyncReg, "REGISTER (NAT Contact sync ${ctx.localIp}:${ctx.localPort})")
                        }
                    } else {
                        ctx.contactSyncedForCurrentNat = false
                    }
                    updateAccountState(
                        ctx.account.id,
                        RegistrationStatus.REGISTERED,
                        "200 OK (${ctx.account.transport.label})",
                        publicEndpoint = "${ctx.localIp}:${ctx.localPort}"
                    )
                }
                401, 407 -> {

                    val challenge = SipMessageCodec.parseChallenge(resp)
                    if (challenge != null && challenge.stale) {
                        ctx.registerAuthAttempts = 0
                    }
                    if (challenge != null && ctx.registerAuthAttempts < 2) {
                        ctx.registerAuthAttempts++
                        ctx.sentAuthHeader = true
                        ctx.lastAuthRealm = challenge.realm
                        val digestUri = SipMessageCodec.registerRequestUri(ctx.account)
                        val authHeader = SipMessageCodec.buildAuthorizationHeader(
                            challenge = challenge,
                            username = ctx.account.effectiveAuthUsername,
                            password = ctx.password,
                            method = "REGISTER",
                            digestUri = digestUri
                        )
                        val retry = SipMessageCodec.buildRegister(
                            account = ctx.account,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = ctx.regCallId,
                            cseq = ctx.cseq.getAndIncrement(),
                            fromTag = ctx.regFromTag,
                            expiresSec = ctx.account.registrationExpirySec,
                            authHeader = authHeader
                        )
                        ctx.sendRaw(
                            retry,
                            "REGISTER (Auth #${ctx.registerAuthAttempts}, u=${ctx.account.effectiveAuthUsername}, uri=$digestUri, pwdLen=${ctx.password.length})"
                        )
                    } else {
                        updateAccountState(
                            ctx.account.id,
                            RegistrationStatus.FAILED,
                            "${resp.statusCode} Auth rejected (${resp.reasonPhrase})"
                        )
                    }
                }
                403 -> {
                    val realm = ctx.lastAuthRealm
                    if (ctx.password.isNotBlank() &&
                        ctx.sentAuthHeader &&
                        !ctx.triedRealmAsDomain &&
                        !realm.isNullOrBlank() &&
                        !realm.equals(ctx.account.domain, ignoreCase = true) &&
                        ctx.account.outboundProxy.isBlank()
                    ) {
                        ctx.triedRealmAsDomain = true
                        ctx.registerAuthAttempts = 0
                        ctx.sentAuthHeader = false
                        ctx.regCallId = SipMessageCodec.newCallId(ctx.localIp)
                        ctx.regFromTag = SipMessageCodec.newTag()
                        ctx.account = ctx.account.copy(domain = realm)
                        updateAccountState(
                            ctx.account.id,
                            RegistrationStatus.REGISTERING,
                            "Retrying with realm $realm via ${ctx.remoteHost}…"
                        )
                        val realmReg = SipMessageCodec.buildRegister(
                            account = ctx.account,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = ctx.regCallId,
                            cseq = ctx.cseq.getAndIncrement(),
                            fromTag = ctx.regFromTag,
                            expiresSec = ctx.account.registrationExpirySec
                        )
                        ctx.sendRaw(realmReg, "REGISTER ${ctx.account.aorUri} (Realm fallback)")
                        return
                    }

                    if (ctx.password.isNotBlank() &&
                        ctx.sentAuthHeader &&
                        !ctx.triedUserAtRealmOrigDomain &&
                        !realm.isNullOrBlank() &&
                        ctx.account.authUsername.isBlank() &&
                        !ctx.account.username.contains("@")
                    ) {
                        ctx.triedUserAtRealmOrigDomain = true
                        ctx.registerAuthAttempts = 0
                        ctx.sentAuthHeader = false
                        ctx.regCallId = SipMessageCodec.newCallId(ctx.localIp)
                        ctx.regFromTag = SipMessageCodec.newTag()
                        ctx.account = ctx.account.copy(
                            domain = ctx.originalDomain,
                            authUsername = "${ctx.account.username}@$realm"
                        )
                        updateAccountState(
                            ctx.account.id,
                            RegistrationStatus.REGISTERING,
                            "Retrying auth as ${ctx.account.authUsername}…"
                        )
                        val authUserReg = SipMessageCodec.buildRegister(
                            account = ctx.account,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = ctx.regCallId,
                            cseq = ctx.cseq.getAndIncrement(),
                            fromTag = ctx.regFromTag,
                            expiresSec = ctx.account.registrationExpirySec
                        )
                        ctx.sendRaw(authUserReg, "REGISTER ${ctx.account.aorUri} (Auth user@realm)")
                        return
                    }

                    if (ctx.password.isNotBlank() &&
                        ctx.sentAuthHeader &&
                        !ctx.triedUserAtRealmRealmDomain &&
                        !realm.isNullOrBlank() &&
                        !realm.equals(ctx.originalDomain, ignoreCase = true) &&
                        ctx.account.outboundProxy.isBlank() &&
                        !ctx.account.username.contains("@")
                    ) {
                        ctx.triedUserAtRealmRealmDomain = true
                        ctx.registerAuthAttempts = 0
                        ctx.sentAuthHeader = false
                        ctx.regCallId = SipMessageCodec.newCallId(ctx.localIp)
                        ctx.regFromTag = SipMessageCodec.newTag()
                        ctx.account = ctx.account.copy(
                            domain = realm,
                            authUsername = "${ctx.account.username}@$realm"
                        )
                        updateAccountState(
                            ctx.account.id,
                            RegistrationStatus.REGISTERING,
                            "Retrying realm $realm as ${ctx.account.authUsername}…"
                        )
                        val realmAuthUserReg = SipMessageCodec.buildRegister(
                            account = ctx.account,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = ctx.regCallId,
                            cseq = ctx.cseq.getAndIncrement(),
                            fromTag = ctx.regFromTag,
                            expiresSec = ctx.account.registrationExpirySec
                        )
                        ctx.sendRaw(realmAuthUserReg, "REGISTER ${ctx.account.aorUri} (Realm+Auth fallback)")
                        return
                    }

                    val hint = when {
                        ctx.password.isBlank() -> {
                            "SIP 403 ${resp.reasonPhrase} — tap Edit & enter SIP password"
                        }
                        !ctx.sentAuthHeader -> {
                            "SIP 403 ${resp.reasonPhrase} — server rejected initial REGISTER (check Domain/Server or IP access)"
                        }
                        else -> {
                            val realmNote = realm?.let { " (realm: $it)" }.orEmpty()
                            "SIP 403 ${resp.reasonPhrase}$realmNote — verify SIP Password, Username, or Auth Username"
                        }
                    }
                    updateAccountState(
                        ctx.account.id,
                        RegistrationStatus.FAILED,
                        hint
                    )
                }
                in 300..699 -> {
                    updateAccountState(
                        ctx.account.id,
                        RegistrationStatus.FAILED,
                        "SIP ${resp.statusCode} ${resp.reasonPhrase}"
                    )
                }
            }
            return
        }

        if (method == "MESSAGE") {
            val pending = pendingSipMessages[sipCallId] ?: return
            when (resp.statusCode) {
                in 200..299 -> {
                    pending.deferred.complete(Result.success(Unit))
                }
                401, 407 -> {
                    val challenge = SipMessageCodec.parseChallenge(resp)
                    if (challenge != null && pending.authAttempts < 2) {
                        pending.authAttempts++
                        val authHeader = SipMessageCodec.buildAuthorizationHeader(
                            challenge = challenge,
                            username = ctx.account.effectiveAuthUsername,
                            password = ctx.password,
                            method = "MESSAGE",
                            digestUri = pending.targetUri
                        )
                        val retry = SipMessageCodec.buildMessage(
                            account = ctx.account,
                            targetUri = pending.targetUri,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = pending.callId,
                            cseq = ctx.cseq.getAndIncrement(),
                            fromTag = pending.fromTag,
                            body = pending.body,
                            authHeader = authHeader
                        )
                        runCatching { ctx.sendRaw(retry, "MESSAGE (Auth #${pending.authAttempts})") }
                            .onFailure { pending.deferred.complete(Result.failure(it)) }
                    } else {
                        pending.deferred.complete(
                            Result.failure(IllegalStateException("SIP ${resp.statusCode} ${resp.reasonPhrase}"))
                        )
                    }
                }
                in 300..699 -> {
                    pending.deferred.complete(
                        Result.failure(IllegalStateException("SIP ${resp.statusCode} ${resp.reasonPhrase}"))
                    )
                }
            }
            return
        }

        if (method == "INVITE") {
            val callCtx = activeCallContexts.values.firstOrNull { it.sipCallId == sipCallId } ?: return
            val remoteTag = SipMessageCodec.extractTag(resp.header("To"))
            if (!remoteTag.isNullOrBlank()) callCtx.toTag = remoteTag

            when (resp.statusCode) {
                100 -> {
                    callCtx.session = callCtx.session.copy(statusMessage = "100 Trying")
                    if (_activeCall.value?.callId == callCtx.callId) _activeCall.value = callCtx.session
                }
                180, 183 -> {
                    if (resp.statusCode == 183 && resp.body.isNotBlank()) {
                        val earlySdp = SipMessageCodec.parseSdp(resp.body)
                        if (earlySdp != null && earlySdp.remoteIp != "0.0.0.0" && earlySdp.audioPort > 0) {
                            callCtx.rtpSession?.start(
                                earlySdp.remoteIp,
                                earlySdp.audioPort,
                                earlySdp.codecPayloadType
                            )
                            logSip(
                                "RTP",
                                ctx.account.accountName,
                                "Early media (183) -> ${earlySdp.remoteIp}:${earlySdp.audioPort} (PT=${earlySdp.codecPayloadType})",
                                "Local RTP port=${callCtx.rtpSession?.localPort}, Advertised=${callCtx.rtpAdvertisedIp}:${callCtx.rtpAdvertisedPort}"
                            )
                        }
                    }
                    callCtx.session = callCtx.session.copy(
                        state = CallState.RINGING_OUTGOING,
                        statusMessage = "${resp.statusCode} ${resp.reasonPhrase}"
                    )
                    if (_activeCall.value?.callId == callCtx.callId) _activeCall.value = callCtx.session
                }
                200 -> {
                    SipMessageCodec.extractUri(resp.header("Contact"))?.let { contactUri ->
                        callCtx.remoteTargetUri = contactUri
                    }
                    val recordRoutes = resp.allHeaders("record-route")
                        .flatMap { it.split(",") }
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .reversed()
                    if (recordRoutes.isNotEmpty()) {
                        callCtx.routeSet = recordRoutes
                    }
                    val cseqNum = cseqHeader.substringBefore(" ").toIntOrNull() ?: callCtx.inviteCseq
                    val ack = SipMessageCodec.buildAck(
                        account = ctx.account,
                        targetUri = callCtx.remoteTargetUri,
                        localIp = ctx.localIp,
                        localPort = ctx.localPort,
                        callId = callCtx.sipCallId,
                        cseq = cseqNum,
                        fromTag = callCtx.fromTag,
                        toTag = callCtx.toTag,
                        routeHeaders = callCtx.routeSet,
                        toUri = callCtx.remoteUri
                    )
                    ctx.sendRaw(ack, "ACK ${callCtx.remoteTargetUri}")

                    val remoteSdp = SipMessageCodec.parseSdp(resp.body)
                    if (remoteSdp != null && remoteSdp.remoteIp != "0.0.0.0" && remoteSdp.audioPort > 0) {
                        callCtx.rtpSession?.start(
                            remoteSdp.remoteIp,
                            remoteSdp.audioPort,
                            remoteSdp.codecPayloadType
                        )
                        logSip(
                            "RTP",
                            ctx.account.accountName,
                            "Media connected -> ${remoteSdp.remoteIp}:${remoteSdp.audioPort} (PT=${remoteSdp.codecPayloadType} ${remoteSdp.codecName})",
                            "Local RTP port=${callCtx.rtpSession?.localPort}, Advertised=${callCtx.rtpAdvertisedIp}:${callCtx.rtpAdvertisedPort}"
                        )
                    }
                    callCtx.session = callCtx.session.copy(
                        state = CallState.CONNECTED,
                        connectedTimeMs = callCtx.session.connectedTimeMs ?: System.currentTimeMillis(),
                        negotiatedCodec = remoteSdp?.codecName ?: "PCMU/8000",
                        statusMessage = "Connected"
                    )
                    if (_activeCall.value?.callId == callCtx.callId) _activeCall.value = callCtx.session
                }
                401, 407 -> {
                    if (ctx.account.transport == SipTransport.UDP) {
                        val via = resp.header("Via").orEmpty()
                        val receivedIp = Regex("""received=([0-9a-fA-F.:]+)""").find(via)?.groupValues?.getOrNull(1)
                        val rportVal = Regex("""rport=(\d+)""").find(via)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        if (!receivedIp.isNullOrBlank()) ctx.localIp = receivedIp
                        if (rportVal != null && rportVal > 0) ctx.localPort = rportVal
                    }
                    val challenge = SipMessageCodec.parseChallenge(resp)
                    if (challenge != null && !callCtx.authRetried) {
                        callCtx.authRetried = true
                        val cseqNum = cseqHeader.substringBefore(" ").toIntOrNull() ?: callCtx.inviteCseq
                        val ack = SipMessageCodec.buildAck(
                            account = ctx.account,
                            targetUri = callCtx.remoteUri,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = callCtx.sipCallId,
                            cseq = cseqNum,
                            fromTag = callCtx.fromTag,
                            toTag = callCtx.toTag
                        )
                        ctx.sendRaw(ack, "ACK (Auth challenge)")

                        val authHeader = SipMessageCodec.buildAuthorizationHeader(
                            challenge = challenge,
                            username = ctx.account.effectiveAuthUsername,
                            password = ctx.password,
                            method = "INVITE",
                            digestUri = callCtx.remoteUri
                        )
                        val rtp = callCtx.rtpSession ?: return
                        val rtpIp = callCtx.rtpAdvertisedIp.ifBlank { ctx.localIp }
                        val rtpPort = if (callCtx.rtpAdvertisedPort > 0) callCtx.rtpAdvertisedPort else rtp.localPort
                        val sdp = SipMessageCodec.buildSdpOffer(
                            localIp = rtpIp,
                            audioRtpPort = rtpPort,
                            audioCodecs = ctx.account.audioCodecs,
                            includeVideo = callCtx.session.isVideoCall,
                            videoRtpPort = if (callCtx.session.isVideoCall) rtpPort + 2 else 0,
                            videoCodecs = ctx.account.videoCodecs
                        )
                        val newCseq = ctx.cseq.getAndIncrement()
                        callCtx.inviteCseq = newCseq
                        val retryInvite = SipMessageCodec.buildInvite(
                            account = ctx.account,
                            targetUri = callCtx.remoteUri,
                            localIp = ctx.localIp,
                            localPort = ctx.localPort,
                            callId = callCtx.sipCallId,
                            cseq = newCseq,
                            fromTag = callCtx.fromTag,
                            sdpBody = sdp,
                            authHeader = authHeader
                        )
                        ctx.sendRaw(retryInvite, "INVITE (Auth Retry)")
                    } else {
                        terminateCallFromRemote(callCtx, "Auth failed (${resp.statusCode})", CallOutcome.FAILED)
                    }
                }
                in 300..699 -> {
                    val outcome = if (resp.statusCode == 486 || resp.statusCode == 603) {
                        CallOutcome.DECLINED
                    } else {
                        CallOutcome.FAILED
                    }
                    terminateCallFromRemote(
                        callCtx,
                        "SIP ${resp.statusCode} ${resp.reasonPhrase}",
                        outcome
                    )
                }
            }
        }
    }

    private fun handleSipRequest(
        ctx: AccountTransportContext,
        req: ParsedSipMessage.Request,
        sourceAddress: InetAddress? = null,
        sourcePort: Int? = null
    ) {
        val sipCallId = req.header("Call-ID").orEmpty()
        logSip("RX", ctx.account.accountName, "${req.method} ${req.requestUri}", req.raw)

        when (req.method) {
            "INVITE" -> {
                val existing = activeCallContexts.values.firstOrNull { it.sipCallId == sipCallId }
                if (existing != null) {
                    // Re-INVITE (hold/resume or media update)
                    val sdp = SipMessageCodec.parseSdp(req.body)
                    if (sdp != null && sdp.remoteIp != "0.0.0.0" && sdp.audioPort > 0) {
                        existing.rtpSession?.updateRemote(sdp.remoteIp, sdp.audioPort, sdp.codecPayloadType)
                    }
                    if (sdp != null) {
                        existing.rtpSession?.setHold(sdp.isSendOnly)
                    }
                    val answerSdp = existing.rtpSession?.let { rtp ->
                        val rtpIp = existing.rtpAdvertisedIp.ifBlank { ctx.localIp }
                        val rtpPort = if (existing.rtpAdvertisedPort > 0) existing.rtpAdvertisedPort else rtp.localPort
                        val codecs = if (sdp != null) {
                            listOf(if (sdp.codecPayloadType == 8) "PCMA" else "PCMU")
                        } else {
                            ctx.account.audioCodecs
                        }
                        SipMessageCodec.buildSdpOffer(
                            localIp = rtpIp,
                            audioRtpPort = rtpPort,
                            audioCodecs = codecs,
                            includeVideo = existing.session.isVideoCall && sdp?.videoPort != null,
                            videoRtpPort = if (existing.session.isVideoCall) rtpPort + 2 else 0,
                            videoCodecs = ctx.account.videoCodecs,
                            onHold = sdp?.isSendOnly == true
                        )
                    }
                    val ok = SipMessageCodec.buildResponse(
                        request = req,
                        statusCode = 200,
                        reasonPhrase = "OK",
                        localIp = ctx.localIp,
                        localPort = ctx.localPort,
                        transport = ctx.account.transport,
                        toTag = existing.toTag,
                        contactUser = ctx.account.username,
                        sdpBody = answerSdp
                    )
                    ctx.sendRaw(ok, "200 OK (re-INVITE)", sourceAddress, sourcePort)
                    return
                }

                // Immediately send 100 Trying so SIP servers/proxies do not retransmit or time out
                val trying = SipMessageCodec.buildResponse(
                    request = req,
                    statusCode = 100,
                    reasonPhrase = "Trying",
                    localIp = ctx.localIp,
                    localPort = ctx.localPort,
                    transport = ctx.account.transport,
                    toTag = null
                )
                ctx.sendRaw(trying, "100 Trying", sourceAddress, sourcePort)

                // If another call is already active, reply 486 Busy Here cleanly
                val hasAnotherActiveCall = activeCallContexts.values.any {
                    it.sipCallId != sipCallId && it.session.state != CallState.ENDED
                }
                if (hasAnotherActiveCall) {
                    val busy = SipMessageCodec.buildResponse(
                        request = req,
                        statusCode = 486,
                        reasonPhrase = "Busy Here",
                        localIp = ctx.localIp,
                        localPort = ctx.localPort,
                        transport = ctx.account.transport,
                        toTag = SipMessageCodec.newTag()
                    )
                    ctx.sendRaw(busy, "486 Busy Here", sourceAddress, sourcePort)
                    return
                }

                // New incoming call
                val fromHeader = req.header("From")
                val remoteUri = SipMessageCodec.extractUri(fromHeader) ?: req.requestUri
                val contactTarget = SipMessageCodec.extractUri(req.header("Contact")) ?: remoteUri
                val routeHeaders = req.allHeaders("record-route")
                    .flatMap { it.split(",") }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                val displayName = SipMessageCodec.extractDisplayName(fromHeader)
                val remoteSdp = SipMessageCodec.parseSdp(req.body)
                val isVideo = remoteSdp?.videoPort != null
                val toTag = SipMessageCodec.newTag()

                val ringing = SipMessageCodec.buildResponse(
                    request = req,
                    statusCode = 180,
                    reasonPhrase = "Ringing",
                    localIp = ctx.localIp,
                    localPort = ctx.localPort,
                    transport = ctx.account.transport,
                    toTag = toTag,
                    contactUser = ctx.account.username
                )
                ctx.sendRaw(ringing, "180 Ringing", sourceAddress, sourcePort)

                val callId = UUID.randomUUID().toString()
                val session = ActiveCallSession(
                    callId = callId,
                    sipCallId = sipCallId,
                    accountId = ctx.account.id,
                    accountName = ctx.account.accountName,
                    remoteUri = remoteUri,
                    remoteDisplayName = displayName,
                    isVideoCall = isVideo,
                    direction = CallDirection.INCOMING,
                    state = CallState.RINGING_INCOMING,
                    statusMessage = "Incoming ${if (isVideo) "Video" else "Voice"} Call"
                )
                val callCtx = CallContext(
                    callId = callId,
                    sipCallId = sipCallId,
                    accountId = ctx.account.id,
                    remoteUri = remoteUri,
                    remoteTargetUri = contactTarget,
                    routeSet = routeHeaders,
                    fromTag = SipMessageCodec.extractTag(fromHeader).orEmpty(),
                    toTag = toTag,
                    pendingIncomingInvite = req,
                    session = session
                )
                activeCallContexts[callId] = callCtx
                _activeCall.value = session
            }

            "UPDATE" -> {
                val existing = activeCallContexts.values.firstOrNull { it.sipCallId == sipCallId }
                if (existing == null) {
                    val notFound = SipMessageCodec.buildResponse(
                        request = req,
                        statusCode = 481,
                        reasonPhrase = "Call/Transaction Does Not Exist",
                        localIp = ctx.localIp,
                        localPort = ctx.localPort,
                        transport = ctx.account.transport,
                        toTag = SipMessageCodec.extractTag(req.header("To")) ?: SipMessageCodec.newTag()
                    )
                    ctx.sendRaw(notFound, "481 Call Does Not Exist (UPDATE)", sourceAddress, sourcePort)
                    return
                }
                val sdp = if (req.body.isNotBlank()) SipMessageCodec.parseSdp(req.body) else null
                if (sdp != null && sdp.remoteIp != "0.0.0.0" && sdp.audioPort > 0) {
                    existing.rtpSession?.updateRemote(sdp.remoteIp, sdp.audioPort, sdp.codecPayloadType)
                }
                if (sdp != null) {
                    existing.rtpSession?.setHold(sdp.isSendOnly)
                }
                val answerSdp = if (sdp != null) {
                    existing.rtpSession?.let { rtp ->
                        val rtpIp = existing.rtpAdvertisedIp.ifBlank { ctx.localIp }
                        val rtpPort = if (existing.rtpAdvertisedPort > 0) existing.rtpAdvertisedPort else rtp.localPort
                        val codecs = listOf(if (sdp.codecPayloadType == 8) "PCMA" else "PCMU")
                        SipMessageCodec.buildSdpOffer(
                            localIp = rtpIp,
                            audioRtpPort = rtpPort,
                            audioCodecs = codecs,
                            includeVideo = existing.session.isVideoCall && sdp.videoPort != null,
                            videoRtpPort = if (existing.session.isVideoCall) rtpPort + 2 else 0,
                            videoCodecs = ctx.account.videoCodecs,
                            onHold = sdp.isSendOnly
                        )
                    }
                } else {
                    null
                }
                val ok = SipMessageCodec.buildResponse(
                    request = req,
                    statusCode = 200,
                    reasonPhrase = "OK",
                    localIp = ctx.localIp,
                    localPort = ctx.localPort,
                    transport = ctx.account.transport,
                    toTag = existing.toTag,
                    contactUser = ctx.account.username,
                    sdpBody = answerSdp
                )
                ctx.sendRaw(ok, "200 OK (UPDATE)", sourceAddress, sourcePort)
            }

            "BYE", "CANCEL" -> {
                val ok = SipMessageCodec.buildResponse(
                    request = req,
                    statusCode = 200,
                    reasonPhrase = "OK",
                    localIp = ctx.localIp,
                    localPort = ctx.localPort,
                    transport = ctx.account.transport,
                    toTag = SipMessageCodec.extractTag(req.header("To"))
                )
                ctx.sendRaw(ok, "200 OK (${req.method})", sourceAddress, sourcePort)
                val callCtx = activeCallContexts.values.firstOrNull { it.sipCallId == sipCallId }
                if (callCtx != null) {
                    val outcome = when {
                        callCtx.session.connectedTimeMs != null -> CallOutcome.ANSWERED
                        callCtx.session.direction == CallDirection.INCOMING -> CallOutcome.MISSED
                        else -> CallOutcome.FAILED
                    }
                    terminateCallFromRemote(callCtx, "Remote ended (${req.method})", outcome)
                }
            }

            "OPTIONS", "NOTIFY", "MESSAGE", "INFO" -> {
                extractBalanceFromMessage(req, ctx.account.balanceCurrency)?.let { bal ->
                    updateAccountBalance(ctx.account.id, bal)
                }
                val ok = SipMessageCodec.buildResponse(
                    request = req,
                    statusCode = 200,
                    reasonPhrase = "OK",
                    localIp = ctx.localIp,
                    localPort = ctx.localPort,
                    transport = ctx.account.transport,
                    toTag = SipMessageCodec.extractTag(req.header("To")) ?: SipMessageCodec.newTag()
                )
                ctx.sendRaw(ok, "200 OK (${req.method})", sourceAddress, sourcePort)
                if (req.method == "MESSAGE" && req.body.isNotBlank()) {
                    val fromHeader = req.header("From")
                    val senderUri = SipMessageCodec.extractUri(fromHeader) ?: req.requestUri
                    val senderDisplay = SipMessageCodec.extractDisplayName(fromHeader)
                    _incomingMessages.tryEmit(
                        IncomingSipMessage(
                            accountId = ctx.account.id,
                            accountName = ctx.account.accountName,
                            senderUri = senderUri,
                            senderDisplayName = senderDisplay,
                            body = req.body.trim(),
                            timestampMs = System.currentTimeMillis()
                        )
                    )
                }
                if (req.method == "NOTIFY" && req.body.contains("200 OK", ignoreCase = true)) {
                    activeCallContexts.values.firstOrNull { it.sipCallId == sipCallId }?.let { callCtx ->
                        terminateCallFromRemote(callCtx, "Transfer completed (200 OK)", CallOutcome.ANSWERED)
                    }
                }
            }
        }
    }

    private fun extractBalanceFromMessage(msg: ParsedSipMessage, currency: String): String? {
        val headerCandidates = listOf(
            "x-account-balance",
            "account-balance",
            "x-balance",
            "balance",
            "credit"
        )
        for (h in headerCandidates) {
            val v = msg.header(h)?.trim()
            if (!v.isNullOrBlank()) {
                return if (v.any { it.isLetter() } || v.contains("৳") || v.contains("$")) v else "$v $currency"
            }
        }
        if (msg is ParsedSipMessage.Request && msg.method == "MESSAGE" && msg.body.isNotBlank()) {
            val match = Regex("""(?i)(?:balance|credit)\s*[:=]\s*([0-9]+(?:\.[0-9]+)?)""").find(msg.body)
            if (match != null) {
                return "${match.groupValues[1]} $currency"
            }
        }
        return null
    }

    private fun terminateCallFromRemote(
        callCtx: CallContext,
        reason: String,
        outcome: CallOutcome
    ) {
        activeCallContexts.remove(callCtx.callId)
        callCtx.rtpSession?.stop()
        val endedSession = callCtx.session.copy(state = CallState.ENDED, statusMessage = reason)
        if (_activeCall.value?.callId == callCtx.callId) {
            _activeCall.value = _heldCalls.value.firstOrNull()
        }
        refreshHeldCalls()
        emitCompletedCall(endedSession, outcome)
    }

    private fun refreshHeldCalls() {
        val activeId = _activeCall.value?.callId
        _heldCalls.value = activeCallContexts.values
            .filter { it.callId != activeId }
            .map { it.session }
    }

    private fun emitCompletedCall(session: ActiveCallSession, outcome: CallOutcome) {
        val durationSec = session.connectedTimeMs?.let {
            ((System.currentTimeMillis() - it) / 1000L).toInt().coerceAtLeast(1)
        } ?: 0
        _completedCalls.tryEmit(
            CompletedCallRecord(
                accountId = session.accountId,
                accountName = session.accountName,
                remoteUri = session.remoteUri,
                remoteDisplayName = session.remoteDisplayName,
                direction = session.direction,
                outcome = outcome,
                isVideoCall = session.isVideoCall,
                timestampMs = session.startTimeMs,
                durationSec = durationSec,
                recordingPath = session.recordingPath
            )
        )
    }

    private fun updateAccountState(
        accountId: Long,
        status: RegistrationStatus,
        detail: String,
        publicEndpoint: String? = null
    ) {
        _accountStates.update { current ->
            val prev = current[accountId]
            current + (
                accountId to AccountRuntimeState(
                    accountId = accountId,
                    status = status,
                    statusDetail = detail,
                    publicEndpoint = publicEndpoint ?: prev?.publicEndpoint,
                    accountBalance = prev?.accountBalance,
                    balanceUpdatedAtMs = prev?.balanceUpdatedAtMs,
                    lastUpdatedMs = System.currentTimeMillis()
                )
            )
        }
    }

    private fun logSip(direction: String, accountName: String, summary: String, raw: String) {
        val redacted = KeystoreSecretStore.redactSipMessage(raw, settings.redactSensitiveLogs)
        val entry = SipDiagnosticLog(
            id = logSeq.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            accountName = accountName,
            summary = summary,
            rawMessageRedacted = redacted
        )
        _diagnosticLogs.update { list ->
            (listOf(entry) + list).take(120)
        }
    }
}
