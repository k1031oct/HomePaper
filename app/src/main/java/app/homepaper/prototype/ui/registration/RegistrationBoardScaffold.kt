package app.homepaper.prototype.ui.registration

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.domain.registration.BoardStepCell
import app.homepaper.prototype.domain.registration.RegistrationStepId
import app.homepaper.prototype.domain.registration.StepVisualState
import app.homepaper.prototype.ui.components.SharpFeedbackBlock
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTonalButton

/**
 * Single shared fixed registration board shell ("登録の台紙＝すごろく").
 *
 * Structural guarantees:
 * - All steps are rendered top-to-bottom in their fixed order; the board NEVER scrolls as a whole.
 * - Completed steps stay collapsed at the top as a crisp 1-line summary (clickable to move token back).
 * - Only the active step opens and occupies `Modifier.weight(1f)` (only its internal body scrolls).
 * - Upcoming steps stay at the bottom showing title only in a muted non-interactive surface.
 * - The bottom navigation bar (Back / Next-or-Register) remains pinned in identical geometry across every step.
 */
@Composable
fun RegistrationBoardScaffold(
    headerTitle: String,
    cells: List<BoardStepCell>,
    backButtonLabel: String,
    nextButtonLabel: String,
    nextEnabled: Boolean,
    backEnabled: Boolean = true,
    isProcessing: Boolean = false,
    boardErrorMessage: String? = null,
    onCloseBoard: () -> Unit,
    onStepTap: (RegistrationStepId) -> Unit,
    onBackClick: () -> Unit,
    onNextClick: () -> Unit,
    activeStepContent: @Composable ColumnScope.(RegistrationStepId) -> Unit,
) {
    BackHandler(enabled = backEnabled) { onBackClick() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Minimal sharp header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = headerTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp),
            )
            IconButton(
                onClick = onCloseBoard,
                modifier = Modifier.testTag("registration_board_close_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "登録を閉じる",
                )
            }
        }

        // Fixed board stack: never scrolls as a whole, only the ACTIVE cell expands via weight(1f).
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            cells.forEach { cell ->
                when (cell.visualState) {
                    StepVisualState.COMPLETED -> {
                        CompletedBoardCell(
                            cell = cell,
                            onClick = { onStepTap(cell.id) },
                        )
                    }

                    StepVisualState.ACTIVE -> {
                        ActiveBoardCell(
                            cell = cell,
                            isProcessing = isProcessing,
                            boardErrorMessage = boardErrorMessage,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            content = { activeStepContent(cell.id) },
                        )
                    }

                    StepVisualState.UPCOMING -> {
                        UpcomingBoardCell(cell = cell)
                    }
                }
            }
        }

        // Fixed bottom action bar — identical position and geometry throughout all steps
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RectangleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SharpTonalButton(
                    text = backButtonLabel,
                    onClick = onBackClick,
                    enabled = backEnabled,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("registration_board_back_button"),
                )
                SharpPrimaryButton(
                    text = nextButtonLabel,
                    onClick = onNextClick,
                    enabled = nextEnabled,
                    modifier = Modifier
                        .weight(1.35f)
                        .testTag("registration_board_next_button"),
                )
            }
        }
    }
}

@Composable
private fun CompletedBoardCell(
    cell: BoardStepCell,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RectangleShape,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (cell.canTap) Modifier.clickable(onClick = onClick) else Modifier)
            .testTag("board_step_${cell.id.name.lowercase()}_completed"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .background(MaterialTheme.colorScheme.primary),
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "完了",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = cell.summaryLine,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (cell.canTap) {
                Text(
                    text = "直す",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun ActiveBoardCell(
    cell: BoardStepCell,
    isProcessing: Boolean,
    boardErrorMessage: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val headerBg by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.primary,
        animationSpec = tween(durationMillis = 180),
        label = "active_token_header_bg",
    )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RectangleShape,
        modifier = modifier.testTag("board_step_${cell.id.name.lowercase()}_active"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Active token ("コマ") bar anchored to top of the open step cell
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerBg)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "現在のステップ",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = cell.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "いまここ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (isProcessing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("registration_board_processing_indicator"),
                )
            }

            if (!boardErrorMessage.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("registration_board_error_banner"),
                ) {
                    SharpFeedbackBlock(
                        text = boardErrorMessage,
                        isError = true,
                    )
                }
            }

            // Inner scrollable area provided by the active step view
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                content = content,
            )
        }
    }
}

@Composable
private fun UpcomingBoardCell(
    cell: BoardStepCell,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RectangleShape,
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .testTag("board_step_${cell.id.name.lowercase()}_upcoming"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = cell.title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
