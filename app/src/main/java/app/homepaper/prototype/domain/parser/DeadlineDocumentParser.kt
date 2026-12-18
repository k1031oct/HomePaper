package app.homepaper.prototype.domain.parser

import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory

/**
 * Pure Kotlin spatial parser for deadlines, inspections, taxes, insurance, warranties, and general notices.
 * Pairs deadline keywords with spatially nearest validated dates, amounts, and time windows,
 * emitting ONE_OFF or ANNUAL candidate rules.
 */
object DeadlineDocumentParser {

    private data class DeadlineKeywordSpec(
        val keyword: String,
        val defaultTitle: String,
        val ruleCategory: RuleCategory,
    )

    private val DEADLINE_SPECS = listOf(
        DeadlineKeywordSpec("納期限", "納付期限", RuleCategory.PAYMENT),
        DeadlineKeywordSpec("支払期限", "支払期限", RuleCategory.PAYMENT),
        DeadlineKeywordSpec("払込期限", "払込期限", RuleCategory.PAYMENT),
        DeadlineKeywordSpec("振込期限", "振込期限", RuleCategory.PAYMENT),
        DeadlineKeywordSpec("引落日", "口座引落日", RuleCategory.PAYMENT),
        DeadlineKeywordSpec("点検日", "設備点検", RuleCategory.INSPECTION),
        DeadlineKeywordSpec("点検予定", "設備点検予定", RuleCategory.INSPECTION),
        DeadlineKeywordSpec("実施日", "点検・実施日", RuleCategory.INSPECTION),
        DeadlineKeywordSpec("訪問予定", "訪問・点検予定", RuleCategory.INSPECTION),
        DeadlineKeywordSpec("車検", "車検期限", RuleCategory.INSPECTION),
        DeadlineKeywordSpec("更新日", "更新期限", RuleCategory.RENEWAL),
        DeadlineKeywordSpec("満期日", "保険・契約満期日", RuleCategory.RENEWAL),
        DeadlineKeywordSpec("有効期限", "有効期限", RuleCategory.RENEWAL),
        DeadlineKeywordSpec("保証期間", "保証期限", RuleCategory.INSPECTION),
        DeadlineKeywordSpec("保証期限", "保証期限", RuleCategory.INSPECTION),
        DeadlineKeywordSpec("申込期限", "申込期限", RuleCategory.PROCEDURE),
        DeadlineKeywordSpec("提出期限", "提出期限", RuleCategory.PROCEDURE),
        DeadlineKeywordSpec("届出期限", "届出期限", RuleCategory.PROCEDURE),
        DeadlineKeywordSpec("期限", "手続き期限", RuleCategory.PROCEDURE),
    )

    fun parse(
        pages: List<OcrPageLayout>,
        userTitle: String,
        docType: DocumentType = DocumentType.TAX_INSURANCE,
        referenceDate: AppDate = AppDate.today(),
    ): LocalExtractionDraft {
        val allLines = pages.flatMap { it.allLines }.filter { it.text.isNotBlank() }
        val normalizedMap = allLines.associateWith { JapaneseTextNormalizer.normalize(it.text) }
        val refHeight = SpatialLayoutAnalyzer.medianLineHeight(allLines)

        val rules = mutableListOf<CandidateRule>()
        val facts = mutableListOf<CandidateFact>()
        val contacts = mutableListOf<CandidateContact>()
        val warnings = mutableListOf<String>()

        val fullDocNorm = allLines.joinToString(" ") { normalizedMap.getValue(it) }
        val isAnnualHintGlobal = fullDocNorm.contains("毎年") || fullDocNorm.contains("年次") || fullDocNorm.contains("毎年度")

        val emittedRuleKeys = mutableSetOf<String>()

        for (line in allLines) {
            val norm = normalizedMap.getValue(line)
            val matchedSpec = DEADLINE_SPECS.firstOrNull { norm.contains(it.keyword) } ?: continue

            val inlineRanges = CommonEntityExtractor.extractDateRanges(norm, referenceDate.year)
            val inlineDates = CommonEntityExtractor.extractFullDates(norm).ifEmpty {
                CommonEntityExtractor.extractMonthDayDates(norm, referenceDate.year)
            }

            var targetDate: ExtractedDate? = inlineRanges.firstOrNull()?.let {
                ExtractedDate(it.end, it.rawMatched, isInferredYear = false)
            } ?: inlineDates.firstOrNull()
            var valueLine: OcrLineToken? = if (targetDate != null) line else null
            var spatialScore = if (targetDate != null) 0.95f else 0f

            if (targetDate == null) {
                val neighbors = SpatialLayoutAnalyzer.findAssociatedLines(line, allLines, refHeight, minScore = 0.35f)
                for (m in neighbors) {
                    val mNorm = normalizedMap.getValue(m.candidate)
                    val r = CommonEntityExtractor.extractDateRanges(mNorm, referenceDate.year).firstOrNull()
                    val d = r?.let { ExtractedDate(it.end, it.rawMatched, false) }
                        ?: CommonEntityExtractor.extractFullDates(mNorm).firstOrNull()
                        ?: CommonEntityExtractor.extractMonthDayDates(mNorm, referenceDate.year).firstOrNull()
                    if (d != null) {
                        targetDate = d
                        valueLine = m.candidate
                        spatialScore = m.score
                        break
                    }
                }
            }

            if (targetDate != null) {
                val combinedText = "$norm ${valueLine?.let { normalizedMap.getValue(it) }.orEmpty()}"
                val isAnnual = isAnnualHintGlobal || combinedText.contains("毎年") || combinedText.contains("年次")
                val timeWin = CommonEntityExtractor.extractTimeWindow(combinedText)
                val ocrConf = listOfNotNull(line.confidence, valueLine?.confidence).minOrNull() ?: 0.8f
                val box = OcrBox.unionAll(listOf(line.box, valueLine?.box))

                val ruleKey = "${matchedSpec.defaultTitle}|${targetDate.date.toIsoString()}|$isAnnual"
                if (emittedRuleKeys.add(ruleKey)) {
                    val needsReview = targetDate.isInferredYear || ocrConf < 0.78f || spatialScore < 0.65f
                    rules.add(
                        CandidateRule(
                            name = matchedSpec.defaultTitle,
                            category = matchedSpec.ruleCategory,
                            recurrenceType = if (isAnnual) RecurrenceType.ANNUAL else RecurrenceType.ONE_OFF,
                            monthOfYear = if (isAnnual) targetDate.date.month else null,
                            dayOfMonth = if (isAnnual) targetDate.date.day else null,
                            oneOffDateIso = if (!isAnnual) targetDate.date.toIsoString() else null,
                            timeWindow = timeWin?.displayText.orEmpty(),
                            notifyHour = timeWin?.suggestedNotifyHour ?: 9,
                            notifyMinute = timeWin?.suggestedNotifyMinute ?: 0,
                            notifyDayBefore = timeWin?.suggestDayBefore ?: false,
                            sourcePage = line.pageNumber,
                            highlightBox = box,
                            extractionReason = "${matchedSpec.keyword}の近傍日付(${targetDate.rawMatched})から候補化",
                            needsReview = needsReview,
                        )
                    )
                    facts.add(
                        CandidateFact(
                            category = docType.labelJa,
                            itemName = matchedSpec.defaultTitle,
                            value = targetDate.date.formatJapanese(),
                            note = if (targetDate.isInferredYear) "年表記が省略されていたため要確認" else norm.take(50),
                            sourcePage = line.pageNumber,
                            highlightBox = box,
                            confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                            needsReview = needsReview,
                        )
                    )
                }
            }
        }

        // Extract validated amounts (e.g. tax/insurance fee) both inline and spatially right/below labels
        val amountLabelKeywords = listOf("金額", "税額", "納付額", "保険料", "請求額", "合計")
        for (line in allLines) {
            val norm = normalizedMap.getValue(line)
            val matchedAmountLabel = amountLabelKeywords.firstOrNull { norm.contains(it) }
            if (matchedAmountLabel != null) {
                val inlineMoney = CommonEntityExtractor.extractMoneyAmounts(norm).firstOrNull()
                val (resolvedMoney, moneyLine, spatialScore) = if (inlineMoney != null) {
                    Triple(inlineMoney, line, 0.95f)
                } else {
                    val match = SpatialLayoutAnalyzer.findAssociatedLines(line, allLines, refHeight, minScore = 0.40f)
                        .firstNotNullOfOrNull { m ->
                            val found = CommonEntityExtractor.extractMoneyAmounts(normalizedMap.getValue(m.candidate)).firstOrNull()
                            if (found != null) Triple(found, m.candidate, m.score) else null
                        }
                    match ?: Triple(null, null, 0f)
                }
                if (resolvedMoney != null) {
                    val ocrConf = listOfNotNull(line.confidence, moneyLine?.confidence).minOrNull() ?: 0.8f
                    facts.add(
                        CandidateFact(
                            category = docType.labelJa,
                            itemName = matchedAmountLabel,
                            value = resolvedMoney.formatted,
                            note = "原本表記: ${resolvedMoney.rawMatched}",
                            sourcePage = line.pageNumber,
                            highlightBox = OcrBox.unionAll(listOf(line.box, moneyLine?.box)),
                            confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                            needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                        )
                    )
                }
            }

            val phones = CommonEntityExtractor.extractPhones(norm)
            val urls = CommonEntityExtractor.extractUrls(norm)
            val emails = CommonEntityExtractor.extractEmails(norm)
            if (phones.isNotEmpty() || urls.isNotEmpty() || emails.isNotEmpty()) {
                contacts.add(
                    CandidateContact(
                        name = "",
                        role = "問い合わせ先（候補）",
                        phone = phones.firstOrNull().orEmpty(),
                        email = emails.firstOrNull().orEmpty(),
                        url = urls.firstOrNull().orEmpty(),
                        note = norm.take(60),
                        sourcePage = line.pageNumber,
                        highlightBox = line.box,
                        needsReview = true,
                    )
                )
            }
        }

        if (rules.isEmpty() && allLines.isNotEmpty()) {
            warnings.add("明確な期限キーワードと日付の組を検出できませんでした。確認画面で原本上の文字をタップして割り当ててください。")
        }

        return LocalExtractionDraft(
            suggestedTitle = userTitle.ifBlank { "${docType.labelJa}（自動候補）" },
            suggestedDocType = docType,
            facts = facts.distinctBy { "${it.itemName}|${it.value}" },
            contacts = contacts.distinctBy { "${it.phone}|${it.url}|${it.email}" },
            rules = rules,
            warnings = warnings,
            summaryNote = GarbageGuideParser.buildSummaryNote(
                "期限・点検・税保険 端末内空間パーサー",
                rules.size,
                facts.size,
                contacts.size,
                warnings,
            ),
        )
    }
}
