package app.homepaper.prototype.ui.screens

import android.content.IntentSender
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.data.backup.DriveBackupSettingsSnapshot
import app.homepaper.prototype.domain.backup.DriveBackupConfig
import app.homepaper.prototype.domain.backup.RemoteBackupGeneration
import app.homepaper.prototype.ui.DriveBackupUiState
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpDangerTonalButton
import app.homepaper.prototype.ui.components.SharpDialog
import app.homepaper.prototype.ui.components.SharpFeedbackBlock
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DriveBackupSettingsCard(
    viewModel: HomePaperViewModel,
    settings: DriveBackupSettingsSnapshot,
    driveState: DriveBackupUiState,
    isPrototypeFreePreview: Boolean = false,
) {
    var showConsoleChecklist by remember { mutableStateOf(false) }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.handleDriveConsentActivityResult(result.resultCode, result.data)
    }

    val pendingIntent: IntentSender? = driveState.pendingConsentIntent
    LaunchedEffect(pendingIntent) {
        if (pendingIntent != null) {
            runCatching {
                consentLauncher.launch(IntentSenderRequest.Builder(pendingIntent).build())
            }.onFailure {
                viewModel.consumePendingDriveConsentIntent()
            }
        }
    }

    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("settings_drive_backup_card"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (settings.backupEnabled) Icons.Default.CloudDone else Icons.Default.CloudOff,
                contentDescription = null,
                tint = if (settings.backupEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Google Drive バックアップ（任意・既定オフ）", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (settings.backupEnabled) {
                        "有効（本人のGoogle Drive appDataFolder のみ使用・最大3世代）"
                    } else {
                        "オフ（有効化するまで個人データは送信されません）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // REMOVE IN PRODUCTION: In production, lock Drive backup behind Play Billing entitlement check.
        if (isPrototypeFreePreview) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RectangleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drive_backup_prototype_free_preview_note"),
            ) {
                Text(
                    text = "製品版では1回の買い切りプランで Google Drive バックアップが解放されます（現在の試作版では動作確認のためそのまま利用できます）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        if (driveState.isBusy) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (driveState.progressLabel.isNotBlank()) {
                    Text(
                        text = driveState.progressLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        if (driveState.statusMessage != null) {
            SharpFeedbackBlock(
                text = driveState.statusMessage,
                isError = false,
            )
        }

        if (driveState.errorMessage != null) {
            SharpFeedbackBlock(
                text = driveState.errorMessage,
                isError = true,
            )
        }

        if (!settings.backupEnabled) {
            Text(
                text = "原本写真・OCR全文・抽出項目・連絡先・通知ルール・例外日・自治体選択を、" +
                    "本人のGoogleアカウント内アプリ専用領域（appDataFolder）へ保存します。ダミーデータと自治体キャッシュは除外されます。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SharpPrimaryButton(
                    text = "有効化して送信",
                    onClick = { viewModel.requestEnableDriveBackupAndRun() },
                    enabled = !driveState.isBusy,
                    icon = Icons.Default.CloudUpload,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drive_backup_enable_button"),
                )
                SharpTonalButton(
                    text = "Driveから復元",
                    onClick = { viewModel.requestLoadDriveGenerationsForRestore() },
                    enabled = !driveState.isBusy,
                    icon = Icons.Default.History,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drive_backup_restore_from_off_button"),
                )
            }
        } else {
            // Connected account status
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RectangleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "連携アカウント: ${settings.connectedAccountLabel.ifBlank { "連携済みGoogleアカウント" }}",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    if (settings.lastBackupEpochMillis > 0L) {
                        Text(
                            text = "最終バックアップ: ${formatEpochDateTime(settings.lastBackupEpochMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "内容: 書類 ${settings.lastBackupDocCount}件 / 写真 ${settings.lastBackupImageCount}枚 / " +
                                "ルール ${settings.lastBackupRuleCount}件 / その他 ${settings.lastBackupOtherCount}件（${formatBytes(settings.lastBackupSizeBytes)}）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "最終バックアップ: まだ完了していません",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (settings.accountChangedWarning) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RectangleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Googleアカウントが前回と異なります（旧アカウントとは別のappDataFolderへ保存されます）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        SharpTextLink(
                            text = "了解",
                            onClick = { viewModel.dismissDriveAccountChangedWarning() },
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }

            if (settings.needsReauth) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RectangleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = settings.reauthReason.ifBlank {
                                "Google Driveのアクセス再認証が必要です。下のボタンから再同意してください。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        SharpPrimaryButton(
                            text = "再認証する",
                            onClick = { viewModel.requestReauthorizeDrive() },
                            enabled = !driveState.isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drive_backup_reauth_button"),
                        )
                    }
                }
            }

            if (settings.lastFailureMessage.isNotBlank() && !settings.needsReauth) {
                SharpFeedbackBlock(
                    text = if (settings.lastAutoBackupFailed) {
                        "直近の自動バックアップで失敗しました: ${settings.lastFailureMessage}"
                    } else {
                        "直近のバックアップで失敗しました: ${settings.lastFailureMessage}"
                    },
                    isError = true,
                )
            }

            // Auto-backup toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("変更後の自動バックアップ", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "編集・取り込み確定後に約90秒まとめて通信時のみ実行（WorkManager）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = settings.autoBackupEnabled,
                    onCheckedChange = { viewModel.setDriveAutoBackupEnabled(it) },
                    enabled = !driveState.isBusy,
                    modifier = Modifier.testTag("drive_auto_backup_switch"),
                )
            }

            // Restorable app notification default settings inside tonal surface block
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RectangleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("通知既定設定（バックアップ・復元対象）", style = MaterialTheme.typography.labelLarge)
                    val hour = settings.appSettings.defaultNotifyHour
                    val min = settings.appSettings.defaultNotifyMinute
                    val dayBefore = settings.appSettings.defaultNotifyDayBefore
                    Text(
                        text = String.format(
                            Locale.JAPAN,
                            "既定時刻 %02d:%02d / %s",
                            hour,
                            min,
                            if (dayBefore) "前日通知オン" else "当日朝通知",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SharpTonalButton(
                            text = "時刻変更",
                            onClick = {
                                val nextHour = when (settings.appSettings.defaultNotifyHour) {
                                    7 -> 8
                                    8 -> 19
                                    else -> 7
                                }
                                val nextMin = if (nextHour == 7) 30 else 0
                                viewModel.updateBackupDefaultNotifySettings(
                                    defaultNotifyHour = nextHour,
                                    defaultNotifyMinute = nextMin,
                                    defaultNotifyDayBefore = settings.appSettings.defaultNotifyDayBefore,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                        SharpTonalButton(
                            text = if (settings.appSettings.defaultNotifyDayBefore) "前日→当日" else "当日→前日",
                            onClick = {
                                viewModel.updateBackupDefaultNotifySettings(
                                    defaultNotifyHour = settings.appSettings.defaultNotifyHour,
                                    defaultNotifyMinute = settings.appSettings.defaultNotifyMinute,
                                    defaultNotifyDayBefore = !settings.appSettings.defaultNotifyDayBefore,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Manual backup & Restore buttons
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SharpTonalButton(
                    text = "今すぐバックアップ",
                    onClick = { viewModel.requestManualDriveBackup() },
                    enabled = !driveState.isBusy,
                    icon = Icons.Default.Refresh,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drive_backup_manual_button"),
                )
                SharpTonalButton(
                    text = "バックアップ復元",
                    onClick = { viewModel.requestLoadDriveGenerationsForRestore() },
                    enabled = !driveState.isBusy,
                    icon = Icons.Default.History,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drive_backup_restore_button"),
                )
            }

            // Local-only disconnect vs Remote delete
            SharpTonalButton(
                text = "端末内の連携設定のみ解除（Driveファイルは保持）",
                onClick = { viewModel.disconnectDriveBackupLocalOnly() },
                enabled = !driveState.isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drive_backup_disconnect_button"),
            )

            SharpDangerTonalButton(
                text = "Google Drive上のバックアップを削除",
                onClick = { viewModel.openDeleteRemoteBackupsConfirmDialog() },
                enabled = !driveState.isBusy,
                icon = Icons.Default.DeleteForever,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drive_backup_delete_remote_button"),
            )
        }

        // Explicit privacy & non-E2EE disclosure inside Settings card
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RectangleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "プライバシー説明: バックアップ既定はオフです。有効化時のみ本人のGoogleアカウントのGoogle Driveアプリ専用領域（スコープ drive.appdata のみ）へ送信され、開発者サーバーやFirestoreへ個人データは保存されません。Google Driveの標準暗号化で保管されますが、本人のGoogleアカウント管理下に依存するためエンドツーエンド暗号化（E2EE）ではありません。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        SharpTextLink(
            text = if (showConsoleChecklist) "Google Cloud Console設定案内を閉じる" else "Google Cloud Console設定案内を表示",
            onClick = { showConsoleChecklist = !showConsoleChecklist },
            modifier = Modifier.testTag("drive_backup_console_checklist_toggle"),
        )

        if (showConsoleChecklist || driveState.consoleSetupHint != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RectangleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = DriveBackupConfig.CONSOLE_SETUP_GUIDE_JA,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }

    // 1. Generation Picker Dialog
    if (driveState.showGenerationPickerDialog) {
        SharpDialog(
            onDismissRequest = { viewModel.dismissDriveGenerationDialogs() },
            title = "復元するバックアップ世代を選択",
            buttons = {
                SharpTextLink(
                    text = "閉じる",
                    onClick = { viewModel.dismissDriveGenerationDialogs() },
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "検証済みの完全バックアップ世代のみ表示しています（最新最大3世代）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                driveState.availableGenerations.forEachIndexed { idx, gen ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RectangleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectDriveGenerationForRestoreConfirm(gen) }
                            .testTag("drive_generation_item_$idx"),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = formatEpochDateTime(gen.createdAtEpochMillis) +
                                    if (idx == 0) "（最新）" else "",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = "書類 ${gen.documentCount}件 / 写真 ${gen.imageCount}枚 / " +
                                    "ルール ${gen.ruleCount}件 / その他 ${gen.otherRecordCount}件",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = "サイズ ${formatBytes(gen.sizeBytes)} / アプリ v${gen.appVersionName.ifBlank { "?" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    // 2. Replacement Confirmation Dialog
    val targetGen: RemoteBackupGeneration? = driveState.generationPendingRestoreConfirm
    if (targetGen != null) {
        SharpDialog(
            onDismissRequest = { viewModel.dismissDriveGenerationDialogs() },
            title = "端末内データを置き換えて復元しますか？",
            buttons = {
                SharpTextLink(
                    text = "キャンセル",
                    onClick = { viewModel.dismissDriveGenerationDialogs() },
                )
                SharpPrimaryButton(
                    text = "置き換えて復元",
                    onClick = { viewModel.confirmRestoreSelectedGeneration(targetGen) },
                    modifier = Modifier.testTag("drive_restore_confirm_button"),
                )
            },
        ) {
            Text(
                text = "対象世代: ${formatEpochDateTime(targetGen.createdAtEpochMillis)}",
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = "内容: 書類 ${targetGen.documentCount}件 / 写真 ${targetGen.imageCount}枚 / " +
                    "ルール ${targetGen.ruleCount}件 / その他 ${targetGen.otherRecordCount}件（${formatBytes(targetGen.sizeBytes)}）",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = "現在の端末内にある書類・原本写真・OCR・ルール・メモ等は、このバックアップ内容で置き換えられます。" +
                    "ダウンロード後に全ファイルのSHA-256検証と端末内退避を行ってから置換し、途中で異常があった場合は自動で元の状態へ戻します。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    // 3. Delete Remote Backups Confirmation Dialog
    if (driveState.showDeleteRemoteConfirmDialog) {
        SharpDialog(
            onDismissRequest = { viewModel.dismissDeleteRemoteBackupsConfirmDialog() },
            title = "Google Drive上のバックアップを削除しますか？",
            buttons = {
                SharpTextLink(
                    text = "キャンセル",
                    onClick = { viewModel.dismissDeleteRemoteBackupsConfirmDialog() },
                )
                SharpDangerTonalButton(
                    text = "Drive上から削除",
                    onClick = { viewModel.confirmDeleteAllRemoteBackups() },
                    modifier = Modifier.testTag("drive_delete_remote_confirm_button"),
                )
            },
        ) {
            Text(
                text = "Google Driveアプリ専用領域（appDataFolder）に保存されている全バックアップ世代を完全に削除します。" +
                    "端末内に現在保存されている書類・写真・ルールは削除されません。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun formatEpochDateTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return "日時不明"
    val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN)
    return fmt.format(Date(epochMillis))
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}
