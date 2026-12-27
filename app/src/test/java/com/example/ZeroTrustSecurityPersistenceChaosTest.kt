package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.AssistantMode
import com.example.core.LocalBackupManager
import com.example.core.PinHasher
import com.example.core.PrivacyRedactor
import com.example.core.ReceiptSmsParser
import com.example.core.RiskEvaluator
import com.example.core.RiskLevel
import com.example.core.ScamHeuristicEngine
import com.example.data.CommandLog
import com.example.data.CustomAppAlias
import com.example.data.EmergencyCard
import com.example.data.ExpenseEntry
import com.example.data.LocalShuvoStore
import com.example.data.SecurityAlert
import com.example.data.ShortcutRoutine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Zero-Trust Security, Privacy, Redaction, Backup/Restore Corruption,
 * Receipt/Scam Hardening, and Persistence Stress Suite.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ZeroTrustSecurityPersistenceChaosTest {

    private lateinit var context: Context
    private lateinit var store: LocalShuvoStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = LocalShuvoStore(context)
        store.clearAllLocalData()
    }

    @Test
    fun riskEvaluator_exhaustiveActionModeRiskPinMatrix() {
        val actions = listOf(
            "DELETE_DATA", "BULK_DELETE", "MONEY_TRANSFER", "SEND_MONEY", "PAYMENT", "SOS",
            "LOCK_SCREEN", "SMS", "EMAIL", "SMART_REPLY", "DRAFT_MESSAGE", "DRAFT_SOCIAL",
            "SHARE_MEDIA", "CALL", "EXPENSE", "REMINDER", "ALARM", "CALENDAR_EVENT",
            "MAPS", "FOCUS_MODE", "BATTERY_SAVER", "PLAY_STORE_UPDATE", "SHORTCUT", "UNDO",
            "OPEN_APP", "MEDIA_CONTROL", "DATE_TIME_INFO", "GO_HOME", "GO_BACK", "OPEN_CAMERA",
            "UNKNOWN",
        )
        val readOnlySet = setOf("OPEN_APP", "MEDIA_CONTROL", "DATE_TIME_INFO", "GO_HOME", "GO_BACK", "OPEN_CAMERA")
        val alwaysPinSet = setOf("MONEY_TRANSFER", "SEND_MONEY", "PAYMENT")
        var combos = 0
        for (action in actions) {
            for (mode in AssistantMode.entries) {
                for (risk in RiskLevel.entries) {
                    for (hasPin in listOf(false, true)) {
                        val safeRisk = RiskEvaluator.classifyRisk(action, "test", risk)
                        val gate = RiskEvaluator.evaluate(mode, action, safeRisk, hasPin)
                        if (action in setOf("DELETE_DATA", "BULK_DELETE", "MONEY_TRANSFER", "SEND_MONEY", "PAYMENT", "SOS")) {
                            assertEquals(RiskLevel.HIGH, safeRisk)
                            assertFalse("HIGH risk action $action must NEVER auto-execute", gate.autoExecute)
                            assertEquals(hasPin || action in alwaysPinSet, gate.needsPin)
                        }
                        if (mode == AssistantMode.MANUAL && action !in readOnlySet) {
                            assertFalse("MANUAL mode must require confirm for $action", gate.autoExecute)
                        }
                        combos++
                    }
                }
            }
        }
        assertTrue("Expected >= 300 risk combos, got $combos", combos >= 300)
    }

    @Test
    fun pinHasher_uniquenessAndCorruptedSaltRejection() {
        assertFalse(PinHasher.isValidPinFormat("123"))
        assertFalse(PinHasher.isValidPinFormat("123456789"))
        assertFalse(PinHasher.isValidPinFormat("12ab"))
        assertTrue(PinHasher.isValidPinFormat("1234"))
        assertTrue(PinHasher.isValidPinFormat("98765432"))

        val s1 = PinHasher.generateSaltHex()
        val s2 = PinHasher.generateSaltHex()
        assertNotEquals(s1, s2)
        val h1 = PinHasher.hashPin("2468", s1)
        val h2 = PinHasher.hashPin("2468", s2)
        assertNotEquals(h1, h2)
        assertTrue(PinHasher.verifyPin("2468", s1, h1))
        assertFalse(PinHasher.verifyPin("2469", s1, h1))
        assertFalse(PinHasher.verifyPin("2468", "", h1))
        assertFalse(PinHasher.verifyPin("2468", s1, ""))
        assertFalse(PinHasher.verifyPin("", s1, h1))
    }

    @Test
    fun privacyRedactor_scrubsSecretsAndPreservesBangladeshPhoneNumbers() {
        val secretSamples = listOf(
            "My OTP is 482910" to "482910",
            "আমার ওটিপি ৭৩৫১৯২" to "৭৩৫১৯২",
            "PIN: 9944" to "9944",
            "password=SuperSecretPass123" to "SuperSecretPass123",
            "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.abc.def" to "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9",
            "CVV 742" to "742",
        )
        secretSamples.forEach { (raw, secret) ->
            val clean = PrivacyRedactor.redact(raw)
            assertFalse("Secret leaked in '$clean' from '$raw'", clean.contains(secret))
        }
        // Bangladesh phone numbers must remain intact
        val bdPhone = "Call +8801712345678 tomorrow"
        assertTrue(PrivacyRedactor.redact(bdPhone).contains("+8801712345678"))
    }

    @Test
    fun scamHeuristicEngine_isSafeWebUrlStrictHostCheck() {
        val unsafeUrls = listOf(
            "", "   ", "https://", "http://", "https:// ", "https://no-dot",
            "https://bad host.com", "javascript:alert(1)", "file:///etc/passwd",
            "ftp://example.com", "content://sms", "tel:01711111111", "www.google.com",
        )
        unsafeUrls.forEach { url ->
            assertFalse("Unsafe URL accepted: '$url'", ScamHeuristicEngine.isSafeWebUrl(url))
        }
        assertTrue(ScamHeuristicEngine.isSafeWebUrl("https://example.com"))
        assertTrue(ScamHeuristicEngine.isSafeWebUrl("http://sub.example.org/path?a=1"))

        val phishing = ScamHeuristicEngine.analyze("জরুরি! আপনার বিকাশ অ্যাকাউন্ট বন্ধ হবে, http://bit.ly/fake.xyz তে এখনই ওটিপি দিন")
        assertEquals("HIGH", phishing.severity)
        assertTrue(phishing.suspiciousUrlsFound.isNotEmpty())
        val benign = ScamHeuristicEngine.analyze("আজকে বিকালে দেখা হবে বন্ধুরা।")
        assertEquals("LOW", benign.severity)
    }

    @Test
    fun receiptSmsParser_rejectsNegativeZeroAndMalformedAndParsesReal() {
        val invalid = listOf(
            "", "hi", "Tk 0.00 paid", "-500 Tk refund", "৳-1200 test",
            "−300 টাকা", "amount: -450 Tk", "no money mentioned at all",
        )
        invalid.forEach { sms ->
            assertNull("Should reject invalid/negative SMS: '$sms'", ReceiptSmsParser.parse(sms))
        }

        val expense = ReceiptSmsParser.parse("Tk 500.00 paid to GP. TrxID 9AB12CD34E via bKash")
        assertNotNull(expense)
        assertEquals(500.0, expense!!.amount, 0.01)
        assertEquals("EXPENSE", expense.entryType)
        assertEquals("bKash", expense.provider)
        assertEquals("9AB12CD34E", expense.trxId)

        val bnIncome = ReceiptSmsParser.parse("নগদ ক্যাশ ইন পেয়েছেন ৳১২,৫০০.৫০ TrxID NAG123456")
        assertNotNull(bnIncome)
        assertEquals(12500.5, bnIncome!!.amount, 0.01)
        assertEquals("INCOME", bnIncome.entryType)
        assertEquals("Nagad", bnIncome.provider)
    }

    @Test
    fun localShuvoStore_validatesEnumsRedactsNestedBackupArraysAndExcludesEmergencyCard() {
        // Invalid enum values on updateProfileFields must not corrupt stored profile
        store.updateProfileFields(
            mapOf(
                "assistantMode" to "HACKED_MODE",
                "languageMode" to "KLINGON",
                "replyTone" to "EVIL",
                "responseLength" to "INFINITE",
                "speechRate" to Double.NaN,
                "monthlyBudgetLimit" to -999.0,
            )
        )
        val pAfterBad = store.getProfileSnapshot()
        assertEquals("AUTO", pAfterBad.assistantMode)
        assertEquals("BN_EN", pAfterBad.languageMode)
        assertEquals("FRIENDLY", pAfterBad.replyTone)
        assertEquals("MEDIUM", pAfterBad.responseLength)
        assertTrue(pAfterBad.speechRate in 0.65..1.5)
        assertTrue(pAfterBad.monthlyBudgetLimit >= 0.0)

        // Save EmergencyCard — MUST stay excluded from exportFullJson()
        store.saveEmergencyCard(EmergencyCard(fullName = "Private Name", bloodGroup = "O+", allergies = "Penicillin", emergencyContactPhone = "+8801711223344"))
        store.addExpense(ExpenseEntry(title = "Lunch", amount = 250.0, category = "Food", entryType = "EXPENSE"))
        val exported = store.exportFullJson()
        assertFalse("EmergencyCard MUST NOT appear in backup export", exported.contains("Private Name"))
        assertFalse("EmergencyCard bloodGroup MUST NOT appear in backup export", exported.contains("Penicillin"))

        // Tamper JSON backup with secrets in shortcut actions, log steps, aliases & invalid enums
        val tampered = JSONObject(exported).apply {
            getJSONObject("profile").apply {
                put("assistantMode", "BAD")
                put("languageMode", "ZZ")
                put("replyTone", "BAD")
                put("responseLength", "BAD")
                put("batterySaverThreshold", 999)
                put("voicePinHash", "injected_hash")
                put("voicePinSalt", "injected_salt")
            }
            put("shortcuts", JSONArray().put(JSONObject().apply {
                put("id", "sc_1")
                put("triggerPhrase", "test")
                put("title", "test")
                put("actions", JSONArray().put("Send OTP 123456 now").put("PIN: 9988"))
            }))
            put("command_logs", JSONArray().put(JSONObject().apply {
                put("id", "log_1")
                put("rawCommand", "cmd")
                put("riskLevel", "ULTRA")
                put("steps", JSONArray().put("password=TopSecretValue"))
            }))
            put("expenses", JSONArray().put(JSONObject().apply {
                put("id", "exp_1")
                put("title", "bad")
                put("amount", -500.0)
                put("entryType", "STOLEN")
            }))
            put("security_alerts", JSONArray().put(JSONObject().apply {
                put("id", "al_1")
                put("summary", "test")
                put("severity", "UNKNOWN")
            }))
            put("app_aliases", JSONArray().put(JSONObject().apply {
                put("id", "aa_1")
                put("alias", "OTP 654321 app")
                put("targetLabel", "Bank")
                put("targetPackage", "com.bank")
            }))
        }

        val res = store.importFullJson(tampered.toString())
        assertTrue(res.isSuccess)
        val restoredP = store.getProfileSnapshot()
        assertEquals("AUTO", restoredP.assistantMode)
        assertEquals("BN_EN", restoredP.languageMode)
        assertEquals("FRIENDLY", restoredP.replyTone)
        assertEquals("MEDIUM", restoredP.responseLength)
        assertEquals(60L, restoredP.batterySaverThreshold)
        assertEquals("", restoredP.voicePinHash)
        assertEquals("", restoredP.voicePinSalt)

        val restoredSc = store.observeShortcutsSnapshotOrFirst()
        assertFalse(restoredSc.joinToString(" ").contains("123456"))
        assertFalse(restoredSc.joinToString(" ").contains("9988"))
        assertEquals("LOW", store.getCommandLogsSnapshot().first().riskLevel)
        assertFalse(store.getCommandLogsSnapshot().first().steps.joinToString(" ").contains("TopSecretValue"))
        assertEquals("EXPENSE", store.getExpensesSnapshot().first().entryType)
        assertEquals(0.0, store.getExpensesSnapshot().first().amount, 0.001)
        assertEquals("MEDIUM", store.getSecurityAlertsSnapshot().first().severity)
        assertFalse(store.getAppAliasesSnapshot().first().alias.contains("654321"))
    }

    @Test
    fun backupManager_encryptionRoundtripAndTamperRejection() {
        val plain = store.exportFullJson()
        assertTrue(LocalBackupManager.encryptBackup(plain, "12").isFailure)
        val enc = LocalBackupManager.encryptBackup(plain, "Pass#2026").getOrThrow()
        assertFalse(enc.contains("assistantMode"))
        assertTrue(LocalBackupManager.decryptBackup(enc, "WrongPass").isFailure)
        assertTrue(LocalBackupManager.decryptBackup(enc.dropLast(4) + "AAAA", "Pass#2026").isFailure)
        assertTrue(LocalBackupManager.decryptBackup("not-valid-json", "Pass#2026").isFailure)
        val dec = LocalBackupManager.decryptBackup(enc, "Pass#2026").getOrThrow()
        assertEquals(plain, dec)
    }

    @Test
    fun malformedJsonImport_andOversizedBackupArrays_handledSafely() {
        assertTrue(store.importFullJson("").isFailure)
        assertTrue(store.importFullJson("{broken").isFailure)
        assertTrue(store.importFullJson("[]").isFailure)

        val huge = JSONObject().apply {
            val arr = JSONArray()
            repeat(250) { i ->
                arr.put(JSONObject().apply {
                    put("id", "e$i")
                    put("title", "Item $i")
                    put("amount", i.toDouble())
                    put("entryType", "EXPENSE")
                })
            }
            put("expenses", arr)
        }
        assertTrue(store.importFullJson(huge.toString()).isSuccess)
        assertEquals(120, store.getExpensesSnapshot().size) // capped safely at 120
    }

    @Test
    fun storeStress_500SequentialWrites_cappedAndConsistent() {
        repeat(180) { i ->
            store.addExpense(ExpenseEntry(title = "E$i", amount = 10.0, category = "Food", entryType = "EXPENSE"))
        }
        repeat(120) { i ->
            store.addCommandLog(CommandLog(rawCommand = "cmd $i", actionType = "OPEN_APP", status = "COMPLETED"))
        }
        repeat(100) { i ->
            store.addSecurityAlert(SecurityAlert(alertType = "SCAM_LINK", severity = "MEDIUM", summary = "Alert $i"))
        }
        repeat(100) { i ->
            store.saveAppAlias("alias$i", "com.pkg$i", "Pkg$i")
        }
        assertTrue(store.getExpensesSnapshot().size <= 120)
        assertTrue(store.getCommandLogsSnapshot().size <= 80)
        assertTrue(store.getSecurityAlertsSnapshot().size <= 50)
        assertTrue(store.getAppAliasesSnapshot().size <= 60)
    }

    // Helper extension using public store methods
    private fun LocalShuvoStore.observeShortcutsSnapshotOrFirst(): List<String> =
        JSONObject(exportFullJson()).optJSONArray("shortcuts")?.let { arr ->
            if (arr.length() == 0) emptyList()
            else arr.getJSONObject(0).optJSONArray("actions")?.let { a ->
                (0 until a.length()).map { a.optString(it) }
            }.orEmpty()
        }.orEmpty()

    private fun LocalShuvoStore.getCommandLogsSnapshot(): List<CommandLog> {
        val arr = JSONObject(exportFullJson()).optJSONArray("command_logs") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val steps = o.optJSONArray("steps")?.let { s -> (0 until s.length()).map { s.optString(it) } }.orEmpty()
            CommandLog(id = o.optString("id"), riskLevel = o.optString("riskLevel"), steps = steps)
        }
    }

    private fun LocalShuvoStore.getExpensesSnapshot(): List<ExpenseEntry> {
        val arr = JSONObject(exportFullJson()).optJSONArray("expenses") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ExpenseEntry(id = o.optString("id"), amount = o.optDouble("amount"), entryType = o.optString("entryType"))
        }
    }

    private fun LocalShuvoStore.getSecurityAlertsSnapshot(): List<SecurityAlert> {
        val arr = JSONObject(exportFullJson()).optJSONArray("security_alerts") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SecurityAlert(id = o.optString("id"), severity = o.optString("severity"))
        }
    }
}
