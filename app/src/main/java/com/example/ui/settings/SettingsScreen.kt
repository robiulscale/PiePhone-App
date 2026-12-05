package com.example.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.audio.CallRecordingStorage
import com.example.core.model.AccountRuntimeState
import com.example.core.model.RecordingItem
import com.example.core.model.RegistrationStatus
import com.example.core.model.SipAccount
import com.example.core.model.SipDiagnosticLog
import com.example.core.model.SoftphoneSettings
import com.example.core.model.ThemeMode
import com.example.remote.RemoteAppConfig
import com.example.remote.RemoteControlRepository
import com.example.remote.SocialLinkItem
import com.example.ui.admin.AdminPanelDialog
import com.example.ui.components.RegistrationStatusPill
import com.example.ui.components.SocialPlatformAvatar
import com.example.ui.components.formatCallTimestamp
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LiquidGlassCircleButton
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.glassBorderBrush
import com.example.ui.theme.glassContainerColor

@Suppress("UNUSED_PARAMETER")
@Composable
fun SettingsScreen(
    settings: SoftphoneSettings,
    accounts: List<SipAccount>,
    accountStates: Map<Long, AccountRuntimeState>,
    recordings: List<RecordingItem>,
    playingRecordingPath: String?,
    diagnosticLogs: List<SipDiagnosticLog>,
    isKeystoreReady: Boolean,
    remoteConfig: RemoteAppConfig? = null,
    socialLinks: List<SocialLinkItem> = emptyList(),
    hasProAccess: Boolean = false,
    savedProLicenseKey: String = "",
    isRecordingLocked: Boolean = false,
    onOpenProDialog: () -> Unit = {},
    onRecordingLocked: () -> Unit = {},
    onNavigateBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onUpdateSettings: ((SoftphoneSettings) -> SoftphoneSettings) -> Unit,
    onRefreshRecordings: () -> Unit,
    onTogglePlayRecording: (RecordingItem) -> Unit,
    onDeleteRecording: (RecordingItem) -> Unit,
    onRegisterPushGateway: () -> Unit,
    onClearCredentials: () -> Unit,
    onClearDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    fun openExternalUrl(url: String) {
        val opened = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
        if (!opened) {
            runCatching { uriHandler.openUri(url) }
        }
    }

    var showRecordingsDialog by remember { mutableStateOf(false) }
    var showAdminDialog by remember { mutableStateOf(false) }
    var titleTapCount by remember { mutableIntStateOf(0) }
    var lastTitleTapMs by remember { mutableLongStateOf(0L) }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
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
                    LiquidGlassCircleButton(
                        size = 44.dp,
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    @OptIn(ExperimentalFoundationApi::class)
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                val now = System.currentTimeMillis()
                                if (now - lastTitleTapMs > 1800L) {
                                    titleTapCount = 1
                                } else {
                                    titleTapCount++
                                }
                                lastTitleTapMs = now
                                if (titleTapCount >= 5) {
                                    titleTapCount = 0
                                    showAdminDialog = true
                                }
                            },
                            onLongClick = {
                                titleTapCount = 0
                                showAdminDialog = true
                            }
                        )
                    )
                }

                // SIP Accounts & Balance Card
                val defaultAcc = accounts.firstOrNull { it.isDefaultOutgoing } ?: accounts.firstOrNull()
                val defaultState = defaultAcc?.let { accountStates[it.id] }
                LiquidGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_open_accounts_card"),
                    accentOverlay = MaterialTheme.colorScheme.primary.copy(
                        alpha = if (LocalIsDarkTheme.current) 0.22f else 0.10f
                    ),
                    onClick = onOpenAccounts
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
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (defaultAcc != null) {
                                    "${defaultAcc.accountName} (${accounts.size} total)"
                                } else {
                                    "Add SIP account or check balance"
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
                            contentDescription = "Open SIP Accounts",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (remoteConfig?.paidModeEnabled == true) {
                    LiquidGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_pro_status_card"),
                        accentOverlay = if (hasProAccess) {
                            EmeraldCall.copy(alpha = if (LocalIsDarkTheme.current) 0.18f else 0.08f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(
                                alpha = if (LocalIsDarkTheme.current) 0.18f else 0.08f
                            )
                        },
                        onClick = onOpenProDialog
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (hasProAccess) Icons.Filled.Verified else Icons.Filled.Lock,
                                contentDescription = null,
                                tint = if (hasProAccess) EmeraldCall else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (hasProAccess) "Pi Phone Pro Active" else "Pi Phone Pro",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = when {
                                        hasProAccess && savedProLicenseKey.isNotBlank() -> "Key: $savedProLicenseKey"
                                        hasProAccess -> "Unlocked (Admin Access)"
                                        else -> "Tap to enter Pro license key or unlock features"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (hasProAccess) EmeraldCall else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Manage Pi Phone Pro License",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Appearance
                SettingsSectionCard(title = "Appearance") {
                    Text(
                        text = "Theme Mode",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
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
                SettingsSectionCard(title = "Audio & Video") {
                    SettingsSwitchRow(
                        title = "Echo Cancellation",
                        checked = settings.echoCancellation,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(echoCancellation = v) } }
                    )
                    SettingsSwitchRow(
                        title = "Noise Suppression",
                        checked = settings.noiseSuppression,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(noiseSuppression = v) } }
                    )
                    SettingsSwitchRow(
                        title = "Speaker on Video Calls",
                        checked = settings.defaultSpeakerForVideo,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(defaultSpeakerForVideo = v) } }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Audio Codec",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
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

                // Recording
                SettingsSectionCard(title = "Call Recording") {
                    SettingsSwitchRow(
                        title = "Auto-Record Calls",
                        subtitle = if (isRecordingLocked) {
                            "Pi Phone Pro required for call recording"
                        } else {
                            "Auto-saves to ${CallRecordingStorage.publicFolderDisplayLabel()}"
                        },
                        checked = settings.recordingEnabled,
                        onCheckedChange = { v ->
                            if (v && isRecordingLocked) {
                                onRecordingLocked()
                            } else {
                                onUpdateSettings { it.copy(recordingEnabled = v) }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            if (isRecordingLocked) {
                                onRecordingLocked()
                            } else {
                                onRefreshRecordings()
                                showRecordingsDialog = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_recordings_button")
                    ) {
                        Icon(
                            if (isRecordingLocked) Icons.Filled.Lock else Icons.Filled.GraphicEq,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (isRecordingLocked) {
                                "Recordings (${recordings.size}) • Pro"
                            } else {
                                "Recordings (${recordings.size})"
                            }
                        )
                    }
                }

                // Background Calling
                SettingsSectionCard(title = "Background Calling") {
                    SettingsSwitchRow(
                        title = "Keep Active in Background",
                        checked = settings.foregroundServiceEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(foregroundServiceEnabled = v) } }
                    )
                }

                // Developer / Social Links (remotely configurable via Admin Console)
                val displayedSocialLinks = remember(remoteConfig, socialLinks) {
                    if (remoteConfig?.useCustomSocialLinks == true) {
                        socialLinks.filter { it.enabled && it.url.isNotBlank() }
                    } else {
                        RemoteControlRepository.DEFAULT_SOCIAL_LINKS
                    }
                }
                val sectionVisible = remoteConfig?.developerSectionVisible != false
                if (sectionVisible && displayedSocialLinks.isNotEmpty()) {
                    val sectionTitle = remoteConfig?.developerSectionTitle?.takeIf { it.isNotBlank() } ?: "Developer"
                    SettingsSectionCard(title = sectionTitle) {
                        displayedSocialLinks.forEachIndexed { index, link ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                )
                            }
                            DynamicSocialLinkRow(
                                item = link,
                                testTag = "developer_link_${link.platform}_${index}",
                                onClick = { openExternalUrl(link.url) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Pi Phone • Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .testTag("settings_app_version")
                )

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showRecordingsDialog) {
        Dialog(
            onDismissRequest = { showRecordingsDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .widthIn(max = 560.dp)
                    .height(480.dp),
                shape = MaterialTheme.shapes.large,
                color = glassContainerColor(elevated = true, alphaBoost = 0.16f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, glassBorderBrush())
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Recorded Calls",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Saved in ${CallRecordingStorage.publicFolderDisplayLabel()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { showRecordingsDialog = false }) { Text("Close") }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    if (recordings.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "No call recordings yet.",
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
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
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

    if (showAdminDialog) {
        AdminPanelDialog(
            onDismiss = { showAdminDialog = false }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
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
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DynamicSocialLinkRow(
    item: SocialLinkItem,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SocialPlatformAvatar(
            platform = item.platform,
            title = item.title,
            url = item.url,
            size = 38.dp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = "Open ${item.title} link",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

