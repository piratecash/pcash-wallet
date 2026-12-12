package cash.p.terminal.core.managers

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserLevelChangeLockTest {

    @Test
    fun withLock_concurrentCallers_runOneAtATime() = runTest {
        val lock = UserLevelChangeLock()
        val release = CompletableDeferred<Unit>()
        var secondStarted = false
        launch { lock.withLock { release.await() } }
        runCurrent()

        launch { lock.withLock { secondStarted = true } }
        runCurrent()
        assertFalse(secondStarted)

        release.complete(Unit)
        runCurrent()
        assertTrue(secondStarted)
    }
}

/** Lets a test see whether code runs inside the lock. */
class HeldTrackingLock {
    var held = false
        private set

    val lock: UserLevelChangeLock = mockk {
        coEvery { withLock<Any?>(any()) } coAnswers {
            held = true
            try {
                firstArg<suspend () -> Any?>().invoke()
            } finally {
                held = false
            }
        }
    }
}
