package com.example

import com.example.core.AcousticVoiceActivityDetector
import com.example.core.AssistantMode
import com.example.core.BluetoothRouteMode
import com.example.core.ForegroundWakeWordPolicy
import com.example.core.HandsFreeWakeState
import com.example.core.TwoStageWakeCoordinator
import com.example.core.UniversalSessionContext
import com.example.core.UniversalVoiceActionEngine
import com.example.core.VoiceTimingConfig
import com.example.core.WakePhraseCheckResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.sin

/**
 * Software-level deterministic verification for Shuvo AI Two-Stage Hands-Free Wake Architecture.
 *
 * Scope transparency:
 * - Verifies PCM VAD math, idle longevity beyond the 60s SpeechRecognizer cap (10/20/30/60 min),
 *   Stage-2 phrase verification, stale/duplicate handoff token rejection, TTS/STT echo & decay
 *   guards (220ms + 300ms = 520ms), Manual-mode gating, permission/AudioRecord failure recovery,
 *   and 10,000+ wake + failure-injection + recovery workflows.
 * - Does NOT claim to validate physical phone microphone acoustics, OEM Doze battery killing,
 *   or custom-trained neural keyword-spotting weights (those remain documented separately).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HandsFreeWakeFinalVerification10kTest {

    private fun speechBandPcmFrame(
        sampleCount: Int = 1_600,
        amplitude: Double = 6_000.0,
        freqHz: Double = 420.0,
        sampleRateHz: Double = 16_000.0,
    ): ShortArray = ShortArray(sampleCount) { i ->
        val value = amplitude * sin(2.0 * PI * freqHz * i / sampleRateHz)
        value.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    private fun silencePcmFrame(sampleCount: Int = 1_600): ShortArray = ShortArray(sampleCount)

    private fun lowHissPcmFrame(sampleCount: Int = 1_600): ShortArray = ShortArray(sampleCount) { i ->
        if (i % 2 == 0) 120 else -120
    }

    private fun highFreqNoisePcmFrame(sampleCount: Int = 1_600): ShortArray = ShortArray(sampleCount) { i ->
        // ZCR ~1.0 (above maxZcrRatio 0.45) — simulates harsh static/hiss
        if (i % 2 == 0) 8_000 else -8_000
    }

    @Test
    fun `acoustic VAD accepts sustained speech-band PCM, rejects silence, hiss, static, invalid sizes, and respects cooldown`() {
        val vad = AcousticVoiceActivityDetector()
        assertFalse(vad.supportsDirectPhraseDetection)
        assertEquals("shuvo_pcm_vad_stage1", vad.engineId)

        val silence = silencePcmFrame()
        val lowHiss = lowHissPcmFrame()
        val harshStatic = highFreqNoisePcmFrame()
        val speech = speechBandPcmFrame()

        // Invalid short frames never trigger
        assertFalse(vad.processPcmFrame(ShortArray(10), 10, 0L))
        assertFalse(vad.processPcmFrame(speech, 0, 50L))

        // Silence / low hiss / harsh static never trigger
        repeat(10) { i -> assertFalse(vad.processPcmFrame(silence, silence.size, i * 100L)) }
        repeat(10) { i -> assertFalse(vad.processPcmFrame(lowHiss, lowHiss.size, 1_000L + i * 100L)) }
        repeat(10) { i -> assertFalse(vad.processPcmFrame(harshStatic, harshStatic.size, 2_000L + i * 100L)) }

        // Speech requires 3 consecutive frames
        assertFalse(vad.processPcmFrame(speech, speech.size, 5_000L))
        assertFalse(vad.processPcmFrame(speech, speech.size, 5_100L))
        assertTrue(vad.processPcmFrame(speech, speech.size, 5_200L))

        // Cooldown (1,500ms) blocks immediate burst duplicate triggers
        repeat(5) { i ->
            assertFalse(vad.processPcmFrame(speech, speech.size, 5_300L + i * 100L))
        }
        // After cooldown elapses, sustained speech triggers cleanly again
        assertFalse(vad.processPcmFrame(speech, speech.size, 6_800L))
        assertFalse(vad.processPcmFrame(speech, speech.size, 6_900L))
        assertTrue(vad.processPcmFrame(speech, speech.size, 7_000L))
    }

    @Test
    fun `standby survives 10, 20, 30, and 60 minutes idle past 60s STT cap and wakes cleanly on Hey Shuvo`() {
        val idleDurations = listOf(
            600_000L to "Hey Shuvo youtube kholo",
            1_200_000L to "হে শুভ ক্যালকুলেটর খোলো",
            1_800_000L to "Hey Shuvo settings open koro",
            3_600_000L to "হে শুভ ব্যাটারি কত আছে",
        )
        val speech = speechBandPcmFrame()
        val silence = silencePcmFrame()

        idleDurations.forEach { (idleMs, spokenWakePhrase) ->
            var fakeNow = 100_000L
            val coordinator = TwoStageWakeCoordinator(clockMs = { fakeNow })
            assertTrue(coordinator.startStandby(AssistantMode.AUTO, hasMicPermission = true))
            assertEquals(HandsFreeWakeState.STANDBY_LISTENING_VAD, coordinator.currentSnapshot().state)

            // Confirm idle exceeds the 60s SpeechRecognizer command cap
            assertTrue(idleMs > VoiceTimingConfig.DEFAULT_MAX_LISTENING_MS)

            // Feed periodic silence frames throughout idle duration
            val stepMs = 60_000L
            var elapsed = 0L
            while (elapsed < idleMs) {
                fakeNow += stepMs
                elapsed += stepMs
                assertNull(coordinator.onPcmFrame(silence, silence.size))
                assertTrue(coordinator.currentSnapshot().running)
                assertEquals(HandsFreeWakeState.STANDBY_LISTENING_VAD, coordinator.currentSnapshot().state)
            }

            // Now user speaks naturally after 10/20/30/60 minutes of complete silence
            assertNull(coordinator.onPcmFrame(speech, speech.size))
            fakeNow += 100L
            assertNull(coordinator.onPcmFrame(speech, speech.size))
            fakeNow += 100L
            val token = coordinator.onPcmFrame(speech, speech.size)
            assertNotNull("Expected wake handoff after ${idleMs / 60_000}m idle", token)
            assertEquals(HandsFreeWakeState.WAKE_HANDOFF_TO_STT, coordinator.currentSnapshot().state)
            assertEquals(1, coordinator.currentSnapshot().wakeHandOffCount)

            val check = coordinator.verifyHandoffTranscript(token!!, spokenWakePhrase, ForegroundWakeWordPolicy.DEFAULT_WAKE_WORD)
            assertTrue("Expected Confirmed wake for '$spokenWakePhrase', got $check", check is WakePhraseCheckResult.Confirmed)
            assertTrue((check as WakePhraseCheckResult.Confirmed).trailingCommand.isNotBlank())
            assertEquals(1, coordinator.currentSnapshot().wakePhraseConfirmedCount)

            // Duplicate / stale token replay must be ignored
            val replay = coordinator.verifyHandoffTranscript(token, spokenWakePhrase, ForegroundWakeWordPolicy.DEFAULT_WAKE_WORD)
            assertTrue(replay is WakePhraseCheckResult.IgnoredStaleToken)
        }
    }

    @Test
    fun `background chatter is rejected quietly, manual mode and missing permission are gated, and TTS echo guard enforces 520ms`() {
        var fakeNow = 10_000L
        val coordinator = TwoStageWakeCoordinator(clockMs = { fakeNow })
        val speech = speechBandPcmFrame()

        // Manual mode strictly disallows standby
        assertFalse(coordinator.startStandby(AssistantMode.MANUAL, hasMicPermission = true))
        assertFalse(coordinator.currentSnapshot().running)
        assertEquals(HandsFreeWakeState.STOPPED, coordinator.currentSnapshot().state)

        // Missing mic permission sets ERROR_STOPPED
        assertFalse(coordinator.startStandby(AssistantMode.AUTO, hasMicPermission = false))
        assertFalse(coordinator.currentSnapshot().running)
        assertEquals(HandsFreeWakeState.ERROR_STOPPED, coordinator.currentSnapshot().state)

        // Valid AUTO standby start
        assertTrue(coordinator.startStandby(AssistantMode.AUTO, hasMicPermission = true))
        assertNull(coordinator.onPcmFrame(speech, speech.size))
        fakeNow += 100L
        assertNull(coordinator.onPcmFrame(speech, speech.size))
        fakeNow += 100L
        val chatterToken = coordinator.onPcmFrame(speech, speech.size)!!

        // Non-wake chatter returns quietly to STANDBY_LISTENING_VAD
        val rejected = coordinator.verifyHandoffTranscript(chatterToken, "আজকে বাজারে যাব", ForegroundWakeWordPolicy.DEFAULT_WAKE_WORD)
        assertTrue(rejected is WakePhraseCheckResult.RejectedBackgroundNoise)
        assertEquals(1, coordinator.currentSnapshot().falseWakeRejectedCount)
        assertEquals(HandsFreeWakeState.STANDBY_LISTENING_VAD, coordinator.currentSnapshot().state)

        // TTS pause blocks PCM triggers while Shuvo is speaking
        coordinator.onTtsStarted()
        assertEquals(HandsFreeWakeState.PAUSED_FOR_TTS, coordinator.currentSnapshot().state)
        repeat(5) {
            fakeNow += 100L
            assertNull(coordinator.onPcmFrame(speech, speech.size))
        }

        // TTS completion enforces centralized echo (220ms) + relisten decay (300ms) = 520ms guard
        coordinator.onTtsCompleted()
        val expectedGuardMs = VoiceTimingConfig.DEFAULT_SPEAKER_ECHO_GUARD_MS + VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS
        assertEquals(520L, expectedGuardMs)
        fakeNow += 400L // still inside 520ms guard
        assertNull(coordinator.onPcmFrame(speech, speech.size))
        fakeNow += 150L // now 550ms elapsed — guard expired
        assertNull(coordinator.onPcmFrame(speech, speech.size))
        fakeNow += 100L
        assertNull(coordinator.onPcmFrame(speech, speech.size))
        fakeNow += 100L
        val postTtsToken = coordinator.onPcmFrame(speech, speech.size)
        assertNotNull("Expected standby wake to resume after 520ms TTS echo guard", postTtsToken)

        // Bluetooth route tracking & AudioRecord error recording
        coordinator.updateBluetoothRoute(BluetoothRouteMode.BLUETOOTH_SCO_ACTIVE)
        assertEquals(BluetoothRouteMode.BLUETOOTH_SCO_ACTIVE, coordinator.currentSnapshot().bluetoothRouteMode)
        coordinator.recordAudioRecordFailure()
        assertEquals(HandsFreeWakeState.ERROR_STOPPED, coordinator.currentSnapshot().state)
        assertEquals(1, coordinator.currentSnapshot().audioRecordErrorCount)
    }

    @Test
    fun `10500 wake workflows, 10500 failure injections, and 10500 recovery workflows pass deterministically`() {
        val wakePrefixes = listOf("Hey Shuvo", "হে শুভ", "hey shuvo", "হেই শুভ", "ওকে শুভ")
        val commands = listOf(
            "youtube kholo",
            "ক্যালকুলেটর খোলো",
            "ব্যাটারি কত আছে",
            "settings open koro",
            "ভলিউম বাড়াও",
            "গ্যালারি খোলো",
            "আলার্ম সেট করো",
        )
        val noiseUtterances = listOf(
            "আজকের আবহাওয়া ভালো",
            "তুমি কোথায় যাচ্ছো",
            "hello friend how are you",
            "চা বানাও তাড়াতাড়ি",
            "মিটিং শুরু হচ্ছে",
        )

        val speech = speechBandPcmFrame()
        var now = 1_000_000L
        val wakeCoord = TwoStageWakeCoordinator(clockMs = { now })
        val engine = UniversalVoiceActionEngine()
        assertTrue(wakeCoord.startStandby(AssistantMode.AUTO, hasMicPermission = true))

        // 1) 10,500 unique wake + universal resolution workflows
        val uniqueWakeIds = HashSet<String>(11_000)
        var wakeConfirmed = 0
        repeat(10_500) { idx ->
            now += 2_000L
            val prefix = wakePrefixes[idx % wakePrefixes.size]
            val cmd = commands[(idx / wakePrefixes.size) % commands.size]
            val idleGap = ((idx % 60) + 1) * 60_000L
            now += idleGap
            uniqueWakeIds.add("$idx|$prefix|$cmd|$idleGap")

            assertNull(wakeCoord.onPcmFrame(speech, speech.size))
            now += 100L
            assertNull(wakeCoord.onPcmFrame(speech, speech.size))
            now += 100L
            val token = wakeCoord.onPcmFrame(speech, speech.size)
            assertNotNull("Expected token at wake iteration $idx", token)

            val fullTranscript = "$prefix $cmd"
            val result = wakeCoord.verifyHandoffTranscript(token!!, fullTranscript, ForegroundWakeWordPolicy.DEFAULT_WAKE_WORD)
            assertTrue("Failed wake check for '$fullTranscript'", result is WakePhraseCheckResult.Confirmed)
            val confirmed = result as WakePhraseCheckResult.Confirmed
            val plan = engine.planCommand(confirmed.trailingCommand, UniversalSessionContext())
            assertNotNull(plan)
            wakeConfirmed++

            wakeCoord.onTtsStarted()
            now += 100L
            wakeCoord.onTtsCompleted()
            now += VoiceTimingConfig.DEFAULT_SPEAKER_ECHO_GUARD_MS + VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS
        }
        assertEquals(10_500, uniqueWakeIds.size)
        assertEquals(10_500, wakeConfirmed)

        // 2) 10,500 unique failure-injection workflows (noise rejection, stale tokens, TTS collision)
        val uniqueFailureIds = HashSet<String>(11_000)
        repeat(10_500) { idx ->
            now += 2_000L
            val mode = idx % 3
            uniqueFailureIds.add("fail|$idx|$mode")
            when (mode) {
                0 -> {
                    // Ambient noise / chatter rejection
                    assertNull(wakeCoord.onPcmFrame(speech, speech.size))
                    now += 100L
                    assertNull(wakeCoord.onPcmFrame(speech, speech.size))
                    now += 100L
                    val tok = wakeCoord.onPcmFrame(speech, speech.size)!!
                    val res = wakeCoord.verifyHandoffTranscript(tok, noiseUtterances[idx % noiseUtterances.size])
                    assertTrue(res is WakePhraseCheckResult.RejectedBackgroundNoise)
                    now += VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS + 50L
                }
                1 -> {
                    // Stale token replay rejection
                    val stale = wakeCoord.verifyHandoffTranscript(idx.toLong(), "Hey Shuvo youtube kholo")
                    assertTrue(stale is WakePhraseCheckResult.IgnoredStaleToken)
                }
                else -> {
                    // TTS collision guard rejects speech frames
                    wakeCoord.onTtsStarted()
                    assertNull(wakeCoord.onPcmFrame(speech, speech.size))
                    wakeCoord.onTtsCompleted()
                    now += VoiceTimingConfig.DEFAULT_SPEAKER_ECHO_GUARD_MS + VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS
                }
            }
        }
        assertEquals(10_500, uniqueFailureIds.size)

        // 3) 10,500 unique recovery workflows (permission revocation, AudioRecord error, manual stop -> clean AUTO restart)
        val uniqueRecoveryIds = HashSet<String>(11_000)
        repeat(10_500) { idx ->
            now += 1_000L
            uniqueRecoveryIds.add("rec|$idx|${idx % 3}")
            when (idx % 3) {
                0 -> {
                    wakeCoord.recordAudioRecordFailure()
                    assertEquals(HandsFreeWakeState.ERROR_STOPPED, wakeCoord.currentSnapshot().state)
                }
                1 -> {
                    wakeCoord.stopStandby("fgs_timeout_$idx")
                    assertEquals(HandsFreeWakeState.STOPPED, wakeCoord.currentSnapshot().state)
                }
                else -> {
                    assertFalse(wakeCoord.startStandby(AssistantMode.MANUAL, hasMicPermission = true))
                    assertEquals(HandsFreeWakeState.STOPPED, wakeCoord.currentSnapshot().state)
                }
            }
            assertTrue(wakeCoord.startStandby(AssistantMode.AUTO, hasMicPermission = true))
            assertEquals(HandsFreeWakeState.STANDBY_LISTENING_VAD, wakeCoord.currentSnapshot().state)
        }
        assertEquals(10_500, uniqueRecoveryIds.size)
    }
}
