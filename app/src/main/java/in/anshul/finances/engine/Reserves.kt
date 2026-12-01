package `in`.anshul.finances.engine

import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Budget
import `in`.anshul.finances.data.Loan
import `in`.anshul.finances.data.Reserve
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max

/** One account you spend from, with the money kept aside in it. */
data class Held(val state: AccountState, val items: List<Reserve>) {
    val account: Account get() = state.account
    val balance: Double get() = state.balance
    val reserved: Double get() = items.sumOf { it.amount }
    /** What can be used without touching money kept aside. Negative when the account is short. */
    val free: Double get() = balance - reserved
    val short: Double get() = max(0.0, reserved - balance)
}

/** A payment that is due while the account it comes from does not have enough. */
data class Shortfall(
    val title: String,
    val account: Account,
    val need: Double,
    val have: Double,
    val due: LocalDate,
    val todo: Todo?,
) {
    val gap: Double get() = need - have
}

/** A suggestion to keep money aside for a bill, after it was moved into an account. */
data class ReserveIdea(val account: String, val amount: Double, val todo: Todo)

/** What to do with salary: keep enough for the bills and everyday spending, move the rest to savings. */
data class PaydayPlan(
    val account: Account,
    val bills: List<Todo>,
    val billTotal: Double,
    val spending: Double,
    val free: Double,
    val keep: Double,
    /** Positive: move this much to [saveTo]. Negative: the account is short by this much. */
    val move: Double,
    val saveTo: Account?,
    val nextPayday: LocalDate,
)

object Reserves {
    fun open(rs: List<Reserve>): List<Reserve> = rs.filter { !it.done && !it.deleted && it.amount > 0.004 }

    fun spendable(a: Account): Boolean = (a.type == "bank" || a.type == "cash") && !a.archived

    fun dueDate(r: Reserve): LocalDate? = runCatching { LocalDate.parse(r.due) }.getOrNull()

    /** Accounts you spend from, each with what is kept aside in it. */
    fun held(states: Collection<AccountState>, rs: List<Reserve>): List<Held> {
        val byAccount = open(rs).groupBy { it.account }
        return states.filter { spendable(it.account) }
            .map { s -> Held(s, byAccount[s.account.id].orEmpty().sortedWith(compareBy({ it.due.ifBlank { "9999" } }, { it.purpose }))) }
    }

    fun freeTotal(held: List<Held>): Double = held.sumOf { it.free }

    /** The account with the most free money, other than [except]. Where to pay from instead. */
    fun bestToUse(held: List<Held>, except: String? = null): Held? =
        held.filter { it.account.id != except && it.free >= 1 }.maxByOrNull { it.free }

    /**
     * Reserves this payment ends: its to-do was just ticked, or money went to the account it was kept for
     * (an EMI to the loan, a bill to the card) around the date it was needed.
     */
    fun settledBy(tx: Tx, rs: List<Reserve>, tickedTodoIds: Set<String>): List<Reserve> {
        if (tx.deleted) return emptyList()
        val day = Dates.date(tx.datetime)
        return open(rs).filter { r ->
            (r.todoId.isNotBlank() && r.todoId in tickedTodoIds) ||
                (r.target.isNotBlank() && tx.toAccount == r.target && tx.kind != "borrow" &&
                    (dueDate(r)?.let { abs(ChronoUnit.DAYS.between(it, day)) <= 15 } ?: true))
        }
    }

    /** The account this payment left, when it now has less than what is kept aside in it. */
    fun brokeInto(tx: Tx, held: List<Held>): Held? {
        if (tx.fromAccount.isBlank() || tx.kind == "adjustment") return null
        val h = held.firstOrNull { it.account.id == tx.fromAccount } ?: return null
        return h.takeIf { it.items.isNotEmpty() && it.short >= 1 }
    }

    /**
     * After money is moved into an account you spend from, finds the bill it is most likely for:
     * an open to-do due within ten days, for a loan or card (or paid from this account), with an amount close to what was moved.
     */
    fun idea(tx: Tx, todos: List<Todo>, accounts: List<Account>, rs: List<Reserve>): ReserveIdea? {
        if (tx.kind != "transfer" || tx.toAccount.isBlank() || tx.fromAccount.isBlank()) return null
        val acc = accounts.firstOrNull { it.id == tx.toAccount } ?: return null
        if (!spendable(acc)) return null
        val byId = accounts.associateBy { it.id }
        val covered = open(rs).map { it.todoId }.filter { it.isNotBlank() }.toSet()
        val day = Dates.date(tx.datetime)
        val bill = todos.asSequence()
            .filter { !it.done && !it.deleted && it.amount != null && it.id !in covered }
            .filter { t ->
                val type = byId[t.account]?.type
                type == "loan" || type == "card" || (t.payFrom == acc.id && type != "bank" && type != "cash")
            }
            .filter { t -> t.payFrom.isBlank() || t.payFrom == acc.id }
            .filter { t ->
                val d = runCatching { LocalDate.parse(t.due) }.getOrNull() ?: return@filter false
                !d.isBefore(day) && !d.isAfter(day.plusDays(10))
            }
            .filter { t -> t.amount!! <= tx.amount * 1.02 + 1 && t.amount >= tx.amount * 0.75 }
            .minByOrNull { abs(it.amount!! - tx.amount) } ?: return null
        return ReserveIdea(acc.id, tx.amount, bill)
    }

    /**
     * Payments due on [day] whose account does not have enough, after what is kept aside for other things.
     * On payday only automatic debits are checked (the [autoDebit] loan), since other bills wait for the salary.
     */
    fun shortfalls(
        day: LocalDate,
        todos: List<Todo>,
        states: Collection<AccountState>,
        rs: List<Reserve>,
        payday: Boolean = false,
        autoDebit: String? = null,
    ): List<Shortfall> {
        val byId = states.associateBy { it.account.id }
        val open = open(rs)
        val out = ArrayList<Shortfall>()
        val due = todos.filter { !it.done && !it.deleted && it.amount != null && it.due == day.toString() }
        for (t in due) {
            if (payday && t.account != autoDebit) continue
            val r = open.firstOrNull { it.todoId == t.id }
            val accId = r?.account ?: t.payFrom.ifBlank { null } ?: continue
            val st = byId[accId] ?: continue
            if (!spendable(st.account)) continue
            val need = r?.amount ?: t.amount!!
            val others = open.filter { it.account == accId && it.id != r?.id }.sumOf { it.amount }
            val have = st.balance - others
            if (need - have >= 1) out += Shortfall(t.title, st.account, need, have, day, t)
        }
        // Money kept aside without a to-do, needed that day.
        for (r in open.filter { it.todoId.isBlank() && it.due == day.toString() }) {
            val st = byId[r.account] ?: continue
            val others = open.filter { it.account == r.account && it.id != r.id }.sumOf { it.amount }
            val have = st.balance - others
            if (r.amount - have >= 1) out += Shortfall(r.purpose.ifBlank { "Money kept aside" }, st.account, r.amount, have, day, null)
        }
        return out
    }

    /**
     * Salary arrived in [salary]'s account. Bills paid from that account before the next payday are kept there with
     * the month's budgets (everyday spending and fixed bills alike, to be on the safe side), and the rest can go to savings.
     */
    fun payday(
        salary: Tx,
        todos: List<Todo>,
        states: Collection<AccountState>,
        rs: List<Reserve>,
        budgets: List<Budget>,
        saveAccounts: List<String>,
        today: LocalDate,
        nextPayday: LocalDate,
    ): PaydayPlan? {
        val held = held(states, rs)
        val h = held.firstOrNull { it.account.id == salary.toAccount } ?: return null
        val byId = states.associate { it.account.id to it.account }
        val covered = open(rs).map { it.todoId }.filter { it.isNotBlank() }.toSet()
        val bills = todos.filter { t ->
            !t.done && !t.deleted && t.amount != null && t.id !in covered && t.payFrom == h.account.id &&
                byId[t.account]?.let { spendable(it) } != true &&
                runCatching { LocalDate.parse(t.due) }.getOrNull()?.let { !it.isBefore(today) && it.isBefore(nextPayday) } == true
        }.sortedBy { it.due }
        val billTotal = bills.sumOf { it.amount ?: 0.0 }
        val spending = budgets.filter { !it.deleted }.sumOf { it.monthlyLimit }
        val keep = billTotal + spending
        val saveTo = saveAccounts.mapNotNull { id -> byId[id] }.firstOrNull { spendable(it) && it.id != h.account.id }
        return PaydayPlan(h.account, bills, billTotal, spending, h.free, keep, h.free - keep, saveTo, nextPayday)
    }

    /** New reserves for a payday plan's bills. */
    fun forBills(plan: PaydayPlan, newId: () -> String, stamp: Long): List<Reserve> = plan.bills.map { t ->
        Reserve(
            id = newId(), account = plan.account.id, amount = t.amount ?: 0.0, purpose = t.title, target = t.account,
            todoId = t.id, due = t.due, updatedAt = stamp, dirty = true,
        )
    }

    /** Fees, late charges and bounce charges in [year]. */
    fun charges(txs: List<Tx>, year: Int): Pair<Double, Int> {
        val list = txs.filter {
            !it.deleted && it.kind != "adjustment" && (it.kind == "fee" || it.category == "Fees and charges") &&
                Dates.date(it.datetime).year == year
        }
        return list.sumOf { it.amount } to list.size
    }

    /** Months until debt-free with and without a new borrow, using the same plan as the Debts screen. */
    fun borrowCost(statesBefore: Collection<AccountState>, statesAfter: Collection<AccountState>, loans: List<Loan>, today: LocalDate): Pair<Int?, Int?> {
        val before = DebtPlanner.simulate(DebtPlanner.forToday(statesBefore, loans, today)).months
        val after = DebtPlanner.simulate(DebtPlanner.forToday(statesAfter, loans, today)).months
        return before to after
    }

    fun monthLabel(months: Int?, today: LocalDate): String =
        months?.let { Dates.month(YearMonth.from(today).plusMonths((it - 1).toLong())) } ?: "not within 20 years"
}
