package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.DialerSip
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.AccountRuntimeState
import com.example.core.model.RegistrationStatus
import com.example.core.model.SipAccount
import com.example.telecom.SimSlotOption
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SimOneBlue
import com.example.ui.theme.SimTwoPurple
import com.example.ui.theme.glassContainerColor

/**
 * Samsung One UI-style "Make calls with" bottom sheet listing SIM 1, SIM 2,
 * and all configured SIP accounts at the bottom of the screen when placing a call.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MakeCallsWithSheet(
    targetNumber: String,
    simSlots: List<SimSlotOption>,
    hasPhonePermission: Boolean,
    isNetworkOnline: Boolean,
    accounts: List<SipAccount>,
    accountStates: Map<Long, AccountRuntimeState>,
    onSelectSim: (SimSlotOption?) -> Unit,
    onRequestPhonePermission: () -> Unit,
    onSelectSip: (SipAccount, Boolean) -> Unit,
    onAddSipAccount: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        containerColor = glassContainerColor(elevated = true, alphaBoost = 0.16f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 22.dp)
        ) {
            Text(
                text = "Make calls with",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (targetNumber.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = targetNumber,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // SIM 1, SIM 2 rows matching Samsung Dialer bottom sheet
            if (simSlots.isNotEmpty()) {
                simSlots.forEach { slot ->
                    val badgeColor = if (slot.slotNumber == 2) SimTwoPurple else SimOneBlue
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                onDismiss()
                                onSelectSim(slot)
                            }
                            .padding(vertical = 12.dp, horizontal = 4.dp)
                            .testTag("picker_sim_${slot.slotNumber}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SimNumberBadge(slotNumber = slot.slotNumber, color = badgeColor)
                        Spacer(modifier = Modifier.width(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = slot.label,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 18.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (slot.subLabel.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = slot.subLabel,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = JetBrainsMono
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            if (!hasPhonePermission) {
                                onDismiss()
                                onRequestPhonePermission()
                            } else {
                                onDismiss()
                                onSelectSim(null)
                            }
                        }
                        .padding(vertical = 12.dp, horizontal = 4.dp)
                        .testTag("picker_sim_default"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SimNumberBadge(slotNumber = 1, color = SimOneBlue)
                    Spacer(modifier = Modifier.width(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SIM Card",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 18.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (!hasPhonePermission) {
                                "Tap to allow Phone permission (SIM 1 / SIM 2)"
                            } else {
                                "Call via cellular SIM network"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            )

            // SIP Accounts listed right below SIM 1 / SIM 2
            if (accounts.isNotEmpty()) {
                accounts.forEach { account ->
                    val state = accountStates[account.id]
                    val isRegistered = state?.status == RegistrationStatus.REGISTERED
                    val statusColor = when {
                        !isNetworkOnline -> MaterialTheme.colorScheme.onSurfaceVariant
                        isRegistered -> EmeraldCall
                        state?.status == RegistrationStatus.FAILED -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                onDismiss()
                                onSelectSip(account, false)
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp)
                            .testTag("picker_sip_${account.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isRegistered && isNetworkOnline) EmeraldCall else CyanPrimary
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DialerSip,
                                contentDescription = "SIP",
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = account.accountName.ifBlank { account.username },
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 18.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = statusColor.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = if (!isNetworkOnline) {
                                            "Offline"
                                        } else {
                                            state?.status?.label ?: "Offline"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 10.sp
                                        ),
                                        color = statusColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = buildString {
                                    append(account.aorUri)
                                    state?.accountBalance?.let { bal ->
                                        append(" • ")
                                        append(bal)
                                    }
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = JetBrainsMono
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                onDismiss()
                                onSelectSip(account, true)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("picker_sip_video_${account.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Videocam,
                                contentDescription = "SIP Video Call with ${account.accountName}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            onDismiss()
                            onAddSipAccount()
                        }
                        .padding(vertical = 12.dp, horizontal = 4.dp)
                        .testTag("picker_add_sip_account"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddCircleOutline,
                        contentDescription = null,
                        tint = CyanPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(18.dp))
                    Column {
                        Text(
                            text = "Add SIP Account",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 17.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Configure SIP VoIP account for online calls",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
fun SimNumberBadge(
    slotNumber: Int,
    color: Color,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val boxSize = if (compact) 16.dp else 26.dp
    val fontSize = if (compact) 10.sp else 13.sp
    Box(
        modifier = modifier
            .size(boxSize)
            .clip(RoundedCornerShape(if (compact) 4.dp else 6.dp))
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = slotNumber.toString(),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = fontSize,
                lineHeight = fontSize
            ),
            color = Color.White
        )
    }
}
