package com.upitracker.app.ingest

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeduplicatorTest {

    private val t0 = 1_800_000_000_000L
    private fun fp(amount: Long = 25000, ref: String? = null, source: TxnSource = TxnSource.SMS, at: Long = t0) =
        Fingerprint(amount, "DEBIT", ref, source, at)

    @Test fun smsAndNotificationWithinWindowMerge() =
        assertTrue(Deduplicator.isSamePayment(fp(ref = "123"), fp(source = TxnSource.NOTIFICATION, at = t0 + 60_000)))

    @Test fun outsideWindowDoNotMerge() =
        assertFalse(Deduplicator.isSamePayment(fp(), fp(source = TxnSource.NOTIFICATION, at = t0 + 10 * 60_000)))

    @Test fun twoSmsSameAmountAreTwoPayments() =
        assertFalse(Deduplicator.isSamePayment(fp(), fp(at = t0 + 30_000)))

    @Test fun sameReferenceMerges() =
        assertTrue(Deduplicator.isSamePayment(fp(ref = "123"), fp(ref = "123", at = t0 + 3_600_000)))

    @Test fun differentReferencesNeverMerge() =
        assertFalse(Deduplicator.isSamePayment(fp(ref = "123"), fp(ref = "456", source = TxnSource.NOTIFICATION)))

    @Test fun cashEntriesNeverMerge() =
        assertFalse(Deduplicator.isSamePayment(fp(source = TxnSource.CASH), fp(at = t0 + 30_000)))

    @Test fun differentAmountsNeverMerge() =
        assertFalse(Deduplicator.isSamePayment(fp(), fp(amount = 25100, source = TxnSource.NOTIFICATION)))
}
