package com.focusguard.app.core

import android.os.SystemClock
import com.focusguard.app.SessionStore

/**
 * Premium entitlement — security architecture.
 *
 * RULES (do not weaken):
 * 1. Premium is NEVER a local boolean. A patched APK must not be able
 *    to conjure premium offline forever.
 * 2. The only cached proof is a short-lived (<=72h) ES256-signed
 *    entitlement token issued by our server after it validates the
 *    purchase (Route B: Play Billing token -> Play Developer API ->
 *    signed token; Play Integrity verdict required server-side when
 *    PLAY_INTEGRITY_REQUIRED is on).
 * 3. The token is verified client-side (EntitlementVerifier) and its
 *    expiry is judged against server-anchored time: the server time
 *    at receipt plus elapsedRealtime deltas. A wall-clock rollback
 *    therefore cannot extend Premium; process death / reboot loses
 *    the anchor and forces revalidation (fail closed to FREE until
 *    the server is reachable again).
 * 4. Refunds/chargebacks revoke server-side immediately; the <=72h
 *    token cap bounds offline grace after revocation.
 * 5. Route A (first release): accounts are hidden, no token exists,
 *    and [tier] is always FREE. The free core is complete without it.
 */
object Entitlement {

    /** Max offline life of a cached signed entitlement token. */
    const val TOKEN_MAX_AGE_MS: Long = 72L * 60 * 60 * 1000

    enum class Tier { FREE, PREMIUM }

    private const val K_TOKEN = "entitlement_token"
    private const val K_SERVER_ANCHOR_MS = "entitlement_server_anchor_ms"
    private const val K_ELAPSED_ANCHOR_MS = "entitlement_elapsed_anchor_ms"

    /** Server-anchored "now": immune to wall-clock changes. */
    private fun effectiveNowMs(): Long? {
        val serverAnchor = SessionStore.authGetLong(K_SERVER_ANCHOR_MS)
        val elapsedAnchor = SessionStore.authGetLong(K_ELAPSED_ANCHOR_MS)
        if (serverAnchor <= 0L || elapsedAnchor <= 0L) return null
        val elapsed = SystemClock.elapsedRealtime()
        if (elapsed < elapsedAnchor) return null // rebooted: revalidate
        return serverAnchor + (elapsed - elapsedAnchor)
    }

    fun tier(): Tier {
        val token = SessionStore.authGet(K_TOKEN) ?: return Tier.FREE
        val verified = EntitlementVerifier.verify(token) ?: return Tier.FREE
        val now = effectiveNowMs() ?: return Tier.FREE
        if (now >= verified.expiresAtSec * 1000L) return Tier.FREE
        if (now < verified.issuedAtSec * 1000L - 5 * 60 * 1000L) return Tier.FREE
        return verified.tier
    }

    fun isPremium(): Boolean = tier() == Tier.PREMIUM

    /** Expiry of the cached verified token (epoch ms), for display. */
    fun expiresAtMs(): Long? {
        val token = SessionStore.authGet(K_TOKEN) ?: return null
        val verified = EntitlementVerifier.verify(token) ?: return null
        return verified.expiresAtSec * 1000L
    }

    /**
     * Ask the server for the current entitlement. Only a token whose
     * signature verifies is cached; anything else leaves the previous
     * (still expiry-checked) cache untouched and reports honestly.
     */
    suspend fun refreshEntitlement(): AuthApi.ApiResult<Tier> {
        return when (val r = AuthApi.entitlement()) {
            is AuthApi.ApiResult.Success -> {
                val info = r.data
                val verified = info.entitlementToken?.let {
                    EntitlementVerifier.verify(it)
                }
                if (verified == null) {
                    return AuthApi.ApiResult.HttpError(
                        502, "bad_entitlement_token",
                        "The server returned an unverifiable entitlement"
                    )
                }
                SessionStore.authPut(K_TOKEN, info.entitlementToken)
                val serverNowMs = info.serverTimeMs
                    ?: (verified.issuedAtSec * 1000L)
                SessionStore.authPutLong(K_SERVER_ANCHOR_MS, serverNowMs)
                SessionStore.authPutLong(
                    K_ELAPSED_ANCHOR_MS, SystemClock.elapsedRealtime()
                )
                AuthStore.saveEntitlement(info)
                AuthApi.ApiResult.Success(tier())
            }
            is AuthApi.ApiResult.HttpError -> r
            is AuthApi.ApiResult.NetworkError -> r
            AuthApi.ApiResult.NotConfigured -> AuthApi.ApiResult.NotConfigured
        }
    }

    fun clearCache() {
        SessionStore.authPut(K_TOKEN, null)
        SessionStore.authPutLong(K_SERVER_ANCHOR_MS, 0L)
        SessionStore.authPutLong(K_ELAPSED_ANCHOR_MS, 0L)
    }
}
