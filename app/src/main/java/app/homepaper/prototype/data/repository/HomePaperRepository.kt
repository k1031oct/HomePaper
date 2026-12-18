package app.homepaper.prototype.data.repository

import android.content.Context
import app.homepaper.prototype.data.DummyDataSeeder
import app.homepaper.prototype.data.backup.DriveBackupScheduler
import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.data.local.FeedbackMemoEntity
import app.homepaper.prototype.data.local.HomePaperDao
import app.homepaper.prototype.data.local.MunicipalityCatalogEntity
import app.homepaper.prototype.data.local.MunicipalityPackCacheEntity
import app.homepaper.prototype.data.local.MunicipalitySubscriptionEntity
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.data.media.InternalImageStorage
import app.homepaper.prototype.data.municipality.MunicipalityDataConfig
import app.homepaper.prototype.data.municipality.MunicipalityPackSource
import app.homepaper.prototype.data.municipality.MunicipalityPackSourceFactory
import app.homepaper.prototype.data.municipality.NationalSourceCatalogRepository
import app.homepaper.prototype.data.municipality.PrefectureShardFetchOutcome
import app.homepaper.prototype.data.municipality.RoomSourceCatalogShardStore
import app.homepaper.prototype.data.municipality.SourceManifestSyncOutcome
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.municipality.MunicipalityArea
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackDocument
import app.homepaper.prototype.domain.municipality.MunicipalityPackParser
import app.homepaper.prototype.domain.municipality.MunicipalityPackPayload
import app.homepaper.prototype.domain.municipality.MunicipalityRuleConverter
import app.homepaper.prototype.domain.municipality.MunicipalityUpdatePlan
import app.homepaper.prototype.domain.municipality.PackValidationResult
import app.homepaper.prototype.domain.municipality.RuleSourceType
import app.homepaper.prototype.domain.municipality.RuleUpdateCandidate
import app.homepaper.prototype.domain.parser.CandidateExceptionOverride
import app.homepaper.prototype.domain.parser.DraftExceptionOverrideCodec
import app.homepaper.prototype.domain.parser.LocalExtractionDraft
import app.homepaper.prototype.domain.parser.OcrLayoutCodec
import app.homepaper.prototype.domain.parser.OcrPageLayout
import app.homepaper.prototype.notification.ReminderScheduler
import app.homepaper.prototype.widget.HomePaperWidgetUpdater
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

data class CatalogSyncOutcome(
    val items: List<MunicipalityCatalogItem>,
    val fromNetwork: Boolean,
    val skippedDueToWeeklyThrottle: Boolean = false,
    val errorMessage: String? = null,
)

data class PackFetchOutcome(
    val payload: MunicipalityPackPayload? = null,
    val computedHash: String = "",
    val fromCache: Boolean = false,
    val errorMessage: String? = null,
    val cacheNoticeMessage: String? = null,
)

class HomePaperRepository(
    private val context: Context,
    private val dao: HomePaperDao,
    private val municipalityPackSource: MunicipalityPackSource = MunicipalityPackSourceFactory.create(context),
) : RegistrationBoardGateway, MunicipalityImportGateway {
    private val nationalCatalogRepo = NationalSourceCatalogRepository(
        packSource = municipalityPackSource,
        store = RoomSourceCatalogShardStore(dao),
    )

    val transportLabel: String
        get() = municipalityPackSource.transportLabel

    val cachedSourceCatalogPrefectures: Flow<Set<String>> =
        nationalCatalogRepo.cachedPrefectureCodes

    val allDocuments: Flow<List<DocumentEntity>> = dao.observeAllDocuments()
    val unconfirmedDocuments: Flow<List<DocumentEntity>> = dao.observeUnconfirmedDocuments()
    val confirmedFacts: Flow<List<FactEntity>> = dao.observeConfirmedFacts()
    val confirmedContacts: Flow<List<ContactEntity>> = dao.observeConfirmedContacts()
    val confirmedRules: Flow<List<ScheduleRuleEntity>> = dao.observeConfirmedRules()
    val allExceptions: Flow<List<ScheduleExceptionEntity>> = dao.observeAllExceptions()
    val feedbackMemos: Flow<List<FeedbackMemoEntity>> = dao.observeFeedbackMemos()

    val municipalityCatalog: Flow<List<MunicipalityCatalogItem>> =
        dao.observeMunicipalityCatalog().map { list -> list.map { it.toDomain() } }

    val cachedPackIds: Flow<Set<String>> =
        dao.observeCachedPackIds().map { it.toSet() }

    val municipalitySubscriptions: Flow<List<MunicipalitySubscriptionEntity>> =
        dao.observeMunicipalitySubscriptions()

    val hasDummyData: Flow<Boolean> = combine(
        dao.observeDummyDocumentCount(),
        dao.observeDummyRuleCount(),
    ) { docCount, ruleCount ->
        docCount > 0 || ruleCount > 0
    }

    fun observeDocument(documentId: Long): Flow<DocumentEntity?> = dao.observeDocumentById(documentId)
    override suspend fun getDocumentOnce(documentId: Long): DocumentEntity? = dao.getDocumentById(documentId)
    fun observeFactsForDocument(documentId: Long): Flow<List<FactEntity>> = dao.observeFactsForDocument(documentId)
    fun observeContactsForDocument(documentId: Long): Flow<List<ContactEntity>> = dao.observeContactsForDocument(documentId)
    fun observeRulesForDocument(documentId: Long): Flow<List<ScheduleRuleEntity>> = dao.observeRulesForDocument(documentId)
    suspend fun getConfirmedRulesOnce(): List<ScheduleRuleEntity> = dao.getConfirmedRulesOnce()
    suspend fun getAllRulesOnce(): List<ScheduleRuleEntity> = dao.getAllRulesOnce()
    suspend fun getAllExceptionsOnce(): List<ScheduleExceptionEntity> = dao.getAllExceptionsOnce()

    /**
     * Saves an unconfirmed document draft + on-device extracted candidates (Facts, Contacts, Rules, Exceptions).
     * None of the extracted ScheduleRules become active notifications until confirmDocument() is called.
     */
    suspend fun saveDraftDocument(
        title: String,
        docType: DocumentType,
        imagePaths: List<String>,
        ocrFullText: String,
        ocrLayouts: List<OcrPageLayout>,
        draft: LocalExtractionDraft?,
        sourceNote: String,
        isDemo: Boolean = false,
        ruleSourceOverride: RuleSourceType? = null,
    ): Long {
        val docId = dao.insertDocument(
            DocumentEntity(
                title = title.ifBlank { "${docType.labelJa}（未確認）" },
                docType = docType.name,
                imagePathsJoined = imagePaths.joinToString("\n"),
                ocrFullText = ocrFullText,
                ocrLayoutSerialized = OcrLayoutCodec.encode(ocrLayouts),
                detectedDistrictsCsv = draft?.detectedDistricts?.joinToString(",").orEmpty(),
                importedAtEpochMillis = System.currentTimeMillis(),
                isConfirmed = false,
                isDummy = isDemo,
                extractionSourceNote = sourceNote,
            )
        )

        if (draft != null) {
            if (draft.facts.isNotEmpty()) {
                dao.insertFacts(
                    draft.facts.map { f ->
                        FactEntity(
                            documentId = docId,
                            category = f.category,
                            itemName = f.itemName,
                            value = f.value,
                            note = f.note,
                            sourcePage = f.sourcePage,
                            highlightBoxEncoded = f.highlightBox?.encode().orEmpty(),
                            confidence = f.confidence.name,
                            needsReview = f.needsReview,
                            isConfirmed = false,
                            isDummy = isDemo,
                        )
                    }
                )
            }
            if (draft.contacts.isNotEmpty()) {
                dao.insertContacts(
                    draft.contacts.map { c ->
                        ContactEntity(
                            documentId = docId,
                            name = c.name,
                            role = c.role,
                            phone = c.phone,
                            email = c.email,
                            url = c.url,
                            address = c.address,
                            note = c.note,
                            sourcePage = c.sourcePage,
                            highlightBoxEncoded = c.highlightBox?.encode().orEmpty(),
                            needsReview = c.needsReview,
                            isConfirmed = false,
                            isDummy = isDemo,
                        )
                    }
                )
            }
            var insertedRuleIds: List<Long> = emptyList()
            if (draft.rules.isNotEmpty()) {
                val ruleSource = when {
                    isDemo -> RuleSourceType.DUMMY.name
                    ruleSourceOverride != null -> ruleSourceOverride.name
                    else -> RuleSourceType.OCR.name
                }
                insertedRuleIds = dao.insertRules(
                    draft.rules.map { r ->
                        ScheduleRuleEntity(
                            documentId = docId,
                            name = r.name,
                            category = r.category.name,
                            recurrenceType = r.recurrenceType.name,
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
                            enabled = true,
                            sourcePage = r.sourcePage,
                            highlightBoxEncoded = r.highlightBox?.encode().orEmpty(),
                            districtTag = r.districtTag,
                            extractionReason = r.extractionReason,
                            needsReview = r.needsReview,
                            isConfirmed = false,
                            isDummy = isDemo,
                            sourceType = ruleSource,
                            monthParity = r.monthParity,
                        )
                    }
                )

                val exceptionsToInsert = mutableListOf<ScheduleExceptionEntity>()
                draft.rules.forEachIndexed { idx, candidateRule ->
                    val ruleId = insertedRuleIds.getOrNull(idx) ?: return@forEachIndexed
                    candidateRule.exceptions.forEach { ex ->
                        exceptionsToInsert.add(
                            ScheduleExceptionEntity(
                                ruleId = ruleId,
                                skipDateIso = ex.skipDateIso,
                                substituteDateIso = ex.substituteDateIso,
                                reason = ex.reason,
                                isDummy = isDemo,
                            )
                        )
                    }
                }
                if (exceptionsToInsert.isNotEmpty()) {
                    dao.insertExceptions(exceptionsToInsert)
                }
            }

            if (draft.exceptionOverrides.isNotEmpty()) {
                val resolvedOverrides = draft.exceptionOverrides.map { ov ->
                    val resolvedDraftRuleId = ov.targetDraftRuleIndex?.let { idx -> insertedRuleIds.getOrNull(idx) }
                    if (resolvedDraftRuleId != null) {
                        ov.copy(targetRuleId = resolvedDraftRuleId, targetDraftRuleIndex = null)
                    } else {
                        ov
                    }
                }
                val baseSerialized = OcrLayoutCodec.encode(ocrLayouts)
                val withOverrides = DraftExceptionOverrideCodec.replaceOverrides(baseSerialized, resolvedOverrides)
                dao.getDocumentById(docId)?.let { insertedDoc ->
                    dao.updateDocument(insertedDoc.copy(ocrLayoutSerialized = withOverrides))
                }
            }
        }
        if (!isDemo) {
            scheduleAutoBackupIfEnabled()
        }
        return docId
    }

    /**
     * When a garbage guide contains multiple districts, lets the user pick their own district
     * and removes rule candidates tagged for other districts (keeping untagged common rules).
     */
    suspend fun filterDocumentRulesByDistrict(documentId: Long, selectedDistrict: String) {
        val rules = dao.getRulesForDocumentOnce(documentId)
        val idsToRemove = rules
            .filter { it.districtTag.isNotBlank() && it.districtTag != selectedDistrict }
            .map { it.id }
        if (idsToRemove.isNotEmpty()) {
            dao.deleteRulesByIds(idsToRemove)
        }
        val doc = dao.getDocumentById(documentId)
        if (doc != null) {
            val updatedNote = buildString {
                if (doc.extractionSourceNote.isNotBlank()) {
                    append(doc.extractionSourceNote)
                    append("\n")
                }
                append("選択地区: ")
                append(selectedDistrict)
                append("（他地区の候補を除外済み）")
            }
            dao.updateDocument(
                doc.copy(
                    detectedDistrictsCsv = selectedDistrict,
                    extractionSourceNote = updatedNote,
                )
            )
            if (!doc.isDummy) {
                scheduleAutoBackupIfEnabled()
            }
        }
    }

    suspend fun updateDocumentMetadata(document: DocumentEntity) {
        dao.updateDocument(document)
        if (!document.isDummy) {
            scheduleAutoBackupIfEnabled()
        }
    }

    suspend fun updateDocumentExceptionOverrides(
        documentId: Long,
        overrides: List<CandidateExceptionOverride>,
    ) {
        val doc = dao.getDocumentById(documentId) ?: return
        val updatedSerialized = DraftExceptionOverrideCodec.replaceOverrides(doc.ocrLayoutSerialized, overrides)
        dao.updateDocument(doc.copy(ocrLayoutSerialized = updatedSerialized))
        if (!doc.isDummy) {
            scheduleAutoBackupIfEnabled()
        }
    }

    override suspend fun confirmDocument(documentId: Long) {
        val doc = dao.getDocumentById(documentId)
        dao.confirmDocumentById(documentId)
        dao.confirmFactsForDocument(documentId)
        dao.confirmContactsForDocument(documentId)
        dao.confirmRulesForDocument(documentId)

        val stagedOverrides = DraftExceptionOverrideCodec.decodeOverrides(doc?.ocrLayoutSerialized)
        if (doc != null && stagedOverrides.isNotEmpty()) {
            val allRulesById = dao.getAllRulesOnce().associateBy { it.id }
            val existingExceptions = dao.getAllExceptionsOnce()
            val toInsert = mutableListOf<ScheduleExceptionEntity>()
            val touchedMunicipalityRuleIds = mutableSetOf<Long>()

            for (ov in stagedOverrides) {
                val targetRuleId = ov.targetRuleId ?: continue
                if (allRulesById[targetRuleId] == null) continue
                val expanded = expandOverrideToExceptionEntities(
                    override = ov,
                    ruleId = targetRuleId,
                    isDummy = doc.isDummy,
                )
                if (expanded.isNotEmpty()) {
                    toInsert.addAll(expanded)
                    if (allRulesById[targetRuleId]?.sourceType == RuleSourceType.MUNICIPALITY.name) {
                        touchedMunicipalityRuleIds.add(targetRuleId)
                    }
                }
            }

            if (toInsert.isNotEmpty()) {
                val deduplicated = toInsert.associateBy { it.ruleId to it.skipDateIso }.values.toList()
                val overwriteKeys = deduplicated.map { it.ruleId to it.skipDateIso }.toSet()
                for (existing in existingExceptions) {
                    if ((existing.ruleId to existing.skipDateIso) in overwriteKeys) {
                        dao.deleteExceptionById(existing.id)
                    }
                }
                dao.insertExceptions(deduplicated)
                for (ruleId in touchedMunicipalityRuleIds) {
                    val rule = allRulesById[ruleId] ?: continue
                    if (!rule.isUserModified) {
                        dao.updateRule(rule.copy(isUserModified = true))
                    }
                }
            }

            val cleanedSerialized = DraftExceptionOverrideCodec.stripOverrides(doc.ocrLayoutSerialized)
            dao.updateDocument(doc.copy(isConfirmed = true, ocrLayoutSerialized = cleanedSerialized))
        }

        syncRemindersAndWidget()
        if (doc?.isDummy != true) {
            scheduleAutoBackupIfEnabled()
        }
    }

    override suspend fun deleteDocument(document: DocumentEntity) {
        InternalImageStorage.deleteFiles(document.imagePaths())
        dao.deleteDocument(document)
        syncRemindersAndWidget()
        if (!document.isDummy) {
            scheduleAutoBackupIfEnabled()
        }
    }

    // --- Municipality Catalog & Pack Operations ---

    /**
     * Fetches the read-only municipality catalog.
     * - When [forceRefresh] is false, respects the weekly auto-check throttle if cached items exist.
     * - On network error, keeps cached Room catalog intact so offline usage & OCR remain unaffected.
     */
    override suspend fun syncMunicipalityCatalog(
        forceRefresh: Boolean,
        nowEpochMillis: Long,
    ): CatalogSyncOutcome {
        val cachedEntities = dao.getMunicipalityCatalogOnce()
        val cachedItems = cachedEntities.map { it.toDomain() }
        val lastFetchMillis = dao.getLatestCatalogFetchMillis() ?: 0L

        if (!forceRefresh && cachedItems.isNotEmpty() &&
            !MunicipalityRuleConverter.shouldAutoCheckUpdates(
                lastCheckedEpochMillis = lastFetchMillis,
                nowEpochMillis = nowEpochMillis,
                minIntervalMillis = MunicipalityDataConfig.AUTO_REFRESH_MIN_INTERVAL_MILLIS,
            )
        ) {
            return CatalogSyncOutcome(
                items = cachedItems,
                fromNetwork = false,
                skippedDueToWeeklyThrottle = true,
            )
        }

        val networkResult = municipalityPackSource.fetchCatalog()
        return networkResult.fold(
            onSuccess = { fetched ->
                dao.replaceMunicipalityCatalog(fetched.map { it.toEntity(nowEpochMillis) })
                dao.updateAllSubscriptionsLastChecked(nowEpochMillis)
                CatalogSyncOutcome(
                    items = fetched,
                    fromNetwork = true,
                )
            },
            onFailure = { error ->
                CatalogSyncOutcome(
                    items = cachedItems,
                    fromNetwork = false,
                    errorMessage = error.localizedMessage ?: "自治体目録の取得に失敗しました（通信環境をご確認ください）。",
                )
            },
        )
    }

    /**
     * Fetches ONLY the selected municipality's pack (never lists/downloads all packs),
     * verifies SHA-256 hash, schemaVersion, packVersion, and areaCount, and caches in Room.
     * Falls back to verified Room cache when offline or network fails.
     */
    override suspend fun loadMunicipalityPack(
        catalogItem: MunicipalityCatalogItem,
        forceNetworkRefresh: Boolean,
        nowEpochMillis: Long,
    ): PackFetchOutcome {
        val cached = dao.getCachedMunicipalityPack(catalogItem.municipalityId)
        val cacheMatchesCatalog = cached != null &&
            cached.packVersion == catalogItem.packVersion &&
            cached.packHash.equals(catalogItem.packHash, ignoreCase = true)

        if (!forceNetworkRefresh && cacheMatchesCatalog) {
            val validation = MunicipalityPackParser.parseAndValidatePack(cached.toPackDocument(), catalogItem)
            if (validation is PackValidationResult.Valid) {
                return PackFetchOutcome(
                    payload = validation.payload,
                    computedHash = validation.computedHash,
                    fromCache = true,
                )
            }
        }

        val networkResult = municipalityPackSource.fetchPack(catalogItem.municipalityId)
        return networkResult.fold(
            onSuccess = { doc ->
                when (val validation = MunicipalityPackParser.parseAndValidatePack(doc, catalogItem)) {
                    is PackValidationResult.Valid -> {
                        dao.upsertMunicipalityPackCache(
                            MunicipalityPackCacheEntity(
                                municipalityId = doc.municipalityId,
                                packVersion = validation.payload.packVersion,
                                packHash = validation.computedHash,
                                payloadJson = doc.payloadJson,
                                updatedAt = doc.updatedAt,
                                fetchedAtEpochMillis = nowEpochMillis,
                            )
                        )
                        PackFetchOutcome(
                            payload = validation.payload,
                            computedHash = validation.computedHash,
                            fromCache = false,
                        )
                    }
                    is PackValidationResult.Invalid -> {
                        PackFetchOutcome(
                            errorMessage = "パック整合性検証エラー: ${validation.reason}",
                        )
                    }
                }
            },
            onFailure = { error ->
                if (cached != null) {
                    val cachedValidation = MunicipalityPackParser.parseAndValidatePack(cached.toPackDocument(), null)
                    if (cachedValidation is PackValidationResult.Valid) {
                        return PackFetchOutcome(
                            payload = cachedValidation.payload,
                            computedHash = cachedValidation.computedHash,
                            fromCache = true,
                            errorMessage = null,
                            cacheNoticeMessage = "オフラインのため端末内キャッシュ（v${cached.packVersion}）を表示しています。",
                        )
                    }
                }
                PackFetchOutcome(
                    errorMessage = error.localizedMessage ?: "自治体パックの取得に失敗しました。",
                )
            },
        )
    }

    override suspend fun loadNationalSourceCatalogManifest(
        forceRefresh: Boolean,
        nowEpochMillis: Long,
    ): SourceManifestSyncOutcome = nationalCatalogRepo.loadManifest(
        forceRefresh = forceRefresh,
        nowEpochMillis = nowEpochMillis,
    )

    override suspend fun loadNationalPrefectureShard(
        prefectureCode: String,
        expectedManifestSha256: String?,
        forceNetworkRefresh: Boolean,
        nowEpochMillis: Long,
    ): PrefectureShardFetchOutcome = nationalCatalogRepo.loadPrefectureShard(
        prefectureCode = prefectureCode,
        expectedManifestSha256 = expectedManifestSha256,
        forceNetworkRefresh = forceNetworkRefresh,
        nowEpochMillis = nowEpochMillis,
    )

    /**
     * Computes a non-mutating preview of what registering [area] will insert, update, remove, or preserve
     * so Step 3 ("確かめる") can inspect everything before final registration.
     */
    override suspend fun previewMunicipalityUpdatePlan(
        payload: MunicipalityPackPayload,
        area: MunicipalityArea,
    ): MunicipalityUpdatePlan {
        val existingRules = dao.getAllRulesOnce()
        val existingExceptionsByRule = dao.getAllExceptionsOnce().groupBy { it.ruleId }
        return MunicipalityRuleConverter.computeUpdatePlan(
            existingAllRules = existingRules,
            existingExceptionsByRuleId = existingExceptionsByRule,
            payload = payload,
            area = area,
        )
    }

    /**
     * Registers or safely updates rules for a selected municipality area.
     * NEVER overwrites OCR/manual/dummy rules or user-edited municipality rules unless
     * the user explicitly picked APPLY_INCOMING for a rule ID in [conflictChoices].
     */
    override suspend fun registerOrUpdateMunicipalityArea(
        payload: MunicipalityPackPayload,
        packHash: String,
        area: MunicipalityArea,
        nowEpochMillis: Long,
        applyIncomingConflictRuleIds: Set<Long>,
    ): MunicipalityUpdatePlan {
        val existingRules = dao.getAllRulesOnce()
        val existingExceptionsByRule = dao.getAllExceptionsOnce().groupBy { it.ruleId }

        val plan = MunicipalityRuleConverter.computeUpdatePlan(
            existingAllRules = existingRules,
            existingExceptionsByRuleId = existingExceptionsByRule,
            payload = payload,
            area = area,
        )

        // 1. Insert brand-new rules & their exceptions
        for (converted in plan.autoInsertRules) {
            val insertedId = dao.insertRule(converted.rule)
            if (converted.exceptions.isNotEmpty()) {
                dao.insertExceptions(converted.exceptions.map { it.copy(ruleId = insertedId) })
            }
        }

        // 2. Update unmodified municipality rules & refresh their exceptions
        for (converted in plan.autoUpdateRules) {
            dao.updateRule(converted.rule)
            dao.deleteExceptionsForRule(converted.rule.id)
            if (converted.exceptions.isNotEmpty()) {
                dao.insertExceptions(converted.exceptions.map { it.copy(ruleId = converted.rule.id) })
            }
        }

        // 2b. Apply any user-approved conflict resolutions chosen during Step 3
        val remainingConflicts = mutableListOf<RuleUpdateCandidate>()
        for (candidate in plan.userModifiedCandidates) {
            if (candidate.existingRule.id in applyIncomingConflictRuleIds) {
                dao.updateRule(candidate.incomingRule.copy(isUserModified = false))
                dao.deleteExceptionsForRule(candidate.incomingRule.id)
                if (candidate.incomingExceptions.isNotEmpty()) {
                    dao.insertExceptions(candidate.incomingExceptions.map { it.copy(ruleId = candidate.incomingRule.id) })
                }
            } else {
                remainingConflicts.add(candidate)
            }
        }

        // 3. Remove unmodified municipality rules that no longer exist in the new pack
        if (plan.autoRemoveRuleIds.isNotEmpty()) {
            dao.deleteRulesByIds(plan.autoRemoveRuleIds)
        }

        // 4. Record active subscription metadata in Room
        dao.upsertMunicipalitySubscription(
            MunicipalitySubscriptionEntity(
                municipalityId = payload.municipalityId,
                displayName = payload.displayName,
                isFictional = payload.isFictional,
                areaId = area.areaId,
                areaName = area.areaName,
                installedPackVersion = payload.packVersion,
                installedPackHash = packHash,
                lastCheckedEpochMillis = nowEpochMillis,
                installedAtEpochMillis = nowEpochMillis,
            )
        )

        syncRemindersAndWidget()
        if (!payload.isFictional) {
            scheduleAutoBackupIfEnabled()
        }
        return plan.copy(userModifiedCandidates = remainingConflicts)
    }

    /**
     * Applies a single user-approved update candidate to a previously user-modified municipality rule.
     */
    override suspend fun applyRuleUpdateCandidate(candidate: RuleUpdateCandidate) {
        dao.updateRule(candidate.incomingRule.copy(isUserModified = false))
        dao.deleteExceptionsForRule(candidate.incomingRule.id)
        if (candidate.incomingExceptions.isNotEmpty()) {
            dao.insertExceptions(candidate.incomingExceptions.map { it.copy(ruleId = candidate.incomingRule.id) })
        }
        syncRemindersAndWidget()
        if (!candidate.incomingRule.isDummy) {
            scheduleAutoBackupIfEnabled()
        }
    }

    // --- Facts CRUD ---
    suspend fun upsertFact(fact: FactEntity): Long {
        val id = dao.insertFact(fact)
        if (!fact.isDummy) {
            scheduleAutoBackupIfEnabled()
        }
        return id
    }

    suspend fun deleteFact(id: Long) {
        dao.deleteFactById(id)
        scheduleAutoBackupIfEnabled()
    }

    // --- Contacts CRUD ---
    suspend fun upsertContact(contact: ContactEntity): Long {
        val id = dao.insertContact(contact)
        if (!contact.isDummy) {
            scheduleAutoBackupIfEnabled()
        }
        return id
    }

    suspend fun deleteContact(id: Long) {
        dao.deleteContactById(id)
        scheduleAutoBackupIfEnabled()
    }

    // --- Rules CRUD ---
    suspend fun upsertRule(rule: ScheduleRuleEntity, editedByUser: Boolean = false): Long {
        val ruleToSave = if (editedByUser && rule.sourceType == RuleSourceType.MUNICIPALITY.name) {
            rule.copy(isUserModified = true)
        } else {
            rule
        }
        val id = dao.insertRule(ruleToSave)
        if (ruleToSave.isConfirmed) {
            syncRemindersAndWidget()
        }
        if (!ruleToSave.isDummy) {
            scheduleAutoBackupIfEnabled()
        }
        return id
    }

    suspend fun deleteRule(id: Long) {
        dao.deleteRuleById(id)
        syncRemindersAndWidget()
        scheduleAutoBackupIfEnabled()
    }

    // --- Exceptions CRUD ---
    suspend fun addException(exception: ScheduleExceptionEntity): Long {
        val id = dao.insertException(exception)
        syncRemindersAndWidget()
        if (!exception.isDummy) {
            scheduleAutoBackupIfEnabled()
        }
        return id
    }

    suspend fun deleteException(id: Long) {
        dao.deleteExceptionById(id)
        syncRemindersAndWidget()
        scheduleAutoBackupIfEnabled()
    }

    // --- Dummy Data ---
    suspend fun seedDummyData() {
        DummyDataSeeder.insertDummyData(dao)
        syncRemindersAndWidget()
    }

    suspend fun clearDummyData() {
        DummyDataSeeder.clearDummyData(dao)
        syncRemindersAndWidget()
    }

    // --- Feedback Memos ---
    suspend fun addFeedbackMemo(documentId: Long?, summary: String, detail: String) {
        dao.insertFeedbackMemo(
            FeedbackMemoEntity(
                documentId = documentId,
                summary = summary.trim(),
                detail = detail.trim(),
            )
        )
        scheduleAutoBackupIfEnabled()
    }

    suspend fun deleteFeedbackMemo(id: Long) {
        dao.deleteFeedbackMemoById(id)
        scheduleAutoBackupIfEnabled()
    }

    private fun scheduleAutoBackupIfEnabled() {
        DriveBackupScheduler.scheduleDebouncedAutoBackupIfEnabled(context)
    }

    suspend fun syncRemindersAndWidget() {
        ReminderScheduler.scheduleNextChecks(context)
        HomePaperWidgetUpdater.updateAll(context)
    }

    private fun MunicipalityCatalogEntity.toDomain(): MunicipalityCatalogItem = MunicipalityCatalogItem(
        municipalityId = municipalityId,
        displayName = displayName,
        prefecture = prefecture,
        isFictional = isFictional,
        sourceName = sourceName,
        sourceUrl = sourceUrl,
        licenseName = licenseName,
        licenseUrl = licenseUrl,
        validFrom = validFrom,
        validTo = validTo,
        lastVerifiedAt = lastVerifiedAt,
        packVersion = packVersion,
        packHash = packHash,
        exceptionsIncluded = exceptionsIncluded,
        updateStatus = updateStatus,
        areaCount = areaCount,
        municipalityCode = municipalityCode,
    )

    private fun MunicipalityCatalogItem.toEntity(fetchedAt: Long): MunicipalityCatalogEntity =
        MunicipalityCatalogEntity(
            municipalityId = municipalityId,
            displayName = displayName,
            prefecture = prefecture,
            isFictional = isFictional,
            sourceName = sourceName,
            sourceUrl = sourceUrl,
            licenseName = licenseName,
            licenseUrl = licenseUrl,
            validFrom = validFrom,
            validTo = validTo,
            lastVerifiedAt = lastVerifiedAt,
            packVersion = packVersion,
            packHash = packHash,
            exceptionsIncluded = exceptionsIncluded,
            updateStatus = updateStatus,
            areaCount = areaCount,
            fetchedAtEpochMillis = fetchedAt,
            municipalityCode = municipalityCode,
        )

    private fun MunicipalityPackCacheEntity.toPackDocument(): MunicipalityPackDocument =
        MunicipalityPackDocument(
            municipalityId = municipalityId,
            packVersion = packVersion,
            packHash = packHash,
            payloadJson = payloadJson,
            updatedAt = updatedAt,
        )

    companion object {
        fun expandOverrideToExceptionEntities(
            override: CandidateExceptionOverride,
            ruleId: Long,
            isDummy: Boolean = false,
        ): List<ScheduleExceptionEntity> {
            val start = AppDate.parseIso(override.startDateIso) ?: return emptyList()
            if (override.isSubstitute) {
                val sub = AppDate.parseIso(override.substituteDateIso) ?: return emptyList()
                if (sub == start) return emptyList()
                val reason = override.reason.trim().ifBlank {
                    "${start.formatShortJapanese()}→${sub.formatShortJapanese()} 振替（テキスト登録）"
                }
                return listOf(
                    ScheduleExceptionEntity(
                        ruleId = ruleId,
                        skipDateIso = start.toIsoString(),
                        substituteDateIso = sub.toIsoString(),
                        reason = reason,
                        isDummy = isDummy,
                    )
                )
            }
            val end = override.endDateIso?.takeIf { it.isNotBlank() }?.let { AppDate.parseIso(it) }
            if (end != null && end > start) {
                val span = start.daysUntil(end).toInt().coerceIn(0, 60)
                val periodLabel = "休止期間(${start.toIsoString()}〜${end.toIsoString()})"
                val extraNote = override.reason.trim()
                    .takeIf { it.isNotBlank() && !it.startsWith("休止期間(") }
                val reason = if (extraNote != null) "$periodLabel $extraNote" else periodLabel
                return (0..span).map { offset ->
                    ScheduleExceptionEntity(
                        ruleId = ruleId,
                        skipDateIso = start.plusDays(offset).toIsoString(),
                        substituteDateIso = null,
                        reason = reason,
                        isDummy = isDummy,
                    )
                }
            }
            val reason = override.reason.trim().ifBlank {
                "${start.formatShortJapanese()} 休止（テキスト登録）"
            }
            return listOf(
                ScheduleExceptionEntity(
                    ruleId = ruleId,
                    skipDateIso = start.toIsoString(),
                    substituteDateIso = null,
                    reason = reason,
                    isDummy = isDummy,
                )
            )
        }
    }
}
