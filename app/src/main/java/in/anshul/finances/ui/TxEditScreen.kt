@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package `in`.anshul.finances.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.core.newId
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Tx
import `in`.anshul.finances.engine.Ingest
import `in`.anshul.finances.parse.Categories
import `in`.anshul.finances.ui.icons.AppIcons
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

private val KINDS = listOf(
    "expense" to "Spent", "income" to "Received", "transfer" to "Moved", "card_payment" to "Paid a bill",
    "borrow" to "Borrowed", "emi" to "EMI", "refund" to "Refund", "fee" to "Fee", "cashback" to "Cashback",
)

@Composable
fun TxEditScreen(id: String, onDone: () -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val active = accounts.filter { !it.archived }

    var original by remember { mutableStateOf<Tx?>(null) }
    var loaded by remember { mutableStateOf(id == "new") }
    var amount by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("expense") }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(Dates.today()) }
    var time by remember { mutableStateOf(LocalTime.now(`in`.anshul.finances.core.ZONE).withSecond(0).withNano(0)) }
    var learn by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != "new") {
            val t = app.repo.dao.tx(id)
            if (t != null) {
                original = t
                amount = if (t.amount == Math.floor(t.amount)) t.amount.toLong().toString() else t.amount.toString()
                kind = t.kind; from = t.fromAccount; to = t.toAccount; merchant = t.merchant
                category = t.category; note = t.note
                val ldt = Dates.toLocal(t.datetime)
                date = ldt.toLocalDate(); time = ldt.toLocalTime()
                learn = t.source != "manual" && t.merchant.isNotBlank()
            }
            loaded = true
        }
    }
    LaunchedEffect(loaded, active.size) {
        if (loaded && id == "new" && from.isEmpty()) from = active.firstOrNull { it.type == "bank" }?.id.orEmpty()
    }

    val uses = categoriesFor(kind)
    val (fromLabel, toLabel) = labelsFor(kind)
    fun pool(types: Set<String>): List<Account> = active.filter { it.type in types }

    fun save() {
        val a = Money.parse(amount)
        error = when {
            a == null || a <= 0 -> "Enter an amount"
            fromLabel != null && from.isEmpty() -> "Choose ${fromLabel.lowercase()}"
            toLabel != null && to.isEmpty() -> "Choose ${toLabel.lowercase()}"
            from.isNotEmpty() && from == to -> "From and to must be different accounts"
            else -> ""
        }
        if (error.isNotEmpty() || a == null) return
        val f = if (fromLabel == null) "" else from
        val t = if (toLabel == null) "" else to
        val name = merchant.trim().ifBlank {
            if (kind == "transfer" || kind == "card_payment") Ingest.transferName(accounts, f, t) else ""
        }
        val tx = (original ?: Tx(id = newId(), datetime = 0, amount = 0.0, kind = kind, source = "manual")).copy(
            datetime = Dates.ms(LocalDateTime.of(date, time)), amount = a, kind = kind, fromAccount = f, toAccount = t,
            merchant = name, category = if (uses.isEmpty()) "" else category.ifBlank { if (kind == "income") "Other income" else "Other" },
            note = note.trim(),
        )
        scope.launch {
            val others = app.repo.saveTx(tx, learn && uses.isNotEmpty())
            if (others > 0) Toast.makeText(ctx, "Also set ${tx.category} on $others other payment" + (if (others > 1) "s" else ""), Toast.LENGTH_SHORT).show()
            onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onDone) { Icon(AppIcons.Close, "Close") } },
                title = { Text(if (id == "new") "Add payment" else "Edit payment") },
                actions = { TextButton(onClick = { save() }, enabled = loaded) { Text("Save") } },
            )
        },
    ) { padding ->
        if (!loaded) return@Scaffold
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = amount, onValueChange = { v -> amount = v.filter { it.isDigit() || it == '.' || it == ',' } },
                label = { Text("Amount") }, prefix = { Text("₹") }, singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Type", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                KINDS.forEach { (k, label) ->
                    FilterChip(
                        selected = kind == k,
                        onClick = {
                            kind = k
                            if (categoriesFor(k).isNotEmpty() && category !in categoriesFor(k)) category = ""
                        },
                        label = { Text(label) },
                        leadingIcon = if (kind == k) { { Icon(AppIcons.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                    )
                }
            }

            if (fromLabel != null) {
                PickerField(
                    fromLabel, accounts.firstOrNull { it.id == from }?.let(::accountLabel).orEmpty(),
                    pool(fromTypes(kind)), ::accountLabel, { AppIcons.account(it.type) }, { from = it.id }, icon = AppIcons.Out,
                )
            }
            if (toLabel != null) {
                PickerField(
                    toLabel, accounts.firstOrNull { it.id == to }?.let(::accountLabel).orEmpty(),
                    pool(toTypes(kind)), ::accountLabel, { AppIcons.account(it.type) }, { to = it.id }, icon = AppIcons.In,
                )
            }

            OutlinedTextField(
                value = merchant, onValueChange = { merchant = it }, singleLine = true,
                label = { Text(if (kind == "income") "From whom" else if (kind == "expense" || kind == "fee") "Shop or person" else "Description") },
                modifier = Modifier.fillMaxWidth(),
            )

            if (uses.isNotEmpty()) {
                Text("Category", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    uses.forEach { c ->
                        FilterChip(
                            selected = category == c, onClick = { category = c }, label = { Text(c) },
                            leadingIcon = { Icon(AppIcons.category(c), null, Modifier.size(FilterChipDefaults.IconSize)) },
                        )
                    }
                }
                if (merchant.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Remember for ${merchant.trim()}", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Future payments here get this category automatically.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = learn, onCheckedChange = { learn = it })
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { pickDate = true }, label = { Text(Dates.dayLabel(date)) }, leadingIcon = { Icon(AppIcons.Calendar, null, Modifier.size(18.dp)) })
                AssistChip(onClick = { pickTime = true }, label = { Text(Dates.time(Dates.ms(LocalDateTime.of(date, time)))) })
            }

            OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())

            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)

            original?.let { o ->
                Text(
                    when (o.source) {
                        "sms" -> "Added from a bank message"
                        "notification" -> "Added from a payment app notification"
                        "sms-import" -> "Imported from your message history"
                        else -> "Added by you"
                    } + if (o.ref.isNotBlank()) ". Reference ${o.ref}" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Save") }
            if (original != null) {
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(AppIcons.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Delete")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }
    if (pickTime) {
        val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton(onClick = { time = LocalTime.of(state.hour, state.minute); pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(state = state) },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this payment?") },
            text = { Text("It is removed from your history, balances and the sheet.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    original?.let { o -> scope.launch { app.repo.deleteTx(o); onDone() } }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private fun categoriesFor(kind: String): List<String> = when (kind) {
    "expense", "fee" -> Categories.SPENDING
    "income" -> Categories.INCOME
    else -> emptyList()
}

/** Which account fields a type needs: (from label, to label). Null means the field is hidden. */
private fun labelsFor(kind: String): Pair<String?, String?> = when (kind) {
    "expense", "fee" -> "Paid from" to null
    "income", "refund", "cashback" -> null to "Received in"
    "transfer" -> "From" to "To"
    "card_payment" -> "Paid from" to "Card or loan"
    "borrow" -> "Borrowed from" to "Into"
    "emi" -> "Paid from" to "Loan"
    else -> "From" to "To"
}

private val ALL = setOf("bank", "cash", "card", "loan", "receivable")

private fun fromTypes(kind: String): Set<String> = when (kind) {
    "borrow" -> setOf("loan", "card")
    "transfer" -> setOf("bank", "cash", "receivable")
    "card_payment", "emi" -> setOf("bank", "cash")
    else -> ALL
}

private fun toTypes(kind: String): Set<String> = when (kind) {
    "card_payment" -> setOf("card", "loan")
    "emi" -> setOf("loan", "card")
    "borrow", "transfer" -> setOf("bank", "cash", "receivable")
    else -> ALL
}
