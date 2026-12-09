package com.upitracker.app.recurring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecurringDetectorTest {
    private fun pay(key: String, label: String, amount: Long, date: LocalDate, cat: String = "Rent") =
        PastPayment(key, label, cat, amount, date)

    private val today = LocalDate.of(2026, 10, 30)

    @Test fun monthlyRent() {
        val list = listOf(
            pay("r", "RAMESH KUMAR", 8_000_00, LocalDate.of(2026, 7, 5)),
            pay("r", "RAMESH KUMAR", 8_000_00, LocalDate.of(2026, 8, 4)),
            pay("r", "RAMESH KUMAR", 8_000_00, LocalDate.of(2026, 9, 6)),
            pay("r", "RAMESH KUMAR", 8_000_00, LocalDate.of(2026, 10, 5)),
        )
        val c = RecurringDetector.detect(list, today).single()
        assertEquals(Cadence.MONTHLY, c.cadence)
        assertEquals(5, c.anchorDay)
        assertEquals(LocalDate.of(2026, 11, 5), c.nextDue)
        assertEquals(8_000_00, c.amountPaise)
    }

    @Test fun subscriptionAfterTwo() {
        val list = listOf(
            pay("n", "Netflix", 649_00, LocalDate.of(2026, 9, 12), "Entertainment"),
            pay("n", "Netflix", 649_00, LocalDate.of(2026, 10, 12), "Entertainment"),
        )
        assertEquals(1, RecurringDetector.detect(list, today).size)
    }

    @Test fun twoOrdinaryPaymentsAreNotEnough() {
        val list = listOf(
            pay("x", "SHYAM", 500_00, LocalDate.of(2026, 9, 12)),
            pay("x", "SHYAM", 500_00, LocalDate.of(2026, 10, 12)),
        )
        assertTrue(RecurringDetector.detect(list, today).isEmpty())
    }

    @Test fun irregularAmountsAreNotRecurring() {
        val list = listOf(
            pay("s", "Swiggy", 300_00, LocalDate.of(2026, 8, 10)),
            pay("s", "Swiggy", 650_00, LocalDate.of(2026, 9, 10)),
            pay("s", "Swiggy", 420_00, LocalDate.of(2026, 10, 10)),
        )
        assertTrue(RecurringDetector.detect(list, today).isEmpty())
    }

    @Test fun weeklyMaid() {
        val list = (0..3).map { pay("m", "SUNITA", 500_00, LocalDate.of(2026, 10, 3).plusWeeks(it.toLong())) }
        val c = RecurringDetector.detect(list, today).single()
        assertEquals(Cadence.WEEKLY, c.cadence)
        assertEquals(LocalDate.of(2026, 10, 31), c.nextDue)
    }

    @Test fun stoppedPaymentsAreDropped() {
        val list = listOf(
            pay("r", "OLD FLAT", 8_000_00, LocalDate.of(2026, 3, 5)),
            pay("r", "OLD FLAT", 8_000_00, LocalDate.of(2026, 4, 5)),
            pay("r", "OLD FLAT", 8_000_00, LocalDate.of(2026, 5, 5)),
        )
        assertTrue(RecurringDetector.detect(list, today).isEmpty())
    }

    @Test fun earlyPaymentSettlesTheNearestDueDate() {
        // Rent due on the 1st, paid on 30 Oct: that was November's, so next is 1 Dec.
        assertEquals(LocalDate.of(2026, 12, 1), RecurringDetector.nextDue(Cadence.MONTHLY, 1, LocalDate.of(2026, 10, 30)))
        assertEquals(LocalDate.of(2026, 12, 5), RecurringDetector.nextDue(Cadence.MONTHLY, 5, LocalDate.of(2026, 11, 3)))
        assertEquals(LocalDate.of(2027, 2, 28), RecurringDetector.nextDue(Cadence.MONTHLY, 31, LocalDate.of(2027, 1, 31)))
    }

    @Test fun settlesWindow() {
        val due = LocalDate.of(2026, 11, 5)
        assertTrue(RecurringDetector.settles(Cadence.MONTHLY, 8_000_00, due, 8_100_00, LocalDate.of(2026, 11, 2)))
        assertTrue(RecurringDetector.settles(Cadence.MONTHLY, 8_000_00, due, 8_000_00, LocalDate.of(2026, 11, 12)))
        assertFalse(RecurringDetector.settles(Cadence.MONTHLY, 8_000_00, due, 8_000_00, LocalDate.of(2026, 11, 20)))
        assertFalse(RecurringDetector.settles(Cadence.MONTHLY, 8_000_00, due, 5_000_00, LocalDate.of(2026, 11, 5)))
    }

    @Test fun subscriptionWordsMatchWholeWords() {
        assertTrue(RecurringDetector.isSubscription("NETFLIX COM"))
        assertTrue(RecurringDetector.isSubscription("Airtel Payments"))
        assertFalse(RecurringDetector.isSubscription("Gossip Cafe")) // "sip" inside a word
    }
}
