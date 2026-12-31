package com.example.core

/**
 * Structured capability entry for an installed Android launchable app.
 * Built once when the app inventory changes and queried in O(1) per command.
 */
data class IndexedAppCapability(
    val entry: InstalledAppEntry,
    val compactLabel: String,
    val pkgTail: String,
    val aliases: Set<String>,
    val isSystemApp: Boolean,
    val isLaunchable: Boolean,
    val supportedShuvoActions: Set<String>,
    val knownCapabilities: Set<String>,
)

data class AppCapabilityIndexStats(
    val version: Long,
    val indexedAtMs: Long,
    val totalCount: Int,
    val systemAppCount: Int,
    val userAppCount: Int,
    val aliasEntryCount: Int,
)

/**
 * Immutable, thread-safe local index of installed launchable apps and their
 * Shuvo-supported actions/capabilities. Prevents rescanning or re-normalizing
 * the full app list on every voice command.
 */
class InstalledAppCapabilityIndex private constructor(
    val apps: List<IndexedAppCapability>,
    val stats: AppCapabilityIndexStats,
    private val byPackage: Map<String, IndexedAppCapability>,
    private val byExactLabel: Map<String, List<IndexedAppCapability>>,
    private val byCompactLabel: Map<String, List<IndexedAppCapability>>,
    private val byPkgTail: Map<String, List<IndexedAppCapability>>,
    private val byKnownAlias: Map<String, List<IndexedAppCapability>>,
) {
    /**
     * Exact O(1) lookup against package name, normalized label, compact label,
     * package tail, or curated alias — NEVER performs loose fuzzy guessing.
     */
    fun lookupExactOrAlias(
        query: String,
        customAliases: Map<String, String> = emptyMap(),
    ): AppMatchResult? {
        if (apps.isEmpty() || AppLauncherResolver.isGenericAppPlaceholder(query)) return null
        val norm = AppLauncherResolver.normalizeText(query)
        val stripped = AppLauncherResolver.normalizeText(AppLauncherResolver.stripBanglaAndBanglishAffixes(query))
        if (norm.length < 2 && stripped.length < 2) return null

        // 1. User-defined custom alias (highest authority)
        if (customAliases.isNotEmpty()) {
            val mappedTarget = customAliases.entries.firstOrNull { (k, _) ->
                val nk = AppLauncherResolver.normalizeText(k)
                nk == norm || nk == stripped
            }?.value
            if (!mappedTarget.isNullOrBlank()) {
                byPackage[mappedTarget.lowercase()]?.let {
                    return AppMatchResult(it.entry, 100, "custom_user_alias")
                }
                val tNorm = AppLauncherResolver.normalizeText(mappedTarget)
                byExactLabel[tNorm]?.singleOrNull()?.let {
                    return AppMatchResult(it.entry, 100, "custom_user_alias")
                }
            }
        }

        // 2. Exact package name lookup
        byPackage[query.trim().lowercase()]?.let {
            return AppMatchResult(it.entry, 100, "exact_package")
        }

        // 3. Exact normalized label (if unambiguous)
        for (term in listOf(norm, stripped).distinct()) {
            if (term.length < 2) continue
            val exactHits = byExactLabel[term]
            if (exactHits != null && exactHits.size == 1) {
                return AppMatchResult(exactHits.first().entry, 100, "exact_label_index")
            }
            val compactTerm = term.replace(" ", "")
            val compactHits = byCompactLabel[compactTerm]
            if (compactHits != null && compactHits.size == 1) {
                return AppMatchResult(compactHits.first().entry, 100, "compact_label_index")
            }
            val aliasHits = byKnownAlias[term] ?: byKnownAlias[compactTerm]
            if (aliasHits != null && aliasHits.size == 1) {
                return AppMatchResult(aliasHits.first().entry, 98, "alias_index")
            }
            val tailHits = byPkgTail[compactTerm]
            if (tailHits != null && tailHits.size == 1 && compactTerm.length >= 3) {
                return AppMatchResult(tailHits.first().entry, 96, "package_tail_index")
            }
        }
        return null
    }

    fun findByPackage(packageName: String): IndexedAppCapability? =
        byPackage[packageName.trim().lowercase()]

    fun hasPackage(packageName: String): Boolean =
        byPackage.containsKey(packageName.trim().lowercase())

    fun capabilitiesForPackage(packageName: String): Set<String> =
        byPackage[packageName.trim().lowercase()]?.knownCapabilities.orEmpty()

    companion object {
        @Volatile private var versionCounter: Long = 0L

        val EMPTY = build(emptyList(), indexedAtMs = 0L)

        fun build(
            installedApps: List<InstalledAppEntry>,
            indexedAtMs: Long = System.currentTimeMillis(),
            customAliases: Map<String, String> = emptyMap(),
        ): InstalledAppCapabilityIndex {
            val byPkg = HashMap<String, IndexedAppCapability>(installedApps.size * 2 + 1)
            val byLabel = HashMap<String, MutableList<IndexedAppCapability>>()
            val byCompact = HashMap<String, MutableList<IndexedAppCapability>>()
            val byTail = HashMap<String, MutableList<IndexedAppCapability>>()
            val byAlias = HashMap<String, MutableList<IndexedAppCapability>>()

            val reverseKnownAliases = AppLauncherResolver.buildReverseAliasLookup()
            val reverseCustomAliases = HashMap<String, MutableSet<String>>()
            customAliases.forEach { (alias, target) ->
                val normTarget = AppLauncherResolver.normalizeText(target)
                val normAlias = AppLauncherResolver.normalizeText(alias)
                if (normAlias.length >= 2) {
                    reverseCustomAliases.getOrPut(target.trim().lowercase()) { linkedSetOf() }.add(normAlias)
                    reverseCustomAliases.getOrPut(normTarget) { linkedSetOf() }.add(normAlias)
                }
            }

            val indexedList = ArrayList<IndexedAppCapability>(installedApps.size)
            var sysCount = 0
            var userCount = 0
            var totalAliasCount = 0

            for (entry in installedApps) {
                val pkgLower = entry.packageName.lowercase()
                val labelNorm = entry.normalizedLabel.ifBlank { AppLauncherResolver.normalizeText(entry.label) }
                val compactLabel = labelNorm.replace(" ", "")
                val pkgTail = entry.normalizedPackage.ifBlank {
                    AppLauncherResolver.normalizeText(entry.packageName.substringAfterLast('.'))
                }
                val aliases = linkedSetOf<String>()
                reverseKnownAliases[labelNorm]?.let { aliases.addAll(it) }
                reverseKnownAliases[compactLabel]?.let { aliases.addAll(it) }
                reverseKnownAliases[pkgTail]?.let { aliases.addAll(it) }
                reverseCustomAliases[pkgLower]?.let { aliases.addAll(it) }
                reverseCustomAliases[labelNorm]?.let { aliases.addAll(it) }

                val (actions, caps) = inferCapabilities(pkgLower, labelNorm)
                val cap = IndexedAppCapability(
                    entry = entry,
                    compactLabel = compactLabel,
                    pkgTail = pkgTail,
                    aliases = aliases,
                    isSystemApp = entry.isSystemApp,
                    isLaunchable = entry.isLaunchable,
                    supportedShuvoActions = actions,
                    knownCapabilities = caps,
                )
                indexedList.add(cap)
                if (entry.isSystemApp) sysCount++ else userCount++
                totalAliasCount += aliases.size

                if (entry.isLaunchable) {
                    byPkg[pkgLower] = cap
                    if (labelNorm.isNotBlank()) byLabel.getOrPut(labelNorm) { mutableListOf() }.add(cap)
                    if (compactLabel.isNotBlank()) byCompact.getOrPut(compactLabel) { mutableListOf() }.add(cap)
                    if (pkgTail.isNotBlank()) byTail.getOrPut(pkgTail) { mutableListOf() }.add(cap)
                    for (al in aliases) {
                        if (al.length >= 2) {
                            byAlias.getOrPut(al) { mutableListOf() }.add(cap)
                            val alCompact = al.replace(" ", "")
                            if (alCompact != al && alCompact.length >= 2) {
                                byAlias.getOrPut(alCompact) { mutableListOf() }.add(cap)
                            }
                        }
                    }
                }
            }

            val nextVersion = ++versionCounter
            return InstalledAppCapabilityIndex(
                apps = indexedList,
                stats = AppCapabilityIndexStats(
                    version = nextVersion,
                    indexedAtMs = indexedAtMs,
                    totalCount = indexedList.size,
                    systemAppCount = sysCount,
                    userAppCount = userCount,
                    aliasEntryCount = totalAliasCount,
                ),
                byPackage = byPkg,
                byExactLabel = byLabel,
                byCompactLabel = byCompact,
                byPkgTail = byTail,
                byKnownAlias = byAlias,
            )
        }

        private fun inferCapabilities(pkgLower: String, labelNorm: String): Pair<Set<String>, Set<String>> {
            val actions = linkedSetOf("OPEN_APP")
            val caps = linkedSetOf("LAUNCH")
            when {
                "youtube" in pkgLower || labelNorm == "youtube" -> {
                    actions.add("WEB_SEARCH")
                    caps.addAll(listOf("VIDEO", "MEDIA_SEARCH", "PLAYBACK"))
                }
                "whatsapp" in pkgLower || "telegram" in pkgLower || "messenger" in pkgLower || "imo" in pkgLower -> {
                    caps.addAll(listOf("MESSAGING", "CHAT"))
                }
                "messaging" in pkgLower || "mms" in pkgLower || labelNorm == "messages" -> {
                    actions.addAll(listOf("OPEN_MESSAGES", "SMS"))
                    caps.addAll(listOf("SMS", "MESSAGING"))
                }
                "dialer" in pkgLower || "contacts" in pkgLower || labelNorm in setOf("phone", "contacts") -> {
                    actions.addAll(listOf("CALL", "OPEN_CONTACTS", "CALL_LOG"))
                    caps.addAll(listOf("CALL", "CONTACTS"))
                }
                "camera" in pkgLower || "camera" in labelNorm -> {
                    actions.add("OPEN_CAMERA")
                    caps.addAll(listOf("CAMERA", "PHOTO", "VIDEO"))
                }
                "photos" in pkgLower || "gallery" in pkgLower || "gallery" in labelNorm -> {
                    actions.add("OPEN_GALLERY")
                    caps.addAll(listOf("GALLERY", "PHOTOS"))
                }
                "chrome" in pkgLower || "firefox" in pkgLower || "browser" in pkgLower || "brave" in pkgLower -> {
                    actions.addAll(listOf("OPEN_BROWSER", "WEB_SEARCH"))
                    caps.addAll(listOf("BROWSER", "WEB_SEARCH"))
                }
                "settings" in pkgLower || labelNorm == "settings" -> {
                    actions.add("OPEN_SETTINGS")
                    caps.add("SYSTEM_SETTINGS")
                }
                "maps" in pkgLower || labelNorm == "maps" || labelNorm == "google maps" -> {
                    actions.add("MAPS")
                    caps.addAll(listOf("NAVIGATION", "MAPS"))
                }
                "spotify" in pkgLower || "music" in pkgLower || "vlc" in pkgLower -> {
                    actions.addAll(listOf("OPEN_MUSIC", "MEDIA_CONTROL"))
                    caps.addAll(listOf("MUSIC", "MEDIA"))
                }
                "gm" in pkgLower.split('.') || "outlook" in pkgLower || "email" in labelNorm || "gmail" in labelNorm -> {
                    actions.addAll(listOf("OPEN_EMAIL", "EMAIL"))
                    caps.add("EMAIL")
                }
                "calendar" in pkgLower || "calendar" in labelNorm -> {
                    actions.addAll(listOf("OPEN_CALENDAR", "CALENDAR_EVENT"))
                    caps.add("CALENDAR")
                }
                "calculator" in pkgLower || "calculator" in labelNorm -> {
                    actions.addAll(listOf("OPEN_CALCULATOR", "CALCULATE"))
                    caps.add("CALCULATOR")
                }
                "clock" in pkgLower || "alarm" in pkgLower || labelNorm == "clock" -> {
                    actions.addAll(listOf("ALARM", "TIMER", "STOPWATCH"))
                    caps.addAll(listOf("CLOCK", "ALARM", "TIMER"))
                }
                "files" in pkgLower || "documents" in pkgLower || "filemanager" in pkgLower -> {
                    actions.add("OPEN_FILES")
                    caps.add("FILES")
                }
                "bkash" in pkgLower || "nagad" in pkgLower || "upay" in pkgLower || "cellfin" in pkgLower || "dbbl" in pkgLower -> {
                    caps.addAll(listOf("FINANCIAL", "REQUIRES_USER_CONFIRMATION"))
                }
            }
            return actions to caps
        }
    }
}
