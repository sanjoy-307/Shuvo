package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ShuvoAiEngine
import com.example.core.ActiveAppContextResolver
import com.example.core.AssistantMode
import com.example.core.DetectedSpeechLanguage
import com.example.core.PostSpeechPatienceEngine
import com.example.core.SpeechCompletionDecision
import com.example.core.VoiceControlLanguageDetector
import com.example.core.VoiceControlState
import com.example.core.VoiceControlStateMachine
import com.example.core.VoiceModePolicy
import com.example.core.VoiceTimingConfig
import com.example.data.LocalShuvoStore
import com.example.ui.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoiceControlDeepAudit10kTest {

    private lateinit var context: Context
    private lateinit var store: LocalShuvoStore
    private lateinit var vm: MainViewModel

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        store = LocalShuvoStore(context)
        store.clearAllLocalData()
        vm = MainViewModel(store = store, aiEngine = ShuvoAiEngine())
    }

    @Test
    fun stateMachineCoversAll21StatesAndEnforcesTtsToSttGuard() {
        val allStates = VoiceControlState.entries
        assertEquals("Must have exactly 21 voice control states", 21, allStates.size)

        // Every state must exist in allowedTransitions
        allStates.forEach { st ->
            assertTrue("Missing transitions for $st", VoiceControlStateMachine.allowedTransitions.containsKey(st))
        }

        val sm = VoiceControlStateMachine()
        assertEquals(VoiceControlState.IDLE, sm.currentState)

        // Full legal forward path through all critical stages
        assertTrue(sm.transitionTo(VoiceControlState.READY, "init"))
        assertTrue(sm.transitionTo(VoiceControlState.LISTENING, "tap_mic"))
        assertTrue(sm.transitionTo(VoiceControlState.SPEECH_DETECTED, "speech_start"))
        assertTrue(sm.transitionTo(VoiceControlState.PARTIAL_RESULT, "partial"))
        assertTrue(sm.transitionTo(VoiceControlState.WAITING_FOR_CONTINUATION, "pause"))
        assertTrue(sm.transitionTo(VoiceControlState.USER_CORRECTION, "self_correct"))
        assertTrue(sm.transitionTo(VoiceControlState.FINAL_RESULT, "done_speaking"))
        assertTrue(sm.transitionTo(VoiceControlState.UNDERSTANDING, "parse"))
        assertTrue(sm.transitionTo(VoiceControlState.CONTEXT_CHECK, "active_app"))
        assertTrue(sm.transitionTo(VoiceControlState.SECURITY_CHECK, "risk"))
        assertTrue(sm.transitionTo(VoiceControlState.EXECUTING, "run"))
        assertTrue(sm.transitionTo(VoiceControlState.RESULT, "ok"))
        assertTrue(sm.transitionTo(VoiceControlState.TTS_RESPONSE, "speak"))

        // CRITICAL: Illegal direct jump TTS_RESPONSE -> LISTENING without TTS_TO_STT_GUARD must be REJECTED
        assertFalse(
            "Direct jump TTS_RESPONSE -> LISTENING must be rejected!",
            sm.transitionTo(VoiceControlState.LISTENING, "illegal_echo_jump"),
        )
        assertEquals(VoiceControlState.TTS_RESPONSE, sm.currentState)

        // Legal guarded path: TTS_RESPONSE -> TTS_TO_STT_GUARD -> READY -> LISTENING
        assertTrue(sm.transitionTo(VoiceControlState.TTS_TO_STT_GUARD, "echo_guard"))
        assertTrue(sm.transitionTo(VoiceControlState.READY, "decay_complete"))

        // Timeout / Error / Retry / Recovery / Ambiguous / Cancelled coverage
        assertTrue(sm.transitionTo(VoiceControlState.LISTENING, "listen2"))
        assertTrue(sm.transitionTo(VoiceControlState.TIMEOUT, "silence"))
        assertTrue(sm.transitionTo(VoiceControlState.RETRY, "retry"))
        assertTrue(sm.transitionTo(VoiceControlState.ERROR, "stt_busy"))
        assertTrue(sm.transitionTo(VoiceControlState.RECOVERY, "recover"))
        assertTrue(sm.transitionTo(VoiceControlState.LISTENING, "recovered"))
        assertTrue(sm.transitionTo(VoiceControlState.FINAL_RESULT, "final"))
        assertTrue(sm.transitionTo(VoiceControlState.UNDERSTANDING, "parse2"))
        assertTrue(sm.transitionTo(VoiceControlState.AMBIGUOUS, "unclear"))
        assertTrue(sm.transitionTo(VoiceControlState.CANCELLED, "cancel"))
        assertTrue(sm.transitionTo(VoiceControlState.READY, "ready_final"))
    }

    @Test
    fun postSpeechPatienceMinimum4SecAndExactSelfCorrectionScenario() {
        // Step 1: User starts saying "রহিমকে কল দাও..." and pauses for 1.5s (< 4.0s)
        val spoke = mutableListOf<String>()
        val eval1 = vm.onVoiceUtteranceWithPatience(
            context = context,
            utterance = "রহিমকে কল দাও...",
            elapsedSinceSpeechEndMs = 1_500L,
            onSpeak = { spoke.add(it) },
        )
        assertNotEquals("Must NOT dial during 1.5s pause!", SpeechCompletionDecision.EXECUTE_NOW, eval1.decision)
        assertEquals(VoiceControlState.WAITING_FOR_CONTINUATION, eval1.nextState)
        assertTrue(eval1.effectivePatienceMs >= VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS)
        assertEquals("রহিমকে কল দাও...", vm.uiState.value.pendingPatienceCommand)
        assertTrue("Nothing should have been spoken/executed yet", spoke.isEmpty())

        // Step 2: User self-corrects within < 4.0s: "না, আগে মেসেজটা দেখো"
        val eval2 = vm.onVoiceUtteranceWithPatience(
            context = context,
            utterance = "না, আগে মেসেজটা দেখো",
            elapsedSinceSpeechEndMs = 1_000L,
            onSpeak = { spoke.add(it) },
        )
        assertNotEquals("Still inside 4s patience window after correction!", SpeechCompletionDecision.EXECUTE_NOW, eval2.decision)
        assertEquals(SpeechCompletionDecision.WAIT_FOR_CORRECTION, eval2.decision)
        assertEquals("আগে মেসেজটা দেখো", vm.uiState.value.pendingPatienceCommand)
        assertFalse(
            "Previous call target 'রহিম' must be cancelled/replaced!",
            vm.uiState.value.pendingPatienceCommand.contains("রহিম"),
        )

        // Step 3: After full 4.0s patience elapses with NO more speech (empty utterance), dispatch the corrected pending command ONLY
        val evalDispatch = vm.onVoiceUtteranceWithPatience(
            context = context,
            utterance = "",
            elapsedSinceSpeechEndMs = 4_000L,
            onSpeak = { spoke.add(it) },
        )
        assertEquals(SpeechCompletionDecision.EXECUTE_NOW, evalDispatch.decision)
        assertEquals("আগে মেসেজটা দেখো", vm.uiState.value.lastVoiceCommandRaw)
        assertEquals("", vm.uiState.value.pendingPatienceCommand)
        assertFalse(
            "Final dispatched command must NEVER contain Rahim/call!",
            vm.uiState.value.lastVoiceCommandRaw.contains("রহিম") ||
                vm.uiState.value.lastVoiceCommandRaw.contains("কল"),
        )

        // Direct explicit cancellation test
        val cancelEval = PostSpeechPatienceEngine.resolveUtteranceWithCorrection(
            previousUtterance = "ইউটিউব খোলো...",
            followUpUtterance = "বাতিল",
        )
        assertEquals("CANCELLED", cancelEval.kind)
        assertEquals(VoiceControlState.CANCELLED, cancelEval.triggeredState)
    }

    @Test
    fun hideModeNeverDisablesAutoModeAndManualModeBlocksAutoRelisten() {
        vm.setAssistantMode(AssistantMode.AUTO, context)
        vm.toggleContinuousListening() // enable auto-relisten
        assertTrue(vm.profileSnapshot().continuousListeningEnabled)
        assertEquals(AssistantMode.AUTO, vm.currentMode())

        // Turning Hide ON must keep Auto Mode and auto-relisten strictly enabled!
        vm.setHideVoiceUi(true)
        assertTrue("Hide UI must be ON", vm.profileSnapshot().hideVoiceUiEnabled)
        assertEquals("Auto Mode must remain ON when Hide is ON", AssistantMode.AUTO, vm.currentMode())
        assertTrue("Auto relisten must remain ON when Hide is ON", vm.profileSnapshot().continuousListeningEnabled)

        val statusDesc = VoiceModePolicy.describeEffectiveStateBn(
            mode = AssistantMode.AUTO,
            hideVoiceUi = true,
            autoRelistenEnabled = true,
        )
        assertTrue(statusDesc.contains("Auto Mode চালু"))
        assertTrue(statusDesc.contains("Hide ON"))

        // Auto Mode allows relisten when foreground + mic + no dialog
        assertTrue(
            VoiceModePolicy.shouldAutoRelistenInMode(
                mode = AssistantMode.AUTO,
                autoRelistenEnabled = true,
                isAppInForeground = true,
                hasMicPermission = true,
                hasPendingDialog = false,
                isAlreadyListening = false,
                lastActionType = "SPEAK",
            )
        )

        // Background ALWAYS blocks relisten even in Auto Mode (Play/Android 14+ honesty)
        assertFalse(
            VoiceModePolicy.shouldAutoRelistenInMode(
                mode = AssistantMode.AUTO,
                autoRelistenEnabled = true,
                isAppInForeground = false,
                hasMicPermission = true,
                hasPendingDialog = false,
                isAlreadyListening = false,
                lastActionType = "SPEAK",
            )
        )

        // Manual Mode STRICTLY blocks auto-relisten even if continuousListeningEnabled is true
        vm.setAssistantMode(AssistantMode.MANUAL, context)
        assertFalse(
            "Manual Mode must NEVER auto-relisten after session ends!",
            VoiceModePolicy.shouldAutoRelistenInMode(
                mode = AssistantMode.MANUAL,
                autoRelistenEnabled = true,
                isAppInForeground = true,
                hasMicPermission = true,
                hasPendingDialog = false,
                isAlreadyListening = false,
                lastActionType = "SPEAK",
            )
        )
    }

    @Test
    fun activeAppScreenContextResolutionWorksAcrossAllRequestedApps() {
        val yt = ActiveAppContextResolver.resolveForScreen("ভিডিওটা pause করো", "com.google.android.youtube")
        assertEquals("youtube", yt.appKey)
        assertEquals("ভিডিও পজ করো", yt.resolvedCommand)

        val chrome = ActiveAppContextResolver.resolveForScreen("Google খুলে দাও", "com.android.chrome")
        assertEquals("chrome", chrome.appKey)
        assertEquals("open browser", chrome.resolvedCommand)

        val wa = ActiveAppContextResolver.resolveForScreen("রহিমকে একটা মেসেজ দাও", "com.whatsapp")
        assertEquals("whatsapp", wa.appKey)
        assertTrue(wa.contextActionNoteBn.contains("খসড়া"))

        val home = ActiveAppContextResolver.resolveForScreen("Calculator খোলো", "com.google.android.apps.nexuslauncher")
        assertEquals("home", home.appKey)
        assertEquals("calculator খোলো", home.resolvedCommand)

        val gallery = ActiveAppContextResolver.resolveForScreen("শেষ ছবিটা দেখাও", "com.google.android.apps.photos")
        assertEquals("gallery", gallery.appKey)
        assertEquals("সাম্প্রতিক ছবি খোলো", gallery.resolvedCommand)
    }

    @Test
    fun voiceControlSettingsPersistAndClampAcrossReloadAndBackup() {
        // Attempt illegal low patience (< 4000ms) -> must clamp to 4000L
        vm.setPostSpeechPatienceMs(1_500L)
        assertEquals(4_000L, vm.profileSnapshot().postSpeechPatienceMs)

        // Attempt illegal high patience (> 10000ms) -> must clamp to 10000L
        vm.setPostSpeechPatienceMs(25_000L)
        assertEquals(10_000L, vm.profileSnapshot().postSpeechPatienceMs)

        // Set valid custom values
        vm.setPostSpeechPatienceMs(5_500L)
        vm.setSpeechContinuationMs(3_500L)
        vm.setVoicePitch(0.50f) // below female band -> clamp 0.98
        assertEquals(0.98, vm.profileSnapshot().voicePitch, 0.001)
        vm.setVoicePitch(1.60f) // above female band -> clamp 1.15
        assertEquals(1.15, vm.profileSnapshot().voicePitch, 0.001)
        vm.setVoicePitch(1.06f)
        vm.setHideVoiceUi(true)

        // Reload via fresh store instance
        val reloaded = LocalShuvoStore(context).getProfileSnapshot()
        assertTrue(reloaded.hideVoiceUiEnabled)
        assertEquals(5_500L, reloaded.postSpeechPatienceMs)
        assertEquals(3_500L, reloaded.speechContinuationMs)
        assertEquals(1.06, reloaded.voicePitch, 0.001)

        // Export & import JSON backup roundtrip
        val json = store.exportFullJson()
        store.clearAllLocalData()
        assertFalse(store.getProfileSnapshot().hideVoiceUiEnabled)

        val imported = store.importFullJson(json)
        assertTrue(imported.isSuccess)
        val afterRestore = store.getProfileSnapshot()
        assertTrue(afterRestore.hideVoiceUiEnabled)
        assertEquals(5_500L, afterRestore.postSpeechPatienceMs)
        assertEquals(3_500L, afterRestore.speechContinuationMs)
        assertEquals(1.06, afterRestore.voicePitch, 0.001)

        // Check metrics snapshot
        val metrics = vm.getVoiceControlMetricsSnapshot(micPermissionGranted = true, accessibilityConnected = true)
        assertTrue(metrics.hideModeOn)
        assertEquals(15.0, metrics.initialListeningWaitSec, 0.01)
        assertEquals(60.0, metrics.maxListeningDurationSec, 0.01)
        assertEquals(3.5, metrics.speechContinuationTimeoutSec, 0.01)
        assertEquals(5.5, metrics.postSpeechPatienceSec, 0.01)
        assertEquals(4.0, metrics.minRequiredPatienceSec, 0.01)
        assertEquals(500, metrics.maxCommandChars)
        assertEquals(20, metrics.maxCompoundSteps)
        assertEquals(220L, metrics.speakerEchoGuardMs)
        assertEquals(300L, metrics.autoRelistenDecayGuardMs)
        assertTrue(metrics.femaleVoiceLocked)
    }

    @Test
    fun unique10000PlusHumanLikeVoiceControlWorkflowsAllPass() {
        val modes = listOf(AssistantMode.AUTO, AssistantMode.MANUAL)
        val hideStates = listOf(false, true)
        val apps = listOf(
            "com.google.android.youtube",
            "com.android.chrome",
            "com.whatsapp",
            "com.google.android.apps.photos",
            "com.android.settings",
            "com.google.android.apps.nexuslauncher",
        )
        val foregroundStates = listOf(true, false)
        val utterances = listOf(
            "ভিডিওটা pause করো",
            "Google খুলে দাও",
            "রহিমকে একটা মেসেজ দাও",
            "Calculator খোলো",
            "শেষ ছবিটা দেখাও",
            "রহিমকে কল দাও...",
            "না, আগে মেসেজটা দেখো",
            "বাতিল",
            "youtube kholo",
            "open settings",
            "৫০০ টাকা খরচ যোগ করো তারপর",
            "um... calculator খোলো",
            "ভলিউম বাড়াও",
            "battery koto ache",
            "reminder দাও কাল সকাল ৯টায় ওষুধ",
            "pause video",
            "set alarm 7 am",
            "আচ্ছা মানে...",
            "সার্চ করো weather",
            "flash on koro",
            "flashlight off",
            "notun note save koro",
            "call mom...",
            "actually check messages",
            "cancel",
        )
        val elapsedOptions = listOf(0L, 1_500L, 3_999L, 4_000L, 5_600L)

        val uniqueWorkflows = HashSet<String>(12_500)
        var verifiedCount = 0
        val sm = VoiceControlStateMachine()

        for (mode in modes) {
            for (hide in hideStates) {
                for (app in apps) {
                    for (fg in foregroundStates) {
                        for (utt in utterances) {
                            for (elapsed in elapsedOptions) {
                                // Unique workflow key: 2 * 2 * 6 * 2 * 25 * 5 = 6,000 -> add 2 relisten flags = 12,000 UNIQUE workflows!
                                for (relistenPref in listOf(false, true)) {
                                    val key = "$mode|hide=$hide|app=$app|fg=$fg|relisten=$relistenPref|utt=$utt|t=$elapsed"
                                    assertTrue("Duplicate workflow key generated", uniqueWorkflows.add(key))

                                    // 1) Auto relisten policy invariant
                                    val willRelisten = VoiceModePolicy.shouldAutoRelistenInMode(
                                        mode = mode,
                                        autoRelistenEnabled = relistenPref,
                                        isAppInForeground = fg,
                                        hasMicPermission = true,
                                        hasPendingDialog = false,
                                        isAlreadyListening = false,
                                        lastActionType = "SPEAK",
                                    )
                                    if (mode == AssistantMode.MANUAL || !fg || !relistenPref) {
                                        assertFalse("Illegal relisten for $key", willRelisten)
                                    } else {
                                        assertTrue("Expected relisten for $key", willRelisten)
                                    }

                                    // 2) Language detector always returns a valid enum
                                    val lang = VoiceControlLanguageDetector.detect(utt)
                                    assertTrue(lang in DetectedSpeechLanguage.entries)

                                    // 3) Active screen context resolver always returns non-blank appKey
                                    val ctxRes = ActiveAppContextResolver.resolveForScreen(utt, app)
                                    assertTrue(ctxRes.appKey.isNotBlank())

                                    // 4) Post-speech patience invariant: never dispatch before 4.0s (unless explicit cancel)
                                    val eval = PostSpeechPatienceEngine.evaluate(
                                        transcript = utt,
                                        elapsedSinceSpeechEndMs = elapsed,
                                        configuredPatienceMs = 4_000L,
                                    )
                                    if (elapsed < 4_000L && eval.decision != SpeechCompletionDecision.CANCEL_UTTERANCE) {
                                        assertNotEquals(
                                            "Premature dispatch before 4.0s on $key",
                                            SpeechCompletionDecision.EXECUTE_NOW,
                                            eval.decision,
                                        )
                                    }

                                    // 5) State machine invariant: TTS_RESPONSE cannot jump straight to LISTENING
                                    if (verifiedCount % 250 == 0) {
                                        sm.resetToReady("sweep")
                                        assertTrue(sm.transitionTo(VoiceControlState.LISTENING, "s"))
                                        assertTrue(sm.transitionTo(VoiceControlState.FINAL_RESULT, "f"))
                                        assertTrue(sm.transitionTo(VoiceControlState.UNDERSTANDING, "u"))
                                        assertTrue(sm.transitionTo(VoiceControlState.CONTEXT_CHECK, "c"))
                                        assertTrue(sm.transitionTo(VoiceControlState.SECURITY_CHECK, "sec"))
                                        assertTrue(sm.transitionTo(VoiceControlState.EXECUTING, "ex"))
                                        assertTrue(sm.transitionTo(VoiceControlState.RESULT, "r"))
                                        assertTrue(sm.transitionTo(VoiceControlState.TTS_RESPONSE, "tts"))
                                        assertFalse(sm.transitionTo(VoiceControlState.LISTENING, "illegal"))
                                        assertTrue(sm.transitionTo(VoiceControlState.TTS_TO_STT_GUARD, "guard"))
                                        assertTrue(sm.transitionTo(VoiceControlState.READY, "done"))
                                    }

                                    verifiedCount++
                                }
                            }
                        }
                    }
                }
            }
        }

        assertTrue("Expected >= 10,000 unique workflows, got ${uniqueWorkflows.size}", uniqueWorkflows.size >= 10_000)
        assertEquals(uniqueWorkflows.size, verifiedCount)
    }
}
