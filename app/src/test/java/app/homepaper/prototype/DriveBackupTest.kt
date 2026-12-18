package app.homepaper.prototype

import app.homepaper.prototype.data.backup.DriveAppDataClient
import app.homepaper.prototype.data.backup.DriveErrorKind
import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.data.local.FeedbackMemoEntity
import app.homepaper.prototype.data.local.MunicipalitySubscriptionEntity
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.backup.BackupAppSettings
import app.homepaper.prototype.domain.backup.BackupArchiveCodec
import app.homepaper.prototype.domain.backup.BackupDirectorySwapper
import app.homepaper.prototype.domain.backup.BackupGenerationPolicy
import app.homepaper.prototype.domain.backup.BackupValidationResult
import app.homepaper.prototype.domain.backup.DriveBackupConfig
import app.homepaper.prototype.domain.backup.RemoteBackupGeneration
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveBackupTest {

    @Test
    fun structuredExportAndRoundtrip_includesRealUserDataAndExcludesDummyFictionalAndTempFiles() {
        val root = Files.createTempDirectory("homepaper_backup_rt").toFile()
        try {
            val docsDir = File(root, "files/documents").apply { mkdirs() }
            val cacheDir = File(root, "cache/temp").apply { mkdirs() }

            val realImg = File(docsDir, "real_doc_p1.jpg").apply {
                writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x7F, 0x55))
            }
            val outsideTempImg = File(cacheDir, "temp_scan.jpg").apply {
                writeBytes(byteArrayOf(0x09, 0x08))
            }
            val dummyImg = File(docsDir, "dummy_doc_p1.jpg").apply {
                writeBytes(byteArrayOf(0x11, 0x22))
            }

            val docs = listOf(
                DocumentEntity(
                    id = 10L,
                    title = "令和8年度 保育園年間予定表",
                    docType = "NURSERY",
                    imagePathsJoined = "${realImg.absolutePath}\n${outsideTempImg.absolutePath}",
                    ocrFullText = "4月8日 入園式\n持ち物: 上履き・タオル",
                    ocrLayoutSerialized = "{\"pages\":[{\"pageIndex\":0}]}",
                    detectedDistrictsCsv = "A地区",
                    importedAtEpochMillis = 1_770_000_000_000L,
                    isConfirmed = true,
                    isDummy = false,
                    extractionSourceNote = "OCR抽出",
                ),
                DocumentEntity(
                    id = 99L,
                    title = "開発用デモ（架空）",
                    docType = "GARBAGE",
                    imagePathsJoined = dummyImg.absolutePath,
                    ocrFullText = "架空テキスト",
                    ocrLayoutSerialized = "{}",
                    detectedDistrictsCsv = "",
                    importedAtEpochMillis = 1_770_000_001_000L,
                    isConfirmed = true,
                    isDummy = true,
                    extractionSourceNote = "DEMO",
                ),
            )

            val facts = listOf(
                FactEntity(
                    id = 1L,
                    documentId = 10L,
                    category = "持ち物",
                    itemName = "通園バッグ",
                    value = "毎週月曜持参",
                    note = "記名必須",
                    sourcePage = 0,
                    highlightBoxEncoded = "0.1,0.2,0.5,0.3",
                    confidence = "HIGH",
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = false,
                ),
                FactEntity(
                    id = 2L,
                    documentId = 99L,
                    category = "持ち物",
                    itemName = "ダミー項目",
                    value = "除外されるべき",
                    isDummy = true,
                ),
            )

            val contacts = listOf(
                ContactEntity(
                    id = 1L,
                    documentId = 10L,
                    name = "さくら保育園 事務室",
                    role = "欠席連絡",
                    phone = "03-0000-0000",
                    email = "desk@example.invalid",
                    url = "https://example.invalid",
                    address = "架空町1-2-3",
                    note = "8:30まで",
                    sourcePage = 0,
                    highlightBoxEncoded = "",
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = false,
                ),
                ContactEntity(
                    id = 2L,
                    documentId = 99L,
                    name = "ダミー連絡先",
                    isDummy = true,
                ),
            )

            val rules = listOf(
                ScheduleRuleEntity(
                    id = 20L,
                    documentId = 10L,
                    name = "燃えるごみ（自治体）",
                    category = "GARBAGE",
                    recurrenceType = "WEEKLY",
                    weekdaysCsv = "TUESDAY,FRIDAY",
                    nthWeeksCsv = "",
                    nthWeekday = "",
                    monthOfYear = null,
                    dayOfMonth = null,
                    oneOffDateIso = null,
                    timeWindow = "朝8時まで",
                    notifyHour = 6,
                    notifyMinute = 45,
                    notifyDayBefore = true,
                    enabled = true,
                    sourcePage = null,
                    highlightBoxEncoded = "",
                    districtTag = "",
                    extractionReason = "自治体データ",
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = false,
                    sourceType = "MUNICIPALITY",
                    municipalityId = "23206-kasugai",
                    areaId = "kasugai-a",
                    municipalityRuleKey = "burnable",
                    packVersion = 2,
                    isUserModified = true,
                    monthParity = "ODD",
                    specificMonthsCsv = "1,3,5,7,9,11",
                    monthNthOverridesCsv = "1:2",
                ),
                ScheduleRuleEntity(
                    id = 999L,
                    documentId = 99L,
                    name = "ダミールール",
                    category = "GARBAGE",
                    recurrenceType = "WEEKLY",
                    weekdaysCsv = "MONDAY",
                    isConfirmed = true,
                    isDummy = true,
                    sourceType = "DUMMY",
                ),
            )

            val exceptions = listOf(
                ScheduleExceptionEntity(
                    id = 1L,
                    ruleId = 20L,
                    skipDateIso = "2026-01-01",
                    substituteDateIso = "2026-01-05",
                    reason = "年末年始振替",
                    isDummy = false,
                ),
                ScheduleExceptionEntity(
                    id = 2L,
                    ruleId = 999L,
                    skipDateIso = "2026-02-01",
                    substituteDateIso = null,
                    reason = "ダミー例外",
                    isDummy = true,
                ),
            )

            val memos = listOf(
                FeedbackMemoEntity(
                    id = 1L,
                    documentId = 10L,
                    summary = "認識精度OK",
                    detail = "表が正しく読めた",
                    createdAtEpochMillis = 1_770_000_005_000L,
                ),
            )

            val subscriptions = listOf(
                MunicipalitySubscriptionEntity(
                    municipalityId = "23206-kasugai",
                    displayName = "愛知県春日井市",
                    isFictional = false,
                    areaId = "kasugai-a",
                    areaName = "A地区",
                    installedPackVersion = 2,
                    installedPackHash = "abc123",
                    lastCheckedEpochMillis = 1_770_000_010_000L,
                    installedAtEpochMillis = 1_770_000_009_000L,
                ),
                MunicipalitySubscriptionEntity(
                    municipalityId = "fictional-hoshizora",
                    displayName = "星空市【架空】",
                    isFictional = true,
                    areaId = "west",
                    areaName = "西区",
                    installedPackVersion = 1,
                    installedPackHash = "fictional",
                    lastCheckedEpochMillis = 1_770_000_010_000L,
                    installedAtEpochMillis = 1_770_000_009_000L,
                ),
            )

            val settings = BackupAppSettings(
                defaultNotifyHour = 19,
                defaultNotifyMinute = 15,
                defaultNotifyDayBefore = true,
                notificationsEnabledHint = true,
            )

            val (payload, imageMap) = BackupArchiveCodec.buildUserDataPayload(
                documents = docs,
                facts = facts,
                contacts = contacts,
                scheduleRules = rules,
                scheduleExceptions = exceptions,
                feedbackMemos = memos,
                municipalitySubscriptions = subscriptions,
                municipalityCodeLookup = mapOf("23206-kasugai" to "232068"),
                appSettings = settings,
                allowedImageRootDir = docsDir,
            )

            // Verify exclusions
            assertEquals(1, payload.documents.size)
            assertEquals(1, payload.documents[0].imageArchivePaths.size)
            assertEquals(1, imageMap.size)
            assertFalse(imageMap.values.any { it.name.contains("temp") || it.name.contains("dummy") })
            assertEquals(1, payload.facts.size)
            assertEquals(1, payload.contacts.size)
            assertEquals(1, payload.scheduleRules.size)
            assertEquals(1, payload.scheduleExceptions.size)
            assertEquals(1, payload.feedbackMemos.size)
            assertEquals(1, payload.municipalitySubscriptions.size)
            assertEquals("232068", payload.municipalitySubscriptions[0].municipalityCode)

            // Write ZIP & validate + extract
            val zipFile = File(root, "backup.zip")
            val writeResult = BackupArchiveCodec.writeArchive(
                payload = payload,
                imageFilesByArchivePath = imageMap,
                outputZipFile = zipFile,
                appVersionCode = 6,
                appVersionName = "6.0",
                createdAtEpochMillis = 1_770_000_020_000L,
                generationId = "20260201T000000Z_1234abcd",
            )

            val extractDir = File(root, "extracted_images")
            val validation = BackupArchiveCodec.validateAndExtractArchive(
                zipFile = zipFile,
                extractImagesDir = extractDir,
                expectedZipSha256 = writeResult.zipSha256,
            )

            assertTrue(validation is BackupValidationResult.Valid)
            val valid = validation as BackupValidationResult.Valid
            assertEquals(DriveBackupConfig.BACKUP_SCHEMA_VERSION, valid.manifest.schemaVersion)
            assertTrue(valid.manifest.complete)
            assertEquals("令和8年度 保育園年間予定表", valid.payload.documents[0].title)
            assertEquals("NURSERY", valid.payload.documents[0].docType)
            assertTrue(valid.payload.documents[0].ocrFullText.contains("入園式"))
            assertEquals("{\"pages\":[{\"pageIndex\":0}]}", valid.payload.documents[0].ocrLayoutSerialized)

            val restoredRule = valid.payload.scheduleRules[0]
            assertTrue(restoredRule.isUserModified)
            assertEquals("MUNICIPALITY", restoredRule.sourceType)
            assertEquals("23206-kasugai", restoredRule.municipalityId)
            assertEquals("ODD", restoredRule.monthParity)
            assertEquals("1,3,5,7,9,11", restoredRule.specificMonthsCsv)
            assertEquals("1:2", restoredRule.monthNthOverridesCsv)
            assertEquals(6, restoredRule.notifyHour)
            assertEquals(45, restoredRule.notifyMinute)
            assertTrue(restoredRule.notifyDayBefore)

            assertEquals(19, valid.payload.appSettings.defaultNotifyHour)
            assertEquals(15, valid.payload.appSettings.defaultNotifyMinute)
            assertTrue(valid.payload.appSettings.defaultNotifyDayBefore)

            val extractedImg = valid.extractedImagesByArchivePath.values.single()
            assertArrayEquals(realImg.readBytes(), extractedImg.readBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun archiveValidation_detectsTamperedHashIncompleteArchiveZipSlipAndUnsupportedSchema() {
        val root = Files.createTempDirectory("homepaper_backup_val").toFile()
        try {
            val docsDir = File(root, "docs").apply { mkdirs() }
            val imgFile = File(docsDir, "p1.jpg").apply { writeBytes(byteArrayOf(10, 20, 30, 40)) }
            val (payload, imageMap) = BackupArchiveCodec.buildUserDataPayload(
                documents = listOf(
                    DocumentEntity(
                        id = 1L,
                        title = "テスト書類",
                        docType = "OTHER",
                        imagePathsJoined = imgFile.absolutePath,
                    )
                ),
                facts = emptyList(),
                contacts = emptyList(),
                scheduleRules = emptyList(),
                scheduleExceptions = emptyList(),
                feedbackMemos = emptyList(),
                municipalitySubscriptions = emptyList(),
                municipalityCodeLookup = emptyMap(),
                appSettings = BackupAppSettings(),
                allowedImageRootDir = docsDir,
            )

            // 1. Whole-ZIP SHA mismatch
            val validZip = File(root, "valid.zip")
            BackupArchiveCodec.writeArchive(
                payload = payload,
                imageFilesByArchivePath = imageMap,
                outputZipFile = validZip,
                appVersionCode = 6,
                appVersionName = "6.0",
                createdAtEpochMillis = 1000L,
                generationId = "gen1",
            )
            val wrongZipRes = BackupArchiveCodec.validateAndExtractArchive(
                zipFile = validZip,
                extractImagesDir = File(root, "ex1"),
                expectedZipSha256 = "0".repeat(64),
            )
            assertTrue(wrongZipRes is BackupValidationResult.HashMismatch)

            // 2. Tampered data.json fails per-file SHA check
            val tamperedDataZip = File(root, "tampered_data.zip")
            rewriteZipWithModification(validZip, tamperedDataZip) { name, bytes ->
                if (name == BackupArchiveCodec.DATA_ENTRY) {
                    bytes.toString(Charsets.UTF_8).replace("テスト書類", "改ざん書類").toByteArray(Charsets.UTF_8)
                } else {
                    bytes
                }
            }
            val tamperedDataRes = BackupArchiveCodec.validateAndExtractArchive(
                zipFile = tamperedDataZip,
                extractImagesDir = File(root, "ex2"),
            )
            assertTrue(tamperedDataRes is BackupValidationResult.HashMismatch)
            assertEquals(BackupArchiveCodec.DATA_ENTRY, (tamperedDataRes as BackupValidationResult.HashMismatch).filePath)

            // 3. Incomplete manifest (complete=false) rejected
            val incompleteZip = File(root, "incomplete.zip")
            BackupArchiveCodec.writeArchive(
                payload = payload,
                imageFilesByArchivePath = imageMap,
                outputZipFile = incompleteZip,
                appVersionCode = 6,
                appVersionName = "6.0",
                createdAtEpochMillis = 1000L,
                generationId = "gen2",
                markComplete = false,
            )
            val incompleteRes = BackupArchiveCodec.validateAndExtractArchive(
                zipFile = incompleteZip,
                extractImagesDir = File(root, "ex3"),
            )
            assertTrue(incompleteRes is BackupValidationResult.IncompleteArchive)

            // 4. Unsupported schemaVersion rejected cleanly
            val futureSchemaZip = File(root, "future_schema.zip")
            rewriteZipWithModification(validZip, futureSchemaZip) { name, bytes ->
                if (name == BackupArchiveCodec.MANIFEST_ENTRY) {
                    bytes.toString(Charsets.UTF_8)
                        .replace("\"schemaVersion\":1", "\"schemaVersion\":99")
                        .toByteArray(Charsets.UTF_8)
                } else {
                    bytes
                }
            }
            val futureSchemaRes = BackupArchiveCodec.validateAndExtractArchive(
                zipFile = futureSchemaZip,
                extractImagesDir = File(root, "ex4"),
            )
            assertTrue(futureSchemaRes is BackupValidationResult.UnsupportedSchemaVersion)
            assertEquals(99, (futureSchemaRes as BackupValidationResult.UnsupportedSchemaVersion).foundVersion)

            // 5. Zip Slip traversal entry rejected
            val zipSlipFile = File(root, "zipslip.zip")
            ZipOutputStream(FileOutputStream(zipSlipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("../evil.txt"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
            val zipSlipRes = BackupArchiveCodec.validateAndExtractArchive(
                zipFile = zipSlipFile,
                extractImagesDir = File(root, "ex5"),
            )
            assertTrue(zipSlipRes is BackupValidationResult.InvalidArchive)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun generationPolicy_retainsMax3ValidAndIgnoresIncompleteTempUploads() {
        val validSha = "a".repeat(64)
        val gen1 = completeGen("id1", 1000L, validSha)
        val gen2 = completeGen("id2", 2000L, validSha)
        val gen3 = completeGen("id3", 3000L, validSha)
        val gen4 = completeGen("id4", 4000L, validSha)
        // Newer incomplete temp upload must NEVER become latest or evict valid generations
        val newerTmpUploading = RemoteBackupGeneration(
            driveFileId = "tmp_id",
            fileName = "${DriveBackupConfig.BACKUP_TMP_PREFIX}20260201_9999.zip",
            generationId = "tmp_gen",
            status = BackupGenerationPolicy.STATUS_UPLOADING,
            schemaVersion = 1,
            appVersionCode = 6,
            appVersionName = "6.0",
            createdAtEpochMillis = 9999L,
            sizeBytes = 1234L,
            zipSha256 = validSha,
            documentCount = 1,
            imageCount = 1,
            ruleCount = 1,
            otherRecordCount = 0,
        )
        // Missing SHA even if named complete must be ignored
        val missingSha = completeGen("bad_sha", 8000L, "")

        val all = listOf(gen1, gen2, gen3, gen4, newerTmpUploading, missingSha)

        val latest = BackupGenerationPolicy.selectLatestValidGeneration(all)
        assertNotNull(latest)
        assertEquals("id4", latest!!.driveFileId)

        val validList = BackupGenerationPolicy.selectValidGenerationsNewestFirst(all)
        assertEquals(listOf("id4", "id3", "id2", "id1"), validList.map { it.driveFileId })

        val obsolete = BackupGenerationPolicy.computeObsoleteCompleteFileIds(all, maxGenerations = 3)
        assertEquals(listOf("id1"), obsolete)

        val staleTmps = BackupGenerationPolicy.computeStaleTempFileIds(
            all = listOf(
                newerTmpUploading, // createdAt 9999 -> NOT stale at 20000
                newerTmpUploading.copy(driveFileId = "stale_tmp", createdAtEpochMillis = 1000L),
            ),
            nowEpochMillis = 1000L + DriveBackupConfig.STALE_TMP_AGE_MILLIS + 10L,
        )
        assertEquals(listOf("stale_tmp"), staleTmps)
    }

    @Test
    fun rollbackDirectorySwapper_restoresOriginalFilesWhenMidRestoreFails() {
        val root = Files.createTempDirectory("homepaper_rollback_test").toFile()
        try {
            val targetDir = File(root, "documents").apply { mkdirs() }
            val incomingDir = File(root, "incoming").apply { mkdirs() }
            val rollbackDir = File(root, "rollback")

            val originalFile = File(targetDir, "original.jpg").apply {
                writeBytes(byteArrayOf(1, 2, 3, 4))
            }
            File(incomingDir, "new_restored.jpg").writeBytes(byteArrayOf(9, 8, 7))

            var threw = false
            try {
                BackupDirectorySwapper.executeWithRollback(
                    targetDir = targetDir,
                    incomingDir = incomingDir,
                    rollbackDir = rollbackDir,
                    onAfterFilesCopied = {
                        throw IllegalStateException("simulated DB transaction failure before commit")
                    },
                )
            } catch (_: IllegalStateException) {
                threw = true
            }

            assertTrue(threw)
            // Original file must be intact and incoming file must be gone
            assertTrue(originalFile.exists())
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), originalFile.readBytes())
            assertFalse(File(targetDir, "new_restored.jpg").exists())
            // Rollback directory remains preserved until explicit cleanup or retry
            assertTrue(File(rollbackDir, "original.jpg").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun driveClient_parsesAppDataFilesJsonAndClassifiesHttpErrors() {
        val validSha = "b".repeat(64)
        val listJson = """
            {
              "files": [
                {
                  "id": "file_123",
                  "name": "homepaper_backup_v1_20260201T000000Z_abc.zip",
                  "size": "4096",
                  "sha256Checksum": "$validSha",
                  "appProperties": {
                    "status": "complete",
                    "generationId": "20260201T000000Z_abc",
                    "schemaVersion": "1",
                    "appVersionCode": "6",
                    "appVersionName": "6.0",
                    "createdAtEpochMillis": "1770000000000",
                    "zipSha256": "$validSha",
                    "docCount": "3",
                    "imageCount": "5",
                    "ruleCount": "7",
                    "otherCount": "2"
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = DriveAppDataClient.parseFileListJson(listJson)
        assertEquals(1, parsed.size)
        assertEquals("file_123", parsed[0].driveFileId)
        assertEquals(3, parsed[0].documentCount)
        assertEquals(5, parsed[0].imageCount)
        assertEquals(7, parsed[0].ruleCount)
        assertEquals(2, parsed[0].otherRecordCount)
        assertTrue(BackupGenerationPolicy.isCompleteValidGeneration(parsed[0]))

        val e401 = DriveAppDataClient.classifyHttpError(401, "{}")
        assertEquals(DriveErrorKind.UNAUTHORIZED, e401.kind)
        assertTrue(e401.requiresReauth)

        val eQuota = DriveAppDataClient.classifyHttpError(403, """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""")
        assertEquals(DriveErrorKind.STORAGE_QUOTA_EXCEEDED, eQuota.kind)
        assertFalse(eQuota.requiresReauth)

        val eApiDisabled = DriveAppDataClient.classifyHttpError(403, """{"error":{"errors":[{"reason":"accessNotConfigured"}]}}""")
        assertEquals(DriveErrorKind.DRIVE_API_NOT_ENABLED, eApiDisabled.kind)

        val eRevoked = DriveAppDataClient.classifyHttpError(403, """{"error":{"errors":[{"reason":"insufficientPermissions"}]}}""")
        assertEquals(DriveErrorKind.CONSENT_REVOKED_OR_FORBIDDEN, eRevoked.kind)
        assertTrue(eRevoked.requiresReauth)

        val e503 = DriveAppDataClient.classifyHttpError(503, "Service Unavailable")
        assertEquals(DriveErrorKind.NETWORK_OR_SERVER, e503.kind)
        assertTrue(e503.isRetryable)
    }

    private fun completeGen(id: String, createdAt: Long, sha: String): RemoteBackupGeneration =
        RemoteBackupGeneration(
            driveFileId = id,
            fileName = "${DriveBackupConfig.BACKUP_FILE_PREFIX}$id.zip",
            generationId = id,
            status = BackupGenerationPolicy.STATUS_COMPLETE,
            schemaVersion = 1,
            appVersionCode = 6,
            appVersionName = "6.0",
            createdAtEpochMillis = createdAt,
            sizeBytes = 2048L,
            zipSha256 = sha,
            documentCount = 1,
            imageCount = 1,
            ruleCount = 1,
            otherRecordCount = 0,
        )

    private fun rewriteZipWithModification(
        sourceZip: File,
        destZip: File,
        transform: (entryName: String, originalBytes: ByteArray) -> ByteArray,
    ) {
        ZipFile(sourceZip).use { zf ->
            ZipOutputStream(FileOutputStream(destZip)).use { zos ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val bytes = zf.getInputStream(entry).use { it.readBytes() }
                    val updated = transform(entry.name, bytes)
                    zos.putNextEntry(ZipEntry(entry.name))
                    zos.write(updated)
                    zos.closeEntry()
                }
            }
        }
    }
}
