package com.upitracker.app.categorize

import com.upitracker.app.parse.TxnType
import com.upitracker.app.parse.normalizeWords

enum class CategorySource { RULE, MERCHANT, KEYWORD, NONE }

data class Categorization(
    val category: String,
    val source: CategorySource,
    val payeeKind: PayeeKind,
    val needsReview: Boolean,
)

/**
 * First match wins: your own rules, then the brand list, then shop-name keywords.
 * Anything left (most payments to people) becomes Miscellaneous and waits in To Review.
 *
 * @param rules payee key ([payeeKey]) -> category, from "Always use this for this payee".
 */
class Categorizer(private val rules: Map<String, String>) {

    fun categorize(name: String?, vpa: String?, type: TxnType): Categorization {
        val kind = PayeeClassifier.classify(name, vpa)
        if (type == TxnType.CREDIT) {
            return Categorization(Categories.MONEY_IN, CategorySource.NONE, kind, needsReview = false)
        }

        ruleFor(name, vpa)?.let { return Categorization(it, CategorySource.RULE, kind, needsReview = false) }

        merchantMatcher.match(name, vpa?.substringBefore('@'))?.let {
            return Categorization(it, CategorySource.MERCHANT, PayeeKind.MERCHANT, needsReview = false)
        }

        // Shop words win even when the name reads like a person's: "RAJESH TAXI SER" is a taxi
        // service, "GUPTA KULFI WA" a kulfi stall. ICICI cuts names at 15 characters, hence the tail.
        // A cut-off last word only counts for names that don't read like a person's: "MOHAN SAI
        // KIRAN" is a person, not a kirana store.
        val tail = KeywordMatcher.truncatedTail(name).takeIf { kind != PayeeKind.PERSON }
        // The UPI ID too, word by word: "sharma.medicals@ybl" is a chemist, "kiran.kumar@ybl" stays a person.
        keywordMatcher.match(name, vpa?.substringBefore('@'), truncatedTail = tail)?.let {
            return Categorization(it, CategorySource.KEYWORD, PayeeKind.MERCHANT, needsReview = false)
        }

        return Categorization(Categories.MISC, CategorySource.NONE, kind, needsReview = true)
    }

    private fun ruleFor(name: String?, vpa: String?): String? =
        payeeKeys(name, vpa).firstNotNullOfOrNull { rules[it] }

    companion object {
        private val merchantMatcher = KeywordMatcher(MerchantDirectory.merchants)
        private val keywordMatcher = KeywordMatcher(MerchantDirectory.keywords, glued = false)
        private val noteMatcher = KeywordMatcher(
            MerchantDirectory.noteKeywords + MerchantDirectory.merchants.mapValues { (cat, words) ->
                words + MerchantDirectory.noteKeywords[cat].orEmpty()
            },
        )

        /** Category implied by a free-text note such as "chai with friends", or null. */
        fun categorizeNote(note: String): String? = noteMatcher.match(note)

        /** Stable key for remembering a payee: UPI ID when known, else the normalized name. */
        fun payeeKey(name: String?, vpa: String?): String? = payeeKeys(name, vpa).firstOrNull()

        private fun payeeKeys(name: String?, vpa: String?): List<String> = listOfNotNull(
            vpa?.lowercase()?.takeIf { it.isNotBlank() }?.let { "vpa:$it" },
            name?.let(::normalizeWords)?.takeIf { it.isNotBlank() }?.let { "name:$it" },
        )
    }
}
