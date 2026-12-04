# Security — Sentinel Academy App

## Posture

- **No secrets in the repo.** Signing material and credentials live
  in the owner's custody and the CI `release` environment only.
  Every repository is treated as public, whether it is or not.
- **Minimal surface.** The foundation phase requests **no Android
  permissions** and makes no network calls. The INTERNET permission
  arrives in phase 2 together with the API client it exists for.
- **On-device store.** The app-lock scaffolding's encrypted store
  (Android Keystore-backed, AES-256-GCM) is excluded from Android
  backup and device-to-device transfer — the PIN verifier inside it
  is device-bound by design. The PIN itself is never stored; since
  1.2.1 only an Argon2id verifier is (RFC 9106 second profile,
  parameters validated before derivation). PIN attempts are
  throttled: five consecutive failures impose an escalating
  lockout (30 s, doubling to a 15-minute cap) that persists
  across restarts and refuses even the correct PIN until it
  expires. Verifiers written by older versions (salted SHA-256)
  are checked once on the next unlock and rewritten in the new
  form; PINs run 6–12 digits.
- **Fingerprint unlock.** Cryptographic since 1.2.1, not a UI
  state: a Keystore key requiring BIOMETRIC_STRONG for every use
  wraps a random lock secret inside the system prompt, and the
  app opens only when the unwrapped secret verifies. The key is
  invalidated when a new biometric is enrolled on the device,
  which disables the wrap and falls back to the PIN. The desktop
  lock is PIN only — Compose Desktop has no Windows Hello /
  Touch ID seam, and no surface claims one.
- **Screen protection.** `FLAG_SECURE` is set from the first frame,
  so screenshots and the recents preview never expose a student's
  record.
- **Dependency integrity.** Gradle dependency verification pins
  every resolved artifact by SHA-256; builds fail on mismatch
  (see BUILDING.md).
- **Release integrity.** Release builds are minified with an
  enumerated, deliberate ruleset (`app/proguard-rules.pro`), signed
  only with the owner's custodied key, and the release workflow
  asserts the signing certificate's fingerprint before publishing.

## Zero WebViews — the law, fully restored (1.3.0)

The family rule is zero WebView: no remote page runs inside
the app. It held without exception until 1.2.0, when course
videos shipped as a YouTube embed in one locked WebView (the
recorded exception of that release). The exception failed in
practice — 1.2.1's wrapper rendered a dead black pane on the
owner's phone and 1.2.2's widening never earned a confirmed
play — and the owner's directive closed it: **video plays
inside the app without YouTube**. In 1.3.0 the WebView is
deleted outright; the source sweep now pins **zero** WebView
occurrences, and any WebView at all is a new security
decision, not an edit.

What replaced it:

- The Android pane (`VideoPlayerPane`, `ui/Platform.kt`) is
  a native Media3 ExoPlayer. It plays FIRST-PARTY streams
  only: the catalog/lesson overlay's `stream` (HLS master
  playlist) with one fallback to `stream_mp4` (progressive
  MP4), both served from our own hosting.
- A stream URL reaches the player only by surviving
  `videoFromMap`'s validation (`streamUrlAllowed`,
  unit-tested): it must be https on exactly
  `sentinelsafeguard.net`. Off-host values, look-alike hosts
  (`sentinelsafeguard.net.evil.example`), userinfo smuggling
  and plain http are dropped to null at parse time — no code
  path downstream can be handed a source the rule refused.
  There is no navigation surface to police because there is
  no browser: the player fetches the media it was given and
  its segments/keys from the same origin.
- Playback failure is honest, never a dead black box: when
  every source errors, the pane shows an error line; a video
  with no stream shows a plain notice. The player is
  released when its screen closes and paused when the app
  backgrounds.
- YouTube survives only as an EXTERNAL handoff: the player
  screen's "Open on YouTube" button (both surfaces) hands
  the watch page to the system browser / YouTube app through
  the platform URL opener, built by `youtubeWatchUrl` only
  from an id passing `youtubeIdWellFormed`; a malformed id
  renders no button. No YouTube page, script, cookie or
  tracker ever loads inside the app.
- The desktop edition has no native player: its pane hands
  the MP4 stream (or YouTube, when a video has no stream) to
  the system player/browser — the same external-handoff
  shape, and no WebView there either.
- No app credential is anywhere near playback: streams are
  public media on the public host, fetched without the
  session token (the API client remains a separate
  HttpURLConnection stack).

## App-lock warm-return grace (1.3.0)

The PIN lock re-locks on return from background — with one
bounded exception: a return within **120 seconds** of
backgrounding skips the unlock demand (`relockRequired`,
unit-tested). The timestamp is in-memory only; a cold start
always locks. **Anti-cheat exception, unchanged:** while a
live exam/final paper is active there is no grace —
backgrounding still counts toward the paper's honest `blurs`
and the return re-locks immediately. PIN storage, the
Argon2id verifier, the attempt throttle and the biometric
vault are untouched by the grace.

## Offline downloads (1.5.0)

Course and lesson videos can be downloaded into the app for
offline study, and fetched lesson bodies are cached on the
device. The security shape:

- **Sources.** A download is enqueued only from a video's
  parsed stream fields, and the chosen URL is re-checked
  against `streamUrlAllowed` at enqueue time (https, host
  exactly `sentinelsafeguard.net`) — the same rule playback
  has enforced since 1.3.0, applied a second time at the
  download boundary. No other URL can become a download.
- **Storage.** Downloaded media and cached lessons live in
  app-private internal storage (the Media3 cache dir and the
  lesson-cache dir under `filesDir`), never in shared storage.
  Cached lesson bodies contain no answers or explanations —
  the lesson payload has no field for either — so the cache
  cannot become an answer key; grading still happens
  server-side and needs a connection.
- **Entitlement.** Best Practice (free) downloads are
  unrestricted. Expert downloads are offered only while the
  server catalog says the account is entitled, and when an
  authenticated catalog refresh reports the track locked, the
  track's downloaded videos and cached lessons are **deleted**
  from the device (the purge rules are unit-tested). The
  server's own gates are unchanged and remain the authority.
- **Surface delta.** One new component: the Media3 download
  service (not exported; `dataSync` foreground type) and the
  two normal foreground-service permissions it requires. No
  new dependencies — the machinery rides the Media3 1.5.1
  modules already pinned in 1.3.0 — no WebView, no analytics,
  no third-party SDK. Playback reads the download cache
  read-only: streaming never silently writes to it.
- **Desktop.** Downloads are Android-only (Media3 has no
  desktop twin in the pinned graph); the desktop edition
  renders an honest note at the same seams and keeps no
  downloaded media. Its cached lessons are purged by the same
  shared rule.

## Reporting

Security issues with Sentinel Safeguard software:
**sentinel@sentinelsafeguard.net**. Please do not open a public
issue for a vulnerability.
