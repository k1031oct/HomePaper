package app.homepaper.prototype.domain.municipality

import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.AppWeekday
import java.security.MessageDigest

/**
 * Pure-Kotlin JSON parser & validator for HomePaper municipality catalogs and packs.
 * Has zero Android framework dependencies so every validation path can be tested on pure JVM.
 */
object MunicipalityPackParser {

    const val SUPPORTED_SCHEMA_VERSION = 2

    /**
     * Computes raw UTF-8 SHA-256 with the `sha256:` prefix.
     */
    fun sha256Hash(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) {
                val i = b.toInt() and 0xFF
                append(HEX_CHARS[i ushr 4])
                append(HEX_CHARS[i and 0x0F])
            }
        }
        return "sha256:$hex"
    }

    /**
     * Parses [payloadJson] and re-serializes it as canonical JSON:
     * - Object keys sorted recursively in ascending lexicographical order
     * - Array element order preserved verbatim
     * - No insignificant whitespace (equivalent to Python `json.dumps(..., ensure_ascii=False, sort_keys=True, separators=(",", ":"))`)
     */
    fun canonicalizeJson(payloadJson: String): String {
        val root = SimpleJson.parseObject(payloadJson)
        return SimpleJson.canonicalize(root)
    }

    /**
     * Computes `sha256:` over the UTF-8 canonicalized JSON representation of [payloadJson].
     */
    fun canonicalSha256Hash(payloadJson: String): String =
        sha256Hash(canonicalizeJson(payloadJson))

    /**
     * Deterministic ISO-8601 weekday code mapping for schemaVersion 2:
     * 1=MON, 2=TUE, 3=WED, 4=THU, 5=FRI, 6=SAT, 7=SUN.
     */
    fun weekdayFromCode(code: Int): AppWeekday? = when (code) {
        1 -> AppWeekday.MON
        2 -> AppWeekday.TUE
        3 -> AppWeekday.WED
        4 -> AppWeekday.THU
        5 -> AppWeekday.FRI
        6 -> AppWeekday.SAT
        7 -> AppWeekday.SUN
        else -> null
    }

    fun codeFromWeekday(weekday: AppWeekday): Int = when (weekday) {
        AppWeekday.MON -> 1
        AppWeekday.TUE -> 2
        AppWeekday.WED -> 3
        AppWeekday.THU -> 4
        AppWeekday.FRI -> 5
        AppWeekday.SAT -> 6
        AppWeekday.SUN -> 7
    }

    /**
     * Deterministic rule kind code mapping for schemaVersion 2 (+ backward-compatible extensions):
     * 0=weekly, 1=monthlyNth, 2=monthlyLast, 3=monthParityNth,
     * 4=unknownInquiryRequired, 5=seasonalExceptionOriginalText,
     * 6=specificMonthsNth, 7=monthParityLast.
     */
    fun ruleKindFromCode(code: Int): MunicipalityRuleKind? = when (code) {
        0 -> MunicipalityRuleKind.WEEKLY
        1 -> MunicipalityRuleKind.MONTHLY_NTH
        2 -> MunicipalityRuleKind.MONTHLY_LAST
        3 -> MunicipalityRuleKind.MONTH_PARITY_NTH_WEEKDAY
        4 -> MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED
        5 -> MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT
        6 -> MunicipalityRuleKind.SPECIFIC_MONTHS_NTH
        7 -> MunicipalityRuleKind.MONTH_PARITY_LAST
        else -> null
    }

    fun codeFromRuleKind(kind: MunicipalityRuleKind): Int = when (kind) {
        MunicipalityRuleKind.WEEKLY -> 0
        MunicipalityRuleKind.MONTHLY_NTH -> 1
        MunicipalityRuleKind.MONTHLY_LAST -> 2
        MunicipalityRuleKind.MONTH_PARITY_NTH_WEEKDAY -> 3
        MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED -> 4
        MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT -> 5
        MunicipalityRuleKind.SPECIFIC_MONTHS_NTH -> 6
        MunicipalityRuleKind.MONTH_PARITY_LAST -> 7
    }

    /**
     * Deterministic exception action code mapping for schemaVersion 2 (+ seasonal original text extension):
     * 0=suspended, 1=moved, 2=seasonal_exception_original_text.
     */
    fun exceptionActionFromCode(code: Int): MunicipalityExceptionAction? = when (code) {
        0 -> MunicipalityExceptionAction.SUSPENDED
        1 -> MunicipalityExceptionAction.MOVED
        2 -> MunicipalityExceptionAction.SEASONAL_ORIGINAL_TEXT
        else -> null
    }

    fun codeFromExceptionAction(action: MunicipalityExceptionAction): Int = when (action) {
        MunicipalityExceptionAction.SUSPENDED -> 0
        MunicipalityExceptionAction.MOVED -> 1
        MunicipalityExceptionAction.SEASONAL_ORIGINAL_TEXT -> 2
    }

    fun parseAndValidatePack(
        packDoc: MunicipalityPackDocument,
        expectedCatalog: MunicipalityCatalogItem? = null,
    ): PackValidationResult {
        if (packDoc.municipalityId.isBlank()) {
            return PackValidationResult.Invalid("自治体IDが空です。")
        }
        if (packDoc.packVersion < 0) {
            return PackValidationResult.Invalid("パックバージョンが不正です（${packDoc.packVersion}）。")
        }
        if (packDoc.payloadJson.isBlank()) {
            return PackValidationResult.Invalid("パックJSON（payloadJson）が空です。")
        }
        if (packDoc.packHash.isBlank() || !packDoc.packHash.startsWith("sha256:", ignoreCase = true)) {
            return PackValidationResult.Invalid("パックハッシュ形式が不正です。")
        }

        val root = try {
            SimpleJson.parseObject(packDoc.payloadJson)
        } catch (e: Exception) {
            return PackValidationResult.Invalid("パックJSONの構文解析に失敗しました: ${e.message}")
        }

        val computedHash = sha256Hash(SimpleJson.canonicalize(root))
        if (!computedHash.equals(packDoc.packHash.trim(), ignoreCase = true)) {
            val extraHint = if (root.containsKey("packHash")) {
                "（payloadJson内部にpackHashを含めないでください）"
            } else {
                "（データ破損または改ざんの可能性があります）"
            }
            return PackValidationResult.Invalid("パックハッシュの整合性検証に失敗しました$extraHint。")
        }

        val docVersion = packDoc.packVersion.takeIf { it >= 1 }
        val payloadVersion = if (root.containsKey("packVersion")) {
            val parsed = root.intOrNull("packVersion")
            if (parsed == null || parsed < 1) {
                return PackValidationResult.Invalid("payloadJson内のpackVersionが不正です。")
            }
            if (docVersion != null && parsed != docVersion) {
                return PackValidationResult.Invalid("payloadJson内のpackVersionがドキュメントと一致しません。")
            }
            parsed
        } else {
            null
        }
        val effectivePackVersion = docVersion ?: payloadVersion
            ?: return PackValidationResult.Invalid(
                "パックバージョンが見つかりません（ドキュメント・payloadJsonともに有効なpackVersionがありません）。"
            )

        if (expectedCatalog != null) {
            if (expectedCatalog.municipalityId != packDoc.municipalityId) {
                return PackValidationResult.Invalid("目録とパックの自治体IDが一致しません。")
            }
            if (expectedCatalog.packVersion < 1 || expectedCatalog.packVersion != effectivePackVersion) {
                return PackValidationResult.Invalid(
                    "目録（v${expectedCatalog.packVersion}）とパック（v$effectivePackVersion）のバージョンが一致しません。"
                )
            }
            if (expectedCatalog.packHash.isNotBlank() &&
                !computedHash.equals(expectedCatalog.packHash.trim(), ignoreCase = true)
            ) {
                return PackValidationResult.Invalid("目録のハッシュと取得パックのハッシュが一致しません。")
            }
        }

        val schemaVersion = root.intOrNull("schemaVersion")
            ?: return PackValidationResult.Invalid("schemaVersion が見つかりません。")
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            return PackValidationResult.Invalid(
                "未対応の schemaVersion です（取得: $schemaVersion / 対応: $SUPPORTED_SCHEMA_VERSION）。"
            )
        }

        val municipalityId = root.stringOrBlank("municipalityId")
        if (municipalityId != packDoc.municipalityId) {
            return PackValidationResult.Invalid("payloadJson内のmunicipalityIdがドキュメントIDと一致しません。")
        }

        val displayName = root.stringOrBlank("displayName")
        val prefecture = root.stringOrBlank("prefecture")
        val isFictional = root.boolOrFalse("isFictional")
        if (displayName.isBlank()) {
            return PackValidationResult.Invalid("displayNameが空です。")
        }

        val sourceObj = root.objectOrNull("source")
            ?: return PackValidationResult.Invalid("source（出典・ライセンス情報）が見つかりません。")
        val sourceCsvSha256 = sourceObj.arrayOrNull("sourceCsvSha256")
            ?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
            ?: sourceObj.stringOrNull("sourceCsvSha256")?.trim()?.takeIf(String::isNotEmpty)?.let(::listOf)
            ?: emptyList()
        val source = MunicipalitySourceInfo(
            name = sourceObj.stringOrBlank("name"),
            url = sourceObj.stringOrBlank("url"),
            license = sourceObj.stringOrBlank("license"),
            licenseUrl = sourceObj.stringOrBlank("licenseUrl"),
            validFrom = sourceObj.stringOrBlank("validFrom"),
            validTo = sourceObj.stringOrBlank("validTo"),
            lastVerifiedAt = sourceObj.stringOrBlank("lastVerifiedAt"),
            exceptionsIncluded = sourceObj.boolOrFalse("exceptionsIncluded"),
            exceptionNote = sourceObj.stringOrBlank("exceptionNote"),
            credit = sourceObj.stringOrBlank("credit").trim(),
            csvUpdatedAt = sourceObj.stringOrBlank("csvUpdatedAt").trim(),
            sourceCsvSha256 = sourceCsvSha256,
            municipalityCode = sourceObj.stringOrBlank("municipalityCode").trim(),
        )
        if (source.name.isBlank() || source.license.isBlank()) {
            return PackValidationResult.Invalid("出典名またはライセンス名が不足しています。")
        }

        val categoriesRaw = root.arrayOrNull("categories")
            ?: return PackValidationResult.Invalid("categories配列が見つかりません。")
        val categories = categoriesRaw.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
        if (categories.isEmpty() || categories.size != categoriesRaw.size) {
            return PackValidationResult.Invalid("categories配列が空または不正な要素を含んでいます。")
        }

        val areasRaw = root.arrayOrNull("areas")
            ?: return PackValidationResult.Invalid("areas配列が見つかりません。")
        if (areasRaw.isEmpty()) {
            return PackValidationResult.Invalid("地区（areas）が1件も含まれていません。")
        }

        val parsedAreas = mutableListOf<MunicipalityArea>()
        val seenAreaIds = HashSet<String>()

        for ((areaIdx, item) in areasRaw.withIndex()) {
            @Suppress("UNCHECKED_CAST")
            val areaTuple = item as? List<Any?>
                ?: return PackValidationResult.Invalid("areas[$areaIdx]が配列形式ではありません。")
            if (areaTuple.size < 4) {
                return PackValidationResult.Invalid("areas[$areaIdx]の要素数が不足しています（最低4要素必要）。")
            }

            val areaId = (areaTuple[0] as? String).orEmpty().trim()
            val areaName = (areaTuple[1] as? String).orEmpty().trim()
            if (areaId.isBlank() || areaName.isBlank()) {
                return PackValidationResult.Invalid("areas[$areaIdx]のareaIdまたはareaNameが空です。")
            }
            if (!seenAreaIds.add(areaId)) {
                return PackValidationResult.Invalid("areaIdが重複しています: $areaId")
            }

            @Suppress("UNCHECKED_CAST")
            val aliasesRaw = areaTuple[2] as? List<Any?>
                ?: return PackValidationResult.Invalid("areas[$areaIdx]のaliasesが配列ではありません。")
            val aliases = aliasesRaw.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }

            @Suppress("UNCHECKED_CAST")
            val rulesRaw = areaTuple[3] as? List<Any?>
                ?: return PackValidationResult.Invalid("areas[$areaIdx]のrulesが配列ではありません。")
            val rules = mutableListOf<MunicipalityRuleSpec>()
            for ((ruleIdx, rItem) in rulesRaw.withIndex()) {
                @Suppress("UNCHECKED_CAST")
                val rTuple = rItem as? List<Any?>
                    ?: return PackValidationResult.Invalid("areas[$areaIdx].rules[$ruleIdx]が配列形式ではありません。")
                if (rTuple.size < 4) {
                    return PackValidationResult.Invalid("areas[$areaIdx].rules[$ruleIdx]の要素数が不足しています。")
                }

                val catIdx = (rTuple[0] as? Number)?.toInt()
                    ?: return PackValidationResult.Invalid("areas[$areaIdx].rules[$ruleIdx]の分類インデックスが不正です。")
                if (catIdx !in categories.indices) {
                    return PackValidationResult.Invalid("areas[$areaIdx].rules[$ruleIdx]の分類インデックス($catIdx)が範囲外です。")
                }
                val category = categories[catIdx]

                val kind = when (val rawKind = rTuple[1]) {
                    is Number -> ruleKindFromCode(rawKind.toInt())
                    is String -> MunicipalityRuleKind.fromWireName(rawKind)
                    else -> null
                } ?: return PackValidationResult.Invalid("未対応のrule kindです: ${rTuple[1]}")

                @Suppress("UNCHECKED_CAST")
                val weekdaysRaw = rTuple[2] as? List<Any?>
                    ?: return PackValidationResult.Invalid("areas[$areaIdx].rules[$ruleIdx]のweekdaysが配列ではありません。")
                val weekdays = weekdaysRaw
                    .mapNotNull { (it as? Number)?.toInt()?.let(::weekdayFromCode) }
                    .distinct()
                if (kind.isRegistrableConfirmedRule && (weekdays.isEmpty() || weekdays.size != weekdaysRaw.size)) {
                    return PackValidationResult.Invalid("areas[$areaIdx].rules[$ruleIdx]の曜日コードが空または不正です。")
                }

                @Suppress("UNCHECKED_CAST")
                val nthRaw = rTuple[3] as? List<Any?>
                    ?: return PackValidationResult.Invalid("areas[$areaIdx].rules[$ruleIdx]のnthが配列ではありません。")
                val nth = nthRaw
                    .mapNotNull { (it as? Number)?.toInt() }
                    .filter { it == -1 || it in 1..5 }
                    .distinct()
                if ((kind == MunicipalityRuleKind.MONTHLY_NTH ||
                        kind == MunicipalityRuleKind.MONTH_PARITY_NTH_WEEKDAY ||
                        kind == MunicipalityRuleKind.SPECIFIC_MONTHS_NTH) &&
                    nth.none { it == -1 || it in 1..5 }
                ) {
                    return PackValidationResult.Invalid("${kind.wireName}ルールに第n週指定がありません: $category")
                }

                // Rule tuple format: [catIdx, kindCode, weekdays, nth, note?, extra?]
                val extraObj = (rTuple.getOrNull(5) as? JsonObj)
                    ?: (rTuple.getOrNull(4) as? JsonObj)
                var note = (rTuple.getOrNull(4) as? String).orEmpty().trim()
                var monthParity = MonthParity.ALL
                var specificMonths = emptyList<Int>()
                var monthOverrides = emptyMap<Int, Int>()
                var originalText = extraObj?.stringOrBlank("original").orEmpty()

                if (extraObj != null) {
                    val rawOverrides = extraObj.arrayOrNull("overrides")
                    if (rawOverrides != null) {
                        val parsedOverrides = LinkedHashMap<Int, Int>()
                        for ((ovIdx, ovItem) in rawOverrides.withIndex()) {
                            @Suppress("UNCHECKED_CAST")
                            val ovPair = ovItem as? List<Any?>
                                ?: return PackValidationResult.Invalid(
                                    "areas[$areaIdx].rules[$ruleIdx].extra.overrides[$ovIdx]が配列ではありません。"
                                )
                            val month = (ovPair.getOrNull(0) as? Number)?.toInt()
                            val replaceNth = (ovPair.getOrNull(1) as? Number)?.toInt()
                            if (month == null || month !in 1..12 || replaceNth == null || (replaceNth != -1 && replaceNth !in 0..5)) {
                                return PackValidationResult.Invalid(
                                    "areas[$areaIdx].rules[$ruleIdx].extra.overrides[$ovIdx]の値が不正です。"
                                )
                            }
                            parsedOverrides[month] = replaceNth
                        }
                        monthOverrides = parsedOverrides
                    }
                }

                when (kind) {
                    MunicipalityRuleKind.MONTH_PARITY_NTH_WEEKDAY,
                    MunicipalityRuleKind.MONTH_PARITY_LAST -> {
                        val rawParity = extraObj?.stringOrNull("parity")?.trim()
                            ?: if (extraObj == null) {
                                (rTuple.getOrNull(4) as? String)?.trim()
                                    ?: (rTuple.getOrNull(4) as? Number)?.toInt()?.toString()
                            } else {
                                null
                            }
                        monthParity = MonthParity.fromWireName(rawParity)
                        if (monthParity == MonthParity.ALL) {
                            return PackValidationResult.Invalid(
                                "${kind.wireName}ルールに奇数月/偶数月指定（odd/even）がありません: $category"
                            )
                        }
                        if (extraObj == null) {
                            // Legacy compact fallback: [catIdx, 3, wd, nth, "odd", note?]
                            note = (rTuple.getOrNull(5) as? String).orEmpty().trim()
                        }
                    }

                    MunicipalityRuleKind.SPECIFIC_MONTHS_NTH -> {
                        val rawMonths = extraObj?.arrayOrNull("months")
                            ?: return PackValidationResult.Invalid(
                                "specificMonthsNthルールにextra.monthsがありません: $category"
                            )
                        specificMonths = rawMonths
                            .mapNotNull { (it as? Number)?.toInt() }
                            .filter { it in 1..12 }
                            .distinct()
                            .sorted()
                        if (specificMonths.isEmpty() || specificMonths.size != rawMonths.distinct().size) {
                            return PackValidationResult.Invalid(
                                "specificMonthsNthルールのextra.monthsが不正です: $category"
                            )
                        }
                    }

                    MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED -> {
                        if (originalText.isBlank()) {
                            originalText = (rTuple.getOrNull(4) as? String).orEmpty()
                        }
                        note = note.ifBlank { originalText.trim() }
                    }

                    MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT -> {
                        if (originalText.isBlank()) {
                            originalText = (rTuple.getOrNull(4) as? String).orEmpty()
                        }
                        if (originalText.isBlank()) {
                            return PackValidationResult.Invalid(
                                "seasonalExceptionOriginalTextに原文テキストがありません: $category"
                            )
                        }
                        note = note.ifBlank { originalText.trim() }
                    }

                    else -> Unit
                }

                val effectiveNth = when (kind) {
                    MunicipalityRuleKind.MONTHLY_LAST,
                    MunicipalityRuleKind.MONTH_PARITY_LAST -> listOf(-1)
                    else -> nth
                }

                rules.add(
                    MunicipalityRuleSpec(
                        category = category,
                        kind = kind,
                        weekdays = weekdays,
                        nth = effectiveNth,
                        note = note,
                        monthParity = monthParity,
                        originalText = originalText,
                        specificMonths = specificMonths,
                        monthOverrides = monthOverrides,
                    )
                )
            }

            val exceptions = mutableListOf<MunicipalityExceptionSpec>()
            @Suppress("UNCHECKED_CAST")
            val exceptionsRaw = (areaTuple.getOrNull(4) as? List<Any?>).orEmpty()
            for ((exIdx, exItem) in exceptionsRaw.withIndex()) {
                @Suppress("UNCHECKED_CAST")
                val exTuple = exItem as? List<Any?>
                    ?: return PackValidationResult.Invalid("areas[$areaIdx].exceptions[$exIdx]が配列形式ではありません。")
                if (exTuple.size < 3) {
                    return PackValidationResult.Invalid("areas[$areaIdx].exceptions[$exIdx]の要素数が不足しています。")
                }

                val action = when (val rawAction = exTuple[2]) {
                    is Number -> exceptionActionFromCode(rawAction.toInt())
                    is String -> MunicipalityExceptionAction.fromWireName(rawAction)
                    else -> null
                } ?: return PackValidationResult.Invalid("未対応の例外アクションです: ${exTuple[2]}")

                val dateStr = (exTuple[0] as? String).orEmpty().trim()
                if (action.isRegistrableConfirmedException && AppDate.parseIso(dateStr) == null) {
                    return PackValidationResult.Invalid("例外日の日付形式が不正です: $dateStr")
                }

                val exCatIdx = (exTuple[1] as? Number)?.toInt()
                    ?: return PackValidationResult.Invalid("areas[$areaIdx].exceptions[$exIdx]の分類インデックスが不正です。")
                val exCategory = when {
                    exCatIdx == -1 -> "*"
                    exCatIdx in categories.indices -> categories[exCatIdx]
                    else -> return PackValidationResult.Invalid("areas[$areaIdx].exceptions[$exIdx]の分類インデックス($exCatIdx)が範囲外です。")
                }

                val movedToDate = if (action == MunicipalityExceptionAction.MOVED) {
                    (exTuple.getOrNull(3) as? String)?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                if (action == MunicipalityExceptionAction.MOVED && AppDate.parseIso(movedToDate) == null) {
                    return PackValidationResult.Invalid("振替例外（moved）のmovedToDateが不正です: $movedToDate")
                }

                val originalText = if (action == MunicipalityExceptionAction.SEASONAL_ORIGINAL_TEXT) {
                    ((exTuple.getOrNull(4) as? String)?.takeIf { it.isNotBlank() }
                        ?: (exTuple.getOrNull(3) as? String).orEmpty())
                } else {
                    ""
                }
                if (action == MunicipalityExceptionAction.SEASONAL_ORIGINAL_TEXT && originalText.isBlank()) {
                    return PackValidationResult.Invalid("seasonal_exception_original_text例外に原文テキストがありません。")
                }

                val rawExNote = (exTuple.getOrNull(4) as? String).orEmpty().trim()
                val exNote = when (action) {
                    MunicipalityExceptionAction.SEASONAL_ORIGINAL_TEXT -> originalText.trim()
                    MunicipalityExceptionAction.MOVED -> rawExNote.ifBlank { "自治体振替日" }
                    MunicipalityExceptionAction.SUSPENDED -> rawExNote.ifBlank { "自治体休止日" }
                }

                exceptions.add(
                    MunicipalityExceptionSpec(
                        date = dateStr,
                        category = exCategory,
                        action = action,
                        movedToDate = movedToDate,
                        note = exNote,
                        originalText = originalText,
                    )
                )
            }

            parsedAreas.add(
                MunicipalityArea(
                    areaId = areaId,
                    areaName = areaName,
                    aliases = aliases,
                    rules = rules,
                    exceptions = exceptions,
                )
            )
        }

        if (expectedCatalog != null && expectedCatalog.areaCount > 0 && parsedAreas.size != expectedCatalog.areaCount) {
            return PackValidationResult.Invalid(
                "目録の地区数（${expectedCatalog.areaCount}）とパック内の地区数（${parsedAreas.size}）が一致しません。"
            )
        }

        return PackValidationResult.Valid(
            payload = MunicipalityPackPayload(
                schemaVersion = schemaVersion,
                municipalityId = municipalityId,
                displayName = displayName,
                prefecture = prefecture,
                isFictional = isFictional,
                source = source,
                packVersion = effectivePackVersion,
                areas = parsedAreas,
            ),
            computedHash = computedHash,
        )
    }

    /**
     * Parses a single Firestore REST v1 `GET .../documents/municipalityCatalog` page along with its
     * optional `nextPageToken`.
     */
    fun parseFirestoreCatalogListPageResponse(
        responseJson: String,
    ): Pair<List<MunicipalityCatalogItem>, String?> {
        val root = SimpleJson.parseObject(responseJson)
        val docs = root.arrayOrNull("documents").orEmpty()
        val items = docs.mapNotNull { item ->
            val docObj = item as? JsonObj ?: return@mapNotNull null
            val fields = docObj.objectOrNull("fields") ?: return@mapNotNull null
            val docIdFromName = docObj.stringOrBlank("name").substringAfterLast('/')
            parseCatalogFromFirestoreFields(fields, fallbackId = docIdFromName)
        }.sortedWith(
            compareBy<MunicipalityCatalogItem> { it.isFictional }
                .thenBy { it.prefecture }
                .thenBy { it.displayName }
        )
        val nextPageToken = root.stringOrNull("nextPageToken")?.trim()?.takeIf { it.isNotEmpty() }
        return items to nextPageToken
    }

    /**
     * Parses a Firestore REST v1 `GET .../documents/municipalityCatalog` JSON payload.
     */
    fun parseFirestoreCatalogListResponse(responseJson: String): List<MunicipalityCatalogItem> =
        parseFirestoreCatalogListPageResponse(responseJson).first

    /**
     * Parses a Firestore REST v1 `GET .../documents/municipalityPacks/{id}` JSON payload.
     */
    fun parseFirestorePackDocumentResponse(responseJson: String): MunicipalityPackDocument {
        val root = SimpleJson.parseObject(responseJson)
        val fields = root.objectOrNull("fields")
            ?: throw IllegalArgumentException("Firestoreドキュメントにfieldsが存在しません。")
        val docIdFromName = root.stringOrBlank("name").substringAfterLast('/')
        return MunicipalityPackDocument(
            municipalityId = fields.fsString("municipalityId").ifBlank { docIdFromName },
            packVersion = fields.fsInt("packVersion"),
            packHash = fields.fsString("packHash"),
            payloadJson = fields.fsString("payloadJson"),
            updatedAt = fields.fsString("updatedAt"),
        )
    }

    private fun parseCatalogFromFirestoreFields(
        fields: JsonObj,
        fallbackId: String,
    ): MunicipalityCatalogItem? {
        val id = fields.fsString("municipalityId").ifBlank { fallbackId }
        val displayName = fields.fsString("displayName")
        if (id.isBlank() || displayName.isBlank()) return null
        return MunicipalityCatalogItem(
            municipalityId = id,
            displayName = displayName,
            prefecture = fields.fsString("prefecture"),
            isFictional = fields.fsBool("isFictional"),
            sourceName = fields.fsString("sourceName"),
            sourceUrl = fields.fsString("sourceUrl"),
            licenseName = fields.fsString("licenseName"),
            licenseUrl = fields.fsString("licenseUrl"),
            validFrom = fields.fsString("validFrom"),
            validTo = fields.fsString("validTo"),
            lastVerifiedAt = fields.fsString("lastVerifiedAt"),
            packVersion = fields.fsInt("packVersion"),
            packHash = fields.fsString("packHash"),
            exceptionsIncluded = fields.fsBool("exceptionsIncluded"),
            updateStatus = fields.fsString("updateStatus").ifBlank { "active" },
            areaCount = fields.fsInt("areaCount"),
            municipalityCode = fields.fsString("municipalityCode").trim(),
        )
    }

    private val HEX_CHARS = "0123456789abcdef".toCharArray()
}

// ---------------------------------------------------------------------------
// Minimal Pure-Kotlin RFC 8259 JSON Parser & Canonical Serializer
// (Zero External / Android Dependencies)
// ---------------------------------------------------------------------------

internal class JsonObj(private val map: Map<String, Any?>) {
    fun containsKey(key: String): Boolean = map.containsKey(key)
    fun sortedEntries(): List<Map.Entry<String, Any?>> = map.entries.sortedBy { it.key }
    fun stringOrNull(key: String): String? = map[key] as? String
    fun stringOrBlank(key: String): String = (map[key] as? String).orEmpty()
    fun intOrNull(key: String): Int? = when (val v = map[key]) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull()
        else -> null
    }
    fun longOrNull(key: String): Long? = when (val v = map[key]) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull()
        else -> null
    }
    fun boolOrNull(key: String): Boolean? = when (val v = map[key]) {
        is Boolean -> v
        is String -> when {
            v.equals("true", ignoreCase = true) -> true
            v.equals("false", ignoreCase = true) -> false
            else -> null
        }
        else -> null
    }
    fun boolOrFalse(key: String): Boolean = when (val v = map[key]) {
        is Boolean -> v
        is String -> v.equals("true", ignoreCase = true)
        else -> false
    }
    fun objectOrNull(key: String): JsonObj? = map[key] as? JsonObj
    @Suppress("UNCHECKED_CAST")
    fun arrayOrNull(key: String): List<Any?>? = map[key] as? List<Any?>

    // Firestore REST v1 typed field helpers
    fun fsString(key: String): String = objectOrNull(key)?.stringOrBlank("stringValue").orEmpty()
    fun fsBool(key: String): Boolean = objectOrNull(key)?.boolOrFalse("booleanValue") ?: false
    fun fsInt(key: String): Int {
        val fieldObj = objectOrNull(key) ?: return 0
        return fieldObj.intOrNull("integerValue")
            ?: fieldObj.intOrNull("doubleValue")
            ?: 0
    }
}

internal object SimpleJson {
    fun parseObject(input: String): JsonObj {
        val parser = Parser(input)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.isAtEnd()) {
            throw IllegalArgumentException("JSON末尾に余分な文字があります。")
        }
        return value as? JsonObj ?: throw IllegalArgumentException("ルート要素がJSONオブジェクトではありません。")
    }

    fun canonicalize(value: Any?): String {
        val sb = StringBuilder()
        writeCanonical(value, sb)
        return sb.toString()
    }

    private fun writeCanonical(value: Any?, sb: StringBuilder) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Long -> sb.append(value)
            is Int -> sb.append(value)
            is Number -> sb.append(value.toString())
            is String -> writeEscapedString(value, sb)
            is JsonObj -> {
                sb.append('{')
                val entries = value.sortedEntries()
                for ((idx, entry) in entries.withIndex()) {
                    if (idx > 0) sb.append(',')
                    writeEscapedString(entry.key, sb)
                    sb.append(':')
                    writeCanonical(entry.value, sb)
                }
                sb.append('}')
            }
            is Map<*, *> -> {
                sb.append('{')
                val entries = value.entries
                    .map { it.key.toString() to it.value }
                    .sortedBy { it.first }
                for ((idx, entry) in entries.withIndex()) {
                    if (idx > 0) sb.append(',')
                    writeEscapedString(entry.first, sb)
                    sb.append(':')
                    writeCanonical(entry.second, sb)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                for ((idx, item) in value.withIndex()) {
                    if (idx > 0) sb.append(',')
                    writeCanonical(item, sb)
                }
                sb.append(']')
            }
            else -> throw IllegalArgumentException("直列化できないJSON型です: ${value::class.java.name}")
        }
    }

    private fun writeEscapedString(str: String, sb: StringBuilder) {
        sb.append('"')
        for (ch in str) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u")
                        sb.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val s: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= s.length

        fun skipWhitespace() {
            while (pos < s.length && s[pos] in charArrayOf(' ', '\t', '\r', '\n')) {
                pos++
            }
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= s.length) throw IllegalArgumentException("予期しないJSON終端")
            return when (val ch = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("不正な文字 '$ch' (位置 $pos)")
            }
        }

        private fun parseObject(): JsonObj {
            pos++ // '{'
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return JsonObj(result)
            }
            while (true) {
                skipWhitespace()
                if (pos >= s.length || s[pos] != '"') {
                    throw IllegalArgumentException("オブジェクトキーが期待されます (位置 $pos)")
                }
                val key = parseString()
                skipWhitespace()
                if (pos >= s.length || s[pos] != ':') {
                    throw IllegalArgumentException("':'が期待されます (位置 $pos)")
                }
                pos++
                val value = parseValue()
                result[key] = value
                skipWhitespace()
                if (pos >= s.length) throw IllegalArgumentException("オブジェクトが閉じていません")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonObj(result)
                    }
                    else -> throw IllegalArgumentException("','または'}'が期待されます (位置 $pos)")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return result
            }
            while (true) {
                result.add(parseValue())
                skipWhitespace()
                if (pos >= s.length) throw IllegalArgumentException("配列が閉じていません")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return result
                    }
                    else -> throw IllegalArgumentException("','または']'が期待されます (位置 $pos)")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) throw IllegalArgumentException("エスケープが途中で終了しました")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw IllegalArgumentException("Unicodeエスケープが不正です")
                                val code = s.substring(pos, pos + 4).toInt(16)
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("未対応のエスケープ: \\$esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("文字列が閉じていません")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < s.length && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!s.startsWith(literal, pos)) {
                throw IllegalArgumentException("リテラル '$literal' が期待されます (位置 $pos)")
            }
            pos += literal.length
            return value
        }
    }
}
