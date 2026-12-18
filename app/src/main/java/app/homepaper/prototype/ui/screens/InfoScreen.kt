package app.homepaper.prototype.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInBrowser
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.homepaper.prototype.data.local.ContactEntity
import app.homepaper.prototype.data.local.FactEntity
import app.homepaper.prototype.domain.FactConfidence
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpChoiceChip
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextField
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoScreen(
    viewModel: HomePaperViewModel,
    onOpenDocumentDetail: (Long) -> Unit,
    onNavigateCapture: () -> Unit = {},
) {
    val facts by viewModel.confirmedFacts.collectAsStateWithLifecycle()
    val contacts by viewModel.confirmedContacts.collectAsStateWithLifecycle()
    val docs by viewModel.allDocuments.collectAsStateWithLifecycle()
    val docTitleById = remember(docs) { docs.associate { it.id to it.title } }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("すべて") }

    val categories = remember(facts) {
        listOf("すべて", "連絡先") + facts.map { it.category }.distinct().sorted()
    }

    val filteredContacts = remember(contacts, searchQuery, selectedCategory) {
        if (selectedCategory != "すべて" && selectedCategory != "連絡先") {
            emptyList()
        } else {
            val q = searchQuery.trim()
            if (q.isEmpty()) contacts else contacts.filter { c ->
                c.name.contains(q, true) ||
                    c.role.contains(q, true) ||
                    c.phone.contains(q, true) ||
                    c.address.contains(q, true) ||
                    c.note.contains(q, true)
            }
        }
    }

    val filteredFacts = remember(facts, searchQuery, selectedCategory) {
        if (selectedCategory == "連絡先") {
            emptyList()
        } else {
            val q = searchQuery.trim()
            facts.filter { f ->
                val catMatch = selectedCategory == "すべて" || f.category == selectedCategory
                val queryMatch = q.isEmpty() ||
                    f.itemName.contains(q, true) ||
                    f.value.contains(q, true) ||
                    f.category.contains(q, true) ||
                    f.note.contains(q, true)
                catMatch && queryMatch
            }
        }
    }

    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("連絡・メモ") },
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
            SharpTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = "項目・連絡先・電話番号を検索",
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "検索クリア")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("info_search_input"),
            )

            LazyRow(
                contentPadding = PaddingValues(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(categories) { cat ->
                    SharpChoiceChip(
                        label = cat,
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                    )
                }
            }

            if (filteredContacts.isEmpty() && filteredFacts.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (facts.isEmpty() && contacts.isEmpty()) {
                            "登録された連絡先やメモはまだありません。"
                        } else {
                            "条件に一致する情報が見つかりませんでした。"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (facts.isEmpty() && contacts.isEmpty()) {
                        SharpPrimaryButton(
                            text = "書類を撮って登録する",
                            onClick = onNavigateCapture,
                            modifier = Modifier.testTag("info_empty_capture_button"),
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (filteredContacts.isNotEmpty()) {
                        item {
                            Text(
                                text = "連絡先 (${filteredContacts.size})",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(filteredContacts, key = { "c_${it.id}" }) { contact ->
                            ContactBlock(
                                contact = contact,
                                sourceDocTitle = contact.documentId?.let { docTitleById[it] },
                                onDial = { phone ->
                                    val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
                                    runCatching { context.startActivity(dialIntent) }
                                },
                                onCopy = { label, text ->
                                    copyToClipboard(context, label, text)
                                },
                                onOpenUrl = { url ->
                                    val normalized = if (url.startsWith("http")) url else "https://$url"
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
                                    }
                                },
                                onOpenSourceDoc = { contact.documentId?.let(onOpenDocumentDetail) },
                            )
                        }
                    }

                    if (filteredFacts.isNotEmpty()) {
                        item {
                            Text(
                                text = "登録済みのメモ・情報 (${filteredFacts.size})",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        items(filteredFacts, key = { "f_${it.id}" }) { fact ->
                            FactBlock(
                                fact = fact,
                                sourceDocTitle = fact.documentId?.let { docTitleById[it] },
                                onCopy = { text -> copyToClipboard(context, fact.itemName, text) },
                                onOpenSourceDoc = { fact.documentId?.let(onOpenDocumentDetail) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactBlock(
    contact: ContactEntity,
    sourceDocTitle: String?,
    onDial: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenSourceDoc: () -> Unit,
) {
    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(14.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(contact.name.ifBlank { "名称未設定" }, style = MaterialTheme.typography.titleMedium)
            if (contact.role.isNotBlank()) {
                Text(
                    text = contact.role,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        if (contact.phone.isNotBlank()) {
            Text("電話: ${contact.phone}", style = MaterialTheme.typography.bodyLarge)
        }
        if (contact.email.isNotBlank()) {
            Text("メール: ${contact.email}", style = MaterialTheme.typography.bodyMedium)
        }
        if (contact.address.isNotBlank()) {
            Text("住所: ${contact.address}", style = MaterialTheme.typography.bodyMedium)
        }
        if (contact.url.isNotBlank()) {
            Text("URL: ${contact.url}", style = MaterialTheme.typography.bodyMedium)
        }
        if (contact.note.isNotBlank()) {
            Text(
                text = contact.note,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!sourceDocTitle.isNullOrBlank()) {
            SharpTextLink(
                text = "出典: $sourceDocTitle",
                onClick = onOpenSourceDoc,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (contact.phone.isNotBlank()) {
                SharpTonalButton(
                    text = "電話する",
                    onClick = { onDial(contact.phone) },
                    icon = Icons.Default.Call,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                SharpTonalButton(
                    text = "コピー",
                    onClick = { onCopy(contact.name, contact.phone) },
                    icon = Icons.Default.ContentCopy,
                    modifier = Modifier.weight(1f),
                )
            } else {
                val fallbackCopy = listOf(contact.name, contact.email, contact.url, contact.address)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                SharpTonalButton(
                    text = "コピー",
                    onClick = { onCopy(contact.name, fallbackCopy) },
                    icon = Icons.Default.ContentCopy,
                    modifier = Modifier.weight(1f),
                )
            }
            if (contact.url.isNotBlank()) {
                IconButton(
                    onClick = { onOpenUrl(contact.url) },
                    modifier = Modifier
                        .size(48.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Icon(
                        Icons.Default.OpenInBrowser,
                        contentDescription = "URLを開く",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FactBlock(
    fact: FactEntity,
    sourceDocTitle: String?,
    onCopy: (String) -> Unit,
    onOpenSourceDoc: () -> Unit,
) {
    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        padding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SharpBadge(text = fact.category)
            IconButton(onClick = { onCopy("${fact.itemName}: ${fact.value}") }) {
                Icon(Icons.Default.ContentCopy, contentDescription = "項目をコピー")
            }
        }

        Text(fact.itemName.ifBlank { "項目" }, style = MaterialTheme.typography.titleMedium)
        Text(fact.value.ifBlank { "（空欄）" }, style = MaterialTheme.typography.bodyLarge)

        if (fact.note.isNotBlank()) {
            Text(
                text = fact.note,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val sourceLine = buildString {
            if (!sourceDocTitle.isNullOrBlank()) append("出典: $sourceDocTitle")
            if (fact.sourcePage != null) append(" (P${fact.sourcePage})")
            if (isNotEmpty()) append(" ・ ")
            append("確信度: ${FactConfidence.fromNameOrDefault(fact.confidence).labelJa}")
        }
        SharpTextLink(
            text = sourceLine,
            onClick = onOpenSourceDoc,
        )
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "クリップボードにコピーしました", Toast.LENGTH_SHORT).show()
}
