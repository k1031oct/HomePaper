package app.homepaper.prototype.data

import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.data.local.HomePaperDao
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.AppWeekday
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory

/**
 * Inserts clearly-labeled fictional dummy records for UI/notification/widget testing.
 * Contains ZERO real personal info, addresses, phone numbers, contracts, or bank accounts.
 */
object DummyDataSeeder {

    suspend fun insertDummyData(dao: HomePaperDao, today: AppDate = AppDate.today()) {
        // Avoid duplicating dummy data if already inserted
        dao.deleteDummyExceptions()
        dao.deleteDummyRules()
        dao.deleteDummyContacts()
        dao.deleteDummyFacts()
        dao.deleteDummyDocuments()

        val garbageDocId = dao.insertDocument(
            DocumentEntity(
                title = "【ダミー】架空市 ごみ収集カレンダー（見本）",
                docType = DocumentType.GARBAGE_GUIDE.name,
                imagePathsJoined = "",
                ocrFullText = """
                    【ダミーデータ・架空の書類見本】
                    架空市 環境課 ごみ分別・収集日程表
                    ・燃えるごみ：毎週（当日曜日・3日後曜日）朝8:30まで
                    ・資源ごみ（びん・かん・ペットボトル）：毎月 第2・第4水曜日 朝8:30まで
                    ・不燃・金属ごみ：毎月 最終金曜日 朝8:30まで
                    ・年末年始および祝日振替あり（振替例外サンプル設定済み）
                """.trimIndent(),
                isConfirmed = true,
                isDummy = true,
                extractionSourceNote = "動作確認用の架空ダミーデータ（一括削除可能）",
            )
        )

        val leaseDocId = dao.insertDocument(
            DocumentEntity(
                title = "【ダミー】架空レジデンス 入居案内・点検予定（見本）",
                docType = DocumentType.MOVE_IN_GUIDE.name,
                imagePathsJoined = "",
                ocrFullText = """
                    【ダミーデータ・架空の書類見本】
                    架空物件管理センター 入居のしおり
                    ・家賃口座振替：毎月27日
                    ・消防設備点検：直近の単発予定
                    ・火災保険・契約更新確認：毎年更新月
                    ※すべて架空のダミー情報です。実在の住所・連絡先ではありません。
                """.trimIndent(),
                isConfirmed = true,
                isDummy = true,
                extractionSourceNote = "動作確認用の架空ダミーデータ（一括削除可能）",
            )
        )

        // Make sure "today" has a garbage rule so the user can immediately verify the big "今日は〇〇ゴミの日" card & widget!
        val todayWd = today.dayOfWeek
        val secondWd = today.plusDays(3).dayOfWeek
        val tomorrowWd = today.plusDays(1).dayOfWeek

        val burnableRuleId = dao.insertRule(
            ScheduleRuleEntity(
                documentId = garbageDocId,
                name = "【ダミー】燃えるごみ",
                category = RuleCategory.GARBAGE.name,
                recurrenceType = RecurrenceType.WEEKLY.name,
                weekdaysCsv = AppWeekday.toCsv(listOf(todayWd, secondWd)),
                timeWindow = "朝8:30まで",
                notifyHour = 7,
                notifyMinute = 30,
                notifyDayBefore = false,
                enabled = true,
                needsReview = false,
                isConfirmed = true,
                isDummy = true,
                sourceType = "DUMMY",
            )
        )

        // Weekly rule for tomorrow as well (to show 明日 on Home)
        val plasticRuleId = dao.insertRule(
            ScheduleRuleEntity(
                documentId = garbageDocId,
                name = "【ダミー】プラスチック資源",
                category = RuleCategory.GARBAGE.name,
                recurrenceType = RecurrenceType.WEEKLY.name,
                weekdaysCsv = AppWeekday.toCsv(listOf(tomorrowWd)),
                timeWindow = "朝8:30まで",
                notifyHour = 20,
                notifyMinute = 0,
                notifyDayBefore = true,
                enabled = true,
                needsReview = false,
                isConfirmed = true,
                isDummy = true,
                sourceType = "DUMMY",
            )
        )

        // Nth weekday rule (2nd & 4th Wednesday)
        dao.insertRule(
            ScheduleRuleEntity(
                documentId = garbageDocId,
                name = "【ダミー】びん・かん・古紙（第2・第4）",
                category = RuleCategory.GARBAGE.name,
                recurrenceType = RecurrenceType.NTH_WEEKDAY.name,
                nthWeeksCsv = "2,4",
                nthWeekday = AppWeekday.WED.code,
                timeWindow = "朝8:30まで",
                notifyHour = 7,
                notifyMinute = 0,
                notifyDayBefore = false,
                enabled = true,
                needsReview = false,
                isConfirmed = true,
                isDummy = true,
                sourceType = "DUMMY",
            )
        )

        // Last weekday rule (-1 = 最終金曜)
        dao.insertRule(
            ScheduleRuleEntity(
                documentId = garbageDocId,
                name = "【ダミー】不燃・金属ごみ（最終）",
                category = RuleCategory.GARBAGE.name,
                recurrenceType = RecurrenceType.NTH_WEEKDAY.name,
                nthWeeksCsv = "-1",
                nthWeekday = AppWeekday.FRI.code,
                timeWindow = "朝8:30まで",
                notifyHour = 7,
                notifyMinute = 0,
                notifyDayBefore = false,
                enabled = true,
                needsReview = false,
                isConfirmed = true,
                isDummy = true,
                sourceType = "DUMMY",
            )
        )

        // Skip & substitute exception on next week's burnable garbage
        val nextWeekSameDay = today.plusDays(7)
        val substitutedDay = today.plusDays(8)
        dao.insertException(
            ScheduleExceptionEntity(
                ruleId = burnableRuleId,
                skipDateIso = nextWeekSameDay.toIsoString(),
                substituteDateIso = substitutedDay.toIsoString(),
                reason = "【ダミー】祝日休止のため翌日へ振替",
                isDummy = true,
            )
        )
        // Skip-only example on plasticRule 2 weeks ahead
        dao.insertException(
            ScheduleExceptionEntity(
                ruleId = plasticRuleId,
                skipDateIso = today.plusDays(15).toIsoString(),
                substituteDateIso = null,
                reason = "【ダミー】特別休止日（振替なし）",
                isDummy = true,
            )
        )

        // Upcoming one-off inspection deadline (in 5 days)
        val inspectionDate = today.plusDays(5)
        dao.insertRule(
            ScheduleRuleEntity(
                documentId = leaseDocId,
                name = "【ダミー】消防設備・ガス点検立会い",
                category = RuleCategory.INSPECTION.name,
                recurrenceType = RecurrenceType.ONE_OFF.name,
                oneOffDateIso = inspectionDate.toIsoString(),
                timeWindow = "10:00〜12:00",
                notifyHour = 8,
                notifyMinute = 30,
                notifyDayBefore = false,
                enabled = true,
                needsReview = false,
                isConfirmed = true,
                isDummy = true,
                sourceType = "DUMMY",
            )
        )

        // Monthly payment rule (27th)
        dao.insertRule(
            ScheduleRuleEntity(
                documentId = leaseDocId,
                name = "【ダミー】家賃口座残高の確認",
                category = RuleCategory.PAYMENT.name,
                recurrenceType = RecurrenceType.MONTHLY_DAY.name,
                dayOfMonth = 27,
                timeWindow = "前日までに残高確認",
                notifyHour = 19,
                notifyMinute = 0,
                notifyDayBefore = true,
                enabled = true,
                needsReview = false,
                isConfirmed = true,
                isDummy = true,
                sourceType = "DUMMY",
            )
        )

        // Annual renewal check
        val renewalDate = today.plusDays(40)
        dao.insertRule(
            ScheduleRuleEntity(
                documentId = leaseDocId,
                name = "【ダミー】火災保険・更新手続き確認",
                category = RuleCategory.RENEWAL.name,
                recurrenceType = RecurrenceType.ANNUAL.name,
                monthOfYear = renewalDate.month,
                dayOfMonth = renewalDate.day,
                timeWindow = "案内書面の確認",
                notifyHour = 9,
                notifyMinute = 0,
                notifyDayBefore = false,
                enabled = true,
                needsReview = false,
                isConfirmed = true,
                isDummy = true,
                sourceType = "DUMMY",
            )
        )

        // Fictional facts
        dao.insertFacts(
            listOf(
                FactEntity(
                    documentId = garbageDocId,
                    category = "ごみ分別",
                    itemName = "【ダミー】指定ごみ袋の区分",
                    value = "架空市指定・透明または半透明袋（45Lまで）",
                    note = "動作確認用の架空データ",
                    sourcePage = 1,
                    confidence = FactConfidence.HIGH.name,
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = true,
                ),
                FactEntity(
                    documentId = leaseDocId,
                    category = "賃貸契約",
                    itemName = "【ダミー】解約予告期限",
                    value = "退去予定日の1か月前までに書面通知（見本）",
                    note = "架空データ・実在契約ではありません",
                    sourcePage = 1,
                    confidence = FactConfidence.HIGH.name,
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = true,
                ),
                FactEntity(
                    documentId = leaseDocId,
                    category = "設備・保証",
                    itemName = "【ダミー】給湯器 型番メモ",
                    value = "SAMPLE-WH-0000（見本）",
                    note = "修理問い合わせ時の確認用見本",
                    sourcePage = 1,
                    confidence = FactConfidence.MEDIUM.name,
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = true,
                ),
            )
        )

        // Fictional contacts (RFC 2606 / example domains & clearly fictional placeholder numbers)
        dao.insertContacts(
            listOf(
                ContactEntity(
                    documentId = leaseDocId,
                    name = "【ダミー】架空物件管理窓口",
                    role = "管理会社（見本）",
                    phone = "000-0000-0000",
                    email = "support@example.invalid",
                    url = "https://example.com",
                    address = "架空県架空市見本町0-0-0",
                    note = "※架空の連絡先です。実在しません。",
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = true,
                ),
                ContactEntity(
                    documentId = garbageDocId,
                    name = "【ダミー】架空市 ごみ収集案内センター",
                    role = "自治体窓口（見本）",
                    phone = "000-0000-0001",
                    email = "",
                    url = "https://example.org",
                    address = "架空市役所 別館（見本）",
                    note = "※粗大ごみ予約の動作確認用ダミー連絡先",
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = true,
                ),
            )
        )
    }

    suspend fun clearDummyData(dao: HomePaperDao) {
        dao.deleteDummyExceptions()
        dao.deleteDummyRules()
        dao.deleteDummyContacts()
        dao.deleteDummyFacts()
        dao.deleteDummyDocuments()
    }
}
