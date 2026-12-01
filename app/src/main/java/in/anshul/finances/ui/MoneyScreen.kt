@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.engine.AccountState
import `in`.anshul.finances.engine.Balances
import `in`.anshul.finances.engine.DebtPlanner
import `in`.anshul.finances.engine.Reserves
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import kotlinx.coroutines.launch
import java.time.YearMonth

private val GROUPS = listOf("bank" to "Accounts", "cash" to "Accounts", "card" to "Credit cards", "loan" to "Loans", "receivable" to "Owed to you")

@Composable
fun MoneyScreen(onOpen: (String) -> Unit, onDebts: () -> Unit, onImport: () -> Unit) {
    val app = LocalApp.current
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val cps by app.checkpoints.collectAsState(initial = emptyList())
    val loans by app.loans.collectAsState(initial = emptyList())
    val reserves by app.reserves.collectAsState(initial = emptyList())
    val states = remember(accounts, txs, cps) { Balances.compute(accounts.filter { !it.archived }, txs, cps) }
    val kept = remember(reserves) { Reserves.open(reserves).groupBy { it.account }.mapValues { e -> e.value.sumOf { it.amount } } }
    val have = states.values.filter { it.account.type == "bank" || it.account.type == "cash" }.sumOf { it.balance }
    val owe = states.values.filter { it.account.type == "card" || it.account.type == "loan" }.sumOf { it.owed }
    val plan = remember(states, loans) { DebtPlanner.simulate(planDebts(states.values, loans)) }
    val cs = MaterialTheme.colorScheme

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(title = { Text("Money") }, actions = { IconButton(onClick = onImport) { Icon(AppIcons.Receipt, "Import a bank statement") } })
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Surface(color = cs.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("You have", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                            AnimatedMoney(have, MaterialTheme.typography.titleLarge)
                            val keptTotal = kept.values.sum()
                            if (keptTotal >= 1) Text("${Money.format(keptTotal)} kept aside", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.size(12.dp))
                    Surface(color = cs.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("You owe", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                            AnimatedMoney(owe, MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            if (owe > 1) item {
                Surface(
                    color = cs.secondaryContainer, contentColor = cs.onSecondaryContainer, shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), onClick = onDebts,
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(AppIcons.Calendar, null)
                        Spacer(Modifier.size(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Debt-free by ${freeBy(plan)}", style = MaterialTheme.typography.titleSmall)
                            Text("See each loan, and what paying a bit extra would save", style = MaterialTheme.typography.bodyMedium)
                        }
                        Icon(AppIcons.Chevron, null)
                    }
                }
            }
            val grouped = states.values.groupBy { s -> GROUPS.firstOrNull { it.first == s.account.type }?.second ?: "Other" }
            for (title in GROUPS.map { it.second }.distinct() + "Other") {
                val list = grouped[title] ?: continue
                item(key = "g$title") { SectionTitle(title) }
                items(list, key = { it.account.id }) { s -> AccountRow(s, kept[s.account.id] ?: 0.0, Modifier.animateItem()) { onOpen(s.account.id) } }
            }
            item {
                Text(
                    "Balances follow your bank messages. If one looks wrong, open it and tap Update balance, or import the bank's statement.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

fun balanceText(s: AccountState): String = when (s.account.type) {
    "card" -> if (s.balance < 0) Money.format(-s.balance) + " used" else if (s.balance > 0) Money.format(s.balance) + " extra paid" else "Nothing used"
    "loan" -> Money.format(-s.balance) + " left"
    else -> Money.format(s.balance)
}

@Composable
private fun AccountRow(s: AccountState, kept: Double, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val a = s.account
    ListItem(
        modifier = modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(AppIcons.account(a.type), cs.secondaryContainer, cs.onSecondaryContainer) },
        headlineContent = { Text(a.name) },
        supportingContent = {
            Text(
                when {
                    kept >= 1 -> "${Money.format(kept)} kept aside · ${Money.format(s.balance - kept)} free"
                    a.type == "card" && s.available != null -> Money.format(s.available!!) + " available"
                    a.last4.isNotBlank() -> "·· ${a.last4}"
                    else -> ""
                },
                color = if (kept >= 1 && s.balance < kept) cs.error else cs.onSurfaceVariant,
            )
        },
        trailingContent = {
            Text(balanceText(s), style = MaterialTheme.typography.titleMedium, color = if (s.balance < 0 && a.type == "bank") cs.error else cs.onSurface)
        },
    )
}

@Composable
fun AccountDetailScreen(id: String, onBack: () -> Unit, onOpenTx: (String) -> Unit, onImport: (String) -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val cps by app.checkpoints.collectAsState(initial = emptyList())
    val reserves by app.reserves.collectAsState(initial = emptyList())
    val todos by app.todos.collectAsState(initial = emptyList())
    val account = accounts.firstOrNull { it.id == id }
    val state = remember(accounts, txs, cps) { account?.let { Balances.state(it, txs, cps) } }
    val held = remember(state, reserves) { state?.let { Reserves.held(listOf(it), reserves).firstOrNull() } }
    var keepAside by remember { mutableStateOf(false) }
    val book = remember(state, txs) { state?.let { Balances.passbook(it, txs) } ?: emptyList() }
    val opening = remember(cps, id) { Balances.opening(id, cps) }
    var reconcile by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val cs = MaterialTheme.colorScheme

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                title = { Text(account?.name ?: "") },
            )
        },
    ) { padding ->
        if (account == null || state == null) return@Scaffold
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Surface(color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            when (account.type) { "card" -> "Used"; "loan" -> "Still to repay"; "receivable" -> "Still to come"; else -> "Balance" },
                            style = MaterialTheme.typography.labelLarge,
                        )
                        AnimatedMoney(
                            if (account.type == "card" || account.type == "loan") -state.balance else state.balance,
                            MaterialTheme.typography.displaySmall, paise = true,
                        )
                        val limit = account.creditLimit
                        if (account.type == "card" && limit != null && limit > 0) {
                            AnimatedBar((state.owed / limit).toFloat(), Modifier.padding(top = 6.dp), track = cs.onPrimaryContainer.copy(alpha = 0.12f), height = 8)
                            Text("${Money.format(state.available ?: 0.0)} available of ${Money.format(limit)}", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (held != null && held.items.isNotEmpty()) {
                            Text(
                                "${Money.format(held.reserved)} kept aside · ${Money.format(held.free)} free to use",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (held.short >= 1) cs.error else cs.onPrimaryContainer,
                            )
                        }
                        opening?.let {
                            Text(
                                "Counted from ${Money.format(if (account.type == "card" || account.type == "loan") -it.balance else it.balance, paise = true)} on ${Dates.short(Dates.date(it.datetime))} ${Dates.date(it.datetime).year}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(Modifier.padding(top = 8.dp)) {
                            FilledTonalButton(onClick = { reconcile = true }) { Text("Update balance") }
                            if (account.type == "bank" || account.type == "card") {
                                Spacer(Modifier.size(8.dp))
                                OutlinedButton(onClick = { onImport(account.id) }) { Text("Import statement") }
                            }
                        }
                    }
                }
            }
            if (held != null) {
                item(key = "keptTitle") {
                    SectionTitle("Kept aside") { TextButton(onClick = { keepAside = true }) { Text("Keep money aside") } }
                }
                if (held.items.isEmpty()) item(key = "keptNone") {
                    Text(
                        "Nothing kept aside. Keep money here for a bill, like an EMI, so it is not spent by mistake.",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                items(held.items, key = { "r" + it.id }) { r ->
                    ListItem(
                        modifier = Modifier.animateItem(),
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { IconBadge(AppIcons.Shield, cs.tertiaryContainer, cs.onTertiaryContainer) },
                        headlineContent = { Text(r.purpose.ifBlank { "Money kept aside" }) },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    Money.format(r.amount),
                                    runCatching { java.time.LocalDate.parse(r.due) }.getOrNull()?.let { "needed by " + Dates.short(it) },
                                    if (r.todoId.isNotBlank() || r.target.isNotBlank()) "ends when it is paid" else null,
                                ).joinToString(" · "),
                            )
                        },
                        trailingContent = { TextButton(onClick = { scope.launch { app.repo.releaseReserve(r) } }) { Text("Release") } },
                    )
                }
                if (held.short >= 1) item(key = "keptShort") {
                    Text(
                        "${account.name} is ${Money.format(held.short)} short for this. Move money in before it is due.",
                        style = MaterialTheme.typography.bodyMedium, color = cs.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)) {
                    Text("History", style = MaterialTheme.typography.titleSmall, color = cs.primary, modifier = Modifier.weight(1f))
                    Text("Balance after", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                }
            }
            if (book.isEmpty()) item { EmptyState(AppIcons.History, "No payments yet", "Payments for this account show up here.") }
            items(book, key = { it.first.id }) { (tx, after) ->
                TxRow(tx, accounts, Modifier.animateItem(), accountId = account.id, balanceAfter = after) { onOpenTx(tx.id) }
            }
        }
    }

    if (keepAside && account != null && held != null) {
        ReserveSheet(account, held.free, todos, accounts, onDismiss = { keepAside = false }) { r ->
            keepAside = false
            scope.launch {
                app.repo.saveReserve(r)
                snack.showSnackbar("${Money.format(r.amount)} kept aside for ${r.purpose}.")
            }
        }
    }

    if (reconcile && account != null && state != null) {
        ReconcileDialog(account, state, onDismiss = { reconcile = false }) { real ->
            reconcile = false
            scope.launch {
                val diff = app.repo.reconcile(account, real)
                snack.showSnackbar(
                    if (diff == 0.0) "Already matches. Nothing to change."
                    else "Updated. A correction of ${Money.format(diff, paise = true, sign = true)} is in the history.",
                )
            }
        }
    }
}

/** Asks for the figure the way the bank or card app shows it, then stores it signed. */
@Composable
fun ReconcileDialog(account: Account, state: AccountState, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    val useAvailable = account.type == "card" && account.creditLimit != null
    var text by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("used") }
    val label = when {
        account.type == "card" && mode == "available" -> "Available limit"
        account.type == "card" -> "Amount used (outstanding)"
        account.type == "loan" -> "Amount you still owe"
        account.type == "receivable" -> "Amount still to come"
        else -> "Balance in the bank app"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update ${account.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The app shows ${balanceText(state)}. Enter what your ${if (account.type == "loan") "loan app" else "bank or card app"} shows right now.")
                OutlinedTextField(
                    value = text, onValueChange = { v -> text = v.filter { it.isDigit() || it == '.' || it == ',' } },
                    label = { Text(label) }, prefix = { Text("₹") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (useAvailable) {
                    TextButton(onClick = { mode = if (mode == "used") "available" else "used" }) {
                        Text(if (mode == "used") "Enter available limit instead" else "Enter amount used instead")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val v = Money.parse(text) ?: return@Button
                val signed = when {
                    account.type == "card" && mode == "available" -> -((account.creditLimit ?: 0.0) - v)
                    account.type == "card" || account.type == "loan" -> -v
                    else -> v
                }
                onSave(Math.round(signed * 100) / 100.0)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
