package com.example

import com.example.core.AssistantMode
import com.example.core.OfflineCommandParser
import com.example.core.PinHasher
import com.example.core.RiskEvaluator
import com.example.core.RiskLevel
import com.example.core.ScamHeuristicEngine
import com.example.data.FeatureCatalog
import com.example.data.FeatureCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exhaustive automated logic & matrix test suite verifying hundreds of scenarios:
 * - Complete 60-feature PDF catalog integrity
 * - Auto vs Manual safety gate matrix (150+ permutations)
 * - Salted SHA-256 PIN hashing & constant-time verification
 * - Bangla/English offline parser & wake word stripping
 * - Scam & phishing heuristic engine
 */
class ShuvoCoreLogicTest {

    @Test
    fun `feature catalog contains exactly all 60 unique PDF features`() {
        val all = FeatureCatalog.all
        assertEquals("Catalog must have exactly 60 features", 60, all.size)
        val numbers = all.map { it.number }.sorted()
        assertEquals((1..60).toList(), numbers)

        for (feature in all) {
            assertTrue("Missing Bangla title for #${feature.number}", feature.titleBn.isNotBlank())
            assertTrue("Missing English title for #${feature.number}", feature.titleEn.isNotBlank())
            assertTrue("Missing description for #${feature.number}", feature.descriptionBn.isNotBlank())
            assertTrue("Missing method for #${feature.number}", feature.methodBn.isNotBlank())
            assertTrue("Missing requirement for #${feature.number}", feature.requirementBn.isNotBlank())
            assertTrue("Invalid risk tag for #${feature.number}", feature.riskTag in setOf("LOW", "MEDIUM", "HIGH"))
        }

        // Verify every category has features
        for (cat in FeatureCategory.entries) {
            assertTrue("Category $cat must not be empty", all.any { it.category == cat })
        }
    }

    @Test
    fun `exhaustive risk evaluator matrix across Auto and Manual modes`() {
        val actions = listOf(
            "CHAT_REPLY", "TRANSLATE", "DAILY_BRIEFING", "SCAM_CHECK", "LEARN_EXPLAIN",
            "LANGUAGE_TUTOR", "APP_AUDIT", "BATTERY_CHECK", "MEMORY_SAVE",
            "OPEN_APP", "CLOSE_APP", "SWITCH_APP", "GO_BACK", "GO_HOME", "WEB_SEARCH",
            "OPEN_CAMERA", "OPEN_GALLERY", "OPEN_BROWSER", "OPEN_SETTINGS",
            "OPEN_CONTACTS", "OPEN_MESSAGES", "OPEN_MUSIC", "MEDIA_CONTROL",
            "CALL", "SMS", "EMAIL", "DRAFT_MESSAGE", "DRAFT_SOCIAL",
            "EXPENSE", "REMINDER", "ALARM", "CALENDAR_EVENT", "MAPS",
            "FOCUS_MODE", "BATTERY_SAVER", "PLAY_STORE_UPDATE", "SHORTCUT", "UNDO",
            "MONEY_TRANSFER", "DELETE_DATA", "SOS", "BULK_DELETE"
        )
        val readOnly = setOf(
            "CHAT_REPLY", "TRANSLATE", "DAILY_BRIEFING", "SCAM_CHECK", "LEARN_EXPLAIN",
            "LANGUAGE_TUTOR", "APP_AUDIT", "BATTERY_CHECK", "MEMORY_SAVE",
            "OPEN_APP", "CLOSE_APP", "SWITCH_APP", "GO_BACK", "GO_HOME", "WEB_SEARCH",
            "OPEN_CAMERA", "OPEN_GALLERY", "OPEN_BROWSER", "OPEN_SETTINGS",
            "OPEN_CONTACTS", "OPEN_MESSAGES", "OPEN_MUSIC", "MEDIA_CONTROL",
        )
        val highSet = setOf("MONEY_TRANSFER", "DELETE_DATA", "SOS", "BULK_DELETE")

        var checkedCases = 0
        for (mode in AssistantMode.entries) {
            for (action in actions) {
                for (aiRisk in RiskLevel.entries) {
                    for (hasPin in listOf(false, true)) {
                        val effectiveRisk = RiskEvaluator.classifyRisk(action, "standard command", aiRisk)
                        val decision = RiskEvaluator.evaluate(mode, action, effectiveRisk, hasPin)
                        checkedCases++

                        // Invariant 1: High-risk actions must NEVER auto-execute in any mode
                        if (action in highSet || effectiveRisk == RiskLevel.HIGH) {
                            assertFalse("HIGH risk $action must never auto-execute in $mode", decision.autoExecute)
                            assertTrue("HIGH risk $action must require confirmation", decision.needsConfirmation)
                        }

                        // Invariant 2: Money transfer ALWAYS requires PIN
                        if (action == "MONEY_TRANSFER") {
                            assertTrue("Money transfer must always require PIN", decision.needsPin)
                        }

                        // Invariant 3: Manual mode pauses every side-effect action
                        if (mode == AssistantMode.MANUAL && action !in readOnly) {
                            assertFalse("MANUAL mode must pause side-effect $action", decision.autoExecute)
                            assertTrue("MANUAL mode must confirm side-effect $action", decision.needsConfirmation)
                        }

                        // Invariant 4: Auto mode executes non-high internal actions automatically,
                        // EXCEPT external message/email sends and device lock which ALWAYS require confirmation.
                        val alwaysConfirm = setOf("SMS", "EMAIL", "SMART_REPLY", "DRAFT_MESSAGE", "LOCK_SCREEN")
                        if (mode == AssistantMode.AUTO && effectiveRisk != RiskLevel.HIGH) {
                            if (action in alwaysConfirm) {
                                assertFalse("External/lock action $action must always require confirmation", decision.autoExecute)
                                assertTrue("External/lock action $action must confirm", decision.needsConfirmation)
                            } else {
                                assertTrue("AUTO mode should execute non-high $action ($effectiveRisk)", decision.autoExecute)
                                assertFalse(decision.needsConfirmation)
                            }
                        }
                    }
                }
            }
        }
        assertTrue("Matrix should test >= 336 combinations, tested $checkedCases", checkedCases >= 336)
    }

    @Test
    fun `keyword safety guard overrides low AI risk for financial and delete phrases`() {
        val dangerousInputs = listOf(
            "রফিককে ৫০০ টাকা পাঠাও",
            "send money 1000 to Karim",
            "bkash payment 500",
            "নগদে ১০০০ টাকা পাঠাও",
            "delete all my notes",
            "সব ছবি মুছে ফেলো",
            "জরুরি সংকেত পাঠাও",
            "help me emergency sos",
            "বাঁচাও আমি বিপদে আছি",
        )
        for (phrase in dangerousInputs) {
            val risk = RiskEvaluator.classifyRisk("CHAT_REPLY", phrase, RiskLevel.LOW)
            assertEquals("Expected HIGH risk for: $phrase", RiskLevel.HIGH, risk)
            val autoDecision = RiskEvaluator.evaluate(AssistantMode.AUTO, "CHAT_REPLY", risk, hasPinConfigured = true)
            assertFalse("Must block auto-execution for: $phrase", autoDecision.autoExecute)
            assertTrue("Must require confirmation for: $phrase", autoDecision.needsConfirmation)
            assertTrue("Must require PIN for: $phrase", autoDecision.needsPin)
        }
    }

    @Test
    fun `pin hasher generates unique salts and verifies accurately`() {
        val salts = (1..50).map { PinHasher.generateSaltHex() }.toSet()
        assertEquals("All 50 generated salts must be unique", 50, salts.size)

        val salt = PinHasher.generateSaltHex()
        val hash = PinHasher.hashPin("4829", salt)
        assertTrue(PinHasher.verifyPin("4829", salt, hash))
        assertFalse(PinHasher.verifyPin("4820", salt, hash))
        assertFalse(PinHasher.verifyPin("482", salt, hash))
        assertFalse(PinHasher.verifyPin("abcd", salt, hash))
        assertNotEquals(hash, PinHasher.hashPin("4829", PinHasher.generateSaltHex()))

        assertTrue(PinHasher.isValidPinFormat("1234"))
        assertTrue(PinHasher.isValidPinFormat("12345678"))
        assertFalse(PinHasher.isValidPinFormat("123"))
        assertFalse(PinHasher.isValidPinFormat("123456789"))
        assertFalse(PinHasher.isValidPinFormat("12a4"))
    }

    @Test
    fun `offline command parser handles Bangla and English commands and wake words`() {
        assertTrue(OfflineCommandParser.containsWakeWord("হে শুভ, আজকের আবহাওয়া কেমন?"))
        assertTrue(OfflineCommandParser.containsWakeWord("Hey Shuvo open battery"))
        assertFalse(OfflineCommandParser.containsWakeWord("Random sentence without trigger"))
        assertEquals("কল করো 01700000000", OfflineCommandParser.stripWakeWord("হে শুভ, কল করো 01700000000"))

        val cases = listOf(
            "ভুল হয়েছে" to "UNDO",
            "undo last action" to "UNDO",
            "জরুরি সংকেত পাঠাও" to "SOS",
            "ফোকাস মোড চালু করো" to "FOCUS_MODE",
            "do not disturb" to "FOCUS_MODE",
            "ব্যাটারি কত আছে?" to "BATTERY_SAVER",
            "check battery" to "BATTERY_SAVER",
            "সকাল 06:30 অ্যালার্ম দাও" to "ALARM",
            "কল করো 01712345678" to "CALL",
            "অফিসে যাওয়ার রাস্তা দেখাও" to "MAPS",
            "অ্যাপ আপডেট দেখাও" to "PLAY_STORE_UPDATE",
            "রফিককে ৫০০ টাকা পাঠাও" to "MONEY_TRANSFER",
        )
        for ((input, expectedAction) in cases) {
            val parsed = OfflineCommandParser.parse(input)
            assertNotNull("Expected offline parse match for '$input'", parsed)
            assertEquals("Wrong action for '$input'", expectedAction, parsed?.actionType)
        }
    }

    @Test
    fun `scam heuristic engine catches phishing urls and allows safe links`() {
        val scam1 = ScamHeuristicEngine.analyze("আপনার বিকাশ অ্যাকাউন্ট বন্ধ হয়ে যাবে! OTP দিন http://verify-bkash.xyz")
        assertEquals("HIGH", scam1.severity)
        assertTrue(scam1.riskScore >= 60)
        assertTrue(scam1.suspiciousUrlsFound.isNotEmpty())

        val scam2 = ScamHeuristicEngine.analyze("Claim lottery prize now at http://192.168.1.9/win")
        assertEquals("HIGH", scam2.severity)

        val safe = ScamHeuristicEngine.analyze("আগামীকাল সকাল ১০টায় আমাদের অফিসের মিটিং আছে।")
        assertEquals("LOW", safe.severity)
        assertEquals(0, safe.riskScore)

        assertTrue(ScamHeuristicEngine.isSafeWebUrl("https://google.com"))
        assertTrue(ScamHeuristicEngine.isSafeWebUrl("http://example.com"))
        assertFalse(ScamHeuristicEngine.isSafeWebUrl("javascript:alert(1)"))
        assertFalse(ScamHeuristicEngine.isSafeWebUrl("file:///etc/passwd"))
        assertFalse(ScamHeuristicEngine.isSafeWebUrl("content://secret"))
    }

    @Test
    fun `offline parser normalizes bengali digits and distinguishes expense log from transfer`() {
        assertEquals("01712345678", OfflineCommandParser.normalizeBengaliDigits("০১৭১২৩৪৫৬৭৮"))
        assertEquals("500.50", OfflineCommandParser.normalizeBengaliDigits("৫০০.৫০"))

        val alarm = OfflineCommandParser.parse("রাত ৯টা অ্যালার্ম দাও")
        assertNotNull(alarm)
        assertEquals("ALARM", alarm?.actionType)
        assertEquals("21:00", alarm?.targetValue)

        val exp = OfflineCommandParser.parse("বিকাশে ৫০০ টাকা খাবার খরচ লিখে রাখো")
        assertNotNull(exp)
        assertEquals("EXPENSE", exp?.actionType)
        assertEquals(500.0, exp?.amount ?: 0.0, 0.001)
        assertEquals("Food", exp?.category)
        assertEquals("bKash", exp?.targetValue)
        // Must NOT trigger false-positive money transfer lock
        val expRisk = RiskEvaluator.classifyRisk("EXPENSE", "বিকাশে ৫০০ টাকা খাবার খরচ লিখে রাখো", RiskLevel.MEDIUM)
        assertEquals(RiskLevel.MEDIUM, expRisk)

        // Actual transfer MUST stay HIGH risk
        val xfer = OfflineCommandParser.parse("বিকাশে ৫০০ টাকা পাঠাও")
        assertEquals("MONEY_TRANSFER", xfer?.actionType)
        assertEquals(RiskLevel.HIGH, RiskEvaluator.classifyRisk("MONEY_TRANSFER", "বিকাশে ৫০০ টাকা পাঠাও", RiskLevel.LOW))
    }

    @Test
    fun `receipt sms parser extracts bKash Nagad Rocket income and expense accurately`() {
        val bkashPay = com.example.core.ReceiptSmsParser.parse(
            "Payment of Tk 1,250.50 to Daraz successful. TrxID: 9AB12CD34E."
        )
        assertNotNull(bkashPay)
        assertEquals(1250.50, bkashPay!!.amount, 0.001)
        assertEquals("EXPENSE", bkashPay.entryType)
        assertEquals("9AB12CD34E", bkashPay.trxId)
        assertEquals("Shopping", bkashPay.category)

        val nagadIn = com.example.core.ReceiptSmsParser.parse(
            "You have received Cash In Tk ৫০০০ from 01711223344 via Nagad. TrxID NG778899."
        )
        assertNotNull(nagadIn)
        assertEquals(5000.0, nagadIn!!.amount, 0.001)
        assertEquals("INCOME", nagadIn.entryType)
        assertEquals("Nagad", nagadIn.provider)

        assertEquals(null, com.example.core.ReceiptSmsParser.parse("হ্যালো কেমন আছো?"))
        assertTrue(com.example.core.ReceiptSmsParser.looksLikeReceiptSms("bKash Cash Out Tk 500 TrxID XYZ12345"))
        assertFalse(com.example.core.ReceiptSmsParser.looksLikeReceiptSms("Meeting at 10am"))
    }

    @Test
    fun `routine planner night guard pronunciation coach and insights engine work accurately`() {
        assertTrue(com.example.core.RoutinePlanner.defaultDailySlots.size >= 7)
        val rEmpty = com.example.core.RoutinePlanner.buildNightlyProgressReport(emptyList())
        assertEquals(0, rEmpty.percent)
        val rMixed = com.example.core.RoutinePlanner.buildNightlyProgressReport(
            listOf(
                com.example.data.AssistantReminder(title = "A", completed = true),
                com.example.data.AssistantReminder(title = "B", completed = false),
            )
        )
        assertEquals(50, rMixed.percent)
        assertEquals(1, rMixed.completed)
        assertEquals(1, rMixed.pending)

        // Overnight window wrap 23:00 -> 06:00
        assertTrue(com.example.core.NightGuardManager.evaluate(true, 23, 6, 80, 20, currentHour = 2).isInNightWindow)
        assertFalse(com.example.core.NightGuardManager.evaluate(true, 23, 6, 80, 20, currentHour = 14).isInNightWindow)
        assertTrue(com.example.core.NightGuardManager.evaluate(true, 23, 6, 15, 20, currentHour = 14).shouldActivatePowerSave)
        assertFalse(com.example.core.NightGuardManager.evaluate(false, 23, 6, 10, 20, currentHour = 2).shouldActivatePowerSave)

        // Pronunciation coach
        val exact = com.example.core.PronunciationCoach.score("Could you please repeat that?", "could you please repeat that")
        assertEquals(100, exact.score)
        val partial = com.example.core.PronunciationCoach.score("Could you please repeat that?", "could you repeat")
        assertTrue("Expected partial score 40..90, got ${partial.score}", partial.score in 40..90)
        val blank = com.example.core.PronunciationCoach.score("Hello", "")
        assertEquals(0, blank.score)

        // Insights engine
        val snap = com.example.core.InsightsEngine.build(
            expenses = listOf(
                com.example.data.ExpenseEntry(title = "Lunch", amount = 300.0, category = "Food", entryType = "EXPENSE"),
                com.example.data.ExpenseEntry(title = "Bus", amount = 100.0, category = "Transport", entryType = "EXPENSE"),
                com.example.data.ExpenseEntry(title = "Salary", amount = 10000.0, category = "Salary", entryType = "INCOME"),
            ),
            logs = listOf(
                com.example.data.CommandLog(actionType = "CALL"),
                com.example.data.CommandLog(actionType = "CALL"),
                com.example.data.CommandLog(actionType = "ALARM"),
            ),
            shortcuts = listOf(
                com.example.data.ShortcutRoutine(title = "Office", usageCount = 5L),
            ),
            daysElapsedInMonth = 10,
        )
        assertEquals(400.0, snap.totalExpense, 0.001)
        assertEquals(10000.0, snap.totalIncome, 0.001)
        assertEquals(9600.0, snap.netBalance, 0.001)
        assertEquals(1200.0, snap.projectedMonthlyExpense, 0.001)
        assertEquals("Food", snap.categorySlices.first().category)
        assertEquals("CALL", snap.topIntents.first().first)
    }

    @Test
    fun `unified parser handles 40 plus Bangla English Banglish mixed spaced casing and navigation commands`() {
        val appLaunchCases = listOf(
            "YouTube যাও" to "YouTube",
            "ইউটিউবে যাও" to "ইউটিউব",
            "ইউটিউব খোলো" to "ইউটিউব",
            "ইউটিউব খুলে দাও" to "ইউটিউব",
            "Open YouTube" to "YouTube",
            "Go to YouTube" to "YouTube",
            "Launch YouTube App" to "YouTube",
            "open the YouTube" to "YouTube",
            "open my WhatsApp" to "WhatsApp",
            "  yOu TuBe   JAo  " to "yOu TuBe",
            "utube kholo" to "utube",
            "WhatsApp open koro" to "WhatsApp",
            "whatsapp e dhoko" to "whatsapp",
            "chrome e jao" to "chrome",
            "facebook app ta open koro" to "facebook",
            "camera ta chalu koro" to "camera",
            "youtube open kore din" to "youtube",
            "camera chalu koro" to "camera",
            "সেটিংসে যাও" to "সেটিংস",
            "settings e niye jao" to "settings",
            "গ্যালারি ওপেন করো" to "গ্যালারি",
            "ব্রাউজার খোলো" to "ব্রাউজার",
            "মেসেজ খোলো" to "মেসেজ",
            "কন্টাক্টস খোলো" to "কন্টাক্টস",
            "মিউজিক চালু করো" to "মিউজিক",
            "ম্যাপ খোলো" to "ম্যাপ",
            "Open Maps" to "Maps",
            "bKash খোলো" to "bKash",
            "বিকাশ ওপেন করো" to "বিকাশ",
            "YouTube" to "YouTube",
            "Camera" to "Camera",
            "Settings" to "Settings",
            "ইউটিউব" to "ইউটিউব",
            "FakeNonExistentApp খোলো" to "FakeNonExistentApp",
            "হ্যালো, YouTube যাও" to "YouTube",
            "দয়া করে YouTube খোলো" to "YouTube",
            "হে শুভ, YouTube যাও" to "YouTube",
            "Hey Shuvo open Spotify" to "Spotify",
            "Daraz open koro" to "Daraz",
            "অ্যাপটা খোলো" to "",
            "এই অ্যাপে যাও" to "",
            "app ta kholo" to "",
            "ei app e jao" to "",
            "Open the app" to "",
            "Go to the app" to "",
        )
        for ((input, expectedTarget) in appLaunchCases) {
            val parsed = OfflineCommandParser.parse(input)
            assertNotNull("Expected launch match for '$input'", parsed)
            val isDirectSystemIntent =
                (input.contains("camera", ignoreCase = true) && parsed?.actionType == "OPEN_CAMERA") ||
                ((input.contains("সেটিং", ignoreCase = true) || input.contains("setting", ignoreCase = true)) && parsed?.actionType == "OPEN_SETTINGS") ||
                ((input.contains("gallery", ignoreCase = true) || input.contains("গ্যালারি", ignoreCase = true)) && parsed?.actionType == "OPEN_GALLERY")
            if (!isDirectSystemIntent) {
                assertEquals("Expected OPEN_APP action for '$input'", "OPEN_APP", parsed?.actionType)
                assertEquals("Unexpected target for '$input'", expectedTarget, parsed?.targetValue)
            }
        }

        val navAndSearchCases = listOf(
            "পিছনে যাও" to ("GO_BACK" to ""),
            "go back" to ("GO_BACK" to ""),
            "হোমে যাও" to ("GO_HOME" to ""),
            "home screen" to ("GO_HOME" to ""),
            "অ্যাপ সুইচ করো" to ("SWITCH_APP" to ""),
            "recent apps" to ("SWITCH_APP" to ""),
            "অ্যাপ বন্ধ করো" to ("CLOSE_APP" to "অ্যাপ বন্ধ করো"),
            "close app" to ("CLOSE_APP" to "close app"),
            "ইউটিউবে সার্চ করো বাংলা গান" to ("WEB_SEARCH" to "youtube:বাংলা গান"),
            "youtube এ বাংলা গান সার্চ করো" to ("WEB_SEARCH" to "youtube:বাংলা গান"),
            "google cricket score" to ("WEB_SEARCH" to "cricket score"),
            "search weather dhaka" to ("WEB_SEARCH" to "weather dhaka"),
        )
        for ((input, expected) in navAndSearchCases) {
            val parsed = OfflineCommandParser.parse(input)
            assertNotNull("Expected match for '$input'", parsed)
            assertEquals("Wrong action for '$input'", expected.first, parsed?.actionType)
            assertEquals("Wrong target for '$input'", expected.second, parsed?.targetValue)
        }

        // General conversation must NOT falsely trigger OPEN_APP
        val nonAppInputs = listOf("হ্যালো কেমন আছো", "ধন্যবাদ", "তুমি কে?", "hello", "help")
        for (phrase in nonAppInputs) {
            val parsed = OfflineCommandParser.parse(phrase)
            assertTrue("Non-app phrase '$phrase' should not parse as OPEN_APP", parsed?.actionType != "OPEN_APP")
        }
    }

    @Test
    fun `dynamic app resolver matches Bangla aliases typos casing and arbitrary third-party apps`() {
        val sampleInstalled = listOf(
            "YouTube" to "com.google.android.youtube",
            "Google Chrome" to "com.android.chrome",
            "WhatsApp" to "com.whatsapp",
            "Camera" to "com.android.camera2",
            "Gallery" to "com.google.android.apps.photos",
            "Settings" to "com.android.settings",
            "Phone" to "com.google.android.dialer",
            "Messages" to "com.google.android.apps.messaging",
            "Contacts" to "com.google.android.contacts",
            "Spotify" to "com.spotify.music",
            "Maps" to "com.google.android.apps.maps",
            "bKash" to "com.bKash.customerapp",
            "Nagad" to "com.konasl.nagad",
            "Daraz Online Shopping" to "com.daraz.android",
            "Pathao" to "com.pathao.user",
            "MyCustomBank" to "com.example.mycustombank",
        ).map { (label, pkg) ->
            com.example.core.InstalledAppEntry(
                label = label,
                packageName = pkg,
                normalizedLabel = com.example.core.AppLauncherResolver.normalizeText(label),
                normalizedPackage = com.example.core.AppLauncherResolver.normalizeText(pkg.substringAfterLast('.')),
            )
        }

        val queryToPkg = listOf(
            "YouTube" to "com.google.android.youtube",
            "ইউটিউবে" to "com.google.android.youtube",
            "ইউটিউব" to "com.google.android.youtube",
            "  yOu TuBe " to "com.google.android.youtube",
            "utube" to "com.google.android.youtube",
            "yotube" to "com.google.android.youtube",
            "ক্রোম" to "com.android.chrome",
            "ব্রাউজার" to "com.android.chrome",
            "হোয়াটসঅ্যাপে" to "com.whatsapp",
            "whatsap" to "com.whatsapp",
            "ক্যামেরা" to "com.android.camera2",
            "camra" to "com.android.camera2",
            "গ্যালারি" to "com.google.android.apps.photos",
            "সেটিংসে" to "com.android.settings",
            "মেসেজ" to "com.google.android.apps.messaging",
            "কন্টাক্টস" to "com.google.android.contacts",
            "স্পটিফাই" to "com.spotify.music",
            "ম্যাপস" to "com.google.android.apps.maps",
            "বিকাশ" to "com.bKash.customerapp",
            "bkash" to "com.bKash.customerapp",
            "নগদ" to "com.konasl.nagad",
            "দারাজ" to "com.daraz.android",
            "পাঠাও" to "com.pathao.user",
            "MyCustomBank" to "com.example.mycustombank",
            "mycustombnk" to "com.example.mycustombank",
        )
        for ((query, expectedPkg) in queryToPkg) {
            val match = com.example.core.AppLauncherResolver.findBestMatch(query, sampleInstalled)
            assertNotNull("Expected match for '$query'", match)
            assertEquals("Wrong package for '$query'", expectedPkg, match?.app?.packageName)
        }

        // Completely unknown app must return null (no hallucinated launch)
        val missing = com.example.core.AppLauncherResolver.findBestMatch("FakeNonExistentAppZZZ", sampleInstalled)
        assertEquals(null, missing)
    }

    @Test
    fun `opening financial app stays LOW risk while transfer with amount stays HIGH risk`() {
        assertEquals(RiskLevel.LOW, RiskEvaluator.classifyRisk("OPEN_APP", "bKash খোলো", RiskLevel.LOW))
        assertEquals(RiskLevel.LOW, RiskEvaluator.classifyRisk("OPEN_APP", "বিকাশে যাও", RiskLevel.LOW))
        assertEquals(RiskLevel.LOW, RiskEvaluator.classifyRisk("OPEN_APP", "Open Nagad", RiskLevel.LOW))

        assertEquals(RiskLevel.HIGH, RiskEvaluator.classifyRisk("OPEN_APP", "bKash 500 send money", RiskLevel.LOW))
        assertEquals(RiskLevel.HIGH, RiskEvaluator.classifyRisk("MONEY_TRANSFER", "বিকাশে ৫০০ টাকা পাঠাও", RiskLevel.LOW))
    }

    @Test
    fun `female voice persona selector excludes male voices and stays consistent`() {
        val candidates = listOf(
            com.example.core.VoiceCandidateSpec("bn-bd-x-ban-local", "bn-BD", 400, isNetwork = false),
            com.example.core.VoiceCandidateSpec("bn-in-x-bnm-local", "bn-IN", 400, isNetwork = false),
            com.example.core.VoiceCandidateSpec("bn-bd-x-bdf-network", "bn-BD", 500, isNetwork = true),
            com.example.core.VoiceCandidateSpec("en-us-x-iom-network", "en-US", 500, isNetwork = true),
            com.example.core.VoiceCandidateSpec("en-us-x-sfg-network", "en-US", 500, isNetwork = true),
        )
        val bnFirst = com.example.core.VoicePersonaSelector.selectBestFemaleVoice(candidates, preferBangla = true)
        val bnSecond = com.example.core.VoicePersonaSelector.selectBestFemaleVoice(candidates, preferBangla = true)
        assertNotNull(bnFirst)
        assertEquals("bn-bd-x-bdf-network", bnFirst!!.first.name)
        assertTrue("Selected Bangla voice must be female", bnFirst.second)
        assertEquals("Persona selection must be deterministic across calls", bnFirst.first.name, bnSecond?.first?.name)

        val enChoice = com.example.core.VoicePersonaSelector.selectBestFemaleVoice(candidates, preferBangla = false)
        assertNotNull(enChoice)
        assertEquals("en-us-x-sfg-network", enChoice!!.first.name)
        assertTrue("Selected English voice must be female", enChoice.second)

        // Strict female-only persona policy: when only male voice exists, selector must refuse it (return null)
        val maleOnly = listOf(
            com.example.core.VoiceCandidateSpec("bn-bd-x-ban-local", "bn-BD", 400, isNetwork = false)
        )
        val fallback = com.example.core.VoicePersonaSelector.selectBestFemaleVoice(maleOnly, preferBangla = true)
        org.junit.Assert.assertNull("Must NEVER select a confirmed male voice", fallback)
    }

    @Test
    fun `specific settings media controls and STT multi-hypothesis selection work accurately`() {
        val cases = listOf(
            "wifi settings open koro" to ("OPEN_SETTINGS" to "WIFI"),
            "ব্লুটুথ সেটিংস খোলো" to ("OPEN_SETTINGS" to "BLUETOOTH"),
            "sound settings" to ("OPEN_SETTINGS" to "SOUND"),
            "লোকেশন সেটিংস" to ("OPEN_SETTINGS" to "LOCATION"),
            "volume up" to ("MEDIA_CONTROL" to "VOLUME_UP"),
            "ভলিউম বাড়াও" to ("MEDIA_CONTROL" to "VOLUME_UP"),
            "pause music" to ("MEDIA_CONTROL" to "PAUSE"),
            "গান থামাও" to ("MEDIA_CONTROL" to "PAUSE"),
            "next song" to ("MEDIA_CONTROL" to "NEXT"),
            "পরের গান" to ("MEDIA_CONTROL" to "NEXT"),
        )
        for ((cmd, expected) in cases) {
            val parsed = OfflineCommandParser.parse(cmd)
            assertNotNull("Expected match for '$cmd'", parsed)
            assertEquals("Wrong action for '$cmd'", expected.first, parsed?.actionType)
            assertEquals("Wrong target for '$cmd'", expected.second, parsed?.targetValue)
        }

        // STT multi-hypothesis selection picks exact installed app over noisy top candidate
        val apps = listOf(
            com.example.core.InstalledAppEntry("YouTube", "com.google.android.youtube", "youtube", "youtube"),
            com.example.core.InstalledAppEntry("WhatsApp", "com.whatsapp", "whatsapp", "whatsapp"),
            com.example.core.InstalledAppEntry("ZedShop", "com.zed.shop", "zedshop", "shop"),
        )
        val picked = com.example.core.AppLauncherResolver.selectBestCommandHypothesis(
            listOf("ইয়ও টুব যাও", "YouTube যাও", "উটিউব"),
            apps
        )
        assertEquals("YouTube যাও", picked)

        val pickedCustom = com.example.core.AppLauncherResolver.selectBestCommandHypothesis(
            listOf("জেট শপ", "ZedShop"),
            apps
        )
        assertEquals("ZedShop", pickedCustom)
    }

    @Test
    fun `a to z universal parser covers navigation screenshot brightness media camera files utility and drafts`() {
        val cases = listOf(
            "নোটিফিকেশন দেখাও" to ("OPEN_NOTIFICATIONS" to ""),
            "quick settings" to ("OPEN_QUICK_SETTINGS" to ""),
            "স্ক্রিন লক করো" to ("LOCK_SCREEN" to ""),
            "wake screen" to ("SCREEN_WAKE" to ""),
            "স্ক্রিনশট নাও" to ("TAKE_SCREENSHOT" to "SAVE"),
            "brightness বাড়াও" to ("SCREEN_CONTROL" to "BRIGHTNESS_UP"),
            "ব্রাইটনেস ৫০% করো" to ("SCREEN_CONTROL" to "BRIGHTNESS_SET:50"),
            "airplane mode" to ("OPEN_SETTINGS" to "AIRPLANE"),
            "mobile network settings" to ("OPEN_SETTINGS" to "MOBILE_NETWORK"),
            "battery settings" to ("OPEN_SETTINGS" to "BATTERY"),
            "accessibility settings" to ("OPEN_SETTINGS" to "ACCESSIBILITY"),
            "tts settings" to ("OPEN_SETTINGS" to "TTS"),
            "language settings" to ("OPEN_SETTINGS" to "LANGUAGE"),
            "keyboard settings" to ("OPEN_SETTINGS" to "KEYBOARD"),
            "date time settings" to ("OPEN_SETTINGS" to "DATE_TIME"),
            "ভলিউম ৭০% করো" to ("MEDIA_CONTROL" to "VOLUME_SET:70"),
            "unmute" to ("MEDIA_CONTROL" to "UNMUTE"),
            "fast forward" to ("MEDIA_CONTROL" to "FAST_FORWARD"),
            "rewind" to ("MEDIA_CONTROL" to "REWIND"),
            "stop music" to ("MEDIA_CONTROL" to "STOP"),
            "resume music" to ("MEDIA_CONTROL" to "RESUME"),
            "front camera" to ("OPEN_CAMERA" to "FRONT"),
            "ভিডিও ক্যামেরা মোড" to ("OPEN_CAMERA" to "VIDEO"),
            "rear camera" to ("OPEN_CAMERA" to "REAR"),
            "স্ক্রিনশট খোলো" to ("OPEN_GALLERY" to "SCREENSHOTS"),
            "recent photos" to ("OPEN_GALLERY" to "RECENT"),
            "PDF খোলো" to ("OPEN_FILES" to "PDF"),
            "Word document" to ("OPEN_FILES" to "WORD"),
            "excel ফাইল" to ("OPEN_FILES" to "EXCEL"),
            "file manager খোলো" to ("OPEN_FILES" to "ALL"),
            "recent calls" to ("CALL_LOG" to ""),
            "answer call" to ("CALL_RESTRICTED_INFO" to "answer call"),
            "ডায়ালার খোলো" to ("CALL" to ""),
            "৫ মিনিটের টাইমার দাও" to ("TIMER" to "300"),
            "stopwatch খোলো" to ("STOPWATCH" to ""),
            "ক্যালেন্ডার খোলো" to ("OPEN_CALENDAR" to ""),
            "ইমেইল খোলো" to ("OPEN_EMAIL" to ""),
            "এই মেসেজের একটা রিপ্লাই দাও" to ("SMART_REPLY" to "SMS"),
            "এই ইমেইলের রিপ্লাই লিখে দাও" to ("EMAIL" to ""),
            "ছবি ডিলিট করো" to ("DELETE_DATA" to "ছবি ডিলিট করো"),
            "YouTube-এ বাংলা গান খুঁজো" to ("WEB_SEARCH" to "youtube:বাংলা গান"),
            "Google-এ এই বিষয়টা Search করো" to ("WEB_SEARCH" to "Search করো"),
            "ম্যাপে ধানমন্ডি খুঁজো" to ("MAPS" to "ধানমন্ডি"),
        )
        for ((cmd, expected) in cases) {
            val parsed = OfflineCommandParser.parse(cmd)
            assertNotNull("Expected match for '$cmd'", parsed)
            assertEquals("Wrong action for '$cmd'", expected.first, parsed?.actionType)
            if (expected.second.isNotEmpty() && expected.first != "WEB_SEARCH") {
                assertEquals("Wrong target for '$cmd'", expected.second, parsed?.targetValue)
            }
        }
        val ytClean = OfflineCommandParser.parse("YouTube-এ বাংলা গান খুঁজো")
        assertEquals("youtube:বাংলা গান", ytClean?.targetValue)
        val weatherClean = OfflineCommandParser.parse("ঢাকার আবহাওয়া খুঁজো")
        assertEquals("WEB_SEARCH", weatherClean?.actionType)
        assertEquals("ঢাকার আবহাওয়া", weatherClean?.targetValue)
    }

    @Test
    fun `utility engine evaluates safe bangla math unit conversions and timers accurately`() {
        val math = com.example.core.UtilityCommandEngine.tryEvaluateMath("২৫০ গুণ ৪ হিসাব করো")
        assertNotNull(math)
        assertEquals("1000", math?.formattedResult)

        val mathOrder = com.example.core.UtilityCommandEngine.tryEvaluateMath("(10 + 5) * 2")
        assertEquals("30", mathOrder?.formattedResult)

        // Divide by zero safely rejected without throwing
        assertEquals(null, com.example.core.UtilityCommandEngine.tryEvaluateMath("10 / 0"))
        // Malicious non-math string rejected
        assertEquals(null, com.example.core.UtilityCommandEngine.tryEvaluateMath("rm -rf /"))

        val parsedMath = OfflineCommandParser.parse("২৫০ গুণ ৪ হিসাব করো")
        assertEquals("CALCULATE", parsedMath?.actionType)
        assertEquals("1000", parsedMath?.targetValue)

        val kmToM = com.example.core.UtilityCommandEngine.tryConvertUnit("5 km to m")
        assertNotNull(kmToM)
        assertEquals(5000.0, kmToM!!.value, 0.001)

        val cToF = com.example.core.UtilityCommandEngine.tryConvertUnit("100 c to f")
        assertEquals(212.0, cToF!!.value, 0.001)

        val timer = com.example.core.UtilityCommandEngine.tryExtractTimerSeconds("1 ঘন্টা 2 মিনিট 30 সেকেন্ড")
        assertEquals(3750, timer?.first)
    }

    @Test
    fun `context aware follow up and external send confirmation gates enforce safety`() {
        val ytCtx = com.example.core.VoiceContextSnapshot(lastOpenedApp = "YouTube", lastActionType = "OPEN_APP")
        val followUp = OfflineCommandParser.parse("এখানে গান খুঁজো", ytCtx)
        assertEquals("WEB_SEARCH", followUp?.actionType)
        assertEquals("youtube:গান", followUp?.targetValue)

        val mapsCtx = com.example.core.VoiceContextSnapshot(lastOpenedApp = "Maps", lastActionType = "MAPS")
        val mapFollowUp = OfflineCommandParser.parse("এখানে ধানমন্ডি খুঁজো", mapsCtx)
        assertEquals("MAPS", mapFollowUp?.actionType)
        assertEquals("ধানমন্ডি", mapFollowUp?.targetValue)

        // Even in AUTO mode, SMS / EMAIL / SMART_REPLY / LOCK_SCREEN must require confirmation
        listOf("SMS", "EMAIL", "SMART_REPLY", "LOCK_SCREEN").forEach { action ->
            val gate = RiskEvaluator.evaluate(AssistantMode.AUTO, action, RiskLevel.MEDIUM, hasPinConfigured = false)
            assertFalse("$action must NEVER auto-execute without confirmation", gate.autoExecute)
            assertTrue("$action must require confirmation", gate.needsConfirmation)
        }

        // OTP / password / delete MUST classify HIGH
        assertEquals(RiskLevel.HIGH, RiskEvaluator.classifyRisk("SMS", "আমার OTP কোড পাঠাও", RiskLevel.LOW))
        assertEquals(RiskLevel.HIGH, RiskEvaluator.classifyRisk("OPEN_GALLERY", "ছবি ডিলিট করো", RiskLevel.LOW))
        assertEquals(RiskLevel.HIGH, RiskEvaluator.classifyRisk("CHAT_REPLY", "password reset", RiskLevel.LOW))
    }

    @Test
    fun `adversarial noise compound commands date time calculator media search share and tts chunking`() {
        // 1. Noise / gibberish / filler must NEVER match a command or random app
        val noise = listOf("", "   ", "...", "???", "uh", "um", "hmm", "আ", "এ", "x", "!")
        for (n in noise) {
            assertEquals("Noise '$n' must return null", null, OfflineCommandParser.parse(n))
        }

        // 2. Date / Time / Calculator / Media Search / Share confirmation
        assertEquals("DATE_TIME_INFO", OfflineCommandParser.parse("এখন কয়টা বাজে")?.actionType)
        assertEquals("DATE_TIME_INFO", OfflineCommandParser.parse("আজ কত তারিখ")?.actionType)
        assertEquals("DATE_TIME_INFO", OfflineCommandParser.parse("what time is it")?.actionType)
        assertEquals("OPEN_CALCULATOR", OfflineCommandParser.parse("ক্যালকুলেটর খোলো")?.actionType)
        assertEquals("OPEN_CALCULATOR", OfflineCommandParser.parse("open calculator")?.actionType)
        assertEquals("MEDIA_SEARCH", OfflineCommandParser.parse("music search lofi")?.actionType)
        assertEquals("MEDIA_SEARCH", OfflineCommandParser.parse("গান খুঁজো বাংলা")?.actionType)
        assertEquals("SHARE_MEDIA", OfflineCommandParser.parse("ছবি শেয়ার করো")?.actionType)
        assertEquals("SHARE_MEDIA", OfflineCommandParser.parse("share file")?.actionType)

        // SHARE_MEDIA must ALWAYS require confirmation even in AUTO mode
        val shareGate = RiskEvaluator.evaluate(AssistantMode.AUTO, "SHARE_MEDIA", RiskLevel.MEDIUM, hasPinConfigured = false)
        assertFalse(shareGate.autoExecute)
        assertTrue(shareGate.needsConfirmation)

        // 3. Compound multi-command splitting (only when all parts are valid commands)
        val split1 = OfflineCommandParser.splitCompoundCommands("YouTube খোলো এবং ভলিউম বাড়াও")
        assertEquals(listOf("YouTube খোলো", "ভলিউম বাড়াও"), split1)
        val split2 = OfflineCommandParser.splitCompoundCommands("open camera and mute")
        assertEquals(listOf("open camera", "mute"), split2)
        // Must NOT falsely split natural sentences containing 'এবং'
        val noSplit = OfflineCommandParser.splitCompoundCommands("রফিককে মেসেজ লিখো যে আমি এবং করিম আসছি")
        assertEquals(1, noSplit.size)

        // 4. TTS chunker splits long Bangla/English paragraphs cleanly on sentence boundaries
        val longText = List(12) { "এটি একটি দীর্ঘ বাংলা বাক্য যা কখনোই মাঝপথে কেটে যাওয়া উচিত নয়।" }.joinToString(" ")
        val chunks = com.example.core.TtsTextChunker.chunk(longText, maxChunkChars = 220)
        assertTrue("Expected multiple TTS chunks", chunks.size >= 3)
        assertTrue("Every chunk should fit maxChars", chunks.all { it.length <= 220 })
        assertTrue("Every chunk should end cleanly at sentence boundary", chunks.all { it.endsWith("।") })
    }

    @Test
    fun `exact user compound examples split and parse every step accurately`() {
        // Example 1: YouTube খোলো এবং ভলিউম ৫০ শতাংশ করো
        val c1 = OfflineCommandParser.splitCompoundCommands("YouTube খোলো এবং ভলিউম ৫০ শতাংশ করো")
        assertEquals(listOf("YouTube খোলো", "ভলিউম ৫০ শতাংশ করো"), c1)
        val c1p1 = OfflineCommandParser.parse(c1[0])
        val c1p2 = OfflineCommandParser.parse(c1[1])
        assertEquals("OPEN_APP", c1p1?.actionType)
        assertEquals("YouTube", c1p1?.targetValue)
        assertEquals("MEDIA_CONTROL", c1p2?.actionType)
        assertEquals("VOLUME_SET:50", c1p2?.targetValue)

        // Example 2: Camera খোলো তারপর ছবি তোলার জন্য প্রস্তুত করো
        val c2 = OfflineCommandParser.splitCompoundCommands("Camera খোলো তারপর ছবি তোলার জন্য প্রস্তুত করো")
        assertEquals(listOf("Camera খোলো", "ছবি তোলার জন্য প্রস্তুত করো"), c2)
        val c2p1 = OfflineCommandParser.parse(c2[0])
        val c2p2 = OfflineCommandParser.parse(c2[1])
        assertEquals("OPEN_CAMERA", c2p1?.actionType)
        assertEquals("OPEN_CAMERA", c2p2?.actionType)
        assertEquals("PHOTO", c2p2?.targetValue)

        // Example 3: Gallery খোলো এবং শেষ ছবিটা শেয়ার করো
        val c3 = OfflineCommandParser.splitCompoundCommands("Gallery খোলো এবং শেষ ছবিটা শেয়ার করো")
        assertEquals(listOf("Gallery খোলো", "শেষ ছবিটা শেয়ার করো"), c3)
        val c3p1 = OfflineCommandParser.parse(c3[0])
        val c3p2 = OfflineCommandParser.parse(c3[1])
        assertEquals("OPEN_GALLERY", c3p1?.actionType)
        assertEquals("SHARE_MEDIA", c3p2?.actionType)
        assertEquals("PHOTO", c3p2?.targetValue)

        // Regression: "স্ক্রিনশট শেয়ার" must remain TAKE_SCREENSHOT (not SHARE_MEDIA)
        assertEquals("TAKE_SCREENSHOT", OfflineCommandParser.parse("স্ক্রিনশট শেয়ার করো")?.actionType)
        // Regression: "শেষ ছবিটা দেখাও" must NOT falsely trigger SHARE_MEDIA
        assertNotEquals("SHARE_MEDIA", OfflineCommandParser.parse("শেষ ছবিটা দেখাও")?.actionType)
    }

    @Test
    fun `privacy redactor continuous voice policy and master order Bangla Banglish commands work accurately`() {
        // 1. PrivacyRedactor strips OTP / PIN / Password / Card numbers before storage
        assertEquals("My OTP [REDACTED] please", com.example.core.PrivacyRedactor.redact("My OTP 482910 please"))
        assertEquals("আমার পিন [REDACTED]", com.example.core.PrivacyRedactor.redact("আমার পিন ৪৮২৯"))
        assertEquals("password [REDACTED]", com.example.core.PrivacyRedactor.redact("password MySecret!99"))
        assertEquals("Card [NUMBER REDACTED]", com.example.core.PrivacyRedactor.redact("Card 4532 1234 5678 9012"))
        assertEquals("আজ কয়টা বাজে?", com.example.core.PrivacyRedactor.redact("আজ কয়টা বাজে?"))

        // 2. ContinuousVoicePolicy enforces foreground-only & no mic reopening behind external apps/dialogs
        assertTrue(
            com.example.core.ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(
                enabledByUser = true,
                isAppInForeground = true,
                hasMicPermission = true,
                hasPendingDialog = false,
                isAlreadyListening = false,
                lastActionType = "DATE_TIME_INFO",
            )
        )
        assertFalse(
            com.example.core.ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(
                enabledByUser = true,
                isAppInForeground = false,
                hasMicPermission = true,
                hasPendingDialog = false,
                isAlreadyListening = false,
                lastActionType = "CALCULATE",
            )
        )
        assertFalse(
            com.example.core.ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(
                enabledByUser = true,
                isAppInForeground = true,
                hasMicPermission = true,
                hasPendingDialog = false,
                isAlreadyListening = false,
                lastActionType = "OPEN_APP",
            )
        )
        assertFalse(
            com.example.core.ContinuousVoicePolicy.shouldAutoRelistenAfterSpeech(
                enabledByUser = true,
                isAppInForeground = true,
                hasMicPermission = true,
                hasPendingDialog = true,
                isAlreadyListening = false,
                lastActionType = "CALCULATE",
            )
        )

        // 3. Natural Master Order Section 4 & 5 Bangla / Banglish commands
        val masterCases = listOf(
            "Hey Shuvo, alarm ready কর।" to "ALARM",
            "৩০ মিনিটের timer দাও।" to "TIMER",
            "Call দিয়ে এই কথাটা বল।" to "CALL",
            "Messenger-এ অমুককে এই message তৈরি কর।" to "SMS",
            "WhatsApp-এ অমুককে text তৈরি কর।" to "SMS",
            "এই document-এর উত্তর তৈরি কর।" to "DRAFT_MESSAGE",
            "এই কথাটা সুন্দর করে লিখে দাও।" to "DRAFT_MESSAGE",
            "এই লেখাটা English-এ translate কর।" to "TRANSLATE",
        )
        for ((cmd, expected) in masterCases) {
            val parsed = OfflineCommandParser.parse(cmd)
            assertNotNull("Expected match for '$cmd'", parsed)
            assertEquals("Wrong action for '$cmd'", expected, parsed?.actionType)
        }
        val callLive = OfflineCommandParser.parse("Call দিয়ে এই কথাটা বল।")
        assertTrue(callLive?.summaryBn?.contains("অনুমোদিত নয়") == true)

        // 4. Master Order Section 5 compound commands
        assertEquals(
            listOf("একটা screenshot নাও", "Gallery খোলো"),
            OfflineCommandParser.splitCompoundCommands("একটা screenshot নাও এবং Gallery খোলো।"),
        )
        val shotPlusGallery = OfflineCommandParser.splitCompoundCommands("একটা screenshot নাও এবং Gallery খোলো।")
        assertEquals("TAKE_SCREENSHOT", OfflineCommandParser.parse(shotPlusGallery[0])?.actionType)
        assertEquals("OPEN_GALLERY", OfflineCommandParser.parse(shotPlusGallery[1])?.actionType)

        val ytVol = OfflineCommandParser.splitCompoundCommands("YouTube খোলো এবং volume ৫০% কর।")
        assertEquals("OPEN_APP", OfflineCommandParser.parse(ytVol[0])?.actionType)
        assertEquals("MEDIA_CONTROL", OfflineCommandParser.parse(ytVol[1])?.actionType)
        assertEquals("VOLUME_SET:50", OfflineCommandParser.parse(ytVol[1])?.targetValue)

        val camReady = OfflineCommandParser.splitCompoundCommands("Camera খোলো তারপর ছবি তোলার জন্য প্রস্তুত কর।")
        assertEquals("OPEN_CAMERA", OfflineCommandParser.parse(camReady[0])?.actionType)
        assertEquals("OPEN_CAMERA", OfflineCommandParser.parse(camReady[1])?.actionType)
    }
}
