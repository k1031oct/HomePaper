package app.homepaper.prototype.data.backup

import android.content.Context
import androidx.room.withTransaction
import app.homepaper.prototype.BuildConfig
import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.data.local.FeedbackMemoEntity
import app.homepaper.prototype.data.local.HomePaperDatabase
import app.homepaper.prototype.data.local.MunicipalitySubscriptionEntity
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.data.media.InternalImageStorage
import app.homepaper.prototype.data.repository.HomePaperRepository
import app.homepaper.prototype.domain.backup.BackupArchiveCodec
import app.homepaper.prototype.domain.backup.BackupDirectorySwapper
import app.homepaper.prototype.domain.backup.BackupGenerationPolicy
import app.homepaper.prototype.domain.backup.BackupUserDataPayload
import app.homepaper.prototype.domain.backup.BackupValidationResult
import app.homepaper.prototype.domain.backup.DriveBackupConfig
import app.homepaper.prototype.domain.backup.RemoteBackupGeneration
import app.homepaper.prototype.notification.ReminderScheduler
import app.homepaper.prototype.widget.HomePaperWidgetUpdater
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

sealed interface DriveBackupRunResult {
    data class Success(
        val generation: RemoteBackupGeneration,
        val prunedCount: Int,
        val accountChanged: Boolean,
    ) : DriveBackupRunResult

    data object AlreadyRunning : DriveBackupRunResult

    data class Failure(
        val message: String,
        val requiresReauth: Boolean = false,
        val isRetryable: Boolean = false,
    ) : DriveBackupRunResult
}

sealed interface DriveListGenerationsResult {
    data class Success(
        val generations: List<RemoteBackupGeneration>,
        val accountEmail: String,
        val accountLabel: String,
    ) : DriveListGenerationsResult

    data class Failure(
        val message: String,
        val requiresReauth: Boolean = false,
    ) : DriveListGenerationsResult
}

sealed interface DriveRestoreResult {
    data class Success(
        val restoredDocCount: Int,
        val restoredImageCount: Int,
        val restoredRuleCount: Int,
        val packRefetchSummary: String,
    ) : DriveRestoreResult

    data object AlreadyRunning : DriveRestoreResult

    data class Failure(
        val message: String,
        val requiresReauth: Boolean = false,
    ) : DriveRestoreResult
}

sealed interface DriveDeleteRemoteResult {
    data class Success(val deletedCount: Int) : DriveDeleteRemoteResult
    data object AlreadyRunning : DriveDeleteRemoteResult
    data class Failure(
        val message: String,
        val requiresReauth: Boolean = false,
    ) : DriveDeleteRemoteResult
}

/**
 * Coordinates end-to-end Google Drive `appDataFolder` backup, generation listing,
 * rollback-safe atomic restore, and explicit remote deletion.
 *
 * Concurrency & safety guarantees:
 * - Uses a process-wide [Mutex] (`tryLock`) to strictly prevent overlapping runs.
 * - Never backs up dummy data, fictional packs, municipality/national catalog caches, or temp files.
 * - Uses two-phase upload (`tmp` -> verify -> `complete`) and retains at most 3 valid generations.
 * - Restore validates ZIP SHA-256, schemaVersion, and per-file hashes BEFORE touching local data,
 *   takes a local rollback snapshot (`documents_rollback_*`), and rolls back DB + images on any error.
 */
class DriveBackupManager(
    private val context: Context,
    private val database: HomePaperDatabase = HomePaperDatabase.getInstance(context),
    private val preferences: DriveBackupPreferences = DriveBackupPreferences(context),
    private val transport: DriveAppDataTransport = DriveAppDataClient(),
) {
    private val dao = database.dao()

    suspend fun performBackup(
        accessToken: String,
        isAutoBackup: Boolean,
        accountEmailHint: String = "",
        onProgress: (String) -> Unit = {},
    ): DriveBackupRunResult = withContext(Dispatchers.IO) {
        if (!executionMutex.tryLock()) {
            return@withContext DriveBackupRunResult.AlreadyRunning
        }

        val stagingDir = File(context.cacheDir, "backup_upload_staging_${UUID.randomUUID().toString().take(8)}")
        try {
            onProgress("アカウント状態を確認しています...")
            val about = transport.fetchAccountAbout(accessToken)
            val resolvedEmail = about.emailAddress.ifBlank { accountEmailHint.trim() }
            val resolvedLabel = when {
                resolvedEmail.isNotBlank() -> resolvedEmail
                about.displayName.isNotBlank() -> about.displayName
                else -> preferences.currentSnapshot().connectedAccountLabel
            }
            val prevSnapshot = preferences.currentSnapshot()
            val accountChanged = prevSnapshot.connectedAccountEmail.isNotBlank() &&
                resolvedEmail.isNotBlank() &&
                !prevSnapshot.connectedAccountEmail.equals(resolvedEmail, ignoreCase = true)

            onProgress("利用者データと書類写真をまとめています...")
            val docs = dao.getAllDocumentsOnce()
            val facts = dao.getAllFactsOnce()
            val contacts = dao.getAllContactsOnce()
            val rules = dao.getAllRulesOnce()
            val exceptions = dao.getAllExceptionsOnce()
            val memos = dao.getAllFeedbackMemosOnce()
            val subs = dao.getMunicipalitySubscriptionsOnce()
            val catalogCodeLookup = dao.getMunicipalityCatalogOnce()
                .associate { it.municipalityId to it.municipalityCode }

            val (payload, imageFiles) = BackupArchiveCodec.buildUserDataPayload(
                documents = docs,
                facts = facts,
                contacts = contacts,
                scheduleRules = rules,
                scheduleExceptions = exceptions,
                feedbackMemos = memos,
                municipalitySubscriptions = subs,
                municipalityCodeLookup = catalogCodeLookup,
                appSettings = prevSnapshot.appSettings,
                allowedImageRootDir = InternalImageStorage.documentsDir(context),
            )

            val now = System.currentTimeMillis()
            val generationId = createGenerationId(now)
            val stagingZip = File(stagingDir, "staging_$generationId.zip")

            onProgress("バックアップアーカイブを作成しハッシュを計算しています...")
            val archive = BackupArchiveCodec.writeArchive(
                payload = payload,
                imageFilesByArchivePath = imageFiles,
                outputZipFile = stagingZip,
                appVersionCode = BuildConfig.VERSION_CODE,
                appVersionName = BuildConfig.VERSION_NAME,
                createdAtEpochMillis = now,
                generationId = generationId,
                markComplete = true,
            )

            onProgress("Google Driveアプリ専用領域へ安全に送信・検証しています...")
            val committed = transport.uploadAndCommitGeneration(accessToken, archive)

            onProgress("世代管理（最新${DriveBackupConfig.MAX_GENERATIONS}件保持）を確認しています...")
            var prunedCount = 0
            runCatching {
                val allRemote = transport.listAllBackupFiles(accessToken)
                val toDelete = BackupGenerationPolicy.computeObsoleteCompleteFileIds(
                    all = allRemote,
                    maxGenerations = DriveBackupConfig.MAX_GENERATIONS,
                ) + BackupGenerationPolicy.computeStaleTempFileIds(
                    all = allRemote,
                    nowEpochMillis = now,
                )
                for (obsoleteId in toDelete.distinct()) {
                    if (obsoleteId != committed.driveFileId) {
                        runCatching { transport.deleteFile(accessToken, obsoleteId) }
                            .onSuccess { prunedCount++ }
                    }
                }
            }

            val otherCount = archive.manifest.counts.facts +
                archive.manifest.counts.contacts +
                archive.manifest.counts.scheduleExceptions +
                archive.manifest.counts.feedbackMemos +
                archive.manifest.counts.municipalitySubscriptions

            preferences.recordBackupSuccess(
                createdAtEpochMillis = now,
                generationId = generationId,
                docCount = archive.manifest.counts.documents,
                imageCount = archive.manifest.counts.images,
                ruleCount = archive.manifest.counts.scheduleRules,
                otherCount = otherCount,
                sizeBytes = archive.zipSizeBytes,
                accountEmail = resolvedEmail,
                accountLabel = resolvedLabel,
            )

            DriveBackupRunResult.Success(
                generation = committed,
                prunedCount = prunedCount,
                accountChanged = accountChanged,
            )
        } catch (e: DriveApiException) {
            preferences.recordBackupFailure(
                message = e.message,
                isAutoBackup = isAutoBackup,
                requireReauth = e.requiresReauth,
                reauthReason = if (e.requiresReauth) e.message else "",
            )
            DriveBackupRunResult.Failure(
                message = e.message,
                requiresReauth = e.requiresReauth,
                isRetryable = e.isRetryable,
            )
        } catch (e: Exception) {
            val msg = "バックアップの作成または送信に失敗しました: ${e.localizedMessage ?: "不明なエラー"}"
            preferences.recordBackupFailure(
                message = msg,
                isAutoBackup = isAutoBackup,
                requireReauth = false,
            )
            DriveBackupRunResult.Failure(
                message = msg,
                requiresReauth = false,
                isRetryable = false,
            )
        } finally {
            stagingDir.deleteRecursively()
            executionMutex.unlock()
        }
    }

    suspend fun listRemoteGenerations(
        accessToken: String,
        accountEmailHint: String = "",
    ): DriveListGenerationsResult = withContext(Dispatchers.IO) {
        try {
            val about = transport.fetchAccountAbout(accessToken)
            val resolvedEmail = about.emailAddress.ifBlank { accountEmailHint.trim() }
            val resolvedLabel = when {
                resolvedEmail.isNotBlank() -> resolvedEmail
                about.displayName.isNotBlank() -> about.displayName
                else -> preferences.currentSnapshot().connectedAccountLabel
            }
            val allFiles = transport.listAllBackupFiles(accessToken)
            val valid = BackupGenerationPolicy.selectValidGenerationsNewestFirst(allFiles)
            DriveListGenerationsResult.Success(
                generations = valid,
                accountEmail = resolvedEmail,
                accountLabel = resolvedLabel,
            )
        } catch (e: DriveApiException) {
            if (e.requiresReauth) {
                preferences.recordBackupFailure(
                    message = e.message,
                    isAutoBackup = false,
                    requireReauth = true,
                    reauthReason = e.message,
                )
            }
            DriveListGenerationsResult.Failure(
                message = e.message,
                requiresReauth = e.requiresReauth,
            )
        } catch (e: Exception) {
            DriveListGenerationsResult.Failure(
                message = "バックアップ世代一覧の取得に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
            )
        }
    }

    suspend fun restoreFromGeneration(
        accessToken: String,
        generation: RemoteBackupGeneration,
        onProgress: (String) -> Unit = {},
    ): DriveRestoreResult = withContext(Dispatchers.IO) {
        if (!executionMutex.tryLock()) {
            return@withContext DriveRestoreResult.AlreadyRunning
        }

        val token = UUID.randomUUID().toString().take(8)
        val stagingRoot = File(context.cacheDir, "backup_restore_staging_$token")
        val downloadedZip = File(stagingRoot, "download.zip")
        val extractedImagesDir = File(stagingRoot, "extracted_images")
        val documentsDir = InternalImageStorage.documentsDir(context)
        val incomingImagesDir = File(context.filesDir, "documents_incoming_$token")
        val rollbackImagesDir = File(context.filesDir, "documents_rollback_$token")

        var keepRollbackOnExit = false
        try {
            if (!BackupGenerationPolicy.isCompleteValidGeneration(generation)) {
                return@withContext DriveRestoreResult.Failure(
                    "不完全または未検証のバックアップ世代のため復元を中止しました。",
                )
            }
            if (generation.schemaVersion > DriveBackupConfig.BACKUP_SCHEMA_VERSION) {
                return@withContext DriveRestoreResult.Failure(
                    "このアプリでは未対応のバックアップ形式（schemaVersion=${generation.schemaVersion}）です。アプリを最新に更新してから復元してください。",
                )
            }

            onProgress("選択した世代をGoogle Driveからダウンロードしています...")
            transport.downloadFile(accessToken, generation.driveFileId, downloadedZip)

            onProgress("manifest・スキーマ版・全ファイルのSHA-256を検証しています...")
            val validation = BackupArchiveCodec.validateAndExtractArchive(
                zipFile = downloadedZip,
                extractImagesDir = extractedImagesDir,
                expectedZipSha256 = generation.zipSha256,
            )

            val valid = when (validation) {
                is BackupValidationResult.Valid -> validation
                is BackupValidationResult.UnsupportedSchemaVersion ->
                    return@withContext DriveRestoreResult.Failure(
                        "未対応のバックアップスキーマ版（v${validation.foundVersion}）のため復元できません（対応上限: v${validation.maxSupportedVersion}）。既存データは変更していません。",
                    )
                is BackupValidationResult.IncompleteArchive ->
                    return@withContext DriveRestoreResult.Failure(
                        "不完全なバックアップのため復元を中止しました（${validation.reason}）。既存データは変更していません。",
                    )
                is BackupValidationResult.HashMismatch ->
                    return@withContext DriveRestoreResult.Failure(
                        "ハッシュ不一致を検出したため復元を中止しました（対象: ${validation.filePath}）。既存データは変更していません。",
                    )
                is BackupValidationResult.InvalidArchive ->
                    return@withContext DriveRestoreResult.Failure(
                        "バックアップファイルが破損または不正のため復元を中止しました（${validation.reason}）。既存データは変更していません。",
                    )
            }

            onProgress("復元前の端末内退避を作成しています...")
            BackupDirectorySwapper.copyDirectoryContents(documentsDir, rollbackImagesDir)

            // Prepare incoming document images into incomingImagesDir and compute final paths under documentsDir
            incomingImagesDir.mkdirs()
            val archivePathToFinalPath = LinkedHashMap<String, String>()
            for ((archivePath, extractedFile) in valid.extractedImagesByArchivePath) {
                val safeFileName = extractedFile.name
                val stagedCopy = File(incomingImagesDir, safeFileName)
                extractedFile.copyTo(stagedCopy, overwrite = true)
                archivePathToFinalPath[archivePath] = File(documentsDir, safeFileName).absolutePath
            }

            onProgress("端末内データを安全に置き換えています...")
            var imagesSwapped = false
            try {
                database.withTransaction {
                    applyPayloadToDatabaseLocked(valid.payload, archivePathToFinalPath)
                    // Swap image directories inside the transaction before SQLite commit:
                    // if disk swap fails, throwing here rolls back Room transaction automatically!
                    BackupDirectorySwapper.replaceDirectoryFromIncoming(
                        targetDir = documentsDir,
                        incomingDir = incomingImagesDir,
                        rollbackDir = rollbackImagesDir,
                    )
                    imagesSwapped = true
                }
            } catch (e: Exception) {
                // Restore original files from rollbackImagesDir if anything failed during or after swap
                if (imagesSwapped || !documentsDir.exists() || documentsDir.listFiles().isNullOrEmpty()) {
                    val rollbackResult = runCatching {
                        BackupDirectorySwapper.restoreDirectoryFromRollback(documentsDir, rollbackImagesDir)
                    }
                    if (rollbackResult.isFailure) {
                        keepRollbackOnExit = true
                    }
                }
                return@withContext DriveRestoreResult.Failure(
                    "復元の途中でエラーが発生したため、退避データから元の状態へ戻しました: ${e.localizedMessage ?: "不明なエラー"}",
                )
            }

            // Transaction committed and images swapped cleanly: delete rollback backup and clear bitmap cache
            rollbackImagesDir.deleteRecursively()
            InternalImageStorage.clearMemoryCache()

            // Restore restorable app notification defaults (keeping current local Drive connection state)
            preferences.saveAppSettings(valid.payload.appSettings)

            onProgress("通知を再予約し、ホーム画面ウィジェットを更新しています...")
            runCatching { ReminderScheduler.scheduleNextChecks(context) }
            runCatching { HomePaperWidgetUpdater.updateAll(context) }

            onProgress("選択中の自治体パックのキャッシュ確認・再取得を行っています...")
            val refetchSummary = attemptBestEffortPackRefetch(valid.payload)

            DriveRestoreResult.Success(
                restoredDocCount = valid.payload.documents.size,
                restoredImageCount = valid.extractedImagesByArchivePath.size,
                restoredRuleCount = valid.payload.scheduleRules.size,
                packRefetchSummary = refetchSummary,
            )
        } catch (e: DriveApiException) {
            if (e.requiresReauth) {
                preferences.recordBackupFailure(
                    message = e.message,
                    isAutoBackup = false,
                    requireReauth = true,
                    reauthReason = e.message,
                )
            }
            DriveRestoreResult.Failure(
                message = e.message,
                requiresReauth = e.requiresReauth,
            )
        } catch (e: Exception) {
            DriveRestoreResult.Failure(
                message = "復元に失敗しました（既存データは保護されています）: ${e.localizedMessage ?: "不明なエラー"}",
            )
        } finally {
            stagingRoot.deleteRecursively()
            incomingImagesDir.deleteRecursively()
            if (!keepRollbackOnExit && rollbackImagesDir.exists() && documentsDir.exists()) {
                rollbackImagesDir.deleteRecursively()
            }
            executionMutex.unlock()
        }
    }

    suspend fun deleteAllRemoteBackups(
        accessToken: String,
        onProgress: (String) -> Unit = {},
    ): DriveDeleteRemoteResult = withContext(Dispatchers.IO) {
        if (!executionMutex.tryLock()) {
            return@withContext DriveDeleteRemoteResult.AlreadyRunning
        }
        try {
            onProgress("Google Drive上のバックアップ一覧を確認しています...")
            val allFiles = transport.listAllBackupFiles(accessToken)
            val targets = allFiles.filter { gen ->
                gen.fileName.startsWith(DriveBackupConfig.BACKUP_FILE_PREFIX) ||
                    gen.fileName.startsWith(DriveBackupConfig.BACKUP_TMP_PREFIX)
            }
            var deleted = 0
            for (file in targets) {
                onProgress("Google Drive上のバックアップを削除しています（${deleted + 1}/${targets.size}）...")
                transport.deleteFile(accessToken, file.driveFileId)
                deleted++
            }
            preferences.clearRemoteBackupMetadataOnly()
            DriveDeleteRemoteResult.Success(deletedCount = deleted)
        } catch (e: DriveApiException) {
            if (e.requiresReauth) {
                preferences.recordBackupFailure(
                    message = e.message,
                    isAutoBackup = false,
                    requireReauth = true,
                    reauthReason = e.message,
                )
            }
            DriveDeleteRemoteResult.Failure(
                message = e.message,
                requiresReauth = e.requiresReauth,
            )
        } catch (e: Exception) {
            DriveDeleteRemoteResult.Failure(
                message = "Google Drive上のバックアップ削除に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
            )
        } finally {
            executionMutex.unlock()
        }
    }

    private suspend fun applyPayloadToDatabaseLocked(
        payload: BackupUserDataPayload,
        archivePathToFinalPath: Map<String, String>,
    ) {
        // Clear user tables only (municipality catalog/pack/national source caches remain untouched)
        dao.deleteAllExceptions()
        dao.deleteAllRules()
        dao.deleteAllFacts()
        dao.deleteAllContacts()
        dao.deleteAllFeedbackMemos()
        dao.deleteAllDocuments()
        dao.deleteAllMunicipalitySubscriptions()

        // 1. Restore Documents and build oldRefId -> newId map
        val docIdMap = LinkedHashMap<Long, Long>()
        for (doc in payload.documents) {
            val restoredPaths = doc.imageArchivePaths.mapNotNull { archivePathToFinalPath[it] }
            val newId = dao.insertDocument(
                DocumentEntity(
                    id = 0L,
                    title = doc.title,
                    docType = doc.docType,
                    imagePathsJoined = restoredPaths.joinToString("\n"),
                    ocrFullText = doc.ocrFullText,
                    ocrLayoutSerialized = doc.ocrLayoutSerialized,
                    detectedDistrictsCsv = doc.detectedDistrictsCsv,
                    importedAtEpochMillis = doc.importedAtEpochMillis,
                    isConfirmed = doc.isConfirmed,
                    isDummy = false,
                    extractionSourceNote = doc.extractionSourceNote,
                )
            )
            docIdMap[doc.refId] = newId
        }

        // 2. Restore Facts
        if (payload.facts.isNotEmpty()) {
            dao.insertFacts(
                payload.facts.map { f ->
                    FactEntity(
                        id = 0L,
                        documentId = f.documentRefId?.let { docIdMap[it] },
                        category = f.category,
                        itemName = f.itemName,
                        value = f.value,
                        note = f.note,
                        sourcePage = f.sourcePage,
                        highlightBoxEncoded = f.highlightBoxEncoded,
                        confidence = f.confidence,
                        needsReview = f.needsReview,
                        isConfirmed = f.isConfirmed,
                        isDummy = false,
                    )
                }
            )
        }

        // 3. Restore Contacts
        if (payload.contacts.isNotEmpty()) {
            dao.insertContacts(
                payload.contacts.map { c ->
                    ContactEntity(
                        id = 0L,
                        documentId = c.documentRefId?.let { docIdMap[it] },
                        name = c.name,
                        role = c.role,
                        phone = c.phone,
                        email = c.email,
                        url = c.url,
                        address = c.address,
                        note = c.note,
                        sourcePage = c.sourcePage,
                        highlightBoxEncoded = c.highlightBoxEncoded,
                        needsReview = c.needsReview,
                        isConfirmed = c.isConfirmed,
                        isDummy = false,
                    )
                }
            )
        }

        // 4. Restore Schedule Rules & build oldRuleRefId -> newRuleId map
        val ruleIdMap = LinkedHashMap<Long, Long>()
        for (r in payload.scheduleRules) {
            val newRuleId = dao.insertRule(
                ScheduleRuleEntity(
                    id = 0L,
                    documentId = r.documentRefId?.let { docIdMap[it] },
                    name = r.name,
                    category = r.category,
                    recurrenceType = r.recurrenceType,
                    weekdaysCsv = r.weekdaysCsv,
                    nthWeeksCsv = r.nthWeeksCsv,
                    nthWeekday = r.nthWeekday,
                    monthOfYear = r.monthOfYear,
                    dayOfMonth = r.dayOfMonth,
                    oneOffDateIso = r.oneOffDateIso,
                    timeWindow = r.timeWindow,
                    notifyHour = r.notifyHour,
                    notifyMinute = r.notifyMinute,
                    notifyDayBefore = r.notifyDayBefore,
                    enabled = r.enabled,
                    sourcePage = r.sourcePage,
                    highlightBoxEncoded = r.highlightBoxEncoded,
                    districtTag = r.districtTag,
                    extractionReason = r.extractionReason,
                    needsReview = r.needsReview,
                    isConfirmed = r.isConfirmed,
                    isDummy = false,
                    sourceType = r.sourceType,
                    municipalityId = r.municipalityId,
                    areaId = r.areaId,
                    municipalityRuleKey = r.municipalityRuleKey,
                    packVersion = r.packVersion,
                    isUserModified = r.isUserModified,
                    monthParity = r.monthParity,
                    specificMonthsCsv = r.specificMonthsCsv,
                    monthNthOverridesCsv = r.monthNthOverridesCsv,
                )
            )
            ruleIdMap[r.refId] = newRuleId
        }

        // 5. Restore Schedule Exceptions
        val mappedExceptions = payload.scheduleExceptions.mapNotNull { ex ->
            val newRuleId = ruleIdMap[ex.ruleRefId] ?: return@mapNotNull null
            ScheduleExceptionEntity(
                id = 0L,
                ruleId = newRuleId,
                skipDateIso = ex.skipDateIso,
                substituteDateIso = ex.substituteDateIso,
                reason = ex.reason,
                isDummy = false,
            )
        }
        if (mappedExceptions.isNotEmpty()) {
            dao.insertExceptions(mappedExceptions)
        }

        // 6. Restore Feedback Memos
        for (m in payload.feedbackMemos) {
            dao.insertFeedbackMemo(
                FeedbackMemoEntity(
                    id = 0L,
                    documentId = m.documentRefId?.let { docIdMap[it] },
                    summary = m.summary,
                    detail = m.detail,
                    createdAtEpochMillis = m.createdAtEpochMillis,
                )
            )
        }

        // 7. Restore Municipality Subscriptions
        for (s in payload.municipalitySubscriptions) {
            dao.upsertMunicipalitySubscription(
                MunicipalitySubscriptionEntity(
                    municipalityId = s.municipalityId,
                    displayName = s.displayName,
                    isFictional = false,
                    areaId = s.areaId,
                    areaName = s.areaName,
                    installedPackVersion = s.installedPackVersion,
                    installedPackHash = s.installedPackHash,
                    lastCheckedEpochMillis = s.lastCheckedEpochMillis,
                    installedAtEpochMillis = s.installedAtEpochMillis,
                )
            )
        }
    }

    /**
     * Best-effort re-fetch of subscribed municipality packs when missing from Room cache.
     * Failures never fail the restore; restored documents and confirmed rules remain fully usable.
     */
    private suspend fun attemptBestEffortPackRefetch(payload: BackupUserDataPayload): String {
        val subs = payload.municipalitySubscriptions
        if (subs.isEmpty()) return ""
        return runCatching {
            val missingSubs = subs.filter { sub ->
                dao.getCachedMunicipalityPack(sub.municipalityId) == null
            }
            if (missingSubs.isEmpty()) {
                return@runCatching "選択中自治体のパックキャッシュは端末内に揃っています。"
            }
            val repo = HomePaperRepository(context, dao)
            val catalogOutcome = repo.syncMunicipalityCatalog(forceRefresh = true)
            var refetched = 0
            for (sub in missingSubs) {
                val catalogItem = catalogOutcome.items.firstOrNull { item ->
                    !item.isFictional && (
                        item.municipalityId == sub.municipalityId ||
                            (sub.municipalityCode.isNotBlank() && item.municipalityCode == sub.municipalityCode)
                        )
                }
                if (catalogItem != null) {
                    val outcome = repo.loadMunicipalityPack(catalogItem, forceNetworkRefresh = false)
                    if (outcome.payload != null) {
                        refetched++
                    }
                }
            }
            if (refetched == missingSubs.size) {
                "選択中の自治体パック（${refetched}件）も再取得しました。"
            } else {
                "一部自治体パックの再取得は未完了ですが、復元した書類と確定ルールはそのまま利用できます。"
            }
        }.getOrElse {
            "オフライン等のため自治体パック再取得はスキップしましたが、復元した書類と確定ルールはそのまま利用できます。"
        }
    }

    private fun createGenerationId(epochMillis: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return "${fmt.format(Date(epochMillis))}_${UUID.randomUUID().toString().take(8)}"
    }

    companion object {
        private val executionMutex = Mutex()

        fun isOperationInProgress(): Boolean = executionMutex.isLocked
    }
}
