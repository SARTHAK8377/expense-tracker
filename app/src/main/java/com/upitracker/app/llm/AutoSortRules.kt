package com.upitracker.app.llm

import com.upitracker.app.categorize.Categories
import com.upitracker.app.data.ReviewNote

/** A payment you sorted yourself: what auto-sort learns from. */
data class SortedByYou(val payeeKey: String?, val isPerson: Boolean, val category: String, val amountPaise: Long)

sealed interface AutoSortGuess {
    /** File it under [category]. */
    data class Sort(val category: String) : AutoSortGuess
    /** Leave it in To Review, with a [ReviewNote] saying why. */
    data class Leave(val note: String) : AutoSortGuess
    /** Nothing in your history says; ask the on-device model. */
    data object AskAi : AutoSortGuess
}

/**
 * How the one-time auto-sort guesses. It would rather leave a payment for you than file it wrong:
 * - **a payee you've sorted before** (at least 60% of the time the same way) gets your choice;
 * - **a shop** gets the AI's answer, never "Personal Transfers" or "Miscellaneous";
 * - **anything else is left for you**: a person you've never sorted (the amount says nothing about
 *   what you paid for, and banks cut a hotel's name until it reads like a person's), mixed history,
 *   guesses that disagree, an AI that isn't sure or isn't installed;
 * - **unusual** payments are left too: ≥ 3× what you usually pay that payee or that category (and
 *   ≥ ₹2,000), ≥ ₹10,000 to a person, ≥ ₹5,000 to someone you've never paid.
 */
class AutoSortRules(history: List<SortedByYou>) {
    private val byPayee = history.filter { it.payeeKey != null }.groupBy { it.payeeKey!! }
    private val byCategory = history.groupBy { it.category }

    fun guess(payeeKey: String?, isPerson: Boolean, amountPaise: Long): AutoSortGuess {
        val mine = payeeKey?.let { byPayee[it] }.orEmpty()
        if (mine.isNotEmpty() && unusual(amountPaise, mine.map { it.amountPaise })) return AutoSortGuess.Leave(ReviewNote.UNUSUAL)
        if (mine.isEmpty() && amountPaise >= FIRST_TIME_LIMIT) return AutoSortGuess.Leave(ReviewNote.UNUSUAL)
        if (isPerson && amountPaise >= PERSON_LIMIT) return AutoSortGuess.Leave(ReviewNote.UNUSUAL)

        if (mine.isNotEmpty()) return confident(mine.map { it.category }, minCount = 1)?.let { checked(it, amountPaise) }
            ?: AutoSortGuess.Leave(ReviewNote.UNSURE)
        // Someone you've never sorted: only you know what it was for.
        if (isPerson) return AutoSortGuess.Leave(ReviewNote.UNSURE)
        return AutoSortGuess.AskAi
    }

    /**
     * The model's answer for a shop: kept unless it's unsure, contradicts its own earlier look, is a
     * category no shop belongs in, or the amount is unusual there.
     */
    fun afterAi(aiCategory: String?, earlierSuggestion: String?, amountPaise: Long): AutoSortGuess = when {
        aiCategory == null || aiCategory in NOT_FOR_SHOPS -> AutoSortGuess.Leave(ReviewNote.UNSURE)
        earlierSuggestion != null && earlierSuggestion != aiCategory -> AutoSortGuess.Leave(ReviewNote.UNSURE)
        else -> checked(aiCategory, amountPaise)
    }

    private fun checked(category: String, amountPaise: Long): AutoSortGuess {
        val usual = byCategory[category].orEmpty().map { it.amountPaise }
        return if (usual.size >= 3 && unusual(amountPaise, usual)) AutoSortGuess.Leave(ReviewNote.UNUSUAL) else AutoSortGuess.Sort(category)
    }

    /** The category you pick at least 60% of the time, from at least [minCount] choices. */
    private fun confident(choices: List<String>, minCount: Int): String? {
        if (choices.size < minCount) return null
        val (top, count) = choices.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        return top.takeIf { count * 10 >= choices.size * 6 }
    }

    private fun unusual(amountPaise: Long, usual: List<Long>): Boolean {
        val sorted = usual.sorted()
        val median = sorted[sorted.size / 2]
        return amountPaise >= UNUSUAL_MIN && amountPaise >= median * 3
    }

    private companion object {
        const val UNUSUAL_MIN = 2_000_00L
        const val FIRST_TIME_LIMIT = 5_000_00L
        const val PERSON_LIMIT = 10_000_00L
        val NOT_FOR_SHOPS = setOf(Categories.PERSONAL, Categories.MISC, Categories.MONEY_IN)
    }
}
