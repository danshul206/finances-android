package `in`.anshul.finances.capture

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import `in`.anshul.finances.data.AppDb
import `in`.anshul.finances.engine.Balances
import `in`.anshul.finances.engine.Reserves
import `in`.anshul.finances.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Learns only which payment app came to the front (the list is fixed in res/xml/pay_app_watch.xml and it cannot
 * read the screen). While money is kept aside for a bill, it shows which account to pay from instead.
 */
class PayAppWatcher : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val shown = HashMap<String, Long>()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val name = APPS[pkg] ?: return
        val t = SystemClock.elapsedRealtime()
        // Each screen inside the app sends an event, so one reminder per app every ten minutes.
        if (t - (shown[pkg] ?: Long.MIN_VALUE / 2) < COOLDOWN) return
        shown[pkg] = t
        scope.launch {
            val dao = AppDb.get(applicationContext).dao()
            val rs = dao.reserves()
            if (Reserves.open(rs).isEmpty()) return@launch
            val accounts = dao.accounts().filter { !it.archived }
            val held = Reserves.held(Balances.compute(accounts, dao.txs(), dao.checkpoints()).values, rs)
            Notifier.payApp(applicationContext, name, held)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val COOLDOWN = 10 * 60_000L

        val APPS = mapOf(
            "com.google.android.apps.nbu.paisa.user" to "Google Pay",
            "com.phonepe.app" to "PhonePe",
            "net.one97.paytm" to "Paytm",
            "in.org.npci.upiapp" to "BHIM",
            "com.sbi.lotusintouch" to "YONO SBI",
            "com.sbi.SBIFreedomPlus" to "YONO Lite",
            "com.dreamplug.androidapp" to "CRED",
            "indwin.c3.shareapp" to "Slice",
            "com.myairtelapp" to "Airtel Thanks",
            "com.msf.kbank.mobile" to "Kotak",
            "com.mobikwik_new" to "MobiKwik",
            "com.naviapp" to "Navi",
        )

        fun enabled(ctx: Context): Boolean {
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(ctx, PayAppWatcher::class.java)
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
