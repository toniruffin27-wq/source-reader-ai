package ai.sourcereader.app.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LockPolicyTest {
    private val salt = ByteArray(16) { (it + 1).toByte() }

    @Test
    fun newPinsNeedSixToTwelveDigitsAndUsePBKDF2() {
        assertFalse(LockPolicy.validNewPin("0110"))
        assertFalse(LockPolicy.validNewPin("12345"))
        assertFalse(LockPolicy.validNewPin("12345a"))
        assertTrue(LockPolicy.validNewPin("123456"))
        assertTrue(LockPolicy.validNewPin("123456789012"))
        assertFalse(LockPolicy.validNewPin("1234567890123"))
        val state = LockPolicy.withNewPin(LockState(), "246810", salt, iterations = 2_000)
        assertTrue(state.hasCustomPin)
        assertTrue(LockPolicy.verifyPin("246810", state))
        assertFalse(LockPolicy.verifyPin("246811", state))
        assertFalse(LockPolicy.legacyAccepts("246810"))
        assertEquals(32, LockPolicy.decode(LockPolicy.hashPin("246810", salt, 2_000)).size)
    }

    @Test
    fun legacyPinWorksOnlyBeforeUpgradeAndUpgradeResetsAttempts() {
        val legacy = LockState(failedAttempts = 3)
        val accepted = LockPolicy.evaluate(legacy, "0110", now = 1_000)
        assertEquals(LockResult.SUCCESS_LEGACY, accepted.result)
        assertEquals(0, accepted.state.failedAttempts)

        val upgraded = LockPolicy.withNewPin(legacy, "135790", salt, iterations = 2_000)
        assertEquals(LockResult.WRONG, LockPolicy.evaluate(upgraded, "0110", now = 1_000).result)
        assertEquals(LockResult.SUCCESS, LockPolicy.evaluate(upgraded, "135790", now = 1_000).result)
    }

    @Test
    fun fiveFailuresLockForThirtySecondsAndEscalate() {
        var state = LockPolicy.withNewPin(LockState(), "135790", salt, iterations = 2_000)
        var now = 5_000L
        repeat(4) { index ->
            val decision = LockPolicy.evaluate(state, "000000", now)
            assertEquals(LockResult.WRONG, decision.result)
            assertEquals(4 - index, decision.remainingTries)
            state = decision.state
        }
        val fifth = LockPolicy.evaluate(state, "000000", now)
        assertEquals(LockResult.LOCKED, fifth.result)
        assertEquals(30_000L, fifth.retryAfterMs)
        state = fifth.state

        val during = LockPolicy.evaluate(state, "135790", now + 10_000)
        assertEquals(LockResult.LOCKED, during.result)
        assertEquals(20_000L, during.retryAfterMs)

        val after = LockPolicy.evaluate(state, "135790", now + 30_000)
        assertEquals(LockResult.SUCCESS, after.result)
        assertEquals(0, after.state.failedAttempts)
        assertEquals(0L, after.state.lockoutUntil)

        var escalated = state
        repeat(5) { escalated = LockPolicy.evaluate(escalated, "000000", now = now + 30_000).state }
        val stageTwo = LockPolicy.evaluate(escalated, "000000", now = now + 30_000)
        assertEquals(LockResult.LOCKED, stageTwo.result)
        assertEquals(60_000L, stageTwo.retryAfterMs)
    }

    @Test
    fun invalidNewPinIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { LockPolicy.withNewPin(LockState(), "0110", salt) }
    }
}
