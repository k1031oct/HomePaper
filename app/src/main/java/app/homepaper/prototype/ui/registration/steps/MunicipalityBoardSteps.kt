package app.homepaper.prototype.ui.registration.steps

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.data.local.MunicipalitySubscriptionEntity
import app.homepaper.prototype.domain.municipality.MunicipalityArea
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityExceptionAction
import app.homepaper.prototype.domain.municipality.MunicipalityPackMapping
import app.homepaper.prototype.domain.municipality.MunicipalityPackPayload
import app.homepaper.prototype.domain.municipality.MunicipalityRuleConverter
import app.homepaper.prototype.domain.municipality.MunicipalityRuleKind
import app.homepaper.prototype.domain.municipality.MunicipalityUpdatePlan
import app.homepaper.prototype.domain.municipality.PrefectureShardSummary
import app.homepaper.prototype.domain.municipality.SourceCatalogMunicipality
import app.homepaper.prototype.domain.registration.MunicipalityConflictChoice
import app.homepaper.prototype.ui.MunicipalityUiState
import app.homepaper.prototype.ui.NationalCatalogUiState
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpChoiceChip
import app.homepaper.prototype.ui.components.SharpFeedbackBlock
import app.homepaper.prototype.ui.components.SharpTextField
import app.homepaper.prototype.ui.components.SharpTonalButton
import app.homepaper.prototype.ui.screens.NationalManifestSummaryCard
import app.homepaper.prototype.ui.screens.PrefectureRowCard
import app.homepaper.prototype.ui.screens.PrefectureShardListContent
import app.homepaper.prototype.ui.screens.SourceMunicipalityDetailContent

/**
 * Board Step 1 for MUNICIPALITY entrance ("1. 自治体"):
 * pack catalog + 47-prefecture national source catalog + honest unsupported fallback.
 */
@Composable
fun MunicipalitySelectStepContent(
    municipalityState: MunicipalityUiState,
    nationalState: NationalCatalogUiState,
    catalog: List<MunicipalityCatalogItem>,
    cachedPackIds: Set<String>,
    cachedPrefectureCodes: Set<String>,
    subscriptionsById: Map<String, MunicipalitySubscriptionEntity>,
    transportLabel: String,
    onRefreshCatalog: () -> Unit,
    onRetryLoadPack: () -> Unit,
    onCatalogSearchChange: (String) -> Unit,
    onPrefectureSearchChange: (String) -> Unit,
    onSelectPrefecture: (PrefectureShardSummary) -> Unit,
    onClearPrefecture: () -> Unit,
    onReloadPrefecture: (PrefectureShardSummary) -> Unit,
    onNationalSearchChange: (String) -> Unit,
    onNationalStatusFilterChange: (app.homepaper.prototype.domain.municipality.SourceInventoryStatus?) -> Unit,
    onSelectSourceMunicipality: (SourceCatalogMunicipality) -> Unit,
    onClearSourceMunicipality: () -> Unit,
    onOpenSchedulePack: (String) -> Unit,
    onSelectCatalogPack: (MunicipalityCatalogItem) -> Unit,
    onSwitchToCapture: () -> Unit,
    onSwitchToTextInput: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val selectedSourceMunicipality = nationalState.selectedMunicipality
    val selectedPrefecture = nationalState.selectedPrefecture

    when {
        selectedSourceMunicipality != null -> {
            val availability = remember(selectedSourceMunicipality, catalog) {
                MunicipalityPackMapping.resolveAvailability(selectedSourceMunicipality, catalog)
            }
            SourceMunicipalityDetailContent(
                modifier = modifier.fillMaxSize(),
                context = context,
                item = selectedSourceMunicipality,
                availability = availability,
                isLoadingPack = municipalityState.isLoadingPack,
                statusMessage = municipalityState.statusMessage ?: nationalState.statusMessage,
                errorMessage = municipalityState.errorMessage ?: nationalState.errorMessage,
                onBackToPrefectureList = onClearSourceMunicipality,
                onOpenSchedulePack = onOpenSchedulePack,
                onRetryPack = onRetryLoadPack,
                onNavigateCapture = onSwitchToCapture,
                onNavigateTextInput = onSwitchToTextInput,
            )
        }

        selectedPrefecture != null -> {
            PrefectureShardListContent(
                modifier = modifier.fillMaxSize(),
                prefecture = selectedPrefecture,
                shard = nationalState.loadedShard,
                shardFromCache = nationalState.shardFromCache,
                isLoading = nationalState.isLoadingPrefectureShard,
                searchQuery = nationalState.municipalitySearchQuery,
                statusFilter = nationalState.statusFilter,
                catalogItems = catalog,
                statusMessage = nationalState.statusMessage,
                errorMessage = nationalState.errorMessage,
                onBackToPrefectures = onClearPrefecture,
                onSearchChange = onNationalSearchChange,
                onStatusFilterChange = onNationalStatusFilterChange,
                onReloadPrefecture = { onReloadPrefecture(selectedPrefecture) },
                onSelectMunicipality = onSelectSourceMunicipality,
                onNavigateCapture = onSwitchToCapture,
            )
        }

        else -> {
            val realSchedulePacks = remember(catalog) {
                catalog.filter { !it.isFictional && it.isImportablePack }
            }
            val filteredRealPacks = remember(realSchedulePacks, municipalityState.catalogSearchQuery) {
                val q = MunicipalityRuleConverter.normalizeForSearch(municipalityState.catalogSearchQuery)
                if (q.isBlank()) {
                    realSchedulePacks
                } else {
                    val terms = q.split(" ").filter { it.isNotEmpty() }
                    realSchedulePacks.filter { item ->
                        val haystack = MunicipalityRuleConverter.normalizeForSearch(
                            listOf(item.displayName, item.prefecture, item.municipalityCode, item.municipalityId)
                                .joinToString(" "),
                        )
                        terms.all { haystack.contains(it) }
                    }
                }
            }
            val fictionalDemoPacks = remember(catalog) {
                catalog.filter { it.isFictional && it.isImportablePack }
            }
            val convertedPackPrefCodes = remember(realSchedulePacks) {
                val codes = mutableSetOf<String>()
                realSchedulePacks.forEach { item ->
                    val d = item.municipalityCode.trim().takeWhile { it.isDigit() }
                    if (d.length >= 2) {
                        codes.add(d.take(2))
                    } else {
                        val idD = item.municipalityId.takeWhile { it.isDigit() }
                        if (idD.length >= 2) codes.add(idD.take(2))
                    }
                }
                codes
            }
            val filteredPrefectures = remember(nationalState.manifest, nationalState.prefectureSearchQuery) {
                val list = nationalState.manifest?.prefectures.orEmpty()
                val q = MunicipalityRuleConverter.normalizeForSearch(nationalState.prefectureSearchQuery)
                if (q.isBlank()) {
                    list
                } else {
                    list.filter { pref ->
                        MunicipalityRuleConverter.normalizeForSearch(pref.prefecture).contains(q) ||
                            pref.prefectureCode.contains(q)
                    }
                }
            }

            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    SharpBlock(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        padding = PaddingValues(14.dp),
                    ) {
                        Text(
                            text = "読み取り専用の全国自治体一覧・収集日データ",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "選択した都道府県や自治体データだけを端末内へ保存します。検索文字・地区・書類は外部へ送信しません（$transportLabel）。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        SharpTonalButton(
                            text = "一覧を更新",
                            onClick = onRefreshCatalog,
                            enabled = !municipalityState.isLoadingCatalog && !nationalState.isLoadingManifest,
                            icon = Icons.Default.Refresh,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("municipality_refresh_catalog_button"),
                        )
                    }
                }

                if (municipalityState.isLoadingCatalog || municipalityState.isLoadingPack || nationalState.isLoadingManifest) {
                    item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                }

                val errMsg = municipalityState.errorMessage ?: nationalState.errorMessage
                val statusMsg = municipalityState.statusMessage ?: nationalState.statusMessage
                val canRetryPack = municipalityState.errorMessage != null &&
                    municipalityState.selectedCatalog != null &&
                    municipalityState.loadedPayload == null
                if (errMsg != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SharpFeedbackBlock(
                                text = "$errMsg\n通信できない場合も、保存済みデータや「撮る」「テキストで書く」が利用できます。",
                                isError = true,
                            )
                            SharpTonalButton(
                                text = if (canRetryPack) "選択した自治体を再試行" else "一覧の取得を再試行",
                                onClick = if (canRetryPack) onRetryLoadPack else onRefreshCatalog,
                                enabled = !municipalityState.isLoadingCatalog &&
                                    !municipalityState.isLoadingPack &&
                                    !nationalState.isLoadingManifest,
                                icon = Icons.Default.Refresh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("municipality_select_retry_button"),
                            )
                        }
                    }
                } else if (statusMsg != null) {
                    item { SharpFeedbackBlock(text = statusMsg, isError = false) }
                }

                if (!municipalityState.isLoadingCatalog &&
                    !nationalState.isLoadingManifest &&
                    realSchedulePacks.isEmpty() &&
                    nationalState.manifest == null &&
                    errMsg == null
                ) {
                    item {
                        SharpBlock(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            padding = PaddingValues(14.dp),
                        ) {
                            Text(
                                text = "自治体データがまだ読み込まれていません。通信環境をご確認のうえ再読み込みをお試しください。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SharpTonalButton(
                                text = "再読み込み",
                                onClick = onRefreshCatalog,
                                icon = Icons.Default.Refresh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("municipality_empty_reload_button"),
                            )
                        }
                    }
                }

                if (realSchedulePacks.isNotEmpty()) {
                    item {
                        Text(
                            text = "収集日データ対応済み（実在自治体・${realSchedulePacks.size}件）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    item {
                        SharpTextField(
                            value = municipalityState.catalogSearchQuery,
                            onValueChange = onCatalogSearchChange,
                            label = "対応済み自治体名で絞り込み",
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.testTag("municipality_pack_catalog_search_input"),
                        )
                    }
                    items(filteredRealPacks, key = { "pack_${it.municipalityId}" }) { item ->
                        CatalogPackRow(
                            item = item,
                            subscription = subscriptionsById[item.municipalityId],
                            isCached = item.municipalityId in cachedPackIds,
                            isSelected = municipalityState.selectedCatalog?.municipalityId == item.municipalityId,
                            onClick = { onSelectCatalogPack(item) },
                        )
                    }
                }

                val manifest = nationalState.manifest
                if (manifest != null) {
                    item {
                        NationalManifestSummaryCard(
                            manifest = manifest,
                            fromCache = nationalState.manifestFromCache,
                        )
                    }
                    item {
                        SharpTextField(
                            value = nationalState.prefectureSearchQuery,
                            onValueChange = onPrefectureSearchChange,
                            label = "都道府県名・コードで絞り込み（全${manifest.prefectures.size}都道府県）",
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.testTag("national_prefecture_search_input"),
                        )
                    }
                    items(filteredPrefectures, key = { "pref_${it.prefectureCode}" }) { pref ->
                        PrefectureRowCard(
                            summary = pref,
                            isCached = pref.prefectureCode in cachedPrefectureCodes,
                            hasConvertedPackInPrefecture = pref.prefectureCode in convertedPackPrefCodes,
                            onClick = { onSelectPrefecture(pref) },
                        )
                    }
                }

                if (fictionalDemoPacks.isNotEmpty()) {
                    item {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .testTag("fictional_demo_section_header"),
                        ) {
                            Text(
                                text = "デモ（架空データ・形式検証用）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "全国1,741実在自治体一覧とは完全に分離された架空サンプルです。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(fictionalDemoPacks, key = { "demo_${it.municipalityId}" }) { item ->
                        CatalogPackRow(
                            item = item,
                            subscription = subscriptionsById[item.municipalityId],
                            isCached = item.municipalityId in cachedPackIds,
                            isSelected = municipalityState.selectedCatalog?.municipalityId == item.municipalityId,
                            onClick = { onSelectCatalogPack(item) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogPackRow(
    item: MunicipalityCatalogItem,
    subscription: MunicipalitySubscriptionEntity?,
    isCached: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val hasUpdate = subHasUpdate(subscription, item)
    SharpBlock(
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        padding = PaddingValues(14.dp),
        onClick = onClick,
        modifier = Modifier.testTag("municipality_catalog_card_${item.municipalityId}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.LocationCity,
                contentDescription = null,
                tint = if (item.isFictional) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = "${item.prefecture} ・ ${item.areaCount}地区 ・ v${item.packVersion}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (item.isFictional) {
                SharpBadge(
                    text = "架空・形式検証用（実在しません）",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            if (hasUpdate) {
                SharpBadge(
                    text = "更新あり v${subscription?.installedPackVersion}→v${item.packVersion}",
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            } else if (subscription != null) {
                SharpBadge(
                    text = "登録済: ${subscription.areaName}",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (isCached) {
                SharpBadge(
                    text = "端末キャッシュ済",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            SharpBadge(
                text = if (item.exceptionsIncluded) "休止/例外あり" else "例外未収録",
                containerColor = if (item.exceptionsIncluded) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.errorContainer
                },
                contentColor = if (item.exceptionsIncluded) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
            )
        }
        Text(
            text = "出典: ${item.sourceName} / ${item.licenseName}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun subHasUpdate(
    subscription: MunicipalitySubscriptionEntity?,
    item: MunicipalityCatalogItem,
): Boolean = subscription != null && MunicipalityRuleConverter.hasNewerPack(
    installedVersion = subscription.installedPackVersion,
    catalogVersion = item.packVersion,
    installedHash = subscription.installedPackHash,
    catalogHash = item.packHash,
)

/**
 * Board Step 2 for MUNICIPALITY entrance ("2. 地区"):
 * shows source/license/exceptions metadata and searchable town/area selector.
 */
@Composable
fun MunicipalityAreaStepContent(
    catalogItem: MunicipalityCatalogItem,
    payload: MunicipalityPackPayload?,
    loadedFromCache: Boolean,
    isLoadingPack: Boolean,
    searchQuery: String,
    selectedAreaId: String?,
    statusMessage: String?,
    errorMessage: String?,
    onReloadPack: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectArea: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val filteredAreas = remember(payload, searchQuery) {
        if (payload == null) emptyList() else MunicipalityRuleConverter.searchAreas(payload.areas, searchQuery)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (catalogItem.isFictional) {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    padding = PaddingValues(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.Warning, contentDescription = "架空データ注意")
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "【架空・形式検証用】実在の自治体ではありません",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "毎週・第n曜日・最終曜日・休止日・振替日の形式検証用サンプルです。",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        if (isLoadingPack) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }
        if (errorMessage != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SharpFeedbackBlock(text = errorMessage, isError = true)
                    SharpTonalButton(
                        text = "パックの再取得を試す",
                        onClick = onReloadPack,
                        enabled = !isLoadingPack,
                        icon = Icons.Default.Refresh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("municipality_area_retry_button"),
                    )
                }
            }
        } else if (statusMessage != null) {
            item { SharpFeedbackBlock(text = statusMessage, isError = false) }
        }

        item {
            SourceAndLicenseBlock(
                context = context,
                catalogItem = catalogItem,
                payload = payload,
                loadedFromCache = loadedFromCache,
                isLoading = isLoadingPack,
                onReloadPack = onReloadPack,
            )
        }

        if (payload != null) {
            if (selectedAreaId == null) {
                item {
                    SharpFeedbackBlock(
                        text = "下のリストからお住まいの地区を1つ選んでください。地区を選ぶと「確かめるへ」へ進めます。",
                        isError = false,
                    )
                }
            }
            item {
                SharpTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    label = "町名・地区・ローマ字で検索（全${payload.areas.size}地区）",
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.testTag("municipality_area_search_input"),
                )
            }
            if (filteredAreas.isEmpty()) {
                item {
                    Text(
                        text = "「$searchQuery」に一致する地区が見つかりません。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(filteredAreas, key = { it.areaId }) { area ->
                    val isSelected = area.areaId == selectedAreaId
                    SharpBlock(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        padding = PaddingValues(12.dp),
                        onClick = { onSelectArea(area.areaId) },
                        modifier = Modifier.testTag("municipality_area_row_${area.areaId}"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(20.dp)
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                    ),
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "選択中",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = area.areaName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                )
                                if (area.aliases.isNotEmpty()) {
                                    val normalizedQuery = MunicipalityRuleConverter.normalizeForSearch(searchQuery)
                                    val displayAliases = if (normalizedQuery.isNotBlank()) {
                                        area.aliases.filter {
                                            MunicipalityRuleConverter.normalizeForSearch(it).contains(normalizedQuery)
                                        }.ifEmpty { area.aliases.take(3) }
                                    } else {
                                        area.aliases.take(4)
                                    }
                                    val suffix = if (normalizedQuery.isBlank() && area.aliases.size > 4) {
                                        " ほか全${area.aliases.size}区域"
                                    } else {
                                        ""
                                    }
                                    Text(
                                        text = displayAliases.joinToString(" / ") + suffix,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (normalizedQuery.isNotBlank()) 3 else 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Board Step 3 for MUNICIPALITY entrance ("3. 確かめる"):
 * shows rules/exceptions preview, non-registrable notices, and per-rule user-edit conflict choices BEFORE saving.
 */
@Composable
fun MunicipalityReviewStepContent(
    payload: MunicipalityPackPayload?,
    area: MunicipalityArea?,
    previewPlan: MunicipalityUpdatePlan?,
    conflictChoices: Map<Long, MunicipalityConflictChoice>,
    onChoiceChange: (Long, MunicipalityConflictChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (payload == null || area == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "確認する地区を選択してください。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val registrableRules = remember(area) { area.rules.filter { it.isRegistrableConfirmedRule } }
    val registrableExceptions = remember(area) { area.exceptions.filter { it.isRegistrableConfirmedException } }
    val nonRegistrableNotices = remember(area) { MunicipalityRuleConverter.extractNonRegistrableNotices(area) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SharpBlock(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                padding = PaddingValues(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "${payload.displayName} / ${area.areaName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "収集ルール ${registrableRules.size}件 ・ 休止/振替例外 ${registrableExceptions.size}件",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                Text(
                    text = "※ 写真・テキストから登録した予定は上書きされません。問題なければ下の「登録する」を押してください。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (previewPlan != null && previewPlan.userModifiedCandidates.isNotEmpty()) {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    padding = PaddingValues(14.dp),
                ) {
                    Text(
                        text = "手動編集済みルールの扱いを選択（${previewPlan.userModifiedCandidates.size}件）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "ご自身で編集した予定は自動上書きしません。各項目について「新データを適用」か「手動編集を維持」を選んでください。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    previewPlan.userModifiedCandidates.forEach { candidate ->
                        val selected = conflictChoices[candidate.existingRule.id]
                            ?: MunicipalityConflictChoice.KEEP_USER_EDIT
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RectangleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = candidate.existingRule.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = candidate.changeSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SharpChoiceChip(
                                        label = "新データを適用",
                                        selected = selected == MunicipalityConflictChoice.APPLY_INCOMING,
                                        onClick = {
                                            onChoiceChange(
                                                candidate.existingRule.id,
                                                MunicipalityConflictChoice.APPLY_INCOMING,
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    SharpChoiceChip(
                                        label = "手動編集を維持",
                                        selected = selected == MunicipalityConflictChoice.KEEP_USER_EDIT,
                                        onClick = {
                                            onChoiceChange(
                                                candidate.existingRule.id,
                                                MunicipalityConflictChoice.KEEP_USER_EDIT,
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (registrableRules.isEmpty()) {
            item {
                SharpFeedbackBlock(
                    text = "この地区には自動登録できる収集ルールが含まれていないため登録できません。別の地区を選ぶか、「撮る」「テキストで書く」をご利用ください。",
                    isError = true,
                )
            }
        } else {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    padding = PaddingValues(14.dp),
                ) {
                    Text("登録される収集ルール", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    registrableRules.forEach { spec ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RectangleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(spec.category, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Text(
                                    text = buildString {
                                        append(MunicipalityRuleConverter.describeRuleSpec(spec))
                                        if (spec.note.isNotBlank()) append("（${spec.note}）")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (registrableExceptions.isNotEmpty()) {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    padding = PaddingValues(14.dp),
                ) {
                    Text(
                        text = "収録されている休止・振替例外（${registrableExceptions.size}件）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    registrableExceptions.take(8).forEach { ex ->
                        val actionLabel = if (ex.action == MunicipalityExceptionAction.MOVED) {
                            "振替 → ${ex.movedToDate}"
                        } else {
                            "休止"
                        }
                        Text(
                            text = "・${ex.date} ${ex.category}（$actionLabel）${if (ex.note.isNotBlank()) " ${ex.note}" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (registrableExceptions.size > 8) {
                        Text(
                            text = "ほか ${registrableExceptions.size - 8} 件の例外を含む",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (nonRegistrableNotices.isNotEmpty()) {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    padding = PaddingValues(14.dp),
                ) {
                    Text(
                        text = "要問い合わせ・自動登録対象外の原文記載（${nonRegistrableNotices.size}件）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "※ 以下の項目は確定ルール・通知には自動登録されません。自治体公式案内をご確認ください。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    nonRegistrableNotices.forEach { notice ->
                        val prefix = when (notice.kind) {
                            MunicipalityRuleKind.UNKNOWN_INQUIRY_REQUIRED -> "【要問い合わせ】"
                            MunicipalityRuleKind.SEASONAL_EXCEPTION_ORIGINAL_TEXT -> "【季節・例外原文】"
                            else -> "【要確認】"
                        }
                        Text(
                            text = "・$prefix ${notice.category}: ${notice.originalText.ifBlank { "自治体へ要問い合わせ" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceAndLicenseBlock(
    context: Context,
    catalogItem: MunicipalityCatalogItem,
    payload: MunicipalityPackPayload?,
    loadedFromCache: Boolean,
    isLoading: Boolean,
    onReloadPack: () -> Unit,
) {
    val sourceName = payload?.source?.name ?: catalogItem.sourceName
    val sourceUrl = payload?.source?.url ?: catalogItem.sourceUrl
    val licenseName = payload?.source?.license ?: catalogItem.licenseName
    val licenseUrl = payload?.source?.licenseUrl ?: catalogItem.licenseUrl
    val validFrom = payload?.source?.validFrom ?: catalogItem.validFrom
    val validTo = payload?.source?.validTo ?: catalogItem.validTo
    val lastVerifiedAt = payload?.source?.lastVerifiedAt ?: catalogItem.lastVerifiedAt
    val exceptionsIncluded = payload?.source?.exceptionsIncluded ?: catalogItem.exceptionsIncluded
    val exceptionNote = payload?.source?.exceptionNote.orEmpty()

    SharpBlock(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        padding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("出典・ライセンス・適用期間", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (loadedFromCache) {
                SharpBadge(
                    text = "キャッシュ利用",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        Text("出典: $sourceName / $licenseName", style = MaterialTheme.typography.bodySmall)
        Text(
            text = "適用期間: $validFrom 〜 $validTo（確認日: $lastVerifiedAt / v${catalogItem.packVersion}）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            color = if (exceptionsIncluded) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
            shape = RectangleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (exceptionsIncluded) {
                    exceptionNote.ifBlank { "休止日・振替例外が収録されています。" }
                } else {
                    "例外未収録（祝日・年末年始の例外は元CSVに含まれていません）${if (exceptionNote.isNotBlank()) "\n$exceptionNote" else ""}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (exceptionsIncluded) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
                modifier = Modifier.padding(10.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isOpenableWebUrl(sourceUrl)) {
                SharpTonalButton(
                    text = "出典",
                    onClick = { openExternalUrl(context, sourceUrl) },
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    modifier = Modifier.weight(1f),
                )
            }
            if (isOpenableWebUrl(licenseUrl)) {
                SharpTonalButton(
                    text = "規約",
                    onClick = { openExternalUrl(context, licenseUrl) },
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    modifier = Modifier.weight(1f),
                )
            }
            SharpTonalButton(
                text = "再取得",
                onClick = onReloadPack,
                enabled = !isLoading,
                icon = Icons.Default.Refresh,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun isOpenableWebUrl(url: String): Boolean =
    (url.startsWith("https://") || url.startsWith("http://")) && !url.contains("example.invalid")

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
