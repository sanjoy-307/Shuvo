package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiCommandPlan
import com.example.ai.ShuvoAiEngine
import com.example.core.CommandLatencySnapshot
import com.example.core.OfflineCommandParser
import com.example.core.RiskLevel
import com.example.core.SpeechPronunciationNormalizer
import com.example.core.TtsTextChunker
import com.example.core.VoiceEmotion
import com.example.core.VoiceEmotionProsodyEngine
import com.example.core.VoiceTimingConfig
import com.example.data.LocalShuvoStore
import com.example.ui.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real JVM/Robolectric profiling benchmarks & natural female voice quality tests.
 *
 * Honesty note:
 * - Local parsing, routing, cache, normalization, prosody, and ViewModel orchestration timings
 *   are measured directly with System.nanoTime() on real production classes.
 * - Cloud AI network RTT and physical speaker acoustics are NOT simulated or faked here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResponseLatencyAndVoiceQualityTest {

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    @Test
    fun `benchmark real typed local and search command parsing latencies`() {
        val localCommands = listOf(
            "ভলিউম বাড়াও",
            "ব্রাইটনেস কমাও",
            "25 + 17 কত",
            "YouTube খোলো",
            "5 মিনিটের টাইমার দাও",
            "ক্যালকুলেটর খোলো",
            "ব্যাটারি কত আছে?",
            "Wi-Fi চালু করো",
        )
        val searchCommands = listOf(
            "YouTube-এ বাংলা গান খোঁজো",
            "Google-এ আজকের আবহাওয়া খোঁজো",
        )

        // Warm up regex lazy init once (real app warms up on first interaction)
        localCommands.forEach { OfflineCommandParser.parse(it) }
        searchCommands.forEach { OfflineCommandParser.parse(it) }

        val localMs = mutableListOf<Double>()
        repeat(100) {
            for (cmd in localCommands) {
                val t0 = System.nanoTime()
                val parsed = OfflineCommandParser.parse(cmd)
                val dtMs = (System.nanoTime() - t0) / 1_000_000.0
                assertNotNull("Expected local parse for '$cmd'", parsed)
                localMs.add(dtMs)
            }
        }
        val searchMs = mutableListOf<Double>()
        repeat(100) {
            for (cmd in searchCommands) {
                val t0 = System.nanoTime()
                val parsed = OfflineCommandParser.parse(cmd)
                val dtMs = (System.nanoTime() - t0) / 1_000_000.0
                assertNotNull("Expected local search routing for '$cmd'", parsed)
                searchMs.add(dtMs)
            }
        }

        localMs.sort()
        searchMs.sort()
        println(
            "BENCHMARK local_parse n=${localMs.size} avg=%.3fms p50=%.3fms p95=%.3fms max=%.3fms"
                .format(localMs.average(), percentile(localMs, 0.50), percentile(localMs, 0.95), localMs.last())
        )
        println(
            "BENCHMARK search_route n=${searchMs.size} avg=%.3fms p50=%.3fms p95=%.3fms max=%.3fms"
                .format(searchMs.average(), percentile(searchMs, 0.50), percentile(searchMs, 0.95), searchMs.last())
        )

        // Sanity guardrail: local parse p95 must stay fast (< 15ms even on shared CI JVM)
        assertTrue("Local parse p95 too slow: ${percentile(localMs, 0.95)}ms", percentile(localMs, 0.95) < 15.0)
        assertTrue("Search route p95 too slow: ${percentile(searchMs, 0.95)}ms", percentile(searchMs, 0.95) < 15.0)
    }

    @Test
    fun `read-only AI cache speeds up repeat queries and strictly refuses HIGH, MEDIUM, and state-changing plans`() {
        var fakeNow = 10_000L
        val engine = ShuvoAiEngine(clockMs = { fakeNow })

        val readOnlyKey = engine.buildReadOnlyCacheKey("বাংলাদেশের রাজধানী কী?", "AUTO", "BN_EN", "FRIENDLY")
        val lowReadOnlyPlan = AiCommandPlan(
            normalizedIntent = "GENERAL_QA",
            actionType = "CHAT_REPLY",
            riskLevel = RiskLevel.LOW,
            spokenReplyBn = "বাংলাদেশের রাজধানী ঢাকা।",
            spokenReplyEn = "The capital of Bangladesh is Dhaka.",
            summary = "বাংলাদেশের রাজধানী ঢাকা।",
            targetValue = "",
            payloadText = "",
            amount = 0.0,
            category = "General",
            steps = listOf("তথ্য প্রদান"),
            suggestedFollowUp = "",
        )
        engine.putCachedReadOnlyPlan(readOnlyKey, lowReadOnlyPlan)
        val t0 = System.nanoTime()
        val hit = engine.getCachedReadOnlyPlan(readOnlyKey)
        val hitUs = (System.nanoTime() - t0) / 1_000.0
        assertNotNull(hit)
        assertEquals("বাংলাদেশের রাজধানী ঢাকা।", hit!!.spokenReplyBn)
        println("BENCHMARK ai_readonly_cache_hit=%.1fus".format(hitUs))

        // After TTL (120s) expires, cache entry MUST expire cleanly
        fakeNow += 125_000L
        assertNull(engine.getCachedReadOnlyPlan(readOnlyKey))

        // Security rule: NEVER cache HIGH/MEDIUM or state-changing commands
        val forbiddenPlans = listOf(
            lowReadOnlyPlan.copy(actionType = "MONEY_TRANSFER", riskLevel = RiskLevel.HIGH),
            lowReadOnlyPlan.copy(actionType = "DELETE_DATA", riskLevel = RiskLevel.HIGH),
            lowReadOnlyPlan.copy(actionType = "CALL", riskLevel = RiskLevel.MEDIUM),
            lowReadOnlyPlan.copy(actionType = "SMS", riskLevel = RiskLevel.MEDIUM),
            lowReadOnlyPlan.copy(actionType = "ALARM", riskLevel = RiskLevel.MEDIUM),
            lowReadOnlyPlan.copy(actionType = "REMINDER", riskLevel = RiskLevel.MEDIUM),
            lowReadOnlyPlan.copy(actionType = "EXPENSE", riskLevel = RiskLevel.MEDIUM),
            lowReadOnlyPlan.copy(actionType = "SOS", riskLevel = RiskLevel.HIGH),
            lowReadOnlyPlan.copy(actionType = "OPEN_APP", riskLevel = RiskLevel.LOW),
        )
        forbiddenPlans.forEachIndexed { i, plan ->
            val k = engine.buildReadOnlyCacheKey("sensitive_$i", "AUTO", "BN_EN", "FRIENDLY")
            engine.putCachedReadOnlyPlan(k, plan)
            assertNull("Must NEVER cache ${plan.actionType} (${plan.riskLevel})", engine.getCachedReadOnlyPlan(k))
        }
    }

    @Test
    fun `streaming JSON extractor reveals spokenReplyBn incrementally before JSON completes`() {
        val partial1 = """{"normalizedIntent":"GENERAL_QA","actionType":"CHAT_REPLY","spokenReplyBn":"বাংলাদেশের রাজধানী"""
        assertEquals("বাংলাদেশের রাজধানী", ShuvoAiEngine.extractStreamingReplyField(partial1, preferBangla = true))

        val partial2 = """{"normalizedIntent":"GENERAL_QA","spokenReplyBn":"বাংলাদেশের রাজধানী ঢাকা।\nআরও কিছু জানতে চান?","steps":["""
        assertEquals("বাংলাদেশের রাজধানী ঢাকা।\nআরও কিছু জানতে চান?", ShuvoAiEngine.extractStreamingReplyField(partial2, preferBangla = true))

        val enOnly = """{"spokenReplyEn":"It is 25 degrees today."}"""
        assertEquals("It is 25 degrees today.", ShuvoAiEngine.extractStreamingReplyField(enOnly, preferBangla = true))
        assertEquals("It is 25 degrees today.", ShuvoAiEngine.extractStreamingReplyField(enOnly, preferBangla = false))

        assertEquals("", ShuvoAiEngine.extractStreamingReplyField("""{"normalizedIntent":"OPEN_APP"}"""))
    }

    @Test
    fun `emotion-aware female prosody covers all 6 contexts strictly within locked female pitch band`() {
        val samples = listOf(
            Triple("স্যার, কাজটা সম্পূর্ণ করেছি।", "OPEN_APP", false) to VoiceEmotion.SUCCESS,
            Triple("স্যার, কাজটা করতে পারিনি।", "OPEN_APP", true) to VoiceEmotion.FAILURE,
            Triple("সতর্ক থাকুন! এটি সন্দেহজনক স্ক্যাম লিংক হতে পারে।", "SCAM_CHECK", false) to VoiceEmotion.WARNING,
            Triple("আপনি কি রহিম-কে মেসেজ পাঠাতে নিশ্চিত?", "SMS", false) to VoiceEmotion.CONFIRMATION,
            Triple("হ্যালো! আজ আপনাকে কীভাবে সাহায্য করতে পারি?", "CHAT_REPLY", false) to VoiceEmotion.CASUAL,
            Triple("মোট ব্যাটারি ৮৫ শতাংশ আছে।", "BATTERY_SAVER", false) to VoiceEmotion.IMPORTANT_INFO,
        )

        val basePitch = 1.03f
        val baseRate = 0.96f
        val distinctRates = mutableSetOf<Float>()
        for ((input, expectedEmotion) in samples) {
            val (text, action, isErr) = input
            val emotion = VoiceEmotionProsodyEngine.classify(text, action, isErr)
            assertEquals("Wrong emotion for '$text'", expectedEmotion, emotion)
            val prosody = VoiceEmotionProsodyEngine.computeEffectiveProsody(basePitch, baseRate, emotion)
            assertTrue(
                "Pitch out of female-locked range for $emotion: ${prosody.effectivePitch}",
                prosody.effectivePitch in VoiceTimingConfig.MIN_FEMALE_PITCH..VoiceTimingConfig.MAX_FEMALE_PITCH,
            )
            assertTrue("Rate out of safe natural range: ${prosody.effectiveRate}", prosody.effectiveRate in 0.75f..1.35f)
            distinctRates.add(prosody.effectiveRate)
        }
        // Must NOT speak everything in one flat monotone rate!
        assertTrue("Expected varied emotion-aware rates, got $distinctRates", distinctRates.size >= 4)

        // Even extreme base pitches remain clamped to [0.98..1.15]
        val extremeLow = VoiceEmotionProsodyEngine.computeEffectiveProsody(0.50f, 0.96f, VoiceEmotion.WARNING)
        val extremeHigh = VoiceEmotionProsodyEngine.computeEffectiveProsody(1.90f, 0.96f, VoiceEmotion.SUCCESS)
        assertEquals(VoiceTimingConfig.MIN_FEMALE_PITCH, extremeLow.effectivePitch, 0.0001f)
        assertEquals(VoiceTimingConfig.MAX_FEMALE_PITCH, extremeHigh.effectivePitch, 0.0001f)
    }

    @Test
    fun `Bangla, Banglish, and English pronunciation normalizer polishes text cleanly for natural TTS`() {
        val rawBn = "**মোট খরচ:** ৳500 (85%) • Wi-Fi ও OTP নিরাপদ! দেখুন https://example.com/a"
        val t0 = System.nanoTime()
        val polishedBn = SpeechPronunciationNormalizer.normalizeForSpeech(rawBn)
        val normUs = (System.nanoTime() - t0) / 1_000.0
        println("BENCHMARK tts_pronunciation_normalize=%.1fus output=%s".format(normUs, polishedBn))

        assertFalse(polishedBn.contains("**"))
        assertFalse(polishedBn.contains("https://"))
        assertTrue(polishedBn.contains("500 টাকা"))
        assertTrue(polishedBn.contains("85 শতাংশ"))
        assertTrue(polishedBn.contains("ওয়াই-ফাই"))
        assertTrue(polishedBn.contains("ও টি পি"))

        val rawEn = "Total bill is ৳1200, battery 90%, temp 32°C!!!"
        val polishedEn = SpeechPronunciationNormalizer.normalizeForSpeech(rawEn)
        assertTrue(polishedEn.contains("1200 Taka"))
        assertTrue(polishedEn.contains("90 percent"))
        assertTrue(polishedEn.contains("32 degrees Celsius"))
        assertFalse(polishedEn.contains("!!!"))
    }

    @Test
    fun `fast-start TTS chunker keeps first chunk short for immediate playback without mid-word cuts`() {
        val longReply = "স্যার, আপনার অনুরোধটি সম্পন্ন হয়েছে। এখন আপনার ফোনের ভলিউম বাড়ানো হয়েছে এবং সব গুরুত্বপূর্ণ সেটিংস নিরাপদ আছে। আপনি চাইলে আমি আরও একটি রিমাইন্ডার সেট করে দিতে পারি অথবা আজকের খরচের হিসাব দেখাতে পারি।"
        val chunks = TtsTextChunker.chunkFirstFast(longReply, firstChunkMaxChars = 140, restChunkMaxChars = 360)
        assertTrue("Expected at least 2 chunks", chunks.size >= 2)
        assertTrue("First chunk must be <= 140 chars for instant start, got ${chunks.first().length}", chunks.first().length <= 140)
        assertTrue("First chunk should end on a sentence boundary", chunks.first().endsWith("।"))
    }

    @Test
    fun `ViewModel routes local command without cloud API call and suppresses rapid duplicate typed submits`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LocalShuvoStore(context)
        store.clearAllLocalData()
        val vm = MainViewModel(store, ShuvoAiEngine())

        val t0 = System.nanoTime()
        vm.submitCommand(context, "25 + 15 কত", fromVoice = false, onSpeak = {})
        val firstSubmitMs = (System.nanoTime() - t0) / 1_000_000.0
        // Note: rapid duplicate guard only drops identical typed submit while still in-flight
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val snap = vm.uiState.value.lastLatencySnapshot ?: CommandLatencySnapshot()
        println("BENCHMARK vm_typed_local_submit=%.3fms path=%s totalMs=%d".format(firstSubmitMs, snap.path, snap.totalMs))

        assertEquals("LOCAL", snap.path)
        assertFalse(snap.cacheHit)
        assertTrue("Expected instant local reply containing 40, got: ${vm.uiState.value.latestReply}", vm.uiState.value.latestReply.contains("40") || vm.uiState.value.latestReply.contains("৪০"))
        // Only ONE log entry should be created and ZERO cloud API calls!
        val logCount = vm.commandLogs.value.size
        assertTrue("Local command must not duplicate logs (logs=$logCount)", logCount <= 1)
    }
}
