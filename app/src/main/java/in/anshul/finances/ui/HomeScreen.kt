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
import `in`.anshul.finances.engine.Held
import `in`.anshul.finances.engine.Insights
import `in`.anshul.finances.engine.Reserves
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
    onAccount: (String) -> Unit,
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
    val reserves by app.reserves.collectAsState(initial = emptyList())
    val syncing by Sync.running.collectAsState()
    val today = Dates.today()
    val salaryDay = settings.firstOrNull { it.id == "salary_day" }?.value?.toIntOrNull() ?: 5

    val states = remember(accounts, txs, cps) { Balances.compute(accounts.filter { !it.archived }, txs, cps) }
    val safe = remember(states, budgets, txs, todos, salaryDay, reserves) {
        Insights.safeToSpend(budgets, txs, states.values, todos, salaryDay, today, reserves = reserves)
    }
    val held = remember(states, reserves) { Reserves.held(states.values, reserves) }
    val upcoming = remember(todos) { Insights.upcoming(todos, 7, today) }
    val month = remember(txs) { Insights.month(txs, YearMonth.from(today)) }
    val review = remember(txs) { txs.count { it.needsReview || (it.kind == "transfer" && (it.fromAccount.isBlank() || it.toAccount.isBlank())) } }
    val charges = remember(txs) { Reserves.charges(txs, today.year) }
    val short = held.firstOrNull { it.items.isNotEmpty() && it.short >= 1 }
    // Salary in the last three days whose bills are not kept aside yet.
    val payday = remember(txs, todos, states, reserves, budgets, settings) {
        val salary = txs.firstOrNull { it.kind == "income" && it.category == "Salary" && !Dates.date(it.datetime).isBefore(today.minusDays(2)) }
        salary?.let { sal ->
            val save = settings.firstOrNull { it.id == "save_accounts" }?.value.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
            Reserves.payday(sal, todos, states.values, reserves, budgets, save, today, Insights.nextPayday(today.plusDays(1), salaryDay))
        }?.takeIf { it.bills.isNotEmpty() }
    }
    val tracking = remember(syncing) { Permissions.trackingReady(ctx) }
    var explain by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val expanded by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    val syncError = app.prefs.lastSyncError

    // Only the single most important message is shown.
    val banner: Triple<ImageVector, String, String>? = when {
        short != null -> Triple(
            AppIcons.Warning, "${short.account.name} is ${Money.format(short.short)} short",
            "It has less than the ${Money.format(short.reserved)} kept aside for ${short.items.first().purpose.ifBlank { "a bill" }}. Top it up before it is due.",
        )
        payday != null -> Triple(
            AppIcons.Shield, "Salary is in. Keep ${Money.format(payday.billTotal)} aside for ${payday.bills.size} bill" + (if (payday.bills.size > 1) "s" else ""),
            payday.bills.joinToString(", ") { it.title.take(28) } + ". Tap to keep it aside in ${payday.account.name}" +
                (if (payday.move >= 1 && payday.saveTo != null) ", then move ${Money.format(payday.move)} to ${payday.saveTo.name}." else "."),
        )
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
                item(key = "hero") { MoneyHero(held, safe, onExplain = { explain = true }, onAccount = onAccount) }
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

                if (charges.first >= 1) item(key = "charges") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), onClick = { onActivity("charges") },
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(AppIcons.Receipt, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Charges this year", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (charges.second == 1) "1 bank fee or late charge so far" else "${charges.second} bank fees and late charges so far",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AnimatedMoney(charges.first, MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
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

/**
 * The first thing on Home: free money, what it means for today, and each account with what is kept aside in it,
 * so money meant for a bill is never mistaken for spending money.
 */
@Composable
private fun MoneyHero(held: List<Held>, safe: SafeToSpend, onExplain: () -> Unit, onAccount: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val free = Reserves.freeTotal(held)
    val tight = safe.today < 1
    val container by animateColorAsState(if (free < 0) cs.errorContainer else cs.primaryContainer, tween(500), label = "hero")
    val content by animateColorAsState(if (free < 0) cs.onErrorContainer else cs.onPrimaryContainer, tween(500), label = "heroText")
    val shown = held.filter { it.balance != 0.0 || it.items.isNotEmpty() }
    Surface(
        color = container, contentColor = content, shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column {
            Column(Modifier.fillMaxWidth().clickable(onClick = onExplain).padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Your money, free to use", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Icon(AppIcons.Info, "How this is worked out", Modifier.size(18.dp))
                }
                Spacer(Modifier.height(4.dp))
                AnimatedMoney(free, MaterialTheme.typography.displayMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (tight) "Nothing more to spend today. Bills come first until salary on ${Dates.short(safe.payday)}."
                    else "Safe to spend today: ${Money.format(safe.today)}" + (if (safe.limitedBy == "cash") ", until salary on ${Dates.short(safe.payday)}" else ", within your budget"),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (shown.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(horizontal = 24.dp), color = content.copy(alpha = 0.16f))
                Column(Modifier.padding(vertical = 6.dp)) {
                    for (h in shown) HeldRow(h, content) { onAccount(h.account.id) }
                }
            }
        }
    }
}

@Composable
private fun HeldRow(h: Held, content: Color, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Icon(AppIcons.account(h.account.type), null, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(h.account.name, style = MaterialTheme.typography.titleSmall)
            for (r in h.items) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.Shield, null, Modifier.size(14.dp), tint = content.copy(alpha = 0.8f))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${Money.format(r.amount)} for ${r.purpose.ifBlank { "a bill" }}" +
                            (runCatching { java.time.LocalDate.parse(r.due) }.getOrNull()?.let { " · " + Dates.short(it) } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (h.short >= 1) {
                Text("${Money.format(h.short)} short. Top it up before the payment.", style = MaterialTheme.typography.bodySmall, color = cs.error)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            AnimatedMoney(h.free, MaterialTheme.typography.titleMedium)
            if (h.items.isNotEmpty()) Text("free of ${Money.format(h.balance)}", style = MaterialTheme.typography.labelSmall, color = content.copy(alpha = 0.75f))
        }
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
            ExplainLine("In your bank accounts and cash", safe.cash + safe.reserved)
            if (safe.reserved >= 1) ExplainLine("Kept aside for bills", -safe.reserved)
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
