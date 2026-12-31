package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.DeviceLifecycleProbeSnapshot
import com.example.core.DiagnosticSessionCommandRecord
import com.example.core.HandsFreeDiagnosticTelemetry
import com.example.core.HandsFreeWakeSnapshot
import com.example.core.LastCommandDiagnosticRecord
import com.example.core.TtsVoiceInventorySummary
import com.example.core.VoiceDiagnosticsReportBuilder
import com.example.core.VoiceStopwatchSnapshot
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.ManualAmber
import java.util.Locale

/**
 * On-device Physical Voice Verification & Latency Diagnostic Harness.
 * Exposes REAL Android hardware telemetry (zero mocked numbers) so physical testing
 * across Mic/STT, Hey Shuvo soak, screen-off/Doze, Bluetooth, Female TTS, and AI
 * can be executed, measured, and shared directly from the user's phone.
 */
@Composable
fun VoiceDiagnosticsCard(
    probe: DeviceLifecycleProbeSnapshot,
    stopwatch: VoiceStopwatchSnapshot,
    wakeSnapshot: HandsFreeWakeSnapshot,
    wakeTelemetry: HandsFreeDiagnosticTelemetry,
    ttsInventory: TtsVoiceInventorySummary,
    lastDiagnosticLine: String,
    lastCommandDiagnostic: LastCommandDiagnosticRecord? = null,
    sessionActive: Boolean = false,
    selectedScenarioId: String = "",
    sessionRecords: List<DiagnosticSessionCommandRecord> = emptyList(),
    sessionReportText: String = "",
    onToggleSession: () -> Unit = {},
    onClearSession: () -> Unit = {},
    onSelectScenario: (String?) -> Unit = {},
    onRunMicSttProbe: () -> Unit,
    onRunFemaleTtsProbe: () -> Unit,
    onRescanTtsVoices: () -> Unit,
    onRefreshProbe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val fmt = VoiceStopwatchSnapshot::formatMs

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("voice_diagnostics_harness_card"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "VOICE DIAGNOSTICS",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                OutlinedButton(
                    onClick = onRefreshProbe,
                    modifier = Modifier.testTag("diag_refresh_btn"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "রিফ্রেশ")
                }
            }

            Text(
                "ফিজিক্যাল ডিভাইস ডায়াগনস্টিক মোড: প্রতিটি মান এই ফোনের আসল হার্ডওয়্যার ও মনোটোনিক ক্লক থেকে নেওয়া; যা মাপা হয়নি তা UNMEASURED / NOT VERIFIED।",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // 0. Guided Physical Diagnostic Session Recorder (#2-#18)
            DiagnosticSessionSection(
                sessionActive = sessionActive,
                selectedScenarioId = selectedScenarioId,
                sessionRecords = sessionRecords,
                onToggleSession = onToggleSession,
                onClearSession = onClearSession,
                onSelectScenario = onSelectScenario,
                onCopySessionReport = {
                    val text = sessionReportText.ifBlank {
                        VoiceDiagnosticsReportBuilder.buildPlainTextReport(
                            probe = probe,
                            stopwatch = stopwatch,
                            wakeSnapshot = wakeSnapshot,
                            wakeTelemetry = wakeTelemetry,
                            ttsInventory = ttsInventory,
                            lastDiagnosticLine = lastDiagnosticLine,
                            lastCommandDiagnostic = lastCommandDiagnostic,
                        )
                    }
                    copyReportToClipboard(context, text)
                },
                onShareSessionReport = {
                    val text = sessionReportText.ifBlank {
                        VoiceDiagnosticsReportBuilder.buildPlainTextReport(
                            probe = probe,
                            stopwatch = stopwatch,
                            wakeSnapshot = wakeSnapshot,
                            wakeTelemetry = wakeTelemetry,
                            ttsInventory = ttsInventory,
                            lastDiagnosticLine = lastDiagnosticLine,
                            lastCommandDiagnostic = lastCommandDiagnostic,
                        )
                    }
                    shareReport(context, text)
                },
            )

            // 1. Live Pipeline Stopwatch
            DiagnosticSubBlock("পাইপলাইন স্টপওয়াচ (Speech End → TTS Start)") {
                DiagRow("Start → ReadyForSpeech", fmt(stopwatch.startToReadyMs))
                DiagRow("Ready → SpeechStart", fmt(stopwatch.readyToSpeechMs))
                DiagRow("Speech End → STT Final", fmt(stopwatch.eosToFinalMs))
                DiagRow("Parse/Intent • Action", "${fmt(stopwatch.parseMs)} • ${fmt(stopwatch.actionMs)}")
                DiagRow("Command Total (${stopwatch.lastCommandPath})", fmt(stopwatch.totalCommandMs))
                DiagRow("TTS Enqueue → onStart", fmt(stopwatch.ttsEnqueueToStartMs))
                DiagRow("Speech End → TTS Start", fmt(stopwatch.eosToTtsStartMs))
                if (stopwatch.lastSttOutcome.isNotBlank()) {
                    DiagRow("সর্বশেষ STT", "${stopwatch.lastSttLocale} • ${stopwatch.lastSttOutcome}")
                }
                if (stopwatch.lastAiDiagnostic.isNotBlank()) {
                    DiagRow("সর্বশেষ AI", "${stopwatch.lastAiModelUsed.ifBlank { "—" }} • ${stopwatch.lastAiDiagnostic}")
                }
            }

            // 1b. 15-Stage Millisecond Real Voice Trace
            val chain = stopwatch.chainTiming
            DiagnosticSubBlock("১৫-ধাপ ভয়েস ট্রেস (আসল ms মান)") {
                DiagRow("WAKE→MIC • MIC→AUDIO", "${fmt(chain.wakeToMicStartMs)} • ${fmt(chain.micStartToFirstAudioMs)}")
                DiagRow("MIC→STT_READY • READY→PARTIAL", "${fmt(chain.micStartToSttReadyMs)} • ${fmt(chain.sttReadyToPartialMs)}")
                DiagRow("PARTIAL→FINAL • FINAL→INTENT", "${fmt(chain.firstPartialToFinalMs)} • ${fmt(chain.finalToIntentMs)}")
                DiagRow("INTENT→TARGET • SECURITY", "${fmt(chain.intentToTargetMs)} • ${fmt(chain.targetToSecurityMs)}")
                DiagRow("SEC→ACT_START • ACT_DONE", "${fmt(chain.securityToActionStartMs)} • ${fmt(chain.actionStartToDoneMs)}")
                DiagRow("ACT→VERIFY • TTS_START", "${fmt(chain.actionToVerifyMs)} • ${fmt(chain.verifyToTtsStartMs)}")
                DiagRow("TTS_START→DONE • END-TO-END", "${fmt(chain.ttsStartToDoneMs)} • ${fmt(chain.totalEndToEndMs)}")
                DiagRow("FINAL→ACTION_START (≤100ms)", fmt(chain.finalToActionStartMs))
            }

            // 1c. Per-Command Diagnostic Chain (#18)
            if (lastCommandDiagnostic != null) {
                DiagnosticSubBlock("সর্বশেষ কমান্ড চেইন (Wake → TTS)") {
                    DiagRow("Wake ডিটেক্টর", lastCommandDiagnostic.wakeDetectorType)
                    DiagRow(
                        "Wake সময় • প্রি-রোল • হ্যান্ডঅফ",
                        "${fmt(lastCommandDiagnostic.wakeDetectedAtMs)} • ${fmt(lastCommandDiagnostic.wakePreRollMs)} • ${fmt(lastCommandDiagnostic.wakeHandoffMs)}",
                    )
                    DiagRow("প্রি-রোল মোড", lastCommandDiagnostic.preRollDeliveryMode)
                    DiagRow(
                        "মাইক অবস্থা (মালিক ← পূর্ব)",
                        "${lastCommandDiagnostic.micState} (${lastCommandDiagnostic.micCurrentOwner} ← ${lastCommandDiagnostic.micPreviousOwner})",
                    )
                    DiagRow("শেষ ট্রানজিশন", lastCommandDiagnostic.micLastTransition)
                    DiagRow(
                        "STT (Ready • Partial • Final)",
                        "${fmt(lastCommandDiagnostic.sttReadyMs)} • ${fmt(lastCommandDiagnostic.sttFirstPartialMs)} • ${fmt(lastCommandDiagnostic.sttFinalMs)}",
                    )
                    DiagRow("STT এরর • লোকেল", "${lastCommandDiagnostic.sttError} • ${lastCommandDiagnostic.sttLocale.ifBlank { "UNMEASURED" }}")
                    DiagRow("Intent • Target", "${lastCommandDiagnostic.detectedIntent} • ${lastCommandDiagnostic.resolvedTarget}")
                    DiagRow("Action ফাংশন • মেথড", "${lastCommandDiagnostic.actionFunction} • ${lastCommandDiagnostic.actionMethod}")
                    DiagRow(
                        "Action Start • Done • Ok",
                        "${fmt(lastCommandDiagnostic.actionStartMs)} • ${fmt(lastCommandDiagnostic.actionDoneMs)} • ${lastCommandDiagnostic.actionOk ?: "UNMEASURED"}",
                    )
                    DiagRow(
                        "AI ব্যবহৃত • কারণ • ms",
                        "${lastCommandDiagnostic.aiUsed} • ${lastCommandDiagnostic.aiReason} • ${fmt(lastCommandDiagnostic.aiLatencyMs)}",
                    )
                    DiagRow(
                        "TTS (Start • Done • Status)",
                        "${fmt(lastCommandDiagnostic.ttsStartMs)} • ${fmt(lastCommandDiagnostic.ttsDoneMs)} • ${lastCommandDiagnostic.ttsStatus}",
                    )
                }
            }

            // 2. Hands-Free Standby Soak Telemetry
            DiagnosticSubBlock("Hands-Free Standby সোক টেলিমেট্রি") {
                DiagRow("অবস্থা • আপটাইম", "${wakeSnapshot.state.name} • ${wakeTelemetry.formattedUptime()}")
                DiagRow("ডিটেক্টর (সৎ স্ট্যাটাস)", wakeTelemetry.wakeDetectorType)
                DiagRow("প্রি-রোল • ড্রপড", "${wakeTelemetry.lastPreRollMs}ms • ${wakeTelemetry.lastPreRollDroppedSamples} (${wakeTelemetry.lastPreRollDeliveryMode})")
                DiagRow("মাইক সোর্স • সুইচ", "${wakeTelemetry.activeMicSource} • ${wakeTelemetry.micSourceSwitchCount}")
                DiagRow("লাইভ VAD RMS • WakeLock", "${"%.1f".format(Locale.US, wakeTelemetry.lastVadRms)} • ${if (wakeTelemetry.wakeLockHeld) "HELD" else "OFF"}")
                DiagRow("ফ্রেম • অল-জিরো • এরর", "${wakeTelemetry.totalFramesProcessed} • ${wakeTelemetry.allZeroFrameCount} • ${wakeTelemetry.readErrorCount}")
                DiagRow("ওয়েক • নিশ্চিত • রিজেক্ট", "${wakeSnapshot.wakeHandOffCount} • ${wakeSnapshot.wakePhraseConfirmedCount} • ${wakeSnapshot.falseWakeRejectedCount}")
                DiagRow("টাইমআউট • OS রিস্টার্ট", "${wakeTelemetry.handoffTimeoutCount} • ${wakeTelemetry.serviceRestartCount} (${wakeTelemetry.lastStartSource})")
                if (wakeTelemetry.lastStopReasonDetail.isNotBlank()) {
                    DiagRow("শেষ বন্ধের কারণ", wakeTelemetry.lastStopReasonDetail)
                }
            }

            // 3. Female TTS Voice Inventory
            DiagnosticSubBlock("নারী TTS ভয়েস প্যাক অডিট") {
                DiagRow("TTS রেডি • মোট ভয়েস", "${if (ttsInventory.ttsReady) "YES" else "NO"} • ${ttsInventory.totalVoices} (বাংলা: ${ttsInventory.banglaVoices})")
                DiagRow("লোকাল নারী • নেটওয়ার্ক নারী", "${ttsInventory.localFemaleVoices} • ${ttsInventory.networkFemaleVoices}")
                DiagRow(
                    "লকড ভয়েস",
                    ttsInventory.selectedVoiceName.ifBlank { "পাওয়া যায়নি" } +
                        (ttsInventory.selectedVoiceIsLocal?.let { if (it) " (Local)" else " (Network)" } ?: ""),
                )
                if (ttsInventory.blockedReasonBn.isNotBlank()) {
                    Text(
                        ttsInventory.blockedReasonBn,
                        style = MaterialTheme.typography.labelSmall,
                        color = ManualAmber,
                    )
                }
            }

            // 4. Lifecycle / Doze / Battery / Bluetooth
            DiagnosticSubBlock("Android লাইফসাইকেল, Doze ও Bluetooth") {
                DiagRow("ডিভাইস • ব্যাটারি", "${probe.manufacturer} ${probe.model} (API ${probe.sdkInt}) • ${if (probe.batteryPercent >= 0) "${probe.batteryPercent}%" else "—"}")
                DiagRow("স্ক্রিন • লক • Doze • সেভার", "On=${probe.isInteractive} • Lock=${probe.isKeyguardLocked} • Doze=${probe.isDeviceIdleMode} • Sav=${probe.isPowerSaveMode}")
                DiagRow("ব্যাটারি অপ্ট মুক্ত • সার্ভিস", "OptFree=${probe.ignoringBatteryOptimizations} • STT=${probe.speechRecognitionAvailable} • Dlg=${probe.speechDialogAvailable}")
                DiagRow("নেটওয়ার্ক • Firebase AI", "Net=${probe.networkAvailable} • FB=${probe.firebaseConfigured}")
                DiagRow("Bluetooth রাউট", "${probe.bluetoothRouteMode.name}${if (probe.bluetoothDeviceName.isNotBlank()) " (${probe.bluetoothDeviceName})" else ""}")
            }

            if (lastDiagnosticLine.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = lastDiagnosticLine,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = AutoEmerald,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // 5. One-tap hardware probes
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRunMicSttProbe,
                    modifier = Modifier.weight(1f).testTag("diag_mic_probe_btn"),
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null)
                    Spacer(Modifier.height(0.dp))
                    Text(" মাইক/STT", maxLines = 1)
                }
                Button(
                    onClick = onRunFemaleTtsProbe,
                    modifier = Modifier.weight(1f).testTag("diag_tts_probe_btn"),
                ) {
                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null)
                    Text(" নারী TTS", maxLines = 1)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onRescanTtsVoices,
                    modifier = Modifier.weight(1f).testTag("diag_rescan_tts_btn"),
                ) {
                    Icon(Icons.Rounded.BugReport, contentDescription = null)
                    Text(" রিস্ক্যান TTS", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        val report = VoiceDiagnosticsReportBuilder.buildPlainTextReport(
                            probe = probe,
                            stopwatch = stopwatch,
                            wakeSnapshot = wakeSnapshot,
                            wakeTelemetry = wakeTelemetry,
                            ttsInventory = ttsInventory,
                            lastDiagnosticLine = lastDiagnosticLine,
                            lastCommandDiagnostic = lastCommandDiagnostic,
                        )
                        copyReportToClipboard(context, report)
                    },
                    modifier = Modifier.testTag("diag_copy_btn"),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "কপি করুন")
                }
                OutlinedButton(
                    onClick = {
                        val report = VoiceDiagnosticsReportBuilder.buildPlainTextReport(
                            probe = probe,
                            stopwatch = stopwatch,
                            wakeSnapshot = wakeSnapshot,
                            wakeTelemetry = wakeTelemetry,
                            ttsInventory = ttsInventory,
                            lastDiagnosticLine = lastDiagnosticLine,
                            lastCommandDiagnostic = lastCommandDiagnostic,
                        )
                        shareReport(context, report)
                    },
                    modifier = Modifier.testTag("diag_share_btn"),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = "রিপোর্ট শেয়ার করুন")
                }
            }
        }
    }
}

@Composable
private fun DiagnosticSubBlock(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.48f),
        )
        Text(
            value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.52f),
        )
    }
}

private fun copyReportToClipboard(context: Context, report: String) {
    runCatching {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("Shuvo AI Voice Diagnostic", report))
    }
}

private fun shareReport(context: Context, report: String) {
    runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Shuvo AI Voice Diagnostic Report")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        val chooser = Intent.createChooser(sendIntent, "ডায়াগনস্টিক রিপোর্ট শেয়ার করুন").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
