package com.example.core

import java.util.Calendar

/**
 * Idea #7: Night Guard & battery optimization schedule evaluator.
 */
data class NightGuardStatus(
    val isInNightWindow: Boolean,
    val shouldActivatePowerSave: Boolean,
    val statusLabelBn: String,
    val windowText: String,
)

object NightGuardManager {
    fun evaluate(
        enabled: Boolean,
        startHour: Int,
        endHour: Int,
        batteryPercent: Int,
        batteryThreshold: Int,
        currentHour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    ): NightGuardStatus {
        val s = startHour.coerceIn(0, 23)
        val e = endHour.coerceIn(0, 23)
        val windowText = "%02d:00 → %02d:00".format(s, e)

        val inWindow = if (s <= e) {
            currentHour in s until e
        } else {
            currentHour >= s || currentHour < e
        }

        val lowBattery = batteryPercent in 0..batteryThreshold
        val shouldSave = enabled && (inWindow || lowBattery)
        val label = when {
            !enabled -> "নাইট গার্ড বন্ধ আছে ($windowText)"
            inWindow && lowBattery -> "সক্রিয়: রাতের সময় + কম ব্যাটারি ($batteryPercent%) — ফোকাস ও সেভার চালু করার পরামর্শ।"
            inWindow -> "নাইট গার্ড এখন সক্রিয় ($windowText) — অপ্রয়োজনীয় অ্যালার্ট সাইলেন্ট রাখার সময়।"
            lowBattery -> "ব্যাটারি কম ($batteryPercent%) — Battery Saver চালু করার পরামর্শ।"
            else -> "অপেক্ষমান ($windowText) — সময় হলে স্বয়ংক্রিয়ভাবে সতর্ক করবে।"
        }

        return NightGuardStatus(
            isInNightWindow = inWindow,
            shouldActivatePowerSave = shouldSave,
            statusLabelBn = label,
            windowText = windowText,
        )
    }
}
