package com.example.ui.accounts

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.model.AccountRuntimeState
import com.example.core.model.RegistrationStatus
import com.example.core.model.SipAccount
import com.example.core.model.SipDiagnosticLog
import com.example.core.model.SipTransport
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.RegistrationStatusPill
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LiquidGlassCircleButton
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.glassBorderBrush
import com.example.ui.theme.glassContainerColor

@Composable
fun AccountsScreen(
    accounts: List<SipAccount>,
    accountStates: Map<Long, AccountRuntimeState>,
    defaultStunServer: String,
    remotePortalUrl: String = DEFAULT_AMARIP_PORTAL_URL,
    balanceCheckerVisible: Boolean = true,
    isSipCallsLocked: Boolean = false,
    isPortalLocked: Boolean = false,
    onSipCallsLocked: () -> Unit = {},
    onPortalLocked: () -> Unit = {},
    diagnosticLogs: List<SipDiagnosticLog> = emptyList(),
    loadExistingPassword: (Long) -> String = { "" },
    hasSavedPortalCredentials: (String) -> Boolean = { false },
    loadPortalCredentials: (String) -> Pair<String, String>? = { null },
    onSavePortalCredentials: (String, String, String) -> Unit = { _, _, _ -> },
    onClearPortalCredentials: (String) -> Unit = {},
    onNavigateBack: () -> Unit,
    onSaveAccount: (
        existing: SipAccount?,
        accountName: String,
        displayName: String,
        username: String,
        authUsername: String,
        passwordInput: String?,
        domain: String,
        port: Int,
        transport: SipTransport,
        outboundProxy: String,
        expirySec: Int,
        stunServer: String,
        turnServer: String,
        turnUsername: String,
        turnCredentialInput: String?,
        audioCodecs: List<String>,
        videoCodecs: List<String>,
        balanceApiUrl: String,
        balanceCurrency: String,
        isEnabled: Boolean,
        isDefaultOutgoing: Boolean
    ) -> Unit,
    onToggleEnabled: (SipAccount, Boolean) -> Unit,
    onSetDefault: (Long) -> Unit,
    onDeleteAccount: (Long) -> Unit,
    onReregisterAll: () -> Unit,
    onReregisterAccount: (SipAccount) -> Unit = {},
    onFetchBalance: (SipAccount) -> Unit = {},
    onSavePortalBalance: (Long, String, Boolean) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    var editingAccount by remember { mutableStateOf<SipAccount?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<SipAccount?>(null) }
    var logViewerAccount by remember { mutableStateOf<SipAccount?>(null) }
    var portalBalanceAccount by remember { mutableStateOf<SipAccount?>(null) }
    var showPortalDialog by remember { mutableStateOf(false) }

    BackHandler(
        enabled = logViewerAccount == null && !showPortalDialog && !showEditor,
        onBack = onNavigateBack
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (isSipCallsLocked) {
                        onSipCallsLocked()
                    } else {
                        editingAccount = null
                        showEditor = true
                    }
                },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                modifier = Modifier.testTag("accounts_add_fab")
            ) {
                Icon(
                    if (isSipCallsLocked) Icons.Filled.Lock else Icons.Filled.Add,
                    contentDescription = if (isSipCallsLocked) "Unlock SIP Accounts" else "Add SIP Account"
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassCircleButton(
                        size = 44.dp,
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("accounts_back_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Settings",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SIP Accounts & Balance",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                    if (balanceCheckerVisible) {
                        LiquidGlassCircleButton(
                            size = 44.dp,
                            onClick = {
                                if (isPortalLocked) {
                                    onPortalLocked()
                                } else {
                                    portalBalanceAccount = accounts.firstOrNull { it.isDefaultOutgoing } ?: accounts.firstOrNull()
                                    showPortalDialog = true
                                }
                            },
                            modifier = Modifier.testTag("accounts_portal_button")
                        ) {
                            Icon(
                                if (isPortalLocked) Icons.Filled.Lock else Icons.Filled.AccountBalanceWallet,
                                contentDescription = "Open Balance Web Portal",
                                tint = if (isPortalLocked) MaterialTheme.colorScheme.primary else EmeraldCall,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (accounts.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        LiquidGlassCircleButton(
                            size = 44.dp,
                            onClick = onReregisterAll,
                            modifier = Modifier.testTag("accounts_reregister_button")
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "Re-register all accounts",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (accounts.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        EmptyStatePanel(
                            icon = if (isSipCallsLocked) Icons.Filled.Lock else Icons.Filled.Router,
                            title = if (isSipCallsLocked) "SIP Accounts Locked (Pro)" else "No SIP Accounts Configured",
                            subtitle = if (isSipCallsLocked) {
                                "Activate Pi Phone Pro to configure SIP accounts and place VoIP calls."
                            } else {
                                "Add your third-party SIP provider (Asterisk, FreePBX, AmarIP, Linphone, Twilio, or custom PBX) using UDP, TCP, or TLS."
                            },
                            actionLabel = if (isSipCallsLocked) "Unlock Pro" else "Add SIP Account",
                            onAction = {
                                if (isSipCallsLocked) {
                                    onSipCallsLocked()
                                } else {
                                    editingAccount = null
                                    showEditor = true
                                }
                            },
                            modifier = Modifier.testTag("accounts_empty_add_button")
                        )
                        if (balanceCheckerVisible) {
                            LiquidGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("accounts_empty_portal_card"),
                                shape = RoundedCornerShape(22.dp),
                                onClick = {
                                    if (isPortalLocked) {
                                        onPortalLocked()
                                    } else {
                                        portalBalanceAccount = null
                                        showPortalDialog = true
                                    }
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (isPortalLocked) Icons.Filled.Lock else Icons.Filled.AccountBalanceWallet,
                                        contentDescription = "Balance Web Portal",
                                        tint = if (isPortalLocked) MaterialTheme.colorScheme.primary else EmeraldCall,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isPortalLocked) "Balance Portal • Pro" else "Balance Portal",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Text(
                                            text = if (isPortalLocked) {
                                                "Activate Pro to open Balance Portal"
                                            } else {
                                                "Check & auto-sync account balance"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isPortalLocked) MaterialTheme.colorScheme.onSurfaceVariant else EmeraldCall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (isPortalLocked) {
                                                onPortalLocked()
                                            } else {
                                                portalBalanceAccount = null
                                                showPortalDialog = true
                                            }
                                        }
                                    ) {
                                        Text(if (isPortalLocked) "Unlock" else "Open")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(accounts, key = { it.id }) { account ->
                            val runtime = accountStates[account.id]
                            val status = runtime?.status ?: RegistrationStatus.OFFLINE
                            val hasApiUrl = isDirectBalanceApiUrl(account.balanceApiUrl)

                            LiquidGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = account.accountName,
                                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (account.isDefaultOutgoing) {
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    AssistChip(
                                                        onClick = {},
                                                        label = { Text("Default") },
                                                        leadingIcon = {
                                                            Icon(
                                                                Icons.Filled.CheckCircle,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                        }
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${account.aorUri} • ${account.transport.label}:${account.port}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Switch(
                                            checked = account.isEnabled,
                                            onCheckedChange = { onToggleEnabled(account, it) }
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        RegistrationStatusPill(status = status)
                                        Text(
                                            text = runtime?.statusDetail ?: "Disabled",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (status == RegistrationStatus.FAILED) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    // Frosted Account Balance Bar
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = EmeraldCall.copy(alpha = if (isDark) 0.14f else 0.10f),
                                        border = BorderStroke(0.8.dp, EmeraldCall.copy(alpha = 0.30f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable {
                                                if (hasApiUrl) {
                                                    onFetchBalance(account)
                                                } else if (isPortalLocked) {
                                                    onPortalLocked()
                                                } else {
                                                    portalBalanceAccount = account
                                                    showPortalDialog = true
                                                }
                                            }
                                            .testTag("account_balance_card_${account.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.AccountBalanceWallet,
                                                contentDescription = "Balance",
                                                tint = EmeraldCall,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = runtime?.accountBalance?.let { "Balance: $it" }
                                                        ?: "Account Balance",
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontFamily = if (runtime?.accountBalance != null) JetBrainsMono else MaterialTheme.typography.labelLarge.fontFamily,
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                    color = EmeraldCall
                                                )
                                                Text(
                                                    text = if (hasApiUrl) {
                                                        "Tap Refresh to fetch balance or open Portal"
                                                    } else {
                                                        "Auto-syncs balance after Portal login"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { onFetchBalance(account) },
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .testTag("account_fetch_balance_${account.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Refresh,
                                                    contentDescription = "Refresh balance",
                                                    tint = EmeraldCall,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            if (balanceCheckerVisible) {
                                                OutlinedButton(
                                                    onClick = {
                                                        if (isPortalLocked) {
                                                            onPortalLocked()
                                                        } else {
                                                            portalBalanceAccount = account
                                                            showPortalDialog = true
                                                        }
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                    modifier = Modifier.testTag("account_open_portal_${account.id}")
                                                ) {
                                                    Icon(
                                                        imageVector = if (isPortalLocked) Icons.Filled.Lock else Icons.Filled.Language,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(if (isPortalLocked) "Pro" else "Portal")
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (account.isEnabled && status == RegistrationStatus.FAILED) {
                                            TextButton(onClick = { onReregisterAccount(account) }) {
                                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Retry")
                                            }
                                        }
                                        TextButton(onClick = { logViewerAccount = account }) {
                                            Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("SIP Log")
                                        }
                                        if (!account.isDefaultOutgoing) {
                                            TextButton(onClick = { onSetDefault(account.id) }) {
                                                Text("Set Default")
                                            }
                                        }
                                        TextButton(
                                            onClick = {
                                                editingAccount = account
                                                showEditor = true
                                            }
                                        ) {
                                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Edit")
                                        }
                                        TextButton(
                                            onClick = { deleteCandidate = account }
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Delete", color = MaterialTheme.colorScheme.error)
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

    if (showEditor) {
        val savedPassword = remember(editingAccount?.id) {
            editingAccount?.let { loadExistingPassword(it.id) }.orEmpty()
        }
        SipAccountEditorDialog(
            existing = editingAccount,
            existingPassword = savedPassword,
            defaultStunServer = defaultStunServer,
            onDismiss = { showEditor = false },
            onSave = { name, display, user, authUser, pwd, domain, port, transport, proxy, expiry, stun, turn, turnUser, turnCred, audioCodecs, videoCodecs, balUrl, balCurrency, enabled, isDefault ->
                onSaveAccount(
                    editingAccount,
                    name,
                    display,
                    user,
                    authUser,
                    pwd,
                    domain,
                    port,
                    transport,
                    proxy,
                    expiry,
                    stun,
                    turn,
                    turnUser,
                    turnCred,
                    audioCodecs,
                    videoCodecs,
                    balUrl,
                    balCurrency,
                    enabled,
                    isDefault
                )
                showEditor = false
            }
        )
    }

    deleteCandidate?.let { acc ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text("Delete SIP Account?") },
            text = { Text("This removes '${acc.accountName}' and erases its saved credentials.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAccount(acc.id)
                        deleteCandidate = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    logViewerAccount?.let { acc ->
        val matchingLogs = remember(diagnosticLogs, acc.accountName) {
            diagnosticLogs.filter { it.accountName == acc.accountName }.ifEmpty { diagnosticLogs }
        }
        AccountSipLogsDialog(
            accountName = acc.accountName,
            logs = matchingLogs,
            onDismiss = { logViewerAccount = null }
        )
    }

    if (showPortalDialog) {
        val acc = portalBalanceAccount
        BalancePortalDialog(
            account = acc,
            portalUrl = remotePortalUrl.ifBlank { DEFAULT_AMARIP_PORTAL_URL },
            currentBalance = acc?.let { accountStates[it.id]?.accountBalance },
            hasSavedPortalCredentials = hasSavedPortalCredentials,
            loadPortalCredentials = loadPortalCredentials,
            onSavePortalCredentials = onSavePortalCredentials,
            onClearPortalCredentials = onClearPortalCredentials,
            onSaveBalance = { syncedText, isAuto ->
                val targetId = acc?.id ?: -1L
                onSavePortalBalance(targetId, syncedText, isAuto)
            },
            onDismiss = { showPortalDialog = false }
        )
    }
}

private fun isDirectBalanceApiUrl(url: String): Boolean {
    val lower = url.trim().lowercase()
    if (lower.isBlank()) return false
    return lower.contains("{username}") ||
        lower.contains("{domain}") ||
        lower.endsWith(".json") ||
        lower.contains("/api/")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun BalancePortalDialog(
    account: SipAccount?,
    portalUrl: String,
    currentBalance: String?,
    hasSavedPortalCredentials: (String) -> Boolean,
    loadPortalCredentials: (String) -> Pair<String, String>?,
    onSavePortalCredentials: (String, String, String) -> Unit,
    onClearPortalCredentials: (String) -> Unit,
    onSaveBalance: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val fixedPortalUrl = portalUrl.ifBlank { DEFAULT_AMARIP_PORTAL_URL }
    val currency = account?.balanceCurrency?.ifBlank { "BDT" } ?: "BDT"
    var manualBalance by remember(currentBalance) {
        mutableStateOf(
            currentBalance?.takeIf { bal -> bal.any { it.isDigit() } }.orEmpty()
        )
    }
    var lastAutoSynced by remember { mutableStateOf("") }
    var autoSyncConfirmed by remember { mutableStateOf(false) }
    var autoLoginSaved by remember {
        mutableStateOf(hasSavedPortalCredentials(fixedPortalUrl))
    }
    var autoLoginAttemptCount by remember { mutableIntStateOf(0) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun extractAndAutoSync(view: WebView?, isAuto: Boolean) {
        val wv = view ?: return
        val js = buildPortalBalanceExtractorJs(currency)
        wv.evaluateJavascript(js) { raw ->
            val cleaned = raw?.trim('"', ' ')
                ?.takeIf { candidate ->
                    candidate.isNotBlank() &&
                        candidate != "null" &&
                        candidate.any { it.isDigit() }
                }
            if (!cleaned.isNullOrBlank()) {
                manualBalance = cleaned
                if (!isAuto || cleaned != lastAutoSynced) {
                    lastAutoSynced = cleaned
                    autoSyncConfirmed = true
                    onSaveBalance(cleaned, isAuto)
                }
            }
        }
    }

    LaunchedEffect(webViewRef) {
        while (true) {
            delay(1500L)
            extractAndAutoSync(webViewRef, isAuto = true)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            runCatching { webViewRef?.destroy() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(26.dp),
            color = glassContainerColor(elevated = true, alphaBoost = 0.16f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, glassBorderBrush())
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountBalanceWallet,
                        contentDescription = null,
                        tint = EmeraldCall,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = account?.let { "${it.accountName} • Balance Portal" } ?: "Balance Web Portal",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(
                        onClick = {
                            webViewRef?.reload()
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Refresh Portal"
                        )
                    }
                    IconButton(
                        onClick = {
                            webViewRef?.loadUrl(fixedPortalUrl)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Home,
                            contentDescription = "Portal Home"
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }

                if (autoLoginSaved) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = EmeraldCall,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Auto-login saved • Stays signed in",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldCall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                onClearPortalCredentials(fixedPortalUrl)
                                autoLoginSaved = false
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("Forget", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                if (loadProgress in 1..99) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                val cm = CookieManager.getInstance()
                                cm.setAcceptCookie(true)
                                cm.setAcceptThirdPartyCookies(this, true)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = true
                                settings.cacheMode = WebSettings.LOAD_DEFAULT
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                addJavascriptInterface(
                                    PortalCredentialBridge { capturedUser, capturedPwd ->
                                        post {
                                            onSavePortalCredentials(fixedPortalUrl, capturedUser, capturedPwd)
                                            autoLoginSaved = true
                                        }
                                    },
                                    "AndroidPortalBridge"
                                )
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val nextUrl = request?.url?.toString().orEmpty()
                                        if (nextUrl.startsWith("https://") || nextUrl.startsWith("http://")) {
                                            runCatching { CookieManager.getInstance().flush() }
                                            return false
                                        }
                                        return true
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        runCatching { CookieManager.getInstance().flush() }
                                        val wv = view ?: return
                                        wv.evaluateJavascript(buildPortalCredentialCaptureJs(), null)
                                        wv.postDelayed({
                                            wv.evaluateJavascript(buildPortalCredentialCaptureJs(), null)
                                        }, 800L)

                                        val creds = loadPortalCredentials(fixedPortalUrl)
                                        if (creds != null && autoLoginAttemptCount < 2) {
                                            wv.postDelayed({
                                                wv.evaluateJavascript(
                                                    buildPortalAutoLoginJs(creds.first, creds.second)
                                                ) { status ->
                                                    if (status?.trim('"', ' ') == "submitted") {
                                                        autoLoginAttemptCount++
                                                    }
                                                }
                                            }, 350L)
                                        }

                                        extractAndAutoSync(wv, isAuto = true)
                                        wv.postDelayed({ extractAndAutoSync(wv, isAuto = true) }, 900L)
                                        wv.postDelayed({ extractAndAutoSync(wv, isAuto = true) }, 2400L)
                                    }
                                }
                                loadUrl(fixedPortalUrl)
                                webViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Sync / Save balance bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = manualBalance,
                        onValueChange = { manualBalance = it },
                        label = {
                            Text(
                                if (autoSyncConfirmed) {
                                    "Auto-Synced ($currency)"
                                } else {
                                    "Balance ($currency)"
                                }
                            )
                        },
                        placeholder = { Text("Auto-syncs when logged in") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val typed = manualBalance.trim()
                            if (typed.isNotBlank() && typed.any { it.isDigit() }) {
                                onSaveBalance(typed, false)
                            } else {
                                extractAndAutoSync(webViewRef, isAuto = false)
                            }
                        },
                        modifier = Modifier.testTag("portal_sync_balance_button")
                    ) {
                        Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sync")
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSipLogsDialog(
    accountName: String,
    logs: List<SipDiagnosticLog>,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.80f),
            shape = MaterialTheme.shapes.large,
            color = glassContainerColor(elevated = true, alphaBoost = 0.14f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, glassBorderBrush())
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$accountName • SIP Trace",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                if (logs.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No SIP packets logged yet. Tap Retry to trace registration.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(logs, key = { it.id }) { log ->
                            LiquidGlassCard(shape = RoundedCornerShape(16.dp)) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "[${log.direction}] ${log.summary}",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = log.rawMessageRedacted.take(1600),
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SipAccountEditorDialog(
    existing: SipAccount?,
    existingPassword: String,
    defaultStunServer: String,
    onDismiss: () -> Unit,
    onSave: (
        accountName: String,
        displayName: String,
        username: String,
        authUsername: String,
        passwordInput: String?,
        domain: String,
        port: Int,
        transport: SipTransport,
        outboundProxy: String,
        expirySec: Int,
        stunServer: String,
        turnServer: String,
        turnUsername: String,
        turnCredentialInput: String?,
        audioCodecs: List<String>,
        videoCodecs: List<String>,
        balanceApiUrl: String,
        balanceCurrency: String,
        isEnabled: Boolean,
        isDefaultOutgoing: Boolean
    ) -> Unit
) {
    var accountName by remember { mutableStateOf(existing?.accountName ?: "") }
    var displayName by remember { mutableStateOf(existing?.displayName ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var authUsername by remember { mutableStateOf(existing?.authUsername ?: "") }
    var password by remember(existing?.id, existingPassword) { mutableStateOf(existingPassword) }
    var showPassword by remember { mutableStateOf(false) }
    var domain by remember { mutableStateOf(existing?.domain ?: "") }
    var transport by remember { mutableStateOf(existing?.transport ?: SipTransport.UDP) }
    var portStr by remember { mutableStateOf((existing?.port ?: SipTransport.UDP.defaultPort).toString()) }
    var outboundProxy by remember { mutableStateOf(existing?.outboundProxy ?: "") }
    var expiryStr by remember { mutableStateOf((existing?.registrationExpirySec ?: 300).toString()) }
    var stunServer by remember { mutableStateOf(existing?.stunServer ?: defaultStunServer) }
    var turnServer by remember { mutableStateOf(existing?.turnServer ?: "") }
    var turnUsername by remember { mutableStateOf(existing?.turnUsername ?: "") }
    var turnCredential by remember { mutableStateOf("") }
    val balanceApiUrl = existing?.balanceApiUrl ?: DEFAULT_AMARIP_PORTAL_URL
    val balanceCurrency = existing?.balanceCurrency ?: "BDT"
    var selectedAudioCodecs by remember {
        mutableStateOf(existing?.audioCodecs?.toSet() ?: setOf("PCMU", "PCMA"))
    }
    var selectedVideoCodecs by remember {
        mutableStateOf(existing?.videoCodecs?.toSet() ?: setOf("VP8", "H264"))
    }
    var isEnabled by remember { mutableStateOf(existing?.isEnabled ?: true) }
    var isDefault by remember { mutableStateOf(existing?.isDefaultOutgoing ?: false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 580.dp)
                .padding(vertical = 24.dp),
            shape = MaterialTheme.shapes.large,
            color = glassContainerColor(elevated = true, alphaBoost = 0.16f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, glassBorderBrush())
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (existing == null) "Add SIP Account" else "Edit SIP Account",
                    style = MaterialTheme.typography.headlineSmall
                )

                OutlinedTextField(
                    value = accountName,
                    onValueChange = { accountName = it },
                    label = { Text("Account Name *") },
                    placeholder = { Text("e.g. Office PBX or IPTSP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("account_name_input")
                )

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Caller ID / Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("SIP Username *") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("account_username_input")
                )

                OutlinedTextField(
                    value = authUsername,
                    onValueChange = { authUsername = it },
                    label = { Text("Auth Username (optional)") },
                    placeholder = { Text("Defaults to SIP username") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("SIP Password *") },
                    supportingText = if (password.isNotEmpty() && password.trim() != password) {
                        {
                            Text(
                                "Warning: Password has extra leading/trailing spaces.",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = "Toggle password visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("account_password_input")
                )
                if (password.isNotEmpty() && password.trim() != password) {
                    TextButton(onClick = { password = password.trim() }) {
                        Text("Remove extra spaces")
                    }
                }

                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text("SIP Domain / Server *") },
                    placeholder = { Text("e.g. sip.example.com or 192.168.1.10") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("account_domain_input")
                )

                Text("Transport Protocol", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SipTransport.entries.forEach { t ->
                        FilterChip(
                            selected = transport == t,
                            onClick = {
                                transport = t
                                if (portStr == "5060" || portStr == "5061") {
                                    portStr = t.defaultPort.toString()
                                }
                            },
                            label = { Text(t.label) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = portStr,
                        onValueChange = { portStr = it.filter(Char::isDigit) },
                        label = { Text("SIP Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = expiryStr,
                        onValueChange = { expiryStr = it.filter(Char::isDigit) },
                        label = { Text("Expiry (sec)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = outboundProxy,
                    onValueChange = { outboundProxy = it },
                    label = { Text("Outbound Proxy (host:port, optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = stunServer,
                    onValueChange = { stunServer = it },
                    label = { Text("STUN Server (host:port)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = turnServer,
                    onValueChange = { turnServer = it },
                    label = { Text("TURN Server (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (turnServer.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = turnUsername,
                            onValueChange = { turnUsername = it },
                            label = { Text("TURN User") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = turnCredential,
                            onValueChange = { turnCredential = it },
                            label = { Text("TURN Secret") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text("Audio Codecs", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("PCMU", "PCMA", "Opus").forEach { codec ->
                        val active = selectedAudioCodecs.contains(codec)
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedAudioCodecs = if (active && selectedAudioCodecs.size > 1) {
                                    selectedAudioCodecs - codec
                                } else {
                                    selectedAudioCodecs + codec
                                }
                            },
                            label = { Text(codec) }
                        )
                    }
                }

                Text("Video Codecs", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("VP8", "H264").forEach { codec ->
                        val active = selectedVideoCodecs.contains(codec)
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedVideoCodecs = if (active) selectedVideoCodecs - codec else selectedVideoCodecs + codec
                            },
                            label = { Text(codec) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable Registration", modifier = Modifier.weight(1f))
                    Switch(checked = isEnabled, onCheckedChange = { isEnabled = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Default Outgoing Account", modifier = Modifier.weight(1f))
                    Switch(checked = isDefault, onCheckedChange = { isDefault = it })
                }

                validationError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (accountName.isBlank() || username.isBlank() || domain.isBlank()) {
                                validationError = "Account Name, SIP Username, and SIP Domain are required."
                                return@Button
                            }
                            if ((existing == null || existing.hasPassword) && password.isBlank()) {
                                validationError = "SIP Password is required."
                                return@Button
                            }
                            val port = portStr.toIntOrNull()?.coerceIn(1, 65535) ?: transport.defaultPort
                            val expiry = expiryStr.toIntOrNull()?.coerceIn(60, 7200) ?: 300
                            onSave(
                                accountName,
                                displayName,
                                username,
                                authUsername,
                                password.ifEmpty { null },
                                domain,
                                port,
                                transport,
                                outboundProxy,
                                expiry,
                                stunServer,
                                turnServer,
                                turnUsername,
                                turnCredential.ifEmpty { null },
                                selectedAudioCodecs.toList(),
                                selectedVideoCodecs.toList(),
                                balanceApiUrl,
                                balanceCurrency,
                                isEnabled,
                                isDefault
                            )
                        },
                        modifier = Modifier.testTag("save_sip_account_button")
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }
}
