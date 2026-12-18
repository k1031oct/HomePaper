package app.homepaper.prototype.ui.screens

import android.Manifest
import android.content.Intent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.ExperimentalMaterial3Api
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
import app.homepaper.prototype.data.security.AppSigningFingerprintReader
import app.homepaper.prototype.domain.parser.DemoOcrFixtures
import app.homepaper.prototype.notification.NotificationHelper
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpDialog
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton
import app.homepaper.prototype.ui.registration.steps.FeedbackReportDialog
import app.homepaper.prototype.widget.HomePaperWidgetUpdater

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: HomePaperViewModel,
    onNavigateBack: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenTutorial: () -> Unit = {},
    onOpenReview: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val hasDummy by viewModel.hasDummyData.collectAsStateWithLifecycle()
    val memos by viewModel.feedbackMemos.collectAsStateWithLifecycle()
    val backupSettings by viewModel.backupSettings.collectAsStateWithLifecycle()
    val driveBackupState by viewModel.driveBackupState.collectAsStateWithLifecycle()
    val entitlementState by viewModel.entitlementState.collectAsStateWithLifecycle()
    val appearanceSettings by viewModel.appearanceSettings.collectAsStateWithLifecycle()

    var hasNotifPermission by remember { mutableStateOf(NotificationHelper.hasNotificationPermission(context)) }
    var notifFeedback by remember { mutableStateOf<String?>(null) }
    var guideFeedback by remember { mutableStateOf<String?>(null) }
    var showWidgetGuide by remember { mutableStateOf(false) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var showDemoOcrSamples by remember { mutableStateOf(false) }

    val signingFingerprints = remember(context) {
        AppSigningFingerprintReader.readCurrentAppFingerprints(context)
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
        notifFeedback = if (granted) "通知権限が許可されました。" else "通知権限が拒否されました。端末設定から変更できます。"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("設定・見た目・バックアップ") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 0. Theme Color x Light/Dark Mode (2 independent axes)
            item {
                AppearanceSettingsSection(
                    settings = appearanceSettings,
                    onSelectTheme = viewModel::setColorTheme,
                    onSelectMode = viewModel::setThemeMode,
                )
            }

            // 1. Guide & Tutorial re-open block
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.testTag("settings_guide_card"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("使い方ガイド・チュートリアル", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "初回ガイド（3ページ）や、各画面の初回1行ガイドをいつでも見直せます。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SharpTonalButton(
                            text = "チュートリアル",
                            onClick = onOpenTutorial,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_open_tutorial_button"),
                        )
                        SharpTonalButton(
                            text = "ガイド再表示",
                            onClick = {
                                viewModel.resetScreenGuides()
                                guideFeedback = "各画面の初回ガイドを再表示に設定しました。"
                            },
                            icon = Icons.Default.Refresh,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_reset_guides_button"),
                        )
                    }
                    if (guideFeedback != null) {
                        Text(
                            text = guideFeedback!!,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // 2. One-time purchase entitlement skeleton + prototype preview toggle
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.testTag("settings_entitlement_card"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.WorkspacePremium,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("広告非表示・バックアップ（製品版予定）", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "製品版では1回の買い切りで「下部広告の非表示」と「Google Driveバックアップ」をまとめて利用できるようにする予定です。" +
                            "現在の試作版には広告SDK・課金SDKは組み込んでおらず、広告ID（AD_ID）の送信や決済処理は行いません。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RectangleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // REMOVE IN PRODUCTION: Prototype-only UI preview switch for free-tier banner layout.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("試作確認：無料状態の見た目を表示", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = "オンにするとホーム・書類・連絡・予定の下部に広告枠の配置を確認できます（撮影・登録・設定画面には表示しません）。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = !entitlementState.hasProAccess,
                                onCheckedChange = { previewFree -> viewModel.setPrototypeFreePreview(previewFree) },
                                modifier = Modifier.testTag("settings_prototype_free_preview_switch"),
                            )
                        }
                    }
                }
            }

            // 3. Opt-in Google Drive Backup (appDataFolder)
            item {
                DriveBackupSettingsCard(
                    viewModel = viewModel,
                    settings = backupSettings,
                    driveState = driveBackupState,
                    isPrototypeFreePreview = !entitlementState.hasProAccess,
                )
            }

            // 4. Local Notifications
            item {
                SharpBlock(color = MaterialTheme.colorScheme.surface) {
                    Text("ローカル通知（WorkManager・正確なアラーム権限不要）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (hasNotifPermission) {
                            "通知権限：許可済み（端末再起動後も自動で再予約します）"
                        } else {
                            "通知権限：未許可（必要な時に要求します）"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                            SharpPrimaryButton(
                                text = "通知を許可",
                                onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        SharpTonalButton(
                            text = "テスト通知",
                            onClick = {
                                val sent = NotificationHelper.showReminderNotification(
                                    context = context,
                                    notificationId = 9999,
                                    title = "HomePaper テスト通知",
                                    body = "端末内ローカル通知が正常に動作しています。",
                                )
                                notifFeedback = if (sent) {
                                    "テスト通知を送信しました。"
                                } else {
                                    "通知権限が未許可のため送信できませんでした。"
                                }
                            },
                            icon = Icons.Default.NotificationsActive,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_test_notification_button"),
                        )
                    }
                    if (notifFeedback != null) {
                        Text(
                            text = notifFeedback!!,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // 5. Glance Widget
            item {
                SharpBlock(color = MaterialTheme.colorScheme.surface) {
                    Text("ホーム画面ウィジェット（Jetpack Glance）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "今日のごみ（なければ次回のごみ）と直近の期限を1件表示します。データ確定・日付変更・アプリ起動時に自動更新されます。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SharpTonalButton(
                        text = "ホーム画面にウィジェットを追加",
                        onClick = {
                            val pinned = HomePaperWidgetUpdater.requestPinWidget(context)
                            if (!pinned) showWidgetGuide = true
                        },
                        icon = Icons.Default.Widgets,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_pin_widget_button"),
                    )
                }
            }

            // 6. Dummy data & developer OCR sample verification
            item {
                SharpBlock(color = MaterialTheme.colorScheme.surface) {
                    Text("動作確認用ダミーデータ・開発用デモ", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "架空のごみ予定・期限データや、架空OCRレイアウトからの開発用デモ下書きを管理・一括削除できます。実在の個人情報は一切含みません。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SharpTonalButton(
                            text = "ダミー追加",
                            onClick = { viewModel.seedDummyData() },
                            icon = Icons.Default.Science,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_insert_dummy_button"),
                        )
                        SharpTonalButton(
                            text = "一括削除",
                            onClick = { viewModel.clearDummyData() },
                            enabled = hasDummy,
                            icon = Icons.Default.DeleteSweep,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_clear_dummy_button"),
                        )
                    }
                    SharpTextLink(
                        text = if (showDemoOcrSamples) "開発用OCRサンプルを閉じる" else "開発用OCRサンプルで下書き作成",
                        onClick = { showDemoOcrSamples = !showDemoOcrSamples },
                    )
                    if (showDemoOcrSamples) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            DemoOcrFixtures.allSamples.forEach { sample ->
                                SharpTonalButton(
                                    text = "デモ: ${sample.title}",
                                    onClick = { viewModel.runDemoOcrSample(sample, onOpenReview) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            // 7. Extraction feedback / issue reports (local-only + share sheet)
            item {
                SharpBlock(color = MaterialTheme.colorScheme.surface) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("抽出フィードバック・問題報告メモ", style = MaterialTheme.typography.titleMedium)
                        SharpTextLink(
                            text = "記録する",
                            onClick = { showFeedbackDialog = true },
                        )
                    }
                    if (memos.isEmpty()) {
                        Text(
                            text = "保存されたフィードバックメモはありません（外部へ自動送信されません）。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            memos.forEach { memo ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RectangleShape,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(memo.summary, style = MaterialTheme.typography.labelLarge)
                                            if (memo.detail.isNotBlank()) {
                                                Text(
                                                    text = memo.detail,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(
                                                        Intent.EXTRA_TEXT,
                                                        "【HomePaper フィードバック】\n${memo.summary}\n${memo.detail}",
                                                    )
                                                }
                                                context.startActivity(Intent.createChooser(shareIntent, "メモを共有"))
                                            },
                                        ) {
                                            Icon(Icons.Default.Share, contentDescription = "共有")
                                        }
                                        IconButton(onClick = { viewModel.deleteFeedbackMemo(memo.id) }) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "削除",
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 8. Open Source Licenses entry
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surface,
                    onClick = onOpenLicenses,
                    modifier = Modifier.testTag("settings_open_licenses_card"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Gavel,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text("オープンソースライセンス・プライバシー説明", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "使用ライブラリ一覧・試作版の広告/課金非搭載について",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // 9. Bottom section: Signing Certificate Fingerprints for OAuth Android client setup
            item {
                SigningFingerprintSectionCard(
                    context = context,
                    result = signingFingerprints,
                )
            }
        }
    }

    if (showWidgetGuide) {
        SharpDialog(
            onDismissRequest = { showWidgetGuide = false },
            title = "ウィジェット追加のご案内",
            buttons = {
                SharpPrimaryButton(
                    text = "閉じる",
                    onClick = { showWidgetGuide = false },
                )
            },
        ) {
            Text(
                text = "ホーム画面を長押し →「ウィジェット」→「HomePaper 今日の予定」を選択して配置してください。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }

    if (showFeedbackDialog) {
        FeedbackReportDialog(
            documentTitle = "",
            onDismiss = { showFeedbackDialog = false },
            onSaveLocal = { summary, detail ->
                viewModel.addFeedbackMemo(null, summary, detail)
                showFeedbackDialog = false
            },
            onShareText = { summary, detail ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "【HomePaper フィードバック】\n$summary\n$detail")
                }
                context.startActivity(Intent.createChooser(shareIntent, "フィードバックを共有"))
            },
        )
    }
}
