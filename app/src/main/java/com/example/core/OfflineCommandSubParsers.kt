package com.example.core

/**
 * Modular sub-parsers for OfflineCommandParser to keep files small, readable, and maintainable.
 * Handles: Specific Settings (20 targets), Media/Volume controls, Camera modes, Files/Documents,
 * Clean Web/YouTube/Maps search query extraction, SMS/Email drafting, and Smart Reply detection.
 */
object OfflineCommandSubParsers {

    fun detectSpecificSettings(lower: String): Pair<String, String>? {
        val hasSettingsWord = listOf("সেটিং", "setting", "settings", "অপশন", "প্যানেল").any { it in lower }
        val directSettingPhrases = listOf(
            listOf("airplane mode", "flight mode", "এয়ারপ্লেন মোড", "ফ্লাইট মোড") to ("AIRPLANE" to "Airplane Mode সেটিংস"),
            listOf("accessibility setting", "অ্যাক্সেসিবিলিটি সেটিং", "অ্যাক্সেসিবিলিটি খোলো", "accessibility খোলো", "open accessibility") to ("ACCESSIBILITY" to "Accessibility সেটিংস"),
            listOf("tts setting", "voice pack setting", "টিটিএস সেটিং", "ভয়েস প্যাক সেটিং", "tts খোলো") to ("TTS" to "TTS / ভয়েস প্যাক সেটিংস"),
            listOf("screen timeout", "স্ক্রিন টাইমআউট", "display timeout") to ("DISPLAY" to "Screen Timeout / Display সেটিংস"),
            listOf("mobile network", "mobile data", "মোবাইল নেটওয়ার্ক", "মোবাইল ডেটা", "ইন্টারনেট সেটিং") to ("MOBILE_NETWORK" to "Mobile Network সেটিংস"),
            listOf("ফোনের স্টোরেজ", "স্টোরেজ দেখাও", "স্টোরেজ খোলো", "storage দেখাও", "show storage", "check storage", "open storage", "storage খোলো") to ("STORAGE" to "Storage সেটিংস"),
            listOf("bluetooth open", "open bluetooth", "bluetooth kholo", "bluetooth chalu", "ব্লুটুথ খোলো", "ব্লুটুথ চালু", "ব্লুটুথ ওপেন") to ("BLUETOOTH" to "Bluetooth সেটিংস"),
            listOf("wifi open", "open wifi", "wifi kholo", "wi-fi open", "open wi-fi", "ওয়াইফাই খোলো", "ওয়াইফাই খোলো", "ওয়াইফাই চালু", "ওয়াইফাই চালু") to ("WIFI" to "Wi-Fi সেটিংস"),
        )
        for ((keys, pair) in directSettingPhrases) {
            if (keys.any { it in lower }) return pair
        }

        // Route natural ON/OFF/toggle/show/check phrases for connectivity & system controls to their Settings panel
        // (Android 10+ forbids silent background Wi-Fi/BT/Hotspot/Mobile Data toggles).
        val hasToggleVerb = listOf(
            "চালু", "বন্ধ", "অফ", "অন", "খোলো", "খুলো", "ওপেন", "দেখাও", "চেক", "দাও", "দিন", "দে", "করে দাও", "করে দে",
            "on", "off", "enable", "disable", "toggle", "turn on", "turn off", "open", "close", "show", "check",
            "chalu", "bondho", "dekhao", "kholo", "open koro", "on koro", "off koro",
        ).any { tok ->
            if (tok in setOf("on", "off")) Regex("(?i)\\b$tok\\b").containsMatchIn(lower) else tok in lower
        }
        if (hasToggleVerb) {
            when {
                listOf("wifi", "wi-fi", "ওয়াইফাই", "ওয়াইফাই").any { it in lower } ->
                    return "WIFI" to "Wi-Fi সেটিংস"
                listOf("bluetooth", "ব্লুটুথ").any { it in lower } ->
                    return "BLUETOOTH" to "Bluetooth সেটিংস"
                listOf("hotspot", "হটস্পট").any { it in lower } ->
                    return "HOTSPOT" to "Hotspot ও Network সেটিংস"
                listOf("mobile data", "মোবাইল ডেটা", "মোবাইল ডাটা", "ডেটা", "ডাটা").any { it in lower } &&
                    listOf("ডিলিট", "মুছে", "wipe", "delete", "clear").none { it in lower } ->
                    return "MOBILE_NETWORK" to "Mobile Network সেটিংস"
                listOf("airplane", "flight", "এয়ারপ্লেন", "ফ্লাইট").any { it in lower } ->
                    return "AIRPLANE" to "Airplane Mode সেটিংস"
                listOf("storage", "স্টোরেজ").any { it in lower } &&
                    listOf("ডিলিট", "মুছে", "wipe", "delete", "clear").none { it in lower } ->
                    return "STORAGE" to "Storage সেটিংস"
                listOf("location", "লোকেশন", "gps").any { it in lower } ->
                    return "LOCATION" to "Location সেটিংস"
            }
        }

        if (!hasSettingsWord) return null
        return when {
            listOf("wifi", "wi-fi", "ওয়াইফাই", "ওয়াইফাই").any { it in lower } -> "WIFI" to "Wi-Fi সেটিংস"
            listOf("bluetooth", "ব্লুটুথ").any { it in lower } -> "BLUETOOTH" to "Bluetooth সেটিংস"
            listOf("hotspot", "হটস্পট", "tethering").any { it in lower } -> "HOTSPOT" to "Hotspot ও Network সেটিংস"
            listOf("mobile network", "cellular", "sim", "মোবাইল নেটওয়ার্ক", "সিম", "নেটওয়ার্ক").any { it in lower } -> "MOBILE_NETWORK" to "Mobile Network সেটিংস"
            listOf("airplane", "flight", "এয়ারপ্লেন", "ফ্লাইট").any { it in lower } -> "AIRPLANE" to "Airplane Mode সেটিংস"
            listOf("brightness", "ব্রাইটনেস").any { it in lower } -> "BRIGHTNESS" to "Brightness / Display সেটিংস"
            listOf("display", "screen", "timeout", "ডিসপ্লে", "স্ক্রিন").any { it in lower } -> "DISPLAY" to "Display সেটিংস"
            listOf("volume", "ভলিউম").any { it in lower } -> "VOLUME" to "Volume / Sound সেটিংস"
            listOf("sound", "audio", "সাউন্ড", "অডিও").any { it in lower } -> "SOUND" to "Sound সেটিংস"
            listOf("location", "gps", "লোকেশন").any { it in lower } -> "LOCATION" to "Location সেটিংস"
            listOf("notification", "নোটিফিকেশন").any { it in lower } -> "NOTIFICATION" to "Notification সেটিংস"
            listOf("battery", "power", "ব্যাটারি").any { it in lower } -> "BATTERY" to "Battery সেটিংস"
            listOf("storage", "স্টোরেজ", "মেমোরি").any { it in lower } -> "STORAGE" to "Storage সেটিংস"
            listOf("security", "lock", "সিকিউরিটি", "নিরাপত্তা").any { it in lower } -> "SECURITY" to "Security সেটিংস"
            listOf("privacy", "প্রাইভেসি").any { it in lower } -> "PRIVACY" to "Privacy সেটিংস"
            listOf("accessibility", "অ্যাক্সেসিবিলিটি").any { it in lower } -> "ACCESSIBILITY" to "Accessibility সেটিংস"
            listOf("tts", "speech", "voice pack", "ভয়েস প্যাক", "টিটিএস").any { it in lower } -> "TTS" to "TTS / ভয়েস প্যাক সেটিংস"
            listOf("language", "locale", "ভাষা").any { it in lower } -> "LANGUAGE" to "Language সেটিংস"
            listOf("keyboard", "input", "কীবোর্ড", "কিবোর্ড").any { it in lower } -> "KEYBOARD" to "Keyboard সেটিংস"
            listOf("date", "time", "তারিখ", "সময়").any { it in lower } -> "DATE_TIME" to "Date & Time সেটিংস"
            listOf("app", "apps", "অ্যাপ").any { it in lower } -> "APPS" to "Apps সেটিংস"
            else -> "GENERAL" to "ফোনের Settings"
        }
    }

    fun detectBrightnessCommand(lower: String): ParsedOfflineCommand? {
        val mentionsBrightness = listOf("brightness", "ব্রাইটনেস", "আলো বাড়া", "আলো কমা", "স্ক্রিনের আলো").any { it in lower }
        if (!mentionsBrightness) return null
        if (listOf("setting", "সেটিং").any { it in lower }) return null

        val pct = UtilityCommandEngine.tryExtractPercentage(lower)
        val (target, summaryBn) = when {
            listOf("বাড়া", "বেশি", "increase", "up", "raise", "brighter").any { it in lower } ->
                "BRIGHTNESS_UP" to "স্ক্রিনের ব্রাইটনেস বাড়ানোর অনুরোধ প্রস্তুত।"
            listOf("কমা", "কম", "decrease", "down", "lower", "dim").any { it in lower } ->
                "BRIGHTNESS_DOWN" to "স্ক্রিনের ব্রাইটনেস কমানোর অনুরোধ প্রস্তুত।"
            pct != null ->
                "BRIGHTNESS_SET:$pct" to "স্ক্রিনের ব্রাইটনেস $pct% সেট করার অনুরোধ প্রস্তুত।"
            else ->
                "BRIGHTNESS_SETTINGS" to "Display ও Brightness সেটিংস খোলা হচ্ছে।"
        }
        return ParsedOfflineCommand(
            actionType = "SCREEN_CONTROL",
            normalizedIntent = "SCREEN_${target.substringBefore(':')}",
            targetValue = target,
            summaryBn = summaryBn,
            summaryEn = "Screen brightness action: $target.",
            riskLevel = RiskLevel.LOW,
            steps = listOf("ব্রাইটনেস কমান্ড শনাক্ত", "সিস্টেম অনুমতি যাচাই", "Display সেটিংস/ব্রাইটনেস প্রয়োগ"),
        )
    }

    fun detectMediaControl(lower: String, ascii: String): Pair<String, String>? {
        // Explicit numeric volume level (e.g. "ভলিউম ৫০% করো", "set volume to 60", "volume 40%")
        val mentionsVolume = listOf("volume", "ভলিউম", "সাউন্ড", "আওয়াজ").any { it in lower }
        if (mentionsVolume && !listOf("setting", "সেটিং").any { it in lower } && Regex("\\d").containsMatchIn(ascii)) {
            val pct = UtilityCommandEngine.tryExtractPercentage(ascii)
            if (pct != null && listOf("বাড়া", "কমা", "up", "down", "increase", "decrease").none { it in lower }) {
                return "VOLUME_SET:$pct" to "মিডিয়া ভলিউম $pct% করার চেষ্টা করা হচ্ছে।"
            }
        }
        val volNorm = lower
            .replace(Regex("(ভলিউম|volume|সাউন্ড|sound|আওয়াজ|আওয়াজ)(?:টা|টি)"), "$1")
            .replace(Regex("\\b(ekto|ektu)\\b|একটু|আরেকটু|আরও\\s+একটু|আরো\\s+একটু|আবার"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return when {
            listOf("unmute", "আনমিউট", "আওয়াজ চালু", "সাউন্ড চালু").any { it in volNorm } ->
                "UNMUTE" to "মিডিয়া সাউন্ড আনমিউট করা হচ্ছে।"
            listOf(
                "volume up", "increase volume", "increase the volume", "raise volume", "raise the volume", "turn up volume", "turn up the volume", "turn the volume up", "louder",
                "ভলিউম বাড়া", "ভলিউম বাড়া", "volume বাড়া", "volume বাড়া", "sound বাড়া", "sound বাড়া", "আওয়াজ বাড়া", "আওয়াজ বাড়া", "সাউন্ড বাড়া", "সাউন্ড বাড়া", "volume barano", "volume barao", "volume baraw", "sound barao", "sound barhao", "sound baraw", "awaj barao",
            ).any { it in volNorm } ->
                "VOLUME_UP" to "ভলিউম বাড়ানো হচ্ছে।"
            listOf(
                "volume down", "decrease volume", "decrease the volume", "lower volume", "lower the volume", "reduce volume", "reduce the volume", "turn down volume", "turn down the volume", "turn the volume down", "quieter",
                "ভলিউম কমা", "volume কমা", "sound কমা", "আওয়াজ কমা", "আওয়াজ কমা", "সাউন্ড কমা", "volume komao", "volume komaw", "sound komao", "sound komaw", "awaj komao",
            ).any { it in volNorm } ->
                "VOLUME_DOWN" to "ভলিউম কমানো হচ্ছে।"
            listOf("mute", "মিউট", "চুপ করো", "সাউন্ড বন্ধ").any { it in volNorm } ->
                "MUTE" to "মিডিয়া সাউন্ড মিউট করা হচ্ছে।"
            listOf("fast forward", "সামনে টানো", "এগিয়ে দাও", "স্কিপ ফরওয়ার্ড").any { it in lower } ->
                "FAST_FORWARD" to "মিডিয়া সামনে এগিয়ে নিচ্ছি।"
            listOf("rewind", "পিছনে টানো", "পিছিয়ে দাও").any { it in lower } ->
                "REWIND" to "মিডিয়া একটু পিছনে নিচ্ছি।"
            listOf("stop music", "stop song", "stop media", "গান পুরোপুরি বন্ধ", "মিডিয়া থামাও").any { it in lower } ->
                "STOP" to "মিডিয়া বন্ধ করছি।"
            listOf("pause music", "pause song", "pause video", "pause", "গান থামা", "গানটা থামা", "ভিডিও থামা", "ভিডিও পজ", "মিউজিক থামা", "গান বন্ধ", "গানটা বন্ধ", "থামাও", "পজ করো").any { it in lower } ->
                "PAUSE" to "গান/মিডিয়া থামাচ্ছি।"
            listOf("resume music", "resume song", "resume", "আবার চালা", "রিজিউম করো").any { it in lower } ->
                "RESUME" to "মিডিয়া আবার চালাচ্ছি।"
            listOf("play music", "play song", "গান চালা", "গানটা চালা", "গান প্লে", "মিউজিক চালা", "মিউজিক প্লে", "ভিডিও চালা", "ভিডিও প্লে", "প্লে করো", "play করো", "play koro").any { it in lower } || lower == "play" || lower == "প্লে" ->
                "PLAY" to "মিডিয়া চালাচ্ছি।"
            listOf("next song", "next track", "next video", "skip song", "skip track", "পরের গান", "নেক্সট গান", "পরবর্তী গান", "পরের ট্র্যাক").any { it in lower } ->
                "NEXT" to "পরের গান চালাচ্ছি।"
            listOf("previous song", "prev song", "previous track", "prev track", "আগের গান", "পূর্ববর্তী গান", "আগের ট্র্যাক").any { it in lower } ->
                "PREVIOUS" to "আগের গান চালাচ্ছি।"
            else -> null
        }
    }

    fun detectCameraCommand(lower: String): ParsedOfflineCommand? {
        val hasCameraWord = listOf(
            "camera", "ক্যামেরা", "সেলফি", "selfie", "ভিডিও রেকর্ড", "video mode", "photo mode",
            "ছবি তোলার জন্য প্রস্তুত", "ছবি তোলার", "ছবি তোলো", "ছবি তোল", "take photo", "ready for photo",
        ).any { it in lower }
        if (!hasCameraWord) return null
        val hasImperativeCameraVerb = listOf(
            "খোলো", "খুলো", "খুলে", "ওপেন", "চালু", "open", "launch", "start",
            "প্রস্তুত", "ready", "mode", "মোড", "তোলো", "তোল", "take", "সেলফি", "selfie",
        ).any { it in lower }
        val looksLikePastStory = listOf(
            "তুলেছি", "তুলেছিল", "তুলেছিলাম", "কিনেছি", "দেখিনি", "দিয়ে অনেক", "দিয়ে অনেক", "গতকাল", "ছিল",
        ).any { it in lower }
        if (looksLikePastStory && !hasImperativeCameraVerb) return null
        val target = when {
            listOf("front", "selfie", "সামনের", "ফ্রন্ট", "সেলফি").any { it in lower } -> "FRONT"
            listOf("rear", "back camera", "পিছনের", "রিয়ার", "পেছনের").any { it in lower } -> "REAR"
            listOf("video", "ভিডিও").any { it in lower } -> "VIDEO"
            listOf("setting", "সেটিং").any { it in lower } -> "SETTINGS"
            else -> "PHOTO"
        }
        val label = when (target) {
            "FRONT" -> "ফ্রন্ট ক্যামেরা"
            "REAR" -> "রিয়ার ক্যামেরা"
            "VIDEO" -> "ভিডিও ক্যামেরা মোড"
            "SETTINGS" -> "ক্যামেরা অ্যাপ (সেটিংস)"
            else -> "ক্যামেরা (Photo মোড)"
        }
        return ParsedOfflineCommand(
            actionType = "OPEN_CAMERA",
            normalizedIntent = "OPEN_CAMERA_$target",
            targetValue = target,
            summaryBn = "$label খোলা হচ্ছে।",
            summaryEn = "Opening camera ($target).",
            riskLevel = RiskLevel.LOW,
            steps = listOf("ক্যামেরা মোড শনাক্ত: $label", "ক্যামেরা চালু"),
        )
    }

    fun detectGalleryCommand(lower: String): ParsedOfflineCommand? {
        val target = when {
            listOf("screenshot খোলো", "স্ক্রিনশট খোলো", "স্ক্রিনশট দেখাও", "open screenshot", "show screenshot").any { it in lower } ->
                "SCREENSHOTS"
            listOf("recent photo", "recent photos", "সাম্প্রতিক ছবি", "নতুন ছবি", "গতকালের ছবি").any { it in lower } ->
                "RECENT"
            listOf(
                "open gallery", "open photos", "gallery খোলো", "gallery ওপেন", "gallery open", "gallery যাও",
                "photos খোলো", "photos open", "গ্যালারি খোলো", "গ্যালারি ওপেন", "ফটো খোলো", "ছবি খোলো", "ফটোস খোলো"
            ).any { it in lower } ->
                "GALLERY"
            else -> return null
        }
        return ParsedOfflineCommand(
            actionType = "OPEN_GALLERY",
            normalizedIntent = "OPEN_GALLERY_$target",
            targetValue = target,
            summaryBn = when (target) {
                "SCREENSHOTS" -> "স্ক্রিনশট দেখতে গ্যালারি/Photos খোলা হচ্ছে।"
                "RECENT" -> "সাম্প্রতিক ছবি দেখতে গ্যালারি খোলা হচ্ছে।"
                else -> "গ্যালারি খোলা হচ্ছে।"
            },
            summaryEn = "Opening gallery ($target).",
            riskLevel = RiskLevel.LOW,
            steps = listOf("গ্যালারি অনুরোধ শনাক্ত", "Photos/গ্যালারি চালু"),
        )
    }

    fun detectFilesCommand(lower: String): ParsedOfflineCommand? {
        val hasFileWord = listOf(
            "file manager", "ফাইল ম্যানেজার", "files app", "recent file", "সাম্প্রতিক ফাইল",
            "pdf খোলো", "open pdf", "পিডিএফ খোলো", "word document", "ওয়ার্ড ফাইল", "ওয়ার্ড ডকুমেন্ট",
            "excel", "এক্সেল", "ডকুমেন্ট খোলো", "ফাইল খোঁজো", "ফাইল খোলো", "open file",
        ).any { it in lower }
        if (!hasFileWord) return null
        val mime = when {
            listOf("pdf", "পিডিএফ").any { it in lower } -> "PDF"
            listOf("word", "ওয়ার্ড", "doc").any { it in lower } -> "WORD"
            listOf("excel", "এক্সেল", "xls").any { it in lower } -> "EXCEL"
            else -> "ALL"
        }
        return ParsedOfflineCommand(
            actionType = "OPEN_FILES",
            normalizedIntent = "OPEN_FILES_$mime",
            targetValue = mime,
            summaryBn = when (mime) {
                "PDF" -> "PDF ফাইল বাছাই করতে ফাইল পিকার খোলা হচ্ছে।"
                "WORD" -> "Word ডকুমেন্ট বাছাই করতে ফাইল পিকার খোলা হচ্ছে।"
                "EXCEL" -> "Excel ফাইল বাছাই করতে ফাইল পিকার খোলা হচ্ছে।"
                else -> "ফাইল ম্যানেজার / ডকুমেন্ট ব্রাউজার খোলা হচ্ছে।"
            },
            summaryEn = "Opening files ($mime).",
            riskLevel = RiskLevel.LOW,
            steps = listOf("ফাইল অনুরোধ শনাক্ত ($mime)", "নিরাপদ ফাইল পিকার খোলা"),
        )
    }

    fun detectSmartReplyOrDraft(cleaned: String, lower: String): ParsedOfflineCommand? {
        // Smart reply for a received message (current or previous SMS)
        if (listOf(
                "এই message-এর", "এই মেসেজের", "আগের মেসেজের", "আগের sms-এর", "আগের sms এর", "আগের এসএমএসের",
                "আগের এসএমএস এর", "message-এর একটা reply", "মেসেজের একটা রিপ্লাই", "মেসেজের রিপ্লাই",
                "মেসেজের উত্তর", "sms-এর উত্তর", "sms এর উত্তর", "suggested reply", "reply to this message",
                "reply to last sms", "reply to previous message", "smart reply",
            ).any { it in lower }
        ) {
            return ParsedOfflineCommand(
                actionType = "SMART_REPLY",
                normalizedIntent = "GENERATE_SMART_REPLY",
                targetValue = "SMS",
                payloadText = cleaned,
                summaryBn = "এই মেসেজের জন্য স্মার্ট রিপ্লাই খসড়া তৈরি করা হচ্ছে (নিজের থেকে পাঠানো হবে না)।",
                summaryEn = "Generating a suggested reply draft for review.",
                riskLevel = RiskLevel.MEDIUM,
                steps = listOf("স্মার্ট রিপ্লাই অনুরোধ শনাক্ত", "নিরাপদ খসড়া তৈরি", "Send / Edit / Cancel অনুমোদন"),
            )
        }

        // Email reply / forward / draft / open
        val mentionsEmail = listOf("ইমেইল", "email", "mail", "জিমেইল", "gmail").any { it in lower }
        if (mentionsEmail) {
            if (listOf("খোলো", "ওপেন", "open", "যাও", "চালু").any { it in lower } &&
                listOf("লিখো", "লিখে", "draft", "ড্রাফট", "reply", "রিপ্লাই", "forward", "ফরওয়ার্ড", "সারাংশ", "summary").none { it in lower }
            ) {
                return ParsedOfflineCommand(
                    actionType = "OPEN_EMAIL",
                    normalizedIntent = "OPEN_EMAIL_APP",
                    targetValue = "EMAIL",
                    summaryBn = "ইমেইল অ্যাপ খোলা হচ্ছে।",
                    summaryEn = "Opening email app.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("ইমেইল অ্যাপ অনুরোধ", "ইমেইল অ্যাপ চালু"),
                )
            }
            if (listOf("রিপ্লাই", "reply", "ফরওয়ার্ড", "forward", "ড্রাফট", "draft", "লিখো", "লিখে দাও", "compose", "write", "বিষয়", "subject").any { it in lower }) {
                val kind = when {
                    listOf("ফরওয়ার্ড", "forward").any { it in lower } -> "FORWARD"
                    listOf("রিপ্লাই", "reply").any { it in lower } -> "REPLY"
                    else -> "COMPOSE"
                }
                return ParsedOfflineCommand(
                    actionType = "EMAIL",
                    normalizedIntent = "EMAIL_$kind",
                    targetValue = "",
                    payloadText = cleaned,
                    summaryBn = "ইমেইল ${if (kind == "REPLY") "রিপ্লাই " else if (kind == "FORWARD") "ফরওয়ার্ড " else ""}খসড়া প্রস্তুত করা হচ্ছে — পাঠানোর আগে আপনার অনুমতি নেওয়া হবে।",
                    summaryEn = "Preparing email draft for your approval.",
                    riskLevel = RiskLevel.MEDIUM,
                    steps = listOf("ইমেইল খসড়া শনাক্ত", "নিরাপদ খসড়া তৈরি", "Send করার আগে Confirmation"),
                )
            }
            if (listOf("summarize", "summary", "সারাংশ").any { it in lower }) {
                return ParsedOfflineCommand(
                    actionType = "SMART_REPLY",
                    normalizedIntent = "EMAIL_SUMMARIZE",
                    targetValue = "EMAIL_SUMMARY",
                    payloadText = cleaned,
                    summaryBn = "নিরাপত্তার কারণে Shuvo AI গোপনে আপনার ইনবক্স পড়ে না। যে ইমেইলটির সারাংশ চান সেটি Share করে অথবা কপি করে Tools → খসড়া সেকশনে দিন।",
                    summaryEn = "Share or paste the email text to summarize it safely.",
                    riskLevel = RiskLevel.LOW,
                    steps = listOf("প্রাইভেসি যাচাই", "নিরাপদ শেয়ার নির্দেশনা"),
                )
            }
        }

        // Document reply / rewrite / polish draft requests (never auto-sends)
        if (listOf("document-এর উত্তর", "ডকুমেন্টের উত্তর", "ডকুমেন্ট রিপ্লাই", "reply to document", "সুন্দর করে লিখে", "ভালো করে লিখে", "পুনরায় লিখে", "rewrite this", "polish this").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "DRAFT_MESSAGE",
                normalizedIntent = "PREPARE_REWRITE_OR_DOC_REPLY",
                targetValue = "",
                payloadText = cleaned,
                summaryBn = "আপনার লেখা বা উত্তরটির খসড়া প্রস্তুত করা হচ্ছে — অনুমোদনের আগে কোথাও পাঠানো হবে না।",
                summaryEn = "Preparing draft for your review before any external action.",
                riskLevel = RiskLevel.MEDIUM,
                steps = listOf("ড্রাফট অনুরোধ শনাক্ত", "নিরাপদ খসড়া তৈরি", "Preview → Edit → Confirm"),
            )
        }

        // Translation requests (routes cleanly to Translate Studio; cloud quota required for AI translation)
        if (listOf("translate", "অনুবাদ", "ট্রান্সলেট").any { it in lower }) {
            return ParsedOfflineCommand(
                actionType = "TRANSLATE",
                normalizedIntent = "OPEN_TRANSLATE_REQUEST",
                targetValue = if (listOf("english", "ইংরেজি").any { it in lower }) "English" else "Bangla",
                payloadText = cleaned,
                summaryBn = "অনুবাদ স্টুডিওতে আপনার লেখাটি প্রস্তুত করা হয়েছে (ক্লাউড অনুবাদের জন্য ইন্টারনেট ও API কোটা প্রয়োজন)।",
                summaryEn = "Opened Translate Studio with your text.",
                riskLevel = RiskLevel.LOW,
                steps = listOf("অনুবাদ অনুরোধ শনাক্ত", "Translate স্টুডিও খোলা"),
            )
        }

        // SMS / Message / Text compose / draft (supports Bangla/Banglish natural verbs like "তৈরি কর", "দাও", "দে")
        val mentionsMessage = listOf("মেসেজ", "ম্যাসেজ", "message", "sms", "এসএমএস", "text", "টেক্সট").any { it in lower }
        if (mentionsMessage) {
            val enPrefixParts = Regex("^(?:sms|message|text)\\s+([^\\s,:]+)\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
            val smsVerbMatch = enPrefixParts != null || listOf(
                "লিখো", "লিখে", "লিখ", "পাঠাও", "পাঠা", "send", "draft", "ড্রাফট", "compose",
                "তৈরি কর", "তৈরি করো", "বানাও", "বানিয়ে", "তৈরী", "দাও", "দিন", "দে", "dao", "din", "pathao", "likho",
            ).any { it in lower }
            if (smsVerbMatch) {
                val recipientAndBody = if (enPrefixParts != null) {
                    val rec = enPrefixParts.groupValues[1].trim()
                    if (rec.lowercase() in setOf("to", "for", "a", "an", "the", "da", "dao", "লিখো", "পাঠাও", "দাও")) {
                        extractSmsParts(cleaned)
                    } else {
                        rec to enPrefixParts.groupValues[2].trim()
                    }
                } else {
                    extractSmsParts(cleaned)
                }
                if (recipientAndBody.first.isNotBlank() && ContactResolver.isAmbiguousPronoun(recipientAndBody.first)) {
                    return null
                }
                if (recipientAndBody.first.isBlank() && lower in setOf("মেসেজ দাও", "ম্যাসেজ দাও", "sms দাও", "এসএমএস দাও", "message dao", "send message", "send sms")) {
                    return null
                }
                return ParsedOfflineCommand(
                    actionType = "SMS",
                    normalizedIntent = "DRAFT_SMS",
                    targetValue = recipientAndBody.first,
                    payloadText = recipientAndBody.second,
                    summaryBn = "মেসেজ খসড়া প্রস্তুত করা হয়েছে${if (recipientAndBody.first.isNotBlank()) " (${recipientAndBody.first})" else ""} — অনুমোদন ছাড়া পাঠানো হবে না।",
                    summaryEn = "Message draft prepared for review before sending.",
                    riskLevel = RiskLevel.MEDIUM,
                    steps = listOf("প্রাপক ও লেখা শনাক্ত", "খসড়া তৈরি", "Preview → Edit → Confirm"),
                )
            }
        }
        val tellSomeoneMatch = Regex("^(.+?)(?:কে|রে|\\s+ke|\\s+re)\\s+(?:বলো|বলে\\s+দাও|বলে\\s+দে|জানাও|জানিয়ে\\s+দাও|bolo|bole\\s+dao)\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (tellSomeoneMatch != null) {
            val rec = tellSomeoneMatch.groupValues[1].trim()
            val body = tellSomeoneMatch.groupValues[2].trim()
            if (rec.isNotBlank() && body.isNotBlank() &&
                rec.lowercase() !in setOf("আমাকে", "আমায়", "shubho", "শুভ", "shuvo") &&
                !ContactResolver.isAmbiguousPronoun(rec)
            ) {
                return ParsedOfflineCommand(
                    actionType = "SMS",
                    normalizedIntent = "DRAFT_SMS",
                    targetValue = rec,
                    payloadText = body,
                    summaryBn = "মেসেজ খসড়া প্রস্তুত করা হয়েছে ($rec) — অনুমোদন ছাড়া পাঠানো হবে না।",
                    summaryEn = "Message draft prepared for review before sending.",
                    riskLevel = RiskLevel.MEDIUM,
                    steps = listOf("প্রাপক ও লেখা শনাক্ত", "খসড়া তৈরি", "Preview → Edit → Confirm"),
                )
            }
        }
        return null
    }

    internal fun extractSmsParts(cleaned: String): Pair<String, String> {
        val mBn = Regex(
            "^(.+?)(?:কে|রে|\\s+ke|\\s+re)\\s+(?:একটা\\s+|একটি\\s+|এই\\s+|ekta\\s+)?(?:মেসেজ|ম্যাসেজ|টেক্সট|এসএমএস|message|text|sms)\\s*(?:লিখো|লিখে\\s+দাও|তৈরি\\s+কর|তৈরি\\s+করো|পাঠাও|দাও|দিন|দে|send\\s+করো|dao|din|de|pathao|likho)?\\s*(?:যে|বলে|je|bole)?\\s*(.*)$",
            RegexOption.IGNORE_CASE,
        ).find(cleaned)
        if (mBn != null) {
            return mBn.groupValues[1].trim() to mBn.groupValues[2].trim()
        }
        val mEn = Regex("^(?:send|write|draft|prepare|create)\\s+(?:an?\\s+)?(?:sms|message|text)\\s+(?:to|for)\\s+([^,:]+)[,:]?\\s*(?:saying|that)?\\s*(.*)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (mEn != null) {
            return mEn.groupValues[1].trim() to mEn.groupValues[2].trim()
        }
        val mEnPrefix = Regex("^(?:sms|message|text)\\s+([^\\s,:]+)\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (mEnPrefix != null) {
            return mEnPrefix.groupValues[1].trim() to mEnPrefix.groupValues[2].trim()
        }
        return "" to cleaned
    }

    fun extractCleanSearch(cleaned: String, lower: String): Pair<String, String>? {
        val searchVerbGroup = "(?:search koro|search করো|search|সার্চ করো|সার্চ|খুঁজে দাও|খোঁজো|খুঁজো)"
        val searchPrefixGroup = "(?:search for|search|সার্চ করো|সার্চ|খোঁজো|খুঁজো)"

        // Explicit Maps search ("ম্যাপে ধানমন্ডি খুঁজো", "search maps for Dhanmondi")
        val mapsPatterns = listOf(
            Regex("^(?:maps?|google maps?|ম্যাপে|ম্যাপস?\\s*এ)\\s+$searchPrefixGroup?\\s*(.+?)(?:\\s+$searchVerbGroup)?$", RegexOption.IGNORE_CASE),
        )
        for (p in mapsPatterns) {
            val m = p.find(cleaned)
            if (m != null && listOf("ম্যাপ", "maps").any { it in lower }) {
                val q = stripSearchNoise(m.groupValues[1])
                if (q.isNotBlank() && q.length <= 120) return "MAPS" to q
            }
        }

        // Explicit YouTube search ("YouTube-এ বাংলা গান খুঁজো")
        val ytPatterns = listOf(
            Regex("^(?:youtube|ইউটিউব|ইউটিউবে)(?:[-\\s]+এ)?\\s+$searchPrefixGroup\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:youtube|ইউটিউব|ইউটিউবে)(?:[-\\s]+এ)?\\s+(.+?)\\s+$searchVerbGroup$", RegexOption.IGNORE_CASE),
        )
        for (p in ytPatterns) {
            val m = p.find(cleaned)
            if (m != null) {
                val q = stripSearchNoise(m.groupValues[1])
                if (q.isNotBlank() && q.length <= 120) return "YOUTUBE" to q
            }
        }

        // Never hijack local phone/contact lookups ("আমার ফোনে রহিমকে খুঁজে দাও") into Google Web Search
        val hasExplicitWebChannel = listOf("google", "গুগল", "গুগলে", "youtube", "ইউটিউব", "ইউটিউবে", "ম্যাপ", "maps").any { it in lower }
        if (!hasExplicitWebChannel &&
            listOf("আমার ফোনে", "ফোনে ", "কন্টাক্টে", "কন্টাক্ট লিস্টে", "in my phone", "on my phone", "in contacts").any { it in lower }
        ) {
            return null
        }

        // Explicit Google / Web search ("Google-এ এই বিষয়টা Search করো", "google cricket score", "ঢাকার আবহাওয়া খুঁজো")
        val webPatterns = listOf(
            Regex("^(?:google|গুগল|গুগলে)(?:[-\\s]+এ)?\\s+$searchPrefixGroup\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:google|গুগল|গুগলে)(?:[-\\s]+এ)?\\s+(.+?)\\s+$searchVerbGroup$", RegexOption.IGNORE_CASE),
            Regex("^(?:web search|search for|search|সার্চ করো|খোঁজো|খুঁজো|find)\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(.+?)\\s+$searchVerbGroup$", RegexOption.IGNORE_CASE),
            Regex("^(?:google|গুগলে)\\s+(.+)$", RegexOption.IGNORE_CASE),
        )
        for (p in webPatterns) {
            val m = p.find(cleaned)
            if (m != null) {
                val rawGroup = m.groupValues[1].trim()
                val rawGroupLower = rawGroup.lowercase()
                val isBareGooglePrefix = p.pattern.startsWith("^(?:google|গুগলে)\\s+")
                val looksLikeGoogleAppLaunch = isBareGooglePrefix && (
                    listOf("maps", "chrome", "drive", "docs", "sheets", "meet", "photos", "play", "calendar", "translate", "keep").any { rawGroupLower.startsWith(it) } ||
                    listOf("খোলো", "খুলে দাও", "ওপেন", "চালু", "যাও", "open", "launch").any { rawGroupLower.endsWith(it) }
                )
                if (looksLikeGoogleAppLaunch) continue
                val q = stripSearchNoise(rawGroup)
                val qLower = q.lowercase()
                val blockedSearchTargets = setOf(
                    "এটা", "এইটা", "ওটা", "ওইটা", "সেটা", "এটি", "ওটি",
                    "eta", "eita", "ota", "oita", "seta", "it", "this", "that",
                    "কন্টাক্ট", "কনট্যাক্ট", "contact", "contacts", "নম্বর", "নাম্বার", "number",
                )
                if (q.isNotBlank() && q.length <= 120 && qLower !in blockedSearchTargets) {
                    return "WEB" to q
                }
            }
        }
        return null
    }

    private fun stripSearchNoise(raw: String): String = raw
        .trim()
        .replace(Regex("^(?:google|গুগল|গুগলে|youtube|ইউটিউব|ইউটিউবে|web|ওয়েবে|ম্যাপ|ম্যাপে)[-\\s]+(?:এ\\s+)?", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s+(?:সার্চ করো|সার্চ|খোঁজো|খুঁজো|খুঁজে দাও|search করো|search koro|search)$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^(?:আমার\\s+জন্য|amar\\s+jonno|এই\\s+বিষয়টা|এই\\s+বিষয়টি|বিষয়টা|জন্য|for\\s+me|for)\\s+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s+(?:for\\s+me|আমার\\s+জন্য|amar\\s+jonno)$", RegexOption.IGNORE_CASE), "")
        .trim(' ', ',', ':', '-', '।', '?')
}
