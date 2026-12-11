# Play Console Declarations — ready-to-paste answers

## Accessibility API declaration
**Why does your app use the AccessibilityService API?**
Core functionality: app blocking chosen by the user. Focus Time is a focus
app for professionals and students. The user creates a block list and starts
a focus session; the Accessibility Service detects when a user-selected app
comes to the foreground during that session so the app can show its block
screen. The service receives only the foreground app's package name; it is
never used to read screen content, record input, or collect data, and
nothing is stored or transmitted off the device. Before the user is sent to
enable the service, a prominent in-app disclosure ("Before you turn on
Accessibility") names the data accessed (foreground app names, including
outside sessions), the purpose, and the on-device-only, no-storage,
no-sharing handling, with explicit "I agree / No thanks" consent; consent
version and timestamp are recorded on-device. Blocking only happens during
sessions the user started.

**Distinct justifications (Usage Access vs Accessibility):** Usage Access
powers screen-time statistics and is a fallback foreground detector;
Accessibility provides the instant block the moment a picked app opens.
Neither reads content.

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
- PACKAGE_USAGE_STATS: screen-time stats + fallback foreground detection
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
