package app.homepaper.prototype.domain.municipality

import java.security.MessageDigest

/**
 * Pure-Kotlin parser & raw UTF-8 SHA-256 validator for the national official source catalog
 * (`municipalitySourceCatalogPrefectures/manifest` and prefecture shards `01`..`47`).
 * Zero Android framework dependencies for pure JVM testing.
 */
object NationalSourceCatalogParser {

    const val MANIFEST_DOC_ID = "manifest"
    const val SUPPORTED_CATALOG_SCHEMA_VERSION = 1

    private val VALID_PREFECTURE_CODE_REGEX = Regex("^(0[1-9]|[1-3][0-9]|4[0-7])$")
    private val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    fun isValidSourceCatalogDocId(docId: String): Boolean {
        val clean = docId.trim()
        return clean == MANIFEST_DOC_ID || VALID_PREFECTURE_CODE_REGEX.matches(clean)
    }

    /**
     * Computes lowercase 64-char hex SHA-256 directly over the UTF-8 bytes of [rawText].
     */
    fun rawSha256Hex(rawText: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(rawText.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                val i = b.toInt() and 0xFF
                append(HEX_CHARS[i ushr 4])
                append(HEX_CHARS[i and 0x0F])
            }
        }
    }

    /**
     * Normalizes either bare 64-char hex or `sha256:`-prefixed hex to lowercase 64-char hex.
     */
    fun normalizeSha256Hex(raw: String): String {
        val trimmed = raw.trim().lowercase()
        return if (trimmed.startsWith("sha256:")) trimmed.removePrefix("sha256:") else trimmed
    }

    /**
     * Parses a Firestore REST v1 `GET .../documents/municipalitySourceCatalogPrefectures/{docId}` JSON response.
     */
    fun parseFirestoreDocumentResponse(responseJson: String): SourceCatalogShardDocument {
        val root = SimpleJson.parseObject(responseJson)
        val fields = root.objectOrNull("fields")
            ?: throw IllegalArgumentException("全国出典カタログのFirestoreドキュメントにfieldsが存在しません。")
        val docIdFromName = root.stringOrBlank("name").substringAfterLast('/')
        val prefCode = fields.fsString("prefectureCode").ifBlank { docIdFromName }
        return SourceCatalogShardDocument(
            docId = docIdFromName.ifBlank { prefCode },
            prefectureCode = prefCode,
            prefecture = fields.fsString("prefecture"),
            municipalityCount = fields.fsInt("municipalityCount"),
            schemaVersion = fields.fsInt("schemaVersion"),
            generatedAt = fields.fsString("generatedAt"),
            sha256 = fields.fsString("sha256"),
            payloadJson = fields.fsString("payloadJson"),
        )
    }

    /**
     * Validates raw UTF-8 SHA-256 of `manifest` `payloadJson` against `doc.sha256` and parses
     * the 47-prefecture manifest summary.
     */
    fun parseAndValidateManifest(
        doc: SourceCatalogShardDocument,
    ): SourceCatalogValidationResult<SourceCatalogManifest> {
        if (doc.payloadJson.isBlank()) {
            return SourceCatalogValidationResult.Invalid("全国カタログのmanifestデータ（payloadJson）が空です。")
        }
        val expectedHex = normalizeSha256Hex(doc.sha256)
        if (!HEX_64_REGEX.matches(expectedHex)) {
            return SourceCatalogValidationResult.Invalid("manifestのSHA-256形式が不正です。")
        }
        val computedHex = rawSha256Hex(doc.payloadJson)
        if (computedHex != expectedHex) {
            return SourceCatalogValidationResult.Invalid(
                "全国カタログmanifestのSHA-256検証に失敗しました（データ破損または改ざんの可能性があります）。"
            )
        }

        val root = try {
            SimpleJson.parseObject(doc.payloadJson)
        } catch (e: Exception) {
            return SourceCatalogValidationResult.Invalid("manifestのJSON構文解析に失敗しました: ${e.message}")
        }

        val schemaVersion = root.intOrNull("schemaVersion") ?: doc.schemaVersion
        if (schemaVersion != SUPPORTED_CATALOG_SCHEMA_VERSION) {
            return SourceCatalogValidationResult.Invalid(
                "未対応の全国カタログschemaVersionです（取得: $schemaVersion / 対応: $SUPPORTED_CATALOG_SCHEMA_VERSION）。"
            )
        }

        val generatedAt = root.stringOrBlank("generatedAt").ifBlank { doc.generatedAt }
        val municipalityCount = root.intOrNull("municipalityCount") ?: doc.municipalityCount
        val sourceRows = root.intOrNull("sourceRows") ?: 0
        val importantNote = root.stringOrBlank("important")

        val statusCountsObj = root.objectOrNull("statusCounts")
        val statusCounts = LinkedHashMap<SourceInventoryStatus, Int>()
        for (status in SourceInventoryStatus.entries) {
            statusCounts[status] = statusCountsObj?.intOrNull(status.wireName) ?: 0
        }

        val sourceTypeCounts = LinkedHashMap<String, Int>()
        root.objectOrNull("sourceTypeCounts")?.sortedEntries()?.forEach { (k, v) ->
            val count = (v as? Number)?.toInt() ?: (v as? String)?.toIntOrNull() ?: 0
            sourceTypeCounts[k] = count
        }

        val prefecturesRaw = root.arrayOrNull("prefectures")
            ?: return SourceCatalogValidationResult.Invalid("manifest内にprefectures配列が見つかりません。")
        val prefectures = mutableListOf<PrefectureShardSummary>()
        for ((idx, item) in prefecturesRaw.withIndex()) {
            val obj = item as? JsonObj
                ?: return SourceCatalogValidationResult.Invalid("manifestのprefectures[$idx]がオブジェクトではありません。")
            val code = obj.stringOrBlank("prefectureCode").ifBlank { obj.stringOrBlank("id") }.trim()
            val name = obj.stringOrBlank("prefecture").trim()
            val count = obj.intOrNull("municipalityCount") ?: 0
            val sha = normalizeSha256Hex(obj.stringOrBlank("sha256"))
            val bytes = obj.intOrNull("bytes") ?: 0
            if (!VALID_PREFECTURE_CODE_REGEX.matches(code) || name.isBlank()) {
                return SourceCatalogValidationResult.Invalid("manifestの都道府県エントリが不正です（index=$idx）。")
            }
            prefectures.add(
                PrefectureShardSummary(
                    prefectureCode = code,
                    prefecture = name,
                    municipalityCount = count,
                    sha256 = sha,
                    bytes = bytes,
                )
            )
        }
        if (prefectures.isEmpty()) {
            return SourceCatalogValidationResult.Invalid("manifestの都道府県一覧が空です。")
        }

        return SourceCatalogValidationResult.Valid(
            data = SourceCatalogManifest(
                schemaVersion = schemaVersion,
                generatedAt = generatedAt,
                municipalityCount = municipalityCount,
                sourceRows = sourceRows,
                statusCounts = statusCounts,
                sourceTypeCounts = sourceTypeCounts,
                importantNote = importantNote,
                prefectures = prefectures.sortedBy { it.prefectureCode },
            ),
            computedSha256Hex = computedHex,
        )
    }

    /**
     * Validates raw UTF-8 SHA-256 of a prefecture shard's `payloadJson` against both `doc.sha256`
     * and (when provided) `expectedManifestSha256`, then parses all municipalities honestly without
     * fabricating missing license/period fields.
     */
    fun parseAndValidatePrefectureShard(
        doc: SourceCatalogShardDocument,
        expectedManifestSha256: String? = null,
    ): SourceCatalogValidationResult<SourceCatalogShardPayload> {
        if (doc.payloadJson.isBlank()) {
            return SourceCatalogValidationResult.Invalid("都道府県シャードのpayloadJsonが空です。")
        }
        val expectedDocHex = normalizeSha256Hex(doc.sha256)
        if (!HEX_64_REGEX.matches(expectedDocHex)) {
            return SourceCatalogValidationResult.Invalid("都道府県シャードのSHA-256形式が不正です。")
        }
        val computedHex = rawSha256Hex(doc.payloadJson)
        if (computedHex != expectedDocHex) {
            return SourceCatalogValidationResult.Invalid(
                "都道府県シャード（${doc.prefecture.ifBlank { doc.prefectureCode }}）のSHA-256検証に失敗しました。"
            )
        }
        if (!expectedManifestSha256.isNullOrBlank()) {
            val expectedManifestHex = normalizeSha256Hex(expectedManifestSha256)
            if (computedHex != expectedManifestHex) {
                return SourceCatalogValidationResult.Invalid(
                    "manifest記載のSHA-256と取得した都道府県シャードのSHA-256が一致しません。"
                )
            }
        }

        val root = try {
            SimpleJson.parseObject(doc.payloadJson)
        } catch (e: Exception) {
            return SourceCatalogValidationResult.Invalid("都道府県シャードのJSON構文解析に失敗しました: ${e.message}")
        }

        val schemaVersion = root.intOrNull("schemaVersion") ?: doc.schemaVersion
        if (schemaVersion != SUPPORTED_CATALOG_SCHEMA_VERSION) {
            return SourceCatalogValidationResult.Invalid(
                "未対応の都道府県シャードschemaVersionです（取得: $schemaVersion）。"
            )
        }

        val generatedAt = root.stringOrBlank("generatedAt").ifBlank { doc.generatedAt }
        val prefectureCode = root.stringOrBlank("prefectureCode").ifBlank { doc.prefectureCode }
        val prefecture = root.stringOrBlank("prefecture").ifBlank { doc.prefecture }

        val municipalitiesRaw = root.arrayOrNull("municipalities")
            ?: return SourceCatalogValidationResult.Invalid("都道府県シャード内にmunicipalities配列が見つかりません。")

        val parsed = mutableListOf<SourceCatalogMunicipality>()
        for ((idx, item) in municipalitiesRaw.withIndex()) {
            val obj = item as? JsonObj
                ?: return SourceCatalogValidationResult.Invalid("municipalities[$idx]がオブジェクトではありません。")
            val code = obj.stringOrBlank("municipalityCode").trim()
            val name = obj.stringOrBlank("municipality").trim()
            if (code.isBlank() || name.isBlank()) {
                return SourceCatalogValidationResult.Invalid("municipalities[$idx]の自治体コードまたは自治体名が空です。")
            }

            val sources = obj.arrayOrNull("sources").orEmpty().mapNotNull { sItem ->
                val sObj = sItem as? JsonObj ?: return@mapNotNull null
                SourceCatalogSourceEntry(
                    title = sObj.stringOrBlank("title").trim(),
                    publisher = sObj.stringOrBlank("publisher").trim(),
                    sourceType = sObj.stringOrBlank("sourceType").trim(),
                    sourceUrl = sObj.stringOrBlank("sourceUrl").trim(),
                    landingUrl = sObj.stringOrBlank("landingUrl").trim(),
                    licenseName = sObj.stringOrBlank("licenseName").trim(),
                    licenseUrl = sObj.stringOrBlank("licenseUrl").trim(),
                    reuseStatus = sObj.stringOrBlank("reuseStatus").trim(),
                    effectivePeriod = sObj.stringOrBlank("effectivePeriod").trim(),
                    checkedAt = sObj.stringOrBlank("checkedAt").trim(),
                    adapterGroup = sObj.stringOrBlank("adapterGroup").trim(),
                    status = sObj.stringOrBlank("status").trim(),
                    notes = sObj.stringOrBlank("notes").trim(),
                    dataUnit = sObj.stringOrBlank("dataUnit").trim(),
                    granularity = sObj.stringOrBlank("granularity").trim(),
                    scheduleContent = sObj.stringOrBlank("scheduleContent").trim(),
                    exceptionsIncluded = sObj.stringOrBlank("exceptionsIncluded").trim(),
                )
            }

            parsed.add(
                SourceCatalogMunicipality(
                    id = obj.stringOrBlank("id").ifBlank { code }.trim(),
                    municipalityCode = code,
                    municipality = name,
                    municipalityType = obj.stringOrBlank("municipalityType").trim(),
                    prefectureCode = obj.stringOrBlank("prefectureCode").ifBlank { prefectureCode }.trim(),
                    prefecture = obj.stringOrBlank("prefecture").ifBlank { prefecture }.trim(),
                    inventoryStatus = SourceInventoryStatus.fromWireName(obj.stringOrBlank("inventoryStatus")),
                    availability = obj.stringOrBlank("availability").ifBlank { "source_catalog_only" }.trim(),
                    schedulePackAvailableInCatalog = obj.boolOrFalse("schedulePackAvailable"),
                    sourceType = obj.stringOrBlank("sourceType").ifBlank { "unknown" }.trim(),
                    adapterGroup = obj.stringOrBlank("adapterGroup").trim(),
                    reuseStatus = obj.stringOrBlank("reuseStatus").trim(),
                    sourceUrl = obj.stringOrBlank("sourceUrl").trim(),
                    landingUrl = obj.stringOrBlank("landingUrl").trim(),
                    licenseName = obj.stringOrBlank("licenseName").trim(),
                    licenseUrl = obj.stringOrBlank("licenseUrl").trim(),
                    effectivePeriod = obj.stringOrBlank("effectivePeriod").trim(),
                    checkedAt = obj.stringOrBlank("checkedAt").trim(),
                    sources = sources,
                )
            )
        }

        return SourceCatalogValidationResult.Valid(
            data = SourceCatalogShardPayload(
                schemaVersion = schemaVersion,
                generatedAt = generatedAt,
                prefectureCode = prefectureCode,
                prefecture = prefecture,
                municipalities = parsed.sortedBy { it.municipalityCode },
            ),
            computedSha256Hex = computedHex,
        )
    }

    /**
     * 100% on-device municipality filtering (search text is never transmitted).
     */
    fun searchMunicipalities(
        municipalities: List<SourceCatalogMunicipality>,
        query: String,
        statusFilter: SourceInventoryStatus? = null,
    ): List<SourceCatalogMunicipality> {
        val statusFiltered = if (statusFilter == null) {
            municipalities
        } else {
            municipalities.filter { it.inventoryStatus == statusFilter }
        }
        val normalizedQuery = MunicipalityRuleConverter.normalizeForSearch(query)
        if (normalizedQuery.isBlank()) return statusFiltered
        val terms = normalizedQuery.split(" ").filter { it.isNotEmpty() }
        return statusFiltered.filter { item ->
            val searchable = buildString {
                append(MunicipalityRuleConverter.normalizeForSearch(item.municipality))
                append(' ')
                append(MunicipalityRuleConverter.normalizeForSearch(item.prefecture))
                append(' ')
                append(item.municipalityCode.lowercase())
                append(' ')
                append(item.sourceType.lowercase())
                for (s in item.sources) {
                    if (s.title.isNotBlank()) {
                        append(' ')
                        append(MunicipalityRuleConverter.normalizeForSearch(s.title))
                    }
                }
            }
            terms.all { term -> searchable.contains(term) }
        }
    }
}
