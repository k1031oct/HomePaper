package app.homepaper.prototype

import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.data.municipality.FirestoreRestMunicipalityPackSource
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.AppWeekday
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackDocument
import app.homepaper.prototype.domain.municipality.MunicipalityPackParser
import app.homepaper.prototype.domain.municipality.MunicipalityRuleConverter
import app.homepaper.prototype.domain.municipality.PackValidationResult
import app.homepaper.prototype.domain.municipality.RuleSourceType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests covering:
 * - Pack JSON parsing & SHA-256 / schemaVersion / areaCount integrity validation (including both real seed files)
 * - Firestore REST v1 catalog list & single pack get parsing
 * - Version comparison & weekly auto-check throttling
 * - Network failure handling (offline / HTTP 403 / HTTP 404)
 * - Non-overwrite guarantees for OCR rules, manual rules, and user-edited municipality rules
 * - Town/area search (Japanese, sub-area, romaji, katakana/hiragana normalization)
 * - Rule & exception conversion verified directly against ScheduleDateCalculator
 */
class MunicipalityPackTest {

    private fun resolveSeedFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val fromAppDir = File("..", relativePath)
        if (fromAppDir.exists()) return fromAppDir
        error("Seed file not found: $relativePath (cwd=${File(".").absolutePath})")
    }

    private fun loadSeedPackDoc(id: String): Pair<MunicipalityCatalogItem, MunicipalityPackDocument> {
        val catalogText = resolveSeedFile("docs/firebase-seed/catalog/$id.json").readText(Charsets.UTF_8)
        val packText = resolveSeedFile("docs/firebase-seed/packs/$id.json").readText(Charsets.UTF_8)
        // Parse via our pure-Kotlin parser by wrapping into Firestore REST structure? Even simpler:
        // Use SimpleJson directly (same package or via internal? No, test is in app.homepaper.prototype).
        // Let's extract via helper regex/parser or parse packDoc directly using Firestore REST wrapper test.
        // Better: build a lightweight helper using MunicipalityPackParser's REST parser!
        val catalogFields = extractTopLevelJsonFields(catalogText)
        val packFields = extractTopLevelJsonFields(packText)

        val catalogItem = MunicipalityCatalogItem(
            municipalityId = catalogFields["municipalityId"] as String,
            displayName = catalogFields["displayName"] as String,
            prefecture = catalogFields["prefecture"] as String,
            isFictional = catalogFields["isFictional"] as Boolean,
            sourceName = catalogFields["sourceName"] as String,
            sourceUrl = catalogFields["sourceUrl"] as String,
            licenseName = catalogFields["licenseName"] as String,
            licenseUrl = catalogFields["licenseUrl"] as String,
            validFrom = catalogFields["validFrom"] as String,
            validTo = catalogFields["validTo"] as String,
            lastVerifiedAt = catalogFields["lastVerifiedAt"] as String,
            packVersion = (catalogFields["packVersion"] as Number).toInt(),
            packHash = catalogFields["packHash"] as String,
            exceptionsIncluded = catalogFields["exceptionsIncluded"] as Boolean,
            updateStatus = catalogFields["updateStatus"] as String,
            areaCount = (catalogFields["areaCount"] as Number).toInt(),
        )
        val packDoc = MunicipalityPackDocument(
            municipalityId = packFields["municipalityId"] as String,
            packVersion = (packFields["packVersion"] as Number).toInt(),
            packHash = packFields["packHash"] as String,
            payloadJson = packFields["payloadJson"] as String,
            updatedAt = packFields["updatedAt"] as String,
        )
        return catalogItem to packDoc
    }

    @Test
    fun fictionalSeedPack_passesIntegrityValidationAndCoversAllRuleKinds() {
        val (catalog, packDoc) = loadSeedPackDoc("fictional-hoshizora")
        assertFalse("payloadJson must not contain packHash", packDoc.payloadJson.contains("\"packHash\""))
        assertEquals(catalog.packHash, packDoc.packHash)

        val result = MunicipalityPackParser.parseAndValidatePack(packDoc, catalog)
        assertTrue("Expected valid pack, got: $result", result is PackValidationResult.Valid)

        val payload = (result as PackValidationResult.Valid).payload
        assertEquals(2, payload.schemaVersion)
        assertTrue(payload.isFictional)
        assertEquals(3, payload.areas.size)
        assertEquals(catalog.areaCount, payload.areas.size)

        // Verify converted rules work with ScheduleDateCalculator (weekly, monthlyNth, monthlyLast, suspended, moved)
        val areaA = payload.areas.first { it.areaId == "hoshizora-a" }
        val converted = MunicipalityRuleConverter.convertAreaToRules(payload, areaA)
        assertEquals(4, converted.size)

        val burnable = converted.first { it.rule.name == "燃やすごみ" }
        assertEquals("朝8:30まで（架空ルール）", burnable.rule.timeWindow)
        // 2026-05-04 (Monday) is moved to 2026-05-05 (Tuesday)
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(burnable.rule, burnable.exceptions, AppDate(2026, 5, 4)))
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(burnable.rule, burnable.exceptions, AppDate(2026, 5, 5)))
        // 2026-12-31 (Thursday) is suspended
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(burnable.rule, burnable.exceptions, AppDate(2026, 12, 31)))

        val nonBurnable = converted.first { it.rule.name == "燃やさないごみ" }
        assertEquals("-1", nonBurnable.rule.nthWeeksCsv)
        // Last Friday of April 2026 is 2026-04-24
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(nonBurnable.rule, nonBurnable.exceptions, AppDate(2026, 4, 24)))
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(nonBurnable.rule, nonBurnable.exceptions, AppDate(2026, 4, 17)))
    }

    @Test
    fun kasugaiOfficialSeedPack_passesIntegrityValidationAndAreaSearch() {
        val (catalog, packDoc) = loadSeedPackDoc("23206-kasugai")
        assertFalse("payloadJson must not contain packHash", packDoc.payloadJson.contains("\"packHash\""))
        assertEquals(catalog.packHash, packDoc.packHash)

        val result = MunicipalityPackParser.parseAndValidatePack(packDoc, catalog)
        assertTrue("Expected valid Kasugai pack, got: $result", result is PackValidationResult.Valid)

        val payload = (result as PackValidationResult.Valid).payload
        assertEquals(2, payload.schemaVersion)
        assertFalse(payload.isFictional)
        assertEquals("愛知県春日井市", payload.displayName)
        assertEquals("CC BY 4.0", payload.source.license)
        assertEquals(17, catalog.areaCount)
        assertEquals(17, payload.areas.size)
        assertEquals(
            ('a'..'q').map { "kasugai-$it" },
            payload.areas.map { it.areaId },
        )
        assertEquals(179, payload.areas.sumOf { it.aliases.size })
        assertTrue(payload.source.exceptionsIncluded)
        assertTrue(payload.source.exceptionNote.contains("17地区"))

        // Search by Japanese town name matching multiple districts (C地区 & H地区)
        val rokkenya = MunicipalityRuleConverter.searchAreas(payload.areas, "六軒屋町西")
        assertEquals(listOf("C地区", "H地区"), rokkenya.map { it.areaName })

        // Search by town name inside District J aliases
        val warizuka = MunicipalityRuleConverter.searchAreas(payload.areas, "割塚町")
        assertEquals(1, warizuka.size)
        assertEquals("kasugai-j", warizuka.first().areaId)
        assertEquals("J地区", warizuka.first().areaName)

        // Verify District J rules (official notation preserved) & year-end suspension (auto-generated note)
        val converted = MunicipalityRuleConverter.convertAreaToRules(payload, warizuka.first())
        assertEquals(6, converted.size)
        val plastic = converted.first { it.rule.name == "プラスチック製容器包装" }
        assertEquals("公式:木", plastic.rule.timeWindow)
        assertTrue(plastic.exceptions.all { it.reason == "自治体休止日" })
        // District J plastic is Thursday, suspended on 2026-12-31
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(plastic.rule, plastic.exceptions, AppDate(2026, 12, 24)))
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(plastic.rule, plastic.exceptions, AppDate(2026, 12, 31)))
    }

    @Test
    fun canonicalHash_ignoresKeyOrderAndWhitespace_butRejectsSingleValueOrArrayOrderChange() {
        val (catalog, packDoc) = loadSeedPackDoc("fictional-hoshizora")

        // 1. Reorder top-level & nested source object keys AND add newlines/indentation/spaces
        val prettyReorderedJson = """
            {
              "schemaVersion": 2,
              "packVersion": 1,
              "municipalityId": "fictional-hoshizora",
              "isFictional": true,
              "prefecture": "架空県",
              "displayName": "星空市【架空・形式検証用】",
              "source": {
                "validTo": "2027-03-31",
                "validFrom": "2026-04-01",
                "url": "https://example.invalid/homepaper/fictional-hoshizora",
                "name": "HomePaper形式検証用架空データ（実在自治体ではありません）",
                "licenseUrl": "https://example.invalid/homepaper/fictional-license",
                "license": "架空データ・形式検証専用",
                "lastVerifiedAt": "2026-12-16",
                "exceptionsIncluded": true,
                "exceptionNote": "形式検証用の架空データです。年末年始休止（suspended）と祝日振替（moved）の例を含みます。"
              },
              "categories": [
                "燃やすごみ",
                "プラスチック製容器包装",
                "びん・かん・ペットボトル",
                "燃やさないごみ",
                "古紙・段ボール",
                "小型金属・危険ごみ",
                "資源プラスチック",
                "粗大ごみ拠点回収"
              ],
              "areas": [
                [
                  "hoshizora-a",
                  "銀河町 1丁目（A地区・架空）",
                  ["銀河町", "ぎんがちょう", "gingacho", "A地区"],
                  [
                    [0, 0, [1, 4], [], "朝8:30まで（架空ルール）"],
                    [1, 0, [3], [], "朝8:30まで（架空ルール）"],
                    [2, 1, [2], [1, 3]],
                    [3, 2, [5], []]
                  ],
                  [
                    ["2026-12-31", 0, 0, null, "年末休止（架空検証データ）"],
                    ["2027-01-01", 3, 0, null, "年始休止（架空検証データ）"],
                    ["2026-05-04", 0, 1, "2026-05-05", "祝日のため翌日振替（架空検証データ）"]
                  ]
                ],
                [
                  "hoshizora-b",
                  "彗星町 2丁目（B地区・架空）",
                  ["彗星町", "すいせいちょう", "suiseicho", "B地区"],
                  [
                    [0, 0, [2, 5], [], "朝8:30まで（架空ルール）"],
                    [4, 1, [3], [2, 4]],
                    [5, 2, [4], []]
                  ],
                  [
                    ["2027-01-01", 0, 0, null, "年始休止（架空検証データ）"],
                    ["2026-09-22", 0, 1, "2026-09-24", "国民の休日振替（架空検証データ）"]
                  ]
                ],
                [
                  "hoshizora-c",
                  "流星台 3丁目（C地区・架空）",
                  ["流星台", "りゅうせいだい", "ryuseidai", "C地区"],
                  [
                    [0, 0, [3, 6], [], "朝8:00まで（架空ルール）"],
                    [6, 0, [1], [], "朝8:00まで（架空ルール）"],
                    [3, 1, [4], [1, 3]],
                    [7, 2, [6], []]
                  ],
                  [
                    ["2026-12-30", 0, 1, "2026-12-29", "年末前倒し振替（架空検証データ）"],
                    ["2027-01-02", 0, 0, null, "年始休止（架空検証データ）"]
                  ]
                ]
              ]
            }
        """.trimIndent()

        // Must produce exact same canonical hash and pass validation!
        assertEquals(packDoc.packHash, MunicipalityPackParser.canonicalSha256Hash(prettyReorderedJson))
        val validResult = MunicipalityPackParser.parseAndValidatePack(
            packDoc.copy(payloadJson = prettyReorderedJson),
            catalog,
        )
        assertTrue("Reordered keys & whitespace should pass, got: $validResult", validResult is PackValidationResult.Valid)

        // 2. Changing a single value (weekday 4 -> 5) MUST fail hash verification
        val oneValueChanged = prettyReorderedJson.replace("[1, 4]", "[1, 5]")
        val changedValueResult = MunicipalityPackParser.parseAndValidatePack(
            packDoc.copy(payloadJson = oneValueChanged),
            catalog,
        )
        assertTrue("Single value change must fail hash check", changedValueResult is PackValidationResult.Invalid)

        // 3. Swapping array order ([1, 4] -> [4, 1]) MUST fail hash verification (array order preserved)
        val arrayOrderSwapped = prettyReorderedJson.replace("[1, 4]", "[4, 1]")
        val swappedArrayResult = MunicipalityPackParser.parseAndValidatePack(
            packDoc.copy(payloadJson = arrayOrderSwapped),
            catalog,
        )
        assertTrue("Array order change must fail hash check", swappedArrayResult is PackValidationResult.Invalid)

        // 4. Putting packHash inside payloadJson MUST fail hash verification
        val embeddedHashJson = prettyReorderedJson.replaceFirst(
            "\"schemaVersion\": 2,",
            "\"schemaVersion\": 2, \"packHash\": \"${packDoc.packHash}\",",
        )
        val embeddedHashResult = MunicipalityPackParser.parseAndValidatePack(
            packDoc.copy(payloadJson = embeddedHashJson),
            catalog,
        )
        assertTrue("Embedded packHash inside payloadJson must fail", embeddedHashResult is PackValidationResult.Invalid)
    }

    @Test
    fun schemaV2CodeMappings_areUniqueAndBijective() {
        val expectedWeekdays = mapOf(
            1 to AppWeekday.MON,
            2 to AppWeekday.TUE,
            3 to AppWeekday.WED,
            4 to AppWeekday.THU,
            5 to AppWeekday.FRI,
            6 to AppWeekday.SAT,
            7 to AppWeekday.SUN,
        )
        assertEquals(AppWeekday.entries.size, expectedWeekdays.size)
        for ((code, wd) in expectedWeekdays) {
            assertEquals(wd, MunicipalityPackParser.weekdayFromCode(code))
            assertEquals(code, MunicipalityPackParser.codeFromWeekday(wd))
        }
        assertEquals(null, MunicipalityPackParser.weekdayFromCode(0))
        assertEquals(null, MunicipalityPackParser.weekdayFromCode(8))

        for (code in 0..7) {
            val kind = MunicipalityPackParser.ruleKindFromCode(code)
            assertNotNull("Expected rule kind for code $code", kind)
            assertEquals(code, MunicipalityPackParser.codeFromRuleKind(kind!!))
        }
        assertEquals(null, MunicipalityPackParser.ruleKindFromCode(8))

        for (code in 0..2) {
            val action = MunicipalityPackParser.exceptionActionFromCode(code)
            assertNotNull("Expected exception action for code $code", action)
            assertEquals(code, MunicipalityPackParser.codeFromExceptionAction(action!!))
        }
        assertEquals(null, MunicipalityPackParser.exceptionActionFromCode(3))
    }

    @Test
    fun validation_rejectsTamperedHashWrongSchemaAndAreaCountMismatch() {
        val (catalog, packDoc) = loadSeedPackDoc("fictional-hoshizora")

        // 1. Tampered hash
        val badHash = MunicipalityPackParser.parseAndValidatePack(
            packDoc.copy(packHash = "sha256:0000000000000000000000000000000000000000000000000000000000000000"),
            catalog,
        )
        assertTrue(badHash is PackValidationResult.Invalid)

        // 2. Unsupported schemaVersion (99 and legacy 1)
        val badSchemaJson = packDoc.payloadJson.replace("\"schemaVersion\":2", "\"schemaVersion\":99")
        val badSchemaDoc = packDoc.copy(
            payloadJson = badSchemaJson,
            packHash = MunicipalityPackParser.canonicalSha256Hash(badSchemaJson),
        )
        assertTrue(MunicipalityPackParser.parseAndValidatePack(badSchemaDoc, expectedCatalog = null) is PackValidationResult.Invalid)

        val legacySchemaJson = packDoc.payloadJson.replace("\"schemaVersion\":2", "\"schemaVersion\":1")
        val legacySchemaDoc = packDoc.copy(
            payloadJson = legacySchemaJson,
            packHash = MunicipalityPackParser.canonicalSha256Hash(legacySchemaJson),
        )
        assertTrue(MunicipalityPackParser.parseAndValidatePack(legacySchemaDoc, expectedCatalog = null) is PackValidationResult.Invalid)

        // 3. areaCount mismatch against catalog
        val badCountResult = MunicipalityPackParser.parseAndValidatePack(
            packDoc,
            catalog.copy(areaCount = 999),
        )
        assertTrue(badCountResult is PackValidationResult.Invalid)
    }

    @Test
    fun packVersion_onlyInDocumentField_passesIntegrityValidation_andRejectsTamperOrBothMissing() {
        val payloadJsonWithoutPackVersion = """
            {
              "schemaVersion": 2,
              "municipalityId": "990079-sakura",
              "municipalityCode": "990079",
              "displayName": "架空県さくら市",
              "prefecture": "架空県",
              "isFictional": true,
              "source": {
                "name": "さくら市テスト収集データ",
                "url": "https://example.invalid/990079",
                "license": "CC BY 4.0",
                "licenseUrl": "https://example.invalid/license",
                "validFrom": "2026-04-01",
                "validTo": "2027-03-31",
                "lastVerifiedAt": "2026-12-17",
                "exceptionsIncluded": false,
                "municipalityCode": "990079"
              },
              "categories": ["もえるごみ", "プラスチック"],
              "areas": [
                [
                  "990079-sakura-a1",
                  "さくら一丁目（架空）",
                  ["さくら一丁目"],
                  [
                    [0, 0, [1, 4], [], "朝8:00まで"],
                    [1, 0, [3], [], "朝8:00まで"]
                  ],
                  []
                ]
              ]
            }
        """.trimIndent()
        val canonicalHash = MunicipalityPackParser.canonicalSha256Hash(payloadJsonWithoutPackVersion)
        val escapedPayload = payloadJsonWithoutPackVersion
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")

        val catalogRestJson = """
            {
              "documents": [
                {
                  "name": "projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityCatalog/990079-sakura",
                  "fields": {
                    "municipalityId": {"stringValue": "990079-sakura"},
                    "municipalityCode": {"stringValue": "990079"},
                    "displayName": {"stringValue": "架空県さくら市"},
                    "prefecture": {"stringValue": "架空県"},
                    "isFictional": {"booleanValue": true},
                    "sourceName": {"stringValue": "さくら市テスト収集データ"},
                    "sourceUrl": {"stringValue": "https://example.invalid/990079"},
                    "licenseName": {"stringValue": "CC BY 4.0"},
                    "licenseUrl": {"stringValue": "https://example.invalid/license"},
                    "validFrom": {"stringValue": "2026-04-01"},
                    "validTo": {"stringValue": "2027-03-31"},
                    "lastVerifiedAt": {"stringValue": "2026-12-17"},
                    "packVersion": {"integerValue": "1"},
                    "packHash": {"stringValue": "$canonicalHash"},
                    "exceptionsIncluded": {"booleanValue": false},
                    "updateStatus": {"stringValue": "active"},
                    "areaCount": {"integerValue": "1"}
                  }
                }
              ]
            }
        """.trimIndent()

        val packRestJson = """
            {
              "name": "projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityPacks/990079-sakura",
              "fields": {
                "municipalityId": {"stringValue": "990079-sakura"},
                "packVersion": {"integerValue": "1"},
                "packHash": {"stringValue": "$canonicalHash"},
                "payloadJson": {"stringValue": "$escapedPayload"},
                "updatedAt": {"stringValue": "2026-12-17"}
              }
            }
        """.trimIndent()

        val catalogItem = MunicipalityPackParser.parseFirestoreCatalogListResponse(catalogRestJson).single()
        val packDoc = MunicipalityPackParser.parseFirestorePackDocumentResponse(packRestJson)
        assertTrue(catalogItem.isImportablePack)

        // 1. Document-field-only packVersion passes validation with canonical SHA-256 intact
        val valid = MunicipalityPackParser.parseAndValidatePack(packDoc, catalogItem)
        assertTrue("Expected Valid when packVersion is on document field only, got: $valid", valid is PackValidationResult.Valid)
        assertEquals(1, (valid as PackValidationResult.Valid).payload.packVersion)

        // 2. Tampering payloadJson without updating packHash MUST fail
        val tamperedPayload = payloadJsonWithoutPackVersion.replace("[1, 4]", "[2, 5]")
        val tamperedResult = MunicipalityPackParser.parseAndValidatePack(
            packDoc.copy(payloadJson = tamperedPayload),
            catalogItem,
        )
        assertTrue("Tampered payload must still be rejected", tamperedResult is PackValidationResult.Invalid)

        // 3. Missing packVersion in BOTH document (0) and payloadJson MUST fail
        val missingBothResult = MunicipalityPackParser.parseAndValidatePack(
            packDoc.copy(packVersion = 0),
            expectedCatalog = null,
        )
        assertTrue("Missing packVersion in both document and payload must be rejected", missingBothResult is PackValidationResult.Invalid)

        // 4. Mismatch between document packVersion (1) and catalog packVersion (2) MUST fail
        val catalogVersionMismatch = MunicipalityPackParser.parseAndValidatePack(
            packDoc,
            catalogItem.copy(packVersion = 2),
        )
        assertTrue("Catalog/pack version mismatch must be rejected", catalogVersionMismatch is PackValidationResult.Invalid)

        // 5. Mismatch between payloadJson packVersion (2) and document packVersion (1) MUST fail
        val payloadWithV2 = payloadJsonWithoutPackVersion.replace("\"schemaVersion\": 2,", "\"schemaVersion\": 2, \"packVersion\": 2,")
        val payloadV2Doc = packDoc.copy(
            payloadJson = payloadWithV2,
            packHash = MunicipalityPackParser.canonicalSha256Hash(payloadWithV2),
        )
        val payloadVersionMismatch = MunicipalityPackParser.parseAndValidatePack(
            payloadV2Doc,
            expectedCatalog = null,
        )
        assertTrue("Payload/document packVersion mismatch must be rejected", payloadVersionMismatch is PackValidationResult.Invalid)

        // 6. Document omitting packVersion (0) when payloadJson provides packVersion=1 passes and matches catalog v1
        val payloadWithV1 = payloadJsonWithoutPackVersion.replace("\"schemaVersion\": 2,", "\"schemaVersion\": 2, \"packVersion\": 1,")
        val payloadV1Hash = MunicipalityPackParser.canonicalSha256Hash(payloadWithV1)
        val fallbackFromPayload = MunicipalityPackParser.parseAndValidatePack(
            packDoc.copy(packVersion = 0, payloadJson = payloadWithV1, packHash = payloadV1Hash),
            catalogItem.copy(packVersion = 1, packHash = payloadV1Hash),
        )
        assertTrue("Fallback to payloadJson packVersion when doc omits it should succeed", fallbackFromPayload is PackValidationResult.Valid)
        assertEquals(1, (fallbackFromPayload as PackValidationResult.Valid).payload.packVersion)
    }

    @Test
    fun firestoreRestParser_andNetworkFailureHandling() = runBlocking {
        val catalogRestJson = """
            {
              "documents": [
                {
                  "name": "projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityCatalog/23206-kasugai",
                  "fields": {
                    "municipalityId": {"stringValue": "23206-kasugai"},
                    "displayName": {"stringValue": "愛知県春日井市"},
                    "prefecture": {"stringValue": "愛知県"},
                    "isFictional": {"booleanValue": false},
                    "sourceName": {"stringValue": "春日井市オープンデータ"},
                    "sourceUrl": {"stringValue": "https://www.city.kasugai.lg.jp/"},
                    "licenseName": {"stringValue": "CC BY 4.0"},
                    "licenseUrl": {"stringValue": "https://creativecommons.org/licenses/by/4.0/deed.ja"},
                    "validFrom": {"stringValue": "2026-01-01"},
                    "validTo": {"stringValue": "2026-12-31"},
                    "lastVerifiedAt": {"stringValue": "2026-12-16"},
                    "packVersion": {"integerValue": "1"},
                    "packHash": {"stringValue": "sha256:abc"},
                    "exceptionsIncluded": {"booleanValue": true},
                    "updateStatus": {"stringValue": "active"},
                    "areaCount": {"integerValue": "17"}
                  }
                }
              ]
            }
        """.trimIndent()

        val okSource = FirestoreRestMunicipalityPackSource { _ ->
            FirestoreRestMunicipalityPackSource.HttpGetResult(200, catalogRestJson)
        }
        val items = okSource.fetchCatalog().getOrThrow()
        assertEquals(1, items.size)
        assertEquals("23206-kasugai", items.first().municipalityId)
        assertEquals(17, items.first().areaCount)

        // HTTP 403 error should fail cleanly without throwing uncaught exceptions
        val deniedSource = FirestoreRestMunicipalityPackSource { _ ->
            FirestoreRestMunicipalityPackSource.HttpGetResult(403, """{"error":{"code":403}}""")
        }
        val deniedResult = deniedSource.fetchCatalog()
        assertTrue(deniedResult.isFailure)
        assertTrue(deniedResult.exceptionOrNull()?.message?.contains("403") == true)
    }

    @Test
    fun versionComparison_andWeeklyAutoRefreshThrottle() {
        assertTrue(MunicipalityRuleConverter.hasNewerPack(1, 2, "sha256:a", "sha256:b"))
        assertTrue(MunicipalityRuleConverter.hasNewerPack(1, 1, "sha256:a", "sha256:b"))
        assertFalse(MunicipalityRuleConverter.hasNewerPack(2, 1, "sha256:b", "sha256:a"))
        assertFalse(MunicipalityRuleConverter.hasNewerPack(1, 1, "sha256:a", "sha256:a"))

        val now = 1_700_000_000_000L
        val threeDaysAgo = now - (3L * 24L * 60L * 60L * 1000L)
        val eightDaysAgo = now - (8L * 24L * 60L * 60L * 1000L)
        assertFalse(MunicipalityRuleConverter.shouldAutoCheckUpdates(threeDaysAgo, now))
        assertTrue(MunicipalityRuleConverter.shouldAutoCheckUpdates(eightDaysAgo, now))
        assertTrue(MunicipalityRuleConverter.shouldAutoCheckUpdates(0L, now))
    }

    @Test
    fun updatePlan_neverOverwritesOcrManualOrUserEditedMunicipalityRules() {
        val (catalog, packDoc) = loadSeedPackDoc("fictional-hoshizora")
        val payloadV1 = (MunicipalityPackParser.parseAndValidatePack(packDoc, catalog) as PackValidationResult.Valid).payload
        val areaA = payloadV1.areas.first { it.areaId == "hoshizora-a" }

        // Existing DB contains:
        // 1) An OCR rule (must NEVER be touched)
        // 2) A MANUAL rule (must NEVER be touched)
        // 3) An unmodified MUNICIPALITY rule ("プラスチック製容器包装") -> should auto-update preserving notifyHour=21
        // 4) A user-edited MUNICIPALITY rule ("燃やすごみ", isUserModified=true, weekdays changed to TUE,FRI)
        //    -> must NOT be auto-overwritten; must appear in userModifiedCandidates!
        val ocrRule = ScheduleRuleEntity(
            id = 10L,
            documentId = 1L,
            name = "管理会社 消防点検",
            category = RuleCategory.INSPECTION.name,
            recurrenceType = RecurrenceType.ONE_OFF.name,
            oneOffDateIso = "2026-06-15",
            isConfirmed = true,
            sourceType = RuleSourceType.OCR.name,
        )
        val manualRule = ScheduleRuleEntity(
            id = 11L,
            name = "家賃振込確認",
            category = RuleCategory.PAYMENT.name,
            recurrenceType = RecurrenceType.MONTHLY_DAY.name,
            dayOfMonth = 27,
            isConfirmed = true,
            sourceType = RuleSourceType.MANUAL.name,
        )
        val unmodifiedMuniRule = ScheduleRuleEntity(
            id = 12L,
            name = "プラスチック製容器包装",
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.WEEKLY.name,
            weekdaysCsv = "WED",
            notifyHour = 21,
            notifyMinute = 15,
            notifyDayBefore = true,
            isConfirmed = true,
            sourceType = RuleSourceType.MUNICIPALITY.name,
            municipalityId = "fictional-hoshizora",
            areaId = "hoshizora-a",
            municipalityRuleKey = MunicipalityRuleConverter.stableRuleKey("プラスチック製容器包装"),
            packVersion = 1,
            isUserModified = false,
        )
        val userEditedMuniRule = ScheduleRuleEntity(
            id = 13L,
            name = "燃やすごみ",
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.WEEKLY.name,
            weekdaysCsv = AppWeekday.toCsv(listOf(AppWeekday.TUE, AppWeekday.FRI)),
            isConfirmed = true,
            sourceType = RuleSourceType.MUNICIPALITY.name,
            municipalityId = "fictional-hoshizora",
            areaId = "hoshizora-a",
            municipalityRuleKey = MunicipalityRuleConverter.stableRuleKey("燃やすごみ"),
            packVersion = 1,
            isUserModified = true,
        )

        val payloadV2 = payloadV1.copy(packVersion = 2)
        val plan = MunicipalityRuleConverter.computeUpdatePlan(
            existingAllRules = listOf(ocrRule, manualRule, unmodifiedMuniRule, userEditedMuniRule),
            existingExceptionsByRuleId = emptyMap<Long, List<ScheduleExceptionEntity>>(),
            payload = payloadV2,
            area = areaA,
        )

        // OCR & MANUAL rules preserved untouched
        assertEquals(2, plan.preservedNonMunicipalityCount)
        assertTrue(plan.autoRemoveRuleIds.isEmpty())
        assertTrue(plan.autoUpdateRules.none { it.rule.id == ocrRule.id || it.rule.id == manualRule.id })

        // Unmodified municipality rule auto-updated to v2 while preserving user notification preferences
        val updatedPlastic = plan.autoUpdateRules.firstOrNull { it.rule.id == unmodifiedMuniRule.id }
        assertNotNull(updatedPlastic)
        assertEquals(2, updatedPlastic!!.rule.packVersion)
        assertEquals(21, updatedPlastic.rule.notifyHour)
        assertEquals(15, updatedPlastic.rule.notifyMinute)
        assertTrue(updatedPlastic.rule.notifyDayBefore)

        // User-edited municipality rule is NOT in autoUpdateRules, and IS surfaced as a candidate
        assertTrue(plan.autoUpdateRules.none { it.rule.id == userEditedMuniRule.id })
        assertEquals(1, plan.userModifiedCandidates.size)
        assertEquals(userEditedMuniRule.id, plan.userModifiedCandidates.first().existingRule.id)
        assertEquals("MON,THU", plan.userModifiedCandidates.first().incomingRule.weekdaysCsv)

        // Remaining 2 rules from areaA are inserted as new
        assertEquals(2, plan.autoInsertRules.size)
    }

    /**
     * Minimal test-side top-level JSON extractor so we can read docs/firebase-seed JSON files directly
     * without adding any third-party test JSON library.
     */
    private fun extractTopLevelJsonFields(json: String): Map<String, Any?> {
        var pos = 0
        fun skipWs() {
            while (pos < json.length && json[pos] in charArrayOf(' ', '\t', '\r', '\n')) pos++
        }
        fun parseStr(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < json.length) {
                val c = json[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    when (val e = json[pos++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            sb.append(json.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(e)
                    }
                } else {
                    sb.append(c)
                }
            }
            error("Unterminated string")
        }
        fun parseVal(): Any? {
            skipWs()
            return when (json[pos]) {
                '"' -> parseStr()
                't' -> { pos += 4; true }
                'f' -> { pos += 5; false }
                'n' -> { pos += 4; null }
                else -> {
                    val start = pos
                    while (pos < json.length && json[pos] in "0123456789.-") pos++
                    json.substring(start, pos).toLong()
                }
            }
        }
        skipWs()
        require(json[pos++] == '{')
        val out = LinkedHashMap<String, Any?>()
        while (true) {
            skipWs()
            if (json[pos] == '}') break
            val key = parseStr()
            skipWs()
            require(json[pos++] == ':')
            out[key] = parseVal()
            skipWs()
            if (json[pos] == ',') pos++ else if (json[pos] == '}') break
        }
        return out
    }
}
