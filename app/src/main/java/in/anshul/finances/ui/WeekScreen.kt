@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.engine.Weekly
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import java.time.LocalDate

@Composable
fun WeekScreen(onBack: () -> Unit, onOpenTx: (String) -> Unit, onAccounts: () -> Unit) {
    val app = LocalApp.current
    val txs by app.txs.collectAsState(initial = emptyList())
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val thisWeek = Weekly.monday(Dates.today())
    var startText by rememberSaveable { mutableStateOf(thisWeek.toString()) }
    val start = LocalDate.parse(startText)
    val w = remember(txs, start) { Weekly.summary(txs, start) }
    val cs = MaterialTheme.colorScheme
    val money = LocalMoneyColors.current

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                title = { Text(if (start == thisWeek) "This week" else "${Dates.short(w.start)} to ${Dates.short(w.end)}") },
                actions = {
                    IconButton(onClick = { startText = start.minusDays(7).toString() }) {
                        Icon(AppIcons.Chevron, "Previous week", Modifier.graphicsLayer { rotationZ = 180f })
                    }
                    IconButton(onClick = { startText = start.plusDays(7).toString() }, enabled = start.isBefore(thisWeek)) {
                        Icon(AppIcons.Chevron, "Next week")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Surface(
                    color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Spent ${Dates.short(w.start)} to ${Dates.short(w.end)}", style = MaterialTheme.typography.labelLarge)
                        Text(Money.format(w.spent), style = MaterialTheme.typography.displaySmall)
                        val diff = w.spent - w.previousSpent
                        Text(
                            when {
                                w.previousSpent <= 0 -> "${w.payments} payments"
                                diff > 0 -> "${Money.format(diff)} more than the week before · ${w.payments} payments"
                                diff < 0 -> "${Money.format(-diff)} less than the week before · ${w.payments} payments"
                                else -> "Same as the week before"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Mini("Received", Money.format(w.income), money.positive, Modifier.weight(1f))
                    Mini(
                        "Borrowed", if (w.borrowCount == 0) "None" else Money.format(w.borrowed),
                        if (w.borrowCount == 0) money.positive else money.warning, Modifier.weight(1f),
                    )
                }
            }
            if (w.byCategory.isNotEmpty()) {
                item { SectionTitle("Where it went") }
                val top = w.byCategory.first().second
                items(w.byCategory, key = { "c" + it.first }) { (cat, amt) ->
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(`in`.anshul.finances.ui.icons.AppIcons.category(cat), cs.secondaryContainer, cs.onSecondaryContainer, 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text(cat, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(Money.format(amt), style = MaterialTheme.typography.bodyMedium)
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { (amt / top).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(4.dp),
                                strokeCap = StrokeCap.Round, trackColor = cs.surfaceContainerHighest,
                            )
                        }
                    }
                }
            }
            if (w.biggest.isNotEmpty()) {
                item { SectionTitle("Biggest payments") }
                items(w.biggest, key = { "b" + it.id }) { tx -> TxRow(tx, accounts) { onOpenTx(tx.id) } }
            }
            if (w.payments == 0) item { EmptyState(AppIcons.History, "Nothing spent", "No spending was logged this week.") }
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Sunday check: open your bank and card apps and confirm each balance. It keeps the app exact.",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                    )
                    Button(onClick = onAccounts, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Check balances") }
                }
            }
        }
    }
}

@Composable
private fun Mini(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, color = color)
        }
    }
}
