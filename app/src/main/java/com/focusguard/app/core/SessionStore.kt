package com.focusguard.app

import android.content.Context
import com.focusguard.app.core.SecureStore
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class SessionRecord(val date: String, val mode: String, val subject: String, val minutes: Int)

object SessionStore {
    private lateinit var store: SecureStore

    /**
     * All local state (block list, session history, account tokens)
     * lives in [SecureStore]: AES-256-GCM values under an Android
     * Keystore master key, excluded from backup/transfer. If secure
     * storage is unavailable, init throws and the app fails closed
     * with an error screen — there is no plaintext fallback.
     */
    fun init(context: Context) {
        if (::store.isInitialized) return
        store = SecureStore.open(context)
    }

    /** Delete every piece of user data the app holds (Setup → Delete my data). */
    fun deleteAllData() {
        store.clear()
    }

    var onboarded: Boolean
        get() = store.getBoolean("onboarded", false)
        set(v) { store.putBoolean("onboarded", v) }

    var themeNight: Boolean
        get() = store.getBoolean("theme_night", false)
        set(v) { store.putBoolean("theme_night", v) }

    // Raw encrypted access for AuthStore (tokens live in the same vault).
    fun authGet(key: String): String? = store.getString(key, null)
    fun authPut(key: String, value: String?) = store.putString(key, value)
    fun authGetBool(key: String, default: Boolean = false): Boolean =
        store.getBoolean(key, default)
    fun authPutBool(key: String, value: Boolean) = store.putBoolean(key, value)
    fun authGetLong(key: String, default: Long = 0L): Long =
        store.getLong(key, default)
    fun authPutLong(key: String, value: Long) = store.putLong(key, value)

    var lastMinutes: Int
        get() = store.getInt("last_minutes", 25)
        set(v) { store.putInt("last_minutes", v) }

    var dailyGoalMinutes: Int
        get() = store.getInt("daily_goal", 240)
        set(v) { store.putInt("daily_goal", v) }

    var blockedPackages: Set<String>
        get() = store.getStringSet("blocked_packages", emptySet())
        set(v) { store.putStringSet("blocked_packages", v) }

    // Persisted running-session snapshot (survives reboot / service restart)
    var activeEndMillis: Long
        get() = store.getLong("active_end_millis", 0L)
        set(v) { store.putLong("active_end_millis", v) }
    var activeMode: String
        get() = store.getString("active_mode", "") ?: ""
        set(v) { store.putString("active_mode", v) }
    var activeSubject: String
        get() = store.getString("active_subject", "") ?: ""
        set(v) { store.putString("active_subject", v) }
    var activeTotalSeconds: Long
        get() = store.getLong("active_total_seconds", 0L)
        set(v) { store.putLong("active_total_seconds", v) }

    fun clearActive() {
        store.remove("active_end_millis")
        store.remove("active_mode")
        store.remove("active_subject")
        store.remove("active_total_seconds")
    }

    fun addRecord(mode: String, subject: String, minutes: Int) {
        val arr = JSONArray(store.getString("sessions_json", "[]"))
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
        store.putString("sessions_json", arr.toString())
    }

    fun records(): List<SessionRecord> {
        val arr = JSONArray(store.getString("sessions_json", "[]"))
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
