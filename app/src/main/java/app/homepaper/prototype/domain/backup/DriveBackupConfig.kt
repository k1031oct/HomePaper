package app.homepaper.prototype.domain.backup

/**
 * Single centralized configuration for HomePaper Google Drive appDataFolder backup.
 *
 * Security & privacy invariants:
 * - Scope is STRICTLY `https://www.googleapis.com/auth/drive.appdata` ONLY.
 *   No broad Drive, drive.file, contacts, profile, or email scopes are requested.
 * - No OAuth client secrets, API keys, or access tokens are ever hardcoded in source code.
 * - Android OAuth authorization via Google Play services `AuthorizationClient` binds
 *   automatically to this app's package name (`app.homepaper.prototype`) and signing certificate
 *   SHA-1 registered in Google Cloud Console.
 * - If Console setup (Drive API enablement / Android OAuth client / OAuth consent screen) is not
 *   yet completed, the app never crashes and displays clear setup guidance in Settings.
 */
object DriveBackupConfig {
    /** Strictly limited to the hidden, app-private appDataFolder in the user's own Google Drive. */
    const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

    /** Google Drive REST API v3 endpoints (HTTPS only). */
    const val DRIVE_API_BASE_URL = "https://www.googleapis.com/drive/v3"
    const val DRIVE_UPLOAD_BASE_URL = "https://www.googleapis.com/upload/drive/v3"

    /** Expected Android package name for Google Cloud Console Android OAuth 2.0 Client ID. */
    const val ANDROID_PACKAGE_NAME = "app.homepaper.prototype"

    /** Structured backup archive schema version (decoupled from Room SQLite schema). */
    const val BACKUP_SCHEMA_VERSION = 1

    /** Retain up to the 3 newest verified complete backup generations. */
    const val MAX_GENERATIONS = 3

    /** Committed generation file naming: `homepaper_backup_v1_<generationId>.zip`. */
    const val BACKUP_FILE_PREFIX = "homepaper_backup_v1_"

    /** In-flight upload temporary naming: NEVER treated as a valid/latest generation until verified & renamed. */
    const val BACKUP_TMP_PREFIX = "homepaper_backup_tmp_"

    const val BACKUP_FILE_SUFFIX = ".zip"
    const val BACKUP_MIME_TYPE = "application/zip"

    /** Debounce delay for WorkManager auto-backup after user data edits. */
    const val AUTO_BACKUP_DEBOUNCE_SECONDS = 90L

    /** Finite retry limit for transient WorkManager network failures. */
    const val MAX_AUTO_BACKUP_RETRIES = 3

    /** Stale abandoned temporary uploads older than 1 hour may be cleaned up after a successful backup. */
    const val STALE_TMP_AGE_MILLIS = 60L * 60L * 1000L

    /** Safety caps against corrupted/malicious ZIP archives (Zip Slip / Zip Bomb defense). */
    const val MAX_ARCHIVE_ENTRIES = 500
    const val MAX_ARCHIVE_UNCOMPRESSED_BYTES = 256L * 1024L * 1024L

    /** Network timeouts (milliseconds). */
    const val CONNECT_TIMEOUT_MS = 20_000
    const val READ_TIMEOUT_MS = 60_000
    const val UPLOAD_TIMEOUT_MS = 120_000

    /** WorkManager unique work name for debounced auto-backup. */
    const val UNIQUE_AUTO_BACKUP_WORK = "homepaper_drive_auto_backup_debounced"

    /** Concise setup checklist shown in Settings if Console OAuth / Drive API is not yet configured. */
    const val CONSOLE_SETUP_GUIDE_JA =
        "Google Cloud Consoleで (1) Google Drive API有効化、(2) OAuth同意画面（テスト状態、スコープ " +
            "drive.appdata とテストユーザー追加）、(3) パッケージ名 app.homepaper.prototype と署名SHA-1の " +
            "Android用OAuthクライアントIDを作成すると利用できます。"
}
