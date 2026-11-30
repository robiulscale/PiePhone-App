package com.example.ui.history

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.CallDirection
import com.example.core.model.CallHistoryItem
import com.example.core.model.CallOutcome
import com.example.telecom.SimCallManager
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SimNumberBadge
import com.example.ui.components.formatDurationSeconds
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldCall
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SimOneBlue
import com.example.ui.theme.SimTwoPurple
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private enum class HistoryFilter(val label: String) {
    ALL("All calls"),
    MISSED("Missed calls"),
    INCOMING("Incoming"),
    OUTGOING("Outgoing"),
    SIP("SIP calls"),
    SIM("SIM calls")
}

@Composable
fun HistoryScreen(
    history: List<CallHistoryItem>,
    isDefaultDialer: Boolean,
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
    var showSearch by remember { mutableStateOf(false) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var expandedId by remember { mutableStateOf<Long?>(null) }

    val filtered = remember(history, filter, query) {
        val q = query.trim().lowercase()
        history.filter { item ->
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
                item.remoteDisplayName.lowercase().contains(q) ||
                item.remoteNumberOrUri.lowercase().contains(q) ||
                item.accountName.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    val groupedByDay = remember(filtered) {
        filtered.groupBy { formatDayHeader(it.timestampMs) }.entries.toList()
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
            // Samsung One UI centered "Phone" header + right action icons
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
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (filter == HistoryFilter.ALL) "" else filter.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(
                            onClick = { showFilterMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("history_filter_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FilterList,
                                contentDescription = "Filter calls",
                                tint = MaterialTheme.colorScheme.onSurface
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

                    IconButton(
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) query = ""
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("history_search_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "Search recents",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("history_more_button")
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

            AnimatedVisibility(visible = showSearch) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("history_search_input"),
                    placeholder = { Text("Search recents…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp)
                )
            }

            if (groupedByDay.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Filled.History,
                    title = "No Recent Calls",
                    subtitle = "Incoming, outgoing, and missed SIM or SIP calls will appear here."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    groupedByDay.forEach { (dayLabel, itemsInDay) ->
                        item(key = "day_$dayLabel") {
                            Column {
                                Text(
                                    text = dayLabel,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 12.dp, bottom = 6.dp)
                                )
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column {
                                        itemsInDay.forEachIndexed { idx, item ->
                                            RecentsRowItem(
                                                item = item,
                                                isExpanded = expandedId == item.id,
                                                onToggleExpand = {
                                                    expandedId = if (expandedId == item.id) null else item.id
                                                },
                                                onCall = {
                                                    val cleanTarget = item.remoteNumberOrUri.removePrefix("tel:")
                                                    onCallClick(cleanTarget)
                                                },
                                                onEditInKeypad = {
                                                    val cleanTarget = item.remoteNumberOrUri.removePrefix("tel:")
                                                    onLoadToDialer(cleanTarget)
                                                },
                                                onDelete = { onDeleteItem(item.id) }
                                            )
                                            if (idx < itemsInDay.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(horizontal = 20.dp),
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

@Composable
private fun RecentsRowItem(
    item: CallHistoryItem,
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
    val display = item.remoteDisplayName.ifBlank { item.remoteNumberOrUri.removePrefix("tel:") }
    val timeText = remember(item.timestampMs) {
        SimpleDateFormat("h:mm a", Locale.getDefault())
            .format(Date(item.timestampMs))
            .lowercase()
    }
    val simSlotNum = remember(item.accountName) {
        when {
            item.accountName.contains("2") -> 2
            else -> 1
        }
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
                    text = display,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Normal,
                        fontSize = 17.sp
                    ),
                    color = if (isMissed) CoralDanger else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.durationSec > 0) {
                    Text(
                        text = formatDurationSeconds(item.durationSec),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        shape = RoundedCornerShape(4.dp),
                        color = EmeraldCall.copy(alpha = 0.2f)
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

        AnimatedVisibility(visible = isExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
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
                            contentDescription = "Call $display",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onEditInKeypad,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Dialpad,
                        contentDescription = "Edit in Keypad",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete call record",
                        tint = CoralDanger
                    )
                }
            }
        }
    }
}

private fun formatDayHeader(timestampMs: Long): String {
    if (DateUtils.isToday(timestampMs)) return "Today"
    val cal = Calendar.getInstance()
    val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    cal.timeInMillis = timestampMs
    if (cal.get(Calendar.YEAR) == yesterdayCal.get(Calendar.YEAR) &&
        cal.get(Calendar.DAY_OF_YEAR) == yesterdayCal.get(Calendar.DAY_OF_YEAR)
    ) {
        return "Yesterday"
    }
    return SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(timestampMs))
}
