package com.example.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.DeviceActionExecutor
import com.example.core.OfflineCommandParser
import com.example.core.ParsedReceipt
import com.example.core.RoutineSlot
import com.example.data.AssistantReminder
import com.example.data.ContactRule
import com.example.data.ExpenseEntry
import com.example.data.MemoryFact
import com.example.data.ShortcutRoutine
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.DangerRose
import java.io.InputStream

@Composable
fun ToolsStudioScreen(
    uiState: AssistantUiState,
    reminders: List<AssistantReminder>,
    expenses: List<ExpenseEntry>,
    contactRules: List<ContactRule>,
    shortcuts: List<ShortcutRoutine>,
    memories: List<MemoryFact>,
    practiceBestScore: Int = 0,
    practiceCompletedCount: Int = 0,
    onSelectSection: (ToolsSection) -> Unit,
    onAnalyzePhoto: (Bitmap, String) -> Unit,
    onTranslate: (String, String) -> Unit,
    onAskTutor: (String) -> Unit,
    onSpeakPhrase: (String) -> Unit = {},
    onPracticeWithVoice: (String) -> Unit = {},
    onClearSharedSmsText: () -> Unit = {},
    onAddParsedReceiptExpense: (ParsedReceipt) -> Unit = {},
    onAddRoutineSlotReminder: (RoutineSlot) -> Unit = {},
    onAddAllDailyRoutine: () -> Unit = {},
    onAddExpense: (String, String, String, String, String) -> Unit,
    onDeleteExpense: (String) -> Unit,
    onAddReminder: (String, String, String, String) -> Unit,
    onToggleReminder: (AssistantReminder) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onGenerateDraft: (String, ContactRule?, String) -> Unit,
    onAddContactRule: (String, String, String, String, String) -> Unit,
    onDeleteContactRule: (String) -> Unit,
    onAddShortcut: (String, String, String) -> Unit,
    onRunShortcut: (ShortcutRoutine) -> Unit,
    onDeleteShortcut: (String) -> Unit,
    onAddMemory: (String, String, String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    shoppingItems: List<com.example.data.ShoppingItem> = emptyList(),
    voiceNotes: List<com.example.data.VoiceNote> = emptyList(),
    packingItems: List<com.example.data.PackingItem> = emptyList(),
    monthlyBudgetLimit: Double = 0.0,
    onAddShoppingItem: (String, String) -> Unit = { _, _ -> },
    onToggleShoppingItem: (com.example.data.ShoppingItem) -> Unit = {},
    onDeleteShoppingItem: (String) -> Unit = {},
    onClearPurchasedShopping: () -> Unit = {},
    onDeleteVoiceNote: (String) -> Unit = {},
    onGeneratePacking: (String, List<String>) -> Unit = { _, _ -> },
    onTogglePacking: (com.example.data.PackingItem) -> Unit = {},
    onDeletePacking: (String) -> Unit = {},
    onReadAloudText: (String) -> Unit = {},
    onClearAllMemories: () -> Unit = {},
    onUpdateMemory: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    var editingMemory by remember { mutableStateOf<MemoryFact?>(null) }
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("স্মার্ট টুলস স্টুডিও", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ToolsSection.entries) { sec ->
                        FilterChip(
                            selected = uiState.activeToolsSection == sec,
                            onClick = { onSelectSection(sec) },
                            label = { Text(sec.labelBn) },
                            modifier = Modifier.testTag("tools_tab_${sec.name.lowercase()}"),
                        )
                    }
                }
            }

            when (uiState.activeToolsSection) {
                ToolsSection.VISION -> item {
                    VisionOcrCard(uiState = uiState, onAnalyzePhoto = onAnalyzePhoto)
                    if (uiState.visionResult.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { onReadAloudText(uiState.visionResult) }) {
                            Text("ছবির ফলাফল পড়ে শোনাও")
                        }
                    }
                }
                ToolsSection.TRANSLATE -> {
                    item {
                        PronunciationPracticeCard(
                            bestScore = practiceBestScore,
                            completedCount = practiceCompletedCount,
                            lastResult = uiState.lastPronunciationResult,
                            onSpeakPhrase = onSpeakPhrase,
                            onPracticeWithVoice = onPracticeWithVoice,
                        )
                    }
                    item {
                        TranslatorTutorCard(uiState = uiState, onTranslate = onTranslate, onAskTutor = onAskTutor)
                    }
                }
                ToolsSection.BUDGET -> {
                    item {
                        val snap = com.example.core.InsightsEngine.build(expenses, emptyList(), shortcuts)
                        val alertStatus = com.example.core.BudgetAlertEngine.evaluate(snap.currentMonthExpense, monthlyBudgetLimit)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(snap.monthlyComparisonBn, style = MaterialTheme.typography.bodySmall)
                                if (monthlyBudgetLimit > 0.0) {
                                    Text(
                                        alertStatus.messageBn,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (alertStatus.severity == "EXCEEDED_100") DangerRose else AutoEmerald,
                                    )
                                }
                            }
                        }
                    }
                    item {
                        ReceiptSmsParserCard(
                            initialSharedText = uiState.sharedSmsText,
                            onClearSharedText = onClearSharedSmsText,
                            onAddParsedExpense = onAddParsedReceiptExpense,
                        )
                    }
                    item { BudgetEntryCard(expenses = expenses, onAdd = onAddExpense) }
                    items(expenses, key = { it.id }) { e ->
                        RowCard(
                            title = "${e.title} • ${e.amount} ${e.currency}",
                            subtitle = "${e.entryType} • ${e.category}" + if (e.merchant.isNotBlank()) " • ${e.merchant}" else "",
                            accentText = if (e.entryType == "INCOME") "আয়" else "ব্যয়",
                            onDelete = { onDeleteExpense(e.id) },
                        )
                    }
                }
                ToolsSection.REMINDERS -> {
                    item {
                        DailyRoutinePlannerCard(
                            reminders = reminders,
                            onAddSlotReminder = onAddRoutineSlotReminder,
                            onAddAllDailyRoutine = onAddAllDailyRoutine,
                        )
                    }
                    item { ReminderEntryCard(onAdd = onAddReminder) }
                    items(reminders, key = { it.id }) { rem ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = rem.completed, onCheckedChange = { onToggleReminder(rem) })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rem.title, style = MaterialTheme.typography.titleMedium)
                                    Text("${rem.category} • ${rem.scheduledTimeText} ${rem.locationTag}".trim(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                val ctx = LocalContext.current
                                IconButton(onClick = {
                                    val card = com.example.core.ReminderShareFormatter.formatCard(
                                        rem.title, rem.scheduledTimeText, rem.locationTag, rem.category
                                    )
                                    DeviceActionExecutor.shareText(ctx, card)
                                }) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Share family reminder card")
                                }
                                IconButton(onClick = { onDeleteReminder(rem.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete reminder")
                                }
                            }
                        }
                    }
                    item {
                        ShoppingListCard(
                            items = shoppingItems,
                            onAdd = onAddShoppingItem,
                            onToggle = onToggleShoppingItem,
                            onDelete = onDeleteShoppingItem,
                            onClearPurchased = onClearPurchasedShopping,
                        )
                    }
                    item {
                        TravelPackingCard(
                            items = packingItems,
                            onGenerate = onGeneratePacking,
                            onToggle = onTogglePacking,
                            onDelete = onDeletePacking,
                        )
                    }
                }
                ToolsSection.DRAFTS -> {
                    item { DraftStudioCard(uiState = uiState, contactRules = contactRules, onGenerateDraft = onGenerateDraft) }
                    item { ContactRuleEntryCard(onAdd = onAddContactRule) }
                    items(contactRules, key = { it.id }) { rule ->
                        RowCard(
                            title = "${rule.contactName} (${rule.relationship})",
                            subtitle = "ভাষা: ${rule.replyLanguage} • টোন: ${rule.tone} • ${rule.phoneOrEmail}",
                            accentText = rule.replyLanguage,
                            onDelete = { onDeleteContactRule(rule.id) },
                        )
                    }
                }
                ToolsSection.SHORTCUTS -> {
                    item { ShortcutEntryCard(onAdd = onAddShortcut) }
                    items(shortcuts, key = { it.id }) { sc ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("“${sc.triggerPhrase}” — ${sc.title}", style = MaterialTheme.typography.titleMedium)
                                    Text(sc.actions.joinToString(" → "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { onRunShortcut(sc) }) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Run shortcut", tint = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(onClick = { onDeleteShortcut(sc.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete shortcut")
                                }
                            }
                        }
                    }
                    item {
                        val ctx = LocalContext.current
                        VoiceNotesSectionCard(
                            notes = voiceNotes,
                            onDelete = onDeleteVoiceNote,
                            onShare = { text -> DeviceActionExecutor.shareText(ctx, text) },
                        )
                    }
                    item { MemoryEntryCard(onAdd = onAddMemory) }
                    if (memories.isNotEmpty()) {
                        item {
                            OutlinedButton(onClick = onClearAllMemories, modifier = Modifier.fillMaxWidth()) {
                                Text("সব কনটেক্সট মেমোরি মুছুন")
                            }
                        }
                    }
                    items(memories, key = { it.id }) { mem ->
                        RowCard(
                            title = "${mem.topic} (${mem.category})",
                            subtitle = mem.content,
                            accentText = mem.category,
                            onEdit = { editingMemory = mem },
                            onDelete = { onDeleteMemory(mem.id) },
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    editingMemory?.let { mem ->
        var editTopic by remember(mem.id) { mutableStateOf(mem.topic) }
        var editContent by remember(mem.id) { mutableStateOf(mem.content) }
        var editCat by remember(mem.id) { mutableStateOf(mem.category) }
        AlertDialog(
            onDismissRequest = { editingMemory = null },
            title = { Text("কনটেক্সট মেমোরি সম্পাদনা") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editTopic,
                        onValueChange = { editTopic = it },
                        label = { Text("বিষয়") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = editContent,
                        onValueChange = { editContent = it },
                        label = { Text("বিস্তারিত") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("HABIT", "PREFERENCE", "CALL_SUMMARY", "LEARNING")) { c ->
                            FilterChip(selected = editCat == c, onClick = { editCat = c }, label = { Text(c) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (editTopic.isNotBlank() && editContent.isNotBlank()) {
                        onUpdateMemory(mem.id, editTopic, editContent, editCat)
                        editingMemory = null
                    }
                }) { Text("সংরক্ষণ") }
            },
            dismissButton = {
                TextButton(onClick = { editingMemory = null }) { Text("বাতিল") }
            },
        )
    }
}

@Composable
private fun VisionOcrCard(uiState: AssistantUiState, onAnalyzePhoto: (Bitmap, String) -> Unit) {
    val context = LocalContext.current
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var prompt by remember { mutableStateOf("এই ছবি বা বিলের লেখা পড়ে বাংলায় সারসংক্ষেপ দাও।") }

    // Zero-permission Android Photo Picker (Google Play policy compliant)
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val input: InputStream? = context.contentResolver.openInputStream(uri)
                val raw = input?.use { BitmapFactory.decodeStream(it) }
                if (raw != null) {
                    val maxDim = 1280
                    val scale = minOf(1f, maxDim.toFloat() / maxOf(raw.width, raw.height))
                    selectedBitmap = if (scale < 1f) {
                        Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true)
                    } else raw
                }
            } catch (_: Exception) {
            }
        }
    }

    StudioCard("ক্যামেরা ভিশন, OCR ও ডকুমেন্ট স্ক্যান") {
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            label = { Text("কী জানতে চান?") },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.weight(1f).testTag("pick_photo_button"),
            ) {
                Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("ছবি বেছে নিন")
            }
            Button(
                onClick = { selectedBitmap?.let { onAnalyzePhoto(it, prompt) } },
                enabled = selectedBitmap != null && !uiState.visionLoading,
                modifier = Modifier.weight(1f).testTag("analyze_photo_button"),
            ) {
                if (uiState.visionLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text("AI বিশ্লেষণ")
            }
        }
        selectedBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Selected image preview",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Crop,
            )
        }
        if (uiState.visionResult.isNotBlank()) {
            ResultBox(uiState.visionResult)
        }
    }
}

@Composable
private fun TranslatorTutorCard(
    uiState: AssistantUiState,
    onTranslate: (String, String) -> Unit,
    onAskTutor: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var tutorTopic by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StudioCard("বাংলা ↔ ইংরেজি অনুবাদ") {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("যা অনুবাদ করতে চান লিখুন") },
                modifier = Modifier.fillMaxWidth().testTag("translate_input"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onTranslate(text, "English") }, modifier = Modifier.weight(1f), enabled = !uiState.translateLoading) {
                    Text("→ English")
                }
                Button(onClick = { onTranslate(text, "Bangla") }, modifier = Modifier.weight(1f), enabled = !uiState.translateLoading) {
                    Text("→ বাংলা")
                }
            }
            if (uiState.translateLoading) CircularProgressIndicator(Modifier.size(22.dp))
            if (uiState.translateResult.isNotBlank()) ResultBox(uiState.translateResult)
        }

        StudioCard("ইংরেজি টিউটর ও শেখার সঙ্গী") {
            OutlinedTextField(
                value = tutorTopic,
                onValueChange = { tutorTopic = it },
                label = { Text("যেকোনো বিষয় বা ইংরেজি শব্দ লিখুন") },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onAskTutor(tutorTopic) }, enabled = !uiState.tutorLoading) {
                Text("সহজ বাংলায় বোঝাও")
            }
            if (uiState.tutorLoading) CircularProgressIndicator(Modifier.size(22.dp))
            if (uiState.tutorResult.isNotBlank()) ResultBox(uiState.tutorResult)
        }
    }
}

@Composable
private fun BudgetEntryCard(
    expenses: List<ExpenseEntry>,
    onAdd: (String, String, String, String, String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Food") }
    var entryType by remember { mutableStateOf("EXPENSE") }

    val totalExpense = expenses.filter { it.entryType == "EXPENSE" }.sumOf { it.amount }
    val totalIncome = expenses.filter { it.entryType == "INCOME" }.sumOf { it.amount }

    StudioCard("বাজেট ও খরচের হিসাব") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(color = AutoEmerald.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(10.dp)) {
                    Text("মোট আয়", style = MaterialTheme.typography.labelMedium, color = AutoEmerald)
                    Text("৳ %.0f".format(totalIncome), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
            Surface(color = DangerRose.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(10.dp)) {
                    Text("মোট ব্যয়", style = MaterialTheme.typography.labelMedium, color = DangerRose)
                    Text("৳ %.0f".format(totalExpense), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = entryType == "EXPENSE", onClick = { entryType = "EXPENSE" }, label = { Text("ব্যয়") })
            FilterChip(selected = entryType == "INCOME", onClick = { entryType = "INCOME" }, label = { Text("আয়") })
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("বিবরণ (উদা: বিদ্যুৎ বিল)") }, modifier = Modifier.fillMaxWidth().testTag("expense_title_input"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it },
                label = { Text("টাকা") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f).testTag("expense_amount_input"),
            )
            OutlinedTextField(value = merchant, onValueChange = { merchant = it }, label = { Text("মাধ্যম (Mobile Wallet/Cash)") }, modifier = Modifier.weight(1f))
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("Food", "Bills", "Transport", "Shopping", "Health", "Salary", "General")) { c ->
                FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) })
            }
        }
        Button(
            onClick = {
                val numeric = OfflineCommandParser.normalizeBengaliDigits(amount).replace(",", "").trim().toDoubleOrNull()
                onAdd(title, amount, category, entryType, merchant)
                if (title.isNotBlank() && numeric != null && numeric > 0.0) {
                    title = ""; amount = ""; merchant = ""
                }
            },
            modifier = Modifier.testTag("expense_add_button"),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("হিসাব যোগ করুন")
        }
    }
}

@Composable
private fun ReminderEntryCard(onAdd: (String, String, String, String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var timeText by remember { mutableStateOf("09:00 AM") }
    var locationTag by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("GENERAL") }

    StudioCard("রিমাইন্ডার, ওষুধ, মিটিং ও কেনাকাটা") {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("কী মনে রাখতে চান?") }, modifier = Modifier.fillMaxWidth().testTag("reminder_title_input"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = timeText, onValueChange = { timeText = it }, label = { Text("সময়") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = locationTag, onValueChange = { locationTag = it }, label = { Text("স্থান (ঐচ্ছিক)") }, modifier = Modifier.weight(1f))
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("GENERAL", "MEDICINE", "WATER", "MEETING", "BILL", "SHOPPING", "TRAVEL")) { c ->
                FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) })
            }
        }
        Button(
            onClick = {
                if (title.isNotBlank()) {
                    onAdd(title, category, timeText, locationTag)
                    title = ""; locationTag = ""
                }
            },
            modifier = Modifier.testTag("reminder_add_button"),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("রিমাইন্ডার সেভ করুন")
        }
    }
}

@Composable
private fun DraftStudioCard(
    uiState: AssistantUiState,
    contactRules: List<ContactRule>,
    onGenerateDraft: (String, ContactRule?, String) -> Unit,
) {
    val context = LocalContext.current
    var kind by remember { mutableStateOf("Email") }
    var topic by remember { mutableStateOf("") }
    var selectedRule by remember { mutableStateOf<ContactRule?>(null) }

    StudioCard("ইমেইল, মেসেজ ও সোশ্যাল খসড়া") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Email", "Message", "Social Post").forEach { k ->
                FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k) })
            }
        }
        if (contactRules.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(selected = selectedRule == null, onClick = { selectedRule = null }, label = { Text("সাধারণ") })
                }
                items(contactRules) { r ->
                    FilterChip(selected = selectedRule?.id == r.id, onClick = { selectedRule = r }, label = { Text("${r.contactName} (${r.replyLanguage})") })
                }
            }
        }
        OutlinedTextField(value = topic, onValueChange = { topic = it }, label = { Text("সংক্ষেপে বিষয় লিখুন") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = { onGenerateDraft(kind, selectedRule, topic) }, enabled = !uiState.draftLoading) {
            Text("AI খসড়া তৈরি করুন")
        }
        if (uiState.draftLoading) CircularProgressIndicator(Modifier.size(22.dp))
        if (uiState.draftResult.isNotBlank()) {
            ResultBox(uiState.draftResult)
            OutlinedButton(onClick = { DeviceActionExecutor.shareText(context, uiState.draftResult) }) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("শেয়ার / পাঠান")
            }
        }
    }
}

@Composable
private fun ContactRuleEntryCard(onAdd: (String, String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var rel by remember { mutableStateOf("OFFICE") }
    var lang by remember { mutableStateOf("EN") }
    var tone by remember { mutableStateOf("FORMAL") }

    StudioCard("কন্ট্যাক্ট অনুযায়ী ভাষা ও টোন") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("নাম") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = contact, onValueChange = { contact = it }, label = { Text("নম্বর/ইমেইল") }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("OFFICE", "FAMILY", "FRIEND").forEach { r ->
                FilterChip(selected = rel == r, onClick = { rel = r }, label = { Text(r) })
            }
            FilterChip(selected = lang == "BN", onClick = { lang = if (lang == "BN") "EN" else "BN" }, label = { Text("ভাষা: $lang") })
        }
        Button(onClick = {
            if (name.isNotBlank()) {
                onAdd(name, contact, rel, lang, tone); name = ""; contact = ""
            }
        }) {
            Text("নিয়ম সংরক্ষণ করুন")
        }
    }
}

@Composable
private fun ShortcutEntryCard(onAdd: (String, String, String) -> Unit) {
    var trigger by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var actionsCsv by remember { mutableStateOf("ফোকাস মোড চালু, মিটিং চেক") }
    StudioCard("ভয়েস শর্টকাট কমান্ড") {
        OutlinedTextField(value = trigger, onValueChange = { trigger = it }, label = { Text("ট্রিগার শব্দ (উদা: অফিস মোড)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("শিরোনাম") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = actionsCsv, onValueChange = { actionsCsv = it }, label = { Text("কাজগুলো (কমা দিয়ে লিখুন)") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            if (trigger.isNotBlank()) {
                onAdd(trigger, title, actionsCsv); trigger = ""; title = ""
            }
        }) {
            Text("শর্টকাট তৈরি করুন")
        }
    }
}

@Composable
private fun MemoryEntryCard(onAdd: (String, String, String) -> Unit) {
    var topic by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("HABIT") }
    StudioCard("AI মেমোরি, অভ্যাস ও কল নোট") {
        OutlinedTextField(value = topic, onValueChange = { topic = it }, label = { Text("বিষয়") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("বিস্তারিত / নোট") }, modifier = Modifier.fillMaxWidth())
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("HABIT", "PREFERENCE", "CALL_SUMMARY", "LEARNING")) { c ->
                FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) })
            }
        }
        Button(onClick = {
            if (topic.isNotBlank() && content.isNotBlank()) {
                onAdd(topic, content, cat); topic = ""; content = ""
            }
        }) {
            Text("মেমোরিতে রাখুন")
        }
    }
}

@Composable
private fun StudioCard(title: String, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun ResultBox(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun RowCard(
    title: String,
    subtitle: String,
    accentText: String,
    onEdit: (() -> Unit)? = null,
    onDelete: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(50)) {
                Text(accentText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
            if (onEdit != null) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit")
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete")
            }
        }
    }
}
