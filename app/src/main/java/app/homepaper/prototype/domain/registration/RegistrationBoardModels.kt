package app.homepaper.prototype.domain.registration

enum class RegistrationEntrance(
    val routeArg: String,
    val titleJa: String,
) {
    CAPTURE(routeArg = "capture", titleJa = "書類を撮って登録"),
    TEXT_INPUT(routeArg = "text_input", titleJa = "テキストで書いて登録"),
    MUNICIPALITY(routeArg = "municipality", titleJa = "自治体データから登録");

    val steps: List<RegistrationStepId>
        get() = when (this) {
            CAPTURE -> listOf(
                RegistrationStepId.CAPTURE_SOURCE,
                RegistrationStepId.CAPTURE_READ,
                RegistrationStepId.REVIEW,
                RegistrationStepId.REGISTER,
            )
            TEXT_INPUT -> listOf(
                RegistrationStepId.TEXT_WRITE,
                RegistrationStepId.REVIEW,
                RegistrationStepId.REGISTER,
            )
            MUNICIPALITY -> listOf(
                RegistrationStepId.MUNICIPALITY_SELECT,
                RegistrationStepId.MUNICIPALITY_AREA,
                RegistrationStepId.REVIEW,
                RegistrationStepId.REGISTER,
            )
        }

    companion object {
        fun fromRouteArgOrNull(arg: String?): RegistrationEntrance? =
            entries.firstOrNull { it.routeArg == arg }
    }
}

enum class RegistrationStepId(val labelJa: String) {
    CAPTURE_SOURCE("撮る"),
    CAPTURE_READ("読み取り"),
    TEXT_WRITE("書く"),
    MUNICIPALITY_SELECT("自治体"),
    MUNICIPALITY_AREA("地区"),
    REVIEW("確かめる"),
    REGISTER("登録"),
}

enum class StepVisualState {
    COMPLETED,
    ACTIVE,
    UPCOMING,
}

data class BoardStepCell(
    val index: Int,
    val id: RegistrationStepId,
    val title: String,
    val visualState: StepVisualState,
    val summaryLine: String,
    val canTap: Boolean,
)

data class ReviewGateResult(
    val unreviewedCount: Int,
    val canRegister: Boolean,
    val blockerMessage: String?,
)

enum class MunicipalityConflictChoice {
    APPLY_INCOMING,
    KEEP_USER_EDIT,
}

/**
 * Pure state engine for the single shared fixed registration board ("登録の台紙").
 * - Step sequence is strictly fixed by [entrance] and never reordered or scrolled as a whole.
 * - Completed steps collapse to a 1-line summary and remain tappable to move the active token back.
 * - Only the active step expands for interaction.
 * - Upcoming steps show title only and are strictly non-tappable.
 */
data class RegistrationBoardState(
    val entrance: RegistrationEntrance,
    val activeStepIndex: Int = 0,
    val stepSummaries: Map<RegistrationStepId, String> = emptyMap(),
    val activeDraftDocId: Long? = null,
    val draftConfirmed: Boolean = false,
    val municipalityRegistered: Boolean = false,
    val municipalityConflictChoices: Map<Long, MunicipalityConflictChoice> = emptyMap(),
) {
    val steps: List<RegistrationStepId>
        get() = entrance.steps

    val activeStepId: RegistrationStepId
        get() = steps[activeStepIndex.coerceIn(0, steps.lastIndex)]

    fun cells(): List<BoardStepCell> {
        val current = activeStepIndex.coerceIn(0, steps.lastIndex)
        return steps.mapIndexed { idx, id ->
            val state = when {
                idx < current -> StepVisualState.COMPLETED
                idx == current -> StepVisualState.ACTIVE
                else -> StepVisualState.UPCOMING
            }
            val summary = if (state == StepVisualState.COMPLETED) {
                stepSummaries[id]?.takeIf { it.isNotBlank() } ?: "${id.labelJa}：完了"
            } else {
                ""
            }
            BoardStepCell(
                index = idx,
                id = id,
                title = "${idx + 1}. ${id.labelJa}",
                visualState = state,
                summaryLine = summary,
                canTap = state == StepVisualState.COMPLETED && !draftConfirmed && !municipalityRegistered,
            )
        }
    }

    fun jumpToCompletedStep(stepId: RegistrationStepId): RegistrationBoardState {
        val idx = steps.indexOf(stepId)
        val current = activeStepIndex.coerceIn(0, steps.lastIndex)
        if (idx < 0 || idx >= current) return this
        if (draftConfirmed || municipalityRegistered) return this
        return copy(activeStepIndex = idx)
    }

    fun advance(): RegistrationBoardState {
        val next = (activeStepIndex + 1).coerceAtMost(steps.lastIndex)
        return copy(activeStepIndex = next)
    }

    /**
     * Advances strictly from [expectedStepId] to the next step on the fixed board.
     * Prevents stale async callbacks or double-taps from skipping an unintended step.
     */
    fun advanceFrom(expectedStepId: RegistrationStepId): RegistrationBoardState {
        if (activeStepId != expectedStepId) return this
        return advance()
    }

    fun stepBack(): RegistrationBoardState? {
        if (draftConfirmed || municipalityRegistered) return null
        val current = activeStepIndex.coerceIn(0, steps.lastIndex)
        if (current <= 0) return null
        return copy(activeStepIndex = current - 1)
    }

    fun withSummary(stepId: RegistrationStepId, summary: String): RegistrationBoardState =
        copy(stepSummaries = stepSummaries + (stepId to summary))

    /**
     * When returning to an upstream step and modifying its input, downstream confirmations/drafts
     * are explicitly invalidated so stale extracted items cannot be registered silently.
     */
    fun invalidateDownstreamFrom(stepId: RegistrationStepId): RegistrationBoardState {
        val idx = steps.indexOf(stepId)
        if (idx < 0) return this
        val downstreamIds = steps.drop(idx + 1).toSet()
        val prunedSummaries = stepSummaries.filterKeys { it !in downstreamIds }
        return when (stepId) {
            RegistrationStepId.CAPTURE_SOURCE -> copy(
                stepSummaries = prunedSummaries,
                activeDraftDocId = null,
                draftConfirmed = false,
            )
            RegistrationStepId.CAPTURE_READ,
            RegistrationStepId.TEXT_WRITE -> copy(
                stepSummaries = prunedSummaries,
                activeDraftDocId = null,
                draftConfirmed = false,
            )
            RegistrationStepId.MUNICIPALITY_SELECT -> copy(
                stepSummaries = prunedSummaries,
                municipalityRegistered = false,
                municipalityConflictChoices = emptyMap(),
            )
            RegistrationStepId.MUNICIPALITY_AREA -> copy(
                stepSummaries = prunedSummaries,
                municipalityRegistered = false,
                municipalityConflictChoices = emptyMap(),
            )
            RegistrationStepId.REVIEW -> copy(
                stepSummaries = prunedSummaries,
                draftConfirmed = false,
                municipalityRegistered = false,
            )
            RegistrationStepId.REGISTER -> this
        }
    }

    companion object {
        fun evaluateReviewGate(
            hasDocument: Boolean,
            unreviewedRuleCount: Int,
            unreviewedFactCount: Int,
            unreviewedContactCount: Int,
            unreviewedExceptionCount: Int = 0,
        ): ReviewGateResult {
            if (!hasDocument) {
                return ReviewGateResult(
                    unreviewedCount = 0,
                    canRegister = false,
                    blockerMessage = "確認対象の下書きがまだ準備できていません。前のステップからやり直してください。",
                )
            }
            val totalUnreviewed = unreviewedRuleCount + unreviewedFactCount + unreviewedContactCount + unreviewedExceptionCount
            return if (totalUnreviewed > 0) {
                ReviewGateResult(
                    unreviewedCount = totalUnreviewed,
                    canRegister = false,
                    blockerMessage = "要確認が ${totalUnreviewed} 件残っているため登録できません。各カードの「採用」「修正」「削除」で解消してください。",
                )
            } else {
                ReviewGateResult(
                    unreviewedCount = 0,
                    canRegister = true,
                    blockerMessage = null,
                )
            }
        }
    }
}
