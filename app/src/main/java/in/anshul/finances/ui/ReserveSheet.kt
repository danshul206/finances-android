@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Reserve
import `in`.anshul.finances.data.Todo
import `in`.anshul.finances.ui.icons.AppIcons
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Keep money aside in [account] for a bill. Picking an upcoming to-do fills in the amount, name and date,
 * and the money is freed on its own when that payment goes out.
 */
@Composable
fun ReserveSheet(account: Account, free: Double, todos: List<Todo>, accounts: List<Account>, onDismiss: () -> Unit, onSave: (Reserve) -> Unit) {
    val today = Dates.today()
    val upcoming = todos.filter { t ->
        !t.done && !t.deleted && t.amount != null &&
            runCatching { LocalDate.parse(t.due) }.getOrNull()?.let { !it.isBefore(today.minusDays(1)) && !it.isAfter(today.plusDays(45)) } == true &&
            accounts.firstOrNull { it.id == t.account }?.let { it.type == "bank" || it.type == "cash" } != true
    }.sortedBy { it.due }
    var todo by remember { mutableStateOf<Todo?>(null) }
    var amount by remember { mutableStateOf("") }
    var purpose by remember { mutableStateOf("") }
    var due by remember { mutableStateOf<LocalDate?>(null) }
    var pick by remember { mutableStateOf(false) }
    val value = Money.parse(amount)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = 24.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Keep money aside in ${account.name}", style = MaterialTheme.typography.titleLarge)
            Text(
                "It stays in the account but is left out of what you can spend, and payment apps remind you to pay from somewhere else. " +
                    "${Money.format(free)} is free now.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PickerField(
                "For", todo?.title ?: if (purpose.isNotBlank()) "Something else" else "",
                listOf<Todo?>(null) + upcoming,
                { t -> t?.let { it.title + " · " + Money.format(it.amount ?: 0.0) + " · " + Dates.short(LocalDate.parse(it.due)) } ?: "Something else" },
                { t -> if (t == null) AppIcons.Edit else AppIcons.Calendar },
                { t ->
                    todo = t
                    if (t != null) {
                        purpose = t.title
                        amount = t.amount?.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() } ?: amount
                        due = runCatching { LocalDate.parse(t.due) }.getOrNull()
                    }
                },
                icon = AppIcons.Shield,
            )
            OutlinedTextField(
                value = purpose, onValueChange = { purpose = it }, label = { Text("What it is for") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = amount, onValueChange = { v -> amount = v.filter { it.isDigit() || it == '.' } }, label = { Text("Amount") },
                prefix = { Text("₹") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { if (value != null && value > free + 0.5) Text("More than is free in ${account.name}. It will show as short.") },
                modifier = Modifier.fillMaxWidth(),
            )
            AssistChip(
                onClick = { pick = true },
                label = { Text(due?.let { "Needed by " + Dates.short(it) } ?: "Add the date it is needed") },
                leadingIcon = { Icon(AppIcons.Calendar, null, Modifier.size(18.dp)) },
            )
            Button(
                enabled = value != null && value > 0 && purpose.isNotBlank(),
                onClick = {
                    val v = value ?: return@Button
                    onSave(
                        Reserve(
                            id = "", account = account.id, amount = v, purpose = purpose.trim(),
                            target = todo?.account.orEmpty(), todoId = todo?.id.orEmpty(), due = due?.toString().orEmpty(),
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Keep aside") }
        }
    }
    if (pick) {
        val start = (due ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val ds = rememberDatePickerState(initialSelectedDateMillis = start)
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
