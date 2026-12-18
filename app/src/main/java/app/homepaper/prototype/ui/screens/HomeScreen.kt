package app.homepaper.prototype.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Recycling
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.homepaper.prototype.data.guide.GuideScreenKeys
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.RuleOccurrence
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.InlineFirstVisitGuide
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpDialog
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton
import app.homepaper.prototype.widget.HomePaperWidgetUpdater

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomePaperViewModel,
    onNavigateCapture: () -> Unit,
    onNavigateTextInput: () -> Unit,
    onNavigateMunicipality: () -> Unit,
    onNavigateReview: (Long) -> Unit,
    onNavigateRules: () -> Unit,
    onNavigateSettings: () -> Unit,
    onOpenTutorial: () -> Unit,
) {
    val summary by viewModel.homeSummary.collectAsStateWithLifecycle()
    val guideState by viewModel.guideState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showWidgetGuideDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "HomePaper",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = summary.today.formatJapanese(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenTutorial,
                        modifier = Modifier.testTag("home_open_tutorial_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = "使い方ガイドを開く",
                        )
                    }
                    IconButton(
                        onClick = onNavigateSettings,
                        modifier = Modifier.testTag("open_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "設定を開く",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (guideState.shouldShowGuide(GuideScreenKeys.HOME)) {
                item {
                    InlineFirstVisitGuide(
                        text = "今日・次の予定をここで確認できます。下の3つの入口から同じ台紙で登録できます。",
                        onDismiss = { viewModel.dismissScreenGuide(GuideScreenKeys.HOME) },
                        testTag = "guide_home",
                    )
                }
            }

            if (summary.unconfirmedCount > 0 && summary.latestUnconfirmedDocId != null) {
                item {
                    SharpBlock(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        padding = PaddingValues(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PendingActions,
                                    contentDescription = "確認待ちの登録内容",
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "確認待ちが ${summary.unconfirmedCount} 件あります",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "確かめて登録すると通知・ホームへ反映されます",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            SharpTextLink(
                                text = "確かめる →",
                                onClick = { onNavigateReview(summary.latestUnconfirmedDocId!!) },
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.testTag("home_open_unconfirmed_button"),
                            )
                        }
                    }
                }
            }

            item {
                TodayGarbageHeroBlock(
                    todayGarbage = summary.todayGarbage,
                    tomorrowGarbage = summary.tomorrowGarbage,
                    nextGarbage = summary.nextGarbage,
                    hasAnyData = summary.hasAnyConfirmedData,
                )
            }

            item {
                RegistrationEntryBlock(
                    isEmptyState = !summary.hasAnyConfirmedData,
                    onNavigateCapture = onNavigateCapture,
                    onNavigateTextInput = onNavigateTextInput,
                    onNavigateMunicipality = onNavigateMunicipality,
                )
            }

            if (summary.hasAnyConfirmedData) {
                item {
                    TomorrowAndNextBlock(
                        tomorrowGarbage = summary.tomorrowGarbage,
                        nextGarbage = summary.nextGarbage,
                        onOpenRules = onNavigateRules,
                    )
                }
            }

            if (summary.upcomingDeadlines.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "直近の期限・予定",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        SharpTextLink(
                            text = "予定一覧へ →",
                            onClick = onNavigateRules,
                        )
                    }
                }
                items(summary.upcomingDeadlines.take(6), key = { it.rule.id }) { occ ->
                    DeadlineRowBlock(occurrence = occ, onClick = onNavigateRules)
                }
            }

            if (summary.hasAnyConfirmedData) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        SharpTextLink(
                            text = "ホーム画面にウィジェットを追加 →",
                            onClick = {
                                val pinned = HomePaperWidgetUpdater.requestPinWidget(context)
                                if (!pinned) showWidgetGuideDialog = true
                            },
                            modifier = Modifier.testTag("home_pin_widget_button"),
                        )
                    }
                }
            }
        }
    }

    if (showWidgetGuideDialog) {
        SharpDialog(
            onDismissRequest = { showWidgetGuideDialog = false },
            title = "ウィジェットの追加方法",
            buttons = {
                SharpTonalButton(text = "閉じる", onClick = { showWidgetGuideDialog = false })
            },
        ) {
            Text(
                text = "ホーム画面の空いている場所を長押し →「ウィジェット」→「HomePaper 今日の予定」を選んで配置してください。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun RegistrationEntryBlock(
    isEmptyState: Boolean,
    onNavigateCapture: () -> Unit,
    onNavigateTextInput: () -> Unit,
    onNavigateMunicipality: () -> Unit,
) {
    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(16.dp),
        modifier = Modifier.testTag("home_registration_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (isEmptyState) "まずは登録してみましょう" else "登録する",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "どの方法でも、決まった手順の台紙に沿って確かめてから登録できます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RegistrationTileButton(
                icon = Icons.Default.CameraAlt,
                label = "撮る",
                sublabel = "紙から読取",
                onClick = onNavigateCapture,
                testTag = "home_register_capture_button",
                modifier = Modifier.weight(1f),
            )
            RegistrationTileButton(
                icon = Icons.Default.EditNote,
                label = "テキストで書く",
                sublabel = "メモで登録",
                onClick = onNavigateTextInput,
                testTag = "home_register_text_button",
                modifier = Modifier.weight(1f),
            )
            RegistrationTileButton(
                icon = Icons.Default.LocationCity,
                label = "自治体データ",
                sublabel = "地区を選ぶ",
                onClick = onNavigateMunicipality,
                testTag = "home_register_municipality_button",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RegistrationTileButton(
    icon: ImageVector,
    label: String,
    sublabel: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .height(92.dp)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = sublabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TodayGarbageHeroBlock(
    todayGarbage: List<RuleOccurrence>,
    tomorrowGarbage: List<RuleOccurrence>,
    nextGarbage: RuleOccurrence?,
    hasAnyData: Boolean,
) {
    val isGarbageToday = todayGarbage.isNotEmpty()
    val containerColor = if (isGarbageToday) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (isGarbageToday) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    SharpBlock(
        color = containerColor,
        contentColor = contentColor,
        padding = PaddingValues(18.dp),
        modifier = Modifier.testTag("home_today_garbage_hero"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Recycling,
                contentDescription = "今日のごみ",
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "今日・次の予定",
                style = MaterialTheme.typography.labelLarge,
                color = contentColor.copy(alpha = 0.9f),
            )
        }

        if (isGarbageToday) {
            val names = todayGarbage.joinToString("・") { it.rule.name }
            Text(
                text = "今日は「$names」の日",
                style = MaterialTheme.typography.headlineMedium,
                color = contentColor,
            )
            todayGarbage.forEach { occ ->
                val note = buildString {
                    if (occ.rule.timeWindow.isNotBlank()) append("目安: ${occ.rule.timeWindow}")
                    if (occ.isSubstitute) {
                        if (isNotEmpty()) append(" / ")
                        append("振替日(${occ.exceptionReason})")
                    }
                }
                if (note.isNotBlank()) {
                    Surface(
                        color = contentColor.copy(alpha = 0.16f),
                        shape = RectangleShape,
                    ) {
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = contentColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        } else {
            Text(
                text = if (hasAnyData) "今日のごみ収集はありません" else "まだ予定が登録されていません",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor,
            )
            val nextLine = when {
                tomorrowGarbage.isNotEmpty() ->
                    "明日：${tomorrowGarbage.joinToString("・") { it.rule.name }}"
                nextGarbage != null ->
                    "次回：${nextGarbage.rule.name}（${nextGarbage.date.formatShortJapanese()}）"
                else ->
                    "ごみの日や期限を登録すると、ここに今日・次の予定が大きく表示されます"
            }
            Text(
                text = nextLine,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor.copy(alpha = 0.92f),
            )
        }
    }
}

@Composable
private fun TomorrowAndNextBlock(
    tomorrowGarbage: List<RuleOccurrence>,
    nextGarbage: RuleOccurrence?,
    onOpenRules: () -> Unit,
) {
    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "明日・次回のごみ",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            SharpTextLink(
                text = "予定を編集 →",
                onClick = onOpenRules,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "明日",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (tomorrowGarbage.isNotEmpty()) {
                        tomorrowGarbage.joinToString("\n") { it.rule.name }
                    } else {
                        "なし"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "次回",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = nextGarbage?.let {
                        "${it.rule.name}\n${it.date.formatShortJapanese()}"
                    } ?: "未登録",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun DeadlineRowBlock(
    occurrence: RuleOccurrence,
    onClick: () -> Unit,
) {
    val category = RuleCategory.fromNameOrDefault(occurrence.rule.category)
    val remain = ScheduleDateCalculator.formatDaysRemaining(occurrence.daysFromReference)
    val isUrgent = occurrence.daysFromReference <= 3L

    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(14.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = occurrence.rule.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = buildString {
                        append("${category.labelJa} ・ ${occurrence.date.formatShortJapanese()}")
                        if (occurrence.rule.timeWindow.isNotBlank()) append(" ・ ${occurrence.rule.timeWindow}")
                        if (occurrence.isSubstitute) append("（振替）")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            SharpBadge(
                text = remain,
                containerColor = if (isUrgent) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (isUrgent) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
        }
    }
}
