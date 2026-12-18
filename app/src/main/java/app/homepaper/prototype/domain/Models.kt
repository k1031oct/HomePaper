package app.homepaper.prototype.domain

/**
 * Pre-capture document category chosen by the user before scanning or selecting photos.
 */
enum class CaptureCategory(
    val labelJa: String,
    val descriptionJa: String,
    val defaultDocType: DocumentType,
) {
    GARBAGE(
        labelJa = "ごみ案内",
        descriptionJa = "分別表・収集曜日・振替/休止",
        defaultDocType = DocumentType.GARBAGE_GUIDE,
    ),
    CONTRACT(
        labelJa = "契約・入居案内",
        descriptionJa = "賃料・期間・更新・管理会社",
        defaultDocType = DocumentType.RENTAL_CONTRACT,
    ),
    DEADLINE(
        labelJa = "期限・点検・税保険",
        descriptionJa = "納期限・点検日・保証/更新期限",
        defaultDocType = DocumentType.TAX_INSURANCE,
    ),
    OTHER(
        labelJa = "その他",
        descriptionJa = "行政通知・一般書類（日付/連絡先）",
        defaultDocType = DocumentType.OTHER,
    );

    companion object {
        fun fromDocType(type: DocumentType): CaptureCategory = when (type) {
            DocumentType.GARBAGE_GUIDE -> GARBAGE
            DocumentType.RENTAL_CONTRACT, DocumentType.MOVE_IN_GUIDE -> CONTRACT
            DocumentType.TAX_INSURANCE, DocumentType.INSPECTION_WARRANTY -> DEADLINE
            DocumentType.GOVERNMENT_NOTICE, DocumentType.OTHER -> OTHER
        }
    }
}

enum class DocumentType(val labelJa: String) {
    RENTAL_CONTRACT("賃貸契約"),
    MOVE_IN_GUIDE("入居案内"),
    GARBAGE_GUIDE("ごみ分別表"),
    GOVERNMENT_NOTICE("行政書類"),
    TAX_INSURANCE("税・保険"),
    INSPECTION_WARRANTY("点検・保証書"),
    OTHER("その他");

    companion object {
        fun fromNameOrDefault(name: String?): DocumentType =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OTHER
    }
}

enum class FactConfidence(val labelJa: String) {
    HIGH("高"),
    MEDIUM("中"),
    LOW("低・要確認"),
    UNKNOWN("不明・要確認");

    companion object {
        fun fromNameOrDefault(name: String?): FactConfidence =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: UNKNOWN

        fun fromScore(score: Float?): FactConfidence = when {
            score == null -> MEDIUM
            score >= 0.85f -> HIGH
            score >= 0.65f -> MEDIUM
            else -> LOW
        }
    }
}

enum class RuleCategory(val labelJa: String) {
    GARBAGE("ごみ"),
    PAYMENT("支払い"),
    INSPECTION("点検"),
    RENEWAL("更新"),
    PROCEDURE("手続き"),
    OTHER("その他");

    companion object {
        fun fromNameOrDefault(name: String?): RuleCategory =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OTHER
    }
}

enum class RecurrenceType(val labelJa: String) {
    WEEKLY("毎週（複数曜日可）"),
    NTH_WEEKDAY("第n曜日・最終曜日"),
    MONTHLY_DAY("毎月指定日"),
    ANNUAL("毎年指定日"),
    ONE_OFF("単発（1回のみ）");

    companion object {
        fun fromNameOrDefault(name: String?): RecurrenceType =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: ONE_OFF
    }
}
