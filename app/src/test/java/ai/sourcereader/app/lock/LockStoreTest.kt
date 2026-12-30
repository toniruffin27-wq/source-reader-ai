package ai.sourcereader.app.lock

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LockStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun legacyPinUnlocksOnceThenUpgradesToSixDigits() {
        val store = LockStore(context)
        assertTrue(store.usesLegacyPin)
        assertEquals(LockResult.SUCCESS_LEGACY, store.unlock("0110", now = 1_000).result)
        assertThrows(IllegalArgumentException::class.java) { store.setPin("1234") }
        store.setPin("246810")
        assertFalse(store.usesLegacyPin)
        val reopened = LockStore(context)
        assertEquals(LockResult.WRONG, reopened.unlock("0110", now = 2_000).result)
        assertEquals(LockResult.SUCCESS, reopened.unlock("246810", now = 3_000).result)
    }

    @Test
    fun failedAttemptsAndLockoutSurviveANewStoreInstance() {
        var now = 10_000L
        val first = LockStore(context, clock = { now })
        repeat(2) { assertEquals(LockResult.WRONG, first.unlock("9999", now).result) }
        assertEquals(2, LockStore(context).state().failedAttempts)

        repeat(3) { first.unlock("9999", now) }
        val locked = LockStore(context, clock = { now })
        val state = locked.state()
        assertEquals(5, state.failedAttempts)
        assertEquals(now + 30_000, state.lockoutUntil)
        val whileLocked = locked.unlock("0110", now + 5_000)
        assertEquals(LockResult.LOCKED, whileLocked.result)
        assertEquals(25_000L, whileLocked.retryAfterMs)
        assertEquals("restart or waiting does not remove the deadline", now + 30_000, LockStore(context).state().lockoutUntil)

        val after = locked.unlock("0110", now + 30_000)
        assertEquals(LockResult.SUCCESS_LEGACY, after.result)
        assertEquals(0, LockStore(context).state().failedAttempts)
        assertEquals(0L, LockStore(context).state().lockoutUntil)
    }

    @Test
    fun lockoutCallbackFiresOncePerDeadline() {
        val notices = mutableListOf<Long>()
        val store = LockStore(context, onLockout = { notices += it }, clock = { 50_000L })
        val first = LockStore(context, onLockout = { notices += it }, clock = { 50_000L })
        repeat(5) { first.unlock("9999", 50_000L) }
        assertEquals(listOf(80_000L), notices)
        first.unlock("9999", 50_000L)
        assertEquals("same lockout does not notify twice", listOf(80_000L), notices)
        assertTrue(store.state().failedAttempts == 0 || store.state().lockoutUntil == 80_000L)
    }
}
