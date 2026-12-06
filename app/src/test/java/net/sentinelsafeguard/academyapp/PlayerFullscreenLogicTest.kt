package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.ui.PlayerFullscreenState
import net.sentinelsafeguard.academyapp.ui.PlayerOrientationRequest
import net.sentinelsafeguard.academyapp.ui.playerFullscreenOnBack
import net.sentinelsafeguard.academyapp.ui.playerFullscreenOnOrientation
import net.sentinelsafeguard.academyapp.ui.playerFullscreenOnToggle
import net.sentinelsafeguard.academyapp.ui.playerFullscreenSettle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Player fullscreen law (1.5.1): the state machine behind the
 * video screen's shape. The rules that matter:
 *
 * - Rotation is the primary gesture: landscape enters
 *   fullscreen, portrait leaves it, and a portrait report
 *   clears every manual leftover (suppression, hold).
 * - A manual entry (the controller button, for
 *   rotation-locked devices) is the only path that asks the
 *   platform to hold landscape.
 * - A manual exit while the device is still landscape must
 *   not bounce: automatic re-entry is suppressed until the
 *   device next reports portrait.
 * - Back belongs to the player only while fullscreen; inline,
 *   the machine refuses it (null) so navigation keeps it.
 */
class PlayerFullscreenLogicTest {

    @Test
    fun rotationToLandscapeEntersFullscreen() {
        val s = playerFullscreenOnOrientation(PlayerFullscreenState(), true)
        assertTrue(s.fullscreen)
        // A rotation entry needs no hold: the device is
        // already landscape on its own.
        assertEquals(PlayerOrientationRequest.NONE, s.orientationRequest)
        assertFalse(s.suppressAutoUntilPortrait)
    }

    @Test
    fun rotationBackToPortraitExitsFullscreen() {
        val inFs = playerFullscreenOnOrientation(PlayerFullscreenState(), true)
        val s = playerFullscreenOnOrientation(inFs, false)
        assertFalse(s.fullscreen)
        assertEquals(PlayerFullscreenState(), s)
    }

    @Test
    fun portraitReportClearsManualLeftovers() {
        val manual = playerFullscreenOnToggle(PlayerFullscreenState(), false)
        assertTrue(manual.fullscreen)
        val s = playerFullscreenOnOrientation(manual, false)
        assertEquals(PlayerFullscreenState(), s)
    }

    @Test
    fun manualEntryFromPortraitHoldsLandscape() {
        val s = playerFullscreenOnToggle(PlayerFullscreenState(), false)
        assertTrue(s.fullscreen)
        assertEquals(PlayerOrientationRequest.LANDSCAPE, s.orientationRequest)
        assertFalse(s.suppressAutoUntilPortrait)
    }

    @Test
    fun manualEntryWhileLandscapeKeepsFullscreen() {
        val rotated = playerFullscreenOnOrientation(PlayerFullscreenState(), true)
        // Already fullscreen by rotation: a toggle here is an
        // exit, not an entry — covered by the exit tests. An
        // entry toggle from the INLINE pane while landscape
        // (the suppressed state) re-enters and clears the
        // suppression.
        val exited = playerFullscreenOnToggle(rotated, true)
        assertFalse(exited.fullscreen)
        assertTrue(exited.suppressAutoUntilPortrait)
        val reentered = playerFullscreenOnToggle(exited, true)
        assertTrue(reentered.fullscreen)
        assertFalse(reentered.suppressAutoUntilPortrait)
    }

    @Test
    fun manualExitWhileLandscapeSuppressesAutoReentry() {
        val inFs = playerFullscreenOnOrientation(PlayerFullscreenState(), true)
        val exited = playerFullscreenOnToggle(inFs, true)
        assertFalse(exited.fullscreen)
        assertTrue(exited.suppressAutoUntilPortrait)
        assertEquals(PlayerOrientationRequest.NONE, exited.orientationRequest)
        // The device still reports landscape (it never moved):
        // the report must NOT re-enter.
        val after = playerFullscreenOnOrientation(exited, true)
        assertFalse(after.fullscreen)
        assertTrue(after.suppressAutoUntilPortrait)
        // Portrait clears the suppression; the next landscape
        // report enters again.
        val portrait = playerFullscreenOnOrientation(after, false)
        assertEquals(PlayerFullscreenState(), portrait)
        val again = playerFullscreenOnOrientation(portrait, true)
        assertTrue(again.fullscreen)
    }

    @Test
    fun manualExitReleasesTheLandscapeHold() {
        val manual = playerFullscreenOnToggle(PlayerFullscreenState(), false)
        // The hold turned the device landscape; the learner
        // exits by hand while it is still landscape.
        val exited = playerFullscreenOnToggle(manual, true)
        assertFalse(exited.fullscreen)
        assertEquals(PlayerOrientationRequest.NONE, exited.orientationRequest)
    }

    @Test
    fun exitInPortraitSuppressesNothing() {
        // Fullscreen without landscape (a platform that could
        // not rotate): leaving it must not arm a suppression
        // against a future rotation.
        val manual = playerFullscreenOnToggle(PlayerFullscreenState(), false)
        val exited = playerFullscreenOnToggle(manual, false)
        assertFalse(exited.fullscreen)
        assertFalse(exited.suppressAutoUntilPortrait)
    }

    @Test
    fun backInFullscreenExitsAndIsConsumed() {
        val inFs = playerFullscreenOnOrientation(PlayerFullscreenState(), true)
        val s = playerFullscreenOnBack(inFs, true)
        assertTrue(s != null)
        assertFalse(s!!.fullscreen)
        assertTrue(s.suppressAutoUntilPortrait)
    }

    @Test
    fun backInlineIsNotThePlayers() {
        assertNull(playerFullscreenOnBack(PlayerFullscreenState(), false))
        assertNull(playerFullscreenOnBack(PlayerFullscreenState(), true))
    }

    @Test
    fun backAfterManualEntryExitsWithoutHold() {
        val manual = playerFullscreenOnToggle(PlayerFullscreenState(), false)
        val s = playerFullscreenOnBack(manual, false)
        assertTrue(s != null)
        assertFalse(s!!.fullscreen)
        assertEquals(PlayerOrientationRequest.NONE, s.orientationRequest)
    }

    // -- The settle (1.6.1): orientation reports are consumed
    // in the composition that delivers them, exactly once
    // each. The settled marker is what makes "exactly once"
    // true: a repeated report is not new and changes nothing,
    // so the composition can ask on every pass safely.

    @Test
    fun settleFirstReportAppliesImmediately() {
        // The screen opens already landscape (or rotates
        // before any settle): the very first report settles
        // in the same composition — fullscreen from frame one.
        val r = playerFullscreenSettle(PlayerFullscreenState(), null, true)
        assertTrue(r != null)
        assertTrue(r!!.first.fullscreen)
        assertEquals(true, r.second)
        val p = playerFullscreenSettle(PlayerFullscreenState(), null, false)
        assertTrue(p != null)
        assertFalse(p!!.first.fullscreen)
        assertEquals(false, p.second)
    }

    @Test
    fun settleRepeatReportIsNotNew() {
        val first = playerFullscreenSettle(PlayerFullscreenState(), null, true)!!
        // The same landscape report delivered again (every
        // recomposition asks) must not re-apply or disturb
        // the state.
        assertNull(playerFullscreenSettle(first.first, first.second, true))
        val portrait = playerFullscreenSettle(first.first, first.second, false)!!
        assertNull(playerFullscreenSettle(portrait.first, portrait.second, false))
    }

    @Test
    fun settleRotationRoundTrip() {
        var state = PlayerFullscreenState()
        var settled: Boolean? = null
        // Portrait open.
        playerFullscreenSettle(state, settled, false)?.let {
            state = it.first; settled = it.second
        }
        assertFalse(state.fullscreen)
        // Turn sideways: enters fullscreen in the same pass.
        playerFullscreenSettle(state, settled, true)?.let {
            state = it.first; settled = it.second
        }
        assertTrue(state.fullscreen)
        // Turn back: inline again, state fully reset.
        playerFullscreenSettle(state, settled, false)?.let {
            state = it.first; settled = it.second
        }
        assertEquals(PlayerFullscreenState(), state)
        assertEquals(false, settled)
    }

    @Test
    fun settleConsumesReportEvenWhenSuppressed() {
        // Manual exit while landscape arms the suppression;
        // the device never moved, so the NEXT landscape report
        // is the same orientation the machine already settled
        // — and when a genuinely new landscape report does
        // arrive after a portrait interlude, the suppression
        // path returns the unchanged state but the settle must
        // still mark the report consumed.
        val inFs = playerFullscreenOnOrientation(PlayerFullscreenState(), true)
        val exited = playerFullscreenOnToggle(inFs, true)
        assertTrue(exited.suppressAutoUntilPortrait)
        val r = playerFullscreenSettle(exited, false, true)
        assertTrue(r != null)
        assertFalse(r!!.first.fullscreen)
        assertTrue(r.first.suppressAutoUntilPortrait)
        assertEquals(true, r.second)
        // And having consumed it, the identical report is
        // not new anymore.
        assertNull(playerFullscreenSettle(r.first, r.second, true))
    }

    @Test
    fun settleDoesNotDisturbManualEntry() {
        // Manual entry from portrait (rotation-locked device):
        // the platform hold turns the device, and the
        // resulting landscape report settles through the
        // orientation path — which keeps the hold and the
        // fullscreen the button asked for.
        val manual = playerFullscreenOnToggle(PlayerFullscreenState(), false)
        val r = playerFullscreenSettle(manual, false, true)
        assertTrue(r != null)
        assertTrue(r!!.first.fullscreen)
        assertEquals(PlayerOrientationRequest.LANDSCAPE, r.first.orientationRequest)
    }
}
