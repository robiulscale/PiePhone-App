package com.example.ui.contacts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceContact
import com.example.ui.components.EmptyStatePanel
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.GroupedGlassItemBox
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LiquidGlassCircleButton
import com.example.ui.theme.glassContainerColor
import kotlin.math.abs

private val AVATAR_COLORS = listOf(
    Color(0xFFEC4899),
    Color(0xFF22C55E),
    Color(0xFF3B82F6),
    Color(0xFFA855F7),
    Color(0xFFF97316),
    Color(0xFF14B8A6)
)

private val CONTACTS_STRIP_REGEX = Regex("[\\s\\-()]+")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen(
    contacts: List<DeviceContact>,
    hasContactsPermission: Boolean,
    isDefaultDialer: Boolean,
    onRequestContactsPermission: () -> Unit,
    onOpenContactDetail: (DeviceContact) -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var query by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    fun copyPhoneNumber(rawNumber: String) {
        val number = rawNumber.trim()
        if (number.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Phone number", number))
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        Toast.makeText(context, "Copied $number", Toast.LENGTH_SHORT).show()
    }

    val filtered = remember(contacts, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            contacts
        } else {
            val normQ = q.replace(CONTACTS_STRIP_REGEX, "")
            contacts.filter { c ->
                c.displayName.lowercase().contains(q) ||
                    c.phoneNumbers.any { num ->
                        num.lowercase().contains(q) ||
                            (normQ.isNotEmpty() && num.replace(CONTACTS_STRIP_REGEX, "").contains(normQ))
                    }
            }
        }
    }

    val groupedContacts = remember(filtered) {
        filtered.groupBy { contact ->
            val ch = contact.displayName.firstOrNull()
            if (ch != null && ch.isLetter()) ch.uppercaseChar().toString() else "&"
        }.entries.toList()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .padding(horizontal = 14.dp)
        ) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Pi Phone",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (hasContactsPermission) {
                    "${contacts.size} contacts • Long-press to copy number"
                } else {
                    "Grant contacts permission to view address book"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassCircleButton(
                    size = 42.dp,
                    onClick = {
                        runCatching {
                            val addIntent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
                                type = ContactsContract.RawContacts.CONTENT_TYPE
                            }
                            context.startActivity(addIntent)
                        }
                    },
                    modifier = Modifier.testTag("contacts_add_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Create new contact",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                LiquidGlassCircleButton(
                    size = 42.dp,
                    onClick = {
                        showSearch = !showSearch
                        if (!showSearch) query = ""
                    },
                    modifier = Modifier.testTag("contacts_search_toggle")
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
                        size = 42.dp,
                        onClick = { showMoreMenu = true },
                        modifier = Modifier.testTag("contacts_more_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("SIP Accounts & Balance") },
                            onClick = {
                                showMoreMenu = false
                                onOpenAccounts()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            onClick = {
                                showMoreMenu = false
                                onOpenSettings()
                            }
                        )
                        if (!isDefaultDialer) {
                            DropdownMenuItem(
                                text = { Text("Set as Default Dialer") },
                                onClick = {
                                    showMoreMenu = false
                                    onRequestDefaultDialer()
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            AnimatedVisibility(
                visible = showSearch,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120))
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("contacts_search_input"),
                    placeholder = { Text("Search contacts or numbers…") },
                    leadingIcon = {
                        IconButton(
                            onClick = {
                                showSearch = false
                                query = ""
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search")
                        }
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { query = "" },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        focusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        focusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        focusedContainerColor = glassContainerColor(elevated = true),
                        unfocusedContainerColor = glassContainerColor(elevated = false)
                    )
                )
            }

            if (!hasContactsPermission) {
                EmptyStatePanel(
                    icon = Icons.Filled.Contacts,
                    title = "Device Contacts Access",
                    subtitle = "Grant Contacts permission to view your contacts sorted A–Z.",
                    actionLabel = "Grant Contacts Permission",
                    onAction = onRequestContactsPermission,
                    modifier = Modifier.testTag("grant_contacts_permission_card")
                )
            } else if (groupedContacts.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Filled.Contacts,
                    title = "No Matching Contacts",
                    subtitle = if (query.isBlank()) "Your device contacts list is empty." else "No contacts match \"$query\"."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    groupedContacts.forEachIndexed { groupIdx, (sectionLetter, itemsInSection) ->
                        item(key = "section_header_$sectionLetter", contentType = "section_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 12.dp,
                                        end = 12.dp,
                                        top = if (groupIdx == 0) 0.dp else 14.dp,
                                        bottom = 6.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (query.isNotBlank() && groupedContacts.size == 1) "Contacts" else sectionLetter,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (query.isNotBlank()) {
                                    Text(
                                        text = "${itemsInSection.size} found",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 13.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        itemsIndexed(
                            items = itemsInSection,
                            key = { _, c -> c.id },
                            contentType = { _, _ -> "contact_row" }
                        ) { idx, contact ->
                            val isFirst = idx == 0
                            val isLast = idx == itemsInSection.lastIndex
                            val firstChar = contact.displayName.firstOrNull()
                            val hasLetterName = firstChar != null && firstChar.isLetter()
                            val avatarColor = remember(contact.displayName) {
                                AVATAR_COLORS[abs(contact.displayName.hashCode()) % AVATAR_COLORS.size]
                            }
                            val primaryNumber = contact.phoneNumbers.firstOrNull()

                            GroupedGlassItemBox(isFirst = isFirst, isLast = isLast) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = { onOpenContactDetail(contact) },
                                            onLongClick = {
                                                if (!primaryNumber.isNullOrBlank()) {
                                                    copyPhoneNumber(primaryNumber)
                                                }
                                            },
                                            onLongClickLabel = "Copy phone number"
                                        )
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                        .testTag("contact_row_${contact.id}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(avatarColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (hasLetterName) {
                                            Text(
                                                text = firstChar!!.uppercaseChar().toString(),
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = Color.White
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Person,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(16.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = highlightContactQuery(contact.displayName, query),
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 16.5.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!primaryNumber.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = highlightContactQuery(primaryNumber, query),
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = JetBrainsMono,
                                                    fontSize = 12.5.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (!isLast) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 72.dp, end = 16.dp),
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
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

private fun highlightContactQuery(text: String, query: String) = buildAnnotatedString {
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
