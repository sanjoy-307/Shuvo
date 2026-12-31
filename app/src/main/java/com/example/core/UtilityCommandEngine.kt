package com.example.core

import kotlin.math.abs
import kotlin.math.roundToLong

data class MathEvalResult(
    val expressionDisplay: String,
    val resultValue: Double,
    val formattedResult: String,
    val answerBn: String,
    val answerEn: String,
)

data class UnitConversionResult(
    val summaryBn: String,
    val summaryEn: String,
    val value: Double,
)

/**
 * Tracks lightweight in-session voice context so natural follow-up commands work:
 * - "YouTube খোলো" -> "এখানে বাংলা গান খুঁজো" => YouTube search for "বাংলা গান"
 * - "Maps খোলো" -> "এখানে ধানমন্ডি খুঁজো" => Maps search for "ধানমন্ডি"
 * - "এই মেসেজের রিপ্লাই দাও" -> "Send করো" / "Edit করো" / "Cancel করো"
 * Never persists sensitive content outside the active session.
 */
data class VoiceContextSnapshot(
    val lastOpenedApp: String = "",
    val lastActionType: String = "",
    val lastTargetValue: String = "",
    val previousOpenedApp: String = "",
    val previousActionType: String = "",
    val previousTargetValue: String = "",
    val previousTimestampMs: Long = 0L,
    val lastDraftKind: String = "", // "SMS" or "EMAIL"
    val lastDraftRecipient: String = "",
    val lastDraftSubject: String = "",
    val lastDraftBody: String = "",
    val pendingSmsRecipient: String = "",
    val lastTimestampMs: Long = 0L,
) {
    fun isActive(nowMs: Long = System.currentTimeMillis(), ttlMs: Long = DEFAULT_TTL_MS): Boolean {
        if (lastOpenedApp.isBlank() && lastActionType.isBlank() && pendingSmsRecipient.isBlank()) return false
        if (lastTimestampMs > 0L && nowMs - lastTimestampMs > ttlMs) return false
        return true
    }

    fun hasActivePreviousApp(nowMs: Long = System.currentTimeMillis(), ttlMs: Long = DEFAULT_TTL_MS): Boolean {
        if (previousOpenedApp.isBlank()) return false
        val refTs = if (previousTimestampMs > 0L) previousTimestampMs else lastTimestampMs
        if (refTs > 0L && nowMs - refTs > ttlMs) return false
        return true
    }

    companion object {
        const val DEFAULT_TTL_MS = 5 * 60 * 1000L // 5 minutes
    }
}

/**
 * Deterministic, safe (zero eval / zero dynamic code loading) utility engine for:
 * - Bangla/English arithmetic ("২৫০ গুণ ৪ হিসাব করো" -> 1000)
 * - Unit conversions (km/m/mile, kg/g/lb, °C/°F, liter/ml, hour/min)
 * - Timer duration extraction ("৫ মিনিটের টাইমার দাও" -> 300s)
 * - Percentage extraction ("ভলিউম ৫০% করো" -> 50)
 */
object UtilityCommandEngine {

    fun formatNumber(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "অবৈধ"
        return if (abs(value - value.roundToLong()) < 1e-9) {
            value.roundToLong().toString()
        } else {
            "%.4f".format(java.util.Locale.US, value).trimEnd('0').trimEnd('.')
        }
    }

    fun tryExtractPercentage(rawInput: String): Int? {
        val ascii = OfflineCommandParser.normalizeBengaliDigits(rawInput).lowercase()
        val pctMatch = Regex("(\\d{1,3})\\s*(?:%|শতাংশ|পার্সেন্ট|percent|percentage)").find(ascii)
            ?: Regex("(?:to|এ|এতে)\\s*(\\d{1,3})\\b").find(ascii)
            ?: Regex("\\b(\\d{1,3})\\b").find(ascii)
        val value = pctMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        return value.coerceIn(0, 100)
    }

    fun tryExtractTimerSeconds(rawInput: String): Pair<Int, String>? {
        val ascii = OfflineCommandParser.normalizeBengaliDigits(rawInput).lowercase()
        var totalSeconds = 0
        val parts = mutableListOf<String>()

        Regex("(\\d+)\\s*(?:ঘন্টা|ঘণ্টা|hours?|hrs?|h\\b)").find(ascii)?.groupValues?.get(1)?.toIntOrNull()?.let {
            if (it > 0) {
                totalSeconds += it * 3600
                parts.add("$it ঘণ্টা")
            }
        }
        Regex("(\\d+)\\s*(?:মিনিট|মিনিটের|minutes?|mins?|m\\b)").find(ascii)?.groupValues?.get(1)?.toIntOrNull()?.let {
            if (it > 0) {
                totalSeconds += it * 60
                parts.add("$it মিনিট")
            }
        }
        Regex("(\\d+)\\s*(?:সেকেন্ড|সেকেন্ডের|seconds?|secs?|s\\b)").find(ascii)?.groupValues?.get(1)?.toIntOrNull()?.let {
            if (it > 0) {
                totalSeconds += it
                parts.add("$it সেকেন্ড")
            }
        }
        if (totalSeconds <= 0) return null
        return totalSeconds.coerceAtMost(24 * 3600) to parts.joinToString(" ")
    }

    fun tryEvaluateMath(rawInput: String): MathEvalResult? {
        val ascii = OfflineCommandParser.normalizeBengaliDigits(rawInput).lowercase()
            .replace("হিসাব করো", "")
            .replace("কত হয়", "")
            .replace("কত", "")
            .replace("calculate", "")
            .replace("what is", "")
            .replace("equal", "")
            .replace("সমান", "")
            .replace("এর", " ")
            .replace("যোগ", "+")
            .replace("প্লাস", "+")
            .replace("plus", "+")
            .replace("বিয়োগ", "-")
            .replace("বিয়োগ", "-")
            .replace("মাইনাস", "-")
            .replace("minus", "-")
            .replace("গুণ", "*")
            .replace("গুন", "*")
            .replace("ইনটু", "*")
            .replace("times", "*")
            .replace("multiplied by", "*")
            .replace("multiply by", "*")
            .replace("multiply", "*")
            .replace("×", "*")
            .replace("ভাগ", "/")
            .replace("ডিভাইডেড বাই", "/")
            .replace("divided by", "/")
            .replace("divide by", "/")
            .replace("÷", "/")
            .replace(",", "")
            .trim()

        // Allow 'x' as multiplication only between numbers/spaces
        val expr = ascii
            .replace(Regex("(\\d)\\s*x\\s*(\\d)"), "$1*$2")
            .replace(" ", "")
            .trimEnd('=', '?', '।', '.')

        // Must contain at least two numbers and one operator to count as math
        if (!Regex("\\d").containsMatchIn(expr) || !Regex("[+\\-*/]").containsMatchIn(expr)) return null
        if (!Regex("^[0-9.+\\-*/()]+$").matches(expr)) return null

        val evaluated = parseSafeArithmetic(expr) ?: return null
        val display = expr.replace("*", " × ").replace("/", " ÷ ").replace("+", " + ").replace("-", " - ").trim()
        val formatted = formatNumber(evaluated)
        return MathEvalResult(
            expressionDisplay = display,
            resultValue = evaluated,
            formattedResult = formatted,
            answerBn = "$display = $formatted",
            answerEn = "$display = $formatted",
        )
    }

    /**
     * #23 Discount calculator supporting Bangla/Banglish/English:
     * e.g. "১২০০ টাকার ২০% ছাড় কত", "1000 এ 25% discount", "25 percent discount on 800"
     */
    fun tryEvaluateDiscount(rawInput: String): MathEvalResult? {
        val ascii = OfflineCommandParser.normalizeBengaliDigits(rawInput).lowercase().replace(",", "")
        val hasDiscountWord = listOf("discount", "ডিসকাউন্ট", "ছাড়", "ছাড়", "off", "char").any { it in ascii }
        if (!hasDiscountWord) return null

        // Pattern A: "<amount> ... <pct>% ..." (require separator so "25 percent" never splits into "2" and "5")
        val patA = Regex("(\\d+(?:\\.\\d+)?)(?:\\s*(?:টাকার|টাকা|taka|tk|bdt|এর|এ|of|on|এর\\s+উপর)\\s*|\\s+)(\\d+(?:\\.\\d+)?)\\s*(?:%|শতাংশ|পার্সেন্ট|percent|percentage)")
        // Pattern B: "<pct>% ... <amount>"
        val patB = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:%|শতাংশ|পার্সেন্ট|percent|percentage)\\s*(?:discount|ডিসকাউন্ট|ছাড়|ছাড়|off|char)?\\s*(?:on|of|এ|এর|উপর|টাকার)?\\s*(\\d+(?:\\.\\d+)?)?")

        val matchA = patA.find(ascii)
        val matchB = if (matchA == null) patB.find(ascii) else null
        val (amount, pct) = when {
            matchA != null -> (matchA.groupValues[1].toDoubleOrNull() ?: return null) to (matchA.groupValues[2].toDoubleOrNull() ?: return null)
            matchB != null && matchB.groupValues[2].isNotBlank() ->
                (matchB.groupValues[2].toDoubleOrNull() ?: return null) to (matchB.groupValues[1].toDoubleOrNull() ?: return null)
            matchB != null -> {
                // Only percentage given (e.g. "25 percent discount কত?") -> explain formula on 100
                val p = matchB.groupValues[1].toDoubleOrNull() ?: return null
                if (p <= 0.0 || p > 100.0) return null
                val fmtP = formatNumber(p)
                val fmtPay = formatNumber(100.0 - p)
                return MathEvalResult(
                    expressionDisplay = "$fmtP% ছাড় (প্রতি ১০০ টাকায়)",
                    resultValue = 100.0 - p,
                    formattedResult = fmtPay,
                    answerBn = "প্রতি ১০০ টাকায় $fmtP% ছাড় মানে $fmtP টাকা কম, দিতে হবে $fmtPay টাকা। মোট দাম বললে সঠিক হিসাব করে দেব (উদা: ১০০০ টাকার $fmtP% ছাড়)।",
                    answerEn = "$fmtP% off per 100 saves $fmtP and leaves $fmtPay. Provide a price for exact calculation.",
                )
            }
            else -> return null
        }
        if (!amount.isFinite() || !pct.isFinite() || amount <= 0.0 || pct <= 0.0 || pct > 100.0) return null
        val saved = amount * (pct / 100.0)
        val finalPrice = amount - saved
        if (!saved.isFinite() || !finalPrice.isFinite()) return null
        val fmtAmt = formatNumber(amount)
        val fmtPct = formatNumber(pct)
        val fmtSaved = formatNumber(saved)
        val fmtFinal = formatNumber(finalPrice)
        return MathEvalResult(
            expressionDisplay = "$fmtAmt - $fmtPct%",
            resultValue = finalPrice,
            formattedResult = fmtFinal,
            answerBn = "৳$fmtAmt-এর ওপর $fmtPct% ছাড় = ৳$fmtSaved কম, চূড়ান্ত দাম ৳$fmtFinal।",
            answerEn = "$fmtPct% off $fmtAmt saves $fmtSaved; final price is $fmtFinal.",
        )
    }

    /**
     * #23 Monthly EMI calculator:
     * e.g. "50000 টাকা 10% সুদে 12 মাসে EMI কত"
     */
    fun tryEvaluateEmi(rawInput: String): MathEvalResult? {
        val ascii = OfflineCommandParser.normalizeBengaliDigits(rawInput).lowercase().replace(",", "")
        if (listOf("emi", "ইএমআই", "কিস্তি").none { it in ascii }) return null

        val nums = Regex("\\d+(?:\\.\\d+)?").findAll(ascii).mapNotNull { it.value.toDoubleOrNull() }.toList()
        if (nums.size < 3) return null
        val principal = nums.firstOrNull { it >= 500.0 } ?: nums[0]
        val rateMatch = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:%|শতাংশ|পার্সেন্ট|percent)").find(ascii)
        val annualRate = rateMatch?.groupValues?.get(1)?.toDoubleOrNull()
            ?: nums.firstOrNull { it != principal && it in 0.1..60.0 } ?: return null
        val monthMatch = Regex("(\\d{1,3})\\s*(?:মাস|মাসে|মাসের|months?|mo\\b)").find(ascii)
        val yearMatch = Regex("(\\d{1,2})\\s*(?:বছর|বছরে|বছরের|years?|yr\\b)").find(ascii)
        val months = when {
            monthMatch != null -> monthMatch.groupValues[1].toIntOrNull()
            yearMatch != null -> yearMatch.groupValues[1].toIntOrNull()?.times(12)
            else -> nums.lastOrNull { it != principal && it != annualRate && it in 1.0..360.0 }?.toInt()
        } ?: return null
        if (!principal.isFinite() || !annualRate.isFinite() || principal <= 0.0 || annualRate < 0.0 || annualRate > 200.0 || months !in 1..360) return null

        val monthlyRate = annualRate / 12.0 / 100.0
        val emi = if (monthlyRate == 0.0) {
            principal / months
        } else {
            val factor = Math.pow(1.0 + monthlyRate, months.toDouble())
            if (!factor.isFinite() || factor <= 1.0) return null
            principal * monthlyRate * factor / (factor - 1.0)
        }
        val totalPay = emi * months
        val totalInterest = totalPay - principal
        if (!emi.isFinite() || !totalPay.isFinite() || !totalInterest.isFinite()) return null
        val fmtEmi = formatNumber(emi)
        val fmtTotal = formatNumber(totalPay)
        val fmtInt = formatNumber(totalInterest)
        return MathEvalResult(
            expressionDisplay = "EMI (${formatNumber(principal)}, ${formatNumber(annualRate)}%, $months মাস)",
            resultValue = emi,
            formattedResult = fmtEmi,
            answerBn = "মাসিক কিস্তি (EMI): ৳$fmtEmi (মোট পরিশোধ ৳$fmtTotal, মোট সুদ ৳$fmtInt)।",
            answerEn = "Monthly EMI: $fmtEmi (Total: $fmtTotal, Interest: $fmtInt).",
        )
    }

    fun tryConvertUnit(rawInput: String): UnitConversionResult? {
        val ascii = OfflineCommandParser.normalizeBengaliDigits(rawInput).lowercase()
        val unitAlt = "(?:কিলোমিটার|কিলোগ্রাম|মিলিলিটার|সেলসিয়াস|ফারেনহাইট|fahrenheit|celsius|লিটার|liter|meter|মিটার|মিনিট|minutes?|mins?|ঘণ্টা|ঘন্টা|hours?|hrs?|পাউন্ড|pound|মাইল|mile|গ্রাম|gram|কিমি|কেজি|km|kg|ml|lb|m|g|c|f|l)"
        val m = Regex("(\\d+(?:\\.\\d+)?)\\s*($unitAlt)(?![a-z\\u0980-\\u09FF])(?:\\s*(?:to|ইন|in|থেকে|কত|সমান|এ|হয়|হয়|হবে|=|হলে))*\\s*($unitAlt)(?![a-z\\u0980-\\u09FF])").find(ascii)
            ?: return null

        val value = m.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val from = normalizeUnit(m.groupValues[2])
        val to = normalizeUnit(m.groupValues[3])
        if (from == to) return null

        val (converted, labelTo) = when (from to to) {
            "km" to "m" -> (value * 1000.0) to "মিটার"
            "m" to "km" -> (value / 1000.0) to "কিলোমিটার"
            "km" to "mile" -> (value * 0.621371) to "মাইল"
            "mile" to "km" -> (value * 1.60934) to "কিলোমিটার"
            "kg" to "g" -> (value * 1000.0) to "গ্রাম"
            "g" to "kg" -> (value / 1000.0) to "কেজি"
            "kg" to "lb" -> (value * 2.20462) to "পাউন্ড"
            "lb" to "kg" -> (value * 0.453592) to "কেজি"
            "c" to "f" -> ((value * 9.0 / 5.0) + 32.0) to "°F"
            "f" to "c" -> ((value - 32.0) * 5.0 / 9.0) to "°C"
            "l" to "ml" -> (value * 1000.0) to "মিলিলিটার"
            "ml" to "l" -> (value / 1000.0) to "লিটার"
            "hour" to "min" -> (value * 60.0) to "মিনিট"
            "min" to "hour" -> (value / 60.0) to "ঘণ্টা"
            else -> return null
        }

        if (!converted.isFinite()) return null
        val resText = formatNumber(converted)
        val inText = formatNumber(value)
        return UnitConversionResult(
            summaryBn = "$inText $from = $resText $labelTo",
            summaryEn = "$inText $from = $resText $to",
            value = converted,
        )
    }

    private fun normalizeUnit(raw: String): String = when (raw) {
        "কিলোমিটার", "কিমি", "km" -> "km"
        "মিটার", "meter", "m" -> "m"
        "মাইল", "mile" -> "mile"
        "কেজি", "কিলোগ্রাম", "kg" -> "kg"
        "গ্রাম", "gram", "g" -> "g"
        "পাউন্ড", "pound", "lb" -> "lb"
        "সেলসিয়াস", "celsius", "c" -> "c"
        "ফারেনহাইট", "fahrenheit", "f" -> "f"
        "লিটার", "liter", "l" -> "l"
        "মিলিলিটার", "ml" -> "ml"
        "ঘণ্টা", "ঘন্টা", "hour", "hours", "hr", "hrs" -> "hour"
        "মিনিট", "minute", "minutes", "min", "mins" -> "min"
        else -> raw
    }

    // Simple recursive descent arithmetic parser (supports +, -, *, /, parentheses, unary minus)
    private fun parseSafeArithmetic(str: String): Double? {
        return try {
            class Parser {
                private var pos = -1
                private var ch = 0

                private fun nextChar() {
                    pos++
                    ch = if (pos < str.length) str[pos].code else -1
                }

                private fun eat(charToEat: Int): Boolean {
                    while (ch == ' '.code) nextChar()
                    if (ch == charToEat) {
                        nextChar()
                        return true
                    }
                    return false
                }

                fun parse(): Double? {
                    nextChar()
                    val v = parseExpression()
                    return if (pos < str.length || v.isNaN() || v.isInfinite()) null else v
                }

                private fun parseExpression(): Double {
                    var x = parseTerm()
                    while (true) {
                        x = when {
                            eat('+'.code) -> x + parseTerm()
                            eat('-'.code) -> x - parseTerm()
                            else -> return x
                        }
                    }
                }

                private fun parseTerm(): Double {
                    var x = parseFactor()
                    while (true) {
                        x = when {
                            eat('*'.code) -> x * parseFactor()
                            eat('/'.code) -> {
                                val d = parseFactor()
                                if (abs(d) < 1e-12) throw ArithmeticException("Divide by zero")
                                x / d
                            }
                            else -> return x
                        }
                    }
                }

                private var depth = 0

                private fun parseFactor(): Double {
                    if (++depth > 64) throw IllegalArgumentException("Expression nested too deeply")
                    try {
                        if (eat('+'.code)) return parseFactor()
                        if (eat('-'.code)) return -parseFactor()
                        val startPos = pos
                        return if (eat('('.code)) {
                            val inner = parseExpression()
                            if (!eat(')'.code)) throw IllegalArgumentException("Missing closing paren")
                            inner
                        } else if (ch in '0'.code..'9'.code || ch == '.'.code) {
                            while (ch in '0'.code..'9'.code || ch == '.'.code) nextChar()
                            str.substring(startPos, pos).toDouble()
                        } else {
                            throw IllegalArgumentException("Unexpected char")
                        }
                    } finally {
                        depth--
                    }
                }
            }
            Parser().parse()
        } catch (_: Exception) {
            null
        }
    }
}
