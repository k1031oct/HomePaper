package app.homepaper.prototype.ui.registration.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.parser.CandidateExceptionOverride
import app.homepaper.prototype.domain.parser.OcrLineToken
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpChoiceChip
import app.homepaper.prototype.ui.components.SharpDangerTonalButton
import app.homepaper.prototype.ui.components.SharpDialog
import app.homepaper.prototype.ui.components.SharpFeedbackBlock
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextField
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton

@Composable
internal fun RuleCandidateCard(
    rule: ScheduleRuleEntity,
    exceptions: List<ScheduleExceptionEntity>,
    isSelected: Boolean,
    onFocus: () -> Unit,
    onAdopt: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val bg = if (isSelected) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.surface
    }
    SharpBlock(
        color = bg,
        padding = PaddingValues(14.dp),
        onClick = onFocus,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (rule.needsReview || rule.name.isBlank()) {
                NeedsReviewBadge()
            } else {
                AdoptedBadge()
            }
            if (rule.districtTag.isNotBlank()) {
                DistrictBadge(rule.districtTag)
            }
            Text(
                text = rule.name.ifBlank { "（名称未入力・要確認）" },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = buildString {
                append(RuleCategory.fromNameOrDefault(rule.category).labelJa)
                append(" ・ ")
                append(ScheduleDateCalculator.describeRecurrence(rule))
                if (rule.timeWindow.isNotBlank()) {
                    append(" ・ ")
                    append(rule.timeWindow)
                }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (rule.extractionReason.isNotBlank()) {
            Text(
                text = rule.extractionReason,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (exceptions.isNotEmpty()) {
            val preview = exceptions.take(3).joinToString(" / ") { ex ->
                if (ex.substituteDateIso != null) {
                    "${ex.skipDateIso}→${ex.substituteDateIso}"
                } else {
                    "${ex.skipDateIso}休止"
                }
            }
            Text(
                text = "例外・振替 (${exceptions.size}件): $preview",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        CandidateActionRow(
            showAdopt = rule.needsReview,
            onAdopt = onAdopt,
            onEdit = onEdit,
            onDelete = onDelete,
        )
    }
}

@Composable
internal fun FactCandidateCard(
    fact: FactEntity,
    isSelected: Boolean,
    onFocus: () -> Unit,
    onAdopt: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val bg = if (isSelected) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.surface
    }
    SharpBlock(
        color = bg,
        padding = PaddingValues(14.dp),
        onClick = onFocus,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (fact.needsReview || fact.value.isBlank()) {
                NeedsReviewBadge()
            } else {
                AdoptedBadge()
            }
            Text(
                text = fact.itemName.ifBlank { "（項目名未入力）" },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = fact.value.ifBlank { "（値未入力・原本確認）" },
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = buildString {
                append(fact.category)
                if (fact.sourcePage != null) append(" ・ P${fact.sourcePage}")
                append(" ・ 確信度:${FactConfidence.fromNameOrDefault(fact.confidence).labelJa}")
                if (fact.note.isNotBlank()) append(" ・ ${fact.note}")
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CandidateActionRow(
            showAdopt = fact.needsReview,
            onAdopt = onAdopt,
            onEdit = onEdit,
            onDelete = onDelete,
        )
    }
}

@Composable
internal fun ContactCandidateCard(
    contact: ContactEntity,
    isSelected: Boolean,
    onFocus: () -> Unit,
    onAdopt: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val bg = if (isSelected) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.surface
    }
    SharpBlock(
        color = bg,
        padding = PaddingValues(14.dp),
        onClick = onFocus,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (contact.needsReview || contact.name.isBlank()) {
                NeedsReviewBadge()
            } else {
                AdoptedBadge()
            }
            Text(
                text = contact.name.ifBlank { "（名称未入力・要確認）" },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        val meta = listOf(contact.role, contact.phone, contact.email, contact.url)
            .filter { it.isNotBlank() }
            .joinToString(" / ")
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        CandidateActionRow(
            showAdopt = contact.needsReview,
            onAdopt = onAdopt,
            onEdit = onEdit,
            onDelete = onDelete,
        )
    }
}

@Composable
internal fun ExceptionOverrideCandidateCard(
    override: CandidateExceptionOverride,
    onAdopt: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val kindBadge = when {
        override.isSubstitute -> "振替"
        override.isPeriodSkip -> "期間休止"
        else -> "休止"
    }
    val typeText = when {
        override.isSubstitute -> "振替"
        override.isPeriodSkip -> "休止（期間指定）"
        else -> "休止"
    }
    val categoryDisplay = override.targetRuleName.ifBlank {
        override.categoryLabel.ifBlank { "（分類未特定・要確認）" }
    }
    val startParsed = AppDate.parseIso(override.startDateIso)
    val endParsed = override.endDateIso?.let { AppDate.parseIso(it) }
    val subParsed = override.substituteDateIso?.let { AppDate.parseIso(it) }

    val startDisplay = startParsed?.formatShortJapanese() ?: override.startDateIso.ifBlank { "未定" }
    val originalDateDisplay = if (!override.isSubstitute && endParsed != null && startParsed != null && endParsed >= startParsed) {
        val days = startParsed.daysUntil(endParsed) + 1
        "$startDisplay 〜 ${endParsed.formatShortJapanese()}（計${days}日間）"
    } else if (!override.isSubstitute && !override.endDateIso.isNullOrBlank()) {
        "$startDisplay 〜 ${override.endDateIso}"
    } else {
        startDisplay
    }
    val substituteDisplay = subParsed?.formatShortJapanese() ?: override.substituteDateIso.orEmpty()

    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(14.dp),
        modifier = Modifier.testTag("exception_override_card_${override.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (override.needsReview) {
                NeedsReviewBadge()
            } else {
                AdoptedBadge()
            }
            SharpBadge(
                text = kindBadge,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                text = categoryDisplay,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = "分類: $categoryDisplay ・ 種別: $typeText",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = if (override.isSubstitute) {
                "元の日: $originalDateDisplay ・ 振替先: $substituteDisplay"
            } else {
                "元の日: $originalDateDisplay ・ 振替先: なし（休止）"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        if (override.sourceText.isNotBlank()) {
            Text(
                text = "元の行: ${override.sourceText}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (override.validationMessage.isNotBlank()) {
            Text(
                text = override.validationMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        CandidateActionRow(
            showAdopt = override.needsReview && !override.hardBlocker,
            onAdopt = onAdopt,
            onEdit = onEdit,
            onDelete = onDelete,
        )
    }
}

@Composable
private fun CandidateActionRow(
    showAdopt: Boolean,
    onAdopt: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showAdopt) {
            SharpTonalButton(
                text = "採用",
                onClick = onAdopt,
                icon = Icons.Default.Check,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .weight(1f)
                    .testTag("candidate_adopt_button"),
            )
        }
        SharpTonalButton(
            text = "修正",
            onClick = onEdit,
            icon = Icons.Default.Edit,
            modifier = Modifier
                .weight(1f)
                .testTag("candidate_edit_button"),
        )
        SharpDangerTonalButton(
            text = "削除",
            onClick = onDelete,
            icon = Icons.Default.Delete,
            modifier = Modifier
                .weight(1f)
                .testTag("candidate_delete_button"),
        )
    }
}

@Composable
internal fun CandidateSectionHeaderRow(title: String, onAdd: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        SharpTextLink(
            text = "+ 手入力追加",
            onClick = onAdd,
        )
    }
}

@Composable
internal fun EmptyCandidateHint(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RectangleShape,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
private fun NeedsReviewBadge() {
    SharpBadge(
        text = "要確認",
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        icon = Icons.Default.Warning,
    )
}

@Composable
private fun AdoptedBadge() {
    SharpBadge(
        text = "採用済",
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        icon = Icons.Default.Check,
    )
}

@Composable
private fun DistrictBadge(district: String) {
    SharpBadge(
        text = district,
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    )
}

@Composable
internal fun TokenAssignDialog(
    token: OcrLineToken,
    onDismiss: () -> Unit,
    onAssignFact: () -> Unit,
    onAssignRule: () -> Unit,
    onAssignContact: () -> Unit,
) {
    SharpDialog(
        onDismissRequest = onDismiss,
        title = "読み取り文字を割り当て",
        buttons = {
            SharpTonalButton(text = "キャンセル", onClick = onDismiss)
        },
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RectangleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = token.text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(12.dp),
            )
        }
        Text(
            text = "この文字をどの項目として登録しますか？（選択後に編集画面で修正できます）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SharpTonalButton(
            text = "予定・期限ルールへ割当",
            onClick = onAssignRule,
            icon = Icons.Default.Add,
            modifier = Modifier.fillMaxWidth(),
        )
        SharpTonalButton(
            text = "情報項目（値・分類）へ割当",
            onClick = onAssignFact,
            icon = Icons.Default.Add,
            modifier = Modifier.fillMaxWidth(),
        )
        SharpTonalButton(
            text = "連絡先へ割当",
            onClick = onAssignContact,
            icon = Icons.Default.Add,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun FactEditDialog(
    initialFact: FactEntity,
    onDismiss: () -> Unit,
    onSave: (FactEntity) -> Unit,
) {
    var category by remember { mutableStateOf(initialFact.category) }
    var itemName by remember { mutableStateOf(initialFact.itemName) }
    var value by remember { mutableStateOf(initialFact.value) }
    var note by remember { mutableStateOf(initialFact.note) }

    SharpDialog(
        onDismissRequest = onDismiss,
        title = "情報項目の編集",
        buttons = {
            SharpTonalButton(text = "キャンセル", onClick = onDismiss)
            SharpPrimaryButton(
                text = "保存",
                onClick = {
                    onSave(
                        initialFact.copy(
                            category = category.trim().ifBlank { "その他" },
                            itemName = itemName.trim(),
                            value = value.trim(),
                            note = note.trim(),
                            confidence = FactConfidence.HIGH.name,
                            needsReview = value.isBlank(),
                        )
                    )
                },
            )
        },
    ) {
        SharpTextField(
            value = category,
            onValueChange = { category = it },
            label = "カテゴリ（例: 賃貸契約、ごみ分別）",
            singleLine = true,
        )
        SharpTextField(
            value = itemName,
            onValueChange = { itemName = it },
            label = "項目名（例: 解約予告期限、賃料）",
            singleLine = true,
        )
        SharpTextField(
            value = value,
            onValueChange = { value = it },
            label = "値（読めない場合は空欄のまま可）",
        )
        SharpTextField(
            value = note,
            onValueChange = { note = it },
            label = "補足メモ",
        )
    }
}

@Composable
internal fun ContactEditDialog(
    initialContact: ContactEntity,
    onDismiss: () -> Unit,
    onSave: (ContactEntity) -> Unit,
) {
    var name by remember { mutableStateOf(initialContact.name) }
    var role by remember { mutableStateOf(initialContact.role) }
    var phone by remember { mutableStateOf(initialContact.phone) }
    var email by remember { mutableStateOf(initialContact.email) }
    var url by remember { mutableStateOf(initialContact.url) }
    var address by remember { mutableStateOf(initialContact.address) }
    var note by remember { mutableStateOf(initialContact.note) }

    SharpDialog(
        onDismissRequest = onDismiss,
        title = "連絡先の編集",
        buttons = {
            SharpTonalButton(text = "キャンセル", onClick = onDismiss)
            SharpPrimaryButton(
                text = "保存",
                onClick = {
                    onSave(
                        initialContact.copy(
                            name = name.trim(),
                            role = role.trim(),
                            phone = phone.trim(),
                            email = email.trim(),
                            url = url.trim(),
                            address = address.trim(),
                            note = note.trim(),
                            needsReview = name.isBlank(),
                        )
                    )
                },
            )
        },
    ) {
        SharpTextField(value = name, onValueChange = { name = it }, label = "名称", singleLine = true)
        SharpTextField(value = role, onValueChange = { role = it }, label = "役割（例: 管理会社、自治体窓口）", singleLine = true)
        SharpTextField(value = phone, onValueChange = { phone = it }, label = "電話番号", singleLine = true)
        SharpTextField(value = email, onValueChange = { email = it }, label = "メール", singleLine = true)
        SharpTextField(value = url, onValueChange = { url = it }, label = "URL", singleLine = true)
        SharpTextField(value = address, onValueChange = { address = it }, label = "住所", singleLine = true)
        SharpTextField(value = note, onValueChange = { note = it }, label = "補足")
    }
}

@Composable
fun FeedbackReportDialog(
    documentTitle: String,
    onDismiss: () -> Unit,
    onSaveLocal: (summary: String, detail: String) -> Unit,
    onShareText: (summary: String, detail: String) -> Unit,
) {
    var summary by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }

    SharpDialog(
        onDismissRequest = onDismiss,
        title = "自動読み取りのフィードバック・メモ",
        buttons = {
            SharpTonalButton(text = "閉じる", onClick = onDismiss)
            SharpTonalButton(
                text = "共有",
                icon = Icons.Default.Share,
                onClick = { onShareText(summary.ifBlank { "自動読み取りの報告" }, detail) },
            )
            SharpPrimaryButton(
                text = "端末保存",
                onClick = { onSaveLocal(summary.ifBlank { "自動読み取りのメモ" }, detail) },
            )
        },
    ) {
        Text(
            text = "自動での外部送信は行いません。端末内メモに保存するか、共有シートで任意のアプリへ出力できます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (documentTitle.isNotBlank()) {
            Text(
                text = "対象書類: $documentTitle",
                style = MaterialTheme.typography.labelLarge,
            )
        }
        SharpTextField(
            value = summary,
            onValueChange = { summary = it },
            label = "気になった点（例: OCR誤読、繰り返し条件の誤抽出）",
            singleLine = true,
        )
        SharpTextField(
            value = detail,
            onValueChange = { detail = it },
            label = "詳細メモ",
            minLines = 3,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExceptionOverrideEditDialog(
    initialOverride: CandidateExceptionOverride,
    availableRules: List<ScheduleRuleEntity>,
    onDismiss: () -> Unit,
    onSave: (CandidateExceptionOverride) -> Unit,
) {
    var selectedRuleId by remember { mutableStateOf(initialOverride.targetRuleId) }
    var categoryLabel by remember {
        mutableStateOf(initialOverride.categoryLabel.ifBlank { initialOverride.targetRuleName })
    }
    var isSubstitute by remember { mutableStateOf(initialOverride.isSubstitute) }
    var startDateIso by remember { mutableStateOf(initialOverride.startDateIso) }
    var endDateIso by remember { mutableStateOf(initialOverride.endDateIso.orEmpty()) }
    var substituteDateIso by remember { mutableStateOf(initialOverride.substituteDateIso.orEmpty()) }
    var reason by remember { mutableStateOf(initialOverride.reason) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    SharpDialog(
        onDismissRequest = onDismiss,
        title = "休止・振替の確認と修正",
        buttons = {
            SharpTonalButton(text = "キャンセル", onClick = onDismiss)
            SharpPrimaryButton(
                text = "保存",
                onClick = {
                    val parsedStart = AppDate.parseIso(startDateIso.trim())
                    if (parsedStart == null) {
                        errorMessage = "元の日は YYYY-MM-DD 形式で入力してください。"
                        return@SharpPrimaryButton
                    }
                    if (isSubstitute) {
                        val parsedSub = AppDate.parseIso(substituteDateIso.trim())
                        if (parsedSub == null) {
                            errorMessage = "振替先は YYYY-MM-DD 形式で入力してください。"
                            return@SharpPrimaryButton
                        }
                        if (parsedSub == parsedStart) {
                            errorMessage = "振替先の日付が元の日と同じです。"
                            return@SharpPrimaryButton
                        }
                        val matchedRule = availableRules.firstOrNull { it.id == selectedRuleId }
                        val resolvedLabel = categoryLabel.trim().ifBlank { matchedRule?.name.orEmpty() }
                        onSave(
                            initialOverride.copy(
                                categoryLabel = resolvedLabel,
                                targetRuleId = selectedRuleId,
                                targetRuleName = matchedRule?.name.orEmpty(),
                                startDateIso = parsedStart.toIsoString(),
                                endDateIso = null,
                                substituteDateIso = parsedSub.toIsoString(),
                                reason = reason.trim(),
                                hardBlocker = false,
                                validationMessage = "",
                                userAdopted = false,
                            )
                        )
                    } else {
                        val trimmedEnd = endDateIso.trim()
                        val parsedEnd = if (trimmedEnd.isEmpty()) {
                            null
                        } else {
                            AppDate.parseIso(trimmedEnd) ?: run {
                                errorMessage = "終了日は YYYY-MM-DD 形式で入力してください（1日のみなら空欄）。"
                                return@SharpPrimaryButton
                            }
                        }
                        if (parsedEnd != null && parsedEnd < parsedStart) {
                            errorMessage = "終了日が開始日より前になっています。"
                            return@SharpPrimaryButton
                        }
                        val matchedRule = availableRules.firstOrNull { it.id == selectedRuleId }
                        val resolvedLabel = categoryLabel.trim().ifBlank { matchedRule?.name.orEmpty() }
                        onSave(
                            initialOverride.copy(
                                categoryLabel = resolvedLabel,
                                targetRuleId = selectedRuleId,
                                targetRuleName = matchedRule?.name.orEmpty(),
                                startDateIso = parsedStart.toIsoString(),
                                endDateIso = parsedEnd?.takeIf { it > parsedStart }?.toIsoString(),
                                substituteDateIso = null,
                                reason = reason.trim(),
                                hardBlocker = false,
                                validationMessage = "",
                                userAdopted = false,
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("exception_override_save_button"),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 440.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("対象の予定・分類", style = MaterialTheme.typography.labelLarge)
            if (availableRules.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    availableRules.distinctBy { it.id }.forEach { rule ->
                        SharpChoiceChip(
                            label = rule.name,
                            selected = selectedRuleId == rule.id,
                            onClick = {
                                selectedRuleId = rule.id
                                categoryLabel = rule.name
                            },
                        )
                    }
                }
            } else {
                Text(
                    text = "対象の予定がまだ見つかりません。先に上の「予定・ごみ収集」から予定を追加してください。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SharpTextField(
                value = categoryLabel,
                onValueChange = { categoryLabel = it },
                label = "分類名（例: 可燃ごみ、資源ごみ）",
                singleLine = true,
            )

            Text("種別", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SharpChoiceChip(
                    label = "休止",
                    selected = !isSubstitute,
                    onClick = { isSubstitute = false },
                )
                SharpChoiceChip(
                    label = "振替",
                    selected = isSubstitute,
                    onClick = { isSubstitute = true },
                )
            }

            SharpTextField(
                value = startDateIso,
                onValueChange = { startDateIso = it },
                label = if (isSubstitute) "元の日（YYYY-MM-DD）" else "元の日 / 開始日（YYYY-MM-DD）",
                placeholder = AppDate.today().plusDays(7).toIsoString(),
                singleLine = true,
            )

            if (isSubstitute) {
                SharpTextField(
                    value = substituteDateIso,
                    onValueChange = { substituteDateIso = it },
                    label = "振替先（YYYY-MM-DD・必須）",
                    placeholder = AppDate.today().plusDays(10).toIsoString(),
                    singleLine = true,
                )
            } else {
                SharpTextField(
                    value = endDateIso,
                    onValueChange = { endDateIso = it },
                    label = "休止終了日（期間休止のみ・YYYY-MM-DD / 空欄可）",
                    placeholder = "1日のみなら空欄",
                    singleLine = true,
                )
            }

            SharpTextField(
                value = reason,
                onValueChange = { reason = it },
                label = "メモ・理由（任意）",
                singleLine = true,
            )

            if (errorMessage != null) {
                SharpFeedbackBlock(text = errorMessage!!, isError = true)
            }
        }
    }
}
