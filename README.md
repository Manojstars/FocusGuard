# Focus Time — Android focus app

A super-minimal Android focus app for professionals and students: pick a
time, tap Start focusing, and distracting apps meet a calm block screen
instead of opening. Original name, code, design and icon.

**Package:** `com.focusguard.app` (permanent after first Play upload)

**Site:** https://manojstars.github.io/FocusGuard/ · Support:
https://manojstars.github.io/FocusGuard/support.html

## What ships (Route A, v0.17.1)
The free core is complete and works fully offline: Timer (15–240 min) +
Stopwatch, app blocking during user-started sessions (Usage Access
detection + overlay block screen + floating session controls), daily
goal, streaks, screen-time stats, Day/Night themes. The release build
has **no INTERNET permission, no accounts, no purchases, no ads and no
analytics**; focus data is encrypted on-device (AES-256-GCM, Android
Keystore) and excluded from backup/transfer.

Account/Premium code (email+password, Google sign-in, OTP/TOTP 2FA,
signed entitlements, deletion-cancels-subscription) is preserved behind
the `ACCOUNTS_ENABLED` build flag for the Route-B release, against the
self-hosted backend. Every flag and dormant feature is declared in
[docs/review-notes.md](docs/review-notes.md).

## Build
- Android Studio / Gradle, JDK 17, compile/target SDK 36, minSdk 26.
- `./gradlew assembleDebug` — test build (accounts enabled, test API route).
- `./gradlew assembleRelease bundleRelease` — Route-A release (accounts off).
- Accounts release: `-PaccountsEnabled=true -PapiBaseUrl=https://<domain>`
  (HTTPS domain enforced; see docs/review-notes.md).

## Permissions (each asked with an in-app rationale first)
Usage Access (foreground detection + stats) · Display over other apps
(block screen) · Notifications (session timer) · Battery-optimisation
exemption (keep the timer alive). Full rationale table + Play
declarations: [docs/play-declarations.md](docs/play-declarations.md).
Blocking data never leaves the device. No AccessibilityService.

## Docs
- [docs/store-listing.md](docs/store-listing.md) — Play listing + title decision
- [docs/play-declarations.md](docs/play-declarations.md) — Data Safety, permission declarations, SDK inventory
- [docs/review-notes.md](docs/review-notes.md) — reviewer notes + flag inventory
- [docs/privacy-policy.md](docs/privacy-policy.md) — privacy policy (web version is authoritative)
- [SECURITY.md](SECURITY.md) — security architecture
