package `in`.anshul.finances.ui

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.data.Repo

/** Long-lived flows for the screens, created once so recomposition does not restart them. */
class AppData(ctx: Context) {
    val prefs = Prefs(ctx)
    val repo = Repo(ctx)
    private val dao = repo.dao
    val accounts = dao.accountsFlow()
    val txs = dao.txFlow()
    val checkpoints = dao.checkpointsFlow()
    val todos = dao.todosFlow()
    val budgets = dao.budgetsFlow()
    val settings = dao.settingsFlow()
    val captures = dao.capturesFlow()
    val loans = dao.loansFlow()
    val goals = dao.goalsFlow()
    val subs = dao.subsFlow()
    val reserves = dao.reservesFlow()
}

val LocalApp = staticCompositionLocalOf<AppData> { error("AppData not provided") }
