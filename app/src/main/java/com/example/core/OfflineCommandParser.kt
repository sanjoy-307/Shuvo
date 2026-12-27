package com.example.core

/**
 * Unified deterministic Bangla + English + Banglish command parser used identically
 * by BOTH Typed Command Input and Voice Command Transcripts.
 *
 * Covers A-to-Z Universal Phone Control:
 * App launch/close/switch, Navigation (Home/Back/Recents/Notifications/QuickSettings/Lock),
 * Screenshot & Brightness, Call/Dialer/Contacts/Recent Calls, SMS & Smart Reply, Email Drafts,
 * Full Media & Volume %, Camera modes, Gallery/Photos, 20 Settings shortcuts,
 * Web/YouTube/Maps Search, Calculator/Math/Unit Conversion/Timer/Stopwatch/Calendar,
 * Files/PDF/Word/Excel, Focus/DND, Battery, Play Store, Expense, Money Guard, Undo, SOS,
 * and session context-aware follow-up commands.
 */
data class ParsedOfflineCommand(
    val actionType: String,
    val normalizedIntent: String,
    val targetValue: String,
    val summaryBn: String,
    val summaryEn: String,
    val riskLevel: RiskLevel,
    val steps: List<String>,
    val amount: Double = 0.0,
    val category: String = "General",
    val payloadText: String = "",
)

object OfflineCommandParser {
    private val wakePrefixes = listOf(
        "হে শুভ", "হে সুভো", "শুনো শুভ", "শোনো শুভ", "ওহে শুভ", "আচ্ছা শুভ",
        "hey shuvo", "hi shuvo", "ok shuvo", "hello shuvo", "শুভ ", "shuvo "
    )

    private val leadingLaunchVerbs = listOf(
        "please open ", "please launch ", "please start ", "go to ", "switch to ", "take me to ",
        "open ", "launch ", "start ", "run ", "kholo ", "chalu koro ", "khule dao ",
        "খোলো ", "খুলো ", "খুলে দাও ", "ওপেন করো ", "ওপেন ", "চালু করো ", "চালু ", "চালাও ", "যাও ",
    )

    private val trailingLaunchVerbs = listOf(
        " open kore din", " open kore dao", " open koro", " open dao", " open kor", " open করো", " open কর",
        " chalu kore dao", " chalu koro", " chalu koira dao", " chalu koira de", " khule din", " khule dao", " khule de", " khuila din", " khuila de", " khuila dao", " kholo", " niye jao", " dhoko", " jao", " open", " launch",
        " ওপেন করে দাও", " ওপেন করে দিন", " ওপেন করে দে", " ওপেন করো", " ওপেন কর", " ওপেন করুন", " ওপেন",
        " খুলে দাও", " খুলে দিন", " খুলে দে", " খুইলা দে", " খুইলা দাও", " খোলো", " খুলো", " খুলুন",
        " চালু করে দাও", " চালু করে দিন", " চালু করে দে", " চালু কইরা দে", " চালু কইরা দাও", " চালু করো", " চালু কর", " চালু করুন", " চালু", " চালাও",
        " নিয়ে যাও", " দিয়ে দাও", " দিয়ে দাও", " এ ঢোকো", " ঢোকো", " তে যাও", " এ যাও", " যাও", " যান", " যাবো", " যাব", " দেখাও তো", " দেখাও", " দাও",
    )

    private val nonAppWords = setOf(
        "hi", "hello", "hey", "ok", "okay", "thanks", "thank you", "bye", "help",
        "হ্যালো", "হাই", "ধন্যবাদ", "কেমন আছো", "তুমি কে", "আজকের আবহাওয়া", "কি খবর",
        "রুটিন", "দৈনিক ব্রিফিং", "ব্রিফিং", "গল্প", "কবিতা", "হিসাব", "বাজেট", "খরচ",
    )

    fun normalizeBengaliDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            sb.append(
                when (ch) {
                    '০' -> '0'; '১' -> '1'; '২' -> '2'; '৩' -> '3'; '৪' -> '4'
                    '৫' -> '5'; '৬' -> '6'; '৭' -> '7'; '৮' -> '8'; '৯' -> '9'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    fun normalizeInput(rawInput: String): String {
        return rawInput
            .replace(Regex("[\u200C\u200D]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun containsWakeWord(text: String, customWakeWord: String = "হে শুভ"): Boolean {
        val lower = normalizeInput(text).lowercase()
        val customLower = customWakeWord.trim().lowercase()
        if (customLower.isNotBlank() && lower.contains(customLower)) return true
        return listOf(
            "হে শুভ", "হেই শুভ", "হে সুভো", "হাই শুভ", "ওকে শুভ", "হ্যালো শুভ",
            "শুনো শুভ", "শোনো শুভ", "ওহে শুভ",
            "hey shuvo", "hi shuvo", "ok shuvo", "hello shuvo",
        ).any { lower.contains(it) }
    }

    fun stripWakeWord(text: String): String {
        var cleaned = normalizeInput(text)
        // Iteratively strip interleaved wake words and leading hesitations,
        // supporting punctuation boundaries ("শুভ...", "শুভ,", "shuvo...")
        // so "আচ্ছা শুভ... একটু... ইউটিউব খোলো" resolves in <1ms offline!
        var changed: Boolean
        var guard = 0
        val boundaryWakeRegex = Regex(
            "^(?:হে\\s+শুভ|হেই\\s+শুভ|হে\\s+সুভো|হাই\\s+শুভ|ওকে\\s+শুভ|হ্যালো\\s+শুভ|শুনো\\s+শুভ|শোনো\\s+শুভ|ওহে\\s+শুভ|আচ্ছা\\s+শুভ|hey\\s+shuvo|hi\\s+shuvo|ok\\s+shuvo|hello\\s+shuvo|শুভ|shuvo)[,\\s:!।….\\-]+",
            RegexOption.IGNORE_CASE,
        )
        do {
            changed = false
            guard++
            val wakeMatch = boundaryWakeRegex.find(cleaned)
            if (wakeMatch != null) {
                val dropped = cleaned.substring(wakeMatch.range.last + 1).trim()
                if (dropped.isNotBlank()) {
                    cleaned = dropped
                    changed = true
                }
            }
            val afterHes = stripLeadingHesitations(cleaned)
            if (afterHes != cleaned && afterHes.isNotBlank()) {
                cleaned = afterHes
                changed = true
            }
            for (prefix in wakePrefixes) {
                if (cleaned.startsWith(prefix, ignoreCase = true)) {
                    val dropped = cleaned.drop(prefix.length).trim().trimStart(',', ':', '-', '।', '…', '.').trim()
                    if (dropped.isNotBlank()) {
                        cleaned = dropped
                        changed = true
                        break
                    }
                }
            }
        } while (changed && guard < 6)
        return cleaned.ifBlank { normalizeInput(text) }
    }

    /**
     * Splits compound voice commands like "YouTube খোলো এবং ভলিউম বাড়াও" or "open camera and mute"
     * ONLY when both halves are independently parseable deterministic commands.
     */
    fun splitCompoundCommands(
        rawInput: String,
        initialContext: VoiceContextSnapshot = VoiceContextSnapshot(),
        nowMs: Long = System.currentTimeMillis(),
    ): List<String> {
        val cleaned = stripWakeWord(rawInput)
            .replace(Regex("\\.{2,}|…+"), " ")
            .replace(Regex("\\s+"), " ")
            .trimEnd('.', '।', '!', '?')
            .trim()
        if (cleaned.length < 6) return listOf(cleaned)
        // Collapse repeated consecutive connectors ("এবং এবং" -> "এবং", "then then" -> "then")
        val normalized = cleaned
            .replace(Regex("\\b(and|then|ar)\\s+\\1\\b", RegexOption.IGNORE_CASE), "$1")
            .replace(Regex("(এবং|তারপর|এরপর|পরে|আর)\\s+\\1"), "$1")
            .replace(Regex(",\\s*(?:এবং|তারপর|এরপর|পরে|আর|and\\s+then|then|and)\\s+", RegexOption.IGNORE_CASE), " তারপর ")
        val separators = Regex(
            "\\s+(?:এবং\\s+তারপর|এবং\\s+পরে|তারপর\\s+আবার|ও\\s+তারপর|এবং|তারপর|এরপর|পরে|আর|ar|and\\s+then|then|and)\\s+",
            RegexOption.IGNORE_CASE
        )
        val parts = normalized.split(separators).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size in 2..MAX_COMPOUND_STEPS && allStepsParseWithContext(parts, initialContext, nowMs)) {
            return parts
        }
        // Fallback: semicolon- or comma-separated commands ("YouTube খোলো, ভলিউম বাড়াও")
        if (cleaned.contains(';')) {
            val semiParts = cleaned.split(';').map { it.trim() }.filter { it.isNotBlank() }
            if (semiParts.size in 2..MAX_COMPOUND_STEPS && allStepsParseWithContext(semiParts, initialContext, nowMs)) {
                return semiParts
            }
        }
        if (cleaned.contains(',')) {
            val commaParts = cleaned.split(',').map { it.trim() }.filter { it.isNotBlank() }
            if (commaParts.size in 2..MAX_COMPOUND_STEPS && allStepsParseWithContext(commaParts, initialContext, nowMs)) {
                return commaParts
            }
        }
        return listOf(cleaned)
    }

    private const val MAX_COMPOUND_STEPS = 20

    private fun allStepsParseWithContext(
        parts: List<String>,
        initialContext: VoiceContextSnapshot,
        nowMs: Long,
    ): Boolean {
        var ctx = initialContext
        for (part in parts) {
            val parsed = parseSingle(part, ctx, nowMs) ?: return false
            ctx = ctx.copy(
                lastOpenedApp = when (parsed.actionType.uppercase()) {
                    "OPEN_APP" -> parsed.targetValue.ifBlank { ctx.lastOpenedApp }
                    "OPEN_CAMERA" -> "Camera"
                    "OPEN_GALLERY" -> "Gallery"
                    "OPEN_BROWSER" -> "Chrome"
                    "OPEN_EMAIL" -> "Gmail"
                    "MAPS" -> "Maps"
                    "OPEN_MUSIC" -> "Music"
                    else -> ctx.lastOpenedApp
                },
                lastActionType = parsed.actionType.uppercase(),
                lastTargetValue = parsed.targetValue,
                lastDraftBody = if (parsed.actionType.uppercase() in setOf("SMS", "EMAIL", "SMART_REPLY")) parsed.payloadText else ctx.lastDraftBody,
                lastDraftKind = when (parsed.actionType.uppercase()) {
                    "SMS", "DRAFT_MESSAGE" -> "SMS"
                    "EMAIL" -> "EMAIL"
                    else -> ctx.lastDraftKind
                },
                lastTimestampMs = nowMs,
            )
        }
        return true
    }

    fun parse(
        rawInput: String,
        context: VoiceContextSnapshot = VoiceContextSnapshot(),
        nowMs: Long = System.currentTimeMillis(),
    ): ParsedOfflineCommand? = parseSingle(rawInput, context, nowMs)

    private fun parseSingle(
        rawInput: String,
        context: VoiceContextSnapshot = VoiceContextSnapshot(),
        nowMs: Long = System.currentTimeMillis(),
    ): ParsedOfflineCommand? {
        val rawCleaned = stripWakeWord(rawInput)
            .replace(Regex("\\.{2,}|…+"), " ")
            .replace(Regex("\\s+"), " ")
            .trimEnd('.', '।', '!', '?')
            .trim()
        val rawLowerCheck = normalizeBengaliDigits(rawCleaned).lowercase().replace(Regex("\\s+"), " ").trim()
        if (rawLowerCheck.isBlank()) return null

        // Block negative/abort fragments immediately so "বন্ধ করো না" or "না, এটা না" never trigger self-correction
        val abortFragments = setOf(
            "না, এটা না", "না না, এটা না", "না না, অন্যটা", "বন্ধ করো না", "এটা না", "ওটা না", "এটা নয়",
            "এইটা না, ওইটা করো", "এইটা না ওইটা করো", "এটা না, ওটা করো", "এটা না ওটা করো",
            "মানে আগেরটা না, তার আগেরটা", "আগেরটা না, তার আগেরটা", "তার আগেরটা",
            "ওইটা করো", "ওটা করো", "এটা করো", "এইটা করো",
            "কিছু না", "বাদ দাও", "থাক লাগবে না", "অন্যটা", "আরেকটা", "শেষেরটা", "ওটা", "এটা",
            "forget it", "never mind", "wait", "একটু wait", "থামো একটু", "থামো তো", "দাঁড়াও",
        )
        if (rawLowerCheck in abortFragments) return null
        // Guard ambiguous pronoun calls early (on rawInput BEFORE 'ওকে' is stripped as a filler!)
        // so they NEVER fall through to bare 'কল দাও' or trailing 'দাও' app-launch extraction.
        val rawOrigLower = normalizeBengaliDigits(rawInput).lowercase().replace(Regex("\\s+"), " ").trim()
        if (listOf("কল", "ফোন", "call").any { it in rawOrigLower } &&
            (ContactResolver.isAmbiguousPronoun(rawInput) || ContactResolver.isAmbiguousPronoun(rawCleaned))
        ) {
            return null
        }

        // Handle natural English/mixed self-corrections (e.g. "Chrome... no wait... open Telegram", "actually open WhatsApp", "not A, open B")
        val selfCorrectionMatch = Regex(
            "(?:^|[,\\s]+)(?:no\\s+wait|wait\\s+no|sorry\\s+actually|sorry\\s+i\\s+meant|actually\\s+no|actually|i\\s+meant|i\\s+mean)[,\\s]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(rawCleaned)
        if (selfCorrectionMatch != null) {
            val corrected = selfCorrectionMatch.groupValues[1].trim()
            if (corrected.isNotBlank() && corrected != rawCleaned) {
                parseSingle(corrected, context, nowMs)?.let { return it }
            }
        }
        val notCommaMatch = Regex("^not\\s+.+?[,\\s]+(?:open|launch|go\\s+to|start)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(rawCleaned)
        if (notCommaMatch != null) {
            val target = notCommaMatch.groupValues[1].trim()
            if (target.isNotBlank()) {
                parseSingle("open $target", context, nowMs)?.let { return it }
            }
        }
        val bnSelfLeadMatch = Regex(
            "^(?:sorry[,\\s]+)?(?:ভুল\\s+বললাম|না\\s+মানে|আরে\\s+না|থাক\\s+না|ও\\s+না|না\\s+না|ইয়ে\\s+মানে|মানে|না)[,\\s]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(rawCleaned)
        if (bnSelfLeadMatch != null) {
            val corrected = bnSelfLeadMatch.groupValues[1].trim()
            if (corrected.isNotBlank() && corrected != rawCleaned &&
                corrected.lowercase() !in abortFragments
            ) {
                parseSingle(corrected, context, nowMs)?.let { return it }
            }
        }
        val bnCorrectionParts = rawCleaned.split(
            Regex("\\s+(?:না\\s+wait|না\\s+আসলে|না\\s+মানে|না\\s+না|না|na\\s+wait|na\\s+na|na)[,:\\s]+", RegexOption.IGNORE_CASE)
        )
        if (bnCorrectionParts.size >= 2) {
            val correctedTail = bnCorrectionParts.last().trim()
            if (correctedTail.lowercase() in abortFragments) {
                return null
            }
            if (correctedTail.isNotBlank() && correctedTail != rawCleaned) {
                parseSingle(correctedTail, context, nowMs)?.let { return it }
            }
        }

        // Iteratively strip leading hesitation/conversational filler prefixes ("আচ্ছা ভাই Uh YouTube" -> "YouTube")
        val cleaned = stripLeadingHesitations(rawCleaned)
        val ascii = normalizeBengaliDigits(cleaned)
        val lower = ascii.lowercase().replace(Regex("\\s+"), " ").trim()
        if (lower.isBlank()) return null

        // Reject pure punctuation/noise/conversational filler utterances so they never trigger a random app
        val alnumCount = lower.count { it.isLetterOrDigit() || it in '\u0980'..'\u09FF' }
        val fillerSet = setOf(
            "uh", "um", "er", "ah", "oh", "hm", "hmm", "hmmm", "uhh", "umm", "ok", "okay", "yes", "no", "maybe", "well",
            "আ", "এ", "ও", "ই", "উ", "উম", "হুম", "হুমম", "আহ", "ওহ", "আচ্ছা", "হ্যাঁ", "হ্যা", "না", "ওকে",
            "ঠিক আছে", "আচ্ছা ঠিক আছে", "হুম হুম", "um uh", "uh um wait", "শোনো", "শোনো তো", "বলো", "থাক", "আরে", "আরে মানে",
            "হা হা হা", "হাহা", "haha", "hahaha", "hehe", "lol", "উহ", "আহাহা",
            "one moment please", "wait a second", "wait a minute", "wait", "খোলো", "খুলে দাও", "ওপেন করো", "চালু করো", "বন্ধ করো না",
            "হ্যাঁ বলো", "কিছু না", "বাদ দাও", "থাক লাগবে না", "forget it", "never mind",
            "শেষেরটা", "অন্যটা", "আরেকটা", "ওটা", "এটা", "মানে", "ইয়ে",
        )
        if (alnumCount < 2 || lower in fillerSet) return null

        // Early informational question & passive-story guard: never launch apps or execute device actions on
        // "What is X?", "X কী?", "How does X work?", or past-tense stories mentioning system nouns.
        val isAllowedInfoQuery = listOf(
            "কয়টা বাজে", "কটা বাজে", "এখন সময়", "সময় কত", "আজ কত তারিখ", "আজকের তারিখ",
            "আজ কি বার", "আজকে কি বার", "আজ কী বার", "what time", "current time", "today's date", "what date",
            "চার্জ কত", "ব্যাটারি কত", "কত হয়", "কোথায়", "রাস্তা",
            "বাংলা তারিখ", "বাংলা কত তারিখ", "বঙ্গাব্দ", "bangla date", "bengali date",
            "পরবর্তী ছুটি", "আগামী ছুটি", "সরকারি ছুটি", "ঈদ কবে", "রমজান কবে", "পহেলা বৈশাখ কবে",
            "next holiday", "upcoming holiday", "eid date",
            "discount", "ডিসকাউন্ট", "ছাড়", "ছাড়", "emi", "ইএমআই", "কিস্তি",
            "বাজেট লিমিট", "budget limit", "মাসিক বাজেট কত",
        ).any { it in lower } && !rawLowerCheck.contains("কোথায় থাকে")
        val isCapabilityQuery = ShuvoCapabilityInventory.isCapabilityQuestion(lower)
        val hasInlineArithmetic = Regex("\\d+\\s*[+\\-*/×÷]\\s*\\d+").containsMatchIn(normalizeBengaliDigits(lower))
        if (!isAllowedInfoQuery && !isCapabilityQuery && !hasInlineArithmetic && isInformationalOrHowToQuestion(rawInput, lower)) {
            return null
        }

        // Guard passive past-tense/observational stories mentioning system words without an imperative verb
        if (isPassiveStoryOrObservation(lower)) {
            return null
        }

        // Block vague context-dependent references immediately when context is empty OR stale (> 5 min old)
        val hasActiveContext = context.isActive(nowMs)
        val vagueContextOnly = setOf(
            "ওটা বন্ধ করো", "ওটা বন্ধ কর", "ওইটা বন্ধ করো", "ওইটা বন্ধ কর", "এটা বন্ধ করো", "এটা বন্ধ কর", "এইটা বন্ধ করো", "এটা অফ করো", "বন্ধ করো ওটা", "close it", "close that",
            "আরও কমাও", "আরো কমাও", "আরও একটু কমাও", "আরো একটু কমাও", "আরও কম করো", "একটু কমাও", "আবার কমাও", "decrease more", "lower it",
            "আরও বাড়াও", "আরো বাড়াও", "আরও একটু বাড়াও", "আরো একটু বাড়াও", "আরও বেশি করো", "একটু বাড়াও", "আবার বাড়াও", "increase more", "louder",
            "আগেরটা চালাও", "আগেরটা প্লে করো", "previous one", "play previous",
            "আবার খোলো", "আবার খুলো", "ওটা আবার খোলো", "ওইটা আবার খোলো", "এটা আবার খোলো", "এইটা আবার খোলো", "আগের অ্যাপ খোলো", "আগেরটা খোলো", "আগেরটা আবার খোলো",
            "open it again", "open again", "reopen it", "reopen", "abar kholo", "ota abar kholo",
            "শেষেরটা", "অন্যটা", "আরেকটা", "তার আগেরটা",
        )
        if (!hasActiveContext && lower in vagueContextOnly) return null

        // 0. Context-aware follow-up commands (#18)
        parseContextFollowUp(cleaned, lower, context, nowMs)?.let { return it }

        // 0b. Honest Capability Discovery ("তুমি কী কী করতে পারো?" / "what can you do")
        if (ShuvoCapabilityInventory.isCapabilityQuestion(lower)) {
            return ParsedOfflineCommand(
                actionType = "CAPABILITY_HELP",
                normalizedIntent = "LIST_CAPABILITIES",
                targetValue = "",
                summaryBn = ShuvoCapabilityInventory.buildUserSummaryBn(),
                summaryEn = "Listing verified Shuvo AI capabilities.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("সক্ষমতা তালিকা তৈরি", "সীমাবদ্ধতাসহ সঠিক তথ্য প্রদান"),
            )
        }

        // 1. Delete / Photo delete / File delete HARD safety guard (HIGH risk)
        if (listOf(
                "ছবি ডিলিট", "ফটো ডিলিট", "delete photo", "ফাইল ডিলিট", "delete file",
                "সব মুছে ফেল", "ডিলিট করো", "মুছে ফেলো", "delete করে", "delete করো",
                "ছবি delete", "ফাইল delete", "সব delete", "delete all", "muche felo", "muche fel",
            ).any { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "DELETE_DATA",
                normalizedIntent = "PROTECTED_DELETE_REQUEST",
                targetValue = cleaned,
                summaryBn = "নিরাপত্তার জন্য কোনো ছবি বা ফাইল ডিলিট করার আগে আপনার স্পষ্ট নিশ্চিতকরণ বাধ্যতামূলক।",
                summaryEn = "Explicit confirmation is required before deleting any photo or file.",
                riskLevel = RiskLevel.HIGH,
                steps = listOf("ঝুঁকি যাচাই: HIGH", "ব্যবহারকারীর নিশ্চিতকরণ", "নিরাপদ নির্দেশনা"),
            )
        }

        // 2. Undo (Feature #30)
        if (listOf("ভুল হয়েছে", "undo", "ফিরিয়ে নাও", "বাতিল করো", "go back last").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "UNDO",
                normalizedIntent = "UNDO_LAST_ACTION",
                targetValue = "",
                summaryBn = "সর্বশেষ কাজটি ফিরিয়ে নেওয়ার প্রস্তুতি নেওয়া হয়েছে।",
                summaryEn = "Prepared to undo your last action.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কমান্ড শোনা হয়েছে", "সর্বশেষ লগ শনাক্ত", "Undo সম্পন্ন")
            )
        }

        // 3. SOS (Feature #54)
        val hasSosWord = Regex("(?i)\\bsos\\b").containsMatchIn(lower)
        if (hasSosWord || listOf("জরুরি সংকেত", "বাঁচাও", "emergency help").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "SOS",
                normalizedIntent = "EMERGENCY_SOS",
                targetValue = "",
                summaryBn = "জরুরি SOS বার্তা ও লোকেশন পাঠানোর প্রস্তুতি নেওয়া হয়েছে।",
                summaryEn = "Prepared emergency SOS alert with location.",
                riskLevel = RiskLevel.HIGH,
                steps = listOf("জরুরি সংকেত শনাক্ত", "লোকেশন সংগ্রহ", "নিরাপত্তা নিশ্চিতকরণ", "বিশ্বস্ত নম্বরে SMS")
            )
        }

        // 4. Money transfer guard vs historical expense log
        val hasMathOperatorWord = listOf("গুণ", "গুন", "যোগ", "বিয়োগ", "বিয়োগ", "ভাগ", "plus", "minus", "times", "divided by", "*", "/", "×", "÷").any { it in lower } ||
            Regex("\\d+\\s*[+\\-*/×÷]\\s*\\d+").containsMatchIn(ascii)
        val isExpenseLogPhrase = !hasMathOperatorWord &&
            listOf("খরচ", "হিসাব", "লিখে রাখো", "expense", "spent").any { it in lower } &&
            listOf("পাঠাও", "পাঠিয়ে দাও", "send money", "transfer", "ক্যাশ আউট").none { it in lower }
        val hasSecretWordAscii = Regex("(?i)\\b(?:otp|pin|cvv|mpin)\\b").containsMatchIn(lower)
        val hasSecretWordBn = Regex(
            "(?:^|[\\s,।:!?\\-])(?:পিন|ওটিপি)(?:এর|টা|টি|কোড|নম্বর|নাম্বার)?(?:$|[\\s,।:!?\\-])"
        ).containsMatchIn(lower)
        if (!isExpenseLogPhrase &&
            (hasSecretWordAscii || hasSecretWordBn ||
                listOf("টাকা পাঠ", "send money", "transfer", "ক্যাশ আউট", "পেমেন্ট", "password", "পাসওয়ার্ড", "পাসওয়ার্ড").any { it in lower }) &&
            listOf("পিন সেট", "সেটিংস").none { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "MONEY_TRANSFER",
                normalizedIntent = "PROTECTED_HIGH_RISK",
                targetValue = cleaned,
                summaryBn = "নিরাপত্তার কারণে টাকা পাঠানো, PIN/OTP বা পাসওয়ার্ড সংক্রান্ত কাজের আগে নিশ্চিতকরণ ও PIN যাচাই বাধ্যতামূলক।",
                summaryEn = "Confirmation and PIN verification required for high-risk security or transfer actions.",
                riskLevel = RiskLevel.HIGH,
                steps = listOf("ঝুঁকি যাচাই: HIGH", "ব্যবহারকারীর নিশ্চিতকরণ", "সিকিউরিটি PIN যাচাই")
            )
        }
        val hasLaunchVerb = hasAnyLaunchVerb(cleaned, lower)
        if (!isExpenseLogPhrase && !hasLaunchVerb &&
            listOf("বিকাশ", "bkash", "নগদ", "nagad").any { it in lower } &&
            Regex("\\d+").containsMatchIn(ascii)
        ) {
            return ParsedOfflineCommand(
                actionType = "MONEY_TRANSFER",
                normalizedIntent = "PROTECTED_MONEY_TRANSFER",
                targetValue = cleaned,
                summaryBn = "নিরাপত্তার কারণে টাকা পাঠানোর আগে নিশ্চিতকরণ ও PIN যাচাই প্রয়োজন।",
                summaryEn = "Confirmation and PIN verification required before any transfer.",
                riskLevel = RiskLevel.HIGH,
                steps = listOf("ঝুঁকি যাচাই: HIGH", "ব্যবহারকারীর নিশ্চিতকরণ", "ভয়েস/সিকিউরিটি PIN যাচাই")
            )
        }

        // 5. Quick expense logging (handles Bengali digits like "৫০০ টাকা খরচ")
        if (isExpenseLogPhrase) {
            val amountMatch = Regex("(\\d+(?:\\.\\d{1,2})?)").find(ascii)
            val amount = amountMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
            if (amount > 0.0) {
                val category = guessExpenseCategory(lower)
                return ParsedOfflineCommand(
                    actionType = "EXPENSE",
                    normalizedIntent = "LOG_EXPENSE",
                    targetValue = if ("বিকাশ" in lower || "bkash" in lower) "bKash"
                    else if ("নগদ" in lower || "nagad" in lower) "Nagad" else "Cash",
                    summaryBn = "৳${amount.toInt()} ($category) খরচের হিসাব যোগ করতে প্রস্তুত।",
                    summaryEn = "Ready to log expense of $amount BDT ($category).",
                    riskLevel = RiskLevel.MEDIUM,
                    steps = listOf("টাকার অংক শনাক্ত: ৳${amount.toInt()}", "খাত নির্ধারণ: $category", "বাজেটে সংরক্ষণ"),
                    amount = amount,
                    category = category,
                    payloadText = cleaned.take(80),
                )
            }
        }

        // 5b. 32-Enhancement Voice Commands (strictly AFTER hard safety guards above)
        EnhancementCommandParser.parse(cleaned, ascii, lower)?.let { return it }

        // 6. Date / Time info queries ("আজ কত তারিখ", "এখন কয়টা বাজে", "what time is it")
        if (listOf(
                "কয়টা বাজে", "কটা বাজে", "এখন সময়", "সময় কত", "আজ কত তারিখ", "আজকের তারিখ",
                "আজ কি বার", "আজকে কি বার", "আজ কী বার", "what time", "current time", "today's date", "what date"
            ).any { it in lower } && listOf("setting", "সেটিং").none { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "DATE_TIME_INFO",
                normalizedIntent = "READ_DATE_TIME",
                targetValue = "",
                summaryBn = "বর্তমান সময় ও তারিখ জানানো হচ্ছে।",
                summaryEn = "Reading current date and time.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("সময়/তারিখ অনুরোধ শনাক্ত", "ডিভাইস ঘড়ি থেকে পড়া"),
            )
        }

        // 6b. Safe Share photo/file (ALWAYS requires confirmation before opening picker/share sheet)
        val hasShareVerb = listOf("শেয়ার", "share").any { it in lower }
        val isScreenshotShare = listOf("screenshot", "স্ক্রিনশট").any { it in lower }
        val hasShareableMedia = listOf(
            "ছবি", "ফটো", "photo", "image", "ফাইল", "file", "ভিডিও", "video"
        ).any { it in lower }
        if (hasShareVerb && hasShareableMedia && !isScreenshotShare) {
            val kind = when {
                listOf("ছবি", "ফটো", "photo", "image").any { it in lower } -> "PHOTO"
                listOf("ভিডিও", "video").any { it in lower } -> "VIDEO"
                else -> "FILE"
            }
            return ParsedOfflineCommand(
                actionType = "SHARE_MEDIA",
                normalizedIntent = "SHARE_$kind",
                targetValue = kind,
                summaryBn = "শেয়ার করার আগে আপনার নিশ্চিতকরণ প্রয়োজন।",
                summaryEn = "Confirmation required before sharing media/files.",
                riskLevel = RiskLevel.MEDIUM,
                steps = listOf("শেয়ার অনুরোধ শনাক্ত ($kind)", "ব্যবহারকারীর নিশ্চিতকরণ", "নিরাপদ ফাইল পিকার খোলা"),
            )
        }

        // 6c. Open Calculator app explicitly
        if (lower in setOf(
                "ক্যালকুলেটর খোলো", "ক্যালকুলেটর ওপেন করো", "ক্যালকুলেটর চালু করো", "ক্যালকুলেটর খুলে দাও",
                "calculator খোলো", "calculator ওপেন করো", "calculator চালু করো", "calculator খুলে দাও",
                "calculator kholo", "calculator open koro", "calculator chalu koro", "open calculator",
                "calculator", "ক্যালকুলেটর", "calc",
            )
        ) {
            return ParsedOfflineCommand(
                actionType = "OPEN_CALCULATOR",
                normalizedIntent = "OPEN_CALCULATOR",
                targetValue = "",
                summaryBn = "ক্যালকুলেটর অ্যাপ খোলা হচ্ছে।",
                summaryEn = "Opening Calculator.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("ক্যালকুলেটর অনুরোধ শনাক্ত", "ক্যালকুলেটর চালু"),
            )
        }

        // 6d. Media search ("music search ...", "play song ...", "গান খুঁজো ...")
        val mediaSearchMatch = Regex("^(?:music search|media search|play song|play music|গান খুঁজো|গান খোঁজো|মিউজিক খুঁজো|গান প্লে করো)\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (mediaSearchMatch != null) {
            val q = mediaSearchMatch.groupValues[1].trim()
            if (q.isNotBlank() && q.length <= 100) {
                return ParsedOfflineCommand(
                    actionType = "MEDIA_SEARCH",
                    normalizedIntent = "MEDIA_SEARCH",
                    targetValue = q,
                    payloadText = q,
                    summaryBn = "মিডিয়া প্লেয়ারে “$q” খোঁজা হচ্ছে।",
                    summaryEn = "Searching media for $q.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("মিডিয়া সার্চ শনাক্ত: $q", "মিডিয়া প্লেয়ার/YouTube সার্চ খোলা"),
                )
            }
        }

        // 6e. Math Calculation & Unit Conversion (#14) — safe deterministic engine
        if (listOf("হিসাব", "কত হয়", "calculate", "গুণ", "গুন", "যোগ", "বিয়োগ", "বিয়োগ", "ভাগ", "plus", "minus", "times", "divided by").any { it in lower } ||
            Regex("\\d+\\s*[+\\-*/×÷]\\s*\\d+").containsMatchIn(ascii) ||
            Regex("^\\s*[0-9.+\\-*/×÷()\\s]+\\s*$").matches(ascii)
        ) {
            UtilityCommandEngine.tryEvaluateMath(cleaned)?.let { math ->
                return ParsedOfflineCommand(
                    actionType = "CALCULATE",
                    normalizedIntent = "EVALUATE_MATH",
                    targetValue = math.formattedResult,
                    payloadText = math.expressionDisplay,
                    summaryBn = "হিসাবের ফল: ${math.answerBn}",
                    summaryEn = math.answerEn,
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("গণিত শনাক্ত: ${math.expressionDisplay}", "নিরাপদ হিসাব সম্পন্ন: ${math.formattedResult}"),
                )
            }
        }
        UtilityCommandEngine.tryConvertUnit(cleaned)?.let { unit ->
            return ParsedOfflineCommand(
                actionType = "UNIT_CONVERT",
                normalizedIntent = "CONVERT_UNIT",
                targetValue = UtilityCommandEngine.formatNumber(unit.value),
                payloadText = unit.summaryBn,
                summaryBn = "রূপান্তরের ফল: ${unit.summaryBn}",
                summaryEn = unit.summaryEn,
                riskLevel = RiskLevel.LOW,
                steps = listOf("একক রূপান্তর শনাক্ত", unit.summaryBn),
            )
        }

        // 7. Global Navigation & System Panel Controls (#2)
        if (lower in setOf("back", "go back", "back koro", "back kor", "pichone jao", "পিছনে", "পিছনে যাও", "ব্যাক", "ব্যাক করো", "ব্যাক কর", "আগের পেজে যাও", "আগের স্ক্রিনে যাও", "আগেরটায় ফিরে যাও", "আগেরটা")) {
            return ParsedOfflineCommand(
                actionType = "GO_BACK",
                normalizedIntent = "GLOBAL_BACK",
                targetValue = "",
                summaryBn = "পিছনে যাচ্ছি।",
                summaryEn = "Going back.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কমান্ড শনাক্ত: Back", "সিস্টেম Back কার্যকর")
            )
        }
        if (lower in setOf("home", "go home", "home e jao", "home jao", "home screen e jao", "হোম", "হোম যাও", "হোম এ যাও", "হোমে যাও", "হোম স্ক্রিন", "হোম স্ক্রিনে যাও", "home screen")) {
            return ParsedOfflineCommand(
                actionType = "GO_HOME",
                normalizedIntent = "GLOBAL_HOME",
                targetValue = "",
                summaryBn = "হোম স্ক্রিনে যাচ্ছি।",
                summaryEn = "Going to home screen.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কমান্ড শনাক্ত: Home", "হোম স্ক্রিন খোলা")
            )
        }
        if (listOf("app switch", "switch app", "recent apps", "recents", "previous app", "next app", "অ্যাপ সুইচ", "অ্যাপ বদলাও", "সাম্প্রতিক অ্যাপ", "রিসেন্ট অ্যাপ", "আগের অ্যাপ", "পরের অ্যাপ").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "SWITCH_APP",
                normalizedIntent = "SWITCH_APP",
                targetValue = "",
                summaryBn = "সাম্প্রতিক অ্যাপ তালিকা (App Switcher) খোলা হচ্ছে।",
                summaryEn = "Opening recent apps switcher.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কমান্ড শনাক্ত: App Switch", "রিসেন্ট অ্যাপ খোলা")
            )
        }
        if (listOf(
                "open notifications", "show notifications", "notification shade", "notification panel",
                "notification dekhao", "notification kholo", "notification প্যানেল", "নোটিফিকেশন খোলো",
                "নোটিফিকেশন দেখাও", "নোটিফিকেশন প্যানেল",
            ).any { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "OPEN_NOTIFICATIONS",
                normalizedIntent = "GLOBAL_NOTIFICATIONS",
                targetValue = "",
                summaryBn = "নোটিফিকেশন প্যানেল খোলার চেষ্টা করা হচ্ছে।",
                summaryEn = "Opening notifications panel.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কমান্ড শনাক্ত: Notifications", "Accessibility global action")
            )
        }
        if (listOf("quick settings", "quick সেটিংস", "কুইক সেটিংস", "কুইক প্যানেল").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "OPEN_QUICK_SETTINGS",
                normalizedIntent = "GLOBAL_QUICK_SETTINGS",
                targetValue = "",
                summaryBn = "কুইক সেটিংস প্যানেল খোলার চেষ্টা করা হচ্ছে।",
                summaryEn = "Opening quick settings.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কমান্ড শনাক্ত: Quick Settings", "Accessibility global action")
            )
        }
        if (listOf("lock screen", "lock phone", "স্ক্রিন লক", "ফোন লক").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "LOCK_SCREEN",
                normalizedIntent = "GLOBAL_LOCK_SCREEN",
                targetValue = "",
                summaryBn = "স্ক্রিন লক করার জন্য প্রস্তুত।",
                summaryEn = "Ready to lock screen.",
                riskLevel = RiskLevel.MEDIUM,
                steps = listOf("কমান্ড শনাক্ত: Lock Screen", "Accessibility লক কার্যকর")
            )
        }
        if (listOf("wake screen", "screen wake", "turn on screen", "স্ক্রিন জাগাও", "স্ক্রিন চালু করো").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "SCREEN_WAKE",
                normalizedIntent = "SCREEN_WAKE_LIMIT",
                targetValue = "",
                summaryBn = "Android-এ সাধারণ অ্যাপ থেকে বন্ধ স্ক্রিন নিজে থেকে জাগানো অনুমোদিত নয় — পাওয়ার বাটন বা ডাবল-ট্যাপ ব্যবহার করুন।",
                summaryEn = "Android forbids third-party apps from waking a locked screen without system privileges.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("Android নিরাপত্তা সীমা যাচাই")
            )
        }
        if (listOf("close app", "exit app", "অ্যাপ বন্ধ", "বন্ধ করো", "অ্যাপ ক্লোজ", "ক্লোজ করো").any { it in lower } &&
            listOf("ফোকাস", "focus", "গান", "music", "সাউন্ড", "sound").none { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "CLOSE_APP",
                normalizedIntent = "CLOSE_APP",
                targetValue = cleaned,
                summaryBn = "বর্তমান অ্যাপ বন্ধ করে হোমে ফিরে যাচ্ছি।",
                summaryEn = "Closing active view and returning home.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কমান্ড শনাক্ত: Close App", "হোমে প্রত্যাবর্তন")
            )
        }

        // 8. Screenshot & Screen Brightness Control (#3)
        if (listOf("screenshot", "screen capture", "স্ক্রিনশট", "স্ক্রিন ক্যাপচার", "স্ক্রিনের ছবি").any { it in lower } &&
            listOf("খোলো", "দেখাও", "open", "show").none { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "TAKE_SCREENSHOT",
                normalizedIntent = "TAKE_SCREENSHOT",
                targetValue = if (listOf("share", "শেয়ার").any { it in lower }) "SHARE" else "SAVE",
                summaryBn = "স্ক্রিনশট নেওয়ার চেষ্টা করা হচ্ছে।",
                summaryEn = "Taking a screenshot.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("স্ক্রিনশট কমান্ড শনাক্ত", "Accessibility স্ক্রিনশট কার্যকর")
            )
        }
        OfflineCommandSubParsers.detectBrightnessCommand(lower)?.let { return it }

        // 9. Smart Reply, SMS Draft & Email Draft (#5, #6, #7)
        OfflineCommandSubParsers.detectSmartReplyOrDraft(cleaned, lower)?.let { return it }

        // 10. Web / YouTube / Maps Search (#12)
        OfflineCommandSubParsers.extractCleanSearch(cleaned, lower)?.let { (channel, query) ->
            val effectiveChannel = if (
                channel == "WEB" &&
                context.isActive(nowMs) &&
                ("youtube" in context.lastOpenedApp.lowercase() || "ইউটিউব" in context.lastOpenedApp.lowercase())
            ) {
                "YOUTUBE"
            } else {
                channel
            }
            return when (effectiveChannel) {
                "MAPS" -> ParsedOfflineCommand(
                    actionType = "MAPS",
                    normalizedIntent = "MAPS_SEARCH",
                    targetValue = query,
                    payloadText = query,
                    summaryBn = "ম্যাপে “$query” খোঁজা হচ্ছে।",
                    summaryEn = "Searching Maps for $query.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("ম্যাপ সার্চ শনাক্ত: $query", "Google Maps খোলা")
                )
                "YOUTUBE" -> ParsedOfflineCommand(
                    actionType = "WEB_SEARCH",
                    normalizedIntent = "YOUTUBE_SEARCH",
                    targetValue = "youtube:$query",
                    payloadText = query,
                    summaryBn = "ইউটিউবে “$query” খোঁজা হচ্ছে।",
                    summaryEn = "Searching YouTube for $query.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("সার্চ বিষয় শনাক্ত: $query", "YouTube সার্চ খোলা")
                )
                else -> ParsedOfflineCommand(
                    actionType = "WEB_SEARCH",
                    normalizedIntent = "WEB_SEARCH",
                    targetValue = query,
                    payloadText = query,
                    summaryBn = "“$query” সার্চ করা হচ্ছে।",
                    summaryEn = "Searching for $query.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("সার্চ বিষয় শনাক্ত: $query", "ব্রাউজার সার্চ খোলা")
                )
            }
        }

        // 11. Focus / DND Mode (Feature #31)
        if (listOf("ফোকাস মোড", "focus mode", "বিরক্ত করো না", "do not disturb", "সাইলেন্ট মোড", "silent mode").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "FOCUS_MODE",
                normalizedIntent = "TOGGLE_FOCUS_MODE",
                targetValue = if (listOf("বন্ধ", "off", "disable").any { it in lower }) "OFF" else "ON",
                summaryBn = "ফোকাস মোড (DND) পরিবর্তন করতে প্রস্তুত।",
                summaryEn = "Ready to toggle Focus / Do Not Disturb mode.",
                riskLevel = RiskLevel.MEDIUM,
                steps = listOf("কমান্ড বিশ্লেষণ", "DND অবস্থা যাচাই", "ফোকাস মোড প্রয়োগ")
            )
        }

        // 12. Specific Settings shortcuts (20 targets) (#11)
        OfflineCommandSubParsers.detectSpecificSettings(lower)?.let { (key, labelBn) ->
            return ParsedOfflineCommand(
                actionType = "OPEN_SETTINGS",
                normalizedIntent = "OPEN_SETTINGS_$key",
                targetValue = key,
                summaryBn = "$labelBn খোলা হচ্ছে।",
                summaryEn = "Opening ${key.lowercase()} settings.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("সেটিংস অনুরোধ শনাক্ত: $labelBn", "Settings খোলা")
            )
        }

        // 13. Full Media & Volume Controls (#8)
        OfflineCommandSubParsers.detectMediaControl(lower, ascii)?.let { (action, msg) ->
            return ParsedOfflineCommand(
                actionType = "MEDIA_CONTROL",
                normalizedIntent = "MEDIA_${action.substringBefore(':')}",
                targetValue = action,
                summaryBn = msg,
                summaryEn = "Media action: $action.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("মিডিয়া কমান্ড শনাক্ত", msg)
            )
        }

        // 14. Camera modes (#9), Gallery (#10), Files (#15)
        OfflineCommandSubParsers.detectCameraCommand(lower)?.let { return it }
        OfflineCommandSubParsers.detectGalleryCommand(lower)?.let { return it }
        OfflineCommandSubParsers.detectFilesCommand(lower)?.let { return it }

        // 15. Timer, Stopwatch, Alarm, Calendar (#14)
        if (listOf("টাইমার", "timer").any { it in lower }) {
            val extracted = UtilityCommandEngine.tryExtractTimerSeconds(ascii)
            val secs = extracted?.first ?: 60
            val label = extracted?.second ?: "১ মিনিট"
            return ParsedOfflineCommand(
                actionType = "TIMER",
                normalizedIntent = "SET_TIMER",
                targetValue = secs.toString(),
                payloadText = label,
                summaryBn = "$label-এর টাইমার সেট করতে ক্লক অ্যাপ খোলা হচ্ছে।",
                summaryEn = "Setting timer for $secs seconds.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("টাইমার সময় শনাক্ত: $label", "ক্লক অ্যাপ খোলা")
            )
        }
        if (listOf("stopwatch", "স্টপওয়াচ", "স্টপ ওয়াচ").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "STOPWATCH",
                normalizedIntent = "OPEN_STOPWATCH",
                targetValue = "",
                summaryBn = "স্টপওয়াচ ব্যবহার করতে ক্লক অ্যাপ খোলা হচ্ছে।",
                summaryEn = "Opening Clock app for stopwatch.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("স্টপওয়াচ অনুরোধ শনাক্ত", "ক্লক অ্যাপ খোলা")
            )
        }
        if (listOf("অ্যালার্ম", "alarm").any { it in lower }) {
            val tokens = lower.split(Regex("[\\s,।:!?-]+")).toSet()
            val hasImperativeAlarmVerb = listOf("সেট", "দাও", "দিও", "লাগাও", "চালু", "খোলো", "রাখো", "set", "create", "add", "turn on", "open").any {
                if (it.contains(' ')) it in lower else it in tokens
            } || "দে" in tokens || "দাও" in tokens || "সেট" in lower
            val looksLikeAlarmStory = listOf("বাজেনি", "বেজেছিল", "ঘুম থেকে", "দেরি হয়ে", "হয়েছিল", "হয়ে গেছে").any { it in lower }
            if (looksLikeAlarmStory && !hasImperativeAlarmVerb) return null
            val target = extractTime24h(lower)
            return ParsedOfflineCommand(
                actionType = "ALARM",
                normalizedIntent = "SET_ALARM",
                targetValue = target,
                summaryBn = "$target সময়ে অ্যালার্ম সেট করতে প্রস্তুত।",
                summaryEn = "Ready to set alarm for $target.",
                riskLevel = RiskLevel.MEDIUM,
                steps = listOf("সময় শনাক্ত: $target", "Alarm ক্লক খোলা")
            )
        }
        if (listOf("ক্যালেন্ডার খোলো", "open calendar", "calendar খোলো", "ক্যালেন্ডার").any { it == lower || it in lower } &&
            listOf("ইভেন্ট", "event", "মিটিং").none { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "OPEN_CALENDAR",
                normalizedIntent = "OPEN_CALENDAR",
                targetValue = "",
                summaryBn = "ক্যালেন্ডার অ্যাপ খোলা হচ্ছে।",
                summaryEn = "Opening calendar.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("ক্যালেন্ডার অনুরোধ", "ক্যালেন্ডার খোলা")
            )
        }

        // 16. Battery Saver (Feature #15)
        if (listOf("ব্যাটারি", "battery", "চার্জ কত", "power saver").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "BATTERY_SAVER",
                normalizedIntent = "BATTERY_STATUS_OR_SAVER",
                targetValue = "",
                summaryBn = "ব্যাটারির বর্তমান অবস্থা ও সেভার মোড পরীক্ষা করা হচ্ছে।",
                summaryEn = "Checking battery level and saver settings.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("ব্যাটারি টেলিমেট্রি পড়া", "সেভিং পরামর্শ তৈরি")
            )
        }

        // 17. Play Store updates (Feature #34)
        if (listOf("আপডেট", "update apps").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "PLAY_STORE_UPDATE",
                normalizedIntent = "OPEN_APP_UPDATES",
                targetValue = "",
                summaryBn = "Play Store অ্যাপ আপডেট পেজ খোলা হচ্ছে।",
                summaryEn = "Opening Play Store updates.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("অ্যাপ আপডেট অনুরোধ", "Play Store খোলা")
            )
        }

        // 18. Call / Dialer / Recent Calls / Contact Search (#4)
        parseCallOrContactCommand(cleaned, ascii, lower)?.let { return it }

        // 19. Maps / Navigation (Feature #43) — require route/navigation intent so traffic chatter never opens Maps
        val hasTrafficStory = listOf("জ্যাম", "ছিল", "হচ্ছে", "খারাপ", "ভাঙা").any { it in lower } &&
            listOf("দেখাও", "খোলো", "ম্যাপ", "navigate", "route", "direction", "যাব", "যাবো", "যাওয়ার").none { it in lower }
        val isRouteRequest = !hasTrafficStory && listOf("রাস্তা", "কোথায়", "navigate to", "route to", "যাওয়ার রাস্তা", "দিকনির্দেশনা", "direction").any { it in lower }
        if (isRouteRequest) {
            return ParsedOfflineCommand(
                actionType = "MAPS",
                normalizedIntent = "OPEN_NAVIGATION",
                targetValue = cleaned,
                summaryBn = "ম্যাপে রুট দেখানোর জন্য প্রস্তুত।",
                summaryEn = "Opening map navigation.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("গন্তব্য শনাক্ত", "Maps খোলা")
            )
        }

        // 20. Universal App Launch Extraction (Bangla / English / Banglish / mixed)
        val extractedApp = extractAppTarget(cleaned)
        if (extractedApp != null) {
            val isGeneric = AppLauncherResolver.isGenericAppPlaceholder(extractedApp)
            return ParsedOfflineCommand(
                actionType = "OPEN_APP",
                normalizedIntent = "OPEN_APP",
                targetValue = if (isGeneric) "" else extractedApp,
                payloadText = if (isGeneric) "" else extractedApp,
                summaryBn = if (isGeneric) "কোন অ্যাপটি খুলতে চান? নামটি বলুন।" else "$extractedApp খোঁজা হচ্ছে ও চালু করার চেষ্টা করা হচ্ছে।",
                summaryEn = if (isGeneric) "Which app would you like to open?" else "Resolving and opening $extractedApp.",
                riskLevel = RiskLevel.LOW,
                steps = if (isGeneric) listOf("অ্যাপের নাম প্রয়োজন") else listOf("অ্যাপ নাম শনাক্ত: $extractedApp", "ইনস্টলড অ্যাপ খোঁজা", "অ্যাপ চালু করা")
            )
        }

        // 21. Bare well-known app/system name fallback (dedupes STT stutters like "YouTube YouTube")
        val dedupedBare = cleaned.split(Regex("\\s+")).fold(mutableListOf<String>()) { acc, tok ->
            if (acc.isEmpty() || !acc.last().equals(tok, ignoreCase = true)) acc.add(tok)
            acc
        }.joinToString(" ")
        val bareClean = AppLauncherResolver.stripBanglaPostpositions(dedupedBare)
        if (bareClean.lowercase() !in nonAppWords && bareClean.split(" ").size <= 2) {
            val resolvedTerms = AppLauncherResolver.buildCandidateTerms(bareClean)
            val knownSystemOrCommon = setOf(
                "youtube", "camera", "gallery", "photos", "browser", "chrome", "settings",
                "phone", "dialer", "messages", "messaging", "contacts", "music", "spotify",
                "maps", "whatsapp", "facebook", "messenger", "instagram", "telegram", "imo",
                "tiktok", "bkash", "nagad", "rocket", "gmail", "calculator", "calendar",
                "clock", "files", "play store", "netflix", "daraz", "foodpanda", "uber", "pathao",
                "drive", "zoom", "capcut"
            )
            if (resolvedTerms.any { it in knownSystemOrCommon }) {
                return ParsedOfflineCommand(
                    actionType = "OPEN_APP",
                    normalizedIntent = "OPEN_APP",
                    targetValue = bareClean,
                    payloadText = bareClean,
                    summaryBn = "$bareClean চালু করা হচ্ছে।",
                    summaryEn = "Opening $bareClean.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("অ্যাপ নাম শনাক্ত: $bareClean", "ইনস্টলড অ্যাপ খোঁজা", "অ্যাপ চালু করা")
                )
            }
        }

        return null
    }

    private fun stripLeadingHesitations(raw: String): String {
        val prefixRegex = Regex(
            "^(?:এক\\s+মিনিট\\s+দাঁড়াও|এক\\s+মিনিট\\s+দাঁড়াও|এক\\s+সেকেন্ড\\s+দাঁড়াও|এক\\s+মিনিট|এক\\s+সেকেন্ড|একটু\\s+দাঁড়াও|একটু\\s+দাঁড়াও|দাঁড়াও\\s+তো|দাঁড়াও|ওই\\s+যে|এই\\s+যে|ঠিক\\s+আছে\\s+এখন|ঠিক\\s+আছে|আচ্ছা\\s+ভাই|আচ্ছা\\s+একটু|ইয়ে\\s+মানে|দয়া\\s+করে|হ্যালো|হাই|প্লিজ|একটু|ভাই|দোস্ত|বস|আরে(?!\\s+না\\b)|আচ্ছা|ওকে|হুমম|হুম|উমম|উম|আহ|ওহ|উহ|শোনো|শুনো|বলো|ইয়ে|মানে|এখন|ওয়েট|wait\\s+a\\s+minute|one\\s+minute|one\\s+second|hold\\s+on|wait\\s+a\\s+sec|wait\\s+a\\s+second|uh\\s+huh|hello|hi|hey|please|kindly|bhai|bro|ok|okay|uhh|umm|uh|um|er|ah|oh|hmm|hm)[,\\s:!।….\\-]+",
            RegexOption.IGNORE_CASE,
        )
        var current = raw.trim()
        repeat(6) {
            val next = current.replaceFirst(prefixRegex, "").trim()
            if (next.isBlank() || next == current) return current
            current = next
        }
        return current
    }

    private fun isInformationalOrHowToQuestion(rawInput: String, lower: String): Boolean {
        val hasQuestionMark = rawInput.contains('?')
        val explicitHowToOrExplain = listOf(
            "কীভাবে", "কিভাবে", "কাকে বলে", "কেন ব্যবহার", "কেন বাজে", "কেন নিব", "কোথায় থাকে",
            "সম্পর্কে বলো", "সম্পর্কে কিছু বলো", "সম্পর্কে", "ব্যাখ্যা করো",
            "কি কাজ করে", "কি ফ্রি", "কি ঠিক", "কি নষ্ট", "কি অবস্থা",
            "what is ", "what's ", "how does ", "how do i ", "how can i ", "how to ",
            "why is ", "can you explain", "tell me about ", "explain ",
        ).any { it in lower }
        if (explicitHowToOrExplain) return true
        // Bangla definition questions ("ক্যামেরা কী", "Camera কি", "স্ক্রিনশট কি?", "YouTube কী")
        if (lower.endsWith(" কী") || lower == "কী" || lower.endsWith(" কি")) return true
        if (hasQuestionMark && listOf("কী", "কি", "কেন", "কোথায়", "কখন").any { lower.contains(" $it ") || lower.endsWith(" $it") }) return true
        return false
    }

    private fun isPassiveStoryOrObservation(lower: String): Boolean {
        val bnImperatives = listOf(
            "খোলো", "খুলো", "খুলে", "ওপেন", "চালু", "চালাও", "যাও", "নাও", "নেও", "দাও", "দিও",
            "সেট", "লাগাও", "বাড়াও", "কমাও", "বন্ধ করো", "মিউট", "লিখো", "পাঠাও", "ডিলিট", "মুছে",
            "সার্চ", "খুঁজো", "খোঁজো", "দেখাও", "শেয়ার",
        )
        if (bnImperatives.any { it in lower }) return false
        val enImperativeRegex = Regex(
            "(?i)\\b(?:open|launch|start|go\\s+to|take|set|turn\\s+on|turn\\s+off|mute|increase|decrease|search|find|play|pause|stop|send|draft|delete|share|call)\\b"
        )
        if (enImperativeRegex.containsMatchIn(lower)) return false
        return listOf(
            "তুলেছিলাম", "তুলেছি", "করেছিলাম", "করেছি", "দেখেছিলাম", "দেখেছি", "পড়েছিলাম", "পড়েছি",
            "পাঠিয়েছে", "ভুলে গিয়েছিলাম", "শেষ হয়ে গিয়েছিল", "জমে গেছে", "ভরে গেছে", "কিনেছি",
            "মনে হচ্ছে", "খুঁজে পাচ্ছি না", "ভালো ছবি তোলে", "ঘুমিয়ে", "ক্লান্ত", "ঘুমাবো",
            "বাজেনি", "বেজেছিল", "দেরি হয়ে", "দেরি হয়ে",
        ).any { it in lower }
    }

    private fun parseContextFollowUp(
        cleaned: String,
        lower: String,
        context: VoiceContextSnapshot,
        nowMs: Long = System.currentTimeMillis(),
    ): ParsedOfflineCommand? {
        if (!context.isActive(nowMs)) return null
        // Follow-up draft controls ("send করো", "edit করো", "cancel করো")
        if (context.lastDraftBody.isNotBlank()) {
            if (listOf("send করো", "পাঠাও", "send it", "সেন্ড করো").any { lower == it || lower.startsWith("$it ") }) {
                return ParsedOfflineCommand(
                    actionType = if (context.lastDraftKind == "EMAIL") "EMAIL" else "SMS",
                    normalizedIntent = "CONFIRM_SEND_DRAFT",
                    targetValue = context.lastDraftRecipient,
                    payloadText = context.lastDraftBody,
                    summaryBn = "খসড়াটি পাঠানোর আগে আপনার নিশ্চিতকরণ প্রয়োজন।",
                    summaryEn = "Confirm before sending draft.",
                    riskLevel = RiskLevel.MEDIUM,
                    steps = listOf("সর্বশেষ খসড়া শনাক্ত", "পাঠানোর আগে Confirmation"),
                )
            }
        }

        // Context-aware search ("এখানে গান খুঁজো", "search here for ...", "এখানে ... সার্চ করো")
        val hereMatch = Regex("^(?:এখানে|ekhane|here)\\s+(.+?)\\s+(?:খোঁজো|খুঁজো|খুঁজে দাও|সার্চ করো|সার্চ|search koro|search)$", RegexOption.IGNORE_CASE).find(cleaned)
            ?: Regex("^(?:search here for|search here)\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (hereMatch != null) {
            val q = hereMatch.groupValues[1].trim()
            val lastApp = context.lastOpenedApp.lowercase()
            return when {
                "youtube" in lastApp || "ইউটিউব" in lastApp -> ParsedOfflineCommand(
                    actionType = "WEB_SEARCH",
                    normalizedIntent = "CONTEXT_YOUTUBE_SEARCH",
                    targetValue = "youtube:$q",
                    payloadText = q,
                    summaryBn = "আগের প্রসঙ্গ (YouTube) ধরে “$q” খোঁজা হচ্ছে।",
                    summaryEn = "Searching YouTube for $q.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("প্রসঙ্গ শনাক্ত: YouTube", "সার্চ বিষয়: $q", "YouTube খোলা")
                )
                "map" in lastApp || "ম্যাপ" in lastApp -> ParsedOfflineCommand(
                    actionType = "MAPS",
                    normalizedIntent = "CONTEXT_MAPS_SEARCH",
                    targetValue = q,
                    payloadText = q,
                    summaryBn = "আগের প্রসঙ্গ (Maps) ধরে “$q” খোঁজা হচ্ছে।",
                    summaryEn = "Searching Maps for $q.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("প্রসঙ্গ শনাক্ত: Maps", "গন্তব্য: $q", "Maps খোলা")
                )
                else -> ParsedOfflineCommand(
                    actionType = "WEB_SEARCH",
                    normalizedIntent = "CONTEXT_WEB_SEARCH",
                    targetValue = q,
                    payloadText = q,
                    summaryBn = "“$q” ওয়েব সার্চ করা হচ্ছে।",
                    summaryEn = "Searching web for $q.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("সার্চ বিষয়: $q", "সার্চ খোলা")
                )
            }
        }
        // Context-aware follow-up controls — require active prior context (never guess blindly when empty!)
        val hasActiveContext = context.lastOpenedApp.isNotBlank() || context.lastActionType.isNotBlank()
        if (lower in setOf(
                "আবার খোলো", "আবার খুলো", "ওটা আবার খোলো", "ওইটা আবার খোলো", "এটা আবার খোলো", "এইটা আবার খোলো",
                "আগের অ্যাপ খোলো", "আগেরটা খোলো", "আগেরটা আবার খোলো",
                "open it again", "open again", "reopen it", "reopen", "abar kholo", "ota abar kholo",
            )
        ) {
            if (context.lastOpenedApp.isBlank()) return null
            return ParsedOfflineCommand(
                actionType = "OPEN_APP",
                normalizedIntent = "CONTEXT_REOPEN_APP",
                targetValue = context.lastOpenedApp,
                payloadText = context.lastOpenedApp,
                summaryBn = "আগের প্রসঙ্গ (${context.lastOpenedApp}) আবার চালু করা হচ্ছে।",
                summaryEn = "Reopening ${context.lastOpenedApp} from recent context.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("প্রসঙ্গ শনাক্ত: ${context.lastOpenedApp}", "অ্যাপ পুনরায় চালু"),
            )
        }
        if (lower in setOf(
                "ওটা বন্ধ করো", "ওটা বন্ধ কর", "ওইটা বন্ধ করো", "ওইটা বন্ধ কর", "এটা বন্ধ করো", "এটা বন্ধ কর",
                "এইটা বন্ধ করো", "এটা অফ করো", "বন্ধ করো ওটা", "close it", "close that",
            )
        ) {
            if (!hasActiveContext) return null
            return ParsedOfflineCommand(
                actionType = "CLOSE_APP",
                normalizedIntent = "CONTEXT_CLOSE_APP",
                targetValue = context.lastOpenedApp,
                summaryBn = "আগের প্রসঙ্গ (${context.lastOpenedApp.ifBlank { "অ্যাপ" }}) বন্ধ করে হোমে ফিরে যাচ্ছি।",
                summaryEn = "Closing active app from context.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("প্রসঙ্গ শনাক্ত", "হোমে প্রত্যাবর্তন"),
            )
        }
        if (lower in setOf(
                "আরও কমাও", "আরো কমাও", "আরও একটু কমাও", "আরো একটু কমাও", "আরও কম করো", "একটু কমাও", "আবার কমাও",
                "decrease more", "lower it",
            )
        ) {
            if (!hasActiveContext) return null
            return ParsedOfflineCommand(
                actionType = "MEDIA_CONTROL",
                normalizedIntent = "CONTEXT_VOLUME_DOWN",
                targetValue = "VOLUME_DOWN",
                summaryBn = "ভলিউম আরও কমানো হচ্ছে।",
                summaryEn = "Lowering volume further.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("প্রসঙ্গ শনাক্ত", "ভলিউম কমানো"),
            )
        }
        if (lower in setOf(
                "আরও বাড়াও", "আরো বাড়াও", "আরও একটু বাড়াও", "আরো একটু বাড়াও", "আরও বেশি করো", "একটু বাড়াও", "আবার বাড়াও",
                "increase more", "louder",
            )
        ) {
            if (!hasActiveContext) return null
            return ParsedOfflineCommand(
                actionType = "MEDIA_CONTROL",
                normalizedIntent = "CONTEXT_VOLUME_UP",
                targetValue = "VOLUME_UP",
                summaryBn = "ভলিউম আরও বাড়ানো হচ্ছে।",
                summaryEn = "Raising volume further.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("প্রসঙ্গ শনাক্ত", "ভলিউম বাড়ানো"),
            )
        }
        if (lower in setOf("আগেরটা চালাও", "আগেরটা প্লে করো", "previous one", "play previous")) {
            if (!hasActiveContext) return null
            return ParsedOfflineCommand(
                actionType = "MEDIA_CONTROL",
                normalizedIntent = "CONTEXT_PREVIOUS_MEDIA",
                targetValue = "PREVIOUS",
                summaryBn = "আগের ট্র্যাক/মিডিয়া চালানোর সিগন্যাল পাঠানো হচ্ছে।",
                summaryEn = "Playing previous media.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("প্রসঙ্গ শনাক্ত", "পূর্ববর্তী মিডিয়া"),
            )
        }
        return null
    }

    private fun parseCallOrContactCommand(
        cleaned: String,
        ascii: String,
        lower: String,
    ): ParsedOfflineCommand? {
        if (listOf("recent call", "call log", "call history", "সাম্প্রতিক কল", "কল লগ", "কল হিস্ট্রি", "রিসেন্ট কল").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "CALL_LOG",
                normalizedIntent = "OPEN_RECENT_CALLS",
                targetValue = "",
                summaryBn = "সাম্প্রতিক কল তালিকা (Call Log) খোলার চেষ্টা করা হচ্ছে।",
                summaryEn = "Opening recent calls.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কল হিস্ট্রি অনুরোধ", "ডায়ালার/কল লগ খোলা")
            )
        }
        if (listOf("answer call", "receive call", "reject call", "কল ধরো", "কল রিসিভ", "কল কাটো", "কল রিজেক্ট", "last caller", "শেষ কলকারী").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "CALL_RESTRICTED_INFO",
                normalizedIntent = "CALL_POLICY_LIMIT",
                targetValue = cleaned,
                summaryBn = "Android নিরাপত্তা ও Google Play নীতির কারণে ডিফল্ট ডায়ালার ছাড়া ইনকামিং কল নিজে থেকে রিসিভ/রিজেক্ট বা শেষ কলকারীর নম্বর পড়া অনুমোদিত নয়। ডায়ালার খুলে দিচ্ছি।",
                summaryEn = "Default dialer permission is required to read last caller or answer/reject calls.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("নিরাপত্তা নীতি যাচাই", "ডায়ালার খোলা")
            )
        }
        if (listOf("dialer", "ডায়ালার").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "CALL",
                normalizedIntent = "OPEN_DIALER",
                targetValue = "",
                summaryBn = "ফোন ডায়ালার খোলা হচ্ছে।",
                summaryEn = "Opening phone dialer.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("ডায়ালার অনুরোধ", "ডায়ালার খোলা")
            )
        }
        if (listOf("contact search", "find contact", "search contact", "কন্টাক্ট খুঁজো", "নম্বর খুঁজো", "কনট্যাক্ট সার্চ").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "OPEN_CONTACTS",
                normalizedIntent = "SEARCH_CONTACTS",
                targetValue = cleaned,
                summaryBn = "কন্টাক্টস অ্যাপ খোলা হচ্ছে।",
                summaryEn = "Opening contacts.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("কন্টাক্ট সার্চ অনুরোধ", "কন্টাক্টস খোলা")
            )
        }
        if (listOf("কল করো", "কল দাও", "কল দে", "কল দিন", "ফোন দাও", "ফোন করো", "কল দিয়ে", "কল দিয়ে", "call দিয়ে", "call দিয়ে", "call ").any { it in lower }) {
            // Reject ambiguous pronoun calls ("ওই যে লোকটাকে কল দিতে বলেছিলাম তাকে কল দাও") so wrong person is never dialed
            if (ContactResolver.isAmbiguousPronoun(cleaned)) return null
            val phoneMatch = Regex("[+0-9][0-9\\-\\s]{5,15}").find(ascii)?.value?.trim().orEmpty()
            val nameExtract = Regex("^(.+?)(?:কে|রে)\\s+(?:কল|ফোন)\\s+(?:দাও|করো|দিন|দে|দিয়ে|দিয়ে)", RegexOption.IGNORE_CASE)
                .find(cleaned)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val enNameExtract = Regex("^call\\s+(.+)$", RegexOption.IGNORE_CASE)
                .find(cleaned)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val resolvedName = nameExtract.ifBlank { enNameExtract }
            if (phoneMatch.isBlank() && resolvedName.isNotBlank() && ContactResolver.isAmbiguousPronoun(resolvedName)) {
                return null
            }
            val wantsLiveSpeech = listOf("কথাটা বল", "বলে দাও", "বলে দে", "say that", "speak during").any { it in lower }
            return ParsedOfflineCommand(
                actionType = "CALL",
                normalizedIntent = "DIAL_PHONE",
                targetValue = phoneMatch.ifBlank { resolvedName.ifBlank { cleaned } },
                payloadText = resolvedName,
                summaryBn = when {
                    wantsLiveSpeech -> "Android নিরাপত্তা নীতির কারণে অন্য একটি চলমান কলে স্বয়ংক্রিয়ভাবে কথা বলা অনুমোদিত নয়। ডায়ালার প্রস্তুত করছি — অনুমোদনের পর আপনি নিজে কথা বলবেন।"
                    phoneMatch.isNotBlank() -> "$phoneMatch নম্বরে ডায়ালার প্রস্তুত করা হয়েছে।"
                    resolvedName.isNotBlank() -> "$resolvedName-এর জন্য ফোন ডায়ালার প্রস্তুত করা হয়েছে।"
                    else -> "ফোন ডায়ালার প্রস্তুত করা হয়েছে।"
                },
                summaryEn = "Phone dialer ready.",
                riskLevel = RiskLevel.MEDIUM,
                steps = listOf("কল অনুরোধ শনাক্ত", "নম্বর/নাম প্রস্তুত", "অনুমোদনের পর ডায়ালার খোলা")
            )
        }
        return null
    }

    private fun hasAnyLaunchVerb(cleaned: String, lower: String): Boolean {
        if (leadingLaunchVerbs.any { lower.startsWith(it) }) return true
        if (trailingLaunchVerbs.any { lower.endsWith(it) }) return true
        if (listOf("open ", "launch ", "go to ", "খোলো", "খুলে দাও", "ওপেন", "চালু", "যাও").any { it in lower }) {
            return cleaned.split(" ").size <= 5
        }
        return false
    }

    fun extractAppTarget(cleaned: String): String? {
        val norm = cleaned
            .replace(Regex("\\s+"), " ")
            .trim()
            .replace(Regex("^(?:হ্যালো|হাই|দয়া করে|প্লিজ|একটু|আরে|আচ্ছা|ওকে|hello|hi|hey|please|kindly|ok|okay)[,\\s:!।-]+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(?:প্লিজ|তো|একটু|না|ভাই|প্লিস|please|kindly|now|pls|bhai)$", RegexOption.IGNORE_CASE), "")
            .trim()
        val lower = norm.lowercase()

        for (verb in leadingLaunchVerbs) {
            if (lower.startsWith(verb)) {
                val target = norm.drop(verb.length)
                    .trim()
                    .trimStart(',', ':', '-', '।')
                    .let { cleanExtractedAppPhrase(it) }
                if (target.isNotBlank() && target.lowercase() !in nonAppWords && target.length <= 45) {
                    return target
                }
            }
        }

        for (verb in trailingLaunchVerbs) {
            if (lower.endsWith(verb)) {
                val target = norm.dropLast(verb.length)
                    .trim()
                    .trimEnd(',', ':', '-', '।')
                    .let { cleanExtractedAppPhrase(it) }
                if (target.isNotBlank() && target.lowercase() !in nonAppWords && target.length <= 45) {
                    return target
                }
            }
        }

        val switchMatch = Regex("^(?:switch to|সুইচ করো)\\s+(.+)$", RegexOption.IGNORE_CASE).find(norm)
        if (switchMatch != null) {
            val target = cleanExtractedAppPhrase(switchMatch.groupValues[1].trim())
            if (target.isNotBlank() && target.length <= 45) return target
        }
        return null
    }

    private fun cleanExtractedAppPhrase(raw: String): String {
        val trimmed = raw.trim()
        if (AppLauncherResolver.isGenericAppPlaceholder(trimmed)) return trimmed
        // Collapse repeated consecutive words from STT stutters ("YouTube YouTube" -> "YouTube")
        val deduped = trimmed.split(Regex("\\s+")).fold(mutableListOf<String>()) { acc, tok ->
            if (acc.isEmpty() || !acc.last().equals(tok, ignoreCase = true)) acc.add(tok)
            acc
        }.joinToString(" ")
        return AppLauncherResolver.stripBanglaAndBanglishAffixes(deduped).ifBlank { deduped }
    }

    private fun extractTime24h(lowerAscii: String): String {
        val colonMatch = Regex("(\\d{1,2})[:.](\\d{2})").find(lowerAscii)
        if (colonMatch != null) {
            var h = colonMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 7
            val m = colonMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            if (listOf("রাত", "সন্ধ্যা", "বিকেল", "দুপুর", "pm").any { it in lowerAscii } && h in 1..11) {
                h += 12
            }
            return "%02d:%02d".format(h, m)
        }
        val hourMatch = Regex("(\\d{1,2})\\s*(?:টা|am|pm)").find(lowerAscii)
        if (hourMatch != null) {
            var h = hourMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 7
            if (listOf("রাত", "সন্ধ্যা", "বিকেল", "pm").any { it in lowerAscii } && h in 1..11) {
                h += 12
            }
            return "%02d:00".format(h)
        }
        return "07:00"
    }

    /**
     * Completes a 2-turn SMS dictation flow when the prior turn requested an SMS recipient
     * without a message body (e.g., Turn 1: "রহিমকে একটা SMS দাও", Turn 2: "আমি আজ যেতে পারব না").
     * Strictly refuses abort words or OTP/PIN/secret text.
     */
    fun parsePendingSmsBody(
        rawInput: String,
        context: VoiceContextSnapshot,
        nowMs: Long = System.currentTimeMillis(),
    ): ParsedOfflineCommand? {
        if (!context.isActive(nowMs) || context.pendingSmsRecipient.isBlank()) return null
        val cleaned = stripWakeWord(rawInput).replace(Regex("\\s+"), " ").trim()
        if (cleaned.length < 2) return null
        val lower = normalizeBengaliDigits(cleaned).lowercase()
        val cancelWords = setOf("বাতিল", "বাদ দাও", "না", "থাক", "cancel", "stop", "forget it", "never mind")
        if (lower in cancelWords) return null
        if (Regex("(?i)\\b(?:otp|pin|cvv|mpin|password)\\b").containsMatchIn(lower) ||
            lower.contains("পিন") || lower.contains("ওটিপি") || lower.contains("পাসওয়ার্ড")
        ) {
            return ParsedOfflineCommand(
                actionType = "MONEY_TRANSFER",
                normalizedIntent = "BLOCKED_SENSITIVE_SMS",
                targetValue = cleaned,
                summaryBn = ShuvoResponseProtocol.formatSecurityBlocked("OTP, PIN বা পাসওয়ার্ড কোনো মেসেজে যুক্ত করা নিরাপদ নয়।"),
                summaryEn = "Blocked sensitive OTP/PIN content from SMS draft.",
                riskLevel = RiskLevel.HIGH,
                steps = listOf("নিরাপত্তা যাচাই: HIGH", "সংবেদনশীল তথ্য ব্লক"),
            )
        }
        val recipient = context.pendingSmsRecipient.trim()
        return ParsedOfflineCommand(
            actionType = "SMS",
            normalizedIntent = "DRAFT_SMS_TURN2",
            targetValue = recipient,
            payloadText = cleaned,
            summaryBn = "$recipient-এর জন্য মেসেজ খসড়া প্রস্তুত: “$cleaned” — অনুমোদন ছাড়া পাঠানো হবে না।",
            summaryEn = "SMS draft prepared for $recipient for review before sending.",
            riskLevel = RiskLevel.MEDIUM,
            steps = listOf("প্রাপক: $recipient", "বার্তা যুক্ত হয়েছে", "Preview → Edit → Confirm"),
        )
    }

    private fun guessExpenseCategory(lower: String): String = when {
        listOf("খাবার", "নাস্তা", "লাঞ্চ", "ডিনার", "চা", "food", "lunch", "dinner").any { it in lower } -> "Food"
        listOf("বিল", "বিদ্যুৎ", "গ্যাস", "ইন্টারনেট", "ওয়াইফাই", "bill", "wifi", "recharge", "রিচার্জ").any { it in lower } -> "Bills"
        listOf("ভাড়া", "রিকশা", "বাস", "উবার", "পাঠাও", "যাতায়াত", "bus", "uber", "transport").any { it in lower } -> "Transport"
        listOf("ওষুধ", "ডাক্তার", "হাসপাতাল", "medicine", "doctor", "health").any { it in lower } -> "Health"
        listOf("কেনাকাটা", "বাজার", "শপিং", "shopping", "bazar").any { it in lower } -> "Shopping"
        else -> "General"
    }
}
