package app.homepaper.prototype.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackAvailability
import app.homepaper.prototype.domain.municipality.MunicipalityPackMapping
import app.homepaper.prototype.domain.municipality.NationalSourceCatalogParser
import app.homepaper.prototype.domain.municipality.PrefectureShardSummary
import app.homepaper.prototype.domain.municipality.SourceCatalogManifest
import app.homepaper.prototype.domain.municipality.SourceCatalogMunicipality
import app.homepaper.prototype.domain.municipality.SourceCatalogShardPayload
import app.homepaper.prototype.domain.municipality.SourceInventoryStatus
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.components.SharpChoiceChip
import app.homepaper.prototype.ui.components.SharpFeedbackBlock
import app.homepaper.prototype.ui.components.SharpPrimaryButton
import app.homepaper.prototype.ui.components.SharpTextField
import app.homepaper.prototype.ui.components.SharpTextLink
import app.homepaper.prototype.ui.components.SharpTonalButton

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NationalManifestSummaryCard(
    manifest: SourceCatalogManifest,
    fromCache: Boolean,
) {
    SharpBlock(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        padding = PaddingValues(14.dp),
        modifier = Modifier.testTag("national_manifest_summary_card"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Default.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "全国自治体一覧（${manifest.municipalityCount}自治体）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (fromCache) {
                SharpBadge(
                    text = "保存済",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        Text(
            text = "47都道府県・全${manifest.municipalityCount}自治体の公式ごみ収集ページ一覧（作成日: ${manifest.generatedAt}）。都道府県を選ぶと、その都道府県のデータだけを取得します。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SourceInventoryStatus.entries.forEach { status ->
                val (bg, fg) = statusColors(status)
                SharpBadge(
                    text = "${status.labelJa} ${manifest.countFor(status)}",
                    containerColor = bg,
                    contentColor = fg,
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RectangleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "※ 収集日データ未対応の自治体は「データ未対応（公式案内のみ）」として表示され、公式ページ・写真撮影・テキスト入力へ案内します。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(10.dp),
            )
        }
    }
}

@Composable
internal fun PrefectureRowCard(
    summary: PrefectureShardSummary,
    isCached: Boolean,
    hasConvertedPackInPrefecture: Boolean,
    onClick: () -> Unit,
) {
    SharpBlock(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onClick,
        modifier = Modifier.testTag("prefecture_row_${summary.prefectureCode}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SharpBadge(
                text = summary.prefectureCode,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary.prefecture,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${summary.municipalityCount}自治体",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (hasConvertedPackInPrefecture) {
                SharpBadge(
                    text = "データ対応あり",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (isCached) {
                SharpBadge(
                    text = "保存済",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PrefectureShardListContent(
    modifier: Modifier,
    prefecture: PrefectureShardSummary,
    shard: SourceCatalogShardPayload?,
    shardFromCache: Boolean,
    isLoading: Boolean,
    searchQuery: String,
    statusFilter: SourceInventoryStatus?,
    catalogItems: List<MunicipalityCatalogItem>,
    statusMessage: String?,
    errorMessage: String?,
    onBackToPrefectures: (() -> Unit)? = null,
    onSearchChange: (String) -> Unit,
    onStatusFilterChange: (SourceInventoryStatus?) -> Unit,
    onReloadPrefecture: () -> Unit,
    onSelectMunicipality: (SourceCatalogMunicipality) -> Unit,
    onNavigateCapture: () -> Unit,
) {
    val filteredMunicipalities = remember(shard, searchQuery, statusFilter) {
        if (shard == null) {
            emptyList()
        } else {
            NationalSourceCatalogParser.searchMunicipalities(
                municipalities = shard.municipalities,
                query = searchQuery,
                statusFilter = statusFilter,
            )
        }
    }

    val countsByStatus = remember(shard) {
        val map = mutableMapOf<SourceInventoryStatus, Int>()
        shard?.municipalities?.forEach { m ->
            map[m.inventoryStatus] = (map[m.inventoryStatus] ?: 0) + 1
        }
        map
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBackToPrefectures != null) {
            item {
                SharpTextLink(
                    text = "← 都道府県一覧へ戻る",
                    onClick = onBackToPrefectures,
                    modifier = Modifier.testTag("prefecture_back_to_list_link"),
                )
            }
        }

        item {
            SharpBlock(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                padding = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${prefecture.prefecture}（${shard?.municipalities?.size ?: prefecture.municipalityCount}自治体）",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (shardFromCache && shard != null) {
                        SharpBadge(
                            text = "端末キャッシュ",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Text(
                    text = "検索文字は端末内だけで照合され、外部へ送信されません。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (shard != null) {
                    Text(
                        text = "シャード作成日: ${shard.generatedAt} / SHA-256検証済み",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SharpTonalButton(
                        text = "この県を更新",
                        onClick = onReloadPrefecture,
                        enabled = !isLoading,
                        icon = Icons.Default.Refresh,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("prefecture_reload_button"),
                    )
                    SharpTonalButton(
                        text = "写真を撮る",
                        onClick = onNavigateCapture,
                        icon = Icons.Default.AddPhotoAlternate,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("prefecture_fallback_ocr_button"),
                    )
                }
            }
        }

        if (isLoading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }

        if (errorMessage != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SharpFeedbackBlock(text = errorMessage, isError = true)
                    SharpTonalButton(
                        text = "この県の再取得を試す",
                        onClick = onReloadPrefecture,
                        enabled = !isLoading,
                        icon = Icons.Default.Refresh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("prefecture_shard_retry_button"),
                    )
                }
            }
        } else if (statusMessage != null) {
            item { SharpFeedbackBlock(text = statusMessage, isError = false) }
        }

        if (shard != null) {
            item {
                SharpTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    label = "自治体名・コードで端末内検索",
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.testTag("national_municipality_search_input"),
                )
            }

            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SharpChoiceChip(
                        label = "すべて (${shard.municipalities.size})",
                        selected = statusFilter == null,
                        onClick = { onStatusFilterChange(null) },
                        modifier = Modifier.testTag("status_filter_all"),
                    )
                    SourceInventoryStatus.entries.forEach { status ->
                        val count = countsByStatus[status] ?: 0
                        SharpChoiceChip(
                            label = "${status.labelJa} ($count)",
                            selected = statusFilter == status,
                            onClick = {
                                onStatusFilterChange(if (statusFilter == status) null else status)
                            },
                            modifier = Modifier.testTag("status_filter_${status.wireName}"),
                        )
                    }
                }
            }

            if (filteredMunicipalities.isEmpty()) {
                item {
                    Text(
                        text = "条件に一致する自治体が見つかりません。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(filteredMunicipalities, key = { it.municipalityCode }) { item ->
                    val availability = remember(item, catalogItems) {
                        MunicipalityPackMapping.resolveAvailability(item, catalogItems)
                    }
                    SourceMunicipalityRowCard(
                        item = item,
                        availability = availability,
                        onClick = { onSelectMunicipality(item) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceMunicipalityRowCard(
    item: SourceCatalogMunicipality,
    availability: MunicipalityPackAvailability,
    onClick: () -> Unit,
) {
    val (statusBg, statusFg) = statusColors(item.inventoryStatus)
    val hasPack = availability is MunicipalityPackAvailability.PackAvailable

    SharpBlock(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        padding = PaddingValues(14.dp),
        onClick = onClick,
        modifier = Modifier.testTag("source_municipality_card_${item.municipalityCode}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.LocationCity,
                contentDescription = null,
                tint = if (hasPack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.municipality,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "自治体コード: ${item.municipalityCode} ・ 形式: ${item.displaySourceTypeJa}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SharpBadge(
                text = item.inventoryStatus.labelJa,
                containerColor = statusBg,
                contentColor = statusFg,
            )
            if (hasPack) {
                SharpBadge(
                    text = "収集日データ対応済み",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else {
                SharpBadge(
                    text = "データ未対応（公式案内のみ）",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            text = "ライセンス: ${item.displayLicenseName} / 対象期間: ${item.displayEffectivePeriod} / 確認日: ${item.displayCheckedAt}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourceMunicipalityDetailContent(
    modifier: Modifier,
    context: Context,
    item: SourceCatalogMunicipality,
    availability: MunicipalityPackAvailability,
    isLoadingPack: Boolean = false,
    statusMessage: String?,
    errorMessage: String?,
    onBackToPrefectureList: (() -> Unit)? = null,
    onOpenSchedulePack: (String) -> Unit,
    onRetryPack: (() -> Unit)? = null,
    onNavigateCapture: () -> Unit,
    onNavigateTextInput: () -> Unit = {},
) {
    val (statusBg, statusFg) = statusColors(item.inventoryStatus)
    val officialUrl = item.primaryOfficialUrl
    val hasOpenableOfficialUrl = isSafeWebUrl(officialUrl)
    val hasOpenableLicenseUrl = isSafeWebUrl(item.displayLicenseUrl)

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBackToPrefectureList != null) {
            item {
                SharpTextLink(
                    text = "← ${item.prefecture}の一覧へ戻る",
                    onClick = onBackToPrefectureList,
                    modifier = Modifier.testTag("source_detail_back_to_list_link"),
                )
            }
        }

        if (isLoadingPack) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }

        if (errorMessage != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SharpFeedbackBlock(text = errorMessage, isError = true)
                    if (availability is MunicipalityPackAvailability.PackAvailable && onRetryPack != null) {
                        SharpTonalButton(
                            text = "自治体データの取得を再試行",
                            onClick = onRetryPack,
                            enabled = !isLoadingPack,
                            icon = Icons.Default.Refresh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("source_detail_retry_pack_button"),
                        )
                    }
                }
            }
        } else if (statusMessage != null) {
            item { SharpFeedbackBlock(text = statusMessage, isError = false) }
        }

        item {
            SharpBlock(
                color = when (availability) {
                    is MunicipalityPackAvailability.PackAvailable -> MaterialTheme.colorScheme.primaryContainer
                    MunicipalityPackAvailability.SourceCatalogOnly -> MaterialTheme.colorScheme.surfaceContainerLow
                },
                padding = PaddingValues(16.dp),
            ) {
                Text(
                    text = "${item.prefecture} ${item.municipality}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SharpBadge(
                        text = item.inventoryStatus.labelJa,
                        containerColor = statusBg,
                        contentColor = statusFg,
                    )
                    SharpBadge(
                        text = "コード: ${item.municipalityCode}",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (availability is MunicipalityPackAvailability.PackAvailable) {
                        SharpBadge(
                            text = "収集日データ対応済み",
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        SharpBadge(
                            text = "データ未対応（公式案内のみ）",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }

                when (availability) {
                    is MunicipalityPackAvailability.PackAvailable -> {
                        Text(
                            text = "この自治体は確認済みの収集日データに対応しています。地区を選ぶと収集予定をそのまま登録できます。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        SharpPrimaryButton(
                            text = if (isLoadingPack) "自治体データを読み込み中..." else "自治体データから地区を選ぶ",
                            onClick = { onOpenSchedulePack(availability.packId) },
                            enabled = !isLoadingPack,
                            icon = Icons.Default.CheckCircle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("source_detail_open_pack_button"),
                        )
                    }

                    MunicipalityPackAvailability.SourceCatalogOnly -> {
                        val honestGuidance = when (item.inventoryStatus) {
                            SourceInventoryStatus.NOT_FOUND ->
                                "公式のごみ収集日データ・掲載ページは未発見（not_found）です。収集日データ未対応のため、紙カレンダーの撮影またはテキスト入力で登録してください。"
                            SourceInventoryStatus.NEEDS_REVIEW ->
                                "収集日データは未対応です（要確認: needs_review）。公式ページの形式・再利用条件の確認が未完了のため未変換です。公式ページを確認のうえ、写真撮影またはテキスト入力で登録できます。"
                            SourceInventoryStatus.CANDIDATE ->
                                "収集日データは未対応です（候補: candidate）。公式ページを確認のうえ、写真撮影またはテキスト入力で登録してください。"
                            SourceInventoryStatus.VERIFIED ->
                                "公式ページは確認済み（verified）ですが、収集日データへはまだ未変換です。公式ページを開くか、写真撮影・テキスト入力で登録してください。"
                        }
                        Text(
                            text = honestGuidance,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (hasOpenableOfficialUrl) {
                            SharpPrimaryButton(
                                text = "公式ページを開く",
                                onClick = { launchExternalUrl(context, officialUrl) },
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("source_detail_open_official_url_button"),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SharpTonalButton(
                                text = "写真を撮る",
                                onClick = onNavigateCapture,
                                icon = Icons.Default.AddPhotoAlternate,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("source_detail_ocr_button"),
                            )
                            SharpTonalButton(
                                text = "テキストで書く",
                                onClick = onNavigateTextInput,
                                icon = Icons.Default.Edit,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("source_detail_manual_button"),
                            )
                        }
                    }
                }
            }
        }

        item {
            SharpBlock(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                padding = PaddingValues(14.dp),
            ) {
                Text("公式出典メタデータ", style = MaterialTheme.typography.titleMedium)
                MetadataRow("カタログ状態", "${item.inventoryStatus.labelJa} (${item.inventoryStatus.wireName})")
                MetadataRow("データ形式", "${item.displaySourceTypeJa} (${item.sourceType})")
                MetadataRow("公式出典URL", officialUrl.ifBlank { SourceCatalogMunicipality.MISSING_FIELD_LABEL })
                MetadataRow("ライセンス", item.displayLicenseName)
                MetadataRow("再利用条件", item.displayReuseStatusJa)
                MetadataRow("対象期間", item.displayEffectivePeriod)
                MetadataRow("最終確認日", item.displayCheckedAt)
                MetadataRow("アダプタ分類", item.displayAdapterGroup)

                if (hasOpenableOfficialUrl || hasOpenableLicenseUrl) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasOpenableOfficialUrl) {
                            SharpTonalButton(
                                text = "出典URLを開く",
                                onClick = { launchExternalUrl(context, officialUrl) },
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (hasOpenableLicenseUrl) {
                            SharpTonalButton(
                                text = "ライセンス確認",
                                onClick = { launchExternalUrl(context, item.displayLicenseUrl) },
                                icon = Icons.AutoMirrored.Filled.OpenInNew,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        if (item.sources.isNotEmpty()) {
            item {
                SharpBlock(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    padding = PaddingValues(14.dp),
                ) {
                    Text("収録されている公式出典一覧（${item.sources.size}件）", style = MaterialTheme.typography.titleMedium)
                    item.sources.forEachIndexed { idx, src ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RectangleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = src.title.ifBlank { "出典 #${idx + 1}" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "形式: ${SourceCatalogMunicipality.formatSourceTypeLabel(src.sourceType)} / 対象期間: ${src.effectivePeriod.ifBlank { SourceCatalogMunicipality.MISSING_FIELD_LABEL }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "ライセンス: ${src.licenseName.ifBlank { SourceCatalogMunicipality.MISSING_FIELD_LABEL }} / 確認日: ${src.checkedAt.ifBlank { SourceCatalogMunicipality.MISSING_FIELD_LABEL }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (src.notes.isNotBlank()) {
                                    Text(
                                        text = "備考: ${src.notes}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (isSafeWebUrl(src.primaryUrl)) {
                                    SharpTonalButton(
                                        text = "この出典ページを開く",
                                        onClick = { launchExternalUrl(context, src.primaryUrl) },
                                        icon = Icons.AutoMirrored.Filled.OpenInNew,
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

@Composable
private fun MetadataRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun statusColors(status: SourceInventoryStatus): Pair<Color, Color> = when (status) {
    SourceInventoryStatus.VERIFIED ->
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    SourceInventoryStatus.CANDIDATE ->
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    SourceInventoryStatus.NEEDS_REVIEW ->
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    SourceInventoryStatus.NOT_FOUND ->
        MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
}

private fun isSafeWebUrl(url: String): Boolean =
    (url.startsWith("https://") || url.startsWith("http://")) && !url.contains("example.invalid")

private fun launchExternalUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        context.startActivity(intent)
    }
}
