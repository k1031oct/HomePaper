package app.homepaper.prototype.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.domain.security.SigningFingerprintReadResult
import app.homepaper.prototype.ui.components.SharpBlock

private data class LibraryLicenseItem(
    val name: String,
    val coordinate: String,
    val license: String,
)

private val DIRECT_LIBRARY_LICENSES = listOf(
    LibraryLicenseItem(
        name = "AndroidX Core KTX / Activity Compose / Lifecycle / Navigation / ExifInterface",
        coordinate = "androidx.core:core-ktx:1.18.0, androidx.activity:activity-compose:1.10.1, androidx.lifecycle:*:2.8.7, androidx.navigation:navigation-compose:2.8.9, androidx.exifinterface:exifinterface:1.3.7",
        license = "Apache License 2.0",
    ),
    LibraryLicenseItem(
        name = "Jetpack Compose (BOM, UI, Material 3, Material Icons)",
        coordinate = "androidx.compose:compose-bom:2024.09.00",
        license = "Apache License 2.0",
    ),
    LibraryLicenseItem(
        name = "AndroidX Room (Runtime, KTX, KSP Compiler)",
        coordinate = "androidx.room:room-runtime / room-ktx / room-compiler : 2.7.0",
        license = "Apache License 2.0",
    ),
    LibraryLicenseItem(
        name = "AndroidX WorkManager",
        coordinate = "androidx.work:work-runtime-ktx:2.10.0",
        license = "Apache License 2.0",
    ),
    LibraryLicenseItem(
        name = "Jetpack Glance (AppWidget & Material 3)",
        coordinate = "androidx.glance:glance-appwidget:1.1.1, androidx.glance:glance-material3:1.1.1",
        license = "Apache License 2.0",
    ),
    LibraryLicenseItem(
        name = "Kotlin Coroutines",
        coordinate = "org.jetbrains.kotlinx:kotlinx-coroutines-core / android : 1.10.2",
        license = "Apache License 2.0",
    ),
    LibraryLicenseItem(
        name = "Google ML Kit Text Recognition v2 (Japanese)",
        coordinate = "com.google.mlkit:text-recognition-japanese:16.0.1",
        license = "Google ML Kit / Android Software Development Kit Terms",
    ),
    LibraryLicenseItem(
        name = "Google ML Kit Document Scanner",
        coordinate = "com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1",
        license = "Android Software Development Kit License / Google Play Services Terms",
    ),
    LibraryLicenseItem(
        name = "Firebase (Cloud Firestore)",
        coordinate = "com.google.firebase:firebase-bom:35.1.0, com.google.firebase:firebase-firestore",
        license = "Apache License 2.0",
    ),
    LibraryLicenseItem(
        name = "Google Play Services Auth (AuthorizationClient)",
        coordinate = "com.google.android.gms:play-services-auth:21.3.0",
        license = "Android Software Development Kit License / Google Play Services Terms",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenSourceLicensesScreen(
    onNavigateBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("オープンソースライセンス") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    padding = PaddingValues(14.dp),
                ) {
                    Text(
                        text = "データの取り扱い・Google Driveバックアップに関する表記",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "• 文字読み取りおよび抽出処理は端末内のみで完結し、外部AIへ書類画像・テキストを送信しません。\n" +
                            "• 現在の試作版には広告SDKおよび課金SDKは含まれておらず、広告ID（AD_ID）の取得・送信も行いません。将来的な製品版での広告・買い切り導入時は、対応するポリシーおよび同意表記を別途整備します。\n" +
                            "• Cloud Firestoreは公開の自治体ごみ収集一覧・データの読み取り専用であり、個人データは保存しません。\n" +
                            "• Google Driveバックアップは既定オフです。設定で本人が有効化・同意した場合のみ、最小スコープ（https://www.googleapis.com/auth/drive.appdata）を使って本人のGoogle Driveアプリ専用領域（appDataFolder）へ保存します。\n" +
                            "• Google Drive上のバックアップは通信・保管時のGoogle標準暗号化で保護されますが、本人のGoogleアカウント管理下に依存するためエンドツーエンド暗号化（E2EE）ではありません。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    padding = PaddingValues(14.dp),
                ) {
                    Text(
                        text = "推移的依存関係・ライセンス確定に関する注記",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "本画面では app/build.gradle.kts に直接記載した主要ライブラリを表示しています。" +
                            "推移的依存関係（transitive dependencies）の完全一覧および各ライセンス全文は、" +
                            "公開ビルド前に `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` " +
                            "または OSS ライセンス収集プラグイン（Google OSS Licenses Plugin 等）により確定してください。\n" +
                            "なお、本アプリはフォントはシステム既定、アイコンは Material Icons および自前ベクターのみを使用しています。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            items(DIRECT_LIBRARY_LICENSES) { lib ->
                SharpBlock(
                    color = MaterialTheme.colorScheme.surface,
                    padding = PaddingValues(14.dp),
                ) {
                    Text(lib.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = lib.license,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = lib.coordinate,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SigningFingerprintSectionCard(
    context: Context,
    result: SigningFingerprintReadResult,
) {
    val packageName = when (result) {
        is SigningFingerprintReadResult.Success -> result.packageName
        is SigningFingerprintReadResult.Unavailable -> result.packageName
    }

    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("settings_signing_fingerprint_card"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("署名フィンガープリント（OAuth設定用）", style = MaterialTheme.typography.titleMedium)
        }
        Text(
            text = "この端末にインストールされたアプリの署名証明書からその場で計算して表示しています（ログ出力・保存・外部送信はしません）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FingerprintCopyRow(
            label = "パッケージ名",
            value = packageName,
            copyTag = "copy_package_name_button",
            onCopy = { copyToClipboard(context, "パッケージ名", packageName) },
        )

        when (result) {
            is SigningFingerprintReadResult.Success -> {
                if (result.hasMultipleSigners) {
                    Text(
                        text = "※ 複数の署名証明書（${result.certificates.size}件）が検出されました。",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                result.certificates.forEachIndexed { idx, cert ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (result.certificates.size > 1) {
                            Text(
                                text = "署名証明書 #${cert.index}",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        FingerprintCopyRow(
                            label = "SHA-1",
                            value = cert.sha1,
                            copyTag = "copy_sha1_button_$idx",
                            onCopy = { copyToClipboard(context, "SHA-1", cert.sha1) },
                        )
                        FingerprintCopyRow(
                            label = "SHA-256",
                            value = cert.sha256,
                            copyTag = "copy_sha256_button_$idx",
                            onCopy = { copyToClipboard(context, "SHA-256", cert.sha256) },
                        )
                    }
                }
            }

            is SigningFingerprintReadResult.Unavailable -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RectangleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = result.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FingerprintCopyRow(
    label: String,
    value: String,
    copyTag: String,
    onCopy: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RectangleShape,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SelectionContainer {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
            IconButton(
                onClick = onCopy,
                modifier = Modifier.testTag(copyTag),
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "${label}をコピー",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "${label}をコピーしました", Toast.LENGTH_SHORT).show()
    }
}
