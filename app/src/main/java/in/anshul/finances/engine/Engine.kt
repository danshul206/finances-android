package `in`.anshul.finances.engine

import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.merchantKey
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Budget
import `in`.anshul.finances.data.Checkpoint
import `in`.anshul.finances.data.Reserve
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import `in`.anshul.finances.parse.Categories
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min

data class AccountState(
    val account: Account,
    /** Signed. Money you have is positive, money you owe is negative. */
    val balance: Double,
    /** When the starting balance applies from. Transactions before it are history only. */
    val openingAt: Long?,
) {
    val owed: Double get() = if (balance < 0) -balance else 0.0
    /** For cards: limit minus what is used. */
    val available: Double? get() = account.creditLimit?.let { it + balance }
}

/**
 * One rule, so the numbers are always explainable:
 * balance = starting balance + money in - money out, for every transaction after the start.
 * Corrections are ordinary transactions of kind "adjustment", visible in history.
 */
object Balances {
    fun opening(accountId: String, checkpoints: List<Checkpoint>): Checkpoint? =
        checkpoints.filter { !it.deleted && it.account == accountId && it.source == "opening" }.minByOrNull { it.datetime }
            ?: checkpoints.filter { !it.deleted && it.account == accountId }.minByOrNull { it.datetime }

    fun compute(accounts: List<Account>, txs: List<Tx>, checkpoints: List<Checkpoint>): Map<String, AccountState> {
        val result = LinkedHashMap<String, AccountState>()
        for (a in accounts) result[a.id] = state(a, txs, checkpoints)
        return result
    }

    fun state(a: Account, txs: List<Tx>, checkpoints: List<Checkpoint>, upTo: Long = Long.MAX_VALUE): AccountState {
        val op = opening(a.id, checkpoints)
        val since = op?.datetime ?: Long.MIN_VALUE
        var bal = op?.balance ?: 0.0
        for (t in txs) {
            if (t.deleted || t.datetime < since || t.datetime > upTo) continue
            if (t.toAccount == a.id) bal += t.amount
            if (t.fromAccount == a.id) bal -= t.amount
        }
        return AccountState(a, Math.round(bal * 100) / 100.0, op?.datetime)
    }

    fun of(id: String, accounts: List<Account>, txs: List<Tx>, cps: List<Checkpoint>): Double =
        accounts.firstOrNull { it.id == id }?.let { state(it, txs, cps).balance } ?: 0.0

    /** Signed effect of a transaction on an account. */
    fun delta(t: Tx, accountId: String): Double =
        (if (t.toAccount == accountId) t.amount else 0.0) - (if (t.fromAccount == accountId) t.amount else 0.0)

    /**
     * Passbook: the account's transactions, newest first, each with the balance right after it.
     * Rows before the starting balance have no running balance.
     */
    fun passbook(state: AccountState, txs: List<Tx>): List<Pair<Tx, Double?>> {
        val id = state.account.id
        val list = txs.filter { !it.deleted && (it.fromAccount == id || it.toAccount == id) }
            .sortedWith(compareByDescending<Tx> { it.datetime }.thenByDescending { it.id })
        var running = state.balance
        val since = state.openingAt ?: Long.MIN_VALUE
        return list.map { t ->
            if (t.datetime >= since) {
                val after = Math.round(running * 100) / 100.0
                running -= delta(t, id)
                t to after
            } else t to null
        }
    }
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
    /** What can be spent today. Never below zero. */
    val today: Double,
    /** "cash" when money in the accounts before payday is the limit, "budget" when the monthly budgets are. */
    val limitedBy: String,
    // Cash side
    /** Free money: bank and cash balances minus what is kept aside. */
    val cash: Double,
    /** Kept aside in those accounts, already left out of [cash]. */
    val reserved: Double,
    val billsBeforePayday: Double,
    val bills: List<Todo>,
    val payday: LocalDate,
    val daysToPayday: Int,
    val cashPerDay: Double,
    // Budget side
    val hasBudgets: Boolean,
    val pool: Double,
    val left: Double,
    val daysLeft: Int,
    val budgetToday: Double,
    val spentToday: Double,
)

data class Place(val key: String, val name: String, val total: Double, val count: Int, val category: String)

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

    /** Average spend per category over the [months] months before [ym] that have any spending. */
    fun usual(txs: List<Tx>, ym: YearMonth, months: Int = 3): Map<String, Double> {
        val prev = (1..months).map { ym.minusMonths(it.toLong()) }.map { month(txs, it) }.filter { it.spent > 0 }
        if (prev.isEmpty()) return emptyMap()
        val keys = prev.flatMap { it.byCategory.keys }.toSet()
        return keys.associateWith { k -> prev.sumOf { it.byCategory[k] ?: 0.0 } / prev.size }
    }

    fun places(txs: List<Tx>, ym: YearMonth?): List<Place> =
        txs.filter { !it.deleted && it.kind in SPEND_KINDS && it.merchant.isNotBlank() && (ym == null || inMonth(it, ym)) }
            .groupBy { merchantKey(it.merchant) }
            .map { (k, l) ->
                val cat = l.groupingBy { it.category.ifBlank { "Other" } }.eachCount().maxByOrNull { it.value }?.key ?: "Other"
                Place(k, l.maxBy { it.datetime }.merchant, l.sumOf { it.amount }, l.size, cat)
            }
            .sortedByDescending { it.total }

    fun spentIn(txs: List<Tx>, category: String, ym: YearMonth): Double =
        txs.filter { !it.deleted && it.kind in SPEND_KINDS && it.category.ifBlank { "Other" } == category && inMonth(it, ym) }.sumOf { it.amount }

    fun nextPayday(today: LocalDate, salaryDay: Int): LocalDate {
        val day = salaryDay.coerceIn(1, 28)
        val thisMonth = today.withDayOfMonth(day)
        return if (today.isBefore(thisMonth)) thisMonth else thisMonth.plusMonths(1)
    }

    /**
     * Two limits, and the lower one wins:
     * cash: money in bank and cash accounts, minus card and loan payments due before payday, spread over the days to payday;
     * budget: the everyday budgets left this month, spread over the days left.
     */
    fun safeToSpend(
        budgets: List<Budget>,
        txs: List<Tx>,
        states: Collection<AccountState>,
        todos: List<Todo>,
        salaryDay: Int = 5,
        today: LocalDate = Dates.today(),
        fixed: Set<String> = Categories.FIXED,
        reserves: List<Reserve> = emptyList(),
    ): SafeToSpend {
        val payTypes = states.filter { it.account.type == "card" || it.account.type == "loan" }.map { it.account.id }.toSet()
        val payday = nextPayday(today, salaryDay)
        val daysToPayday = max(1, ChronoUnit.DAYS.between(today, payday).toInt())
        val held = Reserves.held(states, reserves)
        val reserved = held.sumOf { it.reserved }
        val cash = held.sumOf { it.free }
        val covered = Reserves.open(reserves).map { it.todoId }.filter { it.isNotBlank() }.toSet()
        val bills = todos.filter { t ->
            !t.deleted && !t.done && t.amount != null && t.account in payTypes && t.id !in covered &&
                runCatching { LocalDate.parse(t.due).isBefore(payday) }.getOrDefault(false)
        }.sortedBy { it.due }
        val billTotal = bills.sumOf { it.amount ?: 0.0 }
        val cashPerDay = max(0.0, cash - billTotal) / daysToPayday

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
        val budgetToday = max(0.0, pool - before) / daysLeft - onDay
        val hasBudgets = pool > 0
        val todayValue = if (hasBudgets) min(cashPerDay, budgetToday) else cashPerDay
        return SafeToSpend(
            today = max(0.0, todayValue),
            limitedBy = if (!hasBudgets || cashPerDay <= budgetToday) "cash" else "budget",
            cash = cash, reserved = reserved, billsBeforePayday = billTotal, bills = bills, payday = payday, daysToPayday = daysToPayday, cashPerDay = cashPerDay,
            hasBudgets = hasBudgets, pool = pool, left = pool - before - onDay, daysLeft = daysLeft, budgetToday = budgetToday, spentToday = onDay,
        )
    }

    fun upcoming(todos: List<Todo>, days: Long = 7, today: LocalDate = Dates.today()): List<Todo> =
        todos.filter { !it.deleted && !it.done }
            .filter { runCatching { !LocalDate.parse(it.due).isAfter(today.plusDays(days)) }.getOrDefault(false) }
            .sortedBy { it.due }
}
