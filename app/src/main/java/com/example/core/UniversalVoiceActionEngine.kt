package com.example.core

import com.example.accessibility.AccessibilitySafetyGuard

enum class UniversalCapabilityDomain(val labelBn: String) {
    SYSTEM("সিস্টেম ফাংশন"),
    COMMUNICATION("যোগাযোগ ও বার্তা"),
    MEDIA("মিডিয়া ও অডিও"),
    NAVIGATION("নেভিগেশন ও ম্যাপ"),
    FILES_AND_DATA("ফাইল ও ডাটা"),
    PRODUCTIVITY("প্রোডাক্টিভিটি ও নোট"),
    BROWSER_AND_SEARCH("ব্রাউজার ও সার্চ"),
    CAMERA_AND_PHOTOS("ক্যামেরা ও গ্যালারি"),
    UTILITY("ইউটিলিটি ও হিসাব"),
    ACCESSIBILITY_UI("অ্যাক্সেসিবিলিটি নেভিগেশন"),
    CUSTOM_APP("এক্সটেনসিবল কাস্টম অ্যাপ"),
}

enum class UniversalActionMethod {
    LOCAL_API,
    ANDROID_INTENT,
    ACCESSIBILITY,
    SUPPORTED_FALLBACK,
    NONE,
}

enum class UniversalRiskLevel {
    LOW,
    MEDIUM,
    HIGH,
    BLOCKED,
}

data class UniversalCapabilitySpec(
    val domain: UniversalCapabilityDomain,
    val actions: Set<AppActionKind>,
    val preferredMethod: UniversalActionMethod = UniversalActionMethod.ANDROID_INTENT,
    val riskByAction: Map<AppActionKind, UniversalRiskLevel> = emptyMap(),
)

/**
 * App-independent descriptor allowing any new Android app or capability to be registered
 * dynamically without modifying the Voice Engine.
 */
data class UniversalAppDescriptor(
    val appKey: String,
    val displayName: String,
    val packageHints: Set<String>,
    val capabilities: List<UniversalCapabilitySpec>,
    val isSensitiveFinancialOrVault: Boolean = false,
)

data class UniversalSessionContext(
    val activeAppKey: String = "home",
    val activePackage: String = "",
    val previousAppKey: String = "",
    val lastTargetItem: String = "",
    val lastContactName: String = "",
    val lastQuery: String = "",
    val lastCommand: String = "",
    val previousCommand: String = "",
    val lastActionDomain: UniversalCapabilityDomain? = null,
)

data class UniversalResolvedStep(
    val rawSegment: String,
    val resolvedCommand: String,
    val appKey: String,
    val domain: UniversalCapabilityDomain,
    val action: AppActionKind,
    val target: String,
    val method: UniversalActionMethod,
    val riskLevel: UniversalRiskLevel,
    val needsClarification: Boolean = false,
    val clarificationQuestionBn: String = "",
)

data class UniversalPlanResult(
    val steps: List<UniversalResolvedStep>,
    val detectedLanguage: DetectedSpeechLanguage,
    val needsClarification: Boolean,
    val clarificationPromptBn: String = "",
    val isCompound: Boolean = false,
)

data class UniversalExecutionReport(
    val plan: UniversalPlanResult,
    val completedSteps: Int,
    val failedStepLabel: String,
    val securityBlocked: Boolean,
    val verificationStatus: ActionVerificationStatus,
    val userResponseBn: String,
)

/**
 * Standardized honest Bengali response protocol across the entire Universal Voice Control System.
 * Never reports fake success when a task failed, was blocked, or could only run partially.
 */
object UniversalResponseFormatter {
    const val SUCCESS_SINGLE_BN = "স্যার, কাজটা সম্পূর্ণ করেছি।"
    const val SUCCESS_MULTI_BN = "স্যার, সব কাজ সম্পূর্ণ করেছি।"
    const val FAILURE_BN = "স্যার, কাজটা করতে পারিনি।"
    const val SECURITY_BLOCK_BN = "স্যার, নিরাপত্তার কারণে এই কাজটি আমি সম্পন্ন করতে পারি না।"

    fun format(
        totalSteps: Int,
        completedSteps: Int,
        securityBlocked: Boolean,
        failedStepLabel: String = "",
    ): String = when {
        securityBlocked -> SECURITY_BLOCK_BN
        totalSteps <= 0 || completedSteps <= 0 -> FAILURE_BN
        completedSteps >= totalSteps && totalSteps > 1 -> SUCCESS_MULTI_BN
        completedSteps >= totalSteps -> SUCCESS_SINGLE_BN
        else -> {
            val yLabel = failedStepLabel.ifBlank { "পরবর্তী" }
            "স্যার, প্রথম ${completedSteps}টি কাজ সম্পূর্ণ হয়েছে, $yLabel কাজটি করা যায়নি।"
        }
    }
}

/**
 * Generic, extensible App -> Capability -> Action -> Target -> Method -> Verification engine.
 * New apps can be registered at runtime via registerApp() without changing the Voice Engine.
 */
class UniversalVoiceActionEngine(
    initialApps: List<UniversalAppDescriptor> = defaultDescriptors(),
) {
    private val lock = Any()
    private val registry = LinkedHashMap<String, UniversalAppDescriptor>()

    init {
        initialApps.forEach { registerApp(it) }
    }

    fun registerApp(descriptor: UniversalAppDescriptor) {
        synchronized(lock) {
            registry[descriptor.appKey.trim().lowercase()] = descriptor
        }
    }

    fun unregisterApp(appKey: String): Boolean = synchronized(lock) {
        registry.remove(appKey.trim().lowercase()) != null
    }

    fun allRegisteredApps(): List<UniversalAppDescriptor> = synchronized(lock) {
        registry.values.toList()
    }

    fun resolveAppByKeyOrPackage(keyOrPkg: String): UniversalAppDescriptor? = synchronized(lock) {
        val norm = keyOrPkg.trim().lowercase()
        if (norm.isBlank()) return null
        registry[norm]?.let { return it }
        registry.values.firstOrNull { desc ->
            desc.packageHints.any { hint -> hint in norm }
        }
    }

    fun assessRisk(
        descriptor: UniversalAppDescriptor?,
        action: AppActionKind,
        rawText: String,
    ): UniversalRiskLevel {
        val lower = rawText.lowercase()
        if (descriptor?.isSensitiveFinancialOrVault == true) return UniversalRiskLevel.BLOCKED
        if (AccessibilitySafetyGuard.isSensitivePackage(descriptor?.appKey.orEmpty()) &&
            action in setOf(AppActionKind.READ, AppActionKind.WRITE, AppActionKind.SELECT, AppActionKind.SEND)
        ) {
            return UniversalRiskLevel.BLOCKED
        }
        if (listOf("password", "otp", "pin", "cvv", "পাসওয়ার্ড", "পিন", "টাকা পাঠাও", "send money", "transfer money", "pay now", "পেমেন্ট")
                .any { it in lower }
        ) {
            return UniversalRiskLevel.BLOCKED
        }
        if (listOf("delete", "remove", "uninstall", "erase", "format", "ডিলিট", "মুছে ফেল", "আনইনস্টল")
                .any { it in lower }
        ) {
            return UniversalRiskLevel.HIGH
        }
        return descriptor?.capabilities
            ?.firstOrNull { action in it.actions }
            ?.riskByAction?.get(action)
            ?: when (action) {
                AppActionKind.SEND, AppActionKind.CALL, AppActionKind.MESSAGE, AppActionKind.REPLY -> UniversalRiskLevel.MEDIUM
                AppActionKind.WRITE -> UniversalRiskLevel.MEDIUM
                else -> UniversalRiskLevel.LOW
            }
    }

    fun selectMethod(
        descriptor: UniversalAppDescriptor?,
        action: AppActionKind,
        accessibilityConnected: Boolean,
        risk: UniversalRiskLevel,
    ): UniversalActionMethod {
        if (risk == UniversalRiskLevel.BLOCKED) return UniversalActionMethod.NONE
        val preferred = descriptor?.capabilities?.firstOrNull { action in it.actions }?.preferredMethod
        return when {
            preferred == UniversalActionMethod.LOCAL_API -> UniversalActionMethod.LOCAL_API
            preferred == UniversalActionMethod.ACCESSIBILITY ->
                if (accessibilityConnected) UniversalActionMethod.ACCESSIBILITY else UniversalActionMethod.SUPPORTED_FALLBACK
            preferred != null -> preferred
            action in setOf(AppActionKind.BACK, AppActionKind.FORWARD, AppActionKind.READ, AppActionKind.SELECT, AppActionKind.NOTIFICATION) ->
                if (accessibilityConnected) UniversalActionMethod.ACCESSIBILITY else UniversalActionMethod.SUPPORTED_FALLBACK
            else -> UniversalActionMethod.ANDROID_INTENT
        }
    }

    /**
     * Resolves natural Bengali/Banglish/English utterances — including deictic references
     * ("ওটা খুলে দাও", "এটা বন্ধ করো", "আগেরটা আবার চালাও", "ওখানে গিয়ে এটা করো",
     * "না, ওইটা না, আগেরটারটা করো", "এটা একটু কমাও", "ওকে একটা মেসেজ দাও",
     * "আমার জন্য এটা খুঁজে দাও", "এটার পরে ওটা করো", "আগে এটা করো তারপর ওটা করো")
     * — into a generic, risk-checked multi-step plan.
     */
    fun planCommand(
        rawUtterance: String,
        context: UniversalSessionContext,
        accessibilityConnected: Boolean = false,
        maxSteps: Int = VoiceTimingConfig.DEFAULT_MAX_COMPOUND_STEPS,
    ): UniversalPlanResult {
        val optimized = BanglaVoiceQualityOptimizer.optimize(rawUtterance, VoiceTimingConfig.DEFAULT_MAX_COMMAND_CHARS)
        val lang = VoiceControlLanguageDetector.detect(optimized)
        if (optimized.isBlank()) {
            return UniversalPlanResult(
                steps = emptyList(),
                detectedLanguage = lang,
                needsClarification = true,
                clarificationPromptBn = "স্যার, আমি স্পষ্ট শুনতে পাইনি — কী করতে চান একটু বলবেন?",
            )
        }

        // Handle explicit conversational revert/correction ("না, ওইটা না, আগেরটারটা করো")
        val lowerFull = OfflineCommandParser.normalizeBengaliDigits(optimized).lowercase()
        if (listOf("না, ওইটা না, আগেরটারটা", "আগেরটারটা করো", "আগেরটা করো", "ওইটা না আগেরটা", "no not that the previous one").any { it in lowerFull }) {
            val prevCmd = context.previousCommand.ifBlank { context.lastCommand }
            if (prevCmd.isBlank()) {
                return UniversalPlanResult(
                    steps = emptyList(),
                    detectedLanguage = lang,
                    needsClarification = true,
                    clarificationPromptBn = "স্যার, আগের কোনো কাজ পাওয়া যায়নি — কোন কাজটি করতে চান বলবেন?",
                )
            }
            val single = resolveSingleClause(prevCmd, context, accessibilityConnected)
            return UniversalPlanResult(steps = listOf(single), detectedLanguage = lang, needsClarification = single.needsClarification, clarificationPromptBn = single.clarificationQuestionBn)
        }

        // Handle generic sequential compound connectors ("এটার পরে ওটা করো", "আগে এটা করো তারপর ওটা করো")
        val splitClauses = splitCompoundClauses(optimized, maxSteps)
        val resolvedSteps = splitClauses.map { clause ->
            resolveSingleClause(clause, context, accessibilityConnected)
        }
        val firstAmbiguous = resolvedSteps.firstOrNull { it.needsClarification }
        return UniversalPlanResult(
            steps = resolvedSteps,
            detectedLanguage = lang,
            needsClarification = firstAmbiguous != null,
            clarificationPromptBn = firstAmbiguous?.clarificationQuestionBn.orEmpty(),
            isCompound = resolvedSteps.size > 1,
        )
    }

    private fun splitCompoundClauses(text: String, maxSteps: Int): List<String> {
        val cleaned = text
            .replace(Regex("^আগে\\s+", RegexOption.IGNORE_CASE), "")
            .trim()
        val parts = cleaned
            .split(Regex("\\s*(?:তারপর|এরপর|এটার পরে|এর পরে|তার পরে|এবং তারপর|then|and then|after that|;|\n)\\s*", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        return if (parts.isEmpty()) listOf(text) else parts.take(maxSteps.coerceIn(1, VoiceTimingConfig.DEFAULT_MAX_COMPOUND_STEPS))
    }

    private fun resolveSingleClause(
        clause: String,
        context: UniversalSessionContext,
        accessibilityConnected: Boolean,
    ): UniversalResolvedStep {
        val lower = OfflineCommandParser.normalizeBengaliDigits(clause).lowercase().trimEnd('.', '।', '!', '?').trim()

        // Deictic resolution table — zero hardcoding to any single app!
        val activeDesc = resolveAppByKeyOrPackage(context.activePackage)
            ?: resolveAppByKeyOrPackage(context.activeAppKey)

        return when {
            // "ওটা খুলে দাও"
            listOf("ওটা খুলে দাও", "ওটা খোলো", "এটা খুলে দাও", "open that", "open it").any { lower == it || lower.endsWith(it) } -> {
                val target = context.lastTargetItem.ifBlank { context.previousAppKey }.ifBlank { context.activeAppKey.takeIf { it != "home" }.orEmpty() }
                if (target.isBlank()) {
                    clarifyStep(clause, "কোন অ্যাপ বা ফাইলটি খুলতে চান, স্যার?")
                } else {
                    val desc = resolveAppByKeyOrPackage(target)
                    buildStep(clause, "$target খোলো", desc, AppActionKind.OPEN, target, UniversalCapabilityDomain.SYSTEM, accessibilityConnected)
                }
            }
            // "এটা বন্ধ করো"
            listOf("এটা বন্ধ করো", "ওটা বন্ধ করো", "stop this", "close this", "close it").any { lower == it } -> {
                val target = context.activeAppKey.ifBlank { context.lastTargetItem }
                if (target.isBlank() || target == "home") {
                    clarifyStep(clause, "কোন কাজ বা অ্যাপটি বন্ধ করতে চান, স্যার?")
                } else {
                    buildStep(clause, "$target বন্ধ করো", activeDesc, AppActionKind.STOP, target, inferDomain(activeDesc, AppActionKind.STOP), accessibilityConnected)
                }
            }
            // "আগেরটা আবার চালাও"
            listOf("আগেরটা আবার চালাও", "আগেরটা চালাও", "আবার চালাও", "play previous again", "repeat last").any { lower == it || lower.contains(it) } -> {
                val prev = context.previousCommand.ifBlank { context.lastCommand }
                if (prev.isBlank()) {
                    clarifyStep(clause, "আগের কোনো কমান্ড পাওয়া যায়নি — কোনটি আবার চালাব, স্যার?")
                } else {
                    buildStep(clause, prev, activeDesc, AppActionKind.PLAY, prev, inferDomain(activeDesc, AppActionKind.PLAY), accessibilityConnected)
                }
            }
            // "ওখানে গিয়ে এটা করো"
            lower.contains("ওখানে গিয়ে") || lower.contains("ওখানে গিয়ে") || lower.contains("go there and") -> {
                val targetApp = context.previousAppKey.ifBlank { context.activeAppKey }
                if (targetApp.isBlank() || targetApp == "home") {
                    clarifyStep(clause, "কোন অ্যাপে গিয়ে কাজটি করতে চান, স্যার?")
                } else {
                    val desc = resolveAppByKeyOrPackage(targetApp)
                    buildStep(clause, clause, desc, AppActionKind.APP_SPECIFIC, targetApp, inferDomain(desc, AppActionKind.APP_SPECIFIC), accessibilityConnected)
                }
            }
            // "এটা একটু কমাও"
            listOf("এটা একটু কমাও", "একটু কমাও", "কমাও", "turn it down", "lower it").any { lower == it } -> {
                val domain = if (context.lastActionDomain == UniversalCapabilityDomain.SYSTEM) UniversalCapabilityDomain.SYSTEM else UniversalCapabilityDomain.MEDIA
                buildStep(clause, "ভলিউম কমাও", resolveAppByKeyOrPackage("system"), AppActionKind.APP_SPECIFIC, "volume_or_brightness_down", domain, accessibilityConnected)
            }
            // "ওকে একটা মেসেজ দাও"
            listOf("ওকে একটা মেসেজ দাও", "ওকে মেসেজ দাও", "তাকে মেসেজ দাও", "message them", "send them a message").any { it in lower } -> {
                val contact = context.lastContactName
                if (contact.isBlank()) {
                    clarifyStep(clause, "কাকে মেসেজ পাঠাতে চান, স্যার? নাম বা নম্বর বলুন।")
                } else {
                    val desc = resolveAppByKeyOrPackage("communication")
                    buildStep(clause, "$contact কে মেসেজ খসড়া তৈরি করো", desc, AppActionKind.MESSAGE, contact, UniversalCapabilityDomain.COMMUNICATION, accessibilityConnected)
                }
            }
            // "আমার জন্য এটা খুঁজে দাও"
            listOf("আমার জন্য এটা খুঁজে দাও", "এটা খুঁজে দাও", "find this for me", "search this").any { it in lower } -> {
                val q = context.lastQuery.ifBlank { context.lastTargetItem }
                if (q.isBlank()) {
                    clarifyStep(clause, "কী খুঁজে দেব, স্যার? বিষয়টি বলবেন।")
                } else {
                    val desc = resolveAppByKeyOrPackage("browser")
                    buildStep(clause, "সার্চ করো $q", desc, AppActionKind.SEARCH, q, UniversalCapabilityDomain.BROWSER_AND_SEARCH, accessibilityConnected)
                }
            }
            else -> {
                // Generic intent/domain classification across all registered apps & system capabilities
                val action = inferActionKind(lower)
                val targetDesc = findMatchingDescriptor(lower) ?: activeDesc ?: resolveAppByKeyOrPackage("system")
                val target = targetDesc?.appKey ?: context.activeAppKey
                buildStep(clause, clause, targetDesc, action, target, inferDomain(targetDesc, action), accessibilityConnected)
            }
        }
    }

    private fun findMatchingDescriptor(lower: String): UniversalAppDescriptor? = synchronized(lock) {
        registry.values.firstOrNull { desc ->
            lower.contains(desc.appKey) ||
                lower.contains(desc.displayName.lowercase()) ||
                desc.packageHints.any { lower.contains(it) }
        }
    }

    private fun inferActionKind(lower: String): AppActionKind = when {
        listOf("কল", "call", "dial").any { it in lower } -> AppActionKind.CALL
        listOf("মেসেজ", "sms", "message", "ইমেইল", "email").any { it in lower } -> AppActionKind.MESSAGE
        listOf("সার্চ", "খুঁজে", "খোঁজো", "search", "find").any { it in lower } -> AppActionKind.SEARCH
        listOf("পজ", "pause").any { it in lower } -> AppActionKind.PAUSE
        listOf("চালু", "প্লে", "play", "resume").any { it in lower } -> AppActionKind.PLAY
        listOf("বন্ধ", "থামাও", "stop", "close").any { it in lower } -> AppActionKind.STOP
        listOf("ব্যাক", "ফিরে যাও", "back").any { it in lower } -> AppActionKind.BACK
        listOf("শেয়ার", "share").any { it in lower } -> AppActionKind.SHARE
        listOf("কপি", "copy").any { it in lower } -> AppActionKind.COPY
        listOf("পেস্ট", "paste").any { it in lower } -> AppActionKind.PASTE
        listOf("পড়ো", "পড়ে শোনাও", "read").any { it in lower } -> AppActionKind.READ
        listOf("লিখো", "নোট", "write", "rename", "move", "create").any { it in lower } -> AppActionKind.WRITE
        listOf("খোলো", "খুলে দাও", "open", "launch").any { it in lower } -> AppActionKind.OPEN
        listOf("ভলিউম", "ব্রাইটনেস", "ওয়াইফাই", "ব্লুটুথ", "volume", "brightness", "wifi", "bluetooth", "alarm", "timer").any { it in lower } -> AppActionKind.APP_SPECIFIC
        else -> AppActionKind.APP_SPECIFIC
    }

    private fun inferDomain(desc: UniversalAppDescriptor?, action: AppActionKind): UniversalCapabilityDomain {
        desc?.capabilities?.firstOrNull { action in it.actions }?.domain?.let { return it }
        return when (action) {
            AppActionKind.CALL, AppActionKind.MESSAGE, AppActionKind.REPLY, AppActionKind.SEND -> UniversalCapabilityDomain.COMMUNICATION
            AppActionKind.PLAY, AppActionKind.PAUSE, AppActionKind.STOP -> UniversalCapabilityDomain.MEDIA
            AppActionKind.SEARCH -> UniversalCapabilityDomain.BROWSER_AND_SEARCH
            AppActionKind.BACK, AppActionKind.FORWARD, AppActionKind.READ, AppActionKind.SELECT -> UniversalCapabilityDomain.ACCESSIBILITY_UI
            else -> desc?.capabilities?.firstOrNull()?.domain ?: UniversalCapabilityDomain.SYSTEM
        }
    }

    private fun buildStep(
        rawSegment: String,
        resolvedCommand: String,
        desc: UniversalAppDescriptor?,
        action: AppActionKind,
        target: String,
        domain: UniversalCapabilityDomain,
        accessibilityConnected: Boolean,
    ): UniversalResolvedStep {
        val risk = assessRisk(desc, action, resolvedCommand)
        val method = selectMethod(desc, action, accessibilityConnected, risk)
        return UniversalResolvedStep(
            rawSegment = rawSegment,
            resolvedCommand = resolvedCommand,
            appKey = desc?.appKey ?: "system",
            domain = domain,
            action = action,
            target = target,
            method = method,
            riskLevel = risk,
        )
    }

    private fun clarifyStep(rawSegment: String, questionBn: String) = UniversalResolvedStep(
        rawSegment = rawSegment,
        resolvedCommand = "",
        appKey = "system",
        domain = UniversalCapabilityDomain.SYSTEM,
        action = AppActionKind.APP_SPECIFIC,
        target = "",
        method = UniversalActionMethod.NONE,
        riskLevel = UniversalRiskLevel.LOW,
        needsClarification = true,
        clarificationQuestionBn = questionBn,
    )

    companion object {
        fun defaultDescriptors(): List<UniversalAppDescriptor> = listOf(
            UniversalAppDescriptor(
                appKey = "system",
                displayName = "Android System",
                packageHints = setOf("system", "android", "settings", "volume", "brightness", "wifi", "bluetooth", "alarm", "timer"),
                capabilities = listOf(
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.SYSTEM,
                        actions = setOf(AppActionKind.OPEN, AppActionKind.STOP, AppActionKind.APP_SPECIFIC, AppActionKind.NOTIFICATION),
                        preferredMethod = UniversalActionMethod.ANDROID_INTENT,
                    ),
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.ACCESSIBILITY_UI,
                        actions = setOf(AppActionKind.BACK, AppActionKind.FORWARD, AppActionKind.READ, AppActionKind.SELECT),
                        preferredMethod = UniversalActionMethod.ACCESSIBILITY,
                    ),
                ),
            ),
            UniversalAppDescriptor(
                appKey = "communication",
                displayName = "Communication",
                packageHints = setOf("phone", "dialer", "messages", "sms", "whatsapp", "gmail", "email", "contacts"),
                capabilities = listOf(
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.COMMUNICATION,
                        actions = setOf(AppActionKind.OPEN, AppActionKind.CALL, AppActionKind.MESSAGE, AppActionKind.REPLY, AppActionKind.SEND),
                        preferredMethod = UniversalActionMethod.ANDROID_INTENT,
                        riskByAction = mapOf(
                            AppActionKind.CALL to UniversalRiskLevel.MEDIUM,
                            AppActionKind.MESSAGE to UniversalRiskLevel.MEDIUM,
                            AppActionKind.SEND to UniversalRiskLevel.HIGH,
                        ),
                    ),
                ),
            ),
            UniversalAppDescriptor(
                appKey = "media",
                displayName = "Media Player",
                packageHints = setOf("youtube", "spotify", "music", "video", "player"),
                capabilities = listOf(
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.MEDIA,
                        actions = setOf(AppActionKind.OPEN, AppActionKind.SEARCH, AppActionKind.PLAY, AppActionKind.PAUSE, AppActionKind.STOP, AppActionKind.FORWARD, AppActionKind.APP_SPECIFIC),
                        preferredMethod = UniversalActionMethod.ANDROID_INTENT,
                    ),
                ),
            ),
            UniversalAppDescriptor(
                appKey = "browser",
                displayName = "Web Browser",
                packageHints = setOf("chrome", "browser", "firefox", "edge", "google"),
                capabilities = listOf(
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.BROWSER_AND_SEARCH,
                        actions = setOf(AppActionKind.OPEN, AppActionKind.SEARCH, AppActionKind.SHARE, AppActionKind.COPY, AppActionKind.FORWARD),
                        preferredMethod = UniversalActionMethod.ANDROID_INTENT,
                    ),
                ),
            ),
            UniversalAppDescriptor(
                appKey = "files",
                displayName = "Files & Data",
                packageHints = setOf("files", "documents", "drive", "note", "list", "reminder", "ফাইল", "নোট"),
                capabilities = listOf(
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.FILES_AND_DATA,
                        actions = setOf(AppActionKind.OPEN, AppActionKind.SEARCH, AppActionKind.WRITE, AppActionKind.SHARE, AppActionKind.COPY, AppActionKind.PASTE),
                        preferredMethod = UniversalActionMethod.LOCAL_API,
                    ),
                ),
            ),
            UniversalAppDescriptor(
                appKey = "navigation",
                displayName = "Maps & Navigation",
                packageHints = setOf("maps", "geo", "navigation", "রাস্তা", "ম্যাপ"),
                capabilities = listOf(
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.NAVIGATION,
                        actions = setOf(AppActionKind.OPEN, AppActionKind.SEARCH, AppActionKind.APP_SPECIFIC),
                        preferredMethod = UniversalActionMethod.ANDROID_INTENT,
                    ),
                ),
            ),
            UniversalAppDescriptor(
                appKey = "camera_gallery",
                displayName = "Camera & Gallery",
                packageHints = setOf("camera", "gallery", "photos", "ক্যামেরা", "গ্যালারি", "ছবি"),
                capabilities = listOf(
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.CAMERA_AND_PHOTOS,
                        actions = setOf(AppActionKind.OPEN, AppActionKind.SHARE, AppActionKind.APP_SPECIFIC),
                        preferredMethod = UniversalActionMethod.ANDROID_INTENT,
                    ),
                ),
            ),
            UniversalAppDescriptor(
                appKey = "utility",
                displayName = "Utilities",
                packageHints = setOf("calculator", "calc", "calendar", "clock", "ক্যালকুলেটর", "ক্যালেন্ডার", "অ্যালার্ম"),
                capabilities = listOf(
                    UniversalCapabilitySpec(
                        domain = UniversalCapabilityDomain.UTILITY,
                        actions = setOf(AppActionKind.OPEN, AppActionKind.WRITE, AppActionKind.APP_SPECIFIC),
                        preferredMethod = UniversalActionMethod.LOCAL_API,
                    ),
                ),
            ),
            UniversalAppDescriptor(
                appKey = "financial_vault",
                displayName = "Banking / Payment / Vault",
                packageHints = setOf("bkash", "nagad", "rocket", "upay", "bank", "wallet", "pay", "1password", "bitwarden", "keepass"),
                capabilities = emptyList(),
                isSensitiveFinancialOrVault = true,
            ),
        )
    }
}
