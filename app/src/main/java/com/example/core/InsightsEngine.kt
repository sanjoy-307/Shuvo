package com.example.core

import com.example.data.CommandLog
import com.example.data.ExpenseEntry
import com.example.data.ShortcutRoutine

/**
 * Idea #10: Smart weekly insights & spending forecast calculator built from real local data.
 */
data class CategorySpendSlice(
    val category: String,
    val amount: Double,
    val ratio: Float, // 0..1 relative to max category
)

data class ShuvoInsightsSnapshot(
    val totalExpense: Double,
    val totalIncome: Double,
    val netBalance: Double,
    val projectedMonthlyExpense: Double,
    val categorySlices: List<CategorySpendSlice>,
    val topIntents: List<Pair<String, Int>>,
    val topShortcuts: List<Pair<String, Long>>,
    val recommendationBn: String,
    val currentMonthExpense: Double = 0.0,
    val previousMonthExpense: Double = 0.0,
    val monthDeltaPercent: Int = 0,
    val monthlyComparisonBn: String = "",
)

object InsightsEngine {
    fun build(
        expenses: List<ExpenseEntry>,
        logs: List<CommandLog>,
        shortcuts: List<ShortcutRoutine>,
        daysElapsedInMonth: Int = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH).coerceAtLeast(1),
        nowMs: Long = System.currentTimeMillis(),
    ): ShuvoInsightsSnapshot {
        val expenseItems = expenses.filter { it.entryType == "EXPENSE" }
        val totalExpense = expenseItems.sumOf { it.amount }
        val totalIncome = expenses.filter { it.entryType == "INCOME" }.sumOf { it.amount }
        val netBalance = totalIncome - totalExpense

        val dayMs = 86_400_000L
        val currentMonthExpense = expenseItems.filter { e ->
            val ts = e.createdAt?.toDate()?.time ?: nowMs
            (nowMs - ts) <= 30L * dayMs
        }.sumOf { it.amount }
        val previousMonthExpense = expenseItems.filter { e ->
            val ts = e.createdAt?.toDate()?.time ?: return@filter false
            val age = nowMs - ts
            age in (30L * dayMs + 1L)..(60L * dayMs)
        }.sumOf { it.amount }
        val monthDeltaPercent = if (previousMonthExpense > 0.0) {
            (((currentMonthExpense - previousMonthExpense) / previousMonthExpense) * 100.0).toInt()
        } else 0
        val comparisonBn = when {
            expenseItems.isEmpty() -> "এখনো কোনো খরচের হিসাব নেই।"
            previousMonthExpense <= 0.0 -> "চলতি ৩০ দিনে মোট খরচ ৳${currentMonthExpense.toInt()} (গত মাসের তুলনামূলক ডেটা এখনো তৈরি হয়নি)।"
            monthDeltaPercent > 0 -> "গত মাসের চেয়ে খরচ ${monthDeltaPercent}% বেড়েছে (৳${previousMonthExpense.toInt()} → ৳${currentMonthExpense.toInt()})।"
            monthDeltaPercent < 0 -> "দারুণ! গত মাসের চেয়ে খরচ ${-monthDeltaPercent}% কমেছে (৳${previousMonthExpense.toInt()} → ৳${currentMonthExpense.toInt()})।"
            else -> "গত মাসের মতোই খরচ স্থিতিশীল আছে (৳${currentMonthExpense.toInt()})।"
        }

        val dailyAvg = totalExpense / daysElapsedInMonth.coerceAtLeast(1)
        val projectedMonthly = (dailyAvg * 30.0).coerceAtLeast(totalExpense)

        val grouped = expenseItems
            .groupBy { it.category.ifBlank { "General" } }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries
            .sortedByDescending { it.value }
            .take(5)
        val maxCat = grouped.firstOrNull()?.value?.takeIf { it > 0.0 } ?: 1.0
        val slices = grouped.map { (cat, amt) ->
            CategorySpendSlice(category = cat, amount = amt, ratio = (amt / maxCat).toFloat().coerceIn(0.05f, 1f))
        }

        val topIntents = logs
            .groupBy { it.actionType.ifBlank { "CHAT_REPLY" } }
            .map { (k, v) -> k to v.size }
            .sortedByDescending { it.second }
            .take(4)

        val topShortcuts = shortcuts
            .sortedByDescending { it.usageCount }
            .take(3)
            .map { it.title to it.usageCount }

        val topCat = slices.firstOrNull()
        val rec = when {
            expenses.isEmpty() && logs.isEmpty() ->
                "বাজেট বা ভয়েস কমান্ড ব্যবহার শুরু করলেই এখানে স্মার্ট বিশ্লেষণ ও পূর্বাভাস দেখাবে।"
            totalIncome > 0 && totalExpense > totalIncome ->
                "সতর্কতা: মোট ব্যয় (৳${totalExpense.toInt()}) আয়ের (৳${totalIncome.toInt()}) চেয়ে বেশি। অপ্রয়োজনীয় খরচ কমান।"
            topCat != null ->
                "সবচেয়ে বেশি খরচ হচ্ছে '${topCat.category}' খাতে (৳${topCat.amount.toInt()})। এই গতিতে ৩০ দিনে সম্ভাব্য খরচ ৳${projectedMonthly.toInt()}।"
            else ->
                "আপনি এ পর্যন্ত ${logs.size} টি কমান্ড চালিয়েছেন — শর্টকাট তৈরি করলে আরও দ্রুত কাজ হবে।"
        }

        return ShuvoInsightsSnapshot(
            totalExpense = totalExpense,
            totalIncome = totalIncome,
            netBalance = netBalance,
            projectedMonthlyExpense = projectedMonthly,
            categorySlices = slices,
            topIntents = topIntents,
            topShortcuts = topShortcuts,
            recommendationBn = rec,
            currentMonthExpense = currentMonthExpense,
            previousMonthExpense = previousMonthExpense,
            monthDeltaPercent = monthDeltaPercent,
            monthlyComparisonBn = comparisonBn,
        )
    }
}
