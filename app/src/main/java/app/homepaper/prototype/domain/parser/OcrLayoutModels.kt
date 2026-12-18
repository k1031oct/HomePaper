package app.homepaper.prototype.domain.parser

import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import java.util.Locale

/**
 * Normalized bounding box (0f..1f relative to page width/height) so overlays
 * remain accurate across bitmap downsampling and screen densities.
 * Pure Kotlin (no android.graphics dependency) for fast JVM unit testing.
 */
data class OcrBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val isValid: Boolean get() = right > left && bottom > top

    fun unionWith(other: OcrBox?): OcrBox {
        if (other == null || !other.isValid) return this
        if (!this.isValid) return other
        return OcrBox(
            left = minOf(left, other.left),
            top = minOf(top, other.top),
            right = maxOf(right, other.right),
            bottom = maxOf(bottom, other.bottom),
        )
    }

    fun encode(): String = String.format(
        Locale.US,
        "%.4f,%.4f,%.4f,%.4f",
        left.coerceIn(0f, 1f),
        top.coerceIn(0f, 1f),
        right.coerceIn(0f, 1f),
        bottom.coerceIn(0f, 1f),
    )

    companion object {
        fun decode(encoded: String?): OcrBox? {
            if (encoded.isNullOrBlank()) return null
            val parts = encoded.split(",")
            if (parts.size != 4) return null
            val l = parts[0].toFloatOrNull() ?: return null
            val t = parts[1].toFloatOrNull() ?: return null
            val r = parts[2].toFloatOrNull() ?: return null
            val b = parts[3].toFloatOrNull() ?: return null
            val box = OcrBox(l, t, r, b)
            return if (box.isValid) box else null
        }

        fun unionAll(boxes: List<OcrBox?>): OcrBox? {
            val valid = boxes.filterNotNull().filter { it.isValid }
            if (valid.isEmpty()) return null
            return valid.reduce { acc, b -> acc.unionWith(b) }
        }
    }
}

data class OcrElementToken(
    val text: String,
    val box: OcrBox? = null,
    val confidence: Float? = null,
)

data class OcrLineToken(
    val pageNumber: Int = 1,
    val text: String,
    val box: OcrBox? = null,
    val confidence: Float? = null,
    val elements: List<OcrElementToken> = emptyList(),
)

data class OcrBlockToken(
    val pageNumber: Int = 1,
    val text: String,
    val box: OcrBox? = null,
    val lines: List<OcrLineToken> = emptyList(),
)

data class OcrPageLayout(
    val pageNumber: Int,
    val imageWidth: Int = 1000,
    val imageHeight: Int = 1400,
    val fullText: String = "",
    val blocks: List<OcrBlockToken> = emptyList(),
) {
    val allLines: List<OcrLineToken>
        get() = blocks.flatMap { it.lines }
}

data class CandidateFact(
    val category: String,
    val itemName: String,
    val value: String,
    val note: String = "",
    val sourcePage: Int? = 1,
    val highlightBox: OcrBox? = null,
    val confidence: FactConfidence = FactConfidence.MEDIUM,
    val needsReview: Boolean = true,
)

data class CandidateContact(
    val name: String,
    val role: String,
    val phone: String = "",
    val email: String = "",
    val url: String = "",
    val address: String = "",
    val note: String = "",
    val sourcePage: Int? = 1,
    val highlightBox: OcrBox? = null,
    val needsReview: Boolean = true,
)

data class CandidateException(
    val skipDateIso: String,
    val substituteDateIso: String? = null,
    val reason: String = "",
)

/**
 * Staged skip/substitute exception candidate extracted from free-text input (or edited in "確かめる").
 * Stays in document draft storage until explicit user confirmation ("登録") converts it into
 * ScheduleExceptionEntity rows in Room.
 */
data class CandidateExceptionOverride(
    val id: String,
    val categoryLabel: String,
    val sourceText: String = "",
    val startDateIso: String,
    val endDateIso: String? = null,
    val substituteDateIso: String? = null,
    val targetRuleId: Long? = null,
    val targetDraftRuleIndex: Int? = null,
    val targetRuleName: String = "",
    val reason: String = "",
    val needsReview: Boolean = true,
    val hardBlocker: Boolean = false,
    val validationMessage: String = "",
    val userAdopted: Boolean = false,
) {
    val isSubstitute: Boolean get() = !substituteDateIso.isNullOrBlank()
    val isPeriodSkip: Boolean get() = !isSubstitute && !endDateIso.isNullOrBlank() && endDateIso != startDateIso
}

data class CandidateRule(
    val name: String,
    val category: RuleCategory,
    val recurrenceType: RecurrenceType,
    val weekdaysCsv: String = "",
    val nthWeeksCsv: String = "",
    val nthWeekday: String = "",
    val monthOfYear: Int? = null,
    val dayOfMonth: Int? = null,
    val oneOffDateIso: String? = null,
    val timeWindow: String = "",
    val notifyHour: Int = 7,
    val notifyMinute: Int = 30,
    val notifyDayBefore: Boolean = false,
    val sourcePage: Int? = 1,
    val highlightBox: OcrBox? = null,
    val districtTag: String = "",
    val extractionReason: String = "",
    val needsReview: Boolean = true,
    val exceptions: List<CandidateException> = emptyList(),
    val monthParity: String = "",
)

data class LocalExtractionDraft(
    val suggestedTitle: String,
    val suggestedDocType: DocumentType,
    val facts: List<CandidateFact> = emptyList(),
    val contacts: List<CandidateContact> = emptyList(),
    val rules: List<CandidateRule> = emptyList(),
    val exceptionOverrides: List<CandidateExceptionOverride> = emptyList(),
    val detectedDistricts: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val summaryNote: String = "",
)

/**
 * Lightweight zero-dependency serializer for storing page OCR line tokens & boxes in Room
 * so ReviewScreen can render original-image highlights and tap-to-assign tokens offline.
 */
object OcrLayoutCodec {
    private const val PAGE_PREFIX = "P|"
    private const val LINE_PREFIX = "L|"

    fun encode(pages: List<OcrPageLayout>): String {
        val sb = StringBuilder()
        for (page in pages) {
            sb.append(PAGE_PREFIX)
                .append(page.pageNumber).append('|')
                .append(page.imageWidth).append('|')
                .append(page.imageHeight).append('\n')
            for (line in page.allLines) {
                val boxStr = line.box?.encode().orEmpty()
                val confStr = line.confidence?.let { String.format(Locale.US, "%.3f", it) }.orEmpty()
                val safeText = line.text
                    .replace("\\", "\\\\")
                    .replace("\n", " ")
                    .replace("|", "\\p")
                sb.append(LINE_PREFIX)
                    .append(line.pageNumber).append('|')
                    .append(boxStr).append('|')
                    .append(confStr).append('|')
                    .append(safeText).append('\n')
            }
        }
        return sb.toString()
    }

    fun decode(serialized: String?): List<OcrPageLayout> {
        if (serialized.isNullOrBlank()) return emptyList()
        val pageDims = mutableMapOf<Int, Pair<Int, Int>>()
        val linesByPage = linkedMapOf<Int, MutableList<OcrLineToken>>()

        for (rawLine in serialized.lineSequence()) {
            when {
                rawLine.startsWith(PAGE_PREFIX) -> {
                    val parts = rawLine.removePrefix(PAGE_PREFIX).split("|")
                    if (parts.size >= 3) {
                        val pageNo = parts[0].toIntOrNull() ?: continue
                        val w = parts[1].toIntOrNull() ?: 1000
                        val h = parts[2].toIntOrNull() ?: 1400
                        pageDims[pageNo] = w to h
                        linesByPage.getOrPut(pageNo) { mutableListOf() }
                    }
                }
                rawLine.startsWith(LINE_PREFIX) -> {
                    val body = rawLine.removePrefix(LINE_PREFIX)
                    val firstBar = body.indexOf('|')
                    if (firstBar < 0) continue
                    val secondBar = body.indexOf('|', firstBar + 1)
                    if (secondBar < 0) continue
                    val thirdBar = body.indexOf('|', secondBar + 1)
                    if (thirdBar < 0) continue

                    val pageNo = body.substring(0, firstBar).toIntOrNull() ?: 1
                    val box = OcrBox.decode(body.substring(firstBar + 1, secondBar))
                    val conf = body.substring(secondBar + 1, thirdBar).toFloatOrNull()
                    val text = body.substring(thirdBar + 1)
                        .replace("\\p", "|")
                        .replace("\\\\", "\\")
                    linesByPage.getOrPut(pageNo) { mutableListOf() }.add(
                        OcrLineToken(
                            pageNumber = pageNo,
                            text = text,
                            box = box,
                            confidence = conf,
                        )
                    )
                }
            }
        }

        return linesByPage.entries.sortedBy { it.key }.map { (pageNo, lines) ->
            val (w, h) = pageDims[pageNo] ?: (1000 to 1400)
            OcrPageLayout(
                pageNumber = pageNo,
                imageWidth = w,
                imageHeight = h,
                fullText = lines.joinToString("\n") { it.text },
                blocks = listOf(
                    OcrBlockToken(
                        pageNumber = pageNo,
                        text = lines.joinToString("\n") { it.text },
                        box = OcrBox.unionAll(lines.map { it.box }),
                        lines = lines,
                    )
                ),
            )
        }
    }
}

/**
 * Encodes/decodes unconfirmed [CandidateExceptionOverride] items inside `DocumentEntity.ocrLayoutSerialized`
 * using the `E|` line prefix, which [OcrLayoutCodec.decode] ignores, avoiding any Room or Backup schema change.
 */
object DraftExceptionOverrideCodec {
    private const val OVERRIDE_PREFIX = "E|"

    private fun escapeField(raw: String): String =
        raw.replace("\\", "\\\\")
            .replace("\r", " ")
            .replace("\n", "\\n")
            .replace("|", "\\p")

    private fun unescapeField(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    '\\' -> {
                        sb.append('\\')
                        i += 2
                        continue
                    }
                    'p' -> {
                        sb.append('|')
                        i += 2
                        continue
                    }
                    'n' -> {
                        sb.append('\n')
                        i += 2
                        continue
                    }
                }
            }
            sb.append(ch)
            i += 1
        }
        return sb.toString()
    }

    fun encodeOverrides(overrides: List<CandidateExceptionOverride>): String {
        if (overrides.isEmpty()) return ""
        val sb = StringBuilder()
        for (ov in overrides) {
            sb.append(OVERRIDE_PREFIX)
                .append(escapeField(ov.id)).append('|')
                .append(escapeField(ov.categoryLabel)).append('|')
                .append(escapeField(ov.sourceText)).append('|')
                .append(escapeField(ov.startDateIso)).append('|')
                .append(escapeField(ov.endDateIso.orEmpty())).append('|')
                .append(escapeField(ov.substituteDateIso.orEmpty())).append('|')
                .append(ov.targetRuleId?.toString().orEmpty()).append('|')
                .append(ov.targetDraftRuleIndex?.toString().orEmpty()).append('|')
                .append(escapeField(ov.targetRuleName)).append('|')
                .append(escapeField(ov.reason)).append('|')
                .append(ov.needsReview).append('|')
                .append(ov.hardBlocker).append('|')
                .append(escapeField(ov.validationMessage)).append('|')
                .append(ov.userAdopted)
                .append('\n')
        }
        return sb.toString()
    }

    fun decodeOverrides(serialized: String?): List<CandidateExceptionOverride> {
        if (serialized.isNullOrBlank()) return emptyList()
        val result = mutableListOf<CandidateExceptionOverride>()
        for (rawLine in serialized.lineSequence()) {
            if (!rawLine.startsWith(OVERRIDE_PREFIX)) continue
            val parts = rawLine.removePrefix(OVERRIDE_PREFIX).split("|")
            if (parts.size < 14) continue
            result.add(
                CandidateExceptionOverride(
                    id = unescapeField(parts[0]),
                    categoryLabel = unescapeField(parts[1]),
                    sourceText = unescapeField(parts[2]),
                    startDateIso = unescapeField(parts[3]),
                    endDateIso = unescapeField(parts[4]).ifBlank { null },
                    substituteDateIso = unescapeField(parts[5]).ifBlank { null },
                    targetRuleId = parts[6].toLongOrNull(),
                    targetDraftRuleIndex = parts[7].toIntOrNull(),
                    targetRuleName = unescapeField(parts[8]),
                    reason = unescapeField(parts[9]),
                    needsReview = parts[10].toBooleanStrictOrNull() ?: true,
                    hardBlocker = parts[11].toBooleanStrictOrNull() ?: false,
                    validationMessage = unescapeField(parts[12]),
                    userAdopted = parts[13].toBooleanStrictOrNull() ?: false,
                )
            )
        }
        return result
    }

    fun stripOverrides(serialized: String?): String {
        if (serialized.isNullOrBlank()) return ""
        return serialized.lineSequence()
            .filterNot { it.startsWith(OVERRIDE_PREFIX) }
            .joinToString("\n")
            .let { if (it.isEmpty()) "" else "$it\n" }
    }

    fun replaceOverrides(
        serialized: String?,
        overrides: List<CandidateExceptionOverride>,
    ): String {
        val base = stripOverrides(serialized)
        val encoded = encodeOverrides(overrides)
        return when {
            base.isEmpty() -> encoded
            encoded.isEmpty() -> base
            else -> "$base$encoded"
        }
    }
}

