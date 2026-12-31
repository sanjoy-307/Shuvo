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
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.AcousticVoiceActivityDetector
import com.example.core.AssistantMode
import com.example.core.BluetoothAudioRouter
import com.example.core.CircularPcmPreRollBuffer
import com.example.core.HandsFreeDiagnosticTelemetry
import com.example.core.HandsFreeWakeSnapshot
import com.example.core.PreRollDeliveryMode
import com.example.core.TwoStageWakeCoordinator
import com.example.core.WakeDetectorType
import com.example.core.WakePreRollHandoffStore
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
    private val audioLock = Any()
    @Volatile private var pausedForExternalAudio: Boolean = false
    @Volatile private var useFallbackMicSource: Boolean = false
    @Volatile private var serviceStartedElapsedMs: Long = 0L
    private val micActiveLatch = java.util.concurrent.atomic.AtomicBoolean(false)
    private var captureJob: Job? = null
    private var handoffWatchdogJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var bluetoothRouter: BluetoothAudioRouter? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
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
        val action = intent?.action
        val incomingSeq = intent?.getLongExtra(EXTRA_CONTROL_SEQ, -1L) ?: -1L
        if (incomingSeq >= 0L && incomingSeq < controlSeq.get()) {
            // Drop stale out-of-order PAUSE/RESUME intents delivered late by OS
            return START_STICKY
        }
        when (action) {
            ACTION_STOP -> {
                controlSeq.incrementAndGet()
                stopStandbyAndSelf("notification_or_user_stop")
                return START_NOT_STICKY
            }
            ACTION_PAUSE_FOR_STT -> {
                handoffWatchdogJob?.cancel()
                pausedForExternalAudio = true
                coordinator.onActiveSttStarted()
                releaseAudioRecord()
                updateNotification("Shuvo AI — আপনার কমান্ড শুনছে...")
                _snapshot.value = coordinator.currentSnapshot()
                return START_STICKY
            }
            ACTION_RESUME_AFTER_STT -> {
                if (coordinator.currentSnapshot().state == com.example.core.HandsFreeWakeState.PAUSED_FOR_TTS) {
                    return START_STICKY
                }
                pausedForExternalAudio = false
                coordinator.onActiveSttFinished()
                updateNotification("Shuvo AI স্ট্যান্ডবাই চালু — “Hey Shuvo” বলতে পারেন বা ট্যাপ করুন")
                _snapshot.value = coordinator.currentSnapshot()
                startCaptureLoopIfNeeded()
                return START_STICKY
            }
            ACTION_PAUSE_FOR_TTS -> {
                pausedForExternalAudio = true
                preRollBuffer.clear()
                coordinator.onTtsStarted()
                releaseAudioRecord()
                _snapshot.value = coordinator.currentSnapshot()
                return START_STICKY
            }
            ACTION_RESUME_AFTER_TTS -> {
                if (coordinator.currentSnapshot().state == com.example.core.HandsFreeWakeState.PAUSED_FOR_ACTIVE_STT) {
                    return START_STICKY
                }
                pausedForExternalAudio = false
                coordinator.onTtsCompleted()
                _snapshot.value = coordinator.currentSnapshot()
                startCaptureLoopIfNeeded()
                return START_STICKY
            }
            else -> {
                val isStickyRestart = intent == null
                if (isStickyRestart) {
                    updateTelemetry {
                        it.copy(
                            serviceRestartCount = it.serviceRestartCount + 1,
                            lastStartSource = "sticky_os_restart",
                        )
                    }
                } else {
                    updateTelemetry { it.copy(lastStartSource = "user_start") }
                }
                val hasMic = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val mode = AssistantMode.fromRaw(LocalShuvoStore(this).getProfileSnapshot().assistantMode)
                if (!hasMic || mode != AssistantMode.AUTO) {
                    coordinator.startStandby(mode, hasMic)
                    updateTelemetry {
                        it.copy(
                            lastStopReasonDetail = if (!hasMic) "mic_permission_missing" else "manual_mode_disallows_standby",
                            wakeLockHeld = false,
                        )
                    }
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
                serviceStartedElapsedMs = SystemClock.elapsedRealtime()
                acquirePartialWakeLock()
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
        pausedForExternalAudio = true
        handoffWatchdogJob?.cancel()
        captureJob?.cancel()
        preRollBuffer.clear()
        preRollHandoffStore.clear()
        releaseAudioRecord()
        releasePartialWakeLock()
        bluetoothRouter?.unregisterRouteMonitor()
        bluetoothRouter?.releaseVoiceRoute()
        coordinator.stopStandby("service_destroyed")
        updateTelemetry {
            it.copy(
                wakeLockHeld = false,
                lastStopReasonDetail = it.lastStopReasonDetail.ifBlank { "service_destroyed" },
            )
        }
        _snapshot.value = coordinator.currentSnapshot()
        if (activeInstance === this) activeInstance = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun acquirePartialWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java) ?: return
            val wl = wakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "ShuvoAI:HandsFreeStandbyVad",
            ).apply {
                setReferenceCounted(false)
                wakeLock = this
            }
            if (!wl.isHeld) {
                // Bounded 1-hour timeout prevents stuck wake lock if process stalls
                wl.acquire(WAKE_LOCK_TIMEOUT_MS)
            }
            updateTelemetry { it.copy(wakeLockHeld = wl.isHeld) }
        } catch (_: Exception) {
            updateTelemetry { it.copy(wakeLockHeld = false) }
        }
    }

    private fun releasePartialWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        } finally {
            updateTelemetry { it.copy(wakeLockHeld = false) }
        }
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
        } catch (e: Exception) {
            val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is android.app.ForegroundServiceStartNotAllowedException
            ) {
                "fgs_start_not_allowed_by_os"
            } else {
                "fgs_promote_err_${e.javaClass.simpleName}"
            }
            updateTelemetry { it.copy(lastStopReasonDetail = detail, wakeLockHeld = false) }
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startCaptureLoopIfNeeded() {
        if (captureJob?.isActive == true) return
        captureJob = serviceScope.launch {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            val bufferSize = (minBuf.coerceAtLeast(FRAME_SAMPLES * 2) * 2).coerceAtLeast(FRAME_SAMPLES * 4)

            var consecutiveReadErrors = 0
            var consecutiveAllZeroFrames = 0
            var lastTelemetryEmitMs = 0L
            while (isActive && coordinator.currentSnapshot().running) {
                val nowElapsed = SystemClock.elapsedRealtime()
                if (nowElapsed - lastTelemetryEmitMs >= 1_000L) {
                    lastTelemetryEmitMs = nowElapsed
                    val uptime = if (serviceStartedElapsedMs > 0L) (nowElapsed - serviceStartedElapsedMs).coerceAtLeast(0L) else 0L
                    // Refresh bounded WakeLock if running >50m so 60+ min soak remains alive
                    if (uptime > 0L && uptime % (50L * 60_000L) < 2_000L && wakeLock?.isHeld != true) {
                        acquirePartialWakeLock()
                    }
                    updateTelemetry {
                        it.copy(
                            sessionUptimeMs = uptime,
                            lastVadRms = vadSpotter.lastMeasuredRms,
                            wakeLockHeld = wakeLock?.isHeld == true,
                            activeMicSource = if (useFallbackMicSource) "MIC" else "VOICE_RECOGNITION",
                        )
                    }
                }
                val state = coordinator.currentSnapshot().state
                if (pausedForExternalAudio || state != com.example.core.HandsFreeWakeState.STANDBY_LISTENING_VAD) {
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

                val recorder: AudioRecord = synchronized(audioLock) {
                    if (pausedForExternalAudio || !coordinator.currentSnapshot().running) {
                        releaseAudioRecordLocked()
                        null
                    } else {
                        audioRecord ?: try {
                            val source = if (useFallbackMicSource) {
                                MediaRecorder.AudioSource.MIC
                            } else {
                                MediaRecorder.AudioSource.VOICE_RECOGNITION
                            }
                            val created = AudioRecord(
                                source,
                                SAMPLE_RATE_HZ,
                                AudioFormat.CHANNEL_IN_MONO,
                                AudioFormat.ENCODING_PCM_16BIT,
                                bufferSize,
                            )
                            if (pausedForExternalAudio) {
                                created.release()
                                null
                            } else if (created.state == AudioRecord.STATE_INITIALIZED) {
                                created.startRecording()
                                audioRecord = created
                                updateTelemetry {
                                    it.copy(activeMicSource = if (useFallbackMicSource) "MIC" else "VOICE_RECOGNITION")
                                }
                                created
                            } else {
                                created.release()
                                if (!useFallbackMicSource) {
                                    useFallbackMicSource = true
                                    updateTelemetry { it.copy(micSourceSwitchCount = it.micSourceSwitchCount + 1, activeMicSource = "MIC") }
                                }
                                null
                            }
                        } catch (_: Exception) {
                            if (!useFallbackMicSource) {
                                useFallbackMicSource = true
                                updateTelemetry { it.copy(micSourceSwitchCount = it.micSourceSwitchCount + 1, activeMicSource = "MIC") }
                            }
                            null
                        }
                    }
                } ?: run {
                    if (pausedForExternalAudio) {
                        delay(120L)
                    } else {
                        consecutiveReadErrors++
                        updateTelemetry { it.copy(readErrorCount = it.readErrorCount + 1) }
                        if (consecutiveReadErrors >= MAX_INIT_RETRIES) {
                            updateTelemetry { it.copy(lastStopReasonDetail = "audio_record_init_failed_after_fallback") }
                            coordinator.recordAudioRecordFailure()
                            _snapshot.value = coordinator.currentSnapshot()
                            releasePartialWakeLock()
                            stopSelf()
                            return@launch
                        }
                        val backoffMs = (250L * consecutiveReadErrors).coerceAtMost(1_500L)
                        delay(backoffMs)
                    }
                    continue
                }

                val frame = ShortArray(FRAME_SAMPLES)
                val read = try {
                    if (pausedForExternalAudio) {
                        -1
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        micActiveLatch.set(true)
                        try {
                            recorder.read(frame, 0, FRAME_SAMPLES, AudioRecord.READ_NON_BLOCKING)
                        } finally {
                            micActiveLatch.set(false)
                        }
                    } else {
                        micActiveLatch.set(true)
                        try {
                            recorder.read(frame, 0, FRAME_SAMPLES)
                        } finally {
                            micActiveLatch.set(false)
                        }
                    }
                } catch (_: Exception) {
                    micActiveLatch.set(false)
                    -1
                }
                if (read == 0 && !pausedForExternalAudio) {
                    delay(15L)
                    continue
                }
                if (read > 0 && !pausedForExternalAudio) {
                    consecutiveReadErrors = 0
                    val hasAnySignal = (0 until read).any { frame[it] != 0.toShort() }
                    if (!hasAnySignal) {
                        consecutiveAllZeroFrames++
                        updateTelemetry {
                            it.copy(
                                totalFramesProcessed = it.totalFramesProcessed + 1L,
                                allZeroFrameCount = it.allZeroFrameCount + 1L,
                            )
                        }
                        if (consecutiveAllZeroFrames >= 12 && !useFallbackMicSource) {
                            // Some OEM ROMs mute VOICE_RECOGNITION in background; switch once to MIC source
                            useFallbackMicSource = true
                            consecutiveAllZeroFrames = 0
                            updateTelemetry {
                                it.copy(
                                    micSourceSwitchCount = it.micSourceSwitchCount + 1,
                                    activeMicSource = "MIC",
                                )
                            }
                            releaseAudioRecord()
                            delay(150L)
                            continue
                        }
                    } else {
                        consecutiveAllZeroFrames = 0
                        updateTelemetry { it.copy(totalFramesProcessed = it.totalFramesProcessed + 1L) }
                    }
                    preRollBuffer.write(frame, read)
                    val token = coordinator.onPcmFrame(frame, read)
                    if (token != null) {
                        val wakeDetectedElapsedMs = SystemClock.elapsedRealtime()
                        val preRollMs = preRollBuffer.bufferedDurationMs()
                        val preRollDropped = preRollBuffer.totalDroppedSamples()
                        val pcmBytes = preRollBuffer.drainPcm16LeBytes()
                        preRollHandoffStore.store(
                            token = token,
                            capturedAtElapsedMs = wakeDetectedElapsedMs,
                            sampleRateHz = SAMPLE_RATE_HZ,
                            durationMs = preRollMs,
                            droppedSamples = preRollDropped,
                            pcm16LeBytes = pcmBytes,
                            deliveryMode = PreRollDeliveryMode.IN_MEMORY_SNAPSHOT_ONLY,
                        )
                        updateTelemetry {
                            it.copy(
                                wakeDetectorType = WakeDetectorType.ENERGY_VAD_CANDIDATE_ONLY.labelEn,
                                lastPreRollMs = preRollMs,
                                lastPreRollDroppedSamples = preRollDropped,
                                lastPreRollDeliveryMode = PreRollDeliveryMode.IN_MEMORY_SNAPSHOT_ONLY.code,
                                lastWakeDetectedElapsedMs = wakeDetectedElapsedMs,
                            )
                        }
                        _snapshot.value = coordinator.currentSnapshot().copy(
                            detectorType = WakeDetectorType.ENERGY_VAD_CANDIDATE_ONLY,
                            lastPreRollDurationMs = preRollMs,
                            lastPreRollDroppedSamples = preRollDropped,
                            lastWakeHandoffElapsedMs = wakeDetectedElapsedMs,
                        )
                        // Release AudioRecord immediately so SpeechRecognizer gets exclusive mic access
                        pausedForExternalAudio = true
                        releaseAudioRecord()
                        dispatchWakeHandoff(token, wakeDetectedElapsedMs, preRollMs)
                    } else {
                        _snapshot.value = coordinator.currentSnapshot()
                    }
                } else {
                    if (pausedForExternalAudio) {
                        releaseAudioRecord()
                        delay(120L)
                    } else {
                        consecutiveReadErrors++
                        updateTelemetry { it.copy(readErrorCount = it.readErrorCount + 1) }
                        if (consecutiveReadErrors >= 8) {
                            releaseAudioRecord()
                            if (!useFallbackMicSource) {
                                useFallbackMicSource = true
                                updateTelemetry {
                                    it.copy(
                                        micSourceSwitchCount = it.micSourceSwitchCount + 1,
                                        activeMicSource = "MIC",
                                    )
                                }
                            }
                            consecutiveReadErrors = 0
                            delay(400L)
                        } else {
                            delay(80L)
                        }
                    }
                }
            }
        }
    }

    private fun dispatchWakeHandoff(token: Long, wakeDetectedElapsedMs: Long, preRollMs: Long) {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_SHUVO_VOICE
            putExtra(EXTRA_WAKE_HANDOFF_TOKEN, token)
            putExtra(EXTRA_WAKE_DETECTED_ELAPSED_MS, wakeDetectedElapsedMs)
            putExtra(EXTRA_PRE_ROLL_MS, preRollMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pm = getSystemService(android.os.PowerManager::class.java)
        val km = getSystemService(android.app.KeyguardManager::class.java)
        val screenInteractive = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        if (!screenInteractive || locked) {
            val exactReason = when {
                !screenInteractive && locked -> "screen_off_and_keyguard_locked"
                !screenInteractive -> "screen_off_not_interactive"
                else -> "keyguard_locked_bal_restricted"
            }
            updateTelemetry { it.copy(lastWakeDispatchReason = exactReason) }
            postWakeHeadsUpNotification(intent)
        } else {
            try {
                startActivity(intent)
                updateTelemetry { it.copy(lastWakeDispatchReason = "activity_launched_direct") }
            } catch (e: Exception) {
                // Respect Android BAL restrictions honestly via actionable wake notification
                val exactReason = "android_bal_restriction_${e.javaClass.simpleName}"
                updateTelemetry { it.copy(lastWakeDispatchReason = exactReason) }
                postWakeHeadsUpNotification(intent)
            }
        }
        // Anti-deadlock watchdog: if MainActivity never confirms STT start within 6s, auto-resume VAD standby
        handoffWatchdogJob?.cancel()
        handoffWatchdogJob = serviceScope.launch {
            delay(HANDOFF_TIMEOUT_MS)
            if (coordinator.handoffTimedOut(token)) {
                preRollHandoffStore.clearIfToken(token)
                pausedForExternalAudio = false
                updateTelemetry { it.copy(handoffTimeoutCount = it.handoffTimeoutCount + 1) }
                _snapshot.value = coordinator.currentSnapshot()
                updateNotification("Shuvo AI স্ট্যান্ডবাই চালু — “Hey Shuvo” বলতে পারেন বা ট্যাপ করুন")
                startCaptureLoopIfNeeded()
            }
        }
    }

    private fun postWakeHeadsUpNotification(openIntent: Intent) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val openPi = PendingIntent.getActivity(
            this, 503, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(this, WAKE_ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_mic)
            .setContentTitle("কথা শনাক্ত হয়েছে — Shuvo AI")
            .setContentText("কমান্ড দিতে এখানে ট্যাপ করুন।")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build()
        try {
            nm.notify(WAKE_ALERT_NOTIFICATION_ID, notif)
        } catch (_: Exception) {}
    }

    private fun pauseAndReleaseSync(): Boolean {
        handoffWatchdogJob?.cancel()
        pausedForExternalAudio = true
        coordinator.onActiveSttStarted()
        // Wait briefly (non-blocking spin <= 60ms) for any READ_NON_BLOCKING frame read to exit
        // before stopping/releasing AudioRecord so AudioFlinger never races or deadlocks.
        val waitStart = SystemClock.elapsedRealtime()
        while (micActiveLatch.get() && SystemClock.elapsedRealtime() - waitStart < 60L) {
            try { Thread.sleep(4L) } catch (_: InterruptedException) { break }
        }
        val hadRecorder = synchronized(audioLock) {
            val held = audioRecord != null
            releaseAudioRecordLocked()
            held
        }
        _snapshot.value = coordinator.currentSnapshot()
        return hadRecorder
    }

    private fun releaseAudioRecord() {
        synchronized(audioLock) {
            releaseAudioRecordLocked()
        }
    }

    private fun releaseAudioRecordLocked() {
        audioRecord?.let { rec ->
            try { rec.stop() } catch (_: Exception) {}
            try { rec.release() } catch (_: Exception) {}
        }
        audioRecord = null
    }

    private fun stopStandbyAndSelf(reason: String) {
        pausedForExternalAudio = true
        handoffWatchdogJob?.cancel()
        captureJob?.cancel()
        preRollBuffer.clear()
        preRollHandoffStore.clear()
        releaseAudioRecord()
        releasePartialWakeLock()
        bluetoothRouter?.releaseVoiceRoute()
        coordinator.stopStandby(reason)
        updateTelemetry { it.copy(lastStopReasonDetail = reason, wakeLockHeld = false) }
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
            val wakeChannel = NotificationChannel(
                WAKE_ALERT_CHANNEL_ID,
                "Shuvo AI Wake Prompt",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "স্ক্রিন লক বা ব্যাকগ্রাউন্ডে কথা শনাক্ত হলে কমান্ড দেওয়ার নোটিফিকেশন দেখায়।"
                setShowBadge(true)
            }
            nm.createNotificationChannel(wakeChannel)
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
        const val WAKE_ALERT_CHANNEL_ID = "shuvo_wake_prompt_high"
        const val NOTIFICATION_ID = 4401
        const val WAKE_ALERT_NOTIFICATION_ID = 4402
        const val HANDOFF_TIMEOUT_MS = 6_000L
        const val WAKE_LOCK_TIMEOUT_MS = 60L * 60_000L
        const val MAX_INIT_RETRIES = 10
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SAMPLES = 1_600 // 100 ms per frame @ 16 kHz
        const val PRE_ROLL_MAX_SAMPLES = CircularPcmPreRollBuffer.DEFAULT_MAX_SAMPLES // 1.5s = 48 KB RAM

        const val ACTION_START = "com.aistudio.shuvoai.action.WAKE_START"
        const val ACTION_STOP = "com.aistudio.shuvoai.action.WAKE_STOP"
        const val ACTION_PAUSE_FOR_STT = "com.aistudio.shuvoai.action.WAKE_PAUSE_STT"
        const val ACTION_RESUME_AFTER_STT = "com.aistudio.shuvoai.action.WAKE_RESUME_STT"
        const val ACTION_PAUSE_FOR_TTS = "com.aistudio.shuvoai.action.WAKE_PAUSE_TTS"
        const val ACTION_RESUME_AFTER_TTS = "com.aistudio.shuvoai.action.WAKE_RESUME_TTS"
        const val EXTRA_WAKE_HANDOFF_TOKEN = "extra_wake_handoff_token"
        const val EXTRA_WAKE_DETECTED_ELAPSED_MS = "extra_wake_detected_elapsed_ms"
        const val EXTRA_PRE_ROLL_MS = "extra_pre_roll_ms"
        const val EXTRA_CONTROL_SEQ = "extra_wake_control_seq"

        private val controlSeq = java.util.concurrent.atomic.AtomicLong(0L)
        val preRollBuffer = CircularPcmPreRollBuffer(
            sampleRateHz = SAMPLE_RATE_HZ,
            maxSamples = PRE_ROLL_MAX_SAMPLES,
        )
        val preRollHandoffStore = WakePreRollHandoffStore(ttlMs = HANDOFF_TIMEOUT_MS)
        val vadSpotter = AcousticVoiceActivityDetector()
        val coordinator = TwoStageWakeCoordinator(spotter = vadSpotter)
        private val _snapshot = MutableStateFlow(HandsFreeWakeSnapshot())
        val snapshot: StateFlow<HandsFreeWakeSnapshot> = _snapshot.asStateFlow()
        private val _telemetry = MutableStateFlow(HandsFreeDiagnosticTelemetry())
        val telemetry: StateFlow<HandsFreeDiagnosticTelemetry> = _telemetry.asStateFlow()
        @Volatile private var activeInstance: ShuvoHandsFreeWakeService? = null

        private fun updateTelemetry(transform: (HandsFreeDiagnosticTelemetry) -> HandsFreeDiagnosticTelemetry) {
            _telemetry.value = transform(_telemetry.value)
        }

        /**
         * Synchronously pauses and releases the standby AudioRecord BEFORE SpeechRecognizer
         * opens the hardware microphone. Returns true if AudioRecord was actively held.
         * No longer sends a redundant delayed ACTION_PAUSE_FOR_STT when the live instance
         * already released the mic synchronously (prevents stale out-of-order pause races).
         */
        fun pauseImmediatelyForStt(context: Context): Boolean {
            controlSeq.incrementAndGet()
            val instance = activeInstance
            if (instance != null) {
                return instance.pauseAndReleaseSync()
            }
            if (_snapshot.value.running) {
                sendControl(context, ACTION_PAUSE_FOR_STT)
            }
            return false
        }

        fun start(context: Context) {
            val seq = controlSeq.incrementAndGet()
            val intent = Intent(context, ShuvoHandsFreeWakeService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CONTROL_SEQ, seq)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendControl(context: Context, action: String) {
            if (!_snapshot.value.running && action != ACTION_START) return
            val seq = controlSeq.incrementAndGet()
            val intent = Intent(context, ShuvoHandsFreeWakeService::class.java).apply {
                this.action = action
                putExtra(EXTRA_CONTROL_SEQ, seq)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            val seq = controlSeq.incrementAndGet()
            val intent = Intent(context, ShuvoHandsFreeWakeService::class.java).apply {
                action = ACTION_STOP
                putExtra(EXTRA_CONTROL_SEQ, seq)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                context.stopService(Intent(context, ShuvoHandsFreeWakeService::class.java))
            }
        }
    }
}
