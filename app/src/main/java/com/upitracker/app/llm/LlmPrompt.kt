package com.upitracker.app.llm

import com.upitracker.app.categorize.Categories

/**
 * Prompt text and reply parsing for the on-device model. Kept free of Android and
 * LiteRT-LM types so it can be unit-tested.
 *
 * A 1–2B model guesses wildly when asked to categorise a bare name ("SEEMA" → Bills), so
 * payees go through two questions: first "person or business?", and only businesses get a
 * category. Both questions carry worked examples, which small models follow far better than
 * instructions alone. All example names are made up.
 */
object LlmPrompt {

    /** Categories the model may answer with. Misc and Money In are never valid answers. */
    fun answerable(categories: List<String>): List<String> =
        categories.filter { it != Categories.MISC && it != Categories.MONEY_IN }

    // ---- Step 1: person or business ----

    val kindInstruction = """
        You read the payee name of a UPI payment made in India and decide whether it is a person or a business.
        Bank messages cut names to about 15 characters, so the last word may be incomplete.
        A name that is only first names and surnames, with or without Mr, Mrs, Ms, Md or S O, is a Person.
        Reply with exactly one word: Person or Business.
    """.trimIndent()

    val kindExamples = listOf(
        "ROHIT VERMA" to "Person",
        "Mrs Kavita" to "Person",
        "SUNITA" to "Person",
        "MD ARIF KHAN" to "Person",
        "RAJ KUMAR S O" to "Person",
        "GUPTA KULFI WA" to "Business",
        "Shadowfax" to "Business",
        "Wave Cinemas" to "Business",
        "SRI SAI MEDICA" to "Business",
        "Hotel Saravana" to "Business",
    ).map { (name, answer) -> kindQuestion(name, null) to answer }

    fun kindQuestion(name: String?, vpa: String?): String = buildString {
        append("Payee: ").append(name ?: vpa ?: "")
        if (name != null && vpa != null) append(" (UPI ID ").append(vpa).append(')')
    }

    /** true = business, false = person, null = unclear (treated as person: never guess). */
    fun parseKind(reply: String): Boolean? {
        val word = reply.trim().lineSequence().firstOrNull { it.isNotBlank() }?.lowercase() ?: return null
        val business = "business" in word
        val person = "person" in word
        return when {
            business && !person -> true
            person && !business -> false
            else -> null
        }
    }

    // ---- Step 2: category ----

    fun systemInstruction(categories: List<String>): String =
        """
        You sort payments made in India into spending categories.
        Categories: ${answerable(categories).joinToString(", ")}.
        Reply with exactly one category name from that list and nothing else.
        If you are not sure, reply Unknown.
        """.trimIndent()

    private val payeeExamples = listOf(
        "SRI SAI MEDICA" to "Health",
        "Wave Cinemas" to "Entertainment",
        "City Fuel Point" to "Fuel",
        "Bikanerwala" to "Food",
        "Fresh Basket" to "Groceries",
        "Airtel Payments" to "Bills & Recharge",
        "Shadowfax" to "Shopping",
        "Sharda Coaching" to "Education",
        "Blue Lotus Labs" to "Unknown",
    )

    private val noteExamples = listOf(
        "for Diwali diyas" to "Shopping",
        "auto to metro" to "Travel",
        "chhole bhature" to "Food",
        "doctor fees" to "Health",
        "for that thing" to "Unknown",
    )

    /** Worked examples whose answer is one of the user's categories (or Unknown). */
    fun payeeExamples(categories: List<String>) =
        payeeExamples.filter { (_, a) -> a == "Unknown" || a in categories }.map { (n, a) -> forPayee(n, null) to a }

    fun noteExamples(categories: List<String>) =
        noteExamples.filter { (_, a) -> a == "Unknown" || a in categories }.map { (n, a) -> forNote(n) to a }

    fun forPayee(name: String?, vpa: String?): String = buildString {
        appendLine("Which category is this payment?")
        name?.let { appendLine("Paid to: $it") }
        vpa?.let { appendLine("UPI ID: $it") }
        append("Category:")
    }

    fun forNote(note: String): String =
        "Which category is this payment? The payer described it as: \"$note\"\nCategory:"

    /**
     * Matches the model's reply strictly against [categories]. Anything that isn't clearly
     * one category (including "Unknown" or a list of several) returns null.
     */
    private val UNSURE = Regex("""(?i)\b(unknown|not sure|unsure|can't tell|cannot tell)\b""")

    fun parseReply(reply: String, categories: List<String>): String? {
        val allowed = answerable(categories)
        val firstLine = reply.trim().lineSequence().firstOrNull { it.isNotBlank() } ?: return null
        val cleaned = firstLine
            .replace(Regex("""^(category|answer)\s*:\s*""", RegexOption.IGNORE_CASE), "")
            .trim().trim('*', '"', '\'', '`', '.', ' ', '-')
        allowed.firstOrNull { it.equals(cleaned, ignoreCase = true) }?.let { return it }
        // "Unknown, maybe Food" is the model saying it doesn't know.
        if (UNSURE.containsMatchIn(firstLine)) return null

        // Tolerate a short sentence that names exactly one category ("It is Food.").
        val mentioned = allowed.filter { cat ->
            Regex("""(?i)(?<![a-z])${Regex.escape(cat)}(?![a-z])""").containsMatchIn(firstLine)
        }
        return mentioned.singleOrNull()
    }
}
