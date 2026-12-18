package app.homepaper.prototype.domain.parser

import app.homepaper.prototype.domain.AppDate
import java.util.Locale

data class ExtractedDate(
    val date: AppDate,
    val rawMatched: String,
    val isInferredYear: Boolean = false,
)

data class ExtractedDateRange(
    val start: AppDate,
    val end: AppDate,
    val rawMatched: String,
)

data class ExtractedMoney(
    val amountYen: Long,
    val formatted: String,
    val rawMatched: String,
)

data class ExtractedTimeWindow(
    val displayText: String,
    val suggestedNotifyHour: Int,
    val suggestedNotifyMinute: Int,
    val suggestDayBefore: Boolean,
)

/**
 * Pure Kotlin extractor & strict validator for Japanese document primitives:
 * dates, date ranges, time windows, money amounts, phone numbers, postal codes, URLs, and emails.
 * Invalid/unverifiable numbers, dates, or phones are rejected rather than emitted as confirmed values.
 */
object CommonEntityExtractor {

    private val FULL_DATE_REGEX = Regex(
        """(19[89]\d|20\d{2}|21\d{2})\s*[年/\-.]\s*(\d{1,2})\s*[月/\-.]\s*(\d{1,2})\s*日?"""
    )
    private val MONTH_DAY_REGEX = Regex("""(?<!\d)(\d{1,2})月(\d{1,2})日""")
    private val SLASH_MONTH_DAY_REGEX = Regex("""(?<![\d/])(\d{1,2})/(\d{1,2})(?![\d/])""")

    private val MONEY_YEN_REGEX = Regex("""(?:¥\s*([0-9][0-9,]{0,11})|([0-9][0-9,]{0,11})\s*円)""")
    private val PHONE_REGEX = Regex("""(?<!\d)(0\d{1,4}-\d{1,4}-\d{3,4}|0\d{9,10})(?!\d)""")
    private val POSTAL_REGEX = Regex("""〒?\s*(\d{3}-\d{4})""")
    private val URL_REGEX = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""")
    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")

    private val MONEY_MAN_YEN_REGEX = Regex("""(\d{1,5}(?:\.\d{1,2})?)\s*万円""")

    fun extractFullDates(rawOrNormalizedText: String): List<ExtractedDate> {
        val normalizedText = JapaneseTextNormalizer.normalize(rawOrNormalizedText)
        return FULL_DATE_REGEX.findAll(normalizedText).mapNotNull { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val mo = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val d = m.groupValues[3].toIntOrNull() ?: return@mapNotNull null
            val validDate = validateDate(y, mo, d) ?: return@mapNotNull null
            ExtractedDate(date = validDate, rawMatched = m.value, isInferredYear = false)
        }.toList()
    }

    fun extractMonthDayDates(
        normalizedText: String,
        referenceYear: Int,
    ): List<ExtractedDate> {
        val fullRanges = FULL_DATE_REGEX.findAll(normalizedText).map { it.range }.toList()
        val results = mutableListOf<ExtractedDate>()

        fun overlapsFull(range: IntRange): Boolean =
            fullRanges.any { it.first <= range.last && range.first <= it.last }

        for (m in MONTH_DAY_REGEX.findAll(normalizedText)) {
            if (overlapsFull(m.range)) continue
            val mo = m.groupValues[1].toIntOrNull() ?: continue
            val d = m.groupValues[2].toIntOrNull() ?: continue
            val validDate = validateDate(referenceYear, mo, d) ?: continue
            results.add(ExtractedDate(date = validDate, rawMatched = m.value, isInferredYear = true))
        }
        for (m in SLASH_MONTH_DAY_REGEX.findAll(normalizedText)) {
            if (overlapsFull(m.range)) continue
            val mo = m.groupValues[1].toIntOrNull() ?: continue
            val d = m.groupValues[2].toIntOrNull() ?: continue
            val validDate = validateDate(referenceYear, mo, d) ?: continue
            results.add(ExtractedDate(date = validDate, rawMatched = m.value, isInferredYear = true))
        }
        return results
    }

    /**
     * Extracts date ranges such as "2026年4月1日〜2028年3月31日" or "12月31日から1月3日".
     * Handles cross-year ranges (e.g., Dec 31 -> Jan 3 rolls end year to referenceYear + 1).
     */
    fun extractDateRanges(
        normalizedText: String,
        referenceYear: Int,
    ): List<ExtractedDateRange> {
        val results = mutableListOf<ExtractedDateRange>()

        // 1. Full date ~ Full date
        val fullRangeRegex = Regex(
            """(19[89]\d|20\d{2}|21\d{2})[年/\-.](\d{1,2})[月/\-.](\d{1,2})日?\s*(?:〜|から|-|至)\s*(19[89]\d|20\d{2}|21\d{2})[年/\-.](\d{1,2})[月/\-.](\d{1,2})日?"""
        )
        for (m in fullRangeRegex.findAll(normalizedText)) {
            val s = validateDate(
                m.groupValues[1].toIntOrNull() ?: continue,
                m.groupValues[2].toIntOrNull() ?: continue,
                m.groupValues[3].toIntOrNull() ?: continue,
            ) ?: continue
            val e = validateDate(
                m.groupValues[4].toIntOrNull() ?: continue,
                m.groupValues[5].toIntOrNull() ?: continue,
                m.groupValues[6].toIntOrNull() ?: continue,
            ) ?: continue
            if (e >= s) {
                results.add(ExtractedDateRange(s, e, m.value))
            }
        }
        if (results.isNotEmpty()) return results

        // 2. Month/Day ~ Month/Day (e.g. 12月31日から1月3日, 12/31〜1/3)
        val mdRangeRegex = Regex(
            """(\d{1,2})[月/](\d{1,2})日?\s*(?:〜|から|-)\s*(\d{1,2})[月/](\d{1,2})日?"""
        )
        for (m in mdRangeRegex.findAll(normalizedText)) {
            val sm = m.groupValues[1].toIntOrNull() ?: continue
            val sd = m.groupValues[2].toIntOrNull() ?: continue
            val em = m.groupValues[3].toIntOrNull() ?: continue
            val ed = m.groupValues[4].toIntOrNull() ?: continue
            val s = validateDate(referenceYear, sm, sd) ?: continue
            val endYear = if (em < sm || (em == sm && ed < sd)) referenceYear + 1 else referenceYear
            val e = validateDate(endYear, em, ed) ?: continue
            results.add(ExtractedDateRange(s, e, m.value))
        }
        return results
    }

    fun extractMoneyAmounts(rawOrNormalizedText: String): List<ExtractedMoney> {
        val normalizedText = JapaneseTextNormalizer.normalize(rawOrNormalizedText)
        val indexed = mutableListOf<Pair<Int, ExtractedMoney>>()
        val manRanges = mutableListOf<IntRange>()

        for (m in MONEY_MAN_YEN_REGEX.findAll(normalizedText)) {
            val manVal = m.groupValues[1].toDoubleOrNull() ?: continue
            val amount = kotlin.math.round(manVal * 10_000.0).toLong()
            if (amount <= 0L || amount > 1_000_000_000L) continue
            manRanges.add(m.range)
            val formatted = String.format(Locale.US, "%,d円", amount)
            indexed.add(m.range.first to ExtractedMoney(amountYen = amount, formatted = formatted, rawMatched = m.value))
        }

        for (m in MONEY_YEN_REGEX.findAll(normalizedText)) {
            if (manRanges.any { it.first <= m.range.last && m.range.first <= it.last }) continue
            val rawDigits = (m.groupValues[1].ifBlank { m.groupValues[2] }).replace(",", "")
            val amount = rawDigits.toLongOrNull() ?: continue
            if (amount <= 0L || amount > 1_000_000_000L) continue
            val formatted = String.format(Locale.US, "%,d円", amount)
            indexed.add(m.range.first to ExtractedMoney(amountYen = amount, formatted = formatted, rawMatched = m.value))
        }

        return indexed.sortedBy { it.first }.map { it.second }
    }

    fun extractPhones(rawOrNormalizedText: String): List<String> {
        val normalizedText = JapaneseTextNormalizer.normalize(rawOrNormalizedText)
        return PHONE_REGEX.findAll(normalizedText).mapNotNull { m ->
            val candidate = m.groupValues[1]
            val digitsOnly = candidate.filter(Char::isDigit)
            // Strict Japanese phone validation: 10 or 11 digits starting with 0
            if (digitsOnly.length !in 10..11 || !digitsOnly.startsWith("0")) {
                null
            } else {
                candidate
            }
        }.distinct().toList()
    }

    fun extractPostalCodes(normalizedText: String): List<String> =
        POSTAL_REGEX.findAll(normalizedText).map { "〒${it.groupValues[1]}" }.distinct().toList()

    fun extractUrls(normalizedText: String): List<String> =
        URL_REGEX.findAll(normalizedText)
            .map { it.value.trimEnd('。', '、', ')', '.', ',') }
            .distinct()
            .toList()

    fun extractEmails(normalizedText: String): List<String> =
        EMAIL_REGEX.findAll(normalizedText).map { it.value }.distinct().toList()

    fun extractTimeWindow(normalizedText: String): ExtractedTimeWindow? {
        // Explicit evening/day-before cues
        if (normalizedText.contains("前日夜") || normalizedText.contains("前日の夜")) {
            return ExtractedTimeWindow(
                displayText = "前日夜",
                suggestedNotifyHour = 20,
                suggestedNotifyMinute = 0,
                suggestDayBefore = true,
            )
        }
        if (normalizedText.contains("当日夜")) {
            return ExtractedTimeWindow(
                displayText = "当日夜",
                suggestedNotifyHour = 19,
                suggestedNotifyMinute = 0,
                suggestDayBefore = false,
            )
        }

        // Time range like "10:00〜12:00"
        val rangeMatch = Regex("""(\d{1,2}):(\d{2})\s*〜\s*(\d{1,2}):(\d{2})""").find(normalizedText)
        if (rangeMatch != null) {
            val sh = rangeMatch.groupValues[1].toIntOrNull()?.takeIf { it in 0..23 }
            val sm = rangeMatch.groupValues[2].toIntOrNull()?.takeIf { it in 0..59 }
            if (sh != null && sm != null) {
                val notifyH = (sh - 1).coerceAtLeast(6)
                return ExtractedTimeWindow(
                    displayText = rangeMatch.value,
                    suggestedNotifyHour = notifyH,
                    suggestedNotifyMinute = sm,
                    suggestDayBefore = false,
                )
            }
        }

        // "朝8時まで", "午前8時30分まで", "8:30まで", "朝08:30まで"
        val jpTimeMatch = Regex("""(朝|午前|午後)?\s*(\d{1,2})(時|:)(\d{1,2})?分?(まで)?""").find(normalizedText)
        if (jpTimeMatch != null) {
            val prefix = jpTimeMatch.groupValues[1]
            val rawHour = jpTimeMatch.groupValues[2].toIntOrNull() ?: return null
            val sep = jpTimeMatch.groupValues[3]
            val rawMinuteStr = jpTimeMatch.groupValues[4]
            val minute = rawMinuteStr.toIntOrNull() ?: 0
            val suffix = jpTimeMatch.groupValues[5]
            val hour24 = if (prefix == "午後" && rawHour in 1..11) rawHour + 12 else rawHour
            if (hour24 !in 0..23 || minute !in 0..59) return null
            val notifyTotalMin = (hour24 * 60 + minute - 30).coerceAtLeast(6 * 60)
            val cleanDisplay = buildString {
                append(prefix)
                append(rawHour)
                if (sep == ":") {
                    append(':')
                    append(String.format(Locale.US, "%02d", minute))
                } else {
                    append('時')
                    if (rawMinuteStr.isNotEmpty() && minute > 0) {
                        append(minute).append('分')
                    }
                }
                append(suffix)
            }
            return ExtractedTimeWindow(
                displayText = cleanDisplay,
                suggestedNotifyHour = notifyTotalMin / 60,
                suggestedNotifyMinute = notifyTotalMin % 60,
                suggestDayBefore = false,
            )
        }

        return null
    }

    fun validateDate(year: Int, month: Int, day: Int): AppDate? {
        if (year !in 1980..2150 || month !in 1..12) return null
        val maxDay = AppDate.daysInMonth(year, month)
        if (day !in 1..maxDay) return null
        return AppDate(year, month, day)
    }
}
