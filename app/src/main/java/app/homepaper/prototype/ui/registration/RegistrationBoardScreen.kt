package app.homepaper.prototype.ui.registration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.homepaper.prototype.domain.parser.DraftExceptionOverrideCodec
import app.homepaper.prototype.domain.parser.FreeTextRuleParser
import app.homepaper.prototype.domain.registration.RegistrationBoardState
import app.homepaper.prototype.domain.registration.RegistrationEntrance
import app.homepaper.prototype.domain.registration.RegistrationStepId
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.SharpTonalButton
import app.homepaper.prototype.ui.registration.steps.CaptureReadStepContent
import app.homepaper.prototype.ui.registration.steps.CaptureSourceStepContent
import app.homepaper.prototype.ui.registration.steps.CompleteBoardStepContent
import app.homepaper.prototype.ui.registration.steps.MunicipalityAreaStepContent
import app.homepaper.prototype.ui.registration.steps.MunicipalityReviewStepContent
import app.homepaper.prototype.ui.registration.steps.MunicipalitySelectStepContent
import app.homepaper.prototype.ui.registration.steps.ReviewDocumentContent
import app.homepaper.prototype.ui.registration.steps.TextWriteStepContent

/**
 * Single unified registration board screen shared by all 3 entrances
 * ("撮る", "テキストで書く", "自治体データ").
 */
@Composable
fun RegistrationBoardScreen(
    entrance: RegistrationEntrance,
    viewModel: HomePaperViewModel,
    onCloseToHome: () -> Unit,
    onSwitchEntrance: (RegistrationEntrance) -> Unit,
) {
    LaunchedEffect(entrance) {
        viewModel.startRegistrationBoard(entrance)
    }

    val rawBoardState by viewModel.boardState.collectAsStateWithLifecycle()
    val extraState by viewModel.boardExtraState.collectAsStateWithLifecycle()
    val captureState by viewModel.captureState.collectAsStateWithLifecycle()
    val textInputState by viewModel.textInputState.collectAsStateWithLifecycle()
    val municipalityState by viewModel.municipalityState.collectAsStateWithLifecycle()
    val nationalState by viewModel.nationalCatalogState.collectAsStateWithLifecycle()
    val catalog by viewModel.municipalityCatalog.collectAsStateWithLifecycle()
    val cachedPackIds by viewModel.cachedPackIds.collectAsStateWithLifecycle()
    val cachedPrefectureCodes by viewModel.cachedSourceCatalogPrefectures.collectAsStateWithLifecycle()
    val subscriptions by viewModel.municipalitySubscriptions.collectAsStateWithLifecycle()

    // Guard first composition frame before LaunchedEffect(entrance) runs so previous entrance never flashes.
    val boardState = remember(rawBoardState, entrance) {
        if (rawBoardState.entrance == entrance) rawBoardState else RegistrationBoardState(entrance = entrance)
    }
    val effectiveExtraState = remember(rawBoardState.entrance, extraState, entrance) {
        if (rawBoardState.entrance == entrance) extraState else BoardExtraUiState()
    }

    val subscriptionsById = remember(subscriptions) {
        subscriptions.associateBy { it.municipalityId }
    }

    val activeDocId = boardState.activeDraftDocId
    val currentDoc by remember(activeDocId) {
        activeDocId?.let { viewModel.observeDocument(it) } ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val docFacts by remember(activeDocId) {
        activeDocId?.let { viewModel.observeFactsForDocument(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val docContacts by remember(activeDocId) {
        activeDocId?.let { viewModel.observeContactsForDocument(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val docRules by remember(activeDocId) {
        activeDocId?.let { viewModel.observeRulesForDocument(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val confirmedRules by viewModel.confirmedRules.collectAsStateWithLifecycle()
    val allExceptions by viewModel.allExceptions.collectAsStateWithLifecycle()

    val stagedOverrides = remember(currentDoc?.ocrLayoutSerialized) {
        DraftExceptionOverrideCodec.decodeOverrides(currentDoc?.ocrLayoutSerialized)
    }
    val liveOverrides = remember(
        stagedOverrides,
        currentDoc?.id,
        currentDoc?.isConfirmed,
        docRules,
        confirmedRules,
        allExceptions,
    ) {
        val doc = currentDoc
        if (doc == null || doc.isConfirmed || stagedOverrides.isEmpty()) {
            stagedOverrides
        } else {
            val refs = (docRules + confirmedRules.filter { it.documentId != doc.id }).map { r ->
                FreeTextRuleParser.RuleReference(ruleId = r.id, draftIndex = null, entity = r)
            }
            FreeTextRuleParser.validateExceptionOverrides(
                overrides = stagedOverrides,
                availableRules = refs,
                existingExceptions = allExceptions,
            )
        }
    }

    val reviewGate = remember(currentDoc, docRules, docFacts, docContacts, liveOverrides) {
        RegistrationBoardState.evaluateReviewGate(
            hasDocument = currentDoc != null,
            unreviewedRuleCount = docRules.count { it.needsReview || it.name.isBlank() },
            unreviewedFactCount = docFacts.count { it.needsReview || it.value.isBlank() },
            unreviewedContactCount = docContacts.count { it.needsReview || it.name.isBlank() },
            unreviewedExceptionCount = liveOverrides.count { it.needsReview },
        )
    }

    val cells = remember(boardState) { boardState.cells() }
    val activeStep = boardState.activeStepId

    val municipalityGate = remember(boardState, effectiveExtraState, municipalityState, nationalState, catalog) {
        if (boardState.entrance == RegistrationEntrance.MUNICIPALITY) {
            MunicipalityRegistrationController.evaluateStepGate(
                boardState = boardState,
                extraState = effectiveExtraState,
                municipalityState = municipalityState,
                nationalState = nationalState,
                catalogItems = catalog,
            )
        } else {
            null
        }
    }

    val isEntranceBusy = when (boardState.entrance) {
        RegistrationEntrance.CAPTURE ->
            captureState.isCopyingImages ||
                captureState.isRunningOcr ||
                captureState.isExtractingCandidates ||
                effectiveExtraState.isProcessing
        RegistrationEntrance.TEXT_INPUT ->
            textInputState.isSaving || effectiveExtraState.isProcessing
        RegistrationEntrance.MUNICIPALITY ->
            municipalityState.isLoadingCatalog ||
                municipalityState.isLoadingPack ||
                nationalState.isLoadingManifest ||
                nationalState.isLoadingPrefectureShard ||
                effectiveExtraState.isProcessing
    }

    val backLabel = municipalityGate?.backLabel ?: when {
        activeStep == RegistrationStepId.REGISTER -> "とじる"
        boardState.activeStepIndex == 0 -> "ホームへ"
        else -> "前のステップ"
    }

    val nextLabel = municipalityGate?.nextLabel ?: when (activeStep) {
        RegistrationStepId.CAPTURE_SOURCE -> "読み取りへ"
        RegistrationStepId.CAPTURE_READ -> "確かめるへ"
        RegistrationStepId.TEXT_WRITE -> {
            val c = textInputState.parseResult?.totalCandidateCount ?: 0
            if (c > 0) "確かめる（${c}件）" else "確かめるへ"
        }
        RegistrationStepId.REVIEW -> {
            if (reviewGate.unreviewedCount > 0) {
                "要確認残り${reviewGate.unreviewedCount}件"
            } else {
                "登録する"
            }
        }
        RegistrationStepId.REGISTER -> "ホームへ戻る"
        else -> "次へ"
    }

    val nextEnabled = municipalityGate?.nextEnabled ?: when (activeStep) {
        RegistrationStepId.CAPTURE_SOURCE -> !isEntranceBusy
        RegistrationStepId.CAPTURE_READ ->
            !isEntranceBusy && (captureState.imagePaths.isNotEmpty() || captureState.ocrText.isNotBlank())
        RegistrationStepId.TEXT_WRITE ->
            !isEntranceBusy && textInputState.rawText.isNotBlank()
        RegistrationStepId.REVIEW -> !isEntranceBusy && reviewGate.canRegister
        RegistrationStepId.REGISTER -> !effectiveExtraState.isProcessing
        else -> false
    }

    val backEnabled = municipalityGate?.backEnabled ?: when (boardState.entrance) {
        RegistrationEntrance.CAPTURE ->
            !captureState.isCopyingImages && !captureState.isExtractingCandidates && !effectiveExtraState.isProcessing
        RegistrationEntrance.TEXT_INPUT ->
            !textInputState.isSaving && !effectiveExtraState.isProcessing
        RegistrationEntrance.MUNICIPALITY -> !effectiveExtraState.isProcessing
    }

    fun handleBackAction() {
        if (!backEnabled) return
        when (activeStep) {
            RegistrationStepId.REGISTER -> viewModel.closeRegistrationBoard(onCloseToHome)
            else -> viewModel.stepBackBoardOrClose(onCloseToHome)
        }
    }

    fun handleNextAction() {
        if (!nextEnabled) return
        when (activeStep) {
            RegistrationStepId.CAPTURE_SOURCE -> viewModel.advanceCaptureSourceToRead(runAutoOcrIfNeeded = true)
            RegistrationStepId.CAPTURE_READ -> viewModel.advanceCaptureReadToReview(manualOnly = false)
            RegistrationStepId.TEXT_WRITE -> viewModel.advanceTextWriteToReview()
            RegistrationStepId.MUNICIPALITY_SELECT -> viewModel.advanceMunicipalitySelectToArea()
            RegistrationStepId.MUNICIPALITY_AREA -> viewModel.advanceMunicipalityAreaToReview()
            RegistrationStepId.REVIEW -> {
                if (boardState.entrance == RegistrationEntrance.MUNICIPALITY) {
                    viewModel.confirmMunicipalityFromBoard()
                } else {
                    val doc = currentDoc
                    if (doc != null && reviewGate.canRegister) {
                        viewModel.confirmDraftFromBoard(
                            docId = doc.id,
                            docTitle = doc.title,
                            ruleCount = docRules.size,
                            factCount = docFacts.size,
                            contactCount = docContacts.size,
                            exceptionCount = liveOverrides.size,
                        )
                    }
                }
            }
            RegistrationStepId.REGISTER -> {
                viewModel.closeRegistrationBoard(onCloseToHome)
            }
        }
    }

    RegistrationBoardScaffold(
        headerTitle = boardState.entrance.titleJa,
        cells = cells,
        backButtonLabel = backLabel,
        nextButtonLabel = nextLabel,
        nextEnabled = nextEnabled,
        backEnabled = backEnabled,
        isProcessing = effectiveExtraState.isProcessing,
        boardErrorMessage = effectiveExtraState.errorMessage,
        onCloseBoard = { viewModel.closeRegistrationBoard(onCloseToHome) },
        onStepTap = { tappedId -> viewModel.jumpBoardToCompletedStep(tappedId) },
        onBackClick = ::handleBackAction,
        onNextClick = ::handleNextAction,
    ) { stepId ->
        when (stepId) {
            RegistrationStepId.CAPTURE_SOURCE -> {
                CaptureSourceStepContent(
                    state = captureState,
                    onUpdateCategory = viewModel::updateCaptureCategory,
                    onAddImagesFromUris = viewModel::addImagesFromUris,
                    onRemoveImage = viewModel::removeCapturedImage,
                    onReportError = viewModel::reportCaptureError,
                    onResetDraft = { viewModel.resetCaptureDraft(deleteFiles = true) },
                    modifier = Modifier.weight(1f),
                )
            }

            RegistrationStepId.CAPTURE_READ -> {
                CaptureReadStepContent(
                    state = captureState,
                    onRunOcr = viewModel::runOnDeviceOcr,
                    onUpdateOcrText = viewModel::updateCaptureOcrText,
                    onUpdateTitle = viewModel::updateCaptureTitle,
                    onProceedManualOnly = { viewModel.advanceCaptureReadToReview(manualOnly = true) },
                    modifier = Modifier.weight(1f),
                )
            }

            RegistrationStepId.TEXT_WRITE -> {
                TextWriteStepContent(
                    state = textInputState,
                    onUpdateRawText = viewModel::updateFreeTextInput,
                    onUpdateTitle = viewModel::updateFreeTextTitle,
                    onInsertExample = viewModel::insertFreeTextExample,
                    onClear = viewModel::clearFreeTextInput,
                    modifier = Modifier.weight(1f),
                )
            }

            RegistrationStepId.MUNICIPALITY_SELECT -> {
                MunicipalitySelectStepContent(
                    municipalityState = municipalityState,
                    nationalState = nationalState,
                    catalog = catalog,
                    cachedPackIds = cachedPackIds,
                    cachedPrefectureCodes = cachedPrefectureCodes,
                    subscriptionsById = subscriptionsById,
                    transportLabel = viewModel.municipalityTransportLabel,
                    onRefreshCatalog = viewModel::refreshAllMunicipalityCatalogs,
                    onRetryLoadPack = { viewModel.retryLoadSelectedPack(advanceToAreaOnSuccess = true) },
                    onCatalogSearchChange = viewModel::updateMunicipalityCatalogSearch,
                    onPrefectureSearchChange = viewModel::updateNationalPrefectureSearch,
                    onSelectPrefecture = { pref -> viewModel.selectPrefectureAndLoadShard(pref) },
                    onClearPrefecture = viewModel::clearSelectedPrefecture,
                    onReloadPrefecture = { pref ->
                        viewModel.selectPrefectureAndLoadShard(pref, forceNetworkRefresh = true)
                    },
                    onNationalSearchChange = viewModel::updateNationalMunicipalitySearch,
                    onNationalStatusFilterChange = viewModel::updateNationalStatusFilter,
                    onSelectSourceMunicipality = viewModel::selectSourceMunicipality,
                    onClearSourceMunicipality = viewModel::clearSelectedSourceMunicipality,
                    onOpenSchedulePack = { packId ->
                        viewModel.openMappedSchedulePack(
                            packId = packId,
                            advanceToAreaOnSuccess = true,
                        )
                    },
                    onSelectCatalogPack = { item ->
                        viewModel.selectMunicipalityAndLoadPack(
                            item = item,
                            advanceToAreaOnSuccess = true,
                        )
                    },
                    onSwitchToCapture = {
                        viewModel.closeRegistrationBoard { onSwitchEntrance(RegistrationEntrance.CAPTURE) }
                    },
                    onSwitchToTextInput = {
                        viewModel.closeRegistrationBoard { onSwitchEntrance(RegistrationEntrance.TEXT_INPUT) }
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            RegistrationStepId.MUNICIPALITY_AREA -> {
                val cat = municipalityState.selectedCatalog
                if (cat != null) {
                    MunicipalityAreaStepContent(
                        catalogItem = cat,
                        payload = municipalityState.loadedPayload,
                        loadedFromCache = municipalityState.loadedFromCache,
                        isLoadingPack = municipalityState.isLoadingPack,
                        searchQuery = municipalityState.areaSearchQuery,
                        selectedAreaId = municipalityState.selectedAreaId,
                        statusMessage = municipalityState.statusMessage,
                        errorMessage = municipalityState.errorMessage,
                        onReloadPack = {
                            viewModel.selectMunicipalityAndLoadPack(cat, forceNetworkRefresh = true)
                        },
                        onSearchChange = viewModel::updateMunicipalityAreaSearch,
                        onSelectArea = viewModel::selectMunicipalityArea,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    StepFallbackRecoverContent(
                        message = "自治体が選択されていません。前のステップから自治体を選び直してください。",
                        buttonLabel = "自治体を選ぶへ戻る",
                        onRecover = {
                            viewModel.jumpBoardToCompletedStep(RegistrationStepId.MUNICIPALITY_SELECT)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            RegistrationStepId.REVIEW -> {
                if (boardState.entrance == RegistrationEntrance.MUNICIPALITY) {
                    val payload = municipalityState.loadedPayload
                    val selectedArea = payload?.areas?.firstOrNull { it.areaId == municipalityState.selectedAreaId }
                    MunicipalityReviewStepContent(
                        payload = payload,
                        area = selectedArea,
                        previewPlan = effectiveExtraState.previewPlan,
                        conflictChoices = boardState.municipalityConflictChoices,
                        onChoiceChange = viewModel::setMunicipalityConflictChoice,
                        modifier = Modifier.weight(1f),
                    )
                } else if (activeDocId != null) {
                    ReviewDocumentContent(
                        documentId = activeDocId,
                        viewModel = viewModel,
                        enforceReviewGate = true,
                        showFeedbackTriggerInBody = true,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    StepFallbackRecoverContent(
                        message = "確認する下書きがまだ準備できていません。前のステップからやり直してください。",
                        buttonLabel = "前のステップへ戻る",
                        onRecover = { viewModel.stepBackBoardOrClose(onCloseToHome) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            RegistrationStepId.REGISTER -> {
                CompleteBoardStepContent(
                    completionSummary = effectiveExtraState.completionSummary,
                    alreadyAnsweredLater = effectiveExtraState.notificationPromptAnsweredLater,
                    onNotificationHandled = { viewModel.markNotificationPromptHandled() },
                    onNotificationLater = { viewModel.markBoardNotificationLater() },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StepFallbackRecoverContent(
    message: String,
    buttonLabel: String,
    onRecover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SharpTonalButton(
            text = buttonLabel,
            onClick = onRecover,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("board_step_fallback_recover_button"),
        )
    }
}
