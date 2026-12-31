package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallet
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AssistantMode
import com.example.data.AssistantReminder
import com.example.data.CommandLog
import com.example.data.ExpenseEntry
import com.example.data.SecurityAlert
import com.example.data.UserProfile
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import com.example.data.ShortcutRoutine
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.ManualAmber

@Composable
fun DashboardScreen(
    uiState: AssistantUiState,
    profile: UserProfile?,
    logs: List<CommandLog>,
    reminders: List<AssistantReminder>,
    expenses: List<ExpenseEntry>,
    alerts: List<SecurityAlert>,
    shortcuts: List<ShortcutRoutine> = emptyList(),
    onModeChange: (AssistantMode) -> Unit,
    onToggleTheme: () -> Unit,
    onMicToggle: () -> Unit,
    onLaunchVoiceDialog: () -> Unit = {},
    onSubmitCommand: (String) -> Unit,
    onDailyBriefing: () -> Unit,
    onUndoLast: () -> Unit,
    onToggleFocus: () -> Unit,
    onToggleDriving: () -> Unit,
    onOpenVision: () -> Unit,
    onOpenSos: () -> Unit,
    onOpenBatteryCheck: () -> Unit,
    onDismissTutorial: () -> Unit = {},
    onTogglePauseFocusTimer: () -> Unit = {},
    onStopFocusTimer: () -> Unit = {},
    onUndoSpecificRecord: (String) -> Unit = {},
    onDismissSmartSuggestions: () -> Unit = {},
    onDismissClipboardAnalysis: () -> Unit = {},
    onSaveClipboardAsNote: (String) -> Unit = {},
    onToggleHideVoiceUi: (Boolean) -> Unit = {},
    onCancelProcessing: () -> Unit = {},
    onOpenHistory: (com.example.core.HistoryFolderFilter) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val mode = AssistantMode.fromRaw(profile?.assistantMode)
    val darkTheme = profile?.darkTheme ?: uiState.localDarkTheme
    var commandText by remember { mutableStateOf("") }

    val openRemindersCount = remember(reminders) { reminders.count { !it.completed } }
    val monthSpend = remember(expenses) {
        com.example.core.InsightsEngine.build(expenses, emptyList(), emptyList()).currentMonthExpense
    }
    val unresolvedAlerts = remember(alerts) { alerts.count { !it.resolved } }
    val securityScore = remember(unresolvedAlerts) { (100 - unresolvedAlerts * 15).coerceIn(40, 100) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val batteryPct = remember { com.example.core.DeviceActionExecutor.readBatteryTelemetry(context).percent }
    val lowBatteryMode = batteryPct in 1..15
    val elderlyMode = profile?.elderlyModeEnabled == true
    val drivingMode = profile?.drivingModeEnabled == true
    val orbSize = if (elderlyMode) 160.dp else 132.dp

    val pulseTransition = rememberInfiniteTransition(label = "orb_pulse")
    val orbScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (uiState.isListening || uiState.isProcessing) 1.09f else 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (uiState.isListening) 650 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb_scale",
    )

    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isExpandedWidth = maxWidth >= 840.dp
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = if (isExpandedWidth) 960.dp else 720.dp)
                    .fillMaxSize()
                    .testTag("dashboard_lazy_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
            // Top executive header with Auto/Manual pill & theme switch
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Shuvo AI",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "হ্যালো, ${profile?.displayName ?: "বন্ধু"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (mode == AssistantMode.AUTO) {
                        val hideOn = profile?.hideVoiceUiEnabled == true
                        IconButton(
                            onClick = { onToggleHideVoiceUi(!hideOn) },
                            modifier = Modifier.testTag("dashboard_hide_voice_ui_toggle"),
                        ) {
                            Icon(
                                if (hideOn) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = if (hideOn) "Show voice UI" else "Hide voice UI (Auto stays ON)",
                                tint = if (hideOn) AutoEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier.testTag("theme_toggle_button"),
                    ) {
                        Icon(
                            if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle theme",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Auto / Manual Mode Control Card
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (mode == AssistantMode.AUTO) AutoEmerald.copy(alpha = 0.45f)
                            else ManualAmber.copy(alpha = 0.5f),
                            RoundedCornerShape(22.dp),
                        ),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (mode == AssistantMode.AUTO) "অটো মোড সক্রিয়" else "ম্যানুয়াল মোড সক্রিয়",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (mode == AssistantMode.AUTO) AutoEmerald else ManualAmber,
                                )
                                Text(
                                    if (mode == AssistantMode.AUTO) "নিরাপদ কাজ স্বয়ংক্রিয়ভাবে হবে (টাকা/ডিলিটে অনুমতি চাইবে)"
                                    else "প্রতিটি কাজ চালানোর আগে আপনার অনুমোদন চাইবে",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            AutoManualModePill(mode = mode, onModeSelected = onModeChange)
                        }
                    }
                }
            }

            // Hero Glowing Voice Orb Card (strictly respects Hide Mode without disabling Auto Mode)
            item {
                val hideOrbUi = mode == AssistantMode.AUTO && profile?.hideVoiceUiEnabled == true
                if (hideOrbUi) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, AutoEmerald.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                            .testTag("hidden_voice_ui_strip"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Auto Mode চালু • UI লুকানো (Hide ON)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AutoEmerald,
                                )
                                Text(
                                    "অন্য অ্যাপ থেকে চালু করতে Quick Tile / Widget ব্যবহার করুন (ব্যাকগ্রাউন্ডে গোপন মাইক নেই)।",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = { onToggleHideVoiceUi(false) },
                                modifier = Modifier.testTag("show_hidden_voice_ui_button"),
                            ) {
                                Text("দেখান")
                            }
                        }
                    }
                } else {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(28.dp)),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
                                        MaterialTheme.colorScheme.surface,
                                    )
                                )
                            )
                            .padding(18.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(
                                    text = "ওয়েক ওয়ার্ড: “${profile?.wakeWord ?: "হে শুভ"}”",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                )
                            }
                            Spacer(Modifier.height(14.dp))

                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(orbSize)
                                    .scale(if (lowBatteryMode) 1f else orbScale + if (uiState.isListening) uiState.voiceRmsLevel * 0.14f else 0f)
                                    .clip(CircleShape)
                                    .border(
                                        width = 2.dp,
                                        color = if (uiState.isListening) AutoEmerald else ElectricTeal.copy(alpha = 0.65f),
                                        shape = CircleShape,
                                    )
                                    .clickable { onMicToggle() }
                                    .testTag("voice_orb_button"),
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_assistant_orb_1798031773669),
                                    contentDescription = "Tap to speak to Shuvo AI",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xAA0A0F1A)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (uiState.isProcessing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(24.dp),
                                            color = LuminousCyan,
                                            strokeWidth = 2.5.dp,
                                        )
                                    } else {
                                        Icon(
                                            if (uiState.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                            contentDescription = "Speak",
                                            tint = if (uiState.isListening) AutoEmerald else Color.White,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = when {
                                    uiState.voicePhase == com.example.core.VoicePhase.LISTENING || uiState.isListening -> "শুনছি... বাংলা বা ইংরেজিতে বলুন"
                                    uiState.voicePhase == com.example.core.VoicePhase.RECOGNIZING -> "কথা শনাক্ত করছি..."
                                    uiState.voicePhase == com.example.core.VoicePhase.EXECUTING -> "কাজটি সম্পন্ন করছি..."
                                    uiState.voicePhase == com.example.core.VoicePhase.PROCESSING || uiState.isProcessing -> "কমান্ড বিশ্লেষণ করছি..."
                                    uiState.voicePhase == com.example.core.VoicePhase.SPEAKING || uiState.isSpeaking -> "উত্তর বলছি... (থামাতে অরবে ট্যাপ করুন)"
                                    else -> "কথা বলতে অরবে ট্যাপ করুন বা নিচে লিখুন"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("voice_phase_label"),
                            )

                            // #12 Live Audio Waveform (calm & battery-aware)
                            AnimatedVisibility(visible = uiState.isListening) {
                                LiveAudioWaveformBar(
                                    rmsLevel = uiState.voiceRmsLevel,
                                    isListening = uiState.isListening,
                                    reduceAnimations = lowBatteryMode,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }

                            // Live Voice Transcript Pill (fixes invisible STT feedback)
                            AnimatedVisibility(visible = uiState.liveTranscript.isNotBlank() && (uiState.isListening || uiState.isProcessing)) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .fillMaxWidth()
                                        .testTag("live_transcript_box"),
                                ) {
                                    Text(
                                        text = "“${uiState.liveTranscript}”",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }

                            // Cancel button while processing so the user can never feel trapped in AI Analysis
                            AnimatedVisibility(visible = uiState.isProcessing) {
                                TextButton(
                                    onClick = onCancelProcessing,
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .testTag("cancel_processing_button"),
                                ) {
                                    Icon(
                                        Icons.Rounded.Stop,
                                        contentDescription = "Cancel processing",
                                        tint = DangerRose,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("বাতিল করুন", color = DangerRose)
                                }
                            }

                            // Actionable Voice Error Banner with System Dialog Fallback
                            AnimatedVisibility(visible = !uiState.voiceErrorBanner.isNullOrBlank()) {
                                Surface(
                                    color = ManualAmber.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .fillMaxWidth()
                                        .testTag("voice_error_banner"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = uiState.voiceErrorBanner.orEmpty(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ManualAmber,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = onLaunchVoiceDialog, modifier = Modifier.testTag("voice_dialog_fallback_button")) {
                                            Text("ভয়েস ডায়ালগ")
                                        }
                                    }
                                }
                            }

                            // Compact on-device diagnostic code for physical-device STT/AI troubleshooting (no ADB needed)
                            AnimatedVisibility(visible = uiState.lastDiagnosticLine.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .testTag("voice_diagnostic_line"),
                                ) {
                                    Text(
                                        text = uiState.lastDiagnosticLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            PipelineStepBar(stage = uiState.pipelineStage)

                            // Command text input bar
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = commandText,
                                    onValueChange = { commandText = it },
                                    placeholder = { Text("উদা: কাল সকাল ৯টায় ওষুধ মনে করিয়ে দাও") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(
                                        onSend = {
                                            val q = commandText.trim()
                                            if (q.isNotBlank()) {
                                                onSubmitCommand(q)
                                                commandText = ""
                                            }
                                        }
                                    ),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("command_input"),
                                )
                                FilledTonalIconButton(
                                    onClick = {
                                        val q = commandText.trim()
                                        if (q.isNotBlank()) {
                                            onSubmitCommand(q)
                                            commandText = ""
                                        }
                                    },
                                    modifier = Modifier
                                        .size(52.dp)
                                        .testTag("command_send_button"),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send command")
                                }
                            }
                        }
                    }
                }
                }
            }

            // #24 High-contrast Driving Mode safe panel (shown only when enabled)
            if (drivingMode) {
                item {
                    DrivingModePanel(
                        isListening = uiState.isListening,
                        onMicToggle = onMicToggle,
                        onTriggerSos = onOpenSos,
                        onExitDriving = onToggleDriving,
                    )
                }
            }

            // #29 Active Focus Timer banner (shown only while running/paused)
            if (uiState.focusTimerRemainingSeconds > 0) {
                item {
                    FocusTimerBanner(
                        remainingSeconds = uiState.focusTimerRemainingSeconds,
                        totalSeconds = uiState.focusTimerTotalSeconds,
                        isRunning = uiState.focusTimerRunning,
                        onTogglePause = onTogglePauseFocusTimer,
                        onStop = onStopFocusTimer,
                    )
                }
            }

            // #13 Dismissible first-run Bangla Voice Tutorial
            if (profile?.tutorialCompleted == false && logs.isEmpty()) {
                item {
                    BanglaVoiceTutorialCard(
                        onTrySample = onSubmitCommand,
                        onDismiss = onDismissTutorial,
                    )
                }
            }

            // #21 Smart Failure Suggestions (shown only after ambiguous/failed command)
            if (uiState.smartSuggestions.isNotEmpty()) {
                item {
                    SmartSuggestionsRow(
                        suggestions = uiState.smartSuggestions,
                        onPick = { s -> onDismissSmartSuggestions(); onSubmitCommand(s) },
                        onDismiss = onDismissSmartSuggestions,
                    )
                }
            }

            // #22 Clipboard Safe Inspector Preview Card
            uiState.clipboardAnalysis?.let { clip ->
                item {
                    ClipboardAnalysisCard(
                        analysis = clip,
                        onDismiss = onDismissClipboardAnalysis,
                        onSaveAsNote = { txt -> onSaveClipboardAsNote(txt); onDismissClipboardAnalysis() },
                    )
                }
            }

            // #11 Undo History (compact list when reversible actions exist)
            if (uiState.undoHistory.isNotEmpty()) {
                item {
                    UndoHistoryListCard(
                        records = uiState.undoHistory,
                        onUndoRecord = onUndoSpecificRecord,
                    )
                }
            }

            // Live AI Response Card
            item {
                AnimatedVisibility(visible = uiState.latestReply.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(20.dp)),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (uiState.isProcessing) "Shuvo AI উত্তর আসছে..." else "Shuvo AI উত্তর",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                uiState.lastLatencySnapshot?.let { snap ->
                                    if (!uiState.isProcessing) {
                                        Text(
                                            snap.shortBadgeBn(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.testTag("latency_badge"),
                                        )
                                    }
                                }
                            }
                            Text(uiState.latestReply, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            if (uiState.latestSteps.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(uiState.latestSteps) { step ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                            shape = RoundedCornerShape(50),
                                        ) {
                                            Text(step, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                        }
                                    }
                                }
                            }
                            if (uiState.latestFollowUp.isNotBlank()) {
                                Text("পরবর্তী পরামর্শ: ${uiState.latestFollowUp}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
            }

            // Idea #4: Live Multi-Step Execution Progress Timeline
            item {
                AnimatedVisibility(visible = uiState.multiStepProgress.isNotEmpty()) {
                    LiveMultiStepTimelineCard(steps = uiState.multiStepProgress)
                }
            }

            // Fast KPI Grid
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiCard(
                        label = "মোট কমান্ড",
                        value = "${logs.size}",
                        icon = Icons.Rounded.CheckCircle,
                        accent = ElectricTeal,
                        modifier = Modifier.weight(1f),
                    )
                    KpiCard(
                        label = "বাকি রিমাইন্ডার",
                        value = "$openRemindersCount",
                        icon = Icons.Rounded.NotificationsActive,
                        accent = LuminousCyan,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiCard(
                        label = "খরচ (BDT)",
                        value = "%.0f".format(monthSpend),
                        icon = Icons.Rounded.Wallet,
                        accent = ManualAmber,
                        modifier = Modifier.weight(1f),
                    )
                    KpiCard(
                        label = "সিকিউরিটি স্কোর",
                        value = "$securityScore%",
                        icon = Icons.Rounded.Shield,
                        accent = if (securityScore >= 80) AutoEmerald else DangerRose,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Quick Actions Carousel
            item {
                Text("দ্রুত কাজ", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        QuickActionChip("দৈনিক ব্রিফিং", Icons.Rounded.Summarize, ElectricTeal, onDailyBriefing)
                    }
                    item {
                        QuickActionChip(
                            if (profile?.focusModeEnabled == true) "ফোকাস বন্ধ" else "ফোকাস মোড",
                            Icons.Rounded.DoNotDisturbOn,
                            LuminousCyan,
                            onToggleFocus,
                        )
                    }
                    item {
                        QuickActionChip(
                            if (profile?.drivingModeEnabled == true) "ড্রাইভিং বন্ধ" else "ড্রাইভিং মোড",
                            Icons.Rounded.DirectionsCar,
                            AutoEmerald,
                            onToggleDriving,
                        )
                    }
                    item {
                        QuickActionChip("বিল/OCR স্ক্যান", Icons.Rounded.DocumentScanner, ManualAmber, onOpenVision)
                    }
                    item {
                        QuickActionChip("ব্যাটারি চেক", Icons.Rounded.BatteryChargingFull, AutoEmerald, onOpenBatteryCheck)
                    }
                    item {
                        QuickActionChip("জরুরি SOS", Icons.Rounded.Warning, DangerRose, onOpenSos)
                    }
                    item {
                        QuickActionChip("Undo", Icons.AutoMirrored.Rounded.Undo, LuminousCyan, onUndoLast)
                    }
                }
            }

            // Clean separated History & Notifications folder entry (keeps Home clutter-free!)
            item {
                val voiceCount = remember(logs) { logs.count { it.inputSource.equals("VOICE", ignoreCase = true) } }
                val typedCount = remember(logs) { logs.count { !it.inputSource.equals("VOICE", ignoreCase = true) } }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                        .testTag("home_history_folder_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("হিস্ট্রি ও নোটিফিকেশন", style = MaterialTheme.typography.titleMedium)
                            }
                            TextButton(
                                onClick = { onOpenHistory(com.example.core.HistoryFolderFilter.ALL) },
                                modifier = Modifier.testTag("open_history_tab_button"),
                            ) {
                                Text("সব দেখুন")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                onClick = { onOpenHistory(com.example.core.HistoryFolderFilter.VOICE) },
                                shape = RoundedCornerShape(14.dp),
                                color = ElectricTeal.copy(alpha = 0.14f),
                                modifier = Modifier.weight(1f).testTag("home_folder_voice"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Icon(Icons.Rounded.Mic, contentDescription = "ভয়েস হিস্ট্রি", tint = ElectricTeal, modifier = Modifier.size(18.dp))
                                    Text("$voiceCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("ভয়েস", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Surface(
                                onClick = { onOpenHistory(com.example.core.HistoryFolderFilter.TYPED) },
                                shape = RoundedCornerShape(14.dp),
                                color = LuminousCyan.copy(alpha = 0.14f),
                                modifier = Modifier.weight(1f).testTag("home_folder_typed"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Icon(Icons.Rounded.Keyboard, contentDescription = "টাইপ হিস্ট্রি", tint = LuminousCyan, modifier = Modifier.size(18.dp))
                                    Text("$typedCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("টাইপ", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Surface(
                                onClick = { onOpenHistory(com.example.core.HistoryFolderFilter.NOTIFICATIONS) },
                                shape = RoundedCornerShape(14.dp),
                                color = ManualAmber.copy(alpha = 0.14f),
                                modifier = Modifier.weight(1f).testTag("home_folder_alerts"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Icon(Icons.Rounded.Notifications, contentDescription = "পুরোনো নোটিফিকেশন", tint = ManualAmber, modifier = Modifier.size(18.dp))
                                    Text("${alerts.size}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("সতর্কতা", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (logs.isEmpty()) {
                            Text(
                                "ভয়েস বা টাইপ করলে তারিখ ও সময়সহ এখানে আলাদা ফোল্ডারে জমা হবে।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
    }
}

@Composable
private fun CommandHistoryRow(log: CommandLog) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = log.rawCommand,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                RiskBadge(log.riskLevel)
            }
            Text(
                text = log.aiSummary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${log.executionMode} • ${log.status}",
                    style = MaterialTheme.typography.labelSmall,
                    color = when (log.status.uppercase()) {
                        "FAILED" -> DangerRose
                        "AWAITING_CONFIRM" -> ManualAmber
                        else -> MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
    }
}
