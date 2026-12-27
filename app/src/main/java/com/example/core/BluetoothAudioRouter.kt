package com.example.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

enum class BluetoothRouteMode(val labelBn: String) {
    PHONE_SPEAKER_OR_MIC("ফোন স্পিকার/মাইক"),
    BLUETOOTH_SCO_ACTIVE("Bluetooth SCO সক্রিয়"),
    BLUETOOTH_A2DP_OUTPUT_ONLY("Bluetooth A2DP (শুধু আউটপুট)"),
    BLUETOOTH_BLE_HEADSET("Bluetooth LE হেডসেট"),
    UNAVAILABLE("Bluetooth অডিও অনুপলব্ধ"),
}

data class BluetoothAudioRouteStatus(
    val mode: BluetoothRouteMode,
    val activeDeviceName: String = "",
    val scoSupported: Boolean = false,
    val a2dpConnected: Boolean = false,
    val routedByApp: Boolean = false,
    val oemLimitationBn: String = "",
    val routeSwitchCount: Int = 0,
    val fallbackTriggered: Boolean = false,
)

/**
 * Complete OEM-hardened Bluetooth SCO / A2DP / BLE headset audio router for voice sessions.
 *
 * Implements:
 * - API 31+ `AudioManager.setCommunicationDevice` / `clearCommunicationDevice`
 * - Legacy API < 31 `startBluetoothSco` / `stopBluetoothSco` + `ACTION_SCO_AUDIO_STATE_UPDATED`
 * - Live `AudioDeviceCallback` connect / disconnect / reconnect monitoring
 * - Automatic safe fallback to phone speaker/mic whenever a headset disconnects mid-session
 * - Deterministic pure transition helpers for software/unit failure-path testing
 */
class BluetoothAudioRouter(context: Context) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager: AudioManager? = try {
        appContext.getSystemService(AudioManager::class.java)
    } catch (_: Exception) {
        null
    }

    @Volatile
    private var routedCommunicationDevice: Boolean = false

    @Volatile
    private var routedLegacySco: Boolean = false

    @Volatile
    private var routeSwitchCount: Int = 0

    @Volatile
    private var monitorRegistered: Boolean = false

    @Volatile
    private var lastRouteStatus: BluetoothAudioRouteStatus? = null

    private var onRouteChangedCallback: ((BluetoothAudioRouteStatus) -> Unit)? = null
    private var deviceCallback: AudioDeviceCallback? = null
    private var scoReceiver: BroadcastReceiver? = null

    /**
     * Registers live AudioDeviceCallback (API 23+) and legacy SCO state broadcast receiver (API < 31)
     * so connect / disconnect / reconnect events automatically recover the voice audio route.
     */
    fun registerRouteMonitor(onRouteChanged: (BluetoothAudioRouteStatus) -> Unit) {
        onRouteChangedCallback = onRouteChanged
        if (monitorRegistered) return
        val am = audioManager ?: return

        try {
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    handleDeviceTopologyChange(wasAdded = true)
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    handleDeviceTopologyChange(wasAdded = false)
                }
            }
            deviceCallback = cb
            am.registerAudioDeviceCallback(cb, mainHandler)
        } catch (_: Exception) {
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            try {
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        if (intent?.action != AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) return
                        val state = intent.getIntExtra(
                            AudioManager.EXTRA_SCO_AUDIO_STATE,
                            AudioManager.SCO_AUDIO_STATE_DISCONNECTED,
                        )
                        if (state == AudioManager.SCO_AUDIO_STATE_DISCONNECTED && routedLegacySco) {
                            routedLegacySco = false
                            notifyRouteUpdate(fallbackTriggered = true)
                        } else if (state == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                            notifyRouteUpdate(fallbackTriggered = false)
                        }
                    }
                }
                scoReceiver = receiver
                ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            } catch (_: Exception) {
            }
        }
        monitorRegistered = true
    }

    fun unregisterRouteMonitor() {
        onRouteChangedCallback = null
        val am = audioManager
        if (am != null && deviceCallback != null) {
            try {
                am.unregisterAudioDeviceCallback(deviceCallback)
            } catch (_: Exception) {
            }
        }
        deviceCallback = null
        scoReceiver?.let { r ->
            try {
                appContext.unregisterReceiver(r)
            } catch (_: Exception) {
            }
        }
        scoReceiver = null
        monitorRegistered = false
    }

    private fun handleDeviceTopologyChange(wasAdded: Boolean) {
        val prev = lastRouteStatus
        var fallback = false
        val current = inspectRoute()
        if (!wasAdded && (routedCommunicationDevice || routedLegacySco) && !current.scoSupported) {
            // Active Bluetooth headset disconnected mid-session: cleanly fall back to phone mic!
            releaseVoiceRoute()
            fallback = true
        } else if (wasAdded && (routedCommunicationDevice || routedLegacySco) && current.scoSupported) {
            // Reconnected: re-apply communication route safely
            routeForVoiceSession()
        }
        if (prev?.mode != current.mode || fallback) {
            routeSwitchCount++
        }
        notifyRouteUpdate(fallbackTriggered = fallback)
    }

    private fun notifyRouteUpdate(fallbackTriggered: Boolean) {
        val updated = inspectRoute().copy(
            routeSwitchCount = routeSwitchCount,
            fallbackTriggered = fallbackTriggered,
        )
        lastRouteStatus = updated
        mainHandler.post { onRouteChangedCallback?.invoke(updated) }
    }

    fun inspectRoute(): BluetoothAudioRouteStatus {
        val am = audioManager ?: return BluetoothAudioRouteStatus(
            mode = BluetoothRouteMode.UNAVAILABLE,
            oemLimitationBn = "এই পরিবেশে AudioManager অনুপলব্ধ।",
            routeSwitchCount = routeSwitchCount,
        )
        return try {
            val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val scoInput = inputs.firstOrNull { isCommunicationBluetoothType(it.type) }
            val a2dpOut = outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
            val bleHeadset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
            } else {
                null
            }
            evaluateDeviceTypes(
                hasScoInput = scoInput != null,
                hasBleHeadset = bleHeadset != null,
                hasA2dpOutput = a2dpOut != null,
                deviceName = (bleHeadset?.productName ?: scoInput?.productName ?: a2dpOut?.productName)?.toString().orEmpty(),
                routedByApp = routedCommunicationDevice || routedLegacySco,
            ).copy(routeSwitchCount = routeSwitchCount)
        } catch (_: Exception) {
            BluetoothAudioRouteStatus(
                mode = BluetoothRouteMode.UNAVAILABLE,
                oemLimitationBn = "Bluetooth রাউট তথ্য পড়তে বাধা পাওয়া গেছে (অনুমতি বা OEM সীমাবদ্ধতা)।",
                routeSwitchCount = routeSwitchCount,
                fallbackTriggered = true,
            )
        }
    }

    /**
     * Routes microphone input to a connected Bluetooth SCO / BLE headset if available.
     * Falls back cleanly to the phone microphone when unavailable or rejected by OEM firmware.
     */
    fun routeForVoiceSession(): BluetoothAudioRouteStatus {
        val am = audioManager ?: return inspectRoute()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val target = am.availableCommunicationDevices.firstOrNull {
                    isCommunicationBluetoothType(it.type)
                }
                if (target != null) {
                    val ok = am.setCommunicationDevice(target)
                    routedCommunicationDevice = ok
                    if (ok) routeSwitchCount++
                    val status = BluetoothAudioRouteStatus(
                        mode = if (ok) {
                            if (target.type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                                BluetoothRouteMode.BLUETOOTH_BLE_HEADSET
                            } else {
                                BluetoothRouteMode.BLUETOOTH_SCO_ACTIVE
                            }
                        } else {
                            BluetoothRouteMode.PHONE_SPEAKER_OR_MIC
                        },
                        activeDeviceName = if (ok) target.productName?.toString().orEmpty() else "",
                        scoSupported = ok,
                        a2dpConnected = hasA2dpOutputSafe(am),
                        routedByApp = ok,
                        oemLimitationBn = if (ok) "" else "সিস্টেম Bluetooth কমিউনিকেশন ডিভাইস পরিবর্তন প্রত্যাখ্যান করেছে — ফোন মাইক্রোফোনে ফলোব্যাক করা হয়েছে।",
                        routeSwitchCount = routeSwitchCount,
                        fallbackTriggered = !ok,
                    )
                    lastRouteStatus = status
                    return status
                }
            } else {
                @Suppress("DEPRECATION")
                if (am.isBluetoothScoAvailableOffCall && hasScoInputSafe(am)) {
                    @Suppress("DEPRECATION")
                    am.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    am.isBluetoothScoOn = true
                    routedLegacySco = true
                    routeSwitchCount++
                    return inspectRoute().also { lastRouteStatus = it }
                }
            }
        } catch (_: Exception) {
            routedCommunicationDevice = false
            routedLegacySco = false
            routeSwitchCount++
            return BluetoothAudioRouteStatus(
                mode = BluetoothRouteMode.PHONE_SPEAKER_OR_MIC,
                oemLimitationBn = "Bluetooth হেডসেট রাউটিং ব্যর্থ — ফোন মাইক্রোফোনে ফলোব্যাক করা হয়েছে।",
                routeSwitchCount = routeSwitchCount,
                fallbackTriggered = true,
            ).also { lastRouteStatus = it }
        }
        return inspectRoute().also { lastRouteStatus = it }
    }

    fun releaseVoiceRoute() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (routedCommunicationDevice) {
                    am.clearCommunicationDevice()
                }
            } else if (routedLegacySco) {
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
            }
        } catch (_: Exception) {
        } finally {
            routedCommunicationDevice = false
            routedLegacySco = false
        }
    }

    private fun hasScoInputSafe(am: AudioManager): Boolean = try {
        am.getDevices(AudioManager.GET_DEVICES_INPUTS).any { isCommunicationBluetoothType(it.type) }
    } catch (_: Exception) {
        false
    }

    private fun hasA2dpOutputSafe(am: AudioManager): Boolean = try {
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
    } catch (_: Exception) {
        false
    }

    private fun isCommunicationBluetoothType(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    companion object {
        /**
         * Pure deterministic classifier used by both runtime routing and JVM unit tests.
         */
        fun evaluateDeviceTypes(
            hasScoInput: Boolean,
            hasBleHeadset: Boolean,
            hasA2dpOutput: Boolean,
            deviceName: String = "",
            routedByApp: Boolean = false,
        ): BluetoothAudioRouteStatus = when {
            hasBleHeadset -> BluetoothAudioRouteStatus(
                mode = BluetoothRouteMode.BLUETOOTH_BLE_HEADSET,
                activeDeviceName = deviceName,
                scoSupported = true,
                a2dpConnected = hasA2dpOutput,
                routedByApp = routedByApp,
                oemLimitationBn = "BLE হেডসেট সংযুক্ত; আসল অডিও ল্যাটেন্সি ও কোডেক সুইচিং ফিজিক্যাল ডিভাইসে যাচাইযোগ্য।",
            )
            hasScoInput -> BluetoothAudioRouteStatus(
                mode = BluetoothRouteMode.BLUETOOTH_SCO_ACTIVE,
                activeDeviceName = deviceName,
                scoSupported = true,
                a2dpConnected = hasA2dpOutput,
                routedByApp = routedByApp,
                oemLimitationBn = "SCO মাইক সংযুক্ত; কণ্ঠস্বর ও কাট-অফ টাইমিং ফিজিক্যাল ডিভাইসে যাচাইযোগ্য।",
            )
            hasA2dpOutput -> BluetoothAudioRouteStatus(
                mode = BluetoothRouteMode.BLUETOOTH_A2DP_OUTPUT_ONLY,
                activeDeviceName = deviceName,
                scoSupported = false,
                a2dpConnected = true,
                routedByApp = false,
                oemLimitationBn = "Bluetooth স্পিকার (A2DP) শুধু শোনার জন্য — মাইক্রোফোন ইনপুট ফোনের মাইক থেকে নেওয়া হবে।",
            )
            else -> BluetoothAudioRouteStatus(
                mode = BluetoothRouteMode.PHONE_SPEAKER_OR_MIC,
                activeDeviceName = "",
                scoSupported = false,
                a2dpConnected = false,
                routedByApp = false,
                oemLimitationBn = "",
            )
        }

        /**
         * Pure transition simulator covering connect -> disconnect -> fallback -> reconnect sequences
         * so failure paths are exhaustively verified on JVM without physical headsets.
         */
        fun simulateTransition(
            previous: BluetoothAudioRouteStatus,
            nextHasSco: Boolean,
            nextHasBle: Boolean,
            nextHasA2dp: Boolean,
            routeCallSucceeded: Boolean = true,
            deviceName: String = "",
        ): BluetoothAudioRouteStatus {
            val wantBtMic = nextHasSco || nextHasBle
            val fallback = (previous.routedByApp && !wantBtMic) || (wantBtMic && !routeCallSucceeded)
            val base = if (wantBtMic && !routeCallSucceeded) {
                BluetoothAudioRouteStatus(
                    mode = BluetoothRouteMode.PHONE_SPEAKER_OR_MIC,
                    activeDeviceName = "",
                    scoSupported = false,
                    a2dpConnected = nextHasA2dp,
                    routedByApp = false,
                    oemLimitationBn = "Bluetooth রাউট ব্যর্থ — নিরাপদে ফোন মাইক্রোফোনে ফলোব্যাক করা হয়েছে।",
                )
            } else {
                evaluateDeviceTypes(
                    hasScoInput = nextHasSco,
                    hasBleHeadset = nextHasBle,
                    hasA2dpOutput = nextHasA2dp,
                    deviceName = deviceName,
                    routedByApp = wantBtMic && routeCallSucceeded,
                )
            }
            val changed = previous.mode != base.mode || fallback
            return base.copy(
                routeSwitchCount = previous.routeSwitchCount + if (changed) 1 else 0,
                fallbackTriggered = fallback,
            )
        }
    }
}
