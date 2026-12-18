package app.homepaper.prototype.domain.backup

import java.io.File

/**
 * Structured, Room-independent backup models & generation retention policy.
 * Pure Kotlin (no Android framework dependencies) for fast, deterministic JVM unit tests.
 */

data class BackupCounts(
    val documents: Int,
    val images: Int,
    val facts: Int,
    val contacts: Int,
    val scheduleRules: Int,
    val scheduleExceptions: Int,
    val feedbackMemos: Int,
    val municipalitySubscriptions: Int,
) {
    val totalRecords: Int
        get() = documents + facts + contacts + scheduleRules + scheduleExceptions +
            feedbackMemos + municipalitySubscriptions
}

data class BackupFileDigest(
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
)

data class BackupManifest(
    val schemaVersion: Int,
    val appVersionCode: Int,
    val appVersionName: String,
    val createdAtEpochMillis: Long,
    val generationId: String,
    val complete: Boolean,
    val counts: BackupCounts,
    val files: List<BackupFileDigest>,
)

data class BackupAppSettings(
    val defaultNotifyHour: Int = 7,
    val defaultNotifyMinute: Int = 30,
    val defaultNotifyDayBefore: Boolean = false,
    val notificationsEnabledHint: Boolean = true,
)

data class BackupDocumentRecord(
    val refId: Long,
    val title: String,
    val docType: String,
    val imageArchivePaths: List<String>,
    val ocrFullText: String,
    val ocrLayoutSerialized: String,
    val detectedDistrictsCsv: String,
    val importedAtEpochMillis: Long,
    val isConfirmed: Boolean,
    val extractionSourceNote: String,
)

data class BackupFactRecord(
    val documentRefId: Long?,
    val category: String,
    val itemName: String,
    val value: String,
    val note: String,
    val sourcePage: Int?,
    val highlightBoxEncoded: String,
    val confidence: String,
    val needsReview: Boolean,
    val isConfirmed: Boolean,
)

data class BackupContactRecord(
    val documentRefId: Long?,
    val name: String,
    val role: String,
    val phone: String,
    val email: String,
    val url: String,
    val address: String,
    val note: String,
    val sourcePage: Int?,
    val highlightBoxEncoded: String,
    val needsReview: Boolean,
    val isConfirmed: Boolean,
)

data class BackupScheduleRuleRecord(
    val refId: Long,
    val documentRefId: Long?,
    val name: String,
    val category: String,
    val recurrenceType: String,
    val weekdaysCsv: String,
    val nthWeeksCsv: String,
    val nthWeekday: String,
    val monthOfYear: Int?,
    val dayOfMonth: Int?,
    val oneOffDateIso: String?,
    val timeWindow: String,
    val notifyHour: Int,
    val notifyMinute: Int,
    val notifyDayBefore: Boolean,
    val enabled: Boolean,
    val sourcePage: Int?,
    val highlightBoxEncoded: String,
    val districtTag: String,
    val extractionReason: String,
    val needsReview: Boolean,
    val isConfirmed: Boolean,
    val sourceType: String,
    val municipalityId: String,
    val areaId: String,
    val municipalityRuleKey: String,
    val packVersion: Int,
    val isUserModified: Boolean,
    val monthParity: String,
    val specificMonthsCsv: String,
    val monthNthOverridesCsv: String,
)

data class BackupScheduleExceptionRecord(
    val ruleRefId: Long,
    val skipDateIso: String,
    val substituteDateIso: String?,
    val reason: String,
)

data class BackupFeedbackMemoRecord(
    val documentRefId: Long?,
    val summary: String,
    val detail: String,
    val createdAtEpochMillis: Long,
)

data class BackupMunicipalitySubscriptionRecord(
    val municipalityId: String,
    val municipalityCode: String,
    val displayName: String,
    val areaId: String,
    val areaName: String,
    val installedPackVersion: Int,
    val installedPackHash: String,
    val lastCheckedEpochMillis: Long,
    val installedAtEpochMillis: Long,
)

data class BackupUserDataPayload(
    val documents: List<BackupDocumentRecord>,
    val facts: List<BackupFactRecord>,
    val contacts: List<BackupContactRecord>,
    val scheduleRules: List<BackupScheduleRuleRecord>,
    val scheduleExceptions: List<BackupScheduleExceptionRecord>,
    val feedbackMemos: List<BackupFeedbackMemoRecord>,
    val municipalitySubscriptions: List<BackupMunicipalitySubscriptionRecord>,
    val appSettings: BackupAppSettings,
)

data class ArchiveWriteResult(
    val zipFile: File,
    val manifest: BackupManifest,
    val zipSizeBytes: Long,
    val zipSha256: String,
)

sealed interface BackupValidationResult {
    data class Valid(
        val manifest: BackupManifest,
        val payload: BackupUserDataPayload,
        val extractedImagesByArchivePath: Map<String, File>,
    ) : BackupValidationResult

    data class UnsupportedSchemaVersion(
        val foundVersion: Int,
        val maxSupportedVersion: Int,
    ) : BackupValidationResult

    data class IncompleteArchive(
        val reason: String,
    ) : BackupValidationResult

    data class HashMismatch(
        val filePath: String,
        val expectedSha256: String,
        val actualSha256: String,
    ) : BackupValidationResult

    data class InvalidArchive(
        val reason: String,
    ) : BackupValidationResult
}

/**
 * Metadata for one backup generation stored in Google Drive `appDataFolder`.
 */
data class RemoteBackupGeneration(
    val driveFileId: String,
    val fileName: String,
    val generationId: String,
    val status: String,
    val schemaVersion: Int,
    val appVersionCode: Int,
    val appVersionName: String,
    val createdAtEpochMillis: Long,
    val sizeBytes: Long,
    val zipSha256: String,
    val documentCount: Int,
    val imageCount: Int,
    val ruleCount: Int,
    val otherRecordCount: Int,
) {
    val totalItemCount: Int
        get() = documentCount + ruleCount + otherRecordCount
}

/**
 * Pure generation selection & retention rules:
 * - Incomplete / temporary uploads (`tmp` prefix, non-`complete` status, missing SHA-256)
 *   are NEVER treated as valid or latest generations.
 * - Keeps at most [DriveBackupConfig.MAX_GENERATIONS] (3) newest complete generations.
 */
object BackupGenerationPolicy {

    const val STATUS_UPLOADING = "uploading"
    const val STATUS_COMPLETE = "complete"

    private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun isCompleteValidGeneration(gen: RemoteBackupGeneration): Boolean {
        if (gen.driveFileId.isBlank()) return false
        if (gen.fileName.startsWith(DriveBackupConfig.BACKUP_TMP_PREFIX)) return false
        if (!gen.fileName.startsWith(DriveBackupConfig.BACKUP_FILE_PREFIX)) return false
        if (!gen.fileName.endsWith(DriveBackupConfig.BACKUP_FILE_SUFFIX)) return false
        if (gen.status != STATUS_COMPLETE) return false
        if (gen.schemaVersion <= 0) return false
        if (gen.sizeBytes <= 0L) return false
        if (!SHA256_HEX_REGEX.matches(gen.zipSha256)) return false
        return true
    }

    fun selectValidGenerationsNewestFirst(
        all: List<RemoteBackupGeneration>,
    ): List<RemoteBackupGeneration> = all
        .filter { isCompleteValidGeneration(it) }
        .sortedWith(
            compareByDescending<RemoteBackupGeneration> { it.createdAtEpochMillis }
                .thenByDescending { it.generationId }
                .thenByDescending { it.driveFileId },
        )

    fun selectLatestValidGeneration(
        all: List<RemoteBackupGeneration>,
    ): RemoteBackupGeneration? = selectValidGenerationsNewestFirst(all).firstOrNull()

    /**
     * Returns Drive file IDs of older valid complete generations exceeding [maxGenerations].
     * Never deletes incomplete/uploading generations here (those are handled separately by age).
     */
    fun computeObsoleteCompleteFileIds(
        all: List<RemoteBackupGeneration>,
        maxGenerations: Int = DriveBackupConfig.MAX_GENERATIONS,
    ): List<String> {
        val validNewestFirst = selectValidGenerationsNewestFirst(all)
        if (validNewestFirst.size <= maxGenerations) return emptyList()
        return validNewestFirst.drop(maxGenerations).map { it.driveFileId }
    }

    /**
     * Returns Drive file IDs of abandoned temporary upload files older than [staleThresholdMillis].
     */
    fun computeStaleTempFileIds(
        all: List<RemoteBackupGeneration>,
        nowEpochMillis: Long,
        staleThresholdMillis: Long = DriveBackupConfig.STALE_TMP_AGE_MILLIS,
    ): List<String> = all
        .filter { gen ->
            gen.fileName.startsWith(DriveBackupConfig.BACKUP_TMP_PREFIX) ||
                gen.status == STATUS_UPLOADING
        }
        .filter { gen ->
            gen.createdAtEpochMillis > 0L && (nowEpochMillis - gen.createdAtEpochMillis) >= staleThresholdMillis
        }
        .map { it.driveFileId }
}
