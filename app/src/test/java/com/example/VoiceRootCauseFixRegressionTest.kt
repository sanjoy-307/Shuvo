package com.example

import com.example.core.AcousticVoiceActivityDetector
import com.example.core.AssistantMode
import com.example.core.HandsFreeWakeState
import com.example.core.LocalSmartReplyFallback
import com.example.core.TwoStageWakeCoordinator
import com.example.core.VoiceCandidateSpec
import com.example.core.VoicePersonaSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * Targeted JVM regression tests for the concrete voice, wake, TTS, and local fallback
 * root causes identified during the real-device blocker audit.
 *
 * NOTE: These JVM tests verify logic/state transitions only; they do NOT replace
 * real physical Android microphone/STT/TTS/wake testing.
 */
class VoiceRootCauseFixRegressionTest {

    private fun sineFrame(samples: Int = 512, amp: Double, freqHz: Double = 220.0, sampleRate: Double = 16_000.0): ShortArray =
        ShortArray(samples) { i ->
            (amp * sin(2.0 * PI * freqHz * i / sampleRate)).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

    private fun highFreqNoiseFrame(samples: Int = 512, amp: Int = 1_200): ShortArray =
        ShortArray(samples) { i -> if (i % 2 == 0) amp.toShort() else (-amp).toShort() }

    @Test
    fun `vad detects normal low voice and survives single consonant dip frame`() {
        val vad = AcousticVoiceActivityDetector()
        // Amplitude 600 sine => RMS ~424 (previously missed completely by hardcoded 900 threshold!)
        val voice = sineFrame(amp = 600.0)
        val dip = sineFrame(amp = 280.0) // RMS ~198 (>= half of 336 adaptive floor)

        assertFalse(vad.processPcmFrame(voice, voice.size, nowMs = 2_000L))
        assertFalse(vad.processPcmFrame(voice, voice.size, nowMs = 2_032L))
        // Consonant dip frame should NOT reset consecutiveSpeechFrames back to zero
        assertFalse(vad.processPcmFrame(dip, dip.size, nowMs = 2_064L))
        // Next voiced frame triggers wake handoff!
        assertTrue(vad.processPcmFrame(voice, voice.size, nowMs = 2_096L))
        assertTrue(vad.lastMeasuredRms > 350.0)
    }

    @Test
    fun `vad rejects silence and high frequency static`() {
        val vad = AcousticVoiceActivityDetector()
        val silence = ShortArray(512)
        val staticHiss = highFreqNoiseFrame(amp = 1_500)

        repeat(6) { idx ->
            assertFalse(vad.processPcmFrame(silence, silence.size, nowMs = 2_000L + idx * 32L))
        }
        repeat(6) { idx ->
            assertFalse(vad.processPcmFrame(staticHiss, staticHiss.size, nowMs = 4_000L + idx * 32L))
        }
    }

    @Test
    fun `vad adaptive noise floor raises threshold against steady ambient hum`() {
        val vad = AcousticVoiceActivityDetector(minRmsThreshold = 320.0, useAdaptiveNoiseFloor = true)
        // Steady ambient hum (amp 420 => RMS ~297) below initial floor (~336)
        val ambientHum = sineFrame(amp = 420.0, freqHz = 120.0)
        repeat(40) { idx ->
            assertFalse(vad.processPcmFrame(ambientHum, ambientHum.size, nowMs = 2_000L + idx * 32L))
        }
        // Soft sound slightly above 320 (RMS ~424) is now suppressed because adaptive floor adapted upward
        val slightlyLouderHum = sineFrame(amp = 600.0, freqHz = 120.0)
        assertFalse(vad.processPcmFrame(slightlyLouderHum, slightlyLouderHum.size, nowMs = 5_000L))
        assertFalse(vad.processPcmFrame(slightlyLouderHum, slightlyLouderHum.size, nowMs = 5_032L))
        assertFalse(vad.processPcmFrame(slightlyLouderHum, slightlyLouderHum.size, nowMs = 5_064L))
    }

    @Test
    fun `wake coordinator recovers cleanly on handoff timeout and ignores stale tokens`() {
        var now = 10_000L
        val coordinator = TwoStageWakeCoordinator(clockMs = { now })
        assertTrue(coordinator.startStandby(AssistantMode.AUTO, hasMicPermission = true))

        val speech = sineFrame(amp = 1_500.0)
        var token: Long? = null
        repeat(3) {
            now += 32L
            token = coordinator.onPcmFrame(speech, speech.size)
        }
        assertNotNull(token)
        assertEquals(HandsFreeWakeState.WAKE_HANDOFF_TO_STT, coordinator.currentSnapshot().state)

        // Stale token must NOT unlock the active handoff
        assertFalse(coordinator.handoffTimedOut(token!! + 99L))
        assertEquals(HandsFreeWakeState.WAKE_HANDOFF_TO_STT, coordinator.currentSnapshot().state)

        // Matching token timeout returns coordinator cleanly to STANDBY_LISTENING_VAD (zero deadlock)
        assertTrue(coordinator.handoffTimedOut(token!!))
        assertEquals(HandsFreeWakeState.STANDBY_LISTENING_VAD, coordinator.currentSnapshot().state)

        // Second timeout call for the same token returns false
        assertFalse(coordinator.handoffTimedOut(token!!))
    }

    @Test
    fun `female voice selector prefers fast on-device female over slow network female`() {
        val candidates = listOf(
            VoiceCandidateSpec("bn-bd-x-bdf-network", "bn-BD", quality = 500, isNetwork = true),
            VoiceCandidateSpec("bn-bd-x-bfb-local", "bn-BD", quality = 400, isNetwork = false),
            VoiceCandidateSpec("bn-bd-x-ban-local", "bn-BD", quality = 500, isNetwork = false),
        )
        val picked = VoicePersonaSelector.selectBestFemaleVoice(candidates, preferBangla = true)
        assertNotNull(picked)
        assertEquals("bn-bd-x-bfb-local", picked!!.first.name)
        assertTrue(picked.second)

        // When only a network female voice exists (and local ones are male), it still picks the network female
        val networkFemaleOnly = listOf(
            VoiceCandidateSpec("bn-bd-x-bdf-network", "bn-BD", quality = 500, isNetwork = true),
            VoiceCandidateSpec("bn-bd-x-ban-local", "bn-BD", quality = 400, isNetwork = false),
        )
        val pickedNet = VoicePersonaSelector.selectBestFemaleVoice(networkFemaleOnly, preferBangla = true)
        assertNotNull(pickedNet)
        assertEquals("bn-bd-x-bdf-network", pickedNet!!.first.name)
        assertTrue(pickedNet.second)
    }

    @Test
    fun `local smart reply fallback answers everyday chat instantly and leaves actions alone`() {
        assertNotNull(LocalSmartReplyFallback.tryReply("হ্যালো"))
        assertNotNull(LocalSmartReplyFallback.tryReply("hello"))
        assertNotNull(LocalSmartReplyFallback.tryReply("কেমন আছো?"))
        assertNotNull(LocalSmartReplyFallback.tryReply("tumi ke"))
        assertNotNull(LocalSmartReplyFallback.tryReply("তুমি কী করতে পারো?"))
        assertNotNull(LocalSmartReplyFallback.tryReply("ধন্যবাদ"))

        // Must NOT intercept real action commands or open-ended questions
        assertNull(LocalSmartReplyFallback.tryReply("ইউটিউব খোলো"))
        assertNull(LocalSmartReplyFallback.tryReply("ঢাকার আবহাওয়া কেমন হবে?"))
        assertNull(LocalSmartReplyFallback.tryReply("মামাকে কল দাও"))
    }
}
