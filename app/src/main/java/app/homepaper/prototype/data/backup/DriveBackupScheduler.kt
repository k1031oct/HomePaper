package app.homepaper.prototype.data.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.homepaper.prototype.domain.backup.DriveBackupConfig
import java.util.concurrent.TimeUnit

/**
 * Schedules debounced, network-constrained WorkManager auto-backups ONLY when the user has
 * explicitly enabled Google Drive backup and auto-backup, and re-authentication is not required.
 */
object DriveBackupScheduler {

    fun scheduleDebouncedAutoBackupIfEnabled(context: Context) {
        val prefs = DriveBackupPreferences(context).currentSnapshot()
        if (!prefs.backupEnabled || !prefs.autoBackupEnabled || prefs.needsReauth) {
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<DriveAutoBackupWorker>()
            .setInitialDelay(DriveBackupConfig.AUTO_BACKUP_DEBOUNCE_SECONDS, TimeUnit.SECONDS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .addTag(DriveBackupConfig.UNIQUE_AUTO_BACKUP_WORK)
            .build()

        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                DriveBackupConfig.UNIQUE_AUTO_BACKUP_WORK,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }

    fun cancelAutoBackup(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(DriveBackupConfig.UNIQUE_AUTO_BACKUP_WORK)
        }
    }
}
