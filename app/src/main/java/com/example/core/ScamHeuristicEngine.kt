package com.example.core

/**
 * Fast local phishing & scam heuristic analyzer (Feature #53).
 * Pairs with Gemini AI deep analysis for accurate Bengali & English scam detection.
 */
data class ScamCheckResult(
    val riskScore: Int, // 0..100
    val severity: String, // LOW, MEDIUM, HIGH
    val reasons: List<String>,
    val safeUrlsFound: List<String>,
    val suspiciousUrlsFound: List<String>,
)

object ScamHeuristicEngine {
    private val urlRegex = Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE)
    private val suspiciousTlds = listOf(".xyz", ".top", ".click", ".gq", ".tk", ".ml", ".zip", ".buzz", ".shop")
    private val urgentPhrases = listOf(
        "password", "পাসওয়ার্ড", "পাসওয়ার্ড",
        "লটারি", "lottery", "জিতেছেন", "prize", "পুরস্কার",
        "urgent", "জরুরি", "অ্যাকাউন্ট বন্ধ", "account blocked", "suspended",
        "verify now", "এখনই যাচাই", "click here", "বিকাশ", "নগদ", "ক্যাশ আউট",
        "bank", "ব্যাংক", "claim", "free money", "ফ্রি টাকা"
    )
    private val secretWordRegexAscii = Regex("(?i)\\b(?:otp|pin|cvv|mpin|won)\\b")
    private val secretWordRegexBn = Regex(
        "(?:^|[\\s,।:!?\\-])(?:পিন|ওটিপি)(?:এর|টা|টি|কোড|নম্বর|নাম্বার)?(?:$|[\\s,।:!?\\-])"
    )
    private val shorteners = listOf("bit.ly", "tinyurl.com", "t.co", "rb.gy", "is.gd", "shorturl.at")

    fun analyze(text: String): ScamCheckResult {
        val lower = text.lowercase()
        var score = 0
        val reasons = mutableListOf<String>()
        val safeUrls = mutableListOf<String>()
        val suspiciousUrls = mutableListOf<String>()

        val urls = urlRegex.findAll(text).map { it.value }.toList()
        for (url in urls) {
            val uLower = url.lowercase()
            val isHttpOnly = uLower.startsWith("http://")
            val hasBadTld = suspiciousTlds.any { uLower.contains(it) }
            val isShort = shorteners.any { uLower.contains(it) }
            val isIpHost = Regex("https?://\\d+\\.\\d+\\.\\d+\\.\\d+").containsMatchIn(uLower)
            if (isHttpOnly || hasBadTld || isShort || isIpHost) {
                suspiciousUrls.add(url)
                if (isHttpOnly) {
                    score += 20
                    reasons.add("অনিরাপদ HTTP লিংক (HTTPS নয়)")
                }
                if (hasBadTld) {
                    score += 30
                    reasons.add("সন্দেহজনক ডোমেইন এক্সটেনশন পাওয়া গেছে")
                }
                if (isShort) {
                    score += 20
                    reasons.add("সংক্ষিপ্ত (Shortened) লুকানো লিংক")
                }
                if (isIpHost) {
                    score += 35
                    reasons.add("সরাসরি IP ঠিকানাযুক্ত লিংক")
                }
            } else {
                safeUrls.add(url)
            }
        }

        val matchedPhrases = urgentPhrases.filter { it in lower }.toMutableList()
        secretWordRegexAscii.findAll(lower).map { it.value }.distinct().forEach { matchedPhrases.add(it) }
        if (secretWordRegexBn.containsMatchIn(lower)) matchedPhrases.add("পিন/ওটিপি")
        if (matchedPhrases.isNotEmpty()) {
            score += (matchedPhrases.size * 18).coerceAtMost(55)
            reasons.add("ঝুঁকিপূর্ণ শব্দ শনাক্ত: ${matchedPhrases.take(4).joinToString(", ")}")
        }

        val finalScore = score.coerceIn(0, 100)
        val severity = when {
            finalScore >= 60 -> "HIGH"
            finalScore >= 30 -> "MEDIUM"
            else -> "LOW"
        }
        if (reasons.isEmpty()) {
            reasons.add("কোনো পরিচিত প্রতারণার চিহ্ন পাওয়া যায়নি")
        }
        return ScamCheckResult(
            riskScore = finalScore,
            severity = severity,
            reasons = reasons.distinct(),
            safeUrlsFound = safeUrls,
            suspiciousUrlsFound = suspiciousUrls,
        )
    }

    fun isSafeWebUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank() || trimmed.any(Char::isWhitespace)) return false
        return try {
            val uri = java.net.URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            val host = uri.host?.trim().orEmpty()
            (scheme == "https" || scheme == "http") && host.isNotBlank() && host.contains('.')
        } catch (_: Exception) {
            false
        }
    }
}
