package app.homepaper.prototype.ui.registration

import app.homepaper.prototype.data.local.MunicipalitySubscriptionEntity
import app.homepaper.prototype.data.repository.MunicipalityImportGateway
import app.homepaper.prototype.domain.municipality.MunicipalityArea
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackAvailability
import app.homepaper.prototype.domain.municipality.MunicipalityPackMapping
import app.homepaper.prototype.domain.municipality.PrefectureShardSummary
import app.homepaper.prototype.domain.municipality.RuleUpdateCandidate
import app.homepaper.prototype.domain.municipality.SourceCatalogMunicipality
import app.homepaper.prototype.domain.municipality.SourceInventoryStatus
import app.homepaper.prototype.domain.registration.RegistrationBoardState
import app.homepaper.prototype.domain.registration.RegistrationEntrance
import app.homepaper.prototype.domain.registration.RegistrationStepId
import app.homepaper.prototype.ui.MunicipalityUiState
import app.homepaper.prototype.ui.NationalCatalogUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MunicipalityStepGate(
    val backLabel: String,
    val nextLabel: String,
    val nextEnabled: Boolean,
    val backEnabled: Boolean,
    val showFooter: Boolean = true,
)

/**
 * Pure-Kotlin controller managing end-to-end municipality catalog browsing, pack loading,
 * area selection, retry recovery, downstream invalidation, and step gating on the fixed
 * registration board ("登録の台紙").
 */
class MunicipalityRegistrationController(
    private val scope: CoroutineScope,
    private val gateway: MunicipalityImportGateway,
    private val boardCoordinator: RegistrationBoardCoordinator,
    private val catalogProvider: () -> List<MunicipalityCatalogItem>,
    private val subscriptionsProvider: () -> List<MunicipalitySubscriptionEntity>,
) {
    private val _municipalityState = MutableStateFlow(MunicipalityUiState())
    val municipalityState: StateFlow<MunicipalityUiState> = _municipalityState.asStateFlow()

    private val _nationalCatalogState = MutableStateFlow(NationalCatalogUiState())
    val nationalCatalogState: StateFlow<NationalCatalogUiState> = _nationalCatalogState.asStateFlow()

    private var catalogJob: Job? = null
    private var manifestJob: Job? = null
    private var shardJob: Job? = null
    private var packJob: Job? = null

    private var catalogToken: Long = 0L
    private var manifestToken: Long = 0L
    private var shardToken: Long = 0L
    private var packToken: Long = 0L

    fun openMunicipalityBoard() {
        cancelAllLoads()
        boardCoordinator.openEntrance(RegistrationEntrance.MUNICIPALITY)
        _municipalityState.update {
            MunicipalityUiState(
                catalogSearchQuery = "",
            )
        }
        _nationalCatalogState.update { prev ->
            NationalCatalogUiState(
                manifest = prev.manifest,
                manifestFromCache = prev.manifestFromCache,
            )
        }
        syncMunicipalityCatalog(forceRefresh = false)
        syncNationalSourceCatalogManifest(forceRefresh = false)
    }

    fun cancelAllLoads() {
        catalogToken++
        manifestToken++
        shardToken++
        packToken++
        catalogJob?.cancel()
        manifestJob?.cancel()
        shardJob?.cancel()
        packJob?.cancel()
        catalogJob = null
        manifestJob = null
        shardJob = null
        packJob = null
        _municipalityState.update {
            it.copy(isLoadingCatalog = false, isLoadingPack = false)
        }
        _nationalCatalogState.update {
            it.copy(isLoadingManifest = false, isLoadingPrefectureShard = false)
        }
    }

    fun syncMunicipalityCatalog(forceRefresh: Boolean) {
        val token = ++catalogToken
        catalogJob?.cancel()
        catalogJob = scope.launch {
            _municipalityState.update {
                it.copy(
                    isLoadingCatalog = true,
                    errorMessage = null,
                    statusMessage = if (forceRefresh) "自治体目録を取得しています..." else it.statusMessage,
                )
            }
            try {
                val outcome = gateway.syncMunicipalityCatalog(forceRefresh = forceRefresh)
                if (token != catalogToken) return@launch
                val importableCount = outcome.items.count { !it.isFictional && it.isImportablePack }
                _municipalityState.update {
                    it.copy(
                        isLoadingCatalog = false,
                        errorMessage = outcome.errorMessage,
                        statusMessage = when {
                            outcome.errorMessage != null -> null
                            outcome.fromNetwork -> "自治体目録を取得しました（対応済み $importableCount 自治体）。"
                            outcome.skippedDueToWeeklyThrottle ->
                                "端末内キャッシュを表示中（自動更新確認は週1回上限。手動更新は「更新」から実行できます）。"
                            else -> null
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != catalogToken) return@launch
                _municipalityState.update {
                    it.copy(
                        isLoadingCatalog = false,
                        errorMessage = e.localizedMessage ?: "自治体目録の取得に失敗しました。",
                        statusMessage = null,
                    )
                }
            }
        }
    }

    fun syncNationalSourceCatalogManifest(forceRefresh: Boolean) {
        val token = ++manifestToken
        manifestJob?.cancel()
        manifestJob = scope.launch {
            _nationalCatalogState.update {
                it.copy(
                    isLoadingManifest = true,
                    errorMessage = null,
                    statusMessage = if (forceRefresh) "全国公式出典カタログ（47都道府県）を取得・検証しています..." else it.statusMessage,
                )
            }
            try {
                val outcome = gateway.loadNationalSourceCatalogManifest(forceRefresh = forceRefresh)
                if (token != manifestToken) return@launch
                _nationalCatalogState.update {
                    it.copy(
                        isLoadingManifest = false,
                        manifest = outcome.manifest ?: it.manifest,
                        manifestFromCache = outcome.fromCache,
                        errorMessage = if (outcome.manifest == null) outcome.errorMessage else null,
                        statusMessage = when {
                            outcome.manifest != null && outcome.errorMessage != null -> outcome.errorMessage
                            outcome.manifest != null && !outcome.fromCache ->
                                "全国公式出典カタログを取得・SHA-256検証しました（${outcome.manifest.municipalityCount}自治体）。"
                            outcome.skippedDueToWeeklyThrottle ->
                                "全国カタログは端末内キャッシュを表示中（自動更新確認は週1回上限）。"
                            else -> null
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != manifestToken) return@launch
                _nationalCatalogState.update {
                    it.copy(
                        isLoadingManifest = false,
                        errorMessage = e.localizedMessage ?: "全国出典カタログの取得に失敗しました。",
                        statusMessage = null,
                    )
                }
            }
        }
    }

    fun refreshAllCatalogs() {
        syncMunicipalityCatalog(forceRefresh = true)
        syncNationalSourceCatalogManifest(forceRefresh = true)
    }

    fun updateCatalogSearch(query: String) {
        _municipalityState.update { it.copy(catalogSearchQuery = query) }
    }

    fun updateNationalPrefectureSearch(query: String) {
        _nationalCatalogState.update { it.copy(prefectureSearchQuery = query) }
    }

    fun selectPrefectureAndLoadShard(
        summary: PrefectureShardSummary,
        forceNetworkRefresh: Boolean = false,
    ) {
        val token = ++shardToken
        shardJob?.cancel()
        shardJob = scope.launch {
            _nationalCatalogState.update {
                val samePref = it.selectedPrefecture?.prefectureCode == summary.prefectureCode
                it.copy(
                    selectedPrefecture = summary,
                    selectedMunicipality = null,
                    isLoadingPrefectureShard = true,
                    loadedShard = if (it.loadedShard?.prefectureCode == summary.prefectureCode) it.loadedShard else null,
                    municipalitySearchQuery = if (samePref) it.municipalitySearchQuery else "",
                    statusFilter = if (samePref) it.statusFilter else null,
                    errorMessage = null,
                    statusMessage = "「${summary.prefecture}」のシャードのみを取得・SHA-256検証しています...",
                )
            }
            try {
                val outcome = gateway.loadNationalPrefectureShard(
                    prefectureCode = summary.prefectureCode,
                    expectedManifestSha256 = summary.sha256,
                    forceNetworkRefresh = forceNetworkRefresh,
                )
                if (token != shardToken) return@launch
                _nationalCatalogState.update {
                    it.copy(
                        isLoadingPrefectureShard = false,
                        loadedShard = outcome.shard ?: it.loadedShard,
                        shardFromCache = outcome.fromCache,
                        errorMessage = if (outcome.shard == null) outcome.errorMessage else null,
                        statusMessage = when {
                            outcome.shard != null && outcome.errorMessage != null -> outcome.errorMessage
                            outcome.shard != null -> {
                                val hint = if (outcome.fromCache) "端末キャッシュ検証済み" else "取得・SHA-256検証完了"
                                "${outcome.shard.prefecture}（${outcome.shard.municipalities.size}自治体）を読み込みました（$hint）。"
                            }
                            else -> null
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != shardToken) return@launch
                _nationalCatalogState.update {
                    it.copy(
                        isLoadingPrefectureShard = false,
                        errorMessage = e.localizedMessage ?: "都道府県データの取得に失敗しました。",
                        statusMessage = null,
                    )
                }
            }
        }
    }

    fun retryLoadSelectedPrefectureShard() {
        val pref = _nationalCatalogState.value.selectedPrefecture ?: return
        selectPrefectureAndLoadShard(pref, forceNetworkRefresh = true)
    }

    fun clearSelectedPrefecture() {
        shardToken++
        shardJob?.cancel()
        shardJob = null
        cancelPackLoad()
        _nationalCatalogState.update {
            it.copy(
                selectedPrefecture = null,
                isLoadingPrefectureShard = false,
                loadedShard = null,
                selectedMunicipality = null,
                municipalitySearchQuery = "",
                statusFilter = null,
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun updateNationalMunicipalitySearch(query: String) {
        _nationalCatalogState.update { it.copy(municipalitySearchQuery = query) }
    }

    fun updateNationalStatusFilter(status: SourceInventoryStatus?) {
        _nationalCatalogState.update { it.copy(statusFilter = status) }
    }

    fun selectSourceMunicipality(municipality: SourceCatalogMunicipality) {
        cancelPackLoad()
        _municipalityState.update { it.copy(errorMessage = null) }
        _nationalCatalogState.update {
            it.copy(selectedMunicipality = municipality, errorMessage = null)
        }
    }

    fun clearSelectedSourceMunicipality() {
        cancelPackLoad()
        _municipalityState.update { it.copy(errorMessage = null) }
        _nationalCatalogState.update {
            it.copy(selectedMunicipality = null, errorMessage = null)
        }
    }

    /**
     * Opens a mapped schedule pack from the national source catalog and automatically advances
     * Step 1 ("自治体") -> Step 2 ("地区") once the pack is fetched & SHA-256 verified.
     */
    fun openMappedSchedulePack(
        packId: String,
        advanceToAreaOnSuccess: Boolean = true,
    ) {
        val cleanPackId = packId.trim()
        if (cleanPackId.isEmpty()) return

        val existing = catalogProvider().firstOrNull {
            it.municipalityId == cleanPackId && !it.isFictional && it.isImportablePack
        }
        if (existing != null) {
            selectMunicipalityAndLoadPack(
                item = existing,
                forceNetworkRefresh = false,
                advanceToAreaOnSuccess = advanceToAreaOnSuccess,
            )
            return
        }

        val token = ++packToken
        packJob?.cancel()
        packJob = scope.launch {
            _municipalityState.update {
                it.copy(
                    isLoadingPack = true,
                    errorMessage = null,
                    statusMessage = "収集日パック目録を確認しています...",
                )
            }
            _nationalCatalogState.update {
                it.copy(statusMessage = "収集日パック目録を確認しています...", errorMessage = null)
            }
            try {
                val sync = gateway.syncMunicipalityCatalog(forceRefresh = true)
                if (token != packToken) return@launch
                val found = sync.items.firstOrNull {
                    it.municipalityId == cleanPackId && !it.isFictional && it.isImportablePack
                }
                if (found != null) {
                    _nationalCatalogState.update { it.copy(statusMessage = null, errorMessage = null) }
                    loadPackInternal(
                        item = found,
                        forceNetworkRefresh = false,
                        advanceToAreaOnSuccess = advanceToAreaOnSuccess,
                        token = token,
                    )
                } else {
                    val msg = sync.errorMessage
                        ?: "この自治体の対応パック（$cleanPackId）は現在取り込み対象外、または目録から取得できませんでした。"
                    _municipalityState.update {
                        it.copy(isLoadingPack = false, errorMessage = msg, statusMessage = null)
                    }
                    _nationalCatalogState.update {
                        it.copy(statusMessage = null, errorMessage = msg)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != packToken) return@launch
                val msg = e.localizedMessage ?: "自治体目録の確認に失敗しました。"
                _municipalityState.update {
                    it.copy(isLoadingPack = false, errorMessage = msg, statusMessage = null)
                }
                _nationalCatalogState.update {
                    it.copy(statusMessage = null, errorMessage = msg)
                }
            }
        }
    }

    fun selectMunicipalityAndLoadPack(
        item: MunicipalityCatalogItem,
        forceNetworkRefresh: Boolean = false,
        advanceToAreaOnSuccess: Boolean = false,
        onPackReady: (() -> Unit)? = null,
    ) {
        if (!item.isImportablePack) {
            _municipalityState.update {
                it.copy(
                    isLoadingPack = false,
                    errorMessage = "「${item.displayName.ifBlank { item.municipalityId }}」は現在取り込みできる形式のパックではありません。",
                    statusMessage = null,
                )
            }
            return
        }

        val token = ++packToken
        packJob?.cancel()
        packJob = scope.launch {
            loadPackInternal(
                item = item,
                forceNetworkRefresh = forceNetworkRefresh,
                advanceToAreaOnSuccess = advanceToAreaOnSuccess,
                token = token,
                onPackReady = onPackReady,
            )
        }
    }

    private suspend fun loadPackInternal(
        item: MunicipalityCatalogItem,
        forceNetworkRefresh: Boolean,
        advanceToAreaOnSuccess: Boolean,
        token: Long,
        onPackReady: (() -> Unit)? = null,
    ) {
        val previousState = _municipalityState.value
        val isSameMunicipality = previousState.selectedCatalog?.municipalityId == item.municipalityId
        val previousAreaId = if (isSameMunicipality) previousState.selectedAreaId else null

        // Switching municipality or reloading pack always invalidates downstream Step 2/3 state.
        boardCoordinator.onUpstreamModified(RegistrationStepId.MUNICIPALITY_SELECT)

        _municipalityState.update {
            it.copy(
                selectedCatalog = item,
                loadedPayload = if (isSameMunicipality && !forceNetworkRefresh) it.loadedPayload else null,
                loadedPackHash = if (isSameMunicipality && !forceNetworkRefresh) it.loadedPackHash else "",
                loadedFromCache = false,
                areaSearchQuery = if (isSameMunicipality) it.areaSearchQuery else "",
                selectedAreaId = previousAreaId,
                pendingCandidates = emptyList(),
                isLoadingPack = true,
                errorMessage = null,
                statusMessage = "「${item.displayName}」のパックを取得・検証しています...",
            )
        }

        try {
            val outcome = gateway.loadMunicipalityPack(
                catalogItem = item,
                forceNetworkRefresh = forceNetworkRefresh,
            )
            if (token != packToken) return

            val payload = outcome.payload
            if (payload != null && payload.areas.isNotEmpty()) {
                val validAreaIds = payload.areas.map { it.areaId }.toSet()
                val existingSub = subscriptionsProvider().firstOrNull {
                    it.municipalityId == item.municipalityId
                }
                val resolvedAreaId = when {
                    previousAreaId != null && previousAreaId in validAreaIds -> previousAreaId
                    existingSub?.areaId != null && existingSub.areaId in validAreaIds -> existingSub.areaId
                    else -> null
                }
                val sourceHint = if (outcome.fromCache) "端末キャッシュ検証済み" else "取得・SHA-256検証完了"
                val statusMsg = outcome.cacheNoticeMessage
                    ?: "${payload.areas.size}地区を読み込みました（$sourceHint）。地区を選んでください。"

                _municipalityState.update {
                    it.copy(
                        selectedCatalog = item,
                        isLoadingPack = false,
                        loadedPayload = payload,
                        loadedPackHash = outcome.computedHash,
                        loadedFromCache = outcome.fromCache,
                        selectedAreaId = resolvedAreaId,
                        errorMessage = null,
                        statusMessage = statusMsg,
                    )
                }

                if (advanceToAreaOnSuccess) {
                    advanceSelectToAreaIfReady()
                }
                onPackReady?.invoke()
            } else {
                val errorMsg = when {
                    outcome.errorMessage != null -> outcome.errorMessage
                    payload != null && payload.areas.isEmpty() ->
                        "この自治体パックには選択できる地区が含まれていません。"
                    else -> "自治体パックの取得に失敗しました。"
                }
                _municipalityState.update {
                    it.copy(
                        selectedCatalog = item,
                        isLoadingPack = false,
                        loadedPayload = null,
                        loadedPackHash = "",
                        loadedFromCache = false,
                        selectedAreaId = null,
                        errorMessage = errorMsg,
                        statusMessage = null,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (token != packToken) return
            _municipalityState.update {
                it.copy(
                    selectedCatalog = item,
                    isLoadingPack = false,
                    loadedPayload = null,
                    loadedPackHash = "",
                    loadedFromCache = false,
                    selectedAreaId = null,
                    errorMessage = e.localizedMessage ?: "自治体パックの取得に失敗しました。",
                    statusMessage = null,
                )
            }
        }
    }

    fun retryLoadSelectedPack(advanceToAreaOnSuccess: Boolean = false) {
        val selected = _municipalityState.value.selectedCatalog
        if (selected != null) {
            selectMunicipalityAndLoadPack(
                item = selected,
                forceNetworkRefresh = true,
                advanceToAreaOnSuccess = advanceToAreaOnSuccess,
            )
            return
        }
        val selectedSource = _nationalCatalogState.value.selectedMunicipality ?: return
        val availability = MunicipalityPackMapping.resolveAvailability(selectedSource, catalogProvider())
        if (availability is MunicipalityPackAvailability.PackAvailable) {
            openMappedSchedulePack(
                packId = availability.packId,
                advanceToAreaOnSuccess = advanceToAreaOnSuccess,
            )
        }
    }

    fun clearSelectedMunicipality() {
        cancelPackLoad()
        boardCoordinator.onUpstreamModified(RegistrationStepId.MUNICIPALITY_SELECT)
        _municipalityState.update {
            it.copy(
                selectedCatalog = null,
                loadedPayload = null,
                loadedPackHash = "",
                loadedFromCache = false,
                areaSearchQuery = "",
                selectedAreaId = null,
                pendingCandidates = emptyList(),
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun updateMunicipalityAreaSearch(query: String) {
        _municipalityState.update { it.copy(areaSearchQuery = query) }
    }

    fun selectMunicipalityArea(areaId: String) {
        val current = _municipalityState.value
        val payload = current.loadedPayload ?: return
        if (payload.areas.none { it.areaId == areaId }) return
        if (current.selectedAreaId != areaId) {
            boardCoordinator.onUpstreamModified(RegistrationStepId.MUNICIPALITY_AREA)
        }
        _municipalityState.update {
            it.copy(selectedAreaId = areaId, errorMessage = null)
        }
    }

    fun advanceSelectToAreaIfReady(): Boolean {
        val board = boardCoordinator.boardState.value
        if (board.entrance != RegistrationEntrance.MUNICIPALITY ||
            board.activeStepId != RegistrationStepId.MUNICIPALITY_SELECT
        ) {
            return false
        }
        val national = _nationalCatalogState.value
        val catalogItems = catalogProvider()
        if (national.selectedMunicipality != null) {
            val availability = MunicipalityPackMapping.resolveAvailability(
                national.selectedMunicipality,
                catalogItems,
            )
            return when (availability) {
                is MunicipalityPackAvailability.PackAvailable -> {
                    val muni = _municipalityState.value
                    val alreadyLoaded = muni.selectedCatalog?.municipalityId == availability.packId &&
                        muni.loadedPayload?.municipalityId == availability.packId &&
                        muni.loadedPayload.areas.isNotEmpty()
                    if (alreadyLoaded) {
                        val displayName = muni.selectedCatalog?.displayName ?: national.selectedMunicipality.municipality
                        boardCoordinator.updateSummaryAndAdvance(
                            stepId = RegistrationStepId.MUNICIPALITY_SELECT,
                            summary = "${RegistrationStepId.MUNICIPALITY_SELECT.labelJa}：$displayName",
                        )
                    } else {
                        openMappedSchedulePack(
                            packId = availability.packId,
                            advanceToAreaOnSuccess = true,
                        )
                        true
                    }
                }
                MunicipalityPackAvailability.SourceCatalogOnly -> false
            }
        }
        if (national.selectedPrefecture != null) {
            return false
        }

        val state = _municipalityState.value
        val cat = state.selectedCatalog ?: return false
        val payload = state.loadedPayload ?: return false
        if (!cat.isImportablePack || payload.municipalityId != cat.municipalityId || payload.areas.isEmpty()) {
            return false
        }
        return boardCoordinator.updateSummaryAndAdvance(
            stepId = RegistrationStepId.MUNICIPALITY_SELECT,
            summary = "${RegistrationStepId.MUNICIPALITY_SELECT.labelJa}：${cat.displayName}",
        )
    }

    fun advanceAreaToReview(): Boolean {
        val board = boardCoordinator.boardState.value
        if (board.entrance != RegistrationEntrance.MUNICIPALITY ||
            board.activeStepId != RegistrationStepId.MUNICIPALITY_AREA
        ) {
            return false
        }
        val state = _municipalityState.value
        val cat = state.selectedCatalog ?: return false
        val payload = state.loadedPayload ?: return false
        if (payload.municipalityId != cat.municipalityId) return false
        val area = payload.areas.firstOrNull { it.areaId == state.selectedAreaId } ?: return false
        boardCoordinator.prepareMunicipalityReview(cat, payload, area)
        return true
    }

    fun confirmMunicipalityFromBoard(): Boolean {
        val board = boardCoordinator.boardState.value
        if (board.entrance != RegistrationEntrance.MUNICIPALITY ||
            board.activeStepId != RegistrationStepId.REVIEW
        ) {
            return false
        }
        val state = _municipalityState.value
        val payload = state.loadedPayload ?: return false
        val area = payload.areas.firstOrNull { it.areaId == state.selectedAreaId } ?: return false
        boardCoordinator.confirmMunicipalityAndComplete(payload, state.loadedPackHash, area)
        return true
    }

    fun jumpToCompletedStep(stepId: RegistrationStepId): Boolean {
        cancelPackLoad()
        val jumped = boardCoordinator.jumpToCompletedStep(stepId)
        if (jumped && stepId == RegistrationStepId.MUNICIPALITY_SELECT) {
            _municipalityState.update { it.copy(errorMessage = null) }
            _nationalCatalogState.update { it.copy(selectedMunicipality = null, errorMessage = null) }
        }
        return jumped
    }

    /**
     * Handles Back / "前のステップ" for the Municipality entrance.
     * Returns `true` if handled within the board, or `false` if the caller should close the board.
     */
    fun handleBackAction(): Boolean {
        val board = boardCoordinator.boardState.value
        if (board.entrance != RegistrationEntrance.MUNICIPALITY) {
            return boardCoordinator.stepBackOrNull()
        }
        if (boardCoordinator.extraState.value.isProcessing) {
            return true
        }
        if (board.municipalityRegistered) {
            return false
        }
        return when (board.activeStepId) {
            RegistrationStepId.MUNICIPALITY_SELECT -> {
                val national = _nationalCatalogState.value
                when {
                    national.selectedMunicipality != null -> {
                        clearSelectedSourceMunicipality()
                        true
                    }
                    national.selectedPrefecture != null -> {
                        clearSelectedPrefecture()
                        true
                    }
                    else -> {
                        cancelAllLoads()
                        false
                    }
                }
            }
            RegistrationStepId.MUNICIPALITY_AREA,
            RegistrationStepId.REVIEW -> {
                cancelPackLoad()
                val steppedBack = boardCoordinator.stepBackOrNull()
                if (steppedBack && boardCoordinator.boardState.value.activeStepId == RegistrationStepId.MUNICIPALITY_SELECT) {
                    _nationalCatalogState.update { it.copy(selectedMunicipality = null, errorMessage = null) }
                }
                steppedBack
            }
            else -> boardCoordinator.stepBackOrNull()
        }
    }

    fun applyMunicipalityUpdateCandidate(candidate: RuleUpdateCandidate) {
        scope.launch {
            gateway.applyRuleUpdateCandidate(candidate)
            _municipalityState.update { state ->
                val remaining = state.pendingCandidates.filterNot {
                    it.existingRule.id == candidate.existingRule.id
                }
                state.copy(
                    pendingCandidates = remaining,
                    statusMessage = "「${candidate.existingRule.name}」へ新パック内容を適用しました。",
                )
            }
        }
    }

    fun keepUserModifiedRule(candidate: RuleUpdateCandidate) {
        _municipalityState.update { state ->
            val remaining = state.pendingCandidates.filterNot {
                it.existingRule.id == candidate.existingRule.id
            }
            state.copy(
                pendingCandidates = remaining,
                statusMessage = "「${candidate.existingRule.name}」の手動編集内容を維持しました。",
            )
        }
    }

    fun selectedAreaOrNull(): MunicipalityArea? {
        val state = _municipalityState.value
        return state.loadedPayload?.areas?.firstOrNull { it.areaId == state.selectedAreaId }
    }

    private fun cancelPackLoad() {
        packToken++
        packJob?.cancel()
        packJob = null
        _municipalityState.update { it.copy(isLoadingPack = false) }
    }

    companion object {
        fun evaluateStepGate(
            boardState: RegistrationBoardState,
            extraState: BoardExtraUiState,
            municipalityState: MunicipalityUiState,
            nationalState: NationalCatalogUiState,
            catalogItems: List<MunicipalityCatalogItem>,
        ): MunicipalityStepGate {
            val isCommitting = extraState.isProcessing
            return when (boardState.activeStepId) {
                RegistrationStepId.MUNICIPALITY_SELECT -> {
                    when {
                        nationalState.selectedMunicipality != null -> {
                            val availability = MunicipalityPackMapping.resolveAvailability(
                                nationalState.selectedMunicipality,
                                catalogItems,
                            )
                            val canProceed = availability is MunicipalityPackAvailability.PackAvailable &&
                                !municipalityState.isLoadingPack &&
                                !municipalityState.isLoadingCatalog &&
                                !isCommitting
                            MunicipalityStepGate(
                                backLabel = "前の一覧",
                                nextLabel = if (availability is MunicipalityPackAvailability.PackAvailable) {
                                    "地区を選ぶへ"
                                } else {
                                    "未対応自治体"
                                },
                                nextEnabled = canProceed,
                                backEnabled = !isCommitting,
                            )
                        }
                        nationalState.selectedPrefecture != null -> {
                            MunicipalityStepGate(
                                backLabel = "前の一覧",
                                nextLabel = "地区を選ぶへ",
                                nextEnabled = false,
                                backEnabled = !isCommitting,
                            )
                        }
                        else -> {
                            val cat = municipalityState.selectedCatalog
                            val payload = municipalityState.loadedPayload
                            val packReady = cat != null &&
                                cat.isImportablePack &&
                                payload != null &&
                                payload.municipalityId == cat.municipalityId &&
                                payload.areas.isNotEmpty()
                            MunicipalityStepGate(
                                backLabel = "ホームへ",
                                nextLabel = "地区を選ぶへ",
                                nextEnabled = packReady &&
                                    !municipalityState.isLoadingPack &&
                                    !municipalityState.isLoadingCatalog &&
                                    !isCommitting,
                                backEnabled = !isCommitting,
                            )
                        }
                    }
                }
                RegistrationStepId.MUNICIPALITY_AREA -> {
                    val cat = municipalityState.selectedCatalog
                    val payload = municipalityState.loadedPayload
                    val validPack = cat != null &&
                        payload != null &&
                        payload.municipalityId == cat.municipalityId
                    val selectedArea = payload?.areas?.firstOrNull {
                        it.areaId == municipalityState.selectedAreaId
                    }
                    MunicipalityStepGate(
                        backLabel = "前のステップ",
                        nextLabel = "確かめるへ",
                        nextEnabled = validPack &&
                            selectedArea != null &&
                            !municipalityState.isLoadingPack &&
                            !isCommitting,
                        backEnabled = !isCommitting,
                    )
                }
                RegistrationStepId.REVIEW -> {
                    val payload = municipalityState.loadedPayload
                    val selectedArea = payload?.areas?.firstOrNull {
                        it.areaId == municipalityState.selectedAreaId
                    }
                    val plan = extraState.previewPlan
                    val planMatches = plan != null &&
                        payload != null &&
                        selectedArea != null &&
                        plan.municipalityId == payload.municipalityId &&
                        plan.areaId == selectedArea.areaId
                    val hasRegistrableRules = selectedArea?.rules?.any {
                        it.isRegistrableConfirmedRule
                    } == true
                    MunicipalityStepGate(
                        backLabel = "前のステップ",
                        nextLabel = if (hasRegistrableRules) "この地区を登録" else "登録対象なし",
                        nextEnabled = planMatches &&
                            hasRegistrableRules &&
                            !isCommitting &&
                            !boardState.municipalityRegistered,
                        backEnabled = !isCommitting && !boardState.municipalityRegistered,
                    )
                }
                RegistrationStepId.REGISTER -> {
                    MunicipalityStepGate(
                        backLabel = "とじる",
                        nextLabel = "ホームへ戻る",
                        nextEnabled = !isCommitting,
                        backEnabled = !isCommitting,
                        showFooter = true,
                    )
                }
                else -> {
                    MunicipalityStepGate(
                        backLabel = "戻る",
                        nextLabel = "次へ",
                        nextEnabled = false,
                        backEnabled = !isCommitting,
                    )
                }
            }
        }
    }
}
