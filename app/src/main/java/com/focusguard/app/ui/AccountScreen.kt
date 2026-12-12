package com.focusguard.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.focusguard.app.LocalPalette
import com.focusguard.app.R
import com.focusguard.app.SessionStore
import com.focusguard.app.core.AuthApi
import com.focusguard.app.core.AuthStore
import com.focusguard.app.core.Entitlement
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Account tab: optional login (email/password, Google, OTP, 2FA) and the
 * Premium subscription flow. The free focus core never depends on this tab.
 * Every network state is shown honestly — loading, inline errors mapped
 * from server codes, and a clear "server not connected yet" state until a
 * server URL is set (Account → Server).
 */
@Composable
fun AccountScreen() {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authState by AuthStore.state.collectAsState()

    var configured by remember { mutableStateOf(AuthApi.isConfigured()) }
    var view by remember { mutableStateOf("login") } // login|register|verify|mfa|forgot|reset|totp
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var mfaToken by remember { mutableStateOf("") }
    var mfaMethod by remember { mutableStateOf("email") }
    var totpSecret by remember { mutableStateOf("") }
    var totpUrl by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var pendingCheckout by remember { mutableStateOf(false) }

    fun fail(result: AuthApi.ApiResult<*>) {
        error = AuthApi.friendlyError(result)
    }

    suspend fun afterTokens(pair: AuthApi.TokenPair, knownEmail: String?) {
        AuthStore.saveTokens(pair.accessToken, pair.refreshToken)
        when (val me = AuthApi.me()) {
            is AuthApi.ApiResult.Success -> {
                AuthStore.saveProfile(me.data)
                Entitlement.refreshEntitlement()
                error = ""; notice = ""
                view = "login"
            }
            else -> {
                if (knownEmail != null) {
                    AuthStore.saveProfile(
                        AuthApi.Profile(knownEmail, true, true, false, false)
                    )
                    notice = "Signed in. Account details will load when the server responds."
                    error = ""
                } else {
                    AuthStore.clearSession()
                    fail(me)
                }
            }
        }
    }

    suspend fun handleLoginOutcome(outcome: AuthApi.LoginOutcome, knownEmail: String?) {
        when (outcome) {
            is AuthApi.LoginOutcome.Tokens -> afterTokens(outcome.pair, knownEmail)
            is AuthApi.LoginOutcome.MfaRequired -> {
                mfaToken = outcome.mfaToken
                mfaMethod = outcome.method
                code = ""; error = ""
                view = "mfa"
            }
        }
    }

    suspend fun refreshAccount(showErrors: Boolean) {
        when (val me = AuthApi.me()) {
            is AuthApi.ApiResult.Success -> AuthStore.saveProfile(me.data)
            else -> if (showErrors) fail(me)
        }
        when (val ent = Entitlement.refreshEntitlement()) {
            is AuthApi.ApiResult.Success -> { /* state flow updates UI */ }
            else -> if (showErrors) fail(ent)
        }
    }

    // Refresh account details whenever the signed-in view appears.
    LaunchedEffect(authState is AuthStore.AuthState.SignedIn) {
        if (authState is AuthStore.AuthState.SignedIn && configured) refreshAccount(showErrors = false)
    }

    // Returning from the Stripe checkout tab: re-check entitlement for real.
    DisposableEffect(Unit) {
        val activity = context as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingCheckout) {
                pendingCheckout = false
                scope.launch {
                    busy = true
                    when (val r = Entitlement.refreshEntitlement()) {
                        is AuthApi.ApiResult.Success -> {
                            notice = if (r.data == Entitlement.Tier.PREMIUM)
                                "Premium is active. Thank you!"
                            else
                                "Payment not completed yet. If you just paid, tap Refresh status."
                            error = ""
                        }
                        else -> fail(r)
                    }
                    busy = false
                }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
        Text("Account", color = pal.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Optional. An account carries Premium across devices and manages your subscription. Focus works fully without one.",
            color = pal.muted, fontSize = 14.sp
        )
        Spacer(Modifier.height(18.dp))

        if (!configured) {
            Card(
                colors = CardDefaults.cardColors(containerColor = pal.card),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Server not connected yet", color = pal.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Login activates when our server goes public. For testing, set the server address below.",
                        color = pal.muted, fontSize = 14.sp
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        if (error.isNotBlank()) {
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
        }
        if (notice.isNotBlank()) {
            Text(notice, color = pal.accent, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
        }

        val signedIn = authState as? AuthStore.AuthState.SignedIn
        if (signedIn != null && view != "totp") {
            SignedInContent(
                state = signedIn,
                busy = busy,
                onBusy = { busy = it },
                onError = { error = it },
                onNotice = { notice = it },
                onRefresh = { scope.launch { busy = true; refreshAccount(true); busy = false } },
                onStartTotp = {
                    scope.launch {
                        busy = true; error = ""
                        when (val r = AuthApi.totpSetup()) {
                            is AuthApi.ApiResult.Success -> {
                                totpSecret = r.data.secret; totpUrl = r.data.otpauthUrl
                                code = ""; view = "totp"
                            }
                            else -> fail(r)
                        }
                        busy = false
                    }
                },
                onCheckoutLaunched = { pendingCheckout = true }
            )
        } else if (configured) {
            when (view) {
                "totp" -> TotpSetupContent(
                    secret = totpSecret, otpauthUrl = totpUrl, code = code,
                    onCode = { code = it }, busy = busy,
                    onConfirm = {
                        scope.launch {
                            busy = true; error = ""
                            when (val r = AuthApi.totpConfirm(code.trim())) {
                                is AuthApi.ApiResult.Success -> {
                                    AuthStore.saveProfile(r.data)
                                    notice = "Authenticator is on."
                                    view = "login"
                                }
                                else -> fail(r)
                            }
                            busy = false
                        }
                    },
                    onCancel = { view = "login"; error = "" }
                )
                "register" -> AuthForm(
                    title = "Create account", primary = "Create account",
                    email = email, onEmail = { email = it },
                    password = password, onPassword = { password = it },
                    busy = busy,
                    passwordHint = "At least 8 characters. We'll email you a code.",
                    onPrimary = {
                        scope.launch {
                            busy = true; error = ""; notice = ""
                            when (val r = AuthApi.register(email.trim(), password)) {
                                is AuthApi.ApiResult.Success -> {
                                    notice = "Code sent. Check your email."
                                    code = ""; view = "verify"
                                }
                                else -> fail(r)
                            }
                            busy = false
                        }
                    },
                    footerText = "Already have an account?", footerAction = "Sign in",
                    onFooter = { view = "login"; error = "" }
                )
                "verify" -> CodeForm(
                    title = "Verify your email",
                    subtitle = "Enter the 6-digit code we emailed to ${email.trim()}.",
                    code = code, onCode = { code = it }, busy = busy, primary = "Verify",
                    onPrimary = {
                        scope.launch {
                            busy = true; error = ""
                            when (val r = AuthApi.verifyEmail(email.trim(), code.trim())) {
                                is AuthApi.ApiResult.Success -> afterTokens(r.data, email.trim())
                                else -> fail(r)
                            }
                            busy = false
                        }
                    },
                    onResend = {
                        scope.launch {
                            busy = true; error = ""
                            when (val r = AuthApi.resendOtp(email.trim(), "verify_email")) {
                                is AuthApi.ApiResult.Success -> notice = "New code sent."
                                else -> fail(r)
                            }
                            busy = false
                        }
                    },
                    onBack = { view = "login"; error = "" }
                )
                "mfa" -> CodeForm(
                    title = "Two-factor check",
                    subtitle = if (mfaMethod == "totp")
                        "Enter the 6-digit code from your authenticator app."
                    else
                        "Enter the 6-digit code we emailed you.",
                    code = code, onCode = { code = it }, busy = busy, primary = "Continue",
                    onPrimary = {
                        scope.launch {
                            busy = true; error = ""
                            when (val r = AuthApi.loginMfa(mfaToken, code.trim())) {
                                is AuthApi.ApiResult.Success -> afterTokens(r.data, email.trim().ifBlank { null })
                                is AuthApi.ApiResult.HttpError -> {
                                    fail(r)
                                    if (r.code == "invalid_mfa_token") view = "login"
                                }
                                else -> fail(r)
                            }
                            busy = false
                        }
                    },
                    onResend = null,
                    onBack = { view = "login"; error = "" }
                )
                "forgot" -> Column {
                    Text("Reset password", color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Field("Email", email, { email = it }, KeyboardType.Email)
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Email me a code", busy, email.contains("@")) {
                        scope.launch {
                            busy = true; error = ""
                            when (val r = AuthApi.forgotPassword(email.trim())) {
                                is AuthApi.ApiResult.Success -> {
                                    notice = "If that email has an account, a code is on its way."
                                    code = ""; newPassword = ""; view = "reset"
                                }
                                else -> fail(r)
                            }
                            busy = false
                        }
                    }
                    BackButton { view = "login"; error = "" }
                }
                "reset" -> Column {
                    Text("Set a new password", color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("Enter the code we emailed to ${email.trim()} and your new password.", color = pal.muted, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Field("6-digit code", code, { code = it.filter { c -> c.isDigit() }.take(6) }, KeyboardType.Number)
                    Spacer(Modifier.height(10.dp))
                    Field("New password", newPassword, { newPassword = it }, KeyboardType.Password, isPassword = true)
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Set new password", busy, code.length == 6 && newPassword.length >= 8) {
                        scope.launch {
                            busy = true; error = ""
                            when (val r = AuthApi.resetPassword(email.trim(), code.trim(), newPassword)) {
                                is AuthApi.ApiResult.Success -> {
                                    notice = "Password updated. Sign in again."
                                    password = ""; view = "login"
                                }
                                else -> fail(r)
                            }
                            busy = false
                        }
                    }
                    BackButton { view = "login"; error = "" }
                }
                else -> {
                    // Login (default)
                    GoogleButton(
                        busy = busy,
                        onToken = { idToken ->
                            scope.launch {
                                busy = true; error = ""
                                when (val r = AuthApi.google(idToken)) {
                                    is AuthApi.ApiResult.Success -> handleLoginOutcome(r.data, null)
                                    else -> fail(r)
                                }
                                busy = false
                            }
                        },
                        onError = { error = it }
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HorizontalDivider(Modifier.weight(1f), color = pal.line)
                        Text("  or  ", color = pal.muted, fontSize = 13.sp)
                        HorizontalDivider(Modifier.weight(1f), color = pal.line)
                    }
                    Spacer(Modifier.height(14.dp))
                    AuthForm(
                        title = "Sign in", primary = "Sign in",
                        email = email, onEmail = { email = it },
                        password = password, onPassword = { password = it },
                        busy = busy, passwordHint = null,
                        onPrimary = {
                            scope.launch {
                                busy = true; error = ""; notice = ""
                                when (val r = AuthApi.login(email.trim(), password)) {
                                    is AuthApi.ApiResult.Success -> handleLoginOutcome(r.data, email.trim())
                                    is AuthApi.ApiResult.HttpError -> {
                                        if (r.code == "email_unverified") {
                                            notice = "Verify your email first — we sent you a code."
                                            code = ""; view = "verify"
                                        } else fail(r)
                                    }
                                    else -> fail(r)
                                }
                                busy = false
                            }
                        },
                        footerText = "New here?", footerAction = "Create account",
                        onFooter = { view = "register"; error = "" }
                    )
                    TextButton(onClick = { view = "forgot"; error = "" }) {
                        Text("Forgot password?", color = pal.accent)
                    }
                }
            }
        }

        Spacer(Modifier.height(26.dp))
        ServerSettings(onSaved = { configured = AuthApi.isConfigured(); error = "" })
        Spacer(Modifier.height(30.dp))
    }
}

// ---------------- signed-in ----------------

@Composable
private fun SignedInContent(
    state: AuthStore.AuthState.SignedIn,
    busy: Boolean,
    onBusy: (Boolean) -> Unit,
    onError: (String) -> Unit,
    onNotice: (String) -> Unit,
    onRefresh: () -> Unit,
    onStartTotp: () -> Unit,
    onCheckoutLaunched: () -> Unit
) {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf("yearly") }
    var showDisable2fa by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    val premium = state.tier == Entitlement.Tier.PREMIUM

    SectionCard {
        Text(state.email, color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (premium) pal.accent else pal.line)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    if (premium) "Premium" else "Free",
                    color = if (premium) Color.White else pal.muted,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(10.dp))
            if (premium && state.expiresAt != null) {
                Text("Active until ${prettyDate(state.expiresAt)}", color = pal.muted, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onRefresh, enabled = !busy) {
            Text("Refresh status", color = pal.accent)
        }
    }
    Spacer(Modifier.height(14.dp))

    if (premium) {
        SectionCard {
            Text("Subscription", color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Change plan, update payment, or cancel in the billing portal.", color = pal.muted, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Manage subscription", busy, true) {
                scope.launch {
                    onBusy(true); onError("")
                    when (val r = AuthApi.portalSession()) {
                        is AuthApi.ApiResult.Success -> openUrl(context, r.data)
                        else -> onError(AuthApi.friendlyError(r))
                    }
                    onBusy(false)
                }
            }
        }
    } else {
        SectionCard {
            Text("Focus Time Premium", color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Strict Mode, deeper blocking, and everything we ship next.", color = pal.muted, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            PlanRow("Monthly", "₹1,000 / month", plan == "monthly") { plan = "monthly" }
            Spacer(Modifier.height(8.dp))
            PlanRow("Yearly", "₹9,999 / year", plan == "yearly", badge = "Best value") { plan = "yearly" }
            Spacer(Modifier.height(8.dp))
            Text("Cancel anytime. One device at a time — signing in on another device signs out this one.", color = pal.muted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Subscribe", busy, true) {
                scope.launch {
                    onBusy(true); onError("")
                    when (val r = AuthApi.checkoutSession(plan)) {
                        is AuthApi.ApiResult.Success -> {
                            onCheckoutLaunched()
                            openUrl(context, r.data)
                        }
                        else -> onError(AuthApi.friendlyError(r))
                    }
                    onBusy(false)
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))

    SectionCard {
        Text("Security", color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Email codes", color = pal.ink, fontSize = 15.sp)
                Text("A 6-digit code by email at sign-in.", color = pal.muted, fontSize = 13.sp)
            }
            Switch(
                checked = state.email2fa, enabled = !busy,
                onCheckedChange = { on ->
                    scope.launch {
                        onBusy(true); onError("")
                        when (val r = AuthApi.setEmail2fa(on)) {
                            is AuthApi.ApiResult.Success -> {
                                AuthStore.saveProfile(r.data)
                                onNotice(if (on) "Email codes are on." else "Email codes are off.")
                            }
                            else -> onError(AuthApi.friendlyError(r))
                        }
                        onBusy(false)
                    }
                },
                colors = SwitchDefaults.colors(checkedTrackColor = pal.accent)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Authenticator app", color = pal.ink, fontSize = 15.sp)
                Text(
                    if (state.totp2fa) "On. Codes from your authenticator app."
                    else "Stronger than email. Works offline.",
                    color = pal.muted, fontSize = 13.sp
                )
            }
            if (!state.totp2fa) {
                TextButton(onClick = onStartTotp, enabled = !busy) {
                    Text("Set up", color = pal.accent)
                }
            }
        }
        if (state.email2fa || state.totp2fa) {
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { showDisable2fa = true }, enabled = !busy) {
                Text("Turn off two-factor", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    Spacer(Modifier.height(14.dp))

    SectionCard {
        TextButton(
            onClick = {
                scope.launch {
                    onBusy(true)
                    AuthStore.refreshToken()?.let { AuthApi.logout(it) }
                    AuthStore.clearSession()
                    onNotice("Signed out.")
                    onBusy(false)
                }
            },
            enabled = !busy
        ) { Text("Sign out", color = pal.ink) }
        TextButton(onClick = { showDelete = true }, enabled = !busy) {
            Text("Delete account", color = MaterialTheme.colorScheme.error)
        }
    }

    if (showDisable2fa) {
        ProofDialog(
            title = "Turn off two-factor?",
            body = "This turns off email codes and the authenticator. Confirm with your password or a valid 6-digit code.",
            confirmText = "Turn off",
            busy = busy,
            onDismiss = { showDisable2fa = false },
            onConfirm = { pw, cd ->
                scope.launch {
                    onBusy(true); onError("")
                    when (val r = AuthApi.disable2fa(pw, cd)) {
                        is AuthApi.ApiResult.Success -> {
                            AuthStore.saveProfile(r.data)
                            onNotice("Two-factor is off.")
                            showDisable2fa = false
                        }
                        else -> onError(AuthApi.friendlyError(r))
                    }
                    onBusy(false)
                }
            }
        )
    }
    if (showDelete) {
        ProofDialog(
            title = "Delete your account?",
            body = "Your account, subscription record, and sign-in data are deleted from our server. Focus data on this phone stays until you delete it in Setup. Confirm with your password, or email yourself a code.",
            confirmText = "Delete my account",
            busy = busy,
            destructive = true,
            emailForCode = state.email,
            onDismiss = { showDelete = false },
            onConfirm = { pw, cd ->
                scope.launch {
                    onBusy(true); onError("")
                    when (val r = AuthApi.deleteAccount(pw, cd)) {
                        is AuthApi.ApiResult.Success -> {
                            AuthStore.clearSession()
                            onNotice("Account deleted.")
                            showDelete = false
                        }
                        else -> onError(AuthApi.friendlyError(r))
                    }
                    onBusy(false)
                }
            }
        )
    }
}

@Composable
private fun TotpSetupContent(
    secret: String, otpauthUrl: String, code: String, onCode: (String) -> Unit,
    busy: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit
) {
    val pal = LocalPalette.current
    Text("Set up authenticator", color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text(
        "Add this key in your authenticator app (Google Authenticator, Authy, or similar), then enter the 6-digit code it shows.",
        color = pal.muted, fontSize = 14.sp
    )
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Text("Setup key", color = pal.muted, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        SelectionContainer {
            Text(secret, color = pal.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        if (otpauthUrl.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("Or open this link on the phone with your authenticator:", color = pal.muted, fontSize = 12.sp)
            SelectionContainer {
                Text(otpauthUrl, color = pal.muted, fontSize = 11.sp)
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Field("6-digit code", code, { onCode(it.filter { c -> c.isDigit() }.take(6)) }, KeyboardType.Number)
    Spacer(Modifier.height(14.dp))
    PrimaryButton("Turn on authenticator", busy, code.length == 6) { onConfirm() }
    BackButton(onCancel)
}

// ---------------- shared pieces ----------------

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    val pal = LocalPalette.current
    Card(
        colors = CardDefaults.cardColors(containerColor = pal.card),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun PlanRow(name: String, price: String, selected: Boolean, badge: String? = null, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) pal.accent.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (selected) pal.accent else pal.line, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = pal.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(price, color = pal.muted, fontSize = 14.sp)
        }
        if (badge != null) {
            Text(badge, color = pal.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PrimaryButton(text: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Button(
        onClick = onClick, enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = pal.accent, contentColor = Color.White)
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BackButton(onClick: () -> Unit) {
    val pal = LocalPalette.current
    TextButton(onClick = onClick) { Text("Back", color = pal.muted) }
}

@Composable
private fun Field(
    label: String, value: String, onValue: (String) -> Unit,
    keyboardType: KeyboardType, isPassword: Boolean = false
) {
    val pal = LocalPalette.current
    OutlinedTextField(
        value = value, onValueChange = onValue,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = pal.accent, unfocusedBorderColor = pal.line,
            focusedTextColor = pal.ink, unfocusedTextColor = pal.ink,
            cursorColor = pal.accent,
            focusedLabelColor = pal.accent, unfocusedLabelColor = pal.muted
        )
    )
}

@Composable
private fun AuthForm(
    title: String, primary: String,
    email: String, onEmail: (String) -> Unit,
    password: String, onPassword: (String) -> Unit,
    busy: Boolean, passwordHint: String?,
    onPrimary: () -> Unit,
    footerText: String, footerAction: String, onFooter: () -> Unit
) {
    val pal = LocalPalette.current
    Text(title, color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Field("Email", email, onEmail, KeyboardType.Email)
    Spacer(Modifier.height(10.dp))
    Field("Password", password, onPassword, KeyboardType.Password, isPassword = true)
    if (passwordHint != null) {
        Spacer(Modifier.height(6.dp))
        Text(passwordHint, color = pal.muted, fontSize = 13.sp)
    }
    Spacer(Modifier.height(14.dp))
    PrimaryButton(primary, busy, email.contains("@") && password.length >= 8) { onPrimary() }
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(footerText, color = pal.muted, fontSize = 14.sp)
        TextButton(onClick = onFooter) { Text(footerAction, color = pal.accent) }
    }
}

@Composable
private fun CodeForm(
    title: String, subtitle: String,
    code: String, onCode: (String) -> Unit,
    busy: Boolean, primary: String,
    onPrimary: () -> Unit, onResend: (() -> Unit)?, onBack: () -> Unit
) {
    val pal = LocalPalette.current
    Text(title, color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    Text(subtitle, color = pal.muted, fontSize = 14.sp)
    Spacer(Modifier.height(12.dp))
    Field("6-digit code", code, { onCode(it.filter { c -> c.isDigit() }.take(6)) }, KeyboardType.Number)
    Spacer(Modifier.height(14.dp))
    PrimaryButton(primary, busy, code.length == 6) { onPrimary() }
    if (onResend != null) {
        TextButton(onClick = onResend, enabled = !busy) {
            Text("Resend code", color = pal.accent)
        }
    }
    BackButton(onBack)
}

@Composable
private fun ProofDialog(
    title: String, body: String, confirmText: String, busy: Boolean,
    destructive: Boolean = false, emailForCode: String? = null,
    onDismiss: () -> Unit, onConfirm: (password: String?, code: String?) -> Unit
) {
    val pal = LocalPalette.current
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var cd by remember { mutableStateOf("") }
    var dialogError by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = pal.card,
        title = { Text(title, color = pal.ink) },
        text = {
            Column {
                Text(body, color = pal.muted, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Field("Password", pw, { pw = it }, KeyboardType.Password, isPassword = true)
                Spacer(Modifier.height(10.dp))
                Field("Or 6-digit code", cd, { cd = it.filter { c -> c.isDigit() }.take(6) }, KeyboardType.Number)
                if (emailForCode != null) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                when (val r = AuthApi.resendOtp(emailForCode, "delete_account")) {
                                    is AuthApi.ApiResult.Success -> dialogError = "Code sent to $emailForCode."
                                    else -> dialogError = AuthApi.friendlyError(r)
                                }
                            }
                        },
                        enabled = !busy
                    ) { Text("Email me a code", color = pal.accent) }
                }
                if (dialogError.isNotBlank()) {
                    Text(dialogError, color = pal.muted, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(pw.ifBlank { null }, cd.ifBlank { null }) },
                enabled = !busy && (pw.isNotBlank() || cd.length == 6)
            ) {
                Text(
                    confirmText,
                    color = if (destructive) MaterialTheme.colorScheme.error else pal.accent,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = pal.muted) }
        }
    )
}

@Composable
private fun GoogleButton(busy: Boolean, onToken: (String) -> Unit, onError: (String) -> Unit) {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val webClientId = stringResource(R.string.google_web_client_id)
    val enabled = webClientId.isNotBlank() && !busy
    OutlinedButton(
        onClick = {
            scope.launch {
                when (val r = googleIdToken(context, webClientId)) {
                    is GoogleResult.Token -> onToken(r.idToken)
                    is GoogleResult.Failed -> onError(r.message)
                    GoogleResult.Cancelled -> { /* user backed out: stay silent */ }
                }
            }
        },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = pal.ink)
    ) {
        Text("Continue with Google", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
    if (webClientId.isBlank()) {
        Spacer(Modifier.height(6.dp))
        Text("Google sign-in activates after setup.", color = pal.muted, fontSize = 13.sp)
    }
}

private sealed interface GoogleResult {
    data class Token(val idToken: String) : GoogleResult
    data class Failed(val message: String) : GoogleResult
    data object Cancelled : GoogleResult
}

private suspend fun googleIdToken(context: Context, webClientId: String): GoogleResult {
    val option = GetGoogleIdOption.Builder()
        .setServerClientId(webClientId)
        .setFilterByAuthorizedAccounts(false)
        .build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    return try {
        val result = CredentialManager.create(context).getCredential(context, request)
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            GoogleResult.Token(GoogleIdTokenCredential.createFrom(credential.data).idToken)
        } else {
            GoogleResult.Failed("Google sign-in failed. Try email instead.")
        }
    } catch (e: GetCredentialCancellationException) {
        GoogleResult.Cancelled
    } catch (e: GetCredentialException) {
        GoogleResult.Failed("Google sign-in failed. Try email instead.")
    } catch (e: Exception) {
        GoogleResult.Failed("Google sign-in failed. Try email instead.")
    }
}

@Composable
private fun ServerSettings(onSaved: () -> Unit) {
    val pal = LocalPalette.current
    var url by remember { mutableStateOf(SessionStore.serverBaseUrl) }
    var localError by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    Text("Server", color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    Text(
        "Advanced. The Focus Time account server address. Leave empty until the public server is live.",
        color = pal.muted, fontSize = 13.sp
    )
    Spacer(Modifier.height(10.dp))
    Field("Server address (https://…)", url, { url = it; saved = false }, KeyboardType.Uri)
    if (url.startsWith("http://")) {
        Spacer(Modifier.height(6.dp))
        Text("Plain http is only for private testing. Public servers must use https.", color = pal.muted, fontSize = 12.sp)
    }
    if (localError.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(localError, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
    }
    if (saved) {
        Spacer(Modifier.height(6.dp))
        Text("Saved.", color = pal.accent, fontSize = 13.sp)
    }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(
        onClick = {
            val v = url.trim()
            if (v.isNotEmpty() && !v.startsWith("https://") && !v.startsWith("http://")) {
                localError = "Address must start with https://"
            } else {
                localError = ""
                SessionStore.serverBaseUrl = v
                saved = true
                onSaved()
            }
        },
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = pal.ink)
    ) { Text("Save server address") }
}

private fun openUrl(context: Context, url: String) {
    try {
        CustomTabsIntent.Builder().setShowTitle(true).build()
            .launchUrl(context, Uri.parse(url))
    } catch (e: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e2: ActivityNotFoundException) {
            // No browser available; the refresh path will report honestly.
        }
    }
}

private fun prettyDate(iso: String): String = try {
    LocalDate.parse(iso.substring(0, 10))
        .format(DateTimeFormatter.ofPattern("d MMM yyyy"))
} catch (e: Exception) {
    iso.substringBefore('T')
}
