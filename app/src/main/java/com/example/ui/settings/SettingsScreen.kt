package com.example.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.model.AccountRuntimeState
import com.example.core.model.RecordingItem
import com.example.core.model.RegistrationStatus
import com.example.core.model.SipAccount
import com.example.core.model.SipDiagnosticLog
import com.example.core.model.SoftphoneSettings
import com.example.core.model.ThemeMode
import com.example.core.security.KeystoreSecretStore
import com.example.ui.components.RegistrationStatusPill
import com.example.ui.components.formatCallTimestamp
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono

@Composable
fun SettingsScreen(
    settings: SoftphoneSettings,
    accounts: List<SipAccount>,
    accountStates: Map<Long, AccountRuntimeState>,
    recordings: List<RecordingItem>,
    playingRecordingPath: String?,
    diagnosticLogs: List<SipDiagnosticLog>,
    isKeystoreReady: Boolean,
    isAnalyticsEnabled: Boolean = false,
    isAnalyticsMeasurementConfigured: Boolean = false,
    isDefaultDialer: Boolean,
    onNavigateBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onUpdateSettings: ((SoftphoneSettings) -> SoftphoneSettings) -> Unit,
    onRefreshRecordings: () -> Unit,
    onTogglePlayRecording: (RecordingItem) -> Unit,
    onDeleteRecording: (RecordingItem) -> Unit,
    onRegisterPushGateway: () -> Unit,
    onClearCredentials: () -> Unit,
    onClearDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showRecordingsDialog by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var showSetupGuideDialog by remember { mutableStateOf(false) }
    var stunInput by remember(settings.defaultStunServer) { mutableStateOf(settings.defaultStunServer) }
    var pushUrlInput by remember(settings.pushGatewayUrl) { mutableStateOf(settings.pushGatewayUrl) }
    var pushTokenInput by remember(settings.pushDeviceToken) { mutableStateOf(settings.pushDeviceToken) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("settings_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium
                )
            }

            // SIP Accounts & Balance Card (moved inside Settings)
            val defaultAcc = accounts.firstOrNull { it.isDefaultOutgoing } ?: accounts.firstOrNull()
            val defaultState = defaultAcc?.let { accountStates[it.id] }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAccounts)
                    .testTag("settings_open_accounts_card"),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Router,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SIP Accounts & Balance",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (defaultAcc != null) {
                                "${defaultAcc.accountName} (${accounts.size} total)"
                            } else {
                                "Tap to add or manage SIP accounts"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (defaultState?.accountBalance != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.AccountBalanceWallet,
                                    contentDescription = null,
                                    tint = EmeraldCall,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Balance: ${defaultState.accountBalance}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = EmeraldCall
                                )
                            }
                        }
                    }
                    if (defaultAcc != null) {
                        RegistrationStatusPill(
                            status = defaultState?.status ?: RegistrationStatus.OFFLINE,
                            compact = true
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open SIP Accounts"
                    )
                }
            }

            // Primary Phone App (Default Dialer) Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_default_dialer_card"),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDefaultDialer) {
                        EmeraldCall.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    }
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhoneAndroid,
                            contentDescription = null,
                            tint = if (isDefaultDialer) EmeraldCall else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Primary Phone App (Default Dialer)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (isDefaultDialer) {
                                    "Active • Online calls via SIP, offline calls via SIM"
                                } else {
                                    "Set as default phone app to handle incoming & outgoing SIM calls"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isDefaultDialer) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = EmeraldCall
                            ) {
                                Text(
                                    text = "Default",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    if (!isDefaultDialer) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onRequestDefaultDialer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("request_default_dialer_button")
                        ) {
                            Text("Set as Default Dialer")
                        }
                    }
                }
            }

            // Appearance
            SettingsSectionCard(title = "Appearance") {
                Text("Theme Mode", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onUpdateSettings { it.copy(themeMode = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }

            // Audio & Video
            SettingsSectionCard(title = "Audio & Video Media") {
                SettingsSwitchRow(
                    title = "Acoustic Echo Cancellation (AEC)",
                    subtitle = "Hardware echo cancellation during VoIP calls",
                    checked = settings.echoCancellation,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(echoCancellation = v) } }
                )
                SettingsSwitchRow(
                    title = "Noise Suppression",
                    subtitle = "Filter background ambient noise on microphone",
                    checked = settings.noiseSuppression,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(noiseSuppression = v) } }
                )
                SettingsSwitchRow(
                    title = "Default Speaker for Video Calls",
                    subtitle = "Route audio to speakerphone automatically on video calls",
                    checked = settings.defaultSpeakerForVideo,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(defaultSpeakerForVideo = v) } }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text("Preferred Audio Codec", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("PCMU", "PCMA", "Opus").forEach { codec ->
                        FilterChip(
                            selected = settings.preferredAudioCodec == codec,
                            onClick = { onUpdateSettings { it.copy(preferredAudioCodec = codec) } },
                            label = { Text(codec) }
                        )
                    }
                }
            }

            // Network & NAT
            SettingsSectionCard(title = "Network & STUN / NAT") {
                OutlinedTextField(
                    value = stunInput,
                    onValueChange = {
                        stunInput = it
                        onUpdateSettings { s -> s.copy(defaultStunServer = it.trim()) }
                    },
                    label = { Text("Default STUN Server (host:port)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Recording
            SettingsSectionCard(title = "Call Recording") {
                SettingsSwitchRow(
                    title = "Auto-Record Answered Calls",
                    subtitle = "Automatically record when calls connect & save to Recordings/MySoftphone",
                    checked = settings.recordingEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(recordingEnabled = v) } }
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        onRefreshRecordings()
                        showRecordingsDialog = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_recordings_button")
                ) {
                    Icon(Icons.Filled.GraphicEq, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Recordings Library (${recordings.size})")
                }
            }

            // Background Calling & Push Gateway
            SettingsSectionCard(title = "Background & Push Notifications") {
                SettingsSwitchRow(
                    title = "SIP Foreground Service",
                    subtitle = "Keep SIP registration sockets active in background",
                    checked = settings.foregroundServiceEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(foregroundServiceEnabled = v) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = pushUrlInput,
                    onValueChange = {
                        pushUrlInput = it
                        onUpdateSettings { s -> s.copy(pushGatewayUrl = it.trim()) }
                    },
                    label = { Text("Push Coordination Gateway URL") },
                    placeholder = { Text("https://push-gateway.yourdomain.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = pushTokenInput,
                    onValueChange = {
                        pushTokenInput = it
                        onUpdateSettings { s -> s.copy(pushDeviceToken = it.trim()) }
                    },
                    label = { Text("FCM Device Push Token") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRegisterPushGateway,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Register Push")
                    }
                    OutlinedButton(
                        onClick = { showSetupGuideDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Setup Guide")
                    }
                }
            }

            // Security & Diagnostics
            SettingsSectionCard(title = "Security & SIP Diagnostics") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isKeystoreReady) {
                            "${KeystoreSecretStore.keystoreSummary()} Active"
                        } else {
                            "Keystore Unavailable"
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                SettingsSwitchRow(
                    title = "Redact Auth Headers in Logs",
                    subtitle = "Mask Digest response hashes in SIP trace logs",
                    checked = settings.redactSensitiveLogs,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(redactSensitiveLogs = v) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showDiagnosticsDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_sip_diagnostics_button")
                    ) {
                        Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("SIP Logs (${diagnosticLogs.size})")
                    }
                    OutlinedButton(
                        onClick = onClearCredentials,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Clear Secrets", color = MaterialTheme.colorScheme.error)
                    }
                }
                Text(
                    text = when {
                        isAnalyticsEnabled && isAnalyticsMeasurementConfigured ->
                            "Google Analytics (Firebase): Active • Tracking active users & call usage"
                        isAnalyticsEnabled ->
                            "Firebase linked (ai-studio-applet-webapp-2030a) • Enable Google Analytics in Firebase Console > Analytics to see user stats"
                        else ->
                            "Google Analytics (Firebase): Waiting for Play Services"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = "MySoftphone v1.0 • RFC 3261 SIP/SDP/STUN/RTP Engine",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    }

    if (showRecordingsDialog) {
        Dialog(
            onDismissRequest = { showRecordingsDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .widthIn(max = 560.dp)
                    .height(480.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recorded Calls",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { showRecordingsDialog = false }) { Text("Close") }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    if (recordings.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "No call recordings yet. Answered calls auto-record into Recordings/MySoftphone.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(recordings, key = { it.filePath }) { item ->
                                val isPlaying = playingRecordingPath == item.filePath
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { onTogglePlayRecording(item) }) {
                                            Icon(
                                                if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                                contentDescription = if (isPlaying) "Stop" else "Play"
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.fileName, style = MaterialTheme.typography.bodyLarge)
                                            Text(
                                                "${formatCallTimestamp(item.createdAtMs)} • ${item.sizeBytes / 1024} KB",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { onDeleteRecording(item) }) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = "Delete recording",
                                                tint = MaterialTheme.colorScheme.error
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
    }

    if (showDiagnosticsDialog) {
        Dialog(
            onDismissRequest = { showDiagnosticsDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .widthIn(max = 620.dp)
                    .height(540.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Live SIP Diagnostics",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onClearDiagnostics) { Text("Clear") }
                        TextButton(onClick = { showDiagnosticsDialog = false }) { Text("Close") }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    if (diagnosticLogs.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "No SIP packets logged yet. Register an account or place a call.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(diagnosticLogs, key = { it.id }) { log ->
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = "[${log.direction}] ${log.accountName} • ${log.summary}",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = log.rawMessageRedacted.take(450),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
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

    if (showSetupGuideDialog) {
        AlertDialog(
            onDismissRequest = { showSetupGuideDialog = false },
            title = { Text("SIP & Push Provider Guide") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "1. SIP Engine: MySoftphone includes a real Kotlin RFC 3261 SIP/SDP/STUN/RTP (PCMU/PCMA) engine. For Opus/VP8/SRTP hardware offload, swap SipEngine with a PJSUA2 JNI adapter built via Android NDK + OpenSSL.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "2. Push Incoming Calls: Third-party SIP servers (Asterisk/Kamailio/OpenSIPS) must support RFC 8599 or trigger your Node.js push gateway on incoming INVITE to send an FCM high-priority data message that wakes Android.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "3. Credentials: All SIP passwords and TURN secrets are encrypted locally using AndroidKeyStore AES-256-GCM and never written to SQLite in plaintext.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSetupGuideDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
