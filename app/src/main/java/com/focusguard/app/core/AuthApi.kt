package com.focusguard.app.core

import android.content.Context
import android.os.Build
import com.focusguard.app.BuildConfig
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.IntegrityTokenRequest
import kotlinx.coroutines.tasks.await
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Focus Time account API client (backend: focustime-api, FastAPI).
 *
 * Deliberately dependency-free: HttpURLConnection + org.json. The base
 * URL is hardcoded at build time (BuildConfig.API_BASE_URL, HTTPS only;
 * see app/build.gradle.kts). There is no user-editable server field:
 * a build either has accounts enabled against the production API, or
 * the account surface is hidden entirely (Route A).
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
        val id: String = "",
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
        val status: String?,
        val entitlementToken: String?,
        val serverTimeMs: Long?
    )

    data class TotpSetup(val secret: String, val otpauthUrl: String)

    private val deviceLabel: String get() = Build.MODEL ?: "Android"

    fun isConfigured(): Boolean =
        BuildConfig.ACCOUNTS_ENABLED && BuildConfig.API_BASE_URL.startsWith("https://")

    // ---------- low-level HTTP ----------

    private data class Raw(val status: Int, val body: JSONObject?)

    @Volatile
    var appContext: Context? = null

    /** Best-effort Play Integrity token for entitlement calls. */
    private suspend fun integrityToken(): String? {
        val ctx = appContext ?: return null
        return try {
            val manager = IntegrityManagerFactory.create(ctx)
            val request = IntegrityTokenRequest.builder()
                .setNonce(UUID.randomUUID().toString())
                .build()
            manager.requestIntegrityToken(request).await().token()
        } catch (e: Exception) {
            null // server decides whether a verdict is required
        }
    }

    private suspend fun raw(
        method: String,
        path: String,
        json: JSONObject?,
        accessToken: String?,
        integrity: String? = null
    ): ApiResult<Raw> = withContext(Dispatchers.IO) {
        val base = BuildConfig.API_BASE_URL
        if (!isConfigured()) return@withContext ApiResult.NotConfigured
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/json")
                if (accessToken != null) setRequestProperty("Authorization", "Bearer $accessToken")
                if (integrity != null) setRequestProperty("X-Integrity-Token", integrity)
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
        integrity: String? = null,
        map: (JSONObject) -> T
    ): ApiResult<T> {
        val first = when (val r = raw(method, path, json, AuthStore.accessToken(), integrity)) {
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
                val second = when (val r = raw(method, path, json, refreshed.data.accessToken, integrity)) {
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
            id = obj.optString("id"),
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

    suspend fun register(email: String, password: String, dateOfBirth: String): ApiResult<Unit> =
        when (val r = raw("POST", "/v1/auth/register",
            bodyOf("email" to email, "password" to password,
                "date_of_birth" to dateOfBirth, "device_label" to deviceLabel), null)) {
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

    suspend fun google(idToken: String, dateOfBirth: String? = null): ApiResult<LoginOutcome> =
        when (val r = raw("POST", "/v1/auth/google",
            bodyOf("id_token" to idToken, "date_of_birth" to dateOfBirth,
                "device_label" to deviceLabel), null)) {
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

    suspend fun me(): ApiResult<Profile> = authed("GET", "/v1/me", null, map = ::parseProfile)

    private fun parseEntitlement(obj: JSONObject): EntitlementInfo =
        EntitlementInfo(
            tier = if (obj.optString("tier") == "premium") Entitlement.Tier.PREMIUM else Entitlement.Tier.FREE,
            source = obj.optString("source", "default"),
            expiresAt = obj.optString("expires_at").takeIf { it.isNotBlank() && it != "null" }
                ?: obj.optString("current_period_end").takeIf { it.isNotBlank() && it != "null" },
            status = obj.optString("status").takeIf { it.isNotBlank() && it != "null" },
            entitlementToken = obj.optString("entitlement_token")
                .takeIf { it.isNotBlank() && it != "null" },
            serverTimeMs = parseServerTimeMs(obj.optString("server_time"))
        )

    suspend fun entitlement(): ApiResult<EntitlementInfo> =
        authed("GET", "/v1/me/entitlement", null, integrity = integrityToken(), map = ::parseEntitlement)

    /**
     * Route B: send a Play purchase token for server-side verification
     * (Play Developer API on the server). Returns the standard
     * entitlement shape; Premium is only ever granted by the signed
     * token in that response (see Entitlement.refreshEntitlement).
     */
    suspend fun verifyPlayPurchase(purchaseToken: String, productId: String): ApiResult<EntitlementInfo> =
        authed(
            "POST", "/v1/billing/play/verify",
            bodyOf("purchase_token" to purchaseToken, "product_id" to productId),
            integrity = integrityToken(), map = ::parseEntitlement
        )

    private fun parseServerTimeMs(iso: String): Long? = try {
        java.time.Instant.parse(iso).toEpochMilli()
    } catch (e: Exception) {
        try {
            java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()
        } catch (e2: Exception) {
            null
        }
    }

    /** Data export (GDPR/DPDP portability): returns the JSON document. */
    suspend fun exportData(): ApiResult<String> =
        authed("GET", "/v1/me/export", null) { obj -> obj.toString(2) }

    suspend fun setEmail2fa(enabled: Boolean): ApiResult<Profile> =
        authed("POST", "/v1/me/2fa/email", bodyOf("enabled" to enabled), map = ::parseProfile)

    suspend fun totpSetup(): ApiResult<TotpSetup> =
        authed("POST", "/v1/me/2fa/totp/setup", JSONObject()) { obj ->
            TotpSetup(obj.getString("secret"), obj.optString("otpauth_url"))
        }

    suspend fun totpConfirm(code: String): ApiResult<Profile> =
        authed("POST", "/v1/me/2fa/totp/confirm", bodyOf("code" to code), map = ::parseProfile)

    suspend fun disable2fa(password: String?, code: String?): ApiResult<Profile> =
        authed("POST", "/v1/me/2fa/disable", bodyOf("password" to password, "code" to code), map = ::parseProfile)

    suspend fun deleteAccount(password: String?, otp: String?): ApiResult<Unit> =
        authed("DELETE", "/v1/me", bodyOf("password" to password, "otp" to otp)) { }

    // Billing: Play Billing only (see PlayBilling.kt + verifyPlayPurchase
    // above). Web checkout was removed; the server validates purchase
    // tokens against the Play Developer API and issues signed
    // entitlement tokens.

    // ---------- error copy ----------

    /** Map a failure to short, honest UI copy. */
    fun friendlyError(result: ApiResult<*>): String = when (result) {
        is ApiResult.Success -> ""
        ApiResult.NotConfigured -> "Accounts are not available in this build."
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
            result.code == "age_gate_required" ->
                "Confirm your date of birth to create an account (18+)."
            result.code == "integrity_failed" ->
                "This device could not be verified."
            result.code == "invalid_google_token" || result.code == "google_login_failed" ->
                "Google sign-in failed. Try again."
            result.code == "play_invalid_purchase" ->
                "Google Play couldn't verify that purchase."
            result.code == "play_error" ->
                "Payment provider error. Try again in a moment."
            result.status == 503 ->
                "Payments aren't switched on yet."
            result.status == 404 -> "That isn't switched on yet on the server."
            result.message.isNotBlank() -> result.message
            else -> "Something went wrong (${result.status}). Try again."
        }
    }
}
