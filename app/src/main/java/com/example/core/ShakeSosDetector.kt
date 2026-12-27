package com.example.core

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Idea #5: Foreground accelerometer Shake-to-SOS detector.
 * Respects Play policy by never running silently in background or sending SMS without user confirmation.
 */
class ShakeSosDetector(
    context: Context,
    private val onShakeDetected: () -> Unit,
) : SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var lastShakeTimeMs: Long = 0L
    private var hitCount: Int = 0
    private var lastHitTimeMs: Long = 0L
    private var registered: Boolean = false

    fun start() {
        if (registered || accelerometer == null || sensorManager == null) return
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
        registered = true
    }

    fun stop() {
        if (!registered || sensorManager == null) return
        sensorManager.unregisterListener(this)
        registered = false
        hitCount = 0
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val gX = event.values[0] / SensorManager.GRAVITY_EARTH
        val gY = event.values[1] / SensorManager.GRAVITY_EARTH
        val gZ = event.values[2] / SensorManager.GRAVITY_EARTH
        val gForce = sqrt(gX * gX + gY * gY + gZ * gZ)

        val now = System.currentTimeMillis()
        if (now - lastShakeTimeMs < COOLDOWN_MS) return

        if (gForce > SHAKE_THRESHOLD_G) {
            if (now - lastHitTimeMs > HIT_WINDOW_MS) {
                hitCount = 1
            } else {
                hitCount++
            }
            lastHitTimeMs = now
            if (hitCount >= REQUIRED_HITS) {
                hitCount = 0
                lastShakeTimeMs = now
                onShakeDetected()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val SHAKE_THRESHOLD_G = 2.65f
        private const val REQUIRED_HITS = 2
        private const val HIT_WINDOW_MS = 1200L
        private const val COOLDOWN_MS = 5000L
    }
}
