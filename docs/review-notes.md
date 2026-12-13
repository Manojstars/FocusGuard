# Play Review Notes & Feature/Flag Inventory (R3 — reviewer transparency)

**Rule:** every feature, build flag, and dormant capability is declared
here. Nothing in the shipped build can change behaviour after review
without a new submission: there is no remote config, no OTA code, and no
server switch that unlocks undeclared features (see R13 statement below).
If any row changes, update this file and the Play review notes in the
same commit.

## 1. Build-flag & dormant-feature inventory (complete)

| # | Mechanism | Where | Route-A release value | Effect |
|---|---|---|---|---|
| F1 | `BuildConfig.ACCOUNTS_ENABLED` | `app/build.gradle.kts` | `false` (debug builds: `true`) | Hides the entire Account tab (sign-in, Google sign-in, 2FA, export, account deletion UI). Free core is complete without it. An accounts release requires an explicit `-PaccountsEnabled=true -PapiBaseUrl=https://<domain>` build — a new binary, reviewed as a new submission. |
| F2 | `BuildConfig.API_BASE_URL` | `app/build.gradle.kts` | `""` (empty). Debug: Tailscale Funnel test route (domain name, test-only). | Release build has no API endpoint and no INTERNET permission (removed in `src/release/AndroidManifest.xml`); `AuthApi` fails closed unless the URL starts with `https://`. Gradle rejects non-HTTPS and IPv4-literal hosts (R4). No editable server-address field exists. |
| F3 | `BuildConfig.DEBUG` surfaces | `MainActivity.kt` | `false` in release | Diagnostics panel + "Test block screen" button exist only in debug builds; absent from release UI. |
| F4 | `google_web_client_id` string | `res/values/strings.xml` | Set (project focus-time-517607) | Google sign-in button renders only when non-blank AND accounts are enabled; unreachable in Route-A release. |
| F5 | Play Integrity (client) | `com.google.android.play:integrity`, `AuthApi.integrityToken()` | Compiled in; only called on entitlement requests (accounts builds) | Sends `X-Integrity-Token` with entitlement calls. Never invoked in Route-A release (no network). |
| F6 | Play Integrity (server verify) | `focustime-api/app/play_integrity.py` | `not_configured` until a Google Cloud service account is provisioned | Reports a verdict string in the entitlement response; does not change client behaviour. Enforcement policy is a Route-B server config, declared here. |
| F7 | Signed entitlement tokens | `EntitlementVerifier.kt`, `GET /v1/me/entitlement` | Dormant (no accounts) | Server issues ES256 tokens (≤72h); client verifies signature + monotonic expiry, defaults to FREE on any failure. Tier currently only drives the factual status text in the Account tab — **no client feature is gated on tier today**; when Premium features ship they will be declared in the listing + review notes of that submission. |
| F8 | Billing modules (server) | `routers/billing.py`, `stripe_client.py`, `dodo_client.py` | No keys configured → endpoints return `503 billing_not_configured` | Server-side only; the client contains no checkout, prices, or purchase UI. Route B adds Play Billing in-app as the base (India alternative billing alongside, never instead) in a new submission. |
| F9 | Server env switches | `focustime-api/app/config.py` | `APP_ENV=staging` on cotax | `APP_ENV=production` refuses startup without real mail + secrets; `BILLING_PROVIDER` (stripe/dodo) routes webhooks; `MAIL_BACKEND` console is forbidden in production. None of these can alter the shipped client's behaviour. |
| F10 | Server routes | `routers/auth.py`, `routers/me.py`, `routers/billing.py` | Live on staging only | auth: register, verify-email, resend-otp, login, login/mfa, google, refresh, logout, password/forgot, password/reset, deletion-request, deletion-confirm. me: profile, entitlement, export, 2fa/email, 2fa/totp/setup+confirm, 2fa/disable, DELETE (account deletion cancels subscriptions). billing: checkout-session, portal-session, webhook, dodo-webhook (503 until configured). The Route-A client calls none of them. |
| F11 | Remote config / feature flags / OTA | — | **None exist** | No Firebase Remote Config, no flag service, no downloadable code or content packs (R13). Behaviour changes ship only via Play updates. |

**Dormant-feature guarantee:** the only dormant code in the Route-A
binary is the accounts/Premium code behind F1, compiled but unreachable
(no UI entry point, no INTERNET permission, empty API base URL). It
cannot activate without a new build + new Play submission. The server
cannot push behaviour into the shipped client: the client's only
server-driven value is the signed entitlement tier (F7), which today
gates nothing.

## 2. Play review notes — Route A (paste into Play Console → App access / review notes)

> Focus Time is a focus timer + app blocker. This release is free and
> complete without any account: no sign-in is required or offered, and
> every feature is reachable on first launch. No demo account is needed
> because there is no gated content.
>
> To review blocking: (1) open Setup and allow "Usage Access" and
> "Display over other apps" (each shows an in-app explanation first,
> then opens the Android settings page — this is the standard flow for
> these permissions; if Usage Access shows "Restricted setting", follow
> the on-screen steps in Setup). (2) In the Apps tab, switch on one or
> two apps (e.g. a social app). (3) On the Focus tab pick 15 minutes
> and tap "Start focusing". (4) Open a blocked app: within about a
> second Focus Time shows its block screen. A floating button shows
> time left with Pause/Resume/End. Detection uses Android usage
> statistics only while a session runs; nothing is stored or sent
> anywhere — this build has no INTERNET permission and makes no
> network calls.
>
> Declared dormant code (transparency): the binary contains
> account/Premium code compiled behind a build flag that is OFF in this
> release. It has no UI entry point, no network permission, and no API
> endpoint configured, and cannot activate without a new build and a
> new submission. There is no remote config and no downloadable code.
> The app contains no ads, no analytics, and no rating prompts.
> Support: krishnaformanu@gmail.com ·
> https://manojstars.github.io/FocusGuard/support.html

## 3. Play review notes — Route B additions (when accounts/Premium ship)

> Optional account (18+, date-of-birth gate at registration). Reviewer
> account: <seeded via scripts/seed_reviewer.py; credentials entered in
> Play Console App access at submission>. The reviewer account is
> pre-verified, has 2FA off, and Premium pre-granted. Login options:
> email+password and Google sign-in (Credential Manager). Premium is
> sold via Play Billing; licence testers are configured. Account
> deletion: in-app (Account → Delete account) and web
> (https://manojstars.github.io/FocusGuard/delete-account.html);
> deletion cancels live subscriptions server-side. Entitlement is
> proven by short-lived signed tokens; Play Integrity verdicts are
> checked server-side. Full flag inventory: docs/review-notes.md in
> the source repo.

## 4. Compliance statements

- **R6 / R20 (reviews):** the app contains no rating prompt, no custom
  "rate us" dialog, no review gating, and no incentivised or fake
  reviews — attested 13 Dec 2026 (grep: no ReviewManager/In-App Review
  usage, no rating UI anywhere in client or listing). If a rating ask
  is ever added, it will use only the Play In-App Review API.
- **R9 (AI data):** AI inventory = **none**. No AI/LLM SDK or endpoint
  exists in the client (`app/build.gradle.kts` dependencies) or the
  backend (`focustime-api/app` — auth, entitlement, billing, mail only;
  grep for gemini/openai/anthropic/llm/generative is clean). No user
  data is sent to any AI service. Adding one requires prior consent +
  disclosure + a Data Safety update.
- **R13 (dynamic code):** no OTA code, no DexClassLoader/dynamic
  loading, no remote config, no content packs that change features.
  Server-driven values are limited to the signed entitlement tier
  (declared in F7), which cannot unlock undeclared features: the
  client verifies the token signature and defaults to FREE.
- **R14 (UGC):** no user-to-user content surface exists (no chat,
  posts, comments, feeds, or sharing between users). Block lists,
  stats, and streaks are private on-device data. Report/block
  tooling is therefore N-A; adding any UGC surface re-triggers A10.
- **R8 (login options):** N-A for Route-A release (no login). Accounts
  builds offer email+password (with OTP verification, password reset,
  email/TOTP 2FA) alongside Google sign-in — verified in
  `ui/AccountScreen.kt`; Google is never the only path.
- **R4 (IPv6):** no IPv4 literals in client, shipped config, or site
  (grep clean; the backend's `127.0.0.1` Caddy upstream is a
  server-side loopback bind, not a client endpoint). Production
  endpoints are domain names; Gradle rejects IPv4-literal API hosts.
  Route-A release has no network endpoints at all.
