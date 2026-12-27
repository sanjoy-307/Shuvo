package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.core.OfflineCommandParser
import com.example.core.PreSpeechPatiencePolicy
import com.example.core.TranscriptStabilizer
import com.example.core.VoiceCandidateSpec
import com.example.core.VoiceContextSnapshot
import com.example.core.VoiceController
import com.example.core.VoicePersonaSelector
import com.example.core.VoicePhase
import com.example.core.VoicePipelineStage
import com.example.core.VoiceStateTransitionValidator
import com.example.core.VoiceTimingConfig
import com.example.core.VoiceTraceRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Zero-Trust Voice, Persona, Stabilizer, Human-Like Bangla/Banglish/English,
 * and 1-to-20 Action Compound Command Stress Suite.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ZeroTrustVoiceAndCompoundStressTest {

    @Test
    fun placeholder_sharedHelper_matchesAllHintsAndRejectsRealSpeech() {
        val placeholders = listOf(
            "", "   ", "\n\t",
            "শুনছি...", "শুনছি... কথা বলুন", "কথা বোঝা হচ্ছে...",
            "listening...", "LISTENING...", "  শুনছি... কথা বলুন  ",
        )
        placeholders.forEach { p ->
            assertTrue("Expected placeholder: '$p'", TranscriptStabilizer.isPlaceholder(p))
        }
        val realUtterances = listOf(
            "YouTube খোলো", "শুনছি গান", "ভলিউম কমাও", "hello", "listening music",
            "কথা বোঝা যাচ্ছে না", "শুনছি খবর", "spotify", "back", "home",
        )
        realUtterances.forEach { u ->
            assertFalse("Must NOT treat real utterance as placeholder: '$u'", TranscriptStabilizer.isPlaceholder(u))
        }
    }

    @Test
    fun voicePersonaSelector_tokenBoundary_avoidsFalseSubstringsAndPicksRealVoices() {
        val neutralWordsThatPreviouslyMismatched = listOf(
            "friendly-voice", "vendor-tts-v1", "extended-pack", "weekend-bn",
            "arena-speech", "enable-hd", "french-natural", "encoded-audio",
            "axiom-voice", "biom-speaker", "fiscal-engine", "violin-tone",
            "biobox-tts", "biometric-en", "projects-voice",
        )
        neutralWordsThatPreviouslyMismatched.forEach { name ->
            val spec = VoiceCandidateSpec(name, "bn-BD", 400, false)
            assertFalse("False male match on '$name'", VoicePersonaSelector.isLikelyMale(spec))
            assertFalse("False female match on '$name'", VoicePersonaSelector.isLikelyFemale(spec))
        }

        val realMales = listOf(
            "bn-in-x-bnm-local", "en-us-x-iom-network", "en-us-x-iog-local",
            "en-us-x-tpd-network", "bn-bd-x-ban#male", "samsung-male-1",
            "hi-in-madhur", "bn-in_male", "tts-voice-m-01",
        )
        realMales.forEach { name ->
            val spec = VoiceCandidateSpec(name, "bn-BD", 400, false)
            assertTrue("Missed male voice '$name'", VoicePersonaSelector.isLikelyMale(spec))
            assertFalse("Male misclassified as female '$name'", VoicePersonaSelector.isLikelyFemale(spec))
        }

        val realFemales = listOf(
            "en-us-x-sfg-local", "en-us-x-tpc-network", "bn-in-x-bnx-local",
            "bn-bd-x-bdf-network", "en-in-x-ena-local", "en-in-x-enc-local",
            "en-in-x-end-local", "bn-bd-x-bfb#female", "swara-neural", "priya-tts",
            "heera_female", "ananya",
        )
        realFemales.forEach { name ->
            val spec = VoiceCandidateSpec(name, "bn-BD", 400, true)
            assertTrue("Missed female voice '$name'", VoicePersonaSelector.isLikelyFemale(spec))
            assertFalse("Female misclassified as male '$name'", VoicePersonaSelector.isLikelyMale(spec))
        }

        // Feature metadata override always wins
        val featMale = VoiceCandidateSpec("neutral-sfg-pack", "bn-BD", 500, true, setOf("gender=male"))
        assertTrue(VoicePersonaSelector.isLikelyMale(featMale))
        val featFemale = VoiceCandidateSpec("neutral-iom-pack", "bn-BD", 500, true, setOf("gender=female"))
        assertTrue(VoicePersonaSelector.isLikelyFemale(featFemale))
        assertFalse(VoicePersonaSelector.isLikelyMale(featFemale))

        // Selection consistently prefers female Bangla over higher-quality male Bangla
        val pool = listOf(
            VoiceCandidateSpec("bn-bd-x-ban-local", "bn-BD", 500, true, setOf("gender=male")),
            VoiceCandidateSpec("bn-bd-x-bdf-local", "bn-BD", 400, false),
            VoiceCandidateSpec("en-us-x-sfg-network", "en-US", 500, true),
        )
        val picked = VoicePersonaSelector.selectBestFemaleVoice(pool, preferBangla = true)
        assertNotNull(picked)
        assertEquals("bn-bd-x-bdf-local", picked!!.first.name)
        assertTrue(picked.second)
    }

    @Test
    fun preSpeechPatiencePolicy_exhaustiveBoundaryMatrix() {
        val cfg = VoiceTimingConfig()
        val errorCodes = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13)
        val rearmsRange = 0..4
        val elapsedRange = listOf(0L, 1_000L, 5_000L, 11_999L, 12_000L, 15_000L)
        var checks = 0
        for (code in errorCodes) {
            for (speechStarted in listOf(false, true)) {
                for (hasPartial in listOf(false, true)) {
                    for (rearms in rearmsRange) {
                        for (elapsed in elapsedRange) {
                            val actual = PreSpeechPatiencePolicy.shouldSilentlyRearm(
                                errorCode = code,
                                speechHasStarted = speechStarted,
                                hasCapturedPartial = hasPartial,
                                rearmsUsed = rearms,
                                elapsedSinceStartMs = elapsed,
                                config = cfg,
                            )
                            val expected = !speechStarted && !hasPartial &&
                                (code == 6 || code == 7) &&
                                rearms < cfg.maxPreSpeechRearms &&
                                elapsed < cfg.preSpeechPatienceBudgetMs
                            assertEquals(
                                "Mismatch code=$code started=$speechStarted partial=$hasPartial rearms=$rearms elapsed=$elapsed",
                                expected, actual
                            )
                            checks++
                        }
                    }
                }
            }
        }
        assertTrue("Expected exhaustive matrix >= 1000 checks, got $checks", checks >= 1000)
    }

    @Test
    fun voiceStateTransitionValidator_allPairsChecked() {
        val phases = VoicePhase.entries
        var count = 0
        for (from in phases) {
            for (to in phases) {
                val allowed = VoiceStateTransitionValidator.isAllowed(from, to)
                // Self-transitions and returning to IDLE must always be safe
                if (from == to || to == VoicePhase.IDLE) {
                    assertTrue("Transition $from -> $to must be allowed", allowed)
                }
                count++
            }
        }
        assertEquals(36, count)
        assertFalse(VoiceStateTransitionValidator.isAllowed(VoicePhase.SPEAKING, VoicePhase.EXECUTING))
        assertFalse(VoiceStateTransitionValidator.isAllowed(VoicePhase.LISTENING, VoicePhase.SPEAKING))
    }

    @Test
    fun transcriptStabilizer_multiPauseAndTruncationAndPlaceholderSafety() {
        val st = TranscriptStabilizer()
        assertEquals("", st.onPartial("শুনছি... কথা বলুন"))
        assertFalse(st.hasSpeech())
        st.onPartial("আচ্ছা শুভ")
        st.onPartial("আচ্ছা শুভ ইউটিউব খোলো")
        assertEquals("আচ্ছা শুভ ইউটিউব খোলো", st.onPartial("শুনছি... কথা বলুন"))
        assertEquals("আচ্ছা শুভ ইউটিউব খোলো", st.onPartial("কথা বোঝা হচ্ছে..."))
        // Truncated late partial must not erase already-heard words
        assertEquals("আচ্ছা শুভ ইউটিউব খোলো", st.onPartial("আচ্ছা শুভ"))
        // Multi-pause stitching
        st.commitActiveSegment()
        st.onPartial("এবং ভলিউম বাড়াও")
        assertEquals("আচ্ছা শুভ ইউটিউব খোলো এবং ভলিউম বাড়াও", st.bestTranscript())
        // Empty final salvages full stitched transcript
        val salvaged = st.resolveFinalAlternatives(emptyList())
        assertEquals(listOf("আচ্ছা শুভ ইউটিউব খোলো এবং ভলিউম বাড়াও"), salvaged)
        // Reset clears everything
        st.reset()
        assertFalse(st.hasSpeech())
        assertEquals("", st.bestTranscript())
    }

    @Test
    fun voiceController_speakReturnsFalseWhenNotReadyOrBlankOrReleased() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val vc = VoiceController(ctx)
        assertFalse(vc.speak(""))
        assertFalse(vc.speak("   "))
        assertFalse(vc.speak("হ্যালো")) // TTS not ready in headless Robolectric
        assertFalse(vc.speakSlowEnglish("hello"))
        vc.stopListening()
        vc.stopSpeaking()
        shadowOf(Looper.getMainLooper()).idle()
        vc.release()
        assertFalse(vc.speak("after release"))
        assertFalse(vc.isListening())
        assertFalse(vc.isSpeaking())
    }

    @Test
    fun voiceTraceRecorder_monotonicAndSessionIsolatedAndBounded() {
        var now = 100L
        val recorder = VoiceTraceRecorder(clockMs = { now += 10L; now }, maxRetainedEvents = 16)
        recorder.beginSession(1L, "start")
        recorder.mark(1L, VoicePipelineStage.LISTENING_STARTED)
        recorder.mark(1L, VoicePipelineStage.READY_FOR_SPEECH)
        recorder.mark(1L, VoicePipelineStage.SPEECH_STARTED)
        recorder.mark(1L, VoicePipelineStage.PRE_SPEECH_REARM)
        // Stale session event must be ignored
        recorder.mark(999L, VoicePipelineStage.ERROR, "stale")
        assertFalse(recorder.snapshot().any { it.stage == VoicePipelineStage.ERROR })
        val summary = recorder.summarize()
        assertEquals(1, summary.preSpeechRearms)
        assertTrue(summary.startToReadyMs >= 0L)
        assertTrue(summary.formatLogLine().contains("session=1"))

        // Overflow ring buffer remains capped
        repeat(40) { recorder.mark(1L, VoicePipelineStage.PARTIAL_UPDATED, "p$it") }
        assertEquals(16, recorder.snapshot().size)
    }

    @Test
    fun humanLikeBanglaBanglishEnglish_naturalCommandsAndSelfCorrections() {
        val activeCtx = VoiceContextSnapshot(
            lastOpenedApp = "Spotify",
            lastActionType = "OPEN_APP",
            lastTimestampMs = System.currentTimeMillis(),
        )
        // Hesitation + "ওই যে" phrasing
        val spotify = OfflineCommandParser.parse("আচ্ছা শোনো, ওই যে Spotify-টা খুলে দাও")
        assertNotNull(spotify)
        assertEquals("OPEN_APP", spotify!!.actionType)
        assertTrue(spotify.targetValue.contains("Spotify", ignoreCase = true))

        // Self-correction overrides first app
        val corrected = OfflineCommandParser.parse("না না, Spotify না, YouTube খোলো")
        assertNotNull(corrected)
        assertEquals("OPEN_APP", corrected!!.actionType)
        assertTrue(corrected.targetValue.contains("YouTube", ignoreCase = true))

        // Natural volume with "টা" and "একটু"
        val volDown1 = OfflineCommandParser.parse("ভলিউমটা একটু কমাও")
        assertNotNull(volDown1)
        assertEquals("MEDIA_CONTROL", volDown1!!.actionType)
        assertEquals("VOLUME_DOWN", volDown1.targetValue)

        // Context follow-ups
        val volDownMore = OfflineCommandParser.parse("আরও একটু কমাও", activeCtx)
        assertNotNull(volDownMore)
        assertEquals("VOLUME_DOWN", volDownMore!!.targetValue)

        val volUpAgain = OfflineCommandParser.parse("ঠিক আছে এখন আবার বাড়াও", activeCtx)
        assertNotNull(volUpAgain)
        assertEquals("VOLUME_UP", volUpAgain!!.targetValue)

        // Vague / ambiguous / filler / no-target must NEVER fire a random app
        val mustBeNull = listOf(
            "এক মিনিট দাঁড়াও... এখন খুলে দাও",
            "ওইটা বন্ধ করো... না, অন্যটা",
            "আজকে... মানে কালকের তারিখটা বলো",
            "আরও একটু কমাও", // empty context -> null!
            "আবার বাড়াও", // empty context -> null!
            "uh um wait",
            "হুমম আচ্ছা",
            "ক্যামেরা কী?",
            "গতকাল অনেক ছবি তুলেছি",
            "Forget it",
            "না, এটা না",
            "বন্ধ করো না",
            "ওইটা করো",
            "কিছু না",
        )
        mustBeNull.forEach { u ->
            assertNull("Expected null for ambiguous/unsafe utterance: '$u'", OfflineCommandParser.parse(u, VoiceContextSnapshot()))
        }
    }

    @Test
    fun compoundCommands_1To20Actions_andContextChainingAnd21Cap() {
        val stepPool = listOf(
            "YouTube খোলো",
            "ভলিউম বাড়াও",
            "ভলিউম কমাও",
            "মিউট করো",
            "আনমিউট করো",
            "হোমে যাও",
            "পিছনে যাও",
            "ক্যামেরা খোলো",
            "গ্যালারি খোলো",
            "রিসেন্ট অ্যাপ",
            "নোটিফিকেশন দেখাও",
            "কুইক সেটিংস",
            "ব্যাটারি কত",
            "কয়টা বাজে",
            "ক্যালকুলেটর খোলো",
            "ক্যালেন্ডার খোলো",
            "Settings খোলো",
            "Play Store খোলো",
            "Maps খোলো",
            "Chrome খোলো",
        )
        // Verify every single chain length from 1 to 20 actions!
        for (n in 1..20) {
            val joined = stepPool.take(n).joinToString(" এবং ")
            val split = OfflineCommandParser.splitCompoundCommands(joined)
            assertEquals("Chain length $n failed for: $joined", n, split.size)
        }
        // 21 steps exceeds MAX_COMPOUND_STEPS (20), so it must NOT split
        val over20 = (stepPool + "ভলিউম বাড়াও").joinToString(" এবং ")
        assertEquals(1, OfflineCommandParser.splitCompoundCommands(over20).size)

        // Semicolon & comma separators
        assertEquals(3, OfflineCommandParser.splitCompoundCommands("Spotify খোলো; ভলিউম বাড়াও; হোমে যাও").size)
        assertEquals(3, OfflineCommandParser.splitCompoundCommands("open camera, volume up, go home").size)

        // Context-dependent chained command ("Spotify খোলো এবং ভলিউম বাড়াও তারপর আরও একটু বাড়াও")
        val chainedCtx = OfflineCommandParser.splitCompoundCommands("Spotify খোলো এবং ভলিউম বাড়াও তারপর আরও একটু বাড়াও")
        assertEquals(3, chainedCtx.size)

        // Mid-chain unknown segment must prevent partial split
        val badChain = OfflineCommandParser.splitCompoundCommands("YouTube খোলো এবং ব্লা ব্লা ফুবার গিজমো তারপর ভলিউম বাড়াও")
        assertEquals(1, badChain.size)
    }

    @Test
    fun sequentialStress_500MixedVoiceCommands_neverThrowsAndParsesFast() {
        val seeds = listOf(
            "হে শুভ YouTube খোলো",
            "ভলিউম ৫০% করো",
            "250 গুণ 4 হিসাব করো",
            "5 km সমান কত মিটার",
            "আজ বাংলা কত তারিখ?",
            "focus timer 25 মিনিট করো",
            "1000 টাকার 20% ছাড় কত?",
            "৫০০ টাকা খরচ খাবারে",
            "সকাল ৭টায় অ্যালার্ম দাও",
            "ম্যাপে ধানমন্ডি খুঁজো",
            "YouTube-এ বাংলা গান খুঁজো",
            "ক্যামেরা খোলো এবং ভলিউম কমাও",
            "বিকাশে ৫০০ টাকা পাঠাও",
            "সব ছবি ডিলিট করো",
            "আচ্ছা শোনো, ওই যে Spotify-টা খুলে দাও",
            "ভলিউমটা একটু কমাও",
            "স্ক্রিনশট নাও",
            "ব্যাটারি কত?",
            "এখন কয়টা বাজে?",
            "শপিং লিস্টে দুধ যোগ করো",
        )
        val startNs = System.nanoTime()
        var nonNull = 0
        val nullSeeds = linkedSetOf<String>()
        for (i in 0 until 500) {
            val raw = seeds[i % seeds.size] + if (i % 7 == 0) "!" else if (i % 5 == 0) "।" else ""
            val res = OfflineCommandParser.parse(raw)
            if (res != null) nonNull++ else nullSeeds.add(seeds[i % seeds.size])
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertEquals("Failed seeds: $nullSeeds", 500, nonNull)
        assertTrue("500 parses should complete quickly, took ${elapsedMs}ms", elapsedMs < 8_000L)
    }
}
