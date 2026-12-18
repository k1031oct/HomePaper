package app.homepaper.prototype.data.municipality

import app.homepaper.prototype.domain.municipality.MunicipalityRuleConverter

/**
 * Single centralized configuration for HomePaper's read-only municipality pack source.
 *
 * IMPORTANT:
 * - Connects ONLY to Firebase project "aistudio-517801" and named Firestore database
 *   "homepaper-municipalities".
 * - NEVER references or accesses any other database in the project.
 * - Prototype transport uses read-only Firestore documents holding JSON payloads;
 *   production can swap in a Hosting/CDN implementation via [MunicipalityPackSource]
 *   without touching ViewModel, Room, or UI code.
 * - No secrets or private keys are stored here.
 */
object MunicipalityDataConfig {
    const val PROJECT_ID: String = "aistudio-517801"
    const val DATABASE_ID: String = "homepaper-municipalities"
    const val CATALOG_COLLECTION: String = "municipalityCatalog"
    const val PACKS_COLLECTION: String = "municipalityPacks"
    const val SOURCE_CATALOG_COLLECTION: String = "municipalitySourceCatalogPrefectures"
    const val SOURCE_CATALOG_MANIFEST_DOC_ID: String = "manifest"

    /** Public Firestore REST v1 endpoint scoped strictly to [PROJECT_ID] / [DATABASE_ID]. */
    const val FIRESTORE_REST_BASE_URL: String =
        "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/$DATABASE_ID/documents"

    /** Automatic catalog update check runs at most once per week. */
    const val AUTO_REFRESH_MIN_INTERVAL_MILLIS: Long =
        MunicipalityRuleConverter.WEEKLY_AUTO_CHECK_INTERVAL_MILLIS

    const val CONNECT_TIMEOUT_MILLIS: Int = 10_000
    const val READ_TIMEOUT_MILLIS: Int = 15_000

    fun catalogListRestUrl(encodedPageToken: String? = null): String =
        if (encodedPageToken.isNullOrBlank()) {
            "$FIRESTORE_REST_BASE_URL/$CATALOG_COLLECTION?pageSize=200"
        } else {
            "$FIRESTORE_REST_BASE_URL/$CATALOG_COLLECTION?pageSize=200&pageToken=$encodedPageToken"
        }

    fun packGetRestUrl(municipalityId: String): String =
        "$FIRESTORE_REST_BASE_URL/$PACKS_COLLECTION/$municipalityId"

    fun sourceCatalogDocRestUrl(docId: String): String =
        "$FIRESTORE_REST_BASE_URL/$SOURCE_CATALOG_COLLECTION/$docId"
}
