@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.engine.Balances
import `in`.anshul.finances.engine.Insights
import `in`.anshul.finances.parse.Categories
import `in`.anshul.finances.sync.Sync
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

@Composable
fun HomeScreen(
    onAdd: () -> Unit,
    onOpenTx: (String) -> Unit,
    onHistory: (String) -> Unit,
    onAccounts: () -> Unit,
    onPlan: (Int) -> Unit,
    onSettings: () -> Unit,
    onDebts: () -> Unit,
    onWeek: () -> Unit,
) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val cps by app.checkpoints.collectAsState(initial = emptyList())
    val todos by app.todos.collectAsState(initial = emptyList())
    val loans by app.loans.collectAsState(initial = emptyList())
    val budgets by app.budgets.collectAsState(initial = emptyList())
    val syncing by Sync.running.collectAsState()
    val today = Dates.today()
    val ym = YearMonth.from(today)

    val states = remember(accounts, txs, cps) { Balances.compute(accounts.filter { !it.archived }, txs, cps) }
    val safe = remember(budgets, txs) { Insights.safeToSpend(budgets, txs, today) }
    val month = remember(txs) { Insights.month(txs, ym) }
    val upcoming = remember(todos) { Insights.upcoming(todos, 7, today) }
    val review = remember(txs) { txs.count { it.needsReview } }
    val cash = states.values.filter { it.account.type == "bank" || it.account.type == "cash" }.sumOf { it.balance }
    val owed = states.values.filter { it.account.type == "card" || it.account.type == "loan" }.sumOf { it.owed }
    val plan = remember(states, loans) { `in`.anshul.finances.engine.DebtPlanner.simulate(planDebts(states.values, loans)) }
    val week = remember(txs) { `in`.anshul.finances.engine.Weekly.summary(txs, `in`.anshul.finances.engine.Weekly.monday(today)) }
    val syncError = app.prefs.lastSyncError
    val tracking = remember(syncing) { Permissions.trackingReady(ctx) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(greeting(), style = MaterialTheme.typography.titleLarge)
                        Text(
                            today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { Sync.run(ctx) } }) { Icon(AppIcons.Sync, "Sync now") }
                    IconButton(onClick = onSettings) { Icon(AppIcons.Settings, "Settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(AppIcons.Add, null) }, text = { Text("Add") })
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = syncing,
            onRefresh = { scope.launch { Sync.run(ctx) } },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                item { SafeCard(safe, onClick = { onPlan(1) }) }
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("Cash in accounts", Money.format(cash), AppIcons.Bank, Modifier.weight(1f), onAccounts)
                        StatTile("Cards and loans", Money.format(owed), AppIcons.Card, Modifier.weight(1f), onDebts)
                    }
                }
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("Spent this week", Money.format(week.spent), AppIcons.History, Modifier.weight(1f), onWeek)
                        StatTile("Debt-free by", if (owed < 1) "Done" else plan.months?.let { Dates.monthShort(ym.plusMonths((it - 1).toLong())) } ?: "Later", AppIcons.Calendar, Modifier.weight(1f), onDebts)
                    }
                }
                if (!tracking) item {
                    InfoCard(
                        AppIcons.Message, "Automatic tracking is off",
                        "Allow messages and payment notifications so payments are added for you.",
                        MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer, onClick = onSettings,
                    )
                }
                if (syncError.isNotBlank()) item {
                    InfoCard(
                        AppIcons.Cloud, "Not synced with the sheet", syncError,
                        MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface, onClick = onSettings,
                    )
                }
                if (month.borrowCount > 0) item {
                    val money = LocalMoneyColors.current
                    InfoCard(
                        AppIcons.Rupee,
                        "Borrowed ${Money.format(month.borrowed)} from Slice this month",
                        if (month.borrowCount == 1) "One borrow so far. Try to keep it the only one until salary day."
                        else "${month.borrowCount} borrows so far. Each one adds to your EMI, so waiting a few days for salary saves money.",
                        money.warningContainer, money.warning, onClick = { onHistory("borrow") },
                    )
                }
                if (review > 0) item {
                    InfoCard(
                        AppIcons.Spark, if (review == 1) "1 payment to check" else "$review payments to check",
                        "Added from messages with a guessed category or account. A quick look keeps your budgets right.",
                        MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = { onHistory("review") },
                    )
                }

                item {
                    SectionTitle("Coming up") { TextButton(onClick = { onPlan(0) }) { Text("See all") } }
                }
                if (upcoming.isEmpty()) item {
                    Text(
                        "Nothing due in the next 7 days.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                items(upcoming.take(5), key = { "todo" + it.id }) { t ->
                    val due = runCatching { LocalDate.parse(t.due) }.getOrNull()
                    val late = due != null && due.isBefore(today)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Checkbox(checked = t.done, onCheckedChange = { scope.launch { app.repo.toggleTodo(t) } }) },
                        headlineContent = { Text(t.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(
                                (due?.let { Dates.dueLabel(it, today) } ?: t.due) + (t.amount?.let { " · " + Money.format(it) } ?: ""),
                                color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }

                item { SectionTitle("${Dates.month(ym)} so far") { TextButton(onClick = { onPlan(1) }) { Text("Budgets") } } }
                item { MonthCard(month.spent, month.income, month.byCategory, budgets.associate { it.category to it.monthlyLimit }) }

                item { SectionTitle("Recent") { TextButton(onClick = { onHistory("") }) { Text("History") } } }
                if (txs.isEmpty()) item {
                    EmptyState(AppIcons.History, "No payments yet", "They appear here as messages arrive, or add one with the button below.")
                }
                items(txs.take(6), key = { "tx" + it.id }) { tx -> TxRow(tx, accounts) { onOpenTx(tx.id) } }
            }
        }
    }
}

private fun greeting(): String {
    val h = LocalTime.now(`in`.anshul.finances.core.ZONE).hour
    return when {
        h < 5 -> "Good evening"
        h < 12 -> "Good morning"
        h < 17 -> "Good afternoon"
        else -> "Good evening"
    }
}

@Composable
private fun SafeCard(safe: `in`.anshul.finances.engine.SafeToSpend, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val over = safe.today < 0
    Surface(
        color = if (over) cs.errorContainer else cs.primaryContainer,
        contentColor = if (over) cs.onErrorContainer else cs.onPrimaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        onClick = onClick,
    ) {
        Column(Modifier.padding(24.dp)) {
            Text("Safe to spend today", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            if (!safe.hasBudgets) {
                Text("Set your budgets", style = MaterialTheme.typography.headlineMedium)
                Text("Add monthly limits in Plan to get a daily figure.", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Text(Money.format(max(0.0, safe.today)), style = MaterialTheme.typography.displayMedium)
            if (over) {
                Text("${Money.format(-safe.today)} over today's share", style = MaterialTheme.typography.bodyMedium)
            } else if (safe.spentToday > 0) {
                Text("${Money.format(safe.spentToday)} spent today", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(16.dp))
            val used = if (safe.pool > 0) ((safe.pool - safe.left) / safe.pool).toFloat().coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(
                progress = { used }, modifier = Modifier.fillMaxWidth().height(8.dp), strokeCap = StrokeCap.Round,
                color = if (over) cs.error else cs.primary, trackColor = (if (over) cs.onErrorContainer else cs.onPrimaryContainer).copy(alpha = 0.12f),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                if (safe.left >= 0) "${Money.format(safe.left)} left for daily spending · ${safe.daysLeft} days to go"
                else "${Money.format(-safe.left)} over this month's daily spending plan",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = modifier, onClick = onClick) {
        Column(Modifier.padding(16.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(12.dp))
            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MonthCard(spent: Double, income: Double, byCategory: Map<String, Double>, limits: Map<String, Double>) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row {
                Column(Modifier.weight(1f)) {
                    Text("Spent", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    Text(Money.format(spent), style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.weight(1f)) {
                    Text("Income", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    Text(Money.format(income), style = MaterialTheme.typography.titleLarge, color = LocalMoneyColors.current.positive)
                }
            }
            val rows = byCategory.entries.sortedByDescending { it.value }.take(5)
            if (rows.isEmpty()) {
                Text("No spending yet this month.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            for ((cat, amt) in rows) {
                val limit = limits[cat]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(`in`.anshul.finances.ui.icons.AppIcons.category(cat), cs.secondaryContainer, cs.onSecondaryContainer, 32.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(cat, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                Money.format(amt) + (limit?.let { " of " + Money.short(it) } ?: ""),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (limit != null && amt > limit) cs.error else cs.onSurface,
                            )
                        }
                        if (limit != null && limit > 0) {
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { (amt / limit).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(4.dp), strokeCap = StrokeCap.Round,
                                color = if (amt > limit) cs.error else if (cat in Categories.FIXED) cs.secondary else cs.primary,
                                trackColor = cs.surfaceContainerHighest,
                            )
                        }
                    }
                }
            }
        }
    }
}
