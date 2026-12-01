package `in`.anshul.finances.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import `in`.anshul.finances.MainActivity
import `in`.anshul.finances.R
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.data.AppDb
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.engine.Balances
import `in`.anshul.finances.engine.Reserves
import `in`.anshul.finances.engine.DebtPlanner
import `in`.anshul.finances.engine.Insights
import `in`.anshul.finances.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.max

/** Fills every placed widget. Called after each change, every hour, and when a widget is added. */
object Widget {
    suspend fun refresh(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx) ?: return
        fun ids(c: Class<*>) = mgr.getAppWidgetIds(ComponentName(ctx, c))
        val safeIds = ids(FinancesWidget::class.java)
        val nextIds = ids(UpNextWidget::class.java)
        val moneyIds = ids(BalancesWidget::class.java)
        val debtIds = ids(DebtWidget::class.java)
        val addIds = ids(AddWidget::class.java)
        if (safeIds.isEmpty() && nextIds.isEmpty() && moneyIds.isEmpty() && debtIds.isEmpty() && addIds.isEmpty()) return

        val dao = AppDb.get(ctx).dao()
        val accounts = dao.accounts().filter { !it.archived }
        val txs = dao.txs()
        val cps = dao.checkpoints()
        val todos = dao.todos()
        val states = Balances.compute(accounts, txs, cps)
        val reserves = dao.reserves()
        val held = Reserves.held(states.values, reserves)
        val today = Dates.today()
        // With "Hide amounts on widgets" on, figures show as dots so the home screen does not give them away.
        val hide = Prefs(ctx).widgetHide
        val money = { v: Double -> if (hide) "₹ ••••" else Money.format(v) }
        val short = { v: Double -> if (hide) "••••" else Money.short(v) }
        val salaryDay = dao.settings().firstOrNull { it.id == "salary_day" }?.value?.toIntOrNull() ?: 5

        if (safeIds.isNotEmpty()) {
            val safe = Insights.safeToSpend(dao.budgets(), txs, states.values, todos, salaryDay, today, reserves = reserves)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setTextViewText(R.id.w_amount, money(safe.today))
            v.setTextViewText(
                R.id.w_sub,
                if (safe.limitedBy == "cash") "${money(max(0.0, safe.cash - safe.billsBeforePayday))} until salary on ${Dates.short(safe.payday)}"
                else "${money(max(0.0, safe.left))} left this month",
            )
            // Cash mode: how far through the pay cycle. Budget mode: how much of the budget is used.
            val used = if (safe.limitedBy == "cash") ((1 - safe.daysToPayday / 30.0) * 100).toInt().coerceIn(0, 100)
            else if (safe.pool > 0) (((safe.pool - safe.left) / safe.pool) * 100).toInt().coerceIn(0, 100) else 0
            v.setProgressBar(R.id.w_progress, 100, used, false)
            val next = Insights.upcoming(todos, 7, today).firstOrNull()
            v.setTextViewText(R.id.w_next, next?.let { "Next: " + it.title + due(it.due, today) } ?: "Nothing due this week")
            v.setOnClickPendingIntent(R.id.widget_root, open(ctx, "home", 20))
            v.setOnClickPendingIntent(R.id.w_add, open(ctx, "add", 21))
            mgr.updateAppWidget(safeIds, v)
        }

        if (nextIds.isNotEmpty()) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_upnext)
            val list = Insights.upcoming(todos, 14, today).take(4)
            val rows = listOf(
                Triple(R.id.u_row1, R.id.u_t1, R.id.u_d1 to R.id.u_a1), Triple(R.id.u_row2, R.id.u_t2, R.id.u_d2 to R.id.u_a2),
                Triple(R.id.u_row3, R.id.u_t3, R.id.u_d3 to R.id.u_a3), Triple(R.id.u_row4, R.id.u_t4, R.id.u_d4 to R.id.u_a4),
            )
            rows.forEachIndexed { i, (row, title, rest) ->
                val t = list.getOrNull(i)
                v.setViewVisibility(row, if (t == null) View.GONE else View.VISIBLE)
                if (t != null) {
                    v.setTextViewText(title, t.title)
                    v.setTextViewText(rest.first, runCatching { Dates.dueLabel(LocalDate.parse(t.due), today) }.getOrDefault(t.due))
                    v.setTextViewText(rest.second, t.amount?.let { money(it) } ?: "")
                }
            }
            v.setViewVisibility(R.id.u_empty, if (list.isEmpty()) View.VISIBLE else View.GONE)
            v.setOnClickPendingIntent(R.id.widget_upnext_root, open(ctx, "plan", 22))
            v.setOnClickPendingIntent(R.id.u_add, open(ctx, "add", 23))
            mgr.updateAppWidget(nextIds, v)
        }

        if (moneyIds.isNotEmpty()) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_balances)
            // Free money per account; money kept aside for a bill is named beside it so it is not spent by mistake.
            val banks = held.filter { it.balance != 0.0 || it.account.type == "bank" || it.items.isNotEmpty() }.take(3)
            val lines = banks.map { h ->
                (if (h.items.isEmpty()) h.account.name else "${h.account.name} · ${short(h.reserved)} kept") to (money(h.free) + if (h.items.isNotEmpty()) " free" else "")
            } + listOf(
                "Card bills" to money(states.values.filter { it.account.type == "card" }.sumOf { it.owed }),
                "Loans left" to money(states.values.filter { it.account.type == "loan" }.sumOf { it.owed }),
            )
            val ids = listOf(
                Triple(R.id.b_row1, R.id.b_n1, R.id.b_v1), Triple(R.id.b_row2, R.id.b_n2, R.id.b_v2), Triple(R.id.b_row3, R.id.b_n3, R.id.b_v3),
                Triple(R.id.b_row4, R.id.b_n4, R.id.b_v4), Triple(R.id.b_row5, R.id.b_n5, R.id.b_v5),
            )
            ids.forEachIndexed { i, (row, n, value) ->
                val l = lines.getOrNull(i)
                v.setViewVisibility(row, if (l == null) View.GONE else View.VISIBLE)
                if (l != null) { v.setTextViewText(n, l.first); v.setTextViewText(value, l.second) }
            }
            v.setOnClickPendingIntent(R.id.widget_balances_root, open(ctx, "accounts", 24))
            mgr.updateAppWidget(moneyIds, v)
        }

        if (debtIds.isNotEmpty()) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_debt)
            val debts = DebtPlanner.debts(states.values, dao.loans(), YearMonth.from(today))
            val owed = debts.sumOf { it.owed }
            val plan = DebtPlanner.simulate(debts)
            val month = plan.months?.let { Dates.monthShort(YearMonth.from(today).plusMonths((it - 1).toLong())) } ?: "Later"
            v.setTextViewText(R.id.d_month, if (owed < 1) "Done" else month)
            v.setTextViewText(R.id.d_sub, if (owed < 1) "Nothing owed" else "${short(owed)} to go" + (plan.months?.let { " · $it months" } ?: ""))
            val opening = debts.sumOf { d -> -(Balances.opening(d.id, cps)?.balance ?: -d.owed) }
            val paid = max(0.0, opening - owed)
            v.setProgressBar(R.id.d_progress, 100, if (opening > 0) (paid / opening * 100).toInt().coerceIn(0, 100) else 0, false)
            v.setTextViewText(R.id.d_paid, if (paid > 0) "${short(paid)} paid off since tracking started" else "Paying the EMIs on time moves this closer")
            v.setOnClickPendingIntent(R.id.widget_debt_root, open(ctx, "debts", 25))
            mgr.updateAppWidget(debtIds, v)
        }

        if (addIds.isNotEmpty()) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_add)
            v.setOnClickPendingIntent(R.id.widget_add_root, open(ctx, "add", 26))
            mgr.updateAppWidget(addIds, v)
        }
    }

    private fun due(d: String, today: LocalDate) = runCatching { " · " + Dates.dueLabel(LocalDate.parse(d), today) }.getOrDefault("")

    private fun open(ctx: Context, target: String, code: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            putExtra(Notifier.EXTRA_OPEN, target)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

/** All widgets refresh the same way. */
open class BaseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                Widget.refresh(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Safe to spend today. Kept under its first name so a widget already on the home screen keeps working. */
class FinancesWidget : BaseWidget()
class UpNextWidget : BaseWidget()
class BalancesWidget : BaseWidget()
class DebtWidget : BaseWidget()
class AddWidget : BaseWidget()
