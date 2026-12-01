package net.sentinelsafeguard.academyapp.data

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest
import java.security.SecureRandom

// ---------------------------------------------------------------------------
// SecureStore — the family's on-device secret store.
//
// PHASE 2: the account half has arrived, shaped by the real
// contract (docs/API-CONTRACT.md, BUILD RECORD 2026-11-10): the
// Academy session token IS a server-side `sessions` row — SHA-256
// of the token at rest server-side, 7-day fixed TTL — and this
// store is where the raw token lives on the device: inside
// EncryptedSharedPreferences (AES-256-GCM values, AES-256-SIV
// keys) whose master key lives in the Android Keystore. The
// contract's client-storage expectation is stated in its §7:
// "the session token belongs in Android Keystore-backed storage,
// never in plaintext preferences or logs." This is that storage.
//
// Also stored here:
// - the token's server-issued expiry (epoch seconds), so the app
//   can take the clean re-login path at the 7-day boundary
//   instead of discovering it mid-lesson;
// - the stable per-install device id sent as the `sa-bid` cookie
//   on API traffic (contract §7 — HARD requirement: without it,
//   every app install shares the server's "no cookie" exam
//   identity and strangers' cooldowns and collision checks
//   couple). 128 bits of SecureRandom, generated once, hex.
//   It is an exam-integrity binding, NOT an analytics or tracking
//   identifier: it is sent only to the Academy itself, only in
//   the slot the server's own web client uses.
//
// The app-lock PIN verifier (phase-1 scaffolding, now wired):
// - The PIN itself is never stored. Since 1.2.1 what is stored
//   is an Argon2id verifier (PinKdf), checked under an
//   escalating persisted throttle (PinThrottle); pre-1.2.1
//   salted-SHA-256 verifiers migrate on the next good unlock.
// - The lock protects the stored session on this device — it is
//   a device gate, not an account credential, and the app's copy
//   says exactly that.
//
// Backup and device transfer EXCLUDE this store (see
// res/xml/backup_rules.xml + data_extraction_rules.xml): token,
// device id, and verifier are device-bound by design.
// ---------------------------------------------------------------------------
class SecureStore(context: Context) : AppStore {

    private val appContext = context.applicationContext

    private val prefs = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    // ---- Academy session (the token IS a sessions row) ----

    override fun saveSession(token: String, expiresAtEpochSec: Long) {
        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putLong(KEY_TOKEN_EXPIRES, expiresAtEpochSec)
            .apply()
    }

    override fun sessionToken(): String? = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }

    /** Server-issued expiry of the stored token (epoch seconds),
     *  or 0 when no session is stored. */
    override fun sessionExpiresAt(): Long = prefs.getLong(KEY_TOKEN_EXPIRES, 0L)

    override fun clearSession() {
        prefs.edit().remove(KEY_TOKEN).remove(KEY_TOKEN_EXPIRES).apply()
    }

    // ---- Per-install device id (the sa-bid cookie value) ----

    /** The stable per-install device id, generated once on first
     *  ask and persisted with the install. 32 lowercase hex chars
     *  (128 bits), the same shape the server's web client carries
     *  in its `sa-bid` cookie (secrets.token_hex(16)). */
    override fun deviceId(): String {
        prefs.getString(KEY_DEVICE_ID, null)?.let { if (it.length == 32) return it }
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val id = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    // ---- App-lock PIN (Argon2id verifier only, throttled) ----

    override fun hasPin(): Boolean = prefs.contains(KEY_PIN_HASH)

    /** Sets (or replaces) the app-lock PIN, storing only the
     *  Argon2id verifier ([PinKdf]); any legacy salt dies here. */
    override fun setPin(pin: String) {
        prefs.edit()
            .putString(KEY_PIN_HASH, PinKdf.newVerifier(pin))
            .remove(KEY_PIN_SALT)
            .apply()
        saveThrottle(PinThrottle.State())
    }

    /** Throttled verifier check. During a lockout the PIN is
     *  not even checked — the correct PIN waits too. A legacy
     *  (pre-1.2.1) verifier is checked once against the old
     *  salted SHA-256 and, on success, rewritten in v2 form
     *  with the legacy salt deleted. */
    override fun checkPin(pin: String): Boolean {
        val now = System.currentTimeMillis()
        val throttle = loadThrottle()
        if (PinThrottle.isLocked(throttle, now)) return false
        val verifier = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val ok = if (PinKdf.isV2(verifier)) {
            PinKdf.verifyV2(pin, verifier)
        } else {
            checkLegacyPin(pin, verifier)
        }
        saveThrottle(
            if (ok) PinThrottle.onSuccess(throttle)
            else PinThrottle.onFailure(throttle, now),
        )
        return ok
    }

    private fun checkLegacyPin(pin: String, expected: String): Boolean {
        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val salt = runCatching { Base64.decode(saltB64, Base64.NO_WRAP) }.getOrNull()
            ?: return false
        val matches = MessageDigest.isEqual(
            PinKdf.legacyVerifier(pin, salt).toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8),
        )
        if (matches) {
            prefs.edit()
                .putString(KEY_PIN_HASH, PinKdf.newVerifier(pin))
                .remove(KEY_PIN_SALT)
                .apply()
        }
        return matches
    }

    override fun pinRetryAfterMs(): Long =
        PinThrottle.retryAfterMs(loadThrottle(), System.currentTimeMillis())

    override fun clearPin() {
        // Removing the PIN also removes fingerprint unlock: the
        // fingerprint is an unlock method FOR the PIN lock, and
        // the PIN is its fallback — a fingerprint flag with no PIN
        // behind it would resurrect silently if a PIN were set
        // again later. The biometric wrap (blob, check hash,
        // Keystore key) dies with the PIN too.
        prefs.edit().remove(KEY_PIN_HASH).remove(KEY_PIN_SALT)
            .remove(KEY_PIN_FAIL_COUNT).remove(KEY_PIN_LOCKOUT_LEVEL)
            .remove(KEY_PIN_LOCKOUT_UNTIL)
            .remove(KEY_BIOMETRIC_ENABLED).apply()
        BiometricKeyVault(appContext, this).disable()
    }

    private fun loadThrottle(): PinThrottle.State = PinThrottle.State(
        failCount = prefs.getInt(KEY_PIN_FAIL_COUNT, 0),
        lockoutLevel = prefs.getInt(KEY_PIN_LOCKOUT_LEVEL, 0),
        lockoutUntilMs = prefs.getLong(KEY_PIN_LOCKOUT_UNTIL, 0L),
    )

    private fun saveThrottle(state: PinThrottle.State) {
        prefs.edit()
            .putInt(KEY_PIN_FAIL_COUNT, state.failCount)
            .putInt(KEY_PIN_LOCKOUT_LEVEL, state.lockoutLevel)
            .putLong(KEY_PIN_LOCKOUT_UNTIL, state.lockoutUntilMs)
            .apply()
    }

    // ---- Fingerprint unlock (1.1.4; cryptographic since 1.2.1) ----
    //
    // The enabled flag lives in this encrypted store. Since
    // 1.2.1 the flag alone opens nothing: the prompt carries a
    // Keystore-wrapped lock secret as its CryptoObject and the
    // app unlocks only when the unwrap verifies (see
    // BiometricKeyVault). No fingerprint material ever reaches
    // this app.

    fun biometricEnabled(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false)

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    /** The biometric wrap's check value (the SHA-256 of the
     *  random lock secret, Base64) — [BiometricKeyVault] owns
     *  the lifecycle; the secret itself is never stored. */
    var biometricSecretHash: String?
        get() = prefs.getString(KEY_BIOMETRIC_SECRET_HASH, null)
        set(value) {
            val edit = prefs.edit()
            if (value == null) edit.remove(KEY_BIOMETRIC_SECRET_HASH)
            else edit.putString(KEY_BIOMETRIC_SECRET_HASH, value)
            edit.apply()
        }

    /** Full wipe of the store — session, device id, and lock
     *  verifier. (A fresh device id is minted on next ask; the
     *  server treats it as a new browser, which is the honest
     *  consequence of wiping the install's identity.) */
    override fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val FILE_NAME = "sentinel_academy_secure_store"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_FAIL_COUNT = "pin_fail_count"
        private const val KEY_PIN_LOCKOUT_LEVEL = "pin_lockout_level"
        private const val KEY_PIN_LOCKOUT_UNTIL = "pin_lockout_until"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_BIOMETRIC_SECRET_HASH = "biometric_secret_hash"
        private const val KEY_TOKEN = "session_token"
        private const val KEY_TOKEN_EXPIRES = "session_expires_at"
        private const val KEY_DEVICE_ID = "device_id"
    }
}
