package app.homepaper.prototype.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton

private data class TutorialStep(
    val title: String,
    val summary: String,
    val highlights: List<Pair<ImageVector, String>>,
)

private val TUTORIAL_STEPS = listOf(
    TutorialStep(
        title = "固定の台紙に沿って迷わず登録",
        summary = "手順全体が最初から順番に並んだ「登録の台紙」を、今のステップだけ開いて進みます。",
        highlights = listOf(
            Icons.Default.LinearScale to "終わった手順は1行にたたまれ、タップすればいつでも前へ戻れます",
            Icons.Default.CheckCircle to "まだ先の手順は順番通りに待機し、今のマスだけが広く開きます",
        ),
    ),
    TutorialStep(
        title = "3つの入口から好きな方法を選択",
        summary = "紙のプリント・手書きメモ・公式自治体データのどれでも同じ流れで確認できます。",
        highlights = listOf(
            Icons.Default.CameraAlt to "撮る：1.撮る → 2.読み取り → 3.確かめる → 4.登録",
            Icons.Default.EditNote to "テキストで書く：1.書く → 2.確かめる → 3.登録",
            Icons.Default.LocationCity to "自治体データ：1.自治体 → 2.地区 → 3.確かめる → 4.登録",
        ),
    ),
    TutorialStep(
        title = "確かめ・通知・見た目も自分仕様に",
        summary = "「要確認」を自分の目で解消してから登録でき、テーマ色と表示モードも選べます。",
        highlights = listOf(
            Icons.Default.NotificationsActive to "通知は登録ステップの中で必要な時だけ静かに案内します",
            Icons.Default.Palette to "設定画面からテーマ色（4種類）とライト/ダーク表示を切り替えられます",
        ),
    ),
)

/**
 * Short, skippable 3-step onboarding tutorial with sharp borderless styling.
 */
@Composable
fun OnboardingTutorialScreen(
    onFinish: () -> Unit,
) {
    var currentStepIndex by remember { mutableIntStateOf(0) }
    val step = TUTORIAL_STEPS[currentStepIndex]
    val isLastStep = currentStepIndex == TUTORIAL_STEPS.lastIndex

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "使い方ガイド (${currentStepIndex + 1}/${TUTORIAL_STEPS.size})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SharpTextLink(
                text = "スキップ",
                onClick = onFinish,
                modifier = Modifier.testTag("tutorial_skip_button"),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                Icon(
                    imageVector = step.highlights.first().first,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(32.dp),
                )
            }

            Text(
                text = step.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )

            Text(
                text = step.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            SharpBlock(
                color = MaterialTheme.colorScheme.surface,
                padding = PaddingValues(16.dp),
            ) {
                step.highlights.forEach { (icon, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RectangleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TUTORIAL_STEPS.indices.forEach { idx ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .background(
                                    if (idx <= currentStepIndex) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (currentStepIndex > 0) {
                        SharpTonalButton(
                            text = "戻る",
                            onClick = { currentStepIndex -= 1 },
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tutorial_prev_button"),
                        )
                    }
                    SharpPrimaryButton(
                        text = if (isLastStep) "はじめる" else "次へ",
                        onClick = {
                            if (isLastStep) onFinish() else currentStepIndex += 1
                        },
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag(if (isLastStep) "tutorial_start_button" else "tutorial_next_button"),
                    )
                }
            }
        }
    }
}
