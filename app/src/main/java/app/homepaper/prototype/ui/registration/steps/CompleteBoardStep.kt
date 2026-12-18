package app.homepaper.prototype.ui.registration.steps

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.notification.NotificationHelper
import app.homepaper.prototype.ui.components.InlinePostRegistrationNotificationBlock
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.registration.BoardCompletionSummary

/**
 * Shared final step ("登録") inside the fixed Registration Board across all 3 entrances.
 * Displays the confirmed summary and an inline notification opt-in block (never a detached modal).
 */
@Composable
fun CompleteBoardStepContent(
    completionSummary: BoardCompletionSummary?,
    alreadyAnsweredLater: Boolean,
    onNotificationHandled: () -> Unit,
    onNotificationLater: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var hasNotifPermission by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
        onNotificationHandled()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SharpBlock(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            padding = PaddingValues(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(imageVector = Icons.Default.CheckCircle, contentDescription = "登録完了")
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = completionSummary?.title ?: "端末内へ登録しました",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            completionSummary?.detailLines?.forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (completionSummary?.hasScheduleRules != false) {
            val isAndroid13Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            InlinePostRegistrationNotificationBlock(
                hasPermission = hasNotifPermission,
                isAndroid13Plus = isAndroid13Plus,
                onAllowClick = {
                    if (isAndroid13Plus) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        onNotificationHandled()
                    }
                },
                onLaterClick = onNotificationLater,
                alreadyAnsweredLater = alreadyAnsweredLater,
            )
        }
    }
}
