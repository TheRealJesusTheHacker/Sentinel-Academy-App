package net.sentinelsafeguard.academyapp

import net.sentinelsafeguard.academyapp.data.BiometricReadiness
import net.sentinelsafeguard.academyapp.data.biometricToggleReady
import net.sentinelsafeguard.academyapp.data.shouldAutoPromptBiometric
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fingerprint unlock (1.1.4, estate automatic-biometric
 * standard) — the pure decision rules. The load-bearing
 * semantics are the owner's: the prompt fires AUTOMATICALLY on
 * the lock screen when the feature is on and set up, it never
 * loops after a dismissal (the next prompt belongs to the next
 * lock cycle), and it can never exist without the PIN behind
 * it — the PIN is the fallback every dismissed or failed
 * prompt lands on.
 *
 * 1.2.1 adds the sixth condition: a wrap must exist. Since the
 * prompt became cryptographic, an enabled flag with nothing to
 * unwrap must never fire it.
 */
class BiometricLogicTest {

    @Test
    fun autoPromptFiresOnTheLockScreenWhenOnAndReady() {
        assertTrue(
            shouldAutoPromptBiometric(
                locked = true, hasPin = true, enabled = true, wrapReady = true,
                readiness = BiometricReadiness.READY, alreadyPrompted = false,
            ),
        )
    }

    @Test
    fun autoPromptNeverFiresOffTheLockScreen() {
        assertFalse(
            shouldAutoPromptBiometric(
                locked = false, hasPin = true, enabled = true, wrapReady = true,
                readiness = BiometricReadiness.READY, alreadyPrompted = false,
            ),
        )
    }

    @Test
    fun autoPromptRequiresThePinBehindIt() {
        // No PIN: there is no lock for the fingerprint to open,
        // and no fallback for a dismissal — never prompt.
        assertFalse(
            shouldAutoPromptBiometric(
                locked = true, hasPin = false, enabled = true, wrapReady = true,
                readiness = BiometricReadiness.READY, alreadyPrompted = false,
            ),
        )
    }

    @Test
    fun autoPromptRequiresTheUserToHaveTurnedItOn() {
        assertFalse(
            shouldAutoPromptBiometric(
                locked = true, hasPin = true, enabled = false, wrapReady = true,
                readiness = BiometricReadiness.READY, alreadyPrompted = false,
            ),
        )
    }

    @Test
    fun autoPromptRequiresAReadyFingerprint() {
        for (readiness in listOf(
            BiometricReadiness.NO_HARDWARE,
            BiometricReadiness.NOT_ENROLLED,
            BiometricReadiness.UNAVAILABLE,
        )) {
            assertFalse(
                "readiness $readiness must not prompt",
                shouldAutoPromptBiometric(
                    locked = true, hasPin = true, enabled = true,
                    wrapReady = true,
                    readiness = readiness, alreadyPrompted = false,
                ),
            )
        }
    }

    @Test
    fun aDismissedPromptDoesNotLoopWithinTheSameLockCycle() {
        assertFalse(
            shouldAutoPromptBiometric(
                locked = true, hasPin = true, enabled = true, wrapReady = true,
                readiness = BiometricReadiness.READY, alreadyPrompted = true,
            ),
        )
    }

    @Test
    fun autoPromptRequiresAnEnrolledWrap() {
        // Everything else right, but no wrap sealed yet (the
        // flag alone opened the app before 1.2.1 — that was the
        // cosmetic prompt the audit killed): never prompt.
        assertFalse(
            shouldAutoPromptBiometric(
                locked = true, hasPin = true, enabled = true,
                wrapReady = false,
                readiness = BiometricReadiness.READY, alreadyPrompted = false,
            ),
        )
    }

    @Test
    fun toggleIsReadyOnlyWithPinAndReadyFingerprint() {
        assertTrue(biometricToggleReady(hasPin = true, readiness = BiometricReadiness.READY))
        assertFalse(biometricToggleReady(hasPin = false, readiness = BiometricReadiness.READY))
        assertFalse(biometricToggleReady(hasPin = true, readiness = BiometricReadiness.NOT_ENROLLED))
        assertFalse(biometricToggleReady(hasPin = true, readiness = BiometricReadiness.NO_HARDWARE))
        assertFalse(biometricToggleReady(hasPin = true, readiness = BiometricReadiness.UNAVAILABLE))
    }
}
