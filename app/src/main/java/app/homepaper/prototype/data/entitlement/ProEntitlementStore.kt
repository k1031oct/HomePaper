package app.homepaper.prototype.data.entitlement

import android.content.Context
import app.homepaper.prototype.domain.entitlement.EntitlementSource
import app.homepaper.prototype.domain.entitlement.ProEntitlementState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Prototype entitlement store (no Play Billing SDK, no product IDs, no prices).
 *
 * REMOVE IN PRODUCTION:
 * Replace [PROTOTYPE_DEFAULT_PRO_ENABLED], [PROTOTYPE_ALLOW_BACKUP_IN_FREE_PREVIEW],
 * and [setPrototypeFreePreview] with a Google Play Billing queryPurchasesAsync /
 * PurchasesUpdatedListener implementation backed by a single non-consumable SKU.
 */
class ProEntitlementStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<ProEntitlementState> = _state.asStateFlow()

    fun currentState(): ProEntitlementState = _state.value

    /**
     * Prototype-only helper allowing testers to preview the free-tier layout (bottom banner
     * placeholder on daily screens) without blocking Google Drive backup verification.
     * REMOVE IN PRODUCTION.
     */
    fun setPrototypeFreePreview(previewFree: Boolean) {
        prefs.edit().putBoolean(KEY_PROTOTYPE_PREVIEW_FREE, previewFree).apply()
        _state.value = readState()
    }

    private fun readState(): ProEntitlementState {
        // REMOVE IN PRODUCTION: In production, read verified Play Billing non-consumable purchase state.
        val previewFree = prefs.getBoolean(KEY_PROTOTYPE_PREVIEW_FREE, false)
        val hasPro = PROTOTYPE_DEFAULT_PRO_ENABLED && !previewFree
        return ProEntitlementState(
            hasProAccess = hasPro,
            source = if (hasPro) {
                EntitlementSource.PROTOTYPE_DEFAULT_UNLOCKED
            } else {
                EntitlementSource.PROTOTYPE_PREVIEW_FREE
            },
            isPrototypeBackupBypassActive = PROTOTYPE_ALLOW_BACKUP_IN_FREE_PREVIEW,
        )
    }

    companion object {
        private const val PREFS_NAME = "homepaper_entitlement_prototype"
        private const val KEY_PROTOTYPE_PREVIEW_FREE = "prototype_preview_free_ui"

        // REMOVE IN PRODUCTION: Single prototype switch (true = entitled by default so backup tests work smoothly).
        const val PROTOTYPE_DEFAULT_PRO_ENABLED: Boolean = true

        // REMOVE IN PRODUCTION: Keep Drive backup usable even while previewing free UI in prototype builds.
        const val PROTOTYPE_ALLOW_BACKUP_IN_FREE_PREVIEW: Boolean = true
    }
}
