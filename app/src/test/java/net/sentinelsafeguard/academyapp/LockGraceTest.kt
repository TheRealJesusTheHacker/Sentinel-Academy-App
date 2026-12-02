package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.data.LOCK_RETURN_GRACE_MS
import net.sentinelsafeguard.academyapp.data.relockRequired
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 1.3.0 warm-return grace, as a pure rule: a return within
 * 120 s of backgrounding skips the unlock demand; past the
 * window the lock falls; a live exam paper re-locks ALWAYS
 * (the anti-cheat exception); no recorded backgrounding (cold
 * start) locks. The ViewModel supplies the facts — these tests
 * pin the decision itself.
 */
class LockGraceTest {

    private val t0 = 1_700_000_000_000L // arbitrary epoch ms

    @Test
    fun graceWindowIsTwoMinutes() {
        assertEquals(120_000L, LOCK_RETURN_GRACE_MS)
    }

    @Test
    fun returnWithinTheWindowSkipsTheLock() {
        assertFalse(relockRequired(t0, t0, examActive = false))
        assertFalse(relockRequired(t0, t0 + 1_000L, examActive = false))
        assertFalse(relockRequired(t0, t0 + 119_999L, examActive = false))
        // The boundary itself is still within grace.
        assertFalse(relockRequired(t0, t0 + LOCK_RETURN_GRACE_MS, examActive = false))
    }

    @Test
    fun returnPastTheWindowLocks() {
        assertTrue(relockRequired(t0, t0 + LOCK_RETURN_GRACE_MS + 1L, examActive = false))
        assertTrue(relockRequired(t0, t0 + 10 * 60_000L, examActive = false))
    }

    @Test
    fun liveExamPaperLocksImmediatelyRegardlessOfGrace() {
        // Even a one-second return during a paper re-locks.
        assertTrue(relockRequired(t0, t0 + 1_000L, examActive = true))
        assertTrue(relockRequired(t0, t0, examActive = true))
        assertTrue(relockRequired(null, t0, examActive = true))
    }

    @Test
    fun noRecordedBackgroundingLocks() {
        // Cold start / unpaired return: the grace is earned
        // only by a timed warm return.
        assertTrue(relockRequired(null, t0, examActive = false))
    }

    @Test
    fun clockSkewReadsAsWithinGrace() {
        // A return timestamped before the backgrounding (clock
        // skew) must not lock a legitimate instant return.
        assertFalse(relockRequired(t0, t0 - 5_000L, examActive = false))
    }
}
