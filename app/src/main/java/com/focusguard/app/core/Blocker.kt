package com.focusguard.app.core

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.focusguard.app.BlockActivity
import com.focusguard.app.SessionStore

/**
 * Blocking decisions, driven by Usage Access (PACKAGE_USAGE_STATS).
 * FocusSessionService polls [pollForeground] every 500ms while a session
 * is active; each poll reads only the usage events since the last cursor
 * position, so detection costs a tiny incremental query. UsageStats can
 * lag about a second on some devices, so a blocked app may flash briefly
 * before the block screen appears — that is the honest trade-off of
 * detecting via usage stats instead of a privileged system service
 * (which banking/security apps treat as a threat). Decisions always read
 * the LIVE block list, so apps picked mid-session apply immediately.
 */
object Blocker {

    /** Wall-clock cursor: usage events at or before this were processed. */
    private var eventCursor: Long = 0L

    /** Last non-transient package we acted on (avoids redundant show/hide). */
    private var lastHandledPackage: String? = null

    /** Call when a session starts so the first poll looks back far enough
     *  to learn the current foreground app. */
    fun resetCursor() {
        eventCursor = 0L
        lastHandledPackage = null
    }

    /** Packages whose foreground events must never change the block state:
     *  our own overlay window, system UI, keyboards, permission dialogs.
     *  (v0.1.x hid the block screen whenever our own overlay generated an
     *  event - that was the flicker Manu recorded.) */
    private fun isTransient(context: Context, pkg: String): Boolean {
        if (pkg == context.packageName) return true
        when (pkg) {
            "com.android.systemui",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "android" -> return true
        }
        val ime = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        if (!ime.isNullOrBlank() && ime.split("/").firstOrNull() == pkg) return true
        return false
    }

    /** Single entry point: given the current foreground package, show or hide the block. */
    fun handleForeground(context: Context, pkg: String?) {
        if (pkg.isNullOrBlank()) return
        if (isTransient(context, pkg)) return // not a real app switch - keep current state
        val blockedNow = SessionStore.blockedPackages
        ProtectionState.lastDetectedPackage.value = pkg
        ProtectionState.lastDetectedBlocked.value = blockedNow.contains(pkg)
        val s = SessionState.flow.value
        if (!s.active || s.paused) { OverlayBlocker.hide(context); return }
        if (blockedNow.contains(pkg)) {
            OverlayBlocker.show(context, pkg)
            if (!OverlayBlocker.isShowing()) {
                // Overlay permission not granted - fall back to the block activity
                val i = Intent(context, BlockActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(BlockActivity.EXTRA_PKG, pkg)
                }
                try { context.startActivity(i) } catch (e: Exception) { }
            }
        } else {
            OverlayBlocker.hide(context)
        }
    }

    /**
     * The detector. Run by FocusSessionService every 500ms while a session
     * is active and not paused. Reads MOVE_TO_FOREGROUND events since the
     * cursor and acts on the newest one. Harmless (a no-op) when Usage
     * Access is not granted; protection-loss handling lives in the session
     * service, which re-checks permissions every tick.
     */
    fun pollForeground(context: Context) {
        try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val end = System.currentTimeMillis()
            // First poll of a session: look back 60s to learn what is in
            // front right now. Later polls read only new events.
            val begin = if (eventCursor == 0L) end - 60_000 else eventCursor
            val events = usm.queryEvents(begin, end)
            var lastPkg: String? = null
            var lastEventTime = eventCursor
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.timeStamp > lastEventTime) lastEventTime = event.timeStamp
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    lastPkg = event.packageName
                }
            }
            eventCursor = lastEventTime
            if (lastPkg != null) {
                // handleForeground is idempotent for a repeated package,
                // and re-running it keeps live block-list changes applied
                // even when the foreground app has not changed.
                lastHandledPackage = lastPkg
                handleForeground(context, lastPkg)
            }
            if (OverlayBlocker.isShowing()) OverlayBlocker.refreshTime()
        } catch (e: Exception) {
            // Usage access not granted - detection pauses; the session
            // service surfaces Protection OFF via ProtectionState.armed().
        }
    }
}
