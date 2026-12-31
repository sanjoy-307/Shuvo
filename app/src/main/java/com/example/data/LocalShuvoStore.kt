package com.example.data

import android.content.Context
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Fast, private, on-device persistence store used when Google Sign-In is disabled.
 * Stores all user settings, command history, reminders, budget, shortcuts, contact rules,
 * memories, and security alerts locally inside app-private SharedPreferences.
 */
class LocalShuvoStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    // Single-threaded FIFO executor keeps command history JSON serialization off the voice critical path
    // while strictly preserving write ordering and isolating persistence errors from command execution.
    private val historyWriteExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "shuvo-history-writer").apply { isDaemon = true }
    }
    private val logsWriteVersion = java.util.concurrent.atomic.AtomicLong(0L)

    /** Waits for any queued async command-history writes to finish (for shutdown/tests). */
    internal fun flushPendingHistoryWrites() {
        runCatching { historyWriteExecutor.submit {}.get() }
    }

    private val _profile = MutableStateFlow(loadProfile())
    private val _commandLogs = MutableStateFlow(loadCommandLogs())
    private val _reminders = MutableStateFlow(loadReminders())
    private val _shortcuts = MutableStateFlow(loadShortcuts())
    private val _expenses = MutableStateFlow(loadExpenses())
    private val _contactRules = MutableStateFlow(loadContactRules())
    private val _memories = MutableStateFlow(loadMemories())
    private val _securityAlerts = MutableStateFlow(loadSecurityAlerts())
    private val _shoppingItems = MutableStateFlow(loadShoppingItems())
    private val _voiceNotes = MutableStateFlow(loadVoiceNotes())
    private val _packingItems = MutableStateFlow(loadPackingItems())
    private val _appAliases = MutableStateFlow(loadAppAliases())
    private val _emergencyCard = MutableStateFlow(loadEmergencyCard())
    private val _privacyTelemetry = MutableStateFlow(loadPrivacyTelemetry())

    fun observeProfile(): Flow<UserProfile?> = _profile.asStateFlow()
    fun getProfileSnapshot(): UserProfile = _profile.value
    fun observeCommandLogs(): Flow<List<CommandLog>> = _commandLogs.asStateFlow()
    fun observeReminders(): Flow<List<AssistantReminder>> = _reminders.asStateFlow()
    fun observeShortcuts(): Flow<List<ShortcutRoutine>> = _shortcuts.asStateFlow()
    fun observeExpenses(): Flow<List<ExpenseEntry>> = _expenses.asStateFlow()
    fun observeContactRules(): Flow<List<ContactRule>> = _contactRules.asStateFlow()
    fun observeMemories(): Flow<List<MemoryFact>> = _memories.asStateFlow()
    fun observeSecurityAlerts(): Flow<List<SecurityAlert>> = _securityAlerts.asStateFlow()
    fun observeShoppingItems(): Flow<List<ShoppingItem>> = _shoppingItems.asStateFlow()
    fun observeVoiceNotes(): Flow<List<VoiceNote>> = _voiceNotes.asStateFlow()
    fun observePackingItems(): Flow<List<PackingItem>> = _packingItems.asStateFlow()
    fun observeAppAliases(): Flow<List<CustomAppAlias>> = _appAliases.asStateFlow()
    fun getAppAliasesSnapshot(): List<CustomAppAlias> = _appAliases.value
    fun observeEmergencyCard(): Flow<EmergencyCard> = _emergencyCard.asStateFlow()
    fun getEmergencyCardSnapshot(): EmergencyCard = _emergencyCard.value
    fun observePrivacyTelemetry(): Flow<PrivacyTelemetry> = _privacyTelemetry.asStateFlow()

    private fun normalizeAssistantMode(raw: String?, fallback: String): String =
        when (raw?.trim()?.uppercase()) {
            "AUTO" -> "AUTO"
            "MANUAL" -> "MANUAL"
            else -> fallback
        }

    private fun normalizeLanguageMode(raw: String?, fallback: String): String =
        when (raw?.trim()?.uppercase()) {
            "BN", "EN", "BN_EN" -> raw.trim().uppercase()
            else -> fallback
        }

    private fun normalizeReplyTone(raw: String?, fallback: String): String =
        when (raw?.trim()?.uppercase()) {
            "FRIENDLY", "PROFESSIONAL", "CONCISE" -> raw.trim().uppercase()
            else -> fallback
        }

    private fun normalizeResponseLength(raw: String?, fallback: String): String =
        when (raw?.trim()?.uppercase()) {
            "SHORT", "MEDIUM", "DETAILED" -> raw.trim().uppercase()
            else -> fallback
        }

    fun updateProfileFields(updates: Map<String, Any>): Result<Unit> {
        val current = _profile.value
        val updated = current.copy(
            displayName = (updates["displayName"] as? String)?.take(80) ?: current.displayName,
            email = (updates["email"] as? String)?.take(160) ?: current.email,
            assistantMode = normalizeAssistantMode(updates["assistantMode"] as? String, current.assistantMode),
            languageMode = normalizeLanguageMode(updates["languageMode"] as? String, current.languageMode),
            wakeWord = (updates["wakeWord"] as? String)?.take(40) ?: current.wakeWord,
            voicePinHash = (updates["voicePinHash"] as? String) ?: current.voicePinHash,
            voicePinSalt = (updates["voicePinSalt"] as? String) ?: current.voicePinSalt,
            sosContactName = (updates["sosContactName"] as? String)?.take(80) ?: current.sosContactName,
            sosContactPhone = (updates["sosContactPhone"] as? String)?.take(32) ?: current.sosContactPhone,
            darkTheme = (updates["darkTheme"] as? Boolean) ?: current.darkTheme,
            drivingModeEnabled = (updates["drivingModeEnabled"] as? Boolean) ?: current.drivingModeEnabled,
            focusModeEnabled = (updates["focusModeEnabled"] as? Boolean) ?: current.focusModeEnabled,
            voiceRepliesEnabled = (updates["voiceRepliesEnabled"] as? Boolean) ?: current.voiceRepliesEnabled,
            batterySaverThreshold = (updates["batterySaverThreshold"] as? Number)?.toLong() ?: current.batterySaverThreshold,
            replyTone = normalizeReplyTone(updates["replyTone"] as? String, current.replyTone),
            speechRate = (updates["speechRate"] as? Number)?.toDouble()?.takeIf { it.isFinite() }?.coerceIn(0.65, 1.5) ?: current.speechRate,
            nightGuardEnabled = (updates["nightGuardEnabled"] as? Boolean) ?: current.nightGuardEnabled,
            nightGuardStartHour = (updates["nightGuardStartHour"] as? Number)?.toInt()?.coerceIn(0, 23) ?: current.nightGuardStartHour,
            nightGuardEndHour = (updates["nightGuardEndHour"] as? Number)?.toInt()?.coerceIn(0, 23) ?: current.nightGuardEndHour,
            shakeSosEnabled = (updates["shakeSosEnabled"] as? Boolean) ?: current.shakeSosEnabled,
            practiceBestScore = (updates["practiceBestScore"] as? Number)?.toInt()?.coerceIn(0, 100) ?: current.practiceBestScore,
            practiceCompletedCount = (updates["practiceCompletedCount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: current.practiceCompletedCount,
            continuousListeningEnabled = (updates["continuousListeningEnabled"] as? Boolean) ?: current.continuousListeningEnabled,
            elderlyModeEnabled = (updates["elderlyModeEnabled"] as? Boolean) ?: current.elderlyModeEnabled,
            responseLength = normalizeResponseLength(updates["responseLength"] as? String, current.responseLength),
            monthlyBudgetLimit = (updates["monthlyBudgetLimit"] as? Number)?.toDouble()?.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: current.monthlyBudgetLimit,
            offlineVoicePreferred = (updates["offlineVoicePreferred"] as? Boolean) ?: current.offlineVoicePreferred,
            hideVoiceUiEnabled = (updates["hideVoiceUiEnabled"] as? Boolean) ?: current.hideVoiceUiEnabled,
            postSpeechPatienceMs = (updates["postSpeechPatienceMs"] as? Number)?.toLong()
                ?.coerceIn(
                    com.example.core.VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS,
                    com.example.core.VoiceTimingConfig.MAX_ALLOWED_POST_SPEECH_PATIENCE_MS,
                ) ?: current.postSpeechPatienceMs,
            speechContinuationMs = (updates["speechContinuationMs"] as? Number)?.toLong()
                ?.coerceIn(1_500L, 5_000L) ?: current.speechContinuationMs,
            voicePitch = (updates["voicePitch"] as? Number)?.toDouble()?.takeIf { it.isFinite() }
                ?.coerceIn(0.98, 1.15) ?: current.voicePitch,
            tutorialCompleted = (updates["tutorialCompleted"] as? Boolean) ?: current.tutorialCompleted,
            pronunciationStreak = (updates["pronunciationStreak"] as? Number)?.toInt()?.coerceAtLeast(0) ?: current.pronunciationStreak,
            pronunciationHistoryCsv = (updates["pronunciationHistoryCsv"] as? String)?.take(240) ?: current.pronunciationHistoryCsv,
            updatedAt = Timestamp.now(),
        )
        _profile.value = updated
        saveProfile(updated)
        return Result.success(Unit)
    }

    fun addCommandLog(log: CommandLog): Result<String> {
        val id = newId("log")
        val safeRaw = com.example.core.PrivacyRedactor.redact(log.rawCommand)
        val safeSummary = com.example.core.PrivacyRedactor.redact(log.aiSummary)
        val safeTarget = com.example.core.PrivacyRedactor.redact(log.targetValue)
        val safeResponse = com.example.core.PrivacyRedactor.redact(log.responseText)
        if (safeRaw != log.rawCommand || safeSummary != log.aiSummary || safeTarget != log.targetValue || safeResponse != log.responseText) {
            recordRedactedSecret()
        }
        val normalizedSource = if (log.inputSource.equals("VOICE", ignoreCase = true)) "VOICE" else "TYPED"
        val ts = if (log.timestampMs > 0L) log.timestampMs else System.currentTimeMillis()
        val item = log.copy(
            id = id,
            userId = LOCAL_UID,
            rawCommand = safeRaw,
            aiSummary = safeSummary,
            targetValue = safeTarget,
            inputSource = normalizedSource,
            responseText = safeResponse,
            timestampMs = ts,
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now(),
        )
        val next = (listOf(item) + _commandLogs.value).take(80)
        _commandLogs.value = next
        saveCommandLogs(next)
        return Result.success(id)
    }

    fun updateCommandStatus(
        logId: String,
        status: String,
        summary: String? = null,
        responseText: String? = null,
    ): Result<Unit> {
        val safeSummary = summary?.let { com.example.core.PrivacyRedactor.redact(it) }
        val safeResponse = responseText?.let { com.example.core.PrivacyRedactor.redact(it) }
        if ((summary != null && safeSummary != summary) || (responseText != null && safeResponse != responseText)) {
            recordRedactedSecret()
        }
        val next = _commandLogs.value.map {
            if (it.id == logId) it.copy(
                status = status,
                aiSummary = safeSummary ?: it.aiSummary,
                responseText = safeResponse ?: it.responseText,
                updatedAt = Timestamp.now(),
            ) else it
        }
        _commandLogs.value = next
        saveCommandLogs(next)
        return Result.success(Unit)
    }

    fun addReminder(reminder: AssistantReminder): Result<String> {
        val id = newId("rem")
        val safeTitle = com.example.core.PrivacyRedactor.redact(reminder.title)
        val safeLocation = com.example.core.PrivacyRedactor.redact(reminder.locationTag)
        if (safeTitle != reminder.title || safeLocation != reminder.locationTag) recordRedactedSecret()
        val item = reminder.copy(
            id = id,
            userId = LOCAL_UID,
            title = safeTitle,
            locationTag = safeLocation,
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now(),
        )
        val next = (listOf(item) + _reminders.value).take(100)
        _reminders.value = next
        saveReminders(next)
        return Result.success(id)
    }

    fun toggleReminder(id: String, completed: Boolean): Result<Unit> {
        val next = _reminders.value.map {
            if (it.id == id) it.copy(completed = completed, updatedAt = Timestamp.now()) else it
        }
        _reminders.value = next
        saveReminders(next)
        return Result.success(Unit)
    }

    fun deleteReminder(id: String): Result<Unit> {
        val next = _reminders.value.filterNot { it.id == id }
        _reminders.value = next
        saveReminders(next)
        return Result.success(Unit)
    }

    fun addShortcut(shortcut: ShortcutRoutine): Result<String> {
        val id = newId("sc")
        val safeTrigger = com.example.core.PrivacyRedactor.redact(shortcut.triggerPhrase)
        val safeTitle = com.example.core.PrivacyRedactor.redact(shortcut.title)
        val safeActions = shortcut.actions.map { com.example.core.PrivacyRedactor.redact(it) }
        if (safeTrigger != shortcut.triggerPhrase || safeTitle != shortcut.title || safeActions != shortcut.actions) {
            recordRedactedSecret()
        }
        val item = shortcut.copy(
            id = id,
            userId = LOCAL_UID,
            triggerPhrase = safeTrigger,
            title = safeTitle,
            actions = safeActions,
            usageCount = 0L,
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now(),
        )
        val next = (listOf(item) + _shortcuts.value).take(50)
        _shortcuts.value = next
        saveShortcuts(next)
        return Result.success(id)
    }

    fun incrementShortcutUsage(id: String): Result<Unit> {
        val next = _shortcuts.value.map {
            if (it.id == id) it.copy(usageCount = it.usageCount + 1L, updatedAt = Timestamp.now()) else it
        }
        _shortcuts.value = next
        saveShortcuts(next)
        return Result.success(Unit)
    }

    fun deleteShortcut(id: String): Result<Unit> {
        val next = _shortcuts.value.filterNot { it.id == id }
        _shortcuts.value = next
        saveShortcuts(next)
        return Result.success(Unit)
    }

    fun addExpense(entry: ExpenseEntry): Result<String> {
        if (!entry.amount.isFinite() || entry.amount <= 0.0) {
            return Result.failure(IllegalArgumentException("Amount must be a finite number greater than zero."))
        }
        val id = newId("exp")
        val safeTitle = com.example.core.PrivacyRedactor.redact(entry.title)
        val safeMerchant = com.example.core.PrivacyRedactor.redact(entry.merchant)
        val safeNote = com.example.core.PrivacyRedactor.redact(entry.note)
        if (safeTitle != entry.title || safeMerchant != entry.merchant || safeNote != entry.note) {
            recordRedactedSecret()
        }
        val item = entry.copy(
            id = id,
            userId = LOCAL_UID,
            title = safeTitle,
            merchant = safeMerchant,
            note = safeNote,
            createdAt = entry.createdAt ?: Timestamp.now(),
            updatedAt = Timestamp.now(),
        )
        val next = (listOf(item) + _expenses.value).take(120)
        _expenses.value = next
        saveExpenses(next)
        return Result.success(id)
    }

    fun deleteExpense(id: String): Result<Unit> {
        val next = _expenses.value.filterNot { it.id == id }
        _expenses.value = next
        saveExpenses(next)
        return Result.success(Unit)
    }

    fun addContactRule(rule: ContactRule): Result<String> {
        val id = newId("cr")
        val safeName = com.example.core.PrivacyRedactor.redact(rule.contactName)
        val safeContact = com.example.core.PrivacyRedactor.redact(rule.phoneOrEmail)
        if (safeName != rule.contactName || safeContact != rule.phoneOrEmail) recordRedactedSecret()
        val item = rule.copy(
            id = id,
            userId = LOCAL_UID,
            contactName = safeName,
            phoneOrEmail = safeContact,
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now(),
        )
        val next = (listOf(item) + _contactRules.value).take(50)
        _contactRules.value = next
        saveContactRules(next)
        return Result.success(id)
    }

    fun deleteContactRule(id: String): Result<Unit> {
        val next = _contactRules.value.filterNot { it.id == id }
        _contactRules.value = next
        saveContactRules(next)
        return Result.success(Unit)
    }

    fun addMemory(fact: MemoryFact): Result<String> {
        val id = newId("mem")
        val safeTopic = com.example.core.PrivacyRedactor.redact(fact.topic)
        val safeContent = com.example.core.PrivacyRedactor.redact(fact.content)
        if (safeTopic != fact.topic || safeContent != fact.content) recordRedactedSecret()
        val item = fact.copy(id = id, userId = LOCAL_UID, topic = safeTopic, content = safeContent, createdAt = Timestamp.now(), updatedAt = Timestamp.now())
        val next = (listOf(item) + _memories.value).take(80)
        _memories.value = next
        saveMemories(next)
        return Result.success(id)
    }

    fun updateMemory(id: String, topic: String, content: String, category: String): Result<Unit> {
        val safeTopic = com.example.core.PrivacyRedactor.redact(topic.trim())
        val safeContent = com.example.core.PrivacyRedactor.redact(content.trim())
        if (safeTopic != topic.trim() || safeContent != content.trim()) recordRedactedSecret()
        val next = _memories.value.map {
            if (it.id == id) it.copy(topic = safeTopic, content = safeContent, category = category, updatedAt = Timestamp.now())
            else it
        }
        _memories.value = next
        saveMemories(next)
        return Result.success(Unit)
    }

    fun deleteMemory(id: String): Result<Unit> {
        val next = _memories.value.filterNot { it.id == id }
        _memories.value = next
        saveMemories(next)
        return Result.success(Unit)
    }

    fun clearAllMemories(): Result<Unit> {
        _memories.value = emptyList()
        saveMemories(emptyList())
        return Result.success(Unit)
    }

    // #8 Shopping List CRUD
    fun addShoppingItem(name: String, quantity: String = ""): Result<String> {
        val trimmed = name.trim()
        val redacted = com.example.core.PrivacyRedactor.redact(trimmed)
        if (redacted != trimmed) recordRedactedSecret()
        val safe = redacted.take(80)
        if (safe.isBlank()) return Result.failure(IllegalArgumentException("Empty item"))
        val id = newId("shop")
        val next = (listOf(ShoppingItem(id = id, name = safe, quantity = quantity.trim().take(32))) + _shoppingItems.value).take(120)
        _shoppingItems.value = next
        saveShoppingItems(next)
        return Result.success(id)
    }

    fun toggleShoppingItem(id: String, purchased: Boolean) {
        val next = _shoppingItems.value.map { if (it.id == id) it.copy(purchased = purchased) else it }
        _shoppingItems.value = next
        saveShoppingItems(next)
    }

    fun deleteShoppingItem(id: String) {
        val next = _shoppingItems.value.filterNot { it.id == id }
        _shoppingItems.value = next
        saveShoppingItems(next)
    }

    fun clearPurchasedShoppingItems() {
        val next = _shoppingItems.value.filterNot { it.purchased }
        _shoppingItems.value = next
        saveShoppingItems(next)
    }

    // #14 Voice Notes CRUD
    fun addVoiceNote(title: String, bullets: List<String>, category: String): Result<String> {
        val safeTitle = com.example.core.PrivacyRedactor.redact(title.trim()).take(80)
        val safeBullets = bullets.map { com.example.core.PrivacyRedactor.redact(it.trim()).take(240) }.filter { it.isNotBlank() }
        if (safeTitle != title.trim() || safeBullets != bullets.map { it.trim() }) recordRedactedSecret()
        val id = newId("note")
        val next = (listOf(VoiceNote(id = id, title = safeTitle, bullets = safeBullets, category = category)) + _voiceNotes.value).take(80)
        _voiceNotes.value = next
        saveVoiceNotes(next)
        return Result.success(id)
    }

    fun deleteVoiceNote(id: String) {
        val next = _voiceNotes.value.filterNot { it.id == id }
        _voiceNotes.value = next
        saveVoiceNotes(next)
    }

    // #20 Travel Packing List CRUD
    fun addPackingItems(tripName: String, itemNames: List<String>): List<String> {
        val ids = mutableListOf<String>()
        val safeTripRaw = com.example.core.PrivacyRedactor.redact(tripName.trim())
        var redactedAny = safeTripRaw != tripName.trim()
        val safeTrip = safeTripRaw.take(48).ifBlank { "সাধারণ ভ্রমণ" }
        val created = itemNames.mapNotNull { raw ->
            val trimmed = raw.trim()
            val safeItem = com.example.core.PrivacyRedactor.redact(trimmed)
            if (safeItem != trimmed) redactedAny = true
            val clean = safeItem.take(80)
            if (clean.isBlank()) null
            else {
                val id = newId("pack")
                ids.add(id)
                PackingItem(id = id, tripName = safeTrip, itemName = clean)
            }
        }
        if (redactedAny) recordRedactedSecret()
        val next = (created + _packingItems.value).take(120)
        _packingItems.value = next
        savePackingItems(next)
        return ids
    }

    fun togglePackingItem(id: String, packed: Boolean) {
        val next = _packingItems.value.map { if (it.id == id) it.copy(packed = packed) else it }
        _packingItems.value = next
        savePackingItems(next)
    }

    fun deletePackingItem(id: String) {
        val next = _packingItems.value.filterNot { it.id == id }
        _packingItems.value = next
        savePackingItems(next)
    }

    // #2 Custom App Alias CRUD
    fun saveAppAlias(alias: String, targetPackage: String, targetLabel: String): Result<String> {
        val cleanAlias = alias.trim().lowercase().take(40)
        if (cleanAlias.length < 2 || targetLabel.isBlank()) {
            return Result.failure(IllegalArgumentException("Alias and app required"))
        }
        val id = newId("alias")
        val filtered = _appAliases.value.filterNot { it.alias.equals(cleanAlias, ignoreCase = true) }
        val next = (listOf(CustomAppAlias(id = id, alias = cleanAlias, targetPackage = targetPackage.trim(), targetLabel = targetLabel.trim())) + filtered).take(60)
        _appAliases.value = next
        saveAppAliases(next)
        return Result.success(id)
    }

    fun deleteAppAlias(id: String) {
        val next = _appAliases.value.filterNot { it.id == id }
        _appAliases.value = next
        saveAppAliases(next)
    }

    // #26 Offline Emergency Card (local only, never uploaded to cloud)
    fun saveEmergencyCard(card: EmergencyCard) {
        val sanitized = card.copy(
            fullName = card.fullName.trim().take(80),
            bloodGroup = card.bloodGroup.trim().take(12),
            allergies = card.allergies.trim().take(200),
            conditions = card.conditions.trim().take(200),
            emergencyContactName = card.emergencyContactName.trim().take(80),
            emergencyContactPhone = card.emergencyContactPhone.trim().take(32),
        )
        _emergencyCard.value = sanitized
        val o = JSONObject().apply {
            put("fullName", sanitized.fullName)
            put("bloodGroup", sanitized.bloodGroup)
            put("allergies", sanitized.allergies)
            put("conditions", sanitized.conditions)
            put("emergencyContactName", sanitized.emergencyContactName)
            put("emergencyContactPhone", sanitized.emergencyContactPhone)
        }
        prefs.edit().putString(KEY_EMERGENCY_CARD, o.toString()).apply()
    }

    // #32 Privacy Report Telemetry
    private val telemetryLock = Any()

    fun recordLocalAction() = synchronized(telemetryLock) {
        val cur = _privacyTelemetry.value
        updateTelemetry(cur.copy(localActionsCount = cur.localActionsCount + 1, lastUpdatedMs = System.currentTimeMillis()))
    }

    fun recordCloudRequest() = synchronized(telemetryLock) {
        val cur = _privacyTelemetry.value
        updateTelemetry(cur.copy(cloudRequestsCount = cur.cloudRequestsCount + 1, lastUpdatedMs = System.currentTimeMillis()))
    }

    fun recordRedactedSecret() = synchronized(telemetryLock) {
        val cur = _privacyTelemetry.value
        updateTelemetry(cur.copy(redactedSecretsCount = cur.redactedSecretsCount + 1, lastUpdatedMs = System.currentTimeMillis()))
    }

    private fun updateTelemetry(next: PrivacyTelemetry) {
        _privacyTelemetry.value = next
        val o = JSONObject().apply {
            put("localActionsCount", next.localActionsCount)
            put("cloudRequestsCount", next.cloudRequestsCount)
            put("redactedSecretsCount", next.redactedSecretsCount)
            put("lastUpdatedMs", next.lastUpdatedMs)
        }
        prefs.edit().putString(KEY_TELEMETRY, o.toString()).apply()
    }

    fun deleteCommandLog(id: String): Result<Unit> {
        val next = _commandLogs.value.filterNot { it.id == id }
        _commandLogs.value = next
        saveCommandLogs(next)
        return Result.success(Unit)
    }

    fun deleteSecurityAlert(id: String): Result<Unit> {
        val next = _securityAlerts.value.filterNot { it.id == id }
        _securityAlerts.value = next
        saveSecurityAlerts(next)
        return Result.success(Unit)
    }

    fun clearCommandHistoryOnly() {
        _commandLogs.value = emptyList()
        saveCommandLogs(emptyList())
    }

    fun clearSecurityAlertsOnly() {
        _securityAlerts.value = emptyList()
        saveSecurityAlerts(emptyList())
    }

    fun addSecurityAlert(alert: SecurityAlert): Result<String> {
        val id = newId("sa")
        val safeSummary = com.example.core.PrivacyRedactor.redact(alert.summary)
        val safeSource = com.example.core.PrivacyRedactor.redact(alert.sourceText)
        if (safeSummary != alert.summary || safeSource != alert.sourceText) recordRedactedSecret()
        val ts = if (alert.timestampMs > 0L) alert.timestampMs else System.currentTimeMillis()
        val item = alert.copy(
            id = id,
            userId = LOCAL_UID,
            summary = safeSummary,
            sourceText = safeSource,
            timestampMs = ts,
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now(),
        )
        val next = (listOf(item) + _securityAlerts.value).take(50)
        _securityAlerts.value = next
        saveSecurityAlerts(next)
        return Result.success(id)
    }

    fun resolveSecurityAlert(id: String, resolved: Boolean): Result<Unit> {
        val next = _securityAlerts.value.map {
            if (it.id == id) it.copy(resolved = resolved, updatedAt = Timestamp.now()) else it
        }
        _securityAlerts.value = next
        saveSecurityAlerts(next)
        return Result.success(Unit)
    }

    fun clearAllLocalData() {
        val clearVersion = logsWriteVersion.incrementAndGet()
        prefs.edit().clear().apply()
        runCatching {
            historyWriteExecutor.execute {
                if (logsWriteVersion.get() == clearVersion) {
                    runCatching { prefs.edit().remove(KEY_LOGS).apply() }
                }
            }
        }
        _profile.value = defaultProfile()
        _commandLogs.value = emptyList()
        _reminders.value = emptyList()
        _shortcuts.value = emptyList()
        _expenses.value = emptyList()
        _contactRules.value = emptyList()
        _memories.value = emptyList()
        _securityAlerts.value = emptyList()
        _shoppingItems.value = emptyList()
        _voiceNotes.value = emptyList()
        _packingItems.value = emptyList()
        _appAliases.value = emptyList()
        _emergencyCard.value = EmergencyCard()
        _privacyTelemetry.value = PrivacyTelemetry()
    }

    fun exportFullJson(): String {
        val root = JSONObject()
        val p = _profile.value
        root.put("profile", JSONObject().apply {
            put("displayName", p.displayName)
            put("assistantMode", p.assistantMode)
            put("languageMode", p.languageMode)
            put("wakeWord", p.wakeWord)
            put("sosContactName", p.sosContactName)
            put("sosContactPhone", p.sosContactPhone)
            put("darkTheme", p.darkTheme)
            put("drivingModeEnabled", p.drivingModeEnabled)
            put("focusModeEnabled", p.focusModeEnabled)
            put("voiceRepliesEnabled", p.voiceRepliesEnabled)
            put("batterySaverThreshold", p.batterySaverThreshold)
            put("replyTone", p.replyTone)
            put("speechRate", if (p.speechRate.isFinite()) p.speechRate else com.example.core.VoiceController.DEFAULT_FEMALE_RATE.toDouble())
            put("nightGuardEnabled", p.nightGuardEnabled)
            put("nightGuardStartHour", p.nightGuardStartHour)
            put("nightGuardEndHour", p.nightGuardEndHour)
            put("shakeSosEnabled", p.shakeSosEnabled)
            put("practiceBestScore", p.practiceBestScore)
            put("practiceCompletedCount", p.practiceCompletedCount)
            put("continuousListeningEnabled", p.continuousListeningEnabled)
            put("elderlyModeEnabled", p.elderlyModeEnabled)
            put("responseLength", p.responseLength)
            put("monthlyBudgetLimit", if (p.monthlyBudgetLimit.isFinite()) p.monthlyBudgetLimit else 0.0)
            put("offlineVoicePreferred", p.offlineVoicePreferred)
            put("hideVoiceUiEnabled", p.hideVoiceUiEnabled)
            put("postSpeechPatienceMs", p.postSpeechPatienceMs)
            put("speechContinuationMs", p.speechContinuationMs)
            put("voicePitch", if (p.voicePitch.isFinite()) p.voicePitch else com.example.core.VoiceController.DEFAULT_FEMALE_PITCH.toDouble())
            put("tutorialCompleted", p.tutorialCompleted)
            put("pronunciationStreak", p.pronunciationStreak)
            put("pronunciationHistoryCsv", p.pronunciationHistoryCsv)
        })
        val arrayKeys = listOf(
            KEY_REMINDERS, KEY_SHORTCUTS, KEY_EXPENSES, KEY_CONTACTS, KEY_MEMORIES, KEY_LOGS,
            KEY_SHOPPING, KEY_NOTES, KEY_PACKING, KEY_APP_ALIASES, KEY_ALERTS,
        )
        arrayKeys.forEach { key ->
            val safeArr = runCatching { JSONArray(prefs.getString(key, "[]") ?: "[]") }.getOrElse { JSONArray() }
            root.put(key, safeArr)
        }
        return root.toString()
    }

    fun importFullJson(jsonText: String): Result<Int> = runCatching {
        val root = JSONObject(jsonText)
        val editor = prefs.edit()
        var restoredItems = 0

        root.optJSONObject("profile")?.let { o ->
            val current = _profile.value
            val rawRate = o.optDouble("speechRate", current.speechRate)
            val rawBudget = o.optDouble("monthlyBudgetLimit", current.monthlyBudgetLimit)
            val restored = current.copy(
                displayName = o.optString("displayName", current.displayName).take(80),
                assistantMode = normalizeAssistantMode(o.optString("assistantMode", current.assistantMode), current.assistantMode),
                languageMode = normalizeLanguageMode(o.optString("languageMode", current.languageMode), current.languageMode),
                wakeWord = o.optString("wakeWord", current.wakeWord).take(40),
                sosContactName = o.optString("sosContactName", current.sosContactName).take(80),
                sosContactPhone = o.optString("sosContactPhone", current.sosContactPhone).take(32),
                darkTheme = o.optBoolean("darkTheme", current.darkTheme),
                drivingModeEnabled = o.optBoolean("drivingModeEnabled", current.drivingModeEnabled),
                focusModeEnabled = o.optBoolean("focusModeEnabled", current.focusModeEnabled),
                voiceRepliesEnabled = o.optBoolean("voiceRepliesEnabled", current.voiceRepliesEnabled),
                batterySaverThreshold = o.optLong("batterySaverThreshold", current.batterySaverThreshold).coerceIn(5L, 60L),
                replyTone = normalizeReplyTone(o.optString("replyTone", current.replyTone), current.replyTone),
                speechRate = (if (rawRate.isFinite()) rawRate else current.speechRate).coerceIn(0.65, 1.5),
                nightGuardEnabled = o.optBoolean("nightGuardEnabled", current.nightGuardEnabled),
                nightGuardStartHour = o.optInt("nightGuardStartHour", current.nightGuardStartHour).coerceIn(0, 23),
                nightGuardEndHour = o.optInt("nightGuardEndHour", current.nightGuardEndHour).coerceIn(0, 23),
                shakeSosEnabled = o.optBoolean("shakeSosEnabled", current.shakeSosEnabled),
                practiceBestScore = o.optInt("practiceBestScore", current.practiceBestScore).coerceIn(0, 100),
                practiceCompletedCount = o.optInt("practiceCompletedCount", current.practiceCompletedCount).coerceAtLeast(0),
                continuousListeningEnabled = o.optBoolean("continuousListeningEnabled", current.continuousListeningEnabled),
                elderlyModeEnabled = o.optBoolean("elderlyModeEnabled", current.elderlyModeEnabled),
                responseLength = normalizeResponseLength(o.optString("responseLength", current.responseLength), current.responseLength),
                monthlyBudgetLimit = (if (rawBudget.isFinite()) rawBudget else current.monthlyBudgetLimit).coerceAtLeast(0.0),
                offlineVoicePreferred = o.optBoolean("offlineVoicePreferred", current.offlineVoicePreferred),
                hideVoiceUiEnabled = o.optBoolean("hideVoiceUiEnabled", current.hideVoiceUiEnabled),
                postSpeechPatienceMs = o.optLong("postSpeechPatienceMs", current.postSpeechPatienceMs)
                    .coerceIn(
                        com.example.core.VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS,
                        com.example.core.VoiceTimingConfig.MAX_ALLOWED_POST_SPEECH_PATIENCE_MS,
                    ),
                speechContinuationMs = o.optLong("speechContinuationMs", current.speechContinuationMs)
                    .coerceIn(1_500L, 5_000L),
                voicePitch = o.optDouble("voicePitch", current.voicePitch)
                    .let { if (it.isFinite()) it else current.voicePitch }
                    .coerceIn(0.98, 1.15),
                tutorialCompleted = o.optBoolean("tutorialCompleted", current.tutorialCompleted),
                pronunciationStreak = o.optInt("pronunciationStreak", current.pronunciationStreak).coerceAtLeast(0),
                pronunciationHistoryCsv = o.optString("pronunciationHistoryCsv", current.pronunciationHistoryCsv).take(240),
            )
            _profile.value = restored
            saveProfile(restored)
        }

        val cappedKeys = mapOf(
            KEY_REMINDERS to 100,
            KEY_SHORTCUTS to 50,
            KEY_EXPENSES to 120,
            KEY_CONTACTS to 50,
            KEY_MEMORIES to 80,
            KEY_LOGS to 80,
            KEY_SHOPPING to 120,
            KEY_NOTES to 80,
            KEY_PACKING to 120,
            KEY_APP_ALIASES to 60,
            KEY_ALERTS to 50,
        )
        cappedKeys.forEach { (key, maxCount) ->
            root.optJSONArray(key)?.let { arr ->
                val sanitized = JSONArray()
                val limit = arr.length().coerceAtMost(maxCount)
                for (i in 0 until limit) {
                    val obj = arr.optJSONObject(i) ?: continue
                    sanitizeImportedObject(key, obj)
                    sanitized.put(obj)
                    restoredItems += 1
                }
                editor.putString(key, sanitized.toString())
            }
        }
        editor.apply()
        _commandLogs.value = loadCommandLogs()
        _reminders.value = loadReminders()
        _shortcuts.value = loadShortcuts()
        _expenses.value = loadExpenses()
        _contactRules.value = loadContactRules()
        _memories.value = loadMemories()
        _securityAlerts.value = loadSecurityAlerts()
        _shoppingItems.value = loadShoppingItems()
        _voiceNotes.value = loadVoiceNotes()
        _packingItems.value = loadPackingItems()
        _appAliases.value = loadAppAliases()
        restoredItems
    }

    private fun sanitizeImportedObject(key: String, obj: JSONObject) {
        val textFields = when (key) {
            KEY_LOGS -> listOf("rawCommand", "aiSummary", "targetValue", "responseText")
            KEY_REMINDERS -> listOf("title", "locationTag")
            KEY_SHORTCUTS -> listOf("triggerPhrase", "title")
            KEY_EXPENSES -> listOf("title", "merchant", "note")
            KEY_CONTACTS -> listOf("contactName", "phoneOrEmail")
            KEY_MEMORIES -> listOf("topic", "content")
            KEY_SHOPPING -> listOf("name")
            KEY_NOTES -> listOf("title")
            KEY_PACKING -> listOf("tripName", "itemName")
            KEY_APP_ALIASES -> listOf("alias", "targetLabel")
            KEY_ALERTS -> listOf("summary", "sourceText")
            else -> emptyList()
        }
        textFields.forEach { field ->
            if (obj.has(field)) {
                val orig = obj.optString(field)
                val safe = com.example.core.PrivacyRedactor.redact(orig)
                if (safe != orig) obj.put(field, safe)
            }
        }
        if (key == KEY_NOTES) {
            obj.optJSONArray("bullets")?.let { bullets ->
                val cleanBullets = JSONArray()
                for (i in 0 until bullets.length().coerceAtMost(20)) {
                    val b = bullets.optString(i).trim()
                    if (b.isNotBlank()) cleanBullets.put(com.example.core.PrivacyRedactor.redact(b).take(240))
                }
                obj.put("bullets", cleanBullets)
            }
        }
        if (key == KEY_SHORTCUTS) {
            obj.optJSONArray("actions")?.let { actions ->
                val cleanActions = JSONArray()
                for (i in 0 until actions.length().coerceAtMost(20)) {
                    val a = actions.optString(i).trim()
                    if (a.isNotBlank()) cleanActions.put(com.example.core.PrivacyRedactor.redact(a).take(160))
                }
                obj.put("actions", cleanActions)
            }
        }
        if (key == KEY_LOGS) {
            obj.optJSONArray("steps")?.let { steps ->
                val cleanSteps = JSONArray()
                for (i in 0 until steps.length().coerceAtMost(25)) {
                    val s = steps.optString(i).trim()
                    if (s.isNotBlank()) cleanSteps.put(com.example.core.PrivacyRedactor.redact(s).take(200))
                }
                obj.put("steps", cleanSteps)
            }
            val rl = obj.optString("riskLevel", "LOW").uppercase()
            obj.put("riskLevel", if (rl in setOf("LOW", "MEDIUM", "HIGH")) rl else "LOW")
            val src = obj.optString("inputSource", "TYPED").uppercase()
            obj.put("inputSource", if (src == "VOICE") "VOICE" else "TYPED")
        }
        if (key == KEY_EXPENSES) {
            if (obj.has("amount")) {
                val amt = obj.optDouble("amount", 0.0)
                if (!amt.isFinite() || amt < 0.0) obj.put("amount", 0.0)
            }
            val et = obj.optString("entryType", "EXPENSE").uppercase()
            obj.put("entryType", if (et == "INCOME") "INCOME" else "EXPENSE")
        }
        if (key == KEY_ALERTS) {
            val sev = obj.optString("severity", "MEDIUM").uppercase()
            obj.put("severity", if (sev in setOf("LOW", "MEDIUM", "HIGH")) sev else "MEDIUM")
        }
    }

    private fun newId(prefix: String) = "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(12)}"

    private fun defaultProfile() = UserProfile(
        id = LOCAL_UID,
        userId = LOCAL_UID,
        displayName = "শুভ ব্যবহারকারী",
        email = "লোকাল প্রাইভেট মোড",
        assistantMode = "AUTO",
        languageMode = "BN_EN",
        wakeWord = "হে শুভ",
        darkTheme = true,
        voiceRepliesEnabled = true,
        batterySaverThreshold = 20L,
    )

    private fun loadProfile(): UserProfile {
        val raw = prefs.getString(KEY_PROFILE, null) ?: return defaultProfile()
        return try {
            val o = JSONObject(raw)
            val defaultRate = com.example.core.VoiceController.DEFAULT_FEMALE_RATE.toDouble()
            val rawRate = o.optDouble("speechRate", defaultRate)
            val rawBudget = o.optDouble("monthlyBudgetLimit", 0.0)
            UserProfile(
                id = LOCAL_UID,
                userId = LOCAL_UID,
                displayName = o.optString("displayName", "শুভ ব্যবহারকারী"),
                email = o.optString("email", "লোকাল প্রাইভেট মোড"),
                assistantMode = normalizeAssistantMode(o.optString("assistantMode", "AUTO"), "AUTO"),
                languageMode = normalizeLanguageMode(o.optString("languageMode", "BN_EN"), "BN_EN"),
                wakeWord = o.optString("wakeWord", "হে শুভ"),
                voicePinHash = o.optString("voicePinHash", ""),
                voicePinSalt = o.optString("voicePinSalt", ""),
                sosContactName = o.optString("sosContactName", ""),
                sosContactPhone = o.optString("sosContactPhone", ""),
                darkTheme = o.optBoolean("darkTheme", true),
                drivingModeEnabled = o.optBoolean("drivingModeEnabled", false),
                focusModeEnabled = o.optBoolean("focusModeEnabled", false),
                voiceRepliesEnabled = o.optBoolean("voiceRepliesEnabled", true),
                batterySaverThreshold = o.optLong("batterySaverThreshold", 20L).coerceIn(5L, 60L),
                replyTone = normalizeReplyTone(o.optString("replyTone", "FRIENDLY"), "FRIENDLY"),
                speechRate = (if (rawRate.isFinite()) rawRate else defaultRate).coerceIn(0.65, 1.5),
                nightGuardEnabled = o.optBoolean("nightGuardEnabled", false),
                nightGuardStartHour = o.optInt("nightGuardStartHour", 23).coerceIn(0, 23),
                nightGuardEndHour = o.optInt("nightGuardEndHour", 6).coerceIn(0, 23),
                shakeSosEnabled = o.optBoolean("shakeSosEnabled", false),
                practiceBestScore = o.optInt("practiceBestScore", 0).coerceIn(0, 100),
                practiceCompletedCount = o.optInt("practiceCompletedCount", 0).coerceAtLeast(0),
                continuousListeningEnabled = o.optBoolean("continuousListeningEnabled", false),
                elderlyModeEnabled = o.optBoolean("elderlyModeEnabled", false),
                responseLength = o.optString("responseLength", "MEDIUM"),
                monthlyBudgetLimit = (if (rawBudget.isFinite()) rawBudget else 0.0).coerceAtLeast(0.0),
                offlineVoicePreferred = o.optBoolean("offlineVoicePreferred", false),
                hideVoiceUiEnabled = o.optBoolean("hideVoiceUiEnabled", false),
                postSpeechPatienceMs = o.optLong(
                    "postSpeechPatienceMs",
                    com.example.core.VoiceTimingConfig.DEFAULT_POST_SPEECH_PATIENCE_MS,
                ).coerceIn(
                    com.example.core.VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS,
                    com.example.core.VoiceTimingConfig.MAX_ALLOWED_POST_SPEECH_PATIENCE_MS,
                ),
                speechContinuationMs = o.optLong(
                    "speechContinuationMs",
                    com.example.core.VoiceTimingConfig.DEFAULT_POSSIBLY_COMPLETE_MS,
                ).coerceIn(1_500L, 5_000L),
                voicePitch = o.optDouble("voicePitch", com.example.core.VoiceController.DEFAULT_FEMALE_PITCH.toDouble())
                    .let { if (it.isFinite()) it else com.example.core.VoiceController.DEFAULT_FEMALE_PITCH.toDouble() }
                    .coerceIn(0.98, 1.15),
                tutorialCompleted = o.optBoolean("tutorialCompleted", false),
                pronunciationStreak = o.optInt("pronunciationStreak", 0).coerceAtLeast(0),
                pronunciationHistoryCsv = o.optString("pronunciationHistoryCsv", ""),
            )
        } catch (_: Exception) {
            defaultProfile()
        }
    }

    private fun saveProfile(p: UserProfile) {
        val o = JSONObject().apply {
            put("displayName", p.displayName)
            put("email", p.email)
            put("assistantMode", p.assistantMode)
            put("languageMode", p.languageMode)
            put("wakeWord", p.wakeWord)
            put("voicePinHash", p.voicePinHash)
            put("voicePinSalt", p.voicePinSalt)
            put("sosContactName", p.sosContactName)
            put("sosContactPhone", p.sosContactPhone)
            put("darkTheme", p.darkTheme)
            put("drivingModeEnabled", p.drivingModeEnabled)
            put("focusModeEnabled", p.focusModeEnabled)
            put("voiceRepliesEnabled", p.voiceRepliesEnabled)
            put("batterySaverThreshold", p.batterySaverThreshold)
            put("replyTone", p.replyTone)
            put("speechRate", p.speechRate)
            put("nightGuardEnabled", p.nightGuardEnabled)
            put("nightGuardStartHour", p.nightGuardStartHour)
            put("nightGuardEndHour", p.nightGuardEndHour)
            put("shakeSosEnabled", p.shakeSosEnabled)
            put("practiceBestScore", p.practiceBestScore)
            put("practiceCompletedCount", p.practiceCompletedCount)
            put("continuousListeningEnabled", p.continuousListeningEnabled)
            put("elderlyModeEnabled", p.elderlyModeEnabled)
            put("responseLength", p.responseLength)
            put("monthlyBudgetLimit", p.monthlyBudgetLimit)
            put("offlineVoicePreferred", p.offlineVoicePreferred)
            put("hideVoiceUiEnabled", p.hideVoiceUiEnabled)
            put("postSpeechPatienceMs", p.postSpeechPatienceMs)
            put("speechContinuationMs", p.speechContinuationMs)
            put("voicePitch", p.voicePitch)
            put("tutorialCompleted", p.tutorialCompleted)
            put("pronunciationStreak", p.pronunciationStreak)
            put("pronunciationHistoryCsv", p.pronunciationHistoryCsv)
        }
        prefs.edit().putString(KEY_PROFILE, o.toString()).apply()
    }

    private fun loadCommandLogs(): List<CommandLog> = readArray(KEY_LOGS) { o ->
        CommandLog(
            id = o.optString("id"),
            userId = LOCAL_UID,
            rawCommand = o.optString("rawCommand"),
            normalizedIntent = o.optString("normalizedIntent"),
            actionType = o.optString("actionType", "CHAT_REPLY"),
            riskLevel = o.optString("riskLevel", "LOW"),
            executionMode = o.optString("executionMode", "AUTO"),
            status = o.optString("status", "COMPLETED"),
            aiSummary = o.optString("aiSummary"),
            targetValue = o.optString("targetValue"),
            steps = readStringList(o.optJSONArray("steps")),
            inputSource = if (o.optString("inputSource", "TYPED").equals("VOICE", ignoreCase = true)) "VOICE" else "TYPED",
            responseText = o.optString("responseText", ""),
            timestampMs = o.optLong("timestampMs", 0L),
        )
    }

    private fun saveCommandLogs(items: List<CommandLog>) {
        // Snapshot immutable list reference on caller thread; serialize JSON & write asynchronously (FIFO).
        val version = logsWriteVersion.incrementAndGet()
        runCatching {
            historyWriteExecutor.execute {
                if (logsWriteVersion.get() != version) return@execute
                runCatching {
                    writeArray(KEY_LOGS, items) { item ->
                        JSONObject().apply {
                            put("id", item.id)
                            put("rawCommand", item.rawCommand)
                            put("normalizedIntent", item.normalizedIntent)
                            put("actionType", item.actionType)
                            put("riskLevel", item.riskLevel)
                            put("executionMode", item.executionMode)
                            put("status", item.status)
                            put("aiSummary", item.aiSummary)
                            put("targetValue", item.targetValue)
                            put("steps", JSONArray(item.steps))
                            put("inputSource", if (item.inputSource.equals("VOICE", ignoreCase = true)) "VOICE" else "TYPED")
                            put("responseText", item.responseText)
                            put("timestampMs", item.timestampMs)
                        }
                    }
                }
            }
        }
    }

    private fun loadReminders(): List<AssistantReminder> = readArray(KEY_REMINDERS) { o ->
        AssistantReminder(
            id = o.optString("id"),
            userId = LOCAL_UID,
            title = o.optString("title"),
            category = o.optString("category", "GENERAL"),
            scheduledTimeText = o.optString("scheduledTimeText"),
            locationTag = o.optString("locationTag"),
            completed = o.optBoolean("completed", false),
            source = o.optString("source", "MANUAL"),
        )
    }

    private fun saveReminders(items: List<AssistantReminder>) = writeArray(KEY_REMINDERS, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("category", item.category)
            put("scheduledTimeText", item.scheduledTimeText)
            put("locationTag", item.locationTag)
            put("completed", item.completed)
            put("source", item.source)
        }
    }

    private fun loadShortcuts(): List<ShortcutRoutine> = readArray(KEY_SHORTCUTS) { o ->
        ShortcutRoutine(
            id = o.optString("id"),
            userId = LOCAL_UID,
            triggerPhrase = o.optString("triggerPhrase"),
            title = o.optString("title"),
            actions = readStringList(o.optJSONArray("actions")),
            autoRun = o.optBoolean("autoRun", true),
            usageCount = o.optLong("usageCount", 0L),
        )
    }

    private fun saveShortcuts(items: List<ShortcutRoutine>) = writeArray(KEY_SHORTCUTS, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("triggerPhrase", item.triggerPhrase)
            put("title", item.title)
            put("actions", JSONArray(item.actions))
            put("autoRun", item.autoRun)
            put("usageCount", item.usageCount)
        }
    }

    private fun loadExpenses(): List<ExpenseEntry> = readArray(KEY_EXPENSES) { o ->
        val rawAmt = o.optDouble("amount", 0.0)
        val createdAtMs = o.optLong("createdAtMs", 0L)
        ExpenseEntry(
            id = o.optString("id"),
            userId = LOCAL_UID,
            title = o.optString("title"),
            amount = if (rawAmt.isFinite() && rawAmt >= 0.0) rawAmt else 0.0,
            currency = o.optString("currency", "BDT"),
            category = o.optString("category", "General"),
            entryType = o.optString("entryType", "EXPENSE"),
            merchant = o.optString("merchant"),
            note = o.optString("note"),
            createdAt = if (createdAtMs > 0L) Timestamp(java.util.Date(createdAtMs)) else null,
        )
    }

    private fun saveExpenses(items: List<ExpenseEntry>) = writeArray(KEY_EXPENSES, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("amount", if (item.amount.isFinite()) item.amount else 0.0)
            put("currency", item.currency)
            put("category", item.category)
            put("entryType", item.entryType)
            put("merchant", item.merchant)
            put("note", item.note)
            put("createdAtMs", item.createdAt?.toDate()?.time ?: System.currentTimeMillis())
        }
    }

    private fun loadContactRules(): List<ContactRule> = readArray(KEY_CONTACTS) { o ->
        ContactRule(
            id = o.optString("id"),
            userId = LOCAL_UID,
            contactName = o.optString("contactName"),
            phoneOrEmail = o.optString("phoneOrEmail"),
            relationship = o.optString("relationship", "OFFICE"),
            replyLanguage = o.optString("replyLanguage", "EN"),
            tone = o.optString("tone", "FORMAL"),
        )
    }

    private fun saveContactRules(items: List<ContactRule>) = writeArray(KEY_CONTACTS, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("contactName", item.contactName)
            put("phoneOrEmail", item.phoneOrEmail)
            put("relationship", item.relationship)
            put("replyLanguage", item.replyLanguage)
            put("tone", item.tone)
        }
    }

    private fun loadMemories(): List<MemoryFact> = readArray(KEY_MEMORIES) { o ->
        MemoryFact(
            id = o.optString("id"),
            userId = LOCAL_UID,
            topic = o.optString("topic"),
            content = o.optString("content"),
            category = o.optString("category", "HABIT"),
        )
    }

    private fun saveMemories(items: List<MemoryFact>) = writeArray(KEY_MEMORIES, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("topic", item.topic)
            put("content", item.content)
            put("category", item.category)
        }
    }

    private fun loadSecurityAlerts(): List<SecurityAlert> = readArray(KEY_ALERTS) { o ->
        SecurityAlert(
            id = o.optString("id"),
            userId = LOCAL_UID,
            alertType = o.optString("alertType", "SCAM_LINK"),
            severity = o.optString("severity", "LOW"),
            summary = o.optString("summary"),
            sourceText = o.optString("sourceText"),
            resolved = o.optBoolean("resolved", false),
            timestampMs = o.optLong("timestampMs", 0L),
        )
    }

    private fun saveSecurityAlerts(items: List<SecurityAlert>) = writeArray(KEY_ALERTS, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("alertType", item.alertType)
            put("severity", item.severity)
            put("summary", item.summary)
            put("sourceText", item.sourceText)
            put("resolved", item.resolved)
            put("timestampMs", item.timestampMs)
        }
    }

    private fun <T> readArray(key: String, mapper: (JSONObject) -> T): List<T> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                runCatching { mapper(arr.getJSONObject(i)) }.getOrNull()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun <T> writeArray(key: String, items: List<T>, mapper: (T) -> JSONObject) {
        val arr = JSONArray()
        items.forEach { arr.put(mapper(it)) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun readStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
    }

    private fun loadShoppingItems(): List<ShoppingItem> = readArray(KEY_SHOPPING) { o ->
        ShoppingItem(
            id = o.optString("id"),
            name = o.optString("name"),
            quantity = o.optString("quantity"),
            purchased = o.optBoolean("purchased", false),
            createdAtMs = o.optLong("createdAtMs", 0L),
        )
    }

    private fun saveShoppingItems(items: List<ShoppingItem>) = writeArray(KEY_SHOPPING, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("name", item.name)
            put("quantity", item.quantity)
            put("purchased", item.purchased)
            put("createdAtMs", item.createdAtMs)
        }
    }

    private fun loadVoiceNotes(): List<VoiceNote> = readArray(KEY_NOTES) { o ->
        VoiceNote(
            id = o.optString("id"),
            title = o.optString("title"),
            bullets = readStringList(o.optJSONArray("bullets")),
            category = o.optString("category", "GENERAL"),
            createdAtMs = o.optLong("createdAtMs", 0L),
        )
    }

    private fun saveVoiceNotes(items: List<VoiceNote>) = writeArray(KEY_NOTES, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("bullets", JSONArray(item.bullets))
            put("category", item.category)
            put("createdAtMs", item.createdAtMs)
        }
    }

    private fun loadPackingItems(): List<PackingItem> = readArray(KEY_PACKING) { o ->
        PackingItem(
            id = o.optString("id"),
            tripName = o.optString("tripName", "সাধারণ ভ্রমণ"),
            itemName = o.optString("itemName"),
            packed = o.optBoolean("packed", false),
        )
    }

    private fun savePackingItems(items: List<PackingItem>) = writeArray(KEY_PACKING, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("tripName", item.tripName)
            put("itemName", item.itemName)
            put("packed", item.packed)
        }
    }

    private fun loadAppAliases(): List<CustomAppAlias> = readArray(KEY_APP_ALIASES) { o ->
        CustomAppAlias(
            id = o.optString("id"),
            alias = o.optString("alias"),
            targetPackage = o.optString("targetPackage"),
            targetLabel = o.optString("targetLabel"),
        )
    }

    private fun saveAppAliases(items: List<CustomAppAlias>) = writeArray(KEY_APP_ALIASES, items) { item ->
        JSONObject().apply {
            put("id", item.id)
            put("alias", item.alias)
            put("targetPackage", item.targetPackage)
            put("targetLabel", item.targetLabel)
        }
    }

    private fun loadEmergencyCard(): EmergencyCard {
        val raw = prefs.getString(KEY_EMERGENCY_CARD, null) ?: return EmergencyCard()
        return try {
            val o = JSONObject(raw)
            EmergencyCard(
                fullName = o.optString("fullName"),
                bloodGroup = o.optString("bloodGroup"),
                allergies = o.optString("allergies"),
                conditions = o.optString("conditions"),
                emergencyContactName = o.optString("emergencyContactName"),
                emergencyContactPhone = o.optString("emergencyContactPhone"),
            )
        } catch (_: Exception) {
            EmergencyCard()
        }
    }

    private fun loadPrivacyTelemetry(): PrivacyTelemetry {
        val raw = prefs.getString(KEY_TELEMETRY, null) ?: return PrivacyTelemetry()
        return try {
            val o = JSONObject(raw)
            PrivacyTelemetry(
                localActionsCount = o.optInt("localActionsCount", 0),
                cloudRequestsCount = o.optInt("cloudRequestsCount", 0),
                redactedSecretsCount = o.optInt("redactedSecretsCount", 0),
                lastUpdatedMs = o.optLong("lastUpdatedMs", 0L),
            )
        } catch (_: Exception) {
            PrivacyTelemetry()
        }
    }

    companion object {
        private const val PREFS_NAME = "shuvo_ai_local_store"
        private const val LOCAL_UID = "local_private_user"
        private const val KEY_PROFILE = "profile"
        private const val KEY_LOGS = "command_logs"
        private const val KEY_REMINDERS = "reminders"
        private const val KEY_SHORTCUTS = "shortcuts"
        private const val KEY_EXPENSES = "expenses"
        private const val KEY_CONTACTS = "contact_rules"
        private const val KEY_MEMORIES = "memories"
        private const val KEY_ALERTS = "security_alerts"
        private const val KEY_SHOPPING = "shopping_items"
        private const val KEY_NOTES = "voice_notes"
        private const val KEY_PACKING = "packing_items"
        private const val KEY_APP_ALIASES = "app_aliases"
        private const val KEY_EMERGENCY_CARD = "emergency_card"
        private const val KEY_TELEMETRY = "privacy_telemetry"
    }
}
