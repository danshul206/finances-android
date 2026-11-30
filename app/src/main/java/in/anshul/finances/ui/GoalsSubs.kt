@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.core.newId
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Goal
import `in`.anshul.finances.data.Sub
import `in`.anshul.finances.engine.Goals
import `in`.anshul.finances.engine.SubDetector
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.roundToInt

// ---------------------------------------------------------------- Goals

@Composable
fun GoalList(onEdit: (Goal) -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val goals by app.goals.collectAsState(initial = emptyList())
    var adding by remember { mutableStateOf<Goal?>(null) }
    val cs = MaterialTheme.colorScheme
    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            InfoCard(
                AppIcons.Info, "Debts first, goals next",
                "Every rupee paid to Slice saves about 26% a year, more than any savings account pays. Keep goals going with what is left after EMIs.",
                cs.surfaceContainer, cs.onSurface,
            )
        }
        if (goals.isEmpty()) item { EmptyState(AppIcons.Spark, "No goals yet", "Add something you are saving for, like a bike, with the button below.") }
        items(goals, key = { it.id }) { g ->
            val per = Goals.perMonth(g.target, g.saved, g.targetDate)
            val progress = if (g.target > 0) (g.saved / g.target).toFloat().coerceIn(0f, 1f) else 0f
            Surface(
                color = cs.surfaceContainer, shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), onClick = { onEdit(g) },
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(if (g.done) AppIcons.Check else AppIcons.Spark, cs.tertiaryContainer, cs.onTertiaryContainer, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.name, style = MaterialTheme.typography.titleMedium)
                            Text("${Money.format(g.saved)} of ${Money.format(g.target)}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        }
                        Text("${(progress * 100).roundToInt()}%", style = MaterialTheme.typography.titleMedium, color = cs.tertiary)
                    }
                    LinearProgressIndicator(
                        progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp), strokeCap = StrokeCap.Round,
                        color = cs.tertiary, trackColor = cs.surfaceContainerHighest,
                    )
                    Text(
                        when {
                            g.done || g.saved >= g.target -> "Reached"
                            per != null -> "${Money.format(per)} a month to reach it by ${Dates.short(LocalDate.parse(g.targetDate))} ${LocalDate.parse(g.targetDate).year}"
                            else -> "Add a date to see how much to put aside each month"
                        },
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                    if (!g.done && g.saved < g.target) {
                        FilledTonalButton(onClick = { adding = g }) { Text("Add money") }
                    }
                }
            }
        }
    }
    adding?.let { g ->
        AmountDialog("Add to ${g.name}", "Amount put aside", onDismiss = { adding = null }) { v ->
            scope.launch { app.repo.saveGoal(g.copy(saved = g.saved + v, done = g.saved + v >= g.target)) }
            adding = null
        }
    }
}

@Composable
fun AmountDialog(title: String, label: String, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { v -> text = v.filter { it.isDigit() || it == '.' } }, singleLine = true,
                label = { Text(label) }, prefix = { Text("₹") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { Button(onClick = { Money.parse(text)?.let(onSave) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun GoalSheet(initial: Goal, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var target by remember { mutableStateOf(if (initial.target > 0) initial.target.roundToInt().toString() else "") }
    var saved by remember { mutableStateOf(if (initial.saved > 0) initial.saved.roundToInt().toString() else "") }
    var date by remember { mutableStateOf(initial.targetDate) }
    var note by remember { mutableStateOf(initial.note) }
    var pick by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = 24.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (initial.id.isEmpty()) "New goal" else "Edit goal", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("What for") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = target, onValueChange = { v -> target = v.filter { it.isDigit() } }, label = { Text("Target") }, prefix = { Text("₹") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = saved, onValueChange = { v -> saved = v.filter { it.isDigit() } }, label = { Text("Saved so far") }, prefix = { Text("₹") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
            AssistChip(
                onClick = { pick = true },
                label = { Text(if (date.isBlank()) "Pick a target date" else "By " + Dates.short(LocalDate.parse(date)) + " " + LocalDate.parse(date).year) },
                leadingIcon = { Icon(AppIcons.Calendar, null, Modifier.size(18.dp)) },
            )
            OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    val t = Money.parse(target) ?: return@Button
                    if (name.isBlank()) return@Button
                    val s = Money.parse(saved) ?: 0.0
                    scope.launch {
                        app.repo.saveGoal(
                            initial.copy(
                                id = initial.id.ifEmpty { newId() }, name = name.trim(), target = t, saved = s,
                                targetDate = date, note = note.trim(), done = s >= t,
                            ),
                        )
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save") }
            if (initial.id.isNotEmpty()) {
                OutlinedButton(onClick = { scope.launch { app.repo.deleteGoal(initial); onDismiss() } }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(AppIcons.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Delete")
                }
            }
        }
    }
    if (pick) {
        val initialMs = runCatching { LocalDate.parse(date) }.getOrDefault(Dates.today().plusMonths(6)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val ds = rememberDatePickerState(initialSelectedDateMillis = initialMs)
        DatePickerDialog(
            onDismissRequest = { pick = false },
            confirmButton = {
                TextButton(onClick = {
                    ds.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }
                    pick = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pick = false }) { Text("Cancel") } },
        ) { DatePicker(state = ds) }
    }
}

// ---------------------------------------------------------------- Subscriptions

@Composable
fun SubList(onEdit: (Sub) -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val subs by app.subs.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val guesses = remember(txs, subs) { SubDetector.detect(txs, subs) }
    val active = subs.filter { it.active }
    val monthly = active.sumOf { if (it.cycle == "yearly") it.amount / 12 else it.amount }
    var showOld by rememberSaveable { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val today = Dates.today()

    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Surface(color = cs.surfaceContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(Modifier.padding(20.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Each month", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        Text(Money.format(monthly), style = MaterialTheme.typography.titleLarge)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Each year", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        Text(Money.format(monthly * 12), style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
        if (guesses.isNotEmpty()) {
            item { SectionTitle("Looks like a subscription") }
            items(guesses, key = { "g" + it.key }) { g ->
                InfoCard(
                    AppIcons.Spark, "${g.name} · ${Money.format(g.amount)} a month",
                    "Paid in ${g.months} different months, last on ${Dates.short(g.lastPaid)}.",
                    cs.tertiaryContainer, cs.onTertiaryContainer,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Button(onClick = {
                            scope.launch {
                                app.repo.saveSub(
                                    Sub(
                                        id = newId(), name = g.name, match = g.key, amount = g.amount, account = g.account,
                                        nextDue = g.lastPaid.plusMonths(1).let { if (it.isBefore(today)) it.plusMonths(1) else it }.toString(),
                                    ),
                                )
                            }
                        }) { Text("Track it") }
                        TextButton(onClick = {
                            scope.launch { app.repo.saveSub(Sub(id = newId(), name = g.name, match = g.key, amount = g.amount, active = false)) }
                        }) { Text("Not a subscription") }
                    }
                }
            }
        }
        item { SectionTitle("Tracking") }
        if (active.isEmpty()) item { EmptyState(AppIcons.Play, "None yet", "Add one with the button below, or track a suggestion.") }
        items(active, key = { it.id }) { s -> SubRow(s, accounts, today) { onEdit(s) } }
        val old = subs.filter { !it.active }
        if (old.isNotEmpty()) {
            item {
                SectionTitle("Cancelled or ignored (${old.size})") {
                    TextButton(onClick = { showOld = !showOld }) { Text(if (showOld) "Hide" else "Show") }
                }
            }
            if (showOld) items(old, key = { it.id }) { s -> SubRow(s, accounts, today) { onEdit(s) } }
        }
    }
}

@Composable
private fun SubRow(s: Sub, accounts: List<Account>, today: LocalDate, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val due = runCatching { LocalDate.parse(s.nextDue) }.getOrNull()
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(AppIcons.Play, cs.secondaryContainer, cs.onSecondaryContainer) },
        headlineContent = { Text(s.name) },
        supportingContent = {
            val parts = mutableListOf<String>()
            if (s.active && due != null) parts += "Renews " + Dates.dueLabel(due, today).let { if (it == "Today" || it == "Tomorrow") it.lowercase() else it }
            accounts.firstOrNull { it.id == s.account }?.let { parts += "on " + it.name }
            if (!s.active) parts += "Not tracked"
            Text(parts.joinToString(" "))
        },
        trailingContent = {
            Text(Money.format(s.amount) + if (s.cycle == "yearly") " a year" else " a month", style = MaterialTheme.typography.titleSmall)
        },
    )
}

@Composable
fun SubDialog(initial: Sub, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    var name by remember { mutableStateOf(initial.name) }
    var match by remember { mutableStateOf(initial.match) }
    var amount by remember { mutableStateOf(if (initial.amount > 0) initial.amount.toString().removeSuffix(".0") else "") }
    var yearly by remember { mutableStateOf(initial.cycle == "yearly") }
    var due by remember { mutableStateOf(initial.nextDue) }
    var account by remember { mutableStateOf(initial.account) }
    var active by remember { mutableStateOf(initial.active) }
    var pick by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = 24.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (initial.id.isEmpty()) "New subscription" else "Edit subscription", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = match, onValueChange = { match = it }, label = { Text("Shows in messages as") }, singleLine = true,
                supportingText = { Text("Part of the shop name in bank messages, like GOOGLEPLAY. Used to move the renewal date when it is paid.") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = amount, onValueChange = { v -> amount = v.filter { it.isDigit() || it == '.' } }, label = { Text("Amount") }, prefix = { Text("₹") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !yearly, onClick = { yearly = false }, label = { Text("Monthly") })
                FilterChip(selected = yearly, onClick = { yearly = true }, label = { Text("Yearly") })
            }
            AssistChip(
                onClick = { pick = true },
                label = { Text(if (due.isBlank()) "Next renewal date" else "Renews " + Dates.dayLabel(LocalDate.parse(due))) },
                leadingIcon = { Icon(AppIcons.Calendar, null, Modifier.size(18.dp)) },
            )
            PickerField(
                "Paid from", accounts.firstOrNull { it.id == account }?.name.orEmpty(), accounts.filter { !it.archived },
                { it.name }, { AppIcons.account(it.type) }, { account = it.id },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Still subscribed", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = active, onCheckedChange = { active = it })
            }
            Button(
                onClick = {
                    val a = Money.parse(amount) ?: return@Button
                    if (name.isBlank()) return@Button
                    scope.launch {
                        app.repo.saveSub(
                            initial.copy(
                                id = initial.id.ifEmpty { newId() }, name = name.trim(), match = match.trim().ifBlank { name.trim() }.uppercase(),
                                amount = a, cycle = if (yearly) "yearly" else "monthly", nextDue = due, account = account, active = active,
                            ),
                        )
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save") }
            if (initial.id.isNotEmpty()) {
                OutlinedButton(onClick = { scope.launch { app.repo.deleteSub(initial); onDismiss() } }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(AppIcons.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Delete")
                }
            }
        }
    }
    if (pick) {
        val initialMs = runCatching { LocalDate.parse(due) }.getOrDefault(Dates.today()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val ds = rememberDatePickerState(initialSelectedDateMillis = initialMs)
        DatePickerDialog(
            onDismissRequest = { pick = false },
            confirmButton = {
                TextButton(onClick = {
                    ds.selectedDateMillis?.let { due = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }
                    pick = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pick = false }) { Text("Cancel") } },
        ) { DatePicker(state = ds) }
    }
}
