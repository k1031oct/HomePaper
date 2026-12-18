package app.homepaper.prototype

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.homepaper.prototype.notification.NotificationHelper
import app.homepaper.prototype.ui.HomePaperApp
import app.homepaper.prototype.ui.HomePaperViewModel
import app.homepaper.prototype.ui.theme.HomePaperTheme

class MainActivity : ComponentActivity() {

    private val viewModel: HomePaperViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannel(this)

        setContent {
            val appearance by viewModel.appearanceSettings.collectAsStateWithLifecycle()
            HomePaperTheme(appearance = appearance) {
                HomePaperApp(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Refresh today's calculation, WorkManager reminder schedule, and Glance home widget
        viewModel.refreshTodayAndWidget()
    }
}
