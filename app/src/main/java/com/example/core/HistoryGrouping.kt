package com.example.core

import com.example.data.CommandLog
import com.example.data.SecurityAlert
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class HistoryFolderFilter(val labelBn: String) {
    ALL("সব"),
    VOICE("ভয়েস"),
    TYPED("টাইপ"),
    NOTIFICATIONS("পুরোনো নোটিফিকেশন"),
}

sealed interface HistoryDisplayItem {
    val key: String
    val timestampMs: Long

    data class CommandEntry(val log: CommandLog) : HistoryDisplayItem {
        override val key: String = "cmd_${log.id}"
        override val timestampMs: Long = log.timestampMs.takeIf { it > 0L }
            ?: log.createdAt?.toDate()?.time
            ?: 0L
    }

    data class AlertEntry(val alert: SecurityAlert) : HistoryDisplayItem {
        override val key: String = "alert_${alert.id}"
        override val timestampMs: Long = alert.timestampMs.takeIf { it > 0L }
            ?: alert.createdAt?.toDate()?.time
            ?: 0L
    }
}

data class HistoryDateGroup(
    val dateLabelBn: String,
    val items: List<HistoryDisplayItem>,
)

object HistoryOrganizer {

    fun filterItems(
        logs: List<CommandLog>,
        alerts: List<SecurityAlert>,
        folder: HistoryFolderFilter,
        query: String = "",
    ): List<HistoryDisplayItem> {
        val q = query.trim().lowercase(Locale.ROOT)
        val raw: List<HistoryDisplayItem> = when (folder) {
            HistoryFolderFilter.VOICE -> logs
                .filter { it.inputSource.equals("VOICE", ignoreCase = true) }
                .map { HistoryDisplayItem.CommandEntry(it) }
            HistoryFolderFilter.TYPED -> logs
                .filter { !it.inputSource.equals("VOICE", ignoreCase = true) }
                .map { HistoryDisplayItem.CommandEntry(it) }
            HistoryFolderFilter.NOTIFICATIONS -> alerts
                .map { HistoryDisplayItem.AlertEntry(it) }
            HistoryFolderFilter.ALL -> {
                (logs.map { HistoryDisplayItem.CommandEntry(it) } +
                    alerts.map { HistoryDisplayItem.AlertEntry(it) })
                    .sortedByDescending { it.timestampMs }
            }
        }
        val ordered = raw.sortedByDescending { it.timestampMs }
        if (q.isBlank()) return ordered
        return ordered.filter { item ->
            when (item) {
                is HistoryDisplayItem.CommandEntry -> {
                    item.log.rawCommand.lowercase(Locale.ROOT).contains(q) ||
                        item.log.responseText.lowercase(Locale.ROOT).contains(q) ||
                        item.log.aiSummary.lowercase(Locale.ROOT).contains(q) ||
                        item.log.status.lowercase(Locale.ROOT).contains(q)
                }
                is HistoryDisplayItem.AlertEntry -> {
                    item.alert.summary.lowercase(Locale.ROOT).contains(q) ||
                        item.alert.sourceText.lowercase(Locale.ROOT).contains(q) ||
                        item.alert.alertType.lowercase(Locale.ROOT).contains(q)
                }
            }
        }
    }

    fun groupByDate(
        items: List<HistoryDisplayItem>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<HistoryDateGroup> {
        if (items.isEmpty()) return emptyList()
        val ordered = items.sortedByDescending { it.timestampMs }
        val grouped = linkedMapOf<String, MutableList<HistoryDisplayItem>>()
        for (item in ordered) {
            val label = formatDateLabelBn(item.timestampMs, nowMs)
            grouped.getOrPut(label) { mutableListOf() }.add(item)
        }
        return grouped.map { (label, list) -> HistoryDateGroup(label, list) }
    }

    fun formatDateLabelBn(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return "আগের রেকর্ড"
        val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
        val calItem = Calendar.getInstance().apply { timeInMillis = timestampMs }
        if (isSameDay(calNow, calItem)) return "আজ"
        val calYesterday = (calNow.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        if (isSameDay(calYesterday, calItem)) return "গতকাল"
        val fmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        return fmt.format(Date(timestampMs))
    }

    fun formatTimeLabel(timestampMs: Long): String {
        if (timestampMs <= 0L) return "--:--"
        val fmt = SimpleDateFormat("hh:mm a", Locale.getDefault())
        return fmt.format(Date(timestampMs))
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}
