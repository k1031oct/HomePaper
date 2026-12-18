package app.homepaper.prototype.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val docType: String = DocumentType.OTHER.name,
    /** Newline-separated app-internal file paths to original page images */
    val imagePathsJoined: String = "",
    val ocrFullText: String = "",
    /** Encoded OcrPageLayout lines & normalized boxes for highlight overlay & tap-to-assign */
    val ocrLayoutSerialized: String = "",
    /** Comma-separated detected district names when a garbage guide covers multiple districts */
    val detectedDistrictsCsv: String = "",
    val importedAtEpochMillis: Long = System.currentTimeMillis(),
    /** Must be explicitly confirmed by user before extracted rules become active notifications */
    val isConfirmed: Boolean = false,
    val isDummy: Boolean = false,
    /** Explains how local candidate extraction was performed on-device */
    val extractionSourceNote: String = "",
) {
    fun imagePaths(): List<String> =
        imagePathsJoined.split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    fun detectedDistricts(): List<String> =
        detectedDistrictsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

@Entity(
    tableName = "facts",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("documentId")],
)
data class FactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long? = null,
    val category: String = "その他",
    val itemName: String = "",
    val value: String = "",
    val note: String = "",
    val sourcePage: Int? = null,
    /** Encoded normalized OcrBox ("l,t,r,b") for highlighting on original image */
    val highlightBoxEncoded: String = "",
    val confidence: String = FactConfidence.UNKNOWN.name,
    val needsReview: Boolean = true,
    val isConfirmed: Boolean = false,
    val isDummy: Boolean = false,
)

@Entity(
    tableName = "contacts",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.SET_NULL,
        )
    ],
    indices = [Index("documentId")],
)
data class ContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long? = null,
    val name: String = "",
    val role: String = "",
    val phone: String = "",
    val email: String = "",
    val url: String = "",
    val address: String = "",
    val note: String = "",
    val sourcePage: Int? = null,
    val highlightBoxEncoded: String = "",
    val needsReview: Boolean = true,
    val isConfirmed: Boolean = false,
    val isDummy: Boolean = false,
)

@Entity(
    tableName = "schedule_rules",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.SET_NULL,
        )
    ],
    indices = [Index("documentId")],
)
data class ScheduleRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long? = null,
    val name: String = "",
    val category: String = RuleCategory.OTHER.name,
    val recurrenceType: String = RecurrenceType.ONE_OFF.name,
    /** For WEEKLY: comma-separated AppWeekday codes, e.g. "TUE,FRI" */
    val weekdaysCsv: String = "",
    /** For NTH_WEEKDAY: comma-separated ordinals 1..5 or -1 for last weekday, e.g. "2,4" or "-1" */
    val nthWeeksCsv: String = "",
    /** For NTH_WEEKDAY: single AppWeekday code, e.g. "WED" */
    val nthWeekday: String = "",
    /** For ANNUAL: 1..12 */
    val monthOfYear: Int? = null,
    /** For MONTHLY_DAY or ANNUAL: 1..31 or -1 for end of month */
    val dayOfMonth: Int? = null,
    /** For ONE_OFF: YYYY-MM-DD */
    val oneOffDateIso: String? = null,
    /** Human-readable time window, e.g. "朝8:30まで" */
    val timeWindow: String = "",
    val notifyHour: Int = 7,
    val notifyMinute: Int = 30,
    val notifyDayBefore: Boolean = false,
    val enabled: Boolean = true,
    val sourcePage: Int? = null,
    val highlightBoxEncoded: String = "",
    /** Detected district tag (e.g. "A地区") for multi-district garbage guides */
    val districtTag: String = "",
    /** Local parser rationale or review warning */
    val extractionReason: String = "",
    val needsReview: Boolean = true,
    /** Only confirmed rules participate in notifications, Home overview, and Widget */
    val isConfirmed: Boolean = false,
    val isDummy: Boolean = false,
    /** Provenance: OCR / MANUAL / MUNICIPALITY / DUMMY */
    @androidx.room.ColumnInfo(defaultValue = "'MANUAL'")
    val sourceType: String = "MANUAL",
    /** Municipality ID when sourceType == MUNICIPALITY */
    @androidx.room.ColumnInfo(defaultValue = "''")
    val municipalityId: String = "",
    /** Area ID within the municipality pack */
    @androidx.room.ColumnInfo(defaultValue = "''")
    val areaId: String = "",
    /** Stable key per category within (municipalityId, areaId) for safe updates */
    @androidx.room.ColumnInfo(defaultValue = "''")
    val municipalityRuleKey: String = "",
    /** Installed municipality packVersion */
    @androidx.room.ColumnInfo(defaultValue = "0")
    val packVersion: Int = 0,
    /** True once the user edits a municipality-imported rule; prevents silent overwrite on pack update */
    @androidx.room.ColumnInfo(defaultValue = "0")
    val isUserModified: Boolean = false,
    /** Optional month parity for NTH_WEEKDAY: "" (every month), "ODD" (奇数月), or "EVEN" (偶数月) */
    @androidx.room.ColumnInfo(defaultValue = "''")
    val monthParity: String = "",
    /** Optional specific months CSV for NTH_WEEKDAY (kind 6), e.g. "3,6,9,12" */
    @androidx.room.ColumnInfo(defaultValue = "''")
    val specificMonthsCsv: String = "",
    /** Optional per-month nth override CSV for NTH_WEEKDAY, e.g. "2:0,5:2" (0 = skip month) */
    @androidx.room.ColumnInfo(defaultValue = "''")
    val monthNthOverridesCsv: String = "",
)

@Entity(
    tableName = "schedule_exceptions",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleRuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("ruleId")],
)
data class ScheduleExceptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ruleId: Long,
    /** YYYY-MM-DD date to skip (休止日) */
    val skipDateIso: String,
    /** Optional YYYY-MM-DD substitute date (振替日) */
    val substituteDateIso: String? = null,
    val reason: String = "",
    val isDummy: Boolean = false,
)

@Entity(tableName = "feedback_memos")
data class FeedbackMemoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long? = null,
    val summary: String,
    val detail: String,
    val createdAtEpochMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "municipality_catalog_cache")
data class MunicipalityCatalogEntity(
    @PrimaryKey val municipalityId: String,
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
    val fetchedAtEpochMillis: Long,
    @androidx.room.ColumnInfo(defaultValue = "''")
    val municipalityCode: String = "",
)

@Entity(tableName = "municipality_packs_cache")
data class MunicipalityPackCacheEntity(
    @PrimaryKey val municipalityId: String,
    val packVersion: Int,
    val packHash: String,
    val payloadJson: String,
    val updatedAt: String,
    val fetchedAtEpochMillis: Long,
)

@Entity(tableName = "municipality_subscriptions")
data class MunicipalitySubscriptionEntity(
    @PrimaryKey val municipalityId: String,
    val displayName: String,
    val isFictional: Boolean,
    val areaId: String,
    val areaName: String,
    val installedPackVersion: Int,
    val installedPackHash: String,
    val lastCheckedEpochMillis: Long,
    val installedAtEpochMillis: Long,
)

@Entity(tableName = "source_catalog_shards_cache")
data class SourceCatalogShardCacheEntity(
    /** "manifest" or prefectureCode "01".."47" */
    @PrimaryKey val docId: String,
    val prefectureCode: String,
    val prefecture: String,
    val municipalityCount: Int,
    val schemaVersion: Int,
    val generatedAt: String,
    val sha256: String,
    val payloadJson: String,
    val fetchedAtEpochMillis: Long,
)


