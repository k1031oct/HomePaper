package app.homepaper.prototype.data.municipality

import android.content.Context
import app.homepaper.prototype.domain.municipality.MunicipalityCatalogItem
import app.homepaper.prototype.domain.municipality.MunicipalityPackDocument
import app.homepaper.prototype.domain.municipality.MunicipalityPackParser
import app.homepaper.prototype.domain.municipality.NationalSourceCatalogParser
import app.homepaper.prototype.domain.municipality.SourceCatalogShardDocument
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Abstraction for fetching read-only municipality catalogs and individual municipality packs.
 *
 * Production migration path:
 * Swap the implementation to an HTTPS static JSON / Firebase Hosting source while keeping
 * Room caching, SHA-256 verification, update planning, and UI completely unchanged.
 */
interface MunicipalityPackSource {
    val transportLabel: String
    suspend fun fetchCatalog(): Result<List<MunicipalityCatalogItem>>
    suspend fun fetchPack(municipalityId: String): Result<MunicipalityPackDocument>
    suspend fun fetchSourceCatalogDocument(docId: String): Result<SourceCatalogShardDocument>
}

/**
 * Factory that prefers the official Firebase Cloud Firestore SDK targeting the named database
 * [MunicipalityDataConfig.DATABASE_ID] whenever FirebaseApp is configured (e.g., via google-services.json),
 * and automatically falls back to read-only Firestore REST v1 (no API key or Auth needed for public rules)
 * when no google-services.json is bundled.
 */
object MunicipalityPackSourceFactory {
    fun create(context: Context): MunicipalityPackSource {
        val defaultApp = runCatching {
            val apps = FirebaseApp.getApps(context.applicationContext)
            apps.firstOrNull() ?: FirebaseApp.initializeApp(context.applicationContext)
        }.getOrNull()

        return if (defaultApp != null && defaultApp.options.projectId == MunicipalityDataConfig.PROJECT_ID) {
            FirestoreSdkMunicipalityPackSource(defaultApp)
        } else {
            FirestoreRestMunicipalityPackSource()
        }
    }
}

/**
 * Official Cloud Firestore SDK transport strictly targeting named database
 * [MunicipalityDataConfig.DATABASE_ID] (never touches default or any other DB).
 * Uses `Source.SERVER` on explicit fetches so catalog/pack updates are always fresh,
 * while local offline persistence is managed cleanly in HomePaper's Room database.
 */
class FirestoreSdkMunicipalityPackSource(
    private val firebaseApp: FirebaseApp,
) : MunicipalityPackSource {

    override val transportLabel: String =
        "Cloud Firestore SDK (${MunicipalityDataConfig.PROJECT_ID} / ${MunicipalityDataConfig.DATABASE_ID})"

    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(firebaseApp, MunicipalityDataConfig.DATABASE_ID)
    }

    override suspend fun fetchCatalog(): Result<List<MunicipalityCatalogItem>> = runCatching {
        val snapshot = suspendCancellableCoroutine { cont ->
            firestore.collection(MunicipalityDataConfig.CATALOG_COLLECTION)
                .get(Source.SERVER)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) cont.resumeWithException(error)
                }
        }

        snapshot.documents.mapNotNull { doc ->
            val id = doc.getString("municipalityId")?.takeIf { it.isNotBlank() } ?: doc.id
            val displayName = doc.getString("displayName").orEmpty()
            if (id.isBlank() || displayName.isBlank()) return@mapNotNull null
            MunicipalityCatalogItem(
                municipalityId = id,
                displayName = displayName,
                prefecture = doc.getString("prefecture").orEmpty(),
                isFictional = doc.getBoolean("isFictional") ?: false,
                sourceName = doc.getString("sourceName").orEmpty(),
                sourceUrl = doc.getString("sourceUrl").orEmpty(),
                licenseName = doc.getString("licenseName").orEmpty(),
                licenseUrl = doc.getString("licenseUrl").orEmpty(),
                validFrom = doc.getString("validFrom").orEmpty(),
                validTo = doc.getString("validTo").orEmpty(),
                lastVerifiedAt = doc.getString("lastVerifiedAt").orEmpty(),
                packVersion = (doc.getLong("packVersion") ?: 0L).toInt(),
                packHash = doc.getString("packHash").orEmpty(),
                exceptionsIncluded = doc.getBoolean("exceptionsIncluded") ?: false,
                updateStatus = doc.getString("updateStatus")?.takeIf { it.isNotBlank() } ?: "active",
                areaCount = (doc.getLong("areaCount") ?: 0L).toInt(),
                municipalityCode = doc.getString("municipalityCode").orEmpty().trim(),
            )
        }.sortedWith(
            compareBy<MunicipalityCatalogItem> { it.isFictional }
                .thenBy { it.prefecture }
                .thenBy { it.displayName }
        )
    }

    override suspend fun fetchPack(municipalityId: String): Result<MunicipalityPackDocument> = runCatching {
        val cleanId = municipalityId.trim()
        require(cleanId.isNotEmpty() && !cleanId.contains('/')) { "不正な自治体IDです。" }

        val doc = suspendCancellableCoroutine { cont ->
            firestore.collection(MunicipalityDataConfig.PACKS_COLLECTION)
                .document(cleanId)
                .get(Source.SERVER)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) cont.resumeWithException(error)
                }
        }

        if (!doc.exists()) {
            throw IOException("選択した自治体のパックが見つかりませんでした（$cleanId）。")
        }

        MunicipalityPackDocument(
            municipalityId = doc.getString("municipalityId")?.takeIf { it.isNotBlank() } ?: doc.id,
            packVersion = (doc.getLong("packVersion") ?: 0L).toInt(),
            packHash = doc.getString("packHash").orEmpty(),
            payloadJson = doc.getString("payloadJson").orEmpty(),
            updatedAt = doc.getString("updatedAt").orEmpty(),
        )
    }

    override suspend fun fetchSourceCatalogDocument(docId: String): Result<SourceCatalogShardDocument> = runCatching {
        val cleanId = docId.trim()
        require(NationalSourceCatalogParser.isValidSourceCatalogDocId(cleanId)) {
            "不正な全国カタログドキュメントIDです: $cleanId"
        }

        val doc = suspendCancellableCoroutine { cont ->
            firestore.collection(MunicipalityDataConfig.SOURCE_CATALOG_COLLECTION)
                .document(cleanId)
                .get(Source.SERVER)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) cont.resumeWithException(error)
                }
        }

        if (!doc.exists()) {
            throw IOException("全国出典カタログのドキュメントが見つかりませんでした（$cleanId）。")
        }

        SourceCatalogShardDocument(
            docId = doc.id,
            prefectureCode = doc.getString("prefectureCode")?.takeIf { it.isNotBlank() } ?: doc.id,
            prefecture = doc.getString("prefecture").orEmpty(),
            municipalityCount = (doc.getLong("municipalityCount") ?: 0L).toInt(),
            schemaVersion = (doc.getLong("schemaVersion") ?: 0L).toInt(),
            generatedAt = doc.getString("generatedAt").orEmpty(),
            sha256 = doc.getString("sha256").orEmpty(),
            payloadJson = doc.getString("payloadJson").orEmpty(),
        )
    }
}

/**
 * Read-only Firestore REST v1 transport targeting ONLY [MunicipalityDataConfig.PROJECT_ID] /
 * [MunicipalityDataConfig.DATABASE_ID]. Sends ZERO user/address/OCR data — only public GET requests
 * for the catalog list and the single selected municipality pack.
 */
class FirestoreRestMunicipalityPackSource(
    private val httpGet: suspend (String) -> HttpGetResult = ::defaultHttpGet,
) : MunicipalityPackSource {

    override val transportLabel: String =
        "Firestore REST v1 (${MunicipalityDataConfig.PROJECT_ID} / ${MunicipalityDataConfig.DATABASE_ID})"

    override suspend fun fetchCatalog(): Result<List<MunicipalityCatalogItem>> = runCatching {
        val collectedById = LinkedHashMap<String, MunicipalityCatalogItem>()
        var nextPageToken: String? = null
        var pageCount = 0
        val maxPages = 10

        while (pageCount < maxPages) {
            val encodedToken = nextPageToken?.let { URLEncoder.encode(it, "UTF-8") }
            val response = httpGet(MunicipalityDataConfig.catalogListRestUrl(encodedToken))
            when (response.code) {
                in 200..299 -> {
                    val (pageItems, token) = MunicipalityPackParser.parseFirestoreCatalogListPageResponse(response.body)
                    for (item in pageItems) {
                        collectedById[item.municipalityId] = item
                    }
                    pageCount++
                    if (token.isNullOrBlank() || token == nextPageToken) {
                        break
                    }
                    nextPageToken = token
                }
                403 -> throw IOException(
                    "自治体データ目録への読み取り権限がありません（HTTP 403）。" +
                        "データベース homepaper-municipalities の公開読み取りRules設定を確認してください。"
                )
                404 -> throw IOException("自治体データ目録が見つかりません（HTTP 404）。")
                else -> throw IOException("自治体データ目録の取得に失敗しました（HTTP ${response.code}）。")
            }
        }

        collectedById.values.sortedWith(
            compareBy<MunicipalityCatalogItem> { it.isFictional }
                .thenBy { it.prefecture }
                .thenBy { it.displayName }
        )
    }

    override suspend fun fetchPack(municipalityId: String): Result<MunicipalityPackDocument> = runCatching {
        val cleanId = municipalityId.trim()
        require(cleanId.isNotEmpty() && !cleanId.contains('/')) { "不正な自治体IDです。" }
        val encodedId = URLEncoder.encode(cleanId, "UTF-8").replace("+", "%20")
        val response = httpGet(MunicipalityDataConfig.packGetRestUrl(encodedId))
        when (response.code) {
            in 200..299 -> MunicipalityPackParser.parseFirestorePackDocumentResponse(response.body)
            403 -> throw IOException(
                "自治体パックへの読み取り権限がありません（HTTP 403）。" +
                    "データベース homepaper-municipalities のRules設定を確認してください。"
            )
            404 -> throw IOException("選択した自治体のパックが見つかりませんでした（HTTP 404 / $cleanId）。")
            else -> throw IOException("自治体パックの取得に失敗しました（HTTP ${response.code}）。")
        }
    }

    override suspend fun fetchSourceCatalogDocument(docId: String): Result<SourceCatalogShardDocument> = runCatching {
        val cleanId = docId.trim()
        require(NationalSourceCatalogParser.isValidSourceCatalogDocId(cleanId)) {
            "不正な全国カタログドキュメントIDです: $cleanId"
        }
        val response = httpGet(MunicipalityDataConfig.sourceCatalogDocRestUrl(cleanId))
        when (response.code) {
            in 200..299 -> NationalSourceCatalogParser.parseFirestoreDocumentResponse(response.body)
            403 -> throw IOException(
                "全国出典カタログへの読み取り権限がありません（HTTP 403）。" +
                    "データベース homepaper-municipalities のRules設定を確認してください。"
            )
            404 -> throw IOException("全国出典カタログが見つかりませんでした（HTTP 404 / $cleanId）。")
            else -> throw IOException("全国出典カタログの取得に失敗しました（HTTP ${response.code}）。")
        }
    }

    data class HttpGetResult(val code: Int, val body: String)

    companion object {
        private suspend fun defaultHttpGet(urlString: String): HttpGetResult = withContext(Dispatchers.IO) {
            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = MunicipalityDataConfig.CONNECT_TIMEOUT_MILLIS
                readTimeout = MunicipalityDataConfig.READ_TIMEOUT_MILLIS
                setRequestProperty("Accept", "application/json")
            }
            try {
                val statusCode = connection.responseCode
                val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                HttpGetResult(code = statusCode, body = body)
            } finally {
                connection.disconnect()
            }
        }
    }
}
