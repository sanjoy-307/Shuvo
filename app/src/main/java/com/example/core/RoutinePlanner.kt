package com.example.core

import com.example.data.AssistantReminder

/**
 * Idea #3: Morning/Evening Daily Routine, Prayer & Study Planner (Bangladesh-friendly presets).
 */
data class RoutineSlot(
    val id: String,
    val titleBn: String,
    val timeText: String,
    val category: String,
    val tipBn: String,
)

data class RoutineProgressReport(
    val total: Int,
    val completed: Int,
    val pending: Int,
    val percent: Int,
    val summaryBn: String,
)

object RoutinePlanner {
    val defaultDailySlots = listOf(
        RoutineSlot("fajr", "ফজর নামাজ ও সকালের পানি", "05:15 AM", "GENERAL", "দিনের শুরু শান্ত ও সতেজভাবে করুন।"),
        RoutineSlot("morning_study", "সকালের পড়াশোনা / পরিকল্পনা", "07:00 AM", "GENERAL", "আজকের ৩টি মূল কাজ ঠিক করে নিন।"),
        RoutineSlot("dhuhr", "যোহর নামাজ ও দুপুরের বিরতি", "01:15 PM", "GENERAL", "এক গ্লাস পানি ও হালকা বিরতি নিন।"),
        RoutineSlot("asr", "আসর নামাজ ও বিকেলের হাঁটা", "04:30 PM", "GENERAL", "চোখ ও মনের বিশ্রাম দিন।"),
        RoutineSlot("maghrib", "মাগরিব নামাজ ও পরিবার সময়", "05:45 PM", "GENERAL", "পরিবারের খবর নিন ও কাজ গুছান।"),
        RoutineSlot("isha", "এশা নামাজ ও রাতের অগ্রগতি রিভিউ", "08:00 PM", "GENERAL", "আগামীকালের জরুরি রিমাইন্ডার দেখে নিন।"),
        RoutineSlot("sleep_prep", "ঘুমের প্রস্তুতি (ফোকাস মোড)", "11:00 PM", "GENERAL", "স্ক্রিন বন্ধ রেখে বিশ্রাম নিন।"),
    )

    fun buildNightlyProgressReport(reminders: List<AssistantReminder>): RoutineProgressReport {
        val total = reminders.size
        val done = reminders.count { it.completed }
        val pending = (total - done).coerceAtLeast(0)
        val pct = if (total == 0) 0 else ((done * 100f) / total).toInt().coerceIn(0, 100)
        val summary = when {
            total == 0 -> "আজকের কোনো রিমাইন্ডার এখনো যোগ হয়নি। নিচ থেকে এক ট্যাপে দৈনিক রুটিন যোগ করুন।"
            pct >= 80 -> "দারুণ অগ্রগতি! আজ $total টির মধ্যে $done টি কাজ সম্পন্ন ($pct%)।"
            pct >= 50 -> "ভালো চলছে! $done/$total কাজ শেষ ($pct%), বাকি $pending টি কালকের জন্য সাজিয়ে নিতে পারেন।"
            else -> "আজ $done/$total কাজ সম্পন্ন হয়েছে ($pct%)। আগামীকাল সকালের শুরুতেই বাকি $pending টি শেষ করার চেষ্টা করুন।"
        }
        return RoutineProgressReport(
            total = total,
            completed = done,
            pending = pending,
            percent = pct,
            summaryBn = summary,
        )
    }
}
