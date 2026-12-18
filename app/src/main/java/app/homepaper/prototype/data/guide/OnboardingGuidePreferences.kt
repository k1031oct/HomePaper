package app.homepaper.prototype.data.guide

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class OnboardingGuideSnapshot(
    val hasCompletedTutorial: Boolean = false,
    val dismissedGuides: Set<String> = emptySet(),
    val hasAskedNotificationAfterRegistration: Boolean = false,
) {
    fun shouldShowGuide(screenKey: String): Boolean = screenKey !in dismissedGuides
}

object GuideScreenKeys {
    const val HOME = "home"
    const val TEXT_INPUT = "text_input"
    const val CAPTURE = "capture"
    const val REVIEW = "review"
    const val MUNICIPALITY = "municipality"
    const val DOCUMENTS = "documents"
    const val RULES = "rules"
}

/**
 * Persists tutorial completion and per-screen 1-line guide read flags locally in SharedPreferences.
 */
class OnboardingGuidePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _snapshot = MutableStateFlow(readSnapshot())
    val snapshotFlow: StateFlow<OnboardingGuideSnapshot> = _snapshot.asStateFlow()

    fun currentSnapshot(): OnboardingGuideSnapshot = _snapshot.value

    fun markTutorialCompleted() {
        prefs.edit().putBoolean(KEY_TUTORIAL_COMPLETED, true).apply()
        _snapshot.value = readSnapshot()
    }

    fun dismissScreenGuide(screenKey: String) {
        val updated = (_snapshot.value.dismissedGuides + screenKey).toSet()
        prefs.edit().putStringSet(KEY_DISMISSED_GUIDES, updated).apply()
        _snapshot.value = readSnapshot()
    }

    fun markNotificationPromptHandled() {
        prefs.edit().putBoolean(KEY_NOTIF_PROMPT_HANDLED, true).apply()
        _snapshot.value = readSnapshot()
    }

    fun resetScreenGuides() {
        prefs.edit().remove(KEY_DISMISSED_GUIDES).apply()
        _snapshot.value = readSnapshot()
    }

    private fun readSnapshot(): OnboardingGuideSnapshot = OnboardingGuideSnapshot(
        hasCompletedTutorial = prefs.getBoolean(KEY_TUTORIAL_COMPLETED, false),
        dismissedGuides = prefs.getStringSet(KEY_DISMISSED_GUIDES, emptySet())?.toSet().orEmpty(),
        hasAskedNotificationAfterRegistration = prefs.getBoolean(KEY_NOTIF_PROMPT_HANDLED, false),
    )

    companion object {
        private const val PREFS_NAME = "homepaper_onboarding_guides"
        private const val KEY_TUTORIAL_COMPLETED = "tutorial_completed_v1"
        private const val KEY_DISMISSED_GUIDES = "dismissed_screen_guides_v1"
        private const val KEY_NOTIF_PROMPT_HANDLED = "notif_prompt_handled_v1"
    }
}
