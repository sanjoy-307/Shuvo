package com.example.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import kotlin.math.min

/**
 * Root-level universal installed-app resolver supporting ALL installed launchable apps
 * across Bangla, English, Banglish, transliteration, typo-tolerant fuzzy matching,
 * consonant-skeleton matching, multi-hypothesis STT disambiguation, ComponentName
 * launch fallback, and Android system category fallbacks.
 */
data class InstalledAppEntry(
    val label: String,
    val packageName: String,
    val normalizedLabel: String,
    val normalizedPackage: String,
    val activityName: String = "",
    val isSystemApp: Boolean = false,
    val isLaunchable: Boolean = true,
)

data class AppMatchResult(
    val app: InstalledAppEntry,
    val score: Int, // 0..100
    val reason: String,
)

sealed interface AppLaunchOutcome {
    data class Launched(val appName: String, val packageName: String, val method: String) : AppLaunchOutcome
    data class NeedsAppName(val messageBn: String) : AppLaunchOutcome
    data class NotFound(val requestedName: String, val suggestion: String? = null) : AppLaunchOutcome
    data class Failed(val appName: String, val reason: String) : AppLaunchOutcome
}

object AppLauncherResolver {
    private const val TAG = "AppLauncherResolver"

    // Generic placeholder nouns that mean "an app" without specifying which app
    private val genericAppPlaceholders = setOf(
        "app", "the app", "this app", "that app", "my app", "an app", "a app", "any app", "an", "a",
        "ei app", "oi app", "ekta app", "kono app", "ota", "eta",
        "অ্যাপ", "অ্যাপটা", "অ্যাপটি", "এই অ্যাপ", "এই অ্যাপটা", "এই অ্যাপটি", "ওই অ্যাপ",
        "একটা অ্যাপ", "কোনো অ্যাপ", "একটা", "কোনো", "এক", "ওটা", "এটা",
        "কিছু একটা", "কিছু এক", "একটা কিছু", "যেকোনো একটা", "কোনো একটা", "kichu ekta",
    )

    // Common Bangla / Banglish phonetic aliases -> canonical Latin token
    private val aliasMap: Map<String, List<String>> = mapOf(
        "ইউটিউব" to listOf("youtube"),
        "উটিউব" to listOf("youtube"),
        "য়ুটিউব" to listOf("youtube"),
        "you tube" to listOf("youtube"),
        "utube" to listOf("youtube"),
        "utub" to listOf("youtube"),
        "u tube" to listOf("youtube"),
        "yutub" to listOf("youtube"),
        "youtob" to listOf("youtube"),
        "youtub" to listOf("youtube"),
        "youtbe" to listOf("youtube"),
        "yotube" to listOf("youtube"),
        "yt" to listOf("youtube"),
        "ক্যামেরা" to listOf("camera"),
        "camra" to listOf("camera"),
        "গ্যালারি" to listOf("gallery", "photos"),
        "গ্যালারী" to listOf("gallery", "photos"),
        "ফটো" to listOf("photos", "gallery"),
        "ফটোস" to listOf("photos", "gallery"),
        "ছবি" to listOf("photos", "gallery"),
        "ব্রাউজার" to listOf("chrome", "browser", "firefox", "edge", "brave"),
        "ক্রোম" to listOf("chrome"),
        "গুগল ক্রোম" to listOf("chrome"),
        "গুগল" to listOf("google"),
        "সেটিংস" to listOf("settings"),
        "সেটিং" to listOf("settings"),
        "সেটিংসে" to listOf("settings"),
        "ফোন" to listOf("phone", "dialer"),
        "ডায়ালার" to listOf("phone", "dialer"),
        "কল" to listOf("phone", "dialer"),
        "মেসেজ" to listOf("messages", "messaging", "sms"),
        "মেসেজেস" to listOf("messages", "messaging", "sms"),
        "এসএমএস" to listOf("messages", "messaging", "sms"),
        "কন্টাক্ট" to listOf("contacts"),
        "কন্টাক্টস" to listOf("contacts"),
        "কনট্যাক্ট" to listOf("contacts"),
        "নম্বর" to listOf("contacts"),
        "মিউজিক" to listOf("music", "spotify", "yt music"),
        "স্পটিফাই" to listOf("spotify"),
        "ম্যাপ" to listOf("maps", "google maps"),
        "ম্যাপস" to listOf("maps", "google maps"),
        "গুগল ম্যাপ" to listOf("maps", "google maps"),
        "হোয়াটসঅ্যাপ" to listOf("whatsapp"),
        "ওয়াটসঅ্যাপ" to listOf("whatsapp"),
        "হোয়াটস অ্যাপ" to listOf("whatsapp"),
        "whatsap" to listOf("whatsapp"),
        "watsap" to listOf("whatsapp"),
        "watsapp" to listOf("whatsapp"),
        "whatapp" to listOf("whatsapp"),
        "wa" to listOf("whatsapp"),
        "teligram" to listOf("telegram"),
        "telgram" to listOf("telegram"),
        "spotfy" to listOf("spotify"),
        "spoti" to listOf("spotify"),
        "pintrest" to listOf("pinterest"),
        "pinterst" to listOf("pinterest"),
        "instagrm" to listOf("instagram"),
        "insta" to listOf("instagram"),
        "ফেসবুক" to listOf("facebook"),
        "ফেস বুক" to listOf("facebook"),
        "fb" to listOf("facebook"),
        "মেসেঞ্জার" to listOf("messenger"),
        "ইনস্টাগ্রাম" to listOf("instagram"),
        "ইন্সটাগ্রাম" to listOf("instagram"),
        "insta" to listOf("instagram"),
        "টিকটক" to listOf("tiktok"),
        "টেলিগ্রাম" to listOf("telegram"),
        "ইমো" to listOf("imo"),
        "স্ন্যাপচ্যাট" to listOf("snapchat"),
        "বিকাশ" to listOf("bkash"),
        "নগদ" to listOf("nagad"),
        "রকেট" to listOf("rocket"),
        "উপায়" to listOf("upay"),
        "সেলফিন" to listOf("cellfin"),
        "প্লে স্টোর" to listOf("play store", "google play"),
        "প্লেস্টোর" to listOf("play store", "google play"),
        "জিমেইল" to listOf("gmail"),
        "ইমেইল" to listOf("gmail", "email", "outlook"),
        "ক্যালকুলেটর" to listOf("calculator"),
        "ক্যালেন্ডার" to listOf("calendar"),
        "ঘড়ি" to listOf("clock"),
        "ক্লক" to listOf("clock"),
        "অ্যালার্ম" to listOf("clock"),
        "ইউটিউব মিউজিক" to listOf("youtube music", "yt music"),
        "ফাইল" to listOf("files", "file manager"),
        "ফাইলস" to listOf("files", "file manager"),
        "ফাইল ম্যানেজার" to listOf("files", "file manager"),
        "নোট" to listOf("keep", "notes"),
        "নোটস" to listOf("keep", "notes"),
        "ড্রাইভ" to listOf("drive", "google drive"),
        "ডকস" to listOf("docs", "google docs"),
        "শিটস" to listOf("sheets", "google sheets"),
        "মিট" to listOf("meet", "google meet"),
        "জুম" to listOf("zoom"),
        "দারাজ" to listOf("daraz"),
        "ফুডপান্ডা" to listOf("foodpanda"),
        "উবার" to listOf("uber"),
        "পাঠাও" to listOf("pathao"),
        "নেটফ্লিক্স" to listOf("netflix"),
        "ক্যাপকাট" to listOf("capcut"),
        "ক্যানভা" to listOf("canva"),
        "টুইটার" to listOf("twitter", "x"),
        "লিঙ্কডইন" to listOf("linkedin"),
        "ডিসকর্ড" to listOf("discord"),
        "রেডিট" to listOf("reddit"),
        "পিন্টারেস্ট" to listOf("pinterest"),
        "পাবজি" to listOf("pubg"),
        "ফ্রি ফায়ার" to listOf("free fire"),
        "চ্যাটজিপিটি" to listOf("chatgpt"),
        "জেমিনি" to listOf("gemini"),
        "ট্রুকলার" to listOf("truecaller"),
        "শেয়ারইট" to listOf("shareit"),
        "ক্যামস্ক্যানার" to listOf("camscanner"),
        "ভিএলসি" to listOf("vlc"),
        "ডুওলিঙ্গো" to listOf("duolingo"),
        "নোশন" to listOf("notion"),
        "লাইট" to listOf("lite"),
        "বিজনেস" to listOf("business"),
        "মাইজিপি" to listOf("mygp"),
        "মাইবিএল" to listOf("mybl"),
        "মাইরবি" to listOf("myrobi"),
        "কোরআন" to listOf("quran"),
    )

    private val normalizedAliasMap: Map<String, List<String>> by lazy {
        val out = LinkedHashMap<String, MutableList<String>>(aliasMap.size * 2)
        aliasMap.forEach { (k, v) ->
            val nk = normalizeText(k)
            val list = out.getOrPut(nk) { mutableListOf() }
            v.forEach { target ->
                val nt = normalizeText(target)
                if (nt !in list) list.add(nt)
            }
            val nkCompact = nk.replace(" ", "")
            if (nkCompact != nk && nkCompact.length >= 2) {
                val cList = out.getOrPut(nkCompact) { mutableListOf() }
                v.forEach { target ->
                    val nt = normalizeText(target)
                    if (nt !in cList) cList.add(nt)
                }
            }
        }
        out
    }

    // General Bangla -> Latin phonetic table for ANY unseen Bangla-spoken third-party app name
    private val banglaPhoneticMap: Map<Char, String> = mapOf(
        'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u", 'ঊ' to "u",
        'ঋ' to "ri", 'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
        'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
        'চ' to "ch", 'ছ' to "ch", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "n",
        'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
        'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
        'প' to "p", 'ফ' to "f", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
        'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh", 'স' to "s", 'হ' to "h",
        'ড়' to "r", 'ঢ়' to "r", 'য়' to "y", 'ৎ' to "t", 'ং' to "ng", 'ঃ' to "h", 'ঁ' to "",
        'া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u", 'ৃ' to "ri",
        'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou", '্' to "",
    )

    // Secondary exact package ID fallback ONLY when label matching cannot find the app
    private val knownPackages: Map<String, List<String>> = mapOf(
        "youtube" to listOf("com.google.android.youtube", "app.revanced.android.youtube"),
        "chrome" to listOf("com.android.chrome"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "messenger" to listOf("com.facebook.orca", "com.facebook.mlite"),
        "instagram" to listOf("com.instagram.android"),
        "telegram" to listOf("org.telegram.messenger"),
        "spotify" to listOf("com.spotify.music"),
        "gmail" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "photos" to listOf("com.google.android.apps.photos"),
        "settings" to listOf("com.android.settings"),
        "play store" to listOf("com.android.vending"),
        "bkash" to listOf("com.bKash.customerapp"),
        "nagad" to listOf("com.konasl.nagad"),
        "rocket" to listOf("com.dbbl.mbs.apps.main"),
        "upay" to listOf("bd.com.upay.customer"),
        "cellfin" to listOf("com.ibbl.cellfin"),
    )

    fun isGenericAppPlaceholder(raw: String): Boolean {
        val cleaned = normalizeText(stripBanglaAndBanglishAffixes(raw))
        return cleaned.isBlank() || cleaned in genericAppPlaceholders
    }

    private const val APP_CACHE_TTL_MS = 60_000L
    @Volatile private var cachedInstalledApps: List<InstalledAppEntry> = emptyList()
    @Volatile private var cachedAppsTimestampMs: Long = 0L
    @Volatile private var cachedCapabilityIndex: InstalledAppCapabilityIndex = InstalledAppCapabilityIndex.EMPTY

    internal fun buildReverseAliasLookup(): Map<String, Set<String>> {
        val out = HashMap<String, MutableSet<String>>()
        aliasMap.forEach { (alias, targets) ->
            val normAlias = normalizeText(alias)
            targets.forEach { target ->
                val normTarget = normalizeText(target)
                out.getOrPut(normTarget) { linkedSetOf() }.add(normAlias)
                out.getOrPut(normTarget.replace(" ", "")) { linkedSetOf() }.add(normAlias)
            }
        }
        return out
    }

    fun getCachedCapabilityIndex(): InstalledAppCapabilityIndex = cachedCapabilityIndex

    fun buildCapabilityIndex(
        installedApps: List<InstalledAppEntry>,
        customAliases: Map<String, String> = emptyMap(),
    ): InstalledAppCapabilityIndex = InstalledAppCapabilityIndex.build(
        installedApps = installedApps,
        customAliases = customAliases,
    )

    fun invalidateAppCache() {
        cachedInstalledApps = emptyList()
        cachedAppsTimestampMs = 0L
        cachedCapabilityIndex = InstalledAppCapabilityIndex.EMPTY
    }

    fun queryInstalledLaunchableApps(context: Context, forceRefresh: Boolean = false): List<InstalledAppEntry> {
        val nowMs = System.currentTimeMillis()
        val cached = cachedInstalledApps
        if (!forceRefresh && cached.isNotEmpty() && nowMs - cachedAppsTimestampMs in 0L..APP_CACHE_TTL_MS) {
            return cached
        }
        return try {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            var resolved = queryIntentCompat(pm, launcherIntent, 0L)
            if (resolved.isEmpty()) {
                resolved = queryIntentCompat(pm, launcherIntent, PackageManager.MATCH_ALL.toLong())
            }
            val fresh = resolved
                .mapNotNull { info ->
                    val actInfo = info.activityInfo ?: return@mapNotNull null
                    val pkg = actInfo.packageName ?: return@mapNotNull null
                    val actName = actInfo.name.orEmpty()
                    val label = try {
                        info.loadLabel(pm).toString().trim()
                    } catch (_: Exception) {
                        pkg.substringAfterLast('.')
                    }
                    if (label.isBlank()) return@mapNotNull null
                    val flags = actInfo.applicationInfo?.flags ?: 0
                    val isSystem = (flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                    InstalledAppEntry(
                        label = label,
                        packageName = pkg,
                        normalizedLabel = normalizeText(label),
                        normalizedPackage = normalizeText(pkg.substringAfterLast('.')),
                        activityName = actName,
                        isSystemApp = isSystem,
                        isLaunchable = actName.isNotBlank(),
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
            if (fresh.isNotEmpty()) {
                cachedInstalledApps = fresh
                cachedAppsTimestampMs = nowMs
                cachedCapabilityIndex = InstalledAppCapabilityIndex.build(fresh, nowMs)
            }
            fresh
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query installed apps: ${e.message}")
            cached
        }
    }

    private fun queryIntentCompat(
        pm: PackageManager,
        intent: Intent,
        flags: Long,
    ) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags))
    } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(intent, flags.toInt())
    }

    /**
     * Guard verifying a raw utterance looks like a bare app-name request rather than
     * a negation, question, story, high-risk instruction, or multi-word sentence.
     */
    fun isSafeDirectAppQuery(rawQuery: String): Boolean {
        val norm = normalizeText(rawQuery)
        if (norm.length < 2) return false
        val tokens = norm.split(" ").filter { it.isNotBlank() }
        if (tokens.size > 4) return false
        if (rawQuery.contains('?')) return false
        if (!OfflineCommandParser.isSafeForDirectAppFallback(rawQuery)) return false
        return true
    }

    /**
     * Picks the best STT hypothesis among multiple RecognitionResults alternatives
     * by preferring one that parses as a known command or matches an installed app.
     * NEVER overrides an explicit negative/question utterance with a bare app name.
     */
    fun selectBestCommandHypothesis(
        alternatives: List<String>,
        installedApps: List<InstalledAppEntry>,
        customAliases: Map<String, String> = emptyMap(),
    ): String {
        val cleaned = alternatives.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return ""
        if (cleaned.size == 1) return cleaned.first()

        // If the recognizer's top hypothesis is explicitly negated/question/high-risk, trust it
        // rather than letting a shorter bare-app hypothesis hijack the user's intent.
        val top = cleaned.first()
        if (!OfflineCommandParser.isSafeForDirectAppFallback(top) && OfflineCommandParser.parse(top) == null) {
            return top
        }

        var bestText = top
        var bestScore = Int.MIN_VALUE

        cleaned.forEachIndexed { idx, candidate ->
            val parsed = OfflineCommandParser.parse(candidate)
            var score = (cleaned.size - idx) * 2 // preserve recognizer rank as tiebreaker
            if (parsed != null) {
                score += 40
                if (parsed.actionType == "OPEN_APP" && parsed.targetValue.isNotBlank()) {
                    val match = findBestMatch(parsed.targetValue, installedApps, customAliases = customAliases)
                    if (match != null) score += 100 + match.score
                } else if (parsed.actionType != "OPEN_APP") {
                    score += 60
                }
            } else if (isSafeDirectAppQuery(candidate)) {
                val bareMatch = findBestMatch(candidate, installedApps, minScore = 88, customAliases = customAliases)
                if (bareMatch != null) {
                    score += 90 + bareMatch.score
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestText = candidate
            }
        }
        return bestText
    }

    fun buildCandidateTerms(rawAppQuery: String): List<String> {
        val stripped = stripBanglaAndBanglishAffixes(rawAppQuery)
        val norm = normalizeText(stripped)
        if (norm.isBlank()) return emptyList()

        val candidates = linkedSetOf<String>()
        candidates.add(norm)
        normalizedAliasMap[norm]?.forEach { candidates.add(it) }

        val normCompact = norm.replace(" ", "")
        if (normCompact != norm) {
            normalizedAliasMap[normCompact]?.forEach { candidates.add(it) }
        }

        // Compose multi-word Bangla/mixed aliases token-by-token (e.g. "ইউটিউব মিউজিক" -> "youtube music")
        val tokens = norm.split(" ").filter { it.isNotBlank() }
        if (tokens.size >= 2) {
            val mappedTokens = tokens.map { tok ->
                normalizedAliasMap[tok]?.firstOrNull()
                    ?: if (tok.any { it in '\u0980'..'\u09FF' }) transliterateBanglaToLatin(tok) else tok
            }
            val joined = mappedTokens.joinToString(" ").trim()
            if (joined.isNotBlank()) {
                candidates.add(joined)
                candidates.add(joined.replace(" ", ""))
            }
        }

        if (stripped.any { it in '\u0980'..'\u09FF' }) {
            val latin = transliterateBanglaToLatin(stripped)
            if (latin.isNotBlank()) {
                candidates.add(latin)
                candidates.add(latin.replace(" ", ""))
            }
        }

        candidates.add(normCompact)
        return candidates.filter { it.length >= 2 }
    }

    fun findBestMatch(
        rawQuery: String,
        installedApps: List<InstalledAppEntry>,
        minScore: Int = 72,
        customAliases: Map<String, String> = emptyMap(),
    ): AppMatchResult? {
        if (installedApps.isEmpty() || isGenericAppPlaceholder(rawQuery)) return null
        val normCheck = normalizeText(rawQuery)
        if (normCheck.length < 2) return null

        // Highest priority: user-defined custom app alias (Feature #2)
        if (customAliases.isNotEmpty()) {
            val strippedCheck = normalizeText(stripBanglaAndBanglishAffixes(rawQuery))
            val mappedTarget = customAliases.entries.firstOrNull { (k, _) ->
                val nk = normalizeText(k)
                nk == normCheck || nk == strippedCheck
            }?.value
            if (!mappedTarget.isNullOrBlank()) {
                val targetNorm = normalizeText(mappedTarget)
                val targetApp = installedApps.firstOrNull {
                    it.packageName.equals(mappedTarget, ignoreCase = true) ||
                        it.normalizedLabel == targetNorm ||
                        it.label.equals(mappedTarget, ignoreCase = true)
                }
                if (targetApp != null) {
                    return AppMatchResult(targetApp, 100, "custom_user_alias")
                }
            }
        }

        val candidates = buildCandidateTerms(rawQuery)
        if (candidates.isEmpty()) return null

        val genericNoiseTokens = setOf("app", "apps", "pro", "lite", "hd", "new", "free", "plus", "mini", "home", "mobile", "android", "com", "org", "net", "google", "system", "the", "my", "this", "that")
        val effectiveMinScore = maxOf(minScore, 75)
        var best: AppMatchResult? = null
        var bestTiedDifferentPkg = false

        val queryHasBangla = rawQuery.any { it in '\u0980'..'\u09FF' }
        val strippedNormQuery = normalizeText(stripBanglaAndBanglishAffixes(rawQuery))
        val aliasDirectTargets = normalizedAliasMap[strippedNormQuery]
            ?.map { it.replace(" ", "") }
            ?.toSet()
            .orEmpty()

        for (app in installedApps) {
            if (!app.isLaunchable) continue
            val labelNorm = app.normalizedLabel
            val labelCompact = labelNorm.replace(" ", "")
            val labelTokens = labelNorm.split(" ").filter { it.isNotBlank() }
            val pkgTail = app.normalizedPackage
            val pkgSegments = app.packageName.lowercase().split('.').filter { it.length >= 4 && it !in genericNoiseTokens }
            val labelSkel = consonantSkeleton(labelCompact)

            // Secondary exact check against known package IDs
            for (cand in candidates) {
                val knownPkgs = knownPackages[cand].orEmpty()
                if (knownPkgs.any { it.equals(app.packageName, ignoreCase = true) }) {
                    return AppMatchResult(app, 100, "exact_known_package")
                }
            }

            var appBestScore = 0
            for (cand in candidates) {
                val candCompact = cand.replace(" ", "")
                val candTokens = cand.split(" ").filter { it.isNotBlank() }
                val candSkel = consonantSkeleton(candCompact)
                val isOnlyGenericNoise = candTokens.all { it in genericNoiseTokens } || candCompact in genericNoiseTokens
                val isExplicitAliasHit = candCompact in aliasDirectTargets
                val score = when {
                    isOnlyGenericNoise && !isExplicitAliasHit -> 0
                    labelNorm == cand || labelCompact == candCompact -> 100
                    pkgTail == candCompact && candCompact.length >= 3 -> 96
                    candTokens.size == 1 && candCompact.length >= 3 && labelTokens.any { it == candCompact } -> 92
                    cand.length >= 4 && cand !in genericNoiseTokens &&
                        (labelTokens.size >= 2 && labelNorm.startsWith("$cand ")) -> 88
                    candCompact.length >= 5 && pkgSegments.any { it == candCompact } -> 86
                    candTokens.size >= 2 && labelNorm.startsWith(cand) && labelNorm.length <= cand.length + 10 -> 86
                    else -> {
                        // Strict typo tolerance ONLY: never guess unrelated fake app names!
                        val minFuzzyLen = if (isExplicitAliasHit) 3 else 5
                        if (candCompact.length < minFuzzyLen || labelCompact.length < 4) {
                            0
                        } else {
                            val distLabel = levenshtein(candCompact, labelCompact)
                            val distPkg = levenshtein(candCompact, pkgTail)
                            val maxAllowedDist = when {
                                maxOf(candCompact.length, labelCompact.length) <= 6 -> 1
                                maxOf(candCompact.length, labelCompact.length) <= 10 -> 2
                                else -> 2
                            }
                            val simLabel = if (distLabel <= maxAllowedDist) similarityPercent(candCompact, labelCompact) else 0
                            val simPkg = if (distPkg <= maxAllowedDist && pkgTail.length >= 4) similarityPercent(candCompact, pkgTail) else 0
                            val simSkel = if (distLabel <= maxAllowedDist + 1 && candSkel.length >= 4 && labelSkel.length >= 4 && candSkel == labelSkel) {
                                (similarityPercent(candCompact, labelCompact) + 10).coerceAtMost(90)
                            } else 0
                            val bestSim = maxOf(simLabel, simPkg, simSkel)
                            // Guard against cross-meaning words with different initial char
                            val diffFirstChar = labelCompact.isNotEmpty() && candCompact.isNotEmpty() &&
                                candCompact[0] != labelCompact[0] &&
                                !isExplicitAliasHit
                            when {
                                diffFirstChar && queryHasBangla && bestSim < 92 -> 0
                                diffFirstChar && candCompact.length <= 7 && bestSim < 88 -> 0
                                bestSim >= effectiveMinScore -> bestSim
                                else -> 0
                            }
                        }
                    }
                }
                if (score > appBestScore) appBestScore = score
            }
            if (appBestScore > 0) {
                val currentBestScore = best?.score ?: 0
                if (appBestScore > currentBestScore) {
                    best = AppMatchResult(
                        app = app,
                        score = appBestScore,
                        reason = when {
                            appBestScore >= 92 -> "exact_or_token"
                            appBestScore >= 86 -> "segment_or_prefix"
                            else -> "strict_typo_fuzzy"
                        }
                    )
                    bestTiedDifferentPkg = false
                } else if (appBestScore == currentBestScore &&
                    best != null &&
                    !best.app.packageName.equals(app.packageName, ignoreCase = true)
                ) {
                    bestTiedDifferentPkg = true
                }
            }
        }
        val finalBest = best?.takeIf { it.score >= effectiveMinScore } ?: return null
        // Never silently pick an arbitrary app when multiple distinct packages tie on a non-exact match
        if (bestTiedDifferentPkg && finalBest.score < 100) return null
        return finalBest
    }

    fun resolveAndLaunch(
        context: Context,
        rawTarget: String,
        customAliases: Map<String, String> = emptyMap(),
    ): AppLaunchOutcome {
        if (isGenericAppPlaceholder(rawTarget)) {
            return AppLaunchOutcome.NeedsAppName("কোন অ্যাপটি খুলতে চান? অনুগ্রহ করে অ্যাপের নাম বলুন বা লিখুন।")
        }

        val cleaned = stripBanglaAndBanglishAffixes(rawTarget).trim()
        if (cleaned.isBlank()) {
            return AppLaunchOutcome.NeedsAppName("কোন অ্যাপটি খুলতে চান? অনুগ্রহ করে অ্যাপের নাম বলুন বা লিখুন।")
        }

        val installed = queryInstalledLaunchableApps(context)
        val sameAsRaw = cleaned.equals(rawTarget.trim(), ignoreCase = false)
        var match = findBestMatch(rawTarget, installed, customAliases = customAliases)
            ?: if (!sameAsRaw) findBestMatch(cleaned, installed, customAliases = customAliases) else null
        if (match == null) {
            val freshInstalled = queryInstalledLaunchableApps(context, forceRefresh = true)
            match = findBestMatch(rawTarget, freshInstalled, customAliases = customAliases)
                ?: if (!sameAsRaw) findBestMatch(cleaned, freshInstalled, customAliases = customAliases) else null
        }
        if (match != null) {
            val outcome = launchAppEntry(context, match.app)
            if (outcome is AppLaunchOutcome.Launched) return outcome
            // Cache might hold a recently uninstalled app — refresh once and verify
            val freshInstalled = queryInstalledLaunchableApps(context, forceRefresh = true)
            val refreshedMatch = findBestMatch(rawTarget, freshInstalled, customAliases = customAliases)
                ?: if (!sameAsRaw) findBestMatch(cleaned, freshInstalled, customAliases = customAliases) else null
            if (refreshedMatch == null) {
                return AppLaunchOutcome.NotFound(cleaned)
            }
            if (refreshedMatch.app.packageName != match.app.packageName) {
                return launchAppEntry(context, refreshedMatch.app)
            }
            return outcome
        }

        // Direct custom alias package lookup fallback (handles scoped visibility quirks on OEM devices)
        if (customAliases.isNotEmpty()) {
            val rawNorm = normalizeText(rawTarget)
            val cleanedNorm = normalizeText(cleaned)
            val aliasTarget = customAliases.entries.firstOrNull { (k, _) ->
                val nk = normalizeText(k)
                nk == rawNorm || nk == cleanedNorm
            }?.value
            if (!aliasTarget.isNullOrBlank() && aliasTarget.contains('.')) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(aliasTarget)
                if (launchIntent != null) {
                    return startLaunchIntent(context, cleaned, aliasTarget, launchIntent, "custom_alias_direct")
                }
            }
        }

        // Secondary direct package lookup (handles scoped visibility quirks on OEM devices)
        val candidates = buildCandidateTerms(cleaned)
        for (cand in candidates) {
            val pkgs = knownPackages[cand].orEmpty()
            for (pkg in pkgs) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    return startLaunchIntent(context, cleaned, pkg, launchIntent, "known_package_direct")
                }
            }
            // ZERO-WRONG-ACTION LAW: Never silently open Chrome/browser via https://www.youtube.com
            // when the YouTube app is NOT installed on the device. Return honest NotFound instead.
        }

        // Android system category fallbacks for core built-in apps
        val catResult = tryLaunchBySystemCategory(context, candidates)
        if (catResult != null) return catResult

        // Suggest closest partial candidate (score 52..71)
        val suggestion = installed
            .mapNotNull { app ->
                val maxSim = candidates.maxOfOrNull { cand ->
                    similarityPercent(cand.replace(" ", ""), app.normalizedLabel.replace(" ", ""))
                } ?: 0
                if (maxSim >= 52) app.label to maxSim else null
            }
            .maxByOrNull { it.second }
            ?.first

        return AppLaunchOutcome.NotFound(cleaned, suggestion)
    }

    fun launchAppEntry(context: Context, app: InstalledAppEntry): AppLaunchOutcome {
        val pmIntent = context.packageManager.getLaunchIntentForPackage(app.packageName)
        if (pmIntent != null) {
            val res = startLaunchIntent(context, app.label, app.packageName, pmIntent, "package_manager")
            if (res is AppLaunchOutcome.Launched) return res
        }
        // ComponentName fallback for OEM devices / dual apps where getLaunchIntentForPackage returns null
        if (app.activityName.isNotBlank()) {
            val explicit = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(app.packageName, app.activityName)
            }
            return startLaunchIntent(context, app.label, app.packageName, explicit, "explicit_component")
        }
        return AppLaunchOutcome.Failed(app.label, "এই অ্যাপটি সরাসরি চালু করার অনুমতি বা লঞ্চার অ্যাক্টিভিটি পাওয়া যায়নি।")
    }

    private fun tryLaunchBySystemCategory(context: Context, candidates: List<String>): AppLaunchOutcome? {
        // Only generic category nouns map to Android system categories — NEVER substitute
        // a different app when the user requested a specific missing third-party brand (e.g. Spotify/Chrome/Gmail).
        val mappings = listOf(
            setOf("camera") to Pair("Camera", Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
            setOf("gallery", "photos") to Pair("Gallery", Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)),
            setOf("browser") to Pair("Browser", Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)),
            setOf("settings") to Pair("Settings", Intent(Settings.ACTION_SETTINGS)),
            setOf("contacts") to Pair("Contacts", Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS)),
            setOf("messages", "messaging", "sms") to Pair("Messages", Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)),
            setOf("music") to Pair("Music", Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)),
            setOf("phone", "dialer") to Pair("Phone", Intent(Intent.ACTION_DIAL)),
            setOf("maps") to Pair("Maps", Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))),
            setOf("calculator") to Pair("Calculator", Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)),
            setOf("calendar") to Pair("Calendar", Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)),
            setOf("email") to Pair("Email", Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)),
        )
        for ((keys, pair) in mappings) {
            if (candidates.any { it in keys }) {
                val intent = pair.second.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                if (tryStart(context, intent)) {
                    return AppLaunchOutcome.Launched(pair.first, "system.${pair.first.lowercase()}", "system_intent")
                }
            }
        }
        return null
    }

    private fun startLaunchIntent(
        context: Context,
        label: String,
        packageName: String,
        intent: Intent,
        method: String,
    ): AppLaunchOutcome {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return if (tryStart(context, intent)) {
            AppLaunchOutcome.Launched(label, packageName, method)
        } else {
            AppLaunchOutcome.Failed(label, "$label চালু করতে সিস্টেম বাধা দিয়েছে বা অ্যাপটি অনুপলব্ধ।")
        }
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        Log.w(TAG, "Launch failed for ${intent.action}/${intent.data}/${intent.component}: ${e.message}")
        false
    }

    fun normalizeText(input: String): String = input
        .lowercase()
        .replace("\u09AF\u09BC", "\u09DF") // য় (decomposed -> precomposed)
        .replace("\u09A1\u09BC", "\u09DC") // ড়
        .replace("\u09A2\u09BC", "\u09DD") // ঢ়
        .replace(Regex("[\u200C\u200D]"), "")
        .replace(Regex("[.,!?।:;'\"()\\[\\]{}\\-_]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun stripBanglaPostpositions(raw: String): String = stripBanglaAndBanglishAffixes(raw)

    fun stripBanglaAndBanglishAffixes(raw: String): String {
        var s = raw.trim().replace(Regex("\\s+"), " ")
        // Leading determiners / possessives ("the YouTube", "my WhatsApp", "ei Facebook", "এই ইউটিউব")
        s = s.replace(Regex("^(?:the|my|this|that|ei|oi|amar|এই|ওই|আমার)\\s+", RegexOption.IGNORE_CASE), "")
        // Trailing Banglish / English nouns & postpositions ("YouTube app ta", "chrome e", "whatsapp ta", "bkash er")
        var prev: String
        do {
            prev = s
            s = s.replace(Regex("\\s+(?:app|apps|ta|ti|te|er|ke|e|অ্যাপ|অ্যাপটা|অ্যাপটি|টা|টি|তে|এর|কে|এ)$", RegexOption.IGNORE_CASE), "").trim()
        } while (s != prev && s.length >= 2)
        // Attached Bangla case markers ("ইউটিউবে" -> "ইউটিউব", "ফেসবুকটা" -> "ফেসবুক", "ইউটিউবটাটা" -> "ইউটিউব")
        var attachedPrev: String
        var attachedGuard = 0
        do {
            attachedPrev = s
            val candidate = s.replace(Regex("(গুলো|টার|টির|এ|তে|টা|টি|কে)$"), "")
            if (candidate.length >= 2) s = candidate
            attachedGuard++
        } while (s != attachedPrev && attachedGuard < 3)
        if (s.endsWith("ে") && s.length > 2) {
            s = s.dropLast(1)
        }
        return s.trim()
    }

    fun transliterateBanglaToLatin(text: String): String {
        val pre = text
            .replace("\u09A1\u09BC", "r") // ড়
            .replace("\u09A2\u09BC", "r") // ঢ়
            .replace("\u09AF\u09BC", "y") // য়
            .replace("\u09CD\u09AF", "y") // ্য (ya-phala)
            .replace("\u09CD\u09B0", "r") // ্র (ra-phala)
        val sb = StringBuilder(pre.length * 2)
        for (ch in pre) {
            val mapped = banglaPhoneticMap[ch]
            if (mapped != null) sb.append(mapped)
            else if (ch.isLetterOrDigit() || ch == ' ') sb.append(ch.lowercaseChar())
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun consonantSkeleton(s: String): String = s
        .replace(Regex("[aeiouy]"), "")
        .replace(Regex("(.)\\1+"), "$1")

    private fun similarityPercent(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 100
        val dist = levenshtein(a, b)
        val maxLen = maxOf(a.length, b.length)
        return (((maxLen - dist).toFloat() / maxLen) * 100f).toInt().coerceIn(0, 100)
    }

    private fun levenshtein(a: String, b: String): Int {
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
