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

## The one WebView (1.2.0, recorded exception)

The family rule was zero WebView: no remote page runs inside
the app. Course videos (owner's improvement program,
2026-12-01) are YouTube embeds, and YouTube offers no native
player that is not either a WebView or a Google SDK (a new
third-party dependency, which the pinned graph forbids). The
chosen shape keeps the rule's substance:

- Exactly one WebView exists, in `ui/Platform.kt`
  (`VideoPlayerPane`, Android only; the desktop edition hands
  off to the system browser and has no WebView).
- It can reach exactly one remote URL shape, built in code
  from a server-supplied video id validated against
  `^[A-Za-z0-9_-]{6,20}$`:
  `https://www.youtube-nocookie.com/embed/<id>` — no other
  input can reach the pane.
- Since 1.2.1 the embed loads through a minimal local HTML
  wrapper (`youtubeEmbedHtml`, a pure function): a single
  `<iframe>` pointing at that same embed URL, loaded via
  `loadDataWithBaseURL` with base
  `https://academy.sentinelsafeguard.net/`. This fixes
  YouTube Error 153: a bare top-level `loadUrl` of the embed
  carries no HTTP Referer and YouTube's player refuses it as
  a configuration error; the wrapper is the embedding page,
  so the iframe's request carries the Academy origin as its
  Referer (`referrerpolicy="strict-origin-when-cross-origin"`).
  The base URL is an origin assignment for the data document,
  never a fetch — the wrapper contains no reference to it,
  and the navigation rule below was deliberately NOT widened
  to allow it: the pane still cannot navigate to the Academy
  site or anywhere else.
- JavaScript is enabled for that embed only (the player cannot
  run without it). File access, content access and mixed
  content are off; zoom is off.
- Since 1.2.2, DOM storage and cookies are ON inside this
  pane — first-party and third-party. This is a deliberate,
  recorded widening, made because the stricter posture was
  proven broken on the owner's device: with DOM storage off
  and the WebView default cookie policy (which refuses
  third-party cookies), the iframed player never initialized
  — the pane showed a black box and nothing played, where
  the pre-wrapper top-level load at least reached YouTube's
  own error page. The player is a third-party iframe by
  construction; third-party cookies and DOM storage are what
  it needs to start. The confinement is the navigation rule
  below, unchanged: the pane can only ever load the one
  embed origin, so the cookies and storage it holds exist
  only inside this WebView and only for YouTube's embed.
  A plain `WebChromeClient` is attached (the player's chrome
  expects one); it overrides nothing.
- Every navigation is judged by the pure
  `videoNavigationAllowed` rule (unit-tested): anything that
  is not the exact embed URL shape is blocked, so the pane
  cannot be taken to another page, host, or scheme.
- No credentials of the app's are shared with the pane: the
  cookies it holds are YouTube's own, set by the embed inside
  the pane. The Academy session token never enters it (the
  API client is a separate HttpURLConnection stack with its
  own cookie handling). The pane is created fresh for
  playback and destroyed on release.

- The player screen's "Open on YouTube" button (1.2.2, both
  surfaces) is the one deliberate exit from the pane: it hands
  the watch page to the system browser / YouTube app through
  the platform URL opener, built only from an id that passes
  the same `youtubeIdWellFormed` validation the pane applies;
  a malformed id renders no button.

Any second WebView, or any widening of the allowed URL shape,
is a new security decision, not an edit.

## Reporting

Security issues with Sentinel Safeguard software:
**sentinel@sentinelsafeguard.net**. Please do not open a public
issue for a vulnerability.
