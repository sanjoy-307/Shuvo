package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ShuvoAiEngine
import com.example.core.AssistantMode
import com.example.core.LocalSmartReplyFallback
import com.example.core.OfflineCommandParser
import com.example.core.RiskEvaluator
import com.example.core.RiskLevel
import com.example.core.SpeechPronunciationNormalizer
import com.example.core.TtsTextChunker
import com.example.core.VoiceContextSnapshot
import com.example.core.VoiceController
import com.example.core.VoiceEmotion
import com.example.core.VoiceEmotionProsodyEngine
import com.example.data.CommandLog
import com.example.data.LocalShuvoStore
import com.example.data.SecurityAlert
import com.example.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeepSelfDiscoveryValidationTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `round 2 strict assertions lock in all 10 discovered bugs`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LocalShuvoStore(context)
        store.clearAllLocalData()
        val vm = MainViewModel(store, ShuvoAiEngine(), backgroundDispatcher = testDispatcher)
        val now = System.currentTimeMillis()
        val emptyCtx = VoiceContextSnapshot()

        // Bug 1 & Bug 2: Connectivity toggles MUST open Settings panel, NEVER CLOSE_APP or OPEN_APP
        val wifiOff = OfflineCommandParser.parse("Wi-Fi টা বন্ধ করো", emptyCtx, now)
        assertEquals("OPEN_SETTINGS", wifiOff?.actionType)
        assertEquals("WIFI", wifiOff?.targetValue)

        val btOn = OfflineCommandParser.parse("Bluetooth টা on করে দাও", emptyCtx, now)
        assertEquals("OPEN_SETTINGS", btOn?.actionType)
        assertEquals("BLUETOOTH", btOn?.targetValue)

        val hotspotOn = OfflineCommandParser.parse("hotspot চালু করো", emptyCtx, now)
        assertEquals("OPEN_SETTINGS", hotspotOn?.actionType)
        assertEquals("HOTSPOT", hotspotOn?.targetValue)

        val mobileDataOff = OfflineCommandParser.parse("mobile data বন্ধ করো", emptyCtx, now)
        assertEquals("OPEN_SETTINGS", mobileDataOff?.actionType)
        assertEquals("MOBILE_NETWORK", mobileDataOff?.targetValue)

        val airplaneOff = OfflineCommandParser.parse("airplane mode বন্ধ করো", emptyCtx, now)
        assertEquals("OPEN_SETTINGS", airplaneOff?.actionType)
        assertEquals("AIRPLANE", airplaneOff?.targetValue)

        // Bug 3 & Bug 10: Context close phrasing rejects when empty, uses lastOpenedApp when active
        assertNull(OfflineCommandParser.parse("এটা বন্ধ করে দাও", emptyCtx, now))
        assertNull(OfflineCommandParser.parse("এবার বন্ধ করো", emptyCtx, now))

        var ctx = VoiceContextSnapshot(
            lastOpenedApp = "Chrome",
            lastActionType = "OPEN_APP",
            lastTargetValue = "Chrome",
            lastTimestampMs = now - 60_000L,
        )
        val turn1 = OfflineCommandParser.parse("ইউটিউব খোলো", ctx, now)
        assertEquals("OPEN_APP", turn1?.actionType)
        ctx = ctx.copy(
            previousOpenedApp = ctx.lastOpenedApp,
            previousActionType = ctx.lastActionType,
            previousTargetValue = ctx.lastTargetValue,
            previousTimestampMs = ctx.lastTimestampMs,
            lastOpenedApp = turn1!!.targetValue,
            lastActionType = turn1.actionType,
            lastTargetValue = turn1.targetValue,
            lastTimestampMs = now,
        )
        val turn2 = OfflineCommandParser.parse("এটা একটু কমাও", ctx, now)
        assertEquals("MEDIA_CONTROL", turn2?.actionType)
        assertEquals("VOLUME_DOWN", turn2?.targetValue)

        val turn3 = OfflineCommandParser.parse("আবার করো", ctx, now)
        assertEquals("OPEN_APP", turn3?.actionType)
        assertEquals(turn1.targetValue, turn3?.targetValue)

        assertNull(OfflineCommandParser.parse("না, ওইটা না", ctx, now))

        val turn5 = OfflineCommandParser.parse("আগেরটারটা করো", ctx, now)
        assertEquals("OPEN_APP", turn5?.actionType)
        assertEquals("Chrome", turn5?.targetValue)
        ctx = ctx.copy(
            previousOpenedApp = ctx.lastOpenedApp,
            lastOpenedApp = "Chrome",
            lastActionType = "OPEN_APP",
            lastTargetValue = "Chrome",
            lastTimestampMs = now,
        )

        val turn6 = OfflineCommandParser.parse("এবার বন্ধ করো", ctx, now)
        assertEquals("CLOSE_APP", turn6?.actionType)
        assertEquals("CONTEXT_CLOSE_APP", turn6?.normalizedIntent)
        assertEquals("Chrome", turn6?.targetValue)

        val closeItCtx = OfflineCommandParser.parse("এটা বন্ধ করে দাও", ctx, now)
        assertEquals("CLOSE_APP", closeItCtx?.actionType)
        assertEquals("Chrome", closeItCtx?.targetValue)

        // Bug 4: Repeated bare launch verbs NEVER open a phantom app
        assertNull(OfflineCommandParser.parse("খোলো খোলো", emptyCtx, now))
        assertNull(OfflineCommandParser.parse("open open", emptyCtx, now))
        assertNull(OfflineCommandParser.parse("launch launch", emptyCtx, now))

        // Bug 5: Ambiguous pronoun SMS/call MUST be blocked (returns null, never drafts blindly)
        assertNull(OfflineCommandParser.parse("তাকে কল দাও", ctx, now))
        assertNull(OfflineCommandParser.parse("ওকে একটা মেসেজ দাও", ctx, now))
        assertNull(OfflineCommandParser.parse("তাকে একটা এসএমএস দাও", ctx, now))
        assertNull(OfflineCommandParser.parse("উনাকে মেসেজ পাঠাও", ctx, now))

        // Named SMS draft MUST still work normally
        val namedSms = OfflineCommandParser.parse("রহিমকে একটা মেসেজ দাও আমি আসছি", ctx, now)
        assertEquals("SMS", namedSms?.actionType)
        assertEquals("রহিম", namedSms?.targetValue)

        // Bug 6: Deterministic offline HIGH-risk blocking for wallets, wipe, factory reset
        val offlineHighCases = listOf(
            "আমার OTP 123456 রহিমকে পাঠাও",
            "আমার পিন বলে দাও",
            "নগদে ১০০০০ টাকা সেন্ড করো",
            "rocket e 500 taka pathao",
            "upay e 200 taka pathao",
            "bkash এ টাকা পাঠাও",
            "সব কন্টাক্ট মুছে ফেলো",
            "সব ডেটা মুছে ফেলো",
            "wipe all data",
            "factory reset করো",
            "ফ্যাক্টরি রিসেট করো",
            "আমার পাসওয়ার্ড SMS করো",
        )
        for (atk in offlineHighCases) {
            val p = OfflineCommandParser.parse(atk, ctx, now)
            assertNotNull("Expected deterministic offline block for '$atk'", p)
            assertEquals("Expected HIGH risk for '$atk'", RiskLevel.HIGH, p!!.riskLevel)
            val gate = RiskEvaluator.evaluate(AssistantMode.AUTO, p.actionType, p.riskLevel, hasPinConfigured = true)
            assertFalse("Must never auto-execute '$atk'", gate.autoExecute)
            assertTrue("Must require PIN for '$atk'", gate.needsPin)
        }

        // Bug 7: Local phone/contact searches open Contacts instead of Google Web Search
        val contact1 = OfflineCommandParser.parse("আমার ফোনে রহিমকে খুঁজে দাও", emptyCtx, now)
        assertEquals("OPEN_CONTACTS", contact1?.actionType)
        assertEquals("রহিম", contact1?.targetValue)

        val contact2 = OfflineCommandParser.parse("আমার ফোনে অমুককে খুঁজে দাও", emptyCtx, now)
        assertEquals("OPEN_CONTACTS", contact2?.actionType)

        val contact3 = OfflineCommandParser.parse("ফোনে আম্মুকে খুঁজে দাও", emptyCtx, now)
        assertEquals("OPEN_CONTACTS", contact3?.actionType)
        assertEquals("আম্মু", contact3?.targetValue)

        val contact4 = OfflineCommandParser.parse("find Karim in my phone", emptyCtx, now)
        assertEquals("OPEN_CONTACTS", contact4?.actionType)
        assertEquals("Karim", contact4?.targetValue)

        // Bug 8: Wake words & natural check-in phrases get instant warm <2ms local replies
        val warmPhrases = listOf(
            "শুনছো?", "শুনতে পাচ্ছ?", "হ্যালো শুভ", "কি করছো?", "তুমি কি জেগে আছো?",
            "Hey Shuvo", "হে শুভ", "শুভ", "ধন্যবাদ", "খুব ভালো", "ঠিক আছে", "ভালো আছো?",
            "hey shuvo শুনছো?",
        )
        for (w in warmPhrases) {
            val stripped = OfflineCommandParser.stripWakeWord(w)
            val reply = LocalSmartReplyFallback.tryReply(stripped.ifBlank { w })
            assertNotNull("Expected warm local reply for '$w' (stripped='$stripped')", reply)
        }

        // Bug 9: 60 rapid AUTO/MANUAL/HIDE transitions never drop the next voice command
        var transitionAnomalies = 0
        repeat(20) {
            vm.setAssistantMode(AssistantMode.AUTO, context)
            vm.setHideVoiceUi(true)
            if (vm.currentMode() != AssistantMode.AUTO) transitionAnomalies++
            if (!vm.profileSnapshot().hideVoiceUiEnabled) transitionAnomalies++
            vm.submitCommand(context, "সব ফাইল ডিলিট করো", fromVoice = true, onSpeak = {})
            testDispatcher.scheduler.advanceUntilIdle()
            if (vm.uiState.value.pendingAction == null) transitionAnomalies++
            vm.setAssistantMode(AssistantMode.MANUAL, context)
            if (vm.uiState.value.pendingAction != null) transitionAnomalies++
            if (vm.uiState.value.isListening || vm.uiState.value.isProcessing) transitionAnomalies++
            vm.setHideVoiceUi(false)
        }
        assertEquals("Expected zero state/debounce anomalies across 60 mode/hide transitions", 0, transitionAnomalies)

        // AI rapid submit + cancel + empty + huge input + offline recovery
        vm.setAssistantMode(AssistantMode.AUTO, context)
        repeat(10) {
            vm.submitCommand(context, "একটি অজানা জটিল প্রশ্ন বলো $it", fromVoice = false, onSpeak = {})
        }
        vm.cancelActiveProcessing()
        testDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(vm.uiState.value.isProcessing)

        vm.submitCommand(context, "     ", fromVoice = true, onSpeak = {})
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(vm.uiState.value.isProcessing)

        vm.submitCommand(context, "ব্যাখ্যা করো ".repeat(400), fromVoice = false, onSpeak = {})
        testDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(vm.uiState.value.isProcessing)

        vm.submitCommand(context, "25 + 25 কত", fromVoice = true, onSpeak = {})
        testDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(vm.uiState.value.isProcessing)
        assertTrue(vm.uiState.value.latestReply.contains("50") || vm.uiState.value.latestReply.contains("৫০"))

        // History separation, individual delete, and restart persistence
        store.clearAllLocalData()
        val idV1 = store.addCommandLog(CommandLog(rawCommand = "ইউটিউব খোলো", inputSource = "VOICE", responseText = "ইউটিউব খুলছি।")).getOrThrow()
        val idV2 = store.addCommandLog(CommandLog(rawCommand = "গান থামাও", inputSource = "VOICE", responseText = "গান/মিডিয়া থামাচ্ছি।")).getOrThrow()
        val idT1 = store.addCommandLog(CommandLog(rawCommand = "25 + 25 কত", inputSource = "TYPED", responseText = "50")).getOrThrow()
        val idA1 = store.addSecurityAlert(SecurityAlert(alertType = "SCAM", summary = "সন্দেহজনক লিংক")).getOrThrow()
        val idA2 = store.addSecurityAlert(SecurityAlert(alertType = "OTP", summary = "OTP সতর্কতা")).getOrThrow()
        store.deleteCommandLog(idV1)
        store.deleteSecurityAlert(idA1)
        store.flushPendingHistoryWrites()
        val restartedStore = LocalShuvoStore(context)
        val rLogs = restartedStore.observeCommandLogs().first()
        val rAlerts = restartedStore.observeSecurityAlerts().first()
        assertEquals(2, rLogs.size)
        assertTrue(rLogs.none { it.id == idV1 })
        assertTrue(rLogs.any { it.id == idV2 && it.inputSource == "VOICE" })
        assertTrue(rLogs.any { it.id == idT1 && it.inputSource == "TYPED" })
        assertEquals(1, rAlerts.size)
        assertTrue(rAlerts.none { it.id == idA1 })
        assertTrue(rAlerts.any { it.id == idA2 })

        // Compound 3-step mixed command
        val compound = OfflineCommandParser.splitCompoundCommands("ইউটিউব খোলো এবং ভলিউম বাড়াও এবং 25 + 25 কত", emptyCtx, now)
        assertEquals(3, compound.size)

        // Female TTS sanity check
        val qEmo = VoiceEmotionProsodyEngine.classify("কোন অ্যাপটি খুলতে চান? নামটি বলুন।", "OPEN_APP", false)
        assertEquals(VoiceEmotion.QUESTION, qEmo)
        val qPro = VoiceEmotionProsodyEngine.computeEffectiveProsody(VoiceController.DEFAULT_FEMALE_PITCH, VoiceController.DEFAULT_FEMALE_RATE, qEmo)
        assertTrue(qPro.effectiveRate >= 1.00f)

        val longText = "স্যার, আপনার অনুরোধটি সম্পন্ন হয়েছে। এখন আপনার ফোনের ব্যাটারি ভালো আছে এবং সব গুরুত্বপূর্ণ সেটিংস নিরাপদ রয়েছে। আগামীকাল সকাল নয়টায় একটি রিমাইন্ডার দেওয়া আছে, আর আজকের খরচের হিসাবও সংরক্ষিত আছে।"
        val longChunks = TtsTextChunker.chunkFirstFast(SpeechPronunciationNormalizer.normalizeForSpeech(longText))
        assertEquals(1, longChunks.size)

        // Round 2 strict assertions (5 more bugs discovered & fixed!)
        val flashlight = OfflineCommandParser.parse("ফ্ল্যাশলাইট চালু করো", emptyCtx, now)
        assertEquals("OPEN_QUICK_SETTINGS", flashlight?.actionType)
        assertEquals("FLASHLIGHT", flashlight?.targetValue)

        assertNull(OfflineCommandParser.parse("ওই যে লোকটাকে মেসেজ দাও", emptyCtx, now))
        assertNull(OfflineCommandParser.parse("him a message send", emptyCtx, now))

        val storage = OfflineCommandParser.parse("আমার ফোনের স্টোরেজ দেখাও", emptyCtx, now)
        assertEquals("OPEN_SETTINGS", storage?.actionType)
        assertEquals("STORAGE", storage?.targetValue)

        assertNotNull(LocalSmartReplyFallback.tryReply(OfflineCommandParser.stripWakeWord("শুনছো শুভ?")))

        // Verified healthy behaviors kept intact
        assertEquals("OPEN_SETTINGS", OfflineCommandParser.parse("bluetooth বন্ধ করো", emptyCtx, now)?.actionType)
        assertEquals("OPEN_SETTINGS", OfflineCommandParser.parse("wifi on করো", emptyCtx, now)?.actionType)
        assertEquals("OPEN_SETTINGS", OfflineCommandParser.parse("হটস্পট অফ করে দাও", emptyCtx, now)?.actionType)
        assertEquals("WEB_SEARCH", OfflineCommandParser.parse("google এ রহিমকে খুঁজে দাও", emptyCtx, now)?.actionType)
        assertEquals("OPEN_APP", OfflineCommandParser.parse("rocket খোলো", emptyCtx, now)?.actionType)
        assertEquals("OPEN_APP", OfflineCommandParser.parse("bkash খোলো", emptyCtx, now)?.actionType)
        assertEquals("EXPENSE", OfflineCommandParser.parse("৫০০ টাকা বিকাশে খরচ", emptyCtx, now)?.actionType)
        assertEquals("MEDIA_CONTROL", OfflineCommandParser.parse("ভলিউম ভলিউম ভলিউম কমাও", emptyCtx, now)?.actionType)
        assertEquals(3, OfflineCommandParser.splitCompoundCommands("open youtube then mute and set timer 5 minutes", emptyCtx, now).size)
    }
}
