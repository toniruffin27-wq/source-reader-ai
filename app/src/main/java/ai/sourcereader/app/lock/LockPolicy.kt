package ai.sourcereader.app.lock

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class LockState(
    val failedAttempts: Int = 0,
    val lockoutUntil: Long = 0,
    val pinSalt: String = "",
    val pinHash: String = "",
    val iterations: Int = LockPolicy.ITERATIONS,
) {
    val hasCustomPin: Boolean get() = pinHash.isNotBlank() && pinSalt.isNotBlank()
}

enum class LockResult { SUCCESS, SUCCESS_LEGACY, WRONG, LOCKED }

data class LockDecision(
    val result: LockResult,
    val state: LockState,
    val remainingTries: Int,
    val retryAfterMs: Long,
)

/** Pure PIN rules: PBKDF2-HMAC-SHA256, legacy 4-digit upgrade and persistent escalating lockout. */
object LockPolicy {
    const val MIN_DIGITS = 6
    const val MAX_DIGITS = 12
    const val LEGACY_PIN = "0110"
    const val FAILURES_PER_STAGE = 5
    const val BASE_LOCKOUT_MS = 30_000L
    const val MAX_LOCKOUT_MS = 30 * 60_000L
    const val ITERATIONS = 120_000
    private const val LEGACY_SALT = "source-ai-reader/lock"
    private const val LEGACY_HASH = "beaebb3161f8f78071733a6f85cebcfb3a6173c11d8ccfa05fd6fc8da3793863"

    fun validNewPin(pin: String): Boolean = pin.length in MIN_DIGITS..MAX_DIGITS && pin.all(Char::isDigit)

    fun newSalt(random: SecureRandom = SecureRandom()): ByteArray = ByteArray(16).also(random::nextBytes)

    fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun decode(value: String): ByteArray = Base64.getDecoder().decode(value)

    fun hashPin(pin: String, salt: ByteArray, iterations: Int = ITERATIONS): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return encode(bytes)
        } finally {
            spec.clearPassword()
        }
    }

    fun verifyPin(pin: String, state: LockState): Boolean {
        if (!state.hasCustomPin) return false
        return runCatching {
            val expected = decode(state.pinHash)
            val actual = decode(hashPin(pin, decode(state.pinSalt), state.iterations.coerceAtLeast(1)))
            MessageDigest.isEqual(actual, expected)
        }.getOrDefault(false)
    }

    /** Existing installations unlocked with 0110; it stays valid only until a 6+ digit PIN is set. */
    fun legacyAccepts(pin: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").digest("$LEGACY_SALT:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(digest.toByteArray(), LEGACY_HASH.toByteArray())
    }

    /** Device biometrics are a valid unlock, but never during a PIN lockout. */
    fun biometricAllowed(state: LockState, now: Long): Boolean = now >= state.lockoutUntil

    fun afterBiometric(state: LockState): LockState = state.copy(failedAttempts = 0, lockoutUntil = 0)

    fun withNewPin(state: LockState, pin: String, salt: ByteArray, iterations: Int = ITERATIONS): LockState {
        require(validNewPin(pin)) { "Use a PIN with 6 to 12 digits." }
        val safeIterations = iterations.coerceAtLeast(1)
        return state.copy(pinSalt = encode(salt), pinHash = hashPin(pin, salt, safeIterations), iterations = safeIterations, failedAttempts = 0, lockoutUntil = 0)
    }

    fun evaluate(state: LockState, pin: String, now: Long): LockDecision {
        if (now < state.lockoutUntil) {
            return LockDecision(LockResult.LOCKED, state, remainingTries = 0, retryAfterMs = state.lockoutUntil - now)
        }
        if (state.hasCustomPin && verifyPin(pin, state)) {
            return LockDecision(LockResult.SUCCESS, state.copy(failedAttempts = 0, lockoutUntil = 0), remainingTries = FAILURES_PER_STAGE, retryAfterMs = 0)
        }
        if (!state.hasCustomPin && legacyAccepts(pin)) {
            return LockDecision(LockResult.SUCCESS_LEGACY, state.copy(failedAttempts = 0, lockoutUntil = 0), remainingTries = FAILURES_PER_STAGE, retryAfterMs = 0)
        }
        val failed = state.failedAttempts + 1
        if (failed % FAILURES_PER_STAGE == 0) {
            val stage = failed / FAILURES_PER_STAGE
            val wait = (BASE_LOCKOUT_MS shl (stage - 1).coerceIn(0, 6)).coerceAtMost(MAX_LOCKOUT_MS)
            val next = state.copy(failedAttempts = failed, lockoutUntil = now + wait)
            return LockDecision(LockResult.LOCKED, next, remainingTries = 0, retryAfterMs = wait)
        }
        val next = state.copy(failedAttempts = failed, lockoutUntil = 0)
        return LockDecision(LockResult.WRONG, next, remainingTries = FAILURES_PER_STAGE - failed % FAILURES_PER_STAGE, retryAfterMs = 0)
    }
}
