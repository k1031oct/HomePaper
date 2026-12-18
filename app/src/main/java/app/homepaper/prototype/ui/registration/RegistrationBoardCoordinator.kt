package app.homepaper.prototype.ui.registration

import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.repository.RegistrationBoardGateway
import app.homepaper.prototype.domain.municipality.MunicipalityArea
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackPayload
import app.homepaper.prototype.domain.municipality.MunicipalityUpdatePlan
import app.homepaper.prototype.domain.registration.MunicipalityConflictChoice
import app.homepaper.prototype.domain.registration.RegistrationBoardState
import app.homepaper.prototype.domain.registration.RegistrationEntrance
import app.homepaper.prototype.domain.registration.RegistrationStepId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BoardCompletionSummary(
    val title: String,
    val detailLines: List<String>,
    val hasScheduleRules: Boolean,
)

data class BoardExtraUiState(
    val isProcessing: Boolean = false,
    val errorMessage: String? = null,
    val previewPlan: MunicipalityUpdatePlan? = null,
    val completionSummary: BoardCompletionSummary? = null,
    val notificationPromptAnsweredLater: Boolean = false,
)

/**
 * Coordinates the single shared fixed registration board across all 3 entrances
 * ("撮る", "テキストで書く", "自治体データ") while delegating storage/parsing to [RegistrationBoardGateway].
 *
 * Guarantees:
 * - Step transitions are strictly guarded by the expected source step via [RegistrationBoardState.advanceFrom].
 * - Stale async jobs are cancelled and ignored via monotonic generation counters when stepping back,
 *   jumping to an earlier step, modifying upstream inputs, or switching entrances.
 * - Double-taps while an async step transition or commit is in flight cannot trigger duplicate advances.
 */
class RegistrationBoardCoordinator(
    private val scope: CoroutineScope,
    private val repository: RegistrationBoardGateway,
) {
    private val _boardState = MutableStateFlow(
        RegistrationBoardState(entrance = RegistrationEntrance.CAPTURE)
    )
    val boardState: StateFlow<RegistrationBoardState> = _boardState.asStateFlow()

    private val _extraState = MutableStateFlow(BoardExtraUiState())
    val extraState: StateFlow<BoardExtraUiState> = _extraState.asStateFlow()

    private var activeOperationJob: Job? = null
    private var operationGeneration: Long = 0L

    fun openEntrance(entrance: RegistrationEntrance) {
        cancelPendingOperations()
        val prevDocId = _boardState.value.activeDraftDocId
        val wasConfirmed = _boardState.value.draftConfirmed
        if (prevDocId != null && !wasConfirmed) {
            deleteUnconfirmedDraftAsync(prevDocId)
        }
        _boardState.value = RegistrationBoardState(entrance = entrance)
        _extraState.value = BoardExtraUiState()
    }

    fun cancelPendingOperations() {
        operationGeneration++
        activeOperationJob?.cancel()
        activeOperationJob = null
        _extraState.update { it.copy(isProcessing = false) }
    }

    fun jumpToCompletedStep(stepId: RegistrationStepId): Boolean {
        val current = _boardState.value
        val jumped = current.jumpToCompletedStep(stepId)
        if (jumped == current) return false
        cancelPendingOperations()
        _extraState.update { it.copy(errorMessage = null) }
        _boardState.value = jumped
        return true
    }

    fun stepBackOrNull(): Boolean {
        val prev = _boardState.value.stepBack() ?: return false
        cancelPendingOperations()
        _extraState.update { it.copy(errorMessage = null) }
        _boardState.value = prev
        return true
    }

    fun updateSummaryAndAdvance(stepId: RegistrationStepId, summary: String): Boolean {
        val current = _boardState.value
        if (current.activeStepId != stepId) return false
        _extraState.update { it.copy(errorMessage = null) }
        _boardState.update { state ->
            if (state.activeStepId != stepId) {
                state
            } else {
                state.withSummary(stepId, summary).advanceFrom(stepId)
            }
        }
        return true
    }

    fun onUpstreamModified(stepId: RegistrationStepId) {
        cancelPendingOperations()
        val current = _boardState.value
        val staleDocId = current.activeDraftDocId
        val invalidated = current.invalidateDownstreamFrom(stepId)
        if (staleDocId != null && invalidated.activeDraftDocId == null && !current.draftConfirmed) {
            deleteUnconfirmedDraftAsync(staleDocId)
        }
        _boardState.value = invalidated
        _extraState.update {
            it.copy(
                isProcessing = false,
                errorMessage = null,
                previewPlan = if (stepId == RegistrationStepId.MUNICIPALITY_SELECT ||
                    stepId == RegistrationStepId.MUNICIPALITY_AREA
                ) {
                    null
                } else {
                    it.previewPlan
                },
                completionSummary = null,
            )
        }
    }

    fun attachDraftAndAdvanceToReview(
        sourceStep: RegistrationStepId,
        sourceSummary: String,
        docId: Long,
    ): Boolean {
        val current = _boardState.value
        if (current.activeStepId != sourceStep) {
            // Stale async draft created after user already navigated away or stepped back: clean up.
            deleteUnconfirmedDraftAsync(docId)
            return false
        }
        val oldDocId = current.activeDraftDocId
        if (oldDocId != null && oldDocId != docId && !current.draftConfirmed) {
            deleteUnconfirmedDraftAsync(oldDocId)
        }
        _extraState.update { it.copy(isProcessing = false, errorMessage = null) }
        _boardState.update { state ->
            if (state.activeStepId != sourceStep) {
                state
            } else {
                state.withSummary(sourceStep, sourceSummary)
                    .copy(activeDraftDocId = docId, draftConfirmed = false)
                    .advanceFrom(sourceStep)
            }
        }
        return true
    }

    fun prepareMunicipalityReview(
        catalogItem: MunicipalityCatalogItem,
        payload: MunicipalityPackPayload,
        area: MunicipalityArea,
    ) {
        val current = _boardState.value
        if (current.entrance != RegistrationEntrance.MUNICIPALITY ||
            current.activeStepId != RegistrationStepId.MUNICIPALITY_AREA
        ) {
            return
        }
        if (payload.municipalityId != catalogItem.municipalityId) {
            _extraState.update {
                it.copy(errorMessage = "選択中の自治体とパック内容が一致しません。自治体を選び直してください。")
            }
            return
        }
        if (_extraState.value.isProcessing) return

        val token = ++operationGeneration
        activeOperationJob?.cancel()
        activeOperationJob = scope.launch {
            _extraState.update { it.copy(isProcessing = true, errorMessage = null) }
            try {
                val plan = repository.previewMunicipalityUpdatePlan(payload = payload, area = area)
                if (token != operationGeneration ||
                    _boardState.value.activeStepId != RegistrationStepId.MUNICIPALITY_AREA
                ) {
                    return@launch
                }
                val defaultChoices = plan.userModifiedCandidates.associate {
                    it.existingRule.id to MunicipalityConflictChoice.KEEP_USER_EDIT
                }
                _boardState.update { state ->
                    if (state.activeStepId != RegistrationStepId.MUNICIPALITY_AREA) {
                        state
                    } else {
                        state.withSummary(
                            RegistrationStepId.MUNICIPALITY_SELECT,
                            "${RegistrationStepId.MUNICIPALITY_SELECT.labelJa}：${catalogItem.displayName}",
                        )
                            .withSummary(
                                RegistrationStepId.MUNICIPALITY_AREA,
                                "${RegistrationStepId.MUNICIPALITY_AREA.labelJa}：${area.areaName}",
                            )
                            .copy(
                                municipalityConflictChoices = defaultChoices,
                                municipalityRegistered = false,
                            )
                            .advanceFrom(RegistrationStepId.MUNICIPALITY_AREA)
                    }
                }
                _extraState.update {
                    it.copy(isProcessing = false, previewPlan = plan, errorMessage = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != operationGeneration) return@launch
                _extraState.update {
                    it.copy(
                        isProcessing = false,
                        errorMessage = "確認情報の作成に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
                    )
                }
            }
        }
    }

    fun setConflictChoice(ruleId: Long, choice: MunicipalityConflictChoice) {
        if (_boardState.value.municipalityRegistered) return
        _boardState.update { state ->
            state.copy(municipalityConflictChoices = state.municipalityConflictChoices + (ruleId to choice))
        }
    }

    fun confirmDraftAndComplete(
        docId: Long,
        docTitle: String,
        ruleCount: Int,
        factCount: Int,
        contactCount: Int,
        exceptionCount: Int = 0,
    ) {
        val current = _boardState.value
        if (current.activeStepId != RegistrationStepId.REVIEW || current.draftConfirmed) return
        if (_extraState.value.isProcessing) return

        val token = ++operationGeneration
        activeOperationJob?.cancel()
        activeOperationJob = scope.launch {
            _extraState.update { it.copy(isProcessing = true, errorMessage = null) }
            try {
                repository.confirmDocument(docId)
                if (token != operationGeneration ||
                    _boardState.value.activeStepId != RegistrationStepId.REVIEW
                ) {
                    return@launch
                }
                val stepSummaryDetail = buildList {
                    add("予定$ruleCount")
                    if (exceptionCount > 0) add("休止振替$exceptionCount")
                    add("メモ$factCount")
                    add("連絡$contactCount")
                }.joinToString("・")
                val completionCounts = if (exceptionCount > 0) {
                    "予定 $ruleCount 件・休止/振替 $exceptionCount 件・情報メモ $factCount 件・連絡先 $contactCount 件を端末内に保存しました。"
                } else {
                    "予定 $ruleCount 件・情報メモ $factCount 件・連絡先 $contactCount 件を端末内に保存しました。"
                }
                _boardState.update { state ->
                    if (state.activeStepId != RegistrationStepId.REVIEW) {
                        state
                    } else {
                        state.withSummary(
                            RegistrationStepId.REVIEW,
                            "${RegistrationStepId.REVIEW.labelJa}：$stepSummaryDetail",
                        )
                            .copy(draftConfirmed = true)
                            .advanceFrom(RegistrationStepId.REVIEW)
                    }
                }
                _extraState.update {
                    it.copy(
                        isProcessing = false,
                        completionSummary = BoardCompletionSummary(
                            title = "「${docTitle.ifBlank { "書類" }}」を登録しました",
                            detailLines = listOf(
                                completionCounts,
                                "ホーム画面・ウィジェット・リマインダーへすぐ反映されます。",
                            ),
                            hasScheduleRules = ruleCount > 0 || exceptionCount > 0,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != operationGeneration) return@launch
                _extraState.update {
                    it.copy(
                        isProcessing = false,
                        errorMessage = "登録の確定に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
                    )
                }
            }
        }
    }

    fun confirmMunicipalityAndComplete(
        payload: MunicipalityPackPayload,
        packHash: String,
        area: MunicipalityArea,
    ) {
        val current = _boardState.value
        if (current.entrance != RegistrationEntrance.MUNICIPALITY ||
            current.activeStepId != RegistrationStepId.REVIEW ||
            current.municipalityRegistered
        ) {
            return
        }
        val previewPlan = _extraState.value.previewPlan
        if (previewPlan == null ||
            previewPlan.municipalityId != payload.municipalityId ||
            previewPlan.areaId != area.areaId
        ) {
            _extraState.update {
                it.copy(errorMessage = "確認情報と選択中の地区が一致していません。前のステップからやり直してください。")
            }
            return
        }
        val registrableCount = area.rules.count { it.isRegistrableConfirmedRule }
        if (registrableCount == 0) {
            _extraState.update {
                it.copy(errorMessage = "この地区には登録できる収集ルールが含まれていないため登録できません。")
            }
            return
        }
        if (_extraState.value.isProcessing) return

        val choices = current.municipalityConflictChoices
        val applyIncomingIds = choices.filterValues { it == MunicipalityConflictChoice.APPLY_INCOMING }.keys
        val token = ++operationGeneration
        activeOperationJob?.cancel()
        activeOperationJob = scope.launch {
            _extraState.update { it.copy(isProcessing = true, errorMessage = null) }
            try {
                val plan = repository.registerOrUpdateMunicipalityArea(
                    payload = payload,
                    packHash = packHash,
                    area = area,
                    applyIncomingConflictRuleIds = applyIncomingIds,
                )
                if (token != operationGeneration ||
                    _boardState.value.activeStepId != RegistrationStepId.REVIEW
                ) {
                    return@launch
                }
                val inserted = plan.autoInsertRules.size
                val updated = plan.autoUpdateRules.size + applyIncomingIds.size
                val details = buildList {
                    add("新規 $inserted 件・更新 $updated 件の収集ルールを登録しました。")
                    if (plan.preservedNonMunicipalityCount > 0) {
                        add("OCR・手入力ルール ${plan.preservedNonMunicipalityCount} 件はそのまま保護しました。")
                    }
                    if (plan.userModifiedCandidates.isNotEmpty()) {
                        add("手動編集済みの ${plan.userModifiedCandidates.size} 件は現在の設定を維持しました。")
                    }
                }
                _boardState.update { state ->
                    if (state.activeStepId != RegistrationStepId.REVIEW) {
                        state
                    } else {
                        state.withSummary(
                            RegistrationStepId.REVIEW,
                            "${RegistrationStepId.REVIEW.labelJa}：${area.areaName}",
                        )
                            .copy(municipalityRegistered = true)
                            .advanceFrom(RegistrationStepId.REVIEW)
                    }
                }
                _extraState.update {
                    it.copy(
                        isProcessing = false,
                        previewPlan = plan,
                        errorMessage = null,
                        completionSummary = BoardCompletionSummary(
                            title = "「${payload.displayName} / ${area.areaName}」を登録しました",
                            detailLines = details,
                            hasScheduleRules = true,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != operationGeneration) return@launch
                _extraState.update {
                    it.copy(
                        isProcessing = false,
                        errorMessage = "自治体ルールの登録に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
                    )
                }
            }
        }
    }

    fun markNotificationLaterClicked() {
        _extraState.update { it.copy(notificationPromptAnsweredLater = true) }
    }

    fun clearActiveUnconfirmedDraftIfNeeded() {
        cancelPendingOperations()
        val current = _boardState.value
        val docId = current.activeDraftDocId
        if (docId != null && !current.draftConfirmed) {
            deleteUnconfirmedDraftAsync(docId)
        }
    }

    private fun deleteUnconfirmedDraftAsync(docId: Long) {
        scope.launch {
            val doc: DocumentEntity = repository.getDocumentOnce(docId) ?: return@launch
            if (!doc.isConfirmed) {
                repository.deleteDocument(doc)
            }
        }
    }
}
