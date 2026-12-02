package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.data.VideoInfo
import net.sentinelsafeguard.academyapp.data.labAllChecked
import net.sentinelsafeguard.academyapp.data.labCompletionPayload
import net.sentinelsafeguard.academyapp.data.labFromMap
import net.sentinelsafeguard.academyapp.data.lessonEnterablePreview
import net.sentinelsafeguard.academyapp.data.playbackSources
import net.sentinelsafeguard.academyapp.data.posterUrlFor
import net.sentinelsafeguard.academyapp.data.resumeFromMap
import net.sentinelsafeguard.academyapp.data.streamUrlAllowed
import net.sentinelsafeguard.academyapp.data.videoFromMap
import net.sentinelsafeguard.academyapp.data.youtubeIdWellFormed
import net.sentinelsafeguard.academyapp.data.youtubeWatchUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Improvement program (2026-12-01) pure rules: video/lab/resume
 * parsing, the lab completion payload, and the guest-preview
 * gate. Since 1.3.0 also the native player's trust rules: the
 * own-host stream validation and the HLS -> MP4 source order.
 * The parsers run on the Map shapes AcademyApi builds from the
 * wire JSON, so these tests pin the WIRE rules, not a
 * test-only dialect.
 */
class ImprovementLogicTest {

    // ---- Video identity + watch URL (the YouTube handoff) ----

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
    fun watchUrlIsExactlyTheCanonicalWatchPage() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            youtubeWatchUrl("dQw4w9WgXcQ"),
        )
        assertNull(youtubeWatchUrl("not a url!!"))
        assertNull(youtubeWatchUrl(""))
    }

    // ---- First-party streams (1.3.0): own-host validation ----

    private val hls =
        "https://sentinelsafeguard.net/media/academy/basics/ep02/master.m3u8"
    private val mp4 =
        "https://sentinelsafeguard.net/media/academy/basics/ep02/file.mp4"

    @Test
    fun streamUrlAllowedAcceptsOnlyHttpsOnOurHost() {
        assertTrue(streamUrlAllowed(hls))
        assertTrue(streamUrlAllowed(mp4))
        // Not https.
        assertFalse(streamUrlAllowed("http://sentinelsafeguard.net/media/academy/basics/ep02/file.mp4"))
        // Off-host, look-alike host, and userinfo smuggling.
        assertFalse(streamUrlAllowed("https://evil.example/media/academy/basics/ep02/file.mp4"))
        assertFalse(streamUrlAllowed("https://sentinelsafeguard.net.evil.example/file.mp4"))
        assertFalse(streamUrlAllowed("https://sentinelsafeguard.net@evil.example/file.mp4"))
        assertFalse(streamUrlAllowed("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        // Absent / malformed.
        assertFalse(streamUrlAllowed(null))
        assertFalse(streamUrlAllowed(""))
        assertFalse(streamUrlAllowed("not a url"))
    }

    @Test
    fun videoFromMapKeepsValidStreamsAndDropsInvalidOnes() {
        val full = videoFromMap(
            mapOf(
                "id" to "dQw4w9WgXcQ", "title" to "T",
                "stream" to hls, "stream_mp4" to mp4,
            ),
        )!!
        assertEquals(hls, full.streamUrl)
        assertEquals(mp4, full.streamMp4Url)
        // An off-host HLS and an http MP4 both drop to null;
        // the video itself survives (YouTube handoff only).
        val bad = videoFromMap(
            mapOf(
                "id" to "dQw4w9WgXcQ", "title" to "T",
                "stream" to "https://evil.example/master.m3u8",
                "stream_mp4" to "http://sentinelsafeguard.net/file.mp4",
            ),
        )!!
        assertNull(bad.streamUrl)
        assertNull(bad.streamMp4Url)
        // Absent fields (the pre-overlay shape) read as null.
        val bare = videoFromMap(mapOf("id" to "dQw4w9WgXcQ", "title" to "T"))!!
        assertNull(bare.streamUrl)
        assertNull(bare.streamMp4Url)
    }

    @Test
    fun playbackSourcesOrderHlsThenMp4() {
        fun video(stream: String?, mp4: String?) = VideoInfo(
            id = "dQw4w9WgXcQ", title = "T", series = "", episode = 0,
            lesson = null, streamUrl = stream, streamMp4Url = mp4,
        )
        assertEquals(listOf(hls, mp4), playbackSources(video(hls, mp4)))
        assertEquals(listOf(mp4), playbackSources(video(null, mp4)))
        assertEquals(listOf(hls), playbackSources(video(hls, null)))
        assertEquals(emptyList<String>(), playbackSources(video(null, null)))
    }

    @Test
    fun posterUrlDerivesFromTheStreamDirectory() {
        val v = videoFromMap(
            mapOf(
                "id" to "dQw4w9WgXcQ", "title" to "T",
                "stream" to hls, "stream_mp4" to mp4,
            ),
        )!!
        assertEquals(
            "https://sentinelsafeguard.net/media/academy/basics/ep02/poster.jpg",
            posterUrlFor(v),
        )
        // MP4-only video: the poster still derives.
        val mp4Only = v.copy(streamUrl = null)
        assertEquals(
            "https://sentinelsafeguard.net/media/academy/basics/ep02/poster.jpg",
            posterUrlFor(mp4Only),
        )
        // No stream, no poster.
        assertNull(posterUrlFor(v.copy(streamUrl = null, streamMp4Url = null)))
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
