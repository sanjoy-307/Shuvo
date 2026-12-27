package com.example.core

/**
 * Deterministic Bangla / Banglish / English / Regional command parser for Shuvo AI's
 * 32 enhancements. Always invoked AFTER hard security guards (delete/money/OTP/bypass/SOS)
 * so no enhancement intent can ever override safety policies.
 */
object EnhancementCommandParser {

    fun parse(cleaned: String, ascii: String, lower: String): ParsedOfflineCommand? {
        // #23 Discount & EMI Voice Calculator
        UtilityCommandEngine.tryEvaluateDiscount(ascii)?.let { res ->
            return ParsedOfflineCommand(
                actionType = "CALCULATE",
                normalizedIntent = "CALC_DISCOUNT",
                targetValue = res.formattedResult,
                summaryBn = res.answerBn,
                summaryEn = res.answerEn,
                riskLevel = RiskLevel.LOW,
                steps = listOf("ডিসকাউন্ট হিসাব শনাক্ত", "ফলাফল: ${res.formattedResult}"),
            )
        }
        UtilityCommandEngine.tryEvaluateEmi(ascii)?.let { res ->
            return ParsedOfflineCommand(
                actionType = "CALCULATE",
                normalizedIntent = "CALC_EMI",
                targetValue = res.formattedResult,
                summaryBn = res.answerBn,
                summaryEn = res.answerEn,
                riskLevel = RiskLevel.LOW,
                steps = listOf("EMI হিসাব শনাক্ত", "মাসিক কিস্তি: ৳${res.formattedResult}"),
            )
        }

        // #4 Bangla Calendar, Eid & Bangladesh Holiday Awareness
        val isBanglaCalendarQuery = listOf(
            "বাংলা তারিখ", "বাংলা কত তারিখ", "আজকের বাংলা তারিখ", "কোন বাংলা মাস", "বঙ্গাব্দ",
            "bangla date", "bengali date", "পরবর্তী ছুটি", "আগামী ছুটি", "সরকারি ছুটি",
            "upcoming holiday", "next holiday", "ঈদ কবে", "ঈদের তারিখ", "eid date", "when is eid",
            "রমজান কবে", "পহেলা বৈশাখ কবে",
        ).any { it in lower }
        if (isBanglaCalendarQuery) {
            val answer = BanglaCalendarEngine.buildCalendarAnswerBn(cleaned)
            return ParsedOfflineCommand(
                actionType = "BANGLA_CALENDAR",
                normalizedIntent = "BANGLA_CALENDAR_INFO",
                targetValue = cleaned,
                summaryBn = answer,
                summaryEn = answer,
                riskLevel = RiskLevel.LOW,
                steps = listOf("বাংলা পঞ্জিকা/ছুটি যাচাই", "সঠিক তথ্য প্রদর্শন"),
            )
        }

        // #31 Response Length Control ("আমার response ছোট করে দাও", "বিস্তারিত উত্তর দাও")
        if (listOf("response", "উত্তর", "রিপ্লাই", "reply", "answer").any { it in lower }) {
            val targetMode = when {
                listOf("ছোট", "সংক্ষিপ্ত", "short", "brief", "concise").any { it in lower } -> "SHORT"
                listOf("মাঝারি", "medium", "normal", "স্বাভাবিক").any { it in lower } -> "MEDIUM"
                listOf("বিস্তারিত", "বড়", "লম্বা", "detailed", "long", "detail").any { it in lower } -> "DETAILED"
                else -> null
            }
            if (targetMode != null) {
                val labelBn = ResponseLengthMode.fromRaw(targetMode).labelBn
                return ParsedOfflineCommand(
                    actionType = "SET_RESPONSE_LENGTH",
                    normalizedIntent = "SET_RESPONSE_LENGTH_$targetMode",
                    targetValue = targetMode,
                    summaryBn = "উত্তরের দৈর্ঘ্য '$labelBn' মোডে সেট করা হয়েছে।",
                    summaryEn = "Response length set to $targetMode.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("উত্তরের দৈর্ঘ্য শনাক্ত: $labelBn", "সেটিংস সংরক্ষণ"),
                )
            }
        }

        // #29 Focus Timer (Pomodoro)
        val hasFocusWord = listOf("focus timer", "pomodoro", "ফোকাস টাইমার", "পমোডোরো", "পোমোডোরো").any { it in lower }
        if (hasFocusWord) {
            if (listOf("বন্ধ", "থামাও", "stop", "cancel", "reset", "রিসেট").any { it in lower }) {
                return ParsedOfflineCommand(
                    actionType = "FOCUS_TIMER_STOP",
                    normalizedIntent = "FOCUS_TIMER_STOP",
                    targetValue = "STOP",
                    summaryBn = "ফোকাস টাইমার বন্ধ করা হয়েছে।",
                    summaryEn = "Focus timer stopped.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("ফোকাস টাইমার বন্ধ"),
                )
            }
            val mins = UtilityCommandEngine.tryExtractTimerSeconds(ascii)?.first?.div(60)?.coerceIn(1, 180)
                ?: Regex("(\\d{1,3})").find(ascii)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 180)
                ?: 25
            return ParsedOfflineCommand(
                actionType = "FOCUS_TIMER_START",
                normalizedIntent = "FOCUS_TIMER_START",
                targetValue = mins.toString(),
                summaryBn = "$mins মিনিটের ফোকাস টাইমার (Pomodoro) চালু করা হচ্ছে।",
                summaryEn = "Starting $mins-minute focus timer.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("ফোকাস সময়: $mins মিনিট", "টাইমার চালু"),
            )
        }

        // #22 Clipboard Assistant (explicit user-initiated read only!)
        if (listOf("clipboard", "ক্লিপবোর্ড", "কপি করা লেখা", "copied text").any { it in lower }) {
            val subAction = when {
                listOf("বাংলা", "bangla", "bengali", "translate", "অনুবাদ").any { it in lower } -> "TRANSLATE_BN"
                listOf("ইংরেজি", "english").any { it in lower } -> "TRANSLATE_EN"
                listOf("স্ক্যাম", "scam", "নিরাপদ", "safe", "পরীক্ষা", "check").any { it in lower } -> "SCAM_CHECK"
                else -> "ANALYZE"
            }
            return ParsedOfflineCommand(
                actionType = "CLIPBOARD_ASSIST",
                normalizedIntent = "CLIPBOARD_$subAction",
                targetValue = subAction,
                summaryBn = "ক্লিপবোর্ডের লেখা নিরাপদভাবে পরীক্ষা করা হচ্ছে।",
                summaryEn = "Inspecting clipboard text safely.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("ব্যবহারকারীর অনুমতিতে ক্লিপবোর্ড পড়া", "OTP/PIN রেড্যাকশন", "নিরাপদ বিশ্লেষণ"),
            )
        }

        // #17 Image-to-Audio Reader
        if (listOf(
                "ছবিটা পড়ে শোনাও", "ছবি পড়ে শোনাও", "ছবির লেখা পড়ো", "ছবির লেখা পড়ে শোনাও",
                "read this image", "read image aloud", "image to audio", "read photo",
            ).any { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "IMAGE_TO_AUDIO",
                normalizedIntent = "IMAGE_TO_AUDIO_READ",
                targetValue = "",
                summaryBn = "ছবি থেকে লেখা পড়ে শোনানোর জন্য ভিশন স্ক্যানার খোলা হচ্ছে।",
                summaryEn = "Opening vision scanner to read image aloud.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("ভিশন ও OCR চালু", "ছবি থেকে লেখা পড়া ও শোনানো"),
            )
        }

        // #2 Custom App Alias ("আমার অ্যাপের নাম X করে রাখো" / "alias Chrome as browser")
        val bnAliasMatch = Regex(
            "(?:আমার\\s+)?(.+?)\\s+(?:অ্যাপের|app-এর|app এর|অ্যাপটার)\\s+(?:নাম|ডাকনাম)\\s+(.+?)\\s+(?:করে\\s+রাখো|করে\\s+দাও|রাখো|সেট\\s+করো)",
            RegexOption.IGNORE_CASE,
        ).find(cleaned)
        val enAliasMatch = Regex(
            "^(?:set\\s+)?alias\\s+(.+?)\\s+(?:as|to)\\s+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(cleaned)
        if (bnAliasMatch != null) {
            val targetApp = bnAliasMatch.groupValues[1].trim()
            val nickname = bnAliasMatch.groupValues[2].trim()
            if (targetApp.isNotBlank() && nickname.length >= 2) {
                return ParsedOfflineCommand(
                    actionType = "SET_APP_ALIAS",
                    normalizedIntent = "SET_CUSTOM_APP_ALIAS",
                    targetValue = targetApp,
                    payloadText = nickname,
                    summaryBn = "'$targetApp'-এর ডাকনাম '$nickname' সেভ করার চেষ্টা করা হচ্ছে।",
                    summaryEn = "Saving custom alias '$nickname' for $targetApp.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("অ্যাপ শনাক্ত: $targetApp", "ডাকনাম সংরক্ষণ: $nickname"),
                )
            }
        }
        if (enAliasMatch != null) {
            val targetApp = enAliasMatch.groupValues[1].trim()
            val nickname = enAliasMatch.groupValues[2].trim()
            if (targetApp.isNotBlank() && nickname.length >= 2) {
                return ParsedOfflineCommand(
                    actionType = "SET_APP_ALIAS",
                    normalizedIntent = "SET_CUSTOM_APP_ALIAS",
                    targetValue = targetApp,
                    payloadText = nickname,
                    summaryBn = "'$targetApp'-এর ডাকনাম '$nickname' সেভ করা হচ্ছে।",
                    summaryEn = "Saving custom alias '$nickname' for $targetApp.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("অ্যাপ শনাক্ত: $targetApp", "ডাকনাম সংরক্ষণ: $nickname"),
                )
            }
        }

        // #8 Shopping List Voice Commands
        val hasShoppingWord = listOf(
            "shopping list", "shopping লিস্ট", "শপিং লিস্ট", "শপিং তালিকা", "শপিং তালিকায়", "শপিং তালিকায়",
            "বাজারের তালিকা", "বাজার তালিকা", "বাজার তালিকায়", "বাজার তালিকায়",
            "বাজার লিস্ট", "বাজারের লিস্ট", "কেনাকাটার তালিকা", "grocery list",
        ).any { it in lower }
        if (hasShoppingWord) {
            val isShow = listOf("দেখাও", "show", "read", "পড়ে শোনাও", "কী আছে").any { it in lower }
            if (isShow) {
                return ParsedOfflineCommand(
                    actionType = "SHOPPING_LIST_SHOW",
                    normalizedIntent = "SHOPPING_LIST_SHOW",
                    targetValue = "",
                    summaryBn = "আপনার বাজার/শপিং তালিকা দেখাচ্ছি।",
                    summaryEn = "Showing your shopping list.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("শপিং তালিকা লোড"),
                )
            }
            val tickBeforeAdd = Regex("^(?:(?:শপিং|বাজার|কেনাকাটার|shopping|grocery)\\s+(?:লিস্টে|তালিকায়|তালিকায়|তালিকাতে|লিস্ট|list)\\s+(?:থেকে\\s+)?)?(.+?)\\s+(?:কেনা\\s+হয়ে\\s+গেছে|কেনা\\s+হয়ে\\s+গেছে|কেনা\\s+হয়েছে|কেনা\\s+হয়েছে|কিনে\\s+ফেলেছি|কিনেছি|টিক\\s+দাও|done)$", RegexOption.IGNORE_CASE).find(cleaned)
            if (tickBeforeAdd != null) {
                val item = tickBeforeAdd.groupValues[1].trim()
                if (item.length in 2..36 && listOf("আমি", "আজ", "গতকাল", "ফোন", "গাড়ি").none { it in item.lowercase() }) {
                    return ParsedOfflineCommand(
                        actionType = "SHOPPING_TICK",
                        normalizedIntent = "SHOPPING_LIST_TICK",
                        targetValue = item,
                        summaryBn = "শপিং লিস্টে '$item' কেনা হয়েছে হিসেবে টিক দেওয়া হচ্ছে।",
                        summaryEn = "Marking '$item' purchased on shopping list.",
                        riskLevel = RiskLevel.LOW,
                        steps = listOf("শপিং আইটেম খোঁজা: $item", "টিক-মার্ক আপডেট"),
                    )
                }
            }
            val itemText = cleaned
                .replace(
                    Regex(
                        "(?i)(?:shopping\\s+list|shopping\\s+লিস্টে|shopping\\s+লিস্ট|শপিং\\s+তালিকায়|শপিং\\s+তালিকায়|শপিং\\s+তালিকাতে|শপিং\\s+তালিকার|শপিং\\s+তালিকা|শপিং\\s+লিস্টে|শপিং\\s+লিস্ট|বাজারের\\s+তালিকায়|বাজারের\\s+তালিকায়|বাজারের\\s+তালিকাতে|বাজারের\\s+তালিকা|বাজার\\s+তালিকায়|বাজার\\s+তালিকায়|বাজার\\s+তালিকাতে|বাজার\\s+তালিকা|বাজারের\\s+লিস্টে|বাজারের\\s+লিস্ট|বাজার\\s+লিস্টে|বাজার\\s+লিস্ট|কেনাকাটার\\s+তালিকায়|কেনাকাটার\\s+তালিকায়|কেনাকাটার\\s+তালিকা|grocery\\s+list|বানাও|তৈরি\\s+করো|যোগ\\s+করো|অ্যাড\\s+করো|রাখো|\\b(?:add|create|make|to)\\b)"
                    ),
                    " ",
                )
                .replace(Regex("(?:^|\\s)(?:এ|তে)(?=\\s|$)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trim(',', ':', '-', '।')
            return ParsedOfflineCommand(
                actionType = "SHOPPING_ADD",
                normalizedIntent = "SHOPPING_LIST_ADD",
                targetValue = itemText,
                payloadText = itemText,
                summaryBn = if (itemText.isNotBlank()) "শপিং লিস্টে '$itemText' যোগ করা হচ্ছে।" else "নতুন শপিং লিস্ট তৈরি করার জন্য টুলস খুলছি।",
                summaryEn = if (itemText.isNotBlank()) "Adding '$itemText' to shopping list." else "Opening shopping list.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("শপিং লিস্ট শনাক্ত", if (itemText.isNotBlank()) "যোগ: $itemText" else "তালিকা খোলা"),
            )
        }
        val tickMatch = Regex("^(.+?)\\s+(?:কেনা\\s+হয়ে\\s+গেছে|কেনা\\s+হয়ে\\s+গেছে|কেনা\\s+হয়েছে|কেনা\\s+হয়েছে|কিনে\\s+ফেলেছি|কিনেছি|টিক\\s+দাও|done)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (tickMatch != null) {
            val item = tickMatch.groupValues[1].trim()
            if (item.length in 2..36 && listOf("আমি", "আজ", "গতকাল", "ফোন", "গাড়ি").none { it in item.lowercase() }) {
                return ParsedOfflineCommand(
                    actionType = "SHOPPING_TICK",
                    normalizedIntent = "SHOPPING_LIST_TICK",
                    targetValue = item,
                    summaryBn = "শপিং লিস্টে '$item' কেনা হয়েছে হিসেবে টিক দেওয়া হচ্ছে।",
                    summaryEn = "Marking '$item' purchased on shopping list.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("শপিং আইটেম খোঁজা: $item", "টিক-মার্ক আপডেট"),
                )
            }
        }

        // #20 Travel Packing List
        if (listOf("packing list", "প্যাকিং লিস্ট", "প্যাকিং তালিকা", "ভ্রমণের ব্যাগ", "ট্যুর লিস্ট").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "PACKING_GENERATE",
                normalizedIntent = "TRAVEL_PACKING_GENERATE",
                targetValue = cleaned,
                summaryBn = "আপনার ভ্রমণের ধরন অনুযায়ী প্যাকিং লিস্ট তৈরি করা হচ্ছে।",
                summaryEn = "Generating travel packing checklist.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("ভ্রমণের ধরন শনাক্ত", "চেকলিস্ট তৈরি"),
            )
        }

        // #14 Voice-to-Notes (supports optional 1-word topic prefix like "ব্যাংক নোট করো ...")
        val noteLeadMatch = Regex(
            "^(?:([\\p{L}\\p{M}0-9]+)\\s+)?(নোট\\s+করে\\s+রাখো|নোট\\s+করো|নোট\\s+রাখো|voice\\s+note|take\\s+note|make\\s+a\\s+note)[,:\\-।\\s]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(cleaned)
        if (noteLeadMatch != null) {
            val prefix = noteLeadMatch.groupValues[1].trim()
            val rawBody = noteLeadMatch.groupValues[3].trim().trimStart(':', '-', ',', '।').trim()
            val body = if (prefix.isNotBlank() && prefix.lowercase() !in setOf("আমাকে", "একটা", "please", "pls")) {
                "$prefix: $rawBody"
            } else rawBody
            if (rawBody.length >= 3) {
                return ParsedOfflineCommand(
                    actionType = "VOICE_NOTE_ADD",
                    normalizedIntent = "VOICE_NOTE_CREATE",
                    targetValue = body.take(48),
                    payloadText = body,
                    summaryBn = "কথাগুলো সাজিয়ে বুলেট নোট হিসেবে সংরক্ষণ করা হচ্ছে।",
                    summaryEn = "Saving structured bullet note.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("নোট টেক্সট রেড্যাকশন", "বুলেট পয়েন্ট তৈরি", "লোকাল সংরক্ষণ"),
                )
            }
        }

        // #7 Monthly Expense Comparison & #27 Family Budget Limit Alert
        if (listOf("মাসের খরচের তুলনা", "খরচের তুলনা", "গত মাসের সাথে তুলনা", "গত মাসের তুলনা", "monthly comparison", "গত মাসের খরচ").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "BUDGET_COMPARISON",
                normalizedIntent = "MONTHLY_EXPENSE_COMPARISON",
                targetValue = "",
                summaryBn = "চলতি ও গত মাসের খরচের তুলনা দেখাচ্ছি।",
                summaryEn = "Comparing monthly expenses.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("মাসিক খরচ বিশ্লেষণ"),
            )
        }
        if (listOf("বাজেট লিমিট", "budget limit", "বাজেট অ্যালার্ট", "budget alert", "বাজেট সতর্কতা", "বাজেট চেক", "বাজেটের অবস্থা", "বাজেটের তালিকা", "মাসিক বাজেট কত").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "BUDGET_ALERT_CHECK",
                normalizedIntent = "BUDGET_ALERT_CHECK",
                targetValue = "",
                summaryBn = "মাসিক বাজেট সীমা ও বর্তমান খরচের অবস্থা দেখাচ্ছি।",
                summaryEn = "Checking monthly budget threshold.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("বাজেট সীমা যাচাই"),
            )
        }

        // #18 Elderly Simple Mode toggle via voice
        if (listOf("সহজ মোড", "বয়স্ক মোড", "বড় বাটন মোড", "বড় বাটন মোড", "elderly mode", "simple mode").any { it in lower }) {
            val enable = listOf("বন্ধ", "off", "disable").none { it in lower }
            return ParsedOfflineCommand(
                actionType = "SET_ELDERLY_MODE",
                normalizedIntent = if (enable) "ELDERLY_MODE_ON" else "ELDERLY_MODE_OFF",
                targetValue = if (enable) "ON" else "OFF",
                summaryBn = if (enable) "সহজ ও বড়-বাটন মোড চালু করা হচ্ছে।" else "স্বাভাবিক UI মোডে ফিরে যাচ্ছি।",
                summaryEn = if (enable) "Enabling simple large-button mode." else "Disabling simple mode.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("সহজ UI মোড আপডেট"),
            )
        }

        // #5 Daily Routine Timing quick voice trigger
        if (listOf("দৈনিক রুটিন", "সকালের রুটিন", "daily routine", "রুটিন দেখাও", "রুটিন প্ল্যানার", "routine planner").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "OPEN_ROUTINE_PLANNER",
                normalizedIntent = "DAILY_ROUTINE_OPEN",
                targetValue = "",
                summaryBn = "দৈনিক রুটিন প্ল্যানার খুলছি।",
                summaryEn = "Opening daily routine planner.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("রুটিন প্ল্যানার চালু"),
            )
        }

        return null
    }
}
