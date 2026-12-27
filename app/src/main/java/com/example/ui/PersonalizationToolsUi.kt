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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.core.InstalledAppEntry
import com.example.core.ResponseLengthMode
import com.example.core.TravelPackingEngine
import com.example.data.CustomAppAlias
import com.example.data.EmergencyCard
import com.example.data.PackingItem
import com.example.data.PrivacyTelemetry
import com.example.data.ShoppingItem
import com.example.data.UserProfile
import com.example.data.VoiceNote
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ManualAmber

/**
 * #8 Shopping List card inside Tools.
 */
@Composable
fun ShoppingListCard(
    items: List<ShoppingItem>,
    onAdd: (String, String) -> Unit,
    onToggle: (ShoppingItem) -> Unit,
    onDelete: (String) -> Unit,
    onClearPurchased: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("") }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().testTag("shopping_list_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ShoppingCart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("শপিং ও বাজারের তালিকা", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (items.any { it.purchased }) {
                    TextButton(onClick = onClearPurchased) { Text("কেনাগুলো মুছুন") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("আইটেম") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("পরিমাণ") }, singleLine = true, modifier = Modifier.width(96.dp))
                IconButton(onClick = { if (name.isNotBlank()) { onAdd(name, qty); name = ""; qty = "" } }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add shopping item")
                }
            }
            items.take(15).forEach { item ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = item.purchased, onCheckedChange = { onToggle(item) })
                    Text(
                        text = if (item.quantity.isNotBlank()) "${item.name} (${item.quantity})" else item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (item.purchased) TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onDelete(item.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete item", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/**
 * #14 Structured Voice Notes list inside Tools.
 */
@Composable
fun VoiceNotesSectionCard(
    notes: List<VoiceNote>,
    onDelete: (String) -> Unit,
    onShare: (String) -> Unit,
) {
    if (notes.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().testTag("voice_notes_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ভয়েস নোটস (${notes.size})", style = MaterialTheme.typography.titleMedium)
            notes.take(8).forEach { note ->
                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(note.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onShare(note.title + "\n" + note.bullets.joinToString("\n") { "• $it" }) }) {
                                Icon(Icons.Rounded.Share, contentDescription = "Share note", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDelete(note.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete note", modifier = Modifier.size(18.dp))
                            }
                        }
                        note.bullets.forEach { b ->
                            Text("• $b", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/**
 * #20 Travel Packing Checklist generator & tracker inside Tools.
 */
@Composable
fun TravelPackingCard(
    items: List<PackingItem>,
    onGenerate: (String, List<String>) -> Unit,
    onToggle: (PackingItem) -> Unit,
    onDelete: (String) -> Unit,
) {
    var tripInput by remember { mutableStateOf("") }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().testTag("travel_packing_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ভ্রমণ প্যাকিং অ্যাসিস্ট্যান্ট", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = tripInput,
                    onValueChange = { tripInput = it },
                    label = { Text("গন্তব্য (উদা: সাজেক, কক্সবাজার)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    val (trip, list) = TravelPackingEngine.generateChecklist(tripInput.ifBlank { "সাধারণ ভ্রমণ" })
                    onGenerate(trip, list)
                    tripInput = ""
                }) { Text("তৈরি") }
            }
            items.take(12).forEach { item ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = item.packed, onCheckedChange = { onToggle(item) })
                    Text(
                        item.itemName,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (item.packed) TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onDelete(item.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove packing item", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/**
 * #2 Custom App Alias manager inside Advanced Settings.
 */
@Composable
fun CustomAppAliasesCard(
    aliases: List<CustomAppAlias>,
    installedApps: List<InstalledAppEntry>,
    onSave: (String, String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var aliasText by remember { mutableStateOf("") }
    var targetText by remember { mutableStateOf("") }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().testTag("custom_app_aliases_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("অ্যাপের ব্যক্তিগত ডাকনাম (Custom Alias)", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = aliasText, onValueChange = { aliasText = it }, label = { Text("ডাকনাম") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = targetText, onValueChange = { targetText = it }, label = { Text("অ্যাপের নাম") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Button(onClick = {
                val matched = installedApps.firstOrNull { it.label.equals(targetText.trim(), ignoreCase = true) }
                if (aliasText.isNotBlank() && targetText.isNotBlank()) {
                    onSave(aliasText, matched?.packageName.orEmpty(), matched?.label ?: targetText.trim())
                    aliasText = ""; targetText = ""
                }
            }) { Text("ডাকনাম সেভ") }
            aliases.forEach { a ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("“${a.alias}” → ${a.targetLabel}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onDelete(a.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete alias", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/**
 * #26 Offline Emergency Medical Card (strictly local, masked by default).
 */
@Composable
fun OfflineEmergencyMedicalCard(
    card: EmergencyCard,
    onSave: (EmergencyCard) -> Unit,
) {
    var revealed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var fullName by remember(card) { mutableStateOf(card.fullName) }
    var bloodGroup by remember(card) { mutableStateOf(card.bloodGroup) }
    var allergies by remember(card) { mutableStateOf(card.allergies) }
    var phone by remember(card) { mutableStateOf(card.emergencyContactPhone) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, DangerRose.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .testTag("emergency_medical_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.MedicalServices, contentDescription = null, tint = DangerRose)
                Spacer(Modifier.width(8.dp))
                Text("অফলাইন জরুরি মেডিকেল কার্ড", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { revealed = !revealed }) { Text(if (revealed) "লুকান" else "দেখুন") }
            }
            Text("ক্লাউডে পাঠানো হয় না — শুধু এই ফোনে নিরাপদে সংরক্ষিত।", style = MaterialTheme.typography.bodySmall, color = AutoEmerald)
            if (revealed || editing) {
                if (editing) {
                    OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("নাম") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = bloodGroup, onValueChange = { bloodGroup = it }, label = { Text("রক্তের গ্রুপ") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = allergies, onValueChange = { allergies = it }, label = { Text("অ্যালার্জি / অসুস্থতা") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("জরুরি নম্বর") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            onSave(card.copy(fullName = fullName, bloodGroup = bloodGroup, allergies = allergies, emergencyContactPhone = phone))
                            editing = false
                        }) { Text("সেভ করুন") }
                        OutlinedButton(onClick = { editing = false }) { Text("বাতিল") }
                    }
                } else {
                    Text("নাম: ${card.fullName.ifBlank { "দেওয়া হয়নি" }}", style = MaterialTheme.typography.bodyMedium)
                    Text("রক্তের গ্রুপ: ${card.bloodGroup.ifBlank { "দেওয়া হয়নি" }}", style = MaterialTheme.typography.bodyMedium)
                    Text("অ্যালার্জি/নোট: ${card.allergies.ifBlank { "নেই" }}", style = MaterialTheme.typography.bodyMedium)
                    Text("জরুরি নম্বর: ${card.emergencyContactPhone.ifBlank { "দেওয়া হয়নি" }}", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { editing = true }) { Text("সম্পাদনা করুন") }
                }
            }
        }
    }
}

/**
 * #1 Offline Voice Pref, #18 Elderly Simple Mode, #25 TalkBack info, #27 Monthly Budget Limit, #31 Response Length.
 */
@Composable
fun PersonalizationPreferencesCard(
    profile: UserProfile?,
    talkBackActive: Boolean,
    onSetElderlyMode: (Boolean) -> Unit,
    onSetResponseLength: (String) -> Unit,
    onSetOfflineVoice: (Boolean) -> Unit,
    onSetBudgetLimit: (String) -> Unit,
    onReplayTutorial: () -> Unit,
) {
    var budgetInput by remember(profile?.monthlyBudgetLimit) {
        mutableStateOf(if ((profile?.monthlyBudgetLimit ?: 0.0) > 0.0) profile?.monthlyBudgetLimit?.toInt().toString() else "")
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().testTag("personalization_prefs_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("ব্যক্তিগত পছন্দ ও অ্যাক্সেসিবিলিটি", style = MaterialTheme.typography.titleMedium)

            Text("উত্তরের দৈর্ঘ্য:", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResponseLengthMode.entries.forEach { mode ->
                    FilterChip(
                        selected = ResponseLengthMode.fromRaw(profile?.responseLength) == mode,
                        onClick = { onSetResponseLength(mode.value) },
                        label = { Text(mode.labelBn) },
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("সহজ ও বড়-বাটন মোড (Elderly)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = profile?.elderlyModeEnabled == true, onCheckedChange = onSetElderlyMode)
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("অফলাইন বাংলা ভয়েস অগ্রাধিকার", style = MaterialTheme.typography.bodyMedium)
                    Text("ডিভাইসে অফলাইন প্যাক থাকলে সেটি ব্যবহারের চেষ্টা করবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = profile?.offlineVoicePreferred == true, onCheckedChange = onSetOfflineVoice)
            }
            if (talkBackActive) {
                Text("TalkBack সক্রিয় আছে — স্পষ্ট ও ধীর ভয়েস টিউনিং চালু।", style = MaterialTheme.typography.bodySmall, color = AutoEmerald)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = budgetInput,
                    onValueChange = { budgetInput = it },
                    label = { Text("মাসিক বাজেট সীমা (BDT)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { onSetBudgetLimit(budgetInput) }) { Text("সেট") }
            }
            OutlinedButton(onClick = onReplayTutorial) { Text("ভয়েস টিউটোরিয়াল আবার দেখুন") }
        }
    }
}

/**
 * #32 Privacy Report Card showing real local vs cloud counters + redaction counts + clear history.
 */
@Composable
fun PrivacyReportCard(
    telemetry: PrivacyTelemetry,
    onClearHistory: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().testTag("privacy_report_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PrivacyTip, contentDescription = null, tint = AutoEmerald)
                Spacer(Modifier.width(8.dp))
                Text("প্রাইভেসি রিপোর্ট কার্ড", style = MaterialTheme.typography.titleMedium)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrivacyStatPill("লোকাল কাজ", telemetry.localActionsCount.toString(), AutoEmerald, Modifier.weight(1f))
                PrivacyStatPill("ক্লাউড AI", telemetry.cloudRequestsCount.toString(), ManualAmber, Modifier.weight(1f))
                PrivacyStatPill("রেড্যাক্ট", telemetry.redactedSecretsCount.toString(), DangerRose, Modifier.weight(1f))
            }
            OutlinedButton(onClick = onClearHistory, modifier = Modifier.fillMaxWidth()) {
                Text("শুধু কমান্ড হিস্ট্রি পরিষ্কার করুন")
            }
        }
    }
}

@Composable
private fun PrivacyStatPill(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Surface(color = color.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}
