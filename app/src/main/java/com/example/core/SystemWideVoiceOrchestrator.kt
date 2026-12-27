package com.example.core

import android.content.Context
import com.example.accessibility.AccessibilitySafetyGuard

enum class ActionVerificationStatus(val labelBn: String) {
    VERIFIED_DISPATCHED("নিশ্চিতভাবে চালু হয়েছে"),
    SIGNAL_SENT_UNVERIFIED("সিগন্যাল পাঠানো হয়েছে (ফলাফল নিশ্চিত নয়)"),
    FALLBACK_USED("ফলোব্যাক মাধ্যমে চালু হয়েছে"),
    BLOCKED_SAFETY("নিরাপত্তার কারণে ব্লক করা হয়েছে"),
    FAILED_HONESTLY("ব্যর্থ হয়েছে — সম্পন্ন দাবি করা হয়নি"),
}

enum class ActionChainStep {
    INTENT,
    ACCESSIBILITY,
    FALLBACK,
    HONEST_FAILURE,
}

data class ExternalActionOutcome(
    val appKey: String,
    val action: AppActionKind,
    val success: Boolean,
    val status: ActionVerificationStatus,
    val stepUsed: ActionChainStep,
    val attemptedSteps: List<ActionChainStep>,
    val messageBn: String,
)

/**
 * Unified, honest execution chain across all 13 requested external apps:
 * YouTube, Chrome, WhatsApp, Gallery, Calculator, Maps, Phone, Messages, Gmail, Camera, Files, Settings, Spotify.
 *
 * Strictly executes in order:
 * 1) Intent -> 2) Opt-in Accessibility (safety-guarded) -> 3) Supported Fallback -> 4) Honest Failure
 * NEVER claims fake "completed" when an action fails or is blocked.
 */
object ExternalAppActionChain {
    val REQUIRED_APP_KEYS: List<String> = listOf(
        "youtube", "chrome", "whatsapp", "gallery", "calculator",
        "maps", "phone", "messages", "gmail", "camera",
        "files", "settings", "spotify",
    )

    fun execute(
        appKey: String,
        action: AppActionKind,
        isPasswordOrSensitiveContext: Boolean = false,
        targetLabel: String = "",
        tryIntent: () -> Boolean,
        accessibilityConnected: Boolean,
        tryAccessibility: () -> Boolean,
        tryFallback: () -> Boolean,
        fallbackDescriptionBn: String = "সাপোর্টেড বিকল্প মাধ্যম",
        intentUnverifiedResult: Boolean = false,
    ): ExternalActionOutcome {
        val norm = appKey.trim().lowercase()
        val attempted = mutableListOf<ActionChainStep>()

        // Hard safety gate before attempting any automation on sensitive/payment/password screens
        val guard = AccessibilitySafetyGuard.canInteract(
            packageName = norm,
            isPasswordField = isPasswordOrSensitiveContext,
            actionLabel = action.name,
            targetNodeLabel = targetLabel,
        )
        if (!guard.allowed && (action == AppActionKind.READ || action == AppActionKind.WRITE || action == AppActionKind.SELECT || action == AppActionKind.SEND)) {
            return ExternalActionOutcome(
                appKey = norm,
                action = action,
                success = false,
                status = ActionVerificationStatus.BLOCKED_SAFETY,
                stepUsed = ActionChainStep.HONEST_FAILURE,
                attemptedSteps = listOf(ActionChainStep.HONEST_FAILURE),
                messageBn = guard.reasonBn,
            )
        }

        // Step 1: Official Android Intent
        attempted.add(ActionChainStep.INTENT)
        val intentOk = try { tryIntent() } catch (_: Exception) { false }
        if (intentOk) {
            val status = if (intentUnverifiedResult) {
                ActionVerificationStatus.SIGNAL_SENT_UNVERIFIED
            } else {
                ActionVerificationStatus.VERIFIED_DISPATCHED
            }
            return ExternalActionOutcome(
                appKey = norm,
                action = action,
                success = true,
                status = status,
                stepUsed = ActionChainStep.INTENT,
                attemptedSteps = attempted,
                messageBn = if (intentUnverifiedResult) {
                    "$norm-এ ${action.name} সিগন্যাল পাঠানো হয়েছে — চূড়ান্ত ফলাফল অ্যাপটি নিজে নিশ্চিত করে না।"
                } else {
                    "$norm-এ ${action.name} কাজটি Intent-এর মাধ্যমে চালু হয়েছে।"
                },
            )
        }

        // Step 2: Opt-in Accessibility (only if connected and safe)
        if (accessibilityConnected && guard.allowed) {
            attempted.add(ActionChainStep.ACCESSIBILITY)
            val a11yOk = try { tryAccessibility() } catch (_: Exception) { false }
            if (a11yOk) {
                return ExternalActionOutcome(
                    appKey = norm,
                    action = action,
                    success = true,
                    status = ActionVerificationStatus.VERIFIED_DISPATCHED,
                    stepUsed = ActionChainStep.ACCESSIBILITY,
                    attemptedSteps = attempted,
                    messageBn = "$norm-এ ${action.name} কাজটি Accessibility-এর মাধ্যমে সম্পন্ন হয়েছে।",
                )
            }
        }

        // Step 3: Supported safe fallback (e.g., web search, composer draft, generic media key)
        attempted.add(ActionChainStep.FALLBACK)
        val fbOk = try { tryFallback() } catch (_: Exception) { false }
        if (fbOk) {
            return ExternalActionOutcome(
                appKey = norm,
                action = action,
                success = true,
                status = ActionVerificationStatus.FALLBACK_USED,
                stepUsed = ActionChainStep.FALLBACK,
                attemptedSteps = attempted,
                messageBn = "$norm-এ সরাসরি কাজ না হওয়ায় ফলোব্যাক ($fallbackDescriptionBn) ব্যবহার করা হয়েছে।",
            )
        }

        // Step 4: Honest failure — NEVER claim fake success!
        attempted.add(ActionChainStep.HONEST_FAILURE)
        return ExternalActionOutcome(
            appKey = norm,
            action = action,
            success = false,
            status = ActionVerificationStatus.FAILED_HONESTLY,
            stepUsed = ActionChainStep.HONEST_FAILURE,
            attemptedSteps = attempted,
            messageBn = "স্যার, $norm-এ ${action.name} কাজটি এই ডিভাইসে সম্পন্ন করা যায়নি (Intent/Accessibility/Fallback কোনোটিই সফল হয়নি)।",
        )
    }
}

enum class YouTubeActionKind {
    OPEN,
    SEARCH,
    CONTEXT_NEXT,
    PAUSE,
    RESUME,
    VOLUME,
    BACK,
    EXIT,
}

/**
 * Dedicated YouTube control chain supporting all 8 requested actions with honest verification status.
 */
object YouTubeControlChain {
    fun execute(
        action: YouTubeActionKind,
        query: String = "",
        volumeDeltaPercent: Int = 0,
        tryLaunchYouTubeApp: () -> Boolean,
        trySearchYouTubeIntent: (String) -> Boolean,
        tryBrowserFallback: (String) -> Boolean,
        trySendMediaKey: (String) -> Boolean,
        tryAdjustVolume: (Int) -> Boolean,
        accessibilityConnected: Boolean,
        tryAccessibilityBack: () -> Boolean,
        tryAccessibilityHome: () -> Boolean,
    ): ExternalActionOutcome = when (action) {
        YouTubeActionKind.OPEN -> ExternalAppActionChain.execute(
            appKey = "youtube",
            action = AppActionKind.OPEN,
            tryIntent = tryLaunchYouTubeApp,
            accessibilityConnected = accessibilityConnected,
            tryAccessibility = { false },
            tryFallback = { tryBrowserFallback("https://m.youtube.com") },
            fallbackDescriptionBn = "ব্রাউজার YouTube",
        )

        YouTubeActionKind.SEARCH -> ExternalAppActionChain.execute(
            appKey = "youtube",
            action = AppActionKind.SEARCH,
            tryIntent = { query.isNotBlank() && trySearchYouTubeIntent(query) },
            accessibilityConnected = accessibilityConnected,
            tryAccessibility = { false },
            tryFallback = { query.isNotBlank() && tryBrowserFallback("https://www.youtube.com/results?search_query=$query") },
            fallbackDescriptionBn = "ওয়েব YouTube সার্চ",
            intentUnverifiedResult = true,
        )

        YouTubeActionKind.CONTEXT_NEXT -> ExternalAppActionChain.execute(
            appKey = "youtube",
            action = AppActionKind.FORWARD,
            tryIntent = { trySendMediaKey("NEXT") },
            accessibilityConnected = accessibilityConnected,
            tryAccessibility = { false },
            tryFallback = { false },
            intentUnverifiedResult = true,
        )

        YouTubeActionKind.PAUSE -> ExternalAppActionChain.execute(
            appKey = "youtube",
            action = AppActionKind.PAUSE,
            tryIntent = { trySendMediaKey("PAUSE") },
            accessibilityConnected = accessibilityConnected,
            tryAccessibility = { false },
            tryFallback = { false },
            intentUnverifiedResult = true,
        )

        YouTubeActionKind.RESUME -> ExternalAppActionChain.execute(
            appKey = "youtube",
            action = AppActionKind.PLAY,
            tryIntent = { trySendMediaKey("PLAY") },
            accessibilityConnected = accessibilityConnected,
            tryAccessibility = { false },
            tryFallback = { false },
            intentUnverifiedResult = true,
        )

        YouTubeActionKind.VOLUME -> ExternalAppActionChain.execute(
            appKey = "youtube",
            action = AppActionKind.APP_SPECIFIC,
            tryIntent = { tryAdjustVolume(volumeDeltaPercent) },
            accessibilityConnected = accessibilityConnected,
            tryAccessibility = { false },
            tryFallback = { false },
        )

        YouTubeActionKind.BACK -> ExternalAppActionChain.execute(
            appKey = "youtube",
            action = AppActionKind.BACK,
            tryIntent = { false },
            accessibilityConnected = accessibilityConnected,
            tryAccessibility = tryAccessibilityBack,
            tryFallback = { false },
        )

        YouTubeActionKind.EXIT -> ExternalAppActionChain.execute(
            appKey = "youtube",
            action = AppActionKind.APP_SPECIFIC,
            tryIntent = { false },
            accessibilityConnected = accessibilityConnected,
            tryAccessibility = tryAccessibilityHome,
            tryFallback = { false },
        )
    }
}

data class VoiceRecoverySnapshot(
    val wasAutoModeActive: Boolean = true,
    val wasHideUiEnabled: Boolean = false,
    val lastActiveAppPackage: String = "",
    val lastVoiceCommandRaw: String = "",
    val pendingPatienceCommand: String = "",
    val processRestartCount: Int = 0,
    val lastRecoveryReason: String = "",
    val savedAtMs: Long = 0L,
)

/**
 * Lightweight atomic persistence for recovering Voice Control context & Auto + Hide Mode state
 * across screen rotation, Doze wakeups, background/foreground switches, and process restarts.
 */
class VoiceSessionRecoveryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(snapshot: VoiceRecoverySnapshot) {
        prefs.edit()
            .putBoolean(KEY_AUTO_ACTIVE, snapshot.wasAutoModeActive)
            .putBoolean(KEY_HIDE_UI, snapshot.wasHideUiEnabled)
            .putString(KEY_LAST_PKG, snapshot.lastActiveAppPackage.take(180))
            .putString(KEY_LAST_CMD, snapshot.lastVoiceCommandRaw.take(VoiceTimingConfig.DEFAULT_MAX_COMMAND_CHARS))
            .putString(KEY_PENDING_CMD, snapshot.pendingPatienceCommand.take(VoiceTimingConfig.DEFAULT_MAX_COMMAND_CHARS))
            .putInt(KEY_RESTART_COUNT, snapshot.processRestartCount.coerceAtLeast(0))
            .putString(KEY_REASON, snapshot.lastRecoveryReason.take(160))
            .putLong(KEY_SAVED_AT, snapshot.savedAtMs)
            .apply()
    }

    fun load(): VoiceRecoverySnapshot = VoiceRecoverySnapshot(
        wasAutoModeActive = prefs.getBoolean(KEY_AUTO_ACTIVE, true),
        wasHideUiEnabled = prefs.getBoolean(KEY_HIDE_UI, false),
        lastActiveAppPackage = prefs.getString(KEY_LAST_PKG, "").orEmpty(),
        lastVoiceCommandRaw = prefs.getString(KEY_LAST_CMD, "").orEmpty(),
        pendingPatienceCommand = prefs.getString(KEY_PENDING_CMD, "").orEmpty(),
        processRestartCount = prefs.getInt(KEY_RESTART_COUNT, 0),
        lastRecoveryReason = prefs.getString(KEY_REASON, "").orEmpty(),
        savedAtMs = prefs.getLong(KEY_SAVED_AT, 0L),
    )

    fun recordProcessStart(reason: String = "process_resume"): VoiceRecoverySnapshot {
        val prev = load()
        val updated = prev.copy(
            processRestartCount = prev.processRestartCount + 1,
            lastRecoveryReason = reason,
            savedAtMs = System.currentTimeMillis(),
        )
        save(updated)
        return updated
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "shuvo_voice_recovery_prefs"
        private const val KEY_AUTO_ACTIVE = "was_auto_active"
        private const val KEY_HIDE_UI = "was_hide_ui"
        private const val KEY_LAST_PKG = "last_active_pkg"
        private const val KEY_LAST_CMD = "last_voice_cmd"
        private const val KEY_PENDING_CMD = "pending_patience_cmd"
        private const val KEY_RESTART_COUNT = "restart_count"
        private const val KEY_REASON = "recovery_reason"
        private const val KEY_SAVED_AT = "saved_at_ms"
    }
}

/**
 * Software-side Bangla / Banglish / English STT transcript optimizer.
 * Cleans filler/stutter words without deleting meaningful command tokens or compound connectors.
 */
object BanglaVoiceQualityOptimizer {
    private val repeatedStutterRegex = Regex("\\b(\\p{L}{2,})\\s+\\1\\b", RegexOption.IGNORE_CASE)
    private val leadingFillerRegex = Regex("^(?:আহ+|উম+|ইয়ে|মানে|আচ্ছা|uh+|um+|er+|hmm+)(?:[,\\s।…\\.]+|$)", RegexOption.IGNORE_CASE)

    fun optimize(raw: String, maxChars: Int = VoiceTimingConfig.DEFAULT_MAX_COMMAND_CHARS): String {
        var text = OfflineCommandParser.normalizeInput(raw).take(maxChars)
        var prev: String
        var guard = 0
        do {
            prev = text
            text = leadingFillerRegex.replace(text, "").trim()
            guard++
        } while (text != prev && guard < 4)
        text = repeatedStutterRegex.replace(text, "$1")
        return text.replace(Regex("\\s+"), " ").trim()
    }

    fun hasMeaningfulCommand(text: String): Boolean {
        val cleaned = optimize(text)
        return cleaned.length >= 2 && cleaned.any { it.isLetterOrDigit() }
    }
}
