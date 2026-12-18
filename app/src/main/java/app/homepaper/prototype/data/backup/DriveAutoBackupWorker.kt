package app.homepaper.prototype.data.backup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.homepaper.prototype.domain.backup.DriveBackupConfig

/**
 * WorkManager background worker for debounced Google Drive `appDataFolder` auto-backups.
 *
 * Guarantees:
 * - Runs ONLY when `backupEnabled && autoBackupEnabled && !needsReauth`.
 * - NEVER triggers interactive OAuth consent UI from the background; sets `needsReauth = true` instead.
 * - Retries transient network/server errors up to [DriveBackupConfig.MAX_AUTO_BACKUP_RETRIES] times.
 * - NEVER reports failures as success.
 */
class DriveAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = DriveBackupPreferences(applicationContext)
        val snapshot = prefs.currentSnapshot()
        if (!snapshot.backupEnabled || !snapshot.autoBackupEnabled || snapshot.needsReauth) {
            return Result.success()
        }

        val auth = DriveAuthManager.authorize(
            context = applicationContext,
            allowInteractiveResolution = false,
        )

        val authorized = when (auth) {
            is DriveAuthOutcome.Authorized -> auth
            is DriveAuthOutcome.ConsentRequired -> {
                prefs.recordBackupFailure(
                    message = auth.reason,
                    isAutoBackup = true,
                    requireReauth = true,
                    reauthReason = auth.reason,
                )
                return Result.failure()
            }
            is DriveAuthOutcome.ConsoleNotConfigured -> {
                prefs.recordBackupFailure(
                    message = auth.message,
                    isAutoBackup = true,
                    requireReauth = false,
                )
                return Result.failure()
            }
            is DriveAuthOutcome.PlayServicesUnavailable -> {
                prefs.recordBackupFailure(
                    message = auth.message,
                    isAutoBackup = true,
                    requireReauth = false,
                )
                return Result.failure()
            }
            is DriveAuthOutcome.ResolutionRequired -> {
                val msg = "Google Driveへの再認証が必要です。設定画面から「再認証する」を実行してください。"
                prefs.recordBackupFailure(
                    message = msg,
                    isAutoBackup = true,
                    requireReauth = true,
                    reauthReason = msg,
                )
                return Result.failure()
            }
            is DriveAuthOutcome.Failed -> {
                prefs.recordBackupFailure(
                    message = auth.message,
                    isAutoBackup = true,
                    requireReauth = false,
                )
                return if (runAttemptCount < DriveBackupConfig.MAX_AUTO_BACKUP_RETRIES) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
        }

        val manager = DriveBackupManager(applicationContext)
        return when (
            val outcome = manager.performBackup(
                accessToken = authorized.accessToken,
                isAutoBackup = true,
                accountEmailHint = authorized.accountEmailHint,
            )
        ) {
            is DriveBackupRunResult.Success -> Result.success()
            DriveBackupRunResult.AlreadyRunning -> {
                if (runAttemptCount < DriveBackupConfig.MAX_AUTO_BACKUP_RETRIES) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
            is DriveBackupRunResult.Failure -> {
                if (outcome.isRetryable &&
                    !outcome.requiresReauth &&
                    runAttemptCount < DriveBackupConfig.MAX_AUTO_BACKUP_RETRIES
                ) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
        }
    }
}
