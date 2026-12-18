package app.homepaper.prototype

import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.data.repository.HomePaperRepository
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.parser.DraftExceptionOverrideCodec
import app.homepaper.prototype.domain.parser.FreeTextRuleParser
import app.homepaper.prototype.domain.parser.OcrLayoutCodec
import app.homepaper.prototype.domain.parser.OnDeviceDocumentParser
import app.homepaper.prototype.domain.registration.RegistrationBoardState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for text-based garbage skip, period skip, and substitute parsing,
 * 5 review-gate checks, draft codec compatibility, and notification/widget schedule evaluation.
 * Uses strictly fictional dates and schedules.
 */
class V8TextExceptionTest {

    private val refDec = AppDate(2026, 12, 10)

    private fun fictionalBurnableRule(id: Long = 101L, name: String = "可燃ごみ"): ScheduleRuleEntity =
        ScheduleRuleEntity(
            id = id,
            name = name,
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.WEEKLY.name,
            weekdaysCsv = "MON,THU",
            timeWindow = "朝8時まで",
            notifyHour = 7,
            notifyMinute = 30,
            notifyDayBefore = false,
            isConfirmed = true,
        )

    private fun fictionalResourceRule(id: Long = 102L, name: String = "資源ごみ"): ScheduleRuleEntity =
        ScheduleRuleEntity(
            id = id,
            name = name,
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.WEEKLY.name,
            weekdaysCsv = "TUE",
            notifyDayBefore = true,
            isConfirmed = true,
        )

    private fun fictionalBottlePetRule(id: Long = 103L): ScheduleRuleEntity =
        ScheduleRuleEntity(
            id = id,
            name = "空きびん・ペットボトル",
            category = RuleCategory.GARBAGE.name,
            recurrenceType = RecurrenceType.WEEKLY.name,
            weekdaysCsv = "SUN",
            isConfirmed = true,
        )

    @Test
    fun singleDaySkip_parsesRequiredPhrasesWithoutReviewWhenValid() {
        val rules = listOf(fictionalBurnableRule())

        // 2026-12-31 is Thursday -> matches MON,THU
        val r1 = FreeTextRuleParser.parse(
            rawText = "可燃ごみ 12月31日は休止",
            referenceDate = refDec,
            existingRules = rules,
        )
        assertEquals(0, r1.totalRuleCount)
        assertEquals(1, r1.exceptionOverrides.size)
        val ov1 = r1.exceptionOverrides.first().override
        assertEquals(101L, ov1.targetRuleId)
        assertEquals("2026-12-31", ov1.startDateIso)
        assertNull(ov1.endDateIso)
        assertNull(ov1.substituteDateIso)
        assertFalse(ov1.isSubstitute)
        assertFalse(ov1.isPeriodSkip)
        assertFalse(ov1.needsReview)

        val r2 = FreeTextRuleParser.parse(
            rawText = "可燃ごみ 12月31日は回収なし",
            referenceDate = refDec,
            existingRules = rules,
        )
        assertEquals(1, r2.exceptionOverrides.size)
        val ov2 = r2.exceptionOverrides.first().override
        assertEquals("2026-12-31", ov2.startDateIso)
        assertFalse(ov2.isSubstitute)
        assertFalse(ov2.needsReview)

        // Synonym matching ("可燃ごみ" -> existing rule named "燃えるごみ")
        val rSynonym = FreeTextRuleParser.parse(
            rawText = "可燃ごみ 12月31日は休止",
            referenceDate = refDec,
            existingRules = listOf(fictionalBurnableRule(id = 109L, name = "燃えるごみ")),
        )
        val ovSyn = rSynonym.exceptionOverrides.first().override
        assertEquals(109L, ovSyn.targetRuleId)
        assertEquals("燃えるごみ", ovSyn.targetRuleName)
        assertFalse(ovSyn.needsReview)
    }

    @Test
    fun periodSkip_parsesCrossYearRangeAndExpandsToIndividualDays() {
        val rules = listOf(fictionalBurnableRule())
        val result = FreeTextRuleParser.parse(
            rawText = "可燃ごみ 12月31日から1月3日まで休止",
            referenceDate = refDec,
            existingRules = rules,
        )
        assertEquals(1, result.exceptionOverrides.size)
        val ov = result.exceptionOverrides.first().override
        assertEquals("2026-12-31", ov.startDateIso)
        assertEquals("2027-01-03", ov.endDateIso)
        assertNull(ov.substituteDateIso)
        assertTrue(ov.isPeriodSkip)
        assertFalse(ov.needsReview)

        val expanded = HomePaperRepository.expandOverrideToExceptionEntities(ov, ruleId = 101L)
        assertEquals(
            listOf("2026-12-31", "2027-01-01", "2027-01-02", "2027-01-03"),
            expanded.map { it.skipDateIso },
        )
        assertTrue(expanded.all { it.substituteDateIso == null })
        assertTrue(expanded.all { it.reason.contains("休止期間(2026-12-31〜2027-01-03)") })
    }

    @Test
    fun substitute_parsesCrossYearAndSameYearRequiredPhrases() {
        val rules = listOf(fictionalBottlePetRule(), fictionalResourceRule())

        // 2027-01-03 is Sunday -> 2026-12-30 (closest year to 2027-01-03)
        val r1 = FreeTextRuleParser.parse(
            rawText = "空きびん・ペットボトル 1月3日は12月30日に振替",
            referenceDate = refDec,
            existingRules = rules,
        )
        assertEquals(1, r1.exceptionOverrides.size)
        val ov1 = r1.exceptionOverrides.first().override
        assertEquals(103L, ov1.targetRuleId)
        assertEquals("空きびん・ペットボトル", ov1.targetRuleName)
        assertEquals("2027-01-03", ov1.startDateIso)
        assertEquals("2026-12-30", ov1.substituteDateIso)
        assertTrue(ov1.isSubstitute)
        assertFalse(ov1.needsReview)

        // 2027-01-05 is Tuesday -> 2027-01-08
        val r2 = FreeTextRuleParser.parse(
            rawText = "資源ごみ 1月5日分は1月8日へ変更",
            referenceDate = refDec,
            existingRules = rules,
        )
        assertEquals(1, r2.exceptionOverrides.size)
        val ov2 = r2.exceptionOverrides.first().override
        assertEquals(102L, ov2.targetRuleId)
        assertEquals("2027-01-05", ov2.startDateIso)
        assertEquals("2027-01-08", ov2.substituteDateIso)
        assertTrue(ov2.isSubstitute)
        assertFalse(ov2.needsReview)
    }

    @Test
    fun mixedMultiLine_linksDraftRulesAndPreservesUnparsedAndLayoutCodecCompatibility() {
        val raw = listOf(
            "可燃ごみは月曜と木曜 朝8時まで",
            "資源ごみ 毎週火曜",
            "可燃ごみ 12月31日から1月3日まで休止",
            "資源ごみ 1月5日分は1月8日へ変更",
            "メモ：袋は指定の緑袋を使う",
        ).joinToString("\n")

        val result = FreeTextRuleParser.parse(rawText = raw, referenceDate = refDec)
        assertEquals(2, result.parsedItems.size)
        assertEquals(0, result.ambiguousItems.size)
        assertEquals(2, result.exceptionOverrides.size)
        assertEquals(1, result.unparsedLines.size)
        assertEquals(4, result.totalCandidateCount)
        assertTrue(result.hasAnyCandidate)

        val periodSkip = result.exceptionOverrides[0].override
        val substitute = result.exceptionOverrides[1].override
        assertEquals(0, periodSkip.targetDraftRuleIndex)
        assertEquals(result.parsedItems[0].rule.name, periodSkip.targetRuleName)
        assertEquals("燃えるごみ", periodSkip.targetRuleName)
        assertFalse(periodSkip.needsReview)

        assertEquals(1, substitute.targetDraftRuleIndex)
        assertEquals("資源ごみ", substitute.targetRuleName)
        assertFalse(substitute.needsReview)

        // Verify DraftExceptionOverrideCodec encodes alongside OcrLayoutCodec without breaking OcrLayoutCodec
        val layout = listOf(OnDeviceDocumentParser.buildSyntheticLayoutFromPlainText(raw))
        val encodedLayout = OcrLayoutCodec.encode(layout)
        val withOverrides = DraftExceptionOverrideCodec.replaceOverrides(encodedLayout, result.draft.exceptionOverrides)

        val decodedPages = OcrLayoutCodec.decode(withOverrides)
        assertEquals(1, decodedPages.size)
        assertEquals(5, decodedPages.first().allLines.size)

        val decodedOverrides = DraftExceptionOverrideCodec.decodeOverrides(withOverrides)
        assertEquals(result.draft.exceptionOverrides, decodedOverrides)

        val stripped = DraftExceptionOverrideCodec.stripOverrides(withOverrides)
        assertTrue(DraftExceptionOverrideCodec.decodeOverrides(stripped).isEmpty())
        assertEquals(5, OcrLayoutCodec.decode(stripped).first().allLines.size)
    }

    @Test
    fun reviewGate_flagsAllFiveRequiredConditionsAndBlocksRegistration() {
        val rules = listOf(fictionalBurnableRule(), fictionalResourceRule())
        val existingExceptions = listOf(
            ScheduleExceptionEntity(
                id = 501L,
                ruleId = 101L,
                skipDateIso = "2026-12-31",
                substituteDateIso = null,
                reason = "既存の休止設定",
            )
        )

        // Condition 1: Category cannot be resolved
        val c1Unknown = FreeTextRuleParser.parse("特殊プラごみ 12月31日は休止", referenceDate = refDec, existingRules = rules)
        assertTrue(c1Unknown.exceptionOverrides.first().override.needsReview)
        assertTrue(c1Unknown.exceptionOverrides.first().override.hardBlocker)
        assertFalse(gateFor(c1Unknown).canRegister)

        val c1Blank = FreeTextRuleParser.parse("12月31日は休止", referenceDate = refDec, existingRules = rules)
        assertTrue(c1Blank.exceptionOverrides.first().override.needsReview)
        assertTrue(c1Blank.exceptionOverrides.first().override.hardBlocker)
        assertFalse(gateFor(c1Blank).canRegister)

        // Condition 2: Original date does not match regular recurrence
        // 2026-12-30 is Wednesday, but 可燃ごみ is MON,THU
        val c2Mismatch = FreeTextRuleParser.parse("可燃ごみ 12月30日は休止", referenceDate = refDec, existingRules = rules)
        assertTrue(c2Mismatch.exceptionOverrides.first().override.needsReview)
        assertFalse(c2Mismatch.exceptionOverrides.first().override.hardBlocker)
        assertFalse(gateFor(c2Mismatch).canRegister)

        // Period skip with zero regular days (2027-01-01 Fri .. 2027-01-02 Sat -> no MON/THU)
        val c2PeriodEmpty = FreeTextRuleParser.parse("可燃ごみ 1月1日から1月2日まで休止", referenceDate = refDec, existingRules = rules)
        assertTrue(c2PeriodEmpty.exceptionOverrides.first().override.needsReview)
        assertFalse(gateFor(c2PeriodEmpty).canRegister)

        // Condition 3: Substitute date equals original date
        val c3SameDay = FreeTextRuleParser.parse("資源ごみ 1月5日は1月5日に振替", referenceDate = refDec, existingRules = rules)
        assertTrue(c3SameDay.exceptionOverrides.first().override.needsReview)
        assertTrue(c3SameDay.exceptionOverrides.first().override.hardBlocker)
        assertFalse(gateFor(c3SameDay).canRegister)

        // Condition 4: Invalid date order / unreasonable gap
        val c4PeriodReversed = FreeTextRuleParser.parse(
            "可燃ごみ 5月10日から5月3日まで休止",
            referenceDate = AppDate(2026, 4, 1),
            existingRules = rules,
        )
        assertTrue(c4PeriodReversed.exceptionOverrides.first().override.needsReview)
        assertTrue(c4PeriodReversed.exceptionOverrides.first().override.hardBlocker)
        assertFalse(gateFor(c4PeriodReversed).canRegister)

        val c4WideGap = FreeTextRuleParser.parse(
            "資源ごみ 1月5日は3月20日に振替",
            referenceDate = refDec,
            existingRules = rules,
        )
        assertTrue(c4WideGap.exceptionOverrides.first().override.needsReview)
        assertFalse(gateFor(c4WideGap).canRegister)

        // Condition 5a: Contradiction within same text
        val c5InText = FreeTextRuleParser.parse(
            "可燃ごみ 12月31日は休止\n可燃ごみ 12月31日は1月4日に振替",
            referenceDate = refDec,
            existingRules = rules,
        )
        assertEquals(2, c5InText.exceptionOverrides.size)
        assertTrue(c5InText.exceptionOverrides.all { it.override.needsReview && it.override.hardBlocker })
        assertFalse(gateFor(c5InText).canRegister)

        // Condition 5b: Contradiction against existing Room exception
        val c5Existing = FreeTextRuleParser.parse(
            "可燃ごみ 12月31日は1月4日に振替",
            referenceDate = refDec,
            existingRules = rules,
            existingExceptions = existingExceptions,
        )
        assertTrue(c5Existing.exceptionOverrides.first().override.needsReview)
        assertFalse(gateFor(c5Existing).canRegister)
    }

    @Test
    fun notificationsAndWidget_reflectConfirmedSkipPeriodSkipAndSubstitute() {
        val burnable = fictionalBurnableRule(id = 201L)
        val resource = fictionalResourceRule(id = 202L)

        val periodParse = FreeTextRuleParser.parse(
            rawText = "可燃ごみ 12月31日から1月3日まで休止",
            referenceDate = refDec,
            existingRules = listOf(burnable),
        ).exceptionOverrides.first().override

        val subParse = FreeTextRuleParser.parse(
            rawText = "資源ごみ 1月5日分は1月8日へ変更",
            referenceDate = refDec,
            existingRules = listOf(resource),
        ).exceptionOverrides.first().override

        val burnableExceptions = HomePaperRepository.expandOverrideToExceptionEntities(periodParse, ruleId = burnable.id)
        val resourceExceptions = HomePaperRepository.expandOverrideToExceptionEntities(subParse, ruleId = resource.id)
        val exceptionsByRuleId = mapOf(
            burnable.id to burnableExceptions,
            resource.id to resourceExceptions,
        )

        // Notification check (same ScheduleDateCalculator.matchOnDate used by ReminderWorker):
        // Target date for notifyDayBefore=false is today; 2026-12-31 is Thursday (normally burnable), now skipped!
        assertNull(ScheduleDateCalculator.matchOnDate(burnable, burnableExceptions, AppDate(2026, 12, 31)))
        // Target date for notifyDayBefore=true on 2027-01-04 evaluates tomorrow = 2027-01-05 (normally Tue resource, now skipped!)
        val dayBeforeCheckTarget = AppDate(2027, 1, 4).plusDays(1)
        assertNull(ScheduleDateCalculator.matchOnDate(resource, resourceExceptions, dayBeforeCheckTarget))
        // Target date for notifyDayBefore=true on 2027-01-07 evaluates tomorrow = 2027-01-08 (substitute date -> fires!)
        val dayBeforeSubTarget = AppDate(2027, 1, 7).plusDays(1)
        val subMatch = ScheduleDateCalculator.matchOnDate(resource, resourceExceptions, dayBeforeSubTarget)
        assertNotNull(subMatch)
        assertTrue(subMatch!!.first)

        // Widget calculation check (occurrencesOnDate + upcomingNextForEachRule):
        val onDec31 = ScheduleDateCalculator.occurrencesOnDate(
            rules = listOf(burnable, resource),
            exceptionsByRuleId = exceptionsByRuleId,
            date = AppDate(2026, 12, 31),
        )
        assertTrue(onDec31.isEmpty())

        val nextAfterDec31 = ScheduleDateCalculator.upcomingNextForEachRule(
            rules = listOf(burnable),
            exceptionsByRuleId = exceptionsByRuleId,
            fromDate = AppDate(2026, 12, 31),
        ).firstOrNull()
        // Jumps past Dec 31..Jan 3 to Monday 2027-01-04
        assertEquals(AppDate(2027, 1, 4), nextAfterDec31?.date)

        val onJan8 = ScheduleDateCalculator.occurrencesOnDate(
            rules = listOf(burnable, resource),
            exceptionsByRuleId = exceptionsByRuleId,
            date = AppDate(2027, 1, 8),
        )
        assertEquals(1, onJan8.size)
        assertEquals("資源ごみ", onJan8.first().rule.name)
        assertTrue(onJan8.first().isSubstitute)
    }

    @Test
    fun examplePresets_includeSkipAndSubstituteExamples() {
        val ids = FreeTextRuleParser.EXAMPLE_PRESETS.map { it.id }.toSet()
        assertTrue("garbage_skip" in ids)
        assertTrue("garbage_substitute" in ids)
    }

    private fun gateFor(result: app.homepaper.prototype.domain.parser.FreeTextParseResult) =
        RegistrationBoardState.evaluateReviewGate(
            hasDocument = true,
            unreviewedRuleCount = result.draft.rules.count { it.needsReview || it.name.isBlank() },
            unreviewedFactCount = 0,
            unreviewedContactCount = 0,
            unreviewedExceptionCount = result.draft.exceptionOverrides.count { it.needsReview },
        )
}
