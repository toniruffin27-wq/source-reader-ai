package ai.sourcereader.app.lock

import android.content.Context
import android.content.SharedPreferences

/** Persists every failed attempt and lockout deadline so a restart cannot reset them. */
class LockStore(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onLockout: (Long) -> Unit = {},
) {
    private val preferences: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun state(): LockState = LockState(
        failedAttempts = preferences.getInt(KEY_FAILED, 0).coerceAtLeast(0),
        lockoutUntil = preferences.getLong(KEY_LOCKOUT, 0).coerceAtLeast(0),
        pinSalt = preferences.getString(KEY_SALT, "").orEmpty(),
        pinHash = preferences.getString(KEY_HASH, "").orEmpty(),
        iterations = preferences.getInt(KEY_ITERATIONS, LockPolicy.ITERATIONS).coerceAtLeast(1),
    )

    @Synchronized
    fun unlock(pin: String, now: Long = clock()): LockDecision {
        val decision = LockPolicy.evaluate(state(), pin, now)
        save(decision.state)
        if (decision.result == LockResult.LOCKED) notifyLockout(decision.state.lockoutUntil)
        return decision
    }

    /** Clears any failed tries after a successful device biometric check. Blocked during lockout. */
    @Synchronized
    fun unlockWithBiometrics(now: Long = clock()): Boolean {
        val current = state()
        if (!LockPolicy.biometricAllowed(current, now)) return false
        save(LockPolicy.afterBiometric(current))
        return true
    }

    val usesLegacyPin: Boolean get() = !state().hasCustomPin

    fun verifyCurrent(pin: String): Boolean {
        val current = state()
        return if (current.hasCustomPin) LockPolicy.verifyPin(pin, current) else LockPolicy.legacyAccepts(pin)
    }

    @Synchronized
    fun setPin(pin: String) {
        require(LockPolicy.validNewPin(pin)) { "Use a PIN with 6 to 12 digits." }
        save(LockPolicy.withNewPin(state(), pin, LockPolicy.newSalt()))
    }

    private fun save(next: LockState) {
        preferences.edit()
            .putInt(KEY_FAILED, next.failedAttempts)
            .putLong(KEY_LOCKOUT, next.lockoutUntil)
            .putString(KEY_SALT, next.pinSalt)
            .putString(KEY_HASH, next.pinHash)
            .putInt(KEY_ITERATIONS, next.iterations)
            .commit()
    }

    private fun notifyLockout(until: Long) {
        if (preferences.getLong(KEY_NOTIFIED_LOCKOUT, 0) == until) return
        preferences.edit().putLong(KEY_NOTIFIED_LOCKOUT, until).apply()
        onLockout(until)
    }

    private companion object {
        const val PREFS = "app-lock"
        const val KEY_FAILED = "failed_attempts"
        const val KEY_LOCKOUT = "lockout_until"
        const val KEY_SALT = "pin_salt"
        const val KEY_HASH = "pin_hash"
        const val KEY_ITERATIONS = "pin_iterations"
        const val KEY_NOTIFIED_LOCKOUT = "notified_lockout_until"
    }
}
