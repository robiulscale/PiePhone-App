package com.example.remote

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AdminPanelViewModel(
    private val repository: RemoteControlRepository,
    private val currentUserId: String
) : ViewModel() {

    val configState: StateFlow<RemoteUiState<RemoteAppConfig?>> = repository.observeGlobalConfig()
        .map<RemoteAppConfig?, RemoteUiState<RemoteAppConfig?>> { RemoteUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing global config", rootError)
            emit(RemoteUiState.Error(rootError.message ?: "Failed to load configuration"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = RemoteUiState.Loading
        )

    val noticesState: StateFlow<RemoteUiState<List<BroadcastNotice>>> = repository.observeAllNoticesForAdmin()
        .map<List<BroadcastNotice>, RemoteUiState<List<BroadcastNotice>>> { RemoteUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing admin notices", rootError)
            emit(RemoteUiState.Error(rootError.message ?: "Failed to load notices"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = RemoteUiState.Loading
        )

    val socialLinksState: StateFlow<RemoteUiState<List<SocialLinkItem>>> = repository.observeAllSocialLinksForAdmin()
        .map<List<SocialLinkItem>, RemoteUiState<List<SocialLinkItem>>> { RemoteUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing social links", rootError)
            emit(RemoteUiState.Error(rootError.message ?: "Failed to load social links"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = RemoteUiState.Loading
        )

    val updateReleasesState: StateFlow<RemoteUiState<List<AppUpdateRelease>>> =
        repository.observeAllUpdateReleasesForAdmin()
            .map<List<AppUpdateRelease>, RemoteUiState<List<AppUpdateRelease>>> { RemoteUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing app updates", rootError)
                emit(RemoteUiState.Error(rootError.message ?: "Failed to load update history"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = RemoteUiState.Loading
            )

    val licensesState: StateFlow<RemoteUiState<List<ProLicense>>> =
        repository.observeAllLicensesForAdmin()
            .map<List<ProLicense>, RemoteUiState<List<ProLicense>>> { RemoteUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing pro licenses", rootError)
                emit(RemoteUiState.Error(rootError.message ?: "Failed to load Pro licenses"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = RemoteUiState.Loading
            )

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun publishNotice(
        title: String,
        body: String,
        actionUrl: String,
        actionLabel: String = "Open",
        urgent: Boolean,
        onPublished: () -> Unit
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.publishNotice(title, body, actionUrl, actionLabel, urgent)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Notification pushed to all Pi Phone devices."
                onPublished()
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to publish notification."
            }
        }
    }

    fun updateNotice(
        noticeId: String,
        title: String,
        body: String,
        actionUrl: String,
        actionLabel: String = "Open",
        urgent: Boolean,
        onUpdated: () -> Unit
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.updateNotice(noticeId, title, body, actionUrl, actionLabel, urgent)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Notice updated across all devices."
                onUpdated()
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to update notice."
            }
        }
    }

    fun toggleNoticePublished(notice: BroadcastNotice) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            val result = repository.setNoticePublished(notice.id, !notice.published)
            result.onSuccess {
                _statusMessage.value = if (!notice.published) "Notice activated." else "Notice paused."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to update notice."
            }
        }
    }

    fun deleteNotice(noticeId: String) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            val result = repository.deleteNotice(noticeId)
            result.onSuccess {
                _statusMessage.value = "Notice deleted."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to delete notice."
            }
        }
    }

    fun saveConfig(
        latestVersionCode: Long,
        latestVersionName: String,
        forceUpdate: Boolean,
        updateTitle: String,
        updateMessage: String,
        updateUrl: String,
        announcementEnabled: Boolean,
        announcementTitle: String,
        announcementBody: String,
        announcementUrl: String,
        announcementActionLabel: String,
        maintenanceEnabled: Boolean,
        maintenanceMessage: String,
        portalUrl: String,
        balanceCheckerVisible: Boolean,
        voiceChangerVisible: Boolean = true,
        developerSectionVisible: Boolean,
        developerSectionTitle: String,
        useCustomSocialLinks: Boolean,
        paidModeEnabled: Boolean = false,
        paidLockFullApp: Boolean = false,
        paidLockSipCalls: Boolean = false,
        paidLockVideoCalls: Boolean = true,
        paidLockRecording: Boolean = true,
        paidLockBalancePortal: Boolean = false,
        paidTitle: String = RemoteAppConfig.DEFAULT_PAID_TITLE,
        paidMessage: String = RemoteAppConfig.DEFAULT_PAID_MESSAGE,
        paidPriceLabel: String = "",
        paidContactUrl: String = ""
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.saveGlobalConfig(
                latestVersionCode = latestVersionCode,
                latestVersionName = latestVersionName,
                forceUpdate = forceUpdate,
                updateTitle = updateTitle,
                updateMessage = updateMessage,
                updateUrl = updateUrl,
                announcementEnabled = announcementEnabled,
                announcementTitle = announcementTitle,
                announcementBody = announcementBody,
                announcementUrl = announcementUrl,
                announcementActionLabel = announcementActionLabel,
                maintenanceEnabled = maintenanceEnabled,
                maintenanceMessage = maintenanceMessage,
                portalUrl = portalUrl,
                balanceCheckerVisible = balanceCheckerVisible,
                voiceChangerVisible = voiceChangerVisible,
                developerSectionVisible = developerSectionVisible,
                developerSectionTitle = developerSectionTitle,
                useCustomSocialLinks = useCustomSocialLinks,
                paidModeEnabled = paidModeEnabled,
                paidLockFullApp = paidLockFullApp,
                paidLockSipCalls = paidLockSipCalls,
                paidLockVideoCalls = paidLockVideoCalls,
                paidLockRecording = paidLockRecording,
                paidLockBalancePortal = paidLockBalancePortal,
                paidTitle = paidTitle,
                paidMessage = paidMessage,
                paidPriceLabel = paidPriceLabel,
                paidContactUrl = paidContactUrl
            )
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "All remote settings pushed to every phone."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Failed to save remote configuration."
            }
        }
    }

    fun savePaidSettings(
        paidModeEnabled: Boolean,
        paidLockFullApp: Boolean,
        paidLockSipCalls: Boolean,
        paidLockVideoCalls: Boolean,
        paidLockRecording: Boolean,
        paidLockBalancePortal: Boolean,
        paidTitle: String,
        paidMessage: String,
        paidPriceLabel: String,
        paidContactUrl: String
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val current = (configState.value as? RemoteUiState.Success)?.data ?: RemoteAppConfig()
            val updated = current.copy(
                paidModeEnabled = paidModeEnabled,
                paidLockFullApp = paidLockFullApp,
                paidLockSipCalls = paidLockSipCalls,
                paidLockVideoCalls = paidLockVideoCalls,
                paidLockRecording = paidLockRecording,
                paidLockBalancePortal = paidLockBalancePortal,
                paidTitle = paidTitle.trim().ifBlank { RemoteAppConfig.DEFAULT_PAID_TITLE },
                paidMessage = paidMessage.trim().ifBlank { RemoteAppConfig.DEFAULT_PAID_MESSAGE },
                paidPriceLabel = paidPriceLabel.trim(),
                paidContactUrl = paidContactUrl.trim()
            )
            val result = repository.saveGlobalConfigModel(updated)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = if (paidModeEnabled) {
                    "Paid Mode ENABLED across all phones."
                } else {
                    "Paid Mode OFF — all features are now free."
                }
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Failed to save Paid Mode settings."
            }
        }
    }

    fun setVoiceChangerVisible(enabled: Boolean) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val current = (configState.value as? RemoteUiState.Success)?.data ?: RemoteAppConfig()
            val updated = current.copy(voiceChangerVisible = enabled)
            val result = repository.saveGlobalConfigModel(updated)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = if (enabled) {
                    "In-Call Voice Changer ON across all phones."
                } else {
                    "In-Call Voice Changer OFF — hidden on all phones."
                }
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Failed to update Voice Changer setting."
            }
        }
    }

    fun saveNoticeAndMaintenanceSettings(
        announcementEnabled: Boolean,
        announcementTitle: String,
        announcementBody: String,
        announcementUrl: String,
        announcementActionLabel: String,
        maintenanceEnabled: Boolean,
        maintenanceMessage: String
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val current = (configState.value as? RemoteUiState.Success)?.data ?: RemoteAppConfig()
            val updated = current.copy(
                announcementEnabled = announcementEnabled,
                announcementTitle = announcementTitle.trim(),
                announcementBody = announcementBody.trim(),
                announcementUrl = announcementUrl.trim(),
                announcementActionLabel = announcementActionLabel.trim().ifBlank { "Open" },
                maintenanceEnabled = maintenanceEnabled,
                maintenanceMessage = maintenanceMessage.trim()
            )
            val result = repository.saveGlobalConfigModel(updated)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Announcement & maintenance settings saved across all phones."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Failed to save announcement & maintenance settings."
            }
        }
    }

    fun saveFeatureVisibilitySettings(
        portalUrl: String,
        balanceCheckerVisible: Boolean,
        voiceChangerVisible: Boolean,
        developerSectionVisible: Boolean,
        developerSectionTitle: String
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val current = (configState.value as? RemoteUiState.Success)?.data ?: RemoteAppConfig()
            val updated = current.copy(
                portalUrl = portalUrl.trim(),
                balanceCheckerVisible = balanceCheckerVisible,
                voiceChangerVisible = voiceChangerVisible,
                developerSectionVisible = developerSectionVisible,
                developerSectionTitle = developerSectionTitle.trim().ifBlank { "Developer" }
            )
            val result = repository.saveGlobalConfigModel(updated)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "App features & section visibility updated on all phones."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Failed to save feature & visibility settings."
            }
        }
    }

    fun createLicense(licenseKey: String, label: String, onCreated: () -> Unit) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.createLicense(licenseKey, label)
            _isSaving.value = false
            result.onSuccess { key ->
                _statusMessage.value = "Pro license '$key' created."
                onCreated()
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to create license key."
            }
        }
    }

    fun toggleLicenseActive(license: ProLicense) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.setLicenseActive(license.id, !license.active)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = if (!license.active) {
                    "License '${license.id}' activated."
                } else {
                    "License '${license.id}' paused."
                }
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to update license."
            }
        }
    }

    fun resetLicenseDevice(license: ProLicense) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.resetLicenseDeviceBinding(license.id)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Device lock cleared for '${license.id}'."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to reset device binding."
            }
        }
    }

    fun deleteLicense(license: ProLicense) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.deleteLicense(license.id)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "License '${license.id}' deleted."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to delete license."
            }
        }
    }

    fun publishUpdateRelease(
        versionCode: Long,
        versionName: String,
        forceUpdate: Boolean,
        title: String,
        message: String,
        downloadUrl: String,
        onPublished: () -> Unit
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.publishUpdateRelease(
                versionCode = versionCode,
                versionName = versionName,
                forceUpdate = forceUpdate,
                title = title,
                message = message,
                downloadUrl = downloadUrl
            )
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Update v$versionName pushed to all phones."
                onPublished()
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to push app update."
            }
        }
    }

    fun updateUpdateRelease(
        releaseId: String,
        versionCode: Long,
        versionName: String,
        forceUpdate: Boolean,
        title: String,
        message: String,
        downloadUrl: String,
        active: Boolean,
        onUpdated: () -> Unit
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.updateUpdateRelease(
                releaseId = releaseId,
                versionCode = versionCode,
                versionName = versionName,
                forceUpdate = forceUpdate,
                title = title,
                message = message,
                downloadUrl = downloadUrl,
                active = active
            )
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Update v$versionName saved."
                onUpdated()
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to edit update."
            }
        }
    }

    fun toggleUpdateReleaseActive(release: AppUpdateRelease) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.setUpdateReleaseActive(release, !release.active)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = if (!release.active) {
                    "Update v${release.versionName} is now live on all phones."
                } else {
                    "Update v${release.versionName} paused."
                }
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to update status."
            }
        }
    }

    fun deleteUpdateRelease(release: AppUpdateRelease) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.deleteUpdateRelease(release)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Update v${release.versionName} deleted."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to delete update."
            }
        }
    }

    private suspend fun ensureCustomModeSeeded(skipDefaultId: String? = null) {
        val cfg = (configState.value as? RemoteUiState.Success)?.data
        val existingLinks = (socialLinksState.value as? RemoteUiState.Success)?.data.orEmpty()
        if (cfg?.useCustomSocialLinks != true) {
            if (existingLinks.isEmpty()) {
                RemoteControlRepository.DEFAULT_SOCIAL_LINKS.forEach { def ->
                    if (def.id != skipDefaultId) {
                        repository.saveSocialLink(
                            linkId = null,
                            title = def.title,
                            url = def.url,
                            platform = def.platform,
                            enabled = true,
                            sortOrder = def.sortOrder
                        )
                    }
                }
            }
            val nextCfg = (cfg ?: RemoteAppConfig()).copy(useCustomSocialLinks = true)
            repository.saveGlobalConfigModel(nextCfg)
        }
    }

    fun saveSocialLink(
        editingItem: SocialLinkItem?,
        title: String,
        url: String,
        platform: String,
        enabled: Boolean,
        sortOrder: Long,
        onSaved: () -> Unit
    ) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val isEditingSyntheticDefault = editingItem?.id?.startsWith("default_") == true
            if (isEditingSyntheticDefault) {
                ensureCustomModeSeeded(skipDefaultId = editingItem?.id)
            } else {
                ensureCustomModeSeeded(skipDefaultId = null)
            }
            val targetDocId = if (isEditingSyntheticDefault) null else editingItem?.id
            val result = repository.saveSocialLink(
                linkId = targetDocId,
                title = title,
                url = url,
                platform = platform,
                enabled = enabled,
                sortOrder = sortOrder
            )
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Social link updated across all phones."
                onSaved()
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Unable to save link."
            }
        }
    }

    fun toggleSocialLinkEnabled(item: SocialLinkItem) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            if (item.id.startsWith("default_")) {
                ensureCustomModeSeeded(skipDefaultId = item.id)
                val res = repository.saveSocialLink(
                    linkId = null,
                    title = item.title,
                    url = item.url,
                    platform = item.platform,
                    enabled = !item.enabled,
                    sortOrder = item.sortOrder
                )
                _isSaving.value = false
                res.onSuccess {
                    _statusMessage.value = if (!item.enabled) "${item.title} shown." else "${item.title} hidden."
                }.onFailure { _statusMessage.value = it.message ?: "Failed to update link." }
            } else {
                ensureCustomModeSeeded(skipDefaultId = null)
                val res = repository.setSocialLinkEnabled(item.id, !item.enabled)
                _isSaving.value = false
                res.onSuccess {
                    _statusMessage.value = if (!item.enabled) "${item.title} shown." else "${item.title} hidden."
                }.onFailure { _statusMessage.value = it.message ?: "Failed to update link." }
            }
        }
    }

    fun deleteSocialLink(item: SocialLinkItem) {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            if (item.id.startsWith("default_")) {
                ensureCustomModeSeeded(skipDefaultId = item.id)
                _isSaving.value = false
                _statusMessage.value = "${item.title} removed from all phones."
            } else {
                val res = repository.deleteSocialLink(item.id)
                _isSaving.value = false
                res.onSuccess {
                    _statusMessage.value = "${item.title} removed from all phones."
                }.onFailure { _statusMessage.value = it.message ?: "Unable to delete link." }
            }
        }
    }

    fun resetSocialLinksToDefaults() {
        if (currentUserId.isBlank()) return
        viewModelScope.launch {
            _isSaving.value = true
            val existingLinks = (socialLinksState.value as? RemoteUiState.Success)?.data.orEmpty()
            existingLinks.forEach { link ->
                if (link.id.isNotBlank()) repository.deleteSocialLink(link.id)
            }
            val cfg = ((configState.value as? RemoteUiState.Success)?.data ?: RemoteAppConfig())
                .copy(useCustomSocialLinks = false, developerSectionVisible = true)
            val res = repository.saveGlobalConfigModel(cfg)
            _isSaving.value = false
            res.onSuccess {
                _statusMessage.value = "Restored default Facebook & WhatsApp links."
            }.onFailure { _statusMessage.value = it.message ?: "Unable to reset links." }
        }
    }

    private companion object {
        const val TAG = "AdminPanelVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
