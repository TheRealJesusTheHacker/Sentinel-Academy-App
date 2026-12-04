package net.sentinelsafeguard.academyapp.ui

// ---------------------------------------------------------------------------
// Player fullscreen law (1.5.1) — pure, unit-tested. The video
// screen's fullscreen behavior is a small state machine so the
// rules live in one place instead of scattered through the
// composition:
//
// - Turning the device to landscape enters fullscreen in
//   place; turning back to portrait leaves it. (The activity
//   handles the configuration change itself — see the
//   manifest's configChanges — so the player instance and its
//   position survive the turn; this machine only decides the
//   pane's shape.)
// - The controller's fullscreen button toggles by hand, for
//   learners on rotation-locked devices: a manual entry asks
//   the platform to hold landscape (the seam maps the request
//   onto the activity's requestedOrientation); leaving
//   releases the hold.
// - Leaving fullscreen BY HAND while the device is still
//   landscape suppresses automatic re-entry until the device
//   next reports portrait — an exit must never bounce
//   straight back in.
// - Back in fullscreen is the exit gesture, consumed here;
//   back anywhere else belongs to the screen's navigation.
// ---------------------------------------------------------------------------

/** Whether the platform seam should hold the activity in
 *  landscape. Set only by a manual entry (the button); a
 *  rotation entry needs no hold — the device is already
 *  there. */
enum class PlayerOrientationRequest { NONE, LANDSCAPE }

data class PlayerFullscreenState(
    val fullscreen: Boolean = false,
    /** A manual exit happened while the device was still
     *  landscape: automatic entry stays off until the next
     *  portrait report. */
    val suppressAutoUntilPortrait: Boolean = false,
    val orientationRequest: PlayerOrientationRequest =
        PlayerOrientationRequest.NONE,
)

/** The device reported a new orientation. Landscape enters
 *  fullscreen unless a manual exit is still suppressing it;
 *  portrait always settles to the inline pane and clears the
 *  suppression and any landscape hold with it. */
fun playerFullscreenOnOrientation(
    state: PlayerFullscreenState,
    isLandscape: Boolean,
): PlayerFullscreenState =
    if (isLandscape) {
        if (state.suppressAutoUntilPortrait) {
            state
        } else {
            state.copy(fullscreen = true)
        }
    } else {
        PlayerFullscreenState()
    }

/** The fullscreen button (any manual toggle). Entering by
 *  hand asks for the landscape hold; leaving by hand is the
 *  shared exit below. */
fun playerFullscreenOnToggle(
    state: PlayerFullscreenState,
    isLandscape: Boolean,
): PlayerFullscreenState =
    if (state.fullscreen) {
        playerFullscreenExit(isLandscape)
    } else {
        PlayerFullscreenState(
            fullscreen = true,
            orientationRequest = PlayerOrientationRequest.LANDSCAPE,
        )
    }

/** Back while fullscreen: the exit, consumed — returns the
 *  new state. Back while inline is not the player's
 *  business: returns null and the caller lets the screen's
 *  own navigation have the press. */
fun playerFullscreenOnBack(
    state: PlayerFullscreenState,
    isLandscape: Boolean,
): PlayerFullscreenState? =
    if (state.fullscreen) playerFullscreenExit(isLandscape) else null

/** The manual exit, shared by the button and Back: release
 *  the landscape hold, and — when the device is still
 *  landscape — suppress automatic re-entry until portrait. */
private fun playerFullscreenExit(
    isLandscape: Boolean,
): PlayerFullscreenState =
    PlayerFullscreenState(
        fullscreen = false,
        suppressAutoUntilPortrait = isLandscape,
    )
