package app.homepaper.prototype.data.backup

import app.homepaper.prototype.domain.backup.ArchiveWriteResult
import app.homepaper.prototype.domain.backup.BackupGenerationPolicy
import app.homepaper.prototype.domain.backup.DriveBackupConfig
import app.homepaper.prototype.domain.backup.RemoteBackupGeneration
import app.homepaper.prototype.domain.municipality.JsonObj
import app.homepaper.prototype.domain.municipality.SimpleJson
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class DriveErrorKind {
    UNAUTHORIZED,
    CONSENT_REVOKED_OR_FORBIDDEN,
    DRIVE_API_NOT_ENABLED,
    STORAGE_QUOTA_EXCEEDED,
    INTEGRITY_VERIFICATION_FAILED,
    NETWORK_OR_SERVER,
    UNKNOWN,
}

class DriveApiException(
    val kind: DriveErrorKind,
    val httpCode: Int = 0,
    override val message: String,
) : IOException(message) {
    val requiresReauth: Boolean
        get() = kind == DriveErrorKind.UNAUTHORIZED || kind == DriveErrorKind.CONSENT_REVOKED_OR_FORBIDDEN

    val isRetryable: Boolean
        get() = kind == DriveErrorKind.NETWORK_OR_SERVER
}

data class DriveAccountAbout(
    val emailAddress: String = "",
    val displayName: String = "",
    val storageLimitBytes: Long? = null,
    val storageUsageBytes: Long? = null,
)

interface DriveAppDataTransport {
    suspend fun fetchAccountAbout(accessToken: String): DriveAccountAbout
    suspend fun listAllBackupFiles(accessToken: String): List<RemoteBackupGeneration>
    suspend fun uploadAndCommitGeneration(
        accessToken: String,
        archive: ArchiveWriteResult,
    ): RemoteBackupGeneration

    suspend fun downloadFile(
        accessToken: String,
        driveFileId: String,
        outputFile: File,
    )

    suspend fun deleteFile(
        accessToken: String,
        driveFileId: String,
    )
}

/**
 * Direct HTTPS REST v3 client for Google Drive `appDataFolder`.
 *
 * Key invariants:
 * - Accesses ONLY `spaces=appDataFolder` / `parents=["appDataFolder"]`.
 * - Two-phase upload prevents partial uploads from ever appearing as valid generations:
 *   1) Multipart upload to temporary name `homepaper_backup_tmp_<genId>.zip` with `status=uploading`.
 *   2) Verify Drive-reported `size` and checksum (`sha256Checksum` / `md5Checksum`) against local ZIP.
 *   3) PATCH metadata to final name `homepaper_backup_v1_<genId>.zip` with `status=complete`.
 * - Never logs access tokens.
 */
class DriveAppDataClient : DriveAppDataTransport {

    override suspend fun fetchAccountAbout(accessToken: String): DriveAccountAbout =
        withContext(Dispatchers.IO) {
            val url = "${DriveBackupConfig.DRIVE_API_BASE_URL}/about" +
                "?fields=${encodeParam("user(emailAddress,displayName),storageQuota(limit,usage)")}"
            val responseBody = runCatching {
                executeTextRequest("GET", url, accessToken)
            }.getOrNull() ?: return@withContext DriveAccountAbout()

            runCatching {
                val root = SimpleJson.parseObject(responseBody)
                val user = root.objectOrNull("user")
                val quota = root.objectOrNull("storageQuota")
                DriveAccountAbout(
                    emailAddress = user?.stringOrBlank("emailAddress").orEmpty().trim(),
                    displayName = user?.stringOrBlank("displayName").orEmpty().trim(),
                    storageLimitBytes = quota?.longOrNull("limit"),
                    storageUsageBytes = quota?.longOrNull("usage"),
                )
            }.getOrDefault(DriveAccountAbout())
        }

    override suspend fun listAllBackupFiles(accessToken: String): List<RemoteBackupGeneration> =
        withContext(Dispatchers.IO) {
            val fields = "files(id,name,size,md5Checksum,sha256Checksum,createdTime,modifiedTime,appProperties)"
            val url = "${DriveBackupConfig.DRIVE_API_BASE_URL}/files" +
                "?spaces=appDataFolder" +
                "&fields=${encodeParam(fields)}" +
                "&pageSize=50" +
                "&orderBy=${encodeParam("createdTime desc")}"
            val body = executeTextRequest("GET", url, accessToken)
            parseFileListJson(body)
        }

    override suspend fun uploadAndCommitGeneration(
        accessToken: String,
        archive: ArchiveWriteResult,
    ): RemoteBackupGeneration = withContext(Dispatchers.IO) {
        val manifest = archive.manifest
        val tmpName = "${DriveBackupConfig.BACKUP_TMP_PREFIX}${manifest.generationId}${DriveBackupConfig.BACKUP_FILE_SUFFIX}"
        val finalName = "${DriveBackupConfig.BACKUP_FILE_PREFIX}${manifest.generationId}${DriveBackupConfig.BACKUP_FILE_SUFFIX}"
        val otherCount = manifest.counts.facts + manifest.counts.contacts +
            manifest.counts.scheduleExceptions + manifest.counts.feedbackMemos +
            manifest.counts.municipalitySubscriptions

        val uploadingProps = linkedMapOf<String, Any?>(
            "status" to BackupGenerationPolicy.STATUS_UPLOADING,
            "generationId" to manifest.generationId,
            "schemaVersion" to manifest.schemaVersion.toString(),
            "appVersionCode" to manifest.appVersionCode.toString(),
            "appVersionName" to manifest.appVersionName,
            "createdAtEpochMillis" to manifest.createdAtEpochMillis.toString(),
            "zipSha256" to archive.zipSha256,
            "docCount" to manifest.counts.documents.toString(),
            "imageCount" to manifest.counts.images.toString(),
            "ruleCount" to manifest.counts.scheduleRules.toString(),
            "otherCount" to otherCount.toString(),
        )

        val createMetadata = linkedMapOf<String, Any?>(
            "name" to tmpName,
            "parents" to listOf("appDataFolder"),
            "mimeType" to DriveBackupConfig.BACKUP_MIME_TYPE,
            "appProperties" to uploadingProps,
        )

        // Phase 1: Upload as temporary file
        val uploadFields = "id,name,size,md5Checksum,sha256Checksum,appProperties"
        val uploadUrl = "${DriveBackupConfig.DRIVE_UPLOAD_BASE_URL}/files" +
            "?uploadType=multipart&fields=${encodeParam(uploadFields)}"
        val uploadResponse = executeMultipartUpload(
            urlString = uploadUrl,
            accessToken = accessToken,
            metadataJson = SimpleJson.canonicalize(createMetadata),
            file = archive.zipFile,
        )

        val uploadedObj = SimpleJson.parseObject(uploadResponse)
        val fileId = uploadedObj.stringOrBlank("id")
        if (fileId.isBlank()) {
            throw DriveApiException(
                kind = DriveErrorKind.INTEGRITY_VERIFICATION_FAILED,
                message = "Google DriveからファイルIDが返却されませんでした。",
            )
        }

        // Phase 2: Verify Drive-reported size & checksum before committing
        val remoteSize = uploadedObj.longOrNull("size") ?: -1L
        val remoteSha256 = uploadedObj.stringOrBlank("sha256Checksum")
        val remoteMd5 = uploadedObj.stringOrBlank("md5Checksum")

        val sizeMatches = remoteSize == archive.zipSizeBytes
        val shaMatches = remoteSha256.isBlank() || remoteSha256.equals(archive.zipSha256, ignoreCase = true)
        val md5Matches = if (remoteMd5.isNotBlank()) {
            remoteMd5.equals(md5Hex(archive.zipFile), ignoreCase = true)
        } else {
            true
        }

        if (!sizeMatches || !shaMatches || !md5Matches) {
            runCatching { deleteFile(accessToken, fileId) }
            throw DriveApiException(
                kind = DriveErrorKind.INTEGRITY_VERIFICATION_FAILED,
                message = "アップロード後のハッシュ・サイズ検証に失敗したため不完全な一時ファイルを破棄しました。",
            )
        }

        // Phase 3: Commit by renaming tmp -> final and setting status=complete
        val completeProps = HashMap(uploadingProps).apply {
            this["status"] = BackupGenerationPolicy.STATUS_COMPLETE
        }
        val patchBody = SimpleJson.canonicalize(
            linkedMapOf<String, Any?>(
                "name" to finalName,
                "appProperties" to completeProps,
            )
        )
        val patchUrl = "${DriveBackupConfig.DRIVE_API_BASE_URL}/files/${encodePathSegment(fileId)}" +
            "?fields=${encodeParam(uploadFields)}"
        val committedResponse = try {
            executeJsonPatch(patchUrl, accessToken, patchBody)
        } catch (e: Exception) {
            runCatching { deleteFile(accessToken, fileId) }
            throw e
        }

        val committedObj = SimpleJson.parseObject(committedResponse)
        parseFileEntry(committedObj) ?: RemoteBackupGeneration(
            driveFileId = fileId,
            fileName = finalName,
            generationId = manifest.generationId,
            status = BackupGenerationPolicy.STATUS_COMPLETE,
            schemaVersion = manifest.schemaVersion,
            appVersionCode = manifest.appVersionCode,
            appVersionName = manifest.appVersionName,
            createdAtEpochMillis = manifest.createdAtEpochMillis,
            sizeBytes = archive.zipSizeBytes,
            zipSha256 = archive.zipSha256,
            documentCount = manifest.counts.documents,
            imageCount = manifest.counts.images,
            ruleCount = manifest.counts.scheduleRules,
            otherRecordCount = otherCount,
        )
    }

    override suspend fun downloadFile(
        accessToken: String,
        driveFileId: String,
        outputFile: File,
    ) = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val url = "${DriveBackupConfig.DRIVE_API_BASE_URL}/files/${encodePathSegment(driveFileId)}?alt=media"
        val conn = openConnection(url, "GET", accessToken, DriveBackupConfig.READ_TIMEOUT_MS)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readStreamText(conn.errorStream)
                throw classifyHttpError(code, errBody)
            }
            BufferedInputStream(conn.inputStream).use { input ->
                BufferedOutputStream(FileOutputStream(outputFile)).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                    }
                }
            }
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException(
                kind = DriveErrorKind.NETWORK_OR_SERVER,
                message = "バックアップファイルのダウンロード中に通信エラーが発生しました: ${e.localizedMessage ?: "オフライン"}",
            )
        } finally {
            conn.disconnect()
        }
    }

    override suspend fun deleteFile(
        accessToken: String,
        driveFileId: String,
    ) = withContext(Dispatchers.IO) {
        val url = "${DriveBackupConfig.DRIVE_API_BASE_URL}/files/${encodePathSegment(driveFileId)}"
        val conn = openConnection(url, "DELETE", accessToken, DriveBackupConfig.READ_TIMEOUT_MS)
        try {
            val code = conn.responseCode
            if (code !in 200..299 && code != 404) {
                val errBody = readStreamText(conn.errorStream)
                throw classifyHttpError(code, errBody)
            }
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException(
                kind = DriveErrorKind.NETWORK_OR_SERVER,
                message = "Google Driveファイル削除中に通信エラーが発生しました: ${e.localizedMessage ?: "オフライン"}",
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun executeTextRequest(
        method: String,
        urlString: String,
        accessToken: String,
    ): String {
        val conn = openConnection(urlString, method, accessToken, DriveBackupConfig.READ_TIMEOUT_MS)
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readStreamText(conn.errorStream)
                throw classifyHttpError(code, errBody)
            }
            readStreamText(conn.inputStream)
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException(
                kind = DriveErrorKind.NETWORK_OR_SERVER,
                message = "Google Driveとの通信に失敗しました: ${e.localizedMessage ?: "通信エラー"}",
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun executeJsonPatch(
        urlString: String,
        accessToken: String,
        jsonBody: String,
    ): String {
        // Use POST + X-HTTP-Method-Override: PATCH so HttpURLConnection works reliably across all Android/JVM versions
        val conn = openConnection(urlString, "POST", accessToken, DriveBackupConfig.READ_TIMEOUT_MS)
        conn.doOutput = true
        conn.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        return try {
            val bytes = jsonBody.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readStreamText(conn.errorStream)
                throw classifyHttpError(code, errBody)
            }
            readStreamText(conn.inputStream)
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException(
                kind = DriveErrorKind.NETWORK_OR_SERVER,
                message = "バックアップ確定処理中に通信エラーが発生しました: ${e.localizedMessage ?: "通信エラー"}",
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun executeMultipartUpload(
        urlString: String,
        accessToken: String,
        metadataJson: String,
        file: File,
    ): String {
        val boundary = "homepaper_boundary_${System.nanoTime()}"
        val part1 = buildString {
            append("--$boundary\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadataJson)
            append("\r\n--$boundary\r\n")
            append("Content-Type: ${DriveBackupConfig.BACKUP_MIME_TYPE}\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        val closing = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val totalBytes = part1.size.toLong() + file.length() + closing.size.toLong()

        val conn = openConnection(urlString, "POST", accessToken, DriveBackupConfig.UPLOAD_TIMEOUT_MS)
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        conn.setFixedLengthStreamingMode(totalBytes)
        return try {
            BufferedOutputStream(conn.outputStream).use { out ->
                out.write(part1)
                BufferedInputStream(FileInputStream(file)).use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
                out.write(closing)
                out.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readStreamText(conn.errorStream)
                throw classifyHttpError(code, errBody)
            }
            readStreamText(conn.inputStream)
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException(
                kind = DriveErrorKind.NETWORK_OR_SERVER,
                message = "Google Driveへのアップロード中に通信エラーが発生しました: ${e.localizedMessage ?: "通信エラー"}",
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(
        urlString: String,
        method: String,
        accessToken: String,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        require(urlString.startsWith("https://www.googleapis.com/")) {
            "許可されていないエンドポイントへの接続を拒否しました。"
        }
        val conn = URL(urlString).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = DriveBackupConfig.CONNECT_TIMEOUT_MS
        conn.readTimeout = readTimeoutMs
        conn.setRequestProperty("Authorization", "Bearer $accessToken")
        conn.setRequestProperty("Accept", "application/json")
        return conn
    }

    private fun readStreamText(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    companion object {
        internal fun parseFileListJson(json: String): List<RemoteBackupGeneration> {
            val root = SimpleJson.parseObject(json)
            val files = root.arrayOrNull("files").orEmpty()
            return files.mapNotNull { item ->
                val obj = item as? JsonObj ?: return@mapNotNull null
                parseFileEntry(obj)
            }
        }

        internal fun parseFileEntry(obj: JsonObj): RemoteBackupGeneration? {
            val id = obj.stringOrBlank("id")
            val name = obj.stringOrBlank("name")
            if (id.isBlank() || name.isBlank()) return null
            val props = obj.objectOrNull("appProperties")
            return RemoteBackupGeneration(
                driveFileId = id,
                fileName = name,
                generationId = props?.stringOrBlank("generationId").orEmpty(),
                status = props?.stringOrBlank("status").orEmpty(),
                schemaVersion = props?.intOrNull("schemaVersion") ?: 0,
                appVersionCode = props?.intOrNull("appVersionCode") ?: 0,
                appVersionName = props?.stringOrBlank("appVersionName").orEmpty(),
                createdAtEpochMillis = props?.longOrNull("createdAtEpochMillis") ?: 0L,
                sizeBytes = obj.longOrNull("size") ?: 0L,
                zipSha256 = props?.stringOrBlank("zipSha256").orEmpty()
                    .ifBlank { obj.stringOrBlank("sha256Checksum") },
                documentCount = props?.intOrNull("docCount") ?: 0,
                imageCount = props?.intOrNull("imageCount") ?: 0,
                ruleCount = props?.intOrNull("ruleCount") ?: 0,
                otherRecordCount = props?.intOrNull("otherCount") ?: 0,
            )
        }

        internal fun classifyHttpError(httpCode: Int, errorBody: String): DriveApiException {
            val lower = errorBody.lowercase(Locale.US)
            return when {
                httpCode == 401 -> DriveApiException(
                    kind = DriveErrorKind.UNAUTHORIZED,
                    httpCode = httpCode,
                    message = "Google Driveの認証トークンが失効または取り消されました。設定画面から「再認証する」を実行してください。",
                )
                httpCode == 403 && (lower.contains("storagequotaexceeded") || lower.contains("quotaexceeded")) -> DriveApiException(
                    kind = DriveErrorKind.STORAGE_QUOTA_EXCEEDED,
                    httpCode = httpCode,
                    message = "Google Driveの保存容量が不足しています。Googleアカウントの空き容量を確保してから再試行してください。",
                )
                httpCode == 403 && lower.contains("accessnotconfigured") -> DriveApiException(
                    kind = DriveErrorKind.DRIVE_API_NOT_ENABLED,
                    httpCode = httpCode,
                    message = "Google Cloud ConsoleでGoogle Drive APIが有効化されていません。\n" +
                        DriveBackupConfig.CONSOLE_SETUP_GUIDE_JA,
                )
                httpCode == 403 && (
                    lower.contains("insufficientpermissions") ||
                        lower.contains("autherror") ||
                        lower.contains("forbidden")
                    ) -> DriveApiException(
                    kind = DriveErrorKind.CONSENT_REVOKED_OR_FORBIDDEN,
                    httpCode = httpCode,
                    message = "Google Drive（appDataFolder）へのアクセス権限が取り消されたか拒否されました。設定画面から再認証してください。",
                )
                httpCode in 500..599 || httpCode == 429 -> DriveApiException(
                    kind = DriveErrorKind.NETWORK_OR_SERVER,
                    httpCode = httpCode,
                    message = "Google Driveサーバーが一時的に応答できません（HTTP $httpCode）。時間をおいて再試行してください。",
                )
                else -> DriveApiException(
                    kind = DriveErrorKind.UNKNOWN,
                    httpCode = httpCode,
                    message = "Google Drive APIエラー（HTTP $httpCode）が発生しました。",
                )
            }
        }

        private fun encodeParam(value: String): String = URLEncoder.encode(value, "UTF-8")

        private fun encodePathSegment(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        private fun md5Hex(file: File): String {
            val md = MessageDigest.getInstance("MD5")
            val buf = ByteArray(16 * 1024)
            BufferedInputStream(FileInputStream(file)).use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            val hexChars = "0123456789abcdef".toCharArray()
            val bytes = md.digest()
            val out = CharArray(bytes.size * 2)
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                out[i * 2] = hexChars[v ushr 4]
                out[i * 2 + 1] = hexChars[v and 0x0F]
            }
            return String(out)
        }
    }
}
