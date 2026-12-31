package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.AppPermissionAuditItem
import com.example.core.AssistantMode
import com.example.core.DeviceActionExecutor
import com.example.core.VoiceModePolicy
import com.example.core.VoiceTimingConfig
import com.example.data.SecurityAlert
import com.example.data.UserProfile
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ManualAmber
import kotlin.math.roundToLong

@Composable
fun SecurityCenterScreen(
    uiState: AssistantUiState,
    profile: UserProfile?,
    alerts: List<SecurityAlert>,
    hasPinConfigured: Boolean,
    onModeChange: (AssistantMode) -> Unit,
    onSetLanguageMode: (String) -> Unit,
    onToggleVoiceReplies: () -> Unit,
    onToggleContinuousListening: () -> Unit = {},
    onSavePin: (String) -> Unit,
    onSaveSosContact: (String, String) -> Unit,
    onTriggerSos: () -> Unit,
    onCheckScam: (String) -> Unit,
    onResolveAlert: (SecurityAlert) -> Unit,
    onOpenAccessibilityGuide: () -> Unit,
    onResetLocalData: () -> Unit,
    onSelectTone: (String) -> Unit = {},
    onChangeSpeechRate: (Float) -> Unit = {},
    onPreviewVoice: (String) -> Unit = {},
    onToggleNightGuard: (Boolean) -> Unit = {},
    onChangeNightGuardWindow: (Int, Int) -> Unit = { _, _ -> },
    onApplyFocusNow: () -> Unit = {},
    onToggleShakeSos: (Boolean) -> Unit = {},
    onExportBackup: (String) -> Unit = {},
    onImportBackup: (String, String) -> Unit = { _, _ -> },
    onRefreshInstalledApps: () -> Unit = {},
    onLaunchInstalledApp: (com.example.core.InstalledAppEntry) -> Unit = {},
    appAliases: List<com.example.data.CustomAppAlias> = emptyList(),
    emergencyCard: com.example.data.EmergencyCard = com.example.data.EmergencyCard(),
    privacyTelemetry: com.example.data.PrivacyTelemetry = com.example.data.PrivacyTelemetry(),
    onSaveAppAlias: (String, String, String) -> Unit = { _, _, _ -> },
    onDeleteAppAlias: (String) -> Unit = {},
    onSaveEmergencyCard: (com.example.data.EmergencyCard) -> Unit = {},
    onSetElderlyMode: (Boolean) -> Unit = {},
    onSetResponseLength: (String) -> Unit = {},
    onSetOfflineVoice: (Boolean) -> Unit = {},
    onSetBudgetLimit: (String) -> Unit = {},
    onReplayTutorial: () -> Unit = {},
    onClearHistoryOnly: () -> Unit = {},
    onToggleHideVoiceUi: (Boolean) -> Unit = {},
    onChangePostSpeechPatienceMs: (Long) -> Unit = {},
    onChangeSpeechContinuationMs: (Long) -> Unit = {},
    onChangeVoicePitch: (Float) -> Unit = {},
    onCancelVoiceSession: () -> Unit = {},
    onRetryLastCommand: () -> Unit = {},
    handsFreeStandbyRunning: Boolean = false,
    handsFreeStatusLabelBn: String = "",
    onToggleHandsFreeStandby: (Boolean) -> Unit = {},
    diagnosticsCardContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mode = AssistantMode.fromRaw(profile?.assistantMode)
    val battery = remember { DeviceActionExecutor.readBatteryTelemetry(context) }

    var newPin by remember { mutableStateOf("") }
    var sosName by remember(profile?.sosContactName) { mutableStateOf(profile?.sosContactName.orEmpty()) }
    var sosPhone by remember(profile?.sosContactPhone) { mutableStateOf(profile?.sosContactPhone.orEmpty()) }
    var scamText by remember { mutableStateOf("") }
    var auditResults by remember { mutableStateOf<List<AppPermissionAuditItem>>(emptyList()) }
    var auditRan by remember { mutableStateOf(false) }
    var showAdvancedSettings by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .testTag("security_center_lazy_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text("নিরাপত্তা ও প্রাইভেসি সেন্টার", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "লোকাল প্রাইভেট মোড — আপনার সব তথ্য শুধু এই ফোনেই সুরক্ষিতভাবে সংরক্ষিত।",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AutoEmerald,
                )
            }

            // Multi-User Isolation & Mode Policy Card
            item {
                SecuritySectionCard("অটো / ম্যানুয়াল সেফটি ও ভাষা নীতি", Icons.Rounded.Shield) {
                    AutoManualModePill(mode = mode, onModeSelected = onModeChange)
                    Text(
                        if (mode == AssistantMode.AUTO)
                            "অটো মোড: সাধারণ ও মাঝারি কাজ স্বয়ংক্রিয়ভাবে হবে, তবে টাকা/ডিলিট/SOS সবসময় PIN ও অনুমতি চাইবে।"
                        else
                            "ম্যানুয়াল মোড: প্রতিটি কাজ চালানোর আগে আপনি নিজে যাচাই ও অনুমোদন করবেন।",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("BN_EN" to "বাংলা+EN", "BN" to "বাংলা", "EN" to "English").forEach { (code, label) ->
                            FilterChip(
                                selected = (profile?.languageMode ?: "BN_EN") == code,
                                onClick = { onSetLanguageMode(code) },
                                label = { Text(label) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("ভয়েস উত্তর (TTS) শোনাবে", style = MaterialTheme.typography.bodyLarge)
                        Switch(
                            checked = profile?.voiceRepliesEnabled != false,
                            onCheckedChange = { onToggleVoiceReplies() },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("উত্তর শেষে আবার শুনবে (শুধু অ্যাপ খোলা অবস্থায়)", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "ব্যাকগ্রাউন্ডে বা অন্য অ্যাপ খোলার পর কখনো মাইক চালু করবে না।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = profile?.continuousListeningEnabled == true,
                            onCheckedChange = { onToggleContinuousListening() },
                            modifier = Modifier.testTag("continuous_listening_switch"),
                        )
                    }
                }
            }

            // Live Auto Mode Readiness Checklist (one-time legitimate Android setup, zero bypass)
            item {
                val hasMicPerm = androidx.core.content.ContextCompat.checkSelfPermission(
                    context, android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val hasNotifPerm = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context, android.Manifest.permission.POST_NOTIFICATIONS
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val ignoringBattery = runCatching {
                    val pm = context.getSystemService(android.os.PowerManager::class.java)
                    pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                }.getOrDefault(false)
                val accessibilityOn = com.example.accessibility.ShuvoAccessibilityService.isConnected.value
                val firebaseReady = com.example.core.FirebaseConfigStatus.isFirebaseConfigured(context)

                SecuritySectionCard("অটো মোড রেডিনেস চেকলিস্ট", Icons.Rounded.CheckCircle) {
                    ReadinessStatusRow("মাইক্রোফোন অনুমতি (RECORD_AUDIO)", hasMicPerm)
                    ReadinessStatusRow("নোটিফিকেশন অনুমতি (Android 13+)", hasNotifPerm)
                    ReadinessStatusRow("ব্যাটারি অপটিমাইজেশন মুক্ত", ignoringBattery)
                    ReadinessStatusRow("Hands-Free Standby সার্ভিস", handsFreeStandbyRunning)
                    ReadinessStatusRow("Accessibility সার্ভিস (অন্য অ্যাপ নিয়ন্ত্রণ)", accessibilityOn)
                    ReadinessStatusRow("Firebase Cloud AI কনফিগারেশন", firebaseReady)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { DeviceActionExecutor.openBatterySaverSettings(context) },
                            modifier = Modifier.weight(1f),
                        ) { Text("Battery সেটিংস") }
                        OutlinedButton(
                            onClick = onOpenAccessibilityGuide,
                            modifier = Modifier.weight(1f),
                        ) { Text("Accessibility") }
                    }
                }
            }

            if (diagnosticsCardContent != null) {
                item {
                    diagnosticsCardContent()
                }
            }

            // Dedicated Voice Control Settings Card (Hide separation, >=4.0s patience, female pitch band, state machine, Cancel/Retry)
            item {
                val hideVoiceUi = profile?.hideVoiceUiEnabled == true
                val patienceMs = (profile?.postSpeechPatienceMs ?: VoiceTimingConfig.DEFAULT_POST_SPEECH_PATIENCE_MS)
                    .coerceIn(VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS, VoiceTimingConfig.MAX_ALLOWED_POST_SPEECH_PATIENCE_MS)
                val continuationMs = (profile?.speechContinuationMs ?: VoiceTimingConfig.DEFAULT_POSSIBLY_COMPLETE_MS)
                    .coerceIn(VoiceTimingConfig.MIN_CONTINUATION_MS, VoiceTimingConfig.MAX_CONTINUATION_MS)
                val pitch = (profile?.voicePitch?.toFloat() ?: com.example.core.VoiceController.DEFAULT_FEMALE_PITCH)
                    .coerceIn(VoiceTimingConfig.MIN_FEMALE_PITCH, VoiceTimingConfig.MAX_FEMALE_PITCH)
                val autoRelisten = profile?.continuousListeningEnabled == true

                SecuritySectionCard("ভয়েস কন্ট্রোল ও ধৈর্য সেটিংস", Icons.Rounded.Mic) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            VoiceModePolicy.describeEffectiveStateBn(mode, hideVoiceUi, autoRelisten),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (mode == AssistantMode.AUTO) AutoEmerald else ManualAmber,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("voice_control_state_badge"),
                        ) {
                            Text(
                                text = uiState.voiceControlState.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    // Hide Voice UI Switch (strictly independent from Auto Mode)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hide Voice UI (অরব লুকিয়ে রাখুন)", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Hide = UI লুকানো, Auto Voice Control চালু থাকে (Auto Mode বন্ধ হয় না)।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = hideVoiceUi,
                            onCheckedChange = onToggleHideVoiceUi,
                            modifier = Modifier.testTag("hide_voice_ui_switch"),
                        )
                    }

                    // Hands-Free Standby Foreground Service Switch (policy-compliant visible ongoing notification)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hands-Free Standby (দৃশ্যমান নোটিফিকেশনসহ)", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "৬০ সেকেন্ডের STT সীমার বাইরেও ১০/২০/৩০+ মিনিট স্ট্যান্ডবাই রাখে (দৃশ্যমান নোটিফিকেশন ও Stop বাটনসহ)। Stage-1 অ্যাকুস্টিক VAD শব্দ ধরলে Stage-2 STT “Hey Shuvo” / “হে শুভ” যাচাই করে।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (handsFreeStatusLabelBn.isNotBlank()) {
                                Text(
                                    "অবস্থা: $handsFreeStatusLabelBn",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (handsFreeStandbyRunning) AutoEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("hands_free_standby_status"),
                                )
                            }
                        }
                        Switch(
                            checked = handsFreeStandbyRunning,
                            onCheckedChange = onToggleHandsFreeStandby,
                            enabled = mode == AssistantMode.AUTO || handsFreeStandbyRunning,
                            modifier = Modifier.testTag("hands_free_standby_switch"),
                        )
                    }

                    // Post-speech patience slider (4.0s - 10.0s, minimum 4.0s enforced)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "কথা শেষের পর ধৈর্য (Post-speech patience): %.1f সেকেন্ড (ন্যূনতম ৪.০ সে.)".format(patienceMs / 1000.0),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Slider(
                            value = (patienceMs / 1000f),
                            onValueChange = { sec ->
                                val roundedMs = (sec * 2f).roundToLong() * 500L
                                onChangePostSpeechPatienceMs(
                                    roundedMs.coerceIn(
                                        VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS,
                                        VoiceTimingConfig.MAX_ALLOWED_POST_SPEECH_PATIENCE_MS,
                                    )
                                )
                            },
                            valueRange = 4.0f..10.0f,
                            steps = 11,
                            modifier = Modifier.testTag("post_speech_patience_slider"),
                        )
                    }

                    // Speech continuation patience slider (1.5s - 5.0s)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "কথার মাঝের বিরতি (Continuation timeout): %.1f সেকেন্ড".format(continuationMs / 1000.0),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Slider(
                            value = (continuationMs / 1000f),
                            onValueChange = { sec ->
                                val roundedMs = (sec * 2f).roundToLong() * 500L
                                onChangeSpeechContinuationMs(
                                    roundedMs.coerceIn(
                                        VoiceTimingConfig.MIN_CONTINUATION_MS,
                                        VoiceTimingConfig.MAX_CONTINUATION_MS,
                                    )
                                )
                            },
                            valueRange = (VoiceTimingConfig.MIN_CONTINUATION_MS / 1000f)..(VoiceTimingConfig.MAX_CONTINUATION_MS / 1000f),
                            steps = 6,
                            modifier = Modifier.testTag("speech_continuation_slider"),
                        )
                    }

                    // Female-locked Voice Pitch slider (0.98 - 1.15)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "নারী কণ্ঠের পিচ (Voice pitch): %.2f (নিরাপদ রেঞ্জ ০.৯৮–১.১৫)".format(pitch),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Slider(
                            value = pitch,
                            onValueChange = { v ->
                                onChangeVoicePitch(
                                    v.coerceIn(
                                        VoiceTimingConfig.MIN_FEMALE_PITCH,
                                        VoiceTimingConfig.MAX_FEMALE_PITCH,
                                    )
                                )
                            },
                            valueRange = VoiceTimingConfig.MIN_FEMALE_PITCH..VoiceTimingConfig.MAX_FEMALE_PITCH,
                            modifier = Modifier.testTag("voice_pitch_slider"),
                        )
                    }

                    // Cancel / Retry controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onCancelVoiceSession,
                            modifier = Modifier.weight(1f).testTag("voice_cancel_command_button"),
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("কমান্ড বাতিল")
                        }
                        Button(
                            onClick = onRetryLastCommand,
                            modifier = Modifier.weight(1f).testTag("voice_retry_command_button"),
                        ) {
                            Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("আবার চালান")
                        }
                    }

                    // Exact numeric timing summary
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("voice_timing_summary_box"),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                "নির্ভুল টাইমিং ও সীমা (Software-side Configured)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text("• শুরুতে অপেক্ষা (Initial wait): %.1f সেকেন্ড".format(VoiceTimingConfig.DEFAULT_PRE_SPEECH_PATIENCE_MS / 1000.0), style = MaterialTheme.typography.bodySmall)
                            Text("• সর্বোচ্চ শোনা (Max listening): %.1f সেকেন্ড".format(VoiceTimingConfig.DEFAULT_MAX_LISTENING_MS / 1000.0), style = MaterialTheme.typography.bodySmall)
                            Text("• বিরতি / Continuation: %.1f সেকেন্ড (ডিফল্ট ২.৫ সে.)".format(continuationMs / 1000.0), style = MaterialTheme.typography.bodySmall)
                            Text("• কথা শেষের ধৈর্য (Post-speech): %.1f সেকেন্ড (ন্যূনতম ৪.০ সে.)".format(patienceMs / 1000.0), style = MaterialTheme.typography.bodySmall)
                            Text("• সর্বোচ্চ কমান্ড দৈর্ঘ্য: ${VoiceTimingConfig.DEFAULT_MAX_COMMAND_CHARS} অক্ষর / ২০ ধাপ", style = MaterialTheme.typography.bodySmall)
                            Text("• TTS→STT গার্ড: ${VoiceTimingConfig.DEFAULT_SPEAKER_ECHO_GUARD_MS}ms ইকো গার্ড + ${VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS}ms ডিকে গার্ড", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    // Honest Android 14+ / Google Play disclosure
                    Text(
                        VoiceModePolicy.SYSTEM_WIDE_LIMITATION_BN,
                        style = MaterialTheme.typography.bodySmall,
                        color = ManualAmber,
                        modifier = Modifier.testTag("voice_system_limitation_note"),
                    )
                }
            }

            // Idea #8: Assistant Personality Tone, Single Female Voice Info & TTS Speech Rate Slider
            item {
                ToneAndSpeechRateCard(
                    profile = profile,
                    activeVoiceInfo = uiState.activeVoiceInfo,
                    onSelectTone = onSelectTone,
                    onChangeSpeechRate = onChangeSpeechRate,
                    onPreviewVoice = onPreviewVoice,
                )
            }

            // Security / Voice PIN Setup
            item {
                SecuritySectionCard("ভয়েস / সিকিউরিটি PIN", Icons.Rounded.Lock) {
                    Text(
                        if (hasPinConfigured) "PIN সক্রিয় আছে (PBKDF2-SHA256 হ্যাশ সংরক্ষিত)।"
                        else "এখনো PIN সেট করা হয়নি। সংবেদনশীল কাজের সুরক্ষার জন্য সেট করুন।",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (hasPinConfigured) AutoEmerald else ManualAmber,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newPin,
                            onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) newPin = it },
                            label = { Text("নতুন ৪-৮ সংখ্যার PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("setup_pin_input"),
                        )
                        Button(
                            onClick = { onSavePin(newPin); newPin = "" },
                            enabled = newPin.length in 4..8,
                            modifier = Modifier.testTag("setup_pin_save"),
                        ) {
                            Text("সেভ")
                        }
                    }
                }
            }

            // Scam & Phishing Detector
            item {
                SecuritySectionCard("স্ক্যাম ও সন্দেহজনক লিংক যাচাই", Icons.Rounded.Security) {
                    OutlinedTextField(
                        value = scamText,
                        onValueChange = { scamText = it },
                        label = { Text("মেসেজ বা লিংক পেস্ট করুন") },
                        modifier = Modifier.fillMaxWidth().testTag("scam_check_input"),
                    )
                    Button(
                        onClick = { onCheckScam(scamText) },
                        enabled = scamText.isNotBlank() && !uiState.scamLoading,
                        modifier = Modifier.testTag("scam_check_button"),
                    ) {
                        if (uiState.scamLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("ঝুঁকি পরীক্ষা করুন")
                    }
                    uiState.scamResult?.let { res ->
                        val color = when (res.severity) {
                            "HIGH" -> DangerRose
                            "MEDIUM" -> ManualAmber
                            else -> AutoEmerald
                        }
                        Surface(
                            color = color.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("ঝুঁকি স্কোর: ${res.riskScore}/100 (${res.severity})", fontWeight = FontWeight.Bold, color = color)
                                res.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                                if (uiState.scamAiExplanation.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(uiState.scamAiExplanation, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }

            // Emergency SOS & Family Alert
            item {
                SecuritySectionCard("জরুরি SOS ও পরিবার সতর্কতা", Icons.Rounded.Warning) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = sosName, onValueChange = { sosName = it }, label = { Text("বিশ্বস্ত নাম") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = sosPhone, onValueChange = { sosPhone = it }, label = { Text("ফোন নম্বর") }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onSaveSosContact(sosName, sosPhone) },
                            modifier = Modifier.weight(1f),
                        ) { Text("নম্বর সেভ") }
                        Button(
                            onClick = onTriggerSos,
                            colors = ButtonDefaults.buttonColors(containerColor = DangerRose),
                            modifier = Modifier.weight(1f).testTag("sos_trigger_button"),
                        ) { Text("SOS পাঠান") }
                    }
                }
            }

            // Device Health & App Permission Audit
            item {
                SecuritySectionCard("ডিভাইস স্বাস্থ্য ও অ্যাপ পারমিশন অডিট", Icons.Rounded.PhonelinkLock) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = AutoEmerald)
                        Text(battery.recommendationBn, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { DeviceActionExecutor.openBatterySaverSettings(context) }, modifier = Modifier.weight(1f)) {
                            Text("Battery সেটিংস")
                        }
                        OutlinedButton(onClick = onOpenAccessibilityGuide, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("স্ক্রিন রিডার")
                        }
                    }
                    Button(
                        onClick = {
                            auditResults = DeviceActionExecutor.auditInstalledAppPermissions(context)
                            auditRan = true
                        },
                        modifier = Modifier.testTag("permission_audit_button"),
                    ) {
                        Text("ইনস্টল করা অ্যাপের পারমিশন স্ক্যান করুন")
                    }
                    if (auditRan && auditResults.isEmpty()) {
                        Text("সংবেদনশীল পারমিশনসহ কোনো বাহ্যিক লঞ্চার অ্যাপ পাওয়া যায়নি।", style = MaterialTheme.typography.bodyMedium, color = AutoEmerald)
                    }
                }
            }

            items(auditResults.take(10), key = { it.packageName }) { item ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.appName, style = MaterialTheme.typography.titleMedium)
                            Text(item.sensitivePermissions.joinToString(", "), style = MaterialTheme.typography.labelMedium, color = ManualAmber)
                        }
                        OutlinedButton(onClick = { DeviceActionExecutor.openAppDetailsSettings(context, item.packageName) }) {
                            Text("পর্যালোচনা")
                        }
                    }
                }
            }

            // Recent Security Alerts
            if (alerts.isNotEmpty()) {
                item {
                    Text("নিরাপত্তা সতর্কতা লগ", style = MaterialTheme.typography.titleMedium)
                }
                items(alerts.take(10), key = { it.id }) { alert ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${alert.alertType} • ${alert.severity}", style = MaterialTheme.typography.labelLarge, color = if (alert.resolved) AutoEmerald else DangerRose)
                                Text(alert.summary, style = MaterialTheme.typography.bodyMedium)
                            }
                            OutlinedButton(onClick = { onResolveAlert(alert) }) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (alert.resolved) "সম্পন্ন" else "সমাধান")
                            }
                        }
                    }
                }
            }

            // Expandable Advanced Settings & Diagnostics (keeps default Production UI clean)
            item {
                OutlinedButton(
                    onClick = { showAdvancedSettings = !showAdvancedSettings },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("toggle_advanced_security_button"),
                ) {
                    Icon(
                        if (showAdvancedSettings) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (showAdvancedSettings) "অ্যাডভান্সড সেটিংস ও ডায়াগনস্টিক লুকান"
                        else "অ্যাডভান্সড সেটিংস, ব্যাকআপ ও অ্যাপ ডায়াগনস্টিক"
                    )
                }
            }

            item {
                AnimatedVisibility(visible = showAdvancedSettings) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        InstalledAppsDiagnosticCard(
                            installedApps = uiState.installedApps,
                            onRefresh = onRefreshInstalledApps,
                            onLaunchApp = onLaunchInstalledApp,
                        )
                        NightGuardCard(
                            profile = profile,
                            batteryPercent = battery.percent,
                            onToggleNightGuard = onToggleNightGuard,
                            onChangeWindow = onChangeNightGuardWindow,
                            onApplyFocusNow = onApplyFocusNow,
                        )
                        ShakeSosCard(
                            enabled = profile?.shakeSosEnabled == true,
                            onToggle = onToggleShakeSos,
                        )
                        EncryptedBackupCard(
                            exportedBundle = uiState.exportedBackupBundle,
                            onExport = onExportBackup,
                            onImport = onImportBackup,
                        )
                        PersonalizationPreferencesCard(
                            profile = profile,
                            talkBackActive = com.example.core.AdaptiveTtsPolicy.isTalkBackActive(context),
                            onSetElderlyMode = onSetElderlyMode,
                            onSetResponseLength = onSetResponseLength,
                            onSetOfflineVoice = onSetOfflineVoice,
                            onSetBudgetLimit = onSetBudgetLimit,
                            onReplayTutorial = onReplayTutorial,
                        )
                        CustomAppAliasesCard(
                            aliases = appAliases,
                            installedApps = uiState.installedApps,
                            onSave = onSaveAppAlias,
                            onDelete = onDeleteAppAlias,
                        )
                        OfflineEmergencyMedicalCard(
                            card = emergencyCard,
                            onSave = onSaveEmergencyCard,
                        )
                        PrivacyReportCard(
                            telemetry = privacyTelemetry,
                            onClearHistory = onClearHistoryOnly,
                        )
                    }
                }
            }

            // Local Private Storage Status
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("লোকাল প্রাইভেট মোড সক্রিয়", style = MaterialTheme.typography.titleMedium, color = AutoEmerald)
                            Text("লগইন ছাড়াই সব ডাটা শুধু আপনার ফোনেই সুরক্ষিত আছে।", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        var showResetConfirm by remember { mutableStateOf(false) }
                        OutlinedButton(onClick = { showResetConfirm = true }, modifier = Modifier.testTag("reset_local_data_button")) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("রিসেট")
                        }
                        if (showResetConfirm) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { showResetConfirm = false },
                                title = { Text("সব লোকাল ডাটা মুছে ফেলবেন?") },
                                text = { Text("এটি আপনার রিমাইন্ডার, খরচ, শর্টকাট, মেমোরি, মেডিকেল কার্ড ও PIN এই ফোন থেকে স্থায়ীভাবে মুছে দেবে। আগে চাইলে ব্যাকআপ তৈরি করে নিন।") },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            showResetConfirm = false
                                            onResetLocalData()
                                        },
                                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = DangerRose),
                                        modifier = Modifier.testTag("confirm_reset_local_data_button"),
                                    ) { Text("হ্যাঁ, মুছে ফেলুন") }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(onClick = { showResetConfirm = false }) { Text("বাতিল") }
                                },
                            )
                        }
                    }
                }
            }

            // Local vs Cloud / Quota Transparency Card (Honest, no fake Unlimited claims)
            item {
                SecuritySectionCard("লোকাল বনাম ক্লাউড ও সীমার স্বচ্ছ তথ্য", Icons.Rounded.Security) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.testTag("quota_transparency_card"),
                    ) {
                        Text(
                            "• অন-ডিভাইস লোকাল (ক্লাউড কোটা লাগে না): অ্যাপ লঞ্চ, নেভিগেশন, অ্যালার্ম/টাইমার, হিসাব/একক রূপান্তর, লোকাল স্টোর, PIN ও এনক্রিপ্টেড ব্যাকআপ, স্ক্যাম হিউরিস্টিক স্ক্যান।",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "• OS / ডিভাইস সার্ভিস নির্ভর: Speech-to-Text (STT) ও Text-to-Speech (TTS) ডিভাইসের ভয়েস প্যাক, নেটওয়ার্ক ও OS নীতির সীমায় চলে।",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "• ক্লাউড AI নির্ভর (ইন্টারনেট + API কোটা): জটিল প্রশ্নোত্তর, ছবি/OCR বিশ্লেষণ, অনুবাদ, ড্রাফট ও টিউটর — দৈনিক/মাসিক সীমা প্রজেক্টের API কোটার ওপর নির্ভরশীল (আনলিমিটেড নয়)।",
                            style = MaterialTheme.typography.bodySmall,
                            color = ManualAmber,
                        )
                        Text(
                            "• ব্যাকগ্রাউন্ড ও গোপনীয়তা সীমা: কোনো গোপন ব্যাকগ্রাউন্ড মাইক্রোফোন রেকর্ড, SMS মনিটরিং বা ইনবক্স পড়া চালু নেই। সংবেদনশীল OTP/PIN/Password লগে সংরক্ষণের আগে রেড্যাক্ট করা হয়।",
                            style = MaterialTheme.typography.bodySmall,
                            color = AutoEmerald,
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SecuritySectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            content()
        }
    }
}

@Composable
private fun ReadinessStatusRow(
    label: String,
    ready: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Surface(
            color = (if (ready) AutoEmerald else ManualAmber).copy(alpha = 0.16f),
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = if (ready) "প্রস্তুত" else "বাকি",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (ready) AutoEmerald else ManualAmber,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
