package com.focusguard.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.focusguard.app.core.FocusSessionService
import com.focusguard.app.core.OverlayBlocker
import com.focusguard.app.core.Permissions
import com.focusguard.app.core.ProtectionState
import com.focusguard.app.core.SessionState
import com.focusguard.app.core.UsageStatsHelper
import com.focusguard.app.ui.appLabel
import com.focusguard.app.ui.installedLaunchableApps
import java.time.LocalDate

// Super-minimal white look (Manu, 2026-12-12)
private val Bg = Color(0xFFFFFFFF)
private val BgTop = Color(0xFFFAFAF9)
private val Card = Color(0xFFF4F4F5)
private val Accent = Color(0xFF16A34A)
private val Muted = Color(0xFF71717A)
private val Ink = Color(0xFF18181B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SessionStore.init(this)
        setContent { FocusTimeRoot() }
    }
}

@Composable
fun FocusTimeRoot() {
    MaterialTheme(colorScheme = lightColorScheme(primary = Accent, background = Bg, surface = Card, onBackground = Ink, onSurface = Ink)) {
        var tab by remember { mutableStateOf(0) }
        val session by SessionState.flow.collectAsState()
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Card) {
                    listOf("Focus", "Stats", "Block", "Setup").forEachIndexed { i, label ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { tab = i },
                            label = { Text(label) },
                            icon = {
                                Icon(
                                    when (i) {
                                        0 -> Icons.Filled.Timer
                                        1 -> Icons.Filled.BarChart
                                        2 -> Icons.Filled.Block
                                        else -> Icons.Filled.Settings
                                    }, contentDescription = label
                                )
                            }
                        )
                    }
                }
            }
        ) { padding ->
            Box(
                Modifier.padding(padding).fillMaxSize()
                    .background(Brush.verticalGradient(listOf(BgTop, Bg)))
            ) {
                when {
                    // The Block tab stays reachable mid-session so apps can be
                    // picked (and apply immediately) without ending the session.
                    session.active && tab == 2 -> BlockListScreen()
                    session.active -> RunningScreen(onOpenBlock = { tab = 2 }, onOpenSetup = { tab = 3 })
                    tab == 0 -> StartScreen(onOpenBlock = { tab = 2 }, onOpenSetup = { tab = 3 })
                    tab == 1 -> StatsScreen()
                    tab == 2 -> BlockListScreen()
                    else -> PermissionsScreen()
                }
            }
        }
    }
}

/** The unique, super-minimal start page: Timer (pick a duration) or Stopwatch. Nothing else. */
@Composable
fun StartScreen(onOpenBlock: () -> Unit, onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf("Timer") }
    var minutes by remember { mutableIntStateOf(SessionStore.lastMinutes) }
    val todayMin = SessionStore.focusMinutesOn(LocalDate.now())
    val streak = SessionStore.currentStreak()
    val blockedCount = SessionStore.blockedPackages.size
    var showPermGate by remember { mutableStateOf(false) }
    var showDemo by remember { mutableStateOf(!SessionStore.onboarded) }
    fun protectionArmed() = ProtectionState.armed(context)
    fun doStart() {
        if (mode == "Timer") SessionStore.lastMinutes = minutes
        FocusSessionService.start(context, mode, "Focus", minutes)
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "F O C U S   T I M E", color = Accent, fontSize = 14.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 2.sp
        )
        Text("Deep work. No noise.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(30.dp))

        // Mode switch: Timer | Stopwatch
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Card)
                .border(1.dp, Accent.copy(alpha = 0.25f), RoundedCornerShape(50))
                .padding(4.dp)
        ) {
            listOf("Timer", "Stopwatch").forEach { m ->
                val selected = mode == m
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (selected) Accent else Color.Transparent)
                        .clickable { mode = m }
                        .padding(horizontal = 28.dp, vertical = 10.dp)
                ) {
                    Text(
                        m, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        color = if (selected) Color.White else Muted
                    )
                }
            }
        }
        Spacer(Modifier.height(30.dp))

        FocusRing(fraction = if (mode == "Timer") minutes / 180f else 0f) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (mode == "Timer") FocusSessionService.format(minutes * 60L) else "00:00",
                    color = Ink, fontSize = 62.sp, fontWeight = FontWeight.Medium
                )
                Text(
                    if (mode == "Timer") "of pure focus" else "until you stop",
                    color = Muted, fontSize = 14.sp
                )
            }
        }
        Spacer(Modifier.height(28.dp))

        if (mode == "Timer") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(15, 25, 45, 60, 90).forEach { preset ->
                    val selected = minutes == preset
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (selected) Accent.copy(alpha = 0.18f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (selected) Accent else Muted.copy(alpha = 0.35f),
                                RoundedCornerShape(50)
                            )
                            .clickable { minutes = preset }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            "$preset", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            color = if (selected) Accent else Color.White
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    "−5", color = Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { minutes = (minutes - 5).coerceAtLeast(5) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
                Text("$minutes min", color = Muted, fontSize = 14.sp)
                Text(
                    "+5", color = Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { minutes = (minutes + 5).coerceAtMost(240) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        } else {
            Text(
                "No countdown. Just start, and stop when you're done.",
                color = Muted, fontSize = 14.sp
            )
            Spacer(Modifier.height(46.dp))
        }

        Spacer(Modifier.weight(1f))
        Button(
            onClick = { if (protectionArmed()) doStart() else showPermGate = true },
            modifier = Modifier.fillMaxWidth().height(62.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White)
        ) { Text("Start focusing", fontSize = 19.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (blockedCount == 0) "No apps selected to block" else "$blockedCount apps blocked during focus",
                color = Muted, fontSize = 13.sp
            )
            Text(
                "  ·  Change", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { onOpenBlock() }.padding(vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Today $todayMin min" + if (streak > 0) "  ·  🔥 $streak-day streak" else "",
            color = Muted.copy(alpha = 0.75f), fontSize = 13.sp
        )
    }
    if (showDemo) {
        DemoDialog(onDone = {
            SessionStore.onboarded = true
            showDemo = false
            if (!protectionArmed()) showPermGate = true
        })
    }
    if (showPermGate) {
        val missing = mutableListOf<String>()
        if (!Permissions.isAccessibilityEnabled(context)) missing.add("Accessibility — instantly blocks picked apps")
        if (!Permissions.canOverlay(context)) missing.add("Display over other apps — shows the block screen")
        if (!Permissions.hasUsageAccess(context)) missing.add("Usage Access — screen-time stats + backup detection")
        AlertDialog(
            onDismissRequest = { showPermGate = false },
            title = { Text("Permissions needed to block apps") },
            text = {
                Text(
                    "Focus Time can run the timer now, but it cannot block apps until you allow:\n\n" +
                        missing.joinToString("\n") { "•  $it" } +
                        "\n\nSet them up once — it takes a minute."
                )
            },
            confirmButton = {
                Button(onClick = { showPermGate = false; onOpenSetup() }) { Text("Set up now") }
            },
            dismissButton = {
                TextButton(onClick = { showPermGate = false; doStart() }) {
                    Text("Start without blocking")
                }
            }
        )
    }
}

/** Joining demo: 3 quick cards shown on first launch (replayable from Setup). */
@Composable
fun DemoDialog(onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val pages = listOf(
        Triple("🛡️", "Welcome to Focus Time",
            "Pick a duration, tap Start focusing, and distracting apps get blocked until your session ends."),
        Triple("🚫", "Apps get blocked, instantly",
            "Open a blocked app mid-session and this screen stops you. No willpower needed — the phone does it."),
        Triple("🔥", "Build your streak",
            "Every finished session counts toward your daily goal and streak. Deep work. No noise.")
    )
    val page = pages[step]
    Dialog(onDismissRequest = onDone) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Bg),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(page.first, fontSize = 52.sp)
                Spacer(Modifier.height(16.dp))
                Text(page.second, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(page.third, color = Muted, fontSize = 15.sp)
                if (step == 1) {
                    Spacer(Modifier.height(16.dp))
                    // Mini block-screen preview
                    Column(
                        Modifier.clip(RoundedCornerShape(16.dp)).background(Card)
                            .border(1.dp, Color(0xFFE4E4E7), RoundedCornerShape(16.dp))
                            .padding(horizontal = 28.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("🛡️", fontSize = 28.sp)
                        Text("Instagram is blocked", color = Ink, fontWeight = FontWeight.Bold)
                        Text("24:59 left", color = Accent, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pages.indices.forEach { i ->
                        Box(
                            Modifier.size(if (i == step) 18.dp else 7.dp, 7.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (i == step) Accent else Color(0xFFE4E4E7))
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = { if (step < pages.lastIndex) step++ else onDone() },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White)
                ) {
                    Text(if (step < pages.lastIndex) "Next" else "Get started",
                        fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onDone) { Text("Skip demo", color = Muted) }
            }
        }
    }
}

@Composable
fun FocusRing(fraction: Float, center: @Composable () -> Unit) {
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(350), label = "ring"
    )
    Box(Modifier.size(292.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 10.dp.toPx()
            val inset = stroke / 2 + 8.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = Color(0xFFE4E4E7), startAngle = -90f, sweepAngle = 360f,
                useCenter = false, topLeft = topLeft, size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            if (animated > 0.001f) {
                drawArc(
                    color = Accent, startAngle = -90f, sweepAngle = 360f * animated,
                    useCenter = false, topLeft = topLeft, size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        center()
    }
}

@Composable
fun RunningScreen(onOpenBlock: () -> Unit, onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    val session by SessionState.flow.collectAsState()
    val a11yConnected by ProtectionState.accessibilityConnected.collectAsState()
    val protectionArmed = ProtectionState.armed(context)
    val isStopwatch = session.mode == "Stopwatch"
    val fraction = when {
        isStopwatch -> (session.elapsedSeconds % 3600) / 3600f
        session.totalSeconds > 0 -> session.remainingSeconds.toFloat() / session.totalSeconds
        else -> 0f
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "F O C U S   T I M E", color = Accent, fontSize = 14.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 2.sp
        )
        Text(if (session.paused) "Paused" else "You're in focus time", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        FocusRing(fraction = fraction) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    FocusSessionService.format(
                        if (isStopwatch) session.elapsedSeconds else session.remainingSeconds
                    ),
                    color = Ink, fontSize = 62.sp, fontWeight = FontWeight.Medium
                )
                Text(
                    if (isStopwatch) "elapsed" else "remaining",
                    color = Muted, fontSize = 14.sp
                )
            }
        }
        Spacer(Modifier.height(26.dp))
        if (session.blocked.isEmpty()) {
            Text("No apps selected to block", color = Muted, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onOpenBlock,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White)
            ) { Text("Pick apps to block", fontWeight = FontWeight.Bold) }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${session.blocked.size} apps blocked", color = Muted, fontSize = 14.sp)
                Text(
                    "  ·  Change", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onOpenBlock() }.padding(vertical = 4.dp)
                )
            }
        }
        if (!protectionArmed) {
            Spacer(Modifier.height(12.dp))
            Text(
                "Protection is OFF — apps cannot be blocked right now.",
                color = Color(0xFFB3261E), fontSize = 14.sp, fontWeight = FontWeight.Bold
            )
            TextButton(onClick = onOpenSetup) { Text("Fix in Setup", color = Accent, fontWeight = FontWeight.Bold) }
        } else if (!a11yConnected && Permissions.isAccessibilityEnabled(context)) {
            Spacer(Modifier.height(12.dp))
            Text(
                "Accessibility is on but not connected yet. If blocking does not react, toggle it off and on in Setup.",
                color = Muted, fontSize = 12.sp
            )
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = {
                    FocusSessionService.send(
                        context,
                        if (session.paused) FocusSessionService.ACTION_RESUME
                        else FocusSessionService.ACTION_PAUSE
                    )
                },
                modifier = Modifier.weight(1f).height(56.dp),
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    if (session.paused) "Resume" else "Pause",
                    color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold
                )
            }
            Button(
                onClick = { FocusSessionService.send(context, FocusSessionService.ACTION_STOP) },
                modifier = Modifier.weight(1f).height(56.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB3261E))
            ) { Text("End", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        }
        if (!isStopwatch) {
            Text(
                "Ending early still saves sessions of 1+ minute to your stats.",
                color = Muted.copy(alpha = 0.75f), fontSize = 12.sp,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}

@Composable
fun StatsScreen() {
    val context = LocalContext.current
    val records = remember { SessionStore.records().reversed() }
    val usage = remember { UsageStatsHelper.todayUsage(context) }
    LazyColumn(Modifier.fillMaxSize().padding(20.dp)) {
        item {
            Text("Stats", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("This week: ${records.filter { it.date >= LocalDate.now().minusDays(6).toString() }.sumOf { it.minutes }} focus min", color = Accent, fontSize = 17.sp)
            Text("Streak: ${SessionStore.currentStreak()} days", color = Muted)
            Spacer(Modifier.height(18.dp))
            Text("Recent sessions", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        if (records.isEmpty()) {
            item { Text("No sessions yet. Start your first focus session.", color = Muted) }
        }
        items(records.take(20)) { r ->
            Text("${r.date} · ${r.mode} · ${r.minutes} min", color = Ink, modifier = Modifier.padding(vertical = 4.dp))
        }
        item {
            Spacer(Modifier.height(18.dp))
            Text("Top apps today (screen time)", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (usage.isEmpty()) Text("Grant Usage Access in Setup to see screen time.", color = Muted)
        }
        items(usage) { u ->
            Text("${appLabel(context, u.pkg)} · ${u.minutes} min", color = Muted, modifier = Modifier.padding(vertical = 3.dp))
        }
    }
}

@Composable
fun BlockListScreen() {
    val context = LocalContext.current
    val apps = remember { installedLaunchableApps(context) }
    var blocked by remember { mutableStateOf(SessionStore.blockedPackages) }
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("Block list", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("These apps are blocked during every focus session.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Search apps") }, modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn {
            items(apps.filter { it.label.contains(query, ignoreCase = true) }) { app ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(app.label, color = Ink, fontSize = 16.sp)
                        Text(app.pkg, color = Muted, fontSize = 11.sp)
                    }
                    Switch(
                        checked = blocked.contains(app.pkg),
                        onCheckedChange = { on ->
                            blocked = if (on) blocked + app.pkg else blocked - app.pkg
                            SessionStore.blockedPackages = blocked
                            // Apply immediately, including to a running session:
                            // the blocker reads the live list, and the running
                            // screen re-reads its count from the session flow.
                            SessionState.flow.value =
                                SessionState.flow.value.copy(blocked = blocked)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun PermissionsScreen() {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val unused = refresh
    var pendingAsk by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
    var showA11yDisclosure by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDemoReplay by remember { mutableStateOf(false) }
    val session by SessionState.flow.collectAsState()
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    LazyColumn(Modifier.fillMaxSize().padding(20.dp)) {
        item {
            Text("Setup & permissions", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Blocking needs these. Each one is asked with a reason, and blocking data never leaves your device.", color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            PermissionRow("Usage Access", "Detect the app in front of you + screen-time stats", Permissions.hasUsageAccess(context)) {
                pendingAsk = Triple("Allow Usage Access?", "Focus Time uses it to detect which app is in front of you and to show screen-time stats. Next, Android opens a settings page - switch Focus Time on there, then come back. Blocking data never leaves your device.") {
                    try { context.startActivity(Permissions.usageAccessIntent()) } catch (e: Exception) { }
                }
            }
            PermissionRow("Accessibility", "The one service that detects and instantly blocks apps you picked", Permissions.isAccessibilityEnabled(context)) {
                showA11yDisclosure = true
            }
            if (!Permissions.isAccessibilityEnabled(context)) {
                Text("If the Focus Time toggle in Accessibility settings is greyed out or says 'Restricted setting' (Android does this for apps installed outside the Play Store): 1) tap 'Open Focus Time app info' below, 2) tap the ⋮ menu at the top right, 3) tap 'Allow restricted settings' and confirm with your PIN, 4) come back and allow Accessibility.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                OutlinedButton(onClick = {
                    try { context.startActivity(Permissions.appDetailsIntent(context)) } catch (e: Exception) { }
                }) { Text("Open Focus Time app info", color = Ink) }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Card), modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("One button only", color = Ink, fontWeight = FontWeight.Bold)
                    Text(
                        "During a session you should see ONE floating button: Focus Time's green shield. " +
                        "Tap it for time left, Pause, Resume and End. Focus Time never asks Android for its own accessibility button. " +
                        "If a second grey button still floats on your screen, it is your phone's accessibility shortcut — turn it off once: " +
                        "Settings → Accessibility → Installed apps → Focus Time → turn off \"Accessibility button\" (on some phones it is called \"Shortcut\").",
                        color = Muted, fontSize = 12.sp
                    )
                    OutlinedButton(onClick = {
                        try { context.startActivity(Permissions.accessibilityIntent()) } catch (e: Exception) { }
                    }, modifier = Modifier.padding(top = 8.dp)) { Text("Open Accessibility settings", color = Ink) }
                }
            }
            PermissionRow("Display over other apps", "Show the block screen + floating session button over other apps", Permissions.canOverlay(context)) {
                pendingAsk = Triple("Allow display over other apps?", "Focus Time draws the block screen and the small floating session button over distracting apps. Next, Android opens a page for Focus Time - turn the switch on, then come back.") {
                    try { context.startActivity(Permissions.overlayIntent(context)) } catch (e: Exception) { }
                }
            }
            PermissionRow("Notifications", "Session timer in your notification bar", Permissions.hasNotifications(context)) {
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            PermissionRow("Background running (battery)", "So Android does not kill your session timer mid-focus", Permissions.isIgnoringBattery(context)) {
                pendingAsk = Triple("Allow background running?", "Android will now ask with its own Allow / Deny popup. Allowing keeps your focus session alive while the screen is off.") {
                    try { context.startActivity(Permissions.batteryIntent(context)) } catch (e: Exception) { }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("Daily goal", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(60, 120, 240, 360).forEach { g ->
                    FilterChip(
                        selected = SessionStore.dailyGoalMinutes == g,
                        onClick = { SessionStore.dailyGoalMinutes = g; refresh++ },
                        label = { Text("${g / 60}h") }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = { SessionStore.onboarded = true; refresh++ }, modifier = Modifier.fillMaxWidth()) {
                Text(if (SessionStore.onboarded) "Setup saved ✓" else "Save setup")
            }
            Text("Tip: after changing a permission, come back here — the ticks update when you revisit this tab.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            if (pendingAsk != null) {
                val ask = pendingAsk!!
                AlertDialog(
                    onDismissRequest = { pendingAsk = null },
                    title = { Text(ask.first) },
                    text = { Text(ask.second) },
                    confirmButton = { Button(onClick = { val a = ask.third; pendingAsk = null; a() }) { Text("Allow") } },
                    dismissButton = { TextButton(onClick = { pendingAsk = null }) { Text("Not now") } }
                )
            }
            if (showA11yDisclosure) {
                // Play prominent disclosure: shown BEFORE the Settings intent,
                // names the data, purpose, and on-device-only handling.
                AlertDialog(
                    onDismissRequest = { showA11yDisclosure = false },
                    title = { Text("Before you turn on Accessibility") },
                    text = {
                        Text(
                            "Focus Time uses Android's Accessibility service for one purpose: " +
                            "to block the apps you picked the moment you open them during a focus session.\n\n" +
                            "What it sees: the name of the app currently on your screen (for example, Instagram). " +
                            "Android reports this whenever the service is on, including outside focus sessions; " +
                            "Focus Time only acts on it while a session is running.\n\n" +
                            "What it never sees: screen content, messages, passwords, or what you type. " +
                            "This information is processed only on your phone, is never stored, and is never shared.\n\n" +
                            "Next, Android opens Accessibility settings - choose Installed apps, then Focus Time, " +
                            "then switch it on. If the switch is locked, follow the restricted-settings steps on this screen first."
                        )
                    },
                    confirmButton = {
                        Button(onClick = {
                            SessionStore.accessibilityConsentAt = System.currentTimeMillis()
                            SessionStore.accessibilityConsentVersion = 1
                            showA11yDisclosure = false
                            try { context.startActivity(Permissions.accessibilityIntent()) } catch (e: Exception) { }
                        }) { Text("I agree") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showA11yDisclosure = false }) { Text("No thanks") }
                    }
                )
            }
            Spacer(Modifier.height(18.dp))
            Text("Privacy & your data", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Your block list and session history are encrypted on this phone and never backed up or shared.", color = Muted, fontSize = 12.sp)
            OutlinedButton(onClick = {
                try {
                    context.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://github.com/Manojstars/FocusGuard/blob/main/docs/privacy-policy.md")
                        )
                    )
                } catch (e: Exception) { }
            }, modifier = Modifier.fillMaxWidth()) { Text("Privacy policy", color = Ink) }
            OutlinedButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Delete all my data", color = Color(0xFFB3261E))
            }
            if (showDeleteConfirm) {
                AlertDialog(
                    onDismissRequest = { showDeleteConfirm = false },
                    title = { Text("Delete all my data?") },
                    text = { Text("This permanently deletes your block list, session history, streaks and settings from this phone. This cannot be undone.") },
                    confirmButton = {
                        Button(onClick = {
                            SessionStore.deleteAllData()
                            showDeleteConfirm = false
                            refresh++
                        }) { Text("Delete") }
                    },
                    dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
                )
            }
            Spacer(Modifier.height(18.dp))
            Text("Demo & controls", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { showDemoReplay = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Replay joining demo", color = Ink)
            }
            if (showDemoReplay) DemoDialog(onDone = { showDemoReplay = false })
            Text("Session controls live in one place: the green shield button that floats during a session (time left, Pause, Resume, End).", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(18.dp))
            Text("Diagnostics", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            var diag by remember { mutableStateOf("") }
            Button(onClick = {
                val s = SessionState.flow.value
                val lastPkg = ProtectionState.lastDetectedPackage.value
                    ?: UsageStatsHelper.lastForegroundPackage(context)
                diag = "Accessibility in Settings: " + (if (Permissions.isAccessibilityEnabled(context)) "ON" else "OFF") +
                    "\nAccessibility service connected: " + (if (ProtectionState.accessibilityConnected.value) "YES" else "NO") +
                    "\nOverlay (display over apps): " + (if (Permissions.canOverlay(context)) "GRANTED" else "NOT granted") +
                    "\nUsage Access: " + (if (Permissions.hasUsageAccess(context)) "GRANTED" else "NOT granted") +
                    "\nProtection armed: " + (if (ProtectionState.armed(context)) "YES" else "NO") +
                    "\nSession running: " + (if (s.active) "YES (" + s.mode + ")" else "NO") +
                    "\nApps in block list: " + SessionStore.blockedPackages.size +
                    "\nLast app detected in front: " + (lastPkg ?: "none detected") +
                    (if (lastPkg != null) " (" + (if (SessionStore.blockedPackages.contains(lastPkg)) "blocked" else "not blocked") + ")" else "")
            }, modifier = Modifier.fillMaxWidth()) { Text("Run diagnostics") }
            if (diag.isNotEmpty()) Text(diag, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            OutlinedButton(onClick = {
                val appCtx = context.applicationContext
                OverlayBlocker.show(appCtx, "com.instagram.android")
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ OverlayBlocker.hide(appCtx) }, 5000)
            }, modifier = Modifier.fillMaxWidth()) { Text("Test block screen (5 seconds)", color = Ink) }
            Text("Test: tapping this should cover the screen with the block screen for 5 seconds. If nothing appears, the overlay permission is not active.", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun PermissionRow(title: String, desc: String, granted: Boolean, onOpen: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Card), modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, fontWeight = FontWeight.Bold)
                Text(desc, color = Muted, fontSize = 12.sp)
            }
            if (granted) Text("✓ On", color = Accent, fontWeight = FontWeight.Bold)
            else Button(onClick = onOpen) { Text("Allow") }
        }
    }
}
