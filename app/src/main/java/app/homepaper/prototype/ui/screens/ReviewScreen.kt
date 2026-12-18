package app.homepaper.prototype.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Feedback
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.homepaper.prototype.domain.parser.DraftExceptionOverrideCodec
import app.homepaper.prototype.domain.parser.FreeTextRuleParser
import app.homepaper.prototype.domain.registration.RegistrationBoardState
import app.homepaper.prototype.notification.NotificationHelper
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.InlinePostRegistrationNotificationBlock
import app.homepaper.prototype.ui.components.SharpDialog
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTonalButton
import app.homepaper.prototype.ui.registration.steps.FeedbackReportDialog
import app.homepaper.prototype.ui.registration.steps.ReviewDocumentContent

/**
 * Re-editing screen for existing documents / unconfirmed drafts from Documents, Detail, or Home.
 * Reuses the exact same [ReviewDocumentContent] composable as the fixed Registration Board.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    documentId: Long,
    viewModel: HomePaperViewModel,
    onNavigateBack: () -> Unit,
    onConfirmedNavigateHome: () -> Unit,
) {
    val currentDoc by viewModel.observeDocument(documentId).collectAsStateWithLifecycle(initialValue = null)
    val facts by viewModel.observeFactsForDocument(documentId).collectAsStateWithLifecycle(initialValue = emptyList())
    val contacts by viewModel.observeContactsForDocument(documentId).collectAsStateWithLifecycle(initialValue = emptyList())
    val rules by viewModel.observeRulesForDocument(documentId).collectAsStateWithLifecycle(initialValue = emptyList())
    val confirmedRules by viewModel.confirmedRules.collectAsStateWithLifecycle()
    val allExceptions by viewModel.allExceptions.collectAsStateWithLifecycle()
    val guideState by viewModel.guideState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var showNotifBlockDialog by remember { mutableStateOf(false) }
    var answeredLater by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.markNotificationPromptHandled()
        showNotifBlockDialog = false
        onConfirmedNavigateHome()
    }

    val doc = currentDoc
    val stagedOverrides = remember(doc?.ocrLayoutSerialized) {
        DraftExceptionOverrideCodec.decodeOverrides(doc?.ocrLayoutSerialized)
    }
    val liveOverrides = remember(
        stagedOverrides,
        doc?.id,
        doc?.isConfirmed,
        rules,
        confirmedRules,
        allExceptions,
    ) {
        if (doc == null || doc.isConfirmed || stagedOverrides.isEmpty()) {
            stagedOverrides
        } else {
            val refs = (rules + confirmedRules.filter { it.documentId != doc.id }).map { r ->
                FreeTextRuleParser.RuleReference(ruleId = r.id, draftIndex = null, entity = r)
            }
            FreeTextRuleParser.validateExceptionOverrides(
                overrides = stagedOverrides,
                availableRules = refs,
                existingExceptions = allExceptions,
            )
        }
    }

    val gate = remember(doc, rules, facts, contacts, liveOverrides) {
        RegistrationBoardState.evaluateReviewGate(
            hasDocument = doc != null,
            unreviewedRuleCount = rules.count { it.needsReview || it.name.isBlank() },
            unreviewedFactCount = facts.count { it.needsReview || it.value.isBlank() },
            unreviewedContactCount = contacts.count { it.needsReview || it.name.isBlank() },
            unreviewedExceptionCount = liveOverrides.count { it.needsReview },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (doc?.isConfirmed == true) "登録内容の編集" else "登録内容の確認",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showFeedbackDialog = true },
                        modifier = Modifier.testTag("review_feedback_button"),
                    ) {
                        Icon(Icons.Default.Feedback, contentDescription = "問題報告・メモ")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (doc != null) {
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
                            text = "問題報告",
                            onClick = { showFeedbackDialog = true },
                            icon = Icons.Default.Feedback,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        SharpPrimaryButton(
                            text = if (doc.isConfirmed) {
                                "変更を保存"
                            } else if (gate.unreviewedCount > 0) {
                                "要確認残り${gate.unreviewedCount}件"
                            } else {
                                "確認して登録"
                            },
                            enabled = doc.isConfirmed || gate.canRegister,
                            icon = Icons.Default.CheckCircle,
                            onClick = {
                                val shouldAskNotif = (rules.isNotEmpty() || liveOverrides.isNotEmpty()) &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !NotificationHelper.hasNotificationPermission(context) &&
                                    !guideState.hasAskedNotificationAfterRegistration
                                viewModel.confirmDocument(documentId) {
                                    if (shouldAskNotif) {
                                        showNotifBlockDialog = true
                                    } else {
                                        onConfirmedNavigateHome()
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1.35f)
                                .testTag("review_confirm_button"),
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        if (doc == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("対象の書類が見つかりませんでした。")
            }
        } else {
            ReviewDocumentContent(
                documentId = documentId,
                viewModel = viewModel,
                enforceReviewGate = !doc.isConfirmed,
                showFeedbackTriggerInBody = false,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }

    if (showFeedbackDialog) {
        FeedbackReportDialog(
            documentTitle = doc?.title.orEmpty(),
            onDismiss = { showFeedbackDialog = false },
            onSaveLocal = { summary, detail ->
                viewModel.addFeedbackMemo(documentId, summary, detail)
                showFeedbackDialog = false
            },
            onShareText = { summary, detail ->
                val shareBody = "【HomePaper 読み取りフィードバック】\n対象書類: ${doc?.title.orEmpty()}\n概要: $summary\n詳細: $detail"
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "HomePaper 読み取りフィードバック")
                    putExtra(Intent.EXTRA_TEXT, shareBody)
                }
                context.startActivity(Intent.createChooser(shareIntent, "フィードバックを共有"))
            },
        )
    }

    if (showNotifBlockDialog) {
        SharpDialog(
            onDismissRequest = {
                viewModel.markNotificationPromptHandled()
                showNotifBlockDialog = false
                onConfirmedNavigateHome()
            },
            title = "登録完了",
            buttons = {
                SharpTonalButton(
                    text = "ホームへ",
                    onClick = {
                        viewModel.markNotificationPromptHandled()
                        showNotifBlockDialog = false
                        onConfirmedNavigateHome()
                    },
                )
            },
        ) {
            InlinePostRegistrationNotificationBlock(
                hasPermission = false,
                isAndroid13Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                onAllowClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        showNotifBlockDialog = false
                        onConfirmedNavigateHome()
                    }
                },
                onLaterClick = {
                    answeredLater = true
                    viewModel.markNotificationPromptHandled()
                    showNotifBlockDialog = false
                    onConfirmedNavigateHome()
                },
                alreadyAnsweredLater = answeredLater,
            )
        }
    }
}
