package com.upitracker.app.coach

import com.upitracker.app.budget.BudgetCalculator
import com.upitracker.app.budget.BudgetPeriod
import com.upitracker.app.budget.BudgetStatus
import com.upitracker.app.ui.formatRupeesWhole
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToLong

/** Steps 3, 5, 6 and 7 of spending management, as the coach cards label them. */
enum class CoachStep(val label: String, val emoji: String) {
    ANALYSE("Analyse", "🔍"),
    SAVINGS("Save", "💡"),
    GOALS("Goals", "🎯"),
    REVIEW("Review", "📋"),
}

/** A debit the coach looks at. [payee] is the display name. */
data class CoachPayment(val payee: String, val category: String, val amountPaise: Long, val time: LocalDateTime)

data class SubscriptionInfo(val label: String, val category: String, val monthlyPaise: Long)

data class MerchantStat(val label: String, val count: Int, val totalPaise: Long) {
    val averagePaise: Long get() = if (count == 0) 0 else totalPaise / count
}

/** One coach card. [text] is the exact, number-checked template; the AI may only reword it. */
data class Tip(val key: String, val step: CoachStep, val emoji: String, val text: String, val savingPaise: Long = 0)

data class InsightInput(
    val today: LocalDate,
    val period: BudgetPeriod,
    val thisMonth: List<CoachPayment>,
    /** Last month up to the same day, for like-for-like trends. */
    val lastMonthSoFar: List<CoachPayment>,
    /** The last three finished months, oldest first. */
    val pastMonths: List<List<CoachPayment>>,
    val status: BudgetStatus?,
    val categoryBudgets: Map<String, Long>,
    val subscriptions: List<SubscriptionInfo>,
    /** Last month's budget minus spent, if a budget was set. */
    val lastMonthResult: Long?,
)

/**
 * Works out the coach's tips from the user's own payments. Every number is computed here; the
 * on-device model never decides anything, it can only reword a finished sentence.
 */
object Insights {

    private val DELIVERY = listOf("swiggy", "zomato", "eatsure", "dominos", "pizza hut", "box8", "faasos", "behrouz", "eatclub", "kfc", "mcdonalds", "burger king")
    private val QUICK_COMMERCE = listOf("blinkit", "zepto", "instamart", "bbnow", "flipkart minutes", "swiggy instamart", "dunzo", "bigbasket")
    private val STREAMING = listOf("netflix", "hotstar", "prime", "spotify", "youtube", "zee5", "sonyliv", "jiocinema", "apple", "gaana", "wynk")
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    private fun has(text: String, words: List<String>) = words.any { text.lowercase().contains(it) }
    private fun money(paise: Long) = formatRupeesWhole(paise)
    private fun roundTo(paise: Long, step: Long) = (paise.toDouble() / step).roundToLong() * step

    fun tips(input: InsightInput): List<Tip> {
        val p = input.period.key
        val month = input.thisMonth
        return buildList {
            // ---- 3. Analyse ----
            input.status?.takeIf { it.total.budgetPaise > 0 }?.let { s ->
                val over = s.forecastPaise - s.total.budgetPaise
                if (over > 0 && s.daysLeft >= 3 && input.period.daysElapsed(input.today) >= 5) {
                    // The forecast counts today as spent, so spread the cut over the days after it.
                    val daysAfterToday = (input.period.days - input.period.daysElapsed(input.today)).coerceAtLeast(1)
                    val perDay = roundTo(over / daysAfterToday, 1_000).coerceAtLeast(1_000)
                    add(Tip("pace:$p", CoachStep.ANALYSE, "📈",
                        "At this pace you'll spend ${money(s.forecastPaise)} this month, ${money(over)} over your budget. " +
                            "Spending ${money(perDay)} a day less keeps you on track."))
                }
            }

            trend(month, input.lastMonthSoFar)?.let { (cat, now, before) ->
                val pct = ((now - before) * 100 / before).toInt()
                add(Tip("trend:$cat:$p", CoachStep.ANALYSE, "↗️",
                    "$cat is up $pct% on the same point last month: ${money(now)} so far, against ${money(before)}."))
            }

            month.filter { it.amountPaise < 10_000 }.takeIf { it.size >= 20 }?.let { small ->
                add(Tip("small:$p", CoachStep.ANALYSE, "🪙",
                    "${small.size} payments under ₹100 this month add up to ${money(small.sumOf { it.amountPaise })}."))
            }

            month.filter { it.time.hour >= 23 || it.time.hour < 4 }.takeIf { l -> l.size >= 3 && l.sumOf { it.amountPaise } >= 100_000 }?.let { late ->
                add(Tip("late:$p", CoachStep.ANALYSE, "🌙",
                    "${money(late.sumOf { it.amountPaise })} spent between 11 PM and 4 AM this month, across ${late.size} payments."))
            }

            addAll(unusual(month, input.pastMonths.flatten()))
            addAll(duplicates(month))

            // ---- 5. Find savings ----
            // Food only: "Swiggy Instamart" is a grocery order, not a meal you could cook.
            month.filter { it.category == "Food" && has(it.payee, DELIVERY) }.takeIf { it.size >= 6 }?.let { orders ->
                val total = orders.sumOf { it.amountPaise }
                // A home-cooked meal costs roughly 40% of a delivered one.
                val saving = roundTo(total / 3 * 6 / 10, 10_000)
                add(Tip("delivery:$p", CoachStep.SAVINGS, "🛵",
                    "${orders.size} food-delivery orders this month, ${money(total)} in total. " +
                        "Cooking a third of those meals at home would save about ${money(saving)}.", saving))
            }

            month.filter { has(it.payee, QUICK_COMMERCE) && it.amountPaise < 30_000 }.takeIf { it.size >= 5 }?.let { small ->
                // About ₹30 of delivery and handling fees on a small order; batching halves the orders.
                val saving = (small.size / 2) * 3_000L
                add(Tip("quick:$p", CoachStep.SAVINGS, "🛒",
                    "${small.size} quick-commerce orders under ₹300 this month. Grouping them into fewer, bigger orders " +
                        "would save about ${money(saving)} in delivery and handling fees.", saving))
            }

            input.subscriptions.filter { it.category == "Entertainment" || has(it.label, STREAMING) }.takeIf { it.size >= 2 }?.let { subs ->
                val monthly = subs.sumOf { it.monthlyPaise }
                val cheapestYear = subs.minOf { it.monthlyPaise } * 12
                add(Tip("streaming:$p", CoachStep.SAVINGS, "📺",
                    "You pay for ${subs.size} streaming subscriptions: ${money(monthly)} a month, ${money(monthly * 12)} a year. " +
                        "Dropping the one you use least saves at least ${money(cheapestYear)} a year.", cheapestYear / 12))
            }

            // ---- 6. Goals ----
            input.lastMonthResult?.takeIf { it > 0 }?.let { unspent ->
                add(Tip("unspent:$p", CoachStep.GOALS, "🎯",
                    "You finished last month ${money(unspent)} under budget. Put it towards a savings goal?"))
            }

            // ---- 7. Review and adjust ----
            // Months before the app had any payments would read as ₹0 months and drag the average down.
            val monthsWithData = input.pastMonths.filter { it.isNotEmpty() }
            for ((cat, budget) in input.categoryBudgets) {
                val spends = monthsWithData.map { m -> m.filter { it.category == cat }.sumOf { it.amountPaise } }
                val overCount = spends.count { it > budget }
                if (spends.size >= 2 && overCount >= 2) {
                    val avg = spends.sum() / spends.size
                    val suggested = BudgetCalculator.suggestedBudget(spends)
                    add(Tip("streak:$cat:$p", CoachStep.REVIEW, "🔁",
                        "$cat went over its ${money(budget)} budget in $overCount of the last ${spends.size} months, averaging ${money(avg)}. " +
                            "Raise the budget to ${money(suggested)}, or cut about ${money((avg - budget).coerceAtLeast(0))} a month."))
                }
            }
        }
    }

    /**
     * Category with the biggest rise (at least 30% and ₹1,000) against last month at the same point.
     * Last month needs at least ₹500 there, or a few rupees turn into "up 2900%".
     */
    private fun trend(now: List<CoachPayment>, before: List<CoachPayment>): Triple<String, Long, Long>? {
        val a = now.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
        val b = before.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
        return a.mapNotNull { (cat, spent) ->
            val prev = b[cat] ?: return@mapNotNull null
            if (prev >= 50_000 && spent - prev >= 100_000 && spent * 10 >= prev * 13) Triple(cat, spent, prev) else null
        }.maxByOrNull { (_, s, p) -> s.toDouble() / p }
    }

    /** Payments at least 3× (and ₹2,000) above the usual for their category; needs some history. */
    private fun unusual(month: List<CoachPayment>, history: List<CoachPayment>): List<Tip> {
        val usual = (history + month).groupBy { it.category }
            .filterValues { it.size >= 5 }
            .mapValues { (_, l) -> l.map { it.amountPaise }.sorted()[l.size / 2] }
        return month.mapNotNull { t ->
            val median = usual[t.category] ?: return@mapNotNull null
            if (median <= 0 || t.amountPaise < 200_000 || t.amountPaise < median * 3) return@mapNotNull null
            val times = (t.amountPaise / median).toInt()
            Tip("unusual:${t.payee}:${t.time.toLocalDate()}:${t.amountPaise}", CoachStep.ANALYSE, "⚠️",
                "${money(t.amountPaise)} to ${t.payee} on ${t.time.format(dayMonth)} is about ${times}× your usual ${t.category} payment.")
        }.take(2)
    }

    /** Same payee and amount twice within 10 minutes: maybe charged twice. */
    private fun duplicates(month: List<CoachPayment>): List<Tip> =
        month.sortedBy { it.time }.zipWithNext().mapNotNull { (a, b) ->
            val minutes = ChronoUnit.MINUTES.between(a.time, b.time)
            if (a.payee == b.payee && a.amountPaise == b.amountPaise && minutes in 0..10) {
                Tip("double:${a.payee}:${a.time}", CoachStep.ANALYSE, "👯",
                    "${money(a.amountPaise)} to ${a.payee} twice within ${minutes.coerceAtLeast(1)} minutes on ${a.time.format(dayMonth)}. " +
                        "Check you weren't charged twice.")
            } else {
                null
            }
        }.take(2)

    fun topMerchants(payments: List<CoachPayment>, count: Int = 5): List<MerchantStat> =
        payments.groupBy { it.payee }
            .map { (label, l) -> MerchantStat(label, l.size, l.sumOf { it.amountPaise }) }
            .sortedByDescending { it.totalPaise }
            .take(count)
}

/** Checks the on-device model's rewording of a tip: same numbers, nothing invented, still short. */
object CoachText {
    private val NUMBER = Regex("""\d[\d,]*(?:\.\d+)?""")

    fun numbers(text: String): Set<String> = NUMBER.findAll(text).map { it.value.replace(",", "") }.toSet()

    fun accept(template: String, rewrite: String?): Boolean {
        val r = rewrite?.trim().orEmpty()
        if (r.isEmpty() || r.length > 320 || r.length < template.length / 3) return false
        return numbers(template) == numbers(r)
    }

    val instruction = """
        You rewrite short money tips for a personal expense app used in India.
        Rewrite the tip in one or two warm, plain sentences, speaking to the user as "you".
        Keep every number and rupee amount exactly as written. Do not add any number, fact or advice that is not in the tip.
    """.trimIndent()

    val examples = listOf(
        "Rewrite: 9 food-delivery orders this month, ₹2,700 in total. Cooking a third of those meals at home would save about ₹500." to
            "You've ordered food 9 times this month, ₹2,700 in all. Cook a third of those meals at home and you'd keep about ₹500.",
        "Rewrite: 24 payments under ₹100 this month add up to ₹1,480." to
            "Those little payments add up: 24 of them under ₹100 have come to ₹1,480 this month.",
    )

    fun prompt(template: String) = "Rewrite: $template"
}
