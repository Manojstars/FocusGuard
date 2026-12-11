package com.focusguard.app.core

/**
 * Premium entitlement — security architecture (panel-approved, 2026-12-11).
 *
 * RULES (do not weaken):
 * 1. Premium is NEVER a local boolean. A patched APK must not be able to
 *    conjure premium offline forever (the competitor's MOD-APK problem).
 * 2. Entitlement comes from a server-validated purchase: Play Billing
 *    purchase token -> our backend (or RevenueCat) -> Play Developer API
 *    verification -> short-lived signed entitlement token (<= 72h).
 * 3. The signed token is cached only in EncryptedSharedPreferences
 *    (Keystore-backed). When revalidation fails past the grace window,
 *    the app degrades to the free tier.
 * 4. Play Integrity verdict (appRecognitionVerdict = PLAY_RECOGNIZED,
 *    device integrity) is required server-side before granting/renewing.
 * 5. Refunds/chargebacks revoke immediately via Play RTDN / RevenueCat
 *    webhooks; offline grace is capped so a revoked token dies fast.
 * 6. Free trial = Play subscription introductory offer only (Google
 *    enforces once-per-account). Never a local first-launch timestamp.
 * 7. Expiry is judged on server time + elapsedRealtime deltas; a wall-clock
 *    rollback forces revalidation.
 *
 * Until billing ships, everyone is on the free tier and [isPremium] is
 * false. Wiring points are marked TODO(billing).
 */
object Entitlement {

    /** Max offline life of a cached signed entitlement token. */
    const val TOKEN_MAX_AGE_MS: Long = 72L * 60 * 60 * 1000

    enum class Tier { FREE, PREMIUM }

    // TODO(billing): replace with signed-token verification against the
    // backend-issued token stored in encrypted prefs. Never trust a
    // client-reported Purchase object without server-side token validation.
    fun tier(): Tier = Tier.FREE

    fun isPremium(): Boolean = tier() == Tier.PREMIUM
}
