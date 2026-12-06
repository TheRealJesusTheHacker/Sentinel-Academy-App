package net.sentinelsafeguard.academyapp.data

import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ---------------------------------------------------------------------------
// AcademyLogic — the app's pure rules, no Android, no JSON, unit
// tested. Everything here mirrors a server rule the contract
// states; where the server is the authority (road states, grading,
// streaks), this file holds only the CLIENT-side presentation math
// and pre-flight checks — never a re-implementation that could
// drift from the server's answer.
// ---------------------------------------------------------------------------

/** Certificate code format gate (contract §6.2): the normalized
 *  code must match ^SA[A-Z0-9]{6,18}$. The app validates BEFORE
 *  spending one of the shared 60/hour verify lookups — a malformed
 *  code never leaves the device, and is presented identically to
 *  a never-issued code, exactly as every public face presents it. */
private val CERT_CODE_RE = Regex("^SA[A-Z0-9]{6,18}$")

/** norm_code, client twin: strip non-[A-Z0-9], uppercase. */
fun normalizeCertCode(raw: String): String =
    raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

fun certCodeWellFormed(raw: String): Boolean = CERT_CODE_RE.matches(normalizeCertCode(raw))

/** Length the way the server counts it: Unicode code points
 *  (Python len()), NOT UTF-16 code units (Kotlin String.length).
 *  The two disagree exactly at astral characters (emoji and
 *  friends count once server-side, twice here) — DELTA AUDIT
 *  2026-11-11 probes D/E proved the server counts code points
 *  for the password policy, so every length mirror in this file
 *  counts code points too. */
fun codePointLength(s: String): Int = s.codePointCount(0, s.length)

/** The first [max] code points of [s] — never severs a surrogate
 *  pair (String.take counts UTF-16 units and can cut an astral
 *  character in half, producing a lone surrogate the server
 *  stores mangled). */
fun takeCodePoints(s: String, max: Int): String =
    if (codePointLength(s) <= max) s else s.substring(0, s.offsetByCodePoints(0, max))

/** Password policy (contract §1.1): 10..200 characters, enforced
 *  server-side at signup; the app checks first so the learner
 *  hears it before the round trip. Returns a reason key or null.
 *  Counted in code points (see codePointLength): at the short
 *  boundary a UTF-16 count would wave through a password the
 *  server refuses as password_short, and at the long boundary
 *  it would refuse one the server accepts — both proven live
 *  by the DELTA AUDIT probes. */
fun signupPasswordProblem(password: String): String? = when {
    codePointLength(password) < 10 -> "short"
    codePointLength(password) > 200 -> "long"
    else -> null
}

/** Session expiry (contract §1.2): fixed 7-day TTL, no sliding
 *  renewal. The app treats a stored token as expired when now is
 *  at/past the server-issued expiry and takes the re-login path. */
fun sessionExpired(expiresAtEpochSec: Long, nowEpochSec: Long): Boolean =
    expiresAtEpochSec <= 0L || nowEpochSec >= expiresAtEpochSec

/** Warm-return grace for the app lock (1.3.0): the window in
 *  which returning from the background does NOT re-demand the
 *  PIN — two minutes, long enough for the switch-to-authenticator
 *  / answer-a-message round trip the lock kept punishing, short
 *  enough that a phone set down unlocked is locked again almost
 *  immediately after. */
const val LOCK_RETURN_GRACE_MS: Long = 120_000L

/** The re-lock decision on return from background, as a pure
 *  rule (the ViewModel supplies the facts):
 *  - A live exam/final paper ([examActive]) re-locks ALWAYS,
 *    immediately — the anti-cheat posture is unchanged by the
 *    grace: backgrounding during a paper still counts and the
 *    paper is never left sitting open behind an unlocked return.
 *  - No recorded backgrounding ([backgroundedAtMs] null — a
 *    cold start, or a return the lifecycle never paired with a
 *    stop) re-locks: the grace is earned only by a timed,
 *    in-process warm return. Cold starts always lock (boot()
 *    never consults this rule at all).
 *  - Otherwise the return is within grace when at most
 *    [LOCK_RETURN_GRACE_MS] elapsed since the backgrounding;
 *    past the window, re-lock. A clock reading earlier than
 *    the backgrounding (skew) reads as within grace rather
 *    than locking a legitimate instant return. */
fun relockRequired(backgroundedAtMs: Long?, nowMs: Long, examActive: Boolean): Boolean {
    if (examActive) return true
    val since = backgroundedAtMs ?: return true
    return nowMs - since > LOCK_RETURN_GRACE_MS
}

/** Weekly-goal progress for the streak card: the goal is framed
 *  as "a guide, not a requirement" (contract §5.1) everywhere it
 *  appears; this is only the fill fraction for the quiet bar. */
fun weeklyGoalFraction(lessonsThisWeek: Int, weeklyGoal: Int): Float =
    if (weeklyGoal <= 0) 0f else (lessonsThisWeek.toFloat() / weeklyGoal).coerceIn(0f, 1f)

/** Exam timer math (contract §4.3): a paper carries limit_seconds
 *  and the server enforces it (grace 60s, then "late", unscored).
 *  The app counts down from the limit at paper receipt. */
fun examRemainingSeconds(limitSeconds: Int, elapsedSeconds: Long): Int =
    (limitSeconds - elapsedSeconds).coerceAtLeast(0).toInt()

fun formatClock(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Road rule (contract §4.2), presentation twin: a course the
 *  server marks "complete" or "open" may be entered; "locked"
 *  may not. The server computes state — this only reads it. */
fun courseEnterable(state: String?): Boolean = state == "open" || state == "complete"

/** Fraction of a track's lessons done, for progress display —
 *  computed from the catalog overlay the server sent (done flags
 *  it computed), never from a client-side road re-derivation. */
fun trackProgress(doneLessons: Int, totalLessons: Int): Float =
    if (totalLessons <= 0) 0f else (doneLessons.toFloat() / totalLessons).coerceIn(0f, 1f)

/** Cooldown decomposition for display (audit 2026-11-11): a raw
 *  m:ss clock misreads past an hour — a 7-day invalidation
 *  cooldown rendered "10080:00". Returns (days, hours, minutes,
 *  seconds); the UI composes the largest units with localized
 *  unit labels. Negative input reads as zero. */
fun durationParts(totalSeconds: Int): List<Int> {
    val s = totalSeconds.coerceAtLeast(0)
    return listOf(s / 86_400, (s % 86_400) / 3_600, (s % 3_600) / 60, s % 60)
}

/** Final availability from the road payload itself (audit
 *  2026-11-11): the final unlocks when every core course's
 *  server-computed state is "complete". The server stays the
 *  authority — this only spares the learner a doomed paper
 *  request and an unexplained locked CTA. An absent overlay
 *  (null states) or an empty course list reads locked. */
fun finalUnlocked(courseStates: List<String?>): Boolean =
    courseStates.isNotEmpty() && courseStates.all { it == "complete" }

// ---------------------------------------------------------------------------
// Account settings (G4 twins, SETTINGS-TWINS 2026-11-11).
//
// The pure half of the four settings writes: payload construction
// and read-back mapping, pinned by unit tests so the wire rules
// are proven without a device. The rules that matter are the
// server's checkbox semantics, mirrored honestly:
// - /api/app/social treats an ABSENT switch as OFF and one save
//   writes both. The client never leans on absence: every social
//   save states BOTH current values explicitly, so what the user
//   sees on the two switches is exactly what the save writes.
// - /api/app/notifications likewise records one explicit boolean.
// - /api/app/profile's transform is strip, THEN cap at 60 code
//   points, truncating without ever refusing for length — all
//   three facts proven against production by the DELTA AUDIT
//   probes (A: 61 ASCII -> stored 60; B: padding + 58 letters
//   -> stored 58, so the cap lands AFTER the strip; C: 59
//   letters + one astral character = 60 code points -> stored
//   exactly, so the count is code points). The client mirrors
//   that transform exactly: the payload applies it outright, and
//   the input cap counts code points of the trimmed core
//   (whitespace rides free, so typing is never fought) — what
//   the app sends is what the server stores, byte for byte.
// ---------------------------------------------------------------------------

/** The server's profile name cap, mirrored at input time. */
const val SETTINGS_NAME_MAX: Int = 60

/** Input cap for the name fields: the trimmed core is capped at
 *  the server's 60 code points; surrounding whitespace is not
 *  counted (the server strips before it caps, and eating a
 *  space mid-typing would fight the learner's thumbs). Never
 *  severs a surrogate pair. */
fun capSettingsName(raw: String): String {
    val core = raw.trim()
    if (core.isEmpty()) return raw
    val lead = raw.takeWhile { it.isWhitespace() }
    val trail = raw.takeLastWhile { it.isWhitespace() }
    return lead + takeCodePoints(core, SETTINGS_NAME_MAX) + trail
}

/** Profile payload: both names put through the server's own
 *  transform (strip, then cap at 60 code points) — the exact
 *  body the twin grades, and exactly what it will store. */
fun profilePayload(displayName: String, certName: String): Map<String, String> = mapOf(
    "display_name" to takeCodePoints(displayName.trim(), SETTINGS_NAME_MAX),
    "cert_name" to takeCodePoints(certName.trim(), SETTINGS_NAME_MAX),
)

/** Client pre-flight twin of the server's names_required refusal:
 *  after stripping, an empty name can never save. Returns the
 *  server's reason key, or null when the pair may go. */
fun profileInputProblem(displayName: String, certName: String): String? =
    if (displayName.isBlank() || certName.isBlank()) "names_required" else null

/** Social payload: BOTH switches, always — one save writes both,
 *  and the body says so outright (see the section header). */
fun socialPayload(registry: Boolean, leaderboard: Boolean): Map<String, Boolean> = mapOf(
    "registry" to registry,
    "leaderboard" to leaderboard,
)

/** Notifications payload: the one switch, stated explicitly. */
fun notificationsPayload(certAnniversary: Boolean): Map<String, Boolean> = mapOf(
    "cert_anniversary" to certAnniversary,
)

/** A settings read-back (a mutation response's `settings` object,
 *  or /api/me's user object flattened the same way) -> the model.
 *  Missing booleans read as OFF and missing names as empty — the
 *  same defaults the server's own shapes imply — so a partial
 *  payload degrades to a truthful "off", never a phantom "on". */
fun accountSettingsFromMap(m: Map<String, Any?>): AccountSettings = AccountSettings(
    displayName = m["display_name"] as? String ?: "",
    certName = m["cert_name"] as? String ?: "",
    registry = m["registry"] as? Boolean ?: false,
    leaderboard = m["leaderboard"] as? Boolean ?: false,
    notifyCertAnniversary = m["notify_cert_anniversary"] as? Boolean ?: false,
)

/** The /api/me user -> settings (the cold-render path). */
fun settingsOf(user: UserInfo): AccountSettings = AccountSettings(
    displayName = user.displayName,
    certName = user.certName,
    registry = user.registry,
    leaderboard = user.leaderboard,
    notifyCertAnniversary = user.notifyCertAnniversary,
)

/** Fold a server-confirmed settings set back into the user: after
 *  a save, the app shows the server's fresh values, not its own
 *  request — if the server stripped a name, the stripped name is
 *  what the screen shows. */
fun UserInfo.withSettings(s: AccountSettings): UserInfo = copy(
    displayName = s.displayName,
    certName = s.certName,
    registry = s.registry,
    leaderboard = s.leaderboard,
    notifyCertAnniversary = s.notifyCertAnniversary,
)

// ---------------------------------------------------------------------------
// Catalog validator cache (CATALOG-ETAG, server gift 2026-11-11).
//
// The ANONYMOUS catalog is a byte-uniform public payload, and the
// server now serves it under a strong ETag — the quoted SHA-256
// hex of the exact body bytes — with Cache-Control: private,
// no-cache, answering a matching If-None-Match with a 304. The
// AUTHENTICATED catalog carries the caller's overlay and stays
// no-store with no validator by design: it is never cached, here
// or anywhere. These pure rules pin the client half: when a
// stored copy may stand in for a network body, and how a stored
// copy proves it is the bytes its ETag names before it is used
// or revalidated — a torn or tampered cache can never present
// bytes the server did not confirm.
// ---------------------------------------------------------------------------

/** Lowercase hex SHA-256 of [bytes]. */
fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

/** True when [etag] names exactly [body]: the validator is the
 *  quoted SHA-256 hex of the body bytes (a W/ prefix and
 *  surrounding whitespace are tolerated, as the server's own
 *  If-None-Match parsing tolerates them). Compared in constant
 *  time; anything malformed is simply not a match. */
fun etagMatchesBody(etag: String?, body: ByteArray): Boolean {
    var v = etag?.trim() ?: return false
    if (v.startsWith("W/")) v = v.substring(2).trim()
    v = v.trim('"')
    if (v.length != 64) return false
    val expected = sha256Hex(body)
    return MessageDigest.isEqual(
        v.toByteArray(Charsets.US_ASCII),
        expected.toByteArray(Charsets.US_ASCII),
    )
}

/** When the stored catalog copy may be used instead of a fresh
 *  network body: on a 304 (the server just confirmed those exact
 *  bytes are current) and on a transport failure with no answer
 *  at all (status 0 — the offline case, where the last
 *  server-confirmed copy is the honest fallback). Any real HTTP
 *  answer — including errors — is presented as itself, never
 *  papered over with the cache. */
fun catalogUseStored(status: Int, hasStored: Boolean): Boolean =
    hasStored && (status == 304 || status == 0)

// ---------------------------------------------------------------------------
// Improvement program (2026-12-01): videos, labs, resume,
// anonymous first-lesson preview.
//
// The pure halves of the four workstreams, pinned by
// ImprovementLogicTest. Parsing runs on Map shapes (the same
// idiom as accountSettingsFromMap) so the wire rules are proven
// in the JVM harness; AcademyApi converts JSONObject trees to
// these maps. Every parser is TOLERANT by design: the contract
// fields are additive, so an absent or malformed optional field
// degrades to "no video / no lab / no resume entry" — never a
// crash, never a phantom feature.
// ---------------------------------------------------------------------------

/** YouTube video ids are [A-Za-z0-9_-]{11} in practice; the app
 *  accepts the conservative 6..20 window and nothing else, so a
 *  malformed overlay value can never become part of a URL. */
private val YOUTUBE_ID_RE = Regex("^[A-Za-z0-9_-]{6,20}$")

fun youtubeIdWellFormed(id: String): Boolean = YOUTUBE_ID_RE.matches(id)

/** The YouTube WATCH URL for the "Open on YouTube" handoff
 *  (the secondary button under the native player, both
 *  surfaces): the validated id on the canonical watch page,
 *  nothing else. Null for a malformed id — the button then
 *  renders nothing rather than a URL built from unvalidated
 *  input. Since 1.3.0 this is the ONLY YouTube URL the app
 *  builds: playback itself is native (below), and YouTube
 *  survives only as this external handoff, opened by the
 *  system browser / YouTube app — never inside the app. */
fun youtubeWatchUrl(videoId: String): String? =
    if (youtubeIdWellFormed(videoId)) {
        "https://www.youtube.com/watch?v=$videoId"
    } else {
        null
    }

// ---------------------------------------------------------------------------
// First-party streams (1.3.0): the native player's sources.
//
// Owner directive after two embed builds failed on his phone
// (1.2.1 Error 153's wrapper rendered a dead black pane;
// 1.2.2's cookie/DOM-storage widening never got a confirmed
// play either): video plays INSIDE the app, from OUR OWN
// hosting, with no YouTube in the playback path at all. The
// WebView is deleted outright — the family's zero-WebView law
// is fully restored (SECURITY.md) — and the Android pane is a
// Media3 ExoPlayer over server-supplied stream URLs.
//
// The trust rule is enforced HERE, at parse time, so no code
// path downstream can be handed a bad source: a stream URL is
// kept only when it is https on exactly our own host. An
// overlay value that is http, off-host, a look-alike subdomain
// (sentinelsafeguard.net.evil.example), or malformed is
// dropped to null — the video then behaves exactly like a
// pre-1.3.0 video (YouTube handoff only), never a player
// pointed somewhere unexpected.
// ---------------------------------------------------------------------------

/** The only host a native stream may come from. */
const val STREAM_HOST: String = "sentinelsafeguard.net"

/** True when [url] is an https URL on exactly [STREAM_HOST].
 *  Userinfo and look-alike hosts fail: the URI's host must
 *  equal the host outright, so
 *  `sentinelsafeguard.net@evil.example` and
 *  `sentinelsafeguard.net.evil.example` are both refused. */
fun streamUrlAllowed(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
    if (uri.scheme != "https") return false
    return uri.host == STREAM_HOST
}

/** A wire stream value -> the model value: the URL itself
 *  when it passes [streamUrlAllowed], else null (absent,
 *  blank, non-string and invalid all degrade identically). */
fun streamUrlFromWire(raw: Any?): String? =
    (raw as? String)?.takeIf { streamUrlAllowed(it) }

/** The native player's source order for [video]: the HLS
 *  master playlist first (adaptive), the progressive MP4 as
 *  the one fallback. Empty when the video carries no stream —
 *  the caller then offers the YouTube handoff as the only
 *  affordance. Pure, so the fallback order is unit-tested,
 *  not just read off the player wiring. */
fun playbackSources(video: VideoInfo): List<String> =
    listOfNotNull(video.streamUrl, video.streamMp4Url)

// ---------------------------------------------------------------------------
// Offline downloads (1.5.0): course/lesson videos on the device,
// for study with no connection.
//
// The pure halves of the feature — every rule that decides WHAT
// may be downloaded, WHICH bytes play, and WHAT dies when an
// entitlement dies — live here so they are unit-tested, and so
// the Android download engine (data/DownloadsEngine.kt, an
// Android-only file the desktop module never compiles) is a
// thin shell over decisions made in this file.
//
// The trust rules, stated once:
// - A download source is chosen ONLY from the video's parsed
//   stream fields, which videoFromMap already kept only when
//   they passed streamUrlAllowed (https + exactly
//   sentinelsafeguard.net). Nothing else can become a download,
//   ever — the engine re-checks the chosen URL against the same
//   rule before enqueueing (defense in depth, not a second
//   policy).
// - Entitlement: Best Practice (access "free") downloads are
//   unrestricted. A paid track's videos download only while the
//   server catalog says the track is NOT locked for this
//   account. The server still gates the content itself; this
//   rule only keeps the app from offering a download the
//   account is not entitled to keep.
// - Entitlement LOSS: when an AUTHENTICATED catalog refresh
//   reports a track locked, that track's downloaded videos are
//   DELETED (not merely hidden) and its cached lessons are
//   dropped — downloaded Expert content the account no longer
//   holds must not stay playable on the device. Deletion is
//   the cleaner behavior: a "locked but present" copy would
//   still occupy storage, still be one bug away from playing,
//   and would silently resurrect if the flag logic drifted.
//   Free-track downloads are never purged by this rule.
// ---------------------------------------------------------------------------

/** Who a downloaded video belongs to, for grouping and purge:
 *  the track + course it was downloaded from (the same video
 *  can ride on a course card and on a lesson; the download is
 *  one copy, keyed by the video, grouped by where the learner
 *  asked for it). */
data class DownloadRef(
    val track: String,
    val course: String,
    val courseTitle: String,
    val videoId: String,
    val videoTitle: String,
)

/** The Media3 download-request id for a video: stable across
 *  launches and surfaces, so the road card, the lesson card and
 *  the Downloads manager all address the same download. */
fun downloadIdFor(videoId: String): String = "video--$videoId"

/** The Downloads manager's grouping key: one entry per course. */
fun courseDownloadKey(track: String, course: String): String = "$track--$course"

fun DownloadRef.courseKey(): String = courseDownloadKey(track, course)

/** May this account download this track's videos right now?
 *  Free tracks: always (Best Practice is unrestricted, guests
 *  included). Paid tracks: only when the server's catalog says
 *  the track is not locked for this caller. */
fun downloadPermitted(access: String, locked: Boolean): Boolean =
    access == "free" || !locked

/** The URL a download fetches for [video]: the progressive MP4
 *  first (one file, resumable, plays anywhere the cache is
 *  readable), the HLS master as the fallback when the overlay
 *  carries no MP4. Null when the video has no first-party
 *  stream at all — there is then nothing to download, and the
 *  UI offers no control. Both fields were validated at parse
 *  (streamUrlAllowed); the engine validates again at enqueue. */
fun downloadSourceFor(video: VideoInfo): String? =
    video.streamMp4Url ?: video.streamUrl

/** The player's source order when a completed download exists
 *  for [video]: the downloaded source FIRST (it is on the
 *  device — offline playback must not depend on the network
 *  being up to discover that), then the remaining streaming
 *  sources in the standing HLS -> MP4 order as fallbacks. With
 *  no download, exactly [playbackSources]. A downloaded source
 *  that is somehow not among the video's own stream fields is
 *  refused — the player only ever plays URLs the parse
 *  validated for THIS video. */
fun playbackOrderFor(video: VideoInfo, downloadedSource: String?): List<String> {
    val streaming = playbackSources(video)
    if (downloadedSource == null || downloadedSource !in streaming) return streaming
    return listOf(downloadedSource) + streaming.filter { it != downloadedSource }
}

/** A Media3 percent (Float, PERCENTAGE_UNSET = -1 when the
 *  total size is not yet known) -> the Int percent the UI may
 *  print, or null when printing a number would be inventing
 *  one. Clamped to 0..100: a downloader's estimate can
 *  overshoot at segment boundaries. */
fun downloadPercentDisplay(percent: Float): Int? =
    if (percent < 0f || percent.isNaN()) null else percent.toInt().coerceIn(0, 100)

/** Storage sizes for the Downloads manager: manual formatting
 *  (the priceLabel rule — no locale can turn this into a
 *  decimal-comma surprise). Bytes under a KB print raw; KB/MB
 *  print whole until 10 of the unit, then one decimal; GB one
 *  decimal. Negative input (a cache accounting glitch) reads
 *  as zero rather than a negative size on screen. */
fun formatStorageSize(bytes: Long): String {
    val b = bytes.coerceAtLeast(0L)
    fun scaled(value: Double, unit: String): String =
        if (value >= 10.0 || value == Math.floor(value)) {
            "${value.toLong()} $unit"
        } else {
            "%.1f %s".format(java.util.Locale.US, value, unit)
        }
    return when {
        b < 1_000L -> "$b B"
        b < 1_000_000L -> scaled(b / 1_000.0, "KB")
        b < 1_000_000_000L -> scaled(b / 1_000_000.0, "MB")
        else -> "%.1f GB".format(java.util.Locale.US, b / 1_000_000_000.0)
    }
}

/** The entitlement-loss purge set (see the section header):
 *  exactly the downloads whose track the fresh authenticated
 *  catalog reports locked. Free-track downloads can never
 *  appear here — a free track is never locked — and entitled
 *  tracks are absent from [lockedTracks] by construction. */
fun downloadsToPurge(downloads: List<DownloadRef>, lockedTracks: Set<String>): List<DownloadRef> =
    downloads.filter { it.track in lockedTracks }

/** The offline lesson fallback rule (the catalogUseStored law,
 *  restated for lessons): a cached lesson body may stand in
 *  ONLY when the fetch produced no answer at all (transport
 *  failure, status 0 in this client's vocabulary). Any real
 *  HTTP answer — a 402 paywall refusal included — is presented
 *  as itself, never papered over with the cache: serving a
 *  cached Expert lesson over a fresh 402 would defeat the
 *  server's gate. */
fun lessonUseCached(status: Int, hasCached: Boolean): Boolean =
    hasCached && status == 0

/** Lesson ids are "track--course--lesson" (the /api/me lessons
 *  vocabulary). The lesson cache keys on exactly this. */
fun lessonIdFor(track: String, course: String, lesson: String): String =
    "$track--$course--$lesson"

/** A lesson id -> its on-disk cache file name. Slugs are
 *  URL-safe by server construction, but the name is sanitized
 *  anyway (anything outside [A-Za-z0-9._-] becomes '_') so a
 *  hostile or merely odd id can never escape the cache dir. */
fun lessonCacheFileName(lessonId: String): String =
    lessonId.map { c -> if (c.isLetterOrDigit() || c == '.' || c == '_' || c == '-') c else '_' }
        .joinToString("") + ".json"

/** The file-name prefix every cached lesson of [track] carries
 *  (after the same sanitization) — the purge's match rule. */
fun lessonCacheTrackPrefix(track: String): String =
    lessonCacheFileName("$track--").removeSuffix(".json")

/** The poster for [video]: poster.jpg sits beside the stream
 *  files (the server's media layout), so it is derived from
 *  the first stream URL by replacing its last path segment.
 *  The result must pass [streamUrlAllowed] like any other
 *  stream URL; null when there is no stream or the derivation
 *  is malformed. Display-only — a missing poster degrades to
 *  the player's own surface, never to an error. */
fun posterUrlFor(video: VideoInfo): String? {
    val src = video.streamUrl ?: video.streamMp4Url ?: return null
    val cut = src.lastIndexOf('/')
    if (cut < 0) return null
    return (src.substring(0, cut + 1) + "poster.jpg").takeIf { streamUrlAllowed(it) }
}

// ---------------------------------------------------------------------------
// Expert paywall (1.4.0): the pure halves of the paid-track
// surface. The server computes entitlement and gates every
// byte of Expert content itself (402 + {"error":
// "expert_locked"} on the gated endpoints; "locked" +
// "price_cents" on the catalog's Expert tracks). These
// functions only decide how the app PRESENTS that state:
// the price label, whether a refusal is a paywall refusal,
// and where the Unlock button goes. Checkout is external by
// design — the app is a direct APK, not a Play listing — so
// the button hands the server's own unlock page to the
// system browser, signed-in session and all.
// ---------------------------------------------------------------------------

/** The one unlock destination: the server's sales/checkout
 *  page on our own academy host. A constant, not server
 *  input — a payload can name a price, never a destination. */
const val EXPERT_UNLOCK_URL: String =
    "https://academy.sentinelsafeguard.net/expert/unlock"

/** True when a failed call is the server's paywall refusal
 *  (HTTP 402, or the machine error "expert_locked" at any
 *  status). The screens route exactly these to the paywall —
 *  every other failure keeps its existing error surface. */
fun isPaywallRefusal(status: Int, error: String?): Boolean =
    status == 402 || error == "expert_locked"

/** The one-time price as a label: whole dollars without
 *  decimals ("$99"), cents otherwise ("$99.50"). Null when
 *  the payload carried no price — the paywall then shows no
 *  figure at all rather than an invented one. Manual
 *  formatting: no locale can turn this into "99,00 €". */
fun priceLabel(cents: Int?): String? {
    if (cents == null || cents < 0) return null
    val dollars = cents / 100
    val rest = cents % 100
    return if (rest == 0) "\$" + dollars
    else "\$" + dollars + "." + rest.toString().padStart(2, '0')
}

/** Catalog/lesson `video` object -> the model. Requires a
 *  well-formed id and a title; series/episode default honestly
 *  (empty series, episode 0 = "no episode number shown"). The
 *  1.3.0 stream fields (`stream`, `stream_mp4`) are validated
 *  by [streamUrlFromWire]: an invalid value drops to null, it
 *  never disqualifies the video itself. */
fun videoFromMap(m: Map<String, Any?>?): VideoInfo? {
    if (m == null) return null
    val id = m["id"] as? String ?: return null
    if (!youtubeIdWellFormed(id)) return null
    val title = (m["title"] as? String)?.takeIf { it.isNotBlank() } ?: return null
    return VideoInfo(
        id = id,
        title = title,
        series = m["series"] as? String ?: "",
        episode = (m["episode"] as? Number)?.toInt() ?: 0,
        lesson = (m["lesson"] as? String)?.takeIf { it.isNotBlank() },
        streamUrl = streamUrlFromWire(m["stream"]),
        streamMp4Url = streamUrlFromWire(m["stream_mp4"]),
    )
}

/** Catalog `lab` object -> the model. Requires an id, a title
 *  and at least one step with an instruction; a step's verify
 *  line defaults to empty (rendered as no check line, never an
 *  invented one). step_count comes from the payload when the
 *  server states it, else it is the steps' own count. */
fun labFromMap(m: Map<String, Any?>?): LabInfo? {
    if (m == null) return null
    val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return null
    val title = (m["title"] as? String)?.takeIf { it.isNotBlank() } ?: return null
    val rawSteps = m["steps"] as? List<*> ?: return null
    val steps = rawSteps.mapNotNull { s ->
        val sm = s as? Map<*, *> ?: return@mapNotNull null
        val t = (sm["t"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        LabStep(t = t, verify = sm["verify"] as? String ?: "")
    }
    if (steps.isEmpty()) return null
    return LabInfo(
        id = id,
        title = title,
        intro = m["intro"] as? String ?: "",
        minutes = (m["minutes"] as? Number)?.toInt() ?: 0,
        steps = steps,
        stepCount = (m["step_count"] as? Number)?.toInt() ?: steps.size,
    )
}

/** The lab completion payload (POST /api/app/lab): exactly the
 *  two keys the twin grades — the server records WHO completed
 *  WHAT from the bearer token + this body; there is no score,
 *  no step list, nothing else for the client to claim. */
fun labCompletionPayload(track: String, course: String): Map<String, String> = mapOf(
    "track" to track,
    "course" to course,
)

/** The attestation gate: completion may be offered only when
 *  EVERY step is checked. Local checks are UI state only — this
 *  rule merely decides when the honest attestation button arms;
 *  completion itself exists only when the server confirms it. */
fun labAllChecked(checkedCount: Int, stepCount: Int): Boolean =
    stepCount > 0 && checkedCount >= stepCount

/** One /api/me `resume` entry -> the model. Requires track +
 *  course (a resume tap must land somewhere real); lesson and
 *  title default empty, kind defaults to "lesson". */
fun resumeFromMap(m: Map<String, Any?>?): ResumeItem? {
    if (m == null) return null
    val track = (m["track"] as? String)?.takeIf { it.isNotBlank() } ?: return null
    val course = (m["course"] as? String)?.takeIf { it.isNotBlank() } ?: return null
    return ResumeItem(
        track = track,
        course = course,
        lesson = (m["lesson"] as? String)?.takeIf { it.isNotBlank() },
        title = m["title"] as? String ?: "",
        kind = (m["kind"] as? String)?.takeIf { it.isNotBlank() } ?: "lesson",
    )
}

/** Preview gate (funnel workstream): signed-out, the FIRST
 *  lesson of a course (in the road's own order) is open and
 *  every other lesson keeps the sign-in gate. Signed-in, the
 *  server's course state decides exactly as before — this rule
 *  adds the anonymous path, it never widens the signed-in one. */
fun lessonEnterablePreview(
    signedIn: Boolean,
    courseState: String?,
    isFirstLessonOfCourse: Boolean,
): Boolean =
    if (signedIn) courseEnterable(courseState) else isFirstLessonOfCourse

// ---------------------------------------------------------------------------
// Certificate-celebration confetti — the pure physics half.
//
// Owner ruling 2026-11-08 (estate-wide): confetti is permitted
// ONLY outside trust moments, at most 18 pieces, estate colors
// only, real gravity, none under reduced-motion. In this app the
// certificate ISSUE moment is trust-adjacent and stays morph/tick
// only; the celebration, when it fires at all, fires on the
// post-issue certificates screen. The composable half lives in
// ui/Confetti.kt and refuses to run under reduced motion; this
// half is the gravity sim it steps.
// ---------------------------------------------------------------------------

const val CONFETTI_MAX_PIECES: Int = 18
const val CONFETTI_GRAVITY: Float = 1500f // px/s^2, downward
const val CONFETTI_DRAG: Float = 0.12f // per-second velocity retention loss

data class ConfettiPiece(
    val x: Float, val y: Float,
    val vx: Float, val vy: Float,
    val angleDeg: Float, val spinDegPerSec: Float,
    val colorIndex: Int,
    val widthPx: Float, val heightPx: Float,
)

/** Burst origin plan: pieces launch upward/outward from a point
 *  and fall under gravity — a celebration, not a fountain loop.
 *  [random] is injected so tests can pin the plan. */
fun confettiBurst(originX: Float, originY: Float, count: Int, random: Random): List<ConfettiPiece> {
    val n = count.coerceIn(0, CONFETTI_MAX_PIECES)
    return (0 until n).map { i ->
        val spread = (i.toFloat() / maxOf(1, n - 1)) - 0.5f // -0.5..0.5 across the burst
        val angle = -PI / 2 + spread * 1.5 // up, fanned
        val speed = 620f + random.nextFloat() * 380f
        ConfettiPiece(
            x = originX, y = originY,
            vx = (cos(angle) * speed).toFloat(),
            vy = (sin(angle) * speed).toFloat(),
            angleDeg = random.nextFloat() * 360f,
            spinDegPerSec = (random.nextFloat() - 0.5f) * 540f,
            colorIndex = i % CONFETTI_COLOR_COUNT,
            widthPx = 14f + random.nextFloat() * 8f,
            heightPx = 8f + random.nextFloat() * 6f,
        )
    }
}

/** One physics step: gravity pulls vy down, drag bleeds speed,
 *  rotation advances. Pure — the composable calls it per frame. */
fun confettiStep(p: ConfettiPiece, dtSeconds: Float): ConfettiPiece {
    val dragFactor = (1f - CONFETTI_DRAG * dtSeconds).coerceIn(0f, 1f)
    val nvx = p.vx * dragFactor
    val nvy = p.vy * dragFactor + CONFETTI_GRAVITY * dtSeconds
    return p.copy(
        x = p.x + nvx * dtSeconds,
        y = p.y + nvy * dtSeconds,
        vx = nvx, vy = nvy,
        angleDeg = p.angleDeg + p.spinDegPerSec * dtSeconds,
    )
}

/** Palette size for the burst — estate colors only, indexed so
 *  the pure half never names an Android Color. The composable
 *  maps indices 0..3 to emerald / dim emerald / soft emerald /
 *  parchment text tone. No amber (attention-only in this theme),
 *  no purple (ever). */
const val CONFETTI_COLOR_COUNT: Int = 4

// ---------------------------------------------------------------------------
// Wave 6 surfaces in the app (1.6.0): listen mode + flashcards
// + the owned-state Expert welcome.
//
// The server side of all three shipped in Wave 6 (2026-12-06):
// lesson payloads carry `audio`, catalog lessons carry
// `has_audio`, and the flashcard endpoints carry the decks,
// the daily queue and the mark rule. The pure halves here are
// the same shape as the rest of this file: tolerant parsers
// (an additive field that is absent or malformed degrades to
// "no audio / no card", never a crash or a phantom feature)
// and presentation math only. The flashcard RULES — due-ness,
// streaks, retirement — are the server's; nothing here
// re-derives them.
// ---------------------------------------------------------------------------

/** Lesson payload `audio` object -> the model. The URL must
 *  pass the standing stream rule (https on exactly
 *  sentinelsafeguard.net — the audio files live under
 *  /media/academy/audio/ on that host) or the whole object
 *  drops to null: a lesson with an unusable audio value
 *  behaves exactly like a lesson with no audio. [seconds]
 *  defaults to 0 (length unknown; the player reads it from
 *  the stream) and never goes negative. */
fun audioFromMap(m: Map<String, Any?>?): AudioInfo? {
    if (m == null) return null
    val url = streamUrlFromWire(m["url"]) ?: return null
    val seconds = (m["seconds"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
    return AudioInfo(url = url, seconds = seconds)
}

/** Audio lengths print as m:ss under an hour and h:mm:ss at
 *  or past it (a narrated lesson runs minutes, but the format
 *  must not degrade into "74:25" if one ever runs long).
 *  Negative input reads as zero. */
fun formatAudioDuration(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    return if (s >= 3600) {
        "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
    } else {
        "%d:%02d".format(s / 60, s % 60)
    }
}

/** The audio seek bar's fill fraction: position over duration,
 *  clamped to 0..1. An unknown duration (0 or negative — the
 *  stream has not reported one yet) reads as 0, never as a
 *  divide-by-zero or a phantom full bar. */
fun audioProgressFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0L) 0f
    else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

/** The flashcard state vocabulary the server speaks; anything
 *  else in a state field degrades to "new" (the card renders
 *  as unstudied — the conservative reading, and the next mark
 *  re-establishes the truth server-side). */
private val FLASHCARD_STATES = setOf("new", "learning", "known")

private fun flashcardStateFromWire(raw: Any?): String =
    (raw as? String)?.takeIf { it in FLASHCARD_STATES } ?: "new"

/** One deck card from the wire. A card without a usable index
 *  is dropped (it could never be marked — the mark call names
 *  cards by index); term/def default to empty rather than
 *  disqualifying the card. */
fun flashcardFromMap(m: Map<*, *>?): Flashcard? {
    if (m == null) return null
    val index = (m["index"] as? Number)?.toInt() ?: return null
    if (index < 0) return null
    return Flashcard(
        index = index,
        term = m["term"] as? String ?: "",
        def = m["def"] as? String ?: "",
        state = flashcardStateFromWire(m["state"]),
        knownStreak = (m["known_streak"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
        dueDay = (m["due_day"] as? Number)?.toInt() ?: 0,
    )
}

/** GET /api/app/flashcards body -> the deck model. Requires
 *  the track + course the deck belongs to (a deck that cannot
 *  name its own course can never be marked against); cards
 *  keep the server's order. [total] is the server's count
 *  when it sent one, else the parsed cards' own count. */
fun flashcardDeckFromMap(m: Map<String, Any?>?): FlashcardDeck? {
    if (m == null) return null
    val track = (m["track"] as? String)?.takeIf { it.isNotBlank() } ?: return null
    val course = (m["course"] as? String)?.takeIf { it.isNotBlank() } ?: return null
    val rawCards = m["cards"] as? List<*> ?: emptyList<Any?>()
    val cards = rawCards.mapNotNull { flashcardFromMap(it as? Map<*, *>) }
    return FlashcardDeck(
        track = track,
        trackName = m["track_name"] as? String ?: "",
        course = course,
        courseTitle = m["course_title"] as? String ?: "",
        cards = cards,
        total = (m["total"] as? Number)?.toInt() ?: cards.size,
    )
}

/** GET /api/app/flashcards/queue body -> the queue model. An
 *  item must name its track, course and card index (a mark
 *  needs all three) or it is dropped; the term/def ride
 *  along for the study session. */
fun flashcardQueueFromMap(m: Map<String, Any?>?): FlashcardQueue? {
    if (m == null) return null
    val rawItems = m["items"] as? List<*> ?: emptyList<Any?>()
    val items = rawItems.mapNotNull { raw ->
        val im = raw as? Map<*, *> ?: return@mapNotNull null
        val track = (im["track"] as? String)?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        val course = (im["course"] as? String)?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        val index = (im["index"] as? Number)?.toInt() ?: return@mapNotNull null
        if (index < 0) return@mapNotNull null
        FlashcardQueueItem(
            track = track,
            trackName = im["track_name"] as? String ?: "",
            course = course,
            courseTitle = im["course_title"] as? String ?: "",
            index = index,
            term = im["term"] as? String ?: "",
            def = im["def"] as? String ?: "",
        )
    }
    return FlashcardQueue(
        items = items,
        total = (m["total"] as? Number)?.toInt() ?: items.size,
        day = (m["day"] as? Number)?.toInt() ?: 0,
    )
}

/** POST /api/app/flashcards/mark body -> the confirmed mark.
 *  Requires the card index and a state in the server's
 *  vocabulary (a 200 that confirms neither is not a mark the
 *  UI may apply — the DA-4 rule, same as lab completion). */
fun flashcardMarkFromMap(m: Map<String, Any?>?): FlashcardMark? {
    if (m == null) return null
    val index = (m["index"] as? Number)?.toInt() ?: return null
    if (index < 0) return null
    val state = (m["state"] as? String)?.takeIf { it in FLASHCARD_STATES } ?: return null
    return FlashcardMark(
        index = index,
        state = state,
        knownStreak = (m["known_streak"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
        dueDay = (m["due_day"] as? Number)?.toInt() ?: 0,
        queueTotal = (m["queue_total"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
    )
}

/** How many of a deck's cards the server counts as retired
 *  ("known") — the deck screen's progress line. Read off the
 *  server's states, never off local marks. */
fun deckKnownCount(cards: List<Flashcard>): Int = cards.count { it.state == "known" }

/** The study session's entry point: the position (in deck
 *  order) of the first card that is not retired, or null when
 *  every card is known — the deck is then complete, and the
 *  session has nothing to ask. */
fun firstStudyIndex(cards: List<Flashcard>): Int? =
    cards.indices.firstOrNull { cards[it].state != "known" }

/** The study session's advance: the next position after
 *  [current] whose card is not retired, wrapping to the start
 *  of the deck; null when no un-retired card remains. The
 *  session calls this AFTER applying the server's confirmed
 *  mark, so a card just retired is skipped by the same read. */
fun nextStudyIndex(cards: List<Flashcard>, current: Int): Int? {
    if (cards.isEmpty()) return null
    val order = (1 until cards.size).map { (current + it) % cards.size }
    return order.firstOrNull { cards[it].state != "known" }
}

/** What an entitled Expert member owns, counted live from the
 *  catalog payload the app already holds (the app-side twin
 *  of the web unlock page's live-counted welcome, Wave 1):
 *  core vs elective courses, total lessons, hands-on labs.
 *  Null for a free track — the welcome exists only where
 *  something was unlocked. The counts are the payload's own
 *  (course lesson_count, the lab object's presence); nothing
 *  is estimated. */
data class ExpertInventory(
    val coreCourses: Int,
    val electives: Int,
    val lessons: Int,
    val labs: Int,
)

fun expertInventory(track: Track): ExpertInventory? {
    if (track.access != "paid") return null
    return ExpertInventory(
        coreCourses = track.courses.count { !it.elective },
        electives = track.courses.count { it.elective },
        lessons = track.courses.sumOf { it.lessonCount },
        labs = track.courses.count { it.lab != null },
    )
}
