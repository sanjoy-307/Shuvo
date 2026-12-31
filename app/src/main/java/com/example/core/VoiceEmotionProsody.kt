package com.example.core

/**
 * Context-aware emotional delivery profiles for Shuvo AI's single warm female voice persona.
 *
 * Strictly calibrated to sound natural, warm, confident, friendly, and human-like
 * with ZERO overacting, robotic swings, childish pitch, or male/deep/bass fallbacks.
 * Effective pitch is ALWAYS clamped to [VoiceTimingConfig.MIN_FEMALE_PITCH..MAX_FEMALE_PITCH].
 */
enum class VoiceEmotion(val labelBn: String) {
    SUCCESS("আত্মবিশ্বাসী ও উষ্ণ"),
    FAILURE("শান্ত ও ভদ্র"),
    WARNING("পরিষ্কার ও সতর্ক"),
    CONFIRMATION("বন্ধুত্বপূর্ণ ও মনোযোগী"),
    CASUAL("উষ্ণ ও স্বাভাবিক"),
    QUESTION("আন্তরিক প্রশ্ন"),
    IMPORTANT_INFO("স্পষ্ট ও কেন্দ্রিত"),
}

data class EmotionProsody(
    val emotion: VoiceEmotion,
    val effectivePitch: Float,
    val effectiveRate: Float,
)

object VoiceEmotionProsodyEngine {
    private val warningKeywords = listOf(
        "সতর্ক", "সাবধান", "ঝুঁকি", "বিপদ", "স্ক্যাম", "ফিশিং", "ব্লক", "অননুমোদিত",
        "নিরাপত্তার কারণে", "পাসওয়ার্ড", "ওটিপি", "otp", "pin", "পিন", "scam", "fraud",
        "danger", "warning", "blocked", "sos", "জরুরি", "emergency",
    )
    private val failureKeywords = listOf(
        "পারিনি", "ব্যর্থ", "পাওয়া যায়নি", "সমস্যা হয়েছে", "হয়নি", "ত্রুটি", "অসম্ভব",
        "failed", "error", "couldn't", "could not", "not found", "unavailable", "ক্ষমা",
        "দুঃখিত", "sorry",
    )
    private val confirmationKeywords = listOf(
        "নিশ্চিত", "অনুমতি", "চান কি", "করব কি", "পাঠাব কি", "খসড়া", "অপেক্ষা",
        "confirm", "approve", "should i", "draft", "বলেন", "লিখতে চান",
    )
    private val successKeywords = listOf(
        "সম্পূর্ণ করেছি", "সম্পন্ন", "চালু করা হয়েছে", "খোলা হয়েছে", "সেট করা হয়েছে",
        "সংরক্ষিত", "তৈরি করা হয়েছে", "যোগ করা হয়েছে", "হয়ে গেছে", "done", "completed",
        "opened", "saved", "started", "ready", "শাবাশ", "চমৎকার", "খুললাম", "বাড়ানো হয়েছে",
        "কমানো হয়েছে",
    )
    private val importantInfoKeywords = listOf(
        "মোট", "সময়", "তারিখ", "ব্যাটারি", "তাপমাত্রা", "ফলাফল", "উত্তর", "খবর",
        "রিমাইন্ডার", "হিসাব", "বাজেট", "total", "battery", "percent", "টাকা", "শতাংশ",
        "এখন রাত", "এখন সকাল", "এখন দুপুর", "এখন বিকেল", "এখন সন্ধ্যা",
    )

    fun classify(
        text: String,
        actionType: String = "",
        isError: Boolean = false,
    ): VoiceEmotion {
        val upperAction = actionType.uppercase()
        val lower = text.lowercase()
        return when {
            upperAction in setOf("SOS", "SCAM_CHECK", "MONEY_TRANSFER", "DELETE_DATA") ||
                warningKeywords.any { it in lower } -> VoiceEmotion.WARNING
            isError || failureKeywords.any { it in lower } -> VoiceEmotion.FAILURE
            confirmationKeywords.any { it in lower } -> VoiceEmotion.CONFIRMATION
            successKeywords.any { it in lower } -> VoiceEmotion.SUCCESS
            isClarifyingQuestion(lower) -> VoiceEmotion.QUESTION
            upperAction in setOf("CALCULATE", "UNIT_CONVERT", "DATE_TIME_INFO", "BATTERY_SAVER", "DAILY_BRIEFING") ||
                importantInfoKeywords.any { it in lower } -> VoiceEmotion.IMPORTANT_INFO
            else -> VoiceEmotion.CASUAL
        }
    }

    private fun isClarifyingQuestion(lower: String): Boolean {
        if (!lower.contains('?')) return false
        val isGreeting = listOf("হ্যালো", "হাই", "hello", "hi", "স্বাগতম", "সাহায্য করতে পারি").any { it in lower }
        if (isGreeting) return false
        return listOf("কোন", "বলবেন", "কী", "কবে", "কোথায়", "কেন", "which", "where", "when", "who", "why", "what").any { it in lower }
    }

    /**
     * Subtle, natural prosody offsets around the user's chosen female base pitch/rate.
     * Pitch is strictly clamped inside [VoiceTimingConfig.MIN_FEMALE_PITCH..MAX_FEMALE_PITCH]
     * (0.98f..1.15f) so the voice never drifts deep/male or childish/squeaky.
     */
    fun computeEffectiveProsody(
        basePitch: Float,
        baseRate: Float,
        emotion: VoiceEmotion,
    ): EmotionProsody {
        val (pitchDelta, rateDelta) = when (emotion) {
            VoiceEmotion.SUCCESS -> 0.03f to 0.03f
            VoiceEmotion.FAILURE -> -0.01f to -0.02f
            VoiceEmotion.WARNING -> -0.03f to -0.04f
            VoiceEmotion.CONFIRMATION -> 0.02f to 0.01f
            VoiceEmotion.CASUAL -> 0.01f to 0.00f
            VoiceEmotion.QUESTION -> 0.04f to 0.00f
            VoiceEmotion.IMPORTANT_INFO -> 0.00f to -0.01f
        }
        val finalPitch = (basePitch + pitchDelta).coerceIn(
            VoiceTimingConfig.MIN_FEMALE_PITCH,
            VoiceTimingConfig.MAX_FEMALE_PITCH,
        )
        val finalRate = (baseRate + rateDelta).coerceIn(0.75f, 1.35f)
        return EmotionProsody(
            emotion = emotion,
            effectivePitch = finalPitch,
            effectiveRate = finalRate,
        )
    }
}

/**
 * Polishes Bangla, Banglish, and English text before Android TTS speaks it so replies
 * sound natural instead of reading markdown symbols, raw URLs, or awkward acronyms.
 */
object SpeechPronunciationNormalizer {
    private val markdownNoiseRegex = Regex("[*_`#~]+")
    private val bulletPrefixRegex = Regex("(?m)^\\s*[-•✓✗⏸]+\\s*")
    private val urlRegex = Regex("https?://\\S+")
    private val takaPrefixRegex = Regex("৳\\s*([0-9০-৯]+(?:[.,][0-9০-৯]+)?)")
    private val percentRegex = Regex("([0-9০-৯]+(?:[.,][0-9০-৯]+)?)\\s*%")
    private val celsiusRegex = Regex("([0-9০-৯]+(?:[.,][0-9০-৯]+)?)\\s*°\\s*C\\b", RegexOption.IGNORE_CASE)
    private val fahrenheitRegex = Regex("([0-9০-৯]+(?:[.,][0-9০-৯]+)?)\\s*°\\s*F\\b", RegexOption.IGNORE_CASE)
    private val clockAmPmRegex = Regex("\\b(1[0-2]|0?[1-9]):([0-5][0-9])\\s*(AM|PM)\\b", RegexOption.IGNORE_CASE)
    private val kmUnitRegex = Regex("([0-9০-৯]+(?:[.,][0-9০-৯]+)?)\\s*km\\b", RegexOption.IGNORE_CASE)
    private val kgUnitRegex = Regex("([0-9০-৯]+(?:[.,][0-9০-৯]+)?)\\s*kg\\b", RegexOption.IGNORE_CASE)
    private val emojiRegex = Regex("[\\p{So}\\p{Cn}&&[^৳°]]")
    private val multiSpaceRegex = Regex("\\s+")
    private val repeatedPunctRegex = Regex("([!?।.,]){2,}")
    private val zeroWidthRegex = Regex("[\u200B\u200C\u200D\uFEFF]")
    private val whitespaceBeforePunctRegex = Regex("\\s+([।.,!?])")

    private val banglaAbbreviations = listOf(
        Regex("\\bWi-?Fi\\b", RegexOption.IGNORE_CASE) to "ওয়াই-ফাই",
        Regex("\\bAI\\b") to "এ আই",
        Regex("\\bOTP\\b") to "ও টি পি",
        Regex("\\bPIN\\b") to "পিন",
        Regex("\\bSMS\\b") to "এস এম এস",
        Regex("\\bSOS\\b") to "এস ও এস",
        Regex("\\bTTS\\b") to "টি টি এস",
        Regex("\\bSTT\\b") to "এস টি টি",
        Regex("\\bAPI\\b") to "এ পি আই",
        Regex("\\bURL\\b") to "ইউ আর এল",
        Regex("\\bGB\\b") to "গিগাবাইট",
        Regex("\\bMB\\b") to "মেগাবাইট",
        Regex("\\bKB\\b") to "কিলোবাইট",
        Regex("\\bBDT\\b") to "টাকা",
        Regex("\\bYouTube\\b", RegexOption.IGNORE_CASE) to "ইউটিউব",
        Regex("\\bWhatsApp\\b", RegexOption.IGNORE_CASE) to "হোয়াটসঅ্যাপ",
        Regex("\\bChrome\\b", RegexOption.IGNORE_CASE) to "ক্রোম",
        Regex("\\bGoogle\\b", RegexOption.IGNORE_CASE) to "গুগল",
        Regex("\\bBluetooth\\b", RegexOption.IGNORE_CASE) to "ব্লুটুথ",
    )

    private val englishAbbreviations = listOf(
        Regex("\\bWi-?Fi\\b", RegexOption.IGNORE_CASE) to "Wi Fi",
        Regex("\\bPIN\\b") to "pin",
        Regex("\\bBDT\\b") to "Taka",
    )

    private fun formatClockBangla(hour12: Int, minute: Int, meridiem: String): String {
        val isPm = meridiem.equals("PM", ignoreCase = true)
        val period = when {
            !isPm && hour12 == 12 -> "রাত"
            !isPm && hour12 in 1..4 -> "ভোর"
            !isPm -> "সকাল"
            hour12 == 12 || hour12 in 1..3 -> "দুপুর"
            hour12 in 4..5 -> "বিকেল"
            hour12 in 6..7 -> "সন্ধ্যা"
            else -> "রাত"
        }
        return if (minute == 0) "$period $hour12 টা" else "$period $hour12 টা $minute মিনিট"
    }

    fun normalizeForSpeech(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw
            .replace(zeroWidthRegex, "")
            .replace(urlRegex, " লিংক ")
            .replace(bulletPrefixRegex, "")
            .replace(markdownNoiseRegex, "")
            .replace(emojiRegex, " ")

        val hasBangla = text.any { it in '\u0980'..'\u09E5' }
        text = if (hasBangla) {
            text
                .replace(clockAmPmRegex) { m ->
                    val h = m.groupValues[1].toIntOrNull() ?: 12
                    val min = m.groupValues[2].toIntOrNull() ?: 0
                    formatClockBangla(h, min, m.groupValues[3])
                }
                .replace(takaPrefixRegex, "$1 টাকা")
                .replace(percentRegex, "$1 শতাংশ")
                .replace(celsiusRegex, "$1 ডিগ্রি সেলসিয়াস")
                .replace(fahrenheitRegex, "$1 ডিগ্রি ফারেনহাইট")
                .replace(kmUnitRegex, "$1 কিলোমিটার")
                .replace(kgUnitRegex, "$1 কেজি")
        } else {
            text
                .replace(takaPrefixRegex, "$1 Taka")
                .replace(percentRegex, "$1 percent")
                .replace(celsiusRegex, "$1 degrees Celsius")
                .replace(fahrenheitRegex, "$1 degrees Fahrenheit")
                .replace(kmUnitRegex, "$1 kilometers")
                .replace(kgUnitRegex, "$1 kilograms")
        }

        val replacements = if (hasBangla) banglaAbbreviations else englishAbbreviations
        for ((pattern, spoken) in replacements) {
            text = pattern.replace(text, spoken)
        }

        return text
            .replace(repeatedPunctRegex, "$1")
            .replace(multiSpaceRegex, " ")
            .replace(whitespaceBeforePunctRegex, "$1")
            .trim()
    }
}

/**
 * Real, honest monotonic latency snapshot for a single typed or voice command execution.
 * Never fabricates numbers — every field is measured directly via monotonic clock calls.
 */
data class CommandLatencySnapshot(
    val path: String = "NONE", // LOCAL | SHORTCUT | APP_CACHE | AI_CACHE | CLOUD_AI | COMPOUND
    val parseMs: Long = 0L,
    val decisionMs: Long = 0L,
    val actionMs: Long = 0L,
    val aiFirstTokenMs: Long = -1L,
    val aiTotalMs: Long = -1L,
    val ttsEnqueueMs: Long = -1L,
    val totalMs: Long = 0L,
    val cacheHit: Boolean = false,
) {
    fun shortBadgeBn(): String = when (path) {
        "LOCAL" -> "লোকাল • ${totalMs}ms"
        "SHORTCUT" -> "শর্টকাট • ${totalMs}ms"
        "APP_CACHE" -> "অ্যাপ ক্যাশ • ${totalMs}ms"
        "AI_CACHE" -> "ক্যাশ • ${totalMs}ms"
        "COMPOUND" -> "মাল্টি-স্টেপ • ${totalMs}ms"
        "CLOUD_AI" -> if (aiFirstTokenMs >= 0L) "AI • প্রথম উত্তর ${aiFirstTokenMs}ms" else "AI • ${totalMs}ms"
        else -> "${totalMs}ms"
    }
}
