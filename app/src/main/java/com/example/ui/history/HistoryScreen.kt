package com.example.ui.history

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.CallDirection
import com.example.core.model.CallHistoryItem
import com.example.core.model.CallOutcome
import com.example.core.model.DeviceContact
import com.example.telecom.SimCallManager
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SimNumberBadge
import com.example.ui.components.formatDurationSeconds
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.GroupedGlassItemBox
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LiquidGlassCard
import com.example.ui.theme.LiquidGlassCircleButton
import com.example.ui.theme.SimOneBlue
import com.example.ui.theme.SimTwoPurple
import com.example.ui.theme.glassContainerColor
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class HistoryFilter(val label: String) {
    ALL("All calls"),
    MISSED("Missed calls"),
    INCOMING("Incoming"),
    OUTGOING("Outgoing"),
    SIP("SIP calls"),
    SIM("SIM calls")
}

private data class ResolvedHistoryEntry(
    val item: CallHistoryItem,
    val displayName: String,
    val cleanNumber: String,
    val timeText: String
)

@Composable
fun HistoryScreen(
    history: List<CallHistoryItem>,
    contacts: List<DeviceContact>,
    isDefaultDialer: Boolean,
    hasCallLogPermission: Boolean = true,
    onRequestCallLogPermission: () -> Unit = {},
    onCallClick: (String) -> Unit,
    onLoadToDialer: (String) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearAll: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestDefaultDialer: () -> Unit,
    modifier: Modifier = Modifier
) {
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }
    var query by remember { mutableStateOf("") }
    var showFilterMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var expandedId by remember { mutableStateOf<Long?>(null) }

    val contactLookupByTail = remember(contacts) {
        buildMap {
            contacts.forEach { contact ->
                contact.phoneNumbers.forEach { raw ->
                    val digits = raw.filter { it.isDigit() }
                    if (digits.length >= 7) {
                        put(digits.takeLast(10), contact.displayName)
                        put(digits.takeLast(7), contact.displayName)
                    } else if (digits.length >= 3) {
                        put(digits, contact.displayName)
                    }
                }
            }
        }
    }

    val resolvedAll = remember(history, contactLookupByTail) {
        val timeFormatter = SimpleDateFormat("h:mm a", Locale.getDefault())
        history.map { item ->
            val rawNum = extractCleanRecentsNumber(item.remoteNumberOrUri)
            val currentName = item.remoteDisplayName.trim()
            val looksLikeNumber = currentName.isBlank() ||
                currentName == rawNum ||
                currentName == item.remoteNumberOrUri.trim() ||
                currentName.equals("Unknown", ignoreCase = true) ||
                currentName.all { it.isDigit() || it in "+-() ." }
            val resolvedName = if (!looksLikeNumber) {
                currentName
            } else {
                val digits = rawNum.filter { it.isDigit() }
                contactLookupByTail[digits.takeLast(10)]
                    ?: contactLookupByTail[digits.takeLast(7)]
                    ?: contactLookupByTail[digits]
                    ?: rawNum.ifBlank { currentName }
            }
            ResolvedHistoryEntry(
                item = item,
                displayName = resolvedName,
                cleanNumber = rawNum,
                timeText = timeFormatter.format(Date(item.timestampMs)).lowercase()
            )
        }
    }

    val filtered = remember(resolvedAll, filter, query) {
        val q = query.trim().lowercase()
        resolvedAll.filter { entry ->
            val item = entry.item
            val isSim = item.accountId == SimCallManager.SIM_ACCOUNT_ID
            val matchesFilter = when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.MISSED -> item.outcome == CallOutcome.MISSED || item.outcome == CallOutcome.DECLINED
                HistoryFilter.INCOMING -> item.direction == CallDirection.INCOMING
                HistoryFilter.OUTGOING -> item.direction == CallDirection.OUTGOING
                HistoryFilter.SIP -> !isSim
                HistoryFilter.SIM -> isSim
            }
            val matchesQuery = q.isEmpty() ||
                entry.displayName.lowercase().contains(q) ||
                entry.cleanNumber.lowercase().contains(q) ||
                item.remoteDisplayName.lowercase().contains(q) ||
                item.accountName.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    val groupedByDay = remember(filtered) {
        val cal = Calendar.getInstance()
        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yYear = yesterdayCal.get(Calendar.YEAR)
        val yDay = yesterdayCal.get(Calendar.DAY_OF_YEAR)
        val dayFormatter = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
        filtered.groupBy { entry ->
            val ts = entry.item.timestampMs
            when {
                DateUtils.isToday(ts) -> "Today"
                else -> {
                    cal.timeInMillis = ts
                    if (cal.get(Calendar.YEAR) == yYear && cal.get(Calendar.DAY_OF_YEAR) == yDay) {
                        "Yesterday"
                    } else {
                        dayFormatter.format(Date(ts))
                    }
                }
            }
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
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (filter == HistoryFilter.ALL) "Recents" else filter.label,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        LiquidGlassCircleButton(
                            size = 42.dp,
                            onClick = { showFilterMenu = true },
                            modifier = Modifier.testTag("history_filter_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FilterList,
                                contentDescription = "Filter calls",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showFilterMenu,
                            onDismissRequest = { showFilterMenu = false }
                        ) {
                            HistoryFilter.entries.forEach { f ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = f.label,
                                            fontWeight = if (filter == f) FontWeight.Bold else FontWeight.Normal,
                                            color = if (filter == f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        filter = f
                                        showFilterMenu = false
                                    }
                                )
                            }
                        }
                    }

                    Box {
                        LiquidGlassCircleButton(
                            size = 42.dp,
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.testTag("history_more_button")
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
                            if (history.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Clear all recents", color = CoralDanger) },
                                    onClick = {
                                        showMoreMenu = false
                                        onClearAll()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("history_search_input"),
                placeholder = { Text("Search contacts or numbers...") },
                leadingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Clear search"
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "Search recents"
                        )
                    }
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedLeadingIconColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedBorderColor = Color(0xFF3B82F6),
                    unfocusedBorderColor = Color(0xFF3B82F6).copy(alpha = 0.85f),
                    focusedContainerColor = Color(0xFF0A1628).copy(alpha = 0.88f),
                    unfocusedContainerColor = Color(0xFF071222).copy(alpha = 0.82f)
                )
            )

            if (!hasCallLogPermission) {
                LiquidGlassCard(
                    shape = RoundedCornerShape(22.dp),
                    onClick = onRequestCallLogPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("history_sync_calllog_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sync Phone Call History",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Allow Call Log access to sync recent calls both ways with your phone dialer.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Allow",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (groupedByDay.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Filled.History,
                    title = "No Recent Calls",
                    subtitle = "Incoming, outgoing, and missed SIM or SIP calls will appear here."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    groupedByDay.forEachIndexed { groupIdx, (dayLabel, itemsInDay) ->
                        item(key = "day_header_$dayLabel", contentType = "day_header") {
                            Text(
                                text = dayLabel,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(
                                    start = 12.dp,
                                    top = if (groupIdx == 0) 0.dp else 14.dp,
                                    bottom = 6.dp
                                )
                            )
                        }

                        itemsIndexed(
                            items = itemsInDay,
                            key = { _, entry -> "${entry.item.id}_${entry.item.timestampMs}" },
                            contentType = { _, _ -> "history_row" }
                        ) { idx, entry ->
                            val isFirst = idx == 0
                            val isLast = idx == itemsInDay.lastIndex
                            val item = entry.item
                            GroupedGlassItemBox(isFirst = isFirst, isLast = isLast) {
                                RecentsRowItem(
                                    item = item,
                                    resolvedDisplay = entry.displayName,
                                    cleanNumber = entry.cleanNumber,
                                    timeText = entry.timeText,
                                    isExpanded = expandedId == item.id,
                                    onToggleExpand = {
                                        expandedId = if (expandedId == item.id) null else item.id
                                    },
                                    onCall = {
                                        onCallClick(entry.cleanNumber.ifBlank { item.remoteNumberOrUri })
                                    },
                                    onEditInKeypad = {
                                        onLoadToDialer(entry.cleanNumber.ifBlank { item.remoteNumberOrUri })
                                    },
                                    onDelete = { onDeleteItem(item.id) }
                                )
                                if (!isLast) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 20.dp),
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

@Composable
private fun RecentsRowItem(
    item: CallHistoryItem,
    resolvedDisplay: String,
    cleanNumber: String,
    timeText: String,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onCall: () -> Unit,
    onEditInKeypad: () -> Unit,
    onDelete: () -> Unit
) {
    val isSimRecord = item.accountId == SimCallManager.SIM_ACCOUNT_ID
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
    val showNumberSub = cleanNumber.isNotBlank() &&
        !resolvedDisplay.equals(cleanNumber, ignoreCase = true)
    val simSlotNum = remember(item.accountName) {
        if (item.accountName.contains("2")) 2 else 1
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpand)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                    text = resolvedDisplay,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.5.sp
                    ),
                    color = if (isMissed) CoralDanger else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (showNumberSub) {
                    Text(
                        text = cleanNumber,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                if (isSimRecord) {
                    SimNumberBadge(
                        slotNumber = simSlotNum,
                        color = if (simSlotNum == 2) SimTwoPurple else SimOneBlue,
                        compact = true
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = EmeraldCall.copy(alpha = 0.2f),
                        border = BorderStroke(0.6.dp, EmeraldCall.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "SIP",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = EmeraldCall,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(110))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (item.durationSec > 0) {
                    Text(
                        text = "Duration: ${formatDurationSeconds(item.durationSec)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = EmeraldCall,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onCall)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Call,
                                contentDescription = "Call $resolvedDisplay",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    LiquidGlassCircleButton(
                        size = 48.dp,
                        onClick = onEditInKeypad
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Dialpad,
                            contentDescription = "Edit in Keypad",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    LiquidGlassCircleButton(
                        size = 48.dp,
                        onClick = onDelete
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete call record",
                            tint = CoralDanger,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun extractCleanRecentsNumber(raw: String): String {
    val trimmed = raw.trim()
        .removePrefix("tel:")
        .removePrefix("sips:")
        .removePrefix("sip:")
    val insideAngle = if (trimmed.contains("<") && trimmed.contains(">")) {
        trimmed.substringAfter("<").substringBefore(">")
    } else {
        trimmed
    }
    return insideAngle
        .removePrefix("tel:")
        .removePrefix("sips:")
        .removePrefix("sip:")
        .substringBefore("@")
        .substringBefore(";")
        .trim()
}
