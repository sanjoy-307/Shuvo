package com.example.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exact A-N root-cause classification for physical-device voice debugging.
 */
enum class VoiceFailureClass(val code: String, val labelEn: String, val labelBn: String) {
    NONE("NONE", "No failure detected", "কোনো ত্রুটি শনাক্ত হয়নি"),
    A_WAKE_FAILURE("A", "Wake failure", "Wake শনাক্তকরণ ব্যর্থ"),
    B_MIC_ACQUISITION_FAILURE("B", "Mic capture failure", "মাইক্রোফোন ক্যাপচার ব্যর্থ"),
    C_STT_START_FAILURE("C", "STT start failure", "STT চালু হয়নি"),
    D_SPEECH_CUTOFF("D", "Speech cutoff / premature stop", "কথার অংশ কেটে গেছে"),
    E_STT_RECOGNITION_FAILURE("E", "STT recognition failure", "STT কথা শনাক্ত করতে পারেনি"),
    F_INTENT_PARSING_FAILURE("F", "Intent parsing failure", "Intent বিশ্লেষণ ব্যর্থ"),
    G_WRONG_FUNCTION("G", "Wrong function", "ভুল Function"),
    H_WRONG_TARGET("H", "Wrong target/app", "ভুল Target/App"),
    I_SECURITY_RISK_FAILURE("I", "Security/risk failure", "নিরাপত্তা/ঝুঁকি যাচাই ত্রুটি"),
    J_ACTION_EXECUTION_FAILURE("J", "Action execution failure", "Action চালু হয়নি"),
    K_RESULT_FAILURE("K", "Result failure", "ফলাফল ব্যর্থ"),
    L_UNNECESSARY_AI("L", "Unnecessary AI Analysis", "অপ্রয়োজনে AI Analysis চলেছে"),
    M_AI_NETWORK_TIMEOUT("M", "AI/network timeout or hang", "AI/নেটওয়ার্ক টাইমআউট বা হ্যাং"),
    N_OEM_RESTRICTION("N", "OEM/background/screen-off restriction", "OEM/ব্যাকগ্রাউন্ড/স্ক্রিন-অফ সীমাবদ্ধতা"),
}

data class DiagnosticStageDetail(
    val stageName: String,
    val status: String,
    val startTimestampMs: Long = -1L,
    val endTimestampMs: Long = -1L,
    val durationMs: Long = -1L,
    val thread: String = "UNMEASURED",
    val owner: String = "UNMEASURED",
    val error: String = "NONE",
    val reason: String = "",
) {
    fun formatLine(): String {
        val start = if (startTimestampMs >= 0L) "${startTimestampMs}ms" else "UNMEASURED"
        val end = if (endTimestampMs >= 0L) "${endTimestampMs}ms" else "UNMEASURED"
        val dur = if (durationMs >= 0L) "${durationMs}ms" else "UNMEASURED"
        return "$stageName: status=$status start=$start end=$end dur=$dur thread=$thread owner=$owner err=$error" +
            if (reason.isNotBlank()) " reason=$reason" else ""
    }
}

data class DiagnosticCommandTimings(
    val wakeToMicMs: Long = -1L,
    val micToFirstAudioMs: Long = -1L,
    val micToSttReadyMs: Long = -1L,
    val sttReadyToFirstPartialMs: Long = -1L,
    val firstPartialToFinalMs: Long = -1L,
    val finalToIntentMs: Long = -1L,
    val intentToActionMs: Long = -1L,
    val actionToResultMs: Long = -1L,
    val resultToTtsMs: Long = -1L,
    val totalMs: Long = -1L,
) {
    fun formatLines(): String {
        fun f(ms: Long) = if (ms >= 0L) "${ms}ms" else "UNMEASURED"
        return buildString {
            appendLine("Wake → Mic: ${f(wakeToMicMs)}")
            appendLine("Mic → First Audio: ${f(micToFirstAudioMs)}")
            appendLine("Mic → STT Ready: ${f(micToSttReadyMs)}")
            appendLine("STT Ready → First Partial: ${f(sttReadyToFirstPartialMs)}")
            appendLine("First Partial → Final: ${f(firstPartialToFinalMs)}")
            appendLine("Final → Intent: ${f(finalToIntentMs)}")
            appendLine("Intent → Action: ${f(intentToActionMs)}")
            appendLine("Action → Result: ${f(actionToResultMs)}")
            appendLine("Result → TTS: ${f(resultToTtsMs)}")
            append("TOTAL: ${f(totalMs)}")
        }
    }
}

data class DiagnosticSessionCommandRecord(
    val commandNumber: Int,
    val scenarioId: String = "",
    val expectedPrompt: String = "",
    val userSpeechRaw: String = "",
    val trailingCommandAfterWake: String = "",
    val wakeStatus: String = "UNMEASURED",
    val wakeCutOffSuspected: Boolean = false,
    val micStatus: String = "UNMEASURED",
    val sttStatus: String = "UNMEASURED",
    val intent: String = "UNMEASURED",
    val functionName: String = "UNMEASURED",
    val target: String = "UNMEASURED",
    val actionMethod: String = "UNMEASURED",
    val actionStatus: String = "UNMEASURED",
    val resultStatus: String = "UNMEASURED",
    val ttsStatus: String = "UNMEASURED",
    val aiUsed: Boolean = false,
    val aiMustBeNoDefect: Boolean = false,
    val aiReason: String = "NOT_USED",
    val screenInteractive: Boolean = true,
    val keyguardLocked: Boolean = false,
    val bluetoothRoute: String = "UNMEASURED",
    val oemBlockReason: String = "",
    val timings: DiagnosticCommandTimings = DiagnosticCommandTimings(),
    val slowestStageLabel: String = "UNMEASURED",
    val failureClass: VoiceFailureClass = VoiceFailureClass.NONE,
    val failureNote: String = "",
    val stages: List<DiagnosticStageDetail> = emptyList(),
    val recordedAtWallMs: Long = System.currentTimeMillis(),
) {
    fun formatReportBlock(): String {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(recordedAtWallMs))
        return buildString {
            appendLine("--- COMMAND #$commandNumber ($ts) ---")
            if (expectedPrompt.isNotBlank()) appendLine("Scenario: $scenarioId | Expected='$expectedPrompt'")
            appendLine("User Speech: ${userSpeechRaw.ifBlank { "UNMEASURED" }}")
            if (trailingCommandAfterWake.isNotBlank()) {
                appendLine("After Wake: '$trailingCommandAfterWake' | CutOffSuspected=$wakeCutOffSuspected")
            } else if (wakeCutOffSuspected) {
                appendLine("CutOffSuspected=true (target keyword missing after wake phrase)")
            }
            appendLine("Wake: $wakeStatus")
            appendLine("Mic: $micStatus")
            appendLine("STT: $sttStatus")
            appendLine("Intent: $intent")
            appendLine("Function: $functionName")
            appendLine("Target: $target (method=$actionMethod)")
            appendLine("Action: $actionStatus")
            appendLine("Result: $resultStatus")
            appendLine("TTS: $ttsStatus")
            appendLine("AI USED = ${if (aiUsed) "YES" else "NO"} (reason=$aiReason${if (aiMustBeNoDefect) " | DEFECT_SHOULD_BE_NO" else ""})")
            appendLine("ScreenOn=$screenInteractive | KeyguardLocked=$keyguardLocked | Bluetooth=$bluetoothRoute")
            if (oemBlockReason.isNotBlank()) appendLine("OEM/OS Reason: $oemBlockReason")
            appendLine("Slowest Stage: $slowestStageLabel")
            appendLine("Failure Class: ${failureClass.code} (${failureClass.labelEn})${if (failureNote.isNotBlank()) " — $failureNote" else ""}")
            appendLine("[Timings]")
            appendLine(timings.formatLines())
            if (stages.isNotEmpty()) {
                appendLine("[9-Stage Trace]")
                stages.forEach { appendLine(it.formatLine()) }
            }
        }.trim()
    }
}

data class PhysicalDiagnosticScenario(
    val id: String,
    val group: String,
    val prompt: String,
    val requiresWakeWord: Boolean = false,
    val mustAvoidAi: Boolean = false,
    val expectedKeywords: List<String> = emptyList(),
)

object PhysicalDiagnosticScenarioCatalog {
    val scenarios: List<PhysicalDiagnosticScenario> = listOf(
        // Primary wake tests (#5, #6)
        PhysicalDiagnosticScenario("wake_chrome", "Wake", "Hey Shuvo Chrome খোলো", requiresWakeWord = true, mustAvoidAi = true, expectedKeywords = listOf("chrome", "ক্রোম")),
        PhysicalDiagnosticScenario("wake_youtube", "Wake", "Hey Shuvo YouTube খোলো", requiresWakeWord = true, mustAvoidAi = true, expectedKeywords = listOf("youtube", "ইউটিউব")),
        // Without wake word (#7)
        PhysicalDiagnosticScenario("manual_chrome", "Manual", "Chrome খোলো", mustAvoidAi = true, expectedKeywords = listOf("chrome", "ক্রোম")),
        // Bangla (#8)
        PhysicalDiagnosticScenario("bn_chrome", "Bangla", "ক্রোম খোলো", mustAvoidAi = true, expectedKeywords = listOf("ক্রোম", "chrome")),
        PhysicalDiagnosticScenario("bn_youtube", "Bangla", "ইউটিউব খোলো", mustAvoidAi = true, expectedKeywords = listOf("ইউটিউব", "youtube")),
        PhysicalDiagnosticScenario("bn_day", "Bangla", "আজকে কী বার", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bn_time", "Bangla", "সময় কত", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bn_vol_down", "Bangla", "ভলিউম কমাও", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bn_flash_on", "Bangla", "ফ্ল্যাশলাইট চালু করো", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bn_flash_off", "Bangla", "ফ্ল্যাশলাইট বন্ধ করো", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bn_back", "Bangla", "ব্যাক করো", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bn_home", "Bangla", "হোমে যাও", mustAvoidAi = true),
        // Banglish (#9)
        PhysicalDiagnosticScenario("bl_chrome", "Banglish", "Chrome kholo", mustAvoidAi = true, expectedKeywords = listOf("chrome")),
        PhysicalDiagnosticScenario("bl_youtube", "Banglish", "YouTube kholo", mustAvoidAi = true, expectedKeywords = listOf("youtube")),
        PhysicalDiagnosticScenario("bl_day", "Banglish", "Ajke ki bar", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bl_vol_down", "Banglish", "Volume komao", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bl_flash_on", "Banglish", "Flashlight chalu koro", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bl_back", "Banglish", "Back koro", mustAvoidAi = true),
        PhysicalDiagnosticScenario("bl_home", "Banglish", "Home e jao", mustAvoidAi = true),
        // English (#10)
        PhysicalDiagnosticScenario("en_chrome", "English", "Open Chrome", mustAvoidAi = true, expectedKeywords = listOf("chrome")),
        PhysicalDiagnosticScenario("en_youtube", "English", "Open YouTube", mustAvoidAi = true, expectedKeywords = listOf("youtube")),
        PhysicalDiagnosticScenario("en_day", "English", "What day is today", mustAvoidAi = true),
        PhysicalDiagnosticScenario("en_time", "English", "What time is it", mustAvoidAi = true),
        PhysicalDiagnosticScenario("en_vol_down", "English", "Lower the volume", mustAvoidAi = true),
        PhysicalDiagnosticScenario("en_flash_on", "English", "Turn on flashlight", mustAvoidAi = true),
        PhysicalDiagnosticScenario("en_back", "English", "Go back", mustAvoidAi = true),
        PhysicalDiagnosticScenario("en_home", "English", "Go home", mustAvoidAi = true),
        // Special real-device stress tests (#11-#16)
        PhysicalDiagnosticScenario("interrupt_stop", "Interrupt", "থামো"),
        PhysicalDiagnosticScenario("rapid_seq", "Rapid", "Chrome খোলো → Back করো → YouTube খোলো"),
        PhysicalDiagnosticScenario("screen_off", "ScreenOff", "Hey Shuvo Chrome খোলো", requiresWakeWord = true, mustAvoidAi = true, expectedKeywords = listOf("chrome", "ক্রোম")),
        PhysicalDiagnosticScenario("bt_switch", "Bluetooth", "Hey Shuvo YouTube খোলো", requiresWakeWord = true, mustAvoidAi = true, expectedKeywords = listOf("youtube", "ইউটিউব")),
        PhysicalDiagnosticScenario("ai_bt", "NoAI", "Bluetooth চালু করো", mustAvoidAi = true),
    )

    fun byId(id: String): PhysicalDiagnosticScenario? = scenarios.firstOrNull { it.id == id }
}

/**
 * Pure deterministic classifier turning real observed device telemetry into an honest A-N failure
 * code and exact bottleneck stage name (never generic "system slow").
 */
object VoiceDiagnosticClassifier {
    private val mustBeLocalPatterns = listOf(
        "আজকে কী বার", "আজকে কি বার", "ajke ki bar", "what day is today",
        "সময় কত", "সময় কত", "কয়টা বাজে", "কয়টা বাজে", "what time is it",
        "chrome খোলো", "ক্রোম খোলো", "chrome kholo", "open chrome",
        "youtube খোলো", "ইউটিউব খোলো", "youtube kholo", "open youtube",
        "ভলিউম কমাও", "volume komao", "lower the volume",
        "bluetooth চালু করো", "ব্লুটুথ চালু করো", "bluetooth chalu koro", "turn on bluetooth",
        "ফ্ল্যাশলাইট চালু করো", "ফ্ল্যাশলাইট বন্ধ করো", "flashlight chalu koro", "turn on flashlight",
        "ব্যাক করো", "back koro", "go back",
        "হোমে যাও", "home e jao", "go home",
    )

    fun isMustBeLocalNoAiCommand(rawCommand: String): Boolean {
        val norm = rawCommand
            .replace("\u09DF", "\u09AF\u09BC")
            .replace("\u09DC", "\u09A1\u09BC")
            .replace("\u09DD", "\u09A2\u09BC")
            .lowercase(Locale.ROOT)
            .replace(Regex("[.,!?।]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return mustBeLocalPatterns.any { pat ->
            val pNorm = pat.replace("\u09DF", "\u09AF\u09BC").lowercase(Locale.ROOT)
            norm == pNorm || norm.contains(pNorm)
        }
    }

    fun detectWakePrefixCutOff(
        expectedKeywords: List<String>,
        userSpeechRaw: String,
        trailingCommandAfterWake: String,
    ): Boolean {
        if (expectedKeywords.isEmpty()) return false
        val hay = trailingCommandAfterWake.ifBlank { userSpeechRaw }.lowercase(Locale.ROOT)
        if (hay.isBlank()) return true
        return expectedKeywords.none { kw -> hay.contains(kw.lowercase(Locale.ROOT)) }
    }

    fun findSlowestStage(t: DiagnosticCommandTimings): String {
        val sttTotal = when {
            t.micToSttReadyMs >= 0L && t.sttReadyToFirstPartialMs >= 0L && t.firstPartialToFinalMs >= 0L ->
                t.micToSttReadyMs + t.sttReadyToFirstPartialMs + t.firstPartialToFinalMs
            t.micToSttReadyMs >= 0L && t.firstPartialToFinalMs >= 0L -> t.micToSttReadyMs + t.firstPartialToFinalMs
            t.firstPartialToFinalMs >= 0L -> t.firstPartialToFinalMs
            else -> -1L
        }
        val candidates = listOf(
            "Wake→Mic" to t.wakeToMicMs,
            "STT" to sttTotal,
            "Intent" to t.finalToIntentMs,
            "Action" to t.intentToActionMs,
            "Result" to t.actionToResultMs,
            "TTS" to t.resultToTtsMs,
        ).filter { it.second >= 0L }
        val top = candidates.maxByOrNull { it.second } ?: return "UNMEASURED"
        return "${top.first}=${top.second}ms"
    }

    fun classify(
        wakeStatus: String,
        micStatus: String,
        sttStatus: String,
        intent: String = "UNMEASURED",
        securityStatus: String = "UNMEASURED",
        actionStatus: String,
        resultStatus: String,
        ttsStatus: String,
        aiUsed: Boolean,
        aiMustBeNoDefect: Boolean,
        aiReason: String = "",
        wakeCutOffSuspected: Boolean,
        oemBlockReason: String,
        wrongTargetNote: String = "",
        wrongFunctionNote: String = "",
        securityFailureNote: String = "",
    ): Pair<VoiceFailureClass, String> {
        val sttUpper = sttStatus.uppercase(Locale.ROOT)
        val isSttStartFail = sttUpper.contains("UNAVAILABLE") ||
            sttUpper.contains("READY_TIMEOUT") ||
            sttUpper.contains("EXCEPTION") ||
            sttUpper.contains("BUSY") ||
            sttUpper.contains("CLIENT") ||
            sttUpper.contains("NO_PERM")
        val isSttRecFail = sttUpper.startsWith("ERROR") ||
            sttUpper.startsWith("ERR_") ||
            sttUpper.startsWith("FAILED")
        val aiReasonLower = aiReason.lowercase(Locale.ROOT)
        val isAiTimeoutOrHang = aiReasonLower.contains("timeout") ||
            aiReasonLower.contains("watchdog") ||
            aiReasonLower.contains("network_io_error") ||
            aiReasonLower.contains("offline") ||
            aiReasonLower.contains("hang")

        return when {
            oemBlockReason.isNotBlank() && (
                oemBlockReason.contains("screen_off", ignoreCase = true) ||
                    oemBlockReason.contains("keyguard", ignoreCase = true) ||
                    oemBlockReason.contains("bal_restriction", ignoreCase = true) ||
                    oemBlockReason.contains("fgs_start_not_allowed", ignoreCase = true) ||
                    oemBlockReason.contains("android_fgs_timeout", ignoreCase = true)
                ) -> VoiceFailureClass.N_OEM_RESTRICTION to oemBlockReason
            wakeStatus.startsWith("NOT_DETECTED", ignoreCase = true) || wakeStatus.startsWith("FAILED", ignoreCase = true) ->
                VoiceFailureClass.A_WAKE_FAILURE to wakeStatus
            micStatus.startsWith("FAILED", ignoreCase = true) || micStatus.contains("missing", ignoreCase = true) ->
                VoiceFailureClass.B_MIC_ACQUISITION_FAILURE to micStatus
            isSttStartFail ->
                VoiceFailureClass.C_STT_START_FAILURE to sttStatus
            wakeCutOffSuspected ->
                VoiceFailureClass.D_SPEECH_CUTOFF to "expected_keyword_missing_after_wake"
            isSttRecFail ->
                VoiceFailureClass.E_STT_RECOGNITION_FAILURE to sttStatus
            aiUsed && aiMustBeNoDefect ->
                VoiceFailureClass.L_UNNECESSARY_AI to "local_command_hit_cloud_ai"
            isAiTimeoutOrHang ->
                VoiceFailureClass.M_AI_NETWORK_TIMEOUT to aiReason
            intent.equals("UNRESOLVED", ignoreCase = true) || intent.equals("PARSE_FAILED", ignoreCase = true) ->
                VoiceFailureClass.F_INTENT_PARSING_FAILURE to intent
            wrongFunctionNote.isNotBlank() ->
                VoiceFailureClass.G_WRONG_FUNCTION to wrongFunctionNote
            wrongTargetNote.isNotBlank() ->
                VoiceFailureClass.H_WRONG_TARGET to wrongTargetNote
            securityFailureNote.isNotBlank() || securityStatus.startsWith("ERROR", ignoreCase = true) ->
                VoiceFailureClass.I_SECURITY_RISK_FAILURE to securityFailureNote.ifBlank { securityStatus }
            actionStatus.equals("Failed", ignoreCase = true) || actionStatus.equals("NOT_FOUND", ignoreCase = true) ->
                VoiceFailureClass.J_ACTION_EXECUTION_FAILURE to actionStatus
            resultStatus.equals("Failure", ignoreCase = true) || ttsStatus.startsWith("Error", ignoreCase = true) || ttsStatus.contains("BLOCKED", ignoreCase = true) ->
                VoiceFailureClass.K_RESULT_FAILURE to (if (resultStatus.equals("Failure", true)) resultStatus else ttsStatus)
            else -> VoiceFailureClass.NONE to ""
        }
    }

    fun buildCanonicalNineStages(
        wakeStatus: String,
        micStatus: String,
        sttStatus: String,
        intent: String,
        target: String,
        securityStatus: String,
        actionStatus: String,
        resultStatus: String,
        ttsStatus: String,
        timings: DiagnosticCommandTimings,
        traceEntries: List<VoiceTraceEntry>,
        errorNote: String = "",
        oemBlockReason: String = "",
    ): List<DiagnosticStageDetail> {
        fun firstEntry(vararg stages: VoicePipelineStage): VoiceTraceEntry? =
            traceEntries.firstOrNull { it.stage in stages }
        fun lastEntry(vararg stages: VoicePipelineStage): VoiceTraceEntry? =
            traceEntries.lastOrNull { it.stage in stages }

        fun detail(
            name: String,
            status: String,
            explicitDurMs: Long,
            startEntry: VoiceTraceEntry?,
            endEntry: VoiceTraceEntry?,
            err: String = "NONE",
            reason: String = "",
        ): DiagnosticStageDetail {
            val startTs = startEntry?.timestampMs ?: -1L
            val endTs = endEntry?.timestampMs ?: -1L
            val computedDur = when {
                explicitDurMs >= 0L -> explicitDurMs
                startTs >= 0L && endTs >= startTs -> endTs - startTs
                else -> -1L
            }
            val meta = endEntry ?: startEntry
            return DiagnosticStageDetail(
                stageName = name,
                status = status,
                startTimestampMs = startTs,
                endTimestampMs = endTs,
                durationMs = computedDur,
                thread = meta?.threadName?.ifBlank { "UNMEASURED" } ?: "UNMEASURED",
                owner = meta?.owner?.ifBlank { "UNMEASURED" } ?: "UNMEASURED",
                error = meta?.errorCode?.ifBlank { err } ?: err,
                reason = reason.ifBlank { meta?.cancelReason.orEmpty().ifBlank { meta?.detail.orEmpty() } },
            )
        }

        val errEntry = lastEntry(VoicePipelineStage.ERROR)
        val wakeStart = firstEntry(VoicePipelineStage.WAKE_DETECTED)
        val micStart = firstEntry(VoicePipelineStage.MIC_START, VoicePipelineStage.LISTENING_STARTED)
        val micEnd = lastEntry(VoicePipelineStage.FIRST_AUDIO, VoicePipelineStage.AUDIO_RECEIVED, VoicePipelineStage.SPEECH_STARTED)
        val sttStart = firstEntry(VoicePipelineStage.STT_READY, VoicePipelineStage.READY_FOR_SPEECH)
        val sttEnd = lastEntry(VoicePipelineStage.FINAL_RESULT, VoicePipelineStage.FINAL_RECEIVED)
            ?: if (sttStatus.startsWith("ERR", true)) errEntry else null
        val intentStart = firstEntry(VoicePipelineStage.PROCESSING_STARTED, VoicePipelineStage.NORMALIZATION_DONE)
        val intentEnd = lastEntry(VoicePipelineStage.INTENT_DONE, VoicePipelineStage.PROCESSING_COMPLETED)
        val targetEntry = lastEntry(VoicePipelineStage.TARGET_DONE)
        val secEntry = lastEntry(VoicePipelineStage.SECURITY_DONE)
        val actStart = firstEntry(VoicePipelineStage.ACTION_START, VoicePipelineStage.ACTION_STARTED)
        val actEnd = lastEntry(VoicePipelineStage.ACTION_DONE, VoicePipelineStage.ACTION_COMPLETED)
        val resEnd = lastEntry(VoicePipelineStage.VERIFICATION_DONE, VoicePipelineStage.ACTION_COMPLETED)
        val ttsStart = firstEntry(VoicePipelineStage.TTS_START, VoicePipelineStage.TTS_STARTED)
        val ttsEnd = lastEntry(VoicePipelineStage.TTS_DONE, VoicePipelineStage.TTS_COMPLETED)

        return listOf(
            detail("WAKE", wakeStatus, timings.wakeToMicMs, wakeStart, micStart, reason = oemBlockReason),
            detail("MIC", micStatus, timings.micToFirstAudioMs, micStart, micEnd),
            detail(
                "STT",
                sttStatus,
                timings.firstPartialToFinalMs,
                sttStart,
                sttEnd,
                err = if (sttStatus.startsWith("ERR", true)) sttStatus else "NONE",
            ),
            detail("INTENT", intent, timings.finalToIntentMs, intentStart, intentEnd),
            detail("TARGET", target, -1L, intentEnd, targetEntry),
            detail("SECURITY", securityStatus, -1L, targetEntry, secEntry),
            detail(
                "ACTION",
                actionStatus,
                timings.intentToActionMs,
                actStart,
                actEnd,
                err = if (actionStatus.equals("Failed", true)) errorNote.ifBlank { "ACTION_FAILED" } else "NONE",
            ),
            detail("RESULT", resultStatus, timings.actionToResultMs, actEnd, resEnd),
            detail(
                "TTS",
                ttsStatus,
                timings.resultToTtsMs,
                ttsStart,
                ttsEnd,
                err = if (ttsStatus.startsWith("Error", true)) ttsStatus else "NONE",
            ),
        )
    }
}

/**
 * Thread-safe, RAM-only session recorder for real physical-device verification.
 * Never persists audio/commands to disk and never bypasses security or risk checks.
 */
class PhysicalDiagnosticSessionManager(
    private val maxRecords: Int = 50,
) {
    private val lock = Any()
    private var active: Boolean = false
    private var startedAtWallMs: Long = 0L
    private var selectedScenarioId: String = ""
    private var nextCommandNumber: Int = 1
    private val records = mutableListOf<DiagnosticSessionCommandRecord>()

    fun isActive(): Boolean = synchronized(lock) { active }
    fun startedAtWallMs(): Long = synchronized(lock) { startedAtWallMs }
    fun selectedScenarioId(): String = synchronized(lock) { selectedScenarioId }
    fun recordsSnapshot(): List<DiagnosticSessionCommandRecord> = synchronized(lock) { records.toList() }

    fun startSession(nowWallMs: Long = System.currentTimeMillis()) = synchronized(lock) {
        active = true
        startedAtWallMs = nowWallMs
        nextCommandNumber = 1
        records.clear()
    }

    fun stopSession() = synchronized(lock) {
        active = false
    }

    fun clearSession() = synchronized(lock) {
        records.clear()
        nextCommandNumber = 1
    }

    fun selectScenario(id: String?) = synchronized(lock) {
        selectedScenarioId = id.orEmpty()
    }

    fun recordCommand(
        userSpeechRaw: String,
        trailingCommandAfterWake: String = "",
        wakeStatus: String,
        micStatus: String,
        sttStatus: String,
        intent: String,
        functionName: String,
        target: String,
        actionMethod: String,
        securityStatus: String,
        actionStatus: String,
        resultStatus: String,
        ttsStatus: String,
        aiUsed: Boolean,
        aiReason: String,
        screenInteractive: Boolean,
        keyguardLocked: Boolean,
        bluetoothRoute: String,
        oemBlockReason: String,
        timings: DiagnosticCommandTimings,
        traceEntries: List<VoiceTraceEntry>,
        errorNote: String = "",
        raceDetected: Boolean = false,
        nowWallMs: Long = System.currentTimeMillis(),
    ): DiagnosticSessionCommandRecord? = synchronized(lock) {
        if (!active) return null
        val scenario = PhysicalDiagnosticScenarioCatalog.byId(selectedScenarioId)
        val cutOff = if (scenario != null && scenario.requiresWakeWord) {
            VoiceDiagnosticClassifier.detectWakePrefixCutOff(
                expectedKeywords = scenario.expectedKeywords,
                userSpeechRaw = userSpeechRaw,
                trailingCommandAfterWake = trailingCommandAfterWake,
            )
        } else {
            false
        }
        val mustBeLocal = (scenario?.mustAvoidAi == true) ||
            VoiceDiagnosticClassifier.isMustBeLocalNoAiCommand(userSpeechRaw.ifBlank { trailingCommandAfterWake })
        val aiDefect = aiUsed && mustBeLocal
        val (failClass, failNote) = VoiceDiagnosticClassifier.classify(
            wakeStatus = wakeStatus,
            micStatus = micStatus,
            sttStatus = sttStatus,
            intent = intent,
            securityStatus = securityStatus,
            actionStatus = actionStatus,
            resultStatus = resultStatus,
            ttsStatus = ttsStatus,
            aiUsed = aiUsed,
            aiMustBeNoDefect = aiDefect,
            aiReason = aiReason,
            wakeCutOffSuspected = cutOff,
            oemBlockReason = oemBlockReason,
        )
        val stages = VoiceDiagnosticClassifier.buildCanonicalNineStages(
            wakeStatus = wakeStatus,
            micStatus = micStatus,
            sttStatus = sttStatus,
            intent = intent,
            target = target,
            securityStatus = securityStatus,
            actionStatus = actionStatus,
            resultStatus = resultStatus,
            ttsStatus = ttsStatus,
            timings = timings,
            traceEntries = traceEntries,
            errorNote = errorNote,
            oemBlockReason = oemBlockReason,
        )
        val rec = DiagnosticSessionCommandRecord(
            commandNumber = nextCommandNumber++,
            scenarioId = scenario?.id.orEmpty(),
            expectedPrompt = scenario?.prompt.orEmpty(),
            userSpeechRaw = userSpeechRaw,
            trailingCommandAfterWake = trailingCommandAfterWake,
            wakeStatus = wakeStatus,
            wakeCutOffSuspected = cutOff,
            micStatus = micStatus,
            sttStatus = sttStatus,
            intent = intent,
            functionName = functionName,
            target = target,
            actionMethod = actionMethod,
            actionStatus = actionStatus,
            resultStatus = resultStatus,
            ttsStatus = ttsStatus,
            aiUsed = aiUsed,
            aiMustBeNoDefect = aiDefect,
            aiReason = aiReason,
            screenInteractive = screenInteractive,
            keyguardLocked = keyguardLocked,
            bluetoothRoute = bluetoothRoute,
            oemBlockReason = oemBlockReason,
            timings = timings,
            slowestStageLabel = VoiceDiagnosticClassifier.findSlowestStage(timings),
            failureClass = failClass,
            failureNote = failNote,
            stages = stages,
            recordedAtWallMs = nowWallMs,
        )
        if (records.size >= maxRecords) records.removeAt(0)
        records.add(rec)
        rec
    }

    fun buildSessionReport(
        probe: DeviceLifecycleProbeSnapshot,
        wakeTelemetry: HandsFreeDiagnosticTelemetry,
        ttsInventory: TtsVoiceInventorySummary,
        nowWallMs: Long = System.currentTimeMillis(),
    ): String = synchronized(lock) {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowWallMs))
        buildString {
            appendLine("=== Shuvo AI Physical Device Diagnostic Session ===")
            appendLine("Generated: $ts | SessionActive=$active | RecordedCommands=${records.size}")
            appendLine("Device: ${probe.manufacturer} ${probe.model} (API ${probe.sdkInt})")
            appendLine("WakeStage1: ${wakeTelemetry.wakeDetectorType} | NeuralModelBundled=false")
            appendLine("PreRoll: ${wakeTelemetry.lastPreRollMs}ms (${wakeTelemetry.lastPreRollDeliveryMode})")
            appendLine("Permissions: Mic=${probe.hasMicPermission} Notif=${probe.hasNotificationPermission} A11y=${probe.accessibilityConnected} OptFree=${probe.ignoringBatteryOptimizations}")
            appendLine("ScreenOn=${probe.isInteractive} KeyguardLocked=${probe.isKeyguardLocked} Doze=${probe.isDeviceIdleMode} BT=${probe.bluetoothRouteMode.name}")
            appendLine("TTSReady=${ttsInventory.ttsReady} BanglaVoices=${ttsInventory.banglaVoices} Selected='${ttsInventory.selectedVoiceName}'")
            if (wakeTelemetry.lastWakeDispatchReason.isNotBlank()) {
                appendLine("LastWakeDispatchReason: ${wakeTelemetry.lastWakeDispatchReason}")
            }
            appendLine("StatusNote: Any unmeasured value is UNMEASURED / NOT VERIFIED (no simulated results).")
            appendLine()
            if (records.isEmpty()) {
                append("No commands recorded yet in this session — UNMEASURED / NOT VERIFIED.")
            } else {
                records.forEachIndexed { idx, rec ->
                    if (idx > 0) appendLine("\n")
                    append(rec.formatReportBlock())
                }
            }
        }.trim()
    }
}
