package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.accessibility.ShuvoAccessibilityService
import com.example.ai.ShuvoAiEngine
import com.example.core.AssistantMode
import com.example.core.DeviceActionExecutor
import com.example.core.ForegroundWakeWordPolicy
import com.example.core.ReceiptSmsParser
import com.example.core.ShakeSosDetector
import com.example.core.VoiceController
import com.example.core.VoicePipelineStage
import com.example.core.VoiceTimingConfig
import com.example.core.WakePhraseCheckResult
import com.example.core.configureAppCheck
import com.example.data.LocalShuvoStore
import com.example.service.ShuvoHandsFreeWakeService
import com.example.ui.AccessibilityGuideDialog
import com.example.ui.AppTab
import com.example.ui.DashboardScreen
import com.example.ui.HistoryScreen
import com.example.ui.MainViewModel
import com.example.ui.PinVerifyDialog
import com.example.ui.RiskConfirmationDialog
import com.example.ui.SecurityCenterScreen
import com.example.ui.ToolsSection
import com.example.ui.ToolsStudioScreen
import com.example.ui.theme.ShuvoTheme

class MainActivity : ComponentActivity() {
    private var voiceTriggerNonce by mutableIntStateOf(0)
    private var pendingWakeHandoffToken by mutableStateOf<Long?>(null)
    private var sharedTextPayload by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Mandatory Firebase App Check wiring with launch intent for Firebase AI Logic
        configureAppCheck(this, intent)

        // Handle widget / Quick Settings Tile / Share Sheet launch intents
        handleIncomingIntent(intent)

        // STEP 2: Edge-to-edge display
        enableEdgeToEdge()

        // STEP 3: Open Shuvo AI directly with NO Google login screen
        setContent {
            ShuvoMainShell(
                voiceTriggerNonce = voiceTriggerNonce,
                pendingWakeHandoffToken = pendingWakeHandoffToken,
                onConsumeWakeHandoffToken = { pendingWakeHandoffToken = null },
                sharedText = sharedTextPayload,
                onConsumeSharedText = { sharedTextPayload = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == ACTION_SHUVO_VOICE) {
            val handoffToken = intent.getLongExtra(ShuvoHandsFreeWakeService.EXTRA_WAKE_HANDOFF_TOKEN, -1L)
            pendingWakeHandoffToken = handoffToken.takeIf { it > 0L }
            voiceTriggerNonce++
        } else if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            if (!text.isNullOrBlank()) {
                sharedTextPayload = text.take(1500)
            }
        }
    }

    companion object {
        const val ACTION_SHUVO_VOICE = "com.aistudio.shuvoai.action.START_VOICE"
    }
}

@Composable
private fun ShuvoMainShell(
    voiceTriggerNonce: Int,
    pendingWakeHandoffToken: Long?,
    onConsumeWakeHandoffToken: () -> Unit,
    sharedText: String?,
    onConsumeSharedText: () -> Unit,
) {
    val context = LocalContext.current
    val vm: MainViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                MainViewModel(
                    store = LocalShuvoStore(app),
                    aiEngine = ShuvoAiEngine(
                        isCloudConfigured = { com.example.core.FirebaseConfigStatus.isFirebaseConfigured(app) },
                        isNetworkAvailable = { DeviceActionExecutor.isNetworkAvailable(app) },
                    ),
                )
            }
        },
    )

    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val logs by vm.commandLogs.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val shortcuts by vm.shortcuts.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val contactRules by vm.contactRules.collectAsStateWithLifecycle()
    val memories by vm.memories.collectAsStateWithLifecycle()
    val alerts by vm.securityAlerts.collectAsStateWithLifecycle()
    val shoppingItems by vm.shoppingItems.collectAsStateWithLifecycle()
    val voiceNotes by vm.voiceNotes.collectAsStateWithLifecycle()
    val packingItems by vm.packingItems.collectAsStateWithLifecycle()
    val appAliases by vm.appAliases.collectAsStateWithLifecycle()
    val emergencyCard by vm.emergencyCard.collectAsStateWithLifecycle()
    val privacyTelemetry by vm.privacyTelemetry.collectAsStateWithLifecycle()

    val accessibilityConnected by ShuvoAccessibilityService.isConnected.collectAsStateWithLifecycle()
    val lastScreenSummary by ShuvoAccessibilityService.lastScreenSummary.collectAsStateWithLifecycle()
    val wakeSnapshot by ShuvoHandsFreeWakeService.snapshot.collectAsStateWithLifecycle()
    val wakeTelemetry by ShuvoHandsFreeWakeService.telemetry.collectAsStateWithLifecycle()
    var diagRefreshNonce by remember { mutableIntStateOf(0) }
    var lastCapturedRawSpeech by remember { mutableStateOf("") }
    var lastTrailingAfterWake by remember { mutableStateOf("") }
    var lastWakeCheckStatus by remember { mutableStateOf("UNMEASURED") }

    val recoveryStore = remember(context) { com.example.core.VoiceSessionRecoveryStore(context) }
    val voiceController = remember(context) { VoiceController(context) }
    val recordDiagnosticEntry: (
        rawSpeech: String,
        trailingAfterWake: String,
        wakeStatus: String,
        micStatus: String,
        sttStatus: String,
        intent: String,
        functionName: String,
        target: String,
        actionMethod: String,
        securityStatus: String,
        actionStatus: String,
        resultStatus: String,
        ttsStatus: String,
        aiUsed: Boolean,
        aiReason: String,
        errorNote: String,
    ) -> Unit = remember(context, voiceController, vm) {
        { rawSpeech, trailingAfterWake, wakeStatus, micStatus, sttStatus, intent, functionName, target, actionMethod, securityStatus, actionStatus, resultStatus, ttsStatus, aiUsed, aiReason, errorNote ->
            if (vm.diagnosticSession.isActive()) {
                val liveProbe = com.example.core.DeviceLifecycleProbeSnapshot.capture(
                    context = context,
                    accessibilityConnected = ShuvoAccessibilityService.isConnected.value,
                    speechRecognitionAvailable = voiceController.isSpeechRecognitionAvailable(),
                    speechDialogAvailable = voiceController.canLaunchSpeechDialog(),
                    firebaseConfigured = com.example.core.FirebaseConfigStatus.isFirebaseConfigured(context),
                    networkAvailable = DeviceActionExecutor.isNetworkAvailable(context),
                    bluetoothStatus = voiceController.getBluetoothAudioStatus(),
                )
                val liveWakeTel = ShuvoHandsFreeWakeService.telemetry.value
                val sw = voiceController.getStopwatchSnapshot(
                    commandLatency = vm.uiState.value.lastLatencySnapshot,
                    aiModelUsed = vm.aiModelUsed(),
                    aiDiagnostic = vm.aiDiagnosticCode(),
                )
                val c = sw.chainTiming
                val timings = com.example.core.DiagnosticCommandTimings(
                    wakeToMicMs = c.wakeToMicStartMs,
                    micToFirstAudioMs = c.micStartToFirstAudioMs,
                    micToSttReadyMs = c.micStartToSttReadyMs,
                    sttReadyToFirstPartialMs = c.sttReadyToPartialMs,
                    firstPartialToFinalMs = c.firstPartialToFinalMs,
                    finalToIntentMs = c.finalToIntentMs,
                    intentToActionMs = c.intentToActionStartMs,
                    actionToResultMs = c.actionStartToDoneMs,
                    resultToTtsMs = c.verifyToTtsStartMs,
                    totalMs = c.totalEndToEndMs.takeIf { it >= 0L } ?: sw.totalCommandMs,
                )
                val oemReason = liveWakeTel.lastWakeDispatchReason.ifBlank {
                    when {
                        !liveProbe.isInteractive && liveProbe.isKeyguardLocked -> "screen_off_and_keyguard_locked"
                        !liveProbe.isInteractive -> "screen_off_not_interactive"
                        liveProbe.isKeyguardLocked -> "keyguard_locked"
                        !liveProbe.hasMicPermission -> "mic_permission_missing"
                        else -> ""
                    }
                }
                vm.diagnosticSession.recordCommand(
                    userSpeechRaw = rawSpeech,
                    trailingCommandAfterWake = trailingAfterWake,
                    wakeStatus = wakeStatus,
                    micStatus = micStatus,
                    sttStatus = sttStatus,
                    intent = intent,
                    functionName = functionName,
                    target = target,
                    actionMethod = actionMethod,
                    securityStatus = securityStatus,
                    actionStatus = actionStatus,
                    resultStatus = resultStatus,
                    ttsStatus = ttsStatus,
                    aiUsed = aiUsed,
                    aiReason = aiReason,
                    screenInteractive = liveProbe.isInteractive,
                    keyguardLocked = liveProbe.isKeyguardLocked,
                    bluetoothRoute = liveProbe.bluetoothRouteMode.name,
                    oemBlockReason = oemReason,
                    timings = timings,
                    traceEntries = voiceController.getTraceEntries(),
                    errorNote = errorNote,
                )
                vm.notifyDiagnosticRecordChanged()
                diagRefreshNonce++
            }
        }
    }
    DisposableEffect(voiceController, vm) {
        voiceController.onPhaseChanged = { phase -> vm.setVoicePhase(phase) }
        voiceController.onSpeakingChanged = { speaking -> vm.setSpeaking(speaking) }
        voiceController.onVoiceInfoUpdated = { info -> vm.setActiveVoiceInfo(info) }
        voiceController.onStatusHintChanged = { hint -> vm.updateTranscriptStatusHint(hint) }
        voiceController.onBluetoothRouteChanged = { route ->
            if (route.fallbackTriggered && route.oemLimitationBn.isNotBlank()) {
                vm.updateTranscriptStatusHint(route.oemLimitationBn)
            }
        }
        voiceController.onTtsErrorChanged = { err ->
            if (err.isNotBlank()) {
                vm.updateTranscriptStatusHint(err)
            }
        }
        voiceController.onDiagnosticChanged = { diag ->
            vm.updateDiagnosticLine(diag)
            diagRefreshNonce++
        }
        voiceController.onTtsStartLatencyMs = { _, _ ->
            diagRefreshNonce++
        }
        voiceController.onColdStartSpeakStarted = {
            ShuvoHandsFreeWakeService.sendControl(
                context, ShuvoHandsFreeWakeService.ACTION_PAUSE_FOR_TTS
            )
        }
        vm.onDiagnosticCommandFinished = { outcome ->
            val sttLabel = if (outcome.fromVoice) {
                voiceController.getLastSttError().takeIf { it.isNotBlank() && it != "NONE" }
                    ?: voiceController.getStopwatchSnapshot().lastSttOutcome.ifBlank { "OK" }
            } else {
                "TEXT_INPUT"
            }
            val micLabel = if (outcome.fromVoice) {
                voiceController.getMicOwnershipState().name
            } else {
                "TEXT_INPUT"
            }
            recordDiagnosticEntry(
                if (outcome.fromVoice) lastCapturedRawSpeech.ifBlank { outcome.rawCommand } else outcome.rawCommand,
                if (outcome.fromVoice) lastTrailingAfterWake else "",
                if (outcome.fromVoice) lastWakeCheckStatus else "MANUAL_TEXT",
                micLabel,
                sttLabel,
                outcome.intent,
                outcome.functionName,
                outcome.target,
                outcome.actionMethod,
                outcome.securityStatus,
                outcome.actionStatus,
                outcome.resultStatus,
                voiceController.getLastTtsStatus(),
                outcome.aiUsed,
                outcome.aiReason,
                outcome.errorNote,
            )
            lastTrailingAfterWake = ""
        }
        voiceController.getActiveVoiceInfo()?.let { vm.setActiveVoiceInfo(it) }
        onDispose {
            voiceController.onPhaseChanged = null
            voiceController.onSpeakingChanged = null
            voiceController.onVoiceInfoUpdated = null
            voiceController.onStatusHintChanged = null
            voiceController.onBluetoothRouteChanged = null
            voiceController.onTtsErrorChanged = null
            voiceController.onDiagnosticChanged = null
            voiceController.onTtsStartLatencyMs = null
            voiceController.onColdStartSpeakStarted = null
            vm.onDiagnosticCommandFinished = null
            voiceController.release()
        }
    }

    // Track whether the current voice capture is for Pronunciation Practice or command input
    var pendingPracticePhrase by remember { mutableStateOf<String?>(null) }
    // Prevents ON_PAUSE triggered by system speech dialog from clearing pendingPracticePhrase
    var dialogFallbackInFlight by remember { mutableStateOf(false) }

    // Track foreground lifecycle & user-controlled continuous listening (never records in background)
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isAppForeground by remember { mutableStateOf(true) }
    val latestWakeRunning by rememberUpdatedState(wakeSnapshot.running)
    val relistenHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var startVoiceCaptureRef by remember { mutableStateOf<(() -> Unit)?>(null) }

    DisposableEffect(lifecycleOwner, voiceController, relistenHandler, recoveryStore) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    isAppForeground = true
                    val p = vm.profileSnapshot()
                    recoveryStore.save(
                        com.example.core.VoiceRecoverySnapshot(
                            wasAutoModeActive = com.example.core.AssistantMode.fromRaw(p.assistantMode) == com.example.core.AssistantMode.AUTO,
                            wasHideUiEnabled = p.hideVoiceUiEnabled,
                            lastActiveAppPackage = ShuvoAccessibilityService.lastActivePackage.value,
                            lastVoiceCommandRaw = vm.uiState.value.lastVoiceCommandRaw,
                            pendingPatienceCommand = vm.uiState.value.pendingPatienceCommand,
                            processRestartCount = recoveryStore.load().processRestartCount,
                            lastRecoveryReason = "on_resume",
                            savedAtMs = System.currentTimeMillis(),
                        )
                    )
                }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    isAppForeground = false
                    val p = vm.profileSnapshot()
                    recoveryStore.save(
                        com.example.core.VoiceRecoverySnapshot(
                            wasAutoModeActive = com.example.core.AssistantMode.fromRaw(p.assistantMode) == com.example.core.AssistantMode.AUTO,
                            wasHideUiEnabled = p.hideVoiceUiEnabled,
                            lastActiveAppPackage = ShuvoAccessibilityService.lastActivePackage.value,
                            lastVoiceCommandRaw = vm.uiState.value.lastVoiceCommandRaw,
                            pendingPatienceCommand = vm.uiState.value.pendingPatienceCommand,
                            processRestartCount = recoveryStore.load().processRestartCount,
                            lastRecoveryReason = "on_pause_stop",
                            savedAtMs = System.currentTimeMillis(),
                        )
                    )
                    relistenHandler.removeCallbacksAndMessages(null)
                    if (!dialogFallbackInFlight) {
                        voiceController.stopListening()
                        vm.setListening(false)
                        if (latestWakeRunning && !voiceController.isSpeaking()) {
                            ShuvoHandsFreeWakeService.sendControl(
                                context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
        val pkgReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: Intent?) {
                vm.invalidateInstalledAppsCache()
                vm.refreshInstalledApps(context)
            }
        }
        val pkgFilter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, pkgReceiver, pkgFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            try { context.unregisterReceiver(pkgReceiver) } catch (_: Exception) {}
            relistenHandler.removeCallbacksAndMessages(null)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Keep Adaptive TTS rate/pitch, patience timing & offline voice preference synced with live device/user state
    LaunchedEffect(
        isAppForeground,
        profile?.speechRate,
        profile?.voicePitch,
        profile?.speechContinuationMs,
        profile?.postSpeechPatienceMs,
        profile?.drivingModeEnabled,
        profile?.elderlyModeEnabled,
        profile?.nightGuardEnabled,
        profile?.offlineVoicePreferred,
        profile?.responseLength,
    ) {
        val p = vm.profileSnapshot()
        val batPct = DeviceActionExecutor.readBatteryTelemetry(context).percent
        val nightActive = p.nightGuardEnabled && com.example.core.NightGuardManager.evaluate(
            enabled = p.nightGuardEnabled,
            startHour = p.nightGuardStartHour,
            endHour = p.nightGuardEndHour,
            batteryPercent = batPct,
            batteryThreshold = p.batterySaverThreshold.toInt(),
        ).isInNightWindow
        val talkBack = com.example.core.AdaptiveTtsPolicy.isTalkBackActive(context)
        val adapted = com.example.core.AdaptiveTtsPolicy.compute(
            baseRate = p.speechRate.toFloat(),
            drivingMode = p.drivingModeEnabled,
            elderlyMode = p.elderlyModeEnabled,
            nightGuardActive = nightActive,
            batteryPercent = batPct,
            talkBackEnabled = talkBack,
            userResponseLength = com.example.core.ResponseLengthMode.fromRaw(p.responseLength),
        )
        voiceController.setSpeechRate(adapted.effectiveRate)
        voiceController.setPitchOverride(
            p.voicePitch.toFloat().coerceIn(VoiceTimingConfig.MIN_FEMALE_PITCH, VoiceTimingConfig.MAX_FEMALE_PITCH)
        )
        voiceController.setPreferOffline(p.offlineVoicePreferred)
        voiceController.setSpeechTimingOverrides(
            continuationSilenceMs = p.speechContinuationMs,
            postSpeechPatienceMs = p.postSpeechPatienceMs,
        )
    }

    val speakIfEnabled: (String) -> Unit = { reply ->
        val liveUiState = vm.uiState.value
        if (vm.profileSnapshot().voiceRepliesEnabled && reply.isNotBlank() && !voiceController.isListening()) {
            val queued = voiceController.speak(
                text = reply,
                actionTypeHint = liveUiState.lastSpokenActionType,
                isErrorHint = liveUiState.lastSpokenIsError,
                onDone = {
                    voiceController.markPipelineStage(VoicePipelineStage.TTS_COMPLETED)
                    val hasMic = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    val liveUi = vm.uiState.value
                    val liveProfile = vm.profileSnapshot()
                    val shouldRelisten = com.example.core.VoiceModePolicy.shouldAutoRelistenInMode(
                        mode = AssistantMode.fromRaw(liveProfile.assistantMode),
                        autoRelistenEnabled = liveProfile.continuousListeningEnabled,
                        isAppInForeground = isAppForeground,
                        hasMicPermission = hasMic,
                        hasPendingDialog = liveUi.pendingAction != null || liveUi.showPinDialog,
                        isAlreadyListening = voiceController.isListening(),
                        lastActionType = liveUi.voiceContext.lastActionType,
                    )
                    if (shouldRelisten) {
                        // Keep Hands-Free AudioRecord paused so SpeechRecognizer acquires the mic cleanly without collision!
                        relistenHandler.removeCallbacksAndMessages(null)
                        relistenHandler.postDelayed({
                            val latestUi = vm.uiState.value
                            if (isAppForeground && !dialogFallbackInFlight && !voiceController.isListening() && !voiceController.isSpeaking() &&
                                latestUi.pendingAction == null && !latestUi.showPinDialog
                            ) {
                                voiceController.markPipelineStage(VoicePipelineStage.LISTENING_RESUMED)
                                startVoiceCaptureRef?.invoke()
                            } else if (!voiceController.isListening() && !voiceController.isSpeaking() && !dialogFallbackInFlight) {
                                ShuvoHandsFreeWakeService.sendControl(
                                    context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_TTS
                                )
                            }
                        }, VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS)
                    } else {
                        // Resume Hands-Free standby with centralized echo + decay guard (220ms + 300ms = 520ms)
                        ShuvoHandsFreeWakeService.sendControl(
                            context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_TTS
                        )
                    }
                },
            )
            if (queued || voiceController.hasPendingColdStartSpeak()) {
                // Pause AudioRecord VAD while Shuvo speaks (or cold-start reply waits) so speaker output never self-wakes.
                ShuvoHandsFreeWakeService.sendControl(
                    context, ShuvoHandsFreeWakeService.ACTION_PAUSE_FOR_TTS
                )
            } else {
                ShuvoHandsFreeWakeService.sendControl(
                    context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                )
            }
        } else if (!voiceController.isListening() && !voiceController.isSpeaking() && !voiceController.hasPendingColdStartSpeak()) {
            ShuvoHandsFreeWakeService.sendControl(
                context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
            )
        }
    }

    val recordVoiceStage: (VoicePipelineStage, String) -> Unit = { stage, detail ->
        voiceController.markPipelineStage(stage, detail)
    }

    // System Speech Dialog fallback launcher — guarantees voice works even when inline SpeechRecognizer fails
    val speechDialogLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        dialogFallbackInFlight = false
        vm.setListening(false)
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
            val installed = vm.getCachedInstalledApps(context)
            val customAliases = vm.appAliases.value.associate { it.alias to it.targetPackage.ifBlank { it.targetLabel } }
            val spoken = com.example.core.AppLauncherResolver.selectBestCommandHypothesis(matches, installed, customAliases)
            val practiceTarget = pendingPracticePhrase
            pendingPracticePhrase = null
            if (spoken.isNotBlank()) {
                voiceController.markPipelineStage(VoicePipelineStage.FINAL_RECEIVED, "dialog")
                if (practiceTarget != null) {
                    vm.recordPronunciationAttempt(practiceTarget, spoken)
                    ShuvoHandsFreeWakeService.sendControl(
                        context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                    )
                } else {
                    lastCapturedRawSpeech = spoken
                    val handoffToken = pendingWakeHandoffToken
                    if (handoffToken != null) {
                        onConsumeWakeHandoffToken()
                        val customWake = vm.profileSnapshot().wakeWord.ifBlank { ForegroundWakeWordPolicy.DEFAULT_WAKE_WORD }
                        when (val check = ShuvoHandsFreeWakeService.coordinator.verifyHandoffTranscript(handoffToken, spoken, customWake)) {
                            is WakePhraseCheckResult.Confirmed -> {
                                lastWakeCheckStatus = "DETECTED"
                                lastTrailingAfterWake = check.trailingCommand
                                if (check.trailingCommand.isNotBlank()) {
                                    vm.submitCommand(
                                        context = context,
                                        rawInput = check.trailingCommand,
                                        fromVoice = true,
                                        onStageMarked = recordVoiceStage,
                                        activePackageOverride = ShuvoAccessibilityService.lastActivePackage.value,
                                        onSpeak = speakIfEnabled,
                                    )
                                    if (!vm.profileSnapshot().voiceRepliesEnabled) {
                                        ShuvoHandsFreeWakeService.sendControl(context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT)
                                    }
                                } else {
                                    vm.updateTranscriptStatusHint("জি, শুনছি — আপনার কমান্ড বলুন।")
                                    relistenHandler.removeCallbacksAndMessages(null)
                                    relistenHandler.postDelayed({
                                        if (isAppForeground && !dialogFallbackInFlight && !voiceController.isListening() && !voiceController.isSpeaking()) {
                                            startVoiceCaptureRef?.invoke()
                                        } else if (!voiceController.isListening() && !voiceController.isSpeaking() && !dialogFallbackInFlight) {
                                            ShuvoHandsFreeWakeService.sendControl(
                                                context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                                            )
                                        }
                                    }, VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS)
                                }
                            }
                            is WakePhraseCheckResult.RejectedBackgroundNoise,
                            is WakePhraseCheckResult.IgnoredStaleToken -> {
                                lastWakeCheckStatus = "NOT_DETECTED"
                                lastTrailingAfterWake = ""
                                recordDiagnosticEntry(
                                    spoken,
                                    "",
                                    "NOT_DETECTED:${check.javaClass.simpleName}",
                                    voiceController.getMicOwnershipState().name,
                                    "DIALOG_OK",
                                    "NONE",
                                    "NONE",
                                    "NONE",
                                    "none",
                                    "NOT_REACHED",
                                    "SKIPPED",
                                    "REJECTED_WAKE",
                                    voiceController.getLastTtsStatus(),
                                    false,
                                    "wake_rejected",
                                    check.javaClass.simpleName,
                                )
                                // Quietly return to standby without executing background chatter
                                ShuvoHandsFreeWakeService.sendControl(
                                    context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                                )
                            }
                        }
                    } else {
                        lastWakeCheckStatus = "MANUAL_DIALOG"
                        lastTrailingAfterWake = ""
                        vm.submitCommand(
                            context = context,
                            rawInput = spoken,
                            fromVoice = true,
                            onStageMarked = recordVoiceStage,
                            activePackageOverride = ShuvoAccessibilityService.lastActivePackage.value,
                            onSpeak = speakIfEnabled,
                        )
                        if (!vm.profileSnapshot().voiceRepliesEnabled) {
                            ShuvoHandsFreeWakeService.sendControl(context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT)
                        }
                    }
                }
            } else {
                onConsumeWakeHandoffToken()
                ShuvoHandsFreeWakeService.sendControl(
                    context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                )
                vm.setVoiceError("কোনো কথা শনাক্ত হয়নি — আবার চেষ্টা করুন।")
            }
        } else {
            pendingPracticePhrase = null
            onConsumeWakeHandoffToken()
            ShuvoHandsFreeWakeService.sendControl(
                context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
            )
        }
    }

    val launchSystemVoiceDialog: () -> Unit = {
        // Collision guard: never keep TTS speaking while launching system voice capture
        voiceController.stopSpeaking(reason = "dialog_handoff", invokeCompletionCallback = false)
        ShuvoHandsFreeWakeService.sendControl(
            context, ShuvoHandsFreeWakeService.ACTION_PAUSE_FOR_STT
        )
        val lang = if (pendingPracticePhrase != null) "EN" else (profile?.languageMode ?: "BN_EN")
        val prompt = if (pendingPracticePhrase != null) "বলুন: $pendingPracticePhrase" else "কথা বলুন (বাংলা বা English)..."
        if (voiceController.canLaunchSpeechDialog()) {
            try {
                dialogFallbackInFlight = true
                speechDialogLauncher.launch(voiceController.buildRecognizerIntent(lang, prompt))
            } catch (_: Exception) {
                dialogFallbackInFlight = false
                pendingPracticePhrase = null
                ShuvoHandsFreeWakeService.sendControl(
                    context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                )
                vm.setVoiceError("সিস্টেম ভয়েস ডায়ালগ খোলা যায়নি। নিচে লিখে কমান্ড দিন।")
            }
        } else {
            pendingPracticePhrase = null
            ShuvoHandsFreeWakeService.sendControl(
                context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
            )
            vm.setVoiceError("এই ডিভাইসে Google Voice Input সার্ভিস নেই। নিচে লিখে কমান্ড দিন।")
        }
    }

    val handleFinalTranscript: (String) -> Unit = { resolvedText ->
        val target = pendingPracticePhrase
        pendingPracticePhrase = null
        if (target != null) {
            vm.recordPronunciationAttempt(target, resolvedText)
            ShuvoHandsFreeWakeService.sendControl(
                context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
            )
        } else {
            lastCapturedRawSpeech = resolvedText
            val handoffToken = pendingWakeHandoffToken
            if (handoffToken != null) {
                onConsumeWakeHandoffToken()
                val customWake = vm.profileSnapshot().wakeWord.ifBlank { ForegroundWakeWordPolicy.DEFAULT_WAKE_WORD }
                when (val check = ShuvoHandsFreeWakeService.coordinator.verifyHandoffTranscript(handoffToken, resolvedText, customWake)) {
                    is WakePhraseCheckResult.Confirmed -> {
                        lastWakeCheckStatus = "DETECTED"
                        lastTrailingAfterWake = check.trailingCommand
                        if (check.trailingCommand.isNotBlank()) {
                            vm.submitCommand(
                                context = context,
                                rawInput = check.trailingCommand,
                                fromVoice = true,
                                onStageMarked = recordVoiceStage,
                                activePackageOverride = ShuvoAccessibilityService.lastActivePackage.value,
                                onSpeak = speakIfEnabled,
                            )
                            if (!vm.profileSnapshot().voiceRepliesEnabled) {
                                ShuvoHandsFreeWakeService.sendControl(context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT)
                            }
                        } else {
                            vm.updateTranscriptStatusHint("জি, শুনছি — আপনার কমান্ড বলুন।")
                            relistenHandler.removeCallbacksAndMessages(null)
                            relistenHandler.postDelayed({
                                if (isAppForeground && !dialogFallbackInFlight && !voiceController.isListening() && !voiceController.isSpeaking()) {
                                    startVoiceCaptureRef?.invoke()
                                } else if (!voiceController.isListening() && !voiceController.isSpeaking() && !dialogFallbackInFlight) {
                                    ShuvoHandsFreeWakeService.sendControl(
                                        context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                                    )
                                }
                            }, VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS)
                        }
                    }
                    is WakePhraseCheckResult.RejectedBackgroundNoise,
                    is WakePhraseCheckResult.IgnoredStaleToken -> {
                        lastWakeCheckStatus = "NOT_DETECTED"
                        lastTrailingAfterWake = ""
                        recordDiagnosticEntry(
                            resolvedText,
                            "",
                            "NOT_DETECTED:${check.javaClass.simpleName}",
                            voiceController.getMicOwnershipState().name,
                            voiceController.getStopwatchSnapshot().lastSttOutcome.ifBlank { "OK" },
                            "NONE",
                            "NONE",
                            "NONE",
                            "none",
                            "NOT_REACHED",
                            "SKIPPED",
                            "REJECTED_WAKE",
                            voiceController.getLastTtsStatus(),
                            false,
                            "wake_rejected",
                            check.javaClass.simpleName,
                        )
                        // Silently resume standby without executing unrelated ambient speech
                        ShuvoHandsFreeWakeService.sendControl(
                            context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                        )
                    }
                }
            } else {
                lastWakeCheckStatus = "MANUAL_MODE"
                lastTrailingAfterWake = ""
                vm.submitCommand(
                    context = context,
                    rawInput = resolvedText,
                    fromVoice = true,
                    onStageMarked = recordVoiceStage,
                    activePackageOverride = ShuvoAccessibilityService.lastActivePackage.value,
                    onSpeak = speakIfEnabled,
                )
                if (!vm.profileSnapshot().voiceRepliesEnabled) {
                    ShuvoHandsFreeWakeService.sendControl(context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT)
                }
            }
        }
    }

    val startVoiceCapture: () -> Unit = {
        lastCapturedRawSpeech = ""
        lastTrailingAfterWake = ""
        val practiceTarget = pendingPracticePhrase
        val langMode = if (practiceTarget != null) "EN" else (profile?.languageMode ?: "BN_EN")
        // Synchronously pause & release standby AudioRecord so SpeechRecognizer gets exclusive mic access
        val wasHoldingMic = ShuvoHandsFreeWakeService.pauseImmediatelyForStt(context)
        val handoffTok = pendingWakeHandoffToken
        var wakeDetectedAtMs = -1L
        var preRollMs = -1L
        var preRollMode = com.example.core.PreRollDeliveryMode.NONE.code
        if (handoffTok != null) {
            val freshSnap = ShuvoHandsFreeWakeService.preRollHandoffStore.consumeIfFresh(
                token = handoffTok,
                nowElapsedMs = android.os.SystemClock.elapsedRealtime(),
            )
            if (freshSnap != null) {
                wakeDetectedAtMs = freshSnap.capturedAtElapsedMs
                preRollMs = freshSnap.durationMs
                preRollMode = freshSnap.deliveryMode.code
                // Strict privacy hygiene: wipe raw PCM bytes immediately in snapshot-only mode
                freshSnap.wipe()
            } else {
                wakeDetectedAtMs = wakeTelemetry.lastWakeDetectedElapsedMs
                preRollMs = wakeTelemetry.lastPreRollMs
                preRollMode = wakeTelemetry.lastPreRollDeliveryMode
            }
        }
        voiceController.startListening(
            languageMode = langMode,
            onPartialResult = { vm.updateTranscript(it) },
            onFinalResult = { text ->
                handleFinalTranscript(text)
            },
            onFinalAlternatives = { alternatives ->
                val target = pendingPracticePhrase
                if (target != null) {
                    handleFinalTranscript(alternatives.first())
                } else {
                    val installed = vm.getCachedInstalledApps(context)
                    val customAliases = vm.appAliases.value.associate { it.alias to it.targetPackage.ifBlank { it.targetLabel } }
                    val best = com.example.core.AppLauncherResolver.selectBestCommandHypothesis(alternatives, installed, customAliases)
                    handleFinalTranscript(best)
                }
            },
            onError = { msg ->
                pendingPracticePhrase = null
                val hadWakeHandoff = pendingWakeHandoffToken != null
                onConsumeWakeHandoffToken()
                val sttErr = voiceController.getLastSttError().ifBlank { "ERROR_UNKNOWN" }
                val isMicFail = msg.contains("মাইক্রোফোন", ignoreCase = true) ||
                    msg.contains("permission", ignoreCase = true) ||
                    msg.contains("mic", ignoreCase = true)
                recordDiagnosticEntry(
                    "",
                    "",
                    if (hadWakeHandoff) "HANDOFF_FAILED" else "MANUAL_MODE",
                    if (isMicFail) "FAILED:$sttErr" else voiceController.getMicOwnershipState().name,
                    "ERROR:$sttErr",
                    "NONE",
                    "NONE",
                    "NONE",
                    "none",
                    "NOT_REACHED",
                    "SKIPPED",
                    "STT_OR_MIC_ERROR",
                    voiceController.getLastTtsStatus(),
                    false,
                    "not_reached",
                    msg.take(120),
                )
                ShuvoHandsFreeWakeService.sendControl(
                    context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
                )
                vm.setVoiceError(msg)
            },
            onListeningChanged = { vm.setListening(it) },
            onRmsChanged = { vm.setVoiceRms(it) },
            onFallbackToDialog = {
                launchSystemVoiceDialog()
            },
            micHandoffDelayMs = if (wasHoldingMic) 120L else 0L,
            wakeDetectedAtMs = wakeDetectedAtMs,
            preRollMs = preRollMs,
            preRollDeliveryMode = preRollMode,
        )
    }
    LaunchedEffect(startVoiceCapture) {
        startVoiceCaptureRef = startVoiceCapture
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceCapture()
        } else {
            pendingPracticePhrase = null
            vm.setVoiceError("মাইক্রোফোন অনুমতি দেওয়া হয়নি — নিচে লিখে কমান্ড দিন বা সিস্টেম ডায়ালগ চেষ্টা করুন।")
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        vm.triggerEmergencySos(context)
    }

    val standbyNotificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Always start visible foreground standby service even if user declines optional notification banner
        if (AssistantMode.fromRaw(vm.profileSnapshot().assistantMode) == AssistantMode.AUTO) {
            ShuvoHandsFreeWakeService.start(context)
        }
    }

    val standbyMicPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && AssistantMode.fromRaw(vm.profileSnapshot().assistantMode) == AssistantMode.AUTO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                standbyNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                ShuvoHandsFreeWakeService.start(context)
            }
        } else {
            vm.setVoiceError("Hands-Free Standby চালু করতে মাইক্রোফোন অনুমতি ও Auto Mode প্রয়োজন।")
        }
    }

    val onToggleHandsFreeStandby: (Boolean) -> Unit = { enable ->
        if (!enable) {
            ShuvoHandsFreeWakeService.stop(context)
        } else if (AssistantMode.fromRaw(vm.profileSnapshot().assistantMode) != AssistantMode.AUTO) {
            vm.setVoiceError("Hands-Free Standby শুধু Auto Mode-এ কাজ করে।")
        } else {
            val hasMic = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                standbyMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                standbyNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                ShuvoHandsFreeWakeService.start(context)
            }
        }
    }

    val onMicToggle: () -> Unit = {
        relistenHandler.removeCallbacksAndMessages(null)
        if (vm.uiState.value.isProcessing) {
            vm.cancelActiveProcessing()
        }
        if (voiceController.isListening() || vm.uiState.value.isListening) {
            voiceController.stopListening()
            vm.setListening(false)
            pendingPracticePhrase = null
            onConsumeWakeHandoffToken()
            ShuvoHandsFreeWakeService.sendControl(
                context, ShuvoHandsFreeWakeService.ACTION_RESUME_AFTER_STT
            )
        } else {
            // Immediately stop any active TTS so user speech is never cut off or echoed
            voiceController.stopSpeaking(reason = "mic_tap", invokeCompletionCallback = false)
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) startVoiceCapture()
            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val onPracticeWithVoice: (String) -> Unit = { phrase ->
        relistenHandler.removeCallbacksAndMessages(null)
        voiceController.stopSpeaking(reason = "practice_voice", invokeCompletionCallback = false)
        if (uiState.isListening) {
            voiceController.stopListening()
            vm.setListening(false)
        }
        pendingPracticePhrase = phrase
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) startVoiceCapture()
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val onTriggerSosSafe: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) vm.triggerEmergencySos(context)
        else locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    // Idea #1: Auto-trigger voice when launched from Home-Screen Widget or Quick Settings Tile
    val latestOnMicToggle by rememberUpdatedState(onMicToggle)
    LaunchedEffect(voiceTriggerNonce) {
        if (voiceTriggerNonce > 0) {
            vm.selectTab(AppTab.HOME)
            if (!vm.uiState.value.isListening) latestOnMicToggle()
        }
    }

    // Idea #2 & #53: Route Android Share Sheet text into SMS Receipt Parser or Scam Checker
    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) {
            if (ReceiptSmsParser.looksLikeReceiptSms(sharedText)) {
                vm.setSharedSmsText(sharedText)
            } else {
                vm.selectTab(AppTab.SECURITY)
                vm.checkScamText(sharedText)
            }
            onConsumeSharedText()
        }
    }

    // Idea #5: Foreground Shake-to-SOS accelerometer detector (only active when user enables toggle)
    val shakeEnabled = profile?.shakeSosEnabled == true
    DisposableEffect(context, shakeEnabled) {
        val detector = if (shakeEnabled) {
            ShakeSosDetector(context) {
                onTriggerSosSafe()
            }.also { it.start() }
        } else null
        onDispose { detector?.stop() }
    }

    // Enforce zero state leak whenever mode transitions to MANUAL (from Widget, Settings, or Home)
    val activeModeRaw = profile?.assistantMode
    LaunchedEffect(activeModeRaw) {
        if (activeModeRaw == AssistantMode.MANUAL.value) {
            relistenHandler.removeCallbacksAndMessages(null)
            pendingPracticePhrase = null
            onConsumeWakeHandoffToken()
            if (voiceController.isListening() || vm.uiState.value.isListening) {
                voiceController.stopListening()
                vm.setListening(false)
            }
            if (wakeSnapshot.running) {
                ShuvoHandsFreeWakeService.stop(context)
            }
        }
    }

    BackHandler(enabled = uiState.activeTab != AppTab.HOME) {
        vm.selectTab(AppTab.HOME)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.consumeSnackbar()
        }
    }
    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar("⚠ $it")
            vm.consumeError()
        }
    }

    val darkTheme = profile?.darkTheme ?: uiState.localDarkTheme
    ShuvoTheme(darkTheme = darkTheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpanded = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!isExpanded) {
                        NavigationBar(windowInsets = WindowInsets.navigationBars) {
                            AppTab.entries.forEach { tab ->
                                val selected = uiState.activeTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { vm.selectTab(tab) },
                                    icon = { Icon(tabIcon(tab, selected), contentDescription = tab.labelEn) },
                                    label = { Text(tab.labelBn, maxLines = 1) },
                                    modifier = Modifier.testTag("nav_${tab.route}"),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (isExpanded) {
                        NavigationRail(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                            AppTab.entries.forEach { tab ->
                                val selected = uiState.activeTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { vm.selectTab(tab) },
                                    icon = { Icon(tabIcon(tab, selected), contentDescription = tab.labelEn) },
                                    label = { Text(tab.labelBn, maxLines = 1) },
                                    modifier = Modifier.testTag("rail_${tab.route}"),
                                )
                            }
                        }
                    }

                    when (uiState.activeTab) {
                        AppTab.HOME -> DashboardScreen(
                            uiState = uiState,
                            profile = profile,
                            logs = logs,
                            reminders = reminders,
                            expenses = expenses,
                            alerts = alerts,
                            shortcuts = shortcuts,
                            onModeChange = { newMode ->
                                if (newMode == AssistantMode.MANUAL) {
                                    relistenHandler.removeCallbacksAndMessages(null)
                                    voiceController.stopListening()
                                    voiceController.stopSpeaking(reason = "manual_mode", invokeCompletionCallback = false)
                                    if (wakeSnapshot.running) {
                                        ShuvoHandsFreeWakeService.stop(context)
                                    }
                                }
                                vm.setAssistantMode(newMode, context)
                            },
                            onToggleTheme = vm::toggleTheme,
                            onMicToggle = onMicToggle,
                            onLaunchVoiceDialog = {
                                pendingPracticePhrase = null
                                launchSystemVoiceDialog()
                            },
                            onSubmitCommand = { q -> vm.submitCommand(context, q, speakIfEnabled) },
                            onDailyBriefing = { vm.generateDailyBriefing(speakIfEnabled) },
                            onUndoLast = { vm.undoLastAction() },
                            onToggleFocus = { vm.toggleFocusMode(context) },
                            onToggleDriving = vm::toggleDrivingMode,
                            onOpenVision = { vm.selectToolsSection(ToolsSection.VISION) },
                            onOpenSos = onTriggerSosSafe,
                            onOpenBatteryCheck = {
                                val tel = DeviceActionExecutor.readBatteryTelemetry(context)
                                vm.submitCommand(context, "ব্যাটারি কত আছে?") { speakIfEnabled(tel.recommendationBn) }
                            },
                            onDismissTutorial = vm::completeTutorial,
                            onTogglePauseFocusTimer = { vm.togglePauseFocusTimer(speakIfEnabled) },
                            onStopFocusTimer = vm::stopFocusTimer,
                            onUndoSpecificRecord = vm::undoSpecificRecord,
                            onDismissSmartSuggestions = vm::clearSmartSuggestions,
                            onDismissClipboardAnalysis = vm::clearClipboardAnalysis,
                            onSaveClipboardAsNote = { txt ->
                                val draft = com.example.core.VoiceNoteEngine.structure(txt)
                                vm.addVoiceNote(draft.title, draft.bullets, draft.category)
                            },
                            onToggleHideVoiceUi = vm::setHideVoiceUi,
                            onCancelProcessing = vm::cancelActiveProcessing,
                            onOpenHistory = { folder -> vm.openHistoryFolder(folder) },
                        )

                        AppTab.HISTORY -> HistoryScreen(
                            logs = logs,
                            alerts = alerts,
                            initialFolder = uiState.preferredHistoryFolder,
                            onReplayCommand = { cmd ->
                                vm.selectTab(AppTab.HOME)
                                vm.submitCommand(context, cmd, speakIfEnabled)
                            },
                            onResolveAlert = vm::resolveAlert,
                            onClearCommandHistory = vm::clearCommandHistoryOnly,
                            onClearAlerts = vm::clearSecurityAlertsOnly,
                            onDeleteCommandLog = { log -> vm.deleteCommandLog(log.id) },
                            onDeleteAlert = { alert -> vm.deleteSecurityAlert(alert.id) },
                        )

                        AppTab.TOOLS -> ToolsStudioScreen(
                            uiState = uiState,
                            reminders = reminders,
                            expenses = expenses,
                            contactRules = contactRules,
                            shortcuts = shortcuts,
                            memories = memories,
                            practiceBestScore = profile?.practiceBestScore ?: 0,
                            practiceCompletedCount = profile?.practiceCompletedCount ?: 0,
                            onSelectSection = vm::selectToolsSection,
                            onAnalyzePhoto = { bmp, p -> vm.analyzePhoto(bmp, p, speakIfEnabled) },
                            onTranslate = { txt, lang -> vm.translateText(txt, lang, speakIfEnabled) },
                            onAskTutor = { q -> vm.askTutor(q, speakIfEnabled) },
                            onSpeakPhrase = { phrase -> voiceController.speakSlowEnglish(phrase) },
                            onPracticeWithVoice = onPracticeWithVoice,
                            onClearSharedSmsText = vm::clearSharedSmsText,
                            onAddParsedReceiptExpense = vm::addParsedReceiptExpense,
                            onAddRoutineSlotReminder = vm::addRoutineSlotReminder,
                            onAddAllDailyRoutine = vm::addAllDailyRoutine,
                            onAddExpense = vm::addExpense,
                            onDeleteExpense = vm::deleteExpense,
                            onAddReminder = vm::addReminder,
                            onToggleReminder = vm::toggleReminder,
                            onDeleteReminder = vm::deleteReminder,
                            onGenerateDraft = vm::generateDraft,
                            onAddContactRule = vm::addContactRule,
                            onDeleteContactRule = vm::deleteContactRule,
                            onAddShortcut = vm::addShortcut,
                            onRunShortcut = { sc -> vm.runShortcut(context, sc, speakIfEnabled) },
                            onDeleteShortcut = vm::deleteShortcut,
                            onAddMemory = vm::addMemory,
                            onDeleteMemory = vm::deleteMemory,
                            shoppingItems = shoppingItems,
                            voiceNotes = voiceNotes,
                            packingItems = packingItems,
                            monthlyBudgetLimit = profile?.monthlyBudgetLimit ?: 0.0,
                            onAddShoppingItem = vm::addShoppingItem,
                            onToggleShoppingItem = vm::toggleShoppingItem,
                            onDeleteShoppingItem = vm::deleteShoppingItem,
                            onClearPurchasedShopping = vm::clearPurchasedShoppingItems,
                            onDeleteVoiceNote = vm::deleteVoiceNote,
                            onGeneratePacking = vm::generatePackingChecklist,
                            onTogglePacking = vm::togglePackingItem,
                            onDeletePacking = vm::deletePackingItem,
                            onReadAloudText = speakIfEnabled,
                            onClearAllMemories = vm::clearAllMemories,
                            onUpdateMemory = vm::updateMemory,
                        )

                        AppTab.SECURITY -> SecurityCenterScreen(
                            uiState = uiState,
                            profile = profile,
                            alerts = alerts,
                            hasPinConfigured = vm.hasPinConfigured(),
                            onModeChange = { newMode ->
                                if (newMode == AssistantMode.MANUAL) {
                                    relistenHandler.removeCallbacksAndMessages(null)
                                    voiceController.stopListening()
                                    voiceController.stopSpeaking(reason = "manual_mode", invokeCompletionCallback = false)
                                    if (wakeSnapshot.running) {
                                        ShuvoHandsFreeWakeService.stop(context)
                                    }
                                }
                                vm.setAssistantMode(newMode, context)
                            },
                            onSetLanguageMode = vm::setLanguageMode,
                            onToggleVoiceReplies = vm::toggleVoiceReplies,
                            onToggleContinuousListening = vm::toggleContinuousListening,
                            onSavePin = vm::saveSecurityPin,
                            onSaveSosContact = vm::saveSosContact,
                            onTriggerSos = onTriggerSosSafe,
                            onCheckScam = vm::checkScamText,
                            onResolveAlert = vm::resolveAlert,
                            onOpenAccessibilityGuide = { vm.openAccessibilityGuide(true) },
                            onResetLocalData = vm::clearAllLocalData,
                            onSelectTone = vm::setReplyTone,
                            onChangeSpeechRate = { r ->
                                voiceController.setSpeechRate(r)
                                vm.setSpeechRate(r)
                            },
                            onPreviewVoice = { sample -> voiceController.speak(sample) },
                            onToggleNightGuard = vm::toggleNightGuard,
                            onChangeNightGuardWindow = vm::setNightGuardWindow,
                            onApplyFocusNow = { vm.toggleFocusMode(context) },
                            onToggleShakeSos = vm::toggleShakeSos,
                            onExportBackup = vm::exportEncryptedBackup,
                            onImportBackup = vm::importEncryptedBackup,
                            onRefreshInstalledApps = { vm.refreshInstalledApps(context) },
                            onLaunchInstalledApp = { app -> vm.launchInstalledAppDirect(context, app) },
                            appAliases = appAliases,
                            emergencyCard = emergencyCard,
                            privacyTelemetry = privacyTelemetry,
                            onSaveAppAlias = vm::saveAppAlias,
                            onDeleteAppAlias = vm::deleteAppAlias,
                            onSaveEmergencyCard = vm::saveEmergencyCard,
                            onSetElderlyMode = vm::setElderlyMode,
                            onSetResponseLength = vm::setResponseLength,
                            onSetOfflineVoice = vm::toggleOfflineVoicePreferred,
                            onSetBudgetLimit = vm::setMonthlyBudgetLimit,
                            onReplayTutorial = {
                                vm.resetTutorial()
                                vm.selectTab(AppTab.HOME)
                            },
                            onClearHistoryOnly = vm::clearCommandHistoryOnly,
                            onToggleHideVoiceUi = vm::setHideVoiceUi,
                            onChangePostSpeechPatienceMs = vm::setPostSpeechPatienceMs,
                            onChangeSpeechContinuationMs = vm::setSpeechContinuationMs,
                            onChangeVoicePitch = { p ->
                                voiceController.setPitchOverride(p)
                                vm.setVoicePitch(p)
                            },
                            onCancelVoiceSession = {
                                relistenHandler.removeCallbacksAndMessages(null)
                                voiceController.stopListening()
                                voiceController.stopSpeaking(reason = "user_cancel", invokeCompletionCallback = false)
                                pendingPracticePhrase = null
                                vm.cancelActiveVoiceOrPatience()
                            },
                            onRetryLastCommand = {
                                vm.retryLastVoiceCommand(context, speakIfEnabled)
                            },
                            handsFreeStandbyRunning = wakeSnapshot.running,
                            handsFreeStatusLabelBn = wakeSnapshot.state.labelBn,
                            onToggleHandsFreeStandby = onToggleHandsFreeStandby,
                            diagnosticsCardContent = {
                                val probeSnapshot = remember(
                                    diagRefreshNonce,
                                    accessibilityConnected,
                                    wakeSnapshot.bluetoothRouteMode,
                                    isAppForeground,
                                ) {
                                    com.example.core.DeviceLifecycleProbeSnapshot.capture(
                                        context = context,
                                        accessibilityConnected = accessibilityConnected,
                                        speechRecognitionAvailable = voiceController.isSpeechRecognitionAvailable(),
                                        speechDialogAvailable = voiceController.canLaunchSpeechDialog(),
                                        firebaseConfigured = com.example.core.FirebaseConfigStatus.isFirebaseConfigured(context),
                                        networkAvailable = DeviceActionExecutor.isNetworkAvailable(context),
                                        bluetoothStatus = voiceController.getBluetoothAudioStatus(),
                                    )
                                }
                                val stopwatchSnapshot = remember(
                                    diagRefreshNonce,
                                    uiState.lastLatencySnapshot,
                                    uiState.lastDiagnosticLine,
                                ) {
                                    voiceController.getStopwatchSnapshot(
                                        commandLatency = uiState.lastLatencySnapshot,
                                        aiModelUsed = vm.aiModelUsed(),
                                        aiDiagnostic = vm.aiDiagnosticCode(),
                                    )
                                }
                                val ttsInventory = remember(diagRefreshNonce, uiState.activeVoiceInfo) {
                                    voiceController.getTtsVoiceInventory()
                                }
                                val chain = stopwatchSnapshot.chainTiming
                                val lastCommandDiagnostic = remember(
                                    diagRefreshNonce,
                                    uiState.lastLatencySnapshot,
                                    uiState.lastDiagnosticLine,
                                    uiState.lastCmdActionFn,
                                    uiState.lastCmdActionMethod,
                                    wakeTelemetry.lastPreRollMs,
                                ) {
                                    com.example.core.LastCommandDiagnosticRecord(
                                        wakeDetectorType = wakeTelemetry.wakeDetectorType,
                                        wakeDetectedAtMs = voiceController.getLastWakeDetectedElapsedMs(),
                                        wakePreRollMs = voiceController.getLastPreRollCapturedMs().takeIf { it >= 0L } ?: wakeTelemetry.lastPreRollMs,
                                        wakeHandoffMs = voiceController.getLastWakeToHandoffMs(),
                                        preRollDeliveryMode = voiceController.getLastPreRollModeUsed(),
                                        micState = voiceController.getMicOwnershipState().name,
                                        micCurrentOwner = voiceController.getMicCurrentOwner(),
                                        micPreviousOwner = voiceController.getMicPreviousOwner(),
                                        micLastTransition = voiceController.getLastMicTransitionLine(),
                                        sttLocale = voiceController.getLastSttLocale(),
                                        sttReadyMs = chain.micStartToSttReadyMs,
                                        sttFirstPartialMs = chain.sttReadyToPartialMs,
                                        sttFinalMs = chain.sttReadyToFinalMs,
                                        sttError = voiceController.getLastSttError(),
                                        detectedIntent = uiState.lastCmdIntent.ifBlank { "UNMEASURED" },
                                        resolvedTarget = uiState.lastCmdTarget.ifBlank { "UNMEASURED" },
                                        actionFunction = uiState.lastCmdActionFn.ifBlank { "UNMEASURED" },
                                        actionMethod = uiState.lastCmdActionMethod.ifBlank { "UNMEASURED" },
                                        actionStartMs = chain.finalToActionStartMs,
                                        actionDoneMs = chain.actionStartToDoneMs,
                                        actionOk = uiState.lastCmdActionOk,
                                        aiUsed = uiState.lastCmdAiUsed,
                                        aiReason = uiState.lastCmdAiReason,
                                        aiLatencyMs = uiState.lastCmdAiLatencyMs,
                                        aiTraceSummary = vm.aiRequestTraceSummary(),
                                        ttsStartMs = chain.verifyToTtsStartMs,
                                        ttsDoneMs = chain.ttsStartToDoneMs,
                                        ttsStatus = voiceController.getLastTtsStatus(),
                                    )
                                }
                                val sessionRecords = remember(uiState.diagnosticSessionNonce) {
                                    vm.diagnosticSession.recordsSnapshot()
                                }
                                val sessionReportText = remember(
                                    uiState.diagnosticSessionNonce,
                                    diagRefreshNonce,
                                    ttsInventory,
                                    wakeTelemetry,
                                ) {
                                    vm.diagnosticSession.buildSessionReport(
                                        probe = probeSnapshot,
                                        wakeTelemetry = wakeTelemetry,
                                        ttsInventory = ttsInventory,
                                    )
                                }
                                com.example.ui.VoiceDiagnosticsCard(
                                    probe = probeSnapshot,
                                    stopwatch = stopwatchSnapshot,
                                    wakeSnapshot = wakeSnapshot,
                                    wakeTelemetry = wakeTelemetry,
                                    ttsInventory = ttsInventory,
                                    lastDiagnosticLine = uiState.lastDiagnosticLine,
                                    lastCommandDiagnostic = lastCommandDiagnostic,
                                    sessionActive = uiState.diagnosticSessionActive,
                                    selectedScenarioId = uiState.diagnosticScenarioId,
                                    sessionRecords = sessionRecords,
                                    sessionReportText = sessionReportText,
                                    onToggleSession = {
                                        if (uiState.diagnosticSessionActive) {
                                            vm.stopDiagnosticSession()
                                        } else {
                                            vm.startDiagnosticSession()
                                        }
                                        diagRefreshNonce++
                                    },
                                    onClearSession = {
                                        vm.clearDiagnosticSession()
                                        diagRefreshNonce++
                                    },
                                    onSelectScenario = { id ->
                                        vm.selectDiagnosticScenario(id)
                                    },
                                    onRunMicSttProbe = {
                                        diagRefreshNonce++
                                        onMicToggle()
                                    },
                                    onRunFemaleTtsProbe = {
                                        val ok = voiceController.speak(
                                            text = "হ্যালো! আমি শুভ এ আই। এখন আপনার ফোনের নারী ভয়েস ও ল্যাটেন্সি পরীক্ষা করা হচ্ছে।",
                                            actionTypeHint = "INFO",
                                        )
                                        if (!ok) {
                                            vm.updateDiagnosticLine("TTS: probe_failed")
                                        }
                                        diagRefreshNonce++
                                    },
                                    onRescanTtsVoices = {
                                        voiceController.rescanOrReinitTts()
                                        diagRefreshNonce++
                                    },
                                    onRefreshProbe = {
                                        diagRefreshNonce++
                                    },
                                )
                            },
                        )
                    }
                }
            }

            uiState.pendingAction?.let { pending ->
                if (!uiState.showPinDialog) {
                    RiskConfirmationDialog(
                        pending = pending,
                        onConfirm = { vm.approvePendingAction(context, speakIfEnabled) },
                        onCancel = vm::dismissPendingAction,
                        onUpdateDraft = vm::updatePendingDraftText,
                    )
                }
            }

            if (uiState.showPinDialog) {
                PinVerifyDialog(
                    errorText = uiState.pinError,
                    onSubmit = { pin -> vm.verifyPinAndExecute(context, pin, speakIfEnabled) },
                    onDismiss = vm::dismissPendingAction,
                )
            }

            if (uiState.showAccessibilityGuide) {
                AccessibilityGuideDialog(
                    isConnected = accessibilityConnected,
                    lastSummary = lastScreenSummary,
                    onOpenSettings = {
                        DeviceActionExecutor.openAccessibilitySettings(context)
                        vm.openAccessibilityGuide(false)
                    },
                    onReadAloud = {
                        speakIfEnabled(lastScreenSummary)
                        vm.openAccessibilityGuide(false)
                    },
                    onDismiss = { vm.openAccessibilityGuide(false) },
                )
            }
        }
    }
}

private fun tabIcon(tab: AppTab, selected: Boolean) = when (tab) {
    AppTab.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
    AppTab.HISTORY -> if (selected) Icons.Rounded.History else Icons.Outlined.History
    AppTab.TOOLS -> if (selected) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome
    AppTab.SECURITY -> if (selected) Icons.Rounded.Shield else Icons.Outlined.Shield
}
