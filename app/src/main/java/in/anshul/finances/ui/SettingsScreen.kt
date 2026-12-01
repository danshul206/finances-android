@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.BuildConfig
import `in`.anshul.finances.capture.InboxScanner
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.data.Capture
import `in`.anshul.finances.sync.Sync
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, onCaptures: () -> Unit, onGuide: () -> Unit, onDynamicColor: (Boolean) -> Unit, onDisconnected: () -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val syncing by Sync.running.collectAsState()
    val settings by app.settings.collectAsState(initial = emptyList())
    var lock by remember { mutableStateOf(app.prefs.lockEnabled) }
    var notify by remember { mutableStateOf(app.prefs.notifyLogged) }
    var dynamic by remember { mutableStateOf(app.prefs.dynamicColor) }
    var finger by remember { mutableStateOf(app.prefs.biometric) }
    var hideWidgets by remember { mutableStateOf(app.prefs.widgetHide) }
    val resume = rememberResumeTick()
    val watching = remember(resume) { `in`.anshul.finances.capture.PayAppWatcher.enabled(ctx) }
    val canFinger = remember(resume) { Biometric.available(ctx) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val start = settings.firstOrNull { it.id == "tracking_start" }?.value?.let { Dates.fromSheet(it) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                title = { Text("Settings") },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { SectionTitle("Google Sheet") }
            item {
                Row2(
                    AppIcons.Cloud, if (syncing) "Syncing…" else "Sync now",
                    "Last synced " + Dates.ago(app.prefs.lastSync) + app.prefs.lastSyncError.let { if (it.isBlank()) "" else ". $it" },
                ) { scope.launch { val r = Sync.run(ctx); if (!r.ok) Toast.makeText(ctx, r.message, Toast.LENGTH_LONG).show() } }
            }
            item { Row2(AppIcons.Close, "Disconnect", "Removes the link and PIN from this phone. Your sheet stays as it is.") { confirmDisconnect = true } }

            item { SectionTitle("Automatic tracking") }
            item { PermissionsPanel(onSmsGranted = { scope.launch { InboxScanner.catchUp(ctx) } }) }
            item {
                Row2(AppIcons.Message, "Check messages again", "Reads bank messages since ${start?.let { Dates.short(Dates.date(it)) } ?: "tracking started"} and adds anything missed.") {
                    scope.launch {
                        app.repo.dao.forgetSkippedSms()
                        val n = if (start != null) InboxScanner.scan(ctx, start) else 0
                        Toast.makeText(ctx, if (n == 0) "Nothing new" else "Looked at $n new messages", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            item { Row2(AppIcons.History, "What the app has read", "Every message and notification it looked at, and what it did with each.", onClick = onCaptures) }

            item { SectionTitle("Notifications") }
            item {
                SwitchRow(AppIcons.Bell, "Note for each logged payment", "So you can fix the category right away.", notify) {
                    notify = it; app.prefs.notifyLogged = it
                }
            }

            item {
                Row2(
                    AppIcons.Shield, "Reminder in payment apps: " + if (watching) "on" else "off",
                    if (watching) "When you open GPay, PhonePe, Paytm, YONO, Slice or CRED while money is kept aside, you see which account to pay from."
                    else "Turn on Finances: payment app reminder in Accessibility. It only learns which payment app opened, never what is on the screen. " +
                        "If Android says it is restricted, open App info, tap the three dots, choose Allow restricted settings, then try again.",
                ) {
                    runCatching {
                        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }

            item { SectionTitle("Security and look") }
            item {
                SwitchRow(AppIcons.Lock, "Lock with PIN", "Asks for your PIN when you open the app after a minute away. Also hides the app in recent apps on Android 13 and later.", lock) {
                    lock = it; app.prefs.lockEnabled = it
                    (ctx as? android.app.Activity)?.let { a -> if (android.os.Build.VERSION.SDK_INT >= 33) a.setRecentsScreenshotEnabled(!it) }
                }
            }
            if (lock && canFinger) item {
                SwitchRow(AppIcons.Fingerprint, "Unlock with fingerprint", "Your PIN still works if the fingerprint is not read.", finger) { on ->
                    val activity = ctx as? androidx.fragment.app.FragmentActivity
                    if (!on || activity == null) {
                        finger = false; app.prefs.biometric = false
                    } else {
                        Biometric.prompt(
                            activity, "Turn on fingerprint unlock", "Touch the sensor to confirm",
                            onSuccess = { finger = true; app.prefs.biometric = true },
                            onFail = { msg -> Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() },
                        )
                    }
                }
            }
            item {
                SwitchRow(AppIcons.Widget, "Hide amounts on widgets", "Widgets show dots instead of figures, so your home screen does not give them away.", hideWidgets) {
                    hideWidgets = it; app.prefs.widgetHide = it
                    scope.launch { `in`.anshul.finances.widget.Widget.refresh(ctx) }
                }
            }
            item {
                SwitchRow(AppIcons.Spark, "Wallpaper colours", "Use your phone's Material You colours instead of Google blue.", dynamic) {
                    dynamic = it; app.prefs.dynamicColor = it; onDynamicColor(it)
                }
            }

            item { SectionTitle("Help") }
            item { Row2(AppIcons.Info, "How Finances works", "Tracking, balances, safe to spend and the weekly check.", onClick = onGuide) }
            item {
                Text(
                    "Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp),
                )
            }
        }
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect the sheet?") },
            text = { Text("Changes not yet synced will stay on this phone until you connect again.") },
            confirmButton = { TextButton(onClick = { confirmDisconnect = false; app.prefs.disconnect(); onDisconnected() }) { Text("Disconnect") } },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Row2(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
    )
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable { onChange(!checked) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
    )
}

private val STATUS = listOf(
    "" to "All", "logged" to "Logged", "merged" to "Matched", "duplicate" to "Duplicate",
    "unknown" to "Not understood", "pending" to "Waiting", "ignored" to "Skipped",
)

@Composable
fun CapturesScreen(onBack: () -> Unit, onOpenTx: (String) -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val captures by app.captures.collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<Capture?>(null) }
    val shown = captures.filter { filter.isEmpty() || it.status == filter }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                title = { Text("What the app has read") },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text(
                    "Messages stay on this phone. Only messages the app did not understand are kept in full, so you can check them.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(STATUS) { (k, label) -> FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(label) }) }
                }
            }
            if (shown.isEmpty()) item { EmptyState(AppIcons.Message, "Nothing yet", "Bank messages and payment notifications appear here.") }
            items(shown, key = { it.id }) { c ->
                val money = LocalMoneyColors.current
                val cs = MaterialTheme.colorScheme
                ListItem(
                    modifier = Modifier.clickable {
                        if (c.txId.isNotBlank() && c.status != "unknown") onOpenTx(c.txId) else open = c
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        val (bg, fg) = when (c.status) {
                            "logged", "merged" -> money.positiveContainer to money.positive
                            "unknown" -> cs.errorContainer to cs.onErrorContainer
                            "pending" -> money.warningContainer to money.warning
                            else -> cs.surfaceContainerHighest to cs.onSurfaceVariant
                        }
                        IconBadge(if (c.source == "sms") AppIcons.Message else AppIcons.Phone, bg, fg)
                    },
                    headlineContent = {
                        Text(
                            (STATUS.firstOrNull { it.first == c.status }?.second ?: c.status) + (c.amount?.let { " · " + Money.format(it) } ?: ""),
                        )
                    },
                    supportingContent = {
                        Text(
                            c.sender + " · " + Dates.dayLabel(Dates.date(c.time)) + " " + Dates.time(c.time) + if (c.summary.isNotBlank()) "\n" + c.summary else "",
                            maxLines = 3, overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
                HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
    }
    open?.let { c ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(STATUS.firstOrNull { it.first == c.status }?.second ?: c.status) },
            text = { Text(c.body.ifBlank { c.summary }) },
            confirmButton = {
                TextButton(onClick = {
                    copy(ctx, c.body.ifBlank { c.summary })
                    open = null
                }) { Text("Copy") }
            },
            dismissButton = { TextButton(onClick = { open = null }) { Text("Close") } },
        )
    }
}

private fun copy(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("message", text))
    Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
}

@Composable
fun GuideScreen(onBack: () -> Unit) {
    val sections = listOf(
        "How payments get in" to "Each bank SMS is read on your phone. The app saves the amount, the account, the shop and the time, and ignores OTPs and offers. " +
            "Payment app notifications (Slice, Samsung Wallet, CRED, UPI apps) fill the gap where SBI sends no SMS, mostly money received by UPI. " +
            "When both arrive for one payment, the app keeps one.",
        "Transfers and card bills" to "Moving money between your own accounts is not spending. When the app sees money leave SBI and the same amount arrive in Slice, it joins them into one transfer. " +
            "Card bill payments through CRED are joined the same way, up to three days apart.",
        "Categories that learn" to "When you change a category and leave Remember on, every future payment to that shop gets the same category, and older unchecked ones are fixed too.",
        "Balances" to "Each account starts from one balance on one date. After that, money in is added and money out is taken away, so every figure can be traced in the account's passbook. " +
            "Open an account in Money to see each payment with the balance right after it.",
        "When a balance looks wrong" to "Open the account and tap Update balance. Enter what your bank or card app shows. The app adds a Correction for the difference, so the balance matches straight away and you can still see what changed. " +
            "Bank messages that include the balance do the same on their own.",
        "Bank statements" to "Money, Import statement takes the Excel or CSV statement from your bank, including password-protected SBI files. Payments already in the app are matched, not doubled, and the statement's closing balance is checked. PDF statements are not supported yet.",
        "Money kept aside" to "Open an account in Money and tap Keep money aside to hold money for a bill, like an EMI. It still counts in the account's balance, but Home shows it separately and leaves it out of what is free to use. " +
            "When you move money into an account a few days before a bill, the app offers to keep it aside for you. It ends on its own when the payment goes out, even if the amount taken is a little different.",
        "Reminder in payment apps" to "With Finances: payment app reminder turned on in Accessibility, opening GPay, PhonePe, Paytm, BHIM, YONO, CRED or Slice while money is kept aside shows which account to pay from instead. " +
            "It only learns which payment app opened. It never reads the screen.",
        "Warnings before a payment" to "Set Paid from on a to-do. The evening before it is due, you get a warning if that account does not have enough, with how much to move and from where. " +
            "If you spend from money kept aside, you are told straight away how short it now is.",
        "Salary day" to "When salary arrives, you get the split: what to keep for the bills paid from that account before next payday and this month's budgets, and what can go to savings. Tap Keep bills aside to hold them in one go.",
        "Safe to spend" to "Two limits, and the lower one is shown. Cash: free money in your bank accounts (money kept aside is left out), minus card and loan payments due before payday, split over the days to payday. " +
            "Budget: what is left of your everyday budgets this month, split over the days left. Tap the card on Home to see the working.",
        "Charges" to "Home shows what bank fees and late charges have cost you this year. Tap it to see each one.",
        "Fingerprint" to "With Lock with PIN on, turn on Unlock with fingerprint in Settings. Your PIN still works as the fallback. You can also hide the amounts on your widgets.",
        "Activity and breakdown" to "Activity lists every payment by month with filters for spending, money in, bills and borrows. Breakdown compares each category with your usual month and shows where you paid most. " +
            "Places to sort lists shops still in Other: pick a category once and every payment there is fixed.",
        "Weekly check" to "On Sundays you get a reminder to compare balances with your bank and card apps.",
        "To-dos tick themselves" to "When a payment matches an open to-do (same amount, the same account if the to-do names one, within a week of the due date), it is ticked off and you get a note. Monthly to-dos get their next copy.",
        "Debt payoff" to "Money, Debt-free by shows when each loan clears at the current pace. Move the What if slider or enter a one-time amount to see the new date and the interest saved.",
        "Subscriptions and goals" to "Payments that repeat each month are suggested in Plan, Subscriptions, and remind you the day before they renew. Goals show how much to put aside each month.",
        "Widgets" to "Long-press the home screen, then Widgets, Finances. There are five: Safe to spend, Up next (the next four to-dos), Balances (free money, with what is kept aside), Debt-free date, and a quick Add button.",
        "Moves the app cannot place" to "If money moves to your own account and the message does not say which one, a notification asks. Tap the right account once and later moves from the same account go there too.",
        "Your sheet" to "Everything is copied to the Finances App Google Sheet within a minute when you are online. You can edit the sheet too; changes come back on the next sync.",
    )
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") } },
                title = { Text("How Finances works") },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(sections) { (title, body) ->
                Column(Modifier.fillMaxWidth()) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(body, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
