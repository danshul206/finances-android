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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.core.newId
import `in`.anshul.finances.data.Budget
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.engine.Insights
import `in`.anshul.finances.parse.Categories
import `in`.anshul.finances.ui.icons.AppIcons
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.max
import java.time.ZoneOffset

private val PLAN_TABS = listOf("To-dos", "Budgets", "Goals", "Subscriptions")

@Composable
fun PlanScreen(initialTab: Int) {
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, PLAN_TABS.size - 1)) }
    var editTodo by remember { mutableStateOf<Todo?>(null) }
    var editBudget by remember { mutableStateOf<Budget?>(null) }
    var editGoal by remember { mutableStateOf<`in`.anshul.finances.data.Goal?>(null) }
    var editSub by remember { mutableStateOf<`in`.anshul.finances.data.Sub?>(null) }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                TopAppBar(title = { Text("Plan") })
                ScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp) {
                    PLAN_TABS.forEachIndexed { i, label -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) }) }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                when (tab) {
                    0 -> editTodo = Todo(id = "", due = Dates.today().toString(), title = "")
                    1 -> editBudget = Budget(id = "", category = "", monthlyLimit = 0.0)
                    2 -> editGoal = `in`.anshul.finances.data.Goal(id = "", name = "", target = 0.0)
                    else -> editSub = `in`.anshul.finances.data.Sub(id = "", name = "", match = "", amount = 0.0)
                }
            }) { Icon(AppIcons.Add, "Add") }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when (tab) {
                0 -> TodoList(onEdit = { editTodo = it })
                1 -> BudgetList(onEdit = { editBudget = it })
                2 -> GoalList(onEdit = { editGoal = it })
                else -> SubList(onEdit = { editSub = it })
            }
        }
    }
    editTodo?.let { t -> TodoSheet(t, onDismiss = { editTodo = null }) }
    editBudget?.let { b -> BudgetDialog(b, onDismiss = { editBudget = null }) }
    editGoal?.let { g -> GoalSheet(g, onDismiss = { editGoal = null }) }
    editSub?.let { s -> SubDialog(s, onDismiss = { editSub = null }) }
}

@Composable
private fun TodoList(onEdit: (Todo) -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val todos by app.todos.collectAsState(initial = emptyList())
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val today = Dates.today()
    var showDone by rememberSaveable { mutableStateOf(false) }
    val open = todos.filter { !it.done }
    fun date(t: Todo) = runCatching { LocalDate.parse(t.due) }.getOrNull() ?: today
    val overdue = open.filter { date(it).isBefore(today) }
    val week = open.filter { !date(it).isBefore(today) && !date(it).isAfter(today.plusDays(7)) }
    val later = open.filter { date(it).isAfter(today.plusDays(7)) }
    val done = todos.filter { it.done }.sortedByDescending { it.due }

    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
        if (open.isEmpty()) item { EmptyState(AppIcons.Plan, "All clear", "Add bills, EMIs and reminders with the button below.") }
        listOf("Overdue" to overdue, "Next 7 days" to week, "Later" to later).forEach { (title, list) ->
            if (list.isNotEmpty()) {
                item(key = "t$title") { SectionTitle(title) }
                items(list, key = { it.id }) { t ->
                    TodoRow(t, accounts.firstOrNull { it.id == t.account }?.name, date(t), today, { scope.launch { app.repo.toggleTodo(t) } }) { onEdit(t) }
                }
            }
        }
        if (done.isNotEmpty()) {
            item(key = "done") {
                SectionTitle("Done (${done.size})") {
                    TextButton(onClick = { showDone = !showDone }) { Text(if (showDone) "Hide" else "Show") }
                }
            }
            if (showDone) items(done.take(50), key = { it.id }) { t ->
                TodoRow(t, accounts.firstOrNull { it.id == t.account }?.name, date(t), today, { scope.launch { app.repo.toggleTodo(t) } }) { onEdit(t) }
            }
        }
    }
}

@Composable
private fun TodoRow(t: Todo, accountName: String?, due: LocalDate, today: LocalDate, onToggle: () -> Unit, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Checkbox(checked = t.done, onCheckedChange = { onToggle() }) },
        headlineContent = {
            Text(
                t.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (t.done) TextDecoration.LineThrough else null,
                color = if (t.done) cs.onSurfaceVariant else cs.onSurface,
            )
        },
        supportingContent = {
            val parts = listOfNotNull(Dates.dueLabel(due, today), accountName, if (t.repeat == "monthly") "Every month" else null)
            Text(parts.joinToString(" · "), color = if (!t.done && due.isBefore(today)) cs.error else cs.onSurfaceVariant)
        },
        trailingContent = { t.amount?.let { Text(Money.format(it), style = MaterialTheme.typography.titleSmall) } },
    )
}

@Composable
private fun TodoSheet(initial: Todo, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    var title by remember { mutableStateOf(initial.title) }
    var amount by remember { mutableStateOf(initial.amount?.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() } ?: "") }
    var due by remember { mutableStateOf(runCatching { LocalDate.parse(initial.due) }.getOrDefault(Dates.today())) }
    var account by remember { mutableStateOf(initial.account) }
    var payFrom by remember { mutableStateOf(initial.payFrom) }
    var monthly by remember { mutableStateOf(initial.repeat == "monthly") }
    var pick by remember { mutableStateOf(false) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(
            Modifier.padding(horizontal = 24.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (initial.id.isEmpty()) "New to-do" else "Edit to-do", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("What to do") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = amount, onValueChange = { v -> amount = v.filter { it.isDigit() || it == '.' } }, label = { Text("Amount (optional)") },
                prefix = { Text("₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            AssistChip(onClick = { pick = true }, label = { Text("Due " + Dates.dayLabel(due)) }, leadingIcon = { Icon(AppIcons.Calendar, null, Modifier.size(18.dp)) })
            PickerField(
                "Account (optional)", accounts.firstOrNull { it.id == account }?.name.orEmpty(),
                listOf<`in`.anshul.finances.data.Account?>(null) + accounts.filter { !it.archived },
                { it?.name ?: "None" }, { a -> a?.let { AppIcons.account(it.type) } ?: AppIcons.Close }, { account = it?.id.orEmpty() },
            )
            PickerField(
                "Paid from (optional)", accounts.firstOrNull { it.id == payFrom }?.name.orEmpty(),
                listOf<`in`.anshul.finances.data.Account?>(null) + accounts.filter { !it.archived && (it.type == "bank" || it.type == "cash") },
                { it?.name ?: "Not set" }, { a -> a?.let { AppIcons.account(it.type) } ?: AppIcons.Close }, { payFrom = it?.id.orEmpty() },
            )
            if (payFrom.isNotBlank()) {
                Text(
                    "The evening before, you get a warning if this account cannot cover it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Repeat every month", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = monthly, onCheckedChange = { monthly = it })
            }
            Button(
                onClick = {
                    if (title.isBlank()) return@Button
                    val t = initial.copy(
                        id = initial.id.ifEmpty { newId() }, title = title.trim(), amount = Money.parse(amount),
                        due = due.toString(), account = account, payFrom = payFrom, repeat = if (monthly) "monthly" else "none",
                    )
                    scope.launch { app.repo.saveTodo(t); onDismiss() }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save") }
            if (initial.id.isNotEmpty()) {
                OutlinedButton(onClick = { scope.launch { app.repo.deleteTodo(initial); onDismiss() } }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(AppIcons.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Delete")
                }
            }
        }
    }
    if (pick) {
        val ds = rememberDatePickerState(initialSelectedDateMillis = due.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pick = false },
            confirmButton = {
                TextButton(onClick = {
                    ds.selectedDateMillis?.let { due = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pick = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pick = false }) { Text("Cancel") } },
        ) { DatePicker(state = ds) }
    }
}

@Composable
private fun BudgetList(onEdit: (Budget) -> Unit) {
    val app = LocalApp.current
    val budgets by app.budgets.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val ym = YearMonth.from(Dates.today())
    val month = remember(txs) { Insights.month(txs, ym) }
    val safe = remember(budgets, txs) { Insights.safeToSpend(budgets, txs, emptyList(), emptyList()) }
    val cs = MaterialTheme.colorScheme
    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            InfoCard(
                AppIcons.Info, "How budgets feed safe to spend",
                if (safe.hasBudgets)
                    "Everyday budgets add up to ${Money.format(safe.pool)}. ${Money.format(max(0.0, safe.left))} is left for the ${safe.daysLeft} days remaining, " +
                        "so today's share is ${Money.format(max(0.0, safe.budgetToday))}. Home shows the lower of this and what your bank balance allows."
                else
                    "Add a budget for everyday spending, like food or travel. Home will then keep your daily spending inside it. Bills and EMIs are left out.",
                cs.surfaceContainer, cs.onSurface,
            )
        }
        item { SectionTitle(Dates.month(ym)) }
        val withBudget = budgets.sortedByDescending { month.byCategory[it.category] ?: 0.0 }
        items(withBudget, key = { it.id }) { b ->
            val spent = month.byCategory[b.category] ?: 0.0
            BudgetRow(b.category, spent, b.monthlyLimit) { onEdit(b) }
        }
        val unbudgeted = month.byCategory.filterKeys { k -> budgets.none { it.category == k } }
        if (unbudgeted.isNotEmpty()) {
            item { SectionTitle("Spent without a budget") }
            items(unbudgeted.entries.sortedByDescending { it.value }.toList(), key = { "u" + it.key }) { (cat, amt) ->
                BudgetRow(cat, amt, null) { onEdit(Budget(id = "", category = cat, monthlyLimit = 0.0)) }
            }
        }
    }
}

@Composable
private fun BudgetRow(category: String, spent: Double, limit: Double?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val over = limit != null && spent > limit
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(AppIcons.category(category), cs.secondaryContainer, cs.onSecondaryContainer) },
        headlineContent = {
            Row {
                Text(category, modifier = Modifier.weight(1f))
                Text(
                    Money.format(spent) + (limit?.let { " of " + Money.format(it) } ?: ""),
                    color = if (over) cs.error else cs.onSurface, style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        supportingContent = {
            Column {
                if (limit != null && limit > 0) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (spent / limit).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp), strokeCap = StrokeCap.Round,
                        color = if (over) cs.error else if (category in Categories.FIXED) cs.secondary else cs.primary,
                        trackColor = cs.surfaceContainerHighest,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (over) "${Money.format(spent - limit)} over" else "${Money.format(limit - spent)} left" + if (category in Categories.FIXED) " · fixed cost" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text("No budget. Tap to set one.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
}

@Composable
private fun BudgetDialog(initial: Budget, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val budgets by app.budgets.collectAsState(initial = emptyList())
    var category by remember { mutableStateOf(initial.category) }
    var limit by remember { mutableStateOf(if (initial.monthlyLimit > 0) initial.monthlyLimit.toLong().toString() else "") }
    val free = Categories.SPENDING.filter { c -> c == initial.category || budgets.none { it.category == c } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id.isEmpty()) "Set a budget" else "Edit budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PickerField("Category", category, free, { it }, { AppIcons.category(it) }, { category = it })
                OutlinedTextField(
                    value = limit, onValueChange = { v -> limit = v.filter { it.isDigit() } }, label = { Text("Monthly limit") },
                    prefix = { Text("₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val v = Money.parse(limit) ?: return@Button
                if (category.isBlank()) return@Button
                scope.launch { app.repo.saveBudget(initial.copy(id = initial.id.ifEmpty { newId() }, category = category, monthlyLimit = v)); onDismiss() }
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (initial.id.isNotEmpty()) TextButton(onClick = { scope.launch { app.repo.deleteBudget(initial); onDismiss() } }) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
