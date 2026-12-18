package app.homepaper.prototype.ui.registration.steps

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.parser.CandidateExceptionOverride
import app.homepaper.prototype.domain.parser.CommonEntityExtractor
import app.homepaper.prototype.domain.parser.DraftExceptionOverrideCodec
import app.homepaper.prototype.domain.parser.FreeTextRuleParser
import app.homepaper.prototype.domain.parser.OcrBox
import app.homepaper.prototype.domain.parser.OcrLayoutCodec
import app.homepaper.prototype.domain.parser.OcrLineToken
import app.homepaper.prototype.domain.registration.RegistrationBoardState
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.HighlightedDocumentImage
import app.homepaper.prototype.ui.components.RuleEditDialog
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpChoiceChip
import app.homepaper.prototype.ui.components.SharpFeedbackBlock
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextField
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton
import app.homepaper.prototype.ui.components.ZoomableImageDialog

/**
 * Shared "確かめる" review body used BOTH inside the Registration Board Step `REVIEW`
 * (for CAPTURE and TEXT_INPUT) and inside `ReviewScreen` for existing document editing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewDocumentContent(
    documentId: Long,
    viewModel: HomePaperViewModel,
    enforceReviewGate: Boolean,
    showFeedbackTriggerInBody: Boolean,
    modifier: Modifier = Modifier,
) {
    val document by viewModel.observeDocument(documentId).collectAsStateWithLifecycle(initialValue = null)
    val facts by viewModel.observeFactsForDocument(documentId).collectAsStateWithLifecycle(initialValue = emptyList())
    val contacts by viewModel.observeContactsForDocument(documentId).collectAsStateWithLifecycle(initialValue = emptyList())
    val rules by viewModel.observeRulesForDocument(documentId).collectAsStateWithLifecycle(initialValue = emptyList())
    val confirmedRules by viewModel.confirmedRules.collectAsStateWithLifecycle()
    val allExceptions by viewModel.allExceptions.collectAsStateWithLifecycle()

    val exceptionsByRuleId = remember(allExceptions) { allExceptions.groupBy { it.ruleId } }
    val context = LocalContext.current

    var zoomStartIndex by remember { mutableStateOf<Int?>(null) }
    var editingFact by remember { mutableStateOf<FactEntity?>(null) }
    var editingContact by remember { mutableStateOf<ContactEntity?>(null) }
    var editingRule by remember { mutableStateOf<ScheduleRuleEntity?>(null) }
    var editingOverride by remember { mutableStateOf<CandidateExceptionOverride?>(null) }
    var showFeedbackDialog by remember { mutableStateOf(false) }

    var selectedPageNumber by remember(documentId) { mutableIntStateOf(1) }
    var activeHighlightBox by remember(documentId) { mutableStateOf<OcrBox?>(null) }
    var activeHighlightKey by remember(documentId) { mutableStateOf<String?>(null) }
    var activeHighlightLabel by remember(documentId) { mutableStateOf<String?>(null) }
    var tokenAssignMode by remember(documentId) { mutableStateOf(false) }
    var showTokenChipPanel by remember(documentId) { mutableStateOf(false) }
    var tappedTokenForAssign by remember(documentId) { mutableStateOf<OcrLineToken?>(null) }

    val currentDoc = document
    if (currentDoc == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "確認する内容を準備しています...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val availableRulesForOverride = remember(currentDoc.id, rules, confirmedRules) {
        (rules + confirmedRules.filter { it.documentId != currentDoc.id }).distinctBy { it.id }
    }
    val stagedOverrides = remember(currentDoc.ocrLayoutSerialized) {
        DraftExceptionOverrideCodec.decodeOverrides(currentDoc.ocrLayoutSerialized)
    }
    val liveOverrides = remember(stagedOverrides, currentDoc.id, currentDoc.isConfirmed, availableRulesForOverride, allExceptions) {
        if (currentDoc.isConfirmed || stagedOverrides.isEmpty()) {
            stagedOverrides
        } else {
            val refs = availableRulesForOverride.map { r ->
                FreeTextRuleParser.RuleReference(ruleId = r.id, draftIndex = null, entity = r)
            }
            FreeTextRuleParser.validateExceptionOverrides(
                overrides = stagedOverrides,
                availableRules = refs,
                existingExceptions = allExceptions,
            )
        }
    }

    val gate = remember(currentDoc.id, rules, facts, contacts, liveOverrides) {
        RegistrationBoardState.evaluateReviewGate(
            hasDocument = true,
            unreviewedRuleCount = rules.count { it.needsReview || it.name.isBlank() },
            unreviewedFactCount = facts.count { it.needsReview || it.value.isBlank() },
            unreviewedContactCount = contacts.count { it.needsReview || it.name.isBlank() },
            unreviewedExceptionCount = liveOverrides.count { it.needsReview },
        )
    }

    val imagePaths = remember(currentDoc) { currentDoc.imagePaths() }
    val ocrLayouts = remember(currentDoc.ocrLayoutSerialized) {
        OcrLayoutCodec.decode(currentDoc.ocrLayoutSerialized)
    }
    val detectedDistricts = remember(currentDoc.detectedDistrictsCsv) {
        currentDoc.detectedDistricts()
    }
    var selectedDistrict by remember(detectedDistricts) {
        mutableStateOf(detectedDistricts.firstOrNull().orEmpty())
    }
    val currentPageLines = remember(ocrLayouts, selectedPageNumber) {
        ocrLayouts.firstOrNull { it.pageNumber == selectedPageNumber }?.allLines
            ?: ocrLayouts.firstOrNull()?.allLines.orEmpty()
    }

    fun focusCandidate(key: String, label: String, sourcePage: Int?, boxEncoded: String) {
        activeHighlightKey = key
        activeHighlightLabel = label
        if (sourcePage != null && sourcePage >= 1) {
            selectedPageNumber = sourcePage
        }
        activeHighlightBox = OcrBox.decode(boxEncoded)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (enforceReviewGate && gate.blockerMessage != null) {
            item {
                SharpFeedbackBlock(
                    text = gate.blockerMessage,
                    isError = true,
                    modifier = Modifier.testTag("review_gate_blocker_banner"),
                )
            }
        }

        // Document status & on-device extraction source note
        item {
            SharpBlock(
                color = if (currentDoc.isConfirmed) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                contentColor = if (currentDoc.isConfirmed) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                padding = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = if (currentDoc.isConfirmed) Icons.Default.CheckCircle else Icons.Default.PendingActions,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (currentDoc.isConfirmed) {
                                "登録済み（通知・検索の対象）"
                            } else {
                                "登録前の確かめ"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (showFeedbackTriggerInBody) {
                        SharpTextLink(
                            text = "問題報告メモ",
                            onClick = { showFeedbackDialog = true },
                            modifier = Modifier.testTag("review_feedback_button"),
                        )
                    }
                }
                Text(
                    text = if (currentDoc.isConfirmed) {
                        "原本画像と登録データはこの端末内だけに保存されています。"
                    } else if (enforceReviewGate) {
                        "「要確認」をすべて解消すると下の「登録」ボタンから反映できます。"
                    } else {
                        "内容を確認し、必要に応じて修正してから保存してください。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                if (currentDoc.extractionSourceNote.isNotBlank()) {
                    Text(
                        text = currentDoc.extractionSourceNote,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Multi-district selector (never silently chooses one!)
        if (detectedDistricts.size >= 2) {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    padding = PaddingValues(14.dp),
                    modifier = Modifier.testTag("review_district_selector_card"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.LocationCity, contentDescription = "複数地区の選択")
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "複数地区が検出されました（要選択）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = "勝手には絞り込んでいません。お住まいの地区を選んで不要な地区の候補を除外できます。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        detectedDistricts.forEach { district ->
                            SharpChoiceChip(
                                label = district,
                                selected = selectedDistrict == district,
                                onClick = { selectedDistrict = district },
                            )
                        }
                    }
                    SharpPrimaryButton(
                        text = "「${selectedDistrict}」の候補だけ残す",
                        onClick = {
                            if (selectedDistrict.isNotBlank()) {
                                viewModel.filterRulesByDistrict(documentId, selectedDistrict)
                            }
                        },
                        enabled = selectedDistrict.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("review_apply_district_button"),
                    )
                }
            }
        }

        // Original image with bounding box highlight & tap-to-assign overlay
        if (imagePaths.isNotEmpty()) {
            item {
                val pageIdx = (selectedPageNumber - 1).coerceIn(0, imagePaths.lastIndex)
                SharpBlock(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    padding = PaddingValues(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "原本プレビュー（読み取り箇所表示）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "P${pageIdx + 1}/${imagePaths.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = activeHighlightLabel?.let { "ハイライト中: $it" }
                            ?: "下の項目をタップすると、原本上の読み取り箇所を枠で表示します。",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (activeHighlightLabel != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    HighlightedDocumentImage(
                        filePath = imagePaths[pageIdx],
                        contentDescription = "原本 ${pageIdx + 1}ページ目",
                        highlightBox = activeHighlightBox,
                        ocrLines = currentPageLines,
                        showAllTokens = tokenAssignMode,
                        onTokenTapped = { token -> tappedTokenForAssign = token },
                        onImageTapped = { zoomStartIndex = pageIdx },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp),
                    )
                    if (imagePaths.size > 1) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            imagePaths.indices.forEach { idx ->
                                SharpChoiceChip(
                                    label = "P${idx + 1}",
                                    selected = pageIdx == idx,
                                    onClick = { selectedPageNumber = idx + 1 },
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SharpTonalButton(
                            text = if (tokenAssignMode) "割当モードON" else "文字タップ割当",
                            onClick = { tokenAssignMode = !tokenAssignMode },
                            enabled = currentPageLines.isNotEmpty(),
                            icon = Icons.Default.TouchApp,
                            containerColor = if (tokenAssignMode) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (tokenAssignMode) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("review_toggle_tap_assign_button"),
                        )
                        SharpTonalButton(
                            text = "拡大表示",
                            onClick = { zoomStartIndex = pageIdx },
                            icon = Icons.Default.ZoomIn,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // OCR token chip list escape hatch
        if (currentPageLines.isNotEmpty()) {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    padding = PaddingValues(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "読み取り文字から割当 (${currentPageLines.size}行)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        SharpTextLink(
                            text = if (showTokenChipPanel) "閉じる" else "一覧を開く",
                            onClick = { showTokenChipPanel = !showTokenChipPanel },
                        )
                    }
                    if (showTokenChipPanel || imagePaths.isEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            currentPageLines.take(40).forEach { token ->
                                SharpChoiceChip(
                                    label = token.text.take(24),
                                    selected = false,
                                    onClick = {
                                        activeHighlightBox = token.box
                                        activeHighlightLabel = token.text
                                        tappedTokenForAssign = token
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Document title edit
        item {
            var titleDraft by remember(currentDoc.id, currentDoc.title) { mutableStateOf(currentDoc.title) }
            SharpBlock(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                padding = PaddingValues(14.dp),
            ) {
                Text(
                    text = "書類情報（${DocumentType.fromNameOrDefault(currentDoc.docType).labelJa}）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SharpTextField(
                        value = titleDraft,
                        onValueChange = { titleDraft = it },
                        label = "タイトル",
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    SharpTonalButton(
                        text = "反映",
                        onClick = {
                            viewModel.updateDocumentMetadata(currentDoc.copy(title = titleDraft.trim()))
                        },
                    )
                }
            }
        }

        // Section 1: Schedule Rules
        item {
            CandidateSectionHeaderRow(
                title = "予定・ごみ収集 (${rules.size})",
                onAdd = {
                    editingRule = ScheduleRuleEntity(
                        documentId = documentId,
                        name = "",
                        category = RuleCategory.GARBAGE.name,
                        isConfirmed = currentDoc.isConfirmed,
                        needsReview = true,
                    )
                },
            )
        }
        if (rules.isEmpty()) {
            item { EmptyCandidateHint("予定はまだありません。「手入力追加」または文字タップから作成できます。") }
        } else {
            items(rules, key = { "rule_${it.id}" }) { rule ->
                val cardKey = "rule_${rule.id}"
                RuleCandidateCard(
                    rule = rule,
                    exceptions = exceptionsByRuleId[rule.id].orEmpty(),
                    isSelected = activeHighlightKey == cardKey,
                    onFocus = {
                        focusCandidate(
                            key = cardKey,
                            label = rule.name.ifBlank { "予定" },
                            sourcePage = rule.sourcePage,
                            boxEncoded = rule.highlightBoxEncoded,
                        )
                    },
                    onAdopt = { viewModel.adoptRule(rule) },
                    onEdit = { editingRule = rule },
                    onDelete = { viewModel.deleteRule(rule.id) },
                )
            }
        }

        // Section 1b: Staged Skip / Substitute Overrides
        if (liveOverrides.isNotEmpty() || (!currentDoc.isConfirmed && imagePaths.isEmpty())) {
            item {
                CandidateSectionHeaderRow(
                    title = "休止・振替 (${liveOverrides.size})",
                    onAdd = {
                        editingOverride = CandidateExceptionOverride(
                            id = "ov_manual_${System.currentTimeMillis()}",
                            categoryLabel = "",
                            sourceText = "",
                            startDateIso = AppDate.today().plusDays(7).toIsoString(),
                            needsReview = true,
                        )
                    },
                )
            }
            if (liveOverrides.isEmpty()) {
                item { EmptyCandidateHint("休止や振替の候補はありません。「手入力追加」から追加できます。") }
            } else {
                items(liveOverrides, key = { "ov_${it.id}" }) { ov ->
                    ExceptionOverrideCandidateCard(
                        override = ov,
                        onAdopt = { viewModel.adoptDraftExceptionOverride(documentId, ov.id) },
                        onEdit = { editingOverride = ov },
                        onDelete = { viewModel.deleteDraftExceptionOverride(documentId, ov.id) },
                    )
                }
            }
        }

        // Section 2: Facts
        item {
            CandidateSectionHeaderRow(
                title = "メモ・情報項目 (${facts.size})",
                onAdd = {
                    editingFact = FactEntity(
                        documentId = documentId,
                        category = DocumentType.fromNameOrDefault(currentDoc.docType).labelJa,
                        sourcePage = if (imagePaths.isNotEmpty()) selectedPageNumber else null,
                        isConfirmed = currentDoc.isConfirmed,
                        needsReview = true,
                    )
                },
            )
        }
        if (facts.isEmpty()) {
            item { EmptyCandidateHint("情報項目はまだありません。「手入力追加」から登録できます。") }
        } else {
            items(facts, key = { "fact_${it.id}" }) { fact ->
                val cardKey = "fact_${fact.id}"
                FactCandidateCard(
                    fact = fact,
                    isSelected = activeHighlightKey == cardKey,
                    onFocus = {
                        focusCandidate(
                            key = cardKey,
                            label = fact.itemName.ifBlank { "情報項目" },
                            sourcePage = fact.sourcePage,
                            boxEncoded = fact.highlightBoxEncoded,
                        )
                    },
                    onAdopt = { viewModel.adoptFact(fact) },
                    onEdit = { editingFact = fact },
                    onDelete = { viewModel.deleteFact(fact.id) },
                )
            }
        }

        // Section 3: Contacts
        item {
            CandidateSectionHeaderRow(
                title = "連絡先 (${contacts.size})",
                onAdd = {
                    editingContact = ContactEntity(
                        documentId = documentId,
                        isConfirmed = currentDoc.isConfirmed,
                        needsReview = true,
                    )
                },
            )
        }
        if (contacts.isEmpty()) {
            item { EmptyCandidateHint("連絡先はまだありません。管理会社や窓口を登録できます。") }
        } else {
            items(contacts, key = { "contact_${it.id}" }) { contact ->
                val cardKey = "contact_${contact.id}"
                ContactCandidateCard(
                    contact = contact,
                    isSelected = activeHighlightKey == cardKey,
                    onFocus = {
                        focusCandidate(
                            key = cardKey,
                            label = contact.name.ifBlank { "連絡先" },
                            sourcePage = contact.sourcePage,
                            boxEncoded = contact.highlightBoxEncoded,
                        )
                    },
                    onAdopt = { viewModel.adoptContact(contact) },
                    onEdit = { editingContact = contact },
                    onDelete = { viewModel.deleteContact(contact.id) },
                )
            }
        }
    }

    zoomStartIndex?.let { index ->
        ZoomableImageDialog(
            imagePaths = imagePaths,
            initialIndex = index,
            highlightBox = activeHighlightBox,
            highlightPageIndex = selectedPageNumber - 1,
            onDismiss = { zoomStartIndex = null },
        )
    }

    tappedTokenForAssign?.let { token ->
        TokenAssignDialog(
            token = token,
            onDismiss = { tappedTokenForAssign = null },
            onAssignFact = {
                tappedTokenForAssign = null
                editingFact = FactEntity(
                    documentId = documentId,
                    category = DocumentType.fromNameOrDefault(currentDoc.docType).labelJa,
                    itemName = "",
                    value = token.text,
                    sourcePage = token.pageNumber,
                    highlightBoxEncoded = token.box?.encode().orEmpty(),
                    confidence = FactConfidence.HIGH.name,
                    isConfirmed = currentDoc.isConfirmed,
                    needsReview = true,
                )
            },
            onAssignRule = {
                tappedTokenForAssign = null
                val parsedDate = CommonEntityExtractor.extractFullDates(token.text).firstOrNull()
                    ?: CommonEntityExtractor.extractMonthDayDates(token.text, AppDate.today().year).firstOrNull()
                editingRule = ScheduleRuleEntity(
                    documentId = documentId,
                    name = if (parsedDate != null) "" else token.text.take(24),
                    category = if (currentDoc.docType == DocumentType.GARBAGE_GUIDE.name) {
                        RuleCategory.GARBAGE.name
                    } else {
                        RuleCategory.OTHER.name
                    },
                    recurrenceType = RecurrenceType.ONE_OFF.name,
                    oneOffDateIso = parsedDate?.date?.toIsoString(),
                    sourcePage = token.pageNumber,
                    highlightBoxEncoded = token.box?.encode().orEmpty(),
                    extractionReason = "原本タップから割当: ${token.text}",
                    isConfirmed = currentDoc.isConfirmed,
                    needsReview = true,
                )
            },
            onAssignContact = {
                tappedTokenForAssign = null
                val phone = CommonEntityExtractor.extractPhones(token.text).firstOrNull().orEmpty()
                val email = CommonEntityExtractor.extractEmails(token.text).firstOrNull().orEmpty()
                val url = CommonEntityExtractor.extractUrls(token.text).firstOrNull().orEmpty()
                editingContact = ContactEntity(
                    documentId = documentId,
                    name = if (phone.isEmpty() && email.isEmpty() && url.isEmpty()) token.text else "",
                    phone = phone,
                    email = email,
                    url = url,
                    sourcePage = token.pageNumber,
                    highlightBoxEncoded = token.box?.encode().orEmpty(),
                    isConfirmed = currentDoc.isConfirmed,
                    needsReview = true,
                )
            },
        )
    }

    editingRule?.let { rule ->
        RuleEditDialog(
            initialRule = rule,
            onDismiss = { editingRule = null },
            onSave = { updated ->
                viewModel.upsertRule(updated, editedByUser = currentDoc.isConfirmed && rule.id != 0L)
                editingRule = null
            },
        )
    }

    editingOverride?.let { ov ->
        ExceptionOverrideEditDialog(
            initialOverride = ov,
            availableRules = availableRulesForOverride,
            onDismiss = { editingOverride = null },
            onSave = { updated ->
                viewModel.saveEditedDraftExceptionOverride(documentId, updated)
                editingOverride = null
            },
        )
    }

    editingFact?.let { fact ->
        FactEditDialog(
            initialFact = fact,
            onDismiss = { editingFact = null },
            onSave = { updated ->
                viewModel.upsertFact(updated)
                editingFact = null
            },
        )
    }

    editingContact?.let { contact ->
        ContactEditDialog(
            initialContact = contact,
            onDismiss = { editingContact = null },
            onSave = { updated ->
                viewModel.upsertContact(updated)
                editingContact = null
            },
        )
    }

    if (showFeedbackDialog) {
        FeedbackReportDialog(
            documentTitle = currentDoc.title,
            onDismiss = { showFeedbackDialog = false },
            onSaveLocal = { summary, detail ->
                viewModel.addFeedbackMemo(documentId, summary, detail)
                showFeedbackDialog = false
            },
            onShareText = { summary, detail ->
                val shareBody = "【HomePaper 読み取りフィードバック】\n対象書類: ${currentDoc.title}\n概要: $summary\n詳細: $detail"
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "HomePaper 読み取りフィードバック")
                    putExtra(Intent.EXTRA_TEXT, shareBody)
                }
                context.startActivity(Intent.createChooser(shareIntent, "フィードバックを共有"))
            },
        )
    }
}
