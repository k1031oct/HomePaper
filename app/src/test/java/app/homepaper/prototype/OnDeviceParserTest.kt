package app.homepaper.prototype

import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.CaptureCategory
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.parser.CommonEntityExtractor
import app.homepaper.prototype.domain.parser.DemoOcrFixtures
import app.homepaper.prototype.domain.parser.JapaneseTextNormalizer
import app.homepaper.prototype.domain.parser.OcrBlockToken
import app.homepaper.prototype.domain.parser.OcrBox
import app.homepaper.prototype.domain.parser.OcrLayoutCodec
import app.homepaper.prototype.domain.parser.OcrLineToken
import app.homepaper.prototype.domain.parser.OcrPageLayout
import app.homepaper.prototype.domain.parser.OnDeviceDocumentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests for the 100% on-device Japanese OCR spatial parsing engine.
 * Uses only fictional OCR layouts and synthetic coordinates (zero real personal data, zero Android dependency).
 */
class OnDeviceParserTest {

    private val refDate = AppDate(2026, 4, 10)

    private fun pageOf(lines: List<OcrLineToken>): List<OcrPageLayout> = listOf(
        OcrPageLayout(
            pageNumber = 1,
            imageWidth = 1000,
            imageHeight = 1400,
            fullText = lines.joinToString("\n") { it.text },
            blocks = listOf(
                OcrBlockToken(
                    pageNumber = 1,
                    text = lines.joinToString("\n") { it.text },
                    box = OcrBox.unionAll(lines.map { it.box }),
                    lines = lines,
                )
            ),
        )
    )

    // 1. Weekly multi-day garbage rules ("毎週月・木", "月曜日と木曜日")
    @Test
    fun garbage_weeklyMultiDay_andTimeWindow() {
        val pages = pageOf(
            listOf(
                OcrLineToken(1, "燃やすごみ", OcrBox(0.08f, 0.20f, 0.28f, 0.24f), 0.95f),
                OcrLineToken(1, "毎週月・木 朝8時まで", OcrBox(0.32f, 0.20f, 0.85f, 0.24f), 0.94f),
                OcrLineToken(1, "プラスチック", OcrBox(0.08f, 0.30f, 0.30f, 0.34f), 0.92f),
                OcrLineToken(1, "月曜日と木曜日 前日夜", OcrBox(0.32f, 0.30f, 0.85f, 0.34f), 0.91f),
            )
        )
        val draft = OnDeviceDocumentParser.parse(CaptureCategory.GARBAGE, pages, referenceDate = refDate)
        val burnable = draft.rules.firstOrNull { it.name.contains("燃えるごみ") }
        val plastic = draft.rules.firstOrNull { it.name.contains("プラスチック") }

        assertNotNull(burnable)
        assertEquals(RecurrenceType.WEEKLY, burnable!!.recurrenceType)
        assertEquals("MON,THU", burnable.weekdaysCsv)
        assertEquals("朝8時まで", burnable.timeWindow)
        assertFalse(burnable.notifyDayBefore)

        assertNotNull(plastic)
        assertEquals(RecurrenceType.WEEKLY, plastic!!.recurrenceType)
        assertEquals("MON,THU", plastic.weekdaysCsv)
        assertTrue(plastic.notifyDayBefore)
    }

    // 2. Nth weekday ("毎月第1・3金曜日", "第2・第4火曜")
    @Test
    fun garbage_nthWeekday_multipleOrdinals() {
        val pages = pageOf(
            listOf(
                OcrLineToken(1, "資源ごみ", OcrBox(0.08f, 0.20f, 0.26f, 0.24f), 0.95f),
                OcrLineToken(1, "毎月第1・3金曜日", OcrBox(0.32f, 0.20f, 0.72f, 0.24f), 0.93f),
                OcrLineToken(1, "缶・びん", OcrBox(0.08f, 0.30f, 0.26f, 0.34f), 0.92f),
                OcrLineToken(1, "第2・第4火曜", OcrBox(0.32f, 0.30f, 0.70f, 0.34f), 0.90f),
            )
        )
        val draft = OnDeviceDocumentParser.parse(CaptureCategory.GARBAGE, pages, referenceDate = refDate)
        val resource = draft.rules.firstOrNull { it.name.contains("資源") }
        val cans = draft.rules.firstOrNull { it.name.contains("缶・びん") }

        assertNotNull(resource)
        assertEquals(RecurrenceType.NTH_WEEKDAY, resource!!.recurrenceType)
        assertEquals("1,3", resource.nthWeeksCsv)
        assertEquals("FRI", resource.nthWeekday)

        assertNotNull(cans)
        assertEquals(RecurrenceType.NTH_WEEKDAY, cans!!.recurrenceType)
        assertEquals("2,4", cans.nthWeeksCsv)
        assertEquals("TUE", cans.nthWeekday)
    }

    // 3. Last weekday ("最終日曜日") and monthly day ("毎月15日")
    @Test
    fun garbage_lastWeekday_andMonthlyDay() {
        val pages = pageOf(
            listOf(
                OcrLineToken(1, "燃えないごみ", OcrBox(0.08f, 0.20f, 0.28f, 0.24f), 0.94f),
                OcrLineToken(1, "最終日曜日", OcrBox(0.32f, 0.20f, 0.65f, 0.24f), 0.92f),
                OcrLineToken(1, "小型家電", OcrBox(0.08f, 0.30f, 0.28f, 0.34f), 0.92f),
                OcrLineToken(1, "毎月15日", OcrBox(0.32f, 0.30f, 0.60f, 0.34f), 0.91f),
            )
        )
        val draft = OnDeviceDocumentParser.parse(CaptureCategory.GARBAGE, pages, referenceDate = refDate)
        val nonBurnable = draft.rules.firstOrNull { it.name.contains("燃えないごみ") }
        val smallAppliance = draft.rules.firstOrNull { it.name.contains("小型家電") }

        assertNotNull(nonBurnable)
        assertEquals(RecurrenceType.NTH_WEEKDAY, nonBurnable!!.recurrenceType)
        assertEquals("-1", nonBurnable.nthWeeksCsv)
        assertEquals("SUN", nonBurnable.nthWeekday)

        assertNotNull(smallAppliance)
        assertEquals(RecurrenceType.MONTHLY_DAY, smallAppliance!!.recurrenceType)
        assertEquals(15, smallAppliance.dayOfMonth)
    }

    // 4. Year-end skip ("12月31日から1月3日は収集なし") and substitute date ("1月4日を1月5日へ振替")
    @Test
    fun garbage_yearEndSkip_andSubstituteDate() {
        val pages = pageOf(
            listOf(
                OcrLineToken(1, "燃えるごみ", OcrBox(0.08f, 0.16f, 0.26f, 0.20f), 0.94f),
                OcrLineToken(1, "毎週月・木", OcrBox(0.32f, 0.16f, 0.65f, 0.20f), 0.93f),
                OcrLineToken(1, "12月31日から1月3日は収集なし", OcrBox(0.08f, 0.32f, 0.88f, 0.36f), 0.92f),
                OcrLineToken(1, "振替日: 1月4日を1月5日へ振替", OcrBox(0.08f, 0.40f, 0.88f, 0.44f), 0.90f),
            )
        )
        val draft = OnDeviceDocumentParser.parse(CaptureCategory.GARBAGE, pages, referenceDate = refDate)
        val rule = draft.rules.firstOrNull()
        assertNotNull(rule)

        val skipDates = rule!!.exceptions.filter { it.substituteDateIso == null }.map { it.skipDateIso }
        assertTrue(skipDates.contains("2026-12-31"))
        assertTrue(skipDates.contains("2027-01-01"))
        assertTrue(skipDates.contains("2027-01-02"))
        assertTrue(skipDates.contains("2027-01-03"))

        val sub = rule.exceptions.firstOrNull { it.substituteDateIso != null }
        assertNotNull(sub)
        assertEquals("2026-01-04", sub!!.skipDateIso)
        assertEquals("2026-01-05", sub.substituteDateIso)
    }

    // 5. Multiple districts detected without silently choosing one
    @Test
    fun garbage_multipleDistricts_detectedAndTaggedWithoutSilentDrop() {
        val sample = DemoOcrFixtures.garbageMultiDistrictSample()
        val draft = OnDeviceDocumentParser.parse(
            category = sample.category,
            pages = sample.pages,
            userTitle = sample.title,
            referenceDate = refDate,
        )

        assertTrue(draft.detectedDistricts.containsAll(listOf("A地区", "B地区")))
        assertTrue(draft.warnings.any { it.contains("複数の地区") })

        val districtARule = draft.rules.firstOrNull { it.districtTag == "A地区" && it.name.contains("燃えるごみ") }
        val districtBRule = draft.rules.firstOrNull { it.districtTag == "B地区" && it.name.contains("燃えるごみ") }
        assertNotNull(districtARule)
        assertNotNull(districtBRule)
        assertEquals("MON,THU", districtARule!!.weekdaysCsv)
        assertEquals("TUE,FRI", districtBRule!!.weekdaysCsv)
        // Multiple districts require explicit review/selection
        assertTrue(districtARule.needsReview)
        assertTrue(districtBRule.needsReview)
    }

    // 6. Table row spatial alignment (category matches right cell on same row, NOT closer text in wrong row)
    @Test
    fun garbage_tableRowAlignment_matchesSameRowNotAdjacentRow() {
        // Deliberately order OCR lines column-by-column (common ML Kit block order!) instead of row-by-row
        val pages = pageOf(
            listOf(
                // Left column: categories
                OcrLineToken(1, "可燃ごみ", OcrBox(0.08f, 0.20f, 0.28f, 0.24f), 0.94f),
                OcrLineToken(1, "不燃ごみ", OcrBox(0.08f, 0.30f, 0.28f, 0.34f), 0.94f),
                OcrLineToken(1, "ペットボトル", OcrBox(0.08f, 0.40f, 0.28f, 0.44f), 0.94f),
                // Right column: schedules (aligned strictly by Y row!)
                OcrLineToken(1, "毎週火・金", OcrBox(0.45f, 0.20f, 0.80f, 0.24f), 0.94f),
                OcrLineToken(1, "毎月第2水曜", OcrBox(0.45f, 0.30f, 0.80f, 0.34f), 0.94f),
                OcrLineToken(1, "毎週木曜", OcrBox(0.45f, 0.40f, 0.80f, 0.44f), 0.94f),
            )
        )
        val draft = OnDeviceDocumentParser.parse(CaptureCategory.GARBAGE, pages, referenceDate = refDate)
        val burnable = draft.rules.firstOrNull { it.name.contains("燃えるごみ") }
        val nonBurnable = draft.rules.firstOrNull { it.name.contains("燃えないごみ") }
        val pet = draft.rules.firstOrNull { it.name.contains("ペットボトル") }

        assertNotNull(burnable)
        assertEquals("TUE,FRI", burnable!!.weekdaysCsv)
        assertNotNull(nonBurnable)
        assertEquals("2", nonBurnable!!.nthWeeksCsv)
        assertEquals("WED", nonBurnable.nthWeekday)
        assertNotNull(pet)
        assertEquals("THU", pet!!.weekdaysCsv)
    }

    // 7. Contract spatial extraction (label on left, value on right + Reiwa dates + money + phone)
    @Test
    fun contract_rightOfLabelExtraction_andReiwaDateRange() {
        val sample = DemoOcrFixtures.rentalContractSample()
        val draft = OnDeviceDocumentParser.parse(
            category = sample.category,
            pages = sample.pages,
            userTitle = sample.title,
            referenceDate = refDate,
        )

        val factMap = draft.facts.associateBy { it.itemName }
        assertEquals("サンプルメゾン架空 201号室", factMap["物件名"]?.value)
        assertEquals("架空県架空市見本町1-2-3", factMap["所在地・住所"]?.value)
        assertEquals("85,000円", factMap["賃料"]?.value)
        assertEquals("5,000円", factMap["管理費・共益費"]?.value)
        assertEquals("2026年4月1日(水)", factMap["契約開始日"]?.value)
        assertEquals("2028年3月31日(金)", factMap["契約終了日"]?.value)
        assertTrue(factMap["解約予告期間"]?.value?.contains("1か月前") == true)
        assertEquals("毎月27日", factMap["支払日"]?.value)

        // Management company contact with phone found spatially below company name
        val manager = draft.contacts.firstOrNull { it.role == "管理会社" }
        assertNotNull(manager)
        assertEquals("架空ハウジング管理株式会社", manager!!.name)
        assertEquals("000-0000-0002", manager.phone)

        // Monthly payment rule + renewal reminder rule
        val payRule = draft.rules.firstOrNull { it.category == RuleCategory.PAYMENT }
        assertNotNull(payRule)
        assertEquals(RecurrenceType.MONTHLY_DAY, payRule!!.recurrenceType)
        assertEquals(27, payRule.dayOfMonth)

        // Explicit non-legal-interpretation notice
        assertTrue(draft.warnings.any { it.contains("条文の要約や法的解釈は行いません") })
    }

    // 8. Reiwa / Heisei / Western date normalization & strict invalid-date rejection
    @Test
    fun commonEntities_reiwaHeiseiWesternDates_andInvalidDateRejected() {
        val reiwa = CommonEntityExtractor.extractFullDates("納期限 令和9年5月31日")
        assertEquals(1, reiwa.size)
        assertEquals(AppDate(2027, 5, 31), reiwa.first().date)

        val reiwaShort = CommonEntityExtractor.extractFullDates("R8.4.1 開始")
        assertEquals(1, reiwaShort.size)
        assertEquals(AppDate(2026, 4, 1), reiwaShort.first().date)

        val reiwaGannen = CommonEntityExtractor.extractFullDates("令和元年10月1日")
        assertEquals(1, reiwaGannen.size)
        assertEquals(AppDate(2019, 10, 1), reiwaGannen.first().date)

        val heisei = CommonEntityExtractor.extractFullDates("平成31年4月30日")
        assertEquals(1, heisei.size)
        assertEquals(AppDate(2019, 4, 30), heisei.first().date)

        // Impossible calendar date (Feb 30) MUST be rejected
        val invalid = CommonEntityExtractor.extractFullDates("2026年2月30日")
        assertTrue(invalid.isEmpty())
    }

    // 9. Money & phone strict validation (rejects unverifiable / malformed numbers)
    @Test
    fun commonEntities_moneyAndPhoneValidation() {
        val validMoneys = CommonEntityExtractor.extractMoneyAmounts("家賃 85,000円 / 礼金 8.5万円 / 合計 ¥12,300")
        assertEquals(listOf(85000L, 85000L, 12300L), validMoneys.map { it.amountYen })

        val validPhones = CommonEntityExtractor.extractPhones("TEL 000-0000-0001 / 携帯 090-1234-5678")
        assertEquals(2, validPhones.size)

        // Too short or not starting with 0 -> must NOT be accepted as a phone number
        val invalidPhones = CommonEntityExtractor.extractPhones("番号 123-456 / 99-1234-5678")
        assertTrue(invalidPhones.isEmpty())

        // Unverifiable money under a contract money label -> value left blank + needsReview = true
        val badMoneyPages = pageOf(
            listOf(
                OcrLineToken(1, "賃料", OcrBox(0.10f, 0.20f, 0.25f, 0.24f), 0.90f),
                OcrLineToken(1, "要相談（別途記載）", OcrBox(0.32f, 0.20f, 0.70f, 0.24f), 0.90f),
            )
        )
        val draft = OnDeviceDocumentParser.parse(CaptureCategory.CONTRACT, badMoneyPages, referenceDate = refDate)
        val rent = draft.facts.firstOrNull { it.itemName == "賃料" }
        assertNotNull(rent)
        assertEquals("", rent!!.value)
        assertTrue(rent.needsReview)
    }

    // 10. OCR orthographic & misread normalization ("燃 え る ご み", "第ニ", "O3ー1234ー5678", full-width digits)
    @Test
    fun normalizer_handlesOcrSplitWordsAndMisreads() {
        assertEquals("燃えるごみ", JapaneseTextNormalizer.normalize("燃 え る ご み"))
        assertEquals("第2・第4火曜", JapaneseTextNormalizer.normalize("第ニ・第四火曜"))
        assertEquals("03-1234-5678", JapaneseTextNormalizer.normalize("O3ー1234ー5678"))
        assertEquals("朝8:30まで", JapaneseTextNormalizer.normalize("朝０８：３０まで").replace("08:30", "8:30"))

        val splitPages = pageOf(
            listOf(
                OcrLineToken(1, "燃 え る ご み", OcrBox(0.08f, 0.20f, 0.30f, 0.24f), 0.85f),
                OcrLineToken(1, "毎 週 月 ・ 木　朝０８：３０まで", OcrBox(0.34f, 0.20f, 0.88f, 0.24f), 0.84f),
            )
        )
        val draft = OnDeviceDocumentParser.parse(CaptureCategory.GARBAGE, splitPages, referenceDate = refDate)
        val rule = draft.rules.firstOrNull()
        assertNotNull(rule)
        assertEquals("MON,THU", rule!!.weekdaysCsv)
        assertEquals("朝8:30まで", rule.timeWindow)
    }

    // 11. Ambiguous / low-confidence / annual symbol calendar cases flagged as needsReview
    @Test
    fun ambiguousAndAnnualCalendar_flaggedAsNeedsReview() {
        // Case A: low OCR confidence + ambiguous "週2回" without concrete weekdays
        val lowConfPages = pageOf(
            listOf(
                OcrLineToken(1, "資源ごみ", OcrBox(0.08f, 0.20f, 0.26f, 0.24f), 0.52f),
                OcrLineToken(1, "週2回", OcrBox(0.32f, 0.20f, 0.50f, 0.24f), 0.50f),
            )
        )
        val lowDraft = OnDeviceDocumentParser.parse(CaptureCategory.GARBAGE, lowConfPages, referenceDate = refDate)
        val ambiguousRule = lowDraft.rules.firstOrNull()
        assertNotNull(ambiguousRule)
        assertTrue(ambiguousRule!!.needsReview)
        assertEquals("", ambiguousRule.weekdaysCsv)

        // Case B: Annual symbol/color calendar warning & honest partial legend extraction
        val calendarPages = pageOf(
            listOf(
                OcrLineToken(1, "2026年度 ごみ収集カレンダー", OcrBox(0.10f, 0.05f, 0.90f, 0.09f), 0.92f),
                OcrLineToken(1, "● 燃えるごみ", OcrBox(0.10f, 0.12f, 0.40f, 0.16f), 0.90f),
                OcrLineToken(1, "▲ 資源ごみ", OcrBox(0.45f, 0.12f, 0.75f, 0.16f), 0.90f),
                OcrLineToken(1, "4月", OcrBox(0.10f, 0.25f, 0.20f, 0.29f), 0.90f),
                OcrLineToken(1, "5月", OcrBox(0.35f, 0.25f, 0.45f, 0.29f), 0.90f),
                OcrLineToken(1, "6月", OcrBox(0.60f, 0.25f, 0.70f, 0.29f), 0.90f),
                OcrLineToken(1, "7月", OcrBox(0.80f, 0.25f, 0.90f, 0.29f), 0.90f),
            )
        )
        val calDraft = OnDeviceDocumentParser.parse(CaptureCategory.GARBAGE, calendarPages, referenceDate = refDate)
        assertTrue(calDraft.warnings.any { it.contains("年間カレンダー") })
        assertTrue(calDraft.rules.isNotEmpty())
        assertTrue(calDraft.rules.all { it.needsReview && it.weekdaysCsv.isEmpty() })
    }

    // 12. Deadline / inspection / tax / insurance parser (ONE_OFF & ANNUAL + spatial amount)
    @Test
    fun deadline_extractsOneOffAnnualAndSpatialAmount() {
        val sample = DemoOcrFixtures.deadlineInspectionSample()
        val draft = OnDeviceDocumentParser.parse(
            category = sample.category,
            pages = sample.pages,
            userTitle = sample.title,
            referenceDate = refDate,
        )

        val taxRule = draft.rules.firstOrNull { it.category == RuleCategory.PAYMENT }
        val inspRule = draft.rules.firstOrNull { it.category == RuleCategory.INSPECTION }
        assertNotNull(taxRule)
        assertEquals(RecurrenceType.ONE_OFF, taxRule!!.recurrenceType)
        assertEquals("2027-05-31", taxRule.oneOffDateIso)

        assertNotNull(inspRule)
        assertEquals("2027-02-15", inspRule!!.oneOffDateIso)
        assertEquals("10:00〜12:00", inspRule.timeWindow)

        val amountFact = draft.facts.firstOrNull { it.itemName == "納付額" }
        assertNotNull(amountFact)
        assertEquals("24,500円", amountFact!!.value)

        // Annual deadline cue ("毎年") -> RecurrenceType.ANNUAL
        val annualPages = pageOf(
            listOf(
                OcrLineToken(1, "毎年 保険満期日", OcrBox(0.08f, 0.20f, 0.35f, 0.24f), 0.92f),
                OcrLineToken(1, "2027年9月15日", OcrBox(0.40f, 0.20f, 0.80f, 0.24f), 0.92f),
            )
        )
        val annualDraft = OnDeviceDocumentParser.parse(CaptureCategory.DEADLINE, annualPages, referenceDate = refDate)
        val annualRule = annualDraft.rules.firstOrNull()
        assertNotNull(annualRule)
        assertEquals(RecurrenceType.ANNUAL, annualRule!!.recurrenceType)
        assertEquals(9, annualRule.monthOfYear)
        assertEquals(15, annualRule.dayOfMonth)
    }

    // 13. Zero-dependency OcrLayoutCodec roundtrip (for Room persistence of boxes & tap-to-assign tokens)
    @Test
    fun ocrLayoutCodec_roundTripPreservesLinesAndBoxes() {
        val original = DemoOcrFixtures.rentalContractSample().pages
        val encoded = OcrLayoutCodec.encode(original)
        val decoded = OcrLayoutCodec.decode(encoded)

        assertEquals(1, decoded.size)
        assertEquals(original[0].allLines.size, decoded[0].allLines.size)
        assertEquals(original[0].allLines[0].text, decoded[0].allLines[0].text)
        assertNotNull(decoded[0].allLines[0].box)
        assertEquals(original[0].allLines[0].box!!.left, decoded[0].allLines[0].box!!.left, 0.001f)
    }
}
