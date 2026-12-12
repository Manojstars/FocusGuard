package com.focusguard.app.core

import android.os.Build
import com.focusguard.app.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Focus Time account API client (backend: focustime-api, FastAPI).
 *
 * Deliberately dependency-free: HttpURLConnection + org.json. The base URL
 * comes from SessionStore.serverBaseUrl; empty means the server is not
 * connected yet and every call returns [ApiResult.NotConfigured] so the UI
 * can say so honestly instead of faking success.
 *
 * Contract verified against ~/workspace/focustime-api/app (schemas.py,
 * routers/auth.py, routers/me.py, services.py) on 2026-12-12:
 * - Token response: {access_token, refresh_token, token_type, expires_in}
 * - MFA challenge:  {mfa_required:true, method:"email"|"totp", mfa_token}
 * - Errors:         {"detail":{"code": "...", "message": "..."}}
 * - Profile:        {id, email, email_verified, has_password, providers,
 *                    mfa:{email_enabled, totp_enabled}, created_at}
 * - Entitlement:    {tier:"free"|"premium", source, expires_at}
 */
object AuthApi {

    sealed interface ApiResult<out T> {
        data class Success<T>(val data: T) : ApiResult<T>
        data class HttpError(val status: Int, val code: String, val message: String) : ApiResult<Nothing>
        data class NetworkError(val message: String) : ApiResult<Nothing>
        data object NotConfigured : ApiResult<Nothing>
    }

    data class TokenPair(val accessToken: String, val refreshToken: String)

    sealed interface LoginOutcome {
        data class Tokens(val pair: TokenPair) : LoginOutcome
        data class MfaRequired(val mfaToken: String, val method: String) : LoginOutcome
    }

    data class Profile(
        val email: String,
        val emailVerified: Boolean,
        val hasPassword: Boolean,
        val email2fa: Boolean,
        val totp2fa: Boolean
    )

    data class EntitlementInfo(
        val tier: Entitlement.Tier,
        val source: String,
        val expiresAt: String?,
        val status: String?
    )

    data class TotpSetup(val secret: String, val otpauthUrl: String)

    private val deviceLabel: String get() = Build.MODEL ?: "Android"

    fun isConfigured(): Boolean = SessionStore.serverBaseUrl.isNotBlank()

    // ---------- low-level HTTP ----------

    private data class Raw(val status: Int, val body: JSONObject?)

    private suspend fun raw(
        method: String,
        path: String,
        json: JSONObject?,
        accessToken: String?
    ): ApiResult<Raw> = withContext(Dispatchers.IO) {
        val base = SessionStore.serverBaseUrl
        if (base.isBlank()) return@withContext ApiResult.NotConfigured
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/json")
                if (accessToken != null) setRequestProperty("Authorization", "Bearer $accessToken")
                if (json != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            }
            if (json != null) {
                conn.outputStream.use { it.write(json.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = conn.responseCode
            val text = try {
                (if (status in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
            } catch (e: IOException) {
                ""
            }
            val parsed = try { if (text.isBlank()) null else JSONObject(text) } catch (e: Exception) { null }
            ApiResult.Success(Raw(status, parsed))
        } catch (e: IOException) {
            ApiResult.NetworkError(e.message ?: "network error")
        } catch (e: Exception) {
            ApiResult.NetworkError(e.message ?: "network error")
        } finally {
            conn?.disconnect()
        }
    }

    private fun <T> Raw.toResult(map: (JSONObject) -> T): ApiResult<T> {
        if (status in 200..299) {
            val obj = body ?: JSONObject()
            return try {
                ApiResult.Success(map(obj))
            } catch (e: Exception) {
                ApiResult.HttpError(status, "bad_response", "Unexpected response from server")
            }
        }
        val detail = body?.optJSONObject("detail")
        val code = detail?.optString("code")?.takeIf { it.isNotBlank() }
            ?: body?.optString("code")?.takeIf { it.isNotBlank() }
            ?: "http_$status"
        val message = detail?.optString("message")?.takeIf { it.isNotBlank() }
            ?: body?.optString("detail")?.takeIf { it.isNotBlank() }
            ?: "Request failed ($status)"
        return ApiResult.HttpError(status, code, message)
    }

    /** Authenticated call with one automatic refresh-and-retry on 401. */
    private suspend fun <T> authed(
        method: String,
        path: String,
        json: JSONObject?,
        map: (JSONObject) -> T
    ): ApiResult<T> {
        val first = when (val r = raw(method, path, json, AuthStore.accessToken())) {
            is ApiResult.Success -> r.data
            is ApiResult.HttpError -> return r
            is ApiResult.NetworkError -> return r
            ApiResult.NotConfigured -> return ApiResult.NotConfigured
        }
        if (first.status != 401) return first.toResult(map)
        // Access token expired or revoked: rotate once, then retry.
        val refreshToken = AuthStore.refreshToken()
            ?: run { AuthStore.clearSession(); return first.toResult(map) }
        when (val refreshed = refresh(refreshToken)) {
            is ApiResult.Success -> {
                AuthStore.saveTokens(refreshed.data.accessToken, refreshed.data.refreshToken)
                val second = when (val r = raw(method, path, json, refreshed.data.accessToken)) {
                    is ApiResult.Success -> r.data
                    is ApiResult.HttpError -> return r
                    is ApiResult.NetworkError -> return r
                    ApiResult.NotConfigured -> return ApiResult.NotConfigured
                }
                if (second.status == 401) AuthStore.clearSession()
                return second.toResult(map)
            }
            else -> {
                AuthStore.clearSession()
                return first.toResult(map)
            }
        }
    }

    private fun parseTokens(obj: JSONObject): TokenPair =
        TokenPair(obj.getString("access_token"), obj.getString("refresh_token"))

    private fun parseLogin(obj: JSONObject): LoginOutcome =
        if (obj.optBoolean("mfa_required", false)) {
            LoginOutcome.MfaRequired(obj.getString("mfa_token"), obj.optString("method", "email"))
        } else {
            LoginOutcome.Tokens(parseTokens(obj))
        }

    private fun parseProfile(obj: JSONObject): Profile {
        val mfa = obj.optJSONObject("mfa") ?: JSONObject()
        return Profile(
            email = obj.optString("email"),
            emailVerified = obj.optBoolean("email_verified", false),
            hasPassword = obj.optBoolean("has_password", true),
            email2fa = mfa.optBoolean("email_enabled", false),
            totp2fa = mfa.optBoolean("totp_enabled", false)
        )
    }

    private fun bodyOf(vararg pairs: Pair<String, Any?>): JSONObject {
        val o = JSONObject()
        for ((k, v) in pairs) if (v != null) o.put(k, v)
        return o
    }

    // ---------- auth endpoints ----------

    suspend fun register(email: String, password: String): ApiResult<Unit> =
        when (val r = raw("POST", "/v1/auth/register",
            bodyOf("email" to email, "password" to password, "device_label" to deviceLabel), null)) {
            is ApiResult.Success -> r.data.toResult { }
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun verifyEmail(email: String, otp: String): ApiResult<TokenPair> =
        when (val r = raw("POST", "/v1/auth/verify-email",
            bodyOf("email" to email, "otp" to otp, "device_label" to deviceLabel), null)) {
            is ApiResult.Success -> r.data.toResult(::parseTokens)
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun resendOtp(email: String, purpose: String): ApiResult<Unit> =
        when (val r = raw("POST", "/v1/auth/resend-otp",
            bodyOf("email" to email, "purpose" to purpose), null)) {
            is ApiResult.Success -> r.data.toResult { }
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun login(email: String, password: String): ApiResult<LoginOutcome> =
        when (val r = raw("POST", "/v1/auth/login",
            bodyOf("email" to email, "password" to password, "device_label" to deviceLabel), null)) {
            is ApiResult.Success -> r.data.toResult(::parseLogin)
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun loginMfa(mfaToken: String, code: String): ApiResult<TokenPair> =
        when (val r = raw("POST", "/v1/auth/login/mfa",
            bodyOf("mfa_token" to mfaToken, "code" to code, "device_label" to deviceLabel), null)) {
            is ApiResult.Success -> r.data.toResult(::parseTokens)
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun google(idToken: String): ApiResult<LoginOutcome> =
        when (val r = raw("POST", "/v1/auth/google",
            bodyOf("id_token" to idToken, "device_label" to deviceLabel), null)) {
            is ApiResult.Success -> r.data.toResult(::parseLogin)
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun refresh(refreshToken: String): ApiResult<TokenPair> =
        when (val r = raw("POST", "/v1/auth/refresh",
            bodyOf("refresh_token" to refreshToken, "device_label" to deviceLabel), null)) {
            is ApiResult.Success -> r.data.toResult(::parseTokens)
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun logout(refreshToken: String): ApiResult<Unit> =
        when (val r = raw("POST", "/v1/auth/logout",
            bodyOf("refresh_token" to refreshToken), null)) {
            is ApiResult.Success -> r.data.toResult { }
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun forgotPassword(email: String): ApiResult<Unit> =
        when (val r = raw("POST", "/v1/auth/password/forgot", bodyOf("email" to email), null)) {
            is ApiResult.Success -> r.data.toResult { }
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    suspend fun resetPassword(email: String, otp: String, newPassword: String): ApiResult<Unit> =
        when (val r = raw("POST", "/v1/auth/password/reset",
            bodyOf("email" to email, "otp" to otp, "new_password" to newPassword), null)) {
            is ApiResult.Success -> r.data.toResult { }
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
            ApiResult.NotConfigured -> ApiResult.NotConfigured
        }

    // ---------- account endpoints (authenticated) ----------

    suspend fun me(): ApiResult<Profile> = authed("GET", "/v1/me", null, ::parseProfile)

    suspend fun entitlement(): ApiResult<EntitlementInfo> =
        authed("GET", "/v1/me/entitlement", null) { obj ->
            EntitlementInfo(
                tier = if (obj.optString("tier") == "premium") Entitlement.Tier.PREMIUM else Entitlement.Tier.FREE,
                source = obj.optString("source", "default"),
                // Backend field is expires_at; current_period_end accepted too
                // so a future billing-shaped response needs no app change.
                expiresAt = obj.optString("expires_at").takeIf { it.isNotBlank() && it != "null" }
                    ?: obj.optString("current_period_end").takeIf { it.isNotBlank() && it != "null" },
                status = obj.optString("status").takeIf { it.isNotBlank() && it != "null" }
            )
        }

    suspend fun setEmail2fa(enabled: Boolean): ApiResult<Profile> =
        authed("POST", "/v1/me/2fa/email", bodyOf("enabled" to enabled), ::parseProfile)

    suspend fun totpSetup(): ApiResult<TotpSetup> =
        authed("POST", "/v1/me/2fa/totp/setup", JSONObject()) { obj ->
            TotpSetup(obj.getString("secret"), obj.optString("otpauth_url"))
        }

    suspend fun totpConfirm(code: String): ApiResult<Profile> =
        authed("POST", "/v1/me/2fa/totp/confirm", bodyOf("code" to code), ::parseProfile)

    suspend fun disable2fa(password: String?, code: String?): ApiResult<Profile> =
        authed("POST", "/v1/me/2fa/disable", bodyOf("password" to password, "code" to code), ::parseProfile)

    suspend fun deleteAccount(password: String?, otp: String?): ApiResult<Unit> =
        authed("DELETE", "/v1/me", bodyOf("password" to password, "otp" to otp)) { }

    // ---------- billing endpoints (authenticated) ----------

    suspend fun checkoutSession(plan: String): ApiResult<String> =
        authed("POST", "/v1/billing/checkout-session", bodyOf("plan" to plan)) { obj ->
            obj.getString("checkout_url")
        }

    suspend fun portalSession(): ApiResult<String> =
        authed("POST", "/v1/billing/portal-session", JSONObject()) { obj ->
            obj.getString("portal_url")
        }

    // ---------- error copy ----------

    /** Map a failure to short, honest UI copy. */
    fun friendlyError(result: ApiResult<*>): String = when (result) {
        is ApiResult.Success -> ""
        ApiResult.NotConfigured -> "Server not connected yet."
        is ApiResult.NetworkError -> "Can't reach the server. Check your connection and try again."
        is ApiResult.HttpError -> when {
            result.status == 429 -> "Too many requests. Wait a minute and try again."
            result.status == 423 || result.code == "account_locked" ->
                "Too many failed attempts. Wait a few minutes and try again."
            result.code == "session_replaced" ->
                "You were signed out because this account signed in on another device."
            result.code == "invalid_credentials" -> "Email or password is incorrect."
            result.code == "email_unverified" -> "Verify your email first — we sent you a code."
            result.code == "invalid_otp" || result.code == "invalid_code" ->
                "That code is incorrect or expired."
            result.code == "invalid_mfa_token" -> "Sign in again to continue."
            result.code == "proof_required" -> "Confirm with your password or a valid code."
            result.code == "no_totp_setup" -> "Start authenticator setup again."
            result.code == "invalid_google_token" || result.code == "google_login_failed" ->
                "Google sign-in failed. Try again."
            result.status == 404 -> "That isn't switched on yet on the server."
            result.message.isNotBlank() -> result.message
            else -> "Something went wrong (${result.status}). Try again."
        }
    }
}
