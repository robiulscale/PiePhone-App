package com.example.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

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
    val portalUrl: String = "https://amarip.net",
    val balanceCheckerVisible: Boolean = true,
    val developerSectionVisible: Boolean = true,
    val developerSectionTitle: String = "Developer",
    val useCustomSocialLinks: Boolean = false,
    val updatedByUid: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BroadcastNotice(
    @DocumentId val id: String = "",
    val title: String = "",
    val body: String = "",
    val actionUrl: String = "",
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
