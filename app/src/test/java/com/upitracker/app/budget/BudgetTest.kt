package com.upitracker.app.budget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class BudgetPeriodTest {
    @Test fun defaultStartsOnFirst() {
        val p = BudgetPeriod.containing(LocalDate.of(2026, 11, 14), 1)
        assertEquals(LocalDate.of(2026, 11, 1), p.start)
        assertEquals(LocalDate.of(2026, 12, 1), p.endExclusive)
        assertEquals(30, p.days)
        assertEquals("2026-11", p.key)
    }

    @Test fun salaryDayStart() {
        // Start day 25: 10 Nov belongs to the period that began on 25 Oct.
        val p = BudgetPeriod.containing(LocalDate.of(2026, 11, 10), 25)
        assertEquals(LocalDate.of(2026, 10, 25), p.start)
        assertEquals(LocalDate.of(2026, 11, 25), p.endExclusive)
        assertEquals("2026-10", p.key)
        assertTrue(LocalDate.of(2026, 11, 24) in p)
        assertFalse(LocalDate.of(2026, 11, 25) in p)
    }

    @Test fun previousPeriod() {
        val p = BudgetPeriod.forMonth(YearMonth.of(2026, 1), 1).previous(1)
        assertEquals(LocalDate.of(2025, 12, 1), p.start)
    }

    @Test fun daysLeftCountsToday() {
        val p = BudgetPeriod.forMonth(YearMonth.of(2026, 11), 1)
        assertEquals(1, p.daysLeft(LocalDate.of(2026, 11, 30)))
        assertEquals(30, p.daysLeft(LocalDate.of(2026, 11, 1)))
    }
}

class BudgetCalculatorTest {
    private val nov = BudgetPeriod.forMonth(YearMonth.of(2026, 11), 1)
    private fun d(day: Int) = LocalDate.of(2026, 11, day)

    @Test fun everythingElseIsTheRest() {
        val c = BudgetConfig(10_000_00, mapOf("Food" to 1_000_00, "Travel" to 2_000_00))
        assertEquals(7_000_00, c.everythingElsePaise)
        assertEquals(0, c.overAllocatedPaise)
        assertEquals(500_00, BudgetConfig(1_000_00, mapOf("Food" to 1_500_00)).overAllocatedPaise)
    }

    @Test fun statusSplitsCategoriesAndEverythingElse() {
        val c = BudgetConfig(10_000_00, mapOf("Food" to 4_000_00))
        val spends = listOf(
            Spend("Food", 1_500_00, d(3)), Spend("Food", 1_700_00, d(9)),
            Spend("Travel", 800_00, d(5)), Spend("Shopping", 1_000_00, d(10)),
            Spend("Food", 999_00, LocalDate.of(2026, 10, 30)), // last month: ignored
        )
        val s = BudgetCalculator.status(c, adjustmentPaise = 0, period = nov, today = d(10), spends = spends)
        assertEquals(5_000_00, s.total.spentPaise)
        assertEquals(3_200_00, s.categories.single().spentPaise)
        assertEquals(1_800_00, s.everythingElse!!.spentPaise)
        assertEquals(6_000_00, s.everythingElse!!.budgetPaise)
        // ₹5,000 left over 21 days (10th to 30th).
        assertEquals(5_000_00 / 21, s.safeToSpendTodayPaise)
        // ₹5,000 in 10 days → ₹15,000 over 30.
        assertEquals(15_000_00, s.forecastPaise)
    }

    @Test fun adjustmentAndUpcomingAffectSafeToSpend() {
        val c = BudgetConfig(10_000_00, emptyMap())
        val s = BudgetCalculator.status(c, adjustmentPaise = 2_000_00, period = nov, today = d(21), spends = listOf(Spend("Food", 6_000_00, d(2))), upcomingPaise = 1_000_00)
        assertEquals(12_000_00, s.total.budgetPaise)
        assertNull(s.everythingElse)
        assertEquals((12_000_00 - 6_000_00 - 1_000_00) / 10, s.safeToSpendTodayPaise)
    }

    @Test fun resultSign() {
        assertEquals(5_000_00, BudgetCalculator.result(10_000_00, listOf(Spend("Food", 5_000_00, d(4))), nov))
        assertEquals(-2_000_00, BudgetCalculator.result(10_000_00, listOf(Spend("Food", 12_000_00, d(4))), nov))
    }

    @Test fun suggestedBudgetRoundsUpTo500() {
        assertEquals(5_500_00, BudgetCalculator.suggestedBudget(listOf(5_200_00, 5_400_00, 5_100_00)))
        assertEquals(5_000_00, BudgetCalculator.suggestedBudget(listOf(5_000_00)))
    }

    @Test fun suggestionAveragesFinishedMonthsWithSpending() {
        val oct = nov.previous(1)
        val sep = oct.previous(1)
        val aug = sep.previous(1) // nothing recorded yet: left out
        val spends = listOf(
            Spend("Food", 30_000_00, LocalDate.of(2026, 10, 5)), Spend("Travel", 12_300_00, LocalDate.of(2026, 10, 20)),
            Spend("Food", 26_000_00, LocalDate.of(2026, 9, 12)),
            Spend("Food", 99_000_00, d(2)), // this month: not part of the suggestion
        )
        val s = BudgetCalculator.suggest(listOf(oct, sep, aug), spends)!!
        assertEquals(listOf(sep, oct), s.months.map { it.period }) // oldest first, August skipped
        assertEquals(listOf(26_000_00L, 42_300_00L), s.months.map { it.paise })
        assertEquals(34_150_00, s.usualPaise) // middle of the two
        assertEquals(34_500_00, s.suggestedPaise) // rounded up to ₹500
        assertEquals(SuggestionBasis.USUAL, s.basis)
        assertEquals(CategorySuggestion(28_000_00, 30_000_00, 28_000_00), s.categories["Food"])
        assertEquals(CategorySuggestion(6_150_00, 12_300_00, 6_500_00), s.categories["Travel"])
        assertNull(BudgetCalculator.suggest(listOf(aug), spends))
    }

    @Test fun afterASmallMonthSuggestionStaysNearIt() {
        // ₹60k and ₹58k, then ₹22k last month: don't tell someone who spent ₹22k to budget ₹47k.
        val oct = nov.previous(1)
        val sep = oct.previous(1)
        val aug = sep.previous(1)
        val spends = listOf(
            Spend("Food", 60_000_00, LocalDate.of(2026, 8, 10)),
            Spend("Food", 58_000_00, LocalDate.of(2026, 9, 10)),
            Spend("Food", 22_000_00, LocalDate.of(2026, 10, 10)),
        )
        val s = BudgetCalculator.suggest(listOf(oct, sep, aug), spends)!!
        assertEquals(58_000_00, s.usualPaise)
        assertEquals(24_500_00, s.suggestedPaise) // ₹22,000 + 10% = ₹24,200 → ₹24,500
        assertEquals(SuggestionBasis.LAST_MONTH, s.basis)
    }

    @Test fun oneOffBigPaymentsAreLeftOut() {
        val oct = nov.previous(1)
        val spends = listOf(500L, 600L, 700L, 30_000L).map { Spend("Shopping", it * 100, LocalDate.of(2026, 10, 5)) }
        val s = BudgetCalculator.suggest(listOf(oct), spends)!!
        assertEquals(30_000_00, s.oneOffsPaise) // a laptop, say: ≥ 3× the usual ₹650 and ≥ ₹2,000
        assertEquals(1_800_00, s.lastPaise)
        assertEquals(2_000_00, s.suggestedPaise)
    }

    @Test fun refundOfAOneOffIsLeftOutToo() {
        // A ₹40,000 TV bought and returned: neither half should make October look like ₹0.
        val oct = nov.previous(1)
        val spends = listOf(500L, 600L, 700L).map { Spend("Shopping", it * 100, LocalDate.of(2026, 10, 3)) } +
            Spend("Shopping", 40_000_00, LocalDate.of(2026, 10, 5)) + Spend("Shopping", -40_000_00, LocalDate.of(2026, 10, 9))
        val s = BudgetCalculator.suggest(listOf(oct), spends)!!
        assertEquals(1_800_00, s.lastPaise)
        assertEquals(40_000_00, s.oneOffsPaise)
    }

    @Test fun refundsTakeOffSpending() {
        val oct = nov.previous(1)
        val spends = listOf(Spend("Shopping", 3_000_00, LocalDate.of(2026, 10, 5)), Spend("Shopping", -1_000_00, LocalDate.of(2026, 10, 9)))
        assertEquals(2_000_00, BudgetCalculator.suggest(listOf(oct), spends)!!.lastPaise)
    }
}

class BudgetCarryForwardTest {
    private val plans = listOf(
        com.upitracker.app.data.BudgetPlanEntity("2026-08", 20_000_00),
        com.upitracker.app.data.BudgetPlanEntity("2026-11", 25_000_00),
    )

    @Test fun budgetRepeatsEveryMonthUntilChanged() {
        assertNull(BudgetRepository.planFor(plans, "2026-07"))
        assertEquals(20_000_00L, BudgetRepository.planFor(plans, "2026-08"))
        assertEquals(20_000_00L, BudgetRepository.planFor(plans, "2026-10"))
        assertEquals(25_000_00L, BudgetRepository.planFor(plans, "2026-11"))
        assertEquals(25_000_00L, BudgetRepository.planFor(plans, "2027-06"))
    }

    @Test fun removingTheBudgetStopsItFromThenOn() {
        val removed = plans + com.upitracker.app.data.BudgetPlanEntity("2026-12", 0)
        assertEquals(25_000_00L, BudgetRepository.planFor(removed, "2026-11"))
        assertNull(BudgetRepository.planFor(removed, "2027-01"))
    }
}
