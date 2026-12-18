package app.homepaper.prototype

import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.AppWeekday
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleDateCalculatorTest {

    @Test
    fun weeklyMultiDay_crossesYearBoundary() {
        val rule = ScheduleRuleEntity(
            id = 1,
            name = "燃えるごみ",
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.WEEKLY.name,
            weekdaysCsv = AppWeekday.toCsv(listOf(AppWeekday.TUE, AppWeekday.FRI)),
            isConfirmed = true,
        )
        // 2026-12-30 is Wednesday -> next should be 2027-01-01 (Friday)
        val next = ScheduleDateCalculator.nextOccurrenceOnOrAfter(
            rule = rule,
            exceptions = emptyList(),
            fromDate = AppDate(2026, 12, 30),
        )
        assertNotNull(next)
        assertEquals(AppDate(2027, 1, 1), next?.date)
        assertEquals(AppWeekday.FRI, next?.date?.dayOfWeek)
    }

    @Test
    fun nthWeekday_fifthWeekdaySkipsMonthsWithoutFifthOccurrence() {
        val rule = ScheduleRuleEntity(
            id = 2,
            name = "第5月曜の特別収集",
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.NTH_WEEKDAY.name,
            nthWeeksCsv = "5",
            nthWeekday = AppWeekday.MON.code,
            isConfirmed = true,
        )
        // Feb 2027 has only 4 Mondays (1, 8, 15, 22). March 2027 has 5th Monday on 2027-03-29.
        val next = ScheduleDateCalculator.nextOccurrenceOnOrAfter(
            rule = rule,
            exceptions = emptyList(),
            fromDate = AppDate(2027, 2, 1),
        )
        assertNotNull(next)
        assertEquals(AppDate(2027, 3, 29), next?.date)
    }

    @Test
    fun nthWeekday_lastWeekdayMatchesFinalOccurrenceInMonth() {
        val rule = ScheduleRuleEntity(
            id = 3,
            name = "最終金曜 不燃ごみ",
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.NTH_WEEKDAY.name,
            nthWeeksCsv = "-1",
            nthWeekday = AppWeekday.FRI.code,
            isConfirmed = true,
        )
        // Feb 2027 last Friday is 2027-02-26
        val next = ScheduleDateCalculator.nextOccurrenceOnOrAfter(
            rule = rule,
            exceptions = emptyList(),
            fromDate = AppDate(2027, 2, 1),
        )
        assertEquals(AppDate(2027, 2, 26), next?.date)
    }

    @Test
    fun annual_leapDayHandledOnNonLeapAndLeapYears() {
        val rule = ScheduleRuleEntity(
            id = 4,
            name = "うるう日年次確認",
            category = RuleCategory.RENEWAL.name,
            recurrenceType = RecurrenceType.ANNUAL.name,
            monthOfYear = 2,
            dayOfMonth = 29,
            isConfirmed = true,
        )
        // Non-leap 2027 -> clamped deterministically to 2027-02-28
        val in2027 = ScheduleDateCalculator.nextOccurrenceOnOrAfter(
            rule = rule,
            exceptions = emptyList(),
            fromDate = AppDate(2027, 2, 1),
        )
        assertEquals(AppDate(2027, 2, 28), in2027?.date)

        // Leap 2028 -> exact 2028-02-29
        val in2028 = ScheduleDateCalculator.nextOccurrenceOnOrAfter(
            rule = rule,
            exceptions = emptyList(),
            fromDate = AppDate(2028, 2, 1),
        )
        assertEquals(AppDate(2028, 2, 29), in2028?.date)
    }

    @Test
    fun exceptions_skipAndSubstituteDatesAreRespected() {
        val rule = ScheduleRuleEntity(
            id = 5,
            name = "毎週火曜 燃えるごみ",
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.WEEKLY.name,
            weekdaysCsv = AppWeekday.TUE.code,
            isConfirmed = true,
        )
        // 2027-01-05 is Tuesday; skip it and substitute to Wednesday 2027-01-06
        val ex = ScheduleExceptionEntity(
            id = 10,
            ruleId = 5,
            skipDateIso = "2027-01-05",
            substituteDateIso = "2027-01-06",
            reason = "年始振替",
        )
        assertFalse(ScheduleDateCalculator.isRuleScheduledOn(rule, listOf(ex), AppDate(2027, 1, 5)))
        assertTrue(ScheduleDateCalculator.isRuleScheduledOn(rule, listOf(ex), AppDate(2027, 1, 6)))

        val next = ScheduleDateCalculator.nextOccurrenceOnOrAfter(
            rule = rule,
            exceptions = listOf(ex),
            fromDate = AppDate(2027, 1, 5),
        )
        assertEquals(AppDate(2027, 1, 6), next?.date)
        assertTrue(next?.isSubstitute == true)
        assertEquals("年始振替", next?.exceptionReason)
    }

    @Test
    fun oneOff_returnsNullAfterDatePasses() {
        val rule = ScheduleRuleEntity(
            id = 6,
            name = "消防点検",
            category = RuleCategory.INSPECTION.name,
            recurrenceType = RecurrenceType.ONE_OFF.name,
            oneOffDateIso = "2027-05-10",
            isConfirmed = true,
        )
        assertEquals(
            AppDate(2027, 5, 10),
            ScheduleDateCalculator.nextOccurrenceOnOrAfter(rule, emptyList(), AppDate(2027, 5, 1))?.date,
        )
        assertNull(
            ScheduleDateCalculator.nextOccurrenceOnOrAfter(rule, emptyList(), AppDate(2027, 5, 11)),
        )
    }
}
