package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.AssistantMode
import com.example.core.BluetoothAudioRouter
import com.example.core.HandsFreeWakeSnapshot
import com.example.core.TwoStageWakeCoordinator
import com.example.data.LocalShuvoStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Policy-compliant, user-started Foreground Microphone Standby Service.
 *
 * - Strictly requires user start from foreground UI with RECORD_AUDIO granted.
 * - Shows a permanent transparent ongoing notification with explicit Speak & Stop buttons.
 * - Runs a low-power 16 kHz PCM AudioRecord VAD standby loop that persists beyond the 60s
 *   SpeechRecognizer session cap (10 / 20 / 30+ minutes idle where OS/OEM permits).
 * - Hands off to MainActivity's SpeechRecognizer session for actual "Hey Shuvo" / "হে শুভ"
 *   phrase verification and executes the Universal Voice AI Agent pipeline.
 * - Never hides the microphone indicator or runs covertly without user notification.
 */
class ShuvoHandsFreeWakeService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var bluetoothRouter: BluetoothAudioRouter? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        bluetoothRouter = BluetoothAudioRouter(applicationContext).also { router ->
            router.registerRouteMonitor { route ->
                coordinator.updateBluetoothRoute(route.mode)
                _snapshot.value = coordinator.currentSnapshot()
            }
            coordinator.updateBluetoothRoute(router.inspectRoute().mode)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopStandbyAndSelf("notification_or_user_stop")
                return START_NOT_STICKY
            }
            ACTION_PAUSE_FOR_STT -> {
                coordinator.onActiveSttStarted()
                releaseAudioRecord()
                updateNotification("Shuvo AI — আপনার কমান্ড শুনছে...")
                _snapshot.value = coordinator.currentSnapshot()
                return START_STICKY
            }
            ACTION_RESUME_AFTER_STT -> {
                coordinator.onActiveSttFinished()
                updateNotification("Shuvo AI স্ট্যান্ডবাই চালু — “Hey Shuvo” বলতে পারেন বা ট্যাপ করুন")
                _snapshot.value = coordinator.currentSnapshot()
                startCaptureLoopIfNeeded()
                return START_STICKY
            }
            ACTION_PAUSE_FOR_TTS -> {
                coordinator.onTtsStarted()
                releaseAudioRecord()
                _snapshot.value = coordinator.currentSnapshot()
                return START_STICKY
            }
            ACTION_RESUME_AFTER_TTS -> {
                coordinator.onTtsCompleted()
                _snapshot.value = coordinator.currentSnapshot()
                startCaptureLoopIfNeeded()
                return START_STICKY
            }
            else -> {
                val hasMic = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val mode = AssistantMode.fromRaw(LocalShuvoStore(this).getProfileSnapshot().assistantMode)
                if (!hasMic || mode != AssistantMode.AUTO) {
                    coordinator.startStandby(mode, hasMic)
                    _snapshot.value = coordinator.currentSnapshot()
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!promoteToForeground()) {
                    coordinator.recordAudioRecordFailure()
                    _snapshot.value = coordinator.currentSnapshot()
                    stopSelf()
                    return START_NOT_STICKY
                }
                coordinator.startStandby(mode, hasMicPermission = true)
                _snapshot.value = coordinator.currentSnapshot()
                startCaptureLoopIfNeeded()
                return START_STICKY
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ foreground service timeout safeguard — never crash or bypass OS limit
        stopStandbyAndSelf("android_fgs_timeout")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        captureJob?.cancel()
        releaseAudioRecord()
        bluetoothRouter?.unregisterRouteMonitor()
        bluetoothRouter?.releaseVoiceRoute()
        coordinator.stopStandby("service_destroyed")
        _snapshot.value = coordinator.currentSnapshot()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(): Boolean {
        val notification = buildNotification("Shuvo AI স্ট্যান্ডবাই চালু — “Hey Shuvo” বলতে পারেন বা ট্যাপ করুন")
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startCaptureLoopIfNeeded() {
        if (captureJob?.isActive == true) return
        captureJob = serviceScope.launch {
            val bufferSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(FRAME_SAMPLES * 2)

            while (isActive && coordinator.currentSnapshot().running) {
                val state = coordinator.currentSnapshot().state
                if (state != com.example.core.HandsFreeWakeState.STANDBY_LISTENING_VAD) {
                    releaseAudioRecord()
                    delay(120L)
                    continue
                }
                val hasMic = ContextCompat.checkSelfPermission(
                    this@ShuvoHandsFreeWakeService,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasMic) {
                    stopStandbyAndSelf("mic_permission_revoked")
                    break
                }

                val recorder = audioRecord ?: try {
                    bluetoothRouter?.routeForVoiceSession()
                    AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        SAMPLE_RATE_HZ,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize,
                    ).also {
                        if (it.state == AudioRecord.STATE_INITIALIZED) {
                            it.startRecording()
                            audioRecord = it
                        } else {
                            it.release()
                            coordinator.recordAudioRecordFailure()
                            _snapshot.value = coordinator.currentSnapshot()
                            stopSelf()
                            return@launch
                        }
                    }
                } catch (_: Exception) {
                    coordinator.recordAudioRecordFailure()
                    _snapshot.value = coordinator.currentSnapshot()
                    stopSelf()
                    return@launch
                }

                val frame = ShortArray(FRAME_SAMPLES)
                val read = try {
                    recorder.read(frame, 0, FRAME_SAMPLES)
                } catch (_: Exception) {
                    -1
                }
                if (read > 0) {
                    val token = coordinator.onPcmFrame(frame, read)
                    _snapshot.value = coordinator.currentSnapshot()
                    if (token != null) {
                        // Release AudioRecord immediately so SpeechRecognizer gets exclusive mic access
                        releaseAudioRecord()
                        dispatchWakeHandoff(token)
                    }
                } else {
                    delay(60L)
                }
            }
        }
    }

    private fun dispatchWakeHandoff(token: Long) {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_SHUVO_VOICE
            putExtra(EXTRA_WAKE_HANDOFF_TOKEN, token)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            // If Android restricts background activity launch, post an actionable heads-up wake notification
            updateNotification("কথা শনাক্ত হয়েছে — কমান্ড দিতে এখানে ট্যাপ করুন।")
        }
    }

    private fun releaseAudioRecord() {
        audioRecord?.let { rec ->
            try { rec.stop() } catch (_: Exception) {}
            try { rec.release() } catch (_: Exception) {}
        }
        audioRecord = null
    }

    private fun stopStandbyAndSelf(reason: String) {
        captureJob?.cancel()
        releaseAudioRecord()
        bluetoothRouter?.releaseVoiceRoute()
        coordinator.stopStandby(reason)
        _snapshot.value = coordinator.currentSnapshot()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Shuvo AI Hands-Free Voice Standby",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "দৃশ্যমান নোটিফিকেশনসহ ভয়েস স্ট্যান্ডবাই চালু থাকলে এটি দেখানো হয়।"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_SHUVO_VOICE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openPi = PendingIntent.getActivity(
            this, 501, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, ShuvoHandsFreeWakeService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this, 502, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_mic)
            .setContentTitle("Shuvo AI Hands-Free চালু")
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_tile_mic, "কথা বলুন", openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "বন্ধ করুন", stopPi)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    companion object {
        const val CHANNEL_ID = "shuvo_hands_free_wake"
        const val NOTIFICATION_ID = 4401
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SAMPLES = 1_600 // 100 ms per frame @ 16 kHz

        const val ACTION_START = "com.aistudio.shuvoai.action.WAKE_START"
        const val ACTION_STOP = "com.aistudio.shuvoai.action.WAKE_STOP"
        const val ACTION_PAUSE_FOR_STT = "com.aistudio.shuvoai.action.WAKE_PAUSE_STT"
        const val ACTION_RESUME_AFTER_STT = "com.aistudio.shuvoai.action.WAKE_RESUME_STT"
        const val ACTION_PAUSE_FOR_TTS = "com.aistudio.shuvoai.action.WAKE_PAUSE_TTS"
        const val ACTION_RESUME_AFTER_TTS = "com.aistudio.shuvoai.action.WAKE_RESUME_TTS"
        const val EXTRA_WAKE_HANDOFF_TOKEN = "extra_wake_handoff_token"

        val coordinator = TwoStageWakeCoordinator()
        private val _snapshot = MutableStateFlow(HandsFreeWakeSnapshot())
        val snapshot: StateFlow<HandsFreeWakeSnapshot> = _snapshot.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, ShuvoHandsFreeWakeService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendControl(context: Context, action: String) {
            if (!_snapshot.value.running && action != ACTION_START) return
            val intent = Intent(context, ShuvoHandsFreeWakeService::class.java).apply { this.action = action }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ShuvoHandsFreeWakeService::class.java).apply { action = ACTION_STOP }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                context.stopService(Intent(context, ShuvoHandsFreeWakeService::class.java))
            }
        }
    }
}
