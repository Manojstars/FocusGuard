package com.focusguard.app.core

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.MainActivity
import com.focusguard.app.SessionStore
import java.util.concurrent.TimeUnit

/**
 * Focus session timer engine AND foreground detector. While a session is
 * active, a 500ms poll asks Blocker (Usage Access events) which app is in
 * front and shows/hides the block screen; no polling happens outside a
 * session. This service also runs the clock, the notification, and the
 * floating shield button.
 * Security: all in-process timing uses SystemClock.elapsedRealtime() (monotonic),
 * so changing the phone clock cannot end a session early, inflate a stopwatch,
 * or forge streak credit. Wall-clock time is persisted only to resume a timer
 * after reboot, and credit is capped at monotonic-measured, protected time.
 */
class FocusSessionService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var endElapsed: Long = 0          // elapsedRealtime deadline (Timer)
    private var startElapsed: Long = 0        // elapsedRealtime start (Stopwatch)
    private var pausedRemaining: Long = 0
    private var pausedElapsed: Long = 0
    private var pomodoroBreaks: Boolean = false
    private var inBreak: Boolean = false
    private var protectedSeconds: Long = 0    // seconds where blocking was actually armed
    private var protectionOff: Boolean = false

    private fun now() = SystemClock.elapsedRealtime()

    /** Blocking is armed only if we can draw the block screen AND Usage
     *  Access can tell us which app is in front. Re-checked every tick so
     *  revoking either permission mid-session flips the notification to
     *  Protection OFF and stops credit, instead of failing silently. */
    private fun protectionArmed(): Boolean = ProtectionState.armed(this)

    /** Foreground detector: polls Usage Access events every 500ms while a
     *  session is active. UsageStats can lag about a second, so a blocked
     *  app may flash briefly before the block screen appears. */
    private val detect = object : Runnable {
        override fun run() {
            val s = SessionState.flow.value
            if (!s.active) return
            if (!s.paused) {
                Blocker.pollForeground(this@FocusSessionService)
            } else if (OverlayBlocker.isShowing()) {
                // Paused while the block screen was up.
                OverlayBlocker.hide(this@FocusSessionService)
            }
            handler.postDelayed(this, 500)
        }
    }

    private fun startDetector() {
        Blocker.resetCursor()
        handler.removeCallbacks(detect)
        handler.post(detect)
    }

    private val tick = object : Runnable {
        override fun run() {
            val s = SessionState.flow.value
            if (!s.active) return
            if (s.paused) { handler.postDelayed(this, 1000); return }

            protectionOff = !protectionArmed()
            if (!protectionOff) protectedSeconds++

            if (s.mode == "Stopwatch") {
                val elapsed = (now() - startElapsed) / 1000
                SessionState.flow.value = s.copy(elapsedSeconds = elapsed)
                updateNotification(elapsed)
                FloatingButton.refresh()
                handler.postDelayed(this, 1000)
                return
            }
            val remaining = ((endElapsed - now()) / 1000).coerceAtLeast(0)
            SessionState.flow.value = s.copy(remainingSeconds = remaining)
            updateNotification(remaining)
            if (remaining <= 0) {
                if (pomodoroBreaks && !inBreak) {
                    inBreak = true
                    endElapsed = now() + 5 * 60 * 1000
                    SessionState.flow.value = SessionState.flow.value.copy(
                        mode = SessionState.flow.value.mode + " (Break)", remainingSeconds = 300
                    )
                    handler.postDelayed(this, 1000)
                    return
                }
                completeSession()
                return
            }
            FloatingButton.refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always enter foreground first: a system restart (null intent) must not
        // crash with an FGS timeout, and command intents arrive via
        // startForegroundService() which requires this within ~5 seconds.
        val current = SessionState.flow.value
        startForeground(
            NOTIF_ID,
            buildNotification(
                if (current.mode == "Stopwatch") current.elapsedSeconds
                else current.remainingSeconds
            )
        )
        when (intent?.action) {
            ACTION_START -> {
                val mode = intent.getStringExtra(EXTRA_MODE) ?: "Timer"
                val subject = intent.getStringExtra(EXTRA_SUBJECT) ?: "Focus"
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 25)
                pomodoroBreaks = mode == "Pomodoro"
                inBreak = false
                protectedSeconds = 0
                protectionOff = false
                startElapsed = now()
                pausedElapsed = 0
                val totalSec = if (mode == "Stopwatch") 0L else minutes * 60L
                endElapsed = if (mode == "Stopwatch") Long.MAX_VALUE / 2 else now() + totalSec * 1000
                SessionState.flow.value = RunningSession(
                    active = true, mode = mode, subject = subject,
                    totalSeconds = totalSec, remainingSeconds = totalSec,
                    blocked = SessionStore.blockedPackages
                )
                if (mode != "Stopwatch") {
                    // Wall-clock copy only for reboot resume; credit stays monotonic.
                    SessionStore.activeEndMillis = System.currentTimeMillis() + totalSec * 1000
                    SessionStore.activeMode = mode
                    SessionStore.activeSubject = subject
                    SessionStore.activeTotalSeconds = totalSec
                }
                startForeground(NOTIF_ID, buildNotification(if (mode == "Stopwatch") 0 else totalSec))
                FloatingButton.show(this)
                startDetector()
                handler.removeCallbacks(tick); handler.post(tick)
            }
            ACTION_PAUSE -> {
                val s = SessionState.flow.value
                if (s.active && !s.paused) {
                    if (s.mode == "Stopwatch") {
                        pausedElapsed = (now() - startElapsed) / 1000
                        SessionState.flow.value = s.copy(paused = true, elapsedSeconds = pausedElapsed)
                    } else {
                        pausedRemaining = ((endElapsed - now()) / 1000).coerceAtLeast(0)
                        SessionState.flow.value = s.copy(paused = true, remainingSeconds = pausedRemaining)
                    }
                }
            }
            ACTION_RESUME -> {
                val s = SessionState.flow.value
                if (s.active && s.paused) {
                    if (s.mode == "Stopwatch") {
                        startElapsed = now() - pausedElapsed * 1000
                    } else {
                        endElapsed = now() + pausedRemaining * 1000
                        SessionStore.activeEndMillis =
                            System.currentTimeMillis() + pausedRemaining * 1000
                    }
                    SessionState.flow.value = s.copy(paused = false)
                }
            }
            ACTION_STOP -> {
                val s = SessionState.flow.value
                if (s.active) creditSession(s)
                endSession()
            }
            ACTION_RESUME_SAVED, null -> {
                // Boot resume or system restart with a null intent.
                if (SessionState.flow.value.active) {
                    startDetector()
                    handler.removeCallbacks(tick); handler.post(tick)
                } else {
                    val endWall = SessionStore.activeEndMillis
                    val remainingWall = (endWall - System.currentTimeMillis()) / 1000
                    val total = SessionStore.activeTotalSeconds
                    if (endWall > 0 && remainingWall in 1..total) {
                        endElapsed = now() + remainingWall * 1000
                        startElapsed = now() - (total - remainingWall) * 1000
                        protectedSeconds = 0
                        SessionState.flow.value = RunningSession(
                            active = true, mode = SessionStore.activeMode,
                            subject = SessionStore.activeSubject,
                            totalSeconds = total, remainingSeconds = remainingWall,
                            blocked = SessionStore.blockedPackages
                        )
                        startForeground(NOTIF_ID, buildNotification(remainingWall))
                        FloatingButton.show(this)
                        startDetector()
                        handler.removeCallbacks(tick); handler.post(tick)
                    } else {
                        SessionStore.clearActive()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
        return START_STICKY
    }

    /** Credit only monotonic, protected time — never the nominal timer length. */
    private fun creditSession(s: RunningSession) {
        val monoElapsed = if (s.mode == "Stopwatch") (now() - startElapsed) / 1000
            else (s.totalSeconds - ((endElapsed - now()) / 1000).coerceAtLeast(0))
                .coerceIn(0, s.totalSeconds)
        val credited = minOf(monoElapsed, protectedSeconds + 2) // +2s tick tolerance
        val mins = (credited / 60).toInt()
        if (mins >= 1) {
            SessionStore.addRecord(s.mode.replace(" (Break)", ""), s.subject, mins)
        }
    }

    private fun completeSession() {
        creditSession(SessionState.flow.value)
        endSession()
    }

    private fun endSession() {
        OverlayBlocker.hide(this)
        FloatingButton.hideAll(this)
        handler.removeCallbacks(detect)
        handler.removeCallbacks(tick)
        SessionState.flow.value = RunningSession()
        SessionStore.clearActive()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(seconds: Long): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (protectionOff) "⚠️ Protection OFF" else "Focus session running"
        val text = if (protectionOff)
            "Blocking permissions were turned off. Tap to fix."
        else "Time left: " + format(seconds)
        return NotificationCompat.Builder(this, FocusGuardApp.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(seconds: Long) {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(seconds))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(detect)
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.focusguard.app.START"
        const val ACTION_PAUSE = "com.focusguard.app.PAUSE"
        const val ACTION_RESUME = "com.focusguard.app.RESUME"
        const val ACTION_STOP = "com.focusguard.app.STOP"
        const val ACTION_RESUME_SAVED = "com.focusguard.app.RESUME_SAVED"
        const val EXTRA_MODE = "mode"
        const val EXTRA_SUBJECT = "subject"
        const val EXTRA_MINUTES = "minutes"
        private const val NOTIF_ID = 42

        fun format(sec: Long): String {
            val h = TimeUnit.SECONDS.toHours(sec)
            val m = TimeUnit.SECONDS.toMinutes(sec) % 60
            val s = sec % 60
            return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
        }

        fun start(context: Context, mode: String, subject: String, minutes: Int) {
            val i = Intent(context, FocusSessionService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MODE, mode); putExtra(EXTRA_SUBJECT, subject); putExtra(EXTRA_MINUTES, minutes)
            }
            context.startForegroundService(i)
        }

        fun send(context: Context, action: String) {
            // startForegroundService (not startService): safe when the app is
            // backgrounded and the service was killed; onStartCommand enters
            // foreground immediately to satisfy the FGS contract.
            context.startForegroundService(
                Intent(context, FocusSessionService::class.java).apply { this.action = action }
            )
        }
    }
}
