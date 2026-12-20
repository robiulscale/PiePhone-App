package com.example.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telecom.TelecomManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import com.example.BuildConfig
import com.example.core.model.CallState
import com.example.core.model.DeviceContact
import com.example.remote.InAppUpdateManager
import com.example.remote.InAppUpdateState
import com.example.remote.ProFeature
import com.example.remote.RemoteBannerPrefs
import com.example.remote.isFeatureLocked
import com.example.telecom.SimCallManager
import com.example.ui.accounts.AccountsScreen
import com.example.ui.accounts.DEFAULT_AMARIP_PORTAL_URL
import com.example.ui.admin.AdminPanelDialog
import com.example.ui.calling.ActiveCallScreen
import com.example.ui.components.MakeCallsWithSheet
import com.example.ui.components.ProPaywallDialog
import com.example.ui.contacts.ContactDetailScreen
import com.example.ui.contacts.ContactsScreen
import com.example.ui.dialer.DialerScreen
import com.example.ui.history.HistoryScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.GlassNavDestination
import com.example.ui.theme.LiquidGlassBackdrop
import com.example.ui.theme.LiquidGlassFloatingNavBar
import com.example.ui.theme.MySoftphoneTheme
import com.example.ui.theme.glassBorderBrush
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
    val remoteConfig by viewModel.remoteConfig.collectAsStateWithLifecycle()
    val publishedNotices by viewModel.publishedNotices.collectAsStateWithLifecycle()
    val socialLinks by viewModel.socialLinks.collectAsStateWithLifecycle()
    val unreadMissedCount by viewModel.unreadMissedCount.collectAsStateWithLifecycle()
    val hasProAccess by viewModel.hasProAccess.collectAsStateWithLifecycle()
    val isAdminSignedIn by viewModel.isAdminSignedIn.collectAsStateWithLifecycle()
    val isPublisherDevice by viewModel.isPublisherDevice.collectAsStateWithLifecycle()
    val isAdminOrPublisher = isAdminSignedIn || isPublisherDevice
    val savedProLicenseKey by viewModel.savedProLicenseKey.collectAsStateWithLifecycle()
    val deviceInstallId by viewModel.deviceInstallId.collectAsStateWithLifecycle()
    val inAppUpdateState by viewModel.inAppUpdateState.collectAsStateWithLifecycle()
    val pendingInAppUpdateTrigger by viewModel.pendingInAppUpdateTrigger.collectAsStateWithLifecycle()
    val pendingInAppUpdateUrl by viewModel.pendingInAppUpdateUrl.collectAsStateWithLifecycle()

    val isFullAppLocked = remember(remoteConfig, hasProAccess) {
        remoteConfig.isFeatureLocked(ProFeature.FULL_APP, hasProAccess)
    }
    val isSipCallsLocked = remember(remoteConfig, hasProAccess) {
        remoteConfig.isFeatureLocked(ProFeature.SIP_CALLS, hasProAccess)
    }
    val isVideoCallsLocked = remember(remoteConfig, hasProAccess) {
        remoteConfig.isFeatureLocked(ProFeature.VIDEO_CALLS, hasProAccess)
    }
    val isRecordingLocked = remember(remoteConfig, hasProAccess) {
        remoteConfig.isFeatureLocked(ProFeature.CALL_RECORDING, hasProAccess)
    }
    val isPortalLocked = remember(remoteConfig, hasProAccess) {
        remoteConfig.isFeatureLocked(ProFeature.BALANCE_PORTAL, hasProAccess)
    }

    var activePaywallFeature by remember { mutableStateOf<ProFeature?>(null) }
    var showProStatusDialog by remember { mutableStateOf(false) }
    var showAdminFromPaywall by remember { mutableStateOf(false) }

    var bannerClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var dismissedNoticesMap by remember {
        mutableStateOf(RemoteBannerPrefs.getDismissedNotices(context))
    }
    var dismissedAnnouncement by remember {
        mutableStateOf(RemoteBannerPrefs.getDismissedAnnouncement(context))
    }
    var dismissedUpdate by remember {
        mutableStateOf(RemoteBannerPrefs.getDismissedUpdate(context))
    }
    var dismissedMaintenance by remember {
        mutableStateOf(RemoteBannerPrefs.getDismissedMaintenance(context))
    }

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
                snackbarHostState.showSnackbar("Pi Phone is now your primary Phone dialer.")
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
                viewModel.keepPortalSessionAliveIfNeeded()
                viewModel.refreshRecordings()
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

    LaunchedEffect(Unit) {
        viewModel.proPaywallRequest.collect { feature ->
            activePaywallFeature = feature
        }
    }

    LaunchedEffect(remoteConfig, hasProAccess) {
        val current = activePaywallFeature
        if (current != null && !remoteConfig.isFeatureLocked(current, hasProAccess)) {
            activePaywallFeature = null
        }
    }

    MySoftphoneTheme(themeMode = settings.themeMode) {
        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_DIALER
        val showMainTabs = currentRoute in listOf(ROUTE_DIALER, ROUTE_HISTORY, ROUTE_CONTACTS)

        LaunchedEffect(currentRoute) {
            viewModel.trackScreen(currentRoute)
            if (currentRoute == ROUTE_HISTORY) {
                viewModel.onRecentsViewed()
            }
        }

        LaunchedEffect(pendingInAppUpdateTrigger, pendingInAppUpdateUrl, remoteConfig) {
            val cfg = remoteConfig
            if (pendingInAppUpdateTrigger) {
                val directUrl = pendingInAppUpdateUrl
                if (!directUrl.isNullOrBlank() && directUrl.startsWith("http", ignoreCase = true)) {
                    viewModel.consumeInAppUpdateTrigger()
                    viewModel.startInAppUpdate(
                        directUrl,
                        cfg?.latestVersionName ?: BuildConfig.VERSION_NAME
                    )
                } else if (cfg != null &&
                    cfg.latestVersionCode > BuildConfig.VERSION_CODE &&
                    cfg.updateUrl.startsWith("http", ignoreCase = true)
                ) {
                    viewModel.consumeInAppUpdateTrigger()
                    viewModel.startInAppUpdate(cfg.updateUrl, cfg.latestVersionName)
                }
            }
        }

        val latestRoute by rememberUpdatedState(currentRoute)
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    bannerClockMs = System.currentTimeMillis()
                    viewModel.onAppCheckedFromLauncher(viewingRecents = latestRoute == ROUTE_HISTORY)
                    viewModel.onAppResumedForUpdate()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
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

        LaunchedEffect(Unit) {
            viewModel.openRecentsTrigger.collect {
                navigateTo(ROUTE_HISTORY)
                viewModel.onRecentsViewed()
            }
        }

        val navDestinations = remember(unreadMissedCount) {
            NAV_DESTINATIONS.map { dest ->
                if (dest.route == ROUTE_HISTORY) {
                    dest.copy(badgeCount = unreadMissedCount)
                } else {
                    dest
                }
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
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useRail && showMainTabs) {
                            LiquidGlassFloatingNavBar(
                                destinations = navDestinations,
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
                                navDestinations.forEach { dest ->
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
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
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
                                        if (isSipCallsLocked) {
                                            activePaywallFeature = ProFeature.SIP_CALLS
                                        } else if (isVideoCallsLocked) {
                                            activePaywallFeature = ProFeature.VIDEO_CALLS
                                        } else {
                                            launchWithSipPermissions(needsVideo = true) {
                                                viewModel.placeSipCall(targetOverride = number, isVideo = true)
                                            }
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
                                    remoteConfig = remoteConfig,
                                    socialLinks = socialLinks,
                                    hasProAccess = hasProAccess,
                                    savedProLicenseKey = savedProLicenseKey,
                                    isRecordingLocked = isRecordingLocked,
                                    onOpenProDialog = { showProStatusDialog = true },
                                    onRecordingLocked = { activePaywallFeature = ProFeature.CALL_RECORDING },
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
                                    remotePortalUrl = remoteConfig?.portalUrl?.takeIf { it.startsWith("http") }
                                        ?: DEFAULT_AMARIP_PORTAL_URL,
                                    balanceCheckerVisible = remoteConfig?.balanceCheckerVisible != false,
                                    isSipCallsLocked = isSipCallsLocked,
                                    isPortalLocked = isPortalLocked,
                                    onSipCallsLocked = { activePaywallFeature = ProFeature.SIP_CALLS },
                                    onPortalLocked = { activePaywallFeature = ProFeature.BALANCE_PORTAL },
                                    diagnosticLogs = diagnosticLogs,
                                    loadExistingPassword = viewModel::getSavedPassword,
                                    hasSavedPortalCredentials = viewModel::hasSavedPortalCredentials,
                                    loadPortalCredentials = viewModel::getSavedPortalCredentials,
                                    onSavePortalCredentials = viewModel::savePortalCredentials,
                                    onClearPortalCredentials = viewModel::clearPortalCredentials,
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
                            if (isSipCallsLocked) {
                                activePaywallFeature = ProFeature.SIP_CALLS
                            } else if (isVideoCallsLocked) {
                                activePaywallFeature = ProFeature.VIDEO_CALLS
                            } else {
                                launchWithSipPermissions(needsVideo = true) {
                                    viewModel.placeSipCall(targetOverride = number, isVideo = true)
                                }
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
                        if (isSipCallsLocked) {
                            activePaywallFeature = ProFeature.SIP_CALLS
                        } else if (isVideo && isVideoCallsLocked) {
                            activePaywallFeature = ProFeature.VIDEO_CALLS
                        } else {
                            launchWithSipPermissions(needsVideo = isVideo) {
                                viewModel.placeSipCall(
                                    targetOverride = target,
                                    accountIdOverride = account.id,
                                    isVideo = isVideo
                                )
                            }
                        }
                    },
                    onAddSipAccount = {
                        if (isSipCallsLocked) {
                            activePaywallFeature = ProFeature.SIP_CALLS
                        } else {
                            navController.navigate(ROUTE_ACCOUNTS)
                        }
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
                        voiceChangerVisible = remoteConfig?.voiceChangerVisible != false,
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
                        onSelectVoicePreset = viewModel::setVoicePreset,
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

            val hasOngoingCall = activeCall != null && activeCall?.state != CallState.ENDED
            if (!hasOngoingCall && !showAdminFromPaywall) {
                fun openUrlExternally(url: String) {
                    if (!url.startsWith("http://", ignoreCase = true) &&
                        !url.startsWith("https://", ignoreCase = true)
                    ) {
                        return
                    }
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    }
                }

                val cfg = remoteConfig
                val latestNotice = publishedNotices.firstOrNull { it.published }
                val latestNoticeToken = latestNotice?.let { RemoteBannerPrefs.noticeToken(it) }
                val announcementSig = if (cfg != null && cfg.announcementEnabled) {
                    "${cfg.announcementTitle}|${cfg.announcementBody}|${cfg.announcementUrl}"
                } else {
                    null
                }
                val maintenanceSig = if (cfg != null && cfg.maintenanceEnabled) {
                    cfg.maintenanceMessage.ifBlank { "default" }
                } else {
                    null
                }

                val updateSig = if (cfg != null && cfg.latestVersionCode > BuildConfig.VERSION_CODE) {
                    "${cfg.latestVersionCode}|${cfg.updateTitle}|${cfg.updateMessage}|${cfg.updateUrl}"
                } else {
                    null
                }

                when {
                    cfg != null &&
                        cfg.maintenanceEnabled &&
                        maintenanceSig != null &&
                        !RemoteBannerPrefs.isWithinCooldown(maintenanceSig, dismissedMaintenance, bannerClockMs) -> {
                        CenterRemoteModalBanner(
                            icon = Icons.Filled.Build,
                            badgeText = "Maintenance",
                            title = "Service Maintenance",
                            body = cfg.maintenanceMessage.ifBlank {
                                "Pi Phone services are undergoing scheduled maintenance."
                            },
                            primaryLabel = "Continue",
                            onPrimary = {
                                val now = System.currentTimeMillis()
                                bannerClockMs = now
                                dismissedMaintenance = RemoteBannerPrefs.markMaintenanceDismissed(
                                    context,
                                    maintenanceSig,
                                    now
                                )
                            },
                            skipLabel = null,
                            onSkip = null,
                            showAdminButton = isAdminOrPublisher,
                            onOpenAdmin = { showAdminFromPaywall = true }
                        )
                    }

                    inAppUpdateState !is InAppUpdateState.Idle -> {
                        val updateState = inAppUpdateState
                        val isDownloadingNow = updateState is InAppUpdateState.Resolving ||
                            updateState is InAppUpdateState.Downloading
                        val primaryButtonLabel = when (updateState) {
                            is InAppUpdateState.Resolving -> "Preparing…"
                            is InAppUpdateState.Downloading ->
                                updateState.progressPercent?.let { "Downloading $it%" } ?: "Downloading…"
                            is InAppUpdateState.ReadyToInstall -> "Install Update"
                            is InAppUpdateState.Error -> "Retry Update"
                            else -> "Update"
                        }
                        val primaryButtonIcon = when (updateState) {
                            is InAppUpdateState.ReadyToInstall -> Icons.Filled.SystemUpdate
                            is InAppUpdateState.Error -> Icons.Filled.Refresh
                            else -> Icons.Filled.Download
                        }
                        CenterRemoteModalBanner(
                            icon = Icons.Filled.SystemUpdate,
                            badgeText = when (updateState) {
                                is InAppUpdateState.Downloading -> "Updating"
                                is InAppUpdateState.ReadyToInstall -> "Ready"
                                else -> "Update"
                            },
                            title = when (updateState) {
                                is InAppUpdateState.ReadyToInstall -> "Update Ready to Install"
                                is InAppUpdateState.Error -> "Update Download Failed"
                                else -> "Downloading Pi Phone Update"
                            },
                            body = when (updateState) {
                                is InAppUpdateState.ReadyToInstall ->
                                    "Tap Install Update to upgrade Pi Phone right here without opening any browser."
                                is InAppUpdateState.Error -> updateState.message
                                else -> "Please wait while Pi Phone downloads and prepares your update inside the app."
                            },
                            primaryLabel = primaryButtonLabel,
                            primaryIcon = primaryButtonIcon,
                            primaryEnabled = !isDownloadingNow,
                            onPrimary = {
                                when (updateState) {
                                    is InAppUpdateState.ReadyToInstall -> viewModel.installDownloadedUpdate()
                                    is InAppUpdateState.Error -> viewModel.retryInAppUpdate()
                                    else -> Unit
                                }
                            },
                            skipLabel = if (isDownloadingNow) "Cancel" else "Close",
                            onSkip = { viewModel.cancelInAppUpdate() },
                            inAppUpdateState = updateState,
                            showAdminButton = false,
                            onOpenAdmin = { showAdminFromPaywall = true }
                        )
                    }

                    cfg != null &&
                        updateSig != null &&
                        !isAdminOrPublisher &&
                        (
                            cfg.forceUpdate ||
                                pendingInAppUpdateTrigger ||
                                !RemoteBannerPrefs.isWithinCooldown(updateSig, dismissedUpdate, bannerClockMs)
                            ) -> {
                        val hasLink = cfg.updateUrl.startsWith("http", ignoreCase = true)
                        val canSkip = !cfg.forceUpdate
                        CenterRemoteModalBanner(
                            icon = Icons.Filled.SystemUpdate,
                            badgeText = "v${cfg.latestVersionName}",
                            title = cfg.updateTitle.ifBlank {
                                "Pi Phone v${cfg.latestVersionName} Update Available"
                            },
                            body = cfg.updateMessage.ifBlank {
                                "A new version of Pi Phone is ready. Please update to continue using Pi Phone."
                            },
                            primaryLabel = if (hasLink) "Update Now" else null,
                            primaryIcon = Icons.Filled.Download,
                            primaryEnabled = true,
                            onPrimary = {
                                if (hasLink) {
                                    viewModel.startInAppUpdate(cfg.updateUrl, cfg.latestVersionName)
                                }
                            },
                            skipLabel = if (canSkip) "Skip" else null,
                            onSkip = if (canSkip) {
                                {
                                    val now = System.currentTimeMillis()
                                    bannerClockMs = now
                                    dismissedUpdate = RemoteBannerPrefs.markUpdateDismissed(
                                        context,
                                        updateSig,
                                        now
                                    )
                                }
                            } else {
                                null
                            },
                            inAppUpdateState = InAppUpdateState.Idle,
                            showAdminButton = false,
                            onOpenAdmin = { showAdminFromPaywall = true }
                        )
                    }

                    latestNotice != null &&
                        latestNoticeToken != null &&
                        !RemoteBannerPrefs.isNoticeWithinCooldown(dismissedNoticesMap, latestNoticeToken, bannerClockMs) -> {
                        val hasLink = latestNotice.actionUrl.startsWith("http", ignoreCase = true)
                        val buttonText = latestNotice.actionLabel.ifBlank { "Open" }
                        val forceInAppUpdater = buttonText.equals("Update", ignoreCase = true) ||
                            InAppUpdateManager.isDirectInAppUpdateUrl(latestNotice.actionUrl)
                        CenterRemoteModalBanner(
                            icon = Icons.Filled.NotificationsActive,
                            badgeText = if (latestNotice.priority == "urgent") "Important" else "Notice",
                            title = latestNotice.title,
                            body = latestNotice.body,
                            primaryLabel = if (hasLink) buttonText else null,
                            onPrimary = {
                                if (hasLink) {
                                    if (forceInAppUpdater) {
                                        viewModel.startInAppUpdate(
                                            latestNotice.actionUrl,
                                            cfg?.latestVersionName ?: BuildConfig.VERSION_NAME
                                        )
                                    } else {
                                        openUrlExternally(latestNotice.actionUrl)
                                    }
                                }
                                val now = System.currentTimeMillis()
                                bannerClockMs = now
                                dismissedNoticesMap = RemoteBannerPrefs.markNoticeDismissed(
                                    context,
                                    latestNoticeToken,
                                    now
                                )
                            },
                            skipLabel = if (hasLink) "Skip" else "Close",
                            onSkip = {
                                val now = System.currentTimeMillis()
                                bannerClockMs = now
                                dismissedNoticesMap = RemoteBannerPrefs.markNoticeDismissed(
                                    context,
                                    latestNoticeToken,
                                    now
                                )
                            },
                            showAdminButton = isAdminOrPublisher,
                            onOpenAdmin = { showAdminFromPaywall = true }
                        )
                    }

                    cfg != null &&
                        cfg.announcementEnabled &&
                        announcementSig != null &&
                        inAppUpdateState is InAppUpdateState.Idle &&
                        !RemoteBannerPrefs.isWithinCooldown(announcementSig, dismissedAnnouncement, bannerClockMs) &&
                        (cfg.announcementTitle.isNotBlank() || cfg.announcementBody.isNotBlank()) -> {
                        val hasLink = cfg.announcementUrl.startsWith("http")
                        CenterRemoteModalBanner(
                            icon = Icons.Filled.NotificationsActive,
                            badgeText = "Announcement",
                            title = cfg.announcementTitle.ifBlank { "Pi Phone Notice" },
                            body = cfg.announcementBody,
                            primaryLabel = if (hasLink) cfg.announcementActionLabel.ifBlank { "Open" } else null,
                            onPrimary = {
                                if (hasLink) {
                                    if (InAppUpdateManager.isDirectInAppUpdateUrl(cfg.announcementUrl)) {
                                        viewModel.startInAppUpdate(
                                            cfg.announcementUrl,
                                            cfg.latestVersionName
                                        )
                                    } else {
                                        openUrlExternally(cfg.announcementUrl)
                                    }
                                }
                                val now = System.currentTimeMillis()
                                bannerClockMs = now
                                dismissedAnnouncement = RemoteBannerPrefs.markAnnouncementDismissed(
                                    context,
                                    announcementSig,
                                    now
                                )
                            },
                            skipLabel = if (hasLink) "Skip" else "Close",
                            onSkip = {
                                val now = System.currentTimeMillis()
                                bannerClockMs = now
                                dismissedAnnouncement = RemoteBannerPrefs.markAnnouncementDismissed(
                                    context,
                                    announcementSig,
                                    now
                                )
                            },
                            showAdminButton = isAdminOrPublisher,
                            onOpenAdmin = { showAdminFromPaywall = true }
                        )
                    }

                    inAppUpdateState !is InAppUpdateState.Idle -> {
                        val updateState = inAppUpdateState
                        val isDownloadingNow = updateState is InAppUpdateState.Resolving ||
                            updateState is InAppUpdateState.Downloading
                        val primaryLabel = when (updateState) {
                            is InAppUpdateState.Resolving -> "Preparing…"
                            is InAppUpdateState.Downloading ->
                                updateState.progressPercent?.let { "Downloading $it%" } ?: "Downloading…"
                            is InAppUpdateState.ReadyToInstall -> "Install"
                            is InAppUpdateState.Error -> "Retry"
                            InAppUpdateState.Idle -> null
                        }
                        CenterRemoteModalBanner(
                            icon = Icons.Filled.SystemUpdate,
                            badgeText = "In-App Update",
                            title = "Pi Phone Update",
                            body = "Downloading and installing directly inside Pi Phone.",
                            primaryLabel = primaryLabel,
                            primaryIcon = when (updateState) {
                                is InAppUpdateState.ReadyToInstall -> Icons.Filled.SystemUpdate
                                is InAppUpdateState.Error -> Icons.Filled.Refresh
                                else -> Icons.Filled.Download
                            },
                            primaryEnabled = !isDownloadingNow,
                            onPrimary = {
                                when (updateState) {
                                    is InAppUpdateState.ReadyToInstall -> viewModel.installDownloadedUpdate()
                                    is InAppUpdateState.Error -> viewModel.retryInAppUpdate()
                                    else -> Unit
                                }
                            },
                            skipLabel = if (isDownloadingNow) "Cancel" else "Close",
                            onSkip = { viewModel.cancelInAppUpdate() },
                            inAppUpdateState = updateState,
                            showAdminButton = false,
                            onOpenAdmin = { showAdminFromPaywall = true }
                        )
                    }
                }
            }

            if (isFullAppLocked && !hasOngoingCall && !showAdminFromPaywall) {
                ProPaywallDialog(
                    feature = ProFeature.FULL_APP,
                    config = remoteConfig,
                    hasProAccess = hasProAccess,
                    savedLicenseKey = savedProLicenseKey,
                    deviceInstallId = deviceInstallId,
                    dismissible = false,
                    onActivateKey = viewModel::activateProLicense,
                    onRemoveKey = viewModel::clearProLicense,
                    onOpenAdmin = { showAdminFromPaywall = true },
                    onDismiss = {}
                )
            } else {
                val modalFeature = activePaywallFeature
                if (modalFeature != null) {
                    ProPaywallDialog(
                        feature = modalFeature,
                        config = remoteConfig,
                        hasProAccess = hasProAccess,
                        savedLicenseKey = savedProLicenseKey,
                        deviceInstallId = deviceInstallId,
                        dismissible = true,
                        onActivateKey = viewModel::activateProLicense,
                        onRemoveKey = viewModel::clearProLicense,
                        onOpenAdmin = null,
                        onDismiss = { activePaywallFeature = null }
                    )
                } else if (showProStatusDialog) {
                    ProPaywallDialog(
                        feature = ProFeature.FULL_APP,
                        config = remoteConfig,
                        hasProAccess = hasProAccess,
                        savedLicenseKey = savedProLicenseKey,
                        deviceInstallId = deviceInstallId,
                        dismissible = true,
                        onActivateKey = viewModel::activateProLicense,
                        onRemoveKey = viewModel::clearProLicense,
                        onOpenAdmin = null,
                        onDismiss = { showProStatusDialog = false }
                    )
                }
            }

            if (showAdminFromPaywall) {
                AdminPanelDialog(
                    onDismiss = { showAdminFromPaywall = false }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CenterRemoteModalBanner(
    icon: ImageVector,
    badgeText: String,
    title: String,
    body: String,
    primaryLabel: String?,
    onPrimary: () -> Unit,
    skipLabel: String?,
    onSkip: (() -> Unit)?,
    primaryIcon: ImageVector = Icons.AutoMirrored.Filled.OpenInNew,
    primaryEnabled: Boolean = true,
    inAppUpdateState: InAppUpdateState = InAppUpdateState.Idle,
    showAdminButton: Boolean = false,
    onOpenAdmin: (() -> Unit)? = null
) {
    var iconTapCount by remember { mutableIntStateOf(0) }
    var lastIconTapMs by remember { mutableLongStateOf(0L) }

    Dialog(
        onDismissRequest = { onSkip?.invoke() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = onSkip != null,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .widthIn(max = 420.dp)
                .testTag("center_remote_banner_dialog"),
            shape = RoundedCornerShape(28.dp),
            color = glassContainerColor(elevated = true, alphaBoost = 0.22f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, glassBorderBrush()),
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                        .then(
                            if (onOpenAdmin != null) {
                                Modifier.combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        val now = System.currentTimeMillis()
                                        if (now - lastIconTapMs > 1800L) {
                                            iconTapCount = 1
                                        } else {
                                            iconTapCount++
                                        }
                                        lastIconTapMs = now
                                        if (iconTapCount >= 5) {
                                            iconTapCount = 0
                                            onOpenAdmin()
                                        }
                                    },
                                    onLongClick = {
                                        iconTapCount = 0
                                        onOpenAdmin()
                                    }
                                )
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                if (badgeText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center
                )
                if (body.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                when (inAppUpdateState) {
                    is InAppUpdateState.Resolving -> {
                        Spacer(modifier = Modifier.height(14.dp))
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Preparing update package…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                    is InAppUpdateState.Downloading -> {
                        Spacer(modifier = Modifier.height(14.dp))
                        val pct = inAppUpdateState.progressPercent
                        if (pct != null) {
                            LinearProgressIndicator(
                                progress = { (pct / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        val downloadedMb = inAppUpdateState.downloadedBytes / (1024f * 1024f)
                        val sizeText = if (inAppUpdateState.totalBytes > 0L) {
                            val totalMb = inAppUpdateState.totalBytes / (1024f * 1024f)
                            String.format("%.1f / %.1f MB", downloadedMb, totalMb)
                        } else {
                            String.format("%.1f MB", downloadedMb)
                        }
                        val pctText = pct?.let { "$it% • " }.orEmpty()
                        Text(
                            text = "Downloading inside app… $pctText$sizeText",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center
                        )
                    }
                    is InAppUpdateState.ReadyToInstall -> {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = if (inAppUpdateState.needsInstallPermission) {
                                "Allow 'Install unknown apps' for Pi Phone, then tap Update."
                            } else {
                                "Download complete! Tap Update to install."
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center
                        )
                    }
                    is InAppUpdateState.Error -> {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = inAppUpdateState.message,
                            style = MaterialTheme.typography.labelMedium,
                            color = CoralDanger,
                            textAlign = TextAlign.Center
                        )
                    }
                    InAppUpdateState.Idle -> Unit
                }

                val hasSkipButton = onSkip != null && !skipLabel.isNullOrBlank()
                val hasPrimaryButton = !primaryLabel.isNullOrBlank()
                if (hasSkipButton || hasPrimaryButton) {
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasSkipButton) {
                            OutlinedButton(
                                onClick = onSkip!!,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("center_banner_skip_button")
                            ) {
                                Text(skipLabel!!, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (hasPrimaryButton) {
                            Button(
                                onClick = onPrimary,
                                enabled = primaryEnabled,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("center_banner_primary_button")
                            ) {
                                Icon(
                                    imageVector = primaryIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(primaryLabel!!, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                if (showAdminButton && onOpenAdmin != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = onOpenAdmin,
                        modifier = Modifier.testTag("center_banner_admin_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Admin Console")
                    }
                }
            }
        }
    }
}
