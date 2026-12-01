package `in`.anshul.finances.engine

import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Budget
import `in`.anshul.finances.data.Checkpoint
import `in`.anshul.finances.data.Reserve
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReservesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(d: String, h: Int = 12) = LocalDate.parse(d).atTime(h, 0).atZone(zone).toInstant().toEpochMilli()

    private val bank = Account("bank", "Bank", "bank")
    private val wallet = Account("wallet", "Wallet", "bank")
    private val loan = Account("loan", "Loan", "loan")
    private val accounts = listOf(bank, wallet, loan)

    private fun states(bankBal: Double, walletBal: Double, txs: List<Tx> = emptyList()) = Balances.compute(
        accounts, txs,
        listOf(
            Checkpoint("o1", "bank", at("2026-11-01", 0), bankBal, source = "opening"),
            Checkpoint("o2", "wallet", at("2026-11-01", 0), walletBal, source = "opening"),
            Checkpoint("o3", "loan", at("2026-11-01", 0), -100000.0, source = "opening"),
        ),
    ).values

    private val emi = Todo("emi", "2026-12-05", "Loan EMI", 9275.0, "loan", payFrom = "bank")
    private val keep = Reserve("r1", "bank", 10246.0, "Loan EMI", target = "loan", todoId = "emi", due = "2026-12-05")

    @Test fun keptAsideMoneyIsNotFree() {
        val held = Reserves.held(states(10318.67, 1754.0), listOf(keep))
        val b = held.first { it.account.id == "bank" }
        assertEquals(72.67, b.free, 0.001)
        assertEquals(10246.0, b.reserved, 0.001)
        assertEquals(1826.67, Reserves.freeTotal(held), 0.001)
        assertEquals("wallet", Reserves.bestToUse(held, except = "bank")!!.account.id)
    }

    @Test fun safeToSpendUsesFreeMoneyAndSkipsCoveredBills() {
        val s = Insights.safeToSpend(emptyList(), emptyList(), states(10318.67, 1754.0), listOf(emi), 5, LocalDate.parse("2026-12-01"), reserves = listOf(keep))
        assertEquals(1826.67, s.cash, 0.001)
        assertEquals(10246.0, s.reserved, 0.001)
        assertEquals(0.0, s.billsBeforePayday, 0.001)
    }

    @Test fun emiToTheLoanEndsTheReserveWhateverTheAmount() {
        val paid = Tx("p", at("2026-12-05", 7), 9275.0, fromAccount = "bank", toAccount = "loan", kind = "emi")
        assertEquals(listOf("r1"), Reserves.settledBy(paid, listOf(keep), emptySet()).map { it.id })
        val shop = Tx("s", at("2026-12-02"), 300.0, fromAccount = "bank", kind = "expense")
        assertTrue(Reserves.settledBy(shop, listOf(keep), emptySet()).isEmpty())
        assertEquals(1, Reserves.settledBy(shop, listOf(keep), setOf("emi")).size)
    }

    @Test fun spendingFromKeptMoneyIsCaught() {
        val shop = Tx("s", at("2026-12-02"), 500.0, fromAccount = "bank", kind = "expense", category = "Food outside")
        val held = Reserves.held(states(10318.67, 1754.0, listOf(shop)), listOf(keep))
        val h = Reserves.brokeInto(shop, held)
        assertNotNull(h)
        assertEquals(427.33, h!!.short, 0.001)
        val small = Tx("t", at("2026-12-02"), 50.0, fromAccount = "bank", kind = "expense")
        assertNull(Reserves.brokeInto(small, Reserves.held(states(10318.67, 1754.0, listOf(small)), listOf(keep))))
    }

    @Test fun movingMoneyBeforeABillSuggestsKeepingIt() {
        val move = Tx("m", at("2026-12-01", 14), 10246.0, fromAccount = "wallet", toAccount = "bank", kind = "transfer")
        val idea = Reserves.idea(move, listOf(emi), accounts, emptyList())
        assertEquals("emi", idea!!.todo.id)
        assertEquals("bank", idea.account)
        assertEquals(10246.0, idea.amount, 0.001)
        assertNull(Reserves.idea(move, listOf(emi), accounts, listOf(keep)))
        val tiny = move.copy(amount = 500.0)
        assertNull(Reserves.idea(tiny, listOf(emi), accounts, emptyList()))
    }

    @Test fun shortfallTheDayBeforeAnAutoDebit() {
        val day = LocalDate.parse("2026-12-05")
        val short = Reserves.shortfalls(day, listOf(emi), states(72.67, 12000.0), emptyList(), payday = true, autoDebit = "loan")
        assertEquals(1, short.size)
        assertEquals(9202.33, short[0].gap, 0.001)
        assertTrue(Reserves.shortfalls(day, listOf(emi), states(10318.67, 1754.0), listOf(keep), payday = true, autoDebit = "loan").isEmpty())
        val manual = emi.copy(id = "m", account = "card")
        assertTrue(Reserves.shortfalls(day, listOf(manual), states(72.67, 0.0), emptyList(), payday = true, autoDebit = "loan").isEmpty())
    }

    @Test fun paydayKeepsBillsAndBudgetAndMovesTheRest() {
        val salary = Tx("sal", at("2026-12-05", 15), 45000.0, toAccount = "bank", kind = "income", category = "Salary")
        val st = states(0.0, 0.0, listOf(salary))
        val bills = listOf(
            Todo("a", "2026-12-05", "Slice EMI", 16825.75, "loan", payFrom = "bank"),
            Todo("b", "2026-12-27", "Card bill", 7047.23, "loan", payFrom = "bank"),
            Todo("c", "2027-01-05", "Next EMI", 14225.80, "loan", payFrom = "bank"),
            Todo("d", "2026-12-12", "Other bank bill", 2500.0, "loan", payFrom = "wallet"),
        )
        val budgets = listOf(Budget("g", "Groceries and fuel", 5000.0), Budget("p", "Shopping", 3000.0), Budget("x", "Bills", 2000.0))
        val plan = Reserves.payday(salary, bills, st, emptyList(), budgets, listOf("wallet"), LocalDate.parse("2026-12-05"), LocalDate.parse("2027-01-05"))!!
        assertEquals(listOf("a", "b"), plan.bills.map { it.id })
        assertEquals(23872.98, plan.billTotal, 0.001)
        assertEquals(10000.0, plan.spending, 0.001)
        assertEquals(11127.02, plan.move, 0.001)
        assertEquals("wallet", plan.saveTo!!.id)
        val made = Reserves.forBills(plan, { "id" }, 1L)
        assertEquals(2, made.size)
        assertEquals("loan", made[0].target)
    }

    @Test fun chargesCountFeesOnly() {
        val txs = listOf(
            Tx("1", at("2026-11-19"), 179.93, fromAccount = "bank", kind = "fee", category = "Fees and charges"),
            Tx("2", at("2026-11-30"), 56.07, fromAccount = "bank", kind = "fee", category = "Fees and charges"),
            Tx("3", at("2026-11-30"), 10.0, fromAccount = "bank", kind = "adjustment"),
            Tx("4", at("2025-11-30"), 99.0, fromAccount = "bank", kind = "fee"),
        )
        val (sum, n) = Reserves.charges(txs, 2026)
        assertEquals(236.0, sum, 0.001)
        assertEquals(2, n)
    }
}
