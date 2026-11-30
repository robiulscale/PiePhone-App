package com.example.ui.accounts

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

@Composable
fun AccountsScreen(
    accounts: List<SipAccount>,
    accountStates: Map<Long, AccountRuntimeState>,
    defaultStunServer: String,
    diagnosticLogs: List<SipDiagnosticLog> = emptyList(),
    loadExistingPassword: (Long) -> String = { "" },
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
    modifier: Modifier = Modifier
) {
    var editingAccount by remember { mutableStateOf<SipAccount?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<SipAccount?>(null) }
    var logViewerAccount by remember { mutableStateOf<SipAccount?>(null) }

    BackHandler(enabled = logViewerAccount == null, onBack = onNavigateBack)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingAccount = null
                    showEditor = true
                },
                modifier = Modifier.testTag("accounts_add_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add SIP Account")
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
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("accounts_back_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Settings"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SIP Accounts",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "Credentials encrypted with Android Keystore",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (accounts.isNotEmpty()) {
                        IconButton(
                            onClick = onReregisterAll,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("accounts_reregister_button")
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "Re-register all accounts"
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (accounts.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Filled.Router,
                        title = "No SIP Accounts Configured",
                        subtitle = "Add your third-party SIP provider (Asterisk, FreePBX, Linphone, Twilio, Telnyx, or custom PBX) using UDP, TCP, or TLS.",
                        actionLabel = "Add SIP Account",
                        onAction = {
                            editingAccount = null
                            showEditor = true
                        },
                        modifier = Modifier.testTag("accounts_empty_add_button")
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        items(accounts, key = { it.id }) { account ->
                            val runtime = accountStates[account.id]
                            val status = runtime?.status ?: RegistrationStatus.OFFLINE
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                )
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
                                                    style = MaterialTheme.typography.titleMedium,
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

                                    runtime?.accountBalance?.let { liveBalance ->
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Filled.AccountBalanceWallet,
                                                contentDescription = null,
                                                tint = EmeraldCall,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Balance: $liveBalance",
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontFamily = JetBrainsMono,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = EmeraldCall
                                            )
                                        }
                                    }

                                    if (!runtime?.publicEndpoint.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "STUN/Local Endpoint: ${runtime?.publicEndpoint}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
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
            title = { Text("Delete SIP Account?") },
            text = { Text("This removes '${acc.accountName}' and erases its Keystore-encrypted credentials.") },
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
            color = MaterialTheme.colorScheme.surface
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
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                )
                            ) {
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
    var balanceApiUrl by remember { mutableStateOf(existing?.balanceApiUrl ?: "") }
    var balanceCurrency by remember { mutableStateOf(existing?.balanceCurrency ?: "BDT") }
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
        Card(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 580.dp)
                .padding(vertical = 24.dp),
            shape = MaterialTheme.shapes.large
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

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Passwords are encrypted in Android Keystore",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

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
                    supportingText = {
                        Text(
                            if (password.isNotEmpty() && password.trim() != password) {
                                "Warning: Password has extra leading/trailing spaces."
                            } else {
                                "Tap eye icon to inspect your saved SIP password."
                            },
                            color = if (password.isNotEmpty() && password.trim() != password) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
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
                    placeholder = { Text("amarip.net or 103.170.231.10") },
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
