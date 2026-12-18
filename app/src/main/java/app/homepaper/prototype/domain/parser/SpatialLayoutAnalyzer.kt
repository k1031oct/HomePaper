package app.homepaper.prototype.domain.parser

import kotlin.math.abs

enum class SpatialRelation {
    SAME_LINE,
    RIGHT_SAME_ROW,
    BELOW_SAME_COL,
    NEAR_CELL,
    FAR,
}

data class SpatialMatch(
    val candidate: OcrLineToken,
    val relation: SpatialRelation,
    val score: Float,
)

/**
 * Pure Kotlin 2D geometric layout analyzer over normalized OcrLineToken coordinates.
 * Associates labels/categories with values/schedules using visual rows, columns,
 * right-adjacent cells, and below-adjacent cells rather than raw full-text adjacency alone.
 */
object SpatialLayoutAnalyzer {

    fun medianLineHeight(lines: List<OcrLineToken>): Float {
        val heights = lines.mapNotNull { it.box?.takeIf { b -> b.isValid }?.height }.sorted()
        if (heights.isEmpty()) return 0.035f
        return heights[heights.size / 2].coerceIn(0.015f, 0.12f)
    }

    fun isSameRow(a: OcrBox, b: OcrBox, refHeight: Float): Boolean {
        val overlapTop = maxOf(a.top, b.top)
        val overlapBottom = minOf(a.bottom, b.bottom)
        val overlap = (overlapBottom - overlapTop).coerceAtLeast(0f)
        val minH = minOf(a.height, b.height).coerceAtLeast(0.005f)
        if (overlap / minH >= 0.40f) return true
        val maxH = maxOf(a.height, b.height, refHeight)
        return abs(a.centerY - b.centerY) <= maxH * 0.65f
    }

    fun isSameColumn(a: OcrBox, b: OcrBox): Boolean {
        val overlapLeft = maxOf(a.left, b.left)
        val overlapRight = minOf(a.right, b.right)
        val overlap = (overlapRight - overlapLeft).coerceAtLeast(0f)
        val minW = minOf(a.width, b.width).coerceAtLeast(0.01f)
        if (overlap / minW >= 0.30f) return true
        return abs(a.left - b.left) <= 0.08f || abs(a.centerX - b.centerX) <= 0.10f
    }

    fun evaluateRelation(anchor: OcrLineToken, candidate: OcrLineToken, refHeight: Float): SpatialMatch {
        if (anchor === candidate) {
            return SpatialMatch(candidate, SpatialRelation.SAME_LINE, 1.0f)
        }
        if (anchor.pageNumber != candidate.pageNumber) {
            return SpatialMatch(candidate, SpatialRelation.FAR, 0f)
        }
        val aBox = anchor.box
        val cBox = candidate.box
        if (aBox == null || cBox == null || !aBox.isValid || !cBox.isValid) {
            return SpatialMatch(candidate, SpatialRelation.FAR, 0.1f)
        }

        // 1. Right on the same visual row (highest priority for Japanese tables & contract label-value pairs)
        if (isSameRow(aBox, cBox, refHeight) && cBox.centerX > aBox.centerX) {
            val horizGap = (cBox.left - aBox.right).coerceAtLeast(0f)
            val verticalDrift = abs(aBox.centerY - cBox.centerY) / refHeight.coerceAtLeast(0.01f)
            val score = (0.95f - horizGap * 0.55f - verticalDrift * 0.15f).coerceIn(0.25f, 0.96f)
            return SpatialMatch(candidate, SpatialRelation.RIGHT_SAME_ROW, score)
        }

        // 2. Below in the same visual column (second priority for stacked form cells & column headers)
        val verticalGap = cBox.top - aBox.bottom
        if (verticalGap >= -refHeight * 0.3f && verticalGap <= refHeight * 3.8f && isSameColumn(aBox, cBox)) {
            val gapRatio = (verticalGap.coerceAtLeast(0f)) / refHeight.coerceAtLeast(0.01f)
            val score = (0.82f - gapRatio * 0.14f).coerceIn(0.25f, 0.84f)
            return SpatialMatch(candidate, SpatialRelation.BELOW_SAME_COL, score)
        }

        // 3. Same row to the left or very close diagonal neighbor
        if (isSameRow(aBox, cBox, refHeight)) {
            val horizGap = (aBox.left - cBox.right).coerceAtLeast(0f)
            if (horizGap <= 0.25f) {
                val score = (0.55f - horizGap * 0.8f).coerceIn(0.15f, 0.55f)
                return SpatialMatch(candidate, SpatialRelation.NEAR_CELL, score)
            }
        }

        val dx = abs(aBox.centerX - cBox.centerX)
        val dy = abs(aBox.centerY - cBox.centerY)
        if (dx <= 0.30f && dy <= refHeight * 3.0f) {
            val score = (0.48f - dx * 0.5f - (dy / refHeight) * 0.08f).coerceIn(0.10f, 0.48f)
            return SpatialMatch(candidate, SpatialRelation.NEAR_CELL, score)
        }

        return SpatialMatch(candidate, SpatialRelation.FAR, 0f)
    }

    /**
     * Groups OCR lines into visual table rows sorted top-to-bottom, with cells sorted left-to-right.
     */
    fun groupIntoVisualRows(lines: List<OcrLineToken>): List<List<OcrLineToken>> {
        if (lines.isEmpty()) return emptyList()
        val refH = medianLineHeight(lines)
        val sorted = lines.sortedWith(
            compareBy<OcrLineToken> { it.pageNumber }
                .thenBy { it.box?.centerY ?: 0f }
                .thenBy { it.box?.left ?: 0f }
        )
        val rows = mutableListOf<MutableList<OcrLineToken>>()
        for (line in sorted) {
            val lineBox = line.box
            val matchingRow = rows.lastOrNull { row ->
                val rep = row.first()
                rep.pageNumber == line.pageNumber &&
                    rep.box != null && lineBox != null &&
                    isSameRow(rep.box, lineBox, refH)
            }
            if (matchingRow != null) {
                matchingRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }
        return rows.map { row -> row.sortedBy { it.box?.left ?: 0f } }
    }

    /**
     * Finds the best spatially associated value tokens to the right or below [anchor].
     */
    fun findAssociatedLines(
        anchor: OcrLineToken,
        candidates: List<OcrLineToken>,
        refHeight: Float,
        minScore: Float = 0.30f,
    ): List<SpatialMatch> {
        return candidates
            .filter { it !== anchor && it.pageNumber == anchor.pageNumber }
            .map { evaluateRelation(anchor, it, refHeight) }
            .filter { it.score >= minScore }
            .sortedByDescending { it.score }
    }
}
