package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.data.AudioInfo
import net.sentinelsafeguard.academyapp.data.Course
import net.sentinelsafeguard.academyapp.data.FinalInfo
import net.sentinelsafeguard.academyapp.data.Flashcard
import net.sentinelsafeguard.academyapp.data.LabInfo
import net.sentinelsafeguard.academyapp.data.LabStep
import net.sentinelsafeguard.academyapp.data.Track
import net.sentinelsafeguard.academyapp.data.audioFromMap
import net.sentinelsafeguard.academyapp.data.audioProgressFraction
import net.sentinelsafeguard.academyapp.data.deckKnownCount
import net.sentinelsafeguard.academyapp.data.expertInventory
import net.sentinelsafeguard.academyapp.data.firstStudyIndex
import net.sentinelsafeguard.academyapp.data.flashcardDeckFromMap
import net.sentinelsafeguard.academyapp.data.flashcardFromMap
import net.sentinelsafeguard.academyapp.data.flashcardMarkFromMap
import net.sentinelsafeguard.academyapp.data.flashcardQueueFromMap
import net.sentinelsafeguard.academyapp.data.formatAudioDuration
import net.sentinelsafeguard.academyapp.data.nextStudyIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 6 surfaces in the app (1.6.0): listen mode, flashcards,
 * and the owned-state Expert welcome.
 *
 * The pure halves: the audio object's parse-time trust rule
 * (the same streamUrlAllowed law as every stream in the app),
 * the audio length/seek presentation math, the flashcard
 * parsers (tolerant, vocabulary-checked — the RULES stay the
 * server's; only the wire shapes are pinned here), the study
 * session's advance over the server's confirmed states, and
 * the welcome card's live inventory counts.
 */
class ListenFlashcardsLogicTest {

    private val audioUrl =
        "https://sentinelsafeguard.net/media/academy/audio/expert/threats/lesson.mp3"

    // ---------------- audioFromMap ----------------

    @Test
    fun audioParsesWithUrlAndSeconds() {
        val a = audioFromMap(mapOf("url" to audioUrl, "seconds" to 445))
        assertEquals(AudioInfo(audioUrl, 445), a)
    }

    @Test
    fun audioSecondsDefaultToZeroAndNeverGoNegative() {
        assertEquals(0, audioFromMap(mapOf("url" to audioUrl))!!.seconds)
        assertEquals(0, audioFromMap(mapOf("url" to audioUrl, "seconds" to -12))!!.seconds)
        // JSON numbers arrive as Int/Long/Double depending on
        // the tree; all read as Number.
        assertEquals(90, audioFromMap(mapOf("url" to audioUrl, "seconds" to 90L))!!.seconds)
    }

    @Test
    fun audioOffHostOrPlainHttpDropsToNull() {
        assertNull(audioFromMap(mapOf("url" to "https://evil.example/lesson.mp3")))
        assertNull(audioFromMap(mapOf("url" to "http://sentinelsafeguard.net/lesson.mp3")))
        assertNull(
            audioFromMap(
                mapOf("url" to "https://sentinelsafeguard.net.evil.example/lesson.mp3"),
            ),
        )
        assertNull(audioFromMap(mapOf("url" to "")))
        assertNull(audioFromMap(mapOf("seconds" to 10)))
        assertNull(audioFromMap(null))
        assertNull(audioFromMap(mapOf("url" to 42)))
    }

    // ---------------- duration / seek math ----------------

    @Test
    fun audioDurationFormats() {
        assertEquals("0:00", formatAudioDuration(0))
        assertEquals("0:00", formatAudioDuration(-5))
        assertEquals("1:05", formatAudioDuration(65))
        assertEquals("7:25", formatAudioDuration(445))
        assertEquals("59:59", formatAudioDuration(3599))
        assertEquals("1:00:00", formatAudioDuration(3600))
        assertEquals("1:01:01", formatAudioDuration(3661))
        assertEquals("2:00:00", formatAudioDuration(7200))
    }

    @Test
    fun audioProgressFractionClampsAndSurvivesUnknownDuration() {
        assertEquals(0f, audioProgressFraction(0L, 1000L), 0.0001f)
        assertEquals(0.5f, audioProgressFraction(500L, 1000L), 0.0001f)
        assertEquals(1f, audioProgressFraction(1500L, 1000L), 0.0001f)
        assertEquals(0f, audioProgressFraction(500L, 0L), 0.0001f)
        assertEquals(0f, audioProgressFraction(500L, -1L), 0.0001f)
    }

    // ---------------- flashcard parsers ----------------

    private fun cardMap(
        index: Any? = 0,
        state: Any? = "new",
        term: Any? = "MFA",
        def: Any? = "Multi-factor authentication",
    ): Map<String, Any?> = mapOf(
        "index" to index, "term" to term, "def" to def, "state" to state,
        "known_streak" to 0, "due_day" to 0,
    )

    @Test
    fun flashcardParsesAndValidatesState() {
        val c = flashcardFromMap(cardMap(state = "learning"))!!
        assertEquals(0, c.index)
        assertEquals("MFA", c.term)
        assertEquals("learning", c.state)
        // An out-of-vocabulary state degrades to "new", never
        // to a phantom retirement.
        assertEquals("new", flashcardFromMap(cardMap(state = "mastered"))!!.state)
        assertEquals("new", flashcardFromMap(cardMap(state = null))!!.state)
    }

    @Test
    fun flashcardWithoutUsableIndexIsDropped() {
        assertNull(flashcardFromMap(cardMap(index = null)))
        assertNull(flashcardFromMap(cardMap(index = -1)))
        assertNull(flashcardFromMap(cardMap(index = "0")))
        assertNull(flashcardFromMap(null))
    }

    @Test
    fun deckParsesCardsInOrderAndCounts() {
        val deck = flashcardDeckFromMap(
            mapOf(
                "track" to "best-practice",
                "track_name" to "Best Practice",
                "course" to "passwords-passphrases",
                "course_title" to "Passwords & Passphrases",
                "total" to 2,
                "cards" to listOf(
                    cardMap(index = 0, state = "known"),
                    cardMap(index = 1, state = "learning"),
                    cardMap(index = "bad"),
                ),
            ),
        )!!
        assertEquals("best-practice", deck.track)
        assertEquals(2, deck.cards.size)
        assertEquals(listOf(0, 1), deck.cards.map { it.index })
        assertEquals(2, deck.total)
        assertEquals(1, deckKnownCount(deck.cards))
    }

    @Test
    fun deckWithoutTrackOrCourseIsRefused() {
        assertNull(flashcardDeckFromMap(mapOf("course" to "x", "cards" to emptyList<Any>())))
        assertNull(flashcardDeckFromMap(mapOf("track" to "x", "cards" to emptyList<Any>())))
        assertNull(flashcardDeckFromMap(null))
    }

    @Test
    fun queueParsesItemsAndDropsUnmarkableOnes() {
        val q = flashcardQueueFromMap(
            mapOf(
                "total" to 1,
                "day" to 20000,
                "items" to listOf(
                    mapOf(
                        "track" to "best-practice", "track_name" to "Best Practice",
                        "course" to "passwords-passphrases",
                        "course_title" to "Passwords & Passphrases",
                        "index" to 3, "term" to "Passkey", "def" to "A credential",
                    ),
                    mapOf("track" to "best-practice", "index" to 1),
                ),
            ),
        )!!
        assertEquals(1, q.items.size)
        assertEquals(3, q.items[0].index)
        assertEquals("Passkey", q.items[0].term)
        assertEquals(20000, q.day)
    }

    @Test
    fun markParsesConfirmedStateOnly() {
        val m = flashcardMarkFromMap(
            mapOf(
                "index" to 4, "state" to "known", "known_streak" to 2,
                "due_day" to 0, "queue_total" to 7,
            ),
        )!!
        assertEquals(4, m.index)
        assertEquals("known", m.state)
        assertEquals(2, m.knownStreak)
        assertEquals(7, m.queueTotal)
        // A 200 that confirms no state is not a mark (DA-4).
        assertNull(flashcardMarkFromMap(mapOf("index" to 4)))
        assertNull(flashcardMarkFromMap(mapOf("index" to 4, "state" to "banana")))
        assertNull(flashcardMarkFromMap(mapOf("state" to "known")))
        assertNull(flashcardMarkFromMap(null))
    }

    // ---------------- session advance ----------------

    private fun cards(vararg states: String): List<Flashcard> =
        states.mapIndexed { i, s ->
            Flashcard(index = i, term = "t$i", def = "d$i", state = s, knownStreak = 0, dueDay = 0)
        }

    @Test
    fun studySessionStartsAtFirstUnretiredCard() {
        assertEquals(0, firstStudyIndex(cards("new", "known")))
        assertEquals(1, firstStudyIndex(cards("known", "learning")))
        assertNull(firstStudyIndex(cards("known", "known")))
        assertNull(firstStudyIndex(emptyList()))
    }

    @Test
    fun studySessionAdvancesSkippingRetiredAndWraps() {
        val cs = cards("learning", "known", "new")
        assertEquals(2, nextStudyIndex(cs, 0))
        assertEquals(0, nextStudyIndex(cs, 2))
        assertNull(nextStudyIndex(cards("known", "known"), 0))
        assertNull(nextStudyIndex(cards("known"), 0))
        assertNull(nextStudyIndex(emptyList(), 0))
        // A card just retired by the confirmed mark is skipped
        // by the same read (the session applies the mark first).
        val after = cards("known", "new")
        assertEquals(1, nextStudyIndex(after, 0))
    }

    // ---------------- expert welcome inventory ----------------

    private fun course(elective: Boolean, lessons: Int, lab: Boolean): Course = Course(
        slug = "c", title = "C", tagline = "", summary = "", certLabel = "",
        difficulty = "", estMinutes = 0, elective = elective, lessonCount = lessons,
        quiz = null, state = null, modules = emptyList(),
        lab = if (lab) {
            LabInfo("l", "L", "", 10, listOf(LabStep("s", "v")), 1)
        } else {
            null
        },
    )

    private fun track(access: String, courses: List<Course>): Track = Track(
        slug = "expert", lang = "en", name = "Expert", short = "", kicker = "",
        pitch = "", pitchLong = "", certName = "Expert Certificate",
        access = access, priceCents = 9900, locked = false, enrolled = true,
        final = FinalInfo(bankQuestions = 250, draw = 60, minutes = 90, passPct = 80),
        courses = courses,
    )

    @Test
    fun inventoryCountsPaidTrackLive() {
        val inv = expertInventory(
            track(
                "paid",
                listOf(
                    course(elective = false, lessons = 10, lab = true),
                    course(elective = false, lessons = 8, lab = false),
                    course(elective = true, lessons = 5, lab = true),
                ),
            ),
        )!!
        assertEquals(2, inv.coreCourses)
        assertEquals(1, inv.electives)
        assertEquals(23, inv.lessons)
        assertEquals(2, inv.labs)
    }

    @Test
    fun inventoryRefusesFreeTracks() {
        assertNull(expertInventory(track("free", listOf(course(false, 3, false)))))
        assertTrue(expertInventory(track("paid", emptyList())) != null)
    }
}
