package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "User",
    val email: String = "",
    val assistantMode: String = "AUTO",
    val languageMode: String = "BN_EN",
    val wakeWord: String = "হে শুভ",
    val voicePinHash: String = "",
    val voicePinSalt: String = "",
    val sosContactName: String = "",
    val sosContactPhone: String = "",
    val darkTheme: Boolean = true,
    val drivingModeEnabled: Boolean = false,
    val focusModeEnabled: Boolean = false,
    val voiceRepliesEnabled: Boolean = true,
    val batterySaverThreshold: Long = 20L,
    val replyTone: String = "FRIENDLY", // FRIENDLY, PROFESSIONAL, CONCISE
    val speechRate: Double = com.example.core.VoiceController.DEFAULT_FEMALE_RATE.toDouble(),
    val nightGuardEnabled: Boolean = false,
    val nightGuardStartHour: Int = 23,
    val nightGuardEndHour: Int = 6,
    val shakeSosEnabled: Boolean = false,
    val practiceBestScore: Int = 0,
    val practiceCompletedCount: Int = 0,
    val continuousListeningEnabled: Boolean = false,
    val elderlyModeEnabled: Boolean = false,
    val responseLength: String = "MEDIUM", // SHORT, MEDIUM, DETAILED
    val monthlyBudgetLimit: Double = 0.0,
    val offlineVoicePreferred: Boolean = false,
    val hideVoiceUiEnabled: Boolean = false,
    val postSpeechPatienceMs: Long = com.example.core.VoiceTimingConfig.DEFAULT_POST_SPEECH_PATIENCE_MS,
    val speechContinuationMs: Long = com.example.core.VoiceTimingConfig.DEFAULT_POSSIBLY_COMPLETE_MS,
    val voicePitch: Double = com.example.core.VoiceController.DEFAULT_FEMALE_PITCH.toDouble(),
    val tutorialCompleted: Boolean = false,
    val pronunciationStreak: Int = 0,
    val pronunciationHistoryCsv: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class CommandLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val rawCommand: String = "",
    val normalizedIntent: String = "",
    val actionType: String = "CHAT_REPLY",
    val riskLevel: String = "LOW",
    val executionMode: String = "AUTO",
    val status: String = "COMPLETED",
    val aiSummary: String = "",
    val targetValue: String = "",
    val steps: List<String> = emptyList(),
    val inputSource: String = "TYPED", // VOICE | TYPED
    val responseText: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AssistantReminder(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val category: String = "GENERAL",
    val scheduledTimeText: String = "",
    val locationTag: String = "",
    val completed: Boolean = false,
    val source: String = "MANUAL",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ShortcutRoutine(
    @DocumentId val id: String = "",
    val userId: String = "",
    val triggerPhrase: String = "",
    val title: String = "",
    val actions: List<String> = emptyList(),
    val autoRun: Boolean = true,
    val usageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ExpenseEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val amount: Double = 0.0,
    val currency: String = "BDT",
    val category: String = "General",
    val entryType: String = "EXPENSE",
    val merchant: String = "",
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ContactRule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val contactName: String = "",
    val phoneOrEmail: String = "",
    val relationship: String = "OFFICE",
    val replyLanguage: String = "EN",
    val tone: String = "FORMAL",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class MemoryFact(
    @DocumentId val id: String = "",
    val userId: String = "",
    val topic: String = "",
    val content: String = "",
    val category: String = "HABIT",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class SecurityAlert(
    @DocumentId val id: String = "",
    val userId: String = "",
    val alertType: String = "SCAM_LINK",
    val severity: String = "LOW",
    val summary: String = "",
    val sourceText: String = "",
    val resolved: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
data class ShoppingItem(
    val id: String = "",
    val name: String = "",
    val quantity: String = "",
    val purchased: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Keep
data class VoiceNote(
    val id: String = "",
    val title: String = "",
    val bullets: List<String> = emptyList(),
    val category: String = "GENERAL",
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Keep
data class PackingItem(
    val id: String = "",
    val tripName: String = "সাধারণ ভ্রমণ",
    val itemName: String = "",
    val packed: Boolean = false,
)

@Keep
data class CustomAppAlias(
    val id: String = "",
    val alias: String = "",
    val targetPackage: String = "",
    val targetLabel: String = "",
)

@Keep
data class EmergencyCard(
    val fullName: String = "",
    val bloodGroup: String = "",
    val allergies: String = "",
    val conditions: String = "",
    val emergencyContactName: String = "",
    val emergencyContactPhone: String = "",
)

@Keep
data class PrivacyTelemetry(
    val localActionsCount: Int = 0,
    val cloudRequestsCount: Int = 0,
    val redactedSecretsCount: Int = 0,
    val lastUpdatedMs: Long = 0L,
)
