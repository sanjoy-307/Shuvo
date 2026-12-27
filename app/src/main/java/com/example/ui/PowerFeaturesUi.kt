package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NavigateNext
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.InsightsEngine
import com.example.core.ParsedReceipt
import com.example.core.PronunciationCoach
import com.example.core.PronunciationResult
import com.example.core.ReceiptSmsParser
import com.example.core.RoutinePlanner
import com.example.core.RoutineSlot
import com.example.data.AssistantReminder
import com.example.data.CommandLog
import com.example.data.ExpenseEntry
import com.example.data.ShortcutRoutine
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ManualAmber

enum class StepStatus { PENDING, ACTIVE, DONE, FAILED }

data class MultiStepProgressItem(
    val title: String,
    val status: StepStatus,
)

/**
 * Idea #4: Live multi-step execution progress timeline with checkmarks.
 */
@Composable
fun LiveMultiStepTimelineCard(
    steps: List<MultiStepProgressItem>,
    modifier: Modifier = Modifier,
) {
    if (steps.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .testTag("multistep_timeline_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "মাল্টি-স্টেপ কাজের অগ্রগতি",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            steps.forEachIndexed { index, item ->
                val dotColor by animateColorAsState(
                    when (item.status) {
                        StepStatus.DONE -> AutoEmerald
                        StepStatus.ACTIVE -> ElectricTeal
                        StepStatus.FAILED -> DangerRose
                        StepStatus.PENDING -> MaterialTheme.colorScheme.outline
                    },
                    label = "step_dot_$index",
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(dotColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (item.status) {
                            StepStatus.DONE -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Done", tint = AutoEmerald, modifier = Modifier.size(16.dp))
                            StepStatus.ACTIVE -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ElectricTeal)
                            StepStatus.FAILED -> Icon(Icons.Rounded.ErrorOutline, contentDescription = "Failed", tint = DangerRose, modifier = Modifier.size(16.dp))
                            StepStatus.PENDING -> Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "${index + 1}. ${item.title}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (item.status == StepStatus.PENDING) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (item.status == StepStatus.ACTIVE) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/**
 * Idea #2: bKash / Nagad / Rocket / Bank SMS receipt parser (zero READ_SMS permission).
 */
@Composable
fun ReceiptSmsParserCard(
    initialSharedText: String,
    onClearSharedText: () -> Unit,
    onAddParsedExpense: (ParsedReceipt) -> Unit,
) {
    var smsText by remember(initialSharedText) { mutableStateOf(initialSharedText) }
    val parsed = remember(smsText) { if (smsText.length >= 6) ReceiptSmsParser.parse(smsText) else null }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.ReceiptLong, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("বিকাশ / নগদ / রকেট SMS রিসিট পার্সার", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                "SMS পেস্ট করুন অথবা অন্য অ্যাপ থেকে Shuvo AI-তে শেয়ার করুন — কোনো SMS পারমিশন ছাড়াই হিসাব বের হবে।",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = smsText,
                onValueChange = { smsText = it },
                label = { Text("উদা: Tk 500.00 paid to GP. TrxID 9AB12CD34E") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().testTag("sms_receipt_input"),
            )
            if (parsed != null) {
                val badgeColor = if (parsed.entryType == "INCOME") AutoEmerald else ManualAmber
                Surface(
                    color = badgeColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${parsed.title} • ৳${parsed.amount.toInt()}",
                            style = MaterialTheme.typography.titleMedium,
                            color = badgeColor,
                        )
                        Text(
                            "${parsed.entryType} • খাত: ${parsed.category}" + if (parsed.trxId.isNotBlank()) " • TrxID: ${parsed.trxId}" else "",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onAddParsedExpense(parsed)
                            smsText = ""
                            onClearSharedText()
                        },
                        modifier = Modifier.testTag("sms_receipt_add_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("বাজেটে যোগ করুন")
                    }
                    TextButton(onClick = { smsText = ""; onClearSharedText() }) {
                        Text("মুছুন")
                    }
                }
            }
        }
    }
}

/**
 * Idea #3: Morning/Evening Prayer, Study & Routine Planner with nightly progress report.
 */
@Composable
fun DailyRoutinePlannerCard(
    reminders: List<AssistantReminder>,
    onAddSlotReminder: (RoutineSlot) -> Unit,
    onAddAllDailyRoutine: () -> Unit,
) {
    val report = remember(reminders) { RoutinePlanner.buildNightlyProgressReport(reminders) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("দৈনিক নামাজ, পড়াশোনা ও রুটিন প্ল্যানার", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            LinearProgressIndicator(
                progress = { report.percent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50)),
                color = AutoEmerald,
                trackColor = MaterialTheme.colorScheme.surface,
            )
            Text(report.summaryBn, style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onAddAllDailyRoutine,
                modifier = Modifier.testTag("routine_add_all_button"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("আজকের সব রুটিন রিমাইন্ডারে যোগ করুন")
            }
            RoutinePlanner.defaultDailySlots.forEach { slot ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(slot.titleBn, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${slot.timeText} • ${slot.tipBn}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { onAddSlotReminder(slot) }) {
                        Text("যোগ")
                    }
                }
            }
        }
    }
}

/**
 * Idea #9: Daily voice-guided Bangla-English pronunciation practice & scoring bar.
 */
@Composable
fun PronunciationPracticeCard(
    bestScore: Int,
    completedCount: Int,
    lastResult: PronunciationResult?,
    onSpeakPhrase: (String) -> Unit,
    onPracticeWithVoice: (String) -> Unit,
) {
    var phraseIndex by remember { mutableIntStateOf(0) }
    val phrase = PronunciationCoach.dailyDeck[phraseIndex % PronunciationCoach.dailyDeck.size]

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("উচ্চারণ অনুশীলন (দৈনিক)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text("সেরা: $bestScore% • সম্পন্ন: $completedCount", style = MaterialTheme.typography.labelMedium, color = AutoEmerald)
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(phrase.english, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("উচ্চারণ: ${phrase.phoneticBn}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text("অর্থ: ${phrase.meaningBn}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onSpeakPhrase(phrase.english) },
                    modifier = Modifier.weight(1f).testTag("practice_listen_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("শুনুন")
                }
                Button(
                    onClick = { onPracticeWithVoice(phrase.english) },
                    modifier = Modifier.weight(1f).testTag("practice_speak_button"),
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("বলে যাচাই")
                }
                OutlinedButton(
                    onClick = { phraseIndex = (phraseIndex + 1) % PronunciationCoach.dailyDeck.size },
                    modifier = Modifier.testTag("practice_next_button"),
                ) {
                    Icon(Icons.Rounded.NavigateNext, contentDescription = "Next phrase")
                }
            }
            lastResult?.let { res ->
                val barColor = when {
                    res.score >= 80 -> AutoEmerald
                    res.score >= 50 -> ManualAmber
                    else -> DangerRose
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("স্কোর: ${res.score}%", style = MaterialTheme.typography.labelLarge, color = barColor)
                        Text("আপনি বললেন: “${res.spoken.take(30)}”", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator(
                        progress = { res.score / 100f },
                        modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)),
                        color = barColor,
                        trackColor = MaterialTheme.colorScheme.surface,
                    )
                    Text(res.feedbackBn, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/**
 * Idea #10: Smart weekly insights & spending forecast bar chart drawn with Compose Canvas.
 */
@Composable
fun InsightsChartCard(
    expenses: List<ExpenseEntry>,
    logs: List<CommandLog>,
    shortcuts: List<ShortcutRoutine>,
    modifier: Modifier = Modifier,
) {
    val snapshot = remember(expenses, logs, shortcuts) {
        InsightsEngine.build(expenses, logs, shortcuts)
    }
    val barPalette = listOf(ElectricTeal, LuminousCyan, AutoEmerald, ManualAmber, DangerRose)

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
            .testTag("insights_chart_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoGraph, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("সাপ্তাহিক ইনসাইট ও খরচ পূর্বাভাস", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(snapshot.recommendationBn, style = MaterialTheme.typography.bodyMedium)

            if (snapshot.totalExpense > 0.0 || snapshot.totalIncome > 0.0) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniStatBox("নিট ব্যালেন্স", "৳${snapshot.netBalance.toInt()}", if (snapshot.netBalance >= 0) AutoEmerald else DangerRose, Modifier.weight(1f))
                    MiniStatBox("৩০ দিনের পূর্বাভাস", "৳${snapshot.projectedMonthlyExpense.toInt()}", ManualAmber, Modifier.weight(1f))
                }
            }

            if (snapshot.categorySlices.isNotEmpty()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                        .padding(12.dp)
                ) {
                    val count = snapshot.categorySlices.size
                    val gap = 16.dp.toPx()
                    val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(18f)
                    snapshot.categorySlices.forEachIndexed { idx, slice ->
                        val barH = (size.height * slice.ratio).coerceAtLeast(8f)
                        val x = idx * (barWidth + gap)
                        val y = size.height - barH
                        drawRoundRect(
                            color = barPalette[idx % barPalette.size],
                            topLeft = Offset(x, y),
                            size = Size(barWidth, barH),
                            cornerRadius = CornerRadius(10f, 10f),
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    snapshot.categorySlices.forEachIndexed { idx, slice ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Text(slice.category.take(8), style = MaterialTheme.typography.labelSmall, color = barPalette[idx % barPalette.size], maxLines = 1)
                            Text("৳${slice.amount.toInt()}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }

            if (snapshot.topIntents.isNotEmpty()) {
                Text("সবচেয়ে ব্যবহৃত কমান্ড:", style = MaterialTheme.typography.labelLarge)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    snapshot.topIntents.forEach { (intent, count) ->
                        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(50)) {
                            Text(
                                "${intent.replace('_', ' ')} ($count)",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniStatBox(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(color = color.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}
