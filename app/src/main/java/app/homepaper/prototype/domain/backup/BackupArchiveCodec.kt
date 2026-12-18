package app.homepaper.prototype.domain.backup

import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.data.local.FeedbackMemoEntity
import app.homepaper.prototype.data.local.MunicipalitySubscriptionEntity
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.municipality.JsonObj
import app.homepaper.prototype.domain.municipality.MunicipalityPackMapping
import app.homepaper.prototype.domain.municipality.SimpleJson
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin structured ZIP backup codec with:
 * - manifest.json (schemaVersion, appVersion, createdAt, complete flag, counts, per-file SHA-256)
 * - data.json (Room-independent structured user data + appSettings)
 * - images/<safe_name> (actual document page photos, excluding dummy/cache/temp files)
 * - Zip Slip / path traversal defense, Zip Bomb limits, schema version check, and strict SHA-256 verification.
 */
object BackupArchiveCodec {

    const val MANIFEST_ENTRY = "manifest.json"
    const val DATA_ENTRY = "data.json"
    const val IMAGES_PREFIX = "images/"

    /**
     * Converts current Room user entities into a clean, Room-independent backup payload.
     *
     * Exclusions strictly enforced:
     * - Dummy documents, facts, contacts, schedule rules, exceptions (`isDummy == true`)
     * - Fictional municipality subscriptions (`isFictional == true`)
     * - Temporary camera/cache files outside app-internal document images (when [allowedImageRootDir] is provided)
     * - Municipality catalog/pack caches and national source catalog caches (never accepted here)
     */
    fun buildUserDataPayload(
        documents: List<DocumentEntity>,
        facts: List<FactEntity>,
        contacts: List<ContactEntity>,
        scheduleRules: List<ScheduleRuleEntity>,
        scheduleExceptions: List<ScheduleExceptionEntity>,
        feedbackMemos: List<FeedbackMemoEntity>,
        municipalitySubscriptions: List<MunicipalitySubscriptionEntity>,
        municipalityCodeLookup: Map<String, String>,
        appSettings: BackupAppSettings,
        allowedImageRootDir: File? = null,
    ): Pair<BackupUserDataPayload, Map<String, File>> {
        val realDocs = documents.filter { !it.isDummy }
        val realDocIds = realDocs.map { it.id }.toSet()
        val imageFilesByArchivePath = LinkedHashMap<String, File>()
        val allowedRootCanonical = allowedImageRootDir?.canonicalFile?.path?.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }

        val docRecords = realDocs.map { doc ->
            val archivePaths = mutableListOf<String>()
            doc.imagePaths().forEachIndexed { idx, rawPath ->
                val f = File(rawPath)
                val withinAllowedRoot = allowedRootCanonical == null ||
                    runCatching { f.canonicalFile.path.startsWith(allowedRootCanonical) }.getOrDefault(false)
                if (withinAllowedRoot && f.exists() && f.isFile && f.length() > 0L) {
                    val ext = sanitizeExtension(f.extension)
                    val archivePath = "${IMAGES_PREFIX}doc_${doc.id}_p${idx + 1}.$ext"
                    imageFilesByArchivePath[archivePath] = f
                    archivePaths.add(archivePath)
                }
            }
            BackupDocumentRecord(
                refId = doc.id,
                title = doc.title,
                docType = doc.docType,
                imageArchivePaths = archivePaths,
                ocrFullText = doc.ocrFullText,
                ocrLayoutSerialized = doc.ocrLayoutSerialized,
                detectedDistrictsCsv = doc.detectedDistrictsCsv,
                importedAtEpochMillis = doc.importedAtEpochMillis,
                isConfirmed = doc.isConfirmed,
                extractionSourceNote = doc.extractionSourceNote,
            )
        }

        val factRecords = facts
            .filter { !it.isDummy }
            .filter { it.documentId == null || it.documentId in realDocIds }
            .map { f ->
                BackupFactRecord(
                    documentRefId = f.documentId,
                    category = f.category,
                    itemName = f.itemName,
                    value = f.value,
                    note = f.note,
                    sourcePage = f.sourcePage,
                    highlightBoxEncoded = f.highlightBoxEncoded,
                    confidence = f.confidence,
                    needsReview = f.needsReview,
                    isConfirmed = f.isConfirmed,
                )
            }

        val contactRecords = contacts
            .filter { !it.isDummy }
            .filter { it.documentId == null || it.documentId in realDocIds }
            .map { c ->
                BackupContactRecord(
                    documentRefId = c.documentId,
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
                )
            }

        val realRules = scheduleRules
            .filter { !it.isDummy }
            .filter { it.documentId == null || it.documentId in realDocIds }
        val realRuleIds = realRules.map { it.id }.toSet()

        val ruleRecords = realRules.map { r ->
            BackupScheduleRuleRecord(
                refId = r.id,
                documentRefId = r.documentId,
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
        }

        val exceptionRecords = scheduleExceptions
            .filter { !it.isDummy && it.ruleId in realRuleIds }
            .map { ex ->
                BackupScheduleExceptionRecord(
                    ruleRefId = ex.ruleId,
                    skipDateIso = ex.skipDateIso,
                    substituteDateIso = ex.substituteDateIso,
                    reason = ex.reason,
                )
            }

        val memoRecords = feedbackMemos.map { m ->
            BackupFeedbackMemoRecord(
                documentRefId = m.documentId?.takeIf { it in realDocIds },
                summary = m.summary,
                detail = m.detail,
                createdAtEpochMillis = m.createdAtEpochMillis,
            )
        }

        val reverseExplicitCode = MunicipalityPackMapping.EXPLICIT_CODE_TO_PACK_ID.entries
            .associate { (code, packId) -> packId to code }

        val subscriptionRecords = municipalitySubscriptions
            .filter { !it.isFictional }
            .map { sub ->
                val resolvedCode = municipalityCodeLookup[sub.municipalityId]
                    ?.takeIf { it.isNotBlank() }
                    ?: reverseExplicitCode[sub.municipalityId]
                    ?: sub.municipalityId.takeWhile { it.isDigit() }.takeIf { it.length == 6 }
                    ?: ""
                BackupMunicipalitySubscriptionRecord(
                    municipalityId = sub.municipalityId,
                    municipalityCode = resolvedCode,
                    displayName = sub.displayName,
                    areaId = sub.areaId,
                    areaName = sub.areaName,
                    installedPackVersion = sub.installedPackVersion,
                    installedPackHash = sub.installedPackHash,
                    lastCheckedEpochMillis = sub.lastCheckedEpochMillis,
                    installedAtEpochMillis = sub.installedAtEpochMillis,
                )
            }

        val payload = BackupUserDataPayload(
            documents = docRecords,
            facts = factRecords,
            contacts = contactRecords,
            scheduleRules = ruleRecords,
            scheduleExceptions = exceptionRecords,
            feedbackMemos = memoRecords,
            municipalitySubscriptions = subscriptionRecords,
            appSettings = appSettings,
        )
        return payload to imageFilesByArchivePath
    }

    /**
     * Writes a complete structured backup ZIP archive (`manifest.json` + `data.json` + `images/<name>`)
     * with per-file SHA-256 digests and computes whole-ZIP SHA-256 for upload verification.
     */
    fun writeArchive(
        payload: BackupUserDataPayload,
        imageFilesByArchivePath: Map<String, File>,
        outputZipFile: File,
        appVersionCode: Int,
        appVersionName: String,
        createdAtEpochMillis: Long,
        generationId: String,
        markComplete: Boolean = true,
    ): ArchiveWriteResult {
        outputZipFile.parentFile?.mkdirs()

        val dataJsonBytes = serializePayloadJson(payload).toByteArray(Charsets.UTF_8)
        val fileDigests = mutableListOf<BackupFileDigest>()
        fileDigests.add(
            BackupFileDigest(
                path = DATA_ENTRY,
                sizeBytes = dataJsonBytes.size.toLong(),
                sha256 = sha256Hex(dataJsonBytes),
            )
        )

        val sortedImageEntries = imageFilesByArchivePath.entries.sortedBy { it.key }
        for ((archivePath, file) in sortedImageEntries) {
            require(isSafeArchivePath(archivePath) && archivePath.startsWith(IMAGES_PREFIX)) {
                "不正な画像アーカイブパスです: $archivePath"
            }
            fileDigests.add(
                BackupFileDigest(
                    path = archivePath,
                    sizeBytes = file.length(),
                    sha256 = sha256Hex(file),
                )
            )
        }

        val manifest = BackupManifest(
            schemaVersion = DriveBackupConfig.BACKUP_SCHEMA_VERSION,
            appVersionCode = appVersionCode,
            appVersionName = appVersionName,
            createdAtEpochMillis = createdAtEpochMillis,
            generationId = generationId,
            complete = markComplete,
            counts = BackupCounts(
                documents = payload.documents.size,
                images = sortedImageEntries.size,
                facts = payload.facts.size,
                contacts = payload.contacts.size,
                scheduleRules = payload.scheduleRules.size,
                scheduleExceptions = payload.scheduleExceptions.size,
                feedbackMemos = payload.feedbackMemos.size,
                municipalitySubscriptions = payload.municipalitySubscriptions.size,
            ),
            files = fileDigests,
        )
        val manifestBytes = serializeManifestJson(manifest).toByteArray(Charsets.UTF_8)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZipFile))).use { zos ->
            // 1. manifest.json
            zos.putNextEntry(ZipEntry(MANIFEST_ENTRY).apply { time = createdAtEpochMillis })
            zos.write(manifestBytes)
            zos.closeEntry()

            // 2. data.json
            zos.putNextEntry(ZipEntry(DATA_ENTRY).apply { time = createdAtEpochMillis })
            zos.write(dataJsonBytes)
            zos.closeEntry()

            // 3. images/*
            val buffer = ByteArray(16 * 1024)
            for ((archivePath, imageFile) in sortedImageEntries) {
                zos.putNextEntry(ZipEntry(archivePath).apply { time = createdAtEpochMillis })
                BufferedInputStream(FileInputStream(imageFile)).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zos.write(buffer, 0, read)
                    }
                }
                zos.closeEntry()
            }
        }

        val zipSha256 = sha256Hex(outputZipFile)
        return ArchiveWriteResult(
            zipFile = outputZipFile,
            manifest = manifest,
            zipSizeBytes = outputZipFile.length(),
            zipSha256 = zipSha256,
        )
    }

    /**
     * Validates a downloaded backup ZIP archive before any local user data is modified:
     * 1. Optional whole-ZIP SHA-256 verification.
     * 2. Zip Slip / path traversal & Zip Bomb entry/size checks.
     * 3. `manifest.json` schemaVersion check (`1..BACKUP_SCHEMA_VERSION`) and `complete == true`.
     * 4. Strict per-file existence, byte-size, and SHA-256 digest verification for `data.json` and every image.
     * 5. Structured `data.json` deserialization.
     */
    fun validateAndExtractArchive(
        zipFile: File,
        extractImagesDir: File,
        expectedZipSha256: String? = null,
    ): BackupValidationResult {
        if (!zipFile.exists() || !zipFile.isFile || zipFile.length() <= 0L) {
            return BackupValidationResult.InvalidArchive("バックアップファイルが見つからないか空です。")
        }

        if (!expectedZipSha256.isNullOrBlank()) {
            val actualZipHash = sha256Hex(zipFile)
            if (!actualZipHash.equals(expectedZipSha256.trim(), ignoreCase = true)) {
                return BackupValidationResult.HashMismatch(
                    filePath = zipFile.name,
                    expectedSha256 = expectedZipSha256.trim().lowercase(Locale.US),
                    actualSha256 = actualZipHash,
                )
            }
        }

        extractImagesDir.mkdirs()
        val extractRootCanonical = extractImagesDir.canonicalFile.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }

        var manifestBytes: ByteArray? = null
        var dataBytes: ByteArray? = null
        val actualFileDigests = LinkedHashMap<String, BackupFileDigest>()
        val extractedImages = LinkedHashMap<String, File>()

        var entryCount = 0
        var totalUncompressed = 0L

        try {
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }
                    entryCount++
                    if (entryCount > DriveBackupConfig.MAX_ARCHIVE_ENTRIES) {
                        return BackupValidationResult.InvalidArchive("アーカイブ内のファイル数が上限を超えています。")
                    }

                    val name = entry.name
                    if (!isSafeArchivePath(name)) {
                        return BackupValidationResult.InvalidArchive("不正なファイルパスが含まれています: $name")
                    }
                    if (actualFileDigests.containsKey(name) ||
                        (name == MANIFEST_ENTRY && manifestBytes != null)
                    ) {
                        return BackupValidationResult.InvalidArchive("重複エントリが含まれています: $name")
                    }

                    when {
                        name == MANIFEST_ENTRY || name == DATA_ENTRY -> {
                            val baos = ByteArrayOutputStream()
                            val md = MessageDigest.getInstance("SHA-256")
                            var entrySize = 0L
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                entrySize += read
                                totalUncompressed += read
                                if (totalUncompressed > DriveBackupConfig.MAX_ARCHIVE_UNCOMPRESSED_BYTES) {
                                    return BackupValidationResult.InvalidArchive("アーカイブ展開サイズが上限を超えています。")
                                }
                                baos.write(buffer, 0, read)
                                md.update(buffer, 0, read)
                            }
                            val bytes = baos.toByteArray()
                            if (name == MANIFEST_ENTRY) {
                                manifestBytes = bytes
                            } else {
                                dataBytes = bytes
                                actualFileDigests[name] = BackupFileDigest(
                                    path = name,
                                    sizeBytes = entrySize,
                                    sha256 = toHex(md.digest()),
                                )
                            }
                        }

                        name.startsWith(IMAGES_PREFIX) -> {
                            val relName = name.removePrefix(IMAGES_PREFIX)
                            if (relName.isBlank() || relName.contains('/')) {
                                return BackupValidationResult.InvalidArchive("不正な画像パスが含まれています: $name")
                            }
                            val outFile = File(extractImagesDir, relName)
                            if (!outFile.canonicalFile.path.startsWith(extractRootCanonical)) {
                                return BackupValidationResult.InvalidArchive("展開先ディレクトリ外のパスが検出されました: $name")
                            }
                            val md = MessageDigest.getInstance("SHA-256")
                            var entrySize = 0L
                            BufferedOutputStream(FileOutputStream(outFile)).use { fos ->
                                while (true) {
                                    val read = zis.read(buffer)
                                    if (read <= 0) break
                                    entrySize += read
                                    totalUncompressed += read
                                    if (totalUncompressed > DriveBackupConfig.MAX_ARCHIVE_UNCOMPRESSED_BYTES) {
                                        return BackupValidationResult.InvalidArchive("アーカイブ展開サイズが上限を超えています。")
                                    }
                                    fos.write(buffer, 0, read)
                                    md.update(buffer, 0, read)
                                }
                            }
                            actualFileDigests[name] = BackupFileDigest(
                                path = name,
                                sizeBytes = entrySize,
                                sha256 = toHex(md.digest()),
                            )
                            extractedImages[name] = outFile
                        }

                        else -> {
                            return BackupValidationResult.InvalidArchive("未知のアーカイブエントリが含まれています: $name")
                        }
                    }
                    zis.closeEntry()
                }
            }
        } catch (e: Exception) {
            return BackupValidationResult.InvalidArchive(
                "ZIPアーカイブの読み込みに失敗しました: ${e.localizedMessage ?: "破損データ"}",
            )
        }

        val rawManifestBytes = manifestBytes
            ?: return BackupValidationResult.IncompleteArchive("manifest.json が含まれていません。")

        val manifest = try {
            parseManifestJson(rawManifestBytes.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            return BackupValidationResult.InvalidArchive("manifest.json の解析に失敗しました: ${e.localizedMessage}")
        }

        if (manifest.schemaVersion <= 0 || manifest.schemaVersion > DriveBackupConfig.BACKUP_SCHEMA_VERSION) {
            return BackupValidationResult.UnsupportedSchemaVersion(
                foundVersion = manifest.schemaVersion,
                maxSupportedVersion = DriveBackupConfig.BACKUP_SCHEMA_VERSION,
            )
        }

        if (!manifest.complete) {
            return BackupValidationResult.IncompleteArchive("バックアップが完了状態（complete=true）ではありません。")
        }

        if (manifest.files.none { it.path == DATA_ENTRY }) {
            return BackupValidationResult.IncompleteArchive("manifest に data.json のハッシュ記録がありません。")
        }

        for (expected in manifest.files) {
            if (!isSafeArchivePath(expected.path)) {
                return BackupValidationResult.InvalidArchive("manifest に不正なパスが含まれています: ${expected.path}")
            }
            val actual = actualFileDigests[expected.path]
                ?: return BackupValidationResult.IncompleteArchive("必要なファイルが不足しています: ${expected.path}")
            if (actual.sizeBytes != expected.sizeBytes ||
                !actual.sha256.equals(expected.sha256, ignoreCase = true)
            ) {
                return BackupValidationResult.HashMismatch(
                    filePath = expected.path,
                    expectedSha256 = expected.sha256,
                    actualSha256 = actual.sha256,
                )
            }
        }

        // Reject unverified extra files not listed in manifest
        val manifestPathSet = manifest.files.map { it.path }.toSet()
        val unlisted = actualFileDigests.keys.firstOrNull { it !in manifestPathSet }
        if (unlisted != null) {
            return BackupValidationResult.InvalidArchive("manifest 未記載のファイルが含まれています: $unlisted")
        }

        val rawDataBytes = dataBytes
            ?: return BackupValidationResult.IncompleteArchive("data.json が含まれていません。")

        val payload = try {
            parsePayloadJson(rawDataBytes.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            return BackupValidationResult.InvalidArchive("data.json の解析に失敗しました: ${e.localizedMessage}")
        }

        return BackupValidationResult.Valid(
            manifest = manifest,
            payload = payload,
            extractedImagesByArchivePath = extractedImages,
        )
    }

    fun isSafeArchivePath(path: String): Boolean {
        if (path.isBlank()) return false
        if (path.startsWith("/") || path.startsWith("\\")) return false
        if (path.contains('\u0000') || path.contains('\\')) return false
        val segments = path.split('/')
        return segments.all { seg -> seg.isNotEmpty() && seg != "." && seg != ".." }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return toHex(digest)
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        BufferedInputStream(FileInputStream(file)).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                md.update(buffer, 0, read)
            }
        }
        return toHex(md.digest())
    }

    internal fun serializeManifestJson(manifest: BackupManifest): String {
        val root = linkedMapOf<String, Any?>(
            "schemaVersion" to manifest.schemaVersion,
            "appVersionCode" to manifest.appVersionCode,
            "appVersionName" to manifest.appVersionName,
            "createdAtEpochMillis" to manifest.createdAtEpochMillis,
            "generationId" to manifest.generationId,
            "complete" to manifest.complete,
            "counts" to linkedMapOf<String, Any?>(
                "documents" to manifest.counts.documents,
                "images" to manifest.counts.images,
                "facts" to manifest.counts.facts,
                "contacts" to manifest.counts.contacts,
                "scheduleRules" to manifest.counts.scheduleRules,
                "scheduleExceptions" to manifest.counts.scheduleExceptions,
                "feedbackMemos" to manifest.counts.feedbackMemos,
                "municipalitySubscriptions" to manifest.counts.municipalitySubscriptions,
            ),
            "files" to manifest.files.map { digest ->
                linkedMapOf<String, Any?>(
                    "path" to digest.path,
                    "sizeBytes" to digest.sizeBytes,
                    "sha256" to digest.sha256,
                )
            },
        )
        return SimpleJson.canonicalize(root)
    }

    internal fun parseManifestJson(json: String): BackupManifest {
        val root = SimpleJson.parseObject(json)
        val countsObj = root.objectOrNull("counts")
        val filesArr = root.arrayOrNull("files").orEmpty().map { item ->
            val obj = item as? JsonObj ?: throw IllegalArgumentException("files要素が不正です。")
            BackupFileDigest(
                path = obj.stringOrBlank("path"),
                sizeBytes = obj.longOrNull("sizeBytes") ?: -1L,
                sha256 = obj.stringOrBlank("sha256"),
            )
        }
        return BackupManifest(
            schemaVersion = root.intOrNull("schemaVersion") ?: 0,
            appVersionCode = root.intOrNull("appVersionCode") ?: 0,
            appVersionName = root.stringOrBlank("appVersionName"),
            createdAtEpochMillis = root.longOrNull("createdAtEpochMillis") ?: 0L,
            generationId = root.stringOrBlank("generationId"),
            complete = root.boolOrFalse("complete"),
            counts = BackupCounts(
                documents = countsObj?.intOrNull("documents") ?: 0,
                images = countsObj?.intOrNull("images") ?: 0,
                facts = countsObj?.intOrNull("facts") ?: 0,
                contacts = countsObj?.intOrNull("contacts") ?: 0,
                scheduleRules = countsObj?.intOrNull("scheduleRules") ?: 0,
                scheduleExceptions = countsObj?.intOrNull("scheduleExceptions") ?: 0,
                feedbackMemos = countsObj?.intOrNull("feedbackMemos") ?: 0,
                municipalitySubscriptions = countsObj?.intOrNull("municipalitySubscriptions") ?: 0,
            ),
            files = filesArr,
        )
    }

    internal fun serializePayloadJson(payload: BackupUserDataPayload): String {
        val root = linkedMapOf<String, Any?>(
            "documents" to payload.documents.map { d ->
                linkedMapOf<String, Any?>(
                    "refId" to d.refId,
                    "title" to d.title,
                    "docType" to d.docType,
                    "imageArchivePaths" to d.imageArchivePaths,
                    "ocrFullText" to d.ocrFullText,
                    "ocrLayoutSerialized" to d.ocrLayoutSerialized,
                    "detectedDistrictsCsv" to d.detectedDistrictsCsv,
                    "importedAtEpochMillis" to d.importedAtEpochMillis,
                    "isConfirmed" to d.isConfirmed,
                    "extractionSourceNote" to d.extractionSourceNote,
                )
            },
            "facts" to payload.facts.map { f ->
                linkedMapOf<String, Any?>(
                    "documentRefId" to f.documentRefId,
                    "category" to f.category,
                    "itemName" to f.itemName,
                    "value" to f.value,
                    "note" to f.note,
                    "sourcePage" to f.sourcePage,
                    "highlightBoxEncoded" to f.highlightBoxEncoded,
                    "confidence" to f.confidence,
                    "needsReview" to f.needsReview,
                    "isConfirmed" to f.isConfirmed,
                )
            },
            "contacts" to payload.contacts.map { c ->
                linkedMapOf<String, Any?>(
                    "documentRefId" to c.documentRefId,
                    "name" to c.name,
                    "role" to c.role,
                    "phone" to c.phone,
                    "email" to c.email,
                    "url" to c.url,
                    "address" to c.address,
                    "note" to c.note,
                    "sourcePage" to c.sourcePage,
                    "highlightBoxEncoded" to c.highlightBoxEncoded,
                    "needsReview" to c.needsReview,
                    "isConfirmed" to c.isConfirmed,
                )
            },
            "scheduleRules" to payload.scheduleRules.map { r ->
                linkedMapOf<String, Any?>(
                    "refId" to r.refId,
                    "documentRefId" to r.documentRefId,
                    "name" to r.name,
                    "category" to r.category,
                    "recurrenceType" to r.recurrenceType,
                    "weekdaysCsv" to r.weekdaysCsv,
                    "nthWeeksCsv" to r.nthWeeksCsv,
                    "nthWeekday" to r.nthWeekday,
                    "monthOfYear" to r.monthOfYear,
                    "dayOfMonth" to r.dayOfMonth,
                    "oneOffDateIso" to r.oneOffDateIso,
                    "timeWindow" to r.timeWindow,
                    "notifyHour" to r.notifyHour,
                    "notifyMinute" to r.notifyMinute,
                    "notifyDayBefore" to r.notifyDayBefore,
                    "enabled" to r.enabled,
                    "sourcePage" to r.sourcePage,
                    "highlightBoxEncoded" to r.highlightBoxEncoded,
                    "districtTag" to r.districtTag,
                    "extractionReason" to r.extractionReason,
                    "needsReview" to r.needsReview,
                    "isConfirmed" to r.isConfirmed,
                    "sourceType" to r.sourceType,
                    "municipalityId" to r.municipalityId,
                    "areaId" to r.areaId,
                    "municipalityRuleKey" to r.municipalityRuleKey,
                    "packVersion" to r.packVersion,
                    "isUserModified" to r.isUserModified,
                    "monthParity" to r.monthParity,
                    "specificMonthsCsv" to r.specificMonthsCsv,
                    "monthNthOverridesCsv" to r.monthNthOverridesCsv,
                )
            },
            "scheduleExceptions" to payload.scheduleExceptions.map { ex ->
                linkedMapOf<String, Any?>(
                    "ruleRefId" to ex.ruleRefId,
                    "skipDateIso" to ex.skipDateIso,
                    "substituteDateIso" to ex.substituteDateIso,
                    "reason" to ex.reason,
                )
            },
            "feedbackMemos" to payload.feedbackMemos.map { m ->
                linkedMapOf<String, Any?>(
                    "documentRefId" to m.documentRefId,
                    "summary" to m.summary,
                    "detail" to m.detail,
                    "createdAtEpochMillis" to m.createdAtEpochMillis,
                )
            },
            "municipalitySubscriptions" to payload.municipalitySubscriptions.map { s ->
                linkedMapOf<String, Any?>(
                    "municipalityId" to s.municipalityId,
                    "municipalityCode" to s.municipalityCode,
                    "displayName" to s.displayName,
                    "areaId" to s.areaId,
                    "areaName" to s.areaName,
                    "installedPackVersion" to s.installedPackVersion,
                    "installedPackHash" to s.installedPackHash,
                    "lastCheckedEpochMillis" to s.lastCheckedEpochMillis,
                    "installedAtEpochMillis" to s.installedAtEpochMillis,
                )
            },
            "appSettings" to linkedMapOf<String, Any?>(
                "defaultNotifyHour" to payload.appSettings.defaultNotifyHour,
                "defaultNotifyMinute" to payload.appSettings.defaultNotifyMinute,
                "defaultNotifyDayBefore" to payload.appSettings.defaultNotifyDayBefore,
                "notificationsEnabledHint" to payload.appSettings.notificationsEnabledHint,
            ),
        )
        return SimpleJson.canonicalize(root)
    }

    internal fun parsePayloadJson(json: String): BackupUserDataPayload {
        val root = SimpleJson.parseObject(json)

        val documents = root.arrayOrNull("documents").orEmpty().mapNotNull { item ->
            val o = item as? JsonObj ?: return@mapNotNull null
            BackupDocumentRecord(
                refId = o.longOrNull("refId") ?: 0L,
                title = o.stringOrBlank("title"),
                docType = o.stringOrBlank("docType").ifBlank { "OTHER" },
                imageArchivePaths = o.arrayOrNull("imageArchivePaths").orEmpty().mapNotNull { it as? String },
                ocrFullText = o.stringOrBlank("ocrFullText"),
                ocrLayoutSerialized = o.stringOrBlank("ocrLayoutSerialized"),
                detectedDistrictsCsv = o.stringOrBlank("detectedDistrictsCsv"),
                importedAtEpochMillis = o.longOrNull("importedAtEpochMillis") ?: 0L,
                isConfirmed = o.boolOrFalse("isConfirmed"),
                extractionSourceNote = o.stringOrBlank("extractionSourceNote"),
            )
        }

        val facts = root.arrayOrNull("facts").orEmpty().mapNotNull { item ->
            val o = item as? JsonObj ?: return@mapNotNull null
            BackupFactRecord(
                documentRefId = o.longOrNull("documentRefId"),
                category = o.stringOrBlank("category").ifBlank { "その他" },
                itemName = o.stringOrBlank("itemName"),
                value = o.stringOrBlank("value"),
                note = o.stringOrBlank("note"),
                sourcePage = o.intOrNull("sourcePage"),
                highlightBoxEncoded = o.stringOrBlank("highlightBoxEncoded"),
                confidence = o.stringOrBlank("confidence").ifBlank { "UNKNOWN" },
                needsReview = o.boolOrNull("needsReview") ?: true,
                isConfirmed = o.boolOrFalse("isConfirmed"),
            )
        }

        val contacts = root.arrayOrNull("contacts").orEmpty().mapNotNull { item ->
            val o = item as? JsonObj ?: return@mapNotNull null
            BackupContactRecord(
                documentRefId = o.longOrNull("documentRefId"),
                name = o.stringOrBlank("name"),
                role = o.stringOrBlank("role"),
                phone = o.stringOrBlank("phone"),
                email = o.stringOrBlank("email"),
                url = o.stringOrBlank("url"),
                address = o.stringOrBlank("address"),
                note = o.stringOrBlank("note"),
                sourcePage = o.intOrNull("sourcePage"),
                highlightBoxEncoded = o.stringOrBlank("highlightBoxEncoded"),
                needsReview = o.boolOrNull("needsReview") ?: true,
                isConfirmed = o.boolOrFalse("isConfirmed"),
            )
        }

        val rules = root.arrayOrNull("scheduleRules").orEmpty().mapNotNull { item ->
            val o = item as? JsonObj ?: return@mapNotNull null
            BackupScheduleRuleRecord(
                refId = o.longOrNull("refId") ?: 0L,
                documentRefId = o.longOrNull("documentRefId"),
                name = o.stringOrBlank("name"),
                category = o.stringOrBlank("category").ifBlank { "OTHER" },
                recurrenceType = o.stringOrBlank("recurrenceType").ifBlank { "ONE_OFF" },
                weekdaysCsv = o.stringOrBlank("weekdaysCsv"),
                nthWeeksCsv = o.stringOrBlank("nthWeeksCsv"),
                nthWeekday = o.stringOrBlank("nthWeekday"),
                monthOfYear = o.intOrNull("monthOfYear"),
                dayOfMonth = o.intOrNull("dayOfMonth"),
                oneOffDateIso = o.stringOrNull("oneOffDateIso"),
                timeWindow = o.stringOrBlank("timeWindow"),
                notifyHour = o.intOrNull("notifyHour") ?: 7,
                notifyMinute = o.intOrNull("notifyMinute") ?: 30,
                notifyDayBefore = o.boolOrFalse("notifyDayBefore"),
                enabled = o.boolOrNull("enabled") ?: true,
                sourcePage = o.intOrNull("sourcePage"),
                highlightBoxEncoded = o.stringOrBlank("highlightBoxEncoded"),
                districtTag = o.stringOrBlank("districtTag"),
                extractionReason = o.stringOrBlank("extractionReason"),
                needsReview = o.boolOrNull("needsReview") ?: true,
                isConfirmed = o.boolOrFalse("isConfirmed"),
                sourceType = o.stringOrBlank("sourceType").ifBlank { "MANUAL" },
                municipalityId = o.stringOrBlank("municipalityId"),
                areaId = o.stringOrBlank("areaId"),
                municipalityRuleKey = o.stringOrBlank("municipalityRuleKey"),
                packVersion = o.intOrNull("packVersion") ?: 0,
                isUserModified = o.boolOrFalse("isUserModified"),
                monthParity = o.stringOrBlank("monthParity"),
                specificMonthsCsv = o.stringOrBlank("specificMonthsCsv"),
                monthNthOverridesCsv = o.stringOrBlank("monthNthOverridesCsv"),
            )
        }

        val exceptions = root.arrayOrNull("scheduleExceptions").orEmpty().mapNotNull { item ->
            val o = item as? JsonObj ?: return@mapNotNull null
            BackupScheduleExceptionRecord(
                ruleRefId = o.longOrNull("ruleRefId") ?: 0L,
                skipDateIso = o.stringOrBlank("skipDateIso"),
                substituteDateIso = o.stringOrNull("substituteDateIso"),
                reason = o.stringOrBlank("reason"),
            )
        }

        val memos = root.arrayOrNull("feedbackMemos").orEmpty().mapNotNull { item ->
            val o = item as? JsonObj ?: return@mapNotNull null
            BackupFeedbackMemoRecord(
                documentRefId = o.longOrNull("documentRefId"),
                summary = o.stringOrBlank("summary"),
                detail = o.stringOrBlank("detail"),
                createdAtEpochMillis = o.longOrNull("createdAtEpochMillis") ?: 0L,
            )
        }

        val subscriptions = root.arrayOrNull("municipalitySubscriptions").orEmpty().mapNotNull { item ->
            val o = item as? JsonObj ?: return@mapNotNull null
            BackupMunicipalitySubscriptionRecord(
                municipalityId = o.stringOrBlank("municipalityId"),
                municipalityCode = o.stringOrBlank("municipalityCode"),
                displayName = o.stringOrBlank("displayName"),
                areaId = o.stringOrBlank("areaId"),
                areaName = o.stringOrBlank("areaName"),
                installedPackVersion = o.intOrNull("installedPackVersion") ?: 0,
                installedPackHash = o.stringOrBlank("installedPackHash"),
                lastCheckedEpochMillis = o.longOrNull("lastCheckedEpochMillis") ?: 0L,
                installedAtEpochMillis = o.longOrNull("installedAtEpochMillis") ?: 0L,
            )
        }

        val settingsObj = root.objectOrNull("appSettings")
        val appSettings = BackupAppSettings(
            defaultNotifyHour = settingsObj?.intOrNull("defaultNotifyHour") ?: 7,
            defaultNotifyMinute = settingsObj?.intOrNull("defaultNotifyMinute") ?: 30,
            defaultNotifyDayBefore = settingsObj?.boolOrFalse("defaultNotifyDayBefore") ?: false,
            notificationsEnabledHint = settingsObj?.boolOrNull("notificationsEnabledHint") ?: true,
        )

        return BackupUserDataPayload(
            documents = documents,
            facts = facts,
            contacts = contacts,
            scheduleRules = rules,
            scheduleExceptions = exceptions,
            feedbackMemos = memos,
            municipalitySubscriptions = subscriptions,
            appSettings = appSettings,
        )
    }

    private fun sanitizeExtension(ext: String): String {
        val cleaned = ext.lowercase(Locale.US).filter { it in 'a'..'z' || it in '0'..'9' }
        return when (cleaned) {
            "jpg", "jpeg", "png", "webp" -> cleaned
            else -> "jpg"
        }
    }

    private fun toHex(bytes: ByteArray): String {
        val hexChars = "0123456789abcdef".toCharArray()
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }
}
