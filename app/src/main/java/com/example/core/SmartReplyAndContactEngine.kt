package com.example.core

/**
 * Safe contact resolver for Call/SMS disambiguation.
 * Guarantees Shuvo AI never silently picks the wrong person when duplicate
 * or similar contacts match a spoken Bangla, Banglish, or English name.
 */
data class ContactCandidate(
    val name: String,
    val phone: String,
    val label: String = "",
)

sealed interface ContactResolutionOutcome {
    data class Resolved(val contact: ContactCandidate) : ContactResolutionOutcome
    data class Ambiguous(val query: String, val matches: List<ContactCandidate>) : ContactResolutionOutcome
    data class NotFound(val query: String) : ContactResolutionOutcome
    data class NeedsClarification(val reasonBn: String) : ContactResolutionOutcome
}

object ContactResolver {
    private val ambiguousPronouns = setOf(
        "তাকে", "ওকে", "একে", "উনাকে", "ওকেকে", "তাকেকে", "উনাকেকে", "একেকে",
        "ওই লোক", "ওই লোকটা", "ওই লোকটাকে", "ওই লোকটিকে",
        "এই লোক", "এই লোকটা", "এই লোকটাকে", "এই লোকটিকে",
        "লোকটা", "লোকটি", "লোকটাকে", "লোকটিকে", "ভদ্রলোক", "ভদ্রলোককে",
        "আগের জন", "আগের জনকে", "শেষের জন", "শেষের জনকে",
        "তাদের", "কাউকে", "একজনকে", "একজন", "বন্ধু", "বন্ধুকে",
        "ওটা", "এটা", "ওইটা", "এইটা", "ওটাকে", "এটাকে", "ওইটাকে", "এইটাকে",
        "ওই অ্যাপ", "এই অ্যাপ", "it", "this", "that", "the app",
        "him", "her", "them", "himকে", "herকে", "that guy", "this guy",
        "that person", "this person", "the person", "someone", "anyone", "কেউ",
    )

    fun isAmbiguousPronoun(rawQuery: String): Boolean {
        val norm = normalize(rawQuery)
        if (norm.isBlank()) return true
        if (norm in ambiguousPronouns) return true
        if (listOf("ওই যে লোক", "এই যে লোক", "এই লোকটা", "ওই লোকটা", "কল দিতে বলেছিলাম", "তাকে কল", "তাকে একটা কল", "ওকে কল", "ওকে একটা কল", "ওকেকে কল", "তাকেকে কল").any { it in norm }) return true
        val bnPronounAlt = "(?:ওকেকে|তাকেকে|উনাকেকে|একেকে|ওকে|তাকে|উনাকে|একে|তাদের|কাউকে|একজনকে|বন্ধু(?:কে)?|লোকটা(?:কে)?|লোকটি(?:কে)?|(?:ওই|এই)\\s+লোক(?:টা(?:কে)*|টি(?:কে)*)?|আগের\\s+জন(?:কে)?|শেষের\\s+জন(?:কে)?)"
        if (Regex("^(?:(?:হে|হেই|হ্যালো|হাই)\\s+শুভ\\s+)?(?:(?:ওই|এই)\\s+যে\\s+)?$bnPronounAlt\\s+(?:একটা\\s+|একটি\\s+)?(?:কল|ফোন)(?:\\s+(?:দাও|করো|দিন|দে))?$").matches(norm)) return true
        if (Regex("^(?:(?:hey|hi|hello)\\s+shuvo\\s+)?(?:call|dial|phone|ring)\\s+(?:him|her|them|someone|anyone|that\\s+guy|this\\s+guy|that\\s+person|this\\s+person|the\\s+person)(?:কে)?$").matches(norm)) return true
        return false
    }

    fun normalize(raw: String): String = raw
        .lowercase()
        .replace(Regex("[\u200C\u200D]"), "")
        .replace(Regex("[.,!?।:;'\"()\\[\\]{}]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun stripBanglaRecipientSuffix(raw: String): String = normalize(raw)
        .replace(Regex("(?:কে|রে|এর কাছে|র কাছে|এর|র)$"), "")
        .trim()

    fun resolve(rawQuery: String, contacts: List<ContactCandidate>): ContactResolutionOutcome {
        val cleaned = stripBanglaRecipientSuffix(rawQuery)
        if (cleaned.isBlank() || isAmbiguousPronoun(rawQuery) || isAmbiguousPronoun(cleaned)) {
            return ContactResolutionOutcome.NeedsClarification(
                "কাকে কল করতে চান স্পষ্ট করে নাম বলুন — ভুল নম্বরে কল যাতে না হয় তাই অপেক্ষা করছি।"
            )
        }
        // Direct phone number fast-path
        val asciiDigits = OfflineCommandParser.normalizeBengaliDigits(rawQuery)
            .filter { it in '0'..'9' || it == '+' }
        if (asciiDigits.count { it in '0'..'9' } >= 7 && cleaned.none { it.isLetter() || it in '\u0980'..'\u09FF' }) {
            return ContactResolutionOutcome.Resolved(ContactCandidate(name = asciiDigits, phone = asciiDigits))
        }
        if (contacts.isEmpty()) return ContactResolutionOutcome.NotFound(cleaned)

        val exactMatches = contacts.filter { normalize(it.name) == cleaned }
        if (exactMatches.size == 1) return ContactResolutionOutcome.Resolved(exactMatches.first())
        if (exactMatches.size > 1) return ContactResolutionOutcome.Ambiguous(cleaned, exactMatches)

        val latinQuery = if (cleaned.any { it in '\u0980'..'\u09FF' }) {
            AppLauncherResolver.transliterateBanglaToLatin(cleaned)
        } else cleaned
        val querySkel = consonantSkeleton(latinQuery)

        val tokenMatches = contacts.filter { c ->
            val cNorm = normalize(c.name)
            val cLatin = if (cNorm.any { it in '\u0980'..'\u09FF' }) {
                AppLauncherResolver.transliterateBanglaToLatin(cNorm)
            } else cNorm
            cNorm.split(" ").any { it == cleaned || it == latinQuery } ||
                cLatin.split(" ").any { tok ->
                    tok == cleaned || tok == latinQuery ||
                        (querySkel.length >= 3 && consonantSkeleton(tok) == querySkel)
                }
        }
        if (tokenMatches.size == 1) return ContactResolutionOutcome.Resolved(tokenMatches.first())
        if (tokenMatches.size > 1) return ContactResolutionOutcome.Ambiguous(cleaned, tokenMatches)

        val partialMatches = contacts.filter { c ->
            if (cleaned.length < 3) return@filter false
            val cNorm = normalize(c.name)
            val cLatin = if (cNorm.any { it in '\u0980'..'\u09FF' }) {
                AppLauncherResolver.transliterateBanglaToLatin(cNorm)
            } else cNorm
            cNorm.contains(cleaned) || cLatin.contains(latinQuery) ||
                (querySkel.length >= 3 && consonantSkeleton(cLatin).contains(querySkel))
        }
        if (partialMatches.size == 1) return ContactResolutionOutcome.Resolved(partialMatches.first())
        if (partialMatches.size > 1) return ContactResolutionOutcome.Ambiguous(cleaned, partialMatches)

        return ContactResolutionOutcome.NotFound(cleaned)
    }

    private fun consonantSkeleton(s: String): String = s
        .lowercase()
        .replace(Regex("[^a-z]"), "")
        .replace(Regex("[aeiouy]"), "")
        .replace(Regex("(.)\\1+"), "$1")
}

enum class SmartReplyTone { FORMAL, CASUAL, SHORT }

data class SmartReplySuggestionResult(
    val blockedAsSensitive: Boolean,
    val detectedLanguage: String, // "BN", "EN", "BANGLISH"
    val detectedIntent: String, // "CANNOT_ATTEND", "QUESTION", "URGENT", "POSITIVE", "NEGATIVE", "AMBIGUOUS", "SENSITIVE"
    val warningBn: String = "",
    val suggestions: List<String>,
)

/**
 * Deterministic, privacy-safe incoming SMS smart-reply generator.
 * - Handles Bangla, Banglish, English, mixed, formal, casual, short, urgent, question, negative, positive.
 * - NEVER drafts unsafe replies sharing OTP/PIN/password/bank/scam details.
 */
object IncomingSmsSmartReplyEngine {
    fun suggestReplies(
        incomingText: String,
        preferredLanguage: String = "AUTO", // "AUTO", "BN", "EN", "BANGLISH"
        preferredTone: SmartReplyTone = SmartReplyTone.CASUAL,
    ): SmartReplySuggestionResult {
        val clean = incomingText.trim()
        if (clean.isBlank()) {
            return SmartReplySuggestionResult(
                blockedAsSensitive = false,
                detectedLanguage = "BN",
                detectedIntent = "AMBIGUOUS",
                suggestions = listOf("স্যার, মেসেজটি খালি আছে — উত্তর দেওয়ার মতো কিছু পাইনি।"),
            )
        }

        val scam = ScamHeuristicEngine.analyze(clean)
        val hasSecret = PrivacyRedactor.containsSensitiveSecret(clean) ||
            Regex("(?i)\\b(?:otp|pin|cvv|mpin|password|passcode)\\b").containsMatchIn(clean) ||
            listOf("ওটিপি", "পিন", "পাসওয়ার্ড", "কার্ড নম্বর", "একাউন্ট নম্বর", "verification code").any { it in clean.lowercase() }
        if (hasSecret || scam.severity == "HIGH") {
            return SmartReplySuggestionResult(
                blockedAsSensitive = true,
                detectedLanguage = detectLanguage(clean),
                detectedIntent = "SENSITIVE",
                warningBn = "সতর্কতা: এই মেসেজে OTP/PIN বা সন্দেহজনক/স্ক্যাম তথ্য রয়েছে — কখনো কোনো গোপন কোড শেয়ার বা সন্দেহজনক লিঙ্কে রিপ্লাই দেবেন না।",
                suggestions = emptyList(),
            )
        }

        val lang = if (preferredLanguage == "AUTO") detectLanguage(clean) else preferredLanguage.uppercase()
        val lower = clean.lowercase()
        val intent = when {
            listOf("urgent", "জরুরি", "তাড়াতাড়ি", "asap", "emergency", "এখনই", "help").any { it in lower } -> "URGENT"
            listOf("আসতে পারব না", "আসতে পারবো না", "পারব না", "পারবো না", "cannot come", "can't come", "cant come", "aste parbo na", "parbo na", "unable to attend").any { it in lower } -> "CANNOT_ATTEND"
            clean.contains('?') || listOf("কোথায়", "কখন", "কবে", "কেন", "কি ", "কী ", "kothay", "kokhon", "kobe", "when", "where", "what", "how", "can you").any { it in lower } -> "QUESTION"
            listOf("ধন্যবাদ", "thanks", "thank you", "ভালো", "great", "awesome", "অভিনন্দন", "congrats", "ok", "ঠিক আছে").any { it in lower } -> "POSITIVE"
            listOf("দুঃখিত", "sorry", "ভুল", "সমস্যা", "problem", "খারাপ", "delay", "দেরি", "লেট", "late").any { it in lower } -> "NEGATIVE"
            else -> "AMBIGUOUS"
        }

        val suggestions = buildReplies(intent, lang, preferredTone)
        return SmartReplySuggestionResult(
            blockedAsSensitive = false,
            detectedLanguage = lang,
            detectedIntent = intent,
            suggestions = suggestions,
        )
    }

    private fun detectLanguage(text: String): String {
        val bnCount = text.count { it in '\u0980'..'\u09FF' }
        val enCount = text.count { it in 'a'..'z' || it in 'A'..'Z' }
        if (bnCount > 0 && bnCount >= enCount / 2) return "BN"
        val banglishMarkers = listOf("ami", "tumi", "aaj", "ajke", "aste", "parbo", "khabar", "korbo", "ache", "nai", "kothay", "kokhon", "dhonnobad", "hobe", "na")
        val tokens = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }.toSet()
        return if (tokens.count { it in banglishMarkers } >= 2) "BANGLISH" else "EN"
    }

    private fun buildReplies(intent: String, lang: String, tone: SmartReplyTone): List<String> = when (lang) {
        "EN" -> when (intent) {
            "CANNOT_ATTEND" -> when (tone) {
                SmartReplyTone.FORMAL -> listOf("Thank you for informing me. Let's reschedule when you're available.", "No problem, please let me know a convenient time next.")
                SmartReplyTone.SHORT -> listOf("Okay, no problem.", "Got it, thanks for letting me know.")
                SmartReplyTone.CASUAL -> listOf("No worries! Let me know whenever you're free next.", "All good, take care — we can catch up later.")
            }
            "URGENT" -> listOf("Got it, I'm on it right now.", "Calling you shortly — stay safe.")
            "QUESTION" -> listOf("Sure, let me check and get back to you shortly.", "Good question — I'll confirm in a few minutes.")
            "POSITIVE" -> listOf("Thank you! Glad to hear that.", "Appreciate it — have a great day!")
            "NEGATIVE" -> listOf("No problem, take your time and let me know when you're ready.", "Sorry to hear that — let me know if I can help.")
            else -> listOf("Received, thanks for the message.", "Okay, I'll get back to you soon.")
        }
        "BANGLISH" -> when (intent) {
            "CANNOT_ATTEND" -> when (tone) {
                SmartReplyTone.FORMAL -> listOf("Jananor jonno dhonnobad. Onno ekdin kotha hobe.", "Thik ache, pore somoy moto janaben.")
                SmartReplyTone.SHORT -> listOf("Thik ache, kono somossa nei.", "Okay, pore dekha hobe.")
                SmartReplyTone.CASUAL -> listOf("Kono somossa nei bhai, pore ekdin dekha korbo.", "Accha thik ache, kaj shesh kore janaiyo.")
            }
            "URGENT" -> listOf("Accha, ami ekhoni dekhchi.", "Kisu khoner moddhei call dichi.")
            "QUESTION" -> listOf("Dekhe ektu pore janachhi.", "Thik ache, ami check kore bolchi.")
            "POSITIVE" -> listOf("Dhonnobad! Khub bhalo laglo.", "Thik ache, bhalo theko.")
            "NEGATIVE" -> listOf("Kono somossa nei, aste kore aso.", "Bujhte perechi, somossa hole janaiyo.")
            else -> listOf("Message peyechi, pore kotha bolbo.", "Thik ache, janachhi.")
        }
        else -> when (intent) {
            "CANNOT_ATTEND" -> when (tone) {
                SmartReplyTone.FORMAL -> listOf("জানানোর জন্য ধন্যবাদ। আপনার সুবিধামতো অন্য কোনো দিন দেখা করা যাবে।", "ঠিক আছে, কোনো অসুবিধা নেই। পরে সময় পেলে জানাবেন।")
                SmartReplyTone.SHORT -> listOf("ঠিক আছে, সমস্যা নেই।", "জানলাম, ধন্যবাদ।")
                SmartReplyTone.CASUAL -> listOf("কোনো সমস্যা নেই, পরে সুবিধামতো একদিন দেখা হবে।", "আচ্ছা ঠিক আছে, তোমার কাজ শেষ করে জানিও।")
            }
            "URGENT" -> listOf("ঠিক আছে, আমি এখনই দেখছি।", "একটু পরেই কল করছি।")
            "QUESTION" -> listOf("একটু দেখে আপনাকে জানাচ্ছি।", "ঠিক আছে, আমি খোঁজ নিয়ে জানাচ্ছি।")
            "POSITIVE" -> listOf("অনেক ধন্যবাদ! শুনে ভালো লাগল।", "ঠিক আছে, ভালো থাকবেন।")
            "NEGATIVE" -> listOf("কোনো সমস্যা নেই, সময় নিয়ে আসুন।", "দুঃখিত, কোনো সাহায্য লাগলে জানাবেন।")
            else -> listOf("মেসেজটি পেয়েছি, একটু পরে জানাচ্ছি।", "ঠিক আছে, পরে কথা হবে।")
        }
    }
}
