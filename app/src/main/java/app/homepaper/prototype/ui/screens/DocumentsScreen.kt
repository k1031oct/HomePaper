package app.homepaper.prototype.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import app.homepaper.prototype.data.guide.GuideScreenKeys
import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.domain.DocumentType
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.InlineFirstVisitGuide
import app.homepaper.prototype.ui.components.LocalDocumentImage
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextField
import app.homepaper.prototype.ui.components.SharpTextLink
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentsScreen(
    viewModel: HomePaperViewModel,
    onOpenDocumentDetail: (Long) -> Unit,
    onOpenReview: (Long) -> Unit,
    onNavigateCapture: () -> Unit = {},
) {
    val allDocs by viewModel.allDocuments.collectAsStateWithLifecycle()
    val guideState by viewModel.guideState.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }

    val filteredDocs = remember(allDocs, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            allDocs
        } else {
            allDocs.filter { doc ->
                doc.title.contains(q, ignoreCase = true) ||
                    doc.ocrFullText.contains(q, ignoreCase = true) ||
                    DocumentType.fromNameOrDefault(doc.docType).labelJa.contains(q, ignoreCase = true)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("書類・メモ", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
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
            if (guideState.shouldShowGuide(GuideScreenKeys.DOCUMENTS)) {
                InlineFirstVisitGuide(
                    text = "撮った書類やテキスト登録の原文メモをキーワードでまとめて検索できます。",
                    onDismiss = { viewModel.dismissScreenGuide(GuideScreenKeys.DOCUMENTS) },
                    testTag = "guide_documents",
                )
            }

            SharpTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "検索をクリア")
                        }
                    }
                },
                label = "タイトルや文字で検索",
                singleLine = true,
                modifier = Modifier.testTag("documents_ocr_search_input"),
            )

            if (filteredDocs.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (allDocs.isEmpty()) {
                            "まだ書類やメモが登録されていません。"
                        } else {
                            "「$query」に一致する書類が見つかりませんでした。"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (allDocs.isEmpty()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        SharpPrimaryButton(
                            text = "書類を撮って登録する",
                            onClick = onNavigateCapture,
                            modifier = Modifier.testTag("documents_empty_capture_button"),
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filteredDocs, key = { it.id }) { doc ->
                        DocumentListRowBlock(
                            doc = doc,
                            highlightQuery = query.trim(),
                            onClick = { onOpenDocumentDetail(doc.id) },
                            onReviewClick = { onOpenReview(doc.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentListRowBlock(
    doc: DocumentEntity,
    highlightQuery: String,
    onClick: () -> Unit,
    onReviewClick: () -> Unit,
) {
    val paths = remember(doc.imagePathsJoined) { doc.imagePaths() }
    val dateStr = remember(doc.importedAtEpochMillis) {
        SimpleDateFormat("yyyy/MM/dd", Locale.JAPAN).format(Date(doc.importedAtEpochMillis))
    }
    val snippet = remember(doc.ocrFullText, highlightQuery) {
        extractSearchSnippet(doc.ocrFullText, highlightQuery)
    }

    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(14.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (paths.isNotEmpty()) {
                LocalDocumentImage(
                    filePath = paths.first(),
                    contentDescription = "${doc.title} のサムネイル",
                    maxDimensionPx = 300,
                    modifier = Modifier.size(width = 64.dp, height = 84.dp),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 64.dp, height = 84.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SharpBadge(
                        text = if (doc.isConfirmed) "登録済" else "確認待ち",
                        containerColor = if (doc.isConfirmed) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (doc.isConfirmed) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    )
                    val countLabel = if (paths.isEmpty()) "テキスト登録" else "${paths.size}枚"
                    Text(
                        text = "${DocumentType.fromNameOrDefault(doc.docType).labelJa} ・ $countLabel ・ $dateStr",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )

                if (snippet.isNotBlank()) {
                    Text(
                        text = snippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }

                if (!doc.isConfirmed) {
                    SharpTextLink(
                        text = "確かめて登録する →",
                        onClick = onReviewClick,
                    )
                }
            }
        }
    }
}

private fun extractSearchSnippet(ocrText: String, query: String): String {
    val clean = ocrText.replace("\n", " ").trim()
    if (clean.isEmpty()) return ""
    if (query.isBlank()) return clean.take(90)
    val idx = clean.indexOf(query, ignoreCase = true)
    if (idx < 0) return clean.take(90)
    val start = (idx - 20).coerceAtLeast(0)
    val end = (idx + query.length + 60).coerceAtMost(clean.length)
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < clean.length) "…" else ""
    return "$prefix${clean.substring(start, end)}$suffix"
}
