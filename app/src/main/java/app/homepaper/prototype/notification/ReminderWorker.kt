package app.homepaper.prototype.notification

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.homepaper.prototype.data.local.HomePaperDatabase
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.widget.HomePaperWidgetUpdater
import java.util.Calendar

/**
 * WorkManager worker that evaluates confirmed rules deterministically on-device,
 * sends local reminders without requiring SCHEDULE_EXACT_ALARM,
 * refreshes the Glance widget, and schedules the next check.
 */
class ReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val dao = HomePaperDatabase.getInstance(applicationContext).dao()
        val confirmedRules = dao.getConfirmedRulesOnce().filter { it.enabled }
        val exceptionsByRuleId = dao.getAllExceptionsOnce().groupBy { it.ruleId }

        val nowCal = Calendar.getInstance()
        val nowMinutesOfDay = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        val today = AppDate.today()
        val tomorrow = today.plusDays(1)

        val prefs = applicationContext.getSharedPreferences(PREFS_SENT_LOG, Context.MODE_PRIVATE)

        for (rule in confirmedRules) {
            val ruleExceptions = exceptionsByRuleId[rule.id].orEmpty()
            val targetDate = if (rule.notifyDayBefore) tomorrow else today
            val match = ScheduleDateCalculator.matchOnDate(rule, ruleExceptions, targetDate) ?: continue

            val notifyMinutesOfDay = rule.notifyHour * 60 + rule.notifyMinute
            // Trigger if we are at or past the configured reminder time for today
            if (nowMinutesOfDay >= notifyMinutesOfDay) {
                val sentKey = "sent_${rule.id}_${targetDate.toIsoString()}"
                if (!prefs.getBoolean(sentKey, false)) {
                    val dayPrefix = if (rule.notifyDayBefore) "明日(${targetDate.formatShortJapanese()})" else "今日"
                    val category = RuleCategory.fromNameOrDefault(rule.category)
                    val title = if (category == RuleCategory.GARBAGE) {
                        "${dayPrefix}は「${rule.name}」の日です"
                    } else {
                        "${dayPrefix}の予定：${rule.name}"
                    }
                    val subNote = buildString {
                        if (rule.timeWindow.isNotBlank()) append("目安: ${rule.timeWindow}")
                        if (match.first) {
                            if (isNotEmpty()) append(" / ")
                            append("振替日(${match.second})")
                        }
                        if (isEmpty()) append("確定済みルールからの端末内リマインダー")
                    }
                    val posted = NotificationHelper.showReminderNotification(
                        context = applicationContext,
                        notificationId = (rule.id.toInt() * 31 + targetDate.day),
                        title = title,
                        body = subNote,
                    )
                    if (posted) {
                        prefs.edit().putBoolean(sentKey, true).apply()
                    }
                }
            }
        }

        // Keep Home Screen Glance widget fresh on date rollovers & scheduled runs
        HomePaperWidgetUpdater.updateAll(applicationContext)

        // Schedule the next one-time check for the nearest upcoming reminder or next midnight
        ReminderScheduler.scheduleNextChecks(applicationContext)

        return Result.success()
    }

    companion object {
        private const val PREFS_SENT_LOG = "homepaper_sent_notifications"
    }
}
