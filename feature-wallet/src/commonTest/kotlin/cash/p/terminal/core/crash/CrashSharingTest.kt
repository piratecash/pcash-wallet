package cash.p.terminal.core.crash

import cash.p.terminal.core.TestDispatcherProvider
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CrashSharingTest {

    private val reporter = RecordingReporter()
    private val reporters = CrashReporters(listOf(reporter))

    @Test
    fun shared_noAnswer_followsTheDefaultOfTheBuild() = runTest {
        assertEquals(true, sharing(FakeStorage(sharedByDefault = true)).shared)
        assertEquals(false, sharing(FakeStorage(sharedByDefault = false)).shared)
    }

    @Test
    fun shared_storedRefusal_winsOverTheDefault() = runTest {
        assertEquals(false, sharing(FakeStorage(sharedByDefault = true, sharingChoice = false)).shared)
    }

    @Test
    fun needsAnswer_onlyWithoutAnswerAndDefault_isTrue() = runTest {
        assertTrue(sharing(FakeStorage(sharedByDefault = false)).needsAnswer)
        assertFalse(sharing(FakeStorage(sharedByDefault = true)).needsAnswer)
        assertFalse(sharing(FakeStorage(sharedByDefault = false, sharingChoice = false)).needsAnswer)
    }

    @Test
    fun buildWithoutServices_hidesTheSwitchAndTheQuestion() = runTest {
        val sharing = sharing(FakeStorage(sharedByDefault = false), CrashReporters(emptyList()))

        assertNull(sharing.shared)
        assertFalse(sharing.needsAnswer)
    }

    @Test
    fun set_quickPresses_endInTheLastOne() = runTest {
        val storage = FakeStorage(sharedByDefault = false)
        val sharing = sharing(storage)

        sharing.set(true)
        sharing.set(false)
        sharing.set(true)
        sharing.set(false)
        advanceUntilIdle()

        assertEquals(listOf(true, false, true, false), reporter.states)
        assertEquals(false, storage.sharingChoice)
    }

    @Test
    fun set_off_storesTheChoiceBeforeTheServicesStop() = runTest {
        val storage = FakeStorage(sharedByDefault = true)

        sharing(storage).set(false)

        assertEquals(false, storage.sharingChoice)
        assertTrue(reporter.states.isEmpty())
    }

    @Test
    fun set_offNotStored_stopsTheServicesAndThrows() = runTest {
        val sharing = sharing(FakeStorage(sharedByDefault = true, failOnWrite = true))

        assertFailsWith<IOException> { sharing.set(false) }
        advanceUntilIdle()

        assertEquals(listOf(false), reporter.states)
    }

    // DataStore publishes the new value in memory even when it did not reach the disk.
    @Test
    fun set_onNotStoredButReadBackAsOn_leavesTheServicesOff() = runTest {
        val sharing = sharing(FakeStorage(sharedByDefault = false, failOnWrite = true))

        assertFailsWith<IOException> { sharing.set(true) }
        advanceUntilIdle()

        assertTrue(reporter.states.isEmpty())
    }

    @Test
    fun needsAnswer_answerNotStored_isAskedAgainOnlyAfterRestart() = runTest {
        val storage = FakeStorage(sharedByDefault = false, failOnWrite = true, keepsFailedValue = false)
        val sharing = sharing(storage)

        assertFailsWith<IOException> { sharing.set(false) }

        assertFalse(sharing.needsAnswer)
        assertTrue(sharing(storage).needsAnswer)
    }

    @Test
    fun needsAnswer_afterReset_isAskedAgain() = runTest {
        val storage = FakeStorage(sharedByDefault = false, failOnWrite = true, keepsFailedValue = false)
        val sharing = sharing(storage)
        assertFailsWith<IOException> { sharing.set(false) }

        sharing.reset().join()

        assertTrue(sharing.needsAnswer)
    }

    @Test
    fun reset_wasOnAndSharedByDefault_startsAgain() = runTest {
        reporters.setEnabled(true)

        sharing(FakeStorage(sharedByDefault = true)).reset().join()

        assertEquals(listOf(true, false, true), reporter.states)
    }

    @Test
    fun reset_wasOff_staysOffEvenWhenSharedByDefault() = runTest {
        reporters.setEnabled(false)

        sharing(FakeStorage(sharedByDefault = true)).reset().join()

        assertFalse(reporters.isEnabled)
    }

    @Test
    fun reset_notSharedByDefault_staysOff() = runTest {
        reporters.setEnabled(true)

        sharing(FakeStorage(sharedByDefault = false)).reset().join()

        assertEquals(listOf(true, false), reporter.states)
    }

    private fun TestScope.sharing(
        storage: CrashSharingStorage,
        reporters: CrashReporters = this@CrashSharingTest.reporters,
    ) = CrashSharing(storage, reporters, TestDispatcherProvider(StandardTestDispatcher(testScheduler), this))
}

internal class FakeStorage(
    override val sharedByDefault: Boolean,
    sharingChoice: Boolean? = null,
    private val failOnWrite: Boolean = false,
    private val keepsFailedValue: Boolean = true,
) : CrashSharingStorage {
    override var sharingChoice: Boolean? = sharingChoice
        private set
    override val installationId = "test-installation"

    override fun saveChoice(enabled: Boolean) {
        if (!failOnWrite || keepsFailedValue) sharingChoice = enabled
        if (failOnWrite) throw IOException("disk is full")
    }
}
