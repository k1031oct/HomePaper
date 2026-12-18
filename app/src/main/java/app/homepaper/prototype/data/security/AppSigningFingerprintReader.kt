package app.homepaper.prototype.data.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.homepaper.prototype.domain.security.SigningFingerprintFormatter
import app.homepaper.prototype.domain.security.SigningFingerprintReadResult

/**
 * Reads the running app's APK signing certificate(s) using standard Android PackageManager APIs.
 * - Requires NO extra permissions and NO third-party libraries.
 * - Does NOT log, persist, or send fingerprints anywhere.
 * - Safely handles multiple signers and API differences without crashing.
 */
object AppSigningFingerprintReader {

    @Suppress("DEPRECATION")
    fun readCurrentAppFingerprints(context: Context): SigningFingerprintReadResult {
        val pkg = context.packageName
        return try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                if (signingInfo == null) {
                    return SigningFingerprintReadResult.Unavailable(
                        packageName = pkg,
                        reason = "署名情報（signingInfo）が取得できませんでした。",
                    )
                }
                val signatures = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory ?: signingInfo.apkContentsSigners
                }
                val bytesList = signatures?.mapNotNull { it?.toByteArray() }.orEmpty()
                SigningFingerprintFormatter.fromCertificateBytesList(
                    packageName = pkg,
                    certBytesList = bytesList,
                    hasMultipleSigners = signingInfo.hasMultipleSigners(),
                )
            } else {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                val bytesList = info.signatures?.mapNotNull { it?.toByteArray() }.orEmpty()
                SigningFingerprintFormatter.fromCertificateBytesList(
                    packageName = pkg,
                    certBytesList = bytesList,
                    hasMultipleSigners = bytesList.size > 1,
                )
            }
        } catch (e: Exception) {
            SigningFingerprintReadResult.Unavailable(
                packageName = pkg,
                reason = "署名証明書の読み取りに失敗しました。",
            )
        }
    }
}
