package com.example.core

/**
 * Calibrated real-device Voice timing parameters balancing:
 * - Patient listening BEFORE user speaks (no premature cutoff when pausing 1-5s to think)
 * - Natural pause tolerance MID-sentence (no cutoff during compound/Bangla speech)
 * - Crisp post-speech dispatch (no unnecessary 5-second delay after command ends)
 */
data class VoiceTimingConfig(
    val minListeningMillis: Long = DEFAULT_MIN_LISTENING_MS,
    val maxListeningMillis: Long = DEFAULT_MAX_LISTENING_MS,
    val completeSilenceMillis: Long = DEFAULT_COMPLETE_SILENCE_MS,
    val possiblyCompleteSilenceMillis: Long = DEFAULT_POSSIBLY_COMPLETE_MS,
    val postSpeechPatienceMillis: Long = DEFAULT_POST_SPEECH_PATIENCE_MS,
    val maxPreSpeechRearms: Int = DEFAULT_MAX_PRE_SPEECH_REARMS,
    val preSpeechPatienceBudgetMs: Long = DEFAULT_PRE_SPEECH_PATIENCE_MS,
    val maxCommandChars: Int = DEFAULT_MAX_COMMAND_CHARS,
    val speakerEchoGuardMs: Long = DEFAULT_SPEAKER_ECHO_GUARD_MS,
    val relistenDecayGuardMs: Long = DEFAULT_RELISTEN_DECAY_GUARD_MS,
    val busyRetryDelayMs: Long = DEFAULT_BUSY_RETRY_DELAY_MS,
    val localeRetryDelayMs: Long = DEFAULT_LOCALE_RETRY_DELAY_MS,
    val duplicateFinalWindowMs: Long = DEFAULT_DUPLICATE_FINAL_WINDOW_MS,
    val preSpeechRearmDelayMs: Long = DEFAULT_PRE_SPEECH_REARM_DELAY_MS,
) {
    companion object {
        const val MIN_REQUIRED_POST_SPEECH_PATIENCE_MS = 4_000L
        const val MAX_ALLOWED_POST_SPEECH_PATIENCE_MS = 10_000L
        const val MIN_CONTINUATION_MS = 1_500L
        const val MAX_CONTINUATION_MS = 5_000L
        const val MIN_FEMALE_PITCH = 0.98f
        const val MAX_FEMALE_PITCH = 1.15f
        const val DEFAULT_MIN_LISTENING_MS = 10_000L
        const val DEFAULT_MAX_LISTENING_MS = 60_000L
        const val DEFAULT_COMPLETE_SILENCE_MS = 4_000L
        const val DEFAULT_POSSIBLY_COMPLETE_MS = 2_500L
        const val DEFAULT_POST_SPEECH_PATIENCE_MS = 4_000L
        const val DEFAULT_MAX_PRE_SPEECH_REARMS = 2
        const val DEFAULT_PRE_SPEECH_PATIENCE_MS = 15_000L
        const val DEFAULT_MAX_COMMAND_CHARS = 500
        const val DEFAULT_MAX_COMPOUND_STEPS = 20
        const val DEFAULT_SPEAKER_ECHO_GUARD_MS = 220L
        const val DEFAULT_RELISTEN_DECAY_GUARD_MS = 300L
        const val DEFAULT_BUSY_RETRY_DELAY_MS = 200L
        const val DEFAULT_LOCALE_RETRY_DELAY_MS = 80L
        const val DEFAULT_DUPLICATE_FINAL_WINDOW_MS = 700L
        const val DEFAULT_PRE_SPEECH_REARM_DELAY_MS = 60L
    }
}

enum class VoicePipelineStage {
    SESSION_CREATED,
    WAKE_DETECTED,
    MIC_START,
    FIRST_AUDIO,
    STT_READY,
    PARTIAL_RESULT,
    FINAL_RESULT,
    NORMALIZATION_DONE,
    INTENT_DONE,
    TARGET_DONE,
    SECURITY_DONE,
    ACTION_START,
    ACTION_DONE,
    VERIFICATION_DONE,
    TTS_START,
    TTS_DONE,
    // Legacy aliases retained for full compatibility with existing callers/tests
    LISTENING_STARTED,
    READY_FOR_SPEECH,
    AUDIO_RECEIVED,
    SPEECH_STARTED,
    FIRST_PARTIAL,
    PARTIAL_UPDATED,
    SILENCE_DETECTED,
    END_OF_SPEECH,
    PRE_SPEECH_REARM,
    FINAL_RECEIVED,
    LISTENING_STOPPED,
    PROCESSING_STARTED,
    PROCESSING_COMPLETED,
    ACTION_STARTED,
    ACTION_COMPLETED,
    TTS_STARTED,
    TTS_COMPLETED,
    LISTENING_RESUMED,
    CANCELLED,
    ERROR,
}

/**
 * Deterministic single-owner microphone & voice execution state machine:
 * IDLE -> WAKE_LISTENING -> WAKE_DETECTED -> STT_HANDOFF -> COMMAND_LISTENING -> PROCESSING -> EXECUTING -> TTS -> IDLE
 * Guarantees two owners can never claim the hardware microphone simultaneously.
 */
enum class MicOwnershipState {
    IDLE,
    WAKE_LISTENING,
    WAKE_DETECTED,
    STT_HANDOFF,
    COMMAND_LISTENING,
    PROCESSING,
    EXECUTING,
    TTS,
}

data class MicTransitionRecord(
    val epoch: Long,
    val fromState: MicOwnershipState,
    val toState: MicOwnershipState,
    val oldOwner: String,
    val newOwner: String,
    val enterTimestampMs: Long,
    val exitTimestampMs: Long,
    val durationMs: Long,
    val threadName: String,
    val reason: String = "",
    val errorCode: String = "",
) {
    fun formatLogLine(): String =
        "#$epoch $oldOwner → $newOwner ($fromState→$toState) " +
            "dur=${durationMs}ms thread=$threadName" +
            (if (reason.isNotBlank()) " reason=$reason" else "") +
            (if (errorCode.isNotBlank()) " err=$errorCode" else "")
}

class MicOwnershipCoordinator(
    private val clockMs: () -> Long = {
        runCatching { android.os.SystemClock.elapsedRealtime() }.getOrElse { System.nanoTime() / 1_000_000L }
    },
    private val maxTransitions: Int = 64,
) {
    private val lock = Any()
    private var state: MicOwnershipState = MicOwnershipState.IDLE
    private var ownerTag: String = "none"
    private var epoch: Long = 0L
    private var stateEnteredAtMs: Long = clockMs()
    private val transitions = ArrayDeque<MicTransitionRecord>()

    private val allowed: Map<MicOwnershipState, Set<MicOwnershipState>> = mapOf(
        MicOwnershipState.IDLE to setOf(
            MicOwnershipState.IDLE,
            MicOwnershipState.WAKE_LISTENING,
            MicOwnershipState.WAKE_DETECTED,
            MicOwnershipState.STT_HANDOFF,
            MicOwnershipState.COMMAND_LISTENING,
            MicOwnershipState.PROCESSING,
            MicOwnershipState.TTS,
        ),
        MicOwnershipState.WAKE_LISTENING to setOf(
            MicOwnershipState.WAKE_LISTENING,
            MicOwnershipState.WAKE_DETECTED,
            MicOwnershipState.STT_HANDOFF,
            MicOwnershipState.IDLE,
        ),
        MicOwnershipState.WAKE_DETECTED to setOf(
            MicOwnershipState.WAKE_DETECTED,
            MicOwnershipState.STT_HANDOFF,
            MicOwnershipState.WAKE_LISTENING,
            MicOwnershipState.IDLE,
        ),
        MicOwnershipState.STT_HANDOFF to setOf(
            MicOwnershipState.STT_HANDOFF,
            MicOwnershipState.COMMAND_LISTENING,
            MicOwnershipState.WAKE_LISTENING,
            MicOwnershipState.IDLE,
        ),
        MicOwnershipState.COMMAND_LISTENING to setOf(
            MicOwnershipState.COMMAND_LISTENING,
            MicOwnershipState.PROCESSING,
            MicOwnershipState.IDLE,
        ),
        MicOwnershipState.PROCESSING to setOf(
            MicOwnershipState.PROCESSING,
            MicOwnershipState.EXECUTING,
            MicOwnershipState.TTS,
            MicOwnershipState.COMMAND_LISTENING,
            MicOwnershipState.IDLE,
        ),
        MicOwnershipState.EXECUTING to setOf(
            MicOwnershipState.EXECUTING,
            MicOwnershipState.TTS,
            MicOwnershipState.IDLE,
        ),
        MicOwnershipState.TTS to setOf(
            MicOwnershipState.TTS,
            MicOwnershipState.IDLE,
            MicOwnershipState.WAKE_LISTENING,
            MicOwnershipState.COMMAND_LISTENING,
        ),
    )

    fun current(): MicOwnershipState = synchronized(lock) { state }
    fun currentOwner(): String = synchronized(lock) { ownerTag }
    fun previousOwner(): String = synchronized(lock) { transitions.lastOrNull()?.oldOwner ?: "none" }
    fun lastTransition(): MicTransitionRecord? = synchronized(lock) { transitions.lastOrNull() }
    fun currentEpoch(): Long = synchronized(lock) { epoch }
    fun recentTransitions(): List<MicTransitionRecord> = synchronized(lock) { transitions.toList() }

    fun formatTransitionLog(): String = synchronized(lock) {
        if (transitions.isEmpty()) return "UNMEASURED"
        transitions.takeLast(12).joinToString("\n") { it.formatLogLine() }
    }

    fun tryTransition(
        target: MicOwnershipState,
        owner: String,
        reason: String = "",
        errorCode: String = "",
    ): Long? = synchronized(lock) {
        if (allowed[state]?.contains(target) != true) return null
        if (target == MicOwnershipState.COMMAND_LISTENING &&
            state == MicOwnershipState.COMMAND_LISTENING &&
            ownerTag != owner
        ) {
            return null
        }
        val now = clockMs()
        val prevState = state
        val prevOwner = ownerTag
        val prevEnter = stateEnteredAtMs
        state = target
        ownerTag = owner
        stateEnteredAtMs = now
        epoch += 1L
        appendTransitionLocked(
            MicTransitionRecord(
                epoch = epoch,
                fromState = prevState,
                toState = target,
                oldOwner = prevOwner,
                newOwner = owner,
                enterTimestampMs = prevEnter,
                exitTimestampMs = now,
                durationMs = (now - prevEnter).coerceAtLeast(0L),
                threadName = Thread.currentThread().name,
                reason = reason,
                errorCode = errorCode,
            )
        )
        epoch
    }

    fun forceReset(
        owner: String = "reset",
        reason: String = "force_reset",
        errorCode: String = "",
    ): Long = synchronized(lock) {
        val now = clockMs()
        val prevState = state
        val prevOwner = ownerTag
        val prevEnter = stateEnteredAtMs
        state = MicOwnershipState.IDLE
        ownerTag = owner
        stateEnteredAtMs = now
        epoch += 1L
        appendTransitionLocked(
            MicTransitionRecord(
                epoch = epoch,
                fromState = prevState,
                toState = MicOwnershipState.IDLE,
                oldOwner = prevOwner,
                newOwner = owner,
                enterTimestampMs = prevEnter,
                exitTimestampMs = now,
                durationMs = (now - prevEnter).coerceAtLeast(0L),
                threadName = Thread.currentThread().name,
                reason = reason,
                errorCode = errorCode,
            )
        )
        epoch
    }

    private fun appendTransitionLocked(record: MicTransitionRecord) {
        if (transitions.size >= maxTransitions) transitions.removeFirst()
        transitions.addLast(record)
    }
}

data class VoiceTraceEntry(
    val sessionId: Long,
    val stage: VoicePipelineStage,
    val timestampMs: Long,
    val detail: String = "",
    val threadName: String = "",
    val owner: String = "",
    val cancelReason: String = "",
    val errorCode: String = "",
)

data class VoiceChainTimingSnapshot(
    val sessionId: Long = 0L,
    val wakeToMicStartMs: Long = -1L,
    val micStartToFirstAudioMs: Long = -1L,
    val micStartToSttReadyMs: Long = -1L,
    val sttReadyToPartialMs: Long = -1L,
    val firstPartialToFinalMs: Long = -1L,
    val sttReadyToFinalMs: Long = -1L,
    val finalToNormMs: Long = -1L,
    val normToIntentMs: Long = -1L,
    val finalToIntentMs: Long = -1L,
    val intentToTargetMs: Long = -1L,
    val targetToSecurityMs: Long = -1L,
    val securityToActionStartMs: Long = -1L,
    val intentToActionStartMs: Long = -1L,
    val actionStartToDoneMs: Long = -1L,
    val actionToVerifyMs: Long = -1L,
    val verifyToTtsStartMs: Long = -1L,
    val ttsStartToDoneMs: Long = -1L,
    val finalToActionStartMs: Long = -1L,
    val totalEndToEndMs: Long = -1L,
) {
    fun formatLines(): String {
        fun f(ms: Long) = if (ms >= 0L) "${ms}ms" else "UNMEASURED"
        return buildString {
            appendLine("WAKE_DETECTED→MIC_START: ${f(wakeToMicStartMs)}")
            appendLine("MIC_START→FIRST_AUDIO: ${f(micStartToFirstAudioMs)}")
            appendLine("MIC_START→STT_READY: ${f(micStartToSttReadyMs)}")
            appendLine("STT_READY→FIRST_PARTIAL: ${f(sttReadyToPartialMs)}")
            appendLine("FIRST_PARTIAL→FINAL_RESULT: ${f(firstPartialToFinalMs)}")
            appendLine("STT_READY→FINAL_RESULT: ${f(sttReadyToFinalMs)}")
            appendLine("FINAL→NORMALIZATION_DONE: ${f(finalToNormMs)}")
            appendLine("NORMALIZATION→INTENT_DONE: ${f(normToIntentMs)}")
            appendLine("FINAL→INTENT_DONE: ${f(finalToIntentMs)}")
            appendLine("INTENT→TARGET_DONE: ${f(intentToTargetMs)}")
            appendLine("TARGET→SECURITY_DONE: ${f(targetToSecurityMs)}")
            appendLine("SECURITY→ACTION_START: ${f(securityToActionStartMs)}")
            appendLine("INTENT→ACTION_START: ${f(intentToActionStartMs)}")
            appendLine("ACTION_START→ACTION_DONE: ${f(actionStartToDoneMs)}")
            appendLine("ACTION_DONE→VERIFICATION_DONE: ${f(actionToVerifyMs)}")
            appendLine("VERIFICATION→TTS_START: ${f(verifyToTtsStartMs)}")
            appendLine("TTS_START→TTS_DONE: ${f(ttsStartToDoneMs)}")
            appendLine("FINAL→ACTION_START (target ≤100ms): ${f(finalToActionStartMs)}")
            append("TOTAL END-TO-END: ${f(totalEndToEndMs)}")
        }
    }
}

data class VoicePipelineSummary(
    val sessionId: Long,
    val startToReadyMs: Long,
    val readyToSpeechMs: Long,
    val endOfSpeechToFinalMs: Long,
    val finalToProcessEndMs: Long,
    val processEndToActionEndMs: Long,
    val totalPostSpeechSoftwareMs: Long,
    val preSpeechRearms: Int,
    val events: List<VoiceTraceEntry>,
    val chain: VoiceChainTimingSnapshot = VoiceChainTimingSnapshot(sessionId = sessionId),
) {
    fun formatLogLine(): String =
        "session=$sessionId startToReady=${startToReadyMs}ms readyToSpeech=${readyToSpeechMs}ms " +
            "eosToFinal=${endOfSpeechToFinalMs}ms parse=${finalToProcessEndMs}ms " +
            "action=${processEndToActionEndMs}ms finalToAct=${chain.finalToActionStartMs}ms " +
            "postSpeechTotal=${totalPostSpeechSoftwareMs}ms rearms=$preSpeechRearms events=${events.size}"
}

/**
 * Thread-safe monotonic voice session tracer for exact latency & state-transition diagnostics.
 */
class VoiceTraceRecorder(
    private val clockMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val maxRetainedEvents: Int = 128,
) {
    private val lock = Any()
    private var activeSessionId: Long = 0L
    private val entries = ArrayDeque<VoiceTraceEntry>()
    private var preSpeechRearms: Int = 0

    fun beginSession(sessionId: Long, detail: String = "", owner: String = "voice_controller") = synchronized(lock) {
        activeSessionId = sessionId
        entries.clear()
        preSpeechRearms = 0
        appendLocked(sessionId, VoicePipelineStage.SESSION_CREATED, detail, owner, "", "")
    }

    fun mark(
        sessionId: Long,
        stage: VoicePipelineStage,
        detail: String = "",
        owner: String = "",
        cancelReason: String = "",
        errorCode: String = "",
    ) {
        synchronized(lock) {
            if (sessionId != 0L && activeSessionId != 0L && sessionId != activeSessionId) return
            if (stage == VoicePipelineStage.PRE_SPEECH_REARM) preSpeechRearms += 1
            appendLocked(if (sessionId == 0L) activeSessionId else sessionId, stage, detail, owner, cancelReason, errorCode)
        }
    }

    fun markCurrent(
        stage: VoicePipelineStage,
        detail: String = "",
        owner: String = "",
        cancelReason: String = "",
        errorCode: String = "",
    ) {
        synchronized(lock) {
            if (activeSessionId == 0L) return
            if (stage == VoicePipelineStage.PRE_SPEECH_REARM) preSpeechRearms += 1
            appendLocked(activeSessionId, stage, detail, owner, cancelReason, errorCode)
        }
    }

    fun snapshot(): List<VoiceTraceEntry> = synchronized(lock) { entries.toList() }

    fun summarize(): VoicePipelineSummary = synchronized(lock) {
        fun firstTime(vararg stages: VoicePipelineStage): Long? {
            for (s in stages) {
                val hit = entries.firstOrNull { it.stage == s }?.timestampMs
                if (hit != null) return hit
            }
            return null
        }
        fun delta(from: Long?, to: Long?): Long {
            if (from == null || to == null || to < from) return -1L
            return to - from
        }
        val tWake = firstTime(VoicePipelineStage.WAKE_DETECTED)
        val tMic = firstTime(VoicePipelineStage.MIC_START, VoicePipelineStage.LISTENING_STARTED)
        val tAudio = firstTime(VoicePipelineStage.FIRST_AUDIO, VoicePipelineStage.AUDIO_RECEIVED, VoicePipelineStage.SPEECH_STARTED)
        val tReady = firstTime(VoicePipelineStage.STT_READY, VoicePipelineStage.READY_FOR_SPEECH)
        val tSpeech = firstTime(VoicePipelineStage.SPEECH_STARTED)
        val tPartial = firstTime(VoicePipelineStage.FIRST_PARTIAL, VoicePipelineStage.PARTIAL_RESULT)
        val tEos = firstTime(VoicePipelineStage.END_OF_SPEECH)
        val tFinal = firstTime(VoicePipelineStage.FINAL_RESULT, VoicePipelineStage.FINAL_RECEIVED)
        val tNorm = firstTime(VoicePipelineStage.NORMALIZATION_DONE)
        val tIntent = firstTime(VoicePipelineStage.INTENT_DONE, VoicePipelineStage.PROCESSING_COMPLETED)
        val tTarget = firstTime(VoicePipelineStage.TARGET_DONE)
        val tSec = firstTime(VoicePipelineStage.SECURITY_DONE)
        val tActStart = firstTime(VoicePipelineStage.ACTION_START, VoicePipelineStage.ACTION_STARTED)
        val tActDone = firstTime(VoicePipelineStage.ACTION_DONE, VoicePipelineStage.ACTION_COMPLETED)
        val tVerify = firstTime(VoicePipelineStage.VERIFICATION_DONE)
        val tTtsStart = firstTime(VoicePipelineStage.TTS_START, VoicePipelineStage.TTS_STARTED)
        val tTtsDone = firstTime(VoicePipelineStage.TTS_DONE, VoicePipelineStage.TTS_COMPLETED)
        val tProcStart = firstTime(VoicePipelineStage.PROCESSING_STARTED)

        val parseMs = delta(tProcStart, tIntent)
        val actionMs = delta(tActStart, tActDone)
        val totalPost = when {
            parseMs >= 0L && actionMs >= 0L -> parseMs + actionMs
            parseMs >= 0L -> parseMs
            else -> -1L
        }
        val chain = VoiceChainTimingSnapshot(
            sessionId = activeSessionId,
            wakeToMicStartMs = delta(tWake, tMic),
            micStartToFirstAudioMs = delta(tMic, tAudio),
            micStartToSttReadyMs = delta(tMic, tReady),
            sttReadyToPartialMs = delta(tReady, tPartial),
            firstPartialToFinalMs = delta(tPartial, tFinal),
            sttReadyToFinalMs = delta(tReady, tFinal),
            finalToNormMs = delta(tFinal, tNorm),
            normToIntentMs = delta(tNorm, tIntent),
            finalToIntentMs = delta(tFinal, tIntent),
            intentToTargetMs = delta(tIntent, tTarget),
            targetToSecurityMs = delta(tTarget, tSec),
            securityToActionStartMs = delta(tSec, tActStart),
            intentToActionStartMs = delta(tIntent, tActStart),
            actionStartToDoneMs = delta(tActStart, tActDone),
            actionToVerifyMs = delta(tActDone, tVerify),
            verifyToTtsStartMs = delta(tVerify, tTtsStart),
            ttsStartToDoneMs = delta(tTtsStart, tTtsDone),
            finalToActionStartMs = delta(tFinal, tActStart),
            totalEndToEndMs = delta(tWake ?: tMic, tTtsDone ?: tTtsStart ?: tVerify ?: tActDone),
        )
        VoicePipelineSummary(
            sessionId = activeSessionId,
            startToReadyMs = delta(tMic, tReady),
            readyToSpeechMs = delta(tReady, tSpeech),
            endOfSpeechToFinalMs = delta(tEos, tFinal),
            finalToProcessEndMs = parseMs,
            processEndToActionEndMs = actionMs,
            totalPostSpeechSoftwareMs = totalPost,
            preSpeechRearms = preSpeechRearms,
            events = entries.toList(),
            chain = chain,
        )
    }

    private fun appendLocked(
        sessionId: Long,
        stage: VoicePipelineStage,
        detail: String,
        owner: String,
        cancelReason: String,
        errorCode: String,
    ) {
        if (entries.size >= maxRetainedEvents) entries.removeFirst()
        entries.addLast(
            VoiceTraceEntry(
                sessionId = sessionId,
                stage = stage,
                timestampMs = clockMs(),
                detail = detail,
                threadName = Thread.currentThread().name,
                owner = owner,
                cancelReason = cancelReason,
                errorCode = errorCode,
            )
        )
    }
}

/**
 * Prevents premature cutoffs when the user hesitates or pauses before speaking (1-5s+).
 * Never loops infinitely and never restarts after user speech has already been captured.
 */
object PreSpeechPatiencePolicy {
    const val ERROR_NO_MATCH_CODE = 7
    const val ERROR_SPEECH_TIMEOUT_CODE = 6

    fun shouldSilentlyRearm(
        errorCode: Int,
        speechHasStarted: Boolean,
        hasCapturedPartial: Boolean,
        rearmsUsed: Int,
        elapsedSinceStartMs: Long,
        config: VoiceTimingConfig = VoiceTimingConfig(),
    ): Boolean {
        if (speechHasStarted || hasCapturedPartial) return false
        if (errorCode != ERROR_SPEECH_TIMEOUT_CODE && errorCode != ERROR_NO_MATCH_CODE) return false
        if (rearmsUsed >= config.maxPreSpeechRearms) return false
        if (elapsedSinceStartMs >= config.preSpeechPatienceBudgetMs) return false
        return true
    }
}

/**
 * Stabilizes streaming SpeechRecognizer partial results and resolves final results without
 * losing the first or last words or letting placeholder UI hints erase user speech.
 */
class TranscriptStabilizer {
    private val lock = Any()
    private val committedSegments = mutableListOf<String>()
    private var currentPartial: String = ""
    private var longestPartial: String = ""

    fun reset() = synchronized(lock) {
        committedSegments.clear()
        currentPartial = ""
        longestPartial = ""
    }

    fun isStatusPlaceholder(text: String): Boolean = isPlaceholder(text)

    companion object {
        private val placeholderPhrases = setOf(
            "কথা বোঝা হচ্ছে...",
            "শুনছি...",
            "শুনছি... কথা বলুন",
            "listening...",
        )

        fun isPlaceholder(text: String): Boolean {
            val t = text.trim()
            return t.isBlank() || t.lowercase() in placeholderPhrases
        }
    }

    /**
     * Records a streaming partial result. Keeps the longest valid prefix/utterance in the
     * active segment so a late truncated partial never erases words already heard.
     */
    fun onPartial(raw: String): String = synchronized(lock) {
        val clean = raw.replace(Regex("\\s+"), " ").trim()
        if (isStatusPlaceholder(clean)) return buildFullLocked()

        // If new partial starts with or extends the longest partial, update longest directly
        val prevWords = longestPartial.split(" ").filter { it.isNotBlank() }
        val newWords = clean.split(" ").filter { it.isNotBlank() }
        if (longestPartial.isBlank() ||
            newWords.size >= prevWords.size ||
            clean.length >= longestPartial.length
        ) {
            longestPartial = clean
        } else {
            // Check if the shorter partial is a genuine replacement (shares < 40% tokens) vs truncation
            val shared = newWords.count { nw -> prevWords.any { pw -> pw.equals(nw, ignoreCase = true) } }
            val isPrefixTruncation = clean.length < longestPartial.length &&
                (longestPartial.startsWith(clean, ignoreCase = true) ||
                    longestPartial.endsWith(clean, ignoreCase = true))
            if (!isPrefixTruncation && newWords.size >= 2 && shared == 0) {
                // Recognizer revised utterance completely
                longestPartial = clean
            }
        }
        currentPartial = clean
        buildFullLocked()
    }

    /**
     * Commits the current stabilized segment when a long speech pauses and resumes in a new segment.
     */
    fun commitActiveSegment() = synchronized(lock) {
        val best = longestPartial.ifBlank { currentPartial }.trim()
        if (!isStatusPlaceholder(best)) {
            if (committedSegments.isEmpty() || !committedSegments.last().equals(best, ignoreCase = true)) {
                committedSegments.add(best)
            }
        }
        currentPartial = ""
        longestPartial = ""
    }

    fun bestTranscript(): String = synchronized(lock) { buildFullLocked() }

    fun hasSpeech(): Boolean = synchronized(lock) {
        committedSegments.isNotEmpty() || !isStatusPlaceholder(longestPartial)
    }

    /**
     * Resolves final SpeechRecognizer alternatives against the stabilized partial transcript.
     * - Never loses words if final result is empty or severely truncated compared to partials.
     * - Always stitches previously committed segments for long multi-pause speech.
     */
    fun resolveFinalAlternatives(rawAlternatives: List<String>): List<String> = synchronized(lock) {
        val cleanedAlts = rawAlternatives
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { !isStatusPlaceholder(it) }
            .distinct()

        val prefix = committedSegments.joinToString(" ").trim()
        val bestPartial = longestPartial.trim()

        if (cleanedAlts.isEmpty()) {
            val salvaged = buildFullLocked()
            return if (salvaged.isNotBlank()) listOf(salvaged) else emptyList()
        }

        val topFinal = cleanedAlts.first()
        val topWords = topFinal.split(" ").filter { it.isNotBlank() }
        val partialWords = bestPartial.split(" ").filter { it.isNotBlank() }

        // If final severely dropped words from a clear partial (e.g. lost beginning/ending after pause),
        // salvage the fuller partial as the primary candidate while keeping recognizer alternatives.
        val finalLooksTruncated = partialWords.size >= 4 &&
            topWords.size <= (partialWords.size * 0.55).toInt() &&
            topWords.all { tw -> partialWords.any { pw -> pw.equals(tw, ignoreCase = true) } }

        val merged = linkedSetOf<String>()
        if (finalLooksTruncated) {
            merged.add(joinSegment(prefix, bestPartial))
        }
        cleanedAlts.forEach { alt ->
            merged.add(joinSegment(prefix, alt))
        }
        if (!finalLooksTruncated && bestPartial.isNotBlank() && bestPartial !in cleanedAlts) {
            // Keep stabilized partial as fallback alternative only if non-duplicate
            if (partialWords.size > topWords.size) {
                merged.add(joinSegment(prefix, bestPartial))
            }
        }
        merged.filter { it.isNotBlank() }.toList()
    }

    private fun buildFullLocked(): String {
        val prefix = committedSegments.joinToString(" ").trim()
        val tail = longestPartial.ifBlank { currentPartial }.trim()
        return joinSegment(prefix, tail)
    }

    private fun joinSegment(prefix: String, tail: String): String = when {
        prefix.isBlank() -> tail
        tail.isBlank() -> prefix
        tail.startsWith(prefix, ignoreCase = true) -> tail
        prefix.endsWith(tail, ignoreCase = true) -> prefix
        else -> "$prefix $tail"
    }
}

/**
 * Explicit lifecycle transition guard verifying valid VoicePhase progressions.
 */
object VoiceStateTransitionValidator {
    private val allowedTransitions: Map<VoicePhase, Set<VoicePhase>> = mapOf(
        VoicePhase.IDLE to setOf(VoicePhase.IDLE, VoicePhase.LISTENING, VoicePhase.PROCESSING, VoicePhase.EXECUTING, VoicePhase.SPEAKING),
        VoicePhase.LISTENING to setOf(VoicePhase.LISTENING, VoicePhase.RECOGNIZING, VoicePhase.PROCESSING, VoicePhase.IDLE),
        VoicePhase.RECOGNIZING to setOf(VoicePhase.RECOGNIZING, VoicePhase.PROCESSING, VoicePhase.LISTENING, VoicePhase.IDLE),
        VoicePhase.PROCESSING to setOf(VoicePhase.PROCESSING, VoicePhase.EXECUTING, VoicePhase.SPEAKING, VoicePhase.IDLE, VoicePhase.LISTENING),
        VoicePhase.EXECUTING to setOf(VoicePhase.EXECUTING, VoicePhase.SPEAKING, VoicePhase.IDLE),
        VoicePhase.SPEAKING to setOf(VoicePhase.SPEAKING, VoicePhase.IDLE, VoicePhase.LISTENING),
    )

    fun isAllowed(from: VoicePhase, to: VoicePhase): Boolean =
        allowedTransitions[from]?.contains(to) == true
}
