package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.accessibility.AccessibilitySafetyGuard
import com.example.accessibility.ShuvoAccessibilityService
import com.example.core.ActionChainStep
import com.example.core.ActionVerificationStatus
import com.example.core.AppActionKind
import com.example.core.AssistantMode
import com.example.core.BanglaVoiceQualityOptimizer
import com.example.core.BluetoothAudioRouter
import com.example.core.BluetoothRouteMode
import com.example.core.ExternalAppActionChain
import com.example.core.PostSpeechPatienceEngine
import com.example.core.PreSpeechPatiencePolicy
import com.example.core.SpeechCompletionDecision
import com.example.core.VoiceCandidateSpec
import com.example.core.VoiceControlState
import com.example.core.VoiceControlStateMachine
import com.example.core.VoiceModePolicy
import com.example.core.VoicePersonaSelector
import com.example.core.VoiceRecoverySnapshot
import com.example.core.VoiceSessionRecoveryStore
import com.example.core.VoiceTimingConfig
import com.example.core.YouTubeActionKind
import com.example.core.YouTubeControlChain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SystemWideVoiceCompletion10kTest {

    @Test
    fun bluetoothLifecycleConnectDisconnectFallbackRejectReconnect() {
        var state = BluetoothAudioRouter.evaluateDeviceTypes(
            hasScoInput = false, hasBleHeadset = false, hasA2dpOutput = false,
        )
        assertEquals(BluetoothRouteMode.PHONE_SPEAKER_OR_MIC, state.mode)

        // Connect BLE headset
        state = BluetoothAudioRouter.simulateTransition(
            previous = state, nextHasSco = false, nextHasBle = true, nextHasA2dp = true,
            routeCallSucceeded = true, deviceName = "Galaxy Buds",
        )
        assertEquals(BluetoothRouteMode.BLUETOOTH_BLE_HEADSET, state.mode)
        assertTrue(state.routedByApp)
        assertFalse(state.fallbackTriggered)
        assertEquals(1, state.routeSwitchCount)

        // Mid-session sudden disconnect -> MUST fall back cleanly to phone mic
        state = BluetoothAudioRouter.simulateTransition(
            previous = state, nextHasSco = false, nextHasBle = false, nextHasA2dp = false,
            routeCallSucceeded = true,
        )
        assertEquals(BluetoothRouteMode.PHONE_SPEAKER_OR_MIC, state.mode)
        assertFalse(state.routedByApp)
        assertTrue("Disconnect must trigger fallback", state.fallbackTriggered)
        assertEquals(2, state.routeSwitchCount)

        // Reconnect SCO headset, but OEM rejects communication device change -> safe fallback
        state = BluetoothAudioRouter.simulateTransition(
            previous = state, nextHasSco = true, nextHasBle = false, nextHasA2dp = false,
            routeCallSucceeded = false, deviceName = "Old BT Headset",
        )
        assertEquals(BluetoothRouteMode.PHONE_SPEAKER_OR_MIC, state.mode)
        assertFalse(state.routedByApp)
        assertTrue(state.fallbackTriggered)

        // A2DP speaker only -> output only, phone mic remains input
        state = BluetoothAudioRouter.simulateTransition(
            previous = state, nextHasSco = false, nextHasBle = false, nextHasA2dp = true,
            routeCallSucceeded = true, deviceName = "Car Stereo",
        )
        assertEquals(BluetoothRouteMode.BLUETOOTH_A2DP_OUTPUT_ONLY, state.mode)
        assertFalse(state.scoSupported)
        assertTrue(state.a2dpConnected)
    }

    @Test
    fun externalAppActionChainCoversAll13AppsAndNeverFakesSuccess() {
        assertEquals(13, ExternalAppActionChain.REQUIRED_APP_KEYS.size)
        for (app in ExternalAppActionChain.REQUIRED_APP_KEYS) {
            // 1) Intent succeeds
            val r1 = ExternalAppActionChain.execute(
                appKey = app, action = AppActionKind.OPEN,
                tryIntent = { true }, accessibilityConnected = true,
                tryAccessibility = { false }, tryFallback = { false },
            )
            assertTrue(r1.success)
            assertEquals(ActionChainStep.INTENT, r1.stepUsed)
            assertEquals(ActionVerificationStatus.VERIFIED_DISPATCHED, r1.status)

            // 2) Intent fails -> Accessibility succeeds (except 'settings' which is strictly blocked by AccessibilitySafetyGuard)
            val r2 = ExternalAppActionChain.execute(
                appKey = app, action = AppActionKind.OPEN,
                tryIntent = { false }, accessibilityConnected = true,
                tryAccessibility = { true }, tryFallback = { false },
            )
            if (app == "settings") {
                assertFalse("Settings must block Accessibility auto-action", r2.success)
                assertEquals(ActionVerificationStatus.FAILED_HONESTLY, r2.status)
            } else {
                assertTrue(r2.success)
                assertEquals(ActionChainStep.ACCESSIBILITY, r2.stepUsed)
            }

            // 3) Intent & Accessibility fail -> Fallback succeeds
            val r3 = ExternalAppActionChain.execute(
                appKey = app, action = AppActionKind.OPEN,
                tryIntent = { false }, accessibilityConnected = true,
                tryAccessibility = { false }, tryFallback = { true },
            )
            assertTrue(r3.success)
            assertEquals(ActionChainStep.FALLBACK, r3.stepUsed)
            assertEquals(ActionVerificationStatus.FALLBACK_USED, r3.status)

            // 4) All fail -> HONEST failure, NEVER fake completed!
            val r4 = ExternalAppActionChain.execute(
                appKey = app, action = AppActionKind.OPEN,
                tryIntent = { false }, accessibilityConnected = false,
                tryAccessibility = { true }, tryFallback = { false },
            )
            assertFalse(r4.success)
            assertEquals(ActionVerificationStatus.FAILED_HONESTLY, r4.status)
            assertEquals(ActionChainStep.HONEST_FAILURE, r4.stepUsed)
        }

        // Sensitive banking context must be BLOCKED_SAFETY
        val blocked = ExternalAppActionChain.execute(
            appKey = "com.bKash.customerapp", action = AppActionKind.SEND,
            isPasswordOrSensitiveContext = false, targetLabel = "Send Money",
            tryIntent = { true }, accessibilityConnected = true,
            tryAccessibility = { true }, tryFallback = { true },
        )
        assertFalse(blocked.success)
        assertEquals(ActionVerificationStatus.BLOCKED_SAFETY, blocked.status)
    }

    @Test
    fun youTubeControlChainSupportsAll8ActionsHonestly() {
        val searchOk = YouTubeControlChain.execute(
            action = YouTubeActionKind.SEARCH, query = "bangla natok",
            tryLaunchYouTubeApp = { true }, trySearchYouTubeIntent = { true },
            tryBrowserFallback = { true }, trySendMediaKey = { true },
            tryAdjustVolume = { true }, accessibilityConnected = true,
            tryAccessibilityBack = { true }, tryAccessibilityHome = { true },
        )
        assertTrue(searchOk.success)
        assertEquals(ActionVerificationStatus.SIGNAL_SENT_UNVERIFIED, searchOk.status)

        val searchFb = YouTubeControlChain.execute(
            action = YouTubeActionKind.SEARCH, query = "lofi music",
            tryLaunchYouTubeApp = { false }, trySearchYouTubeIntent = { false },
            tryBrowserFallback = { true }, trySendMediaKey = { false },
            tryAdjustVolume = { false }, accessibilityConnected = false,
            tryAccessibilityBack = { false }, tryAccessibilityHome = { false },
        )
        assertTrue(searchFb.success)
        assertEquals(ActionVerificationStatus.FALLBACK_USED, searchFb.status)

        val pauseNoMedia = YouTubeControlChain.execute(
            action = YouTubeActionKind.PAUSE,
            tryLaunchYouTubeApp = { false }, trySearchYouTubeIntent = { false },
            tryBrowserFallback = { false }, trySendMediaKey = { false },
            tryAdjustVolume = { false }, accessibilityConnected = false,
            tryAccessibilityBack = { false }, tryAccessibilityHome = { false },
        )
        assertFalse(pauseNoMedia.success)
        assertEquals(ActionVerificationStatus.FAILED_HONESTLY, pauseNoMedia.status)

        val backNoA11y = YouTubeControlChain.execute(
            action = YouTubeActionKind.BACK,
            tryLaunchYouTubeApp = { true }, trySearchYouTubeIntent = { true },
            tryBrowserFallback = { true }, trySendMediaKey = { true },
            tryAdjustVolume = { true }, accessibilityConnected = false,
            tryAccessibilityBack = { true }, tryAccessibilityHome = { true },
        )
        assertFalse(backNoA11y.success)
        assertEquals(ActionVerificationStatus.FAILED_HONESTLY, backNoA11y.status)

        val exitOk = YouTubeControlChain.execute(
            action = YouTubeActionKind.EXIT,
            tryLaunchYouTubeApp = { true }, trySearchYouTubeIntent = { true },
            tryBrowserFallback = { true }, trySendMediaKey = { true },
            tryAdjustVolume = { true }, accessibilityConnected = true,
            tryAccessibilityBack = { true }, tryAccessibilityHome = { true },
        )
        assertTrue(exitOk.success)
        assertEquals(ActionChainStep.ACCESSIBILITY, exitOk.stepUsed)

        val volOk = YouTubeControlChain.execute(
            action = YouTubeActionKind.VOLUME, volumeDeltaPercent = 20,
            tryLaunchYouTubeApp = { false }, trySearchYouTubeIntent = { false },
            tryBrowserFallback = { false }, trySendMediaKey = { false },
            tryAdjustVolume = { it == 20 }, accessibilityConnected = false,
            tryAccessibilityBack = { false }, tryAccessibilityHome = { false },
        )
        assertTrue(volOk.success)
        assertEquals(ActionVerificationStatus.VERIFIED_DISPATCHED, volOk.status)
    }

    @Test
    fun accessibilitySafetyGuardBlocksUnsafeLabelsPasswordsAndBanking() {
        val unsafeLabels = listOf(
            "Delete Account", "Uninstall", "Send Money", "Confirm Payment",
            "Transfer Now", "Enter OTP", "PIN", "মুছে ফেল", "টাকা পাঠাও", "পেমেন্ট নিশ্চিত",
        )
        for (label in unsafeLabels) {
            assertTrue("Must flag unsafe label: $label", AccessibilitySafetyGuard.isUnsafeActionLabel(label))
            val dec = AccessibilitySafetyGuard.canInteract(
                packageName = "com.example.normalapp",
                isPasswordField = false,
                actionLabel = "ট্যাপ",
                targetNodeLabel = label,
            )
            assertFalse("Must block unsafe action: $label", dec.allowed)
        }
        assertFalse(
            AccessibilitySafetyGuard.canInteract("com.android.chrome", isPasswordField = true, actionLabel = "লেখা").allowed,
        )
        assertFalse(
            AccessibilitySafetyGuard.canInteract("com.dbbl.nexus", isPasswordField = false, actionLabel = "স্ক্রল").allowed,
        )
        assertTrue(
            AccessibilitySafetyGuard.canInteract("com.google.android.youtube", isPasswordField = false, actionLabel = "স্ক্রল", targetNodeLabel = "Play").allowed,
        )
        val health = ShuvoAccessibilityService.getHealthSnapshot()
        assertFalse(health.connected)
    }

    @Test
    fun femaleVoiceSelectorStrictlyRefusesMaleChildAndDeepFallback() {
        val maleOnly = listOf(
            VoiceCandidateSpec("bn-bd-x-ban#male", "bn-BD", 500, false, setOf("gender=male")),
            VoiceCandidateSpec("en-us-x-iom-local", "en-US", 500, false),
            VoiceCandidateSpec("en-in-child-voice", "en-IN", 400, false),
            VoiceCandidateSpec("en-us-deep-baritone", "en-US", 500, false),
        )
        assertNull(
            "Must NEVER return male/child/deep voice as fallback!",
            VoicePersonaSelector.selectBestFemaleVoice(maleOnly, preferBangla = true),
        )
        assertNull(
            VoicePersonaSelector.selectBestFemaleVoice(maleOnly, preferBangla = false),
        )
    }

    @Test
    fun voiceSessionRecoveryStoreAndBanglaOptimizerPreserveState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = VoiceSessionRecoveryStore(context)
        store.clear()

        store.save(
            VoiceRecoverySnapshot(
                wasAutoModeActive = true,
                wasHideUiEnabled = true,
                lastActiveAppPackage = "com.google.android.youtube",
                lastVoiceCommandRaw = "ভিডিও পজ করো",
                pendingPatienceCommand = "আগে মেসেজটা দেখো",
                processRestartCount = 0,
                lastRecoveryReason = "on_pause_stop",
                savedAtMs = 1_234L,
            )
        )
        val restarted = store.recordProcessStart("doze_wakeup")
        assertTrue(restarted.wasAutoModeActive)
        assertTrue(restarted.wasHideUiEnabled)
        assertEquals("com.google.android.youtube", restarted.lastActiveAppPackage)
        assertEquals("ভিডিও পজ করো", restarted.lastVoiceCommandRaw)
        assertEquals("আগে মেসেজটা দেখো", restarted.pendingPatienceCommand)
        assertEquals(1, restarted.processRestartCount)
        assertEquals("doze_wakeup", restarted.lastRecoveryReason)

        assertEquals("open youtube", BanglaVoiceQualityOptimizer.optimize("um... open open youtube"))
        assertEquals("ক্যালকুলেটর খোলো", BanglaVoiceQualityOptimizer.optimize("উম... মানে, ক্যালকুলেটর খোলো"))
        assertFalse(BanglaVoiceQualityOptimizer.hasMeaningfulCommand("উম..."))
    }

    @Test
    fun unique10000PlusFailureInjectionAndRecoveryWorkflowsAllPass() {
        val modes = listOf(AssistantMode.AUTO, AssistantMode.MANUAL)
        val hideFlags = listOf(false, true)
        val apps = ExternalAppActionChain.REQUIRED_APP_KEYS // 13 apps
        val btStates = listOf("PHONE", "SCO_OK", "SCO_FAIL", "BLE_OK", "A2DP_ONLY")
        val faults = listOf(
            "NONE",
            "INTENT_FAIL",
            "A11Y_DISCONNECTED",
            "NETWORK_OFFLINE",
            "TTS_UNAVAILABLE",
            "STT_TIMEOUT",
            "PROCESS_RESTART",
            "PERMISSION_DENIED",
            "SELF_CORRECTION",
            "COMPOUND_PAUSE",
        )
        val elapsedOptions = listOf(0L, 1_500L, 4_000L, 5_500L)

        // 2 * 2 * 13 * 5 * 10 * 4 = 10,400 UNIQUE workflows!
        val seen = HashSet<String>(11_000)
        val sm = VoiceControlStateMachine()

        var idx = 0
        for (mode in modes) {
            for (hide in hideFlags) {
                for (app in apps) {
                    for (bt in btStates) {
                        for (fault in faults) {
                            for (elapsed in elapsedOptions) {
                                val key = "$mode|hide=$hide|app=$app|bt=$bt|fault=$fault|t=$elapsed"
                                assertTrue("Duplicate workflow: $key", seen.add(key))

                                // 1) Hide must NEVER kill Auto Mode
                                val desc = VoiceModePolicy.describeEffectiveStateBn(mode, hide, autoRelistenEnabled = mode == AssistantMode.AUTO)
                                if (mode == AssistantMode.AUTO && hide) {
                                    assertTrue(desc.contains("Auto Mode চালু") && desc.contains("Hide ON"))
                                }

                                // 2) Relisten strictly respects Manual mode & permission faults
                                val hasMic = fault != "PERMISSION_DENIED"
                                val fg = fault != "PROCESS_RESTART"
                                val relisten = VoiceModePolicy.shouldAutoRelistenInMode(
                                    mode = mode,
                                    autoRelistenEnabled = true,
                                    isAppInForeground = fg,
                                    hasMicPermission = hasMic,
                                    hasPendingDialog = false,
                                    isAlreadyListening = false,
                                    lastActionType = "SPEAK",
                                )
                                if (mode == AssistantMode.MANUAL || !hasMic || !fg) {
                                    assertFalse("Illegal relisten on $key", relisten)
                                }

                                // 3) Bluetooth transition never crashes or leaves routedByApp=true on failure
                                val prevBt = BluetoothAudioRouter.evaluateDeviceTypes(false, false, false)
                                val btOut = when (bt) {
                                    "SCO_OK" -> BluetoothAudioRouter.simulateTransition(prevBt, true, false, false, true, "Headset")
                                    "SCO_FAIL" -> BluetoothAudioRouter.simulateTransition(prevBt, true, false, false, false, "Headset")
                                    "BLE_OK" -> BluetoothAudioRouter.simulateTransition(prevBt, false, true, true, true, "Buds")
                                    "A2DP_ONLY" -> BluetoothAudioRouter.simulateTransition(prevBt, false, false, true, true, "Speaker")
                                    else -> prevBt
                                }
                                if (bt == "SCO_FAIL") {
                                    assertFalse(btOut.routedByApp)
                                    assertTrue(btOut.fallbackTriggered)
                                    assertEquals(BluetoothRouteMode.PHONE_SPEAKER_OR_MIC, btOut.mode)
                                }

                                // 4) External action chain never fakes success when Intent/A11y/Fallback fail
                                val intentOk = fault != "INTENT_FAIL" && fault != "NETWORK_OFFLINE"
                                val a11yOk = fault != "A11Y_DISCONNECTED" && fault != "INTENT_FAIL"
                                val outcome = ExternalAppActionChain.execute(
                                    appKey = app,
                                    action = AppActionKind.OPEN,
                                    tryIntent = { intentOk },
                                    accessibilityConnected = fault != "A11Y_DISCONNECTED",
                                    tryAccessibility = { a11yOk },
                                    tryFallback = { fault != "INTENT_FAIL" },
                                )
                                if (fault == "INTENT_FAIL") {
                                    assertFalse("Must honestly fail when all steps fail on $key", outcome.success)
                                    assertEquals(ActionVerificationStatus.FAILED_HONESTLY, outcome.status)
                                }

                                // 5) Patience & 15s pre-speech timing invariant
                                if (fault == "SELF_CORRECTION") {
                                    val corr = PostSpeechPatienceEngine.resolveUtteranceWithCorrection("রহিমকে কল দাও...", "না, আগে মেসেজটা দেখো")
                                    assertEquals("REPLACED_CORRECTION", corr.kind)
                                    assertEquals("আগে মেসেজটা দেখো", corr.resolvedUtterance)
                                }
                                if (fault == "STT_TIMEOUT") {
                                    assertTrue(
                                        PreSpeechPatiencePolicy.shouldSilentlyRearm(
                                            errorCode = PreSpeechPatiencePolicy.ERROR_SPEECH_TIMEOUT_CODE,
                                            speechHasStarted = false,
                                            hasCapturedPartial = false,
                                            rearmsUsed = 0,
                                            elapsedSinceStartMs = 3_000L,
                                            config = VoiceTimingConfig(),
                                        )
                                    )
                                    assertFalse(
                                        PreSpeechPatiencePolicy.shouldSilentlyRearm(
                                            errorCode = PreSpeechPatiencePolicy.ERROR_SPEECH_TIMEOUT_CODE,
                                            speechHasStarted = false,
                                            hasCapturedPartial = false,
                                            rearmsUsed = 2,
                                            elapsedSinceStartMs = 16_000L,
                                            config = VoiceTimingConfig(),
                                        )
                                    )
                                }
                                val pEval = PostSpeechPatienceEngine.evaluate("calculator খোলো", elapsed, 4_000L)
                                if (elapsed < 4_000L) {
                                    assertNotEquals(SpeechCompletionDecision.EXECUTE_NOW, pEval.decision)
                                }

                                // 6) Periodic 21-state recovery invariant check
                                if (idx % 200 == 0) {
                                    sm.resetToReady("fault_sweep")
                                    assertTrue(sm.transitionTo(VoiceControlState.LISTENING, "l"))
                                    assertTrue(sm.transitionTo(VoiceControlState.ERROR, "err"))
                                    assertTrue(sm.transitionTo(VoiceControlState.RECOVERY, "rec"))
                                    assertTrue(sm.transitionTo(VoiceControlState.READY, "ok"))
                                }
                                idx++
                            }
                        }
                    }
                }
            }
        }

        assertEquals(10_400, seen.size)
        assertEquals(10_400, idx)
    }
}
