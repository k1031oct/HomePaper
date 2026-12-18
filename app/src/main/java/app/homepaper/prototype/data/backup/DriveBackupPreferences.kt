package app.homepaper.prototype.data.backup

import android.content.Context
import app.homepaper.prototype.domain.backup.BackupAppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DriveBackupSettingsSnapshot(
    val backupEnabled: Boolean = false,
    val autoBackupEnabled: Boolean = true,
    val connectedAccountLabel: String = "",
    val connectedAccountEmail: String = "",
    val accountChangedWarning: Boolean = false,
    val previousAccountEmail: String = "",
    val needsReauth: Boolean = false,
    val reauthReason: String = "",
    val lastBackupEpochMillis: Long = 0L,
    val lastBackupDocCount: Int = 0,
    val lastBackupImageCount: Int = 0,
    val lastBackupRuleCount: Int = 0,
    val lastBackupOtherCount: Int = 0,
    val lastBackupSizeBytes: Long = 0L,
    val lastBackupGenerationId: String = "",
    val lastFailureMessage: String = "",
    val lastAutoBackupFailed: Boolean = false,
    val appSettings: BackupAppSettings = BackupAppSettings(),
) {
    val lastBackupTotalItems: Int
        get() = lastBackupDocCount + lastBackupRuleCount + lastBackupOtherCount
}

/**
 * Local-only SharedPreferences store for opt-in Drive backup state and restorable app settings.
 *
 * Security notes:
 * - Default `backupEnabled` is strictly `false`.
 * - OAuth access tokens are NEVER persisted to SharedPreferences or disk.
 */
class DriveBackupPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        synchronized(stateLock) {
            if (!stateInitialized) {
                sharedState.value = readSnapshotLocked()
                stateInitialized = true
            }
        }
    }

    val snapshotFlow: StateFlow<DriveBackupSettingsSnapshot> = sharedState.asStateFlow()

    fun currentSnapshot(): DriveBackupSettingsSnapshot {
        val fresh = readSnapshotLocked()
        sharedState.value = fresh
        return fresh
    }

    fun markEnabledAndConnected(
        accountEmail: String,
        accountDisplayLabel: String,
    ): Boolean {
        val prev = currentSnapshot()
        val normalizedNew = accountEmail.trim()
        val normalizedOld = prev.connectedAccountEmail.trim()
        val accountChanged = normalizedOld.isNotBlank() &&
            normalizedNew.isNotBlank() &&
            !normalizedOld.equals(normalizedNew, ignoreCase = true)

        val effectiveLabel = when {
            normalizedNew.isNotBlank() -> normalizedNew
            accountDisplayLabel.isNotBlank() -> accountDisplayLabel
            prev.connectedAccountLabel.isNotBlank() -> prev.connectedAccountLabel
            else -> "連携済みGoogleアカウント（appDataFolder）"
        }

        prefs.edit()
            .putBoolean(KEY_BACKUP_ENABLED, true)
            .putString(KEY_ACCOUNT_LABEL, effectiveLabel)
            .putString(KEY_ACCOUNT_EMAIL, normalizedNew.ifBlank { prev.connectedAccountEmail })
            .putBoolean(KEY_ACCOUNT_CHANGED, accountChanged)
            .putString(KEY_PREV_ACCOUNT_EMAIL, if (accountChanged) normalizedOld else "")
            .putBoolean(KEY_NEEDS_REAUTH, false)
            .putString(KEY_REAUTH_REASON, "")
            .apply()
        publish()
        return accountChanged
    }

    fun clearAccountChangedWarning() {
        prefs.edit()
            .putBoolean(KEY_ACCOUNT_CHANGED, false)
            .putString(KEY_PREV_ACCOUNT_EMAIL, "")
            .apply()
        publish()
    }

    fun setBackupEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_BACKUP_ENABLED, enabled)
            .apply()
        publish()
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_AUTO_BACKUP_ENABLED, enabled)
            .apply()
        publish()
    }

    fun recordBackupSuccess(
        createdAtEpochMillis: Long,
        generationId: String,
        docCount: Int,
        imageCount: Int,
        ruleCount: Int,
        otherCount: Int,
        sizeBytes: Long,
        accountEmail: String = "",
        accountLabel: String = "",
    ) {
        val current = currentSnapshot()
        val updatedEmail = accountEmail.trim().ifBlank { current.connectedAccountEmail }
        val updatedLabel = when {
            accountEmail.isNotBlank() -> accountEmail.trim()
            accountLabel.isNotBlank() -> accountLabel.trim()
            current.connectedAccountLabel.isNotBlank() -> current.connectedAccountLabel
            else -> "連携済みGoogleアカウント（appDataFolder）"
        }
        val accountChanged = current.connectedAccountEmail.isNotBlank() &&
            accountEmail.isNotBlank() &&
            !current.connectedAccountEmail.equals(accountEmail.trim(), ignoreCase = true)

        prefs.edit()
            .putLong(KEY_LAST_BACKUP_AT, createdAtEpochMillis)
            .putString(KEY_LAST_BACKUP_GEN_ID, generationId)
            .putInt(KEY_LAST_BACKUP_DOCS, docCount)
            .putInt(KEY_LAST_BACKUP_IMAGES, imageCount)
            .putInt(KEY_LAST_BACKUP_RULES, ruleCount)
            .putInt(KEY_LAST_BACKUP_OTHERS, otherCount)
            .putLong(KEY_LAST_BACKUP_BYTES, sizeBytes)
            .putString(KEY_ACCOUNT_EMAIL, updatedEmail)
            .putString(KEY_ACCOUNT_LABEL, updatedLabel)
            .putBoolean(KEY_ACCOUNT_CHANGED, accountChanged)
            .putString(KEY_PREV_ACCOUNT_EMAIL, if (accountChanged) current.connectedAccountEmail else "")
            .putBoolean(KEY_NEEDS_REAUTH, false)
            .putString(KEY_REAUTH_REASON, "")
            .putString(KEY_LAST_FAILURE_MSG, "")
            .putBoolean(KEY_LAST_AUTO_FAILED, false)
            .apply()
        publish()
    }

    fun recordBackupFailure(
        message: String,
        isAutoBackup: Boolean,
        requireReauth: Boolean = false,
        reauthReason: String = "",
    ) {
        val editor = prefs.edit()
            .putString(KEY_LAST_FAILURE_MSG, message)
            .putBoolean(KEY_LAST_AUTO_FAILED, isAutoBackup)
        if (requireReauth) {
            editor.putBoolean(KEY_NEEDS_REAUTH, true)
            editor.putString(KEY_REAUTH_REASON, reauthReason.ifBlank { message })
        }
        editor.apply()
        publish()
    }

    fun clearRemoteBackupMetadataOnly() {
        prefs.edit()
            .putLong(KEY_LAST_BACKUP_AT, 0L)
            .putString(KEY_LAST_BACKUP_GEN_ID, "")
            .putInt(KEY_LAST_BACKUP_DOCS, 0)
            .putInt(KEY_LAST_BACKUP_IMAGES, 0)
            .putInt(KEY_LAST_BACKUP_RULES, 0)
            .putInt(KEY_LAST_BACKUP_OTHERS, 0)
            .putLong(KEY_LAST_BACKUP_BYTES, 0L)
            .putString(KEY_LAST_FAILURE_MSG, "")
            .putBoolean(KEY_LAST_AUTO_FAILED, false)
            .apply()
        publish()
    }

    /**
     * Local-only disconnect: disables backup and clears local account/status metadata.
     * Does NOT touch or delete any files on Google Drive.
     */
    fun disconnectLocalOnly() {
        prefs.edit()
            .putBoolean(KEY_BACKUP_ENABLED, false)
            .putString(KEY_ACCOUNT_LABEL, "")
            .putString(KEY_ACCOUNT_EMAIL, "")
            .putBoolean(KEY_ACCOUNT_CHANGED, false)
            .putString(KEY_PREV_ACCOUNT_EMAIL, "")
            .putBoolean(KEY_NEEDS_REAUTH, false)
            .putString(KEY_REAUTH_REASON, "")
            .putString(KEY_LAST_FAILURE_MSG, "")
            .putBoolean(KEY_LAST_AUTO_FAILED, false)
            .apply()
        publish()
    }

    fun saveAppSettings(settings: BackupAppSettings) {
        prefs.edit()
            .putInt(KEY_APP_NOTIFY_HOUR, settings.defaultNotifyHour.coerceIn(0, 23))
            .putInt(KEY_APP_NOTIFY_MINUTE, settings.defaultNotifyMinute.coerceIn(0, 59))
            .putBoolean(KEY_APP_NOTIFY_DAY_BEFORE, settings.defaultNotifyDayBefore)
            .putBoolean(KEY_APP_NOTIF_HINT, settings.notificationsEnabledHint)
            .apply()
        publish()
    }

    private fun publish() {
        sharedState.value = readSnapshotLocked()
    }

    private fun readSnapshotLocked(): DriveBackupSettingsSnapshot = DriveBackupSettingsSnapshot(
        backupEnabled = prefs.getBoolean(KEY_BACKUP_ENABLED, false),
        autoBackupEnabled = prefs.getBoolean(KEY_AUTO_BACKUP_ENABLED, true),
        connectedAccountLabel = prefs.getString(KEY_ACCOUNT_LABEL, "").orEmpty(),
        connectedAccountEmail = prefs.getString(KEY_ACCOUNT_EMAIL, "").orEmpty(),
        accountChangedWarning = prefs.getBoolean(KEY_ACCOUNT_CHANGED, false),
        previousAccountEmail = prefs.getString(KEY_PREV_ACCOUNT_EMAIL, "").orEmpty(),
        needsReauth = prefs.getBoolean(KEY_NEEDS_REAUTH, false),
        reauthReason = prefs.getString(KEY_REAUTH_REASON, "").orEmpty(),
        lastBackupEpochMillis = prefs.getLong(KEY_LAST_BACKUP_AT, 0L),
        lastBackupDocCount = prefs.getInt(KEY_LAST_BACKUP_DOCS, 0),
        lastBackupImageCount = prefs.getInt(KEY_LAST_BACKUP_IMAGES, 0),
        lastBackupRuleCount = prefs.getInt(KEY_LAST_BACKUP_RULES, 0),
        lastBackupOtherCount = prefs.getInt(KEY_LAST_BACKUP_OTHERS, 0),
        lastBackupSizeBytes = prefs.getLong(KEY_LAST_BACKUP_BYTES, 0L),
        lastBackupGenerationId = prefs.getString(KEY_LAST_BACKUP_GEN_ID, "").orEmpty(),
        lastFailureMessage = prefs.getString(KEY_LAST_FAILURE_MSG, "").orEmpty(),
        lastAutoBackupFailed = prefs.getBoolean(KEY_LAST_AUTO_FAILED, false),
        appSettings = BackupAppSettings(
            defaultNotifyHour = prefs.getInt(KEY_APP_NOTIFY_HOUR, 7),
            defaultNotifyMinute = prefs.getInt(KEY_APP_NOTIFY_MINUTE, 30),
            defaultNotifyDayBefore = prefs.getBoolean(KEY_APP_NOTIFY_DAY_BEFORE, false),
            notificationsEnabledHint = prefs.getBoolean(KEY_APP_NOTIF_HINT, true),
        ),
    )

    companion object {
        private const val PREFS_NAME = "homepaper_drive_backup_prefs"

        private const val KEY_BACKUP_ENABLED = "backup_enabled"
        private const val KEY_AUTO_BACKUP_ENABLED = "auto_backup_enabled"
        private const val KEY_ACCOUNT_LABEL = "account_label"
        private const val KEY_ACCOUNT_EMAIL = "account_email"
        private const val KEY_ACCOUNT_CHANGED = "account_changed"
        private const val KEY_PREV_ACCOUNT_EMAIL = "prev_account_email"
        private const val KEY_NEEDS_REAUTH = "needs_reauth"
        private const val KEY_REAUTH_REASON = "reauth_reason"
        private const val KEY_LAST_BACKUP_AT = "last_backup_at"
        private const val KEY_LAST_BACKUP_GEN_ID = "last_backup_gen_id"
        private const val KEY_LAST_BACKUP_DOCS = "last_backup_docs"
        private const val KEY_LAST_BACKUP_IMAGES = "last_backup_images"
        private const val KEY_LAST_BACKUP_RULES = "last_backup_rules"
        private const val KEY_LAST_BACKUP_OTHERS = "last_backup_others"
        private const val KEY_LAST_BACKUP_BYTES = "last_backup_bytes"
        private const val KEY_LAST_FAILURE_MSG = "last_failure_msg"
        private const val KEY_LAST_AUTO_FAILED = "last_auto_failed"

        private const val KEY_APP_NOTIFY_HOUR = "app_default_notify_hour"
        private const val KEY_APP_NOTIFY_MINUTE = "app_default_notify_minute"
        private const val KEY_APP_NOTIFY_DAY_BEFORE = "app_default_notify_day_before"
        private const val KEY_APP_NOTIF_HINT = "app_notif_enabled_hint"

        private val stateLock = Any()
        @Volatile
        private var stateInitialized = false
        private val sharedState = MutableStateFlow(DriveBackupSettingsSnapshot())
    }
}
