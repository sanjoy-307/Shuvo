package com.example.core

import android.content.Context
import android.view.accessibility.AccessibilityManager

enum class ResponseLengthMode(val value: String, val labelBn: String) {
    SHORT("SHORT", "সংক্ষিপ্ত"),
    MEDIUM("MEDIUM", "মাঝারি"),
    DETAILED("DETAILED", "বিস্তারিত");

    companion object {
        fun fromRaw(raw: String?): ResponseLengthMode =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

data class AdaptiveTtsProfile(
    val effectiveRate: Float,
    val effectivePitch: Float,
    val preferConcise: Boolean,
    val reduceAnimations: Boolean,
    val reasonBn: String,
)

/**
 * #6 Adaptive TTS + #16 Low-Battery Voice Mode + #24 Driving Mode + #18 Elderly Mode
 * + #25 Accessibility / TalkBack Voice Tuning.
 */
object AdaptiveTtsPolicy {
    fun compute(
        baseRate: Float,
        drivingMode: Boolean,
        elderlyMode: Boolean,
        nightGuardActive: Boolean,
        batteryPercent: Int,
        lowBatteryThreshold: Int = 15,
        talkBackEnabled: Boolean = false,
        userResponseLength: ResponseLengthMode = ResponseLengthMode.MEDIUM,
    ): AdaptiveTtsProfile {
        val isLowBattery = batteryPercent in 1..lowBatteryThreshold
        val safeBaseRate = if (baseRate.isFinite()) baseRate else VoiceController.DEFAULT_FEMALE_RATE
        var rate = safeBaseRate.coerceIn(0.65f, 1.4f)
        var pitch = VoiceController.DEFAULT_FEMALE_PITCH
        var concise = (userResponseLength == ResponseLengthMode.SHORT)
        var reduceAnim = false
        val reasons = mutableListOf<String>()

        if (elderlyMode) {
            rate = (rate * 0.88f).coerceAtLeast(0.74f)
            pitch = 1.02f
            reasons.add("সহজ ও ধীর কণ্ঠ (বয়স্ক মোড)")
        }
        if (drivingMode) {
            rate = (rate * 1.04f).coerceAtMost(1.22f)
            concise = true
            reasons.add("সংক্ষিপ্ত ও স্পষ্ট কণ্ঠ (ড্রাইভিং মোড)")
        }
        if (nightGuardActive) {
            rate = (rate * 0.92f).coerceAtLeast(0.78f)
            pitch = 1.02f
            concise = true
            reasons.add("নরম ও সংক্ষিপ্ত কণ্ঠ (নাইট গার্ড)")
        }
        if (isLowBattery) {
            concise = true
            reduceAnim = true
            reasons.add("ব্যাটারি সেভিং (${batteryPercent}%)")
        }
        if (talkBackEnabled) {
            rate = (rate * 0.95f).coerceAtLeast(0.78f)
            reasons.add("TalkBack সামঞ্জস্যপূর্ণ")
        }

        return AdaptiveTtsProfile(
            effectiveRate = rate.coerceIn(0.68f, 1.35f),
            effectivePitch = pitch.coerceIn(0.98f, 1.12f),
            preferConcise = concise,
            reduceAnimations = reduceAnim,
            reasonBn = if (reasons.isEmpty()) "স্বাভাবিক ভয়েস প্রোফাইল" else reasons.joinToString(" • "),
        )
    }

    fun isTalkBackActive(context: Context): Boolean = try {
        val am = context.getSystemService(AccessibilityManager::class.java)
        am?.isEnabled == true && am.isTouchExplorationEnabled
    } catch (_: Exception) {
        false
    }
}

/**
 * #31 Response Length Control formatter — guarantees SHORT replies stay crisp
 * without ever stripping critical safety warnings or PIN alerts.
 */
object ResponseLengthFormatter {
    fun format(
        rawReply: String,
        mode: ResponseLengthMode,
        forceConcise: Boolean = false,
        isSafetyWarning: Boolean = false,
    ): String {
        val cleaned = rawReply.trim()
        if (cleaned.isEmpty() || isSafetyWarning) return cleaned
        val effective = if (forceConcise) ResponseLengthMode.SHORT else mode
        return when (effective) {
            ResponseLengthMode.SHORT -> {
                val firstSentence = cleaned.split(Regex("(?<=[।.!?])\\s+")).firstOrNull()?.trim().orEmpty()
                if (firstSentence.isNotBlank() && firstSentence.length <= 120) firstSentence
                else cleaned.take(110).trimEnd() + if (cleaned.length > 110) "..." else ""
            }
            ResponseLengthMode.MEDIUM -> {
                val sentences = cleaned.split(Regex("(?<=[।.!?])\\s+")).filter { it.isNotBlank() }
                if (sentences.size <= 3) cleaned
                else sentences.take(3).joinToString(" ")
            }
            ResponseLengthMode.DETAILED -> cleaned
        }
    }
}

data class BudgetAlertStatus(
    val monthlyLimit: Double,
    val spent: Double,
    val percentUsed: Int,
    val severity: String, // NONE, WARNING_80, EXCEEDED_100
    val messageBn: String,
)

/**
 * #27 Family Budget Limit & 80%/100% Alert engine.
 */
object BudgetAlertEngine {
    fun evaluate(spent: Double, monthlyLimit: Double): BudgetAlertStatus {
        val safeSpent = if (spent.isFinite() && spent >= 0.0) spent else 0.0
        val safeLimit = if (monthlyLimit.isFinite() && monthlyLimit > 0.0) monthlyLimit else 0.0
        if (safeLimit <= 0.0) {
            return BudgetAlertStatus(
                monthlyLimit = 0.0,
                spent = safeSpent,
                percentUsed = 0,
                severity = "NONE",
                messageBn = "মাসিক বাজেট সীমা এখনো সেট করা হয়নি।",
            )
        }
        val pct = ((safeSpent / safeLimit) * 100.0).toInt().coerceAtLeast(0)
        return when {
            safeSpent >= safeLimit -> BudgetAlertStatus(
                monthlyLimit = safeLimit,
                spent = safeSpent,
                percentUsed = pct,
                severity = "EXCEEDED_100",
                messageBn = "সতর্কতা! আপনার মাসিক বাজেট সীমা (৳%.0f) অতিক্রম করেছে — বর্তমান খরচ ৳%.0f (%d%%)।".format(safeLimit, safeSpent, pct),
            )
            safeSpent >= safeLimit * 0.8 -> BudgetAlertStatus(
                monthlyLimit = safeLimit,
                spent = safeSpent,
                percentUsed = pct,
                severity = "WARNING_80",
                messageBn = "বাজেট সতর্কতা: আপনি মাসিক সীমার %d%% খরচ করেছেন (৳%.0f / ৳%.0f)।".format(pct, safeSpent, safeLimit),
            )
            else -> BudgetAlertStatus(
                monthlyLimit = safeLimit,
                spent = safeSpent,
                percentUsed = pct,
                severity = "NONE",
                messageBn = "বাজেট নিরাপদ সীমায় আছে: ৳%.0f / ৳%.0f (%d%%)।".format(safeSpent, safeLimit, pct),
            )
        }
    }
}

/**
 * Enforces the user's "স্যার" response protocol:
 * - Single success: "স্যার, কাজটা সম্পূর্ণ করেছি।" + concise result
 * - Multi-step success: "স্যার, সব কাজ সম্পূর্ণ করেছি।" + concise summary
 * - Failure: "স্যার, কাজটা করতে পারিনি।" + brief reason (never fakes success)
 * - Removes repetitive "আর কিছু লাগবে?" prompts.
 */
object ShuvoResponseProtocol {
    const val SINGLE_SUCCESS_PREFIX = "স্যার, কাজটা সম্পূর্ণ করেছি।"
    const val MULTI_SUCCESS_PREFIX = "স্যার, সব কাজ সম্পূর্ণ করেছি।"
    const val FAILURE_PREFIX = "স্যার, কাজটা করতে পারিনি।"
    const val SECURITY_BLOCKED_PREFIX = "স্যার, নিরাপত্তার কারণে এই কাজটি আমি সম্পন্ন করতে পারি না।"

    private val redundantPromptRegex = Regex("\\s*আর\\s+কিছু\\s+লাগবে\\??\\s*$")

    fun stripRedundantPrompt(raw: String): String = raw
        .replace(redundantPromptRegex, "")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun formatSingleSuccess(detail: String): String {
        val clean = stripRedundantPrompt(detail)
        if (clean.isBlank()) return SINGLE_SUCCESS_PREFIX
        if (clean.startsWith("স্যার,")) return clean
        return "$SINGLE_SUCCESS_PREFIX $clean"
    }

    fun formatMultiStepSuccess(detail: String): String {
        val clean = stripRedundantPrompt(detail)
        if (clean.isBlank()) return MULTI_SUCCESS_PREFIX
        if (clean.startsWith(MULTI_SUCCESS_PREFIX)) return clean
        val strippedInner = clean.replace(SINGLE_SUCCESS_PREFIX, "").replace(Regex("\\s+"), " ").trim()
        return if (strippedInner.isBlank()) MULTI_SUCCESS_PREFIX else "$MULTI_SUCCESS_PREFIX $strippedInner"
    }

    fun formatFailure(reason: String): String {
        val clean = stripRedundantPrompt(reason)
        if (clean.isBlank()) return FAILURE_PREFIX
        if (clean.startsWith(FAILURE_PREFIX) || clean.startsWith(SECURITY_BLOCKED_PREFIX)) return clean
        return "$FAILURE_PREFIX $clean"
    }

    fun formatSecurityBlocked(reason: String = ""): String {
        val clean = stripRedundantPrompt(reason)
        if (clean.isBlank()) return SECURITY_BLOCKED_PREFIX
        if (clean.startsWith(SECURITY_BLOCKED_PREFIX)) return clean
        return "$SECURITY_BLOCKED_PREFIX $clean"
    }

    fun formatPartialMultiStep(
        completedCount: Int,
        failedStep: String,
        reason: String = "",
    ): String {
        val safeCount = completedCount.coerceAtLeast(1)
        val stepClean = stripRedundantPrompt(failedStep).ifBlank { "পরবর্তী" }
        val reasonClean = stripRedundantPrompt(reason)
        val suffix = if (reasonClean.isNotBlank()) " ($reasonClean)" else ""
        return "স্যার, প্রথম ${safeCount}টি কাজ সম্পূর্ণ হয়েছে, “$stepClean” কাজটি করা যায়নি।$suffix পরবর্তী কাজটি বন্ধ রাখা হয়েছে।"
    }
}

