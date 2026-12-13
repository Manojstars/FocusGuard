# Play Store Listing — Route A (free-only first release)

**Proposed Play title (Manu to confirm; "Focustime" already exists on
Play in this category, so the title needs a distinctive element):**
`Focus Time: App Blocker` (23 chars). Alternatives: `Focus Time — Focus Timer`,
`Focus Time by Manu` (personal-brand, avoids collision entirely).
Package `com.focusguard.app` is permanent after first upload — final
brand/package/trademark search is Manu's pre-upload step.

**Short description (80 chars):** Block distracting apps, run focus sessions, build your streak.
**Category:** Productivity · **Content rating:** Everyone · **Target age:** 13+
**In-app purchases:** None in this release (declare "No").
**Ads:** None (declare "No").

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

## Screenshot plan (capture from the 0.17.0 release build)
Capture on a Pixel-class emulator (1080×2400) + one 10" tablet
(2560×1600) for large-screen quality. Real build, real data, no
mock renders. Steps: `adb exec-out screencap -p > shot.png` per
screen after seeding: block list with 6 apps, one completed 25-min
session in history, streak ≥3 (seed via two short sessions or
debug build state), Day theme for shots 1–4, Night for shot 5.

1. Focus tab — Timer 25:00 ring, Start focusing (Day)
2. Running session — countdown + "6 apps blocked"
3. Block screen over a blocked app ("Instagram is blocked")
4. Block list — search + switches
5. Stats — weekly minutes + streak (Night)
6. Setup — permissions with reasons + Privacy section
7. Tablet: Focus tab centred column (large-screen proof)

Feature graphic 1024×500: ring + "Deep work. No noise." on Day
white. Icon 512×512 from the launcher adaptive icon.
