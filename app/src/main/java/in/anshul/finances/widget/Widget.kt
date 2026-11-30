package `in`.anshul.finances.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import `in`.anshul.finances.MainActivity
import `in`.anshul.finances.R
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.data.AppDb
import `in`.anshul.finances.engine.Insights
import `in`.anshul.finances.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.max

/** Home screen widget: today's safe-to-spend, the month's progress, the next to-do, and a quick Add button. */
object Widget {
    suspend fun refresh(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx) ?: return
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, FinancesWidget::class.java))
        if (ids.isEmpty()) return
        val dao = AppDb.get(ctx).dao()
        val txs = dao.txs()
        val safe = Insights.safeToSpend(dao.budgets(), txs)
        val today = Dates.today()
        val next = Insights.upcoming(dao.todos(), 7, today).firstOrNull()

        val v = RemoteViews(ctx.packageName, R.layout.widget)
        if (safe.hasBudgets) {
            v.setTextViewText(R.id.w_amount, Money.format(max(0.0, safe.today)))
            v.setTextViewText(
                R.id.w_sub,
                when {
                    safe.today < 0 -> "${Money.format(-safe.today)} over today's share"
                    safe.left >= 0 -> "${Money.format(safe.left)} left · ${safe.daysLeft} days"
                    else -> "${Money.format(-safe.left)} over this month"
                },
            )
            val used = if (safe.pool > 0) (((safe.pool - safe.left) / safe.pool) * 100).toInt().coerceIn(0, 100) else 0
            v.setProgressBar(R.id.w_progress, 100, used, false)
        } else {
            v.setTextViewText(R.id.w_amount, "—")
            v.setTextViewText(R.id.w_sub, "Set budgets in Plan")
            v.setProgressBar(R.id.w_progress, 100, 0, false)
        }
        v.setTextViewText(
            R.id.w_next,
            next?.let { t ->
                val due = runCatching { LocalDate.parse(t.due) }.getOrNull()
                "Next: " + t.title + (due?.let { " · " + Dates.dueLabel(it, today) } ?: "")
            } ?: "Nothing due this week",
        )
        v.setOnClickPendingIntent(R.id.widget_root, open(ctx, "home", 20))
        v.setOnClickPendingIntent(R.id.w_add, open(ctx, "add", 21))
        mgr.updateAppWidget(ids, v)
    }

    private fun open(ctx: Context, target: String, code: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            putExtra(Notifier.EXTRA_OPEN, target)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

class FinancesWidget : AppWidgetProvider() {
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
