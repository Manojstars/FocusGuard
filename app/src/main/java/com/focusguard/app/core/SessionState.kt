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
 * Live protection truth. Detection is Usage Access only — Focus Time runs
 * no privileged system service, so banking/security apps never see one
 * from us — and "armed" is exactly: we can draw the block screen AND
 * Usage Access can tell us which app is in front. The UI and the session
 * engine read these live signals instead of assuming protection from a
 * settings toggle alone.
 */
object ProtectionState {
    /** Last real (non-transient) foreground package the detector saw. */
    val lastDetectedPackage = MutableStateFlow<String?>(null)

    /** Whether that last detected package is on the live block list. */
    val lastDetectedBlocked = MutableStateFlow(false)

    /** Blocking can actually happen right now: overlay permission to draw
     *  the block screen, plus Usage Access to detect the foreground app. */
    fun armed(context: Context): Boolean =
        Permissions.canOverlay(context) && Permissions.hasUsageAccess(context)
}
