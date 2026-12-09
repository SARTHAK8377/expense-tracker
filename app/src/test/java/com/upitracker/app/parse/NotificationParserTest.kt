package com.upitracker.app.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationParserTest {

    private val gpay = "com.google.android.apps.nbu.paisa.user"
    private val phonepe = "com.phonepe.app"
    private val paytm = "net.one97.paytm"

    @Test fun paidToMerchant() {
        val t = NotificationParser.parse(paytm, "Payment successful", "Paid ₹250 to Swiggy")!!
        assertEquals(25000L, t.amountPaise)
        assertEquals(TxnType.DEBIT, t.type)
        assertEquals("Swiggy", t.payeeName)
        assertEquals("Paytm", t.institution)
    }

    @Test fun amountFirstToPerson() {
        val t = NotificationParser.parse(gpay, "", "₹1,200 paid to Ramesh Kumar")!!
        assertEquals(120000L, t.amountPaise)
        assertEquals("Ramesh Kumar", t.payeeName)
    }

    @Test fun paymentOfSuccessful() {
        val t = NotificationParser.parse(phonepe, "", "Payment of ₹349 to Blinkit successful")!!
        assertEquals(34900L, t.amountPaise)
        assertEquals("Blinkit", t.payeeName)
    }

    @Test fun paidToVpa() {
        val t = NotificationParser.parse(gpay, "", "You paid ₹99 to swiggy@icici")!!
        assertEquals("swiggy@icici", t.payeeVpa)
        assertNull(t.payeeName)
    }

    @Test fun received() {
        val t = NotificationParser.parse(phonepe, "", "Received ₹500 from Priya Sharma")!!
        assertEquals(TxnType.CREDIT, t.type)
        assertEquals("Priya Sharma", t.payeeName)
    }

    @Test fun ignoresRequestsAndOtherApps() {
        assertNull(NotificationParser.parse(gpay, "", "Ramesh requested ₹500 from you"))
        assertNull(NotificationParser.parse(paytm, "", "You won ₹10 cashback! Scratch now"))
        assertNull(NotificationParser.parse("com.whatsapp", "", "Paid ₹250 to Swiggy"))
    }
}
