package app.homepaper.prototype

import app.homepaper.prototype.data.local.HomePaperDatabase
import app.homepaper.prototype.data.municipality.FirestoreRestMunicipalityPackSource
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackAvailability
import app.homepaper.prototype.domain.municipality.MunicipalityPackDocument
import app.homepaper.prototype.domain.municipality.MunicipalityPackMapping
import app.homepaper.prototype.domain.municipality.MunicipalityPackParser
import app.homepaper.prototype.domain.municipality.MunicipalityRuleConverter
import app.homepaper.prototype.domain.municipality.MunicipalityRuleKind
import app.homepaper.prototype.domain.municipality.PackValidationResult
import app.homepaper.prototype.domain.municipality.SourceCatalogMunicipality
import app.homepaper.prototype.domain.municipality.SourceInventoryStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for HomePaper v5.0:
 * - Fukui-style extended rule kinds (weekly, monthlyNth, monthParityNth + overrides + skip=0,
 *   monthParityLast + overrides, specificMonthsNth, unknownInquiryRequired, seasonalExceptionOriginalText)
 * - Extended source metadata (credit, csvUpdatedAt, sourceCsvSha256, municipalityCode, unknown keys)
 * - Wakasa-cho 2-region pack town search distinction
 * - Hamamatsu-style calendar No + town aliases + suspended exceptions
 * - Generalized 6-digit municipalityCode mapping & deferred municipalities never marked available
 * - Kasugai fallback & Firestore REST municipalityCode compatibility
 */
class MunicipalityPackV5Test {

    private fun makeCatalogItem(
        municipalityId: String,
        municipalityCode: String,
        displayName: String,
        prefecture: String,
        packHash: String = "sha256:dummy",
        areaCount: Int = 1,
        exceptionsIncluded: Boolean = false,
        isFictional: Boolean = false,
    ): MunicipalityCatalogItem = MunicipalityCatalogItem(
        municipalityId = municipalityId,
        displayName = displayName,
        prefecture = prefecture,
        isFictional = isFictional,
        sourceName = "$displayName オープンデータ",
        sourceUrl = "https://example.invalid/$municipalityId",
        licenseName = "CC BY 4.0",
        licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
        validFrom = "2026-04-01",
        validTo = "2027-03-31",
        lastVerifiedAt = "2026-12-16",
        packVersion = 1,
        packHash = packHash,
        exceptionsIncluded = exceptionsIncluded,
        updateStatus = "active",
        areaCount = areaCount,
        municipalityCode = municipalityCode,
    )

    private fun makeSourceCatalogMunicipality(
        code: String,
        prefCode: String,
        prefName: String,
        name: String,
        schedulePackAvailableInCatalog: Boolean = false,
    ): SourceCatalogMunicipality = SourceCatalogMunicipality(
        id = code,
        municipalityCode = code,
        municipality = name,
        municipalityType = "city",
        prefectureCode = prefCode,
        prefecture = prefName,
        inventoryStatus = SourceInventoryStatus.VERIFIED,
        availability = if (schedulePackAvailableInCatalog) "schedule_pack_available" else "source_catalog_only",
        schedulePackAvailableInCatalog = schedulePackAvailableInCatalog,
        sourceType = "csv",
        adapterGroup = "csv_standard",
        reuseStatus = "clear",
        sourceUrl = "https://example.invalid/$code.csv",
        landingUrl = "",
        licenseName = "CC BY 4.0",
        licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
        effectivePeriod = "2026-04-01〜2027-03-31",
        checkedAt = "2026-12-16",
        sources = emptyList(),
    )

    @Test
    fun fukuiStyleExtendedRules_andExtendedSourceMetadata_parseAndCalculateAccurately() {
        val payloadJson = """
            {
              "schemaVersion": 2,
              "municipalityId": "182010-fukui",
              "displayName": "福井県福井市",
              "prefecture": "福井県",
              "isFictional": false,
              "packVersion": 1,
              "source": {
                "name": "福井県オープンデータライブラリ ごみ収集日CSV",
                "url": "https://data.bodik.jp/example-fukui",
                "license": "CC BY 4.0",
                "licenseUrl": "https://creativecommons.org/licenses/by/4.0/deed.ja",
                "validFrom": "2026-04-01",
                "validTo": "2027-03-31",
                "lastVerifiedAt": "2026-12-16",
                "exceptionsIncluded": false,
                "exceptionNote": "祝日・年末年始の休止は福井市公式カレンダーをご確認ください。",
                "credit": "福井市（福井県オープンデータライブラリ経由）",
                "csvUpdatedAt": "2026-03-20",
                "sourceCsvSha256": [
                  "1111111111111111111111111111111111111111111111111111111111111111",
                  "2222222222222222222222222222222222222222222222222222222222222222"
                ],
                "municipalityCode": "182010",
                "unknownExtraMetadata": "must_be_safely_ignored"
              },
              "categories": [
                "燃やせるごみ",
                "プラスチック資源",
                "燃やせないごみ",
                "資源びん・かん",
                "有害ごみ",
                "小型家電",
                "粗大ごみ",
                "積雪期注記"
              ],
              "areas": [
                [
                  "fukui-area-1",
                  "順化地区",
                  ["順化", "大手", "中央"],
                  [
                    [0, 0, [1, 4], [], "朝8:00まで"],
                    [1, 1, [3], [2, 4], "第2・4水曜"],
                    [2, 3, [3], [1], "奇数月第1水（5月は第2水）", {"parity": "odd", "overrides": [[5, 2]]}],
                    [3, 3, [3], [3], "偶数月第3水（2月休み）", {"parity": "even", "overrides": [[2, 0]]}],
                    [4, 7, [5], [], "偶数月最終金（8月は第3金）", {"parity": "even", "overrides": [[8, 3]]}],
                    [5, 6, [2], [3], "年4回（3・6・9・12月第3火）", {"months": [6, 9, 12, 3]}],
                    [6, 4, [], [], "", {"original": "各地区公民館へお問い合わせください"}],
                    [7, 5, [], [], "", {"original": "1〜2月の積雪期は収集時間が前後する場合があります"}]
                  ],
                  []
                ]
              ]
            }
        """.trimIndent()

        val hash = MunicipalityPackParser.canonicalSha256Hash(payloadJson)
        val catalog = makeCatalogItem(
            municipalityId = "182010-fukui",
            municipalityCode = "182010",
            displayName = "福井県福井市",
            prefecture = "福井県",
            packHash = hash,
            areaCount = 1,
            exceptionsIncluded = false,
        )
        val doc = MunicipalityPackDocument(
            municipalityId = "182010-fukui",
            packVersion = 1,
            packHash = hash,
            payloadJson = payloadJson,
            updatedAt = "2026-12-16",
        )

        val validation = MunicipalityPackParser.parseAndValidatePack(doc, catalog)
        assertTrue("Expected Valid, got: $validation", validation is PackValidationResult.Valid)
        val payload = (validation as PackValidationResult.Valid).payload

        // Extended source metadata parsed cleanly without failing on unknown keys
        assertEquals("福井市（福井県オープンデータライブラリ経由）", payload.source.credit)
        assertEquals("2026-03-20", payload.source.csvUpdatedAt)
        assertEquals(2, payload.source.sourceCsvSha256.size)
        assertEquals("182010", payload.source.municipalityCode)
        assertFalse(payload.source.exceptionsIncluded)

        val area = payload.areas.single()
        val converted = MunicipalityRuleConverter.convertAreaToRules(payload, area)
        // Only kinds 0,1,3,3,7,6 -> 6 registrable rules. Kinds 4 & 5 MUST NEVER be converted!
        assertEquals(6, converted.size)
        assertTrue(converted.none { it.rule.name == "粗大ごみ" })
        assertTrue(converted.none { it.rule.name == "積雪期注記" })

        // Non-registrable notices preserve original wording verbatim
        val notices = MunicipalityRuleConverter.extractNonRegistrableNotices(area)
        assertEquals(2, notices.size)
        val inquiry = notices.first { it.category == "粗大ごみ" }
        assertEquals(MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED, inquiry.kind)
        assertEquals("各地区公民館へお問い合わせください", inquiry.originalText)
        val seasonal = notices.first { it.category == "積雪期注記" }
        assertEquals(MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT, seasonal.kind)
        assertEquals("1〜2月の積雪期は収集時間が前後する場合があります", seasonal.originalText)

        // 1. weekly: Mon/Thu
        val weekly = converted.first { it.rule.name == "燃やせるごみ" }.rule
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(weekly, emptyList(), AppDate(2026, 4, 6))) // Mon
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(weekly, emptyList(), AppDate(2026, 4, 7))) // Tue

        // 2. monthlyNth: 2nd & 4th Wed
        val monthlyNth = converted.first { it.rule.name == "プラスチック資源" }.rule
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(monthlyNth, emptyList(), AppDate(2026, 4, 8))) // 2nd Wed
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(monthlyNth, emptyList(), AppDate(2026, 4, 15))) // 3rd Wed

        // 3. monthParityNth (odd, 1st Wed, May overridden to 2nd Wed)
        val oddWithOverride = converted.first { it.rule.name == "燃やせないごみ" }.rule
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(oddWithOverride, emptyList(), AppDate(2026, 3, 4))) // Mar 1st Wed
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(oddWithOverride, emptyList(), AppDate(2026, 4, 1))) // Apr (even)
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(oddWithOverride, emptyList(), AppDate(2026, 5, 6))) // May 1st Wed overridden!
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(oddWithOverride, emptyList(), AppDate(2026, 5, 13))) // May 2nd Wed!
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(oddWithOverride, emptyList(), AppDate(2026, 7, 1))) // Jul 1st Wed

        // 4. monthParityNth (even, 3rd Wed, Feb skipped via override 0)
        val evenWithSkip = converted.first { it.rule.name == "資源びん・かん" }.rule
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(evenWithSkip, emptyList(), AppDate(2026, 2, 18))) // Feb 3rd Wed skipped!
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(evenWithSkip, emptyList(), AppDate(2026, 3, 18))) // Mar (odd)
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(evenWithSkip, emptyList(), AppDate(2026, 4, 15))) // Apr 3rd Wed
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(evenWithSkip, emptyList(), AppDate(2026, 6, 17))) // Jun 3rd Wed

        // 5. monthParityLast (even, last Fri, Aug overridden to 3rd Fri)
        val parityLast = converted.first { it.rule.name == "有害ごみ" }.rule
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(parityLast, emptyList(), AppDate(2026, 4, 24))) // Apr last Fri
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(parityLast, emptyList(), AppDate(2026, 5, 29))) // May (odd)
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(parityLast, emptyList(), AppDate(2026, 8, 21))) // Aug 3rd Fri override!
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(parityLast, emptyList(), AppDate(2026, 8, 28))) // Aug last Fri replaced!

        // 6. specificMonthsNth (Mar, Jun, Sep, Dec -> 3rd Tue)
        val specificMonths = converted.first { it.rule.name == "小型家電" }.rule
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(specificMonths, emptyList(), AppDate(2026, 3, 17))) // Mar 3rd Tue
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(specificMonths, emptyList(), AppDate(2026, 4, 21))) // Apr 3rd Tue
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(specificMonths, emptyList(), AppDate(2026, 5, 19))) // May 3rd Tue
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(specificMonths, emptyList(), AppDate(2026, 6, 16))) // Jun 3rd Tue
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(specificMonths, emptyList(), AppDate(2026, 9, 15))) // Sep 3rd Tue
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(specificMonths, emptyList(), AppDate(2026, 12, 15))) // Dec 3rd Tue

        // Human-readable descriptions include overrides & specific months
        assertTrue(ScheduleDateCalculator.describeRecurrence(oddWithOverride).contains("5月は第2"))
        assertTrue(ScheduleDateCalculator.describeRecurrence(evenWithSkip).contains("2月は休み"))
        assertTrue(ScheduleDateCalculator.describeRecurrence(specificMonths).contains("3・6・9・12月"))
    }

    @Test
    fun wakasaChoTwoRegionPack_distinguishesMikataAndKaminakaByTownSearch() {
        val payloadJson = """
            {
              "schemaVersion": 2,
              "municipalityId": "185019-wakasa",
              "displayName": "福井県若狭町",
              "prefecture": "福井県",
              "isFictional": false,
              "packVersion": 1,
              "source": {
                "name": "若狭町オープンデータ ごみ収集日CSV（三方地域・上中地域）",
                "url": "https://data.bodik.jp/example-wakasa",
                "license": "CC BY 4.0",
                "licenseUrl": "https://creativecommons.org/licenses/by/4.0/",
                "validFrom": "2026-04-01",
                "validTo": "2027-03-31",
                "lastVerifiedAt": "2026-12-16",
                "exceptionsIncluded": false,
                "exceptionNote": "三方地域・上中地域の2CSVを統合",
                "municipalityCode": "185019"
              },
              "categories": ["燃やすごみ", "燃やさないごみ"],
              "areas": [
                [
                  "wakasa-mikata-a",
                  "三方地域 A区",
                  ["三方", "気山", "鳥浜"],
                  [[0, 0, [1, 4], []], [1, 1, [3], [2]]],
                  []
                ],
                [
                  "wakasa-kaminaka-a",
                  "上中地域 A区",
                  ["市場", "井ノ口", "熊川"],
                  [[0, 0, [2, 5], []], [1, 1, [4], [2]]],
                  []
                ]
              ]
            }
        """.trimIndent()

        val hash = MunicipalityPackParser.canonicalSha256Hash(payloadJson)
        val catalog = makeCatalogItem("185019-wakasa", "185019", "福井県若狭町", "福井県", hash, areaCount = 2)
        val doc = MunicipalityPackDocument("185019-wakasa", 1, hash, payloadJson, "2026-12-16")
        val payload = (MunicipalityPackParser.parseAndValidatePack(doc, catalog) as PackValidationResult.Valid).payload

        val mikataHit = MunicipalityRuleConverter.searchAreas(payload.areas, "気山")
        assertEquals(listOf("wakasa-mikata-a"), mikataHit.map { it.areaId })

        val kaminakaHit = MunicipalityRuleConverter.searchAreas(payload.areas, "熊川")
        assertEquals(listOf("wakasa-kaminaka-a"), kaminakaHit.map { it.areaId })

        val mikataBurnable = MunicipalityRuleConverter.convertAreaToRules(payload, mikataHit.single())
            .first { it.rule.name == "燃やすごみ" }.rule
        val kaminakaBurnable = MunicipalityRuleConverter.convertAreaToRules(payload, kaminakaHit.single())
            .first { it.rule.name == "燃やすごみ" }.rule
        assertEquals("MON,THU", mikataBurnable.weekdaysCsv)
        assertEquals("TUE,FRI", kaminakaBurnable.weekdaysCsv)
    }

    @Test
    fun hamamatsuStylePack_calendarNoWithTownAliasesAndSuspendedExceptions() {
        val payloadJson = """
            {
              "schemaVersion": 2,
              "municipalityId": "221309-hamamatsu",
              "displayName": "静岡県浜松市",
              "prefecture": "静岡県",
              "isFictional": false,
              "packVersion": 1,
              "source": {
                "name": "浜松市オープンデータ ごみ収集カレンダーCSV",
                "url": "https://opendata.pref.shizuoka.jp/example-hamamatsu",
                "license": "CC BY 4.0",
                "licenseUrl": "https://creativecommons.org/licenses/by/4.0/",
                "validFrom": "2026-04-01",
                "validTo": "2027-03-31",
                "lastVerifiedAt": "2026-12-16",
                "exceptionsIncluded": true,
                "exceptionNote": "年末年始の休止日（suspended）を収録しています。",
                "credit": "浜松市",
                "csvUpdatedAt": "2026-03-25",
                "municipalityCode": "221309"
              },
              "categories": ["もえるごみ", "もえないごみ"],
              "areas": [
                [
                  "hamamatsu-cal-1",
                  "カレンダー1",
                  ["中央区板屋町", "中央区砂山町", "中区板屋町"],
                  [
                    [0, 0, [1, 4], [], "朝8:30まで"],
                    [1, 1, [3], [1, 3], "第1・3水曜"]
                  ],
                  [
                    ["2026-12-31", 0, 0, null, "年末休止"],
                    ["2027-01-04", 0, 0, null, "年始休止"]
                  ]
                ],
                [
                  "hamamatsu-cal-2",
                  "カレンダー2",
                  ["中央区佐鳴台", "中区佐鳴台"],
                  [
                    [0, 0, [2, 5], [], "朝8:30まで"]
                  ],
                  []
                ]
              ]
            }
        """.trimIndent()

        val hash = MunicipalityPackParser.canonicalSha256Hash(payloadJson)
        val catalog = makeCatalogItem(
            municipalityId = "221309-hamamatsu",
            municipalityCode = "221309",
            displayName = "静岡県浜松市",
            prefecture = "静岡県",
            packHash = hash,
            areaCount = 2,
            exceptionsIncluded = true,
        )
        val doc = MunicipalityPackDocument("221309-hamamatsu", 1, hash, payloadJson, "2026-12-16")
        val payload = (MunicipalityPackParser.parseAndValidatePack(doc, catalog) as PackValidationResult.Valid).payload

        // Town search resolves calendar No
        val hits = MunicipalityRuleConverter.searchAreas(payload.areas, "板屋町")
        assertEquals(listOf("カレンダー1"), hits.map { it.areaName })

        // Suspended exceptions skip Dec 31 (Thu) and Jan 4 (Mon) while normal Thu Dec 24 stays active
        val converted = MunicipalityRuleConverter.convertAreaToRules(payload, hits.single())
        val burnable = converted.first { it.rule.name == "もえるごみ" }
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(burnable.rule, burnable.exceptions, AppDate(2026, 12, 24)))
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(burnable.rule, burnable.exceptions, AppDate(2026, 12, 31)))
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(burnable.rule, burnable.exceptions, AppDate(2027, 1, 4)))
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(burnable.rule, burnable.exceptions, AppDate(2027, 1, 7)))
    }

    @Test
    fun generalizedMunicipalityCodeMapping_matchesQualifiedPacksAndNeverMarksDeferredMunicipalitiesAvailable() {
        val catalogItems = listOf(
            // Kasugai without explicit municipalityCode (backward-compatibility fallback)
            makeCatalogItem("23206-kasugai", "", "愛知県春日井市", "愛知県", areaCount = 17, exceptionsIncluded = true),
            // Qualified Fukui + Hamamatsu packs with explicit 6-digit municipalityCode
            makeCatalogItem("182010-fukui", "182010", "福井県福井市", "福井県"),
            makeCatalogItem("182028-tsuruga", "182028", "福井県敦賀市", "福井県"),
            makeCatalogItem("185019-wakasa", "185019", "福井県若狭町", "福井県"),
            makeCatalogItem("221309-hamamatsu", "221309", "静岡県浜松市", "静岡県", exceptionsIncluded = true),
            // Fictional demo must never match a real code even if municipalityCode were set
            makeCatalogItem("fictional-hoshizora", "182036", "星空市【架空】", "架空県", isFictional = true),
        )

        // Qualified municipalities resolve to PackAvailable
        val fukui = makeSourceCatalogMunicipality("182010", "18", "福井県", "福井市", schedulePackAvailableInCatalog = true)
        val fukuiAvail = MunicipalityPackMapping.resolveAvailability(fukui, catalogItems)
        assertTrue(fukuiAvail is MunicipalityPackAvailability.PackAvailable)
        assertEquals("182010-fukui", (fukuiAvail as MunicipalityPackAvailability.PackAvailable).packId)

        val hamamatsu = makeSourceCatalogMunicipality("221309", "22", "静岡県", "浜松市", schedulePackAvailableInCatalog = true)
        val hamamatsuAvail = MunicipalityPackMapping.resolveAvailability(hamamatsu, catalogItems)
        assertTrue(hamamatsuAvail is MunicipalityPackAvailability.PackAvailable)
        assertEquals("221309-hamamatsu", (hamamatsuAvail as MunicipalityPackAvailability.PackAvailable).packId)

        // Kasugai backward compatibility works even without municipalityCode on catalog doc
        val kasugai = makeSourceCatalogMunicipality("232068", "23", "愛知県", "春日井市", schedulePackAvailableInCatalog = false)
        val kasugaiAvail = MunicipalityPackMapping.resolveAvailability(kasugai, catalogItems)
        assertTrue(kasugaiAvail is MunicipalityPackAvailability.PackAvailable)
        assertEquals("23206-kasugai", (kasugaiAvail as MunicipalityPackAvailability.PackAvailable).packId)

        // 7 deferred Fukui municipalities NOT in municipalityCatalog MUST remain SourceCatalogOnly
        // even if a shard mistakenly flags schedulePackAvailableInCatalog = true!
        val deferredFukui = listOf(
            "182036" to "小浜市",
            "182061" to "勝山市",
            "182087" to "あわら市",
            "182095" to "越前市",
            "183229" to "永平寺町",
            "184420" to "美浜町",
            "184811" to "高浜町",
        )
        for ((code, name) in deferredFukui) {
            val item = makeSourceCatalogMunicipality(code, "18", "福井県", name, schedulePackAvailableInCatalog = true)
            val avail = MunicipalityPackMapping.resolveAvailability(item, catalogItems)
            assertEquals(
                "Deferred municipality $name ($code) must remain SourceCatalogOnly",
                MunicipalityPackAvailability.SourceCatalogOnly,
                avail,
            )
        }
    }

    @Test
    fun firestoreRestCatalogParser_readsMunicipalityCodeAndHandlesMissingField() = runBlocking {
        val restJson = """
            {
              "documents": [
                {
                  "name": "projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityCatalog/182010-fukui",
                  "fields": {
                    "municipalityId": {"stringValue": "182010-fukui"},
                    "municipalityCode": {"stringValue": "182010"},
                    "displayName": {"stringValue": "福井県福井市"},
                    "prefecture": {"stringValue": "福井県"},
                    "isFictional": {"booleanValue": false},
                    "sourceName": {"stringValue": "福井県オープンデータ"},
                    "sourceUrl": {"stringValue": "https://data.bodik.jp/"},
                    "licenseName": {"stringValue": "CC BY 4.0"},
                    "licenseUrl": {"stringValue": "https://creativecommons.org/licenses/by/4.0/"},
                    "validFrom": {"stringValue": "2026-04-01"},
                    "validTo": {"stringValue": "2027-03-31"},
                    "lastVerifiedAt": {"stringValue": "2026-12-16"},
                    "packVersion": {"integerValue": "1"},
                    "packHash": {"stringValue": "sha256:abc"},
                    "exceptionsIncluded": {"booleanValue": false},
                    "updateStatus": {"stringValue": "active"},
                    "areaCount": {"integerValue": "50"}
                  }
                }
              ]
            }
        """.trimIndent()
        val source = FirestoreRestMunicipalityPackSource { _ ->
            FirestoreRestMunicipalityPackSource.HttpGetResult(200, restJson)
        }
        val items = source.fetchCatalog().getOrThrow()
        assertEquals(1, items.size)
        assertEquals("182010", items.single().municipalityCode)
        assertEquals("182010-fukui", items.single().municipalityId)
    }

    @Test
    fun roomMigration4To5_hasExpectedVersions() {
        assertEquals(4, HomePaperDatabase.MIGRATION_4_5.startVersion)
        assertEquals(5, HomePaperDatabase.MIGRATION_4_5.endVersion)
    }
}
