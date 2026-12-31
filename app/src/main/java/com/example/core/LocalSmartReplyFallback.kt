package com.example.core

/**
 * Instant, deterministic local replies for common everyday Bangla, Banglish, and English
 * conversational phrases so Shuvo AI responds warmly in <2ms even when cloud AI is offline,
 * timed out, or unconfigured in a sideloaded APK.
 */
object LocalSmartReplyFallback {
    private val greetingRegex = Regex(
        "^(?:হ্যালো|হাই|হেই|সালাম|আসসালামু আলাইকুম|নমস্কার|শুভ সকাল|শুভ দুপুর|শুভ বিকেল|শুভ সন্ধ্যা|শুভ রাত্রি|hello|hi|hey|salam|assalamu alaikum|good morning|good afternoon|good evening|good night)[।!.,?\\s]*$",
        RegexOption.IGNORE_CASE,
    )
    private val wakeNameRegex = Regex(
        "^(?:হে\\s+শুভ|হেই\\s+শুভ|হ্যালো\\s+শুভ|হাই\\s+শুভ|ওহে\\s+শুভ|ওকে\\s+শুভ|শুভ|hey\\s+shuvo|hi\\s+shuvo|hello\\s+shuvo|ok\\s+shuvo|shuvo)[।!.,?\\s]*$",
        RegexOption.IGNORE_CASE,
    )
    private val checkInRegex = Regex(
        "^(?:শুনছো|শুনছ|শুনতে\\s+পাচ্ছো|শুনতে\\s+পাচ্ছ|তুমি\\s+কি\\s+জেগে\\s+আছো|জেগে\\s+আছো|তুমি\\s+কি\\s+আছো|আছো|are\\s+you\\s+there|can\\s+you\\s+hear\\s+me|listening)(?:\\s+(?:শুভ|shuvo))?[।!.,?\\s]*$",
        RegexOption.IGNORE_CASE,
    )
    private val doingWhatRegex = Regex(
        "(?:কি\\s+করছো|কী\\s+করছো|কি\\s+করছেন|কি\\s+করো|ki\\s+korcho|what\\s+are\\s+you\\s+doing)",
        RegexOption.IGNORE_CASE,
    )
    private val howAreYouRegex = Regex(
        "(?:কেমন আছো|কেমন আছেন|ভালো আছো|ভালো আছেন|কি খবর|কী খবর|kemon acho|kemon achen|bhalo acho|valo acho|ki khobor|how are you|how's it going)",
        RegexOption.IGNORE_CASE,
    )
    private val ackRegex = Regex(
        "^(?:খুব\\s+ভালো|বেশ\\s+ভালো|দারুণ|চমৎকার|ঠিক\\s+আছে|আচ্ছা\\s+ঠিক\\s+আছে|good\\s+job|nice|great|awesome|perfect)[।!.,?\\s]*$",
        RegexOption.IGNORE_CASE,
    )
    private val identityRegex = Regex(
        "(?:তুমি কে|আপনি কে|তোমার নাম কি|তোমার নাম কী|tumi ke|tomar nam ki|who are you|what is your name)",
        RegexOption.IGNORE_CASE,
    )
    private val capabilityRegex = Regex(
        "(?:তুমি কি করতে পারো|তুমি কী করতে পারো|কি কি করতে পারো|সাহায্য করো|tumi ki korte paro|what can you do|help me|^help$)",
        RegexOption.IGNORE_CASE,
    )
    private val thanksRegex = Regex(
        "(?:ধন্যবাদ|থ্যাংকস|অনেক ধন্যবাদ|dhonnobad|thank you|thanks|shukriya)",
        RegexOption.IGNORE_CASE,
    )

    fun tryReply(rawInput: String): Pair<String, String>? {
        val clean = rawInput.trim().trimEnd('।', '.', '!', '?', ' ')
        if (clean.isBlank()) return null
        return when {
            wakeNameRegex.containsMatchIn(clean) ->
                "হ্যালো! বলুন, কী করতে হবে?" to "Hello! What can I help you with?"
            checkInRegex.containsMatchIn(clean) ->
                "হ্যাঁ, বলুন! আমি শুনছি।" to "Yes, go ahead! I'm listening."
            doingWhatRegex.containsMatchIn(clean) ->
                "আপনার নির্দেশের অপেক্ষায় আছি! কিছু করতে বলুন।" to "Waiting for your command! Tell me what you need."
            greetingRegex.containsMatchIn(clean) ->
                "হ্যালো! বলুন, এখন আপনাকে কীভাবে সাহায্য করব?" to "Hello! How can I help you right now?"
            howAreYouRegex.containsMatchIn(clean) ->
                "আমি ভালো আছি, ধন্যবাদ। বলুন, আজ কী করতে হবে?" to "I'm doing well, thanks! What can I do for you?"
            ackRegex.containsMatchIn(clean) ->
                "ধন্যবাদ! আর কিছু লাগলে বলবেন।" to "Thank you! Let me know if you need anything else."
            identityRegex.containsMatchIn(clean) ->
                "আমি শুভ এ আই, আপনার ব্যক্তিগত ভয়েস সহকারী।" to "I'm Shuvo AI, your personal voice assistant."
            capabilityRegex.containsMatchIn(clean) ->
                "আমি অ্যাপ খোলা, কল ও মেসেজের খসড়া, ভলিউম, সময়, হিসাব, রিমাইন্ডার, খরচ আর স্ক্যাম যাচাই করতে পারি।" to
                    "I can open apps, draft calls/messages, adjust volume, tell time, calculate, set reminders, log expenses, and check scams."
            thanksRegex.containsMatchIn(clean) ->
                "স্বাগতম! আর কিছু লাগলে বলবেন।" to "You're welcome! Let me know if you need anything else."
            else -> null
        }
    }
}
