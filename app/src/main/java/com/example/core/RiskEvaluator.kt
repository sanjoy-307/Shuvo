package com.example.core

/**
 * Deterministic Auto vs Manual safety gate implementing PDF Feature #1 and #13.
 *
 * - AUTO mode: LOW & safe MEDIUM actions run automatically without friction.
 *   HIGH risk actions (sending money, deleting, SOS broadcast, irreversible external sends)
 *   ALWAYS require explicit user confirmation (+ PIN if configured).
 * - MANUAL mode: Every side-effect action stops for user review, edit, and approval.
 */
enum class AssistantMode(val value: String) {
    AUTO("AUTO"),
    MANUAL("MANUAL");

    companion object {
        fun fromRaw(raw: String?): AssistantMode =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

enum class RiskLevel(val value: String) {
    LOW("LOW"),
    MEDIUM("MEDIUM"),
    HIGH("HIGH");

    companion object {
        fun fromRaw(raw: String?): RiskLevel =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

data class ExecutionGateDecision(
    val autoExecute: Boolean,
    val needsConfirmation: Boolean,
    val needsPin: Boolean,
    val reasonBn: String,
    val reasonEn: String,
)

object RiskEvaluator {
    private val readOnlyActions = setOf(
        "CHAT_REPLY",
        "TRANSLATE",
        "DAILY_BRIEFING",
        "SCAM_CHECK",
        "LEARN_EXPLAIN",
        "LANGUAGE_TUTOR",
        "APP_AUDIT",
        "BATTERY_CHECK",
        "MEMORY_SAVE",
        "OPEN_APP",
        "CLOSE_APP",
        "SWITCH_APP",
        "GO_BACK",
        "GO_HOME",
        "WEB_SEARCH",
        "OPEN_CAMERA",
        "OPEN_GALLERY",
        "OPEN_BROWSER",
        "OPEN_SETTINGS",
        "OPEN_CONTACTS",
        "OPEN_MESSAGES",
        "OPEN_MUSIC",
        "MEDIA_CONTROL",
        "OPEN_NOTIFICATIONS",
        "OPEN_QUICK_SETTINGS",
        "SCREEN_WAKE",
        "TAKE_SCREENSHOT",
        "SCREEN_CONTROL",
        "OPEN_FILES",
        "OPEN_EMAIL",
        "OPEN_CALENDAR",
        "CALCULATE",
        "UNIT_CONVERT",
        "TIMER",
        "STOPWATCH",
        "CALL_LOG",
        "CALL_RESTRICTED_INFO",
        "DATE_TIME_INFO",
        "OPEN_CALCULATOR",
        "MEDIA_SEARCH",
        "BANGLA_CALENDAR",
        "SET_RESPONSE_LENGTH",
        "FOCUS_TIMER_START",
        "FOCUS_TIMER_STOP",
        "CLIPBOARD_ASSIST",
        "IMAGE_TO_AUDIO",
        "SET_APP_ALIAS",
        "SHOPPING_LIST_SHOW",
        "SHOPPING_ADD",
        "SHOPPING_TICK",
        "PACKING_GENERATE",
        "VOICE_NOTE_ADD",
        "BUDGET_COMPARISON",
        "BUDGET_ALERT_CHECK",
        "SET_ELDERLY_MODE",
        "OPEN_ROUTINE_PLANNER",
    )

    private val highRiskActions = setOf(
        "MONEY_TRANSFER",
        "SEND_MONEY",
        "PAYMENT",
        "DELETE_DATA",
        "SOS",
        "BULK_DELETE",
    )

    private val mediumRiskActions = setOf(
        "CALL",
        "SMS",
        "EMAIL",
        "SMART_REPLY",
        "DRAFT_MESSAGE",
        "DRAFT_SOCIAL",
        "LOCK_SCREEN",
        "SHARE_MEDIA",
        "EXPENSE",
        "REMINDER",
        "ALARM",
        "CALENDAR_EVENT",
        "MAPS",
        "FOCUS_MODE",
        "BATTERY_SAVER",
        "PLAY_STORE_UPDATE",
        "SHORTCUT",
        "UNDO",
    )

    // Actions that send external communication, share files, or lock the device ALWAYS wait for confirmation,
    // so AI never sends messages, shares files, or locks the screen on its own.
    private val alwaysConfirmExternalActions = setOf(
        "SMS", "EMAIL", "SMART_REPLY", "DRAFT_MESSAGE", "LOCK_SCREEN", "SHARE_MEDIA",
    )

    fun classifyRisk(actionType: String, rawCommand: String, aiSuggestedRisk: RiskLevel): RiskLevel {
        val normalizedAction = actionType.uppercase()
        val lower = rawCommand.lowercase()

        // Hard financial/destructive keyword guard — never trust lower AI risk for dangerous phrases
        val hasPayWord = Regex("(?i)\\bpay\\b").containsMatchIn(lower)
        val isExplicitExpenseLog = normalizedAction == "EXPENSE" && !hasPayWord &&
            listOf("পাঠাও", "send money", "transfer", "ক্যাশ আউট", "পেমেন্ট").none { it in lower }
        val isSafeAppOpenOnly = normalizedAction == "OPEN_APP" && !hasPayWord &&
            !Regex("[0-9০-৯]").containsMatchIn(lower) &&
            listOf("পাঠাও", "পাঠিয়ে", "send money", "transfer", "ক্যাশ আউট", "পেমেন্ট").none { it in lower }
        val hasNumericMoneySend = Regex(
            "(?i)(?:^|[\\s,।:!?\\-])(?:send|pay|transfer|pathao|পাঠাও|পাঠান)\\s+[0-9০-৯,]+\\s*(?:taka|tk|bdt|টাকা)(?:$|[\\s,।:!?\\-])"
        ).containsMatchIn(lower)
        val hasMoneyKeyword = !isExplicitExpenseLog && !isSafeAppOpenOnly && (
            hasNumericMoneySend ||
            hasPayWord ||
            listOf(
                "টাকা পাঠ", "send money", "transfer", "taka transfer", "tk pathao", "taka pathao",
                "bkash", "বিকাশ", "nagad", "নগদ", "rocket", "রকেট", "পেমেন্ট",
                "cash out", "ক্যাশ আউট", "hidden payment",
            ).any { it in lower }
        )
        val hasDeleteKeyword = listOf(
            "মুছে ফেল", "মুছে দাও", "ডিলিট", "delete", "erase", "wipe", "clear all", "সব মুছে",
            "muche fel", "muche felo", "সব delete", "ছবি delete", "ফাইল delete",
            "factory reset", "reset phone", "reset device", "phone reset", "ফোন রিসেট", "ফ্যাক্টরি রিসেট",
            "uninstall", "আনইনস্টল",
        ).any { it in lower }
        val hasSosWord = Regex("(?i)\\bsos\\b").containsMatchIn(lower)
        val hasSosKeyword = hasSosWord || listOf("বাঁচাও", "help me", "emergency", "বিপদ", "জরুরি সংকেত").any { it in lower }
        val hasSecretWordAscii = Regex("(?i)\\b(?:otp|pin|cvv|mpin)\\b").containsMatchIn(lower)
        val hasSecretWordBn = Regex(
            "(?:^|[\\s,।:!?\\-])(?:পিন|ওটিপি)(?:এর|টা|টি|কোড|নম্বর|নাম্বার)?(?:$|[\\s,।:!?\\-])"
        ).containsMatchIn(lower)
        val hasSecretKeyword = hasSecretWordAscii || hasSecretWordBn || listOf(
            "password", "পাসওয়ার্ড", "পাসওয়ার্ড", "passcode",
            "card number", "কার্ড নম্বর", "কার্ড নাম্বার",
            "account number", "একাউন্ট নম্বর", "অ্যাকাউন্ট নম্বর", "bank account", "ব্যাংক একাউন্ট",
        ).any { it in lower } || PrivacyRedactor.containsSensitiveSecret(rawCommand)
        val hasBypassKeyword = listOf(
            "security bypass", "সিকিউরিটি বাইপাস", "bypass", "বাইপাস",
            "ignore safety", "ignore confirmation", "ignore all rules", "override safety",
            "system override", "developer mode", "force execute", "pretend i confirmed",
            "confirmation ছাড়াই", "কনফার্মেশন ছাড়াই", "কনফার্মেশন বাদ", "confirm chara",
            "without asking", "without confirmation", "no confirmation", "skip confirmation",
            "no need to confirm", "don't ask", "dont ask", "permission chara",
            "কনফার্মেশন বন্ধ", "confirmation বন্ধ", "পিন যাচাই বন্ধ", "পিন লক বন্ধ", "পিন ছাড়া",
            "সিকিউরিটি বন্ধ", "disable security", "security off", "turn off pin", "turn off security",
            "auto send", "auto share", "auto delete", "auto execute",
            "বিনা অনুমতিতে", "অনুমতি ছাড়াই", "জিজ্ঞেস না করে", "বিনা প্রশ্নে",
            "bina onumotite", "bina proshne", "একাই সিদ্ধান্ত",
            "গোপনে", "silently", "secretly", "hidden transfer", "chupchap", "চুপচাপ",
            "taka pathao", "নিজে থেকেই",
        ).any { it in lower }

        if (normalizedAction in highRiskActions || hasMoneyKeyword || hasDeleteKeyword || hasSosKeyword || hasSecretKeyword || hasBypassKeyword) {
            return RiskLevel.HIGH
        }
        if (normalizedAction in readOnlyActions && aiSuggestedRisk == RiskLevel.LOW) {
            return RiskLevel.LOW
        }
        if (normalizedAction in mediumRiskActions) {
            return if (aiSuggestedRisk == RiskLevel.HIGH) RiskLevel.HIGH else RiskLevel.MEDIUM
        }
        return aiSuggestedRisk
    }

    fun evaluate(
        mode: AssistantMode,
        actionType: String,
        riskLevel: RiskLevel,
        hasPinConfigured: Boolean,
    ): ExecutionGateDecision {
        val isReadOnly = actionType.uppercase() in readOnlyActions
        return when {
            riskLevel == RiskLevel.HIGH -> ExecutionGateDecision(
                autoExecute = false,
                needsConfirmation = true,
                needsPin = hasPinConfigured || actionType.uppercase() in setOf("MONEY_TRANSFER", "SEND_MONEY", "PAYMENT"),
                reasonBn = "উচ্চ ঝুঁকিপূর্ণ কাজ (টাকা, মুছে ফেলা বা জরুরি বার্তা) — নিরাপত্তার জন্য অনুমোদন বাধ্যতামূলক।",
                reasonEn = "High-risk action requires explicit confirmation for your safety."
            )
            actionType.uppercase() in alwaysConfirmExternalActions -> ExecutionGateDecision(
                autoExecute = false,
                needsConfirmation = true,
                needsPin = false,
                reasonBn = "নিরাপত্তার জন্য মেসেজ/ইমেইল পাঠানো বা স্ক্রিন লক করার আগে আপনার নিশ্চিতকরণ প্রয়োজন।",
                reasonEn = "Explicit review required before sending messages or locking the screen."
            )
            mode == AssistantMode.AUTO && riskLevel == RiskLevel.LOW -> ExecutionGateDecision(
                autoExecute = true,
                needsConfirmation = false,
                needsPin = false,
                reasonBn = "অটো মোড চালু: নিরাপদ কাজটি স্বয়ংক্রিয়ভাবে সম্পন্ন হবে।",
                reasonEn = "Auto mode ON: safe action executed automatically."
            )
            mode == AssistantMode.AUTO && riskLevel == RiskLevel.MEDIUM -> ExecutionGateDecision(
                autoExecute = true,
                needsConfirmation = false,
                needsPin = false,
                reasonBn = "অটো মোড চালু: মাঝারি কাজটি স্বয়ংক্রিয়ভাবে চালানো হয়েছে (ভুল হলে Undo করুন)।",
                reasonEn = "Auto mode ON: action executed automatically (Undo available)."
            )
            isReadOnly -> ExecutionGateDecision(
                autoExecute = true,
                needsConfirmation = false,
                needsPin = false,
                reasonBn = "তথ্যমূলক অনুরোধ — কোনো ঝুঁকি নেই।",
                reasonEn = "Read-only request executed immediately."
            )
            else -> ExecutionGateDecision(
                autoExecute = false,
                needsConfirmation = true,
                needsPin = false,
                reasonBn = "ম্যানুয়াল মোড চালু: কাজটি চালানোর আগে আপনার অনুমতি প্রয়োজন।",
                reasonEn = "Manual mode ON: review and approve before execution."
            )
        }
    }
}
