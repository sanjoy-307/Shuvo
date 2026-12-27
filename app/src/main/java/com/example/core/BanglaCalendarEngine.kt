package com.example.core

import java.util.Calendar

data class BanglaDateInfo(
    val day: Int,
    val monthIndex: Int, // 0..11 (Boishakh..Chaitra)
    val monthNameBn: String,
    val year: Int,
    val weekdayBn: String,
    val formattedBn: String,
)

data class PublicHolidayInfo(
    val month: Int, // 1..12 Gregorian
    val day: Int,
    val nameBn: String,
    val isLunarEstimated: Boolean = false,
)

/**
 * Authentic Revised Bangla Academy Calendar (পঞ্জিকা) converter + Bangladesh fixed public holidays
 * and transparent lunar festival (Eid/Puja) awareness notes.
 * Never fabricates exact lunar sighting dates when moon-sighting variance applies.
 */
object BanglaCalendarEngine {
    val monthsBn = listOf(
        "বৈশাখ", "জ্যৈষ্ঠ", "আষাঢ়", "শ্রাবণ", "ভাদ্র", "আশ্বিন",
        "কার্তিক", "অগ্রহায়ণ", "পৌষ", "মাঘ", "ফাল্গুন", "চৈত্র",
    )

    private val weekdaysBn = listOf(
        "রবিবার", "সোমবার", "মঙ্গলবার", "বুধবার", "বৃহস্পতিবার", "শুক্রবার", "শনিবার",
    )

    // Fixed Gregorian Bangladesh public holidays (Revised Calendar / Official Gazette baseline)
    private val fixedHolidays = listOf(
        PublicHolidayInfo(2, 21, "শহীদ দিবস ও আন্তর্জাতিক মাতৃভাষা দিবস"),
        PublicHolidayInfo(3, 17, "জাতীয় শিশু দিবস"),
        PublicHolidayInfo(3, 26, "স্বাধীনতা ও জাতীয় দিবস"),
        PublicHolidayInfo(4, 14, "পহেলা বৈশাখ (বাংলা নববর্ষ)"),
        PublicHolidayInfo(5, 1, "মে দিবস"),
        PublicHolidayInfo(8, 15, "জাতীয় শোক দিবস"),
        PublicHolidayInfo(12, 16, "বিজয় দিবস"),
        PublicHolidayInfo(12, 25, "বড়দিন (Christmas)"),
    )

    private val bengaliDigits = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')

    fun toBengaliDigits(number: Int): String = number.toString().map { ch ->
        if (ch in '0'..'9') bengaliDigits[ch - '0'] else ch
    }.joinToString("")

    fun isGregorianLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    /**
     * Converts a Gregorian date (year, month 1..12, day 1..31) to the Revised Bangla Academy calendar
     * (implemented in Bangladesh from 2019: Boishakh–Ashwin = 31 days, Kartik–Chaitra = 30 days,
     * Falgun = 30 days in leap year else 29 days).
     */
    fun toBanglaDate(year: Int, month1to12: Int, day: Int, dayOfWeek1Sun: Int = Calendar.SUNDAY): BanglaDateInfo {
        val monthLengths = intArrayOf(31, 31, 31, 31, 31, 31, 30, 30, 30, 30, if (isGregorianLeapYear(year)) 30 else 29, 30)
        // Determine Bangla year starting April 14
        val beforePohelaBoishakh = (month1to12 < 4) || (month1to12 == 4 && day < 14)
        val banglaYear = if (beforePohelaBoishakh) year - 594 else year - 593
        val startGregorianYear = if (beforePohelaBoishakh) year - 1 else year
        val adjustedMonthLengths = monthLengths.copyOf().apply {
            this[10] = if (isGregorianLeapYear(startGregorianYear + 1)) 30 else 29
        }

        val utc = java.util.TimeZone.getTimeZone("UTC")
        val calCurrent = Calendar.getInstance(utc).apply {
            clear()
            set(year, month1to12 - 1, day)
        }
        val calStart = Calendar.getInstance(utc).apply {
            clear()
            set(startGregorianYear, Calendar.APRIL, 14)
        }
        var diffDays = Math.round((calCurrent.timeInMillis - calStart.timeInMillis).toDouble() / 86_400_000.0).toInt()
            .coerceAtLeast(0)

        var mIdx = 0
        while (mIdx < 11 && diffDays >= adjustedMonthLengths[mIdx]) {
            diffDays -= adjustedMonthLengths[mIdx]
            mIdx++
        }
        val banglaDay = diffDays + 1
        val weekdayBn = weekdaysBn.getOrElse(dayOfWeek1Sun - 1) { "" }
        val monthName = monthsBn[mIdx]
        val formatted = "${toBengaliDigits(banglaDay)} $monthName ${toBengaliDigits(banglaYear)} বঙ্গাব্দ" +
            if (weekdayBn.isNotBlank()) " ($weekdayBn)" else ""
        return BanglaDateInfo(
            day = banglaDay,
            monthIndex = mIdx,
            monthNameBn = monthName,
            year = banglaYear,
            weekdayBn = weekdayBn,
            formattedBn = formatted,
        )
    }

    fun todayBanglaDate(nowMs: Long = System.currentTimeMillis()): BanglaDateInfo {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return toBanglaDate(
            year = cal.get(Calendar.YEAR),
            month1to12 = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
            dayOfWeek1Sun = cal.get(Calendar.DAY_OF_WEEK),
        )
    }

    fun upcomingHolidays(nowMs: Long = System.currentTimeMillis(), limit: Int = 3): List<String> {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val curMonth = cal.get(Calendar.MONTH) + 1
        val curDay = cal.get(Calendar.DAY_OF_MONTH)
        val sorted = fixedHolidays.sortedWith(
            compareBy<PublicHolidayInfo> { h ->
                val ahead = (h.month > curMonth) || (h.month == curMonth && h.day >= curDay)
                if (ahead) 0 else 1
            }.thenBy { it.month }.thenBy { it.day }
        )
        return sorted.take(limit).map { h ->
            "${toBengaliDigits(h.day)}/${toBengaliDigits(h.month)} — ${h.nameBn}"
        }
    }

    fun buildCalendarAnswerBn(query: String, nowMs: Long = System.currentTimeMillis()): String {
        val lower = query.lowercase()
        val today = todayBanglaDate(nowMs)
        return when {
            listOf("ঈদ", "eid", "রোজা", "রমজান", "পূজা", "puja", "কুরবানি", "শবে").any { it in lower } ->
                "আজ ${today.formattedBn}। ঈদ, রমজান ও পূজার মতো চান্দ্র উৎসবের চূড়ান্ত তারিখ চাঁদ দেখার ওপর নির্ভরশীল — তাই নির্দিষ্ট তারিখ অনুমান করে না বলে সরকারি চাঁদ-দেখা কমিটির ঘোষণা বা ক্যালেন্ডার অ্যাপ দেখার পরামর্শ দিচ্ছি।"
            listOf("ছুটি", "holiday", "উৎসব").any { it in lower } -> {
                val list = upcomingHolidays(nowMs, 3).joinToString(" • ")
                "আসন্ন নির্ধারিত সরকারি ছুটিসমূহ: $list। (ঈদ ও ধর্মীয় চান্দ্র ছুটি চাঁদ দেখার ওপর নির্ভরশীল।)"
            }
            else -> {
                val next = upcomingHolidays(nowMs, 1).firstOrNull().orEmpty()
                if (next.isNotBlank()) "আজ ${today.formattedBn}। পরবর্তী নির্ধারিত ছুটি: $next।"
                else "আজ ${today.formattedBn}।"
            }
        }
    }
}
