package com.upitracker.app.ingest

import com.upitracker.app.data.FlowKind
import com.upitracker.app.data.TransactionEntity
import com.upitracker.app.data.spendPaise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyFlowTest {
    private val minute = 60_000L
    private val day = 24 * 60 * minute

    private fun txn(
        id: Long, type: String, rupees: Long, raw: String, name: String? = null, vpa: String? = null,
        account: String? = "1234", at: Long = 0, source: String = "SMS", flow: String? = null,
    ) = TransactionEntity(
        id = id, amountPaise = rupees * 100, type = type, payeeName = name, payeeVpa = vpa, payeeKind = "UNKNOWN",
        accountLast4 = account, reference = null, institution = "HDFC", source = source, sourceKey = "k$id",
        timestamp = at, category = "Miscellaneous", note = null, needsReview = false, rawText = raw, flow = flow,
    )

    // ---- Card bills ----

    @Test fun billPaidFromBankIsACardBill() {
        assertTrue(MoneyFlow.isCardBill(txn(1, "DEBIT", 5_000, "Rs.5000.00 debited from A/c XX1234 towards HDFC Credit Card XX5678 payment.")))
        assertTrue(MoneyFlow.isCardBill(txn(2, "DEBIT", 5_000, "Sent Rs.5000.00 From HDFC Bank A/C *1234 To CRED", name = "CRED", vpa = "cred.club@axisb")))
    }

    @Test fun moreCardBillWordings() {
        assertTrue(MoneyFlow.isCardBill(txn(7, "DEBIT", 5_000, "Paid Rs.5000 to HDFC Credit Card", name = "HDFC Credit Card")))
        assertTrue(MoneyFlow.isCardBill(txn(8, "DEBIT", 5_000, "Payment of Rs.5000 for HDFC Credit Card via BBPS successful")))
        assertTrue(MoneyFlow.isCardBill(txn(9, "DEBIT", 5_000, "Rs.5000 debited from A/c XX1234 towards SBI Card payment")))
        assertTrue(MoneyFlow.isCardBill(txn(14, "DEBIT", 5_000, "Credit Card autopay of Rs 5000 debited from A/c XX1234")))
    }

    @Test fun otherCardsAreNotCreditCardBills() {
        assertFalse(MoneyFlow.isCardBill(txn(15, "DEBIT", 499, "Rs.499 debited from A/c XX1234 towards your Debit Card annual fee")))
        assertFalse(MoneyFlow.isCardBill(txn(16, "DEBIT", 200, "Rs.200 debited from A/c XX1234 towards Metro card recharge")))
        assertFalse(MoneyFlow.isCardBill(txn(17, "DEBIT", 500, "Paid Rs.500 using HDFC Credit Card at ZOMATO")))
    }

    @Test fun bankDebitPairsWithTheCardCompanysConfirmation() {
        val credit = txn(18, "CREDIT", 5_000, "Payment of Rs.5,000 received towards your SBI Credit Card ending 5678.", account = "5678", at = 2 * day)
        assertTrue(MoneyFlow.canBeBillDebit(txn(19, "DEBIT", 5_000, "Rs.5000 debited from A/c XX1234 by NEFT", account = "1234", at = 0), credit))
        assertFalse(MoneyFlow.canBeBillDebit(txn(20, "DEBIT", 5_000, "Rs.5000 spent at AMAZON", account = "1234", at = 0), credit)) // a purchase
        assertFalse(MoneyFlow.canBeBillDebit(txn(21, "DEBIT", 5_000, "debited", account = "1234", at = 6 * day), credit)) // too far apart
    }

    @Test fun aPurchaseIsNotRefundedTwice() {
        val purchase = txn(60, "DEBIT", 1_000, "Paid to AMAZON", name = "AMAZON", at = 0)
        val refund = txn(61, "CREDIT", 800, "refund from AMAZON", name = "AMAZON", at = day)
        assertEquals(60L, MoneyFlow.refundTarget(refund, listOf(purchase))?.id)
        assertNull(MoneyFlow.refundTarget(refund, listOf(purchase), refundedSoFar = mapOf(60L to 1_000_00L)))
    }

    @Test fun cardCompanyReceivingPaymentIsNotIncome() {
        assertTrue(MoneyFlow.isCardBill(txn(3, "CREDIT", 5_000, "Payment of Rs.5,000 received towards your SBI Credit Card ending 5678. Thank you.")))
    }

    @Test fun purchasesOnTheCardAreSpending() {
        assertFalse(MoneyFlow.isCardBill(txn(4, "DEBIT", 500, "Rs.500 spent on your SBI Credit Card ending 5678 at AMAZON on 30/10/26.")))
        // Rent paid through CRED is charged to the card: real spending.
        assertFalse(MoneyFlow.isCardBill(txn(5, "DEBIT", 20_000, "Rs.20000 spent on HDFC Credit Card XX5678 at CRED", name = "CRED")))
        assertFalse(MoneyFlow.isCardBill(txn(6, "DEBIT", 300, "Sent Rs.300 to CREDENCE CAFE", name = "CREDENCE CAFE")))
    }

    // ---- Own transfers ----

    @Test fun sameAmountBetweenTwoOfYourAccountsIsATransfer() {
        val out = txn(10, "DEBIT", 10_000, "Rs.10000 debited from A/c XX1234", account = "1234", at = 0)
        val inn = txn(11, "CREDIT", 10_000, "Rs.10000 credited to A/c XX9876", account = "9876", at = 3 * minute)
        assertTrue(MoneyFlow.isSelfTransfer(out, inn))
        assertFalse(MoneyFlow.isSelfTransfer(out, inn.copy(accountLast4 = "1234"))) // same account
        assertFalse(MoneyFlow.isSelfTransfer(out, inn.copy(timestamp = 30 * minute))) // too far apart
        assertFalse(MoneyFlow.isSelfTransfer(out, inn.copy(amountPaise = 9_999_00)))
    }

    @Test fun cardPurchaseMatchingAFriendsPaymentIsNotATransfer() {
        val purchase = txn(12, "DEBIT", 500, "Rs.500 spent on Credit Card XX5678 at ZOMATO", account = "5678")
        val friend = txn(13, "CREDIT", 500, "Rs.500 credited to A/c XX1234 from RAHUL", account = "1234", at = minute)
        assertFalse(MoneyFlow.isSelfTransfer(purchase, friend))
    }

    // ---- Refunds ----

    @Test fun refundFindsThePurchaseFromTheSameShop() {
        val older = txn(20, "DEBIT", 2_000, "Paid to AMAZON", name = "AMAZON PAY INDIA", at = 0)
        val newer = txn(21, "DEBIT", 1_500, "Paid to AMAZON", vpa = "amazon@apl", at = 5 * day)
        val other = txn(22, "DEBIT", 3_000, "Paid to FLIPKART", name = "FLIPKART", at = 6 * day)
        val refund = txn(23, "CREDIT", 1_000, "Rs.1000 credited to A/c XX1234 towards refund from AMAZON", name = "AMAZON", at = 8 * day)
        assertTrue(MoneyFlow.isRefund(refund))
        assertEquals(21L, MoneyFlow.refundTarget(refund, listOf(older, newer, other))?.id)
    }

    @Test fun failedPaymentReversedMatchesTheSameAmount() {
        val failed = txn(30, "DEBIT", 250, "Rs.250 debited", name = "SHARMA STORE", at = 0)
        val reversal = txn(31, "CREDIT", 250, "Rs.250 reversed to your A/c XX1234", at = day)
        assertEquals(30L, MoneyFlow.refundTarget(reversal, listOf(failed))?.id)
        assertNull(MoneyFlow.refundTarget(reversal.copy(timestamp = 10 * day), listOf(failed))) // too late to be a reversal
    }

    @Test fun cashbackIsNotARefund() {
        assertFalse(MoneyFlow.isRefund(txn(40, "CREDIT", 50, "Rs.50 cashback credited to your A/c")))
    }

    @Test fun spendingCountsPurchasesAndNetsRefunds() {
        assertEquals(50_000L, txn(50, "DEBIT", 500, "").spendPaise)
        assertEquals(-20_000L, txn(51, "CREDIT", 200, "", flow = FlowKind.REFUND).spendPaise)
        assertEquals(0L, txn(52, "DEBIT", 5_000, "", flow = FlowKind.CARD_BILL).spendPaise)
        assertEquals(0L, txn(53, "DEBIT", 5_000, "", flow = FlowKind.SELF).spendPaise)
        assertEquals(0L, txn(54, "CREDIT", 900, "").spendPaise)
    }
}
