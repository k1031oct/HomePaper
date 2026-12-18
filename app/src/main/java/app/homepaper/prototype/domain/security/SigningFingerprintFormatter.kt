package app.homepaper.prototype.domain.security

import java.security.MessageDigest

data class SigningCertificateFingerprint(
    val index: Int,
    val sha1: String,
    val sha256: String,
)

sealed class SigningFingerprintReadResult {
    data class Success(
        val packageName: String,
        val certificates: List<SigningCertificateFingerprint>,
        val hasMultipleSigners: Boolean,
    ) : SigningFingerprintReadResult()

    data class Unavailable(
        val packageName: String,
        val reason: String,
    ) : SigningFingerprintReadResult()
}

/**
 * Pure Kotlin formatter & digest helper for APK signing certificate fingerprints.
 * Outputs standard colon-separated UPPERCASE hex (e.g., "AA:BB:CC:...") expected by
 * Google Cloud Console OAuth Android client configuration.
 * Never logs, persists, or transmits certificate bytes.
 */
object SigningFingerprintFormatter {

    fun formatColonSeparatedUpperHex(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val hexChars = "0123456789ABCDEF"
        val sb = StringBuilder(bytes.size * 3 - 1)
        for (i in bytes.indices) {
            if (i > 0) sb.append(':')
            val v = bytes[i].toInt() and 0xFF
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }

    fun digestFormatted(certificateBytes: ByteArray, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm).digest(certificateBytes)
        return formatColonSeparatedUpperHex(digest)
    }

    fun fromCertificateBytesList(
        packageName: String,
        certBytesList: List<ByteArray>,
        hasMultipleSigners: Boolean = certBytesList.size > 1,
    ): SigningFingerprintReadResult {
        val validBytes = certBytesList.filter { it.isNotEmpty() }
        if (validBytes.isEmpty()) {
            return SigningFingerprintReadResult.Unavailable(
                packageName = packageName,
                reason = "署名証明書を取得できませんでした。",
            )
        }
        return try {
            val certs = validBytes.mapIndexed { idx, bytes ->
                SigningCertificateFingerprint(
                    index = idx + 1,
                    sha1 = digestFormatted(bytes, "SHA-1"),
                    sha256 = digestFormatted(bytes, "SHA-256"),
                )
            }
            SigningFingerprintReadResult.Success(
                packageName = packageName,
                certificates = certs,
                hasMultipleSigners = hasMultipleSigners || certs.size > 1,
            )
        } catch (e: Exception) {
            SigningFingerprintReadResult.Unavailable(
                packageName = packageName,
                reason = "署名フィンガープリントの計算に失敗しました。",
            )
        }
    }
}
