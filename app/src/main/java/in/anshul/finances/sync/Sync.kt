package `in`.anshul.finances.sync

import android.content.Context
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.core.now
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.AppDb
import `in`.anshul.finances.data.Budget
import `in`.anshul.finances.data.Checkpoint
import `in`.anshul.finances.data.FinDao
import `in`.anshul.finances.data.Goal
import `in`.anshul.finances.data.Loan
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.data.Reserve
import `in`.anshul.finances.data.Rule
import `in`.anshul.finances.data.Setting
import `in`.anshul.finances.data.Sub
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(message: String, val auth: Boolean = false) : IOException(message)

object Api {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun call(url: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://script.google.com/")) throw ApiException("That does not look like an Apps Script web app link")
        val req = Request.Builder().url(url)
            .post(body.toString().toRequestBody("text/plain;charset=utf-8".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException("The sheet answered with error ${resp.code}")
            if (!text.trimStart().startsWith("{")) {
                throw ApiException("The link did not return data. In Apps Script, deploy as a web app with access set to Anyone.")
            }
            val json = JSONObject(text)
            if (!json.optBoolean("ok")) {
                val err = json.optString("error", "Unknown error")
                throw ApiException(if (err == "AUTH") "Your login has expired. Enter your PIN again." else err, auth = err == "AUTH")
            }
            json
        }
    }

    suspend fun status(url: String) = call(url, JSONObject().put("action", "status"))
    suspend fun setupPin(url: String, pin: String) = call(url, JSONObject().put("action", "setupPin").put("pin", pin)).getString("token")
    suspend fun login(url: String, pin: String) = call(url, JSONObject().put("action", "login").put("pin", pin)).getString("token")
    suspend fun changePin(url: String, token: String, old: String, new: String) =
        call(url, JSONObject().put("action", "changePin").put("token", token).put("oldPin", old).put("newPin", new)).getString("token")
}

data class SyncResult(val ok: Boolean, val message: String = "", val authError: Boolean = false, val pushed: Int = 0, val pulled: Int = 0)

/** Two-way sync with the sheet. Local changes go up first, then the sheet's copy comes down. */
object Sync {
    private val lock = Mutex()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    suspend fun run(ctx: Context): SyncResult = lock.withLock {
        val prefs = Prefs(ctx)
        if (prefs.url.isBlank() || prefs.token.isBlank()) return SyncResult(false, "Not connected")
        val dao = AppDb.get(ctx).dao()
        _running.value = true
        try {
            val pushed = push(dao, prefs)
            val pulled = pull(dao, prefs)
            prefs.lastSync = now()
            prefs.lastSyncError = ""
            SyncResult(true, pushed = pushed, pulled = pulled)
        } catch (e: ApiException) {
            if (e.auth) prefs.token = ""
            prefs.lastSyncError = e.message ?: "Sync failed"
            SyncResult(false, prefs.lastSyncError, authError = e.auth)
        } catch (e: Exception) {
            prefs.lastSyncError = "No connection to the sheet. Will try again."
            SyncResult(false, prefs.lastSyncError)
        } finally {
            _running.value = false
        }
    }

    private suspend fun push(dao: FinDao, prefs: Prefs): Int {
        val accounts = dao.dirtyAccounts(); val txs = dao.dirtyTx(); val cps = dao.dirtyCheckpoints()
        val todos = dao.dirtyTodos(); val budgets = dao.dirtyBudgets(); val rules = dao.dirtyRules(); val settings = dao.dirtySettings()
        val loans = dao.dirtyLoans(); val goals = dao.dirtyGoals(); val subs = dao.dirtySubs(); val reserves = dao.dirtyReserves()
        val n = accounts.size + txs.size + cps.size + todos.size + budgets.size + rules.size + settings.size + loans.size + goals.size + subs.size + reserves.size
        if (n == 0) return 0
        fun <T> arr(rows: List<T>, deleted: (T) -> Boolean, map: (T) -> JSONObject) =
            JSONArray().also { a -> rows.forEach { r -> a.put(map(r).also { if (deleted(r)) it.put("_deleted", true) }) } }
        val changes = JSONObject()
            .put("Accounts", arr(accounts, { it.deleted }, Mapper::accountJson))
            .put("Transactions", arr(txs, { it.deleted }, Mapper::txJson))
            .put("Checkpoints", arr(cps, { it.deleted }, Mapper::checkpointJson))
            .put("Todos", arr(todos, { it.deleted }, Mapper::todoJson))
            .put("Budgets", arr(budgets, { it.deleted }, Mapper::budgetJson))
            .put("Rules", arr(rules, { it.deleted }, Mapper::ruleJson))
            .put("Settings", arr(settings, { it.deleted }, Mapper::settingJson))
            .put("Loans", arr(loans, { it.deleted }, Mapper::loanJson))
            .put("Goals", arr(goals, { it.deleted }, Mapper::goalJson))
            .put("Subscriptions", arr(subs, { it.deleted }, Mapper::subJson))
            .put("Reserves", arr(reserves, { it.deleted }, Mapper::reserveJson))
        val res = Api.call(prefs.url, JSONObject().put("action", "push").put("token", prefs.token).put("changes", changes))
        // An older sheet script skips tables it does not know. Those rows stay marked as changed and go up once it is updated.
        val applied = res.optJSONObject("applied")
        fun took(name: String) = applied == null || applied.has(name)
        accounts.forEach { if (it.deleted) dao.purgeAccount(it.id) else dao.cleanAccount(it.id, it.updatedAt) }
        txs.forEach { if (it.deleted) dao.purgeTx(it.id) else dao.cleanTx(it.id, it.updatedAt) }
        cps.forEach { if (it.deleted) dao.purgeCheckpoint(it.id) else dao.cleanCheckpoint(it.id, it.updatedAt) }
        todos.forEach { if (it.deleted) dao.purgeTodo(it.id) else dao.cleanTodo(it.id, it.updatedAt) }
        budgets.forEach { if (it.deleted) dao.purgeBudget(it.id) else dao.cleanBudget(it.id, it.updatedAt) }
        rules.forEach { if (it.deleted) dao.purgeRule(it.id) else dao.cleanRule(it.id, it.updatedAt) }
        settings.forEach { if (it.deleted) dao.purgeSetting(it.id) else dao.cleanSetting(it.id, it.updatedAt) }
        loans.forEach { if (it.deleted) dao.purgeLoan(it.id) else dao.cleanLoan(it.id, it.updatedAt) }
        goals.forEach { if (it.deleted) dao.purgeGoal(it.id) else dao.cleanGoal(it.id, it.updatedAt) }
        subs.forEach { if (it.deleted) dao.purgeSub(it.id) else dao.cleanSub(it.id, it.updatedAt) }
        if (took("Reserves")) reserves.forEach { if (it.deleted) dao.purgeReserve(it.id) else dao.cleanReserve(it.id, it.updatedAt) }
        return n
    }

    /**
     * Rows changed on the phone and not yet pushed are kept. Everything else follows the sheet,
     * including rows deleted by hand in the sheet.
     */
    private suspend fun pull(dao: FinDao, prefs: Prefs): Int {
        val res = Api.call(prefs.url, JSONObject().put("action", "pull").put("token", prefs.token))
        val t = res.getJSONObject("tables")
        fun rows(name: String): List<JSONObject> = t.optJSONArray(name)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
        var n = 0

        n += merge(rows("Accounts").map(Mapper::account), dao.allAccounts(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertAccounts, dao::purgeAccount)
        n += merge(rows("Transactions").map(Mapper::tx), dao.allTxs(), { it.id }, { it.dirty },
            { s, l -> s.copy(needsReview = l?.needsReview ?: false, guessed = l?.guessed ?: false) },
            dao::upsertTx, dao::purgeTx)
        n += merge(rows("Checkpoints").map(Mapper::checkpoint), dao.allCheckpoints(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertCheckpoints, dao::purgeCheckpoint)
        n += merge(rows("Todos").map(Mapper::todo), dao.allTodos(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertTodos, dao::purgeTodo)
        n += merge(rows("Budgets").map(Mapper::budget), dao.allBudgets(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertBudgets, dao::purgeBudget)
        n += merge(rows("Rules").map(Mapper::rule), dao.allRules(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertRules, dao::purgeRule)
        n += merge(rows("Settings").map(Mapper::setting), dao.allSettings(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertSettings, dao::purgeSetting)
        n += merge(rows("Loans").map(Mapper::loan), dao.allLoans(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertLoans, dao::purgeLoan)
        n += merge(rows("Goals").map(Mapper::goal), dao.allGoals(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertGoals, dao::purgeGoal)
        n += merge(rows("Subscriptions").map(Mapper::sub), dao.allSubs(), { it.id }, { it.dirty }, { s, _ -> s },
            dao::upsertSubs, dao::purgeSub)
        // Only when the sheet script knows the table, so an older script does not wipe what was kept aside on the phone.
        if (t.has("Reserves")) {
            n += merge(rows("Reserves").map(Mapper::reserve), dao.allReserves(), { it.id }, { it.dirty }, { s, _ -> s },
                dao::upsertReserves, dao::purgeReserve)
        }
        return n
    }

    private suspend fun <T> merge(
        server: List<T>, local: List<T>, id: (T) -> String, dirty: (T) -> Boolean, keepLocal: (T, T?) -> T,
        upsert: suspend (List<T>) -> Unit, purge: suspend (String) -> Unit,
    ): Int {
        val byId = local.associateBy(id)
        val changed = ArrayList<T>()
        for (s in server) {
            val l = byId[id(s)]
            if (l != null && dirty(l)) continue
            val merged = keepLocal(s, l)
            if (l == null || merged != l) changed += merged
        }
        if (changed.isNotEmpty()) upsert(changed)
        val ids = server.map(id).toHashSet()
        var removed = 0
        for (l in local) if (!dirty(l) && id(l) !in ids) { purge(id(l)); removed++ }
        return changed.size + removed
    }
}

/** Sheet rows to phone rows and back. The sheet can hand back numbers as text and text as numbers, so reads are lenient. */
object Mapper {
    private fun JSONObject.s(k: String): String = when (val v = opt(k)) {
        null, JSONObject.NULL -> ""
        is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
        else -> v.toString()
    }
    private fun JSONObject.d(k: String): Double? = when (val v = opt(k)) {
        is Number -> v.toDouble()
        is String -> Money.parse(v)
        else -> null
    }
    private fun JSONObject.b(k: String): Boolean = when (val v = opt(k)) {
        is Boolean -> v
        is String -> v.equals("true", ignoreCase = true)
        is Number -> v.toInt() != 0
        else -> false
    }
    private fun JSONObject.l(k: String): Long = d(k)?.toLong() ?: 0L
    private fun last4(v: String) = if (v.isNotEmpty() && v.all { it.isDigit() } && v.length < 4) v.padStart(4, '0') else v
    private fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().also { o -> pairs.forEach { (k, v) -> o.put(k, v ?: "") } }

    fun account(j: JSONObject) = Account(
        id = j.s("id"), name = j.s("name"), type = j.s("type").ifBlank { "bank" }, last4 = last4(j.s("last4")),
        creditLimit = j.d("credit_limit"), sort = j.d("sort")?.toInt() ?: 0, archived = j.b("archived"), updatedAt = j.l("updated_at"),
    )
    fun accountJson(a: Account) = obj(
        "id" to a.id, "name" to a.name, "type" to a.type, "last4" to a.last4, "credit_limit" to a.creditLimit,
        "sort" to a.sort, "archived" to a.archived, "updated_at" to a.updatedAt,
    )

    fun tx(j: JSONObject) = Tx(
        id = j.s("id"), datetime = Dates.fromSheet(j.s("datetime")) ?: 0L, amount = j.d("amount") ?: 0.0,
        fromAccount = j.s("from_account"), toAccount = j.s("to_account"), kind = j.s("kind").ifBlank { "expense" },
        merchant = j.s("merchant"), category = j.s("category"), note = j.s("note"), source = j.s("source"), ref = j.s("ref"),
        updatedAt = j.l("updated_at"),
    )
    fun txJson(t: Tx) = obj(
        "id" to t.id, "datetime" to Dates.toSheet(t.datetime), "amount" to t.amount, "from_account" to t.fromAccount,
        "to_account" to t.toAccount, "kind" to t.kind, "merchant" to t.merchant, "category" to t.category, "note" to t.note,
        "source" to t.source, "ref" to t.ref, "updated_at" to t.updatedAt,
    )

    fun checkpoint(j: JSONObject) = Checkpoint(
        id = j.s("id"), account = j.s("account"), datetime = Dates.fromSheet(j.s("datetime")) ?: 0L, balance = j.d("balance") ?: 0.0,
        source = j.s("source"), note = j.s("note"), updatedAt = j.l("updated_at"),
    )
    fun checkpointJson(c: Checkpoint) = obj(
        "id" to c.id, "account" to c.account, "datetime" to Dates.toSheet(c.datetime), "balance" to c.balance,
        "source" to c.source, "note" to c.note, "updated_at" to c.updatedAt,
    )

    fun todo(j: JSONObject) = Todo(
        id = j.s("id"), due = j.s("due").take(10), title = j.s("title"), amount = j.d("amount"), account = j.s("account"),
        note = j.s("note"), repeat = j.s("repeat").ifBlank { "none" }, done = j.b("done"), updatedAt = j.l("updated_at"),
        payFrom = j.s("pay_from"),
    )
    fun todoJson(t: Todo) = obj(
        "id" to t.id, "due" to t.due, "title" to t.title, "amount" to t.amount, "account" to t.account, "note" to t.note,
        "repeat" to t.repeat, "done" to t.done, "updated_at" to t.updatedAt, "pay_from" to t.payFrom,
    )

    fun reserve(j: JSONObject) = Reserve(
        id = j.s("id"), account = j.s("account"), amount = j.d("amount") ?: 0.0, purpose = j.s("purpose"), target = j.s("target"),
        todoId = j.s("todo_id"), due = j.s("due").take(10), done = j.b("done"), updatedAt = j.l("updated_at"),
    )
    fun reserveJson(r: Reserve) = obj(
        "id" to r.id, "account" to r.account, "amount" to r.amount, "purpose" to r.purpose, "target" to r.target,
        "todo_id" to r.todoId, "due" to r.due, "done" to r.done, "updated_at" to r.updatedAt,
    )

    fun budget(j: JSONObject) = Budget(id = j.s("id"), category = j.s("category"), monthlyLimit = j.d("monthly_limit") ?: 0.0, updatedAt = j.l("updated_at"))
    fun budgetJson(b: Budget) = obj("id" to b.id, "category" to b.category, "monthly_limit" to b.monthlyLimit, "updated_at" to b.updatedAt)

    fun rule(j: JSONObject) = Rule(id = j.s("id"), match = j.s("match"), category = j.s("category"), kind = j.s("kind").ifBlank { "expense" }, updatedAt = j.l("updated_at"))
    fun ruleJson(r: Rule) = obj("id" to r.id, "match" to r.match, "category" to r.category, "kind" to r.kind, "updated_at" to r.updatedAt)

    fun setting(j: JSONObject) = Setting(id = j.s("id"), value = j.s("value"), updatedAt = j.l("updated_at"))
    fun settingJson(s: Setting) = obj("id" to s.id, "value" to s.value, "updated_at" to s.updatedAt)

    fun loan(j: JSONObject) = Loan(
        id = j.s("id"), rate = j.d("rate") ?: 0.0, emi = j.d("emi") ?: 0.0, emiDay = j.d("emi_day")?.toInt() ?: 5,
        schedule = j.s("schedule"), balanceIs = j.s("balance_is").ifBlank { "principal" }, note = j.s("note"), updatedAt = j.l("updated_at"),
    )
    fun loanJson(l: Loan) = obj(
        "id" to l.id, "rate" to l.rate, "emi" to l.emi, "emi_day" to l.emiDay, "schedule" to l.schedule,
        "balance_is" to l.balanceIs, "note" to l.note, "updated_at" to l.updatedAt,
    )

    fun goal(j: JSONObject) = Goal(
        id = j.s("id"), name = j.s("name"), target = j.d("target") ?: 0.0, saved = j.d("saved") ?: 0.0,
        targetDate = j.s("target_date").take(10), note = j.s("note"), done = j.b("done"), updatedAt = j.l("updated_at"),
    )
    fun goalJson(g: Goal) = obj(
        "id" to g.id, "name" to g.name, "target" to g.target, "saved" to g.saved, "target_date" to g.targetDate,
        "note" to g.note, "done" to g.done, "updated_at" to g.updatedAt,
    )

    fun sub(j: JSONObject) = Sub(
        id = j.s("id"), name = j.s("name"), match = j.s("match"), amount = j.d("amount") ?: 0.0, cycle = j.s("cycle").ifBlank { "monthly" },
        nextDue = j.s("next_due").take(10), account = j.s("account"), active = if (j.has("active")) j.b("active") else true,
        updatedAt = j.l("updated_at"),
    )
    fun subJson(s: Sub) = obj(
        "id" to s.id, "name" to s.name, "match" to s.match, "amount" to s.amount, "cycle" to s.cycle, "next_due" to s.nextDue,
        "account" to s.account, "active" to s.active, "updated_at" to s.updatedAt,
    )
}
