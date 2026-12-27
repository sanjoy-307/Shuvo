package com.example.core

/**
 * Idea #2: Deterministic bKash, Nagad, Rocket & Bank SMS receipt parser.
 * Zero READ_SMS permission required — works via manual paste or Android Share Sheet.
 */
data class ParsedReceipt(
    val title: String,
    val amount: Double,
    val entryType: String, // EXPENSE or INCOME
    val provider: String,  // bKash, Nagad, Rocket, Bank, Unknown
    val category: String,
    val trxId: String,
    val counterparty: String,
    val note: String,
)

object ReceiptSmsParser {
    private val amountPatterns = listOf(
        Regex("(?:tk|bdt|৳)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE),
        Regex("([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*(?:tk|bdt|টাকা|৳)", RegexOption.IGNORE_CASE),
        Regex("(?:amount|টাকা)\\s*[:\\-]?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE),
    )
    private val trxRegex = Regex("(?:trxid|txn\\s*id|txnid|trx|ট্রানজেকশন)\\s*[:#\\-]?\\s*([A-Z0-9]{6,18})", RegexOption.IGNORE_CASE)
    private val counterpartyRegex = Regex("(?:to|from|প্রাপক|নম্বর)\\s*[:\\-]?\\s*(\\+?0?1[3-9][0-9]{8}|[A-Za-z][A-Za-z0-9\\s.&_-]{2,24})", RegexOption.IGNORE_CASE)

    fun parse(rawSms: String): ParsedReceipt? {
        val text = OfflineCommandParser.normalizeBengaliDigits(rawSms.trim())
        if (text.length < 5) return null
        val lower = text.lowercase()

        var amount = 0.0
        for (pattern in amountPatterns) {
            val match = pattern.find(text) ?: continue
            val startIdx = match.range.first
            val numStart = match.groups[1]?.range?.first ?: startIdx
            val prevBeforeNum = if (numStart > 0) text[numStart - 1] else ' '
            val prevBeforeMatch = if (startIdx > 0) text[startIdx - 1] else ' '
            if (prevBeforeNum == '-' || prevBeforeNum == '−' || prevBeforeMatch == '-' || prevBeforeMatch == '−') {
                continue
            }
            val parsed = match.groupValues.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
            if (parsed != null && parsed.isFinite() && parsed > 0.0 && parsed <= 100_000_000.0) {
                amount = parsed
                break
            }
        }
        if (!amount.isFinite() || amount <= 0.0) return null

        val provider = when {
            listOf("bkash", "বিকাশ", "b-kash").any { it in lower } -> "bKash"
            listOf("nagad", "নগদ").any { it in lower } -> "Nagad"
            listOf("rocket", "রকেট", "dbbl").any { it in lower } -> "Rocket"
            listOf("upay", "উপায়").any { it in lower } -> "Upay"
            listOf("bank", "card", "ব্যাংক", "atm", "visa", "mastercard").any { it in lower } -> "Bank"
            else -> "Mobile Money"
        }

        val isIncome = listOf(
            "received", "cash in", "cash-in", "credited", "deposited",
            "পেয়েছেন", "জমা হয়েছে", "ক্যাশ ইন", "প্রাপ্ত", "salary", "বেতন"
        ).any { it in lower } && listOf("cash out", "payment", "sent", "debited", "খরচ").none { it in lower }

        val entryType = if (isIncome) "INCOME" else "EXPENSE"

        val category = when {
            isIncome && listOf("salary", "বেতন").any { it in lower } -> "Salary"
            listOf("bill", "desco", "dpdc", "nesco", "wasa", "titas", "wifi", "internet", "বিদ্যুৎ", "বিল", "গ্যাস", "ইন্টারনেট").any { it in lower } -> "Bills"
            listOf("food", "foodpanda", "restaurant", "খাবার", "হোটেল").any { it in lower } -> "Food"
            listOf("recharge", "flexiload", "রিচার্জ", "gp", "robi", "banglalink", "airtel", "teletalk").any { it in lower } -> "Bills"
            listOf("uber", "pathao", "bus", "train", "ভাড়া", "টিকিট").any { it in lower } -> "Transport"
            listOf("pharmacy", "medicine", "hospital", "ওষুধ", "হাসপাতাল").any { it in lower } -> "Health"
            listOf("daraz", "shop", "mart", "বাজার", "শপিং", "payment").any { it in lower } -> "Shopping"
            else -> "General"
        }

        val trxId = trxRegex.find(text)?.groupValues?.getOrNull(1).orEmpty()
        val counterparty = counterpartyRegex.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val verbBn = when {
            isIncome -> "জমা"
            "cash out" in lower || "ক্যাশ আউট" in lower -> "ক্যাশ আউট"
            "send money" in lower -> "সেন্ড মানি"
            "payment" in lower || "পেমেন্ট" in lower -> "পেমেন্ট"
            "recharge" in lower || "রিচার্জ" in lower -> "রিচার্জ"
            else -> "খরচ"
        }
        val title = buildString {
            append("$provider $verbBn")
            if (counterparty.isNotBlank()) append(" ($counterparty)")
        }.take(80)

        val note = if (trxId.isNotBlank()) "TrxID: $trxId" else "SMS রিসিট পার্সার"
        return ParsedReceipt(
            title = title,
            amount = amount,
            entryType = entryType,
            provider = provider,
            category = category,
            trxId = trxId,
            counterparty = counterparty,
            note = note,
        )
    }

    fun looksLikeReceiptSms(rawText: String): Boolean {
        val lower = OfflineCommandParser.normalizeBengaliDigits(rawText).lowercase()
        val hasProvider = listOf("bkash", "বিকাশ", "nagad", "নগদ", "rocket", "রকেট", "trxid", "tk", "bdt", "৳", "টাকা").any { it in lower }
        return hasProvider && parse(rawText) != null
    }
}
