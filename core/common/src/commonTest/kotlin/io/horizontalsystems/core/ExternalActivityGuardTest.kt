package io.horizontalsystems.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ExternalActivityGuardTest {

    private val guard = ExternalActivityGuard()

    @Test
    fun onEnterBackground_whenIdle_returnsFalse() {
        assertFalse(guard.onEnterBackground(nowMillis = 1_000L))
    }

    @Test
    fun onEnterBackgroundAndForeground_withinGracePeriod_returnsTrue() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)

        assertTrue(guard.onEnterBackground(nowMillis = 10_000L))
        assertTrue(guard.onWillEnterForeground(nowMillis = 1_000L + ExternalActivityGuard.GRACE_PERIOD_MS - 1L))
    }

    @Test
    fun onEnterBackground_atGracePeriodBoundary_returnsFalse() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)

        assertFalse(guard.onEnterBackground(nowMillis = 1_000L + ExternalActivityGuard.GRACE_PERIOD_MS))
    }

    @Test
    fun onWillEnterForeground_atGracePeriodBoundary_returnsFalse() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)
        assertTrue(guard.onEnterBackground(nowMillis = 2_000L))

        assertFalse(guard.onWillEnterForeground(nowMillis = 1_000L + ExternalActivityGuard.GRACE_PERIOD_MS))
    }

    @Test
    fun onWillEnterForeground_afterDeepSleepPastGracePeriod_returnsFalse() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)
        assertTrue(guard.onEnterBackground(nowMillis = 2_000L))

        assertFalse(guard.onWillEnterForeground(nowMillis = 1_000L + ExternalActivityGuard.GRACE_PERIOD_MS + 120_000L))
    }

    @Test
    fun onWillEnterForeground_withPauseOnlyPending_clearsPendingAndReturnsTrue() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)

        assertTrue(guard.onWillEnterForeground(nowMillis = 2_000L))
        assertFalse(guard.onEnterBackground(nowMillis = 3_000L))
    }

    @Test
    fun onEnterBackground_withNegativeElapsedDelta_returnsFalse() {
        guard.markExternalActivityLaunch(nowMillis = 5_000L)

        assertFalse(guard.onEnterBackground(nowMillis = 4_999L))
    }

    @Test
    fun onWillEnterForeground_withNegativeElapsedDelta_returnsFalse() {
        guard.markExternalActivityLaunch(nowMillis = 5_000L)
        assertTrue(guard.onEnterBackground(nowMillis = 5_000L))

        assertFalse(guard.onWillEnterForeground(nowMillis = 4_999L))
    }

    @Test
    fun cancelExternalActivityLaunch_clearsPending() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)
        guard.cancelExternalActivityLaunch()

        assertFalse(guard.onEnterBackground(nowMillis = 2_000L))
    }

    @Test
    fun cancelExternalActivityLaunch_keepsAwaitingReturn() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)
        assertTrue(guard.onEnterBackground(nowMillis = 2_000L))

        guard.cancelExternalActivityLaunch()

        // Expired grace returns false only when AwaitingReturn was kept (Idle returns true).
        assertFalse(guard.onWillEnterForeground(nowMillis = 1_000L + ExternalActivityGuard.GRACE_PERIOD_MS))
    }

    @Test
    fun cancelExternalActivityLaunch_withinGracePeriod_returnsTrue() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)
        assertTrue(guard.onEnterBackground(nowMillis = 2_000L))

        guard.cancelExternalActivityLaunch()

        assertTrue(guard.onWillEnterForeground(nowMillis = 3_000L))
    }

    @Test
    fun runExternalActivity_onRuntimeException_cancelsPendingAndRethrows() {
        val expected = IllegalStateException("launch failed")
        try {
            guard.runExternalActivity(nowMillis = 1_000L) { throw expected }
            fail("Expected RuntimeException to be rethrown")
        } catch (actual: IllegalStateException) {
            assertTrue(actual === expected)
        }

        assertFalse(guard.onEnterBackground(nowMillis = 2_000L))
    }

    @Test
    fun clear_resetsPendingAndAwaitingReturn() {
        guard.markExternalActivityLaunch(nowMillis = 1_000L)
        guard.clear()
        assertFalse(guard.onEnterBackground(nowMillis = 2_000L))

        guard.markExternalActivityLaunch(nowMillis = 1_000L)
        assertTrue(guard.onEnterBackground(nowMillis = 2_000L))
        guard.clear()
        assertTrue(guard.onWillEnterForeground(nowMillis = 1_000L + ExternalActivityGuard.GRACE_PERIOD_MS + 10_000L))
    }
}
