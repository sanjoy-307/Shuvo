package com.example.ui

import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.HistoryDisplayItem
import com.example.core.HistoryFolderFilter
import com.example.core.HistoryOrganizer
import com.example.data.CommandLog
import com.example.data.SecurityAlert
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ManualAmber

@Composable
fun HistoryScreen(
    logs: List<CommandLog>,
    alerts: List<SecurityAlert>,
    initialFolder: HistoryFolderFilter = HistoryFolderFilter.ALL,
    onReplayCommand: (String) -> Unit,
    onResolveAlert: (SecurityAlert) -> Unit,
    onClearCommandHistory: () -> Unit,
    onClearAlerts: () -> Unit,
    onDeleteCommandLog: (CommandLog) -> Unit = {},
    onDeleteAlert: (SecurityAlert) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedFolder by remember(initialFolder) { mutableStateOf(initialFolder) }
    var searchQuery by remember { mutableStateOf("") }
    var confirmClearCommands by remember { mutableStateOf(false) }
    var confirmClearAlerts by remember { mutableStateOf(false) }

    val voiceCount = remember(logs) { logs.count { it.inputSource.equals("VOICE", ignoreCase = true) } }
    val typedCount = remember(logs) { logs.count { !it.inputSource.equals("VOICE", ignoreCase = true) } }
    val alertCount = alerts.size

    val filteredItems = remember(logs, alerts, selectedFolder, searchQuery) {
        HistoryOrganizer.filterItems(logs, alerts, selectedFolder, searchQuery)
    }
    val dateGroups = remember(filteredItems) {
        HistoryOrganizer.groupByDate(filteredItems)
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .testTag("history_lazy_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "হিস্ট্রি ফোল্ডার",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            "ভয়েস, টাইপ ইনপুট ও পুরোনো নোটিফিকেশন আলাদা ফোল্ডারে তারিখ ও সময়সহ সংরক্ষিত।",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (selectedFolder == HistoryFolderFilter.NOTIFICATIONS && alerts.isNotEmpty()) {
                        IconButton(
                            onClick = { confirmClearAlerts = true },
                            modifier = Modifier.testTag("clear_alerts_button"),
                        ) {
                            Icon(
                                Icons.Rounded.DeleteSweep,
                                contentDescription = "পুরোনো নোটিফিকেশন মুছুন",
                                tint = DangerRose,
                            )
                        }
                    } else if (selectedFolder != HistoryFolderFilter.NOTIFICATIONS && logs.isNotEmpty()) {
                        IconButton(
                            onClick = { confirmClearCommands = true },
                            modifier = Modifier.testTag("clear_command_history_button"),
                        ) {
                            Icon(
                                Icons.Rounded.DeleteSweep,
                                contentDescription = "হিস্ট্রি মুছুন",
                                tint = DangerRose,
                            )
                        }
                    }
                }
            }

            // Folder Summary Pills
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FolderCountMiniCard(
                        label = "ভয়েস",
                        count = voiceCount,
                        icon = Icons.Rounded.Mic,
                        accent = ElectricTeal,
                        selected = selectedFolder == HistoryFolderFilter.VOICE,
                        onClick = { selectedFolder = HistoryFolderFilter.VOICE },
                        modifier = Modifier.weight(1f).testTag("folder_card_voice"),
                    )
                    FolderCountMiniCard(
                        label = "টাইপ",
                        count = typedCount,
                        icon = Icons.Rounded.Keyboard,
                        accent = LuminousCyan,
                        selected = selectedFolder == HistoryFolderFilter.TYPED,
                        onClick = { selectedFolder = HistoryFolderFilter.TYPED },
                        modifier = Modifier.weight(1f).testTag("folder_card_typed"),
                    )
                    FolderCountMiniCard(
                        label = "সতর্কতা",
                        count = alertCount,
                        icon = Icons.Rounded.Notifications,
                        accent = ManualAmber,
                        selected = selectedFolder == HistoryFolderFilter.NOTIFICATIONS,
                        onClick = { selectedFolder = HistoryFolderFilter.NOTIFICATIONS },
                        modifier = Modifier.weight(1f).testTag("folder_card_notifications"),
                    )
                }
            }

            // Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HistoryFolderFilter.entries) { folder ->
                        val count = when (folder) {
                            HistoryFolderFilter.ALL -> logs.size + alerts.size
                            HistoryFolderFilter.VOICE -> voiceCount
                            HistoryFolderFilter.TYPED -> typedCount
                            HistoryFolderFilter.NOTIFICATIONS -> alertCount
                        }
                        FilterChip(
                            selected = selectedFolder == folder,
                            onClick = { selectedFolder = folder },
                            label = { Text("${folder.labelBn} ($count)") },
                            modifier = Modifier.testTag("history_filter_${folder.name.lowercase()}"),
                        )
                    }
                }
            }

            // Search bar
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("কমান্ড, উত্তর বা নোটিফিকেশন খুঁজুন...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "খোঁজ মুছুন")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("history_search_input"),
                )
            }

            if (dateGroups.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth().testTag("history_empty_state"),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                when (selectedFolder) {
                                    HistoryFolderFilter.VOICE -> "কোনো ভয়েস হিস্ট্রি নেই"
                                    HistoryFolderFilter.TYPED -> "কোনো টাইপ করা কমান্ড নেই"
                                    HistoryFolderFilter.NOTIFICATIONS -> "কোনো পুরোনো নোটিফিকেশন নেই"
                                    HistoryFolderFilter.ALL -> "এই ফোল্ডারে এখনো কোনো রেকর্ড নেই"
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "নতুন ভয়েস বা টাইপ কমান্ড দিলে তারিখ ও সময়সহ এখানে আলাদাভাবে সংরক্ষিত হবে।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                dateGroups.forEach { group ->
                    item(key = "hdr_${group.dateLabelBn}") {
                        Text(
                            text = group.dateLabelBn,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                        )
                    }
                    items(group.items, key = { it.key }) { item ->
                        when (item) {
                            is HistoryDisplayItem.CommandEntry -> HistoryCommandCard(
                                log = item.log,
                                timeLabel = HistoryOrganizer.formatTimeLabel(item.timestampMs),
                                onReplay = { onReplayCommand(item.log.rawCommand) },
                                onDelete = { onDeleteCommandLog(item.log) },
                            )
                            is HistoryDisplayItem.AlertEntry -> HistoryAlertCard(
                                alert = item.alert,
                                timeLabel = HistoryOrganizer.formatTimeLabel(item.timestampMs),
                                onResolve = { onResolveAlert(item.alert) },
                                onDelete = { onDeleteAlert(item.alert) },
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }
    }

    if (confirmClearCommands) {
        AlertDialog(
            onDismissRequest = { confirmClearCommands = false },
            title = { Text("কমান্ড হিস্ট্রি মুছবেন?") },
            text = { Text("সব ভয়েস ও টাইপ করা কমান্ডের ইতিহাস এই ফোন থেকে মুছে যাবে।") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearCommandHistory()
                        confirmClearCommands = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRose),
                ) { Text("মুছে ফেলুন") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearCommands = false }) { Text("বাতিল") }
            },
        )
    }

    if (confirmClearAlerts) {
        AlertDialog(
            onDismissRequest = { confirmClearAlerts = false },
            title = { Text("পুরোনো নোটিফিকেশন মুছবেন?") },
            text = { Text("সংরক্ষিত সব নিরাপত্তা সতর্কতা ও পুরোনো নোটিফিকেশন মুছে যাবে।") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAlerts()
                        confirmClearAlerts = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRose),
                ) { Text("মুছে ফেলুন") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAlerts = false }) { Text("বাতিল") }
            },
        )
    }
}

@Composable
private fun FolderCountMiniCard(
    label: String,
    count: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = modifier.border(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
            shape = RoundedCornerShape(16.dp),
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "$count",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun HistoryCommandCard(
    log: CommandLog,
    timeLabel: String,
    onReplay: () -> Unit,
    onDelete: () -> Unit,
) {
    val isVoice = log.inputSource.equals("VOICE", ignoreCase = true)
    val accent = if (isVoice) ElectricTeal else LuminousCyan
    val displayResponse = log.responseText.ifBlank { log.aiSummary }
    val statusColor = when (log.status.uppercase()) {
        "FAILED" -> DangerRose
        "AWAITING_CONFIRM", "PENDING_CONFIRMATION" -> ManualAmber
        "CANCELLED", "UNDONE" -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> AutoEmerald
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(color = accent.copy(alpha = 0.16f), shape = CircleShape) {
                        Icon(
                            if (isVoice) Icons.Rounded.Mic else Icons.Rounded.Keyboard,
                            contentDescription = if (isVoice) "ভয়েস ইনপুট" else "টাইপ ইনপুট",
                            tint = accent,
                            modifier = Modifier.padding(6.dp).size(14.dp),
                        )
                    }
                    Text(
                        if (isVoice) "ভয়েস" else "টাইপ",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text("• $timeLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RiskBadge(log.riskLevel)
            }

            Text(
                text = log.rawCommand,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (displayResponse.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = displayResponse,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${log.executionMode} • ${log.status}",
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onReplay,
                        modifier = Modifier.testTag("replay_command_${log.id}"),
                    ) {
                        Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("আবার চালান")
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_command_${log.id}"),
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "এই কমান্ডটি মুছুন",
                            tint = DangerRose,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryAlertCard(
    alert: SecurityAlert,
    timeLabel: String,
    onResolve: () -> Unit,
    onDelete: () -> Unit,
) {
    val accent = when (alert.severity.uppercase()) {
        "HIGH" -> DangerRose
        "MEDIUM" -> ManualAmber
        else -> AutoEmerald
    }
    Surface(
        color = accent.copy(alpha = 0.1f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        if (alert.resolved) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = if (alert.resolved) AutoEmerald else accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        "নোটিফিকেশন • $timeLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                RiskBadge(alert.severity)
            }
            Text(alert.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (alert.sourceText.isNotBlank()) {
                Text(
                    alert.sourceText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!alert.resolved) {
                    OutlinedButton(
                        onClick = onResolve,
                        modifier = Modifier.testTag("resolve_alert_${alert.id}"),
                    ) {
                        Text("সমাধান হয়েছে হিসেবে চিহ্নিত করুন")
                    }
                } else {
                    Text(
                        "সমাধান হয়েছে",
                        style = MaterialTheme.typography.labelMedium,
                        color = AutoEmerald,
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_alert_${alert.id}"),
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "এই নোটিফিকেশনটি মুছুন",
                        tint = DangerRose,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
