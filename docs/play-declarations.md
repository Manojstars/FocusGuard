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

### Route A release (0.17.0 — what ships first)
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

## Target audience & content rating
Target audience: 13+ (students and professionals); not directed at
children under 13, not in the Families programme. Content rating: Everyone
(no ads, no user-generated content, no location). Route A declares no
in-app purchases. Accounts (Route B) require age 18+ with a
date-of-birth gate, satisfying DPDP child-data rules without
processing children's data; no behavioural advertising at any age.
