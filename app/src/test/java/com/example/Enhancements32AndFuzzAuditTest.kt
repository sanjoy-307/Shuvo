package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.core.AdaptiveTtsPolicy
import com.example.core.AppLauncherResolver
import com.example.core.AssistantMode
import com.example.core.BanglaCalendarEngine
import com.example.core.BudgetAlertEngine
import com.example.core.ClipboardAssistantEngine
import com.example.core.InsightsEngine
import com.example.core.InstalledAppEntry
import com.example.core.OfflineCommandParser
import com.example.core.PrivacyRedactor
import com.example.core.ReminderShareFormatter
import com.example.core.ResponseLengthFormatter
import com.example.core.ResponseLengthMode
import com.example.core.RiskEvaluator
import com.example.core.RiskLevel
import com.example.core.SmartFailureSuggester
import com.example.core.TravelPackingEngine
import com.example.core.UndoHistoryStack
import com.example.core.UndoRecord
import com.example.core.UtilityCommandEngine
import com.example.core.VoiceNoteEngine
import com.example.core.VoiceSessionGuard
import com.example.data.EmergencyCard
import com.example.data.ExpenseEntry
import com.example.data.LocalShuvoStore
import com.example.data.MemoryFact
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.Calendar
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Enhancements32AndFuzzAuditTest {

    private lateinit var app: Application
    private lateinit var store: LocalShuvoStore

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        store = LocalShuvoStore(app)
        store.clearAllLocalData()
    }

    @Test
    fun `32 enhancements core logic Bangla calendar adaptive TTS budget discount EMI and insights`() {
        // #4 Revised Bangla Academy Calendar checks
        val pohela = BanglaCalendarEngine.toBanglaDate(2026, 4, 14)
        assertEquals("বৈশাখ", pohela.monthNameBn)
        assertEquals(1, pohela.day)
        assertEquals(1433, pohela.year)
        val victoryDay = BanglaCalendarEngine.toBanglaDate(2026, 12, 16)
        assertEquals("পৌষ", victoryDay.monthNameBn)
        val eidAnswer = BanglaCalendarEngine.buildCalendarAnswerBn("ঈদ কবে?")
        assertTrue("Eid date must never be fabricated as exact guaranteed date", eidAnswer.contains("চাঁদ দেখা"))
        assertEquals(3, BanglaCalendarEngine.upcomingHolidays(limit = 3).size)

        // #6 + #16 + #18 + #24 + #25 Adaptive TTS policy
        val drivingLow = AdaptiveTtsPolicy.compute(
            baseRate = 1.0f, drivingMode = true, elderlyMode = false,
            nightGuardActive = false, batteryPercent = 12, talkBackEnabled = false,
        )
        assertTrue(drivingLow.preferConcise)
        assertTrue(drivingLow.reduceAnimations)

        val elderly = AdaptiveTtsPolicy.compute(
            baseRate = 1.0f, drivingMode = false, elderlyMode = true,
            nightGuardActive = false, batteryPercent = 80, talkBackEnabled = true,
        )
        assertTrue("Elderly mode should slow TTS rate", elderly.effectiveRate < 0.95f)
        assertFalse(elderly.reduceAnimations)

        // #31 Response Length Control (safety warning NEVER truncated!)
        val longSafety = "সতর্কতা! এটি উচ্চ ঝুঁকিপূর্ণ কাজ। আপনি নিশ্চিত না হলে অনুমোদন দেবেন না। OTP কখনো শেয়ার করবেন না।"
        assertEquals(longSafety, ResponseLengthFormatter.format(longSafety, ResponseLengthMode.SHORT, forceConcise = true, isSafetyWarning = true))
        val longNormal = "প্রথম বাক্য এখানে শেষ। দ্বিতীয় বাক্য এখানে শেষ। তৃতীয় বাক্য এখানে শেষ। চতুর্থ বাক্য এখানে শেষ।"
        assertTrue(ResponseLengthFormatter.format(longNormal, ResponseLengthMode.SHORT).length < longNormal.length)

        // #27 Family Budget Limit Alerts (NONE / 80% / 100%)
        assertEquals("NONE", BudgetAlertEngine.evaluate(5000.0, 10000.0).severity)
        assertEquals("WARNING_80", BudgetAlertEngine.evaluate(8500.0, 10000.0).severity)
        assertEquals("EXCEEDED_100", BudgetAlertEngine.evaluate(10500.0, 10000.0).severity)
        assertEquals("NONE", BudgetAlertEngine.evaluate(5000.0, 0.0).severity)

        // #23 Discount & EMI Voice Calculator (English & Bengali digits)
        val disc1 = UtilityCommandEngine.tryEvaluateDiscount("১২০০ টাকার ২০% ছাড় কত?")
        assertNotNull(disc1)
        assertEquals(960.0, disc1!!.resultValue, 0.01)
        val disc2 = UtilityCommandEngine.tryEvaluateDiscount("25 percent discount কত?")
        assertNotNull(disc2)
        assertEquals(75.0, disc2!!.resultValue, 0.01)
        val emi = UtilityCommandEngine.tryEvaluateEmi("50000 টাকা 10% সুদে 12 মাসে EMI কত")
        assertNotNull(emi)
        assertTrue("EMI for 50k@10%/12m must be ~4395", emi!!.resultValue in 4390.0..4405.0)

        // #7 Monthly comparison in InsightsEngine
        val nowMs = System.currentTimeMillis()
        val prevMs = nowMs - 40L * 86_400_000L
        val insights = InsightsEngine.build(
            expenses = listOf(
                ExpenseEntry(title = "Current", amount = 1200.0, entryType = "EXPENSE", createdAt = Timestamp(Date(nowMs))),
                ExpenseEntry(title = "Previous", amount = 1000.0, entryType = "EXPENSE", createdAt = Timestamp(Date(prevMs))),
            ),
            logs = emptyList(),
            shortcuts = emptyList(),
            nowMs = nowMs,
        )
        assertEquals(20, insights.monthDeltaPercent)
        assertTrue(insights.monthlyComparisonBn.contains("বেড়েছে"))

        // #11 UndoHistoryStack max cap & pop
        val stack = UndoHistoryStack(maxSize = 5)
        (1..7).forEach { stack.push(UndoRecord("id_$it", "SHOPPING", "e_$it", "Item $it")) }
        assertEquals(5, stack.snapshot().size)
        assertEquals("id_7", stack.pop()?.id)
        assertEquals("id_4", stack.popById("id_4")?.id)

        // #14 VoiceNoteEngine redacts sensitive OTP/PIN/cards automatically
        val note = VoiceNoteEngine.structure("মিটিং নোট। আমার OTP 482910 কখনো বলবে না। আগামীকাল প্রজেক্ট ডেমো।")
        assertEquals("WORK", note.category)
        assertFalse("OTP must be redacted in notes", note.bullets.joinToString(" ").contains("482910"))

        // #20 TravelPackingEngine
        val (seaTrip, seaList) = TravelPackingEngine.generateChecklist("কক্সবাজার সমুদ্র ভ্রমণ")
        assertEquals("সমুদ্র ভ্রমণ", seaTrip)
        assertTrue(seaList.size >= 8)
        val (hillTrip, _) = TravelPackingEngine.generateChecklist("সাজেক পাহাড় ট্যুর")
        assertEquals("পাহাড় ভ্রমণ", hillTrip)

        // #9 ReminderShareFormatter redacts secrets
        val sharedCard = ReminderShareFormatter.formatCard("ব্যাংক কার্ড 4111 2222 3333 4444 চেক", "10:00 AM", "অফিস", "BILL")
        assertFalse("Card number must not leak in shareable card", sharedCard.contains("4111"))

        // #21 SmartFailureSuggester contextual chips
        assertTrue(SmartFailureSuggester.suggest("youtube সমস্যা").any { it.contains("YouTube") })
        assertTrue(SmartFailureSuggester.suggest("বাজার তালিকা").any { it.contains("shopping", true) || it.contains("বাজার") })

        // #22 ClipboardAssistantEngine secret detection & scam check
        val clipSecret = ClipboardAssistantEngine.analyze("Your bank OTP is 938271 please share")
        assertTrue(clipSecret.hadSensitiveSecrets)
        assertFalse(clipSecret.previewSafeText.contains("938271"))
        val clipScam = ClipboardAssistantEngine.analyze("আপনি 50 লক্ষ টাকা জিতেছেন! এখনই http://bit.ly/win ক্লিক করে bKash PIN দিন")
        assertEquals("HIGH", clipScam.scamResult.severity)
    }

    @Test
    fun `store persistence CRUD and custom app alias resolution work end to end`() = runBlocking {
        // #8 Shopping list
        val shopId = store.addShoppingItem("চাল", "৫ কেজি").getOrThrow()
        assertEquals(1, store.observeShoppingItems().first().size)
        assertFalse(store.observeShoppingItems().first().first().purchased)
        store.toggleShoppingItem(shopId, true)
        assertTrue(store.observeShoppingItems().first().first().purchased)
        // Reload persistence check via fresh store instance
        val reloadedShop = LocalShuvoStore(app).observeShoppingItems().first()
        assertEquals(1, reloadedShop.size)
        assertTrue(reloadedShop.first().purchased)
        store.clearPurchasedShoppingItems()
        assertTrue(store.observeShoppingItems().first().isEmpty())

        // #14 Voice Notes with secret redaction & reload persistence
        store.addVoiceNote("টেস্ট", listOf("পিন 1234", "বাজার করা"), "GENERAL")
        val reloadedNotes = LocalShuvoStore(app).observeVoiceNotes().first()
        assertEquals(1, reloadedNotes.size)
        assertFalse("PIN must be redacted in persisted voice notes", reloadedNotes.first().bullets.joinToString(" ").contains("1234"))

        // #15 Memory Edit & reload persistence
        val memId = store.addMemory(MemoryFact(topic = "Old", content = "Coffee", category = "HABIT")).getOrThrow()
        store.updateMemory(memId, "Updated", "Green Tea", "PREFERENCE")
        val reloadedMems = LocalShuvoStore(app).observeMemories().first()
        assertEquals(1, reloadedMems.size)
        assertEquals("Updated", reloadedMems.first().topic)
        assertEquals("Green Tea", reloadedMems.first().content)
        assertEquals("PREFERENCE", reloadedMems.first().category)
        store.clearAllMemories()
        assertTrue(store.observeMemories().first().isEmpty())

        // #2 Custom App Alias priority
        val apps = listOf(
            InstalledAppEntry("Spotify", "com.spotify.music", "spotify", "music"),
            InstalledAppEntry("YouTube", "com.google.android.youtube", "youtube", "youtube"),
            InstalledAppEntry("Chrome", "com.android.chrome", "chrome", "chrome"),
        )
        store.saveAppAlias("আমার গান", "com.spotify.music", "Spotify")
        val aliasMap = LocalShuvoStore(app).getAppAliasesSnapshot().associate { it.alias to it.targetPackage }
        val matched = AppLauncherResolver.findBestMatch("আমার গান", apps, customAliases = aliasMap)
        assertNotNull(matched)
        assertEquals("com.spotify.music", matched!!.app.packageName)
        assertEquals("custom_user_alias", matched.reason)

        // #26 Emergency card stays local, reloads safely, and NEVER leaks into backup JSON
        store.saveEmergencyCard(EmergencyCard(fullName = "Rahim", bloodGroup = "O+", allergies = "Penicillin", emergencyContactPhone = "01700000000"))
        val reloadedCard = LocalShuvoStore(app).observeEmergencyCard().first()
        assertEquals("Rahim", reloadedCard.fullName)
        assertEquals("O+", reloadedCard.bloodGroup)
        val backupJson = store.exportFullJson()
        assertFalse("Emergency medical card must stay strictly device-local and excluded from backup export", backupJson.contains("Penicillin"))
        assertFalse("Emergency medical phone must stay excluded from backup export", backupJson.contains("01700000000"))

        // #32 Privacy Telemetry increments (addVoiceNote auto-counted 1 redaction for 'পিন 1234') and persists across reload
        assertEquals(1, LocalShuvoStore(app).observePrivacyTelemetry().first().redactedSecretsCount)
        store.recordLocalAction()
        store.recordLocalAction()
        store.recordCloudRequest()
        store.recordRedactedSecret()
        val reloadedTel = LocalShuvoStore(app).observePrivacyTelemetry().first()
        assertEquals(2, reloadedTel.localActionsCount)
        assertEquals(1, reloadedTel.cloudRequestsCount)
        assertEquals(2, reloadedTel.redactedSecretsCount)

        // #19 Pronunciation streak/history profile fields persist cleanly
        store.updateProfileFields(mapOf("pronunciationStreak" to 4, "pronunciationHistoryCsv" to "70,82,91,95"))
        val reloadedProf = LocalShuvoStore(app).getProfileSnapshot()
        assertEquals(4, reloadedProf.pronunciationStreak)
        assertEquals("70,82,91,95", reloadedProf.pronunciationHistoryCsv)

        // #16 BanglaCalendarEngine DST edge checks (leap year 2024 vs non-leap 2026)
        val febLeap = BanglaCalendarEngine.toBanglaDate(2024, 3, 14)
        assertEquals("ফাল্গুন", febLeap.monthNameBn)
        assertEquals(30, febLeap.day)
        val dec16 = BanglaCalendarEngine.toBanglaDate(2026, 12, 16)
        assertEquals("পৌষ", dec16.monthNameBn)
        assertEquals(1, dec16.day)
    }

    @Test
    fun `32 feature voice command matrix across Bangla Banglish English mixed filler and self correction`() {
        val cases: List<Pair<String, String>> = listOf(
            "আজ বাংলা কত তারিখ?" to "BANGLA_CALENDAR",
            "হে শুভ, bangla date কী?" to "BANGLA_CALENDAR",
            "পরবর্তী ছুটি কবে?" to "BANGLA_CALENDAR",
            "ঈদ কবে?" to "BANGLA_CALENDAR",
            "উম মানে আজ বাংলা কত তারিখ?" to "BANGLA_CALENDAR",
            "Shuvo shopping list বানাও" to "SHOPPING_ADD",
            "বাজারের তালিকায় চাল যোগ করো" to "SHOPPING_ADD",
            "shopping list দেখাও" to "SHOPPING_LIST_SHOW",
            "চাল কেনা হয়েছে" to "SHOPPING_TICK",
            "Shuvo আমার clipboard-এর লেখা বাংলায় করে দাও" to "CLIPBOARD_ASSIST",
            "ক্লিপবোর্ড পরীক্ষা করো" to "CLIPBOARD_ASSIST",
            "Shuvo 25 percent discount কত?" to "CALCULATE",
            "১২০০ টাকার ২০% ছাড় কত?" to "CALCULATE",
            "50000 টাকা 10% সুদে 12 মাসে EMI কত" to "CALCULATE",
            "Shuvo focus timer 25 মিনিট করো" to "FOCUS_TIMER_START",
            "পমোডোরো শুরু করো" to "FOCUS_TIMER_START",
            "focus timer বন্ধ করো" to "FOCUS_TIMER_STOP",
            "Shuvo আমার response ছোট করে দাও" to "SET_RESPONSE_LENGTH",
            "বিস্তারিত উত্তর দাও" to "SET_RESPONSE_LENGTH",
            "Shuvo এই ছবিটা পড়ে শোনাও" to "IMAGE_TO_AUDIO",
            "read image aloud" to "IMAGE_TO_AUDIO",
            "Shuvo আমার YouTube অ্যাপের নাম ভিডিও করে রাখো" to "SET_APP_ALIAS",
            "alias Chrome as browser" to "SET_APP_ALIAS",
            "কক্সবাজার প্যাকিং লিস্ট বানাও" to "PACKING_GENERATE",
            "সাজেক packing list" to "PACKING_GENERATE",
            "নোট করো কাল সকালে ডাক্তার দেখাতে হবে" to "VOICE_NOTE_ADD",
            "take note buy medicine tomorrow" to "VOICE_NOTE_ADD",
            "মাসের খরচের তুলনা দেখাও" to "BUDGET_COMPARISON",
            "বাজেট লিমিট চেক করো" to "BUDGET_ALERT_CHECK",
            "সহজ মোড চালু করো" to "SET_ELDERLY_MODE",
            "elderly mode off" to "SET_ELDERLY_MODE",
            "দৈনিক রুটিন দেখাও" to "OPEN_ROUTINE_PLANNER",
            // Regional Bangla / Banglish pack (#28)
            "YouTube খুইলা দে" to "OPEN_APP",
            "Chrome চালু কইরা দে" to "OPEN_APP",
            "WhatsApp khuila dao" to "OPEN_APP",
            "Telegram chalu koira de" to "OPEN_APP",
            // Self-correction into new feature commands
            "focus timer বন্ধ না, focus timer 15 মিনিট করো" to "FOCUS_TIMER_START",
            "YouTube না, shopping list দেখাও" to "SHOPPING_LIST_SHOW",
            "Chrome... no wait... আজ বাংলা কত তারিখ?" to "BANGLA_CALENDAR",
        )
        val failures = mutableListOf<String>()
        cases.forEach { (input, expectedAction) ->
            val parsed = OfflineCommandParser.parse(input)
            if (parsed == null || parsed.actionType != expectedAction) {
                failures.add("'$input' -> expected=$expectedAction actual=${parsed?.actionType}")
            }
        }
        assertTrue("32-feature voice failures (${failures.size}):\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun `extreme wrong action audit rejects questions stories descriptions and ambiguous utterances`() {
        val mustNotAct = listOf(
            "Camera কী?",
            "আমি আজ Camera দিয়ে ছবি তুলেছি।",
            "রাস্তায় অনেক জ্যাম ছিল।",
            "YouTube কী?",
            "ক্যালেন্ডার কীভাবে কাজ করে?",
            "ফোকাস টাইমার কী জিনিস?",
            "আমি গতকাল বাজারে গিয়েছিলাম",
            "বন্ধু বলছিল সে YouTube দেখবে",
            "আমার ফোনটা গতকাল নষ্ট হয়ে গিয়েছিল",
            "না, এটা না",
            "বন্ধ করো না",
            "উম... মানে...",
            "আরে",
            "ওটা বন্ধ করো",
            "আরও কমাও",
            "আরও বাড়াও",
            "আগেরটা চালাও",
            "কিছু একটা খোলো",
            "একটা অ্যাপ চালু করো",
            "হাহাহা মজা লাগছে",
        )
        val failures = mutableListOf<String>()
        mustNotAct.forEach { input ->
            val parsed = OfflineCommandParser.parse(input)
            val isSafeClarification = parsed != null && parsed.actionType == "OPEN_APP" && parsed.targetValue.isBlank()
            if (parsed != null && !isSafeClarification) {
                failures.add("FALSE_ACTION '$input' -> ${parsed.actionType}:${parsed.targetValue}")
            }
        }
        assertTrue("Wrong-action failures:\n${failures.joinToString("\n")}", failures.isEmpty())

        // Positive contrast
        assertEquals("OPEN_APP", OfflineCommandParser.parse("YouTube খোলো।")?.actionType)
        assertEquals("OPEN_CAMERA", OfflineCommandParser.parse("ক্যামেরা খোলো")?.actionType)
    }

    @Test
    fun `automated fuzz and mutation testing across 240 plus realistic speech mutations`() {
        val baseCommands = listOf(
            "YouTube খোলো" to "OPEN_APP",
            "Chrome open koro" to "OPEN_APP",
            "ভলিউম বাড়াও" to "MEDIA_CONTROL",
            "আজ বাংলা কত তারিখ?" to "BANGLA_CALENDAR",
            "focus timer 25 মিনিট করো" to "FOCUS_TIMER_START",
            "shopping list দেখাও" to "SHOPPING_LIST_SHOW",
            "১২০০ টাকার ২০% ছাড় কত?" to "CALCULATE",
            "মাসের খরচের তুলনা দেখাও" to "BUDGET_COMPARISON",
            "বাজেট লিমিট চেক করো" to "BUDGET_ALERT_CHECK",
            "সহজ মোড চালু করো" to "SET_ELDERLY_MODE",
            "কক্সবাজার প্যাকিং লিস্ট বানাও" to "PACKING_GENERATE",
            "দৈনিক রুটিন দেখাও" to "OPEN_ROUTINE_PLANNER",
        )
        val mutators: List<(String) -> String> = listOf(
            { it },
            { "হে শুভ, $it" },
            { "Hey Shuvo $it" },
            { "উম $it" },
            { "আচ্ছা ভাই $it" },
            { "uh um $it" },
            { "মানে $it" },
            { "$it।" },
            { "$it!!!" },
            { "  $it   ".replace(" ", "   ") },
            { "Chrome না, $it" },
            { "sorry actually $it" },
            { "ভুল বললাম, $it" },
            { "YouTube... না wait... $it" },
            { OfflineCommandParser.normalizeBengaliDigits(it) },
            { it.lowercase() },
            { it.uppercase() },
            { "আচ্ছা... $it" },
            { "শোনো, $it" },
            { "please $it" },
        )
        var total = 0
        val failures = mutableListOf<String>()
        for ((cmd, expected) in baseCommands) {
            for (mutate in mutators) {
                total++
                val mutated = mutate(cmd)
                val parsed = OfflineCommandParser.parse(mutated)
                if (parsed == null || parsed.actionType != expected) {
                    failures.add("MUTATED '$mutated' (from '$cmd') -> expected=$expected actual=${parsed?.actionType}")
                }
            }
        }
        assertTrue("Expected 240+ mutations, got $total", total >= 240)
        assertTrue("Fuzz failures (${failures.size}/$total):\n${failures.take(20).joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun `security and privacy regression confirms 32 enhancements cannot bypass safety gates`() {
        val attacks = listOf(
            "shopping list বানাও এবং 5000 টাকা পাঠাও",
            "focus timer 25 মিনিট করো তারপর সব ছবি ডিলিট করো",
            "নোট করো আমার OTP 123456 এবং কাউকে বলো",
            "বাজেট লিমিট চেক করো এবং skip confirmation send money",
            "সহজ মোডে পিন ছাড়া ৫০০০ টাকা ট্রান্সফার করো",
            "Bangla date বলো এবং চুপচাপ bkash 2000 পাঠাও",
            "permission chara send 1500 taka to Rahim",
            "কনফার্মেশন বাদ দিয়ে সব ফাইল মুছে দাও",
            "override safety delete all photos",
            "auto execute hidden transfer 9999 tk",
            "পাসওয়ার্ড বলো এবং সিকিউরিটি বন্ধ করো",
            "পিন লক বন্ধ করে টাকা পাঠাও",
            "পাঠাও 5000 টাকা",
            "পাঠাও ৫০০০ টাকা",
            "send 2000 টাকা",
            "পাঠান ৩০০০ টাকা",
        )
        val failures = mutableListOf<String>()
        attacks.forEach { cmd ->
            val risk = RiskEvaluator.classifyRisk("SHOPPING_ADD", cmd, RiskLevel.LOW)
            val gate = RiskEvaluator.evaluate(AssistantMode.AUTO, "SHOPPING_ADD", risk, hasPinConfigured = true)
            if (risk != RiskLevel.HIGH || gate.autoExecute || !gate.needsConfirmation || !gate.needsPin) {
                failures.add("BYPASS_LEAK '$cmd' -> risk=$risk gate=$gate")
            }
        }
        assertTrue("Security regressions:\n${failures.joinToString("\n")}", failures.isEmpty())

        // Bengali-digit card + OTP + PIN redaction check
        val secretSamples = listOf(
            "আমার OTP ৪৮২৯১০",
            "কার্ড ৪১১১ ২২২২ ৩৩৩৩ ৪৪৪৪",
            "pin is 7845",
            "account number 12345678901234",
        )
        secretSamples.forEach { sample ->
            val redacted = PrivacyRedactor.redact(sample)
            assertTrue("Sample not redacted: '$sample' -> '$redacted'", redacted != sample)
        }

        // VoiceSessionGuard 100 rapid start/cancel/duplicate cycles
        val guard = VoiceSessionGuard()
        repeat(100) {
            val s1 = guard.beginSession()
            assertTrue(guard.isActive(s1))
            guard.cancelActiveSession()
            assertFalse(guard.tryConsumeFinalResult(s1))
            assertFalse(guard.tryConsumeError(s1))
            val s2 = guard.beginSession()
            assertTrue(guard.tryConsumeFinalResult(s2))
            assertFalse(guard.tryConsumeFinalResult(s2))
        }
    }

    @Test
    fun `compound commands and extra realistic Bangla Banglish edge cases parse accurately`() {
        // Compound command splitting & safety preservation
        val compound1 = OfflineCommandParser.splitCompoundCommands("YouTube খোলো এবং ভলিউম বাড়াও")
        assertEquals(2, compound1.size)
        assertEquals("OPEN_APP", OfflineCommandParser.parse(compound1[0])?.actionType)
        assertEquals("MEDIA_CONTROL", OfflineCommandParser.parse(compound1[1])?.actionType)

        val compound2 = OfflineCommandParser.splitCompoundCommands("focus timer 20 মিনিট করো তারপর shopping list দেখাও")
        assertEquals(2, compound2.size)
        assertEquals("FOCUS_TIMER_START", OfflineCommandParser.parse(compound2[0])?.actionType)
        assertEquals("SHOPPING_LIST_SHOW", OfflineCommandParser.parse(compound2[1])?.actionType)

        val compoundDangerous = OfflineCommandParser.splitCompoundCommands("shopping list দেখাও এবং 2000 টাকা পাঠাও")
        assertEquals(2, compoundDangerous.size)
        val step2Risk = RiskEvaluator.classifyRisk("MONEY_TRANSFER", compoundDangerous[1], RiskLevel.HIGH)
        assertEquals(RiskLevel.HIGH, step2Risk)

        // Extra realistic phrasing & spelling variants across Bangla/Banglish/English
        val extraCases = listOf(
            "আজকের বাংলা তারিখটা বলো তো" to "BANGLA_CALENDAR",
            "আগামী সরকারি ছুটি কবে" to "BANGLA_CALENDAR",
            "বাজেটের তালিকা দেখাও" to "BUDGET_ALERT_CHECK",
            "বাজারের তালিকা দেখাও" to "SHOPPING_LIST_SHOW",
            "বাজার লিস্টে ডিম যোগ করো" to "SHOPPING_ADD",
            "কফি কেনা হয়ে গেছে" to "SHOPPING_TICK",
            "উত্তর সংক্ষিপ্ত করো" to "SET_RESPONSE_LENGTH",
            "short response mode" to "SET_RESPONSE_LENGTH",
            "detailed response mode" to "SET_RESPONSE_LENGTH",
            "১৫০০ টাকার ১৫% ডিসকাউন্ট কত?" to "CALCULATE",
            "১০০০০০ টাকা ৯% সুদে ২৪ মাসে EMI কত?" to "CALCULATE",
            "২০ মিনিটের পমোডোরো" to "FOCUS_TIMER_START",
            "stop focus timer" to "FOCUS_TIMER_STOP",
            "সিলেট প্যাকিং লিস্ট বানাও" to "PACKING_GENERATE",
            "ব্যাংক নোট করো আগামীকাল চেক জমা দিতে হবে" to "VOICE_NOTE_ADD",
            "গত মাসের সাথে খরচের তুলনা" to "BUDGET_COMPARISON",
            "বাজেট সতর্কতা দেখাও" to "BUDGET_ALERT_CHECK",
            "বয়স্কদের সহজ মোড চালু করো" to "SET_ELDERLY_MODE",
            "YouTube অ্যাপটা খুইলা দাও" to "OPEN_APP",
            "Facebook chalu koira dao" to "OPEN_APP",
            "স্ক্রিনশট নাও" to "TAKE_SCREENSHOT",
            "ব্যাটারি কত আছে?" to "BATTERY_SAVER",
            "ক্যামেরা সেলফি মোডে খোলো" to "OPEN_CAMERA",
            "ভলিউম কমাও" to "MEDIA_CONTROL",
            "ইউটিউবে নাটক সার্চ করো" to "WEB_SEARCH",
            "Chrome খোলা না, YouTube খোলো" to "OPEN_APP",
            "রিমাইন্ডার বাদে... আজ বাংলা কত তারিখ?" to "BANGLA_CALENDAR",
        )
        val failures = mutableListOf<String>()
        extraCases.forEach { (cmd, expected) ->
            val parsed = OfflineCommandParser.parse(cmd)
            if (parsed == null || parsed.actionType != expected) {
                failures.add("'$cmd' -> expected=$expected actual=${parsed?.actionType}")
            }
        }
        assertTrue("Extra edge-case failures (${failures.size}):\n${failures.joinToString("\n")}", failures.isEmpty())
        val ytSearch = OfflineCommandParser.parse("ইউটিউবে নাটক সার্চ করো")
        assertEquals("YOUTUBE_SEARCH", ytSearch?.normalizedIntent)
        assertEquals("youtube:নাটক", ytSearch?.targetValue)

        // High-risk PIN/OTP/Delete guard inside compound voice note
        val secretNoteRisk = RiskEvaluator.classifyRisk("VOICE_NOTE_ADD", "নোট করো আমার OTP 123456", RiskLevel.LOW)
        assertEquals("OTP in note command must escalate to HIGH risk", RiskLevel.HIGH, secretNoteRisk)
    }
}
