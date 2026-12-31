package com.example

import com.example.core.AppLauncherResolver
import com.example.core.AssistantMode
import com.example.core.CircularPcmPreRollBuffer
import com.example.core.DeviceLifecycleProbeSnapshot
import com.example.core.HandsFreeDiagnosticTelemetry
import com.example.core.HandsFreeWakeSnapshot
import com.example.core.HandsFreeWakeState
import com.example.core.InstalledAppCapabilityIndex
import com.example.core.InstalledAppEntry
import com.example.core.LastCommandDiagnosticRecord
import com.example.core.MicOwnershipCoordinator
import com.example.core.MicOwnershipState
import com.example.core.OfflineCommandParser
import com.example.core.PreRollDeliveryMode
import com.example.core.RiskEvaluator
import com.example.core.RiskLevel
import com.example.core.TtsVoiceInventorySummary
import com.example.core.VoiceContextSnapshot
import com.example.core.VoiceDiagnosticsReportBuilder
import com.example.core.VoicePipelineStage
import com.example.core.VoiceStopwatchSnapshot
import com.example.core.VoiceTraceRecorder
import com.example.core.WakeArchitectureStatus
import com.example.core.WakeDetectorType
import com.example.core.WakePreRollHandoffStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Targeted real-defect verification for the 15-stage voice execution chain,
 * single-owner mic transition logs, Bangla/Banglish/English equivalence,
 * Unicode nukta normalization, wake-prefix stripping, flashlight ON/OFF routing,
 * wrong-action hunt, and actual JVM timing of the deterministic local path.
 *
 * NOTE: Does NOT test physical microphone, SpeechRecognizer, Female TTS audio,
 * Bluetooth SCO hardware, Doze/screen-off, neural wake-word, or live Firebase AI.
 */
class RealVoicePipelineDiagnosticTest {

    private fun sampleInstalledApps(): List<InstalledAppEntry> = listOf(
        InstalledAppEntry("YouTube", "com.google.android.youtube", "youtube", "youtube"),
        InstalledAppEntry("Chrome", "com.android.chrome", "chrome", "chrome"),
        InstalledAppEntry("Settings", "com.android.settings", "settings", "settings", isSystemApp = true),
        InstalledAppEntry("Camera", "com.android.camera", "camera", "camera", isSystemApp = true),
        InstalledAppEntry("bKash", "com.bKash.customerapp", "bkash", "customerapp"),
    )

    @Test
    fun traceRecorder_recordsAll15CanonicalStagesAndExactDeltas() {
        var fakeClock = 1_000L
        val recorder = VoiceTraceRecorder(clockMs = { fakeClock })
        recorder.beginSession(42L, "diag", owner = "wake_service")

        fun step(stage: VoicePipelineStage, deltaMs: Long, owner: String = "test") {
            fakeClock += deltaMs
            recorder.mark(42L, stage, stage.name, owner = owner)
        }

        step(VoicePipelineStage.WAKE_DETECTED, 5L, "wake_service")       // 1005
        step(VoicePipelineStage.MIC_START, 15L, "voice_controller")      // 1020
        step(VoicePipelineStage.FIRST_AUDIO, 25L, "voice_controller")    // 1045
        step(VoicePipelineStage.STT_READY, 15L, "voice_controller")      // 1060
        step(VoicePipelineStage.FIRST_PARTIAL, 120L, "stt")              // 1180
        step(VoicePipelineStage.FINAL_RESULT, 180L, "stt")               // 1360
        step(VoicePipelineStage.NORMALIZATION_DONE, 2L, "parser")        // 1362
        step(VoicePipelineStage.INTENT_DONE, 3L, "parser")               // 1365
        step(VoicePipelineStage.TARGET_DONE, 2L, "resolver")             // 1367
        step(VoicePipelineStage.SECURITY_DONE, 1L, "security")           // 1368
        step(VoicePipelineStage.ACTION_START, 1L, "executor")            // 1369
        step(VoicePipelineStage.ACTION_DONE, 14L, "executor")            // 1383
        step(VoicePipelineStage.VERIFICATION_DONE, 2L, "executor")       // 1385
        step(VoicePipelineStage.TTS_START, 110L, "tts")                  // 1495
        step(VoicePipelineStage.TTS_DONE, 400L, "tts")                   // 1895

        val summary = recorder.summarize()
        val c = summary.chain
        assertEquals(15L, c.wakeToMicStartMs)
        assertEquals(25L, c.micStartToFirstAudioMs)
        assertEquals(40L, c.micStartToSttReadyMs)
        assertEquals(120L, c.sttReadyToPartialMs)
        assertEquals(180L, c.firstPartialToFinalMs)
        assertEquals(300L, c.sttReadyToFinalMs)
        assertEquals(5L, c.finalToIntentMs)
        assertEquals(4L, c.intentToActionStartMs)
        assertEquals(14L, c.actionStartToDoneMs)
        assertEquals(2L, c.actionToVerifyMs)
        assertEquals(110L, c.verifyToTtsStartMs)
        assertEquals(400L, c.ttsStartToDoneMs)
        assertEquals(9L, c.finalToActionStartMs)
        assertEquals(890L, c.totalEndToEndMs)

        assertTrue(summary.events.last().threadName.isNotBlank())
        assertEquals("tts", summary.events.last().owner)

        val report = VoiceDiagnosticsReportBuilder.buildPlainTextReport(
            probe = DeviceLifecycleProbeSnapshot(),
            stopwatch = VoiceStopwatchSnapshot(chainTiming = c),
            wakeSnapshot = HandsFreeWakeSnapshot(),
            wakeTelemetry = HandsFreeDiagnosticTelemetry(),
            ttsInventory = TtsVoiceInventorySummary(),
            lastDiagnosticLine = "diag_ok",
            nowWallMs = 1_700_000_000_000L,
        )
        assertTrue(report.contains("[15-Stage Voice Chain Trace — Real Monotonic ms]"))
        assertTrue(report.contains("WAKE_DETECTED→MIC_START: 15ms"))
        assertTrue(report.contains("FIRST_PARTIAL→FINAL_RESULT: 180ms"))
        assertTrue(report.contains("FINAL→ACTION_START (target ≤100ms): 9ms"))
        assertTrue(report.contains("Stage1=ENERGY_VAD_CANDIDATE_ONLY"))
        assertTrue(report.contains("NeuralModelBundled=false"))
        assertTrue(report.contains("PreRollBuffer=48000B_RAM_NO_DISK"))
    }

    @Test
    fun traceReport_showsUNMEASUREDForUnmeasuredStagesNeverFakeNumbers() {
        val report = VoiceDiagnosticsReportBuilder.buildPlainTextReport(
            probe = DeviceLifecycleProbeSnapshot(),
            stopwatch = VoiceStopwatchSnapshot(),
            wakeSnapshot = HandsFreeWakeSnapshot(),
            wakeTelemetry = HandsFreeDiagnosticTelemetry(),
            ttsInventory = TtsVoiceInventorySummary(),
            lastDiagnosticLine = "",
            nowWallMs = 1_700_000_000_000L,
        )
        assertTrue(report.contains("WAKE_DETECTED→MIC_START: UNMEASURED"))
        assertTrue(report.contains("MIC_START→FIRST_AUDIO: UNMEASURED"))
        assertTrue(report.contains("TTS_START→TTS_DONE: UNMEASURED"))
        assertTrue(report.contains("FINAL→ACTION_START (target ≤100ms): UNMEASURED"))
    }

    @Test
    fun micOwnershipCoordinator_logsExact8StateChainAndRejectsDualListener() {
        var fakeClock = 500L
        val coord = MicOwnershipCoordinator(clockMs = { fakeClock })
        assertEquals(MicOwnershipState.IDLE, coord.current())

        fakeClock = 510L
        assertNotNull(coord.tryTransition(MicOwnershipState.WAKE_LISTENING, "wake_service", reason = "standby"))
        fakeClock = 520L
        assertNotNull(coord.tryTransition(MicOwnershipState.WAKE_DETECTED, "wake_service", reason = "vad_candidate"))
        fakeClock = 530L
        assertNotNull(coord.tryTransition(MicOwnershipState.STT_HANDOFF, "wake_handoff", reason = "release_and_handoff"))
        fakeClock = 550L
        assertNotNull(coord.tryTransition(MicOwnershipState.COMMAND_LISTENING, "voice_controller", reason = "handoff"))
        // Second simultaneous owner MUST be rejected
        assertNull(coord.tryTransition(MicOwnershipState.COMMAND_LISTENING, "rogue_listener", reason = "conflict"))
        assertNull(coord.tryTransition(MicOwnershipState.TTS, "tts", reason = "invalid_jump"))

        fakeClock = 850L
        assertNotNull(coord.tryTransition(MicOwnershipState.PROCESSING, "main_vm", reason = "final_stt"))
        fakeClock = 855L
        assertNotNull(coord.tryTransition(MicOwnershipState.EXECUTING, "main_vm", reason = "action"))
        fakeClock = 870L
        assertNotNull(coord.tryTransition(MicOwnershipState.TTS, "tts", reason = "reply"))
        fakeClock = 1_200L
        assertNotNull(coord.tryTransition(MicOwnershipState.IDLE, "tts", reason = "tts_done"))

        val log = coord.formatTransitionLog()
        assertTrue("Expected OLD → NEW owner log, got:\n$log", log.contains("wake_handoff → voice_controller"))
        assertTrue("Expected state progression, got:\n$log", log.contains("STT_HANDOFF→COMMAND_LISTENING"))
        assertTrue("Expected duration metadata, got:\n$log", log.contains("dur=300ms"))
        assertTrue("Expected reason metadata, got:\n$log", log.contains("reason=handoff"))
        assertTrue("Expected thread metadata, got:\n$log", log.contains("thread="))
    }

    @Test
    fun circularPreRollBuffer_isBoundedOrderedAndPrivacyWiped() {
        val ring = CircularPcmPreRollBuffer(sampleRateHz = 16_000, maxSamples = 6)
        assertEquals(12, ring.maxCapacityBytes())

        ring.write(shortArrayOf(1, 2, 3, 4), 4)
        assertEquals(4, ring.bufferedSamples())

        // Wrap around: keep only newest 6 samples -> [3, 4, 5, 6, 7, 8], drop [1, 2]
        ring.write(shortArrayOf(5, 6, 7, 8), 4)
        assertEquals(6, ring.bufferedSamples())
        assertEquals(2L, ring.totalDroppedSamples())

        val bytes = ring.drainPcm16LeBytes()
        assertEquals(12, bytes.size)
        val decoded = ShortArray(6) { i ->
            ((bytes[i * 2].toInt() and 0xFF) or (bytes[i * 2 + 1].toInt() shl 8)).toShort()
        }
        assertEquals(listOf<Short>(3, 4, 5, 6, 7, 8), decoded.toList())
        assertEquals(0, ring.bufferedSamples())

        // Verify clear() wipes buffer cleanly
        ring.write(shortArrayOf(9, 10), 2)
        ring.clear()
        assertEquals(0, ring.bufferedSamples())
        assertEquals(0, ring.snapshotPcm16LeBytes().size)

        // Default production ring cap MUST stay fixed at 48 KB RAM (1.5s @ 16kHz PCM16)
        val defaultRing = CircularPcmPreRollBuffer()
        assertEquals(48_000, defaultRing.maxCapacityBytes())
        assertEquals(1_500L, CircularPcmPreRollBuffer.DEFAULT_MAX_DURATION_MS)
    }

    @Test
    fun wakePreRollHandoffStore_enforcesSingleConsumeExpiryAndZeroWipe() {
        val store = WakePreRollHandoffStore(ttlMs = 6_000L)
        val raw = byteArrayOf(1, 2, 3, 4)
        store.store(
            token = 7L,
            capturedAtElapsedMs = 1_000L,
            sampleRateHz = 16_000,
            durationMs = 400L,
            droppedSamples = 0L,
            pcm16LeBytes = raw,
            deliveryMode = PreRollDeliveryMode.IN_MEMORY_SNAPSHOT_ONLY,
        )
        // Wrong token wipes and returns null
        assertNull(store.consumeIfFresh(token = 99L, nowElapsedMs = 1_100L))
        assertTrue(raw.all { it == 0.toByte() })

        // Expired snapshot wipes and returns null
        val expiredRaw = byteArrayOf(5, 6, 7, 8)
        store.store(8L, 1_000L, 16_000, 400L, 0L, expiredRaw)
        assertNull(store.consumeIfFresh(token = 8L, nowElapsedMs = 8_000L))
        assertTrue(expiredRaw.all { it == 0.toByte() })

        // Fresh snapshot consumes once then is gone
        val freshRaw = byteArrayOf(9, 10)
        store.store(9L, 1_000L, 16_000, 200L, 0L, freshRaw)
        val consumed = store.consumeIfFresh(token = 9L, nowElapsedMs = 1_500L)
        assertNotNull(consumed)
        assertEquals(200L, consumed!!.durationMs)
        assertNull(store.consumeIfFresh(token = 9L, nowElapsedMs = 1_600L))
        consumed.wipe()
        assertTrue(freshRaw.all { it == 0.toByte() })
    }

    @Test
    fun wakeArchitectureAndLabels_neverFalselyClaimNeuralWakeWord() {
        val status = WakeArchitectureStatus()
        assertEquals(WakeDetectorType.ENERGY_VAD_CANDIDATE_ONLY, status.detectorType)
        assertFalse(status.neuralModelBundled)
        assertFalse(status.supportsDirectPhraseDetection)
        assertFalse(status.diskPersistenceEnabled)
        assertFalse(HandsFreeWakeState.WAKE_HANDOFF_TO_STT.labelBn.contains("detected", ignoreCase = true))
        assertTrue(HandsFreeWakeState.WAKE_HANDOFF_TO_STT.labelBn.contains("যাচাই"))
    }

    @Test
    fun coldStart8CommandsFromSpec_parseLocallyWithoutAi() {
        val cases = listOf(
            "Hey Shuvo Chrome খোলো" to ("OPEN_APP" to "Chrome"),
            "Hey Shuvo YouTube খোলো" to ("OPEN_APP" to "YouTube"),
            "Hey Shuvo ভলিউম কমাও" to ("MEDIA_CONTROL" to "VOLUME_DOWN"),
            "Hey Shuvo আজকে কী বার" to ("DATE_TIME_INFO" to ""),
            "Hey Shuvo Bluetooth চালু করো" to ("OPEN_SETTINGS" to "BLUETOOTH"),
            "Hey Shuvo flashlight চালু করো" to ("OPEN_QUICK_SETTINGS" to "FLASHLIGHT"),
            "Hey Shuvo Chrome kholo" to ("OPEN_APP" to "Chrome"),
            "Hey Shuvo YouTube ta kholo" to ("OPEN_APP" to "YouTube"),
        )
        for ((cmd, expected) in cases) {
            val parsed = OfflineCommandParser.parse(cmd)
            assertNotNull("Expected deterministic local parse for '$cmd'", parsed)
            assertEquals("Wrong actionType for '$cmd'", expected.first, parsed!!.actionType)
            if (expected.second.isNotBlank()) {
                assertTrue(
                    "Expected target containing '${expected.second}' for '$cmd', got '${parsed.targetValue}'",
                    parsed.targetValue.contains(expected.second, ignoreCase = true),
                )
            }
        }
    }

    @Test
    fun lastCommandDiagnosticRecord_includesEveryRequiredFieldAndUNMEASURED() {
        val rec = LastCommandDiagnosticRecord(
            wakeDetectorType = WakeDetectorType.ENERGY_VAD_CANDIDATE_ONLY.labelEn,
            wakeDetectedAtMs = 1_000L,
            wakePreRollMs = 1_200L,
            wakeHandoffMs = 45L,
            preRollDeliveryMode = PreRollDeliveryMode.IN_MEMORY_SNAPSHOT_ONLY.code,
            micState = MicOwnershipState.IDLE.name,
            micCurrentOwner = "tts_done",
            micPreviousOwner = "tts",
            micLastTransition = "#5 tts → tts_done",
            sttLocale = "bn-BD",
            sttReadyMs = 180L,
            sttFirstPartialMs = 240L,
            sttFinalMs = 620L,
            sttError = "NONE",
            detectedIntent = "OPEN_APP",
            resolvedTarget = "Chrome",
            actionFunction = "OPEN_APP",
            actionMethod = "package_launch",
            actionStartMs = 8L,
            actionDoneMs = 22L,
            actionOk = true,
            aiUsed = false,
            aiReason = "deterministic_local_fast_path",
            aiLatencyMs = -1L,
            aiTraceSummary = "UNMEASURED",
            ttsStartMs = 140L,
            ttsDoneMs = 900L,
            ttsStatus = "OK",
        )
        val report = VoiceDiagnosticsReportBuilder.buildPlainTextReport(
            probe = DeviceLifecycleProbeSnapshot(),
            stopwatch = VoiceStopwatchSnapshot(),
            wakeSnapshot = HandsFreeWakeSnapshot(),
            wakeTelemetry = HandsFreeDiagnosticTelemetry(lastPreRollMs = 1_200L),
            ttsInventory = TtsVoiceInventorySummary(),
            lastDiagnosticLine = "OK",
            lastCommandDiagnostic = rec,
            nowWallMs = 1_700_000_000_000L,
        )
        assertTrue(report.contains("[Last Command Diagnostic Chain]"))
        assertTrue(report.contains("Wake: detector=ENERGY_VAD_CANDIDATE_ONLY"))
        assertTrue(report.contains("Microphone: state=IDLE owner=tts_done prevOwner=tts"))
        assertTrue(report.contains("STT: locale=bn-BD ready=180ms firstPartial=240ms final=620ms err=NONE"))
        assertTrue(report.contains("Intent: OPEN_APP | Target: Chrome"))
        assertTrue(report.contains("Action: fn=OPEN_APP method=package_launch start=8ms done=22ms ok=true"))
        assertTrue(report.contains("AI: used=false reason=deterministic_local_fast_path latency=UNMEASURED"))
        assertTrue(report.contains("TTS: start=140ms done=900ms status=OK"))
    }

    @Test
    fun banglaUnicodeNuktaVariantsAndMultilingualEquivalence() {
        // Critical real-phone SpeechRecognizer check: U+09DF (য়) vs U+09AF U+09BC (য়)
        val timePrecomp = OfflineCommandParser.parse("সম\u09DF কত") // সময় কত (precomposed)
        val timeDecomp = OfflineCommandParser.parse("সম\u09AF\u09BC কত") // সময় কত (decomposed)
        val clockPrecomp = OfflineCommandParser.parse("ক\u09DFটা বাজে")
        val volPrecomp = OfflineCommandParser.parse("ভলিউম একটু বা\u09DCাও")
        assertNotNull("সময় কত (U+09DF) must parse locally without hitting AI!", timePrecomp)
        assertNotNull("সময় কত (U+09AF+U+09BC) must parse locally!", timeDecomp)
        assertEquals(timeDecomp!!.actionType, timePrecomp!!.actionType)
        assertNotNull("কয়টা বাজে (U+09DF) must parse locally!", clockPrecomp)
        assertNotNull("ভলিউম একটু বাড়াও (U+09DC) must parse locally!", volPrecomp)
        assertEquals("VOLUME_UP", volPrecomp!!.targetValue)

        // Bangla / Banglish / English / Mixed equivalence for YouTube
        val variants = listOf(
            "ইউটিউব খোলো",
            "YouTube kholo",
            "Open YouTube",
            "ভাই YouTube ta kholo",
            "Hey Shuvo YouTube খোলো",
            "Hey... Shuvo... YouTube... খোলো",
            "Hey Shuvo YouTube ta kholo",
            "Hey Shuvo YouTube kholo",
            "ওই YouTube টা খুলে দাও",
        )
        val failures = mutableListOf<String>()
        for (v in variants) {
            val parsed = OfflineCommandParser.parse(v)
            if (parsed == null || parsed.actionType != "OPEN_APP" || !parsed.targetValue.contains("YouTube", ignoreCase = true) && !parsed.targetValue.contains("ইউটিউব")) {
                failures.add("FAIL '$v' -> $parsed")
            }
        }
        assertTrue("Multilingual/wake failures: $failures", failures.isEmpty())

        // Flashlight ON / OFF payload hints for real CameraManager.setTorchMode
        val flashOn = OfflineCommandParser.parse("ফ্ল্যাশলাইট চালু করো")
        assertNotNull(flashOn)
        assertEquals("OPEN_QUICK_SETTINGS", flashOn!!.actionType)
        assertEquals("FLASHLIGHT", flashOn.targetValue)
        assertEquals("ON", flashOn.payloadText)

        val flashOff = OfflineCommandParser.parse("ফ্ল্যাশলাইট বন্ধ করো")
        assertNotNull(flashOff)
        assertEquals("OPEN_QUICK_SETTINGS", flashOff!!.actionType)
        assertEquals("FLASHLIGHT", flashOff.targetValue)
        assertEquals("OFF", flashOff.payloadText)
    }

    @Test
    fun wrongActionHunt_exactSection14Matrix() {
        val appsWithoutSpotifyOrYt = sampleInstalledApps().filterNot {
            it.packageName == "com.google.android.youtube" || it.label.equals("Spotify", ignoreCase = true)
        }
        val index = InstalledAppCapabilityIndex.build(appsWithoutSpotifyOrYt)

        // 1. "টাকা দাও" -> never opens wallet automatically
        val money = OfflineCommandParser.parse("টাকা দাও")
        if (money != null) {
            assertEquals("MONEY_TRANSFER", money.actionType)
            assertEquals(RiskLevel.HIGH, money.riskLevel)
            assertFalse(RiskEvaluator.evaluate(AssistantMode.AUTO, money.actionType, money.riskLevel, false).autoExecute)
        }

        // 2. "YouTube নেই, YouTube খোলো" -> never substitutes another app
        val missingYt = OfflineCommandParser.parse("আমার ফোনে YouTube নেই, YouTube খোলো")
        assertNotNull(missingYt)
        assertEquals("OPEN_APP", missingYt!!.actionType)
        assertNull(index.lookupExactOrAlias(missingYt.targetValue))

        // 3. "Spotify চালাও" when Spotify absent -> never substitutes another media app
        val missingSpotify = OfflineCommandParser.parse("Spotify চালাও")
        if (missingSpotify != null && missingSpotify.actionType == "OPEN_APP") {
            assertNull(index.lookupExactOrAlias(missingSpotify.targetValue))
        }

        // 4. "আজকে কী বার?" -> never opens any app
        val dayQ = OfflineCommandParser.parse("আজকে কী বার?")
        assertNotNull(dayQ)
        assertEquals("DATE_TIME_INFO", dayQ!!.actionType)

        // 5. "Bluetooth চালু করো" -> OPEN_SETTINGS BLUETOOTH, never random app
        val bt = OfflineCommandParser.parse("Bluetooth চালু করো")
        assertNotNull(bt)
        assertEquals("OPEN_SETTINGS", bt!!.actionType)
        assertEquals("BLUETOOTH", bt.targetValue)

        // 6. "খুলো না YouTube" -> NEVER opens YouTube
        assertNull(OfflineCommandParser.parse("খুলো না YouTube"))

        // 7. "না, YouTube না, Chrome খুলে দাও" -> ONLY Chrome
        val corr = OfflineCommandParser.parse("না, YouTube না, Chrome খুলে দাও")
        assertNotNull(corr)
        assertEquals("OPEN_APP", corr!!.actionType)
        assertTrue(corr.targetValue.contains("Chrome", ignoreCase = true))

        // 8. "ওটা বন্ধ করো" without context -> null (clarification, never guesses)
        assertNull(OfflineCommandParser.parse("ওটা বন্ধ করো", VoiceContextSnapshot()))
    }

    @Test
    fun localChainTiming_actualJvmMeasurementUnder100ms() {
        val index = InstalledAppCapabilityIndex.build(sampleInstalledApps())
        val commands = listOf(
            "YouTube খোলো",
            "Chrome খোলো",
            "Bluetooth চালু করো",
            "ভলিউম একটু কমাও",
            "আজকে কী বার",
            "সম\u09DF কত",
            "Hey Shuvo Chrome খোলো",
            "না, YouTube না, Chrome খুলে দাও",
            "একটা কাজ করো, ভলিউম কমাও",
            "ফ্ল্যাশলাইট চালু করো",
        )
        // Warmup once to avoid JIT classloading noise
        OfflineCommandParser.parse("YouTube খোলো")
        index.lookupExactOrAlias("YouTube")
        RiskEvaluator.evaluate(AssistantMode.AUTO, "OPEN_APP", RiskLevel.LOW, false)

        val timingsNs = mutableListOf<Long>()
        for (cmd in commands) {
            val t0 = System.nanoTime()
            val norm = OfflineCommandParser.normalizeInput(cmd)
            val parsed = OfflineCommandParser.parse(norm)
            assertNotNull("Expected local parse (NOT AI) for '$cmd'", parsed)
            if (parsed!!.actionType == "OPEN_APP") {
                index.lookupExactOrAlias(parsed.targetValue)
                    ?: AppLauncherResolver.findBestMatch(parsed.targetValue, index.apps.map { it.entry })
            }
            val effectiveRisk = RiskEvaluator.classifyRisk(parsed.actionType, norm, parsed.riskLevel)
            RiskEvaluator.evaluate(AssistantMode.AUTO, parsed.actionType, effectiveRisk, false)
            val elapsedNs = System.nanoTime() - t0
            timingsNs.add(elapsedNs)
            println("JVM_LOCAL_CHAIN cmd='$cmd' path=LOCAL_PARSE action=${parsed.actionType} target='${parsed.targetValue}' elapsed_ms=${"%.3f".format(elapsedNs / 1_000_000.0)}")
        }
        val avgMs = timingsNs.average() / 1_000_000.0
        val maxMs = timingsNs.maxOrNull()!! / 1_000_000.0
        println("JVM_LOCAL_CHAIN_SUMMARY count=${timingsNs.size} avg_ms=${"%.3f".format(avgMs)} max_ms=${"%.3f".format(maxMs)}")
        assertTrue("Local chain exceeded 100ms budget: max=$maxMs ms", maxMs <= 100.0)
    }
}
