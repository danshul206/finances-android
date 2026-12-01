package `in`.anshul.finances.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import `in`.anshul.finances.MainActivity
import `in`.anshul.finances.R
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Reserve
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import `in`.anshul.finances.engine.Held
import `in`.anshul.finances.engine.Ingest
import `in`.anshul.finances.engine.PaydayPlan
import `in`.anshul.finances.engine.ReserveIdea
import `in`.anshul.finances.engine.Shortfall
import java.time.LocalDate

object Notifier {
    const val CH_LOGGED = "logged"
    const val CH_REMIND = "reminders"
    const val CH_NUDGE = "nudges"
    const val CH_GUARD = "kept_aside"
    const val EXTRA_OPEN = "open"
    private const val BRAND = 0xFF0B57D0.toInt()

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_LOGGED, "Payments logged", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A short note each time a payment is added from a message, so you can fix the category."
        })
        nm.createNotificationChannel(NotificationChannel(CH_REMIND, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Bills, EMIs and to-dos that are due."
        })
        nm.createNotificationChannel(NotificationChannel(CH_NUDGE, "Spending alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Budget limits and Slice borrows."
        })
        nm.createNotificationChannel(NotificationChannel(CH_GUARD, "Money kept aside", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Reminders in payment apps, and warnings when money kept aside for a bill is short or was spent."
        })
    }

    private fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(ctx: Context, target: String, code: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN, target)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun base(ctx: Context, channel: String) = NotificationCompat.Builder(ctx, channel)
        .setSmallIcon(R.drawable.ic_stat_finances)
        .setColor(BRAND)
        .setAutoCancel(true)

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, id: Int, n: NotificationCompat.Builder) {
        if (!allowed(ctx)) return
        try {
            NotificationManagerCompat.from(ctx).notify(id, n.build())
        } catch (_: SecurityException) {
        }
    }

    fun logged(ctx: Context, tx: Tx, accounts: List<Account>, ticked: List<String> = emptyList()) {
        val name = { id: String -> accounts.firstOrNull { it.id == id }?.name ?: "" }
        val title = when (tx.kind) {
            "expense", "fee" -> "${Money.format(tx.amount)} at ${tx.merchant.ifBlank { "unknown" }}"
            "income" -> "${Money.format(tx.amount)} received" + if (tx.merchant.isNotBlank()) " from ${tx.merchant}" else ""
            "transfer", "card_payment" -> "${Money.format(tx.amount)} ${Ingest.kindLabel(tx.kind).lowercase()}"
            else -> "${Ingest.kindLabel(tx.kind)} ${Money.format(tx.amount)}"
        }
        val acc = name(if (tx.fromAccount.isNotEmpty()) tx.fromAccount else tx.toAccount)
        val text = listOf(acc, tx.category).filter { it.isNotBlank() }.joinToString(" · ") +
            (if (tx.needsReview) ". Tap to set the category." else ". Tap to change.") +
            (if (ticked.isNotEmpty()) " Ticked off: " + ticked.joinToString(", ") + "." else "")
        post(
            ctx, tx.id.hashCode(),
            base(ctx, CH_LOGGED).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setGroup("logged").setContentIntent(open(ctx, "tx:${tx.id}", tx.id.hashCode())),
        )
    }

    fun borrowNudge(ctx: Context, tx: Tx, count: Int, total: Double, monthsBefore: Int? = null, monthsAfter: Int? = null) {
        val title = "Slice borrow of ${Money.format(tx.amount)} logged"
        val today = Dates.today()
        val cost = when {
            monthsBefore == null || monthsAfter == null -> ""
            monthsAfter > monthsBefore -> " It moves your debt-free date from ${`in`.anshul.finances.engine.Reserves.monthLabel(monthsBefore, today)} to " +
                "${`in`.anshul.finances.engine.Reserves.monthLabel(monthsAfter, today)}, ${monthsAfter - monthsBefore} month" + (if (monthsAfter - monthsBefore > 1) "s" else "") + " later."
            else -> " Your debt-free date stays ${`in`.anshul.finances.engine.Reserves.monthLabel(monthsAfter, today)}, but it adds interest."
        }
        val text = (if (count <= 1) "First borrow this month. It adds to the loan you are paying off."
        else "That is $count borrows this month, ${Money.format(total)} in total. Each one adds interest to your EMI.") + cost
        post(
            ctx, tx.id.hashCode(),
            base(ctx, CH_NUDGE).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open(ctx, "tx:${tx.id}", tx.id.hashCode())),
        )
    }

    fun budget(ctx: Context, category: String, spent: Double, limit: Double) {
        val over = spent >= limit
        val title = if (over) "$category budget used up" else "$category at ${(spent / limit * 100).toInt()}% of budget"
        val text = "${Money.format(spent)} of ${Money.format(limit)} this month."
        post(ctx, ("budget$category").hashCode(), base(ctx, CH_NUDGE).setContentTitle(title).setContentText(text).setContentIntent(open(ctx, "budgets", 7)))
    }

    fun todos(ctx: Context, items: List<Todo>, heading: String) {
        if (items.isEmpty()) return
        val first = items.first()
        val title = if (items.size == 1) first.title else "$heading: ${items.size} things"
        val lines = items.map { t -> t.title + (t.amount?.let { " · " + Money.format(it) } ?: "") }
        val style = NotificationCompat.InboxStyle().also { s -> lines.take(6).forEach { s.addLine(it) } }
        val text = if (items.size == 1) (first.amount?.let { Money.format(it) + " · " } ?: "") + heading else lines.joinToString(", ")
        post(
            ctx, heading.hashCode(),
            base(ctx, CH_REMIND).setContentTitle(title).setContentText(text).setStyle(if (items.size == 1) null else style)
                .setPriority(NotificationCompat.PRIORITY_HIGH).setContentIntent(open(ctx, "plan", 3)),
        )
    }

    fun ticked(ctx: Context, titles: List<String>) {
        val text = titles.joinToString(", ")
        post(
            ctx, ("ticked" + text).hashCode(),
            base(ctx, CH_REMIND).setContentTitle("Ticked off").setContentText(text).setContentIntent(open(ctx, "plan", 3)),
        )
    }

    fun subsDue(ctx: Context, subs: List<`in`.anshul.finances.data.Sub>, accounts: List<Account>) {
        if (subs.isEmpty()) return
        val lines = subs.map { s ->
            s.name + " " + Money.format(s.amount) + (accounts.firstOrNull { it.id == s.account }?.let { " on " + it.name } ?: "")
        }
        val title = if (subs.size == 1) "${subs[0].name} renews tomorrow" else "${subs.size} subscriptions renew tomorrow"
        val text = lines.joinToString(", ") + ". Keep the money there, or cancel today if you no longer use it."
        post(
            ctx, ("subs" + text).hashCode(),
            base(ctx, CH_REMIND).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open(ctx, "subs", 5)),
        )
    }

    fun weekly(ctx: Context, w: `in`.anshul.finances.engine.WeekSummary) {
        val change = when {
            w.previousSpent <= 0 -> ""
            w.spent > w.previousSpent -> ", ${Money.format(w.spent - w.previousSpent)} more than last week"
            w.spent < w.previousSpent -> ", ${Money.format(w.previousSpent - w.spent)} less than last week"
            else -> ", same as last week"
        }
        val top = w.byCategory.take(2).joinToString(", ") { "${it.first} ${Money.format(it.second)}" }
        val text = "Spent ${Money.format(w.spent)}$change." + (if (top.isNotBlank()) " Most on $top." else "") +
            (if (w.borrowCount > 0) " Borrowed ${Money.format(w.borrowed)} from Slice." else "") +
            " Tap to see the week and check your balances."
        post(
            ctx, 6,
            base(ctx, CH_REMIND).setContentTitle("Your week").setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open(ctx, "week", 6)),
        )
    }

    fun reconcile(ctx: Context) {
        post(
            ctx, 4,
            base(ctx, CH_REMIND).setContentTitle("Weekly balance check")
                .setContentText("Open your bank and card apps and confirm the balances. Two minutes keeps everything accurate.")
                .setStyle(NotificationCompat.BigTextStyle().bigText("Open your bank and card apps and confirm the balances. Two minutes keeps everything accurate."))
                .setContentIntent(open(ctx, "accounts", 4)),
        )
    }

    // ---------------------------------------------------------------- Money kept aside

    private fun action(ctx: Context, action: String, code: Int, extras: Intent.() -> Unit): PendingIntent {
        val i = Intent(ctx, ActionReceiver::class.java).setAction(action).apply(extras)
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun due(d: String): String = runCatching { Dates.short(LocalDate.parse(d)) }.getOrDefault("")

    /** A move to your own account where the message does not say which one. */
    fun askSide(ctx: Context, tx: Tx, accounts: List<Account>, choices: List<Account>, missingTo: Boolean) {
        if (choices.isEmpty()) return
        val id = ("side" + tx.id).hashCode()
        val known = accounts.firstOrNull { it.id == (if (missingTo) tx.fromAccount else tx.toAccount) }?.name ?: "your account"
        val title = if (missingTo) "${Money.format(tx.amount)} left $known. Where did it go?" else "${Money.format(tx.amount)} came into $known. From where?"
        val text = "It went between your own accounts. Pick the other one so both balances stay right."
        val b = base(ctx, CH_REMIND).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(ctx, "tx:${tx.id}", id))
        choices.take(3).forEachIndexed { i, a ->
            b.addAction(0, a.name, action(ctx, ActionReceiver.SIDE, id + i + 1) {
                putExtra(ActionReceiver.TX, tx.id); putExtra(ActionReceiver.ACCOUNT, a.id); putExtra(ActionReceiver.NOTIF, id)
            })
        }
        post(ctx, id, b)
    }

    /** Money was moved in a few days before a bill: offer to keep it for that bill. */
    fun reserveIdea(ctx: Context, tx: Tx, idea: ReserveIdea, accounts: List<Account>) {
        val id = ("idea" + tx.id).hashCode()
        val acc = accounts.firstOrNull { it.id == idea.account }?.name ?: "this account"
        val title = "Keep ${Money.format(idea.amount)} in $acc for ${idea.todo.title}?"
        val text = "Due ${due(idea.todo.due)}. The app will leave it out of what you can spend, and remind you in payment apps to pay from another account."
        post(
            ctx, id,
            base(ctx, CH_REMIND).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open(ctx, "account:${idea.account}", id))
                .addAction(0, "Keep it aside", action(ctx, ActionReceiver.RESERVE, id + 1) {
                    putExtra(ActionReceiver.ACCOUNT, idea.account); putExtra(ActionReceiver.AMOUNT, idea.amount)
                    putExtra(ActionReceiver.PURPOSE, idea.todo.title); putExtra(ActionReceiver.TARGET, idea.todo.account)
                    putExtra(ActionReceiver.TODO, idea.todo.id); putExtra(ActionReceiver.DUE, idea.todo.due); putExtra(ActionReceiver.NOTIF, id)
                }),
        )
    }

    fun reserved(ctx: Context, accountName: String, amount: Double, purpose: String) {
        post(
            ctx, ("kept" + purpose).hashCode(),
            base(ctx, CH_REMIND).setContentTitle("${Money.format(amount)} kept aside in $accountName")
                .setContentText("For $purpose. It ends on its own when the payment goes out.")
                .setTimeoutAfter(20_000).setContentIntent(open(ctx, "home", 1)),
        )
    }

    fun released(ctx: Context, settled: List<Reserve>, accounts: List<Account>) {
        val names = settled.joinToString(", ") { it.purpose.ifBlank { "Money kept aside" } }
        val total = settled.sumOf { it.amount }
        val acc = accounts.firstOrNull { it.id == settled.first().account }?.name ?: ""
        post(
            ctx, ("released" + names).hashCode(),
            base(ctx, CH_REMIND).setContentTitle("Paid: $names")
                .setContentText("${Money.format(total)} is no longer kept aside in $acc. Anything left over is free to use.")
                .setContentIntent(open(ctx, "home", 1)),
        )
    }

    /** Everyday spending went into money kept for a bill. */
    fun overspent(ctx: Context, tx: Tx, h: Held, instead: Held?) {
        val first = h.items.first()
        val title = "${h.account.name} is now ${Money.format(h.short)} short for ${first.purpose.ifBlank { "what you kept aside" }}"
        val by = first.due.takeIf { it.isNotBlank() }?.let { "Top it up before ${due(it)}" } ?: "Top it up before the payment"
        val text = "That ${Money.format(tx.amount)} came out of money kept aside. $by" +
            (instead?.let { ", for example from ${it.account.name} (${Money.format(it.free)} free)." } ?: ".")
        post(
            ctx, ("short" + h.account.id).hashCode(),
            base(ctx, CH_GUARD).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open(ctx, "account:${h.account.id}", 9)),
        )
    }

    /** The night before (or the morning of) a payment that the account cannot cover. */
    fun shortfall(ctx: Context, items: List<Shortfall>, tomorrow: Boolean, from: (Shortfall) -> Held?) {
        for (sf in items) {
            val whenText = if (tomorrow) "Tomorrow" else "Today"
            val title = "$whenText: ${sf.title} needs ${Money.format(sf.need)} in ${sf.account.name}"
            val src = from(sf)
            val text = "${sf.account.name} has ${Money.format(kotlin.math.max(0.0, sf.have))} for it. Move ${Money.format(sf.gap)}" +
                (src?.let { " from ${it.account.name}, which has ${Money.format(it.free)} free," } ?: "") +
                (if (tomorrow) " today" else " now") + " so it does not bounce."
            post(
                ctx, ("gap" + sf.title + sf.due).hashCode(),
                base(ctx, CH_GUARD).setContentTitle(title).setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(open(ctx, "account:${sf.account.id}", 10)),
            )
        }
    }

    /** Salary arrived: how much to keep for bills and spending, and how much can go to savings. */
    fun payday(ctx: Context, salary: Tx, plan: PaydayPlan) {
        val id = ("payday" + salary.id).hashCode()
        val acc = plan.account.name
        val title = if (plan.move >= 1 && plan.saveTo != null) "Salary is in. Move ${Money.format(plan.move)} to ${plan.saveTo.name}"
        else if (plan.move <= -1) "Salary is in, but $acc is ${Money.format(-plan.move)} short for this month"
        else "Salary is in. Keep it all in $acc this month"
        val lines = buildList {
            for (b in plan.bills) add("${b.title.take(38)}, ${due(b.due)}: ${Money.format(b.amount ?: 0.0)}")
            if (plan.spending > 0) add("This month's budgets: ${Money.format(plan.spending)}")
            add("Keep in $acc: ${Money.format(plan.keep)}")
        }
        val text = lines.joinToString("\n")
        val b = base(ctx, CH_REMIND).setContentTitle(title).setContentText("Keep ${Money.format(plan.keep)} in $acc for ${plan.bills.size} bills and this month's budgets.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(ctx, "home", id))
        if (plan.bills.isNotEmpty()) {
            b.addAction(0, "Keep bills aside", action(ctx, ActionReceiver.RESERVE_BILLS, id + 1) {
                putExtra(ActionReceiver.TX, salary.id); putExtra(ActionReceiver.NOTIF, id)
            })
        }
        post(ctx, id, b)
    }

    /** Shown when a payment app opens while money is kept aside. */
    fun payApp(ctx: Context, appName: String, held: List<Held>) {
        val kept = held.filter { it.items.isNotEmpty() }
        if (kept.isEmpty()) return
        val best = `in`.anshul.finances.engine.Reserves.bestToUse(held)
        val all = kept.flatMap { h -> h.items.map { h to it } }
        val title = if (all.size == 1) {
            val (h, r) = all.first()
            "${Money.format(r.amount)} in ${h.account.name} is for ${r.purpose.ifBlank { "a bill" }}"
        } else {
            "${Money.format(kept.sumOf { it.reserved })} is kept aside in " + kept.joinToString(" and ") { it.account.name }
        }
        val lead = when {
            best == null -> "Nothing is free to spend right now."
            else -> "Pay from ${best.account.name}: ${Money.format(best.free)} free."
        }
        val lines = all.map { (h, r) -> "${h.account.name}: ${Money.format(r.amount)} for ${r.purpose.ifBlank { "a bill" }}" + (r.due.takeIf { it.isNotBlank() }?.let { ", ${due(it)}" } ?: "") }
        val text = lead + "\n" + lines.joinToString("\n")
        post(
            ctx, 11,
            base(ctx, CH_GUARD).setContentTitle(title).setContentText("$lead Opened $appName.")
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setOnlyAlertOnce(false)
                .setTimeoutAfter(120_000)
                .setContentIntent(open(ctx, "home", 11)),
        )
    }

    fun cancel(ctx: Context, id: Int) = NotificationManagerCompat.from(ctx).cancel(id)
}
