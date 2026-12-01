package com.example.ui.contacts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.CallDirection
import com.example.core.model.CallHistoryItem
import com.example.core.model.CallOutcome
import com.example.core.model.DeviceContact
import com.example.telecom.SimCallManager
import com.example.ui.components.formatDurationSeconds
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LiquidGlassBackdrop
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LiquidGlassCircleButton
import com.example.ui.theme.glassContainerColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val DETAIL_AVATAR_COLORS = listOf(
    Color(0xFF34D399) to Color(0xFF059669),
    Color(0xFF60A5FA) to Color(0xFF2563EB),
    Color(0xFFF472B6) to Color(0xFFDB2777),
    Color(0xFFA78BFA) to Color(0xFF7C3AED),
    Color(0xFFFB923C) to Color(0xFFEA580C),
    Color(0xFF2DD4BF) to Color(0xFF0D9488)
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactDetailScreen(
    contact: DeviceContact,
    history: List<CallHistoryItem>,
    onNavigateBack: () -> Unit,
    onCallClick: (String) -> Unit,
    onSipVideoCall: (String) -> Unit,
    onLoadToDialer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var showHistory by remember { mutableStateOf(true) }

    BackHandler(onBack = onNavigateBack)

    fun copyPhoneNumber(rawNumber: String) {
        val number = rawNumber.trim()
        if (number.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Phone number", number))
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        Toast.makeText(context, "Copied $number", Toast.LENGTH_SHORT).show()
    }

    val primaryNumber = contact.phoneNumbers.firstOrNull().orEmpty()
    val extraNumbers = remember(contact.phoneNumbers) {
        if (contact.phoneNumbers.size > 1) contact.phoneNumbers.drop(1) else emptyList()
    }

    val contactHistory = remember(contact, history) {
        val suffixes = contact.phoneNumbers.map { phoneSuffix(it) }.filter { it.isNotEmpty() }.toSet()
        history.filter { item ->
            val itemSuffix = phoneSuffix(item.remoteNumberOrUri)
            (itemSuffix.isNotEmpty() && itemSuffix in suffixes) ||
                item.remoteDisplayName.equals(contact.displayName, ignoreCase = true)
        }
    }

    val avatarColors = DETAIL_AVATAR_COLORS[abs(contact.displayName.hashCode()) % DETAIL_AVATAR_COLORS.size]
    val firstChar = contact.displayName.firstOrNull()
    val hasLetter = firstChar != null && firstChar.isLetter()

    fun openSms(number: String) {
        if (number.isBlank()) return
        runCatching {
            val smsIntent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("smsto:${Uri.encode(number)}")
            }
            context.startActivity(smsIntent)
        }.onFailure {
            Toast.makeText(context, "No messaging app found on this device.", Toast.LENGTH_SHORT).show()
        }
    }

    fun openContactEditor() {
        val numericId = contact.id.toLongOrNull()
        val launched = if (numericId != null) {
            runCatching {
                val editIntent = Intent(Intent.ACTION_EDIT).apply {
                    data = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, numericId)
                    putExtra("finishActivityOnSaveCompleted", true)
                }
                context.startActivity(editIntent)
                true
            }.getOrDefault(false)
        } else {
            false
        }
        if (!launched) {
            runCatching {
                val fallback = Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
                    type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
                    putExtra(ContactsContract.Intents.Insert.NAME, contact.displayName)
                    if (primaryNumber.isNotBlank()) {
                        putExtra(ContactsContract.Intents.Insert.PHONE, primaryNumber)
                    }
                }
                context.startActivity(fallback)
            }.onFailure {
                Toast.makeText(context, "Unable to open contact editor.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun shareContact() {
        val shareText = buildString {
            append(contact.displayName)
            if (contact.phoneNumbers.isNotEmpty()) {
                append("\n")
                append(contact.phoneNumbers.joinToString("\n"))
            }
        }
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, contact.displayName)
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            context.startActivity(Intent.createChooser(intent, "Share contact"))
        }
    }

    LiquidGlassBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter)
        ) {
            // Top bar with Back button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassCircleButton(
                    size = 44.dp,
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("contact_detail_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (primaryNumber.isNotBlank()) {
                    LiquidGlassCircleButton(
                        size = 44.dp,
                        onClick = { onLoadToDialer(primaryNumber) },
                        modifier = Modifier.testTag("contact_detail_keypad")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Dialpad,
                            contentDescription = "Open in Keypad",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Scrollable main content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                Box(contentAlignment = Alignment.TopCenter) {
                    // Main Hero Card
                    LiquidGlassCard(
                        shape = RoundedCornerShape(26.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 40.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 52.dp, bottom = 22.dp, start = 20.dp, end = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = contact.displayName,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 24.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (primaryNumber.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .combinedClickable(
                                            onClick = { onCallClick(primaryNumber) },
                                            onLongClick = { copyPhoneNumber(primaryNumber) },
                                            onLongClickLabel = "Copy phone number"
                                        )
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                        .testTag("contact_detail_primary_number"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = "Mobile  $primaryNumber",
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontFamily = JetBrainsMono,
                                            fontSize = 15.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Copy $primaryNumber",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { copyPhoneNumber(primaryNumber) }
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(22.dp))

                            // Call | Message | Video Action Circles
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DetailCircleAction(
                                    icon = Icons.Filled.Call,
                                    label = "Call",
                                    containerColor = EmeraldCall,
                                    enabled = primaryNumber.isNotBlank(),
                                    tag = "contact_detail_call",
                                    onClick = { onCallClick(primaryNumber) }
                                )
                                DetailCircleAction(
                                    icon = Icons.AutoMirrored.Filled.Message,
                                    label = "Message",
                                    containerColor = Color(0xFF3B82F6),
                                    enabled = primaryNumber.isNotBlank(),
                                    tag = "contact_detail_message",
                                    onClick = { openSms(primaryNumber) }
                                )
                                DetailCircleAction(
                                    icon = Icons.Filled.Videocam,
                                    label = "Video",
                                    containerColor = EmeraldCall,
                                    enabled = primaryNumber.isNotBlank(),
                                    tag = "contact_detail_video",
                                    onClick = { onSipVideoCall(primaryNumber) }
                                )
                            }
                        }
                    }

                    // Overlapping Circular Avatar
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(avatarColors.first, avatarColors.second))),
                        contentAlignment = Alignment.Center
                    ) {
                        if (hasLetter) {
                            Text(
                                text = firstChar!!.uppercaseChar().toString(),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }

                // Additional phone numbers card (if contact has multiple numbers)
                if (extraNumbers.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    LiquidGlassCard(
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            extraNumbers.forEachIndexed { idx, num ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = { onCallClick(num) },
                                            onLongClick = { copyPhoneNumber(num) },
                                            onLongClickLabel = "Copy phone number"
                                        )
                                        .padding(horizontal = 18.dp, vertical = 12.dp)
                                        .testTag("contact_detail_extra_number_$idx"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Other ${idx + 2}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = num,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontFamily = JetBrainsMono
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    IconButton(
                                        onClick = { openSms(num) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Message,
                                            contentDescription = "Message $num",
                                            tint = Color(0xFF3B82F6)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onCallClick(num) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Call,
                                            contentDescription = "Call $num",
                                            tint = EmeraldCall
                                        )
                                    }
                                }
                                if (idx < extraNumbers.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 18.dp),
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Glass History Card
                LiquidGlassCard(
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showHistory = !showHistory }
                                .padding(horizontal = 20.dp, vertical = 16.dp)
                                .testTag("contact_detail_history_toggle"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "History",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (contactHistory.isEmpty()) "None" else "${contactHistory.size} calls",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = if (showHistory) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                contentDescription = if (showHistory) "Collapse history" else "Expand history",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = showHistory) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (contactHistory.isEmpty()) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 18.dp),
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                    )
                                    Text(
                                        text = "No recent calls with this contact.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                                    )
                                } else {
                                    contactHistory.take(12).forEach { item ->
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 18.dp),
                                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                        )
                                        ContactHistoryRow(
                                            item = item,
                                            onClick = {
                                                onCallClick(item.remoteNumberOrUri.removePrefix("tel:"))
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }

            // Bottom Glass Action Bar: Edit & Share
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(glassContainerColor(elevated = true))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DetailBottomAction(
                    icon = Icons.Filled.Edit,
                    label = "Edit",
                    tag = "contact_detail_edit",
                    onClick = ::openContactEditor
                )
                DetailBottomAction(
                    icon = Icons.Filled.Share,
                    label = "Share",
                    tag = "contact_detail_share",
                    onClick = ::shareContact
                )
            }
        }
    }
}

@Composable
private fun DetailCircleAction(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(tag)
    ) {
        Surface(
            shape = CircleShape,
            color = if (enabled) containerColor else containerColor.copy(alpha = 0.35f),
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DetailBottomAction(
    icon: ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .testTag(tag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ContactHistoryRow(
    item: CallHistoryItem,
    onClick: () -> Unit
) {
    val isMissed = item.outcome == CallOutcome.MISSED ||
        item.outcome == CallOutcome.DECLINED ||
        item.outcome == CallOutcome.FAILED
    val dirIcon = when {
        isMissed -> Icons.AutoMirrored.Filled.CallMissed
        item.direction == CallDirection.INCOMING -> Icons.AutoMirrored.Filled.CallReceived
        else -> Icons.AutoMirrored.Filled.CallMade
    }
    val dirTint = when {
        isMissed -> CoralDanger
        item.direction == CallDirection.INCOMING -> CyanPrimary
        else -> EmeraldCall
    }
    val timeText = remember(item.timestampMs) {
        SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(item.timestampMs))
    }
    val isSim = item.accountId == SimCallManager.SIM_ACCOUNT_ID

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = dirIcon,
            contentDescription = item.outcome.name,
            tint = dirTint,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isMissed) CoralDanger else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (isSim) item.accountName else "SIP • ${item.accountName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (item.durationSec > 0) {
            Text(
                text = formatDurationSeconds(item.durationSec),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun phoneSuffix(raw: String): String {
    val digits = raw.removePrefix("tel:").filter { it.isDigit() }
    return if (digits.length >= 10) digits.takeLast(10) else digits
}
