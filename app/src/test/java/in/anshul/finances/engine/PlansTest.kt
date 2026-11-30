package `in`.anshul.finances.engine

import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Loan
import `in`.anshul.finances.data.Sub
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

class PlansTest {
    private val start = YearMonth.of(2026, 12)
    private val loanAcc = Account("loan_a", "Loan A", "loan")
    private val emiLoan = Loan("loan_a", rate = 19.0, emi = 9275.0, balanceIs = "repayment")
    private val schedLoan = Loan(
        "loan_b", rate = 26.5,
        schedule = "2026-12:16825.75|2027-01:14225.80|2027-02:11633.18|2027-03:10686.72|2027-04:10492.32|2027-05:8275.31|" +
            "2027-06:7781.34|2027-07:7090.53|2027-08:6829.92|2027-09:6569.46|2027-10:6437.46|2027-11:6437.40|2027-12:1094.38|" +
            "2028-01:1094.38|2028-02:1094.45",
    )

    private fun tx(day: Int, amount: Double, from: String, to: String, kind: String, merchant: String = "", category: String = "", month: Int = 12) =
        Tx("t$day$amount$kind", Dates.ms(LocalDateTime.of(if (month >= 8) 2026 else 2027, month, day, 10, 0)), amount, from, to, kind, merchant, category)

    @Test fun repaymentBalanceGivesPrincipal() {
        val d = DebtPlanner.debt(loanAcc, 204055.0, emiLoan, start)
        assertEquals(171172.0, d.principal, 50.0)
        val plan = DebtPlanner.simulate(listOf(d))
        assertEquals(22, plan.months)
        assertEquals(204055.0 - 171172.0, plan.interest, 200.0)
    }

    @Test fun scheduleRunsToTheEnd() {
        val d = DebtPlanner.debt(Account("loan_b", "Loan B", "loan"), 103376.25, schedLoan, start)
        val plan = DebtPlanner.simulate(listOf(d))
        assertEquals(15, plan.months)
    }

    @Test fun extraPaymentsClearSoonerAndSaveInterest() {
        val a = DebtPlanner.debt(loanAcc, 204055.0, emiLoan, start)
        val b = DebtPlanner.debt(Account("loan_b", "Loan B", "loan"), 103376.25, schedLoan, start)
        val base = DebtPlanner.simulate(listOf(a, b))
        val faster = DebtPlanner.simulate(listOf(a, b), extraMonthly = 5000.0)
        assertTrue(faster.months!! < base.months!!)
        assertTrue(faster.interest < base.interest)
        // The higher-rate loan gets the extra first.
        assertTrue(faster.outcomes.getValue("loan_b").months!! < base.outcomes.getValue("loan_b").months!!)
        val lump = DebtPlanner.simulate(listOf(a, b), lumpSum = 20000.0, target = "loan_a")
        assertTrue(lump.outcomes.getValue("loan_a").months!! < base.outcomes.getValue("loan_a").months!!)
    }

    @Test fun cardWithoutDetailsIsPaidNextMonth() {
        val d = DebtPlanner.debt(Account("roar", "Roar", "card"), 7136.23, null, start)
        assertEquals(1, DebtPlanner.simulate(listOf(d)).months)
    }

    @Test fun autoTickMatchesAmountAccountAndDate() {
        val todos = listOf(
            Todo("move", "2026-12-04", "Move Airtel EMI money to SBI", 9275.0, "sbi"),
            Todo("emi", "2026-12-05", "Airtel EMI auto-debit", 9275.0, "loan_a"),
            Todo("salary", "2026-12-05", "Keep money aside", 7500.0, "slice"),
        )
        assertEquals("emi", AutoTick.todoFor(tx(5, 9275.0, "sbi", "loan_a", "emi"), todos)?.id)
        assertEquals("move", AutoTick.todoFor(tx(3, 9275.0, "slice", "sbi", "transfer"), todos)?.id)
        assertNull(AutoTick.todoFor(tx(20, 9275.0, "sbi", "loan_a", "emi"), todos))
        assertNull(AutoTick.todoFor(tx(5, 120.0, "sbi", "", "expense"), todos))
    }

    @Test fun subscriptionsMatchAndRoll() {
        val sub = Sub("s", "Google Play", "GOOGLEPLAY", 299.0, nextDue = "2026-12-15")
        assertNotNull(AutoTick.subFor(tx(15, 299.0, "axis", "", "expense", "GOOGLEPLAY"), listOf(sub)))
        assertNull(AutoTick.subFor(tx(15, 2999.0, "axis", "", "expense", "GOOGLEPLAY"), listOf(sub)))
        assertEquals("2027-01-15", AutoTick.nextDue(sub, LocalDate.of(2026, 12, 15)))
    }

    @Test fun detectsSteadyMonthlyPayments() {
        val txs = listOf(
            tx(15, 299.0, "axis", "", "expense", "GOOGLEPLAY", "Subscriptions", month = 10),
            tx(15, 299.0, "axis", "", "expense", "GOOGLEPLAY", "Subscriptions", month = 11),
            tx(1, 999.5, "hdfc", "", "expense", "openai", "Subscriptions", month = 10),
            tx(1, 1999.0, "hdfc", "", "expense", "openai", "Subscriptions", month = 11),
        )
        val guesses = SubDetector.detect(txs, emptyList(), LocalDate.of(2026, 12, 1))
        assertEquals(listOf("GOOGLEPLAY"), guesses.map { it.key })
        assertTrue(SubDetector.detect(txs, listOf(Sub("x", "GP", "GOOGLEPLAY", 299.0)), LocalDate.of(2026, 12, 1)).isEmpty())
    }

    @Test fun weekSummary() {
        val txs = listOf(
            tx(7, 500.0, "sbi", "", "expense", "Shop", "Groceries and fuel"),
            tx(9, 200.0, "roar", "", "expense", "Cafe", "Food outside"),
            tx(2, 100.0, "roar", "", "expense", "Cafe", "Food outside"),
            tx(8, 2000.0, "slice_loan", "slice", "borrow"),
        )
        val w = Weekly.summary(txs, Weekly.monday(LocalDate.of(2026, 12, 9)))
        assertEquals(LocalDate.of(2026, 12, 7), w.start)
        assertEquals(700.0, w.spent, 0.01)
        assertEquals(100.0, w.previousSpent, 0.01)
        assertEquals(1, w.borrowCount)
    }

    @Test fun goalMonthly() {
        assertEquals(10000.0, Goals.perMonth(60000.0, 0.0, "2027-06-01", LocalDate.of(2026, 12, 1))!!, 0.01)
        assertNull(Goals.perMonth(60000.0, 0.0, "", LocalDate.of(2026, 12, 1)))
    }
}
