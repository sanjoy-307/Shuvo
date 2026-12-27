package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AssistantMode
import com.example.core.RiskLevel
import com.example.ui.theme.AutoEmerald
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ManualAmber

@Composable
fun AutoManualModePill(
    mode: AssistantMode,
    onModeSelected: (AssistantMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val autoBg by animateColorAsState(
        if (mode == AssistantMode.AUTO) AutoEmerald else Color.Transparent,
        label = "auto_bg"
    )
    val manualBg by animateColorAsState(
        if (mode == AssistantMode.MANUAL) ManualAmber else Color.Transparent,
        label = "manual_bg"
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(50))
                .background(autoBg)
                .clickable { onModeSelected(AssistantMode.AUTO) }
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("mode_toggle_auto"),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Bolt,
                    contentDescription = "Auto Mode",
                    modifier = Modifier.size(16.dp),
                    tint = if (mode == AssistantMode.AUTO) Color(0xFF042419) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    "অটো",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (mode == AssistantMode.AUTO) Color(0xFF042419) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(50))
                .background(manualBg)
                .clickable { onModeSelected(AssistantMode.MANUAL) }
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("mode_toggle_manual"),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = "Manual Mode",
                    modifier = Modifier.size(16.dp),
                    tint = if (mode == AssistantMode.MANUAL) Color(0xFF2B1800) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    "ম্যানুয়াল",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (mode == AssistantMode.MANUAL) Color(0xFF2B1800) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun PipelineStepBar(stage: Int, modifier: Modifier = Modifier) {
    val labels = listOf("শোনা", "বোঝা", "প্ল্যান", "অনুমোদন", "সম্পন্ন")
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { idx, label ->
            val stepNum = idx + 1
            val active = stage >= stepNum
            val current = stage == stepNum
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(if (current) 24.dp else 18.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                active -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (active) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun KpiCard(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun RiskBadge(riskLevel: String) {
    val (bg, fg) = when (riskLevel.uppercase()) {
        "HIGH" -> DangerRose.copy(alpha = 0.18f) to DangerRose
        "MEDIUM" -> ManualAmber.copy(alpha = 0.18f) to ManualAmber
        else -> AutoEmerald.copy(alpha = 0.18f) to AutoEmerald
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            text = riskLevel.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun RiskConfirmationDialog(
    pending: PendingAction,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onUpdateDraft: (String) -> Unit = {},
) {
    val isHigh = pending.plan.riskLevel == RiskLevel.HIGH
    val isDraftable = pending.plan.actionType.uppercase() in setOf("SMS", "EMAIL", "SMART_REPLY", "DRAFT_MESSAGE")
    var draftText by remember(pending.logId, pending.plan.payloadText) {
        mutableStateOf(pending.plan.payloadText)
    }
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                if (isHigh) Icons.Rounded.Warning else Icons.Rounded.Tune,
                contentDescription = "Confirmation required",
                tint = if (isHigh) DangerRose else ManualAmber,
                modifier = Modifier.size(32.dp),
            )
        },
        title = {
            Text(
                if (isHigh) "নিরাপত্তা নিশ্চিতকরণ (HIGH RISK)"
                else if (isDraftable) "বার্তা যাচাই (Send / Edit / Cancel)"
                else "ম্যানুয়াল অনুমোদন প্রয়োজন",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pending.reasonBn, style = MaterialTheme.typography.bodyMedium)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("কমান্ড: ${pending.rawCommand}", style = MaterialTheme.typography.titleMedium)
                        Text("কাজ: ${pending.plan.summary}", style = MaterialTheme.typography.bodyMedium)
                        if (pending.plan.targetValue.isNotBlank()) {
                            Text("টার্গেট: ${pending.plan.targetValue}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (isDraftable) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = {
                            draftText = it
                            onUpdateDraft(it)
                        },
                        label = { Text("খসড়া বার্তা (প্রয়োজনে Edit করুন)") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("draft_edit_input"),
                    )
                }
                if (pending.needsPin) {
                    Text(
                        "অনুমোদনের পর সিকিউরিটি PIN যাচাই করা হবে।",
                        style = MaterialTheme.typography.labelMedium,
                        color = DangerRose,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isHigh) DangerRose else MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.testTag("confirm_risk_button"),
            ) {
                Text(if (pending.needsPin) "PIN দিয়ে নিশ্চিত করুন" else "হ্যাঁ, চালিয়ে যান")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.testTag("cancel_risk_button"),
            ) {
                Text("বাতিল")
            }
        },
    )
}

@Composable
fun PinVerifyDialog(
    errorText: String?,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("সিকিউরিটি / ভয়েস PIN যাচাই") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("এই সংবেদনশীল কাজটি চালিয়ে যেতে আপনার ৪-৮ সংখ্যার PIN দিন।", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pin = it },
                    label = { Text("PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = errorText != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pin_verify_input"),
                )
                if (errorText != null) {
                    Text(errorText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin) },
                enabled = pin.length >= 4,
                modifier = Modifier.testTag("pin_verify_submit"),
            ) {
                Text("যাচাই করুন")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("বাতিল") }
        },
    )
}

@Composable
fun AccessibilityGuideDialog(
    isConnected: Boolean,
    lastSummary: String,
    onOpenSettings: () -> Unit,
    onReadAloud: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("স্ক্রিন পড়া ও ক্রস-অ্যাপ সহায়তা") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (isConnected) "Accessibility Service সক্রিয় আছে।"
                    else "Google Play নীতিমালা অনুযায়ী এই সেবাটি ডিফল্টভাবে বন্ধ থাকে। চাইলে Android Settings থেকে আপনি নিজেই চালু করতে পারেন।",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (lastSummary.isNotBlank()) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                        Text(lastSummary.take(260), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = if (isConnected && lastSummary.isNotBlank()) onReadAloud else onOpenSettings) {
                Text(if (isConnected && lastSummary.isNotBlank()) "পড়ে শোনাও" else "Settings খুলুন")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("বন্ধ করুন") }
        },
    )
}
