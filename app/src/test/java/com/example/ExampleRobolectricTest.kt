package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiCommandPlan
import com.example.core.AssistantMode
import com.example.core.DeviceActionExecutor
import com.example.core.RiskLevel
import com.example.data.UserProfile
import com.example.ui.AssistantUiState
import com.example.ui.DashboardScreen
import com.example.ui.FeaturesHubScreen
import com.example.ui.PendingAction
import com.example.ui.PinVerifyDialog
import com.example.ui.RiskConfirmationDialog
import com.example.ui.theme.ShuvoTheme
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app resources and metadata labels match Shuvo AI`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Shuvo AI", context.getString(R.string.app_name))
        assertEquals("হে শুভ", context.getString(R.string.wake_word_default))
        assertTrue(context.getString(R.string.accessibility_service_label).contains("Shuvo AI"))
    }

    @Test
    fun `device action executor battery and permission auditor run safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val telemetry = DeviceActionExecutor.readBatteryTelemetry(context)
        assertNotNull(telemetry.recommendationBn)
        val audit = DeviceActionExecutor.auditInstalledAppPermissions(context)
        assertNotNull(audit)
    }

    @Test
    fun `dashboard toggles Auto and Manual modes and submits command`() {
        var selectedMode = AssistantMode.AUTO
        var submitted = ""
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                DashboardScreen(
                    uiState = AssistantUiState(),
                    profile = UserProfile(displayName = "Sanjoy", assistantMode = "AUTO"),
                    logs = emptyList(),
                    reminders = emptyList(),
                    expenses = emptyList(),
                    alerts = emptyList(),
                    onModeChange = { selectedMode = it },
                    onToggleTheme = {},
                    onMicToggle = {},
                    onSubmitCommand = { submitted = it },
                    onDailyBriefing = {},
                    onUndoLast = {},
                    onToggleFocus = {},
                    onToggleDriving = {},
                    onOpenVision = {},
                    onOpenSos = {},
                    onOpenBatteryCheck = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Shuvo AI").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_toggle_manual").performClick()
        composeTestRule.waitForIdle()
        assertEquals(AssistantMode.MANUAL, selectedMode)

        composeTestRule.onNodeWithTag("command_input").performTextInput("ব্যাটারি কত আছে?")
        composeTestRule.onNodeWithTag("command_send_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals("ব্যাটারি কত আছে?", submitted)
    }

    @Test
    fun `features hub displays and searches 60 PDF features`() {
        var launchedNumber = -1
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                FeaturesHubScreen(onLaunchFeature = { launchedNumber = it.number })
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("সম্পূর্ণ ৬০টি ফিচার হাব").assertIsDisplayed()
        composeTestRule.onNodeWithTag("features_search_input").performTextInput("13")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feature_launch_13").performClick()
        composeTestRule.waitForIdle()
        assertEquals(13, launchedNumber)
    }

    @Test
    fun `risk confirmation dialog confirms and cancels cleanly`() {
        var confirmed = false
        var cancelled = false
        val pending = PendingAction(
            logId = "log_test",
            rawCommand = "রফিককে ৫০০ টাকা পাঠাও",
            plan = AiCommandPlan(
                normalizedIntent = "PROTECTED_MONEY_TRANSFER",
                actionType = "MONEY_TRANSFER",
                riskLevel = RiskLevel.HIGH,
                spokenReplyBn = "নিশ্চিত করুন",
                spokenReplyEn = "Confirm",
                summary = "Send 500 BDT to Rafiq",
                targetValue = "Rafiq",
                payloadText = "",
                amount = 500.0,
                category = "Payment",
                steps = listOf("Check risk", "Confirm"),
                suggestedFollowUp = "",
            ),
            needsPin = true,
            reasonBn = "উচ্চ ঝুঁকিপূর্ণ কাজ — অনুমোদন প্রয়োজন।",
        )
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                RiskConfirmationDialog(
                    pending = pending,
                    onConfirm = { confirmed = true },
                    onCancel = { cancelled = true },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("confirm_risk_button").performClick()
        assertTrue(confirmed)
        composeTestRule.onNodeWithTag("cancel_risk_button").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun `pin verify dialog accepts valid numeric pin and submits`() {
        var submittedPin = ""
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                PinVerifyDialog(
                    errorText = null,
                    onSubmit = { submittedPin = it },
                    onDismiss = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_verify_input").performTextInput("4829")
        composeTestRule.onNodeWithTag("pin_verify_submit").performClick()
        composeTestRule.waitForIdle()
        assertEquals("4829", submittedPin)
    }

    @Test
    fun `local shuvo store persists updates and resets cleanly without login`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()

        assertEquals("AUTO", store.observeProfile().first()?.assistantMode)
        assertTrue(store.updateProfileFields(mapOf("assistantMode" to "MANUAL", "darkTheme" to false)).isSuccess)

        val reminderId = store.addReminder(
            com.example.data.AssistantReminder(
                title = "ওষুধ খাও",
                category = "HEALTH",
                scheduledTimeText = "09:00 AM",
            )
        ).getOrThrow()
        assertTrue(reminderId.startsWith("rem_"))

        val memId = store.addMemory(
            com.example.data.MemoryFact(topic = "কাজের সময়", content = "সকাল ৯টা")
        ).getOrThrow()
        assertTrue(memId.startsWith("mem_"))

        // Reload a fresh instance backed by the same SharedPreferences
        val reloaded = com.example.data.LocalShuvoStore(context)
        val reloadedProfile = reloaded.observeProfile().first()
        val reloadedReminders = reloaded.observeReminders().first()
        val reloadedMemories = reloaded.observeMemories().first()
        assertEquals("MANUAL", reloadedProfile?.assistantMode)
        assertEquals(false, reloadedProfile?.darkTheme)
        assertEquals(1, reloadedReminders.size)
        assertEquals("ওষুধ খাও", reloadedReminders.first().title)
        assertEquals(1, reloadedMemories.size)

        // Reset wipes everything back to defaults
        reloaded.clearAllLocalData()
        assertEquals("AUTO", reloaded.observeProfile().first()?.assistantMode)
        assertTrue(reloaded.observeReminders().first().isEmpty())
        assertTrue(reloaded.observeMemories().first().isEmpty())
    }

    @Test
    fun `encrypted backup exports and restores full store with AES-256-GCM`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()

        store.updateProfileFields(mapOf("replyTone" to "PROFESSIONAL", "speechRate" to 1.2, "nightGuardEnabled" to true))
        store.addExpense(com.example.data.ExpenseEntry(title = "WiFi", amount = 800.0, category = "Bills", entryType = "EXPENSE"))
        store.addReminder(com.example.data.AssistantReminder(title = "ফজর", category = "GENERAL", scheduledTimeText = "05:15 AM"))

        val plainJson = store.exportFullJson()
        val encrypted = com.example.core.LocalBackupManager.encryptBackup(plainJson, "Shuvo@2026").getOrThrow()
        assertTrue(encrypted.startsWith("SHUVO_BACKUP_V1:"))

        // Wrong password must fail
        assertTrue(com.example.core.LocalBackupManager.decryptBackup(encrypted, "wrongpass").isFailure)
        // Tampered payload must fail
        assertTrue(com.example.core.LocalBackupManager.decryptBackup(encrypted + "ABC", "Shuvo@2026").isFailure)
        val flippedMid = encrypted.toCharArray().also { chars ->
            val idx = chars.size / 2
            chars[idx] = if (chars[idx] == 'A') 'B' else 'A'
        }.concatToString()
        assertTrue(com.example.core.LocalBackupManager.decryptBackup(flippedMid, "Shuvo@2026").isFailure)

        // Wipe local store then restore
        store.clearAllLocalData()
        assertTrue(store.observeExpenses().first().isEmpty())

        val decrypted = com.example.core.LocalBackupManager.decryptBackup(encrypted, "Shuvo@2026").getOrThrow()
        val count = store.importFullJson(decrypted).getOrThrow()
        assertEquals(2, count)
        assertEquals("PROFESSIONAL", store.observeProfile().first()?.replyTone)
        assertEquals(true, store.observeProfile().first()?.nightGuardEnabled)
        assertEquals(1, store.observeExpenses().first().size)
        assertEquals(1, store.observeReminders().first().size)
    }

    @Test
    fun `dashboard renders live transcript voice error banner and multi-step timeline`() {
        var dialogFallbackClicked = false
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                DashboardScreen(
                    uiState = AssistantUiState(
                        isListening = true,
                        liveTranscript = "কাল সকাল সাতটায় অ্যালার্ম",
                        voiceErrorBanner = "বাংলা ভয়েস প্যাক অনুপলব্ধ",
                        multiStepProgress = listOf(
                            com.example.ui.MultiStepProgressItem("শোনা হয়েছে", com.example.ui.StepStatus.DONE),
                            com.example.ui.MultiStepProgressItem("প্ল্যান তৈরি", com.example.ui.StepStatus.ACTIVE),
                        ),
                    ),
                    profile = UserProfile(displayName = "Sanjoy", assistantMode = "AUTO"),
                    logs = emptyList(),
                    reminders = emptyList(),
                    expenses = emptyList(),
                    alerts = emptyList(),
                    onModeChange = {},
                    onToggleTheme = {},
                    onMicToggle = {},
                    onLaunchVoiceDialog = { dialogFallbackClicked = true },
                    onSubmitCommand = {},
                    onDailyBriefing = {},
                    onUndoLast = {},
                    onToggleFocus = {},
                    onToggleDriving = {},
                    onOpenVision = {},
                    onOpenSos = {},
                    onOpenBatteryCheck = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("live_transcript_box").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("voice_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("voice_dialog_fallback_button").performScrollTo().performClick()
        assertTrue(dialogFallbackClicked)
        composeTestRule.onNodeWithTag("dashboard_lazy_list")
            .performScrollToNode(hasTestTag("multistep_timeline_card"))
        composeTestRule.onNodeWithTag("multistep_timeline_card").assertIsDisplayed()
    }

    @Test
    fun `receipt sms parser card extracts bKash payment and triggers add callback`() {
        var addedAmount = 0.0
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                com.example.ui.ReceiptSmsParserCard(
                    initialSharedText = "",
                    onClearSharedText = {},
                    onAddParsedExpense = { addedAmount = it.amount },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sms_receipt_input")
            .performTextInput("Payment of Tk 750 to GP successful. TrxID AB12CD34EF")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sms_receipt_add_button").performClick()
        assertEquals(750.0, addedAmount, 0.001)
    }

    @Test
    fun `app launcher resolver launches installed apps and reports NotFound honestly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val shadowPm = org.robolectric.Shadows.shadowOf(pm)

        val ytComponent = android.content.ComponentName("com.google.android.youtube", "com.google.android.youtube.HomeActivity")
        val ytFilter = android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply {
            addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        }
        shadowPm.addActivityIfNotPresent(ytComponent)
        shadowPm.addIntentFilterForActivity(ytComponent, ytFilter)
        val ytPkg = shadowPm.getInternalMutablePackageInfo("com.google.android.youtube")
        ytPkg.applicationInfo?.nonLocalizedLabel = "YouTube"

        val customComponent = android.content.ComponentName("com.thirdparty.mybank", "com.thirdparty.mybank.Main")
        shadowPm.addActivityIfNotPresent(customComponent)
        shadowPm.addIntentFilterForActivity(customComponent, ytFilter)
        val customPkg = shadowPm.getInternalMutablePackageInfo("com.thirdparty.mybank")
        customPkg.applicationInfo?.nonLocalizedLabel = "MyBank"

        val ytResult = com.example.core.DeviceActionExecutor.launchApp(context, "ইউটিউবে")
        assertTrue("Expected YouTube launch success, got: ${ytResult.messageBn}", ytResult.ok)
        val launchedYt = org.robolectric.Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(launchedYt)
        assertEquals("com.google.android.youtube", launchedYt.component?.packageName)

        val customResult = com.example.core.DeviceActionExecutor.launchApp(context, "MyBank")
        assertTrue("Expected custom third-party app launch success, got: ${customResult.messageBn}", customResult.ok)
        val launchedCustom = org.robolectric.Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(launchedCustom)
        assertEquals("com.thirdparty.mybank", launchedCustom.component?.packageName)

        val missingResult = com.example.core.DeviceActionExecutor.launchApp(context, "NonExistentAppZZZ")
        assertTrue("Missing app must report failure honestly", !missingResult.ok)
        assertTrue(
            "Missing app message must mention not found in Bangla",
            missingResult.messageBn.contains("খুঁজে পাচ্ছি না")
        )
    }

    @Test
    fun `main view model runs identical OPEN_APP pipeline and logs FAILED honestly for missing app`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()

        val vm = com.example.ui.MainViewModel(store, com.example.ai.ShuvoAiEngine())
        val spoken = mutableListOf<String>()

        // Register fake YouTube package
        val shadowPm = org.robolectric.Shadows.shadowOf(context.packageManager)
        val ytComponent = android.content.ComponentName("com.google.android.youtube", "com.google.android.youtube.HomeActivity")
        val filter = android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply {
            addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        }
        shadowPm.addActivityIfNotPresent(ytComponent)
        shadowPm.addIntentFilterForActivity(ytComponent, filter)
        shadowPm.getInternalMutablePackageInfo("com.google.android.youtube").applicationInfo?.nonLocalizedLabel = "YouTube"

        // Same command in English+Bangla mixed and pure Bangla
        vm.submitCommand(context, "YouTube যাও") { spoken.add(it) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(60)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val logsAfterYt = store.observeCommandLogs().first()
        assertTrue("Expected log entry for YouTube যাও", logsAfterYt.isNotEmpty())
        assertEquals("OPEN_APP", logsAfterYt.first().actionType)
        assertEquals("YouTube", logsAfterYt.first().targetValue)
        assertEquals("COMPLETED", logsAfterYt.first().status)

        // Missing app MUST log FAILED honestly (zero silent success!)
        vm.submitCommand(context, "FakeAppZZZ খোলো") { spoken.add(it) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(60)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val logsAfterMissing = store.observeCommandLogs().first()
        assertEquals("OPEN_APP", logsAfterMissing.first().actionType)
        assertEquals("FAILED", logsAfterMissing.first().status)
        assertTrue(logsAfterMissing.first().aiSummary.contains("খুঁজে পাচ্ছি না"))
    }

    @Test
    fun `tone card shows active female voice info and TTS settings button`() {
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                com.example.ui.ToneAndSpeechRateCard(
                    profile = UserProfile(replyTone = "FRIENDLY", speechRate = 0.96),
                    activeVoiceInfo = com.example.core.ActiveVoiceInfo(
                        name = "bn-bd-x-bdf-network",
                        localeTag = "bn-BD",
                        quality = 500,
                        isNetwork = true,
                        isFemaleMatched = true,
                        noteBn = "একক নারী কণ্ঠ সক্রিয় (bn-BD)।",
                    ),
                    onSelectTone = {},
                    onChangeSpeechRate = {},
                    onPreviewVoice = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("active_voice_info_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("open_tts_settings_button").assertIsDisplayed()
    }

    @Test
    fun `dashboard renders explicit VoicePhase labels cleanly`() {
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                DashboardScreen(
                    uiState = AssistantUiState(voicePhase = com.example.core.VoicePhase.EXECUTING),
                    profile = UserProfile(displayName = "Sanjoy"),
                    logs = emptyList(),
                    reminders = emptyList(),
                    expenses = emptyList(),
                    alerts = emptyList(),
                    onModeChange = {},
                    onToggleTheme = {},
                    onMicToggle = {},
                    onSubmitCommand = {},
                    onDailyBriefing = {},
                    onUndoLast = {},
                    onToggleFocus = {},
                    onToggleDriving = {},
                    onOpenVision = {},
                    onOpenSos = {},
                    onOpenBatteryCheck = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("কাজটি সম্পন্ন করছি...").assertIsDisplayed()
    }

    @Test
    fun `bare unseen third-party app name launches directly and generic placeholder or empty undo log FAILED honestly`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()

        val shadowPm = org.robolectric.Shadows.shadowOf(context.packageManager)
        val customComponent = android.content.ComponentName("com.zed.zedshop", "com.zed.zedshop.Home")
        val filter = android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply {
            addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        }
        shadowPm.addActivityIfNotPresent(customComponent)
        shadowPm.addIntentFilterForActivity(customComponent, filter)
        shadowPm.getInternalMutablePackageInfo("com.zed.zedshop").applicationInfo?.nonLocalizedLabel = "ZedShop"

        val vm = com.example.ui.MainViewModel(store, com.example.ai.ShuvoAiEngine())

        // 1. Empty UNDO must NEVER log fake COMPLETED
        vm.submitCommand(context, "undo last action") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(50)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("FAILED", store.observeCommandLogs().first().first().status)

        // 2. Generic placeholder ("অ্যাপটা খোলো") must ask which app and log FAILED honestly
        vm.submitCommand(context, "অ্যাপটা খোলো") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(50)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val genericLog = store.observeCommandLogs().first().first()
        assertEquals("FAILED", genericLog.status)
        assertTrue(genericLog.aiSummary.contains("কোন অ্যাপটি"))

        // 3. Bare third-party app name ("ZedShop") with NO launch verb resolves and launches directly
        vm.submitCommand(context, "ZedShop") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(60)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val zedLog = store.observeCommandLogs().first().first()
        assertEquals("OPEN_APP", zedLog.actionType)
        assertEquals("COMPLETED", zedLog.status)
        val launched = org.robolectric.Shadows.shadowOf(context as android.app.Application).nextStartedActivity
        assertNotNull(launched)
        assertEquals("com.zed.zedshop", launched.component?.packageName)
    }

    @Test
    fun `installed apps diagnostic card displays apps and handles refresh and launch callbacks`() {
        var refreshed = false
        var launchedPkg = ""
        val sample = listOf(
            com.example.core.InstalledAppEntry("ZedShop", "com.zed.zedshop", "zedshop", "zedshop", "com.zed.zedshop.Home")
        )
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                com.example.ui.InstalledAppsDiagnosticCard(
                    installedApps = sample,
                    onRefresh = { refreshed = true },
                    onLaunchApp = { launchedPkg = it.packageName },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("refresh_installed_apps_button").performClick()
        assertTrue(refreshed)
        composeTestRule.onNodeWithText("ZedShop").assertIsDisplayed()
        composeTestRule.onNodeWithText("খুলুন").performClick()
        assertEquals("com.zed.zedshop", launchedPkg)
    }

    @Test
    fun `sms draft requires explicit confirmation math evaluates directly and screenshot fails honestly without accessibility`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()
        val vm = com.example.ui.MainViewModel(store, com.example.ai.ShuvoAiEngine())

        // 1. SMS draft in AUTO mode MUST stop at AWAITING_CONFIRM (never auto-send!)
        vm.submitCommand(context, "রফিককে মেসেজ লিখো আমি ১০ মিনিটে আসছি") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(60)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertNotNull(vm.uiState.value.pendingAction)
        assertEquals("AWAITING_CONFIRM", store.observeCommandLogs().first().first().status)

        // Cancel draft safely
        vm.dismissPendingAction()
        assertEquals("CANCELLED", store.observeCommandLogs().first().first().status)

        // 2. Math calculation completes directly with exact value
        vm.submitCommand(context, "২৫০ গুণ ৪ হিসাব করো") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(60)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val mathLog = store.observeCommandLogs().first().first()
        assertEquals("CALCULATE", mathLog.actionType)
        assertEquals("COMPLETED", mathLog.status)
        assertTrue(mathLog.aiSummary.contains("1000"))

        // 3. Screenshot without Accessibility enabled MUST log FAILED honestly + open guide flag
        vm.submitCommand(context, "স্ক্রিনশট নাও") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(60)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val shotLog = store.observeCommandLogs().first().first()
        assertEquals("TAKE_SCREENSHOT", shotLog.actionType)
        assertEquals("FAILED", shotLog.status)
        assertTrue(vm.uiState.value.showAccessibilityGuide)
    }

    @Test
    fun `risk confirmation dialog allows inline draft editing before confirm`() {
        var confirmed = false
        val pending = com.example.ui.PendingAction(
            logId = "log_1",
            rawCommand = "এই মেসেজের একটা রিপ্লাই দাও",
            plan = com.example.ai.AiCommandPlan(
                normalizedIntent = "GENERATE_SMART_REPLY",
                actionType = "SMS",
                riskLevel = com.example.core.RiskLevel.MEDIUM,
                spokenReplyBn = "খসড়া তৈরি",
                spokenReplyEn = "Draft ready",
                summary = "SMS draft",
                targetValue = "রফিক",
                payloadText = "আমি ১০ মিনিটে আসছি",
                amount = 0.0,
                category = "General",
                steps = listOf("খসড়া তৈরি"),
                suggestedFollowUp = "",
            ),
            needsPin = false,
            reasonBn = "পাঠানোর আগে যাচাই করুন।",
        )
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                com.example.ui.RiskConfirmationDialog(
                    pending = pending,
                    onConfirm = { confirmed = true },
                    onCancel = {},
                    onUpdateDraft = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("draft_edit_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirm_risk_button").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun `compound commands execute sequentially halt on share confirmation and report date time locally`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()
        val vm = com.example.ui.MainViewModel(store, com.example.ai.ShuvoAiEngine())

        // 1. Date & time resolves locally with zero network
        vm.submitCommand(context, "এখন কয়টা বাজে") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(50)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val dtLog = store.observeCommandLogs().first().first()
        assertEquals("DATE_TIME_INFO", dtLog.actionType)
        assertEquals("COMPLETED", dtLog.status)
        assertTrue(dtLog.aiSummary.contains("এখন"))

        // 2. Compound command runs math AND halts before SHARE_MEDIA awaiting user confirmation
        vm.submitCommand(context, "২৫০ গুণ ৪ হিসাব করো এবং ছবি শেয়ার করো") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(50)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val logs = store.observeCommandLogs().first()
        assertTrue(logs.any { it.actionType == "CALCULATE" && it.status == "COMPLETED" })
        assertTrue(logs.any { it.actionType == "SHARE_MEDIA" && it.status == "AWAITING_CONFIRM" })
        assertNotNull(vm.uiState.value.pendingAction)
    }

    @Test
    fun `compound command halts immediately when step 1 fails and never runs step 2`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()
        val vm = com.example.ui.MainViewModel(store, com.example.ai.ShuvoAiEngine())

        // Case A: Missing app in step 1 MUST stop before volume step 2
        val spokenA = mutableListOf<String>()
        vm.submitCommand(context, "অজানাঅ্যাপXYZ খোলো এবং ভলিউম ৫০ শতাংশ করো") { spokenA.add(it) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(50)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val logsA = store.observeCommandLogs().first()
        assertEquals("Only step 1 should be logged when step 1 fails", 1, logsA.size)
        assertEquals("OPEN_APP", logsA.first().actionType)
        assertEquals("FAILED", logsA.first().status)
        assertTrue("Step 2 must NOT run", logsA.none { it.actionType == "MEDIA_CONTROL" })
        assertTrue(vm.uiState.value.latestSteps.any { it.startsWith("✗") })
        assertTrue(vm.uiState.value.latestReply.contains("বন্ধ রাখা হয়েছে"))

        // Case B: Screenshot failing (no Accessibility) in step 1 MUST stop before math step 2
        store.clearAllLocalData()
        vm.submitCommand(context, "স্ক্রিনশট নাও এবং ২৫০ গুণ ৪ হিসাব করো") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(50)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val logsB = store.observeCommandLogs().first()
        assertEquals("Only screenshot step should be logged when it fails", 1, logsB.size)
        assertEquals("TAKE_SCREENSHOT", logsB.first().actionType)
        assertEquals("FAILED", logsB.first().status)
        assertTrue("Step 2 math must NOT run", logsB.none { it.actionType == "CALCULATE" })
    }

    @Test
    fun `local store redacts secrets in logs and persists continuous listening preference`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()

        assertEquals(false, store.observeProfile().first()?.continuousListeningEnabled)
        store.updateProfileFields(mapOf("continuousListeningEnabled" to true))
        val reloaded = com.example.data.LocalShuvoStore(context)
        assertEquals(true, reloaded.observeProfile().first()?.continuousListeningEnabled)

        store.addCommandLog(
            com.example.data.CommandLog(
                rawCommand = "আমার OTP 994422 এবং card 4532 1234 5678 9012",
                aiSummary = "password secretPass1",
                actionType = "MONEY_TRANSFER",
            )
        )
        val savedLog = store.observeCommandLogs().first().first()
        assertTrue("OTP must be redacted", !savedLog.rawCommand.contains("994422"))
        assertTrue("Card must be redacted", !savedLog.rawCommand.contains("4532 1234"))
        assertTrue("Password must be redacted", !savedLog.aiSummary.contains("secretPass1"))
    }

    @Test
    fun `security center displays continuous listening toggle and quota transparency card`() {
        var toggledContinuous = false
        composeTestRule.setContent {
            ShuvoTheme(darkTheme = true) {
                com.example.ui.SecurityCenterScreen(
                    uiState = AssistantUiState(),
                    profile = UserProfile(displayName = "User", continuousListeningEnabled = false),
                    alerts = emptyList(),
                    hasPinConfigured = false,
                    onModeChange = {},
                    onSetLanguageMode = {},
                    onToggleVoiceReplies = {},
                    onToggleContinuousListening = { toggledContinuous = true },
                    onSavePin = {},
                    onSaveSosContact = { _, _ -> },
                    onTriggerSos = {},
                    onCheckScam = {},
                    onResolveAlert = {},
                    onOpenAccessibilityGuide = {},
                    onResetLocalData = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("continuous_listening_switch").performScrollTo().performClick()
        assertTrue(toggledContinuous)
        composeTestRule.onNodeWithTag("security_center_lazy_list")
            .performScrollToNode(hasTestTag("quota_transparency_card"))
        composeTestRule.onNodeWithTag("quota_transparency_card").assertIsDisplayed()
    }

    @Test
    fun `manual mode cancels call sms email share cleanly and 3-step compound halts on middle failure`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalShuvoStore(context)
        store.clearAllLocalData()
        store.updateProfileFields(mapOf("assistantMode" to "MANUAL"))
        val vm = com.example.ui.MainViewModel(store, com.example.ai.ShuvoAiEngine())

        val sensitiveManualCommands = listOf(
            "কল করো 01712345678",
            "রফিককে মেসেজ লিখো আমি আসছি",
            "এই ইমেইলের রিপ্লাই লিখে দাও",
            "শেষ ছবিটা শেয়ার করো",
            "সব ছবি ডিলিট করো",
        )
        for (cmd in sensitiveManualCommands) {
            vm.submitCommand(context, cmd) {}
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(40)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertNotNull("MANUAL mode must pause '$cmd'", vm.uiState.value.pendingAction)
            vm.dismissPendingAction()
            assertEquals("Cancel must clear pendingAction for '$cmd'", null, vm.uiState.value.pendingAction)
            assertEquals("CANCELLED", store.observeCommandLogs().first().first().status)
        }

        // Switch to AUTO and verify 3-step compound halts on step 2 (missing Accessibility screenshot)
        store.clearAllLocalData()
        store.updateProfileFields(mapOf("assistantMode" to "AUTO"))
        vm.submitCommand(context, "এখন কয়টা বাজে তারপর স্ক্রিনশট নাও তারপর ২৫০ গুণ ৪ হিসাব করো") {}
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(50)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val logs = store.observeCommandLogs().first()
        assertEquals("Only steps 1 and 2 should be logged when step 2 fails", 2, logs.size)
        assertTrue(logs.any { it.actionType == "DATE_TIME_INFO" && it.status == "COMPLETED" })
        assertTrue(logs.any { it.actionType == "TAKE_SCREENSHOT" && it.status == "FAILED" })
        assertTrue("Step 3 math must NEVER run after step 2 fails", logs.none { it.actionType == "CALCULATE" })
    }
}
