package com.example.core

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale

private const val VOICE_TAG = "VoiceController"

/**
 * Explicit Voice Interaction Lifecycle:
 * Listen -> Recognize -> Process -> Execute -> Speak -> Idle (Ready)
 */
enum class VoicePhase {
    IDLE,
    LISTENING,
    RECOGNIZING,
    PROCESSING,
    EXECUTING,
    SPEAKING,
}

data class ActiveVoiceInfo(
    val name: String,
    val localeTag: String,
    val quality: Int,
    val isNetwork: Boolean,
    val isFemaleMatched: Boolean,
    val noteBn: String,
)

data class VoiceCandidateSpec(
    val name: String,
    val localeTag: String,
    val quality: Int,
    val isNetwork: Boolean,
    val features: Set<String> = emptySet(),
)

/**
 * Deterministic, testable single female voice persona selector.
 * Excludes known male voice identifiers, prioritizes high-quality / neural female voices,
 * and never randomly flips between male and female voices across utterances.
 */
object VoicePersonaSelector {
    // Known male/deep/child tokens across Google TTS, Samsung TTS, and general Android voice packs
    private val maleTokens = listOf(
        "#male", "-male", "_male", " male", "-m-", "_m_",
        "iom", "iog", "sfg-m", "rjs", "madhur", "prabhat", "arjun", "rahul", "bhadra",
        "child", "kid", "boy", "deep", "bass", "baritone", "#child", "-child", "_child",
        "en-us-x-iom", "en-us-x-tpd", "en-in-x-ene", "bn-in-x-bnm", "bn-bd-x-ban",
    )

    // Known female tokens across Google TTS (bn-BD/bn-IN/en-US/en-IN) & common OEM engines
    private val femaleTokens = listOf(
        "female", "#female", "-female", "_female",
        "sfg", "tpc", "iol", "fis", "iob", "ena", "enc", "end", "enf",
        "lila", "ananya", "neerja", "kajal", "swara", "heera", "priya", "tanishaa", "nisha",
        "bn-in-x-bnx", "bn-in-x-bna", "bn-bd-x-bdf", "bn-bd-x-bfb", "en-us-x-sfg", "en-us-x-tpc",
    )

    private val maleRegexes by lazy { maleTokens.map { buildTokenRegex(it) } }
    private val femaleRegexes by lazy { femaleTokens.map { buildTokenRegex(it) } }

    private fun buildTokenRegex(token: String): Regex {
        val raw = token.lowercase().trim()
        val escaped = Regex.escape(raw)
        val hasLeadingDelim = raw.startsWith("#") || raw.startsWith("-") || raw.startsWith("_")
        val hasTrailingDelim = raw.endsWith("#") || raw.endsWith("-") || raw.endsWith("_")
        val prefix = if (hasLeadingDelim) "" else "(?:^|[-_#\\s])"
        val suffix = if (hasTrailingDelim) "" else "(?:$|[-_#\\s])"
        return Regex("$prefix$escaped$suffix", RegexOption.IGNORE_CASE)
    }

    fun isLikelyMale(spec: VoiceCandidateSpec): Boolean {
        val lower = spec.name.lowercase()
        val feat = spec.features.joinToString(" ").lowercase()
        if (feat.contains("gender=male") || feat.contains("age=child")) return true
        val hasFemaleTag = feat.contains("gender=female") || femaleRegexes.any { it.containsMatchIn(lower) }
        val hasDisallowedAge = listOf("child", "kid", "boy", "deep", "bass", "baritone").any { tok ->
            Regex("(?:^|[-_#\\s])$tok(?:$|[-_#\\s])").containsMatchIn(lower)
        }
        if (hasDisallowedAge) return true
        return !hasFemaleTag && maleRegexes.any { it.containsMatchIn(lower) }
    }

    fun isLikelyFemale(spec: VoiceCandidateSpec): Boolean {
        val lower = spec.name.lowercase()
        val feat = spec.features.joinToString(" ").lowercase()
        if (isLikelyMale(spec)) return false
        if (feat.contains("gender=female")) return true
        return femaleRegexes.any { it.containsMatchIn(lower) }
    }

    fun rankVoice(spec: VoiceCandidateSpec, targetLocalePrefix: String): Int {
        val locLower = spec.localeTag.lowercase()
        val targetLower = targetLocalePrefix.lowercase()
        if (!locLower.startsWith(targetLower)) return Int.MIN_VALUE

        var score = 0
        if (isLikelyFemale(spec)) score += 200
        else if (isLikelyMale(spec)) score -= 300
        else score += 40 // neutral/unknown gender still preferred over confirmed male

        if (locLower == targetLower) score += 60
        if (spec.isNetwork) score += 35
        score += (spec.quality / 10).coerceIn(0, 60)
        if (spec.name.lowercase().contains("wavenet") || spec.name.lowercase().contains("neural")) score += 25
        return score
    }

    fun selectBestFemaleVoice(
        candidates: List<VoiceCandidateSpec>,
        preferBangla: Boolean,
    ): Pair<VoiceCandidateSpec, Boolean>? {
        if (candidates.isEmpty()) return null
        val localeChain = if (preferBangla) {
            listOf("bn-bd", "bn-in", "bn", "en-in", "en-us", "en")
        } else {
            listOf("en-us", "en-in", "en-gb", "en")
        }
        // Strictly reject confirmed male/deep/child voices across ALL locales
        val allowed = candidates.filterNot { isLikelyMale(it) }
        if (allowed.isEmpty()) return null

        // Pass 1: Prefer confirmed female voices along the locale chain
        for (prefix in localeChain) {
            val femaleRanked = allowed
                .filter { isLikelyFemale(it) }
                .map { spec -> spec to rankVoice(spec, prefix) }
                .filter { it.second > Int.MIN_VALUE }
                .sortedWith(compareByDescending<Pair<VoiceCandidateSpec, Int>> { it.second }.thenBy { it.first.name })
            if (femaleRanked.isNotEmpty()) {
                return femaleRanked.first().first to true
            }
        }
        // Pass 2: Fallback to neutral/untagged non-male voice only if zero female voices exist
        for (prefix in localeChain) {
            val neutralRanked = allowed
                .map { spec -> spec to rankVoice(spec, prefix) }
                .filter { it.second > Int.MIN_VALUE }
                .sortedWith(compareByDescending<Pair<VoiceCandidateSpec, Int>> { it.second }.thenBy { it.first.name })
            if (neutralRanked.isNotEmpty()) {
                return neutralRanked.first().first to false
            }
        }
        return null
    }
}

/**
 * Splits long replies cleanly on sentence boundaries (।, ., ?, !) so TTS never cuts off mid-word.
 */
object TtsTextChunker {
    fun chunk(raw: String, maxChunkChars: Int = 360): List<String> {
        val cleaned = raw.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxChunkChars) return listOf(cleaned)

        val sentences = cleaned.split(Regex("(?<=[।.!?])\\s+")).filter { it.isNotBlank() }
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        for (s in sentences) {
            if (s.length > maxChunkChars) {
                if (buf.isNotEmpty()) {
                    out.add(buf.toString().trim())
                    buf.clear()
                }
                var idx = 0
                while (idx < s.length) {
                    val end = (idx + maxChunkChars).coerceAtMost(s.length)
                    val cut = if (end < s.length) s.lastIndexOf(' ', end).takeIf { it > idx } ?: end else end
                    out.add(s.substring(idx, cut).trim())
                    idx = cut
                    while (idx < s.length && s[idx] == ' ') idx++
                }
            } else if (buf.length + s.length + 1 <= maxChunkChars) {
                if (buf.isNotEmpty()) buf.append(' ')
                buf.append(s)
            } else {
                if (buf.isNotEmpty()) out.add(buf.toString().trim())
                buf.clear()
                buf.append(s)
            }
        }
        if (buf.isNotEmpty()) out.add(buf.toString().trim())
        return out.filter { it.isNotBlank() }
    }

    /**
     * Fast-start chunker: keeps the very first spoken chunk short (<= 140 chars on a sentence/clause
     * boundary) so TTS begins audio playback immediately while remaining sentences queue seamlessly.
     */
    fun chunkFirstFast(
        raw: String,
        firstChunkMaxChars: Int = 140,
        restChunkMaxChars: Int = 360,
    ): List<String> {
        val cleaned = raw.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= firstChunkMaxChars) return listOf(cleaned)

        val splitMatch = Regex("[।.!?]\\s+|[,;—–]\\s+").findAll(cleaned)
            .map { it.range.last + 1 }
            .firstOrNull { it in 18..firstChunkMaxChars }
        val firstCut = splitMatch
            ?: cleaned.lastIndexOf(' ', firstChunkMaxChars).takeIf { it > 18 }
            ?: firstChunkMaxChars.coerceAtMost(cleaned.length)

        val first = cleaned.substring(0, firstCut).trim()
        val tail = cleaned.substring(firstCut).trim()
        return if (tail.isEmpty()) listOf(first) else listOf(first) + chunk(tail, restChunkMaxChars)
    }
}

/**
 * Enforces foreground-only privacy and avoids reopening the microphone behind an external
 * app launch or an open confirmation/PIN dialog.
 */
object ContinuousVoicePolicy {
    private val externalNavigationActions = setOf(
        "OPEN_APP", "OPEN_CAMERA", "OPEN_GALLERY", "OPEN_BROWSER", "OPEN_SETTINGS",
        "OPEN_CONTACTS", "OPEN_MESSAGES", "OPEN_MUSIC", "OPEN_EMAIL", "OPEN_CALENDAR",
        "OPEN_FILES", "OPEN_CALCULATOR", "CALL", "CALL_LOG", "CALL_RESTRICTED_INFO",
        "SMS", "DRAFT_MESSAGE", "EMAIL", "MAPS", "WEB_SEARCH", "MEDIA_SEARCH",
        "SHARE_MEDIA", "ALARM", "TIMER", "STOPWATCH", "CALENDAR_EVENT",
        "PLAY_STORE_UPDATE", "LOCK_SCREEN", "GO_HOME", "SWITCH_APP", "CLOSE_APP",
        "SOS",
    )

    fun shouldAutoRelistenAfterSpeech(
        enabledByUser: Boolean,
        isAppInForeground: Boolean,
        hasMicPermission: Boolean,
        hasPendingDialog: Boolean,
        isAlreadyListening: Boolean,
        lastActionType: String,
    ): Boolean {
        if (!enabledByUser || !isAppInForeground || !hasMicPermission) return false
        if (hasPendingDialog || isAlreadyListening) return false
        if (lastActionType.uppercase() in externalNavigationActions) return false
        return true
    }
}

/**
 * Thread-safe session token guard guaranteeing:
 * - Duplicate onResults / onError callbacks in the same session are processed at most ONCE.
 * - Stale callbacks arriving after cancelActiveSession() or after a new session starts are dropped.
 * - Pending retry runnables check isActive(sessionId) so cancellation NEVER reopens the microphone.
 */
class VoiceSessionGuard {
    private val lock = Any()
    private var currentSessionId: Long = 0L
    private var active: Boolean = false
    private var terminalConsumed: Boolean = false

    fun beginSession(): Long = synchronized(lock) {
        currentSessionId += 1L
        active = true
        terminalConsumed = false
        currentSessionId
    }

    fun cancelActiveSession() = synchronized(lock) {
        currentSessionId += 1L
        active = false
        terminalConsumed = true
    }

    fun isActive(sessionId: Long): Boolean = synchronized(lock) {
        active && !terminalConsumed && sessionId == currentSessionId
    }

    fun tryConsumeFinalResult(sessionId: Long): Boolean = synchronized(lock) {
        if (!active || terminalConsumed || sessionId != currentSessionId) return false
        terminalConsumed = true
        active = false
        true
    }

    fun tryConsumeError(sessionId: Long): Boolean = synchronized(lock) {
        if (!active || terminalConsumed || sessionId != currentSessionId) return false
        terminalConsumed = true
        active = false
        true
    }
}

/**
 * Thread-safe guard preventing stale TTS callbacks (onStart, onDone, onError) from an
 * interrupted or completed utterance from clobbering the currently active utterance or phase.
 */
class TtsCallbackGuard {
    private val lock = Any()
    private var token: Long = 0L
    private var activeIds: Set<String> = emptySet()
    private var finalId: String = ""

    fun beginUtterance(utteranceIds: List<String>): Long = synchronized(lock) {
        token += 1L
        activeIds = utteranceIds.toSet()
        finalId = utteranceIds.lastOrNull().orEmpty()
        token
    }

    fun cancelAll(): Long = synchronized(lock) {
        token += 1L
        activeIds = emptySet()
        finalId = ""
        token
    }

    fun currentToken(): Long = synchronized(lock) { token }

    fun acceptStart(utteranceId: String?): Long? = synchronized(lock) {
        if (utteranceId == null || utteranceId !in activeIds) null else token
    }

    fun acceptDone(utteranceId: String?): Long? = synchronized(lock) {
        if (utteranceId == null || utteranceId != finalId || utteranceId !in activeIds) return null
        val captured = token
        activeIds = emptySet()
        finalId = ""
        captured
    }

    fun acceptError(utteranceId: String?): Long? = synchronized(lock) {
        if (utteranceId == null || utteranceId !in activeIds) return null
        val captured = token
        activeIds = emptySet()
        finalId = ""
        captured
    }
}

/**
 * Resilient Android Speech-to-Text + Text-to-Speech controller supporting Bangla (bn-BD / bn-IN)
 * and English (en-US) with:
 * - Single consistent warm refined female voice persona (no random voice switching)
 * - Zero Voice Input / TTS collision (180ms speaker echo guard + instant TTS stop + AudioFocus ducking)
 * - Busy-recognizer retry & partial-result salvage so commands aren't dropped mid-utterance
 * - Sentence-boundary TTS chunking (never cuts off long sentences)
 * - Explicit VoicePhase lifecycle callbacks
 * - Automatic locale fallback (bn-BD -> bn-IN -> en-US) and RecognizerIntent dialog fallback
 */
class VoiceController(
    context: Context,
    private val timingConfig: VoiceTimingConfig = VoiceTimingConfig(),
) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager: AudioManager? = try {
        appContext.getSystemService(AudioManager::class.java)
    } catch (_: Exception) {
        null
    }
    private val bluetoothRouter = BluetoothAudioRouter(appContext)
    private var focusRequest: AudioFocusRequest? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private var ttsSpeechRate: Float = DEFAULT_FEMALE_RATE
    private var ttsPitch: Float = DEFAULT_FEMALE_PITCH
    @Volatile private var offlinePreferred: Boolean = false
    @Volatile private var dynamicContinuationSilenceMs: Long = timingConfig.possiblyCompleteSilenceMillis
    @Volatile private var dynamicPostSpeechPatienceMs: Long = timingConfig.postSpeechPatienceMillis
    private var isReleased: Boolean = false
    @Volatile private var activeListening: Boolean = false
    @Volatile private var activeSpeaking: Boolean = false
    @Volatile private var speechHasStarted: Boolean = false
    @Volatile private var firstPartialRecorded: Boolean = false
    @Volatile private var sessionStartedAtMs: Long = 0L
    @Volatile private var preSpeechRearmsUsed: Int = 0
    private val transcriptStabilizer = TranscriptStabilizer()
    private val traceRecorder = VoiceTraceRecorder()
    private val sessionGuard = VoiceSessionGuard()
    private val ttsGuard = TtsCallbackGuard()
    private var localeAttemptIndex: Int = 0
    private var busyRetryDone: Boolean = false
    private var pendingSpeakDone: (() -> Unit)? = null
    private var pendingStartRunnable: Runnable? = null
    private var pendingRetryRunnable: Runnable? = null
    private var pendingMaxCapRunnable: Runnable? = null
    private var pendingDestroyRunnable: Runnable? = null

    // Cached single consistent female voices per session so persona never jumps randomly
    private var lockedBanglaVoice: Voice? = null
    private var lockedEnglishVoice: Voice? = null
    private var lastVoiceInfo: ActiveVoiceInfo? = null
    @Volatile private var ttsFemaleVoiceBlocked: Boolean = false
    @Volatile private var lastTtsErrorBn: String = ""
    @Volatile private var lastSpokenNormalized: String = ""
    @Volatile private var lastSpokenEnqueuedAtMs: Long = 0L
    @Volatile var ttsLastEnqueueLatencyMs: Long = -1L
        private set
    @Volatile var ttsLastEmotion: VoiceEmotion = VoiceEmotion.CASUAL
        private set

    var onPhaseChanged: ((VoicePhase) -> Unit)? = null
    var onSpeakingChanged: ((Boolean) -> Unit)? = null
    var onVoiceInfoUpdated: ((ActiveVoiceInfo) -> Unit)? = null
    var onStatusHintChanged: ((String) -> Unit)? = null
    var onBluetoothRouteChanged: ((BluetoothAudioRouteStatus) -> Unit)? = null
    var onTtsErrorChanged: ((String) -> Unit)? = null

    fun getLastTtsErrorBn(): String = lastTtsErrorBn

    fun getLastPipelineSummary(): VoicePipelineSummary = traceRecorder.summarize()

    fun markPipelineStage(stage: VoicePipelineStage, detail: String = "") {
        traceRecorder.markCurrent(stage, detail)
        if (stage == VoicePipelineStage.ACTION_COMPLETED || stage == VoicePipelineStage.TTS_COMPLETED) {
            Log.d(VOICE_TAG, traceRecorder.summarize().formatLogLine())
        }
    }

    private fun cancelScheduledMicRunnables() {
        pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStartRunnable = null
        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRetryRunnable = null
        pendingMaxCapRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingMaxCapRunnable = null
        pendingDestroyRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingDestroyRunnable = null
    }

    init {
        initTtsEngine()
        bluetoothRouter.registerRouteMonitor { route ->
            if (!isReleased) {
                onBluetoothRouteChanged?.invoke(route)
            }
        }
    }

    private fun initTtsEngine() {
        if (isReleased) return
        try {
            tts = TextToSpeech(appContext) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    configureTtsListener()
                    lockSessionFemaleVoices()
                    applyConsistentFemaleVoice(preferBangla = true)
                    tts?.setSpeechRate(ttsSpeechRate)
                    tts?.setPitch(ttsPitch)
                }
            }
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "TTS init skipped/unavailable: ${e.message}")
        }
    }

    private fun configureTtsListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val capturedToken = ttsGuard.acceptStart(utteranceId) ?: return
                activeSpeaking = true
                traceRecorder.markCurrent(VoicePipelineStage.TTS_STARTED, utteranceId.orEmpty())
                mainHandler.post {
                    if (isReleased || capturedToken != ttsGuard.currentToken() || activeListening) return@post
                    onSpeakingChanged?.invoke(true)
                    onPhaseChanged?.invoke(VoicePhase.SPEAKING)
                }
            }

            override fun onDone(utteranceId: String?) {
                val capturedToken = ttsGuard.acceptDone(utteranceId) ?: return
                activeSpeaking = false
                abandonDuckFocus()
                traceRecorder.markCurrent(VoicePipelineStage.TTS_COMPLETED, utteranceId.orEmpty())
                Log.d(VOICE_TAG, traceRecorder.summarize().formatLogLine())
                val cb = pendingSpeakDone
                pendingSpeakDone = null
                mainHandler.post {
                    if (isReleased || capturedToken != ttsGuard.currentToken() || activeListening) return@post
                    onSpeakingChanged?.invoke(false)
                    onPhaseChanged?.invoke(VoicePhase.IDLE)
                    cb?.invoke()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleTtsError(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                handleTtsError(utteranceId)
            }

            private fun handleTtsError(utteranceId: String?) {
                val capturedToken = ttsGuard.acceptError(utteranceId) ?: return
                activeSpeaking = false
                abandonDuckFocus()
                pendingSpeakDone = null
                mainHandler.post {
                    if (isReleased || capturedToken != ttsGuard.currentToken() || activeListening) return@post
                    onSpeakingChanged?.invoke(false)
                    onPhaseChanged?.invoke(VoicePhase.IDLE)
                }
            }
        })
    }

    private fun requestDuckFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                focusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonDuckFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
    }

    private fun lockSessionFemaleVoices() {
        val engine = tts ?: return
        val voices = try {
            engine.voices?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val specs = voices.map { v ->
            v to VoiceCandidateSpec(
                name = v.name.orEmpty(),
                localeTag = v.locale?.toLanguageTag().orEmpty(),
                quality = v.quality,
                isNetwork = v.isNetworkConnectionRequired,
                features = v.features?.toSet().orEmpty(),
            )
        }
        val specList = specs.map { it.second }

        val bnBest = VoicePersonaSelector.selectBestFemaleVoice(specList, preferBangla = true)
        lockedBanglaVoice = bnBest?.let { (spec, _) -> specs.firstOrNull { it.second.name == spec.name }?.first }

        val enBest = VoicePersonaSelector.selectBestFemaleVoice(specList, preferBangla = false)
        lockedEnglishVoice = enBest?.let { (spec, _) -> specs.firstOrNull { it.second.name == spec.name }?.first }

        // Strict policy: if the TTS engine exposed voices and ALL of them were male/child/deep,
        // NEVER silently fall back to a male/child/deep voice!
        ttsFemaleVoiceBlocked = specList.isNotEmpty() && lockedBanglaVoice == null && lockedEnglishVoice == null
        lastTtsErrorBn = if (ttsFemaleVoiceBlocked) {
            "এই ডিভাইসে শুধু male/child/deep TTS ভয়েস পাওয়া গেছে — নারী কণ্ঠের নীতি রক্ষার্থে ভয়েস প্লেব্যাক বন্ধ রাখা হয়েছে। TTS সেটিংস থেকে বাংলা নারী ভয়েস প্যাক ইনস্টল করুন।"
        } else {
            ""
        }
        if (lastTtsErrorBn.isNotBlank()) {
            mainHandler.post { onTtsErrorChanged?.invoke(lastTtsErrorBn) }
        }

        val activeBnSpec = bnBest?.first
        val isBnInstalled = activeBnSpec?.localeTag?.lowercase()?.startsWith("bn") == true
        val isFemale = bnBest?.second == true
        val info = if (ttsFemaleVoiceBlocked) {
            ActiveVoiceInfo(
                name = "Blocked (No Female Voice)",
                localeTag = "unavailable",
                quality = 0,
                isNetwork = false,
                isFemaleMatched = false,
                noteBn = lastTtsErrorBn,
            )
        } else if (activeBnSpec != null) {
            val note = when {
                isBnInstalled && isFemale -> "একক নারী কণ্ঠ সক্রিয় (${activeBnSpec.localeTag}) — ${if (activeBnSpec.isNetwork) "Neural/Network" else "On-device"}।"
                isBnInstalled -> "ডিভাইসে বাংলা ভয়েস আছে তবে নির্দিষ্ট female ট্যাগ পাওয়া যায়নি — সামঞ্জস্যপূর্ণ উষ্ণ নারী পিচ (${DEFAULT_FEMALE_PITCH}x) লক করা আছে। ভালো মানের জন্য TTS সেটিংসে বাংলা নারী ভয়েস প্যাক ডাউনলোড করুন।"
                else -> "এই ডিভাইসে বাংলা TTS ভয়েস প্যাক নেই — ফলোব্যাক হিসেবে ${activeBnSpec.localeTag} ব্যবহৃত হচ্ছে। TTS সেটিংস থেকে বাংলা প্যাক ইনস্টল করুন।"
            }
            ActiveVoiceInfo(
                name = activeBnSpec.name,
                localeTag = activeBnSpec.localeTag,
                quality = activeBnSpec.quality,
                isNetwork = activeBnSpec.isNetwork,
                isFemaleMatched = isFemale,
                noteBn = note,
            )
        } else {
            ActiveVoiceInfo(
                name = "System Default",
                localeTag = "unknown",
                quality = 0,
                isNetwork = false,
                isFemaleMatched = false,
                noteBn = "ডিভাইসে বাংলা TTS ভয়েস তালিকা পাওয়া যায়নি। নিচের বাটনে ট্যাপ করে TTS সেটিংস পরীক্ষা করুন।",
            )
        }
        lastVoiceInfo = info
        mainHandler.post { onVoiceInfoUpdated?.invoke(info) }
    }

    fun getActiveVoiceInfo(): ActiveVoiceInfo? = lastVoiceInfo

    fun setSpeechRate(rate: Float) {
        ttsSpeechRate = rate.coerceIn(0.65f, 1.4f)
        try {
            tts?.setSpeechRate(ttsSpeechRate)
        } catch (_: Exception) {
        }
    }

    fun setPitchOverride(pitch: Float) {
        ttsPitch = pitch.coerceIn(VoiceTimingConfig.MIN_FEMALE_PITCH, VoiceTimingConfig.MAX_FEMALE_PITCH)
        try {
            tts?.setPitch(ttsPitch)
        } catch (_: Exception) {
        }
    }

    fun setPreferOffline(prefer: Boolean) {
        offlinePreferred = prefer
    }

    fun setSpeechTimingOverrides(continuationSilenceMs: Long, postSpeechPatienceMs: Long) {
        dynamicContinuationSilenceMs = continuationSilenceMs.coerceIn(
            VoiceTimingConfig.MIN_CONTINUATION_MS,
            VoiceTimingConfig.MAX_CONTINUATION_MS,
        )
        dynamicPostSpeechPatienceMs = PostSpeechPatienceEngine.clampPatienceMs(postSpeechPatienceMs)
    }

    fun getEffectiveTimingConfig(): VoiceTimingConfig = timingConfig.copy(
        possiblyCompleteSilenceMillis = dynamicContinuationSilenceMs,
        completeSilenceMillis = maxOf(timingConfig.completeSilenceMillis, dynamicPostSpeechPatienceMs),
        postSpeechPatienceMillis = dynamicPostSpeechPatienceMs,
    )

    /**
     * Checks honestly whether the installed TTS engine exposes a local (non-network) Bangla voice pack.
     * Note: Android does not expose a guaranteed public API for offline STT model presence on all OEMs.
     */
    fun hasOnDeviceBanglaTts(): Boolean = try {
        tts?.voices?.any { v ->
            v.locale?.language.equals("bn", ignoreCase = true) && !v.isNetworkConnectionRequired
        } == true
    } catch (_: Exception) {
        false
    }

    fun getBluetoothAudioStatus(): BluetoothAudioRouteStatus = bluetoothRouter.inspectRoute()

    fun getOfflineSttDiagnostics(): OfflineSttDiagnosticReport = OfflineSttDiagnostics.buildReport(
        recognitionServiceAvailable = isSpeechRecognitionAvailable(),
        offlineModePreferred = offlinePreferred,
        onDeviceBanglaTtsAvailable = hasOnDeviceBanglaTts(),
    )

    fun isSpeechRecognitionAvailable(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(appContext)
    } catch (_: Exception) {
        false
    }

    fun canLaunchSpeechDialog(): Boolean = try {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        intent.resolveActivity(appContext.packageManager) != null
    } catch (_: Exception) {
        false
    }

    fun buildRecognizerIntent(languageMode: String, prompt: String = "কথা বলুন (বাংলা বা English)..."): Intent {
        val localeTag = when (languageMode.uppercase()) {
            "EN" -> "en-US"
            "BN" -> "bn-BD"
            else -> "bn-BD"
        }
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offlinePreferred)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, timingConfig.minListeningMillis)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, maxOf(timingConfig.completeSilenceMillis, dynamicPostSpeechPatienceMs))
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, dynamicContinuationSilenceMs)
        }
    }

    private fun localeFallbackChain(languageMode: String): List<String> = when (languageMode.uppercase()) {
        "EN" -> listOf("en-US", "en-GB")
        "BN" -> listOf("bn-BD", "bn-IN", "en-US")
        else -> listOf("bn-BD", "bn-IN", "en-US")
    }

    fun startListening(
        languageMode: String,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit,
        onListeningChanged: (Boolean) -> Unit,
        onRmsChanged: (Float) -> Unit = {},
        onFallbackToDialog: (() -> Unit)? = null,
        onFinalAlternatives: ((List<String>) -> Unit)? = null,
    ) {
        // Collision guard: listening ALWAYS silences any ongoing TTS immediately,
        // and only adds the 180ms speaker echo guard when TTS was genuinely speaking.
        val wasSpeaking = activeSpeaking
        if (wasSpeaking) stopSpeaking()
        cancelScheduledMicRunnables()
        val sessionId = sessionGuard.beginSession()
        transcriptStabilizer.reset()
        speechHasStarted = false
        firstPartialRecorded = false
        preSpeechRearmsUsed = 0
        sessionStartedAtMs = android.os.SystemClock.elapsedRealtime()
        traceRecorder.beginSession(sessionId, "lang=$languageMode wasSpeaking=$wasSpeaking")
        val delayMs = if (wasSpeaking) timingConfig.speakerEchoGuardMs else 0L
        val startTask = Runnable {
            pendingStartRunnable = null
            if (isReleased || !sessionGuard.isActive(sessionId)) return@Runnable
            localeAttemptIndex = 0
            busyRetryDone = false
            startListeningInternal(
                sessionId = sessionId,
                languageMode = languageMode,
                locales = localeFallbackChain(languageMode),
                onPartialResult = onPartialResult,
                onFinalResult = onFinalResult,
                onError = onError,
                onListeningChanged = onListeningChanged,
                onRmsChanged = onRmsChanged,
                onFallbackToDialog = onFallbackToDialog,
                onFinalAlternatives = onFinalAlternatives,
            )
        }
        pendingStartRunnable = startTask
        when {
            delayMs > 0L -> mainHandler.postDelayed(startTask, delayMs)
            Looper.myLooper() == Looper.getMainLooper() -> startTask.run()
            else -> mainHandler.post(startTask)
        }
    }

    private fun startListeningInternal(
        sessionId: Long,
        languageMode: String,
        locales: List<String>,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit,
        onListeningChanged: (Boolean) -> Unit,
        onRmsChanged: (Float) -> Unit,
        onFallbackToDialog: (() -> Unit)?,
        onFinalAlternatives: ((List<String>) -> Unit)?,
    ) {
        if (isReleased || !sessionGuard.isActive(sessionId)) return

        if (!isSpeechRecognitionAvailable()) {
            if (!sessionGuard.tryConsumeError(sessionId)) return
            traceRecorder.mark(sessionId, VoicePipelineStage.ERROR, "recognition_unavailable")
            if (onFallbackToDialog != null && canLaunchSpeechDialog()) {
                activeListening = false
                onListeningChanged(false)
                onFallbackToDialog()
            } else {
                activeListening = false
                onListeningChanged(false)
                onPhaseChanged?.invoke(VoicePhase.IDLE)
                onError("এই ডিভাইসে ভয়েস রিকগনিশন সার্ভিস নেই। নিচে লিখে কমান্ড দিন অথবা Google Voice প্যাকেজ চালু করুন।")
            }
            return
        }

        destroyRecognizerImmediate()

        val activeLocale = locales.getOrElse(localeAttemptIndex) { "en-US" }
        try {
            bluetoothRouter.routeForVoiceSession()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            speechRecognizer = recognizer
            activeListening = true
            traceRecorder.mark(sessionId, VoicePipelineStage.LISTENING_STARTED, "locale=$activeLocale rearm=$preSpeechRearmsUsed")
            onListeningChanged(true)
            onPhaseChanged?.invoke(VoicePhase.LISTENING)

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!sessionGuard.isActive(sessionId)) return
                    activeListening = true
                    traceRecorder.mark(sessionId, VoicePipelineStage.READY_FOR_SPEECH, activeLocale)
                    onListeningChanged(true)
                    onPhaseChanged?.invoke(VoicePhase.LISTENING)
                }

                override fun onBeginningOfSpeech() {
                    if (!sessionGuard.isActive(sessionId)) return
                    speechHasStarted = true
                    activeListening = true
                    traceRecorder.mark(sessionId, VoicePipelineStage.SPEECH_STARTED, activeLocale)
                    onListeningChanged(true)
                    onPhaseChanged?.invoke(VoicePhase.LISTENING)
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (!sessionGuard.isActive(sessionId)) return
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    if (normalized > 0.35f && !speechHasStarted) {
                        traceRecorder.mark(sessionId, VoicePipelineStage.AUDIO_RECEIVED, "rms=%.2f".format(normalized))
                    }
                    onRmsChanged(normalized)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    if (!sessionGuard.isActive(sessionId)) return
                    traceRecorder.mark(sessionId, VoicePipelineStage.SILENCE_DETECTED)
                    traceRecorder.mark(sessionId, VoicePipelineStage.END_OF_SPEECH)
                    onRmsChanged(0f)
                    onPhaseChanged?.invoke(VoicePhase.RECOGNIZING)
                    onStatusHintChanged?.invoke("কথা বোঝা হচ্ছে...")
                    // NEVER erase user's stabilized partial transcript with a placeholder string!
                    if (!transcriptStabilizer.hasSpeech()) {
                        onPartialResult("শুনছি... কথা বলুন")
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onError(error: Int) {
                    if (isReleased || !sessionGuard.isActive(sessionId)) return
                    onRmsChanged(0f)
                    destroyRecognizerImmediate()

                    // Pre-speech patience: if user paused 1-5s before starting to speak,
                    // silently re-arm listening so the mic does NOT die before they speak!
                    val elapsedMs = (android.os.SystemClock.elapsedRealtime() - sessionStartedAtMs).coerceAtLeast(0L)
                    if (PreSpeechPatiencePolicy.shouldSilentlyRearm(
                            errorCode = error,
                            speechHasStarted = speechHasStarted,
                            hasCapturedPartial = transcriptStabilizer.hasSpeech(),
                            rearmsUsed = preSpeechRearmsUsed,
                            elapsedSinceStartMs = elapsedMs,
                            config = timingConfig,
                        )
                    ) {
                        preSpeechRearmsUsed += 1
                        traceRecorder.mark(sessionId, VoicePipelineStage.PRE_SPEECH_REARM, "error=$error elapsed=${elapsedMs}ms")
                        activeListening = true
                        val rearmTask = Runnable {
                            pendingRetryRunnable = null
                            if (isReleased || !sessionGuard.isActive(sessionId)) return@Runnable
                            startListeningInternal(
                                sessionId, languageMode, locales, onPartialResult, onFinalResult,
                                onError, onListeningChanged, onRmsChanged, onFallbackToDialog,
                                onFinalAlternatives
                            )
                        }
                        pendingRetryRunnable = rearmTask
                        mainHandler.postDelayed(rearmTask, timingConfig.preSpeechRearmDelayMs)
                        return
                    }

                    activeListening = false

                    val isLanguageError = error == 12 /* ERROR_LANGUAGE_NOT_SUPPORTED */ ||
                        error == 13 /* ERROR_LANGUAGE_UNAVAILABLE */
                    if (isLanguageError && localeAttemptIndex + 1 < locales.size) {
                        localeAttemptIndex++
                        Log.i(VOICE_TAG, "Retrying voice recognition with fallback locale ${locales[localeAttemptIndex]}")
                        traceRecorder.mark(sessionId, VoicePipelineStage.PRE_SPEECH_REARM, "locale_fallback=${locales[localeAttemptIndex]}")
                        val retryTask = Runnable {
                            pendingRetryRunnable = null
                            if (isReleased || !sessionGuard.isActive(sessionId)) return@Runnable
                            startListeningInternal(
                                sessionId, languageMode, locales, onPartialResult, onFinalResult,
                                onError, onListeningChanged, onRmsChanged, onFallbackToDialog,
                                onFinalAlternatives
                            )
                        }
                        pendingRetryRunnable = retryTask
                        mainHandler.postDelayed(retryTask, timingConfig.localeRetryDelayMs)
                        return
                    }

                    // One-shot retry for transient ERROR_RECOGNIZER_BUSY (rapid tap / prior teardown)
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && !busyRetryDone) {
                        busyRetryDone = true
                        traceRecorder.mark(sessionId, VoicePipelineStage.PRE_SPEECH_REARM, "busy_retry")
                        val busyTask = Runnable {
                            pendingRetryRunnable = null
                            if (isReleased || !sessionGuard.isActive(sessionId)) return@Runnable
                            startListeningInternal(
                                sessionId, languageMode, locales, onPartialResult, onFinalResult,
                                onError, onListeningChanged, onRmsChanged, onFallbackToDialog,
                                onFinalAlternatives
                            )
                        }
                        pendingRetryRunnable = busyTask
                        mainHandler.postDelayed(busyTask, timingConfig.busyRetryDelayMs)
                        return
                    }

                    // Salvage stabilized partial transcript if recognizer timed out or returned NO_MATCH
                    val salvaged = transcriptStabilizer.bestTranscript().trim()
                    if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                        salvaged.length >= 2
                    ) {
                        if (!sessionGuard.tryConsumeFinalResult(sessionId)) return
                        traceRecorder.mark(sessionId, VoicePipelineStage.FINAL_RECEIVED, "salvaged_len=${salvaged.length}")
                        transcriptStabilizer.reset()
                        onListeningChanged(false)
                        onPhaseChanged?.invoke(VoicePhase.PROCESSING)
                        if (onFinalAlternatives != null) onFinalAlternatives(listOf(salvaged))
                        else onFinalResult(salvaged)
                        return
                    }

                    if (!sessionGuard.tryConsumeError(sessionId)) return
                    traceRecorder.mark(sessionId, VoicePipelineStage.ERROR, "code=$error elapsed=${elapsedMs}ms")
                    Log.w(VOICE_TAG, "Voice error: code=$error ${traceRecorder.summarize().formatLogLine()}")

                    val canTryDialog = onFallbackToDialog != null && canLaunchSpeechDialog() && error in setOf(
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_SERVER,
                        11, /* ERROR_SERVER_DISCONNECTED */
                        12,
                        13,
                    )
                    if (canTryDialog) {
                        onListeningChanged(false)
                        onFallbackToDialog()
                        return
                    }

                    onListeningChanged(false)
                    onPhaseChanged?.invoke(VoicePhase.IDLE)
                    onError(mapErrorMessage(error))
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!sessionGuard.isActive(sessionId)) return
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val first = matches?.firstOrNull()?.trim().orEmpty()
                    if (first.isNotBlank() && !transcriptStabilizer.isStatusPlaceholder(first)) {
                        speechHasStarted = true
                        val stabilized = transcriptStabilizer.onPartial(first)
                        if (!firstPartialRecorded) {
                            firstPartialRecorded = true
                            traceRecorder.mark(sessionId, VoicePipelineStage.FIRST_PARTIAL, "len=${stabilized.length}")
                        } else {
                            traceRecorder.mark(sessionId, VoicePipelineStage.PARTIAL_UPDATED, "len=${stabilized.length}")
                        }
                        if (stabilized.isNotBlank()) onPartialResult(stabilized)
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (isReleased || !sessionGuard.tryConsumeFinalResult(sessionId)) return
                    activeListening = false
                    onRmsChanged(0f)
                    val rawMatches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val resolved = transcriptStabilizer.resolveFinalAlternatives(rawMatches)
                    transcriptStabilizer.reset()
                    traceRecorder.mark(sessionId, VoicePipelineStage.FINAL_RECEIVED, "alts=${resolved.size}")
                    onListeningChanged(false)
                    onPhaseChanged?.invoke(VoicePhase.PROCESSING)
                    destroyRecognizerImmediate()
                    if (resolved.isNotEmpty()) {
                        if (onFinalAlternatives != null) onFinalAlternatives(resolved)
                        else onFinalResult(resolved.first())
                    } else {
                        onPhaseChanged?.invoke(VoicePhase.IDLE)
                        onError("কোনো কথা শনাক্ত হয়নি — আবার চেষ্টা করুন।")
                    }
                }
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLocale)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLocale)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offlinePreferred)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, timingConfig.minListeningMillis)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, maxOf(timingConfig.completeSilenceMillis, dynamicPostSpeechPatienceMs))
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, dynamicContinuationSilenceMs)
            }
            recognizer.startListening(intent)
            // Hard bounded max-duration guard (60s) so recognizer can NEVER stay stuck open forever
            val maxCapTask = Runnable {
                if (!isReleased && sessionGuard.isActive(sessionId)) {
                    traceRecorder.mark(sessionId, VoicePipelineStage.ERROR, "max_duration_cap_${timingConfig.maxListeningMillis}ms")
                    val salvaged = transcriptStabilizer.bestTranscript().trim()
                    if (salvaged.length >= 2 && sessionGuard.tryConsumeFinalResult(sessionId)) {
                        activeListening = false
                        destroyRecognizerImmediate()
                        onListeningChanged(false)
                        onPhaseChanged?.invoke(VoicePhase.PROCESSING)
                        if (onFinalAlternatives != null) onFinalAlternatives(listOf(salvaged))
                        else onFinalResult(salvaged)
                    } else if (sessionGuard.tryConsumeError(sessionId)) {
                        activeListening = false
                        destroyRecognizerImmediate()
                        onListeningChanged(false)
                        onPhaseChanged?.invoke(VoicePhase.IDLE)
                        onError("সর্বোচ্চ শোনার সময় (${timingConfig.maxListeningMillis / 1000L} সেকেন্ড) শেষ হয়েছে — আবার চেষ্টা করুন।")
                    }
                }
            }
            pendingMaxCapRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingMaxCapRunnable = maxCapTask
            mainHandler.postDelayed(maxCapTask, timingConfig.maxListeningMillis)
        } catch (e: Exception) {
            if (!sessionGuard.tryConsumeError(sessionId)) return
            activeListening = false
            destroyRecognizerImmediate()
            traceRecorder.mark(sessionId, VoicePipelineStage.ERROR, "exception=${e.javaClass.simpleName}")
            onListeningChanged(false)
            onPhaseChanged?.invoke(VoicePhase.IDLE)
            Log.e(VOICE_TAG, "Failed to start SpeechRecognizer", e)
            if (onFallbackToDialog != null && canLaunchSpeechDialog()) {
                onFallbackToDialog()
            } else {
                onError(e.localizedMessage ?: "মাইক্রোফোন চালু করা যায়নি। নিচে লিখে কমান্ড দিন।")
            }
        }
    }

    private fun mapErrorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "অডিও রেকর্ড করা যায়নি। অন্য কোনো অ্যাপ মাইক ব্যবহার করছে কি না দেখুন।"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "ইন্টারনেট সমস্যা — অফলাইন কমান্ড নিচে টাইপ করতে পারেন।"
        SpeechRecognizer.ERROR_NO_MATCH -> "কথা স্পষ্ট বোঝা যায়নি — আরেকটু কাছে থেকে বলুন।"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "কোনো শব্দ শোনা যায়নি — আবার ট্যাপ করে বলুন।"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "মাইক্রোফোন অনুমতি দিন (Settings → Permissions)।"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ভয়েস ইঞ্জিন ব্যস্ত — ১ সেকেন্ড পর আবার চেষ্টা করুন।"
        SpeechRecognizer.ERROR_CLIENT -> "ভয়েস সেশন রিসেট হয়েছে — আবার ট্যাপ করুন।"
        12, 13 -> "বাংলা ভয়েস প্যাক অনুপলব্ধ — English বা টেক্সট কমান্ড ব্যবহার করুন।"
        else -> "ভয়েস ইনপুট ব্যর্থ (কোড: $error)। নিচে টাইপ বা ডায়ালগ মোড ব্যবহার করুন।"
    }

    fun stopListening() {
        sessionGuard.cancelActiveSession()
        activeListening = false
        speechHasStarted = false
        cancelScheduledMicRunnables()
        transcriptStabilizer.reset()
        bluetoothRouter.releaseVoiceRoute()
        traceRecorder.markCurrent(VoicePipelineStage.LISTENING_STOPPED)
        val destroyTask = Runnable {
            pendingDestroyRunnable = null
            destroyRecognizerImmediate()
            if (!activeSpeaking) onPhaseChanged?.invoke(VoicePhase.IDLE)
        }
        pendingDestroyRunnable = destroyTask
        mainHandler.post(destroyTask)
    }

    private fun destroyRecognizerImmediate() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
    }

    fun isListening(): Boolean = activeListening
    fun isSpeaking(): Boolean = activeSpeaking

    /**
     * Collision-safe, emotion-aware natural female TTS speak:
     * - NEVER interrupts an active microphone listening session.
     * - Suppresses duplicate utterances triggered within 1,200ms while actively speaking.
     * - Normalizes Bangla/Banglish/English abbreviations, currency, percentages, and markdown.
     * - Uses fast short-first chunking so audio playback begins immediately.
     * - Applies subtle, female-locked emotional prosody (never robotic, childish, or male/deep).
     */
    fun speak(
        text: String,
        rateOverride: Float? = null,
        emotionOverride: VoiceEmotion? = null,
        actionTypeHint: String = "",
        isErrorHint: Boolean = false,
        onDone: (() -> Unit)? = null,
    ): Boolean {
        if (text.isBlank() || isReleased) return false
        val enqueueStartMs = android.os.SystemClock.elapsedRealtime()
        if (!ttsReady) {
            lastTtsErrorBn = "এই ডিভাইসে TTS ইঞ্জিন এখনো প্রস্তুত বা উপলব্ধ নয় — উত্তরটি স্ক্রিনে দেখানো হচ্ছে।"
            mainHandler.post { onTtsErrorChanged?.invoke(lastTtsErrorBn) }
            if (tts == null) initTtsEngine()
            return false
        }
        if (ttsFemaleVoiceBlocked) {
            lastTtsErrorBn = "কোনো নারী/নিরাপদ কণ্ঠ পাওয়া যায়নি (male/child/deep ভয়েস ব্লক করা হয়েছে) — উত্তরটি স্ক্রিনে দেখানো হচ্ছে।"
            mainHandler.post { onTtsErrorChanged?.invoke(lastTtsErrorBn) }
            return false
        }
        if (activeListening) {
            Log.d(VOICE_TAG, "Skipped TTS speak while microphone is actively listening to prevent collision.")
            return false
        }
        val polishedText = SpeechPronunciationNormalizer.normalizeForSpeech(text)
        if (polishedText.isBlank()) return false

        // Suppress accidental duplicate stutter within 1.2s while the exact same reply is speaking
        val nowWallMs = System.currentTimeMillis()
        if (activeSpeaking && polishedText == lastSpokenNormalized && nowWallMs - lastSpokenEnqueuedAtMs in 0L..1_200L) {
            return true
        }
        lastSpokenNormalized = polishedText
        lastSpokenEnqueuedAtMs = nowWallMs

        val emotion = emotionOverride ?: VoiceEmotionProsodyEngine.classify(
            text = text,
            actionType = actionTypeHint,
            isError = isErrorHint,
        )
        ttsLastEmotion = emotion
        val prosody = VoiceEmotionProsodyEngine.computeEffectiveProsody(
            basePitch = ttsPitch,
            baseRate = rateOverride ?: ttsSpeechRate,
            emotion = emotion,
        )

        return try {
            val chunks = TtsTextChunker.chunkFirstFast(polishedText)
            if (chunks.isEmpty()) return false
            val stamp = System.currentTimeMillis()
            val ids = chunks.indices.map { idx -> "shuvo_tts_${stamp}_$idx" }
            val capturedToken = ttsGuard.beginUtterance(ids)
            pendingSpeakDone = onDone
            activeSpeaking = true
            requestDuckFocus()
            val hasBangla = polishedText.any { it in '\u0980'..'\u09FF' }
            if (!applyConsistentFemaleVoice(preferBangla = hasBangla)) {
                ttsGuard.cancelAll()
                activeSpeaking = false
                pendingSpeakDone = null
                abandonDuckFocus()
                lastTtsErrorBn = "নিরাপদ নারী TTS ভয়েস সেট করা যায়নি — fake ভয়েস ব্যবহার করা হয়নি।"
                mainHandler.post { onTtsErrorChanged?.invoke(lastTtsErrorBn) }
                return false
            }
            tts?.setSpeechRate(prosody.effectiveRate)
            tts?.setPitch(prosody.effectivePitch)
            var failed = false
            chunks.forEachIndexed { idx, piece ->
                val res = tts?.speak(
                    piece,
                    if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                    null,
                    ids[idx],
                )
                if (res == TextToSpeech.ERROR) failed = true
            }
            ttsLastEnqueueLatencyMs = (android.os.SystemClock.elapsedRealtime() - enqueueStartMs).coerceAtLeast(0L)
            if (failed && ttsGuard.currentToken() == capturedToken) {
                try { tts?.stop() } catch (_: Exception) {}
                ttsGuard.cancelAll()
                activeSpeaking = false
                pendingSpeakDone = null
                abandonDuckFocus()
                mainHandler.post {
                    onSpeakingChanged?.invoke(false)
                    if (!activeListening) onPhaseChanged?.invoke(VoicePhase.IDLE)
                }
                false
            } else {
                true
            }
        } catch (e: Exception) {
            ttsGuard.cancelAll()
            activeSpeaking = false
            pendingSpeakDone = null
            abandonDuckFocus()
            Log.w(VOICE_TAG, "TTS speak failed: ${e.message}")
            false
        }
    }

    fun speakSlowEnglish(wordOrPhrase: String): Boolean =
        speak(wordOrPhrase, rateOverride = 0.78f)

    private fun applyConsistentFemaleVoice(preferBangla: Boolean): Boolean {
        val engine = tts ?: return false
        if (ttsFemaleVoiceBlocked) return false
        val chosenVoice = if (preferBangla) lockedBanglaVoice ?: lockedEnglishVoice else lockedEnglishVoice ?: lockedBanglaVoice
        if (chosenVoice != null) {
            try {
                engine.voice = chosenVoice
                return true
            } catch (_: Exception) {
            }
        }
        // Only allow locale fallback when the engine exposed NO voice list at all (avoiding male/child/deep bypass)
        val exposedCount = try { engine.voices?.size ?: 0 } catch (_: Exception) { 0 }
        if (exposedCount > 0) return false
        val candidates = if (preferBangla) {
            listOf(Locale.forLanguageTag("bn-BD"), Locale.forLanguageTag("bn-IN"), Locale.US, Locale.getDefault())
        } else {
            listOf(Locale.US, Locale.UK, Locale.getDefault())
        }
        for (locale in candidates) {
            val res = try {
                engine.setLanguage(locale)
            } catch (_: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                return true
            }
        }
        return false
    }

    fun stopSpeaking() {
        ttsGuard.cancelAll()
        activeSpeaking = false
        pendingSpeakDone = null
        abandonDuckFocus()
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        mainHandler.post {
            onSpeakingChanged?.invoke(false)
            if (!activeListening) onPhaseChanged?.invoke(VoicePhase.IDLE)
        }
    }

    fun release() {
        isReleased = true
        sessionGuard.cancelActiveSession()
        ttsGuard.cancelAll()
        cancelScheduledMicRunnables()
        mainHandler.removeCallbacksAndMessages(null)
        activeListening = false
        activeSpeaking = false
        speechHasStarted = false
        pendingSpeakDone = null
        onPhaseChanged = null
        onSpeakingChanged = null
        onVoiceInfoUpdated = null
        onStatusHintChanged = null
        onBluetoothRouteChanged = null
        onTtsErrorChanged = null
        transcriptStabilizer.reset()
        bluetoothRouter.unregisterRouteMonitor()
        bluetoothRouter.releaseVoiceRoute()
        abandonDuckFocus()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            destroyRecognizerImmediate()
        } else {
            mainHandler.post { destroyRecognizerImmediate() }
        }
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        } finally {
            tts = null
            ttsReady = false
        }
    }

    companion object {
        // Warm, refined, natural female voice persona defaults (never robotic/squeaky)
        const val DEFAULT_FEMALE_PITCH = 1.03f
        const val DEFAULT_FEMALE_RATE = 0.96f
    }
}
