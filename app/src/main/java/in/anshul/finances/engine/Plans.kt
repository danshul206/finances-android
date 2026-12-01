package `in`.anshul.finances.engine

import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.merchantKey
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Loan
import `in`.anshul.finances.data.Sub
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// ---------------------------------------------------------------- Debt planner

data class Debt(
    val id: String,
    val name: String,
    /** What is owed today, as the account shows it. */
    val owed: Double,
    /** Principal used for interest. Equals [owed] unless the balance includes future interest. */
    val principal: Double,
    val rate: Double,
    /** Payment due in month index m (0 = next month). */
    val payments: (Int) -> Double,
    val hasDetails: Boolean,
)

data class DebtOutcome(val id: String, val months: Int?, val interest: Double)

data class Plan(
    val outcomes: Map<String, DebtOutcome>,
    /** Months until every debt is cleared, null if not within the limit. */
    val months: Int?,
    val interest: Double,
    /** Total owed at the end of each month, starting with today. */
    val curve: List<Double>,
)

object DebtPlanner {
    private const val LIMIT = 240
    /** Leftovers below this are rounding, not debt. */
    private const val EPS = 50.0

    /** "2026-12:16825.75|2027-01:14225.80" -> month to amount */
    fun parseSchedule(s: String): Map<YearMonth, Double> = s.split('|').mapNotNull { part ->
        val (m, a) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        val ym = runCatching { YearMonth.parse(m.trim()) }.getOrNull() ?: return@mapNotNull null
        val amt = a.trim().replace(",", "").toDoubleOrNull() ?: return@mapNotNull null
        ym to amt
    }.toMap()

    fun formatSchedule(m: Map<YearMonth, Double>): String =
        m.toSortedMap().entries.joinToString("|") { "${it.key}:${"%.2f".format(java.util.Locale.ROOT, it.value)}" }

    /** Builds planner debts from loan and card accounts that have something owed. */
    fun debts(states: Collection<AccountState>, loans: List<Loan>, start: YearMonth): List<Debt> =
        states.filter { (it.account.type == "loan" || it.account.type == "card") && !it.account.archived && it.owed > 0.5 }
            .map { s -> debt(s.account, s.owed, loans.firstOrNull { it.id == s.account.id && !it.deleted }, start) }

    fun debt(a: Account, owed: Double, loan: Loan?, start: YearMonth): Debt {
        if (loan == null) {
            // A card without EMI details: assume the bill is paid in full next month.
            return Debt(a.id, a.name, owed, owed, 0.0, { m -> if (m == 0) owed else 0.0 }, hasDetails = false)
        }
        val sched = parseSchedule(loan.schedule).filterKeys { !it.isBefore(start) }
        val last = sched.keys.maxOrNull()
        val pay: (Int) -> Double = { m ->
            val ym = start.plusMonths(m.toLong())
            when {
                sched.containsKey(ym) -> sched.getValue(ym)
                last != null && ym.isAfter(last) -> Double.MAX_VALUE // schedule over: clear what is left
                last != null -> 0.0
                loan.emi > 0 -> loan.emi
                else -> Double.MAX_VALUE
            }
        }
        val principal = if (loan.balanceIs == "repayment") presentValue(owed, loan.rate, pay) else owed
        return Debt(a.id, a.name, owed, principal, loan.rate, pay, hasDetails = true)
    }

    /** Value today of paying [owed] off in the given instalments, at [rate] a year. */
    fun presentValue(owed: Double, rate: Double, pay: (Int) -> Double): Double {
        val i = rate / 1200.0
        var left = owed
        var pv = 0.0
        var m = 0
        while (left > 0.005 && m < LIMIT) {
            val p = min(left, pay(m).let { if (it == Double.MAX_VALUE) left else it })
            pv += p / (1 + i).pow(m + 1)
            left -= p
            m++
        }
        return pv
    }

    /**
     * Month by month: interest is added, the usual payments are made, then [extraMonthly]
     * (plus [lumpSum] in the first month) goes to [target], or to the highest-rate debt when [target] is null.
     */
    /** Planner input for [today]: a loan whose EMI day has passed is treated as paid for this month. */
    fun forToday(states: Collection<AccountState>, loans: List<Loan>, today: LocalDate): List<Debt> {
        val month = YearMonth.from(today)
        return debts(states, loans, month).map { d ->
            val loan = loans.firstOrNull { it.id == d.id }
            val paid = loan != null && today.dayOfMonth > loan.emiDay
            if (!paid) d else d.copy(payments = { m -> if (m == 0) 0.0 else d.payments(m) })
        }
    }

    fun simulate(debts: List<Debt>, extraMonthly: Double = 0.0, lumpSum: Double = 0.0, target: String? = null): Plan {
        val p = debts.associate { it.id to it.principal }.toMutableMap()
        val interest = debts.associate { it.id to 0.0 }.toMutableMap()
        val done = mutableMapOf<String, Int>()
        val curve = mutableListOf(p.values.sum())
        var m = 0
        while (p.values.any { it > EPS } && m < LIMIT) {
            for (d in debts) {
                val bal = p.getValue(d.id)
                if (bal <= EPS) continue
                val int = bal * d.rate / 1200.0
                interest[d.id] = interest.getValue(d.id) + int
                val due = d.payments(m)
                p[d.id] = max(0.0, bal + int - min(bal + int, due))
            }
            var extra = extraMonthly + if (m == 0) lumpSum else 0.0
            val order = debts.filter { p.getValue(it.id) > EPS }
                .sortedWith(compareByDescending<Debt> { it.id == target }.thenByDescending { it.rate }.thenBy { p.getValue(it.id) })
            for (d in order) {
                if (extra <= 0) break
                val take = min(extra, p.getValue(d.id))
                p[d.id] = p.getValue(d.id) - take
                extra -= take
            }
            for (d in debts) if (p.getValue(d.id) <= EPS && d.id !in done) done[d.id] = m + 1
            curve += p.values.sum()
            m++
        }
        val outcomes = debts.associate { d -> d.id to DebtOutcome(d.id, done[d.id], interest.getValue(d.id)) }
        val all = if (p.values.all { it <= EPS }) m else null
        return Plan(outcomes, all, interest.values.sum(), curve)
    }
}

// ---------------------------------------------------------------- Auto-ticking to-dos and subscriptions

object AutoTick {
    /** The open to-do this payment settles: same amount, due within a week, and the same account when the to-do names one. */
    fun todoFor(tx: Tx, todos: List<Todo>): Todo? {
        if (tx.deleted) return null
        val day = Dates.date(tx.datetime)
        return todos.asSequence()
            .filter { !it.done && !it.deleted && it.amount != null }
            .filter { abs(it.amount!! - tx.amount) <= max(1.0, it.amount * 0.005) }
            .filter { it.account.isBlank() || it.account == tx.fromAccount || it.account == tx.toAccount }
            .mapNotNull { t -> runCatching { LocalDate.parse(t.due) }.getOrNull()?.let { t to ChronoUnit.DAYS.between(it, day) } }
            .filter { (_, diff) -> diff in -6..4 }
            .minByOrNull { (_, diff) -> abs(diff) }?.first
    }

    fun subFor(tx: Tx, subs: List<Sub>): Sub? {
        if (tx.kind != "expense" && tx.kind != "fee") return null
        val key = merchantKey(tx.merchant)
        return subs.firstOrNull { s ->
            s.active && !s.deleted && s.match.isNotBlank() && key.contains(merchantKey(s.match)) &&
                abs(s.amount - tx.amount) <= s.amount * 0.15 + 5
        }
    }

    /** Next renewal after [paidOn]. */
    fun nextDue(sub: Sub, paidOn: LocalDate): String {
        var d = runCatching { LocalDate.parse(sub.nextDue) }.getOrDefault(paidOn)
        val step: (LocalDate) -> LocalDate = { if (sub.cycle == "yearly") it.plusYears(1) else it.plusMonths(1) }
        if (d.isAfter(paidOn.plusDays(10))) return sub.nextDue
        while (!d.isAfter(paidOn)) d = step(d)
        return d.toString()
    }
}

// ---------------------------------------------------------------- Subscription suggestions

data class SubGuess(val key: String, val name: String, val amount: Double, val months: Int, val lastPaid: LocalDate, val account: String)

object SubDetector {
    fun detect(txs: List<Tx>, existing: List<Sub>, today: LocalDate = Dates.today()): List<SubGuess> {
        val since = today.minusMonths(6)
        val known = existing.filter { !it.deleted && it.match.isNotBlank() }.map { merchantKey(it.match) }
        return txs.asSequence()
            .filter { !it.deleted && (it.kind == "expense") && it.merchant.isNotBlank() && !Dates.date(it.datetime).isBefore(since) }
            .groupBy { merchantKey(it.merchant) }
            .filter { (k, _) -> k.length >= 3 && known.none { k.contains(it) } }
            .mapNotNull { (k, list) ->
                val months = list.map { YearMonth.from(Dates.date(it.datetime)) }.distinct().size
                val sorted = list.map { it.amount }.sorted()
                val median = sorted[sorted.size / 2]
                val steady = list.all { abs(it.amount - median) <= median * 0.15 }
                val isSubCategory = list.any { it.category == "Subscriptions" }
                if (!steady || months < 2 || (!isSubCategory && months < 3)) return@mapNotNull null
                if (list.size > months + 1) return@mapNotNull null // several a month is shopping, not a subscription
                val last = list.maxBy { it.datetime }
                SubGuess(k, prettyName(last.merchant), median, months, Dates.date(last.datetime), last.fromAccount)
            }
            .sortedByDescending { it.amount }
            .toList()
    }

    fun prettyName(m: String): String {
        val clean = m.substringBefore('@').substringBefore('*').replace(Regex("""[._]+"""), " ").trim()
        return clean.split(' ').filter { it.isNotBlank() }.joinToString(" ") { w ->
            if (w.length <= 3 && w.all { it.isUpperCase() }) w else w.lowercase().replaceFirstChar { it.uppercase() }
        }.ifBlank { m }
    }
}

// ---------------------------------------------------------------- Weekly summary

data class WeekSummary(
    val start: LocalDate,
    val end: LocalDate,
    val spent: Double,
    val previousSpent: Double,
    val byCategory: List<Pair<String, Double>>,
    val income: Double,
    val borrowed: Double,
    val borrowCount: Int,
    val biggest: List<Tx>,
    val payments: Int,
)

object Weekly {
    fun monday(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value - 1).toLong())

    fun summary(txs: List<Tx>, weekStart: LocalDate): WeekSummary {
        val end = weekStart.plusDays(6)
        fun inRange(t: Tx, a: LocalDate, b: LocalDate) = Dates.date(t.datetime).let { !it.isBefore(a) && !it.isAfter(b) }
        val week = txs.filter { !it.deleted && inRange(it, weekStart, end) }
        val prev = txs.filter { !it.deleted && inRange(it, weekStart.minusDays(7), weekStart.minusDays(1)) }
        val spend = week.filter { it.kind in SPEND_KINDS }
        return WeekSummary(
            start = weekStart, end = end,
            spent = spend.sumOf { it.amount },
            previousSpent = prev.filter { it.kind in SPEND_KINDS }.sumOf { it.amount },
            byCategory = spend.groupBy { it.category.ifBlank { "Other" } }.mapValues { e -> e.value.sumOf { it.amount } }
                .entries.sortedByDescending { it.value }.map { it.key to it.value },
            income = week.filter { it.kind == "income" }.sumOf { it.amount },
            borrowed = week.filter { it.kind == "borrow" }.sumOf { it.amount },
            borrowCount = week.count { it.kind == "borrow" },
            biggest = spend.sortedByDescending { it.amount }.take(3),
            payments = spend.size,
        )
    }
}

// ---------------------------------------------------------------- Goals

object Goals {
    /** Amount to put aside each month to reach [target] by [date]. Null when there is no date or it has passed. */
    fun perMonth(target: Double, saved: Double, date: String, today: LocalDate = Dates.today()): Double? {
        val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return null
        val months = ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(d)).toInt()
        if (months <= 0) return null
        return max(0.0, target - saved) / months
    }
}
