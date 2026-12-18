package app.homepaper.prototype.notification

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.homepaper.prototype.data.local.HomePaperDatabase
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.ScheduleDateCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Schedules local reminders and daily widget refreshes using WorkManager only.
 * Does NOT require SCHEDULE_EXACT_ALARM permission and never crashes when exact alarms are unavailable.
 */
object ReminderScheduler {
    private const val PERIODIC_WORK_NAME = "homepaper_periodic_reminder_check"
    private const val NEXT_TRIGGER_WORK_NAME = "homepaper_next_reminder_trigger"
    private const val MIDNIGHT_WIDGET_WORK_NAME = "homepaper_midnight_widget_refresh"

    suspend fun scheduleNextChecks(context: Context) = withContext(Dispatchers.IO) {
        val workManager = WorkManager.getInstance(context.applicationContext)

        // 1. Periodic safety net (every 6 hours)
        val periodic = PeriodicWorkRequestBuilder<ReminderWorker>(6, TimeUnit.HOURS).build()
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic,
        )

        // 2. Schedule a midnight+5min refresh so the Glance widget rolls over when the date changes
        val midnightDelayMs = computeDelayToNextMidnightPlusFiveMin()
        val midnightWork = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(midnightDelayMs, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(
            MIDNIGHT_WIDGET_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            midnightWork,
        )

        // 3. Find the earliest upcoming notification timestamp across all confirmed enabled rules
        val dao = HomePaperDatabase.getInstance(context.applicationContext).dao()
        val rules = dao.getConfirmedRulesOnce().filter { it.enabled }
        val exceptionsByRuleId = dao.getAllExceptionsOnce().groupBy { it.ruleId }
        val today = AppDate.today()
        val nowMillis = System.currentTimeMillis()

        var earliestTriggerMillis: Long? = null

        for (rule in rules) {
            val next = ScheduleDateCalculator.nextOccurrenceOnOrAfter(
                rule = rule,
                exceptions = exceptionsByRuleId[rule.id].orEmpty(),
                fromDate = today,
            ) ?: continue

            val notifyDate = if (rule.notifyDayBefore) next.date.plusDays(-1) else next.date
            val triggerCal = Calendar.getInstance().apply {
                set(Calendar.YEAR, notifyDate.year)
                set(Calendar.MONTH, notifyDate.month - 1)
                set(Calendar.DAY_OF_MONTH, notifyDate.day)
                set(Calendar.HOUR_OF_DAY, rule.notifyHour.coerceIn(0, 23))
                set(Calendar.MINUTE, rule.notifyMinute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val triggerMillis = triggerCal.timeInMillis
            if (triggerMillis > nowMillis) {
                if (earliestTriggerMillis == null || triggerMillis < earliestTriggerMillis) {
                    earliestTriggerMillis = triggerMillis
                }
            }
        }

        if (earliestTriggerMillis != null) {
            val delayMs = (earliestTriggerMillis - nowMillis).coerceAtLeast(15_000L)
            val nextWork = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build()
            workManager.enqueueUniqueWork(
                NEXT_TRIGGER_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                nextWork,
            )
        }
    }

    private fun computeDelayToNextMidnightPlusFiveMin(): Long {
        val now = Calendar.getInstance()
        val nextMidnight = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 5)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return (nextMidnight.timeInMillis - now.timeInMillis).coerceAtLeast(60_000L)
    }
}
