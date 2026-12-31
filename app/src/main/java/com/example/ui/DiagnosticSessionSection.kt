package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.DiagnosticSessionCommandRecord
import com.example.core.PhysicalDiagnosticScenarioCatalog
import com.example.core.VoiceFailureClass
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.ManualAmber

/**
 * Guided Physical-Device Diagnostic Session controls, scenario chips, and recorded
 * COMMAND #N cards with canonical 9-stage trace (WAKE -> TTS).
 */
@Composable
fun DiagnosticSessionSection(
    sessionActive: Boolean,
    selectedScenarioId: String,
    sessionRecords: List<DiagnosticSessionCommandRecord>,
    onToggleSession: () -> Unit,
    onClearSession: () -> Unit,
    onSelectScenario: (String?) -> Unit,
    onCopySessionReport: () -> Unit,
    onShareSessionReport: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FiberManualRecord,
                        contentDescription = null,
                        tint = if (sessionActive) MaterialTheme.colorScheme.error else ManualAmber,
                    )
                    Text(
                        text = if (sessionActive) {
                            "RECORDING — ${sessionRecords.size} কমান্ড"
                        } else {
                            "IDLE — NOT VERIFIED"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (sessionActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "নিরাপত্তা গেট সক্রিয়",
                    style = MaterialTheme.typography.labelSmall,
                    color = AutoEmerald,
                )
            }

            Button(
                onClick = onToggleSession,
                colors = if (sessionActive) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("diag_session_toggle_btn"),
            ) {
                Icon(
                    imageVector = if (sessionActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                )
                Text(
                    text = if (sessionActive) " সেশন বন্ধ করুন" else " ডায়াগনস্টিক সেশন শুরু করুন",
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCopySessionReport,
                    modifier = Modifier.weight(1f).testTag("diag_session_copy_btn"),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                    Text(" কপি", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onShareSessionReport,
                    modifier = Modifier.weight(1f).testTag("diag_session_share_btn"),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null)
                    Text(" শেয়ার", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onClearSession,
                    modifier = Modifier.testTag("diag_session_clear_btn"),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "সেশন মুছুন")
                }
            }

            Text(
                text = "গাইডেড টেস্ট (যেকোনো একটি বেছে নিয়ে বলুন):",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PhysicalDiagnosticScenarioCatalog.scenarios.forEach { scenario ->
                    val selected = selectedScenarioId == scenario.id
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectScenario(if (selected) null else scenario.id) },
                        label = {
                            Text(
                                text = "${scenario.group}: ${scenario.prompt}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("diag_scenario_${scenario.id}"),
                    )
                }
            }

            if (sessionRecords.isEmpty()) {
                Text(
                    text = if (sessionActive) {
                        "এখন ভয়েস কমান্ড বলুন — প্রতিটি কমান্ড স্বয়ংক্রিয়ভাবে COMMAND #1, #2... হিসেবে যুক্ত হবে।"
                    } else {
                        "কোনো ফিজিক্যাল কমান্ড রেকর্ড হয়নি — UNMEASURED / NOT VERIFIED।"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                sessionRecords.asReversed().take(10).forEach { rec ->
                    SessionCommandRecordCard(rec = rec)
                }
            }
        }
    }
}

@Composable
private fun SessionCommandRecordCard(rec: DiagnosticSessionCommandRecord) {
    var expanded by remember(rec.commandNumber) { mutableStateOf(rec.failureClass != VoiceFailureClass.NONE) }
    val hasFailure = rec.failureClass != VoiceFailureClass.NONE
    val badgeColor = when {
        hasFailure -> MaterialTheme.colorScheme.error
        rec.aiMustBeNoDefect -> ManualAmber
        else -> AutoEmerald
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diag_record_${rec.commandNumber}"),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "COMMAND #${rec.commandNumber} • ${rec.failureClass.code} • ${rec.slowestStageLabel}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = badgeColor,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "সংকুচিত করুন" else "বিস্তারিত দেখুন",
                    )
                }
            }

            SessionLine("User Speech", rec.userSpeechRaw.ifBlank { "UNMEASURED" })
            SessionLine("Wake / Mic / STT", "${rec.wakeStatus} / ${rec.micStatus} / ${rec.sttStatus}")
            SessionLine("Intent / Fn / Target", "${rec.intent} / ${rec.functionName} / ${rec.target}")
            SessionLine("Action / Result / TTS", "${rec.actionStatus} / ${rec.resultStatus} / ${rec.ttsStatus}")
            SessionLine(
                "AI USED",
                "${if (rec.aiUsed) "YES" else "NO"} (${rec.aiReason})" +
                    if (rec.aiMustBeNoDefect) " [DEFECT:L]" else "",
            )
            if (rec.wakeCutOffSuspected) {
                Text(
                    text = "সতর্কতা (D): Wake-এর পর মূল শব্দ কেটে গেছে বলে মনে হচ্ছে ('${rec.trailingCommandAfterWake}')",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (rec.oemBlockReason.isNotBlank()) {
                Text(
                    text = "OEM/OS Reason: ${rec.oemBlockReason}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = ManualAmber,
                )
            }
            if (hasFailure) {
                Text(
                    text = "ত্রুটি [${rec.failureClass.code}]: ${rec.failureClass.labelBn}" +
                        if (rec.failureNote.isNotBlank()) " (${rec.failureNote})" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "মনোটোনিক টাইমিং (মাপা না হলে UNMEASURED):",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = rec.timings.formatLines(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (rec.stages.isNotEmpty()) {
                        Text(
                            text = "৯-ধাপ ট্রেস (WAKE → TTS):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        rec.stages.forEach { stage ->
                            Text(
                                text = stage.formatLine(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.36f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.64f),
        )
    }
}
