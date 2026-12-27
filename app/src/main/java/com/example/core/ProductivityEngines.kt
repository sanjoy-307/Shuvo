package com.example.core

/**
 * #11 Undo History stack for recent reversible local actions (never silently rolls back
 * irreversible external OS actions like phone calls, sent SMS, or financial transfers).
 */
data class UndoRecord(
    val id: String,
    val entityType: String, // EXPENSE, REMINDER, SHOPPING, MEMORY, NOTE, PACKING, ALIAS
    val entityId: String,
    val labelBn: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

class UndoHistoryStack(private val maxSize: Int = 5) {
    private val items = ArrayDeque<UndoRecord>()

    @Synchronized
    fun push(record: UndoRecord) {
        items.addFirst(record)
        while (items.size > maxSize) items.removeLast()
    }

    @Synchronized
    fun pop(): UndoRecord? = if (items.isEmpty()) null else items.removeFirst()

    @Synchronized
    fun popById(id: String): UndoRecord? {
        val match = items.firstOrNull { it.id == id } ?: return null
        items.remove(match)
        return match
    }

    @Synchronized
    fun snapshot(): List<UndoRecord> = items.toList()

    @Synchronized
    fun clear() = items.clear()
}

/**
 * #14 Voice-to-Notes structurer — turns long Bangla/Banglish/English spoken text
 * into a clean title + bulleted points with automatic PrivacyRedactor scrubbing.
 */
data class StructuredNoteDraft(
    val title: String,
    val bullets: List<String>,
    val category: String,
)

object VoiceNoteEngine {
    fun structure(rawSpeech: String): StructuredNoteDraft {
        val safe = PrivacyRedactor.redact(rawSpeech.trim())
        if (safe.isBlank()) {
            return StructuredNoteDraft(title = "নতুন নোট", bullets = emptyList(), category = "GENERAL")
        }
        val chunks = safe
            .split(Regex("(?<=[।.!?])\\s+|,\\s*(?=এবং|তারপর|আর|also|then)|;\\s*"))
            .map { it.trim().trimEnd('।', '.', ',') }
            .filter { it.length >= 3 }
            .distinct()

        val title = (chunks.firstOrNull() ?: safe).take(48).trim()
        val bullets = if (chunks.isEmpty()) listOf(safe.take(200)) else chunks.take(12)
        val lower = safe.lowercase()
        val category = when {
            listOf("বাজার", "কেনা", "shopping", "grocery").any { it in lower } -> "SHOPPING"
            listOf("মিটিং", "অফিস", "ক্লায়েন্ট", "meeting", "work", "project").any { it in lower } -> "WORK"
            listOf("ওষুধ", "ডাক্তার", "স্বাস্থ্য", "medicine", "doctor").any { it in lower } -> "HEALTH"
            listOf("খরচ", "বিল", "বাজেট", "bill", "expense").any { it in lower } -> "FINANCE"
            else -> "GENERAL"
        }
        return StructuredNoteDraft(title = title, bullets = bullets, category = category)
    }
}

/**
 * #20 Travel Packing Assistant — generates practical trip-type checklists.
 */
object TravelPackingEngine {
    fun generateChecklist(tripQuery: String): Pair<String, List<String>> {
        val lower = tripQuery.lowercase()
        val base = listOf(
            "ফোন ও চার্জার / পাওয়ার ব্যাংক",
            "জাতীয় পরিচয়পত্র / পাসপোর্ট",
            "প্রয়োজনীয় ওষুধ ও ফার্স্ট এইড",
            "পানির বোতল ও টিস্যু",
            "মানিব্যাগ ও খুচরা টাকা",
        )
        return when {
            listOf("কক্সবাজার", "সৈকত", "সমুদ্র", "beach", "sea", "saint martin", "সেন্টমার্টিন").any { it in lower } ->
                "সমুদ্র ভ্রমণ" to (base + listOf("সানস্ক্রিন ও সানগ্লাস", "হালকা পোশাক ও তোয়ালে", "স্লিপার/স্যান্ডেল", "ওয়াটারপ্রুফ ফোন পাউচ"))
            listOf("পাহাড়", "বান্দরবান", "সাজেক", "রাঙ্গামাটি", "সিলেট", "hill", "trek", "mountain").any { it in lower } ->
                "পাহাড় ভ্রমণ" to (base + listOf("গ্রিপযুক্ত ট্রেকিং জুতা", "হালকা জ্যাকেট/রেইনকোট", "মশা তাড়ানোর ক্রিম", "টর্চলাইট"))
            listOf("অফিস", "ব্যবসা", "মিটিং", "business", "work", "conference").any { it in lower } ->
                "ব্যবসায়িক ভ্রমণ" to (base + listOf("ফরমাল পোশাক", "ল্যাপটপ ও চার্জার", "নোটবুক ও কলম", "ভিজিটিং কার্ড"))
            listOf("বৃষ্টি", "বর্ষা", "rain", "monsoon").any { it in lower } ->
                "বর্ষার ভ্রমণ" to (base + listOf("ছাতা বা রেইনকোট", "ওয়াটারপ্রুফ ব্যাগ", "অতিরিক্ত শুকনো কাপড়"))
            else ->
                "সাধারণ ভ্রমণ" to (base + listOf("অতিরিক্ত পোশাক", "টুথব্রাশ ও টয়লেট্রিজ", "হেডফোন"))
        }
    }
}

/**
 * #9 Family Reminder Card formatter — safe, shareable plain-text card.
 */
object ReminderShareFormatter {
    fun formatCard(title: String, timeText: String, locationTag: String, category: String): String {
        val safeTitle = PrivacyRedactor.redact(title.trim())
        val lines = mutableListOf(
            "📌 Shuvo AI রিমাইন্ডার কার্ড",
            "কাজ: $safeTitle",
        )
        if (timeText.isNotBlank()) lines.add("সময়: ${timeText.trim()}")
        if (locationTag.isNotBlank()) lines.add("স্থান: ${PrivacyRedactor.redact(locationTag.trim())}")
        if (category.isNotBlank() && category != "GENERAL") lines.add("ধরন: $category")
        lines.add("— পরিবারের সবার সুবিধার জন্য শেয়ার করা হয়েছে")
        return lines.joinToString("\n")
    }
}

/**
 * #21 Smart Failure Suggestion — never silently guesses an unrelated app; instead
 * offers clickable contextual "আপনি কি এটা বোঝাতে চেয়েছেন?" suggestions.
 */
object SmartFailureSuggester {
    fun suggest(rawInput: String): List<String> {
        val lower = OfflineCommandParser.normalizeBengaliDigits(rawInput).lowercase()
        val suggestions = mutableListOf<String>()
        when {
            listOf("youtube", "ইউটিউব", "ভিডিও", "video").any { it in lower } ->
                suggestions.addAll(listOf("YouTube খোলো", "YouTube-এ গান খুঁজো"))
            listOf("টাকা", "খরচ", "বিল", "budget", "discount", "ছাড়", "emi").any { it in lower } ->
                suggestions.addAll(listOf("মাসের খরচের তুলনা দেখাও", "বাজেট লিমিট চেক করো", "1000 টাকার 20% ছাড় কত?"))
            listOf("বাজার", "কেনাকাটা", "shopping", "list", "লিস্ট").any { it in lower } ->
                suggestions.addAll(listOf("shopping list দেখাও", "বাজারের তালিকায় চাল যোগ করো"))
            listOf("টাইম", "timer", "ফোকাস", "focus", "pomodoro", "অ্যালার্ম").any { it in lower } ->
                suggestions.addAll(listOf("focus timer 25 মিনিট করো", "৫ মিনিটের টাইমার দাও", "সকাল ৭টায় অ্যালার্ম দাও"))
            listOf("ভ্রমণ", "ব্যাগ", "packing", "travel", "সাজেক", "কক্সবাজার").any { it in lower } ->
                suggestions.addAll(listOf("পাহাড় ভ্রমণের প্যাকিং লিস্ট বানাও", "সমুদ্র ভ্রমণের প্যাকিং লিস্ট বানাও"))
            listOf("তারিখ", "বাংলা", "ঈদ", "ছুটি", "date", "holiday").any { it in lower } ->
                suggestions.addAll(listOf("আজ বাংলা কত তারিখ?", "পরবর্তী সরকারি ছুটি কবে?"))
            listOf("ক্যামেরা", "ছবি", "photo", "camera", "গ্যালারি").any { it in lower } ->
                suggestions.addAll(listOf("ক্যামেরা খোলো", "গ্যালারি খোলো"))
            else -> suggestions.addAll(listOf("দৈনিক ব্রিফিং দেখাও", "ব্যাটারি কত আছে?", "আজ বাংলা কত তারিখ?"))
        }
        return suggestions.distinct().take(3)
    }
}

/**
 * #22 Clipboard Assistant safe local inspector — only invoked on explicit user tap/command,
 * scrubs OTP/PIN/card numbers before any display or cloud handoff, and runs scam heuristics.
 */
data class ClipboardAnalysis(
    val previewSafeText: String,
    val hadSensitiveSecrets: Boolean,
    val scamResult: ScamCheckResult,
    val suggestedActionBn: String,
)

object ClipboardAssistantEngine {
    fun analyze(rawClipboard: String): ClipboardAnalysis {
        val trimmed = rawClipboard.trim()
        val hasSecret = PrivacyRedactor.containsSensitiveSecret(trimmed)
        val safeText = PrivacyRedactor.redact(trimmed).take(600)
        val scam = ScamHeuristicEngine.analyze(trimmed)
        val suggestion = when {
            hasSecret -> "ক্লিপবোর্ডে সংবেদনশীল তথ্য (OTP/PIN/কার্ড) পাওয়া গেছে — নিরাপত্তার জন্য রেড্যাক্ট করা হয়েছে, ক্লাউডে পাঠানো হবে না।"
            scam.severity == "HIGH" -> "সতর্কতা! এটি সন্দেহজনক বা স্ক্যাম লিংক/মেসেজ হতে পারে (${scam.riskScore}/100)।"
            trimmed.startsWith("http", ignoreCase = true) -> "একটি লিংক পাওয়া গেছে — নিরাপদ যাচাই বা সারসংক্ষেপের জন্য প্রস্তুত।"
            trimmed.length > 140 -> "লম্বা লেখা পাওয়া গেছে — সংক্ষিপ্ত নোট বা বাংলা/ইংরেজি অনুবাদ করতে পারেন।"
            else -> "লেখাটি বাংলা/ইংরেজি অনুবাদ বা নোটে সংরক্ষণ করতে পারেন।"
        }
        return ClipboardAnalysis(
            previewSafeText = safeText,
            hadSensitiveSecrets = hasSecret,
            scamResult = scam,
            suggestedActionBn = suggestion,
        )
    }
}
