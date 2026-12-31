package com.example.core

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Real-time telemetry emitted by ShuvoHandsFreeWakeService for honest 1/5/10/20/30/60+ min
 * physical-device idle soak testing, screen-off/Doze checks, and mic-source fallback inspection.
 */
data class HandsFreeDiagnosticTelemetry(
    val activeMicSource: String = "VOICE_RECOGNITION",
    val lastVadRms: Double = 0.0,
    val totalFramesProcessed: Long = 0L,
    val allZeroFrameCount: Long = 0L,
    val readErrorCount: Int = 0,
    val micSourceSwitchCount: Int = 0,
    val handoffTimeoutCount: Int = 0,
    val serviceRestartCount: Int = 0,
    val lastStartSource: String = "not_started",
    val wakeLockHeld: Boolean = false,
    val lastStopReasonDetail: String = "",
    val sessionUptimeMs: Long = 0L,
    val wakeDetectorType: String = WakeDetectorType.ENERGY_VAD_CANDIDATE_ONLY.labelEn,
    val lastPreRollMs: Long = 0L,
    val lastPreRollDroppedSamples: Long = 0L,
    val lastPreRollDeliveryMode: String = PreRollDeliveryMode.IN_MEMORY_SNAPSHOT_ONLY.code,
    val lastWakeDetectedElapsedMs: Long = -1L,
    val lastWakeDispatchReason: String = "",
) {
    fun formattedUptime(): String {
        val totalSec = (sessionUptimeMs / 1_000L).coerceAtLeast(0L)
        val hrs = totalSec / 3_600L
        val mins = (totalSec % 3_600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0L) "%02d:%02d:%02d".format(Locale.US, hrs, mins, secs)
        else "%02d:%02d".format(Locale.US, mins, secs)
    }
}

/**
 * Real stopwatch timings measured via monotonic elapsedRealtime() clocks across the full voice chain:
 * Speech End -> STT Final -> Intent/Parse -> AI/Action -> Result -> TTS Start
 * A value of -1L means "not yet measured in this session" (never fabricated).
 */
data class VoiceStopwatchSnapshot(
    val startToReadyMs: Long = -1L,
    val readyToSpeechMs: Long = -1L,
    val eosToFinalMs: Long = -1L,
    val parseMs: Long = -1L,
    val decisionMs: Long = -1L,
    val actionMs: Long = -1L,
    val totalCommandMs: Long = -1L,
    val ttsEnqueueMs: Long = -1L,
    val ttsEnqueueToStartMs: Long = -1L,
    val eosToTtsStartMs: Long = -1L,
    val lastCommandPath: String = "NONE",
    val lastSttLocale: String = "",
    val lastSttOutcome: String = "",
    val lastTtsVoiceName: String = "",
    val lastTtsIsLocal: Boolean? = null,
    val lastTtsEmotionLabel: String = "",
    val lastAiModelUsed: String = "",
    val lastAiDiagnostic: String = "",
    val chainTiming: VoiceChainTimingSnapshot = VoiceChainTimingSnapshot(),
) {
    companion object {
        fun computeEndToEndEosToTtsStartMs(
            eosAtElapsedMs: Long,
            ttsOnStartAtElapsedMs: Long,
        ): Long {
            if (eosAtElapsedMs <= 0L || ttsOnStartAtElapsedMs < eosAtElapsedMs) return -1L
            return ttsOnStartAtElapsedMs - eosAtElapsedMs
        }

        fun formatMs(ms: Long): String = if (ms >= 0L) "${ms}ms" else "—"
    }
}

/**
 * Live Android OS lifecycle, permission, Doze, battery, and Bluetooth state snapshot.
 */
data class DeviceLifecycleProbeSnapshot(
    val manufacturer: String = Build.MANUFACTURER.orEmpty(),
    val model: String = Build.MODEL.orEmpty(),
    val sdkInt: Int = Build.VERSION.SDK_INT,
    val hasMicPermission: Boolean = false,
    val hasNotificationPermission: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val isPowerSaveMode: Boolean = false,
    val isDeviceIdleMode: Boolean = false,
    val isInteractive: Boolean = true,
    val isKeyguardLocked: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val speechRecognitionAvailable: Boolean = false,
    val speechDialogAvailable: Boolean = false,
    val firebaseConfigured: Boolean = false,
    val networkAvailable: Boolean = false,
    val batteryPercent: Int = -1,
    val bluetoothRouteMode: BluetoothRouteMode = BluetoothRouteMode.PHONE_SPEAKER_OR_MIC,
    val bluetoothDeviceName: String = "",
    val bluetoothRoutedByApp: Boolean = false,
    val bluetoothFallbackTriggered: Boolean = false,
) {
    companion object {
        fun capture(
            context: Context,
            accessibilityConnected: Boolean,
            speechRecognitionAvailable: Boolean,
            speechDialogAvailable: Boolean,
            firebaseConfigured: Boolean,
            networkAvailable: Boolean,
            bluetoothStatus: BluetoothAudioRouteStatus,
        ): DeviceLifecycleProbeSnapshot {
            val hasMic = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val hasNotif = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            val pm = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()
            val km = runCatching { context.getSystemService(KeyguardManager::class.java) }.getOrNull()
            val battery = runCatching { DeviceActionExecutor.readBatteryTelemetry(context).percent }.getOrDefault(-1)

            return DeviceLifecycleProbeSnapshot(
                hasMicPermission = hasMic,
                hasNotificationPermission = hasNotif,
                ignoringBatteryOptimizations = runCatching {
                    pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                }.getOrDefault(false),
                isPowerSaveMode = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false),
                isDeviceIdleMode = runCatching { pm?.isDeviceIdleMode == true }.getOrDefault(false),
                isInteractive = runCatching { pm?.isInteractive ?: true }.getOrDefault(true),
                isKeyguardLocked = runCatching { km?.isKeyguardLocked == true }.getOrDefault(false),
                accessibilityConnected = accessibilityConnected,
                speechRecognitionAvailable = speechRecognitionAvailable,
                speechDialogAvailable = speechDialogAvailable,
                firebaseConfigured = firebaseConfigured,
                networkAvailable = networkAvailable,
                batteryPercent = battery,
                bluetoothRouteMode = bluetoothStatus.mode,
                bluetoothDeviceName = bluetoothStatus.activeDeviceName,
                bluetoothRoutedByApp = bluetoothStatus.routedByApp,
                bluetoothFallbackTriggered = bluetoothStatus.fallbackTriggered,
            )
        }
    }
}

/**
 * Summary of installed TTS voices detected directly on the Android device.
 */
data class TtsVoiceInventorySummary(
    val ttsReady: Boolean = false,
    val totalVoices: Int = 0,
    val banglaVoices: Int = 0,
    val localFemaleVoices: Int = 0,
    val networkFemaleVoices: Int = 0,
    val blockedReasonBn: String = "",
    val selectedVoiceName: String = "",
    val selectedVoiceLocale: String = "",
    val selectedVoiceIsLocal: Boolean? = null,
    val selectedVoiceQuality: Int = 0,
) {
    companion object {
        fun fromSpecs(
            ttsReady: Boolean,
            specs: List<VoiceCandidateSpec>,
            activeVoice: ActiveVoiceInfo?,
            blockedReasonBn: String,
        ): TtsVoiceInventorySummary {
            val bn = specs.count { it.localeTag.lowercase(Locale.ROOT).startsWith("bn") }
            val localFemale = specs.count { !it.isNetwork && VoicePersonaSelector.isLikelyFemale(it) }
            val netFemale = specs.count { it.isNetwork && VoicePersonaSelector.isLikelyFemale(it) }
            return TtsVoiceInventorySummary(
                ttsReady = ttsReady,
                totalVoices = specs.size,
                banglaVoices = bn,
                localFemaleVoices = localFemale,
                networkFemaleVoices = netFemale,
                blockedReasonBn = blockedReasonBn,
                selectedVoiceName = activeVoice?.name.orEmpty(),
                selectedVoiceLocale = activeVoice?.localeTag.orEmpty(),
                selectedVoiceIsLocal = activeVoice?.let { !it.isNetwork },
                selectedVoiceQuality = activeVoice?.quality ?: 0,
            )
        }
    }
}

/**
 * Structured per-command chain diagnostic covering Wake, Mic Ownership, STT, Intent, Target,
 * Action, AI, and TTS with real monotonic timings (UNMEASURED whenever a stage was not hit).
 */
data class LastCommandDiagnosticRecord(
    val wakeDetectorType: String = WakeDetectorType.ENERGY_VAD_CANDIDATE_ONLY.labelEn,
    val wakeDetectedAtMs: Long = -1L,
    val wakePreRollMs: Long = -1L,
    val wakeHandoffMs: Long = -1L,
    val preRollDeliveryMode: String = PreRollDeliveryMode.NONE.code,
    val micState: String = MicOwnershipState.IDLE.name,
    val micCurrentOwner: String = "none",
    val micPreviousOwner: String = "none",
    val micLastTransition: String = "UNMEASURED",
    val sttLocale: String = "",
    val sttReadyMs: Long = -1L,
    val sttFirstPartialMs: Long = -1L,
    val sttFinalMs: Long = -1L,
    val sttError: String = "NONE",
    val detectedIntent: String = "UNMEASURED",
    val resolvedTarget: String = "UNMEASURED",
    val actionFunction: String = "UNMEASURED",
    val actionMethod: String = "UNMEASURED",
    val actionStartMs: Long = -1L,
    val actionDoneMs: Long = -1L,
    val actionOk: Boolean? = null,
    val aiUsed: Boolean = false,
    val aiReason: String = "NOT_USED",
    val aiLatencyMs: Long = -1L,
    val aiTraceSummary: String = "UNMEASURED",
    val ttsStartMs: Long = -1L,
    val ttsDoneMs: Long = -1L,
    val ttsStatus: String = "UNMEASURED",
) {
    fun formatLines(): String {
        fun f(ms: Long) = if (ms >= 0L) "${ms}ms" else "UNMEASURED"
        return buildString {
            appendLine("Wake: detector=$wakeDetectorType wakeAt=${f(wakeDetectedAtMs)} preRoll=${f(wakePreRollMs)} handoff=${f(wakeHandoffMs)} mode=$preRollDeliveryMode")
            appendLine("Microphone: state=$micState owner=$micCurrentOwner prevOwner=$micPreviousOwner last=$micLastTransition")
            appendLine("STT: locale=${sttLocale.ifBlank { "UNMEASURED" }} ready=${f(sttReadyMs)} firstPartial=${f(sttFirstPartialMs)} final=${f(sttFinalMs)} err=$sttError")
            appendLine("Intent: $detectedIntent | Target: $resolvedTarget")
            appendLine("Action: fn=$actionFunction method=$actionMethod start=${f(actionStartMs)} done=${f(actionDoneMs)} ok=${actionOk ?: "UNMEASURED"}")
            appendLine("AI: used=$aiUsed reason=$aiReason latency=${f(aiLatencyMs)} trace=$aiTraceSummary")
            append("TTS: start=${f(ttsStartMs)} done=${f(ttsDoneMs)} status=$ttsStatus")
        }
    }
}

/**
 * Formats an honest, shareable plain-text physical-device diagnostic report with zero fake PASS labels.
 */
object VoiceDiagnosticsReportBuilder {
    fun buildPlainTextReport(
        probe: DeviceLifecycleProbeSnapshot,
        stopwatch: VoiceStopwatchSnapshot,
        wakeSnapshot: HandsFreeWakeSnapshot,
        wakeTelemetry: HandsFreeDiagnosticTelemetry,
        ttsInventory: TtsVoiceInventorySummary,
        lastDiagnosticLine: String,
        lastCommandDiagnostic: LastCommandDiagnosticRecord? = null,
        nowWallMs: Long = System.currentTimeMillis(),
    ): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowWallMs))
        val fmt = VoiceStopwatchSnapshot::formatMs
        return buildString {
            appendLine("=== Shuvo AI Physical Voice Diagnostic Report ===")
            appendLine("Generated: $ts")
            appendLine("Device: ${probe.manufacturer} ${probe.model} (API ${probe.sdkInt})")
            appendLine("Battery: ${if (probe.batteryPercent >= 0) "${probe.batteryPercent}%" else "unknown"} | PowerSave=${probe.isPowerSaveMode} | DozeIdle=${probe.isDeviceIdleMode}")
            appendLine("ScreenInteractive=${probe.isInteractive} | KeyguardLocked=${probe.isKeyguardLocked}")
            appendLine()
            appendLine("[Permissions & System Readiness]")
            appendLine("RECORD_AUDIO=${probe.hasMicPermission} | POST_NOTIFICATIONS=${probe.hasNotificationPermission}")
            appendLine("IgnoringBatteryOpt=${probe.ignoringBatteryOptimizations} | Accessibility=${probe.accessibilityConnected}")
            appendLine("SpeechRecognizerAvail=${probe.speechRecognitionAvailable} | SpeechDialogAvail=${probe.speechDialogAvailable}")
            appendLine("Network=${probe.networkAvailable} | FirebaseConfigured=${probe.firebaseConfigured}")
            appendLine("Bluetooth=${probe.bluetoothRouteMode.name} device='${probe.bluetoothDeviceName}' routed=${probe.bluetoothRoutedByApp} fallback=${probe.bluetoothFallbackTriggered}")
            appendLine()
            appendLine("[Pipeline Stopwatch — Real Monotonic Clocks]")
            appendLine("Mic Start -> ReadyForSpeech: ${fmt(stopwatch.startToReadyMs)}")
            appendLine("ReadyForSpeech -> SpeechStart: ${fmt(stopwatch.readyToSpeechMs)}")
            appendLine("Speech End -> STT Final: ${fmt(stopwatch.eosToFinalMs)}")
            appendLine("Parse/Intent: ${fmt(stopwatch.parseMs)} | Decision: ${fmt(stopwatch.decisionMs)}")
            appendLine("Action Execution: ${fmt(stopwatch.actionMs)} | Command Total: ${fmt(stopwatch.totalCommandMs)} (${stopwatch.lastCommandPath})")
            appendLine("TTS Enqueue: ${fmt(stopwatch.ttsEnqueueMs)} | TTS Enqueue -> onStart: ${fmt(stopwatch.ttsEnqueueToStartMs)}")
            appendLine("Speech End -> TTS onStart: ${fmt(stopwatch.eosToTtsStartMs)}")
            appendLine("Last STT Locale='${stopwatch.lastSttLocale}' Outcome='${stopwatch.lastSttOutcome}'")
            appendLine("Last AI Model='${stopwatch.lastAiModelUsed}' Diag='${stopwatch.lastAiDiagnostic}'")
            appendLine()
            appendLine("[15-Stage Voice Chain Trace — Real Monotonic ms]")
            appendLine(stopwatch.chainTiming.formatLines())
            appendLine()
            if (lastCommandDiagnostic != null) {
                appendLine("[Last Command Diagnostic Chain]")
                appendLine(lastCommandDiagnostic.formatLines())
                appendLine()
            }
            appendLine("[Wake-Word Architecture]")
            appendLine("Stage1=${wakeTelemetry.wakeDetectorType} (AcousticVoiceActivityDetector — NOT a neural 'Hey Shuvo' model)")
            appendLine("NeuralModelBundled=false | PreRollBuffer=${CircularPcmPreRollBuffer.DEFAULT_MAX_SAMPLES * 2}B_RAM_NO_DISK | LastPreRoll=${wakeTelemetry.lastPreRollMs}ms | Dropped=${wakeTelemetry.lastPreRollDroppedSamples}")
            appendLine("PreRollDeliveryMode=${wakeTelemetry.lastPreRollDeliveryMode} (API33+ EXTRA_AUDIO_SOURCE helper ready; direct live mic default until OEM handset verification)")
            appendLine()
            appendLine("[Hands-Free Standby & Soak Telemetry]")
            appendLine("Running=${wakeSnapshot.running} State=${wakeSnapshot.state.name} Uptime=${wakeTelemetry.formattedUptime()}")
            appendLine("MicSource=${wakeTelemetry.activeMicSource} Switches=${wakeTelemetry.micSourceSwitchCount} WakeLockHeld=${wakeTelemetry.wakeLockHeld}")
            appendLine("LastVAD_RMS=${"%.1f".format(Locale.US, wakeTelemetry.lastVadRms)} Frames=${wakeTelemetry.totalFramesProcessed} AllZero=${wakeTelemetry.allZeroFrameCount}")
            appendLine("ReadErrors=${wakeTelemetry.readErrorCount} Handoffs=${wakeSnapshot.wakeHandOffCount} Confirmed=${wakeSnapshot.wakePhraseConfirmedCount} FalseWakeRej=${wakeSnapshot.falseWakeRejectedCount}")
            appendLine("HandoffTimeouts=${wakeTelemetry.handoffTimeoutCount} Restarts=${wakeTelemetry.serviceRestartCount} StartSource=${wakeTelemetry.lastStartSource}")
            if (wakeTelemetry.lastWakeDispatchReason.isNotBlank()) {
                appendLine("LastWakeDispatchReason='${wakeTelemetry.lastWakeDispatchReason}'")
            }
            appendLine("LastStopReason='${wakeTelemetry.lastStopReasonDetail.ifBlank { wakeSnapshot.lastStopReason }}'")
            appendLine()
            appendLine("[Female TTS Voice Inventory]")
            appendLine("TTSReady=${ttsInventory.ttsReady} Total=${ttsInventory.totalVoices} Bangla=${ttsInventory.banglaVoices}")
            appendLine("LocalFemale=${ttsInventory.localFemaleVoices} NetworkFemale=${ttsInventory.networkFemaleVoices}")
            appendLine("Selected='${ttsInventory.selectedVoiceName}' Locale='${ttsInventory.selectedVoiceLocale}' Local=${ttsInventory.selectedVoiceIsLocal} Quality=${ttsInventory.selectedVoiceQuality}")
            if (ttsInventory.blockedReasonBn.isNotBlank()) {
                appendLine("TTS_BLOCKED='${ttsInventory.blockedReasonBn}'")
            }
            appendLine("LastDiagLine='${lastDiagnosticLine}'")
            appendLine()
            appendLine("Note: Subjective human-likeness of female voice, real-world Wake->STT cold-start behavior & 1/5/10/20/30/60+ min real-world Doze behavior require physical human ear & device testing.")
        }.trim()
    }
}
