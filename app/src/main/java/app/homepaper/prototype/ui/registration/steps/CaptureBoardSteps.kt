package app.homepaper.prototype.ui.registration.steps

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.homepaper.prototype.data.media.InternalImageStorage
import app.homepaper.prototype.domain.CaptureCategory
import app.homepaper.prototype.ui.CaptureUiState
import app.homepaper.prototype.ui.components.LocalDocumentImage
import app.homepaper.prototype.ui.components.SharpChoiceChip
import app.homepaper.prototype.ui.components.SharpFeedbackBlock
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextField
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton
import app.homepaper.prototype.ui.components.ZoomableImageDialog
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/**
 * Board Step 1 for CAPTURE entrance ("1. 撮る"): category + photo acquisition (scanner / gallery / camera).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureSourceStepContent(
    state: CaptureUiState,
    onUpdateCategory: (CaptureCategory) -> Unit,
    onAddImagesFromUris: (List<Uri>) -> Unit,
    onRemoveImage: (String) -> Unit,
    onReportError: (String) -> Unit,
    onResetDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var zoomStartIndex by remember { mutableStateOf<Int?>(null) }

    val isBusy = state.isCopyingImages || state.isRunningOcr || state.isExtractingCandidates

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAddImagesFromUris(uris)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            onAddImagesFromUris(listOf(uri))
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            val (uri, _) = InternalImageStorage.createCameraCaptureUri(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } else {
            onReportError("カメラ権限が許可されませんでした。「写真を選ぶ」から画像を取り込むこともできます。")
        }
    }

    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pageUris = scanResult?.pages?.map { it.imageUri }.orEmpty()
            if (pageUris.isNotEmpty()) {
                onAddImagesFromUris(pageUris)
            }
        }
    }

    fun launchDocumentScanner() {
        if (activity == null) {
            onReportError("スキャナーを起動できませんでした。「写真を選ぶ」または「カメラ」をご利用ください。")
            return
        }
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(10)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener { e ->
                onReportError(
                    "書類スキャナーを利用できませんでした（${e.localizedMessage ?: "端末非対応"}）。「写真を選ぶ」または「カメラ」をご利用ください。"
                )
            }
    }

    fun launchCameraWithPermissionCheck() {
        val hasCamera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCamera) {
            val (uri, _) = InternalImageStorage.createCameraCaptureUri(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "書類の種類を選び、写真を取り込みます（複数枚OK・すべて端末内保存）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CaptureCategory.entries.forEach { cat ->
                SharpChoiceChip(
                    label = cat.labelJa,
                    selected = state.captureCategory == cat,
                    onClick = { onUpdateCategory(cat) },
                    modifier = Modifier.testTag("capture_category_${cat.name.lowercase()}"),
                )
            }
        }

        SharpPrimaryButton(
            text = "書類スキャナーで撮る",
            onClick = ::launchDocumentScanner,
            enabled = !isBusy,
            icon = Icons.Default.DocumentScanner,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("capture_mlkit_scanner_button"),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SharpTonalButton(
                text = "写真を選ぶ",
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !isBusy,
                icon = Icons.Default.PhotoLibrary,
                modifier = Modifier
                    .weight(1f)
                    .testTag("capture_photo_picker_button"),
            )
            SharpTonalButton(
                text = "カメラ撮影",
                onClick = ::launchCameraWithPermissionCheck,
                enabled = !isBusy,
                icon = Icons.Default.CameraAlt,
                modifier = Modifier
                    .weight(1f)
                    .testTag("capture_camera_button"),
            )
        }

        if (state.isCopyingImages) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (state.imagePaths.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "追加済み：${state.imagePaths.size} 枚（タップで拡大）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                SharpTextLink(
                    text = "リセット",
                    onClick = onResetDraft,
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(state.imagePaths) { index, path ->
                    Box(
                        modifier = Modifier
                            .size(width = 100.dp, height = 132.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { zoomStartIndex = index },
                    ) {
                        LocalDocumentImage(
                            filePath = path,
                            contentDescription = "追加ページ ${index + 1}",
                            modifier = Modifier.fillMaxSize(),
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                            shape = RectangleShape,
                            modifier = Modifier.align(Alignment.TopStart),
                        ) {
                            Text(
                                text = "P${index + 1}",
                                color = MaterialTheme.colorScheme.surface,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        IconButton(
                            onClick = { onRemoveImage(path) },
                            modifier = Modifier.align(Alignment.TopEnd),
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RectangleShape,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "このページを削除",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier
                                        .padding(4.dp)
                                        .size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                text = "写真なしで進み、次のステップで直接文字を入力することもできます。",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val err = state.errorMessage
        val status = state.statusMessage
        if (err != null) {
            SharpFeedbackBlock(text = err, isError = true)
        } else if (status != null) {
            SharpFeedbackBlock(text = status, isError = false)
        }
    }

    zoomStartIndex?.let { index ->
        ZoomableImageDialog(
            imagePaths = state.imagePaths,
            initialIndex = index,
            onDismiss = { zoomStartIndex = null },
        )
    }
}

/**
 * Board Step 2 for CAPTURE entrance ("2. 読み取り"): on-device OCR execution, editable text, and title.
 */
@Composable
fun CaptureReadStepContent(
    state: CaptureUiState,
    onRunOcr: () -> Unit,
    onUpdateOcrText: (String) -> Unit,
    onUpdateTitle: (String) -> Unit,
    onProceedManualOnly: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isBusy = state.isCopyingImages || state.isRunningOcr || state.isExtractingCandidates

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.imagePaths.isNotEmpty()) {
            SharpTonalButton(
                text = if (state.ocrText.isBlank()) {
                    "写真から文字を読み取る（${state.imagePaths.size}枚）"
                } else {
                    "もう一度文字を読み取る（${state.imagePaths.size}枚）"
                },
                onClick = onRunOcr,
                enabled = !isBusy,
                icon = Icons.Default.TextFields,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("capture_run_ocr_button"),
            )
        }

        if (state.isRunningOcr || state.isExtractingCandidates) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            val label = when {
                state.isRunningOcr -> state.ocrProgressLabel
                state.isExtractingCandidates -> "端末内アルゴリズムで候補を作成中..."
                else -> ""
            }
            if (label.isNotBlank()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        SharpTextField(
            value = state.ocrText,
            onValueChange = onUpdateOcrText,
            label = "読み取った文字（ここで修正・追加入力できます）",
            placeholder = "OCR結果が表示されます。手入力もそのまま書けます。",
            minLines = 5,
            maxLines = 10,
            modifier = Modifier.testTag("capture_ocr_text_input"),
        )

        SharpTextField(
            value = state.title,
            onValueChange = onUpdateTitle,
            label = "書類のタイトル（空欄なら自動設定）",
            placeholder = "例：ごみ収集日程表",
            singleLine = true,
            modifier = Modifier.testTag("capture_title_input"),
        )

        if (state.imagePaths.isNotEmpty() || state.ocrText.isNotBlank()) {
            SharpTextLink(
                text = "候補を自動抽出せず手入力で「確かめる」へ →",
                onClick = onProceedManualOnly,
                enabled = !isBusy,
                modifier = Modifier.testTag("capture_save_manual_button"),
            )
        }

        val err = state.errorMessage
        val status = state.statusMessage
        if (err != null) {
            SharpFeedbackBlock(text = err, isError = true)
        } else if (status != null) {
            SharpFeedbackBlock(text = status, isError = false)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
