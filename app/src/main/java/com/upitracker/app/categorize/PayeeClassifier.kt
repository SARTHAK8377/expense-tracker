package com.upitracker.app.categorize

import com.upitracker.app.parse.normalizeWords

enum class PayeeKind { PERSON, MERCHANT, UNKNOWN }

/** Guesses whether a payee is a shop or a person from its UPI ID and name. */
object PayeeClassifier {

    private val MERCHANT_VPA = listOf(
        Regex("^paytmqr"), Regex("^paytm[.\\-]"), Regex("^q\\d{6,}$"), Regex("^bharatpe"), Regex("^mab\\."),
        Regex("^gpay-\\d"), Regex("^yespay\\."), Regex("^ibkpos"), Regex("^razorpay"), Regex("\\.rzp$"),
        Regex("^payu"), Regex("^cf\\."), Regex("^merchant"), Regex("^pos\\."), Regex("^billdesk"), Regex("^msw"),
        // Payment gateways and shop QR codes: a person never has one of these.
        Regex("^cashfree"), Regex("^ccavenue"), Regex("^instamojo"), Regex("^juspay"), Regex("^airpay"),
        Regex("^easebuzz"), Regex("^paykun"), Regex("^pinelabs"), Regex("^ezetap"), Regex("^mswipe"),
        Regex("^stk-"), Regex("^upiqr"), Regex("^bqr"), Regex("^\\d{2,}\\.payu"),
    )

    // UPI handles that only businesses get (Google Pay for Business, merchant banks).
    private val MERCHANT_HANDLES = setOf("okbizaxis", "okbizicici", "okbizhdfc", "okbizsbi")

    private val PHONE_VPA = Regex("^(?:\\+?91)?[6-9]\\d{9}$")

    private val BUSINESS_WORDS = setOf(
        "enterprises", "enterprise", "store", "stores", "traders", "trading", "pvt", "private", "ltd",
        "limited", "llp", "services", "solutions", "technologies", "technology", "mart", "shop", "agency",
        "agencies", "industries", "company", "corporation", "restaurant", "cafe", "medical", "medicals",
        "pharmacy", "hotel", "bakery", "sweets", "kirana", "foods", "retail", "motors", "electronics",
        "hospital", "clinic", "school", "petroleum", "fuels", "station", "center", "centre", "bazaar",
        "bazar", "emporium", "garments", "collection", "associates", "infotech", "systems", "digital",
        "ventures", "international", "payments", "online", "india", "dhaba", "chemist", "provision", "dairy",
        "travels", "taxi", "institute", "academy", "logistics", "kulfi", "softy", "juice", "sweet", "caterers",
    )

    // "M/S SHAGUN SWEETS" (messrs) is how Indian businesses write their name; SMS turns it into "M S".
    private val MESSRS = Regex("""^m\s?/?\s?s\s""", RegexOption.IGNORE_CASE)

    fun classify(name: String?, vpa: String?): PayeeKind {
        val local = vpa?.substringBefore('@')?.lowercase()
        if (local != null && MERCHANT_VPA.any { it.containsMatchIn(local) }) return PayeeKind.MERCHANT
        if (vpa?.substringAfter('@', "")?.lowercase() in MERCHANT_HANDLES) return PayeeKind.MERCHANT

        // Shop words in the name, or in the UPI ID ("sharma.medicals@ybl").
        val words = listOfNotNull(name, local).flatMap { normalizeWords(it).split(" ") }.filter { w -> w.isNotEmpty() }
        if (words.any { it in BUSINESS_WORDS }) return PayeeKind.MERCHANT
        if (name != null && MESSRS.containsMatchIn(name.trim()) && !name.trim().startsWith("Ms ")) return PayeeKind.MERCHANT
        // Bank cut the name short: "SRI VIDYUT ENTER" is "...ENTERPRISES". Not for names that read
        // like a person's ("MOHAN SAI KIRAN" isn't a "kirana"): those go to To Review instead.
        KeywordMatcher.truncatedTail(name)?.lowercase()?.takeIf { it.length >= 3 && !looksLikePersonName(name!!) }?.let { tail ->
            if (BUSINESS_WORDS.any { it.length > tail.length && it.startsWith(tail) }) return PayeeKind.MERCHANT
        }

        if (local != null && PHONE_VPA.matches(local)) return PayeeKind.PERSON
        if (name != null && looksLikePersonName(name)) return PayeeKind.PERSON
        return PayeeKind.UNKNOWN
    }

    /** "RAMESH KUMAR", "Priya S", "A K Sharma": 2-4 purely alphabetic words. */
    private fun looksLikePersonName(name: String): Boolean {
        val words = name.trim().split(Regex("""[\s.]+""")).filter { it.isNotEmpty() }
        return words.size in 2..4 && words.all { w -> w.all { it.isLetter() } }
    }
}
