package `in`.anshul.finances.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors

object Permissions {
    private fun granted(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    fun sms(ctx: Context) = granted(ctx, Manifest.permission.READ_SMS) && granted(ctx, Manifest.permission.RECEIVE_SMS)
    fun post(ctx: Context) = Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS)
    fun listener(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    fun battery(ctx: Context) = ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    fun trackingReady(ctx: Context) = sms(ctx) && listener(ctx)

    fun appInfo(ctx: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
    fun listenerSettings() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    @SuppressLint("BatteryLife")
    fun batterySettings(ctx: Context) = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
}

/** Bumps a counter every time the screen comes back, so permission states refresh after a trip to Settings. */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("DEPRECATION")
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

@Composable
fun PermissionsPanel(onSmsGranted: () -> Unit = {}) {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    var asked by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        asked++
        if (r[Manifest.permission.READ_SMS] == true) onSmsGranted()
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    // Read the states again whenever the screen resumes or a request returns.
    val sms = remember(tick, asked) { Permissions.sms(ctx) }
    val post = remember(tick, asked) { Permissions.post(ctx) }
    val listener = remember(tick, asked) { Permissions.listener(ctx) }
    val battery = remember(tick, asked) { Permissions.battery(ctx) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
        PermissionRow(
            AppIcons.Message, "Read bank messages", sms,
            if (asked > 0 && !sms) "Blocked. Open App info, tap the three dots at the top right, choose Allow restricted settings, then try again."
            else "Payments are read from bank SMS on this phone. Only the amount, account and shop name are saved. OTPs are ignored.",
            if (asked > 0 && !sms) "Open App info" else "Allow",
        ) {
            if (asked > 0 && !sms) ctx.startActivity(Permissions.appInfo(ctx))
            else launcher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
        }
        PermissionRow(
            AppIcons.Phone, "Read payment app notifications", listener,
            "Catches UPI money received in SBI, which SBI sends no SMS for. Only Slice, Samsung Wallet, CRED and UPI apps are read. " +
                "If the switch is greyed out, allow restricted settings in App info first.",
            "Open settings",
        ) { ctx.startActivity(Permissions.listenerSettings()) }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            PermissionRow(AppIcons.Bell, "Show notifications", post, "Reminders, payment alerts and budget warnings.", "Allow") {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        PermissionRow(
            AppIcons.Battery, "Keep running in the background", battery,
            "Samsung puts apps to sleep. Also add Finances under Settings, Battery, Background usage limits, Never sleeping apps.",
            "Allow",
        ) { runCatching { ctx.startActivity(Permissions.batterySettings(ctx)) } }
    }
}

@Composable
private fun PermissionRow(icon: ImageVector, title: String, ok: Boolean, body: String, action: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val money = LocalMoneyColors.current
    Surface(color = cs.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            IconBadge(icon, if (ok) money.positiveContainer else cs.secondaryContainer, if (ok) money.positive else cs.onSecondaryContainer)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (ok) "Done" else body, style = MaterialTheme.typography.bodyMedium,
                    color = if (ok) money.positive else cs.onSurfaceVariant,
                )
                if (!ok) {
                    FilledTonalButton(onClick = onClick, modifier = Modifier.padding(top = 8.dp)) { Text(action) }
                }
            }
            if (ok) Icon(AppIcons.Check, null, tint = money.positive)
        }
    }
}
