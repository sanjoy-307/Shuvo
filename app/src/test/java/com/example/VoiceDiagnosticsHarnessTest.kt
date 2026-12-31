package com.example

import com.example.ai.ShuvoAiEngine
import com.example.core.ActiveVoiceInfo
import com.example.core.BluetoothRouteMode
import com.example.core.DeviceLifecycleProbeSnapshot
import com.example.core.HandsFreeDiagnosticTelemetry
import com.example.core.HandsFreeWakeSnapshot
import com.example.core.HandsFreeWakeState
import com.example.core.TtsVoiceInventorySummary
import com.example.core.VoiceCandidateSpec
import com.example.core.VoiceDiagnosticsReportBuilder
import com.example.core.VoiceStopwatchSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the on-device physical Voice Diagnostics & Verification Harness.
 */
class VoiceDiagnosticsHarnessTest {

    @Test
    fun `stopwatch end to end latency computes real delta and rejects invalid timestamps`() {
        assertEquals(650L, VoiceStopwatchSnapshot.computeEndToEndEosToTtsStartMs(eosAtElapsedMs = 1_000L, ttsOnStartAtElapsedMs = 1_650L))
        assertEquals(-1L, VoiceStopwatchSnapshot.computeEndToEndEosToTtsStartMs(eosAtElapsedMs = 0L, ttsOnStartAtElapsedMs = 1_650L))
        assertEquals(-1L, VoiceStopwatchSnapshot.computeEndToEndEosToTtsStartMs(eosAtElapsedMs = 2_000L, ttsOnStartAtElapsedMs = 1_500L))
        assertEquals("—", VoiceStopwatchSnapshot.formatMs(-1L))
        assertEquals("42ms", VoiceStopwatchSnapshot.formatMs(42L))
    }

    @Test
    fun `hands free telemetry formats short and multi hour soak uptimes cleanly`() {
        assertEquals("00:00", HandsFreeDiagnosticTelemetry(sessionUptimeMs = 0L).formattedUptime())
        assertEquals("05:12", HandsFreeDiagnosticTelemetry(sessionUptimeMs = 312_000L).formattedUptime())
        assertEquals("01:02:03", HandsFreeDiagnosticTelemetry(sessionUptimeMs = 3_723_000L).formattedUptime())
    }

    @Test
    fun `tts voice inventory counts bangla local female and network female accurately`() {
        val specs = listOf(
            VoiceCandidateSpec("bn-bd-x-bfb-local", "bn-BD", quality = 450, isNetwork = false),
            VoiceCandidateSpec("bn-bd-x-bdf-network", "bn-BD", quality = 500, isNetwork = true),
            VoiceCandidateSpec("bn-bd-x-ban-local", "bn-BD", quality = 400, isNetwork = false), // male
            VoiceCandidateSpec("en-us-x-sfg-local", "en-US", quality = 450, isNetwork = false),
        )
        val active = ActiveVoiceInfo("bn-bd-x-bfb-local", "bn-BD", 450, isNetwork = false, isFemaleMatched = true, noteBn = "ok")
        val inv = TtsVoiceInventorySummary.fromSpecs(ttsReady = true, specs = specs, activeVoice = active, blockedReasonBn = "")

        assertTrue(inv.ttsReady)
        assertEquals(4, inv.totalVoices)
        assertEquals(3, inv.banglaVoices)
        assertEquals(2, inv.localFemaleVoices)
        assertEquals(1, inv.networkFemaleVoices)
        assertEquals("bn-bd-x-bfb-local", inv.selectedVoiceName)
        assertEquals(true, inv.selectedVoiceIsLocal)
    }

    @Test
    fun `diagnostic report builder includes every real section and honest hardware note`() {
        val probe = DeviceLifecycleProbeSnapshot(
            manufacturer = "Samsung",
            model = "SM-A546E",
            sdkInt = 35,
            hasMicPermission = true,
            hasNotificationPermission = true,
            ignoringBatteryOptimizations = true,
            isPowerSaveMode = false,
            isDeviceIdleMode = true,
            isInteractive = false,
            isKeyguardLocked = true,
            accessibilityConnected = false,
            speechRecognitionAvailable = true,
            speechDialogAvailable = true,
            firebaseConfigured = false,
            networkAvailable = true,
            batteryPercent = 78,
            bluetoothRouteMode = BluetoothRouteMode.BLUETOOTH_SCO_ACTIVE,
            bluetoothDeviceName = "Buds",
            bluetoothRoutedByApp = true,
            bluetoothFallbackTriggered = false,
        )
        val stopwatch = VoiceStopwatchSnapshot(
            startToReadyMs = 180L,
            readyToSpeechMs = 420L,
            eosToFinalMs = 510L,
            parseMs = 4L,
            decisionMs = 1L,
            actionMs = 22L,
            totalCommandMs = 31L,
            ttsEnqueueMs = 9L,
            ttsEnqueueToStartMs = 140L,
            eosToTtsStartMs = 690L,
            lastCommandPath = "LOCAL",
            lastSttLocale = "bn-BD",
            lastSttOutcome = "OK(alts=3)",
            lastTtsVoiceName = "bn-bd-x-bfb-local",
            lastTtsIsLocal = true,
            lastTtsEmotionLabel = "সাধারণ",
            lastAiModelUsed = "",
            lastAiDiagnostic = "AI: firebase_missing",
        )
        val wakeSnap = HandsFreeWakeSnapshot(
            running = true,
            state = HandsFreeWakeState.STANDBY_LISTENING_VAD,
            wakeHandOffCount = 4,
            wakePhraseConfirmedCount = 2,
            falseWakeRejectedCount = 2,
        )
        val wakeTel = HandsFreeDiagnosticTelemetry(
            activeMicSource = "MIC",
            lastVadRms = 412.5,
            totalFramesProcessed = 18_000L,
            allZeroFrameCount = 12L,
            readErrorCount = 1,
            micSourceSwitchCount = 1,
            handoffTimeoutCount = 0,
            serviceRestartCount = 1,
            lastStartSource = "sticky_os_restart",
            wakeLockHeld = true,
            sessionUptimeMs = 1_800_000L,
        )
        val inv = TtsVoiceInventorySummary(
            ttsReady = true,
            totalVoices = 12,
            banglaVoices = 3,
            localFemaleVoices = 2,
            networkFemaleVoices = 1,
            selectedVoiceName = "bn-bd-x-bfb-local",
            selectedVoiceLocale = "bn-BD",
            selectedVoiceIsLocal = true,
            selectedVoiceQuality = 450,
        )

        val report = VoiceDiagnosticsReportBuilder.buildPlainTextReport(
            probe = probe,
            stopwatch = stopwatch,
            wakeSnapshot = wakeSnap,
            wakeTelemetry = wakeTel,
            ttsInventory = inv,
            lastDiagnosticLine = "OK LOCAL p=4ms a=22ms t=31ms",
            nowWallMs = 1_700_000_000_000L,
        )

        assertTrue(report.contains("Samsung SM-A546E (API 35)"))
        assertTrue(report.contains("DozeIdle=true"))
        assertTrue(report.contains("BLUETOOTH_SCO_ACTIVE"))
        assertTrue(report.contains("Speech End -> STT Final: 510ms"))
        assertTrue(report.contains("TTS Enqueue -> onStart: 140ms"))
        assertTrue(report.contains("Speech End -> TTS onStart: 690ms"))
        assertTrue(report.contains("Uptime=30:00"))
        assertTrue(report.contains("WakeLockHeld=true"))
        assertTrue(report.contains("StartSource=sticky_os_restart"))
        assertTrue(report.contains("bn-bd-x-bfb-local"))
        assertTrue(report.contains("require physical human ear & device testing"))
    }

    @Test
    fun `ai engine readiness summary reflects offline firebase missing and ready states honestly`() {
        val offline = ShuvoAiEngine(isCloudConfigured = { true }, isNetworkAvailable = { false })
        assertEquals("AI: offline", offline.readinessSummary())

        val missingFb = ShuvoAiEngine(isCloudConfigured = { false }, isNetworkAvailable = { true })
        assertEquals("AI: firebase_missing", missingFb.readinessSummary())

        val ready = ShuvoAiEngine(isCloudConfigured = { true }, isNetworkAvailable = { true })
        assertTrue(ready.readinessSummary().contains("gemini-4-hydrogen"))
        assertTrue(ready.readinessSummary().contains("gemini-3.5-flash-lite"))
    }
}
