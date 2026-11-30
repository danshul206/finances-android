package `in`.anshul.finances

import android.app.Application
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.notify.Notifier
import `in`.anshul.finances.work.Work

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.channels(this)
        if (Prefs(this).setupDone) Work.schedule(this)
    }
}
