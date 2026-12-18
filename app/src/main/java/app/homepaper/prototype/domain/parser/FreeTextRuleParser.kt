package app.homepaper.prototype.domain.parser

import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import kotlin.math.abs

data class FreeTextParsedLine(
    val lineNumber: Int,
    val sourceText: String,
    val rule: CandidateRule,
    val isAmbiguous: Boolean,
    val note: String,
)

data class FreeTextParsedOverrideLine(
    val lineNumber: Int,
    val sourceText: String,
    val override: CandidateExceptionOverride,
    val note: String,
)

data class FreeTextUnparsedLine(
    val lineNumber: Int,
    val sourceText: String,
    val reason: String,
)

data class FreeTextParseResult(
    val rawText: String,
    val parsedItems: List<FreeTextParsedLine>,
    val ambiguousItems: List<FreeTextParsedLine>,
    val unparsedLines: List<FreeTextUnparsedLine>,
    val contacts: List<CandidateContact>,
    val draft: LocalExtractionDraft,
    val exceptionOverrides: List<FreeTextParsedOverrideLine> = emptyList(),
) {
    val totalRuleCount: Int get() = parsedItems.size + ambiguousItems.size
    val totalOverrideCount: Int get() = exceptionOverrides.size
    val totalCandidateCount: Int get() = totalRuleCount + exceptionOverrides.size
    val hasAnyCandidate: Boolean get() = totalRuleCount > 0 || exceptionOverrides.isNotEmpty() || contacts.isNotEmpty()
}

data class FreeTextExamplePreset(
    val id: String,
    val chipLabel: String,
    val sampleText: String,
)

/**
 * Pure Kotlin, 100% on-device free-text parser for quick Japanese schedule/rule and
 * garbage skip/substitute registration.
 * Reuses existing normalization, garbage recurrence parsing, and entity extractors (no external AI).
 */
object FreeTextRuleParser {

    data class RuleReference(
        val ruleId: Long? = null,
        val draftIndex: Int? = null,
        val entity: ScheduleRuleEntity,
    ) {
        val identityKey: String
            get() = when {
                ruleId != null -> "db:$ruleId"
                draftIndex != null -> "draft:$draftIndex"
                else -> "name:${entity.name}"
            }
    }

    val EXAMPLE_PRESETS: List<FreeTextExamplePreset> = listOf(
        FreeTextExamplePreset(
            id = "burnable",
            chipLabel = "燃えるゴミ（月・木）",
            sampleText = "燃えるゴミは月曜と木曜",
        ),
        FreeTextExamplePreset(
            id = "resource",
            chipLabel = "資源ごみ（第2・第4水曜）",
            sampleText = "資源ごみ 第2・第4水曜",
        ),
        FreeTextExamplePreset(
            id = "bulky_odd",
            chipLabel = "粗大ごみ（奇数月の第4木曜）",
            sampleText = "粗大ごみ 奇数月の第4木曜",
        ),
        FreeTextExamplePreset(
            id = "garbage_skip",
            chipLabel = "休止（12月31日は休止）",
            sampleText = "可燃ごみ 12月31日は休止",
        ),
        FreeTextExamplePreset(
            id = "garbage_substitute",
            chipLabel = "振替（1月5日→1月8日）",
            sampleText = "資源ごみ 1月5日分は1月8日へ変更",
        ),
        FreeTextExamplePreset(
            id = "rent",
            chipLabel = "家賃（毎月27日）",
            sampleText = "家賃 毎月27日",
        ),
        FreeTextExamplePreset(
            id = "renewal",
            chipLabel = "契約更新（日付指定）",
            sampleText = "契約更新 2027年3月31日",
        ),
        FreeTextExamplePreset(
            id = "insurance",
            chipLabel = "火災保険（期限）",
            sampleText = "火災保険 2028/4/1まで",
        ),
        FreeTextExamplePreset(
            id = "multi_line",
            chipLabel = "まとめて入力例",
            sampleText = listOf(
                "燃えるゴミは月曜と木曜 朝8時まで",
                "資源ごみ 第2・第4水曜",
                "家賃 毎月27日",
                "火災保険 2028/4/1まで",
            ).joinToString("\n"),
        ),
    )

    private val ANNUAL_MONTH_DAY_REGEX = Regex("""毎年\s*(\d{1,2})月\s*(\d{1,2})日""")
    private val ANNUAL_MONTH_END_REGEX = Regex("""毎年\s*(\d{1,2})月末""")
    private val LEADING_BULLET_REGEX = Regex("""^\s*(?:[・•\-*●○■□◆◇▶►]|(?:\d{1,2}[.)）]))\s*""")

    private val FULL_DATE_TOKEN_REGEX = Regex(
        """(19[89]\d|20\d{2}|21\d{2})\s*[年/\-.]\s*(\d{1,2})\s*[月/\-.]\s*(\d{1,2})\s*日?"""
    )
    private val MONTH_DAY_TOKEN_REGEX = Regex("""(?<!\d)(\d{1,2})\s*月\s*(\d{1,2})\s*日""")
    private val SLASH_MONTH_DAY_TOKEN_REGEX = Regex("""(?<![\d/])(\d{1,2})/(\d{1,2})(?![\d/])""")

    private val SUBSTITUTE_KEYWORD_REGEX = Regex(
        """(振替|振り替え|振りかえ|ふりかえ|(?:に|へ)\s*(?:変更|移動))"""
    )
    private val SKIP_KEYWORD_REGEX = Regex(
        """(休止|回収なし|収集なし|収集休み|回収休み|収集しません|回収しません|収集しない|回収しない|はお休み|お休み|は休み|休み)"""
    )
    private val RANGE_CONNECTOR_REGEX = Regex("""^\s*(?:から|〜|~|-|−|—|至)\s*$""")
    private val ARROW_CONNECTOR_REGEX = Regex("""^\s*(?:→|->|⇒)\s*$""")

    private val PAYMENT_KEYWORDS = listOf(
        "家賃", "賃料", "管理費", "共益費", "駐車場", "引き落とし", "引落", "振込", "支払",
        "納付", "電気代", "ガス代", "水道代", "通信費", "ネット代", "税", "口座振替", "請求",
    )
    private val RENEWAL_KEYWORDS = listOf(
        "契約更新", "更新", "火災保険", "家財保険", "保険", "満期", "解約", "賃貸", "車検", "免許", "保証",
    )
    private val INSPECTION_KEYWORDS = listOf(
        "点検", "清掃", "メンテナンス", "消毒", "検査", "消防", "排水管", "貯水槽", "立会", "工事",
    )
    private val PROCEDURE_KEYWORDS = listOf(
        "届出", "申請", "手続き", "提出", "返送", "予約", "申込", "回答", "期限", "締切", "〆切",
    )

    private data class RawOverrideCandidate(
        val lineNumber: Int,
        val sourceText: String,
        val override: CandidateExceptionOverride,
    )

    fun parse(
        rawText: String,
        userTitle: String = "",
        referenceDate: AppDate = AppDate.today(),
        existingRules: List<ScheduleRuleEntity> = emptyList(),
        existingExceptions: List<ScheduleExceptionEntity> = emptyList(),
    ): FreeTextParseResult {
        val parsedItems = mutableListOf<FreeTextParsedLine>()
        val ambiguousItems = mutableListOf<FreeTextParsedLine>()
        val unparsedLines = mutableListOf<FreeTextUnparsedLine>()
        val contacts = mutableListOf<CandidateContact>()
        val rawOverrides = mutableListOf<RawOverrideCandidate>()

        val rawLines = rawText.replace("\r\n", "\n").replace("\r", "\n").split("\n")

        rawLines.forEachIndexed { idx, originalLine ->
            val lineNo = idx + 1
            val trimmed = originalLine.trim()
            if (trimmed.isEmpty()) return@forEachIndexed

            val withoutBullet = LEADING_BULLET_REGEX.replace(trimmed, "").trim()
            val normalized = JapaneseTextNormalizer.normalize(withoutBullet)
            if (normalized.isEmpty()) return@forEachIndexed

            // 0. Check skip / substitute lines BEFORE regular ONE_OFF parsing
            val parsedOverride = parseExceptionOverrideLine(
                lineNumber = lineNo,
                sourceText = trimmed,
                normalized = normalized,
                referenceDate = referenceDate,
            )
            if (parsedOverride != null) {
                rawOverrides.add(parsedOverride)
                return@forEachIndexed
            }

            // Also capture standalone phone/email/URL lines as contact candidates if present
            val phones = CommonEntityExtractor.extractPhones(normalized)
            val emails = CommonEntityExtractor.extractEmails(normalized)
            val urls = CommonEntityExtractor.extractUrls(normalized)
            val hasContactInfo = phones.isNotEmpty() || emails.isNotEmpty() || urls.isNotEmpty()

            val lineRuleOutcome = parseSingleLineToRule(
                normalized = normalized,
                referenceDate = referenceDate,
            )

            if (lineRuleOutcome != null) {
                val (rule, isAmbiguous, note) = lineRuleOutcome
                val item = FreeTextParsedLine(
                    lineNumber = lineNo,
                    sourceText = trimmed,
                    rule = rule,
                    isAmbiguous = isAmbiguous,
                    note = note,
                )
                if (isAmbiguous) {
                    ambiguousItems.add(item)
                } else {
                    parsedItems.add(item)
                }
            } else if (hasContactInfo) {
                val contactName = stripContactTokens(normalized, phones, emails, urls)
                contacts.add(
                    CandidateContact(
                        name = contactName.ifBlank { "連絡先（テキスト入力）" },
                        role = "テキスト入力",
                        phone = phones.firstOrNull().orEmpty(),
                        email = emails.firstOrNull().orEmpty(),
                        url = urls.firstOrNull().orEmpty(),
                        note = trimmed.take(80),
                        sourcePage = null,
                        highlightBox = null,
                        needsReview = true,
                    )
                )
            } else {
                unparsedLines.add(
                    FreeTextUnparsedLine(
                        lineNumber = lineNo,
                        sourceText = trimmed,
                        reason = "曜日や日付のパターンが見つかりませんでした（メモ原文には残ります）",
                    )
                )
            }
        }

        val allRules = (parsedItems + ambiguousItems).map { it.rule }

        // Pass 2: Resolve & validate all staged exception overrides against draft + existing rules/exceptions
        val availableRules = buildList {
            allRules.forEachIndexed { idx, candidateRule ->
                add(
                    RuleReference(
                        ruleId = null,
                        draftIndex = idx,
                        entity = candidateRuleToEntity(candidateRule),
                    )
                )
            }
            existingRules.forEach { existing ->
                add(
                    RuleReference(
                        ruleId = existing.id,
                        draftIndex = null,
                        entity = existing,
                    )
                )
            }
        }

        val validatedOverrides = validateExceptionOverrides(
            overrides = rawOverrides.map { it.override },
            availableRules = availableRules,
            existingExceptions = existingExceptions,
        )
        val parsedOverrideLines = rawOverrides.mapIndexed { idx, raw ->
            val validated = validatedOverrides[idx]
            FreeTextParsedOverrideLine(
                lineNumber = raw.lineNumber,
                sourceText = raw.sourceText,
                override = validated,
                note = buildOverrideSummaryNote(validated),
            )
        }

        val inferredDocType = inferDocumentType(allRules, validatedOverrides)
        val suggestedTitle = userTitle.trim().ifBlank {
            buildDefaultTitle(allRules, validatedOverrides, inferredDocType)
        }

        val reviewOverrideCount = validatedOverrides.count { it.needsReview }
        val warnings = mutableListOf<String>()
        if (ambiguousItems.isNotEmpty() || reviewOverrideCount > 0) {
            val totalNeedReview = ambiguousItems.size + reviewOverrideCount
            warnings.add("要確認の項目が ${totalNeedReview} 件あります。確認画面で内容を見直してから登録してください。")
        }
        if (unparsedLines.isNotEmpty()) {
            warnings.add("予定として解釈できなかった行が ${unparsedLines.size} 件あります（原文テキストとして書類に保存されます）。")
        }

        val summaryNote = buildString {
            append("テキスト入力から端末内アルゴリズムで整形（予定 ${allRules.size}件")
            if (validatedOverrides.isNotEmpty()) append("・休止/振替 ${validatedOverrides.size}件")
            if (ambiguousItems.isNotEmpty() || reviewOverrideCount > 0) {
                append("・うち要確認 ${ambiguousItems.size + reviewOverrideCount}件")
            }
            if (contacts.isNotEmpty()) append("・連絡先 ${contacts.size}件")
            if (unparsedLines.isNotEmpty()) append("・未解釈 ${unparsedLines.size}行")
            append("）。")
            if (warnings.isNotEmpty()) {
                append("\n").append(warnings.joinToString("\n"))
            }
        }

        val draft = LocalExtractionDraft(
            suggestedTitle = suggestedTitle,
            suggestedDocType = inferredDocType,
            facts = emptyList(),
            contacts = contacts.distinctBy { "${it.phone}|${it.email}|${it.url}" },
            rules = allRules,
            exceptionOverrides = validatedOverrides,
            detectedDistricts = emptyList(),
            warnings = warnings,
            summaryNote = summaryNote,
        )

        return FreeTextParseResult(
            rawText = rawText,
            parsedItems = parsedItems,
            ambiguousItems = ambiguousItems,
            unparsedLines = unparsedLines,
            contacts = contacts,
            draft = draft,
            exceptionOverrides = parsedOverrideLines,
        )
    }

    // -------------------------------------------------------------------------
    // Exception Override (Skip / Period Skip / Substitute) Parsing & Validation
    // -------------------------------------------------------------------------

    private data class RawDateToken(
        val year: Int?,
        val month: Int,
        val day: Int,
        val rawText: String,
        val range: IntRange,
    )

    private fun extractRawDateTokens(normalized: String): List<RawDateToken> {
        val fullMatches = FULL_DATE_TOKEN_REGEX.findAll(normalized).toList()
        val tokens = mutableListOf<RawDateToken>()
        val occupiedRanges = mutableListOf<IntRange>()

        for (m in fullMatches) {
            val y = m.groupValues[1].toIntOrNull() ?: continue
            val mo = m.groupValues[2].toIntOrNull() ?: continue
            val d = m.groupValues[3].toIntOrNull() ?: continue
            occupiedRanges.add(m.range)
            tokens.add(RawDateToken(year = y, month = mo, day = d, rawText = m.value, range = m.range))
        }

        fun overlapsOccupied(range: IntRange): Boolean =
            occupiedRanges.any { it.first <= range.last && range.first <= it.last }

        for (m in MONTH_DAY_TOKEN_REGEX.findAll(normalized)) {
            if (overlapsOccupied(m.range)) continue
            val mo = m.groupValues[1].toIntOrNull() ?: continue
            val d = m.groupValues[2].toIntOrNull() ?: continue
            occupiedRanges.add(m.range)
            tokens.add(RawDateToken(year = null, month = mo, day = d, rawText = m.value, range = m.range))
        }

        for (m in SLASH_MONTH_DAY_TOKEN_REGEX.findAll(normalized)) {
            if (overlapsOccupied(m.range)) continue
            val mo = m.groupValues[1].toIntOrNull() ?: continue
            val d = m.groupValues[2].toIntOrNull() ?: continue
            occupiedRanges.add(m.range)
            tokens.add(RawDateToken(year = null, month = mo, day = d, rawText = m.value, range = m.range))
        }

        return tokens.sortedBy { it.range.first }
    }

    private fun resolveMonthDayWithOneOffRule(
        month: Int,
        day: Int,
        referenceDate: AppDate,
    ): AppDate? {
        val sameYear = CommonEntityExtractor.validateDate(referenceDate.year, month, day)
        if (sameYear != null) {
            return if (sameYear < referenceDate) {
                CommonEntityExtractor.validateDate(referenceDate.year + 1, month, day) ?: sameYear
            } else {
                sameYear
            }
        }
        // Handle Feb 29 when target year is a leap year
        return CommonEntityExtractor.validateDate(referenceDate.year + 1, month, day)
    }

    private fun resolveTokenWithOneOffRule(
        token: RawDateToken,
        referenceDate: AppDate,
    ): AppDate? = if (token.year != null) {
        CommonEntityExtractor.validateDate(token.year, token.month, token.day)
    } else {
        resolveMonthDayWithOneOffRule(token.month, token.day, referenceDate)
    }

    private fun resolveSubstituteDateNear(
        token: RawDateToken,
        skipDate: AppDate,
    ): AppDate? {
        if (token.year != null) {
            return CommonEntityExtractor.validateDate(token.year, token.month, token.day)
        }
        val candidates = listOf(skipDate.year - 1, skipDate.year, skipDate.year + 1).mapNotNull { yr ->
            CommonEntityExtractor.validateDate(yr, token.month, token.day)
        }
        return candidates.minWithOrNull(
            compareBy<AppDate> { abs(skipDate.daysUntil(it)) }
                .thenBy { if (it >= skipDate) 0 else 1 }
        )
    }

    private fun parseExceptionOverrideLine(
        lineNumber: Int,
        sourceText: String,
        normalized: String,
        referenceDate: AppDate,
    ): RawOverrideCandidate? {
        val tokens = extractRawDateTokens(normalized)
        val hasSubstituteCue = SUBSTITUTE_KEYWORD_REGEX.containsMatchIn(normalized)
        val hasSkipCue = SKIP_KEYWORD_REGEX.containsMatchIn(normalized)
        val hasArrowBetweenDates = tokens.size >= 2 && ARROW_CONNECTOR_REGEX.matches(
            normalized.substring(tokens[0].range.last + 1, tokens[1].range.first)
        )

        if (!hasSubstituteCue && !hasSkipCue && !hasArrowBetweenDates) return null
        if (tokens.isEmpty()) return null

        val overrideId = "ov_line_${lineNumber}_${sourceText.hashCode()}"
        val categoryLabel = extractExceptionCategoryLabel(normalized, tokens)

        if (hasSubstituteCue || hasArrowBetweenDates) {
            if (tokens.size < 2) {
                val singleDate = resolveTokenWithOneOffRule(tokens[0], referenceDate)
                val iso = singleDate?.toIsoString().orEmpty()
                return RawOverrideCandidate(
                    lineNumber = lineNumber,
                    sourceText = sourceText,
                    override = CandidateExceptionOverride(
                        id = overrideId,
                        categoryLabel = categoryLabel,
                        sourceText = sourceText,
                        startDateIso = iso,
                        substituteDateIso = iso,
                        reason = "振替（日付不足）",
                        needsReview = true,
                        hardBlocker = true,
                        validationMessage = "振替元の日付と振替先の日付の両方を書いてください。",
                    ),
                )
            }

            val firstTok = tokens[0]
            val secondTok = tokens[1]
            val skipDate = resolveTokenWithOneOffRule(firstTok, referenceDate)
            val subDate = if (skipDate != null) {
                resolveSubstituteDateNear(secondTok, skipDate)
            } else {
                resolveTokenWithOneOffRule(secondTok, referenceDate)
            }

            if (skipDate == null || subDate == null) {
                val badMsg = buildString {
                    if (skipDate == null) append("${firstTok.rawText} は存在しない日付です。")
                    if (subDate == null) {
                        if (isNotEmpty()) append(" ")
                        append("${secondTok.rawText} は存在しない日付です。")
                    }
                }
                return RawOverrideCandidate(
                    lineNumber = lineNumber,
                    sourceText = sourceText,
                    override = CandidateExceptionOverride(
                        id = overrideId,
                        categoryLabel = categoryLabel,
                        sourceText = sourceText,
                        startDateIso = skipDate?.toIsoString().orEmpty(),
                        substituteDateIso = subDate?.toIsoString() ?: "",
                        reason = "振替（日付確認が必要）",
                        needsReview = true,
                        hardBlocker = true,
                        validationMessage = badMsg,
                    ),
                )
            }

            val extraDatesWarning = if (tokens.size >= 3) {
                "1行に3つ以上の日付が含まれているため内容を確認してください。"
            } else {
                ""
            }

            return RawOverrideCandidate(
                lineNumber = lineNumber,
                sourceText = sourceText,
                override = CandidateExceptionOverride(
                    id = overrideId,
                    categoryLabel = categoryLabel,
                    sourceText = sourceText,
                    startDateIso = skipDate.toIsoString(),
                    endDateIso = null,
                    substituteDateIso = subDate.toIsoString(),
                    reason = "${skipDate.formatShortJapanese()}→${subDate.formatShortJapanese()} 振替（テキスト登録）",
                    needsReview = extraDatesWarning.isNotEmpty(),
                    hardBlocker = false,
                    validationMessage = extraDatesWarning,
                ),
            )
        }

        // Skip path (period or single-day)
        if (tokens.size >= 2) {
            val firstTok = tokens[0]
            val secondTok = tokens[1]
            val between = normalized.substring(firstTok.range.last + 1, secondTok.range.first)
            val isExplicitRange = RANGE_CONNECTOR_REGEX.matches(between) ||
                normalized.substring(secondTok.range.first).contains("まで")

            if (isExplicitRange) {
                val startDate = resolveTokenWithOneOffRule(firstTok, referenceDate)
                var endDate: AppDate? = null
                var invalidOrderMsg = ""

                if (startDate != null) {
                    if (firstTok.year != null && secondTok.year != null) {
                        endDate = CommonEntityExtractor.validateDate(secondTok.year, secondTok.month, secondTok.day)
                        if (endDate != null && endDate < startDate) {
                            invalidOrderMsg = "日付の順序がおかしいです（終了日が開始日より前になっています）。"
                        }
                    } else if (firstTok.year == null && secondTok.year == null) {
                        val sameYearEnd = CommonEntityExtractor.validateDate(startDate.year, secondTok.month, secondTok.day)
                        if (sameYearEnd != null && sameYearEnd >= startDate) {
                            endDate = sameYearEnd
                        } else if (firstTok.month >= 11 && secondTok.month <= 2) {
                            // Standard New-Year cross-year range (e.g. 12月31日から1月3日まで休止)
                            val nextYearEnd = CommonEntityExtractor.validateDate(startDate.year + 1, secondTok.month, secondTok.day)
                            if (nextYearEnd != null && startDate.daysUntil(nextYearEnd) <= 60) {
                                endDate = nextYearEnd
                            } else {
                                endDate = sameYearEnd
                                invalidOrderMsg = "日付の順序がおかしいです（終了日が開始日より前になっています）。"
                            }
                        } else {
                            endDate = sameYearEnd
                            invalidOrderMsg = "日付の順序がおかしいです（終了日が開始日より前になっています）。"
                        }
                    } else {
                        val explicitYear = firstTok.year ?: secondTok.year ?: referenceDate.year
                        val sResolved = startDate
                        val candidateEnd = if (secondTok.year != null) {
                            CommonEntityExtractor.validateDate(secondTok.year, secondTok.month, secondTok.day)
                        } else {
                            val sameY = CommonEntityExtractor.validateDate(explicitYear, secondTok.month, secondTok.day)
                            if (sameY != null && sameY >= sResolved) {
                                sameY
                            } else if (firstTok.month >= 11 && secondTok.month <= 2) {
                                CommonEntityExtractor.validateDate(explicitYear + 1, secondTok.month, secondTok.day)
                            } else {
                                sameY
                            }
                        }
                        endDate = candidateEnd
                        if (endDate != null && endDate < sResolved) {
                            invalidOrderMsg = "日付の順序がおかしいです（終了日が開始日より前になっています）。"
                        }
                    }
                }

                if (startDate == null || endDate == null) {
                    val badMsg = buildString {
                        if (startDate == null) append("${firstTok.rawText} は存在しない日付です。")
                        if (endDate == null) {
                            if (isNotEmpty()) append(" ")
                            append("${secondTok.rawText} は存在しない日付です。")
                        }
                    }
                    return RawOverrideCandidate(
                        lineNumber = lineNumber,
                        sourceText = sourceText,
                        override = CandidateExceptionOverride(
                            id = overrideId,
                            categoryLabel = categoryLabel,
                            sourceText = sourceText,
                            startDateIso = startDate?.toIsoString().orEmpty(),
                            endDateIso = endDate?.toIsoString(),
                            substituteDateIso = null,
                            reason = "休止期間（日付確認が必要）",
                            needsReview = true,
                            hardBlocker = true,
                            validationMessage = badMsg,
                        ),
                    )
                }

                return RawOverrideCandidate(
                    lineNumber = lineNumber,
                    sourceText = sourceText,
                    override = CandidateExceptionOverride(
                        id = overrideId,
                        categoryLabel = categoryLabel,
                        sourceText = sourceText,
                        startDateIso = startDate.toIsoString(),
                        endDateIso = endDate.toIsoString(),
                        substituteDateIso = null,
                        reason = "休止期間(${startDate.toIsoString()}〜${endDate.toIsoString()})",
                        needsReview = invalidOrderMsg.isNotEmpty(),
                        hardBlocker = invalidOrderMsg.isNotEmpty(),
                        validationMessage = invalidOrderMsg,
                    ),
                )
            }
        }

        // Single-day skip
        val firstTok = tokens[0]
        val skipDate = resolveTokenWithOneOffRule(firstTok, referenceDate)
        if (skipDate == null) {
            return RawOverrideCandidate(
                lineNumber = lineNumber,
                sourceText = sourceText,
                override = CandidateExceptionOverride(
                    id = overrideId,
                    categoryLabel = categoryLabel,
                    sourceText = sourceText,
                    startDateIso = "",
                    endDateIso = null,
                    substituteDateIso = null,
                    reason = "休止（日付確認が必要）",
                    needsReview = true,
                    hardBlocker = true,
                    validationMessage = "${firstTok.rawText} は存在しない日付です。",
                ),
            )
        }
        val extraWarning = if (tokens.size >= 2) {
            "複数の日付が含まれています。休止期間の場合は「〜から〜まで」と書いてください。"
        } else {
            ""
        }
        return RawOverrideCandidate(
            lineNumber = lineNumber,
            sourceText = sourceText,
            override = CandidateExceptionOverride(
                id = overrideId,
                categoryLabel = categoryLabel,
                sourceText = sourceText,
                startDateIso = skipDate.toIsoString(),
                endDateIso = null,
                substituteDateIso = null,
                reason = "${skipDate.formatShortJapanese()} 休止（テキスト登録）",
                needsReview = extraWarning.isNotEmpty(),
                hardBlocker = false,
                validationMessage = extraWarning,
            ),
        )
    }

    private fun extractExceptionCategoryLabel(
        normalized: String,
        tokens: List<RawDateToken>,
    ): String {
        val rawPrefix = normalized.substring(0, tokens.first().range.first)
        val cleanedPrefix = cleanExceptionCategoryText(rawPrefix)
        if (cleanedPrefix.isNotBlank()) return cleanedPrefix

        // Fallback if category appeared after dates (e.g. "12月31日は可燃ごみが休止")
        var stripped = normalized
        tokens.sortedByDescending { it.range.first }.forEach { tok ->
            stripped = stripped.removeRange(tok.range)
        }
        stripped = stripped
            .replace(SUBSTITUTE_KEYWORD_REGEX, " ")
            .replace(SKIP_KEYWORD_REGEX, " ")
            .replace(Regex("""(?:から|まで|分は|分|を|は|が|の|へ|に|で|→|->)"""), " ")
        return cleanExceptionCategoryText(stripped)
    }

    private fun cleanExceptionCategoryText(raw: String): String {
        var work = raw
            .replace(Regex("""^[:：\s、,・]+"""), "")
            .replace(Regex("""[:：\s、,]+$"""), "")
            .trim()
        work = work.replace(Regex("""(?:について|分は|分の|[はがをのへにとで])+$"""), "").trim()
        work = work.replace(Regex("""[:：\s、,]+$"""), "").trim()
        return work.take(32)
    }

    fun normalizeCategoryKey(label: String): String =
        JapaneseTextNormalizer.normalize(label)
            .replace("ゴミ", "ごみ")
            .lowercase()
            .replace(Regex("""[・/／\s\(\)（）\-−—]"""), "")

    private sealed class TargetResolution {
        data class Resolved(val ref: RuleReference) : TargetResolution()
        data class Ambiguous(val candidates: List<RuleReference>) : TargetResolution()
        data object Missing : TargetResolution()
    }

    private fun resolveTargetRule(
        override: CandidateExceptionOverride,
        availableRules: List<RuleReference>,
    ): TargetResolution {
        if (override.targetRuleId != null) {
            availableRules.firstOrNull { it.ruleId == override.targetRuleId }?.let {
                return TargetResolution.Resolved(it)
            }
        }
        if (override.targetDraftRuleIndex != null) {
            availableRules.firstOrNull { it.draftIndex == override.targetDraftRuleIndex }?.let {
                return TargetResolution.Resolved(it)
            }
        }

        val label = override.categoryLabel.trim()
        if (label.isBlank()) return TargetResolution.Missing

        val labelKey = normalizeCategoryKey(label)
        val draftRules = availableRules.filter { it.draftIndex != null }
        val dbRules = availableRules.filter { it.ruleId != null }

        // Tier 1: Exact normalized match (draft first, then existing Room rules)
        val exactDraft = draftRules.filter { normalizeCategoryKey(it.entity.name) == labelKey }
        if (exactDraft.size == 1) return TargetResolution.Resolved(exactDraft.first())
        if (exactDraft.size > 1) return TargetResolution.Ambiguous(exactDraft)

        val exactDb = dbRules.filter { normalizeCategoryKey(it.entity.name) == labelKey }
        if (exactDb.size == 1) return TargetResolution.Resolved(exactDb.first())
        if (exactDb.size > 1) return TargetResolution.Ambiguous(exactDb)

        // Tier 2: Rule name starts with / strips district suffix (e.g. "燃えるごみ（A地区）")
        fun baseNameKey(ruleName: String): String =
            normalizeCategoryKey(ruleName.replace(Regex("""[（(][^）)]*[）)]"""), ""))

        val baseMatches = availableRules.filter { baseNameKey(it.entity.name) == labelKey && labelKey.isNotEmpty() }
        if (baseMatches.size == 1) return TargetResolution.Resolved(baseMatches.first())
        if (baseMatches.size > 1) {
            // Prefer draft if there is 1 draft and 1 existing with same base
            val baseDraft = baseMatches.filter { it.draftIndex != null }
            if (baseDraft.size == 1) return TargetResolution.Resolved(baseDraft.first())
            return TargetResolution.Ambiguous(baseMatches)
        }

        // Tier 3: Canonical garbage category match (e.g. "可燃ごみ" <-> "燃えるごみ")
        val canonical = GarbageGuideParser.findBestCategoryName(JapaneseTextNormalizer.normalize(label))
        if (canonical != null) {
            val canonicalMatches = availableRules.filter { ref ->
                val ruleNorm = JapaneseTextNormalizer.normalize(ref.entity.name)
                GarbageGuideParser.findBestCategoryName(ruleNorm) == canonical
            }
            if (canonicalMatches.size == 1) return TargetResolution.Resolved(canonicalMatches.first())
            if (canonicalMatches.size > 1) {
                val canonicalDraft = canonicalMatches.filter { it.draftIndex != null }
                if (canonicalDraft.size == 1) return TargetResolution.Resolved(canonicalDraft.first())
                return TargetResolution.Ambiguous(canonicalMatches)
            }
        }

        return TargetResolution.Missing
    }

    /**
     * Evaluates all 5 required review/blocker conditions across [overrides] consistently
     * for initial text parsing AND live edits in "確かめる":
     * 1. Category / target rule cannot be resolved (or is ambiguous)
     * 2. Original date does not match target rule's normal recurrence (or no regular day in period skip)
     * 3. Substitute date == original date
     * 4. Invalid date order (period end < start or suspiciously far substitute gap)
     * 5. Conflicting override for same category/rule & same date (in-list or existing Room exceptions)
     */
    fun validateExceptionOverrides(
        overrides: List<CandidateExceptionOverride>,
        availableRules: List<RuleReference>,
        existingExceptions: List<ScheduleExceptionEntity> = emptyList(),
    ): List<CandidateExceptionOverride> {
        if (overrides.isEmpty()) return emptyList()

        val resolutions = overrides.map { resolveTargetRule(it, availableRules) }

        // Precompute expanded covered days per override for same-list contradiction checks
        val coveredDaysPerIndex: List<List<String>> = overrides.map { ov ->
            expandCoveredDateIsos(ov)
        }

        return overrides.mapIndexed { index, ov ->
            val resolution = resolutions[index]
            val resolvedRef = (resolution as? TargetResolution.Resolved)?.ref
            val issues = mutableListOf<String>()
            var hardBlocker = false

            // Preserve explicit parse-time hard message if startDateIso wasn't resolvable at all
            val startDate = AppDate.parseIso(ov.startDateIso)
            val endDate = ov.endDateIso?.takeIf { it.isNotBlank() }?.let { AppDate.parseIso(it) }
            val subDate = ov.substituteDateIso?.takeIf { it.isNotBlank() }?.let { AppDate.parseIso(it) }

            // 3 & 4: Date validity & order
            if (startDate == null) {
                issues.add(
                    ov.validationMessage.takeIf { it.isNotBlank() }
                        ?: "元の日付が正しく読み取れませんでした。"
                )
                hardBlocker = true
            } else if (ov.isSubstitute) {
                if (subDate == null) {
                    issues.add(
                        ov.validationMessage.takeIf { it.isNotBlank() }
                            ?: "振替先の日付が正しくありません。"
                    )
                    hardBlocker = true
                } else if (subDate == startDate) {
                    issues.add("振替先の日付が元の日と同じです（${startDate.formatShortJapanese()}）。")
                    hardBlocker = true
                } else {
                    val gap = startDate.daysUntil(subDate)
                    if (gap < -14 || gap > 45) {
                        issues.add(
                            "元の日(${startDate.formatShortJapanese()})と振替先(${subDate.formatShortJapanese()})の日付の差が大きいため、年や日付の順序を確認してください。"
                        )
                    }
                }
            } else if (!ov.endDateIso.isNullOrBlank()) {
                if (endDate == null) {
                    issues.add(
                        ov.validationMessage.takeIf { it.isNotBlank() }
                            ?: "休止期間の終了日が正しくありません。"
                    )
                    hardBlocker = true
                } else if (endDate < startDate) {
                    issues.add("日付の順序がおかしいです（終了日が開始日より前になっています）。")
                    hardBlocker = true
                } else if (startDate.daysUntil(endDate) > 60) {
                    issues.add("休止期間が60日を超えているため確認してください。")
                }
            }

            // Preserve multi-date ambiguity warning from initial parse if still applicable
            if (ov.validationMessage.contains("3つ以上") || ov.validationMessage.contains("複数の日付")) {
                issues.add(ov.validationMessage)
            }

            // 1: Category & target rule resolution
            when (resolution) {
                TargetResolution.Missing -> {
                    if (ov.categoryLabel.isBlank()) {
                        issues.add("分類が特定できません（例：可燃ごみ 12月31日は休止）。「修正」から分類と対象予定を選んでください。")
                    } else {
                        issues.add("「${ov.categoryLabel}」に一致する予定が見つかりません。「修正」から対象予定を選ぶか、先に予定を登録してください。")
                    }
                    hardBlocker = true
                }
                is TargetResolution.Ambiguous -> {
                    val names = resolution.candidates.map { it.entity.name }.distinct().take(3).joinToString("・")
                    issues.add("「${ov.categoryLabel}」に一致する予定候補が複数あります（$names）。「修正」から1つに絞ってください。")
                    hardBlocker = true
                }
                is TargetResolution.Resolved -> {
                    // 2: Does original date (or any date in period skip) match normal recurrence?
                    val ruleEntity = resolution.ref.entity
                    val recType = RecurrenceType.fromNameOrDefault(ruleEntity.recurrenceType)
                    val incompleteRecurrence =
                        (recType == RecurrenceType.WEEKLY && ruleEntity.weekdaysCsv.isBlank()) ||
                            (recType == RecurrenceType.NTH_WEEKDAY && (ruleEntity.nthWeekday.isBlank() || ruleEntity.nthWeeksCsv.isBlank()))

                    if (incompleteRecurrence) {
                        issues.add("対象予定「${ruleEntity.name}」の曜日が未確定のため、通常の回収日と一致するか確認できません。")
                    } else if (startDate != null && !hardBlocker) {
                        if (!ov.isSubstitute && endDate != null && endDate >= startDate && startDate.daysUntil(endDate) <= 60) {
                            val span = startDate.daysUntil(endDate).toInt()
                            val anyMatch = (0..span).any { offset ->
                                ScheduleDateCalculator.matchesBaseRecurrence(ruleEntity, startDate.plusDays(offset))
                            }
                            if (!anyMatch) {
                                issues.add(
                                    "休止期間(${startDate.formatShortJapanese()}〜${endDate.formatShortJapanese()})内に「${ruleEntity.name}」の通常回収日（${ScheduleDateCalculator.describeRecurrence(ruleEntity)}）が含まれていません。"
                                )
                            }
                        } else if (ov.endDateIso.isNullOrBlank()) {
                            if (!ScheduleDateCalculator.matchesBaseRecurrence(ruleEntity, startDate)) {
                                issues.add(
                                    "元の日(${startDate.formatShortJapanese()})は「${ruleEntity.name}」の通常回収日（${ScheduleDateCalculator.describeRecurrence(ruleEntity)}）と合いません。"
                                )
                            }
                        }
                    }
                }
            }

            // 5a: Conflicting or duplicate override within the same list
            val myRuleKey = resolvedRef?.identityKey ?: "label:${normalizeCategoryKey(ov.categoryLabel)}"
            val myDays = coveredDaysPerIndex[index].toSet()
            if (myDays.isNotEmpty()) {
                for (otherIdx in overrides.indices) {
                    if (otherIdx == index) continue
                    val otherRef = (resolutions[otherIdx] as? TargetResolution.Resolved)?.ref
                    val otherKey = otherRef?.identityKey ?: "label:${normalizeCategoryKey(overrides[otherIdx].categoryLabel)}"
                    if (otherKey != myRuleKey) continue
                    val overlap = coveredDaysPerIndex[otherIdx].firstOrNull { it in myDays } ?: continue
                    val mySub = ov.substituteDateIso.orEmpty()
                    val otherSub = overrides[otherIdx].substituteDateIso.orEmpty()
                    val shortOverlap = AppDate.parseIso(overlap)?.formatShortJapanese() ?: overlap
                    if (mySub != otherSub) {
                        issues.add("同じ分類・同じ日($shortOverlap)に矛盾する上書き（休止と振替、または異なる振替先）が重複しています。")
                        hardBlocker = true
                    } else {
                        issues.add("同じ分類・同じ日($shortOverlap)の上書きが重複しています。")
                    }
                }
            }

            // 5b: Conflicting or duplicate override against existing Room ScheduleExceptionEntity
            val dbRuleId = resolvedRef?.ruleId
            if (dbRuleId != null && myDays.isNotEmpty()) {
                val dbExceptionsForRule = existingExceptions.filter { it.ruleId == dbRuleId }
                for (dayIso in myDays) {
                    val existing = dbExceptionsForRule.firstOrNull { it.skipDateIso == dayIso } ?: continue
                    val mySub = ov.substituteDateIso.orEmpty()
                    val dbSub = existing.substituteDateIso.orEmpty()
                    val shortDay = AppDate.parseIso(dayIso)?.formatShortJapanese() ?: dayIso
                    if (mySub != dbSub) {
                        val existingDesc = if (dbSub.isEmpty()) "休止" else "${AppDate.parseIso(dbSub)?.formatShortJapanese() ?: dbSub}へ振替"
                        issues.add("登録済みの設定（$shortDay: $existingDesc）と矛盾する上書きです。「採用」で上書き更新、または「修正」「削除」してください。")
                    } else {
                        issues.add("同じ内容（$shortDay）が既に登録されています。")
                    }
                }
            }

            val distinctIssues = issues.distinct()
            val message = distinctIssues.joinToString("\n")
            val stillNeedsReview = when {
                hardBlocker -> true
                distinctIssues.isEmpty() -> false
                ov.userAdopted -> false
                else -> true
            }

            ov.copy(
                targetRuleId = resolvedRef?.ruleId,
                targetDraftRuleIndex = resolvedRef?.draftIndex,
                targetRuleName = resolvedRef?.entity?.name.orEmpty(),
                needsReview = stillNeedsReview,
                hardBlocker = hardBlocker,
                validationMessage = message,
                userAdopted = if (hardBlocker) false else ov.userAdopted,
            )
        }
    }

    private fun expandCoveredDateIsos(ov: CandidateExceptionOverride): List<String> {
        val start = AppDate.parseIso(ov.startDateIso) ?: return emptyList()
        if (!ov.isSubstitute && !ov.endDateIso.isNullOrBlank()) {
            val end = AppDate.parseIso(ov.endDateIso) ?: return listOf(start.toIsoString())
            if (end < start) return emptyList()
            val span = start.daysUntil(end).toInt().coerceAtMost(60)
            return (0..span).map { offset -> start.plusDays(offset).toIsoString() }
        }
        return listOf(start.toIsoString())
    }

    private fun buildOverrideSummaryNote(ov: CandidateExceptionOverride): String {
        val kind = when {
            ov.isSubstitute -> "振替"
            ov.isPeriodSkip -> "期間休止"
            else -> "休止"
        }
        val base = if (ov.targetRuleName.isNotBlank()) {
            "$kind（対象: ${ov.targetRuleName}）"
        } else {
            "$kind（要確認）"
        }
        return if (ov.needsReview && ov.validationMessage.isNotBlank()) {
            "$base / ${ov.validationMessage.lineSequence().firstOrNull().orEmpty()}"
        } else {
            base
        }
    }

    private fun candidateRuleToEntity(rule: CandidateRule): ScheduleRuleEntity =
        ScheduleRuleEntity(
            name = rule.name,
            category = rule.category.name,
            recurrenceType = rule.recurrenceType.name,
            weekdaysCsv = rule.weekdaysCsv,
            nthWeeksCsv = rule.nthWeeksCsv,
            nthWeekday = rule.nthWeekday,
            monthParity = rule.monthParity,
            monthOfYear = rule.monthOfYear,
            dayOfMonth = rule.dayOfMonth,
            oneOffDateIso = rule.oneOffDateIso,
        )

    // -------------------------------------------------------------------------
    // Regular Rule Line Parsing
    // -------------------------------------------------------------------------

    private data class SingleLineRuleMatch(
        val rule: CandidateRule,
        val isAmbiguous: Boolean,
        val note: String,
    )

    private fun parseSingleLineToRule(
        normalized: String,
        referenceDate: AppDate,
    ): SingleLineRuleMatch? {
        val timeWindow = CommonEntityExtractor.extractTimeWindow(normalized)
        val matchedGarbageCategory = GarbageGuideParser.findBestCategoryName(normalized)

        // 1. Annual pattern: "毎年5月31日", "毎年3月末"
        val annualEnd = ANNUAL_MONTH_END_REGEX.find(normalized)
        if (annualEnd != null) {
            val month = annualEnd.groupValues[1].toIntOrNull()
            if (month != null && month in 1..12) {
                val title = extractCleanTitle(
                    normalized = normalized,
                    matchedGarbageCategory = matchedGarbageCategory,
                    patternsToStrip = listOf(annualEnd.value, timeWindow?.displayText.orEmpty()),
                )
                val category = inferRuleCategory(normalized, matchedGarbageCategory, RecurrenceType.ANNUAL)
                val isAmbiguous = title.isBlank()
                val rule = CandidateRule(
                    name = title,
                    category = category,
                    recurrenceType = RecurrenceType.ANNUAL,
                    monthOfYear = month,
                    dayOfMonth = -1,
                    timeWindow = timeWindow?.displayText.orEmpty(),
                    notifyHour = timeWindow?.suggestedNotifyHour ?: defaultNotifyHour(category),
                    notifyMinute = timeWindow?.suggestedNotifyMinute ?: defaultNotifyMinute(category),
                    notifyDayBefore = timeWindow?.suggestDayBefore ?: defaultDayBefore(category),
                    sourcePage = null,
                    extractionReason = if (isAmbiguous) "毎年${month}月末を検出（名称要確認）" else "毎年${month}月末を検出",
                    needsReview = isAmbiguous,
                )
                return SingleLineRuleMatch(
                    rule = rule,
                    isAmbiguous = isAmbiguous,
                    note = if (isAmbiguous) "予定名が見つからないため要確認" else "毎年${month}月末として解釈",
                )
            }
        }

        val annualMd = ANNUAL_MONTH_DAY_REGEX.find(normalized)
        if (annualMd != null) {
            val month = annualMd.groupValues[1].toIntOrNull()
            val day = annualMd.groupValues[2].toIntOrNull()
            if (month != null && day != null && month in 1..12 && day in 1..31) {
                val title = extractCleanTitle(
                    normalized = normalized,
                    matchedGarbageCategory = matchedGarbageCategory,
                    patternsToStrip = listOf(annualMd.value, timeWindow?.displayText.orEmpty()),
                )
                val category = inferRuleCategory(normalized, matchedGarbageCategory, RecurrenceType.ANNUAL)
                val isAmbiguous = title.isBlank()
                val rule = CandidateRule(
                    name = title,
                    category = category,
                    recurrenceType = RecurrenceType.ANNUAL,
                    monthOfYear = month,
                    dayOfMonth = day,
                    timeWindow = timeWindow?.displayText.orEmpty(),
                    notifyHour = timeWindow?.suggestedNotifyHour ?: defaultNotifyHour(category),
                    notifyMinute = timeWindow?.suggestedNotifyMinute ?: defaultNotifyMinute(category),
                    notifyDayBefore = timeWindow?.suggestDayBefore ?: defaultDayBefore(category),
                    sourcePage = null,
                    extractionReason = if (isAmbiguous) "毎年${month}月${day}日を検出（名称要確認）" else "毎年${month}月${day}日を検出",
                    needsReview = isAmbiguous,
                )
                return SingleLineRuleMatch(
                    rule = rule,
                    isAmbiguous = isAmbiguous,
                    note = if (isAmbiguous) "予定名が見つからないため要確認" else "毎年${month}月${day}日として解釈",
                )
            }
        }

        // 2. Recurring expressions (WEEKLY, NTH_WEEKDAY incl. odd/even month & last weekday, MONTHLY_DAY)
        val recurrence = GarbageGuideParser.parseRecurrenceExpression(normalized)
        if (recurrence != null) {
            val title = extractCleanTitle(
                normalized = normalized,
                matchedGarbageCategory = matchedGarbageCategory,
                patternsToStrip = listOf(timeWindow?.displayText.orEmpty()),
                stripRecurrenceTokens = true,
            )
            val category = inferRuleCategory(normalized, matchedGarbageCategory, recurrence.type)
            val missingWeekdays = recurrence.type == RecurrenceType.WEEKLY && recurrence.weekdaysCsv.isBlank()
            val missingTitle = title.isBlank()
            val isAmbiguous = recurrence.isAmbiguous || missingWeekdays || missingTitle
            val ambiguityNote = when {
                missingWeekdays -> "曜日が指定されていないため要確認"
                missingTitle -> "予定名（名称）が見つからないため要確認"
                recurrence.isAmbiguous -> "表現が曖昧なため要確認"
                else -> recurrence.reason
            }
            val rule = CandidateRule(
                name = title,
                category = category,
                recurrenceType = recurrence.type,
                weekdaysCsv = recurrence.weekdaysCsv,
                nthWeeksCsv = recurrence.nthWeeksCsv,
                nthWeekday = recurrence.nthWeekday,
                monthParity = recurrence.monthParity,
                dayOfMonth = recurrence.dayOfMonth,
                timeWindow = timeWindow?.displayText.orEmpty(),
                notifyHour = timeWindow?.suggestedNotifyHour ?: defaultNotifyHour(category),
                notifyMinute = timeWindow?.suggestedNotifyMinute ?: defaultNotifyMinute(category),
                notifyDayBefore = timeWindow?.suggestDayBefore ?: defaultDayBefore(category),
                sourcePage = null,
                extractionReason = ambiguityNote,
                needsReview = isAmbiguous,
            )
            return SingleLineRuleMatch(
                rule = rule,
                isAmbiguous = isAmbiguous,
                note = ambiguityNote,
            )
        }

        // 3. Full one-off date (e.g. "契約更新 2027年3月31日", "火災保険 2028/4/1まで")
        val fullDates = CommonEntityExtractor.extractFullDates(normalized)
        if (fullDates.isNotEmpty()) {
            val picked = fullDates.first()
            val title = extractCleanTitle(
                normalized = normalized,
                matchedGarbageCategory = matchedGarbageCategory,
                patternsToStrip = listOf(picked.rawMatched, timeWindow?.displayText.orEmpty()),
            )
            val category = inferRuleCategory(normalized, matchedGarbageCategory, RecurrenceType.ONE_OFF)
            val isAmbiguous = title.isBlank() || fullDates.size >= 2
            val note = when {
                title.isBlank() -> "日付は読み取れましたが予定名がないため要確認"
                fullDates.size >= 2 -> "複数の日付が含まれるため要確認（先頭の日付を仮設定）"
                else -> "${picked.date.formatJapanese()}（単発）として解釈"
            }
            val rule = CandidateRule(
                name = title,
                category = category,
                recurrenceType = RecurrenceType.ONE_OFF,
                oneOffDateIso = picked.date.toIsoString(),
                timeWindow = timeWindow?.displayText.orEmpty(),
                notifyHour = timeWindow?.suggestedNotifyHour ?: defaultNotifyHour(category),
                notifyMinute = timeWindow?.suggestedNotifyMinute ?: defaultNotifyMinute(category),
                notifyDayBefore = timeWindow?.suggestDayBefore ?: defaultDayBefore(category),
                sourcePage = null,
                extractionReason = note,
                needsReview = isAmbiguous,
            )
            return SingleLineRuleMatch(
                rule = rule,
                isAmbiguous = isAmbiguous,
                note = note,
            )
        }

        // 4. Year-omitted month/day date (e.g. "火災保険 4/1まで") -> ALWAYS ambiguous (needsReview = true)
        val mdDates = CommonEntityExtractor.extractMonthDayDates(normalized, referenceDate.year)
        if (mdDates.isNotEmpty()) {
            val picked = mdDates.first()
            val adjustedDate = if (picked.date < referenceDate) {
                CommonEntityExtractor.validateDate(referenceDate.year + 1, picked.date.month, picked.date.day)
                    ?: picked.date
            } else {
                picked.date
            }
            val title = extractCleanTitle(
                normalized = normalized,
                matchedGarbageCategory = matchedGarbageCategory,
                patternsToStrip = listOf(picked.rawMatched, timeWindow?.displayText.orEmpty()),
            )
            val category = inferRuleCategory(normalized, matchedGarbageCategory, RecurrenceType.ONE_OFF)
            val note = if (title.isBlank()) {
                "年と予定名が省略されているため要確認"
            } else {
                "年が省略されているため要確認（${adjustedDate.formatJapanese()}を仮設定）"
            }
            val rule = CandidateRule(
                name = title,
                category = category,
                recurrenceType = RecurrenceType.ONE_OFF,
                oneOffDateIso = adjustedDate.toIsoString(),
                timeWindow = timeWindow?.displayText.orEmpty(),
                notifyHour = timeWindow?.suggestedNotifyHour ?: defaultNotifyHour(category),
                notifyMinute = timeWindow?.suggestedNotifyMinute ?: defaultNotifyMinute(category),
                notifyDayBefore = timeWindow?.suggestDayBefore ?: defaultDayBefore(category),
                sourcePage = null,
                extractionReason = note,
                needsReview = true,
            )
            return SingleLineRuleMatch(
                rule = rule,
                isAmbiguous = true,
                note = note,
            )
        }

        return null
    }

    private fun extractCleanTitle(
        normalized: String,
        matchedGarbageCategory: String?,
        patternsToStrip: List<String>,
        stripRecurrenceTokens: Boolean = false,
    ): String {
        var work = normalized
        for (p in patternsToStrip) {
            if (p.isNotBlank()) {
                work = work.replace(p, " ")
            }
        }
        if (stripRecurrenceTokens) {
            work = work
                .replace(Regex("""(?:毎月|奇数月の?|偶数月の?)?最終[月火水木金土日](?:曜日|曜)?"""), " ")
                .replace(Regex("""(?:毎月|奇数月の?|偶数月の?)?第[1-5](?:[・,、と]第?[1-5])*[月火水木金土日](?:曜日|曜)?"""), " ")
                .replace("毎月末", " ")
                .replace(Regex("""毎月\d{1,2}日"""), " ")
                .replace(Regex("""毎週[月火水木金土日](?:[・,、と][月火水木金土日])*"""), " ")
                .replace(Regex("""週[1-7]回(?:\([^)]*\))?"""), " ")
                .replace(Regex("""[月火水木金土日](?:曜日|曜)(?:[・,、と][月火水木金土日](?:曜日|曜)?)*"""), " ")
                .replace(Regex("""\([月火水木金土日]\)"""), " ")
                .replace("毎週", " ")
                .replace("奇数月", " ")
                .replace("偶数月", " ")
        }
        // Preserve compound garbage titles such as "空きびん・ペットボトル"
        val candidateWithCompound = work
            .replace(Regex("""(まで|までに|に提出|に支払|に引落|に引き落とし|頃|予定|です|だよ)"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .replace(Regex("""[はがをのへにと:：\s]+$"""), "")
            .trim()

        if (matchedGarbageCategory != null) {
            val looksCompound = candidateWithCompound.contains("・") || candidateWithCompound.contains("/")
            if (looksCompound && candidateWithCompound.length > matchedGarbageCategory.length) {
                return candidateWithCompound.replace("ゴミ", "ごみ").take(32)
            }
            return matchedGarbageCategory
        }

        work = work
            .replace(Regex("""(まで|までに|に提出|に支払|に引落|に引き落とし|頃|予定|です|だよ)"""), " ")
            .replace(Regex("""[:：\-−—/／、,。・\(\)（）]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        work = work.replace(Regex("""[はがをのへにと]$"""), "").trim()
        return work.take(32)
    }

    private fun inferRuleCategory(
        normalized: String,
        matchedGarbageCategory: String?,
        recurrenceType: RecurrenceType,
    ): RuleCategory {
        if (matchedGarbageCategory != null) return RuleCategory.GARBAGE
        val unified = normalized.replace("ゴミ", "ごみ")
        if (unified.contains("ごみ") || unified.contains("回収")) return RuleCategory.GARBAGE
        if (PAYMENT_KEYWORDS.any { normalized.contains(it) }) return RuleCategory.PAYMENT
        if (RENEWAL_KEYWORDS.any { normalized.contains(it) }) return RuleCategory.RENEWAL
        if (INSPECTION_KEYWORDS.any { normalized.contains(it) }) return RuleCategory.INSPECTION
        if (PROCEDURE_KEYWORDS.any { normalized.contains(it) }) return RuleCategory.PROCEDURE
        return when (recurrenceType) {
            RecurrenceType.WEEKLY, RecurrenceType.NTH_WEEKDAY -> RuleCategory.OTHER
            RecurrenceType.MONTHLY_DAY -> RuleCategory.PAYMENT
            RecurrenceType.ANNUAL, RecurrenceType.ONE_OFF -> RuleCategory.OTHER
        }
    }

    private fun inferDocumentType(
        rules: List<CandidateRule>,
        overrides: List<CandidateExceptionOverride>,
    ): DocumentType {
        if (rules.isEmpty() && overrides.isNotEmpty()) return DocumentType.GARBAGE_GUIDE
        if (rules.isEmpty()) return DocumentType.OTHER
        val garbageCount = rules.count { it.category == RuleCategory.GARBAGE }
        if (garbageCount == rules.size) return DocumentType.GARBAGE_GUIDE
        val hasInsuranceOrTax = rules.any { it.name.contains("保険") || it.name.contains("税") }
        if (hasInsuranceOrTax && garbageCount == 0) return DocumentType.TAX_INSURANCE
        val renewalOrPayment = rules.count { it.category == RuleCategory.RENEWAL || it.category == RuleCategory.PAYMENT }
        if (renewalOrPayment > 0 && garbageCount == 0) return DocumentType.RENTAL_CONTRACT
        val inspection = rules.count { it.category == RuleCategory.INSPECTION }
        if (inspection > 0 && garbageCount == 0) return DocumentType.INSPECTION_WARRANTY
        return DocumentType.OTHER
    }

    private fun buildDefaultTitle(
        rules: List<CandidateRule>,
        overrides: List<CandidateExceptionOverride>,
        docType: DocumentType,
    ): String {
        val named = (rules.map { it.name } + overrides.map { it.targetRuleName.ifBlank { it.categoryLabel } })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        return when {
            named.isEmpty() && overrides.isNotEmpty() -> "ごみ収集 休止・振替（テキスト登録）"
            named.size == 1 -> if (rules.isEmpty() && overrides.isNotEmpty()) {
                "${named.first()} 休止・振替（テキスト登録）"
            } else {
                "${named.first()}（テキスト登録）"
            }
            named.size >= 2 -> "${named.take(2).joinToString("・")} ほか（テキスト登録）"
            else -> "${docType.labelJa}（テキスト登録）"
        }
    }

    private fun defaultNotifyHour(category: RuleCategory): Int = when (category) {
        RuleCategory.GARBAGE -> 7
        RuleCategory.PAYMENT, RuleCategory.RENEWAL, RuleCategory.INSPECTION, RuleCategory.PROCEDURE -> 9
        RuleCategory.OTHER -> 8
    }

    private fun defaultNotifyMinute(category: RuleCategory): Int = when (category) {
        RuleCategory.GARBAGE -> 30
        else -> 0
    }

    private fun defaultDayBefore(category: RuleCategory): Boolean = when (category) {
        RuleCategory.RENEWAL, RuleCategory.PAYMENT -> true
        else -> false
    }

    private fun stripContactTokens(
        normalized: String,
        phones: List<String>,
        emails: List<String>,
        urls: List<String>,
    ): String {
        var work = normalized
        (phones + emails + urls).forEach { token -> work = work.replace(token, " ") }
        return work
            .replace(Regex("""(?:電話|TEL|tel|メール|URL|連絡先)[:：\s]*"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(32)
    }
}

