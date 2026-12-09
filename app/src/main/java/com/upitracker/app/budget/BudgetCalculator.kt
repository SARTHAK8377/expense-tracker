package com.upitracker.app.budget

import java.time.LocalDate

/** A payment that counts against the budget (debit, not excluded). */
data class Spend(val category: String, val amountPaise: Long, val date: LocalDate)

/** What the user set: a monthly total and optional amounts set aside for some categories. */
data class BudgetConfig(val totalPaise: Long, val categoryBudgets: Map<String, Long>) {
    val allocatedPaise: Long get() = categoryBudgets.values.sum()

    /** Money not set aside for a specific category. */
    val everythingElsePaise: Long get() = (totalPaise - allocatedPaise).coerceAtLeast(0)

    /** Category budgets add up to more than the total. */
    val overAllocatedPaise: Long get() = (allocatedPaise - totalPaise).coerceAtLeast(0)
}

/** What one finished month counted toward the budget (one-off big payments left out). */
data class MonthSpend(val period: BudgetPeriod, val paise: Long)

data class CategorySuggestion(val usualPaise: Long, val lastPaise: Long, val suggestedPaise: Long)

enum class SuggestionBasis {
    /** Your usual month: last month was at or above it. */
    USUAL,
    /** Last month plus a 10% cushion: you spent less than usual, so keep it that way. */
    LAST_MONTH,
}

/** A budget worked out from the last few finished months. */
data class BudgetSuggestion(
    /** Months with data, oldest first. */
    val months: List<MonthSpend>,
    /** Middle of those months, so one odd month can't drag it around. */
    val usualPaise: Long,
    val lastPaise: Long,
    val suggestedPaise: Long,
    val basis: SuggestionBasis,
    /** One-off big payments left out of the numbers above. */
    val oneOffsPaise: Long,
    val categories: Map<String, CategorySuggestion>,
)

data class BudgetLine(val id: String, val name: String, val budgetPaise: Long, val spentPaise: Long) {
    val remainingPaise: Long get() = budgetPaise - spentPaise
    val fraction: Float get() = if (budgetPaise <= 0) (if (spentPaise > 0) 1f else 0f) else spentPaise.toFloat() / budgetPaise
}

data class BudgetStatus(
    val period: BudgetPeriod,
    /** Total budget for this month including past-month adjustments. */
    val total: BudgetLine,
    val categories: List<BudgetLine>,
    /** Null when no category budgets are set (then it would just repeat the total). */
    val everythingElse: BudgetLine?,
    val adjustmentPaise: Long,
    val upcomingPaise: Long,
    val safeToSpendTodayPaise: Long,
    val forecastPaise: Long,
    val daysLeft: Int,
) {
    val lines: List<BudgetLine> get() = listOf(total) + categories + listOfNotNull(everythingElse)
}

object BudgetCalculator {
    const val TOTAL = "total"
    const val EVERYTHING_ELSE = "else"

    fun status(
        config: BudgetConfig,
        adjustmentPaise: Long,
        period: BudgetPeriod,
        today: LocalDate,
        spends: List<Spend>,
        upcomingPaise: Long = 0,
    ): BudgetStatus {
        val inPeriod = spends.filter { it.date in period }
        val spent = inPeriod.sumOf { it.amountPaise }
        val byCategory = inPeriod.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }

        val categories = config.categoryBudgets.map { (cat, amount) ->
            BudgetLine("cat:$cat", cat, amount, byCategory[cat] ?: 0)
        }.sortedByDescending { it.budgetPaise }
        val elseSpent = byCategory.filterKeys { it !in config.categoryBudgets }.values.sum()
        val everythingElse = if (config.categoryBudgets.isEmpty()) null
        else BudgetLine(EVERYTHING_ELSE, "Everything else", config.everythingElsePaise, elseSpent)

        val budget = config.totalPaise + adjustmentPaise
        val daysLeft = period.daysLeft(today)
        val safe = ((budget - spent - upcomingPaise).coerceAtLeast(0)) / daysLeft
        val forecast = spent * period.days / period.daysElapsed(today)

        return BudgetStatus(
            period = period,
            total = BudgetLine(TOTAL, "Total", budget, spent),
            categories = categories,
            everythingElse = everythingElse,
            adjustmentPaise = adjustmentPaise,
            upcomingPaise = upcomingPaise,
            safeToSpendTodayPaise = safe,
            forecastPaise = forecast,
            daysLeft = daysLeft,
        )
    }

    /** Budget minus spent for a finished month: positive = unspent, negative = overspent. */
    fun result(budgetPaise: Long, spends: List<Spend>, period: BudgetPeriod): Long =
        budgetPaise - spends.filter { it.date in period }.sumOf { it.amountPaise }

    /**
     * What to budget, judging by the finished months in [past] (newest first). A budget is there
     * to keep spending in check, so it never asks for more than you actually needed lately:
     * - one-off big payments (≥ 3× that category's usual payment and ≥ ₹2,000) are left out;
     * - "usual" is the middle month of those with data (months before the app had any are skipped);
     * - the suggestion is the lower of your usual month and last month + 10%, rounded up to ₹500.
     * The same rule per category. Null when there is no finished month to go on.
     */
    fun suggest(past: List<BudgetPeriod>, spends: List<Spend>): BudgetSuggestion? {
        val inPast = spends.filter { s -> past.any { s.date in it } }
        val oneOff = oneOffs(inPast)
        val kept = inPast.filterIndexed { i, _ -> i !in oneOff }
        // Oldest first; a month counts once it has any payment (one-offs included).
        val periods = past.filter { p -> inPast.any { it.date in p } }.reversed()
        if (periods.isEmpty()) return null
        val byMonth = periods.map { p -> kept.filter { it.date in p } }
        val totals = byMonth.map { m -> m.sumOf { it.amountPaise }.coerceAtLeast(0) }

        val usual = median(totals)
        val last = totals.last()
        val cushioned = last * 11 / 10
        val categories = kept.map { it.category }.distinct().associateWith { cat ->
            val perMonth = byMonth.map { m -> m.filter { it.category == cat }.sumOf { it.amountPaise }.coerceAtLeast(0) }
            val usualCat = median(perMonth)
            val lastCat = perMonth.last()
            // Nothing there last month: don't budget ₹0, fall back to the usual.
            val target = if (lastCat == 0L) usualCat else minOf(usualCat, lastCat * 11 / 10)
            CategorySuggestion(usualCat, lastCat, roundUp(target, 50_000))
        }.filterValues { it.suggestedPaise > 0 }

        // A last month that nets to ₹0 (everything refunded, say) says nothing: use the usual.
        val useLast = last > 0 && cushioned < usual
        return BudgetSuggestion(
            months = periods.zip(totals) { p, t -> MonthSpend(p, t) },
            usualPaise = usual,
            lastPaise = last,
            suggestedPaise = roundUp(if (useLast) cushioned else usual, 50_000),
            basis = if (useLast) SuggestionBasis.LAST_MONTH else SuggestionBasis.USUAL,
            oneOffsPaise = inPast.filterIndexed { i, s -> i in oneOff && s.amountPaise > 0 }.sumOf { it.amountPaise },
            categories = categories,
        )
    }

    /** Indexes of one-off big payments: ≥ 3× the category's middle payment and ≥ ₹2,000 (needs 3+ payments to judge). */
    private fun oneOffs(spends: List<Spend>): Set<Int> {
        val usualPayment = spends.filter { it.amountPaise > 0 }.groupBy { it.category }
            .filterValues { it.size >= 3 }
            .mapValues { (_, l) -> median(l.map { it.amountPaise }) }
        // By size either way: the refund of a one-off TV is a one-off too, or it would wipe out a month.
        return spends.indices.filter { i ->
            val s = spends[i]
            val usual = usualPayment[s.category] ?: return@filter false
            val size = kotlin.math.abs(s.amountPaise)
            size >= 200_000 && size >= usual * 3
        }.toSet()
    }

    private fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    private fun roundUp(paise: Long, step: Long): Long = ((paise + step - 1) / step) * step

    /** Average of [amounts] rounded up to the next [step] (₹500 = 50,000 paise by default). */
    fun suggestedBudget(amounts: List<Long>, step: Long = 50_000): Long {
        if (amounts.isEmpty()) return 0
        val avg = amounts.sum() / amounts.size
        return ((avg + step - 1) / step) * step
    }
}
