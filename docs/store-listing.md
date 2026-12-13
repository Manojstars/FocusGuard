# Play Store Listing — Route A (free-only first release)

**Play title — MANU DECISION (recommended pick below; ≤30 chars per R19,
brand + one plain descriptor, no keyword stuffing):**

Collision evidence (Play/web search, 13 Dec 2026):
- "Focustime - Pomodoro timer" (`com.spaceTime.focustime`, SpaceTime Labs,
  India) — Pomodoro timer, 4.0★/159 reviews, in-category since 2021.
- "FocusTime" (`com.focustimepro.focustime`, Azapage) — usage-limits app
  with ads, updated May 2026.
- "FokusTime" (fokustime.com) — pre-launch Android app with app blocking;
  near-name in the same category.
- No exact match found for any candidate below. This is search evidence,
  not a formal trademark search — Manu's IP/trademark check still applies
  before first upload.

Shortlist:
1. **`Focus Time: App Blocker` (23 chars) — RECOMMENDED.** Names the core
   function the two incumbents don't lead with (blocking, not Pomodoro or
   limits), plain descriptor, clearly distinct from both existing titles.
2. `Focus Time – Deep Work` (22) — matches the "Deep work. No noise."
   tagline; descriptor is generic but the whole title is distinct.
3. `Focus Time by Manu` (18) — personal-brand; zero collision risk, but
   loses the descriptive term users search for. Fallback if the trademark
   check flags #1.
4. `Focus Time: Block & Focus` (25) — clear, no exact match; slightly clunky.
5. `Focus Time — Focus Timer` (24) — weakest: repeats "Focus" and sits in a
   crowded "Focus Timer…" title space (Focus Timer & ToDo, Focus Timer for
   Study).

Package `com.focusguard.app` is permanent after first upload — package is
NOT renamed by this decision; final brand/trademark confirmation is Manu's
pre-upload step.

**Short description (80 chars max; this one is 64):** Block distracting apps, run focus sessions, build your streak.
**Category:** Productivity · **Content rating:** Everyone · **Target age:** 13+
**In-app purchases:** None in this release (declare "No").
**Ads:** None (declare "No").
**Support email:** krishnaformanu@gmail.com
**Support website:** https://manojstars.github.io/FocusGuard/support.html
**Privacy policy:** https://manojstars.github.io/FocusGuard/privacy.html
**Developer website:** https://manojstars.github.io/FocusGuard/

## Full description
Deep work. No noise.

Focus Time blocks the apps that pull you away, for exactly as long as
you choose. Pick a time, tap Start focusing, and distracting apps
meet a calm block screen instead of opening.

**One question: how long?**
• Super-minimal start page — Timer (15–240 minutes) or Stopwatch
• No subjects to tag, no feeds, no setup maze
• A glowing focus ring counts your session down

**Blocking that holds**
• You choose the apps; they stay blocked during your session
• A floating session button keeps pause, resume and end one tap away
• Protection notices if blocking permissions are switched off, and
  tells you honestly

**See the habit form**
• Daily goal, streaks and session history
• Screen-time stats for your top apps today
• Clean Day theme and deep Night theme

**Private by design**
• No account. No ads. No tracking. Works fully offline.
• Your focus data is encrypted on your phone and never leaves it
• Every permission is explained in-app before you grant it

Free forever. Start focusing.

## Screenshot plan (capture from the 0.17.1 release build)
Capture on a Pixel-class emulator (1080×2400) + one 10" tablet
(2560×1600) for large-screen quality. Real build, real data, no
mock renders. **Android captures only (R1/R11): no other-platform
device frames, imagery, or references in any listing asset; no
splash-screen-as-screenshot; no copycat branding (R18) — shots show
Focus Time's own ring UI and icon.** Steps:
`adb exec-out screencap -p > shot.png` per screen after seeding:
block list with 6 apps, one completed 25-min session in history,
streak ≥3 (seed via two short sessions or debug build state), Day
theme for shots 1–4, Night for shot 5.

1. Focus tab — Timer 25:00 ring, Start focusing (Day)
2. Running session — countdown + "6 apps blocked"
3. Block screen over a blocked app ("Instagram is blocked")
4. Block list — search + switches
5. Stats — weekly minutes + streak (Night)
6. Setup — permissions with reasons + Privacy section
7. Tablet: Focus tab centred column (large-screen proof)

Feature graphic 1024×500: ring + "Deep work. No noise." on Day
white. Icon 512×512 from the launcher adaptive icon.
