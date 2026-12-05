package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.remote.ProFeature
import com.example.remote.RemoteAppConfig
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.glassBorderBrush
import com.example.ui.theme.glassContainerColor

@Composable
fun ProPaywallDialog(
    feature: ProFeature,
    config: RemoteAppConfig?,
    hasProAccess: Boolean,
    savedLicenseKey: String,
    deviceInstallId: String,
    dismissible: Boolean,
    onActivateKey: (String, (Result<Unit>) -> Unit) -> Unit,
    onRemoveKey: () -> Unit = {},
    onOpenAdmin: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var licenseInput by remember(savedLicenseKey) { mutableStateOf(savedLicenseKey) }
    var isActivating by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val title = config?.paidTitle?.takeIf { it.isNotBlank() } ?: RemoteAppConfig.DEFAULT_PAID_TITLE
    val message = config?.paidMessage?.takeIf { it.isNotBlank() } ?: RemoteAppConfig.DEFAULT_PAID_MESSAGE
    val priceLabel = config?.paidPriceLabel?.trim().orEmpty()
    val contactUrl = config?.paidContactUrl?.trim().orEmpty()

    Dialog(
        onDismissRequest = {
            if (dismissible) onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = dismissible,
            dismissOnClickOutside = dismissible
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 440.dp)
                .testTag("pro_paywall_dialog"),
            shape = RoundedCornerShape(28.dp),
            color = glassContainerColor(elevated = true, alphaBoost = 0.22f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, glassBorderBrush()),
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(
                            if (hasProAccess) {
                                EmeraldCall.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (hasProAccess) Icons.Filled.Verified else Icons.Filled.Lock,
                        contentDescription = null,
                        tint = if (hasProAccess) EmeraldCall else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (hasProAccess) {
                        EmeraldCall.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = if (hasProAccess) {
                        EmeraldCall
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                ) {
                    Text(
                        text = if (hasProAccess) {
                            "Pro License Active"
                        } else if (priceLabel.isNotBlank()) {
                            "${feature.displayName} • $priceLabel"
                        } else {
                            feature.displayName
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = if (hasProAccess) {
                        "Your device is licensed and all Pi Phone Pro features are unlocked."
                    } else {
                        message
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (hasProAccess) {
                    if (savedLicenseKey.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Active Key",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = savedLicenseKey,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = EmeraldCall
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (savedLicenseKey.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    onRemoveKey()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Remove Key")
                            }
                        }
                        Button(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Done")
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(14.dp))

                    OutlinedTextField(
                        value = licenseInput,
                        onValueChange = { raw ->
                            licenseInput = raw.uppercase().filter { ch ->
                                ch.isLetterOrDigit() || ch == '-' || ch == '_'
                            }.take(64)
                            errorText = null
                        },
                        label = { Text("Enter Pro License Key") },
                        placeholder = { Text("PIPRO-XXXX-XXXX") },
                        leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pro_license_key_input")
                    )

                    if (!errorText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = errorText.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = CoralDanger,
                            textAlign = TextAlign.Center
                        )
                    }

                    if (deviceInstallId.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Device ID: $deviceInstallId",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            isActivating = true
                            errorText = null
                            onActivateKey(licenseInput) { res ->
                                isActivating = false
                                res.onSuccess {
                                    if (dismissible) onDismiss()
                                }.onFailure { err ->
                                    errorText = err.message ?: "Unable to verify license key."
                                }
                            }
                        },
                        enabled = !isActivating && licenseInput.trim().length >= 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pro_activate_button")
                    ) {
                        if (isActivating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Activate License")
                        }
                    }

                    if (contactUrl.startsWith("http://", ignoreCase = true) ||
                        contactUrl.startsWith("https://", ignoreCase = true)
                    ) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(contactUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pro_contact_pay_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Get License / Pay Now")
                        }
                    }

                    if (dismissible || onOpenAdmin != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (dismissible && onOpenAdmin != null) {
                                Arrangement.SpaceBetween
                            } else {
                                Arrangement.Center
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (onOpenAdmin != null) {
                                TextButton(onClick = onOpenAdmin) {
                                    Icon(
                                        imageVector = Icons.Filled.AdminPanelSettings,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Admin")
                                }
                            }
                            if (dismissible) {
                                TextButton(onClick = onDismiss) {
                                    Text("Not Now")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
