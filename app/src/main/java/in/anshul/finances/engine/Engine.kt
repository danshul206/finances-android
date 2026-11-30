package `in`.anshul.finances.engine

import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.now
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Budget
import `in`.anshul.finances.data.Checkpoint
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import `in`.anshul.finances.parse.Categories
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.max

data class AccountState(
    val account: Account,
    /** Signed. Money you have is positive, money you owe is negative. */
    val balance: Double,
    /** When the balance was last confirmed by a message or by you. */
    val checkpointAt: Long?,
    /** Transactions counted on top of that checkpoint. */
    val txSince: Int,
) {
    val owed: Double get() = if (balance < 0) -balance else 0.0
    /** For cards: limit minus what is used. */
    val available: Double? get() = account.creditLimit?.let { it + balance }
}

object Balances {
    fun compute(accounts: List<Account>, txs: List<Tx>, checkpoints: List<Checkpoint>, at: Long = now()): Map<String, AccountState> {
        // Opening balances are dated just before tracking starts, which can still be in the future. They count right away.
        val cpBy = checkpoints.filter { !it.deleted && (it.datetime <= at || it.source == "opening") }.groupBy { it.account }
        // Before tracking starts, the opening balance is the best figure we have. Older history is not counted.
        val openings = checkpoints.filter { !it.deleted && it.source == "opening" }.groupBy { it.account }
        val result = LinkedHashMap<String, AccountState>()
        for (a in accounts) {
            val cp = cpBy[a.id]?.maxByOrNull { it.datetime } ?: openings[a.id]?.minByOrNull { it.datetime }
            val base = cp?.balance ?: 0.0
            val since = cp?.datetime ?: Long.MIN_VALUE
            var bal = base
            var n = 0
            for (t in txs) {
                if (t.deleted || t.datetime <= since || t.datetime > at) continue
                if (t.toAccount == a.id) { bal += t.amount; n++ }
                if (t.fromAccount == a.id) { bal -= t.amount; n++ }
            }
            result[a.id] = AccountState(a, Math.round(bal * 100) / 100.0, cp?.datetime, n)
        }
        return result
    }

    /** Balance the app shows for an account right before a reconcile, for the difference message. */
    fun of(id: String, accounts: List<Account>, txs: List<Tx>, cps: List<Checkpoint>): Double =
        compute(accounts.filter { it.id == id }, txs, cps)[id]?.balance ?: 0.0
}

val SPEND_KINDS = setOf("expense", "fee")

data class MonthSummary(
    val month: YearMonth,
    val spent: Double,
    val byCategory: Map<String, Double>,
    val income: Double,
    val borrowed: Double,
    val borrowCount: Int,
    val refunds: Double,
)

data class SafeToSpend(
    val today: Double,
    val perDay: Double,
    val pool: Double,
    val left: Double,
    val daysLeft: Int,
    val spentToday: Double,
    val hasBudgets: Boolean,
)

object Insights {
    fun inMonth(t: Tx, ym: YearMonth): Boolean = YearMonth.from(Dates.date(t.datetime)) == ym

    fun month(txs: List<Tx>, ym: YearMonth): MonthSummary {
        var spent = 0.0; var income = 0.0; var borrowed = 0.0; var count = 0; var refunds = 0.0
        val cats = HashMap<String, Double>()
        for (t in txs) {
            if (t.deleted || !inMonth(t, ym)) continue
            when (t.kind) {
                in SPEND_KINDS -> {
                    spent += t.amount
                    val c = t.category.ifBlank { "Other" }
                    cats[c] = (cats[c] ?: 0.0) + t.amount
                }
                "income" -> income += t.amount
                "borrow" -> { borrowed += t.amount; count++ }
                "refund", "cashback" -> refunds += t.amount
            }
        }
        return MonthSummary(ym, spent, cats, income, borrowed, count, refunds)
    }

    fun spentIn(txs: List<Tx>, category: String, ym: YearMonth): Double =
        txs.filter { !it.deleted && it.kind in SPEND_KINDS && it.category.ifBlank { "Other" } == category && inMonth(it, ym) }.sumOf { it.amount }

    /**
     * Daily allowance from the flexible budgets (everything except fixed bills and subscriptions).
     * Spending in any flexible category, budgeted or not, comes out of the pool.
     */
    fun safeToSpend(budgets: List<Budget>, txs: List<Tx>, today: LocalDate = Dates.today(), fixed: Set<String> = Categories.FIXED): SafeToSpend {
        val ym = YearMonth.from(today)
        val pool = budgets.filter { !it.deleted && it.category !in fixed }.sumOf { it.monthlyLimit }
        var before = 0.0; var onDay = 0.0
        for (t in txs) {
            if (t.deleted || t.kind !in SPEND_KINDS || t.category in fixed) continue
            val d = Dates.date(t.datetime)
            if (YearMonth.from(d) != ym) continue
            if (d.isBefore(today)) before += t.amount else if (d == today) onDay += t.amount
        }
        val daysLeft = ym.lengthOfMonth() - today.dayOfMonth + 1
        val perDay = max(0.0, pool - before) / daysLeft
        return SafeToSpend(
            today = perDay - onDay, perDay = perDay, pool = pool, left = pool - before - onDay,
            daysLeft = daysLeft, spentToday = onDay, hasBudgets = pool > 0,
        )
    }

    fun upcoming(todos: List<Todo>, days: Long = 7, today: LocalDate = Dates.today()): List<Todo> =
        todos.filter { !it.deleted && !it.done }
            .filter { runCatching { !LocalDate.parse(it.due).isAfter(today.plusDays(days)) }.getOrDefault(false) }
            .sortedBy { it.due }
}
