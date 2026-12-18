package app.homepaper.prototype.data.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.homepaper.prototype.domain.backup.DriveBackupConfig
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

sealed interface DriveAuthOutcome {
    data class Authorized(
        val accessToken: String,
        val accountEmailHint: String = "",
    ) : DriveAuthOutcome

    data class ResolutionRequired(
        val pendingIntent: PendingIntent,
    ) : DriveAuthOutcome

    data class ConsentRequired(
        val reason: String,
    ) : DriveAuthOutcome

    data class ConsoleNotConfigured(
        val message: String,
    ) : DriveAuthOutcome

    data class PlayServicesUnavailable(
        val message: String,
    ) : DriveAuthOutcome

    data class Failed(
        val message: String,
        val isCanceled: Boolean = false,
    ) : DriveAuthOutcome
}

/**
 * Google Play services Identity `AuthorizationClient` wrapper strictly limited to
 * `https://www.googleapis.com/auth/drive.appdata`.
 *
 * - Never requests `drive`, `drive.file`, `email`, `profile`, `contacts`, or any extra scope.
 * - Never triggers authorization automatically when backup is disabled.
 * - Never persists OAuth access tokens to disk or logs them.
 * - Gracefully reports unconfigured Cloud Console / missing Play Services without crashing.
 */
object DriveAuthManager {

    private fun buildRequest(): AuthorizationRequest =
        AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DriveBackupConfig.DRIVE_APPDATA_SCOPE)))
            .build()

    fun isPlayServicesAvailable(context: Context): Boolean {
        val status = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        }.getOrDefault(ConnectionResult.SERVICE_MISSING)
        return status == ConnectionResult.SUCCESS
    }

    /**
     * Authorizes `drive.appdata`.
     * - When [allowInteractiveResolution] is false (e.g. WorkManager background auto-backup),
     *   returns [DriveAuthOutcome.ConsentRequired] instead of returning a PendingIntent.
     * - When [allowInteractiveResolution] is true (user-initiated tap in Settings),
     *   returns [DriveAuthOutcome.ResolutionRequired] if user account choice / consent is needed.
     */
    suspend fun authorize(
        context: Context,
        allowInteractiveResolution: Boolean,
    ): DriveAuthOutcome {
        if (!isPlayServicesAvailable(context)) {
            return DriveAuthOutcome.PlayServicesUnavailable(
                "この端末ではGoogle Play開発者サービスを利用できないため、Google Driveバックアップは使用できません。",
            )
        }
        return try {
            val client = Identity.getAuthorizationClient(context)
            val result = client.authorize(buildRequest()).awaitResult()
            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                if (allowInteractiveResolution && pendingIntent != null) {
                    DriveAuthOutcome.ResolutionRequired(pendingIntent)
                } else {
                    DriveAuthOutcome.ConsentRequired(
                        "Google Driveへのアクセス同意または再認証が必要です。設定画面から「再認証する」を実行してください。",
                    )
                }
            } else {
                val token = result.accessToken
                if (token.isNullOrBlank()) {
                    DriveAuthOutcome.ConsentRequired(
                        "アクセストークンを取得できませんでした。設定画面から再認証してください。",
                    )
                } else {
                    val emailHint = runCatching { result.toGoogleSignInAccount()?.email.orEmpty() }
                        .getOrDefault("")
                    DriveAuthOutcome.Authorized(
                        accessToken = token,
                        accountEmailHint = emailHint,
                    )
                }
            }
        } catch (e: ApiException) {
            classifyApiException(e)
        } catch (e: Exception) {
            DriveAuthOutcome.Failed(
                message = "Google認証の開始に失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
            )
        }
    }

    fun parseAuthorizationIntentResult(
        context: Context,
        data: Intent?,
    ): DriveAuthOutcome {
        if (data == null) {
            return DriveAuthOutcome.Failed(
                message = "Googleアカウントの選択・同意がキャンセルされました。",
                isCanceled = true,
            )
        }
        return try {
            val result = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                DriveAuthOutcome.Failed("Google Driveのアクセス許可が完了しませんでした。再度お試しください。")
            } else {
                val emailHint = runCatching { result.toGoogleSignInAccount()?.email.orEmpty() }
                    .getOrDefault("")
                DriveAuthOutcome.Authorized(
                    accessToken = token,
                    accountEmailHint = emailHint,
                )
            }
        } catch (e: ApiException) {
            classifyApiException(e)
        } catch (e: Exception) {
            DriveAuthOutcome.Failed(
                message = "認証結果の読み取りに失敗しました: ${e.localizedMessage ?: "不明なエラー"}",
            )
        }
    }

    private fun classifyApiException(e: ApiException): DriveAuthOutcome {
        return when (e.statusCode) {
            CommonStatusCodes.CANCELED -> DriveAuthOutcome.Failed(
                message = "Googleアカウントの選択・同意がキャンセルされました。",
                isCanceled = true,
            )
            CommonStatusCodes.DEVELOPER_ERROR -> DriveAuthOutcome.ConsoleNotConfigured(
                "Google Cloud Console側のAndroid OAuthクライアント設定またはDrive API設定が未完了です（エラーコード 10）。\n" +
                    DriveBackupConfig.CONSOLE_SETUP_GUIDE_JA,
            )
            CommonStatusCodes.SIGN_IN_REQUIRED,
            CommonStatusCodes.RESOLUTION_REQUIRED -> DriveAuthOutcome.ConsentRequired(
                "Googleアカウントの再認証またはアクセス再同意が必要です。設定画面から再認証してください。",
            )
            CommonStatusCodes.NETWORK_ERROR -> DriveAuthOutcome.Failed(
                "ネットワークに接続できません。通信状態をご確認のうえ再試行してください。",
            )
            else -> DriveAuthOutcome.Failed(
                "Google認証エラー（コード ${e.statusCode}）が発生しました。コンソール設定・通信状態をご確認ください。\n" +
                    DriveBackupConfig.CONSOLE_SETUP_GUIDE_JA,
            )
        }
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { value ->
            if (cont.isActive) cont.resume(value)
        }
        addOnFailureListener { error ->
            if (cont.isActive) cont.resumeWithException(error)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}
