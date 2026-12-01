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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
import com.example.ui.theme.GlassNavDestination
import com.example.ui.theme.LiquidGlassBackdrop
import com.example.ui.theme.LiquidGlassFloatingNavBar
import com.example.ui.theme.MySoftphoneTheme
import com.example.ui.theme.glassContainerColor
import kotlinx.coroutines.launch

const val ROUTE_DIALER = "dialer"
const val ROUTE_HISTORY = "history"
const val ROUTE_CONTACTS = "contacts"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_ACCOUNTS = "accounts"

private val NAV_DESTINATIONS = listOf(
    GlassNavDestination(ROUTE_DIALER, "Keypad", Icons.Filled.Dialpad, Icons.Outlined.Dialpad),
    GlassNavDestination(ROUTE_HISTORY, "Recents", Icons.Filled.History, Icons.Outlined.History),
    GlassNavDestination(ROUTE_CONTACTS, "Contacts", Icons.Filled.Contacts, Icons.Outlined.Contacts)
)

@Composable
fun MySoftphoneRoot(viewModel: SoftphoneViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val accountStates by viewModel.accountStates.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val hasContactsPermission by viewModel.hasContactsPermission.collectAsStateWithLifecycle()
    val hasCallLogPermission by viewModel.hasCallLogPermission.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val heldCalls by viewModel.heldCalls.collectAsStateWithLifecycle()
    val currentAudioRoute by viewModel.currentAudioRoute.collectAsStateWithLifecycle()
    val availableAudioRoutes by viewModel.availableAudioRoutes.collectAsStateWithLifecycle()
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

    val callLogPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val readGranted = results[Manifest.permission.READ_CALL_LOG]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED)
        val writeGranted = results[Manifest.permission.WRITE_CALL_LOG]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) == PackageManager.PERMISSION_GRANTED)
        viewModel.onCallLogPermissionUpdated(readGranted, writeGranted)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val simAnswerMicPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.retryAutoRecordActiveCall()
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Allow Microphone permission for automatic call recording.")
            }
        }
    }

    val sipCallPermissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] ?: hasCameraPermission
        val readLogGranted = results[Manifest.permission.READ_CALL_LOG]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED)
        val writeLogGranted = results[Manifest.permission.WRITE_CALL_LOG]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) == PackageManager.PERMISSION_GRANTED)
        viewModel.onCallLogPermissionUpdated(readLogGranted, writeLogGranted)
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
        val readLogGranted = results[Manifest.permission.READ_CALL_LOG]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED)
        val writeLogGranted = results[Manifest.permission.WRITE_CALL_LOG]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) == PackageManager.PERMISSION_GRANTED)
        viewModel.onCallLogPermissionUpdated(readLogGranted, writeLogGranted)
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
        val readLogGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        val writeLogGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onCallLogPermissionUpdated(readLogGranted, writeLogGranted)
        coroutineScope.launch {
            if (SimCallManager.isDefaultDialer(context)) {
                snackbarHostState.showSnackbar("PI Phone is now your primary Phone dialer.")
                if (!readLogGranted || !writeLogGranted) {
                    callLogPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_CALL_LOG,
                            Manifest.permission.WRITE_CALL_LOG
                        )
                    )
                }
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
                val readLogGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_CALL_LOG
                ) == PackageManager.PERMISSION_GRANTED
                val writeLogGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_CALL_LOG
                ) == PackageManager.PERMISSION_GRANTED
                viewModel.onCallLogPermissionUpdated(readLogGranted, writeLogGranted)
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
        val readLogGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        val writeLogGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onCallLogPermissionUpdated(readLogGranted, writeLogGranted)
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
            add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.WRITE_CALL_LOG)
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        val coreMissing = missing.any {
            it == Manifest.permission.RECORD_AUDIO || (needsVideo && it == Manifest.permission.CAMERA)
        }
        if (missing.isEmpty()) {
            action()
        } else if (!coreMissing) {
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
            add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.WRITE_CALL_LOG)
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        val coreMissing = missing.any {
            it == Manifest.permission.CALL_PHONE || it == Manifest.permission.READ_PHONE_STATE
        }
        if (missing.isEmpty() || !coreMissing) {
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
                val recentNumber = viewModel.callHistory.value.firstOrNull()
                    ?.remoteNumberOrUri
                    ?.removePrefix("tel:")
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

        LiquidGlassBackdrop(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useRail && showMainTabs) {
                            LiquidGlassFloatingNavBar(
                                destinations = NAV_DESTINATIONS,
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
                            NavigationRail(
                                containerColor = glassContainerColor(elevated = false)
                            ) {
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
                            enterTransition = { fadeIn(tween(180)) },
                            exitTransition = { fadeOut(tween(130)) },
                            popEnterTransition = { fadeIn(tween(180)) },
                            popExitTransition = { fadeOut(tween(130)) },
                            modifier = Modifier.weight(1f)
                        ) {
                            composable(ROUTE_DIALER) {
                                val dialInput by viewModel.dialInput.collectAsStateWithLifecycle()
                                DialerScreen(
                                    dialInput = dialInput,
                                    contacts = contacts,
                                    accounts = accounts,
                                    accountStates = accountStates,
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
                                val history by viewModel.callHistory.collectAsStateWithLifecycle()
                                HistoryScreen(
                                    history = history,
                                    contacts = contacts,
                                    isDefaultDialer = isDefaultDialer,
                                    hasCallLogPermission = hasCallLogPermission,
                                    onRequestCallLogPermission = {
                                        callLogPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.READ_CALL_LOG,
                                                Manifest.permission.WRITE_CALL_LOG
                                            )
                                        )
                                    },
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
                                val recordings by viewModel.recordings.collectAsStateWithLifecycle()
                                val playingRecordingPath by viewModel.playingRecordingPath.collectAsStateWithLifecycle()
                                val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
                                SettingsScreen(
                                    settings = settings,
                                    accounts = accounts,
                                    accountStates = accountStates,
                                    recordings = recordings,
                                    playingRecordingPath = playingRecordingPath,
                                    diagnosticLogs = diagnosticLogs,
                                    isKeystoreReady = viewModel.isKeystoreReady(),
                                    onNavigateBack = { navController.popBackStack() },
                                    onOpenAccounts = { navController.navigate(ROUTE_ACCOUNTS) },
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
                                val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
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
                                    onReregisterAccount = viewModel::reregisterAccount,
                                    onFetchBalance = { acc -> viewModel.fetchAccountBalance(acc, silent = false) },
                                    onSavePortalBalance = viewModel::updateAccountBalanceFromPortal
                                )
                            }
                        }
                    }
                }
            }

            // Contact Detail overlay screen
            AnimatedVisibility(
                visible = selectedContactForDetail != null,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(140))
            ) {
                selectedContactForDetail?.let { contact ->
                    val history by viewModel.callHistory.collectAsStateWithLifecycle()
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

            // "Make calls with" bottom picker showing SIM 1, SIM 2 & SIP accounts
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
                                val micGranted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (settings.recordingEnabled && !micGranted) {
                                    simAnswerMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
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
