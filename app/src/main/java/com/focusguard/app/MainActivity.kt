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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
import com.focusguard.app.core.AuthStore
import com.focusguard.app.core.UsageStatsHelper
import com.focusguard.app.ui.AccountScreen
import com.focusguard.app.ui.appLabel
import com.focusguard.app.ui.installedLaunchableApps
import java.time.LocalDate

// Day / Night palettes (Manu, 2026-12-12): super-minimal white by day,
// deep green-black by night. Toggled from the start page and Setup.
data class Palette(
    val bg: Color, val bgTop: Color, val card: Color,
    val accent: Color, val muted: Color, val ink: Color, val line: Color
)
private val DayPal = Palette(
    bg = Color(0xFFFFFFFF), bgTop = Color(0xFFFAFAF9), card = Color(0xFFF4F4F5),
    accent = Color(0xFF15803D), muted = Color(0xFF52525B),
    ink = Color(0xFF18181B), line = Color(0xFFE4E4E7)
)
private val NightPal = Palette(
    bg = Color(0xFF07130D), bgTop = Color(0xFF0B2016), card = Color(0xFF0E241A),
    accent = Color(0xFF7CFC9A), muted = Color(0xFFB7E4C7),
    ink = Color(0xFFFFFFFF), line = Color(0xFF1E3A2A)
)
val LocalPalette = compositionLocalOf { DayPal }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val storageOk = try {
            SessionStore.init(this)
            !(application as? FocusGuardApp)?.secureStorageFailed.or(false)
        } catch (e: Exception) {
            false
        }
        setContent {
            if (storageOk) FocusTimeRoot() else SecureStorageErrorScreen()
        }
    }
}

private fun Boolean?.or(default: Boolean): Boolean = this ?: default

/** Fail-closed state: encrypted storage unavailable. The app stores
 *  nothing in plaintext, so it cannot run safely on this device. */
@Composable
fun SecureStorageErrorScreen() {
    MaterialTheme {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(16.dp))
            Text("Secure storage unavailable", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "Focus Time keeps your data encrypted with the Android Keystore, " +
                    "which is not responding on this device. Nothing was stored " +
                    "insecurely. Restart the phone and try again; if this persists, " +
                    "contact support.",
                fontSize = 15.sp
            )
        }
    }
}

@Composable
fun FocusTimeRoot() {
    var night by remember { mutableStateOf(SessionStore.themeNight) }
    val pal = if (night) NightPal else DayPal
    CompositionLocalProvider(LocalPalette provides pal) {
    MaterialTheme(
        colorScheme = if (night)
            darkColorScheme(primary = pal.accent, background = pal.bg, surface = pal.card, onBackground = pal.ink, onSurface = pal.ink)
        else
            lightColorScheme(primary = pal.accent, background = pal.bg, surface = pal.card, onBackground = pal.ink, onSurface = pal.ink)
    ) {
        // Route A: the Account tab exists only in accounts-enabled
        // builds. The release build is the complete free core.
        val tabs = remember {
            buildList {
                add("Focus"); add("Stats"); add("Block")
                if (BuildConfig.ACCOUNTS_ENABLED) add("Account")
                add("Setup")
            }
        }
        var tab by remember { mutableStateOf("Focus") }
        val session by SessionState.flow.collectAsState()
        Scaffold(
            containerColor = pal.bg,
            bottomBar = {
                NavigationBar(containerColor = pal.card) {
                    tabs.forEach { label ->
                        NavigationBarItem(
                            selected = tab == label, onClick = { tab = label },
                            label = { Text(label) },
                            icon = {
                                Icon(
                                    when (label) {
                                        "Focus" -> Icons.Filled.Timer
                                        "Stats" -> Icons.Filled.BarChart
                                        "Block" -> Icons.Filled.Block
                                        "Account" -> Icons.Filled.Person
                                        else -> Icons.Filled.Settings
                                    }, contentDescription = label
                                )
                            }
                        )
                    }
                }
            }
        ) { padding ->
            // Large-screen quality: content is width-capped and centred
            // on tablets/foldables instead of stretching edge to edge.
            Box(
                Modifier.padding(padding).fillMaxSize()
                    .background(Brush.verticalGradient(listOf(pal.bgTop, pal.bg))),
                contentAlignment = Alignment.TopCenter
            ) {
              Box(Modifier.widthIn(max = 640.dp).fillMaxHeight()) {
                when {
                    session.active && tab == "Block" -> BlockListScreen()
                    session.active && tab == "Account" && BuildConfig.ACCOUNTS_ENABLED -> AccountScreen()
                    session.active -> RunningScreen(onOpenBlock = { tab = "Block" }, onOpenSetup = { tab = "Setup" })
                    tab == "Focus" -> StartScreen(onOpenBlock = { tab = "Block" }, onOpenSetup = { tab = "Setup" }, night = night, onToggleNight = { night = it; SessionStore.themeNight = it })
                    tab == "Stats" -> StatsScreen()
                    tab == "Block" -> BlockListScreen()
                    tab == "Account" && BuildConfig.ACCOUNTS_ENABLED -> AccountScreen()
                    else -> PermissionsScreen(night = night, onToggleNight = { night = it; SessionStore.themeNight = it })
                }
              }
            }
        }
    }
    }
}

/** The unique, super-minimal start page: Timer (pick a duration) or Stopwatch. Nothing else. */
@Composable
fun StartScreen(onOpenBlock: () -> Unit, onOpenSetup: () -> Unit, night: Boolean, onToggleNight: (Boolean) -> Unit) {
    val pal = LocalPalette.current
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
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "F O C U S   T I M E", color = pal.accent, fontSize = 14.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 2.sp
                )
                Text("Deep work. No noise.", color = pal.muted, fontSize = 14.sp)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                IconButton(onClick = { onToggleNight(!night) }) {
                    Icon(
                        if (night) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = if (night) "Switch to day theme" else "Switch to night theme",
                        tint = pal.ink
                    )
                }
            }
        }
        Spacer(Modifier.height(30.dp))

        // Mode switch: Timer | Stopwatch
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(pal.card)
                .border(1.dp, pal.accent.copy(alpha = 0.25f), RoundedCornerShape(50))
                .padding(4.dp).selectableGroup()
        ) {
            listOf("Timer", "Stopwatch").forEach { m ->
                val selected = mode == m
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (selected) pal.accent else Color.Transparent)
                        .selectable(selected = selected, role = Role.RadioButton) { mode = m }
                        .padding(horizontal = 28.dp, vertical = 10.dp)
                ) {
                    Text(
                        m, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        color = if (selected) Color.White else pal.muted
                    )
                }
            }
        }
        Spacer(Modifier.height(30.dp))

        FocusRing(
            fraction = if (mode == "Timer") minutes / 180f else 0f,
            description = if (mode == "Timer") "Timer set to $minutes minutes" else "Stopwatch, not started"
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (mode == "Timer") FocusSessionService.format(minutes * 60L) else "00:00",
                    color = pal.ink, fontSize = 62.sp, fontWeight = FontWeight.Medium
                )
                Text(
                    if (mode == "Timer") "of pure focus" else "until you stop",
                    color = pal.muted, fontSize = 14.sp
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
                            .background(if (selected) pal.accent.copy(alpha = 0.18f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (selected) pal.accent else pal.muted.copy(alpha = 0.35f),
                                RoundedCornerShape(50)
                            )
                            .selectable(selected = selected, role = Role.RadioButton) { minutes = preset }
                            .semantics { contentDescription = "$preset minutes" }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            "$preset", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            color = if (selected) pal.accent else pal.muted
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
                    "−5", color = pal.muted, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { contentDescription = "Decrease by 5 minutes" }
                        .clickable(role = Role.Button) { minutes = (minutes - 5).coerceAtLeast(5) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
                Text("$minutes min", color = pal.muted, fontSize = 14.sp)
                Text(
                    "+5", color = pal.muted, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { contentDescription = "Increase by 5 minutes" }
                        .clickable(role = Role.Button) { minutes = (minutes + 5).coerceAtMost(240) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        } else {
            Text(
                "No countdown. Just start, and stop when you're done.",
                color = pal.muted, fontSize = 14.sp
            )
            Spacer(Modifier.height(46.dp))
        }

        Spacer(Modifier.weight(1f))
        Button(
            onClick = { if (protectionArmed()) doStart() else showPermGate = true },
            modifier = Modifier.fillMaxWidth().height(62.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = pal.accent, contentColor = Color.White)
        ) { Text("Start focusing", fontSize = 19.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (blockedCount == 0) "No apps selected to block" else "$blockedCount apps blocked during focus",
                color = pal.muted, fontSize = 13.sp
            )
            Text(
                "  ·  Change", color = pal.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(role = Role.Button) { onOpenBlock() }.padding(vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Today $todayMin min" + if (streak > 0) "  ·  $streak-day streak" else "",
            color = pal.muted.copy(alpha = 0.75f), fontSize = 13.sp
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
        if (!Permissions.hasUsageAccess(context)) missing.add("Usage Access — notices which app is in front so it can be blocked")
        if (!Permissions.canOverlay(context)) missing.add("Display over other apps — shows the block screen")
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

/** Welcome guide: 3 quick cards shown on first launch (replayable from Setup). */
@Composable
fun DemoDialog(onDone: () -> Unit) {
    val pal = LocalPalette.current
    var step by remember { mutableIntStateOf(0) }
    val pages = listOf(
        Triple(Icons.Filled.Shield, "Welcome to Focus Time",
            "Pick a duration, tap Start focusing, and distracting apps get blocked until your session ends."),
        Triple(Icons.Filled.Block, "Apps get blocked for you",
            "Open a blocked app mid-session and this screen stops you within about a second. No willpower needed — the phone does it."),
        Triple(Icons.Filled.Whatshot, "Build your streak",
            "Every finished session counts toward your daily goal and streak. Deep work. No noise.")
    )
    val page = pages[step]
    Dialog(onDismissRequest = onDone) {
        Card(
            colors = CardDefaults.cardColors(containerColor = pal.bg),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(page.first, contentDescription = null, tint = pal.accent, modifier = Modifier.size(52.dp))
                Spacer(Modifier.height(16.dp))
                Text(page.second, color = pal.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(page.third, color = pal.muted, fontSize = 15.sp)
                if (step == 1) {
                    Spacer(Modifier.height(16.dp))
                    // Mini block-screen preview
                    Column(
                        Modifier.clip(RoundedCornerShape(16.dp)).background(pal.card)
                            .border(1.dp, pal.line, RoundedCornerShape(16.dp))
                            .padding(horizontal = 28.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Filled.Shield, contentDescription = null, tint = pal.accent, modifier = Modifier.size(28.dp))
                        Text("Instagram is blocked", color = pal.ink, fontWeight = FontWeight.Bold)
                        Text("24:59 left", color = pal.accent, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pages.indices.forEach { i ->
                        Box(
                            Modifier.size(if (i == step) 18.dp else 7.dp, 7.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (i == step) pal.accent else pal.line)
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = { if (step < pages.lastIndex) step++ else onDone() },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = pal.accent, contentColor = Color.White)
                ) {
                    Text(if (step < pages.lastIndex) "Next" else "Get started",
                        fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onDone) { Text("Skip guide", color = pal.muted) }
            }
        }
    }
}

@Composable
fun FocusRing(fraction: Float, description: String = "", center: @Composable () -> Unit) {
    val pal = LocalPalette.current
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(350), label = "ring"
    )
    Box(
        Modifier.size(292.dp).semantics {
            if (description.isNotBlank()) contentDescription = description
        },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 10.dp.toPx()
            val inset = stroke / 2 + 8.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = pal.line, startAngle = -90f, sweepAngle = 360f,
                useCenter = false, topLeft = topLeft, size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            if (animated > 0.001f) {
                drawArc(
                    color = pal.accent, startAngle = -90f, sweepAngle = 360f * animated,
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
    val pal = LocalPalette.current
    val context = LocalContext.current
    val session by SessionState.flow.collectAsState()
    val protectionArmed = ProtectionState.armed(context)
    val isStopwatch = session.mode == "Stopwatch"
    val fraction = when {
        isStopwatch -> (session.elapsedSeconds % 3600) / 3600f
        session.totalSeconds > 0 -> session.remainingSeconds.toFloat() / session.totalSeconds
        else -> 0f
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "F O C U S   T I M E", color = pal.accent, fontSize = 14.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 2.sp
        )
        Text(if (session.paused) "Paused" else "You're in focus time", color = pal.muted, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        FocusRing(
            fraction = fraction,
            description = if (isStopwatch)
                "Stopwatch, ${session.elapsedSeconds / 60} minutes elapsed"
            else "Timer, ${session.remainingSeconds / 60} minutes remaining"
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    FocusSessionService.format(
                        if (isStopwatch) session.elapsedSeconds else session.remainingSeconds
                    ),
                    color = pal.ink, fontSize = 62.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                Text(
                    if (isStopwatch) "elapsed" else "remaining",
                    color = pal.muted, fontSize = 14.sp
                )
            }
        }
        Spacer(Modifier.height(26.dp))
        if (session.blocked.isEmpty()) {
            Text("No apps selected to block", color = pal.muted, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onOpenBlock,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = pal.accent, contentColor = Color.White)
            ) { Text("Pick apps to block", fontWeight = FontWeight.Bold) }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${session.blocked.size} apps blocked", color = pal.muted, fontSize = 14.sp)
                Text(
                    "  ·  Change", color = pal.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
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
            TextButton(onClick = onOpenSetup) { Text("Fix in Setup", color = pal.accent, fontWeight = FontWeight.Bold) }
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
                    color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold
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
                color = pal.muted.copy(alpha = 0.75f), fontSize = 12.sp,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}

@Composable
fun StatsScreen() {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val records = remember { SessionStore.records().reversed() }
    val usage = remember { UsageStatsHelper.todayUsage(context) }
    LazyColumn(Modifier.fillMaxSize().padding(20.dp)) {
        item {
            Text("Stats", color = pal.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("This week: ${records.filter { it.date >= LocalDate.now().minusDays(6).toString() }.sumOf { it.minutes }} focus min", color = pal.accent, fontSize = 17.sp)
            Text("Streak: ${SessionStore.currentStreak()} days", color = pal.muted)
            Spacer(Modifier.height(18.dp))
            Text("Recent sessions", color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        if (records.isEmpty()) {
            item { Text("No sessions yet. Start your first focus session.", color = pal.muted) }
        }
        items(records.take(20)) { r ->
            Text("${r.date} · ${r.mode} · ${r.minutes} min", color = pal.ink, modifier = Modifier.padding(vertical = 4.dp))
        }
        item {
            Spacer(Modifier.height(18.dp))
            Text("Top apps today (screen time)", color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (usage.isEmpty()) Text("Grant Usage Access in Setup to see screen time.", color = pal.muted)
        }
        items(usage) { u ->
            Text("${appLabel(context, u.pkg)} · ${u.minutes} min", color = pal.muted, modifier = Modifier.padding(vertical = 3.dp))
        }
    }
}

@Composable
fun BlockListScreen() {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val apps = remember { installedLaunchableApps(context) }
    var blocked by remember { mutableStateOf(SessionStore.blockedPackages) }
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("Block list", color = pal.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("These apps are blocked during every focus session.", color = pal.muted, fontSize = 13.sp)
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
                        Text(app.label, color = pal.ink, fontSize = 16.sp)
                        Text(app.pkg, color = pal.muted, fontSize = 11.sp)
                    }
                    Switch(
                        modifier = Modifier.semantics {
                            contentDescription = "Block ${app.label} during focus sessions"
                        },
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
fun PermissionsScreen(night: Boolean, onToggleNight: (Boolean) -> Unit) {
    val pal = LocalPalette.current
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val unused = refresh
    var pendingAsk by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDemoReplay by remember { mutableStateOf(false) }
    val session by SessionState.flow.collectAsState()
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    LazyColumn(Modifier.fillMaxSize().padding(20.dp)) {
        item {
            Text("Setup & permissions", color = pal.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Blocking needs these. Each one is asked with a reason, and blocking data never leaves your device.", color = pal.muted, fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            PermissionRow("Usage Access", "Notice which app is in front so picked apps can be blocked + screen-time stats", Permissions.hasUsageAccess(context)) {
                pendingAsk = Triple("Allow Usage Access?", "Focus Time reads which app is currently in use from Android's usage stats, so it can block the apps you picked during a session and show your screen-time stats. It never reads screen content, messages, or what you type. This stays on your phone — never stored, never shared. Next, Android opens a settings page — switch Focus Time on there, then come back. Note: detection can take about a second, so a blocked app may flash briefly before the block screen appears.") {
                    try { context.startActivity(Permissions.usageAccessIntent()) } catch (e: Exception) { }
                }
            }
            if (!Permissions.hasUsageAccess(context)) {
                Text("If the Focus Time switch in Usage Access settings is greyed out or says 'Restricted setting' (Android does this for some apps installed outside the Play Store): 1) tap 'Open Focus Time app info' below, 2) tap the ⋮ menu at the top right, 3) tap 'Allow restricted settings' and confirm with your PIN, 4) come back and allow Usage Access.", color = pal.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                OutlinedButton(onClick = {
                    try { context.startActivity(Permissions.appDetailsIntent(context)) } catch (e: Exception) { }
                }) { Text("Open Focus Time app info", color = pal.ink) }
            }
            PermissionRow("Display over other apps", "Show the block screen + floating session button over other apps", Permissions.canOverlay(context)) {
                pendingAsk = Triple("Allow display over other apps?", "Focus Time draws the block screen and the small floating session button over distracting apps. Next, Android opens a page for Focus Time - turn the switch on, then come back.") {
                    try { context.startActivity(Permissions.overlayIntent(context)) } catch (e: Exception) { }
                }
            }
            PermissionRow("Notifications", "Session timer in your notification bar", Permissions.hasNotifications(context)) {
                pendingAsk = Triple("Allow notifications?", "Focus Time shows your running session timer in the notification bar and warns you if blocking protection is switched off mid-session. It never sends marketing notifications. Next, Android shows its own Allow / Don't allow popup.") {
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
            PermissionRow("Background running (battery)", "So Android does not kill your session timer mid-focus", Permissions.isIgnoringBattery(context)) {
                pendingAsk = Triple("Allow background running?", "Android will now ask with its own Allow / Deny popup. Allowing keeps your focus session alive while the screen is off.") {
                    try { context.startActivity(Permissions.batteryIntent(context)) } catch (e: Exception) { }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("Blocking method", color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Card(colors = CardDefaults.cardColors(containerColor = pal.card), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("Usage Access + overlay — no Accessibility", color = pal.ink, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Focus Time blocks apps with Usage Access and the overlay block screen. It does not use Android Accessibility, because some banking and payment apps treat Accessibility services as a security risk and may warn or block payments. Core blocking does not need Accessibility. Advanced in-app blocking (for example Reels or Shorts inside another app) is not part of this build; if it is added later, it will be optional, off by default, and explained with a clear warning before you turn it on.",
                        color = pal.muted, fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("Appearance", color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !night,
                    onClick = { onToggleNight(false) },
                    label = { Text("Day") }
                )
                FilterChip(
                    selected = night,
                    onClick = { onToggleNight(true) },
                    label = { Text("Night") }
                )
            }
            Spacer(Modifier.height(16.dp))
            Text("Daily goal", color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
            Text("Tip: after changing a permission, come back here — the ticks update when you revisit this tab.", color = pal.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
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
            Spacer(Modifier.height(18.dp))
            Text("Privacy & your data", color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Your block list and session history are encrypted on this phone and never backed up or shared.", color = pal.muted, fontSize = 12.sp)
            OutlinedButton(onClick = {
                openExternal(context, "https://manojstars.github.io/FocusGuard/privacy.html")
            }, modifier = Modifier.fillMaxWidth()) { Text("Privacy policy", color = pal.ink) }
            OutlinedButton(onClick = {
                openExternal(context, "https://manojstars.github.io/FocusGuard/terms.html")
            }, modifier = Modifier.fillMaxWidth()) { Text("Terms of service", color = pal.ink) }
            OutlinedButton(onClick = {
                openExternal(context, "https://manojstars.github.io/FocusGuard/support.html")
            }, modifier = Modifier.fillMaxWidth()) { Text("Support & help", color = pal.ink) }
            OutlinedButton(onClick = {
                openExternal(context, "mailto:krishnaformanu@gmail.com?subject=Focus%20Time%20support")
            }, modifier = Modifier.fillMaxWidth()) { Text("Contact support", color = pal.ink) }
            if (BuildConfig.ACCOUNTS_ENABLED) {
                OutlinedButton(onClick = {
                    openExternal(context, "https://manojstars.github.io/FocusGuard/delete-account.html")
                }, modifier = Modifier.fillMaxWidth()) { Text("Delete account (web)", color = pal.ink) }
            }
            Text("Focus Time " + BuildConfig.VERSION_NAME + " · Free core: timer, stopwatch and app blocking work fully offline, with no account and no ads.", color = pal.muted, fontSize = 12.sp)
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
                            AuthStore.clearSession()
                            showDeleteConfirm = false
                            refresh++
                        }) { Text("Delete") }
                    },
                    dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
                )
            }
            Spacer(Modifier.height(18.dp))
            Text("Guide & controls", color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { showDemoReplay = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Replay welcome guide", color = pal.ink)
            }
            if (showDemoReplay) DemoDialog(onDone = { showDemoReplay = false })
            Text("Session controls live in one place: the green shield button that floats during a session (time left, Pause, Resume, End).", color = pal.muted, fontSize = 12.sp)
            if (BuildConfig.DEBUG) {
            Spacer(Modifier.height(18.dp))
            Text("Diagnostics (debug only)", color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            var diag by remember { mutableStateOf("") }
            Button(onClick = {
                val s = SessionState.flow.value
                val lastPkg = ProtectionState.lastDetectedPackage.value
                    ?: UsageStatsHelper.lastForegroundPackage(context)
                diag = "Usage Access (detection): " + (if (Permissions.hasUsageAccess(context)) "GRANTED" else "NOT granted") +
                    "\nDetection: Usage Access events, polled every 500ms in-session (can lag ~1s)" +
                    "\nOverlay (display over apps): " + (if (Permissions.canOverlay(context)) "GRANTED" else "NOT granted") +
                    "\nProtection armed: " + (if (ProtectionState.armed(context)) "YES" else "NO") +
                    "\nSession running: " + (if (s.active) "YES (" + s.mode + ")" else "NO") +
                    "\nApps in block list: " + SessionStore.blockedPackages.size +
                    "\nLast app detected in front: " + (lastPkg ?: "none detected") +
                    (if (lastPkg != null) " (" + (if (SessionStore.blockedPackages.contains(lastPkg)) "blocked" else "not blocked") + ")" else "")
            }, modifier = Modifier.fillMaxWidth()) { Text("Run diagnostics") }
            if (diag.isNotEmpty()) Text(diag, color = pal.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            OutlinedButton(onClick = {
                val appCtx = context.applicationContext
                OverlayBlocker.show(appCtx, "com.instagram.android")
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ OverlayBlocker.hide(appCtx) }, 5000)
            }, modifier = Modifier.fillMaxWidth()) { Text("Test block screen (5 seconds)", color = pal.ink) }
            Text("Test: tapping this should cover the screen with the block screen for 5 seconds. If nothing appears, the overlay permission is not active.", color = pal.muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun PermissionRow(title: String, desc: String, granted: Boolean, onOpen: () -> Unit) {
    val pal = LocalPalette.current
    Card(colors = CardDefaults.cardColors(containerColor = pal.card), modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = pal.ink, fontWeight = FontWeight.Bold)
                Text(desc, color = pal.muted, fontSize = 12.sp)
            }
            if (granted) Text("✓ On", color = pal.accent, fontWeight = FontWeight.Bold)
            else Button(onClick = onOpen) { Text("Allow") }
        }
    }
}


private fun openExternal(context: android.content.Context, url: String) {
    try {
        context.startActivity(
            android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(url)
            )
        )
    } catch (e: Exception) { }
}
