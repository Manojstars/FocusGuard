package com.focusguard.app.core

import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Verifies ES256-signed entitlement tokens issued by the Focus Time
 * API (GET /v1/me/entitlement). The server signs with an EC P-256
 * private key held only in its environment; this public key is safe
 * to ship. A token is trusted only if:
 *  - the signature verifies,
 *  - type == "entitlement",
 *  - expiry (server time) is in the future when judged against
 *    server-anchored time (see Entitlement.effectiveNowMs), so a
 *    wall-clock rollback cannot extend Premium.
 */
object EntitlementVerifier {

    // Public half of the server entitlement signing key
    // (scripts/gen_entitlement_key.py in focustime-api). Rotating the
    // server key requires shipping a client with the new public key.
    private const val PUBLIC_KEY_PEM = """-----BEGIN PUBLIC KEY-----
MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEnqxd5sOo/fCpaAZaW1RMxXMX4oHf
MAUPHP5ZK9+A7GTtD3AMaJhFIZQioBJrpnOZOH0Rso7XfvgELCxTfx8gzA==
-----END PUBLIC KEY-----"""

    data class Verified(
        val tier: Entitlement.Tier,
        val status: String,
        val issuedAtSec: Long,
        val expiresAtSec: Long
    )

    fun verify(token: String): Verified? {
        val parts = token.split(".")
        if (parts.size != 3) return null
        return try {
            val header = JSONObject(String(b64UrlDecode(parts[0]), Charsets.UTF_8))
            if (header.optString("alg") != "ES256") return null
            val signingInput = "${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII)
            val signature = joseToDer(b64UrlDecode(parts[2])) ?: return null
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey())
            verifier.update(signingInput)
            if (!verifier.verify(signature)) return null
            val payload = JSONObject(String(b64UrlDecode(parts[1]), Charsets.UTF_8))
            if (payload.optString("type") != "entitlement") return null
            Verified(
                tier = if (payload.optString("tier") == "premium")
                    Entitlement.Tier.PREMIUM else Entitlement.Tier.FREE,
                status = payload.optString("status", "free"),
                issuedAtSec = payload.optLong("iat", 0L),
                expiresAtSec = payload.optLong("exp", 0L)
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun publicKey() = KeyFactory.getInstance("EC").generatePublic(
        X509EncodedKeySpec(
            Base64.decode(
                PUBLIC_KEY_PEM.replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replace("\n", ""),
                Base64.DEFAULT
            )
        )
    )

    private fun b64UrlDecode(s: String): ByteArray =
        Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    /** JOSE ES256 signatures are raw R||S; JCA wants DER. */
    private fun joseToDer(raw: ByteArray): ByteArray? {
        if (raw.size != 64) return null
        fun derInt(bytes: ByteArray): ByteArray {
            var b = bytes.dropWhile { it == 0.toByte() }.toByteArray()
            if (b.isEmpty()) b = byteArrayOf(0)
            if (b[0].toInt() and 0x80 != 0) b = byteArrayOf(0) + b
            return byteArrayOf(0x02, b.size.toByte()) + b
        }
        val body = derInt(raw.copyOfRange(0, 32)) + derInt(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }
}
