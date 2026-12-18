package app.homepaper.prototype.domain.parser

import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.AppWeekday
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory

/**
 * Pure Kotlin parser for Japanese municipal garbage collection guides.
 * Uses 2D spatial row/column/cell scoring to associate garbage categories with
 * recurrence expressions, time windows, districts, holiday notes, year-end skips, and substitutes.
 */
object GarbageGuideParser {

    private data class GarbageCategorySpec(
        val canonicalName: String,
        val synonyms: List<String>,
    )

    private val CATEGORY_DICTIONARY = listOf(
        GarbageCategorySpec("燃えるごみ", listOf("燃やすごみ", "燃えるごみ", "可燃ごみ", "可燃物", "可燃", "生ごみ", "普通ごみ")),
        GarbageCategorySpec("燃えないごみ", listOf("燃えないごみ", "燃やせないごみ", "不燃ごみ", "不燃物", "不燃", "埋立ごみ")),
        GarbageCategorySpec("プラスチック・容器包装", listOf("容器包装プラスチック", "プラスチック製容器包装", "プラスチック", "容器包装", "プラごみ", "プラ容器")),
        GarbageCategorySpec("ペットボトル", listOf("ペットボトル", "PETボトル")),
        GarbageCategorySpec("缶・びん", listOf("缶・びん", "びん・缶", "空き缶", "空き瓶", "缶", "かん", "びん", "瓶", "ビン")),
        GarbageCategorySpec("古紙・段ボール", listOf("古紙", "段ボール", "ダンボール", "新聞", "雑誌", "雑がみ", "紙パック")),
        GarbageCategorySpec("資源ごみ", listOf("資源ごみ", "資源物", "資源")),
        GarbageCategorySpec("有害・危険ごみ", listOf("有害ごみ", "危険ごみ", "有害・危険", "有害", "危険", "乾電池", "蛍光管", "スプレー缶")),
        GarbageCategorySpec("小型家電", listOf("小型家電", "使用済小型家電")),
        GarbageCategorySpec("粗大ごみ", listOf("粗大ごみ", "粗大", "大型ごみ")),
    )

    private val DISTRICT_REGEX = Regex(
        """([A-Za-z0-9一二三四五東西南北中甲乙]{1,3}地区|[A-Za-z0-9]{1,2}ブロック|[A-Za-z0-9]{1,2}エリア|[\p{IsHan}\p{IsHiragana}\p{IsKatakana}]{1,6}[町区]\d丁目)"""
    )

    private val SYMBOL_LEGEND_REGEX = Regex("""[●○▲△■□★☆◆◇◎]""")

    internal data class ParsedRecurrence(
        val type: RecurrenceType,
        val weekdaysCsv: String = "",
        val nthWeeksCsv: String = "",
        val nthWeekday: String = "",
        val monthParity: String = "",
        val dayOfMonth: Int? = null,
        val confidenceBoost: Float = 0.85f,
        val isAmbiguous: Boolean = false,
        val reason: String = "",
    )

    fun parse(
        pages: List<OcrPageLayout>,
        userTitle: String,
        referenceDate: AppDate = AppDate.today(),
    ): LocalExtractionDraft {
        val allLines = pages.flatMap { it.allLines }.filter { it.text.isNotBlank() }
        val normalizedMap = allLines.associateWith { JapaneseTextNormalizer.normalize(it.text) }
        val refHeight = SpatialLayoutAnalyzer.medianLineHeight(allLines)

        val warnings = mutableListOf<String>()
        val facts = mutableListOf<CandidateFact>()
        val contacts = mutableListOf<CandidateContact>()
        val rules = mutableListOf<CandidateRule>()

        // 1. Detect districts across the document (NEVER silently pick one when multiple exist)
        val districtTokens = allLines.mapNotNull { line ->
            val norm = normalizedMap.getValue(line)
            val m = DISTRICT_REGEX.find(norm) ?: return@mapNotNull null
            line to m.groupValues[1]
        }
        val detectedDistricts = districtTokens.map { it.second }.distinct()
        if (detectedDistricts.size >= 2) {
            warnings.add(
                "複数の地区（${detectedDistricts.joinToString("・")}）が検出されました。勝手に選ばず候補へ地区タグを付けています。確認画面で対象地区を選んでください。"
            )
        }

        // 2. Detect global holiday policy, year-end skip period, and explicit substitute dates
        val globalExceptions = mutableListOf<CandidateException>()
        var globalTimeWindow: ExtractedTimeWindow? = null

        for (line in allLines) {
            val norm = normalizedMap.getValue(line)

            if (globalTimeWindow == null &&
                (norm.contains("まで") || norm.contains("前日夜") || norm.contains("当日夜"))
            ) {
                globalTimeWindow = CommonEntityExtractor.extractTimeWindow(norm)
            }

            if (norm.contains("祝日も収集") || norm.contains("祝日も通常通り")) {
                facts.add(
                    CandidateFact(
                        category = "ごみ分別",
                        itemName = "祝日の収集扱い",
                        value = "祝日も収集あり（要確認）",
                        note = norm,
                        sourcePage = line.pageNumber,
                        highlightBox = line.box,
                        confidence = FactConfidence.fromScore(line.confidence),
                        needsReview = (line.confidence ?: 0.8f) < 0.75f,
                    )
                )
            } else if (norm.contains("祝日は休止") || norm.contains("祝日は休み") || norm.contains("祝日収集なし")) {
                facts.add(
                    CandidateFact(
                        category = "ごみ分別",
                        itemName = "祝日の収集扱い",
                        value = "祝日は収集休止（振替の有無を確認）",
                        note = norm,
                        sourcePage = line.pageNumber,
                        highlightBox = line.box,
                        confidence = FactConfidence.fromScore(line.confidence),
                        needsReview = true,
                    )
                )
            }

            // Year-end / holiday skip ranges (e.g. "12月31日から1月3日は収集なし")
            if (norm.contains("収集なし") || norm.contains("休止") || norm.contains("休み") || norm.contains("収集しません")) {
                val ranges = CommonEntityExtractor.extractDateRanges(norm, referenceDate.year)
                for (range in ranges) {
                    val spanDays = range.start.daysUntil(range.end).toInt()
                    if (spanDays in 0..14) {
                        for (offset in 0..spanDays) {
                            val skipDay = range.start.plusDays(offset)
                            globalExceptions.add(
                                CandidateException(
                                    skipDateIso = skipDay.toIsoString(),
                                    substituteDateIso = null,
                                    reason = "休止期間(${range.rawMatched})",
                                )
                            )
                        }
                        facts.add(
                            CandidateFact(
                                category = "ごみ分別",
                                itemName = "収集休止期間",
                                value = "${range.start.formatShortJapanese()}〜${range.end.formatShortJapanese()}",
                                note = norm,
                                sourcePage = line.pageNumber,
                                highlightBox = line.box,
                                confidence = FactConfidence.fromScore(line.confidence),
                                needsReview = true,
                            )
                        )
                    }
                }
            }

            // Substitute date detection (e.g. "1月4日を1月5日へ振替", "振替日: 1月5日")
            if (norm.contains("振替")) {
                val dates = (CommonEntityExtractor.extractFullDates(norm) +
                    CommonEntityExtractor.extractMonthDayDates(norm, referenceDate.year))
                    .distinctBy { it.date }
                if (dates.size >= 2) {
                    globalExceptions.add(
                        CandidateException(
                            skipDateIso = dates[0].date.toIsoString(),
                            substituteDateIso = dates[1].date.toIsoString(),
                            reason = norm.take(40),
                        )
                    )
                } else if (dates.size == 1) {
                    // Single substitute date mentioned: look spatially right/below for a paired skip date or keep skip=sub with review note
                    val neighborDates = SpatialLayoutAnalyzer.findAssociatedLines(line, allLines, refHeight)
                        .flatMap { m ->
                            val mn = normalizedMap.getValue(m.candidate)
                            CommonEntityExtractor.extractFullDates(mn) +
                                CommonEntityExtractor.extractMonthDayDates(mn, referenceDate.year)
                        }
                        .filter { it.date != dates[0].date }
                    val skipDate = neighborDates.firstOrNull()?.date ?: dates[0].date
                    globalExceptions.add(
                        CandidateException(
                            skipDateIso = skipDate.toIsoString(),
                            substituteDateIso = dates[0].date.toIsoString(),
                            reason = "振替候補(${norm.take(36)}・休止日要確認)",
                        )
                    )
                }
            }
        }

        // 3. Detect annual symbol/color calendar format (honest partial handling!)
        val isAnnualCalendar = detectAnnualSymbolCalendar(allLines, normalizedMap)
        if (isAnnualCalendar) {
            warnings.add(
                "年間カレンダー型（色・記号のみ）の可能性があります。色や記号だけの予定は完全自動判定できないため、読み取れた凡例と日付候補のみ「要確認」として表示しています。手動で補正してください。"
            )
        }

        // 4. Identify category anchor lines and schedule expression lines
        val categoryLines = allLines.mapNotNull { line ->
            val norm = normalizedMap.getValue(line)
            val matchedCategory = findBestCategory(norm) ?: return@mapNotNull null
            line to matchedCategory
        }

        val scheduleLines = allLines.mapNotNull { line ->
            val norm = normalizedMap.getValue(line)
            val parsed = parseRecurrenceExpression(norm) ?: return@mapNotNull null
            line to parsed
        }

        // 5. Pair each category anchor with its spatially closest schedule expression (same line > right same row > below same col > near cell)
        val usedPairs = mutableSetOf<String>()
        for ((catLine, catSpec) in categoryLines) {
            val catNorm = normalizedMap.getValue(catLine)
            val inlineRecurrence = parseRecurrenceExpression(catNorm)
            val districtForCat = resolveDistrictForLine(catLine, districtTokens, refHeight)

            val matchedSchedule: Pair<OcrLineToken, ParsedRecurrence>?
            val spatialScore: Float
            val relationLabel: String

            if (inlineRecurrence != null) {
                matchedSchedule = catLine to inlineRecurrence
                spatialScore = 1.0f
                relationLabel = "同一行内"
            } else {
                val ranked = scheduleLines
                    .filter { (schedLine, _) -> schedLine.pageNumber == catLine.pageNumber }
                    .mapNotNull { (schedLine, parsed) ->
                        val spatial = SpatialLayoutAnalyzer.evaluateRelation(catLine, schedLine, refHeight)
                        if (spatial.score < 0.30f) return@mapNotNull null
                        // If multi-district, penalize matching across a different district column/row
                        val schedDistrict = resolveDistrictForLine(schedLine, districtTokens, refHeight)
                        val districtPenalty = if (districtForCat.isNotEmpty() && schedDistrict.isNotEmpty() && districtForCat != schedDistrict) {
                            0.55f
                        } else {
                            0f
                        }
                        val finalScore = (spatial.score - districtPenalty).coerceAtLeast(0f)
                        Triple(schedLine to parsed, finalScore, spatial.relation)
                    }
                    .filter { it.second >= 0.30f }
                    .sortedByDescending { it.second }

                val best = ranked.firstOrNull()
                if (best != null) {
                    matchedSchedule = best.first
                    spatialScore = best.second
                    relationLabel = when (best.third) {
                        SpatialRelation.RIGHT_SAME_ROW -> "右隣(同一行)"
                        SpatialRelation.BELOW_SAME_COL -> "下側(同一列)"
                        SpatialRelation.NEAR_CELL -> "近傍セル(要確認)"
                        else -> "空間近傍"
                    }
                } else {
                    matchedSchedule = null
                    spatialScore = 0f
                    relationLabel = "日付未対応"
                }
            }

            if (matchedSchedule != null) {
                val (schedLine, parsed) = matchedSchedule
                val combinedNorm = "$catNorm ${normalizedMap.getValue(schedLine)}"
                val localTime = CommonEntityExtractor.extractTimeWindow(combinedNorm) ?: globalTimeWindow
                val resolvedDistrict = districtForCat.ifBlank {
                    resolveDistrictForLine(schedLine, districtTokens, refHeight)
                }

                val pairKey = "${catSpec.canonicalName}|$resolvedDistrict|${parsed.type}|${parsed.weekdaysCsv}|${parsed.nthWeeksCsv}|${parsed.nthWeekday}|${parsed.monthParity}|${parsed.dayOfMonth}"
                if (!usedPairs.add(pairKey)) continue

                val minOcrConf = listOfNotNull(catLine.confidence, schedLine.confidence).minOrNull() ?: 0.8f
                val isLowConfidence = minOcrConf < 0.72f || spatialScore < 0.58f || parsed.isAmbiguous || isAnnualCalendar || detectedDistricts.size >= 2

                val displayName = if (resolvedDistrict.isNotBlank()) {
                    "${catSpec.canonicalName}（$resolvedDistrict）"
                } else {
                    catSpec.canonicalName
                }

                rules.add(
                    CandidateRule(
                        name = displayName,
                        category = RuleCategory.GARBAGE,
                        recurrenceType = parsed.type,
                        weekdaysCsv = parsed.weekdaysCsv,
                        nthWeeksCsv = parsed.nthWeeksCsv,
                        nthWeekday = parsed.nthWeekday,
                        dayOfMonth = parsed.dayOfMonth,
                        timeWindow = localTime?.displayText.orEmpty(),
                        notifyHour = localTime?.suggestedNotifyHour ?: 7,
                        notifyMinute = localTime?.suggestedNotifyMinute ?: 30,
                        notifyDayBefore = localTime?.suggestDayBefore ?: false,
                        sourcePage = catLine.pageNumber,
                        highlightBox = OcrBox.unionAll(listOf(catLine.box, schedLine.box)),
                        districtTag = resolvedDistrict,
                        extractionReason = "$relationLabel・${parsed.reason}",
                        needsReview = isLowConfidence,
                        exceptions = globalExceptions.distinctBy { "${it.skipDateIso}_${it.substituteDateIso}" },
                        monthParity = parsed.monthParity,
                    )
                )
            } else if (isAnnualCalendar || SYMBOL_LEGEND_REGEX.containsMatchIn(catNorm)) {
                // Legend item on an annual calendar: surface as a review-required draft rule rather than dropping silently
                val key = "legend|${catSpec.canonicalName}"
                if (usedPairs.add(key)) {
                    rules.add(
                        CandidateRule(
                            name = catSpec.canonicalName,
                            category = RuleCategory.GARBAGE,
                            recurrenceType = RecurrenceType.WEEKLY,
                            weekdaysCsv = "", // Intentionally blank — never guess color-coded calendar dates
                            timeWindow = globalTimeWindow?.displayText.orEmpty(),
                            sourcePage = catLine.pageNumber,
                            highlightBox = catLine.box,
                            extractionReason = "凡例検出（カレンダー記号・色は手動補正が必要）",
                            needsReview = true,
                        )
                    )
                }
            }
        }

        // 6. Extract contact info (municipal inquiry phone / URL)
        for (line in allLines) {
            val norm = normalizedMap.getValue(line)
            val phones = CommonEntityExtractor.extractPhones(norm)
            val urls = CommonEntityExtractor.extractUrls(norm)
            if (phones.isNotEmpty() || urls.isNotEmpty()) {
                contacts.add(
                    CandidateContact(
                        name = "",
                        role = "ごみ問い合わせ窓口（候補）",
                        phone = phones.firstOrNull().orEmpty(),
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
            warnings.add("ごみ分類と曜日の自動対応付けができませんでした。確認画面で原本上の文字をタップして割り当てるか、手入力してください。")
        }

        return LocalExtractionDraft(
            suggestedTitle = userTitle.ifBlank { "ごみ収集案内（自動候補）" },
            suggestedDocType = DocumentType.GARBAGE_GUIDE,
            facts = facts.distinctBy { "${it.itemName}|${it.value}" },
            contacts = contacts.distinctBy { "${it.phone}|${it.url}" },
            rules = rules,
            detectedDistricts = detectedDistricts,
            warnings = warnings,
            summaryNote = buildSummaryNote("ごみ案内・端末内空間パーサー", rules.size, facts.size, contacts.size, warnings),
        )
    }

    internal fun findBestCategoryName(normalized: String): String? =
        findBestCategory(normalized)?.canonicalName

    private fun findBestCategory(normalized: String): GarbageCategorySpec? {
        // Normalize katakana "ゴミ" to hiragana "ごみ" so inputs like "燃えるゴミ" match cleanly
        val unified = normalized.replace("ゴミ", "ごみ")
        // Prefer longest synonym match so "燃やせないごみ" beats "燃えるごみ" or "容器包装プラスチック" beats "資源"
        var bestSpec: GarbageCategorySpec? = null
        var bestLen = 0
        for (spec in CATEGORY_DICTIONARY) {
            for (syn in spec.synonyms) {
                if (unified.contains(syn) && syn.length > bestLen) {
                    bestSpec = spec
                    bestLen = syn.length
                }
            }
        }
        return bestSpec
    }

    internal fun parseRecurrenceExpression(normalized: String): ParsedRecurrence? {
        val detectedParity = when {
            normalized.contains("奇数月") -> "ODD"
            normalized.contains("偶数月") -> "EVEN"
            else -> ""
        }
        val parityPrefix = when (detectedParity) {
            "ODD" -> "奇数月 "
            "EVEN" -> "偶数月 "
            else -> ""
        }

        // 1. Last weekday: "最終日曜日", "毎月最終金曜", "奇数月の最終木曜"
        val lastMatch = Regex("""(?:毎月|奇数月の?|偶数月の?)?最終([月火水木金土日])(?:曜日|曜)?""").find(normalized)
        if (lastMatch != null) {
            val wd = parseJapaneseWeekdayChar(lastMatch.groupValues[1][0])
            if (wd != null) {
                return ParsedRecurrence(
                    type = RecurrenceType.NTH_WEEKDAY,
                    nthWeeksCsv = "-1",
                    nthWeekday = wd.code,
                    monthParity = detectedParity,
                    reason = "${parityPrefix}最終${wd.shortJa}曜を検出",
                )
            }
        }

        // 2. Nth weekday (supports multiple ordinals like "毎月第1・3金曜日", "第2・第4火曜", "奇数月の第4木曜")
        val nthMatch = Regex("""(?:毎月|奇数月の?|偶数月の?)?第([1-5])(?:[・,、と]第?([1-5]))*([月火水木金土日])(?:曜日|曜)?""").find(normalized)
        if (nthMatch != null) {
            val full = nthMatch.value
            val wdChar = nthMatch.groupValues[3].firstOrNull()
            val wd = wdChar?.let { parseJapaneseWeekdayChar(it) }
            val ordinals = Regex("""[1-5]""").findAll(full).mapNotNull { it.value.toIntOrNull() }.distinct().sorted().toList()
            if (wd != null && ordinals.isNotEmpty()) {
                return ParsedRecurrence(
                    type = RecurrenceType.NTH_WEEKDAY,
                    nthWeeksCsv = ordinals.joinToString(","),
                    nthWeekday = wd.code,
                    monthParity = detectedParity,
                    reason = "${parityPrefix}第${ordinals.joinToString("・")}${wd.shortJa}曜を検出",
                )
            }
        }

        // 3. Monthly day: "毎月15日", "毎月末"
        if (normalized.contains("毎月末")) {
            return ParsedRecurrence(
                type = RecurrenceType.MONTHLY_DAY,
                dayOfMonth = -1,
                reason = "毎月末を検出",
            )
        }
        val monthlyDayMatch = Regex("""毎月(\d{1,2})日""").find(normalized)
        if (monthlyDayMatch != null) {
            val d = monthlyDayMatch.groupValues[1].toIntOrNull()
            if (d != null && d in 1..31) {
                return ParsedRecurrence(
                    type = RecurrenceType.MONTHLY_DAY,
                    dayOfMonth = d,
                    reason = "毎月${d}日を検出",
                )
            }
        }

        // 4. Weekly multi-day: "毎週月・木", "月曜日と木曜日", "週2回(月・木)", "火・金"
        val weekdays = extractWeekdaysFromExpression(normalized)
        if (weekdays.isNotEmpty()) {
            val hasExplicitWeeklyCue = normalized.contains("毎週") ||
                normalized.contains("週") ||
                normalized.contains("曜日") ||
                normalized.contains("曜") ||
                weekdays.size >= 2
            if (hasExplicitWeeklyCue) {
                // Guard against matching a lone "月" from "12月" or "日" from "15日"
                return ParsedRecurrence(
                    type = RecurrenceType.WEEKLY,
                    weekdaysCsv = AppWeekday.toCsv(weekdays),
                    isAmbiguous = !normalized.contains("毎週") && !normalized.contains("曜") && weekdays.size == 1,
                    reason = "毎週(${weekdays.joinToString("・") { it.shortJa }})を検出",
                )
            }
        }

        // 5. "週2回" alone without concrete weekdays -> surface as ambiguous review-required rule
        if (Regex("""週[1-7]回""").containsMatchIn(normalized)) {
            return ParsedRecurrence(
                type = RecurrenceType.WEEKLY,
                weekdaysCsv = "",
                isAmbiguous = true,
                reason = "回数表記のみ（曜日要確認）",
            )
        }

        return null
    }

    private fun extractWeekdaysFromExpression(normalized: String): List<AppWeekday> {
        val found = linkedSetOf<AppWeekday>()
        // Remove date/month/day numbers like "12月31日" or "毎月15日" so "月"/"日" are never mistaken for Mon/Sun
        val cleaned = normalized
            .replace(Regex("""\d{1,4}年"""), " ")
            .replace(Regex("""\d{1,2}月"""), " ")
            .replace(Regex("""\d{1,2}日"""), " ")
            .replace("毎月", " ")
            .replace("前日", " ")
            .replace("当日", " ")
            .replace("祝日", " ")
            .replace("振替日", " ")
            .replace("収集日", " ")

        // Match explicit "月曜日" / "月曜" first, then strip them so "日" in "月曜日と木曜日" is never misparsed as Sunday!
        val explicitWeekdayRegex = Regex("""([月火水木金土日])(?:曜日|曜)""")
        for (m in explicitWeekdayRegex.findAll(cleaned)) {
            parseJapaneseWeekdayChar(m.groupValues[1][0])?.let { found.add(it) }
        }
        val afterExplicit = explicitWeekdayRegex.replace(cleaned, " ")

        // Match "(月)" / "(木)"
        for (m in Regex("""\(([月火水木金土日])\)""").findAll(afterExplicit)) {
            parseJapaneseWeekdayChar(m.groupValues[1][0])?.let { found.add(it) }
        }
        // Match delimited lists after 毎週 / 週N回 or joined by ・ / 、 / と (e.g. "毎週月・木", "火・金", "月と木")
        val listMatch = Regex("""(?:毎週|週\d回[(（]?)?([月火水木金土日])(?:[・,、と]([月火水木金土日]))+""").find(afterExplicit)
        if (listMatch != null) {
            for (ch in listMatch.value) {
                parseJapaneseWeekdayChar(ch)?.let { found.add(it) }
            }
        }
        // Single weekday right after 毎週 (e.g. "毎週火")
        val singleAfterWeekly = Regex("""毎週([月火水木金土日])""").find(afterExplicit)
        if (singleAfterWeekly != null) {
            parseJapaneseWeekdayChar(singleAfterWeekly.groupValues[1][0])?.let { found.add(it) }
        }

        return found.sortedBy { it.isoDayOfWeek }
    }

    private fun parseJapaneseWeekdayChar(ch: Char): AppWeekday? = when (ch) {
        '月' -> AppWeekday.MON
        '火' -> AppWeekday.TUE
        '水' -> AppWeekday.WED
        '木' -> AppWeekday.THU
        '金' -> AppWeekday.FRI
        '土' -> AppWeekday.SAT
        '日' -> AppWeekday.SUN
        else -> null
    }

    private fun resolveDistrictForLine(
        line: OcrLineToken,
        districtTokens: List<Pair<OcrLineToken, String>>,
        refHeight: Float,
    ): String {
        if (districtTokens.size < 2) return districtTokens.firstOrNull()?.second.orEmpty()
        val lineBox = line.box ?: return ""
        // Same-page district header located above or on the same row to the left
        val best = districtTokens
            .filter { (dLine, _) -> dLine.pageNumber == line.pageNumber && dLine.box != null }
            .mapNotNull { (dLine, name) ->
                val dBox = dLine.box!!
                val sameRowLeft = SpatialLayoutAnalyzer.isSameRow(dBox, lineBox, refHeight) && dBox.left <= lineBox.left + 0.02f
                val aboveSameCol = dBox.centerY <= lineBox.centerY + 0.01f && SpatialLayoutAnalyzer.isSameColumn(dBox, lineBox)
                val aboveSection = dBox.bottom <= lineBox.top + refHeight * 0.5f
                val score = when {
                    sameRowLeft -> 1.0f - (lineBox.left - dBox.right).coerceAtLeast(0f)
                    aboveSameCol -> 0.9f - (lineBox.top - dBox.bottom).coerceAtLeast(0f)
                    aboveSection -> 0.5f - (lineBox.top - dBox.bottom).coerceAtLeast(0f) * 0.5f
                    else -> return@mapNotNull null
                }
                name to score
            }
            .maxByOrNull { it.second }
        return best?.first.orEmpty()
    }

    private fun detectAnnualSymbolCalendar(
        lines: List<OcrLineToken>,
        normalizedMap: Map<OcrLineToken, String>,
    ): Boolean {
        val monthHeaders = lines.count { line ->
            Regex("""^\d{1,2}月$""").matches(normalizedMap.getValue(line))
        }
        val symbolLegendLines = lines.count { line ->
            SYMBOL_LEGEND_REGEX.containsMatchIn(normalizedMap.getValue(line))
        }
        val joined = lines.joinToString(" ") { normalizedMap.getValue(it) }
        val hasCalendarCue = joined.contains("年間カレンダー") || joined.contains("収集カレンダー")
        return (monthHeaders >= 4) || (hasCalendarCue && symbolLegendLines >= 2)
    }

    internal fun buildSummaryNote(
        engineLabel: String,
        ruleCount: Int,
        factCount: Int,
        contactCount: Int,
        warnings: List<String>,
    ): String = buildString {
        append("$engineLabel による端末内自動読み取り候補（予定${ruleCount}件・項目${factCount}件・連絡先${contactCount}件）。")
        append("原本とデータは端末内のみに保存されます。")
        if (warnings.isNotEmpty()) {
            append("\n注意: ").append(warnings.joinToString(" / "))
        }
    }
}
