package com.example.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.DeviceActionExecutor
import com.example.core.NightGuardManager
import com.example.data.UserProfile
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.ManualAmber
import kotlin.math.roundToInt

/**
 * Idea #8: Assistant personality/tone selector and TTS speech rate slider.
 */
@Composable
fun ToneAndSpeechRateCard(
    profile: UserProfile?,
    activeVoiceInfo: com.example.core.ActiveVoiceInfo? = null,
    onSelectTone: (String) -> Unit,
    onChangeSpeechRate: (Float) -> Unit,
    onPreviewVoice: (String) -> Unit,
) {
    val context = LocalContext.current
    val currentTone = profile?.replyTone ?: "FRIENDLY"
    val rate = (profile?.speechRate ?: com.example.core.VoiceController.DEFAULT_FEMALE_RATE.toDouble())
        .toFloat().coerceIn(0.7f, 1.4f)

    PowerSecurityCard("একক নারী কণ্ঠ, ধরন ও স্পিড", Icons.Rounded.RecordVoiceOver) {
        activeVoiceInfo?.let { info ->
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("active_voice_info_card"),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (info.isFemaleMatched) "ভয়েস পারসোনা: নারী কণ্ঠ (${info.localeTag})" else "ভয়েস স্ট্যাটাস: ${info.localeTag}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (info.isFemaleMatched) AutoEmerald else ManualAmber,
                    )
                    Text(
                        text = info.noteBn,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "FRIENDLY" to "বন্ধুত্বপূর্ণ",
                "PROFESSIONAL" to "পেশাদার",
                "CONCISE" to "সংক্ষিপ্ত",
            ).forEach { (code, label) ->
                FilterChip(
                    selected = currentTone == code,
                    onClick = { onSelectTone(code) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("tone_chip_${code.lowercase()}"),
                )
            }
        }
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("ভয়েস স্পিড", style = MaterialTheme.typography.bodyMedium)
                Text("${"%.1f".format(rate)}x", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = rate,
                onValueChange = onChangeSpeechRate,
                valueRange = 0.7f..1.4f,
                steps = 6,
                modifier = Modifier.testTag("speech_rate_slider"),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val sample = when (currentTone) {
                        "PROFESSIONAL" -> "আমি শুভ এআই। আপনার নির্দেশ পালনের জন্য প্রস্তুত আছি।"
                        "CONCISE" -> "শুভ প্রস্তুত। বলুন।"
                        else -> "হ্যালো! আমি শুভ, আজ আপনাকে কীভাবে সাহায্য করতে পারি?"
                    }
                    onPreviewVoice(sample)
                },
                modifier = Modifier.weight(1f).testTag("preview_voice_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("ভয়েস টেস্ট")
            }
            OutlinedButton(
                onClick = { DeviceActionExecutor.openTtsSettings(context) },
                modifier = Modifier.weight(1f).testTag("open_tts_settings_button"),
            ) {
                Text("ভয়েস প্যাক / TTS")
            }
        }
    }
}

/**
 * Idea #7: Night Guard & Battery Optimization Schedule Card.
 */
@Composable
fun NightGuardCard(
    profile: UserProfile?,
    batteryPercent: Int,
    onToggleNightGuard: (Boolean) -> Unit,
    onChangeWindow: (Int, Int) -> Unit,
    onApplyFocusNow: () -> Unit,
) {
    val context = LocalContext.current
    val enabled = profile?.nightGuardEnabled == true
    val startHour = profile?.nightGuardStartHour ?: 23
    val endHour = profile?.nightGuardEndHour ?: 6
    val threshold = (profile?.batterySaverThreshold ?: 20L).toInt()
    val status = remember(enabled, startHour, endHour, batteryPercent, threshold) {
        NightGuardManager.evaluate(enabled, startHour, endHour, batteryPercent, threshold)
    }

    PowerSecurityCard("নাইট গার্ড ও ব্যাটারি শিডিউল", Icons.Rounded.Bedtime) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("নাইট গার্ড সক্রিয়", style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = enabled,
                onCheckedChange = onToggleNightGuard,
                modifier = Modifier.testTag("night_guard_switch"),
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = startHour == 22 && endHour == 6,
                onClick = { onChangeWindow(22, 6) },
                label = { Text("22:00–06:00") },
            )
            FilterChip(
                selected = startHour == 23 && endHour == 6,
                onClick = { onChangeWindow(23, 6) },
                label = { Text("23:00–06:00") },
            )
            FilterChip(
                selected = startHour == 0 && endHour == 7,
                onClick = { onChangeWindow(0, 7) },
                label = { Text("00:00–07:00") },
            )
        }
        Text(
            status.statusLabelBn,
            style = MaterialTheme.typography.bodyMedium,
            color = if (status.shouldActivatePowerSave) ManualAmber else AutoEmerald,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onApplyFocusNow, modifier = Modifier.weight(1f)) {
                Text("ফোকাস চালু")
            }
            OutlinedButton(onClick = { DeviceActionExecutor.openBatterySaverSettings(context) }, modifier = Modifier.weight(1f)) {
                Text("ব্যাটারি সেভার")
            }
        }
    }
}

/**
 * Idea #5: Foreground Shake-to-SOS accelerometer toggle card.
 */
@Composable
fun ShakeSosCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    PowerSecurityCard("শেক-টু-SOS (জরুরি ঝাঁকুনি)", Icons.Rounded.Vibration) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("অ্যাপ খোলা অবস্থায় ফোন ঝাঁকালে SOS", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "নিরাপত্তার জন্য SMS সরাসরি পাঠায় না — লোকেশনসহ কম্পোজার খুলে দেয়।",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("shake_sos_switch"),
            )
        }
    }
}

/**
 * Idea #6: Encrypted JSON Local Backup Export / Import (AES-256-GCM + PBKDF2).
 */
@Composable
fun EncryptedBackupCard(
    exportedBundle: String,
    onExport: (String) -> Unit,
    onImport: (String, String) -> Unit,
) {
    val context = LocalContext.current
    var passphrase by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }

    PowerSecurityCard("এনক্রিপ্টেড লোকাল ব্যাকআপ ও রিস্টোর", Icons.Rounded.CloudUpload) {
        Text(
            "লগইন ছাড়াই পাসওয়ার্ড-সুরক্ষিত (AES-256) ব্যাকআপ তৈরি করে অন্য ফোনে রিস্টোর করুন।",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = passphrase,
            onValueChange = { passphrase = it },
            label = { Text("ব্যাকআপ পাসওয়ার্ড (কমপক্ষে ৪ অক্ষর)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_input"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onExport(passphrase) },
                enabled = passphrase.length >= 4,
                modifier = Modifier.weight(1f).testTag("backup_export_button"),
            ) {
                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("ব্যাকআপ তৈরি")
            }
            if (exportedBundle.isNotBlank()) {
                OutlinedButton(
                    onClick = { DeviceActionExecutor.shareText(context, exportedBundle, "Shuvo AI Encrypted Backup") },
                    modifier = Modifier.weight(1f).testTag("backup_share_button"),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("শেয়ার / কপি")
                }
            }
        }
        if (exportedBundle.isNotBlank()) {
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "তৈরি হয়েছে (${exportedBundle.length} অক্ষর): ${exportedBundle.take(44)}...",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(10.dp),
                    color = AutoEmerald,
                )
            }
        }
        OutlinedTextField(
            value = importText,
            onValueChange = { importText = it },
            label = { Text("রিস্টোর করতে ব্যাকআপ কোড পেস্ট করুন") },
            minLines = 2,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth().testTag("backup_import_input"),
        )
        OutlinedButton(
            onClick = { onImport(importText, passphrase); importText = "" },
            enabled = importText.isNotBlank() && passphrase.length >= 4,
            modifier = Modifier.testTag("backup_import_button"),
        ) {
            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("ব্যাকআপ রিস্টোর করুন")
        }
    }
}

@Composable
fun InstalledAppsDiagnosticCard(
    installedApps: List<com.example.core.InstalledAppEntry>,
    onRefresh: () -> Unit,
    onLaunchApp: (com.example.core.InstalledAppEntry) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val filtered = remember(installedApps, search) {
        if (search.isBlank()) installedApps.take(12)
        else installedApps.filter {
            it.label.contains(search, ignoreCase = true) || it.packageName.contains(search, ignoreCase = true)
        }.take(15)
    }

    PowerSecurityCard("ইনস্টল করা অ্যাপ ডায়াগনস্টিক (${installedApps.size})", Icons.Rounded.Share) {
        Text(
            "এই ফোনে Shuvo AI যে লঞ্চার অ্যাপগুলো দেখতে ও চালু করতে পারে তার আসল তালিকা। কোনো অ্যাপে ট্যাপ করে সরাসরি লঞ্চ টেস্ট করুন।",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("অ্যাপ খুঁজুন...") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("installed_apps_search"),
            )
            OutlinedButton(onClick = onRefresh, modifier = Modifier.testTag("refresh_installed_apps_button")) {
                Text("স্ক্যান")
            }
        }
        if (installedApps.isEmpty()) {
            Text(
                "তালিকা লোড করতে ‘স্ক্যান’ বাটনে ট্যাপ করুন।",
                style = MaterialTheme.typography.labelMedium,
                color = ManualAmber,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                filtered.forEach { app ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(onClick = { onLaunchApp(app) }) {
                                Text("খুলুন")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PowerSecurityCard(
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
