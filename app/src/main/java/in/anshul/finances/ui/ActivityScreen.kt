@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package `in`.anshul.finances.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.engine.Insights
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import java.time.YearMonth

/** Month header with arrows. Slides the label in the direction of travel. */
@Composable
fun MonthSwitcher(month: YearMonth, onChange: (YearMonth) -> Unit) {
    val now = YearMonth.from(Dates.today())
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(month.minusMonths(1)) }) { Icon(AppIcons.Chevron, "Previous month", Modifier.graphicsLayer { rotationZ = 180f }) }
        AnimatedContent(
            targetState = month, modifier = Modifier.weight(1f), label = "month",
            transitionSpec = {
                val dir = if (targetState.isAfter(initialState)) 1 else -1
                (slideInHorizontally { it / 3 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 * dir } + fadeOut())
            },
        ) { m ->
            Text(
                if (m == now) "This month" else Dates.month(m), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        IconButton(onClick = { onChange(month.plusMonths(1)) }, enabled = month.isBefore(now)) { Icon(AppIcons.Chevron, "Next month") }
    }
}

private val FILTERS = listOf(
    "" to "All", "spend" to "Spending", "in" to "Money in", "moves" to "Bills and moves", "review" to "To check", "borrow" to "Borrows",
    "charges" to "Charges",
)

@Composable
fun ActivityScreen(initialFilter: String, onOpenTx: (String) -> Unit, onAdd: () -> Unit, onInsights: (YearMonth) -> Unit) {
    val app = LocalApp.current
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(Dates.today()).toString()) }
    val month = YearMonth.parse(monthText)
    val money = LocalMoneyColors.current

    val summary = remember(txs, month) { Insights.month(txs, month) }
    val shown = remember(txs, filter, query, month) {
        val q = query.trim()
        txs.filter { t ->
            val inScope = if (q.isNotEmpty() || filter == "review") true
            else if (filter == "charges") `in`.anshul.finances.core.Dates.date(t.datetime).year == month.year
            else Insights.inMonth(t, month)
            val f = when (filter) {
                "review" -> t.needsReview || (t.kind == "transfer" && (t.fromAccount.isBlank() || t.toAccount.isBlank()))
                "charges" -> t.kind != "adjustment" && (t.kind == "fee" || t.category == "Fees and charges")
                "borrow" -> t.kind == "borrow"
                "spend" -> t.kind == "expense" || t.kind == "fee"
                "in" -> t.kind == "income" || t.kind == "refund" || t.kind == "cashback"
                "moves" -> t.kind == "transfer" || t.kind == "card_payment" || t.kind == "emi" || t.kind == "adjustment"
                else -> true
            }
            inScope && f && (q.isEmpty() || t.merchant.contains(q, true) || t.category.contains(q, true) || t.note.contains(q, true) ||
                Money.format(t.amount).contains(q) || t.amount.toString().startsWith(q))
        }
    }
    val groups = remember(shown) { shown.groupBy { Dates.date(it.datetime) } }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Activity") },
                actions = { IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(if (searching) AppIcons.Close else AppIcons.Search, "Search") } },
            )
        },
        floatingActionButton = { FloatingActionButton(onClick = onAdd) { Icon(AppIcons.Add, "Add") } },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "search") {
                AnimatedVisibility(searching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text("Shop, category, note or amount") }, leadingIcon = { Icon(AppIcons.Search, null) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            if (query.isBlank()) {
                item(key = "month") { MonthSwitcher(month) { monthText = it.toString() } }
                item(key = "summary") {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Spent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                AnimatedMoney(summary.spent, MaterialTheme.typography.titleLarge)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("Came in", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                AnimatedMoney(summary.income, MaterialTheme.typography.titleLarge, color = money.positive)
                            }
                            FilledTonalButton(onClick = { onInsights(month) }) { Text("Breakdown") }
                        }
                    }
                }
            }
            item(key = "chips") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FILTERS) { (key, label) ->
                        FilterChip(selected = filter == key, onClick = { filter = if (filter == key) "" else key }, label = { Text(label) })
                    }
                }
            }
            if (shown.isEmpty()) item(key = "empty") {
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
                items(list, key = { it.id }) { tx -> TxRow(tx, accounts, Modifier.animateItem()) { onOpenTx(tx.id) } }
            }
        }
    }
}
