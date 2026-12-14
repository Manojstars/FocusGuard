# Accessibility: future optional feature only

Decision recorded 2026-12-14 (Manu): Focus Time's core blocking stays on **Usage Access + overlay**. Android Accessibility is **not** part of the current build and is not required for app blocking.

## Why not now

- Some banking, payment and security apps treat any enabled Accessibility service as a threat signal and may warn, restrict features, or block payments.
- Google Play review of Accessibility use is strict; a weak justification can delay or block release.
- Core app blocking works without Accessibility (UsageStats foreground detection + overlay), with an accepted ~1 second detection lag.

## If it is ever added later

Accessibility may only return as an **optional, off-by-default** advanced feature (for example in-app Reels/Shorts detection), under all of these conditions:

1. Core blocking remains fully functional without it; nothing essential is gated behind Accessibility.
2. A prominent disclosure explains, before the user turns it on: what data is accessed, why, that it stays on-device, and the warning that some banking/payment apps may treat Accessibility services as a risk.
3. The user can turn it off at any time and the app keeps working in Usage Access mode.
4. Play declarations (Accessibility API declaration + Data Safety) are updated and reviewed before submission.
5. It is tested separately, including with banking/payment apps installed, before any release.

Until then: no Accessibility service, no Accessibility permission request, and no copy implying it is required.
