# Play Console Declarations — ready-to-paste answers

## Accessibility API declaration
**Why does your app use the AccessibilityService API?**
Core functionality: app blocking chosen by the user. <APP NAME> is a focus/study app.
The user creates a block list and starts a focus session; the Accessibility Service detects
when a user-selected app comes to the foreground during that session so the app can show
its block screen. The service is never used to read screen content, record input, or
collect data; nothing is transmitted off the device. A prominent in-app disclosure with
the reason is shown before the user is sent to enable the service, and blocking only
happens during sessions the user started.

**Is your app a system/tool that requires accessibility as its core function?** Yes — user-controlled app blocking for focus, in the same category as digital-wellbeing tools.

## Foreground Service declaration (special use)
The foreground service runs the user's focus-session timer (countdown, pause/resume,
completion) and must keep running with the screen off; it shows a persistent notification
for the whole session. Subtype justification: user-initiated, user-visible timer that the
user can stop at any time from the notification/app. (If Play requires, declare under
"special use" with this justification.)

## Data Safety section
- Data collected: **None**
- Data shared: **None**
- The app works fully offline, has no accounts, no ads SDK, no analytics SDK.
- Data deletion: uninstalling removes all locally stored data.

## Permissions declarations
- PACKAGE_USAGE_STATS: screen-time stats + foreground-app detection for user-started blocking
- SYSTEM_ALERT_WINDOW: block screen + floating session button (core feature, user-granted)
- POST_NOTIFICATIONS: session timer notification
- REQUEST_IGNORE_BATTERY_OPTIMIZATIONS: keep user-started timer alive on aggressive OEMs
- QUERY_ALL_PACKAGES: **NOT USED** (removed in v0.9.0; launcher <queries> intent instead)

## Content rating
Everyone. No ads, no in-app purchases at launch (IAP declared later when Pro ships),
no user-generated content, no location, no web access inside the app.
