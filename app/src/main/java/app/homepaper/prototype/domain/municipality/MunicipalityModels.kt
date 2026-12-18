package app.homepaper.prototype.domain.municipality

import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppWeekday

enum class RuleSourceType(val labelJa: String) {
    OCR("OCR取り込み"),
    MANUAL("手入力"),
    MUNICIPALITY("自治体データ"),
    DUMMY("ダミーデータ"),
    ;

    companion object {
        fun fromNameOrDefault(name: String?): RuleSourceType =
            entries.firstOrNull { it.name == name } ?: MANUAL
    }
}

data class MunicipalityCatalogItem(
    val municipalityId: String,
    val displayName: String,
    val prefecture: String,
    val isFictional: Boolean,
    val sourceName: String,
    val sourceUrl: String,
    val licenseName: String,
    val licenseUrl: String,
    val validFrom: String,
    val validTo: String,
    val lastVerifiedAt: String,
    val packVersion: Int,
    val packHash: String,
    val exceptionsIncluded: Boolean,
    val updateStatus: String,
    val areaCount: Int,
    val municipalityCode: String = "",
) {
    /**
     * True only when this catalog entry represents an active, integrity-verifiable schedule pack
     * with at least one selectable area that can actually be imported end-to-end.
     */
    val isImportablePack: Boolean
        get() {
            val trimmedHash = packHash.trim()
            return municipalityId.isNotBlank() &&
                displayName.isNotBlank() &&
                packVersion >= 1 &&
                trimmedHash.startsWith("sha256:", ignoreCase = true) &&
                trimmedHash.length > "sha256:".length &&
                areaCount > 0 &&
                updateStatus.trim().equals("active", ignoreCase = true)
        }
}

data class MunicipalityPackDocument(
    val municipalityId: String,
    val packVersion: Int,
    val packHash: String,
    val payloadJson: String,
    val updatedAt: String,
)

data class MunicipalitySourceInfo(
    val name: String,
    val url: String,
    val license: String,
    val licenseUrl: String,
    val validFrom: String,
    val validTo: String,
    val lastVerifiedAt: String,
    val exceptionsIncluded: Boolean,
    val exceptionNote: String,
    val credit: String = "",
    val csvUpdatedAt: String = "",
    val sourceCsvSha256: List<String> = emptyList(),
    val municipalityCode: String = "",
)

enum class MonthParity(val wireName: String, val labelJa: String) {
    ALL("", "毎月"),
    ODD("ODD", "奇数月"),
    EVEN("EVEN", "偶数月"),
    ;

    companion object {
        fun fromWireName(raw: String?): MonthParity = when (raw?.trim()?.uppercase()) {
            "ODD", "1" -> ODD
            "EVEN", "2" -> EVEN
            else -> ALL
        }
    }
}

enum class MunicipalityRuleKind(val wireName: String) {
    WEEKLY("weekly"),
    MONTHLY_NTH("monthlyNth"),
    MONTHLY_LAST("monthlyLast"),
    MONTH_PARITY_NTH_WEEKDAY("monthParityNth"),
    UNKNOWN_INQUIRY_REQUIRED("unknownInquiryRequired"),
    SEASONAL_EXCEPTION_ORIGINAL_TEXT("seasonalExceptionOriginalText"),
    SPECIFIC_MONTHS_NTH("specificMonthsNth"),
    MONTH_PARITY_LAST("monthParityLast"),
    ;

    val isRegistrableConfirmedRule: Boolean
        get() = when (this) {
            WEEKLY,
            MONTHLY_NTH,
            MONTHLY_LAST,
            MONTH_PARITY_NTH_WEEKDAY,
            SPECIFIC_MONTHS_NTH,
            MONTH_PARITY_LAST -> true
            UNKNOWN_INQUIRY_REQUIRED,
            SEASONAL_EXCEPTION_ORIGINAL_TEXT -> false
        }

    companion object {
        fun fromWireName(raw: String): MunicipalityRuleKind? = when (raw.trim()) {
            "weekly" -> WEEKLY
            "monthlyNth", "nth_weekday" -> MONTHLY_NTH
            "monthlyLast" -> MONTHLY_LAST
            "monthParityNth", "month_parity_nth_weekday" -> MONTH_PARITY_NTH_WEEKDAY
            "unknownInquiryRequired", "unknown_inquiry_required" -> UNKNOWN_INQUIRY_REQUIRED
            "seasonalExceptionOriginalText", "seasonal_exception_original_text" -> SEASONAL_EXCEPTION_ORIGINAL_TEXT
            "specificMonthsNth", "specific_months_nth" -> SPECIFIC_MONTHS_NTH
            "monthParityLast", "month_parity_last" -> MONTH_PARITY_LAST
            else -> null
        }
    }
}

data class MunicipalityRuleSpec(
    val category: String,
    val kind: MunicipalityRuleKind,
    val weekdays: List<AppWeekday>,
    val nth: List<Int>,
    val note: String,
    val monthParity: MonthParity = MonthParity.ALL,
    val originalText: String = "",
    val specificMonths: List<Int> = emptyList(),
    /** Map of month (1..12) -> replacement ordinal (0 = skip month, 1..5 = nth, -1 = last) */
    val monthOverrides: Map<Int, Int> = emptyMap(),
) {
    val isRegistrableConfirmedRule: Boolean
        get() = kind.isRegistrableConfirmedRule
}

enum class MunicipalityExceptionAction(val wireName: String) {
    SUSPENDED("suspended"),
    MOVED("moved"),
    SEASONAL_ORIGINAL_TEXT("seasonal_exception_original_text"),
    ;

    val isRegistrableConfirmedException: Boolean
        get() = this == SUSPENDED || this == MOVED

    companion object {
        fun fromWireName(raw: String): MunicipalityExceptionAction? =
            entries.firstOrNull { it.wireName == raw }
    }
}

data class MunicipalityExceptionSpec(
    val date: String,
    val category: String,
    val action: MunicipalityExceptionAction,
    val movedToDate: String?,
    val note: String,
    val originalText: String = "",
) {
    val isRegistrableConfirmedException: Boolean
        get() = action.isRegistrableConfirmedException
}

/**
 * Informational/unconverted area notice retained verbatim from a municipality pack
 * (such as `unknown_inquiry_required` or `seasonal_exception_original_text`).
 * NEVER converted into confirmed [ScheduleRuleEntity] or [ScheduleExceptionEntity] rows.
 */
data class NonRegistrableAreaNotice(
    val category: String,
    val kind: MunicipalityRuleKind,
    val originalText: String,
)

data class MunicipalityArea(
    val areaId: String,
    val areaName: String,
    val aliases: List<String>,
    val rules: List<MunicipalityRuleSpec>,
    val exceptions: List<MunicipalityExceptionSpec>,
)

data class MunicipalityPackPayload(
    val schemaVersion: Int,
    val municipalityId: String,
    val displayName: String,
    val prefecture: String,
    val isFictional: Boolean,
    val source: MunicipalitySourceInfo,
    val packVersion: Int,
    val areas: List<MunicipalityArea>,
)

sealed interface PackValidationResult {
    data class Valid(
        val payload: MunicipalityPackPayload,
        val computedHash: String,
    ) : PackValidationResult

    data class Invalid(
        val reason: String,
    ) : PackValidationResult
}

data class ConvertedMunicipalityRule(
    val rule: ScheduleRuleEntity,
    val exceptions: List<ScheduleExceptionEntity>,
)

/**
 * Represents a pack update conflict where the user manually edited a municipality-imported rule.
 * HomePaper NEVER silently overwrites user-edited rules; it surfaces them as opt-in candidates.
 */
data class RuleUpdateCandidate(
    val existingRule: ScheduleRuleEntity,
    val incomingRule: ScheduleRuleEntity,
    val incomingExceptions: List<ScheduleExceptionEntity>,
    val changeSummary: String,
)

data class MunicipalityUpdatePlan(
    val municipalityId: String,
    val areaId: String,
    val newPackVersion: Int,
    val autoInsertRules: List<ConvertedMunicipalityRule>,
    val autoUpdateRules: List<ConvertedMunicipalityRule>,
    val autoRemoveRuleIds: List<Long>,
    val userModifiedCandidates: List<RuleUpdateCandidate>,
    val preservedNonMunicipalityCount: Int,
) {
    val hasAnyAutoChanges: Boolean
        get() = autoInsertRules.isNotEmpty() || autoUpdateRules.isNotEmpty() || autoRemoveRuleIds.isNotEmpty()
}
