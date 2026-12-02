# Sentinel Academy App

The native Android app for **Sentinel Academy** — the learning side
of Sentinel Safeguard LLC — and the third app in the Sentinel
phone-app family (after the Command App and the Sentinel Mail App).

**Current release: 1.1.4.** This is the full Academy in an app,
running against the real Academy server at
`academy.sentinelsafeguard.net` — not a start screen and not a
preview of one. What the app does today:

- **Sign-in, sign-up, and sign-out** on the Academy's own account
  system. The session token is held only in the Keystore-backed
  encrypted store, and the **app lock is wired**: the PIN guards
  the stored session on cold start and on return from the
  background, and the copy says plainly what it is — a device
  gate, not an account credential. **Fingerprint unlock**
  (1.1.4, the estate's automatic biometric standard): turn it on
  in Settings — a PIN must be set first, and stays as the
  fallback — and the fingerprint prompt then appears
  automatically every time the app locks, with no button to
  press; dismiss it and the PIN entry is right there. Android
  only tells the app whether the fingerprint matched; no
  fingerprint material ever reaches the app.
- **The full catalog — five tracks, in English and Spanish.**
  Best Practice and Expert in English, the Expert track complete
  in Spanish (Experto), and the Owner's 30-Minute Security Reset
  in both languages. Spanish tracks are separate tracks: the app
  UI follows the device language, and lesson content follows the
  track. Enrollment is instant, and an entitlement (promo) code
  can be entered in Settings.
- **Lessons on the road, completed in order.** Each track's road
  runs in the server's order, and lessons and quizzes unlock and
  complete in order, one at a time — the same rule the Academy
  site states. Lessons render natively from the
  server's structured blocks, including hands-on exercises.
  Course videos play in the app's native player from
  first-party streams (no WebView anywhere — see SECURITY.md),
  hands-on
  labs complete by attestation recorded on the server, and
  Home carries a "Continue learning" card from the account's
  resume data. Signed-out visitors can browse the catalog and
  read the first lesson of each course.
  Lesson checks and Expert practice questions are graded by the
  server; an explanation is shown only after grading, never
  before.
- **Exams.** Course quizzes and timed final assessments on the
  server's paper/score protocol, with a by-domain breakdown and
  a review that is revealed only after grading. Every outcome is
  presented as itself: passed, not passed, late, invalidated, or
  in cooldown.
- **Certificates.** Passing a track's final issues its
  certificate in the app. Certificates are listed on the
  Certificates tab and are verifiable by anyone you share the
  code with. Stated plainly, as everywhere in the Academy: these
  are Sentinel-issued certificates of completion, not accredited
  third-party credentials.
- **Streaks and settings.** The home screen shows the current
  and longest streak and lessons this week, with the weekly goal
  framed as a guide, not a requirement. Settings carry the
  account identity, the name printed on certificates, profile
  and notification choices, the public-registry listing choice,
  and app-lock management.
- The **Emerald Depth** theme — the family identity. Every
  `ColorScheme` role is set explicitly; there is no Material
  baseline purple anywhere in this app, ever.
- The estate **motion layer** (press-sink, staggered list
  entrances, error shake, the two-beat drawn tick, hold-to-confirm)
  with its timing law pinned by unit tests, reduced-motion honoured
  throughout.
- The Academy's **own app icon** — the academy hall (pediment,
  columns, open book), approved by the owner 2026-11-10, preserved
  in `brand/` and pinned byte-for-byte by test. In-app company
  surfaces use the real Sentinel Safeguard logo, as everywhere in
  the family.

This release contains no in-app purchase or checkout surface;
the models carry no price or commerce fields at all.

## Building

JDK 17, Android SDK platform 35, Gradle wrapper (8.9). See
[BUILDING.md](BUILDING.md). Release builds sign only with the
owner's custodied key — there is no fallback key; unsigned and
debug-signed builds are compile proofs, never releases.

Dependency integrity is enforced: `gradle/verification-metadata.xml`
pins every artifact the verified build resolves, and builds fail on
any artifact that does not match its pin.

## Security

See [SECURITY.md](SECURITY.md) and [HARDENING.md](HARDENING.md).
No secrets live in this repository — signing material is injected
from the release environment at build time.
