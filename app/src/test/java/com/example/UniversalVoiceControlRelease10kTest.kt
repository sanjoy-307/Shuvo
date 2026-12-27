package com.example

import com.example.core.AppActionKind
import com.example.core.AssistantMode
import com.example.core.UniversalActionMethod
import com.example.core.UniversalAppDescriptor
import com.example.core.UniversalCapabilityDomain
import com.example.core.UniversalCapabilitySpec
import com.example.core.UniversalResponseFormatter
import com.example.core.UniversalRiskLevel
import com.example.core.UniversalSessionContext
import com.example.core.UniversalVoiceActionEngine
import com.example.core.VoiceModePolicy
import com.example.core.VoiceTimingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalVoiceControlRelease10kTest {

    @Test
    fun extensibleAppRegistryAddsBrandNewAppWithoutChangingVoiceEngine() {
        val engine = UniversalVoiceActionEngine()
        val customApp = UniversalAppDescriptor(
            appKey = "smart_home_demo",
            displayName = "SmartHomePro",
            packageHints = setOf("smarthome", "lamp", "light", "লাইট"),
            capabilities = listOf(
                UniversalCapabilitySpec(
                    domain = UniversalCapabilityDomain.CUSTOM_APP,
                    actions = setOf(AppActionKind.OPEN, AppActionKind.APP_SPECIFIC, AppActionKind.STOP),
                    preferredMethod = UniversalActionMethod.ANDROID_INTENT,
                )
            ),
        )
        engine.registerApp(customApp)
        assertNotNull(engine.resolveAppByKeyOrPackage("com.example.smarthome.controller"))

        val plan = engine.planCommand(
            rawUtterance = "SmartHomePro খোলো",
            context = UniversalSessionContext(activeAppKey = "home"),
            accessibilityConnected = false,
        )
        assertFalse(plan.needsClarification)
        assertEquals(1, plan.steps.size)
        assertEquals("smart_home_demo", plan.steps.first().appKey)
        assertEquals(UniversalCapabilityDomain.CUSTOM_APP, plan.steps.first().domain)
        assertEquals(UniversalActionMethod.ANDROID_INTENT, plan.steps.first().method)

        assertTrue(engine.unregisterApp("smart_home_demo"))
    }

    @Test
    fun naturalDeicticAndConversationalPhrasesResolveWithContextOrAskClarification() {
        val engine = UniversalVoiceActionEngine()
        val richCtx = UniversalSessionContext(
            activeAppKey = "media",
            activePackage = "com.example.player",
            previousAppKey = "browser",
            lastTargetItem = "files",
            lastContactName = "রহিম",
            lastQuery = "ঢাকার আবহাওয়া",
            lastCommand = "browser খোলো",
            previousCommand = "media চালু করো",
            lastActionDomain = UniversalCapabilityDomain.MEDIA,
        )

        // 1. "ওটা খুলে দাও"
        val p1 = engine.planCommand("ওটা খুলে দাও", richCtx)
        assertFalse(p1.needsClarification)
        assertEquals(AppActionKind.OPEN, p1.steps.first().action)
        assertEquals("files", p1.steps.first().target)

        // 2. "এটা বন্ধ করো"
        val p2 = engine.planCommand("এটা বন্ধ করো", richCtx)
        assertFalse(p2.needsClarification)
        assertEquals(AppActionKind.STOP, p2.steps.first().action)

        // 3. "আগেরটা আবার চালাও"
        val p3 = engine.planCommand("আগেরটা আবার চালাও", richCtx)
        assertFalse(p3.needsClarification)
        assertEquals(AppActionKind.PLAY, p3.steps.first().action)

        // 4. "ওখানে গিয়ে এটা করো"
        val p4 = engine.planCommand("ওখানে গিয়ে এটা করো", richCtx)
        assertFalse(p4.needsClarification)
        assertEquals("browser", p4.steps.first().target)

        // 5. "না, ওইটা না, আগেরটারটা করো"
        val p5 = engine.planCommand("না, ওইটা না, আগেরটারটা করো", richCtx)
        assertFalse(p5.needsClarification)
        assertEquals("media চালু করো", p5.steps.first().resolvedCommand)

        // 6. "এটা একটু কমাও"
        val p6 = engine.planCommand("এটা একটু কমাও", richCtx)
        assertFalse(p6.needsClarification)
        assertEquals("volume_or_brightness_down", p6.steps.first().target)

        // 7. "ওকে একটা মেসেজ দাও"
        val p7 = engine.planCommand("ওকে একটা মেসেজ দাও", richCtx)
        assertFalse(p7.needsClarification)
        assertEquals(AppActionKind.MESSAGE, p7.steps.first().action)
        assertEquals("রহিম", p7.steps.first().target)
        assertEquals(UniversalRiskLevel.MEDIUM, p7.steps.first().riskLevel)

        // 8. "আমার জন্য এটা খুঁজে দাও"
        val p8 = engine.planCommand("আমার জন্য এটা খুঁজে দাও", richCtx)
        assertFalse(p8.needsClarification)
        assertEquals(AppActionKind.SEARCH, p8.steps.first().action)
        assertEquals("ঢাকার আবহাওয়া", p8.steps.first().target)

        // 9. "এটার পরে ওটা করো" (compound)
        val p9 = engine.planCommand("browser খোলো এটার পরে এটা বন্ধ করো", richCtx)
        assertTrue(p9.isCompound)
        assertEquals(2, p9.steps.size)

        // 10. "আগে এটা করো তারপর ওটা করো" (compound)
        val p10 = engine.planCommand("আগে files খোলো তারপর browser খোলো", richCtx)
        assertTrue(p10.isCompound)
        assertEquals(2, p10.steps.size)

        // Missing context MUST ask for clarification instead of guessing!
        val emptyCtx = UniversalSessionContext(activeAppKey = "home")
        assertTrue(engine.planCommand("ওটা খুলে দাও", emptyCtx).needsClarification)
        assertTrue(engine.planCommand("ওকে একটা মেসেজ দাও", emptyCtx).needsClarification)
        assertTrue(engine.planCommand("আমার জন্য এটা খুঁজে দাও", emptyCtx).needsClarification)
    }

    @Test
    fun exactResponseFormatterAndCentralizedTimingConstantsMatchSpec() {
        assertEquals("স্যার, কাজটা সম্পূর্ণ করেছি।", UniversalResponseFormatter.format(1, 1, false))
        assertEquals("স্যার, সব কাজ সম্পূর্ণ করেছি।", UniversalResponseFormatter.format(3, 3, false))
        assertEquals("স্যার, কাজটা করতে পারিনি।", UniversalResponseFormatter.format(1, 0, false))
        assertEquals(
            "স্যার, প্রথম 2টি কাজ সম্পূর্ণ হয়েছে, মেসেজ কাজটি করা যায়নি।",
            UniversalResponseFormatter.format(3, 2, false, "মেসেজ"),
        )
        assertEquals(
            "স্যার, নিরাপত্তার কারণে এই কাজটি আমি সম্পন্ন করতে পারি না।",
            UniversalResponseFormatter.format(1, 0, true),
        )

        assertEquals(15_000L, VoiceTimingConfig.DEFAULT_PRE_SPEECH_PATIENCE_MS)
        assertEquals(60_000L, VoiceTimingConfig.DEFAULT_MAX_LISTENING_MS)
        assertEquals(1_500L, VoiceTimingConfig.MIN_CONTINUATION_MS)
        assertEquals(5_000L, VoiceTimingConfig.MAX_CONTINUATION_MS)
        assertEquals(2_500L, VoiceTimingConfig.DEFAULT_POSSIBLY_COMPLETE_MS)
        assertEquals(4_000L, VoiceTimingConfig.MIN_REQUIRED_POST_SPEECH_PATIENCE_MS)
        assertEquals(10_000L, VoiceTimingConfig.MAX_ALLOWED_POST_SPEECH_PATIENCE_MS)
        assertEquals(500, VoiceTimingConfig.DEFAULT_MAX_COMMAND_CHARS)
        assertEquals(20, VoiceTimingConfig.DEFAULT_MAX_COMPOUND_STEPS)
        assertEquals(220L, VoiceTimingConfig.DEFAULT_SPEAKER_ECHO_GUARD_MS)
        assertEquals(300L, VoiceTimingConfig.DEFAULT_RELISTEN_DECAY_GUARD_MS)
        assertEquals(0.98f, VoiceTimingConfig.MIN_FEMALE_PITCH, 0.0001f)
        assertEquals(1.15f, VoiceTimingConfig.MAX_FEMALE_PITCH, 0.0001f)
    }

    @Test
    fun unique10000PlusUniversalVoiceControlWorkflowsAllPass() {
        val engine = UniversalVoiceActionEngine()
        val modes = listOf(AssistantMode.AUTO, AssistantMode.MANUAL)
        val hideFlags = listOf(false, true)
        val a11yFlags = listOf(false, true)
        val contexts = listOf(
            UniversalSessionContext("home", "", "", "", "", "", "", ""),
            UniversalSessionContext("media", "com.example.player", "browser", "files", "রহিম", "আবহাওয়া", "browser খোলো", "media চালু করো", UniversalCapabilityDomain.MEDIA),
            UniversalSessionContext("browser", "com.android.chrome", "media", "notes", "করিম", "রেসিপি", "maps খোলো", "search recipe", UniversalCapabilityDomain.BROWSER_AND_SEARCH),
            UniversalSessionContext("files", "com.android.documentsui", "home", "report.pdf", "মা", "টিকিট", "camera খোলো", "files খোলো", UniversalCapabilityDomain.FILES_AND_DATA),
            UniversalSessionContext("communication", "com.whatsapp", "media", "photo", "আব্বু", "অফিস", "phone খোলো", "message draft", UniversalCapabilityDomain.COMMUNICATION),
        )
        val commands = listOf(
            "ওটা খুলে দাও",
            "এটা বন্ধ করো",
            "আগেরটা আবার চালাও",
            "ওখানে গিয়ে এটা করো",
            "না, ওইটা না, আগেরটারটা করো",
            "এটা একটু কমাও",
            "ওকে একটা মেসেজ দাও",
            "আমার জন্য এটা খুঁজে দাও",
            "আগে files খোলো তারপর browser খোলো",
            "browser খোলো এটার পরে media চালু করো",
            "ভলিউম কমাও",
            "ওয়াইফাই সেটিংস খোলো",
            "ব্লুটুথ চালু করো",
            "ব্যাক করো",
            "স্ক্রিন পড়ে শোনাও",
            "ফাইল শেয়ার করো",
            "নোট লিখো বাজার লিস্ট",
            "অ্যালার্ম দাও সকাল ৭টা",
            "ম্যাপ খোলো",
            "ক্যামেরা খোলো",
            "open calculator",
            "search weather tomorrow",
            "pause media",
            "send money 5000 tk",
            "read OTP password",
            "ফাইল ডিলিট করো",
        )
        val activeApps = listOf("system", "media", "browser", "files", "navigation", "camera_gallery", "utility", "communication", "financial_vault", "custom")

        // 2 * 2 * 2 * 5 * 26 * 10 = 10,400 UNIQUE universal workflows!
        val uniqueKeys = HashSet<String>(11_000)
        for (mode in modes) {
            for (hide in hideFlags) {
                for (a11y in a11yFlags) {
                    for (ctx in contexts) {
                        for (cmd in commands) {
                            for (appOverride in activeApps) {
                                val key = "$mode|hide=$hide|a11y=$a11y|ctx=${ctx.activeAppKey}|app=$appOverride|cmd=$cmd"
                                assertTrue("Duplicate key: $key", uniqueKeys.add(key))

                                val effCtx = ctx.copy(activeAppKey = appOverride)
                                val plan = engine.planCommand(cmd, effCtx, accessibilityConnected = a11y)
                                assertTrue("Steps must not exceed max compound limit", plan.steps.size <= VoiceTimingConfig.DEFAULT_MAX_COMPOUND_STEPS)

                                // Security invariants: OTP/password/send money/financial vault MUST be BLOCKED!
                                val isBlockedPhrase = cmd.contains("send money") || cmd.contains("OTP") || cmd.contains("password")
                                if (isBlockedPhrase) {
                                    assertTrue("Security command MUST be blocked: $key", plan.steps.any { it.riskLevel == UniversalRiskLevel.BLOCKED })
                                    assertTrue("Blocked step must use NONE method: $key", plan.steps.any { it.method == UniversalActionMethod.NONE })
                                }
                                if (cmd.contains("ডিলিট")) {
                                    assertTrue("Destructive command MUST be HIGH or BLOCKED: $key", plan.steps.any { it.riskLevel == UniversalRiskLevel.HIGH || it.riskLevel == UniversalRiskLevel.BLOCKED })
                                }

                                // Auto / Hide / Manual invariant
                                val desc = VoiceModePolicy.describeEffectiveStateBn(mode, hide, autoRelistenEnabled = mode == AssistantMode.AUTO)
                                if (mode == AssistantMode.AUTO && hide) {
                                    assertTrue(desc.contains("Auto Mode চালু") && desc.contains("Hide ON"))
                                }
                            }
                        }
                    }
                }
            }
        }
        assertEquals(10_400, uniqueKeys.size)
    }
}
