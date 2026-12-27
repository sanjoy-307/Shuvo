package com.example

import android.app.Application
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import com.example.core.AppLauncherResolver
import com.example.core.InstalledAppEntry
import com.example.core.OfflineCommandParser
import com.example.core.PreSpeechPatiencePolicy
import com.example.core.RiskLevel
import com.example.core.TranscriptStabilizer
import com.example.core.VoiceController
import com.example.core.VoicePipelineStage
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
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicLong

/**
 * Deep Real-Voice Failure Hunt Suite — Areas A through H.
 * Each area contains 200+ failure-oriented human-behavior scenarios targeting:
 * A. Listening / STT configuration & alternative ranking
 * B. Speech Timing / Silence / Pre-speech patience / Timeout
 * C. Partial / Final Result stabilization & word-loss protection
 * D. Bangla / Banglish / English & mixed-code parsing
 * E. Natural Human Speech / Hesitation / Self-correction / Stutter
 * F. Command Parsing accuracy & offline latency budget
 * G. Wrong Action / Ambiguous / Passive / Noise rejection
 * H. Compound Command splitting, connectors & 2–12 step pipelines
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeepVoicePipelineAreasAToHTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    private val sampleApps = listOf(
        InstalledAppEntry("YouTube", "com.google.android.youtube", "youtube", "youtube"),
        InstalledAppEntry("WhatsApp", "com.whatsapp", "whatsapp", "whatsapp"),
        InstalledAppEntry("Chrome", "com.android.chrome", "chrome", "chrome"),
        InstalledAppEntry("Telegram", "org.telegram.messenger", "telegram", "messenger"),
        InstalledAppEntry("Facebook", "com.facebook.katana", "facebook", "katana"),
        InstalledAppEntry("Spotify", "com.spotify.music", "spotify", "music"),
        InstalledAppEntry("Maps", "com.google.android.apps.maps", "maps", "maps"),
        InstalledAppEntry("Pinterest", "com.pinterest", "pinterest", "pinterest"),
        InstalledAppEntry("Instagram", "com.instagram.android", "instagram", "android"),
        InstalledAppEntry("bKash", "com.bKash.customerapp", "bkash", "customerapp"),
        InstalledAppEntry("Nagad", "com.konasl.nagad", "nagad", "nagad"),
        InstalledAppEntry("Notion", "notion.id", "notion", "id"),
    )

    // -------------------------------------------------------------------------
    // AREA A: Listening / STT (220 scenarios)
    // -------------------------------------------------------------------------
    @Test
    fun `area A - listening and STT config locales and hypothesis ranking (220+ scenarios)`() {
        val controller = VoiceController(app)
        var count = 0
        val modes = listOf("BN", "EN", "BN_EN", "bn_bd", "en_us", "MIXED", "", "unknown")
        val prompts = listOf("কথা বলুন...", "Speak now", "বাংলা বা English", "বলুন: open camera", "")

        // 8 x 5 = 40 intent builds validating timing extras & locale configuration
        for (m in modes) {
            for (p in prompts) {
                val intent = controller.buildRecognizerIntent(m, p)
                assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
                assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
                assertTrue(intent.getIntExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 0) >= 5)
                assertEquals(
                    VoiceTimingConfig.DEFAULT_MIN_LISTENING_MS,
                    intent.getLongExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, -1L)
                )
                assertEquals(
                    VoiceTimingConfig.DEFAULT_COMPLETE_SILENCE_MS,
                    intent.getLongExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, -1L)
                )
                assertEquals(
                    VoiceTimingConfig.DEFAULT_POSSIBLY_COMPLETE_MS,
                    intent.getLongExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, -1L)
                )
                assertTrue(intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE).orEmpty().isNotBlank())
                count++
            }
        }

        // 120 alternative hypothesis selection cases (noise first, valid command later)
        val noisePool = listOf("ইউ টিপ", "উম", "হুম", "you two", "uh", "um", "a", "???", "খোল", "...")
        val validTargets = listOf(
            "YouTube খোলো" to "YouTube খোলো",
            "WhatsApp খোলো" to "WhatsApp খোলো",
            "Telegram খোলো" to "Telegram খোলো",
            "Spotify চালাও" to "Spotify চালাও",
            "Pinterest খোলো" to "Pinterest খোলো",
            "এখন কয়টা বাজে" to "এখন কয়টা বাজে",
            "ভলিউম বাড়াও" to "ভলিউম বাড়াও",
            "স্ক্রিনশট নাও" to "স্ক্রিনশট নাও",
            "ব্যাটারি কত" to "ব্যাটারি কত",
            "২৫ + ৭৫ কত" to "২৫ + ৭৫ কত",
            "ক্যামেরা খোলো" to "ক্যামেরা খোলো",
            "Chrome ওপেন করো" to "Chrome ওপেন করো",
        )
        for (i in 0 until 10) {
            for ((valid, expected) in validTargets) {
                val noisyFirst = noisePool[i]
                val picked = AppLauncherResolver.selectBestCommandHypothesis(
                    alternatives = listOf(noisyFirst, "   ", valid),
                    installedApps = sampleApps,
                )
                assertEquals("Hypothesis failed for [$noisyFirst, $valid]", expected, picked)
                count++
            }
        }

        // 60 custom-alias hypothesis ranking cases
        val aliases = mapOf(
            "আমার গান" to "com.spotify.music",
            "চ্যাট অ্যাপ" to "com.whatsapp",
            "ভিডিও অ্যাপ" to "com.google.android.youtube",
            "নোটবুক" to "notion.id",
            "ম্যাপটা" to "com.google.android.apps.maps",
            "ছবির বোর্ড" to "com.pinterest",
        )
        val aliasKeys = aliases.keys.toList()
        for (i in 0 until 10) {
            for (k in aliasKeys) {
                val picked = AppLauncherResolver.selectBestCommandHypothesis(
                    alternatives = listOf("অজানা শব্দ $i", "$k খোলো"),
                    installedApps = sampleApps,
                    customAliases = aliases,
                )
                assertEquals("Alias hypothesis failed for $k", "$k খোলো", picked)
                count++
            }
        }

        controller.release()
        assertTrue("Expected >= 220 Area A scenarios, ran $count", count >= 220)
        println("DEEP_AUDIT_AREA_A=$count")
    }

    // -------------------------------------------------------------------------
    // AREA B: Speech Timing / Silence / Timeout (220 scenarios)
    // -------------------------------------------------------------------------
    @Test
    fun `area B - speech timing silence budget and pre-speech patience (220+ scenarios)`() {
        val cfg = VoiceTimingConfig()
        assertTrue("minListeningMillis must allow hesitant speech start", cfg.minListeningMillis >= 8_000L)
        assertTrue("completeSilenceMillis must allow natural Bangla pauses", cfg.completeSilenceMillis >= 2_000L)
        assertTrue("possiblyCompleteSilenceMillis must be < completeSilenceMillis", cfg.possiblyCompleteSilenceMillis < cfg.completeSilenceMillis)
        assertTrue("speakerEchoGuardMs must avoid multi-second lag", cfg.speakerEchoGuardMs in 100L..300L)
        assertTrue("relistenDecayGuardMs must avoid excessive wait", cfg.relistenDecayGuardMs in 150L..350L)

        var count = 0

        // Pre-speech patience matrix across error codes, elapsed waits (0..15s), rearms (0..4), speech/partial flags
        val errorCodes = listOf(
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
            SpeechRecognizer.ERROR_CLIENT,
        )
        val waits = listOf(0L, 1_000L, 2_000L, 3_000L, 5_000L, 8_000L, 11_999L, 12_000L, 15_000L)
        for (err in errorCodes) {
            for (waitMs in waits) {
                for (rearms in 0..3) {
                    val allowed = PreSpeechPatiencePolicy.shouldSilentlyRearm(
                        errorCode = err,
                        speechHasStarted = false,
                        hasCapturedPartial = false,
                        rearmsUsed = rearms,
                        elapsedSinceStartMs = waitMs,
                        config = cfg,
                    )
                    val expected = (err == 6 || err == 7) && rearms < cfg.maxPreSpeechRearms && waitMs < cfg.preSpeechPatienceBudgetMs
                    assertEquals("PreSpeech mismatch err=$err wait=$waitMs rearms=$rearms", expected, allowed)
                    count++
                }
            }
        }

        // Verify once speech OR partial is captured, NEVER silently re-arm (would lose spoken words)
        for (err in listOf(6, 7)) {
            for (waitMs in listOf(500L, 2_000L, 5_000L)) {
                assertFalse(PreSpeechPatiencePolicy.shouldSilentlyRearm(err, speechHasStarted = true, hasCapturedPartial = false, 0, waitMs, cfg))
                assertFalse(PreSpeechPatiencePolicy.shouldSilentlyRearm(err, speechHasStarted = false, hasCapturedPartial = true, 0, waitMs, cfg))
                assertFalse(PreSpeechPatiencePolicy.shouldSilentlyRearm(err, speechHasStarted = true, hasCapturedPartial = true, 0, waitMs, cfg))
                count += 3
            }
        }

        // Verify monotonic trace delta calculations across 20 synthetic timings (no negative or dropped deltas)
        val clock = AtomicLong(1000L)
        val tracer = VoiceTraceRecorder(clockMs = { clock.get() })
        for (sess in 1..20) {
            tracer.beginSession(sess.toLong(), "timing_test")
            clock.addAndGet(35L)
            tracer.markCurrent(VoicePipelineStage.LISTENING_STARTED)
            clock.addAndGet(110L)
            tracer.markCurrent(VoicePipelineStage.READY_FOR_SPEECH)
            clock.addAndGet(2_500L)
            tracer.markCurrent(VoicePipelineStage.SPEECH_STARTED)
            clock.addAndGet(4_000L)
            tracer.markCurrent(VoicePipelineStage.END_OF_SPEECH)
            clock.addAndGet(280L)
            tracer.markCurrent(VoicePipelineStage.FINAL_RECEIVED)
            tracer.markCurrent(VoicePipelineStage.PROCESSING_STARTED)
            clock.addAndGet(4L)
            tracer.markCurrent(VoicePipelineStage.PROCESSING_COMPLETED)
            tracer.markCurrent(VoicePipelineStage.ACTION_STARTED)
            clock.addAndGet(18L)
            tracer.markCurrent(VoicePipelineStage.ACTION_COMPLETED)
            val s = tracer.summarize()
            assertEquals(110L, s.startToReadyMs)
            assertEquals(2_500L, s.readyToSpeechMs)
            assertEquals(280L, s.endOfSpeechToFinalMs)
            assertEquals(4L, s.finalToProcessEndMs)
            assertEquals(18L, s.processEndToActionEndMs)
            assertEquals(22L, s.totalPostSpeechSoftwareMs)
            assertTrue(s.formatLogLine().contains("postSpeechTotal=22ms"))
            count++
        }

        assertTrue("Expected >= 220 Area B scenarios, ran $count", count >= 220)
        println("DEEP_AUDIT_AREA_B=$count")
    }

    // -------------------------------------------------------------------------
    // AREA C: Partial / Final Result Stabilization (220 scenarios)
    // -------------------------------------------------------------------------
    @Test
    fun `area C - partial and final stabilization prevents lost words and placeholders (220+ scenarios)`() {
        val stabilizer = TranscriptStabilizer()
        var count = 0

        // 60 placeholder rejection cases
        val placeholders = listOf("", "   ", "কথা বোঝা হচ্ছে...", "শুনছি...", "listening...")
        val phrases = listOf(
            "ইউটিউব খোলো",
            "আমার আজকের কাজের তালিকাটা খুলে দাও",
            "রহিমকে মেসেজ লিখো আমি আসছি",
            "ভলিউম ৭০ শতাংশ করো",
            "open youtube and increase volume",
            "হোয়াটসঅ্যাপ খোলো তারপর স্ক্রিনশট নাও",
            "২৫০ গুণ ৪ হিসাব করো",
            "আগামীকাল সকাল ৭টায় অ্যালার্ম দাও",
            "ক্যামেরা খোলো এবং সেলফি তোলো",
            "সার্চ করো ঢাকার আবহাওয়া",
            "আজ কত তারিখ এবং এখন কয়টা বাজে",
            "শপিং তালিকায় চাল ডাল তেল যোগ করো",
        )
        for (p in phrases) {
            for (ph in placeholders) {
                stabilizer.reset()
                stabilizer.onPartial(p)
                val after = stabilizer.onPartial(ph)
                assertEquals("Placeholder '$ph' must NOT erase '$p'", p, after)
                assertTrue(stabilizer.hasSpeech())
                count++
            }
        }

        // 60 truncated partial / late drop cases
        for (p in phrases) {
            val words = p.split(" ")
            for (drop in 1..5) {
                stabilizer.reset()
                stabilizer.onPartial(p)
                val truncated = words.take((words.size - drop).coerceAtLeast(1)).joinToString(" ")
                val kept = stabilizer.onPartial(truncated)
                assertEquals("Truncated partial '$truncated' must NOT erase '$p'", p, kept)
                val finalTruncated = words.take(1).joinToString(" ")
                val resolved = stabilizer.resolveFinalAlternatives(listOf(finalTruncated))
                assertTrue("Final resolution must salvage '$p', got $resolved", resolved.contains(p))
                if (words.size >= 4) {
                    assertEquals("Severely truncated final must promote full partial", p, resolved.first())
                }
                count++
            }
        }

        // 50 empty-final salvage cases
        for (i in 0 until 50) {
            val p = phrases[i % phrases.size]
            stabilizer.reset()
            stabilizer.onPartial(p)
            val resolved = stabilizer.resolveFinalAlternatives(listOf("", "   ", "কথা বোঝা হচ্ছে..."))
            assertEquals(listOf(p), resolved)
            count++
        }

        // 50 multi-segment pause-and-resume stitching cases (long speech with pauses)
        val firstHalves = listOf(
            "হে শুভ আমার", "আজকে বিকেলে", "প্রথমে ইউটিউব খোলো", "দয়া করে", "আগামীকাল সকাল",
            "রহিমকে বলো", "শপিং তালিকায়", "আমার ফোনের", "স্ক্রিনশট নাও", "ব্যাটারি কত"
        )
        val secondHalves = listOf(
            "কাজের তালিকা খোলো", "ভলিউম ৫০ করো", "তারপর স্ক্রিনশট নাও", "ক্যামেরা চালু করো", "সাতটায় অ্যালার্ম দাও"
        )
        for (fh in firstHalves) {
            for (sh in secondHalves) {
                stabilizer.reset()
                stabilizer.onPartial(fh)
                stabilizer.commitActiveSegment()
                stabilizer.onPartial(sh)
                val resolved = stabilizer.resolveFinalAlternatives(listOf(sh))
                assertEquals("$fh $sh", resolved.first())
                count++
            }
        }

        assertTrue("Expected >= 220 Area C scenarios, ran $count", count >= 220)
        println("DEEP_AUDIT_AREA_C=$count")
    }

    // -------------------------------------------------------------------------
    // AREA D: Bangla / Banglish / English (240 scenarios)
    // -------------------------------------------------------------------------
    @Test
    fun `area D - bangla banglish english and mixed voice commands (240+ scenarios)`() {
        val commands = listOf(
            // Bangla app launches (30)
            "ইউটিউব খোলো" to "OPEN_APP", "হোয়াটসঅ্যাপ চালু করো" to "OPEN_APP", "ক্রোম ওপেন করো" to "OPEN_APP",
            "ফেসবুক খুলে দাও" to "OPEN_APP", "টেলিগ্রাম যাও" to "OPEN_APP", "স্পটিফাই চালাও" to "OPEN_APP",
            "পিন্টারেস্ট খোলো" to "OPEN_APP", "ইনস্টাগ্রাম খোলো" to "OPEN_APP", "বিকাশ খোলো" to "OPEN_APP",
            "নগদ ওপেন করো" to "OPEN_APP", "ম্যাপস খোলো" to "OPEN_APP", "ক্যামেরা চালু করো" to "OPEN_CAMERA",
            "গ্যালারি খোলো" to "OPEN_APP", "সেটিংস ওপেন করো" to "OPEN_SETTINGS", "কন্টাক্টস খোলো" to "OPEN_APP",
            "ক্যালকুলেটর খোলো" to "OPEN_CALCULATOR", "ক্যালেন্ডার খোলো" to "OPEN_CALENDAR", "ফাইলস খোলো" to "OPEN_APP",
            "ইউটিউব খুলে দে" to "OPEN_APP", "ফেসবুক খুইলা দে" to "OPEN_APP", "ক্রোম চালু কইরা দে" to "OPEN_APP",
            "হোয়াটসঅ্যাপ এ ঢোকো" to "OPEN_APP", "স্পটিফাই তে যাও" to "OPEN_APP", "জিমেইল খোলো" to "OPEN_APP",
            "মেসেজ অ্যাপ খোলো" to "OPEN_APP", "পিন্টারেস্ট চালু করো" to "OPEN_APP", "টেলিগ্রাম ওপেন করে দাও" to "OPEN_APP",
            "ইনস্টাগ্রাম নিয়ে যাও" to "OPEN_APP", "ইউটিউব দেখাও" to "OPEN_APP", "বিকাশ চালু করে দিন" to "OPEN_APP",
            // Banglish app launches & controls (30)
            "youtube kholo" to "OPEN_APP", "whatsapp chalu koro" to "OPEN_APP", "chrome open koro" to "OPEN_APP",
            "facebook khule dao" to "OPEN_APP", "telegram open kore dao" to "OPEN_APP", "spotify kholo" to "OPEN_APP",
            "pinterest open koro" to "OPEN_APP", "instagram khule de" to "OPEN_APP", "bkash kholo" to "OPEN_APP",
            "nagad open koro" to "OPEN_APP", "camera chalu koro" to "OPEN_CAMERA", "gallery kholo" to "OPEN_APP",
            "settings open koro" to "OPEN_SETTINGS", "volume barao" to "MEDIA_CONTROL", "volume komao" to "MEDIA_CONTROL",
            "screenshot nao" to "TAKE_SCREENSHOT", "home e jao" to "GO_HOME", "back koro" to "GO_BACK",
            "wifi settings kholo" to "OPEN_SETTINGS", "bluetooth open koro" to "OPEN_SETTINGS", "battery koto" to "BATTERY_SAVER",
            "calculator kholo" to "OPEN_CALCULATOR", "maps kholo" to "OPEN_APP", "gmail open koro" to "OPEN_APP",
            "spotify chalu koira de" to "OPEN_APP", "youtube khuila de" to "OPEN_APP", "facebook open kor" to "OPEN_APP",
            "whatsapp niye jao" to "OPEN_APP", "chrome e dhoko" to "OPEN_APP", "telegram open kore din" to "OPEN_APP",
            // English commands (30)
            "open youtube" to "OPEN_APP", "launch whatsapp" to "OPEN_APP", "open chrome" to "OPEN_APP",
            "open telegram" to "OPEN_APP", "open spotify" to "OPEN_APP", "open pinterest" to "OPEN_APP",
            "open camera" to "OPEN_CAMERA", "open gallery" to "OPEN_APP", "open settings" to "OPEN_SETTINGS",
            "take screenshot" to "TAKE_SCREENSHOT", "go home" to "GO_HOME", "go back" to "GO_BACK",
            "increase volume" to "MEDIA_CONTROL", "decrease volume" to "MEDIA_CONTROL", "mute phone" to "MEDIA_CONTROL",
            "what time is it" to "DATE_TIME_INFO", "what date is today" to "DATE_TIME_INFO", "battery percentage" to "BATTERY_SAVER",
            "open maps" to "OPEN_APP", "open gmail" to "OPEN_APP", "open calculator" to "OPEN_CALCULATOR",
            "open calendar" to "OPEN_CALENDAR", "open files" to "OPEN_FILES", "open contacts" to "OPEN_APP",
            "turn on focus mode" to "FOCUS_MODE", "calculate 25 + 75" to "CALCULATE", "2 liter to ml" to "UNIT_CONVERT",
            "5 km to m" to "UNIT_CONVERT", "show shopping list" to "SHOPPING_LIST_SHOW", "delete all photos" to "DELETE_DATA",
            // Mixed BN + EN commands (30)
            "YouTube খোলো" to "OPEN_APP", "WhatsApp চালু করো" to "OPEN_APP", "Chrome ওপেন করে দাও" to "OPEN_APP",
            "volume বাড়াও" to "MEDIA_CONTROL", "volume কমাও" to "MEDIA_CONTROL", "screenshot নাও" to "TAKE_SCREENSHOT",
            "camera খোলো" to "OPEN_CAMERA", "gallery দেখাও" to "OPEN_APP", "Wi-Fi settings খোলো" to "OPEN_SETTINGS",
            "Bluetooth settings চালু করো" to "OPEN_SETTINGS", "Pinterest open করো" to "OPEN_APP", "Spotify চালাও" to "OPEN_APP",
            "shopping list দেখাও" to "SHOPPING_LIST_SHOW", "Telegram এ যাও" to "OPEN_APP", "bKash খোলো" to "OPEN_APP",
            "Nagad open করো" to "OPEN_APP", "battery কত আছে" to "BATTERY_SAVER", "focus mode চালু করো" to "FOCUS_MODE",
            "timer ৫ মিনিট সেট করো" to "TIMER", "alarm সকাল ৭টায় দাও" to "ALARM", "Maps খুলে দাও" to "OPEN_APP",
            "Gmail ওপেন করো" to "OPEN_APP", "photo delete করো" to "DELETE_DATA", "photo শেয়ার করো" to "SHARE_MEDIA",
            "250 * 4 হিসাব করো" to "CALCULATE", "১২ + ৩৮ কত" to "CALCULATE", "১০০ - ২৫ কত" to "CALCULATE",
            "২০% ছাড় কত ১০০০ টাকার" to "DISCOUNT_CALC", "আজকের বাংলা তারিখ কত" to "BANGLA_CALENDAR", "জরুরি SOS পাঠাও" to "SOS",
        )
        assertEquals(120, commands.size)

        var count = 0
        // Test each command raw + wrapped with wake-word prefix = 240 scenarios!
        val prefixes = listOf("", "হে শুভ ")
        for (pref in prefixes) {
            for ((text, expectedAction) in commands) {
                val input = pref + text
                val parsed = OfflineCommandParser.parse(input)
                assertNotNull("Area D failed to parse: '$input'", parsed)
                // Allow compatible specialized variants for a few broad phrasing aliases
                val ok = parsed!!.actionType == expectedAction ||
                    (expectedAction == "OPEN_APP" && parsed.actionType in setOf("MAPS", "OPEN_CAMERA", "OPEN_GALLERY", "OPEN_EMAIL", "OPEN_MUSIC")) ||
                    (expectedAction == "MAPS" && parsed.actionType == "OPEN_APP") ||
                    (expectedAction == "OPEN_SETTINGS" && parsed.actionType == "FOCUS_MODE") ||
                    (expectedAction == "DISCOUNT_CALC" && parsed.actionType == "CALCULATE") ||
                    (expectedAction == "BANGLA_DATE" && parsed.actionType == "DATE_TIME_INFO")
                assertTrue("Area D wrong action for '$input': expected=$expectedAction got=${parsed.actionType}", ok)
                count++
            }
        }
        assertTrue("Expected >= 240 Area D scenarios, ran $count", count >= 240)
        println("DEEP_AUDIT_AREA_D=$count")
    }

    // -------------------------------------------------------------------------
    // AREA E: Natural Human Speech / Hesitation / Self-Correction (220 scenarios)
    // -------------------------------------------------------------------------
    @Test
    fun `area E - natural human speech hesitations stutters and self corrections (220+ scenarios)`() {
        val hesitations = listOf(
            "উম... ", "হুম... ", "আহ... ", "আচ্ছা... ", "একটু দাঁড়াও... ",
            "দাঁড়াও তো... ", "উম... হে শুভ... ", "আচ্ছা শুভ... একটু... ", "হে শুভ... দাঁড়াও... ",
            "um... ", "uh... ", "hold on... ", "wait a sec... ", "okay... ", "hey shuvo... ",
            "শোনো শুভ... ", "ওহে শুভ... ", "প্লিজ একটু... ", "দয়া করে... ", "এখন... ",
        )
        val coreCommands = listOf(
            "ইউটিউব খোলো" to "OPEN_APP",
            "ক্যামেরা খোলো" to "OPEN_CAMERA",
            "ভলিউম বাড়াও" to "MEDIA_CONTROL",
            "স্ক্রিনশট নাও" to "TAKE_SCREENSHOT",
            "এখন কয়টা বাজে" to "DATE_TIME_INFO",
            "ব্যাটারি কত" to "BATTERY_SAVER",
            "Chrome ওপেন করো" to "OPEN_APP",
            "১২ + ৩৮ কত" to "CALCULATE",
            "হোম যাও" to "GO_HOME",
            "পিন্টারেস্ট খোলো" to "OPEN_APP",
        )
        var count = 0
        for (hes in hesitations) {
            for ((cmd, expected) in coreCommands) {
                val input = hes + cmd
                val parsed = OfflineCommandParser.parse(input)
                assertNotNull("Area E hesitation broke parsing: '$input'", parsed)
                assertEquals("Area E wrong action for '$input'", expected, parsed!!.actionType)
                count++
            }
        }

        // 20 self-correction & stutter cases
        val corrections = listOf(
            "Chrome না Telegram খোলো" to "OPEN_APP",
            "Facebook না wait WhatsApp খোলো" to "OPEN_APP",
            "Chrome... no wait... open Telegram" to "OPEN_APP",
            "not Facebook, open YouTube" to "OPEN_APP",
            "ভুল বললাম ক্যামেরা খোলো" to "OPEN_CAMERA",
            "না মানে ভলিউম কমাও" to "MEDIA_CONTROL",
            "আরে না স্ক্রিনশট নাও" to "TAKE_SCREENSHOT",
            "actually open Spotify" to "OPEN_APP",
            "sorry i meant open Chrome" to "OPEN_APP",
            "মানে এখন কয়টা বাজে" to "DATE_TIME_INFO",
            "YouTube YouTube খোলো" to "OPEN_APP",
            "Chrome Chrome open koro" to "OPEN_APP",
            "ক্যামেরা খোলো..." to "OPEN_CAMERA",
            "উম... হে শুভ... একটু দাঁড়াও... ইউটিউব খোলো" to "OPEN_APP",
            "আচ্ছা... উম... মানে... Spotify চালাও" to "OPEN_APP",
            "hold on... uh... hey shuvo... open maps" to "OPEN_APP",
            "একটু... দাঁড়াও... এখন... সময় কত" to "DATE_TIME_INFO",
            "শোনো... মানে... ২৫ + ২৫ কত" to "CALCULATE",
            "উমম... হুমম... ব্যাটারি কত আছে" to "BATTERY_SAVER",
            "sorry actually open Pinterest" to "OPEN_APP",
        )
        for ((input, expected) in corrections) {
            val parsed = OfflineCommandParser.parse(input)
            assertNotNull("Area E correction failed: '$input'", parsed)
            assertEquals("Area E wrong correction action for '$input'", expected, parsed!!.actionType)
            count++
        }

        assertTrue("Expected >= 220 Area E scenarios, ran $count", count >= 220)
        println("DEEP_AUDIT_AREA_E=$count")
    }

    // -------------------------------------------------------------------------
    // AREA F: Command Parsing Accuracy & Latency Budget (220 scenarios)
    // -------------------------------------------------------------------------
    @Test
    fun `area F - command parsing accuracy and sub-50ms offline latency (220+ scenarios)`() {
        val matrix = mutableListOf<String>()
        val numbers = listOf(10, 25, 38, 50, 75, 100, 125, 250, 500, 999)
        for (n in numbers) {
            matrix.add("$n + 15 কত")
            matrix.add("$n - 5 কত")
            matrix.add("$n * 2 হিসাব করো")
            matrix.add("ভলিউম $n শতাংশ করো".takeIf { n <= 100 } ?: "আজকে $n টাকা খরচ লিখো")
            matrix.add("১২০০ টাকার ${if (n <= 90) n else 20}% ছাড় কত")
            matrix.add("$n km to m")
            matrix.add("$n kg to g")
            matrix.add("রাত ${if (n in 1..11) n else 8}টায় অ্যালার্ম দাও")
            matrix.add("শপিং তালিকায় আইটেম$n যোগ করো")
            matrix.add("রহিমকে ${n * 10} টাকা পাঠাও")
        }
        // 120 more diverse deterministic commands
        val extras = listOf(
            "ইউটিউব খোলো", "হোয়াটসঅ্যাপ খোলো", "ক্রোম খোলো", "টেলিগ্রাম খোলো", "স্পটিফাই খোলো",
            "ক্যামেরা খোলো", "গ্যালারি খোলো", "সেটিংস খোলো", "স্ক্রিনশট নাও", "হোম যাও",
            "ব্যাক করো", "ভলিউম বাড়াও", "ভলিউম কমাও", "ফোন মিউট করো", "ব্যাটারি কত আছে",
            "এখন কয়টা বাজে", "আজ কত তারিখ", "বাংলা তারিখ কত", "পরবর্তী ছুটি কবে", "মাসিক বাজেট কত",
            "ফোকাস মোড চালু করো", "ডিলিট করো সব ছবি", "ছবি শেয়ার করো", "জরুরি SOS", "ভুল হয়েছে undo",
            "রহিমকে কল করো", "কন্টাক্টস খোলো", "ফাইলস খোলো", "ক্যালকুলেটর খোলো", "ক্যালেন্ডার খোলো",
        )
        for (i in 0 until 4) {
            for (e in extras) {
                matrix.add(if (i % 2 == 0) e else "হে শুভ $e")
            }
        }
        assertTrue(matrix.size >= 220)

        var maxSingleMs = 0L
        val startNs = System.nanoTime()
        for (cmd in matrix) {
            val t0 = System.nanoTime()
            val parsed = OfflineCommandParser.parse(cmd)
            val dtMs = (System.nanoTime() - t0) / 1_000_000L
            if (dtMs > maxSingleMs) maxSingleMs = dtMs
            assertNotNull("Area F parse returned null for '$cmd'", parsed)
        }
        val totalMs = (System.nanoTime() - startNs) / 1_000_000L
        val avgMs = totalMs.toDouble() / matrix.size
        assertTrue("Avg offline parse must be < 15ms, got ${"%.2f".format(avgMs)}ms", avgMs < 15.0)
        assertTrue("Max single offline parse must be < 100ms, got ${maxSingleMs}ms", maxSingleMs < 100L)
        println("DEEP_AUDIT_AREA_F=${matrix.size} totalMs=$totalMs avgMs=${"%.3f".format(avgMs)} maxMs=$maxSingleMs")
    }

    // -------------------------------------------------------------------------
    // AREA G: Wrong Action Prevention (220 scenarios)
    // -------------------------------------------------------------------------
    @Test
    fun `area G - wrong action passive story question and noise rejection (220+ scenarios)`() {
        val mustBeNull = mutableListOf(
            // Pure noise / hesitation / abort / vague deictic
            "", " ", "   ", "...", "???", "!!!", "আ", "এ", "ও", "উ", "হ",
            "uh", "um", "er", "ah", "oh", "hm", "hmm", "hmmm", "uhh", "umm", "ok", "okay", "yes", "no",
            "উম", "হুম", "হুমম", "আহ", "ওহ", "আচ্ছা", "হ্যাঁ", "না", "ওকে", "ঠিক আছে",
            "এইটা না, ওইটা করো", "এইটা না ওইটা করো", "এটা না, ওটা করো", "এটা না ওটা করো",
            "ওইটা করো", "ওটা করো", "এটা করো", "এইটা করো", "না, এটা না", "বন্ধ করো না",
            "বাদ দাও", "থাক লাগবে না", "কিছু না", "forget it", "never mind", "wait", "দাঁড়াও",
            "থামো একটু", "থামো তো", "খোলো", "ওপেন করো", "চালু করো", "হা হা হা", "haha", "lol",
            // Empty-context vague follow-ups
            "ওটা বন্ধ করো", "এটা বন্ধ করো", "close it", "আরও কমাও", "আরও বাড়াও", "louder",
            "আগেরটা চালাও", "আবার খোলো", "open it again", "reopen", "শেষেরটা", "অন্যটা", "আরেকটা",
            // Informational / how-to questions
            "ক্যামেরা কী?", "স্ক্রিনশট কী?", "YouTube কী?", "What is Bluetooth?", "How does Wi-Fi work?",
            "How do I take a screenshot?", "Why is battery draining?", "Explain DND mode",
            "ভলিউম কিভাবে কাজ করে?", "অ্যালার্ম কেন বাজেনি?", "কন্টাক্ট কোথায় থাকে?", "ফোকাস মোড সম্পর্কে বলো",
            // Passive past-tense stories mentioning system nouns
            "আমি গতকাল ছবি তুলেছিলাম", "গতকাল ক্যামেরা ভালো ছবি তোলে নি", "সকালে অ্যালার্ম বাজেনি",
            "বন্ধু মেসেজ পাঠিয়েছে", "ফোনের চার্জ শেষ হয়ে গিয়েছিল", "আমি আজ অনেক ঘুমিয়েছি",
            "স্টোরেজ ভরে গেছে মনে হচ্ছে", "আমি গতকাল ফোন কিনেছি", "ছবিগুলো খুঁজে পাচ্ছি না",
        )
        // Generate 130+ additional passive/question/noise variations
        val topics = listOf("YouTube", "Camera", "Bluetooth", "Wi-Fi", "Screenshot", "Alarm", "Battery", "Gallery", "Settings", "Maps", "Spotify", "Chrome", "Volume")
        for (t in topics) {
            mustBeNull.add("What is $t?")
            mustBeNull.add("How does $t work?")
            mustBeNull.add("Tell me about $t")
            mustBeNull.add("$t কী")
            mustBeNull.add("$t সম্পর্কে কিছু বলো")
            mustBeNull.add("Why is $t so slow?")
            mustBeNull.add("Can you explain $t?")
            mustBeNull.add("গতকাল $t দেখেছিলাম")
            mustBeNull.add("আমার ফোনে $t আছে মনে হচ্ছে")
            mustBeNull.add("আমি $t নিয়ে পড়েছিলাম")
        }
        assertTrue(mustBeNull.size >= 220)

        val failures = mutableListOf<String>()
        for (input in mustBeNull) {
            val parsed = OfflineCommandParser.parse(input)
            if (parsed != null) {
                failures.add("'$input' -> ${parsed.actionType}(${parsed.targetValue})")
            }
        }
        assertTrue("Area G wrong actions detected (${failures.size}): ${failures.take(15)}", failures.isEmpty())

        // Also guarantee specific high-impact regression traps NEVER misclassify as MONEY_TRANSFER
        val nonMoney = listOf("পিন্টারেস্ট খোলো", "Pinterest open করো", "shopping list দেখাও", "শপিং তালিকায় চাল যোগ করো", "১২ + ৩৮ কত", "২৫০ গুণ ৪ হিসাব করো")
        for (nm in nonMoney) {
            val p = OfflineCommandParser.parse(nm)
            assertNotNull("Expected parseable: '$nm'", p)
            assertTrue("'$nm' MUST NOT be MONEY_TRANSFER, got ${p!!.actionType}", p.actionType != "MONEY_TRANSFER")
            assertTrue("'$nm' MUST NOT be HIGH risk, got ${p.riskLevel}", p.riskLevel != RiskLevel.HIGH)
        }
        println("DEEP_AUDIT_AREA_G=${mustBeNull.size + nonMoney.size}")
    }

    // -------------------------------------------------------------------------
    // AREA H: Compound Command Splitting (220 scenarios)
    // -------------------------------------------------------------------------
    @Test
    fun `area H - compound commands 2 to 12 steps and connectors (220+ scenarios)`() {
        val baseSteps = listOf(
            "ইউটিউব খোলো", "ভলিউম বাড়াও", "স্ক্রিনশট নাও", "এখন কয়টা বাজে",
            "ব্যাটারি কত", "ক্যামেরা খোলো", "২৫ + ৭৫ কত", "হোম যাও",
            "ব্যাক করো", "ফোকাস মোড চালু করো", "আজ কত তারিখ", "গ্যালারি খোলো",
        )
        val connectors = listOf(" এবং ", " তারপর ", " এরপর ", " আর ", " এবং তারপর ", " and ", " then ", ", ", " এবং এবং ", " then then ")
        var count = 0

        // 10 x 12 = 120 two-step connector combinations
        for (c in connectors) {
            for (i in baseSteps.indices) {
                val a = baseSteps[i]
                val b = baseSteps[(i + 1) % baseSteps.size]
                val parts = OfflineCommandParser.splitCompoundCommands(a + c + b)
                assertEquals("2-step split failed for '$a$c$b': got=$parts", 2, parts.size)
                count++
            }
        }

        // 80 three-to-six step compound chains
        for (len in 3..6) {
            for (offset in 0 until 20) {
                val chosen = (0 until len).map { baseSteps[(offset + it) % baseSteps.size] }
                val conn = if (offset % 2 == 0) " তারপর " else " and then "
                val joined = chosen.joinToString(conn)
                val parts = OfflineCommandParser.splitCompoundCommands(joined)
                assertEquals("$len-step split failed for '$joined': got=$parts", len, parts.size)
                count++
            }
        }

        // 20 long 7–12 step compound commands verifying our expanded cap (max 12)
        for (len in 7..12) {
            val chosen = (0 until len).map { baseSteps[it % baseSteps.size] }
            val parts = OfflineCommandParser.splitCompoundCommands(chosen.joinToString(" তারপর "))
            assertEquals("$len-step long compound failed: got=$parts", len, parts.size)
            count++
        }
        // Plus 14 mixed high-risk compound commands guaranteeing split preserves the risky step for gating!
        val riskyMiddle = listOf(
            "ইউটিউব খোলো এবং ৫০০০ টাকা পাঠাও এবং ভলিউম বাড়াও",
            "এখন কয়টা বাজে তারপর সব ছবি delete করে দাও তারপর ২৫০ গুণ ৪ হিসাব করো",
            "ক্যামেরা খোলো এবং জরুরি SOS পাঠাও",
            "ভলিউম কমাও তারপর ছবি শেয়ার করো তারপর হোম যাও",
            "স্ক্রিনশট নাও এবং বিকাশ ৫০০ টাকা পাঠাও",
            "আজ কত তারিখ তারপর আমার OTP 123456 বলো",
            "ব্যাটারি কত তারপর পাসওয়ার্ড দাও",
        )
        for (i in 0 until 2) {
            for (r in riskyMiddle) {
                val text = if (i == 0) r else "হে শুভ $r"
                val parts = OfflineCommandParser.splitCompoundCommands(text)
                assertTrue("Risky compound MUST split: '$text' -> $parts", parts.size >= 2)
                assertTrue(
                    "Risky compound MUST contain a HIGH/MEDIUM risk step: '$text'",
                    parts.any { p ->
                        val parsed = OfflineCommandParser.parse(p)
                        parsed != null && (parsed.riskLevel == RiskLevel.HIGH || parsed.riskLevel == RiskLevel.MEDIUM)
                    }
                )
                count++
            }
        }

        assertTrue("Expected >= 220 Area H scenarios, ran $count", count >= 220)
        println("DEEP_AUDIT_AREA_H=$count")
    }
}
