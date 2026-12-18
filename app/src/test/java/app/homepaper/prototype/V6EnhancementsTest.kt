package app.homepaper.prototype

import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.entitlement.AppScreenZone
import app.homepaper.prototype.domain.entitlement.EntitlementPolicy
import app.homepaper.prototype.domain.entitlement.EntitlementSource
import app.homepaper.prototype.domain.entitlement.ProEntitlementState
import app.homepaper.prototype.domain.parser.FreeTextRuleParser
import app.homepaper.prototype.domain.security.SigningFingerprintFormatter
import app.homepaper.prototype.domain.security.SigningFingerprintReadResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V6EnhancementsTest {

    private val refDate = AppDate(2026, 6, 15)

    // -------------------------------------------------------------------------
    // 1. Free-Text Parser: 6 required examples + odd-month schedule calculation
    // -------------------------------------------------------------------------

    @Test
    fun freeText_burnableWeeklyMonThu() {
        val result = FreeTextRuleParser.parse("燃えるゴミは月曜と木曜", referenceDate = refDate)
        assertEquals(1, result.parsedItems.size)
        assertEquals(0, result.ambiguousItems.size)
        assertEquals(0, result.unparsedLines.size)

        val rule = result.parsedItems.first().rule
        assertEquals(RuleCategory.GARBAGE, rule.category)
        assertEquals(RecurrenceType.WEEKLY, rule.recurrenceType)
        assertEquals("MON,THU", rule.weekdaysCsv)
        assertFalse(rule.needsReview)
        assertTrue(rule.name.isNotBlank())
    }

    @Test
    fun freeText_resourceNth2And4Wed() {
        val result = FreeTextRuleParser.parse("資源ごみ 第2・第4水曜", referenceDate = refDate)
        assertEquals(1, result.parsedItems.size)
        assertEquals(0, result.ambiguousItems.size)

        val rule = result.parsedItems.first().rule
        assertEquals(RuleCategory.GARBAGE, rule.category)
        assertEquals(RecurrenceType.NTH_WEEKDAY, rule.recurrenceType)
        assertEquals("2,4", rule.nthWeeksCsv)
        assertEquals("WED", rule.nthWeekday)
        assertEquals("", rule.monthParity)
        assertFalse(rule.needsReview)
    }

    @Test
    fun freeText_bulkyOddMonth4thThu_andScheduleCalculatorMatchesOnlyOddMonths() {
        val result = FreeTextRuleParser.parse("粗大ごみ 奇数月の第4木曜", referenceDate = refDate)
        assertEquals(1, result.parsedItems.size)
        assertEquals(0, result.ambiguousItems.size)

        val rule = result.parsedItems.first().rule
        assertEquals(RuleCategory.GARBAGE, rule.category)
        assertEquals(RecurrenceType.NTH_WEEKDAY, rule.recurrenceType)
        assertEquals("4", rule.nthWeeksCsv)
        assertEquals("THU", rule.nthWeekday)
        assertEquals("ODD", rule.monthParity)
        assertFalse(rule.needsReview)

        val entity = ScheduleRuleEntity(
            name = rule.name,
            category = rule.category.name,
            recurrenceType = rule.recurrenceType.name,
            nthWeeksCsv = rule.nthWeeksCsv,
            nthWeekday = rule.nthWeekday,
            monthParity = rule.monthParity,
        )
        // 2026-01-22 is 4th Thursday of January (odd month -> match)
        assertTrue(ScheduleDateCalculator.matchesBaseRecurrence(entity, AppDate(2026, 1, 22)))
        // 2026-02-26 is 4th Thursday of February (even month -> must NOT match)
        assertFalse(ScheduleDateCalculator.matchesBaseRecurrence(entity, AppDate(2026, 2, 26)))
        // 2026-03-26 is 4th Thursday of March (odd month -> match)
        assertTrue(ScheduleDateCalculator.matchesBaseRecurrence(entity, AppDate(2026, 3, 26)))
        // 2026-04-23 is 4th Thursday of April (even month -> must NOT match)
        assertFalse(ScheduleDateCalculator.matchesBaseRecurrence(entity, AppDate(2026, 4, 23)))
    }

    @Test
    fun freeText_rentMonthly27th() {
        val result = FreeTextRuleParser.parse("家賃 毎月27日", referenceDate = refDate)
        assertEquals(1, result.parsedItems.size)
        assertEquals(0, result.ambiguousItems.size)

        val rule = result.parsedItems.first().rule
        assertEquals(RuleCategory.PAYMENT, rule.category)
        assertEquals(RecurrenceType.MONTHLY_DAY, rule.recurrenceType)
        assertEquals(27, rule.dayOfMonth)
        assertEquals("家賃", rule.name)
        assertFalse(rule.needsReview)
    }

    @Test
    fun freeText_contractRenewalFullDateJapanese() {
        val result = FreeTextRuleParser.parse("契約更新 2027年3月31日", referenceDate = refDate)
        assertEquals(1, result.parsedItems.size)
        assertEquals(0, result.ambiguousItems.size)

        val rule = result.parsedItems.first().rule
        assertEquals(RuleCategory.RENEWAL, rule.category)
        assertEquals(RecurrenceType.ONE_OFF, rule.recurrenceType)
        assertEquals("2027-03-31", rule.oneOffDateIso)
        assertEquals("契約更新", rule.name)
        assertFalse(rule.needsReview)
    }

    @Test
    fun freeText_fireInsuranceSlashDateWithDeadlineWord() {
        val result = FreeTextRuleParser.parse("火災保険 2028/4/1まで", referenceDate = refDate)
        assertEquals(1, result.parsedItems.size)
        assertEquals(0, result.ambiguousItems.size)

        val rule = result.parsedItems.first().rule
        assertEquals(RuleCategory.RENEWAL, rule.category)
        assertEquals(RecurrenceType.ONE_OFF, rule.recurrenceType)
        assertEquals("2028-04-01", rule.oneOffDateIso)
        assertEquals("火災保険", rule.name)
        assertFalse(rule.needsReview)
    }

    @Test
    fun freeText_multiLineMixedSeparatesParsedAmbiguousUnparsedAndKeepsRawText() {
        val raw = listOf(
            "燃えるゴミは月曜と木曜 朝8時まで",
            "家賃 毎月27日",
            "火災保険 4/1まで",
            "管理会社 03-1234-5678",
            "メモ：玄関の電球はE26",
        ).joinToString("\n")

        val result = FreeTextRuleParser.parse(raw, referenceDate = refDate)
        assertEquals(raw, result.rawText)
        assertEquals(2, result.parsedItems.size)
        assertEquals(1, result.ambiguousItems.size)
        assertEquals(1, result.contacts.size)
        assertEquals(1, result.unparsedLines.size)
        assertEquals(3, result.draft.rules.size)
        assertTrue(result.ambiguousItems.first().rule.needsReview)
        assertEquals("メモ：玄関の電球はE26", result.unparsedLines.first().sourceText)
    }

    @Test
    fun freeText_ambiguousInputsMarkedNeedsReview() {
        val yearOmitted = FreeTextRuleParser.parse("火災保険 4/1まで", referenceDate = refDate)
        assertEquals(0, yearOmitted.parsedItems.size)
        assertEquals(1, yearOmitted.ambiguousItems.size)
        assertTrue(yearOmitted.ambiguousItems.first().rule.needsReview)

        val noWeekday = FreeTextRuleParser.parse("燃えるゴミ 週2回", referenceDate = refDate)
        assertEquals(0, noWeekday.parsedItems.size)
        assertEquals(1, noWeekday.ambiguousItems.size)
        assertTrue(noWeekday.ambiguousItems.first().rule.needsReview)

        val noTitle = FreeTextRuleParser.parse("2027/05/01", referenceDate = refDate)
        assertEquals(0, noTitle.parsedItems.size)
        assertEquals(1, noTitle.ambiguousItems.size)
        assertTrue(noTitle.ambiguousItems.first().rule.needsReview)
    }

    @Test
    fun freeText_unparseableLineProducesNoRules() {
        val result = FreeTextRuleParser.parse("メモ：玄関の電球はE26", referenceDate = refDate)
        assertEquals(0, result.totalRuleCount)
        assertEquals(1, result.unparsedLines.size)
        assertFalse(result.hasAnyCandidate)
    }

    // -------------------------------------------------------------------------
    // 2. Signing Certificate Fingerprint Formatter (synthetic test bytes only)
    // -------------------------------------------------------------------------

    @Test
    fun signingFingerprintFormatter_formatsUppercaseColonHexAndHandlesMultipleSigners() {
        val syntheticCertA = "synthetic-test-certificate-alpha".toByteArray(Charsets.UTF_8)
        val syntheticCertB = "synthetic-test-certificate-beta".toByteArray(Charsets.UTF_8)

        val single = SigningFingerprintFormatter.fromCertificateBytesList(
            packageName = "app.homepaper.prototype",
            certBytesList = listOf(syntheticCertA),
        )
        assertTrue(single is SigningFingerprintReadResult.Success)
        val success = single as SigningFingerprintReadResult.Success
        assertEquals("app.homepaper.prototype", success.packageName)
        assertFalse(success.hasMultipleSigners)
        assertEquals(1, success.certificates.size)

        val cert = success.certificates.first()
        val sha1Regex = Regex("""^([0-9A-F]{2}:){19}[0-9A-F]{2}$""")
        val sha256Regex = Regex("""^([0-9A-F]{2}:){31}[0-9A-F]{2}$""")
        assertTrue("SHA-1 format mismatch: ${cert.sha1}", sha1Regex.matches(cert.sha1))
        assertTrue("SHA-256 format mismatch: ${cert.sha256}", sha256Regex.matches(cert.sha256))
        assertEquals(59, cert.sha1.length)
        assertEquals(95, cert.sha256.length)

        val multi = SigningFingerprintFormatter.fromCertificateBytesList(
            packageName = "app.homepaper.prototype",
            certBytesList = listOf(syntheticCertA, syntheticCertB),
        )
        assertTrue(multi is SigningFingerprintReadResult.Success)
        val multiSuccess = multi as SigningFingerprintReadResult.Success
        assertTrue(multiSuccess.hasMultipleSigners)
        assertEquals(2, multiSuccess.certificates.size)
    }

    @Test
    fun signingFingerprintFormatter_returnsUnavailableWhenEmpty() {
        val result = SigningFingerprintFormatter.fromCertificateBytesList(
            packageName = "app.homepaper.prototype",
            certBytesList = emptyList(),
        )
        assertTrue(result is SigningFingerprintReadResult.Unavailable)
        val unavailable = result as SigningFingerprintReadResult.Unavailable
        assertEquals("app.homepaper.prototype", unavailable.packageName)
        assertTrue(unavailable.reason.isNotBlank())
    }

    // -------------------------------------------------------------------------
    // 3. Centralized Entitlement Policy & Ad Placement Boundaries
    // -------------------------------------------------------------------------

    @Test
    fun entitlementPolicy_freeStateShowsBannerOnlyOnFourDailyZones() {
        val freeState = ProEntitlementState(
            hasProAccess = false,
            source = EntitlementSource.PROTOTYPE_PREVIEW_FREE,
            isPrototypeBackupBypassActive = false,
        )

        val allowedZones = setOf(
            AppScreenZone.DAILY_HOME,
            AppScreenZone.DAILY_DOCUMENTS,
            AppScreenZone.DAILY_INFO,
            AppScreenZone.DAILY_RULES,
        )
        val forbiddenZones = setOf(
            AppScreenZone.CAPTURE_FLOW,
            AppScreenZone.TEXT_INPUT_FLOW,
            AppScreenZone.REVIEW_CONFIRM,
            AppScreenZone.DOCUMENT_DETAIL,
            AppScreenZone.MUNICIPALITY_FLOW,
            AppScreenZone.SETTINGS_AND_LICENSES,
            AppScreenZone.TUTORIAL,
            AppScreenZone.NOTIFICATION_OR_WIDGET,
        )

        allowedZones.forEach { zone ->
            val decision = EntitlementPolicy.evaluate(freeState, zone)
            assertTrue("Expected banner on $zone when free", decision.shouldShowAdBanner)
            assertFalse(decision.isDriveBackupEntitled)
            assertFalse(decision.canExecuteDriveBackup)
        }

        forbiddenZones.forEach { zone ->
            val decision = EntitlementPolicy.evaluate(freeState, zone)
            assertFalse("Banner MUST NOT appear on $zone", decision.shouldShowAdBanner)
            assertFalse(decision.isDriveBackupEntitled)
        }
    }

    @Test
    fun entitlementPolicy_proStateHidesBannerEverywhereAndUnlocksDriveBackup() {
        val proState = ProEntitlementState(
            hasProAccess = true,
            source = EntitlementSource.FUTURE_PLAY_BILLING,
            isPrototypeBackupBypassActive = false,
        )

        AppScreenZone.entries.forEach { zone ->
            val decision = EntitlementPolicy.evaluate(proState, zone)
            assertFalse("Banner MUST NOT appear on $zone when Pro", decision.shouldShowAdBanner)
            assertTrue(decision.isDriveBackupEntitled)
            assertTrue(decision.canExecuteDriveBackup)
        }
    }

    @Test
    fun entitlementPolicy_routeToZoneMappingMatchesAllAppRoutes() {
        assertEquals(AppScreenZone.DAILY_HOME, EntitlementPolicy.zoneForRoute("home"))
        assertEquals(AppScreenZone.DAILY_DOCUMENTS, EntitlementPolicy.zoneForRoute("documents"))
        assertEquals(AppScreenZone.DAILY_INFO, EntitlementPolicy.zoneForRoute("info"))
        assertEquals(AppScreenZone.DAILY_RULES, EntitlementPolicy.zoneForRoute("rules"))
        assertEquals(AppScreenZone.CAPTURE_FLOW, EntitlementPolicy.zoneForRoute("capture"))
        assertEquals(AppScreenZone.TEXT_INPUT_FLOW, EntitlementPolicy.zoneForRoute("text_input"))
        assertEquals(AppScreenZone.REVIEW_CONFIRM, EntitlementPolicy.zoneForRoute("review/{docId}"))
        assertEquals(AppScreenZone.DOCUMENT_DETAIL, EntitlementPolicy.zoneForRoute("document_detail/{docId}"))
        assertEquals(AppScreenZone.MUNICIPALITY_FLOW, EntitlementPolicy.zoneForRoute("municipality"))
        assertEquals(AppScreenZone.SETTINGS_AND_LICENSES, EntitlementPolicy.zoneForRoute("settings"))
        assertEquals(AppScreenZone.SETTINGS_AND_LICENSES, EntitlementPolicy.zoneForRoute("licenses"))
        assertEquals(AppScreenZone.TUTORIAL, EntitlementPolicy.zoneForRoute("tutorial"))
    }
}
