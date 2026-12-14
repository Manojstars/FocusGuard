package com.focusguard.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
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
import androidx.credentials.exceptions.NoCredentialException
import com.focusguard.app.LocalPalette
import com.focusguard.app.R
import com.focusguard.app.SessionStore
import com.focusguard.app.core.AuthApi
import com.focusguard.app.core.AuthStore
import com.focusguard.app.core.Entitlement
import com.focusguard.app.core.PlayBillingManager
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Account tab (accounts-enabled builds only; hidden in Route-A release
 * builds by BuildConfig.ACCOUNTS_ENABLED). Optional login
 * (email/password, Google, OTP, 2FA), factual entitlement status,
 * data export and account deletion. Premium subscriptions are sold
 * through Google Play Billing (Route B, core/PlayBilling.kt), never
 * web checkout; Premium is granted only by the server's signed
 * entitlement token after Play verification. The API base URL is
 * hardcoded at build time (HTTPS only).
 * Accounts require age 18+ (DPDP): registration collects date of
 * birth and the server enforces the gate.
 */
@Composable
fun AccountScreen() {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authState by AuthStore.state.collectAsState()

    val configured = AuthApi.isConfigured()
    var dob by remember { mutableStateOf("") } // yyyy-MM-dd, 18+ gate
    var googleNeedsDob by remember { mutableStateOf(false) }
    var pendingGoogleToken by remember { mutableStateOf("") }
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
                        AuthApi.Profile(email = knownEmail, emailVerified = true, hasPassword = true, email2fa = false, totp2fa = false)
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

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp)
    ) {
        Text("Account", color = pal.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Optional. An account keeps your subscription status on this device and lets you export or delete your account data. Focus works fully without one. Accounts are for ages 18 and over.",
            color = pal.muted, fontSize = 14.sp
        )
        Spacer(Modifier.height(18.dp))

        if (!configured) {
            // Unreachable in shipped builds (the tab is hidden unless
            // accounts are enabled); kept as an honest guard.
            Text("Accounts are not available in this build.", color = pal.muted, fontSize = 14.sp)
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
                }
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
                "register" -> RegisterForm(
                    email = email, onEmail = { email = it },
                    password = password, onPassword = { password = it },
                    dob = dob, onDob = { dob = it },
                    busy = busy,
                    onPrimary = {
                        scope.launch {
                            busy = true; error = ""; notice = ""
                            when (val r = AuthApi.register(email.trim(), password, dob.trim())) {
                                is AuthApi.ApiResult.Success -> {
                                    notice = "Code sent. Check your email."
                                    code = ""; view = "verify"
                                }
                                else -> fail(r)
                            }
                            busy = false
                        }
                    },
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
                    if (googleNeedsDob) {
                        DobGate(
                            dob = dob, onDob = { dob = it }, busy = busy,
                            onConfirm = {
                                scope.launch {
                                    busy = true; error = ""
                                    when (val r = AuthApi.google(pendingGoogleToken, dob.trim())) {
                                        is AuthApi.ApiResult.Success -> {
                                            googleNeedsDob = false
                                            handleLoginOutcome(r.data, null)
                                        }
                                        else -> fail(r)
                                    }
                                    busy = false
                                }
                            },
                            onCancel = { googleNeedsDob = false; error = "" }
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    GoogleButton(
                        busy = busy,
                        onToken = { idToken ->
                            scope.launch {
                                busy = true; error = ""
                                when (val r = AuthApi.google(idToken)) {
                                    is AuthApi.ApiResult.Success -> handleLoginOutcome(r.data, null)
                                    is AuthApi.ApiResult.HttpError -> {
                                        if (r.code == "age_gate_required") {
                                            pendingGoogleToken = idToken
                                            googleNeedsDob = true
                                        } else fail(r)
                                    }
                                    else -> fail(r)
                                }
                                busy = false
                            }
                        },
                        onError = { error = it }
                    )
                    if (stringResource(R.string.google_web_client_id).isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            HorizontalDivider(Modifier.weight(1f), color = pal.line)
                            Text("  or  ", color = pal.muted, fontSize = 13.sp)
                            HorizontalDivider(Modifier.weight(1f), color = pal.line)
                        }
                        Spacer(Modifier.height(14.dp))
                    }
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
    onStartTotp: () -> Unit
) {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
        // Factual status only. Subscriptions (Route B) are bought and
        // managed in Google Play; this app never steers to web checkout.
        Text(
            if (premium)
                "Manage or cancel your subscription in Google Play → Subscriptions."
            else
                "You are on the free plan. The full focus core — timer, stopwatch and app blocking — is included.",
            color = pal.muted, fontSize = 13.sp
        )
        TextButton(onClick = onRefresh, enabled = !busy) {
            Text("Refresh status", color = pal.accent)
        }
        TextButton(
            onClick = {
                scope.launch {
                    onBusy(true); onError("")
                    when (val r = AuthApi.exportData()) {
                        is AuthApi.ApiResult.Success -> {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_SUBJECT, "Focus Time account data export")
                                putExtra(Intent.EXTRA_TEXT, r.data)
                            }
                            try {
                                context.startActivity(Intent.createChooser(send, "Export my data"))
                            } catch (e: Exception) {
                                onError("No app available to receive the export.")
                            }
                        }
                        else -> onError(AuthApi.friendlyError(r))
                    }
                    onBusy(false)
                }
            },
            enabled = !busy
        ) { Text("Export my data", color = pal.accent) }
    }
    Spacer(Modifier.height(14.dp))

    PremiumSection(state)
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
        Text(
            "Deleting your account also cancels any active subscription so you are not charged again.",
            color = pal.muted, fontSize = 12.sp
        )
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
            body = "Your account, subscription record, and sign-in data are deleted from our server, and any active subscription is cancelled. Focus data on this phone stays until you delete it in Setup. Confirm with your password, or email yourself a code.",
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

// ---------------- premium (Play Billing) ----------------

private fun Context.findActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
private fun PremiumSection(state: AuthStore.AuthState.SignedIn) {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { PlayBillingManager(context.applicationContext) }
    DisposableEffect(manager) {
        onDispose { manager.endConnection() }
    }
    val billing by manager.state.collectAsState()
    var selected by remember { mutableStateOf(PlayBillingManager.PRODUCT_YEARLY) }
    LaunchedEffect(manager) { manager.loadOffers() }

    val premium = state.tier == Entitlement.Tier.PREMIUM
    val activity = remember(context) { context.findActivity() }

    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Premium", color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(pal.line)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("Paid subscription", color = pal.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Premium adds strict blocking modes and advanced insights as they roll out. The full focus core — timer, stopwatch and app blocking — stays free. Cancel anytime in Google Play.",
            color = pal.muted, fontSize = 13.sp
        )
        Spacer(Modifier.height(12.dp))

        if (premium) {
            Text(
                "Premium is active" + (state.expiresAt?.let { " until ${prettyDate(it)}" } ?: "") + ".",
                color = pal.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            ManageSubscriptionButton(context)
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = { scope.launch { manager.restorePurchases() } },
                enabled = !billing.verifying
            ) { Text("Restore purchases", color = pal.accent) }
        } else {
            when (billing.phase) {
                PlayBillingManager.Phase.LOADING -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = pal.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Loading plans from Google Play…", color = pal.muted, fontSize = 14.sp)
                    }
                }
                PlayBillingManager.Phase.READY -> {
                    val monthly = billing.offers.firstOrNull { it.productId == PlayBillingManager.PRODUCT_MONTHLY }
                    val yearly = billing.offers.firstOrNull { it.productId == PlayBillingManager.PRODUCT_YEARLY }
                    PlanCard(
                        title = "Yearly",
                        price = yearly?.formattedPrice ?: PlayBillingManager.FALLBACK_YEARLY_PRICE,
                        period = "/year",
                        subtext = "Best value · billed yearly",
                        selected = selected == PlayBillingManager.PRODUCT_YEARLY,
                        enabled = yearly != null && !billing.verifying
                    ) { selected = PlayBillingManager.PRODUCT_YEARLY }
                    Spacer(Modifier.height(10.dp))
                    PlanCard(
                        title = "Monthly",
                        price = monthly?.formattedPrice ?: PlayBillingManager.FALLBACK_MONTHLY_PRICE,
                        period = "/month",
                        subtext = "Billed monthly",
                        selected = selected == PlayBillingManager.PRODUCT_MONTHLY,
                        enabled = monthly != null && !billing.verifying
                    ) { selected = PlayBillingManager.PRODUCT_MONTHLY }
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton(
                        "Subscribe with Google Play",
                        billing.verifying,
                        activity != null && billing.offers.any { it.productId == selected }
                    ) {
                        activity?.let { manager.launchPurchase(it, selected) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Payment is handled by Google Play. Subscriptions renew automatically until cancelled; manage or cancel anytime in Google Play → Subscriptions.",
                        color = pal.muted, fontSize = 12.sp
                    )
                }
                PlayBillingManager.Phase.PRODUCTS_MISSING,
                PlayBillingManager.Phase.UNAVAILABLE,
                PlayBillingManager.Phase.ERROR -> {
                    // Fallback prices only; no purchase action until
                    // Play offers real products.
                    Text(
                        "Monthly ${PlayBillingManager.FALLBACK_MONTHLY_PRICE}/month · Yearly ${PlayBillingManager.FALLBACK_YEARLY_PRICE}/year",
                        color = pal.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        billing.message ?: "Premium plans aren't available from Google Play yet.",
                        color = pal.muted, fontSize = 13.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { scope.launch { manager.loadOffers() } },
                        enabled = !billing.verifying,
                        shape = RoundedCornerShape(50)
                    ) { Text("Try again", color = pal.accent) }
                }
            }
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = { scope.launch { manager.restorePurchases() } },
                enabled = !billing.verifying
            ) { Text("Restore purchases", color = pal.accent) }
            if (billing.ownedProductIds.isNotEmpty()) {
                ManageSubscriptionButton(context)
            }
        }

        if (billing.pending) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Payment pending — Premium starts when Google confirms your payment.",
                color = pal.accent, fontSize = 13.sp
            )
        }
        if (billing.verifying) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = pal.accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Confirming with our server…", color = pal.muted, fontSize = 13.sp)
            }
        }
        billing.message?.let { msg ->
            if (!billing.pending || !msg.startsWith("Payment pending")) {
                Spacer(Modifier.height(8.dp))
                Text(msg, color = pal.muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ManageSubscriptionButton(context: Context) {
    val pal = LocalPalette.current
    OutlinedButton(
        onClick = {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/account/subscriptions?package=com.focusguard.app")
            )
            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                // No browser/Play Store handler: nothing honest to open.
            }
        },
        shape = RoundedCornerShape(50)
    ) { Text("Manage subscription in Google Play", color = pal.accent) }
}

@Composable
private fun PlanCard(
    title: String,
    price: String,
    period: String,
    subtext: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val pal = LocalPalette.current
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) pal.accent else pal.line,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = pal.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(subtext, color = pal.muted, fontSize = 12.sp)
            }
            Text(price, color = pal.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(period, color = pal.muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun DobField(dob: String, onDob: (String) -> Unit) {
    val pal = LocalPalette.current
    Field(
        "Date of birth (yyyy-MM-dd)", dob,
        { onDob(it.filter { c -> c.isDigit() || c == '-' }.take(10)) },
        KeyboardType.Number
    )
    Spacer(Modifier.height(6.dp))
    Text(
        "Accounts are for ages 18 and over. Only your birth year is stored.",
        color = pal.muted, fontSize = 13.sp
    )
}

@Composable
private fun RegisterForm(
    email: String, onEmail: (String) -> Unit,
    password: String, onPassword: (String) -> Unit,
    dob: String, onDob: (String) -> Unit,
    busy: Boolean,
    onPrimary: () -> Unit,
    onFooter: () -> Unit
) {
    val pal = LocalPalette.current
    Text("Create account", color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Field("Email", email, onEmail, KeyboardType.Email)
    Spacer(Modifier.height(10.dp))
    Field("Password", password, onPassword, KeyboardType.Password, isPassword = true)
    Spacer(Modifier.height(6.dp))
    Text("At least 8 characters. We'll email you a code.", color = pal.muted, fontSize = 13.sp)
    Spacer(Modifier.height(10.dp))
    DobField(dob, onDob)
    Spacer(Modifier.height(14.dp))
    PrimaryButton(
        "Create account", busy,
        email.contains("@") && password.length >= 8 && dob.length == 10
    ) { onPrimary() }
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Already have an account?", color = pal.muted, fontSize = 14.sp)
        TextButton(onClick = onFooter) { Text("Sign in", color = pal.accent) }
    }
}

@Composable
private fun DobGate(
    dob: String, onDob: (String) -> Unit, busy: Boolean,
    onConfirm: () -> Unit, onCancel: () -> Unit
) {
    val pal = LocalPalette.current
    SectionCard {
        Text("Confirm your age", color = pal.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "To create an account with Google sign-in, confirm your date of birth.",
            color = pal.muted, fontSize = 14.sp
        )
        Spacer(Modifier.height(10.dp))
        DobField(dob, onDob)
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Continue", busy, dob.length == 10) { onConfirm() }
        BackButton(onCancel)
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
    if (webClientId.isBlank()) return // not configured: no dead button
    val enabled = !busy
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
            GoogleResult.Failed("Google sign-in returned an unexpected credential. Try again.")
        }
    } catch (e: GetCredentialCancellationException) {
        GoogleResult.Cancelled
    } catch (e: NoCredentialException) {
        GoogleResult.Failed("No Google account is ready on this phone. Add your Google account in Android Settings, then try again.")
    } catch (e: GetCredentialException) {
        GoogleResult.Failed("Google sign-in could not start. Check that Google Play services is updated, then try again.")
    } catch (e: Exception) {
        GoogleResult.Failed("Google sign-in could not start. Try again, or use email instead.")
    }
}

private fun prettyDate(iso: String): String = try {
    LocalDate.parse(iso.substring(0, 10))
        .format(DateTimeFormatter.ofPattern("d MMM yyyy"))
} catch (e: Exception) {
    iso.substringBefore('T')
}
