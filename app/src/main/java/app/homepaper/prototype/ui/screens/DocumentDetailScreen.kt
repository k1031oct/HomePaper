package app.homepaper.prototype.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.LocalDocumentImage
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpDangerTonalButton
import app.homepaper.prototype.ui.components.SharpDialog
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton
import app.homepaper.prototype.ui.components.ZoomableImageDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentDetailScreen(
    documentId: Long,
    viewModel: HomePaperViewModel,
    onNavigateBack: () -> Unit,
    onOpenReview: (Long) -> Unit,
) {
    val doc by viewModel.observeDocument(documentId).collectAsStateWithLifecycle(initialValue = null)
    var zoomStartIndex by remember { mutableStateOf<Int?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val currentDoc = doc
    val paths = remember(currentDoc) { currentDoc?.imagePaths().orEmpty() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("書類の詳細・原本", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
                actions = {
                    if (currentDoc != null) {
                        IconButton(onClick = { onOpenReview(currentDoc.id) }) {
                            Icon(Icons.Default.Edit, contentDescription = "確認・編集")
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "書類を削除",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        if (currentDoc == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("書類が見つかりませんでした。")
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(currentDoc.title, style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${DocumentType.fromNameOrDefault(currentDoc.docType).labelJa} ・ ${if (currentDoc.isConfirmed) "確定済み" else "未確認"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (paths.isNotEmpty()) {
                item {
                    SharpBlock(
                        color = MaterialTheme.colorScheme.surface,
                        padding = PaddingValues(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("原本画像 (${paths.size}ページ)", style = MaterialTheme.typography.titleMedium)
                            SharpTextLink(
                                text = "拡大表示",
                                onClick = { zoomStartIndex = 0 },
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(paths) { index, path ->
                                LocalDocumentImage(
                                    filePath = path,
                                    contentDescription = "原本 ${index + 1}ページ目",
                                    modifier = Modifier
                                        .size(width = 180.dp, height = 240.dp)
                                        .clickable { zoomStartIndex = index },
                                )
                            }
                        }
                    }
                }
            }

            item {
                SharpPrimaryButton(
                    text = if (currentDoc.isConfirmed) "登録内容・予定を編集" else "確認して登録する",
                    onClick = { onOpenReview(currentDoc.id) },
                    icon = Icons.Default.Edit,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surface,
                    padding = PaddingValues(14.dp),
                ) {
                    Text("保存テキスト（検索対象）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = currentDoc.ocrFullText.ifBlank { "保存されたテキストはありません。" },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }

    zoomStartIndex?.let { index ->
        ZoomableImageDialog(
            imagePaths = paths,
            initialIndex = index,
            onDismiss = { zoomStartIndex = null },
        )
    }

    if (showDeleteConfirm && currentDoc != null) {
        SharpDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = "書類を削除しますか？",
            buttons = {
                SharpTonalButton(text = "キャンセル", onClick = { showDeleteConfirm = false })
                SharpDangerTonalButton(
                    text = "削除",
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteDocument(currentDoc) { onNavigateBack() }
                    },
                )
            },
        ) {
            Text(
                text = "「${currentDoc.title}」とアプリ内に保存された原本画像・関連項目を削除します。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
