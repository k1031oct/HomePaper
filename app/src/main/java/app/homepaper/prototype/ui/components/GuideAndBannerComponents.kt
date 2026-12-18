package app.homepaper.prototype.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Calm, single-line guide shown ONLY on first visit to a screen.
 * Sharp & borderless tonal fill, full 48.dp close touch target.
 */
@Composable
fun InlineFirstVisitGuide(
    text: String,
    onDismiss: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RectangleShape,
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Lightbulb,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("${testTag}_dismiss"),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "ガイドを閉じる",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Subtle, non-promotional bottom banner placeholder for the prototype free-state layout.
 * Rendered ONLY on the 4 daily screens when EntitlementPolicy decides `shouldShowAdBanner == true`.
 * Strictly borderless, separated via tonal surface step (no drawn divider lines).
 */
@Composable
fun BottomAdPlaceholderSlot(
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RectangleShape,
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .testTag("bottom_ad_placeholder_slot"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "広告枠（試作プレースホルダー・広告配信なし）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Deferred inline notification permission prompt block shown inside the final "登録" step
 * of the fixed registration board (never detached as a sudden modal).
 */
@Composable
fun InlinePostRegistrationNotificationBlock(
    hasPermission: Boolean,
    isAndroid13Plus: Boolean,
    onAllowClick: () -> Unit,
    onLaterClick: () -> Unit,
    alreadyAnsweredLater: Boolean,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (hasPermission) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (hasPermission) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        color = containerColor,
        shape = RectangleShape,
        modifier = modifier
            .fillMaxWidth()
            .testTag("inline_post_reg_notif_block"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = when {
                    hasPermission -> "通知の受け取り：オン"
                    alreadyAnsweredLater -> "通知の受け取り：あとで設定"
                    else -> "登録した予定の通知を受け取りますか？"
                },
                style = MaterialTheme.typography.titleSmall,
                color = contentColor,
            )
            Text(
                text = when {
                    hasPermission -> "登録したごみの日や期限をお知らせします。通知のオン・オフは「予定」または設定からいつでも変更できます。"
                    !isAndroid13Plus -> "この端末ではそのままリマインダー通知を利用できます。必要ない場合は「予定」画面からオフにできます。"
                    alreadyAnsweredLater -> "通知はオフのまま登録しました。必要になったときに設定や「予定」画面からいつでもオンにできます。"
                    else -> "ごみの日や大切な期限を忘れないようお知らせできます。許可しない場合でもホーム画面やウィジェットで確認でき、あとから設定で変更できます。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
            )
            if (!hasPermission && isAndroid13Plus && !alreadyAnsweredLater) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SharpPrimaryButton(
                        text = "通知をオンにする",
                        onClick = onAllowClick,
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("post_reg_notif_allow_button"),
                    )
                    SharpTonalButton(
                        text = "今はしない",
                        onClick = onLaterClick,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("post_reg_notif_later_button"),
                    )
                }
            }
        }
    }
}
