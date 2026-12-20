package com.example.ui.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.BuildConfig
import com.example.R
import com.example.remote.AdminPanelViewModel
import com.example.remote.AdminSignInOutcome
import com.example.remote.AppUpdateRelease
import com.example.remote.BroadcastNotice
import com.example.remote.RemoteAppConfig
import com.example.remote.RemoteBannerPrefs
import com.example.remote.RemoteControlRepository
import com.example.remote.RemoteUiState
import com.example.remote.SocialLinkItem
import com.example.remote.attemptSilentAdminSignIn
import com.example.remote.authStateFlow
import com.example.remote.checkServerAdminAccess
import com.example.remote.hasConfiguredAdminEmail
import com.example.remote.isAuthorizedAdmin
import com.example.remote.resolveFirestoreDatabaseId
import com.example.remote.signInAdminWithGoogle
import com.example.remote.signOutAdmin
import com.example.ui.components.SOCIAL_PLATFORM_OPTIONS
import com.example.ui.components.SocialPlatformAvatar
import com.example.ui.components.inferSocialPlatformFromInput
import com.example.ui.components.socialPlatformDisplayLabel
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.glassBorderBrush
import com.example.ui.theme.glassContainerColor
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun AdminPanelDialog(
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val auth = remember(context) {
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            if (FirebaseApp.getApps(context).isNotEmpty()) Firebase.auth else null
        }.getOrNull()
    }
    val databaseId = remember(context) { resolveFirestoreDatabaseId(context) }
    val currentUser by remember(auth) {
        auth?.authStateFlow() ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = auth?.currentUser)

    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var serverAdminCheckedUid by remember { mutableStateOf<String?>(null) }
    var serverAdminAllowed by remember { mutableStateOf(false) }

    LaunchedEffect(auth) {
        if (auth != null && auth.currentUser == null) {
            attemptSilentAdminSignIn(context, credentialManager)
        }
    }

    LaunchedEffect(currentUser?.uid, databaseId) {
        val u = currentUser
        if (u == null) {
            serverAdminCheckedUid = null
            serverAdminAllowed = false
        } else if (hasConfiguredAdminEmail()) {
            serverAdminAllowed = isAuthorizedAdmin(u)
            serverAdminCheckedUid = u.uid
        } else {
            serverAdminCheckedUid = null
            serverAdminAllowed = checkServerAdminAccess(context, u)
            serverAdminCheckedUid = u.uid
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f),
            shape = RoundedCornerShape(26.dp),
            color = glassContainerColor(elevated = true, alphaBoost = 0.16f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, glassBorderBrush())
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Admin Console",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f)
                    )
                    if (currentUser != null) {
                        IconButton(
                            onClick = { scope.launch { signOutAdmin(credentialManager) } }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "Sign Out",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                val user = currentUser
                val adminVerifyPending = user != null && serverAdminCheckedUid != user.uid
                val adminVerified = user != null && serverAdminCheckedUid == user.uid && serverAdminAllowed
                when {
                    auth == null || databaseId == null -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Backend Not Configured",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "Configure Firebase (google-services.json and FIRESTORE_DATABASE_ID) in your build environment to enable Admin Console.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    user == null -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = "Administrator Sign-In",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "Sign in with the authorized Google account to manage Pi Phone updates, links, and live alerts.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!authError.isNullOrBlank()) {
                                    Text(
                                        text = authError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CoralDanger
                                    )
                                }
                                Button(
                                    onClick = {
                                        isSigningIn = true
                                        authError = null
                                        scope.launch {
                                            when (val res = signInAdminWithGoogle(context, credentialManager)) {
                                                AdminSignInOutcome.Success -> isSigningIn = false
                                                AdminSignInOutcome.Cancelled -> isSigningIn = false
                                                is AdminSignInOutcome.Error -> {
                                                    isSigningIn = false
                                                    authError = res.message
                                                }
                                            }
                                        }
                                    },
                                    enabled = !isSigningIn,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("admin_google_signin_button")
                                ) {
                                    if (isSigningIn) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Text("Sign in with Google")
                                    }
                                }
                            }
                        }
                    }

                    adminVerifyPending -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Verifying administrator access...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    !adminVerified -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Unauthorized Account",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = CoralDanger
                                )
                                Text(
                                    text = "Signed in as ${user.email ?: "unknown"}. This Google account does not have administrator access.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(onClick = { scope.launch { signOutAdmin(credentialManager) } }) {
                                    Text("Switch Account")
                                }
                            }
                        }
                    }

                    else -> {
                        LaunchedEffect(user.uid) {
                            RemoteBannerPrefs.setPublisherDevice(context, true)
                        }
                        key(user.uid) {
                            val adminVm: AdminPanelViewModel = viewModel(
                                key = user.uid,
                                factory = viewModelFactory {
                                    initializer {
                                        val db = FirebaseFirestore.getInstance(databaseId)
                                        AdminPanelViewModel(
                                            repository = RemoteControlRepository(db),
                                            currentUserId = user.uid
                                        )
                                    }
                                }
                            )
                            AdminConsoleBody(
                                viewModel = adminVm,
                                adminEmail = user.email.orEmpty()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminConsoleBody(
    viewModel: AdminPanelViewModel,
    adminEmail: String
) {
    val context = LocalContext.current
    val configState by viewModel.configState.collectAsStateWithLifecycle()
    val noticesState by viewModel.noticesState.collectAsStateWithLifecycle()
    val updateReleasesState by viewModel.updateReleasesState.collectAsStateWithLifecycle()
    val licensesState by viewModel.licensesState.collectAsStateWithLifecycle()
    val socialLinksState by viewModel.socialLinksState.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var localToastMessage by remember { mutableStateOf<String?>(null) }
    val bannerMessage = localToastMessage ?: statusMessage

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "Signed in: $adminEmail",
            style = MaterialTheme.typography.labelMedium,
            color = EmeraldCall
        )
        if (!bannerMessage.isNullOrBlank()) {
            val isErrorBanner = bannerMessage.contains("denied", ignoreCase = true) ||
                bannerMessage.contains("error", ignoreCase = true) ||
                bannerMessage.contains("failed", ignoreCase = true) ||
                bannerMessage.contains("unable", ignoreCase = true)
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isErrorBanner) {
                    CoralDanger.copy(alpha = 0.2f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                },
                border = if (isErrorBanner) BorderStroke(1.dp, CoralDanger.copy(alpha = 0.5f)) else null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = bannerMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isErrorBanner) CoralDanger else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            localToastMessage = null
                            viewModel.clearStatusMessage()
                        }
                    ) { Text("OK") }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            edgePadding = 0.dp
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Notices", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Icons.Filled.NotificationsActive, contentDescription = null) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("App Update", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Icons.Filled.SystemUpdate, contentDescription = null) }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Features", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Icons.Filled.Tune, contentDescription = null) }
            )
            Tab(
                selected = selectedTab == 3,
                onClick = { selectedTab = 3 },
                text = { Text("Paid / Pro", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Icons.Filled.Lock, contentDescription = null) }
            )
            Tab(
                selected = selectedTab == 4,
                onClick = { selectedTab = 4 },
                text = { Text("Social Links", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Icons.Filled.Link, contentDescription = null) }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (selectedTab) {
            0 -> BroadcastNoticesTab(
                configState = configState,
                noticesState = noticesState,
                isSaving = isSaving,
                onSendNotice = { title, body, url, actionLabel, urgent, clearInputs ->
                    viewModel.publishNotice(title, body, url, actionLabel, urgent, clearInputs)
                },
                onEditNotice = { id, title, body, url, actionLabel, urgent, done ->
                    viewModel.updateNotice(id, title, body, url, actionLabel, urgent, done)
                },
                onTogglePublished = { viewModel.toggleNoticePublished(it) },
                onDeleteNotice = { viewModel.deleteNotice(it.id) },
                onSaveNoticeAndMaintenance = { annOn, annTitle, annBody, annUrl, annLabel, maintOn, maintMsg ->
                    viewModel.saveNoticeAndMaintenanceSettings(
                        announcementEnabled = annOn,
                        announcementTitle = annTitle,
                        announcementBody = annBody,
                        announcementUrl = annUrl,
                        announcementActionLabel = annLabel,
                        maintenanceEnabled = maintOn,
                        maintenanceMessage = maintMsg
                    )
                }
            )

            1 -> AppUpdatesTab(
                configState = configState,
                updateReleasesState = updateReleasesState,
                isSaving = isSaving,
                onPublishUpdate = { verCode, verName, force, updTitle, updMsg, updUrl, done ->
                    RemoteBannerPrefs.setPublisherDevice(context, true)
                    viewModel.publishUpdateRelease(
                        versionCode = verCode,
                        versionName = verName,
                        forceUpdate = force,
                        title = updTitle,
                        message = updMsg,
                        downloadUrl = updUrl,
                        onPublished = done
                    )
                },
                onEditUpdate = { releaseId, verCode, verName, force, updTitle, updMsg, updUrl, active, done ->
                    RemoteBannerPrefs.setPublisherDevice(context, true)
                    viewModel.updateUpdateRelease(
                        releaseId = releaseId,
                        versionCode = verCode,
                        versionName = verName,
                        forceUpdate = force,
                        title = updTitle,
                        message = updMsg,
                        downloadUrl = updUrl,
                        active = active,
                        onUpdated = done
                    )
                },
                onToggleUpdateActive = {
                    RemoteBannerPrefs.setPublisherDevice(context, true)
                    viewModel.toggleUpdateReleaseActive(it)
                },
                onDeleteUpdate = { viewModel.deleteUpdateRelease(it) }
            )

            2 -> FeatureVisibilityTab(
                configState = configState,
                isSaving = isSaving,
                onToggleVoiceChanger = { enabled ->
                    viewModel.setVoiceChangerVisible(enabled)
                },
                onSaveFeatureSettings = { portalUrl, balVisible, voiceChangerOn, devVisible, devTitle ->
                    viewModel.saveFeatureVisibilitySettings(
                        portalUrl = portalUrl,
                        balanceCheckerVisible = balVisible,
                        voiceChangerVisible = voiceChangerOn,
                        developerSectionVisible = devVisible,
                        developerSectionTitle = devTitle
                    )
                }
            )

            3 -> PaidControlTab(
                configState = configState,
                licensesState = licensesState,
                isSaving = isSaving,
                onSavePaidSettings = { enabled, fullApp, sipCalls, videoCalls, recording, portal, pTitle, pMessage, pPrice, pUrl ->
                    viewModel.savePaidSettings(
                        paidModeEnabled = enabled,
                        paidLockFullApp = fullApp,
                        paidLockSipCalls = sipCalls,
                        paidLockVideoCalls = videoCalls,
                        paidLockRecording = recording,
                        paidLockBalancePortal = portal,
                        paidTitle = pTitle,
                        paidMessage = pMessage,
                        paidPriceLabel = pPrice,
                        paidContactUrl = pUrl
                    )
                },
                onCreateLicense = { key, label, done ->
                    viewModel.createLicense(key, label, done)
                },
                onToggleLicenseActive = { viewModel.toggleLicenseActive(it) },
                onResetLicenseDevice = { viewModel.resetLicenseDevice(it) },
                onDeleteLicense = { viewModel.deleteLicense(it) },
                onCopyToast = { msg -> localToastMessage = msg }
            )

            4 -> SocialLinksTab(
                configState = configState,
                socialLinksState = socialLinksState,
                isSaving = isSaving,
                onSaveLink = { editingItem, title, url, platform, enabled, order, done ->
                    viewModel.saveSocialLink(editingItem, title, url, platform, enabled, order, done)
                },
                onToggleEnabled = { viewModel.toggleSocialLinkEnabled(it) },
                onDeleteLink = { viewModel.deleteSocialLink(it) },
                onResetDefaults = { viewModel.resetSocialLinksToDefaults() }
            )
        }
    }
}

@Composable
private fun BroadcastNoticesTab(
    configState: RemoteUiState<RemoteAppConfig?>,
    noticesState: RemoteUiState<List<BroadcastNotice>>,
    isSaving: Boolean,
    onSendNotice: (String, String, String, String, Boolean, () -> Unit) -> Unit,
    onEditNotice: (String, String, String, String, String, Boolean, () -> Unit) -> Unit,
    onTogglePublished: (BroadcastNotice) -> Unit,
    onDeleteNotice: (BroadcastNotice) -> Unit,
    onSaveNoticeAndMaintenance: (
        announcementEnabled: Boolean,
        announcementTitle: String,
        announcementBody: String,
        announcementUrl: String,
        announcementActionLabel: String,
        maintenanceEnabled: Boolean,
        maintenanceMessage: String
    ) -> Unit
) {
    var noticeSection by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var actionUrl by remember { mutableStateOf("") }
    var actionLabel by remember { mutableStateOf("Update") }
    var urgent by remember { mutableStateOf(false) }
    var editingNotice by remember { mutableStateOf<BroadcastNotice?>(null) }

    val existingConfig = (configState as? RemoteUiState.Success)?.data
    var announcementEnabled by remember(existingConfig) {
        mutableStateOf(existingConfig?.announcementEnabled ?: false)
    }
    var announcementTitle by remember(existingConfig) {
        mutableStateOf(existingConfig?.announcementTitle ?: "")
    }
    var announcementBody by remember(existingConfig) {
        mutableStateOf(existingConfig?.announcementBody ?: "")
    }
    var announcementUrl by remember(existingConfig) {
        mutableStateOf(existingConfig?.announcementUrl ?: "")
    }
    var announcementActionLabel by remember(existingConfig) {
        mutableStateOf(existingConfig?.announcementActionLabel ?: "Open")
    }
    var maintenanceEnabled by remember(existingConfig) {
        mutableStateOf(existingConfig?.maintenanceEnabled ?: false)
    }
    var maintenanceMessage by remember(existingConfig) {
        mutableStateOf(existingConfig?.maintenanceMessage ?: "")
    }

    val historyCount = (noticesState as? RemoteUiState.Success)?.data?.size ?: 0

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = noticeSection == 0,
                onClick = { noticeSection = 0 },
                label = { Text("New Notice") },
                leadingIcon = {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("admin_notices_subtab_new")
            )
            FilterChip(
                selected = noticeSection == 1,
                onClick = { noticeSection = 1 },
                label = { Text(if (historyCount > 0) "History ($historyCount)" else "History") },
                leadingIcon = {
                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("admin_notices_subtab_history")
            )
            FilterChip(
                selected = noticeSection == 2,
                onClick = { noticeSection = 2 },
                label = { Text("Banner & Maint") },
                leadingIcon = {
                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("admin_notices_subtab_banner")
            )
        }

        when (noticeSection) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Push Broadcast Notice",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedTextField(
                                value = title,
                                onValueChange = { if (it.length <= 120) title = it },
                                label = { Text("Notice / Update Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = body,
                                onValueChange = { if (it.length <= 1000) body = it },
                                label = { Text("Message Body") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = actionUrl,
                                onValueChange = { if (it.length <= 500) actionUrl = it },
                                label = { Text("Optional Download / Action Link (https://...)") },
                                supportingText = {
                                    Text("GitHub Release, Google Drive, or .apk links download & install inside Pi Phone.")
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "Button Label shown to users",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("Update", "Open", "Learn More").forEach { option ->
                                    FilterChip(
                                        selected = actionLabel == option,
                                        onClick = { actionLabel = option },
                                        label = { Text(option) },
                                        modifier = Modifier.testTag("admin_notice_action_${option.lowercase().replace(' ', '_')}")
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = !urgent,
                                        onClick = { urgent = false },
                                        label = { Text("Normal") }
                                    )
                                    FilterChip(
                                        selected = urgent,
                                        onClick = { urgent = true },
                                        label = { Text("Urgent Alert") }
                                    )
                                }
                                Button(
                                    onClick = {
                                        onSendNotice(title, body, actionUrl, actionLabel, urgent) {
                                            title = ""
                                            body = ""
                                            actionUrl = ""
                                            actionLabel = "Update"
                                            urgent = false
                                            noticeSection = 1
                                        }
                                    },
                                    enabled = !isSaving && title.isNotBlank() && body.isNotBlank(),
                                    modifier = Modifier.testTag("admin_send_notice_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Push All")
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item {
                        Text(
                            text = "Sent Notice History (Pause / Edit / Delete)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    when (noticesState) {
                        RemoteUiState.Loading -> {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                }
                            }
                        }
                        is RemoteUiState.Error -> {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = CoralDanger.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = noticesState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CoralDanger,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                        is RemoteUiState.Success -> {
                            val list = noticesState.data
                            if (list.isEmpty()) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = "No notices sent yet",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Text(
                                                text = "Send a broadcast from 'New Notice' to pause, edit, or delete it here.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(list, key = { it.id }) { item ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        border = BorderStroke(
                                            1.dp,
                                            if (item.published) EmeraldCall.copy(alpha = 0.35f)
                                            else AmberWarning.copy(alpha = 0.35f)
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = item.title,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = if (item.published) EmeraldCall.copy(alpha = 0.2f) else AmberWarning.copy(alpha = 0.2f)
                                                ) {
                                                    Text(
                                                        text = if (item.published) "LIVE" else "PAUSED",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = if (item.published) EmeraldCall else AmberWarning,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                                if (item.priority == "urgent") {
                                                    Surface(
                                                        shape = RoundedCornerShape(999.dp),
                                                        color = CoralDanger.copy(alpha = 0.2f)
                                                    ) {
                                                        Text(
                                                            text = "URGENT",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                            color = CoralDanger,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = item.body,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (item.actionUrl.isNotBlank()) {
                                                Text(
                                                    text = "Button: ${item.actionLabel.ifBlank { "Open" }} • ${item.actionUrl}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                OutlinedButton(
                                                    onClick = { editingNotice = item },
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                                ) {
                                                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Edit")
                                                }
                                                OutlinedButton(
                                                    onClick = { onTogglePublished(item) },
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (item.published) Icons.Filled.PauseCircle else Icons.Filled.PlayCircle,
                                                        contentDescription = null,
                                                        tint = if (item.published) AmberWarning else EmeraldCall,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = if (item.published) "Pause" else "Resume",
                                                        color = if (item.published) AmberWarning else EmeraldCall
                                                    )
                                                }
                                                OutlinedButton(
                                                    onClick = { onDeleteNotice(item) },
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Filled.Delete,
                                                        contentDescription = null,
                                                        tint = CoralDanger,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Delete", color = CoralDanger)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item {
                        when (configState) {
                            RemoteUiState.Loading -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                }
                            }
                            is RemoteUiState.Error -> {
                                Text(
                                    text = configState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoralDanger
                                )
                            }
                            is RemoteUiState.Success -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Center Announcement Card",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Show Center Announcement Card",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Switch(
                                            checked = announcementEnabled,
                                            onCheckedChange = { announcementEnabled = it }
                                        )
                                    }
                                    OutlinedTextField(
                                        value = announcementTitle,
                                        onValueChange = { if (it.length <= 120) announcementTitle = it },
                                        label = { Text("Announcement Title") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = announcementBody,
                                        onValueChange = { if (it.length <= 1000) announcementBody = it },
                                        label = { Text("Announcement Message") },
                                        minLines = 2,
                                        maxLines = 3,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = announcementUrl,
                                            onValueChange = { if (it.length <= 500) announcementUrl = it },
                                            label = { Text("Optional Link") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1.4f)
                                        )
                                        OutlinedTextField(
                                            value = announcementActionLabel,
                                            onValueChange = { if (it.length <= 40) announcementActionLabel = it },
                                            label = { Text("Button") },
                                            singleLine = true,
                                            modifier = Modifier.weight(0.8f)
                                        )
                                    }

                                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                                    Text(
                                        text = "Maintenance Mode",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Maintenance Mode Banner",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Switch(
                                            checked = maintenanceEnabled,
                                            onCheckedChange = { maintenanceEnabled = it }
                                        )
                                    }
                                    OutlinedTextField(
                                        value = maintenanceMessage,
                                        onValueChange = { if (it.length <= 1000) maintenanceMessage = it },
                                        label = { Text("Maintenance Message") },
                                        minLines = 2,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Button(
                                        onClick = {
                                            onSaveNoticeAndMaintenance(
                                                announcementEnabled,
                                                announcementTitle,
                                                announcementBody,
                                                announcementUrl,
                                                announcementActionLabel,
                                                maintenanceEnabled,
                                                maintenanceMessage
                                            )
                                        },
                                        enabled = !isSaving,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("admin_save_notice_config_button")
                                    ) {
                                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Save Announcement & Maintenance")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingNotice?.let { target ->
        var editTitle by remember(target) { mutableStateOf(target.title) }
        var editBody by remember(target) { mutableStateOf(target.body) }
        var editUrl by remember(target) { mutableStateOf(target.actionUrl) }
        var editActionLabel by remember(target) {
            mutableStateOf(
                when (target.actionLabel.trim().lowercase()) {
                    "update" -> "Update"
                    "learn more", "learn_more" -> "Learn More"
                    else -> "Open"
                }
            )
        }
        var editUrgent by remember(target) { mutableStateOf(target.priority == "urgent") }
        AlertDialog(
            onDismissRequest = { editingNotice = null },
            title = { Text("Edit Notice") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { if (it.length <= 120) editTitle = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editBody,
                        onValueChange = { if (it.length <= 1000) editBody = it },
                        label = { Text("Message") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editUrl,
                        onValueChange = { if (it.length <= 500) editUrl = it },
                        label = { Text("Optional Link") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Button Label",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Update", "Open", "Learn More").forEach { option ->
                            FilterChip(
                                selected = editActionLabel == option,
                                onClick = { editActionLabel = option },
                                label = { Text(option) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !editUrgent, onClick = { editUrgent = false }, label = { Text("Normal") })
                        FilterChip(selected = editUrgent, onClick = { editUrgent = true }, label = { Text("Urgent") })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditNotice(target.id, editTitle, editBody, editUrl, editActionLabel, editUrgent) {
                            editingNotice = null
                        }
                    },
                    enabled = !isSaving && editTitle.isNotBlank() && editBody.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingNotice = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AppUpdatesTab(
    configState: RemoteUiState<RemoteAppConfig?>,
    updateReleasesState: RemoteUiState<List<AppUpdateRelease>>,
    isSaving: Boolean,
    onPublishUpdate: (
        versionCode: Long,
        versionName: String,
        forceUpdate: Boolean,
        title: String,
        message: String,
        downloadUrl: String,
        onPublished: () -> Unit
    ) -> Unit,
    onEditUpdate: (
        releaseId: String,
        versionCode: Long,
        versionName: String,
        forceUpdate: Boolean,
        title: String,
        message: String,
        downloadUrl: String,
        active: Boolean,
        onUpdated: () -> Unit
    ) -> Unit,
    onToggleUpdateActive: (AppUpdateRelease) -> Unit,
    onDeleteUpdate: (AppUpdateRelease) -> Unit
) {
    when (configState) {
        RemoteUiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        is RemoteUiState.Error -> {
            Column(modifier = Modifier.fillMaxSize()) {
                Text(text = configState.message, style = MaterialTheme.typography.bodySmall, color = CoralDanger)
            }
        }
        is RemoteUiState.Success -> {
            val existing = configState.data
            var versionCodeText by remember {
                mutableStateOf(
                    (existing?.latestVersionCode?.takeIf { it > BuildConfig.VERSION_CODE }
                        ?: (BuildConfig.VERSION_CODE + 1L)).toString()
                )
            }
            val suggestedVersionName = remember(existing?.latestVersionName) {
                suggestNextVersionName(
                    baseName = existing?.latestVersionName?.takeIf {
                        it.isNotBlank() && existing.latestVersionCode > BuildConfig.VERSION_CODE
                    } ?: BuildConfig.VERSION_NAME,
                    incrementLast = existing?.latestVersionCode?.let { it <= BuildConfig.VERSION_CODE } ?: true
                )
            }
            var versionName by remember {
                mutableStateOf(
                    existing?.latestVersionName?.takeIf {
                        it.isNotBlank() && existing.latestVersionCode > BuildConfig.VERSION_CODE
                    } ?: ""
                )
            }
            var forceUpdate by remember { mutableStateOf(true) }
            var updateTitle by remember { mutableStateOf("") }
            var updateMessage by remember { mutableStateOf("") }
            var updateUrl by remember { mutableStateOf(existing?.updateUrl.orEmpty()) }

            var editingRelease by remember { mutableStateOf<AppUpdateRelease?>(null) }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "App Version Update (Current app: v${BuildConfig.VERSION_NAME} / code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Updates never pop up on this Admin phone. Older app versions on other phones are blocked automatically.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = versionCodeText,
                        onValueChange = { versionCodeText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("New Version Code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = versionName,
                        onValueChange = { if (it.length <= 32) versionName = it },
                        label = { Text("Version Name (e.g. $suggestedVersionName)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                val parsedVerCode = versionCodeText.toLongOrNull() ?: 0L
                if (parsedVerCode in 1..BuildConfig.VERSION_CODE.toLong()) {
                    Text(
                        text = "Tip: Use Version Code ${BuildConfig.VERSION_CODE + 1} or higher so v${BuildConfig.VERSION_NAME} phones see the update popup.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberWarning
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Block Old Versions (Mandatory)",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = forceUpdate, onCheckedChange = { forceUpdate = it })
                }
                OutlinedTextField(
                    value = updateTitle,
                    onValueChange = { if (it.length <= 120) updateTitle = it },
                    label = { Text("Center Update Title") },
                    placeholder = { Text("Pi Phone Update Available") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = updateMessage,
                    onValueChange = { if (it.length <= 1000) updateMessage = it },
                    label = { Text("What's New / Update Message") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = updateUrl,
                    onValueChange = { if (it.length <= 500) updateUrl = it },
                    label = { Text("GitHub Release, Google Drive, or Direct .apk URL") },
                    placeholder = { Text("https://github.com/user/repo/releases/latest") },
                    supportingText = {
                        Text("Downloads & updates inside Pi Phone automatically (Drive links must be 'Anyone with the link').")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val verCode = versionCodeText.toLongOrNull()?.coerceIn(1L, 1_000_000L)
                            ?: (BuildConfig.VERSION_CODE + 1L)
                        val cleanVerName = versionName.trim().ifBlank {
                            suggestNextVersionName(BuildConfig.VERSION_NAME, incrementLast = true)
                        }
                        val cleanTitle = updateTitle.trim().ifBlank { "Pi Phone v$cleanVerName Update" }
                        onPublishUpdate(
                            verCode,
                            cleanVerName,
                            forceUpdate,
                            cleanTitle,
                            updateMessage,
                            updateUrl
                        ) {
                            versionCodeText = (verCode + 1L).toString()
                            versionName = ""
                            forceUpdate = true
                            updateTitle = ""
                            updateMessage = ""
                        }
                    },
                    enabled = !isSaving && versionCodeText.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_push_update_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Push Update")
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    text = "Update History (Center Popup + Alert)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                when (updateReleasesState) {
                    RemoteUiState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    }
                    is RemoteUiState.Error -> {
                        Text(
                            text = updateReleasesState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = CoralDanger
                        )
                    }
                    is RemoteUiState.Success -> {
                        val releases = updateReleasesState.data
                        if (releases.isEmpty()) {
                            Text(
                                text = "No app updates pushed yet. Push an update above to manage, pause, edit, or delete it here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                releases.forEach { item ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "v${item.versionName} (code ${item.versionCode}) • ${item.title}",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (item.message.isNotBlank()) {
                                                    Text(
                                                        text = item.message,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (item.downloadUrl.isNotBlank()) {
                                                    Text(
                                                        text = item.downloadUrl,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                val statusText = buildString {
                                                    append(if (item.active) "Live on all phones" else "Paused")
                                                    if (item.forceUpdate) append(" • Mandatory")
                                                }
                                                Text(
                                                    text = statusText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (item.active) EmeraldCall else AmberWarning
                                                )
                                            }
                                            IconButton(
                                                onClick = { editingRelease = item },
                                                enabled = !isSaving
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Edit,
                                                    contentDescription = "Edit Update",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            IconButton(
                                                onClick = { onToggleUpdateActive(item) },
                                                enabled = !isSaving
                                            ) {
                                                Icon(
                                                    imageVector = if (item.active) Icons.Filled.PauseCircle else Icons.Filled.PlayCircle,
                                                    contentDescription = if (item.active) "Pause Update" else "Activate Update",
                                                    tint = if (item.active) AmberWarning else EmeraldCall
                                                )
                                            }
                                            IconButton(
                                                onClick = { onDeleteUpdate(item) },
                                                enabled = !isSaving
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = "Delete Update",
                                                    tint = CoralDanger
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }

            editingRelease?.let { target ->
                var editCodeText by remember(target) { mutableStateOf(target.versionCode.toString()) }
                var editVerName by remember(target) { mutableStateOf(target.versionName) }
                var editForce by remember(target) { mutableStateOf(target.forceUpdate) }
                var editTitle by remember(target) { mutableStateOf(target.title) }
                var editMessage by remember(target) { mutableStateOf(target.message) }
                var editUrl by remember(target) { mutableStateOf(target.downloadUrl) }
                AlertDialog(
                    onDismissRequest = { editingRelease = null },
                    title = { Text("Edit App Update") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = editCodeText,
                                    onValueChange = { editCodeText = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Code") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = editVerName,
                                    onValueChange = { if (it.length <= 32) editVerName = it },
                                    label = { Text("Version") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Mandatory Update", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = editForce, onCheckedChange = { editForce = it })
                            }
                            OutlinedTextField(
                                value = editTitle,
                                onValueChange = { if (it.length <= 120) editTitle = it },
                                label = { Text("Update Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = editMessage,
                                onValueChange = { if (it.length <= 1000) editMessage = it },
                                label = { Text("What's New") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = editUrl,
                                onValueChange = { if (it.length <= 500) editUrl = it },
                                label = { Text("Download URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val verCode = editCodeText.toLongOrNull()?.coerceIn(1L, 1_000_000L)
                                    ?: target.versionCode
                                onEditUpdate(
                                    target.id,
                                    verCode,
                                    editVerName.ifBlank { "1.0" },
                                    editForce,
                                    editTitle.ifBlank { "Pi Phone v${editVerName.ifBlank { "1.0" }} Update" },
                                    editMessage,
                                    editUrl,
                                    target.active
                                ) {
                                    editingRelease = null
                                }
                            },
                            enabled = !isSaving && editCodeText.isNotBlank() && editVerName.isNotBlank()
                        ) { Text("Save") }
                    },
                    dismissButton = {
                        TextButton(onClick = { editingRelease = null }) { Text("Cancel") }
                    }
                )
            }
        }
    }
}

@Composable
private fun SocialLinksTab(
    configState: RemoteUiState<RemoteAppConfig?>,
    socialLinksState: RemoteUiState<List<SocialLinkItem>>,
    isSaving: Boolean,
    onSaveLink: (SocialLinkItem?, String, String, String, Boolean, Long, () -> Unit) -> Unit,
    onToggleEnabled: (SocialLinkItem) -> Unit,
    onDeleteLink: (SocialLinkItem) -> Unit,
    onResetDefaults: () -> Unit
) {
    val cfg = (configState as? RemoteUiState.Success)?.data
    val useCustom = cfg?.useCustomSocialLinks == true
    val remoteLinks = (socialLinksState as? RemoteUiState.Success)?.data.orEmpty()
    val shownLinks = if (useCustom) remoteLinks else RemoteControlRepository.DEFAULT_SOCIAL_LINKS

    var editorOpen by remember { mutableStateOf(false) }
    var editingTarget by remember { mutableStateOf<SocialLinkItem?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    editingTarget = null
                    editorOpen = true
                },
                enabled = !isSaving,
                modifier = Modifier
                    .weight(1f)
                    .testTag("admin_add_social_link_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add Link")
            }
            if (useCustom) {
                OutlinedButton(
                    onClick = onResetDefaults,
                    enabled = !isSaving
                ) {
                    Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Default")
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (useCustom) {
                "Custom links active on all phones (add, hide, edit, or remove anytime)"
            } else {
                "Using default Facebook & WhatsApp — edit, add, or remove to customize on all phones"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        when (socialLinksState) {
            RemoteUiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is RemoteUiState.Error -> {
                Text(text = socialLinksState.message, style = MaterialTheme.typography.bodySmall, color = CoralDanger)
            }
            is RemoteUiState.Success -> {
                if (shownLinks.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "All social links removed. Tap Add Link above to add new ones.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        items(shownLinks, key = { it.id.ifBlank { it.title + it.url } }) { item ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SocialPlatformAvatar(
                                        platform = item.platform,
                                        title = item.title,
                                        url = item.url,
                                        size = 36.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${socialPlatformDisplayLabel(item.platform)} • ${if (item.enabled) "Visible" else "Hidden"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (item.enabled) EmeraldCall else AmberWarning
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            editingTarget = item
                                            editorOpen = true
                                        },
                                        enabled = !isSaving
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Edit,
                                            contentDescription = "Edit ${item.title}",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(
                                        onClick = { onToggleEnabled(item) },
                                        enabled = !isSaving
                                    ) {
                                        Icon(
                                            imageVector = if (item.enabled) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                            contentDescription = if (item.enabled) "Hide ${item.title}" else "Show ${item.title}",
                                            tint = if (item.enabled) EmeraldCall else AmberWarning
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteLink(item) },
                                        enabled = !isSaving
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Remove ${item.title}",
                                            tint = CoralDanger
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editorOpen) {
        val target = editingTarget
        val platforms = SOCIAL_PLATFORM_OPTIONS
        val defaultLabels = remember {
            platforms.map { socialPlatformDisplayLabel(it) }.toSet()
        }
        var platform by remember(target) { mutableStateOf(target?.platform ?: "facebook") }
        var title by remember(target) { mutableStateOf(target?.title ?: "Facebook") }
        var url by remember(target) { mutableStateOf(target?.url ?: "") }
        var orderText by remember(target) {
            mutableStateOf((target?.sortOrder ?: shownLinks.size.toLong()).toString())
        }
        var enabled by remember(target) { mutableStateOf(target?.enabled ?: true) }

        AlertDialog(
            onDismissRequest = { editorOpen = false },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SocialPlatformAvatar(
                        platform = platform,
                        title = title,
                        url = url,
                        size = 34.dp
                    )
                    Text(if (target == null) "Add Social / Web Link" else "Edit Link")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Select Platform (Logo Auto-Matches)", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        platforms.forEach { plat ->
                            FilterChip(
                                selected = platform == plat,
                                onClick = {
                                    platform = plat
                                    if (target == null || title.isBlank() || title in defaultLabels) {
                                        title = socialPlatformDisplayLabel(plat)
                                    }
                                },
                                leadingIcon = {
                                    SocialPlatformAvatar(
                                        platform = plat,
                                        title = socialPlatformDisplayLabel(plat),
                                        size = 18.dp
                                    )
                                },
                                label = { Text(socialPlatformDisplayLabel(plat)) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { nextTitle ->
                            if (nextTitle.length <= 60) {
                                title = nextTitle
                                val inferred = inferSocialPlatformFromInput(nextTitle, url)
                                if (inferred != null) {
                                    platform = inferred
                                }
                            }
                        },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { nextUrl ->
                            if (nextUrl.length <= 500) {
                                url = nextUrl
                                val inferred = inferSocialPlatformFromInput(title, nextUrl)
                                if (inferred != null) {
                                    platform = inferred
                                    if (title.isBlank() || title in defaultLabels) {
                                        title = socialPlatformDisplayLabel(inferred)
                                    }
                                }
                            }
                        },
                        label = { Text("Link URL (https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = orderText,
                            onValueChange = { orderText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Order") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Visible", style = MaterialTheme.typography.bodyMedium)
                            Spacer(modifier = Modifier.width(6.dp))
                            Switch(checked = enabled, onCheckedChange = { enabled = it })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val effectivePlatform = if (platform == "custom") {
                            inferSocialPlatformFromInput(title, url) ?: "custom"
                        } else {
                            platform
                        }
                        onSaveLink(
                            target,
                            title,
                            url,
                            effectivePlatform,
                            enabled,
                            orderText.toLongOrNull() ?: 0L
                        ) {
                            editorOpen = false
                        }
                    },
                    enabled = !isSaving && title.isNotBlank() && url.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editorOpen = false }) { Text("Cancel") }
            }
        )
    }
}

private fun suggestNextVersionName(baseName: String, incrementLast: Boolean): String {
    val clean = baseName.trim().ifBlank { "1.0.1" }
    if (!incrementLast) return clean
    val parts = clean.split('.')
    val lastNum = parts.lastOrNull()?.toIntOrNull()
    return if (lastNum != null) {
        (parts.dropLast(1) + (lastNum + 1).toString()).joinToString(".")
    } else {
        "$clean.1"
    }
}
