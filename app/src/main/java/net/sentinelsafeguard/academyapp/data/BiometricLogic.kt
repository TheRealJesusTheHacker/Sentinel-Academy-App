package net.sentinelsafeguard.academyapp.data

// ---------------------------------------------------------------------------
// BiometricLogic — the pure half of fingerprint unlock (1.1.4,
// the estate's automatic biometric sign-in standard, owner-ruled
// 2026-11-20). No Android types here: the Android platform layer
// maps BiometricManager's answer onto [BiometricReadiness] and
// the Compose lock lifecycle onto the booleans, and these rules
// decide. Unit-tested (BiometricLogicTest).
//
// The standard, as the owner stated it: when fingerprint unlock
// is enabled and set up, the prompt appears AUTOMATICALLY when
// the app opens (and on every re-lock) — there is no "sign in
// with fingerprint" button. Dismissing the prompt leaves the PIN
// entry fully usable; the PIN is always the fallback.
//
// Academy's shape of the standard: the app lock is the PIN lock
// over the stored session (see SecureStore). Fingerprint unlock
// is an additional unlock method FOR that lock, so it can only
// be on when a PIN exists — the PIN is what a dismissed or
// failed prompt falls back to, and removing the PIN turns
// fingerprint unlock off with it.
// ---------------------------------------------------------------------------

/** What the device can actually do, mapped from
 *  BiometricManager.canAuthenticate(BIOMETRIC_STRONG). */
enum class BiometricReadiness {
    /** Strong biometric hardware present and at least one
     *  fingerprint enrolled. */
    READY,

    /** No biometric hardware on this device. */
    NO_HARDWARE,

    /** Hardware present, but no fingerprint enrolled. */
    NOT_ENROLLED,

    /** Anything else (temporarily unavailable, unknown answer):
     *  treated as not usable — never as permission to prompt. */
    UNAVAILABLE,
}

/** The one decision the lock lifecycle asks: should the
 *  fingerprint prompt fire right now?
 *
 *  All six conditions are required:
 *  - the app is on its lock screen ([locked]);
 *  - a PIN is set (the lock the fingerprint unlocks, and the
 *    fallback a dismissal lands on);
 *  - the user turned fingerprint unlock on ([enabled]);
 *  - a biometric wrap actually exists to unwrap ([wrapReady],
 *    1.2.1 — since the prompt became cryptographic, a bare
 *    enabled flag must never fire a prompt that could only
 *    flip UI state; enrolment happens in Settings, where the
 *    switch's confirmation prompt seals the wrap);
 *  - the device reports a strong fingerprint ready ([readiness]);
 *  - this lock cycle has not already been prompted
 *    ([alreadyPrompted]) — a dismissed prompt must NOT loop;
 *    the next prompt comes with the next lock cycle. */
fun shouldAutoPromptBiometric(
    locked: Boolean,
    hasPin: Boolean,
    enabled: Boolean,
    wrapReady: Boolean,
    readiness: BiometricReadiness,
    alreadyPrompted: Boolean,
): Boolean =
    locked && hasPin && enabled && wrapReady &&
        readiness == BiometricReadiness.READY && !alreadyPrompted

/** Whether Settings may offer the fingerprint switch as
 *  turn-on-able: a PIN must exist (fallback) and the device must
 *  have a strong fingerprint ready. Turning OFF is always
 *  allowed, so this gates only the on direction and the copy
 *  shown beside the switch. */
fun biometricToggleReady(hasPin: Boolean, readiness: BiometricReadiness): Boolean =
    hasPin && readiness == BiometricReadiness.READY
