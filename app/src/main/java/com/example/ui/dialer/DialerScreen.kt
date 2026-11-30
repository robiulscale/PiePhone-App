package com.example.ui.dialer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceContact
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import kotlin.math.abs

private data class DialKey(val digit: Char, val sub: String)

private val DIAL_PAD_ROWS = listOf(
    listOf(DialKey('1', ""), DialKey('2', "ABC"), DialKey('3', "DEF")),
    listOf(DialKey('4', "GHI"), DialKey('5', "JKL"), DialKey('6', "MNO")),
    listOf(DialKey('7', "PQRS"), DialKey('8', "TUV"), DialKey('9', "WXYZ")),
    listOf(DialKey('*', ""), DialKey('0', "+"), DialKey('#', ""))
)

private val DIALER_AVATAR_COLORS = listOf(
    Color(0xFFEC4899),
    Color(0xFF22C55E),
    Color(0xFF3B82F6),
    Color(0xFFA855F7),
    Color(0xFFF97316),
    Color(0xFF14B8A6)
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialerScreen(
    dialInput: String,
    contacts: List<DeviceContact>,
    isDefaultDialer: Boolean,
    onDigitPress: (Char) -> Unit,
    onDialInputChanged: (String) -> Unit,
    onBackspace: () -> Unit,
    onClearInput: () -> Unit,
    onCallClick: () -> Unit,
    onSipVideoCall: (String) -> Unit,
    onOpenContactDetail: (DeviceContact) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showOverflowMenu by remember { mutableStateOf(false) }
    var numberFieldValue by remember {
        mutableStateOf(TextFieldValue(text = dialInput, selection = TextRange(dialInput.length)))
    }
    if (numberFieldValue.text != dialInput) {
        numberFieldValue = TextFieldValue(
            text = dialInput,
            selection = TextRange(dialInput.length)
        )
    }

    val matchedContacts = remember(dialInput, contacts) {
        val norm = dialInput.replace(Regex("[\\s\\-()]+"), "")
        if (norm.isEmpty()) emptyList()
        else contacts.mapNotNull { c ->
            val matchedNum = c.phoneNumbers.firstOrNull { num ->
                num.replace(Regex("[\\s\\-()]+"), "").contains(norm, ignoreCase = true)
            }
            val nameMatch = c.displayName.contains(dialInput, ignoreCase = true)
            when {
                matchedNum != null -> c to matchedNum
                nameMatch && c.phoneNumbers.isNotEmpty() -> c to c.phoneNumbers.first()
                else -> null
            }
        }.take(3)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top-right Samsung One UI style Search & More Menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenSearch,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("dialer_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search contacts",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("dialer_more_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("SIP Accounts & Balance") },
                            onClick = {
                                showOverflowMenu = false
                                onOpenAccounts()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            onClick = {
                                showOverflowMenu = false
                                onOpenSettings()
                            }
                        )
                        if (!isDefaultDialer) {
                            DropdownMenuItem(
                                text = { Text("Set as Default Dialer") },
                                onClick = {
                                    showOverflowMenu = false
                                    onRequestDefaultDialer()
                                }
                            )
                        }
                    }
                }
            }

            // Contact suggestions above dialed number (Samsung One UI style)
            if (matchedContacts.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    matchedContacts.forEachIndexed { idx, (contact, phone) ->
                        val avatarColor = DIALER_AVATAR_COLORS[abs(contact.displayName.hashCode()) % DIALER_AVATAR_COLORS.size]
                        val firstChar = contact.displayName.firstOrNull()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onOpenContactDetail(contact) }
                                .padding(horizontal = 8.dp, vertical = 7.dp)
                                .testTag("dialer_suggestion_$idx"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(avatarColor.copy(alpha = 0.85f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = firstChar?.uppercaseChar()?.toString() ?: "#",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = highlightDialQuery(contact.displayName, dialInput),
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = highlightDialQuery(phone, dialInput),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontSize = 12.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (idx < matchedContacts.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 54.dp, end = 8.dp),
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Dialed Number / SIP URI display (clean, centered; backspace moved down beside Call button)
            OutlinedTextField(
                value = numberFieldValue,
                onValueChange = { updated ->
                    numberFieldValue = updated
                    if (updated.text != dialInput) {
                        onDialInputChanged(updated.text)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .testTag("dialer_number_input"),
                textStyle = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = JetBrainsMono,
                    textAlign = TextAlign.Center,
                    textDirection = TextDirection.Ltr,
                    fontSize = if (dialInput.length > 13) 26.sp else 36.sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = 1.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent
                )
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Minimalist Samsung One UI 3x4 Keypad
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                DIAL_PAD_ROWS.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        row.forEach { key ->
                            val interactionSource = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .size(width = 96.dp, height = 66.dp)
                                    .clip(RoundedCornerShape(33.dp))
                                    .combinedClickable(
                                        interactionSource = interactionSource,
                                        indication = ripple(bounded = true),
                                        onClick = { onDigitPress(key.digit) },
                                        onLongClick = {
                                            if (key.digit == '0') onDigitPress('+')
                                        }
                                    )
                                    .testTag("dial_key_${key.digit}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = key.digit.toString(),
                                        style = MaterialTheme.typography.headlineLarge.copy(
                                            fontSize = 33.sp,
                                            fontWeight = FontWeight.Normal,
                                            lineHeight = 36.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (key.digit == '1') {
                                        Icon(
                                            imageVector = Icons.Filled.Voicemail,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            modifier = Modifier.size(13.dp)
                                        )
                                    } else if (key.sub.isNotEmpty()) {
                                        Text(
                                            text = key.sub,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                letterSpacing = 1.1.sp,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.height(12.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 3-slot Samsung One UI Bottom Action Row: Video Call (left) | Call (center) | Backspace (right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left slot: SIP Video Call
                Box(
                    modifier = Modifier
                        .size(width = 96.dp, height = 64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = {
                            if (dialInput.isNotBlank()) {
                                onSipVideoCall(dialInput)
                            } else {
                                onCallClick()
                            }
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("dialer_video_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Videocam,
                            contentDescription = "SIP Video Call",
                            tint = if (dialInput.isNotBlank()) EmeraldCall else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Center slot: Samsung Green Circular Call Button
                Surface(
                    shape = CircleShape,
                    color = EmeraldCall,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCallClick)
                        .testTag("dialer_call_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = "Place Call",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Right slot: Backspace (visible when dialInput is not empty, keeps Call button centered)
                Box(
                    modifier = Modifier
                        .size(width = 96.dp, height = 64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (dialInput.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = onBackspace,
                                    onLongClick = onClearInput
                                )
                                .testTag("dialer_backspace_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = "Delete digit",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

private fun highlightDialQuery(text: String, query: String) = buildAnnotatedString {
    val cleanQuery = query.trim()
    if (cleanQuery.isEmpty()) {
        append(text)
        return@buildAnnotatedString
    }
    val idx = text.indexOf(cleanQuery, ignoreCase = true)
    if (idx < 0) {
        append(text)
    } else {
        append(text.substring(0, idx))
        withStyle(SpanStyle(color = EmeraldCall, fontWeight = FontWeight.SemiBold)) {
            append(text.substring(idx, idx + cleanQuery.length))
        }
        append(text.substring(idx + cleanQuery.length))
    }
}
