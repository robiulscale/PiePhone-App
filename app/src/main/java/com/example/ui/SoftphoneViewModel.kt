package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import com.example.BuildConfig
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
import com.example.core.model.VoiceChangerPreset
import com.example.push.PushGatewayClient
import com.example.remote.BroadcastNotice
import com.example.remote.BroadcastNotificationHelper
import com.example.remote.InAppUpdateState
import com.example.remote.ProFeature
import com.example.remote.ProLicense
import com.example.remote.RemoteAppConfig
import com.example.remote.RemoteBannerPrefs
import com.example.remote.SocialLinkItem
import com.example.remote.authStateFlow
import com.example.remote.checkServerAdminAccess
import com.example.remote.hasConfiguredAdminEmail
import com.example.remote.isAuthorizedAdmin
import com.example.remote.isFeatureLocked
import com.example.telecom.MissedCallNotificationHelper
import com.example.telecom.SimCallManager
import com.example.telecom.SimSlotOption
import com.example.telecom.SipForegroundService
import com.example.ui.accounts.AmarIpPortalBalanceSyncer
import com.example.ui.accounts.DEFAULT_AMARIP_PORTAL_URL
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class SoftphoneViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MySoftphoneApp
    private val repository = app.repository
    private val sipEngine = app.sipEngine
    private val audioRouteManager = app.audioRouteManager
    private val dtmfTonePlayer = app.dtmfTonePlayer
    private val incomingRingtonePlayer = app.incomingRingtonePlayer
    private val pushGatewayClient = app.pushGatewayClient
    private val simCallManager = app.simCallManager
    private val analytics = app.analytics
    private val inAppUpdateManager = app.inAppUpdateManager

    private val connectivityManager =
        app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    val accounts: StateFlow<List<SipAccount>> = repository.accountsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val accountStates: StateFlow<Map<Long, AccountRuntimeState>> = sipEngine.accountStates

    private val _deviceCallLog = MutableStateFlow<List<CallHistoryItem>>(emptyList())

    val callHistory: StateFlow<List<CallHistoryItem>> = combine(
        repository.callHistoryFlow,
        _deviceCallLog
    ) { roomItems, systemItems ->
        mergeCallHistories(roomItems, systemItems)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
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

    val isSipCallReady: StateFlow<Boolean> = combine(
        _isNetworkOnline,
        accounts,
        accountStates
    ) { online, accs, states ->
        online && accs.any { acc ->
            acc.isEnabled && states[acc.id]?.status == RegistrationStatus.REGISTERED
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _contacts = MutableStateFlow<List<DeviceContact>>(emptyList())
    val contacts: StateFlow<List<DeviceContact>> = _contacts.asStateFlow()

    val activeCall: StateFlow<ActiveCallSession?> = combine(
        sipEngine.activeCall,
        simCallManager.activeSimCall,
        _contacts
    ) { sipCall, simCall, deviceContacts ->
        val raw = sipCall ?: simCall ?: return@combine null
        enrichSessionCallerName(raw, deviceContacts)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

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

    private val _hasContactsPermission = MutableStateFlow(false)
    val hasContactsPermission: StateFlow<Boolean> = _hasContactsPermission.asStateFlow()

    private val _hasCallLogPermission = MutableStateFlow(false)
    val hasCallLogPermission: StateFlow<Boolean> = _hasCallLogPermission.asStateFlow()

    private val _recordings = MutableStateFlow<List<RecordingItem>>(emptyList())
    val recordings: StateFlow<List<RecordingItem>> = _recordings.asStateFlow()

    private val _playingRecordingPath = MutableStateFlow<String?>(null)
    val playingRecordingPath: StateFlow<String?> = _playingRecordingPath.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    private val _openRecentsTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val openRecentsTrigger: SharedFlow<Unit> = _openRecentsTrigger.asSharedFlow()

    val inAppUpdateState: StateFlow<InAppUpdateState> = inAppUpdateManager.state

    private val _pendingInAppUpdateTrigger = MutableStateFlow(false)
    val pendingInAppUpdateTrigger: StateFlow<Boolean> = _pendingInAppUpdateTrigger.asStateFlow()

    private val _pendingInAppUpdateUrl = MutableStateFlow<String?>(null)
    val pendingInAppUpdateUrl: StateFlow<String?> = _pendingInAppUpdateUrl.asStateFlow()

    val unreadMissedCount: StateFlow<Int> = MissedCallNotificationHelper.unreadCount

    val remoteConfig: StateFlow<RemoteAppConfig?> = (
        app.remoteControlRepository?.observeGlobalConfig()
            ?.catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(null)
            }
            ?: flowOf(null)
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val publishedNotices: StateFlow<List<BroadcastNotice>> = (
        app.remoteControlRepository?.observePublishedNotices()
            ?.catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptyList())
            }
            ?: flowOf(emptyList())
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _proPaywallRequest = MutableSharedFlow<ProFeature>(extraBufferCapacity = 4)
    val proPaywallRequest: SharedFlow<ProFeature> = _proPaywallRequest.asSharedFlow()

    val savedProLicenseKey: StateFlow<String> = repository.settingsDataStore.proLicenseKeyFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private val _deviceInstallId = MutableStateFlow("")
    val deviceInstallId: StateFlow<String> = _deviceInstallId.asStateFlow()

    val isPublisherDevice: StateFlow<Boolean> = RemoteBannerPrefs.observeIsPublisherDevice(app)

    val isAdminSignedIn: StateFlow<Boolean> = runCatching {
        Firebase.auth.authStateFlow()
            .map { user ->
                val admin = if (user == null || !user.isEmailVerified) {
                    false
                } else if (hasConfiguredAdminEmail()) {
                    isAuthorizedAdmin(user)
                } else {
                    checkServerAdminAccess(app, user)
                }
                if (admin) {
                    RemoteBannerPrefs.setPublisherDevice(app, true)
                }
                admin
            }
    }.getOrElse { flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeProLicense: StateFlow<ProLicense?> = savedProLicenseKey
        .flatMapLatest { key ->
            val repo = app.remoteControlRepository
            if (key.isBlank() || repo == null) {
                flowOf(null)
            } else {
                repo.observeLicenseByKey(key).catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(null)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val hasProAccess: StateFlow<Boolean> = combine(
        isAdminSignedIn,
        activeProLicense,
        _deviceInstallId
    ) { isAdmin, license, deviceId ->
        if (isAdmin) return@combine true
        if (license == null || !license.active) return@combine false
        license.boundDeviceId.isBlank() || (deviceId.isNotBlank() && license.boundDeviceId == deviceId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val socialLinks: StateFlow<List<SocialLinkItem>> = (
        app.remoteControlRepository?.observeEnabledSocialLinks()
            ?.catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptyList())
            }
            ?: flowOf(emptyList())
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var mediaPlayer: MediaPlayer? = null
    private var initialRegistrationTriggered = false
    private var portalAutoSyncAttempted = false
    private var lastPortalSyncAtMs: Long = 0L
    private var networkLostSinceStart = false
    private var activeNetworkId: Network? = connectivityManager.activeNetwork
    private var networkReregisterJob: Job? = null
    private var reregisterJob: Job? = null
    private val simCallRecorder = SimCallRecorder()
    private val autoRecordedCallIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val autoRecordingInFlightIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private var activeAudioSessionCallId: String? = null
    private var activeAudioSessionConnected: Boolean = false
    private var audioHealthWatchdogJob: Job? = null
    private var callLogObserver: ContentObserver? = null
    private var callLogRefreshJob: Job? = null
    private var lastForegroundServiceKey: String? = null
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
                scheduleNetworkReregister()
            }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (!hasInternet) return
            val previous = activeNetworkId
            if (previous != network) {
                activeNetworkId = network
                _isNetworkOnline.value = true
                if (initialRegistrationTriggered) {
                    networkLostSinceStart = false
                    scheduleNetworkReregister()
                }
            }
        }

        override fun onLost(network: Network) {
            if (activeNetworkId == network) {
                activeNetworkId = connectivityManager.activeNetwork
            }
            val online = checkCurrentNetworkOnline()
            _isNetworkOnline.value = online
            if (!online) {
                networkLostSinceStart = true
            }
        }
    }

    private fun scheduleNetworkReregister() {
        networkReregisterJob?.cancel()
        networkReregisterJob = viewModelScope.launch {
            delay(450L)
            reregisterAllAccounts()
        }
    }

    init {
        viewModelScope.launch {
            _deviceInstallId.value = repository.settingsDataStore.getOrCreateDeviceInstallId()
        }

        runCatching {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
        }

        viewModelScope.launch {
            settings.collect { s ->
                sipEngine.updateSettings(s)
                updateForegroundServiceState(activeCall.value)
            }
        }

        viewModelScope.launch {
            accountStates.collect {
                updateForegroundServiceState(activeCall.value)
            }
        }

        viewModelScope.launch {
            remoteConfig.collect { cfg ->
                if (cfg != null && !cfg.voiceChangerVisible) {
                    val call = sipEngine.activeCall.value
                    if (call != null && !call.isSimCall && call.voicePreset != VoiceChangerPreset.NORMAL) {
                        sipEngine.setVoicePreset(call.callId, VoiceChangerPreset.NORMAL)
                    }
                }
            }
        }

        viewModelScope.launch {
            repository.savedBalancesFlow.collect { savedMap ->
                savedMap.forEach { (accountId, bal) ->
                    if (bal.any { it.isDigit() } && accountId > 0L) {
                        val existing = accountStates.value[accountId]?.accountBalance
                        if (existing.isNullOrBlank() || !existing.any { it.isDigit() }) {
                            sipEngine.updateAccountBalance(accountId, bal)
                        }
                    }
                }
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
                if (!portalAutoSyncAttempted && _isNetworkOnline.value && list.isNotEmpty()) {
                    portalAutoSyncAttempted = true
                    val primary = list.firstOrNull { it.isDefaultOutgoing } ?: list.first()
                    if (!isDirectBalanceApiUrl(primary.balanceApiUrl)) {
                        viewModelScope.launch {
                            delay(2500L)
                            syncPortalAccountBalance(primary, silent = true)
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            while (true) {
                delay(PORTAL_KEEPALIVE_INTERVAL_MS)
                keepPortalSessionAliveIfNeeded()
            }
        }

        viewModelScope.launch {
            sipEngine.completedCalls.collect { record ->
                val resolvedName = resolveContactNameForNumber(record.remoteUri, _contacts.value)
                    ?: record.remoteDisplayName
                val historyItem = CallHistoryItem(
                    accountId = record.accountId,
                    accountName = record.accountName,
                    remoteNumberOrUri = record.remoteUri,
                    remoteDisplayName = resolvedName,
                    direction = record.direction,
                    outcome = record.outcome,
                    isVideoCall = record.isVideoCall,
                    timestampMs = record.timestampMs,
                    durationSec = record.durationSec
                )
                repository.recordCallHistory(historyItem)
                repository.insertSipCallToDeviceCallLog(historyItem)
                record.recordingPath?.let { path ->
                    withContext(NonCancellable) {
                        repository.exportRecordingToPublicStorage(File(path))
                    }
                }
                audioHealthWatchdogJob?.cancel()
                audioHealthWatchdogJob = null
                incomingRingtonePlayer.stop()
                audioRouteManager.endCallAudioSession()
                SipForegroundService.clearIncomingNotification(app)
                if (record.direction == CallDirection.INCOMING && record.outcome == CallOutcome.MISSED) {
                    MissedCallNotificationHelper.notifyMissedCall(
                        context = app,
                        callerDisplay = resolvedName,
                        accountLabel = record.accountName
                    )
                }
                refreshRecordings()
                refreshDeviceCallLog()
                updateForegroundServiceState(activeCall.value)
                // Automatically sync balance in the background right after a SIP call ends
                if (record.outcome == CallOutcome.ANSWERED || record.durationSec > 0) {
                    schedulePostCallBalanceSync(record.accountId)
                }
            }
        }

        viewModelScope.launch {
            simCallManager.completedSimCalls.collect { record ->
                val recordedFile = simCallRecorder.stop()
                    ?: record.recordingPath?.let { File(it) }
                recordedFile?.let { file ->
                    withContext(NonCancellable) {
                        repository.exportRecordingToPublicStorage(file)
                    }
                }
                val resolvedName = resolveContactNameForNumber(record.remoteUri, _contacts.value)
                    ?: record.remoteDisplayName
                repository.recordCallHistory(
                    CallHistoryItem(
                        accountId = record.accountId,
                        accountName = record.accountName,
                        remoteNumberOrUri = record.remoteUri,
                        remoteDisplayName = resolvedName,
                        direction = record.direction,
                        outcome = record.outcome,
                        isVideoCall = false,
                        timestampMs = record.timestampMs,
                        durationSec = record.durationSec
                    )
                )
                if (record.direction == CallDirection.INCOMING &&
                    record.outcome == CallOutcome.MISSED
                ) {
                    MissedCallNotificationHelper.notifyMissedCall(
                        context = app,
                        callerDisplay = resolvedName,
                        accountLabel = record.accountName
                    )
                }
                refreshRecordings()
                refreshDeviceCallLog()
                updateForegroundServiceState(activeCall.value)
            }
        }

        viewModelScope.launch {
            audioRouteManager.preferredDevice.collect { device ->
                sipEngine.setPreferredOutputDevice(device)
            }
        }

        viewModelScope.launch {
            sipEngine.micRecoveryRequests.collect {
                val current = sipEngine.activeCall.value
                if (current != null && !current.isSimCall) {
                    audioRouteManager.ensureCommunicationAudioActive(expectedMuted = current.isMuted)
                    sipEngine.setPreferredOutputDevice(audioRouteManager.preferredDevice.value)
                }
            }
        }

        viewModelScope.launch {
            sipEngine.activeCall.collect { call ->
                if (call != null) {
                    val enriched = enrichSessionCallerName(call, _contacts.value)
                    val isNewAudioCall = activeAudioSessionCallId != call.callId
                    when (call.state) {
                        CallState.RINGING_INCOMING -> {
                            stopAudioHealthWatchdog()
                            incomingRingtonePlayer.start(enriched.callId)
                            SipForegroundService.notifyIncomingCall(
                                app,
                                enriched.remoteDisplayName,
                                enriched.accountName
                            )
                        }
                        CallState.CONNECTED -> {
                            incomingRingtonePlayer.stop()
                            if (isNewAudioCall) {
                                activeAudioSessionCallId = call.callId
                                activeAudioSessionConnected = true
                                audioRouteManager.startCallAudioSession(
                                    preferSpeaker = call.isVideoCall && settings.value.defaultSpeakerForVideo
                                )
                            } else if (!activeAudioSessionConnected) {
                                activeAudioSessionConnected = true
                                audioRouteManager.reapplyCurrentRoute()
                            }
                            audioRouteManager.ensureCommunicationAudioActive(expectedMuted = call.isMuted)
                            sipEngine.setPreferredOutputDevice(audioRouteManager.preferredDevice.value)
                            startAudioHealthWatchdog(call.callId)
                            updateForegroundServiceState(enriched)
                            maybeAutoRecordCall(enriched)
                        }
                        CallState.ON_HOLD -> {
                            incomingRingtonePlayer.stop()
                            startAudioHealthWatchdog(call.callId)
                            updateForegroundServiceState(enriched)
                        }
                        CallState.DIALING, CallState.RINGING_OUTGOING -> {
                            incomingRingtonePlayer.stop()
                            stopAudioHealthWatchdog()
                            if (isNewAudioCall) {
                                activeAudioSessionCallId = call.callId
                                activeAudioSessionConnected = false
                                audioRouteManager.startCallAudioSession(
                                    preferSpeaker = call.isVideoCall && settings.value.defaultSpeakerForVideo
                                )
                                sipEngine.setPreferredOutputDevice(audioRouteManager.preferredDevice.value)
                            }
                            updateForegroundServiceState(enriched)
                        }
                        CallState.ENDED -> {
                            incomingRingtonePlayer.stop()
                            stopAudioHealthWatchdog()
                            activeAudioSessionCallId = null
                            activeAudioSessionConnected = false
                            audioRouteManager.endCallAudioSession()
                            updateForegroundServiceState(enriched)
                        }
                        else -> {
                            incomingRingtonePlayer.stop()
                            updateForegroundServiceState(enriched)
                        }
                    }
                } else {
                    incomingRingtonePlayer.stop()
                    stopAudioHealthWatchdog()
                    if (activeAudioSessionCallId != null) {
                        activeAudioSessionCallId = null
                        activeAudioSessionConnected = false
                        audioRouteManager.endCallAudioSession()
                    }
                    updateForegroundServiceState(simCallManager.activeSimCall.value)
                }
            }
        }

        viewModelScope.launch {
            simCallManager.activeSimCall.collect { simCall ->
                if (simCall != null && simCall.state == CallState.CONNECTED) {
                    maybeAutoRecordCall(enrichSessionCallerName(simCall, _contacts.value))
                } else if (simCall != null && simCall.state == CallState.ENDED) {
                    simCallRecorder.stop()
                }
                if (sipEngine.activeCall.value == null) {
                    updateForegroundServiceState(simCall)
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
        val cfg = remoteConfig.value
        val pro = hasProAccess.value
        if (cfg.isFeatureLocked(ProFeature.SIP_CALLS, pro)) {
            _proPaywallRequest.tryEmit(ProFeature.SIP_CALLS)
            return
        }
        if (isVideo && cfg.isFeatureLocked(ProFeature.VIDEO_CALLS, pro)) {
            _proPaywallRequest.tryEmit(ProFeature.VIDEO_CALLS)
            return
        }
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
            }.onFailure { err ->
                audioRouteManager.endCallAudioSession()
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
            val hasReadCallLog = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.READ_CALL_LOG
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasReadCallLog) {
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

    fun silenceIncomingRingtone() {
        incomingRingtonePlayer.silence()
    }

    fun answerIncomingCall(isVideo: Boolean) {
        incomingRingtonePlayer.stop()
        val call = activeCall.value ?: sipEngine.activeCall.value ?: return
        if (call.isSimCall) {
            simCallManager.answerSimCall()
        } else {
            activeAudioSessionCallId = call.callId
            activeAudioSessionConnected = true
            audioRouteManager.startCallAudioSession(
                preferSpeaker = isVideo && settings.value.defaultSpeakerForVideo
            )
            sipEngine.setPreferredOutputDevice(audioRouteManager.preferredDevice.value)
            updateForegroundServiceState(call.copy(state = CallState.CONNECTED))
            viewModelScope.launch {
                sipEngine.answerCall(call.callId, isVideo)
            }
        }
    }

    fun rejectIncomingCall() {
        incomingRingtonePlayer.stop()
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

    fun setVoicePreset(preset: VoiceChangerPreset) {
        val call = activeCall.value ?: return
        if (call.isSimCall) return
        if (remoteConfig.value?.voiceChangerVisible == false && preset != VoiceChangerPreset.NORMAL) {
            sipEngine.setVoicePreset(call.callId, VoiceChangerPreset.NORMAL)
            _uiMessages.tryEmit("Voice Changer is disabled by the administrator.")
            return
        }
        sipEngine.setVoicePreset(call.callId, preset)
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
            sipEngine.setPreferredOutputDevice(audioRouteManager.preferredDevice.value)
        }
    }

    fun toggleSpeakerphone() {
        if (activeCall.value?.isSimCall == true) {
            simCallManager.toggleSimSpeaker()
        } else {
            audioRouteManager.toggleSpeakerphone()
            sipEngine.setPreferredOutputDevice(audioRouteManager.preferredDevice.value)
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
        if (remoteConfig.value.isFeatureLocked(ProFeature.CALL_RECORDING, hasProAccess.value)) return
        if (!settings.value.recordingEnabled) return
        if (call.isRecording) {
            autoRecordedCallIds.add(call.callId)
            return
        }
        if (autoRecordedCallIds.contains(call.callId)) return
        if (!autoRecordingInFlightIds.add(call.callId)) return

        viewModelScope.launch {
            try {
                // Retry briefly so Android Telecom HAL & audio routing finish switching on call answer
                val retryDelays = if (call.isSimCall) listOf(280L, 550L, 900L) else listOf(120L, 450L, 800L)
                for (delayMs in retryDelays) {
                    val latest = activeCall.value
                    if (latest == null || latest.callId != call.callId || latest.state != CallState.CONNECTED) {
                        break
                    }
                    if (latest.isRecording) {
                        autoRecordedCallIds.add(call.callId)
                        break
                    }
                    if (startRecordingForCall(latest, isAuto = true)) {
                        autoRecordedCallIds.add(call.callId)
                        break
                    }
                    kotlinx.coroutines.delay(delayMs)
                }
            } finally {
                autoRecordingInFlightIds.remove(call.callId)
            }
        }
    }

    fun retryAutoRecordActiveCall() {
        val call = activeCall.value ?: return
        if (call.state == CallState.CONNECTED && !call.isRecording) {
            maybeAutoRecordCall(call)
        }
    }

    fun toggleCallRecording() {
        if (remoteConfig.value.isFeatureLocked(ProFeature.CALL_RECORDING, hasProAccess.value)) {
            _proPaywallRequest.tryEmit(ProFeature.CALL_RECORDING)
            return
        }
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
                    withContext(NonCancellable) {
                        file?.let { repository.exportRecordingToPublicStorage(it) }
                    }
                    refreshRecordings()
                    _uiMessages.tryEmit("Saved to ${repository.recordingsPublicFolderLabel()}")
                }
            } else {
                val path = call.recordingPath
                sipEngine.stopRecording(call.callId)
                viewModelScope.launch {
                    withContext(NonCancellable) {
                        path?.let { repository.exportRecordingToPublicStorage(File(it)) }
                    }
                    refreshRecordings()
                    _uiMessages.tryEmit("Saved to ${repository.recordingsPublicFolderLabel()}")
                }
            }
        } else {
            startRecordingForCall(call, isAuto = false)
        }
    }

    private fun startRecordingForCall(call: ActiveCallSession, isAuto: Boolean): Boolean {
        val micGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!micGranted) {
            if (!isAuto) {
                _uiMessages.tryEmit("Microphone permission is required for call recording.")
            }
            return false
        }
        val sanitizedTarget = call.remoteDisplayName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
            .trim('_')
            .ifBlank { "call" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(
            repository.recordingsDir(),
            "Call_${sanitizedTarget}_$stamp.wav"
        )
        return if (call.isSimCall) {
            simCallRecorder.start(file).onSuccess {
                simCallManager.setSimRecordingState(true, file.absolutePath)
            }.onFailure { err ->
                if (!isAuto) _uiMessages.tryEmit(err.message ?: "Unable to start SIM call recording.")
            }.isSuccess
        } else {
            sipEngine.startRecording(call.callId, file).onFailure { err ->
                if (!isAuto) _uiMessages.tryEmit(err.message ?: "Unable to start SIP call recording.")
            }.isSuccess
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
            val rawDomain = domain.trim()
                .removePrefix("sip://")
                .removePrefix("sips://")
                .removePrefix("sip:")
                .removePrefix("sips:")
                .substringBefore("/")
            val parsedHost = rawDomain.substringBefore(":").trim()
            val cleanUser = username.trim()
                .removePrefix("sip:")
                .removePrefix("sips:")
                .substringBefore("@")
            val cleanAuthUser = authUsername.trim()
                .removePrefix("sip:")
                .removePrefix("sips:")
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
            initialRegistrationTriggered = true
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
                        "Pi Phone Active",
                        "SIP registration active for ${updatedAccount.accountName}"
                    )
                }
            } else {
                sipEngine.unregisterAccount(savedId)
            }
        }
    }

    fun updateAccountBalanceFromPortal(
        accountId: Long,
        balanceText: String,
        silent: Boolean = false
    ) {
        val clean = balanceText.trim()
        if (clean.isBlank() || !clean.any { it.isDigit() }) return
        val effectiveId = if (accountId > 0L) {
            accountId
        } else {
            getSelectedAccount()?.id ?: accounts.value.firstOrNull()?.id ?: accountId
        }
        if (effectiveId > 0L) {
            sipEngine.updateAccountBalance(effectiveId, clean)
            viewModelScope.launch {
                repository.saveAccountBalance(effectiveId, clean)
            }
        }
        if (!silent) {
            _uiMessages.tryEmit("Balance synced: $clean")
        }
    }

    private fun isDirectBalanceApiUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.isBlank()) return false
        return lower.contains("{username}") ||
            lower.contains("{domain}") ||
            lower.endsWith(".json") ||
            lower.contains("/api/")
    }

    private fun resolvePortalUrlForAccount(account: SipAccount): String {
        val remoteOverride = remoteConfig.value?.portalUrl?.trim().orEmpty()
            .takeIf { it.startsWith("https://") || it.startsWith("http://") }
        return remoteOverride
            ?: account.balanceApiUrl.trim().takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: DEFAULT_AMARIP_PORTAL_URL
    }

    private fun schedulePostCallBalanceSync(accountId: Long) {
        if (!_isNetworkOnline.value) return
        val account = accounts.value.firstOrNull { it.id == accountId }
            ?: getSelectedAccount()
            ?: return
        val portalUrl = resolvePortalUrlForAccount(account)
        val hasDirectApi = isDirectBalanceApiUrl(account.balanceApiUrl)
        if (!hasDirectApi && portalUrl.isBlank()) return
        val prevBalance = accountStates.value[account.id]?.accountBalance
        viewModelScope.launch {
            delay(1800L)
            val firstResult = syncBalanceOnceSilently(account, portalUrl, hasDirectApi)
            if (!firstResult.isNullOrBlank() && firstResult != prevBalance) {
                updateAccountBalanceFromPortal(account.id, firstResult, silent = true)
                _uiMessages.tryEmit("Balance updated: $firstResult")
                return@launch
            }
            if (!firstResult.isNullOrBlank()) {
                updateAccountBalanceFromPortal(account.id, firstResult, silent = true)
            }
            // Retry once after 4.5s in case carrier CDR deduction lags briefly
            delay(4500L)
            if (!_isNetworkOnline.value) return@launch
            val secondResult = syncBalanceOnceSilently(account, portalUrl, hasDirectApi)
            if (!secondResult.isNullOrBlank()) {
                updateAccountBalanceFromPortal(account.id, secondResult, silent = true)
                if (secondResult != prevBalance) {
                    _uiMessages.tryEmit("Balance updated: $secondResult")
                }
            }
        }
    }

    private suspend fun syncBalanceOnceSilently(
        account: SipAccount,
        portalUrl: String,
        hasDirectApi: Boolean
    ): String? {
        if (hasDirectApi) {
            val resolvedUrl = account.balanceApiUrl.trim()
                .replace("{username}", account.username)
                .replace("{domain}", account.domain)
            return withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder().url(resolvedUrl).get().build()
                    balanceHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string()?.trim().orEmpty()
                        parseBalanceResponse(body, account.balanceCurrency)
                    }
                }.getOrNull()
            }
        }
        lastPortalSyncAtMs = System.currentTimeMillis()
        return AmarIpPortalBalanceSyncer.syncBalanceInBackground(
            context = app,
            portalUrl = portalUrl,
            defaultCurrency = account.balanceCurrency,
            secretStore = repository.secretStore
        )
    }

    private fun syncPortalAccountBalance(account: SipAccount, silent: Boolean) {
        if (!_isNetworkOnline.value) {
            if (!silent) _uiMessages.tryEmit("Internet connection required to sync balance.")
            return
        }
        val portalUrl = resolvePortalUrlForAccount(account)
        if (portalUrl.isBlank()) {
            if (!silent) _uiMessages.tryEmit("Configure Balance Portal URL in Admin Panel or account settings.")
            return
        }
        viewModelScope.launch {
            lastPortalSyncAtMs = System.currentTimeMillis()
            val fetched = AmarIpPortalBalanceSyncer.syncBalanceInBackground(
                context = app,
                portalUrl = portalUrl,
                defaultCurrency = account.balanceCurrency,
                secretStore = repository.secretStore
            )
            if (!fetched.isNullOrBlank()) {
                updateAccountBalanceFromPortal(account.id, fetched, silent = silent)
            } else if (!silent) {
                _uiMessages.tryEmit("Open Portal and log in once to enable auto-sync.")
            }
        }
    }

    fun keepPortalSessionAliveIfNeeded() {
        if (!_isNetworkOnline.value) return
        val now = System.currentTimeMillis()
        if (now - lastPortalSyncAtMs < PORTAL_KEEPALIVE_INTERVAL_MS) return

        val primary = accounts.value.firstOrNull { it.isDefaultOutgoing } ?: accounts.value.firstOrNull()
        if (primary != null && !isDirectBalanceApiUrl(primary.balanceApiUrl)) {
            syncPortalAccountBalance(primary, silent = true)
            return
        }

        if (DEFAULT_AMARIP_PORTAL_URL.isNotBlank() &&
            repository.secretStore.hasPortalCredentials(DEFAULT_AMARIP_PORTAL_URL)
        ) {
            lastPortalSyncAtMs = now
            viewModelScope.launch {
                val fetched = AmarIpPortalBalanceSyncer.syncBalanceInBackground(
                    context = app,
                    portalUrl = DEFAULT_AMARIP_PORTAL_URL,
                    defaultCurrency = "BDT",
                    secretStore = repository.secretStore
                )
                if (!fetched.isNullOrBlank() && primary != null) {
                    updateAccountBalanceFromPortal(primary.id, fetched, silent = true)
                }
            }
        }
    }

    fun hasSavedPortalCredentials(url: String): Boolean =
        repository.secretStore.hasPortalCredentials(url)

    fun getSavedPortalCredentials(url: String): Pair<String, String>? =
        repository.secretStore.getPortalCredentials(url)?.let { it.username to it.password }

    fun savePortalCredentials(url: String, username: String, password: String) {
        repository.secretStore.savePortalCredentials(url, username, password)
        lastPortalSyncAtMs = System.currentTimeMillis()
    }

    fun clearPortalCredentials(url: String) {
        repository.secretStore.clearPortalCredentials(url)
        _uiMessages.tryEmit("Saved portal login cleared.")
    }

    fun fetchAccountBalance(account: SipAccount, silent: Boolean = false) {
        val rawUrl = account.balanceApiUrl.trim()
        if (!isDirectBalanceApiUrl(rawUrl)) {
            syncPortalAccountBalance(account, silent = silent)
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
                repository.saveAccountBalance(account.id, bal)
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
        reregisterJob?.cancel()
        reregisterJob = viewModelScope.launch {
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

    fun onCallLogPermissionUpdated(
        readGranted: Boolean,
        writeGranted: Boolean = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.WRITE_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
    ) {
        _hasCallLogPermission.value = readGranted && writeGranted
        if (readGranted) {
            ensureCallLogObserverRegistered()
            refreshDeviceCallLog()
        } else {
            unregisterCallLogObserver()
        }
    }

    private fun ensureCallLogObserverRegistered() {
        if (callLogObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                callLogRefreshJob?.cancel()
                callLogRefreshJob = viewModelScope.launch {
                    delay(250L)
                    refreshDeviceCallLog()
                }
            }
        }
        runCatching {
            app.contentResolver.registerContentObserver(
                CallLog.Calls.CONTENT_URI,
                true,
                observer
            )
            callLogObserver = observer
        }
    }

    private fun unregisterCallLogObserver() {
        callLogObserver?.let { obs ->
            runCatching { app.contentResolver.unregisterContentObserver(obs) }
        }
        callLogObserver = null
    }

    fun refreshDeviceCallLog() {
        val readGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        if (!readGranted) {
            return
        }
        val writeGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.WRITE_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        _hasCallLogPermission.value = writeGranted
        ensureCallLogObserverRegistered()
        viewModelScope.launch {
            val slots = runCatching { simCallManager.getSimSlots() }.getOrDefault(emptyList())
            _deviceCallLog.value = repository.loadDeviceCallLog(simSlots = slots)
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            if (id <= -com.example.data.repositories.SoftphoneRepository.DEVICE_CALL_LOG_ID_OFFSET) {
                val deleted = repository.deleteDeviceCallLogItem(id)
                _deviceCallLog.value = _deviceCallLog.value.filterNot { it.id == id }
                if (deleted) {
                    refreshDeviceCallLog()
                }
            } else {
                val existing = callHistory.value.firstOrNull { it.id == id }
                repository.deleteCallHistoryItem(id)
                if (existing != null) {
                    repository.deleteDeviceCallLogByTimestamp(existing.timestampMs)
                }
            }
        }
    }

    fun clearCallHistory() {
        viewModelScope.launch { repository.clearCallHistory() }
    }

    private fun normalizeHistorySyncKey(rawUriOrNum: String): String {
        val candidate = extractRawPhoneCandidate(rawUriOrNum)
        val digits = candidate.filter { it.isDigit() }
        return when {
            digits.length >= 7 -> digits.takeLast(7)
            digits.isNotEmpty() -> digits
            else -> candidate.lowercase()
        }
    }

    private fun mergeCallHistories(
        roomItems: List<CallHistoryItem>,
        systemItems: List<CallHistoryItem>
    ): List<CallHistoryItem> {
        if (systemItems.isEmpty()) return roomItems
        if (roomItems.isEmpty()) return systemItems

        val roomTimestampsByKey = HashMap<String, MutableList<Long>>()
        for (room in roomItems) {
            val key = normalizeHistorySyncKey(room.remoteNumberOrUri)
            if (key.isNotEmpty()) {
                roomTimestampsByKey.getOrPut(key) { ArrayList(2) }.add(room.timestampMs)
            }
        }

        val merged = ArrayList<CallHistoryItem>(roomItems.size + systemItems.size)
        merged.addAll(roomItems)
        for (sys in systemItems) {
            val sysKey = normalizeHistorySyncKey(sys.remoteNumberOrUri)
            val existingTimes = if (sysKey.isNotEmpty()) roomTimestampsByKey[sysKey] else null
            val matchIdx = existingTimes?.indexOfFirst { kotlin.math.abs(it - sys.timestampMs) <= 20_000L } ?: -1
            if (matchIdx >= 0) {
                existingTimes!!.removeAt(matchIdx)
            } else {
                merged.add(sys)
            }
        }
        return merged.sortedByDescending { it.timestampMs }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            val activePaths = buildSet {
                activeCall.value?.recordingPath?.takeIf { it.isNotBlank() }?.let { add(it) }
                simCallRecorder.currentFile?.absolutePath?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            _recordings.value = repository.listRecordings(activePaths)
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
            _uiMessages.tryEmit("All saved SIP & portal passwords cleared.")
        }
    }

    fun clearDiagnosticLogs() {
        sipEngine.clearDiagnostics()
    }

    fun isKeystoreReady(): Boolean = repository.secretStore.isKeystoreReady()

    fun activateProLicense(licenseKey: String, onResult: (Result<Unit>) -> Unit) {
        val repo = app.remoteControlRepository
        if (repo == null) {
            onResult(Result.failure(IllegalStateException("Cloud licensing is unavailable right now.")))
            return
        }
        viewModelScope.launch {
            val deviceId = _deviceInstallId.value.ifBlank {
                repository.settingsDataStore.getOrCreateDeviceInstallId().also {
                    _deviceInstallId.value = it
                }
            }
            val res = repo.claimAndVerifyLicense(licenseKey, deviceId)
            res.onSuccess { claimed ->
                repository.settingsDataStore.saveProLicenseKey(claimed.id)
                _uiMessages.tryEmit("Pi Phone Pro activated on this device!")
                onResult(Result.success(Unit))
            }.onFailure { err ->
                onResult(Result.failure(err))
            }
        }
    }

    fun clearProLicense() {
        viewModelScope.launch {
            repository.settingsDataStore.clearProLicenseKey()
            _uiMessages.tryEmit("Pro license removed from this device.")
        }
    }

    fun isAnalyticsEnabled(): Boolean = analytics.isEnabled

    fun isAnalyticsMeasurementConfigured(): Boolean = analytics.hasMeasurementId

    fun trackScreen(screenName: String) {
        analytics.logScreenView(screenName)
    }

    fun requestOpenRecents() {
        _openRecentsTrigger.tryEmit(Unit)
    }

    fun onAppCheckedFromLauncher(viewingRecents: Boolean) {
        BroadcastNotificationHelper.clearPresentedNotifications(app)
        if (activeCall.value?.state != CallState.RINGING_INCOMING) {
            SipForegroundService.clearIncomingNotification(app)
        }
        MissedCallNotificationHelper.clearLauncherBadgeNotifications(
            context = app,
            resetInAppCounter = viewingRecents
        )
        if (viewingRecents) {
            viewModelScope.launch {
                repository.markDeviceMissedCallsAsRead()
            }
        }
    }

    fun onRecentsViewed() {
        MissedCallNotificationHelper.clearLauncherBadgeNotifications(
            context = app,
            resetInAppCounter = true
        )
        viewModelScope.launch {
            repository.markDeviceMissedCallsAsRead()
        }
    }

    private fun startAudioHealthWatchdog(callId: String) {
        if (audioHealthWatchdogJob?.isActive == true) return
        audioHealthWatchdogJob = viewModelScope.launch {
            while (true) {
                delay(15_000L)
                val current = sipEngine.activeCall.value
                if (current == null || current.isSimCall || current.callId != callId ||
                    (current.state != CallState.CONNECTED && current.state != CallState.ON_HOLD)
                ) {
                    break
                }
                audioRouteManager.ensureCommunicationAudioActive(expectedMuted = current.isMuted)
                sipEngine.setPreferredOutputDevice(audioRouteManager.preferredDevice.value)
            }
        }
    }

    private fun stopAudioHealthWatchdog() {
        audioHealthWatchdogJob?.cancel()
        audioHealthWatchdogJob = null
    }

    private fun updateForegroundServiceState(call: ActiveCallSession?) {
        val hasActiveSipCall = call != null && !call.isSimCall &&
            call.state != CallState.ENDED && call.state != CallState.IDLE
        val isSimRecording = call != null && call.isSimCall && call.isRecording &&
            call.state != CallState.ENDED && call.state != CallState.IDLE
        if (hasActiveSipCall || isSimRecording) {
            val active = call!!
            val title = "Call: ${active.remoteDisplayName}"
            val body = "${active.state.label} • ${active.accountName}"
            val key = "ACTIVE|$title|$body"
            if (lastForegroundServiceKey == key) return
            lastForegroundServiceKey = key
            SipForegroundService.startOrUpdate(
                context = app,
                title = title,
                body = body,
                isActiveCall = true
            )
            return
        }
        if (!settings.value.foregroundServiceEnabled) {
            if (lastForegroundServiceKey != null) {
                lastForegroundServiceKey = null
                SipForegroundService.stop(app)
            }
            return
        }
        val hasRegistered = accountStates.value.values.any { it.status == RegistrationStatus.REGISTERED }
        val hasEnabledWhileOnline = _isNetworkOnline.value && accounts.value.any { it.isEnabled }
        if (hasRegistered || hasEnabledWhileOnline) {
            val title = "Pi Phone Ready"
            val body = if (hasRegistered) {
                "SIP account registered for incoming calls"
            } else {
                "Listening for incoming SIP calls"
            }
            val key = "READY|$title|$body"
            if (lastForegroundServiceKey == key) return
            lastForegroundServiceKey = key
            SipForegroundService.startOrUpdate(
                context = app,
                title = title,
                body = body,
                isActiveCall = false
            )
        } else {
            if (lastForegroundServiceKey != null) {
                lastForegroundServiceKey = null
                SipForegroundService.stop(app)
            }
        }
    }

    private fun enrichSessionCallerName(
        session: ActiveCallSession,
        deviceContacts: List<DeviceContact>
    ): ActiveCallSession {
        val rawNumber = extractRawPhoneCandidate(session.remoteUri)
        val currentDisplay = session.remoteDisplayName.trim()
        val looksLikeNumber = currentDisplay.isBlank() ||
            currentDisplay == rawNumber ||
            currentDisplay.equals("Unknown", ignoreCase = true) ||
            currentDisplay.all { it.isDigit() || it in "+-() ." }
        if (!looksLikeNumber) return session
        val matched = resolveContactNameForNumber(session.remoteUri, deviceContacts)
        return if (!matched.isNullOrBlank()) {
            session.copy(remoteDisplayName = matched)
        } else {
            session
        }
    }

    private fun resolveContactNameForNumber(
        remoteUriOrNumber: String,
        deviceContacts: List<DeviceContact>
    ): String? {
        val clean = extractRawPhoneCandidate(remoteUriOrNumber)
        if (clean.isBlank()) return null
        val digits = clean.filter { it.isDigit() }
        val tail = if (digits.length >= 10) digits.takeLast(10) else digits
        if (tail.length >= 4) {
            deviceContacts.firstOrNull { contact ->
                contact.phoneNumbers.any { num ->
                    val d = num.filter { it.isDigit() }
                    d == digits || (tail.length >= 7 && d.endsWith(tail)) || (d.length >= 7 && digits.endsWith(d))
                }
            }?.displayName?.takeIf { it.isNotBlank() }?.let { return it }
        }

        if (ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return runCatching {
            val lookupUri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(clean))
            app.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.trim()?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }

    private fun extractRawPhoneCandidate(uriOrNum: String): String {
        return uriOrNum
            .removePrefix("tel:")
            .removePrefix("sip:")
            .removePrefix("sips:")
            .substringBefore("@")
            .substringBefore(";")
            .trim()
    }

    fun requestInAppUpdateFromNotification(directUrl: String? = null) {
        _pendingInAppUpdateUrl.value = directUrl?.trim()?.takeIf { it.isNotEmpty() }
        _pendingInAppUpdateTrigger.value = true
    }

    fun consumeInAppUpdateTrigger() {
        _pendingInAppUpdateTrigger.value = false
        _pendingInAppUpdateUrl.value = null
    }

    fun startInAppUpdate(url: String, versionName: String) {
        inAppUpdateManager.startUpdate(url, versionName)
    }

    fun installDownloadedUpdate() {
        inAppUpdateManager.installReadyUpdate()
    }

    fun onAppResumedForUpdate() {
        inAppUpdateManager.onAppResumed()
    }

    fun cancelInAppUpdate() {
        inAppUpdateManager.cancelDownload()
    }

    fun retryInAppUpdate() {
        inAppUpdateManager.retryLastUpdate()
    }

    override fun onCleared() {
        networkReregisterJob?.cancel()
        reregisterJob?.cancel()
        audioHealthWatchdogJob?.cancel()
        incomingRingtonePlayer.stop()
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        unregisterCallLogObserver()
        stopRecordingPlayback()
        super.onCleared()
    }

    private companion object {
        const val PORTAL_KEEPALIVE_INTERVAL_MS = 2 * 60 * 60 * 1000L // 2 hours
    }
}
