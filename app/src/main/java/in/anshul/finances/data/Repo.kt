package `in`.anshul.finances.data

import android.content.Context
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.core.newId
import `in`.anshul.finances.core.now
import `in`.anshul.finances.engine.Balances
import `in`.anshul.finances.engine.Ingest
import `in`.anshul.finances.work.Work
import java.time.LocalDate

/** Writes made from the screens. Each one marks the row as changed and asks for a sync. */
class Repo(private val ctx: Context) {
    val dao: FinDao = AppDb.get(ctx).dao()

    /** Saves a transaction. If [learn] is set, the category is remembered for this merchant and applied to similar unreviewed rows. */
    suspend fun saveTx(tx: Tx, learn: Boolean): Int {
        val stamp = now()
        val isNew = dao.tx(tx.id) == null
        val saved = tx.copy(updatedAt = stamp, dirty = true, needsReview = false, guessed = false)
        dao.upsertTx(listOf(saved))
        if (isNew) {
            val ticked = Ingest.autoTick(ctx, dao, saved, notify = true)
            Ingest.guard(ctx, dao, dao.accounts(), saved, ticked, live = true)
        }
        var others = 0
        val key = Ingest.ruleKey(tx.merchant)
        val ruleKind = if (tx.kind == "income") "income" else "expense"
        if (learn && key.length >= 3 && tx.category.isNotBlank() && (tx.kind == "expense" || tx.kind == "income" || tx.kind == "fee")) {
            val existing = dao.rules().firstOrNull { Ingest.ruleKey(it.match) == key && it.kind == ruleKind }
            dao.upsertRules(
                listOf(
                    (existing ?: Rule(id = newId(), match = key, category = tx.category, kind = ruleKind))
                        .copy(category = tx.category, updatedAt = stamp, dirty = true),
                ),
            )
            val similar = dao.txs().filter {
                it.id != tx.id && it.kind == tx.kind && Ingest.ruleKey(it.merchant) == key &&
                    (it.needsReview || it.category == "Other" || it.category.isBlank()) && it.category != tx.category
            }
            if (similar.isNotEmpty()) {
                dao.upsertTx(similar.map { it.copy(category = tx.category, needsReview = false, updatedAt = stamp, dirty = true) })
                others = similar.size
            }
        }
        Work.syncSoon(ctx)
        return others
    }

    suspend fun deleteTx(tx: Tx) {
        dao.upsertTx(listOf(tx.copy(deleted = true, dirty = true, updatedAt = now())))
        Work.syncSoon(ctx)
    }

    /**
     * Records the real balance by adding a visible correction for the difference.
     * Returns the difference (real minus what the app showed).
     */
    suspend fun reconcile(account: Account, real: Double): Double {
        val shown = Balances.of(account.id, dao.accounts(), dao.txs(), dao.checkpoints())
        val diff = Math.round((real - shown) * 100) / 100.0
        if (kotlin.math.abs(diff) < 0.01) return 0.0
        dao.upsertTx(
            listOf(
                Tx(
                    id = newId(), datetime = Dates.second(now()), amount = kotlin.math.abs(diff),
                    fromAccount = if (diff < 0) account.id else "", toAccount = if (diff > 0) account.id else "",
                    kind = "adjustment", merchant = "Balance corrected",
                    note = "App showed ${Money.format(shown, paise = true)}, you entered ${Money.format(real, paise = true)}",
                    source = "manual", updatedAt = now(), dirty = true,
                ),
            ),
        )
        Work.syncSoon(ctx)
        return diff
    }

    /** Sets the category for every payment to a place and remembers it for new ones. */
    suspend fun setPlaceCategory(key: String, category: String): Int {
        val stamp = now()
        val k = `in`.anshul.finances.core.merchantKey(key)
        val existing = dao.rules().firstOrNull { `in`.anshul.finances.core.merchantKey(it.match) == k && it.kind == "expense" }
        dao.upsertRules(listOf((existing ?: Rule(newId(), k, category, "expense")).copy(category = category, updatedAt = stamp, dirty = true)))
        val rows = dao.txs().filter { (it.kind == "expense" || it.kind == "fee") && `in`.anshul.finances.core.merchantKey(it.merchant) == k }
        dao.upsertTx(rows.map { it.copy(category = category, needsReview = false, updatedAt = stamp, dirty = true) })
        Work.syncSoon(ctx)
        return rows.size
    }

    data class ImportResult(
        val rows: Int, val added: Int, val matched: Int, val from: LocalDate?, val to: LocalDate?,
        val closing: Double?, val correction: Double,
    )

    private fun pairs(s: String?): Map<String, String> = s.orEmpty().split('|').mapNotNull { p ->
        val i = p.lastIndexOf(':'); if (i <= 0) null else p.substring(0, i).trim() to p.substring(i + 1).trim()
    }.toMap()

    /**
     * Adds a bank statement to an account. Payments already in the app are matched, not doubled.
     * The statement's closing balance is then checked, and any gap is shown as a correction.
     */
    suspend fun importStatement(accountId: String, st: `in`.anshul.finances.statement.Statement): ImportResult {
        val accounts = dao.accounts()
        val account = accounts.first { it.id == accountId }
        val set = dao.settings().associate { it.id to it.value }
        val cfg = `in`.anshul.finances.statement.ClassifyConfig(
            selfIds = set["self_upi"].orEmpty().split('|').map { it.trim() }.filter { it.isNotEmpty() },
            selfName = Ingest.regex(set["self_name_pattern"]),
            salary = Ingest.regex(set["salary_pattern"]),
            bankCodes = pairs(set["bank_codes"]).mapKeys { it.key.uppercase() },
            payees = pairs(set["payees"]),
            accountTypes = accounts.associate { it.id to it.type },
        )
        val rules = dao.rules()
        val existing = dao.txs()
        val used = HashSet<String>()
        val updates = ArrayList<Tx>()
        val added = ArrayList<Tx>()
        val perDay = HashMap<LocalDate, Int>()
        var matched = 0
        val stamp = now()
        fun days(ms: Long, d: LocalDate) = kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(Dates.date(ms), d))
        for (r in st.rows) {
            val ref = `in`.anshul.finances.statement.Classifier.ref(r.details)
            val same = existing.firstOrNull {
                it.id !in used && it.kind != "adjustment" && kotlin.math.abs(it.amount - r.amount) < 0.005 &&
                    (if (r.isDebit) it.fromAccount == accountId else it.toAccount == accountId) && days(it.datetime, r.date) <= 1
            }
            if (same != null) {
                used += same.id; matched++
                if (same.ref.isBlank() && ref.isNotBlank()) updates += same.copy(ref = ref, updatedAt = stamp, dirty = true)
                continue
            }
            val c = `in`.anshul.finances.statement.Classifier.classify(r.details, r.isDebit, cfg)
            if (c.counter.isNotEmpty()) {
                val half = existing.firstOrNull {
                    it.id !in used && kotlin.math.abs(it.amount - r.amount) < 0.005 && days(it.datetime, r.date) <= 3 &&
                        if (r.isDebit) it.toAccount == c.counter && (it.fromAccount.isEmpty() || it.guessed)
                        else it.fromAccount == c.counter && (it.toAccount.isEmpty() || it.guessed)
                }
                if (half != null) {
                    used += half.id; matched++
                    updates += half.copy(
                        fromAccount = if (r.isDebit) accountId else half.fromAccount, toAccount = if (r.isDebit) half.toAccount else accountId,
                        guessed = false, needsReview = false, ref = half.ref.ifBlank { ref }, updatedAt = stamp, dirty = true,
                    )
                    continue
                }
            }
            val n = perDay.getOrDefault(r.date, 0); perDay[r.date] = n + 1
            val from = if (r.isDebit) accountId else c.counter
            val to = if (r.isDebit) c.counter else accountId
            val category = when (c.kind) {
                "expense", "fee" -> Ingest.learned(rules, c.merchant, "expense") ?: c.category.ifBlank { `in`.anshul.finances.parse.Categories.guess(c.merchant) ?: "Other" }
                "income" -> Ingest.learned(rules, c.merchant, "income") ?: c.category.ifBlank { "Other income" }
                "refund", "cashback" -> c.category
                else -> ""
            }
            val merchant = if (c.kind == "transfer" && from.isNotEmpty() && to.isNotEmpty()) Ingest.transferName(accounts, from, to) else c.merchant
            added += Tx(
                id = newId(), datetime = Dates.ms(r.date.atTime(9, 0).plusMinutes(n.toLong())), amount = r.amount,
                fromAccount = from, toAccount = to, kind = c.kind, merchant = merchant, category = category,
                source = "statement", ref = ref, updatedAt = stamp, dirty = true,
                needsReview = c.kind == "expense" && category == "Other", guessed = c.counter.isEmpty() && c.kind == "card_payment",
            )
        }
        dao.upsertTx(updates + added)

        val start = st.from
        val opening = st.opening
        if (start != null && opening != null) {
            val op = Balances.opening(accountId, dao.checkpoints())
            val startMs = Dates.startOfDay(start)
            if (op == null || op.datetime > startMs) {
                dao.upsertCheckpoints(
                    listOf(
                        (op ?: Checkpoint(newId(), accountId, startMs, opening, "opening"))
                            .copy(datetime = startMs, balance = Math.round(opening * 100) / 100.0, source = "opening", note = "From the bank statement", updatedAt = stamp, dirty = true),
                    ),
                )
            }
        }
        var correction = 0.0
        val end = st.to
        val closing = st.closing
        if (end != null && closing != null) {
            val endMs = Dates.startOfDay(end.plusDays(1)) - 1000
            val app = Balances.state(account, dao.txs(), dao.checkpoints(), upTo = endMs).balance
            correction = Math.round((closing - app) * 100) / 100.0
            if (kotlin.math.abs(correction) >= 0.01) {
                dao.upsertTx(
                    listOf(
                        Tx(
                            id = newId(), datetime = endMs, amount = kotlin.math.abs(correction),
                            fromAccount = if (correction < 0) accountId else "", toAccount = if (correction > 0) accountId else "",
                            kind = "adjustment", merchant = "Matched to statement",
                            note = "Statement closing balance ${Money.format(closing, paise = true)}", source = "statement", updatedAt = stamp, dirty = true,
                        ),
                    ),
                )
            }
        }
        Work.syncSoon(ctx)
        return ImportResult(st.rows.size, added.size, matched, st.from, st.to, closing, correction)
    }

    /** Opening balance at the start of tracking. */
    suspend fun setOpening(accountId: String, value: Double, trackingStart: Long) {
        val existing = dao.checkpoints().firstOrNull { it.account == accountId && it.source == "opening" }
        val row = (existing ?: Checkpoint(id = newId(), account = accountId, datetime = trackingStart - 60_000, balance = value, source = "opening"))
            .copy(balance = value, note = "Opening balance", updatedAt = now(), dirty = true)
        dao.upsertCheckpoints(listOf(row))
        Work.syncSoon(ctx)
    }

    suspend fun saveAccount(a: Account) {
        dao.upsertAccounts(listOf(a.copy(updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }

    suspend fun saveTodo(t: Todo) {
        dao.upsertTodos(listOf(t.copy(updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }

    suspend fun deleteTodo(t: Todo) {
        dao.upsertTodos(listOf(t.copy(deleted = true, dirty = true, updatedAt = now())))
        Work.syncSoon(ctx)
    }

    /** Ticks a to-do. A monthly one gets its next copy a month later. */
    suspend fun toggleTodo(t: Todo) {
        val stamp = now()
        val rows = mutableListOf(t.copy(done = !t.done, updatedAt = stamp, dirty = true))
        if (!t.done && t.repeat == "monthly") {
            val next = runCatching { LocalDate.parse(t.due).plusMonths(1).toString() }.getOrNull()
            if (next != null && dao.todos().none { it.title == t.title && it.due == next }) {
                rows += t.copy(id = newId(), due = next, done = false, updatedAt = stamp, dirty = true)
            }
        }
        dao.upsertTodos(rows)
        // Money kept aside for it is no longer needed once it is done.
        if (!t.done) {
            val kept = dao.reserves().filter { !it.done && !it.deleted && it.todoId == t.id }
            if (kept.isNotEmpty()) dao.upsertReserves(kept.map { it.copy(done = true, updatedAt = stamp, dirty = true) })
        }
        Work.syncSoon(ctx)
    }

    // ---------------------------------------------------------------- Money kept aside

    suspend fun saveReserve(r: Reserve) {
        dao.upsertReserves(listOf(r.copy(id = r.id.ifEmpty { newId() }, updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }

    /** The money is free again: the payment went out, or it is not needed. */
    suspend fun releaseReserve(r: Reserve) {
        dao.upsertReserves(listOf(r.copy(done = true, updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }

    suspend fun reserveBills(plan: `in`.anshul.finances.engine.PaydayPlan): Int {
        val covered = dao.reserves().filter { !it.done && !it.deleted }.map { it.todoId }.toSet()
        val rows = `in`.anshul.finances.engine.Reserves.forBills(plan, ::newId, now()).filter { it.todoId !in covered }
        if (rows.isNotEmpty()) dao.upsertReserves(rows)
        Work.syncSoon(ctx)
        return rows.size
    }

    /**
     * Fills in the missing side of a move between your own accounts and remembers it,
     * so the next move from the same account goes to the same place.
     */
    suspend fun setTransferSide(txId: String, account: String): Tx? {
        val tx = dao.tx(txId) ?: return null
        val accounts = dao.accounts()
        val type = accounts.firstOrNull { it.id == account }?.type ?: return null
        val missingTo = tx.toAccount.isBlank() || (tx.guessed && tx.fromAccount.isNotBlank())
        val filled = if (missingTo) {
            if (account == tx.fromAccount) return null
            tx.copy(
                toAccount = account, kind = if (type == "card" || type == "loan") "card_payment" else "transfer",
                merchant = Ingest.transferName(accounts, tx.fromAccount, account),
            )
        } else {
            if (account == tx.toAccount) return null
            tx.copy(fromAccount = account, kind = "transfer", merchant = Ingest.transferName(accounts, account, tx.toAccount))
        }
        val updated = filled.copy(category = "", guessed = false, needsReview = false, updatedAt = now(), dirty = true)
        dao.upsertTx(listOf(updated))
        if (missingTo) saveSetting("transfer_to_${tx.fromAccount}", account)
        else saveSetting("transfer_from_${tx.toAccount}", account)
        Work.syncSoon(ctx)
        return updated
    }

    suspend fun saveBudget(b: Budget) {
        dao.upsertBudgets(listOf(b.copy(updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }

    suspend fun deleteBudget(b: Budget) {
        dao.upsertBudgets(listOf(b.copy(deleted = true, dirty = true, updatedAt = now())))
        Work.syncSoon(ctx)
    }

    suspend fun saveLoan(l: Loan) {
        dao.upsertLoans(listOf(l.copy(updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }

    suspend fun saveGoal(g: Goal) {
        dao.upsertGoals(listOf(g.copy(updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }

    suspend fun deleteGoal(g: Goal) {
        dao.upsertGoals(listOf(g.copy(deleted = true, dirty = true, updatedAt = now())))
        Work.syncSoon(ctx)
    }

    suspend fun saveSub(s: Sub) {
        dao.upsertSubs(listOf(s.copy(updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }

    suspend fun deleteSub(s: Sub) {
        dao.upsertSubs(listOf(s.copy(deleted = true, dirty = true, updatedAt = now())))
        Work.syncSoon(ctx)
    }

    suspend fun setting(id: String): String? = dao.settings().firstOrNull { it.id == id }?.value

    suspend fun saveSetting(id: String, value: String) {
        dao.upsertSettings(listOf(Setting(id = id, value = value, updatedAt = now(), dirty = true)))
        Work.syncSoon(ctx)
    }
}
