package com.focusguard.app.core

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.MainActivity

/**
 * THE single AccessibilityService for Focus Time. It owns every
 * accessibility-side function:
 *  - foreground-app detection (window-state events, primary detector)
 *  - the UsageStats fallback poll (same service, once a second in-session)
 *  - block-overlay triggering (via Blocker)
 *  - session-state awareness (block screen hides when the session ends/pauses)
 *  - protection-loss detection (alerts if this service is unbound mid-session)
 *
 * It never requests Android's accessibility button: the app's green shield
 * overlay is the one in-session control.
 */
class BlockerAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())

    private val poll = object : Runnable {
        override fun run() {
            val s = SessionState.flow.value
            if (s.active && !s.paused) {
                Blocker.pollForegroundFallback(this@BlockerAccessibilityService)
            } else if (OverlayBlocker.isShowing()) {
                // Session ended or paused while the block screen was up.
                OverlayBlocker.hide(this@BlockerAccessibilityService)
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        // Guarantee Android does not draw its own floating accessibility
        // button for us, whatever the static config or an OEM default says.
        try {
            val info = serviceInfo
            if (info != null) {
                info.flags = info.flags and
                    AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON.inv()
                serviceInfo = info
            }
        } catch (e: Exception) { }
        ProtectionState.accessibilityConnected.value = true
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        Blocker.handleForeground(this, event.packageName?.toString())
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        ProtectionState.accessibilityConnected.value = false
        handler.removeCallbacks(poll)
        val s = SessionState.flow.value
        if (s.active && !s.paused) postProtectionOffAlert()
        return false
    }

    override fun onDestroy() {
        ProtectionState.accessibilityConnected.value = false
        handler.removeCallbacks(poll)
        super.onDestroy()
    }

    /** Protection-loss alert: Accessibility was switched off mid-session,
     *  so blocking can no longer be trusted until it is back on. */
    private fun postProtectionOffAlert() {
        try {
            val openIntent = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notif = NotificationCompat.Builder(this, FocusGuardApp.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("⚠️ Protection OFF")
                .setContentText("Accessibility was turned off during your focus session. Tap to fix.")
                .setContentIntent(openIntent)
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(PROTECTION_NOTIF_ID, notif)
        } catch (e: Exception) { }
    }

    companion object {
        private const val PROTECTION_NOTIF_ID = 43
    }
}
