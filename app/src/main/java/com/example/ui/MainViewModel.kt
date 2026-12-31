package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiCommandPlan
import com.example.ai.ShuvoAiEngine
import com.example.core.ActionExecutionResult
import com.example.core.ActiveVoiceInfo
import com.example.core.AppLauncherResolver
import com.example.core.AssistantMode
import com.example.core.DeviceActionExecutor
import com.example.core.InstalledAppEntry
import com.example.core.LocalBackupManager
import com.example.core.OfflineCommandParser
import com.example.core.ParsedReceipt
import com.example.core.PinHasher
import com.example.core.PronunciationCoach
import com.example.core.PronunciationResult
import com.example.core.RiskEvaluator
import com.example.core.RiskLevel
import com.example.core.RoutinePlanner
import com.example.core.RoutineSlot
import com.example.core.ScamCheckResult
import com.example.core.ScamHeuristicEngine
import com.example.core.VoiceContextSnapshot
import com.example.core.VoicePhase
import com.example.core.VoicePipelineStage
import com.example.data.AssistantReminder
import com.example.data.CommandLog
import com.example.data.ContactRule
import com.example.data.ExpenseEntry
import com.example.data.LocalShuvoStore
import com.example.data.MemoryFact
import com.example.data.SecurityAlert
import com.example.data.ShortcutRoutine
import com.example.data.UserProfile
import com.example.widget.ShuvoVoiceWidgetProvider
import com.example.core.AdaptiveTtsPolicy
import com.example.core.BanglaCalendarEngine
import com.example.core.BudgetAlertEngine
import com.example.core.ClipboardAnalysis
import com.example.core.ClipboardAssistantEngine
import com.example.core.InsightsEngine
import com.example.core.ResponseLengthFormatter
import com.example.core.ResponseLengthMode
import com.example.core.SmartFailureSuggester
import com.example.core.TravelPackingEngine
import com.example.core.UndoHistoryStack
import com.example.core.UndoRecord
import com.example.core.VoiceNoteEngine
import com.example.data.CustomAppAlias
import com.example.data.EmergencyCard
import com.example.data.PackingItem
import com.example.data.PrivacyTelemetry
import com.example.data.ShoppingItem
import com.example.data.VoiceNote
import com.example.core.LocalSmartReplyFallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class AppTab(val route: String, val labelBn: String, val labelEn: String) {
    HOME("home", "হোম", "Home"),
    HISTORY("history", "হিস্ট্রি", "History"),
    TOOLS("tools", "টুলস", "Tools"),
    SECURITY("security", "নিরাপত্তা", "Security"),
}

enum class ToolsSection(val labelBn: String) {
    VISION("ভিশন ও OCR"),
    TRANSLATE("অনুবাদ ও টিউটর"),
    BUDGET("বাজেট"),
    REMINDERS("রিমাইন্ডার"),
    DRAFTS("খসড়া ও কনট্যাক্ট"),
    SHORTCUTS("শর্টকাট ও মেমোরি"),
}

data class PendingAction(
    val logId: String,
    val rawCommand: String,
    val plan: AiCommandPlan,
    val needsPin: Boolean,
    val reasonBn: String,
)

data class AssistantUiState(
    val activeTab: AppTab = AppTab.HOME,
    val activeToolsSection: ToolsSection = ToolsSection.VISION,
    val isListening: Boolean = false,
    val isProcessing: Boolean = false,
    val isSpeaking: Boolean = false,
    val voicePhase: VoicePhase = VoicePhase.IDLE,
    val activeVoiceInfo: ActiveVoiceInfo? = null,
    val installedApps: List<InstalledAppEntry> = emptyList(),
    val voiceContext: VoiceContextSnapshot = VoiceContextSnapshot(),
    val voiceRmsLevel: Float = 0f,
    val voiceErrorBanner: String? = null,
    val pipelineStage: Int = 0, // 0 idle, 1 listen, 2 understand, 3 plan, 4 confirm, 5 done
    val multiStepProgress: List<MultiStepProgressItem> = emptyList(),
    val liveTranscript: String = "",
    val latestReply: String = "",
    val latestSteps: List<String> = emptyList(),
    val latestFollowUp: String = "",
    val pendingAction: PendingAction? = null,
    val showPinDialog: Boolean = false,
    val pinError: String? = null,
    val wrongPinCount: Int = 0,
    val pinLockoutUntilMs: Long = 0L,
    val showAccessibilityGuide: Boolean = false,
    val visionResult: String = "",
    val visionLoading: Boolean = false,
    val translateResult: String = "",
    val translateLoading: Boolean = false,
    val draftResult: String = "",
    val draftLoading: Boolean = false,
    val tutorResult: String = "",
    val tutorLoading: Boolean = false,
    val sharedSmsText: String = "",
    val lastPronunciationResult: PronunciationResult? = null,
    val exportedBackupBundle: String = "",
    val scamResult: ScamCheckResult? = null,
    val scamAiExplanation: String = "",
    val scamLoading: Boolean = false,
    val snackbarMessage: String? = null,
    val errorMessage: String? = null,
    val localDarkTheme: Boolean = true,
    val smartSuggestions: List<String> = emptyList(),
    val undoHistory: List<UndoRecord> = emptyList(),
    val clipboardAnalysis: ClipboardAnalysis? = null,
    val focusTimerTotalSeconds: Int = 0,
    val focusTimerRemainingSeconds: Int = 0,
    val focusTimerRunning: Boolean = false,
    val transcriptStatusHint: String = "",
    val lastPipelineLatencyMs: Long = -1L,
    val lastLatencySnapshot: com.example.core.CommandLatencySnapshot? = null,
    val voiceControlState: com.example.core.VoiceControlState = com.example.core.VoiceControlState.IDLE,
    val pendingPatienceCommand: String = "",
    val patienceRemainingMs: Long = 0L,
    val lastVoiceCommandRaw: String = "",
    val activeAppContextKey: String = "home",
    val lastDiagnosticLine: String = "",
    val lastSpokenActionType: String = "",
    val lastSpokenIsError: Boolean = false,
    val preferredHistoryFolder: com.example.core.HistoryFolderFilter = com.example.core.HistoryFolderFilter.ALL,
    val lastCmdIntent: String = "",
    val lastCmdTarget: String = "",
    val lastCmdActionFn: String = "",
    val lastCmdActionMethod: String = "",
    val lastCmdActionOk: Boolean? = null,
    val lastCmdActionMs: Long = -1L,
    val lastCmdAiUsed: Boolean = false,
    val lastCmdAiReason: String = "NOT_USED",
    val lastCmdAiLatencyMs: Long = -1L,
    val lastCmdSecurityStatus: String = "UNMEASURED",
    val diagnosticSessionActive: Boolean = false,
    val diagnosticScenarioId: String = "",
    val diagnosticSessionCount: Int = 0,
    val diagnosticSessionNonce: Int = 0,
)

data class DiagnosticCommandOutcome(
    val rawCommand: String,
    val intent: String,
    val target: String,
    val functionName: String,
    val actionMethod: String,
    val securityStatus: String,
    val actionStatus: String,
    val resultStatus: String,
    val aiUsed: Boolean,
    val aiReason: String,
    val errorNote: String = "",
    val fromVoice: Boolean = false,
)

/**
 * Login-free ViewModel backed by LocalShuvoStore (on-device private persistence)
 * and Firebase AI Logic (ShuvoAiEngine) — requires zero Google Sign-In.
 */
class MainViewModel(
    private val store: LocalShuvoStore,
    private val aiEngine: ShuvoAiEngine,
    private val backgroundDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AssistantUiState())
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    val profile: StateFlow<UserProfile?> = store.observeProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)
    val commandLogs: StateFlow<List<CommandLog>> = store.observeCommandLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val reminders: StateFlow<List<AssistantReminder>> = store.observeReminders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val shortcuts: StateFlow<List<ShortcutRoutine>> = store.observeShortcuts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val expenses: StateFlow<List<ExpenseEntry>> = store.observeExpenses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val contactRules: StateFlow<List<ContactRule>> = store.observeContactRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val memories: StateFlow<List<MemoryFact>> = store.observeMemories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val securityAlerts: StateFlow<List<SecurityAlert>> = store.observeSecurityAlerts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val shoppingItems: StateFlow<List<ShoppingItem>> = store.observeShoppingItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val voiceNotes: StateFlow<List<VoiceNote>> = store.observeVoiceNotes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val packingItems: StateFlow<List<PackingItem>> = store.observePackingItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val appAliases: StateFlow<List<CustomAppAlias>> = store.observeAppAliases()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val emergencyCard: StateFlow<EmergencyCard> = store.observeEmergencyCard()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), EmergencyCard())
    val privacyTelemetry: StateFlow<PrivacyTelemetry> = store.observePrivacyTelemetry()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), PrivacyTelemetry())

    private val undoStack = UndoHistoryStack(maxSize = 5)
    private var focusTimerJob: Job? = null
    private var activeCommandJob: Job? = null
    @Volatile private var cachedInstalledApps: List<InstalledAppEntry> = emptyList()
    @Volatile private var cachedInstalledAppsAtMs: Long = 0L
    @Volatile private var cachedAppIndex: com.example.core.InstalledAppCapabilityIndex = com.example.core.InstalledAppCapabilityIndex.EMPTY
    @Volatile private var cachedBatteryPercent: Int = -1
    @Volatile private var cachedBatteryAtMs: Long = 0L
    private val duplicateCommandsSkipped = java.util.concurrent.atomic.AtomicInteger(0)
    private val unnecessaryAiCallsPrevented = java.util.concurrent.atomic.AtomicInteger(0)
    private val wrongAppGuessesBlocked = java.util.concurrent.atomic.AtomicInteger(0)

    private fun getCachedBatteryPercent(context: Context): Int {
        val now = android.os.SystemClock.elapsedRealtime()
        val prev = cachedBatteryPercent
        if (prev >= 0 && now - cachedBatteryAtMs in 0L..60_000L) return prev
        val fresh = runCatching { DeviceActionExecutor.readBatteryTelemetry(context).percent }.getOrDefault(-1)
        cachedBatteryPercent = fresh
        cachedBatteryAtMs = now
        return fresh
    }

    fun getCachedInstalledApps(context: Context, maxAgeMs: Long = 30_000L): List<InstalledAppEntry> {
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = cachedInstalledApps
        if (cached.isNotEmpty() && now - cachedInstalledAppsAtMs in 0L..maxAgeMs) return cached
        val fresh = AppLauncherResolver.queryInstalledLaunchableApps(context, forceRefresh = maxAgeMs == 0L)
        cachedInstalledApps = fresh
        cachedInstalledAppsAtMs = now
        val aliasMap = store.getAppAliasesSnapshot().associate { it.alias to it.targetPackage.ifBlank { it.targetLabel } }
        cachedAppIndex = AppLauncherResolver.buildCapabilityIndex(fresh, aliasMap)
        return fresh
    }

    fun getCachedAppIndex(): com.example.core.InstalledAppCapabilityIndex = cachedAppIndex

    fun invalidateInstalledAppsCache() {
        cachedInstalledApps = emptyList()
        cachedInstalledAppsAtMs = 0L
        cachedAppIndex = com.example.core.InstalledAppCapabilityIndex.EMPTY
        AppLauncherResolver.invalidateAppCache()
    }

    @Volatile private var lastExecutedActionMethod: String = ""
    val diagnosticSession = com.example.core.PhysicalDiagnosticSessionManager()
    @Volatile var onDiagnosticCommandFinished: ((DiagnosticCommandOutcome) -> Unit)? = null

    fun startDiagnosticSession() {
        diagnosticSession.startSession()
        _uiState.update {
            it.copy(
                diagnosticSessionActive = true,
                diagnosticSessionCount = 0,
                diagnosticSessionNonce = it.diagnosticSessionNonce + 1,
            )
        }
    }

    fun stopDiagnosticSession() {
        diagnosticSession.stopSession()
        _uiState.update {
            it.copy(
                diagnosticSessionActive = false,
                diagnosticSessionNonce = it.diagnosticSessionNonce + 1,
            )
        }
    }

    fun clearDiagnosticSession() {
        diagnosticSession.clearSession()
        _uiState.update {
            it.copy(
                diagnosticSessionCount = 0,
                diagnosticSessionNonce = it.diagnosticSessionNonce + 1,
            )
        }
    }

    fun selectDiagnosticScenario(id: String?) {
        diagnosticSession.selectScenario(id)
        _uiState.update {
            it.copy(
                diagnosticScenarioId = id.orEmpty(),
                diagnosticSessionNonce = it.diagnosticSessionNonce + 1,
            )
        }
    }

    fun notifyDiagnosticRecordChanged() {
        _uiState.update {
            it.copy(
                diagnosticSessionCount = diagnosticSession.recordsSnapshot().size,
                diagnosticSessionNonce = it.diagnosticSessionNonce + 1,
            )
        }
    }

    fun aiModelUsed(): String = aiEngine.lastModelUsed
    fun aiDiagnosticCode(): String = aiEngine.lastDiagnosticCode.ifBlank { aiEngine.readinessSummary() }
    fun aiRequestTraceSummary(): String = aiEngine.lastRequestTrace.formatSummary()

    fun updateDiagnosticLine(line: String) {
        val clean = line.trim().take(120)
        if (clean.isNotBlank()) {
            _uiState.update { it.copy(lastDiagnosticLine = clean) }
        }
    }

    fun cancelActiveProcessing() {
        commandSeqCounter.incrementAndGet()
        activeCommandJob?.cancel()
        activeCommandJob = null
        _uiState.update {
            it.copy(
                isProcessing = false,
                voicePhase = VoicePhase.IDLE,
                pipelineStage = 0,
                transcriptStatusHint = "বিশ্লেষণ বাতিল করা হয়েছে।",
                lastDiagnosticLine = "CMD: cancelled_by_user",
                latestReply = it.latestReply.ifBlank { "কমান্ড বিশ্লেষণ বাতিল করা হয়েছে। নতুন কমান্ড বলুন বা লিখুন।" },
                multiStepProgress = emptyList(),
            )
        }
    }

    fun selectTab(tab: AppTab) = _uiState.update { it.copy(activeTab = tab) }
    fun openHistoryFolder(folder: com.example.core.HistoryFolderFilter = com.example.core.HistoryFolderFilter.ALL) =
        _uiState.update { it.copy(activeTab = AppTab.HISTORY, preferredHistoryFolder = folder) }
    fun deleteSecurityAlert(id: String) {
        if (id.isBlank()) return
        store.deleteSecurityAlert(id)
        showMessage("নোটিফিকেশনটি মুছে ফেলা হয়েছে।")
    }
    fun clearSecurityAlertsOnly() {
        store.clearSecurityAlertsOnly()
        showMessage("পুরোনো নোটিফিকেশন ও সতর্কতা মুছে ফেলা হয়েছে।")
    }
    fun selectToolsSection(section: ToolsSection) = _uiState.update { it.copy(activeTab = AppTab.TOOLS, activeToolsSection = section) }
    fun setListening(listening: Boolean) = _uiState.update {
        it.copy(
            isListening = listening,
            voicePhase = if (listening) VoicePhase.LISTENING else if (it.voicePhase == VoicePhase.LISTENING) VoicePhase.IDLE else it.voicePhase,
            voiceRmsLevel = if (listening) it.voiceRmsLevel else 0f,
            voiceErrorBanner = if (listening) null else it.voiceErrorBanner,
            pipelineStage = if (listening) 1 else it.pipelineStage,
        )
    }
    fun setVoicePhase(phase: VoicePhase) = _uiState.update { it.copy(voicePhase = phase) }
    fun setSpeaking(speaking: Boolean) = _uiState.update { it.copy(isSpeaking = speaking) }
    fun setActiveVoiceInfo(info: ActiveVoiceInfo?) = _uiState.update { it.copy(activeVoiceInfo = info) }
    fun refreshInstalledApps(context: Context) {
        viewModelScope.launch {
            val apps = withContext(backgroundDispatcher) {
                getCachedInstalledApps(context, maxAgeMs = 0L)
            }
            _uiState.update { it.copy(installedApps = apps) }
        }
    }
    fun launchInstalledAppDirect(context: Context, app: InstalledAppEntry) {
        val outcome = AppLauncherResolver.launchAppEntry(context, app)
        when (outcome) {
            is com.example.core.AppLaunchOutcome.Launched -> showMessage("${outcome.appName} চালু করা হয়েছে (${outcome.method})।")
            is com.example.core.AppLaunchOutcome.Failed -> showError("${outcome.appName} চালু করা যায়নি: ${outcome.reason}")
            is com.example.core.AppLaunchOutcome.NeedsAppName -> showError(outcome.messageBn)
            is com.example.core.AppLaunchOutcome.NotFound -> showError("${outcome.requestedName} খুঁজে পাওয়া যায়নি।")
        }
    }
    fun setVoiceRms(rms: Float) = _uiState.update { it.copy(voiceRmsLevel = rms.coerceIn(0f, 1f)) }
    fun setVoiceError(message: String?) = _uiState.update {
        it.copy(voiceErrorBanner = message, isListening = false, voicePhase = VoicePhase.IDLE, voiceRmsLevel = 0f)
    }
    fun updateTranscript(text: String) = _uiState.update { state ->
        val trimmed = text.trim()
        val isPlaceholder = com.example.core.TranscriptStabilizer.isPlaceholder(trimmed)
        val hasRealTranscript = state.liveTranscript.isNotBlank() &&
            !com.example.core.TranscriptStabilizer.isPlaceholder(state.liveTranscript)
        if (isPlaceholder && hasRealTranscript) {
            state.copy(transcriptStatusHint = trimmed, voiceErrorBanner = null)
        } else {
            state.copy(liveTranscript = text, transcriptStatusHint = if (isPlaceholder) trimmed else "", voiceErrorBanner = null)
        }
    }
    fun updateTranscriptStatusHint(hint: String) = _uiState.update { it.copy(transcriptStatusHint = hint.trim()) }
    fun setSharedSmsText(text: String) = _uiState.update {
        it.copy(sharedSmsText = text, activeTab = AppTab.TOOLS, activeToolsSection = ToolsSection.BUDGET)
    }
    fun clearSharedSmsText() = _uiState.update { it.copy(sharedSmsText = "") }
    fun consumeSnackbar() = _uiState.update { it.copy(snackbarMessage = null) }
    fun consumeError() = _uiState.update { it.copy(errorMessage = null) }
    fun openAccessibilityGuide(show: Boolean) = _uiState.update { it.copy(showAccessibilityGuide = show) }

    private val commandSeqCounter = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var lastVoiceCmdNorm: String = ""
    @Volatile private var lastVoiceCmdMs: Long = 0L
    @Volatile private var lastTypedCmdNorm: String = ""
    @Volatile private var lastTypedCmdMs: Long = 0L
    internal var pinClockMs: () -> Long = { System.currentTimeMillis() }
    val voiceStateMachine = com.example.core.VoiceControlStateMachine()

    private fun moveVoiceState(next: com.example.core.VoiceControlState, reason: String = "") {
        voiceStateMachine.transitionTo(next, reason)
        _uiState.update { it.copy(voiceControlState = voiceStateMachine.currentState) }
    }

    fun profileSnapshot(): UserProfile = profile.value ?: store.getProfileSnapshot()
    fun currentMode(): AssistantMode = AssistantMode.fromRaw(profileSnapshot().assistantMode)
    fun hasPinConfigured(): Boolean {
        val p = profileSnapshot()
        return p.voicePinHash.isNotBlank() && p.voicePinSalt.isNotBlank()
    }

    fun setAssistantMode(mode: AssistantMode, context: Context? = null) {
        if (mode == AssistantMode.MANUAL) {
            commandSeqCounter.incrementAndGet()
            lastVoiceCmdNorm = ""
            lastVoiceCmdMs = 0L
            lastTypedCmdNorm = ""
            lastTypedCmdMs = 0L
            activeCommandJob?.cancel()
            activeCommandJob = null
            context?.let { ctx ->
                try {
                    com.example.service.ShuvoHandsFreeWakeService.stop(ctx)
                } catch (_: Exception) {}
            }
            _uiState.update {
                it.copy(
                    isListening = false,
                    isProcessing = false,
                    voicePhase = VoicePhase.IDLE,
                    voiceRmsLevel = 0f,
                    pendingAction = null,
                    pendingPatienceCommand = "",
                    patienceRemainingMs = 0L,
                    lastDiagnosticLine = "MODE: MANUAL (auto wake stopped)",
                )
            }
            moveVoiceState(com.example.core.VoiceControlState.IDLE, "mode_manual")
        }
        store.updateProfileFields(mapOf("assistantMode" to mode.value))
            .onSuccess {
                context?.let { ctx ->
                    try { ShuvoVoiceWidgetProvider.refreshAll(ctx) } catch (_: Exception) {}
                }
                val msg = if (mode == AssistantMode.AUTO) {
                    "অটো মোড চালু: নিরাপদ কাজ স্বয়ংক্রিয়ভাবে সম্পন্ন হবে (উচ্চ ঝুঁকিতে অনুমতি চাইবে)।"
                } else {
                    "ম্যানুয়াল মোড চালু: অটো লিসেনিং ও স্ট্যান্ডবাই বন্ধ করা হয়েছে; প্রতিটি কাজে আপনার অনুমতি নেওয়া হবে।"
                }
                showMessage(msg)
            }
            .onFailure { e -> showError(e.localizedMessage ?: "মোড পরিবর্তন ব্যর্থ।") }
    }

    fun toggleTheme() {
        val next = !profileSnapshot().darkTheme
        _uiState.update { it.copy(localDarkTheme = next) }
        store.updateProfileFields(mapOf("darkTheme" to next))
    }

    fun setLanguageMode(lang: String) {
        store.updateProfileFields(mapOf("languageMode" to lang))
            .onSuccess { showMessage("ভাষা মোড আপডেট হয়েছে: $lang") }
    }

    fun toggleVoiceReplies() {
        val next = !profileSnapshot().voiceRepliesEnabled
        store.updateProfileFields(mapOf("voiceRepliesEnabled" to next))
    }

    fun toggleContinuousListening() {
        val next = !profileSnapshot().continuousListeningEnabled
        store.updateProfileFields(mapOf("continuousListeningEnabled" to next))
            .onSuccess {
                showMessage(
                    if (next) "অ্যাপ খোলা অবস্থায় TTS শেষে আবার শোনা সক্রিয় হয়েছে (ব্যাকগ্রাউন্ডে কখনো শুনবে না)।"
                    else "ধারাবাহিক লিসেনিং বন্ধ করা হয়েছে।"
                )
            }
    }

    fun toggleDrivingMode() {
        val next = !profileSnapshot().drivingModeEnabled
        store.updateProfileFields(mapOf("drivingModeEnabled" to next))
            .onSuccess { showMessage(if (next) "ড্রাইভিং মোড চালু হয়েছে (হ্যান্ডস-ফ্রি TTS)" else "ড্রাইভিং মোড বন্ধ হয়েছে") }
    }

    fun toggleFocusMode(context: Context) {
        val next = !profileSnapshot().focusModeEnabled
        val (_, msg) = DeviceActionExecutor.setFocusMode(context, next)
        store.updateProfileFields(mapOf("focusModeEnabled" to next))
        showMessage(msg)
    }

    fun saveSosContact(name: String, phone: String) {
        store.updateProfileFields(
            mapOf("sosContactName" to name.trim().take(80), "sosContactPhone" to phone.trim().take(32))
        ).onSuccess { showMessage("জরুরি SOS নম্বর সংরক্ষিত হয়েছে।") }
            .onFailure { e -> showError(e.localizedMessage ?: "সংরক্ষণ ব্যর্থ।") }
    }

    fun saveSecurityPin(pin: String) {
        if (!PinHasher.isValidPinFormat(pin)) {
            showError("PIN অবশ্যই ৪ থেকে ৮ সংখ্যার হতে হবে।")
            return
        }
        val salt = PinHasher.generateSaltHex()
        val hash = PinHasher.hashPin(pin, salt)
        store.updateProfileFields(
            mapOf("voicePinSalt" to salt, "voicePinHash" to hash)
        ).onSuccess {
            _uiState.update { it.copy(wrongPinCount = 0, pinError = null) }
            showMessage("নিরাপত্তা PIN এনক্রিপ্টেড (PBKDF2-SHA256) অবস্থায় সংরক্ষিত হয়েছে।")
        }.onFailure { e -> showError(e.localizedMessage ?: "PIN সংরক্ষণ ব্যর্থ।") }
    }

    fun setReplyTone(tone: String) {
        store.updateProfileFields(mapOf("replyTone" to tone))
            .onSuccess { showMessage("কথা বলার ধরন আপডেট হয়েছে।") }
    }

    fun setSpeechRate(rate: Float) {
        store.updateProfileFields(mapOf("speechRate" to rate.coerceIn(0.7f, 1.4f).toDouble()))
    }

    fun setVoicePitch(pitch: Float) {
        // Strictly locked inside the centralized female persona band
        store.updateProfileFields(
            mapOf(
                "voicePitch" to pitch.coerceIn(
                    com.example.core.VoiceTimingConfig.MIN_FEMALE_PITCH,
                    com.example.core.VoiceTimingConfig.MAX_FEMALE_PITCH,
                ).toDouble()
            )
        )
    }

    /**
     * Hide Mode = UI hidden ONLY. NEVER disables Auto Voice Control or continuous listening!
     */
    fun setHideVoiceUi(hidden: Boolean) {
        store.updateProfileFields(mapOf("hideVoiceUiEnabled" to hidden))
            .onSuccess {
                val mode = currentMode()
                val msg = if (hidden && mode == AssistantMode.AUTO) {
                    "ভয়েস UI লুকানো হয়েছে — Auto Mode নীতি সক্রিয় থাকবে (দ্রুত চালু করতে Quick Tile / Widget ব্যবহার করুন)।"
                } else if (hidden) {
                    "ভয়েস UI লুকানো হয়েছে। Manual Mode-এ প্রয়োজন হলে নিজে চালু করুন।"
                } else {
                    "ভয়েস UI আবার দেখানো হচ্ছে।"
                }
                showMessage(msg)
            }
    }

    fun setPostSpeechPatienceMs(ms: Long) {
        val clamped = com.example.core.PostSpeechPatienceEngine.clampPatienceMs(ms)
        store.updateProfileFields(mapOf("postSpeechPatienceMs" to clamped))
    }

    fun setSpeechContinuationMs(ms: Long) {
        store.updateProfileFields(
            mapOf(
                "speechContinuationMs" to ms.coerceIn(
                    com.example.core.VoiceTimingConfig.MIN_CONTINUATION_MS,
                    com.example.core.VoiceTimingConfig.MAX_CONTINUATION_MS,
                )
            )
        )
    }

    /**
     * Full intelligent 4-second post-speech patience pipeline:
     * Handles partial growth, hesitation, trailing connectors, explicit cancellation,
     * self-correction ("রহিমকে কল দাও..." + "না, আগে মেসেজটা দেখো"), and active screen context.
     */
    fun onVoiceUtteranceWithPatience(
        context: Context,
        utterance: String,
        elapsedSinceSpeechEndMs: Long,
        isPartialGrowing: Boolean = false,
        userConfirmedSendNow: Boolean = false,
        activePackageOverride: String = "",
        onSpeak: (String) -> Unit,
    ): com.example.core.PatienceEvaluation {
        val existingPending = _uiState.value.pendingPatienceCommand
        val configuredPatience = profileSnapshot().postSpeechPatienceMs
        val optimizedUtterance = if (utterance.isNotBlank()) {
            com.example.core.BanglaVoiceQualityOptimizer.optimize(utterance)
        } else {
            ""
        }
        var effectiveText = if (optimizedUtterance.isBlank() && existingPending.isNotBlank()) existingPending else optimizedUtterance
        var wasReplacedCorrection = false

        if (existingPending.isNotBlank() && optimizedUtterance.isNotBlank() && !isPartialGrowing) {
            val correction = com.example.core.PostSpeechPatienceEngine.resolveUtteranceWithCorrection(
                previousUtterance = existingPending,
                followUpUtterance = optimizedUtterance,
            )
            when (correction.kind) {
                "CANCELLED" -> {
                    moveVoiceState(com.example.core.VoiceControlState.CANCELLED, "patience_cancel")
                    _uiState.update {
                        it.copy(pendingPatienceCommand = "", patienceRemainingMs = 0L, liveTranscript = "")
                    }
                    moveVoiceState(com.example.core.VoiceControlState.READY, "after_cancel")
                    return com.example.core.PatienceEvaluation(
                        decision = com.example.core.SpeechCompletionDecision.CANCEL_UTTERANCE,
                        nextState = com.example.core.VoiceControlState.CANCELLED,
                        effectivePatienceMs = 0L,
                        remainingPatienceMs = 0L,
                        reasonBn = "স্যার, আগের কমান্ডটি বাতিল করা হয়েছে।",
                    )
                }
                "REPLACED_CORRECTION" -> {
                    moveVoiceState(com.example.core.VoiceControlState.USER_CORRECTION, "user_replaced_command")
                    effectiveText = correction.resolvedUtterance
                    wasReplacedCorrection = true
                }
                "STITCHED_CONTINUATION" -> {
                    effectiveText = correction.resolvedUtterance
                }
            }
        }

        val rawEval = com.example.core.PostSpeechPatienceEngine.evaluate(
            transcript = effectiveText,
            elapsedSinceSpeechEndMs = elapsedSinceSpeechEndMs,
            configuredPatienceMs = configuredPatience,
            isPartialGrowing = isPartialGrowing,
            userConfirmedSendNow = userConfirmedSendNow,
        )
        val eval = if (wasReplacedCorrection && rawEval.decision == com.example.core.SpeechCompletionDecision.DISPATCH_AFTER_PATIENCE) {
            rawEval.copy(
                decision = com.example.core.SpeechCompletionDecision.WAIT_FOR_CORRECTION,
                reasonBn = "সংশোধিত কমান্ড গ্রহণ করা হয়েছে — আগের কমান্ড বাতিল করে ${rawEval.remainingPatienceMs}ms অপেক্ষা করছি।",
            )
        } else {
            rawEval
        }
        moveVoiceState(eval.nextState, eval.decision.name)

        if (eval.decision == com.example.core.SpeechCompletionDecision.CANCEL_UTTERANCE) {
            _uiState.update {
                it.copy(pendingPatienceCommand = "", patienceRemainingMs = 0L, liveTranscript = "")
            }
            moveVoiceState(com.example.core.VoiceControlState.READY, "cancel_done")
            return eval
        }

        if (eval.decision != com.example.core.SpeechCompletionDecision.EXECUTE_NOW) {
            _uiState.update {
                it.copy(
                    pendingPatienceCommand = effectiveText,
                    patienceRemainingMs = eval.remainingPatienceMs,
                    liveTranscript = effectiveText,
                    transcriptStatusHint = eval.reasonBn,
                )
            }
            return eval
        }

        // Resolve active screen/app context (YouTube, Chrome, WhatsApp, Gallery, Home)
        val livePkg = activePackageOverride.ifBlank {
            com.example.accessibility.ShuvoAccessibilityService.lastActivePackage.value
        }
        val ctxResult = com.example.core.ActiveAppContextResolver.resolveForScreen(
            rawCommand = effectiveText,
            activePackage = livePkg,
            fallbackLastApp = _uiState.value.voiceContext.lastOpenedApp,
        )
        _uiState.update {
            it.copy(
                pendingPatienceCommand = "",
                patienceRemainingMs = 0L,
                lastVoiceCommandRaw = ctxResult.resolvedCommand,
                activeAppContextKey = ctxResult.appKey,
            )
        }
        moveVoiceState(com.example.core.VoiceControlState.UNDERSTANDING, "dispatch")
        moveVoiceState(com.example.core.VoiceControlState.CONTEXT_CHECK, ctxResult.appKey)
        moveVoiceState(com.example.core.VoiceControlState.SECURITY_CHECK, "risk_gate")
        submitCommandInternal(
            context = context,
            rawInput = ctxResult.resolvedCommand,
            fromVoice = true,
            onStageMarked = null,
            activePackageOverride = livePkg,
            alreadyOptimizedAndResolved = true,
            onSpeak = onSpeak,
        )
        return eval
    }

    fun cancelActiveVoiceOrPatience() {
        commandSeqCounter.incrementAndGet()
        activeCommandJob?.cancel()
        activeCommandJob = null
        moveVoiceState(com.example.core.VoiceControlState.CANCELLED, "manual_cancel")
        _uiState.update {
            it.copy(
                isListening = false,
                isProcessing = false,
                voicePhase = VoicePhase.IDLE,
                pendingPatienceCommand = "",
                patienceRemainingMs = 0L,
                transcriptStatusHint = "",
                pendingAction = null,
                showPinDialog = false,
                voiceContext = it.voiceContext.copy(pendingSmsRecipient = ""),
            )
        }
        moveVoiceState(com.example.core.VoiceControlState.READY, "ready_after_cancel")
        showMessage("ভয়েস কমান্ড বাতিল করা হয়েছে।")
    }

    fun retryLastVoiceCommand(context: Context, onSpeak: (String) -> Unit): Boolean {
        val last = _uiState.value.lastVoiceCommandRaw.ifBlank { _uiState.value.liveTranscript }.trim()
        if (last.isBlank()) {
            showMessage("আবার চালানোর মতো কোনো পূর্ববর্তী ভয়েস কমান্ড নেই।")
            return false
        }
        moveVoiceState(com.example.core.VoiceControlState.RETRY, "user_retry")
        submitCommand(context, last, fromVoice = false, onStageMarked = null, onSpeak = onSpeak)
        return true
    }

    fun getVoiceControlMetricsSnapshot(
        micPermissionGranted: Boolean,
        accessibilityConnected: Boolean,
    ): com.example.core.VoiceControlMetricsSnapshot {
        val p = profileSnapshot()
        val mode = AssistantMode.fromRaw(p.assistantMode)
        return com.example.core.VoiceControlMetricsSnapshot(
            autoModeOn = mode == AssistantMode.AUTO,
            manualModeOn = mode == AssistantMode.MANUAL,
            hideModeOn = p.hideVoiceUiEnabled,
            initialListeningWaitSec = com.example.core.VoiceTimingConfig.DEFAULT_PRE_SPEECH_PATIENCE_MS / 1000.0,
            maxListeningDurationSec = com.example.core.VoiceTimingConfig.DEFAULT_MAX_LISTENING_MS / 1000.0,
            speechContinuationTimeoutSec = p.speechContinuationMs / 1000.0,
            postSpeechPatienceSec = p.postSpeechPatienceMs / 1000.0,
            minRequiredPatienceSec = com.example.core.VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS / 1000.0,
            maxCommandChars = com.example.core.VoiceTimingConfig.DEFAULT_MAX_COMMAND_CHARS,
            maxCompoundSteps = com.example.core.VoiceTimingConfig.DEFAULT_MAX_COMPOUND_STEPS,
            speakerEchoGuardMs = com.example.core.VoiceTimingConfig.DEFAULT_SPEAKER_ECHO_GUARD_MS,
            autoRelistenDecayGuardMs = com.example.core.VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS,
            autoRelistenEnabled = p.continuousListeningEnabled,
            languageMode = p.languageMode,
            femaleVoiceLocked = true,
            speechRate = p.speechRate.toFloat(),
            speechPitch = p.voicePitch.toFloat(),
            accessibilityConnected = accessibilityConnected,
            micPermissionGranted = micPermissionGranted,
        )
    }

    fun toggleNightGuard(enabled: Boolean) {
        store.updateProfileFields(mapOf("nightGuardEnabled" to enabled))
            .onSuccess { showMessage(if (enabled) "নাইট গার্ড শিডিউল চালু হয়েছে।" else "নাইট গার্ড বন্ধ হয়েছে।") }
    }

    fun setNightGuardWindow(startHour: Int, endHour: Int) {
        val s = startHour.coerceIn(0, 23)
        val e = endHour.coerceIn(0, 23)
        store.updateProfileFields(mapOf("nightGuardStartHour" to s, "nightGuardEndHour" to e))
            .onSuccess { showMessage("নাইট গার্ড সময় সেট হয়েছে (%02d:00–%02d:00)।".format(s, e)) }
    }

    fun toggleShakeSos(enabled: Boolean) {
        store.updateProfileFields(mapOf("shakeSosEnabled" to enabled))
            .onSuccess {
                showMessage(if (enabled) "শেক-টু-SOS চালু হয়েছে (অ্যাপ খোলা অবস্থায় কাজ করবে)।" else "শেক-টু-SOS বন্ধ হয়েছে।")
            }
    }

    fun addParsedReceiptExpense(receipt: ParsedReceipt) {
        store.addExpense(
            ExpenseEntry(
                title = receipt.title,
                amount = receipt.amount,
                category = receipt.category,
                entryType = receipt.entryType,
                merchant = receipt.provider,
                note = receipt.note,
            )
        ).onSuccess { id ->
            pushUndo("EXPENSE", id, "রিসিট খরচ: ${receipt.title}")
            showMessage("রিসিট থেকে ৳${receipt.amount.toInt()} বাজেটে যোগ হয়েছে!")
        }.onFailure { e -> showError(e.localizedMessage ?: "রিসিট সেভ ব্যর্থ।") }
    }

    fun addRoutineSlotReminder(slot: RoutineSlot) {
        store.addReminder(
            AssistantReminder(title = slot.titleBn, category = slot.category, scheduledTimeText = slot.timeText, source = "ROUTINE")
        ).onSuccess { id ->
            pushUndo("REMINDER", id, "রুটিন: ${slot.titleBn}")
            showMessage("“${slot.titleBn}” রিমাইন্ডারে যোগ হয়েছে।")
        }
    }

    fun addAllDailyRoutine() {
        val existingTitles = reminders.value.map { it.title }.toSet()
        var added = 0
        RoutinePlanner.defaultDailySlots.forEach { slot ->
            if (slot.titleBn !in existingTitles) {
                store.addReminder(
                    AssistantReminder(title = slot.titleBn, category = slot.category, scheduledTimeText = slot.timeText, source = "ROUTINE")
                )
                added++
            }
        }
        showMessage(if (added > 0) "$added টি দৈনিক রুটিন রিমাইন্ডারে যোগ হয়েছে।" else "আজকের সব রুটিন ইতিমধ্যেই যোগ করা আছে।")
    }

    fun recordPronunciationAttempt(targetPhrase: String, spokenText: String) {
        val res = PronunciationCoach.score(targetPhrase, spokenText)
        val p = profileSnapshot()
        val prevBest = p.practiceBestScore
        val prevCount = p.practiceCompletedCount
        val nextStreak = if (res.score >= 60) p.pronunciationStreak + 1 else 0
        val historyList = p.pronunciationHistoryCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .takeLast(14) + res.score.toString()
        store.updateProfileFields(
            mapOf(
                "practiceBestScore" to maxOf(prevBest, res.score),
                "practiceCompletedCount" to (prevCount + 1),
                "pronunciationStreak" to nextStreak,
                "pronunciationHistoryCsv" to historyList.joinToString(","),
            )
        )
        _uiState.update { it.copy(lastPronunciationResult = res) }
        showMessage("উচ্চারণ স্কোর: ${res.score}% (স্ট্রিক: $nextStreak)")
    }

    fun exportEncryptedBackup(passphrase: String) {
        val plain = store.exportFullJson()
        LocalBackupManager.encryptBackup(plain, passphrase)
            .onSuccess { bundle ->
                _uiState.update { it.copy(exportedBackupBundle = bundle) }
                showMessage("AES-256 এনক্রিপ্টেড ব্যাকআপ তৈরি হয়েছে। এখন শেয়ার বা কপি করুন।")
            }
            .onFailure { e -> showError(e.localizedMessage ?: "ব্যাকআপ তৈরি ব্যর্থ।") }
    }

    fun importEncryptedBackup(bundle: String, passphrase: String) {
        LocalBackupManager.decryptBackup(bundle, passphrase)
            .onSuccess { plain ->
                store.importFullJson(plain)
                    .onSuccess { count ->
                        _uiState.update { it.copy(exportedBackupBundle = "") }
                        showMessage("ব্যাকআপ সফলভাবে রিস্টোর হয়েছে ($count টি রেকর্ড)।")
                    }
                    .onFailure { e -> showError(e.localizedMessage ?: "ব্যাকআপ ফরম্যাট ত্রুটিপূর্ণ।") }
            }
            .onFailure { e -> showError(e.localizedMessage ?: "পাসওয়ার্ড ভুল বা ব্যাকআপ কোড অবৈধ।") }
    }

    fun clearAllLocalData() {
        commandSeqCounter.incrementAndGet()
        activeCommandJob?.cancel()
        activeCommandJob = null
        focusTimerJob?.cancel()
        focusTimerJob = null
        undoStack.clear()
        lastVoiceCmdNorm = ""
        lastVoiceCmdMs = 0L
        lastTypedCmdNorm = ""
        lastTypedCmdMs = 0L
        voiceStateMachine.resetToIdle("clear_all")
        store.clearAllLocalData()
        _uiState.update { AssistantUiState() }
        showMessage("সব লোকাল ডাটা নিরাপদে রিসেট করা হয়েছে।")
    }

    /**
     * Core 5-step command pipeline from the PDF:
     * 1. Listen -> 2. Understand -> 3. Plan -> 4. Risk Check / Confirm / PIN -> 5. Execute & Speak!
     */
    fun submitCommand(
        context: Context,
        rawInput: String,
        fromVoice: Boolean = false,
        onStageMarked: ((VoicePipelineStage, String) -> Unit)? = null,
        activePackageOverride: String = "",
        onSpeak: (String) -> Unit,
    ) {
        submitCommandInternal(context, rawInput, fromVoice, onStageMarked, activePackageOverride, onSpeak)
    }

    fun submitCommand(
        context: Context,
        rawInput: String,
        onSpeak: (String) -> Unit,
    ) {
        submitCommandInternal(context, rawInput, fromVoice = false, onStageMarked = null, activePackageOverride = "", onSpeak = onSpeak)
    }

    private fun submitCommandInternal(
        context: Context,
        rawInput: String,
        fromVoice: Boolean,
        onStageMarked: ((VoicePipelineStage, String) -> Unit)?,
        activePackageOverride: String,
        onSpeak: (String) -> Unit,
        alreadyOptimizedAndResolved: Boolean = false,
    ) {
        val pipelineStartMs = android.os.SystemClock.elapsedRealtime()
        onStageMarked?.invoke(VoicePipelineStage.PROCESSING_STARTED, if (fromVoice) "voice" else "typed")
        val stripped = OfflineCommandParser.stripWakeWord(rawInput).trim()
        if (stripped.isBlank()) {
            onStageMarked?.invoke(VoicePipelineStage.PROCESSING_COMPLETED, "blank")
            return
        }
        val currentCtx = _uiState.value.voiceContext
        val inputSource = if (fromVoice) "VOICE" else "TYPED"
        val cleaned = if (fromVoice && !alreadyOptimizedAndResolved) {
            val optimized = com.example.core.BanglaVoiceQualityOptimizer.optimize(stripped).ifBlank { stripped }
            val livePkg = activePackageOverride.ifBlank {
                com.example.accessibility.ShuvoAccessibilityService.lastActivePackage.value
            }
            val ctxResolved = com.example.core.ActiveAppContextResolver.resolveForScreen(
                rawCommand = optimized,
                activePackage = livePkg,
                fallbackLastApp = currentCtx.lastOpenedApp,
            )
            _uiState.update {
                it.copy(
                    lastVoiceCommandRaw = ctxResolved.resolvedCommand,
                    activeAppContextKey = ctxResolved.appKey,
                )
            }
            ctxResolved.resolvedCommand.ifBlank { optimized }
        } else {
            stripped
        }
        onStageMarked?.invoke(VoicePipelineStage.NORMALIZATION_DONE, "len=${cleaned.length}")

        // Guard against duplicate rapid STT delivery (700ms) AND accidental double-tap typed submits (350ms)
        val submitWallMs = System.currentTimeMillis()
        val normCmd = cleaned.lowercase().replace(Regex("\\s+"), " ").trim()
        if (fromVoice) {
            if (normCmd == lastVoiceCmdNorm && submitWallMs - lastVoiceCmdMs in 0L..700L) {
                duplicateCommandsSkipped.incrementAndGet()
                return
            }
            lastVoiceCmdNorm = normCmd
            lastVoiceCmdMs = submitWallMs
        } else {
            if (_uiState.value.isProcessing && normCmd == lastTypedCmdNorm && submitWallMs - lastTypedCmdMs in 0L..350L) {
                duplicateCommandsSkipped.incrementAndGet()
                return
            }
            lastTypedCmdNorm = normCmd
            lastTypedCmdMs = submitWallMs
        }

        val cmdSeq = commandSeqCounter.incrementAndGet()

        // Compound / multiple command handling (1..20 actions with live context propagation)
        val subCommands = OfflineCommandParser.splitCompoundCommands(cleaned, currentCtx)
        var cachedSingleParse: com.example.core.ParsedOfflineCommand? = null
        var singleParseComputed = false
        if (subCommands.size <= 1) {
            val trimmedNoPunct = cleaned.trimEnd('।', '.', '!', '?', ' ')
            val safeForShortcut = RiskEvaluator.classifyRisk("SHORTCUT", cleaned, RiskLevel.LOW) != RiskLevel.HIGH
            if (safeForShortcut) {
                val exactShortcut = shortcuts.value.firstOrNull {
                    it.triggerPhrase.trim().equals(trimmedNoPunct, ignoreCase = true)
                }
                val matchedShortcut = exactShortcut ?: shortcuts.value.firstOrNull { sc ->
                    val trig = sc.triggerPhrase.trim()
                    if (trig.length < 3 ||
                        !trimmedNoPunct.contains(trig, ignoreCase = true) ||
                        trimmedNoPunct.length > trig.length + 14
                    ) {
                        false
                    } else {
                        if (!singleParseComputed) {
                            cachedSingleParse = OfflineCommandParser.parse(cleaned, currentCtx)
                            singleParseComputed = true
                        }
                        cachedSingleParse == null
                    }
                }
                if (matchedShortcut != null) {
                    runShortcut(context, matchedShortcut, onSpeak)
                    val elapsedMs = (android.os.SystemClock.elapsedRealtime() - pipelineStartMs).coerceAtLeast(0L)
                    _uiState.update {
                        it.copy(
                            lastPipelineLatencyMs = elapsedMs,
                            lastLatencySnapshot = com.example.core.CommandLatencySnapshot(
                                path = "SHORTCUT",
                                totalMs = elapsedMs,
                            ),
                        )
                    }
                    return
                }
            }
        }
        if (subCommands.size > 1) {
            val mode = currentMode()
            val combinedReplies = mutableListOf<String>()
            val combinedSteps = mutableListOf<String>()
            var haltedForConfirm = false
            var haltedForFailure = false
            for (part in subCommands) {
                if (commandSeqCounter.get() != cmdSeq) {
                    haltedForFailure = true
                    break
                }
                val parsed = OfflineCommandParser.parse(part, _uiState.value.voiceContext)
                if (parsed == null) {
                    haltedForFailure = true
                    combinedSteps.add("✗ $part")
                    val doneCount = combinedReplies.size
                    val failMsg = if (doneCount > 0) {
                        com.example.core.ShuvoResponseProtocol.formatPartialMultiStep(doneCount, part, "কমান্ডটি স্পষ্ট বোঝা যায়নি")
                    } else {
                        com.example.core.ShuvoResponseProtocol.formatFailure("“$part” বোঝা যায়নি — পরবর্তী কাজটি বন্ধ রাখা হয়েছে।")
                    }
                    store.addCommandLog(
                        CommandLog(
                            rawCommand = part,
                            normalizedIntent = "UNPARSED_COMPOUND_STEP",
                            actionType = "UNKNOWN",
                            riskLevel = "LOW",
                            executionMode = mode.value,
                            status = "FAILED",
                            aiSummary = failMsg,
                            steps = listOf("✗ $part"),
                            inputSource = inputSource,
                            responseText = failMsg,
                            timestampMs = submitWallMs,
                        )
                    )
                    val mergedFail = if (doneCount > 0) failMsg else (combinedReplies + failMsg).joinToString(" ")
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            voicePhase = VoicePhase.IDLE,
                            pipelineStage = 0,
                            latestReply = mergedFail,
                            latestSteps = combinedSteps,
                            errorMessage = failMsg,
                        )
                    }
                    if (profileSnapshot().voiceRepliesEnabled && !_uiState.value.isListening) onSpeak(mergedFail)
                    break
                }
                val safeRisk = RiskEvaluator.classifyRisk(parsed.actionType, part, parsed.riskLevel)
                val gate = RiskEvaluator.evaluate(mode, parsed.actionType, safeRisk, hasPinConfigured())
                val plan = AiCommandPlan(
                    normalizedIntent = parsed.normalizedIntent,
                    actionType = parsed.actionType,
                    riskLevel = safeRisk,
                    spokenReplyBn = parsed.summaryBn,
                    spokenReplyEn = parsed.summaryEn,
                    summary = parsed.summaryBn,
                    targetValue = parsed.targetValue,
                    payloadText = if (parsed.actionType == "OPEN_APP") parsed.payloadText else parsed.payloadText.ifBlank { part },
                    amount = parsed.amount,
                    category = parsed.category,
                    steps = parsed.steps,
                    suggestedFollowUp = "",
                )
                val logId = store.addCommandLog(
                    CommandLog(
                        rawCommand = part,
                        normalizedIntent = plan.normalizedIntent,
                        actionType = plan.actionType,
                        riskLevel = safeRisk.value,
                        executionMode = mode.value,
                        status = if (gate.autoExecute) "EXECUTING" else "AWAITING_CONFIRM",
                        aiSummary = plan.summary,
                        targetValue = plan.targetValue,
                        steps = plan.steps,
                        inputSource = inputSource,
                        timestampMs = submitWallMs,
                    )
                ).getOrDefault("")
                if (!gate.autoExecute) {
                    haltedForConfirm = true
                    combinedSteps.add("⏸ $part")
                    val doneCount = combinedReplies.size
                    val progressPrefix = if (doneCount > 0) "$doneCount/${subCommands.size} সম্পন্ন। " else ""
                    val haltReason = "${progressPrefix}${gate.reasonBn} (পরবর্তী ধাপগুলো নিরাপত্তার জন্য থামানো হয়েছে।)"
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            voicePhase = VoicePhase.IDLE,
                            pipelineStage = 4,
                            latestReply = haltReason,
                            latestSteps = combinedSteps,
                            pendingAction = PendingAction(logId, part, plan, gate.needsPin, gate.reasonBn),
                        )
                    }
                    if (profileSnapshot().voiceRepliesEnabled && !_uiState.value.isListening) onSpeak(gate.reasonBn)
                    break
                }
                val stepOk = executePlan(context, logId, plan) {}
                val stepReply = _uiState.value.latestReply
                if (!stepOk) {
                    haltedForFailure = true
                    combinedSteps.add("✗ $part")
                    val doneCount = combinedReplies.size
                    val haltNote = if (doneCount > 0) {
                        com.example.core.ShuvoResponseProtocol.formatPartialMultiStep(doneCount, part, stepReply)
                    } else {
                        com.example.core.ShuvoResponseProtocol.formatFailure("$stepReply — এই ধাপটি ব্যর্থ হওয়ায় পরবর্তী কাজটি বন্ধ রাখা হয়েছে।")
                    }
                    val mergedFail = if (doneCount > 0) haltNote else (combinedReplies + haltNote).joinToString(" ")
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            voicePhase = VoicePhase.IDLE,
                            pipelineStage = 0,
                            latestReply = mergedFail,
                            latestSteps = combinedSteps,
                            errorMessage = haltNote,
                        )
                    }
                    if (profileSnapshot().voiceRepliesEnabled && !_uiState.value.isListening) onSpeak(mergedFail)
                    break
                }
                combinedReplies.add(stepReply)
                combinedSteps.add("✓ $part")
            }
            if (!haltedForConfirm && !haltedForFailure && combinedReplies.isNotEmpty()) {
                val merged = com.example.core.ShuvoResponseProtocol.formatMultiStepSuccess(combinedReplies.joinToString(" "))
                val elapsedMs = (android.os.SystemClock.elapsedRealtime() - pipelineStartMs).coerceAtLeast(0L)
                onStageMarked?.invoke(VoicePipelineStage.PROCESSING_COMPLETED, "compound:${subCommands.size}")
                onStageMarked?.invoke(VoicePipelineStage.ACTION_COMPLETED, "compound_ms=$elapsedMs")
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        voicePhase = VoicePhase.IDLE,
                        transcriptStatusHint = "",
                        lastPipelineLatencyMs = elapsedMs,
                        latestReply = merged,
                        latestSteps = combinedSteps,
                    )
                }
                if (profileSnapshot().voiceRepliesEnabled && !_uiState.value.isListening) onSpeak(merged)
            } else {
                val elapsedMs = (android.os.SystemClock.elapsedRealtime() - pipelineStartMs).coerceAtLeast(0L)
                onStageMarked?.invoke(VoicePipelineStage.PROCESSING_COMPLETED, "compound_halted")
                _uiState.update { it.copy(lastPipelineLatencyMs = elapsedMs, transcriptStatusHint = "") }
            }
            return
        }

        val mode = currentMode()
        val parseStartMs = android.os.SystemClock.elapsedRealtime()
        val cleanLower = OfflineCommandParser.normalizeBengaliDigits(cleaned).lowercase().trim()
        if (currentCtx.pendingSmsRecipient.isNotBlank() &&
            cleanLower in setOf("বাতিল", "বাদ দাও", "না", "থাক", "cancel", "stop", "forget it", "never mind")
        ) {
            val cancelNote = "স্যার, SMS খসড়া বাতিল করা হয়েছে।"
            val elapsedMs = (android.os.SystemClock.elapsedRealtime() - pipelineStartMs).coerceAtLeast(0L)
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    voicePhase = VoicePhase.IDLE,
                    pipelineStage = 0,
                    latestReply = cancelNote,
                    lastPipelineLatencyMs = elapsedMs,
                    lastLatencySnapshot = com.example.core.CommandLatencySnapshot(path = "LOCAL", totalMs = elapsedMs),
                    voiceContext = it.voiceContext.copy(pendingSmsRecipient = "", lastTimestampMs = 0L),
                )
            }
            if (profileSnapshot().voiceRepliesEnabled && !_uiState.value.isListening) onSpeak(cancelNote)
            return
        }

        // Parse ONCE and reuse (eliminates redundant second OfflineCommandParser.parse()!)
        val rawOfflineMatch = if (singleParseComputed) cachedSingleParse else OfflineCommandParser.parse(cleaned, currentCtx)
        val offlineMatch = rawOfflineMatch ?: OfflineCommandParser.parsePendingSmsBody(cleaned, currentCtx)
        val parseDoneMs = android.os.SystemClock.elapsedRealtime()
        val parseMs = (parseDoneMs - parseStartMs).coerceAtLeast(0L)
        if (offlineMatch != null) {
            onStageMarked?.invoke(VoicePipelineStage.INTENT_DONE, "local:${offlineMatch.actionType}")
        }

        // Show accurate processing indicator (never claim AI cloud analysis for instant local commands!)
        val isLocalCandidate = offlineMatch != null
        _uiState.update {
            it.copy(
                isProcessing = true,
                voiceErrorBanner = null,
                pendingAction = null,
                pipelineStage = 2,
                liveTranscript = cleaned,
                latestReply = "",
                multiStepProgress = listOf(
                    MultiStepProgressItem("কমান্ড শোনা হয়েছে", StepStatus.DONE),
                    MultiStepProgressItem(
                        if (isLocalCandidate) "লোকাল কমান্ড প্রস্তুত হচ্ছে" else "AI ব্রেইন বিশ্লেষণ করছে",
                        StepStatus.ACTIVE,
                    ),
                    MultiStepProgressItem("নিরাপত্তা যাচাই", StepStatus.PENDING),
                    MultiStepProgressItem("কাজ সম্পন্ন", StepStatus.PENDING),
                ),
                latestSteps = if (isLocalCandidate) listOf("লোকাল প্রসেসিং চলছে...") else listOf("কমান্ড শোনা হয়েছে", "AI ব্রেইনে বিশ্লেষণ চলছে..."),
                errorMessage = null,
            )
        }

        activeCommandJob?.cancel()
        activeCommandJob = viewModelScope.launch {
            try {
            // 2-turn SMS Turn 1: recipient given with empty body -> ask user for the message text safely
            if (offlineMatch != null &&
                offlineMatch.actionType == "SMS" &&
                offlineMatch.normalizedIntent == "DRAFT_SMS" &&
                offlineMatch.targetValue.isNotBlank() &&
                offlineMatch.payloadText.isBlank()
            ) {
                val recipient = offlineMatch.targetValue.trim()
                val askBodyMsg = "স্যার, $recipient-কে কী মেসেজ লিখতে চান? অনুগ্রহ করে বার্তাটি বলুন।"
                val elapsedMs = (android.os.SystemClock.elapsedRealtime() - pipelineStartMs).coerceAtLeast(0L)
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        voicePhase = VoicePhase.IDLE,
                        pipelineStage = 2,
                        latestReply = askBodyMsg,
                        lastPipelineLatencyMs = elapsedMs,
                        lastLatencySnapshot = com.example.core.CommandLatencySnapshot(path = "LOCAL", parseMs = parseMs, totalMs = elapsedMs),
                        latestSteps = listOf("প্রাপক শনাক্ত: $recipient", "বার্তার জন্য অপেক্ষা"),
                        voiceContext = it.voiceContext.copy(
                            pendingSmsRecipient = recipient,
                            lastActionType = "SMS_PENDING_BODY",
                            lastTimestampMs = System.currentTimeMillis(),
                        ),
                    )
                }
                onStageMarked?.invoke(VoicePipelineStage.PROCESSING_COMPLETED, "sms_turn1")
                if (profileSnapshot().voiceRepliesEnabled && !_uiState.value.isListening) onSpeak(askBodyMsg)
                return@launch
            }
            if (offlineMatch != null && offlineMatch.normalizedIntent == "DRAFT_SMS_TURN2") {
                _uiState.update {
                    it.copy(voiceContext = it.voiceContext.copy(pendingSmsRecipient = ""))
                }
            }

            // Check instant local chat replies FIRST so greetings/questions never trigger app launch
            val instantChatReply = if (offlineMatch == null) {
                LocalSmartReplyFallback.tryReply(cleaned)
            } else null

            // STRICT ZERO-WRONG-ACTION GATE for bare-app fallback:
            // Only runs when input is NOT parsed, NOT a chat reply, NOT negated, NOT a question/story,
            // NOT high-risk, and looks like a bare 1–4 token app name. Uses fast O(1) capability index first.
            val directAppMatch = if (offlineMatch == null && instantChatReply == null) {
                if (AppLauncherResolver.isSafeDirectAppQuery(cleaned)) {
                    withContext(backgroundDispatcher) {
                        val installed = getCachedInstalledApps(context)
                        val aliasMap = store.getAppAliasesSnapshot().associate { it.alias to it.targetPackage.ifBlank { it.targetLabel } }
                        cachedAppIndex.lookupExactOrAlias(cleaned, aliasMap)
                            ?: AppLauncherResolver.findBestMatch(cleaned, installed, minScore = 88, customAliases = aliasMap)
                    }
                } else {
                    wrongAppGuessesBlocked.incrementAndGet()
                    null
                }
            } else null

            if (offlineMatch != null || instantChatReply != null || directAppMatch != null) {
                unnecessaryAiCallsPrevented.incrementAndGet()
            }

            // Unified Typed == Voice pipeline: ANY deterministic command routes immediately
            // through the exact same local resolver/executor with zero network/API call.
            val decisionStartMs = android.os.SystemClock.elapsedRealtime()
            val plan: AiCommandPlan = try {
                when {
                    offlineMatch != null -> AiCommandPlan(
                        normalizedIntent = offlineMatch.normalizedIntent,
                        actionType = offlineMatch.actionType,
                        riskLevel = offlineMatch.riskLevel,
                        spokenReplyBn = offlineMatch.summaryBn,
                        spokenReplyEn = offlineMatch.summaryEn,
                        summary = offlineMatch.summaryBn,
                        targetValue = offlineMatch.targetValue,
                        payloadText = if (offlineMatch.actionType == "OPEN_APP") offlineMatch.payloadText else offlineMatch.payloadText.ifBlank { cleaned },
                        amount = offlineMatch.amount,
                        category = offlineMatch.category,
                        steps = offlineMatch.steps,
                        suggestedFollowUp = "",
                    )
                    directAppMatch != null -> AiCommandPlan(
                        normalizedIntent = "OPEN_APP",
                        actionType = "OPEN_APP",
                        riskLevel = RiskLevel.LOW,
                        spokenReplyBn = "${directAppMatch.app.label} চালু করা হচ্ছে।",
                        spokenReplyEn = "Opening ${directAppMatch.app.label}.",
                        summary = "${directAppMatch.app.label} চালু করা হচ্ছে।",
                        targetValue = directAppMatch.app.label,
                        payloadText = directAppMatch.app.label,
                        amount = 0.0,
                        category = "App",
                        steps = listOf("অ্যাপ শনাক্ত: ${directAppMatch.app.label}", "ইনস্টলড অ্যাপ লঞ্চ"),
                        suggestedFollowUp = "",
                    )
                    instantChatReply != null -> AiCommandPlan(
                        normalizedIntent = "LOCAL_CHAT",
                        actionType = "INFO",
                        riskLevel = RiskLevel.LOW,
                        spokenReplyBn = instantChatReply.first,
                        spokenReplyEn = instantChatReply.second,
                        summary = instantChatReply.first,
                        targetValue = "",
                        payloadText = cleaned,
                        amount = 0.0,
                        category = "Chat",
                        steps = listOf("তাৎক্ষণিক লোকাল উত্তর (<2ms)"),
                        suggestedFollowUp = "",
                    )
                    else -> {
                        val networkOk = DeviceActionExecutor.isNetworkAvailable(context)
                        val firebaseOk = com.example.core.FirebaseConfigStatus.isFirebaseConfigured(context)
                        if (!networkOk) {
                            throw com.example.ai.ShuvoAiUnavailableException(
                                reasonCode = "offline",
                                userMessageBn = "ইন্টারনেট সংযোগ নেই — অফলাইন কমান্ড (যেমন: ইউটিউব খোলো, ভলিউম বাড়াও, ২৫+২৫ কত, এখন কয়টা বাজে) সঙ্গে সঙ্গে কাজ করবে।",
                            )
                        }
                        if (!firebaseOk) {
                            throw com.example.ai.ShuvoAiUnavailableException(
                                reasonCode = "firebase_missing",
                                userMessageBn = "এই APK-তে Firebase ক্লাউড AI কনফিগার করা নেই (${com.example.core.FirebaseConfigStatus.diagnosticSummary()})। সব লোকাল কমান্ড (অ্যাপ খোলা, ভলিউম, হিসাব, সময়, রিমাইন্ডার) ইন্টারনেট ছাড়াই কাজ করবে।",
                            )
                        }
                        _uiState.update {
                            it.copy(
                                pipelineStage = 3,
                                lastDiagnosticLine = "AI: requesting (${com.example.core.FirebaseConfigStatus.diagnosticSummary()})",
                            )
                        }
                        store.recordCloudRequest()
                        withTimeoutOrNull(COMMAND_AI_WATCHDOG_MS) {
                            aiEngine.planCommand(
                                rawCommand = cleaned,
                                mode = mode.value,
                                languageMode = profileSnapshot().languageMode,
                                recentMemories = memories.value.map { "${it.topic}: ${it.content}" },
                                contactRules = contactRules.value.map { "${it.contactName} (${it.relationship}) -> ${it.replyLanguage}/${it.tone}" },
                                shortcuts = shortcuts.value.map { "${it.triggerPhrase}: ${it.actions.joinToString(", ")}" },
                                replyTone = profileSnapshot().replyTone,
                                onPartialReply = { partial ->
                                    if (commandSeqCounter.get() == cmdSeq) {
                                        _uiState.update { it.copy(latestReply = partial) }
                                    }
                                },
                            )
                        } ?: throw com.example.ai.ShuvoAiUnavailableException(
                            reasonCode = "watchdog_timeout",
                            userMessageBn = "AI বিশ্লেষণ সময়মতো সাড়া দেয়নি (${COMMAND_AI_WATCHDOG_MS / 1000L}s)। ইন্টারনেট পরীক্ষা করে আবার চেষ্টা করুন অথবা সহজ লোকাল কমান্ড বলুন।",
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "AI Planner failed, checking offline fallback", e)
                if (offlineMatch != null) {
                    AiCommandPlan(
                        normalizedIntent = offlineMatch.normalizedIntent,
                        actionType = offlineMatch.actionType,
                        riskLevel = offlineMatch.riskLevel,
                        spokenReplyBn = offlineMatch.summaryBn,
                        spokenReplyEn = offlineMatch.summaryEn,
                        summary = offlineMatch.summaryBn,
                        targetValue = offlineMatch.targetValue,
                        payloadText = offlineMatch.payloadText.ifBlank { cleaned },
                        amount = offlineMatch.amount,
                        category = offlineMatch.category,
                        steps = offlineMatch.steps,
                        suggestedFollowUp = "ইন্টারনেট এলে পূর্ণ AI পরিকল্পনা পাবেন।",
                    )
                } else {
                    val diag = when (e) {
                        is com.example.ai.ShuvoAiUnavailableException -> "AI: ${e.reasonCode}"
                        else -> aiEngine.lastDiagnosticCode.ifBlank { "AI: ${e.javaClass.simpleName}" }
                    }
                    val honestReply = when (e) {
                        is com.example.ai.ShuvoAiUnavailableException -> e.userMessageBn
                        else -> "কমান্ডটি লোকাল কমান্ড তালিকায় মেলেনি এবং ক্লাউড AI উত্তর দিতে পারেনি (${e.javaClass.simpleName})। সহজভাবে বলুন যেমন: “ইউটিউব খোলো”, “ভলিউম বাড়াও”, “এখন কয়টা বাজে”।"
                    }
                    val suggestions = SmartFailureSuggester.suggest(cleaned)
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            voicePhase = VoicePhase.IDLE,
                            pipelineStage = 0,
                            latestReply = honestReply,
                            latestSteps = listOf("কমান্ড শোনা হয়েছে", diag),
                            lastDiagnosticLine = diag,
                            smartSuggestions = suggestions,
                            multiStepProgress = listOf(
                                MultiStepProgressItem("কমান্ড শোনা হয়েছে", StepStatus.DONE),
                                MultiStepProgressItem("AI বিশ্লেষণ ব্যর্থ ($diag)", StepStatus.FAILED),
                            ),
                            errorMessage = honestReply,
                        )
                    }
                    onStageMarked?.invoke(VoicePipelineStage.ERROR, diag)
                    onDiagnosticCommandFinished?.invoke(
                        DiagnosticCommandOutcome(
                            rawCommand = cleaned,
                            intent = "UNRESOLVED",
                            target = "NONE",
                            functionName = "AI_FALLBACK",
                            actionMethod = "none",
                            securityStatus = "NOT_REACHED",
                            actionStatus = "Failed",
                            resultStatus = "Failure",
                            aiUsed = true,
                            aiReason = diag,
                            errorNote = e.javaClass.simpleName,
                            fromVoice = fromVoice,
                        ),
                    )
                    if (profileSnapshot().voiceRepliesEnabled && !_uiState.value.isListening) {
                        val spokenFail = when (e) {
                            is com.example.ai.ShuvoAiUnavailableException -> when (e.reasonCode) {
                                "offline" -> "ইন্টারনেট সংযোগ নেই। অফলাইন কমান্ডগুলো কাজ করবে।"
                                "firebase_missing" -> "ক্লাউড এআই কনফিগার করা নেই। লোকাল কমান্ড ব্যবহার করুন।"
                                else -> "এআই সময়মতো সাড়া দেয়নি। আবার চেষ্টা করুন।"
                            }
                            else -> "দুঃখিত, কমান্ডটি বিশ্লেষণ করতে পারিনি। আবার চেষ্টা করুন।"
                        }
                        onSpeak(spokenFail)
                    }
                    return@launch
                }
            }

            if (commandSeqCounter.get() != cmdSeq) return@launch
            val decisionMs = (android.os.SystemClock.elapsedRealtime() - decisionStartMs).coerceAtLeast(0L)
            val resolvedPath = when {
                offlineMatch != null -> "LOCAL"
                directAppMatch != null -> "APP_CACHE"
                instantChatReply != null -> "LOCAL_CHAT"
                aiEngine.lastCacheHit -> "AI_CACHE"
                else -> "CLOUD_AI"
            }
            if (offlineMatch == null) {
                onStageMarked?.invoke(VoicePipelineStage.INTENT_DONE, "${resolvedPath.lowercase()}:${plan.actionType}")
            }
            onStageMarked?.invoke(VoicePipelineStage.TARGET_DONE, plan.targetValue.take(32))
            onStageMarked?.invoke(VoicePipelineStage.PROCESSING_COMPLETED, "${resolvedPath.lowercase()}:${plan.actionType}")
            val safeRisk = RiskEvaluator.classifyRisk(plan.actionType, cleaned, plan.riskLevel)
            val gate = RiskEvaluator.evaluate(
                mode = mode,
                actionType = plan.actionType,
                riskLevel = safeRisk,
                hasPinConfigured = hasPinConfigured(),
            )
            onStageMarked?.invoke(VoicePipelineStage.SECURITY_DONE, "${safeRisk.value}:${if (gate.autoExecute) "auto" else "gate"}")
            val finalPlan = plan.copy(riskLevel = safeRisk)

            val logStatus = if (gate.autoExecute) "EXECUTING" else "AWAITING_CONFIRM"
            val logId = store.addCommandLog(
                CommandLog(
                    rawCommand = cleaned,
                    normalizedIntent = finalPlan.normalizedIntent,
                    actionType = finalPlan.actionType,
                    riskLevel = safeRisk.value,
                    executionMode = mode.value,
                    status = logStatus,
                    aiSummary = finalPlan.summary,
                    targetValue = finalPlan.targetValue,
                    steps = finalPlan.steps,
                    inputSource = inputSource,
                    timestampMs = submitWallMs,
                )
            ).getOrDefault("")

            if (gate.autoExecute) {
                if (commandSeqCounter.get() != cmdSeq) {
                    if (logId.isNotBlank()) store.updateCommandStatus(logId, "CANCELLED", "বাতিল করা হয়েছে।")
                    return@launch
                }
                val actionStartMs = android.os.SystemClock.elapsedRealtime()
                onStageMarked?.invoke(VoicePipelineStage.ACTION_START, finalPlan.actionType)
                onStageMarked?.invoke(VoicePipelineStage.ACTION_STARTED, finalPlan.actionType)
                val execOk = executePlan(context, logId, finalPlan, onSpeak)
                val nowDoneMs = android.os.SystemClock.elapsedRealtime()
                val actionMs = (nowDoneMs - actionStartMs).coerceAtLeast(0L)
                val elapsedMs = (nowDoneMs - pipelineStartMs).coerceAtLeast(0L)
                onStageMarked?.invoke(VoicePipelineStage.ACTION_DONE, "ok=$execOk ms=$actionMs")
                onStageMarked?.invoke(VoicePipelineStage.ACTION_COMPLETED, "ms=$elapsedMs")
                onStageMarked?.invoke(VoicePipelineStage.VERIFICATION_DONE, "ok=$execOk")
                val usedAi = resolvedPath == "CLOUD_AI" || resolvedPath == "AI_CACHE"
                val aiReasonLabel = when {
                    resolvedPath == "CLOUD_AI" -> "cloud_ai_fallback_or_open_ended"
                    resolvedPath == "AI_CACHE" -> "readonly_ai_cache_hit"
                    resolvedPath.startsWith("LOCAL") -> "deterministic_local_fast_path"
                    else -> resolvedPath.ifBlank { "NOT_USED" }
                }
                _uiState.update {
                    it.copy(
                        lastPipelineLatencyMs = elapsedMs,
                        lastDiagnosticLine = "OK $resolvedPath p=${parseMs}ms a=${actionMs}ms t=${elapsedMs}ms",
                        lastLatencySnapshot = com.example.core.CommandLatencySnapshot(
                            path = resolvedPath,
                            parseMs = parseMs,
                            decisionMs = decisionMs,
                            actionMs = actionMs,
                            aiFirstTokenMs = if (usedAi) aiEngine.lastFirstTokenMs else -1L,
                            aiTotalMs = if (usedAi) aiEngine.lastTotalLatencyMs else -1L,
                            totalMs = elapsedMs,
                            cacheHit = resolvedPath == "AI_CACHE" || resolvedPath == "APP_CACHE" || resolvedPath == "LOCAL_CHAT",
                        ),
                        lastCmdIntent = finalPlan.normalizedIntent.ifBlank { "UNMEASURED" },
                        lastCmdTarget = finalPlan.targetValue.ifBlank { "NONE" },
                        lastCmdActionFn = finalPlan.actionType.ifBlank { "UNMEASURED" },
                        lastCmdActionMethod = lastExecutedActionMethod.ifBlank { "direct" },
                        lastCmdActionOk = execOk,
                        lastCmdActionMs = actionMs,
                        lastCmdAiUsed = usedAi,
                        lastCmdAiReason = aiReasonLabel,
                        lastCmdAiLatencyMs = if (usedAi) aiEngine.lastTotalLatencyMs else -1L,
                        lastCmdSecurityStatus = "${safeRisk.value}:AUTO",
                        transcriptStatusHint = "",
                    )
                }
                onDiagnosticCommandFinished?.invoke(
                    DiagnosticCommandOutcome(
                        rawCommand = cleaned,
                        intent = finalPlan.normalizedIntent.ifBlank { "UNMEASURED" },
                        target = finalPlan.targetValue.ifBlank { "NONE" },
                        functionName = finalPlan.actionType.ifBlank { "UNMEASURED" },
                        actionMethod = lastExecutedActionMethod.ifBlank { "direct" },
                        securityStatus = "${safeRisk.value}:AUTO",
                        actionStatus = if (execOk) "Success" else "Failed",
                        resultStatus = if (execOk) "Success" else "Failure",
                        aiUsed = usedAi,
                        aiReason = aiReasonLabel,
                        errorNote = if (!execOk) "exec_returned_false" else "",
                        fromVoice = fromVoice,
                    ),
                )
            } else {
                val usedAi = resolvedPath == "CLOUD_AI" || resolvedPath == "AI_CACHE"
                val secStatus = "${safeRisk.value}:${if (gate.needsPin) "GATE_PIN" else "GATE_CONFIRM"}"
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        voicePhase = VoicePhase.IDLE,
                        pipelineStage = 4,
                        latestReply = gate.reasonBn,
                        latestSteps = finalPlan.steps,
                        multiStepProgress = finalPlan.steps.mapIndexed { i, step ->
                            MultiStepProgressItem(
                                title = step,
                                status = if (i == 0) StepStatus.DONE else if (i == 1) StepStatus.ACTIVE else StepStatus.PENDING,
                            )
                        },
                        latestFollowUp = finalPlan.suggestedFollowUp,
                        lastCmdIntent = finalPlan.normalizedIntent.ifBlank { "UNMEASURED" },
                        lastCmdTarget = finalPlan.targetValue.ifBlank { "NONE" },
                        lastCmdActionFn = finalPlan.actionType.ifBlank { "UNMEASURED" },
                        lastCmdActionMethod = "security_gate",
                        lastCmdActionOk = null,
                        lastCmdAiUsed = usedAi,
                        lastCmdAiReason = if (usedAi) resolvedPath else "NOT_USED",
                        lastCmdSecurityStatus = secStatus,
                        pendingAction = PendingAction(
                            logId = logId,
                            rawCommand = cleaned,
                            plan = finalPlan,
                            needsPin = gate.needsPin,
                            reasonBn = gate.reasonBn,
                        )
                    )
                }
                onDiagnosticCommandFinished?.invoke(
                    DiagnosticCommandOutcome(
                        rawCommand = cleaned,
                        intent = finalPlan.normalizedIntent.ifBlank { "UNMEASURED" },
                        target = finalPlan.targetValue.ifBlank { "NONE" },
                        functionName = finalPlan.actionType.ifBlank { "UNMEASURED" },
                        actionMethod = "security_gate",
                        securityStatus = secStatus,
                        actionStatus = "GATE_BLOCKED",
                        resultStatus = "AWAITING_CONFIRM",
                        aiUsed = usedAi,
                        aiReason = if (usedAi) resolvedPath else "deterministic_local_fast_path",
                        errorNote = "",
                        fromVoice = fromVoice,
                    ),
                )
                if (profileSnapshot().voiceRepliesEnabled && !_uiState.value.isListening) onSpeak(gate.reasonBn)
            }
            } finally {
                if (commandSeqCounter.get() == cmdSeq && _uiState.value.isProcessing) {
                    _uiState.update { it.copy(isProcessing = false, voicePhase = VoicePhase.IDLE) }
                }
            }
        }
    }

    fun updatePendingDraftText(newText: String) {
        _uiState.update { state ->
            val current = state.pendingAction ?: return@update state
            state.copy(pendingAction = current.copy(plan = current.plan.copy(payloadText = newText)))
        }
    }

    fun approvePendingAction(context: Context, onSpeak: (String) -> Unit) {
        val pending = _uiState.value.pendingAction ?: return
        if (pending.needsPin && hasPinConfigured()) {
            val nowMs = pinClockMs()
            val lockUntil = _uiState.value.pinLockoutUntilMs
            if (nowMs < lockUntil) {
                val secs = ((lockUntil - nowMs) / 1000L).coerceAtLeast(1L)
                _uiState.update {
                    it.copy(
                        showPinDialog = true,
                        pinError = "অনেকবার ভুল PIN — $secs সেকেন্ড পর আবার চেষ্টা করুন।",
                    )
                }
                return
            }
            _uiState.update { it.copy(showPinDialog = true, pinError = null) }
            return
        }
        val approveSeq = commandSeqCounter.incrementAndGet()
        viewModelScope.launch {
            if (commandSeqCounter.get() != approveSeq) return@launch
            _uiState.update { it.copy(pendingAction = null, isProcessing = true, voicePhase = VoicePhase.EXECUTING) }
            executePlan(context, pending.logId, pending.plan, onSpeak)
        }
    }

    fun verifyPinAndExecute(context: Context, enteredPin: String, onSpeak: (String) -> Unit) {
        val nowMs = pinClockMs()
        val lockUntil = _uiState.value.pinLockoutUntilMs
        if (nowMs < lockUntil) {
            val secs = ((lockUntil - nowMs) / 1000L).coerceAtLeast(1L)
            _uiState.update { it.copy(pinError = "অনেকবার ভুল PIN — $secs সেকেন্ড পর আবার চেষ্টা করুন।") }
            return
        }
        val pending = _uiState.value.pendingAction
        if (pending == null) {
            _uiState.update { it.copy(showPinDialog = false, pinError = null, wrongPinCount = 0) }
            return
        }
        val p = profileSnapshot()
        val valid = PinHasher.verifyPin(enteredPin, p.voicePinSalt, p.voicePinHash)
        if (!valid) {
            val attempts = _uiState.value.wrongPinCount + 1
            _uiState.update {
                it.copy(
                    wrongPinCount = attempts,
                    pinError = "ভুল PIN! (চেষ্টা $attempts/৩)"
                )
            }
            if (attempts >= 3) {
                store.addSecurityAlert(
                    SecurityAlert(
                        alertType = "WRONG_PIN",
                        severity = "HIGH",
                        summary = "পরপর ৩ বার ভুল সিকিউরিটি PIN দেওয়া হয়েছে — অননুমোদিত প্রবেশ রোধে কাজটি বাতিল করা হয়েছে (৩০ সেকেন্ড লক)।",
                        sourceText = pending.rawCommand,
                        resolved = false,
                    )
                )
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        voicePhase = VoicePhase.IDLE,
                        showPinDialog = false,
                        pendingAction = null,
                        pipelineStage = 0,
                        wrongPinCount = 0,
                        pinLockoutUntilMs = nowMs + 30_000L,
                    )
                }
                showError("৩ বার ভুল PIN — নিরাপত্তার জন্য কাজটি বাতিল ও ৩০ সেকেন্ডের জন্য লক করা হয়েছে।")
            }
            return
        }
        _uiState.update {
            it.copy(
                showPinDialog = false,
                pinError = null,
                wrongPinCount = 0,
                pinLockoutUntilMs = 0L,
                pendingAction = null,
            )
        }
        val pinExecSeq = commandSeqCounter.incrementAndGet()
        viewModelScope.launch {
            if (commandSeqCounter.get() != pinExecSeq) return@launch
            _uiState.update { it.copy(isProcessing = true, voicePhase = VoicePhase.EXECUTING) }
            executePlan(context, pending.logId, pending.plan, onSpeak)
        }
    }

    fun dismissPendingAction() {
        val pending = _uiState.value.pendingAction
        _uiState.update {
            it.copy(
                isProcessing = false,
                voicePhase = VoicePhase.IDLE,
                pendingAction = null,
                showPinDialog = false,
                pipelineStage = 0,
                pinError = null,
                wrongPinCount = 0,
                voiceContext = it.voiceContext.copy(pendingSmsRecipient = ""),
            )
        }
        if (pending != null && pending.logId.isNotBlank()) {
            store.updateCommandStatus(pending.logId, "CANCELLED", "ব্যবহারকারী বাতিল করেছেন।")
        }
        showMessage("কাজটি বাতিল করা হয়েছে।")
    }

    private fun executePlan(
        context: Context,
        logId: String,
        plan: AiCommandPlan,
        onSpeak: (String) -> Unit,
    ): Boolean {
        _uiState.update { it.copy(voicePhase = VoicePhase.EXECUTING) }
        var resultNote = plan.spokenReplyBn.ifBlank { plan.summary }
        var executionOk = true
        var needsAccessibilityGuide = false

        lastExecutedActionMethod = "in_app_handler"

        fun applyResult(res: ActionExecutionResult) {
            executionOk = res.ok
            resultNote = res.messageBn
            lastExecutedActionMethod = res.method.ifBlank { "direct" }
            if (res.needsAccessibilityGuide) needsAccessibilityGuide = true
        }

        fun applyBoolean(ok: Boolean, successMsg: String, failureMsg: String) {
            executionOk = ok
            resultNote = if (ok) successMsg else failureMsg
        }

        when (plan.actionType.uppercase()) {
            "OPEN_APP" -> {
                val customAliasMap = store.getAppAliasesSnapshot().associate {
                    it.alias to it.targetPackage.ifBlank { it.targetLabel }
                }
                val indexedHit = cachedAppIndex.lookupExactOrAlias(plan.targetValue, customAliasMap)
                if (indexedHit != null) {
                    val outcome = AppLauncherResolver.launchAppEntry(context, indexedHit.app)
                    applyResult(
                        when (outcome) {
                            is com.example.core.AppLaunchOutcome.Launched -> ActionExecutionResult(
                                ok = true,
                                messageBn = "${outcome.appName} চালু করা হয়েছে।",
                                method = "index_${outcome.method}",
                            )
                            is com.example.core.AppLaunchOutcome.Failed -> ActionExecutionResult(
                                ok = false,
                                messageBn = "“${outcome.appName}” চালু করতে পারিনি: ${outcome.reason}",
                                method = "launch_failed",
                            )
                            is com.example.core.AppLaunchOutcome.NeedsAppName -> ActionExecutionResult(
                                ok = false,
                                messageBn = outcome.messageBn,
                                method = "needs_app_name",
                            )
                            is com.example.core.AppLaunchOutcome.NotFound -> ActionExecutionResult(
                                ok = false,
                                messageBn = "আমি “${outcome.requestedName}” খুঁজে পাচ্ছি না। অ্যাপটি ইনস্টল করা আছে কি না দেখুন।",
                                method = "not_found",
                            )
                        }
                    )
                } else {
                    applyResult(DeviceActionExecutor.launchApp(context, plan.targetValue, customAliasMap))
                }
            }
            "BANGLA_CALENDAR" -> {
                executionOk = true
                resultNote = BanglaCalendarEngine.buildCalendarAnswerBn(plan.targetValue)
            }
            "SET_RESPONSE_LENGTH" -> {
                setResponseLength(plan.targetValue)
                executionOk = true
            }
            "FOCUS_TIMER_START" -> {
                val mins = plan.targetValue.toIntOrNull()?.coerceIn(1, 180) ?: 25
                startFocusTimer(mins) { doneMsg -> onSpeak(doneMsg) }
                executionOk = true
                resultNote = "$mins মিনিটের ফোকাস টাইমার শুরু হয়েছে।"
            }
            "FOCUS_TIMER_STOP" -> {
                stopFocusTimer()
                executionOk = true
                resultNote = "ফোকাস টাইমার বন্ধ করা হয়েছে।"
            }
            "CLIPBOARD_ASSIST" -> {
                val analysis = inspectClipboard(context)
                executionOk = analysis != null
                resultNote = analysis?.suggestedActionBn ?: "ক্লিপবোর্ড খালি আছে বা পড়া যায়নি।"
            }
            "IMAGE_TO_AUDIO" -> {
                selectToolsSection(ToolsSection.VISION)
                executionOk = true
                resultNote = "ছবি বাছাই করে পড়ে শোনানোর জন্য ভিশন স্ক্যানার খোলা হয়েছে।"
            }
            "SET_APP_ALIAS" -> {
                val installed = getCachedInstalledApps(context)
                val match = AppLauncherResolver.findBestMatch(plan.targetValue, installed, minScore = 70)
                if (match != null && plan.payloadText.isNotBlank()) {
                    saveAppAlias(plan.payloadText, match.app.packageName, match.app.label)
                    executionOk = true
                    resultNote = "'${match.app.label}'-এর ডাকনাম '${plan.payloadText}' সেভ করা হয়েছে।"
                } else {
                    executionOk = false
                    resultNote = "'${plan.targetValue}' অ্যাপটি খুঁজে পাওয়া যায়নি। ডাকনাম সেভ করতে Tools/Settings ব্যবহার করতে পারেন।"
                }
            }
            "SHOPPING_LIST_SHOW" -> {
                val items = shoppingItems.value
                executionOk = true
                resultNote = if (items.isEmpty()) "আপনার শপিং তালিকা এখন খালি।"
                else "শপিং তালিকা (${items.count { !it.purchased }}টি বাকি): " + items.filter { !it.purchased }.take(8).joinToString(", ") { it.name }
            }
            "SHOPPING_ADD" -> {
                if (plan.payloadText.isNotBlank()) {
                    addShoppingItem(plan.payloadText)
                    executionOk = true
                    resultNote = "শপিং তালিকায় '${plan.payloadText}' যোগ করা হয়েছে।"
                } else {
                    executionOk = true
                    selectToolsSection(ToolsSection.REMINDERS)
                    resultNote = "শপিং তালিকা খোলা হয়েছে।"
                }
            }
            "SHOPPING_TICK" -> {
                val targetItem = shoppingItems.value.firstOrNull {
                    !it.purchased && it.name.contains(plan.targetValue, ignoreCase = true)
                }
                if (targetItem != null) {
                    toggleShoppingItem(targetItem)
                    executionOk = true
                    resultNote = "'${targetItem.name}' কেনা হয়েছে হিসেবে টিক দেওয়া হয়েছে।"
                } else {
                    executionOk = false
                    resultNote = "শপিং তালিকায় '${plan.targetValue}' খুঁজে পাওয়া যায়নি।"
                }
            }
            "PACKING_GENERATE" -> {
                val (tripName, list) = TravelPackingEngine.generateChecklist(plan.targetValue)
                generatePackingChecklist(tripName, list)
                executionOk = true
                resultNote = "'$tripName'-এর জন্য ${list.size}টি আইটেমের প্যাকিং লিস্ট তৈরি হয়েছে।"
            }
            "VOICE_NOTE_ADD" -> {
                val draft = VoiceNoteEngine.structure(plan.payloadText)
                addVoiceNote(draft.title, draft.bullets, draft.category)
                executionOk = true
                resultNote = "'${draft.title}' (${draft.bullets.size}টি পয়েন্ট) নোট হিসেবে সেভ করা হয়েছে।"
            }
            "BUDGET_COMPARISON" -> {
                val snap = InsightsEngine.build(expenses.value, commandLogs.value, shortcuts.value)
                executionOk = true
                resultNote = snap.monthlyComparisonBn
            }
            "BUDGET_ALERT_CHECK" -> {
                val snap = InsightsEngine.build(expenses.value, commandLogs.value, shortcuts.value)
                val status = BudgetAlertEngine.evaluate(snap.currentMonthExpense, profileSnapshot().monthlyBudgetLimit)
                executionOk = true
                resultNote = status.messageBn
            }
            "SET_ELDERLY_MODE" -> {
                val enable = plan.targetValue.equals("ON", ignoreCase = true)
                setElderlyMode(enable)
                executionOk = true
                resultNote = if (enable) "সহজ ও বড়-বাটন মোড চালু হয়েছে।" else "স্বাভাবিক UI মোডে ফিরে যাওয়া হয়েছে।"
            }
            "OPEN_ROUTINE_PLANNER" -> {
                selectToolsSection(ToolsSection.REMINDERS)
                executionOk = true
                resultNote = "দৈনিক রুটিন প্ল্যানার খোলা হয়েছে।"
            }
            "CLOSE_APP" -> applyResult(DeviceActionExecutor.performCloseApp(context))
            "SWITCH_APP" -> applyResult(DeviceActionExecutor.performSwitchApp())
            "GO_BACK" -> applyResult(DeviceActionExecutor.performGoBack())
            "GO_HOME" -> applyResult(DeviceActionExecutor.performGoHome(context))
            "OPEN_NOTIFICATIONS" -> applyResult(DeviceActionExecutor.performOpenNotifications())
            "OPEN_QUICK_SETTINGS" -> if (plan.targetValue.equals("FLASHLIGHT", ignoreCase = true)) {
                applyResult(DeviceActionExecutor.performFlashlight(context, plan.payloadText.ifBlank { "TOGGLE" }))
            } else {
                applyResult(DeviceActionExecutor.performOpenQuickSettings())
            }
            "LOCK_SCREEN" -> applyResult(DeviceActionExecutor.performLockScreen())
            "SCREEN_WAKE" -> {
                executionOk = false
                resultNote = plan.spokenReplyBn.ifBlank { "Android-এ সাধারণ অ্যাপ থেকে বন্ধ স্ক্রিন জাগানো অনুমোদিত নয়।" }
            }
            "TAKE_SCREENSHOT" -> applyResult(DeviceActionExecutor.performTakeScreenshot())
            "SCREEN_CONTROL" -> applyResult(DeviceActionExecutor.performScreenControl(context, plan.targetValue))
            "CAPABILITY_HELP" -> {
                executionOk = true
                resultNote = com.example.core.ShuvoCapabilityInventory.buildUserSummaryBn()
            }
            "WEB_SEARCH" -> {
                val searchTarget = plan.targetValue.ifBlank { plan.payloadText }
                val res = DeviceActionExecutor.performWebSearch(context, searchTarget)
                if (searchTarget.startsWith("youtube:")) {
                    val q = searchTarget.removePrefix("youtube:").trim()
                    executionOk = res.ok
                    resultNote = com.example.core.YouTubeWorkflowHelper.searchOutcomeNoteBn(q, res.ok)
                    if (res.needsAccessibilityGuide) needsAccessibilityGuide = true
                } else {
                    applyResult(res)
                }
            }
            "OPEN_CAMERA" -> applyResult(DeviceActionExecutor.openCameraWithMode(context, plan.targetValue.ifBlank { "PHOTO" }))
            "OPEN_GALLERY" -> applyResult(DeviceActionExecutor.openGallery(context))
            "OPEN_BROWSER" -> applyResult(DeviceActionExecutor.openBrowser(context))
            "OPEN_SETTINGS" -> applyResult(DeviceActionExecutor.openSpecificSettings(context, plan.targetValue.ifBlank { "GENERAL" }))
            "MEDIA_CONTROL" -> applyResult(DeviceActionExecutor.performMediaControl(context, plan.targetValue))
            "OPEN_CONTACTS" -> applyResult(DeviceActionExecutor.openContacts(context))
            "OPEN_MESSAGES" -> applyResult(DeviceActionExecutor.openMessages(context))
            "OPEN_MUSIC" -> applyResult(DeviceActionExecutor.openMusic(context))
            "OPEN_EMAIL" -> applyResult(DeviceActionExecutor.openEmailApp(context))
            "OPEN_CALENDAR" -> applyResult(DeviceActionExecutor.openCalendarApp(context))
            "OPEN_FILES" -> applyResult(DeviceActionExecutor.openFiles(context, plan.targetValue.ifBlank { "ALL" }))
            "CALCULATE", "UNIT_CONVERT" -> {
                executionOk = plan.targetValue.isNotBlank()
                resultNote = plan.spokenReplyBn.ifBlank { plan.payloadText }
            }
            "TIMER" -> {
                val secs = plan.targetValue.toIntOrNull() ?: 60
                applyResult(DeviceActionExecutor.openTimer(context, secs, plan.payloadText.ifBlank { "$secs সেকেন্ড" }))
            }
            "STOPWATCH" -> applyResult(DeviceActionExecutor.openStopwatch(context))
            "OPEN_CALCULATOR" -> applyResult(DeviceActionExecutor.openCalculator(context))
            "MEDIA_SEARCH" -> applyResult(DeviceActionExecutor.openMediaSearch(context, plan.targetValue.ifBlank { plan.payloadText }))
            "SHARE_MEDIA" -> applyResult(DeviceActionExecutor.openShareMediaPicker(context, plan.targetValue))
            "DATE_TIME_INFO" -> applyResult(DeviceActionExecutor.readCurrentDateTimeBn())
            "CALL_LOG" -> applyResult(DeviceActionExecutor.openRecentCalls(context))
            "CALL_RESTRICTED_INFO" -> {
                DeviceActionExecutor.openDialer(context, "")
                executionOk = false
                resultNote = plan.spokenReplyBn
            }
            "SMART_REPLY" -> {
                if (plan.targetValue == "EMAIL_SUMMARY") {
                    executionOk = false
                    resultNote = plan.spokenReplyBn
                } else {
                    val replyRes = com.example.core.IncomingSmsSmartReplyEngine.suggestReplies(
                        incomingText = plan.payloadText.ifBlank { plan.summary },
                    )
                    val formattedDraft = if (replyRes.blockedAsSensitive) {
                        replyRes.warningBn
                    } else {
                        replyRes.suggestions.joinToString("\n• ", prefix = "• ")
                    }
                    _uiState.update {
                        it.copy(
                            activeTab = AppTab.TOOLS,
                            activeToolsSection = ToolsSection.DRAFTS,
                            draftResult = formattedDraft,
                            voiceContext = it.voiceContext.copy(
                                lastDraftKind = "SMS",
                                lastDraftBody = if (replyRes.blockedAsSensitive) "" else replyRes.suggestions.firstOrNull().orEmpty(),
                                lastTimestampMs = System.currentTimeMillis(),
                            ),
                        )
                    }
                    executionOk = !replyRes.blockedAsSensitive
                    resultNote = if (replyRes.blockedAsSensitive) replyRes.warningBn
                    else plan.spokenReplyBn.ifBlank { "স্মার্ট রিপ্লাই খসড়া প্রস্তুত করা হয়েছে — নিজের থেকে পাঠানো হবে না।" }
                }
            }
            "DELETE_DATA" -> {
                executionOk = false
                resultNote = com.example.core.ShuvoResponseProtocol.formatSecurityBlocked("ছবি বা ফাইল স্বয়ংক্রিয়ভাবে ডিলিট করা হয় না। অনুগ্রহ করে সংশ্লিষ্ট অ্যাপ থেকে নিজে যাচাই করে মুছুন।")
            }
            "CALL" -> {
                val query = plan.targetValue.trim()
                val savedContacts = contactRules.value
                    .filter { it.phoneOrEmail.any { ch -> ch in '0'..'9' } }
                    .map { com.example.core.ContactCandidate(it.contactName, it.phoneOrEmail, it.relationship) }
                val hasLetters = query.any { it.isLetter() || it in '\u0980'..'\u09FF' }
                if (hasLetters && savedContacts.isNotEmpty()) {
                    when (val outcome = com.example.core.ContactResolver.resolve(query, savedContacts)) {
                        is com.example.core.ContactResolutionOutcome.Resolved -> applyBoolean(
                            DeviceActionExecutor.openDialer(context, outcome.contact.phone),
                            "${outcome.contact.name}-এর নম্বর ডায়ালারে প্রস্তুত করা হয়েছে।",
                            "ফোন ডায়ালার খোলা যায়নি। ডিভাইসে ফোন অ্যাপ আছে কি না দেখুন।"
                        )
                        is com.example.core.ContactResolutionOutcome.Ambiguous -> {
                            executionOk = false
                            resultNote = "একাধিক কন্টাক্ট মিলে গেছে (${outcome.matches.joinToString(", ") { it.name }}) — ভুল নম্বরে কল যাতে না হয় তাই অনুগ্রহ করে পুরো নাম বলুন।"
                        }
                        is com.example.core.ContactResolutionOutcome.NeedsClarification -> {
                            executionOk = false
                            resultNote = outcome.reasonBn
                        }
                        is com.example.core.ContactResolutionOutcome.NotFound -> applyBoolean(
                            DeviceActionExecutor.openDialer(context, ""),
                            "“$query” কন্টাক্ট তালিকায় পাওয়া যায়নি — নিরাপদে খালি ডায়ালার খুলে দেওয়া হয়েছে।",
                            "ফোন ডায়ালার খোলা যায়নি।"
                        )
                    }
                } else {
                    applyBoolean(
                        DeviceActionExecutor.openDialer(context, query),
                        resultNote.ifBlank { "ফোন ডায়ালার খোলা হয়েছে।" },
                        "ফোন ডায়ালার খোলা যায়নি। ডিভাইসে ফোন অ্যাপ আছে কি না দেখুন।"
                    )
                }
            }
            "SMS", "DRAFT_MESSAGE" -> applyBoolean(
                DeviceActionExecutor.openSmsComposer(context, plan.targetValue, plan.payloadText.ifBlank { plan.summary }),
                resultNote.ifBlank { "মেসেজ কম্পোজার খোলা হয়েছে।" },
                "মেসেজ অ্যাপ খোলা যায়নি।"
            )
            "EMAIL" -> applyBoolean(
                DeviceActionExecutor.openEmailDraft(context, plan.targetValue, plan.normalizedIntent, plan.payloadText.ifBlank { plan.summary }),
                resultNote.ifBlank { "ইমেইল খসড়া খোলা হয়েছে।" },
                "ইমেইল অ্যাপ খুঁজে পাওয়া যায়নি।"
            )
            "MAPS" -> applyBoolean(
                DeviceActionExecutor.openMaps(context, plan.targetValue.ifBlank { "Dhaka" }),
                resultNote.ifBlank { "ম্যাপে রুট খোলা হয়েছে।" },
                "ম্যাপ অ্যাপ খুঁজে পাওয়া যায়নি বা চালু করা যায়নি।"
            )
            "ALARM" -> applyBoolean(
                DeviceActionExecutor.openAlarm(context, plan.targetValue, plan.payloadText.ifBlank { plan.summary }),
                resultNote.ifBlank { "অ্যালার্ম ক্লক খোলা হয়েছে।" },
                "অ্যালার্ম সেট করা যায়নি — ক্লক অ্যাপ অনুপলব্ধ।"
            )
            "CALENDAR_EVENT" -> applyBoolean(
                DeviceActionExecutor.openCalendarEvent(context, plan.payloadText.ifBlank { plan.targetValue }, plan.summary),
                resultNote.ifBlank { "ক্যালেন্ডার ইভেন্ট খোলা হয়েছে।" },
                "ক্যালেন্ডার অ্যাপ খোলা যায়নি।"
            )
            "PLAY_STORE_UPDATE" -> applyBoolean(
                DeviceActionExecutor.openPlayStoreUpdates(context),
                resultNote.ifBlank { "Play Store খোলা হয়েছে।" },
                "Play Store খোলা যায়নি।"
            )
            "FOCUS_MODE" -> {
                val enable = !plan.targetValue.equals("OFF", ignoreCase = true)
                val (ok, msg) = DeviceActionExecutor.setFocusMode(context, enable)
                executionOk = ok
                resultNote = msg
                if (ok) store.updateProfileFields(mapOf("focusModeEnabled" to enable))
            }
            "BATTERY_SAVER" -> {
                val tel = DeviceActionExecutor.readBatteryTelemetry(context)
                executionOk = tel.percent >= 0
                resultNote = tel.recommendationBn
            }
            "REMINDER" -> {
                val cat = plan.category.uppercase().takeIf {
                    it in setOf("GENERAL", "MEDICINE", "WATER", "MEETING", "BILL", "SHOPPING", "TRAVEL")
                } ?: "GENERAL"
                val saveRes = store.addReminder(
                    AssistantReminder(
                        title = plan.payloadText.ifBlank { plan.summary },
                        category = cat,
                        scheduledTimeText = plan.targetValue.ifBlank { "Today" },
                        source = "VOICE",
                    )
                )
                executionOk = saveRes.isSuccess
                if (!executionOk) resultNote = "রিমাইন্ডার সংরক্ষণ করা যায়নি।"
            }
            "EXPENSE" -> {
                if (plan.amount.isFinite() && plan.amount > 0.0) {
                    val saveRes = store.addExpense(
                        ExpenseEntry(
                            title = plan.payloadText.ifBlank { plan.summary }.take(120),
                            amount = plan.amount,
                            category = plan.category.ifBlank { "General" },
                            entryType = "EXPENSE",
                            merchant = plan.targetValue,
                        )
                    )
                    executionOk = saveRes.isSuccess
                    if (!executionOk) resultNote = "খরচের হিসাব সংরক্ষণ করা যায়নি।"
                } else {
                    executionOk = false
                    resultNote = "সঠিক টাকার পরিমাণ বোঝা যায়নি — অনুগ্রহ করে আবার বলুন।"
                }
            }
            "MEMORY_SAVE" -> {
                val saveRes = store.addMemory(
                    MemoryFact(
                        topic = plan.targetValue.ifBlank { "User Preference" },
                        content = plan.payloadText.ifBlank { plan.summary },
                        category = "PREFERENCE",
                    )
                )
                executionOk = saveRes.isSuccess
                if (!executionOk) resultNote = "মেমোরি সংরক্ষণ করা যায়নি।"
            }
            "UNDO" -> {
                val undone = undoLastAction(excludeLogId = logId)
                executionOk = undone
                resultNote = if (undone) "সর্বশেষ কাজটি ফিরিয়ে নেওয়া হয়েছে (Undo)।"
                else "Undo করার মতো কোনো সাম্প্রতিক কাজ পাওয়া যায়নি।"
            }
            "SOS" -> {
                val ok = triggerEmergencySos(context)
                executionOk = ok
                resultNote = if (ok) "SOS বার্তা ও লোকেশন কম্পোজার খোলা হয়েছে।"
                else "SOS SMS কম্পোজার খোলা যায়নি — অবিলম্বে সরাসরি কল করুন।"
            }
            "APP_AUDIT" -> selectTab(AppTab.SECURITY)
            "TRANSLATE" -> {
                _uiState.update {
                    it.copy(
                        activeTab = AppTab.TOOLS,
                        activeToolsSection = ToolsSection.TRANSLATE,
                        translateResult = plan.payloadText.ifBlank { plan.spokenReplyBn },
                    )
                }
                resultNote = plan.spokenReplyBn.ifBlank { "অনুবাদ স্টুডিও খোলা হয়েছে।" }
            }
            "MONEY_TRANSFER" -> resultNote = com.example.core.ShuvoResponseProtocol.formatSecurityBlocked("টাকা পাঠানো বা OTP/PIN সংক্রান্ত কাজ আমি নিজে সম্পন্ন করি না। অনুগ্রহ করে সংশ্লিষ্ট ব্যাংক/মোবাইল ব্যাংকিং অ্যাপে নিজে যাচাই করে নিশ্চিত করুন।")
            "INFO", "CHAT_REPLY" -> {
                executionOk = true
                resultNote = plan.spokenReplyBn.ifBlank { plan.summary }
            }
            "SHORTCUT" -> resultNote = "শর্টকাট '${plan.summary}' অনুমোদিত হয়েছে। আর্থিক বা সংবেদনশীল ধাপগুলো (${plan.payloadText}) সংশ্লিষ্ট অ্যাপে নিজে যাচাই করে সম্পন্ন করুন।"
        }

        val updatedSteps = plan.steps.mapIndexed { idx, s ->
            val st = if (!executionOk && idx == plan.steps.lastIndex) StepStatus.FAILED else StepStatus.DONE
            MultiStepProgressItem(s, st)
        }
        val upperAction = plan.actionType.uppercase()
        val isPureReply = upperAction == "INFO" || upperAction == "CHAT_REPLY" ||
            plan.normalizedIntent.equals("LOCAL_CHAT", ignoreCase = true)
        if (!isPureReply) {
            store.recordLocalAction()
        }
        val pSnap = profileSnapshot()
        val isLowBattery = getCachedBatteryPercent(context) in 1..15
        val isSafety = plan.riskLevel == RiskLevel.HIGH || upperAction in setOf("SOS", "DELETE_DATA", "MONEY_TRANSFER")
        val protocolNote = when {
            !executionOk -> com.example.core.ShuvoResponseProtocol.formatFailure(resultNote)
            isPureReply -> com.example.core.ShuvoResponseProtocol.stripRedundantPrompt(resultNote)
            else -> com.example.core.ShuvoResponseProtocol.formatSingleSuccess(resultNote)
        }
        val formattedNote = ResponseLengthFormatter.format(
            rawReply = protocolNote,
            mode = ResponseLengthMode.fromRaw(pSnap.responseLength),
            forceConcise = pSnap.drivingModeEnabled || isLowBattery,
            isSafetyWarning = isSafety,
        )
        if (logId.isNotBlank()) {
            store.updateCommandStatus(
                logId = logId,
                status = if (executionOk) "COMPLETED" else "FAILED",
                summary = resultNote,
                responseText = formattedNote,
            )
        }
        val suggestions = if (!executionOk) SmartFailureSuggester.suggest(plan.payloadText.ifBlank { plan.targetValue }) else emptyList()
        _uiState.update {
            val nextCtx = if (executionOk) {
                val nowWallMs = System.currentTimeMillis()
                val newActionType = plan.actionType.uppercase()
                val nextOpenedApp = when (newActionType) {
                    "OPEN_APP" -> plan.targetValue.ifBlank { it.voiceContext.lastOpenedApp }
                    "OPEN_CAMERA" -> "Camera"
                    "OPEN_GALLERY" -> "Gallery"
                    "OPEN_BROWSER" -> "Chrome"
                    "OPEN_EMAIL" -> "Gmail"
                    "MAPS" -> "Maps"
                    "OPEN_MUSIC" -> "Music"
                    else -> it.voiceContext.lastOpenedApp
                }
                val appChanged = nextOpenedApp.isNotBlank() &&
                    it.voiceContext.lastOpenedApp.isNotBlank() &&
                    !nextOpenedApp.equals(it.voiceContext.lastOpenedApp, ignoreCase = true)
                val actionChanged = newActionType.isNotBlank() &&
                    it.voiceContext.lastActionType.isNotBlank() &&
                    (newActionType != it.voiceContext.lastActionType ||
                        plan.targetValue != it.voiceContext.lastTargetValue)
                it.voiceContext.copy(
                    lastOpenedApp = nextOpenedApp,
                    lastActionType = newActionType,
                    lastTargetValue = plan.targetValue,
                    previousOpenedApp = if (appChanged) it.voiceContext.lastOpenedApp else it.voiceContext.previousOpenedApp,
                    previousActionType = if (actionChanged) it.voiceContext.lastActionType else it.voiceContext.previousActionType,
                    previousTargetValue = if (actionChanged) it.voiceContext.lastTargetValue else it.voiceContext.previousTargetValue,
                    previousTimestampMs = if (appChanged || actionChanged) it.voiceContext.lastTimestampMs else it.voiceContext.previousTimestampMs,
                    lastDraftKind = when (newActionType) {
                        "SMS", "DRAFT_MESSAGE" -> "SMS"
                        "EMAIL" -> "EMAIL"
                        else -> it.voiceContext.lastDraftKind
                    },
                    lastDraftRecipient = if (newActionType in setOf("SMS", "EMAIL")) plan.targetValue else it.voiceContext.lastDraftRecipient,
                    lastDraftBody = if (newActionType in setOf("SMS", "EMAIL", "SMART_REPLY")) plan.payloadText else it.voiceContext.lastDraftBody,
                    pendingSmsRecipient = if (newActionType == "SMS") "" else it.voiceContext.pendingSmsRecipient,
                    lastTimestampMs = nowWallMs,
                )
            } else it.voiceContext

            it.copy(
                isProcessing = false,
                voicePhase = VoicePhase.IDLE,
                voiceContext = nextCtx,
                pipelineStage = if (executionOk) 5 else 0,
                latestReply = formattedNote,
                latestSteps = plan.steps,
                multiStepProgress = updatedSteps,
                smartSuggestions = suggestions,
                latestFollowUp = if (executionOk) plan.suggestedFollowUp else "প্রয়োজনে অন্যভাবে বা স্পষ্ট করে আবার বলুন।",
                showAccessibilityGuide = needsAccessibilityGuide || it.showAccessibilityGuide,
                errorMessage = if (!executionOk && !needsAccessibilityGuide) formattedNote else it.errorMessage,
                lastSpokenActionType = plan.actionType.uppercase(),
                lastSpokenIsError = !executionOk,
            )
        }
        if (pSnap.voiceRepliesEnabled && formattedNote.isNotBlank() && !_uiState.value.isListening) {
            onSpeak(formattedNote)
        }
        return executionOk
    }

    fun undoLastAction(excludeLogId: String = ""): Boolean {
        val target = commandLogs.value.firstOrNull {
            it.id != excludeLogId && it.status == "COMPLETED" && it.actionType != "UNDO"
        }
        if (target == null) {
            showMessage("Undo করার মতো কোনো সাম্প্রতিক কাজ নেই।")
            return false
        }
        val res = store.updateCommandStatus(target.id, "UNDONE", "Undo করা হয়েছে: ${target.rawCommand}")
        return if (res.isSuccess) {
            store.addMemory(
                MemoryFact(
                    topic = "Undo Feedback",
                    content = "User undid '${target.rawCommand}' (${target.actionType})",
                    category = "FEEDBACK",
                )
            )
            showMessage("সর্বশেষ কাজটি Undo হয়েছে ও মেমোরিতে ফিডব্যাক সেভ হয়েছে।")
            true
        } else {
            showError("Undo সম্পন্ন করা যায়নি।")
            false
        }
    }

    fun generateDailyBriefing(onSpeak: (String) -> Unit) {
        _uiState.update { it.copy(isProcessing = true, pipelineStage = 3, latestReply = "") }
        val openRemindersList = reminders.value.filter { !it.completed }.take(6)
        val openReminders = openRemindersList.joinToString("; ") { "${it.title} (${it.scheduledTimeText})" }
        val recentCmds = commandLogs.value.take(6).joinToString("; ") { it.rawCommand }
        val totalSpend = com.example.core.InsightsEngine.build(expenses.value, emptyList(), emptyList()).currentMonthExpense
        val localBriefing = buildString {
            append("আজকের লোকাল ব্রিফিং: ")
            if (openRemindersList.isNotEmpty()) {
                append("বাকি রিমাইন্ডার ${openRemindersList.size}টি (প্রথমটি: ${openRemindersList.first().title})। ")
            } else {
                append("কোনো বাকি রিমাইন্ডার নেই। ")
            }
            append("মোট রেকর্ডকৃত কমান্ড ${commandLogs.value.size}টি এবং চলতি মাসের খরচ ৳${totalSpend.toInt()}।")
        }
        activeCommandJob?.cancel()
        activeCommandJob = viewModelScope.launch {
            try {
                val prompt = """
                    Create a concise, friendly daily briefing in natural Bangla (under 110 words) for Shuvo AI user.
                    Pending reminders: ${openReminders.ifBlank { "None" }}
                    Recent actions today: ${recentCmds.ifBlank { "None yet" }}
                    Total logged expenses: $totalSpend BDT
                    Include: quick greeting, priority reminder, expense snapshot, and 1 helpful tip.
                """.trimIndent()
                store.recordCloudRequest()
                val text = withTimeoutOrNull(COMMAND_AI_WATCHDOG_MS) {
                    aiEngine.streamText(prompt) { partial ->
                        _uiState.update { it.copy(latestReply = partial) }
                    }
                } ?: throw com.example.ai.ShuvoAiUnavailableException("watchdog_timeout", localBriefing)
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        pipelineStage = 5,
                        latestReply = text,
                        lastDiagnosticLine = aiEngine.lastDiagnosticCode.ifBlank { "AI: briefing_ok" },
                        latestSteps = listOf("লগ ও রিমাইন্ডার সংগ্রহ", "AI সারসংক্ষেপ তৈরি", "ভয়েস প্লেব্যাক"),
                    )
                }
                if (profileSnapshot().voiceRepliesEnabled) onSpeak(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val diag = if (e is com.example.ai.ShuvoAiUnavailableException) "AI: ${e.reasonCode} -> local" else "AI: err -> local"
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        voicePhase = VoicePhase.IDLE,
                        pipelineStage = 5,
                        latestReply = localBriefing,
                        lastDiagnosticLine = diag,
                        latestSteps = listOf("লোকাল রিমাইন্ডার সংগ্রহ", "লোকাল ব্রিফিং তৈরি"),
                    )
                }
                if (profileSnapshot().voiceRepliesEnabled) onSpeak(localBriefing)
            } finally {
                if (_uiState.value.isProcessing) {
                    _uiState.update { it.copy(isProcessing = false, voicePhase = VoicePhase.IDLE) }
                }
            }
        }
    }

    fun analyzePhoto(bitmap: Bitmap, promptText: String, onSpeak: (String) -> Unit) {
        _uiState.update { it.copy(visionLoading = true, visionResult = "") }
        viewModelScope.launch {
            try {
                store.recordCloudRequest()
                val res = withTimeoutOrNull(TOOL_AI_WATCHDOG_MS) {
                    aiEngine.analyzeImage(bitmap, promptText.ifBlank { "এই ছবিটি বিশ্লেষণ করুন ও কোনো লেখা থাকলে পড়ুন।" }) { partial ->
                        _uiState.update { it.copy(visionResult = partial) }
                    }
                } ?: throw com.example.ai.ShuvoAiUnavailableException("timeout", "ছবি বিশ্লেষণ সময়মতো সাড়া দেয়নি (${TOOL_AI_WATCHDOG_MS / 1000L}s)।")
                _uiState.update { it.copy(visionLoading = false, visionResult = res) }
                if (profileSnapshot().voiceRepliesEnabled) onSpeak(res)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = if (e is com.example.ai.ShuvoAiUnavailableException) e.userMessageBn else (e.localizedMessage ?: "ছবি বিশ্লেষণ ব্যর্থ হয়েছে।")
                _uiState.update { it.copy(visionLoading = false, visionResult = msg, errorMessage = msg) }
            } finally {
                if (_uiState.value.visionLoading) _uiState.update { it.copy(visionLoading = false) }
            }
        }
    }

    fun translateText(input: String, targetLang: String, onSpeak: (String) -> Unit) {
        if (input.isBlank()) return
        _uiState.update { it.copy(translateLoading = true, translateResult = "") }
        viewModelScope.launch {
            try {
                val prompt = "Translate naturally into $targetLang without extra commentary:\n$input"
                store.recordCloudRequest()
                val res = withTimeoutOrNull(TOOL_AI_WATCHDOG_MS) {
                    aiEngine.streamText(prompt) { partial ->
                        _uiState.update { it.copy(translateResult = partial) }
                    }
                } ?: throw com.example.ai.ShuvoAiUnavailableException("timeout", "অনুবাদ সময়মতো সাড়া দেয়নি (${TOOL_AI_WATCHDOG_MS / 1000L}s)।")
                _uiState.update { it.copy(translateLoading = false, translateResult = res) }
                if (profileSnapshot().voiceRepliesEnabled) onSpeak(res)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = if (e is com.example.ai.ShuvoAiUnavailableException) e.userMessageBn else (e.localizedMessage ?: "অনুবাদ ব্যর্থ হয়েছে।")
                _uiState.update { it.copy(translateLoading = false, translateResult = msg, errorMessage = msg) }
            } finally {
                if (_uiState.value.translateLoading) _uiState.update { it.copy(translateLoading = false) }
            }
        }
    }

    fun askTutor(topic: String, onSpeak: (String) -> Unit) {
        if (topic.isBlank()) return
        _uiState.update { it.copy(tutorLoading = true, tutorResult = "") }
        viewModelScope.launch {
            try {
                val prompt = """
                    You are a friendly Bangla-English teacher and study companion.
                    Explain clearly step-by-step in easy Bangla with English examples and pronunciation tips:
                    "$topic"
                """.trimIndent()
                store.recordCloudRequest()
                val res = withTimeoutOrNull(TOOL_AI_WATCHDOG_MS) {
                    aiEngine.streamText(prompt) { partial ->
                        _uiState.update { it.copy(tutorResult = partial) }
                    }
                } ?: throw com.example.ai.ShuvoAiUnavailableException("timeout", "টিউটর সময়মতো সাড়া দেয়নি (${TOOL_AI_WATCHDOG_MS / 1000L}s)।")
                _uiState.update { it.copy(tutorLoading = false, tutorResult = res) }
                if (profileSnapshot().voiceRepliesEnabled) onSpeak(res.take(280))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = if (e is com.example.ai.ShuvoAiUnavailableException) e.userMessageBn else (e.localizedMessage ?: "টিউটর উত্তর ব্যর্থ।")
                _uiState.update { it.copy(tutorLoading = false, tutorResult = msg, errorMessage = msg) }
            } finally {
                if (_uiState.value.tutorLoading) _uiState.update { it.copy(tutorLoading = false) }
            }
        }
    }

    fun generateDraft(kind: String, recipientRule: ContactRule?, topic: String) {
        if (topic.isBlank()) return
        _uiState.update { it.copy(draftLoading = true, draftResult = "") }
        val langTone = recipientRule?.let { "Language: ${it.replyLanguage}, Tone: ${it.tone}, Relationship: ${it.relationship}, Recipient: ${it.contactName}" }
            ?: "Match user's input language, clear and natural."
        viewModelScope.launch {
            try {
                val prompt = "Write a ready-to-send $kind draft. $langTone. Include hashtags if social media post. Topic: $topic"
                store.recordCloudRequest()
                val res = withTimeoutOrNull(TOOL_AI_WATCHDOG_MS) {
                    aiEngine.streamText(prompt) { partial ->
                        _uiState.update { it.copy(draftResult = partial) }
                    }
                } ?: throw com.example.ai.ShuvoAiUnavailableException("timeout", "খসড়া তৈরি সময়মতো সাড়া দেয়নি (${TOOL_AI_WATCHDOG_MS / 1000L}s)।")
                _uiState.update { it.copy(draftLoading = false, draftResult = res) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = if (e is com.example.ai.ShuvoAiUnavailableException) e.userMessageBn else (e.localizedMessage ?: "খসড়া তৈরি ব্যর্থ।")
                _uiState.update { it.copy(draftLoading = false, draftResult = msg, errorMessage = msg) }
            } finally {
                if (_uiState.value.draftLoading) _uiState.update { it.copy(draftLoading = false) }
            }
        }
    }

    fun checkScamText(text: String) {
        if (text.isBlank()) return
        val local = ScamHeuristicEngine.analyze(text)
        _uiState.update { it.copy(scamResult = local, scamLoading = true, scamAiExplanation = "") }
        if (local.severity == "HIGH" || local.severity == "MEDIUM") {
            store.addSecurityAlert(
                SecurityAlert(
                    alertType = "SCAM_LINK",
                    severity = local.severity,
                    summary = "স্ক্যাম যাচাইয়ে ঝুঁকি স্কোর ${local.riskScore}/100: ${local.reasons.firstOrNull().orEmpty()}",
                    sourceText = text.take(500),
                    resolved = false,
                )
            )
        }
        viewModelScope.launch {
            try {
                val prompt = """
                    Analyze this message or link for phishing, bKash/Nagad/OTP scams, or fraud.
                    Local score: ${local.riskScore}/100 (${local.severity}).
                    Reply in concise Bangla with: ঝুঁকি স্তর, কেন সন্দেহজনক, ও কী করা উচিত।
                    Message:
                    $text
                """.trimIndent()
                store.recordCloudRequest()
                val res = withTimeoutOrNull(TOOL_AI_WATCHDOG_MS) {
                    aiEngine.streamText(prompt) { partial ->
                        _uiState.update { it.copy(scamAiExplanation = partial) }
                    }
                } ?: "AI বিশ্লেষণ সময়মতো সাড়া দেয়নি; উপরের লোকাল নিরাপত্তা রিপোর্ট দেখুন।"
                _uiState.update { it.copy(scamLoading = false, scamAiExplanation = res) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(scamLoading = false, scamAiExplanation = "AI বিশ্লেষণ অনুপলব্ধ; উপরের লোকাল নিরাপত্তা রিপোর্ট দেখুন।") }
            } finally {
                if (_uiState.value.scamLoading) _uiState.update { it.copy(scamLoading = false) }
            }
        }
    }

    fun triggerEmergencySos(context: Context): Boolean {
        val phone = profileSnapshot().sosContactPhone.ifBlank { store.getEmergencyCardSnapshot().emergencyContactPhone }
        val loc = DeviceActionExecutor.readCoarseLocationText(context) ?: "Location unavailable (enable location permission)"
        val msg = "EMERGENCY SOS (Shuvo AI): আমি বিপদে আছি, দয়া করে সাহায্য করুন! আমার অবস্থান: $loc"
        val ok = DeviceActionExecutor.openSmsComposer(context, phone, msg)
        store.addSecurityAlert(
            SecurityAlert(
                alertType = "SOS_TRIGGER",
                severity = "HIGH",
                summary = if (ok) "জরুরি SOS বার্তা প্রস্তুত করা হয়েছে।" else "SOS SMS কম্পোজার খোলা যায়নি।",
                sourceText = loc,
                resolved = false,
            )
        )
        return ok
    }

    fun addReminder(title: String, category: String, timeText: String, locationTag: String) {
        if (title.isBlank()) return
        store.addReminder(
            AssistantReminder(title = title, category = category, scheduledTimeText = timeText, locationTag = locationTag)
        ).onSuccess { id ->
            pushUndo("REMINDER", id, "রিমাইন্ডার: ${title.trim()}")
            showMessage("রিমাইন্ডার যোগ হয়েছে।")
        }.onFailure { e -> showError(e.localizedMessage ?: "যোগ করা যায়নি।") }
    }

    fun toggleReminder(item: AssistantReminder) {
        store.toggleReminder(item.id, !item.completed)
    }

    fun deleteReminder(id: String) {
        store.deleteReminder(id)
    }

    fun addExpense(title: String, amountText: String, category: String, entryType: String, merchant: String) {
        val normalized = OfflineCommandParser.normalizeBengaliDigits(amountText).replace(",", "").trim()
        val amount = normalized.toDoubleOrNull()
        if (title.isBlank() || amount == null || !amount.isFinite() || amount <= 0.0) {
            showError("সঠিক শিরোনাম ও ধনাত্মক টাকার পরিমাণ লিখুন।")
            return
        }
        store.addExpense(
            ExpenseEntry(title = title.trim(), amount = amount, category = category, entryType = entryType, merchant = merchant.trim())
        ).onSuccess { id ->
            pushUndo("EXPENSE", id, "হিসাব: ${title.trim()}")
            showMessage("হিসাব সংরক্ষিত হয়েছে।")
        }.onFailure { e -> showError(e.localizedMessage ?: "সংরক্ষণ ব্যর্থ।") }
    }

    fun deleteExpense(id: String) {
        store.deleteExpense(id)
    }

    fun addContactRule(name: String, contact: String, rel: String, lang: String, tone: String) {
        if (name.isBlank()) return
        store.addContactRule(
            ContactRule(contactName = name, phoneOrEmail = contact, relationship = rel, replyLanguage = lang, tone = tone)
        ).onSuccess { showMessage("কনট্যাক্ট নিয়ম সংরক্ষিত হয়েছে।") }
    }

    fun deleteContactRule(id: String) {
        store.deleteContactRule(id)
    }

    fun addShortcut(trigger: String, title: String, actionsCsv: String) {
        if (trigger.isBlank()) return
        val actions = actionsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf(title.ifBlank { trigger }) }
        store.addShortcut(
            ShortcutRoutine(triggerPhrase = trigger, title = title.ifBlank { trigger }, actions = actions)
        ).onSuccess { showMessage("শর্টকাট সংরক্ষিত হয়েছে।") }
    }

    fun runShortcut(context: Context, shortcut: ShortcutRoutine, onSpeak: (String) -> Unit) {
        val combinedText = (listOf(shortcut.triggerPhrase, shortcut.title) + shortcut.actions).joinToString(" ")
        val risk = RiskEvaluator.classifyRisk("SHORTCUT", combinedText, RiskLevel.LOW)
        if (risk == RiskLevel.HIGH) {
            val plan = AiCommandPlan(
                normalizedIntent = "SHORTCUT_${shortcut.title.uppercase().take(24)}",
                actionType = "SHORTCUT",
                riskLevel = RiskLevel.HIGH,
                spokenReplyBn = "এই শর্টকাটে সংবেদনশীল কাজ রয়েছে — চালানোর আগে আপনার অনুমতি/PIN প্রয়োজন।",
                spokenReplyEn = "This shortcut contains sensitive steps — please confirm with your PIN before continuing.",
                summary = shortcut.title,
                targetValue = shortcut.id,
                payloadText = shortcut.actions.joinToString(" → "),
                amount = 0.0,
                category = "General",
                steps = shortcut.actions,
                suggestedFollowUp = "",
            )
            val logId = store.addCommandLog(
                CommandLog(
                    rawCommand = shortcut.triggerPhrase,
                    normalizedIntent = plan.normalizedIntent,
                    actionType = "SHORTCUT",
                    riskLevel = "HIGH",
                    executionMode = currentMode().value,
                    status = "PENDING_CONFIRMATION",
                    aiSummary = plan.spokenReplyBn,
                    steps = shortcut.actions,
                )
            ).getOrDefault("")
            val hasPin = hasPinConfigured()
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    voicePhase = VoicePhase.IDLE,
                    pendingAction = PendingAction(
                        logId = logId,
                        rawCommand = shortcut.triggerPhrase,
                        plan = plan,
                        needsPin = hasPin,
                        reasonBn = plan.spokenReplyBn,
                    ),
                    showPinDialog = hasPin,
                    latestReply = plan.spokenReplyBn,
                    latestSteps = shortcut.actions,
                )
            }
            if (profileSnapshot().voiceRepliesEnabled) onSpeak(plan.spokenReplyBn)
            return
        }

        store.incrementShortcutUsage(shortcut.id)
        var focusNote = ""
        if (shortcut.actions.any { it.contains("ফোকাস", true) || it.contains("focus", true) || it.contains("silent", true) }) {
            val (ok, msg) = DeviceActionExecutor.setFocusMode(context, true)
            if (!ok) focusNote = " ($msg)"
        }
        val reply = "শর্টকাট '${shortcut.title}' চালু হয়েছে: ${shortcut.actions.joinToString(" → ")}$focusNote"
        store.addCommandLog(
            CommandLog(
                rawCommand = shortcut.triggerPhrase,
                normalizedIntent = "SHORTCUT_${shortcut.title.uppercase().take(24)}",
                actionType = "SHORTCUT",
                riskLevel = risk.name,
                executionMode = currentMode().value,
                status = "COMPLETED",
                aiSummary = reply,
                steps = shortcut.actions,
                inputSource = "TYPED",
                responseText = reply,
                timestampMs = System.currentTimeMillis(),
            )
        )
        _uiState.update {
            it.copy(
                isProcessing = false,
                voicePhase = VoicePhase.IDLE,
                pipelineStage = 5,
                latestReply = reply,
                latestSteps = shortcut.actions,
                multiStepProgress = shortcut.actions.map { s -> MultiStepProgressItem(s, StepStatus.DONE) },
            )
        }
        if (profileSnapshot().voiceRepliesEnabled) onSpeak(reply)
    }

    fun deleteShortcut(id: String) {
        store.deleteShortcut(id)
    }

    fun addMemory(topic: String, content: String, category: String) {
        if (topic.isBlank() || content.isBlank()) return
        store.addMemory(MemoryFact(topic = topic, content = content, category = category))
            .onSuccess { id ->
                pushUndo("MEMORY", id, "মেমোরি: ${topic.trim()}")
                showMessage("মেমোরিতে সংরক্ষিত হয়েছে।")
            }
    }

    fun deleteMemory(id: String) {
        store.deleteMemory(id)
    }

    fun resolveAlert(alert: SecurityAlert) {
        store.resolveSecurityAlert(alert.id, !alert.resolved)
    }

    // ---- 32 Enhancement Actions & CRUD ----

    fun setElderlyMode(enabled: Boolean) {
        store.updateProfileFields(mapOf("elderlyModeEnabled" to enabled))
            .onSuccess { showMessage(if (enabled) "সহজ ও বড়-বাটন মোড চালু হয়েছে।" else "স্বাভাবিক UI মোড চালু হয়েছে।") }
    }

    fun setResponseLength(mode: String) {
        val clean = ResponseLengthMode.fromRaw(mode).value
        store.updateProfileFields(mapOf("responseLength" to clean))
            .onSuccess { showMessage("উত্তরের দৈর্ঘ্য: ${ResponseLengthMode.fromRaw(clean).labelBn}") }
    }

    fun setMonthlyBudgetLimit(limitText: String) {
        val cleaned = OfflineCommandParser.normalizeBengaliDigits(limitText).replace(",", "").trim()
        val amount = if (cleaned.isBlank()) {
            0.0
        } else {
            cleaned.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
        }
        if (amount == null) {
            showError("সঠিক ধনাত্মক বাজেট সীমা লিখুন (যেমন: ১৫০০০)।")
            return
        }
        store.updateProfileFields(mapOf("monthlyBudgetLimit" to amount))
            .onSuccess { showMessage(if (amount > 0) "মাসিক বাজেট সীমা ৳${amount.toInt()} সেট হয়েছে।" else "বাজেট সীমা বন্ধ করা হয়েছে।") }
    }

    fun toggleOfflineVoicePreferred(enabled: Boolean) {
        store.updateProfileFields(mapOf("offlineVoicePreferred" to enabled))
            .onSuccess { showMessage(if (enabled) "অফলাইন বাংলা STT অগ্রাধিকার চালু (ডিভাইস সাপোর্টের ওপর নির্ভরশীল)।" else "স্বয়ংক্রিয় অনলাইন/অফলাইন STT চালু।") }
    }

    fun completeTutorial() {
        store.updateProfileFields(mapOf("tutorialCompleted" to true))
    }

    fun resetTutorial() {
        store.updateProfileFields(mapOf("tutorialCompleted" to false))
    }

    fun updateMemory(id: String, topic: String, content: String, category: String) {
        if (topic.isBlank() || content.isBlank()) return
        store.updateMemory(id, topic, content, category)
            .onSuccess { showMessage("মেমোরি আপডেট হয়েছে।") }
    }

    fun clearAllMemories() {
        store.clearAllMemories().onSuccess { showMessage("সব কনটেক্সট মেমোরি মুছে ফেলা হয়েছে।") }
    }

    fun addShoppingItem(name: String, quantity: String = "") {
        if (name.isBlank()) return
        store.addShoppingItem(name, quantity).onSuccess { id ->
            pushUndo("SHOPPING", id, "শপিং আইটেম: ${name.trim()}")
            showMessage("শপিং তালিকায় যোগ হয়েছে।")
        }
    }

    fun toggleShoppingItem(item: ShoppingItem) = store.toggleShoppingItem(item.id, !item.purchased)
    fun deleteShoppingItem(id: String) = store.deleteShoppingItem(id)
    fun clearPurchasedShoppingItems() = store.clearPurchasedShoppingItems()

    fun addVoiceNote(title: String, bullets: List<String>, category: String) {
        store.addVoiceNote(title, bullets, category).onSuccess { id ->
            pushUndo("NOTE", id, "নোট: $title")
            showMessage("ভয়েস নোট সংরক্ষিত হয়েছে।")
        }
    }

    fun deleteVoiceNote(id: String) = store.deleteVoiceNote(id)

    fun generatePackingChecklist(tripName: String, items: List<String>) {
        val ids = store.addPackingItems(tripName, items)
        ids.firstOrNull()?.let { firstId -> pushUndo("PACKING", firstId, "প্যাকিং আইটেম ($tripName)") }
        showMessage("'$tripName'-এর প্যাকিং তালিকা তৈরি হয়েছে।")
    }

    fun togglePackingItem(item: PackingItem) = store.togglePackingItem(item.id, !item.packed)
    fun deletePackingItem(id: String) = store.deletePackingItem(id)

    fun saveAppAlias(alias: String, targetPackage: String, targetLabel: String) {
        store.saveAppAlias(alias, targetPackage, targetLabel).onSuccess { id ->
            pushUndo("ALIAS", id, "অ্যাপ ডাকনাম: $alias → $targetLabel")
            showMessage("'$targetLabel'-এর ডাকনাম '$alias' সেভ হয়েছে।")
        }.onFailure { showError("অ্যাপ ডাকনাম ও অ্যাপের নাম উভয়ই দিন।") }
    }

    fun deleteAppAlias(id: String) = store.deleteAppAlias(id)

    fun saveEmergencyCard(card: EmergencyCard) {
        store.saveEmergencyCard(card)
        showMessage("অফলাইন জরুরি কার্ড শুধু এই ফোনে সংরক্ষিত হয়েছে।")
    }

    fun deleteCommandLog(id: String) {
        if (id.isBlank()) return
        store.deleteCommandLog(id)
        showMessage("হিস্ট্রি রেকর্ডটি মুছে ফেলা হয়েছে।")
    }

    fun clearCommandHistoryOnly() {
        store.clearCommandHistoryOnly()
        showMessage("কমান্ড হিস্ট্রি পরিষ্কার করা হয়েছে।")
    }

    fun inspectClipboard(context: Context): ClipboardAnalysis? {
        return try {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (clipText.isBlank()) {
                _uiState.update { it.copy(clipboardAnalysis = null) }
                showMessage("ক্লিপবোর্ড খালি আছে।")
                null
            } else {
                val analysis = ClipboardAssistantEngine.analyze(clipText)
                if (analysis.hadSensitiveSecrets) store.recordRedactedSecret()
                _uiState.update { it.copy(clipboardAnalysis = analysis) }
                analysis
            }
        } catch (_: Exception) {
            showError("ক্লিপবোর্ড পড়া যায়নি।")
            null
        }
    }

    fun clearClipboardAnalysis() = _uiState.update { it.copy(clipboardAnalysis = null) }

    fun clearSmartSuggestions() = _uiState.update { it.copy(smartSuggestions = emptyList()) }

    fun pushUndo(entityType: String, entityId: String, labelBn: String) {
        val rec = UndoRecord(
            id = "u_${System.currentTimeMillis()}_${(Math.random() * 9999).toInt()}",
            entityType = entityType,
            entityId = entityId,
            labelBn = labelBn,
        )
        undoStack.push(rec)
        _uiState.update { it.copy(undoHistory = undoStack.snapshot()) }
    }

    fun undoSpecificRecord(recordId: String) {
        val rec = undoStack.popById(recordId) ?: return
        when (rec.entityType) {
            "EXPENSE" -> store.deleteExpense(rec.entityId)
            "REMINDER" -> store.deleteReminder(rec.entityId)
            "SHOPPING" -> store.deleteShoppingItem(rec.entityId)
            "MEMORY" -> store.deleteMemory(rec.entityId)
            "NOTE" -> store.deleteVoiceNote(rec.entityId)
            "PACKING" -> store.deletePackingItem(rec.entityId)
            "ALIAS" -> store.deleteAppAlias(rec.entityId)
        }
        _uiState.update { it.copy(undoHistory = undoStack.snapshot()) }
        showMessage("Undo সম্পন্ন: ${rec.labelBn}")
    }

    fun startFocusTimer(minutes: Int, onCompleteSpeak: (String) -> Unit = {}) {
        focusTimerJob?.cancel()
        val safeMinutes = minutes.coerceIn(1, 180)
        val total = safeMinutes * 60
        _uiState.update { it.copy(focusTimerTotalSeconds = total, focusTimerRemainingSeconds = total, focusTimerRunning = true) }
        focusTimerJob = viewModelScope.launch {
            var rem = total
            while (rem > 0) {
                delay(1000L)
                rem -= 1
                _uiState.update { it.copy(focusTimerRemainingSeconds = rem) }
            }
            _uiState.update { it.copy(focusTimerRunning = false) }
            val msg = "$safeMinutes মিনিটের ফোকাস সেশন সম্পন্ন হয়েছে! একটু বিরতি নিন।"
            showMessage(msg)
            if (profileSnapshot().voiceRepliesEnabled) onCompleteSpeak(msg)
        }
    }

    fun togglePauseFocusTimer(onCompleteSpeak: (String) -> Unit = {}) {
        val cur = _uiState.value
        if (cur.focusTimerRunning) {
            focusTimerJob?.cancel()
            _uiState.update { it.copy(focusTimerRunning = false) }
        } else if (cur.focusTimerRemainingSeconds > 0) {
            val startRem = cur.focusTimerRemainingSeconds
            _uiState.update { it.copy(focusTimerRunning = true) }
            focusTimerJob = viewModelScope.launch {
                var rem = startRem
                while (rem > 0) {
                    delay(1000L)
                    rem -= 1
                    _uiState.update { it.copy(focusTimerRemainingSeconds = rem) }
                }
                _uiState.update { it.copy(focusTimerRunning = false) }
                val msg = "ফোকাস সেশন সম্পন্ন হয়েছে!"
                showMessage(msg)
                if (profileSnapshot().voiceRepliesEnabled) onCompleteSpeak(msg)
            }
        }
    }

    fun stopFocusTimer() {
        focusTimerJob?.cancel()
        focusTimerJob = null
        _uiState.update { it.copy(focusTimerTotalSeconds = 0, focusTimerRemainingSeconds = 0, focusTimerRunning = false) }
    }

    override fun onCleared() {
        focusTimerJob?.cancel()
        activeCommandJob?.cancel()
        super.onCleared()
    }

    private fun showMessage(msg: String) = _uiState.update { it.copy(snackbarMessage = msg) }
    private fun showError(msg: String) = _uiState.update { it.copy(errorMessage = msg) }

    companion object {
        private const val TAG = "MainViewModel"
        const val COMMAND_AI_WATCHDOG_MS = 8_000L
        const val TOOL_AI_WATCHDOG_MS = 12_000L
    }
}
