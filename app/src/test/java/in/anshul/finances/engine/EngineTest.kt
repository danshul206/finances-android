package `in`.anshul.finances.engine

import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Budget
import `in`.anshul.finances.data.Checkpoint
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import `in`.anshul.finances.statement.Classifier
import `in`.anshul.finances.statement.ClassifyConfig
import `in`.anshul.finances.statement.StatementParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class EngineTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(d: String, h: Int = 12, m: Int = 0) = LocalDate.parse(d).atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private val bank = Account("bank", "Bank", "bank")
    private val card = Account("card", "Card", "card", creditLimit = 50000.0)
    private val loan = Account("loan", "Loan", "loan")

    private fun out(id: String, d: String, amt: Double, from: String, kind: String = "expense", cat: String = "Food outside", h: Int = 12) =
        Tx(id, at(d, h), amt, fromAccount = from, kind = kind, category = cat, merchant = "Shop $id")

    private fun inn(id: String, d: String, amt: Double, to: String, kind: String = "income") =
        Tx(id, at(d), amt, toAccount = to, kind = kind)

    @Test fun balanceIsOpeningPlusLaterTransactions() {
        val cps = listOf(Checkpoint("o", "bank", at("2026-01-01", 0), 1000.0, source = "opening"))
        val txs = listOf(
            out("old", "2025-12-31", 400.0, "bank"),
            out("a", "2026-01-05", 250.0, "bank"),
            inn("b", "2026-01-10", 500.0, "bank"),
        )
        assertEquals(1250.0, Balances.state(bank, txs, cps).balance, 0.001)
    }

    @Test fun laterCheckpointsDoNotResetTheBalance() {
        val cps = listOf(
            Checkpoint("o", "bank", at("2026-01-01", 0), 1000.0, source = "opening"),
            Checkpoint("x", "bank", at("2026-02-01", 0), 5.0, source = "sms"),
        )
        val txs = listOf(out("a", "2026-01-05", 250.0, "bank"))
        assertEquals(750.0, Balances.state(bank, txs, cps).balance, 0.001)
    }

    @Test fun correctionMatchesTheRealBalance() {
        val cps = listOf(Checkpoint("o", "bank", at("2026-01-01", 0), 128.74, source = "opening"))
        val real = 72.67
        val shown = Balances.state(bank, emptyList(), cps).balance
        val diff = real - shown
        val fix = Tx("fix", at("2026-11-30", 13), kotlin.math.abs(diff), fromAccount = if (diff < 0) "bank" else "", toAccount = if (diff > 0) "bank" else "", kind = "adjustment")
        assertEquals(real, Balances.state(bank, listOf(fix), cps).balance, 0.001)
    }

    @Test fun passbookRunsBackwardsFromTheBalance() {
        val cps = listOf(Checkpoint("o", "bank", at("2026-01-01", 0), 1000.0, source = "opening"))
        val txs = listOf(out("a", "2026-01-05", 200.0, "bank"), inn("b", "2026-01-06", 50.0, "bank"))
        val st = Balances.state(bank, txs, cps)
        val book = Balances.passbook(st, txs)
        assertEquals("b", book[0].first.id); assertEquals(850.0, book[0].second!!, 0.001)
        assertEquals("a", book[1].first.id); assertEquals(800.0, book[1].second!!, 0.001)
    }

    @Test fun cardUsageAndAvailable() {
        val cps = listOf(Checkpoint("o", "card", at("2026-01-01", 0), -10000.0, source = "opening"))
        val txs = listOf(out("a", "2026-01-05", 2000.0, "card"), inn("p", "2026-01-07", 5000.0, "card", "card_payment"))
        val st = Balances.state(card, txs, cps)
        assertEquals(7000.0, st.owed, 0.001)
        assertEquals(43000.0, st.available!!, 0.001)
    }

    @Test fun safeToSpendKeepsMoneyForBillsBeforePayday() {
        val today = LocalDate.parse("2026-11-30")
        val cps = listOf(
            Checkpoint("o", "bank", at("2026-11-01", 0), 3000.0, source = "opening"),
            Checkpoint("l", "loan", at("2026-11-01", 0), -50000.0, source = "opening"),
        )
        val states = Balances.compute(listOf(bank, loan), emptyList(), cps).values
        val todos = listOf(
            Todo("t1", "2026-12-03", "EMI", 1000.0, "loan"),
            Todo("t2", "2026-12-20", "Later EMI", 9000.0, "loan"),
        )
        val s = Insights.safeToSpend(emptyList(), emptyList(), states, todos, salaryDay = 5, today = today)
        assertEquals(LocalDate.parse("2026-12-05"), s.payday)
        assertEquals(5, s.daysToPayday)
        assertEquals(1000.0, s.billsBeforePayday, 0.001)
        assertEquals(400.0, s.today, 0.001)
        assertEquals("cash", s.limitedBy)
    }

    @Test fun safeToSpendNeverGoesBelowZero() {
        val today = LocalDate.parse("2026-11-30")
        val cps = listOf(Checkpoint("o", "bank", at("2026-11-01", 0), 100.0, source = "opening"))
        val states = Balances.compute(listOf(bank, loan), emptyList(), cps).values
        val todos = listOf(Todo("t1", "2026-12-03", "EMI", 1000.0, "loan"))
        assertEquals(0.0, Insights.safeToSpend(emptyList(), emptyList(), states, todos, 5, today).today, 0.001)
    }

    @Test fun budgetCanBeTheLowerLimit() {
        val today = LocalDate.parse("2026-11-21")
        val cps = listOf(Checkpoint("o", "bank", at("2026-11-01", 0), 100000.0, source = "opening"))
        val txs = listOf(out("a", "2026-11-10", 6000.0, "bank"), out("b", "2026-11-21", 100.0, "bank", h = 9))
        val states = Balances.compute(listOf(bank), txs, cps).values
        val s = Insights.safeToSpend(listOf(Budget("f", "Food outside", 9000.0)), txs, states, emptyList(), 5, today)
        // 3000 left before today, 10 days left, 100 spent today.
        assertEquals("budget", s.limitedBy)
        assertEquals(200.0, s.today, 0.001)
    }

    private val cfg = ClassifyConfig(
        selfIds = listOf("9990001111"),
        selfName = Regex("^test user", RegexOption.IGNORE_CASE),
        salary = Regex("acme corp", RegexOption.IGNORE_CASE),
        bankCodes = mapOf("NESF" to "wallet"),
        payees = mapOf("cardbiller" to "card", "lendr" to "loan"),
        accountTypes = mapOf("card" to "card", "loan" to "loan", "wallet" to "bank"),
    )

    @Test fun classifierReadsUpiLines() {
        val self = Classifier.classify("UPI/DR/123456/TEST USER/NESF/9990001111@nesf/x", true, cfg)
        assertEquals("transfer", self.kind); assertEquals("wallet", self.counter)
        val bill = Classifier.classify("UPI/DR/123457/CARD CO/HDFC/cardbiller@x/pay", true, cfg)
        assertEquals("card_payment", bill.kind); assertEquals("card", bill.counter)
        val borrow = Classifier.classify("UPI/CR/123458/LENDER/YESB/lendr@ybl/loan", false, cfg)
        assertEquals("borrow", borrow.kind); assertEquals("loan", borrow.counter)
        val shop = Classifier.classify("UPI/DR/123459/SOME SHOP/PYTM/shop@paytm/x", true, cfg)
        assertEquals("expense", shop.kind); assertEquals("SOME SHOP", shop.merchant)
        assertEquals("123459", Classifier.ref("UPI/DR/123459/SOME SHOP/PYTM/shop@paytm/x"))
    }

    @Test fun classifierReadsOtherLines() {
        assertEquals("Salary", Classifier.classify("NEFT ACME CORP PVT LTD", false, cfg).merchant)
        assertEquals("fee", Classifier.classify("DEBIT CARD AMC CHARGES", true, cfg).kind)
        assertEquals("emi", Classifier.classify("NACH DR LENDR FINANCE", true, cfg).kind)
        assertEquals("Cash", Classifier.classify("ATM WDL CITY BRANCH", true, cfg).category)
    }

    @Test fun parserFindsTheTableUnderABankHeader() {
        val rows = listOf(
            listOf("Account name", "Test"),
            listOf(""),
            listOf("Txn Date", "Value Date", "Description", "Ref No", "Debit", "Credit", "Balance"),
            listOf("01/11/2026", "01/11/2026", "UPI/DR/1/SHOP/X/a@b/", "", "100.00", "", "900.00"),
            listOf("02/11/2026", "02/11/2026", "UPI/CR/2/FRIEND/X/c@d/", "", "", "1,000.00", "1,900.00"),
        )
        val st = StatementParser.parse(rows)
        assertEquals(2, st.rows.size)
        assertEquals(1000.0, st.opening!!, 0.001)
        assertEquals(1900.0, st.closing!!, 0.001)
    }

    @Test fun parserHandlesASignedAmountColumn() {
        val rows = listOf(
            listOf("Date & Time", "Description", "Amount", "Closing balance"),
            listOf("30 Nov 2026, 1:13 PM", "Paid to shop", "-₹250.00", "750.00"),
            listOf("30 Nov 2026, 2:00 PM", "Received", "+₹50", "800.00"),
        )
        val st = StatementParser.parse(rows)
        assertEquals(2, st.rows.size)
        assertEquals(250.0, st.rows[0].debit, 0.001)
        assertEquals(50.0, st.rows[1].credit, 0.001)
        assertTrue(st.rows.all { it.date == LocalDate.parse("2026-11-30") })
        assertNull(StatementParser.num(""))
    }
}
