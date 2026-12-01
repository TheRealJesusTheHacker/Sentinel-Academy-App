package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.data.UpdateCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 1.2.1 update check: feed parsing (org.json) and the
 *  honest verdicts — newer by versionCode only, no signal
 *  whenever either side's code is missing (the desktop case),
 *  never a guess. */
class UpdateCheckTest {

    private val feed = """
        {
          "schema": 1,
          "productsPage": "https://sentinelsafeguard.net/products",
          "apps": {
            "academy": {
              "name": "Sentinel Academy App",
              "package": "net.sentinelsafeguard.academyapp",
              "versionName": "1.2.1",
              "versionCode": 8,
              "notes": "Unlock hardening.",
              "date": "2026-12-01"
            }
          }
        }
    """.trimIndent()

    @Test
    fun parsesTheAcademyEntry() {
        val entry = UpdateCheck.parseFeed(feed)
        assertEquals("1.2.1", entry?.versionName)
        assertEquals(8L, entry?.versionCode)
        assertEquals("https://sentinelsafeguard.net/products", entry?.productsPage)
    }

    @Test
    fun newerFeedCodeIsAvailable() {
        val result = UpdateCheck.evaluate(UpdateCheck.parseFeed(feed), myVersionCode = 7L)
        assertTrue(result is UpdateCheck.Result.Available)
        assertEquals("1.2.1", (result as UpdateCheck.Result.Available).versionName)
    }

    @Test
    fun sameOrOlderFeedCodeIsCurrent() {
        assertEquals(
            UpdateCheck.Result.Current,
            UpdateCheck.evaluate(UpdateCheck.parseFeed(feed), myVersionCode = 8L),
        )
        assertEquals(
            UpdateCheck.Result.Current,
            UpdateCheck.evaluate(UpdateCheck.parseFeed(feed), myVersionCode = 9L),
        )
    }

    @Test
    fun nullFeedCodeIsNoSignal() {
        val nullCode = feed.replace("\"versionCode\": 8", "\"versionCode\": null")
        assertEquals(
            UpdateCheck.Result.NoSignal,
            UpdateCheck.evaluate(UpdateCheck.parseFeed(nullCode), myVersionCode = 7L),
        )
    }

    @Test
    fun desktopNullCodeIsNoSignal() {
        assertEquals(
            UpdateCheck.Result.NoSignal,
            UpdateCheck.evaluate(UpdateCheck.parseFeed(feed), myVersionCode = null),
        )
    }

    @Test
    fun foreignPackageUnderOurSlugIsNotOurSignal() {
        val foreign = feed.replace(
            "net.sentinelsafeguard.academyapp", "net.example.other",
        )
        assertNull(UpdateCheck.parseFeed(foreign))
    }

    @Test
    fun garbageIsNotAFeed() {
        assertNull(UpdateCheck.parseFeed("not json"))
        assertNull(UpdateCheck.parseFeed("{}"))
        assertEquals(
            UpdateCheck.Result.NoSignal,
            UpdateCheck.evaluate(null, myVersionCode = 7L),
        )
    }
}
