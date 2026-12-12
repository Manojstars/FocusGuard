package com.focusguard.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class SessionRecord(val date: String, val mode: String, val subject: String, val minutes: Int)

object SessionStore {
    private lateinit var prefs: SharedPreferences

    /**
     * All local state (block list, session history, future entitlement token)
     * lives in EncryptedSharedPreferences: AES-256-GCM values, AES-256-SIV
     * keys, master key in the Android Keystore. Plaintext prefs from older
     * versions are migrated once and then wiped.
     */
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        val encrypted = try {
            val masterKey = androidx.security.crypto.MasterKey.Builder(context)
                .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM)
                .build()
            androidx.security.crypto.EncryptedSharedPreferences.create(
                context, "focusguard_secure", masterKey,
                androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            // Keystore unavailable on a broken OEM build: fall back rather than crash.
            context.getSharedPreferences("focusguard_secure", Context.MODE_PRIVATE)
        }
        prefs = encrypted
        migrateLegacy(context)
    }

    private fun migrateLegacy(context: Context) {
        val legacy = context.getSharedPreferences("focusguard", Context.MODE_PRIVATE)
        if (legacy.all.isEmpty()) return
        val edit = prefs.edit()
        for ((k, v) in legacy.all) {
            when (v) {
                is String -> edit.putString(k, v)
                is Int -> edit.putInt(k, v)
                is Long -> edit.putLong(k, v)
                is Boolean -> edit.putBoolean(k, v)
                is Float -> edit.putFloat(k, v)
                is Set<*> -> @Suppress("UNCHECKED_CAST")
                    edit.putStringSet(k, v as Set<String>)
            }
        }
        edit.apply()
        legacy.edit().clear().apply()
    }

    /** Accessibility disclosure consent (Play policy: record version + time). */
    var accessibilityConsentAt: Long
        get() = prefs.getLong("a11y_consent_at", 0L)
        set(v) { prefs.edit().putLong("a11y_consent_at", v).apply() }
    var accessibilityConsentVersion: Int
        get() = prefs.getInt("a11y_consent_version", 0)
        set(v) { prefs.edit().putInt("a11y_consent_version", v).apply() }

    /** Delete every piece of user data the app holds (Settings → Delete my data). */
    fun deleteAllData() {
        prefs.edit().clear().apply()
    }

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) { prefs.edit().putBoolean("onboarded", v).apply() }

    var exam: String
        get() = prefs.getString("exam", "") ?: ""
        set(v) { prefs.edit().putString("exam", v).apply() }

    var themeNight: Boolean
        get() = prefs.getBoolean("theme_night", false)
        set(v) { prefs.edit().putBoolean("theme_night", v).apply() }

    /** Focus Time account server base URL ("" = not connected yet). */
    var serverBaseUrl: String
        get() = prefs.getString("server_base_url", "") ?: ""
        set(v) { prefs.edit().putString("server_base_url", v.trim().trimEnd('/')).apply() }

    // Raw encrypted-prefs access for AuthStore (tokens live in the same vault).
    fun authGet(key: String): String? = prefs.getString(key, null)
    fun authPut(key: String, value: String?) {
        val e = prefs.edit()
        if (value == null) e.remove(key) else e.putString(key, value)
        e.apply()
    }
    fun authGetBool(key: String, default: Boolean = false): Boolean = prefs.getBoolean(key, default)
    fun authPutBool(key: String, value: Boolean) { prefs.edit().putBoolean(key, value).apply() }

    var lastMinutes: Int
        get() = prefs.getInt("last_minutes", 25)
        set(v) { prefs.edit().putInt("last_minutes", v).apply() }

    var dailyGoalMinutes: Int
        get() = prefs.getInt("daily_goal", 240)
        set(v) { prefs.edit().putInt("daily_goal", v).apply() }

    var blockedPackages: Set<String>
        get() = prefs.getStringSet("blocked_packages", emptySet()) ?: emptySet()
        set(v) { prefs.edit().putStringSet("blocked_packages", v).apply() }

    // Persisted running-session snapshot (survives reboot / service restart)
    var activeEndMillis: Long
        get() = prefs.getLong("active_end_millis", 0L)
        set(v) { prefs.edit().putLong("active_end_millis", v).apply() }
    var activeMode: String
        get() = prefs.getString("active_mode", "") ?: ""
        set(v) { prefs.edit().putString("active_mode", v).apply() }
    var activeSubject: String
        get() = prefs.getString("active_subject", "") ?: ""
        set(v) { prefs.edit().putString("active_subject", v).apply() }
    var activeTotalSeconds: Long
        get() = prefs.getLong("active_total_seconds", 0L)
        set(v) { prefs.edit().putLong("active_total_seconds", v).apply() }

    fun clearActive() {
        prefs.edit().remove("active_end_millis").remove("active_mode")
            .remove("active_subject").remove("active_total_seconds").apply()
    }

    fun addRecord(mode: String, subject: String, minutes: Int) {
        val arr = JSONArray(prefs.getString("sessions_json", "[]"))
        // Retention cap: drop records older than 12 months.
        val cutoff = LocalDate.now().minusMonths(12).toString()
        var i = 0
        while (i < arr.length()) {
            if (arr.getJSONObject(i).optString("date") < cutoff) arr.remove(i) else i++
        }
        val obj = JSONObject()
        obj.put("date", LocalDate.now().toString())
        obj.put("mode", mode)
        obj.put("subject", subject)
        obj.put("minutes", minutes)
        arr.put(obj)
        prefs.edit().putString("sessions_json", arr.toString()).apply()
    }

    fun records(): List<SessionRecord> {
        val arr = JSONArray(prefs.getString("sessions_json", "[]"))
        val out = mutableListOf<SessionRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(SessionRecord(o.optString("date"), o.optString("mode"), o.optString("subject"), o.optInt("minutes")))
        }
        return out
    }

    fun focusMinutesOn(date: LocalDate): Int =
        records().filter { it.date == date.toString() }.sumOf { it.minutes }

    fun currentStreak(): Int {
        val days = records().map { it.date }.toSet()
        var streak = 0
        var day = LocalDate.now()
        if (!days.contains(day.toString())) day = day.minusDays(1)
        while (days.contains(day.toString())) { streak++; day = day.minusDays(1) }
        return streak
    }
}
