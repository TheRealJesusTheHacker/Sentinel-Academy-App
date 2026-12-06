package net.sentinelsafeguard.academyapp.data

// ---------------------------------------------------------------------------
// Wire models for the Academy App API (contract of record:
// ~/workspace/sentinel-live-deploy/ACADEMY-APP-API-CONTRACT-2026-11-10.md,
// BUILD RECORD 2026-11-10 — all endpoints LIVE in production).
//
// These mirror the server's payloads field for field. Two
// absences are deliberate and load-bearing:
// - LessonPayload.CheckQ / PracticeQ have NO answer and NO explain
//   field — the server strips them and the app never grades
//   client-side; explanations arrive only inside a /api/app/check
//   response AFTER the server grades.
// - Track.access was display-only while every track was free.
//   Since 1.4.0 (Expert paywall) the Expert family carries a
//   real price + per-caller locked state (Track.priceCents /
//   Track.locked) — the server gates the content itself; these
//   fields drive the app's paywall surface, never a local
//   decision about access.
// ---------------------------------------------------------------------------

data class UserInfo(
    val displayName: String,
    val certName: String,
    val email: String,
    val promo: Boolean,
    val registry: Boolean,
    val leaderboard: Boolean,
    val notifyCertAnniversary: Boolean,
)

/** The five account settings the G4 twins carry (SETTINGS-TWINS
 *  2026-11-11): every /api/app/profile|social|notifications
 *  mutation answers with the caller's FRESH set in exactly this
 *  shape, and GET /api/me's user object carries the same five
 *  fields (display_name, cert_name, registry, leaderboard,
 *  notify_cert_anniversary) — so settings render cold from /api/me
 *  and every save is confirmed by the server's own read-back, not
 *  by the values the client sent. */
data class AccountSettings(
    val displayName: String,
    val certName: String,
    val registry: Boolean,
    val leaderboard: Boolean,
    val notifyCertAnniversary: Boolean,
)

/** GET /api/me — the authoritative user/progress object. */
data class Me(
    val user: UserInfo,
    val enrolled: List<String>,
    val imported: Boolean,
    /** Completed lesson ids ("track--course--lesson"). */
    val lessons: Set<String>,
    /** courseId ("track--course") -> (pct, passed). */
    val quizzes: Map<String, QuizBest>,
    /** track slug -> final state. */
    val tracks: Map<String, TrackProgress>,
    /** track slug -> certificate code. */
    val certs: Map<String, String>,
    val certList: List<CertEntry>,
    /** Next incomplete step per enrolled track (additive field,
     *  IMPROVEMENT PROGRAM 2026-12-01). Absent on older servers —
     *  an empty list renders NO resume card, never an error. */
    val resume: List<ResumeItem> = emptyList(),
)

data class QuizBest(val pct: Int, val passed: Boolean)

data class TrackProgress(val finalPassed: Boolean, val finalPct: Int?, val practicePct: Int?)

/** A course/lesson video (IMPROVEMENT PROGRAM 2026-12-01):
 *  the server's overlay names a published YouTube video by id,
 *  and — since 1.3.0 — may also carry first-party stream URLs
 *  (an HLS master playlist and a progressive MP4) served from
 *  sentinelsafeguard.net. The native player prefers the
 *  streams; the YouTube id remains as the external-handoff
 *  fallback (AcademyLogic validates every URL shape). */
data class VideoInfo(
    val id: String,
    val title: String,
    val series: String,
    val episode: Int,
    /** Lesson slug this video is matched to, when the overlay
     *  matched it to one lesson rather than the whole course. */
    val lesson: String?,
    /** HLS master playlist URL on our own host (1.3.0), or
     *  null when the overlay carries none or it failed
     *  validation — never an off-host or non-https value. */
    val streamUrl: String? = null,
    /** Progressive MP4 URL on our own host (1.3.0), same
     *  validation rule as [streamUrl]. */
    val streamMp4Url: String? = null,
)

/** One hands-on lab step: the instruction ([t]) and the line
 *  that tells the learner how they know it worked ([verify]).
 *  Lab content arrives from the server (English for expert-es —
 *  recorded in the program record; the app never translates
 *  server content itself). */
data class LabStep(val t: String, val verify: String)

/** A hands-on lab (IMPROVEMENT PROGRAM 2026-12-01): the FULL
 *  object rides on the catalog course; completion is a separate
 *  server fact ([Course.labDone] in the authenticated overlay),
 *  never a local checkbox state. */
data class LabInfo(
    val id: String,
    val title: String,
    val intro: String,
    val minutes: Int,
    val steps: List<LabStep>,
    val stepCount: Int,
)

/** One "continue learning" entry from /api/me's `resume`
 *  (IMPROVEMENT PROGRAM 2026-12-01): the next incomplete step
 *  per enrolled track. [kind] is the server's vocabulary —
 *  "lesson" | "quiz" | "final" today; unknown kinds degrade to
 *  opening the track road, never to a dead tap. */
data class ResumeItem(
    val track: String,
    val course: String,
    val lesson: String?,
    val title: String,
    val kind: String,
)

data class CertEntry(
    val code: String,
    val track: String,
    /** Display string as issued (e.g. "November 10, 2026") — shown as given. */
    val issued: String,
    val status: String,
)

data class Catalog(
    val tracks: List<Track>,
    /** True when the response carried the session overlay
     *  (enrolled/state/done). Anonymous catalogs have none. */
    val hasOverlay: Boolean,
)

data class Track(
    val slug: String,
    val lang: String,
    val name: String,
    val short: String,
    val kicker: String,
    val pitch: String,
    val pitchLong: String,
    val certName: String,
    /** Access label from the server: "free" or "paid" (Expert
     *  family). Display + routing only — the server enforces. */
    val access: String,
    /** One-time price in cents for a paid track, from the
     *  server payload; null on free tracks and on servers that
     *  predate the paywall. Never invented locally. */
    val priceCents: Int? = null,
    /** True when THIS caller may not open the track's content
     *  (server-computed: promo, paid and grandfathered callers
     *  get false). Absent on free tracks = false. */
    val locked: Boolean = false,
    val enrolled: Boolean?,
    val final: FinalInfo?,
    val courses: List<Course>,
)

data class FinalInfo(val bankQuestions: Int, val draw: Int, val minutes: Int, val passPct: Int)

data class Course(
    val slug: String,
    val title: String,
    val tagline: String,
    val summary: String,
    val certLabel: String,
    val difficulty: String,
    val estMinutes: Int,
    val elective: Boolean,
    val lessonCount: Int,
    val quiz: QuizInfo?,
    /** "complete" | "open" | "locked" with session; null anonymous. */
    val state: String?,
    val modules: List<Module>,
    /** Course video overlay (additive; null when the course has
     *  no published video or the server predates the overlay). */
    val video: VideoInfo? = null,
    /** Full lab object (additive; null when the course has no
     *  lab). */
    val lab: LabInfo? = null,
    /** Server-confirmed lab completion, authenticated overlay
     *  only; null anonymous (unknown, not "not done"). */
    val labDone: Boolean? = null,
)

data class QuizInfo(val draw: Int, val passPct: Int, val pool: Int)

data class Module(val title: String, val lessons: List<LessonRef>)

data class LessonRef(
    val slug: String,
    val id: String,
    val title: String,
    val minutes: Int,
    val done: Boolean?,
    /** True when the server says this lesson carries a
     *  listen-mode audio narration (Wave 6, 2026-12-06).
     *  Additive and caller-gated server-side: the flag rides
     *  the catalog only for callers entitled to hear it (or
     *  for non-Expert tracks), and the lesson payload's own
     *  `audio` object is the authority — this flag never
     *  becomes a URL. Absent on older servers = false. */
    val hasAudio: Boolean = false,
)

/** A lesson's listen-mode audio (Wave 6): the narration MP3
 *  on our own host + its length in seconds, as the lesson
 *  payload's `audio` object carries them. The URL survived
 *  the same parse-time trust rule as video streams
 *  (streamUrlAllowed — https on exactly sentinelsafeguard.net)
 *  before it could land here. [seconds] is the server's
 *  indexed length; 0 = the server stated none, and the player
 *  then reads the length from the stream itself. */
data class AudioInfo(
    val url: String,
    val seconds: Int,
)

/** GET /api/app/lesson — one lesson, blocks verbatim, check and
 *  practice WITHOUT answer/explain (stripped server-side). */
data class LessonPayload(
    val id: String,
    val track: String,
    val lang: String,
    val courseSlug: String,
    val courseTitle: String,
    val moduleTitle: String?,
    val title: String,
    val intro: String,
    val minutes: Int,
    val blocks: List<Block>,
    val check: CheckQ,
    val practice: List<CheckQ>,
    val prev: LessonNav?,
    val next: LessonNav?,
    val done: Boolean,
    /** Lesson-matched (or course) video, when the payload
     *  carries one (additive, IMPROVEMENT PROGRAM 2026-12-01). */
    val video: VideoInfo? = null,
    /** Listen-mode audio for this lesson, when the payload
     *  carries it (additive, Wave 6 2026-12-06). The payload
     *  is built only after the server's entitlement gate, so
     *  an Expert lesson a caller may not open never reaches
     *  this model at all — there is no locked-audio state to
     *  render, exactly as with the video overlay. */
    val audio: AudioInfo? = null,
)

data class LessonNav(val course: String, val lesson: String)

/** A question as the app may see it: stem + choices, nothing else. */
data class CheckQ(val q: String, val choices: List<String>)

sealed class Block {
    data class Paragraph(val x: String) : Block()
    data class Heading(val x: String) : Block()
    data class BulletList(val items: List<String>) : Block()
    data class Steps(val items: List<String>) : Block()
    /** kind ∈ "tip" | "key" | "warn" (server vocabulary). */
    data class Callout(val kind: String, val x: String) : Block()
    data class Exercise(val x: String, val items: List<String>) : Block()
    /** A block type this build does not know. The contract
     *  enumerates exactly six types; an unknown one renders as
     *  nothing rather than crashing the lesson (forward-compat
     *  posture, never silently misrendered as a paragraph). */
    data class Unknown(val t: String) : Block()
}

/** POST /api/app/check result. explain is present only when the
 *  server revealed it (on a correct answer). */
data class CheckResult(val correct: Boolean, val explain: String?)

/** POST /api/paper — a sampled, answer-free exam paper. */
data class Paper(
    val paper: String,
    val code: String,
    val kind: String,
    val track: String,
    val course: String?,
    val mode: String?,
    val attemptNo: Int,
    val total: Int,
    val limitSeconds: Int,
    val expiresAt: Long,
    val questions: List<CheckQ>,
)

/** POST /api/score result — every terminal outcome is data, not
 *  an error (contract §4.4): late, invalidated, auto_note, flags. */
data class ScoreResult(
    val scored: Boolean,
    val late: Boolean = false,
    val message: String? = null,
    val score: Int = 0,
    val total: Int = 0,
    val pct: Int = 0,
    val passed: Boolean = false,
    val passPct: Int = 0,
    val flags: List<String> = emptyList(),
    val mode: String? = null,
    val kind: String? = null,
    val invalidated: Boolean = false,
    val autoNote: String? = null,
    /** Pass token for /api/issue (final exam pass only). */
    val token: String? = null,
    val review: List<ReviewItem> = emptyList(),
    val breakdown: List<DomainBreakdown> = emptyList(),
    val missed: List<MissedNote> = emptyList(),
)

data class ReviewItem(val correct: Boolean, val answer: Int, val explain: String?)
data class DomainBreakdown(val domain: String, val label: String, val correct: Int, val total: Int, val pct: Int)
data class MissedNote(val domain: String, val label: String, val note: String)

/** POST /api/issue result. */
data class IssueResult(val code: String, val url: String, val status: String)

/** GET /api/app/streaks — exactly these four fields (contract §5.2). */
data class Streaks(
    val current: Int,
    val longest: Int,
    val lessonsThisWeek: Int,
    val weeklyGoal: Int,
)

/** GET /api/status — final-exam cooldown display. */
data class ExamStatus(val attempts: Int, val cooldownSeconds: Int)

/** GET /api/app/verify — found carries the public record only;
 *  not-found and malformed are the identical shape server-side.
 *  [lookupError] (audit 2026-11-11) separates "no lookup
 *  happened" from "lookup happened, nothing matched": the twin
 *  answers 429 {"error": "rate limited — slow down"} when the
 *  shared budget is spent, BEFORE any lookup, and a transport
 *  failure likewise performs none. Presenting either as
 *  "no certificate matches" would be a false statement, so the
 *  UI renders them as their own states: "rate" | "net". */
data class VerifyResult(
    val found: Boolean,
    val name: String? = null,
    val track: String? = null,
    val trackName: String? = null,
    val certificate: String? = null,
    val issued: String? = null,
    val status: String,
    val valid: Boolean,
    val lookupError: String? = null,
)

// ---------------------------------------------------------------------------
// Glossary flashcards (Wave 6, surfaced in the app in 1.6.0).
//
// The decks are the server's: each course's glossary, in the
// server's order, with the caller's per-card state merged in
// (flashcard_state server-side). The rules live server-side
// too — mark a card still-learning and it is due again
// tomorrow; mark it known twice in a row and it retires. The
// app renders the state the server sends and reports the
// learner's verdicts; it never computes due-ness, streaks or
// retirement itself. Card [state] vocabulary is the server's:
// "new" | "learning" | "known".
// ---------------------------------------------------------------------------

data class Flashcard(
    val index: Int,
    val term: String,
    val def: String,
    val state: String,
    val knownStreak: Int,
    val dueDay: Int,
)

/** GET /api/app/flashcards?track=&course= — one course deck. */
data class FlashcardDeck(
    val track: String,
    val trackName: String,
    val course: String,
    val courseTitle: String,
    val cards: List<Flashcard>,
    val total: Int,
)

/** One due card in the daily review queue, with the course it
 *  belongs to (the queue spans courses). */
data class FlashcardQueueItem(
    val track: String,
    val trackName: String,
    val course: String,
    val courseTitle: String,
    val index: Int,
    val term: String,
    val def: String,
)

/** GET /api/app/flashcards/queue — today's due cards. */
data class FlashcardQueue(
    val items: List<FlashcardQueueItem>,
    val total: Int,
    /** The server's day index (UTC days) — display-free
     *  bookkeeping; the app never derives due-ness from it. */
    val day: Int,
)

/** POST /api/app/flashcards/mark — the server's confirmed new
 *  state for the marked card, plus the caller's queue total
 *  after the mark. The UI applies exactly this, never a local
 *  guess at the same rule. */
data class FlashcardMark(
    val index: Int,
    val state: String,
    val knownStreak: Int,
    val dueDay: Int,
    val queueTotal: Int,
)
