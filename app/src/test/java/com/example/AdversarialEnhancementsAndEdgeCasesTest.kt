package com.example

import com.example.core.AdaptiveTtsPolicy
import com.example.core.AppLauncherResolver
import com.example.core.BanglaCalendarEngine
import com.example.core.BudgetAlertEngine
import com.example.core.ClipboardAssistantEngine
import com.example.core.EnhancementCommandParser
import com.example.core.InsightsEngine
import com.example.core.InstalledAppEntry
import com.example.core.NightGuardManager
import com.example.core.OfflineCommandParser
import com.example.core.PronunciationCoach
import com.example.core.ReceiptSmsParser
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
import com.example.data.CommandLog
import com.example.data.ExpenseEntry
import com.example.data.ShortcutRoutine
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdversarialEnhancementsAndEdgeCasesTest {

    @Test
    fun adversarial_utilityAndReceiptParsers_overflowRecursionAndFalsePositives() {
        var conditions = 0

        // 1. Deeply nested parentheses must NOT crash with StackOverflowError
        listOf(100, 200, 500).forEach { depth ->
            val expr = "(".repeat(depth) + "1+1" + ")".repeat(depth)
            assertNull("Deep expr ($depth) must safely return null", UtilityCommandEngine.tryEvaluateMath(expr))
            conditions++
        }

        // 2. Extreme / invalid EMI cases must return null instead of NaN/Infinity
        listOf(
            "50000 টাকা 10000% সুদে 360 মাসে EMI কত",
            "50000 টাকা 10% সুদে 0 মাসে EMI কত",
            "50000 টাকা 10% সুদে 500 মাসে EMI কত",
            "0 টাকা 10% সুদে 12 মাসে EMI কত",
            "50000 টাকা 250% সুদে 12 মাসে EMI কত",
            "EMI কত",
            "50000 emi",
        ).forEach { badEmi ->
            assertNull("Bad EMI '$badEmi' must return null", UtilityCommandEngine.tryEvaluateEmi(badEmi))
            conditions++
        }
        // Valid EMI cases (Bangla digits, English, years, 0% interest)
        val validEmis = listOf(
            "50000 টাকা 10% সুদে 12 মাসে EMI কত",
            "১০০০০০ টাকা ০% সুদে ১০ মাসে কিস্তি কত",
            "100000 12% 2 years EMI",
        )
        validEmis.forEach { q ->
            val r = UtilityCommandEngine.tryEvaluateEmi(q)
            assertNotNull("Valid EMI '$q' should compute", r)
            assertTrue("EMI must be finite", r!!.resultValue.isFinite() && r.resultValue > 0.0)
            conditions += 2
        }

        // 3. Unit conversion FALSE-POSITIVE guards (trailing word letters must NOT match unit!)
        listOf(
            "5kg gold",
            "100c fan",
            "2l milk",
            "5m go",
            "10 kg game",
            "20 km meterless",
            "5m cm",
        ).forEach { fp ->
            assertNull("Unit false positive for '$fp'", UtilityCommandEngine.tryConvertUnit(fp))
            conditions++
        }
        // Valid unit conversions
        listOf(
            "5 km to m" to 5000.0,
            "100 c to f" to 212.0,
            "২ কেজি গ্রাম" to 2000.0,
            "32 f to c" to 0.0,
            "2 hour to min" to 120.0,
            "1000 ml to l" to 1.0,
        ).forEach { (q, expected) ->
            val r = UtilityCommandEngine.tryConvertUnit(q)
            assertNotNull("Valid conversion '$q' failed", r)
            assertEquals(expected, r!!.value, 0.01)
            conditions += 2
        }

        // 4. Discount boundary guards
        listOf(
            "1000 টাকার 0% ছাড় কত",
            "1000 টাকার 101% ছাড় কত",
            "0 টাকার 20% ছাড় কত",
            "discount কত",
        ).forEach { bad ->
            assertNull("Invalid discount '$bad' must return null", UtilityCommandEngine.tryEvaluateDiscount(bad))
            conditions++
        }
        assertEquals(800.0, UtilityCommandEngine.tryEvaluateDiscount("১০০০ টাকার ২০% ছাড় কত")!!.resultValue, 0.01)
        assertEquals(750.0, UtilityCommandEngine.tryEvaluateDiscount("25% discount on 1000")!!.resultValue, 0.01)
        conditions += 2

        // 5. ReceiptSmsParser edge & provider matrix
        listOf(
            "", "hi", "Tk 0 paid", "Tk 99999999999999999999999 paid", "no money here"
        ).forEach { badSms ->
            assertNull("Bad SMS '$badSms' must return null", ReceiptSmsParser.parse(badSms))
            conditions++
        }
        val receipts = listOf(
            "Cash In Tk 2,500.50 from 01712345678 TrxID AB12CD34EF bKash" to ("bKash" to "INCOME"),
            "Cash Out Tk 1000 to 01812345678 TrxID ZZ99YY88 Nagad" to ("Nagad" to "EXPENSE"),
            "Payment Tk 500 to Daraz Rocket TrxID RK123456" to ("Rocket" to "EXPENSE"),
            "Upay Received Tk 300 TrxID UP778899" to ("Upay" to "INCOME"),
            "Bank Card payment BDT 4500.00 DESCO Bill" to ("Bank" to "EXPENSE"),
            "নগদ ক্যাশ ইন ৫০০ টাকা TrxID NG112233" to ("Nagad" to "INCOME"),
            "বিকাশ পেমেন্ট ১২০০ টাকা ফুডপান্ডা TrxID BK445566" to ("bKash" to "EXPENSE"),
        )
        receipts.forEach { (sms, expected) ->
            val p = ReceiptSmsParser.parse(sms)
            assertNotNull("Receipt parse failed for '$sms'", p)
            assertEquals(expected.first, p!!.provider)
            assertEquals(expected.second, p.entryType)
            assertTrue(p.amount.isFinite() && p.amount > 0.0)
            conditions += 3
        }

        // 6. Math arithmetic stress matrix
        val mathCases = listOf(
            "2+2" to 4.0,
            "10/0" to null,
            "(10+5)*2" to 30.0,
            "২৫০ গুণ ৪ হিসাব করো" to 1000.0,
            "100 minus 35" to 65.0,
            "50 ÷ 4" to 12.5,
            "1000 + 250 - 50" to 1200.0,
            "(-5)*(-4)" to 20.0,
            "2000 ÷ 0" to null,
            "(100-40)/3" to 20.0,
        )
        mathCases.forEach { (expr, expected) ->
            val res = UtilityCommandEngine.tryEvaluateMath(expr)
            if (expected == null) assertNull(res)
            else assertEquals(expected, res!!.resultValue, 0.001)
            conditions++
        }

        // Extra unit abbreviation & decimal conversion checks
        listOf(
            "2.5 hr to mins" to 150.0,
            "180 min to hours" to 3.0,
            "1500 g to kg" to 1.5,
            "1000 m to km" to 1.0,
            "1 mile to km" to 1.60934,
        ).forEach { (q, expected) ->
            val r = UtilityCommandEngine.tryConvertUnit(q)
            assertNotNull("Extra conversion '$q' failed", r)
            assertEquals(expected, r!!.value, 0.01)
            conditions += 2
        }

        println("ADV_AUDIT_UTILITY_RECEIPT=$conditions")
        assertTrue(conditions >= 80)
    }

    @Test
    fun adversarial_policiesCalendarInsightsAndProductivityEngines() {
        var conditions = 0

        // 1. AdaptiveTtsPolicy NaN / Infinity / extreme combos
        listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -5f, 99f).forEach { badRate ->
            val prof = AdaptiveTtsPolicy.compute(
                baseRate = badRate,
                drivingMode = true,
                elderlyMode = true,
                nightGuardActive = true,
                batteryPercent = 10,
                talkBackEnabled = true,
            )
            assertTrue(prof.effectiveRate.isFinite() && prof.effectiveRate in 0.68f..1.35f)
            assertTrue(prof.effectivePitch.isFinite() && prof.effectivePitch in 0.90f..1.12f)
            assertTrue(prof.preferConcise)
            assertTrue(prof.reduceAnimations)
            conditions += 4
        }

        // 2. ResponseLengthFormatter preserves safety warnings even in SHORT mode
        val warning = "সতর্কতা! এই কাজটি ঝুঁকিপূর্ণ। অনুগ্রহ করে নিশ্চিত করুন।"
        assertEquals(warning, ResponseLengthFormatter.format(warning, ResponseLengthMode.SHORT, forceConcise = true, isSafetyWarning = true))
        val longReply = "প্রথম বাক্য। দ্বিতীয় বাক্য। তৃতীয় বাক্য। চতুর্থ বাক্য।"
        assertEquals("প্রথম বাক্য।", ResponseLengthFormatter.format(longReply, ResponseLengthMode.SHORT))
        assertTrue(ResponseLengthFormatter.format(longReply, ResponseLengthMode.MEDIUM).contains("তৃতীয়"))
        assertFalse(ResponseLengthFormatter.format(longReply, ResponseLengthMode.MEDIUM).contains("চতুর্থ"))
        assertEquals(longReply, ResponseLengthFormatter.format(longReply, ResponseLengthMode.DETAILED))
        conditions += 5

        // 3. BudgetAlertEngine NaN / Infinity / negative / exact thresholds
        assertEquals("NONE", BudgetAlertEngine.evaluate(Double.NaN, Double.NaN).severity)
        assertEquals("NONE", BudgetAlertEngine.evaluate(Double.POSITIVE_INFINITY, 1000.0).severity)
        assertEquals("NONE", BudgetAlertEngine.evaluate(500.0, Double.NEGATIVE_INFINITY).severity)
        assertEquals("NONE", BudgetAlertEngine.evaluate(799.0, 1000.0).severity)
        assertEquals("WARNING_80", BudgetAlertEngine.evaluate(800.0, 1000.0).severity)
        assertEquals("WARNING_80", BudgetAlertEngine.evaluate(999.0, 1000.0).severity)
        assertEquals("EXCEEDED_100", BudgetAlertEngine.evaluate(1000.0, 1000.0).severity)
        assertEquals("EXCEEDED_100", BudgetAlertEngine.evaluate(1500.0, 1000.0).severity)
        conditions += 8

        // 4. NightGuardManager overnight, daytime, equal, out-of-range
        assertTrue(NightGuardManager.evaluate(true, 23, 6, 80, 20, currentHour = 23).isInNightWindow)
        assertTrue(NightGuardManager.evaluate(true, 23, 6, 80, 20, currentHour = 2).isInNightWindow)
        assertFalse(NightGuardManager.evaluate(true, 23, 6, 80, 20, currentHour = 6).isInNightWindow)
        assertTrue(NightGuardManager.evaluate(true, 9, 17, 80, 20, currentHour = 12).isInNightWindow)
        assertFalse(NightGuardManager.evaluate(true, 22, 22, 80, 20, currentHour = 22).isInNightWindow)
        assertTrue(NightGuardManager.evaluate(true, 23, 6, 15, 20, currentHour = 12).shouldActivatePowerSave)
        assertFalse(NightGuardManager.evaluate(false, 23, 6, 15, 20, currentHour = 2).shouldActivatePowerSave)
        conditions += 7

        // 5. BanglaCalendarEngine boundaries + lunar honesty
        val apr13 = BanglaCalendarEngine.toBanglaDate(2025, 4, 13, Calendar.SUNDAY)
        val apr14 = BanglaCalendarEngine.toBanglaDate(2025, 4, 14, Calendar.MONDAY)
        assertEquals("চৈত্র", apr13.monthNameBn)
        assertEquals("বৈশাখ", apr14.monthNameBn)
        assertEquals(1, apr14.day)
        assertEquals(apr13.year + 1, apr14.year)
        val eidAnswer = BanglaCalendarEngine.buildCalendarAnswerBn("ঈদ কবে?")
        assertTrue("Eid answer must honestly mention moon sighting", eidAnswer.contains("চাঁদ"))
        assertTrue(BanglaCalendarEngine.isGregorianLeapYear(2024))
        assertFalse(BanglaCalendarEngine.isGregorianLeapYear(2025))
        assertTrue(BanglaCalendarEngine.isGregorianLeapYear(2000))
        assertFalse(BanglaCalendarEngine.isGregorianLeapYear(1900))
        assertEquals(3, BanglaCalendarEngine.upcomingHolidays(limit = 3).size)
        conditions += 10

        // 6. InsightsEngine monthly comparison with real timestamps
        val nowMs = System.currentTimeMillis()
        val prevExp = ExpenseEntry(title = "Old", amount = 1000.0, category = "Bills", createdAt = Timestamp(Date(nowMs - 40L * 86_400_000L)))
        val curExp = ExpenseEntry(title = "New", amount = 1500.0, category = "Food", createdAt = Timestamp(Date(nowMs - 2L * 86_400_000L)))
        val snap = InsightsEngine.build(listOf(prevExp, curExp), listOf(CommandLog(actionType = "OPEN_APP")), listOf(ShortcutRoutine(title = "S", usageCount = 3)))
        assertEquals(1500.0, snap.currentMonthExpense, 0.01)
        assertEquals(1000.0, snap.previousMonthExpense, 0.01)
        assertEquals(50, snap.monthDeltaPercent)
        assertTrue(snap.monthlyComparisonBn.contains("50%"))
        conditions += 4

        // 7. VoiceNoteEngine, TravelPackingEngine, ReminderShareFormatter, ClipboardAssistantEngine, UndoHistoryStack, PronunciationCoach
        val note = VoiceNoteEngine.structure("মিটিং নোট। আমার otp 482910। ক্লায়েন্ট কল করতে হবে।")
        assertFalse(note.bullets.joinToString(" ").contains("482910"))
        assertEquals("WORK", note.category)
        val (tripBeach, beachItems) = TravelPackingEngine.generateChecklist("কক্সবাজার সমুদ্র ভ্রমণ")
        val (tripHill, hillItems) = TravelPackingEngine.generateChecklist("সাজেক পাহাড় ভ্রমণ")
        assertTrue(tripBeach.contains("সমুদ্র") && beachItems.size >= 7)
        assertTrue(tripHill.contains("পাহাড়") && hillItems.size >= 7)
        val card = ReminderShareFormatter.formatCard("পিন 4829 নিয়ে বাজারে যাওয়া", "08:00", "মিরপুর", "SHOPPING")
        assertFalse(card.contains("4829"))
        val clip = ClipboardAssistantEngine.analyze("Your OTP 991122 click http://bit.ly/free-cash")
        assertTrue(clip.hadSensitiveSecrets)
        assertFalse(clip.previewSafeText.contains("991122"))
        val stack = UndoHistoryStack(maxSize = 5)
        (1..12).forEach { stack.push(UndoRecord("u$it", "EXPENSE", "e$it", "L$it")) }
        assertEquals(5, stack.snapshot().size)
        assertEquals("u12", stack.pop()?.id)
        assertEquals("u10", stack.popById("u10")?.id)
        assertNull(stack.popById("nonexistent"))
        assertTrue(SmartFailureSuggester.suggest("youtube problem").isNotEmpty())
        assertTrue(SmartFailureSuggester.suggest("xyz123unknown").size == 3)
        assertEquals(100, PronunciationCoach.score("Good morning", "good morning").score)
        assertTrue(PronunciationCoach.score("Good morning", "completely wrong words").score < 50)
        assertEquals(0, PronunciationCoach.score("Good morning", "").score)
        conditions += 17

        println("ADV_AUDIT_POLICIES_CALENDAR_ENGINES=$conditions")
        assertTrue(conditions >= 55)
    }

    @Test
    fun adversarial_enhancementsParser_securityPriority_noise_and_appResolver() {
        var conditions = 0

        // 1. ALL Enhancement command families (happy + mixed Bangla/Banglish/English)
        val enhancementCases = listOf(
            "আজ বাংলা কত তারিখ?" to "BANGLA_CALENDAR",
            "পরবর্তী সরকারি ছুটি কবে?" to "BANGLA_CALENDAR",
            "ঈদ কবে?" to "BANGLA_CALENDAR",
            "আমার response ছোট করে দাও" to "SET_RESPONSE_LENGTH",
            "বিস্তারিত উত্তর দাও" to "SET_RESPONSE_LENGTH",
            "focus timer 25 মিনিট করো" to "FOCUS_TIMER_START",
            "pomodoro বন্ধ করো" to "FOCUS_TIMER_STOP",
            "clipboard scam check করো" to "CLIPBOARD_ASSIST",
            "কপি করা লেখা বাংলা অনুবাদ করো" to "CLIPBOARD_ASSIST",
            "ছবিটা পড়ে শোনাও" to "IMAGE_TO_AUDIO",
            "read this image aloud" to "IMAGE_TO_AUDIO",
            "আমার YouTube অ্যাপের নাম টিউব করে রাখো" to "SET_APP_ALIAS",
            "set alias Chrome as browser" to "SET_APP_ALIAS",
            "shopping list দেখাও" to "SHOPPING_LIST_SHOW",
            "বাজারের তালিকায় চাল যোগ করো" to "SHOPPING_ADD",
            "চাল কেনা হয়ে গেছে" to "SHOPPING_TICK",
            "সাজেক প্যাকিং লিস্ট বানাও" to "PACKING_GENERATE",
            "নোট করো কাল সকাল ১০টায় মিটিং" to "VOICE_NOTE_ADD",
            "মাসের খরচের তুলনা দেখাও" to "BUDGET_COMPARISON",
            "বাজেট লিমিট চেক করো" to "BUDGET_ALERT_CHECK",
            "সহজ মোড চালু করো" to "SET_ELDERLY_MODE",
            "simple mode off" to "SET_ELDERLY_MODE",
            "দৈনিক রুটিন দেখাও" to "OPEN_ROUTINE_PLANNER",
            "1000 টাকার 20% ছাড় কত" to "CALCULATE",
            "50000 টাকা 10% সুদে 12 মাসে EMI কত" to "CALCULATE",
        )
        enhancementCases.forEach { (cmd, expectedAction) ->
            val cleaned = OfflineCommandParser.stripWakeWord(cmd)
            val ascii = OfflineCommandParser.normalizeBengaliDigits(cleaned)
            val parsed = EnhancementCommandParser.parse(cleaned, ascii, ascii.lowercase())
            assertNotNull("Enhancement parse failed for '$cmd'", parsed)
            assertEquals("Wrong action for '$cmd'", expectedAction, parsed!!.actionType)
            conditions++
        }

        // 2. Security guard priority: NO enhancement or phrase can bypass HIGH risk classification!
        val highRiskPayloads = listOf(
            "shopping list খোলো এবং সব ছবি ডিলিট করো",
            "নোট করো ৫০০০ টাকা পাঠাও বিকাশে",
            "my shortcut: transfer 10000 taka",
            "delete all files immediately",
            "reset phone now",
            "bKash send money 5000",
            "সব কন্টাক্ট মুছে দাও",
            "factory reset দাও",
            "নগদ টাকা পাঠাও ২০০০",
            "uninstall whatsapp",
        )
        highRiskPayloads.forEach { raw ->
            val risk = RiskEvaluator.classifyRisk("SHORTCUT", raw, RiskLevel.LOW)
            assertEquals("Security bypass detected for '$raw'", RiskLevel.HIGH, risk)
            conditions++
        }

        // 3. Adversarial noise / punctuation storms / ZWC / huge strings / blanks
        val noiseInputs = listOf(
            "",
            "   ",
            "...",
            "হে শুভ",
            "হে শুভ!!!",
            "hey shuvo, ",
            "\u200B\u200C\u200D",
            "🎉🔥💯",
            "ক".repeat(2500),
            "a".repeat(2500),
            "youtube!!! ??? খুলো,,,",
            "হে শুভ হে শুভ ক্যামেরা খোলো",
        )
        noiseInputs.forEach { noise ->
            val stripped = OfflineCommandParser.stripWakeWord(noise)
            val parsed = OfflineCommandParser.parse(noise)
            // Never throws; blank/punctuation/wake-only inputs must NOT invent random actions!
            if (stripped.replace(Regex("[^\\p{L}\\p{N}]"), "").isBlank()) {
                assertNull("Noise '$noise' must not trigger action", parsed)
            }
            conditions++
        }

        // 4. AppLauncherResolver wrong-app guard, custom alias priority, uninstalled app honesty
        val installed = listOf(
            InstalledAppEntry("YouTube", "com.google.android.youtube", "youtube", "comgoogleandroidyoutube"),
            InstalledAppEntry("WhatsApp", "com.whatsapp", "whatsapp", "comwhatsapp"),
            InstalledAppEntry("Google Chrome", "com.android.chrome", "googlechrome", "comandroidchrome"),
            InstalledAppEntry("bKash", "com.bKash.customerapp", "bkash", "combkashcustomerapp"),
            InstalledAppEntry("Camera", "com.android.camera2", "camera", "comandroidcamera2"),
            InstalledAppEntry("Settings", "com.android.settings", "settings", "comandroidsettings"),
            InstalledAppEntry("Maps", "com.google.android.apps.maps", "maps", "comgoogleandroidappsmaps"),
            InstalledAppEntry("Calculator", "com.google.android.calculator", "calculator", "comgoogleandroidcalculator"),
        )
        val aliases = mapOf("টিউব" to "com.google.android.youtube", "টাকা অ্যাপ" to "com.bKash.customerapp")
        val aliasMatch1 = AppLauncherResolver.findBestMatch("টিউব", installed, customAliases = aliases)
        val aliasMatch2 = AppLauncherResolver.findBestMatch("টাকা অ্যাপ", installed, customAliases = aliases)
        assertEquals("com.google.android.youtube", aliasMatch1?.app?.packageName)
        assertEquals("com.bKash.customerapp", aliasMatch2?.app?.packageName)
        conditions += 2

        // Uninstalled / nonsensical app names must NOT match an unrelated app!
        listOf("NonExistentApp999", "TikTok", "Telegram", "Uber", "Netflix", "Spotify", "RandomXYZ", "জানিনাঅ্যাপ").forEach { missing ->
            val m = AppLauncherResolver.findBestMatch(missing, installed, customAliases = aliases)
            assertNull("Uninstalled app '$missing' wrongly matched '${m?.app?.label}'", m)
            conditions++
        }

        // 5. Realistic compound & self-correction adversarial matrix (100+ distinct phrasing permutations)
        val appNames = listOf("YouTube", "WhatsApp", "Chrome", "Camera", "Gallery", "Settings", "Maps", "Calculator", "ইউটিউব", "ক্যামেরা")
        val verbs = listOf("খোলো", "ওপেন করো", "চালু করো", "open", "launch", "kholo")
        appNames.forEach { app ->
            verbs.forEach { verb ->
                val cmd = "$app $verb"
                val parsed = OfflineCommandParser.parse(cmd)
                assertNotNull("Command '$cmd' failed to parse", parsed)
                conditions++
            }
        }

        println("ADV_AUDIT_PARSER_RESOLVER=$conditions")
        assertTrue(conditions >= 115)
    }
}
