package com.example.core

/**
 * Honest, user-facing Capability Discovery inventory for Shuvo AI.
 * Lists ONLY capabilities genuinely implemented and backed by real code.
 */
object ShuvoCapabilityInventory {
    data class CapabilityGroup(
        val titleBn: String,
        val examplesBn: String,
        val limitationBn: String = "",
    )

    val groups: List<CapabilityGroup> = listOf(
        CapabilityGroup(
            titleBn = "অ্যাপ খোলা ও নেভিগেশন",
            examplesBn = "YouTube, Spotify, WhatsApp, Chrome, Maps, Camera, Gallery, Settings, Back, Home, Notifications",
            limitationBn = "Back/Notifications/Quick Settings/Lock/Screenshot-এ Accessibility অনুমতি প্রয়োজন।",
        ),
        CapabilityGroup(
            titleBn = "কল ও SMS খসড়া",
            examplesBn = "নাম বা নম্বরে ডায়ালার খোলা, দুই ধাপে SMS লেখা (প্রাপক → বার্তা), ইনকামিং SMS স্মার্ট রিপ্লাই",
            limitationBn = "কল ও SMS পাঠানোর আগে সবসময় আপনার অনুমোদন নেওয়া হয়; OTP/PIN/স্ক্যাম বার্তায় রিপ্লাই ব্লক থাকে।",
        ),
        CapabilityGroup(
            titleBn = "YouTube, মিডিয়া ও ভলিউম",
            examplesBn = "গান/ভিডিও সার্চ, Play/Pause/Stop/Next/Previous মিডিয়া সিগন্যাল, ভলিউম বাড়ানো/কমানো/%",
            limitationBn = "YouTube-এর ভেতরে সরাসরি কোনো নির্দিষ্ট ভিডিও 'play completed' হয়েছে তা নিশ্চিত করা যায় না।",
        ),
        CapabilityGroup(
            titleBn = "হিসাব, একক রূপান্তর ও সময়",
            examplesBn = "যোগ/বিয়োগ/গুণ/ভাগ, ডিসকাউন্ট, EMI, একক রূপান্তর, টাইমার, স্টপওয়াচ, অ্যালার্ম, বাংলা তারিখ",
        ),
        CapabilityGroup(
            titleBn = "খরচ, বাজেট, রিমাইন্ডার ও নোট",
            examplesBn = "খরচ লেখা, বাজেট সতর্কতা, শপিং লিস্ট, প্যাকিং লিস্ট, ভয়েস নোট, ফোকাস টাইমার",
        ),
        CapabilityGroup(
            titleBn = "একাধিক ধাপের কমান্ড ও নিরাপত্তা",
            examplesBn = "৫–৭+ ধাপের ধারাবাহিক কাজ, কনটেক্সট ফলো-আপ, স্ক্যাম চেক, PIN গার্ড, SOS কম্পোজার",
            limitationBn = "টাকা পাঠানো, ছবি/ফাইল ডিলিট বা পাসওয়ার্ড/ব্যাংকিং অ্যাপে অটো-ইনপুট নিরাপত্তার জন্য বন্ধ থাকে।",
        ),
    )

    fun isCapabilityQuestion(lower: String): Boolean {
        val norm = lower.replace(Regex("[।?.!]+"), " ").replace(Regex("\\s+"), " ").trim()
        return listOf(
            "তুমি কী কী করতে পারো",
            "তুমি কি কি করতে পারো",
            "তুমি কী করতে পারো",
            "তুমি কি করতে পারো",
            "কি কি করতে পারো",
            "কী কী করতে পারো",
            "কী করতে পারো",
            "কি করতে পারো",
            "তোমার কাজ কী",
            "তোমার কাজ কি",
            "what can you do",
            "what are your capabilities",
            "your capabilities",
            "list capabilities",
            "capabilities",
            "সাহায্য করো",
            "কিভাবে ব্যবহার করব",
            "কীভাবে ব্যবহার করব",
        ).any { norm == it || norm.contains(it) }
    }

    fun buildUserSummaryBn(): String = buildString {
        append("স্যার, আমি বাংলা, বাংলিশ ও ইংরেজিতে এই কাজগুলো করতে পারি: ")
        append("১) অ্যাপ খোলা ও নেভিগেশন (YouTube, Chrome, Maps, Settings, Back, Home), ")
        append("২) কল ডায়ালার, দুই ধাপের SMS খসড়া ও স্মার্ট রিপ্লাই, ")
        append("৩) মিডিয়া/ভলিউম কন্ট্রোল ও YouTube সার্চ, ")
        append("৪) গণিত, ডিসকাউন্ট, EMI, একক রূপান্তর, টাইমার ও অ্যালার্ম, ")
        append("৫) খরচ, শপিং লিস্ট, প্যাকিং লিস্ট, নোট ও ফোকাস টাইমার, ")
        append("৬) ৫–৭+ ধাপের ধারাবাহিক কমান্ড ও নিরাপত্তা যাচাই। ")
        append("টাকা পাঠানো, ফাইল ডিলিট, পাসওয়ার্ড/ব্যাংকিং অটো-ইনপুট এবং ব্যাকগ্রাউন্ডে গোপনে শোনা নিরাপত্তার জন্য বন্ধ থাকে।")
    }
}

enum class AppActionKind {
    OPEN, SEARCH, SELECT, PLAY, PAUSE, STOP, BACK, FORWARD,
    READ, WRITE, SEND, SHARE, COPY, PASTE, CALL, MESSAGE,
    REPLY, NOTIFICATION, APP_SPECIFIC,
}

enum class ActionSupportLevel(val labelBn: String) {
    SUPPORTED_INTENT("Intent দ্বারা সমর্থিত"),
    SUPPORTED_ACCESSIBILITY("Accessibility দ্বারা সমর্থিত (অনুমতি সাপেক্ষে)"),
    FALLBACK_ONLY("শুধু ফলোব্যাক / ম্যানুয়াল নিশ্চিতকরণ"),
    UNSUPPORTED("নিরাপত্তা বা Android সীমায় অসমর্থিত"),
}

data class AppActionCapability(
    val appKey: String,
    val displayName: String,
    val action: AppActionKind,
    val level: ActionSupportLevel,
    val methodNoteBn: String,
)

/**
 * Explicit capability inventory matrix across common Android apps and all 19 action kinds.
 * Prevents the assistant from ever claiming fake support for unsupported in-app actions.
 */
object UniversalAppActionMatrix {
    private val defaultBase: Map<AppActionKind, Pair<ActionSupportLevel, String>> = mapOf(
        AppActionKind.OPEN to (ActionSupportLevel.SUPPORTED_INTENT to "PackageManager launch intent"),
        AppActionKind.SEARCH to (ActionSupportLevel.FALLBACK_ONLY to "ওয়েব বা অ্যাপ সার্চ ইনটেন্ট"),
        AppActionKind.SELECT to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "Accessibility লেবেল ক্লিক (নিরাপদ অ্যাপে)"),
        AppActionKind.PLAY to (ActionSupportLevel.FALLBACK_ONLY to "মিডিয়া বাটন সিগন্যাল (সফল নিশ্চিত নয়)"),
        AppActionKind.PAUSE to (ActionSupportLevel.SUPPORTED_INTENT to "মিডিয়া পজ কী ইভেন্ট"),
        AppActionKind.STOP to (ActionSupportLevel.SUPPORTED_INTENT to "মিডিয়া স্টপ কী ইভেন্ট"),
        AppActionKind.BACK to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "Global Back অ্যাকশন"),
        AppActionKind.FORWARD to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "Accessibility স্ক্রল/ফরওয়ার্ড"),
        AppActionKind.READ to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "গোপনীয়তা-রেড্যাক্টেড স্ক্রিন রিড"),
        AppActionKind.WRITE to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "নন-পাসওয়ার্ড ইনপুট ফিল্ডে লেখা"),
        AppActionKind.SEND to (ActionSupportLevel.FALLBACK_ONLY to "কম্পোজার খুলে ব্যবহারকারীর অনুমোদনে পাঠানো"),
        AppActionKind.SHARE to (ActionSupportLevel.SUPPORTED_INTENT to "সিস্টেম Share/Photo Picker"),
        AppActionKind.COPY to (ActionSupportLevel.FALLBACK_ONLY to "ক্লিপবোর্ড অ্যাসিস্ট"),
        AppActionKind.PASTE to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "নন-সংবেদনশীল ফিল্ডে পেস্ট"),
        AppActionKind.CALL to (ActionSupportLevel.UNSUPPORTED to "শুধু Phone/Dialer অ্যাপে সমর্থিত"),
        AppActionKind.MESSAGE to (ActionSupportLevel.UNSUPPORTED to "শুধু SMS/মেসেজিং অ্যাপে সমর্থিত"),
        AppActionKind.REPLY to (ActionSupportLevel.FALLBACK_ONLY to "খসড়া তৈরি — নিজে থেকে পাঠানো হয় না"),
        AppActionKind.NOTIFICATION to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "নোটিফিকেশন প্যানেল খোলা"),
        AppActionKind.APP_SPECIFIC to (ActionSupportLevel.UNSUPPORTED to "অ্যাপভেদে ব্যক্তিগত API নেই"),
    )

    private val perAppOverrides: Map<String, Map<AppActionKind, Pair<ActionSupportLevel, String>>> = mapOf(
        "youtube" to mapOf(
            AppActionKind.SEARCH to (ActionSupportLevel.SUPPORTED_INTENT to "YouTube সার্চ ইনটেন্ট / ব্রাউজার ফলোব্যাক"),
            AppActionKind.PLAY to (ActionSupportLevel.FALLBACK_ONLY to "মিডিয়া Play সিগন্যাল — ভিডিও চালু নিশ্চিত করা যায় না"),
            AppActionKind.PAUSE to (ActionSupportLevel.SUPPORTED_INTENT to "মিডিয়া Pause সিগন্যাল"),
            AppActionKind.STOP to (ActionSupportLevel.SUPPORTED_INTENT to "মিডিয়া Stop সিগন্যাল"),
            AppActionKind.FORWARD to (ActionSupportLevel.SUPPORTED_INTENT to "মিডিয়া Fast-Forward সিগন্যাল"),
        ),
        "spotify" to mapOf(
            AppActionKind.SEARCH to (ActionSupportLevel.SUPPORTED_INTENT to "মিডিয়া সার্চ ইনটেন্ট"),
            AppActionKind.PLAY to (ActionSupportLevel.FALLBACK_ONLY to "মিডিয়া Play সিগন্যাল"),
            AppActionKind.PAUSE to (ActionSupportLevel.SUPPORTED_INTENT to "মিডিয়া Pause সিগন্যাল"),
        ),
        "chrome" to mapOf(
            AppActionKind.SEARCH to (ActionSupportLevel.SUPPORTED_INTENT to "ওয়েব সার্চ ব্রাউজার ইনটেন্ট"),
            AppActionKind.FORWARD to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "Accessibility স্ক্রল/নেভিগেশন"),
        ),
        "maps" to mapOf(
            AppActionKind.SEARCH to (ActionSupportLevel.SUPPORTED_INTENT to "geo:/Google Maps সার্চ ইনটেন্ট"),
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.SUPPORTED_INTENT to "রুট ও নেভিগেশন ইনটেন্ট"),
        ),
        "phone" to mapOf(
            AppActionKind.CALL to (ActionSupportLevel.SUPPORTED_INTENT to "ACTION_DIAL ডায়ালার প্রস্তুতি (অনুমোদন সাপেক্ষে)"),
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.UNSUPPORTED to "ডিফল্ট ডায়ালার ছাড়া অটো-রিসিভ/রিজেক্ট বন্ধ"),
        ),
        "messages" to mapOf(
            AppActionKind.MESSAGE to (ActionSupportLevel.SUPPORTED_INTENT to "ACTION_SENDTO SMS কম্পোজার"),
            AppActionKind.REPLY to (ActionSupportLevel.FALLBACK_ONLY to "স্মার্ট রিপ্লাই খসড়া — OTP/স্ক্যাম ব্লক থাকে"),
            AppActionKind.SEND to (ActionSupportLevel.FALLBACK_ONLY to "ব্যবহারকারীর অনুমোদনের পর কম্পোজার"),
        ),
        "gmail" to mapOf(
            AppActionKind.MESSAGE to (ActionSupportLevel.SUPPORTED_INTENT to "ইমেইল ড্রাফট ইনটেন্ট"),
            AppActionKind.REPLY to (ActionSupportLevel.FALLBACK_ONLY to "ইমেইল রিপ্লাই খসড়া"),
            AppActionKind.READ to (ActionSupportLevel.UNSUPPORTED to "গোপনে ইনবক্স পড়া বন্ধ থাকে"),
        ),
        "camera" to mapOf(
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.SUPPORTED_INTENT to "Photo/Video/Front/Rear মোড ইনটেন্ট"),
        ),
        "gallery" to mapOf(
            AppActionKind.SHARE to (ActionSupportLevel.SUPPORTED_INTENT to "জিরো-পারমিশন Photo Picker শেয়ার"),
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.UNSUPPORTED to "অটো ছবি ডিলিট নিরাপত্তার জন্য বন্ধ"),
        ),
        "whatsapp" to mapOf(
            AppActionKind.SEND to (ActionSupportLevel.FALLBACK_ONLY to "ব্যবহারকারীর অনুমোদনে শেয়ার/খসড়া"),
            AppActionKind.READ to (ActionSupportLevel.SUPPORTED_ACCESSIBILITY to "Accessibility অনুমতিতে রেড্যাক্টেড রিড"),
            AppActionKind.REPLY to (ActionSupportLevel.FALLBACK_ONLY to "খসড়া তৈরি — নিজে থেকে পাঠানো হয় না"),
        ),
        "calculator" to mapOf(
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.SUPPORTED_INTENT to "অ্যাপ খোলা + ইন-অ্যাপ নিরাপদ হিসাব ইঞ্জিন"),
        ),
        "clock" to mapOf(
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.SUPPORTED_INTENT to "Alarm / Timer / Stopwatch ইনটেন্ট"),
        ),
        "settings" to mapOf(
            AppActionKind.WRITE to (ActionSupportLevel.UNSUPPORTED to "সিস্টেম সেটিংস ও পাসওয়ার্ড ফিল্ডে অটো-এডিট বন্ধ"),
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.SUPPORTED_INTENT to "২০টি নির্দিষ্ট Settings শর্টকাট"),
        ),
        "files" to mapOf(
            AppActionKind.SHARE to (ActionSupportLevel.SUPPORTED_INTENT to "SAF ফাইল পিকার"),
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.UNSUPPORTED to "অটো ফাইল ডিলিট নিরাপত্তার জন্য বন্ধ"),
        ),
        "bkash" to mapOf(
            AppActionKind.READ to (ActionSupportLevel.UNSUPPORTED to "ব্যাংকিং/পেমেন্ট অ্যাপে স্ক্রিন রিড কঠোরভাবে বন্ধ"),
            AppActionKind.WRITE to (ActionSupportLevel.UNSUPPORTED to "ব্যাংকিং/পেমেন্ট অ্যাপে অটো-ইনপুট কঠোরভাবে বন্ধ"),
            AppActionKind.SELECT to (ActionSupportLevel.UNSUPPORTED to "ব্যাংকিং/পেমেন্ট অ্যাপে অটো-ক্লিক কঠোরভাবে বন্ধ"),
            AppActionKind.SEND to (ActionSupportLevel.UNSUPPORTED to "টাকা পাঠানো নিজে থেকে সম্পন্ন করা হয় না"),
            AppActionKind.APP_SPECIFIC to (ActionSupportLevel.UNSUPPORTED to "নিরাপত্তার কারণে ম্যানুয়াল যাচাই বাধ্যতামূলক"),
        ),
    )

    val supportedAppKeys: Set<String> = perAppOverrides.keys + setOf("facebook")

    fun capabilityOf(appKey: String, action: AppActionKind): AppActionCapability {
        val norm = appKey.trim().lowercase()
        val pair = perAppOverrides[norm]?.get(action) ?: defaultBase.getValue(action)
        return AppActionCapability(
            appKey = norm,
            displayName = norm.replaceFirstChar { it.uppercase() },
            action = action,
            level = pair.first,
            methodNoteBn = pair.second,
        )
    }

    fun inventoryForApp(appKey: String): List<AppActionCapability> =
        AppActionKind.entries.map { capabilityOf(appKey, it) }

    fun fullMatrix(): List<AppActionCapability> =
        supportedAppKeys.sorted().flatMap { inventoryForApp(it) }
}

/**
 * Honest YouTube workflow status formatter — NEVER claims "play completed" when Android
 * only opened YouTube search or dispatched a generic media-button fallback.
 */
object YouTubeWorkflowHelper {
    fun searchOutcomeNoteBn(query: String, openedApp: Boolean): String = if (openedApp) {
        "ইউটিউবে “$query” সার্চ খোলা হয়েছে। ভিডিওটি চালু হয়েছে কি না তা সরাসরি নিশ্চিত করা যায় না — প্রয়োজনে ভিডিওটি ট্যাপ করুন।"
    } else {
        "ইউটিউব অ্যাপ বা ব্রাউজার খোলা যায়নি — “$query” খোঁজা সম্ভব হয়নি।"
    }

    fun playbackFallbackNoteBn(action: String): String = when (action.uppercase()) {
        "PLAY", "RESUME" -> "মিডিয়া Play সিগন্যাল পাঠানো হয়েছে — সক্রিয় ভিডিও/গান থাকলে চালু হবে।"
        "PAUSE" -> "মিডিয়া Pause সিগন্যাল পাঠানো হয়েছে।"
        "STOP" -> "মিডিয়া Stop সিগন্যাল পাঠানো হয়েছে।"
        "NEXT" -> "পরবর্তী ভিডিও/গানের সিগন্যাল পাঠানো হয়েছে।"
        "PREVIOUS" -> "আগের ভিডিও/গানের সিগন্যাল পাঠানো হয়েছে।"
        else -> "মিডিয়া কন্ট্রোল সিগন্যাল পাঠানো হয়েছে।"
    }
}
