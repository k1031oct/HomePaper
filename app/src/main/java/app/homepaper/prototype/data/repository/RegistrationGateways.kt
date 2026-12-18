package app.homepaper.prototype.data.repository

import app.homepaper.prototype.data.local.DocumentEntity
import app.homepaper.prototype.data.municipality.PrefectureShardFetchOutcome
import app.homepaper.prototype.data.municipality.SourceManifestSyncOutcome
import app.homepaper.prototype.domain.municipality.MunicipalityArea
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackPayload
import app.homepaper.prototype.domain.municipality.MunicipalityUpdatePlan
import app.homepaper.prototype.domain.municipality.RuleUpdateCandidate

/**
 * Minimal pure-Kotlin persistence gateway required by [app.homepaper.prototype.ui.registration.RegistrationBoardCoordinator].
 * Keeps the registration board state engine testable on pure JVM without Android Context.
 */
interface RegistrationBoardGateway {
    suspend fun getDocumentOnce(documentId: Long): DocumentEntity?
    suspend fun deleteDocument(document: DocumentEntity)
    suspend fun confirmDocument(documentId: Long)
    suspend fun previewMunicipalityUpdatePlan(
        payload: MunicipalityPackPayload,
        area: MunicipalityArea,
    ): MunicipalityUpdatePlan

    suspend fun registerOrUpdateMunicipalityArea(
        payload: MunicipalityPackPayload,
        packHash: String,
        area: MunicipalityArea,
        nowEpochMillis: Long = System.currentTimeMillis(),
        applyIncomingConflictRuleIds: Set<Long> = emptySet(),
    ): MunicipalityUpdatePlan
}

/**
 * Minimal pure-Kotlin data gateway required by [app.homepaper.prototype.ui.registration.MunicipalityRegistrationController].
 */
interface MunicipalityImportGateway {
    suspend fun syncMunicipalityCatalog(
        forceRefresh: Boolean,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): CatalogSyncOutcome

    suspend fun loadMunicipalityPack(
        catalogItem: MunicipalityCatalogItem,
        forceNetworkRefresh: Boolean = false,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): PackFetchOutcome

    suspend fun loadNationalSourceCatalogManifest(
        forceRefresh: Boolean,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): SourceManifestSyncOutcome

    suspend fun loadNationalPrefectureShard(
        prefectureCode: String,
        expectedManifestSha256: String? = null,
        forceNetworkRefresh: Boolean = false,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): PrefectureShardFetchOutcome

    suspend fun applyRuleUpdateCandidate(candidate: RuleUpdateCandidate)
}
