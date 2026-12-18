package app.homepaper.prototype.domain.parser

import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory

/**
 * Pure Kotlin spatial label-value parser for Japanese rental contracts and move-in guides.
 * Looks right on the same visual row, below in the same column, or inline after a colon.
 * Deliberately does NOT summarize or interpret legal contract clauses (leaves clauses to
 * original image inspection and on-device OCR full-text search).
 */
object ContractGuideParser {

    private enum class FieldKind {
        TEXT, MONEY, DATE, DATE_RANGE_OR_START, DATE_END, NOTICE_PERIOD, PAY_DAY, CONTACT_COMPANY, CONTACT_EMERGENCY
    }

    private data class LabelSpec(
        val itemName: String,
        val category: String,
        val keywords: List<String>,
        val kind: FieldKind,
    )

    private val CONTRACT_LABELS = listOf(
        LabelSpec("物件名", "賃貸契約", listOf("物件名", "建物名", "建物の名称", "マンション名", "アパート名"), FieldKind.TEXT),
        LabelSpec("所在地・住所", "賃貸契約", listOf("物件所在地", "所在地", "住所"), FieldKind.TEXT),
        LabelSpec("賃料", "賃貸契約", listOf("月額賃料", "賃料", "家賃"), FieldKind.MONEY),
        LabelSpec("管理費・共益費", "賃貸契約", listOf("管理費", "共益費", "管理費・共益費"), FieldKind.MONEY),
        LabelSpec("敷金", "賃貸契約", listOf("敷金", "保証金"), FieldKind.MONEY),
        LabelSpec("礼金", "賃貸契約", listOf("礼金"), FieldKind.MONEY),
        LabelSpec("契約期間・開始日", "賃貸契約", listOf("賃貸借期間", "契約期間", "契約開始日", "契約開始", "始期", "入居日"), FieldKind.DATE_RANGE_OR_START),
        LabelSpec("契約終了日", "賃貸契約", listOf("契約終了日", "契約終了", "満了日", "契約満了", "終期"), FieldKind.DATE_END),
        LabelSpec("更新日", "賃貸契約", listOf("更新日", "契約更新日", "更新期日"), FieldKind.DATE_END),
        LabelSpec("更新料", "賃貸契約", listOf("更新料", "更新事務手数料"), FieldKind.MONEY),
        LabelSpec("解約予告期間", "賃貸契約", listOf("解約予告", "解約通知", "退去予告", "解約申入"), FieldKind.NOTICE_PERIOD),
        LabelSpec("支払日", "賃貸契約", listOf("支払日", "賃料支払日", "振込期日", "引落日", "口座振替日"), FieldKind.PAY_DAY),
        LabelSpec("振込先", "賃貸契約", listOf("振込先", "振込口座", "振込先口座"), FieldKind.TEXT),
        LabelSpec("管理会社", "連絡先", listOf("管理会社", "物件管理", "貸主", "仲介会社"), FieldKind.CONTACT_COMPANY),
        LabelSpec("緊急連絡先", "連絡先", listOf("緊急連絡先", "夜間連絡先", "24時間サポート", "設備故障連絡先"), FieldKind.CONTACT_EMERGENCY),
    )

    fun parse(
        pages: List<OcrPageLayout>,
        userTitle: String,
        referenceDate: AppDate = AppDate.today(),
    ): LocalExtractionDraft {
        val allLines = pages.flatMap { it.allLines }.filter { it.text.isNotBlank() }
        val normalizedMap = allLines.associateWith { JapaneseTextNormalizer.normalize(it.text) }
        val refHeight = SpatialLayoutAnalyzer.medianLineHeight(allLines)

        val facts = mutableListOf<CandidateFact>()
        val contacts = mutableListOf<CandidateContact>()
        val rules = mutableListOf<CandidateRule>()
        val warnings = mutableListOf<String>()

        val matchedFactKeys = mutableSetOf<String>()

        for (line in allLines) {
            val norm = normalizedMap.getValue(line)
            val spec = matchLabelSpec(norm) ?: continue

            // Resolve candidate value from: 1) inline after separator, 2) right on same row, 3) below in same column
            val (rawValueText, valueLine, spatialScore) = resolveValueForLabel(
                anchorLine = line,
                anchorNorm = norm,
                spec = spec,
                allLines = allLines,
                normalizedMap = normalizedMap,
                refHeight = refHeight,
            )

            val combinedBox = OcrBox.unionAll(listOf(line.box, valueLine?.box))
            val ocrConf = listOfNotNull(line.confidence, valueLine?.confidence).minOrNull() ?: 0.8f

            when (spec.kind) {
                FieldKind.MONEY -> {
                    val moneys = CommonEntityExtractor.extractMoneyAmounts(rawValueText)
                    if (moneys.isNotEmpty() && matchedFactKeys.add(spec.itemName)) {
                        val m = moneys.first()
                        facts.add(
                            CandidateFact(
                                category = spec.category,
                                itemName = spec.itemName,
                                value = m.formatted,
                                note = "原本表記: ${m.rawMatched}",
                                sourcePage = line.pageNumber,
                                highlightBox = combinedBox,
                                confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                                needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                            )
                        )
                    } else if (rawValueText.isNotBlank() && matchedFactKeys.add(spec.itemName)) {
                        // Amount could not be strictly validated -> do NOT emit as confident value; mark blank/review
                        facts.add(
                            CandidateFact(
                                category = spec.category,
                                itemName = spec.itemName,
                                value = "",
                                note = "金額検証不可（原本確認: ${rawValueText.take(30)}）",
                                sourcePage = line.pageNumber,
                                highlightBox = combinedBox,
                                confidence = FactConfidence.LOW,
                                needsReview = true,
                            )
                        )
                    }
                }

                FieldKind.DATE_RANGE_OR_START -> {
                    val ranges = CommonEntityExtractor.extractDateRanges(rawValueText, referenceDate.year)
                    if (ranges.isNotEmpty()) {
                        val r = ranges.first()
                        if (matchedFactKeys.add("契約開始日")) {
                            facts.add(
                                CandidateFact(
                                    category = spec.category,
                                    itemName = "契約開始日",
                                    value = r.start.formatJapanese(),
                                    note = "契約期間より抽出",
                                    sourcePage = line.pageNumber,
                                    highlightBox = combinedBox,
                                    confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                                    needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                                )
                            )
                        }
                        if (matchedFactKeys.add("契約終了日")) {
                            facts.add(
                                CandidateFact(
                                    category = spec.category,
                                    itemName = "契約終了日",
                                    value = r.end.formatJapanese(),
                                    note = "契約期間より抽出",
                                    sourcePage = line.pageNumber,
                                    highlightBox = combinedBox,
                                    confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                                    needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                                )
                            )
                            rules.add(
                                CandidateRule(
                                    name = "契約更新・満了確認",
                                    category = RuleCategory.RENEWAL,
                                    recurrenceType = RecurrenceType.ONE_OFF,
                                    oneOffDateIso = r.end.toIsoString(),
                                    timeWindow = "満了日の確認",
                                    notifyHour = 9,
                                    notifyMinute = 0,
                                    sourcePage = line.pageNumber,
                                    highlightBox = combinedBox,
                                    extractionReason = "契約期間の終了日から候補化",
                                    needsReview = true,
                                )
                            )
                        }
                    } else {
                        val dates = CommonEntityExtractor.extractFullDates(rawValueText)
                        if (dates.isNotEmpty() && matchedFactKeys.add("契約開始日")) {
                            facts.add(
                                CandidateFact(
                                    category = spec.category,
                                    itemName = "契約開始日",
                                    value = dates.first().date.formatJapanese(),
                                    sourcePage = line.pageNumber,
                                    highlightBox = combinedBox,
                                    confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                                    needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                                )
                            )
                        }
                    }
                }

                FieldKind.DATE_END, FieldKind.DATE -> {
                    val dates = CommonEntityExtractor.extractFullDates(rawValueText)
                    if (dates.isNotEmpty() && matchedFactKeys.add(spec.itemName)) {
                        val d = dates.first().date
                        facts.add(
                            CandidateFact(
                                category = spec.category,
                                itemName = spec.itemName,
                                value = d.formatJapanese(),
                                sourcePage = line.pageNumber,
                                highlightBox = combinedBox,
                                confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                                needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                            )
                        )
                        if (spec.kind == FieldKind.DATE_END) {
                            rules.add(
                                CandidateRule(
                                    name = "${spec.itemName}の確認",
                                    category = RuleCategory.RENEWAL,
                                    recurrenceType = RecurrenceType.ONE_OFF,
                                    oneOffDateIso = d.toIsoString(),
                                    notifyHour = 9,
                                    notifyMinute = 0,
                                    sourcePage = line.pageNumber,
                                    highlightBox = combinedBox,
                                    extractionReason = "${spec.itemName}の右側/下側日付から候補化",
                                    needsReview = true,
                                )
                            )
                        }
                    }
                }

                FieldKind.NOTICE_PERIOD -> {
                    val noticeMatch = Regex("""(\d{1,2}\s*(?:か月|ヶ月|カ月|ヵ月|日)前(?:まで)?)""").find(rawValueText)
                    if (noticeMatch != null && matchedFactKeys.add(spec.itemName)) {
                        facts.add(
                            CandidateFact(
                                category = spec.category,
                                itemName = spec.itemName,
                                value = noticeMatch.groupValues[1],
                                note = rawValueText.take(60),
                                sourcePage = line.pageNumber,
                                highlightBox = combinedBox,
                                confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                                needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                            )
                        )
                    }
                }

                FieldKind.PAY_DAY -> {
                    val isEndOfMonth = rawValueText.contains("末日") || rawValueText.contains("月末")
                    val dayMatch = Regex("""(?:毎月|前月)?(\d{1,2})日""").find(rawValueText)
                    val dayNum = if (isEndOfMonth) -1 else dayMatch?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..31 }
                    if (dayNum != null && matchedFactKeys.add(spec.itemName)) {
                        val display = if (dayNum == -1) "毎月末" else "毎月${dayNum}日"
                        facts.add(
                            CandidateFact(
                                category = spec.category,
                                itemName = spec.itemName,
                                value = display,
                                note = rawValueText.take(50),
                                sourcePage = line.pageNumber,
                                highlightBox = combinedBox,
                                confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                                needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                            )
                        )
                        rules.add(
                            CandidateRule(
                                name = "家賃・賃料の支払確認",
                                category = RuleCategory.PAYMENT,
                                recurrenceType = RecurrenceType.MONTHLY_DAY,
                                dayOfMonth = dayNum,
                                timeWindow = rawValueText.take(30),
                                notifyHour = 19,
                                notifyMinute = 0,
                                notifyDayBefore = true,
                                sourcePage = line.pageNumber,
                                highlightBox = combinedBox,
                                extractionReason = "支払日($display)から毎月ルール候補を作成",
                                needsReview = true,
                            )
                        )
                    }
                }

                FieldKind.CONTACT_COMPANY, FieldKind.CONTACT_EMERGENCY -> {
                    val role = if (spec.kind == FieldKind.CONTACT_EMERGENCY) "緊急連絡先" else "管理会社"
                    val phonesInVal = CommonEntityExtractor.extractPhones(rawValueText)
                    val nearbyMatches = SpatialLayoutAnalyzer.findAssociatedLines(
                        valueLine ?: line,
                        allLines,
                        refHeight,
                        minScore = 0.45f,
                    )
                    val nearbyPhone = phonesInVal.firstOrNull() ?: nearbyMatches.firstNotNullOfOrNull { m ->
                        CommonEntityExtractor.extractPhones(normalizedMap.getValue(m.candidate)).firstOrNull()
                    }.orEmpty()
                    val nearbyUrl = CommonEntityExtractor.extractUrls(rawValueText).firstOrNull()
                        ?: nearbyMatches.firstNotNullOfOrNull { m ->
                            CommonEntityExtractor.extractUrls(normalizedMap.getValue(m.candidate)).firstOrNull()
                        }.orEmpty()
                    val nearbyEmail = CommonEntityExtractor.extractEmails(rawValueText).firstOrNull().orEmpty()

                    val cleanedName = rawValueText
                        .replace(nearbyPhone, "")
                        .replace(Regex("""(?i)TEL[:：]?|電話[:：]?"""), "")
                        .trim()

                    if (cleanedName.isNotBlank() || nearbyPhone.isNotBlank()) {
                        contacts.add(
                            CandidateContact(
                                name = cleanedName.ifBlank { role },
                                role = role,
                                phone = nearbyPhone,
                                email = nearbyEmail,
                                url = nearbyUrl,
                                sourcePage = line.pageNumber,
                                highlightBox = combinedBox,
                                needsReview = cleanedName.isBlank() || ocrConf < 0.78f || spatialScore < 0.65f,
                            )
                        )
                    }
                }

                FieldKind.TEXT -> {
                    if (rawValueText.isNotBlank() && matchedFactKeys.add(spec.itemName)) {
                        facts.add(
                            CandidateFact(
                                category = spec.category,
                                itemName = spec.itemName,
                                value = rawValueText.take(80),
                                sourcePage = line.pageNumber,
                                highlightBox = combinedBox,
                                confidence = FactConfidence.fromScore(minOf(ocrConf, spatialScore)),
                                needsReview = ocrConf < 0.78f || spatialScore < 0.65f,
                            )
                        )
                    }
                }
            }
        }

        // Capture any standalone validated phone numbers not yet attached to a contact
        val existingPhones = contacts.map { it.phone }.filter { it.isNotBlank() }.toSet()
        for (line in allLines) {
            val norm = normalizedMap.getValue(line)
            for (phone in CommonEntityExtractor.extractPhones(norm)) {
                if (phone !in existingPhones) {
                    contacts.add(
                        CandidateContact(
                            name = "",
                            role = "書類記載の電話番号（要確認）",
                            phone = phone,
                            note = norm.take(60),
                            sourcePage = line.pageNumber,
                            highlightBox = line.box,
                            needsReview = true,
                        )
                    )
                }
            }
        }

        warnings.add("条文の要約や法的解釈は行いません。契約条項の詳細は原本画像とOCR全文検索でご確認ください。")

        return LocalExtractionDraft(
            suggestedTitle = userTitle.ifBlank { "契約・入居案内（自動候補）" },
            suggestedDocType = DocumentType.RENTAL_CONTRACT,
            facts = facts,
            contacts = contacts.distinctBy { "${it.role}|${it.name}|${it.phone}" },
            rules = rules,
            warnings = warnings,
            summaryNote = GarbageGuideParser.buildSummaryNote(
                "契約・入居案内 端末内空間パーサー",
                rules.size,
                facts.size,
                contacts.size,
                warnings,
            ),
        )
    }

    private fun matchLabelSpec(normalized: String): LabelSpec? {
        for (spec in CONTRACT_LABELS) {
            if (spec.keywords.any { normalized.contains(it) }) {
                return spec
            }
        }
        return null
    }

    private fun resolveValueForLabel(
        anchorLine: OcrLineToken,
        anchorNorm: String,
        spec: LabelSpec,
        allLines: List<OcrLineToken>,
        normalizedMap: Map<OcrLineToken, String>,
        refHeight: Float,
    ): Triple<String, OcrLineToken?, Float> {
        // 1. Check inline remainder after the matched keyword (e.g., "賃料: 85,000円" or "物件名 架空ハイツ")
        val matchedKw = spec.keywords.firstOrNull { anchorNorm.contains(it) }.orEmpty()
        if (matchedKw.isNotEmpty()) {
            val afterKw = anchorNorm.substringAfter(matchedKw)
                .trimStart(' ', ':', '：', '・', '　', '】', ']')
                .trim()
            if (afterKw.length >= 2) {
                return Triple(afterKw, anchorLine, 0.95f)
            }
        }

        // 2. Look spatially right (same row) first, then below (same column), excluding lines that are themselves other labels
        val neighbors = SpatialLayoutAnalyzer.findAssociatedLines(anchorLine, allLines, refHeight, minScore = 0.40f)
            .filter { m ->
                val mNorm = normalizedMap.getValue(m.candidate)
                val otherSpec = matchLabelSpec(mNorm)
                otherSpec == null || otherSpec === spec
            }
            .sortedWith(
                compareByDescending<SpatialMatch> {
                    when (it.relation) {
                        SpatialRelation.RIGHT_SAME_ROW -> 3
                        SpatialRelation.BELOW_SAME_COL -> 2
                        else -> 1
                    }
                }.thenByDescending { it.score }
            )

        val best = neighbors.firstOrNull()
        return if (best != null) {
            Triple(normalizedMap.getValue(best.candidate), best.candidate, best.score)
        } else {
            Triple("", null, 0f)
        }
    }
}
