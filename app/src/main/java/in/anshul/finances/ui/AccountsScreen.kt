@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.engine.AccountState
import `in`.anshul.finances.engine.Balances
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import kotlinx.coroutines.launch

private val GROUPS = listOf(
    "bank" to "Money you have", "cash" to "Money you have", "card" to "Credit cards", "loan" to "Loans", "receivable" to "Owed to you",
)

@Composable
fun AccountsScreen(onOpen: (String) -> Unit, onDebts: () -> Unit) {
    val app = LocalApp.current
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val cps by app.checkpoints.collectAsState(initial = emptyList())
    val states = remember(accounts, txs, cps) { Balances.compute(accounts.filter { !it.archived }, txs, cps) }
    val cash = states.values.filter { it.account.type == "bank" || it.account.type == "cash" }.sumOf { it.balance }
    val owed = states.values.filter { it.account.type == "card" || it.account.type == "loan" }.sumOf { it.owed }
    val due = states.values.filter { it.account.type == "receivable" }.sumOf { it.balance }

    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0), topBar = { TopAppBar(title = { Text("Accounts") }) }) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Row(Modifier.padding(20.dp)) {
                        Total("You have", Money.format(cash), Modifier.weight(1f))
                        Total("You owe", Money.format(owed), Modifier.weight(1f))
                        if (due > 0) Total("Owed to you", Money.format(due), Modifier.weight(1f))
                    }
                }
            }
            item {
                InfoCard(
                    AppIcons.Calendar, "Debt payoff plan", "When each loan clears, and what paying a little extra would save.",
                    MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, onClick = onDebts,
                )
            }
            item {
                Text(
                    "Balances update from your bank messages. Each Sunday, check them against your apps so they stay exact.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            val grouped = states.values.groupBy { s -> GROUPS.firstOrNull { it.first == s.account.type }?.second ?: "Other" }
            for (title in GROUPS.map { it.second }.distinct() + "Other") {
                val list = grouped[title] ?: continue
                item(key = "g$title") { SectionTitle(title) }
                items(list, key = { it.account.id }) { s -> AccountRow(s) { onOpen(s.account.id) } }
            }
        }
    }
}

@Composable
private fun Total(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

fun balanceText(s: AccountState): String = when (s.account.type) {
    "card" -> if (s.balance < 0) Money.format(-s.balance, paise = true) + " used" else if (s.balance > 0) Money.format(s.balance, paise = true) + " extra paid" else "Nothing used"
    "loan" -> Money.format(-s.balance, paise = true) + " left"
    else -> Money.format(s.balance, paise = true)
}

@Composable
private fun AccountRow(s: AccountState, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val a = s.account
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(AppIcons.account(a.type), cs.secondaryContainer, cs.onSecondaryContainer) },
        headlineContent = { Text(a.name) },
        supportingContent = {
            val parts = mutableListOf<String>()
            if (a.last4.isNotBlank()) parts += "·· ${a.last4}"
            s.available?.let { if (a.type == "card") parts += Money.format(it) + " available" }
            parts += "checked " + (s.checkpointAt?.let { Dates.ago(it) } ?: "never")
            Text(parts.joinToString(" · "))
        },
        trailingContent = {
            Text(
                balanceText(s), style = MaterialTheme.typography.titleMedium,
                color = if (s.balance < 0 && a.type == "bank") cs.error else cs.onSurface,
            )
        },
    )
}

@Composable
fun AccountDetailScreen(id: String, onBack: () -> Unit, onOpenTx: (String) -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val cps by app.checkpoints.collectAsState(initial = emptyList())
    val account = accounts.firstOrNull { it.id == id }
    val state = remember(accounts, txs, cps) { account?.let { Balances.compute(listOf(it), txs, cps)[id] } }
    val history = remember(txs, id) { txs.filter { it.fromAccount == id || it.toAccount == id } }
    var reconcile by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    Scaffold(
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
                Surface(color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            when (account.type) { "card" -> "Used"; "loan" -> "Still to repay"; "receivable" -> "Still to come"; else -> "Balance" },
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            Money.format(if (account.type == "card" || account.type == "loan") -state.balance else state.balance, paise = true),
                            style = MaterialTheme.typography.displaySmall,
                        )
                        val limit = account.creditLimit
                        if (account.type == "card" && limit != null && limit > 0) {
                            LinearProgressIndicator(
                                progress = { (state.owed / limit).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp), strokeCap = StrokeCap.Round,
                                trackColor = cs.onPrimaryContainer.copy(alpha = 0.12f),
                            )
                            Text("${Money.format(state.available ?: 0.0)} available of ${Money.format(limit)}", style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(
                            "Last confirmed " + (state.checkpointAt?.let { Dates.ago(it) } ?: "never") +
                                if (state.txSince > 0) ", plus ${state.txSince} payment" + (if (state.txSince > 1) "s" else "") + " since" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FilledTonalButton(onClick = { reconcile = true }, modifier = Modifier.padding(top = 8.dp)) { Text("Update balance") }
                    }
                }
            }
            item { SectionTitle("History") }
            if (history.isEmpty()) item { EmptyState(AppIcons.History, "No payments yet", "Payments for this account show up here.") }
            items(history, key = { it.id }) { tx -> TxRow(tx, accounts) { onOpenTx(tx.id) } }
        }
    }

    if (reconcile && account != null && state != null) {
        ReconcileDialog(account, state, onDismiss = { reconcile = false }) { real ->
            reconcile = false
            scope.launch {
                val diff = app.repo.reconcile(account, real)
                Toast.makeText(
                    ctx,
                    if (diff == 0.0) "Matches the app" else "Saved. Difference of ${Money.format(diff, paise = true, sign = true)} adjusted",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
}

/** Asks for the figure the way the bank app shows it, then stores it signed. */
@Composable
fun ReconcileDialog(account: `in`.anshul.finances.data.Account, state: AccountState, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    val useAvailable = account.type == "card" && account.creditLimit != null
    var text by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(if (useAvailable) "used" else "balance") }
    val label = when {
        account.type == "card" && mode == "available" -> "Available limit"
        account.type == "card" -> "Amount used (outstanding)"
        account.type == "loan" -> "Amount you still owe"
        account.type == "receivable" -> "Amount still to come"
        else -> "Balance in the app"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update ${account.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The app shows ${balanceText(state)}. Enter what your ${if (account.type == "loan") "loan app" else "bank or card app"} shows now.")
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
