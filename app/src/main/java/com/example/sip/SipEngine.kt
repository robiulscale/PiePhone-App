package com.example.sip

import android.media.AudioDeviceInfo
import com.example.core.model.AccountRuntimeState
import com.example.core.model.ActiveCallSession
import com.example.core.model.CallDirection
import com.example.core.model.CallOutcome
import com.example.core.model.SipAccount
import com.example.core.model.SipDiagnosticLog
import com.example.core.model.SoftphoneSettings
import com.example.core.model.VoiceChangerPreset
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

data class CompletedCallRecord(
    val accountId: Long,
    val accountName: String,
    val remoteUri: String,
    val remoteDisplayName: String,
    val direction: CallDirection,
    val outcome: CallOutcome,
    val isVideoCall: Boolean,
    val timestampMs: Long,
    val durationSec: Int,
    val recordingPath: String? = null
)

data class IncomingSipMessage(
    val accountId: Long,
    val accountName: String,
    val senderUri: String,
    val senderDisplayName: String,
    val body: String,
    val timestampMs: Long
)

/**
 * Clean abstraction separating Compose UI & ViewModel from the underlying SIP engine
 * (currently KotlinSipEngine using real RFC 3261/SDP/STUN/RTP sockets; can also wrap PJSUA2 JNI).
 */
interface SipEngine {
    val accountStates: StateFlow<Map<Long, AccountRuntimeState>>
    val activeCall: StateFlow<ActiveCallSession?>
    val heldCalls: StateFlow<List<ActiveCallSession>>
    val diagnosticLogs: StateFlow<List<SipDiagnosticLog>>
    val completedCalls: SharedFlow<CompletedCallRecord>
    val incomingMessages: SharedFlow<IncomingSipMessage>
    val micRecoveryRequests: SharedFlow<Unit>

    fun updateSettings(settings: SoftphoneSettings)
    fun setPreferredOutputDevice(device: AudioDeviceInfo?)
    suspend fun registerAccount(account: SipAccount, password: String)
    suspend fun unregisterAccount(accountId: Long)
    suspend fun placeCall(account: SipAccount, password: String, target: String, isVideo: Boolean): Result<String>
    suspend fun sendSipMessage(account: SipAccount, password: String, target: String, text: String): Result<Unit>
    suspend fun answerCall(callId: String, isVideo: Boolean)
    suspend fun rejectCall(callId: String)
    suspend fun endCall(callId: String)
    suspend fun setHold(callId: String, hold: Boolean)
    suspend fun sendDtmf(callId: String, digit: Char)
    suspend fun blindTransfer(callId: String, targetUri: String): Result<Unit>
    suspend fun attendedTransfer(callId: String, targetCallId: String): Result<Unit>
    fun toggleMute(callId: String, muted: Boolean)
    fun setVoicePreset(callId: String, preset: VoiceChangerPreset)
    fun toggleVideoMute(callId: String, muted: Boolean)
    fun toggleCameraFacing(callId: String)
    fun startRecording(callId: String, outputFile: File): Result<Unit>
    fun stopRecording(callId: String)
    fun updateAccountBalance(accountId: Long, balanceText: String)
    fun clearDiagnostics()
    fun shutdown()
}
