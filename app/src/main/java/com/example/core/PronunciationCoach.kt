package com.example.core

import kotlin.math.min

/**
 * Idea #9: Daily Bangla-English pronunciation practice deck & accuracy scoring engine.
 */
data class PracticePhrase(
    val id: String,
    val english: String,
    val phoneticBn: String,
    val meaningBn: String,
    val exampleEn: String,
)

data class PronunciationResult(
    val target: String,
    val spoken: String,
    val score: Int, // 0..100
    val feedbackBn: String,
)

object PronunciationCoach {
    val dailyDeck = listOf(
        PracticePhrase("p1", "Could you please repeat that?", "কুড ইউ প্লিজ রিপিট দ্যাট?", "দয়া করে আবার বলবেন?", "Sorry, the line was unclear. Could you please repeat that?"),
        PracticePhrase("p2", "I appreciate your help", "আই অ্যাপ্রিশিয়েট ইয়োর হেল্প", "আপনার সাহায্যের জন্য ধন্যবাদ", "Thank you so much, I appreciate your help."),
        PracticePhrase("p3", "Let's schedule a meeting", "লেটস শেডিউল আ মিটিং", "চলুন একটি মিটিং ঠিক করি", "Let's schedule a meeting for tomorrow morning."),
        PracticePhrase("p4", "How much does this cost?", "হাউ মাচ ডাজ দিস কস্ট?", "এটার দাম কত?", "Excuse me, how much does this cost?"),
        PracticePhrase("p5", "I am running a little late", "আই অ্যাম রানিং আ লিটল লেট", "আমার একটু দেরি হচ্ছে", "Traffic is heavy, so I am running a little late."),
        PracticePhrase("p6", "Please send me the details", "প্লিজ সেন্ড মি দ্য ডিটেইলস", "দয়া করে বিস্তারিত পাঠিয়ে দিন", "Please send me the details on email."),
        PracticePhrase("p7", "That sounds like a great idea", "দ্যাট সাউন্ডস লাইক আ গ্রেট আইডিয়া", "এটা দারুণ একটি ধারণা", "Yes, that sounds like a great idea!"),
        PracticePhrase("p8", "Where is the nearest pharmacy?", "হোয়ার ইজ দ্য নিয়ারেস্ট ফার্মেসি?", "সবচেয়ে কাছের ওষুধের দোকান কোথায়?", "Can you tell me where the nearest pharmacy is?"),
    )

    fun score(targetPhrase: String, spokenText: String): PronunciationResult {
        val cleanTarget = normalize(targetPhrase)
        val cleanSpoken = normalize(spokenText)
        if (cleanSpoken.isBlank()) {
            return PronunciationResult(targetPhrase, spokenText, 0, "কোনো কথা শোনা যায়নি — মাইক ট্যাপ করে আবার বলুন।")
        }
        val dist = levenshtein(cleanTarget, cleanSpoken)
        val maxLen = maxOf(cleanTarget.length, cleanSpoken.length, 1)
        val charScore = (((maxLen - dist).toFloat() / maxLen) * 100f).toInt().coerceIn(0, 100)

        val targetWords = cleanTarget.split(" ").filter { it.isNotBlank() }.toSet()
        val spokenWords = cleanSpoken.split(" ").filter { it.isNotBlank() }.toSet()
        val wordOverlap = if (targetWords.isEmpty()) 0 else {
            (targetWords.intersect(spokenWords).size * 100) / targetWords.size
        }

        val combined = ((charScore * 0.5f) + (wordOverlap * 0.5f)).toInt().coerceIn(0, 100)
        val feedback = when {
            combined >= 90 -> "চমৎকার উচ্চারণ! একদম নিখুঁত হয়েছে।"
            combined >= 70 -> "খুব ভালো হয়েছে! আরেকবার ধীরে বললে ৯০%+ হবে।"
            combined >= 45 -> "ভালো চেষ্টা — “শুনুন” বাটনে চাপ দিয়ে উচ্চারণ মিলিয়ে নিন।"
            else -> "ধীরে ও স্পষ্টভাবে আবার চেষ্টা করুন।"
        }
        return PronunciationResult(
            target = targetPhrase,
            spoken = spokenText,
            score = combined,
            feedbackBn = feedback,
        )
    }

    private fun normalize(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9\\s]"), "").replace(Regex("\\s+"), " ").trim()

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            curr.copyInto(prev)
        }
        return prev[b.length]
    }
}
