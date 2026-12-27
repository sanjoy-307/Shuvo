package com.example.core

/**
 * Redacts sensitive credentials (OTP, PIN, password, card/account numbers) before
 * writing user utterances or alert snapshots to local command history or backup exports.
 */
object PrivacyRedactor {
    private val secretPairRegex = Regex(
        pattern = "(?i)\\b(otp|pin|password|passcode|cvv|cvc|mpin|token|bearer|api[_-]?key|secret|routing)\\b\\s*(?:is|হলো|হচ্ছে|:|=|-)?\\s*([A-Za-z0-9০-৯@#\$%^&*!._-]{3,64})",
    )
    private val banglaSecretPairRegex = Regex(
        pattern = "(ওটিপি|পিন|পাসওয়ার্ড|পাসওয়ার্ড|সিকিউরিটি\\s*কোড|টোকেন|সিক্রেট)\\s*(?:হলো|হচ্ছে|:|=|-)?\\s*([0-9০-৯A-Za-z@#\$%^&*!._-]{3,32})",
    )
    private val reversedSecretRegex = Regex(
        pattern = "(?i)(?<![A-Za-z0-9০-৯])([0-9০-৯]{3,10})\\s+(?:is\\s+my|is\\s+the|হলো\\s+আমার|হচ্ছে\\s+আমার|আমার)\\s+(otp|pin|passcode|mpin|cvv|cvc|ওটিপি|পিন)(?![A-Za-z0-9০-৯])",
    )
    private val labeledAccountOrCardRegex = Regex(
        pattern = "(?i)(?:\\b(card|account|acct|a/c)\\b|(কার্ড|অ্যাকাউন্ট|একাউন্ট))\\s*(?:no|number|num|নম্বর|নাম্বার)?\\s*(?:is|হলো|:|=|-)?\\s*([0-9০-৯][0-9০-৯ -]{5,22})",
    )
    private val longDigitSequenceRegex = Regex("(?:(?<![0-9০-৯])(?:[0-9০-৯][ -]?){12,19}(?![0-9০-৯]))")

    fun redact(raw: String): String {
        if (raw.isBlank()) return raw
        var out = longDigitSequenceRegex.replace(raw) { match ->
            val compact = match.value.replace(Regex("[ -]"), "")
            val precededByPlus = match.range.first > 0 && raw[match.range.first - 1] == '+'
            if (precededByPlus && Regex("^8801[3-9]\\d{8}$").matches(compact)) match.value
            else "[NUMBER REDACTED]"
        }
        out = secretPairRegex.replace(out) { match ->
            "${match.groupValues[1]} [REDACTED]"
        }
        out = banglaSecretPairRegex.replace(out) { match ->
            "${match.groupValues[1]} [REDACTED]"
        }
        out = reversedSecretRegex.replace(out) { match ->
            "[REDACTED] ${match.groupValues[2]}"
        }
        out = labeledAccountOrCardRegex.replace(out) { match ->
            val label = match.groupValues[1].ifBlank { match.groupValues[2] }
            "$label [NUMBER REDACTED]"
        }
        return out
    }

    fun containsSensitiveSecret(raw: String): Boolean = redact(raw) != raw
}
