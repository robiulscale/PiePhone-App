package com.example.ui.dialer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.example.core.model.AccountRuntimeState
import com.example.core.model.DeviceContact
import com.example.core.model.RegistrationStatus
import com.example.core.model.SipAccount
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LiquidGlassCircleButton
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.glassBorderBrush
import com.example.ui.theme.glassContainerColor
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

private val DIALER_STRIP_REGEX = Regex("[\\s\\-()]+")

private data class NormalizedDialContact(
    val contact: DeviceContact,
    val numberPairs: List<Pair<String, String>>
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialerScreen(
    dialInput: String,
    contacts: List<DeviceContact>,
    accounts: List<SipAccount>,
    accountStates: Map<Long, AccountRuntimeState>,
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
    val isDark = LocalIsDarkTheme.current
    var showOverflowMenu by remember { mutableStateOf(false) }
    var textSelection by remember { mutableStateOf<TextRange?>(null) }
    val numberFieldValue = remember(dialInput, textSelection) {
        val len = dialInput.length
        val sel = textSelection
        TextFieldValue(
            text = dialInput,
            selection = if (sel == null) {
                TextRange(len)
            } else {
                TextRange(
                    sel.start.coerceIn(0, len),
                    sel.end.coerceIn(0, len)
                )
            }
        )
    }

    val indexedContacts = remember(contacts) {
        contacts.map { c ->
            NormalizedDialContact(
                contact = c,
                numberPairs = c.phoneNumbers.map { raw -> raw to raw.replace(DIALER_STRIP_REGEX, "") }
            )
        }
    }

    val matchedContacts = remember(dialInput, indexedContacts) {
        val norm = dialInput.replace(DIALER_STRIP_REGEX, "")
        if (norm.isEmpty()) {
            emptyList()
        } else {
            val out = ArrayList<Pair<DeviceContact, String>>(3)
            for (entry in indexedContacts) {
                val matchedNum = entry.numberPairs.firstOrNull { (_, stripped) ->
                    stripped.contains(norm, ignoreCase = true)
                }?.first
                if (matchedNum != null) {
                    out.add(entry.contact to matchedNum)
                } else if (entry.numberPairs.isNotEmpty() &&
                    entry.contact.displayName.contains(dialInput, ignoreCase = true)
                ) {
                    out.add(entry.contact to entry.numberPairs.first().first)
                }
                if (out.size >= 3) break
            }
            out
        }
    }

    val primaryAccount = remember(accounts) {
        accounts.firstOrNull { it.isDefaultOutgoing } ?: accounts.firstOrNull()
    }
    val primaryState = primaryAccount?.let { accountStates[it.id] }
    val regStatus = primaryState?.status ?: RegistrationStatus.OFFLINE
    val statusDotColor = when {
        primaryAccount == null -> MaterialTheme.colorScheme.onSurfaceVariant
        regStatus == RegistrationStatus.REGISTERED -> EmeraldCall
        regStatus == RegistrationStatus.REGISTERING -> AmberWarning
        regStatus == RegistrationStatus.FAILED -> CoralDanger
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.TopCenter
    ) {
        val compactHeight = maxHeight < 650.dp
        val veryCompactHeight = maxHeight < 560.dp
        val keySize = when {
            veryCompactHeight -> 54.dp
            compactHeight -> 62.dp
            else -> 72.dp
        }
        val keyRowSpacing = when {
            veryCompactHeight -> 6.dp
            compactHeight -> 8.dp
            else -> 12.dp
        }
        val callBtnSize = when {
            veryCompactHeight -> 58.dp
            compactHeight -> 62.dp
            else -> 68.dp
        }
        val sideBtnSize = when {
            veryCompactHeight -> 48.dp
            compactHeight -> 50.dp
            else -> 54.dp
        }
        val keypadTopGap = when {
            veryCompactHeight -> 6.dp
            compactHeight -> 8.dp
            else -> 12.dp
        }
        val actionTopGap = when {
            veryCompactHeight -> 8.dp
            compactHeight -> 12.dp
            else -> 16.dp
        }

        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: Translucent SIP Status & Balance Glass Pill (left) + Glass Search/More buttons (right)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = glassContainerColor(elevated = false),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, glassBorderBrush()),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenAccounts)
                        .testTag("dialer_status_balance_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            text = primaryAccount?.accountName?.ifBlank { primaryAccount.username } ?: "Add SIP",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val bal = primaryState?.accountBalance
                        if (!bal.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(EmeraldCall.copy(alpha = if (isDark) 0.22f else 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AccountBalanceWallet,
                                    contentDescription = "Balance",
                                    tint = EmeraldCall,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = bal,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = EmeraldCall,
                                    maxLines = 1
                                )
                            }
                        } else if (primaryAccount != null) {
                            Text(
                                text = "• Balance",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassCircleButton(
                        size = 44.dp,
                        onClick = onOpenSearch,
                        modifier = Modifier.testTag("dialer_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "Search contacts",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box {
                        LiquidGlassCircleButton(
                            size = 44.dp,
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("dialer_more_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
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
            }

            // Flexible middle area: contact suggestions scroll inside weight(1f) so they NEVER push
            // the dialed number, keypad, or green Call button below the bottom nav bar.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (matchedContacts.isNotEmpty()) {
                    LiquidGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .padding(top = 6.dp, bottom = 4.dp),
                        shape = RoundedCornerShape(22.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 2.dp)
                        ) {
                            matchedContacts.forEachIndexed { idx, (contact, phone) ->
                                val avatarColor = DIALER_AVATAR_COLORS[abs(contact.displayName.hashCode()) % DIALER_AVATAR_COLORS.size]
                                val firstChar = contact.displayName.firstOrNull()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenContactDetail(contact) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                        .testTag("dialer_suggestion_$idx"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(avatarColor.copy(alpha = 0.88f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = firstChar?.uppercaseChar()?.toString() ?: "#",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = Color.White
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = highlightDialQuery(contact.displayName, dialInput),
                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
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
                                        modifier = Modifier.padding(start = 52.dp, end = 12.dp),
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Dialed Number / SIP URI display
                OutlinedTextField(
                    value = numberFieldValue,
                    onValueChange = { updated ->
                        textSelection = updated.selection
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
                        fontSize = when {
                            dialInput.length > 13 -> 24.sp
                            compactHeight -> 30.sp
                            else -> 36.sp
                        },
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 1.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        cursorColor = MaterialTheme.colorScheme.primary,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    )
                )
            }

            Spacer(modifier = Modifier.height(keypadTopGap))

            // iPhone-style Circular Translucent Liquid Glass 3x4 Keypad (adaptively sized)
            Column(
                verticalArrangement = Arrangement.spacedBy(keyRowSpacing),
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
                            LiquidGlassCircleButton(
                                size = keySize,
                                elevated = !isDark,
                                onClick = {
                                    textSelection = null
                                    onDigitPress(key.digit)
                                },
                                onLongClick = {
                                    if (key.digit == '0') {
                                        textSelection = null
                                        onDigitPress('+')
                                    }
                                },
                                modifier = Modifier.testTag("dial_key_${key.digit}")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = key.digit.toString(),
                                        style = MaterialTheme.typography.headlineLarge.copy(
                                            fontSize = when {
                                                veryCompactHeight -> 24.sp
                                                compactHeight -> 27.sp
                                                else -> 31.sp
                                            },
                                            fontWeight = FontWeight.Normal,
                                            lineHeight = if (compactHeight) 28.sp else 34.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (key.digit == '1') {
                                        Icon(
                                            imageVector = Icons.Filled.Voicemail,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(if (compactHeight) 10.dp else 12.dp)
                                        )
                                    } else if (key.sub.isNotEmpty() && !veryCompactHeight) {
                                        Text(
                                            text = key.sub,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = if (compactHeight) 8.5.sp else 9.5.sp,
                                                letterSpacing = 1.1.sp,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else if (!veryCompactHeight) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(actionTopGap))

            // 3-slot Bottom Action Row: Glass Video Call | Emerald Glass Call | Glass Backspace
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(width = keySize, height = callBtnSize),
                    contentAlignment = Alignment.Center
                ) {
                    LiquidGlassCircleButton(
                        size = sideBtnSize,
                        onClick = {
                            if (dialInput.isNotBlank()) {
                                onSipVideoCall(dialInput)
                            } else {
                                onCallClick()
                            }
                        },
                        modifier = Modifier.testTag("dialer_video_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Videocam,
                            contentDescription = "SIP Video Call",
                            tint = if (dialInput.isNotBlank()) EmeraldCall else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(if (compactHeight) 22.dp else 24.dp)
                        )
                    }
                }

                // Glowing Emerald Glass Circular Call Button
                Surface(
                    shape = CircleShape,
                    color = EmeraldCall,
                    border = BorderStroke(
                        1.dp,
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.65f),
                                Color.White.copy(alpha = 0.15f)
                            )
                        )
                    ),
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(callBtnSize)
                        .clip(CircleShape)
                        .clickable(onClick = onCallClick)
                        .testTag("dialer_call_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = "Place Call",
                            tint = Color.White,
                            modifier = Modifier.size(if (compactHeight) 27.dp else 30.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier.size(width = keySize, height = callBtnSize),
                    contentAlignment = Alignment.Center
                ) {
                    if (dialInput.isNotEmpty()) {
                        LiquidGlassCircleButton(
                            size = sideBtnSize,
                            onClick = {
                                textSelection = null
                                onBackspace()
                            },
                            onLongClick = {
                                textSelection = null
                                onClearInput()
                            },
                            modifier = Modifier.testTag("dialer_backspace_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = "Delete digit",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(if (compactHeight) 20.dp else 22.dp)
                            )
                        }
                    }
                }
            }

            // Clearance above the floating Liquid Glass navigation dock
            Spacer(modifier = Modifier.height(if (compactHeight) 8.dp else 12.dp))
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
