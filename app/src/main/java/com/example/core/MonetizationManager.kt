package com.example.core

/**
 * Safe monetization & placement policy.
 *
 * Ads are STRICTLY prohibited during:
 *   - voice or video calls
 *   - group video meetings
 *   - Together Stream playback
 *   - Word document or Excel spreadsheet editing
 *
 * Real AdMob rendering requires user-side AdMob App ID + Ad Unit IDs configured
 * in AndroidManifest.xml / build configuration. No fake revenue or fake ad impressions
 * are ever generated.
 */
enum class AdPlacementSurface(val adsPermitted: Boolean) {
    CHAT_LIST(true),
    MARKETPLACE_BROWSE(true),
    SETTINGS_OVERVIEW(true),
    ACTIVE_CALL(false),
    VIDEO_MEETING(false),
    STREAM_WATCH_ROOM(false),
    DOCUMENT_EDITOR(false),
    SPREADSHEET_EDITOR(false),
    AUTH_SCREEN(false)
}

object MonetizationManager {
    const val ADMOB_CONFIGURED: Boolean = false
    const val PLAY_BILLING_SERVER_VERIFIER_URL: String = "" // Set to deployed Cloud Function URL

    fun shouldShowBanner(surface: AdPlacementSurface, adsEnabledByAdmin: Boolean): Boolean {
        return adsEnabledByAdmin && ADMOB_CONFIGURED && surface.adsPermitted
    }

    /**
     * Maps Together Number category to its Google Play Billing product ID.
     * Prices shown in-app come from admin-configured PricingConfigEntity / Firestore pricing_config.
     */
    fun playProductIdForCategory(category: TogetherNumberCategory): String = category.playProductId

    fun requiresBackendVerification(): Boolean = true
}
