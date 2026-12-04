package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.data.DownloadRef
import net.sentinelsafeguard.academyapp.data.LessonCache
import net.sentinelsafeguard.academyapp.data.VideoInfo
import net.sentinelsafeguard.academyapp.data.courseDownloadKey
import net.sentinelsafeguard.academyapp.data.courseKey
import net.sentinelsafeguard.academyapp.data.downloadIdFor
import net.sentinelsafeguard.academyapp.data.downloadPercentDisplay
import net.sentinelsafeguard.academyapp.data.downloadPermitted
import net.sentinelsafeguard.academyapp.data.downloadSourceFor
import net.sentinelsafeguard.academyapp.data.downloadsToPurge
import net.sentinelsafeguard.academyapp.data.formatStorageSize
import net.sentinelsafeguard.academyapp.data.lessonCacheFileName
import net.sentinelsafeguard.academyapp.data.lessonCacheTrackPrefix
import net.sentinelsafeguard.academyapp.data.lessonIdFor
import net.sentinelsafeguard.academyapp.data.lessonUseCached
import net.sentinelsafeguard.academyapp.data.playbackOrderFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Offline downloads (1.5.0): the pure rules — what may be
 * downloaded (entitlement), which source a download fetches,
 * which source plays first, what the purge deletes, when a
 * cached lesson may stand in, and how storage sizes print.
 * The Media3 machinery itself is Android-only and is proven by
 * the release build; every DECISION it executes is proven here.
 */
class DownloadsLogicTest {

    private val hls = "https://sentinelsafeguard.net/media/academy/expert/ep01/master.m3u8"
    private val mp4 = "https://sentinelsafeguard.net/media/academy/expert/ep01/episode.mp4"

    private fun video(stream: String? = hls, streamMp4: String? = mp4) = VideoInfo(
        id = "abc123XYZ", title = "Episode 1", series = "Expert", episode = 1,
        lesson = null, streamUrl = stream, streamMp4Url = streamMp4,
    )

    // ---------------- Entitlement ----------------

    @Test
    fun freeTracksDownloadUnrestricted() {
        assertTrue(downloadPermitted("free", locked = false))
        // Even a (never-sent) locked flag on a free track cannot
        // lock a Best Practice download: free means free.
        assertTrue(downloadPermitted("free", locked = true))
    }

    @Test
    fun paidTracksDownloadOnlyWhenUnlockedForTheAccount() {
        assertTrue(downloadPermitted("paid", locked = false))
        assertFalse(downloadPermitted("paid", locked = true))
    }

    // ---------------- Download source ----------------

    @Test
    fun downloadSourcePrefersTheProgressiveMp4() {
        assertEquals(mp4, downloadSourceFor(video()))
    }

    @Test
    fun downloadSourceFallsBackToHls() {
        assertEquals(hls, downloadSourceFor(video(streamMp4 = null)))
        assertEquals(mp4, downloadSourceFor(video(stream = null)))
    }

    @Test
    fun downloadSourceIsNullWithoutAStream() {
        assertNull(downloadSourceFor(video(stream = null, streamMp4 = null)))
    }

    // ---------------- Playback order ----------------

    @Test
    fun playbackWithoutDownloadKeepsStreamingOrder() {
        assertEquals(listOf(hls, mp4), playbackOrderFor(video(), null))
    }

    @Test
    fun playbackPrefersTheDownloadedCopy() {
        // The MP4 was downloaded (the download rule's choice);
        // even though streaming prefers HLS, the on-device copy
        // leads and HLS remains as the fallback.
        assertEquals(listOf(mp4, hls), playbackOrderFor(video(), mp4))
        assertEquals(listOf(hls, mp4), playbackOrderFor(video(), hls))
    }

    @Test
    fun playbackRefusesAForeignDownloadedSource() {
        // A "downloaded" URL that is not one of THIS video's
        // validated stream fields never reaches the player.
        val foreign = "https://sentinelsafeguard.net/media/academy/other/ep99/episode.mp4"
        assertEquals(listOf(hls, mp4), playbackOrderFor(video(), foreign))
    }

    // ---------------- Progress + storage display ----------------

    @Test
    fun percentDisplayHidesUnknownAndClamps() {
        assertNull(downloadPercentDisplay(-1f))
        assertNull(downloadPercentDisplay(Float.NaN))
        assertEquals(0, downloadPercentDisplay(0f))
        assertEquals(42, downloadPercentDisplay(42.9f))
        assertEquals(100, downloadPercentDisplay(100f))
        assertEquals(100, downloadPercentDisplay(137f))
    }

    @Test
    fun storageSizesFormatManually() {
        assertEquals("0 B", formatStorageSize(0))
        assertEquals("0 B", formatStorageSize(-5))
        assertEquals("999 B", formatStorageSize(999))
        assertEquals("1 KB", formatStorageSize(1_000))
        assertEquals("1.5 KB", formatStorageSize(1_500))
        assertEquals("10 KB", formatStorageSize(10_000))
        assertEquals("2.5 MB", formatStorageSize(2_500_000))
        assertEquals("4.6 MB", formatStorageSize(4_632_235))
        assertEquals("1.0 GB", formatStorageSize(1_000_000_000))
    }

    // ---------------- Identity + grouping ----------------

    @Test
    fun downloadIdsAndCourseKeysAreStable() {
        assertEquals("video--abc123XYZ", downloadIdFor("abc123XYZ"))
        assertEquals("expert--a-plus", courseDownloadKey("expert", "a-plus"))
        val ref = DownloadRef("expert", "a-plus", "A+ Essentials", "abc123XYZ", "Episode 1")
        assertEquals("expert--a-plus", ref.courseKey())
    }

    // ---------------- Entitlement-loss purge ----------------

    private fun ref(track: String, course: String, videoId: String) =
        DownloadRef(track, course, "Course $course", videoId, "Video $videoId")

    @Test
    fun purgeSelectsExactlyTheLockedTracksDownloads() {
        val all = listOf(
            ref("best-practice", "passwords", "v1"),
            ref("expert", "a-plus", "v2"),
            ref("expert", "net-plus", "v3"),
            ref("expert-es", "a-plus", "v4"),
        )
        val doomed = downloadsToPurge(all, setOf("expert"))
        assertEquals(listOf("v2", "v3"), doomed.map { it.videoId })
    }

    @Test
    fun purgeWithNoLockedTracksDeletesNothing() {
        val all = listOf(ref("expert", "a-plus", "v2"))
        assertTrue(downloadsToPurge(all, emptySet()).isEmpty())
        assertTrue(downloadsToPurge(emptyList(), setOf("expert")).isEmpty())
    }

    // ---------------- Lesson cache rules ----------------

    @Test
    fun cachedLessonStandsInOnlyWhenNoAnswerArrived() {
        assertTrue(lessonUseCached(0, hasCached = true))
        assertFalse(lessonUseCached(0, hasCached = false))
        // A real answer — above all the 402 paywall refusal —
        // is presented as itself; the cache never overrides it.
        assertFalse(lessonUseCached(402, hasCached = true))
        assertFalse(lessonUseCached(403, hasCached = true))
        assertFalse(lessonUseCached(500, hasCached = true))
        assertFalse(lessonUseCached(200, hasCached = true))
    }

    @Test
    fun lessonCacheNamesAreSanitizedAndTrackScoped() {
        assertEquals(
            "expert--a-plus--intro.json",
            lessonCacheFileName(lessonIdFor("expert", "a-plus", "intro")),
        )
        // A hostile id cannot escape the cache dir.
        assertEquals("a_b_c.json", lessonCacheFileName("a/b c"))
        // The purge prefix for "expert" must not reach the
        // Spanish track's files ("expert-es--...").
        val prefix = lessonCacheTrackPrefix("expert")
        assertEquals("expert--", prefix)
        assertTrue(lessonCacheFileName("expert--a-plus--intro").startsWith(prefix))
        assertFalse(lessonCacheFileName("expert-es--a-plus--intro").startsWith(prefix))
    }

    private fun tempCache(): Pair<LessonCache, File> {
        val dir = Files.createTempDirectory("lesson-cache-test").toFile()
        return LessonCache(dir) to dir
    }

    @Test
    fun lessonCacheRoundTripsAndDeletes() {
        val (cache, _) = tempCache()
        val id = lessonIdFor("best-practice", "passwords", "intro")
        assertNull(cache.load(id))
        cache.store(id, "{\"id\":\"$id\",\"blocks\":[]}")
        assertEquals("{\"id\":\"$id\",\"blocks\":[]}", cache.load(id))
        assertEquals(listOf(id), cache.cachedIds())
        cache.delete(id)
        assertNull(cache.load(id))
    }

    @Test
    fun lessonCacheBlankBodyLoadsNull() {
        val (cache, dir) = tempCache()
        val id = lessonIdFor("expert", "a-plus", "intro")
        File(dir, lessonCacheFileName(id)).writeText("")
        assertNull(cache.load(id))
    }

    @Test
    fun lessonCachePurgeRemovesOnlyThatTrack() {
        val (cache, _) = tempCache()
        val expert = lessonIdFor("expert", "a-plus", "intro")
        val expertEs = lessonIdFor("expert-es", "a-plus", "intro")
        val free = lessonIdFor("best-practice", "passwords", "intro")
        cache.store(expert, "{}")
        cache.store(expertEs, "{}")
        cache.store(free, "{}")
        cache.deleteForTrack("expert")
        assertNull(cache.load(expert))
        assertEquals("{}", cache.load(expertEs))
        assertEquals("{}", cache.load(free))
    }
}
