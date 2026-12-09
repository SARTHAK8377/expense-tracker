package com.upitracker.app.coach

import com.upitracker.app.budget.BudgetCalculator
import com.upitracker.app.budget.BudgetConfig
import com.upitracker.app.budget.BudgetPeriod
import com.upitracker.app.budget.Spend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

class InsightsTest {
    private val nov = BudgetPeriod.forMonth(YearMonth.of(2026, 11), 1)
    private val today = LocalDate.of(2026, 11, 15)
    private fun at(day: Int, hour: Int = 13, minute: Int = 0) = LocalDateTime.of(2026, 11, day, hour, minute)
    private fun pay(payee: String, cat: String, rupees: Long, time: LocalDateTime) = CoachPayment(payee, cat, rupees * 100, time)

    private fun input(month: List<CoachPayment>, budget: Long? = null, catBudgets: Map<String, Long> = emptyMap(), past: List<List<CoachPayment>> = emptyList(), subs: List<SubscriptionInfo> = emptyList(), lastResult: Long? = null): InsightInput {
        val status = budget?.let {
            BudgetCalculator.status(BudgetConfig(it, catBudgets), 0, nov, today, month.map { p -> Spend(p.category, p.amountPaise, p.time.toLocalDate()) })
        }
        return InsightInput(today, nov, month, emptyList(), past, status, catBudgets, subs, lastResult)
    }

    private fun List<Tip>.key(prefix: String) = firstOrNull { it.key.startsWith(prefix) }

    @Test fun deliveryOrdersSuggestCooking() {
        val orders = (1..9).map { pay(if (it % 2 == 0) "Swiggy" else "Zomato Ltd", "Food", 300, at(it)) }
        val tip = Insights.tips(input(orders)).key("delivery")
        assertNotNull(tip)
        assertTrue(tip!!.text.startsWith("9 food-delivery orders this month, ₹2,700 in total."))
        // A third of ₹2,700 is ₹900; cooking costs 40% of that, so about ₹540 saved → ₹500.
        assertTrue(tip.text.endsWith("about ₹500."))
    }

    @Test fun fewDeliveryOrdersNoTip() {
        val orders = (1..3).map { pay("Swiggy", "Food", 300, at(it)) }
        assertNull(Insights.tips(input(orders)).key("delivery"))
    }

    @Test fun paceOverBudget() {
        // ₹9,000 in 15 days → ₹18,000 forecast against ₹10,000.
        val month = listOf(pay("Landlord", "Rent", 9_000, at(2)))
        val tip = Insights.tips(input(month, budget = 10_000_00)).key("pace")!!
        assertTrue(tip.text.contains("₹18,000 this month, ₹8,000 over"))
        // ₹8,000 over, cut across the 15 days after today (16–30 Nov): about ₹530 → ₹530.
        assertTrue(tip.text.contains("Spending ₹530 a day less"))
    }

    @Test fun trendNeedsARealBase() {
        // ₹40 → ₹1,200 would be "up 2900%": too small a base to mean anything.
        val tiny = InsightInput(today, nov, listOf(pay("Ola", "Travel", 1_200, at(3))), listOf(pay("Ola", "Travel", 40, at(3))), emptyList(), null, emptyMap(), emptyList(), null)
        assertNull(Insights.tips(tiny).key("trend"))
        val real = InsightInput(today, nov, listOf(pay("Ola", "Travel", 2_000, at(3))), listOf(pay("Ola", "Travel", 800, at(3))), emptyList(), null, emptyMap(), emptyList(), null)
        assertTrue(Insights.tips(real).key("trend")!!.text.startsWith("Travel is up 150%"))
    }

    @Test fun streakIgnoresMonthsBeforeTheAppHadData() {
        val past = listOf(emptyList<CoachPayment>()) + listOf(5_600L, 5_400L).map { listOf(pay("Swiggy", "Food", it, at(1))) }
        val tip = Insights.tips(input(emptyList(), catBudgets = mapOf("Food" to 5_000_00), past = past)).key("streak:Food")!!
        assertTrue(tip.text.contains("in 2 of the last 2 months, averaging ₹5,500"))
    }

    @Test fun streamingSubscriptions() {
        val subs = listOf(SubscriptionInfo("Netflix", "Entertainment", 649_00), SubscriptionInfo("Spotify", "Entertainment", 119_00))
        val tip = Insights.tips(input(emptyList(), subs = subs)).key("streaming")!!
        assertTrue(tip.text.contains("2 streaming subscriptions: ₹768 a month, ₹9,216 a year"))
        assertTrue(tip.text.contains("at least ₹1,428 a year"))
    }

    @Test fun categoryOverrunStreak() {
        val past = listOf(5_600L, 5_200L, 4_800L).map { listOf(pay("Swiggy", "Food", it, at(1))) }
        val tip = Insights.tips(input(emptyList(), catBudgets = mapOf("Food" to 5_000_00), past = past)).key("streak:Food")!!
        assertTrue(tip.text.contains("in 2 of the last 3 months, averaging ₹5,200"))
        assertTrue(tip.text.contains("Raise the budget to ₹5,500"))
    }

    @Test fun duplicateCharge() {
        val month = listOf(pay("Uber", "Travel", 240, at(5, 20, 1)), pay("Uber", "Travel", 240, at(5, 20, 4)))
        assertNotNull(Insights.tips(input(month)).key("double"))
    }

    @Test fun unusualPayment() {
        val history = (1..6).map { pay("Cafe", "Food", 300, at(1)) }
        val month = listOf(pay("Fancy Place", "Food", 4_500, at(10)))
        val tip = Insights.tips(input(month, past = listOf(history))).key("unusual")!!
        assertTrue(tip.text.contains("about 15× your usual Food payment"))
    }

    @Test fun unspentSuggestsGoal() {
        assertNotNull(Insights.tips(input(emptyList(), lastResult = 3_000_00)).key("unspent"))
        assertNull(Insights.tips(input(emptyList(), lastResult = -3_000_00)).key("unspent"))
    }

    @Test fun topMerchants() {
        val month = listOf(pay("Blinkit", "Groceries", 200, at(1)), pay("Blinkit", "Groceries", 300, at(2)), pay("Uber", "Travel", 900, at(3)))
        val top = Insights.topMerchants(month)
        assertEquals("Uber", top[0].label)
        assertEquals(2, top[1].count)
        assertEquals(250_00, top[1].averagePaise)
    }
}

class CoachTextTest {
    private val template = "9 food-delivery orders this month, ₹2,700 in total. Cooking a third of those meals at home would save about ₹500."

    @Test fun acceptsRewordingWithSameNumbers() =
        assertTrue(CoachText.accept(template, "You've ordered in 9 times this month, ₹2,700 in all. Cooking a third at home saves about ₹500."))

    @Test fun rejectsChangedNumber() =
        assertFalse(CoachText.accept(template, "You've ordered in 9 times this month, ₹2,800 in all. Cooking a third at home saves about ₹500."))

    @Test fun rejectsInventedNumber() =
        assertFalse(CoachText.accept(template, "9 orders, ₹2,700. Cook 3 nights a week to save ₹500."))

    @Test fun rejectsEmptyOrRambling() {
        assertFalse(CoachText.accept(template, ""))
        assertFalse(CoachText.accept(template, null))
        assertFalse(CoachText.accept(template, "x".repeat(400)))
    }
}
