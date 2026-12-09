package com.upitracker.app.llm

import com.upitracker.app.data.ReviewNote
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoSortRulesTest {
    private fun mine(payee: String?, cat: String, rupees: Long, person: Boolean = false) = SortedByYou(payee, person, cat, rupees * 100)

    private val history = listOf(
        mine("vpa:chai@ybl", "Food", 20), mine("vpa:chai@ybl", "Food", 30), mine("vpa:chai@ybl", "Food", 25),
        mine("vpa:mixed@ybl", "Food", 200), mine("vpa:mixed@ybl", "Shopping", 200),
        mine("name:ravi", "Personal Transfers", 500, person = true), mine("name:amit", "Personal Transfers", 400, person = true),
        mine("name:sunita", "Rent", 15_000, person = true),
        mine("vpa:a@ybl", "Groceries", 400), mine("vpa:b@ybl", "Groceries", 600), mine("vpa:c@ybl", "Groceries", 500),
    )
    private val rules = AutoSortRules(history)
    private val unusual = AutoSortGuess.Leave(ReviewNote.UNUSUAL)
    private val unsure = AutoSortGuess.Leave(ReviewNote.UNSURE)

    @Test fun payeeYouSortedBeforeUsesYourChoice() =
        assertEquals(AutoSortGuess.Sort("Food"), rules.guess("vpa:chai@ybl", isPerson = false, amountPaise = 25_00))

    @Test fun muchBiggerThanUsualForThatPayeeIsLeft() =
        assertEquals(unusual, rules.guess("vpa:chai@ybl", isPerson = false, amountPaise = 2_500_00))

    @Test fun mixedHistoryIsNotSure() =
        assertEquals(unsure, rules.guess("vpa:mixed@ybl", isPerson = false, amountPaise = 200_00))

    @Test fun newPersonIsNeverGuessedFromTheAmount() {
        // You send ₹400–500 to people as Personal Transfers, but "SHIV SAGAR" at ₹450 could be a
        // hotel whose name the bank cut short: the amount says nothing, so it's left for you.
        assertEquals(unsure, rules.guess("name:shiv sagar", isPerson = true, amountPaise = 450_00))
        // Someone you've sorted before still gets your choice.
        assertEquals(AutoSortGuess.Sort("Personal Transfers"), rules.guess("name:ravi", isPerson = true, amountPaise = 520_00))
    }

    @Test fun aiCantFileAShopAsAPersonalTransfer() {
        assertEquals(unsure, rules.afterAi("Personal Transfers", null, 450_00))
        assertEquals(unsure, rules.afterAi("Miscellaneous", null, 450_00))
    }

    @Test fun bigPaymentsToPeopleAndNewPayeesAreLeft() {
        assertEquals(unusual, rules.guess("name:sunita", isPerson = true, amountPaise = 15_000_00))
        assertEquals(unusual, rules.guess("vpa:never@ybl", isPerson = false, amountPaise = 6_000_00))
    }

    @Test fun personWithNoMatchingHistoryIsNotSure() =
        assertEquals(unsure, rules.guess("name:new", isPerson = true, amountPaise = 3_000_00))

    @Test fun unknownShopGoesToTheAi() =
        assertEquals(AutoSortGuess.AskAi, rules.guess("vpa:new@ybl", isPerson = false, amountPaise = 300_00))

    @Test fun aiAnswerIsChecked() {
        assertEquals(AutoSortGuess.Sort("Groceries"), rules.afterAi("Groceries", null, 450_00))
        assertEquals(unsure, rules.afterAi(null, null, 450_00))
        assertEquals(unsure, rules.afterAi("Groceries", "Food", 450_00)) // disagrees with its earlier look
        assertEquals(unusual, rules.afterAi("Groceries", null, 4_000_00)) // 8× your usual grocery payment
    }
}
