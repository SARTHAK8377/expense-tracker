package com.upitracker.app.recurring

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

/** One past debit, keyed by payee. */
data class PastPayment(val payeeKey: String, val label: String, val category: String, val amountPaise: Long, val date: LocalDate)

enum class Cadence { MONTHLY, WEEKLY }

data class RecurringCandidate(
    val payeeKey: String,
    val label: String,
    val category: String,
    /** The typical (median) amount. */
    val amountPaise: Long,
    val cadence: Cadence,
    /** Day of month (1–31) for monthly, ISO day of week (1 = Monday) for weekly. */
    val anchorDay: Int,
    val lastPaid: LocalDate,
    val nextDue: LocalDate,
    val occurrences: Int,
)

/**
 * Finds payments that repeat: same payee, a steady rhythm (monthly around the same date, or
 * weekly) and similar amounts. Known subscriptions qualify after 2 payments, anything else after 3.
 */
object RecurringDetector {

    val SUBSCRIPTION_WORDS = listOf(
        "netflix", "spotify", "hotstar", "prime", "youtube", "zee5", "sonyliv", "jiocinema", "apple", "icloud",
        "google play", "jio", "airtel", "vodafone", "bsnl", "act fibernet", "hathway", "tata play", "nobroker",
        "cult", "gym", "lic", "sip", "mutual fund",
    )

    private const val AMOUNT_TOLERANCE = 0.15
    private const val MONTHLY_DAY_SPREAD = 5

    fun detect(payments: List<PastPayment>, today: LocalDate): List<RecurringCandidate> =
        payments.groupBy { it.payeeKey }.mapNotNull { (_, list) -> candidateFor(list, today) }

    private val subscriptionRegex = Regex(SUBSCRIPTION_WORDS.joinToString("|", "(?<![a-z])(", ")(?![a-z])") { Regex.escape(it) })

    fun isSubscription(label: String): Boolean = subscriptionRegex.containsMatchIn(label.lowercase())

    private fun candidateFor(all: List<PastPayment>, today: LocalDate): RecurringCandidate? {
        // One payment per day: two orders on the same day are not a rhythm.
        val list = all.sortedBy { it.date }.distinctBy { it.date }.takeLast(6)
        val needed = if (isSubscription(list.last().label)) 2 else 3
        if (list.size < needed) return null

        val median = list.map { it.amountPaise }.sorted()[list.size / 2]
        if (median <= 0 || list.any { abs(it.amountPaise - median) > median * AMOUNT_TOLERANCE }) return null

        val gaps = list.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.date, b.date) }
        val last = list.last()
        val cadence = when {
            gaps.all { it in 26..35 } && daySpread(list.map { it.date.dayOfMonth }) <= MONTHLY_DAY_SPREAD -> Cadence.MONTHLY
            gaps.all { it in 6..8 } -> Cadence.WEEKLY
            else -> return null
        }
        // Stopped paying: no longer recurring.
        val stale = ChronoUnit.DAYS.between(last.date, today) > if (cadence == Cadence.MONTHLY) 45 else 12
        if (stale) return null

        val anchor = if (cadence == Cadence.MONTHLY) list.map { it.date.dayOfMonth }.sorted()[list.size / 2] else last.date.dayOfWeek.value
        return RecurringCandidate(
            payeeKey = last.payeeKey, label = last.label, category = last.category, amountPaise = median,
            cadence = cadence, anchorDay = anchor, lastPaid = last.date,
            nextDue = nextDue(cadence, anchor, last.date), occurrences = list.size,
        )
    }

    /** Spread of days of month, treating 30 → 2 as close (a payment that drifts over a month end). */
    private fun daySpread(days: List<Int>): Int {
        val plain = days.max() - days.min()
        val wrapped = days.map { if (it < 15) it + 31 else it }.let { it.max() - it.min() }
        return minOf(plain, wrapped)
    }

    /**
     * The due date after the instalment paid on [paidOn]. A payment settles the due date nearest to
     * it, so rent paid on 30 Oct for a 1 Nov due date makes the next one 1 Dec, not 1 Nov.
     */
    fun nextDue(cadence: Cadence, anchorDay: Int, paidOn: LocalDate): LocalDate = when (cadence) {
        Cadence.WEEKLY -> {
            val day = DayOfWeek.of(anchorDay)
            val settled = listOf(paidOn.with(TemporalAdjusters.previousOrSame(day)), paidOn.with(TemporalAdjusters.nextOrSame(day)))
                .minBy { abs(ChronoUnit.DAYS.between(it, paidOn)) }
            settled.plusWeeks(1)
        }
        Cadence.MONTHLY -> {
            fun at(m: YearMonth) = m.atDay(anchorDay.coerceAtMost(m.lengthOfMonth()))
            val month = YearMonth.from(paidOn)
            val settled = listOf(month.minusMonths(1), month, month.plusMonths(1)).map(::at)
                .minBy { abs(ChronoUnit.DAYS.between(it, paidOn)) }
            at(YearMonth.from(settled).plusMonths(1))
        }
    }

    /** Does a payment on [date] for [amountPaise] settle the instalment due on [due]? */
    fun settles(cadence: Cadence, typicalPaise: Long, due: LocalDate, amountPaise: Long, date: LocalDate): Boolean {
        val window = if (cadence == Cadence.MONTHLY) -5L..7L else -2L..2L
        val offset = ChronoUnit.DAYS.between(due, date)
        return offset in window && abs(amountPaise - typicalPaise) <= typicalPaise * AMOUNT_TOLERANCE
    }
}
