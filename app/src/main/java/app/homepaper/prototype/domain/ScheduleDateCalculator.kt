package app.homepaper.prototype.domain

import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity

data class RuleOccurrence(
    val rule: ScheduleRuleEntity,
    val date: AppDate,
    val daysFromReference: Long,
    val isSubstitute: Boolean = false,
    val exceptionReason: String = "",
)

/**
 * Deterministic on-device schedule calculator.
 * Runs purely locally after confirmation (no AI/network calls).
 *
 * Handles:
 * - weekly (multiple weekdays)
 * - nthWeekday (1st..5th weekday, including months without a 5th weekday, and -1 for last weekday)
 * - monthlyDay (1..31 with short-month clamping, and -1 for end of month)
 * - annual (month + day, including leap year Feb 29 clamped cleanly to Feb 28 in non-leap years)
 * - oneOff (exact ISO date)
 * - year boundaries (Dec -> Jan)
 * - ScheduleException skipDateIso (休止日) and substituteDateIso (振替日)
 */
object ScheduleDateCalculator {

    fun parseNthWeeks(csv: String): List<Int> =
        csv.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it == -1 || it in 1..5 }
            .distinct()
            .sorted()

    fun formatNthWeeksCsv(weeks: Collection<Int>): String =
        weeks.filter { it == -1 || it in 1..5 }
            .distinct()
            .sorted()
            .joinToString(",")

    fun parseSpecificMonths(csv: String): List<Int> =
        csv.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..12 }
            .distinct()
            .sorted()

    fun formatSpecificMonthsCsv(months: Collection<Int>): String =
        months.filter { it in 1..12 }
            .distinct()
            .sorted()
            .joinToString(",")

    /**
     * Parses per-month nth overrides encoded as "month:nth,..." (e.g., "5:2,2:0").
     * Value 0 means skipped (休み) for that month; 1..5 or -1 replaces the nth ordinal for that month.
     */
    fun parseMonthNthOverrides(csv: String): Map<Int, Int> {
        if (csv.isBlank()) return emptyMap()
        val result = LinkedHashMap<Int, Int>()
        for (token in csv.split(",")) {
            val parts = token.trim().split(":")
            if (parts.size != 2) continue
            val month = parts[0].trim().toIntOrNull() ?: continue
            val nth = parts[1].trim().toIntOrNull() ?: continue
            if (month in 1..12 && (nth == -1 || nth in 0..5)) {
                result[month] = nth
            }
        }
        return result
    }

    fun formatMonthNthOverridesCsv(overrides: Map<Int, Int>): String =
        overrides.entries
            .filter { (m, n) -> m in 1..12 && (n == -1 || n in 0..5) }
            .sortedBy { it.key }
            .joinToString(",") { (m, n) -> "$m:$n" }

    fun describeMonthNthOverrides(overrides: Map<Int, Int>): String {
        if (overrides.isEmpty()) return ""
        val parts = overrides.entries
            .sortedBy { it.key }
            .map { (m, n) ->
                when (n) {
                    0 -> "${m}月は休み"
                    -1 -> "${m}月は最終"
                    else -> "${m}月は第$n"
                }
            }
        return "（${parts.joinToString("・")}）"
    }

    fun matchesBaseRecurrence(rule: ScheduleRuleEntity, date: AppDate): Boolean {
        return when (RecurrenceType.fromNameOrDefault(rule.recurrenceType)) {
            RecurrenceType.WEEKLY -> {
                val targetDays = AppWeekday.parseCsv(rule.weekdaysCsv)
                targetDays.isNotEmpty() && date.dayOfWeek in targetDays
            }

            RecurrenceType.NTH_WEEKDAY -> {
                val parity = rule.monthParity.trim().uppercase()
                if (parity == "ODD" && date.month % 2 == 0) return false
                if (parity == "EVEN" && date.month % 2 != 0) return false

                val specificMonths = parseSpecificMonths(rule.specificMonthsCsv)
                if (specificMonths.isNotEmpty() && date.month !in specificMonths) return false

                val overrides = parseMonthNthOverrides(rule.monthNthOverridesCsv)
                val overrideForMonth = overrides[date.month]
                if (overrideForMonth == 0) return false

                val targetWeekday = AppWeekday.fromCode(rule.nthWeekday) ?: return false
                if (date.dayOfWeek != targetWeekday) return false

                val nthList = if (overrideForMonth != null) {
                    listOf(overrideForMonth)
                } else {
                    parseNthWeeks(rule.nthWeeksCsv)
                }
                if (nthList.isEmpty()) return false
                val daysInThisMonth = AppDate.daysInMonth(date.year, date.month)
                val ordinalInMonth = ((date.day - 1) / 7) + 1 // 1..5
                val isLastWeekdayInMonth = date.day + 7 > daysInThisMonth
                nthList.any { nth ->
                    if (nth == -1) isLastWeekdayInMonth else ordinalInMonth == nth
                }
            }

            RecurrenceType.MONTHLY_DAY -> {
                val daySpec = rule.dayOfMonth ?: return false
                val daysInThisMonth = AppDate.daysInMonth(date.year, date.month)
                val effectiveDay = if (daySpec == -1) {
                    daysInThisMonth
                } else {
                    daySpec.coerceIn(1, 31).coerceAtMost(daysInThisMonth)
                }
                date.day == effectiveDay
            }

            RecurrenceType.ANNUAL -> {
                val targetMonth = rule.monthOfYear ?: return false
                val daySpec = rule.dayOfMonth ?: return false
                if (date.month != targetMonth) return false
                val daysInThisMonth = AppDate.daysInMonth(date.year, date.month)
                val effectiveDay = if (daySpec == -1) {
                    daysInThisMonth
                } else {
                    daySpec.coerceIn(1, 31).coerceAtMost(daysInThisMonth)
                }
                date.day == effectiveDay
            }

            RecurrenceType.ONE_OFF -> {
                val targetDate = AppDate.parseIso(rule.oneOffDateIso) ?: return false
                date == targetDate
            }
        }
    }

    /**
     * Checks if [rule] occurs on [date], taking [exceptions] (休止日 / 振替日) into account.
     * Returns null if not scheduled, or a Pair(isSubstitute, reason) if scheduled.
     */
    fun matchOnDate(
        rule: ScheduleRuleEntity,
        exceptions: List<ScheduleExceptionEntity>,
        date: AppDate,
    ): Pair<Boolean, String>? {
        val dateIso = date.toIsoString()

        // 1. Substitute date takes priority even if it is not a regular recurrence date
        val substituteMatch = exceptions.firstOrNull {
            !it.substituteDateIso.isNullOrBlank() &&
                AppDate.parseIso(it.substituteDateIso)?.toIsoString() == dateIso
        }
        if (substituteMatch != null) {
            return true to substituteMatch.reason.ifBlank { "振替日" }
        }

        // 2. Skip date cancels a regular recurrence date
        val isSkipped = exceptions.any {
            AppDate.parseIso(it.skipDateIso)?.toIsoString() == dateIso
        }
        if (isSkipped) {
            return null
        }

        // 3. Regular deterministic recurrence
        return if (matchesBaseRecurrence(rule, date)) {
            false to ""
        } else {
            null
        }
    }

    fun isRuleScheduledOn(
        rule: ScheduleRuleEntity,
        exceptions: List<ScheduleExceptionEntity>,
        date: AppDate,
    ): Boolean = matchOnDate(rule, exceptions, date) != null

    /**
     * Finds the first occurrence of [rule] on or after [fromDate] within [maxSearchDays].
     * Default search window covers > 2 years (handles annual rules, skipped annual dates,
     * and 5th-weekday rules cleanly).
     */
    fun nextOccurrenceOnOrAfter(
        rule: ScheduleRuleEntity,
        exceptions: List<ScheduleExceptionEntity>,
        fromDate: AppDate,
        maxSearchDays: Int = 800,
    ): RuleOccurrence? {
        for (offset in 0..maxSearchDays) {
            val candidate = fromDate.plusDays(offset)
            val match = matchOnDate(rule, exceptions, candidate)
            if (match != null) {
                return RuleOccurrence(
                    rule = rule,
                    date = candidate,
                    daysFromReference = offset.toLong(),
                    isSubstitute = match.first,
                    exceptionReason = match.second,
                )
            }
        }
        return null
    }

    /**
     * Returns upcoming occurrences for all rules sorted by date ascending,
     * with garbage rules surfaced cleanly when dates tie.
     */
    fun upcomingNextForEachRule(
        rules: List<ScheduleRuleEntity>,
        exceptionsByRuleId: Map<Long, List<ScheduleExceptionEntity>>,
        fromDate: AppDate,
    ): List<RuleOccurrence> {
        return rules.mapNotNull { rule ->
            nextOccurrenceOnOrAfter(
                rule = rule,
                exceptions = exceptionsByRuleId[rule.id].orEmpty(),
                fromDate = fromDate,
            )
        }.sortedWith(
            compareBy<RuleOccurrence> { it.date }
                .thenBy { if (it.rule.category == RuleCategory.GARBAGE.name) 0 else 1 }
                .thenBy { it.rule.name }
        )
    }

    fun occurrencesOnDate(
        rules: List<ScheduleRuleEntity>,
        exceptionsByRuleId: Map<Long, List<ScheduleExceptionEntity>>,
        date: AppDate,
        referenceDate: AppDate = date,
    ): List<RuleOccurrence> {
        return rules.mapNotNull { rule ->
            val match = matchOnDate(rule, exceptionsByRuleId[rule.id].orEmpty(), date)
            match?.let {
                RuleOccurrence(
                    rule = rule,
                    date = date,
                    daysFromReference = referenceDate.daysUntil(date),
                    isSubstitute = it.first,
                    exceptionReason = it.second,
                )
            }
        }.sortedBy { it.rule.name }
    }

    fun describeRecurrence(rule: ScheduleRuleEntity): String {
        return when (RecurrenceType.fromNameOrDefault(rule.recurrenceType)) {
            RecurrenceType.WEEKLY -> {
                val days = AppWeekday.parseCsv(rule.weekdaysCsv)
                if (days.isEmpty()) "毎週（曜日未設定・要確認）"
                else "毎週 ${days.joinToString("・") { it.shortJa }}曜"
            }

            RecurrenceType.NTH_WEEKDAY -> {
                val wd = AppWeekday.fromCode(rule.nthWeekday)
                val nths = parseNthWeeks(rule.nthWeeksCsv)
                if (wd == null || nths.isEmpty()) {
                    "第n曜日（条件未設定・要確認）"
                } else {
                    val nthText = nths.joinToString("・") { if (it == -1) "最終" else "第${it}" }
                    val specificMonths = parseSpecificMonths(rule.specificMonthsCsv)
                    val prefix = when {
                        specificMonths.isNotEmpty() -> "${specificMonths.joinToString("・")}月"
                        rule.monthParity.trim().uppercase() == "ODD" -> "奇数月"
                        rule.monthParity.trim().uppercase() == "EVEN" -> "偶数月"
                        else -> "毎月"
                    }
                    val overrideSuffix = describeMonthNthOverrides(parseMonthNthOverrides(rule.monthNthOverridesCsv))
                    "$prefix ${nthText}${wd.shortJa}曜$overrideSuffix"
                }
            }

            RecurrenceType.MONTHLY_DAY -> {
                val d = rule.dayOfMonth
                when {
                    d == null -> "毎月（日付未設定・要確認）"
                    d == -1 -> "毎月 月末"
                    else -> "毎月 ${d}日"
                }
            }

            RecurrenceType.ANNUAL -> {
                val m = rule.monthOfYear
                val d = rule.dayOfMonth
                when {
                    m == null || d == null -> "毎年（日付未設定・要確認）"
                    d == -1 -> "毎年 ${m}月末"
                    else -> "毎年 ${m}月${d}日"
                }
            }

            RecurrenceType.ONE_OFF -> {
                val parsed = AppDate.parseIso(rule.oneOffDateIso)
                if (parsed == null) "単発（日付未設定・要確認）"
                else "${parsed.formatJapanese()}（単発）"
            }
        }
    }

    fun formatDaysRemaining(days: Long): String = when {
        days < 0 -> "${-days}日前"
        days == 0L -> "今日"
        days == 1L -> "明日"
        days == 2L -> "明後日"
        else -> "あと${days}日"
    }
}
