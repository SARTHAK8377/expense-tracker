package com.upitracker.app.ui

import com.upitracker.app.data.FlowKind
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.ui.transactions.MonthSummaryData
import com.upitracker.app.ui.transactions.PaymentsTable
import com.upitracker.app.ui.transactions.TableFilter
import com.upitracker.app.ui.transactions.TableSort
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class PaymentsViewsTest {
    private val month = YearMonth.of(2026, 11)

    private fun txn(
        id: Long, rupees: Long, day: Int, category: String = "Food & Dining", name: String = "Shop $id",
        type: String = "DEBIT", flow: String? = null,
    ) = TransactionEntity(
        id = id, amountPaise = rupees * 100, type = type, payeeName = name, payeeVpa = null, payeeKind = "MERCHANT",
        accountLast4 = null, reference = null, institution = "HDFC", source = "SMS", sourceKey = "k$id",
        timestamp = LocalDate.of(2026, 11, day).startMillis() + id * 60_000, category = category, note = null,
        needsReview = false, rawText = "", flow = flow,
    )

    private val payments = listOf(
        txn(1, 300, 2, name = "Zepto", category = "Groceries"),
        txn(2, 700, 2, name = "Swiggy"),
        txn(3, 1_000, 5, name = "ramesh", category = "Personal Transfers"),
        txn(4, 5_000, 6, name = "HDFC Card", flow = FlowKind.CARD_BILL),
        txn(5, 2_000, 7, name = "Salary", type = "CREDIT", category = "Money In"),
    )

    @Test fun summaryHasDailyTotalsAndShares() {
        val s = MonthSummaryData.of(month, payments)
        assertEquals(30, s.daily.size)
        assertEquals(1_000_00L, s.daily[1]) // 2 Nov: Zepto + Swiggy
        assertEquals(0L, s.daily[5]) // the card bill isn't spending
        assertEquals(listOf("Personal Transfers", "Food & Dining", "Groceries"), s.shares.map { it.category })
        assertEquals(0.5f, s.shares.first().share, 0.001f)
        assertEquals(2_000_00L, s.moneyIn)
        // "Money in" picked: the received amount per day, not ₹0 of spending.
        val received = MonthSummaryData.of(month, payments.filter { it.category == "Money In" })
        assertEquals(2_000_00L, received.moneyIn)
        assertEquals(2_000_00L, received.dailyIn[6])
        assertEquals(0L, received.daily.sum())
    }

    @Test fun tableFiltersAndSorts() {
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), PaymentsTable.rows(payments, TableFilter.ALL, TableSort.NEWEST).map { it.id })
        assertEquals(listOf(3L, 2L, 1L), PaymentsTable.rows(payments, TableFilter.SPENDING, TableSort.BIGGEST).map { it.id })
        assertEquals(listOf(5L), PaymentsTable.rows(payments, TableFilter.MONEY_IN, TableSort.NEWEST).map { it.id })
        // Budget: purchases only, minus "not in budget" and events taken out of the budget.
        val withOut = payments + txn(6, 400, 8).copy(excludeFromBudget = true) + txn(7, 900, 9).copy(eventId = 42)
        assertEquals(listOf(3L, 2L, 1L), PaymentsTable.rows(withOut, TableFilter.BUDGET, TableSort.NEWEST, eventsOut = setOf(42L)).map { it.id })
        assertEquals(listOf(7L, 3L, 2L, 1L), PaymentsTable.rows(withOut, TableFilter.BUDGET, TableSort.NEWEST).map { it.id })
        // Names sort ignoring letter case: "ramesh" sits between "HDFC Card" and "Salary".
        assertEquals(listOf("HDFC Card", "ramesh", "Salary", "Swiggy", "Zepto"), PaymentsTable.rows(payments, TableFilter.ALL, TableSort.NAME).map { it.payeeName })
    }
}
