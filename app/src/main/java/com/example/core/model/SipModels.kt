package com.example.core.model

enum class SipTransport(val label: String, val defaultPort: Int) {
    UDP("UDP", 5060),
    TCP("TCP", 5060),
    TLS("TLS", 5061)
}

enum class RegistrationStatus(val label: String) {
    OFFLINE("Offline"),
    REGISTERING("Registering"),
    REGISTERED("Registered"),
    FAILED("Failed")
}

enum class CallDirection {
    INCOMING,
    OUTGOING
}

enum class CallOutcome {
    ANSWERED,
    MISSED,
    DECLINED,
    FAILED
}

enum class CallState(val label: String) {
    IDLE("Idle"),
    DIALING("Dialing…"),
    RINGING_OUTGOING("Ringing…"),
    RINGING_INCOMING("Incoming Call"),
    CONNECTED("Connected"),
    ON_HOLD("On Hold"),
    TRANSFERRING("Transferring…"),
    ENDED("Call Ended")
}

enum class AudioRoute(val label: String) {
    EARPIECE("Earpiece"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth"),
    WIRED_HEADSET("Headset")
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

enum class VoiceChangerPreset(
    val label: String,
    val subtitle: String,
    val pitchFactor: Float
) {
    NORMAL("Normal", "Natural voice", 1.0f),
    GIRL("Girl (Meye)", "Sweet young female voice", 1.68f),
    FEMALE("Female", "Smooth natural woman voice", 1.46f),
    DEEP("Deep Man", "Lower warm baritone", 0.78f),
    CHILD("Kid", "Playful child pitch", 1.92f),
    GIANT("Giant", "Heavy deep bass voice", 0.62f),
    ROBOT("Robot", "Metallic vocoder effect", 1.0f)
}

data class SipAccount(
    val id: Long = 0L,
    val accountName: String,
    val displayName: String,
    val username: String,
    val authUsername: String,
    val domain: String,
    val port: Int = 5060,
    val transport: SipTransport = SipTransport.UDP,
    val outboundProxy: String = "",
    val registrationExpirySec: Int = 300,
    val stunServer: String = "stun.l.google.com:19302",
    val turnServer: String = "",
    val turnUsername: String = "",
    val audioCodecs: List<String> = listOf("PCMU", "PCMA", "Opus"),
    val videoCodecs: List<String> = listOf("VP8", "H264"),
    val balanceApiUrl: String = "",
    val balanceCurrency: String = "BDT",
    val isEnabled: Boolean = true,
    val isDefaultOutgoing: Boolean = false,
    val hasPassword: Boolean = false,
    val hasTurnCredential: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val aorUri: String
        get() = "sip:$username@$domain"

    val effectiveAuthUsername: String
        get() = authUsername.ifBlank { username }
}

data class AccountRuntimeState(
    val accountId: Long,
    val status: RegistrationStatus = RegistrationStatus.OFFLINE,
    val statusDetail: String = "Not registered",
    val publicEndpoint: String? = null,
    val accountBalance: String? = null,
    val balanceUpdatedAtMs: Long? = null,
    val lastUpdatedMs: Long = System.currentTimeMillis()
)

data class ActiveCallSession(
    val callId: String,
    val sipCallId: String,
    val accountId: Long,
    val accountName: String,
    val remoteUri: String,
    val remoteDisplayName: String,
    val isVideoCall: Boolean,
    val isSimCall: Boolean = false,
    val direction: CallDirection,
    val state: CallState,
    val startTimeMs: Long = System.currentTimeMillis(),
    val connectedTimeMs: Long? = null,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isVideoMuted: Boolean = false,
    val isFrontCamera: Boolean = true,
    val isRecording: Boolean = false,
    val recordingPath: String? = null,
    val audioRoute: AudioRoute = AudioRoute.EARPIECE,
    val voicePreset: VoiceChangerPreset = VoiceChangerPreset.NORMAL,
    val negotiatedCodec: String = "PCMU/8000",
    val statusMessage: String = ""
)

data class CallHistoryItem(
    val id: Long = 0L,
    val accountId: Long,
    val accountName: String,
    val remoteNumberOrUri: String,
    val remoteDisplayName: String,
    val direction: CallDirection,
    val outcome: CallOutcome,
    val isVideoCall: Boolean,
    val timestampMs: Long,
    val durationSec: Int
)

data class DeviceContact(
    val id: String,
    val displayName: String,
    val phoneNumbers: List<String>,
    val isFavorite: Boolean = false
)

data class RecordingItem(
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val createdAtMs: Long
)

data class SipDiagnosticLog(
    val id: Long,
    val timestampMs: Long,
    val direction: String,
    val accountName: String,
    val summary: String,
    val rawMessageRedacted: String
)

data class SoftphoneSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val echoCancellation: Boolean = true,
    val noiseSuppression: Boolean = true,
    val defaultSpeakerForVideo: Boolean = true,
    val preferredAudioCodec: String = "PCMU",
    val preferredVideoCodec: String = "VP8",
    val defaultStunServer: String = "stun.l.google.com:19302",
    val keepAliveIntervalSec: Int = 30,
    val localSipPort: Int = 5060,
    val recordingEnabled: Boolean = true,
    val recordingConsentAccepted: Boolean = false,
    val foregroundServiceEnabled: Boolean = true,
    val pushGatewayUrl: String = "",
    val pushDeviceToken: String = "",
    val redactSensitiveLogs: Boolean = true
)

/**
 * Removes visual separators (spaces, hyphens, dashes, parentheses) from numeric phone numbers
 * so values like "017-540-86293" or "+880 1744-426324" render continuously without breaks.
 * Leaves text labels (e.g. "Private Number") and SIP URIs untouched.
 */
fun stripPhoneFormatting(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val looksLikePhone = trimmed.any { it.isDigit() } &&
        trimmed.all { it.isDigit() || it in "+*#,;-.–—() \t\u00A0\u200B\u2010\u2011\u2012\u2013\u2014\u2212" }
    if (!looksLikePhone) return trimmed
    return trimmed.replace(Regex("[\\s\\u00A0\\u200B\\-\\u2010\\u2011\\u2012\\u2013\\u2014\\u2212()]+"), "")
}
