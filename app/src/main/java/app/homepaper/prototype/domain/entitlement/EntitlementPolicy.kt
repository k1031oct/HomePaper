package app.homepaper.prototype.domain.entitlement

/**
 * Logical screen zones used to enforce strict ad-banner placement boundaries.
 * Bottom ad banner slots are ONLY allowed on the 4 daily browsing screens.
 */
enum class AppScreenZone(val allowsAdBanner: Boolean) {
    DAILY_HOME(allowsAdBanner = true),
    DAILY_DOCUMENTS(allowsAdBanner = true),
    DAILY_INFO(allowsAdBanner = true),
    DAILY_RULES(allowsAdBanner = true),

    // Strictly ad-free zones (registration, confirmation, document reading, settings, onboarding, system surfaces)
    CAPTURE_FLOW(allowsAdBanner = false),
    TEXT_INPUT_FLOW(allowsAdBanner = false),
    REVIEW_CONFIRM(allowsAdBanner = false),
    DOCUMENT_DETAIL(allowsAdBanner = false),
    MUNICIPALITY_FLOW(allowsAdBanner = false),
    SETTINGS_AND_LICENSES(allowsAdBanner = false),
    TUTORIAL(allowsAdBanner = false),
    NOTIFICATION_OR_WIDGET(allowsAdBanner = false),
}

enum class EntitlementSource {
    PROTOTYPE_DEFAULT_UNLOCKED,
    PROTOTYPE_PREVIEW_FREE,
    FUTURE_PLAY_BILLING,
}

/**
 * Single centralized entitlement state for HomePaper's one-time (non-consumable) plan.
 * One purchase unlocks BOTH:
 *   1. Removal of the bottom ad banner slot
 *   2. Google Drive (appDataFolder) backup & restore
 *
 * No product IDs, prices, AdMob App IDs, or Ad Unit IDs are hardcoded in this prototype.
 */
data class ProEntitlementState(
    val hasProAccess: Boolean,
    val source: EntitlementSource,
    // REMOVE IN PRODUCTION: Prototype flag so Drive backup testing is never blocked while previewing free UI.
    val isPrototypeBackupBypassActive: Boolean = false,
)

data class EntitlementDecision(
    val hasProAccess: Boolean,
    val shouldShowAdBanner: Boolean,
    val isDriveBackupEntitled: Boolean,
    val canExecuteDriveBackup: Boolean,
)

/**
 * Single source of truth for entitlement evaluation (pure Kotlin, JVM-testable).
 * Replace ProEntitlementStore's state provider with Google Play Billing in production
 * without scattering checks across UI screens.
 */
object EntitlementPolicy {

    fun isAdBannerEligibleZone(zone: AppScreenZone): Boolean = zone.allowsAdBanner

    fun evaluate(
        state: ProEntitlementState,
        zone: AppScreenZone,
    ): EntitlementDecision {
        val showBanner = !state.hasProAccess && isAdBannerEligibleZone(zone)
        val driveEntitled = state.hasProAccess
        val canExecuteBackup = driveEntitled || state.isPrototypeBackupBypassActive
        return EntitlementDecision(
            hasProAccess = state.hasProAccess,
            shouldShowAdBanner = showBanner,
            isDriveBackupEntitled = driveEntitled,
            canExecuteDriveBackup = canExecuteBackup,
        )
    }

    fun zoneForRoute(route: String?): AppScreenZone = when (route) {
        "home" -> AppScreenZone.DAILY_HOME
        "documents" -> AppScreenZone.DAILY_DOCUMENTS
        "info" -> AppScreenZone.DAILY_INFO
        "rules" -> AppScreenZone.DAILY_RULES
        "capture" -> AppScreenZone.CAPTURE_FLOW
        "text_input" -> AppScreenZone.TEXT_INPUT_FLOW
        "municipality" -> AppScreenZone.MUNICIPALITY_FLOW
        "settings", "licenses" -> AppScreenZone.SETTINGS_AND_LICENSES
        "tutorial" -> AppScreenZone.TUTORIAL
        else -> when {
            route?.startsWith("review") == true -> AppScreenZone.REVIEW_CONFIRM
            route?.startsWith("document_detail") == true -> AppScreenZone.DOCUMENT_DETAIL
            else -> AppScreenZone.SETTINGS_AND_LICENSES
        }
    }
}
