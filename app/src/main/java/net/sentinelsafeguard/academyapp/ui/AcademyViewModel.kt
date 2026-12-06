package net.sentinelsafeguard.academyapp.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.sentinelsafeguard.academyapp.data.AcademyApi
import net.sentinelsafeguard.academyapp.data.AccountSettings
import net.sentinelsafeguard.academyapp.data.ApiResult
import net.sentinelsafeguard.academyapp.data.Catalog
import net.sentinelsafeguard.academyapp.data.CatalogCache
import net.sentinelsafeguard.academyapp.data.CheckResult
import net.sentinelsafeguard.academyapp.data.FlashcardDeck
import net.sentinelsafeguard.academyapp.data.FlashcardMark
import net.sentinelsafeguard.academyapp.data.FlashcardQueue
import net.sentinelsafeguard.academyapp.data.IssueResult
import net.sentinelsafeguard.academyapp.data.LessonPayload
import net.sentinelsafeguard.academyapp.data.Me
import net.sentinelsafeguard.academyapp.data.Paper
import net.sentinelsafeguard.academyapp.data.ScoreResult
import net.sentinelsafeguard.academyapp.data.AppStore
import net.sentinelsafeguard.academyapp.data.Streaks
import net.sentinelsafeguard.academyapp.data.VerifyResult
import net.sentinelsafeguard.academyapp.data.isPaywallRefusal
import net.sentinelsafeguard.academyapp.data.relockRequired
import net.sentinelsafeguard.academyapp.data.sessionExpired
import net.sentinelsafeguard.academyapp.data.withSettings

// ---------------------------------------------------------------------------
// AcademyViewModel — the app's state and every server round trip.
//
// Session law (contract §1.2/§1.3): the token is a server sessions
// row with a fixed 7-day TTL and NO sliding renewal. The app
// stores it in the AppStore, checks the stored expiry up front,
// and treats any 401 from an authenticated call as expiry: the
// session is cleared locally and the learner lands on the sign-in
// screen with an honest notice — never a dead screen, never a
// silent retry loop.
//
// Grading law (§3.3/§4.4/§4.5): the app never grades. Lesson
// checks and practice go to /api/app/check; papers to /api/score.
// Terminal exam outcomes (late, invalidated, cooldown) are data
// the UI presents, not errors it hides.
// ---------------------------------------------------------------------------

enum class AppPhase { BOOT, LOCKED, AUTH, PENDING_CONFIRM, MAIN, PREVIEW }

class AcademyViewModel(
    val store: AppStore,
    catalogCacheDir: java.io.File,
    userAgent: String,
) {

    /** Main-thread scope standing in for viewModelScope (the
     *  desktop port's seam): same dispatcher, same lifetime —
     *  the platform holder cancels it via [close] when the
     *  platform view-model is cleared. */
    private val vmScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun close() {
        vmScope.cancel()
    }

    /** The anonymous catalog's validator cache (CATALOG-ETAG
     *  2026-11-11): public content only, integrity-pinned by its
     *  SHA-256 ETag. It is deliberately NOT session-scoped — it
     *  holds no account data, so it survives sign-out and speeds
     *  the next launch's auth backdrop; the per-user overlay
     *  catalog is never written to it. */
    /** The offline lesson cache (1.5.0): fetched lesson bodies,
     *  stored beside the catalog cache, served only when a fetch
     *  produced no answer at all (see LessonCache). Unlike the
     *  catalog cache this one DOES hold per-account content —
     *  the lessons this account fetched — which is exactly why
     *  the entitlement purge below exists. */
    private val lessonCache = net.sentinelsafeguard.academyapp.data.LessonCache(
        java.io.File(catalogCacheDir.parentFile ?: catalogCacheDir, "lesson_cache"),
    )

    private val api = AcademyApi(
        store,
        CatalogCache(catalogCacheDir),
        userAgent = userAgent,
        lessonCache = lessonCache,
    )

    /** Entitlement-loss purge (offline downloads, 1.5.0): when
     *  an AUTHENTICATED catalog (the session overlay shape —
     *  anonymous catalogs never trigger this) reports a track
     *  locked for this account, that track's offline copies are
     *  DELETED: cached lessons here, downloaded videos through
     *  the platform seam (the Media3 engine is Android-only;
     *  the desktop seam is a no-op — desktop keeps no downloads).
     *  Free tracks are never locked, so their downloads are
     *  never purged. Runs on every authenticated refresh, so a
     *  lapsed entitlement bites at the first refresh that can
     *  see it, exactly as the server's own gates do. */
    private fun purgeLockedOfflineContent(catalog: Catalog) {
        if (!catalog.hasOverlay) return
        val lockedTracks = catalog.tracks.filter { it.locked }.map { it.slug }.toSet()
        if (lockedTracks.isEmpty()) return
        for (track in lockedTracks) lessonCache.deleteForTrack(track)
        platformPurgeLockedDownloads(lockedTracks)
    }

    var phase by mutableStateOf(AppPhase.BOOT)
        private set

    var busy by mutableStateOf(false)
        private set

    /** One-line notice shown on the auth screen (e.g. session
     *  expired). Resource-key-free: set from string resources via
     *  the UI layer's pending-notice handshake below. */
    var authNotice by mutableStateOf<AuthNotice?>(null)

    enum class AuthNotice { SESSION_EXPIRED, SIGNED_OUT }

    var authError by mutableStateOf<String?>(null)
    var me by mutableStateOf<Me?>(null)
        private set
    var catalog by mutableStateOf<Catalog?>(null)
        private set
    var streaks by mutableStateOf<Streaks?>(null)
        private set
    var homeError by mutableStateOf<String?>(null)
        private set

    /** True when the last catalog fetch failed (audit 2026-11-11):
     *  the catalog legs used to fail silently, which left Home
     *  claiming "not enrolled in a track yet" and Tracks/Road
     *  spinning forever on a dead connection. Screens render an
     *  honest error + retry from this flag instead. */
    var catalogFailed by mutableStateOf(false)
        private set

    /** Set when a certificate is freshly issued; the certificates
     *  screen celebrates (confetti rule: post-issue surface only)
     *  and clears it. */
    var celebrateCode by mutableStateOf<String?>(null)

    init {
        boot()
    }

    private fun nowSec(): Long = System.currentTimeMillis() / 1000

    fun boot() {
        val token = store.sessionToken()
        if (token == null) {
            phase = AppPhase.AUTH
            // The anonymous catalog is public — load it so the
            // auth screen's backdrop of tracks is real data.
            loadCatalog()
            return
        }
        if (sessionExpired(store.sessionExpiresAt(), nowSec())) {
            store.clearSession()
            authNotice = AuthNotice.SESSION_EXPIRED
            phase = AppPhase.AUTH
            loadCatalog()
            return
        }
        // A stored session exists: the app lock (when a PIN is
        // set) guards it before anything account-shaped renders.
        phase = if (store.hasPin()) AppPhase.LOCKED else AppPhase.MAIN
        refreshAll()
    }

    fun unlock() {
        if (phase == AppPhase.LOCKED) phase = AppPhase.MAIN
    }

    /** True when a session token is stored (and not past its
     *  fixed expiry — boot() has already taken the re-login path
     *  for an expired one). The anonymous surfaces (preview,
     *  first-lesson reads) key off this, never off `me`, which
     *  loads asynchronously. */
    fun isSignedIn(): Boolean = store.sessionToken() != null

    /** Guest browsing (funnel workstream, 2026-12-01): from the
     *  auth screen into the catalog/road with the anonymous
     *  overlay — the first lesson of each course opens, every
     *  other gated surface prompts sign-in instead of failing. */
    fun enterPreview() {
        if (phase == AppPhase.AUTH) {
            phase = AppPhase.PREVIEW
            if (catalog == null) loadCatalog()
        }
    }

    /** Leave guest browsing back to the sign-in screen (the
     *  preview's sign-in CTA and every "sign in to continue"
     *  prompt land here). Any lesson left open is dropped so the
     *  auth screen never sits on stale preview state. */
    fun exitPreviewToAuth() {
        lesson = null; lessonError = null
        phase = AppPhase.AUTH
    }

    /** When the app last went to the background (wall clock,
     *  in-memory only — 1.3.0 warm-return grace). Set by
     *  [noteBackgrounded], consumed by [relockIfArmed]. Never
     *  persisted: a process death forgets it, and a cold start
     *  locks exactly as before. */
    private var backgroundedAtMs: Long? = null

    /** Re-lock on return from background (activity ON_STOP calls
     *  this): only when a PIN exists AND a session is stored —
     *  the lock protects the session, nothing else. Since 1.3.0
     *  a warm return inside the grace window (see
     *  [relockRequired]) skips the unlock demand; a live exam
     *  paper is excepted and re-locks immediately, as before. */
    fun relockIfArmed() {
        if (phase != AppPhase.MAIN || !store.hasPin() || store.sessionToken() == null) {
            backgroundedAtMs = null
            return
        }
        val examActive = paper != null && scoreResult == null
        val required = relockRequired(
            backgroundedAtMs,
            System.currentTimeMillis(),
            examActive,
        )
        backgroundedAtMs = null
        if (required) phase = AppPhase.LOCKED
    }

    private fun loadCatalog() {
        vmScope.launch {
            when (val r = api.catalog()) {
                is ApiResult.Ok -> {
                    catalog = r.value
                    catalogFailed = false
                    purgeLockedOfflineContent(r.value)
                }
                is ApiResult.Err -> catalogFailed = true
            }
        }
    }

    fun refreshAll() {
        vmScope.launch {
            busy = true
            when (val r = api.me()) {
                is ApiResult.Ok -> {
                    me = r.value
                    homeError = null
                }
                is ApiResult.Err -> {
                    if (r.status == 401) return@launch expireSession()
                    // A transport failure carries no server
                    // message; surface the network sentinel rather
                    // than failing invisibly (audit 2026-11-11).
                    homeError = r.serverMessage ?: NETWORK_ERROR
                }
            }
            when (val r = api.catalog()) {
                is ApiResult.Ok -> {
                    catalog = r.value
                    catalogFailed = false
                    purgeLockedOfflineContent(r.value)
                }
                is ApiResult.Err -> catalogFailed = true
            }
            (api.streaks() as? ApiResult.Ok)?.let { streaks = it.value }
            busy = false
        }
    }

    /** Session-scoped state must not outlive the session (audit
     *  2026-11-11): a pending celebration, a verify result, an
     *  unclaimed issue, a live paper or the previous account's
     *  overlay catalog leaking into the NEXT account's session on
     *  the same process would show one learner another's state. */
    private fun clearSessionScopedState() {
        celebrateCode = null
        clearVerify()
        clearIssue()
        clearExam()
        clearFlashcardState()
        cooldownSeconds = 0
        homeError = null
        catalogFailed = false
        catalog = null
        // A save that met a 401 returns early into expireSession
        // and never reaches its own reset; without this line the
        // flag stayed set for the life of the process and every
        // settings save was dead after the next sign-in (DELTA
        // AUDIT 2026-11-11, finding DA-1). This function is the
        // one choke point both expiry and sign-out pass through.
        settingsBusy = false
    }

    private fun expireSession() {
        store.clearSession()
        me = null
        streaks = null
        clearSessionScopedState()
        authNotice = AuthNotice.SESSION_EXPIRED
        phase = AppPhase.AUTH
        busy = false
        loadCatalog()
    }

    // ---------------- Auth ----------------

    fun login(email: String, password: String) {
        vmScope.launch {
            busy = true; authError = null
            when (val r = api.login(email.trim(), password)) {
                is ApiResult.Ok -> {
                    val s = r.value
                    if (s.pendingConfirmation || s.token == null) {
                        phase = AppPhase.PENDING_CONFIRM
                    } else {
                        store.saveSession(s.token, s.expiresAt)
                        authNotice = null
                        phase = AppPhase.MAIN
                        refreshAll()
                    }
                }
                is ApiResult.Err -> authError = r.serverMessage ?: NETWORK_ERROR
            }
            busy = false
        }
    }

    fun signup(email: String, password: String, displayName: String, track: String, promo: String?) {
        vmScope.launch {
            busy = true; authError = null
            when (val r = api.signup(email.trim(), password, displayName.trim(), track, promo)) {
                is ApiResult.Ok -> {
                    val s = r.value
                    if (r.status == 202 || s.pendingConfirmation || s.token == null) {
                        // Armed email-confirmation mode: success
                        // and duplicate answer identically (202, no
                        // token) — the app says "check your email"
                        // and claims nothing more.
                        phase = AppPhase.PENDING_CONFIRM
                    } else {
                        store.saveSession(s.token, s.expiresAt)
                        authNotice = null
                        phase = AppPhase.MAIN
                        refreshAll()
                    }
                }
                is ApiResult.Err -> authError = when (r.reason) {
                    "password_short" -> PASSWORD_SHORT
                    "password_long" -> PASSWORD_LONG
                    "duplicate_email" -> DUPLICATE_EMAIL
                    else -> r.serverMessage ?: NETWORK_ERROR
                }
            }
            busy = false
        }
    }

    fun backToAuth() {
        phase = AppPhase.AUTH
        authError = null
    }

    fun logout() {
        vmScope.launch {
            busy = true
            // Server revokes ONLY this token; the local copy goes
            // regardless of the round trip's outcome.
            runCatching { api.logout() }
            store.clearSession()
            me = null; streaks = null
            clearSessionScopedState()
            authNotice = AuthNotice.SIGNED_OUT
            phase = AppPhase.AUTH
            busy = false
            loadCatalog()
        }
    }

    // ---------------- Catalog actions ----------------

    var actionMessage by mutableStateOf<String?>(null)

    fun enroll(track: String) {
        vmScope.launch {
            busy = true
            when (val r = api.enroll(track)) {
                is ApiResult.Ok -> { actionMessage = null; refreshAll() }
                is ApiResult.Err -> {
                    if (r.status == 401) return@launch expireSession()
                    actionMessage = r.serverMessage ?: NETWORK_ERROR
                }
            }
            busy = false
        }
    }

    fun applyPromo(code: String, onResult: (Boolean, String?) -> Unit) {
        vmScope.launch {
            when (val r = api.promo(code.trim())) {
                is ApiResult.Ok -> { refreshAll(); onResult(true, null) }
                is ApiResult.Err -> {
                    if (r.status == 401) return@launch expireSession()
                    onResult(false, r.serverMessage)
                }
            }
        }
    }

    // ---------------- Account settings (G4 twins) ----------------

    var settingsBusy by mutableStateOf(false)
        private set

    /** A confirmed mutation carries the caller's FRESH settings;
     *  fold them into `me` so every surface renders the server's
     *  read-back (a stripped name shows stripped), not the values
     *  the app sent. */
    private fun applySettings(s: AccountSettings) {
        val m = me ?: return
        me = m.copy(user = m.user.withSettings(s))
    }

    private fun settingsCall(
        block: suspend () -> ApiResult<AccountSettings>,
        onResult: (Boolean, String?) -> Unit,
    ) {
        vmScope.launch {
            settingsBusy = true
            when (val r = block()) {
                is ApiResult.Ok -> { applySettings(r.value); onResult(true, null) }
                is ApiResult.Err -> {
                    if (r.status == 401) return@launch expireSession()
                    // The server's own words, verbatim — including
                    // a transport failure's null, which the UI
                    // maps to the network sentence; never silence.
                    onResult(false, r.serverMessage ?: NETWORK_ERROR)
                }
            }
            settingsBusy = false
        }
    }

    fun saveProfile(displayName: String, certName: String, onResult: (Boolean, String?) -> Unit) =
        settingsCall({ api.updateProfile(displayName, certName) }, onResult)

    fun saveSocial(registry: Boolean, leaderboard: Boolean, onResult: (Boolean, String?) -> Unit) =
        settingsCall({ api.updateSocial(registry, leaderboard) }, onResult)

    fun saveNotifications(certAnniversary: Boolean, onResult: (Boolean, String?) -> Unit) =
        settingsCall({ api.updateNotifications(certAnniversary) }, onResult)

    /** Password change (SETTINGS-TWINS §4): refusals carry the web
     *  flow's exact messages — surfaced verbatim through
     *  [onResult]'s message. On success the server has signed out
     *  every OTHER session; this device's token survives by
     *  design, so nothing local changes — the UI's success copy
     *  states that plainly. */
    fun changePassword(current: String, new: String, onResult: (Boolean, String?) -> Unit) {
        vmScope.launch {
            settingsBusy = true
            when (val r = api.changePassword(current, new)) {
                // The parse reads the body's own "ok" flag: a 200
                // that does not confirm the change is NOT a
                // success and must never wear the success copy
                // (DELTA AUDIT 2026-11-11, finding DA-4).
                is ApiResult.Ok ->
                    if (r.value) onResult(true, null) else onResult(false, PASSWORD_NOT_CONFIRMED)
                is ApiResult.Err -> {
                    if (r.status == 401) return@launch expireSession()
                    onResult(false, r.serverMessage ?: NETWORK_ERROR)
                }
            }
            settingsBusy = false
        }
    }

    // ---------------- Expert paywall (1.4.0) ----------------

    /** Set when a gated call answers with the server's paywall
     *  refusal: AppRoot observes it, routes to the paywall
     *  surface for that track, and clears it. A paywall refusal
     *  is never rendered as a raw error or left as a dead end. */
    var paywallSignal by mutableStateOf<String?>(null)
        private set

    fun clearPaywallSignal() {
        paywallSignal = null
    }

    private fun isPaywall(r: ApiResult.Err): Boolean =
        isPaywallRefusal(
            r.status,
            r.body?.optString("error")?.takeIf { it.isNotBlank() },
        )

    // ---------------- Lesson ----------------

    var lesson by mutableStateOf<LessonPayload?>(null)
        private set
    var lessonError by mutableStateOf<String?>(null)
        private set
    var lessonLoading by mutableStateOf(false)
        private set

    fun openLesson(track: String, course: String, lessonSlug: String) {
        vmScope.launch {
            lessonLoading = true; lessonError = null; lesson = null
            when (val r = api.lesson(track, course, lessonSlug)) {
                is ApiResult.Ok -> lesson = r.value
                is ApiResult.Err -> {
                    if (isPaywall(r)) {
                        paywallSignal = track
                    } else if (r.status == 401 || r.status == 403) {
                        if (isSignedIn()) return@launch expireSession()
                        // Anonymous and not the course's first
                        // lesson: the server's gate is the
                        // sign-in gate, stated as itself — not
                        // an expired session (there is none) and
                        // not a network failure.
                        lessonError = SIGNIN_REQUIRED
                    } else {
                        lessonError = r.serverMessage ?: NETWORK_ERROR
                    }
                }
            }
            lessonLoading = false
        }
    }

    /** Grade via the server. onResult receives the CheckResult;
     *  a correct lesson check has already recorded completion
     *  server-side — the app then refreshes /api/me. An anonymous
     *  submit is refused by the server (checks require an
     *  account): onSignInRequired fires so the lesson renders
     *  the sign-in prompt — the refusal is never dressed as a
     *  network error or a wrong answer. */
    fun submitCheck(
        practiceIndex: Int?,
        answer: Int,
        onResult: (CheckResult?) -> Unit,
        onSignInRequired: () -> Unit = {},
    ) {
        val l = lesson ?: return onResult(null)
        vmScope.launch {
            when (val r = api.check(l.track, l.courseSlug, lSlugOf(l), answer, practiceIndex)) {
                is ApiResult.Ok -> {
                    if (practiceIndex == null && r.value.correct) refreshAll()
                    onResult(r.value)
                }
                is ApiResult.Err -> {
                    if (isPaywall(r)) {
                        paywallSignal = l.track
                        onResult(null)
                    } else if (r.status == 401 || r.status == 403) {
                        if (isSignedIn()) {
                            expireSession()
                            onResult(null)
                        } else {
                            onSignInRequired()
                        }
                    } else {
                        onResult(null)
                    }
                }
            }
        }
    }

    // ---------------- Labs (2026-12-01) ----------------

    var labBusy by mutableStateOf(false)
        private set

    /** Record a lab completion from the learner's attestation.
     *  Success applies ONLY on the server's confirmed done flag
     *  (the API parse requires ok+done); the catalog then
     *  refreshes so the road/lab surfaces render the server's
     *  lab_done, not a local claim. Anonymous completion is
     *  refused server-side and surfaces as the sign-in prompt. */
    fun completeLab(track: String, course: String, onResult: (Boolean, String?) -> Unit) {
        vmScope.launch {
            labBusy = true
            when (val r = api.labComplete(track, course)) {
                is ApiResult.Ok -> {
                    if (r.value) {
                        refreshAll()
                        onResult(true, null)
                    } else {
                        onResult(false, LAB_NOT_CONFIRMED)
                    }
                }
                is ApiResult.Err -> {
                    if (isPaywall(r)) {
                        paywallSignal = track
                        onResult(false, null)
                    } else if (r.status == 401 || r.status == 403) {
                        if (isSignedIn()) return@launch expireSession()
                        onResult(false, SIGNIN_REQUIRED)
                    } else {
                        onResult(false, r.serverMessage ?: NETWORK_ERROR)
                    }
                }
            }
            labBusy = false
        }
    }

    private fun lSlugOf(l: LessonPayload): String = l.id.substringAfterLast("--")

    // ---------------- Flashcards (Wave 6, app 1.6.0) ----------------

    /** The daily review queue, loaded for the Home card's due
     *  count and the queue study session. Null until the first
     *  load lands; the surfaces render "not loaded" as absence,
     *  never as a zero they invented. */
    var flashcardQueue by mutableStateOf<FlashcardQueue?>(null)
        private set
    var flashcardQueueError by mutableStateOf<String?>(null)
        private set

    /** The open deck (one course), with its load state. The
     *  deck screen owns the study session; this holds the
     *  server's deck and applies confirmed marks to it. */
    var flashcardDeck by mutableStateOf<FlashcardDeck?>(null)
        private set
    var flashcardDeckLoading by mutableStateOf(false)
        private set
    var flashcardDeckError by mutableStateOf<String?>(null)
        private set
    var flashcardMarkBusy by mutableStateOf(false)
        private set

    fun loadFlashcardQueue() {
        if (!isSignedIn()) return
        vmScope.launch {
            when (val r = api.flashcardQueue()) {
                is ApiResult.Ok -> {
                    flashcardQueue = r.value
                    flashcardQueueError = null
                }
                is ApiResult.Err -> {
                    if (r.status == 401) return@launch expireSession()
                    flashcardQueueError = r.serverMessage ?: NETWORK_ERROR
                }
            }
        }
    }

    fun openFlashcardDeck(track: String, course: String) {
        vmScope.launch {
            flashcardDeckLoading = true
            flashcardDeckError = null
            flashcardDeck = null
            when (val r = api.flashcards(track, course)) {
                is ApiResult.Ok -> flashcardDeck = r.value
                is ApiResult.Err -> {
                    if (isPaywall(r)) {
                        paywallSignal = track
                    } else if (r.status == 401) {
                        return@launch expireSession()
                    } else {
                        flashcardDeckError = r.serverMessage ?: NETWORK_ERROR
                    }
                }
            }
            flashcardDeckLoading = false
        }
    }

    /** Record one verdict. On success the CONFIRMED mark is
     *  folded into the open deck (when it is this card's deck)
     *  and into the queue total, and handed to the caller so
     *  the session can advance on the server's word — never on
     *  a local prediction of the streak/retirement rule. A
     *  failure hands back null and changes nothing on screen
     *  beyond the caller's error line. */
    fun markFlashcard(
        track: String,
        course: String,
        index: Int,
        known: Boolean,
        onResult: (FlashcardMark?) -> Unit,
    ) {
        vmScope.launch {
            flashcardMarkBusy = true
            when (val r = api.flashcardMark(track, course, index, known)) {
                is ApiResult.Ok -> {
                    val mark = r.value
                    flashcardDeck?.let { deck ->
                        if (deck.track == track && deck.course == course) {
                            flashcardDeck = deck.copy(
                                cards = deck.cards.map { card ->
                                    if (card.index == mark.index) {
                                        card.copy(
                                            state = mark.state,
                                            knownStreak = mark.knownStreak,
                                            dueDay = mark.dueDay,
                                        )
                                    } else {
                                        card
                                    }
                                },
                            )
                        }
                    }
                    flashcardQueue?.let { q ->
                        flashcardQueue = q.copy(total = mark.queueTotal)
                    }
                    onResult(mark)
                }
                is ApiResult.Err -> {
                    if (isPaywall(r)) {
                        paywallSignal = track
                    } else if (r.status == 401) {
                        expireSession()
                    }
                    onResult(null)
                }
            }
            flashcardMarkBusy = false
        }
    }

    private fun clearFlashcardState() {
        flashcardQueue = null
        flashcardQueueError = null
        flashcardDeck = null
        flashcardDeckError = null
        flashcardDeckLoading = false
        flashcardMarkBusy = false
    }

    // ---------------- Exams ----------------

    var paper by mutableStateOf<Paper?>(null)
        private set
    var paperStartedAtMs by mutableStateOf(0L)
        private set
    var examError by mutableStateOf<String?>(null)
        private set
    var scoreResult by mutableStateOf<ScoreResult?>(null)
        private set
    var examBlurs by mutableStateOf(0)
        private set
    var cooldownSeconds by mutableStateOf(0)
        private set

    /** The scored paper and the answers submitted with it,
     *  retained so the result screen can render the full quiz
     *  review (question text, your answer, the correct answer —
     *  audit 2026-11-11, capability gap: the payloads always
     *  carried everything needed; the app threw the paper away
     *  at score time). The server's review still reveals the
     *  correct positions only AFTER grading; nothing here grades
     *  or pre-reveals. Cleared with the exam. */
    var reviewPaper by mutableStateOf<Paper?>(null)
        private set
    var reviewAnswers by mutableStateOf<List<Int>>(emptyList())
        private set

    fun startExam(track: String, kind: String, course: String?, mode: String?) {
        vmScope.launch {
            busy = true; examError = null; scoreResult = null
            reviewPaper = null; reviewAnswers = emptyList()
            when (val r = api.paper(track, kind, course, mode)) {
                is ApiResult.Ok -> {
                    paper = r.value
                    paperStartedAtMs = System.currentTimeMillis()
                    examBlurs = 0
                }
                is ApiResult.Err -> {
                    if (isPaywall(r)) {
                        paywallSignal = track
                    } else if (r.status == 401) {
                        return@launch expireSession()
                    } else {
                        examError = r.serverMessage ?: NETWORK_ERROR
                        if (kind == "final") refreshCooldown(track)
                    }
                }
            }
            busy = false
        }
    }

    fun refreshCooldown(track: String) {
        vmScope.launch {
            (api.status(track) as? ApiResult.Ok)?.let { cooldownSeconds = it.value.cooldownSeconds }
        }
    }

    /** The honest blurs count: every time the app leaves the
     *  foreground during a live paper, the count rises by one and
     *  is submitted as-is (contract §4.4 — the app sends it
     *  honestly; the server decides what it means). Also stamps
     *  the warm-return grace clock (1.3.0): the stamp is taken
     *  on EVERY backgrounding, paper or not — it is the grace
     *  rule, not this stamp, that excepts live papers. */
    fun noteBackgrounded() {
        backgroundedAtMs = System.currentTimeMillis()
        if (paper != null && scoreResult == null) examBlurs += 1
    }

    fun submitExam(answers: List<Int>) {
        val p = paper ?: return
        vmScope.launch {
            busy = true; examError = null
            when (val r = api.score(p.paper, answers, examBlurs)) {
                is ApiResult.Ok -> {
                    scoreResult = r.value
                    reviewPaper = p
                    reviewAnswers = answers
                    paper = null
                    refreshAll()
                }
                is ApiResult.Err -> {
                    if (r.status == 401) return@launch expireSession()
                    // The paper stays on screen with the answers
                    // intact; PaperView renders this error above
                    // the submit button (audit 2026-11-11 — a
                    // failed score used to vanish silently).
                    examError = r.serverMessage ?: NETWORK_ERROR
                }
            }
            busy = false
        }
    }

    fun clearExam() {
        paper = null; scoreResult = null; examError = null
        reviewPaper = null; reviewAnswers = emptyList()
    }

    // ---------------- Certificates ----------------

    var issueResult by mutableStateOf<IssueResult?>(null)
        private set
    var issueError by mutableStateOf<String?>(null)
        private set

    fun issueCertificate(track: String, passToken: String) {
        vmScope.launch {
            busy = true; issueError = null
            when (val r = api.issue(track, passToken)) {
                is ApiResult.Ok -> {
                    issueResult = r.value
                    celebrateCode = r.value.code
                    refreshAll()
                }
                is ApiResult.Err -> {
                    if (r.status == 401) return@launch expireSession()
                    issueError = r.serverMessage ?: NETWORK_ERROR
                }
            }
            busy = false
        }
    }

    fun clearIssue() {
        issueResult = null; issueError = null
    }

    var verifyResult by mutableStateOf<VerifyResult?>(null)
        private set
    var verifyBusy by mutableStateOf(false)
        private set

    fun verify(code: String) {
        vmScope.launch {
            verifyBusy = true; verifyResult = null
            when (val r = api.verify(code)) {
                is ApiResult.Ok -> verifyResult = r.value
                is ApiResult.Err -> verifyResult = VerifyResult(
                    // NOT "not_found" (audit 2026-11-11): a 429
                    // means the shared budget was spent BEFORE
                    // any lookup ran, and a transport failure
                    // likewise performed none. Claiming "no
                    // certificate matches that code" for a lookup
                    // that never happened would be a false
                    // statement; the UI presents these as their
                    // own states instead.
                    found = false, status = "error", valid = false,
                    lookupError = if (r.status == 429) "rate" else "net",
                )
            }
            verifyBusy = false
        }
    }

    fun clearVerify() {
        verifyResult = null
    }

    companion object {
        // Sentinel messages the UI maps to string resources; the
        // server's own words are preferred whenever it sent any.
        const val NETWORK_ERROR = "NETWORK_ERROR"
        const val SIGNIN_REQUIRED = "SIGNIN_REQUIRED"
        const val LAB_NOT_CONFIRMED = "LAB_NOT_CONFIRMED"
        const val PASSWORD_NOT_CONFIRMED = "PASSWORD_NOT_CONFIRMED"
        const val PASSWORD_SHORT = "PASSWORD_SHORT"
        const val PASSWORD_LONG = "PASSWORD_LONG"
        const val DUPLICATE_EMAIL = "DUPLICATE_EMAIL"
    }
}
