package `in`.anshul.finances.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.capture.InboxScanner
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.sync.Api
import `in`.anshul.finances.sync.Sync
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.work.Work
import kotlinx.coroutines.launch

@Composable
fun SetupFlow(onDone: () -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(if (app.prefs.token.isNotBlank()) 3 else 0) }
    var url by remember { mutableStateOf(app.prefs.url) }
    var pinSet by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val cs = MaterialTheme.colorScheme

    when (step) {
        0 -> Intro(
            AppIcons.Wallet, "Finances",
            "Your payments, tracked from bank messages and kept in your Google Sheet. Let's connect the sheet first.",
            "Start",
        ) { step = 1 }

        1 -> Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            IconBadge(AppIcons.Cloud, cs.primaryContainer, cs.onPrimaryContainer, 56.dp)
            Text("Connect your sheet", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Open the Finances App sheet, then Extensions, Apps Script. Paste the script, choose Deploy, New deployment, Web app, " +
                    "set Who has access to Anyone, and copy the web app link here.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            OutlinedTextField(
                value = url, onValueChange = { url = it.trim(); error = "" }, label = { Text("Web app link") },
                placeholder = { Text("https://script.google.com/macros/s/…/exec") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
            )
            if (error.isNotEmpty()) Text(error, color = cs.error, style = MaterialTheme.typography.bodyMedium)
            Button(
                enabled = !busy && url.startsWith("https://"),
                onClick = {
                    busy = true; error = ""
                    scope.launch {
                        try {
                            pinSet = Api.status(url).optBoolean("pinSet")
                            app.prefs.url = url
                            step = 2
                        } catch (e: Exception) {
                            error = e.message ?: "Could not reach the sheet"
                        }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp) else Text("Connect") }
        }

        2 -> key(attempt) {
            val creating = !pinSet
            PinPad(
                title = when { !creating -> "Enter your PIN"; firstPin.isEmpty() -> "Create a PIN"; else -> "Enter it again" },
                subtitle = if (creating) "4 digits. It protects the sheet link and locks the app." else "The PIN you set for the sheet.",
                error = error,
            ) { pin ->
                if (creating && firstPin.isEmpty()) {
                    firstPin = pin; error = ""; attempt++; return@PinPad true
                }
                if (creating && pin != firstPin) {
                    firstPin = ""; error = "PINs did not match. Start again."; attempt++; return@PinPad false
                }
                busy = true
                scope.launch {
                    try {
                        val token = if (creating) Api.setupPin(app.prefs.url, pin) else Api.login(app.prefs.url, pin)
                        app.prefs.token = token
                        app.prefs.setPin(pin)
                        error = ""
                        step = 3
                    } catch (e: Exception) {
                        error = e.message ?: "Could not log in"
                        firstPin = ""
                        attempt++
                    }
                    busy = false
                }
                true
            }
        }

        3 -> {
            LaunchedEffect(Unit) {
                val r = Sync.run(ctx)
                if (r.ok) step = 4 else { error = r.message; if (r.authError) step = 2 else step = 1 }
            }
            Column(
                Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(20.dp))
                Text("Bringing in your accounts and history", style = MaterialTheme.typography.titleMedium)
            }
        }

        4 -> Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.height(32.dp))
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBadge(AppIcons.Message, cs.primaryContainer, cs.onPrimaryContainer, 56.dp)
                Text("Turn on automatic tracking", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "On Samsung, sideloaded apps need one extra step for messages and notifications: App info, the three dots at the top right, Allow restricted settings.",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                )
            }
            PermissionsPanel()
            Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { step = 5 }) { Text("Skip for now") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { step = 5 }) { Text("Continue") }
            }
        }

        5 -> OpeningBalances { step = 6 }

        else -> Intro(
            AppIcons.Check, "All set",
            "From 1 December, payments from your bank messages are added on their own. You get a note for each one, and can change anything from History.",
            "Open Finances",
        ) {
            app.prefs.setupDone = true
            Work.schedule(ctx)
            scope.launch { InboxScanner.catchUp(ctx) }
            onDone()
        }
    }
}

@Composable
private fun Intro(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, action: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
        IconBadge(icon, cs.primaryContainer, cs.onPrimaryContainer, 72.dp)
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(12.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(32.dp))
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(action) }
    }
}

/** Balances at the moment tracking starts. Cards and loans are entered as amounts owed. */
@Composable
private fun OpeningBalances(onDone: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val accounts by app.accounts.collectAsState(initial = emptyList())
    val cps by app.checkpoints.collectAsState(initial = emptyList())
    val settings by app.settings.collectAsState(initial = emptyList())
    val start = settings.firstOrNull { it.id == "tracking_start" }?.value?.let { Dates.fromSheet(it) } ?: Dates.startOfDay(Dates.today())
    val values = remember { mutableStateMapOf<String, String>() }
    val active = accounts.filter { !it.archived }
    LaunchedEffect(active.size, cps.size) {
        for (a in active) if (a.id !in values) {
            val v = cps.filter { it.account == a.id && it.source == "opening" }.maxByOrNull { it.datetime }?.balance ?: 0.0
            val shown = if (a.type == "card" || a.type == "loan") -v else v
            values[a.id] = if (shown == Math.floor(shown)) shown.toLong().toString() else shown.toString()
        }
    }
    val cs = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize().systemBarsPadding().imePadding(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBadge(AppIcons.Bank, cs.primaryContainer, cs.onPrimaryContainer, 56.dp)
                Text("Starting balances", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "What each account held when tracking starts (${Dates.short(Dates.date(start))}). These came from your old sheet. " +
                        "Cards and loans are the amount you owe.",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                )
            }
        }
        items(active, key = { it.id }) { a ->
            OutlinedTextField(
                value = values[a.id] ?: "", onValueChange = { v -> values[a.id] = v.filter { it.isDigit() || it == '.' || it == '-' } },
                label = { Text(a.name + when (a.type) { "card" -> " (used)"; "loan" -> " (owed)"; else -> "" }) },
                prefix = { Text("₹") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Button(
                onClick = {
                    scope.launch {
                        for (a in active) {
                            val entered = Money.parse(values[a.id] ?: "") ?: continue
                            val signed = if (a.type == "card" || a.type == "loan") -entered else entered
                            val old = cps.filter { it.account == a.id && it.source == "opening" }.maxByOrNull { it.datetime }?.balance
                            if (old == null || Math.abs(old - signed) > 0.004) app.repo.setOpening(a.id, signed, start)
                        }
                        onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save balances") }
        }
    }
}
