package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.data.labAllChecked
import net.sentinelsafeguard.academyapp.data.labCompletionPayload
import net.sentinelsafeguard.academyapp.data.labFromMap
import net.sentinelsafeguard.academyapp.data.lessonEnterablePreview
import net.sentinelsafeguard.academyapp.data.resumeFromMap
import net.sentinelsafeguard.academyapp.data.VIDEO_WRAPPER_BASE_URL
import net.sentinelsafeguard.academyapp.data.videoFromMap
import net.sentinelsafeguard.academyapp.data.videoNavigationAllowed
import net.sentinelsafeguard.academyapp.data.youtubeEmbedHtml
import net.sentinelsafeguard.academyapp.data.youtubeEmbedUrl
import net.sentinelsafeguard.academyapp.data.youtubeIdWellFormed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Improvement program (2026-12-01) pure rules: video/lab/resume
 * parsing, the lab completion payload, the locked player's
 * navigation law, and the guest-preview gate. The parsers run on
 * the Map shapes AcademyApi builds from the wire JSON, so these
 * tests pin the WIRE rules, not a test-only dialect.
 */
class ImprovementLogicTest {

    // ---- Video identity + embed URL ----

    @Test
    fun youtubeIdGateAcceptsOnlyIdShapes() {
        assertTrue(youtubeIdWellFormed("dQw4w9WgXcQ"))
        assertTrue(youtubeIdWellFormed("abc-DEF_123"))
        assertFalse(youtubeIdWellFormed(""))
        assertFalse(youtubeIdWellFormed("short"))
        assertFalse(youtubeIdWellFormed("has space init"))
        assertFalse(youtubeIdWellFormed("slash/in/id00"))
        assertFalse(youtubeIdWellFormed("x".repeat(21)))
    }

    @Test
    fun embedUrlIsExactlyTheNocookieEmbed() {
        assertEquals(
            "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ",
            youtubeEmbedUrl("dQw4w9WgXcQ"),
        )
        assertNull(youtubeEmbedUrl("not a url!!"))
        assertNull(youtubeEmbedUrl(""))
    }

    // ---- Error 153 wrapper (1.2.1) ----

    @Test
    fun embedHtmlIsNullForMalformedIds() {
        assertNull(youtubeEmbedHtml(""))
        assertNull(youtubeEmbedHtml("not a url!!"))
        assertNull(youtubeEmbedHtml("slash/in/id00"))
        assertNull(youtubeEmbedHtml("x".repeat(21)))
        // Attribute-breakout attempts are malformed ids, not HTML.
        assertNull(youtubeEmbedHtml("abc\" onload=\"x"))
        assertNull(youtubeEmbedHtml("dQw4w9WgXcQ?autoplay=1"))
    }

    @Test
    fun embedHtmlWrapsExactlyTheEmbedUrlWithReferrerPolicy() {
        val html = youtubeEmbedHtml("dQw4w9WgXcQ")!!
        val embed = "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"
        // Exactly one iframe, exactly one occurrence of the
        // embed URL (the iframe's src and nothing else).
        assertEquals(1, html.split("<iframe").size - 1)
        assertEquals(1, html.split(embed).size - 1)
        assertTrue(html.contains("src=\"$embed\""))
        // The Referer the bare loadUrl lacked (Error 153).
        assertTrue(html.contains("referrerpolicy=\"strict-origin-when-cross-origin\""))
        assertTrue(html.contains("allowfullscreen"))
        // Minimal inline CSS only: no margin, borderless frame
        // filling the pane.
        assertTrue(html.contains("margin:0"))
        assertTrue(html.contains("iframe{border:0;width:100%;height:100%"))
        // No script, no other remote load of any kind.
        assertFalse(html.contains("<script"))
        assertFalse(html.contains("http://"))
    }

    @Test
    fun embedWrapperBaseIsAnArgumentNotADocumentOrNavigation() {
        // The base origin is pinned as the loadDataWithBaseURL
        // argument value…
        assertEquals("https://academy.sentinelsafeguard.net/", VIDEO_WRAPPER_BASE_URL)
        // …it never appears inside the wrapper HTML (nothing in
        // the document loads it)…
        val html = youtubeEmbedHtml("dQw4w9WgXcQ")!!
        assertFalse(html.contains("academy.sentinelsafeguard.net"))
        // …and the navigation law was NOT widened for it: the
        // pane may never navigate to the Academy site itself.
        assertFalse(videoNavigationAllowed(VIDEO_WRAPPER_BASE_URL))
        assertFalse(videoNavigationAllowed("https://academy.sentinelsafeguard.net/embed/dQw4w9WgXcQ"))
    }

    @Test
    fun videoNavigationAllowsOnlyTheEmbedShape() {
        assertTrue(videoNavigationAllowed("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        assertFalse(videoNavigationAllowed("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(videoNavigationAllowed("https://youtu.be/dQw4w9WgXcQ"))
        assertFalse(videoNavigationAllowed("http://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        assertFalse(videoNavigationAllowed("https://www.youtube-nocookie.com/embed/"))
        assertFalse(videoNavigationAllowed("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ/extra"))
        assertFalse(videoNavigationAllowed("https://evil.example/embed/dQw4w9WgXcQ"))
        assertFalse(videoNavigationAllowed("https://www.youtube-nocookie.com.evil.example/embed/dQw4w9WgXcQ"))
        assertFalse(videoNavigationAllowed(null))
        assertFalse(videoNavigationAllowed(""))
        assertFalse(videoNavigationAllowed("javascript:alert(1)"))
    }

    // ---- Video parsing ----

    @Test
    fun videoFromMapParsesTheContractShape() {
        val v = videoFromMap(
            mapOf(
                "id" to "dQw4w9WgXcQ",
                "title" to "Sentinel Basics Ep. 1 — Passwords",
                "series" to "Sentinel Basics",
                "episode" to 1,
                "lesson" to "password-basics",
            ),
        )
        assertEquals("dQw4w9WgXcQ", v!!.id)
        assertEquals("Sentinel Basics", v.series)
        assertEquals(1, v.episode)
        assertEquals("password-basics", v.lesson)
    }

    @Test
    fun videoFromMapDegradesHonestly() {
        assertNull(videoFromMap(null))
        assertNull(videoFromMap(emptyMap()))
        // A malformed id can never become a URL — no video.
        assertNull(videoFromMap(mapOf("id" to "https://evil.example/x", "title" to "T")))
        // No title, nothing honest to label the card with.
        assertNull(videoFromMap(mapOf("id" to "dQw4w9WgXcQ")))
        // Course-level video: no lesson match, episode may ride
        // as a JSON long.
        val v = videoFromMap(
            mapOf("id" to "dQw4w9WgXcQ", "title" to "T", "series" to "S", "episode" to 3L),
        )
        assertEquals(3, v!!.episode)
        assertNull(v.lesson)
    }

    // ---- Lab parsing + completion ----

    private fun labMap(stepCount: Any? = 3): Map<String, Any?> = mapOf(
        "id" to "lab-passwords",
        "title" to "Set up a password manager",
        "intro" to "Do it on your own phone.",
        "minutes" to 20,
        "steps" to listOf(
            mapOf("t" to "Install the manager", "verify" to "The app opens"),
            mapOf("t" to "Create the vault", "verify" to "You can unlock it"),
            mapOf("t" to "Move one password in", "verify" to "The old copy is deleted"),
        ),
        "step_count" to stepCount,
    )

    @Test
    fun labFromMapParsesTheFullObject() {
        val lab = labFromMap(labMap())!!
        assertEquals("lab-passwords", lab.id)
        assertEquals(20, lab.minutes)
        assertEquals(3, lab.steps.size)
        assertEquals("Install the manager", lab.steps[0].t)
        assertEquals("The app opens", lab.steps[0].verify)
        assertEquals(3, lab.stepCount)
    }

    @Test
    fun labFromMapCountsStepsWhenServerOmitsStepCount() {
        val lab = labFromMap(labMap(stepCount = null))!!
        assertEquals(3, lab.stepCount)
    }

    @Test
    fun labFromMapDegradesHonestly() {
        assertNull(labFromMap(null))
        assertNull(labFromMap(mapOf("id" to "x", "title" to "T", "steps" to emptyList<Any>())))
        assertNull(labFromMap(mapOf("title" to "T", "steps" to listOf(mapOf("t" to "s")))))
        // A step without a verify line keeps the step, verify "".
        val lab = labFromMap(
            mapOf(
                "id" to "x", "title" to "T",
                "steps" to listOf(mapOf("t" to "Only instruction")),
            ),
        )!!
        assertEquals("", lab.steps[0].verify)
    }

    @Test
    fun labCompletionPayloadIsExactlyTrackAndCourse() {
        assertEquals(
            mapOf("track" to "expert", "course" to "networking-foundations"),
            labCompletionPayload("expert", "networking-foundations"),
        )
    }

    @Test
    fun labAttestationArmsOnlyWhenEveryStepIsChecked() {
        assertFalse(labAllChecked(0, 3))
        assertFalse(labAllChecked(2, 3))
        assertTrue(labAllChecked(3, 3))
        assertFalse(labAllChecked(0, 0))
    }

    // ---- Resume parsing ----

    @Test
    fun resumeFromMapParsesEntries() {
        val r = resumeFromMap(
            mapOf(
                "track" to "best-practice",
                "course" to "spotting-scams",
                "lesson" to "phishing-basics",
                "title" to "Spot the phish",
                "kind" to "lesson",
            ),
        )!!
        assertEquals("best-practice", r.track)
        assertEquals("spotting-scams", r.course)
        assertEquals("phishing-basics", r.lesson)
        assertEquals("lesson", r.kind)
        // A final entry carries no lesson.
        val f = resumeFromMap(
            mapOf("track" to "expert", "course" to "final", "title" to "Final", "kind" to "final"),
        )!!
        assertNull(f.lesson)
        assertEquals("final", f.kind)
    }

    @Test
    fun resumeFromMapDegradesHonestly() {
        assertNull(resumeFromMap(null))
        assertNull(resumeFromMap(mapOf("course" to "x")))
        assertNull(resumeFromMap(mapOf("track" to "x")))
        val r = resumeFromMap(mapOf("track" to "expert", "course" to "c1"))!!
        assertEquals("lesson", r.kind) // default kind
        assertEquals("", r.title)
    }

    // ---- Guest preview gate ----

    @Test
    fun previewGateOpensOnlyTheFirstLessonForGuests() {
        // Guest: first lesson open, everything else gated.
        assertTrue(lessonEnterablePreview(signedIn = false, courseState = null, isFirstLessonOfCourse = true))
        assertFalse(lessonEnterablePreview(signedIn = false, courseState = null, isFirstLessonOfCourse = false))
        // Signed-in: the server state decides, first or not.
        assertTrue(lessonEnterablePreview(signedIn = true, courseState = "open", isFirstLessonOfCourse = false))
        assertTrue(lessonEnterablePreview(signedIn = true, courseState = "complete", isFirstLessonOfCourse = true))
        assertFalse(lessonEnterablePreview(signedIn = true, courseState = "locked", isFirstLessonOfCourse = true))
        assertFalse(lessonEnterablePreview(signedIn = true, courseState = null, isFirstLessonOfCourse = true))
    }
}
