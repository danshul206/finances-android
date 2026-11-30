@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package `in`.anshul.finances.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Loan
import `in`.anshul.finances.engine.Balances
import `in`.anshul.finances.engine.Debt
import `in`.anshul.finances.engine.DebtPlanner
import `in`.anshul.finances.engine.Plan
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import kotlinx.coroutines.launch
import java.time.YearMonth
import kotlin.math.roundToInt

/** Builds planner input for today: a loan whose EMI day has passed is treated as paid for this month. */
fun planDebts(states: Collection<`in`.anshul.finances.engine.AccountState>, loans: List<Loan>): List<Debt> {
    val today = Dates.today()
    val month = YearMonth.from(today)
    return DebtPlanner.debts(states, loans, month).map { d ->
        val loan = loans.firstOrNull { it.id == d.id }
        val paid = loan != null && today.dayOfMonth > loan.emiDay
        if (!paid) d else d.copy(payments = { m -> if (m == 0) 0.0 else d.payments(m) })
    }
}

fun freeBy(plan: Plan): String = plan.months?.let { Dates.month(YearMonth.from(Dates.today()).plusMonths((it - 1).toLong())) } ?: "not within 20 years"

@Composable
fun DebtsScreen(onBack: () -> Unit, onOpenAccount: (String) -> Unit) {
    val app = LocalApp.current
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val txs by app.txs.collectAsState(initial = emptyList())
    val cps by app.checkpoints.collectAsState(initial = emptyList())
    val loans by app.loans.collectAsState(initial = emptyList())
    var extra by rememberSaveable { mutableFloatStateOf(0f) }
    var lump by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    var edit by remember { mutableStateOf<Account?>(null) }
    val cs = MaterialTheme.colorScheme
    val money = LocalMoneyColors.current

    val states = remember(accounts, txs, cps) { Balances.compute(accounts.filter { !it.archived }, txs, cps) }
    val debts = remember(states, loans) { planDebts(states.values, loans) }
    val base = remember(debts) { DebtPlanner.simulate(debts) }
    val lumpValue = Money.parse(lump) ?: 0.0
    val whatIf = remember(debts, extra, lumpValue, target) {
        DebtPlanner.simulate(debts, extra.toDouble(), lumpValue, target.ifBlank { null })
    }
    val owedNow = debts.sumOf { it.owed }
    val openingOwed = remember(cps, debts) {
        debts.sumOf { d -> -(cps.filter { it.account == d.id && it.source == "opening" }.maxByOrNull { it.datetime }?.balance ?: -d.owed) }
    }
    val changed = extra > 0 || lumpValue > 0

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                title = { Text("Debt payoff") },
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
                        Text("Debt-free by", style = MaterialTheme.typography.labelLarge)
                        Text(freeBy(base), style = MaterialTheme.typography.displaySmall)
                        Text(
                            "${Money.format(owedNow)} owed now. About ${Money.format(base.interest)} of interest still to pay at the current pace.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (openingOwed > owedNow + 1) {
                            val paid = openingOwed - owedNow
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { (paid / openingOwed).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(8.dp), strokeCap = StrokeCap.Round,
                                trackColor = cs.onPrimaryContainer.copy(alpha = 0.12f),
                            )
                            Text("${Money.format(paid)} paid off since tracking started", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            item { SectionTitle("What if") }
            item {
                Surface(color = cs.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Extra each month", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(Money.format(extra.toDouble()), style = MaterialTheme.typography.titleMedium, color = cs.primary)
                        }
                        Slider(value = extra, onValueChange = { extra = (it / 500f).roundToInt() * 500f }, valueRange = 0f..20000f, steps = 39)
                        OutlinedTextField(
                            value = lump, onValueChange = { v -> lump = v.filter { it.isDigit() } }, singleLine = true,
                            label = { Text("One-time payment now") }, prefix = { Text("₹") },
                            supportingText = { Text("For example the friend's phone money when it comes in.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                        )
                        Text("Put the extra towards", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = target.isBlank(), onClick = { target = "" }, label = { Text("Highest interest first") })
                            debts.filter { it.hasDetails }.forEach { d ->
                                FilterChip(selected = target == d.id, onClick = { target = d.id }, label = { Text(d.name) })
                            }
                        }
                        if (changed) {
                            val months = (base.months ?: 0) - (whatIf.months ?: 0)
                            val saved = base.interest - whatIf.interest
                            Surface(color = money.positiveContainer, contentColor = money.positive, shape = MaterialTheme.shapes.medium) {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    Text("Debt-free by ${freeBy(whatIf)}", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        (if (months > 0) "$months month" + (if (months > 1) "s" else "") + " sooner, " else "Same finish date, ") +
                                            "${Money.format(saved)} less interest.",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                        DebtChart(base, if (changed) whatIf else null)
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Legend(cs.outline, "Current pace")
                            if (changed) Legend(cs.primary, "With the extra")
                        }
                    }
                }
            }

            item { SectionTitle("Your debts") }
            items(debts, key = { it.id }) { d ->
                val loan = loans.firstOrNull { it.id == d.id }
                val b = base.outcomes[d.id]
                val w = whatIf.outcomes[d.id]
                val month0 = YearMonth.from(Dates.today())
                fun label(m: Int?) = m?.let { Dates.month(month0.plusMonths((it - 1).toLong())) } ?: "later"
                ListItem(
                    modifier = Modifier.clickable { edit = accounts.firstOrNull { it.id == d.id } },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { IconBadge(AppIcons.account(accounts.firstOrNull { it.id == d.id }?.type ?: "loan"), cs.secondaryContainer, cs.onSecondaryContainer) },
                    headlineContent = {
                        Row {
                            Text(d.name, modifier = Modifier.weight(1f))
                            Text(Money.format(d.owed), style = MaterialTheme.typography.titleMedium)
                        }
                    },
                    supportingContent = {
                        val parts = mutableListOf<String>()
                        if (loan != null) {
                            if (loan.rate > 0) parts += "${trimRate(loan.rate)}% a year"
                            val next = d.payments(if (d.payments(0) == 0.0) 1 else 0)
                            if (next > 0 && next < Double.MAX_VALUE) parts += Money.format(next) + " next"
                        } else {
                            parts += "Paid in full each bill"
                        }
                        parts += "clear by " + label(b?.months) + if (changed && w?.months != b?.months) " → " + label(w?.months) else ""
                        Text(parts.joinToString(" · "))
                    },
                )
            }
            item {
                Text(
                    "Estimates. Interest is worked out monthly from the rates in your sheet. Tap a debt to change its rate or monthly payment. " +
                        "Slice's rate is estimated from its repayment schedule, so check it in the Slice app.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp),
                )
            }
        }
    }

    edit?.let { a -> LoanDialog(a, loans.firstOrNull { it.id == a.id }, onDismiss = { edit = null }, onOpenAccount = { edit = null; onOpenAccount(a.id) }) }
}

private fun trimRate(r: Double) = if (r == Math.floor(r)) r.toLong().toString() else "%.1f".format(r)

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Total owed month by month. */
@Composable
private fun DebtChart(base: Plan, alt: Plan?) {
    val baseColor = MaterialTheme.colorScheme.outline
    val altColor = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(140.dp).padding(vertical = 8.dp)) {
        val months = maxOf(base.curve.size, alt?.curve?.size ?: 0).coerceAtLeast(2) - 1
        val top = (base.curve.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        for (i in 0..2) {
            val y = size.height * i / 2f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        fun path(c: List<Double>): Path = Path().apply {
            c.forEachIndexed { i, v ->
                val x = size.width * i / months
                val y = size.height * (1f - (v / top).toFloat())
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(path(base.curve), baseColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
        if (alt != null) drawPath(path(alt.curve), altColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun LoanDialog(account: Account, loan: Loan?, onDismiss: () -> Unit, onOpenAccount: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val l = loan ?: Loan(id = account.id, balanceIs = if (account.type == "card") "principal" else "principal")
    var rate by remember { mutableStateOf(if (l.rate > 0) trimRate(l.rate) else "") }
    var emi by remember { mutableStateOf(if (l.emi > 0) l.emi.roundToInt().toString() else "") }
    var day by remember { mutableStateOf(l.emiDay.toString()) }
    var useSchedule by remember { mutableStateOf(l.schedule.isNotBlank()) }
    val count = DebtPlanner.parseSchedule(l.schedule).size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(account.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = rate, onValueChange = { v -> rate = v.filter { it.isDigit() || it == '.' } }, singleLine = true,
                    label = { Text("Interest rate, % a year") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = emi, onValueChange = { v -> emi = v.filter { it.isDigit() } }, singleLine = true, enabled = !useSchedule,
                    label = { Text("Monthly payment") }, prefix = { Text("₹") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = day, onValueChange = { v -> day = v.filter { it.isDigit() }.take(2) }, singleLine = true,
                    label = { Text("Paid on day of month") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (count > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (useSchedule) "Following the $count-payment schedule in your sheet" else "Schedule ignored, using the monthly payment",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { useSchedule = !useSchedule }) { Text(if (useSchedule) "Use payment" else "Use schedule") }
                    }
                }
                TextButton(onClick = onOpenAccount) { Text("Update the balance owed") }
            }
        },
        confirmButton = {
            Button(onClick = {
                scope.launch {
                    app.repo.saveLoan(
                        l.copy(
                            rate = rate.toDoubleOrNull() ?: 0.0, emi = emi.toDoubleOrNull() ?: 0.0,
                            emiDay = day.toIntOrNull()?.coerceIn(1, 31) ?: 5,
                            schedule = if (useSchedule) l.schedule else "",
                        ),
                    )
                    onDismiss()
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
