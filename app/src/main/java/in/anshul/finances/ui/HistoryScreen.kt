@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package `in`.anshul.finances.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.ui.icons.AppIcons

@Composable
fun HistoryScreen(initialFilter: String, onOpenTx: (String) -> Unit, onAdd: () -> Unit) {
    val app = LocalApp.current
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }

    val shown = remember(txs, filter, query) {
        txs.filter { t ->
            val f = when {
                filter == "review" -> t.needsReview
                filter == "borrow" -> t.kind == "borrow"
                filter == "spend" -> t.kind == "expense" || t.kind == "fee"
                filter.startsWith("acc:") -> filter.removePrefix("acc:").let { t.fromAccount == it || t.toAccount == it }
                else -> true
            }
            val q = query.trim()
            f && (q.isEmpty() || t.merchant.contains(q, true) || t.category.contains(q, true) || t.note.contains(q, true) ||
                Money.format(t.amount).contains(q) || t.amount.toString().startsWith(q))
        }
    }
    val groups = remember(shown) { shown.groupBy { Dates.date(it.datetime) } }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("History") },
                actions = { IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(if (searching) AppIcons.Close else AppIcons.Search, "Search") } },
            )
        },
        floatingActionButton = { FloatingActionButton(onClick = onAdd) { Icon(AppIcons.Add, "Add") } },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            if (searching) item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Shop, category, note or amount") },
                    leadingIcon = { Icon(AppIcons.Search, null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            item {
                val chips = listOf("" to "All", "review" to "To check", "spend" to "Spending", "borrow" to "Borrows") +
                    accounts.filter { !it.archived }.map { "acc:${it.id}" to it.name }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(chips) { (key, label) ->
                        FilterChip(selected = filter == key, onClick = { filter = if (filter == key) "" else key }, label = { Text(label) })
                    }
                }
            }
            if (shown.isEmpty()) item {
                EmptyState(AppIcons.History, "Nothing here", if (filter == "review") "Everything has been checked." else "No payments match.")
            }
            groups.forEach { (day, list) ->
                stickyHeader(key = "h$day") {
                    val out = list.filter { it.kind == "expense" || it.kind == "fee" }.sumOf { it.amount }
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
                    ) {
                        Text(Dates.dayLabel(day), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        if (out > 0) Text("Spent ${Money.format(out)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(list, key = { it.id }) { tx -> TxRow(tx, accounts) { onOpenTx(tx.id) } }
            }
        }
    }
}
