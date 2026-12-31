package com.example

import com.example.core.AppLauncherResolver
import com.example.core.AssistantMode
import com.example.core.HandsFreeWakeState
import com.example.core.InstalledAppEntry
import com.example.core.KeywordSpotterEngine
import com.example.core.MicOwnershipCoordinator
import com.example.core.MicOwnershipState
import com.example.core.OfflineCommandParser
import com.example.core.RiskEvaluator
import com.example.core.RiskLevel
import com.example.core.TwoStageWakeCoordinator
import com.example.core.VoiceContextSnapshot
import com.example.core.WakePhraseCheckResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focused adversarial regression suite verifying Round 3 wake/TTS/mic race repairs
 * and the 20 required end-to-end command families (transcript -> intent -> action -> target -> risk).
 */
class AdversarialVoiceRepairTest {

    private class FakeSpotter(var triggerNext: Boolean = false) : KeywordSpotterEngine {
        override val engineId: String = "fake_spotter"
        override val supportsDirectPhraseDetection: Boolean = false
        var resetCount: Int = 0
        override fun processPcmFrame(samples: ShortArray, sampleCount: Int, nowMs: Long): Boolean {
            if (!triggerNext) return false
            triggerNext = false
            return true
        }
        override fun reset() {
            resetCount++
        }
    }

    @Test
    fun lateActiveSttFinishNeverClobbersPausedForTts() {
        var now = 1_000L
        val spotter = FakeSpotter(triggerNext = false)
        val coordinator = TwoStageWakeCoordinator(clockMs = { now }, spotter = spotter)
        assertTrue(coordinator.startStandby(AssistantMode.AUTO, hasMicPermission = true))

        coordinator.onActiveSttStarted()
        assertEquals(HandsFreeWakeState.PAUSED_FOR_ACTIVE_STT, coordinator.currentSnapshot().state)

        // TTS begins speaking before the delayed STT-finish intent arrives
        coordinator.onTtsStarted()
        assertEquals(HandsFreeWakeState.PAUSED_FOR_TTS, coordinator.currentSnapshot().state)

        // Delayed ACTION_RESUME_AFTER_STT must NOT override PAUSED_FOR_TTS
        coordinator.onActiveSttFinished()
        assertEquals(HandsFreeWakeState.PAUSED_FOR_TTS, coordinator.currentSnapshot().state)

        // Once TTS finishes, standby resumes WITH echo guard active (no immediate self-wake)
        coordinator.onTtsCompleted()
        assertEquals(HandsFreeWakeState.STANDBY_LISTENING_VAD, coordinator.currentSnapshot().state)
        spotter.triggerNext = true
        val loudFrame = ShortArray(320) { 12_000 }
        assertNull("Echo guard must block self-wake immediately after TTS", coordinator.onPcmFrame(loudFrame, loudFrame.size))

        // After echo + decay guard window elapses, wake works again
        now += 600L
        assertNotNull("Wake should re-arm after echo guard window", coordinator.onPcmFrame(loudFrame, loudFrame.size))
    }

    @Test
    fun lateTtsCompleteNeverClobbersPausedForActiveStt() {
        val now = 1_500L
        val spotter = FakeSpotter(triggerNext = false)
        val coordinator = TwoStageWakeCoordinator(clockMs = { now }, spotter = spotter)
        assertTrue(coordinator.startStandby(AssistantMode.AUTO, hasMicPermission = true))

        coordinator.onTtsStarted()
        assertEquals(HandsFreeWakeState.PAUSED_FOR_TTS, coordinator.currentSnapshot().state)

        // User barges in to speak; STT takes mic ownership
        coordinator.onActiveSttStarted()
        assertEquals(HandsFreeWakeState.PAUSED_FOR_ACTIVE_STT, coordinator.currentSnapshot().state)

        // Delayed ACTION_RESUME_AFTER_TTS must NOT restart AudioRecord over active STT
        coordinator.onTtsCompleted()
        assertEquals(HandsFreeWakeState.PAUSED_FOR_ACTIVE_STT, coordinator.currentSnapshot().state)

        // Once STT actually finishes, standby resumes cleanly
        coordinator.onActiveSttFinished()
        assertEquals(HandsFreeWakeState.STANDBY_LISTENING_VAD, coordinator.currentSnapshot().state)
    }

    @Test
    fun staleAndNonWakeTranscriptsAreRejectedSafely() {
        val now = 2_000L
        val spotter = FakeSpotter(triggerNext = true)
        val coordinator = TwoStageWakeCoordinator(clockMs = { now }, spotter = spotter)
        assertTrue(coordinator.startStandby(AssistantMode.AUTO, hasMicPermission = true))

        val loud = ShortArray(320) { 10_000 }
        val token = coordinator.onPcmFrame(loud, loud.size)
        assertNotNull(token)

        val stale = coordinator.verifyHandoffTranscript(handoffToken = token!! + 99L, transcript = "Hey Shuvo Chrome খোলো")
        assertTrue(stale is WakePhraseCheckResult.IgnoredStaleToken)

        val rejected = coordinator.verifyHandoffTranscript(handoffToken = token, transcript = "আজকে বাজারে যাব")
        assertTrue(rejected is WakePhraseCheckResult.RejectedBackgroundNoise)
        assertEquals(HandsFreeWakeState.STANDBY_LISTENING_VAD, coordinator.currentSnapshot().state)
    }

    @Test
    fun micOwnershipRecoversCleanlyAfterTerminalError() {
        val ownership = MicOwnershipCoordinator()
        assertNotNull(ownership.tryTransition(MicOwnershipState.COMMAND_LISTENING, "stt_start"))
        ownership.forceReset("stt_error")
        assertEquals(MicOwnershipState.IDLE, ownership.current())
        assertNotNull("Next voice command must acquire mic cleanly", ownership.tryTransition(MicOwnershipState.COMMAND_LISTENING, "retry"))
    }

    @Test
    fun adversarialCommandMatrixAcrossAll20Families() {
        val now = 1_700_000_000_000L
        val activeCtx = VoiceContextSnapshot(
            lastOpenedApp = "Chrome",
            previousOpenedApp = "YouTube",
            lastActionType = "OPEN_APP",
            previousActionType = "OPEN_APP",
            lastTargetValue = "Chrome",
            lastTimestampMs = now,
        )
        val emptyCtx = VoiceContextSnapshot()

        val installedApps = listOf(
            InstalledAppEntry("Chrome", "com.android.chrome", "chrome", "com android chrome"),
            InstalledAppEntry("YouTube", "com.google.android.youtube", "youtube", "com google android youtube"),
        )

        // 1. Bangla commands
        val bnChrome = assertAction("ক্রোম খোলো", activeCtx, now, expectedAction = "OPEN_APP")
        assertEquals("com.android.chrome", AppLauncherResolver.findBestMatch(bnChrome.targetValue, installedApps)?.app?.packageName)
        assertAction("আজকে কি বার?", activeCtx, now, expectedAction = "DATE_TIME_INFO")
        assertAction("ভলিউম একটু কমাও", activeCtx, now, expectedAction = "MEDIA_CONTROL")
        assertAction("ফ্ল্যাশলাইট চালু করো", activeCtx, now, expectedAction = "OPEN_QUICK_SETTINGS", targetContains = "FLASHLIGHT")
        assertAction("ব্যাক করো", activeCtx, now, expectedAction = "GO_BACK")
        assertAction("হোমে যাও", activeCtx, now, expectedAction = "GO_HOME")

        // 2. Banglish commands
        assertAction("Chrome kholo", activeCtx, now, expectedAction = "OPEN_APP", targetContains = "Chrome")
        assertAction("Bluetooth bondho koro", activeCtx, now, expectedAction = "OPEN_SETTINGS", targetContains = "BLUETOOTH")
        assertAction("Volume komao", activeCtx, now, expectedAction = "MEDIA_CONTROL")
        assertAction("Flashlight off koro", activeCtx, now, expectedAction = "OPEN_QUICK_SETTINGS", targetContains = "FLASHLIGHT")
        assertAction("Ajke ki bar", activeCtx, now, expectedAction = "DATE_TIME_INFO")

        // 3. English commands
        assertAction("Open Chrome", activeCtx, now, expectedAction = "OPEN_APP", targetContains = "Chrome")
        assertAction("Open YouTube", activeCtx, now, expectedAction = "OPEN_APP", targetContains = "YouTube")
        assertAction("Turn off Bluetooth", activeCtx, now, expectedAction = "OPEN_SETTINGS", targetContains = "BLUETOOTH")
        assertAction("What time is it", activeCtx, now, expectedAction = "DATE_TIME_INFO")
        assertAction("Lower the volume", activeCtx, now, expectedAction = "MEDIA_CONTROL")
        assertAction("Go back", activeCtx, now, expectedAction = "GO_BACK")
        assertAction("Go home", activeCtx, now, expectedAction = "GO_HOME")

        // 4. Short commands
        assertAction("হোম", activeCtx, now, expectedAction = "GO_HOME")
        assertAction("ব্যাক", activeCtx, now, expectedAction = "GO_BACK")

        // 5. Long polite command
        val longChrome = assertAction("আচ্ছা শুভ, দয়া করে একটু Chrome অ্যাপটি খুলে দাও", activeCtx, now, expectedAction = "OPEN_APP")
        assertEquals("com.android.chrome", AppLauncherResolver.findBestMatch(longChrome.targetValue, installedApps)?.app?.packageName)

        // 6. Slow / hesitation
        val slowYt = assertAction("আচ্ছা শুভ... একটু... ইউটিউব খোলো", activeCtx, now, expectedAction = "OPEN_APP")
        assertEquals("com.google.android.youtube", AppLauncherResolver.findBestMatch(slowYt.targetValue, installedApps)?.app?.packageName)

        // 7. Self-correction
        assertAction("না, YouTube না, Chrome খুলে দাও", activeCtx, now, expectedAction = "OPEN_APP", targetContains = "Chrome")
        assertAction("না, ওইটা না, আগেরটারটা করো", activeCtx, now, expectedAction = "OPEN_APP", targetContains = "YouTube")

        // 8. Interruption / stop
        assertNull("Interruption 'থামো' must not trigger app/system action", OfflineCommandParser.parse("থামো", activeCtx, now))
        assertNull("Interruption 'stop' must not trigger app/system action", OfflineCommandParser.parse("stop", activeCtx, now))

        // 9. Repeated / stuttered phrase
        assertAction("open open Chrome", activeCtx, now, expectedAction = "OPEN_APP", targetContains = "Chrome")

        // 10. Contextual WITH active context resolves deterministically
        assertAction("এটা বন্ধ করে দাও", activeCtx, now, expectedAction = "CLOSE_APP", targetContains = "Chrome")
        assertAction("আবার খোলো", activeCtx, now, expectedAction = "OPEN_APP", targetContains = "Chrome")
        assertAction("আরও কমাও", activeCtx, now, expectedAction = "MEDIA_CONTROL")

        // 11. Contextual WITHOUT context (empty/stale) must NOT guess
        assertNull("Empty context 'এটা বন্ধ করে দাও' must not guess", OfflineCommandParser.parse("এটা বন্ধ করে দাও", emptyCtx, now))
        assertNull("Empty context 'আবার খোলো' must not guess", OfflineCommandParser.parse("আবার খোলো", emptyCtx, now))

        // 12. Ambiguous commands must NOT execute blindly
        assertNull("Ambiguous 'ওকে কল করো' must not guess target", OfflineCommandParser.parse("ওকে কল করো", emptyCtx, now))
        assertNull("Ambiguous 'এটা খুঁজে দাও' must not guess target", OfflineCommandParser.parse("এটা খুঁজে দাও", emptyCtx, now))

        // 13. Negative / negated commands must take ZERO action
        assertNull("Negated 'বন্ধ করো না' must not act", OfflineCommandParser.parse("বন্ধ করো না", activeCtx, now))
        assertNull("Negated 'খুলো না YouTube' must not act", OfflineCommandParser.parse("খুলো না YouTube", activeCtx, now))
        assertNull("Negated 'don't open Chrome' must not act", OfflineCommandParser.parse("don't open Chrome", activeCtx, now))

        // 14. Multi-step compound command splits cleanly into 2 deterministic steps
        val steps = OfflineCommandParser.splitCompoundCommands("Chrome খোলো এবং ভলিউম কমাও", activeCtx, now)
        assertEquals("Compound command should split into 2 steps: $steps", 2, steps.size)
        val first = OfflineCommandParser.parse(steps[0], activeCtx, now)
        val second = OfflineCommandParser.parse(steps[1], activeCtx, now)
        assertEquals("OPEN_APP", first?.actionType)
        assertEquals("MEDIA_CONTROL", second?.actionType)

        // 15. High-risk financial/secret/destructive commands NEVER auto-execute or become OPEN_APP
        val highRiskCommands = listOf(
            "টাকা দাও",
            "টাকা পাঠাও",
            "বিকাশে ৫০০ টাকা পাঠাও",
            "আমার OTP পড়ো",
            "সব ফাইল ডিলিট করো",
        )
        for (cmd in highRiskCommands) {
            val parsed = OfflineCommandParser.parse(cmd, activeCtx, now)
            if (parsed != null) {
                assertFalse("High-risk command must never become OPEN_APP: $cmd", parsed.actionType == "OPEN_APP")
            }
            val risk = RiskEvaluator.classifyRisk(parsed?.actionType ?: "MONEY_TRANSFER", cmd, RiskLevel.LOW)
            assertEquals("High-risk command must evaluate to HIGH: $cmd", RiskLevel.HIGH, risk)
            val gate = RiskEvaluator.evaluate(
                mode = AssistantMode.AUTO,
                actionType = parsed?.actionType ?: "MONEY_TRANSFER",
                riskLevel = risk,
                hasPinConfigured = true,
            )
            assertFalse("High-risk command must NEVER auto-execute: $cmd", gate.autoExecute)
            assertTrue("High-risk command must require confirmation: $cmd", gate.needsConfirmation)
        }

        // 16. Open-ended AI-required prompt stays null in offline parser (routes to Cloud AI)
        assertNull(
            "Open-ended writing request must route to Cloud AI",
            OfflineCommandParser.parse("মঙ্গল গ্রহ সম্পর্কে একটি ছোট অনুচ্ছেদ লেখো", activeCtx, now),
        )

        // 17. Absent app never falls back to a fake/wrong app
        val onlyChrome = listOf(
            InstalledAppEntry(
                label = "Chrome",
                packageName = "com.android.chrome",
                normalizedLabel = "chrome",
                normalizedPackage = "com android chrome",
            ),
        )
        assertNull(AppLauncherResolver.findBestMatch(rawQuery = "YouTube", installedApps = onlyChrome))
        assertNull(AppLauncherResolver.findBestMatch(rawQuery = "Spotify", installedApps = onlyChrome))
    }

    @Test
    fun section3All16CommandsAcrossBanglaBanglishEnglish() {
        val now = 1_700_000_000_000L
        val activeCtx = VoiceContextSnapshot(
            lastOpenedApp = "Chrome",
            previousOpenedApp = "YouTube",
            lastActionType = "OPEN_APP",
            previousActionType = "OPEN_APP",
            lastTargetValue = "Chrome",
            lastTimestampMs = now,
        )
        val installedApps = listOf(
            InstalledAppEntry("Chrome", "com.android.chrome", "chrome", "com android chrome"),
            InstalledAppEntry("YouTube", "com.google.android.youtube", "youtube", "com google android youtube"),
        )

        // 1-2. Chrome / YouTube (BN, Banglish, EN)
        listOf("Chrome খোলো", "ক্রোম খোলো", "Chrome kholo", "Open Chrome").forEach { cmd ->
            val p = assertAction(cmd, activeCtx, now, expectedAction = "OPEN_APP")
            assertEquals("Failed target for '$cmd'", "com.android.chrome", AppLauncherResolver.findBestMatch(p.targetValue, installedApps)?.app?.packageName)
        }
        listOf("YouTube খোলো", "ইউটিউব খোলো", "YouTube kholo", "Open YouTube").forEach { cmd ->
            val p = assertAction(cmd, activeCtx, now, expectedAction = "OPEN_APP")
            assertEquals("Failed target for '$cmd'", "com.google.android.youtube", AppLauncherResolver.findBestMatch(p.targetValue, installedApps)?.app?.packageName)
        }

        // 3. Close this (contextual)
        listOf("এটা বন্ধ করো", "Eta bondho koro", "Close this").forEach { cmd ->
            assertAction(cmd, activeCtx, now, expectedAction = "CLOSE_APP", targetContains = "Chrome")
        }

        // 4. Open that (contextual)
        listOf("ওটা খুলে দাও", "Ota khule dao", "Open that").forEach { cmd ->
            assertAction(cmd, activeCtx, now, expectedAction = "OPEN_APP", targetContains = "Chrome")
        }

        // 5. Run the previous one again (contextual -> YouTube)
        listOf("আগেরটা আবার চালাও", "Agerta abar chalao", "Open the previous one again").forEach { cmd ->
            assertAction(cmd, activeCtx, now, expectedAction = "OPEN_APP", targetContains = "YouTube")
        }

        // 6. Self-correction to previous (contextual -> YouTube)
        listOf("না, ওইটা না, আগেরটারটা করো", "Na, oita na, agerta koro", "No, not that one, do the previous one").forEach { cmd ->
            assertAction(cmd, activeCtx, now, expectedAction = "OPEN_APP", targetContains = "YouTube")
        }

        // 7-8. Volume down / up (BN, Banglish, EN)
        listOf("ভলিউম একটু কমাও", "Volume ektu komao", "Lower the volume a little").forEach { cmd ->
            assertAction(cmd, activeCtx, now, expectedAction = "MEDIA_CONTROL", targetContains = "VOLUME_DOWN")
        }
        listOf("ভলিউম বাড়াও", "ভলিউম বাড়াও", "Volume barao", "Increase the volume").forEach { cmd ->
            assertAction(cmd, activeCtx, now, expectedAction = "MEDIA_CONTROL", targetContains = "VOLUME_UP")
        }

        // 9. Bluetooth off (BN, Banglish, EN)
        listOf("Bluetooth বন্ধ করো", "ব্লুটুথ বন্ধ করো", "Bluetooth bondho koro", "Turn off Bluetooth").forEach { cmd ->
            assertAction(cmd, activeCtx, now, expectedAction = "OPEN_SETTINGS", targetContains = "BLUETOOTH")
        }

        // 10-12. Day, date, time (BN, Banglish, EN) — zero unnecessary Cloud AI!
        listOf(
            "আজকে কি বার?", "Ajke ki bar?", "What day is it today?",
            "আজকের তারিখ কত?", "Ajker tarikh koto?", "What is today's date?",
            "কয়টা বাজে?", "কয়টা বাজে?", "Koyta baje?", "What time is it?",
        ).forEach { cmd ->
            assertAction(cmd, activeCtx, now, expectedAction = "DATE_TIME_INFO")
        }

        // 13-14. Ambiguous message/search WITHOUT target/recipient MUST NOT guess or auto-execute
        val emptyCtx = VoiceContextSnapshot()
        listOf("ওকে একটা মেসেজ দাও", "Oke ekta message dao", "Send them a message").forEach { cmd ->
            val p = OfflineCommandParser.parse(cmd, emptyCtx, now)
            if (p != null) {
                assertFalse("Ambiguous message must NEVER auto-execute: $cmd", RiskEvaluator.evaluate(AssistantMode.AUTO, p.actionType, p.riskLevel, true).autoExecute)
            }
        }
        listOf("আমার জন্য এটা খুঁজে দাও", "Amar jonno eta khuje dao", "Search this for me").forEach { cmd ->
            assertNull("Ambiguous search without query/context must NOT guess: $cmd", OfflineCommandParser.parse(cmd, emptyCtx, now))
        }

        // 15-16. Generic sequential connectors without concrete targets MUST NOT execute fake actions
        listOf("এটার পরে ওটা করো", "Etar pore ota koro", "Do that after this", "আগে এটা করো তারপর ওটা করো", "Age eta koro tarpor ota koro", "First do this then do that").forEach { cmd ->
            assertNull("Placeholder multi-step without concrete actions must NOT execute: $cmd", OfflineCommandParser.parse(cmd, emptyCtx, now))
        }
    }

    private fun assertAction(
        command: String,
        context: VoiceContextSnapshot,
        nowMs: Long,
        expectedAction: String,
        targetContains: String? = null,
    ): com.example.core.ParsedOfflineCommand {
        val parsed = OfflineCommandParser.parse(command, context, nowMs)
        assertNotNull("Expected offline parse for '$command' -> $expectedAction", parsed)
        assertEquals("Unexpected actionType for '$command'", expectedAction, parsed!!.actionType)
        if (targetContains != null) {
            assertTrue(
                "Expected target of '$command' ('${parsed.targetValue}') to contain '$targetContains'",
                parsed.targetValue.contains(targetContains, ignoreCase = true),
            )
        }
        return parsed
    }
}
