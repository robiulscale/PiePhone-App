package com.example.ui.contacts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.example.ui.theme.JetBrainsMono
import kotlin.math.abs

private val AVATAR_COLORS = listOf(
    Color(0xFFEC4899),
    Color(0xFF22C55E),
    Color(0xFF3B82F6),
    Color(0xFFA855F7),
    Color(0xFFF97316),
    Color(0xFF14B8A6)
)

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
        val normQ = q.replace(Regex("[\\s\\-()]+"), "")
        val list = if (q.isEmpty()) contacts
        else contacts.filter { c ->
            c.displayName.lowercase().contains(q) ||
                c.phoneNumbers.any { num ->
                    num.lowercase().contains(q) ||
                        (normQ.isNotEmpty() && num.replace(Regex("[\\s\\-()]+"), "").contains(normQ))
                }
        }
        list.sortedWith(
            compareBy<DeviceContact>(
                { !it.displayName.firstOrNull().let { ch -> ch != null && ch.isLetter() } },
                { it.displayName.lowercase() }
            )
        )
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
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .padding(horizontal = 14.dp)
        ) {
            // Samsung One UI Phone Header + contact count subtitle
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = "Phone",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Normal
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (hasContactsPermission) {
                    "${contacts.size} contacts with phone numbers"
                } else {
                    "Grant contacts permission to view address book"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(10.dp))

            // Right-aligned +, Search, More Menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        runCatching {
                            val addIntent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
                                type = ContactsContract.RawContacts.CONTENT_TYPE
                            }
                            context.startActivity(addIntent)
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("contacts_add_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Create new contact",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = {
                        showSearch = !showSearch
                        if (!showSearch) query = ""
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("contacts_search_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search contacts",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Box {
                    IconButton(
                        onClick = { showMoreMenu = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("contacts_more_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface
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

            AnimatedVisibility(visible = showSearch) {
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
                    shape = RoundedCornerShape(24.dp)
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
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    groupedContacts.forEach { (sectionLetter, itemsInSection) ->
                        item(key = "section_$sectionLetter") {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (query.isNotBlank() && groupedContacts.size == 1) "Contacts" else sectionLetter,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Medium,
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
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column {
                                        itemsInSection.forEachIndexed { idx, contact ->
                                            val firstChar = contact.displayName.firstOrNull()
                                            val hasLetterName = firstChar != null && firstChar.isLetter()
                                            val avatarColor = AVATAR_COLORS[abs(contact.displayName.hashCode()) % AVATAR_COLORS.size]
                                            val primaryNumber = contact.phoneNumbers.firstOrNull()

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
                                                            fontWeight = FontWeight.Normal,
                                                            fontSize = 17.sp
                                                        ),
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (query.isNotBlank() && !primaryNumber.isNullOrBlank()) {
                                                        Spacer(modifier = Modifier.height(2.dp))
                                                        Text(
                                                            text = highlightContactQuery(primaryNumber, query),
                                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                                fontFamily = JetBrainsMono,
                                                                fontSize = 13.sp
                                                            ),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                            if (idx < itemsInSection.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 72.dp, end = 16.dp),
                                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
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
