package com.example.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ProFeature(val displayName: String) {
    FULL_APP("Pi Phone Pro Access"),
    SIP_CALLS("SIP VoIP Calling & Accounts"),
    VIDEO_CALLS("SIP Video Calling"),
    CALL_RECORDING("Call Recording & Playback"),
    BALANCE_PORTAL("Balance Web Portal")
}

@Keep
@IgnoreExtraProperties
data class RemoteAppConfig(
    @DocumentId val id: String = "",
    val latestVersionCode: Long = 1L,
    val latestVersionName: String = "1.0",
    val forceUpdate: Boolean = false,
    val updateTitle: String = "",
    val updateMessage: String = "",
    val updateUrl: String = "",
    val announcementEnabled: Boolean = false,
    val announcementTitle: String = "",
    val announcementBody: String = "",
    val announcementUrl: String = "",
    val announcementActionLabel: String = "",
    val maintenanceEnabled: Boolean = false,
    val maintenanceMessage: String = "",
    val portalUrl: String = "",
    val balanceCheckerVisible: Boolean = true,
    val voiceChangerVisible: Boolean = true,
    val developerSectionVisible: Boolean = true,
    val developerSectionTitle: String = "Developer",
    val useCustomSocialLinks: Boolean = false,
    val paidModeEnabled: Boolean = false,
    val paidLockFullApp: Boolean = false,
    val paidLockSipCalls: Boolean = false,
    val paidLockVideoCalls: Boolean = true,
    val paidLockRecording: Boolean = true,
    val paidLockBalancePortal: Boolean = false,
    val paidTitle: String = DEFAULT_PAID_TITLE,
    val paidMessage: String = DEFAULT_PAID_MESSAGE,
    val paidPriceLabel: String = "",
    val paidContactUrl: String = "",
    val updatedByUid: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        const val DEFAULT_PAID_TITLE = "Pi Phone Pro"
        const val DEFAULT_PAID_MESSAGE =
            "Paid mode is active. Enter your Pro license key or contact the administrator to unlock this feature."
    }
}

fun RemoteAppConfig?.isFeatureLocked(
    feature: ProFeature,
    hasProAccess: Boolean
): Boolean {
    if (this == null || !paidModeEnabled || hasProAccess) return false
    if (paidLockFullApp) return true
    return when (feature) {
        ProFeature.FULL_APP -> paidLockFullApp
        ProFeature.SIP_CALLS -> paidLockSipCalls
        ProFeature.VIDEO_CALLS -> paidLockVideoCalls
        ProFeature.CALL_RECORDING -> paidLockRecording
        ProFeature.BALANCE_PORTAL -> paidLockBalancePortal
    }
}

@Keep
@IgnoreExtraProperties
data class ProLicense(
    @DocumentId val id: String = "",
    val label: String = "",
    val active: Boolean = true,
    val boundDeviceId: String = "",
    val authorUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val claimedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BroadcastNotice(
    @DocumentId val id: String = "",
    val title: String = "",
    val body: String = "",
    val actionUrl: String = "",
    val actionLabel: String = "Open",
    val priority: String = "normal",
    val published: Boolean = true,
    val authorUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SocialLinkItem(
    @DocumentId val id: String = "",
    val title: String = "",
    val url: String = "",
    val platform: String = "custom",
    val enabled: Boolean = true,
    val sortOrder: Long = 0L,
    val authorUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppUpdateRelease(
    @DocumentId val id: String = "",
    val versionCode: Long = 1L,
    val versionName: String = "1.0",
    val forceUpdate: Boolean = false,
    val title: String = "",
    val message: String = "",
    val downloadUrl: String = "",
    val active: Boolean = true,
    val authorUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface RemoteUiState<out T> {
    data object Loading : RemoteUiState<Nothing>
    data class Success<T>(val data: T) : RemoteUiState<T>
    data class Error(val message: String) : RemoteUiState<Nothing>
}
