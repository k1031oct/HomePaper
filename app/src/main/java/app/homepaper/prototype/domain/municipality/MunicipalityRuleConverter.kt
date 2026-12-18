package app.homepaper.prototype.domain.municipality

import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppWeekday
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator

/**
 * Pure-Kotlin converter & safe update planner bridging Municipality packs with HomePaper's
 * local ScheduleRuleEntity / ScheduleExceptionEntity model.
 */
object MunicipalityRuleConverter {

    const val WEEKLY_AUTO_CHECK_INTERVAL_MILLIS: Long = 7L * 24L * 60L * 60L * 1000L

    fun stableRuleKey(category: String): String =
        category.trim().lowercase().replace(Regex("\\s+"), "")

    /**
     * Converts a selected [MunicipalityArea] into confirmed local [ScheduleRuleEntity]
     * and [ScheduleExceptionEntity] pairs ready for Room insertion, WorkManager reminders,
     * and the Glance widget.
     *
     * SAFETY GUARANTEE:
     * - `unknown_inquiry_required` and `seasonal_exception_original_text` are NEVER converted
     *   into confirmed rules or exceptions. Retrieve them via [extractNonRegistrableNotices].
     */
    fun convertAreaToRules(
        payload: MunicipalityPackPayload,
        area: MunicipalityArea,
    ): List<ConvertedMunicipalityRule> {
        val districtLabel = "${payload.displayName} / ${area.areaName}"
        return area.rules
            .filter { it.isRegistrableConfirmedRule }
            .map { spec ->
                val ruleKey = stableRuleKey(spec.category)
                val recurrenceType = when (spec.kind) {
                    MunicipalityRuleKind.WEEKLY -> RecurrenceType.WEEKLY
                    MunicipalityRuleKind.MONTHLY_NTH,
                    MunicipalityRuleKind.MONTHLY_LAST,
                    MunicipalityRuleKind.MONTH_PARITY_NTH_WEEKDAY,
                    MunicipalityRuleKind.SPECIFIC_MONTHS_NTH,
                    MunicipalityRuleKind.MONTH_PARITY_LAST -> RecurrenceType.NTH_WEEKDAY
                    MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED,
                    MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT -> error("Unreachable")
                }
                val weekdaysCsv = if (spec.kind == MunicipalityRuleKind.WEEKLY) {
                    AppWeekday.toCsv(spec.weekdays)
                } else {
                    ""
                }
                val nthWeekday = if (spec.kind != MunicipalityRuleKind.WEEKLY) {
                    spec.weekdays.firstOrNull()?.code.orEmpty()
                } else {
                    ""
                }
                val nthWeeksCsv = when (spec.kind) {
                    MunicipalityRuleKind.WEEKLY -> ""
                    MunicipalityRuleKind.MONTHLY_NTH,
                    MunicipalityRuleKind.MONTH_PARITY_NTH_WEEKDAY,
                    MunicipalityRuleKind.SPECIFIC_MONTHS_NTH -> ScheduleDateCalculator.formatNthWeeksCsv(spec.nth)
                    MunicipalityRuleKind.MONTHLY_LAST,
                    MunicipalityRuleKind.MONTH_PARITY_LAST -> "-1"
                    MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED,
                    MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT -> ""
                }
                val monthParityWire = when (spec.kind) {
                    MunicipalityRuleKind.MONTH_PARITY_NTH_WEEKDAY,
                    MunicipalityRuleKind.MONTH_PARITY_LAST -> spec.monthParity.wireName
                    else -> ""
                }
                val specificMonthsCsv = if (spec.kind == MunicipalityRuleKind.SPECIFIC_MONTHS_NTH) {
                    ScheduleDateCalculator.formatSpecificMonthsCsv(spec.specificMonths)
                } else {
                    ""
                }
                val monthNthOverridesCsv = ScheduleDateCalculator.formatMonthNthOverridesCsv(spec.monthOverrides)

                val ruleEntity = ScheduleRuleEntity(
                    documentId = null,
                    name = spec.category,
                    category = RuleCategory.GARBAGE.name,
                    recurrenceType = recurrenceType.name,
                    weekdaysCsv = weekdaysCsv,
                    nthWeeksCsv = nthWeeksCsv,
                    nthWeekday = nthWeekday,
                    monthOfYear = null,
                    dayOfMonth = null,
                    oneOffDateIso = null,
                    timeWindow = spec.note.ifBlank { spec.originalText },
                    notifyHour = 7,
                    notifyMinute = 30,
                    notifyDayBefore = false,
                    enabled = true,
                    sourcePage = null,
                    highlightBoxEncoded = "",
                    districtTag = districtLabel,
                    extractionReason = buildString {
                        append("自治体データ（${payload.displayName} / v${payload.packVersion}）")
                        if (payload.isFictional) append("【架空・形式検証用】")
                    },
                    needsReview = false,
                    isConfirmed = true,
                    isDummy = false,
                    sourceType = RuleSourceType.MUNICIPALITY.name,
                    municipalityId = payload.municipalityId,
                    areaId = area.areaId,
                    municipalityRuleKey = ruleKey,
                    packVersion = payload.packVersion,
                    isUserModified = false,
                    monthParity = monthParityWire,
                    specificMonthsCsv = specificMonthsCsv,
                    monthNthOverridesCsv = monthNthOverridesCsv,
                )

                val matchingExceptions = area.exceptions
                    .filter { ex ->
                        ex.isRegistrableConfirmedException && (
                            ex.category.isBlank() ||
                                ex.category == "*" ||
                                stableRuleKey(ex.category) == ruleKey
                            )
                    }
                    .map { ex ->
                        ScheduleExceptionEntity(
                            ruleId = 0L, // populated after rule insertion
                            skipDateIso = ex.date,
                            substituteDateIso = if (ex.action == MunicipalityExceptionAction.MOVED) {
                                ex.movedToDate
                            } else {
                                null
                            },
                            reason = ex.note.ifBlank {
                                if (ex.action == MunicipalityExceptionAction.MOVED) "自治体振替日" else "自治体休止日"
                            },
                            isDummy = false,
                        )
                    }

                ConvertedMunicipalityRule(
                    rule = ruleEntity,
                    exceptions = matchingExceptions,
                )
            }
    }

    /**
     * Extracts non-registrable informational notices (`unknown_inquiry_required` and
     * `seasonal_exception_original_text`) while preserving original wording verbatim.
     */
    fun extractNonRegistrableNotices(area: MunicipalityArea): List<NonRegistrableAreaNotice> {
        val fromRules = area.rules
            .filter { !it.isRegistrableConfirmedRule }
            .map { spec ->
                NonRegistrableAreaNotice(
                    category = spec.category,
                    kind = spec.kind,
                    originalText = spec.originalText.ifBlank { spec.note },
                )
            }
        val fromExceptions = area.exceptions
            .filter { !it.isRegistrableConfirmedException }
            .map { ex ->
                NonRegistrableAreaNotice(
                    category = if (ex.category == "*" || ex.category.isBlank()) "全分類" else ex.category,
                    kind = MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT,
                    originalText = ex.originalText.ifBlank { ex.note },
                )
            }
        return fromRules + fromExceptions
    }

    /**
     * Computes a safe, non-destructive update plan when a municipality pack is registered or updated.
     *
     * Guarantees:
     * 1. OCR, MANUAL, and DUMMY rules are NEVER modified or deleted.
     * 2. Municipality rules belonging to other (municipalityId, areaId) subscriptions are NOT touched.
     * 3. User-edited municipality rules (`isUserModified == true`) are NEVER auto-overwritten;
     *    if the new pack differs, they are emitted in `userModifiedCandidates` for explicit user choice.
     * 4. Unmodified municipality rules (`isUserModified == false`) are updated cleanly while preserving
     *    the user's notification toggle and notification time preferences.
     */
    fun computeUpdatePlan(
        existingAllRules: List<ScheduleRuleEntity>,
        existingExceptionsByRuleId: Map<Long, List<ScheduleExceptionEntity>>,
        payload: MunicipalityPackPayload,
        area: MunicipalityArea,
    ): MunicipalityUpdatePlan {
        val incomingConverted = convertAreaToRules(payload, area)
        val incomingByKey = incomingConverted.associateBy { it.rule.municipalityRuleKey }

        val preservedNonMunicipalityCount = existingAllRules.count {
            it.sourceType != RuleSourceType.MUNICIPALITY.name
        }

        val matchingExisting = existingAllRules.filter {
            it.sourceType == RuleSourceType.MUNICIPALITY.name &&
                it.municipalityId == payload.municipalityId &&
                it.areaId == area.areaId
        }
        val existingByKey = matchingExisting.associateBy {
            it.municipalityRuleKey.ifBlank { stableRuleKey(it.name) }
        }

        val autoInsert = mutableListOf<ConvertedMunicipalityRule>()
        val autoUpdate = mutableListOf<ConvertedMunicipalityRule>()
        val candidates = mutableListOf<RuleUpdateCandidate>()

        for ((key, incoming) in incomingByKey) {
            val existing = existingByKey[key]
            if (existing == null) {
                autoInsert.add(incoming)
            } else if (existing.isUserModified) {
                val existingEx = existingExceptionsByRuleId[existing.id].orEmpty()
                if (hasScheduleOrExceptionDiff(existing, existingEx, incoming.rule, incoming.exceptions)) {
                    val mergedIncoming = incoming.rule.copy(
                        id = existing.id,
                        enabled = existing.enabled,
                        notifyHour = existing.notifyHour,
                        notifyMinute = existing.notifyMinute,
                        notifyDayBefore = existing.notifyDayBefore,
                        isUserModified = false,
                    )
                    val summary = buildDiffSummary(existing, existingEx, mergedIncoming, incoming.exceptions)
                    candidates.add(
                        RuleUpdateCandidate(
                            existingRule = existing,
                            incomingRule = mergedIncoming,
                            incomingExceptions = incoming.exceptions.map { it.copy(ruleId = existing.id) },
                            changeSummary = summary,
                        )
                    )
                }
            } else {
                val mergedRule = incoming.rule.copy(
                    id = existing.id,
                    enabled = existing.enabled,
                    notifyHour = existing.notifyHour,
                    notifyMinute = existing.notifyMinute,
                    notifyDayBefore = existing.notifyDayBefore,
                    isUserModified = false,
                )
                autoUpdate.add(
                    ConvertedMunicipalityRule(
                        rule = mergedRule,
                        exceptions = incoming.exceptions.map { it.copy(ruleId = existing.id) },
                    )
                )
            }
        }

        // Remove only unmodified rules that were deleted in the new pack version
        val autoRemoveIds = matchingExisting
            .filter { !it.isUserModified }
            .filter { existing ->
                val key = existing.municipalityRuleKey.ifBlank { stableRuleKey(existing.name) }
                key !in incomingByKey
            }
            .map { it.id }

        return MunicipalityUpdatePlan(
            municipalityId = payload.municipalityId,
            areaId = area.areaId,
            newPackVersion = payload.packVersion,
            autoInsertRules = autoInsert,
            autoUpdateRules = autoUpdate,
            autoRemoveRuleIds = autoRemoveIds,
            userModifiedCandidates = candidates,
            preservedNonMunicipalityCount = preservedNonMunicipalityCount,
        )
    }

    fun shouldAutoCheckUpdates(
        lastCheckedEpochMillis: Long,
        nowEpochMillis: Long,
        minIntervalMillis: Long = WEEKLY_AUTO_CHECK_INTERVAL_MILLIS,
    ): Boolean {
        if (lastCheckedEpochMillis <= 0L) return true
        return (nowEpochMillis - lastCheckedEpochMillis) >= minIntervalMillis
    }

    fun hasNewerPack(
        installedVersion: Int,
        catalogVersion: Int,
        installedHash: String,
        catalogHash: String,
    ): Boolean {
        if (catalogVersion > installedVersion) return true
        if (catalogVersion == installedVersion &&
            installedHash.isNotBlank() &&
            catalogHash.isNotBlank() &&
            !installedHash.equals(catalogHash, ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    /**
     * Searches areas by Japanese town name, sub-area description, romaji, or aliases,
     * normalizing full/half-width alphanumeric characters and katakana/hiragana.
     */
    fun searchAreas(areas: List<MunicipalityArea>, query: String): List<MunicipalityArea> {
        val normalizedQuery = normalizeForSearch(query)
        if (normalizedQuery.isBlank()) return areas
        val terms = normalizedQuery.split(" ").filter { it.isNotEmpty() }
        return areas.filter { area ->
            val searchable = buildString {
                append(normalizeForSearch(area.areaName))
                for (alias in area.aliases) {
                    append(' ')
                    append(normalizeForSearch(alias))
                }
            }
            terms.all { term -> searchable.contains(term) }
        }
    }

    fun normalizeForSearch(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            val converted = when {
                ch == '\u3000' -> ' '
                ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
                // Katakana (ァ..ヶ) -> Hiragana (ぁ..ゖ) for flexible Japanese search
                ch in '\u30A1'..'\u30F6' -> (ch.code - 0x60).toChar()
                else -> ch
            }
            sb.append(converted.lowercaseChar())
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun describeRuleSpec(spec: MunicipalityRuleSpec): String {
        val wdText = spec.weekdays.joinToString("・") { it.shortJa }
        val overrideSuffix = ScheduleDateCalculator.describeMonthNthOverrides(spec.monthOverrides)
        return when (spec.kind) {
            MunicipalityRuleKind.WEEKLY -> "毎週 ${wdText}曜"
            MunicipalityRuleKind.MONTHLY_NTH -> {
                val nthText = spec.nth.sorted().joinToString("・") { if (it == -1) "最終" else "第$it" }
                "毎月 ${nthText}${wdText}曜$overrideSuffix"
            }
            MunicipalityRuleKind.MONTHLY_LAST -> "毎月 最終${wdText}曜$overrideSuffix"
            MunicipalityRuleKind.MONTH_PARITY_NTH_WEEKDAY -> {
                val nthText = spec.nth.sorted().joinToString("・") { if (it == -1) "最終" else "第$it" }
                "${spec.monthParity.labelJa} ${nthText}${wdText}曜$overrideSuffix"
            }
            MunicipalityRuleKind.MONTH_PARITY_LAST ->
                "${spec.monthParity.labelJa} 最終${wdText}曜$overrideSuffix"
            MunicipalityRuleKind.SPECIFIC_MONTHS_NTH -> {
                val monthsText = spec.specificMonths.sorted().joinToString("・") { "${it}月" }
                val nthText = spec.nth.sorted().joinToString("・") { if (it == -1) "最終" else "第$it" }
                "$monthsText ${nthText}${wdText}曜$overrideSuffix"
            }
            MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED -> {
                val orig = spec.originalText.ifBlank { spec.note }
                if (orig.isNotBlank()) "要問い合わせ（自動登録対象外）: $orig" else "要問い合わせ（自動登録対象外）"
            }
            MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT ->
                "季節・例外原文（自動登録対象外）: ${spec.originalText.ifBlank { spec.note }}"
        }
    }

    private fun hasScheduleOrExceptionDiff(
        existing: ScheduleRuleEntity,
        existingEx: List<ScheduleExceptionEntity>,
        incoming: ScheduleRuleEntity,
        incomingEx: List<ScheduleExceptionEntity>,
    ): Boolean {
        if (existing.recurrenceType != incoming.recurrenceType ||
            existing.weekdaysCsv != incoming.weekdaysCsv ||
            existing.nthWeeksCsv != incoming.nthWeeksCsv ||
            existing.nthWeekday != incoming.nthWeekday ||
            existing.monthParity != incoming.monthParity ||
            existing.specificMonthsCsv != incoming.specificMonthsCsv ||
            existing.monthNthOverridesCsv != incoming.monthNthOverridesCsv ||
            existing.name != incoming.name
        ) {
            return true
        }
        val existingSet = existingEx.map { "${it.skipDateIso}|${it.substituteDateIso.orEmpty()}" }.toSet()
        val incomingSet = incomingEx.map { "${it.skipDateIso}|${it.substituteDateIso.orEmpty()}" }.toSet()
        return existingSet != incomingSet
    }

    private fun buildDiffSummary(
        existing: ScheduleRuleEntity,
        existingEx: List<ScheduleExceptionEntity>,
        incoming: ScheduleRuleEntity,
        incomingEx: List<ScheduleExceptionEntity>,
    ): String {
        val oldDesc = ScheduleDateCalculator.describeRecurrence(existing)
        val newDesc = ScheduleDateCalculator.describeRecurrence(incoming)
        return if (oldDesc != newDesc) {
            "現在（手動編集済み）: $oldDesc → 新パック: $newDesc"
        } else {
            "例外/休止日数が変更（現在 ${existingEx.size}件 → 新パック ${incomingEx.size}件）"
        }
    }
}
