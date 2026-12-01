package `in`.anshul.finances.engine

import android.content.Context
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.core.newId
import `in`.anshul.finances.core.now
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.AppDb
import `in`.anshul.finances.data.Capture
import `in`.anshul.finances.data.Checkpoint
import `in`.anshul.finances.data.FinDao
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.data.Rule
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import `in`.anshul.finances.notify.Notifier
import `in`.anshul.finances.parse.Categories
import `in`.anshul.finances.parse.Dir
import `in`.anshul.finances.parse.NotificationParser
import `in`.anshul.finances.parse.ParseResult
import `in`.anshul.finances.parse.ParsedEvent
import `in`.anshul.finances.parse.ParserConfig
import `in`.anshul.finances.parse.SmsParser
import `in`.anshul.finances.work.Work
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.time.YearMonth
import kotlin.math.abs

/**
 * Turns messages and notifications into transactions:
 * drops duplicates, joins the two halves of a transfer, picks a category, and raises the right notification.
 */
object Ingest {
    private val lock = Mutex()
    private const val MIN = 60_000L
    private const val DUP_WINDOW = 15 * MIN
    private const val TRANSFER_WINDOW = 2 * 60 * MIN
    private const val CARD_WINDOW = 3 * 24 * 60 * MIN
    private val PAIR_KINDS = setOf("transfer", "card_payment")

    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    fun regex(p: String?): Regex? = p?.takeIf { it.isNotBlank() }?.let { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }

    suspend fun config(dao: FinDao): ParserConfig {
        val accounts = dao.accounts()
        val s = dao.settings().associate { it.id to it.value }
        val byLast4 = accounts.filter { it.last4.length == 4 }.associate { it.last4 to it.id }
        val borrow = accounts.firstOrNull { it.id == (s["borrow_account"] ?: "slice_loan") }
        val nach = s["nach_account"]?.takeIf { id -> accounts.any { it.id == id } }
            ?: accounts.firstOrNull { it.type == "loan" && it.id != borrow?.id }?.id
        return ParserConfig(
            accountsByLast4 = byLast4,
            borrowAccountId = borrow?.id,
            borrowLast4 = borrow?.last4?.takeIf { it.isNotBlank() },
            nachAccountId = nach,
            selfPattern = regex(s["self_name_pattern"]),
            salaryPattern = regex(s["salary_pattern"]),
        )
    }

    private suspend fun trackingStart(dao: FinDao): Long =
        dao.settings().firstOrNull { it.id == "tracking_start" }?.value?.let { Dates.fromSheet(it) } ?: 0L

    // ---------------------------------------------------------------- SMS

    /** Returns true when the message was new to the app. */
    suspend fun sms(ctx: Context, sender: String, body: String, time: Long, live: Boolean = true): Boolean = lock.withLock {
        val dao = AppDb.get(ctx).dao()
        val accounts = dao.accounts()
        if (accounts.isEmpty()) return false
        if (time < trackingStart(dao)) return false
        // Sender and text only: the live receiver and the inbox report slightly different times for the same message.
        val hash = sha("sms|" + sender.takeLast(6).uppercase() + "|" + SmsParser.normalise(body))
        if (dao.captureCount(hash) > 0) return false
        val cfg = config(dao)
        val base = Capture(hash = hash, time = time, source = "sms", sender = sender.takeLast(9), status = "ignored")
        when (val r = SmsParser.parse(body, time, cfg)) {
            is ParseResult.Ignored -> dao.insertCapture(base.copy(summary = "Not a payment"))
            is ParseResult.Unknown -> dao.insertCapture(base.copy(status = "unknown", summary = r.reason, body = body.take(600)))
            is ParseResult.Events -> {
                val outcomes = r.events.map { apply(ctx, dao, accounts, it, "sms", time, live) }
                val main = outcomes.first()
                dao.insertCapture(
                    base.copy(
                        status = main.status, summary = outcomes.joinToString(" · ") { it.summary },
                        amount = r.events.first().amount, direction = r.events.first().dir.name, txId = main.txId,
                    ),
                )
            }
        }
        Work.syncSoon(ctx)
        true
    }

    private data class Outcome(val status: String, val summary: String, val txId: String = "")

    private fun sameSide(t: Tx, account: String, dir: Dir) = if (dir == Dir.OUT) t.fromAccount == account else t.toAccount == account

    private suspend fun apply(
        ctx: Context, dao: FinDao, accounts: List<Account>, e: ParsedEvent, source: String, msgTime: Long, live: Boolean,
    ): Outcome {
        val acc = e.accountId ?: return Outcome("unknown", "Unknown account")
        val account = accounts.first { it.id == acc }
        val t = Dates.second(e.time)
        val near = dao.txBetween(t - CARD_WINDOW, t + CARD_WINDOW)

        // 1. Same payment seen before (SMS and notification, or a pending and a successful message).
        val dup = near.firstOrNull {
            it.kind != "adjustment" && abs(it.datetime - t) <= DUP_WINDOW && abs(it.amount - e.amount) < 0.005 && sameSide(it, acc, e.dir) &&
                (it.ref.isEmpty() || e.ref.isEmpty() || it.ref == e.ref)
        }
        if (dup != null) {
            if (betterName(dup.merchant, e.counterparty) && dup.kind == "expense") {
                dao.upsertTx(listOf(dup.copy(merchant = e.counterparty, updatedAt = now(), dirty = true)))
            }
            checkpoint(dao, account, e, maxOf(dup.datetime, t))
            return Outcome("duplicate", "Already logged", dup.id)
        }

        // 2. The other half of a transfer or card payment.
        if (e.kind in PAIR_KINDS || e.selfTransfer) {
            val other = near.firstOrNull { o ->
                val window = if (e.kind == "card_payment" || o.kind == "card_payment") CARD_WINDOW else TRANSFER_WINDOW
                val kindOk = o.kind in PAIR_KINDS ||
                    (e.dir == Dir.OUT && e.selfTransfer && o.kind == "income") ||
                    (e.dir == Dir.IN && e.kind == "card_payment" && o.kind == "expense" && o.needsReview)
                val sideOk = if (e.dir == Dir.OUT) {
                    o.toAccount.isNotEmpty() && o.toAccount != acc && (o.fromAccount.isEmpty() || o.guessed) &&
                        (e.counterAccountId == null || e.counterGuessed || o.toAccount == e.counterAccountId)
                } else {
                    o.fromAccount.isNotEmpty() && o.fromAccount != acc && (o.toAccount.isEmpty() || o.guessed) &&
                        (e.counterAccountId == null || e.counterGuessed || o.fromAccount == e.counterAccountId)
                }
                kindOk && sideOk && abs(o.amount - e.amount) < 0.005 && abs(o.datetime - t) <= window
            }
            if (other != null) {
                val from = if (e.dir == Dir.OUT) acc else other.fromAccount
                val to = if (e.dir == Dir.OUT) other.toAccount else acc
                val toType = accounts.firstOrNull { it.id == to }?.type
                val kind = if (toType == "card" || toType == "loan") "card_payment" else "transfer"
                val merged = other.copy(
                    fromAccount = from, toAccount = to, kind = kind, category = "",
                    merchant = transferName(accounts, from, to), guessed = false, needsReview = false,
                    updatedAt = now(), dirty = true,
                )
                dao.upsertTx(listOf(merged))
                checkpoint(dao, account, e, maxOf(other.datetime, t))
                val ticked = autoTick(ctx, dao, merged, notify = live)
                guard(ctx, dao, accounts, merged, ticked, live)
                return Outcome("merged", "Matched as ${merged.merchant}", merged.id)
            }
        }

        // 3. A new transaction.
        var from = if (e.dir == Dir.OUT) acc else e.counterAccountId.orEmpty()
        var to = if (e.dir == Dir.IN) acc else e.counterAccountId.orEmpty()
        // A move to or from your own account that the message does not name: use where the last one went, if you told the app.
        var learnedSide = false
        if ((e.kind in PAIR_KINDS || e.selfTransfer) && e.counterAccountId == null) {
            val s = dao.settings().associate { it.id to it.value }
            val known = { id: String? -> id?.takeIf { x -> x != acc && accounts.any { it.id == x && !it.archived } } }
            if (e.dir == Dir.OUT) known(s["transfer_to_$acc"])?.let { to = it; learnedSide = true }
            else known(s["transfer_from_$acc"])?.let { from = it; learnedSide = true }
        }
        val rules = dao.rules()
        val category = when (e.kind) {
            "expense" -> learned(rules, e.counterparty, "expense") ?: e.category ?: Categories.guess(e.counterparty) ?: "Other"
            "income" -> learned(rules, e.counterparty, "income") ?: e.category ?: "Other income"
            "fee" -> e.category ?: "Fees and charges"
            "refund" -> "Refund"
            "cashback" -> "Cashback"
            else -> ""
        }
        val merchant = when {
            e.kind == "transfer" && (from.isNotEmpty() && to.isNotEmpty()) -> transferName(accounts, from, to)
            e.kind == "borrow" -> "Slice borrow"
            else -> e.counterparty
        }
        val tx = Tx(
            id = newId(), datetime = t, amount = e.amount, fromAccount = from, toAccount = to, kind = e.kind,
            merchant = merchant, category = category, source = source, ref = e.ref,
            updatedAt = now(), dirty = true,
            needsReview = e.needsReview || (e.kind == "expense" && category == "Other"),
            // A side taken from the last answer stays replaceable by a later message from the other bank.
            guessed = e.counterGuessed || learnedSide || (e.kind in PAIR_KINDS && (from.isEmpty() || to.isEmpty())),
        )
        dao.upsertTx(listOf(tx))
        checkpoint(dao, account, e, t)
        val ticked = autoTick(ctx, dao, tx, notify = false)
        if (live) afterInsert(ctx, dao, accounts, tx, ticked.map { it.title })
        guard(ctx, dao, accounts, tx, ticked, live)
        if (live && tx.kind in PAIR_KINDS && (tx.fromAccount.isBlank() || tx.toAccount.isBlank())) {
            val known = if (tx.fromAccount.isBlank()) tx.toAccount else tx.fromAccount
            val choices = accounts.filter { !it.archived && it.id != known && (it.type == "bank" || it.type == "cash") }
            Notifier.askSide(ctx, tx, accounts, choices, missingTo = tx.toAccount.isBlank())
        }
        return Outcome("logged", "${kindLabel(tx.kind)} ${Money.format(tx.amount)}", tx.id)
    }

    private fun betterName(old: String, new: String): Boolean =
        new.isNotBlank() && (old.isBlank() || old.contains('@') || old.all { it.isDigit() }) && !new.contains('@')

    fun transferName(accounts: List<Account>, from: String, to: String): String {
        val f = accounts.firstOrNull { it.id == from }?.name ?: "?"
        val t = accounts.firstOrNull { it.id == to }?.name ?: "?"
        return "$f to $t"
    }

    fun kindLabel(kind: String) = when (kind) {
        "expense" -> "Spent"; "income" -> "Received"; "transfer" -> "Moved"; "card_payment" -> "Paid bill"
        "emi" -> "EMI"; "borrow" -> "Borrowed"; "fee" -> "Fee"; "refund" -> "Refund"; "cashback" -> "Cashback"; "adjustment" -> "Correction"
        else -> kind.replaceFirstChar { it.uppercase() }
    }

    fun ruleKey(merchant: String) = `in`.anshul.finances.core.merchantKey(merchant)

    fun learned(rules: List<Rule>, merchant: String, kind: String): String? {
        val m = ruleKey(merchant)
        if (m.isBlank()) return null
        return rules.filter { !it.deleted && it.kind == kind && it.match.isNotBlank() && m.contains(ruleKey(it.match)) }
            .maxByOrNull { it.match.length }?.category
    }

    /**
     * Bank messages often carry the balance after the payment. When it differs from what the app has,
     * a visible correction is added so the app matches the bank again. Cards with EMIs are skipped,
     * because their available limit also counts blocked EMI amounts.
     */
    private suspend fun checkpoint(dao: FinDao, account: Account, e: ParsedEvent, txTime: Long) {
        val fig = e.balanceFigure ?: return
        val bank: Double = when (account.type) {
            "bank", "cash" -> fig
            "card" -> {
                val limit = account.creditLimit ?: return
                if (dao.loans().any { it.id == account.id && !it.deleted }) return
                -(limit - fig)
            }
            else -> return
        }
        val at = txTime + 1_000
        val cps = dao.checkpoints()
        if (Balances.opening(account.id, cps) == null) {
            dao.upsertCheckpoints(
                listOf(Checkpoint(newId(), account.id, at, Math.round(bank * 100) / 100.0, "opening", "First balance seen in a bank message", now(), dirty = true)),
            )
            return
        }
        // Old messages (read back from the inbox) are history: the statement or later messages already cover them.
        if (now() - txTime > 2 * 24 * 60 * MIN) return
        val app = Balances.state(account, dao.txs(), cps, upTo = txTime).balance
        val diff = Math.round((bank - app) * 100) / 100.0
        if (kotlin.math.abs(diff) < 1.0) return
        dao.upsertTx(
            listOf(
                Tx(
                    id = newId(), datetime = at, amount = kotlin.math.abs(diff),
                    fromAccount = if (diff < 0) account.id else "", toAccount = if (diff > 0) account.id else "",
                    kind = "adjustment", merchant = "Matched to bank balance",
                    note = "Bank message said ${Money.format(bank, paise = true)}, app had ${Money.format(app, paise = true)}",
                    source = "sms", updatedAt = now(), dirty = true,
                ),
            ),
        )
    }

    /**
     * Ticks the to-do this payment settles and moves a matching subscription to its next date.
     * Returns what was ticked, for the notification and for ending money kept aside for it.
     */
    suspend fun autoTick(ctx: Context, dao: FinDao, tx: Tx, notify: Boolean): List<Todo> {
        val done = mutableListOf<Todo>()
        val stamp = now()
        AutoTick.todoFor(tx, dao.todos())?.let { t ->
            tick(dao, listOf(t), stamp)
            done += t
        }
        AutoTick.subFor(tx, dao.subs())?.let { s ->
            dao.upsertSubs(listOf(s.copy(nextDue = AutoTick.nextDue(s, Dates.date(tx.datetime)), updatedAt = stamp, dirty = true)))
        }
        if (notify && done.isNotEmpty()) Notifier.ticked(ctx, done.map { it.title })
        return done
    }

    /** Marks to-dos done and adds next month's copy of the monthly ones. */
    private suspend fun tick(dao: FinDao, todos: List<Todo>, stamp: Long) {
        val all = dao.todos()
        val rows = mutableListOf<Todo>()
        for (t in todos) {
            rows += t.copy(done = true, updatedAt = stamp, dirty = true)
            if (t.repeat == "monthly") {
                val next = runCatching { java.time.LocalDate.parse(t.due).plusMonths(1).toString() }.getOrNull()
                if (next != null && all.none { it.title == t.title && it.due == next } && rows.none { it.title == t.title && it.due == next }) {
                    rows += t.copy(id = newId(), due = next, done = false, updatedAt = stamp, dirty = true)
                }
            }
        }
        if (rows.isNotEmpty()) dao.upsertTodos(rows)
    }

    /**
     * Keeps money set aside honest after a payment:
     * ends what the payment settled (and ticks its to-do even when the amount differed),
     * warns when everyday spending ate into it, offers to keep moved money aside for a bill,
     * and on salary day suggests how to split it.
     */
    suspend fun guard(ctx: Context, dao: FinDao, accounts: List<Account>, tx: Tx, ticked: List<Todo>, live: Boolean) {
        val stamp = now()
        val settled = Reserves.settledBy(tx, dao.reserves(), ticked.map { it.id }.toSet())
        if (settled.isNotEmpty()) {
            dao.upsertReserves(settled.map { it.copy(done = true, updatedAt = stamp, dirty = true) })
            val tickedIds = ticked.map { it.id }.toSet()
            val open = dao.todos().filter { t -> !t.done && t.id !in tickedIds && settled.any { it.todoId == t.id } }
            if (open.isNotEmpty()) tick(dao, open, stamp)
            if (live) Notifier.released(ctx, settled, accounts)
        }
        if (!live) return
        val rs = dao.reserves()
        val txs = dao.txs()
        val states = Balances.compute(accounts.filter { !it.archived }, txs, dao.checkpoints()).values
        val held = Reserves.held(states, rs)
        Reserves.brokeInto(tx, held)?.let { h -> Notifier.overspent(ctx, tx, h, Reserves.bestToUse(held, h.account.id)) }
        Reserves.idea(tx, dao.todos(), accounts, rs)?.let { Notifier.reserveIdea(ctx, tx, it, accounts) }
        if (tx.kind == "income" && tx.category == "Salary") paydayPlan(dao, tx)?.let { Notifier.payday(ctx, tx, it) }
    }

    /** The salary split for a salary payment, worked out now. */
    suspend fun paydayPlan(dao: FinDao, salary: Tx): PaydayPlan? {
        val accounts = dao.accounts()
        val s = dao.settings().associate { it.id to it.value }
        val salaryDay = s["salary_day"]?.toIntOrNull() ?: 5
        val today = Dates.date(salary.datetime)
        val next = Insights.nextPayday(today.plusDays(1), salaryDay)
        val states = Balances.compute(accounts.filter { !it.archived }, dao.txs(), dao.checkpoints()).values
        val save = s["save_accounts"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return Reserves.payday(salary, dao.todos(), states, dao.reserves(), dao.budgets(), save, today, next)
    }

    private suspend fun afterInsert(ctx: Context, dao: FinDao, accounts: List<Account>, tx: Tx, ticked: List<String> = emptyList()) {
        val prefs = Prefs(ctx)
        val all = dao.txs()
        val ym = YearMonth.from(Dates.date(tx.datetime))
        if (tx.kind == "borrow") {
            val m = Insights.month(all, ym)
            val live = accounts.filter { !it.archived }
            val cps = dao.checkpoints()
            val (before, after) = runCatching {
                Reserves.borrowCost(Balances.compute(live, all.filter { it.id != tx.id }, cps).values, Balances.compute(live, all, cps).values, dao.loans(), Dates.today())
            }.getOrDefault(null to null)
            Notifier.borrowNudge(ctx, tx, m.borrowCount, m.borrowed, before, after)
            if (ticked.isNotEmpty()) Notifier.ticked(ctx, ticked)
            return
        }
        if (prefs.notifyLogged) Notifier.logged(ctx, tx, accounts, ticked)
        else if (ticked.isNotEmpty()) Notifier.ticked(ctx, ticked)
        if (tx.kind in SPEND_KINDS) {
            val budget = dao.budgets().firstOrNull { it.category == tx.category } ?: return
            val after = Insights.spentIn(all, tx.category, ym)
            val before = after - tx.amount
            for (level in listOf(1.0, 0.8)) {
                val line = budget.monthlyLimit * level
                if (before < line && after >= line) {
                    Notifier.budget(ctx, tx.category, after, budget.monthlyLimit)
                    break
                }
            }
        }
    }

    // ---------------------------------------------------------------- Notifications from payment apps

    suspend fun notification(ctx: Context, pkg: String, title: String, text: String, time: Long) = lock.withLock {
        val dao = AppDb.get(ctx).dao()
        if (dao.accounts().isEmpty() || time < trackingStart(dao)) return@withLock
        val ev = NotificationParser.parse(title, text) ?: return@withLock
        val app = NotificationParser.PACKAGES[pkg] ?: pkg
        val hash = sha("n|$pkg|" + SmsParser.normalise("$title $text") + "|" + time / (10 * MIN))
        if (dao.captureCount(hash) > 0) return@withLock
        val match = findMatch(dao, ev.dir, ev.amount, time)
        val base = Capture(
            hash = hash, time = time, source = "notification", sender = app, status = "pending",
            amount = ev.amount, direction = ev.dir.name, counterparty = ev.counterparty,
            accountHint = ev.accountHint + " pkg:" + pkg,
            summary = (if (ev.dir == Dir.OUT) "Paid " else "Received ") + Money.format(ev.amount) +
                (if (ev.counterparty.isNotBlank()) (if (ev.dir == Dir.OUT) " to " else " from ") + ev.counterparty else ""),
        )
        if (match != null) {
            if (betterName(match.merchant, ev.counterparty) && match.kind == "expense") {
                dao.upsertTx(listOf(match.copy(merchant = ev.counterparty, updatedAt = now(), dirty = true)))
            }
            dao.insertCapture(base.copy(status = "duplicate", txId = match.id))
            return@withLock
        }
        dao.insertCapture(base)
        Work.resolveLater(ctx)
    }

    private suspend fun findMatch(dao: FinDao, dir: Dir, amount: Double, time: Long): Tx? {
        val t = Dates.second(time)
        return dao.txBetween(t - 20 * MIN, t + 20 * MIN).firstOrNull {
            abs(it.amount - amount) < 0.005 && if (dir == Dir.OUT) it.fromAccount.isNotEmpty() else it.toAccount.isNotEmpty()
        }
    }

    /** Called a few minutes after a notification. If no SMS matched it by then, log it from the notification. */
    suspend fun resolvePending(ctx: Context): Int = lock.withLock {
        val dao = AppDb.get(ctx).dao()
        val accounts = dao.accounts()
        var waiting = 0
        for (c in dao.pendingCaptures()) {
            if (now() - c.time < 10 * MIN) { waiting++; continue }
            val dir = if (c.direction == "IN") Dir.IN else Dir.OUT
            val match = findMatch(dao, dir, c.amount ?: 0.0, c.time)
            if (match != null) {
                dao.updateCapture(c.copy(status = "duplicate", txId = match.id))
                continue
            }
            val acc = accountFromHint(accounts, c.accountHint, dir)
            if (acc == null) {
                dao.updateCapture(c.copy(status = "unknown", summary = c.summary + ". Could not tell which account"))
                continue
            }
            val cfg = config(dao)
            val self = cfg.selfPattern?.containsMatchIn(c.counterparty) == true
            val e = ParsedEvent(
                accountId = acc, last4 = null, dir = dir, amount = c.amount ?: 0.0,
                kind = when { self -> "transfer"; dir == Dir.OUT -> "expense"; else -> "income" },
                counterparty = c.counterparty, category = null, time = c.time, selfTransfer = self, needsReview = true,
                rule = "notification",
            )
            val out = apply(ctx, dao, accounts, e, "notification", c.time, live = true)
            dao.updateCapture(c.copy(status = out.status, txId = out.txId, summary = c.summary + ". " + out.summary))
        }
        if (waiting > 0) Work.resolveLater(ctx)
        Work.syncSoon(ctx)
        waiting
    }

    private fun accountFromHint(accounts: List<Account>, hint: String, dir: Dir): String? {
        val h = hint.lowercase()
        accounts.firstOrNull { it.last4.length == 4 && h.contains(it.last4) }?.let { return it.id }
        val byWord = listOf(
            "slice" to "slice", "sbi" to "sbi", "state bank" to "sbi", "hdfc" to "hdfc", "tata neu" to "hdfc",
            "roar" to "roar", "unity" to "roar", "axis" to "axis",
        )
        for ((word, id) in byWord) if (h.contains(word) && accounts.any { it.id == id }) return id
        val pkg = h.substringAfter("pkg:", "")
        val banks = accounts.filter { it.type == "bank" && !it.archived }
        return when {
            // Slice pays from Slice Savings by default.
            pkg.startsWith("indwin") && dir == Dir.OUT -> banks.firstOrNull { it.id == "slice" }?.id
            // Money received by UPI usually lands in the main bank account, which sends no SMS for it.
            dir == Dir.IN -> banks.firstOrNull()?.id
            else -> null
        }
    }
}
