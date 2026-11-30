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
        if (isNew) Ingest.autoTick(ctx, dao, saved, notify = true)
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

    /** Records the real balance. Returns the difference from what the app showed (real minus app). */
    suspend fun reconcile(account: Account, real: Double): Double {
        val shown = Balances.of(account.id, dao.accounts(), dao.txs(), dao.checkpoints())
        val diff = Math.round((real - shown) * 100) / 100.0
        val note = if (diff == 0.0) "Matched the app" else "App showed ${Money.format(shown, paise = true)}, difference ${Money.format(diff, paise = true, sign = true)}"
        dao.upsertCheckpoints(
            listOf(
                Checkpoint(
                    id = newId(), account = account.id, datetime = Dates.minute(now()) + 59_000, balance = real,
                    source = "manual", note = note, updatedAt = now(), dirty = true,
                ),
            ),
        )
        Work.syncSoon(ctx)
        return diff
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
        Work.syncSoon(ctx)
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
