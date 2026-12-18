package app.homepaper.prototype.domain.parser

import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.CaptureCategory
import app.homepaper.prototype.domain.DocumentType

/**
 * Pure Kotlin, 100% on-device document candidate parser coordinator.
 * Uses zero network calls and zero external APIs.
 */
object OnDeviceDocumentParser {

    fun parse(
        category: CaptureCategory,
        pages: List<OcrPageLayout>,
        fallbackPlainText: String = "",
        userTitle: String = "",
        referenceDate: AppDate = AppDate.today(),
    ): LocalExtractionDraft {
        val effectivePages = if (pages.any { it.allLines.isNotEmpty() }) {
            pages
        } else if (fallbackPlainText.isNotBlank()) {
            listOf(buildSyntheticLayoutFromPlainText(fallbackPlainText))
        } else {
            emptyList()
        }

        return when (category) {
            CaptureCategory.GARBAGE ->
                GarbageGuideParser.parse(effectivePages, userTitle, referenceDate)

            CaptureCategory.CONTRACT ->
                ContractGuideParser.parse(effectivePages, userTitle, referenceDate)

            CaptureCategory.DEADLINE ->
                DeadlineDocumentParser.parse(
                    pages = effectivePages,
                    userTitle = userTitle,
                    docType = DocumentType.TAX_INSURANCE,
                    referenceDate = referenceDate,
                )

            CaptureCategory.OTHER ->
                DeadlineDocumentParser.parse(
                    pages = effectivePages,
                    userTitle = userTitle,
                    docType = DocumentType.OTHER,
                    referenceDate = referenceDate,
                )
        }
    }

    /**
     * Fallback layout when a user types/pastes OCR text manually without image coordinates.
     * Assigns sequential synthetic rows so spatial parsers still operate consistently.
     */
    fun buildSyntheticLayoutFromPlainText(text: String, pageNumber: Int = 1): OcrPageLayout {
        val rawLines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val lineHeight = (0.90f / rawLines.size.coerceAtLeast(10)).coerceIn(0.025f, 0.06f)
        val tokens = rawLines.mapIndexed { idx, line ->
            val top = (0.04f + idx * (lineHeight * 1.25f)).coerceAtMost(0.94f)
            OcrLineToken(
                pageNumber = pageNumber,
                text = line,
                box = OcrBox(0.05f, top, 0.95f, (top + lineHeight).coerceAtMost(0.99f)),
                confidence = 0.85f,
            )
        }
        return OcrPageLayout(
            pageNumber = pageNumber,
            imageWidth = 1000,
            imageHeight = 1400,
            fullText = text,
            blocks = listOf(
                OcrBlockToken(
                    pageNumber = pageNumber,
                    text = text,
                    box = OcrBox.unionAll(tokens.map { it.box }),
                    lines = tokens,
                )
            ),
        )
    }
}
