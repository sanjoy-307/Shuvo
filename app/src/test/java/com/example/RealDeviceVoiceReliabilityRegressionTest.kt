package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ShuvoAiEngine
import com.example.ai.ShuvoAiUnavailableException
import com.example.core.FirebaseConfigStatus
import com.example.core.VoiceController
import com.example.core.VoicePhase
import com.example.core.VoiceTimingConfig
import com.example.data.AssistantReminder
import com.example.data.ExpenseEntry
import com.example.data.LocalShuvoStore
import com.example.service.ShuvoHandsFreeWakeService
import com.example.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression tests directly targeting the physical-device Voice & AI failure modes:
 * - 28s AI Analysis hangs when Firebase is unconfigured or network is offline
 * - Blank latestReply / stuck isProcessing on failed AI commands
 * - Missing user Cancel recovery
 * - Hands-Free WakeService synchronous STT handoff safety
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RealDeviceVoiceReliabilityRegressionTest {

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
    fun aiEngineFastFailsWhenFirebaseUnconfigured() = runTest(testDispatcher) {
        val engine = ShuvoAiEngine(
            isCloudConfigured = { false },
            isNetworkAvailable = { true },
        )
        var thrown: ShuvoAiUnavailableException? = null
        val start = System.nanoTime()
        try {
            engine.planCommand(
                rawCommand = "আজকের আবহাওয়া কেমন হবে বিস্তারিত বলো",
                mode = "AUTO",
                languageMode = "BN_EN",
                recentMemories = emptyList(),
                contactRules = emptyList(),
                shortcuts = emptyList(),
            )
        } catch (e: ShuvoAiUnavailableException) {
            thrown = e
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000L
        assertTrue("Expected ShuvoAiUnavailableException", thrown != null)
        assertEquals("firebase_missing", thrown?.reasonCode)
        assertEquals("AI: firebase_missing", engine.lastDiagnosticCode)
        assertTrue("Fast-fail must finish immediately, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }

    @Test
    fun aiEngineFastFailsWhenNetworkOffline() = runTest(testDispatcher) {
        val engine = ShuvoAiEngine(
            isCloudConfigured = { true },
            isNetworkAvailable = { false },
        )
        var thrown: ShuvoAiUnavailableException? = null
        try {
            engine.planCommand(
                rawCommand = "আমাকে একটা সুন্দর কবিতা শোনাও",
                mode = "AUTO",
                languageMode = "BN_EN",
                recentMemories = emptyList(),
                contactRules = emptyList(),
                shortcuts = emptyList(),
            )
        } catch (e: ShuvoAiUnavailableException) {
            thrown = e
        }
        assertTrue("Expected ShuvoAiUnavailableException", thrown != null)
        assertEquals("offline", thrown?.reasonCode)
        assertEquals("AI: offline", engine.lastDiagnosticCode)
    }

    @Test
    fun submitCommandNeverLeavesBlankReplyOrStuckProcessingWhenCloudUnavailable() = runTest(testDispatcher) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = LocalShuvoStore(app)
        store.clearAllLocalData()
        val engine = ShuvoAiEngine(
            isCloudConfigured = { false },
            isNetworkAvailable = { false },
        )
        val vm = MainViewModel(store, engine, backgroundDispatcher = testDispatcher)
        val spoken = mutableListOf<String>()

        vm.submitCommand(app, "আজকে বিশেষ কোনো খবর বলো তো") { spoken.add(it) }
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse("isProcessing must never stay stuck true", state.isProcessing)
        assertEquals(VoicePhase.IDLE, state.voicePhase)
        assertTrue("latestReply must never be blank on AI failure", state.latestReply.isNotBlank())
        assertTrue("Diagnostic line should describe failure cause", state.lastDiagnosticLine.startsWith("AI:"))
        assertTrue("Suggestions should guide user toward working commands", state.smartSuggestions.isNotEmpty())
        assertTrue("Short spoken fallback should be delivered", spoken.isNotEmpty())
    }

    @Test
    fun cancelActiveProcessingResetsStateAndSetsClearFeedback() = runTest(testDispatcher) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = LocalShuvoStore(app)
        val vm = MainViewModel(store, ShuvoAiEngine(isCloudConfigured = { false }, isNetworkAvailable = { false }))

        vm.cancelActiveProcessing()
        val state = vm.uiState.value
        assertFalse(state.isProcessing)
        assertEquals(VoicePhase.IDLE, state.voicePhase)
        assertEquals("CMD: cancelled_by_user", state.lastDiagnosticLine)
        assertTrue(state.latestReply.isNotBlank())
    }

    @Test
    fun dailyBriefingFallsBackToRealLocalRecordsWhenCloudUnavailable() = runTest(testDispatcher) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = LocalShuvoStore(app)
        store.clearAllLocalData()
        store.addReminder(AssistantReminder(title = "ওষুধ খাওয়া", category = "MEDICINE", scheduledTimeText = "09:00"))
        store.addExpense(ExpenseEntry(title = "দুপুরের খাবার", amount = 250.0, category = "Food"))
        val vm = MainViewModel(store, ShuvoAiEngine(isCloudConfigured = { false }, isNetworkAvailable = { true }))
        advanceUntilIdle()

        val spoken = mutableListOf<String>()
        vm.generateDailyBriefing { spoken.add(it) }
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isProcessing)
        assertEquals(VoicePhase.IDLE, state.voicePhase)
        assertTrue("Expected honest local briefing header", state.latestReply.contains("লোকাল ব্রিফিং"))
        assertTrue("Diagnostic should indicate local fallback", state.lastDiagnosticLine.contains("local"))
    }

    @Test
    fun wakeServiceSynchronousPauseIsSafeWhenServiceNotRunning() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val wasHoldingMic = ShuvoHandsFreeWakeService.pauseImmediatelyForStt(app)
        assertFalse(wasHoldingMic)
    }

    @Test
    fun watchdogAndDiagnosticHelpersStayBounded() {
        assertTrue(VoiceController.READY_WATCHDOG_MS in 3_000L..6_000L)
        assertEquals(4_000L, VoiceTimingConfig.DEFAULT_COMPLETE_SILENCE_MS)
        assertTrue(FirebaseConfigStatus.diagnosticSummary().isNotBlank())
    }
}
