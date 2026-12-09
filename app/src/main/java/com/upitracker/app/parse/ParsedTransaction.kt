package com.upitracker.app.parse

enum class TxnType { DEBIT, CREDIT }

/** One payment pulled out of a bank SMS or a payment-app notification. */
data class ParsedTransaction(
    val amountPaise: Long,
    val type: TxnType,
    val payeeName: String?,
    val payeeVpa: String?,
    val accountLast4: String?,
    val reference: String?,
    /** Bank name for SMS ("HDFC"), app name for notifications ("Google Pay"). */
    val institution: String?,
    /**
     * Came from a known bank's sender ID (or a payment app). False for an SMS from some other
     * business header that merely looks like a bank alert: it's kept, but never prompts.
     */
    val trustedSender: Boolean = true,
)
