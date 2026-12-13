# Focus Time — Security Panel: Top 10 for Premium Sale

Panel audit 2026-12-11 (3 judges: Android platform, subscription fraud,
privacy/Play policy). Status after v0.11.0; Route-A updates 2026-12-13
(v0.17.0, store-readiness fix pass).

## Route-A updates (v0.17.0)
- **Storage migrated off deprecated security-crypto**: AES-256-GCM
  under a Keystore master key via `core/SecureStore.kt`; the old
  vault is migrated once and deleted; the security-crypto dependency
  remains only as that one-release migration reader. **Fail closed**:
  if the Keystore is unusable the app shows an error screen — the
  previous silent plaintext fallback is gone.
- **Signed entitlement tokens implemented** (item 9 below): ES256,
  ≤72h, client-verified, expiry judged on server-anchored monotonic
  time; unsigned cache trust removed. Play Integrity token is sent
  on entitlement calls; server enforcement is config-gated for Route B.
- **Network hardening**: `networkSecurityConfig` (cleartext off, no
  user CAs); API base URL hardcoded HTTPS at build time — the
  editable server field and http acceptance are removed. The Route-A
  release manifest removes INTERNET entirely.
- **Payments surface removed**: no web checkout, prices, or Custom
  Tabs in the client. Route B sells via Play Billing only.
- **Release hygiene**: CI builds release AAB/APK with tests + lint
  and a Route-A string gate; debug APKs are no longer published as
  GitHub Releases. Target SDK 36.
- Accessibility service remains removed (v0.16.0): detection is
  Usage Access + overlay; items 5–6 below describe the historical
  Accessibility design and are superseded by the Usage Access
  disclosure in Setup.

## Implemented in v0.11.0
1. **Real obfuscation** — deleted the ProGuard keep-all rule that made the
   release APK decompile to readable Kotlin; R8 full mode on; `Log` calls
   stripped from release. (Obfuscation is a delay, not protection — see 9.)
2. **Encrypted local storage** — all state moved to
   EncryptedSharedPreferences (AES-256-GCM values, Keystore master key),
   legacy plaintext migrated once and wiped. 12-month retention cap and
   in-app "Delete all my data" added.
3. **Backup exfiltration closed** — `allowBackup="false"` plus
   `data_extraction_rules.xml` excluding everything from cloud backup and
   device-to-device transfer. Block list/history/entitlement can no longer
   leave via Google Drive or be forged back via a doctored restore.
4. **Monotonic session timing** — `SystemClock.elapsedRealtime()` drives
   Timer/Stopwatch; wall clock persisted only for reboot resume. Changing
   the phone clock can no longer end sessions early or forge streaks;
   credit = monotonic, protected minutes only.
5. **Accessibility prominent disclosure** — pre-consent screen naming the
   data (foreground app names, incl. outside sessions), purpose,
   on-device-only/no-storage/no-sharing, explicit "I agree / No thanks",
   consent version+timestamp recorded. Declaration doc matches word-for-word
   in substance. Privacy policy finalised (13+ audience, DPDP grievance
   placeholder, billing-era section) and linked from Setup.
6. **Protection-loss detection** — Accessibility check is now an exact
   component match (substring check false-positived); every tick re-verifies
   blocking is armed; revoking permissions mid-session flips the
   notification to "⚠️ Protection OFF" and stops credit accruing.
7. **FGS restart hardening** — `startForeground()` first in
   `onStartCommand`, null-intent restart resumes or stops cleanly, commands
   routed via `startForegroundService()` (no background `startService` crash).
8. **Block-screen hardening** — `FLAG_SECURE` on the block overlay and
   BlockActivity (no screenshots/Recents leak), `filterTouchesWhenObscured`
   on overlay/floating buttons (tapjacking).

## Implemented (v0.17.0); Play Billing validation lands with Route B
9. **Server-validated entitlement** — premium is never a local boolean.
   Play Billing token → backend/RevenueCat → Play Developer API verify →
   ≤72h signed entitlement token cached in encrypted prefs; degrade to
   free when revalidation fails. Play Integrity verdict required
   server-side before grant/renew. Refund/chargeback revocation via RTDN /
   webhooks with capped offline grace. Trial = Play introductory offer
   only (once-per-account), never a local timestamp. Expiry judged on
   server time + monotonic deltas; clock rollback forces revalidation.
   Move some premium value server-side (sync/groups) so a patch can't
   conjure it.

## Launch gates (owner actions before charging)
10. **Release & repo hygiene**
    - Repo visibility: currently public so GitHub Pages can host the
      legal site on the free plan. Mitigations: no secrets in repo,
      no debug-APK releases, R8-obfuscated release builds. Manu's
      decision before Route B: move legal pages to the production
      domain and make the repo private, or keep public with these
      mitigations (recorded in focustime-api/docs/REGISTERS.md).
    - Signing: Play App Signing with rotatable upload key; CI passes
      `-PrequireSigning=true` once keystore secrets exist so an unsigned
      artifact can never ship by accident (gate implemented in v0.11.0).
    - Distinctive final brand + matching package ID + IP India trademark
      search before first upload (package ID is permanent).
    - Switch Data Safety to the billing-era declarations the day billing
      ships; audit SDK-added permissions.
    - Host privacy policy on a public URL; fill entity/support/grievance.
    - If Play rejects REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, drop it for
      OEM-settings guidance.
