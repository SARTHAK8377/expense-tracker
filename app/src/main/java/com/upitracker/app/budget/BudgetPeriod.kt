package com.upitracker.app.budget

import java.time.LocalDate
import java.time.YearMonth

/**
 * One budget month: from [start] up to (not including) [endExclusive]. With a start day of 25,
 * "the November budget" runs 25 Nov – 24 Dec. Named by the calendar month it starts in.
 */
data class BudgetPeriod(val start: LocalDate, val endExclusive: LocalDate) {
    /** "2026-11": stable id for storage and alerts. */
    val key: String get() = YearMonth.from(start).toString()
    val days: Int get() = (endExclusive.toEpochDay() - start.toEpochDay()).toInt()
    val lastDay: LocalDate get() = endExclusive.minusDays(1)

    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && date.isBefore(endExclusive)

    /** Days from [today] to the end, counting today. */
    fun daysLeft(today: LocalDate): Int = (endExclusive.toEpochDay() - today.toEpochDay()).toInt().coerceAtLeast(1)

    /** Days from the start to [today], counting both. */
    fun daysElapsed(today: LocalDate): Int = (today.toEpochDay() - start.toEpochDay() + 1).toInt().coerceIn(1, days)

    fun previous(startDay: Int): BudgetPeriod = forMonth(YearMonth.from(start).minusMonths(1), startDay)

    companion object {
        private fun startOf(month: YearMonth, startDay: Int): LocalDate =
            month.atDay(startDay.coerceIn(1, month.lengthOfMonth()))

        fun forMonth(month: YearMonth, startDay: Int) =
            BudgetPeriod(startOf(month, startDay), startOf(month.plusMonths(1), startDay))

        fun containing(date: LocalDate, startDay: Int): BudgetPeriod {
            val month = YearMonth.from(date)
            val period = forMonth(month, startDay)
            return if (date.isBefore(period.start)) forMonth(month.minusMonths(1), startDay) else period
        }
    }
}
