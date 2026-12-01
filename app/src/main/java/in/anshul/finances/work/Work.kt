package `in`.anshul.finances.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import `in`.anshul.finances.capture.InboxScanner
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.now
import `in`.anshul.finances.data.AppDb
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.engine.Ingest
import `in`.anshul.finances.notify.Notifier
import `in`.anshul.finances.sync.Sync
import `in`.anshul.finances.widget.Widget
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

object Work {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.enqueueUniquePeriodicWork(
            "sync", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(online).build(),
        )
        wm.enqueueUniquePeriodicWork(
            "daily", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DailyWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(untilNext(LocalTime.of(8, 30)), TimeUnit.MILLISECONDS).build(),
        )
        wm.enqueueUniquePeriodicWork(
            "weekly", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WeeklyWorker>(7, TimeUnit.DAYS)
                .setInitialDelay(untilNextSunday(LocalTime.of(19, 30)), TimeUnit.MILLISECONDS).build(),
        )
        // The evening before a payment: is there enough in the account it comes from?
        wm.enqueueUniquePeriodicWork(
            "evening", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<EveningWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(untilNext(LocalTime.of(18, 30)), TimeUnit.MILLISECONDS).build(),
        )
        // Keeps the widget's "today" figure right after midnight even when nothing else happens.
        wm.enqueueUniquePeriodicWork(
            "widget", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WidgetWorker>(1, TimeUnit.HOURS).build(),
        )
    }

    fun refreshWidget(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "widget-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WidgetWorker>().setInitialDelay(2, TimeUnit.SECONDS).build(),
        )
    }

    private fun untilNextSunday(t: LocalTime): Long {
        val now = LocalDateTime.now(`in`.anshul.finances.core.ZONE)
        var next = now.toLocalDate().atTime(t)
        while (next.dayOfWeek != DayOfWeek.SUNDAY || !next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next).toMillis()
    }

    fun syncSoon(ctx: Context) {
        refreshWidget(ctx)
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "sync-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(8, TimeUnit.SECONDS).setConstraints(online).build(),
        )
    }

    fun resolveLater(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "resolve", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ResolveWorker>().setInitialDelay(11, TimeUnit.MINUTES).build(),
        )
    }

    private fun untilNext(t: LocalTime): Long {
        val now = LocalDateTime.now(`in`.anshul.finances.core.ZONE)
        var next = now.toLocalDate().atTime(t)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next).toMillis()
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val r = Sync.run(applicationContext)
        return if (r.ok || r.authError || runAttemptCount > 4) Result.success() else Result.retry()
    }
}

class ResolveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Ingest.resolvePending(applicationContext)
        return Result.success()
    }
}

/** Runs each morning: catches up on missed messages, sends reminders, and asks for the weekly balance check on Sundays. */
class DailyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        InboxScanner.catchUp(ctx)
        Ingest.resolvePending(ctx)
        val dao = AppDb.get(ctx).dao()
        val today = Dates.today()
        val open = dao.todos().filter { !it.done }
        val due = open.filter { runCatching { !LocalDate.parse(it.due).isAfter(today) }.getOrDefault(false) }
        val tomorrow = open.filter { it.due == today.plusDays(1).toString() && it.amount != null }
        Notifier.todos(ctx, due, "Due today")
        Notifier.todos(ctx, tomorrow, "Due tomorrow")
        val renewing = dao.subs().filter { it.active && it.nextDue == today.plusDays(1).toString() }
        Notifier.subsDue(ctx, renewing, dao.accounts())
        Shortfalls.check(ctx, today, tomorrow = false)
        dao.trimCaptures(now() - 90L * 24 * 3600 * 1000)
        Sync.run(ctx)
        Widget.refresh(ctx)
        return Result.success()
    }
}

/** Sunday evening: the week in numbers, and the nudge to check balances. */
class WeeklyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        if (now() - prefs.lastReconcileReminder < 5L * 24 * 3600 * 1000) return Result.success()
        val txs = AppDb.get(ctx).dao().txs()
        Notifier.weekly(ctx, `in`.anshul.finances.engine.Weekly.summary(txs, `in`.anshul.finances.engine.Weekly.monday(Dates.today())))
        prefs.lastReconcileReminder = now()
        return Result.success()
    }
}

class WidgetWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Widget.refresh(applicationContext)
        return Result.success()
    }
}

/** Warns when an account cannot cover a payment due on a day, after what is kept aside for other things. */
object Shortfalls {
    suspend fun check(ctx: Context, day: LocalDate, tomorrow: Boolean) {
        val dao = AppDb.get(ctx).dao()
        val accounts = dao.accounts().filter { !it.archived }
        val s = dao.settings().associate { it.id to it.value }
        val salaryDay = s["salary_day"]?.toIntOrNull() ?: 5
        val states = `in`.anshul.finances.engine.Balances.compute(accounts, dao.txs(), dao.checkpoints()).values
        val rs = dao.reserves()
        val items = `in`.anshul.finances.engine.Reserves.shortfalls(
            day, dao.todos(), states, rs, payday = day.dayOfMonth == salaryDay, autoDebit = s["nach_account"],
        )
        if (items.isEmpty()) return
        val held = `in`.anshul.finances.engine.Reserves.held(states, rs)
        Notifier.shortfall(ctx, items, tomorrow) { sf -> `in`.anshul.finances.engine.Reserves.bestToUse(held, sf.account.id) }
    }
}

class EveningWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        InboxScanner.catchUp(ctx)
        Ingest.resolvePending(ctx)
        Shortfalls.check(ctx, Dates.today().plusDays(1), tomorrow = true)
        return Result.success()
    }
}
