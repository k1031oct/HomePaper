package app.homepaper.prototype.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll

class HomePaperGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HomePaperGlanceWidget()
}

object HomePaperWidgetUpdater {

    suspend fun updateAll(context: Context) {
        runCatching {
            HomePaperGlanceWidget().updateAll(context.applicationContext)
        }
    }

    /**
     * Requests the launcher to pin the Glance widget to the Home screen (API 26+).
     * Returns true if the request was handed off to the system launcher, false if unsupported.
     */
    fun requestPinWidget(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val appWidgetManager = AppWidgetManager.getInstance(context)
        if (!appWidgetManager.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(context, HomePaperGlanceWidgetReceiver::class.java)
        return runCatching {
            appWidgetManager.requestPinAppWidget(provider, null, null)
        }.getOrDefault(false)
    }
}
