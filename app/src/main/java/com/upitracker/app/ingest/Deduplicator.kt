package com.upitracker.app.ingest

import kotlin.math.abs

/** CASH = typed in by the user; never merged with anything. */
enum class TxnSource { SMS, NOTIFICATION, CASH }

data class Fingerprint(
    val amountPaise: Long,
    val type: String,
    val reference: String?,
    val source: TxnSource,
    val timestamp: Long,
)

/**
 * The same payment often arrives twice: once as a bank SMS and once as a UPI-app notification.
 * Two SMS for the same amount are NOT merged (two ₹20 chais are two payments).
 */
object Deduplicator {
    const val WINDOW_MS = 5 * 60 * 1000L

    fun isSamePayment(a: Fingerprint, b: Fingerprint): Boolean {
        if (a.amountPaise != b.amountPaise || a.type != b.type) return false
        if (a.source == TxnSource.CASH || b.source == TxnSource.CASH) return false
        if (a.reference != null && b.reference != null) return a.reference == b.reference
        return a.source != b.source && abs(a.timestamp - b.timestamp) <= WINDOW_MS
    }
}
