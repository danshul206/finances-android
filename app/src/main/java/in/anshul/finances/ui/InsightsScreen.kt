@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.navigationBarsPadding
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.engine.Insights
import `in`.anshul.finances.engine.Place
import `in`.anshul.finances.parse.Categories
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import kotlinx.coroutines.launch
import java.time.YearMonth

/** Where the money went: categories against your usual month, the places you pay most, and places to sort. */
@Composable
fun InsightsScreen(initial: YearMonth, onBack: () -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val txs by app.txs.collectAsState(initial = emptyList())
    var monthText by rememberSaveable { mutableStateOf(initial.toString()) }
    val month = YearMonth.parse(monthText)
    var sorting by remember { mutableStateOf<Place?>(null) }
    val cs = MaterialTheme.colorScheme
    val money = LocalMoneyColors.current

    val summary = remember(txs, month) { Insights.month(txs, month) }
    val usual = remember(txs, month) { Insights.usual(txs, month) }
    val usualTotal = usual.values.sum()
    val cats = summary.byCategory.entries.sortedByDescending { it.value }
    val places = remember(txs, month) { Insights.places(txs, month).take(8) }
    val unsorted = remember(txs) { Insights.places(txs, null).filter { it.category == "Other" && it.count >= 2 }.sortedByDescending { it.count }.take(12) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                title = { Text("Breakdown") },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { MonthSwitcher(month) { monthText = it.toString() } }
            item {
                Surface(color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(24.dp)) {
                        Text("Spent", style = MaterialTheme.typography.labelLarge)
                        AnimatedMoney(summary.spent, MaterialTheme.typography.displaySmall)
                        if (usualTotal > 0) {
                            val diff = summary.spent - usualTotal
                            Text(
                                when {
                                    kotlin.math.abs(diff) < 1 -> "About the same as your usual month"
                                    diff > 0 -> "${Money.format(diff)} more than your usual month"
                                    else -> "${Money.format(-diff)} less than your usual month"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            if (cats.isNotEmpty()) {
                item { SectionTitle("By category") }
                val top = cats.first().value
                items(cats, key = { "c" + it.key }) { (cat, amt) ->
                    val u = usual[cat]
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(AppIcons.category(cat), cs.secondaryContainer, cs.onSecondaryContainer, 36.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text(cat, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                Text(Money.format(amt), style = MaterialTheme.typography.titleSmall)
                            }
                            Spacer(Modifier.height(6.dp))
                            AnimatedBar((amt / top).toFloat(), color = cs.primary)
                            if (u != null && u > 0) {
                                val d = amt - u
                                Text(
                                    if (kotlin.math.abs(d) < u * 0.1) "Usual" else if (d > 0) "${Money.format(d)} above usual" else "${Money.format(-d)} below usual",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (d > u * 0.1) cs.error else if (d < -u * 0.1) money.positive else cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (places.isNotEmpty()) {
                item { SectionTitle("Where you paid most") }
                items(places, key = { "p" + it.key }) { p -> PlaceRow(p) { sorting = p } }
            }
            if (unsorted.isNotEmpty()) {
                item { SectionTitle("Places to sort") }
                item {
                    Text(
                        "These are in Other. Tap one, pick a category, and every payment there is updated, now and in future.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
                items(unsorted, key = { "u" + it.key }) { p -> PlaceRow(p, allTime = true) { sorting = p } }
            }
            if (summary.spent == 0.0) item { EmptyState(AppIcons.History, "No spending", "Nothing was spent in this month.") }
        }
    }

    sorting?.let { p ->
        ModalBottomSheet(onDismissRequest = { sorting = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Text("Category for ${p.name}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 24.dp, bottom = 8.dp))
            LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(Categories.SPENDING) { c ->
                    ListItem(
                        modifier = Modifier.clickable {
                            sorting = null
                            scope.launch {
                                val n = app.repo.setPlaceCategory(p.key, c)
                                Toast.makeText(ctx, "$n payment" + (if (n == 1) "" else "s") + " set to $c", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { IconBadge(AppIcons.category(c), cs.secondaryContainer, cs.onSecondaryContainer, 36.dp) },
                        headlineContent = { Text(c) },
                        trailingContent = if (c == p.category) { { Icon(AppIcons.Check, null, tint = cs.primary) } } else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaceRow(p: Place, allTime: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(AppIcons.category(p.category), cs.surfaceContainerHighest, cs.onSurfaceVariant) },
        headlineContent = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("${p.category} · ${p.count} payment" + (if (p.count == 1) "" else "s") + if (allTime) " in all" else "") },
        trailingContent = { Text(Money.format(p.total), style = MaterialTheme.typography.titleSmall) },
    )
}
