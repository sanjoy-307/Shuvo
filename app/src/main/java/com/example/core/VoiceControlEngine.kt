package com.example.core

/**
 * Full 21-state Voice Control State Machine requested for Shuvo AI.
 * Strictly separates listening, continuation patience, self-correction, context/security checks,
 * execution, TTS output, and acoustic echo guard before returning to READY.
 */
enum class VoiceControlState {
    IDLE,
    READY,
    LISTENING,
    SPEECH_DETECTED,
    PARTIAL_RESULT,
    WAITING_FOR_CONTINUATION,
    FINAL_RESULT,
    UNDERSTANDING,
    CONTEXT_CHECK,
    SECURITY_CHECK,
    EXECUTING,
    RESULT,
    TTS_RESPONSE,
    CANCELLED,
    RETRY,
    TIMEOUT,
    AMBIGUOUS,
    ERROR,
    USER_CORRECTION,
    TTS_TO_STT_GUARD,
    RECOVERY,
}

data class VoiceControlTransitionRecord(
    val from: VoiceControlState,
    val to: VoiceControlState,
    val timestampMs: Long,
    val reason: String = "",
)

/**
 * Thread-safe, strictly validated Voice Control State Machine.
 * Prevents illegal jumps (such as TTS_RESPONSE -> LISTENING without TTS_TO_STT_GUARD).
 */
class VoiceControlStateMachine(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxHistory: Int = 96,
) {
    private val lock = Any()
    private var state: VoiceControlState = VoiceControlState.IDLE
    private val trail = ArrayDeque<VoiceControlTransitionRecord>()

    val currentState: VoiceControlState
        get() = synchronized(lock) { state }

    val history: List<VoiceControlTransitionRecord>
        get() = synchronized(lock) { trail.toList() }

    fun canTransition(from: VoiceControlState, to: VoiceControlState): Boolean =
        allowedTransitions[from]?.contains(to) == true

    fun transitionTo(next: VoiceControlState, reason: String = ""): Boolean = synchronized(lock) {
        if (next == state) return true
        if (!canTransition(state, next)) return false
        val rec = VoiceControlTransitionRecord(state, next, clockMs(), reason)
        state = next
        if (trail.size >= maxHistory) trail.removeFirst()
        trail.addLast(rec)
        true
    }

    fun resetToReady(reason: String = "reset") = synchronized(lock) {
        val prev = state
        state = VoiceControlState.READY
        if (trail.size >= maxHistory) trail.removeFirst()
        trail.addLast(VoiceControlTransitionRecord(prev, VoiceControlState.READY, clockMs(), reason))
    }

    fun resetToIdle(reason: String = "idle") = synchronized(lock) {
        val prev = state
        state = VoiceControlState.IDLE
        if (trail.size >= maxHistory) trail.removeFirst()
        trail.addLast(VoiceControlTransitionRecord(prev, VoiceControlState.IDLE, clockMs(), reason))
    }

    companion object {
        val allowedTransitions: Map<VoiceControlState, Set<VoiceControlState>> = mapOf(
            VoiceControlState.IDLE to setOf(VoiceControlState.READY, VoiceControlState.LISTENING, VoiceControlState.CANCELLED, VoiceControlState.ERROR),
            VoiceControlState.READY to setOf(VoiceControlState.IDLE, VoiceControlState.LISTENING, VoiceControlState.RETRY, VoiceControlState.UNDERSTANDING, VoiceControlState.CANCELLED, VoiceControlState.ERROR),
            VoiceControlState.LISTENING to setOf(VoiceControlState.SPEECH_DETECTED, VoiceControlState.PARTIAL_RESULT, VoiceControlState.FINAL_RESULT, VoiceControlState.TIMEOUT, VoiceControlState.CANCELLED, VoiceControlState.ERROR, VoiceControlState.RECOVERY, VoiceControlState.IDLE, VoiceControlState.READY),
            VoiceControlState.SPEECH_DETECTED to setOf(VoiceControlState.PARTIAL_RESULT, VoiceControlState.WAITING_FOR_CONTINUATION, VoiceControlState.FINAL_RESULT, VoiceControlState.TIMEOUT, VoiceControlState.CANCELLED, VoiceControlState.ERROR, VoiceControlState.RECOVERY),
            VoiceControlState.PARTIAL_RESULT to setOf(VoiceControlState.PARTIAL_RESULT, VoiceControlState.WAITING_FOR_CONTINUATION, VoiceControlState.USER_CORRECTION, VoiceControlState.FINAL_RESULT, VoiceControlState.CANCELLED, VoiceControlState.TIMEOUT, VoiceControlState.ERROR),
            VoiceControlState.WAITING_FOR_CONTINUATION to setOf(VoiceControlState.SPEECH_DETECTED, VoiceControlState.PARTIAL_RESULT, VoiceControlState.USER_CORRECTION, VoiceControlState.FINAL_RESULT, VoiceControlState.CANCELLED, VoiceControlState.TIMEOUT, VoiceControlState.ERROR),
            VoiceControlState.USER_CORRECTION to setOf(VoiceControlState.PARTIAL_RESULT, VoiceControlState.WAITING_FOR_CONTINUATION, VoiceControlState.FINAL_RESULT, VoiceControlState.UNDERSTANDING, VoiceControlState.CANCELLED),
            VoiceControlState.FINAL_RESULT to setOf(VoiceControlState.UNDERSTANDING, VoiceControlState.WAITING_FOR_CONTINUATION, VoiceControlState.USER_CORRECTION, VoiceControlState.CANCELLED, VoiceControlState.ERROR),
            VoiceControlState.UNDERSTANDING to setOf(VoiceControlState.CONTEXT_CHECK, VoiceControlState.AMBIGUOUS, VoiceControlState.CANCELLED, VoiceControlState.ERROR, VoiceControlState.RECOVERY),
            VoiceControlState.CONTEXT_CHECK to setOf(VoiceControlState.SECURITY_CHECK, VoiceControlState.AMBIGUOUS, VoiceControlState.USER_CORRECTION, VoiceControlState.CANCELLED, VoiceControlState.ERROR),
            VoiceControlState.SECURITY_CHECK to setOf(VoiceControlState.EXECUTING, VoiceControlState.RESULT, VoiceControlState.AMBIGUOUS, VoiceControlState.CANCELLED, VoiceControlState.READY),
            VoiceControlState.EXECUTING to setOf(VoiceControlState.RESULT, VoiceControlState.ERROR, VoiceControlState.RECOVERY, VoiceControlState.CANCELLED),
            VoiceControlState.RESULT to setOf(VoiceControlState.TTS_RESPONSE, VoiceControlState.READY, VoiceControlState.IDLE, VoiceControlState.RETRY),
            VoiceControlState.TTS_RESPONSE to setOf(VoiceControlState.TTS_TO_STT_GUARD, VoiceControlState.CANCELLED, VoiceControlState.ERROR, VoiceControlState.IDLE),
            // Acoustic echo guard strictly precedes returning to READY or LISTENING after TTS
            VoiceControlState.TTS_TO_STT_GUARD to setOf(VoiceControlState.READY, VoiceControlState.LISTENING, VoiceControlState.IDLE, VoiceControlState.CANCELLED),
            VoiceControlState.CANCELLED to setOf(VoiceControlState.READY, VoiceControlState.IDLE, VoiceControlState.RETRY),
            VoiceControlState.RETRY to setOf(VoiceControlState.LISTENING, VoiceControlState.UNDERSTANDING, VoiceControlState.READY, VoiceControlState.IDLE, VoiceControlState.ERROR),
            VoiceControlState.TIMEOUT to setOf(VoiceControlState.RETRY, VoiceControlState.RECOVERY, VoiceControlState.READY, VoiceControlState.IDLE, VoiceControlState.LISTENING),
            VoiceControlState.AMBIGUOUS to setOf(VoiceControlState.WAITING_FOR_CONTINUATION, VoiceControlState.TTS_RESPONSE, VoiceControlState.READY, VoiceControlState.CANCELLED, VoiceControlState.USER_CORRECTION, VoiceControlState.IDLE),
            VoiceControlState.ERROR to setOf(VoiceControlState.RECOVERY, VoiceControlState.RETRY, VoiceControlState.TTS_RESPONSE, VoiceControlState.READY, VoiceControlState.IDLE),
            VoiceControlState.RECOVERY to setOf(VoiceControlState.READY, VoiceControlState.LISTENING, VoiceControlState.RETRY, VoiceControlState.IDLE, VoiceControlState.ERROR),
        )
    }
}

enum class SpeechCompletionDecision {
    WAIT_FOR_MORE_SPEECH,
    WAIT_FOR_CORRECTION,
    DISPATCH_AFTER_PATIENCE,
    EXECUTE_NOW,
    CANCEL_UTTERANCE,
}

data class PatienceEvaluation(
    val decision: SpeechCompletionDecision,
    val nextState: VoiceControlState,
    val effectivePatienceMs: Long,
    val remainingPatienceMs: Long,
    val reasonBn: String,
)

data class CorrectionResolution(
    val kind: String, // "NONE", "REPLACED_CORRECTION", "STITCHED_CONTINUATION", "CANCELLED"
    val resolvedUtterance: String,
    val triggeredState: VoiceControlState,
)

/**
 * Intelligent 4-second minimum post-speech patience & continuation detector.
 * NEVER dispatches blindly while the user is still thinking, pausing mid-sentence,
 * continuing a compound command, or starting a self-correction ("না, ওইটা না...").
 */
object PostSpeechPatienceEngine {
    const val MIN_PATIENCE_MS = VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS // 4_000L

    private val cancelExactPhrases = setOf(
        "বাতিল", "বাদ দাও", "থাক", "থাক লাগবে না", "কিছু না", "ভুল হয়েছে",
        "cancel", "stop", "forget it", "never mind", "nevermind",
    )

    private val trailingConnectors = listOf(
        "এবং", "তারপর", "এরপর", "পরে", "আর", "কিন্তু", "মানে", "আচ্ছা", "ইয়ে", "উম", "না", "ওইটা",
        "and", "then", "but", "or", "actually", "wait", "uh", "um", "so", "also",
    )

    private val correctionLeadRegex = Regex(
        "^(?:না\\s+না|আরে\\s+না|ভুল\\s+বললাম|না\\s+মানে|ওইটা\\s+না|ওটা\\s+না|এটা\\s+না|না|no\\s+wait|wait\\s+no|actually\\s+no|actually|sorry\\s+i\\s+meant|i\\s+meant|not\\s+that|no)[,\\s:!।….\\-]+(.+)$",
        RegexOption.IGNORE_CASE,
    )

    private val continuationLeadRegex = Regex(
        "^(?:এবং|তারপর|এরপর|পরে|আর|সাথে|and\\s+then|then|and|also)[,\\s]+(.+)$",
        RegexOption.IGNORE_CASE,
    )

    fun clampPatienceMs(configuredMs: Long): Long =
        configuredMs.coerceIn(MIN_PATIENCE_MS, VoiceTimingConfig.MAX_ALLOWED_POST_SPEECH_PATIENCE_MS)

    fun evaluate(
        transcript: String,
        elapsedSinceSpeechEndMs: Long,
        configuredPatienceMs: Long = MIN_PATIENCE_MS,
        isPartialGrowing: Boolean = false,
        userConfirmedSendNow: Boolean = false,
        maxCommandChars: Int = VoiceTimingConfig.DEFAULT_MAX_COMMAND_CHARS,
    ): PatienceEvaluation {
        val basePatience = clampPatienceMs(configuredPatienceMs)
        val clean = OfflineCommandParser.normalizeInput(transcript).take(maxCommandChars)
        val lower = OfflineCommandParser.normalizeBengaliDigits(clean).lowercase()
            .trimEnd('.', '।', '!', '?')
            .trim()

        if (lower in cancelExactPhrases) {
            return PatienceEvaluation(
                decision = SpeechCompletionDecision.CANCEL_UTTERANCE,
                nextState = VoiceControlState.CANCELLED,
                effectivePatienceMs = 0L,
                remainingPatienceMs = 0L,
                reasonBn = "ব্যবহারকারী কমান্ড বাতিল করেছেন।",
            )
        }
        if (clean.isBlank()) {
            return PatienceEvaluation(
                decision = SpeechCompletionDecision.WAIT_FOR_MORE_SPEECH,
                nextState = VoiceControlState.LISTENING,
                effectivePatienceMs = basePatience,
                remainingPatienceMs = basePatience,
                reasonBn = "এখনো স্পষ্ট কথা শোনা যায়নি — অপেক্ষা করা হচ্ছে।",
            )
        }
        if (userConfirmedSendNow) {
            return PatienceEvaluation(
                decision = SpeechCompletionDecision.EXECUTE_NOW,
                nextState = VoiceControlState.FINAL_RESULT,
                effectivePatienceMs = basePatience,
                remainingPatienceMs = 0L,
                reasonBn = "ব্যবহারকারীর সরাসরি নিশ্চিতকরণে কমান্ড পাঠানো হয়েছে।",
            )
        }

        val hasEllipsis = clean.endsWith("...") || clean.endsWith("…")
        val lastToken = lower.split(Regex("[\\s,।]+")).lastOrNull().orEmpty()
        val endsWithConnector = lastToken in trailingConnectors
        val startsCorrection = correctionLeadRegex.containsMatchIn(clean) ||
            listOf("না,", "না ", "আরে না", "ভুল বললাম", "মানে", "no wait", "actually").any { lower.startsWith(it) }

        val effectivePatience = when {
            isPartialGrowing -> basePatience + 1_500L
            startsCorrection && (hasEllipsis || lastToken in trailingConnectors || clean.split(" ").size <= 3) -> basePatience + 1_500L
            hasEllipsis || endsWithConnector -> basePatience + 1_500L
            else -> basePatience
        }.coerceAtMost(VoiceTimingConfig.MAX_ALLOWED_POST_SPEECH_PATIENCE_MS)

        val safeElapsed = elapsedSinceSpeechEndMs.coerceAtLeast(0L)
        val remaining = (effectivePatience - safeElapsed).coerceAtLeast(0L)

        if (isPartialGrowing) {
            return PatienceEvaluation(
                decision = SpeechCompletionDecision.WAIT_FOR_MORE_SPEECH,
                nextState = VoiceControlState.PARTIAL_RESULT,
                effectivePatienceMs = effectivePatience,
                remainingPatienceMs = remaining.coerceAtLeast(1_500L),
                reasonBn = "বাক্য এখনো চলমান (partial result বাড়ছে) — শোনা চালিয়ে যাচ্ছি।",
            )
        }

        if (hasEllipsis || endsWithConnector) {
            return PatienceEvaluation(
                decision = if (startsCorrection) SpeechCompletionDecision.WAIT_FOR_CORRECTION else SpeechCompletionDecision.WAIT_FOR_MORE_SPEECH,
                nextState = VoiceControlState.WAITING_FOR_CONTINUATION,
                effectivePatienceMs = effectivePatience,
                remainingPatienceMs = if (remaining > 0L) remaining else 0L,
                reasonBn = "কমান্ডটি অসম্পূর্ণ মনে হচ্ছে — আরও বলার বা সংশোধনের জন্য অপেক্ষা করছি।",
            )
        }

        if (remaining > 0L) {
            return PatienceEvaluation(
                decision = if (startsCorrection) SpeechCompletionDecision.WAIT_FOR_CORRECTION else SpeechCompletionDecision.DISPATCH_AFTER_PATIENCE,
                nextState = VoiceControlState.WAITING_FOR_CONTINUATION,
                effectivePatienceMs = effectivePatience,
                remainingPatienceMs = remaining,
                reasonBn = "কথা শেষের পর ন্যূনতম ${effectivePatience / 1000.0} সেকেন্ড ধৈর্য উইন্ডো চালু (${remaining}ms বাকি)।",
            )
        }

        return PatienceEvaluation(
            decision = SpeechCompletionDecision.EXECUTE_NOW,
            nextState = VoiceControlState.FINAL_RESULT,
            effectivePatienceMs = effectivePatience,
            remainingPatienceMs = 0L,
            reasonBn = "ধৈর্য উইন্ডো সম্পন্ন — এখন কমান্ড প্রসেস করা হচ্ছে।",
        )
    }

    /**
     * Merges or replaces a pending utterance during the 4-second continuation window.
     * Example: "রহিমকে কল দাও..." + "না, আগে মেসেজটা দেখো" => "আগে মেসেজটা দেখো" (NEVER dials Rahim!)
     */
    fun resolveUtteranceWithCorrection(
        previousUtterance: String,
        followUpUtterance: String,
    ): CorrectionResolution {
        val prev = OfflineCommandParser.normalizeInput(previousUtterance)
            .replace(Regex("\\.{2,}|…+"), " ")
            .replace(Regex("\\s+"), " ")
            .trimEnd('.', '।')
            .trim()
        val next = OfflineCommandParser.normalizeInput(followUpUtterance)
            .replace(Regex("\\.{2,}|…+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (next.isBlank()) {
            return CorrectionResolution("NONE", prev, VoiceControlState.WAITING_FOR_CONTINUATION)
        }
        val nextLower = OfflineCommandParser.normalizeBengaliDigits(next).lowercase()
            .trimEnd('.', '।', '!', '?')
            .trim()
        if (nextLower in cancelExactPhrases) {
            return CorrectionResolution("CANCELLED", "", VoiceControlState.CANCELLED)
        }
        if (prev.isBlank()) {
            return CorrectionResolution("NONE", next, VoiceControlState.FINAL_RESULT)
        }

        val correctionMatch = correctionLeadRegex.find(next)
        if (correctionMatch != null) {
            val replacement = correctionMatch.groupValues[1].trim()
            if (replacement.isNotBlank()) {
                return CorrectionResolution("REPLACED_CORRECTION", replacement, VoiceControlState.USER_CORRECTION)
            }
        }
        val contMatch = continuationLeadRegex.find(next)
        if (contMatch != null) {
            val tail = contMatch.groupValues[1].trim()
            if (tail.isNotBlank()) {
                return CorrectionResolution("STITCHED_CONTINUATION", "$prev তারপর $tail", VoiceControlState.WAITING_FOR_CONTINUATION)
            }
        }
        val prevLastWord = OfflineCommandParser.normalizeBengaliDigits(prev).lowercase()
            .split(Regex("[\\s,।]+")).lastOrNull().orEmpty()
        if (prevLastWord in trailingConnectors) {
            return CorrectionResolution("STITCHED_CONTINUATION", "$prev $next", VoiceControlState.WAITING_FOR_CONTINUATION)
        }
        return CorrectionResolution("STITCHED_CONTINUATION", "$prev তারপর $next", VoiceControlState.WAITING_FOR_CONTINUATION)
    }
}

enum class DetectedSpeechLanguage(val code: String, val labelBn: String) {
    BANGLA("BN", "বাংলা"),
    ENGLISH("EN", "English"),
    BANGLISH("BANGLISH", "বাংলিশ"),
    MIXED("BN_EN", "বাংলা+English"),
}

object VoiceControlLanguageDetector {
    private val banglishTokens = setOf(
        "kholo", "koro", "dao", "din", "barao", "komao", "chalu", "bondho", "khuje", "dekhaw",
        "dekhao", "pathao", "likho", "call", "sms", "message", "hishab", "hobe", "amar", "tumi",
    )

    fun detect(text: String): DetectedSpeechLanguage {
        val hasBn = text.any { it in '\u0980'..'\u09FF' }
        val hasLatin = text.any { it in 'a'..'z' || it in 'A'..'Z' }
        if (hasBn && hasLatin) return DetectedSpeechLanguage.MIXED
        if (hasBn) return DetectedSpeechLanguage.BANGLA
        if (hasLatin) {
            val tokens = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }
            if (tokens.any { it in banglishTokens }) return DetectedSpeechLanguage.BANGLISH
            return DetectedSpeechLanguage.ENGLISH
        }
        return DetectedSpeechLanguage.MIXED
    }
}

data class ActiveAppContextResult(
    val appKey: String,
    val resolvedCommand: String,
    val contextActionNoteBn: String,
)

/**
 * Resolves the active screen/app context from ShuvoAccessibilityService.lastActivePackage
 * or the in-session VoiceContextSnapshot so Auto Mode understands commands on any screen:
 * YouTube -> "ভিডিওটা pause করো"
 * Chrome  -> "Google খুলে দাও"
 * WhatsApp-> "রহিমকে একটা মেসেজ দাও"
 * Home    -> "Calculator খোলো"
 * Gallery -> "শেষ ছবিটা দেখাও"
 */
object ActiveAppContextResolver {
    fun identifyAppKey(packageName: String, fallbackLastApp: String = ""): String {
        val pkg = packageName.trim().lowercase()
        val fb = fallbackLastApp.trim().lowercase()
        val src = if (pkg.isNotBlank()) pkg else fb
        return when {
            "youtube" in src || "ইউটিউব" in src -> "youtube"
            "chrome" in src || "browser" in src -> "chrome"
            "whatsapp" in src -> "whatsapp"
            "gallery" in src || "photos" in src || "media" in src -> "gallery"
            "calculator" in src || "calc" in src -> "calculator"
            "settings" in src -> "settings"
            "spotify" in src -> "spotify"
            "maps" in src -> "maps"
            "launcher" in src || "home" in src -> "home"
            else -> if (src.isBlank()) "home" else "other"
        }
    }

    fun resolveForScreen(
        rawCommand: String,
        activePackage: String,
        fallbackLastApp: String = "",
    ): ActiveAppContextResult {
        val appKey = identifyAppKey(activePackage, fallbackLastApp)
        val clean = OfflineCommandParser.stripWakeWord(rawCommand).trim()
        val lower = OfflineCommandParser.normalizeBengaliDigits(clean).lowercase()
        return when {
            appKey == "youtube" && listOf("ভিডিওটা pause", "ভিডিও পজ", "pause video", "pause করো", "ভিডিওটা থামাও").any { it in lower } ->
                ActiveAppContextResult(appKey, "ভিডিও পজ করো", "YouTube প্রসঙ্গে Pause সিগন্যাল পাঠানো হচ্ছে।")
            appKey == "gallery" && listOf("শেষ ছবিটা", "সর্বশেষ ছবি", "last photo", "recent photo", "নতুন ছবি").any { it in lower } ->
                ActiveAppContextResult(appKey, "সাম্প্রতিক ছবি খোলো", "Gallery প্রসঙ্গে সাম্প্রতিক ছবি খোলা হচ্ছে।")
            appKey == "chrome" && listOf("google খুলে দাও", "google খোলো", "open google").any { it in lower } ->
                ActiveAppContextResult(appKey, "open browser", "Chrome প্রসঙ্গে Google ব্রাউজার খোলা হচ্ছে।")
            appKey == "whatsapp" && listOf("মেসেজ দাও", "message dao", "এসএমএস দাও").any { it in lower } ->
                ActiveAppContextResult(appKey, clean, "WhatsApp প্রসঙ্গে নিরাপদ মেসেজ খসড়া তৈরি করা হচ্ছে (নিজে থেকে পাঠানো হবে না)।")
            appKey == "home" && listOf("calculator খোলো", "ক্যালকুলেটর খোলো", "open calculator").any { it in lower } ->
                ActiveAppContextResult(appKey, "calculator খোলো", "Home স্ক্রিন থেকে Calculator খোলা হচ্ছে।")
            else -> ActiveAppContextResult(appKey, clean, "")
        }
    }
}

/**
 * Explicit separation between:
 * - Auto Mode (system-wide availability policy across screens via Intents/Accessibility/Tile/Widget)
 * - Manual Mode (user-triggered session only; stops listening when session ends)
 * - Hide Voice UI (UI hidden ONLY — NEVER disables Auto Voice Control!)
 */
object VoiceModePolicy {
    const val SYSTEM_WIDE_LIMITATION_BN =
        "Android 14+ ও Google Play নীতির কারণে কোনো থার্ড-পার্টি অ্যাপ স্ক্রিন বন্ধ অবস্থায় বা ফোরগ্রাউন্ড নোটিফিকেশন ছাড়া গোপনে মাইক্রোফোন চালু রাখতে পারে না। Auto Mode + Hide ON করলে অ্যাপ UI লুকানো থাকে, তবে অন্য অ্যাপ থেকে দ্রুত চালু করতে Quick Settings Tile / Home Widget ও প্রসঙ্গ বুঝতে opt-in Accessibility ব্যবহৃত হয়।"

    fun describeEffectiveStateBn(
        mode: AssistantMode,
        hideVoiceUi: Boolean,
        autoRelistenEnabled: Boolean,
    ): String = when {
        mode == AssistantMode.AUTO && hideVoiceUi ->
            "Auto Mode চালু • UI লুকানো (Hide ON) • Voice Control নীতি সক্রিয়${if (autoRelistenEnabled) " • অটো-রিলিসেন চালু" else ""}"
        mode == AssistantMode.AUTO ->
            "Auto Mode চালু • UI দৃশ্যমান • সিস্টেম-ওয়াইড প্রাপ্যতা নীতি সক্রিয়"
        else ->
            "Manual Mode চালু • শুধু ব্যবহারকারী চালু করলেই শুনবে ও সেশন শেষে বন্ধ হবে"
    }

    fun shouldAutoRelistenInMode(
        mode: AssistantMode,
        autoRelistenEnabled: Boolean,
        isAppInForeground: Boolean,
        hasMicPermission: Boolean,
        hasPendingDialog: Boolean,
        isAlreadyListening: Boolean,
        lastActionType: String,
    ): Boolean {
        // Manual mode NEVER silently restarts listening after a session finishes!
        if (mode == AssistantMode.MANUAL) return false
        return ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(
            enabledByUser = autoRelistenEnabled,
            isAppInForeground = isAppInForeground,
            hasMicPermission = hasMicPermission,
            hasPendingDialog = hasPendingDialog,
            isAlreadyListening = isAlreadyListening,
            lastActionType = lastActionType,
        )
    }
}

data class VoiceControlMetricsSnapshot(
    val autoModeOn: Boolean,
    val manualModeOn: Boolean,
    val hideModeOn: Boolean,
    val initialListeningWaitSec: Double,
    val maxListeningDurationSec: Double,
    val speechContinuationTimeoutSec: Double,
    val postSpeechPatienceSec: Double,
    val minRequiredPatienceSec: Double,
    val maxCommandChars: Int,
    val maxCompoundSteps: Int,
    val speakerEchoGuardMs: Long,
    val autoRelistenDecayGuardMs: Long,
    val autoRelistenEnabled: Boolean,
    val languageMode: String,
    val femaleVoiceLocked: Boolean,
    val speechRate: Float,
    val speechPitch: Float,
    val accessibilityConnected: Boolean,
    val micPermissionGranted: Boolean,
)
