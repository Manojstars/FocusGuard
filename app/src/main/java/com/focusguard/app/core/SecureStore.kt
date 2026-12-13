package com.focusguard.app.core

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted key-value storage: AES-256-GCM values under a master key
 * held in the Android Keystore, stored in a private prefs file.
 *
 * Replaces the deprecated androidx.security-crypto
 * EncryptedSharedPreferences (alpha, unmaintained). Fails closed:
 * if the Keystore key cannot be created or used, [open] throws
 * [SecureStorageUnavailable] and the app shows a fatal error screen.
 * There is deliberately NO plaintext fallback.
 *
 * Values are type-tagged ("s:", "i:", "l:", "b:", "f:", "set:") so
 * the small typed surface SessionStore needs round-trips exactly.
 */
class SecureStorageUnavailable(message: String, cause: Throwable? = null) :
    Exception(message, cause)

class SecureStore private constructor(private val prefs: SharedPreferences) {

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? = try {
        val parts = stored.split(":", limit = 2)
        if (parts.size != 2) null else {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE, masterKey(),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }
    } catch (e: Exception) {
        // Corrupted entry or rotated key: treat as absent rather than
        // crashing; the value is unrecoverable either way.
        null
    }

    private fun raw(key: String): String? =
        prefs.getString(key, null)?.let { decrypt(it) }

    private fun put(key: String, tagged: String) {
        prefs.edit().putString(key, encrypt(tagged)).apply()
    }

    fun getString(key: String, default: String?): String? {
        val v = raw(key) ?: return default
        return if (v.startsWith("s:")) v.substring(2) else default
    }

    fun getInt(key: String, default: Int): Int {
        val v = raw(key) ?: return default
        return if (v.startsWith("i:")) v.substring(2).toIntOrNull() ?: default else default
    }

    fun getLong(key: String, default: Long): Long {
        val v = raw(key) ?: return default
        return if (v.startsWith("l:")) v.substring(2).toLongOrNull() ?: default else default
    }

    fun getBoolean(key: String, default: Boolean): Boolean {
        val v = raw(key) ?: return default
        return if (v.startsWith("b:")) v.substring(2).toBoolean() else default
    }

    fun getStringSet(key: String, default: Set<String>): Set<String> {
        val v = raw(key) ?: return default
        if (!v.startsWith("set:")) return default
        val body = v.substring(4)
        return if (body.isEmpty()) emptySet()
        else body.split(SET_SEP).toSet()
    }

    fun putString(key: String, value: String?) {
        if (value == null) remove(key) else put(key, "s:$value")
    }

    fun putInt(key: String, value: Int) = put(key, "i:$value")
    fun putLong(key: String, value: Long) = put(key, "l:$value")
    fun putBoolean(key: String, value: Boolean) = put(key, "b:$value")

    fun putStringSet(key: String, value: Set<String>) =
        put(key, "set:" + value.joinToString(SET_SEP))

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    fun isEmpty(): Boolean = prefs.all.isEmpty()

    companion object {
        private const val PREFS_NAME = "focusguard_secure_v2"
        private const val KEY_ALIAS = "focusguard_master_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val SET_SEP = ""

        private fun masterKey(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
                ?.let { return it.secretKey }
            val generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
            )
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return generator.generateKey()
        }

        /**
         * Open the store, migrating the legacy EncryptedSharedPreferences
         * vault (v0.16 and earlier) on first use. Throws
         * [SecureStorageUnavailable] if the Keystore is unusable —
         * callers must fail closed, never fall back to plaintext.
         */
        fun open(context: Context): SecureStore {
            val store = try {
                val s = SecureStore(
                    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                )
                // Probe: prove encrypt/decrypt round-trips before use.
                s.putString("__probe__", "ok")
                check(s.getString("__probe__", null) == "ok") { "probe failed" }
                s.remove("__probe__")
                s
            } catch (e: Exception) {
                throw SecureStorageUnavailable(
                    "Secure storage is unavailable on this device", e
                )
            }
            if (store.isEmpty()) migrateLegacyVault(context, store)
            return store
        }

        private fun migrateLegacyVault(context: Context, store: SecureStore) {
            // Read the old security-crypto vault once, copy everything
            // into the new store, then delete the old file. If the old
            // vault is unreadable, start fresh (data was encrypted
            // under a key we cannot use; nothing plaintext is kept).
            try {
                val masterKey = androidx.security.crypto.MasterKey.Builder(context)
                    .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM)
                    .build()
                val legacy = androidx.security.crypto.EncryptedSharedPreferences.create(
                    context, "focusguard_secure", masterKey,
                    androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
                for ((k, v) in legacy.all) {
                    when (v) {
                        is String -> store.putString(k, v)
                        is Int -> store.putInt(k, v)
                        is Long -> store.putLong(k, v)
                        is Boolean -> store.putBoolean(k, v)
                        is Float -> store.putString(k, v.toString())
                        is Set<*> -> @Suppress("UNCHECKED_CAST")
                            store.putStringSet(k, v as Set<String>)
                    }
                }
                legacy.edit().clear().apply()
                context.deleteSharedPreferences("focusguard_secure")
            } catch (e: Exception) {
                // No readable legacy vault (fresh install or broken OEM
                // Keystore state): proceed with the empty new store.
            }
            // Pre-encryption plaintext prefs (very old versions): migrate + wipe.
            val plain = context.getSharedPreferences("focusguard", Context.MODE_PRIVATE)
            if (plain.all.isNotEmpty()) {
                for ((k, v) in plain.all) {
                    when (v) {
                        is String -> store.putString(k, v)
                        is Int -> store.putInt(k, v)
                        is Long -> store.putLong(k, v)
                        is Boolean -> store.putBoolean(k, v)
                        is Set<*> -> @Suppress("UNCHECKED_CAST")
                            store.putStringSet(k, v as Set<String>)
                    }
                }
                plain.edit().clear().apply()
                context.deleteSharedPreferences("focusguard")
            }
        }
    }
}
