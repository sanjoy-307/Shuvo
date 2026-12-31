package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ShuvoAiEngine
import com.example.core.AssistantMode
import com.example.core.HistoryDisplayItem
import com.example.core.HistoryFolderFilter
import com.example.core.HistoryOrganizer
import com.example.core.SpeechPronunciationNormalizer
import com.example.core.VoiceEmotion
import com.example.core.VoiceEmotionProsodyEngine
import com.example.core.VoiceTimingConfig
import com.example.data.CommandLog
import com.example.data.LocalShuvoStore
import com.example.data.SecurityAlert
import com.example.ui.AppTab
import com.example.ui.MainViewModel
import com.example.widget.ShuvoVoiceWidgetProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MasterProactiveAuditRegressionTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        context.getSharedPreferences("shuvo_ai_local_store", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun commandLog_persistsVoiceTypedSourceResponseAndTimestampAcrossRestart() = runBlocking {
        val store1 = LocalShuvoStore(context)
        val tsVoice = 1_760_000_100_000L
        val tsTyped = 1_760_000_200_000L

        val voiceId = store1.addCommandLog(
            CommandLog(
                rawCommand = "ইউটিউব খোলো",
                actionType = "OPEN_APP",
                inputSource = "VOICE",
                responseText = "ইউটিউব খোলা হয়েছে",
                timestampMs = tsVoice,
            )
        ).getOrThrow()
        store1.addCommandLog(
            CommandLog(
                rawCommand = "ব্যাটারি কত?",
                actionType = "BATTERY_SAVER",
                inputSource = "TYPED",
                responseText = "ব্যাটারি ৮৫%",
                timestampMs = tsTyped,
            )
        ).getOrThrow()
        store1.updateCommandStatus(voiceId, "COMPLETED", "YouTube চালু", "স্যার, কাজটা সম্পূর্ণ করেছি। YouTube চালু।")

        // Flush async FIFO history writer, then simulate app restart with a brand new store instance
        store1.flushPendingHistoryWrites()
        val store2 = LocalShuvoStore(context)
        val reloaded = store2.observeCommandLogs().first()
        assertEquals(2, reloaded.size)
        val voice = reloaded.first { it.inputSource == "VOICE" }
        val typed = reloaded.first { it.inputSource == "TYPED" }
        assertEquals(tsVoice, voice.timestampMs)
        assertEquals("স্যার, কাজটা সম্পূর্ণ করেছি। YouTube চালু।", voice.responseText)
        assertEquals("COMPLETED", voice.status)
        assertEquals(tsTyped, typed.timestampMs)
        assertEquals("ব্যাটারি ৮৫%", typed.responseText)
    }

    @Test
    fun securityAlerts_persistTimestampAndCanClearIndependentlyOfCommands() = runBlocking {
        val store = LocalShuvoStore(context)
        val alertTs = 1_760_000_500_000L
        store.addCommandLog(CommandLog(rawCommand = "hello", inputSource = "TYPED", responseText = "hi"))
        store.addSecurityAlert(
            SecurityAlert(
                alertType = "SCAM_LINK",
                severity = "HIGH",
                summary = "সন্দেহজনক ফিশিং লিংক ধরা পড়েছে",
                sourceText = "http://fake-bank.example",
                timestampMs = alertTs,
            )
        )
        val reloaded = LocalShuvoStore(context)
        assertEquals(alertTs, reloaded.observeSecurityAlerts().first().first().timestampMs)

        reloaded.clearSecurityAlertsOnly()
        assertTrue(reloaded.observeSecurityAlerts().first().isEmpty())
        assertEquals(1, reloaded.observeCommandLogs().first().size)
    }

    @Test
    fun historyOrganizer_separatesFoldersSearchesAndGroupsByDate() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 27, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayMs = nowCal.timeInMillis
        val yesterdayMs = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        val olderMs = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -5) }.timeInMillis

        val logs = listOf(
            CommandLog(id = "1", rawCommand = "YouTube খোলো", inputSource = "VOICE", responseText = "খোলা হয়েছে", timestampMs = todayMs),
            CommandLog(id = "2", rawCommand = "আজকের খরচ", inputSource = "TYPED", responseText = "মোট ৫০০ টাকা", timestampMs = yesterdayMs),
        )
        val alerts = listOf(
            SecurityAlert(id = "a1", summary = "স্ক্যাম সতর্কতা", sourceText = "OTP", timestampMs = olderMs),
        )

        val voiceOnly = HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.VOICE)
        assertEquals(1, voiceOnly.size)
        assertTrue(voiceOnly.first() is HistoryDisplayItem.CommandEntry)
        assertEquals("1", (voiceOnly.first() as HistoryDisplayItem.CommandEntry).log.id)

        val typedOnly = HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.TYPED)
        assertEquals(1, typedOnly.size)
        assertEquals("2", (typedOnly.first() as HistoryDisplayItem.CommandEntry).log.id)

        val notifOnly = HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.NOTIFICATIONS)
        assertEquals(1, notifOnly.size)
        assertTrue(notifOnly.first() is HistoryDisplayItem.AlertEntry)

        val searchHit = HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.ALL, "খরচ")
        assertEquals(1, searchHit.size)

        val allGrouped = HistoryOrganizer.groupByDate(
            HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.ALL),
            nowMs = todayMs,
        )
        assertEquals(3, allGrouped.size)
        assertEquals("আজ", allGrouped[0].dateLabelBn)
        assertEquals("গতকাল", allGrouped[1].dateLabelBn)
        assertFalse(allGrouped[2].dateLabelBn.isBlank())
        assertFalse(HistoryOrganizer.formatTimeLabel(todayMs) == "--:--")
    }

    @Test
    fun widgetToggleAutoToManual_updatesModeCleanlyAndNeverLeaks() = runBlocking {
        val store = LocalShuvoStore(context)
        store.updateProfileFields(mapOf("assistantMode" to "AUTO"))
        val provider = ShuvoVoiceWidgetProvider()
        provider.onReceive(context, Intent(ShuvoVoiceWidgetProvider.ACTION_TOGGLE_MODE))
        assertEquals("MANUAL", LocalShuvoStore(context).observeProfile().first()?.assistantMode)
        provider.onReceive(context, Intent(ShuvoVoiceWidgetProvider.ACTION_TOGGLE_MODE))
        assertEquals("AUTO", LocalShuvoStore(context).observeProfile().first()?.assistantMode)
    }

    @Test
    fun setAssistantModeManual_clearsPendingVoiceAndProcessingStateAcrossRepeatedSwitches() {
        val store = LocalShuvoStore(context)
        val vm = MainViewModel(store, ShuvoAiEngine(isCloudConfigured = { false }, isNetworkAvailable = { false }))
        repeat(3) {
            vm.setAssistantMode(AssistantMode.AUTO, context)
            vm.setListening(true)
            vm.setAssistantMode(AssistantMode.MANUAL, context)
            assertEquals(AssistantMode.MANUAL, vm.currentMode())
            assertFalse(vm.uiState.value.isListening)
            assertFalse(vm.uiState.value.isProcessing)
            assertTrue(vm.uiState.value.pendingPatienceCommand.isBlank())
            assertTrue(vm.uiState.value.lastDiagnosticLine.contains("MANUAL"))
        }
    }

    @Test
    fun liveVoiceAndTypedCommands_recordExactInputSourceAndRunVoiceContextPipeline() = runBlocking {
        val store = LocalShuvoStore(context)
        val vm = MainViewModel(store, ShuvoAiEngine(isCloudConfigured = { false }, isNetworkAvailable = { false }))

        vm.submitCommand(
            context = context,
            rawInput = "এখন কয়টা বাজে?",
            fromVoice = true,
            activePackageOverride = "com.google.android.youtube",
            onSpeak = {},
        )
        // Wait briefly for coroutine on main/immediate dispatcher
        Thread.sleep(250)
        assertEquals("youtube", vm.uiState.value.activeAppContextKey)
        assertEquals(AppTab.entries.map { it.route }, listOf("home", "history", "tools", "security"))

        vm.submitCommand(
            context = context,
            rawInput = "25 + 15 কত?",
            fromVoice = false,
            onSpeak = {},
        )
        Thread.sleep(250)
        val logs = store.observeCommandLogs().first()
        assertTrue(logs.any { it.inputSource == "VOICE" })
        assertTrue(logs.any { it.inputSource == "TYPED" })
    }

    @Test
    fun naturalFemaleVoiceProsody_normalizesClockUnitsEmojiAndLocksPitchBand() {
        val spoken = SpeechPronunciationNormalizer.normalizeForSpeech("এখন 9:30 PM ✨ দূরত্ব 5 km, ওজন 2 kg, তাপমাত্রা 98°F")
        assertTrue("Expected natural Bangla time, got: $spoken", spoken.contains("রাত 9 টা 30 মিনিট"))
        assertTrue(spoken.contains("কিলোমিটার"))
        assertTrue(spoken.contains("কেজি"))
        assertTrue(spoken.contains("ফারেনহাইট"))
        assertFalse(spoken.contains("✨"))

        val samples = listOf(
            Triple("সতর্ক! স্ক্যাম লিংক পাওয়া গেছে", "SCAM_CHECK", false) to VoiceEmotion.WARNING,
            Triple("দুঃখিত, কাজটি করা যায়নি", "OPEN_APP", true) to VoiceEmotion.FAILURE,
            Triple("স্যার, কাজটা সম্পূর্ণ করেছি। YouTube খোলা হয়েছে।", "OPEN_APP", false) to VoiceEmotion.SUCCESS,
            Triple("আপনি কি এটি নিশ্চিত করতে চান?", "SMS", false) to VoiceEmotion.CONFIRMATION,
            Triple("এখন রাত ৯টা", "DATE_TIME_INFO", false) to VoiceEmotion.IMPORTANT_INFO,
        )
        samples.forEach { (input, expected) ->
            val emotion = VoiceEmotionProsodyEngine.classify(input.first, input.second, input.third)
            assertEquals(expected, emotion)
            val prosody = VoiceEmotionProsodyEngine.computeEffectiveProsody(1.03f, 1.0f, emotion)
            assertTrue(
                "Pitch ${prosody.effectivePitch} escaped female band",
                prosody.effectivePitch in VoiceTimingConfig.MIN_FEMALE_PITCH..VoiceTimingConfig.MAX_FEMALE_PITCH,
            )
        }
    }
}
