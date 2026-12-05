package com.example.ui.admin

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PhonelinkErase
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.remote.ProLicense
import com.example.remote.RemoteAppConfig
import com.example.remote.RemoteUiState
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import java.security.SecureRandom

@Composable
internal fun PaidControlTab(
    configState: RemoteUiState<RemoteAppConfig?>,
    licensesState: RemoteUiState<List<ProLicense>>,
    isSaving: Boolean,
    onSavePaidSettings: (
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
    ) -> Unit,
    onCreateLicense: (licenseKey: String, label: String, onCreated: () -> Unit) -> Unit,
    onToggleLicenseActive: (ProLicense) -> Unit,
    onResetLicenseDevice: (ProLicense) -> Unit,
    onDeleteLicense: (ProLicense) -> Unit,
    onCopyToast: (String) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current

    when (configState) {
        RemoteUiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        is RemoteUiState.Error -> {
            Text(text = configState.message, style = MaterialTheme.typography.bodySmall, color = CoralDanger)
        }
        is RemoteUiState.Success -> {
            val existing = configState.data
            var paidModeEnabled by remember(existing) { mutableStateOf(existing?.paidModeEnabled ?: false) }
            var paidLockFullApp by remember(existing) { mutableStateOf(existing?.paidLockFullApp ?: false) }
            var paidLockSipCalls by remember(existing) { mutableStateOf(existing?.paidLockSipCalls ?: false) }
            var paidLockVideoCalls by remember(existing) { mutableStateOf(existing?.paidLockVideoCalls ?: true) }
            var paidLockRecording by remember(existing) { mutableStateOf(existing?.paidLockRecording ?: true) }
            var paidLockBalancePortal by remember(existing) { mutableStateOf(existing?.paidLockBalancePortal ?: false) }
            var paidTitle by remember(existing) {
                mutableStateOf(existing?.paidTitle ?: RemoteAppConfig.DEFAULT_PAID_TITLE)
            }
            var paidMessage by remember(existing) {
                mutableStateOf(existing?.paidMessage ?: RemoteAppConfig.DEFAULT_PAID_MESSAGE)
            }
            var paidPriceLabel by remember(existing) { mutableStateOf(existing?.paidPriceLabel ?: "") }
            var paidContactUrl by remember(existing) { mutableStateOf(existing?.paidContactUrl ?: "") }

            var newKeyInput by remember { mutableStateOf(generateRandomProKey()) }
            var newLabelInput by remember { mutableStateOf("") }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (paidModeEnabled) {
                        AmberWarning.copy(alpha = 0.16f)
                    } else {
                        EmeraldCall.copy(alpha = 0.14f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (paidModeEnabled) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = null,
                            tint = if (paidModeEnabled) AmberWarning else EmeraldCall,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Paid / Pro Mode",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = if (paidModeEnabled) {
                                    "ON — Selected features locked on all phones unless licensed"
                                } else {
                                    "OFF — App & all features are free for everyone"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (paidModeEnabled) AmberWarning else EmeraldCall
                            )
                        }
                        Switch(
                            checked = paidModeEnabled,
                            onCheckedChange = { paidModeEnabled = it },
                            modifier = Modifier.testTag("admin_paid_mode_switch")
                        )
                    }
                }

                Text(
                    text = "Features to Lock When Paid Mode is ON",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                PaidToggleRow(
                    label = "Lock Entire App (Full App Paywall)",
                    checked = paidLockFullApp,
                    onCheckedChange = { paidLockFullApp = it }
                )
                PaidToggleRow(
                    label = "Lock SIP VoIP Calls & Accounts",
                    checked = paidLockSipCalls,
                    enabled = !paidLockFullApp,
                    onCheckedChange = { paidLockSipCalls = it }
                )
                PaidToggleRow(
                    label = "Lock SIP Video Calls",
                    checked = paidLockVideoCalls,
                    enabled = !paidLockFullApp,
                    onCheckedChange = { paidLockVideoCalls = it }
                )
                PaidToggleRow(
                    label = "Lock Call Recording & Playback",
                    checked = paidLockRecording,
                    enabled = !paidLockFullApp,
                    onCheckedChange = { paidLockRecording = it }
                )
                PaidToggleRow(
                    label = "Lock Balance Web Portal",
                    checked = paidLockBalancePortal,
                    enabled = !paidLockFullApp,
                    onCheckedChange = { paidLockBalancePortal = it }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                Text(
                    text = "Paywall Message & Payment Link",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = paidTitle,
                        onValueChange = { if (it.length <= 80) paidTitle = it },
                        label = { Text("Pro Title") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = paidPriceLabel,
                        onValueChange = { if (it.length <= 40) paidPriceLabel = it },
                        label = { Text("Price Label") },
                        placeholder = { Text("৳200 / Lifetime") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = paidMessage,
                    onValueChange = { if (it.length <= 1000) paidMessage = it },
                    label = { Text("Paywall Instructions (shown to unpaid users)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = paidContactUrl,
                    onValueChange = { if (it.length <= 500) paidContactUrl = it },
                    label = { Text("Payment / Contact URL (WhatsApp / Site)") },
                    placeholder = { Text("https://wa.me/...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        onSavePaidSettings(
                            paidModeEnabled,
                            paidLockFullApp,
                            paidLockSipCalls,
                            paidLockVideoCalls,
                            paidLockRecording,
                            paidLockBalancePortal,
                            paidTitle,
                            paidMessage,
                            paidPriceLabel,
                            paidContactUrl
                        )
                    },
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_save_paid_settings_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (paidModeEnabled) "Save & Push Paid Mode ON" else "Save (Paid Mode OFF)")
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    text = "Pro License Keys (Unlock Paid Users)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                OutlinedTextField(
                    value = newLabelInput,
                    onValueChange = { if (it.length <= 80) newLabelInput = it },
                    label = { Text("Customer Name / Phone Note (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newKeyInput,
                        onValueChange = { raw ->
                            newKeyInput = raw.uppercase().filter { ch ->
                                ch.isLetterOrDigit() || ch == '-' || ch == '_'
                            }.take(64)
                        },
                        label = { Text("License Key") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { newKeyInput = generateRandomProKey() },
                        enabled = !isSaving
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = "Generate random key",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Button(
                        onClick = {
                            onCreateLicense(newKeyInput, newLabelInput) {
                                newKeyInput = generateRandomProKey()
                                newLabelInput = ""
                            }
                        },
                        enabled = !isSaving && newKeyInput.trim().length >= 6,
                        modifier = Modifier.testTag("admin_create_license_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Create")
                    }
                }

                when (licensesState) {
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
                            text = licensesState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = CoralDanger
                        )
                    }
                    is RemoteUiState.Success -> {
                        val licenses = licensesState.data
                        if (licenses.isEmpty()) {
                            Text(
                                text = "No Pro license keys created yet. Create a key above and share it with paid users.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                licenses.forEach { lic ->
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
                                                    text = lic.id,
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontFamily = JetBrainsMono,
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (lic.label.isNotBlank()) {
                                                    Text(
                                                        text = lic.label,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                val statusText = buildString {
                                                    append(if (lic.active) "Active" else "Paused")
                                                    append(" • ")
                                                    append(
                                                        if (lic.boundDeviceId.isBlank()) {
                                                            "Unused"
                                                        } else {
                                                            "Bound (${lic.boundDeviceId.take(12)})"
                                                        }
                                                    )
                                                }
                                                Text(
                                                    text = statusText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (lic.active) EmeraldCall else AmberWarning
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    clipboardManager.setText(AnnotatedString(lic.id))
                                                    onCopyToast("Copied ${lic.id}")
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.ContentCopy,
                                                    contentDescription = "Copy Key",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (lic.boundDeviceId.isNotBlank()) {
                                                IconButton(
                                                    onClick = { onResetLicenseDevice(lic) },
                                                    enabled = !isSaving
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.PhonelinkErase,
                                                        contentDescription = "Unbind Device",
                                                        tint = MaterialTheme.colorScheme.secondary
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = { onToggleLicenseActive(lic) },
                                                enabled = !isSaving
                                            ) {
                                                Icon(
                                                    imageVector = if (lic.active) Icons.Filled.PauseCircle else Icons.Filled.PlayCircle,
                                                    contentDescription = if (lic.active) "Pause Key" else "Activate Key",
                                                    tint = if (lic.active) AmberWarning else EmeraldCall
                                                )
                                            }
                                            IconButton(
                                                onClick = { onDeleteLicense(lic) },
                                                enabled = !isSaving
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = "Delete Key",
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
        }
    }
}

@Composable
private fun PaidToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
            },
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange
        )
    }
}

private fun generateRandomProKey(): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    val rng = SecureRandom()
    fun block(len: Int) = buildString {
        repeat(len) { append(chars[rng.nextInt(chars.length)]) }
    }
    return "PIPRO-${block(4)}-${block(4)}"
}
