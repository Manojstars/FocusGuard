package com.focusguard.app.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

data class RunningSession(
    val active: Boolean = false,
    val mode: String = "",
    val subject: String = "",
    val totalSeconds: Long = 0,
    val remainingSeconds: Long = 0,
    val elapsedSeconds: Long = 0,
    val paused: Boolean = false,
    val blocked: Set<String> = emptySet()
)

object SessionState {
    val flow = MutableStateFlow(RunningSession())
}

/**
 * Live protection truth, owned by the single AccessibilityService.
 * "Enabled in Settings" is not the same as "connected and receiving events",
 * so the UI and the session engine read these live signals instead of
 * assuming protection from a settings toggle alone.
 */
object ProtectionState {
    /** True only while BlockerAccessibilityService is bound by the system. */
    val accessibilityConnected = MutableStateFlow(false)

    /** Last real (non-transient) foreground package the detector saw. */
    val lastDetectedPackage = MutableStateFlow<String?>(null)

    /** Whether that last detected package is on the live block list. */
    val lastDetectedBlocked = MutableStateFlow(false)

    /** A detector is available: the accessibility service is connected, or
     *  Usage Access can feed the fallback poll inside that same service. */
    fun detectorArmed(context: Context): Boolean =
        accessibilityConnected.value ||
            Permissions.isAccessibilityEnabled(context) ||
            Permissions.hasUsageAccess(context)

    /** Blocking can actually happen right now: we can draw the block screen
     *  AND a detector can tell us which app is in front. */
    fun armed(context: Context): Boolean =
        Permissions.canOverlay(context) && detectorArmed(context)
}
