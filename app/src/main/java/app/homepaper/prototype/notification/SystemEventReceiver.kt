package app.homepaper.prototype.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.homepaper.prototype.widget.HomePaperWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reschedules WorkManager reminders and updates the Glance widget after
 * device reboot, package update, date change, or timezone change.
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_DATE_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    ReminderScheduler.scheduleNextChecks(context.applicationContext)
                    HomePaperWidgetUpdater.updateAll(context.applicationContext)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
