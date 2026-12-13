# Play Console Declarations — ready-to-paste answers

## Usage Access declaration (PACKAGE_USAGE_STATS)
**Why does your app use Usage Access?**
Core functionality: app blocking chosen by the user. Focus Time is a focus
app for professionals and students. The user creates a block list and starts
a focus session; while that session runs, the app polls Android's usage
events (every 500ms, only in-session) to learn which app is in the
foreground, so it can show its block screen when a user-selected app comes
to the front. The same permission powers the screen-time statistics shown
in the Stats tab. The app receives only foreground package names and usage
durations; it never reads screen content, records input, or collects data,
and nothing is stored or transmitted off the device. Before the user is
sent to the Usage Access settings page, an in-app rationale dialog ("Allow
Usage Access?") names the data accessed (which app is in use), the purpose
(blocking during user-started sessions + screen-time stats), and the
on-device-only, no-storage, no-sharing handling, with explicit
"Allow / Not now" choice. Blocking only happens during sessions the user
started. Detection via usage events can lag about a second; the app does
not claim instant blocking.

Note: Focus Time does NOT use the AccessibilityService API (removed in
v0.16.0 — banking/security apps treat an enabled accessibility service as
a threat). No Accessibility declaration is needed.

## Foreground Service declaration (special use)
The foreground service runs the user's focus-session timer (countdown,
pause/resume, completion) and must keep running with the screen off; it
shows a persistent notification for the whole session. Subtype
justification: user-initiated, user-visible timer that the user can stop at
any time from the notification/app.

## Data Safety section

### Route A release (0.17.1 — what ships first)
The release build hides accounts/Premium, holds **no INTERNET
permission**, and makes no network calls. Data Safety answers:
- Data collected: **None**. Data shared: **None**.
- No data types collected: personal info — none; app activity —
  Usage Access figures are processed on-device only and never
  transmitted (not "collected" under Play's definition); device IDs —
  none.
- Data encrypted in transit: N/A (no transmission). Data encrypted
  at rest on device: yes (AES-256-GCM, Keystore) — declare local
  handling accurately if asked.
- Deletion: users can delete all app data in-app (Setup → Delete
  all my data); uninstall removes everything. No account exists, so
  no account-deletion URL is required for this release; the standing
  web deletion page is live at
  https://manojstars.github.io/FocusGuard/delete-account.html
- No ads SDK, no analytics SDK, no tracking.

### Account-enabled release (Route B — switch declarations then)
- Data collected: **Email address** (account), **User IDs** (account
  id, Google sub if used), **Purchase history** (subscription
  status), **App interactions** limited to security/account events
  (sign-in attempts) — all for account management + app
  functionality, encrypted in transit (TLS 1.3 PQC hybrid).
- Data shared: purchase status with Google Play / payment provider
  for payment processing and entitlement verification; email with
  the mail provider to deliver sign-in codes.
- Birth year collected for the 18+ account gate (declare under
  personal info if Play requires; stored minimised, never shared).
- Account deletion: in-app + web URL above; deletion cancels live
  subscriptions server-side.
- Gate: do not ship accounts/billing under the Route-A declarations;
  re-audit manifest-merger permissions from billing/credentials SDKs.

## Permissions declarations
- PACKAGE_USAGE_STATS: foreground detection for user-started blocking sessions + screen-time stats (see declaration above)
- SYSTEM_ALERT_WINDOW: block screen + floating session button (core, user-granted)
- POST_NOTIFICATIONS: session timer notification
- REQUEST_IGNORE_BATTERY_OPTIMIZATIONS: keep user-started timer alive on
  aggressive OEMs. RISK: Play restricts this; if rejected, drop the request
  and ship OEM-settings guidance instead (FGS already keeps the timer alive
  on stock Android).
- QUERY_ALL_PACKAGES: **NOT USED** (removed in v0.9.0; launcher <queries> intent instead)

## Per-permission rationale table (R7 — in-app rationale at request time + Play declaration)

Every user-granted permission is asked from Setup with a plain-language
rationale dialog ("Allow / Not now") shown before Android's own prompt or
settings page. The table is the single source for both the in-app copy and
the Play declaration text; keep them aligned on any change.

| Permission | Why (core function) | In-app rationale at request time | Play declaration |
|---|---|---|---|
| PACKAGE_USAGE_STATS (Usage Access) | Detect foreground app during user-started sessions to block picked apps; screen-time stats | "Allow Usage Access?" dialog: names data (which app is in use), purpose (blocking + stats), handling (on-device only, never stored/shared, never reads content/messages/keystrokes), ~1s detection lag | Usage Access declaration above |
| SYSTEM_ALERT_WINDOW (Display over other apps) | Draw block screen + floating session button over distracting apps | "Allow display over other apps?" dialog before the Android settings page | Core functionality: app blocking chosen by the user; block screen must appear over the blocked app |
| POST_NOTIFICATIONS | Session timer in notification bar; Protection-OFF warning | "Allow notifications?" dialog before the Android 13+ system prompt; states no marketing notifications | Session timer + protection-loss warning for a user-started timer |
| REQUEST_IGNORE_BATTERY_OPTIMIZATIONS | Keep user-started session timer alive on aggressive OEMs | "Allow background running?" dialog before Android's Allow/Deny popup | Timer must survive screen-off for the session the user started (see RISK note above) |
| FOREGROUND_SERVICE + FOREGROUND_SERVICE_SPECIAL_USE | Run the session timer with screen off, persistent notification | Not user-granted; declared via service subtype property "User-started focus session timer with app blocking, shown with a persistent notification" | FGS special-use declaration above |
| RECEIVE_BOOT_COMPLETED | Restore an in-progress session's protection state after reboot | Not user-granted; no data access | Session continuity only; no work runs unless a session was active |
| INTERNET | **Absent in Route-A release** (removed in release manifest). Accounts builds only: sign-in + entitlement checks vs hardcoded HTTPS API | N-A Route A; accounts builds disclose in privacy policy + Account tab | Route A: not declared (permission absent). Route B: account functionality |
| Exact alarms (SCHEDULE_EXACT_ALARM / USE_EXACT_ALARM) | **Not used** — session timing uses the foreground service + monotonic clock | N-A | N-A |
| QUERY_ALL_PACKAGES | **Not used** — launcher `<queries>` intent lists launchable apps | N-A | N-A |
| AD_ID / advertising ID | **Not used** — no ads SDK, permission absent | N-A | Ads declaration: No |

## SDK / tracker inventory (R16 — reconciled with Data Safety)

Client dependencies (`app/build.gradle.kts`, v0.18.0): AndroidX Compose
(UI), AndroidX Core/Activity/Lifecycle, Kotlin coroutines,
androidx.security:security-crypto (one-release migration reader for the
legacy vault; storage is Keystore AES-256-GCM), Credential Manager +
Google ID (Google sign-in, accounts builds), Play Integrity (entitlement
verdicts, accounts builds), Play Billing Library 7.1.1
(`com.android.billingclient:billing-ktx`, accounts builds; adds the
`com.android.vending.BILLING` permission via manifest merge). **No
analytics SDK, no ads SDK, no crash reporting, no fingerprinting, no
AD_ID permission.** The only network endpoints in any build are the
hardcoded HTTPS Focus Time API (accounts builds), Google Play services
(billing/integrity, accounts builds) and the public privacy/terms/support
pages opened in the browser.
Route-A release: no INTERNET permission, zero network calls → Data Safety
"no data collected, no data shared" is literally true (see above).

## Play Billing (Route B) declaration notes

Applies to the accounts-enabled (Route B) build only; the Route-A
release declares **no in-app purchases** and contains no purchase
surface.

- **Products:** subscriptions `premium_monthly` (base plan `monthly`,
  ₹1,000/month India) and `premium_yearly` (base plan `yearly`,
  ₹9,999/year India); per-country prices set in Play Console. In-app
  purchase declaration: **Yes — subscriptions** (Route B build).
- **Purchase flow:** Google Play Billing Library 7.1.1 in-app only.
  No external payment links, no web checkout, no alternative billing
  in-app (India user-choice billing is **not** enrolled; declare
  alternative billing: No). Dodo/Stripe, if offered later, are web-only
  and never linked from inside the app.
- **Server verification:** every purchase token is verified against
  the Play Developer API (`subscriptionsv2.get`) before Premium is
  granted; acknowledgment happens after the server grant. Real-time
  developer notifications (RTDN) re-fetch authoritative state from
  Play before any entitlement change. Premium is issued as a
  short-lived signed server token, never a client-side flag.
- **Restore purchases:** in-app "Restore purchases" (queries owned
  subscriptions and re-verifies each server-side) — working restore,
  no support contact needed.
- **Manage/cancel:** in-app "Manage subscription in Google Play"
  deep-links to Play's subscriptions page; account deletion cancels
  the Play subscription server-side.
- **Paid features labelled:** the Premium section is labelled "Paid
  subscription" with per-plan pricing from Play, auto-renew terms,
  and cancellation instructions shown before purchase.
- **Data Safety (Route B):** purchase token (hashed + encrypted at
  rest), product id, subscription status/expiry are processed
  server-side to provide and verify Premium; no payment instrument
  data is collected by us (Google processes payment). Financial info
  collected by us: purchase history (subscription status) only.

## Target audience & content rating
Target audience: 13+ (students and professionals); not directed at
children under 13, not in the Families programme. Content rating: Everyone
(no ads, no user-generated content, no location). Route A declares no
in-app purchases. Accounts (Route B) require age 18+ with a
date-of-birth gate, satisfying DPDP child-data rules without
processing children's data; no behavioural advertising at any age.
