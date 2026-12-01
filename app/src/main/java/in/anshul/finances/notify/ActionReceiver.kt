package `in`.anshul.finances.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import `in`.anshul.finances.data.AppDb
import `in`.anshul.finances.data.Repo
import `in`.anshul.finances.data.Reserve
import `in`.anshul.finances.engine.Ingest
import `in`.anshul.finances.widget.Widget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Buttons on the app's notifications: where a transfer went, keeping money aside, and the payday split. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handle(ctx, intent)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(ctx: Context, intent: Intent) {
        val repo = Repo(ctx)
        val dao = AppDb.get(ctx).dao()
        val notif = intent.getIntExtra(NOTIF, 0)
        when (intent.action) {
            SIDE -> {
                val tx = repo.setTransferSide(intent.getStringExtra(TX) ?: return, intent.getStringExtra(ACCOUNT) ?: return)
                if (tx != null) Ingest.guard(ctx, dao, dao.accounts(), tx, emptyList(), live = true)
            }
            RESERVE -> {
                val account = intent.getStringExtra(ACCOUNT) ?: return
                val amount = intent.getDoubleExtra(AMOUNT, 0.0)
                val purpose = intent.getStringExtra(PURPOSE).orEmpty()
                val todo = intent.getStringExtra(TODO).orEmpty()
                if (amount <= 0) return
                if (todo.isNotBlank() && dao.reserves().any { !it.done && !it.deleted && it.todoId == todo }) return
                repo.saveReserve(
                    Reserve(
                        id = "", account = account, amount = amount, purpose = purpose,
                        target = intent.getStringExtra(TARGET).orEmpty(), todoId = todo, due = intent.getStringExtra(DUE).orEmpty(),
                    ),
                )
                Notifier.reserved(ctx, dao.accounts().firstOrNull { it.id == account }?.name ?: "the account", amount, purpose)
            }
            RESERVE_BILLS -> {
                val salary = dao.tx(intent.getStringExtra(TX) ?: return) ?: return
                val plan = Ingest.paydayPlan(dao, salary) ?: return
                val n = repo.reserveBills(plan)
                if (n > 0) Notifier.reserved(ctx, plan.account.name, plan.billTotal, if (n == 1) plan.bills.first().title else "$n bills")
            }
        }
        if (notif != 0) Notifier.cancel(ctx, notif)
        Widget.refresh(ctx)
    }

    companion object {
        const val SIDE = "in.anshul.finances.action.SIDE"
        const val RESERVE = "in.anshul.finances.action.RESERVE"
        const val RESERVE_BILLS = "in.anshul.finances.action.RESERVE_BILLS"
        const val TX = "tx"
        const val ACCOUNT = "account"
        const val AMOUNT = "amount"
        const val PURPOSE = "purpose"
        const val TARGET = "target"
        const val TODO = "todo"
        const val DUE = "due"
        const val NOTIF = "notif"
    }
}
