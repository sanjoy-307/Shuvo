package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.core.LocalBackupManager
import com.example.core.PinHasher
import com.example.core.PrivacyRedactor
import com.example.data.AssistantReminder
import com.example.data.CommandLog
import com.example.data.ContactRule
import com.example.data.EmergencyCard
import com.example.data.ExpenseEntry
import com.example.data.LocalShuvoStore
import com.example.data.MemoryFact
import com.example.ai.ShuvoAiEngine
import com.example.data.SecurityAlert
import com.example.data.ShortcutRoutine
import com.example.ui.MainViewModel
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.security.MessageDigest
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdversarialSecurityPrivacyPersistenceTest {

    private lateinit var context: Context

    private fun <T> Flow<T>.snap(): T = runBlocking { first() }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("shuvo_ai_local_store", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun adversarial_privacyRedactor_secretsAndFalsePositiveGuards() {
        var conditions = 0
        val secretSamples = listOf(
            "My OTP 482910" to "482910",
            "otp is 992104" to "992104",
            "OTP: 551234" to "551234",
            "otp-663412" to "663412",
            "pin 4829" to "4829",
            "PIN: 987654" to "987654",
            "mpin 1122" to "1122",
            "password MySecret!99" to "MySecret!99",
            "passcode=Alpha2026" to "Alpha2026",
            "cvv 482" to "482",
            "cvc: 739" to "739",
            "token abcdef123456" to "abcdef123456",
            "secret mykey9988" to "mykey9988",
            "routing 123456789" to "123456789",
            "আমার ওটিপি ৪৮২৯১০" to "৪৮২৯১০",
            "ওটিপি হলো 773311" to "773311",
            "পিন: ১২৩৪" to "১২৩৪",
            "পাসওয়ার্ড Abc@1234" to "Abc@1234",
            "পাসওয়ার্ড Xyz#5678" to "Xyz#5678",
            "সিকিউরিটি কোড 8844" to "8844",
            "টোকেন tok998877" to "tok998877",
            "সিক্রেট sec445566" to "sec445566",
            "482910 is my OTP" to "482910",
            "7734 is my pin" to "7734",
            "১২৩৪৫৬ হলো আমার ওটিপি" to "১২৩৪৫৬",
            "৪৮২৯ আমার পিন" to "৪৮২৯",
            "998 is my cvc" to "998",
            "card 4111 2222 3333 4444" to "4111",
            "Card 4532-1234-5678-9012" to "4532",
            "card no 41112222" to "41112222",
            "কার্ড নম্বর ৪৫৩২ ১২৩৪" to "৪৫৩২",
            "account 1234567890" to "1234567890",
            "acct: 98765432" to "98765432",
            "a/c 1122334455" to "1122334455",
            "অ্যাকাউন্ট নম্বর ১২৩৪৫৬৭৮৯০" to "১২৩৪৫৬৭৮৯০",
            "একাউন্ট 9988776655" to "9988776655",
            "123456789012" to "123456789012",
            "১২৩৪৫৬৭৮৯০১২৩৪৫৬" to "১২৩৪৫৬৭৮৯০১২৩৪৫৬",
            "4532 1234 5678 9012" to "4532",
            "9988-7766-5544-3322" to "9988",
        )
        secretSamples.forEach { (input, leaked) ->
            val out = PrivacyRedactor.redact(input)
            assertFalse("Secret leaked for '$input' -> '$out'", out.contains(leaked))
            assertTrue("containsSensitiveSecret must be true for '$input'", PrivacyRedactor.containsSensitiveSecret(input))
            conditions++
        }

        // Preserve exact existing format for full 16-digit card
        assertEquals("Card [NUMBER REDACTED]", PrivacyRedactor.redact("Card 4532 1234 5678 9012"))
        conditions++

        // False-positive guards: normal Bangla/English text & 11-digit BD mobile numbers MUST remain intact
        val nonSecretSamples = listOf(
            "আজ কয়টা বাজে?",
            "YouTube খোলো",
            "মা কে কল দাও 01712345678",
            "বাজারে চাল ৫ কেজি এবং ডাল ২ কেজি",
            "500 টাকা খরচ হয়েছে",
            "1200 টাকার 20% ছাড় কত",
            "সকাল ৭:৩০ টায় অ্যালার্ম দাও",
            "250 * 4 = 1000",
            "Hello Shuvo, how are you today?",
            "মাসিক বাজেট সীমা 15000",
            "Call +8801712345678",
            "",
            "   ",
        )
        nonSecretSamples.forEach { safe ->
            assertEquals("False positive redaction for '$safe'", safe, PrivacyRedactor.redact(safe))
            assertFalse("False positive flag for '$safe'", PrivacyRedactor.containsSensitiveSecret(safe))
            conditions++
        }
        println("ADV_AUDIT_PRIVACY_REDACTOR=$conditions")
        assertTrue(conditions >= 54)
    }

    @Test
    fun adversarial_pinHasher_pbkdf2AndLegacyCompatibility() {
        var conditions = 0
        val salt = PinHasher.generateSaltHex()
        val hash = PinHasher.hashPin("4829", salt)
        assertTrue("New PIN hash must use pbkdf2$ versioned prefix", hash.startsWith("pbkdf2$"))
        assertTrue(PinHasher.verifyPin("4829", salt, hash))
        assertFalse(PinHasher.verifyPin("4828", salt, hash))
        assertFalse(PinHasher.verifyPin("4829", PinHasher.generateSaltHex(), hash))
        conditions += 4

        // Legacy plain SHA-256 hash verification compatibility
        val legacySalt = "aabbccddeeff0011"
        val legacyPin = "7391"
        val legacyHash = MessageDigest.getInstance("SHA-256")
            .digest("$legacySalt:$legacyPin".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertTrue("Legacy SHA-256 hash must still verify", PinHasher.verifyPin(legacyPin, legacySalt, legacyHash))
        assertFalse(PinHasher.verifyPin("7392", legacySalt, legacyHash))
        conditions += 2

        // Invalid PIN formats (including Bengali digits, spaces, short/long, symbols)
        val invalidPins = listOf("", " ", "123", "123456789", "abcd", "12a4", "১২৩৪", "12 34", "12-34", "9999\n", "000")
        invalidPins.forEach { bad ->
            assertFalse("PIN '$bad' must be invalid", PinHasher.isValidPinFormat(bad))
            assertFalse("PIN '$bad' must fail verify", PinHasher.verifyPin(bad, salt, hash))
            conditions += 2
        }
        val validPins = listOf("0000", "1234", "12345", "123456", "1234567", "12345678")
        validPins.forEach { ok ->
            assertTrue("PIN '$ok' must be valid", PinHasher.isValidPinFormat(ok))
            conditions++
        }
        // Empty salt / empty hash guards
        assertFalse(PinHasher.verifyPin("1234", "", hash))
        assertFalse(PinHasher.verifyPin("1234", salt, ""))
        conditions += 2

        println("ADV_AUDIT_PIN_HASHER=$conditions")
        assertTrue(conditions >= 35)
    }

    @Test
    fun adversarial_localBackupManager_edgeCasesAndTamperResistance() {
        var conditions = 0
        val sampleJson = """{"profile":{"displayName":"শুভ টেস্ট 🚀"},"reminders":[{"title":"ওষুধ"}]}"""

        // Whitespace & short passphrases rejected
        listOf("", " ", "    ", "  ab  ", "123").forEach { badPass ->
            assertTrue("encryptBackup must reject '$badPass'", LocalBackupManager.encryptBackup(sampleJson, badPass).isFailure)
            conditions++
        }

        // Valid round-trip
        val bundle = LocalBackupManager.encryptBackup(sampleJson, "Shuvo#2026").getOrThrow()
        val decrypted = LocalBackupManager.decryptBackup(bundle, "Shuvo#2026").getOrThrow()
        assertEquals(sampleJson, decrypted)
        conditions += 2

        // Different encryptions of same payload produce distinct ciphertexts (random salt + IV)
        val bundle2 = LocalBackupManager.encryptBackup(sampleJson, "Shuvo#2026").getOrThrow()
        assertNotEquals(bundle, bundle2)
        conditions++

        // Wrong passphrase & whitespace passphrase
        listOf("WrongPass", "    ", "Shuvo#2027", "shuvo#2026").forEach { wrong ->
            assertTrue("decryptBackup must reject wrong pass '$wrong'", LocalBackupManager.decryptBackup(bundle, wrong).isFailure)
            conditions++
        }

        // Tampered envelopes
        assertTrue(LocalBackupManager.decryptBackup("", "Shuvo#2026").isFailure)
        assertTrue(LocalBackupManager.decryptBackup("NOT_MAGIC:abc", "Shuvo#2026").isFailure)
        assertTrue(LocalBackupManager.decryptBackup("SHUVO_BACKUP_V1:!!!invalid!!!", "Shuvo#2026").isFailure)
        assertTrue(LocalBackupManager.decryptBackup("SHUVO_BACKUP_V1:" + "A".repeat(260_000), "Shuvo#2026").isFailure)
        conditions += 4

        // Malformed envelope JSON fields (wrong version, wrong salt size, wrong iv size, empty data)
        val b64 = { obj: JSONObject ->
            "SHUVO_BACKUP_V1:" + android.util.Base64.encodeToString(obj.toString().toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
        }
        val badSalt = b64(JSONObject().put("v", 1).put("salt", "AAAA").put("iv", android.util.Base64.encodeToString(ByteArray(12), android.util.Base64.NO_WRAP)).put("data", "AA=="))
        val badIv = b64(JSONObject().put("v", 1).put("salt", android.util.Base64.encodeToString(ByteArray(16), android.util.Base64.NO_WRAP)).put("iv", "AAAA").put("data", "AA=="))
        val emptyData = b64(JSONObject().put("v", 1).put("salt", android.util.Base64.encodeToString(ByteArray(16), android.util.Base64.NO_WRAP)).put("iv", android.util.Base64.encodeToString(ByteArray(12), android.util.Base64.NO_WRAP)).put("data", ""))
        val badVersion = b64(JSONObject().put("v", 2).put("salt", android.util.Base64.encodeToString(ByteArray(16), android.util.Base64.NO_WRAP)).put("iv", android.util.Base64.encodeToString(ByteArray(12), android.util.Base64.NO_WRAP)).put("data", "AA=="))
        listOf(badSalt, badIv, emptyData, badVersion).forEach { forged ->
            assertTrue("Forged envelope must fail decrypt", LocalBackupManager.decryptBackup(forged, "Shuvo#2026").isFailure)
            conditions++
        }

        // Oversized plain JSON rejected on encrypt
        assertTrue(LocalBackupManager.encryptBackup("x".repeat(250_000), "Shuvo#2026").isFailure)
        conditions++

        println("ADV_AUDIT_BACKUP_MANAGER=$conditions")
        assertTrue(conditions >= 20)
    }

    @Test
    fun adversarial_localStore_fullExportImport_corruption_nan_redaction_and_120Cycles() {
        var conditions = 0
        val store = LocalShuvoStore(context)

        // 1. Populate ALL 12 collections + ALL 7 previously-dropped profile fields
        store.updateProfileFields(
            mapOf(
                "elderlyModeEnabled" to true,
                "responseLength" to "SHORT",
                "monthlyBudgetLimit" to 25000.0,
                "offlineVoicePreferred" to true,
                "tutorialCompleted" to true,
                "pronunciationStreak" to 7,
                "pronunciationHistoryCsv" to "70,80,90",
            )
        )
        store.addReminder(AssistantReminder(title = "ওষুধ খাওয়া", category = "MEDICINE", scheduledTimeText = "09:00"))
        store.addShortcut(ShortcutRoutine(triggerPhrase = "সকাল", title = "সকালের রুটিন", actions = listOf("ফোকাস")))
        val nowMs = System.currentTimeMillis()
        val oldTs = Timestamp(Date(nowMs - 45L * 86_400_000L))
        store.addExpense(ExpenseEntry(title = "পুরোনো বিল", amount = 1200.0, category = "Bills", createdAt = oldTs))
        store.addExpense(ExpenseEntry(title = "আজকের বাজার", amount = 500.0, category = "Food"))
        store.addContactRule(ContactRule(contactName = "অফিস বস", phoneOrEmail = "01711111111"))
        store.addMemory(MemoryFact(topic = "প্রিয় রঙ", content = "নীল"))
        store.addCommandLog(CommandLog(rawCommand = "YouTube খোলো", normalizedIntent = "OPEN_APP", actionType = "OPEN_APP"))
        store.addShoppingItem("চাল", "৫ কেজি")
        store.addVoiceNote("মিটিং নোট", listOf("পয়েন্ট ১", "পয়েন্ট ২"), "WORK")
        store.addPackingItems("সাজেক", listOf("রেইনকোট", "টর্চ"))
        store.saveAppAlias("টিউব", "com.google.android.youtube", "YouTube")
        store.addSecurityAlert(SecurityAlert(alertType = "SCAM_CHECK", severity = "MEDIUM", summary = "টেস্ট অ্যালার্ট"))
        store.saveEmergencyCard(EmergencyCard(fullName = "শুভ", bloodGroup = "B+", emergencyContactName = "মা", emergencyContactPhone = "01799999999"))

        val exported = store.exportFullJson()
        store.clearAllLocalData()
        assertEquals(0, store.observeShoppingItems().snap().size)
        assertEquals(0, store.observeVoiceNotes().snap().size)
        assertEquals(0, store.observePackingItems().snap().size)
        assertEquals(0, store.observeAppAliases().snap().size)
        assertEquals("", store.observeEmergencyCard().snap().fullName)
        conditions += 5

        // Re-import into wiped store
        val restoredCount = store.importFullJson(exported).getOrThrow()
        assertTrue("Restored count should include all collections", restoredCount >= 12)
        val p = store.getProfileSnapshot()
        assertTrue(p.elderlyModeEnabled)
        assertEquals("SHORT", p.responseLength)
        assertEquals(25000.0, p.monthlyBudgetLimit, 0.01)
        assertTrue(p.offlineVoicePreferred)
        assertTrue(p.tutorialCompleted)
        assertEquals(7, p.pronunciationStreak)
        assertEquals("70,80,90", p.pronunciationHistoryCsv)
        assertEquals(1, store.observeShoppingItems().snap().size)
        assertEquals(1, store.observeVoiceNotes().snap().size)
        assertEquals(2, store.observePackingItems().snap().size)
        assertEquals(1, store.observeAppAliases().snap().size)
        assertEquals(1, store.observeSecurityAlerts().snap().size)
        assertFalse("EmergencyCard must stay strictly device-local and excluded from backup export", exported.contains("emergency_card"))
        assertEquals("", store.observeEmergencyCard().snap().emergencyContactPhone)
        conditions += 15

        // Restart recovery check: reopen fresh LocalShuvoStore instance and confirm old expense kept its timestamp!
        val reopened = LocalShuvoStore(context)
        val oldExp = reopened.observeExpenses().snap().firstOrNull { it.title == "পুরোনো বিল" }
        assertNotNull(oldExp?.createdAt)
        val ageDays = (System.currentTimeMillis() - (oldExp?.createdAt?.toDate()?.time ?: System.currentTimeMillis())) / 86_400_000L
        assertTrue("Old expense timestamp must survive restart (~45 days, got $ageDays)", ageDays in 40..50)
        conditions += 2

        // 2. Corrupted SharedPreferences key does NOT crash exportFullJson()
        val prefs = context.getSharedPreferences("shuvo_ai_local_store", Context.MODE_PRIVATE)
        prefs.edit().putString("reminders", "{NOT_A_JSON_ARRAY").commit()
        val safeExport = reopened.exportFullJson()
        assertNotNull(JSONObject(safeExport).optJSONArray("reminders"))
        conditions++

        // 3. Single malformed element inside array does NOT lose valid siblings
        val mixedArr = JSONArray()
            .put("corrupted_string_entry")
            .put(JSONObject().put("id", "rem_ok").put("title", "সঠিক রিমাইন্ডার"))
            .put(12345)
        prefs.edit().putString("reminders", mixedArr.toString()).commit()
        val survived = LocalShuvoStore(context).observeReminders().snap()
        assertEquals("Valid sibling must survive corrupted array element", 1, survived.size)
        assertEquals("সঠিক রিমাইন্ডার", survived.first().title)
        conditions += 2

        // 4. NaN / Infinity / negative guards
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -10.0, 0.0).forEach { badAmt ->
            assertTrue("addExpense must reject $badAmt", reopened.addExpense(ExpenseEntry(title = "x", amount = badAmt)).isFailure)
            conditions++
        }
        reopened.updateProfileFields(mapOf("speechRate" to Double.NaN, "monthlyBudgetLimit" to Double.POSITIVE_INFINITY))
        assertTrue(reopened.getProfileSnapshot().speechRate.isFinite())
        assertTrue(reopened.getProfileSnapshot().monthlyBudgetLimit.isFinite())
        conditions += 2

        // 5. Import redaction + array cap + non-object skipping
        val hostileLogs = JSONArray().apply {
            put("junk")
            repeat(100) { idx ->
                put(JSONObject().put("id", "l_$idx").put("rawCommand", "my otp 123456"))
            }
        }
        val hostileImport = """{"profile":{"speechRate":"NaN","monthlyBudgetLimit":-999},"command_logs":$hostileLogs}"""
        val hostileStore = LocalShuvoStore(context)
        hostileStore.importFullJson(hostileImport).getOrThrow()
        val importedLogs = hostileStore.observeCommandLogs().snap()
        assertTrue("Imported logs must be capped at <= 80 (got ${importedLogs.size})", importedLogs.size <= 80)
        assertTrue("Imported logs must redact OTP", importedLogs.all { !it.rawCommand.contains("123456") })
        conditions += 2

        // 6. Redaction + telemetry increment on ALL entity types
        hostileStore.clearAllLocalData()
        val beforeCount = hostileStore.observePrivacyTelemetry().snap().redactedSecretsCount
        hostileStore.addCommandLog(CommandLog(rawCommand = "otp 111222"))
        hostileStore.addReminder(AssistantReminder(title = "pin 3334"))
        hostileStore.addShortcut(ShortcutRoutine(triggerPhrase = "secret abc999", title = "t", actions = listOf("a")))
        hostileStore.addExpense(ExpenseEntry(title = "card 4111 2222 3333 4444", amount = 100.0))
        hostileStore.addContactRule(ContactRule(contactName = "token tok888", phoneOrEmail = "01700000000"))
        hostileStore.addMemory(MemoryFact(topic = "pw", content = "password pass1234"))
        hostileStore.addShoppingItem("cvv 999")
        hostileStore.addVoiceNote("note", listOf("mpin 5566"), "GENERAL")
        hostileStore.addPackingItems("trip", listOf("account 1234567890"))
        hostileStore.addSecurityAlert(SecurityAlert(alertType = "TEST", severity = "LOW", summary = "otp 654321"))
        val afterCount = hostileStore.observePrivacyTelemetry().snap().redactedSecretsCount
        assertEquals("All 10 entity writes with secrets must increment telemetry", beforeCount + 10, afterCount)
        assertFalse(hostileStore.observeReminders().snap().first().title.contains("3334"))
        assertFalse(hostileStore.observeExpenses().snap().first().title.contains("4111"))
        assertFalse(hostileStore.observePackingItems().snap().first().itemName.contains("1234567890"))
        conditions += 13

        // 7. 120 rapid CRUD persistence cycles
        for (i in 1..120) {
            when (i % 4) {
                0 -> hostileStore.addReminder(AssistantReminder(title = "R$i"))
                1 -> hostileStore.addShoppingItem("S$i")
                2 -> hostileStore.addExpense(ExpenseEntry(title = "E$i", amount = i.toDouble()))
                3 -> hostileStore.addVoiceNote("N$i", listOf("B$i"), "GENERAL")
            }
            conditions++
        }
        val finalStore = LocalShuvoStore(context)
        assertTrue(finalStore.observeReminders().snap().size <= 100)
        assertTrue(finalStore.observeShoppingItems().snap().size <= 120)
        assertTrue(finalStore.observeExpenses().snap().size <= 120)
        assertTrue(finalStore.observeVoiceNotes().snap().size <= 80)
        conditions += 4

        println("ADV_AUDIT_LOCAL_STORE=$conditions")
        assertTrue(conditions >= 165)
    }

    @Test
    fun adversarial_viewModel_shortcutRiskGate_sosFallback_invalidInputs_and_100Cycles() {
        var conditions = 0
        val store = LocalShuvoStore(context)
        val vm = MainViewModel(store, ShuvoAiEngine())

        // 1. HIGH-risk shortcut is gated instead of silently executing!
        vm.saveSecurityPin("4829")
        val dangerousShortcut = ShortcutRoutine(
            id = "sc_danger",
            triggerPhrase = "ফাস্ট পে",
            title = "ব্যাংক ট্রান্সফার",
            actions = listOf("৫০০০ টাকা পাঠাও"),
        )
        var spoken = ""
        vm.runShortcut(context, dangerousShortcut) { spoken = it }
        assertNotNull("HIGH-risk shortcut must require confirmation", vm.uiState.value.pendingAction)
        assertTrue("HIGH-risk shortcut must trigger PIN dialog when PIN is configured", vm.uiState.value.showPinDialog)
        assertTrue("Reply should explain permission/PIN needed", spoken.contains("PIN") || spoken.contains("অনুমতি"))
        vm.dismissPendingAction()
        assertNull(vm.uiState.value.pendingAction)
        conditions += 4

        // 2. LOW-risk shortcut executes cleanly
        val safeShortcut = ShortcutRoutine(id = "sc_safe", triggerPhrase = "শান্ত", title = "পড়ার সময়", actions = listOf("নীরব নোট"))
        vm.runShortcut(context, safeShortcut) { spoken = it }
        assertNull(vm.uiState.value.pendingAction)
        assertTrue(vm.uiState.value.latestReply.contains("পড়ার সময়"))
        conditions += 2

        // 3. Emergency SOS falls back to EmergencyCard phone when sosContactPhone is blank
        vm.saveSosContact("", "")
        vm.saveEmergencyCard(EmergencyCard(fullName = "শুভ", bloodGroup = "O+", emergencyContactPhone = "০১৭১২৩৪৫৬৭৮"))
        val sosOk = vm.triggerEmergencySos(context)
        val started = Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertTrue("SOS intent should launch or be captured", sosOk)
        assertNotNull(started)
        assertTrue("SMS URI must use normalized ASCII fallback phone from EmergencyCard", started.dataString?.contains("01712345678") == true)
        conditions += 3

        // 4. Invalid / NaN / Infinity inputs rejected with error message
        listOf("NaN", "Infinity", "-50", "0", "abc").forEach { bad ->
            vm.consumeError(); vm.consumeSnackbar()
            vm.addExpense("টেস্ট", bad, "General", "EXPENSE", "")
            assertNotNull("addExpense must reject '$bad'", vm.uiState.value.errorMessage)
            conditions++
        }
        listOf("NaN", "Infinity", "-100", "xyz").forEach { bad ->
            vm.consumeError(); vm.consumeSnackbar()
            vm.setMonthlyBudgetLimit(bad)
            assertNotNull("setMonthlyBudgetLimit must reject '$bad'", vm.uiState.value.errorMessage)
            conditions++
        }
        // Blank budget limit cleanly disables (0.0)
        vm.consumeError(); vm.consumeSnackbar()
        vm.setMonthlyBudgetLimit("")
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(0.0, vm.profileSnapshot().monthlyBudgetLimit, 0.001)
        conditions += 2

        // 5. NightGuard hours clamped safely
        vm.setNightGuardWindow(-5, 99)
        assertEquals(0, vm.profileSnapshot().nightGuardStartHour)
        assertEquals(23, vm.profileSnapshot().nightGuardEndHour)
        conditions += 2

        // 6. clearAllLocalData cancels focus timer & clears undo stack
        vm.startFocusTimer(10)
        assertTrue(vm.uiState.value.focusTimerRunning)
        vm.addReminder("test", "GENERAL", "09:00", "")
        assertTrue(vm.uiState.value.undoHistory.isNotEmpty())
        vm.clearAllLocalData()
        assertFalse(vm.uiState.value.focusTimerRunning)
        assertTrue(vm.uiState.value.undoHistory.isEmpty())
        conditions += 4

        // 7. 100 rapid mixed UI/ViewModel cycles — zero stuck state, bounded undo stack
        for (i in 1..100) {
            when (i % 5) {
                0 -> vm.addReminder("Task $i", "GENERAL", "10:00", "")
                1 -> vm.addExpense("Coffee $i", "50", "Food", "EXPENSE", "")
                2 -> vm.addShoppingItem("Item $i", "1")
                3 -> vm.submitCommand(context, "আজ বাংলা কত তারিখ?") {}
                4 -> vm.undoLastAction()
            }
            assertTrue("Undo stack exceeded max 5 at cycle $i", vm.uiState.value.undoHistory.size <= 5)
            assertFalse("ViewModel stuck processing at cycle $i", vm.uiState.value.isProcessing)
            conditions++
        }

        // Verify Bengali digits normalized in DeviceActionExecutor.openDialer
        com.example.core.DeviceActionExecutor.openDialer(context, "০১৭৫৫৬৬৭৭৮৮")
        var lastDial: Intent? = null
        while (true) {
            val next = Shadows.shadowOf(context as android.app.Application).nextStartedActivity ?: break
            lastDial = next
        }
        assertEquals("tel:01755667788", lastDial?.dataString)
        conditions++

        println("ADV_AUDIT_VIEWMODEL=$conditions")
        assertTrue(conditions >= 125)
    }
}
