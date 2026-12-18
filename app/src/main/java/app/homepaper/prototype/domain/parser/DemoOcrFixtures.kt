package app.homepaper.prototype.domain.parser

import app.homepaper.prototype.domain.CaptureCategory

data class DemoOcrSample(
    val id: String,
    val label: String,
    val description: String,
    val category: CaptureCategory,
    val title: String,
    val pages: List<OcrPageLayout>,
)

/**
 * Developer/preview demo fixtures containing ONLY fictional synthetic OCR tokens with 2D bounding boxes.
 * Allows testing the full on-device spatial extraction -> Review highlight -> district selector ->
 * confirm workflow without real paper photos or any real personal data.
 */
object DemoOcrFixtures {

    val allSamples: List<DemoOcrSample> = listOf(
        garbageMultiDistrictSample(),
        rentalContractSample(),
        deadlineInspectionSample(),
    )

    fun garbageMultiDistrictSample(): DemoOcrSample {
        val lines = listOf(
            OcrLineToken(1, "【開発用デモ】架空市 ごみ収集日程表", OcrBox(0.08f, 0.04f, 0.92f, 0.09f), 0.96f),
            OcrLineToken(1, "朝8時までに出してください（祝日も収集）", OcrBox(0.08f, 0.11f, 0.90f, 0.15f), 0.94f),
            OcrLineToken(1, "A地区", OcrBox(0.08f, 0.18f, 0.44f, 0.22f), 0.95f),
            OcrLineToken(1, "B地区", OcrBox(0.52f, 0.18f, 0.90f, 0.22f), 0.95f),
            // Row 1: Burnable
            OcrLineToken(1, "燃やすごみ", OcrBox(0.08f, 0.25f, 0.24f, 0.29f), 0.94f),
            OcrLineToken(1, "毎週月・木", OcrBox(0.26f, 0.25f, 0.45f, 0.29f), 0.93f),
            OcrLineToken(1, "燃やすごみ", OcrBox(0.52f, 0.25f, 0.68f, 0.29f), 0.94f),
            OcrLineToken(1, "毎週火・金", OcrBox(0.70f, 0.25f, 0.90f, 0.29f), 0.93f),
            // Row 2: Resources (1st & 3rd Fri)
            OcrLineToken(1, "資源ごみ（缶・びん）", OcrBox(0.08f, 0.33f, 0.25f, 0.37f), 0.91f),
            OcrLineToken(1, "毎月第1・3金曜日", OcrBox(0.26f, 0.33f, 0.46f, 0.37f), 0.90f),
            // Row 3: Non-burnable (last Sunday)
            OcrLineToken(1, "燃えないごみ", OcrBox(0.08f, 0.41f, 0.25f, 0.45f), 0.92f),
            OcrLineToken(1, "最終日曜日", OcrBox(0.26f, 0.41f, 0.44f, 0.45f), 0.91f),
            // Year-end skip & substitute
            OcrLineToken(1, "12月31日から1月3日は収集なし", OcrBox(0.08f, 0.52f, 0.86f, 0.56f), 0.93f),
            OcrLineToken(1, "振替日: 1月4日を1月5日へ振替", OcrBox(0.08f, 0.59f, 0.86f, 0.63f), 0.88f),
            OcrLineToken(1, "問い合わせ 000-0000-0001", OcrBox(0.08f, 0.68f, 0.72f, 0.72f), 0.92f),
        )
        return DemoOcrSample(
            id = "demo_garbage",
            label = "ごみ案内（複数地区）",
            description = "A/B地区・毎週・第1/3・最終・年末休止・振替の架空OCR",
            category = CaptureCategory.GARBAGE,
            title = "【開発用デモ】架空市ごみ日程表",
            pages = listOf(pageFromLines(lines)),
        )
    }

    fun rentalContractSample(): DemoOcrSample {
        val lines = listOf(
            OcrLineToken(1, "【開発用デモ】架空賃貸借契約書（見本）", OcrBox(0.08f, 0.04f, 0.92f, 0.09f), 0.95f),
            OcrLineToken(1, "物件名", OcrBox(0.08f, 0.14f, 0.26f, 0.18f), 0.96f),
            OcrLineToken(1, "サンプルメゾン架空 201号室", OcrBox(0.32f, 0.14f, 0.90f, 0.18f), 0.94f),
            OcrLineToken(1, "所在地", OcrBox(0.08f, 0.21f, 0.26f, 0.25f), 0.95f),
            OcrLineToken(1, "架空県架空市見本町1-2-3", OcrBox(0.32f, 0.21f, 0.90f, 0.25f), 0.93f),
            OcrLineToken(1, "賃料", OcrBox(0.08f, 0.28f, 0.26f, 0.32f), 0.96f),
            OcrLineToken(1, "85,000円", OcrBox(0.32f, 0.28f, 0.56f, 0.32f), 0.95f),
            OcrLineToken(1, "管理費", OcrBox(0.08f, 0.35f, 0.26f, 0.39f), 0.95f),
            OcrLineToken(1, "5,000円", OcrBox(0.32f, 0.35f, 0.56f, 0.39f), 0.94f),
            OcrLineToken(1, "契約期間", OcrBox(0.08f, 0.42f, 0.26f, 0.46f), 0.95f),
            OcrLineToken(1, "令和8年4月1日〜令和10年3月31日", OcrBox(0.32f, 0.42f, 0.92f, 0.46f), 0.91f),
            OcrLineToken(1, "解約予告", OcrBox(0.08f, 0.49f, 0.26f, 0.53f), 0.94f),
            OcrLineToken(1, "1か月前までに書面通知", OcrBox(0.32f, 0.49f, 0.84f, 0.53f), 0.90f),
            OcrLineToken(1, "支払日", OcrBox(0.08f, 0.56f, 0.26f, 0.60f), 0.95f),
            OcrLineToken(1, "毎月27日 口座振替", OcrBox(0.32f, 0.56f, 0.78f, 0.60f), 0.92f),
            OcrLineToken(1, "管理会社", OcrBox(0.08f, 0.64f, 0.26f, 0.68f), 0.95f),
            OcrLineToken(1, "架空ハウジング管理株式会社", OcrBox(0.32f, 0.64f, 0.88f, 0.68f), 0.92f),
            OcrLineToken(1, "TEL 000-0000-0002", OcrBox(0.32f, 0.70f, 0.74f, 0.74f), 0.93f),
        )
        return DemoOcrSample(
            id = "demo_contract",
            label = "契約・入居案内",
            description = "ラベル右側抽出・令和日付・賃料・解約予告・管理会社の架空OCR",
            category = CaptureCategory.CONTRACT,
            title = "【開発用デモ】架空賃貸契約書",
            pages = listOf(pageFromLines(lines)),
        )
    }

    fun deadlineInspectionSample(): DemoOcrSample {
        val lines = listOf(
            OcrLineToken(1, "【開発用デモ】架空市 納税・点検通知書（見本）", OcrBox(0.08f, 0.05f, 0.92f, 0.10f), 0.95f),
            OcrLineToken(1, "納期限", OcrBox(0.08f, 0.18f, 0.26f, 0.22f), 0.96f),
            OcrLineToken(1, "令和9年5月31日", OcrBox(0.32f, 0.18f, 0.74f, 0.22f), 0.94f),
            OcrLineToken(1, "納付額", OcrBox(0.08f, 0.26f, 0.26f, 0.30f), 0.95f),
            OcrLineToken(1, "24,500円", OcrBox(0.32f, 0.26f, 0.60f, 0.30f), 0.94f),
            OcrLineToken(1, "設備点検日", OcrBox(0.08f, 0.38f, 0.30f, 0.42f), 0.93f),
            OcrLineToken(1, "2027年2月15日 10:00〜12:00", OcrBox(0.34f, 0.38f, 0.92f, 0.42f), 0.92f),
            OcrLineToken(1, "お問い合わせ 000-0000-0003", OcrBox(0.08f, 0.52f, 0.76f, 0.56f), 0.91f),
        )
        return DemoOcrSample(
            id = "demo_deadline",
            label = "期限・点検・税保険",
            description = "納期限・金額・設備点検日＋時間帯の架空OCR",
            category = CaptureCategory.DEADLINE,
            title = "【開発用デモ】納付・点検通知見本",
            pages = listOf(pageFromLines(lines)),
        )
    }

    private fun pageFromLines(lines: List<OcrLineToken>): OcrPageLayout = OcrPageLayout(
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
}
