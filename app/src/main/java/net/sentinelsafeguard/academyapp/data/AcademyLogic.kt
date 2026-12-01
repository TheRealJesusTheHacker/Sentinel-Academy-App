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

/** The ONLY playback URL the app builds: the privacy-enhanced
 *  embed host, the validated id, no query, no parameters. Null
 *  for a malformed id — the card then offers no playback at all
 *  rather than a guess. */
fun youtubeEmbedUrl(videoId: String): String? =
    if (youtubeIdWellFormed(videoId)) {
        "https://www.youtube-nocookie.com/embed/$videoId"
    } else {
        null
    }

/** The wrapper document's base URL (1.2.1, Error 153 fix).
 *
 *  YouTube's player refuses a bare WebView load of the embed
 *  URL with Error 153 ("player configuration error"): the
 *  request carries no valid HTTP Referer, because a top-level
 *  loadUrl() has no embedding origin. The fix is the shape
 *  YouTube documents for embeds: a real embedding PAGE whose
 *  origin is the Referer. The pane therefore loads a minimal
 *  local HTML wrapper (see youtubeEmbedHtml) via
 *  loadDataWithBaseURL with THIS base — the Academy site's own
 *  origin, the service the video belongs to.
 *
 *  This value is an ARGUMENT to loadDataWithBaseURL, never a
 *  document the pane fetches: the wrapper HTML contains no
 *  reference to it, no navigation to it is needed or allowed,
 *  and videoNavigationAllowed below is deliberately NOT widened
 *  for it. loadDataWithBaseURL assigns the data document this
 *  origin locally; it performs no network load of the base. */
const val VIDEO_WRAPPER_BASE_URL: String = "https://academy.sentinelsafeguard.net/"

/** The local wrapper document for the player pane (1.2.1).
 *
 *  Exactly one element: an <iframe> whose src is the exact
 *  nocookie embed URL for [videoId], carrying
 *  referrerpolicy="strict-origin-when-cross-origin" so the
 *  iframe's request tells YouTube the embedding origin (the
 *  wrapper's base, VIDEO_WRAPPER_BASE_URL) — that Referer is
 *  what Error 153 was missing. Inline CSS only: no scripts, no
 *  external resources, nothing else loadable.
 *
 *  The id interpolated here has passed youtubeIdWellFormed
 *  (^[A-Za-z0-9_-]{6,20}$): that charset contains no quote,
 *  angle bracket, ampersand or whitespace, so it is
 *  HTML-attribute-safe as-is and cannot break out of the src
 *  attribute or the document. A malformed id returns null —
 *  the pane then offers no playback rather than a guess, the
 *  same rule as youtubeEmbedUrl. */
fun youtubeEmbedHtml(videoId: String): String? {
    val embedUrl = youtubeEmbedUrl(videoId) ?: return null
    return """<!DOCTYPE html><html><head><meta charset="utf-8">""" +
        """<style>html,body{margin:0;padding:0;height:100%;background:#000}""" +
        """iframe{border:0;width:100%;height:100%;display:block}</style></head>""" +
        """<body><iframe src="$embedUrl" """ +
        """referrerpolicy="strict-origin-when-cross-origin" allowfullscreen></iframe>""" +
        """</body></html>"""
}

/** The locked player's navigation law, as a pure rule so the
 *  WebViewClient and the tests share one definition: a
 *  navigation is allowed ONLY to the exact embed URL shape —
 *  https, host www.youtube-nocookie.com, path /embed/<valid id>.
 *  Everything else (watch pages, youtu.be, other hosts, http,
 *  subpaths, query smuggling onto another path) is blocked.
 *
 *  The 1.2.1 wrapper (youtubeEmbedHtml) does NOT widen this
 *  rule, deliberately:
 *  - The wrapper document itself is loaded with
 *    loadDataWithBaseURL — a local data load, not a navigation
 *    to VIDEO_WRAPPER_BASE_URL, so the base origin never needs
 *    to pass this rule and is not added to it (adding it would
 *    let the pane navigate to the real Academy site, a page
 *    this pane must never reach).
 *  - The wrapper's one iframe loads the exact embed URL, which
 *    already passes this rule unchanged if the WebView consults
 *    it for the frame.
 *  So every REMOTE navigation keeps the 1.2.0 law verbatim. */
fun videoNavigationAllowed(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
    if (uri.scheme != "https") return false
    if (uri.host != "www.youtube-nocookie.com") return false
    val path = uri.path ?: return false
    if (!path.startsWith("/embed/")) return false
    return youtubeIdWellFormed(path.removePrefix("/embed/"))
}

/** Catalog/lesson `video` object -> the model. Requires a
 *  well-formed id and a title; series/episode default honestly
 *  (empty series, episode 0 = "no episode number shown"). */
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
