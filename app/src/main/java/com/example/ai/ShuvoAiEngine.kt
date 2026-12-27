package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.core.RiskLevel
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "ShuvoAiEngine"
private const val PRIMARY_TIMEOUT_MS = 10_000L
private const val FALLBACK_TIMEOUT_MS = 18_000L
private const val READ_ONLY_CACHE_MAX_ENTRIES = 32
private const val READ_ONLY_CACHE_TTL_MS = 120_000L
private const val PARTIAL_UI_THROTTLE_MS = 40L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded",
)

data class AiCommandPlan(
    val normalizedIntent: String,
    val actionType: String,
    val riskLevel: RiskLevel,
    val spokenReplyBn: String,
    val spokenReplyEn: String,
    val summary: String,
    val targetValue: String,
    val payloadText: String,
    val amount: Double,
    val category: String,
    val steps: List<String>,
    val suggestedFollowUp: String,
)

/**
 * Firebase AI Logic (App Check attested) brain for Shuvo AI.
 * Primary: gemini-4-hydrogen (ThinkingLevel.LOW)
 * Fallback: gemini-3.5-flash-lite (ThinkingLevel.MINIMAL)
 * Zero hardcoded API keys — routes exclusively through Firebase.ai.
 */
class ShuvoAiEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class CachedPlanEntry(val plan: AiCommandPlan, val cachedAtMs: Long)

    private val cacheLock = Any()
    private val readOnlyPlanCache = object : LinkedHashMap<String, CachedPlanEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedPlanEntry>?): Boolean =
            size > READ_ONLY_CACHE_MAX_ENTRIES
    }
    private val cacheableReadOnlyActions = setOf(
        "CHAT_REPLY", "LEARN_EXPLAIN", "LANGUAGE_TUTOR", "TRANSLATE", "WEB_SEARCH",
    )

    @Volatile var lastFirstTokenMs: Long = -1L
        private set
    @Volatile var lastTotalLatencyMs: Long = -1L
        private set
    @Volatile var lastCacheHit: Boolean = false
        private set

    fun clearReadOnlyCache() = synchronized(cacheLock) {
        readOnlyPlanCache.clear()
    }

    internal fun buildReadOnlyCacheKey(
        safeCommand: String,
        mode: String,
        languageMode: String,
        replyTone: String,
    ): String {
        val norm = safeCommand.lowercase().replace(Regex("\\s+"), " ").trim()
        return "$mode|${languageMode.uppercase()}|${replyTone.uppercase()}|$norm"
    }

    internal fun getCachedReadOnlyPlan(key: String): AiCommandPlan? = synchronized(cacheLock) {
        val entry = readOnlyPlanCache[key] ?: return null
        val age = clockMs() - entry.cachedAtMs
        if (age in 0L..READ_ONLY_CACHE_TTL_MS) {
            entry.plan
        } else {
            readOnlyPlanCache.remove(key)
            null
        }
    }

    internal fun putCachedReadOnlyPlan(key: String, plan: AiCommandPlan) {
        // STRICT SAFETY RULE: never cache MEDIUM/HIGH risk or state-changing plans!
        if (plan.riskLevel != RiskLevel.LOW || plan.actionType !in cacheableReadOnlyActions) return
        synchronized(cacheLock) {
            readOnlyPlanCache[key] = CachedPlanEntry(plan, clockMs())
        }
    }

    private val commandPlanSchema = Schema.obj(
        properties = mapOf(
            "normalizedIntent" to Schema.string(description = "Short uppercase intent name"),
            "actionType" to Schema.enumeration(
                values = listOf(
                    "CHAT_REPLY", "OPEN_APP", "CLOSE_APP", "SWITCH_APP", "GO_BACK", "GO_HOME",
                    "OPEN_NOTIFICATIONS", "OPEN_QUICK_SETTINGS", "LOCK_SCREEN", "SCREEN_WAKE",
                    "TAKE_SCREENSHOT", "SCREEN_CONTROL",
                    "WEB_SEARCH", "OPEN_CAMERA", "OPEN_GALLERY", "OPEN_BROWSER", "OPEN_SETTINGS",
                    "OPEN_CONTACTS", "OPEN_MESSAGES", "OPEN_MUSIC", "MEDIA_CONTROL",
                    "OPEN_FILES", "OPEN_EMAIL", "OPEN_CALENDAR",
                    "CALCULATE", "UNIT_CONVERT", "TIMER", "STOPWATCH",
                    "DATE_TIME_INFO", "OPEN_CALCULATOR", "MEDIA_SEARCH", "SHARE_MEDIA",
                    "CALL", "CALL_LOG", "CALL_RESTRICTED_INFO", "SMS", "EMAIL", "SMART_REPLY",
                    "REMINDER", "ALARM",
                    "EXPENSE", "MAPS", "FOCUS_MODE", "BATTERY_SAVER", "TRANSLATE",
                    "DRAFT_MESSAGE", "DRAFT_SOCIAL", "SCAM_CHECK", "DAILY_BRIEFING",
                    "PLAY_STORE_UPDATE", "CALENDAR_EVENT", "SOS", "UNDO",
                    "LEARN_EXPLAIN", "LANGUAGE_TUTOR", "MEMORY_SAVE", "APP_AUDIT",
                    "MONEY_TRANSFER", "DELETE_DATA"
                ),
                description = "Single executable action type. Use OPEN_APP with targetValue=app name whenever user wants to open/go to/launch any app (e.g. YouTube, WhatsApp, Chrome)."
            ),
            "riskLevel" to Schema.enumeration(
                values = listOf("LOW", "MEDIUM", "HIGH"),
                description = "HIGH for money transfers, deletions, or SOS; MEDIUM for calls/messages/reminders/expenses/device settings; LOW for read-only replies."
            ),
            "spokenReplyBn" to Schema.string(description = "Warm, concise spoken response in natural Bangla"),
            "spokenReplyEn" to Schema.string(description = "Warm, concise spoken response in English"),
            "summary" to Schema.string(description = "Clear summary of the planned or completed task"),
            "targetValue" to Schema.string(description = "Phone number, contact, place, time, or URL if applicable, else empty string"),
            "payloadText" to Schema.string(description = "Message body, reminder title, note, or draft content if applicable"),
            "amount" to Schema.double(description = "Numeric amount for expense/income/payment if present, else 0"),
            "category" to Schema.string(description = "Category like MEDICINE, WATER, MEETING, BILL, SHOPPING, TRAVEL, Food, General"),
            "steps" to Schema.array(
                items = Schema.string(),
                description = "2 to 6 ordered short step descriptions in Bangla/English"
            ),
            "suggestedFollowUp" to Schema.string(description = "One helpful short follow-up suggestion"),
        )
    )

    private fun systemPrompt() = content("system") {
        text(
            """
            You are Shuvo AI (হে শুভ), speaking in ONE consistent, warm, refined, intelligent female voice persona.
            You are a fast, ultra-accurate, privacy-first Bangla & English Android mobile assistant.
            You understand standard Bangla, regional Bangla dialects (e.g., Sylheti, Chattogram, Noakhali, Dhaka casual), Banglish, and English.
            Whenever the user asks to open/launch/go to ANY app (e.g., "YouTube যাও", "ইউটিউব খোলো", "open WhatsApp"), ALWAYS emit actionType="OPEN_APP" and set targetValue to the clean app name.
            Classify money transfers, payments (bKash/Nagad/Rocket/bank), deletions, and emergency SOS strictly as HIGH risk.
            """.trimIndent()
        )
    }

    private fun plannerConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = commandPlanSchema
        maxOutputTokens = 1536
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryPlannerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = plannerConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt(),
        )
    }

    private val fallbackPlannerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = plannerConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt(),
        )
    }

    private val primaryTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = textConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt(),
        )
    }

    private val fallbackTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = textConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt(),
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is java.io.IOException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun planCommand(
        rawCommand: String,
        mode: String,
        languageMode: String,
        recentMemories: List<String>,
        contactRules: List<String>,
        shortcuts: List<String>,
        replyTone: String = "FRIENDLY",
        onPartialReply: ((String) -> Unit)? = null,
    ): AiCommandPlan {
        val startMs = clockMs()
        lastFirstTokenMs = -1L
        lastTotalLatencyMs = -1L
        lastCacheHit = false

        val safeCommand = com.example.core.PrivacyRedactor.redact(rawCommand)
        val cacheKey = buildReadOnlyCacheKey(safeCommand, mode, languageMode, replyTone)
        // Safe cache only for identical LOW-risk read-only queries with no dynamic personal context override
        val canUseCache = recentMemories.isEmpty() && contactRules.isEmpty() && shortcuts.isEmpty()
        if (canUseCache) {
            val cached = getCachedReadOnlyPlan(cacheKey)
            if (cached != null) {
                lastFirstTokenMs = 0L
                lastTotalLatencyMs = (clockMs() - startMs).coerceAtLeast(0L)
                lastCacheHit = true
                return cached
            }
        }

        val toneInstruction = when (replyTone.uppercase()) {
            "PROFESSIONAL" -> "Use polished, formal, respectful tone."
            "CONCISE" -> "Use ultra-brief, direct 1-sentence replies."
            else -> "Use warm, friendly, natural conversational tone."
        }
        val safeMemories = recentMemories.take(5).map { com.example.core.PrivacyRedactor.redact(it) }
        val safeRules = contactRules.take(5).map { com.example.core.PrivacyRedactor.redact(it) }
        val safeShortcuts = shortcuts.take(5).map { com.example.core.PrivacyRedactor.redact(it) }
        val contextBlock = buildString {
            appendLine("User mode: $mode | Language preference: $languageMode | Tone: $replyTone ($toneInstruction)")
            if (safeMemories.isNotEmpty()) appendLine("Memories: ${safeMemories.joinToString(" | ")}")
            if (safeRules.isNotEmpty()) appendLine("Contact rules: ${safeRules.joinToString(" | ")}")
            if (safeShortcuts.isNotEmpty()) appendLine("Shortcuts: ${safeShortcuts.joinToString(" | ")}")
            appendLine("User command: $safeCommand")
        }

        val preferBangla = languageMode.uppercase() != "EN"
        var lastPartialEmitMs = 0L
        var lastEmittedPreview = ""
        val jsonText = runWithFallback(primaryPlannerModel, fallbackPlannerModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(contextBlock).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    if (lastFirstTokenMs < 0L) {
                        lastFirstTokenMs = (clockMs() - startMs).coerceAtLeast(0L)
                    }
                    buffer.append(delta)
                    if (onPartialReply != null) {
                        val now = clockMs()
                        val preview = extractStreamingReplyField(buffer.toString(), preferBangla)
                        if (preview.isNotBlank() && preview != lastEmittedPreview &&
                            (lastEmittedPreview.isEmpty() || now - lastPartialEmitMs >= PARTIAL_UI_THROTTLE_MS ||
                                preview.endsWith("।") || preview.endsWith(".") || preview.endsWith("?"))
                        ) {
                            lastEmittedPreview = preview
                            lastPartialEmitMs = now
                            onPartialReply(preview)
                        }
                    }
                }
            }
            buffer.toString()
        }
        if (jsonText.isBlank()) throw IllegalStateException("AI returned an empty plan.")

        val obj = JSONObject(jsonText)
        val stepsArr = obj.optJSONArray("steps")
        val steps = if (stepsArr != null) {
            (0 until stepsArr.length()).mapNotNull { i -> stepsArr.optString(i).takeIf { it.isNotBlank() } }
        } else listOf("কমান্ড বিশ্লেষণ", "পরিকল্পনা প্রস্তুত")

        val plan = AiCommandPlan(
            normalizedIntent = obj.optString("normalizedIntent", "GENERAL_ASSIST").ifBlank { "GENERAL_ASSIST" },
            actionType = obj.optString("actionType", "CHAT_REPLY").ifBlank { "CHAT_REPLY" },
            riskLevel = RiskLevel.fromRaw(obj.optString("riskLevel", "LOW")),
            spokenReplyBn = obj.optString("spokenReplyBn", "কাজটি প্রস্তুত করা হয়েছে।"),
            spokenReplyEn = obj.optString("spokenReplyEn", "Your request is ready."),
            summary = obj.optString("summary", safeCommand),
            targetValue = obj.optString("targetValue", ""),
            payloadText = obj.optString("payloadText", ""),
            amount = obj.optDouble("amount", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
            category = obj.optString("category", "General").ifBlank { "General" },
            steps = steps.take(10),
            suggestedFollowUp = obj.optString("suggestedFollowUp", ""),
        )
        if (canUseCache) {
            putCachedReadOnlyPlan(cacheKey, plan)
        }
        lastTotalLatencyMs = (clockMs() - startMs).coerceAtLeast(0L)
        return plan
    }

    suspend fun streamText(
        prompt: String,
        onPartial: (String) -> Unit,
    ): String {
        val startMs = clockMs()
        lastFirstTokenMs = -1L
        lastTotalLatencyMs = -1L
        val safePrompt = com.example.core.PrivacyRedactor.redact(prompt)
        var lastEmitMs = 0L
        var emittedOnce = false
        val result = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(safePrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    if (lastFirstTokenMs < 0L) {
                        lastFirstTokenMs = (clockMs() - startMs).coerceAtLeast(0L)
                    }
                    buffer.append(delta)
                    val now = clockMs()
                    if (!emittedOnce || now - lastEmitMs >= PARTIAL_UI_THROTTLE_MS ||
                        delta.contains('।') || delta.contains('.') || delta.contains('\n')
                    ) {
                        emittedOnce = true
                        lastEmitMs = now
                        onPartial(buffer.toString())
                    }
                }
            }
            val full = buffer.toString()
            if (full.isNotEmpty()) onPartial(full)
            full
        }
        lastTotalLatencyMs = (clockMs() - startMs).coerceAtLeast(0L)
        if (result.isBlank()) throw IllegalStateException("AI returned an empty response.")
        return result
    }

    suspend fun analyzeImage(
        bitmap: Bitmap,
        taskPrompt: String,
        onPartial: (String) -> Unit = {},
    ): String {
        val prompt = content {
            image(bitmap)
            text(
                """
                $taskPrompt
                Give a clear, structured answer in natural Bangla (with key English terms if helpful for bills/labels/OCR).
                If this is a receipt, bill, or document, list key text, total amount, date, and actionable summary.
                """.trimIndent()
            )
        }
        val result = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartial(buffer.toString())
                }
            }
            buffer.toString()
        }
        if (result.isBlank()) throw IllegalStateException("AI returned an empty vision response.")
        return result
    }

    companion object {
        /**
         * Incrementally extracts the value of "spokenReplyBn" (or "spokenReplyEn") from an
         * in-progress JSON stream so the user sees the real AI reply immediately before the
         * rest of the JSON payload finishes generating.
         */
        fun extractStreamingReplyField(partialJson: String, preferBangla: Boolean = true): String {
            val primaryKey = if (preferBangla) "\"spokenReplyBn\"" else "\"spokenReplyEn\""
            val secondaryKey = if (preferBangla) "\"spokenReplyEn\"" else "\"spokenReplyBn\""
            return extractJsonStringValue(partialJson, primaryKey)
                .ifBlank { extractJsonStringValue(partialJson, secondaryKey) }
        }

        private fun extractJsonStringValue(json: String, keyLiteral: String): String {
            val keyIdx = json.indexOf(keyLiteral)
            if (keyIdx < 0) return ""
            var i = keyIdx + keyLiteral.length
            while (i < json.length && (json[i] == ' ' || json[i] == '\t' || json[i] == '\n' || json[i] == '\r')) i++
            if (i >= json.length || json[i] != ':') return ""
            i++
            while (i < json.length && (json[i] == ' ' || json[i] == '\t' || json[i] == '\n' || json[i] == '\r')) i++
            if (i >= json.length || json[i] != '"') return ""
            i++
            val sb = StringBuilder()
            var escaped = false
            while (i < json.length) {
                val ch = json[i]
                if (escaped) {
                    when (ch) {
                        'n' -> sb.append('\n')
                        't' -> sb.append(' ')
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        else -> sb.append(ch)
                    }
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    break
                } else {
                    sb.append(ch)
                }
                i++
            }
            return sb.toString().trim()
        }
    }
}
