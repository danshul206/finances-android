@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.data.Repo
import `in`.anshul.finances.statement.OfficeFile
import `in`.anshul.finances.statement.PasswordNeededException
import `in`.anshul.finances.statement.Statement
import `in`.anshul.finances.statement.StatementParser
import `in`.anshul.finances.statement.WrongPasswordException
import `in`.anshul.finances.ui.icons.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun fileName(ctx: Context, uri: Uri): String =
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: "statement"

/**
 * Read a bank statement (Excel, password-protected Excel or CSV) into an account.
 * Steps: pick the account, pick the file, give the password if it has one, check the summary, add.
 */
@Composable
fun ImportScreen(preset: String, onBack: () -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    var accountId by remember { mutableStateOf(preset) }
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var name by remember { mutableStateOf("") }
    var needsPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var savePw by remember { mutableStateOf(true) }
    var statement by remember { mutableStateOf<Statement?>(null) }
    var result by remember { mutableStateOf<Repo.ImportResult?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val prefs = ctx.getSharedPreferences("finances", Context.MODE_PRIVATE)
    val cs = MaterialTheme.colorScheme

    fun read() {
        val data = bytes ?: return
        busy = true; error = ""
        scope.launch {
            try {
                val st = withContext(Dispatchers.Default) { StatementParser.parse(OfficeFile.rows(data, password.ifBlank { null })) }
                if (st.rows.isEmpty()) throw IllegalStateException("No transactions found in this file")
                statement = st
                needsPassword = false
                if (savePw && password.isNotBlank()) prefs.edit().putString("stmt_pw_$accountId", password).apply()
            } catch (e: PasswordNeededException) {
                needsPassword = true
            } catch (e: WrongPasswordException) {
                needsPassword = true; error = "That password did not open the file."
            } catch (e: Exception) {
                error = e.message ?: "Could not read this file"
            }
            busy = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                name = fileName(ctx, uri)
                statement = null; result = null
                password = prefs.getString("stmt_pw_$accountId", "") ?: ""
                read()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                title = { Text("Import a statement") },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Download the statement from your bank's app or email as Excel or CSV. Payments already in the app are matched, not added twice, " +
                    "and the balance is checked against the statement's closing balance.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            PickerField(
                "Account", accounts.firstOrNull { it.id == accountId }?.let(::accountLabel).orEmpty(), accounts.filter { !it.archived },
                ::accountLabel, { AppIcons.account(it.type) }, { accountId = it.id; statement = null; result = null }, icon = AppIcons.Bank,
            )
            OutlinedButton(
                onClick = { picker.launch(arrayOf("*/*")) }, enabled = accountId.isNotBlank() && !busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Icon(AppIcons.Receipt, null, Modifier.size(18.dp)); androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                Text(if (bytes == null) "Choose the file" else name)
            }
            if (needsPassword) {
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, singleLine = true, label = { Text("File password") },
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = savePw, onCheckedChange = { savePw = it })
                    Text("Remember it on this phone for this account", style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = { read() }, enabled = password.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Open") }
            }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp)); Text("Reading…")
            }
            if (error.isNotEmpty()) Text(error, color = cs.error, style = MaterialTheme.typography.bodyMedium)

            AnimatedContent(targetState = result to statement, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "import") { (res, st) ->
                when {
                    res != null -> Surface(color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, shape = MaterialTheme.shapes.extraLarge) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(AppIcons.Check, null)
                            Text("Done", style = MaterialTheme.typography.titleLarge)
                            Text("${res.added} new payment" + (if (res.added == 1) "" else "s") + " added, ${res.matched} already in the app.")
                            Text(
                                if (kotlin.math.abs(res.correction) < 0.01) "The balance matches the statement."
                                else "A correction of ${Money.format(res.correction, paise = true, sign = true)} was added so the balance matches the statement.",
                            )
                            Button(onClick = onBack, modifier = Modifier.padding(top = 8.dp)) { Text("Finish") }
                        }
                    }
                    st != null -> Surface(color = cs.surfaceContainer, shape = MaterialTheme.shapes.extraLarge) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Found ${st.rows.size} payments", style = MaterialTheme.typography.titleLarge)
                            val f = st.from; val t = st.to
                            if (f != null && t != null) Text("From ${Dates.short(f)} ${f.year} to ${Dates.short(t)} ${t.year}")
                            st.closing?.let { Text("Closing balance ${Money.format(it, paise = true)}") }
                            Text(
                                "Money out ${Money.format(st.rows.sumOf { it.debit })} · money in ${Money.format(st.rows.sumOf { it.credit })}",
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            )
                            Button(
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        try {
                                            result = app.repo.importStatement(accountId, st)
                                        } catch (e: Exception) {
                                            error = e.message ?: "Import failed"
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp),
                            ) { Text("Add to " + (accounts.firstOrNull { it.id == accountId }?.name ?: "account")) }
                        }
                    }
                    else -> androidx.compose.foundation.layout.Spacer(Modifier.height(1.dp))
                }
            }
        }
    }
}
