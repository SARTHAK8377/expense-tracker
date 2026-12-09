package com.upitracker.app.categorize

import com.upitracker.app.parse.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategorizerTest {

    private val empty = Categorizer(emptyMap())

    @Test fun brandsByName() {
        assertEquals("Food", empty.categorize("SWIGGY", null, TxnType.DEBIT).category)
        assertEquals("Groceries", empty.categorize("Swiggy Instamart", null, TxnType.DEBIT).category)
        assertEquals("Travel", empty.categorize("UBER INDIA SYSTEMS", null, TxnType.DEBIT).category)
        assertEquals("Shopping", empty.categorize("AMAZON PAY", null, TxnType.DEBIT).category)
    }

    @Test fun brandsByVpa() {
        assertEquals("Groceries", empty.categorize(null, "zeptonow@ybl", TxnType.DEBIT).category)
        assertEquals("Food", empty.categorize(null, "zomato-order@paytm", TxnType.DEBIT).category)
    }

    @Test fun keywordsInShopNames() {
        val r = empty.categorize("SRI BALAJI MEDICALS", null, TxnType.DEBIT)
        assertEquals("Health", r.category)
        assertEquals(CategorySource.KEYWORD, r.source)
        assertFalse(r.needsReview)
        assertEquals("Fuel", empty.categorize("SHIV SHAKTI FILLING STATION", null, TxnType.DEBIT).category)
        assertEquals("Groceries", empty.categorize("GUPTA GENERAL STORE", null, TxnType.DEBIT).category)
    }

    @Test fun yourPayeesFromRealIciciSms() {
        // Exactly as ICICI writes them (cut to 15 letters).
        mapOf(
            "ETERNAL LIMITED" to "Food", "ZEPTO MARKETPLA" to "Groceries", "TATA 1MG HEALTH" to "Health",
            "BOOKMYSHOW" to "Entertainment", "NOBROKER TECHNO" to "Rent", "THE CHEMIST COR" to "Health",
            "INSTITUTE OF AC" to "Education", "Zomatofood" to "Food",
        ).forEach { (name, cat) -> assertEquals(name, cat, empty.categorize(name, null, TxnType.DEBIT).category) }
    }

    @Test fun shopHintsInUpiIds() {
        assertEquals("Health", empty.categorize(null, "sharma.medicals@ybl", TxnType.DEBIT).category)
        assertEquals(PayeeKind.MERCHANT, PayeeClassifier.classify("RAMESH KUMAR", "rameshkumar@okbizaxis"))
        assertEquals(PayeeKind.MERCHANT, PayeeClassifier.classify(null, "cashfree.abc123@axisbank"))
        // A person's UPI ID made of names stays a person.
        assertTrue(empty.categorize("KIRAN KUMAR", "kiran.kumar@ybl", TxnType.DEBIT).needsReview)
    }

    @Test fun namesContainingShopWordsStayPeople() {
        // Each used to be filed straight into a category: "kirana", "sweet", "shake" inside the
        // name, brand "akasa" inside "prakasam", and 3-letter cut-off tails "rai" / "sha".
        listOf(
            "KIRAN ARORA", "SWEETY JAIN", "SHAKEEL KHAN", "PRAKASAM", "ANIL KUMAR RAI", "AMIT KUMAR SHA",
            "MOHAN SAI KIRAN", "AMIT KUMAR MISH", "TANISHQ VERMA", // a full name of exactly 15 letters, ICICI's cut of MISHRA, a first name
        ).forEach { name ->
            val r = empty.categorize(name, null, TxnType.DEBIT)
            assertEquals(name, Categories.MISC, r.category)
            assertTrue(name, r.needsReview)
        }
        // Real shops still match: whole shop words, glued brands at the start of a word, and a
        // 4-letter cut-off tail.
        assertEquals("Groceries", empty.categorize(null, "zeptonow@ybl", TxnType.DEBIT).category)
        assertEquals("Food", empty.categorize("M S BALAJI SWEE", null, TxnType.DEBIT).category)
        // "shelly.k" is a person; a brand glued into a word needs 2+ more letters.
        assertTrue(empty.categorize(null, "shelly.k@okaxis", TxnType.DEBIT).needsReview)
    }

    @Test fun peopleGoToReview() {
        val r = empty.categorize("RAMESH KUMAR", "9876543210@ybl", TxnType.DEBIT)
        assertEquals(Categories.MISC, r.category)
        assertEquals(PayeeKind.PERSON, r.payeeKind)
        assertTrue(r.needsReview)
    }

    @Test fun personWithFoodyNameIsNotKeywordMatched() {
        // "Chai" is a surname-ish word here; a person should still be reviewed.
        assertTrue(empty.categorize("PRIYA CHAI", "priya@okaxis", TxnType.DEBIT).needsReview)
    }

    // ICICI SMS: no UPI ID and the payee name cut at 15 characters.
    @Test fun shopsThatReadLikePeople() {
        fun cat(name: String) = empty.categorize(name, null, TxnType.DEBIT)
        assertEquals("Travel", cat("RAMESH TAXI SER").category)
        assertEquals("Food", cat("GUPTA KULFI WALA").category)
        assertEquals("Food", cat("M S BALAJI SWEE").category)      // "SWEE" = sweets, cut short
        assertEquals("Travel", cat("RFID North Delh").category)    // FASTag toll
        assertEquals("Education", cat("Institute of Ma").category)
        assertEquals("Food", cat("Mohan juice Sto").category)
        assertEquals(PayeeKind.MERCHANT, cat("RAMESH TAXI SER").payeeKind)
    }

    @Test fun cutOffShopNamesAreMerchants() {
        assertEquals(PayeeKind.MERCHANT, PayeeClassifier.classify("MS VIDYUT ENTER", null)) // ...ENTERPRISES
        assertEquals(PayeeKind.MERCHANT, PayeeClassifier.classify("M S SHAKTI TRAD", null))
        assertEquals(PayeeKind.PERSON, PayeeClassifier.classify("Ms NEHA GOEL", null))
    }

    @Test fun realPeopleStayInReview() {
        listOf("RAHUL RAI", "SANDEEP KUMAR R", "HARI SHANKAR SO", "Mr Gaurav Mehta", "Yogendra Pal").forEach {
            assertTrue(it, empty.categorize(it, null, TxnType.DEBIT).needsReview)
        }
    }

    @Test fun rulesWin() {
        val rules = mapOf(Categorizer.payeeKey("RAMESH KUMAR", "9876543210@ybl")!! to "Rent")
        val r = Categorizer(rules).categorize("RAMESH KUMAR", "9876543210@ybl", TxnType.DEBIT)
        assertEquals("Rent", r.category)
        assertEquals(CategorySource.RULE, r.source)
        assertFalse(r.needsReview)
    }

    @Test fun ruleByNameWhenNoVpa() {
        val rules = mapOf(Categorizer.payeeKey("Ramesh Kumar", null)!! to "Groceries")
        assertEquals("Groceries", Categorizer(rules).categorize("RAMESH  KUMAR", null, TxnType.DEBIT).category)
    }

    @Test fun creditsAreMoneyIn() {
        val r = empty.categorize("RAMESH KUMAR", null, TxnType.CREDIT)
        assertEquals(Categories.MONEY_IN, r.category)
        assertFalse(r.needsReview)
    }

    @Test fun notes() {
        assertEquals("Food", Categorizer.categorizeNote("chai with college friends"))
        assertEquals("Travel", Categorizer.categorizeNote("auto to office"))
        assertEquals("Rent", Categorizer.categorizeNote("October rent"))
        assertNull(Categorizer.categorizeNote("for that thing"))
    }

    @Test fun payeeKinds() {
        assertEquals(PayeeKind.MERCHANT, PayeeClassifier.classify(null, "paytmqr281005050101abc@paytm"))
        assertEquals(PayeeKind.MERCHANT, PayeeClassifier.classify(null, "q123456789@ybl"))
        assertEquals(PayeeKind.MERCHANT, PayeeClassifier.classify("KAPOOR ENTERPRISES", null))
        assertEquals(PayeeKind.PERSON, PayeeClassifier.classify(null, "9876543210@ybl"))
        assertEquals(PayeeKind.PERSON, PayeeClassifier.classify("A K Sharma", null))
        assertEquals(PayeeKind.UNKNOWN, PayeeClassifier.classify("XYZ123", null))
    }
}
