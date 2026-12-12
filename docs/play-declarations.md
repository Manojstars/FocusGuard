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
### Free release (no billing yet)
- Data collected: **None**. Data shared: **None**.
- Works fully offline, no accounts, no ads SDK, no analytics SDK.
- Local data is encrypted, excluded from backup/transfer, deletable
  in-app (Setup → Delete all my data) and removed on uninstall.
### Premium release (Play Billing) — MUST switch to this when billing ships
- Data collected: **Purchase history** (subscription status), collected
  for app functionality, encrypted in transit.
- Data shared: purchase history shared with Google Play (and subscription
  provider if used) for payment processing and entitlement verification.
- No ads, no analytics, no location, no personal info beyond purchase.
- Gate: do not ship billing under the free-release declarations; audit
  manifest-merger permissions added by billing SDKs before submission.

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
(no ads, no user-generated content, no location). In-app purchases declared
when Premium ships; paywall shows price, renewal, cancellation and refund
terms before purchase.
