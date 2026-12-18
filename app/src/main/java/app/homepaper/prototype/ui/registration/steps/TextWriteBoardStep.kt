package app.homepaper.prototype.ui.registration.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.parser.CandidateExceptionOverride
import app.homepaper.prototype.domain.parser.CandidateRule
import app.homepaper.prototype.domain.parser.FreeTextParsedLine
import app.homepaper.prototype.domain.parser.FreeTextParsedOverrideLine
import app.homepaper.prototype.domain.parser.FreeTextRuleParser
import app.homepaper.prototype.ui.TextInputUiState
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpChoiceChip
import app.homepaper.prototype.ui.components.SharpFeedbackBlock
import app.homepaper.prototype.ui.components.SharpTextField
import app.homepaper.prototype.ui.components.SharpTextLink

/**
 * Board Step 1 for TEXT_INPUT entrance ("1. 書く"):
 * sharp borderless multi-line text entry + example presets + transparent live parse breakdown.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextWriteStepContent(
    state: TextInputUiState,
    onUpdateRawText: (String) -> Unit,
    onUpdateTitle: (String) -> Unit,
    onInsertExample: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val parseResult = state.parseResult

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "1行に1件ずつ書くと曜日や日付・休止や振替を端末内で整理します（原文メモも検索対象に残ります）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (state.rawText.isNotBlank() || state.title.isNotBlank()) {
                SharpTextLink(
                    text = "クリア",
                    onClick = onClear,
                    modifier = Modifier.testTag("text_input_clear_button"),
                )
            }
        }

        SharpTextField(
            value = state.rawText,
            onValueChange = onUpdateRawText,
            label = "例：燃えるゴミは月曜と木曜 / 可燃ごみ 12月31日は休止",
            placeholder = "燃えるゴミは月曜と木曜\n可燃ごみ 12月31日は休止\n資源ごみ 1月5日分は1月8日へ変更\n家賃 毎月27日",
            minLines = 5,
            maxLines = 9,
            modifier = Modifier.testTag("text_input_main_field"),
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "タップで入力例を追加",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FreeTextRuleParser.EXAMPLE_PRESETS.forEach { preset ->
                    SharpChoiceChip(
                        label = preset.chipLabel,
                        selected = false,
                        onClick = { onInsertExample(preset.sampleText) },
                        modifier = Modifier.testTag("text_input_example_${preset.id}"),
                    )
                }
            }
        }

        SharpTextField(
            value = state.title,
            onValueChange = onUpdateTitle,
            label = "メモのタイトル（空欄なら自動設定）",
            placeholder = "例：ごみ出し・年末年始予定",
            singleLine = true,
            modifier = Modifier.testTag("text_input_title_field"),
        )

        if (state.isSaving) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (state.errorMessage != null) {
            SharpFeedbackBlock(text = state.errorMessage, isError = true)
        }

        if (parseResult != null) {
            val validOverrides = parseResult.exceptionOverrides.filter { !it.override.needsReview }
            val reviewOverrides = parseResult.exceptionOverrides.filter { it.override.needsReview }
            val totalReadyCount = parseResult.parsedItems.size + validOverrides.size
            val totalReviewCount = parseResult.ambiguousItems.size + reviewOverrides.size

            if (totalReadyCount > 0) {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    padding = PaddingValues(12.dp),
                    modifier = Modifier.testTag("text_input_parsed_card"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "解釈できた内容（${totalReadyCount}件）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    parseResult.parsedItems.forEach { item ->
                        ParsedLinePreviewRow(item = item, isAmbiguous = false)
                    }
                    validOverrides.forEach { item ->
                        ParsedOverridePreviewRow(item = item)
                    }
                }
            }

            if (totalReviewCount > 0) {
                SharpBlock(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    padding = PaddingValues(12.dp),
                    modifier = Modifier.testTag("text_input_ambiguous_card"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "要確認の内容（${totalReviewCount}件）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = "あいまいな行や確認が必要な休止・振替は、次の「確かめる」で直してから登録できます。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    parseResult.ambiguousItems.forEach { item ->
                        ParsedLinePreviewRow(item = item, isAmbiguous = true)
                    }
                    reviewOverrides.forEach { item ->
                        ParsedOverridePreviewRow(item = item)
                    }
                }
            }

            if (parseResult.unparsedLines.isNotEmpty()) {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    padding = PaddingValues(12.dp),
                    modifier = Modifier.testTag("text_input_unparsed_card"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "予定にせず原文メモとして残す行（${parseResult.unparsedLines.size}行）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    parseResult.unparsedLines.forEach { unparsed ->
                        Text(
                            text = "・${unparsed.sourceText}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParsedLinePreviewRow(
    item: FreeTextParsedLine,
    isAmbiguous: Boolean,
) {
    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SharpBadge(
                text = if (isAmbiguous) "要確認" else item.rule.category.labelJa,
                containerColor = if (isAmbiguous) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (isAmbiguous) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
            Text(
                text = item.rule.name.ifBlank { "（名称未入力・要確認）" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = buildString {
                append(describeCandidateRule(item.rule))
                if (item.rule.timeWindow.isNotBlank()) {
                    append(" ・ ")
                    append(item.rule.timeWindow)
                }
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "元の行: ${item.sourceText}（${item.note}）",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ParsedOverridePreviewRow(
    item: FreeTextParsedOverrideLine,
) {
    val ov = item.override
    val kindLabel = when {
        ov.isSubstitute -> "振替"
        ov.isPeriodSkip -> "期間休止"
        else -> "休止"
    }
    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SharpBadge(
                text = if (ov.needsReview) "要確認" else kindLabel,
                containerColor = if (ov.needsReview) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (ov.needsReview) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
            if (ov.needsReview) {
                SharpBadge(
                    text = kindLabel,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = ov.targetRuleName.ifBlank { ov.categoryLabel }.ifBlank { "（分類未特定・要確認）" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = formatOverrideSummaryLine(ov),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (ov.needsReview && ov.validationMessage.isNotBlank()) {
            Text(
                text = ov.validationMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text(
            text = "元の行: ${item.sourceText}（${item.note}）",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatOverrideSummaryLine(ov: CandidateExceptionOverride): String {
    val startText = AppDate.parseIso(ov.startDateIso)?.formatShortJapanese() ?: ov.startDateIso.ifBlank { "未定" }
    return when {
        ov.isSubstitute -> {
            val subText = ov.substituteDateIso?.let { AppDate.parseIso(it)?.formatShortJapanese() ?: it } ?: "未定"
            "元の日: $startText → 振替先: $subText"
        }
        ov.isPeriodSkip -> {
            val endText = ov.endDateIso?.let { AppDate.parseIso(it)?.formatShortJapanese() ?: it } ?: "未定"
            "休止期間: $startText 〜 $endText"
        }
        else -> "休止日: $startText"
    }
}

private fun describeCandidateRule(rule: CandidateRule): String {
    val entity = ScheduleRuleEntity(
        name = rule.name,
        category = rule.category.name,
        recurrenceType = rule.recurrenceType.name,
        weekdaysCsv = rule.weekdaysCsv,
        nthWeeksCsv = rule.nthWeeksCsv,
        nthWeekday = rule.nthWeekday,
        monthParity = rule.monthParity,
        monthOfYear = rule.monthOfYear,
        dayOfMonth = rule.dayOfMonth,
        oneOffDateIso = rule.oneOffDateIso,
    )
    return ScheduleDateCalculator.describeRecurrence(entity)
}
