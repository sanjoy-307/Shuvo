package com.example.core

import kotlin.math.sqrt

enum class HandsFreeWakeState(val labelBn: String) {
    STOPPED("বন্ধ"),
    STARTING("চালু হচ্ছে..."),
    STANDBY_LISTENING_VAD("স্ট্যান্ডবাই — ভয়েস অ্যাক্টিভিটি শুনছে (দৃশ্যমান নোটিফিকেশন চালু)"),
    WAKE_HANDOFF_TO_STT("“Hey Shuvo” যাচাইয়ের জন্য STT চালু হচ্ছে..."),
    PAUSED_FOR_ACTIVE_STT("কমান্ড শোনা চলছে (স্ট্যান্ডবাই বিরত)"),
    PAUSED_FOR_TTS("Shuvo উত্তর বলছে (ইকো গার্ড চালু)"),
    ERROR_STOPPED("ত্রুটির কারণে বন্ধ হয়েছে"),
}

data class HandsFreeWakeSnapshot(
    val running: Boolean = false,
    val state: HandsFreeWakeState = HandsFreeWakeState.STOPPED,
    val startedAtMs: Long = 0L,
    val lastActivityMs: Long = 0L,
    val lastWakeTimestampMs: Long = 0L,
    val idleDurationMs: Long = 0L,
    val wakeHandOffCount: Int = 0,
    val wakePhraseConfirmedCount: Int = 0,
    val falseWakeRejectedCount: Int = 0,
    val audioRecordErrorCount: Int = 0,
    val lastStopReason: String = "",
    val bluetoothRouteMode: BluetoothRouteMode = BluetoothRouteMode.PHONE_SPEAKER_OR_MIC,
)

/**
 * Pluggable interface for a true custom neural/DSP keyword spotter (e.g. a trained
 * TFLite/ONNX/Porcupine "Hey Shuvo" model) that can be dropped in without changing
 * the foreground service or Universal Voice Action Engine.
 */
interface KeywordSpotterEngine {
    val engineId: String
    val supportsDirectPhraseDetection: Boolean
    fun processPcmFrame(samples: ShortArray, sampleCount: Int, nowMs: Long): Boolean
    fun reset()
}

/**
 * Stage-1 low-power PCM acoustic Voice Activity Detector (16 kHz mono 16-bit PCM).
 *
 * Honest capability boundary:
 * - This detects sustained human-band speech energy (RMS + zero-crossing rate + min consecutive frames)
 *   so the visible foreground microphone service stays alive beyond the 60s SpeechRecognizer cap
 *   (10 / 20 / 30+ minutes idle) and hands off to Stage-2 SpeechRecognizer for actual phrase verification
 *   ("Hey Shuvo" / "হে শুভ").
 * - It is NOT a custom-trained neural "Hey Shuvo" keyword model.
 */
class AcousticVoiceActivityDetector(
    private val minRmsThreshold: Double = 900.0,
    private val maxRmsCeiling: Double = 32_768.0,
    private val minZcrRatio: Double = 0.015,
    private val maxZcrRatio: Double = 0.45,
    private val requiredConsecutiveFrames: Int = 3,
    private val cooldownMs: Long = 1_500L,
) : KeywordSpotterEngine {
    override val engineId: String = "shuvo_pcm_vad_stage1"
    override val supportsDirectPhraseDetection: Boolean = false

    private var consecutiveSpeechFrames: Int = 0
    private var lastTriggerAtMs: Long = -cooldownMs

    override fun processPcmFrame(samples: ShortArray, sampleCount: Int, nowMs: Long): Boolean {
        val len = sampleCount.coerceIn(0, samples.size)
        if (len < 64) return false

        // Cooldown prevents duplicate burst triggers from the same utterance
        if (nowMs - lastTriggerAtMs < cooldownMs) {
            consecutiveSpeechFrames = 0
            return false
        }

        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSign = samples[0] >= 0
        for (i in 0 until len) {
            val s = samples[i].toDouble()
            sumSq += s * s
            val curSign = samples[i] >= 0
            if (curSign != prevSign) {
                zeroCrossings++
                prevSign = curSign
            }
        }
        val rms = sqrt(sumSq / len)
        val zcr = zeroCrossings.toDouble() / len

        val looksLikeSpeech = rms in minRmsThreshold..maxRmsCeiling && zcr in minZcrRatio..maxZcrRatio
        if (looksLikeSpeech) {
            consecutiveSpeechFrames++
            if (consecutiveSpeechFrames >= requiredConsecutiveFrames) {
                consecutiveSpeechFrames = 0
                lastTriggerAtMs = nowMs
                return true
            }
        } else {
            consecutiveSpeechFrames = 0
        }
        return false
    }

    override fun reset() {
        consecutiveSpeechFrames = 0
        lastTriggerAtMs = -cooldownMs
    }
}

sealed interface WakePhraseCheckResult {
    data class Confirmed(val trailingCommand: String, val handoffToken: Long) : WakePhraseCheckResult
    data class RejectedBackgroundNoise(val rawTranscript: String, val handoffToken: Long) : WakePhraseCheckResult
    data class IgnoredStaleToken(val token: Long) : WakePhraseCheckResult
}

/**
 * Pure, deterministic state coordinator for Two-Stage Hands-Free Wake:
 *
 * Standby (10 / 20 / 30+ min, NOT limited by the 60s SpeechRecognizer command cap!)
 *  -> Acoustic VAD triggers Stage-2 STT handoff (with unique handoffToken)
 *  -> SpeechRecognizer checks real spoken transcript for "Hey Shuvo" / "হে শুভ"
 *  -> Confirmed: execute command & female TTS -> 220ms echo + 300ms decay guard -> back to Standby
 *  -> Rejected noise/chatter: increment falseWakeRejectedCount -> quietly back to Standby
 *
 * Also enforces:
 * - Duplicate/stale handoff token rejection
 * - TTS/STT collision protection (pauses VAD while speaking or while active STT runs)
 * - Manual mode never runs hands-free standby wake
 */
class TwoStageWakeCoordinator(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val spotter: KeywordSpotterEngine = AcousticVoiceActivityDetector(),
) {
    private val lock = Any()
    private var snapshot = HandsFreeWakeSnapshot()
    private var activeHandoffToken: Long = 0L
    private var handoffInFlight: Boolean = false
    private var resumeAllowedAtMs: Long = 0L

    fun currentSnapshot(): HandsFreeWakeSnapshot = synchronized(lock) {
        val idle = if (snapshot.running && snapshot.state == HandsFreeWakeState.STANDBY_LISTENING_VAD) {
            (clockMs() - snapshot.lastActivityMs).coerceAtLeast(0L)
        } else {
            snapshot.idleDurationMs
        }
        snapshot.copy(idleDurationMs = idle)
    }

    fun startStandby(mode: AssistantMode, hasMicPermission: Boolean): Boolean = synchronized(lock) {
        if (mode != AssistantMode.AUTO) {
            snapshot = snapshot.copy(
                running = false,
                state = HandsFreeWakeState.STOPPED,
                lastStopReason = "manual_mode_disallows_standby",
            )
            return false
        }
        if (!hasMicPermission) {
            snapshot = snapshot.copy(
                running = false,
                state = HandsFreeWakeState.ERROR_STOPPED,
                lastStopReason = "mic_permission_missing",
            )
            return false
        }
        val now = clockMs()
        spotter.reset()
        handoffInFlight = false
        resumeAllowedAtMs = 0L
        snapshot = HandsFreeWakeSnapshot(
            running = true,
            state = HandsFreeWakeState.STANDBY_LISTENING_VAD,
            startedAtMs = now,
            lastActivityMs = now,
            lastStopReason = "",
            bluetoothRouteMode = snapshot.bluetoothRouteMode,
        )
        true
    }

    fun stopStandby(reason: String = "user_stopped") = synchronized(lock) {
        spotter.reset()
        activeHandoffToken++
        handoffInFlight = false
        snapshot = snapshot.copy(
            running = false,
            state = HandsFreeWakeState.STOPPED,
            lastStopReason = reason,
            idleDurationMs = 0L,
        )
    }

    fun recordAudioRecordFailure() = synchronized(lock) {
        snapshot = snapshot.copy(
            audioRecordErrorCount = snapshot.audioRecordErrorCount + 1,
            state = HandsFreeWakeState.ERROR_STOPPED,
            running = false,
            lastStopReason = "audio_record_error",
        )
    }

    fun updateBluetoothRoute(routeMode: BluetoothRouteMode) = synchronized(lock) {
        snapshot = snapshot.copy(bluetoothRouteMode = routeMode)
    }

    /**
     * Feeds a live PCM frame while in STANDBY_LISTENING_VAD.
     * Returns a non-null handoff token when speech activity should open a fresh 60s STT session.
     * NEVER limited by the 60s STT session timeout!
     */
    fun onPcmFrame(samples: ShortArray, sampleCount: Int): Long? = synchronized(lock) {
        if (!snapshot.running || snapshot.state != HandsFreeWakeState.STANDBY_LISTENING_VAD) return null
        if (handoffInFlight) return null
        val now = clockMs()
        if (now < resumeAllowedAtMs) return null

        val triggered = spotter.processPcmFrame(samples, sampleCount, now)
        if (!triggered) return null

        activeHandoffToken++
        handoffInFlight = true
        val idleBeforeWake = (now - snapshot.lastActivityMs).coerceAtLeast(0L)
        snapshot = snapshot.copy(
            state = HandsFreeWakeState.WAKE_HANDOFF_TO_STT,
            lastWakeTimestampMs = now,
            lastActivityMs = now,
            idleDurationMs = idleBeforeWake,
            wakeHandOffCount = snapshot.wakeHandOffCount + 1,
        )
        activeHandoffToken
    }

    /**
     * Stage-2 phrase verification using the real SpeechRecognizer transcript.
     * Rejects stale/duplicate tokens and non-wake background chatter cleanly.
     */
    fun verifyHandoffTranscript(
        handoffToken: Long,
        transcript: String,
        customWakeWord: String = ForegroundWakeWordPolicy.DEFAULT_WAKE_WORD,
    ): WakePhraseCheckResult = synchronized(lock) {
        if (!handoffInFlight || handoffToken != activeHandoffToken) {
            return WakePhraseCheckResult.IgnoredStaleToken(handoffToken)
        }
        val now = clockMs()
        val (matched, trailing) = ForegroundWakeWordPolicy.extractCommandAfterWakeWord(transcript, customWakeWord)
        if (matched) {
            snapshot = snapshot.copy(
                state = HandsFreeWakeState.PAUSED_FOR_ACTIVE_STT,
                wakePhraseConfirmedCount = snapshot.wakePhraseConfirmedCount + 1,
                lastActivityMs = now,
            )
            handoffInFlight = false
            WakePhraseCheckResult.Confirmed(trailingCommand = trailing, handoffToken = handoffToken)
        } else {
            spotter.reset()
            snapshot = snapshot.copy(
                state = if (snapshot.running) HandsFreeWakeState.STANDBY_LISTENING_VAD else HandsFreeWakeState.STOPPED,
                falseWakeRejectedCount = snapshot.falseWakeRejectedCount + 1,
                lastActivityMs = now,
            )
            handoffInFlight = false
            resumeAllowedAtMs = now + VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS
            WakePhraseCheckResult.RejectedBackgroundNoise(rawTranscript = transcript, handoffToken = handoffToken)
        }
    }

    fun onActiveSttStarted() {
        synchronized(lock) {
            if (!snapshot.running) return
            handoffInFlight = false
            spotter.reset()
            snapshot = snapshot.copy(state = HandsFreeWakeState.PAUSED_FOR_ACTIVE_STT)
        }
    }

    fun onActiveSttFinished() {
        synchronized(lock) {
            if (!snapshot.running) return
            val now = clockMs()
            resumeAllowedAtMs = now + VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS
            spotter.reset()
            snapshot = snapshot.copy(
                state = HandsFreeWakeState.STANDBY_LISTENING_VAD,
                lastActivityMs = now,
            )
        }
    }

    fun onTtsStarted() {
        synchronized(lock) {
            if (!snapshot.running) return
            handoffInFlight = false
            spotter.reset()
            snapshot = snapshot.copy(state = HandsFreeWakeState.PAUSED_FOR_TTS)
        }
    }

    fun onTtsCompleted() {
        synchronized(lock) {
            if (!snapshot.running) return
            val now = clockMs()
            // Enforce centralized echo + relisten decay guard (220ms + 300ms = 520ms)
            resumeAllowedAtMs = now + VoiceTimingConfig.DEFAULT_SPEAKER_ECHO_GUARD_MS + VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS
            spotter.reset()
            snapshot = snapshot.copy(
                state = HandsFreeWakeState.STANDBY_LISTENING_VAD,
                lastActivityMs = now,
            )
        }
    }
}
