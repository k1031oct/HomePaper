package app.homepaper.prototype.data.municipality

import app.homepaper.prototype.data.local.HomePaperDao
import app.homepaper.prototype.data.local.SourceCatalogShardCacheEntity
import app.homepaper.prototype.domain.municipality.MunicipalityRuleConverter
import app.homepaper.prototype.domain.municipality.NationalSourceCatalogParser
import app.homepaper.prototype.domain.municipality.SourceCatalogManifest
import app.homepaper.prototype.domain.municipality.SourceCatalogShardDocument
import app.homepaper.prototype.domain.municipality.SourceCatalogShardPayload
import app.homepaper.prototype.domain.municipality.SourceCatalogValidationResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface SourceCatalogShardStore {
    suspend fun getShard(docId: String): SourceCatalogShardCacheEntity?
    suspend fun saveShard(shard: SourceCatalogShardCacheEntity)
    fun observeCachedDocIds(): Flow<List<String>>
}

class RoomSourceCatalogShardStore(
    private val dao: HomePaperDao,
) : SourceCatalogShardStore {
    override suspend fun getShard(docId: String): SourceCatalogShardCacheEntity? =
        dao.getSourceCatalogShard(docId)

    override suspend fun saveShard(shard: SourceCatalogShardCacheEntity) {
        dao.upsertSourceCatalogShard(shard)
    }

    override fun observeCachedDocIds(): Flow<List<String>> =
        dao.observeCachedSourceCatalogDocIds()
}

data class SourceManifestSyncOutcome(
    val manifest: SourceCatalogManifest? = null,
    val computedSha256Hex: String = "",
    val fromCache: Boolean = false,
    val skippedDueToWeeklyThrottle: Boolean = false,
    val fetchedAtEpochMillis: Long = 0L,
    val errorMessage: String? = null,
)

data class PrefectureShardFetchOutcome(
    val shard: SourceCatalogShardPayload? = null,
    val computedSha256Hex: String = "",
    val fromCache: Boolean = false,
    val fetchedAtEpochMillis: Long = 0L,
    val errorMessage: String? = null,
)

/**
 * Repository managing read-only fetch, raw UTF-8 SHA-256 verification, Room caching,
 * weekly auto-refresh throttling, and offline cache fallback for the national official
 * source catalog (`manifest` + selected prefecture shard `01`..`47`).
 *
 * PRIVACY GUARANTEE:
 * - Only ever requests `"manifest"` or a 2-digit prefecture code `"01"`..`"47"`.
 * - NEVER transmits municipality search queries, town/district selections, or user data.
 */
class NationalSourceCatalogRepository(
    private val packSource: MunicipalityPackSource,
    private val store: SourceCatalogShardStore,
) {
    val cachedPrefectureCodes: Flow<Set<String>> = store.observeCachedDocIds().map { ids ->
        ids.filter { it != MunicipalityDataConfig.SOURCE_CATALOG_MANIFEST_DOC_ID }.toSet()
    }

    suspend fun loadManifest(
        forceRefresh: Boolean,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): SourceManifestSyncOutcome {
        val manifestId = MunicipalityDataConfig.SOURCE_CATALOG_MANIFEST_DOC_ID
        val cached = store.getShard(manifestId)

        if (!forceRefresh && cached != null &&
            !MunicipalityRuleConverter.shouldAutoCheckUpdates(
                lastCheckedEpochMillis = cached.fetchedAtEpochMillis,
                nowEpochMillis = nowEpochMillis,
                minIntervalMillis = MunicipalityDataConfig.AUTO_REFRESH_MIN_INTERVAL_MILLIS,
            )
        ) {
            val validation = NationalSourceCatalogParser.parseAndValidateManifest(cached.toDocument())
            if (validation is SourceCatalogValidationResult.Valid) {
                return SourceManifestSyncOutcome(
                    manifest = validation.data,
                    computedSha256Hex = validation.computedSha256Hex,
                    fromCache = true,
                    skippedDueToWeeklyThrottle = true,
                    fetchedAtEpochMillis = cached.fetchedAtEpochMillis,
                )
            }
        }

        val networkResult = packSource.fetchSourceCatalogDocument(manifestId)
        return networkResult.fold(
            onSuccess = { doc ->
                when (val validation = NationalSourceCatalogParser.parseAndValidateManifest(doc)) {
                    is SourceCatalogValidationResult.Valid -> {
                        store.saveShard(doc.toCacheEntity(validation.computedSha256Hex, nowEpochMillis))
                        SourceManifestSyncOutcome(
                            manifest = validation.data,
                            computedSha256Hex = validation.computedSha256Hex,
                            fromCache = false,
                            fetchedAtEpochMillis = nowEpochMillis,
                        )
                    }
                    is SourceCatalogValidationResult.Invalid -> {
                        SourceManifestSyncOutcome(
                            errorMessage = "全国カタログ整合性検証エラー: ${validation.reason}",
                        )
                    }
                }
            },
            onFailure = { error ->
                if (cached != null) {
                    val cachedValidation = NationalSourceCatalogParser.parseAndValidateManifest(cached.toDocument())
                    if (cachedValidation is SourceCatalogValidationResult.Valid) {
                        return SourceManifestSyncOutcome(
                            manifest = cachedValidation.data,
                            computedSha256Hex = cachedValidation.computedSha256Hex,
                            fromCache = true,
                            fetchedAtEpochMillis = cached.fetchedAtEpochMillis,
                            errorMessage = "通信できないため端末内キャッシュ（${cached.generatedAt}）を表示しています。",
                        )
                    }
                }
                SourceManifestSyncOutcome(
                    errorMessage = error.localizedMessage ?: "全国出典カタログの取得に失敗しました。",
                )
            },
        )
    }

    /**
     * Fetches ONLY the selected prefecture shard (`01`..`47`), verifies raw UTF-8 SHA-256 against
     * both the shard document `sha256` and (when available) the manifest's prefecture `sha256`,
     * caches in Room, and falls back to verified local cache if offline.
     */
    suspend fun loadPrefectureShard(
        prefectureCode: String,
        expectedManifestSha256: String? = null,
        forceNetworkRefresh: Boolean = false,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): PrefectureShardFetchOutcome {
        val cleanCode = prefectureCode.trim()
        if (!NationalSourceCatalogParser.isValidSourceCatalogDocId(cleanCode) ||
            cleanCode == MunicipalityDataConfig.SOURCE_CATALOG_MANIFEST_DOC_ID
        ) {
            return PrefectureShardFetchOutcome(errorMessage = "不正な都道府県コードです（$cleanCode）。")
        }

        val cached = store.getShard(cleanCode)
        val normalizedExpectedSha = expectedManifestSha256?.let(NationalSourceCatalogParser::normalizeSha256Hex).orEmpty()
        val cacheMatchesManifest = cached != null && if (normalizedExpectedSha.isNotEmpty()) {
            NationalSourceCatalogParser.normalizeSha256Hex(cached.sha256) == normalizedExpectedSha
        } else {
            !MunicipalityRuleConverter.shouldAutoCheckUpdates(
                lastCheckedEpochMillis = cached.fetchedAtEpochMillis,
                nowEpochMillis = nowEpochMillis,
                minIntervalMillis = MunicipalityDataConfig.AUTO_REFRESH_MIN_INTERVAL_MILLIS,
            )
        }

        if (!forceNetworkRefresh && cacheMatchesManifest && cached != null) {
            val validation = NationalSourceCatalogParser.parseAndValidatePrefectureShard(
                doc = cached.toDocument(),
                expectedManifestSha256 = normalizedExpectedSha.ifBlank { null },
            )
            if (validation is SourceCatalogValidationResult.Valid) {
                return PrefectureShardFetchOutcome(
                    shard = validation.data,
                    computedSha256Hex = validation.computedSha256Hex,
                    fromCache = true,
                    fetchedAtEpochMillis = cached.fetchedAtEpochMillis,
                )
            }
        }

        val networkResult = packSource.fetchSourceCatalogDocument(cleanCode)
        return networkResult.fold(
            onSuccess = { doc ->
                when (
                    val validation = NationalSourceCatalogParser.parseAndValidatePrefectureShard(
                        doc = doc,
                        expectedManifestSha256 = normalizedExpectedSha.ifBlank { null },
                    )
                ) {
                    is SourceCatalogValidationResult.Valid -> {
                        store.saveShard(doc.toCacheEntity(validation.computedSha256Hex, nowEpochMillis))
                        PrefectureShardFetchOutcome(
                            shard = validation.data,
                            computedSha256Hex = validation.computedSha256Hex,
                            fromCache = false,
                            fetchedAtEpochMillis = nowEpochMillis,
                        )
                    }
                    is SourceCatalogValidationResult.Invalid -> {
                        PrefectureShardFetchOutcome(
                            errorMessage = "都道府県シャード整合性検証エラー: ${validation.reason}",
                        )
                    }
                }
            },
            onFailure = { error ->
                if (cached != null) {
                    val cachedValidation = NationalSourceCatalogParser.parseAndValidatePrefectureShard(
                        doc = cached.toDocument(),
                        expectedManifestSha256 = null,
                    )
                    if (cachedValidation is SourceCatalogValidationResult.Valid) {
                        return PrefectureShardFetchOutcome(
                            shard = cachedValidation.data,
                            computedSha256Hex = cachedValidation.computedSha256Hex,
                            fromCache = true,
                            fetchedAtEpochMillis = cached.fetchedAtEpochMillis,
                            errorMessage = "通信できないため端末内キャッシュ（${cached.prefecture.ifBlank { cleanCode }} / ${cached.generatedAt}）を表示しています。",
                        )
                    }
                }
                PrefectureShardFetchOutcome(
                    errorMessage = error.localizedMessage ?: "都道府県データの取得に失敗しました。",
                )
            },
        )
    }

    private fun SourceCatalogShardCacheEntity.toDocument(): SourceCatalogShardDocument =
        SourceCatalogShardDocument(
            docId = docId,
            prefectureCode = prefectureCode,
            prefecture = prefecture,
            municipalityCount = municipalityCount,
            schemaVersion = schemaVersion,
            generatedAt = generatedAt,
            sha256 = sha256,
            payloadJson = payloadJson,
        )

    private fun SourceCatalogShardDocument.toCacheEntity(
        verifiedSha256Hex: String,
        fetchedAtEpochMillis: Long,
    ): SourceCatalogShardCacheEntity = SourceCatalogShardCacheEntity(
        docId = docId.ifBlank { prefectureCode },
        prefectureCode = prefectureCode,
        prefecture = prefecture,
        municipalityCount = municipalityCount,
        schemaVersion = schemaVersion,
        generatedAt = generatedAt,
        sha256 = verifiedSha256Hex,
        payloadJson = payloadJson,
        fetchedAtEpochMillis = fetchedAtEpochMillis,
    )
}
