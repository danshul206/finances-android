@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package `in`.anshul.finances.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.engine.Balances
import `in`.anshul.finances.engine.Insights
import `in`.anshul.finances.engine.SafeToSpend
import `in`.anshul.finances.sync.Sync
import `in`.anshul.finances.ui.icons.AppIcons
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen(
    onAdd: () -> Unit,
    onOpenTx: (String) -> Unit,
    onActivity: (String) -> Unit,
    onMoney: () -> Unit,
    onPlan: (Int) -> Unit,
    onSettings: () -> Unit,
) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val cps by app.checkpoints.collectAsState(initial = emptyList())
    val todos by app.todos.collectAsState(initial = emptyList())
    val budgets by app.budgets.collectAsState(initial = emptyList())
    val settings by app.settings.collectAsState(initial = emptyList())
    val syncing by Sync.running.collectAsState()
    val today = Dates.today()
    val salaryDay = settings.firstOrNull { it.id == "salary_day" }?.value?.toIntOrNull() ?: 5

    val states = remember(accounts, txs, cps) { Balances.compute(accounts.filter { !it.archived }, txs, cps) }
    val safe = remember(states, budgets, txs, todos, salaryDay) { Insights.safeToSpend(budgets, txs, states.values, todos, salaryDay, today) }
    val upcoming = remember(todos) { Insights.upcoming(todos, 7, today) }
    val month = remember(txs) { Insights.month(txs, YearMonth.from(today)) }
    val review = remember(txs) { txs.count { it.needsReview } }
    val inAccounts = states.values.filter { it.account.type == "bank" || it.account.type == "cash" }.sumOf { it.balance }
    val cards = states.values.filter { it.account.type == "card" }.sumOf { it.owed }
    val loans = states.values.filter { it.account.type == "loan" }.sumOf { it.owed }
    val tracking = remember(syncing) { Permissions.trackingReady(ctx) }
    var explain by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val expanded by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    val syncError = app.prefs.lastSyncError

    // Only the single most important message is shown.
    val banner: Triple<ImageVector, String, String>? = when {
        !tracking -> Triple(AppIcons.Message, "Automatic tracking is off", "Allow messages and payment notifications in Settings.")
        syncError.isNotBlank() -> Triple(AppIcons.Cloud, "Not synced with your sheet", syncError)
        review > 0 -> Triple(AppIcons.Spark, if (review == 1) "1 payment to check" else "$review payments to check", "Their category or account was a guess.")
        month.borrowCount > 1 -> Triple(AppIcons.Rupee, "${month.borrowCount} Slice borrows this month", "${Money.format(month.borrowed)} borrowed. Each one adds interest.")
        else -> null
    }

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
                    val spin = rememberInfiniteTransition(label = "sync")
                    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "angle")
                    IconButton(onClick = { scope.launch { Sync.run(ctx) } }) {
                        Icon(AppIcons.Sync, "Sync now", Modifier.rotate(if (syncing) angle else 0f))
                    }
                    IconButton(onClick = onSettings) { Icon(AppIcons.Settings, "Settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, expanded = expanded, icon = { Icon(AppIcons.Add, null) }, text = { Text("Add") })
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = syncing, onRefresh = { scope.launch { Sync.run(ctx) } }, modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 96.dp)) {
                item(key = "hero") { SafeHero(safe) { explain = true } }
                item(key = "banner") {
                    AnimatedVisibility(visible = banner != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        if (banner != null) {
                            InfoCard(
                                banner.first, banner.second, banner.third,
                                MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
                                onClick = {
                                    when {
                                        !tracking || syncError.isNotBlank() -> onSettings()
                                        review > 0 -> onActivity("review")
                                        else -> onActivity("borrow")
                                    }
                                },
                            )
                        }
                    }
                }

                item(key = "next") { SectionTitle("Up next") { TextButton(onClick = { onPlan(0) }) { Text("Plan") } } }
                if (upcoming.isEmpty()) item(key = "none") {
                    Text(
                        "Nothing due this week.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                items(upcoming.take(3), key = { "todo" + it.id }) { t ->
                    val due = runCatching { LocalDate.parse(t.due) }.getOrNull()
                    val late = due != null && due.isBefore(today)
                    ListItem(
                        modifier = Modifier.animateItem(),
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Checkbox(checked = t.done, onCheckedChange = { scope.launch { app.repo.toggleTodo(t) } }) },
                        headlineContent = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(
                                due?.let { Dates.dueLabel(it, today) } ?: t.due,
                                color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingContent = { t.amount?.let { Text(Money.format(it), style = MaterialTheme.typography.titleSmall) } },
                    )
                }

                item(key = "moneyTitle") { SectionTitle("Your money") { TextButton(onClick = onMoney) { Text("Details") } } }
                item(key = "money") {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Column {
                            MoneyLine(AppIcons.Bank, "In your accounts", inAccounts, onMoney)
                            HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            MoneyLine(AppIcons.Card, "Card bills", cards, onMoney)
                            HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            MoneyLine(AppIcons.Rupee, "Loans left", loans, onMoney)
                        }
                    }
                }

                item(key = "recentTitle") { SectionTitle("Recent") { TextButton(onClick = { onActivity("") }) { Text("See all") } } }
                if (txs.isEmpty()) item(key = "empty") {
                    EmptyState(AppIcons.History, "No payments yet", "They appear here as bank messages arrive.")
                }
                items(txs.take(5), key = { "tx" + it.id }) { tx -> TxRow(tx, accounts, Modifier.animateItem()) { onOpenTx(tx.id) } }
            }
        }
    }

    if (explain) SafeExplain(safe) { explain = false }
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
private fun SafeHero(safe: SafeToSpend, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tight = safe.today < 1
    val container by animateColorAsState(if (tight) cs.errorContainer else cs.primaryContainer, tween(500), label = "hero")
    val content by animateColorAsState(if (tight) cs.onErrorContainer else cs.onPrimaryContainer, tween(500), label = "heroText")
    Surface(
        color = container, contentColor = content, shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), onClick = onClick,
    ) {
        Column(Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Safe to spend today", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Icon(AppIcons.Info, "How this is worked out", Modifier.size(18.dp))
            }
            Spacer(Modifier.height(4.dp))
            AnimatedMoney(safe.today, MaterialTheme.typography.displayMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                if (safe.limitedBy == "cash") {
                    val left = kotlin.math.max(0.0, safe.cash - safe.billsBeforePayday)
                    "${Money.format(left)} has to last ${safe.daysToPayday} day" + (if (safe.daysToPayday > 1) "s" else "") +
                        ", until salary on ${Dates.short(safe.payday)}"
                } else {
                    "${Money.format(kotlin.math.max(0.0, safe.left))} left in this month's everyday budget"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun MoneyLine(icon: ImageVector, label: String, value: Double, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        AnimatedMoney(value, MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SafeExplain(safe: SafeToSpend, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("How today's amount is worked out", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text("Until salary", style = MaterialTheme.typography.titleSmall, color = cs.primary)
            ExplainLine("In your bank accounts and cash", safe.cash)
            for (b in safe.bills) ExplainLine("${b.title.take(40)} · ${Dates.short(LocalDate.parse(b.due))}", -(b.amount ?: 0.0))
            ExplainLine("Left until salary on ${Dates.short(safe.payday)}", kotlin.math.max(0.0, safe.cash - safe.billsBeforePayday), bold = true)
            ExplainLine("Per day, for ${safe.daysToPayday} day" + (if (safe.daysToPayday > 1) "s" else ""), safe.cashPerDay)
            if (safe.hasBudgets) {
                Spacer(Modifier.height(10.dp))
                Text("This month's everyday budget", style = MaterialTheme.typography.titleSmall, color = cs.primary)
                ExplainLine("Budgets, without bills and subscriptions", safe.pool)
                ExplainLine("Spent so far", -(safe.pool - safe.left))
                ExplainLine("Per day for the ${safe.daysLeft} days left, minus today", safe.budgetToday)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Today you can spend the lower of the two: ${Money.format(safe.today)}. Card bills and EMIs count only when they are in your to-dos with an amount.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExplainLine(label: String, value: Double, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            (if (value < 0) "−" else "") + Money.format(kotlin.math.abs(value)),
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = if (value < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}
