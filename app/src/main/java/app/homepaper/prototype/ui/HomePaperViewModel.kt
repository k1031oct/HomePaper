package app.homepaper.prototype.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.homepaper.prototype.data.backup.DriveAuthManager
import app.homepaper.prototype.data.backup.DriveAuthOutcome
import app.homepaper.prototype.data.backup.DriveBackupManager
import app.homepaper.prototype.data.backup.DriveBackupPreferences
import app.homepaper.prototype.data.backup.DriveBackupRunResult
import app.homepaper.prototype.data.backup.DriveBackupScheduler
import app.homepaper.prototype.data.backup.DriveBackupSettingsSnapshot
import app.homepaper.prototype.data.backup.DriveDeleteRemoteResult
import app.homepaper.prototype.data.backup.DriveListGenerationsResult
import app.homepaper.prototype.data.backup.DriveRestoreResult
import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.data.local.FeedbackMemoEntity
import app.homepaper.prototype.data.local.HomePaperDatabase
import app.homepaper.prototype.data.local.MunicipalitySubscriptionEntity
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.data.media.InternalImageStorage
import app.homepaper.prototype.data.ocr.JapaneseOcrService
import app.homepaper.prototype.data.repository.HomePaperRepository
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.CaptureCategory
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.RuleOccurrence
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.backup.BackupAppSettings
import app.homepaper.prototype.domain.backup.RemoteBackupGeneration
import app.homepaper.prototype.data.entitlement.ProEntitlementStore
import app.homepaper.prototype.data.guide.OnboardingGuidePreferences
import app.homepaper.prototype.data.guide.OnboardingGuideSnapshot
import app.homepaper.prototype.domain.entitlement.ProEntitlementState
import app.homepaper.prototype.domain.municipality.MunicipalityArea
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackPayload
import app.homepaper.prototype.domain.municipality.PrefectureShardSummary
import app.homepaper.prototype.domain.municipality.RuleSourceType
import app.homepaper.prototype.domain.municipality.RuleUpdateCandidate
import app.homepaper.prototype.domain.municipality.SourceCatalogManifest
import app.homepaper.prototype.domain.municipality.SourceCatalogMunicipality
import app.homepaper.prototype.domain.municipality.SourceCatalogShardPayload
import app.homepaper.prototype.domain.municipality.SourceInventoryStatus
import app.homepaper.prototype.domain.parser.CandidateExceptionOverride
import app.homepaper.prototype.domain.parser.DemoOcrSample
import app.homepaper.prototype.domain.parser.DraftExceptionOverrideCodec
import app.homepaper.prototype.domain.parser.FreeTextParseResult
import app.homepaper.prototype.domain.parser.FreeTextRuleParser
import app.homepaper.prototype.domain.parser.OcrPageLayout
import app.homepaper.prototype.domain.parser.OnDeviceDocumentParser
import app.homepaper.prototype.data.theme.AppearancePreferences
import app.homepaper.prototype.domain.registration.MunicipalityConflictChoice
import app.homepaper.prototype.domain.registration.RegistrationBoardState
import app.homepaper.prototype.domain.registration.RegistrationEntrance
import app.homepaper.prototype.domain.registration.RegistrationStepId
import app.homepaper.prototype.domain.theme.AppColorTheme
import app.homepaper.prototype.domain.theme.AppThemeMode
import app.homepaper.prototype.domain.theme.AppearanceSettings
import app.homepaper.prototype.ui.registration.BoardExtraUiState
import app.homepaper.prototype.ui.registration.MunicipalityRegistrationController
import app.homepaper.prototype.ui.registration.RegistrationBoardCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiSummary(
    val today: AppDate = AppDate.today(),
    val todayGarbage: List<RuleOccurrence> = emptyList(),
    val tomorrowGarbage: List<RuleOccurrence> = emptyList(),
    val nextGarbage: RuleOccurrence? = null,
    val upcomingDeadlines: List<RuleOccurrence> = emptyList(),
    val unconfirmedCount: Int = 0,
    val latestUnconfirmedDocId: Long? = null,
    val hasAnyConfirmedData: Boolean = false,
    val hasDummyData: Boolean = false,
)

data class CaptureUiState(
    val title: String = "",
    val captureCategory: CaptureCategory = CaptureCategory.GARBAGE,
    val imagePaths: List<String> = emptyList(),
    val ocrText: String = "",
    val ocrLayouts: List<OcrPageLayout> = emptyList(),
    val isCopyingImages: Boolean = false,
    val isRunningOcr: Boolean = false,
    val ocrProgressLabel: String = "",
    val isExtractingCandidates: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

data class TextInputUiState(
    val title: String = "",
    val rawText: String = "",
    val parseResult: FreeTextParseResult? = null,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
)

data class MunicipalityUiState(
    val isLoadingCatalog: Boolean = false,
    val isLoadingPack: Boolean = false,
    val isApplyingRules: Boolean = false,
    val selectedCatalog: MunicipalityCatalogItem? = null,
    val loadedPayload: MunicipalityPackPayload? = null,
    val loadedPackHash: String = "",
    val loadedFromCache: Boolean = false,
    val catalogSearchQuery: String = "",
    val areaSearchQuery: String = "",
    val selectedAreaId: String? = null,
    val pendingCandidates: List<RuleUpdateCandidate> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

data class NationalCatalogUiState(
    val isLoadingManifest: Boolean = false,
    val manifest: SourceCatalogManifest? = null,
    val manifestFromCache: Boolean = false,
    val prefectureSearchQuery: String = "",
    val selectedPrefecture: PrefectureShardSummary? = null,
    val isLoadingPrefectureShard: Boolean = false,
    val loadedShard: SourceCatalogShardPayload? = null,
    val shardFromCache: Boolean = false,
    val municipalitySearchQuery: String = "",
    val statusFilter: SourceInventoryStatus? = null,
    val selectedMunicipality: SourceCatalogMunicipality? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

enum class PendingDriveAction {
    ENABLE_AND_BACKUP,
    MANUAL_BACKUP,
    LOAD_GENERATIONS_FOR_RESTORE,
    RESTORE_GENERATION,
    REAUTH_ONLY,
    DELETE_REMOTE_BACKUPS,
}

data class DriveBackupUiState(
    val isBusy: Boolean = false,
    val progressLabel: String = "",
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val consoleSetupHint: String? = null,
    val pendingConsentIntent: IntentSender? = null,
    val pendingAction: PendingDriveAction? = null,
    val availableGenerations: List<RemoteBackupGeneration> = emptyList(),
    val showGenerationPickerDialog: Boolean = false,
    val generationPendingRestoreConfirm: RemoteBackupGeneration? = null,
    val showDeleteRemoteConfirmDialog: Boolean = false,
)

class HomePaperViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dao = HomePaperDatabase.getInstance(appContext).dao()
    private val repository = HomePaperRepository(appContext, dao)
    private val ocrService = JapaneseOcrService()
    private val backupPreferences = DriveBackupPreferences(appContext)
    private val proEntitlementStore = ProEntitlementStore(appContext)
    private val guidePreferences = OnboardingGuidePreferences(appContext)
    private val appearancePreferences = AppearancePreferences(appContext)
    private val boardCoordinator = RegistrationBoardCoordinator(viewModelScope, repository)
    private val driveBackupManager = DriveBackupManager(
        context = appContext,
        database = HomePaperDatabase.getInstance(appContext),
        preferences = backupPreferences,
    )
    private var pendingRestoreGeneration: RemoteBackupGeneration? = null

    val allDocuments: StateFlow<List<DocumentEntity>> = repository.allDocuments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val confirmedFacts: StateFlow<List<FactEntity>> = repository.confirmedFacts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val confirmedContacts: StateFlow<List<ContactEntity>> = repository.confirmedContacts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val confirmedRules: StateFlow<List<ScheduleRuleEntity>> = repository.confirmedRules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allExceptions: StateFlow<List<ScheduleExceptionEntity>> = repository.allExceptions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val feedbackMemos: StateFlow<List<FeedbackMemoEntity>> = repository.feedbackMemos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val hasDummyData: StateFlow<Boolean> = repository.hasDummyData
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val municipalityCatalog: StateFlow<List<MunicipalityCatalogItem>> = repository.municipalityCatalog
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val cachedPackIds: StateFlow<Set<String>> = repository.cachedPackIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val cachedSourceCatalogPrefectures: StateFlow<Set<String>> = repository.cachedSourceCatalogPrefectures
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val municipalitySubscriptions: StateFlow<List<MunicipalitySubscriptionEntity>> =
        repository.municipalitySubscriptions
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val municipalityTransportLabel: String
        get() = repository.transportLabel

    private val municipalityController = MunicipalityRegistrationController(
        scope = viewModelScope,
        gateway = repository,
        boardCoordinator = boardCoordinator,
        catalogProvider = { municipalityCatalog.value },
        subscriptionsProvider = { municipalitySubscriptions.value },
    )

    val municipalityState: StateFlow<MunicipalityUiState> = municipalityController.municipalityState
    val nationalCatalogState: StateFlow<NationalCatalogUiState> = municipalityController.nationalCatalogState

    val backupSettings: StateFlow<DriveBackupSettingsSnapshot> = backupPreferences.snapshotFlow
    val entitlementState: StateFlow<ProEntitlementState> = proEntitlementStore.state
    val guideState: StateFlow<OnboardingGuideSnapshot> = guidePreferences.snapshotFlow
    val appearanceSettings: StateFlow<AppearanceSettings> = appearancePreferences.state
    val boardState: StateFlow<RegistrationBoardState> = boardCoordinator.boardState
    val boardExtraState: StateFlow<BoardExtraUiState> = boardCoordinator.extraState

    private val _driveBackupState = MutableStateFlow(DriveBackupUiState())
    val driveBackupState: StateFlow<DriveBackupUiState> = _driveBackupState.asStateFlow()

    private val _textInputState = MutableStateFlow(TextInputUiState())
    val textInputState: StateFlow<TextInputUiState> = _textInputState.asStateFlow()

    private var textInputKnownRules: List<ScheduleRuleEntity> = emptyList()
    private var textInputKnownExceptions: List<ScheduleExceptionEntity> = emptyList()

    private val _todayTrigger = MutableStateFlow(AppDate.today())

    val homeSummary: StateFlow<HomeUiSummary> = combine(
        _todayTrigger,
        repository.confirmedRules,
        repository.allExceptions,
        repository.unconfirmedDocuments,
        repository.hasDummyData,
    ) { today, rules, exceptions, unconfirmedDocs, hasDummy ->
        val exceptionsByRule = exceptions.groupBy { it.ruleId }
        val garbageRules = rules.filter { it.category == RuleCategory.GARBAGE.name }
        val otherRules = rules.filter { it.category != RuleCategory.GARBAGE.name }

        val todayGarbage = ScheduleDateCalculator.occurrencesOnDate(
            rules = garbageRules,
            exceptionsByRuleId = exceptionsByRule,
            date = today,
            referenceDate = today,
        )
        val tomorrowGarbage = ScheduleDateCalculator.occurrencesOnDate(
            rules = garbageRules,
            exceptionsByRuleId = exceptionsByRule,
            date = today.plusDays(1),
            referenceDate = today,
        )
        val nextGarbage = ScheduleDateCalculator.upcomingNextForEachRule(
            rules = garbageRules,
            exceptionsByRuleId = exceptionsByRule,
            fromDate = today.plusDays(1),
        ).firstOrNull()

        val upcomingDeadlines = ScheduleDateCalculator.upcomingNextForEachRule(
            rules = otherRules,
            exceptionsByRuleId = exceptionsByRule,
            fromDate = today,
        )

        HomeUiSummary(
            today = today,
            todayGarbage = todayGarbage,
            tomorrowGarbage = tomorrowGarbage,
            nextGarbage = nextGarbage,
            upcomingDeadlines = upcomingDeadlines,
            unconfirmedCount = unconfirmedDocs.size,
            latestUnconfirmedDocId = unconfirmedDocs.firstOrNull()?.id,
            hasAnyConfirmedData = rules.isNotEmpty(),
            hasDummyData = hasDummy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiSummary())

    private val _captureState = MutableStateFlow(CaptureUiState())
    val captureState: StateFlow<CaptureUiState> = _captureState.asStateFlow()

    fun refreshTodayAndWidget() {
        _todayTrigger.value = AppDate.today()
        viewModelScope.launch {
            repository.syncRemindersAndWidget()
        }
    }

    // --- Onboarding Tutorial, First-Visit Guides & Prototype Entitlement Preview ---

    fun completeTutorial() {
        guidePreferences.markTutorialCompleted()
    }

    fun dismissScreenGuide(screenKey: String) {
        guidePreferences.dismissScreenGuide(screenKey)
    }

    fun markNotificationPromptHandled() {
        guidePreferences.markNotificationPromptHandled()
    }

    fun resetScreenGuides() {
        guidePreferences.resetScreenGuides()
    }

    fun setPrototypeFreePreview(previewFree: Boolean) {
        proEntitlementStore.setPrototypeFreePreview(previewFree)
    }

    // --- Theme & Appearance Mode (2 independent axes) ---

    fun setColorTheme(theme: AppColorTheme) {
        appearancePreferences.setColorTheme(theme)
    }

    fun setThemeMode(mode: AppThemeMode) {
        appearancePreferences.setThemeMode(mode)
    }

    // --- Fixed Registration Board Lifecycle ("登録の台紙") ---

    fun startRegistrationBoard(entrance: RegistrationEntrance) {
        when (entrance) {
            RegistrationEntrance.CAPTURE -> {
                municipalityController.cancelAllLoads()
                _captureState.value = CaptureUiState()
                boardCoordinator.openEntrance(entrance)
            }
            RegistrationEntrance.TEXT_INPUT -> {
                municipalityController.cancelAllLoads()
                _textInputState.value = TextInputUiState()
                refreshTextInputKnownContext()
                boardCoordinator.openEntrance(entrance)
            }
            RegistrationEntrance.MUNICIPALITY -> {
                municipalityController.openMunicipalityBoard()
            }
        }
    }

    private fun refreshTextInputKnownContext() {
        textInputKnownRules = confirmedRules.value
        textInputKnownExceptions = allExceptions.value
        viewModelScope.launch {
            val rules = withContext(Dispatchers.IO) { repository.getConfirmedRulesOnce() }
            val exceptions = withContext(Dispatchers.IO) { repository.getAllExceptionsOnce() }
            textInputKnownRules = rules
            textInputKnownExceptions = exceptions
            _textInputState.update { current ->
                if (current.rawText.isBlank()) {
                    current
                } else {
                    current.copy(
                        parseResult = FreeTextRuleParser.parse(
                            rawText = current.rawText,
                            userTitle = current.title,
                            existingRules = rules,
                            existingExceptions = exceptions,
                        )
                    )
                }
            }
        }
    }

    fun jumpBoardToCompletedStep(stepId: RegistrationStepId) {
        if (boardCoordinator.boardState.value.entrance == RegistrationEntrance.MUNICIPALITY) {
            municipalityController.jumpToCompletedStep(stepId)
        } else {
            boardCoordinator.jumpToCompletedStep(stepId)
        }
    }

    fun stepBackBoardOrClose(onClose: () -> Unit) {
        val handled = if (boardCoordinator.boardState.value.entrance == RegistrationEntrance.MUNICIPALITY) {
            municipalityController.handleBackAction()
        } else {
            boardCoordinator.stepBackOrNull()
        }
        if (!handled) {
            municipalityController.cancelAllLoads()
            boardCoordinator.clearActiveUnconfirmedDraftIfNeeded()
            onClose()
        }
    }

    fun closeRegistrationBoard(onClose: () -> Unit) {
        municipalityController.cancelAllLoads()
        boardCoordinator.clearActiveUnconfirmedDraftIfNeeded()
        onClose()
    }

    fun advanceCaptureSourceToRead(runAutoOcrIfNeeded: Boolean = true) {
        val state = _captureState.value
        val summary = if (state.imagePaths.isNotEmpty()) {
            "${RegistrationStepId.CAPTURE_SOURCE.labelJa}：${state.captureCategory.labelJa}・${state.imagePaths.size}枚"
        } else {
            "${RegistrationStepId.CAPTURE_SOURCE.labelJa}：${state.captureCategory.labelJa}（手入力）"
        }
        boardCoordinator.updateSummaryAndAdvance(RegistrationStepId.CAPTURE_SOURCE, summary)
        if (runAutoOcrIfNeeded && state.imagePaths.isNotEmpty() && state.ocrText.isBlank()) {
            runOnDeviceOcr()
        }
    }

    fun advanceCaptureReadToReview(manualOnly: Boolean = false) {
        val state = _captureState.value
        val summaryTitle = state.title.trim().ifBlank { state.captureCategory.labelJa }
        val summary = if (manualOnly) {
            "${RegistrationStepId.CAPTURE_READ.labelJa}：$summaryTitle（手入力）"
        } else {
            "${RegistrationStepId.CAPTURE_READ.labelJa}：$summaryTitle（読取済）"
        }
        if (manualOnly) {
            saveManualDraft { docId ->
                boardCoordinator.attachDraftAndAdvanceToReview(
                    sourceStep = RegistrationStepId.CAPTURE_READ,
                    sourceSummary = summary,
                    docId = docId,
                )
            }
        } else {
            extractLocalCandidatesAndCreateDraft { docId ->
                boardCoordinator.attachDraftAndAdvanceToReview(
                    sourceStep = RegistrationStepId.CAPTURE_READ,
                    sourceSummary = summary,
                    docId = docId,
                )
            }
        }
    }

    fun advanceTextWriteToReview() {
        val state = _textInputState.value
        val firstLine = state.rawText.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val label = state.title.trim().ifBlank { firstLine.take(16) }.ifBlank { "テキストメモ" }
        val count = state.parseResult?.totalCandidateCount ?: 0
        val summary = if (count > 0) {
            "${RegistrationStepId.TEXT_WRITE.labelJa}：$label（${count}件）"
        } else {
            "${RegistrationStepId.TEXT_WRITE.labelJa}：$label"
        }
        createDraftFromFreeText { docId ->
            boardCoordinator.attachDraftAndAdvanceToReview(
                sourceStep = RegistrationStepId.TEXT_WRITE,
                sourceSummary = summary,
                docId = docId,
            )
        }
    }

    fun advanceMunicipalitySelectToArea() {
        municipalityController.advanceSelectToAreaIfReady()
    }

    fun advanceMunicipalityAreaToReview() {
        municipalityController.advanceAreaToReview()
    }

    fun setMunicipalityConflictChoice(ruleId: Long, choice: MunicipalityConflictChoice) {
        boardCoordinator.setConflictChoice(ruleId, choice)
    }

    fun confirmDraftFromBoard(
        docId: Long,
        docTitle: String,
        ruleCount: Int,
        factCount: Int,
        contactCount: Int,
        exceptionCount: Int = 0,
    ) {
        boardCoordinator.confirmDraftAndComplete(docId, docTitle, ruleCount, factCount, contactCount, exceptionCount)
    }

    fun confirmMunicipalityFromBoard() {
        municipalityController.confirmMunicipalityFromBoard()
    }

    fun markBoardNotificationLater() {
        markNotificationPromptHandled()
        boardCoordinator.markNotificationLaterClicked()
    }

    // --- Explicit Free-Text Quick Registration (On-Device Algorithm, No External AI) ---

    fun updateFreeTextTitle(title: String) {
        boardCoordinator.onUpstreamModified(RegistrationStepId.TEXT_WRITE)
        _textInputState.update { current ->
            val updatedParse = if (current.rawText.isBlank()) {
                null
            } else {
                FreeTextRuleParser.parse(
                    rawText = current.rawText,
                    userTitle = title,
                    existingRules = textInputKnownRules,
                    existingExceptions = textInputKnownExceptions,
                )
            }
            current.copy(title = title, parseResult = updatedParse, errorMessage = null)
        }
    }

    fun updateFreeTextInput(rawText: String) {
        boardCoordinator.onUpstreamModified(RegistrationStepId.TEXT_WRITE)
        _textInputState.update { current ->
            val parsed = if (rawText.isBlank()) {
                null
            } else {
                FreeTextRuleParser.parse(
                    rawText = rawText,
                    userTitle = current.title,
                    existingRules = textInputKnownRules,
                    existingExceptions = textInputKnownExceptions,
                )
            }
            current.copy(rawText = rawText, parseResult = parsed, errorMessage = null)
        }
    }

    fun insertFreeTextExample(sampleText: String) {
        val currentText = _textInputState.value.rawText
        val nextText = if (currentText.isBlank()) {
            sampleText
        } else if (sampleText.contains("\n")) {
            sampleText
        } else if (currentText.lines().any { it.trim() == sampleText.trim() }) {
            currentText
        } else {
            "${currentText.trimEnd()}\n$sampleText"
        }
        updateFreeTextInput(nextText)
    }

    fun clearFreeTextInput() {
        boardCoordinator.onUpstreamModified(RegistrationStepId.TEXT_WRITE)
        _textInputState.value = TextInputUiState()
    }

    fun createDraftFromFreeText(onDraftCreated: (Long) -> Unit) {
        val state = _textInputState.value
        val trimmed = state.rawText.trim()
        if (trimmed.isEmpty()) {
            _textInputState.update { it.copy(errorMessage = "登録したい内容を入力してください。") }
            return
        }
        viewModelScope.launch {
            _textInputState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val latestRules = withContext(Dispatchers.IO) { repository.getConfirmedRulesOnce() }
                val latestExceptions = withContext(Dispatchers.IO) { repository.getAllExceptionsOnce() }
                textInputKnownRules = latestRules
                textInputKnownExceptions = latestExceptions

                val parsed = withContext(Dispatchers.Default) {
                    FreeTextRuleParser.parse(
                        rawText = trimmed,
                        userTitle = state.title,
                        existingRules = latestRules,
                        existingExceptions = latestExceptions,
                    )
                }
                val syntheticLayouts = listOf(OnDeviceDocumentParser.buildSyntheticLayoutFromPlainText(trimmed))
                val docId = repository.saveDraftDocument(
                    title = state.title.trim().ifBlank { parsed.draft.suggestedTitle },
                    docType = parsed.draft.suggestedDocType,
                    imagePaths = emptyList(),
                    ocrFullText = trimmed,
                    ocrLayouts = syntheticLayouts,
                    draft = parsed.draft,
                    sourceNote = parsed.draft.summaryNote,
                    isDemo = false,
                    ruleSourceOverride = RuleSourceType.MANUAL,
                )
                _textInputState.update { it.copy(isSaving = false, errorMessage = null) }
                onDraftCreated(docId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _textInputState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = "登録内容の作成に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
                    )
                }
            }
        }
    }

    // --- Capture, On-Device OCR & Local Candidate Extraction Workflow ---

    fun updateCaptureTitle(title: String) {
        boardCoordinator.onUpstreamModified(RegistrationStepId.CAPTURE_READ)
        _captureState.update { it.copy(title = title) }
    }

    fun updateCaptureCategory(category: CaptureCategory) {
        boardCoordinator.onUpstreamModified(RegistrationStepId.CAPTURE_SOURCE)
        _captureState.update { it.copy(captureCategory = category) }
    }

    fun updateCaptureOcrText(text: String) {
        boardCoordinator.onUpstreamModified(RegistrationStepId.CAPTURE_READ)
        _captureState.update { it.copy(ocrText = text) }
    }

    fun clearCaptureError() {
        _captureState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun reportCaptureError(message: String) {
        _captureState.update { it.copy(errorMessage = message) }
    }

    fun addImagesFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _captureState.update {
                it.copy(isCopyingImages = true, errorMessage = null, statusMessage = "原本画像を端末内へ保存しています...")
            }
            try {
                val copied = InternalImageStorage.copyUrisToInternalStorage(appContext, uris)
                if (copied.isEmpty()) {
                    _captureState.update {
                        it.copy(
                            isCopyingImages = false,
                            statusMessage = null,
                            errorMessage = "画像の読み込みに失敗しました。別の写真でお試しください。",
                        )
                    }
                } else {
                    boardCoordinator.onUpstreamModified(RegistrationStepId.CAPTURE_SOURCE)
                    _captureState.update {
                        it.copy(
                            imagePaths = it.imagePaths + copied,
                            isCopyingImages = false,
                            ocrLayouts = emptyList(),
                            statusMessage = "${copied.size}枚の原本をアプリ内領域へ保存しました（端末外へは送信されません）。",
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _captureState.update {
                    it.copy(
                        isCopyingImages = false,
                        statusMessage = null,
                        errorMessage = "原本コピーに失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
                    )
                }
            }
        }
    }

    fun updateMunicipalityCatalogSearch(query: String) {
        municipalityController.updateCatalogSearch(query)
    }

    fun removeCapturedImage(path: String) {
        boardCoordinator.onUpstreamModified(RegistrationStepId.CAPTURE_SOURCE)
        InternalImageStorage.deleteFiles(listOf(path))
        _captureState.update {
            it.copy(
                imagePaths = it.imagePaths - path,
                ocrLayouts = emptyList(),
            )
        }
    }

    fun resetCaptureDraft(deleteFiles: Boolean = true) {
        boardCoordinator.onUpstreamModified(RegistrationStepId.CAPTURE_SOURCE)
        if (deleteFiles) {
            InternalImageStorage.deleteFiles(_captureState.value.imagePaths)
        }
        _captureState.value = CaptureUiState()
    }

    fun runOnDeviceOcr() {
        val paths = _captureState.value.imagePaths
        if (paths.isEmpty()) {
            _captureState.update { it.copy(errorMessage = "先に書類の写真を1枚以上取り込んでください。") }
            return
        }
        viewModelScope.launch {
            _captureState.update {
                it.copy(
                    isRunningOcr = true,
                    errorMessage = null,
                    ocrProgressLabel = "端末内OCRを準備中...",
                    statusMessage = null,
                )
            }
            try {
                val result = ocrService.recognizePages(
                    context = appContext,
                    imagePaths = paths,
                ) { current, total ->
                    _captureState.update {
                        it.copy(ocrProgressLabel = "端末内OCR 実行中 ($current / $total ページ)...")
                    }
                }
                val totalLines = result.layouts.sumOf { it.allLines.size }
                _captureState.update {
                    it.copy(
                        isRunningOcr = false,
                        ocrProgressLabel = "",
                        ocrText = result.combinedFullText,
                        ocrLayouts = result.layouts,
                        statusMessage = if (result.combinedFullText.isBlank()) {
                            "OCR完了（文字を検出できませんでした。明るい場所で再撮影するか手入力へ進んでください）"
                        } else {
                            "端末内OCR完了（${result.pages.size}ページ / ${totalLines}行の位置情報を取得）"
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _captureState.update {
                    it.copy(
                        isRunningOcr = false,
                        ocrProgressLabel = "",
                        errorMessage = "端末内OCRに失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
                    )
                }
            }
        }
    }

    /**
     * Runs 100% on-device spatial parsing on ML Kit OCR layouts (or plain text fallback)
     * and creates an unconfirmed draft for the Review screen.
     */
    fun extractLocalCandidatesAndCreateDraft(onDraftCreated: (Long) -> Unit) {
        val state = _captureState.value
        if (state.imagePaths.isEmpty() && state.ocrText.isBlank()) {
            _captureState.update { it.copy(errorMessage = "画像を取り込むか、OCRテキストを入力してください。") }
            return
        }
        viewModelScope.launch {
            _captureState.update {
                it.copy(
                    isExtractingCandidates = true,
                    errorMessage = null,
                    statusMessage = "端末内アルゴリズムで自動読み取り候補を作成しています...",
                )
            }
            try {
                val effectiveLayouts = if (state.ocrLayouts.any { it.allLines.isNotEmpty() }) {
                    state.ocrLayouts
                } else if (state.ocrText.isNotBlank()) {
                    listOf(OnDeviceDocumentParser.buildSyntheticLayoutFromPlainText(state.ocrText))
                } else {
                    emptyList()
                }

                val draft = withContext(Dispatchers.Default) {
                    OnDeviceDocumentParser.parse(
                        category = state.captureCategory,
                        pages = effectiveLayouts,
                        fallbackPlainText = state.ocrText,
                        userTitle = state.title,
                    )
                }
                val docId = repository.saveDraftDocument(
                    title = state.title.ifBlank { draft.suggestedTitle },
                    docType = draft.suggestedDocType,
                    imagePaths = state.imagePaths,
                    ocrFullText = state.ocrText,
                    ocrLayouts = effectiveLayouts,
                    draft = draft,
                    sourceNote = draft.summaryNote,
                    isDemo = false,
                )
                _captureState.update { it.copy(isExtractingCandidates = false, statusMessage = null) }
                onDraftCreated(docId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _captureState.update {
                    it.copy(
                        isExtractingCandidates = false,
                        statusMessage = null,
                        errorMessage = "自動読み取り候補の作成に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
                    )
                }
            }
        }
    }

    /**
     * Saves OCR text & original photos without auto-extraction so the user can enter everything manually.
     */
    fun saveManualDraft(onDraftCreated: (Long) -> Unit) {
        val state = _captureState.value
        if (state.imagePaths.isEmpty() && state.ocrText.isBlank()) {
            _captureState.update { it.copy(errorMessage = "保存する画像またはOCRテキストがありません。") }
            return
        }
        viewModelScope.launch {
            _captureState.update { it.copy(isExtractingCandidates = true, errorMessage = null) }
            val effectiveLayouts = if (state.ocrLayouts.any { it.allLines.isNotEmpty() }) {
                state.ocrLayouts
            } else if (state.ocrText.isNotBlank()) {
                listOf(OnDeviceDocumentParser.buildSyntheticLayoutFromPlainText(state.ocrText))
            } else {
                emptyList()
            }
            val docType = state.captureCategory.defaultDocType
            val docId = repository.saveDraftDocument(
                title = state.title.ifBlank { "${state.captureCategory.labelJa}（手入力下書き）" },
                docType = docType,
                imagePaths = state.imagePaths,
                ocrFullText = state.ocrText,
                ocrLayouts = effectiveLayouts,
                draft = null,
                sourceNote = "端末内のみで原本・OCR保存（候補抽出せず手入力モード）",
                isDemo = false,
            )
            _captureState.update { it.copy(isExtractingCandidates = false, statusMessage = null) }
            onDraftCreated(docId)
        }
    }

    /**
     * Developer/preview demo: runs the exact same on-device spatial parser on a fictional OCR fixture
     * and saves it flagged as `isDemo = true` (separate from real data, bulk-deletable).
     */
    fun runDemoOcrSample(sample: DemoOcrSample, onDraftCreated: (Long) -> Unit) {
        viewModelScope.launch {
            _captureState.update {
                it.copy(
                    isExtractingCandidates = true,
                    errorMessage = null,
                    statusMessage = "開発用デモの架空OCRから自動読み取り候補を作成中...",
                )
            }
            try {
                val draft = withContext(Dispatchers.Default) {
                    OnDeviceDocumentParser.parse(
                        category = sample.category,
                        pages = sample.pages,
                        userTitle = sample.title,
                    )
                }
                val combinedText = sample.pages.joinToString("\n\n") { it.fullText }
                val docId = repository.saveDraftDocument(
                    title = sample.title,
                    docType = draft.suggestedDocType,
                    imagePaths = emptyList(),
                    ocrFullText = combinedText,
                    ocrLayouts = sample.pages,
                    draft = draft,
                    sourceNote = "【開発用デモ】架空OCRレイアウトから端末内アルゴリズムで候補生成（実データとは分離・一括削除可能）\n${draft.summaryNote}",
                    isDemo = true,
                )
                _captureState.update {
                    it.copy(isExtractingCandidates = false, statusMessage = null)
                }
                onDraftCreated(docId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _captureState.update {
                    it.copy(
                        isExtractingCandidates = false,
                        errorMessage = "開発用デモの生成に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
                    )
                }
            }
        }
    }

    // --- Document & Review Operations ---

    fun observeDocument(documentId: Long): Flow<DocumentEntity?> = repository.observeDocument(documentId)
    fun observeFactsForDocument(documentId: Long): Flow<List<FactEntity>> = repository.observeFactsForDocument(documentId)
    fun observeContactsForDocument(documentId: Long): Flow<List<ContactEntity>> = repository.observeContactsForDocument(documentId)
    fun observeRulesForDocument(documentId: Long): Flow<List<ScheduleRuleEntity>> = repository.observeRulesForDocument(documentId)

    fun updateDocumentMetadata(document: DocumentEntity) {
        viewModelScope.launch { repository.updateDocumentMetadata(document) }
    }

    fun filterRulesByDistrict(documentId: Long, selectedDistrict: String) {
        viewModelScope.launch { repository.filterDocumentRulesByDistrict(documentId, selectedDistrict) }
    }

    fun confirmDocument(documentId: Long, onConfirmed: () -> Unit = {}) {
        viewModelScope.launch {
            repository.confirmDocument(documentId)
            onConfirmed()
        }
    }

    fun deleteDocument(document: DocumentEntity, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteDocument(document)
            onDeleted()
        }
    }

    // --- Facts / Contacts / Rules / Exceptions CRUD ---

    fun upsertFact(fact: FactEntity) {
        viewModelScope.launch { repository.upsertFact(fact) }
    }

    fun adoptFact(fact: FactEntity) {
        viewModelScope.launch { repository.upsertFact(fact.copy(needsReview = false)) }
    }

    fun deleteFact(id: Long) {
        viewModelScope.launch { repository.deleteFact(id) }
    }

    fun upsertContact(contact: ContactEntity) {
        viewModelScope.launch { repository.upsertContact(contact) }
    }

    fun adoptContact(contact: ContactEntity) {
        viewModelScope.launch { repository.upsertContact(contact.copy(needsReview = false)) }
    }

    fun deleteContact(id: Long) {
        viewModelScope.launch { repository.deleteContact(id) }
    }

    fun upsertRule(rule: ScheduleRuleEntity, editedByUser: Boolean = false) {
        viewModelScope.launch {
            repository.upsertRule(rule, editedByUser = editedByUser)
            val docId = rule.documentId
            if (docId != null && !rule.isConfirmed) {
                recomputeDocumentExceptionValidation(docId)
            }
        }
    }

    fun adoptRule(rule: ScheduleRuleEntity) {
        viewModelScope.launch {
            repository.upsertRule(rule.copy(needsReview = false))
            val docId = rule.documentId
            if (docId != null && !rule.isConfirmed) {
                recomputeDocumentExceptionValidation(docId)
            }
        }
    }

    fun toggleRuleEnabled(rule: ScheduleRuleEntity, enabled: Boolean) {
        viewModelScope.launch { repository.upsertRule(rule.copy(enabled = enabled)) }
    }

    fun deleteRule(id: Long) {
        viewModelScope.launch {
            val targetDocId = withContext(Dispatchers.IO) {
                repository.getAllRulesOnce().firstOrNull { it.id == id }
                    ?.takeIf { !it.isConfirmed }
                    ?.documentId
            }
            repository.deleteRule(id)
            if (targetDocId != null) {
                recomputeDocumentExceptionValidation(targetDocId)
            }
        }
    }

    fun adoptDraftExceptionOverride(documentId: Long, overrideId: String) {
        viewModelScope.launch {
            updateDocumentOverridesWithValidation(documentId) { current ->
                current.map { ov ->
                    if (ov.id == overrideId && !ov.hardBlocker) {
                        ov.copy(userAdopted = true, needsReview = false)
                    } else {
                        ov
                    }
                }
            }
        }
    }

    fun saveEditedDraftExceptionOverride(
        documentId: Long,
        edited: CandidateExceptionOverride,
    ) {
        viewModelScope.launch {
            updateDocumentOverridesWithValidation(documentId) { current ->
                val exists = current.any { it.id == edited.id }
                val updatedItem = edited.copy(userAdopted = false)
                if (exists) {
                    current.map { if (it.id == edited.id) updatedItem else it }
                } else {
                    current + updatedItem
                }
            }
        }
    }

    fun deleteDraftExceptionOverride(documentId: Long, overrideId: String) {
        viewModelScope.launch {
            updateDocumentOverridesWithValidation(documentId) { current ->
                current.filterNot { it.id == overrideId }
            }
        }
    }

    private suspend fun recomputeDocumentExceptionValidation(documentId: Long) {
        updateDocumentOverridesWithValidation(documentId) { it }
    }

    private suspend fun updateDocumentOverridesWithValidation(
        documentId: Long,
        transform: (List<CandidateExceptionOverride>) -> List<CandidateExceptionOverride>,
    ) {
        val doc = withContext(Dispatchers.IO) { repository.getDocumentOnce(documentId) } ?: return
        if (doc.isConfirmed) return
        val currentOverrides = DraftExceptionOverrideCodec.decodeOverrides(doc.ocrLayoutSerialized)
        val transformed = transform(currentOverrides)
        val allRules = withContext(Dispatchers.IO) { repository.getAllRulesOnce() }
        val docRules = allRules.filter { it.documentId == documentId }
        val otherConfirmedRules = allRules.filter { it.isConfirmed && it.documentId != documentId }
        val allExistingExceptions = withContext(Dispatchers.IO) { repository.getAllExceptionsOnce() }
        val availableRefs = (docRules + otherConfirmedRules).map { r ->
            FreeTextRuleParser.RuleReference(
                ruleId = r.id,
                draftIndex = null,
                entity = r,
            )
        }
        val validated = FreeTextRuleParser.validateExceptionOverrides(
            overrides = transformed,
            availableRules = availableRefs,
            existingExceptions = allExistingExceptions,
        )
        withContext(Dispatchers.IO) {
            repository.updateDocumentExceptionOverrides(documentId, validated)
        }
    }

    // --- Municipality Catalog & Pack Flow ---

    fun syncMunicipalityCatalog(forceRefresh: Boolean) {
        municipalityController.syncMunicipalityCatalog(forceRefresh = forceRefresh)
    }

    // --- National Official Source Catalog (1,741 municipalities / 47 prefectures) ---

    fun syncNationalSourceCatalogManifest(forceRefresh: Boolean) {
        municipalityController.syncNationalSourceCatalogManifest(forceRefresh = forceRefresh)
    }

    fun refreshAllMunicipalityCatalogs() {
        municipalityController.refreshAllCatalogs()
    }

    fun updateNationalPrefectureSearch(query: String) {
        municipalityController.updateNationalPrefectureSearch(query)
    }

    fun selectPrefectureAndLoadShard(
        summary: PrefectureShardSummary,
        forceNetworkRefresh: Boolean = false,
    ) {
        municipalityController.selectPrefectureAndLoadShard(summary, forceNetworkRefresh)
    }

    fun clearSelectedPrefecture() {
        municipalityController.clearSelectedPrefecture()
    }

    fun updateNationalMunicipalitySearch(query: String) {
        municipalityController.updateNationalMunicipalitySearch(query)
    }

    fun updateNationalStatusFilter(status: SourceInventoryStatus?) {
        municipalityController.updateNationalStatusFilter(status)
    }

    fun selectSourceMunicipality(municipality: SourceCatalogMunicipality) {
        municipalityController.selectSourceMunicipality(municipality)
    }

    fun clearSelectedSourceMunicipality() {
        municipalityController.clearSelectedSourceMunicipality()
    }

    fun openMappedSchedulePack(
        packId: String,
        advanceToAreaOnSuccess: Boolean = true,
    ) {
        municipalityController.openMappedSchedulePack(
            packId = packId,
            advanceToAreaOnSuccess = advanceToAreaOnSuccess,
        )
    }

    fun selectMunicipalityAndLoadPack(
        item: MunicipalityCatalogItem,
        forceNetworkRefresh: Boolean = false,
        advanceToAreaOnSuccess: Boolean = false,
        onPackReady: (() -> Unit)? = null,
    ) {
        municipalityController.selectMunicipalityAndLoadPack(
            item = item,
            forceNetworkRefresh = forceNetworkRefresh,
            advanceToAreaOnSuccess = advanceToAreaOnSuccess,
            onPackReady = onPackReady,
        )
    }

    fun retryLoadSelectedPack(advanceToAreaOnSuccess: Boolean = false) {
        municipalityController.retryLoadSelectedPack(advanceToAreaOnSuccess = advanceToAreaOnSuccess)
    }

    fun clearSelectedMunicipality() {
        municipalityController.clearSelectedMunicipality()
    }

    fun updateMunicipalityAreaSearch(query: String) {
        municipalityController.updateMunicipalityAreaSearch(query)
    }

    fun selectMunicipalityArea(areaId: String) {
        municipalityController.selectMunicipalityArea(areaId)
    }

    fun applyMunicipalityUpdateCandidate(candidate: RuleUpdateCandidate) {
        municipalityController.applyMunicipalityUpdateCandidate(candidate)
    }

    fun keepUserModifiedRule(candidate: RuleUpdateCandidate) {
        municipalityController.keepUserModifiedRule(candidate)
    }

    fun addException(exception: ScheduleExceptionEntity) {
        viewModelScope.launch { repository.addException(exception) }
    }

    fun deleteException(id: Long) {
        viewModelScope.launch { repository.deleteException(id) }
    }

    // --- Dummy Data ---

    fun seedDummyData() {
        viewModelScope.launch { repository.seedDummyData() }
    }

    fun clearDummyData() {
        viewModelScope.launch { repository.clearDummyData() }
    }

    // --- Feedback Memos (Local-only) ---

    fun addFeedbackMemo(documentId: Long?, summary: String, detail: String) {
        if (summary.isBlank() && detail.isBlank()) return
        viewModelScope.launch {
            repository.addFeedbackMemo(
                documentId = documentId,
                summary = summary.ifBlank { "抽出結果のメモ" },
                detail = detail,
            )
        }
    }

    fun deleteFeedbackMemo(id: Long) {
        viewModelScope.launch { repository.deleteFeedbackMemo(id) }
    }

    // --- Opt-in Google Drive (appDataFolder) Backup & Restore ---

    fun clearDriveBackupMessages() {
        _driveBackupState.update {
            it.copy(statusMessage = null, errorMessage = null, consoleSetupHint = null)
        }
    }

    fun requestEnableDriveBackupAndRun() {
        startDriveAction(PendingDriveAction.ENABLE_AND_BACKUP)
    }

    fun requestManualDriveBackup() {
        startDriveAction(PendingDriveAction.MANUAL_BACKUP)
    }

    fun requestLoadDriveGenerationsForRestore() {
        startDriveAction(PendingDriveAction.LOAD_GENERATIONS_FOR_RESTORE)
    }

    fun requestReauthorizeDrive() {
        startDriveAction(PendingDriveAction.REAUTH_ONLY)
    }

    fun openDeleteRemoteBackupsConfirmDialog() {
        if (_driveBackupState.value.isBusy) return
        _driveBackupState.update { it.copy(showDeleteRemoteConfirmDialog = true) }
    }

    fun dismissDeleteRemoteBackupsConfirmDialog() {
        _driveBackupState.update { it.copy(showDeleteRemoteConfirmDialog = false) }
    }

    fun confirmDeleteAllRemoteBackups() {
        _driveBackupState.update { it.copy(showDeleteRemoteConfirmDialog = false) }
        startDriveAction(PendingDriveAction.DELETE_REMOTE_BACKUPS)
    }

    fun selectDriveGenerationForRestoreConfirm(generation: RemoteBackupGeneration) {
        _driveBackupState.update {
            it.copy(
                showGenerationPickerDialog = false,
                generationPendingRestoreConfirm = generation,
            )
        }
    }

    fun dismissDriveGenerationDialogs() {
        pendingRestoreGeneration = null
        _driveBackupState.update {
            it.copy(
                showGenerationPickerDialog = false,
                generationPendingRestoreConfirm = null,
            )
        }
    }

    fun confirmRestoreSelectedGeneration(generation: RemoteBackupGeneration) {
        pendingRestoreGeneration = generation
        _driveBackupState.update { it.copy(generationPendingRestoreConfirm = null) }
        startDriveAction(PendingDriveAction.RESTORE_GENERATION)
    }

    fun setDriveAutoBackupEnabled(enabled: Boolean) {
        backupPreferences.setAutoBackupEnabled(enabled)
        if (!enabled) {
            DriveBackupScheduler.cancelAutoBackup(appContext)
        } else if (backupPreferences.currentSnapshot().backupEnabled) {
            DriveBackupScheduler.scheduleDebouncedAutoBackupIfEnabled(appContext)
        }
    }

    fun disconnectDriveBackupLocalOnly() {
        if (_driveBackupState.value.isBusy) return
        DriveBackupScheduler.cancelAutoBackup(appContext)
        backupPreferences.disconnectLocalOnly()
        _driveBackupState.update {
            it.copy(
                statusMessage = "端末内のGoogle Drive連携設定を解除しました（Google Drive上の既存バックアップは削除されていません）。",
                errorMessage = null,
                consoleSetupHint = null,
            )
        }
    }

    fun dismissDriveAccountChangedWarning() {
        backupPreferences.clearAccountChangedWarning()
    }

    fun updateBackupDefaultNotifySettings(
        defaultNotifyHour: Int,
        defaultNotifyMinute: Int,
        defaultNotifyDayBefore: Boolean,
    ) {
        val current = backupPreferences.currentSnapshot().appSettings
        backupPreferences.saveAppSettings(
            current.copy(
                defaultNotifyHour = defaultNotifyHour.coerceIn(0, 23),
                defaultNotifyMinute = defaultNotifyMinute.coerceIn(0, 59),
                defaultNotifyDayBefore = defaultNotifyDayBefore,
            )
        )
        DriveBackupScheduler.scheduleDebouncedAutoBackupIfEnabled(appContext)
    }

    fun consumePendingDriveConsentIntent() {
        _driveBackupState.update { it.copy(pendingConsentIntent = null) }
    }

    fun handleDriveConsentActivityResult(resultCode: Int, data: Intent?) {
        val action = _driveBackupState.value.pendingAction
        _driveBackupState.update { it.copy(pendingConsentIntent = null) }

        if (action == null) return
        if (resultCode != Activity.RESULT_OK && data == null) {
            pendingRestoreGeneration = null
            _driveBackupState.update {
                it.copy(
                    isBusy = false,
                    progressLabel = "",
                    pendingAction = null,
                    errorMessage = "Googleアカウントの選択・同意がキャンセルされました。",
                )
            }
            return
        }

        viewModelScope.launch {
            when (val outcome = DriveAuthManager.parseAuthorizationIntentResult(appContext, data)) {
                is DriveAuthOutcome.Authorized -> {
                    executeAuthorizedDriveAction(
                        action = action,
                        accessToken = outcome.accessToken,
                        accountEmailHint = outcome.accountEmailHint,
                    )
                }
                is DriveAuthOutcome.ConsoleNotConfigured -> {
                    pendingRestoreGeneration = null
                    _driveBackupState.update {
                        it.copy(
                            isBusy = false,
                            progressLabel = "",
                            pendingAction = null,
                            consoleSetupHint = outcome.message,
                            errorMessage = outcome.message,
                        )
                    }
                }
                is DriveAuthOutcome.PlayServicesUnavailable,
                is DriveAuthOutcome.ConsentRequired,
                is DriveAuthOutcome.ResolutionRequired,
                is DriveAuthOutcome.Failed -> {
                    pendingRestoreGeneration = null
                    val msg = when (outcome) {
                        is DriveAuthOutcome.PlayServicesUnavailable -> outcome.message
                        is DriveAuthOutcome.ConsentRequired -> outcome.reason
                        is DriveAuthOutcome.Failed -> outcome.message
                        else -> "Google認証を完了できませんでした。"
                    }
                    _driveBackupState.update {
                        it.copy(
                            isBusy = false,
                            progressLabel = "",
                            pendingAction = null,
                            errorMessage = msg,
                        )
                    }
                }
            }
        }
    }

    private fun startDriveAction(action: PendingDriveAction) {
        if (_driveBackupState.value.isBusy || DriveBackupManager.isOperationInProgress()) {
            _driveBackupState.update {
                it.copy(statusMessage = "現在別のGoogle Drive処理を実行中です。完了までお待ちください。")
            }
            return
        }

        viewModelScope.launch {
            _driveBackupState.update {
                it.copy(
                    isBusy = true,
                    progressLabel = "Googleアカウント認可を確認しています...",
                    statusMessage = null,
                    errorMessage = null,
                    consoleSetupHint = null,
                    pendingAction = action,
                )
            }
            when (val auth = DriveAuthManager.authorize(appContext, allowInteractiveResolution = true)) {
                is DriveAuthOutcome.Authorized -> {
                    executeAuthorizedDriveAction(
                        action = action,
                        accessToken = auth.accessToken,
                        accountEmailHint = auth.accountEmailHint,
                    )
                }
                is DriveAuthOutcome.ResolutionRequired -> {
                    _driveBackupState.update {
                        it.copy(
                            isBusy = true,
                            progressLabel = "Googleアカウントの選択・同意画面を開いています...",
                            pendingConsentIntent = auth.pendingIntent.intentSender,
                        )
                    }
                }
                is DriveAuthOutcome.ConsoleNotConfigured -> {
                    pendingRestoreGeneration = null
                    _driveBackupState.update {
                        it.copy(
                            isBusy = false,
                            progressLabel = "",
                            pendingAction = null,
                            consoleSetupHint = auth.message,
                            errorMessage = auth.message,
                        )
                    }
                }
                is DriveAuthOutcome.PlayServicesUnavailable -> {
                    pendingRestoreGeneration = null
                    _driveBackupState.update {
                        it.copy(
                            isBusy = false,
                            progressLabel = "",
                            pendingAction = null,
                            errorMessage = auth.message,
                        )
                    }
                }
                is DriveAuthOutcome.ConsentRequired -> {
                    pendingRestoreGeneration = null
                    _driveBackupState.update {
                        it.copy(
                            isBusy = false,
                            progressLabel = "",
                            pendingAction = null,
                            errorMessage = auth.reason,
                        )
                    }
                }
                is DriveAuthOutcome.Failed -> {
                    pendingRestoreGeneration = null
                    _driveBackupState.update {
                        it.copy(
                            isBusy = false,
                            progressLabel = "",
                            pendingAction = null,
                            errorMessage = auth.message,
                        )
                    }
                }
            }
        }
    }

    private suspend fun executeAuthorizedDriveAction(
        action: PendingDriveAction,
        accessToken: String,
        accountEmailHint: String,
    ) {
        try {
            when (action) {
                PendingDriveAction.ENABLE_AND_BACKUP,
                PendingDriveAction.MANUAL_BACKUP -> {
                    val result = driveBackupManager.performBackup(
                        accessToken = accessToken,
                        isAutoBackup = false,
                        accountEmailHint = accountEmailHint,
                        onProgress = { label ->
                            _driveBackupState.update { it.copy(progressLabel = label) }
                        },
                    )
                    when (result) {
                        is DriveBackupRunResult.Success -> {
                            if (action == PendingDriveAction.ENABLE_AND_BACKUP) {
                                backupPreferences.setBackupEnabled(true)
                            }
                            val prunedNote = if (result.prunedCount > 0) {
                                "（古い世代 ${result.prunedCount} 件を整理）"
                            } else {
                                ""
                            }
                            val accountNote = if (result.accountChanged) {
                                " ※前回と異なるGoogleアカウントへ切り替わりました。"
                            } else {
                                ""
                            }
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    statusMessage = "Google Driveへのバックアップが完了しました（書類 ${result.generation.documentCount} 件・写真 ${result.generation.imageCount} 枚・ルール ${result.generation.ruleCount} 件）$prunedNote$accountNote",
                                )
                            }
                        }
                        DriveBackupRunResult.AlreadyRunning -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    statusMessage = "他のバックアップ処理が実行中のためスキップしました。",
                                )
                            }
                        }
                        is DriveBackupRunResult.Failure -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    errorMessage = result.message,
                                )
                            }
                        }
                    }
                }
                PendingDriveAction.REAUTH_ONLY -> {
                    val gens = driveBackupManager.listRemoteGenerations(
                        accessToken = accessToken,
                        accountEmailHint = accountEmailHint,
                    )
                    when (gens) {
                        is DriveListGenerationsResult.Success -> {
                            val changed = backupPreferences.markEnabledAndConnected(
                                accountEmail = gens.accountEmail,
                                accountDisplayLabel = gens.accountLabel,
                            )
                            val changeMsg = if (changed) {
                                "（前回と異なるGoogleアカウントへの切り替えを検出しました）"
                            } else {
                                ""
                            }
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    statusMessage = "Google Driveへの再認証が完了しました$changeMsg。",
                                )
                            }
                        }
                        is DriveListGenerationsResult.Failure -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    errorMessage = gens.message,
                                )
                            }
                        }
                    }
                }
                PendingDriveAction.LOAD_GENERATIONS_FOR_RESTORE -> {
                    _driveBackupState.update { it.copy(progressLabel = "Google Driveのバックアップ世代を取得しています...") }
                    when (
                        val listResult = driveBackupManager.listRemoteGenerations(
                            accessToken = accessToken,
                            accountEmailHint = accountEmailHint,
                        )
                    ) {
                        is DriveListGenerationsResult.Success -> {
                            if (backupPreferences.currentSnapshot().backupEnabled) {
                                backupPreferences.markEnabledAndConnected(
                                    accountEmail = listResult.accountEmail,
                                    accountDisplayLabel = listResult.accountLabel,
                                )
                            }
                            if (listResult.generations.isEmpty()) {
                                _driveBackupState.update {
                                    it.copy(
                                        isBusy = false,
                                        progressLabel = "",
                                        pendingAction = null,
                                        availableGenerations = emptyList(),
                                        showGenerationPickerDialog = false,
                                        statusMessage = "Google Driveのアプリ専用領域（appDataFolder）に復元可能なバックアップ世代はありません。",
                                    )
                                }
                            } else {
                                _driveBackupState.update {
                                    it.copy(
                                        isBusy = false,
                                        progressLabel = "",
                                        pendingAction = null,
                                        availableGenerations = listResult.generations,
                                        showGenerationPickerDialog = true,
                                    )
                                }
                            }
                        }
                        is DriveListGenerationsResult.Failure -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    errorMessage = listResult.message,
                                )
                            }
                        }
                    }
                }
                PendingDriveAction.RESTORE_GENERATION -> {
                    val target = pendingRestoreGeneration
                    pendingRestoreGeneration = null
                    if (target == null) {
                        _driveBackupState.update {
                            it.copy(isBusy = false, progressLabel = "", pendingAction = null)
                        }
                        return
                    }
                    when (
                        val restoreResult = driveBackupManager.restoreFromGeneration(
                            accessToken = accessToken,
                            generation = target,
                            onProgress = { label ->
                                _driveBackupState.update { it.copy(progressLabel = label) }
                            },
                        )
                    ) {
                        is DriveRestoreResult.Success -> {
                            _todayTrigger.value = AppDate.today()
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    statusMessage = "復元が完了しました（書類 ${restoreResult.restoredDocCount} 件・写真 ${restoreResult.restoredImageCount} 枚・ルール ${restoreResult.restoredRuleCount} 件）。${restoreResult.packRefetchSummary}".trim(),
                                )
                            }
                        }
                        DriveRestoreResult.AlreadyRunning -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    statusMessage = "別の処理が実行中のため復元を開始できませんでした。",
                                )
                            }
                        }
                        is DriveRestoreResult.Failure -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    errorMessage = restoreResult.message,
                                )
                            }
                        }
                    }
                }
                PendingDriveAction.DELETE_REMOTE_BACKUPS -> {
                    when (
                        val deleteResult = driveBackupManager.deleteAllRemoteBackups(
                            accessToken = accessToken,
                            onProgress = { label ->
                                _driveBackupState.update { it.copy(progressLabel = label) }
                            },
                        )
                    ) {
                        is DriveDeleteRemoteResult.Success -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    availableGenerations = emptyList(),
                                    statusMessage = if (deleteResult.deletedCount == 0) {
                                        "Google Drive上に削除対象のバックアップはありませんでした。"
                                    } else {
                                        "Google Drive上のバックアップ ${deleteResult.deletedCount} 件をすべて削除しました（端末内のデータは残っています）。"
                                    },
                                )
                            }
                        }
                        DriveDeleteRemoteResult.AlreadyRunning -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    statusMessage = "別の処理が実行中のため削除を開始できませんでした。",
                                )
                            }
                        }
                        is DriveDeleteRemoteResult.Failure -> {
                            _driveBackupState.update {
                                it.copy(
                                    isBusy = false,
                                    progressLabel = "",
                                    pendingAction = null,
                                    errorMessage = deleteResult.message,
                                )
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _driveBackupState.update {
                it.copy(
                    isBusy = false,
                    progressLabel = "",
                    pendingAction = null,
                    errorMessage = "Google Drive処理中に予期しないエラーが発生しました: ${e.localizedMessage ?: "不明なエラー"}",
                )
            }
        }
    }
}
