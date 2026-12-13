# Privacy Policy — Focus Time

Last updated: 13 December 2026

The canonical, live privacy policy is at
https://manojstars.github.io/FocusGuard/privacy.html — the in-app
Privacy policy button opens that page. This file is a summary kept in
sync with it.

## Summary

- **Current release (Route A):** no accounts, no purchases, no ads, no
  analytics, no network calls. The release build does not even hold
  the INTERNET permission.
- **On-device data only:** blocked-app list, daily goal, timer length,
  theme, and focus history (dates, mode, durations; max 12 months).
  Stored encrypted (AES-256-GCM, Android Keystore), excluded from
  cloud backup and device transfer, never transmitted, never sold.
  Delete anytime in Setup → Delete all my data, or uninstall.
- **Permissions:** Usage Access (notice the foreground app during
  sessions you started, so picked apps can be blocked; processed on
  device in the moment, never stored or shared; never reads screen
  content, messages or keystrokes), Display over other apps (block
  screen + floating button), Notifications (session timer), optional
  battery-optimisation exemption (keeps the timer alive).
- **Accounts (when launched, 18+):** email, argon2id password hash or
  Google identifier, 2FA settings (TOTP secret encrypted), birth year
  + age attestation, subscription status, security logs. Hosted in
  Mumbai, India. One-time codes expire in 10 minutes; retention:
  code records 30 days, revoked sessions 90 days, audit logs
  12 months.
- **Payments (when Premium launches):** Google Play Billing in-app;
  Dodo Payments (merchant of record) / Stripe for web. We never see
  card or UPI details. For Play purchases we verify the purchase
  token with Google's Play Developer API and store a one-way hash of
  the token, an encrypted copy (to cancel at account deletion), the
  product and expiry/renewal date; Google sends us lifecycle
  notifications (renewed/cancelled/refunded) matched by that hash.
  Account deletion cancels live subscriptions.
- **Rights:** access/portability (in-app JSON export), correction,
  erasure (in-app, web deletion page, or email), consent withdrawal
  (Android Settings), DPDP nomination, grievance to the contact
  below, escalation to the Data Protection Board of India / EU
  supervisory authority. Response within 30 days.
- **Age:** free app 13+; accounts 18+. No advertising or behavioural
  tracking for any age.
- **Processors:** HosterDaddy (hosting, India), Zoho Mail (codes),
  Google (optional sign-in, Play Billing), Dodo/Stripe (payments),
  GitHub (this website). No other recipients.

## Contact / grievance (India DPDP Act)
Manoj Ramamurthy, Bengaluru, India — krishnaformanu@gmail.com.
We respond within 30 days, usually much sooner.
