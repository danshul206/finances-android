package `in`.anshul.finances.data

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.util.UUID

/** Small phone-only settings: connection, app lock, sync state. */
class Prefs(context: Context) {
    private val p: SharedPreferences = context.applicationContext.getSharedPreferences("finances", Context.MODE_PRIVATE)

    var url: String
        get() = p.getString("url", "") ?: ""
        set(v) = p.edit().putString("url", v.trim()).apply()

    var token: String
        get() = p.getString("token", "") ?: ""
        set(v) = p.edit().putString("token", v).apply()

    var setupDone: Boolean
        get() = p.getBoolean("setup_done", false)
        set(v) = p.edit().putBoolean("setup_done", v).apply()

    var lockEnabled: Boolean
        get() = p.getBoolean("lock", true)
        set(v) = p.edit().putBoolean("lock", v).apply()

    /** Unlock with fingerprint as well as the PIN. */
    var biometric: Boolean
        get() = p.getBoolean("biometric", false)
        set(v) = p.edit().putBoolean("biometric", v).apply()

    /** Show dots instead of amounts on home-screen widgets. */
    var widgetHide: Boolean
        get() = p.getBoolean("widget_hide", false)
        set(v) = p.edit().putBoolean("widget_hide", v).apply()

    var notifyLogged: Boolean
        get() = p.getBoolean("notify_logged", true)
        set(v) = p.edit().putBoolean("notify_logged", v).apply()

    var dynamicColor: Boolean
        get() = p.getBoolean("dynamic_color", true)
        set(v) = p.edit().putBoolean("dynamic_color", v).apply()

    var lastSync: Long
        get() = p.getLong("last_sync", 0)
        set(v) = p.edit().putLong("last_sync", v).apply()

    var lastSyncError: String
        get() = p.getString("last_sync_error", "") ?: ""
        set(v) = p.edit().putString("last_sync_error", v).apply()

    var lastInboxScan: Long
        get() = p.getLong("last_inbox_scan", 0)
        set(v) = p.edit().putLong("last_inbox_scan", v).apply()

    var lastReconcileReminder: Long
        get() = p.getLong("last_reconcile_reminder", 0)
        set(v) = p.edit().putLong("last_reconcile_reminder", v).apply()

    val hasPin: Boolean get() = (p.getString("pin_hash", "") ?: "").isNotEmpty()

    fun setPin(pin: String) {
        val salt = UUID.randomUUID().toString()
        p.edit().putString("pin_salt", salt).putString("pin_hash", hash(salt, pin)).apply()
    }

    fun checkPin(pin: String): Boolean {
        val salt = p.getString("pin_salt", "") ?: return false
        return hash(salt, pin) == p.getString("pin_hash", "")
    }

    fun disconnect() {
        p.edit().remove("token").remove("url").putBoolean("setup_done", false).apply()
    }

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
}
