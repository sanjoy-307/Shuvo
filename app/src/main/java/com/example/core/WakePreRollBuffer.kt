package com.example.core

import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import java.io.IOException

/**
 * Honest classification of Stage-1 wake-word detector capability.
 * Never labels an energy/RMS VAD as a trained "Hey Shuvo" neural keyword spotter.
 */
enum class WakeDetectorType(val labelEn: String, val labelBn: String) {
    ENERGY_VAD_CANDIDATE_ONLY(
        labelEn = "ENERGY_VAD_CANDIDATE_ONLY",
        labelBn = "Energy VAD ক্যান্ডিডেট (প্রকৃত neural 'Hey Shuvo' মডেল নয়)",
    ),
    ON_DEVICE_TFLITE_KWS(
        labelEn = "ON_DEVICE_TFLITE_KWS",
        labelBn = "অন-ডিভাইস TFLite/ONNX KWS মডেল",
    ),
    ALWAYS_ON_HOTWORD_SYSTEM(
        labelEn = "ALWAYS_ON_HOTWORD_SYSTEM",
        labelBn = "সিস্টেম AlwaysOnHotwordDetector (Privileged Role)",
    ),
    LICENSED_OFFLINE_ENGINE(
        labelEn = "LICENSED_OFFLINE_ENGINE",
        labelBn = "লাইসেন্সড অফলাইন KWS ইঞ্জিন",
    ),
}

enum class PreRollDeliveryMode(val code: String) {
    NONE("NONE"),
    IN_MEMORY_SNAPSHOT_ONLY("IN_MEMORY_SNAPSHOT_ONLY"),
    API33_EXTRA_AUDIO_SOURCE_PIPE("API33_EXTRA_AUDIO_SOURCE_PIPE"),
}

data class WakeArchitectureStatus(
    val detectorType: WakeDetectorType = WakeDetectorType.ENERGY_VAD_CANDIDATE_ONLY,
    val neuralModelBundled: Boolean = false,
    val supportsDirectPhraseDetection: Boolean = false,
    val preRollCapacityMs: Long = CircularPcmPreRollBuffer.DEFAULT_MAX_DURATION_MS,
    val preRollCapacityBytes: Int = CircularPcmPreRollBuffer.DEFAULT_MAX_SAMPLES * 2,
    val diskPersistenceEnabled: Boolean = false,
    val api33AudioSourceSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    val platformLimitNoteBn: String =
        "কোনো trained 'Hey Shuvo' TFLite/Porcupine মডেল বান্ডল করা নেই। " +
            "AlwaysOnHotwordDetector ও VoiceInteractionService সাধারণ তৃতীয়-পক্ষ Play অ্যাপে অনুমোদিত নয়। " +
            "Stage-1 কেবল speech energy candidate শনাক্ত করে; Stage-2 SpeechRecognizer আসল 'Hey Shuvo' যাচাই করে।",
)

/**
 * Bounded, privacy-safe, RAM-only circular PCM16 mono pre-roll buffer.
 *
 * - Default: 16 kHz * 1.5s = 24,000 samples = 48 KB fixed RAM.
 * - ZERO disk persistence, ZERO SharedPreferences, ZERO network upload.
 * - Overwrites oldest samples automatically when full (bounded ring).
 * - Zero-fills internal array on drain()/clear() for strict privacy hygiene.
 */
class CircularPcmPreRollBuffer(
    val sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ,
    val maxSamples: Int = DEFAULT_MAX_SAMPLES,
) {
    init {
        require(sampleRateHz > 0) { "sampleRateHz must be > 0" }
        require(maxSamples > 0) { "maxSamples must be > 0" }
    }

    private val lock = Any()
    private val ring = ShortArray(maxSamples)
    private var writeIndex: Int = 0
    private var count: Int = 0
    private var droppedSamples: Long = 0L

    fun maxCapacityBytes(): Int = maxSamples * 2

    fun bufferedSamples(): Int = synchronized(lock) { count }

    fun bufferedDurationMs(): Long = synchronized(lock) {
        (count.toLong() * 1_000L) / sampleRateHz.toLong()
    }

    fun totalDroppedSamples(): Long = synchronized(lock) { droppedSamples }

    fun write(samples: ShortArray, sampleCount: Int) {
        val len = sampleCount.coerceIn(0, samples.size)
        if (len == 0) return
        synchronized(lock) {
            var srcOffset = 0
            var remaining = len
            if (remaining >= maxSamples) {
                // Keep only the newest maxSamples if a single chunk exceeds the whole ring
                val skip = remaining - maxSamples
                droppedSamples += count.toLong() + skip.toLong()
                srcOffset = skip
                remaining = maxSamples
                count = 0
                writeIndex = 0
            }
            for (i in 0 until remaining) {
                if (count == maxSamples) {
                    droppedSamples += 1L
                } else {
                    count += 1
                }
                ring[writeIndex] = samples[srcOffset + i]
                writeIndex = (writeIndex + 1) % maxSamples
            }
        }
    }

    fun snapshotPcm16LeBytes(): ByteArray = synchronized(lock) {
        readOrderedLocked(clearAfterRead = false)
    }

    fun drainPcm16LeBytes(): ByteArray = synchronized(lock) {
        readOrderedLocked(clearAfterRead = true)
    }

    fun clear() = synchronized(lock) {
        ring.fill(0)
        writeIndex = 0
        count = 0
    }

    private fun readOrderedLocked(clearAfterRead: Boolean): ByteArray {
        if (count == 0) return ByteArray(0)
        val out = ByteArray(count * 2)
        val start = if (count == maxSamples) writeIndex else 0
        var outIdx = 0
        for (i in 0 until count) {
            val s = ring[(start + i) % maxSamples].toInt()
            out[outIdx++] = (s and 0xFF).toByte()
            out[outIdx++] = ((s ushr 8) and 0xFF).toByte()
        }
        if (clearAfterRead) {
            ring.fill(0)
            writeIndex = 0
            count = 0
        }
        return out
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE_HZ = 16_000
        const val DEFAULT_MAX_SAMPLES = 24_000 // 1.5s @ 16 kHz mono PCM16 = 48 KB RAM
        const val DEFAULT_MAX_DURATION_MS = (DEFAULT_MAX_SAMPLES.toLong() * 1_000L) / DEFAULT_SAMPLE_RATE_HZ.toLong()
    }
}

data class PreRollHandoffSnapshot(
    val token: Long,
    val capturedAtElapsedMs: Long,
    val sampleRateHz: Int,
    val durationMs: Long,
    val droppedSamples: Long,
    val pcm16LeBytes: ByteArray,
    val deliveryMode: PreRollDeliveryMode,
) {
    fun wipe() {
        pcm16LeBytes.fill(0)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreRollHandoffSnapshot) return false
        return token == other.token &&
            capturedAtElapsedMs == other.capturedAtElapsedMs &&
            sampleRateHz == other.sampleRateHz &&
            durationMs == other.durationMs &&
            droppedSamples == other.droppedSamples &&
            deliveryMode == other.deliveryMode &&
            pcm16LeBytes.contentEquals(other.pcm16LeBytes)
    }

    override fun hashCode(): Int {
        var result = token.hashCode()
        result = 31 * result + capturedAtElapsedMs.hashCode()
        result = 31 * result + sampleRateHz
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + droppedSamples.hashCode()
        result = 31 * result + deliveryMode.hashCode()
        result = 31 * result + pcm16LeBytes.contentHashCode()
        return result
    }
}

/**
 * Single-slot, bounded-TTL, RAM-only store holding the pre-roll PCM snapshot captured
 * at VAD candidate trigger across WAKE_DETECTED -> STT_HANDOFF.
 * Zero-fills audio bytes immediately upon consume, expiry, token mismatch, or clear().
 */
class WakePreRollHandoffStore(
    private val ttlMs: Long = DEFAULT_TTL_MS,
) {
    private val lock = Any()
    private var current: PreRollHandoffSnapshot? = null

    fun store(
        token: Long,
        capturedAtElapsedMs: Long,
        sampleRateHz: Int,
        durationMs: Long,
        droppedSamples: Long,
        pcm16LeBytes: ByteArray,
        deliveryMode: PreRollDeliveryMode = PreRollDeliveryMode.IN_MEMORY_SNAPSHOT_ONLY,
    ) = synchronized(lock) {
        current?.wipe()
        current = PreRollHandoffSnapshot(
            token = token,
            capturedAtElapsedMs = capturedAtElapsedMs,
            sampleRateHz = sampleRateHz,
            durationMs = durationMs,
            droppedSamples = droppedSamples,
            pcm16LeBytes = pcm16LeBytes,
            deliveryMode = deliveryMode,
        )
    }

    fun consumeIfFresh(token: Long, nowElapsedMs: Long): PreRollHandoffSnapshot? = synchronized(lock) {
        val snap = current ?: return null
        current = null
        val age = nowElapsedMs - snap.capturedAtElapsedMs
        if (snap.token != token || age < 0L || age > ttlMs) {
            snap.wipe()
            return null
        }
        snap
    }

    fun clearIfToken(token: Long) = synchronized(lock) {
        if (current?.token == token) {
            current?.wipe()
            current = null
        }
    }

    fun clear() = synchronized(lock) {
        current?.wipe()
        current = null
    }

    fun hasFreshSnapshot(nowElapsedMs: Long): Boolean = synchronized(lock) {
        val snap = current ?: return false
        val age = nowElapsedMs - snap.capturedAtElapsedMs
        if (age < 0L || age > ttlMs) {
            snap.wipe()
            current = null
            false
        } else {
            true
        }
    }

    companion object {
        const val DEFAULT_TTL_MS = 6_000L
    }
}

/**
 * Leak-free API 33+ helper for RecognizerIntent.EXTRA_AUDIO_SOURCE pipe attachment.
 *
 * Honest platform note:
 * Android SpeechRecognizer only supports raw PCM pre-roll injection on API 33+ via
 * EXTRA_AUDIO_SOURCE (ParcelFileDescriptor). Older APIs and several OEM ROMs ignore
 * or reject EXTRA_AUDIO_SOURCE unless physically verified on the target handset.
 * Always keep a live-mic fallback ready and close both pipe ends on stop/error.
 */
object PreRollAudioPipeHelper {
    fun isPlatformApiSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    class OpenPipeHandle(
        val readEnd: ParcelFileDescriptor,
        val writeEnd: ParcelFileDescriptor,
    ) : AutoCloseable {
        fun attachToIntent(intent: Intent, sampleRateHz: Int = CircularPcmPreRollBuffer.DEFAULT_SAMPLE_RATE_HZ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, sampleRateHz)
            }
        }

        override fun close() {
            try { writeEnd.close() } catch (_: IOException) {}
            try { readEnd.close() } catch (_: IOException) {}
        }
    }

    fun createPipeIfSupported(): OpenPipeHandle? {
        if (!isPlatformApiSupported()) return null
        return try {
            val fds = ParcelFileDescriptor.createPipe()
            OpenPipeHandle(readEnd = fds[0], writeEnd = fds[1])
        } catch (_: Exception) {
            null
        }
    }
}
