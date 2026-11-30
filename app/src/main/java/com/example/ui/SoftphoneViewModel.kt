package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MySoftphoneApp
import com.example.audio.SimCallRecorder
import com.example.core.model.AccountRuntimeState
import com.example.core.model.ActiveCallSession
import com.example.core.model.AudioRoute
import com.example.core.model.CallDirection
import com.example.core.model.CallHistoryItem
import com.example.core.model.CallOutcome
import com.example.core.model.CallState
import com.example.core.model.DeviceContact
import com.example.core.model.RecordingItem
import com.example.core.model.RegistrationStatus
import com.example.core.model.SipAccount
import com.example.core.model.SipDiagnosticLog
import com.example.core.model.SoftphoneSettings
import com.example.telecom.SimCallManager
import com.example.telecom.SimSlotOption
import com.example.telecom.SipForegroundService
import com.example.telecom.SoftphoneConnectionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class SoftphoneViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MySoftphoneApp
    private val repository = app.repository
    private val sipEngine = app.sipEngine
    private val audioRouteManager = app.audioRouteManager
    private val dtmfTonePlayer = app.dtmfTonePlayer
    private val pushGatewayClient = app.pushGatewayClient
    private val simCallManager = app.simCallManager
    private val analytics = app.analytics

    private val connectivityManager =
        app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    val accounts: StateFlow<List<SipAccount>> = repository.accountsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val accountStates: StateFlow<Map<Long, AccountRuntimeState>> = sipEngine.accountStates

    val callHistory: StateFlow<List<CallHistoryItem>> = repository.callHistoryFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val settings: StateFlow<SoftphoneSettings> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SoftphoneSettings()
    )

    private val _isNetworkOnline = MutableStateFlow(checkCurrentNetworkOnline())
    val isNetworkOnline: StateFlow<Boolean> = _isNetworkOnline.asStateFlow()

    private val _isDefaultDialer = MutableStateFlow(SimCallManager.isDefaultDialer(app))
    val isDefaultDialer: StateFlow<Boolean> = _isDefaultDialer.asStateFlow()

    val isSipCallReady: StateFlow<Boolean> = combine(
        _isNetworkOnline,
        accounts,
        accountStates
    ) { online, accs, states ->
        online && accs.any { acc ->
            acc.isEnabled && states[acc.id]?.status == RegistrationStatus.REGISTERED
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val activeCall: StateFlow<ActiveCallSession?> = combine(
        sipEngine.activeCall,
        simCallManager.activeSimCall
    ) { sipCall, simCall ->
        sipCall ?: simCall
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val heldCalls: StateFlow<List<ActiveCallSession>> = sipEngine.heldCalls
    val diagnosticLogs: StateFlow<List<SipDiagnosticLog>> = sipEngine.diagnosticLogs

    val currentAudioRoute: StateFlow<AudioRoute> = combine(
        activeCall,
        audioRouteManager.currentRoute,
        simCallManager.simAudioRoute
    ) { call, sipRoute, simRoute ->
        if (call?.isSimCall == true) simRoute else sipRoute
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AudioRoute.EARPIECE)

    val availableAudioRoutes: StateFlow<List<AudioRoute>> = combine(
        activeCall,
        audioRouteManager.availableRoutes,
        simCallManager.simAvailableRoutes
    ) { call, sipRoutes, simRoutes ->
        if (call?.isSimCall == true) simRoutes else sipRoutes
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
    )

    private val _dialInput = MutableStateFlow("")
    val dialInput: StateFlow<String> = _dialInput.asStateFlow()

    private val _selectedAccountId = MutableStateFlow<Long?>(null)
    val selectedAccountId: StateFlow<Long?> = _selectedAccountId.asStateFlow()

    private val _contacts = MutableStateFlow<List<DeviceContact>>(emptyList())
    val contacts: StateFlow<List<DeviceContact>> = _contacts.asStateFlow()

    private val _hasContactsPermission = MutableStateFlow(false)
    val hasContactsPermission: StateFlow<Boolean> = _hasContactsPermission.asStateFlow()

    private val _recordings = MutableStateFlow<List<RecordingItem>>(emptyList())
    val recordings: StateFlow<List<RecordingItem>> = _recordings.asStateFlow()

    private val _playingRecordingPath = MutableStateFlow<String?>(null)
    val playingRecordingPath: StateFlow<String?> = _playingRecordingPath.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var initialRegistrationTriggered = false
    private var networkLostSinceStart = false
    private var activeNetworkId: Network? = null
    private val simCallRecorder = SimCallRecorder()
    private val autoRecordedCallIds = mutableSetOf<String>()
    private val balanceHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = activeNetworkId
            activeNetworkId = network
            _isNetworkOnline.value = true
            // Only re-register on genuine reconnect/network handoff, avoiding a startup race
            if (initialRegistrationTriggered && (networkLostSinceStart || (previous != null && previous != network))) {
                networkLostSinceStart = false
                reregisterAllAccounts()
            }
        }

        override fun onLost(network: Network) {
            val online = checkCurrentNetworkOnline()
            _isNetworkOnline.value = online
            if (!online) {
                networkLostSinceStart = true
            }
        }
    }

    init {
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
        }

        viewModelScope.launch {
            settings.collect { s ->
                sipEngine.updateSettings(s)
            }
        }

        viewModelScope.launch {
            accounts.collect { list ->
                if (_selectedAccountId.value == null || list.none { it.id == _selectedAccountId.value }) {
                    _selectedAccountId.value = list.firstOrNull { it.isDefaultOutgoing }?.id ?: list.firstOrNull()?.id
                }
                if (!initialRegistrationTriggered && list.isNotEmpty()) {
                    initialRegistrationTriggered = true
                    list.filter { it.isEnabled }.forEach { acc ->
                        sipEngine.registerAccount(acc, repository.getSipPassword(acc.id))
                        if (acc.balanceApiUrl.isNotBlank()) {
                            fetchAccountBalance(acc, silent = true)
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            sipEngine.completedCalls.collect { record ->
                repository.recordCallHistory(
                    CallHistoryItem(
                        accountId = record.accountId,
                        accountName = record.accountName,
                        remoteNumberOrUri = record.remoteUri,
                        remoteDisplayName = record.remoteDisplayName,
                        direction = record.direction,
                        outcome = record.outcome,
                        isVideoCall = record.isVideoCall,
                        timestampMs = record.timestampMs,
                        durationSec = record.durationSec
                    )
                )
                record.recordingPath?.let { path ->
                    repository.exportRecordingToPublicStorage(File(path))
                }
                audioRouteManager.endCallAudioSession()
                refreshRecordings()
                updateForegroundServiceState(null)
            }
        }

        viewModelScope.launch {
            simCallManager.completedSimCalls.collect { record ->
                val recordedFile = simCallRecorder.stop()
                    ?: record.recordingPath?.let { File(it) }
                recordedFile?.let { file ->
                    repository.exportRecordingToPublicStorage(file)
                }
                repository.recordCallHistory(
                    CallHistoryItem(
                        accountId = record.accountId,
                        accountName = record.accountName,
                        remoteNumberOrUri = record.remoteUri,
                        remoteDisplayName = record.remoteDisplayName,
                        direction = record.direction,
                        outcome = record.outcome,
                        isVideoCall = false,
                        timestampMs = record.timestampMs,
                        durationSec = record.durationSec
                    )
                )
                refreshRecordings()
            }
        }

        viewModelScope.launch {
            sipEngine.activeCall.collect { call ->
                if (call != null) {
                    when (call.state) {
                        CallState.RINGING_INCOMING -> {
                            SipForegroundService.notifyIncomingCall(
                                app,
                                call.remoteDisplayName,
                                call.accountName
                            )
                        }
                        CallState.CONNECTED -> {
                            audioRouteManager.startCallAudioSession(
                                preferSpeaker = call.isVideoCall && settings.value.defaultSpeakerForVideo
                            )
                            updateForegroundServiceState(call)
                            maybeAutoRecordCall(call)
                        }
                        CallState.DIALING, CallState.RINGING_OUTGOING -> {
                            audioRouteManager.startCallAudioSession(
                                preferSpeaker = call.isVideoCall && settings.value.defaultSpeakerForVideo
                            )
                            updateForegroundServiceState(call)
                        }
                        else -> updateForegroundServiceState(call)
                    }
                }
            }
        }

        viewModelScope.launch {
            simCallManager.activeSimCall.collect { simCall ->
                if (simCall != null && simCall.state == CallState.CONNECTED) {
                    maybeAutoRecordCall(simCall)
                }
            }
        }

        refreshRecordings()
    }

    private fun checkCurrentNetworkOnline(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun refreshDefaultDialerStatus() {
        _isDefaultDialer.value = SimCallManager.isDefaultDialer(app)
    }

    fun getSimSlots(): List<SimSlotOption> = simCallManager.getSimSlots()

    fun getSelectedAccount(): SipAccount? {
        val list = accounts.value
        val id = _selectedAccountId.value
        return list.firstOrNull { it.id == id }
            ?: list.firstOrNull { it.isDefaultOutgoing }
            ?: list.firstOrNull()
    }

    fun selectAccount(accountId: Long) {
        _selectedAccountId.value = accountId
    }

    fun appendDialDigit(digit: Char) {
        dtmfTonePlayer.playDigit(digit)
        _dialInput.value += digit
    }

    fun setDialInput(value: String) {
        _dialInput.value = value
    }

    fun backspaceDialInput() {
        val current = _dialInput.value
        if (current.isNotEmpty()) {
            _dialInput.value = current.dropLast(1)
        }
    }

    fun clearDialInput() {
        _dialInput.value = ""
    }

    /**
     * Primary smart call entry: uses SIP when online & registered, or automatically
     * places a SIM cellular call when offline or no SIP account is registered.
     */
    fun placeSmartCall(
        targetOverride: String? = null,
        accountIdOverride: Long? = null,
        isVideo: Boolean = false
    ) {
        if (isVideo) {
            placeSipCall(targetOverride, accountIdOverride, isVideo = true)
            return
        }
        val target = (targetOverride ?: _dialInput.value).trim()
        if (target.isBlank()) {
            _uiMessages.tryEmit("Enter a phone number or SIP URI to call.")
            return
        }
        if (isSipCallReady.value && accountIdOverride != SimCallManager.SIM_ACCOUNT_ID) {
            placeSipCall(target, accountIdOverride, isVideo = false)
        } else {
            placeSimCall(target, simSlot = null)
        }
    }

    fun placeSipCall(
        targetOverride: String? = null,
        accountIdOverride: Long? = null,
        isVideo: Boolean = false
    ) {
        val target = (targetOverride ?: _dialInput.value).trim()
        if (target.isBlank()) {
            _uiMessages.tryEmit("Enter a phone number or SIP URI to call.")
            return
        }
        val list = accounts.value
        val account = list.firstOrNull { it.id == accountIdOverride } ?: getSelectedAccount()
        if (account == null) {
            _uiMessages.tryEmit("No SIP account configured. Using SIM call or add one in Settings.")
            return
        }
        val password = repository.getSipPassword(account.id)
        viewModelScope.launch {
            val result = sipEngine.placeCall(account, password, target, isVideo)
            result.onSuccess {
                analytics.logCallPlaced("sip", isVideo)
                SoftphoneConnectionService.reportOutgoingCall(app, target)
            }.onFailure { err ->
                _uiMessages.tryEmit(err.message ?: "Unable to place SIP call.")
            }
        }
    }

    fun placeSimCall(targetOverride: String? = null, simSlot: SimSlotOption? = null) {
        val target = (targetOverride ?: _dialInput.value).trim()
        if (target.isBlank()) {
            _uiMessages.tryEmit("Enter a phone number to call via SIM.")
            return
        }
        val res = simCallManager.placeSimCall(target, simSlot?.handle)
        res.onSuccess {
            analytics.logCallPlaced("sim", false)
            if (!SimCallManager.isDefaultDialer(app)) {
                viewModelScope.launch {
                    repository.recordCallHistory(
                        CallHistoryItem(
                            accountId = SimCallManager.SIM_ACCOUNT_ID,
                            accountName = simSlot?.label ?: "SIM",
                            remoteNumberOrUri = "tel:$target",
                            remoteDisplayName = target,
                            direction = CallDirection.OUTGOING,
                            outcome = CallOutcome.ANSWERED,
                            isVideoCall = false,
                            timestampMs = System.currentTimeMillis(),
                            durationSec = 0
                        )
                    )
                }
            }
        }.onFailure { err ->
            _uiMessages.tryEmit(err.message ?: "Unable to place SIM call.")
        }
    }

    fun answerIncomingCall(isVideo: Boolean) {
        val call = activeCall.value ?: return
        if (call.isSimCall) {
            simCallManager.answerSimCall()
        } else {
            viewModelScope.launch {
                sipEngine.answerCall(call.callId, isVideo)
            }
        }
    }

    fun rejectIncomingCall() {
        val call = activeCall.value ?: return
        if (call.isSimCall) {
            simCallManager.rejectSimCall()
        } else {
            viewModelScope.launch {
                sipEngine.rejectCall(call.callId)
            }
        }
    }

    fun endActiveCall() {
        val call = activeCall.value ?: return
        if (call.isSimCall) {
            simCallManager.endSimCall()
        } else {
            viewModelScope.launch {
                sipEngine.endCall(call.callId)
            }
        }
    }

    fun toggleMute() {
        val call = activeCall.value ?: return
        if (call.isSimCall) {
            simCallManager.toggleSimMute()
        } else {
            sipEngine.toggleMute(call.callId, !call.isMuted)
        }
    }

    fun toggleHold() {
        val call = activeCall.value ?: return
        if (call.isSimCall) {
            simCallManager.toggleSimHold()
        } else {
            val shouldHold = call.state != CallState.ON_HOLD
            viewModelScope.launch {
                sipEngine.setHold(call.callId, shouldHold)
            }
        }
    }

    fun setAudioRoute(route: AudioRoute) {
        if (activeCall.value?.isSimCall == true) {
            simCallManager.selectSimAudioRoute(route)
        } else {
            audioRouteManager.setAudioRoute(route)
        }
    }

    fun toggleSpeakerphone() {
        if (activeCall.value?.isSimCall == true) {
            simCallManager.toggleSimSpeaker()
        } else {
            audioRouteManager.toggleSpeakerphone()
        }
    }

    fun sendInCallDtmf(digit: Char) {
        dtmfTonePlayer.playDigit(digit)
        val call = activeCall.value ?: return
        if (call.isSimCall) {
            simCallManager.sendSimDtmf(digit)
        } else {
            viewModelScope.launch {
                sipEngine.sendDtmf(call.callId, digit)
            }
        }
    }

    fun toggleVideoMute() {
        val call = activeCall.value ?: return
        if (!call.isSimCall) {
            sipEngine.toggleVideoMute(call.callId, !call.isVideoMuted)
        }
    }

    fun toggleCameraFacing() {
        val call = activeCall.value ?: return
        if (!call.isSimCall) {
            sipEngine.toggleCameraFacing(call.callId)
        }
    }

    fun acceptRecordingConsentAndStart() {
        viewModelScope.launch {
            repository.settingsDataStore.updateSettings { it.copy(recordingConsentAccepted = true) }
            toggleCallRecording()
        }
    }

    private fun maybeAutoRecordCall(call: ActiveCallSession) {
        if (!settings.value.recordingEnabled) return
        if (call.isRecording) return
        if (!autoRecordedCallIds.add(call.callId)) return
        startRecordingForCall(call, isAuto = true)
    }

    fun toggleCallRecording() {
        val call = activeCall.value ?: return
        if (!settings.value.recordingEnabled) {
            _uiMessages.tryEmit("Call recording is disabled in Settings.")
            return
        }
        if (call.isRecording) {
            if (call.isSimCall) {
                val file = simCallRecorder.stop()
                simCallManager.setSimRecordingState(false, file?.absolutePath)
                viewModelScope.launch {
                    file?.let { repository.exportRecordingToPublicStorage(it) }
                    refreshRecordings()
                    _uiMessages.tryEmit("Saved to Recordings/MySoftphone")
                }
            } else {
                val path = call.recordingPath
                sipEngine.stopRecording(call.callId)
                viewModelScope.launch {
                    path?.let { repository.exportRecordingToPublicStorage(File(it)) }
                    refreshRecordings()
                    _uiMessages.tryEmit("Saved to Recordings/MySoftphone")
                }
            }
        } else {
            startRecordingForCall(call, isAuto = false)
        }
    }

    private fun startRecordingForCall(call: ActiveCallSession, isAuto: Boolean) {
        val micGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!micGranted) {
            if (!isAuto) {
                _uiMessages.tryEmit("Microphone permission is required for call recording.")
            }
            return
        }
        val sanitizedTarget = call.remoteDisplayName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
            .ifBlank { "call" }
        val file = File(
            repository.recordingsDir(),
            "rec_${System.currentTimeMillis()}_${sanitizedTarget}.wav"
        )
        if (call.isSimCall) {
            simCallRecorder.start(file).onSuccess {
                simCallManager.setSimRecordingState(true, file.absolutePath)
            }.onFailure { err ->
                if (!isAuto) _uiMessages.tryEmit(err.message ?: "Unable to start SIM call recording.")
            }
        } else {
            sipEngine.startRecording(call.callId, file).onFailure { err ->
                if (!isAuto) _uiMessages.tryEmit(err.message ?: "Unable to start SIP call recording.")
            }
        }
    }

    fun performBlindTransfer(target: String) {
        val call = activeCall.value ?: return
        if (call.isSimCall) return
        if (target.isBlank()) {
            _uiMessages.tryEmit("Enter a transfer destination number or SIP URI.")
            return
        }
        viewModelScope.launch {
            sipEngine.blindTransfer(call.callId, target).onSuccess {
                _uiMessages.tryEmit("SIP REFER sent to $target.")
            }.onFailure { err ->
                _uiMessages.tryEmit(err.message ?: "Transfer failed.")
            }
        }
    }

    fun performAttendedTransfer(targetCallId: String) {
        val call = activeCall.value ?: return
        if (call.isSimCall) return
        viewModelScope.launch {
            sipEngine.attendedTransfer(call.callId, targetCallId).onSuccess {
                _uiMessages.tryEmit("Attended transfer REFER sent.")
            }.onFailure { err ->
                _uiMessages.tryEmit(err.message ?: "Attended transfer failed.")
            }
        }
    }

    fun saveAccount(
        existing: SipAccount?,
        accountName: String,
        displayName: String,
        username: String,
        authUsername: String,
        passwordInput: String?,
        domain: String,
        port: Int,
        transport: com.example.core.model.SipTransport,
        outboundProxy: String,
        expirySec: Int,
        stunServer: String,
        turnServer: String,
        turnUsername: String,
        turnCredentialInput: String?,
        audioCodecs: List<String>,
        videoCodecs: List<String>,
        balanceApiUrl: String,
        balanceCurrency: String,
        isEnabled: Boolean,
        isDefaultOutgoing: Boolean
    ) {
        viewModelScope.launch {
            val cleanUser = username.trim()
                .removePrefix("sip:")
                .removePrefix("sips:")
                .substringBefore("@")
            val cleanAuthUser = authUsername.trim()
                .removePrefix("sip:")
                .removePrefix("sips:")
            val rawDomain = domain.trim()
                .removePrefix("sip://")
                .removePrefix("sips://")
                .removePrefix("sip:")
                .removePrefix("sips:")
                .substringBefore("/")
            val parsedHost = rawDomain.substringBefore(":").trim()
            val parsedPortFromDomain = rawDomain.substringAfter(":", "").toIntOrNull()
            val effectivePort = if (parsedPortFromDomain != null && parsedPortFromDomain in 1..65535 && port == transport.defaultPort) {
                parsedPortFromDomain
            } else {
                port
            }

            val model = (existing ?: SipAccount(
                accountName = accountName,
                displayName = displayName,
                username = cleanUser,
                authUsername = cleanAuthUser,
                domain = parsedHost
            )).copy(
                accountName = accountName.trim(),
                displayName = displayName.trim().ifBlank { cleanUser },
                username = cleanUser,
                authUsername = cleanAuthUser,
                domain = parsedHost,
                port = effectivePort,
                transport = transport,
                outboundProxy = outboundProxy.trim()
                    .removePrefix("sip:")
                    .removePrefix("sips:"),
                registrationExpirySec = expirySec.coerceIn(60, 7200),
                stunServer = stunServer.trim(),
                turnServer = turnServer.trim(),
                turnUsername = turnUsername.trim(),
                audioCodecs = audioCodecs,
                videoCodecs = videoCodecs,
                balanceApiUrl = balanceApiUrl.trim(),
                balanceCurrency = balanceCurrency.trim().ifBlank { "BDT" },
                isEnabled = isEnabled,
                isDefaultOutgoing = isDefaultOutgoing
            )
            val sanitizedPassword = passwordInput?.replace("\r", "")?.replace("\n", "")
            val sanitizedTurnCred = turnCredentialInput?.replace("\r", "")?.replace("\n", "")
            val savedId = repository.saveAccount(model, sanitizedPassword, sanitizedTurnCred)
            analytics.logSipAccountSaved(model.transport.label)
            val updatedAccount = model.copy(id = savedId)
            val pwd = repository.getSipPassword(savedId)
            if (updatedAccount.isEnabled) {
                sipEngine.registerAccount(updatedAccount, pwd)
                if (updatedAccount.balanceApiUrl.isNotBlank()) {
                    fetchAccountBalance(updatedAccount, silent = true)
                }
                if (settings.value.foregroundServiceEnabled) {
                    SipForegroundService.startOrUpdate(
                        app,
                        "MySoftphone Active",
                        "SIP registration active for ${updatedAccount.accountName}"
                    )
                }
            } else {
                sipEngine.unregisterAccount(savedId)
            }
        }
    }

    fun fetchAccountBalance(account: SipAccount, silent: Boolean = false) {
        val rawUrl = account.balanceApiUrl.trim()
        if (rawUrl.isBlank()) {
            if (!silent) {
                _uiMessages.tryEmit("Add a Balance API URL in Edit Account to fetch provider balance.")
            }
            return
        }
        if (!rawUrl.startsWith("https://") && !rawUrl.startsWith("http://")) {
            if (!silent) _uiMessages.tryEmit("Balance API URL must start with https:// or http://")
            return
        }
        viewModelScope.launch {
            val resolvedUrl = rawUrl
                .replace("{username}", account.username)
                .replace("{domain}", account.domain)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder().url(resolvedUrl).get().build()
                    balanceHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            error("HTTP ${resp.code}")
                        }
                        val body = resp.body?.string()?.trim().orEmpty()
                        parseBalanceResponse(body, account.balanceCurrency)
                            ?: error("Unrecognized balance response")
                    }
                }
            }
            result.onSuccess { bal ->
                sipEngine.updateAccountBalance(account.id, bal)
                if (!silent) _uiMessages.tryEmit("Balance updated: $bal")
            }.onFailure { err ->
                if (!silent) _uiMessages.tryEmit("Balance check failed: ${err.message}")
            }
        }
    }

    private fun parseBalanceResponse(body: String, currency: String): String? {
        if (body.isBlank()) return null
        if (body.startsWith("{")) {
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (json != null) {
                val dataObj = json.optJSONObject("data")
                val rawVal = listOf("balance", "credit", "amount", "remaining_balance")
                    .firstNotNullOfOrNull { key ->
                        when {
                            json.has(key) -> json.optString(key)
                            dataObj != null && dataObj.has(key) -> dataObj.optString(key)
                            else -> null
                        }
                    }
                if (!rawVal.isNullOrBlank()) {
                    return if (rawVal.any { it.isLetter() } || rawVal.contains("৳") || rawVal.contains("$")) {
                        rawVal
                    } else {
                        "$rawVal $currency"
                    }
                }
            }
        }
        val numMatch = Regex("""([0-9]+(?:\.[0-9]+)?)""").find(body)
        return numMatch?.let { "${it.groupValues[1]} $currency" }
    }

    fun toggleAccountEnabled(account: SipAccount, enabled: Boolean) {
        viewModelScope.launch {
            repository.setAccountEnabled(account.id, enabled)
            if (enabled) {
                sipEngine.registerAccount(
                    account.copy(isEnabled = true),
                    repository.getSipPassword(account.id)
                )
            } else {
                sipEngine.unregisterAccount(account.id)
            }
        }
    }

    fun setDefaultAccount(accountId: Long) {
        viewModelScope.launch {
            repository.setDefaultAccount(accountId)
            _selectedAccountId.value = accountId
        }
    }

    fun deleteAccount(accountId: Long) {
        viewModelScope.launch {
            sipEngine.unregisterAccount(accountId)
            repository.deleteAccount(accountId)
        }
    }

    fun reregisterAllAccounts() {
        viewModelScope.launch {
            val enabled = accounts.value.filter { it.isEnabled }
            if (enabled.isEmpty()) return@launch
            enabled.forEach { acc ->
                sipEngine.registerAccount(acc, repository.getSipPassword(acc.id))
            }
        }
    }

    fun getSavedPassword(accountId: Long): String = repository.getSipPassword(accountId)

    fun reregisterAccount(account: SipAccount) {
        viewModelScope.launch {
            sipEngine.registerAccount(account, repository.getSipPassword(account.id))
        }
    }

    fun onContactsPermissionUpdated(granted: Boolean) {
        _hasContactsPermission.value = granted
        if (granted) {
            loadContacts()
        }
    }

    fun loadContacts() {
        viewModelScope.launch {
            val loaded = repository.loadDeviceContacts(emptySet())
            _contacts.value = loaded
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { repository.deleteCallHistoryItem(id) }
    }

    fun clearCallHistory() {
        viewModelScope.launch { repository.clearCallHistory() }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            _recordings.value = repository.listRecordings()
        }
    }

    fun togglePlayRecording(item: RecordingItem) {
        if (_playingRecordingPath.value == item.filePath) {
            stopRecordingPlayback()
            return
        }
        stopRecordingPlayback()
        runCatching {
            val player = MediaPlayer().apply {
                if (item.filePath.startsWith("content://")) {
                    setDataSource(app, Uri.parse(item.filePath))
                } else {
                    setDataSource(item.filePath)
                }
                prepare()
                setOnCompletionListener {
                    _playingRecordingPath.value = null
                    runCatching { release() }
                    mediaPlayer = null
                }
                start()
            }
            mediaPlayer = player
            _playingRecordingPath.value = item.filePath
        }.onFailure {
            _uiMessages.tryEmit("Unable to play recording file.")
            _playingRecordingPath.value = null
        }
    }

    fun stopRecordingPlayback() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _playingRecordingPath.value = null
    }

    fun deleteRecording(item: RecordingItem) {
        if (_playingRecordingPath.value == item.filePath) {
            stopRecordingPlayback()
        }
        viewModelScope.launch {
            repository.deleteRecording(item.filePath)
            refreshRecordings()
        }
    }

    fun updateSettings(transform: (SoftphoneSettings) -> SoftphoneSettings) {
        viewModelScope.launch {
            repository.settingsDataStore.updateSettings(transform)
        }
    }

    fun registerWithPushGateway() {
        val current = settings.value
        val aors = accounts.value.filter { it.isEnabled }.map { it.aorUri }
        viewModelScope.launch {
            when (
                val res = pushGatewayClient.registerDevice(
                    gatewayBaseUrl = current.pushGatewayUrl,
                    fcmToken = current.pushDeviceToken,
                    sipAoRs = aors
                )
            ) {
                is com.example.push.PushGatewayClient.RegistrationResult.Success -> {
                    _uiMessages.tryEmit(res.message)
                }
                is com.example.push.PushGatewayClient.RegistrationResult.Failure -> {
                    _uiMessages.tryEmit(res.error)
                }
            }
        }
    }

    fun clearAllEncryptedCredentials() {
        viewModelScope.launch {
            repository.secretStore.clearAllSecrets()
            _uiMessages.tryEmit("All Keystore-encrypted SIP passwords cleared.")
        }
    }

    fun clearDiagnosticLogs() {
        sipEngine.clearDiagnostics()
    }

    fun isKeystoreReady(): Boolean = repository.secretStore.isKeystoreReady()

    fun isAnalyticsEnabled(): Boolean = analytics.isEnabled

    fun isAnalyticsMeasurementConfigured(): Boolean = analytics.hasMeasurementId

    fun trackScreen(screenName: String) {
        analytics.logScreenView(screenName)
    }

    private fun updateForegroundServiceState(call: ActiveCallSession?) {
        if (!settings.value.foregroundServiceEnabled) {
            SipForegroundService.stop(app)
            return
        }
        if (call != null && call.state != CallState.ENDED && call.state != CallState.IDLE) {
            SipForegroundService.startOrUpdate(
                app,
                "Call: ${call.remoteDisplayName}",
                "${call.state.label} • ${call.accountName}"
            )
        } else if (accountStates.value.values.any { it.status == RegistrationStatus.REGISTERED }) {
            SipForegroundService.startOrUpdate(
                app,
                "MySoftphone Ready",
                "SIP account registered for incoming calls"
            )
        } else {
            SipForegroundService.stop(app)
        }
    }

    override fun onCleared() {
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        stopRecordingPlayback()
        super.onCleared()
    }
}
