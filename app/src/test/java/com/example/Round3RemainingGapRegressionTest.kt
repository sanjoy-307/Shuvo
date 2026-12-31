package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ShuvoAiEngine
import com.example.core.AssistantMode
import com.example.core.HistoryFolderFilter
import com.example.core.HistoryOrganizer
import com.example.core.OfflineCommandParser
import com.example.core.TtsTextChunker
import com.example.core.VoiceContextSnapshot
import com.example.core.VoiceController
import com.example.core.VoiceEmotion
import com.example.core.VoiceEmotionProsodyEngine
import com.example.core.VoiceTimingConfig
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
class Round3RemainingGapRegressionTest {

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
    fun `female TTS defaults and emotion prosody avoid sluggish robotic pacing`() {
        assertTrue(
            "Default female rate should be lively conversational (>= 1.02f), was ${VoiceController.DEFAULT_FEMALE_RATE}",
            VoiceController.DEFAULT_FEMALE_RATE >= 1.02f,
        )
        assertTrue(
            "Default female pitch must stay inside natural female band",
            VoiceController.DEFAULT_FEMALE_PITCH in VoiceTimingConfig.MIN_FEMALE_PITCH..VoiceTimingConfig.MAX_FEMALE_PITCH,
        )

        val rates = VoiceEmotion.entries.map { emotion ->
            val prosody = VoiceEmotionProsodyEngine.computeEffectiveProsody(
                basePitch = VoiceController.DEFAULT_FEMALE_PITCH,
                baseRate = VoiceController.DEFAULT_FEMALE_RATE,
                emotion = emotion,
            )
            assertTrue(
                "Pitch escaped female band for $emotion: ${prosody.effectivePitch}",
                prosody.effectivePitch in VoiceTimingConfig.MIN_FEMALE_PITCH..VoiceTimingConfig.MAX_FEMALE_PITCH,
            )
            assertTrue(
                "Rate dropped sluggish (< 0.99f) for $emotion: ${prosody.effectiveRate}",
                prosody.effectiveRate >= 0.99f,
            )
            prosody.effectiveRate
        }.toSet()

        assertTrue("Expected at least 5 distinct emotion-aware rates, got $rates", rates.size >= 5)
    }

    @Test
    fun `TTS fast-start chunker does not chop short comma sentences mid-breath`() {
        val commaSentence = "স্যার, আপনার আজকের রিমাইন্ডার সেট করা হয়েছে, এবং সব খরচ নিরাপদে সংরক্ষিত আছে।"
        val chunks = TtsTextChunker.chunkFirstFast(commaSentence)
        assertEquals("Short/medium comma sentence must play in one smooth chunk", 1, chunks.size)

        val multiSentence = "স্যার, আপনার অনুরোধটি সম্পন্ন হয়েছে, সব ঠিক আছে। " +
            "আপনার ফোনের ব্যাটারি ভালো অবস্থায় আছে, তাই চিন্তার কোনো কারণ নেই। " +
            "আগামীকাল সকাল নয়টায় একটি রিমাইন্ডার দেওয়া আছে, এবং আপনার মাসিক খরচের হিসাবও প্রস্তুত রয়েছে।"
        val multiChunks = TtsTextChunker.chunkFirstFast(multiSentence, firstChunkMaxChars = 200)
        assertTrue("Long multi-sentence reply should split cleanly on sentence boundary", multiChunks.size >= 2)
        assertTrue("First chunk must end at full sentence '।', got: '${multiChunks.first()}'", multiChunks.first().endsWith("।"))
    }

    @Test
    fun `individual history delete removes only selected command or alert and keeps folders separated`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LocalShuvoStore(context)
        store.clearAllLocalData()
        val vm = MainViewModel(store, ShuvoAiEngine(), backgroundDispatcher = testDispatcher)

        val voiceId1 = store.addCommandLog(
            CommandLog(rawCommand = "ইউটিউব খোলো", inputSource = "VOICE", responseText = "YouTube খোলা হয়েছে।")
        ).getOrThrow()
        val voiceId2 = store.addCommandLog(
            CommandLog(rawCommand = "ভলিউম বাড়াও", inputSource = "VOICE", responseText = "ভলিউম বাড়ানো হয়েছে।")
        ).getOrThrow()
        val typedId = store.addCommandLog(
            CommandLog(rawCommand = "25 + 25 কত", inputSource = "TYPED", responseText = "উত্তর: 50")
        ).getOrThrow()
        val alertId1 = store.addSecurityAlert(
            SecurityAlert(alertType = "SCAM", summary = "সন্দেহজনক লিংক শনাক্ত", sourceText = "http://bad.test")
        ).getOrThrow()
        val alertId2 = store.addSecurityAlert(
            SecurityAlert(alertType = "PIN", summary = "ভুল পিন সতর্কতা", sourceText = "PIN")
        ).getOrThrow()

        // Delete one voice command & one alert via ViewModel
        vm.deleteCommandLog(voiceId1)
        vm.deleteSecurityAlert(alertId1)
        testDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        val logs = store.observeCommandLogs().first()
        val alerts = store.observeSecurityAlerts().first()
        assertFalse(logs.any { it.id == voiceId1 })
        assertTrue(logs.any { it.id == voiceId2 })
        assertTrue(logs.any { it.id == typedId })
        assertFalse(alerts.any { it.id == alertId1 })
        assertTrue(alerts.any { it.id == alertId2 })

        // Verify strict folder separation
        val voiceFolder = HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.VOICE)
        val typedFolder = HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.TYPED)
        val notifFolder = HistoryOrganizer.filterItems(logs, alerts, HistoryFolderFilter.NOTIFICATIONS)
        assertEquals(1, voiceFolder.size)
        assertEquals(1, typedFolder.size)
        assertEquals(1, notifFolder.size)
    }

    @Test
    fun `contextual revert phrases resolve previous safe app and reject empty stale or missing previous context`() {
        val now = 1_750_000_000_000L
        val richCtx = VoiceContextSnapshot(
            lastOpenedApp = "Chrome",
            lastActionType = "OPEN_APP",
            lastTargetValue = "Chrome",
            previousOpenedApp = "YouTube",
            previousActionType = "OPEN_APP",
            previousTargetValue = "YouTube",
            previousTimestampMs = now - 30_000L,
            lastTimestampMs = now - 5_000L,
        )

        val phrases = listOf(
            "না, ওইটা না, আগেরটারটা করো",
            "না ওইটা না আগেরটা করো",
            "মানে আগেরটা না, তার আগেরটা",
            "no not that one, do the previous one",
            "do the previous one",
        )
        for (phrase in phrases) {
            val parsed = OfflineCommandParser.parse(phrase, richCtx, nowMs = now)
            assertNotNull("Expected contextual revert for '$phrase'", parsed)
            assertEquals("OPEN_APP", parsed?.actionType)
            assertEquals("YouTube", parsed?.targetValue)
        }

        // Empty context MUST return null
        for (phrase in phrases) {
            assertNull("Must reject empty context for '$phrase'", OfflineCommandParser.parse(phrase, VoiceContextSnapshot(), nowMs = now))
        }

        // Stale previous context (>5m) MUST return null
        val stalePrevCtx = richCtx.copy(previousTimestampMs = now - 6 * 60_000L)
        assertNull(
            "Must reject stale previous context",
            OfflineCommandParser.parse("না, ওইটা না, আগেরটারটা করো", stalePrevCtx, nowMs = now),
        )

        // Sensitive previous action without previousOpenedApp MUST NOT auto-execute
        val sensitivePrevCtx = VoiceContextSnapshot(
            lastOpenedApp = "",
            lastActionType = "OPEN_SETTINGS",
            previousOpenedApp = "",
            previousActionType = "SMS",
            previousTargetValue = "01700000000",
            previousTimestampMs = now - 15_000L,
            lastTimestampMs = now - 5_000L,
        )
        assertNull(
            "Must never blindly re-run SMS on vague correction",
            OfflineCommandParser.parse("না, ওইটা না, আগেরটারটা করো", sensitivePrevCtx, nowMs = now),
        )
    }

    @Test
    fun `AUTO to MANUAL to AUTO rapid cycling clears transient processing state without leaking`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LocalShuvoStore(context)
        store.clearAllLocalData()
        val vm = MainViewModel(store, ShuvoAiEngine(), backgroundDispatcher = testDispatcher)

        repeat(3) {
            vm.setAssistantMode(AssistantMode.AUTO, context)
            assertEquals(AssistantMode.AUTO, vm.currentMode())

            vm.setAssistantMode(AssistantMode.MANUAL, context)
            assertEquals(AssistantMode.MANUAL, vm.currentMode())
            assertFalse(vm.uiState.value.isListening)
            assertFalse(vm.uiState.value.isProcessing)
            assertEquals("", vm.uiState.value.pendingPatienceCommand)
            assertEquals(0L, vm.uiState.value.patienceRemainingMs)
        }

        vm.setAssistantMode(AssistantMode.AUTO, context)
        assertEquals(AssistantMode.AUTO, vm.currentMode())
        assertEquals(
            VoiceController.DEFAULT_FEMALE_RATE.toDouble(),
            store.getProfileSnapshot().speechRate,
            0.001,
        )
    }
}
