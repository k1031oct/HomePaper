package app.homepaper.prototype

import app.homepaper.prototype.data.local.SourceCatalogShardCacheEntity
import app.homepaper.prototype.data.municipality.FirestoreRestMunicipalityPackSource
import app.homepaper.prototype.data.municipality.MunicipalityPackSource
import app.homepaper.prototype.data.municipality.NationalSourceCatalogRepository
import app.homepaper.prototype.data.municipality.SourceCatalogShardStore
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackDocument
import app.homepaper.prototype.domain.municipality.MunicipalityPackAvailability
import app.homepaper.prototype.domain.municipality.MunicipalityPackMapping
import app.homepaper.prototype.domain.municipality.MunicipalityPackParser
import app.homepaper.prototype.domain.municipality.MunicipalityRuleConverter
import app.homepaper.prototype.domain.municipality.MunicipalityRuleKind
import app.homepaper.prototype.domain.municipality.NationalSourceCatalogParser
import app.homepaper.prototype.domain.municipality.PackValidationResult
import app.homepaper.prototype.domain.municipality.SourceCatalogMunicipality
import app.homepaper.prototype.domain.municipality.SourceCatalogShardDocument
import app.homepaper.prototype.domain.municipality.SourceCatalogValidationResult
import app.homepaper.prototype.domain.municipality.SourceInventoryStatus
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for the v4.0 National Official Source Catalog integration and
 * extended rule/exception safety guarantees.
 */
class NationalSourceCatalogTest {

    private class InMemoryShardStore : SourceCatalogShardStore {
        private val map = LinkedHashMap<String, SourceCatalogShardCacheEntity>()
        private val idsFlow = MutableStateFlow<List<String>>(emptyList())

        override suspend fun getShard(docId: String): SourceCatalogShardCacheEntity? = map[docId]

        override suspend fun saveShard(shard: SourceCatalogShardCacheEntity) {
            map[shard.docId] = shard
            idsFlow.value = map.keys.toList()
        }

        override fun observeCachedDocIds(): Flow<List<String>> = idsFlow
    }

    private class FakePackSource(
        var failNetwork: Boolean = false,
        var docs: MutableMap<String, SourceCatalogShardDocument> = LinkedHashMap(),
    ) : MunicipalityPackSource {
        var fetchCount: Int = 0
        val requestedDocIds = mutableListOf<String>()

        override val transportLabel: String = "Fake"

        override suspend fun fetchCatalog(): Result<List<MunicipalityCatalogItem>> =
            Result.success(emptyList())

        override suspend fun fetchPack(municipalityId: String): Result<MunicipalityPackDocument> =
            Result.failure(IOException("unused"))

        override suspend fun fetchSourceCatalogDocument(docId: String): Result<SourceCatalogShardDocument> {
            fetchCount++
            requestedDocIds.add(docId)
            if (failNetwork) {
                return Result.failure(IOException("offline"))
            }
            val doc = docs[docId] ?: return Result.failure(IOException("not found: $docId"))
            return Result.success(doc)
        }
    }

    private fun buildSampleShardDoc(
        prefCode: String = "23",
        prefName: String = "愛知県",
    ): SourceCatalogShardDocument {
        val payloadJson = """
            {
              "schemaVersion": 1,
              "generatedAt": "2026-12-16",
              "prefectureCode": "$prefCode",
              "prefecture": "$prefName",
              "municipalities": [
                {
                  "id": "232068",
                  "municipalityCode": "232068",
                  "municipality": "春日井市",
                  "municipalityType": "city",
                  "prefectureCode": "$prefCode",
                  "prefecture": "$prefName",
                  "inventoryStatus": "needs_review",
                  "availability": "source_catalog_only",
                  "schedulePackAvailable": false,
                  "sourceType": "pdf",
                  "adapterGroup": "pdf_review",
                  "reuseStatus": "unclear",
                  "sourceUrl": "https://www.city.kasugai.lg.jp/kurashi/gomi/index.html",
                  "effectivePeriod": "本文に対象期間なし",
                  "checkedAt": "2026-12-16",
                  "sources": [
                    {
                      "title": "春日井市ごみ収集日一覧",
                      "sourceType": "pdf",
                      "sourceUrl": "https://www.city.kasugai.lg.jp/kurashi/gomi/index.html",
                      "checkedAt": "2026-12-16"
                    }
                  ]
                },
                {
                  "id": "231002",
                  "municipalityCode": "231002",
                  "municipality": "名古屋市",
                  "municipalityType": "designated_city",
                  "prefectureCode": "$prefCode",
                  "prefecture": "$prefName",
                  "inventoryStatus": "verified",
                  "availability": "source_catalog_only",
                  "schedulePackAvailable": false,
                  "sourceType": "csv",
                  "adapterGroup": "csv_standard",
                  "reuseStatus": "clear",
                  "sourceUrl": "https://www.city.nagoya.jp/example-gomi.csv",
                  "licenseName": "CC BY 4.0",
                  "licenseUrl": "https://creativecommons.org/licenses/by/4.0/",
                  "effectivePeriod": "2026-04-01〜2027-03-31",
                  "checkedAt": "2026-12-16",
                  "sources": []
                },
                {
                  "id": "239999",
                  "municipalityCode": "239999",
                  "municipality": "未発見テスト村",
                  "municipalityType": "village",
                  "prefectureCode": "$prefCode",
                  "prefecture": "$prefName",
                  "inventoryStatus": "not_found",
                  "availability": "source_catalog_only",
                  "schedulePackAvailable": false,
                  "sourceType": "unknown",
                  "adapterGroup": "",
                  "reuseStatus": "",
                  "checkedAt": "2026-12-16",
                  "sources": []
                }
              ]
            }
        """.trimIndent()
        val sha = NationalSourceCatalogParser.rawSha256Hex(payloadJson)
        return SourceCatalogShardDocument(
            docId = prefCode,
            prefectureCode = prefCode,
            prefecture = prefName,
            municipalityCount = 3,
            schemaVersion = 1,
            generatedAt = "2026-12-16",
            sha256 = sha,
            payloadJson = payloadJson,
        )
    }

    private fun buildSampleManifestDoc(aichiSha: String): SourceCatalogShardDocument {
        val payloadJson = """
            {
              "schemaVersion": 1,
              "generatedAt": "2026-12-16",
              "municipalityCount": 1741,
              "sourceRows": 1770,
              "statusCounts": {
                "verified": 188,
                "candidate": 207,
                "needs_review": 1139,
                "not_found": 207
              },
              "sourceTypeCounts": {
                "pdf": 584,
                "csv": 31,
                "unknown": 1018
              },
              "important": "schedulePackAvailable=false means official source catalog only, not converted collection dates.",
              "prefectures": [
                {
                  "id": "23",
                  "prefectureCode": "23",
                  "prefecture": "愛知県",
                  "municipalityCount": 54,
                  "sha256": "$aichiSha",
                  "bytes": 49918
                },
                {
                  "id": "13",
                  "prefectureCode": "13",
                  "prefecture": "東京都",
                  "municipalityCount": 62,
                  "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                  "bytes": 52000
                }
              ]
            }
        """.trimIndent()
        val sha = NationalSourceCatalogParser.rawSha256Hex(payloadJson)
        return SourceCatalogShardDocument(
            docId = "manifest",
            prefectureCode = "manifest",
            prefecture = "",
            municipalityCount = 1741,
            schemaVersion = 1,
            generatedAt = "2026-12-16",
            sha256 = sha,
            payloadJson = payloadJson,
        )
    }

    @Test
    fun manifestAndPrefectureShardParsing_validatesRawSha256AndHandlesMissingFieldsHonestly() {
        val aichiDoc = buildSampleShardDoc()
        val manifestDoc = buildSampleManifestDoc(aichiDoc.sha256)

        val manifestRes = NationalSourceCatalogParser.parseAndValidateManifest(manifestDoc)
        assertTrue("Manifest should be valid: $manifestRes", manifestRes is SourceCatalogValidationResult.Valid)
        val manifest = (manifestRes as SourceCatalogValidationResult.Valid).data
        assertEquals(1741, manifest.municipalityCount)
        assertEquals(188, manifest.countFor(SourceInventoryStatus.VERIFIED))
        assertEquals(207, manifest.countFor(SourceInventoryStatus.CANDIDATE))
        assertEquals(1139, manifest.countFor(SourceInventoryStatus.NEEDS_REVIEW))
        assertEquals(207, manifest.countFor(SourceInventoryStatus.NOT_FOUND))
        // Sorted by prefectureCode ("13" before "23")
        assertEquals(listOf("13", "23"), manifest.prefectures.map { it.prefectureCode })

        val shardRes = NationalSourceCatalogParser.parseAndValidatePrefectureShard(
            doc = aichiDoc,
            expectedManifestSha256 = aichiDoc.sha256,
        )
        assertTrue("Shard should be valid: $shardRes", shardRes is SourceCatalogValidationResult.Valid)
        val shard = (shardRes as SourceCatalogValidationResult.Valid).data
        assertEquals("23", shard.prefectureCode)
        assertEquals("愛知県", shard.prefecture)
        assertEquals(3, shard.municipalities.size)

        val notFoundMuni = shard.municipalities.first { it.municipalityCode == "239999" }
        assertEquals(SourceInventoryStatus.NOT_FOUND, notFoundMuni.inventoryStatus)
        assertEquals(SourceCatalogMunicipality.MISSING_FIELD_LABEL, notFoundMuni.displayLicenseName)
        assertEquals(SourceCatalogMunicipality.MISSING_FIELD_LABEL, notFoundMuni.displayEffectivePeriod)
        assertEquals("", notFoundMuni.primaryOfficialUrl)
    }

    @Test
    fun sha256Mismatch_rejectsManifestAndPrefectureShard() {
        val aichiDoc = buildSampleShardDoc()
        val manifestDoc = buildSampleManifestDoc(aichiDoc.sha256)

        // 1. Tampered manifest payloadJson
        val badManifest = NationalSourceCatalogParser.parseAndValidateManifest(
            manifestDoc.copy(payloadJson = manifestDoc.payloadJson.replace("1741", "1742"))
        )
        assertTrue("Tampered manifest must fail SHA-256", badManifest is SourceCatalogValidationResult.Invalid)

        // 2. Tampered prefecture shard payloadJson
        val badShard = NationalSourceCatalogParser.parseAndValidatePrefectureShard(
            aichiDoc.copy(payloadJson = aichiDoc.payloadJson.replace("名古屋市", "名古や市"))
        )
        assertTrue("Tampered shard must fail SHA-256", badShard is SourceCatalogValidationResult.Invalid)

        // 3. Valid shard document SHA-256 that disagrees with manifest's expected prefecture SHA-256
        val manifestMismatch = NationalSourceCatalogParser.parseAndValidatePrefectureShard(
            doc = aichiDoc,
            expectedManifestSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
        )
        assertTrue("Manifest SHA mismatch must fail", manifestMismatch is SourceCatalogValidationResult.Invalid)
    }

    @Test
    fun repositoryCacheFallback_usesVerifiedCacheWhenOffline_andThrottlesWeekly() = runBlocking {
        val aichiDoc = buildSampleShardDoc()
        val manifestDoc = buildSampleManifestDoc(aichiDoc.sha256)
        val fakeSource = FakePackSource(
            docs = linkedMapOf(
                "manifest" to manifestDoc,
                "23" to aichiDoc,
            )
        )
        val store = InMemoryShardStore()
        val repo = NationalSourceCatalogRepository(fakeSource, store)

        val t0 = 1_700_000_000_000L
        // 1. Initial manifest fetch goes to network and caches in store
        val firstManifest = repo.loadManifest(forceRefresh = false, nowEpochMillis = t0)
        assertNotNull(firstManifest.manifest)
        assertFalse(firstManifest.fromCache)
        assertEquals(1, fakeSource.fetchCount)

        // 2. Second manifest fetch 2 days later uses cache (weekly throttle)
        val twoDaysLater = t0 + (2L * 24 * 60 * 60 * 1000)
        val throttledManifest = repo.loadManifest(forceRefresh = false, nowEpochMillis = twoDaysLater)
        assertNotNull(throttledManifest.manifest)
        assertTrue(throttledManifest.fromCache)
        assertTrue(throttledManifest.skippedDueToWeeklyThrottle)
        assertEquals(1, fakeSource.fetchCount)

        // 3. Fetch prefecture shard "23" once -> caches it
        val firstShard = repo.loadPrefectureShard(
            prefectureCode = "23",
            expectedManifestSha256 = aichiDoc.sha256,
            forceNetworkRefresh = false,
            nowEpochMillis = t0,
        )
        assertNotNull(firstShard.shard)
        assertFalse(firstShard.fromCache)
        assertEquals(listOf("manifest", "23"), fakeSource.requestedDocIds)

        // 4. Go offline and force refresh -> gracefully falls back to verified local cache!
        fakeSource.failNetwork = true
        val offlineManifest = repo.loadManifest(forceRefresh = true, nowEpochMillis = twoDaysLater)
        assertNotNull("Expected cached manifest fallback when offline", offlineManifest.manifest)
        assertTrue(offlineManifest.fromCache)
        assertNotNull(offlineManifest.errorMessage)

        val offlineShard = repo.loadPrefectureShard(
            prefectureCode = "23",
            expectedManifestSha256 = aichiDoc.sha256,
            forceNetworkRefresh = true,
            nowEpochMillis = twoDaysLater,
        )
        assertNotNull("Expected cached shard fallback when offline", offlineShard.shard)
        assertTrue(offlineShard.fromCache)
        assertEquals(3, offlineShard.shard!!.municipalities.size)
        assertNotNull(offlineShard.errorMessage)
    }

    @Test
    fun statusLabelMapping_matchesOfficialJapaneseLabels() {
        assertEquals("確認済み出典", SourceInventoryStatus.fromWireName("verified").labelJa)
        assertEquals("候補", SourceInventoryStatus.fromWireName("candidate").labelJa)
        assertEquals("要確認", SourceInventoryStatus.fromWireName("needs_review").labelJa)
        assertEquals("未発見", SourceInventoryStatus.fromWireName("not_found").labelJa)
    }

    @Test
    fun packAvailabilityBranching_mapsKasugai232068AndNeverMarksUnconvertedAsPackAvailable() {
        val aichiDoc = buildSampleShardDoc()
        val shard = (NationalSourceCatalogParser.parseAndValidatePrefectureShard(aichiDoc)
            as SourceCatalogValidationResult.Valid).data

        val kasugaiCatalogItem = MunicipalityCatalogItem(
            municipalityId = "23206-kasugai",
            displayName = "愛知県春日井市",
            prefecture = "愛知県",
            isFictional = false,
            sourceName = "春日井市オープンデータ",
            sourceUrl = "https://www.city.kasugai.lg.jp/",
            licenseName = "CC BY 4.0",
            licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
            validFrom = "2026-01-01",
            validTo = "2026-12-31",
            lastVerifiedAt = "2026-12-16",
            packVersion = 1,
            packHash = "sha256:6b1de9499f3021b3e38ceadc100b4ac0659ee4847d05f439bcf11bd863567d28",
            exceptionsIncluded = true,
            updateStatus = "active",
            areaCount = 17,
        )
        val fictionalCatalogItem = kasugaiCatalogItem.copy(
            municipalityId = "fictional-hoshizora",
            displayName = "星空市【架空・形式検証用】",
            prefecture = "架空県",
            isFictional = true,
        )
        val catalogItems = listOf(kasugaiCatalogItem, fictionalCatalogItem)

        // 1. Explicit Kasugai mapping: 232068 -> 23206-kasugai
        assertEquals("23206-kasugai", MunicipalityPackMapping.resolvePackId("232068", catalogItems))
        val kasugaiMuni = shard.municipalities.first { it.municipalityCode == "232068" }
        val kasugaiAvailability = MunicipalityPackMapping.resolveAvailability(kasugaiMuni, catalogItems)
        assertTrue(kasugaiAvailability is MunicipalityPackAvailability.PackAvailable)
        assertEquals("23206-kasugai", (kasugaiAvailability as MunicipalityPackAvailability.PackAvailable).packId)
        assertEquals(kasugaiCatalogItem, kasugaiAvailability.catalogItem)

        // 2. Verified unconverted municipality (Nagoya 231002) MUST remain SourceCatalogOnly
        val nagoyaMuni = shard.municipalities.first { it.municipalityCode == "231002" }
        assertEquals(
            MunicipalityPackAvailability.SourceCatalogOnly,
            MunicipalityPackMapping.resolveAvailability(nagoyaMuni, catalogItems),
        )
        assertNull(MunicipalityPackMapping.resolvePackId("231002", catalogItems))

        // 3. Not found municipality MUST remain SourceCatalogOnly
        val notFoundMuni = shard.municipalities.first { it.municipalityCode == "239999" }
        assertEquals(
            MunicipalityPackAvailability.SourceCatalogOnly,
            MunicipalityPackMapping.resolveAvailability(notFoundMuni, catalogItems),
        )
    }

    @Test
    fun extendedRuleKinds_monthParitySupported_unknownAndSeasonalOriginalTextNeverBecomeConfirmedRules() {
        val payloadJson = """
            {
              "schemaVersion": 2,
              "municipalityId": "test-ext-rules",
              "displayName": "拡張ルール検証市",
              "prefecture": "検証県",
              "isFictional": true,
              "packVersion": 1,
              "source": {
                "name": "検証データ",
                "url": "https://example.invalid/ext",
                "license": "検証専用",
                "licenseUrl": "https://example.invalid/license",
                "validFrom": "2026-01-01",
                "validTo": "2026-12-31",
                "lastVerifiedAt": "2026-12-16",
                "exceptionsIncluded": true,
                "exceptionNote": "拡張ルール検証"
              },
              "categories": [
                "燃やすごみ",
                "小型家電（奇数月）",
                "粗大ごみ",
                "年末年始特記"
              ],
              "areas": [
                [
                  "ext-a",
                  "テスト地区",
                  ["テスト町"],
                  [
                    [0, 0, [1, 4], [], "朝8:30まで"],
                    [1, 3, [3], [2], "odd", "奇数月の第2水曜"],
                    [2, 4, [], [], "収集日は環境課へ要問い合わせ"],
                    [3, 5, [], [], "12月29日〜1月3日は特別収集日程（詳細は広報紙12月号参照）"]
                  ],
                  [
                    ["2026-12-31", 0, 0, null, "年末休止"],
                    ["", -1, 2, null, "台風接近時は午前7時判断で休止（振替なし）"]
                  ]
                ]
              ]
            }
        """.trimIndent()

        val hash = MunicipalityPackParser.canonicalSha256Hash(payloadJson)
        val doc = MunicipalityPackDocument(
            municipalityId = "test-ext-rules",
            packVersion = 1,
            packHash = hash,
            payloadJson = payloadJson,
            updatedAt = "2026-12-16",
        )

        val validation = MunicipalityPackParser.parseAndValidatePack(doc, expectedCatalog = null)
        assertTrue("Extended rule pack should parse cleanly: $validation", validation is PackValidationResult.Valid)
        val payload = (validation as PackValidationResult.Valid).payload
        val area = payload.areas.single()

        // Only WEEKLY and MONTH_PARITY_NTH_WEEKDAY become confirmed ScheduleRuleEntities!
        val converted = MunicipalityRuleConverter.convertAreaToRules(payload, area)
        assertEquals(2, converted.size)
        assertEquals(listOf("燃やすごみ", "小型家電（奇数月）"), converted.map { it.rule.name })

        // Verify month_parity_nth_weekday (ODD 2nd Wednesday):
        // 2026-01-14 is 2nd Wednesday of January (odd month -> TRUE)
        // 2026-02-11 is 2nd Wednesday of February (even month -> FALSE)
        // 2026-03-11 is 2nd Wednesday of March (odd month -> TRUE)
        val oddRule = converted.first { it.rule.name == "小型家電（奇数月）" }.rule
        assertEquals("ODD", oddRule.monthParity)
        assertEquals("奇数月 第2水曜", ScheduleDateCalculator.describeRecurrence(oddRule))
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(oddRule, emptyList(), AppDate(2026, 1, 14)))
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(oddRule, emptyList(), AppDate(2026, 2, 11)))
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(oddRule, emptyList(), AppDate(2026, 3, 11)))

        // Verify seasonal_exception_original_text exception is NEVER converted into ScheduleExceptionEntity!
        val burnableExceptions = converted.first { it.rule.name == "燃やすごみ" }.exceptions
        assertEquals(1, burnableExceptions.size)
        assertEquals("2026-12-31", burnableExceptions.single().skipDateIso)

        // Verify non-registrable items retain exact verbatim text in extractNonRegistrableNotices
        val notices = MunicipalityRuleConverter.extractNonRegistrableNotices(area)
        assertEquals(3, notices.size)
        assertTrue(
            notices.any {
                it.kind == MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED &&
                    it.originalText == "収集日は環境課へ要問い合わせ"
            }
        )
        assertTrue(
            notices.any {
                it.kind == MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT &&
                    it.originalText == "12月29日〜1月3日は特別収集日程（詳細は広報紙12月号参照）"
            }
        )
        assertTrue(
            notices.any {
                it.kind == MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT &&
                    it.originalText == "台風接近時は午前7時判断で休止（振替なし）"
            }
        )
    }

    @Test
    fun firestoreRestSource_validatesDocIdsAndParsesSourceCatalogDocument() = runBlocking {
        val sampleDoc = buildSampleShardDoc("23", "愛知県")
        val escapedPayload = sampleDoc.payloadJson
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        val restJson = """
            {
              "name": "projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalitySourceCatalogPrefectures/23",
              "fields": {
                "prefectureCode": {"stringValue": "23"},
                "prefecture": {"stringValue": "愛知県"},
                "municipalityCount": {"integerValue": "3"},
                "schemaVersion": {"integerValue": "1"},
                "generatedAt": {"stringValue": "2026-12-16"},
                "sha256": {"stringValue": "${sampleDoc.sha256}"},
                "payloadJson": {"stringValue": "$escapedPayload"}
              }
            }
        """.trimIndent()

        var requestedUrl = ""
        val source = FirestoreRestMunicipalityPackSource { url ->
            requestedUrl = url
            FirestoreRestMunicipalityPackSource.HttpGetResult(200, restJson)
        }

        val fetched = source.fetchSourceCatalogDocument("23").getOrThrow()
        assertTrue(requestedUrl.endsWith("/municipalitySourceCatalogPrefectures/23"))
        assertEquals("23", fetched.prefectureCode)
        assertEquals(sampleDoc.sha256, fetched.sha256)

        // Invalid docIds (e.g. search strings or path traversal) MUST be rejected before any HTTP call
        val badResult = source.fetchSourceCatalogDocument("春日井市")
        assertTrue(badResult.isFailure)
        val traversalResult = source.fetchSourceCatalogDocument("../municipalityPacks")
        assertTrue(traversalResult.isFailure)
    }
}
