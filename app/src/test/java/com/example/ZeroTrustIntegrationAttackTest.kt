package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ShuvoAiEngine
import com.example.core.AdaptiveTtsPolicy
import com.example.core.AppLauncherResolver
import com.example.core.AssistantMode
import com.example.core.BudgetAlertEngine
import com.example.core.ContinuousVoicePolicy
import com.example.core.InsightsEngine
import com.example.core.PronunciationCoach
import com.example.core.ReceiptSmsParser
import com.example.core.ResponseLengthFormatter
import com.example.core.ResponseLengthMode
import com.example.core.RoutinePlanner
import com.example.core.TravelPackingEngine
import com.example.core.UtilityCommandEngine
import com.example.data.EmergencyCard
import com.example.data.ExpenseEntry
import com.example.data.LocalShuvoStore
import com.example.data.ShortcutRoutine
import com.example.ui.MainViewModel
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
import java.util.Locale

/**
 * Third-Pass Zero-Trust Feature-to-Feature Integration Attack Suite.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ZeroTrustIntegrationAttackTest {

    private lateinit var context: Context
    private lateinit var store: LocalShuvoStore
    private lateinit var vm: MainViewModel

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = LocalShuvoStore(context)
        store.clearAllLocalData()
        vm = MainViewModel(store, ShuvoAiEngine())
    }

    @Test
    fun updateTranscript_endOfSpeechPlaceholder_doesNotOverwriteRealSpeech() {
        vm.updateTranscript("YouTube খোলো")
        vm.updateTranscript("শুনছি... কথা বলুন")
        assertEquals("YouTube খোলো", vm.uiState.value.liveTranscript)
        assertEquals("শুনছি... কথা বলুন", vm.uiState.value.transcriptStatusHint)

        vm.updateTranscript("কথা বোঝা হচ্ছে...")
        assertEquals("YouTube খোলো", vm.uiState.value.liveTranscript)

        vm.updateTranscript("Spotify খোলো")
        assertEquals("Spotify খোলো", vm.uiState.value.liveTranscript)
        assertEquals("", vm.uiState.value.transcriptStatusHint)
    }

    @Test
    fun voiceRepliesDisabled_respectedEvenWithoutFlowSubscriber() {
        // Turn off voice replies via store (no Compose collector subscribed to vm.profile!)
        store.updateProfileFields(mapOf("voiceRepliesEnabled" to false))
        assertNull("Without subscriber WhileSubscribed profile flow is null", vm.profile.value)
        assertFalse(vm.profileSnapshot().voiceRepliesEnabled)

        var spokenCount = 0
        vm.submitCommand(context, "আজ বাংলা কত তারিখ?", fromVoice = false) { spokenCount++ }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Must NOT speak when voiceRepliesEnabled=false", 0, spokenCount)

        // HIGH-risk confirmation prompt must also respect voiceRepliesEnabled=false
        vm.submitCommand(context, "সব ছবি ডিলিট করো", fromVoice = false) { spokenCount++ }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Must NOT speak confirmation when voiceRepliesEnabled=false", 0, spokenCount)
    }

    @Test
    fun compoundCommand_haltsAtHighRiskAndReportsCompletedStepCount() {
        vm.setAssistantMode(AssistantMode.AUTO, context)
        var spoken = 0
        vm.submitCommand(
            context,
            "আজ বাংলা কত তারিখ এবং সব ছবি ডিলিট করো এবং ভলিউম বাড়াও",
            fromVoice = false,
        ) { spoken++ }
        shadowOf(Looper.getMainLooper()).idle()
        val state = vm.uiState.value
        assertNotNull("Must halt with pending HIGH-risk action", state.pendingAction)
        assertEquals("DELETE_DATA", state.pendingAction!!.plan.actionType)
        assertTrue("Must report completed step count (1/3), got: ${state.latestReply}", state.latestReply.contains("1/3"))
        assertTrue(state.latestSteps.any { it.startsWith("✓") })
        assertTrue(state.latestSteps.any { it.startsWith("⏸") })
    }

    @Test
    fun highRiskShortcut_corruptedSaltlessPinDoesNotDeadlock_andValidPinLocksAfter3Wrongs() {
        // Simulate corrupted PIN hash with empty salt
        store.updateProfileFields(mapOf("voicePinHash" to "orphanedhash", "voicePinSalt" to ""))
        assertFalse("Saltless PIN must NOT report configured", vm.hasPinConfigured())

        val highShortcut = ShortcutRoutine(
            id = "sc_pay",
            title = "Pay Shortcut",
            triggerPhrase = "টাকা পাঠাও",
            actions = listOf("বিকাশে ৫০০ টাকা পাঠাও"),
        )
        vm.runShortcut(context, highShortcut) {}
        assertNotNull(vm.uiState.value.pendingAction)
        assertFalse("Must NOT open PIN dialog when salt is missing", vm.uiState.value.showPinDialog)
        assertFalse(vm.uiState.value.pendingAction!!.needsPin)
        vm.dismissPendingAction()

        // Configure valid PBKDF2 PIN
        vm.saveSecurityPin("4321")
        assertTrue(vm.hasPinConfigured())
        vm.runShortcut(context, highShortcut) {}
        assertNotNull(vm.uiState.value.pendingAction)
        assertTrue(vm.uiState.value.pendingAction!!.needsPin)
        assertTrue("HIGH-risk shortcut with valid PIN opens PIN dialog", vm.uiState.value.showPinDialog)

        // Approve opens PIN dialog
        vm.approvePendingAction(context) {}
        assertTrue(vm.uiState.value.showPinDialog)

        // 3 wrong PIN attempts trigger WRONG_PIN alert + 30s lockout
        vm.verifyPinAndExecute(context, "0000") {}
        vm.verifyPinAndExecute(context, "1111") {}
        vm.verifyPinAndExecute(context, "2222") {}
        assertFalse(vm.uiState.value.showPinDialog)
        assertNull(vm.uiState.value.pendingAction)
        assertTrue("30s lockout must be set", vm.uiState.value.pinLockoutUntilMs > System.currentTimeMillis())

        // Retry immediately with a new HIGH-risk command must stay locked out
        vm.runShortcut(context, highShortcut) {}
        vm.approvePendingAction(context) {}
        assertTrue(vm.uiState.value.pinError?.contains("সেকেন্ড") == true)

        // verifyPinAndExecute with null pendingAction cleanly closes dialog
        vm.dismissPendingAction()
        vm.verifyPinAndExecute(context, "4321") {}
        assertFalse(vm.uiState.value.showPinDialog)
    }

    @Test
    fun clearAllLocalData_resetsVoiceDedupeAndEmergencyCardAndState() {
        store.saveEmergencyCard(EmergencyCard(fullName = "Test", bloodGroup = "B+"))
        vm.submitCommand(context, "আজ বাংলা কত তারিখ?", fromVoice = true) {}
        shadowOf(Looper.getMainLooper()).idle()
        val firstReply = vm.uiState.value.latestReply
        assertTrue(firstReply.isNotBlank())

        vm.clearAllLocalData()
        assertEquals("", vm.uiState.value.latestReply)
        assertEquals("", store.getEmergencyCardSnapshot().fullName)

        // Immediate identical voice command within 700ms MUST run (not be dedupe-dropped!)
        vm.submitCommand(context, "আজ বাংলা কত তারিখ?", fromVoice = true) {}
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Immediate re-command after clear must execute", vm.uiState.value.latestReply.isNotBlank())
    }

    @Test
    fun receiptToInsightsToBudgetAlert_fullIntegration() {
        val receipt = ReceiptSmsParser.parse("Tk 4500.00 paid to GP. TrxID ABC123456 via bKash")
        assertNotNull(receipt)
        vm.addParsedReceiptExpense(receipt!!)

        val oldExpense = ExpenseEntry(
            title = "Old rent",
            amount = 10000.0,
            category = "Bills",
            entryType = "EXPENSE",
            createdAt = com.google.firebase.Timestamp(java.util.Date(System.currentTimeMillis() - 45L * 86_400_000L)),
        )
        val snap = InsightsEngine.build(
            expenses = listOf(ExpenseEntry(title = receipt.title, amount = receipt.amount, entryType = "EXPENSE"), oldExpense),
            logs = emptyList(),
            shortcuts = emptyList(),
        )
        assertEquals(4500.0, snap.currentMonthExpense, 0.01)
        assertEquals(10000.0, snap.previousMonthExpense, 0.01)
        assertEquals("WARNING_80", BudgetAlertEngine.evaluate(4500.0, 5000.0).severity)
        assertEquals("EXCEEDED_100", BudgetAlertEngine.evaluate(5200.0, 5000.0).severity)
    }

    @Test
    fun localeIndependence_nonUsLocaleUsesDotDecimals() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("1.5", UtilityCommandEngine.formatNumber(1.5))
            assertEquals("100", UtilityCommandEngine.formatNumber(100.0))
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test
    fun adaptivePolicies_andContinuousVoiceSafety_andHelpers() {
        val lowBat = AdaptiveTtsPolicy.compute(
            baseRate = 1.0f, drivingMode = true, elderlyMode = true,
            nightGuardActive = true, batteryPercent = 10, talkBackEnabled = true,
            userResponseLength = ResponseLengthMode.DETAILED,
        )
        assertTrue(lowBat.preferConcise)
        assertTrue(lowBat.reduceAnimations)
        assertTrue(lowBat.effectiveRate in 0.68f..1.35f)

        val warning = "সতর্কতা! উচ্চ ঝুঁকির কাজ। অনুমোদন ও PIN প্রয়োজন।"
        assertEquals(warning, ResponseLengthFormatter.format(warning, ResponseLengthMode.SHORT, forceConcise = true, isSafetyWarning = true))

        assertFalse(ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(false, true, true, false, false, "MEDIA_CONTROL"))
        assertFalse(ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(true, false, true, false, false, "MEDIA_CONTROL"))
        assertFalse(ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(true, true, false, false, false, "MEDIA_CONTROL"))
        assertFalse(ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(true, true, true, true, false, "MEDIA_CONTROL"))
        assertFalse(ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(true, true, true, false, true, "MEDIA_CONTROL"))
        assertTrue(ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(true, true, true, false, false, "DATE_TIME_INFO"))
        assertFalse(ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(true, true, true, false, false, "OPEN_APP"))

        assertTrue(PronunciationCoach.score("hello world", "hello world").score >= 95)
        assertTrue(RoutinePlanner.defaultDailySlots.isNotEmpty())
        assertTrue(TravelPackingEngine.generateChecklist("সাজেক").second.isNotEmpty())
        assertTrue(AppLauncherResolver.isGenericAppPlaceholder("অ্যাপটা"))
        assertFalse(AppLauncherResolver.isGenericAppPlaceholder("Spotify"))
    }
}
