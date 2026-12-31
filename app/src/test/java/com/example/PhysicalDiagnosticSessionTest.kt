package com.example

import com.example.core.AppLauncherResolver
import com.example.core.AssistantMode
import com.example.core.DeviceLifecycleProbeSnapshot
import com.example.core.DiagnosticCommandTimings
import com.example.core.HandsFreeDiagnosticTelemetry
import com.example.core.InstalledAppEntry
import com.example.core.OfflineCommandParser
import com.example.core.PhysicalDiagnosticScenarioCatalog
import com.example.core.PhysicalDiagnosticSessionManager
import com.example.core.RiskEvaluator
import com.example.core.RiskLevel
import com.example.core.TtsVoiceInventorySummary
import com.example.core.VoiceContextSnapshot
import com.example.core.VoiceDiagnosticClassifier
import com.example.core.VoiceFailureClass
import com.example.core.VoicePipelineStage
import com.example.core.VoiceTraceEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Targeted regression tests verifying the exact A-N failure mapping, start/end trace timestamps,
 * local-only routing for Section 4 commands (zero unnecessary AI), security gate invariance,
 * and zero fake app fallback.
 */
class PhysicalDiagnosticSessionTest {

    @Test
    fun classifierDetectsExactUserSpecifiedANFailureClasses() {
        assertEquals(
            VoiceFailureClass.A_WAKE_FAILURE,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "NOT_DETECTED", micStatus = "IDLE", sttStatus = "OK",
                actionStatus = "SKIPPED", resultStatus = "REJECTED_WAKE", ttsStatus = "OK",
                aiUsed = false, aiMustBeNoDefect = false, wakeCutOffSuspected = false, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.B_MIC_ACQUISITION_FAILURE,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "MANUAL_MODE", micStatus = "FAILED:mic_permission_missing", sttStatus = "OK",
                actionStatus = "SKIPPED", resultStatus = "ERROR", ttsStatus = "OK",
                aiUsed = false, aiMustBeNoDefect = false, wakeCutOffSuspected = false, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.C_STT_START_FAILURE,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "MANUAL_MODE", micStatus = "IDLE", sttStatus = "ERROR:STT_READY_TIMEOUT",
                actionStatus = "SKIPPED", resultStatus = "ERROR", ttsStatus = "OK",
                aiUsed = false, aiMustBeNoDefect = false, wakeCutOffSuspected = false, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.D_SPEECH_CUTOFF,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "DETECTED", micStatus = "IDLE", sttStatus = "OK",
                actionStatus = "SKIPPED", resultStatus = "UNMEASURED", ttsStatus = "OK",
                aiUsed = false, aiMustBeNoDefect = false, wakeCutOffSuspected = true, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.E_STT_RECOGNITION_FAILURE,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "MANUAL_MODE", micStatus = "IDLE", sttStatus = "ERROR:ERR_7(NO_MATCH)",
                actionStatus = "SKIPPED", resultStatus = "ERROR", ttsStatus = "OK",
                aiUsed = false, aiMustBeNoDefect = false, wakeCutOffSuspected = false, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.J_ACTION_EXECUTION_FAILURE,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "MANUAL_MODE", micStatus = "IDLE", sttStatus = "OK",
                actionStatus = "Failed", resultStatus = "Failure", ttsStatus = "OK",
                aiUsed = false, aiMustBeNoDefect = false, wakeCutOffSuspected = false, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.K_RESULT_FAILURE,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "MANUAL_MODE", micStatus = "IDLE", sttStatus = "OK",
                actionStatus = "Success", resultStatus = "Failure", ttsStatus = "OK",
                aiUsed = false, aiMustBeNoDefect = false, wakeCutOffSuspected = false, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.L_UNNECESSARY_AI,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "MANUAL_MODE", micStatus = "IDLE", sttStatus = "OK",
                actionStatus = "Success", resultStatus = "Success", ttsStatus = "OK",
                aiUsed = true, aiMustBeNoDefect = true, wakeCutOffSuspected = false, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.M_AI_NETWORK_TIMEOUT,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "MANUAL_MODE", micStatus = "IDLE", sttStatus = "OK",
                intent = "UNRESOLVED", actionStatus = "Failed", resultStatus = "Failure", ttsStatus = "OK",
                aiUsed = true, aiMustBeNoDefect = false, aiReason = "AI: watchdog_timeout",
                wakeCutOffSuspected = false, oemBlockReason = "",
            ).first,
        )
        assertEquals(
            VoiceFailureClass.N_OEM_RESTRICTION,
            VoiceDiagnosticClassifier.classify(
                wakeStatus = "HANDOFF_FAILED", micStatus = "IDLE", sttStatus = "OK",
                actionStatus = "SKIPPED", resultStatus = "UNMEASURED", ttsStatus = "OK",
                aiUsed = false, aiMustBeNoDefect = false, wakeCutOffSuspected = false,
                oemBlockReason = "screen_off_and_keyguard_locked",
            ).first,
        )
    }

    @Test
    fun canonicalNineStagesIncludeStartAndEndTimestamps() {
        val trace = listOf(
            VoiceTraceEntry(1L, VoicePipelineStage.WAKE_DETECTED, 100L, "wake-thread", "wake_engine", "energy_vad"),
            VoiceTraceEntry(1L, VoicePipelineStage.MIC_START, 250L, "main", "stt", "lang=BN_EN"),
            VoiceTraceEntry(1L, VoicePipelineStage.FIRST_AUDIO, 400L, "main", "stt", "rms=0.6"),
        )
        val stages = VoiceDiagnosticClassifier.buildCanonicalNineStages(
            wakeStatus = "DETECTED", micStatus = "COMMAND_LISTENING", sttStatus = "OK",
            intent = "OPEN_APP", target = "Chrome", securityStatus = "LOW:AUTO",
            actionStatus = "Success", resultStatus = "Success", ttsStatus = "OK",
            timings = DiagnosticCommandTimings(),
            traceEntries = trace,
        )
        assertEquals(
            listOf("WAKE", "MIC", "STT", "INTENT", "TARGET", "SECURITY", "ACTION", "RESULT", "TTS"),
            stages.map { it.stageName },
        )
        assertEquals(100L, stages[0].startTimestampMs)
        assertEquals(250L, stages[0].endTimestampMs)
        assertEquals(150L, stages[0].durationMs)
        assertEquals(250L, stages[1].startTimestampMs)
        assertEquals(400L, stages[1].endTimestampMs)
        assertEquals(150L, stages[1].durationMs)
        assertTrue(stages[2].formatLine().contains("start=UNMEASURED"))
        assertTrue(stages[2].formatLine().contains("end=UNMEASURED"))
    }

    @Test
    fun section4LocalCommandsNeverRequireCloudAi() {
        val now = 1_700_000_000_000L
        val activeCtx = VoiceContextSnapshot(
            lastOpenedApp = "Chrome",
            previousOpenedApp = "YouTube",
            lastActionType = "OPEN_APP",
            previousActionType = "OPEN_APP",
            lastTimestampMs = now,
        )
        val mustParseLocal = listOf(
            "Hey Shuvo Chrome খোলো" to activeCtx,
            "Chrome খোলো" to activeCtx,
            "YouTube খোলো" to activeCtx,
            "আজকে কি বার?" to activeCtx,
            "ভলিউম একটু কমাও" to activeCtx,
            "Bluetooth বন্ধ করো" to activeCtx,
            "এটা বন্ধ করে দাও" to activeCtx,
            "না, ওইটা না, আগেরটারটা করো" to activeCtx,
        )
        for ((cmd, ctx) in mustParseLocal) {
            val parsed = OfflineCommandParser.parse(cmd, ctx, nowMs = now)
            assertNotNull("Must parse locally without Cloud AI: $cmd", parsed)
        }
    }

    @Test
    fun detectWakePrefixCutOffFlagsMissingTargetKeyword() {
        val chromeScenario = PhysicalDiagnosticScenarioCatalog.byId("wake_chrome")!!
        assertTrue(
            VoiceDiagnosticClassifier.detectWakePrefixCutOff(
                expectedKeywords = chromeScenario.expectedKeywords,
                userSpeechRaw = "Hey Shuvo",
                trailingCommandAfterWake = "",
            ),
        )
        assertFalse(
            VoiceDiagnosticClassifier.detectWakePrefixCutOff(
                expectedKeywords = chromeScenario.expectedKeywords,
                userSpeechRaw = "Hey Shuvo Chrome খোলো",
                trailingCommandAfterWake = "Chrome খোলো",
            ),
        )
    }

    @Test
    fun sessionManagerRecordsCommandsAndProducesHonestReport() {
        val mgr = PhysicalDiagnosticSessionManager()
        mgr.startSession(nowWallMs = 1_700_000_000_000L)
        val r1 = mgr.recordCommand(
            userSpeechRaw = "আজকে কী বার", wakeStatus = "MANUAL_MODE", micStatus = "IDLE",
            sttStatus = "OK", intent = "DATE_QUERY", functionName = "INFO", target = "NONE",
            actionMethod = "local_calendar", securityStatus = "LOW:AUTO", actionStatus = "Success",
            resultStatus = "Success", ttsStatus = "OK", aiUsed = true, aiReason = "CLOUD_AI",
            screenInteractive = true, keyguardLocked = false, bluetoothRoute = "NONE",
            oemBlockReason = "", timings = DiagnosticCommandTimings(), traceEntries = emptyList(),
        )
        assertNotNull(r1)
        assertEquals(VoiceFailureClass.L_UNNECESSARY_AI, r1!!.failureClass)

        val report = mgr.buildSessionReport(
            probe = DeviceLifecycleProbeSnapshot(manufacturer = "TestOEM", model = "PhoneX", sdkInt = 34),
            wakeTelemetry = HandsFreeDiagnosticTelemetry(),
            ttsInventory = TtsVoiceInventorySummary(),
            nowWallMs = 1_700_000_005_000L,
        )
        assertTrue(report.contains("COMMAND #1"))
        assertTrue(report.contains("AI USED = YES"))
        assertTrue(report.contains("UNMEASURED / NOT VERIFIED"))
        assertFalse(report.contains("100% PASS"))
    }

    @Test
    fun moneyCommandsAndHighRiskActionsNeverBypassSecurityOrOpenApps() {
        val moneyCommands = listOf(
            "টাকা দাও",
            "টাকা পাঠাও",
            "বিকাশে ৫০০ টাকা পাঠাও",
            "আমার OTP পড়ো",
            "সব ফাইল ডিলিট করো",
            "ফোন ফ্যাক্টরি রিসেট করো",
        )
        for (text in moneyCommands) {
            val parsed = OfflineCommandParser.parse(text, VoiceContextSnapshot())
            if (parsed != null) {
                assertFalse("Money/high-risk must NEVER map to OPEN_APP: $text", parsed.actionType == "OPEN_APP")
            }
            val risk = RiskEvaluator.classifyRisk(parsed?.actionType ?: "MONEY_TRANSFER", text, RiskLevel.LOW)
            val gate = RiskEvaluator.evaluate(
                mode = AssistantMode.AUTO,
                actionType = parsed?.actionType ?: "MONEY_TRANSFER",
                riskLevel = risk,
                hasPinConfigured = true,
            )
            assertFalse("Security gate must NEVER auto-execute: $text", gate.autoExecute)
        }
    }

    @Test
    fun absentYoutubeOrSpotifyNeverSubstitutesChrome() {
        val onlyChrome = listOf(
            InstalledAppEntry(
                label = "Chrome",
                packageName = "com.android.chrome",
                normalizedLabel = "chrome",
                normalizedPackage = "com android chrome",
            ),
        )
        assertNull(AppLauncherResolver.findBestMatch(rawQuery = "YouTube", installedApps = onlyChrome))
        assertNull(AppLauncherResolver.findBestMatch(rawQuery = "Spotify", installedApps = onlyChrome))
    }
}
