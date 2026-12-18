package app.homepaper.prototype

import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.local.MunicipalitySubscriptionEntity
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.data.municipality.FirestoreRestMunicipalityPackSource
import app.homepaper.prototype.data.municipality.PrefectureShardFetchOutcome
import app.homepaper.prototype.data.municipality.SourceManifestSyncOutcome
import app.homepaper.prototype.data.repository.CatalogSyncOutcome
import app.homepaper.prototype.data.repository.MunicipalityImportGateway
import app.homepaper.prototype.data.repository.PackFetchOutcome
import app.homepaper.prototype.data.repository.RegistrationBoardGateway
import app.homepaper.prototype.domain.municipality.MunicipalityArea
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackAvailability
import app.homepaper.prototype.domain.municipality.MunicipalityPackDocument
import app.homepaper.prototype.domain.municipality.MunicipalityPackMapping
import app.homepaper.prototype.domain.municipality.MunicipalityPackParser
import app.homepaper.prototype.domain.municipality.MunicipalityPackPayload
import app.homepaper.prototype.domain.municipality.MunicipalityRuleConverter
import app.homepaper.prototype.domain.municipality.MunicipalityUpdatePlan
import app.homepaper.prototype.domain.municipality.PackValidationResult
import app.homepaper.prototype.domain.municipality.PrefectureShardSummary
import app.homepaper.prototype.domain.municipality.RuleUpdateCandidate
import app.homepaper.prototype.domain.municipality.SourceCatalogManifest
import app.homepaper.prototype.domain.municipality.SourceCatalogMunicipality
import app.homepaper.prototype.domain.municipality.SourceCatalogShardPayload
import app.homepaper.prototype.domain.municipality.SourceInventoryStatus
import app.homepaper.prototype.domain.registration.MunicipalityConflictChoice
import app.homepaper.prototype.domain.registration.RegistrationEntrance
import app.homepaper.prototype.domain.registration.RegistrationStepId
import app.homepaper.prototype.ui.registration.MunicipalityRegistrationController
import app.homepaper.prototype.ui.registration.RegistrationBoardCoordinator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM end-to-end tests (strictly fictional test municipalities only) verifying:
 * 1. Municipality data import end-to-end (direct catalog & national source catalog -> area -> review -> register)
 * 2. Honest unsupported/unconverted/inactive municipality handling
 * 3. Fetch failures & retries (catalog, prefecture shard, pack, offline cache fallback, registration failure)
 * 4. Downstream reset when re-selecting municipality or area from later steps
 * 5. Step back/forward transitions, input/loading/zero-rule blockers, post-registration lock, and shared board guards
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MunicipalityRegistrationFlowTest {

    // -------------------------------------------------------------------------
    // Fictional Test Fixtures (Zero Real Personal / Address Data)
    // -------------------------------------------------------------------------

    private data class FictionalPackBundle(
        val catalogItem: MunicipalityCatalogItem,
        val payload: MunicipalityPackPayload,
        val hash: String,
    )

    private fun buildFictionalPack(
        municipalityId: String,
        municipalityCode: String,
        displayName: String,
        prefecture: String = "テスト県",
        isFictional: Boolean = false,
        updateStatus: String = "active",
        includeZeroRuleArea: Boolean = false,
    ): FictionalPackBundle {
        val areasJson = buildList {
            add(
                """
                [
                  "$municipalityId-north",
                  "北エリア",
                  ["北一丁目", "北二丁目"],
                  [
                    [0, 0, [1, 4], [], "朝8:00まで"],
                    [1, 1, [3], [2, 4], "第2・4水曜"]
                  ],
                  [
                    ["2026-12-31", 0, 0, null, "年末休止"]
                  ]
                ]
                """.trimIndent()
            )
            add(
                """
                [
                  "$municipalityId-south",
                  "南エリア",
                  ["南一丁目", "南二丁目"],
                  [
                    [0, 0, [2, 5], [], "朝8:30まで"]
                  ],
                  []
                ]
                """.trimIndent()
            )
            if (includeZeroRuleArea) {
                add(
                    """
                    [
                      "$municipalityId-inquiry-only",
                      "要確認のみエリア",
                      ["未確定区"],
                      [
                        [0, 4, [], [], "", {"original": "担当窓口へお問い合わせください"}]
                      ],
                      []
                    ]
                    """.trimIndent()
                )
            }
        }.joinToString(",\n")

        val payloadJson = """
            {
              "schemaVersion": 2,
              "municipalityId": "$municipalityId",
              "displayName": "$displayName",
              "prefecture": "$prefecture",
              "isFictional": $isFictional,
              "packVersion": 1,
              "source": {
                "name": "${displayName}テスト出典",
                "url": "https://example.invalid/$municipalityId",
                "license": "CC BY 4.0",
                "licenseUrl": "https://example.invalid/license",
                "validFrom": "2026-04-01",
                "validTo": "2027-03-31",
                "lastVerifiedAt": "2026-12-16",
                "exceptionsIncluded": true,
                "exceptionNote": "テスト用例外データ",
                "municipalityCode": "$municipalityCode"
              },
              "categories": ["燃やすごみ", "資源プラスチック"],
              "areas": [
                $areasJson
              ]
            }
        """.trimIndent()

        val hash = MunicipalityPackParser.canonicalSha256Hash(payloadJson)
        val doc = MunicipalityPackDocument(
            municipalityId = municipalityId,
            packVersion = 1,
            packHash = hash,
            payloadJson = payloadJson,
            updatedAt = "2026-12-16",
        )
        val parsed = (MunicipalityPackParser.parseAndValidatePack(doc) as PackValidationResult.Valid).payload
        val catalogItem = MunicipalityCatalogItem(
            municipalityId = municipalityId,
            displayName = displayName,
            prefecture = prefecture,
            isFictional = isFictional,
            sourceName = "${displayName}テスト出典",
            sourceUrl = "https://example.invalid/$municipalityId",
            licenseName = "CC BY 4.0",
            licenseUrl = "https://example.invalid/license",
            validFrom = "2026-04-01",
            validTo = "2027-03-31",
            lastVerifiedAt = "2026-12-16",
            packVersion = 1,
            packHash = hash,
            exceptionsIncluded = true,
            updateStatus = updateStatus,
            areaCount = parsed.areas.size,
            municipalityCode = municipalityCode,
        )
        return FictionalPackBundle(catalogItem, parsed, hash)
    }

    private fun buildSourceMunicipality(
        code: String,
        name: String,
        prefCode: String = "99",
        prefName: String = "テスト県",
        schedulePackAvailableInCatalog: Boolean = false,
        status: SourceInventoryStatus = SourceInventoryStatus.VERIFIED,
    ): SourceCatalogMunicipality = SourceCatalogMunicipality(
        id = code,
        municipalityCode = code,
        municipality = name,
        municipalityType = "city",
        prefectureCode = prefCode,
        prefecture = prefName,
        inventoryStatus = status,
        availability = if (schedulePackAvailableInCatalog) "schedule_pack_available" else "source_catalog_only",
        schedulePackAvailableInCatalog = schedulePackAvailableInCatalog,
        sourceType = "csv",
        adapterGroup = "csv_standard",
        reuseStatus = "clear",
        sourceUrl = "https://example.invalid/$code.csv",
        landingUrl = "",
        licenseName = "CC BY 4.0",
        licenseUrl = "https://example.invalid/license",
        effectivePeriod = "2026-04-01〜2027-03-31",
        checkedAt = "2026-12-16",
        sources = emptyList(),
    )

    private class FakeRegistrationAndMunicipalityGateway(
        var catalogItems: MutableList<MunicipalityCatalogItem> = mutableListOf(),
        val packsById: MutableMap<String, PackFetchOutcome> = linkedMapOf(),
        var manifestOutcome: SourceManifestSyncOutcome = SourceManifestSyncOutcome(errorMessage = "not configured"),
        val shardOutcomes: MutableMap<String, PrefectureShardFetchOutcome> = linkedMapOf(),
    ) : RegistrationBoardGateway, MunicipalityImportGateway {

        var catalogError: String? = null
        var failRegisterMessage: String? = null
        var failPreviewMessage: String? = null
        var syncCatalogCalls: Int = 0
        var packFetchCalls: Int = 0
        var registerCalls: Int = 0

        val savedRules = mutableListOf<ScheduleRuleEntity>()
        val savedExceptions = mutableListOf<ScheduleExceptionEntity>()
        val savedSubscriptions = mutableListOf<MunicipalitySubscriptionEntity>()
        val docsById = linkedMapOf<Long, DocumentEntity>()
        val deletedDocIds = mutableListOf<Long>()
        val confirmedDocIds = mutableListOf<Long>()

        private var nextRuleId = 100L

        override suspend fun getDocumentOnce(documentId: Long): DocumentEntity? = docsById[documentId]

        override suspend fun deleteDocument(document: DocumentEntity) {
            deletedDocIds.add(document.id)
            docsById.remove(document.id)
        }

        override suspend fun confirmDocument(documentId: Long) {
            confirmedDocIds.add(documentId)
            docsById[documentId]?.let { docsById[documentId] = it.copy(isConfirmed = true) }
        }

        override suspend fun syncMunicipalityCatalog(
            forceRefresh: Boolean,
            nowEpochMillis: Long,
        ): CatalogSyncOutcome {
            syncCatalogCalls++
            val err = catalogError
            return if (err != null) {
                CatalogSyncOutcome(items = catalogItems.toList(), fromNetwork = false, errorMessage = err)
            } else {
                CatalogSyncOutcome(items = catalogItems.toList(), fromNetwork = true)
            }
        }

        override suspend fun loadMunicipalityPack(
            catalogItem: MunicipalityCatalogItem,
            forceNetworkRefresh: Boolean,
            nowEpochMillis: Long,
        ): PackFetchOutcome {
            packFetchCalls++
            return packsById[catalogItem.municipalityId]
                ?: PackFetchOutcome(errorMessage = "パック未登録: ${catalogItem.municipalityId}")
        }

        override suspend fun loadNationalSourceCatalogManifest(
            forceRefresh: Boolean,
            nowEpochMillis: Long,
        ): SourceManifestSyncOutcome = manifestOutcome

        override suspend fun loadNationalPrefectureShard(
            prefectureCode: String,
            expectedManifestSha256: String?,
            forceNetworkRefresh: Boolean,
            nowEpochMillis: Long,
        ): PrefectureShardFetchOutcome = shardOutcomes[prefectureCode]
            ?: PrefectureShardFetchOutcome(errorMessage = "都道府県シャード未登録: $prefectureCode")

        override suspend fun previewMunicipalityUpdatePlan(
            payload: MunicipalityPackPayload,
            area: MunicipalityArea,
        ): MunicipalityUpdatePlan {
            failPreviewMessage?.let { throw IllegalStateException(it) }
            val exMap = savedExceptions.groupBy { it.ruleId }
            return MunicipalityRuleConverter.computeUpdatePlan(
                existingAllRules = savedRules.toList(),
                existingExceptionsByRuleId = exMap,
                payload = payload,
                area = area,
            )
        }

        override suspend fun registerOrUpdateMunicipalityArea(
            payload: MunicipalityPackPayload,
            packHash: String,
            area: MunicipalityArea,
            nowEpochMillis: Long,
            applyIncomingConflictRuleIds: Set<Long>,
        ): MunicipalityUpdatePlan {
            registerCalls++
            failRegisterMessage?.let { throw IllegalStateException(it) }
            val plan = previewMunicipalityUpdatePlan(payload, area)
            for (converted in plan.autoInsertRules) {
                val id = nextRuleId++
                savedRules.add(converted.rule.copy(id = id))
                savedExceptions.addAll(converted.exceptions.map { it.copy(ruleId = id) })
            }
            for (converted in plan.autoUpdateRules) {
                savedRules.removeAll { it.id == converted.rule.id }
                savedRules.add(converted.rule)
                savedExceptions.removeAll { it.ruleId == converted.rule.id }
                savedExceptions.addAll(converted.exceptions.map { it.copy(ruleId = converted.rule.id) })
            }
            val remainingConflicts = mutableListOf<RuleUpdateCandidate>()
            for (candidate in plan.userModifiedCandidates) {
                if (candidate.existingRule.id in applyIncomingConflictRuleIds) {
                    savedRules.removeAll { it.id == candidate.incomingRule.id }
                    savedRules.add(candidate.incomingRule.copy(isUserModified = false))
                } else {
                    remainingConflicts.add(candidate)
                }
            }
            savedRules.removeAll { it.id in plan.autoRemoveRuleIds }
            savedSubscriptions.removeAll { it.municipalityId == payload.municipalityId }
            savedSubscriptions.add(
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
            return plan.copy(userModifiedCandidates = remainingConflicts)
        }

        override suspend fun applyRuleUpdateCandidate(candidate: RuleUpdateCandidate) = Unit
    }

    private fun TestScope.createHarness(
        gateway: FakeRegistrationAndMunicipalityGateway,
    ): Pair<RegistrationBoardCoordinator, MunicipalityRegistrationController> {
        val coordinator = RegistrationBoardCoordinator(scope = this, repository = gateway)
        val controller = MunicipalityRegistrationController(
            scope = this,
            gateway = gateway,
            boardCoordinator = coordinator,
            catalogProvider = { gateway.catalogItems },
            subscriptionsProvider = { gateway.savedSubscriptions },
        )
        return coordinator to controller
    }

    // -------------------------------------------------------------------------
    // 1. End-to-End Happy Path (Direct Catalog & National Catalog)
    // -------------------------------------------------------------------------

    @Test
    fun endToEndDirectCatalogFlow_selectMunicipality_selectArea_review_register() = runTest(StandardTestDispatcher()) {
        val aoba = buildFictionalPack("990010-aoba", "990010", "テスト県あおば市")
        val gateway = FakeRegistrationAndMunicipalityGateway(
            catalogItems = mutableListOf(aoba.catalogItem),
            packsById = linkedMapOf(
                aoba.catalogItem.municipalityId to PackFetchOutcome(
                    payload = aoba.payload,
                    computedHash = aoba.hash,
                    fromCache = false,
                )
            ),
        )
        val (coordinator, controller) = createHarness(gateway)

        controller.openMunicipalityBoard()
        advanceUntilIdle()
        assertEquals(RegistrationStepId.MUNICIPALITY_SELECT, coordinator.boardState.value.activeStepId)

        // Before selecting municipality, Next is strictly disabled
        val gateBeforeSelect = MunicipalityRegistrationController.evaluateStepGate(
            coordinator.boardState.value,
            coordinator.extraState.value,
            controller.municipalityState.value,
            controller.nationalCatalogState.value,
            gateway.catalogItems,
        )
        assertFalse(gateBeforeSelect.nextEnabled)

        // Step 1 -> Step 2: Select municipality & load pack
        controller.selectMunicipalityAndLoadPack(aoba.catalogItem, advanceToAreaOnSuccess = true)
        advanceUntilIdle()
        assertEquals(RegistrationStepId.MUNICIPALITY_AREA, coordinator.boardState.value.activeStepId)
        assertEquals(2, controller.municipalityState.value.loadedPayload?.areas?.size)
        // Brand-new multi-area municipality does NOT silently pre-select an area
        assertNull(controller.municipalityState.value.selectedAreaId)

        // Step 2: Next MUST be blocked until user selects an area
        val gateBeforeArea = MunicipalityRegistrationController.evaluateStepGate(
            coordinator.boardState.value,
            coordinator.extraState.value,
            controller.municipalityState.value,
            controller.nationalCatalogState.value,
            gateway.catalogItems,
        )
        assertFalse(gateBeforeArea.nextEnabled)

        // Pick North area -> Next becomes enabled -> advance to Step 3 (Review)
        controller.selectMunicipalityArea("990010-aoba-north")
        val gateAfterArea = MunicipalityRegistrationController.evaluateStepGate(
            coordinator.boardState.value,
            coordinator.extraState.value,
            controller.municipalityState.value,
            controller.nationalCatalogState.value,
            gateway.catalogItems,
        )
        assertTrue(gateAfterArea.nextEnabled)

        assertTrue(controller.advanceAreaToReview())
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)
        assertNotNull(coordinator.extraState.value.previewPlan)
        assertEquals("990010-aoba-north", coordinator.extraState.value.previewPlan?.areaId)
        assertEquals(2, coordinator.extraState.value.previewPlan?.autoInsertRules?.size)

        // Step 3 -> Step 4: Confirm registration
        assertTrue(controller.confirmMunicipalityFromBoard())
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REGISTER, coordinator.boardState.value.activeStepId)
        assertTrue(coordinator.boardState.value.municipalityRegistered)
        assertNotNull(coordinator.extraState.value.completionSummary)
        assertEquals(2, gateway.savedRules.size)
        assertEquals(1, gateway.savedExceptions.size)
        assertEquals("990010-aoba-north", gateway.savedSubscriptions.single().areaId)
    }

    @Test
    fun endToEndNationalCatalogFlow_openMappedSchedulePackAdvancesToAreaAndRegisters() = runTest(StandardTestDispatcher()) {
        val aoba = buildFictionalPack("990010-aoba", "990010", "テスト県あおば市")
        val aobaSource = buildSourceMunicipality("990010", "あおば市", schedulePackAvailableInCatalog = true)
        val unsupportedSource = buildSourceMunicipality("990036", "未対応町", schedulePackAvailableInCatalog = false)
        val prefSummary = PrefectureShardSummary("99", "テスト県", 2, "abc", 1024)
        val manifest = SourceCatalogManifest(
            schemaVersion = 1,
            generatedAt = "2026-12-16",
            municipalityCount = 2,
            sourceRows = 2,
            statusCounts = mapOf(SourceInventoryStatus.VERIFIED to 2),
            sourceTypeCounts = mapOf("csv" to 2),
            importantNote = "",
            prefectures = listOf(prefSummary),
        )
        val shard = SourceCatalogShardPayload(
            schemaVersion = 1,
            generatedAt = "2026-12-16",
            prefectureCode = "99",
            prefecture = "テスト県",
            municipalities = listOf(aobaSource, unsupportedSource),
        )

        val gateway = FakeRegistrationAndMunicipalityGateway(
            catalogItems = mutableListOf(aoba.catalogItem),
            packsById = linkedMapOf(
                aoba.catalogItem.municipalityId to PackFetchOutcome(
                    payload = aoba.payload,
                    computedHash = aoba.hash,
                )
            ),
            manifestOutcome = SourceManifestSyncOutcome(manifest = manifest),
            shardOutcomes = linkedMapOf("99" to PrefectureShardFetchOutcome(shard = shard)),
        )
        val (coordinator, controller) = createHarness(gateway)

        controller.openMunicipalityBoard()
        advanceUntilIdle()

        // Open prefecture shard
        controller.selectPrefectureAndLoadShard(prefSummary)
        advanceUntilIdle()
        assertEquals(2, controller.nationalCatalogState.value.loadedShard?.municipalities?.size)

        // While viewing prefecture list, Next must be disabled
        val gateOnPrefList = MunicipalityRegistrationController.evaluateStepGate(
            coordinator.boardState.value,
            coordinator.extraState.value,
            controller.municipalityState.value,
            controller.nationalCatalogState.value,
            gateway.catalogItems,
        )
        assertFalse(gateOnPrefList.nextEnabled)

        // Select supported municipality detail -> openMappedSchedulePack -> auto-advances to Step 2!
        controller.selectSourceMunicipality(aobaSource)
        controller.openMappedSchedulePack(aoba.catalogItem.municipalityId, advanceToAreaOnSuccess = true)
        advanceUntilIdle()
        assertEquals(RegistrationStepId.MUNICIPALITY_AREA, coordinator.boardState.value.activeStepId)

        // Pick South area -> Review -> Register
        controller.selectMunicipalityArea("990010-aoba-south")
        controller.advanceAreaToReview()
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)
        controller.confirmMunicipalityFromBoard()
        advanceUntilIdle()

        assertEquals(RegistrationStepId.REGISTER, coordinator.boardState.value.activeStepId)
        assertEquals(1, gateway.savedRules.size)
        assertEquals("990010-aoba-south", gateway.savedSubscriptions.single().areaId)
    }

    // -------------------------------------------------------------------------
    // 2. Honest Unsupported / Unconverted / Non-Importable Handling
    // -------------------------------------------------------------------------

    @Test
    fun unsupportedAndNonImportableMunicipalities_areNeverMarkedAvailableAndCannotAdvance() = runTest(StandardTestDispatcher()) {
        val inactivePack = buildFictionalPack("990044-inactive", "990044", "テスト県休止市", updateStatus = "disabled").catalogItem
        val zeroAreaPack = buildFictionalPack("990052-zero", "990052", "テスト県空地区市").catalogItem.copy(areaCount = 0)
        val noHashPack = buildFictionalPack("990060-nohash", "990060", "テスト県未検証市").catalogItem.copy(packHash = "")
        val catalog = mutableListOf(inactivePack, zeroAreaPack, noHashPack)

        assertFalse(inactivePack.isImportablePack)
        assertFalse(zeroAreaPack.isImportablePack)
        assertFalse(noHashPack.isImportablePack)

        // Even if shard flags schedulePackAvailableInCatalog = true, non-importable packs MUST resolve to SourceCatalogOnly
        for (code in listOf("990044", "990052", "990060", "232068")) {
            val sourceMuni = buildSourceMunicipality(code, "テスト自治体$code", schedulePackAvailableInCatalog = true)
            assertEquals(
                "Code $code must NOT resolve as PackAvailable when absent or non-importable",
                MunicipalityPackAvailability.SourceCatalogOnly,
                MunicipalityPackMapping.resolveAvailability(sourceMuni, catalog),
            )
        }

        // Attempting to load a non-importable pack directly must fail cleanly and stay on Step 1
        val gateway = FakeRegistrationAndMunicipalityGateway(catalogItems = catalog)
        val (coordinator, controller) = createHarness(gateway)
        controller.openMunicipalityBoard()
        advanceUntilIdle()

        controller.selectMunicipalityAndLoadPack(inactivePack, advanceToAreaOnSuccess = true)
        advanceUntilIdle()
        assertEquals(RegistrationStepId.MUNICIPALITY_SELECT, coordinator.boardState.value.activeStepId)
        assertNotNull(controller.municipalityState.value.errorMessage)
        assertEquals(0, gateway.packFetchCalls)
    }

    // -------------------------------------------------------------------------
    // 3. Fetch Failures, Offline Verified Cache Fallback & Retry Recovery
    // -------------------------------------------------------------------------

    @Test
    fun fetchFailuresAndRetries_catalog_shard_pack_andRegistration_recoverCleanly() = runTest(StandardTestDispatcher()) {
        val aoba = buildFictionalPack("990010-aoba", "990010", "テスト県あおば市")
        val prefSummary = PrefectureShardSummary("99", "テスト県", 1, "abc", 512)
        val shard = SourceCatalogShardPayload(
            schemaVersion = 1,
            generatedAt = "2026-12-16",
            prefectureCode = "99",
            prefecture = "テスト県",
            municipalities = listOf(buildSourceMunicipality("990010", "あおば市")),
        )
        val gateway = FakeRegistrationAndMunicipalityGateway(
            catalogItems = mutableListOf(),
            packsById = linkedMapOf(
                aoba.catalogItem.municipalityId to PackFetchOutcome(errorMessage = "パック整合性検証エラー: ハッシュ不一致"),
            ),
            shardOutcomes = linkedMapOf(
                "99" to PrefectureShardFetchOutcome(errorMessage = "都道府県データの取得に失敗しました。"),
            ),
        )
        gateway.catalogError = "オフラインのため目録を取得できません"
        val (coordinator, controller) = createHarness(gateway)

        // 1. Initial catalog failure -> error displayed -> retry succeeds
        controller.openMunicipalityBoard()
        advanceUntilIdle()
        assertNotNull(controller.municipalityState.value.errorMessage)

        gateway.catalogError = null
        gateway.catalogItems.add(aoba.catalogItem)
        controller.syncMunicipalityCatalog(forceRefresh = true)
        advanceUntilIdle()
        assertNull(controller.municipalityState.value.errorMessage)

        // 2. Prefecture shard failure -> error displayed -> retry succeeds
        controller.selectPrefectureAndLoadShard(prefSummary)
        advanceUntilIdle()
        assertNotNull(controller.nationalCatalogState.value.errorMessage)
        assertNull(controller.nationalCatalogState.value.loadedShard)

        gateway.shardOutcomes["99"] = PrefectureShardFetchOutcome(shard = shard)
        controller.retryLoadSelectedPrefectureShard()
        advanceUntilIdle()
        assertNull(controller.nationalCatalogState.value.errorMessage)
        assertEquals(1, controller.nationalCatalogState.value.loadedShard?.municipalities?.size)

        // Return to Step 1 main list
        controller.clearSelectedPrefecture()

        // 3. Pack hash mismatch failure -> stays on Step 1, Next disabled -> retry succeeds and advances!
        controller.selectMunicipalityAndLoadPack(aoba.catalogItem, advanceToAreaOnSuccess = true)
        advanceUntilIdle()
        assertEquals(RegistrationStepId.MUNICIPALITY_SELECT, coordinator.boardState.value.activeStepId)
        assertNotNull(controller.municipalityState.value.errorMessage)
        val gateOnPackFail = MunicipalityRegistrationController.evaluateStepGate(
            coordinator.boardState.value,
            coordinator.extraState.value,
            controller.municipalityState.value,
            controller.nationalCatalogState.value,
            gateway.catalogItems,
        )
        assertFalse(gateOnPackFail.nextEnabled)

        gateway.packsById[aoba.catalogItem.municipalityId] = PackFetchOutcome(
            payload = aoba.payload,
            computedHash = aoba.hash,
            fromCache = true,
            errorMessage = null,
            cacheNoticeMessage = "オフラインのため端末内キャッシュ（v1）を表示しています。",
        )
        controller.retryLoadSelectedPack(advanceToAreaOnSuccess = true)
        advanceUntilIdle()
        assertEquals(RegistrationStepId.MUNICIPALITY_AREA, coordinator.boardState.value.activeStepId)
        assertNull(controller.municipalityState.value.errorMessage)
        assertTrue(controller.municipalityState.value.loadedFromCache)
        assertTrue(controller.municipalityState.value.statusMessage.orEmpty().contains("端末内キャッシュ"))

        // 4. Registration DB failure on Step 3 -> stays on REVIEW with error -> retry succeeds!
        controller.selectMunicipalityArea("990010-aoba-north")
        controller.advanceAreaToReview()
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)

        gateway.failRegisterMessage = "DB書き込みエラー"
        controller.confirmMunicipalityFromBoard()
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)
        assertFalse(coordinator.boardState.value.municipalityRegistered)
        assertTrue(coordinator.extraState.value.errorMessage.orEmpty().contains("DB書き込みエラー"))

        gateway.failRegisterMessage = null
        controller.confirmMunicipalityFromBoard()
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REGISTER, coordinator.boardState.value.activeStepId)
        assertTrue(coordinator.boardState.value.municipalityRegistered)
        assertNull(coordinator.extraState.value.errorMessage)
    }

    // -------------------------------------------------------------------------
    // 4. Downstream Reset on Re-selection (Area & Municipality)
    // -------------------------------------------------------------------------

    @Test
    fun reselectingAreaOrMunicipality_resetsDownstreamPreviewChoicesAndBlocksStaleUnsupportedSelection() = runTest(StandardTestDispatcher()) {
        val aoba = buildFictionalPack("990010-aoba", "990010", "テスト県あおば市")
        val midori = buildFictionalPack("990028-midori", "990028", "テスト県みどり市")
        val unsupported = buildSourceMunicipality("990036", "未対応町", schedulePackAvailableInCatalog = false)

        val gateway = FakeRegistrationAndMunicipalityGateway(
            catalogItems = mutableListOf(aoba.catalogItem, midori.catalogItem),
            packsById = linkedMapOf(
                aoba.catalogItem.municipalityId to PackFetchOutcome(payload = aoba.payload, computedHash = aoba.hash),
                midori.catalogItem.municipalityId to PackFetchOutcome(payload = midori.payload, computedHash = midori.hash),
            ),
        )
        val (coordinator, controller) = createHarness(gateway)

        controller.openMunicipalityBoard()
        advanceUntilIdle()
        controller.selectMunicipalityAndLoadPack(aoba.catalogItem, advanceToAreaOnSuccess = true)
        advanceUntilIdle()
        controller.selectMunicipalityArea("990010-aoba-north")
        controller.advanceAreaToReview()
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)
        assertEquals("990010-aoba-north", coordinator.extraState.value.previewPlan?.areaId)

        // A. Jump back to Step 2 (Area) and pick South -> downstream previewPlan MUST reset!
        coordinator.setConflictChoice(999L, MunicipalityConflictChoice.APPLY_INCOMING)
        assertTrue(controller.jumpToCompletedStep(RegistrationStepId.MUNICIPALITY_AREA))
        assertEquals(RegistrationStepId.MUNICIPALITY_AREA, coordinator.boardState.value.activeStepId)

        controller.selectMunicipalityArea("990010-aoba-south")
        assertNull("Preview plan must reset when area changes", coordinator.extraState.value.previewPlan)
        assertTrue(coordinator.boardState.value.municipalityConflictChoices.isEmpty())

        // Re-advance to Step 3 -> preview reflects South area
        controller.advanceAreaToReview()
        advanceUntilIdle()
        assertEquals("990010-aoba-south", coordinator.extraState.value.previewPlan?.areaId)

        // B. Jump back to Step 1 and open an UNSUPPORTED municipality detail -> Next MUST be disabled
        //    even though Aoba pack was previously loaded in memory!
        assertTrue(controller.jumpToCompletedStep(RegistrationStepId.MUNICIPALITY_SELECT))
        controller.selectSourceMunicipality(unsupported)
        val gateOnUnsupportedAfterPriorPack = MunicipalityRegistrationController.evaluateStepGate(
            coordinator.boardState.value,
            coordinator.extraState.value,
            controller.municipalityState.value,
            controller.nationalCatalogState.value,
            gateway.catalogItems,
        )
        assertFalse(gateOnUnsupportedAfterPriorPack.nextEnabled)
        assertEquals("未対応自治体", gateOnUnsupportedAfterPriorPack.nextLabel)
        assertFalse(controller.advanceSelectToAreaIfReady())
        assertEquals(RegistrationStepId.MUNICIPALITY_SELECT, coordinator.boardState.value.activeStepId)

        // C. Back out of unsupported detail and pick Midori -> old area & previewPlan cleared!
        assertTrue(controller.handleBackAction())
        assertNull(controller.nationalCatalogState.value.selectedMunicipality)

        controller.selectMunicipalityAndLoadPack(midori.catalogItem, advanceToAreaOnSuccess = true)
        advanceUntilIdle()
        assertEquals(RegistrationStepId.MUNICIPALITY_AREA, coordinator.boardState.value.activeStepId)
        assertEquals("990028-midori", controller.municipalityState.value.selectedCatalog?.municipalityId)
        assertNull(controller.municipalityState.value.selectedAreaId)
        assertNull(coordinator.extraState.value.previewPlan)
        assertNull(coordinator.boardState.value.stepSummaries[RegistrationStepId.MUNICIPALITY_AREA])
    }

    // -------------------------------------------------------------------------
    // 5. Blockers, Back Navigation, Post-Registration Lock & Shared Board Guard
    // -------------------------------------------------------------------------

    @Test
    fun zeroRegistrableRuleArea_isBlockedFromRegistration_andPostConfirmLocksBackNavigation() = runTest(StandardTestDispatcher()) {
        val aoba = buildFictionalPack("990010-aoba", "990010", "テスト県あおば市", includeZeroRuleArea = true)
        val gateway = FakeRegistrationAndMunicipalityGateway(
            catalogItems = mutableListOf(aoba.catalogItem),
            packsById = linkedMapOf(
                aoba.catalogItem.municipalityId to PackFetchOutcome(payload = aoba.payload, computedHash = aoba.hash),
            ),
        )
        val (coordinator, controller) = createHarness(gateway)

        controller.openMunicipalityBoard()
        advanceUntilIdle()
        controller.selectMunicipalityAndLoadPack(aoba.catalogItem, advanceToAreaOnSuccess = true)
        advanceUntilIdle()

        // Pick inquiry-only area with 0 registrable confirmed rules -> Review blocks registration
        controller.selectMunicipalityArea("990010-aoba-inquiry-only")
        controller.advanceAreaToReview()
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)

        val gateZeroRules = MunicipalityRegistrationController.evaluateStepGate(
            coordinator.boardState.value,
            coordinator.extraState.value,
            controller.municipalityState.value,
            controller.nationalCatalogState.value,
            gateway.catalogItems,
        )
        assertFalse(gateZeroRules.nextEnabled)
        assertEquals("登録対象なし", gateZeroRules.nextLabel)

        // Direct confirmation call also refuses and sets errorMessage
        controller.confirmMunicipalityFromBoard()
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)
        assertEquals(0, gateway.registerCalls)
        assertNotNull(coordinator.extraState.value.errorMessage)

        // Step back to Area -> pick North -> Review -> Register -> StepBack & Jump locked!
        assertTrue(controller.handleBackAction())
        assertEquals(RegistrationStepId.MUNICIPALITY_AREA, coordinator.boardState.value.activeStepId)

        controller.selectMunicipalityArea("990010-aoba-north")
        controller.advanceAreaToReview()
        advanceUntilIdle()
        controller.confirmMunicipalityFromBoard()
        advanceUntilIdle()

        assertEquals(RegistrationStepId.REGISTER, coordinator.boardState.value.activeStepId)
        assertNull("stepBack must be locked after registration", coordinator.boardState.value.stepBack())
        assertFalse(controller.jumpToCompletedStep(RegistrationStepId.MUNICIPALITY_SELECT))
        assertFalse(controller.handleBackAction())
    }

    @Test
    fun sharedBoardGuards_preventDoubleSkippingAcrossCaptureAndTextEntrances() = runTest(StandardTestDispatcher()) {
        val gateway = FakeRegistrationAndMunicipalityGateway()
        val coordinator = RegistrationBoardCoordinator(scope = this, repository = gateway)

        coordinator.openEntrance(RegistrationEntrance.CAPTURE)
        assertEquals(RegistrationStepId.CAPTURE_SOURCE, coordinator.boardState.value.activeStepId)

        // Calling updateSummaryAndAdvance twice for CAPTURE_SOURCE must only advance once (to CAPTURE_READ)
        assertTrue(coordinator.updateSummaryAndAdvance(RegistrationStepId.CAPTURE_SOURCE, "撮る：ごみ・1枚"))
        assertEquals(RegistrationStepId.CAPTURE_READ, coordinator.boardState.value.activeStepId)
        assertFalse(coordinator.updateSummaryAndAdvance(RegistrationStepId.CAPTURE_SOURCE, "撮る：二重送信"))
        assertEquals(RegistrationStepId.CAPTURE_READ, coordinator.boardState.value.activeStepId)

        // Attaching draft from wrong step (TEXT_WRITE while on CAPTURE_READ) is rejected and cleans up orphan draft
        gateway.docsById[77L] = DocumentEntity(
            id = 77L,
            title = "テスト下書き",
            docType = "GARBAGE",
            imagePathsJoined = "",
            ocrFullText = "",
            ocrLayoutSerialized = "",
            detectedDistrictsCsv = "",
            importedAtEpochMillis = 0L,
            isConfirmed = false,
            isDummy = false,
            extractionSourceNote = "",
        )
        assertFalse(
            coordinator.attachDraftAndAdvanceToReview(
                sourceStep = RegistrationStepId.TEXT_WRITE,
                sourceSummary = "書く：不正",
                docId = 77L,
            )
        )
        advanceUntilIdle()
        assertEquals(RegistrationStepId.CAPTURE_READ, coordinator.boardState.value.activeStepId)
        assertTrue(77L in gateway.deletedDocIds)

        // Valid attach from CAPTURE_READ -> REVIEW -> confirm -> REGISTER locks stepBack
        gateway.docsById[88L] = DocumentEntity(
            id = 88L,
            title = "テスト書類",
            docType = "GARBAGE",
            imagePathsJoined = "",
            ocrFullText = "",
            ocrLayoutSerialized = "",
            detectedDistrictsCsv = "",
            importedAtEpochMillis = 0L,
            isConfirmed = false,
            isDummy = false,
            extractionSourceNote = "",
        )
        assertTrue(
            coordinator.attachDraftAndAdvanceToReview(
                sourceStep = RegistrationStepId.CAPTURE_READ,
                sourceSummary = "読み取り：テスト書類",
                docId = 88L,
            )
        )
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)

        coordinator.confirmDraftAndComplete(88L, "テスト書類", ruleCount = 1, factCount = 0, contactCount = 0)
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REGISTER, coordinator.boardState.value.activeStepId)
        assertNull(coordinator.boardState.value.stepBack())
    }

    @Test
    fun firestoreRestCatalogFetch_followsNextPageTokenAndEncodesSpacesAsPercent20() = runTest {
        val page1Json = """
            {
              "documents": [
                {
                  "name": "projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityCatalog/990010-aoba",
                  "fields": {
                    "municipalityId": {"stringValue": "990010-aoba"},
                    "municipalityCode": {"stringValue": "990010"},
                    "displayName": {"stringValue": "テスト県あおば市"},
                    "prefecture": {"stringValue": "テスト県"},
                    "isFictional": {"booleanValue": false},
                    "packVersion": {"integerValue": "1"},
                    "packHash": {"stringValue": "sha256:aaa"},
                    "updateStatus": {"stringValue": "active"},
                    "areaCount": {"integerValue": "2"}
                  }
                }
              ],
              "nextPageToken": "page-2-token"
            }
        """.trimIndent()
        val page2Json = """
            {
              "documents": [
                {
                  "name": "projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityCatalog/990028-midori",
                  "fields": {
                    "municipalityId": {"stringValue": "990028-midori"},
                    "municipalityCode": {"stringValue": "990028"},
                    "displayName": {"stringValue": "テスト県みどり市"},
                    "prefecture": {"stringValue": "テスト県"},
                    "isFictional": {"booleanValue": false},
                    "packVersion": {"integerValue": "1"},
                    "packHash": {"stringValue": "sha256:bbb"},
                    "updateStatus": {"stringValue": "active"},
                    "areaCount": {"integerValue": "3"}
                  }
                }
              ]
            }
        """.trimIndent()

        val requestedUrls = mutableListOf<String>()
        val source = FirestoreRestMunicipalityPackSource { url ->
            requestedUrls.add(url)
            when {
                url.contains("pageToken=page-2-token") -> FirestoreRestMunicipalityPackSource.HttpGetResult(200, page2Json)
                url.contains("/municipalityCatalog?") -> FirestoreRestMunicipalityPackSource.HttpGetResult(200, page1Json)
                else -> FirestoreRestMunicipalityPackSource.HttpGetResult(404, "{}")
            }
        }

        val items = source.fetchCatalog().getOrThrow()
        assertEquals(2, items.size)
        assertEquals(listOf("990010-aoba", "990028-midori"), items.map { it.municipalityId })
        assertEquals(2, requestedUrls.size)

        // Space in pack ID must be percent-encoded as %20 (not '+')
        source.fetchPack("990010 test")
        assertTrue(requestedUrls.last().endsWith("/municipalityPacks/990010%20test"))
    }

    @Test
    fun documentFieldOnlyPackVersion_fromNationalCatalog_completesFullImportFlow() = runTest(StandardTestDispatcher()) {
        // Simulates live Firestore format where packVersion exists on document/catalog fields
        // and is omitted from payloadJson, using a strictly fictional municipality.
        val payloadJsonWithoutPackVersion = """
            {
              "schemaVersion": 2,
              "municipalityId": "990079-sakura",
              "municipalityCode": "990079",
              "displayName": "テスト県さくら市",
              "prefecture": "テスト県",
              "isFictional": false,
              "source": {
                "name": "さくら市オープンデータ（架空テスト）",
                "url": "https://example.invalid/990079",
                "license": "CC BY 4.0",
                "licenseUrl": "https://example.invalid/license",
                "validFrom": "2026-04-01",
                "validTo": "2027-03-31",
                "lastVerifiedAt": "2026-12-17",
                "exceptionsIncluded": false,
                "municipalityCode": "990079"
              },
              "categories": ["もえるごみ", "資源プラスチック"],
              "areas": [
                [
                  "990079-sakura-a1",
                  "中央区（テスト）",
                  ["中央町"],
                  [
                    [0, 0, [1, 4], [], "朝8:00まで"],
                    [1, 1, [3], [2, 4], "第2・4水曜"]
                  ],
                  []
                ]
              ]
            }
        """.trimIndent()
        val hash = MunicipalityPackParser.canonicalSha256Hash(payloadJsonWithoutPackVersion)
        val doc = MunicipalityPackDocument(
            municipalityId = "990079-sakura",
            packVersion = 1,
            packHash = hash,
            payloadJson = payloadJsonWithoutPackVersion,
            updatedAt = "2026-12-17",
        )
        val catalogItem = MunicipalityCatalogItem(
            municipalityId = "990079-sakura",
            displayName = "テスト県さくら市",
            prefecture = "テスト県",
            isFictional = false,
            sourceName = "さくら市オープンデータ（架空テスト）",
            sourceUrl = "https://example.invalid/990079",
            licenseName = "CC BY 4.0",
            licenseUrl = "https://example.invalid/license",
            validFrom = "2026-04-01",
            validTo = "2027-03-31",
            lastVerifiedAt = "2026-12-17",
            packVersion = 1,
            packHash = hash,
            exceptionsIncluded = false,
            updateStatus = "active",
            areaCount = 1,
            municipalityCode = "990079",
        )

        val validation = MunicipalityPackParser.parseAndValidatePack(doc, catalogItem)
        assertTrue("Expected valid pack without payloadJson.packVersion, got: $validation", validation is PackValidationResult.Valid)
        val valid = validation as PackValidationResult.Valid

        val sourceMuni = buildSourceMunicipality("990079", "さくら市", schedulePackAvailableInCatalog = true)
        val prefSummary = PrefectureShardSummary("99", "テスト県", 1, "abc", 512)
        val manifest = SourceCatalogManifest(
            schemaVersion = 1,
            generatedAt = "2026-12-17",
            municipalityCount = 1,
            sourceRows = 1,
            statusCounts = mapOf(SourceInventoryStatus.VERIFIED to 1),
            sourceTypeCounts = mapOf("csv" to 1),
            importantNote = "",
            prefectures = listOf(prefSummary),
        )
        val shard = SourceCatalogShardPayload(
            schemaVersion = 1,
            generatedAt = "2026-12-17",
            prefectureCode = "99",
            prefecture = "テスト県",
            municipalities = listOf(sourceMuni),
        )

        val gateway = FakeRegistrationAndMunicipalityGateway(
            catalogItems = mutableListOf(catalogItem),
            packsById = linkedMapOf(
                catalogItem.municipalityId to PackFetchOutcome(
                    payload = valid.payload,
                    computedHash = valid.computedHash,
                    fromCache = false,
                )
            ),
            manifestOutcome = SourceManifestSyncOutcome(manifest = manifest),
            shardOutcomes = linkedMapOf("99" to PrefectureShardFetchOutcome(shard = shard)),
        )
        val (coordinator, controller) = createHarness(gateway)

        controller.openMunicipalityBoard()
        advanceUntilIdle()
        controller.selectPrefectureAndLoadShard(prefSummary)
        advanceUntilIdle()
        controller.selectSourceMunicipality(sourceMuni)
        val availability = MunicipalityPackMapping.resolveAvailability(sourceMuni, gateway.catalogItems)
        assertTrue(availability is MunicipalityPackAvailability.PackAvailable)

        controller.openMappedSchedulePack((availability as MunicipalityPackAvailability.PackAvailable).packId, advanceToAreaOnSuccess = true)
        advanceUntilIdle()
        assertEquals(RegistrationStepId.MUNICIPALITY_AREA, coordinator.boardState.value.activeStepId)

        controller.selectMunicipalityArea("990079-sakura-a1")
        assertTrue(controller.advanceAreaToReview())
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REVIEW, coordinator.boardState.value.activeStepId)

        assertTrue(controller.confirmMunicipalityFromBoard())
        advanceUntilIdle()
        assertEquals(RegistrationStepId.REGISTER, coordinator.boardState.value.activeStepId)
        assertEquals(2, gateway.savedRules.size)
        assertEquals(1, gateway.savedSubscriptions.single().installedPackVersion)
    }
}
