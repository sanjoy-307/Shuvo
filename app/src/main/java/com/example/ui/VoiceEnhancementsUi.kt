package com.example.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.ClipboardAnalysis
import com.example.core.UndoRecord
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.ManualAmber

/**
 * #12 Live Audio Waveform driven directly by actual SpeechRecognizer RMS level.
 * Respects #16 Low-Battery mode by disabling animated transitions when reduceAnimations = true.
 */
@Composable
fun LiveAudioWaveformBar(
    rmsLevel: Float,
    isListening: Boolean,
    reduceAnimations: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val barWeights = listOf(0.42f, 0.72f, 1.0f, 0.85f, 0.96f, 0.68f, 0.48f, 0.78f, 0.92f, 0.60f, 0.40f)
    val clamped = rmsLevel.coerceIn(0f, 1f)
    Row(
        modifier = modifier
            .height(28.dp)
            .testTag("live_audio_waveform"),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        barWeights.forEachIndexed { idx, weight ->
            val targetRatio = if (isListening) (0.20f + clamped * weight * 0.80f).coerceIn(0.18f, 1f) else 0.16f
            val ratio = if (reduceAnimations) {
                targetRatio
            } else {
                val animated by animateFloatAsState(
                    targetValue = targetRatio,
                    animationSpec = tween(durationMillis = 90 + (idx % 3) * 25),
                    label = "wave_$idx",
                )
                animated
            }
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height((26f * ratio).dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (isListening) AutoEmerald else ElectricTeal.copy(alpha = 0.45f)),
            )
        }
    }
}

/**
 * #13 Compact first-run Bangla Voice Tutorial card — dismissible and unobtrusive.
 */
@Composable
fun BanglaVoiceTutorialCard(
    onTrySample: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .testTag("voice_tutorial_card"),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("সহজ শুরু — ৩টি উদাহরণ চেষ্টা করুন", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("dismiss_tutorial_button")) {
                    Icon(Icons.Rounded.Close, contentDescription = "টিউটোরিয়াল বন্ধ করুন", modifier = Modifier.size(18.dp))
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(
                    listOf(
                        "আজ বাংলা কত তারিখ?",
                        "focus timer 25 মিনিট করো",
                        "1000 টাকার 20% ছাড় কত?",
                    )
                ) { sample ->
                    FilterChip(
                        selected = false,
                        onClick = { onTrySample(sample); onDismiss() },
                        label = { Text(sample) },
                    )
                }
            }
        }
    }
}

/**
 * #29 Active Focus Timer (Pomodoro) compact live banner.
 */
@Composable
fun FocusTimerBanner(
    remainingSeconds: Int,
    totalSeconds: Int,
    isRunning: Boolean,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
) {
    val mins = remainingSeconds / 60
    val secs = remainingSeconds % 60
    val display = "%02d:%02d".format(mins, secs)
    Surface(
        color = ElectricTeal.copy(alpha = 0.16f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ElectricTeal.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .testTag("focus_timer_banner"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Timer, contentDescription = null, tint = ElectricTeal)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("ফোকাস টাইমার", style = MaterialTheme.typography.labelMedium, color = ElectricTeal)
                Text("$display / ${totalSeconds / 60} মি.", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onTogglePause, modifier = Modifier.testTag("focus_timer_pause_button")) {
                Icon(if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Pause/Resume timer")
            }
            IconButton(onClick = onStop, modifier = Modifier.testTag("focus_timer_stop_button")) {
                Icon(Icons.Rounded.Stop, contentDescription = "Stop timer", tint = DangerRose)
            }
        }
    }
}

/**
 * #21 Smart Failure Suggestion chips ("আপনি কি এটা বোঝাতে চেয়েছেন?").
 */
@Composable
fun SmartSuggestionsRow(
    suggestions: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (suggestions.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("smart_suggestions_row")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("আপনি কি এটা বোঝাতে চেয়েছেন?", style = MaterialTheme.typography.labelLarge, color = ManualAmber)
            TextButton(onClick = onDismiss) { Text("লুকান") }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(suggestions) { item ->
                FilterChip(selected = false, onClick = { onPick(item) }, label = { Text(item) })
            }
        }
    }
}

/**
 * #24 Safe high-contrast large-target Driving Mode panel shown ONLY when Driving Mode is enabled.
 */
@Composable
fun DrivingModePanel(
    isListening: Boolean,
    onMicToggle: () -> Unit,
    onTriggerSos: () -> Unit,
    onExitDriving: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(2.dp, AutoEmerald, RoundedCornerShape(24.dp))
            .testTag("driving_mode_panel"),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = AutoEmerald)
                Spacer(Modifier.width(8.dp))
                Text("ড্রাইভিং সেফ মোড", style = MaterialTheme.typography.titleLarge, color = AutoEmerald, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onExitDriving) { Text("বন্ধ") }
            }
            Button(
                onClick = onMicToggle,
                colors = ButtonDefaults.buttonColors(containerColor = if (isListening) ManualAmber else AutoEmerald),
                modifier = Modifier.fillMaxWidth().height(64.dp),
            ) {
                Icon(if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (isListening) "শুনছি... থামতে ট্যাপ করুন" else "হ্যান্ডস-ফ্রি কথা বলুন", style = MaterialTheme.typography.titleMedium)
            }
            Button(
                onClick = onTriggerSos,
                colors = ButtonDefaults.buttonColors(containerColor = DangerRose),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Icon(Icons.Rounded.Warning, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("জরুরি SOS", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/**
 * #22 Clipboard Safe Inspector Preview Card.
 */
@Composable
fun ClipboardAnalysisCard(
    analysis: ClipboardAnalysis,
    onDismiss: () -> Unit,
    onSaveAsNote: (String) -> Unit,
) {
    Surface(
        color = if (analysis.hadSensitiveSecrets || analysis.scamResult.severity == "HIGH")
            DangerRose.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().testTag("clipboard_analysis_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("ক্লিপবোর্ড নিরাপদ বিশ্লেষণ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = onDismiss) { Text("বন্ধ") }
            }
            Text(analysis.suggestedActionBn, style = MaterialTheme.typography.bodyMedium)
            Text(
                analysis.previewSafeText.take(240),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!analysis.hadSensitiveSecrets) {
                OutlinedButton(onClick = { onSaveAsNote(analysis.previewSafeText) }) {
                    Text("নোট হিসেবে সংরক্ষণ করুন")
                }
            }
        }
    }
}

/**
 * #11 Compact expandable recent reversible local actions Undo list.
 */
@Composable
fun UndoHistoryListCard(
    records: List<UndoRecord>,
    onUndoRecord: (String) -> Unit,
) {
    if (records.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().testTag("undo_history_card"),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("সাম্প্রতিক Undo তালিকা (${records.size})", style = MaterialTheme.typography.labelLarge, color = ElectricTeal)
            records.forEach { rec ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(rec.labelBn, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onUndoRecord(rec.id) }) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Undo")
                    }
                }
            }
        }
    }
}
