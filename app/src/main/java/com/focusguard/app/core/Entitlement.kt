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
 * Wiring (v0.14.0): [tier] reads the entitlement the server last returned
 * from GET /v1/me/entitlement, cached by AuthStore in encrypted prefs. The
 * server is the only source of truth — Stripe webhooks (and later Play
 * Billing validation + RTDN) write the entitlement row server-side; the app
 * never grants premium from a client-side purchase object. Signed-out or
 * unconfigured = FREE.
 *
 * TODO(billing-hardening): upgrade the cached value to the short-lived
 * signed entitlement token described in rules 2-3 above (server-signed,
 * <= 72h, Play Integrity verdict required before issue). Until then the
 * cache is a plain tier+expiry pair refreshed on every Account visit, and
 * premium features must re-check [refreshEntitlement] before unlocking
 * anything valuable.
 */
object Entitlement {

    /** Max offline life of a cached signed entitlement token. */
    const val TOKEN_MAX_AGE_MS: Long = 72L * 60 * 60 * 1000

    enum class Tier { FREE, PREMIUM }

    fun tier(): Tier = AuthStore.cachedTier()

    fun isPremium(): Boolean = tier() == Tier.PREMIUM

    /**
     * Ask the server for the current entitlement and cache it. Returns the
     * fresh tier, or the cached tier when the server can't be reached
     * (callers that unlock paid features should treat NetworkError as
     * "not verified" — the Account screen surfaces it honestly).
     */
    suspend fun refreshEntitlement(): AuthApi.ApiResult<Tier> {
        return when (val r = AuthApi.entitlement()) {
            is AuthApi.ApiResult.Success -> {
                AuthStore.saveEntitlement(r.data)
                AuthApi.ApiResult.Success(r.data.tier)
            }
            is AuthApi.ApiResult.HttpError -> r
            is AuthApi.ApiResult.NetworkError -> r
            AuthApi.ApiResult.NotConfigured -> AuthApi.ApiResult.NotConfigured
        }
    }
}
