package com.upitracker.app.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BankSmsParserTest {

    private fun parse(sender: String, body: String): ParsedTransaction =
        BankSmsParser.parse(sender, body).also { assertNotNull("expected a transaction for: $body", it) }!!

    private fun assertTxn(
        t: ParsedTransaction,
        paise: Long,
        type: TxnType = TxnType.DEBIT,
        name: String? = null,
        vpa: String? = null,
        account: String? = null,
        ref: String? = null,
        bank: String? = null,
    ) {
        assertEquals("amount", paise, t.amountPaise)
        assertEquals("type", type, t.type)
        assertEquals("name", name, t.payeeName)
        assertEquals("vpa", vpa, t.payeeVpa)
        assertEquals("account", account, t.accountLast4)
        assertEquals("reference", ref, t.reference)
        assertEquals("bank", bank, t.institution)
    }

    // ---- "Debit Card" and balance wording ----

    @Test fun refundToDebitCardIsMoneyIn() {
        val t = parse("VM-HDFCBK-S", "Your HDFC Bank Debit Card XX1234 has been credited with Rs.500.00 towards refund from AMAZON on 30-10-26.")
        assertEquals(TxnType.CREDIT, t.type)
        assertEquals(50000L, t.amountPaise)
    }

    @Test fun debitCardUseIsSpend() {
        val t = parse("VM-HDFCBK-S", "Thank you for using HDFC Bank Debit Card XX1234 for Rs.500.00 at AMAZON on 30-10-26.")
        assertEquals(TxnType.DEBIT, t.type)
        assertEquals(50000L, t.amountPaise)
    }

    @Test fun payeeStartingWithBalIsNotABalance() {
        val t = parse("VM-HDFCBK-S", "Paid to BALAJI MEDICAL Rs.250.00 from HDFC Bank A/C *1234 on 30/10/26. Avl Bal Rs.5000.00")
        assertEquals(25000L, t.amountPaise)
    }

    // ---- Formats and footers the second review found ----

    @Test fun bankOfBarodaDrCr() {
        val t = parse("VM-BOBTXN-S", "Rs.70.00 Dr. from A/C XXXXXX1234 and Cr. to xyz@paytm. Ref:432112345678. AvlBal:Rs1000.00")
        assertEquals(TxnType.DEBIT, t.type)
        assertEquals(7000L, t.amountPaise)
        assertEquals("xyz@paytm", t.payeeVpa)
    }

    @Test fun sbiCreditByTransfer() {
        val t = parse("BZ-CBSSBI", "Your A/C XXXXX123456 has a credit by Transfer of Rs 50,000.00 on 01/11/26. Avl Bal Rs 60,000.00 -SBI")
        assertEquals(TxnType.CREDIT, t.type)
        assertEquals(50_000_00L, t.amountPaise)
    }

    @Test fun safetyFooterDoesNotHideARealAlert() {
        val t = parse("VM-HDFCBK-S", "INR 1,250.00 debited from A/c XX1234 to swiggy@icici. UPI Ref 432112345678. Never share your OTP/PIN with anyone.")
        assertEquals(1_250_00L, t.amountPaise)
        assertNull(BankSmsParser.parse("VM-HDFCBK-S", "482913 is your OTP for a transaction of Rs.500 at AMAZON on HDFC Bank Card XX1234."))
    }

    @Test fun emiDebitWithNextDueDateIsKept() {
        val t = parse("VM-HDFCBK-S", "Rs 12,345 debited from A/c XX1234 towards EMI of Loan XX5678. Next EMI due date 05-12-26.")
        assertEquals(12_345_00L, t.amountPaise)
    }

    @Test fun advanceDebitNoticesAreNotPayments() {
        assertNull(BankSmsParser.parse("VM-HDFCBK-S", "Your A/c XX1234 will be auto-debited for Rs 649.00 on 14-11-26 towards NETFLIX (UPI AutoPay)."))
        assertNull(BankSmsParser.parse("VM-HDFCBK-S", "Total due Rs 24,500, minimum due Rs 1,225 on your HDFC Bank Credit Card XX5678. Due date 20-11-26."))
    }

    @Test fun reversalOfAFailedPaymentIsMoneyBack() {
        val t = parse("VM-ICICIB-S", "Dear Customer, Acct XX123 is credited with Rs 500.00 on 12-Nov-26 towards reversal of failed UPI txn. UPI:432112345678-ICICI Bank")
        assertEquals(TxnType.CREDIT, t.type)
        assertNull(BankSmsParser.parse("VM-ICICIB-S", "Your UPI transaction of Rs 500.00 from Acct XX123 has failed. UPI:432112345678-ICICI Bank"))
    }

    @Test fun payeeUpiIdBeatsYourOwn() {
        val t = parse("VM-HDFCBK-S", "Rs 500.00 debited from A/c XX1234 (VPA sarth@okhdfcbank) to VPA swiggy@icici on 12-11-26. UPI Ref 432112345678")
        assertEquals("swiggy@icici", t.payeeVpa)
    }

    @Test fun promotionalSendersAreIgnored() =
        assertNull(BankSmsParser.parse("VM-HDFCBK-P", "Rs.5000 debited from A/c XX1234 to WINNER. Click here to claim"))

    @Test fun lookAlikeSenderIsKeptButNotTrusted() {
        val t = parse("AD-ALERTZ-S", "A/c XX1234 debited Rs 49,999.00 to SECURE HELP. Not you? Call 98xxxxxx")
        assertEquals(false, t.trustedSender)
        assertEquals(true, parse("VM-HDFCBK-S", "Sent Rs.250.00\nFrom HDFC Bank A/C *1234\nTo SWIGGY\nOn 30/10/26\nRef 123456789012").trustedSender)
    }

    // ---- Debits, one per bank ----

    @Test fun sbiUpiDebit() = assertTxn(
        parse("BZ-SBIUPI", "Dear UPI user A/C X1234 debited by 250.0 on date 30Oct26 trf to SWIGGY Refno 123456789012. If not u? call 1800111109. -SBI"),
        25000, name = "SWIGGY", account = "1234", ref = "123456789012", bank = "SBI",
    )

    @Test fun hdfcNewFormat() = assertTxn(
        parse("VM-HDFCBK-S", "Sent Rs.250.00\nFrom HDFC Bank A/C *1234\nTo SWIGGY\nOn 30/10/26\nRef 123456789012\nNot You?\nCall 18002586161/SMS BLOCK UPI to 7308080808"),
        25000, name = "SWIGGY", account = "1234", ref = "123456789012", bank = "HDFC",
    )

    @Test fun hdfcVpaFormat() = assertTxn(
        parse("AD-HDFCBK", "Rs.1,250.50 debited from a/c **1234 on 30-10-26 to VPA swiggy@icici(UPI Ref No 123456789012). Not you? Call on 18002586161 to report"),
        125050, vpa = "swiggy@icici", account = "1234", ref = "123456789012", bank = "HDFC",
    )

    @Test fun hdfcVpaWithName() = assertTxn(
        parse("JD-HDFCBK", "Dear Customer, Rs.250.00 has been debited from account **1234 to VPA ramesh.k@okaxis RAMESH KUMAR on 30-10-26. Your UPI transaction reference number is 123456789012."),
        25000, name = "RAMESH KUMAR", vpa = "ramesh.k@okaxis", account = "1234", ref = "123456789012", bank = "HDFC",
    )

    @Test fun hdfcCardSpend() = assertTxn(
        parse("VM-HDFCBK", "Spent Rs.499.00 From HDFC Bank Card x1234 At AMAZON PAY On 2026-10-30:11:22:33 Not You? Call 18002586161"),
        49900, name = "AMAZON PAY", account = "1234", bank = "HDFC",
    )

    @Test fun iciciUpiDebit() = assertTxn(
        parse("JM-ICICIT", "ICICI Bank Acct XX234 debited for Rs 250.00 on 30-Oct-26; SWIGGY credited. UPI:123456789012. Call 18002662 for dispute. SMS BLOCK 234 to 9215676766."),
        25000, name = "SWIGGY", account = "234", ref = "123456789012", bank = "ICICI",
    )

    @Test fun iciciCardSpend() = assertTxn(
        parse("VK-ICICIB", "INR 499.00 spent using ICICI Bank Card XX1234 on 30-Oct-26 on AMAZON. Avl Limit: INR 50,000.00. If not you, call 1800 2662."),
        49900, name = "AMAZON", account = "1234", bank = "ICICI",
    )

    @Test fun axisUpiDebit() = assertTxn(
        parse("AX-AXISBK", "INR 250.00 debited\nA/c no. XX1234\n30-10-26, 12:01:02\nUPI/P2M/123456789012/SWIGGY\nNot you? SMS BLOCKUPI Cust ID to 919951860002\nAxis Bank"),
        25000, name = "SWIGGY", account = "1234", ref = "123456789012", bank = "Axis",
    )

    @Test fun axisPayToPerson() = assertTxn(
        parse("AX-AXISBK", "Debit INR 500.00\nA/c no. XX1234\n30-10-26 12:01:02\nUPI/P2A/123456789012/RAMESH KU\nSMS BLOCKUPI Cust ID to 919951860002\nAxis Bank"),
        50000, name = "RAMESH KU", account = "1234", ref = "123456789012", bank = "Axis",
    )

    @Test fun kotakUpiDebit() = assertTxn(
        parse("VM-KOTAKB", "Sent Rs.250.00 from Kotak Bank AC X1234 to swiggy@icici on 30-10-26.UPI Ref 123456789012. Not you, https://kotak.com/KBANKT/Fraud"),
        25000, vpa = "swiggy@icici", account = "1234", ref = "123456789012", bank = "Kotak",
    )

    @Test fun pnbUpiDebit() = assertTxn(
        parse("BP-PNBSMS", "A/c XX1234 debited INR 250.00 Dt 30-10-26 12:01:02 thru UPI:123456789012.Bal INR 5,000.00 Not u?Fwd this SMS to 9264092640 to block UPI.Download PNB ONE-PNB"),
        25000, account = "1234", ref = "123456789012", bank = "PNB",
    )

    @Test fun bankOfBarodaDebit() = assertTxn(
        parse("VM-BOBTXN", "Rs.250.00 transferred from A/c ...1234 to:UPI/123456789012. Total Bal:Rs.5000.00CR. Avlbl Amt:Rs.5000.00(30-10-2026 12:01:02) - Bank of Baroda"),
        25000, account = "1234", ref = "123456789012", bank = "Bank of Baroda",
    )

    @Test fun canaraDebit() = assertTxn(
        parse("AD-CANBNK", "Rs.250.00 paid thru A/C XX1234 on 30-10-26 12:01:02 to SWIGGY, UPI Ref 123456789012. If not done, SMS BLOCKUPI to 9901771222.-Canara Bank"),
        25000, name = "SWIGGY", account = "1234", ref = "123456789012", bank = "Canara",
    )

    @Test fun unionBankDebit() = assertTxn(
        parse("AD-UBOIND", "A/c *1234 Debited for Rs:250.00 on 30-10-2026 12:01:02 by Mob Bk ref no 123456789012 Avl Bal Rs:5000.00.If not you, Call 1800222243 -Union Bank of India"),
        25000, account = "1234", ref = "123456789012", bank = "Union Bank",
    )

    @Test fun indusIndDebit() = assertTxn(
        parse("VM-INDUSB", "IndusInd Bank: Your A/C 2xxxx1234 has been debited by INR 250.00 towards UPI/P2M/123456789012/SWIGGY. Avl Bal INR 5,000.00"),
        25000, name = "SWIGGY", account = "1234", ref = "123456789012", bank = "IndusInd",
    )

    @Test fun idfcFirstDebit() = assertTxn(
        parse("AD-IDFCFB", "Your A/C XXXXXXX1234 is debited by INR 250.00 on 30/10/26 12:01. New Bal :INR 5,000.00. UPI Ref 123456789012 to swiggy@icici"),
        25000, vpa = "swiggy@icici", account = "1234", ref = "123456789012", bank = "IDFC First",
    )

    @Test fun yesBankDebit() = assertTxn(
        parse("VM-YESBNK", "INR 250.00 debited from A/c XX1234 on 30-10-2026 for UPI-123456789012-SWIGGY. Avl Bal INR 5,000.00"),
        25000, name = "SWIGGY", account = "1234", ref = "123456789012", bank = "Yes Bank",
    )

    @Test fun unknownBankFallsBackToGenericParser() = assertTxn(
        parse("AD-FEDBNK", "Rs 1,999.00 debited from your A/c XX9876 to VPA blinkit@hdfcbank on 30-10-26. UPI Ref 612345678901."),
        199900, vpa = "blinkit@hdfcbank", account = "9876", ref = "612345678901", bank = null,
    )

    // ---- Credits ----

    @Test fun hdfcCredit() = assertTxn(
        parse("VM-HDFCBK", "Rs. 500.00 credited to HDFC Bank A/c XX1234 on 30-10-26 from VPA ramesh@ybl (UPI 123456789012)"),
        50000, type = TxnType.CREDIT, vpa = "ramesh@ybl", account = "1234", ref = "123456789012", bank = "HDFC",
    )

    @Test fun sbiCredit() = assertTxn(
        parse("BZ-SBIUPI", "Dear SBI UPI User, ur A/cX1234 credited by Rs500 on 30Oct26 by  (Ref no 123456789012)"),
        50000, type = TxnType.CREDIT, account = "1234", ref = "123456789012", bank = "SBI",
    )

    @Test fun kotakCredit() = assertTxn(
        parse("VM-KOTAKB", "Received Rs.500.00 in your Kotak Bank AC X1234 from ramesh@ybl on 30-10-26.UPI Ref:123456789012."),
        50000, type = TxnType.CREDIT, vpa = "ramesh@ybl", account = "1234", ref = "123456789012", bank = "Kotak",
    )

    // ---- Messages that must be ignored ----

    @Test fun ignoresOtp() = assertNull(BankSmsParser.parse("VM-HDFCBK", "123456 is your OTP for txn of Rs 250.00 at SWIGGY on HDFC Bank card XX1234. Do not share."))

    @Test fun ignoresFailed() = assertNull(BankSmsParser.parse("BZ-SBIUPI", "Your UPI txn of Rs 250.00 from A/c X1234 to swiggy@icici failed. Ref 123456789012"))

    @Test fun ignoresPromo() = assertNull(BankSmsParser.parse("AD-HDFCBK", "Get up to Rs 500 cashback on your HDFC Bank Credit Card. Apply now!"))

    @Test fun ignoresCollectRequest() = assertNull(BankSmsParser.parse("AX-AXISBK", "Ramesh has requested Rs 500.00 from your A/c XX1234 via UPI. Approve in your app."))

    @Test fun ignoresBillDue() = assertNull(BankSmsParser.parse("VK-ICICIB", "Your ICICI Bank Credit Card XX1234 bill of Rs 5,000.00 is due on 05-Nov-26. Min amt due Rs 250."))

    @Test fun ignoresBalanceAlert() = assertNull(BankSmsParser.parse("AD-HDFCBK", "Avl bal in your A/c XX1234 is Rs 5,000.00 as on 30-10-26."))

    @Test fun ignoresPersonalNumbers() = assertNull(BankSmsParser.parse("+919876543210", "Rs 250 debited from A/c XX1234 to swiggy@icici"))

    @Test fun ignoresNonBankWithoutAccount() = assertNull(BankSmsParser.parse("AD-SWIGGY", "Your order of Rs 250 has been paid. Enjoy your meal!"))
}
