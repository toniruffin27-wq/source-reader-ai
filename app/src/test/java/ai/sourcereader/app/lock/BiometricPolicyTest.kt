package ai.sourcereader.app.lock

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BiometricPolicyTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun lockoutBlocksBiometricsUntilTheDeadlinePasses() {
        val locked = LockState(failedAttempts = 5, lockoutUntil = 30_000)
        assertFalse(LockPolicy.biometricAllowed(locked, 10_000))
        assertFalse(LockPolicy.biometricAllowed(locked, 29_999))
        assertTrue(LockPolicy.biometricAllowed(locked, 30_000))
        val cleared = LockPolicy.afterBiometric(locked)
        assertEquals(0, cleared.failedAttempts)
        assertEquals(0L, cleared.lockoutUntil)
    }

    @Test
    fun biometricSuccessClearsFailedTriesAndPersists() {
        val store = LockStore(context, clock = { 1_000L })
        repeat(2) { assertEquals(LockResult.WRONG, store.unlock("9999", 1_000L).result) }
        assertTrue(store.unlockWithBiometrics(1_000L))
        val reopened = LockStore(context)
        assertEquals(0, reopened.state().failedAttempts)
        assertEquals(0L, reopened.state().lockoutUntil)
    }

    @Test
    fun biometricsStayBlockedDuringLockoutEvenAfterRestart() {
        val store = LockStore(context, clock = { 50_000L })
        repeat(5) { store.unlock("9999", 50_000L) }
        val reopened = LockStore(context, clock = { 60_000L })
        assertFalse(reopened.unlockWithBiometrics(60_000L))
        assertEquals(80_000L, LockStore(context).state().lockoutUntil)
        assertTrue(reopened.unlockWithBiometrics(80_000L))
        assertEquals(0L, LockStore(context).state().lockoutUntil)
    }
}
