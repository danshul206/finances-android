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
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.data.Tx
import `in`.anshul.finances.engine.Ingest

object Notifier {
    const val CH_LOGGED = "logged"
    const val CH_REMIND = "reminders"
    const val CH_NUDGE = "nudges"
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

    fun borrowNudge(ctx: Context, tx: Tx, count: Int, total: Double) {
        val title = "Slice borrow of ${Money.format(tx.amount)} logged"
        val text = if (count <= 1) "First borrow this month. It adds to the loan you are paying off."
        else "That is $count borrows this month, ${Money.format(total)} in total. Each one adds interest to your EMI."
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
}
