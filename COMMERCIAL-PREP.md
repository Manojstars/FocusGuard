# Commercial Launch Prep — FocusGuard (working title)

Status as of 2026-12-09. Goal: take the working v0.2.0 app to a paid, public Google Play launch.

## 🔴 Blocker 1 — the name "FocusGuard" is taken (found 2026-12-09)
Live on Google Play already: "FocusGuard: App Blocker & Focus" (com.appnitive.focusguard),
"FocusGuard: Detox & App Blocker", focusguard.io, and more. Shipping under this name risks a
Play rejection for deceptive/confusing similarity and a trademark fight we would lose.
**The app MUST be renamed before the first Play upload** (the package id can never change after).

Name candidates checked against Play/web on 2026-12-09:
- ❌ Ekagra — taken (focus app, ekagraapp.com, on Play)
- ❌ Kavach — crowded (several apps)
- ❌ StudyShield — taken (several)
- ❌ RankLock — taken (ranklock.in, launching)
- ✅ **PadhaiLock** — no exact app found. Clear, self-explanatory for NEET/JEE/UPSC students.
- ✅ **PhoneBandi** — no exact app found. Fun Hindi slang (bandi = shutdown), memorable;
  note "Bandi" alone is an unrelated video-chat app, the compound word is distinct.
A formal India trademark search (IP India) is still required before printing the brand anywhere.

## ✅ Done in code (v0.9.0 release candidate)
- Removed QUERY_ALL_PACKAGES (heavily restricted by Play; the app picker now uses a
  declared <queries> launcher intent instead — re-verify the picker lists all apps on device)
- Release build hardened: R8 minify + resource shrink ON
- Signing wired: build reads keystore.properties if present (gitignored, never committed);
  CI creates it from GitHub secrets when they exist
- Version 0.9.0 (code 5)

## ⏳ Remaining launch checklist
### Signing (Manu + Krishna together, ~15 min)
1. Generate upload keystore (one command, Krishna runs it; Manu sets the password via secure entry)
2. Add 4 GitHub secrets: KEYSTORE_B64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD
3. Enrol in Play App Signing (default in Play Console) — upload key is resettable, signing key is Google's
4. Back up the keystore file + password in 2 places (Drive + local). Losing a legacy key ends updates;
   with Play App Signing only the upload key matters and it can be reset with Google support.

### Play Console (Manu's actions + money)
- Developer account: $25 one-time (Manu's card). Personal vs Organisation:
  - Personal: new accounts must run a **closed test with 12+ testers for 14 days** before production
  - Organisation (e.g. RS and Co): skips the 12-tester rule but needs D-U-N-S number + org verification
- Identity verification (PAN/Aadhaar + address) — Manu only

### Store listing assets (drafts in docs/)
- Privacy policy — must be live on a public URL before submission (docs/privacy-policy.md → GitHub Pages)
- Listing copy — docs/store-listing.md (needs final name)
- Declarations — docs/play-declarations.md: Accessibility API, Foreground Service (special use),
  Data Safety (no data collected, nothing shared — true for this app), content rating (Everyone)
- Graphics: icon 512×512, feature graphic 1024×500, 4–8 phone screenshots (from Manu's phone after rename)

### Product gaps before charging money (Phase 2, post-launch-ready)
- Strict Mode + anti-cheat (the #1 Regain feature users pay for)
- Reels/Shorts blocking inside Instagram/YouTube, YouTube Study Mode, website blocking, schedules
- Play Billing (via RevenueCat) for Pro: suggested ₹99/mo or ₹499/yr, first-year ₹299 ("≈₹1/day")
- Keep the safety core (timer + basic blocking) free forever — Regain's #1 complaint is paywall creep

### Pre-submission verification (Krishna)
- Fresh-install test of the release AAB build on Manu's phone: picker lists apps, blocking solid,
  no flicker, floating button works, permissions flow clean
- Confirm Play Protect does not block the Play-delivered build (it doesn't for Play installs)

## Decisions needed from Manu
1. Final name: **PadhaiLock** or **PhoneBandi** (or a new suggestion to check)
2. Play account: personal (12-tester closed test) or RS and Co organisation
3. When to do the 15-min keystore + secrets session
