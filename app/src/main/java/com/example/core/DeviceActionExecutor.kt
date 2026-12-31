package com.example.core

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.accessibility.ShuvoAccessibilityService

data class BatteryTelemetry(
    val percent: Int,
    val isCharging: Boolean,
    val recommendationBn: String,
)

data class AppPermissionAuditItem(
    val appName: String,
    val packageName: String,
    val sensitivePermissions: List<String>,
)

data class ActionExecutionResult(
    val ok: Boolean,
    val messageBn: String,
    val method: String = "",
    val needsAccessibilityGuide: Boolean = false,
)

/**
 * Play-policy-compliant Android intent, dynamic app launcher, navigation & telemetry bridge.
 * Every launcher returns explicit success/failure status — zero silent failures.
 */
object DeviceActionExecutor {
    private const val TAG = "DeviceActionExecutor"

    fun launchApp(
        context: Context,
        appQuery: String,
        customAliases: Map<String, String> = emptyMap(),
    ): ActionExecutionResult {
        return when (val outcome = AppLauncherResolver.resolveAndLaunch(context, appQuery, customAliases)) {
            is AppLaunchOutcome.Launched -> ActionExecutionResult(
                ok = true,
                messageBn = "${outcome.appName} চালু করা হয়েছে।",
                method = outcome.method,
            )
            is AppLaunchOutcome.NeedsAppName -> ActionExecutionResult(
                ok = false,
                messageBn = outcome.messageBn,
                method = "needs_app_name",
            )
            is AppLaunchOutcome.NotFound -> {
                val hint = if (!outcome.suggestion.isNullOrBlank()) {
                    " আপনি কি “${outcome.suggestion}” বোঝাতে চেয়েছেন?"
                } else ""
                ActionExecutionResult(
                    ok = false,
                    messageBn = "আমি “${outcome.requestedName}” খুঁজে পাচ্ছি না। অ্যাপটি ইনস্টল করা আছে কি না দেখুন।$hint",
                    method = "not_found",
                )
            }
            is AppLaunchOutcome.Failed -> ActionExecutionResult(
                ok = false,
                messageBn = "“${outcome.appName}” চালু করতে পারিনি: ${outcome.reason}",
                method = "launch_failed",
            )
        }
    }

    fun openCamera(context: Context): ActionExecutionResult = openCameraWithMode(context, "PHOTO")

    fun openCameraWithMode(context: Context, mode: String): ActionExecutionResult {
        val m = mode.uppercase().trim()
        val intent = when (m) {
            "VIDEO" -> Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)
            "FRONT" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                putExtra("android.intent.extras.CAMERA_FACING", 1)
                putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
            }
            "REAR" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                putExtra("android.intent.extras.CAMERA_FACING", 0)
                putExtra("android.intent.extras.LENS_FACING_BACK", 1)
                putExtra("android.intent.extra.USE_FRONT_CAMERA", false)
            }
            else -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        }
        val ok = safeStartActivity(context, intent) ||
            safeStartActivity(context, Intent(MediaStore.ACTION_IMAGE_CAPTURE))
        val msg = when (m) {
            "VIDEO" -> "ভিডিও ক্যামেরা মোড চালু করা হয়েছে।"
            "FRONT" -> "ফ্রন্ট ক্যামেরা অনুরোধসহ ক্যামেরা চালু করা হয়েছে (OEM ক্যামেরা অ্যাপে ফ্রন্ট মোড সমর্থন না করলে ম্যানুয়ালি পরিবর্তন করুন)।"
            "REAR" -> "রিয়ার ক্যামেরা চালু করা হয়েছে।"
            "SETTINGS" -> "ক্যামেরা অ্যাপ খোলা হয়েছে — সেটিংস আইকন থেকে ক্যামেরা সেটিংস পরিবর্তন করুন।"
            else -> "ক্যামেরা চালু করা হয়েছে।"
        }
        return if (ok) ActionExecutionResult(true, msg, "camera_${m.lowercase()}")
        else ActionExecutionResult(false, "ক্যামেরা অ্যাপ খুঁজে পাওয়া যায়নি বা চালু করা যায়নি।")
    }

    fun openGallery(context: Context): ActionExecutionResult {
        val result = launchApp(context, "gallery")
        if (result.ok) return result
        val ok = safeStartActivity(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY))
        return if (ok) ActionExecutionResult(true, "গ্যালারি চালু করা হয়েছে।", "gallery_intent")
        else ActionExecutionResult(false, "গ্যালারি বা Photos অ্যাপ খুঁজে পাইনি।")
    }

    fun openBrowser(context: Context): ActionExecutionResult {
        val ok = safeStartActivity(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)) ||
            safeStartActivity(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")))
        return if (ok) ActionExecutionResult(true, "ব্রাউজার চালু করা হয়েছে।", "browser_intent")
        else ActionExecutionResult(false, "ব্রাউজার অ্যাপ খুঁজে পাইনি।")
    }

    fun openSettings(context: Context): ActionExecutionResult = openSpecificSettings(context, "GENERAL")

    fun openSpecificSettings(context: Context, rawTarget: String): ActionExecutionResult {
        val target = rawTarget.uppercase().trim()
        val (action, labelBn) = when (target) {
            "WIFI" -> Settings.ACTION_WIFI_SETTINGS to "Wi-Fi সেটিংস"
            "BLUETOOTH" -> Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth সেটিংস"
            "HOTSPOT" -> Settings.ACTION_WIRELESS_SETTINGS to "Hotspot ও Network সেটিংস"
            "MOBILE_NETWORK" -> Settings.ACTION_NETWORK_OPERATOR_SETTINGS to "Mobile Network সেটিংস"
            "AIRPLANE" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS to "Airplane Mode সেটিংস"
            "DISPLAY", "BRIGHTNESS" -> Settings.ACTION_DISPLAY_SETTINGS to "Display ও Brightness সেটিংস"
            "SOUND", "VOLUME" -> Settings.ACTION_SOUND_SETTINGS to "Sound ও Volume সেটিংস"
            "LOCATION" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS to "Location সেটিংস"
            "NOTIFICATION" -> Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS to "Notification সেটিংস"
            "BATTERY" -> Settings.ACTION_BATTERY_SAVER_SETTINGS to "Battery সেটিংস"
            "PRIVACY" -> Settings.ACTION_PRIVACY_SETTINGS to "Privacy সেটিংস"
            "SECURITY" -> Settings.ACTION_SECURITY_SETTINGS to "Security সেটিংস"
            "ACCESSIBILITY" -> Settings.ACTION_ACCESSIBILITY_SETTINGS to "Accessibility সেটিংস"
            "TTS" -> "com.android.settings.TTS_SETTINGS" to "TTS / ভয়েস প্যাক সেটিংস"
            "LANGUAGE" -> Settings.ACTION_LOCALE_SETTINGS to "Language সেটিংস"
            "KEYBOARD" -> Settings.ACTION_INPUT_METHOD_SETTINGS to "Keyboard সেটিংস"
            "DATE_TIME" -> Settings.ACTION_DATE_SETTINGS to "Date & Time সেটিংস"
            "STORAGE" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS to "Storage সেটিংস"
            "APPS" -> Settings.ACTION_APPLICATION_SETTINGS to "Apps সেটিংস"
            else -> Settings.ACTION_SETTINGS to "ফোনের Settings"
        }
        val ok = safeStartActivity(context, Intent(action)) ||
            (action != Settings.ACTION_SETTINGS && safeStartActivity(context, Intent(Settings.ACTION_SETTINGS)))
        return if (ok) ActionExecutionResult(true, "$labelBn খোলা হয়েছে।", "settings_${target.lowercase()}")
        else ActionExecutionResult(false, "$labelBn খোলা যায়নি।")
    }

    fun performScreenControl(context: Context, rawTarget: String): ActionExecutionResult {
        val target = rawTarget.uppercase().trim()
        val canWrite = Settings.System.canWrite(context)
        if (canWrite) {
            return try {
                val cr = context.contentResolver
                val current = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
                val next = when {
                    target == "BRIGHTNESS_UP" -> (current + 45).coerceIn(10, 255)
                    target == "BRIGHTNESS_DOWN" -> (current - 45).coerceIn(10, 255)
                    target.startsWith("BRIGHTNESS_SET:") -> {
                        val pct = target.substringAfter(':').toIntOrNull()?.coerceIn(5, 100) ?: 50
                        ((pct / 100f) * 255f).toInt().coerceIn(10, 255)
                    }
                    else -> current
                }
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, next)
                val pctOut = ((next / 255f) * 100f).toInt()
                ActionExecutionResult(true, "স্ক্রিনের ব্রাইটনেস প্রায় $pctOut% এ পরিবর্তন করা হয়েছে।", "brightness_write")
            } catch (e: Exception) {
                Log.w(TAG, "Brightness update failed: ${e.message}")
                openSpecificSettings(context, "DISPLAY").copy(
                    ok = false,
                    messageBn = "ব্রাইটনেস সরাসরি পরিবর্তন করা যায়নি — Display সেটিংস খুলে দেওয়া হয়েছে।",
                )
            }
        }
        val opened = safeStartActivity(context, Intent(Settings.ACTION_DISPLAY_SETTINGS))
        return ActionExecutionResult(
            ok = false,
            messageBn = if (opened) {
                "Android নিরাপত্তা সীমার কারণে সরাসরি ব্রাইটনেস পরিবর্তনের অনুমতি নেই — Display ও Brightness সেটিংস খুলে দেওয়া হয়েছে।"
            } else {
                "ব্রাইটনেস পরিবর্তনের অনুমতি নেই এবং Display সেটিংস খোলা যায়নি।"
            },
            method = "brightness_restricted",
        )
    }

    fun performMediaControl(context: Context, action: String): ActionExecutionResult {
        return try {
            val am = context.getSystemService(AudioManager::class.java)
                ?: return ActionExecutionResult(false, "অডিও কন্ট্রোল সার্ভিস পাওয়া যায়নি।")
            val upper = action.uppercase().trim()
            if (upper.startsWith("VOLUME_SET:")) {
                val pct = upper.substringAfter(':').toIntOrNull()?.coerceIn(0, 100) ?: 50
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val targetVol = ((pct / 100f) * max).toInt().coerceIn(0, max)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, AudioManager.FLAG_SHOW_UI)
                return ActionExecutionResult(true, "মিডিয়া ভলিউম প্রায় $pct% ($targetVol/$max) এ সেট করা হয়েছে।", "audio_set")
            }
            when (upper) {
                "VOLUME_UP" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionResult(true, "ভলিউম বাড়ানো হয়েছে।", "audio_up")
                }
                "VOLUME_DOWN" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionResult(true, "ভলিউম কমানো হয়েছে।", "audio_down")
                }
                "MUTE" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionResult(true, "মিডিয়া সাউন্ড মিউট করা হয়েছে।", "audio_mute")
                }
                "UNMUTE" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionResult(true, "মিডিয়া সাউন্ড আনমিউট করা হয়েছে।", "audio_unmute")
                }
                "PLAY", "RESUME" -> {
                    sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
                    ActionExecutionResult(true, "সক্রিয় মিডিয়া প্লেয়ারে Play সিগন্যাল পাঠানো হয়েছে।", "media_play")
                }
                "PAUSE" -> {
                    sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
                    ActionExecutionResult(true, "সক্রিয় মিডিয়া প্লেয়ারে Pause সিগন্যাল পাঠানো হয়েছে।", "media_pause")
                }
                "STOP" -> {
                    sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_STOP)
                    ActionExecutionResult(true, "সক্রিয় মিডিয়া প্লেয়ারে Stop সিগন্যাল পাঠানো হয়েছে।", "media_stop")
                }
                "NEXT" -> {
                    sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_NEXT)
                    ActionExecutionResult(true, "পরবর্তী ট্র্যাক সিগন্যাল পাঠানো হয়েছে।", "media_next")
                }
                "PREVIOUS" -> {
                    sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                    ActionExecutionResult(true, "আগের ট্র্যাক সিগন্যাল পাঠানো হয়েছে।", "media_prev")
                }
                "FAST_FORWARD" -> {
                    sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
                    ActionExecutionResult(true, "ফাস্ট ফরওয়ার্ড সিগন্যাল পাঠানো হয়েছে।", "media_ff")
                }
                "REWIND" -> {
                    sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_REWIND)
                    ActionExecutionResult(true, "রিওয়াইন্ড সিগন্যাল পাঠানো হয়েছে।", "media_rw")
                }
                else -> ActionExecutionResult(false, "অজানা মিডিয়া কমান্ড।")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Media control failed: ${e.message}")
            ActionExecutionResult(false, "মিডিয়া কমান্ডটি সম্পন্ন করতে পারিনি।")
        }
    }

    private fun sendMediaKey(am: AudioManager, keyCode: Int) {
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    fun openContacts(context: Context): ActionExecutionResult {
        val ok = safeStartActivity(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS))
        return if (ok) ActionExecutionResult(true, "কন্টাক্টস অ্যাপ খোলা হয়েছে।", "contacts_intent")
        else launchApp(context, "contacts")
    }

    fun openMessages(context: Context): ActionExecutionResult {
        val ok = safeStartActivity(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)) ||
            safeStartActivity(context, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
        return if (ok) ActionExecutionResult(true, "মেসেজ অ্যাপ খোলা হয়েছে।", "messaging_intent")
        else ActionExecutionResult(false, "মেসেজ অ্যাপ খুঁজে পাইনি।")
    }

    fun openMusic(context: Context): ActionExecutionResult {
        val ok = safeStartActivity(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC))
        return if (ok) ActionExecutionResult(true, "মিউজিক অ্যাপ খোলা হয়েছে।", "music_intent")
        else ActionExecutionResult(false, "ডিভাইসে কোনো ডিফল্ট মিউজিক অ্যাপ পাওয়া যায়নি।", "no_music_app")
    }

    fun performWebSearch(context: Context, rawTarget: String): ActionExecutionResult {
        if (rawTarget.startsWith("youtube:")) {
            val q = rawTarget.removePrefix("youtube:").trim()
            val ytUri = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(q)}")
            val ok = safeStartActivity(context, Intent(Intent.ACTION_VIEW, ytUri))
            return if (ok) ActionExecutionResult(true, "ইউটিউবে “$q” খোঁজা হচ্ছে।", "youtube_search")
            else ActionExecutionResult(false, "ইউটিউব সার্চ খোলা যায়নি।")
        }
        val query = rawTarget.trim()
        val searchOk = safeStartActivity(
            context,
            Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query),
        ) || safeStartActivity(
            context,
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")),
        )
        return if (searchOk) ActionExecutionResult(true, "“$query” সার্চ খোলা হয়েছে।", "web_search")
        else ActionExecutionResult(false, "সার্চ সম্পন্ন করা যায়নি। ব্রাউজার বা ইন্টারনেট পরীক্ষা করুন।")
    }

    fun performGoBack(): ActionExecutionResult {
        if (!ShuvoAccessibilityService.isConnected.value) {
            return ActionExecutionResult(
                ok = false,
                messageBn = "অন্য অ্যাপে Back চালাতে Settings থেকে Shuvo Accessibility Service চালু করুন।",
                method = "needs_accessibility",
                needsAccessibilityGuide = true,
            )
        }
        val ok = ShuvoAccessibilityService.performBack()
        return if (ok) ActionExecutionResult(true, "পিছনে (Back) যাওয়া হয়েছে।", "a11y_back")
        else ActionExecutionResult(false, "Back কমান্ডটি সম্পন্ন করতে পারিনি।")
    }

    fun performGoHome(context: Context): ActionExecutionResult {
        if (ShuvoAccessibilityService.isConnected.value && ShuvoAccessibilityService.performHome()) {
            return ActionExecutionResult(true, "হোম স্ক্রিনে ফিরে যাওয়া হয়েছে।", "a11y_home")
        }
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ok = safeStartActivity(context, homeIntent)
        return if (ok) ActionExecutionResult(true, "হোম স্ক্রিনে ফিরে যাওয়া হয়েছে।", "home_intent")
        else ActionExecutionResult(false, "হোম স্ক্রিনে যাওয়া যায়নি।")
    }

    fun performSwitchApp(): ActionExecutionResult {
        if (!ShuvoAccessibilityService.isConnected.value) {
            return ActionExecutionResult(
                ok = false,
                messageBn = "রিসেন্ট অ্যাপ সুইচ করতে Settings থেকে Shuvo Accessibility Service চালু করুন।",
                method = "needs_accessibility",
                needsAccessibilityGuide = true,
            )
        }
        val ok = ShuvoAccessibilityService.performRecents()
        return if (ok) ActionExecutionResult(true, "সাম্প্রতিক অ্যাপ তালিকা খোলা হয়েছে।", "a11y_recents")
        else ActionExecutionResult(false, "অ্যাপ সুইচার খোলা যায়নি।")
    }

    fun performCloseApp(context: Context): ActionExecutionResult {
        val res = performGoHome(context)
        return if (res.ok) {
            res.copy(messageBn = "Android-এ সরাসরি অন্য অ্যাপ বন্ধ (force-stop) করার অনুমতি নেই — নিরাপদভাবে হোম স্ক্রিনে ফিরে যাওয়া হয়েছে।")
        } else res
    }

    fun performOpenNotifications(): ActionExecutionResult {
        if (!ShuvoAccessibilityService.isConnected.value) {
            return ActionExecutionResult(
                ok = false,
                messageBn = "নোটিফিকেশন প্যানেল খুলতে Settings থেকে Shuvo Accessibility Service চালু করুন।",
                method = "needs_accessibility",
                needsAccessibilityGuide = true,
            )
        }
        val ok = ShuvoAccessibilityService.performNotifications()
        return if (ok) ActionExecutionResult(true, "নোটিফিকেশন প্যানেল খোলা হয়েছে।", "a11y_notifications")
        else ActionExecutionResult(false, "নোটিফিকেশন প্যানেল খোলা যায়নি।")
    }

    fun performOpenQuickSettings(): ActionExecutionResult {
        if (!ShuvoAccessibilityService.isConnected.value) {
            return ActionExecutionResult(
                ok = false,
                messageBn = "কুইক সেটিংস খুলতে Settings থেকে Shuvo Accessibility Service চালু করুন।",
                method = "needs_accessibility",
                needsAccessibilityGuide = true,
            )
        }
        val ok = ShuvoAccessibilityService.performQuickSettings()
        return if (ok) ActionExecutionResult(true, "কুইক সেটিংস খোলা হয়েছে।", "a11y_quick_settings")
        else ActionExecutionResult(false, "কুইক সেটিংস খোলা যায়নি।")
    }

    @Volatile private var lastTorchEnabled: Boolean = false

    /**
     * Direct hardware torch control via CameraManager.setTorchMode (API 23+, requires NO CAMERA
     * runtime permission). Falls back to Quick Settings only when hardware flash is unavailable,
     * busy, or when user explicitly asks for flashlight settings.
     */
    fun performFlashlight(context: Context, modeHint: String = "TOGGLE"): ActionExecutionResult {
        if (modeHint.equals("SETTINGS", ignoreCase = true)) {
            return performOpenQuickSettings()
        }
        val targetOn = when (modeHint.uppercase()) {
            "ON" -> true
            "OFF" -> false
            else -> !lastTorchEnabled
        }
        return try {
            val cm = context.getSystemService(CameraManager::class.java)
                ?: return performOpenQuickSettings()
            val torchCameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (torchCameraId == null) {
                return ActionExecutionResult(
                    ok = false,
                    messageBn = "এই ডিভাইসে হার্ডওয়্যার ফ্ল্যাশলাইট পাওয়া যায়নি।",
                    method = "torch_unavailable",
                )
            }
            cm.setTorchMode(torchCameraId, targetOn)
            lastTorchEnabled = targetOn
            ActionExecutionResult(
                ok = true,
                messageBn = if (targetOn) "ফ্ল্যাশলাইট চালু করা হয়েছে।" else "ফ্ল্যাশলাইট বন্ধ করা হয়েছে।",
                method = "camera_manager_torch",
            )
        } catch (e: Exception) {
            Log.w("DeviceActionExecutor", "Direct torch control failed (${e.javaClass.simpleName}); falling back to Quick Settings")
            performOpenQuickSettings()
        }
    }

    fun performTakeScreenshot(): ActionExecutionResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return ActionExecutionResult(
                ok = false,
                messageBn = "Android 9 (API 28)-এর নিচের ফোনে ভয়েস দিয়ে স্ক্রিনশট সমর্থিত নয় — Power + Volume Down বোতাম ব্যবহার করুন।",
                method = "api_unsupported",
            )
        }
        if (!ShuvoAccessibilityService.isConnected.value) {
            return ActionExecutionResult(
                ok = false,
                messageBn = "ভয়েস দিয়ে স্ক্রিনশট নিতে Settings থেকে Shuvo Accessibility Service চালু করুন।",
                method = "needs_accessibility",
                needsAccessibilityGuide = true,
            )
        }
        val ok = ShuvoAccessibilityService.performScreenshot()
        return if (ok) ActionExecutionResult(true, "স্ক্রিনশট নেওয়ার নির্দেশ পাঠানো হয়েছে।", "a11y_screenshot")
        else ActionExecutionResult(false, "স্ক্রিনশট নেওয়া যায়নি — স্ক্রিনটি সিকিউর/ব্লকড কি না দেখুন।")
    }

    fun performLockScreen(): ActionExecutionResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return ActionExecutionResult(
                ok = false,
                messageBn = "Android 9-এর নিচে সফটওয়্যার লক সমর্থিত নয় — পাওয়ার বাটন ব্যবহার করুন।",
                method = "api_unsupported",
            )
        }
        if (!ShuvoAccessibilityService.isConnected.value) {
            return ActionExecutionResult(
                ok = false,
                messageBn = "স্ক্রিন লক করতে Settings থেকে Shuvo Accessibility Service চালু করুন।",
                method = "needs_accessibility",
                needsAccessibilityGuide = true,
            )
        }
        val ok = ShuvoAccessibilityService.performLockScreen()
        return if (ok) ActionExecutionResult(true, "স্ক্রিন লক করা হয়েছে।", "a11y_lock")
        else ActionExecutionResult(false, "স্ক্রিন লক করা যায়নি।")
    }

    fun openEmailApp(context: Context): ActionExecutionResult {
        val ok = safeStartActivity(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)) ||
            safeStartActivity(context, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")))
        return if (ok) ActionExecutionResult(true, "ইমেইল অ্যাপ খোলা হয়েছে।", "email_intent")
        else launchApp(context, "gmail")
    }

    fun openCalendarApp(context: Context): ActionExecutionResult {
        val ok = safeStartActivity(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)) ||
            safeStartActivity(context, Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()))
        return if (ok) ActionExecutionResult(true, "ক্যালেন্ডার অ্যাপ খোলা হয়েছে।", "calendar_intent")
        else launchApp(context, "calendar")
    }

    fun openFiles(context: Context, kind: String): ActionExecutionResult {
        val mime = when (kind.uppercase().trim()) {
            "PDF" -> "application/pdf"
            "WORD" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "EXCEL" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            else -> "*/*"
        }
        val docIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
        }
        val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
        }
        val ok = safeStartActivity(context, docIntent) || safeStartActivity(context, fallback)
        if (ok) {
            return ActionExecutionResult(
                ok = true,
                messageBn = if (kind.uppercase() == "ALL") "ফাইল ব্রাউজার খোলা হয়েছে।" else "$kind ফাইল বাছাই করতে ফাইল পিকার খোলা হয়েছে।",
                method = "saf_document_picker",
            )
        }
        return launchApp(context, "files")
    }

    fun openRecentCalls(context: Context): ActionExecutionResult {
        val callLogIntent = Intent(Intent.ACTION_VIEW).apply { type = "vnd.android.cursor.dir/calls" }
        val ok = safeStartActivity(context, callLogIntent)
        return if (ok) ActionExecutionResult(true, "সাম্প্রতিক কল তালিকা খোলা হয়েছে।", "call_log_intent")
        else if (openDialer(context, "")) ActionExecutionResult(true, "কল লগ সরাসরি খোলা যায়নি — ডায়ালার খুলে দেওয়া হয়েছে।", "dialer_fallback")
        else ActionExecutionResult(false, "ডায়ালার বা কল লগ খোলা যায়নি।")
    }

    fun openTimer(context: Context, seconds: Int, label: String): ActionExecutionResult {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 24 * 3600))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Shuvo Timer" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val ok = safeStartActivity(context, intent)
        return if (ok) ActionExecutionResult(true, "$label-এর টাইমার ক্লক অ্যাপে প্রস্তুত করা হয়েছে।", "timer_intent")
        else launchApp(context, "clock")
    }

    fun openStopwatch(context: Context): ActionExecutionResult {
        val ok = safeStartActivity(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))
        return if (ok) ActionExecutionResult(true, "ক্লক অ্যাপ খোলা হয়েছে — Stopwatch ট্যাবে যান।", "clock_alarms_intent")
        else launchApp(context, "clock")
    }

    fun openCalculator(context: Context): ActionExecutionResult {
        val ok = safeStartActivity(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR))
        return if (ok) ActionExecutionResult(true, "ক্যালকুলেটর অ্যাপ খোলা হয়েছে।", "calculator_intent")
        else launchApp(context, "calculator")
    }

    fun openMediaSearch(context: Context, query: String): ActionExecutionResult {
        val clean = query.trim()
        if (clean.isBlank()) return openMusic(context)
        val mediaIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, clean)
        }
        val ok = safeStartActivity(context, mediaIntent)
        return if (ok) ActionExecutionResult(true, "মিডিয়া প্লেয়ারে “$clean” খোঁজা হচ্ছে।", "media_search")
        else ActionExecutionResult(false, "কোনো মিডিয়া প্লেয়ার অ্যাপে “$clean” খোঁজার সুবিধা পাওয়া যায়নি।", "no_media_player")
    }

    fun openShareMediaPicker(context: Context, kind: String): ActionExecutionResult {
        val mime = when (kind.uppercase().trim()) {
            "PHOTO", "IMAGE" -> "image/*"
            "VIDEO" -> "video/*"
            else -> "*/*"
        }
        val pickIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
        }
        val ok = safeStartActivity(context, pickIntent)
        return if (ok) {
            ActionExecutionResult(
                ok = true,
                messageBn = "শেয়ার করার জন্য ${if (mime == "image/*") "ছবি" else "ফাইল"} বাছাই পিকার খোলা হয়েছে — আপনি নিজে যাচাই করে শেয়ার করবেন।",
                method = "share_picker",
            )
        } else {
            ActionExecutionResult(false, "শেয়ার করার জন্য ফাইল পিকার খোলা যায়নি।")
        }
    }

    fun readCurrentDateTimeBn(): ActionExecutionResult {
        val cal = java.util.Calendar.getInstance()
        val hour24 = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val minute = cal.get(java.util.Calendar.MINUTE)
        val hour12 = when (val h = hour24 % 12) { 0 -> 12; else -> h }
        val period = when (hour24) {
            in 4..11 -> "সকাল"
            in 12..15 -> "দুপুর"
            in 16..18 -> "বিকেল"
            in 19..20 -> "সন্ধ্যা"
            else -> "রাত"
        }
        val daysBn = listOf("রবিবার", "সোমবার", "মঙ্গলবার", "বুধবার", "বৃহস্পতিবার", "শুক্রবার", "শনিবার")
        val monthsBn = listOf("জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "মে", "জুন", "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর")
        val dayName = daysBn.getOrElse(cal.get(java.util.Calendar.DAY_OF_WEEK) - 1) { "" }
        val monthName = monthsBn.getOrElse(cal.get(java.util.Calendar.MONTH)) { "" }
        val dayNum = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val yearNum = cal.get(java.util.Calendar.YEAR)
        val msg = "এখন $period $hour12:${"%02d".format(minute)}। আজ $dayName, $dayNum $monthName $yearNum।"
        return ActionExecutionResult(true, msg, "local_clock")
    }

    private fun normalizeDialPhone(raw: String): String {
        val ascii = OfflineCommandParser.normalizeBengaliDigits(raw).trim()
        val hasLeadingPlus = ascii.startsWith("+")
        val digits = ascii.filter { it in '0'..'9' }
        return if (hasLeadingPlus && digits.isNotEmpty()) "+$digits" else digits
    }

    fun openDialer(context: Context, phoneOrQuery: String): Boolean = safeStartActivity(
        context,
        Intent(Intent.ACTION_DIAL).apply {
            val digits = normalizeDialPhone(phoneOrQuery)
            if (digits.length >= 3) data = Uri.parse("tel:$digits")
        }
    )

    fun openSmsComposer(context: Context, phone: String, message: String): Boolean = safeStartActivity(
        context,
        Intent(Intent.ACTION_SENDTO).apply {
            val digits = normalizeDialPhone(phone)
            data = Uri.parse("smsto:${Uri.encode(digits)}")
            putExtra("sms_body", message)
        }
    )

    fun openEmailDraft(context: Context, to: String, subject: String, body: String): Boolean = safeStartActivity(
        context,
        Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${Uri.encode(to)}")
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
    )

    fun openMaps(context: Context, destination: String): Boolean = safeStartActivity(
        context,
        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(destination)}"))
    )

    fun openAlarm(context: Context, timeText: String, label: String): Boolean {
        val parts = Regex("(\\d{1,2})[:.](\\d{2})").find(timeText)
        val hour = parts?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = parts?.groupValues?.getOrNull(2)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return safeStartActivity(
            context,
            Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Shuvo AI Reminder" })
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            }
        )
    }

    fun openCalendarEvent(context: Context, title: String, description: String): Boolean = safeStartActivity(
        context,
        Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.Events.DESCRIPTION, description)
        }
    )

    fun openPlayStoreUpdates(context: Context): Boolean = safeStartActivity(
        context,
        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps"))
    )

    fun openTtsSettings(context: Context): Boolean =
        safeStartActivity(context, Intent("com.android.settings.TTS_SETTINGS")) ||
            safeStartActivity(context, Intent(Settings.ACTION_SETTINGS))

    fun openSafeWebUrl(context: Context, url: String): Boolean {
        if (!ScamHeuristicEngine.isSafeWebUrl(url)) return false
        return safeStartActivity(context, Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())))
    }

    fun shareText(context: Context, text: String, title: String = "Share via Shuvo AI"): Boolean = safeStartActivity(
        context,
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            },
            title
        )
    )

    fun openBatterySaverSettings(context: Context): Boolean = safeStartActivity(
        context,
        Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
    )

    fun openAccessibilitySettings(context: Context): Boolean = safeStartActivity(
        context,
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    )

    fun openAppDetailsSettings(context: Context, packageName: String): Boolean = safeStartActivity(
        context,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
    )

    fun setFocusMode(context: Context, enable: Boolean): Pair<Boolean, String> {
        return try {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.isNotificationPolicyAccessGranted) {
                nm.setInterruptionFilter(
                    if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    else NotificationManager.INTERRUPTION_FILTER_ALL
                )
                true to if (enable) "ফোকাস মোড (DND) চালু হয়েছে।" else "ফোকাস মোড বন্ধ হয়েছে।"
            } else {
                safeStartActivity(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                false to "DND চালু করতে Notification Policy অনুমতি দিন (সেটিংস খোলা হয়েছে)।"
            }
        } catch (e: Exception) {
            Log.w(TAG, "Focus mode toggle failed: ${e.message}")
            false to "ফোকাস মোড পরিবর্তন করা যায়নি।"
        }
    }

    fun readBatteryTelemetry(context: Context): BatteryTelemetry {
        val bm = context.getSystemService(BatteryManager::class.java)
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: -1
        val charging = bm?.isCharging ?: false
        val rec = when {
            pct < 0 -> "ব্যাটারির তথ্য পড়া যায়নি।"
            pct <= 20 && !charging -> "ব্যাটারি কম ($pct%)! এখনই Battery Saver চালু ও ব্রাইটনেস কমানোর পরামর্শ দেওয়া হচ্ছে।"
            charging -> "ফোন চার্জ হচ্ছে ($pct%) — অটো অপটিমাইজেশন সক্রিয়।"
            else -> "ব্যাটারি ভালো অবস্থায় আছে ($pct%)।"
        }
        return BatteryTelemetry(percent = pct, isCharging = charging, recommendationBn = rec)
    }

    @SuppressLint("MissingPermission")
    fun readCoarseLocationText(context: Context): String? {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        return try {
            val lm = context.getSystemService(LocationManager::class.java) ?: return null
            val loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: return null
            "https://maps.google.com/?q=%.5f,%.5f".format(java.util.Locale.US, loc.latitude, loc.longitude)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Real PackageManager privacy auditor (Feature #55) using scoped <queries> launcher filter.
     */
    fun auditInstalledAppPermissions(context: Context): List<AppPermissionAuditItem> {
        val sensitive = setOf(
            Manifest.permission.CAMERA to "Camera",
            Manifest.permission.RECORD_AUDIO to "Mic",
            Manifest.permission.ACCESS_FINE_LOCATION to "Precise Location",
            Manifest.permission.ACCESS_COARSE_LOCATION to "Location",
            Manifest.permission.READ_CONTACTS to "Contacts",
            Manifest.permission.READ_SMS to "SMS",
        )
        return try {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
            resolved
                .map { it.activityInfo.packageName }
                .distinct()
                .mapNotNull { pkg ->
                    try {
                        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
                        } else {
                            @Suppress("DEPRECATION")
                            pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
                        }
                        val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
                        val matched = sensitive.mapNotNull { (perm, label) ->
                            if (perm in requested) label else null
                        }
                        if (matched.isEmpty()) null
                        else AppPermissionAuditItem(
                            appName = pkgInfo.applicationInfo?.let { pm.getApplicationLabel(it).toString() } ?: pkg,
                            packageName = pkg,
                            sensitivePermissions = matched
                        )
                    } catch (_: Exception) {
                        null
                    }
                }
                .sortedByDescending { it.sensitivePermissions.size }
                .take(30)
        } catch (e: Exception) {
            Log.w(TAG, "Permission audit failed: ${e.message}")
            emptyList()
        }
    }

    fun isNetworkAvailable(context: Context): Boolean = try {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Exception) {
        false
    }

    private fun safeStartActivity(context: Context, intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        Log.w(TAG, "Unable to launch intent ${intent.action}: ${e.message}")
        false
    }
}
