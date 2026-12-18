package app.homepaper.prototype.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.homepaper.prototype.data.guide.GuideScreenKeys
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.AppTime
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import app.homepaper.prototype.domain.municipality.RuleSourceType
import app.homepaper.prototype.notification.NotificationHelper
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.ExceptionsManageDialog
import app.homepaper.prototype.ui.components.InlineFirstVisitGuide
import app.homepaper.prototype.ui.components.RuleEditDialog
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpChoiceChip
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTonalButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(
    viewModel: HomePaperViewModel,
    onNavigateTextInput: () -> Unit = {},
) {
    val rules by viewModel.confirmedRules.collectAsStateWithLifecycle()
    val guideState by viewModel.guideState.collectAsStateWithLifecycle()
    val exceptions by viewModel.allExceptions.collectAsStateWithLifecycle()
    val exceptionsByRule = remember(exceptions) { exceptions.groupBy { it.ruleId } }
    val today = remember { AppDate.today() }
    val context = LocalContext.current

    var selectedCategory by remember { mutableStateOf<RuleCategory?>(null) }
    var editingRule by remember { mutableStateOf<ScheduleRuleEntity?>(null) }
    var managingExceptionsRule by remember { mutableStateOf<ScheduleRuleEntity?>(null) }
    var pendingRuleToEnable by remember { mutableStateOf<ScheduleRuleEntity?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingRuleToEnable
        pendingRuleToEnable = null
        if (pending != null) {
            viewModel.toggleRuleEnabled(pending, granted)
        }
    }

    val filteredRules = remember(rules, selectedCategory) {
        if (selectedCategory == null) rules else rules.filter { it.category == selectedCategory?.name }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("予定・通知・振替") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingRule = ScheduleRuleEntity(
                        name = "",
                        category = selectedCategory?.name ?: RuleCategory.GARBAGE.name,
                        isConfirmed = true,
                        needsReview = false,
                        enabled = true,
                    )
                },
                shape = RectangleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier.testTag("rules_add_fab"),
            ) {
                Icon(Icons.Default.Add, contentDescription = "予定を追加")
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (guideState.shouldShowGuide(GuideScreenKeys.RULES)) {
                InlineFirstVisitGuide(
                    text = "登録したごみの日や期限の通知オン・オフや、祝日などの振替日を管理できます。",
                    onDismiss = { viewModel.dismissScreenGuide(GuideScreenKeys.RULES) },
                    testTag = "guide_rules",
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            LazyRow(
                contentPadding = PaddingValues(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item {
                    SharpChoiceChip(
                        label = "すべて",
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                    )
                }
                items(RuleCategory.entries) { cat ->
                    SharpChoiceChip(
                        label = cat.labelJa,
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                    )
                }
            }

            if (filteredRules.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (rules.isEmpty()) {
                            "まだ予定が登録されていません。"
                        } else {
                            "このカテゴリの予定はありません。"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (rules.isEmpty()) {
                        SharpPrimaryButton(
                            text = "テキストで予定を書く",
                            onClick = onNavigateTextInput,
                            modifier = Modifier.testTag("rules_empty_text_input_button"),
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(filteredRules, key = { it.id }) { rule ->
                        val ruleExceptions = exceptionsByRule[rule.id].orEmpty()
                        val nextOcc = remember(rule, ruleExceptions, today) {
                            ScheduleDateCalculator.nextOccurrenceOnOrAfter(rule, ruleExceptions, today)
                        }
                        RuleBlock(
                            rule = rule,
                            nextDateLabel = nextOcc?.let { occ ->
                                val remain = ScheduleDateCalculator.formatDaysRemaining(occ.daysFromReference)
                                val sub = if (occ.isSubstitute) "【振替】" else ""
                                "次回: ${occ.date.formatShortJapanese()}（$remain）$sub"
                            } ?: "次回予定なし（終了または条件未設定）",
                            exceptionCount = ruleExceptions.size,
                            onToggleEnabled = { checked ->
                                if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !NotificationHelper.hasNotificationPermission(context)
                                ) {
                                    pendingRuleToEnable = rule
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.toggleRuleEnabled(rule, checked)
                                }
                            },
                            onEdit = { editingRule = rule },
                            onManageExceptions = { managingExceptionsRule = rule },
                            onDelete = { viewModel.deleteRule(rule.id) },
                        )
                    }
                }
            }
        }
    }

    editingRule?.let { rule ->
        RuleEditDialog(
            initialRule = rule,
            onDismiss = { editingRule = null },
            onSave = { updated ->
                viewModel.upsertRule(
                    rule = updated.copy(isConfirmed = true),
                    editedByUser = rule.id != 0L,
                )
                editingRule = null
            },
        )
    }

    managingExceptionsRule?.let { rule ->
        ExceptionsManageDialog(
            rule = rule,
            exceptions = exceptionsByRule[rule.id].orEmpty(),
            onDismiss = { managingExceptionsRule = null },
            onAddException = { ex -> viewModel.addException(ex) },
            onDeleteException = { id -> viewModel.deleteException(id) },
        )
    }
}

@Composable
private fun RuleBlock(
    rule: ScheduleRuleEntity,
    nextDateLabel: String,
    exceptionCount: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onManageExceptions: () -> Unit,
    onDelete: () -> Unit,
) {
    val category = RuleCategory.fromNameOrDefault(rule.category)
    val notifyTimeText = AppTime(rule.notifyHour, rule.notifyMinute).formatHHmm()
    val notifyLabel = if (rule.notifyDayBefore) "前日 $notifyTimeText" else "当日 $notifyTimeText"

    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SharpBadge(text = category.labelJa)
                    val sourceType = RuleSourceType.fromNameOrDefault(rule.sourceType)
                    SharpBadge(
                        text = if (rule.isUserModified && sourceType == RuleSourceType.MUNICIPALITY) {
                            "${sourceType.labelJa}・手動編集済"
                        } else {
                            sourceType.labelJa
                        },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(rule.name, style = MaterialTheme.typography.titleMedium)
                if (rule.districtTag.isNotBlank()) {
                    Text(
                        text = rule.districtTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = rule.enabled,
                onCheckedChange = onToggleEnabled,
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RectangleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = nextDateLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = ScheduleDateCalculator.describeRecurrence(rule) +
                        if (rule.timeWindow.isNotBlank()) " ・ ${rule.timeWindow}" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (rule.enabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (rule.enabled) "通知ON（$notifyLabel）" else "通知OFF",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SharpTonalButton(
                text = "条件・時刻",
                onClick = onEdit,
                icon = Icons.Default.Edit,
                modifier = Modifier.weight(1f),
            )
            SharpTonalButton(
                text = "振替($exceptionCount)",
                onClick = onManageExceptions,
                icon = Icons.Default.EventBusy,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "ルールを削除",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
