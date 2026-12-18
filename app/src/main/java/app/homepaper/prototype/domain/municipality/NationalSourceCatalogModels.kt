package app.homepaper.prototype.domain.municipality

/**
 * Inventory verification status in the national official source catalog (1,741 municipalities).
 */
enum class SourceInventoryStatus(
    val wireName: String,
    val labelJa: String,
) {
    VERIFIED("verified", "確認済み出典"),
    CANDIDATE("candidate", "候補"),
    NEEDS_REVIEW("needs_review", "要確認"),
    NOT_FOUND("not_found", "未発見"),
    ;

    companion object {
        fun fromWireName(raw: String): SourceInventoryStatus {
            val clean = raw.trim().lowercase()
            return entries.firstOrNull { it.wireName == clean } ?: NEEDS_REVIEW
        }
    }
}

/**
 * Raw Firestore document representation from `municipalitySourceCatalogPrefectures/{docId}`
 * where docId is `"manifest"` or `"01"`..`"47"`.
 */
data class SourceCatalogShardDocument(
    val docId: String,
    val prefectureCode: String,
    val prefecture: String,
    val municipalityCount: Int,
    val schemaVersion: Int,
    val generatedAt: String,
    val sha256: String,
    val payloadJson: String,
)

data class PrefectureShardSummary(
    val prefectureCode: String,
    val prefecture: String,
    val municipalityCount: Int,
    val sha256: String,
    val bytes: Int,
)

data class SourceCatalogManifest(
    val schemaVersion: Int,
    val generatedAt: String,
    val municipalityCount: Int,
    val sourceRows: Int,
    val statusCounts: Map<SourceInventoryStatus, Int>,
    val sourceTypeCounts: Map<String, Int>,
    val importantNote: String,
    val prefectures: List<PrefectureShardSummary>,
) {
    fun countFor(status: SourceInventoryStatus): Int = statusCounts[status] ?: 0
}

data class SourceCatalogSourceEntry(
    val title: String,
    val publisher: String,
    val sourceType: String,
    val sourceUrl: String,
    val landingUrl: String,
    val licenseName: String,
    val licenseUrl: String,
    val reuseStatus: String,
    val effectivePeriod: String,
    val checkedAt: String,
    val adapterGroup: String,
    val status: String,
    val notes: String,
    val dataUnit: String,
    val granularity: String,
    val scheduleContent: String,
    val exceptionsIncluded: String,
) {
    val primaryUrl: String
        get() = sourceUrl.ifBlank { landingUrl }
}

data class SourceCatalogMunicipality(
    val id: String,
    val municipalityCode: String,
    val municipality: String,
    val municipalityType: String,
    val prefectureCode: String,
    val prefecture: String,
    val inventoryStatus: SourceInventoryStatus,
    val availability: String,
    val schedulePackAvailableInCatalog: Boolean,
    val sourceType: String,
    val adapterGroup: String,
    val reuseStatus: String,
    val sourceUrl: String,
    val landingUrl: String,
    val licenseName: String,
    val licenseUrl: String,
    val effectivePeriod: String,
    val checkedAt: String,
    val sources: List<SourceCatalogSourceEntry>,
) {
    val primaryOfficialUrl: String
        get() = sourceUrl.ifBlank {
            landingUrl.ifBlank {
                sources.firstNotNullOfOrNull { it.primaryUrl.takeIf(String::isNotBlank) }.orEmpty()
            }
        }

    val displayLicenseName: String
        get() = licenseName.ifBlank {
            sources.firstNotNullOfOrNull { it.licenseName.takeIf(String::isNotBlank) }
                ?: MISSING_FIELD_LABEL
        }

    val displayLicenseUrl: String
        get() = licenseUrl.ifBlank {
            sources.firstNotNullOfOrNull { it.licenseUrl.takeIf(String::isNotBlank) }.orEmpty()
        }

    val displayEffectivePeriod: String
        get() = effectivePeriod.ifBlank {
            sources.firstNotNullOfOrNull { it.effectivePeriod.takeIf(String::isNotBlank) }
                ?: MISSING_FIELD_LABEL
        }

    val displayCheckedAt: String
        get() = checkedAt.ifBlank {
            sources.firstNotNullOfOrNull { it.checkedAt.takeIf(String::isNotBlank) }
                ?: MISSING_FIELD_LABEL
        }

    val displayAdapterGroup: String
        get() = adapterGroup.ifBlank {
            sources.firstNotNullOfOrNull { it.adapterGroup.takeIf(String::isNotBlank) }
                ?: MISSING_FIELD_LABEL
        }

    val displayReuseStatusJa: String
        get() = when (reuseStatus.trim().lowercase()) {
            "clear" -> "利用条件明記 (clear)"
            "unclear" -> "要確認 (unclear)"
            "restricted" -> "制限あり (restricted)"
            "" -> MISSING_FIELD_LABEL
            else -> reuseStatus
        }

    val displaySourceTypeJa: String
        get() = formatSourceTypeLabel(sourceType)

    companion object {
        const val MISSING_FIELD_LABEL = "記載なし/未確認"

        fun formatSourceTypeLabel(raw: String): String = when (raw.trim().lowercase()) {
            "pdf" -> "PDF"
            "csv" -> "CSV"
            "xlsx" -> "Excel (XLSX)"
            "html_table" -> "HTML表"
            "html_search" -> "HTML検索"
            "app_only" -> "専用アプリのみ"
            "image" -> "画像"
            "other" -> "その他 (other)"
            "unknown", "" -> "未確認 (unknown)"
            else -> raw
        }
    }
}

data class SourceCatalogShardPayload(
    val schemaVersion: Int,
    val generatedAt: String,
    val prefectureCode: String,
    val prefecture: String,
    val municipalities: List<SourceCatalogMunicipality>,
)

sealed interface SourceCatalogValidationResult<out T> {
    data class Valid<T>(
        val data: T,
        val computedSha256Hex: String,
    ) : SourceCatalogValidationResult<T>

    data class Invalid(
        val reason: String,
    ) : SourceCatalogValidationResult<Nothing>
}

sealed interface MunicipalityPackAvailability {
    data class PackAvailable(
        val packId: String,
        val catalogItem: MunicipalityCatalogItem?,
    ) : MunicipalityPackAvailability

    data object SourceCatalogOnly : MunicipalityPackAvailability
}

/**
 * Deterministic mapping between national 6-digit municipality codes (e.g. "232068")
 * and real schedule pack IDs in `municipalityCatalog` / `municipalityPacks` (e.g. "23206-kasugai").
 *
 * Fictional demo packs (e.g. "fictional-hoshizora") are NEVER mapped into real municipalities.
 */
object MunicipalityPackMapping {

    /**
     * Explicit fallback mapping for legacy catalog documents that predate the `municipalityCode` field.
     */
    val EXPLICIT_CODE_TO_PACK_ID: Map<String, String> = mapOf(
        "232068" to "23206-kasugai",
    )

    fun resolvePackId(
        municipalityCode: String,
        catalogItems: List<MunicipalityCatalogItem> = emptyList(),
    ): String? {
        val code = municipalityCode.trim()
        if (code.isEmpty()) return null

        val importableRealItems = catalogItems.filter { !it.isFictional && it.isImportablePack }

        // 1. Primary generalized lookup: exact 6-digit municipalityCode match in importable real catalog
        val matchedReal = importableRealItems.firstOrNull { item ->
            item.municipalityCode.trim() == code
        }
        if (matchedReal != null) {
            return matchedReal.municipalityId
        }

        // 2. Fallback prefix lookup when an importable real pack ID starts with "${code}-"
        val matchedPrefix = importableRealItems.firstOrNull { item ->
            item.municipalityId.startsWith("$code-")
        }
        if (matchedPrefix != null) {
            return matchedPrefix.municipalityId
        }

        // 3. Explicit legacy fallback mapping (e.g. Kasugai 232068 -> 23206-kasugai),
        //    ONLY when the mapped pack actually exists as an importable real item in catalogItems.
        val explicitId = EXPLICIT_CODE_TO_PACK_ID[code]
        if (explicitId != null && importableRealItems.any { it.municipalityId == explicitId }) {
            return explicitId
        }
        return null
    }

    /**
     * Resolves whether a municipality in the national source catalog has an actual converted,
     * active, importable schedule pack in `municipalityCatalog` ready for district selection &
     * notification registration.
     * Municipalities absent from `municipalityCatalog` (or marked inactive / zero-area / missing hash)
     * ALWAYS resolve to [MunicipalityPackAvailability.SourceCatalogOnly], even if the national
     * catalog shard has `schedulePackAvailable=true`.
     */
    fun resolveAvailability(
        municipality: SourceCatalogMunicipality,
        catalogItems: List<MunicipalityCatalogItem>,
    ): MunicipalityPackAvailability {
        val packId = resolvePackId(municipality.municipalityCode, catalogItems)
            ?: return MunicipalityPackAvailability.SourceCatalogOnly
        val realItem = catalogItems.firstOrNull {
            it.municipalityId == packId && !it.isFictional && it.isImportablePack
        } ?: return MunicipalityPackAvailability.SourceCatalogOnly
        return MunicipalityPackAvailability.PackAvailable(
            packId = packId,
            catalogItem = realItem,
        )
    }
}
