package com.example.data

import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Multi-user isolated Firestore repository.
 * Every read and write is strictly scoped under /users/{uid}/... matching firestore.rules.
 */
class ShuvoRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    private fun requireUserId(expectedUid: String): String {
        val current = auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google before saving data.")
        check(current == expectedUid) { "Active account changed; refusing cross-user operation." }
        return current
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    fun observeProfile(uid: String): Flow<UserProfile?> = flow {
        val path = "users/$uid"
        emitAll(
            userDoc(uid).snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error -> logFlowError(error, OperationType.GET, path, uid); throw error }
        )
    }

    suspend fun ensureUserProfile(
        uid: String,
        displayName: String,
        email: String,
    ): Result<Unit> = runCatchingFirestore(OperationType.CREATE, "users/$uid") {
        val verifiedUid = requireUserId(uid)
        val ref = userDoc(verifiedUid)
        val existing = ref.get().await()
        if (!existing.exists()) {
            val payload = mapOf(
                "userId" to verifiedUid,
                "displayName" to displayName.trim().ifBlank { "Shuvo User" }.take(80),
                "email" to email.trim().take(160),
                "assistantMode" to "AUTO",
                "languageMode" to "BN_EN",
                "wakeWord" to "হে শুভ",
                "voicePinHash" to "",
                "voicePinSalt" to "",
                "sosContactName" to "",
                "sosContactPhone" to "",
                "darkTheme" to true,
                "drivingModeEnabled" to false,
                "focusModeEnabled" to false,
                "voiceRepliesEnabled" to true,
                "batterySaverThreshold" to 20L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
        }
    }

    suspend fun updateProfileFields(uid: String, updates: Map<String, Any>): Result<Unit> =
        runCatchingFirestore(OperationType.UPDATE, "users/$uid") {
            val verifiedUid = requireUserId(uid)
            val safe = updates.toMutableMap().apply {
                remove("userId")
                remove("createdAt")
                put("updatedAt", FieldValue.serverTimestamp())
            }
            userDoc(verifiedUid).update(safe).await()
        }

    // --- Command Logs ---
    fun observeCommandLogs(uid: String): Flow<List<CommandLog>> =
        observeSubcollection(uid, "command_logs", CommandLog::class.java, limit = 50)

    suspend fun addCommandLog(uid: String, log: CommandLog): Result<String> =
        runCatchingFirestore(OperationType.CREATE, "users/$uid/command_logs") {
            val verifiedUid = requireUserId(uid)
            val ref = userDoc(verifiedUid).collection("command_logs").document()
            val payload = mapOf(
                "userId" to verifiedUid,
                "rawCommand" to log.rawCommand.trim().ifBlank { "Command" }.take(500),
                "normalizedIntent" to log.normalizedIntent.trim().ifBlank { "GENERAL" }.take(120),
                "actionType" to log.actionType.trim().ifBlank { "CHAT_REPLY" }.take(40),
                "riskLevel" to log.riskLevel.takeIf { it in setOf("LOW", "MEDIUM", "HIGH") }.orEmpty().ifBlank { "LOW" },
                "executionMode" to log.executionMode.takeIf { it in setOf("AUTO", "MANUAL") }.orEmpty().ifBlank { "AUTO" },
                "status" to log.status.takeIf { it in setOf("COMPLETED", "AWAITING_CONFIRM", "UNDONE", "CANCELLED", "FAILED") }.orEmpty().ifBlank { "COMPLETED" },
                "aiSummary" to log.aiSummary.trim().ifBlank { "Done" }.take(1200),
                "targetValue" to log.targetValue.trim().take(300),
                "steps" to log.steps.take(10).map { it.take(140) },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
            ref.id
        }

    suspend fun updateCommandStatus(uid: String, logId: String, status: String, summary: String? = null): Result<Unit> =
        runCatchingFirestore(OperationType.UPDATE, "users/$uid/command_logs/$logId") {
            val verifiedUid = requireUserId(uid)
            require(logId.isNotBlank())
            val map = mutableMapOf<String, Any>(
                "status" to status,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (summary != null) map["aiSummary"] = summary.take(1200)
            userDoc(verifiedUid).collection("command_logs").document(logId).update(map).await()
        }

    // --- Reminders ---
    fun observeReminders(uid: String): Flow<List<AssistantReminder>> =
        observeSubcollection(uid, "reminders", AssistantReminder::class.java, limit = 100)

    suspend fun addReminder(uid: String, reminder: AssistantReminder): Result<String> =
        runCatchingFirestore(OperationType.CREATE, "users/$uid/reminders") {
            val verifiedUid = requireUserId(uid)
            val ref = userDoc(verifiedUid).collection("reminders").document()
            val payload = mapOf(
                "userId" to verifiedUid,
                "title" to reminder.title.trim().ifBlank { "Reminder" }.take(200),
                "category" to reminder.category.takeIf { it in setOf("GENERAL", "MEDICINE", "WATER", "MEETING", "BILL", "SHOPPING", "TRAVEL") }.orEmpty().ifBlank { "GENERAL" },
                "scheduledTimeText" to reminder.scheduledTimeText.trim().take(120),
                "locationTag" to reminder.locationTag.trim().take(120),
                "completed" to reminder.completed,
                "source" to reminder.source.trim().ifBlank { "MANUAL" }.take(40),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
            ref.id
        }

    suspend fun toggleReminder(uid: String, reminderId: String, completed: Boolean): Result<Unit> =
        runCatchingFirestore(OperationType.UPDATE, "users/$uid/reminders/$reminderId") {
            val verifiedUid = requireUserId(uid)
            userDoc(verifiedUid).collection("reminders").document(reminderId)
                .update(mapOf("completed" to completed, "updatedAt" to FieldValue.serverTimestamp()))
                .await()
        }

    suspend fun deleteReminder(uid: String, reminderId: String): Result<Unit> =
        runCatchingFirestore(OperationType.DELETE, "users/$uid/reminders/$reminderId") {
            val verifiedUid = requireUserId(uid)
            userDoc(verifiedUid).collection("reminders").document(reminderId).delete().await()
        }

    // --- Shortcuts ---
    fun observeShortcuts(uid: String): Flow<List<ShortcutRoutine>> =
        observeSubcollection(uid, "shortcuts", ShortcutRoutine::class.java, limit = 50)

    suspend fun addShortcut(uid: String, shortcut: ShortcutRoutine): Result<String> =
        runCatchingFirestore(OperationType.CREATE, "users/$uid/shortcuts") {
            val verifiedUid = requireUserId(uid)
            val ref = userDoc(verifiedUid).collection("shortcuts").document()
            val payload = mapOf(
                "userId" to verifiedUid,
                "triggerPhrase" to shortcut.triggerPhrase.trim().ifBlank { "Shortcut" }.take(60),
                "title" to shortcut.title.trim().ifBlank { shortcut.triggerPhrase }.take(100),
                "actions" to shortcut.actions.take(10).map { it.trim().take(140) },
                "autoRun" to shortcut.autoRun,
                "usageCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
            ref.id
        }

    suspend fun incrementShortcutUsage(uid: String, shortcutId: String): Result<Unit> =
        runCatchingFirestore(OperationType.UPDATE, "users/$uid/shortcuts/$shortcutId") {
            val verifiedUid = requireUserId(uid)
            userDoc(verifiedUid).collection("shortcuts").document(shortcutId)
                .update(
                    mapOf(
                        "usageCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
        }

    suspend fun deleteShortcut(uid: String, shortcutId: String): Result<Unit> =
        runCatchingFirestore(OperationType.DELETE, "users/$uid/shortcuts/$shortcutId") {
            val verifiedUid = requireUserId(uid)
            userDoc(verifiedUid).collection("shortcuts").document(shortcutId).delete().await()
        }

    // --- Expenses ---
    fun observeExpenses(uid: String): Flow<List<ExpenseEntry>> =
        observeSubcollection(uid, "expenses", ExpenseEntry::class.java, limit = 100)

    suspend fun addExpense(uid: String, entry: ExpenseEntry): Result<String> =
        runCatchingFirestore(OperationType.CREATE, "users/$uid/expenses") {
            val verifiedUid = requireUserId(uid)
            require(entry.amount > 0.0) { "Amount must be greater than zero." }
            val ref = userDoc(verifiedUid).collection("expenses").document()
            val payload = mapOf(
                "userId" to verifiedUid,
                "title" to entry.title.trim().ifBlank { "Entry" }.take(120),
                "amount" to entry.amount.coerceIn(0.01, 100_000_000.0),
                "currency" to entry.currency.trim().ifBlank { "BDT" }.take(8),
                "category" to entry.category.trim().ifBlank { "General" }.take(40),
                "entryType" to if (entry.entryType == "INCOME") "INCOME" else "EXPENSE",
                "merchant" to entry.merchant.trim().take(80),
                "note" to entry.note.trim().take(300),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
            ref.id
        }

    suspend fun deleteExpense(uid: String, expenseId: String): Result<Unit> =
        runCatchingFirestore(OperationType.DELETE, "users/$uid/expenses/$expenseId") {
            val verifiedUid = requireUserId(uid)
            userDoc(verifiedUid).collection("expenses").document(expenseId).delete().await()
        }

    // --- Contact Tone Rules ---
    fun observeContactRules(uid: String): Flow<List<ContactRule>> =
        observeSubcollection(uid, "contact_rules", ContactRule::class.java, limit = 50)

    suspend fun addContactRule(uid: String, rule: ContactRule): Result<String> =
        runCatchingFirestore(OperationType.CREATE, "users/$uid/contact_rules") {
            val verifiedUid = requireUserId(uid)
            val ref = userDoc(verifiedUid).collection("contact_rules").document()
            val payload = mapOf(
                "userId" to verifiedUid,
                "contactName" to rule.contactName.trim().ifBlank { "Contact" }.take(80),
                "phoneOrEmail" to rule.phoneOrEmail.trim().take(120),
                "relationship" to rule.relationship.takeIf { it in setOf("OFFICE", "FAMILY", "FRIEND", "VIP") }.orEmpty().ifBlank { "OFFICE" },
                "replyLanguage" to if (rule.replyLanguage == "BN") "BN" else "EN",
                "tone" to rule.tone.takeIf { it in setOf("FORMAL", "WARM", "BRIEF") }.orEmpty().ifBlank { "FORMAL" },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
            ref.id
        }

    suspend fun deleteContactRule(uid: String, ruleId: String): Result<Unit> =
        runCatchingFirestore(OperationType.DELETE, "users/$uid/contact_rules/$ruleId") {
            val verifiedUid = requireUserId(uid)
            userDoc(verifiedUid).collection("contact_rules").document(ruleId).delete().await()
        }

    // --- Memory Facts ---
    fun observeMemories(uid: String): Flow<List<MemoryFact>> =
        observeSubcollection(uid, "memories", MemoryFact::class.java, limit = 80)

    suspend fun addMemory(uid: String, fact: MemoryFact): Result<String> =
        runCatchingFirestore(OperationType.CREATE, "users/$uid/memories") {
            val verifiedUid = requireUserId(uid)
            val ref = userDoc(verifiedUid).collection("memories").document()
            val payload = mapOf(
                "userId" to verifiedUid,
                "topic" to fact.topic.trim().ifBlank { "Note" }.take(100),
                "content" to fact.content.trim().ifBlank { "Detail" }.take(1000),
                "category" to fact.category.takeIf { it in setOf("HABIT", "PREFERENCE", "FEEDBACK", "CALL_SUMMARY", "LEARNING") }.orEmpty().ifBlank { "HABIT" },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
            ref.id
        }

    suspend fun deleteMemory(uid: String, memoryId: String): Result<Unit> =
        runCatchingFirestore(OperationType.DELETE, "users/$uid/memories/$memoryId") {
            val verifiedUid = requireUserId(uid)
            userDoc(verifiedUid).collection("memories").document(memoryId).delete().await()
        }

    // --- Security Alerts ---
    fun observeSecurityAlerts(uid: String): Flow<List<SecurityAlert>> =
        observeSubcollection(uid, "security_alerts", SecurityAlert::class.java, limit = 50)

    suspend fun addSecurityAlert(uid: String, alert: SecurityAlert): Result<String> =
        runCatchingFirestore(OperationType.CREATE, "users/$uid/security_alerts") {
            val verifiedUid = requireUserId(uid)
            val ref = userDoc(verifiedUid).collection("security_alerts").document()
            val payload = mapOf(
                "userId" to verifiedUid,
                "alertType" to alert.alertType.takeIf { it in setOf("SCAM_LINK", "SOS_TRIGGER", "WRONG_PIN", "PERMISSION_AUDIT") }.orEmpty().ifBlank { "SCAM_LINK" },
                "severity" to alert.severity.takeIf { it in setOf("LOW", "MEDIUM", "HIGH") }.orEmpty().ifBlank { "MEDIUM" },
                "summary" to alert.summary.trim().ifBlank { "Alert" }.take(500),
                "sourceText" to alert.sourceText.trim().take(1000),
                "resolved" to alert.resolved,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            ref.set(payload).await()
            ref.id
        }

    suspend fun resolveSecurityAlert(uid: String, alertId: String, resolved: Boolean): Result<Unit> =
        runCatchingFirestore(OperationType.UPDATE, "users/$uid/security_alerts/$alertId") {
            val verifiedUid = requireUserId(uid)
            userDoc(verifiedUid).collection("security_alerts").document(alertId)
                .update(mapOf("resolved" to resolved, "updatedAt" to FieldValue.serverTimestamp()))
                .await()
        }

    private fun <T : Any> observeSubcollection(
        uid: String,
        collection: String,
        clazz: Class<T>,
        limit: Long,
    ): Flow<List<T>> = flow {
        val path = "users/$uid/$collection"
        emitAll(
            userDoc(uid).collection(collection)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(limit)
                .snapshots()
                .map { snap -> snap.toObjects(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    logFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    private fun logFlowError(error: Throwable, op: OperationType, path: String, uid: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        if (auth.currentUser?.uid == uid) {
            handleFirestoreError(firestoreError ?: error, op, path)
        }
    }

    private suspend fun <T> runCatchingFirestore(
        operationType: OperationType,
        path: String,
        block: suspend () -> T,
    ): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, operationType, path)
        Result.failure(e)
    }
}
