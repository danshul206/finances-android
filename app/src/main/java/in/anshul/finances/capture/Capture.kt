package `in`.anshul.finances.capture

import android.Manifest
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.now
import `in`.anshul.finances.data.AppDb
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.engine.Ingest
import `in`.anshul.finances.parse.NotificationParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** New SMS. The message is read on the phone; only the parsed amount, account and merchant leave it. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
        if (parts.isEmpty()) return
        val sender = parts[0].displayOriginatingAddress ?: parts[0].originatingAddress ?: ""
        val body = parts.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
        val time = parts[0].timestampMillis.takeIf { it > 0 } ?: now()
        val pending = goAsync()
        scope.launch {
            try {
                Ingest.sms(context.applicationContext, sender, body, time)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Reads the inbox to catch messages that arrived while the phone had the app asleep. */
object InboxScanner {
    fun canRead(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /** Scans from [since] (ms). Returns how many new messages were looked at. */
    suspend fun scan(ctx: Context, since: Long): Int {
        if (!canRead(ctx)) return 0
        var added = 0
        val rows = ArrayList<Triple<String, String, Long>>()
        runCatching {
            ctx.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} ASC",
            )?.use { c ->
                while (c.moveToNext()) rows += Triple(c.getString(0) ?: "", c.getString(1) ?: "", c.getLong(2))
            }
        }
        for ((sender, body, time) in rows) {
            if (Ingest.sms(ctx, sender, body, time, live = false)) added++
        }
        return added
    }

    /** Looks back two days from the last scan, which is cheap because seen messages are skipped. */
    suspend fun catchUp(ctx: Context): Int {
        val prefs = Prefs(ctx)
        val dao = AppDb.get(ctx).dao()
        val start = dao.settings().firstOrNull { it.id == "tracking_start" }?.value?.let { Dates.fromSheet(it) } ?: return 0
        val from = maxOf(start, prefs.lastInboxScan - 2L * 24 * 3600 * 1000)
        val n = scan(ctx, from)
        prefs.lastInboxScan = now()
        return n
    }
}

/** Payment app notifications (Slice, Samsung Wallet, CRED and UPI apps). Other apps are ignored without being read. */
class PaymentNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg !in NotificationParser.PACKAGES) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val time = sbn.postTime
        val app = applicationContext
        scope.launch { Ingest.notification(app, pkg, title, text, time) }
    }
}
