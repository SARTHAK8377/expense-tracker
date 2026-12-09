package com.upitracker.app.ingest

import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.isDebit
import com.upitracker.app.parse.normalizeWords
import kotlin.math.abs

/**
 * Money that moves but isn't spending: credit card bills, transfers between your own accounts,
 * and refunds. Pure rules on stored payments; [FlowTagger] applies them to the database.
 */
object MoneyFlow {
    const val SELF_WINDOW_MS = 10 * 60 * 1000L
    const val REFUND_WINDOW_MS = 60 * 24 * 3600 * 1000L
    private const val REVERSAL_WINDOW_MS = 3 * 24 * 3600 * 1000L

    // Card issuers whose cards are often written without the word "credit".
    private const val ISSUER_CARD = """(?:credit\s*card|sbi\s*card|amex|american\s*express|one\s*card)"""

    // Paying the bill, from a bank account or a payment app.
    private val CARD_BILL_TEXT = Regex(
        """credit\s*card.{0,30}\b(bill|payment|dues?)\b|\bcard\s*bill\b|\bcc\s*(bill|payment)\b|""" +
            """towards\s+(?:\w+\s+){0,3}?$ISSUER_CARD|\b(payment|paid|sent)\b.{0,40}\b$ISSUER_CARD|""" +
            """\bbbps\b.{0,40}\bcard\b|\bautopay\b.{0,40}\bcard\b|$ISSUER_CARD\s*autopay|bill\s*payment.{0,40}$ISSUER_CARD""",
    )
    // CRED is a card-bill app ("cred.club@axisb"); "credit..." alone is not, but a payee called
    // "HDFC Credit Card" is the card itself.
    private val CARD_BILL_PAYEE = Regex("""^cred\b|credit\s*card|ccpay|cardbill""")
    // A purchase made with the card itself: "spent", "purchase", "using … credit card at". Never a
    // bill payment, even at CRED (rent paid through CRED is charged to the card: real spending).
    private val CARD_SPEND = Regex("""\b(spent|purchase|used)\b|\btxn\b.{0,30}\bat\b|\busing\s+(?:\w+\s+){0,3}?credit\s*card""")
    // A debit card or a transit card is not a credit card bill.
    private val NOT_CREDIT_CARD = Regex("""\b(debit|metro|fastag|forex|gift)\s*card\b""")
    // The card company's side: "payment of Rs.5,000 received towards your credit card".
    private val CARD_WORDS = Regex("""credit\s*card|\bcard\s*(no|ending|xx|\*)""")
    private val PAYMENT_RECEIVED = Regex("""(payment|paid).{0,60}(received|credited|realised|realized)|(received|credited).{0,60}payment""")
    private val REFUND_WORDS = Regex("""\b(refund|refunded|reversed|reversal|reverted)\b""")

    // Too common in shop names to tie a refund to a purchase on their own.
    private val GENERIC = setOf(
        "india", "private", "limited", "payments", "payment", "bank", "refund", "store", "stores",
        "online", "services", "retail", "technologies", "from", "towards", "your", "with",
    )

    fun isCardBill(t: TransactionEntity): Boolean {
        val text = t.rawText.lowercase()
        if (REFUND_WORDS.containsMatchIn(text)) return false
        if (!t.isDebit) return CARD_WORDS.containsMatchIn(text) && PAYMENT_RECEIVED.containsMatchIn(text)
        if (CARD_SPEND.containsMatchIn(text)) return false
        if (CARD_BILL_TEXT.containsMatchIn(text) && !NOT_CREDIT_CARD.containsMatchIn(text)) return true
        return listOfNotNull(t.payeeName, t.payeeVpa?.substringBefore('@'))
            .any { CARD_BILL_PAYEE.containsMatchIn(it.lowercase().trim()) }
    }

    /** Card companies can post a bill payment a few days after the bank debits it. */
    const val CARD_BILL_WINDOW_MS = 3 * 24 * 3600 * 1000L

    /**
     * Could [debit] be the bank side of a card-bill payment the card company confirmed with the
     * same amount? A bank-account debit (not a card purchase) from a different account.
     */
    fun canBeBillDebit(debit: TransactionEntity, cardCredit: TransactionEntity): Boolean =
        debit.isDebit && debit.flow == null && debit.amountPaise == cardCredit.amountPaise &&
            debit.source != TxnSource.CASH.name && debit.accountLast4 != null && debit.accountLast4 != cardCredit.accountLast4 &&
            abs(debit.timestamp - cardCredit.timestamp) <= CARD_BILL_WINDOW_MS &&
            !CARD_SPEND.containsMatchIn(debit.rawText.lowercase())

    /**
     * A debit and a credit of the same amount, between two different accounts of yours (bank
     * SMS only come for your own accounts), minutes apart.
     */
    fun isSelfTransfer(a: TransactionEntity, b: TransactionEntity): Boolean {
        if (a.type == b.type || a.amountPaise != b.amountPaise) return false
        if (a.flow != null || b.flow != null) return false
        if (a.source == TxnSource.CASH.name || b.source == TxnSource.CASH.name) return false
        if (a.accountLast4 == null || b.accountLast4 == null || a.accountLast4 == b.accountLast4) return false
        if (abs(a.timestamp - b.timestamp) > SELF_WINDOW_MS) return false
        // A card purchase that happens to match money a friend sent you isn't a transfer.
        val debit = if (a.isDebit) a else b
        return !CARD_SPEND.containsMatchIn(debit.rawText.lowercase())
    }

    fun isRefund(t: TransactionEntity): Boolean =
        !t.isDebit && t.flow == null && REFUND_WORDS.containsMatchIn(t.rawText.lowercase())

    /**
     * The purchase a refund pays back: the latest purchase from the same shop in the last 60 days
     * that's at least as big, else a payment of the exact amount in the last 3 days (a failed
     * payment reversed).
     */
    fun refundTarget(
        refund: TransactionEntity,
        purchases: List<TransactionEntity>,
        refundedSoFar: Map<Long, Long> = emptyMap(),
    ): TransactionEntity? {
        val window = purchases.filter {
            it.isDebit && it.flow == null && it.id != refund.id &&
                it.timestamp <= refund.timestamp && refund.timestamp - it.timestamp <= REFUND_WINDOW_MS &&
                it.amountPaise - (refundedSoFar[it.id] ?: 0) >= refund.amountPaise
        }
        val words = merchantWords(refund)
        if (words.isNotEmpty()) {
            window.filter { merchantWords(it).any(words::contains) }.maxByOrNull { it.timestamp }?.let { return it }
        }
        return window.filter { it.amountPaise == refund.amountPaise && refund.timestamp - it.timestamp <= REVERSAL_WINDOW_MS }
            .maxByOrNull { it.timestamp }
    }

    /** Distinctive words of the payee name and UPI ID: "AMAZON PAY INDIA" / "amazon@apl" → amazon. */
    private fun merchantWords(t: TransactionEntity): Set<String> =
        normalizeWords(listOfNotNull(t.payeeName, t.payeeVpa?.substringBefore('@')).joinToString(" "))
            .split(' ').filter { it.length >= 4 && it.all(Char::isLetter) && it !in GENERIC }.toSet()
}
