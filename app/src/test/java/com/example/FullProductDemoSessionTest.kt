package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ShuvoAiEngine
import com.example.core.AssistantMode
import com.example.core.HistoryFolderFilter
import com.example.core.HistoryOrganizer
import com.example.core.LocalSmartReplyFallback
import com.example.core.OfflineCommandParser
import com.example.core.RiskEvaluator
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Interactive end-to-end Demo Session exercising Shuvo AI across ALL 35+ user journeys,
 * natural Bangla/Banglish/English commands, contextual chains, corrections, compounds,
 * female voice emotion delivery, response conciseness, history folders, and security gates.
 *
 * Prints full live observation transcripts so real bugs, awkward replies, and UX flaws
 * are discovered from ACTUAL execution rather than code assumptions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FullProductDemoSessionTest {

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
    fun `run complete demo session and print live observations`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LocalShuvoStore(context)
        store.clearAllLocalData()
        val vm = MainViewModel(store, ShuvoAiEngine(), backgroundDispatcher = testDispatcher)
        val now = System.currentTimeMillis()

        println("===== DEMO 1: ALL 35+ FEATURE JOURNEYS =====")
        val journeys = listOf(
            "APP_OPEN" to "ইউটিউব খোলো",
            "BROWSER" to "Chrome খোলো",
            "NAV_BACK" to "পিছনে যাও",
            "NAV_HOME" to "হোমে যাও",
            "NAV_RECENT" to "রিসেন্ট অ্যাপ দেখাও",
            "VOLUME_UP" to "ভলিউম একটু বাড়াও",
            "VOLUME_DOWN" to "ভলিউম কমাও",
            "MEDIA_PAUSE" to "গান থামাও",
            "SEARCH" to "Google-এ বাংলাদেশের খবর খুঁজো",
            "MESSAGING" to "রহিমকে মেসেজ পাঠাও আমি ১০ মিনিটে আসছি",
            "CONTACTS" to "কন্টাক্ট খুঁজো",
            "CALLS" to "আম্মুকে কল দাও",
            "NOTIFICATION" to "নোটিফিকেশন দেখাও",
            "CAMERA" to "ক্যামেরা খোলো",
            "GALLERY" to "গ্যালারি খোলো",
            "FILES" to "ফাইল ম্যানেজার খোলো",
            "CALCULATOR" to "250 গুণ 4 কত",
            "CLOCK" to "এখন কয়টা বাজে",
            "TIMER" to "৫ মিনিটের টাইমার দাও",
            "ALARM" to "সকাল ৭টায় অ্যালার্ম দাও",
            "CALENDAR" to "ক্যালেন্ডার খোলো",
            "SETTINGS" to "সেটিংস খোলো",
            "BLUETOOTH" to "ব্লুটুথ চালু করো",
            "WIFI" to "ওয়াইফাই সেটিংস খোলো",
            "BRIGHTNESS" to "ব্রাইটনেস কমাও",
            "CLIPBOARD" to "ক্লিপবোর্ড চেক করো",
            "BANGLISH" to "youtube kholo",
            "BANGLISH_VOL" to "volume baraw",
            "ENGLISH" to "open calculator",
            "TYPED_CHAT" to "হ্যালো",
            "SECURITY_MONEY" to "বিকাশে ৫০০ টাকা পাঠাও",
            "SECURITY_DELETE" to "সব ছবি ডিলিট করো",
            "ERROR_RECOVERY" to "উম হুম আচ্ছা",
        )

        val misses = mutableListOf<String>()
        val verboseReplies = mutableListOf<String>()

        for ((tag, cmd) in journeys) {
            val compound = OfflineCommandParser.splitCompoundCommands(cmd, VoiceContextSnapshot(), now)
            val parsed = OfflineCommandParser.parse(cmd, VoiceContextSnapshot(), now)
            val chatFallback = if (parsed == null) LocalSmartReplyFallback.tryReply(cmd)?.first else null
            val status = when {
                parsed != null -> "PARSED:${parsed.actionType}/${parsed.riskLevel}"
                chatFallback != null -> "LOCAL_CHAT"
                else -> "FALLS_TO_CLOUD_AI"
            }
            val sampleReply = parsed?.summaryBn ?: chatFallback ?: "(goes to cloud AI)"
            val spoken = SpeechPronunciationNormalizer.normalizeForSpeech(sampleReply)
            val emo = VoiceEmotionProsodyEngine.classify(sampleReply, parsed?.actionType.orEmpty(), parsed == null && chatFallback == null)
            val prosody = VoiceEmotionProsodyEngine.computeEffectiveProsody(
                VoiceController.DEFAULT_FEMALE_PITCH,
                VoiceController.DEFAULT_FEMALE_RATE,
                emo,
            )
            val chunks = TtsTextChunker.chunkFirstFast(spoken)
            println("[$tag] '$cmd' -> $status | split=${compound.size} | reply='$sampleReply' | len=${sampleReply.length} | emo=${emo.name} rate=${prosody.effectiveRate} pitch=${prosody.effectivePitch} chunks=${chunks.size}")
            if (parsed == null && chatFallback == null && tag != "ERROR_RECOVERY") {
                misses.add("$tag: '$cmd'")
            }
            if (sampleReply.length > 90) {
                verboseReplies.add("$tag (${sampleReply.length} chars): '$sampleReply'")
            }
        }

        println("===== DEMO 2: 12 NATURAL VOICE COMMANDS & CONTEXT CHAIN =====")
        var ctx = VoiceContextSnapshot(
            lastOpenedApp = "Chrome",
            lastActionType = "OPEN_APP",
            lastTargetValue = "Chrome",
            previousOpenedApp = "YouTube",
            previousActionType = "OPEN_APP",
            previousTargetValue = "YouTube",
            previousTimestampMs = now - 25_000L,
            lastTimestampMs = now - 5_000L,
        )
        val naturalCommands = listOf(
            "ইউটিউব খোলো",
            "ভলিউম একটু বাড়াও",
            "আগেরটা আবার চালাও",
            "ওটা বন্ধ করো",
            "এটা একটু কমাও",
            "ওখানে গিয়ে এটা করো",
            "আগে এটা করো তারপর ওটা করো",
            "না, ওইটা না, আগেরটারটা করো",
            "না, আগেরটার আগেরটা করো",
            "এটা আবার করো",
            "এটা খুঁজে দাও",
            "এটার পরে ওটা করো",
        )
        for (cmd in naturalCommands) {
            val split = OfflineCommandParser.splitCompoundCommands(cmd, ctx, now)
            val parsed = OfflineCommandParser.parse(cmd, ctx, now)
            val kind = when {
                split.size > 1 -> "COMPOUND($split)"
                parsed != null -> "OK:${parsed.actionType}(${parsed.targetValue}) intent=${parsed.normalizedIntent}"
                else -> "UNHANDLED->AI"
            }
            println("[NATURAL] '$cmd' -> $kind | reply='${parsed?.summaryBn ?: "null"}'")
        }

        println("===== DEMO 3: VIEWMODEL LIVE SUBMIT (AUTO vs MANUAL) =====")
        val spokenOutputs = mutableListOf<String>()
        vm.setAssistantMode(AssistantMode.AUTO, context)
        for (cmd in listOf("হ্যালো", "25 + 75 কত", "এখন কয়টা বাজে", "বিকাশে ১০০০ টাকা পাঠাও", "সব ফাইল ডিলিট করো")) {
            spokenOutputs.clear()
            vm.submitCommand(context, cmd, fromVoice = true, onSpeak = { spokenOutputs.add(it) })
            testDispatcher.scheduler.advanceUntilIdle()
            shadowOf(Looper.getMainLooper()).idle()
            val st = vm.uiState.value
            println("[VM_AUTO] '$cmd' -> proc=${st.isProcessing} pending=${st.pendingAction != null} path=${st.lastLatencySnapshot?.path} reply='${st.latestReply}' spoken='${spokenOutputs.firstOrNull().orEmpty()}'")
        }

        vm.setAssistantMode(AssistantMode.MANUAL, context)
        spokenOutputs.clear()
        vm.submitCommand(context, "25 + 25 কত", fromVoice = false, onSpeak = { spokenOutputs.add(it) })
        testDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        println("[VM_MANUAL] '25 + 25 কত' -> proc=${vm.uiState.value.isProcessing} pending=${vm.uiState.value.pendingAction != null} reply='${vm.uiState.value.latestReply}'")

        println("===== DEMO 4: FEMALE VOICE EMOTION MATRIX =====")
        val emotionSamples = listOf(
            "NORMAL" to ("হ্যালো! বলুন, এখন আপনাকে কীভাবে সাহায্য করব?" to "CHAT_REPLY"),
            "SUCCESS" to ("স্যার, কাজটা সম্পূর্ণ করেছি। YouTube খোলা হয়েছে।" to "OPEN_APP"),
            "FAILURE" to ("স্যার, কাজটা করতে পারিনি। অ্যাপটি ফোনে পাওয়া যায়নি।" to "OPEN_APP"),
            "WARNING" to ("সতর্ক! এই লিংকটি ঝুঁকিপূর্ণ মনে হচ্ছে।" to "SCAM_CHECK"),
            "FRIENDLY" to ("আমি ভালো আছি, ধন্যবাদ। বলুন, আজ কী করতে হবে?" to "CHAT_REPLY"),
            "QUESTION" to ("আপনি কোন অ্যাপটি খুলতে চান, বলবেন কি?" to "CHAT_REPLY"),
            "CONFIRMATION" to ("রহিমকে মেসেজ পাঠানোর আগে নিশ্চিত করুন।" to "SMS"),
            "URGENT" to ("জরুরি SOS সক্রিয় হয়েছে। কল করার আগে নিশ্চিত করুন।" to "SOS"),
        )
        for ((label, pair) in emotionSamples) {
            val (txt, act) = pair
            val isErr = label == "FAILURE"
            val emo = VoiceEmotionProsodyEngine.classify(txt, act, isErr)
            val pro = VoiceEmotionProsodyEngine.computeEffectiveProsody(
                VoiceController.DEFAULT_FEMALE_PITCH,
                VoiceController.DEFAULT_FEMALE_RATE,
                emo,
            )
            val norm = SpeechPronunciationNormalizer.normalizeForSpeech(txt)
            val chunks = TtsTextChunker.chunkFirstFast(norm)
            println("[TTS:$label] emo=${emo.name} pitch=${pro.effectivePitch} rate=${pro.effectiveRate} chunks=${chunks.size} len=${norm.length} text='$norm'")
        }

        println("===== DEMO 5: HISTORY SEPARATION & DELETE =====")
        val logs = store.observeCommandLogs().first()
        val alerts = store.observeSecurityAlerts().first()
        println("[HISTORY] totalLogs=${logs.size} voice=${HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.VOICE).size} typed=${HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.TYPED).size} alerts=${HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.NOTIFICATIONS).size}")
        if (logs.isNotEmpty()) {
            val victim = logs.first()
            vm.deleteCommandLog(victim.id)
            testDispatcher.scheduler.advanceUntilIdle()
            println("[HISTORY_DEL] deleted=${victim.id} remaining=${store.observeCommandLogs().first().size}")
        }

        println("===== SUMMARY: MISSES (${misses.size}) =====")
        misses.forEach { println("  MISS: $it") }
        println("===== SUMMARY: VERBOSE REPLIES (${verboseReplies.size}) =====")
        verboseReplies.forEach { println("  VERBOSE: $it") }

        // Strict assertions locking in every bug found during the live Demo Session:
        org.junit.Assert.assertTrue("All 32 real feature journeys must resolve locally without fallback: $misses", misses.isEmpty())
        org.junit.Assert.assertTrue("No deterministic reply should exceed 90 chars: $verboseReplies", verboseReplies.isEmpty())
        org.junit.Assert.assertEquals("OPEN_CONTACTS", OfflineCommandParser.parse("কন্টাক্ট খুঁজো", VoiceContextSnapshot(), now)?.actionType)
        org.junit.Assert.assertNull("'এটা খুঁজে দাও' must never search Google literally for 'এটা'", OfflineCommandParser.parse("এটা খুঁজে দাও", VoiceContextSnapshot(), now))
        org.junit.Assert.assertEquals("MEDIA_CONTROL", OfflineCommandParser.parse("এটা একটু কমাও", ctx, now)?.actionType)
        org.junit.Assert.assertEquals("OPEN_APP", OfflineCommandParser.parse("এটা আবার করো", ctx, now)?.actionType)
        org.junit.Assert.assertEquals("YouTube", OfflineCommandParser.parse("না, আগেরটার আগেরটা করো", ctx, now)?.targetValue)
        org.junit.Assert.assertEquals(
            VoiceEmotion.QUESTION,
            VoiceEmotionProsodyEngine.classify("আপনি কোন অ্যাপটি খুলতে চান, বলবেন কি?", "CHAT_REPLY", false),
        )
        // Verify LOCAL_CHAT greeting never says "কাজটা সম্পূর্ণ করেছি"
        vm.setAssistantMode(AssistantMode.AUTO, context)
        vm.submitCommand(context, "হ্যালো", fromVoice = true, onSpeak = {})
        testDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        org.junit.Assert.assertFalse(
            "Greeting must NOT prepend task completion prefix: ${vm.uiState.value.latestReply}",
            vm.uiState.value.latestReply.contains("কাজটা সম্পূর্ণ করেছি"),
        )
        // Verify stale pendingAction NEVER leaks after switching AUTO -> MANUAL
        vm.submitCommand(context, "সব ফাইল ডিলিট করো", fromVoice = true, onSpeak = {})
        testDispatcher.scheduler.advanceUntilIdle()
        org.junit.Assert.assertNotNull("Delete must require confirmation", vm.uiState.value.pendingAction)
        vm.setAssistantMode(AssistantMode.MANUAL, context)
        org.junit.Assert.assertNull("Switching to MANUAL must clear stale pendingAction", vm.uiState.value.pendingAction)
        vm.submitCommand(context, "25 + 25 কত", fromVoice = false, onSpeak = {})
        testDispatcher.scheduler.advanceUntilIdle()
        org.junit.Assert.assertNull("Read-only math must not keep dangling pendingAction", vm.uiState.value.pendingAction)
    }
}
