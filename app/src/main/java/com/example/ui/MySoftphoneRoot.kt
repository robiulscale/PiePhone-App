package com.example.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.model.CallState
import com.example.core.model.DeviceContact
import com.example.telecom.SimCallManager
import com.example.ui.accounts.AccountsScreen
import com.example.ui.calling.ActiveCallScreen
import com.example.ui.components.MakeCallsWithSheet
import com.example.ui.contacts.ContactDetailScreen
import com.example.ui.contacts.ContactsScreen
import com.example.ui.dialer.DialerScreen
import com.example.ui.history.HistoryScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.MySoftphoneTheme
import kotlinx.coroutines.launch

const val ROUTE_DIALER = "dialer"
const val ROUTE_HISTORY = "history"
const val ROUTE_CONTACTS = "contacts"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_ACCOUNTS = "accounts"

private data class NavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val NAV_DESTINATIONS = listOf(
    NavDestination(ROUTE_DIALER, "Keypad", Icons.Filled.Dialpad, Icons.Outlined.Dialpad),
    NavDestination(ROUTE_HISTORY, "Recents", Icons.Filled.History, Icons.Outlined.History),
    NavDestination(ROUTE_CONTACTS, "Contacts", Icons.Filled.Contacts, Icons.Outlined.Contacts)
)

@Composable
fun MySoftphoneRoot(viewModel: SoftphoneViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val accountStates by viewModel.accountStates.collectAsStateWithLifecycle()
    val dialInput by viewModel.dialInput.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val hasContactsPermission by viewModel.hasContactsPermission.collectAsStateWithLifecycle()
    val history by viewModel.callHistory.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val heldCalls by viewModel.heldCalls.collectAsStateWithLifecycle()
    val currentAudioRoute by viewModel.currentAudioRoute.collectAsStateWithLifecycle()
    val availableAudioRoutes by viewModel.availableAudioRoutes.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val playingRecordingPath by viewModel.playingRecordingPath.collectAsStateWithLifecycle()
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val isNetworkOnline by viewModel.isNetworkOnline.collectAsStateWithLifecycle()
    val isDefaultDialer by viewModel.isDefaultDialer.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasPhoneStatePermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var pendingCallTarget by remember { mutableStateOf<String?>(null) }
    var selectedContactForDetail by remember { mutableStateOf<DeviceContact?>(null) }
    var pendingSipAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingSimAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onContactsPermissionUpdated(granted)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val sipCallPermissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] ?: hasCameraPermission
        val micGranted = results[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        if (micGranted) {
            pendingSipAction?.invoke()
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Microphone permission is required for SIP calls.")
            }
        }
        pendingSipAction = null
    }

    val simCallPermissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPhoneStatePermission = results[Manifest.permission.READ_PHONE_STATE] ?: hasPhoneStatePermission
        val callPhoneGranted = results[Manifest.permission.CALL_PHONE]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED)
        if (callPhoneGranted) {
            pendingSimAction?.invoke()
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Phone permission is required to place SIM calls.")
            }
        }
        pendingSimAction = null
    }

    val defaultDialerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshDefaultDialerStatus()
        coroutineScope.launch {
            if (SimCallManager.isDefaultDialer(context)) {
                snackbarHostState.showSnackbar("MySoftphone is now your primary Phone dialer.")
            } else {
                snackbarHostState.showSnackbar("Default dialer change was cancelled.")
            }
        }
    }

    fun requestDefaultDialerRole() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                    if (!roleManager.isRoleHeld(RoleManager.ROLE_DIALER)) {
                        defaultDialerLauncher.launch(
                            roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)
                        )
                    } else {
                        viewModel.refreshDefaultDialerStatus()
                    }
                    return
                }
            }
            @Suppress("DEPRECATION")
            val intent = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
                putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
            }
            defaultDialerLauncher.launch(intent)
        }.onFailure {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Unable to open Default Phone App settings on this device.")
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshDefaultDialerStatus()
                hasPhoneStatePermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_PHONE_STATE
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        val contactsGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onContactsPermissionUpdated(contactsGranted)
    }

    fun launchWithSipPermissions(needsVideo: Boolean, action: () -> Unit) {
        val required = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (needsVideo) add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pendingSipAction = action
            sipCallPermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    fun launchWithSimPermissions(action: () -> Unit) {
        val required = buildList {
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_PHONE_STATE)
            if (settings.recordingEnabled) {
                add(Manifest.permission.RECORD_AUDIO)
            }
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pendingSimAction = action
            simCallPermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    val simSlots = remember(isDefaultDialer, hasPhoneStatePermission, pendingCallTarget) {
        viewModel.getSimSlots()
    }

    LaunchedEffect(Unit) {
        viewModel.uiMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    MySoftphoneTheme(themeMode = settings.themeMode) {
        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_DIALER
        val showMainTabs = currentRoute in listOf(ROUTE_DIALER, ROUTE_HISTORY, ROUTE_CONTACTS)

        LaunchedEffect(currentRoute) {
            viewModel.trackScreen(currentRoute)
        }

        fun navigateTo(route: String) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        fun openMakeCallsWith(number: String) {
            val clean = number.trim()
            if (clean.isBlank()) {
                val recentNumber = history.firstOrNull()?.remoteNumberOrUri?.removePrefix("tel:")
                if (!recentNumber.isNullOrBlank()) {
                    viewModel.setDialInput(recentNumber)
                } else {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Enter a phone number or SIP URI to call.")
                    }
                }
                return
            }
            pendingCallTarget = clean
        }

        Box(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useRail && showMainTabs) {
                            OneUiBottomTabBar(
                                currentRoute = currentRoute,
                                onSelectTab = ::navigateTo
                            )
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail && showMainTabs) {
                            NavigationRail {
                                NAV_DESTINATIONS.forEach { dest ->
                                    val selected = currentRoute == dest.route
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateTo(dest.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = dest.label
                                            )
                                        },
                                        label = { Text(dest.label) },
                                        modifier = Modifier.testTag("nav_rail_${dest.route}")
                                    )
                                }
                            }
                        }

                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_DIALER,
                            modifier = Modifier.weight(1f)
                        ) {
                            composable(ROUTE_DIALER) {
                                DialerScreen(
                                    dialInput = dialInput,
                                    contacts = contacts,
                                    isDefaultDialer = isDefaultDialer,
                                    onDigitPress = viewModel::appendDialDigit,
                                    onDialInputChanged = viewModel::setDialInput,
                                    onBackspace = viewModel::backspaceDialInput,
                                    onClearInput = viewModel::clearDialInput,
                                    onCallClick = { openMakeCallsWith(dialInput) },
                                    onSipVideoCall = { number ->
                                        launchWithSipPermissions(needsVideo = true) {
                                            viewModel.placeSipCall(targetOverride = number, isVideo = true)
                                        }
                                    },
                                    onOpenContactDetail = { contact ->
                                        selectedContactForDetail = contact
                                    },
                                    onOpenSearch = { navigateTo(ROUTE_CONTACTS) },
                                    onOpenAccounts = { navController.navigate(ROUTE_ACCOUNTS) },
                                    onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                                    onRequestDefaultDialer = ::requestDefaultDialerRole
                                )
                            }

                            composable(ROUTE_HISTORY) {
                                HistoryScreen(
                                    history = history,
                                    isDefaultDialer = isDefaultDialer,
                                    onCallClick = { target -> openMakeCallsWith(target) },
                                    onLoadToDialer = { number ->
                                        viewModel.setDialInput(number)
                                        navigateTo(ROUTE_DIALER)
                                    },
                                    onDeleteItem = viewModel::deleteHistoryItem,
                                    onClearAll = viewModel::clearCallHistory,
                                    onOpenAccounts = { navController.navigate(ROUTE_ACCOUNTS) },
                                    onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                                    onRequestDefaultDialer = ::requestDefaultDialerRole
                                )
                            }

                            composable(ROUTE_CONTACTS) {
                                ContactsScreen(
                                    contacts = contacts,
                                    hasContactsPermission = hasContactsPermission,
                                    isDefaultDialer = isDefaultDialer,
                                    onRequestContactsPermission = {
                                        contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                                    },
                                    onOpenContactDetail = { contact ->
                                        selectedContactForDetail = contact
                                    },
                                    onOpenAccounts = { navController.navigate(ROUTE_ACCOUNTS) },
                                    onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                                    onRequestDefaultDialer = ::requestDefaultDialerRole
                                )
                            }

                            composable(ROUTE_SETTINGS) {
                                SettingsScreen(
                                    settings = settings,
                                    accounts = accounts,
                                    accountStates = accountStates,
                                    recordings = recordings,
                                    playingRecordingPath = playingRecordingPath,
                                    diagnosticLogs = diagnosticLogs,
                                    isKeystoreReady = viewModel.isKeystoreReady(),
                                    isAnalyticsEnabled = viewModel.isAnalyticsEnabled(),
                                    isAnalyticsMeasurementConfigured = viewModel.isAnalyticsMeasurementConfigured(),
                                    isDefaultDialer = isDefaultDialer,
                                    onNavigateBack = { navController.popBackStack() },
                                    onOpenAccounts = { navController.navigate(ROUTE_ACCOUNTS) },
                                    onRequestDefaultDialer = ::requestDefaultDialerRole,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onRefreshRecordings = viewModel::refreshRecordings,
                                    onTogglePlayRecording = viewModel::togglePlayRecording,
                                    onDeleteRecording = viewModel::deleteRecording,
                                    onRegisterPushGateway = viewModel::registerWithPushGateway,
                                    onClearCredentials = viewModel::clearAllEncryptedCredentials,
                                    onClearDiagnostics = viewModel::clearDiagnosticLogs
                                )
                            }

                            composable(ROUTE_ACCOUNTS) {
                                AccountsScreen(
                                    accounts = accounts,
                                    accountStates = accountStates,
                                    defaultStunServer = settings.defaultStunServer,
                                    diagnosticLogs = diagnosticLogs,
                                    loadExistingPassword = viewModel::getSavedPassword,
                                    onNavigateBack = { navController.popBackStack() },
                                    onSaveAccount = viewModel::saveAccount,
                                    onToggleEnabled = viewModel::toggleAccountEnabled,
                                    onSetDefault = viewModel::setDefaultAccount,
                                    onDeleteAccount = viewModel::deleteAccount,
                                    onReregisterAll = viewModel::reregisterAllAccounts,
                                    onReregisterAccount = viewModel::reregisterAccount
                                )
                            }
                        }
                    }
                }
            }

            // Samsung One UI Contact Detail screen (from Keypad suggestions or Contacts)
            AnimatedVisibility(
                visible = selectedContactForDetail != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                selectedContactForDetail?.let { contact ->
                    ContactDetailScreen(
                        contact = contact,
                        history = history,
                        onNavigateBack = { selectedContactForDetail = null },
                        onCallClick = { number -> openMakeCallsWith(number) },
                        onSipVideoCall = { number ->
                            launchWithSipPermissions(needsVideo = true) {
                                viewModel.placeSipCall(targetOverride = number, isVideo = true)
                            }
                        },
                        onLoadToDialer = { number ->
                            selectedContactForDetail = null
                            viewModel.setDialInput(number)
                            navigateTo(ROUTE_DIALER)
                        }
                    )
                }
            }

            // Samsung One UI "Make calls with" bottom picker showing SIM 1, SIM 2 & SIP accounts
            pendingCallTarget?.let { target ->
                MakeCallsWithSheet(
                    targetNumber = target,
                    simSlots = simSlots,
                    hasPhonePermission = hasPhoneStatePermission,
                    isNetworkOnline = isNetworkOnline,
                    accounts = accounts,
                    accountStates = accountStates,
                    onSelectSim = { slot ->
                        launchWithSimPermissions {
                            viewModel.placeSimCall(targetOverride = target, simSlot = slot)
                        }
                    },
                    onRequestPhonePermission = {
                        launchWithSimPermissions {
                            pendingCallTarget = target
                        }
                    },
                    onSelectSip = { account, isVideo ->
                        launchWithSipPermissions(needsVideo = isVideo) {
                            viewModel.placeSipCall(
                                targetOverride = target,
                                accountIdOverride = account.id,
                                isVideo = isVideo
                            )
                        }
                    },
                    onAddSipAccount = {
                        navController.navigate(ROUTE_ACCOUNTS)
                    },
                    onDismiss = { pendingCallTarget = null }
                )
            }

            // Full-screen Active / Incoming Call Overlay (handles both SIP & SIM calls)
            AnimatedVisibility(
                visible = activeCall != null && activeCall?.state != CallState.ENDED,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                activeCall?.let { call ->
                    ActiveCallScreen(
                        call = call,
                        heldCalls = heldCalls,
                        currentAudioRoute = currentAudioRoute,
                        availableAudioRoutes = availableAudioRoutes,
                        recordingConsentAccepted = settings.recordingConsentAccepted,
                        hasCameraPermission = hasCameraPermission,
                        onRequestCameraPermission = {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onAnswerCall = { video ->
                            if (call.isSimCall) {
                                viewModel.answerIncomingCall(false)
                            } else {
                                launchWithSipPermissions(needsVideo = video) {
                                    viewModel.answerIncomingCall(video)
                                }
                            }
                        },
                        onRejectCall = viewModel::rejectIncomingCall,
                        onEndCall = viewModel::endActiveCall,
                        onToggleMute = viewModel::toggleMute,
                        onToggleHold = viewModel::toggleHold,
                        onToggleSpeakerphone = viewModel::toggleSpeakerphone,
                        onSelectAudioRoute = viewModel::setAudioRoute,
                        onSendDtmf = viewModel::sendInCallDtmf,
                        onToggleVideoMute = viewModel::toggleVideoMute,
                        onToggleCameraFacing = viewModel::toggleCameraFacing,
                        onToggleRecording = viewModel::toggleCallRecording,
                        onAcceptRecordingConsentAndStart = viewModel::acceptRecordingConsentAndStart,
                        onBlindTransfer = viewModel::performBlindTransfer,
                        onAttendedTransfer = viewModel::performAttendedTransfer
                    )
                }
            }
        }
    }
}

@Composable
private fun OneUiBottomTabBar(
    currentRoute: String,
    onSelectTab: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .height(54.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NAV_DESTINATIONS.forEach { dest ->
            val selected = currentRoute == dest.route
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectTab(dest.route) }
                    .testTag("nav_${dest.route}"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = dest.label,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(if (selected) 56.dp else 0.dp)
                            .height(2.5.dp)
                            .background(
                                color = if (selected) MaterialTheme.colorScheme.onSurface else androidx.compose.ui.graphics.Color.Transparent,
                                shape = RoundedCornerShape(999.dp)
                            )
                    )
                }
            }
        }
    }
}
