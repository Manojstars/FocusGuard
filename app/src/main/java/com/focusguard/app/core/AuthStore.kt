package com.focusguard.app.core

import com.focusguard.app.SessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Account session state. Tokens and the cached entitlement live in the same
 * EncryptedSharedPreferences vault as the rest of the app's data
 * (see SessionStore). The UI observes [state]; Entitlement.tier() reads the
 * cached tier from here. Nothing here trusts the client: the tier is only
 * ever what the server last returned from GET /v1/me/entitlement.
 */
object AuthStore {

    sealed interface AuthState {
        data object SignedOut : AuthState
        data class SignedIn(
            val email: String,
            val tier: Entitlement.Tier,
            val expiresAt: String?,
            val email2fa: Boolean,
            val totp2fa: Boolean,
            val hasPassword: Boolean
        ) : AuthState
    }

    private const val K_ACCESS = "auth_access_token"
    private const val K_REFRESH = "auth_refresh_token"
    private const val K_EMAIL = "auth_email"
    private const val K_TIER = "auth_tier"
    private const val K_EXPIRES = "auth_expires_at"
    private const val K_EMAIL_2FA = "auth_email_2fa"
    private const val K_TOTP_2FA = "auth_totp_2fa"
    private const val K_HAS_PW = "auth_has_password"

    private val _state = MutableStateFlow<AuthState>(readState())
    val state: StateFlow<AuthState> = _state

    private fun readState(): AuthState {
        val email = SessionStore.authGet(K_EMAIL)
        val refresh = SessionStore.authGet(K_REFRESH)
        if (email.isNullOrBlank() || refresh.isNullOrBlank()) return AuthState.SignedOut
        return AuthState.SignedIn(
            email = email,
            tier = if (SessionStore.authGet(K_TIER) == "premium") Entitlement.Tier.PREMIUM else Entitlement.Tier.FREE,
            expiresAt = SessionStore.authGet(K_EXPIRES),
            email2fa = SessionStore.authGetBool(K_EMAIL_2FA),
            totp2fa = SessionStore.authGetBool(K_TOTP_2FA),
            hasPassword = SessionStore.authGetBool(K_HAS_PW, default = true)
        )
    }

    fun accessToken(): String? = SessionStore.authGet(K_ACCESS)
    fun refreshToken(): String? = SessionStore.authGet(K_REFRESH)
    fun cachedTier(): Entitlement.Tier =
        (state.value as? AuthState.SignedIn)?.tier ?: Entitlement.Tier.FREE

    /** Store a fresh token pair (login / verify / refresh rotation). */
    fun saveTokens(accessToken: String, refreshToken: String) {
        SessionStore.authPut(K_ACCESS, accessToken)
        SessionStore.authPut(K_REFRESH, refreshToken)
        _state.value = readState()
    }

    fun saveProfile(profile: AuthApi.Profile) {
        SessionStore.authPut(K_EMAIL, profile.email)
        SessionStore.authPutBool(K_EMAIL_2FA, profile.email2fa)
        SessionStore.authPutBool(K_TOTP_2FA, profile.totp2fa)
        SessionStore.authPutBool(K_HAS_PW, profile.hasPassword)
        _state.value = readState()
    }

    fun saveEntitlement(info: AuthApi.EntitlementInfo) {
        SessionStore.authPut(K_TIER, if (info.tier == Entitlement.Tier.PREMIUM) "premium" else "free")
        SessionStore.authPut(K_EXPIRES, info.expiresAt)
        _state.value = readState()
    }

    /** Sign out locally: tokens and cached account data are wiped. */
    fun clearSession() {
        listOf(K_ACCESS, K_REFRESH, K_EMAIL, K_TIER, K_EXPIRES).forEach { SessionStore.authPut(it, null) }
        SessionStore.authPutBool(K_EMAIL_2FA, false)
        SessionStore.authPutBool(K_TOTP_2FA, false)
        _state.value = AuthState.SignedOut
    }
}
