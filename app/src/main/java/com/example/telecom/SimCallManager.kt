package com.example.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.OutcomeReceiver
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.core.model.ActiveCallSession
import com.example.core.model.AudioRoute
import com.example.core.model.CallDirection
import com.example.core.model.CallOutcome
import com.example.core.model.CallState
import com.example.sip.CompletedCallRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class SimSlotOption(
    val handle: PhoneAccountHandle,
    val slotNumber: Int,
    val label: String,
    val subLabel: String = ""
)

internal data class ResolvedSimSub(
    val subscriptionId: Int,
    val simSlotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val iccId: String,
    val phoneNumber: String = ""
)

internal data class SimAccountResolutionInput(
    val handle: PhoneAccountHandle,
    val accountLabel: String,
    val apiSubscriptionId: Int?,
    val telephonyCarrierName: String = ""
)

/**
 * Coordinates cellular SIM calls through Android TelecomManager and SoftphoneInCallService
 * when MySoftphone is used as the device's Primary Phone App or offline SIM dialer.
 */
class SimCallManager(private val context: Context) {

    private val telecomManager = context.applicationContext.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
    private val subscriptionManager =
        context.applicationContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager

    private val _activeSimCall = MutableStateFlow<ActiveCallSession?>(null)
    val activeSimCall: StateFlow<ActiveCallSession?> = _activeSimCall.asStateFlow()

    private val _simAudioRoute = MutableStateFlow(AudioRoute.EARPIECE)
    val simAudioRoute: StateFlow<AudioRoute> = _simAudioRoute.asStateFlow()

    private val _simAvailableRoutes = MutableStateFlow(listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER))
    val simAvailableRoutes: StateFlow<List<AudioRoute>> = _simAvailableRoutes.asStateFlow()

    private val _completedSimCalls = MutableSharedFlow<CompletedCallRecord>(extraBufferCapacity = 8)
    val completedSimCalls: SharedFlow<CompletedCallRecord> = _completedSimCalls.asSharedFlow()

    private val lookupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val contactNameCache = ConcurrentHashMap<String, String>()

    private var inCallService: InCallService? = null
    private var currentTelecomCall: Call? = null
    private var currentCallId: String = ""
    private var currentConnectedAt: Long? = null
    private var currentDirection: CallDirection = CallDirection.OUTGOING
    private var currentIsMuted: Boolean = false
    private var currentIsRecording: Boolean = false
    private var currentRecordingPath: String? = null
    private var api34AvailableEndpoints: List<Any> = emptyList()
    private val endpointExecutor = Executors.newSingleThreadExecutor()

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            syncCallState(call)
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            syncCallState(call)
        }
    }

    fun attachInCallService(service: InCallService) {
        inCallService = service
    }

    fun detachInCallService(service: InCallService) {
        if (inCallService === service) {
            inCallService = null
        }
    }

    fun onTelecomCallAdded(call: Call) {
        currentTelecomCall?.unregisterCallback(callCallback)
        currentTelecomCall = call
        currentCallId = UUID.randomUUID().toString()
        currentConnectedAt = null
        currentIsMuted = false
        currentIsRecording = false
        currentRecordingPath = null
        currentDirection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (call.details?.callDirection) {
                Call.Details.DIRECTION_INCOMING -> CallDirection.INCOMING
                Call.Details.DIRECTION_OUTGOING -> CallDirection.OUTGOING
                else -> if (call.state == Call.STATE_RINGING) CallDirection.INCOMING else CallDirection.OUTGOING
            }
        } else {
            if (call.state == Call.STATE_RINGING) CallDirection.INCOMING else CallDirection.OUTGOING
        }
        call.registerCallback(callCallback)
        syncCallState(call)

        if (call.state == Call.STATE_RINGING) {
            val number = call.details?.handle?.schemeSpecificPart ?: "Incoming Call"
            val cached = contactNameCache[normalizeLookupKey(number)]
            val initialCaller = cached
                ?: call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
                ?: number
            SipForegroundService.notifyIncomingCall(context, initialCaller, "SIM")
        }
    }

    fun onTelecomCallRemoved(call: Call) {
        call.unregisterCallback(callCallback)
        if (currentTelecomCall === call) {
            val prev = _activeSimCall.value
            currentTelecomCall = null
            _activeSimCall.value = null
            if (prev != null) {
                val durationSec = prev.connectedTimeMs?.let {
                    ((System.currentTimeMillis() - it) / 1000L).toInt().coerceAtLeast(1)
                } ?: 0
                val outcome = when {
                    prev.connectedTimeMs != null -> CallOutcome.ANSWERED
                    prev.direction == CallDirection.INCOMING -> CallOutcome.MISSED
                    else -> CallOutcome.FAILED
                }
                SipForegroundService.clearIncomingNotification(context)
                _completedSimCalls.tryEmit(
                    CompletedCallRecord(
                        accountId = SIM_ACCOUNT_ID,
                        accountName = prev.accountName,
                        remoteUri = prev.remoteUri,
                        remoteDisplayName = prev.remoteDisplayName,
                        direction = prev.direction,
                        outcome = outcome,
                        isVideoCall = false,
                        timestampMs = prev.startTimeMs,
                        durationSec = durationSec,
                        recordingPath = prev.recordingPath ?: currentRecordingPath
                    )
                )
            } else {
                SipForegroundService.clearIncomingNotification(context)
            }
            currentIsRecording = false
            currentRecordingPath = null
            api34AvailableEndpoints = emptyList()
            _simAudioRoute.value = AudioRoute.EARPIECE
            _simAvailableRoutes.value = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
        }
    }

    fun onAudioStateChanged(audioState: CallAudioState) {
        currentIsMuted = audioState.isMuted
        @Suppress("DEPRECATION")
        _simAudioRoute.value = when (audioState.route) {
            CallAudioState.ROUTE_SPEAKER -> AudioRoute.SPEAKER
            CallAudioState.ROUTE_BLUETOOTH -> AudioRoute.BLUETOOTH
            CallAudioState.ROUTE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
            else -> AudioRoute.EARPIECE
        }
        @Suppress("DEPRECATION")
        val mask = audioState.supportedRouteMask
        val routes = buildList {
            add(AudioRoute.EARPIECE)
            if ((mask and CallAudioState.ROUTE_SPEAKER) != 0) add(AudioRoute.SPEAKER)
            if ((mask and CallAudioState.ROUTE_BLUETOOTH) != 0) add(AudioRoute.BLUETOOTH)
            if ((mask and CallAudioState.ROUTE_WIRED_HEADSET) != 0) add(AudioRoute.WIRED_HEADSET)
        }
        _simAvailableRoutes.value = routes
        _activeSimCall.value = _activeSimCall.value?.copy(
            isMuted = currentIsMuted,
            audioRoute = _simAudioRoute.value,
            isSpeakerOn = _simAudioRoute.value == AudioRoute.SPEAKER
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun onCallEndpointChanged(endpoint: CallEndpoint) {
        val mapped = mapEndpointTypeToRoute(endpoint.endpointType) ?: return
        _simAudioRoute.value = mapped
        _activeSimCall.value = _activeSimCall.value?.copy(
            isMuted = currentIsMuted,
            audioRoute = mapped,
            isSpeakerOn = mapped == AudioRoute.SPEAKER
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun onAvailableCallEndpointsChanged(endpoints: List<CallEndpoint>) {
        api34AvailableEndpoints = endpoints
        val routes = buildList {
            endpoints.forEach { endpoint ->
                mapEndpointTypeToRoute(endpoint.endpointType)?.let { route ->
                    if (!contains(route)) add(route)
                }
            }
        }.ifEmpty { listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER) }
        _simAvailableRoutes.value = routes
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun mapEndpointTypeToRoute(endpointType: Int): AudioRoute? = when (endpointType) {
        CallEndpoint.TYPE_SPEAKER -> AudioRoute.SPEAKER
        CallEndpoint.TYPE_BLUETOOTH -> AudioRoute.BLUETOOTH
        CallEndpoint.TYPE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
        CallEndpoint.TYPE_EARPIECE -> AudioRoute.EARPIECE
        else -> null
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun requestApi34EndpointChange(service: InCallService, route: AudioRoute): Boolean {
        val targetType = when (route) {
            AudioRoute.SPEAKER -> CallEndpoint.TYPE_SPEAKER
            AudioRoute.BLUETOOTH -> CallEndpoint.TYPE_BLUETOOTH
            AudioRoute.WIRED_HEADSET -> CallEndpoint.TYPE_WIRED_HEADSET
            AudioRoute.EARPIECE -> CallEndpoint.TYPE_EARPIECE
        }
        val endpoint = api34AvailableEndpoints
            .filterIsInstance<CallEndpoint>()
            .firstOrNull { it.endpointType == targetType }
            ?: return false

        service.requestCallEndpointChange(
            endpoint,
            endpointExecutor,
            object : OutcomeReceiver<Void, CallEndpointException> {
                override fun onResult(result: Void?) {
                    _simAudioRoute.value = route
                    _activeSimCall.value = _activeSimCall.value?.copy(
                        audioRoute = route,
                        isSpeakerOn = route == AudioRoute.SPEAKER
                    )
                }

                override fun onError(error: CallEndpointException) {
                    // Fallback ignored; Telecom callback keeps authoritative state
                }
            }
        )
        return true
    }

    @SuppressLint("MissingPermission")
    fun getSimSlots(): List<SimSlotOption> {
        return runCatching {
            val telephonyManager =
                context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            val subs = runCatching {
                @Suppress("DEPRECATION")
                subscriptionManager?.activeSubscriptionInfoList.orEmpty()
            }.getOrDefault(emptyList())
                .sortedBy { it.simSlotIndex }
                .map { sub ->
                    @Suppress("DEPRECATION")
                    val phoneNumber = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            subscriptionManager?.getPhoneNumber(sub.subscriptionId).orEmpty()
                        } else {
                            sub.number.orEmpty()
                        }
                    }.getOrDefault("").trim()
                    ResolvedSimSub(
                        subscriptionId = sub.subscriptionId,
                        simSlotIndex = sub.simSlotIndex,
                        displayName = sub.displayName?.toString()?.trim().orEmpty(),
                        carrierName = sub.carrierName?.toString()?.trim().orEmpty(),
                        iccId = sub.iccId?.trim().orEmpty(),
                        phoneNumber = phoneNumber
                    )
                }

            val allAccounts = telecomManager.callCapablePhoneAccounts
                .filter { !it.id.contains("mysoftphone", ignoreCase = true) }

            val simAccounts = allAccounts.filter { handle ->
                runCatching {
                    telecomManager.getPhoneAccount(handle)
                        ?.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) == true
                }.getOrDefault(false)
            }.ifEmpty { allAccounts }

            val inputs = simAccounts.map { handle ->
                val phoneAccount = runCatching { telecomManager.getPhoneAccount(handle) }.getOrNull()
                val apiSubId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { telephonyManager?.getSubscriptionId(handle) }.getOrNull()
                        ?.takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
                } else {
                    null
                }
                val telephonyCarrier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && apiSubId != null) {
                    runCatching {
                        val tmSub = telephonyManager?.createForSubscriptionId(apiSubId)
                        tmSub?.simOperatorName?.trim()?.takeIf { it.isNotBlank() }
                            ?: tmSub?.networkOperatorName?.trim()?.takeIf { it.isNotBlank() }
                    }.getOrNull().orEmpty()
                } else {
                    ""
                }
                SimAccountResolutionInput(
                    handle = handle,
                    accountLabel = phoneAccount?.label?.toString()?.trim().orEmpty(),
                    apiSubscriptionId = apiSubId,
                    telephonyCarrierName = telephonyCarrier
                )
            }

            resolveSimSlotOptions(inputs, subs)
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun placeSimCall(number: String, simHandle: PhoneAccountHandle? = null): Result<Unit> {
        val clean = number.trim().removePrefix("sip:").substringBefore("@")
        if (clean.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a valid phone number for SIM call."))
        }
        val uri = Uri.fromParts("tel", clean, null)
        return runCatching {
            val extras = Bundle().apply {
                if (simHandle != null) {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, simHandle)
                }
            }
            telecomManager.placeCall(uri, extras)
        }.recoverCatching {
            if (simHandle != null) {
                telecomManager.placeCall(uri, Bundle())
            } else {
                throw it
            }
        }.recoverCatching {
            val dialIntent = Intent(Intent.ACTION_CALL, uri).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                if (simHandle != null) {
                    putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, simHandle)
                }
            }
            context.startActivity(dialIntent)
        }
    }

    fun answerSimCall() {
        currentTelecomCall?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    fun rejectSimCall() {
        currentTelecomCall?.reject(false, null)
    }

    fun endSimCall() {
        currentTelecomCall?.disconnect()
    }

    fun toggleSimMute() {
        val next = !currentIsMuted
        inCallService?.setMuted(next)
        currentIsMuted = next
        _activeSimCall.value = _activeSimCall.value?.copy(isMuted = next)
    }

    fun toggleSimHold() {
        val call = currentTelecomCall ?: return
        if (call.state == Call.STATE_HOLDING) {
            call.unhold()
        } else {
            call.hold()
        }
    }

    fun toggleSimSpeaker() {
        val nextRoute = if (_simAudioRoute.value == AudioRoute.SPEAKER) {
            val routes = _simAvailableRoutes.value
            when {
                routes.contains(AudioRoute.BLUETOOTH) -> AudioRoute.BLUETOOTH
                routes.contains(AudioRoute.WIRED_HEADSET) -> AudioRoute.WIRED_HEADSET
                else -> AudioRoute.EARPIECE
            }
        } else {
            AudioRoute.SPEAKER
        }
        selectSimAudioRoute(nextRoute)
    }

    fun selectSimAudioRoute(route: AudioRoute) {
        val service = inCallService ?: return
        val requestedModern = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { requestApi34EndpointChange(service, route) }.getOrDefault(false)
        } else {
            false
        }
        if (!requestedModern) {
            @Suppress("DEPRECATION")
            val mask = when (route) {
                AudioRoute.SPEAKER -> CallAudioState.ROUTE_SPEAKER
                AudioRoute.BLUETOOTH -> CallAudioState.ROUTE_BLUETOOTH
                AudioRoute.WIRED_HEADSET -> CallAudioState.ROUTE_WIRED_HEADSET
                AudioRoute.EARPIECE -> {
                    val routes = _simAvailableRoutes.value
                    if (routes.contains(AudioRoute.WIRED_HEADSET)) {
                        CallAudioState.ROUTE_WIRED_OR_EARPIECE
                    } else {
                        CallAudioState.ROUTE_EARPIECE
                    }
                }
            }
            @Suppress("DEPRECATION")
            service.setAudioRoute(mask)
        }
        _simAudioRoute.value = route
        _activeSimCall.value = _activeSimCall.value?.copy(
            audioRoute = route,
            isSpeakerOn = route == AudioRoute.SPEAKER
        )
    }

    fun sendSimDtmf(digit: Char) {
        val call = currentTelecomCall ?: return
        call.playDtmfTone(digit)
        call.stopDtmfTone()
    }

    fun setSimRecordingState(isRecording: Boolean, recordingPath: String?) {
        currentIsRecording = isRecording
        if (recordingPath != null) {
            currentRecordingPath = recordingPath
        }
        _activeSimCall.value = _activeSimCall.value?.copy(
            isRecording = isRecording,
            recordingPath = recordingPath ?: _activeSimCall.value?.recordingPath
        )
    }

    private fun syncCallState(call: Call) {
        val mappedState = when (call.state) {
            Call.STATE_NEW, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT ->
                CallState.DIALING
            Call.STATE_RINGING -> CallState.RINGING_INCOMING
            Call.STATE_ACTIVE -> {
                if (currentConnectedAt == null) currentConnectedAt = System.currentTimeMillis()
                CallState.CONNECTED
            }
            Call.STATE_HOLDING -> CallState.ON_HOLD
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> CallState.ENDED
            else -> CallState.DIALING
        }

        val number = call.details?.handle?.schemeSpecificPart ?: "Unknown"
        val lookupKey = normalizeLookupKey(number)
        val cachedName = contactNameCache[lookupKey]
        val telecomDisplayName = call.details?.callerDisplayName?.takeIf {
            it.isNotBlank() && !it.equals(number, ignoreCase = true)
        }
        val displayName = cachedName ?: telecomDisplayName ?: number
        val simLabel = runCatching {
            val handle = call.details?.accountHandle
            val matching = getSimSlots().firstOrNull { it.handle == handle }
            matching?.label ?: handle?.let { telecomManager.getPhoneAccount(it)?.label?.toString() }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "SIM"

        val callIdSnapshot = currentCallId
        _activeSimCall.value = ActiveCallSession(
            callId = callIdSnapshot,
            sipCallId = callIdSnapshot,
            accountId = SIM_ACCOUNT_ID,
            accountName = simLabel,
            remoteUri = "tel:$number",
            remoteDisplayName = displayName,
            isVideoCall = false,
            isSimCall = true,
            direction = currentDirection,
            state = mappedState,
            connectedTimeMs = currentConnectedAt,
            isMuted = currentIsMuted,
            isSpeakerOn = _simAudioRoute.value == AudioRoute.SPEAKER,
            isRecording = currentIsRecording,
            recordingPath = currentRecordingPath,
            audioRoute = _simAudioRoute.value,
            negotiatedCodec = "Cellular SIM",
            statusMessage = mappedState.label
        )

        if (mappedState != CallState.RINGING_INCOMING) {
            SipForegroundService.clearIncomingNotification(context)
        }

        if (cachedName == null && number.isNotBlank() && number != "Unknown") {
            val isRinging = mappedState == CallState.RINGING_INCOMING
            lookupScope.launch {
                val resolved = queryContactName(number)
                if (!resolved.isNullOrBlank()) {
                    contactNameCache[lookupKey] = resolved
                    val active = _activeSimCall.value
                    if (active != null && active.callId == callIdSnapshot && active.remoteDisplayName != resolved) {
                        _activeSimCall.value = active.copy(remoteDisplayName = resolved)
                        if (isRinging) {
                            SipForegroundService.notifyIncomingCall(context, resolved, simLabel)
                        }
                    }
                }
            }
        }
    }

    private fun normalizeLookupKey(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length >= 10) digits.takeLast(10) else raw.trim()
    }

    private fun queryContactName(rawNumber: String): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val clean = rawNumber.trim()
        if (clean.isBlank()) return null

        // 1. Primary fast lookup via Android PhoneLookup (handles country code formatting automatically)
        runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(clean))
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)?.trim()
                    if (!name.isNullOrBlank()) return name
                }
            }
        }

        // 2. Fallback: match last 10/8 digits across CommonDataKinds.Phone
        val targetDigits = clean.filter { it.isDigit() }
        val tail = when {
            targetDigits.length >= 10 -> targetDigits.takeLast(10)
            targetDigits.length >= 7 -> targetDigits
            else -> return null
        }
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim() else null
                    val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    val numDigits = num.filter { it.isDigit() }
                    if (!name.isNullOrBlank() && numDigits.endsWith(tail)) {
                        return name
                    }
                }
            }
        }
        return null
    }

    companion object {
        const val SIM_ACCOUNT_ID = -100L

        fun isDefaultDialer(context: Context): Boolean {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleMgr = context.getSystemService(android.app.role.RoleManager::class.java)
                roleMgr?.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER) == true ||
                    telecom.defaultDialerPackage == context.packageName
            } else {
                telecom.defaultDialerPackage == context.packageName
            }
        }

        internal fun resolveSimSlotOptions(
            accounts: List<SimAccountResolutionInput>,
            subscriptions: List<ResolvedSimSub>
        ): List<SimSlotOption> {
            val sortedSubs = subscriptions.sortedBy { it.simSlotIndex }
            val usedSubIds = mutableSetOf<Int>()
            val genericSimRegex = Regex("^sim\\s*\\d+$", RegexOption.IGNORE_CASE)

            return accounts.mapIndexed { index, input ->
                val availableSubs = sortedSubs.filter { it.subscriptionId !in usedSubIds }
                val handleId = input.handle.id.trim()

                val matchingSub =
                    input.apiSubscriptionId?.let { apiSubId ->
                        availableSubs.firstOrNull { it.subscriptionId == apiSubId }
                    }
                    ?: availableSubs.firstOrNull { sub ->
                        sub.iccId.length >= 6 && handleId.contains(sub.iccId, ignoreCase = true)
                    }
                    ?: availableSubs.firstOrNull { sub ->
                        val subIdStr = sub.subscriptionId.toString()
                        handleId == subIdStr ||
                            Regex("(^|\\D)${Regex.escape(subIdStr)}(\\D|$)").containsMatchIn(handleId)
                    }
                    ?: input.accountLabel.takeIf { it.isNotBlank() }?.let { label ->
                        availableSubs.firstOrNull { sub ->
                            sub.displayName.equals(label, ignoreCase = true) ||
                                sub.carrierName.equals(label, ignoreCase = true)
                        }
                    }
                    ?: availableSubs.firstOrNull()

                if (matchingSub != null) {
                    usedSubIds.add(matchingSub.subscriptionId)
                }

                val slotNum = matchingSub?.simSlotIndex?.takeIf { it >= 0 }?.plus(1)
                    ?: (index + 1)

                val candidates = listOf(
                    matchingSub?.displayName.orEmpty(),
                    matchingSub?.carrierName.orEmpty(),
                    input.telephonyCarrierName,
                    input.accountLabel
                ).map { it.trim() }.filter { it.isNotBlank() }

                val carrierLabel = candidates.firstOrNull { !genericSimRegex.matches(it) }
                    ?: candidates.firstOrNull()
                    ?: "Carrier"

                val phoneNum = matchingSub?.phoneNumber.orEmpty().trim()
                val subText = if (phoneNum.isNotBlank() && !phoneNum.equals(carrierLabel, ignoreCase = true)) {
                    "$carrierLabel • $phoneNum"
                } else {
                    carrierLabel
                }

                SimSlotOption(
                    handle = input.handle,
                    slotNumber = slotNum,
                    label = "SIM $slotNum",
                    subLabel = subText
                )
            }.sortedBy { it.slotNumber }
        }
    }
}
