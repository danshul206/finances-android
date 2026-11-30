package `in`.anshul.finances.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Messages follow the real bank formats, with made-up numbers and names. */
class SmsParserTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val cfg = ParserConfig(
        accountsByLast4 = mapOf("1111" to "sbi", "2222" to "slice", "3333" to "roar", "4444" to "hdfc", "5555" to "axis", "0099" to "slice_loan"),
        borrowAccountId = "slice_loan",
        borrowLast4 = "0099",
        nachAccountId = "airtel_loan",
        selfPattern = Regex("test\\s*user", RegexOption.IGNORE_CASE),
        salaryPattern = Regex("acme", RegexOption.IGNORE_CASE),
    )
    private val t0 = LocalDateTime.of(2026, 11, 16, 11, 15).atZone(zone).toInstant().toEpochMilli()

    private fun one(body: String, time: Long = t0): ParsedEvent {
        val r = SmsParser.parse(body, time, cfg)
        assertTrue("Expected events for: $body but got $r", r is ParseResult.Events)
        val e = (r as ParseResult.Events).events
        assertEquals(1, e.size)
        return e[0]
    }

    private fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    @Test fun upiDebitToShop() {
        val e = one("Dear UPI user A/C X1111 debited by 290.00 on date 28Aug26 trf to Ravi Kumar Refno 191730739890 If not u? call-1800111109 for other services-18001234-SBI")
        assertEquals("sbi", e.accountId); assertEquals(Dir.OUT, e.dir); assertEquals(290.0, e.amount, 0.001)
        assertEquals("expense", e.kind); assertEquals("Ravi Kumar", e.counterparty); assertEquals("191730739890", e.ref)
        assertEquals(LocalDate.of(2026, 8, 28), day(e.time))
    }

    @Test fun upiDebitToSelfIsTransfer() {
        val e = one("Dear UPI user A/C X1111 debited by 5,000.00 on date 16Nov26 trf to TEST USER Refno 123456789012 If not u? call-1800111109 -SBI")
        assertEquals("transfer", e.kind); assertTrue(e.selfTransfer)
    }

    @Test fun upiDebitToCredIsCardPayment() {
        val e = one("Dear UPI user A/C X1111 debited by 4335.00 on date 05Aug26 trf to CRED Club Refno 123456789012 If not u? call-1800111109 -SBI")
        assertEquals("card_payment", e.kind)
    }

    @Test fun salaryCredit() {
        val e = one("Dear Customer, Your a/c no. XXXXXXXX1111 is credited by Rs.45000.00 on 05-08-26 by a/c linked to mobile 8XXXXXX030-ACME PVT LTD (IMPS Ref# 621721452879)-SBI")
        assertEquals("income", e.kind); assertEquals("Salary", e.category); assertEquals(45000.0, e.amount, 0.001)
    }

    @Test fun sliceSendAndStatusAreSameShape() {
        val a = one("Rs. 47,000 sent from a/c xx2222 on 05-Nov-26 to Test User (UPI Ref: 630988112169). Not you? Call 08048329999 - slice")
        assertEquals("slice", a.accountId); assertEquals("transfer", a.kind); assertEquals(47000.0, a.amount, 0.001)
        val b = one("UPI payment of Rs. 128.74 from a/c xx2222 on 30-Nov-26 to Ravi Stores is pending. The status will be updated within 48 hours - slice")
        assertEquals("expense", b.kind); assertEquals("Ravi Stores", b.counterparty)
    }

    @Test fun sliceBorrowLandsInSavings() {
        val e = one("Rs. 2,000 received in A/c 2222 from A/c 0099 on 16-Nov-26. (Ref ID: 632000051367). Avl Bal Rs. 20,954.44. - slice")
        assertEquals("borrow", e.kind); assertEquals("slice", e.accountId); assertEquals("slice_loan", e.counterAccountId)
        assertEquals(20954.44, e.balanceFigure!!, 0.001)
    }

    @Test fun slicePaymentToSlice() {
        val e = one("Rs. 10,684.73 sent from a/c xx2222 to slice on 13-Nov-26 (Ref: 631700015468). Not you? Call 08048329999 - slice")
        assertEquals("card_payment", e.kind); assertEquals("slice_loan", e.counterAccountId); assertTrue(e.counterGuessed)
    }

    @Test fun cardSpendWithLimit() {
        val e = one("Rs. 13.46 spent at SAINI FILLING STATION. Card: 3333 Time: 26/09/2026, 08:05pm. Avl Limit: Rs. 33,845.54. Not you? Call 18002099999. -Roarbank by Unity SFB")
        assertEquals("roar", e.accountId); assertEquals("expense", e.kind); assertEquals("SAINI FILLING STATION", e.counterparty)
        assertEquals(33845.54, e.balanceFigure!!, 0.001)
    }

    @Test fun fuelSurchargeIsFee() {
        val e = one("Rs. 6.23 debited at Public Filling Station (fuel surcharge). Card: 3333 Time: 25/11/2026, 08:39am. Avl Balance: Rs. 30,358.77. Not you? Call 18002099999. - Roar by Unity SFB")
        assertEquals("fee", e.kind); assertEquals("Fees and charges", e.category)
    }

    @Test fun cardCredit() {
        val e = one("Rs. 1,154.46 credited to your card 3333. Avl Balance: Rs. 31,528.3. Questions? Call 18002099999. -Roarbank by Unity SFB")
        assertEquals("card_payment", e.kind); assertEquals(Dir.IN, e.dir)
    }

    @Test fun axisSpendPaymentCashback() {
        val s = one("Spent INR 299 using Axis Bank Credit Card no. XX5555 on 15-11-26 19:56:46 IST at GOOGLEPLAY. Avl limit: INR 39484.98. Not you? SMS BLOCK 5555 to +919951860002.")
        assertEquals("axis", s.accountId); assertEquals("GOOGLEPLAY", s.counterparty); assertEquals(LocalDate.of(2026, 11, 15), day(s.time))
        val p = one("Payment of INR 20455.02 has been received towards your Axis Bank Credit Card XX5555 on 16-11-26 - Axis Bank")
        assertEquals("card_payment", p.kind); assertEquals(20455.02, p.amount, 0.001)
        val c = one("Congratulations! INR 617 cashback has been credited to your Airtel Axis Bank Credit Card no. XX5555 for OCT'26 spends. Break-up: 1% regular cashback on other spends: INR 617.")
        assertEquals("cashback", c.kind)
    }

    @Test fun hdfcFormats() {
        val u = one("Txn Rs.565.00 On HDFC Bank Card 4444 At paytmqr6z2hj1@ptys by UPI 082745598234 On 03-08 Not You? Call 18002586161/SMS BLOCK CC 4444 to 7308080808")
        assertEquals("hdfc", u.accountId); assertEquals(LocalDate.of(2026, 8, 3), day(u.time))
        val s = one("Spent Rs.6880 On HDFC Bank Card 4444 At ASSPL On 2026-08-01:06:51:31.Not You? To Block+Reissue Call 18002586161/SMS BLOCK CC 4444 to 7308080808")
        assertEquals(6880.0, s.amount, 0.001)
        val p = one("DEAR HDFCBANK CARDMEMBER, PAYMENT OF Rs. 60438.00 RECEIVED TOWARDS YOUR CREDIT CARD ENDING WITH 4444 ON 3-9-2026.YOUR AVAILABLE LIMIT IS RS. 90001.31")
        assertEquals("card_payment", p.kind); assertEquals(90001.31, p.balanceFigure!!, 0.001)
        val r = one("Alert! Rs. 5655.1 refunded by ASSPL on 05/AUG/2026 & adjusted against HDFC Bank Credit Card 4444 View updated balance here: https://example.com")
        assertEquals("refund", r.kind)
    }

    @Test fun billAndUpiLite() {
        val b = one("BSNL bill of INR 147.00 paid for Mobile Number- 9999999999 from your State Bank Of India account (XX1111) using BHIM. Refer txn history for further details. - NPCI")
        assertEquals("Bills", b.category)
        val l = one("Dear User UPI LITE disabled successfully on SBI and Rs.4850.00 transferred in your a/c no. XX1111. Ref No 161726261317 -SBI")
        assertEquals("transfer", l.kind); assertEquals(Dir.IN, l.dir)
    }

    @Test fun nachEmiGoesToLoan() {
        val e = one("Dear Customer, Your A/C XXXXX1111 has a debit by NACH of Rs 9,275.00 on 05/12/26. Avl Bal Rs 1,234.56.-SBI")
        assertEquals("emi", e.kind); assertEquals("airtel_loan", e.counterAccountId); assertEquals(1234.56, e.balanceFigure!!, 0.001)
    }

    @Test fun otpAndRemindersAreIgnored() {
        assertEquals(ParseResult.Ignored, SmsParser.parse("123456 is your OTP for txn of Rs 500 at Amazon on card 3333", t0, cfg))
        assertEquals(ParseResult.Ignored, SmsParser.parse("Rs 9,275 will be auto-debited from A/C X1111 on 05-12-26", t0, cfg))
        assertEquals(ParseResult.Ignored, SmsParser.parse("Hi! Flat 50% off on your next order. Shop now", t0, cfg))
    }

    @Test fun unknownAccountIsNotLogged() {
        val r = SmsParser.parse("Dear UPI user A/C X9876 debited by 100.00 on date 28Aug26 trf to Shop Refno 1 If not u? -SBI", t0, cfg)
        assertTrue(r is ParseResult.Unknown)
    }

    @Test fun genericFallbackNeedsReview() {
        val e = one("Your A/c XX1111 is debited for Rs. 250.00 towards Metro Card Recharge on 16-Nov. Avl Bal Rs. 1000.00")
        assertEquals("expense", e.kind); assertTrue(e.needsReview); assertEquals(250.0, e.amount, 0.001)
        assertNotNull(e.balanceFigure)
    }

    @Test fun dates() {
        assertEquals(LocalDate.of(2026, 10, 16), SmsParser.date("16-Oct-26"))
        assertEquals(LocalDate.of(2026, 8, 5), SmsParser.date("05Aug26"))
        assertEquals(LocalDate.of(2026, 8, 5), SmsParser.date("05-08-26"))
        assertEquals(LocalDate.of(2026, 8, 24), SmsParser.date("24/08/2026"))
        assertEquals(LocalDate.of(2026, 8, 1), SmsParser.date("2026-08-01"))
        assertNull(SmsParser.date("nonsense"))
    }

    @Test fun categories() {
        assertEquals("Groceries and fuel", Categories.guess("SAINI FILLING STATION"))
        assertEquals("Food outside", Categories.guess("ROOSTER KING"))
        assertEquals("Subscriptions", Categories.guess("GOOGLEPLAY"))
        assertNull(Categories.guess("RAVI KUMAR"))
    }

    @Test fun notifications() {
        val r = NotificationParser.parse("Payment successful", "₹540 paid to Sharma Kirana from slice savings account")
        assertNotNull(r); assertEquals(Dir.OUT, r!!.dir); assertEquals(540.0, r.amount, 0.001); assertEquals("Sharma Kirana", r.counterparty)
        val i = NotificationParser.parse("Money received", "You have received ₹1,200 from Ravi Kumar in SBI account")
        assertNotNull(i); assertEquals(Dir.IN, i!!.dir); assertEquals("Ravi Kumar", i.counterparty)
        assertNull(NotificationParser.parse("Offer", "Get ₹100 cashback up to on your next payment"))
        assertNull(NotificationParser.parse("Payment pending", "₹540 to Sharma Kirana is pending"))
    }
}
